package org.vcell.api.messaging;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.data.Particles;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetInfoMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.api.mapping.data.ParticlesMapper;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.RetryAfterHttpClient;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.PDEDataInfo;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solvers.CartesianMesh;

/**
 * The desktop's reads of simulation results and field data over {@code /api/v2/data} (field values step 9 with dataset
 * metadata step 7, and field values step 10 with dataset metadata step 8 for field data:
 * docs/api-v2-field-values-mesh-design.md §6.1, docs/api-v2-dataset-metadata-design.md §5.1).
 * {@code LocalDataSetControllerMessaging} delegates these eight {@code DataSetController} methods here; the viewers
 * above it do not change.
 *
 * <p><b>What goes over v2</b>, for a {@link VCSimulationDataIdentifier}:
 * <ul>
 *   <li>D1 {@link #getDataIdentifiers}, D2 {@link #getDataSetTimes}, D3 {@link #getFunctions}, D14
 *       {@link #getParticleDataExists}, D24 {@link #getVtuTimes}: {@code GET …/info} (#1), the desktop's
 *       {@code OutputContext} functions appended to D1 and D3 as {@code SimulationData} appends them (DM §2.6), for
 *       spatial results only (RPC reads no {@code OutputContext} for ODE, rules or Langevin results);</li>
 *   <li>D5 {@link #getMesh}: #4, and for a finite volume mesh #5 and #6 with every column, rebuilt by
 *       {@link MeshMapper#toCartesianMesh};</li>
 *   <li>D15 {@link #getSimDataBlock}: #7 for a stored variable or stored function, #8 for one of the
 *       {@code OutputContext}'s functions, sending only that function and the {@code OutputContext} functions it uses
 *       (FM §9 row 9: #8 checks every function of its body);</li>
 *   <li>D13 {@link #getParticleDataBlock}: #9.</li>
 * </ul>
 * For an {@link ExternalDataIdentifier} (field data, exact class; FM §9 row 10), the same methods over the same
 * mappers and caches, under {@code {fd}} = {@code /api/v2/data/field-data/{id}}: D1, D2, D3, D14, D24 from
 * {@code GET {fd}/info} (DM #2; a copy of a simulation's results lists the functions copied with it, decided
 * 2026-12-04, option (a)), D5 from {@code {fd}/meshes/0} and its two element tables, D15 of a stored variable or stored
 * function from {@code GET {fd}/field-values}. There is no {@code POST …/field-values/query} and no particles under
 * {@code {fd}} (FM §2.1), so D15 of an {@code OutputContext} function not stored with the field data (the field data
 * viewer's output functions) and D13 stay on RPC, their only path.
 *
 * <p><b>What stays on RPC</b>, its only path (no v2 endpoint serves it): every other identifier (merged datasets,
 * DM-16; old-style identifiers), results formats without fields or a mesh here
 * (COMSOL, non-spatial results), Chombo meshes (FM-8), variables of kinds without field values here (post-processing,
 * contour, and the rest outside {@link FieldValuesMapper#FIELD_KINDS}) and stored post-processing functions, and a
 * finite volume mesh the server answers {@code 400 unsupported-mesh} for (contour elements, no regions: FM §2.6). The
 * facade decides from the cached {@code DatasetInfo} (its {@code format}, a variable's {@code kind} and
 * {@code functionOrigin}, the mesh's {@code kind}).
 *
 * <p><b>No RPC fallback and no capability check</b> (plan D-25). A v2 failure, a transport failure, a timeout, a
 * {@code 5xx}, a {@code 503}, a {@code 401} or a {@code 400}, is reported as a {@link DataAccessException} and never
 * repeated over RPC; a {@code 401} is not retried after a token refresh. A {@code 404} ({@code not-found},
 * {@code no-results}) is final: an {@link ObjectNotFoundException} or the plain {@link DataAccessException} the viewers
 * show for missing data.
 *
 * <p><b>Arrow</b> (FM-16, §6.1): #5-#9 are read as Arrow IPC streams through {@link ArrowStream#read}, which checks the
 * declared row count. A JVM started without {@code --add-opens=java.base/java.nio=ALL-UNNAMED} cannot read them, and
 * every such read fails with {@link #ARROW_MISSING} (no JSON or RPC fallback).
 *
 * <p><b>Caches</b> (FM §5.3, DM §4.3), per facade (one per connection):
 * <ul>
 *   <li>the last {@code DatasetInfo} per dataset with its {@code ETag}. The metadata calls revalidate it with
 *       {@code If-None-Match} once it is older than {@link #INFO_FRESH_MILLIS}, so the four calls of a viewer opening a
 *       dataset are one request and each {@code getDataSetTimes} of a live run one revalidation. The bulk reads use the
 *       cached one and revalidate only when it lacks what they need (a time, a mesh) or the answer is of another
 *       time;</li>
 *   <li>meshes of at most {@link #MESH_ENTRIES} datasets within {@link #MESH_CACHE_BYTES}, weighed by
 *       {@link #meshWeight} from their element counts, with the mesh's {@code ETag}: each {@code getMesh} revalidates #4,
 *       and a {@code 304} answers with the mesh already rebuilt;</li>
 *   <li>fields of #7, {@link #FIELD_CACHE_BYTES} by weight, least recently used first, keyed by (dataset, variable,
 *       time index) with their {@code ETag}: a read revalidates, and a {@code 304} answers from the cache (the
 *       duplicate block read when a dataset opens is one {@code 304}). <b>#8 is not cached</b>: its answer has no
 *       {@code ETag} (§5.2), so a cached copy could not be revalidated and would outlive a re-run of the simulation;
 *       the server's field cache already keys it by the functions' hash, so a repeat costs the transfer, not a storage
 *       read or an evaluation.</li>
 * </ul>
 *
 * <p><b>Measurement switch.</b> The JVM system property {@value #SWITCH_PROPERTY} (default {@code true}) set to
 * {@code false} sends these eight methods to RPC as before this step. It exists only for the A/B measurement of the
 * desktop path (FM §7.4 item 2), is read on each call, and is not a fallback: nothing switches it on a failure.
 *
 * <p><b>Timing.</b> Each v2 call logs one line (requests, bytes on the wire, milliseconds) at debug level, or at info
 * level when the JVM system property {@value #TIMING_PROPERTY} is {@code true} (§7.4).
 */
