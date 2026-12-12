package org.vcell.restq.v2.data;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;

import cbit.vcell.export.server.JobRequest;
import cbit.vcell.modeldb.ExportJobDBTopLevel;
import cbit.vcell.modeldb.ExportJobRecord;
import cbit.vcell.modeldb.ExportJobTable;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.ExportJob;
import org.vcell.api.dto.exports.ExportLabels;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.N5DatasetExportRequest;
import org.vcell.api.dto.exports.TableDataType;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.exports.TableSimulation;
import org.vcell.api.dto.exports.VolumeExportRequest;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.exports.ExportFormats;
import org.vcell.api.mapping.exports.ExportJobMapper;
import org.vcell.api.mapping.exports.ExportRequestValidator;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.activemq.ExportRequestPublisher;
import org.vcell.restq.activemq.ExportRequestV2Message;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

/**
 * The work of the export endpoints ({@link ExportsResource}; docs/api-v2-exports-postprocessing-design.md §4, build step
 * 5): X1 accepts an export (checks, the {@code vc_exportjob} row, the message to the export pod), X2 reads a job, X3
 * finds a job's file. The export itself runs in the export pod.
 *
 * <p><b>X1, in order</b> (nothing is written or queued until every check has passed):
 * <ol>
 *   <li>the {@code Idempotency-Key} (1 to 200 visible ASCII characters), the body against its path
 *       ({@link ExportRequestValidator}, §4.8) and its functions ({@link ClientFunctions}, #8's limits): {@code 400
 *       validation-failed}; a cap (selections, simulations, functions) {@code 413 request-too-large};</li>
 *   <li>access (§4.6): every simulation the body names is resolved by {@link SimulationDataStore#resolve} with its first
 *       job (read access on the simulation itself, its data simulation, results present), and every other job index is
 *       checked against its job count: {@code 404 not-found} or {@code no-results}, before anything else is read;</li>
 *   <li>the time range and the variable names against the first simulation's {@code info} (a storage read):
 *       {@code 400 out-of-range} / {@code unknown-name};</li>
 *   <li>the row ({@link ExportJobDBTopLevel#create}): a replay of the same key answers the same job ({@code 200}) when
 *       the stored request is the same and {@code 422 idempotency-key-reused} when not; a fifth active export
 *       {@code 429} with reason {@code active-exports} (CD-93);</li>
 *   <li>the message ({@link ExportRequestPublisher}): refused, the row is marked {@code failed} ("could not be queued")
 *       and the answer is {@code 503}; the client retries with a new key (a retry with the same key answers the
 *       failed job).</li>
 * </ol>
 *
 * <p><b>X2 and X3 are the creator's</b> (EX-7): anyone else, admin included, gets {@code 404}. X3 also re-checks read
 * access on every simulation the export read.
 */
@ApplicationScoped
public class ExportJobsService {

    private static final Logger lg = LogManager.getLogger(ExportJobsService.class);

    /** Whether the export endpoints are served (default off: on deployed sites once {@code vc_exportjob} is applied). */
    public static final String SERVED_SETTING = "vcell.api.data.exports.enabled";
    /** The largest X1 body, in bytes (CD-93: 256 KB). */
    public static final String BODY_MAX_SETTING = "vcell.api.data.export-body-max-bytes";
    public static final long DEFAULT_BODY_MAX = 256 * 1024;
    /** A user's active exports at most (CD-93: 4). */
    public static final String ACTIVE_MAX_SETTING = "vcell.api.data.export-active-max";
    /** The v2 export directory, laid out {@code <exportJobId>/<fileName>} (EX-6), read-only here. */
    public static final String V2_DIR_SETTING = "vcell.export.v2-dir";

    /** The {@code 429}'s {@code reason} (CD-93). */
    public static final String REASON_ACTIVE_EXPORTS = "active-exports";
    /** The {@code 429}'s {@code Retry-After}, in seconds (§4.8). */
    public static final int ACTIVE_RETRY_AFTER_SECONDS = 30;
    /** The {@code 503}'s {@code Retry-After} when the broker refuses, in seconds. */
    public static final int QUEUE_RETRY_AFTER_SECONDS = 30;

    /** The export pod's timeout ({@value ExportV2Runner#TIMEOUT_SETTING}), read here for {@link #activeStaleAfter}. */
    @ConfigProperty(name = ExportV2Runner.TIMEOUT_SETTING, defaultValue = "PT4H")
    Duration exportTimeout;

