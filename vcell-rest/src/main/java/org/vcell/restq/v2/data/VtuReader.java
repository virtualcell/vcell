package org.vcell.restq.v2.data;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.ExecutionError;
import com.google.common.util.concurrent.UncheckedExecutionException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuFunctionNotEvaluatedException;
import org.vcell.vis.io.VtuVarInfo;

/**
 * Reads the VTU family of the 3D viewer's thin v2 data endpoints (docs/api-v2-3d-viewer-data-design.md §4 V1-V3, §6,
 * §7; build step 4), for {@link SimulationDataStore}: the same {@code DataSetControllerImpl} methods RPC D21-D23 call,
 * in-process, on the data area's storage workers, after the same resolution as every data endpoint.
 *
 * <ul>
 *   <li><b>V1, variables</b>: RPC {@code getVtuVarInfos} with an empty {@code OutputContext} (the only live caller
 *       sends one), cached by the dataset's {@code resultsVersion}; also where V3 looks its variable up, so the server
 *       never takes a variable's expression from the client.</li>
 *   <li><b>V2, meshes</b>: RPC {@code getEmptyVtuMeshFiles}, written into the pod's scratch directory, never into
 *       storage ({@link VtuScratch}, VD-1), once per (dataset version, time index). Over {@code vtu-max-bytes} is
 *       {@code 413}: checked from the files' sizes before they are read, and after a first write before they are
 *       sent.</li>
 *   <li><b>V3, values</b>: RPC {@code getVtuMeshData}, reading the index files V2 writes (written first when missing),
 *       Chombo's sentinel missing as in {@code field-values}; {@code field-max-values} and the JSON cap apply.</li>
 * </ul>
 *
 * <p><b>Memory.</b> V2 and V3 hold a reservation of {@code inflight-bytes} ({@link ByteReservations}) shared with every
 * data read, so the D-20 weights apply (1 token per 8 MB reserved, D20-5) with no new route weight: a size not known
 * before the read (a first write; any VTU variable, whose count is the VTU mesh's) is reserved at its bound, at most a
 * quarter of the budget, and resized to what was read.
 *
 * <p><b>Versions.</b> V1's from the {@code resultsVersion}; V2's {@code meshVersion} from the {@code stat}s of the
 * files the mesh is built from (Chombo's {@code .mesh.hdf5}, moving boundary's {@code .h5}), the time index and
 * {@link #GENERATOR}; V3's from the {@code meshVersion}, the variable and that time's data files.
 */
public final class VtuReader {

    private static final Logger lg = LogManager.getLogger(VtuReader.class);

    /** Changes whenever the VTU writers or this representation change: every V2 and V3 version changes. */
    static final String GENERATOR = "vtu/1";

    /** How many datasets' variable lists are cached. */
    static final int VARIABLES_CACHE_ENTRIES = 1_000;

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final Supplier<ByteReservations> reservations;
    private final FieldReader.InfoSource infos;
    private final Supplier<VtuScratch> scratch;
    private final long vtuMaxBytes;
    private final long fieldMaxValues;
    private final long jsonMaxValues;
    private final int batchValues;
    private final Cache<String, VtuVarInfo[]> variables = CacheBuilder.newBuilder()
            .maximumSize(VARIABLES_CACHE_ENTRIES).expireAfterWrite(20, TimeUnit.MINUTES).build();