public final class SimulationDataV2Facade {

    private static final Logger lg = LogManager.getLogger(SimulationDataV2Facade.class);

    /** The measurement switch (see the class comment): {@code false} sends these methods to RPC. Default true. */
    public static final String SWITCH_PROPERTY = "vcell.desktop.dataV2";

    /** {@code true}: the per-call timing lines at info level instead of debug. */
    public static final String TIMING_PROPERTY = "vcell.desktop.dataV2.timing";

    /** How long a {@code DatasetInfo} answers the metadata calls before they revalidate it. */
    public static final long INFO_FRESH_MILLIS = 1_000;

    /** Datasets whose {@code DatasetInfo} is kept. */
    static final int INFO_ENTRIES = 64;

    /** Datasets whose mesh is kept at most (within {@link #MESH_CACHE_BYTES}). */
    static final int MESH_ENTRIES = 8;

    /**
     * The mesh cache's budget, by {@link #meshWeight}: 32 MB, as the field cache's. A mesh over it is not kept (a
     * 10⁷-voxel 3D mesh, about 40 MB, is read again by each {@code getMesh}, as RPC did).
     */
    public static final long MESH_CACHE_BYTES = 32L << 20;

    /**
     * The estimated heap of a rebuilt {@code CartesianMesh}, from its element counts: per volume element the region
     * map ({@code MeshRegionInfo} keeps a byte or short per voxel, and its compressed copy), 4 bytes; per membrane
     * element a {@code MembraneElement} (3 ints, 7 floats, a 4-int neighbour array, two object headers) and its
     * region, 112 bytes; 4 KB for the rest. An estimate from the classes' fields, not a measurement.
     */
    static long meshWeight(long volumeElements, long membraneElements) {
        return 4 * volumeElements + 112 * membraneElements + 4096;
    }

    private volatile long meshCacheBytes = MESH_CACHE_BYTES;

    /** For tests: another budget for the mesh cache. */
    void setMeshCacheBytesForTesting(long bytes) {
        meshCacheBytes = bytes;
    }

    /** The field cache's budget (FM §5.3): 32 MB of float64 values; a field over a quarter of it is not kept. */
    public static final long FIELD_CACHE_BYTES = 32L << 20;

    /** The membrane element columns rebuilding a {@code CartesianMesh} needs: all of them (§2.5). */
    static final List<String> ALL_MEMBRANE_COLUMNS = MeshMapper.MEMBRANE_COLUMNS;

    /** What every Arrow read reports in a JVM without {@code --add-opens=java.base/java.nio=ALL-UNNAMED}. */
    public static final String ARROW_MISSING = "VCell cannot read simulation results: it was started without the Java "
            + "option --add-opens=java.base/java.nio=ALL-UNNAMED, which reading results needs. Start VCell with its "
            + "installed launcher (which sets the option), or add the option to the Java options you start it with.";

    /**
     * The RPC calls of these methods, as {@code LocalDataSetControllerMessaging} makes them: the path of what has no v2
     * endpoint, and of every call when the measurement switch is off.
     */
    public interface Legacy {
        DataIdentifier[] getDataIdentifiers(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException;

        double[] getDataSetTimes(VCDataIdentifier id) throws DataAccessException;

        AnnotatedFunction[] getFunctions(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException;

        boolean getParticleDataExists(VCDataIdentifier id) throws DataAccessException;

        double[] getVtuTimes(VCDataIdentifier id) throws DataAccessException;

        CartesianMesh getMesh(VCDataIdentifier id) throws DataAccessException;

        SimDataBlock getSimDataBlock(OutputContext outputContext, VCDataIdentifier id, String variable, double time)
                throws DataAccessException;

        ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) throws DataAccessException;
    }

    private final Legacy rpc;
    private final SimulationDataClient v2;
    private final BooleanSupplier arrowAvailable;
    private final BooleanSupplier enabled;
    private final LongSupplier clock;

    /** What a dataset is on the server: a simulation job's results, or field data (FM §9 row 10). */
    enum Kind { SIMULATION, FIELD_DATA }

    /**
     * A dataset over v2: a simulation's key and job, or a field data set's key (job 0). The kind is part of the key, so
     * a simulation and a field data set of the same number never share an entry of the caches below.
     */
    private record DatasetKey(Kind kind, String id, int jobIndex) {
        boolean fieldData() {
            return kind == Kind.FIELD_DATA;
        }
    }

    private record FieldKey(DatasetKey dataset, String variable, int timeIndex) {
    }

    private static final class CachedInfo {
        final DatasetInfo info;
        final String eTag;
        final long sent;   // the order its request was sent in
        volatile long checkedAt;

        CachedInfo(DatasetInfo info, String eTag, long sent, long checkedAt) {
            this.info = info;
            this.eTag = eTag;
            this.sent = sent;
            this.checkedAt = checkedAt;
        }
    }