    /**
     * A job unchanged for this long no longer counts as active: the export pod's timeout plus an hour, the same span
     * after which its stale sweep fails the job.
     */
    Duration activeStaleAfter() {
        return exportTimeout.plusHours(1);
    }
    /** The idempotency key window (EX-5). */
    static final Duration KEY_WINDOW = Duration.ofHours(24);
    /** The most (simulation, job) pairs one table export names: each is checked against its simulation. */
    public static final int MAX_JOBS = 10_000;

    /** The problem text of a job the broker did not accept (§4.8). */
    static final String NOT_QUEUED = "The export could not be queued.";

    /** The header that carries the idempotency key (style §8.4). */
    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    @Inject
    AgroalConnectionFactory connectionFactory;

    @Inject
    SimulationDataStore store;

    @Inject
    ExportRequestPublisher publisher;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = ACTIVE_MAX_SETTING, defaultValue = "4")
    int activeMax;

    /** The S3 endpoint N5 containers are read through ({@code vcell.s3.export.baseURL}, as v1's N5 export uses it). */
    @ConfigProperty(name = "vcell.s3.export.baseURL")
    Optional<String> s3ExportBaseUrl;

    @ConfigProperty(name = V2_DIR_SETTING)
    Optional<String> v2Dir;

    private volatile ExportJobDBTopLevel db;
    private volatile LongSupplier ids = JobRequest::newExportJobId;

    ExportJobDBTopLevel db() {
        ExportJobDBTopLevel d = db;
        if (d == null) {
            synchronized (this) {
                if (db == null) {
                    db = new ExportJobDBTopLevel(connectionFactory);
                }
                d = db;
            }
        }
        return d;
    }

    /** Tests: the id source ({@code null} restores {@link JobRequest#newExportJobId}). */
    void setIdsForTesting(LongSupplier ids) {
        this.ids = ids == null ? JobRequest::newExportJobId : ids;
    }

    /** Tests: the v2 directory ({@code null} restores the configured one). */
    private volatile Path v2DirForTesting;

    void setV2DirForTesting(Path dir) {
        this.v2DirForTesting = dir;
    }

    static String site() {
        return VCellServerID.getSystemServerID().toString();
    }

    // ------------------------------------------------------------------ X1

    /** An accepted export: {@code created} (202) or a replay of the same key and body (200). */
    public static final class Accepted {
        private final boolean created;
        private final ExportJob job;

        Accepted(boolean created, ExportJob job) {
            this.created = created;
            this.job = job;
        }

        public boolean created() {
            return created;
        }

        public ExportJob job() {
            return job;
        }
    }

    /** A {@code 429}: the caller already has {@code active} active exports. */
    public static final class TooManyActiveExports extends Exception {
        final int active;

        TooManyActiveExports(int active) {
            super("active exports: " + active);
            this.active = active;
        }
    }

    /** One simulation the body names, with the field that names it and its job indexes. */
    static final class Named {
        private final String field;
        private final String simulationId;
        private final List<Integer> jobIndexes;

        Named(String field, String simulationId, List<Integer> jobIndexes) {
            this.field = field;
            this.simulationId = simulationId;
            this.jobIndexes = jobIndexes;
        }

        String field() {
            return field;
        }

        String simulationId() {
            return simulationId;
        }

        List<Integer> jobIndexes() {
            return jobIndexes;
        }
    }

    /** The fields every family shares (§4.1). */
    static final class Shared {
        private final List<Named> simulations;
        private final List<String> variables;
        private final int beginTimeIndex;
        private final int endTimeIndex;
        private final List<FunctionDefinition> functions;
        private final boolean particles;
        private final ExportLabels labels;

        Shared(List<Named> simulations, List<String> variables, int beginTimeIndex, int endTimeIndex, List<FunctionDefinition> functions, boolean particles, ExportLabels labels) {
            this.simulations = simulations;
            this.variables = variables;
            this.beginTimeIndex = beginTimeIndex;
            this.endTimeIndex = endTimeIndex;
            this.functions = functions;
            this.particles = particles;
            this.labels = labels;
        }

        List<Named> simulations() {
            return simulations;
        }

        List<String> variables() {
            return variables;
        }

        int beginTimeIndex() {
            return beginTimeIndex;
        }

        int endTimeIndex() {
            return endTimeIndex;
        }

        List<FunctionDefinition> functions() {
            return functions;
        }

        boolean particles() {
            return particles;
        }

        ExportLabels labels() {
            return labels;
        }
    }

    static Shared shared(Object body) {
        if (body instanceof TableExportRequest r) {
            List<Named> sims = new ArrayList<>();
            List<TableSimulation> list = r.simulations() == null ? List.of() : r.simulations();
            for (int i = 0; i < list.size(); i++) {
                TableSimulation s = list.get(i);
                List<Integer> jobs = s == null || s.jobIndexes() == null || s.jobIndexes().isEmpty() ? List.of(0) : s.jobIndexes();
                sims.add(new Named("simulations[" + i + "].simulationId", s == null ? null : s.simulationId(), jobs));
            }
            return new Shared(sims, r.variables(), r.beginTimeIndex(), r.endTimeIndex(), r.functions(),
                    r.dataType() == TableDataType.PARTICLES, r.labels());
        }
        if (body instanceof ImageExportRequest r) {
            return new Shared(List.of(new Named("simulationId", r.simulationId(), List.of(r.jobIndex()))), r.variables(),
                    r.beginTimeIndex(), r.endTimeIndex(), r.functions(), false, r.labels());
        }
        if (body instanceof AnimationExportRequest r) {
            return new Shared(List.of(new Named("simulationId", r.simulationId(), List.of(r.jobIndex()))), r.variables(),
                    r.beginTimeIndex(), r.endTimeIndex(), r.functions(), false, r.labels());
        }
        if (body instanceof VolumeExportRequest r) {
            return new Shared(List.of(new Named("simulationId", r.simulationId(), List.of(r.jobIndex()))), r.variables(),
                    r.beginTimeIndex(), r.endTimeIndex(), r.functions(), false, r.labels());
        }
        if (body instanceof N5DatasetExportRequest r) {
            return new Shared(List.of(new Named("simulationId", r.simulationId(), List.of(r.jobIndex()))), r.variables(),
                    r.beginTimeIndex(), r.endTimeIndex(), r.functions(), false, r.labels());
        }
        throw new IllegalArgumentException("not an export request: " + body);
    }

    /** The body's request class for {@code path}, which {@link ExportsResource} reads it as. */
    static Class<?> requestClass(String path) {
        return ExportFormats.family(ExportFormats.fromPath(path)).requestClass();
    }

    /**
     * X1.
     *
     * @param caller         the linked VCell user
     * @param path           the format's path segment
     * @param body           the family request ({@link #requestClass})
     * @param idempotencyKey the header, or null
     * @throws TooManyActiveExports            {@code 429}
     * @throws ProblemException                {@code 400}, {@code 404}, {@code 413}, {@code 422}
     * @throws ServiceUnavailableException     {@code 503}: storage, or the broker refused
     */
    public Accepted create(User caller, String path, Object body, String idempotencyKey)
            throws DataAccessException, SQLException, TooManyActiveExports {
        // 1. the header, the body, its functions: nothing read yet
        List<FieldError> errors = new ArrayList<>();
        if (idempotencyKey != null && !ExportJobTable.isValidClientKey(idempotencyKey)) {
            errors.add(org.vcell.api.mapping.exports.ExportRequestValidator.error(IDEMPOTENCY_KEY, FieldError.INVALID_VALUE,
                    "An idempotency key is 1 to 200 visible ASCII characters, without spaces."));
        }
        errors.addAll(ExportRequestValidator.validate(path, body));
        Shared shared = null;
        if (body != null && requestClass(path).isInstance(body)) {
            shared = shared(body);
            errors.addAll(ClientFunctions.validateFunctions(shared.functions()));
            int jobs = shared.simulations().stream().mapToInt(n -> n.jobIndexes().size()).sum();
            if (jobs > MAX_JOBS) {
                errors.add(org.vcell.api.mapping.exports.ExportRequestValidator.error("simulations", FieldError.TOO_MANY,
                        "At most " + MAX_JOBS + " jobs in all simulations together."));
            }
        }
        throwIfAny(errors);

        // 2. access: every simulation and job, before any storage read
        List<ResolvedDataset> resolved = new ArrayList<>();
        for (Named named : shared.simulations()) {
            resolved.add(resolve(caller, named));
        }
        ResolvedDataset first = resolved.get(0);

        // 3. the time range and the variables, against the first simulation's results
        DatasetInfo info = store.datasetInfo(first);
        errors.addAll(checkAgainstInfo(shared, info));
        throwIfAny(errors);

        // 4. the row
        String request;
        try {
            request = mapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException("could not write the request", e);
        }
        ExportJobDBTopLevel.NewJob newJob = new ExportJobDBTopLevel.NewJob(site(), key(caller.getID()),
                key(first.simulationKey()), key(first.dataSimulationKey()), first.jobIndex(), path, request, idempotencyKey);
        ExportJobDBTopLevel.CreateResult result = db().create(newJob, activeMax, activeStaleAfter(), KEY_WINDOW, ids);
        if (result instanceof ExportJobDBTopLevel.CreateResult.Replayed replayed) {
            ExportJobRecord job = replayed.job();
            if (!job.requestHash().equals(newJob.requestHash()) || !job.format().equals(path)) {
                throw new ProblemException(ProblemType.IDEMPOTENCY_KEY_REUSED, "This Idempotency-Key was used in the "
                        + "last 24 hours for another request; send a new key for a new request.");
            }
            return new Accepted(false, toDto(job, caller));
        }
        if (result instanceof ExportJobDBTopLevel.CreateResult.TooManyActive tooMany) {
            throw new TooManyActiveExports(tooMany.active());
        }
        if (result instanceof ExportJobDBTopLevel.CreateResult.ReferenceGone) {
            throw new ProblemException(ProblemType.NOT_FOUND, "A simulation of this export was deleted meanwhile.");
        }
        ExportJobRecord created = ((ExportJobDBTopLevel.CreateResult.Created) result).job();

        // 5. the message
        try {
            publisher.publish(ExportRequestV2Message.of(created.id(), created.serverID(), path));
        } catch (ExportRequestPublisher.PublishFailedException e) {
            // a refusal, or a timeout after which the broker may still deliver: fail the job only if the export pod
            // has not claimed it meanwhile; if it has, the job is running and the answer is the 202
            boolean failed;
            try {
                failed = db().failIfUnclaimed(created.id(), NOT_QUEUED);
            } catch (Exception f) {
                lg.error("export job {} could not be marked failed", created.id(), f);
                failed = true;   // unknown: the 503 is the safe answer, and the pod's claim decides whether it runs
            }
            if (failed) {
                lg.error("export job {} could not be queued", created.id(), e);
                throw new ServiceUnavailableException(NOT_QUEUED + " Try again later with a new Idempotency-Key.",
                        QUEUE_RETRY_AFTER_SECONDS, e);
            }
            lg.warn("export job {}: its publish did not confirm, but the export pod has claimed it", created.id(), e);
        }
        return new Accepted(true, toDto(created, caller));
    }

    private static void throwIfAny(List<FieldError> errors) {
        if (errors.isEmpty()) {
            return;
        }
        List<FieldError> caps = errors.stream().filter(e -> FieldError.TOO_MANY.equals(e.code())).toList();
        if (!caps.isEmpty()) {
            // every cap answers 413 (CD-48 with CD-106)
            throw new ProblemException(ProblemType.REQUEST_TOO_LARGE, caps.get(0).message(), caps);
        }
        throw new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
    }

    /**
     * Resolves a named simulation with its first job ({@link SimulationDataStore#resolve}: access, the job, results), then
     * checks every other job index against its job count. A refusal names the field in its detail.
     */
    private ResolvedDataset resolve(User caller, Named named) throws DataAccessException, SQLException {
        List<FieldError> invalid = SimulationIds.validate(named.field(), named.simulationId());
        if (!invalid.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, invalid.get(0).message(), invalid);
        }
        KeyValue key = new KeyValue(named.simulationId());
        ResolvedDataset dataset;
        try {
            dataset = store.resolve(caller, key, named.jobIndexes().get(0));
        } catch (ProblemException e) {
            throw new ProblemException(e.type(), e.detail() + " (" + named.field() + ")", e.errors(), e);
        }
        int jobCount = store.jobCount(key);
        for (int job : named.jobIndexes()) {
            if (job >= jobCount) {
                throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + key + " has no job " + job + " ("
                        + named.field() + ").");
            }
        }
        return dataset;
    }

    /** The time range and the variable names against the first simulation's {@code info} (§4.8). */
    static List<FieldError> checkAgainstInfo(Shared shared, DatasetInfo info) {
        List<FieldError> e = new ArrayList<>();
        int times = info.times() == null ? 0 : info.times().size();
        if (shared.beginTimeIndex() >= times) {
            e.add(org.vcell.api.mapping.exports.ExportRequestValidator.error("beginTimeIndex", FieldError.OUT_OF_RANGE, "The results have " + times + " times."));
        }
        if (shared.endTimeIndex() >= times) {
            e.add(org.vcell.api.mapping.exports.ExportRequestValidator.error("endTimeIndex", FieldError.OUT_OF_RANGE, "The results have " + times + " times."));
        }
        if (!shared.particles() && shared.variables() != null) {
            Set<String> names = new HashSet<>();
            if (info.variables() != null) {
                for (DatasetVariable v : info.variables()) {
                    names.add(v.name());
                }
            }
            if (shared.functions() != null) {
                for (FunctionDefinition f : shared.functions()) {
                    if (f != null && f.name() != null) {
                        names.add(f.name());
                    }
                }
            }
            for (int i = 0; i < shared.variables().size(); i++) {
                String v = shared.variables().get(i);
                if (!names.contains(v)) {
                    e.add(org.vcell.api.mapping.exports.ExportRequestValidator.error("variables[" + i + "]", FieldError.UNKNOWN_NAME,
                            "Not a variable or function of the results, or of 'functions'."));
                }
            }
        }
        return e;
    }

    // ------------------------------------------------------------------ X2

    /** X2: the caller's job, or {@code 404}. */
    public ExportJob get(User caller, String exportJobId) throws DataAccessException, SQLException {
        return toDto(own(caller, exportJobId), caller);
    }

    /** The job, if the caller created it on this site; {@code 404 not-found} otherwise, whoever asks (EX-7). */
    private ExportJobRecord own(User caller, String exportJobId) throws DataAccessException, SQLException {
        long id = parseId(exportJobId);
        ExportJobRecord job = id <= 0 ? null : db().get(id, site());
        if (job == null || job.ownerKey() != key(caller.getID())) {
            throw new ProblemException(ProblemType.NOT_FOUND, "No such export job.");
        }
        return job;
    }

    /** A decimal id from 1, or -1. */
    static long parseId(String exportJobId) {
        if (exportJobId == null || exportJobId.isEmpty() || exportJobId.length() > 19) {
            return -1;
        }
        for (int i = 0; i < exportJobId.length(); i++) {
            char c = exportJobId.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
        }
        try {
            return Long.parseLong(exportJobId);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The {@code ETag} of a job's representation: changes whenever anything X2 answers does. */
    String version(ExportJob job) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(job));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    ExportJob toDto(ExportJobRecord job, User owner) {
        ExportJobState state = switch (job.state()) {
            case ASSEMBLING -> ExportJobState.ASSEMBLING;
            case STARTED -> ExportJobState.STARTED;
            case PROGRESS -> ExportJobState.PROGRESS;
            case COMPLETED -> ExportJobState.COMPLETED;
            case FAILED -> ExportJobState.FAILED;
            case UNKNOWN -> ExportJobState.UNKNOWN;
        };
        String id = Long.toString(job.id());
        boolean n5 = ExportFormats.path(cbit.vcell.export.server.ExportFormat.N5).equals(job.format());
        ExportJobMapper.Output output = ExportJobMapper.Output.none();
        if (job.state() == ExportJobRecord.State.COMPLETED && job.fileName() != null) {
            if (n5) {
                String base = s3ExportBaseUrl.map(b -> b.endsWith("/") ? b.substring(0, b.length() - 1) : b).orElse("");
                output = ExportJobMapper.Output.n5(base + "/n5Data/" + job.fileName());
            } else {
                output = ExportJobMapper.Output.file(job.fileName(), job.fileBytes() == null ? 0 : job.fileBytes(),
                        mediaType(job.fileName()), fileLocation(id, job.fileName()));
            }
        }
        String dataId = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(Long.toString(job.dataSimKey())),
                owner), job.jobIndex()).getID();
        return ExportJobMapper.toDto(id, Long.toString(job.simKey()), job.jobIndex(), dataId, job.format(), state,
                job.progress(), job.problem(), time(job.createDate()), time(job.updateDate()), time(job.expireDate()),
                output, labels(job));
    }

    /** The request's labels, read back from the stored request. */
    private ExportLabels labels(ExportJobRecord job) {
        try {
            JsonNode labels = mapper.readTree(job.request()).get("labels");
            return labels == null || labels.isNull() ? null : mapper.treeToValue(labels, ExportLabels.class);
        } catch (Exception e) {
            lg.warn("export job {}: unreadable labels in the stored request", job.id(), e);
            return null;
        }
    }

    static OffsetDateTime time(LocalDateTime t) {
        return t == null ? null : t.atZone(ZoneId.systemDefault()).toOffsetDateTime();
    }

    static String fileLocation(String exportJobId, String fileName) {
        return ApiV2.PATH + "/data/exports/" + exportJobId + "/file/" + fileName;
    }

    /** By the file's extension (§4.5). */
    static String mediaType(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        Map<String, String> types = new LinkedHashMap<>();
        types.put(".zip", "application/zip");
        types.put(".hdf5", "application/x-hdf5");
        types.put(".h5", "application/x-hdf5");
        types.put(".mov", "video/quicktime");
        types.put(".gif", "image/gif");
        types.put(".jpg", "image/jpeg");
        types.put(".jpeg", "image/jpeg");
        for (Map.Entry<String, String> t : types.entrySet()) {
            if (name.endsWith(t.getKey())) {
                return t.getValue();
            }
        }
        return "application/octet-stream";
    }

    // ------------------------------------------------------------------ X3

    /** A file X3 may send: where it is, its size and modification time, as stat'ed on a storage worker. */
    public static final class Download {
        private final Path file;
        private final String fileName;
        private final String mediaType;
        private final long size;
        private final long modified;

        Download(Path file, String fileName, String mediaType, long size, long modified) {
            this.file = file;
            this.fileName = fileName;
            this.mediaType = mediaType;
            this.size = size;
            this.modified = modified;
        }

        public Path file() {
            return file;
        }

        public String fileName() {
            return fileName;
        }

        public String mediaType() {
            return mediaType;
        }

        public long size() {
            return size;
        }

        public long modified() {
            return modified;
        }

        /** The {@code ETag} (§4.5: id, size, mtime). */
        public String version(long exportJobId) {
            return Long.toHexString(exportJobId) + "-" + Long.toHexString(size) + "-" + Long.toHexString(modified);
        }
    }

    /**
     * X3's checks, in order: the caller's job ({@code 404}); not N5 ({@code 404}: read in place); read access on every
     * simulation the export read, re-checked now (EX-7, {@code 404}: a creator who lost access learns nothing more);
     * the file name, once the job has one ({@code 404}); completed ({@code 409 not-complete}); not expired
     * ({@code 410 export-expired}); then the file, stat'ed on a storage worker (gone: {@code 410}).
     */
    public Download download(User caller, String exportJobId, String fileName) throws DataAccessException, SQLException {
        ExportJobRecord job = own(caller, exportJobId);
        if (ExportFormats.path(cbit.vcell.export.server.ExportFormat.N5).equals(job.format())) {
            throw new ProblemException(ProblemType.NOT_FOUND, "An N5 export has no file: it is read in place, at its n5 "
                    + "location.");
        }
        for (KeyValue sim : simulationsOf(job)) {
            if (!store.canReadResults(caller, sim)) {
                throw new ProblemException(ProblemType.NOT_FOUND, "No such export job.");
            }
        }
        if (job.fileName() != null && !job.fileName().equals(fileName)) {
            throw new ProblemException(ProblemType.NOT_FOUND, "The export has no file of this name.");
        }
        if (job.state() != ExportJobRecord.State.COMPLETED) {
            throw new ProblemException(ProblemType.NOT_COMPLETE, job.state() == ExportJobRecord.State.FAILED
                    ? "The export failed; it has no file." : "The export has not completed yet.");
        }
        if (job.fileName() == null || (job.expireDate() != null && job.expireDate().isBefore(LocalDateTime.now()))) {
            throw new ProblemException(ProblemType.EXPORT_EXPIRED, "The export's file was removed after its retention "
                    + "time; export again.");
        }
        Path dir = exportDir();
        Path file = dir.resolve(Long.toString(job.id())).resolve(job.fileName()).normalize();
        if (!file.getParent().equals(dir.resolve(Long.toString(job.id())).normalize())) {
            throw new ProblemException(ProblemType.NOT_FOUND, "The export has no file of this name.");
        }
        long[] stat = store.onStorageWorker("export file " + job.id(), () -> {
            if (!Files.isRegularFile(file)) {
                return null;
            }
            return new long[]{Files.size(file), Files.getLastModifiedTime(file).toMillis()};
        });
        if (stat == null) {
            throw new ProblemException(ProblemType.EXPORT_EXPIRED, "The export's file was removed; export again.");
        }
        return new Download(file, job.fileName(), mediaType(job.fileName()), stat[0], stat[1]);
    }

    /** Every simulation the stored request names (a table export's all, any other's one). */
    List<KeyValue> simulationsOf(ExportJobRecord job) {
        Object body;
        try {
            body = mapper.readValue(job.request(), requestClass(job.format()));
        } catch (Exception e) {
            // a request this build cannot read is a server fault: refuse rather than check fewer simulations than
            // the export read
            lg.error("export job {}: unreadable stored request", job.id(), e);
            throw new IllegalStateException("export job " + job.id() + ": its stored request cannot be read", e);
        }
        List<KeyValue> keys = new ArrayList<>();
        keys.add(new KeyValue(Long.toString(job.simKey())));
        for (Named n : shared(body).simulations()) {
            if (n.simulationId() != null && !keys.contains(new KeyValue(n.simulationId()))) {
                keys.add(new KeyValue(n.simulationId()));
            }
        }
        return keys;
    }

    Path exportDir() {
        Path testing = v2DirForTesting;
        if (testing != null) {
            return testing.toAbsolutePath().normalize();
        }
        return Paths.get(v2Dir.orElseThrow(() -> new IllegalStateException(V2_DIR_SETTING + " is not set")))
                .toAbsolutePath().normalize();
    }

    /** A file chunk, read on a storage worker. */
    byte[] readChunk(java.nio.channels.FileChannel channel, long position, int length, long exportJobId)
            throws DataAccessException {
        return store.onStorageWorker("export file " + exportJobId + " at " + position, () -> {
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(length);
            long at = position;
            while (buffer.hasRemaining()) {
                int n = channel.read(buffer, at);
                if (n < 0) {
                    break;
                }
                at += n;
            }
            byte[] bytes = new byte[buffer.position()];
            buffer.flip();
            buffer.get(bytes);
            return bytes;
        });
    }

    /**
     * Opens the file on a storage worker. When the worker answers only after the caller gave up (a timeout: the
     * worker is not interrupted), whichever of the two comes second closes the channel, so it never leaks.
     */
    java.nio.channels.FileChannel open(Path file, long exportJobId) throws DataAccessException {
        java.util.concurrent.atomic.AtomicReference<java.nio.channels.FileChannel> opened = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicInteger state = new java.util.concurrent.atomic.AtomicInteger(OPEN_PENDING);
        try {
            return store.onStorageWorker("open export file " + exportJobId, () -> {
                java.nio.channels.FileChannel channel = openForTesting.open(file);
                opened.set(channel);
                if (!state.compareAndSet(OPEN_PENDING, OPEN_HANDED)) {
                    channel.close();   // the caller gave up
                    return null;
                }
                return channel;
            });
        } catch (RuntimeException e) {
            if (!state.compareAndSet(OPEN_PENDING, OPEN_ABANDONED)) {
                closeQuietly(opened.get());   // opened just as the caller gave up
            }
            throw e;
        }
    }

    private static final int OPEN_PENDING = 0;
    private static final int OPEN_HANDED = 1;
    private static final int OPEN_ABANDONED = 2;

    /** Opens a file for reading; replaceable in tests (a slow open). */
    @FunctionalInterface
    interface FileOpener {
        java.nio.channels.FileChannel open(Path file) throws java.io.IOException;
    }

    private volatile FileOpener openForTesting = f -> java.nio.channels.FileChannel.open(f, java.nio.file.StandardOpenOption.READ);

    void setFileOpenerForTesting(FileOpener opener) {
        this.openForTesting = opener != null ? opener
                : f -> java.nio.channels.FileChannel.open(f, java.nio.file.StandardOpenOption.READ);
    }

    private static void closeQuietly(java.nio.channels.FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (java.io.IOException e) {
                lg.debug("closing an abandoned export file", e);
            }
        }
    }

    static long key(KeyValue key) {
        return Long.parseLong(key.toString());
    }
}