    /**
     * @param vtuMaxBytes    {@code vcell.api.data.vtu-max-bytes}: the most VTU bytes one V2 response carries
     * @param fieldMaxValues {@code vcell.api.data.field-max-values}
     * @param jsonMaxValues  {@code vcell.api.data.json-max-values}
     */
    public VtuReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                     Supplier<ByteReservations> reservations, FieldReader.InfoSource infos, Supplier<VtuScratch> scratch,
                     long vtuMaxBytes, long fieldMaxValues, long jsonMaxValues, int batchValues) {
        if (vtuMaxBytes < 1 || fieldMaxValues < 1 || jsonMaxValues < 0 || batchValues < 1) {
            throw new IllegalArgumentException("VTU limits must be positive");
        }
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.infos = infos;
        this.scratch = scratch;
        this.vtuMaxBytes = vtuMaxBytes;
        this.fieldMaxValues = fieldMaxValues;
        this.jsonMaxValues = jsonMaxValues;
        this.batchValues = batchValues;
    }

    // ------------------------------------------------------------------ V1

    /** The variables of the dataset's VTU meshes and their version (the {@code ETag}). */
    public VtuVariables variables(ResolvedDataset dataset) throws DataAccessException {
        return onStorage(dataset, "VTU variables of " + dataset, () -> {
            DatasetInfo info = served(dataset);
            return VtuMapper.toDto(info.resultsVersion(), variablesOf(dataset, info));
        });
    }

    /** The {@code ETag} {@link #variables} would answer, from the dataset's cached {@code info}; nothing else is read. */
    public String variablesVersion(ResolvedDataset dataset) throws DataAccessException {
        return onStorage(dataset, "VTU variables version of " + dataset, () -> variablesVersion(served(dataset)));
    }

    private static String variablesVersion(DatasetInfo info) {
        return variablesTag(info.resultsVersion());
    }

    /** V1's {@code ETag}, from the results' version its answer carries. */
    public static String variablesTag(String resultsVersion) {
        return hash("vtu-variables/1", resultsVersion);
    }

    /** The dataset's {@code VtuVarInfo[]}, cached by its {@code resultsVersion}. */
    private VtuVarInfo[] variablesOf(ResolvedDataset dataset, DatasetInfo info) throws DataAccessException {
        String key = dataset.storageKey() + "/" + dataset.jobIndex() + "/" + info.resultsVersion();
        try {
            return variables.get(key, () -> {
                VtuVarInfo[] v = storage.get().vtuVariables(dataset.dataIdentifier(), info.format());
                return v == null ? new VtuVarInfo[0] : v;
            });
        } catch (ExecutionException | UncheckedExecutionException | ExecutionError e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof DataAccessException dae) {
                throw dae;
            }
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new DataAccessException("could not list the VTU variables of " + dataset + ": " + cause.getMessage(), cause);
        }
    }

    // ------------------------------------------------------------------ V2

    /**
     * The VTU meshes of saved time {@code timeIndex}, holding the response's reservation (the caller releases it,
     * {@link VtuMeshRead}).
     *
     * @throws ProblemException {@code validation-failed} ({@code unsupported-format}, {@code out-of-range}),
     *                          {@code too-large}, {@code no-results}, or {@code 503}
     */
    public VtuMeshRead meshes(ResolvedDataset dataset, int timeIndex, BulkRepresentations.Form form) throws DataAccessException {
        String what = "VTU meshes at time index " + timeIndex + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                DatasetInfo info = served(dataset);
                requireValid(VtuMapper.validate(info, timeIndex, true));
                DatasetStorage store = storage.get();
                SimResampleInfoProvider id = dataset.dataIdentifier();
                String meshVersion = meshVersion(dataset, store, timeIndex);
                Path dir = scratch.get().timeDirectory(dataset, info.resultsVersion(), timeIndex);
                VtuFileContainer container;
                boolean generated;
                long existing = -1;
                if (Files.isDirectory(dir)) {
                    try {
                        existing = vtuBytes(dir);
                    } catch (DataAccessException e) {
                        existing = -1;   // swept meanwhile: written again below
                    }
                }
                if (existing >= 0) {
                    // written before: refused over the cap from the files' sizes, before they are read
                    reserveFor(reservation, requireWithinVtuMax(existing, form));
                    VtuScratch.Generated<VtuFileContainer> g = scratch.get().ensure(dataset, info.resultsVersion(), timeIndex,
                            d -> store.vtuMeshes(id, info.format(), timeIndex, d));
                    container = g.written() != null ? g.written() : store.vtuMeshes(id, info.format(), timeIndex, g.directory());
                    generated = g.generated();
                } else {
                    // a first write: its size is known once written; reserved at its bound, at most a quarter
                    reservation.resize(Math.min(quarter(reservation), 2 * (form == BulkRepresentations.Form.JSON
                            ? Math.min(vtuMaxBytes, jsonMaxBytes()) : vtuMaxBytes)));
                    VtuScratch.Generated<VtuFileContainer> g = scratch.get().ensure(dataset, info.resultsVersion(), timeIndex,
                            d -> store.vtuMeshes(id, info.format(), timeIndex, d));
                    long bytes = requireWithinVtuMax(vtuBytes(g.directory().toPath()), form);
                    reserveFor(reservation, bytes);
                    container = g.written() != null ? g.written() : store.vtuMeshes(id, info.format(), timeIndex, g.directory());
                    generated = g.generated();
                }
                long bytes = 0;
                for (VtuFileContainer.VtuMesh m : container.getVtuMeshes()) {
                    bytes += m.vtuMeshContents == null ? 0 : m.vtuMeshContents.length;
                }
                requireWithinVtuMax(bytes, form);
                reserveFor(reservation, bytes);
                lg.debug("{}: {} bytes of VTU, {}", what, bytes, generated ? "generated" : "from scratch");
                return new VtuMeshRead(container, timeIndex, meshVersion, generated, reservation);
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /** The {@code meshVersion} {@link #meshes} would answer, after the checks that they are served, from {@code stat}s. */
    public String meshesVersion(ResolvedDataset dataset, int timeIndex) throws DataAccessException {
        return onStorage(dataset, "VTU meshes version of " + dataset, () -> {
            DatasetInfo info = served(dataset);
            requireValid(VtuMapper.validate(info, timeIndex, true));
            return meshVersion(dataset, storage.get(), timeIndex);
        });
    }

    private static String meshVersion(ResolvedDataset dataset, DatasetStorage store, int timeIndex) throws DataAccessException {
        return hash(GENERATOR, "meshes", dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), store.meshFingerprint(dataset.dataIdentifier()), Integer.toString(timeIndex));
    }

    /** The bytes of the {@code .vtu} files in a time directory (the index files are not sent). */
    static long vtuBytes(Path dir) throws DataAccessException {
        try (Stream<Path> files = Files.list(dir)) {
            long total = 0;
            for (Path p : (Iterable<Path>) files::iterator) {
                if (p.getFileName().toString().endsWith(".vtu")) {
                    total += Files.size(p);
                }
            }
            return total;
        } catch (IOException e) {
            throw new DataAccessException("could not list the VTU files of " + dir + ": " + e.getMessage(), e);
        }
    }

    private long requireWithinVtuMax(long bytes, BulkRepresentations.Form form) {
        if (bytes > vtuMaxBytes) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The VTU meshes are " + bytes + " bytes, more than the "
                    + vtuMaxBytes + " one response may carry.");
        }
        if (form == BulkRepresentations.Form.JSON && bytes > jsonMaxBytes()) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The VTU meshes are " + bytes + " bytes, over the JSON "
                    + "limit of " + jsonMaxBytes() + ". Ask for them as " + ArrowStream.MEDIA_TYPE + " (the Accept header).");
        }
        return bytes;
    }

    /** The JSON form's byte cap: as many bytes as {@code json-max-values} float64 values. */
    long jsonMaxBytes() {
        return 8 * jsonMaxValues;
    }

    /** The response holds the files' bytes on the heap and their Arrow copy off it. */
    private static void reserveFor(ByteReservations.Reservation reservation, long vtuBytes) {
        reservation.resize(2 * vtuBytes + 64 * 1024);
    }

    // ------------------------------------------------------------------ V3

    /**
     * The values of VTU variable {@code (variable, domain)} at {@code timeIndex} for a response in {@code form}, holding
     * the response's reservation (the caller releases it, {@link VtuFieldRead}).
     *
     * @throws ProblemException {@code validation-failed} ({@code unsupported-format}, {@code out-of-range},
     *                          {@code unknown-name}, {@code unsupported-variable}), {@code too-large},
     *                          {@code no-results}, or {@code 503}
     */
    public VtuFieldRead fieldValues(ResolvedDataset dataset, String variable, String domain, int timeIndex,
                                    BulkRepresentations.Form form) throws DataAccessException {
        String what = "VTU values of " + variable + " (" + domain + ") at time index " + timeIndex + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                DatasetInfo info = served(dataset);
                requireValid(VtuMapper.validate(info, timeIndex, false));
                VtuVarInfo var = variable(dataset, info, variable, domain);
                DatasetStorage store = storage.get();
                SimResampleInfoProvider id = dataset.dataIdentifier();
                double time = info.times().get(timeIndex);
                String valuesVersion = valuesVersion(dataset, store, info, var, timeIndex, time, form);
                // Chombo's index files are its one mesh's (time 0); a moving boundary's are per time
                int meshTime = info.format() == ResultsFormat.CHOMBO ? 0 : timeIndex;
                // the size is the VTU mesh's, known after the read: reserved at its bound, at most a quarter
                long bound = Math.min(fieldMaxValues, form == BulkRepresentations.Form.JSON ? jsonMaxValues : fieldMaxValues);
                reservation.resize(Math.min(quarter(reservation), responseBytes(bound, form)));
                File dir = scratch.get().ensure(dataset, info.resultsVersion(), meshTime,
                        d -> store.vtuMeshes(id, info.format(), meshTime, d)).directory();
                double[] values;
                try {
                    values = store.vtuFieldValues(id, info.format(), var, time, dir);
                } catch (DataAccessException e) {
                    VtuFunctionNotEvaluatedException notEvaluated = notEvaluated(e);
                    if (notEvaluated == null) {
                        throw e;
                    }
                    // the reason in the detail too: the desktop's message carries the detail, not the field errors'
                    FieldError error = VtuMapper.notEvaluated(var, notEvaluated.getMessage());
                    throw new ProblemException(ProblemType.VALIDATION_FAILED, error.message(), List.of(error));
                }
                if (values == null) {
                    throw new ProblemException(ProblemType.VALIDATION_FAILED, "'" + variable + "' has no VTU values here.",
                            List.of(VtuMapper.noValues(var)));
                }
                if (values.length > fieldMaxValues) {
                    throw new ProblemException(ProblemType.TOO_LARGE, "The variable has " + values.length
                            + " values, more than the " + fieldMaxValues + " one response may carry. Export the results instead.");
                }
                if (form == BulkRepresentations.Form.JSON && values.length > jsonMaxValues) {
                    throw new ProblemException(ProblemType.TOO_LARGE, "The variable has " + values.length + " values, over "
                            + "the JSON limit of " + jsonMaxValues + ". Ask for it as " + ArrowStream.MEDIA_TYPE
                            + " (the Accept header).");
                }
                reservation.resize(responseBytes(values.length, form));
                BitSet missing = VtuMapper.missingOf(values, info.format());
                return new VtuFieldRead(variable, domain, timeIndex, time, valuesVersion, values, missing, reservation,
                        batchValues);
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /** The function the VTU writers refused to evaluate behind {@code e} (a {@code 400}, not a {@code 500}), or null. */
    static VtuFunctionNotEvaluatedException notEvaluated(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof VtuFunctionNotEvaluatedException n) {
                return n;
            }
        }
        return null;
    }

    /** The {@code ETag} {@link #fieldValues} would answer, after the same checks, from {@code stat}s only. */
    public String fieldValuesVersion(ResolvedDataset dataset, String variable, String domain, int timeIndex,
                                     BulkRepresentations.Form form) throws DataAccessException {
        return onStorage(dataset, "VTU values version of " + dataset, () -> {
            DatasetInfo info = served(dataset);
            requireValid(VtuMapper.validate(info, timeIndex, false));
            VtuVarInfo var = variable(dataset, info, variable, domain);
            return valuesVersion(dataset, storage.get(), info, var, timeIndex, info.times().get(timeIndex), form);
        });
    }

    private VtuVarInfo variable(ResolvedDataset dataset, DatasetInfo info, String variable, String domain)
            throws DataAccessException {
        VtuVarInfo var = VtuMapper.find(variablesOf(dataset, info), variable, domain);
        if (var == null) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "No VTU variable '" + variable + "' in '" + domain + "'.",
                    List.of(VtuMapper.unknownVariable(variable, domain)));
        }
        return var;
    }

    private static String valuesVersion(ResolvedDataset dataset, DatasetStorage store, DatasetInfo info, VtuVarInfo var,
                                        int timeIndex, double time, BulkRepresentations.Form form) throws DataAccessException {
        int meshTime = info.format() == ResultsFormat.CHOMBO ? 0 : timeIndex;
        return hash(GENERATOR, "values", meshVersion(dataset, store, meshTime), var.name, var.domainName,
                Integer.toString(timeIndex), Double.toString(time),
                store.timeFingerprint(dataset.dataIdentifier(), time, var.functionExpression != null), form.name());
    }

    /** The values' array, their mask and the response's form (JSON's boxed values, or Arrow's batch). */
    private long responseBytes(long values, BulkRepresentations.Form form) {
        long response = form == BulkRepresentations.Form.JSON ? FieldReader.JSON_BYTES_PER_VALUE * values
                : FieldReader.arrowVectorBytes(values, batchValues, 8);
        return 8 * values + values / 8 + 64 + response;
    }

    // ------------------------------------------------------------------ shared

    /**
     * The dataset's info, if its results have VTU meshes here ({@code info.outputs.vtu}); {@code unsupported-format}
     * otherwise, before any VTU read: a Chombo run saved only in VCell's format included, which RPC's VTU paths fail on
     * with a {@code RuntimeException}.
     */
    private DatasetInfo served(ResolvedDataset dataset) throws DataAccessException {
        DatasetInfo info = infos.info(dataset);
        if (!VtuMapper.hasVtu(info)) {
            requireValid(List.of(VtuMapper.noVtu(info)));
        }
        return info;
    }

    private static void requireValid(List<FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
        }
    }

    private static long quarter(ByteReservations.Reservation reservation) {
        return Math.max(1, reservation.capacity() / 4);
    }

    /** Empties the variables cache (tests). */
    void clearCache() {
        variables.invalidateAll();
    }

    static String hash(String... parts) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    private <T> T onStorage(ResolvedDataset dataset, String what, Callable<T> read) throws DataAccessException {
        DatasetStorage store = storage.get();
        DataStorageWorkers w = workers.get();
        return ResultsInProgress.guard(dataset, () -> w.call(dataset.share(), what, () -> store.onPrimary(dataset.dataIdentifier()) ? read.call() : w.onSecondary(what, read)));
    }
}