    /** Orders the {@code info} requests: of two answers, the one to the later request is kept. */
    private final java.util.concurrent.atomic.AtomicLong infoRequests = new java.util.concurrent.atomic.AtomicLong();

    private record CachedMesh(String eTag, CartesianMesh mesh, long weight) {
    }

    private record CachedField(String eTag, double time, double[] values, cbit.vcell.math.VariableType type) {
        long weight() {
            return 8L * values.length + 128;
        }
    }

    private final Map<DatasetKey, CachedInfo> infos = lru(INFO_ENTRIES);
    private final LinkedHashMap<DatasetKey, CachedMesh> meshes = new LinkedHashMap<>(16, 0.75f, true);
    private long meshBytes;   // guarded by meshes
    private final LinkedHashMap<FieldKey, CachedField> fields = new LinkedHashMap<>(16, 0.75f, true);
    private long fieldBytes;   // guarded by fields

    /** The facade of a connection: the session's generated client, Arrow as this JVM has it, the switch, the clock. */
    public SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2) {
        this(rpc, v2, ArrowStream::available,
                () -> Boolean.parseBoolean(System.getProperty(SWITCH_PROPERTY, "true")), System::currentTimeMillis);
    }

    /** For tests: Arrow's availability, the switch and the clock as given. */
    SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2, BooleanSupplier arrowAvailable, BooleanSupplier enabled,
                           LongSupplier clock) {
        this.rpc = rpc;
        this.v2 = v2;
        this.arrowAvailable = arrowAvailable;
        this.enabled = enabled;
        this.clock = clock;
    }

    private static <K, V> Map<K, V> lru(int entries) {
        return java.util.Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > entries;
            }
        });
    }

    /**
     * The dataset over v2, or null when this identifier stays on RPC (or the measurement switch is off): a
     * {@link VCSimulationDataIdentifier} or an {@link ExternalDataIdentifier}, each of exactly that class.
     */
    private DatasetKey v2Dataset(VCDataIdentifier id) {
        if (!enabled.getAsBoolean() || id == null) {
            return null;
        }
        if (id.getClass() == VCSimulationDataIdentifier.class) {
            VCSimulationDataIdentifier sim = (VCSimulationDataIdentifier) id;
            return new DatasetKey(Kind.SIMULATION, sim.getSimulationKey().toString(), sim.getJobIndex());
        }
        if (id.getClass() == ExternalDataIdentifier.class && ((ExternalDataIdentifier) id).getKey() != null) {
            return new DatasetKey(Kind.FIELD_DATA, ((ExternalDataIdentifier) id).getKey().toString(), 0);
        }
        return null;
    }

    // ------------------------------------------------------------------ the requests, by kind of dataset

    private SimulationDataClient.Answer<DatasetInfo> requestInfo(DatasetKey key, String ifNoneMatch) throws ApiException {
        return key.fieldData() ? v2.getFieldDataInfo(key.id(), ifNoneMatch)
                : v2.getDatasetInfo(key.id(), key.jobIndex(), ifNoneMatch);
    }

    private SimulationDataClient.Answer<Mesh> requestMesh(DatasetKey key, String meshId, String ifNoneMatch) throws ApiException {
        return key.fieldData() ? v2.getFieldDataMesh(key.id(), meshId, ifNoneMatch)
                : v2.getMesh(key.id(), key.jobIndex(), meshId, ifNoneMatch);
    }

    private SimulationDataClient.Answer<MeshVolumeElements> requestVolumeElements(DatasetKey key, String meshId)
            throws ApiException {
        return key.fieldData() ? v2.getFieldDataMeshVolumeElements(key.id(), meshId, MeshMapper::volumeElementsFromArrow)
                : v2.getMeshVolumeElements(key.id(), key.jobIndex(), meshId, MeshMapper::volumeElementsFromArrow);
    }

    private SimulationDataClient.Answer<MeshMembraneElements> requestMembraneElements(DatasetKey key, String meshId)
            throws ApiException {
        return key.fieldData()
                ? v2.getFieldDataMeshMembraneElements(key.id(), meshId, ALL_MEMBRANE_COLUMNS, MeshMapper::membraneElementsFromArrow)
                : v2.getMeshMembraneElements(key.id(), key.jobIndex(), meshId, ALL_MEMBRANE_COLUMNS,
                        MeshMapper::membraneElementsFromArrow);
    }

    private <T> SimulationDataClient.Answer<T> requestField(DatasetKey key, String variable, int timeIndex, String ifNoneMatch,
                                                            SimulationDataClient.Decoder<T> decoder) throws ApiException {
        return key.fieldData() ? v2.getFieldDataFieldValues(key.id(), variable, timeIndex, ifNoneMatch, decoder)
                : v2.getFieldValues(key.id(), key.jobIndex(), variable, timeIndex, ifNoneMatch, decoder);
    }

    // ------------------------------------------------------------------ dataset metadata (#1)

    /** D1: {@code info.variables}, then the {@code OutputContext}'s functions with {@code SimulationData}'s checks. */
    public DataIdentifier[] getDataIdentifiers(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getDataIdentifiers(outputContext, id);
        }
        Trace trace = new Trace("getDataIdentifiers", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        List<DataIdentifier> list = new ArrayList<>(List.of(DatasetInfoMapper.toDataIdentifiers(info)));
        Appended appended = appendOutputFunctions(info, outputContext);
        if (appended.failure != null) {
            trace.done("refused: " + appended.failure);
            throw new DataAccessException(appended.failure);
        }
        for (AnnotatedFunction f : appended.functions) {
            list.add(new DataIdentifier(f.getName(), f.getFunctionType(), f.getDomain(), true, f.getDisplayName()));
        }
        trace.done(list.size() + " identifiers");
        return list.toArray(new DataIdentifier[0]);
    }

    /**
     * D3: the stored functions of {@code info}, then the {@code OutputContext}'s functions up to the first one
     * {@code SimulationData} refuses (RPC's D3 logs that refusal and answers the functions added before it).
     */
    public AnnotatedFunction[] getFunctions(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getFunctions(outputContext, id);
        }
        Trace trace = new Trace("getFunctions", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        List<AnnotatedFunction> list = new ArrayList<>();
        try {
            list.addAll(List.of(DatasetInfoMapper.toFunctions(info)));
        } catch (ExpressionException e) {
            throw new DataAccessException("The results' functions could not be read: " + e.getMessage(), e);
        }
        Appended appended = appendOutputFunctions(info, outputContext);
        if (appended.failure != null) {
            lg.error(appended.failure);
        }
        list.addAll(appended.functions);
        trace.done(list.size() + " functions");
        return list.toArray(new AnnotatedFunction[0]);
    }

    /** D2: {@code info.times}; on a live run each call after {@link #INFO_FRESH_MILLIS} is one revalidation. */
    public double[] getDataSetTimes(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getDataSetTimes(id);
        }
        Trace trace = new Trace("getDataSetTimes", key);
        double[] times = DatasetInfoMapper.toTimes(info(key, Revalidate.IF_STALE, trace));
        trace.done(times.length + " times");
        return times;
    }

    /** D24: {@code info.times} (the server takes them from the VTU source for COMSOL, DM §2.3). */
    public double[] getVtuTimes(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getVtuTimes(id);
        }
        Trace trace = new Trace("getVtuTimes", key);
        double[] times = DatasetInfoMapper.toTimes(info(key, Revalidate.IF_STALE, trace));
        trace.done(times.length + " times");
        return times;
    }

    /** D14: {@code info.outputs.particles}. */
    public boolean getParticleDataExists(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getParticleDataExists(id);
        }
        Trace trace = new Trace("getParticleDataExists", key);
        boolean exists = DatasetInfoMapper.particleDataExists(info(key, Revalidate.IF_STALE, trace));
        trace.done(Boolean.toString(exists));
        return exists;
    }

    private enum Revalidate { NEVER, IF_STALE, ALWAYS }

    /** The dataset's info: the cached one, revalidated as {@code when} says, or read. */
    private DatasetInfo info(DatasetKey key, Revalidate when, Trace trace) throws DataAccessException {
        CachedInfo cached = infos.get(key);
        long now = clock.getAsLong();
        if (cached != null && (when == Revalidate.NEVER
                || (when == Revalidate.IF_STALE && now - cached.checkedAt < INFO_FRESH_MILLIS))) {
            return cached.info;
        }
        SimulationDataClient.Answer<DatasetInfo> answer;
        long sent = infoRequests.incrementAndGet();
        try {
            answer = requestInfo(key, cached == null ? null : cached.eTag);
        } catch (ApiException e) {
            throw failure("Reading the description of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        if (answer.notModified()) {
            if (cached == null) {
                throw new DataAccessException("Reading the description of " + describe(key)
                        + " failed: the server answered 304 to a request without If-None-Match");
            }
            cached.checkedAt = now;
            return cached.info;
        }
        // a concurrent read sent later may have answered first: keep its answer (and answer with it)
        CachedInfo kept = infos.compute(key, (k, current) -> current != null && current.sent > sent ? current
                : new CachedInfo(answer.body(), answer.eTag(), sent, now));
        return kept.info;
    }

    /** The {@code OutputContext} functions D1 and D3 append, and the first refusal, as {@code SimulationData} has them. */
    private record Appended(List<AnnotatedFunction> functions, String failure) {
    }

    /**
     * {@code SimulationData.readFunctions}/{@code addFunctionToList}: each function in order, refused (and the rest not
     * added) when its name is a stored function's or an earlier one's ("already defined"), a variable's ("identifier
     * exists with same name"), or its expression uses its own name. Binding is not repeated here: the server checks
     * the expressions of the functions a field read sends (#8).
     */
    private static Appended appendOutputFunctions(DatasetInfo info, OutputContext outputContext) {
        List<AnnotatedFunction> added = new ArrayList<>();
        if (outputContext == null || outputContext.getOutputFunctions() == null
                || !DatasetInfoMapper.MESH_FORMATS.contains(info.format())) {
            // SimulationData reads the OutputContext only for spatial results (not ODE, rules or COMSOL data)
            return new Appended(added, null);
        }
        Set<String> functionNames = new HashSet<>();
        Set<String> otherNames = new HashSet<>();
        for (DatasetVariable v : info.variables()) {
            (v.function() ? functionNames : otherNames).add(v.name());
        }
        for (AnnotatedFunction f : outputContext.getOutputFunctions()) {
            String name = f.getName();
            if (functionNames.contains(name)) {
                return new Appended(added, "Error adding function '" + name + "', already defined");
            }
            if (otherNames.contains(name)) {
                return new Appended(added, "Error adding function '" + name + "', identifier exists with same name");
            }
            String[] symbols = f.getExpression() == null ? null : f.getExpression().getSymbols();
            if (symbols != null && List.of(symbols).contains(name)) {
                return new Appended(added, "Could not add function " + name + " to annotatedFunctionList: "
                        + "Error adding function '" + name + "', cannot refer to self");
            }
            functionNames.add(name);
            added.add(f);
        }
        return new Appended(added, null);
    }

    // ------------------------------------------------------------------ mesh (#4-#6)

    /** D5: #4, and for a finite volume mesh #5 and #6 with every column; Chombo stays on RPC (FM-8). */
    public CartesianMesh getMesh(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getMesh(id);
        }
        Trace trace = new Trace("getMesh", key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        if (!DatasetInfoMapper.MESH_FORMATS.contains(info.format()) || info.format() == ResultsFormat.CHOMBO) {
            trace.done("RPC: " + info.format().value() + " results");
            return rpc.getMesh(id);
        }
        if (info.meshes() == null || info.meshes().isEmpty()) {
            info = info(key, Revalidate.ALWAYS, trace);
            if (info.meshes() == null || info.meshes().isEmpty()) {
                throw new DataAccessException("The results of " + describe(key) + " have no mesh yet (no saved time)");
            }
        }
        MeshSummary summary = info.meshes().get(0);
        if (summary.kind() != MeshKind.CARTESIAN && summary.kind() != MeshKind.MOVING_BOUNDARY) {
            trace.done("RPC: a " + summary.kind().value() + " mesh");
            return rpc.getMesh(id);
        }
        if (summary.kind() == MeshKind.CARTESIAN) {
            requireArrow();
        }
        CachedMesh cached;
        synchronized (meshes) {
            cached = meshes.get(key);
        }
        // Without a cached mesh to revalidate, the element tables are asked for alongside the structure (their mesh id
        // is the summary's); with one, after it, since a 304 needs neither. Either way the two tables go together.
        Tables tables = cached == null && summary.kind() == MeshKind.CARTESIAN ? new Tables(key, summary.meshId()) : null;
        try {
            SimulationDataClient.Answer<Mesh> structure;
            try {
                structure = requestMesh(key, summary.meshId(), cached == null ? null : cached.eTag());
            } catch (ApiException e) {
                if (isUnsupportedMesh(e)) {
                    // the server serves no such mesh (a finite volume mesh with contour elements or without regions, §2.6)
                    trace.done("RPC: unsupported-mesh");
                    return rpc.getMesh(id);
                }
                throw failure("Reading the mesh of " + describe(key) + " failed", e);
            }
            trace.request(structure.wireBytes());
            if (structure.notModified()) {
                if (cached == null) {
                    throw new DataAccessException("Reading the mesh of " + describe(key)
                            + " failed: the server answered 304 to a request without If-None-Match");
                }
                trace.done("304, cached mesh");
                return cached.mesh();
            }
            Mesh mesh = structure.body();
            CartesianMesh rebuilt;
            try {
                if (mesh.kind() == MeshKind.CARTESIAN) {
                    requireArrow();
                    if (tables == null || !tables.meshId.equals(mesh.meshId())) {
                        if (tables != null) {
                            tables.cancel();
                        }
                        tables = new Tables(key, mesh.meshId());
                    }
                    SimulationDataClient.Answer<MeshVolumeElements> volume = tables.volume();
                    trace.request(volume.wireBytes());
                    SimulationDataClient.Answer<MeshMembraneElements> membrane = tables.membrane();
                    trace.request(membrane.wireBytes());
                    rebuilt = MeshMapper.toCartesianMesh(mesh, volume.body(), membrane.body());
                } else {
                    rebuilt = MeshMapper.toCartesianMesh(mesh, null, null);
                }
            } catch (ApiException e) {
                throw failure("Reading the mesh of " + describe(key) + " failed", e);
            } catch (IllegalArgumentException e) {
                // e.g. the mesh changed between the three reads (their meshVersions differ)
                throw new DataAccessException("Reading the mesh of " + describe(key) + " failed: " + e.getMessage(), e);
            }
            rememberMesh(key, new CachedMesh(structure.eTag(), rebuilt,
                    meshWeight(mesh.volumeElementCount(), mesh.membraneElementCount())));
            trace.done(mesh.volumeElementCount() + " volume and " + mesh.membraneElementCount() + " membrane elements");
            return rebuilt;
        } finally {
            if (tables != null) {
                tables.cancel();   // nothing if both were read; otherwise their answers are not wanted
            }
        }
    }

    /** Runs the element table reads (#5, #6) of {@link #getMesh} beside the caller's thread; daemon threads. */
    private static final java.util.concurrent.ExecutorService TABLE_READS = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "v2-data-mesh-tables");
        t.setDaemon(true);
        return t;
    });

    /**
     * A mesh's two element tables (#5, #6 with every column), both asked for at once, on {@link #TABLE_READS}: a mesh
     * is three requests, and the latency of the two tables is then one request's, not two (FM §7.4).
     */
    private final class Tables {
        final String meshId;
        private final java.util.concurrent.Future<SimulationDataClient.Answer<MeshVolumeElements>> volume;
        private final java.util.concurrent.Future<SimulationDataClient.Answer<MeshMembraneElements>> membrane;

        Tables(DatasetKey key, String meshId) {
            this.meshId = meshId;
            this.volume = TABLE_READS.submit(() -> requestVolumeElements(key, meshId));
            this.membrane = TABLE_READS.submit(() -> requestMembraneElements(key, meshId));
        }

        SimulationDataClient.Answer<MeshVolumeElements> volume() throws ApiException, DataAccessException {
            return join(volume);
        }

        SimulationDataClient.Answer<MeshMembraneElements> membrane() throws ApiException, DataAccessException {
            return join(membrane);
        }

        /** Abandons what is still running (interrupting its request); a finished read is unaffected. */
        void cancel() {
            volume.cancel(true);
            membrane.cancel(true);
        }

        private <T> T join(java.util.concurrent.Future<T> f) throws ApiException, DataAccessException {
            try {
                return f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DataAccessException("Reading the mesh was interrupted", e);
            } catch (java.util.concurrent.CancellationException e) {
                throw new DataAccessException("Reading the mesh was cancelled", e);
            } catch (java.util.concurrent.ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ApiException a) {
                    throw a;
                }
                if (cause instanceof RuntimeException r) {
                    throw r;
                }
                if (cause instanceof Error err) {
                    throw err;
                }
                throw new ApiException(cause);
            }
        }
    }

    /** Keeps the mesh within {@link #MESH_ENTRIES} and the budget, least recently used first; one over it is not kept. */
    private void rememberMesh(DatasetKey key, CachedMesh mesh) {
        synchronized (meshes) {
            CachedMesh old = meshes.remove(key);
            if (old != null) {
                meshBytes -= old.weight();
            }
            if (mesh.weight() > meshCacheBytes) {
                return;
            }
            meshes.put(key, mesh);
            meshBytes += mesh.weight();
            var it = meshes.entrySet().iterator();
            while ((meshBytes > meshCacheBytes || meshes.size() > MESH_ENTRIES) && it.hasNext()) {
                CachedMesh eldest = it.next().getValue();
                it.remove();
                meshBytes -= eldest.weight();
            }
        }
    }

    private static boolean isUnsupportedMesh(ApiException e) {
        if (e.getCode() != 400) {
            return false;
        }
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        if (problem == null || problem.errors() == null) {
            return false;
        }
        for (FieldError error : problem.errors()) {
            if (MeshMapper.UNSUPPORTED_MESH.equals(error.code())) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ field values (#7, #8)

    /**
     * D15. A variable or function stored with the results, of a kind with field values: #7, revalidating the field
     * cache. One of the {@code OutputContext}'s functions: #8 with it and the {@code OutputContext} functions it uses.
     * A clashing {@code OutputContext} is read as RPC reads it: {@code SimulationData} logs the clash and keeps the
     * functions added before it, so a stored name is read as stored, and a function after the clash is not found.
     * The time is matched exactly against {@code info.times}, as {@code SimulationData} does. Field data: a stored
     * variable or stored function is #7 under {@code {fd}}; an {@code OutputContext} function not stored with it is RPC's
     * (no #8 under {@code {fd}}).
     */
    public SimDataBlock getSimDataBlock(OutputContext outputContext, VCDataIdentifier id, String variable, double time)
            throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getSimDataBlock(outputContext, id, variable, time);
        }
        Trace trace = new Trace("getSimDataBlock " + variable + " t=" + time, key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        if (!FieldValuesMapper.FIELD_FORMATS.contains(info.format())) {
            trace.done("RPC: " + info.format().value() + " results");
            return rpc.getSimDataBlock(outputContext, id, variable, time);
        }
        DatasetVariable stored = FieldValuesMapper.variableOf(info, variable);
        boolean named = outputContext != null && outputContext.getOutputFunction(variable) != null;
        if (key.fieldData() && stored == null && named) {
            // no POST …/field-values/query under {fd} (FM §2.1): an OutputContext function of field data is RPC's,
            // its only path (D-25), with RPC's own handling of a clashing OutputContext
            trace.done("RPC: an OutputContext function of field data");
            return rpc.getSimDataBlock(outputContext, id, variable, time);
        }
        if (stored == null && !named) {
            // a variable the cached description does not list yet: once more with a fresh one
            info = info(key, Revalidate.ALWAYS, trace);
            stored = FieldValuesMapper.variableOf(info, variable);
        }
        // as SimulationData.getFunction: the OutputContext functions added before the first refused one (logged, not
        // thrown); a stored variable or function of the name is read as stored, whatever the OutputContext defines
        Appended appended = appendOutputFunctions(info, outputContext);
        AnnotatedFunction own = null;
        if (stored == null) {
            for (AnnotatedFunction f : appended.functions()) {
                if (f.getName().equals(variable)) {
                    own = f;
                    break;
                }
            }
            if (own == null && named && appended.failure() != null) {
                // defined after the refused one: RPC cannot find it either
                throw new DataAccessException("Reading " + variable + " of " + describe(key) + " failed: "
                        + appended.failure());
            }
        }
        if (appended.failure() != null) {
            lg.error(appended.failure());
        }
        if (stored != null && (!FieldValuesMapper.FIELD_KINDS.contains(stored.kind())
                || stored.functionOrigin() == FunctionOrigin.POST_PROCESSING)) {
            trace.done("RPC: a " + stored.kind().value() + " variable");
            return rpc.getSimDataBlock(outputContext, id, variable, time);
        }
        requireArrow();
        double fill = FieldValuesMapper.fillFor(info.format());
        FieldValuesQuery query = own == null ? null : FieldValuesMapper.queryOf(variable, 0, null,
                new OutputContext(dependencies(own, appended.functions()).toArray(new AnnotatedFunction[0])));
        for (int attempt = 0; ; attempt++) {
            int timeIndex = timeIndex(info, time);
            if (timeIndex < 0 && attempt == 0) {
                info = info(key, Revalidate.ALWAYS, trace);
                continue;
            }
            if (timeIndex < 0) {
                throw new DataAccessException("data at time=" + time + " not found");
            }
            SimDataBlock block = query == null
                    ? storedField(key, id, variable, timeIndex, time, fill, trace)
                    : clientFunction(key, id, new FieldValuesQuery(variable, timeIndex, null, query.functions()), time, fill, trace);
            if (block != null) {
                trace.done(block.getData().length + " values");
                return block;
            }
            if (attempt > 0) {
                throw new DataAccessException("Reading " + variable + " of " + describe(key) + " at t=" + time
                        + " failed: the server answered another time for its index (the results changed while reading)");
            }
            // the results changed (a re-run): the index named another time; read the description again
            info = info(key, Revalidate.ALWAYS, trace);
        }
    }

    /** #7 through the field cache; null when the answer is of another time than {@code time}. */
    private SimDataBlock storedField(DatasetKey key, VCDataIdentifier id, String variable, int timeIndex, double time,
                                     double fill, Trace trace) throws DataAccessException {
        FieldKey fieldKey = new FieldKey(key, variable, timeIndex);
        CachedField cached;
        synchronized (fields) {
            cached = fields.get(fieldKey);
        }
        if (cached != null && !sameTime(cached.time(), time)) {
            cached = null;
        }
        SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> answer;
        try {
            answer = requestField(key, variable, timeIndex, cached == null ? null : cached.eTag(),
                    in -> FieldValuesMapper.blockFromArrow(in, id.getOwner(), id.getID(), 0L, fill));
        } catch (ApiException e) {
            throw failure("Reading " + variable + " of " + describe(key) + " at t=" + time + " failed", e);
        }
        trace.request(answer.wireBytes());
        if (answer.notModified()) {
            if (cached == null) {
                throw new DataAccessException("Reading " + variable + " of " + describe(key)
                        + " failed: the server answered 304 to a request without If-None-Match");
            }
            trace.note("304, cached field");
            return new SimDataBlock(new PDEDataInfo(id.getOwner(), id.getID(), variable, cached.time(), 0L),
                    cached.values().clone(), cached.type());
        }
        SimDataBlock block = answer.body().block();
        if (!sameTime(answer.body().header().time(), time) || !variable.equals(answer.body().header().variable())) {
            return null;
        }
        remember(fieldKey, new CachedField(answer.eTag(), time, block.getData().clone(), block.getVariableType()));
        return block;
    }

    /** #8; null when the answer is of another time than {@code time}. */
    private SimDataBlock clientFunction(DatasetKey key, VCDataIdentifier id, FieldValuesQuery query, double time,
                                        double fill, Trace trace) throws DataAccessException {
        if (key.fieldData()) {
            // unreachable: getSimDataBlock sends field data's OutputContext functions to RPC before this (no #8 under
            // {fd}, FM §2.1); a field data key must never reach the simulations' query path
            throw new IllegalStateException("field data " + key.id() + " reached the simulations' query path for "
                    + query.variable());
        }
        SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> answer;
        try {
            answer = v2.queryFieldValues(key.id(), key.jobIndex(), query,
                    in -> FieldValuesMapper.blockFromArrow(in, id.getOwner(), id.getID(), 0L, fill));
        } catch (ApiException e) {
            throw failure("Evaluating " + query.variable() + " of " + describe(key) + " at t=" + time + " failed", e);
        }
        trace.request(answer.wireBytes());
        if (!sameTime(answer.body().header().time(), time)) {
            return null;
        }
        return answer.body().block();
    }

    /**
     * {@code function} and the {@code OutputContext} functions it uses, directly or through each other, in the
     * {@code OutputContext}'s order: what #8 needs to evaluate it, and nothing else (FM §9 row 9: one bad function
     * elsewhere in the document would otherwise refuse every query).
     */
    static List<AnnotatedFunction> dependencies(AnnotatedFunction function, OutputContext outputContext) {
        return dependencies(function, List.of(outputContext.getOutputFunctions()));
    }

    /** {@link #dependencies(AnnotatedFunction, OutputContext)} among {@code functions}; of two of a name, the first. */
    static List<AnnotatedFunction> dependencies(AnnotatedFunction function, List<AnnotatedFunction> functions) {
        Map<String, AnnotatedFunction> byName = new LinkedHashMap<>();
        for (AnnotatedFunction f : functions) {
            byName.putIfAbsent(f.getName(), f);
        }
        Set<String> needed = new LinkedHashSet<>();
        List<AnnotatedFunction> stack = new ArrayList<>(List.of(function));
        while (!stack.isEmpty()) {
            AnnotatedFunction f = stack.remove(stack.size() - 1);
            if (!needed.add(f.getName())) {
                continue;
            }
            String[] symbols = f.getExpression() == null ? null : f.getExpression().getSymbols();
            if (symbols != null) {
                for (String s : symbols) {
                    AnnotatedFunction used = byName.get(s);
                    if (used != null && !needed.contains(s)) {
                        stack.add(used);
                    }
                }
            }
        }
        List<AnnotatedFunction> list = new ArrayList<>();
        for (AnnotatedFunction f : byName.values()) {
            if (needed.contains(f.getName())) {
                list.add(f);
            }
        }
        return list;
    }

    private void remember(FieldKey key, CachedField field) {
        if (field.weight() > FIELD_CACHE_BYTES / 4) {
            synchronized (fields) {
                CachedField old = fields.remove(key);
                if (old != null) {
                    fieldBytes -= old.weight();
                }
            }
            return;
        }
        synchronized (fields) {
            CachedField old = fields.put(key, field);
            if (old != null) {
                fieldBytes -= old.weight();
            }
            fieldBytes += field.weight();
            var it = fields.entrySet().iterator();
            while (fieldBytes > FIELD_CACHE_BYTES && it.hasNext()) {
                CachedField eldest = it.next().getValue();
                it.remove();
                fieldBytes -= eldest.weight();
            }
        }
    }

    /** Bytes the field cache holds (tests). */
    long fieldCacheBytes() {
        synchronized (fields) {
            return fieldBytes;
        }
    }

    // ------------------------------------------------------------------ particles (#9)

    /** D13: #9 at the time's index; field data on RPC (no #9 under {@code {fd}}). */
    public ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null || key.fieldData()) {
            // field data has no particles endpoint (FM §2.1): RPC, its only path
            return rpc.getParticleDataBlock(id, time);
        }
        Trace trace = new Trace("getParticleDataBlock t=" + time, key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        if (!DatasetInfoMapper.MESH_FORMATS.contains(info.format())) {
            trace.done("RPC: " + info.format().value() + " results");
            return rpc.getParticleDataBlock(id, time);
        }
        requireArrow();
        for (int attempt = 0; ; attempt++) {
            int timeIndex = timeIndex(info, time);
            if (timeIndex < 0 && attempt == 0) {
                info = info(key, Revalidate.ALWAYS, trace);
                continue;
            }
            if (timeIndex < 0) {
                throw new DataAccessException("particle data doesn't exist for time = " + time);
            }
            SimulationDataClient.Answer<Particles> answer;
            try {
                answer = v2.getParticles(key.id(), key.jobIndex(), timeIndex, ParticlesMapper::fromArrow);
            } catch (ApiException e) {
                throw failure("Reading the particles of " + describe(key) + " at t=" + time + " failed", e);
            }
            trace.request(answer.wireBytes());
            if (sameTime(answer.body().time(), time)) {
                ParticleDataBlock block;
                try {
                    block = ParticlesMapper.toParticleDataBlock(answer.body(), id.getOwner(), id.getID(), 0L);
                } catch (IllegalArgumentException e) {
                    throw new DataAccessException("Reading the particles of " + describe(key) + " failed: " + e.getMessage(), e);
                }
                trace.done(answer.body().species().size() + " species");
                return block;
            }
            if (attempt > 0) {
                throw new DataAccessException("Reading the particles of " + describe(key) + " at t=" + time
                        + " failed: the server answered another time for its index (the results changed while reading)");
            }
            info = info(key, Revalidate.ALWAYS, trace);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The index of {@code time} in {@code info.times} by exact equality, as {@code SimulationData}'s map; -1 if none. */
    static int timeIndex(DatasetInfo info, double time) {
        List<Double> times = info.times();
        for (int i = 0; times != null && i < times.size(); i++) {
            if (sameTime(times.get(i), time)) {
                return i;
            }
        }
        return -1;
    }

    /** {@code Double.equals}: the equality of {@code SimulationData}'s {@code HashMap<Double, Integer>}. */
    private static boolean sameTime(double a, double b) {
        return Double.doubleToLongBits(a) == Double.doubleToLongBits(b);
    }

    private void requireArrow() throws DataAccessException {
        if (!arrowAvailable.getAsBoolean()) {
            lg.error(ARROW_MISSING);
            throw new DataAccessException(ARROW_MISSING);
        }
    }

    private static String describe(DatasetKey key) {
        return key.fieldData() ? "field data " + key.id() : "simulation " + key.id() + " job " + key.jobIndex();
    }

    /**
     * A v2 failure as the exceptions the viewers handle: {@code 404} an {@link ObjectNotFoundException}
     * ({@code not-found}) or a {@link DataAccessException} ({@code no-results}), both final; everything else (a
     * {@code 400}, {@code 401}, {@code 403}, {@code 5xx}, {@code 503}, no answer) a {@link DataAccessException} with
     * the problem's text. A {@code 429} ({@code too-many-requests}, or any {@code 429}: the client already waited its
     * {@code Retry-After} and asked once more, {@code RetryAfterHttpClient}) is {@link ProblemMapper#toDomainException}'s
     * {@link ProblemMapper#SERVER_BUSY}, as the v1 calls report it ({@code ExceptionHandler}; plan D-20). So is a
     * {@code 503} with a {@code Retry-After} the client waits for (the server's anonymous capacity or data share was
     * full): the client already sent it up to three times ({@code RetryAfterHttpClient}, amended 2026-12-04). A
     * {@code 503} without one (a storage stall, a proxy's) keeps the problem's text. Nothing is repeated here, over v2
     * or RPC.
     */
    static DataAccessException failure(String what, ApiException e) {
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        Exception domain = problem == null ? null : ProblemMapper.toDomainException(problem);
        if (e.getCode() == 429 || (domain != null && ProblemMapper.SERVER_BUSY.equals(domain.getMessage()))
                || RetryAfterHttpClient.isRetriedServiceUnavailable(e.getCode(), e.getResponseHeaders())) {
            return new DataAccessException(ProblemMapper.SERVER_BUSY, e);
        }
        String text = SimulationControllerV2Facade.problemText(e, problem);
        if (problem != null) {
            if (domain instanceof ObjectNotFoundException) {
                return new ObjectNotFoundException(what + ": " + text, e);
            }
        } else if (e.getCode() == 404) {
            return new ObjectNotFoundException(what + ": not found (HTTP 404)", e);
        }
        return new DataAccessException(what + ": " + text, e);
    }

    /** One call's requests, bytes and time, logged once (§7.4). */
    private static final class Trace {
        private final String what;
        private final long start = System.nanoTime();
        private int requests;
        private long bytes;
        private String note;

        Trace(String call, DatasetKey key) {
            this.what = call + " " + describe(key);
        }

        void request(long wireBytes) {
            requests++;
            bytes += wireBytes;
        }

        void note(String text) {
            note = text;
        }

        void done(String detail) {
            Level level = Boolean.getBoolean(TIMING_PROPERTY) ? Level.INFO : Level.DEBUG;
            if (lg.isEnabled(level)) {
                lg.log(level, "data v2 {}: {} request(s), {} bytes, {} ms ({}{})", what, requests, bytes,
                        (System.nanoTime() - start) / 1_000_000, detail, note == null ? "" : "; " + note);
            }
        }
    }
}
