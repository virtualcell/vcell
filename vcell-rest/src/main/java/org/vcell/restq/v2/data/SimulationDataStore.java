package org.vcell.restq.v2.data;

import java.io.File;
import java.io.FileNotFoundException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationExecutionStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.solvers.CartesianMesh;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.ExecutionError;
import com.google.common.util.concurrent.UncheckedExecutionException;
import io.quarkus.scheduler.Scheduled;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.metrics.Metadata;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetInfoMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.services.FieldDataLookup;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The data area's access to simulation results (docs/api-v2-dataset-metadata-design.md §2.7, §3.3, §4.1; build step 5).
 * No endpoint: {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info} (step 6) validates its path,
 * calls {@link #resolve}, then {@link #datasetInfo} (or {@link #resultsVersion} for a conditional request).
 *
 * <p><b>Resolution</b> ({@link #resolve}, steps 2-5) uses only the database, and each step answers before the next, so
 * the cheap checks protect storage (#1967: of 907 crawled simulations, 904 had no data):
 * <ol start="2">
 *   <li>the simulation row (owner, scan count), cached; none → {@code 404 not-found};</li>
 *   <li>{@link AccessPolicy#canReadResults} on the <b>named</b> simulation (style §10.4; its same-owner rule, DM-3, is
 *       the policy's); not readable → {@code 404 not-found}, as for one that does not exist;</li>
 *   <li>the job index against the scan count → {@code 404 not-found};</li>
 *   <li>the data simulation, by the one resolver of v1 and v2 ({@link SimulationRestService#dataSimulationKey},
 *       {@code DataSimulationDbDriver}, run-control design §2.9: the same-owner parent of a never-started child, else
 *       the simulation itself), <b>not cached</b> because it changes when the child is started; then the latest job row
 *       of (data simulation, job index): none, or {@code hasData} not set → {@code 404 no-results} without touching
 *       storage (DM-7).</li>
 * </ol>
 * The named simulation's owner names the directory; a followed parent has the same owner.
 *
 * <p><b>Storage</b> ({@link #datasetInfo}, {@link #resultsVersion}, step 6) is read only on {@link DataStorageWorkers}
 * (DM-9): {@code vcell.api.data.workers} threads, each request waiting at most {@code vcell.api.data.timeout}, then
 * {@code 503} with {@code Retry-After}; when every worker is busy, {@code 503} at once. A dataset that is not on primary
 * storage also takes one of {@code vcell.api.data.secondary-workers} permits before it touches secondary storage, so a
 * secondary stall cannot take the workers primary datasets need. Reads go through an in-process
 * {@code DataSetControllerImpl} with a {@code Cachetable} of {@code vcell.api.data.cacheBytes} (DM-10, DM-19).
 *
 * <p><b>Caches</b> (§4.1): simulation rows (10,000, 10 minutes; a deleted simulation answers 404 within 10 minutes);
 * {@code DatasetInfo} by the named simulation and its {@code resultsVersion}, bounded by an estimate of its size
 * ({@code vcell.api.data.info-cache-bytes}), loaded once for concurrent misses; access decisions are
 * {@link AccessPolicy}'s own (60 s).
 *
 * <p><b>Fields</b> (docs/api-v2-field-values-mesh-design.md §4.3, §5; build step 4): {@link #fieldValues} and
 * {@link #fieldValuesVersion}, read by a {@link FieldReader} on the same workers, with byte reservations
 * ({@code vcell.api.data.inflight-bytes}, released at {@code vcell.api.data.write-timeout} at the latest), size limits
 * ({@code vcell.api.data.field-max-values}, {@code vcell.api.data.json-max-values}) and a field cache
 * ({@code vcell.api.data.field-cache-bytes}).
 *
 * <p><b>The mesh</b> (field-values design §2.1 #4-#6; build step 5): {@code info}'s spatial fields ({@link #readInfo}),
 * {@link #mesh} and {@link #meshTable}, read by a {@link MeshReader} on the same workers, the element tables within
 * the same memory reservations as fields.
 *
 * <p>The data area's storage objects (the {@code DataSetControllerImpl}, its {@code Cachetable}, the worker pool and its
 * metrics, the field reader) are built on first use, so a pod that never serves the data area never builds them (§3.2).
 * Its two scheduled jobs are skipped on such a pod ({@link DataAreaNotServed}), so the scheduler does not build this bean
 * there either.
 */
@ApplicationScoped
public class SimulationDataStore {

    private static final Logger lg = LogManager.getLogger(SimulationDataStore.class);

    /** {@code Retry-After} of a storage {@code 503} (design §3.3). */
    public static final int RETRY_AFTER_SECONDS = 30;

    static final long SIMULATION_ROWS = 10_000;
    static final Duration SIMULATION_ROW_TTL = Duration.ofMinutes(10);

    /** The estimated size of a cached {@code DatasetInfo}: a fixed part, and per saved time and per variable. */
    static final int INFO_OVERHEAD_BYTES = 1_024;
    static final int INFO_BYTES_PER_TIME = 24;
    static final int INFO_BYTES_PER_VARIABLE = 256;

    /** {@code Retry-After} of a {@code 503} for a spent memory budget: reservations are released as responses end. */
    public static final int FIELD_RETRY_AFTER_SECONDS = 10;

    /** How long a saturation {@code WARN} is not repeated. */
    static final Duration SATURATION_WARN_EVERY = Duration.ofMinutes(5);

    @Inject
    AccessPolicy accessPolicy;

    @Inject
    SimulationRestService simulations;

    @Inject
    FieldDataLookup fieldDataLookup;

    @Inject
    MetricRegistry metrics;

    /** Which data share a request's reads take (D-20 step 2), on step 1's limiter. */
    @Inject
    DataShareCallers dataShareCallers;

    @ConfigProperty(name = "vcell.api.data.workers", defaultValue = "16")
    int workerCount;

    @ConfigProperty(name = "vcell.api.data.secondary-workers", defaultValue = "4")
    int secondaryWorkerCount;

    @ConfigProperty(name = "vcell.api.data.timeout", defaultValue = "30s")
    Duration timeout;

    @ConfigProperty(name = "vcell.api.data.health-timeout", defaultValue = "2s")
    Duration healthTimeout;

    @ConfigProperty(name = "vcell.api.data.saturation-warn", defaultValue = "60s")
    Duration saturationWarn;

    /**
     * Bytes the {@code Cachetable} may hold, counted at 2,000 per dataset (DM-19). Its own key, not the
     * {@code vcell.simdataCacheSize} of the data service and the other legacy services, so this pod cannot take their
     * 10,000,000 by accident.
     */
    @ConfigProperty(name = "vcell.api.data.cacheBytes", defaultValue = "500000")
    long cacheBytes;

    /** Estimated bytes the {@code DatasetInfo} cache may hold. */
    @ConfigProperty(name = "vcell.api.data.info-cache-bytes", defaultValue = "16000000")
    long infoCacheBytes;

    /** The most values of a field one response reads (design §4.3): 2^24, 128 MB of float64. */
    @ConfigProperty(name = "vcell.api.data.field-max-values", defaultValue = "16777216")
    long fieldMaxValues;

    /**
     * The longest file a non-spatial result serves, the trajectory files and the NFSim species list
     * (docs/api-v2-nonspatial-results-design.md §5.2, NS-5): 256 MB.
     */
    @ConfigProperty(name = "vcell.api.data.file-max-bytes", defaultValue = "268435456")
    long fileMaxBytes;

    /** The JSON form's cap (FM-2), as {@link BulkRepresentations} applies it. */
    @ConfigProperty(name = "vcell.api.data.json-max-values", defaultValue = "100000")
    long jsonMaxValues;

    /** The memory field reads in flight may hold (design §4.3, FM-12): 256 MB. */
    @ConfigProperty(name = "vcell.api.data.inflight-bytes", defaultValue = "268435456")
    long inflightBytes;

    /** The field cache's budget (design §5.1, FM-13): 64 MB. */
    @ConfigProperty(name = "vcell.api.data.field-cache-bytes", defaultValue = "67108864")
    long fieldCacheBytes;

    /**
     * The most bytes of parsed non-spatial tables kept for re-reads (docs/api-v2-nonspatial-results-design.md §5.2,
     * NS-7): 64 MB, retained from {@code inflight-bytes}, not added to it, and given back to reads that need it. 0 keeps
     * none.
     */
    @ConfigProperty(name = "vcell.api.data.table-cache-bytes", defaultValue = "67108864")
    long tableCacheBytes;

    /**
     * The most bytes of parsed FEniCSx segment meshes B4 keeps for re-reads ({@link FenicsBundleReader}): 64 MB, retained
     * from {@code inflight-bytes} like the table cache, and given back to reads that need it. 0 keeps none.
     */
    @ConfigProperty(name = "vcell.api.data.mesh-cache-bytes", defaultValue = "67108864")
    long meshCacheBytes;

    /**
     * The most work, operations × values, the client's functions of one {@code field-values/query} may take to evaluate
     * (build step 7; {@link FieldReader#DEFAULT_FUNCTION_MAX_WORK}).
     */
    @ConfigProperty(name = "vcell.api.data.function-max-work", defaultValue = "500000000")
    long functionMaxWork;

    /**
     * The most values one time-series, region-statistics or line-scan request may read from storage
     * (docs/api-v2-time-series-design.md §5.2, TS-6): 2^27, a quarter of it for anonymous readers. Its answer is capped
     * by {@code field-max-values}.
     */
    @ConfigProperty(name = "vcell.api.data.timeseries-max-work", defaultValue = "134217728")
    long timeSeriesMaxWork;

    /**
     * The most saved times one time-series or region-statistics request may read, counted after the window's
     * {@code every} (docs/api-v2-time-series-design.md §5.2; decided 2026-12-18 by the lead architect): 512. Each is
     * one results file; above it {@code 413 too-large} with the problem's {@code maxTimes}.
     */
    @ConfigProperty(name = "vcell.api.data.time-series.max-times", defaultValue = "512")
    int timeSeriesMaxTimes;

    /**
     * The anonymous share of the storage workers (docs/api-v2-anonymous-limits-design.md §3.3, D20-6): 4 of 16.
     * {@link AnonymousDataSharesCheck} checks it at startup.
     */
    @ConfigProperty(name = "vcell.api.data.anonymous-workers", defaultValue = "4")
    int anonymousWorkerCount;

    /**
     * How long an anonymous read waits for the anonymous share of the workers when it is full, before it answers
     * {@code 503} (docs/api-v2-anonymous-limits-design.md §4.2, amended 2026-12-04): 10 s. Zero: refused at once.
     */
    @ConfigProperty(name = "vcell.api.data.anonymous-queue-wait", defaultValue = "10s")
    Duration anonymousQueueWait;

    /** The most anonymous reads that wait for the anonymous share at once (§4.2, amended 2026-12-04): 50. */
    @ConfigProperty(name = "vcell.api.data.anonymous-queue-max", defaultValue = "50")
    int anonymousQueueMax;

    /** The {@code Retry-After} of the anonymous shares' {@code 503} (D20-6; a setting since 2026-12-04): 5 s. */
    @ConfigProperty(name = "vcell.api.data.anonymous-retry-after", defaultValue = "5")
    int anonymousRetryAfter;

    /**
     * The secondary-storage permits anonymous reads may hold together (§6.1.2); 0, the default, is
     * {@code min(anonymous-workers, secondary-workers - 1)}.
     */
    @ConfigProperty(name = "vcell.api.data.anonymous-secondary-workers", defaultValue = "0")
    int anonymousSecondaryWorkerCount;

    /** The anonymous share of {@code inflight-bytes} (§3.3, D20-6): 96 MB of 256 MB. */
    @ConfigProperty(name = "vcell.api.data.anonymous-inflight-bytes", defaultValue = "100663296")
    long anonymousInflightBytes;

    /**
     * Where the VTU files of Chombo and moving boundary results are written (docs/api-v2-3d-viewer-data-design.md §6,
     * VD-1): a pod-local directory (a Kubernetes {@code emptyDir}), never simulation storage. Blank: a directory under
     * {@code java.io.tmpdir}.
     */
    @ConfigProperty(name = "vcell.api.data.vtu-scratch-dir")
    java.util.Optional<String> vtuScratchDir;

    /** The bytes the VTU scratch directory may hold; the least recently used time directories go first (VD-1). */
    @ConfigProperty(name = "vcell.api.data.vtu-scratch-bytes", defaultValue = "2147483648")
    long vtuScratchBytes;

    /** The most VTU bytes one {@code vtu/meshes} response carries (design §6): 128 MB, as {@code field-max-values}. */
    @ConfigProperty(name = "vcell.api.data.vtu-max-bytes", defaultValue = "134217728")
    long vtuMaxBytes;

    /** The largest FEniCSx bundle file (and Chombo mesh file) one response carries (design §6): 128 MB. */
    @ConfigProperty(name = "vcell.api.data.bundle-file-max-bytes", defaultValue = "134217728")
    long bundleFileMaxBytes;

    /** The longest a field response holds its memory reservation (design §4.3). */
    @ConfigProperty(name = "vcell.api.data.write-timeout", defaultValue = "5m")
    Duration writeTimeout;

    /** The longest a field response may take to start writing before its reservation is released (design §4.3). */
    @ConfigProperty(name = "vcell.api.data.unwritten-timeout", defaultValue = "60s")
    Duration unwrittenTimeout;

    /** The simulation's owner and scan count: what resolution needs of its row. */
    private static final class SimulationRow {
        final User owner;
        final int scanCount;

        SimulationRow(User owner, int scanCount) {
            this.owner = owner;
            this.scanCount = scanCount;
        }
    }

    private final Cache<KeyValue, SimulationRow> simulationRows = CacheBuilder.newBuilder()
            .maximumSize(SIMULATION_ROWS).expireAfterWrite(SIMULATION_ROW_TTL.toNanos(), TimeUnit.NANOSECONDS).build();

    private volatile Cache<String, DatasetInfo> datasetInfos;
    private volatile DataStorageWorkers workers;
    private volatile DatasetStorage storage;
    private volatile StorageReadiness readiness;
    private volatile FieldReader fieldReader;
    private volatile MeshReader meshReader;
    private volatile ParticleReader particleReader;
    private volatile VtuScratch vtuScratch;
    private volatile VtuReader vtuReader;
    private volatile FenicsBundleReader bundleReader;
    private volatile NonSpatialReader nonSpatialReader;
    private volatile TimeSeriesReader timeSeriesReader;
    private volatile PostProcessingReader postProcessingReader;
    private volatile boolean metricsRegistered;
    /**
     * {@code vcell.primarySimdatadir.internal}, read when first needed from MicroProfile Config (the environment,
     * system properties as tests set them, then {@code application.properties} with its profile), not through
     * {@code PropertyLoader}, whose view of the configuration depends on a provider being installed first.
     */
    private volatile Supplier<String> primaryRootSetting = () -> setting(PropertyLoader.primarySimDataDirInternalProperty);
    private volatile long lastSaturationWarn;

    // ------------------------------------------------------------------ resolution (database only)

    /**
     * §2.7 steps 2-5 for a dataset the caller names. The caller (step 6's endpoint) has validated the path: a key and a
     * non-negative job index.
     *
     * @param caller        the linked VCell user, or null for anonymous
     * @param simulationKey the simulation the request names
     * @param jobIndex      the job index, {@code >= 0}
     * @throws ProblemException {@code not-found} or {@code no-results}
     */
    public ResolvedDataset resolve(User caller, KeyValue simulationKey, int jobIndex) throws DataAccessException, SQLException {
        if (jobIndex < 0) {
            throw new IllegalArgumentException("the endpoint validates the job index: " + jobIndex);
        }
        // 2. the simulation row
        SimulationRow row = simulationRow(simulationKey);
        if (row == null) {
            throw notFound(simulationKey);
        }
        // 3. access, on the simulation named (never on its parent)
        if (!accessPolicy.canReadResults(caller, simulationKey)) {
            throw notFound(simulationKey);
        }
        // 4. the job index
        if (jobIndex >= row.scanCount) {
            throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationKey + " has no job " + jobIndex + ".");
        }
        // 5. the data simulation (not cached), then its latest job row (DM-7)
        KeyValue dataKey = simulations.dataSimulationKey(simulationKey);
        SimulationJobStatusPersistent latest = latest(simulations.readJobTasks(dataKey, jobIndex));
        SimulationExecutionStatusPersistent execution = latest == null ? null : latest.getSimulationExecutionStatus();
        if (execution == null || !execution.hasData()) {
            throw noResults(simulationKey, jobIndex);
        }
        return new ResolvedDataset(simulationKey, jobIndex, dataKey, row.owner, latest.getTaskID(),
                latest.getSchedulerStatus().isDone(), share(caller));
    }

    /**
     * The number of jobs of a simulation (its scan count), or -1 if it has no row: for an export, which checks every job
     * index it names against it (docs/api-v2-exports-postprocessing-design.md §4.6) after {@link #resolve} has decided
     * access on the simulation and resolved one of its jobs.
     */
    public int jobCount(KeyValue simulationKey) throws DataAccessException, SQLException {
        SimulationRow row = simulationRow(simulationKey);
        return row == null ? -1 : row.scanCount;
    }

    /**
     * {@link AccessPolicy#canReadResults}: whether {@code caller} may still read a simulation's results (an export's
     * download re-checks it on every simulation the export read, EX-7).
     */
    public boolean canReadResults(User caller, KeyValue simulationKey) throws DataAccessException, SQLException {
        return accessPolicy.canReadResults(caller, simulationKey);
    }

    /**
     * Runs {@code read} on a storage worker of the data area (DM-9): for storage that is not simulation results, such as
     * the v2 export directory, which is NFS mounted as hard as simulation storage.
     *
     * @throws org.vcell.restq.v2.problems.ServiceUnavailableException every worker is busy, or the read did not finish
     *                                                                   in time
     */
    public <T> T onStorageWorker(String what, java.util.concurrent.Callable<T> read) throws DataAccessException {
        return workers().call(what, read);
    }

    /**
     * The data share of a request that resolved {@code caller} (D20-2, D20-6): anonymous for no token or an unlinked
     * login. Asked here, on the request's thread, so the share can bind what it needs of the request (step 1's buckets).
     */
    private DataShare share(User caller) {
        return dataShareCallers.forCaller(caller);
    }

    /**
     * Resolution of a field data set the caller names (dataset-metadata design §2.1 #2, §2.5 row 2; field-values design
     * §2.1 under {@code {fd}}, build step 10), from the database only, before any storage read:
     * <ol>
     *   <li>{@link AccessPolicy#canReadFieldData}: its owner and admins only (DM-17; anonymous callers never, without a
     *       query); not readable, or no such row → {@code 404 not-found}, the same answer for both;</li>
     *   <li>its row ({@code vc_externaldata}: owner and name), which names the files: the owner's directory,
     *       {@code SimID_<key>_0_.*}.</li>
     * </ol>
     * Field data has no job rows, so there is no {@code no-results} step here; a row whose files storage does not have
     * is {@code 404 no-results} when storage is read.
     *
     * @param caller       the linked VCell user, or null for anonymous
     * @param fieldDataKey the field data set the request names
     * @throws ProblemException {@code not-found}
     */
    public ResolvedDataset resolveFieldData(User caller, KeyValue fieldDataKey) throws DataAccessException {
        if (!accessPolicy.canReadFieldData(caller, fieldDataKey)) {
            throw fieldDataNotFound();
        }
        org.vcell.util.document.ExternalDataIdentifier row = fieldDataLookup.fieldData(fieldDataKey);
        if (row == null) {
            throw fieldDataNotFound();   // removed since the access decision was cached
        }
        return ResolvedDataset.ofFieldData(row, share(caller));
    }

    private static ProblemException fieldDataNotFound() {
        return new ProblemException(ProblemType.NOT_FOUND, "No such field data, or not field data you can read.");
    }

    // ------------------------------------------------------------------ storage (worker pool only)

    /**
     * The dataset's metadata (§2.7 steps 6-7): from the {@code DatasetInfo} cache when its {@code resultsVersion} is
     * unchanged, else read from storage, once for all concurrent requests of the same version. One worker, one timeout,
     * for the whole read.
     *
     * @throws ProblemException {@code no-results} when storage has no results files; {@code 503} (with
     *                          {@code Retry-After}) when storage is busy or does not answer in time
     */
    public DatasetInfo datasetInfo(ResolvedDataset dataset) throws DataAccessException {
        DatasetStorage store = storage();
        return onStorage(store, dataset, "dataset info of " + dataset, () -> infoOnWorker(store, dataset));
    }

    /** {@link #datasetInfo}'s read, on the calling storage worker: also the field reader's view of the dataset. */
    private DatasetInfo infoOnWorker(DatasetStorage store, ResolvedDataset dataset) throws DataAccessException {
        Cache<String, DatasetInfo> infos = datasetInfos();
        String version = version(store, dataset);
        String cacheKey = (dataset.isFieldData() ? "field-data/" : "") + dataset.simulationKey() + "/" + version;
        try {
            // single flight: concurrent misses of one key wait for the one load
            return infos.get(cacheKey, () -> readInfo(store, dataset, version));
        } catch (ExecutionException | UncheckedExecutionException | ExecutionError e) {
            Exception cause = unwrap(e);
            if (cause instanceof DataAccessException dae) {
                throw dae;
            }
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new DataAccessException("could not read the metadata of " + dataset + ": " + cause.getMessage(), cause);
        }
    }

    /**
     * The dataset's metadata read from storage, on the calling storage worker: what {@code DatasetInfoMapper} maps of
     * the stored metadata, and for results indexed by a mesh ({@link DatasetInfoMapper#MESH_FORMATS}) the spatial fields
     * of the mesh the {@code Cachetable} holds (field-values design §2.2, step 5), read without changing it.
     *
     * <p>This does not parse the mesh on top of what {@code info} read before: {@code read}'s {@code getDataIdentifiers}
     * already loads it into the dataset the {@code Cachetable} holds ({@code SimulationData.getVarAndFunctionDataIdentifiers}
     * calls {@code refreshMeshFile} for every format but COMSOL), and {@code mesh} returns that one (#2407 review,
     * risk 4: the uncounted memory of cached meshes is the dataset-metadata design's DM-19, not new here).
     */
    static DatasetInfo readInfo(DatasetStorage store, ResolvedDataset dataset, String version) throws DataAccessException {
        DatasetStorage.StoredMetadata stored = store.read(dataset.dataIdentifier());
        // A field data set lists the functions stored with it, as a simulation's results do and as RPC D1/D3 list them on
        // an ExternalDataIdentifier (decided 2026-12-04, dataset-metadata design §2.2): a set copied from a simulation's
        // results (fieldDataCopySim) has that simulation's .functions file; one made from an image (fieldDataAdd) has a
        // .functions file with no function in it, so it lists none.
        DatasetInfo info = DatasetInfoMapper.toDto(dataset.simulationKey().toString(), dataset.jobIndex(),
                dataset.dataSimulationKey().toString(), version, dataset.resultsFinal(), stored.format,
                stored.times, stored.identifiers, stored.functions, stored.particles,
                stored.nfsimMolecularConfigurations, stored.batchTables, stored.langevinTrajectory, stored.langevinSiteIds,
                stored.vtu, stored.postProcessing);
        if (DatasetInfoMapper.MESH_FORMATS.contains(stored.format)) {
            // non-spatial results (NFSim's included, since 2026-12-03) never get here: they have no spatial fields, so
            // no mesh endpoint serves them
            CartesianMesh mesh;
            try {
                mesh = store.mesh(dataset.dataIdentifier());
            } catch (DataAccessException | RuntimeException e) {
                if (!dataset.resultsFinal() && ResultsInProgress.isPartialResultsFile(e)) {
                    // a running solver's file not readable yet: not cached as info without spatial fields (whose version,
                    // from .log and .functions, would keep it until the log changes); the request answers no-results
                    throw e;
                }
                // the metadata are still the dataset's (#2407 review): it is answered without spatial fields, so the
                // mesh endpoints answer 404 for it, rather than info becoming a 500
                lg.warn("{}: its mesh could not be read; info has no spatial fields: {}", dataset, e.getMessage());
                mesh = null;
            }
            if (mesh != null) {
                info = DatasetInfoMapper.withMesh(info, mesh);
            }
        }
        return info;
    }

    // ------------------------------------------------------------------ the mesh (field-values design step 5)

    /**
     * The structure of mesh {@code meshId} of the dataset (design §2.1 #4).
     *
     * @throws ProblemException {@code not-found} (a mesh the dataset does not have), {@code validation-failed}
     *                          ({@code unsupported-mesh}), {@code no-results}, or {@code 503} with {@code Retry-After}
     */
    public org.vcell.api.dto.data.Mesh mesh(ResolvedDataset dataset, String meshId) throws DataAccessException {
        return meshReader().mesh(dataset, meshId);
    }

    /**
     * The {@code meshVersion} {@link #mesh} would answer, after the checks that it is served, from {@code stat}s; null
     * when it cannot be one.
     */
    public String meshVersion(ResolvedDataset dataset, String meshId) throws DataAccessException {
        return meshReader().meshVersion(dataset, meshId);
    }

    /**
     * An element table of mesh {@code meshId} (design §2.1 #5, #6) for a response in {@code form}, holding the
     * response's memory reservation, which the response releases ({@link MeshTableRead}).
     *
     * @param columns the membrane columns, in table order; ignored for the volume table
     * @throws ProblemException as {@link #mesh}, and {@code too-large}, or {@code 503} with no memory reservation free
     */
    public MeshTableRead meshTable(ResolvedDataset dataset, String meshId, MeshReader.Table table,
                                   java.util.Set<String> columns, BulkRepresentations.Form form) throws DataAccessException {
        return meshReader().table(dataset, meshId, table, columns, form);
    }

    /** The {@code ETag} {@link #meshTable} would answer, after the checks that it is served; null when it cannot be one. */
    public String meshTableVersion(ResolvedDataset dataset, String meshId, MeshReader.Table table,
                                   java.util.Set<String> columns, BulkRepresentations.Form form) throws DataAccessException {
        String meshVersion = meshReader().meshVersion(dataset, meshId, true);
        return meshVersion == null ? null : MeshReader.tableVersion(meshVersion, table, columns, form);
    }

    /**
     * The values of {@code variable} at {@code timeIndex} for a response in {@code form} (field-values design §4.2), of
     * the whole mesh or of {@code subdomain}, holding the response's memory reservation, which the response releases
     * ({@link FieldRead}).
     *
     * @throws ProblemException {@code validation-failed}, {@code too-large}, {@code no-results}, or {@code 503} with
     *                          {@code Retry-After} (storage busy or slow, or no memory reservation free)
     */
    public FieldRead fieldValues(ResolvedDataset dataset, String variable, int timeIndex, String subdomain,
                                 BulkRepresentations.Form form) throws DataAccessException {
        return fieldReader().read(dataset, variable, timeIndex, subdomain, form);
    }

    /**
     * The values of a {@code POST …/field-values/query} (field-values design §2.1 #8, build step 7): {@link #fieldValues}
     * for the query's variable, which may be one of its own functions ({@link FieldReader#query}).
     *
     * @throws ProblemException as {@link #fieldValues}; {@code validation-failed} also for the query's functions
     */
    public FieldRead fieldValuesQuery(ResolvedDataset dataset, org.vcell.api.dto.data.FieldValuesQuery query,
                                      BulkRepresentations.Form form) throws DataAccessException {
        return fieldReader().query(dataset, query, form);
    }

    /** The {@code valuesVersion} {@link #fieldValues} would answer, from {@code stat}s only (a conditional request). */
    public String fieldValuesVersion(ResolvedDataset dataset, String variable, int timeIndex, String subdomain,
                                     BulkRepresentations.Form form) throws DataAccessException {
        return fieldReader().valuesVersion(dataset, variable, timeIndex, subdomain, form);
    }

    /**
     * The particle positions at {@code timeIndex} (all species, or {@code species}) for a response in {@code form}
     * (field-values design §2.1 #9, step 8), holding the response's memory reservation, which the response releases
     * ({@link ParticleRead}).
     *
     * @throws ProblemException {@code validation-failed}, {@code too-large}, {@code no-results}, or {@code 503} with
     *                          {@code Retry-After} (storage busy or slow, or no memory reservation free)
     */
    public ParticleRead particles(ResolvedDataset dataset, int timeIndex, String species, BulkRepresentations.Form form)
            throws DataAccessException {
        return particleReader().read(dataset, timeIndex, species, form);
    }

    /** The {@code ETag} {@link #particles} would answer, after the checks that they are served, from {@code stat}s. */
    public String particlesVersion(ResolvedDataset dataset, int timeIndex, String species, BulkRepresentations.Form form)
            throws DataAccessException {
        return particleReader().version(dataset, timeIndex, species, form);
    }

    // ------------------------------------------------------------------ the 3D viewer's data (docs/api-v2-3d-viewer-data-design.md)

    /** The variables of the dataset's VTU meshes (§4 V1). */
    public org.vcell.api.dto.data.VtuVariables vtuVariables(ResolvedDataset dataset) throws DataAccessException {
        return vtuReader().variables(dataset);
    }

    /** The {@code ETag} {@link #vtuVariables} would answer, after the checks that they are served. */
    public String vtuVariablesVersion(ResolvedDataset dataset) throws DataAccessException {
        return vtuReader().variablesVersion(dataset);
    }

    /** The VTU meshes of one saved time (§4 V2), holding the response's reservation ({@link VtuMeshRead}). */
    public VtuMeshRead vtuMeshes(ResolvedDataset dataset, int timeIndex, BulkRepresentations.Form form)
            throws DataAccessException {
        return vtuReader().meshes(dataset, timeIndex, form);
    }

    /** The {@code ETag} {@link #vtuMeshes} would answer, from {@code stat}s. */
    public String vtuMeshesVersion(ResolvedDataset dataset, int timeIndex) throws DataAccessException {
        return vtuReader().meshesVersion(dataset, timeIndex);
    }

    /** The values of one VTU variable (§4 V3), holding the response's reservation ({@link VtuFieldRead}). */
    public VtuFieldRead vtuFieldValues(ResolvedDataset dataset, String variable, String domain, int timeIndex,
                                       BulkRepresentations.Form form) throws DataAccessException {
        return vtuReader().fieldValues(dataset, variable, domain, timeIndex, form);
    }

    /** The {@code ETag} {@link #vtuFieldValues} would answer, from {@code stat}s. */
    public String vtuFieldValuesVersion(ResolvedDataset dataset, String variable, String domain, int timeIndex,
                                        BulkRepresentations.Form form) throws DataAccessException {
        return vtuReader().fieldValuesVersion(dataset, variable, domain, timeIndex, form);
    }

    /** Values at points over saved times (docs/api-v2-time-series-design.md §3.2; RPC D16). */
    public HeldRead<org.vcell.api.dto.data.TimeSeries> timeSeries(ResolvedDataset dataset,
            org.vcell.api.dto.data.TimeSeriesQuery query, BulkRepresentations.Form form) throws DataAccessException {
        return timeSeriesReader().timeSeries(dataset, query, form);
    }

    /** Statistics of element regions over saved times (§3.3; RPC D16 with space statistics). */
    public HeldRead<org.vcell.api.dto.data.RegionStatistics> regionStatistics(ResolvedDataset dataset,
            org.vcell.api.dto.data.RegionStatisticsQuery query, BulkRepresentations.Form form) throws DataAccessException {
        return timeSeriesReader().regionStatistics(dataset, query, form);
    }

    /** Values along a sampled curve at one saved time (§3.4; RPC D4). */
    public HeldRead<org.vcell.api.dto.data.LineScan> lineScan(ResolvedDataset dataset,
            org.vcell.api.dto.data.LineScanQuery query) throws DataAccessException {
        return timeSeriesReader().lineScan(dataset, query);
    }

    /** P1: the post-processing catalogue (docs/api-v2-exports-postprocessing-design.md §5.1; RPC D18 Info). */
    public HeldRead<org.vcell.api.dto.data.PostProcessingInfo> postProcessingInfo(ResolvedDataset dataset)
            throws DataAccessException {
        return postProcessingReader().info(dataset);
    }

    /** P1 a page of statistics at a time ({@code statisticsFromTimeIndex}). */
    public HeldRead<org.vcell.api.dto.data.PostProcessingInfo> postProcessingInfo(ResolvedDataset dataset,
                                                                                   Integer statisticsFrom)
            throws DataAccessException {
        return postProcessingReader().info(dataset, statisticsFrom);
    }

    /** P1's {@code ETag}, from {@code stat}s. */
    public String postProcessingInfoVersion(ResolvedDataset dataset) throws DataAccessException {
        return postProcessingReader().infoVersion(dataset);
    }

    /** P2: a post-processing image at one post-processing time (§5.1; RPC D18 DataValues). */
    public HeldRead<org.vcell.api.dto.data.PostProcessingImageValues> postProcessingImage(ResolvedDataset dataset,
            String variable, int timeIndex, BulkRepresentations.Form form) throws DataAccessException {
        return postProcessingReader().image(dataset, variable, timeIndex, form);
    }

    /** P2's {@code ETag}, from {@code stat}s. */
    public String postProcessingImageVersion(ResolvedDataset dataset, String variable, int timeIndex,
                                             BulkRepresentations.Form form) throws DataAccessException {
        return postProcessingReader().imageVersion(dataset, variable, timeIndex, form);
    }

    /** P3: post-processing values at pixels over post-processing times (§5.1; RPC D18 TimeSeries). */
    public HeldRead<org.vcell.api.dto.data.PostProcessingTimeSeries> postProcessingTimeSeries(ResolvedDataset dataset,
            org.vcell.api.dto.data.PostProcessingTimeSeriesQuery query, BulkRepresentations.Form form)
            throws DataAccessException {
        return postProcessingReader().timeSeries(dataset, query, form);
    }

    /** One file of the dataset's FEniCSx bundle (§4 B1), streamed ({@link FileRead}). */
    public FileRead fenicsBundleFile(ResolvedDataset dataset, String path) throws DataAccessException {
        return bundleReader().file(dataset, path);
    }

    /** The {@code ETag} {@link #fenicsBundleFile} would answer, from {@code stat}s. */
    public String fenicsBundleFileVersion(ResolvedDataset dataset, String path) throws DataAccessException {
        return bundleReader().fileVersion(dataset, path);
    }

    /** Files of the dataset's FEniCSx bundle (§4 B2), a prefix of the paths. */
    public HeldRead<byte[][]> fenicsBundleFiles(ResolvedDataset dataset, org.vcell.api.dto.data.FenicsBundleFilesQuery query,
                                                BulkRepresentations.Form form) throws DataAccessException {
        return bundleReader().files(dataset, query, form);
    }

    /** Samples of the dataset's FEniCSx bundle (§4 B3), a prefix of the rows. */
    public HeldRead<org.vcell.solver.fenics.FenicsSamples> fenicsBundleSamples(ResolvedDataset dataset,
            org.vcell.api.dto.data.FenicsSamplesQuery query, BulkRepresentations.Form form) throws DataAccessException {
        return bundleReader().samples(dataset, query, form);
    }

    /** Located samples of the dataset's FEniCSx bundle (§4 B4), a prefix of the rows. */
    public HeldRead<org.vcell.solver.fenics.FenicsLocatedSamples> fenicsBundleLocatedSamples(ResolvedDataset dataset,
            org.vcell.api.dto.data.FenicsLocatedSamplesQuery query) throws DataAccessException {
        return bundleReader().located(dataset, query);
    }

    /**
     * The Chombo results' {@code .mesh.hdf5} (§4 M1, VD-4) for a streamed response, within
     * {@code bundle-file-max-bytes}: on a storage worker, from {@code stat}s, holding the response's reservation.
     *
     * @throws ProblemException {@code not-found} (a mesh the dataset does not have), {@code validation-failed}
     *                          ({@code unsupported-format} for results that are not Chombo's), {@code too-large},
     *                          {@code no-results}, or {@code 503}
     */
    public FileRead chomboMeshFile(ResolvedDataset dataset, String meshId) throws DataAccessException {
        String what = "Chombo mesh file of " + dataset;
        ByteReservations.Reservation reservation = fieldReader().reservations().open(what, dataset.share());
        try {
            DatasetStorage store = storage();
            return onStorage(store, dataset, what, () -> {
                ChomboFile f = chomboFile(store, dataset, meshId);
                // opened and measured here, on the worker; the body's chunks are read on the workers too
                java.nio.channels.FileChannel channel;
                long size;
                try {
                    channel = java.nio.channels.FileChannel.open(f.file.toPath(), java.nio.file.StandardOpenOption.READ);
                    size = channel.size();
                } catch (java.io.IOException e) {
                    throw new DataAccessException("could not open the Chombo mesh file of " + dataset + ": " + e.getMessage(), e);
                }
                try {
                    if (size > bundleFileMaxBytes) {
                        throw new ProblemException(ProblemType.TOO_LARGE, "The Chombo mesh file is " + size
                                + " bytes, more than the " + bundleFileMaxBytes + " one response may carry.");
                    }
                    reservation.resize(Math.max(1, size));
                    return new FileRead(channel, FileRead.onWorkers(workers(), what, store.onPrimary(dataset.dataIdentifier())),
                            size, f.version, CHOMBO_MESH_MEDIA_TYPE, reservation);
                } catch (RuntimeException | Error e) {
                    try {
                        channel.close();
                    } catch (java.io.IOException ignored) {
                        // closing a file only read
                    }
                    throw e;
                }
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /** The {@code ETag} {@link #chomboMeshFile} would answer, after the same checks, from {@code stat}s. */
    public String chomboMeshFileVersion(ResolvedDataset dataset, String meshId) throws DataAccessException {
        DatasetStorage store = storage();
        return onStorage(store, dataset, "Chombo mesh file version of " + dataset,
                () -> chomboFile(store, dataset, meshId).version);
    }

    /** The media type of a Chombo {@code .mesh.hdf5} (§5). */
    public static final String CHOMBO_MESH_MEDIA_TYPE = "application/x-hdf5";

    /** Changes whenever the representation of a Chombo mesh file changes: every M1 {@code ETag} changes. */
    static final String CHOMBO_MESH_FILE_VERSION = "chombo-mesh-file/1";

    private static final class ChomboFile {
        final java.io.File file;
        final long size;
        final String version;

        ChomboFile(java.io.File file, long size, String version) {
            this.file = file;
            this.size = size;
            this.version = version;
        }
    }

    private ChomboFile chomboFile(DatasetStorage store, ResolvedDataset dataset, String meshId) throws DataAccessException {
        DatasetInfo info = infoOnWorker(store, dataset);
        if (info.format() != org.vcell.api.dto.data.ResultsFormat.CHOMBO) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "These results are not Chombo results.",
                    java.util.List.of(org.vcell.api.mapping.data.VtuMapper.notChombo(info.format())));
        }
        if (!org.vcell.api.mapping.data.MeshMapper.MESH_ID.equals(meshId)) {
            throw new ProblemException(ProblemType.NOT_FOUND, "The results have no mesh " + meshId + ".");
        }
        java.io.File file = store.chomboMeshFile(dataset.dataIdentifier());
        if (file == null) {
            throw new ProblemException(ProblemType.NOT_FOUND, "The results have no Chombo mesh file.");
        }
        long size = file.length();
        String version = VtuReader.hash(CHOMBO_MESH_FILE_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), file.getName(), Long.toString(size), Long.toString(file.lastModified()));
        return new ChomboFile(file, size, version);
    }

    /**
     * Keeps the VTU scratch directory under {@code vcell.api.data.vtu-scratch-bytes} (§6, VD-1), least recently used
     * first, and deletes abandoned writes.
     */
    @Scheduled(identity = "data-vtu-scratch-sweep", every = "60s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
            skipExecutionIf = DataAreaNotServed.class)
    void sweepVtuScratch() {
        VtuScratch s = vtuScratch;
        if (s != null) {
            s.sweep();
        }
    }

    // ------------------------------------------------------------------ non-spatial results (non-spatial design)

    /**
     * A table of the job's non-spatial results ({@code values} or a Langevin batch table) for a response in
     * {@code form} (docs/api-v2-nonspatial-results-design.md §2, §5), holding the response's memory reservation, which
     * the response releases ({@link NonSpatialTableRead}).
     *
     * @throws ProblemException {@code validation-failed}, {@code not-found}, {@code too-large}, {@code no-results}, or
     *                          {@code 503} with {@code Retry-After}
     */
    public NonSpatialTableRead nonSpatialTable(ResolvedDataset dataset, org.vcell.api.dto.data.NonSpatialTableId table,
                                               BulkRepresentations.Form form) throws DataAccessException {
        return nonSpatialReader().table(dataset, table, form);
    }

    /** The {@code ETag} {@link #nonSpatialTable} would answer, after the checks that it is served, from {@code stat}s. */
    public String nonSpatialTableVersion(ResolvedDataset dataset, org.vcell.api.dto.data.NonSpatialTableId table,
                                         BulkRepresentations.Form form) throws DataAccessException {
        return nonSpatialReader().tableVersion(dataset, table, form);
    }

    /**
     * A trajectory file of the job (D8, §3.2) for a response that streams it, holding the copy buffer's reservation,
     * which the response releases ({@link OutputFileRead}).
     */
    public OutputFileRead outputFile(ResolvedDataset dataset, DatasetStorage.OutputFile which) throws DataAccessException {
        return nonSpatialReader().file(dataset, which);
    }

    /** The {@code ETag} {@link #outputFile} or {@link #nfsimSpecies} would answer, from {@code stat}s. */
    public String outputFileVersion(ResolvedDataset dataset, DatasetStorage.OutputFile which) throws DataAccessException {
        return nonSpatialReader().fileVersion(dataset, which);
    }

    /** The job's NFSim species list (D25, §3.3), holding the response's memory reservation ({@link NfsimSpeciesRead}). */
    public NfsimSpeciesRead nfsimSpecies(ResolvedDataset dataset) throws DataAccessException {
        return nonSpatialReader().nfsimSpecies(dataset);
    }

    /**
     * Releases the memory reservations of field responses past {@code vcell.api.data.write-timeout} (a slow or stalled
     * client, or a reservation its endpoint forgot to release) and closes their responses.
     */
    @Scheduled(identity = "data-field-write-deadline", every = "5s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
            skipExecutionIf = DataAreaNotServed.class)
    void expireOverdueFieldReads() {
        FieldReader r = fieldReader;
        if (r != null) {
            r.reservations().expireOverdue();
        }
    }

    /**
     * The dataset's {@code resultsVersion} alone (design §4.2: a conditional request costs the database steps and a few
     * {@code stat}s, without reading {@code .functions}).
     */
    public String resultsVersion(ResolvedDataset dataset) throws DataAccessException {
        DatasetStorage store = storage();
        return onStorage(store, dataset, "results version of " + dataset, () -> version(store, dataset));
    }

    /**
     * The readiness of primary simulation storage (§3.4, DM-23); bounded by {@code vcell.api.data.health-timeout}. DOWN,
     * with the reason, when the primary storage root is not configured.
     */
    public StorageReadiness.Result storageReadiness() {
        StorageReadiness r = readiness;
        if (r == null) {
            synchronized (this) {
                if (readiness == null) {
                    File root;
                    try {
                        root = primaryRoot();
                    } catch (IllegalStateException e) {
                        return StorageReadiness.Result.down(e.getMessage());
                    }
                    readiness = StorageReadiness.ofRoot(root, healthTimeout);
                }
                r = readiness;
            }
        }
        return r.check();
    }

    /**
     * Logs a {@code WARN} when every storage worker has been busy for {@code vcell.api.data.saturation-warn} (a stall
     * holding them, or more load than they serve), at most every five minutes. Exported continuously as the gauge
     * {@code vcell_api_data_workers_saturated_seconds}. Not a readiness check (DM-23: readiness is primary storage only).
     */
    @Scheduled(identity = "data-storage-saturation", every = "15s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
            skipExecutionIf = DataAreaNotServed.class)
    void checkSaturation() {
        DataStorageWorkers w = workers;
        if (w == null) {
            return;   // the data area has not been used here
        }
        Duration saturated = w.saturatedFor();
        long now = System.nanoTime();
        if (saturated.compareTo(saturationWarn) >= 0
                && (lastSaturationWarn == 0 || now - lastSaturationWarn >= SATURATION_WARN_EVERY.toNanos())) {
            lastSaturationWarn = now;
            lg.warn("simulation storage: all {} workers busy for {} s ({} on secondary storage); data reads answer 503",
                    w.size(), saturated.toSeconds(), w.busyOnSecondary());
        }
    }

    /** Runs {@code read} on a worker, holding a secondary permit when the dataset is not on primary storage. */
    private <T> T onStorage(DatasetStorage store, ResolvedDataset dataset, String what,
                            java.util.concurrent.Callable<T> read) throws DataAccessException {
        DataStorageWorkers w = workers();
        return ResultsInProgress.guard(dataset, () -> w.call(dataset.share(), what,
                () -> store.onPrimary(dataset.dataIdentifier()) ? read.call() : w.onSecondary(what, read)));
    }

    private static String version(DatasetStorage store, ResolvedDataset dataset) throws DataAccessException {
        String fingerprint = store.fingerprint(dataset.dataIdentifier());
        if (fingerprint == null) {
            // the job row says it has data, storage has none (removed, or never written where it is looked for)
            lg.warn("{}: {} but storage has no results files", dataset,
                    dataset.isFieldData() ? "its vc_externaldata row exists" : "the job row has data");
            throw noResultsFiles(dataset);
        }
        return dataset.resultsVersion(fingerprint);
    }

    private static Exception unwrap(Throwable e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        if (cause instanceof Error err) {
            throw err;
        }
        return cause instanceof Exception ex ? ex : new IllegalStateException(cause);
    }

    // ------------------------------------------------------------------ helpers

    private SimulationRow simulationRow(KeyValue simulationKey) throws DataAccessException, SQLException {
        SimulationRow row = simulationRows.getIfPresent(simulationKey);
        if (row == null) {
            SimulationRep rep = simulations.readSimulationRep(simulationKey);
            if (rep == null) {
                return null;   // not cached: a missing row is cheap to ask again, and may appear
            }
            row = new SimulationRow(rep.getOwner(), rep.getScanCount());
            simulationRows.put(simulationKey, row);
        }
        return row;
    }

    /** The latest task (highest task id) of one job; null if it has none. */
    static SimulationJobStatusPersistent latest(SimulationJobStatusPersistent[] tasks) {
        SimulationJobStatusPersistent latest = null;
        for (SimulationJobStatusPersistent task : tasks) {
            if (latest == null || task.getTaskID() > latest.getTaskID()) {
                latest = task;
            }
        }
        return latest;
    }

    /** The estimated size of a cached {@code DatasetInfo}, in bytes. */
    static int weigh(DatasetInfo info) {
        long bytes = INFO_OVERHEAD_BYTES + (long) INFO_BYTES_PER_TIME * info.times().size()
                + (long) INFO_BYTES_PER_VARIABLE * info.variables().size();
        return (int) Math.min(Integer.MAX_VALUE, bytes);
    }

    private Cache<String, DatasetInfo> datasetInfos() {
        Cache<String, DatasetInfo> c = datasetInfos;
        if (c == null) {
            synchronized (this) {
                if (datasetInfos == null) {
                    datasetInfos = CacheBuilder.newBuilder()
                            .maximumWeight(infoCacheBytes)
                            .weigher((String key, DatasetInfo info) -> weigh(info))
                            .recordStats().build();
                }
                c = datasetInfos;
            }
        }
        return c;
    }

    private FieldReader fieldReader() {
        FieldReader r = fieldReader;
        if (r == null) {
            synchronized (this) {
                if (fieldReader == null) {
                    fieldReader = newFieldReader(inflightBytes, fieldCacheBytes, fieldMaxValues, jsonMaxValues,
                            ArrowStream.DEFAULT_BATCH_VALUES);
                    lg.info("data area: field reads with {} bytes in flight, a {} byte field cache, at most {} values a field, "
                            + "write deadline {} s, client functions at most {} operations x values", inflightBytes,
                            fieldCacheBytes, fieldMaxValues, writeTimeout.toSeconds(), functionMaxWork);
                }
                r = fieldReader;
            }
        }
        return r;
    }

    private FieldReader newFieldReader(long inflight, long cacheBytes, long maxValues, long jsonMax, int batchValues) {
        return newFieldReader(inflight, cacheBytes, maxValues, jsonMax, batchValues, functionMaxWork);
    }

    private FieldReader newFieldReader(long inflight, long cacheBytes, long maxValues, long jsonMax, int batchValues,
                                       long maxWork) {
        // the anonymous share is at most the budget: a test's smaller budget leaves anonymous reads no share of their own
        return new FieldReader(this::storage, this::workers,
                new ByteReservations(inflight, Math.min(anonymousInflightBytes, inflight), writeTimeout, unwrittenTimeout,
                        FIELD_RETRY_AFTER_SECONDS, anonymousRetryAfter),
                dataset -> infoOnWorker(storage(), dataset), maxValues, jsonMax, cacheBytes, batchValues, maxWork);
    }

    /**
     * The mesh reader: the same storage, workers and {@code DatasetInfo} reads as fields, and the field reader's memory
     * reservations, so element tables and fields share one {@code inflight-bytes} budget and one write deadline sweep.
     */
    private MeshReader meshReader() {
        MeshReader r = meshReader;
        if (r == null) {
            synchronized (this) {
                if (meshReader == null) {
                    meshReader = new MeshReader(this::storage, this::workers, () -> fieldReader().reservations(),
                            dataset -> infoOnWorker(storage(), dataset), fieldMaxValues, jsonMaxValues,
                            ArrowStream.DEFAULT_BATCH_VALUES);
                }
                r = meshReader;
            }
        }
        return r;
    }

    /**
     * The particle reader: the same storage, workers and {@code DatasetInfo} reads as fields, the field reader's memory
     * reservations, and {@code field-max-values} and {@code json-max-values} as its limits (§4.3).
     */
    private ParticleReader particleReader() {
        ParticleReader r = particleReader;
        if (r == null) {
            synchronized (this) {
                if (particleReader == null) {
                    particleReader = new ParticleReader(this::storage, this::workers, () -> fieldReader().reservations(),
                            dataset -> infoOnWorker(storage(), dataset), fieldMaxValues, jsonMaxValues,
                            ArrowStream.DEFAULT_BATCH_VALUES);
                }
                r = particleReader;
            }
        }
        return r;
    }

    /** The VTU scratch directory (VD-1), made on first use. */
    VtuScratch vtuScratch() {
        VtuScratch s = vtuScratch;
        if (s == null) {
            synchronized (this) {
                if (vtuScratch == null) {
                    String dir = vtuScratchDir == null ? null : vtuScratchDir.map(String::trim).filter(d -> !d.isEmpty())
                            .orElse(null);
                    if (dir == null) {
                        dir = new File(System.getProperty("java.io.tmpdir"), "vcell-api-vtu-scratch").getPath();
                    }
                    vtuScratch = new VtuScratch(new File(dir).toPath(), vtuScratchBytes);
                    lg.info("data area: VTU scratch directory {} (at most {} bytes), VTU responses at most {} bytes, "
                            + "FEniCSx bundle files at most {} bytes", vtuScratch.root(), vtuScratchBytes, vtuMaxBytes,
                            bundleFileMaxBytes);
                }
                s = vtuScratch;
            }
        }
        return s;
    }

    /** The VTU reader: the same storage, workers, {@code DatasetInfo} reads and reservations as fields. */
    private VtuReader vtuReader() {
        VtuReader r = vtuReader;
        if (r == null) {
            synchronized (this) {
                if (vtuReader == null) {
                    vtuReader = new VtuReader(this::storage, this::workers, () -> fieldReader().reservations(),
                            dataset -> infoOnWorker(storage(), dataset), this::vtuScratch, vtuMaxBytes, fieldMaxValues,
                            jsonMaxValues, ArrowStream.DEFAULT_BATCH_VALUES);
                }
                r = vtuReader;
            }
        }
        return r;
    }

    /**
     * The non-spatial reader: the same storage, workers and {@code DatasetInfo} reads as fields, the field reader's
     * memory reservations, {@code field-max-values}, {@code json-max-values} and {@code file-max-bytes} as its limits.
     */
    private NonSpatialReader nonSpatialReader() {
        NonSpatialReader r = nonSpatialReader;
        if (r == null) {
            synchronized (this) {
                if (nonSpatialReader == null) {
                    nonSpatialReader = newNonSpatialReader(fieldMaxValues, jsonMaxValues, fileMaxBytes,
                            ArrowStream.DEFAULT_BATCH_VALUES);
                }
                r = nonSpatialReader;
            }
        }
        return r;
    }

    /**
     * The time-series reader: the same storage, workers and {@code DatasetInfo} reads as fields, the field reader's
     * memory reservations, and the time-series caps (TS-6).
     */
    private TimeSeriesReader timeSeriesReader() {
        TimeSeriesReader r = timeSeriesReader;
        if (r == null) {
            synchronized (this) {
                if (timeSeriesReader == null) {
                    timeSeriesReader = newTimeSeriesReader(fieldMaxValues, timeSeriesMaxWork, jsonMaxValues,
                            timeSeriesMaxTimes);
                    lg.info("data area: time series with at most {} values an answer, {} values read and {} saved "
                            + "times a request", fieldMaxValues, timeSeriesMaxWork, timeSeriesMaxTimes);
                }
                r = timeSeriesReader;
            }
        }
        return r;
    }

    /**
     * The post-processing reader: the same storage, workers, reservations and {@code DatasetInfo} reads as fields;
     * {@code field-max-values}, {@code timeseries-max-work} and {@code json-max-values} (§5.3).
     */
    private PostProcessingReader postProcessingReader() {
        PostProcessingReader r = postProcessingReader;
        if (r == null) {
            synchronized (this) {
                if (postProcessingReader == null) {
                    postProcessingReader = newPostProcessingReader(fieldMaxValues, timeSeriesMaxWork, jsonMaxValues);
                }
                r = postProcessingReader;
            }
        }
        return r;
    }

    private PostProcessingReader newPostProcessingReader(long maxValues, long maxWork, long jsonMax) {
        return new PostProcessingReader(this::storage, this::workers, () -> fieldReader().reservations(),
                dataset -> infoOnWorker(storage(), dataset), maxValues, maxWork, jsonMax);
    }

    private TimeSeriesReader newTimeSeriesReader(long maxValues, long maxWork, long jsonMax, int maxTimes) {
        return new TimeSeriesReader(this::storage, this::workers, () -> fieldReader().reservations(),
                dataset -> infoOnWorker(storage(), dataset), maxValues, maxWork, jsonMax, maxTimes,
                ArrowStream.DEFAULT_BATCH_VALUES);
    }

    /** The FEniCSx bundle reader: the same storage, workers and reservations as fields. */
    private FenicsBundleReader bundleReader() {
        FenicsBundleReader r = bundleReader;
        if (r == null) {
            synchronized (this) {
                if (bundleReader == null) {
                    bundleReader = new FenicsBundleReader(this::storage, this::workers, () -> fieldReader().reservations(),
                            bundleFileMaxBytes, jsonMaxValues, meshCacheBytes);
                }
                r = bundleReader;
            }
        }
        return r;
    }

    private NonSpatialReader newNonSpatialReader(long maxValues, long jsonMax, long fileMax, int batchValues) {
        return newNonSpatialReader(maxValues, jsonMax, fileMax, batchValues, tableCacheBytes);
    }

    private NonSpatialReader newNonSpatialReader(long maxValues, long jsonMax, long fileMax, int batchValues,
                                                 long tableCache) {
        NonSpatialReader previous = nonSpatialReader;
        if (previous != null) {
            previous.clearTableCache();   // gives its retained bytes back before a replacement keeps its own
        }
        lg.info("data area: non-spatial tables at most {} values, files at most {} bytes, a {} byte table cache "
                + "(retained from inflight-bytes)", maxValues, fileMax, tableCache);
        return new NonSpatialReader(this::storage, this::workers, () -> fieldReader().reservations(),
                dataset -> infoOnWorker(storage(), dataset), maxValues, jsonMax, fileMax, batchValues, tableCache);
    }

    private DataStorageWorkers workers() {
        DataStorageWorkers w = workers;
        if (w == null) {
            synchronized (this) {
                if (workers == null) {
                    workers = new DataStorageWorkers(workerCount, secondaryWorkerCount, anonymousWorkerCount,
                            anonymousSecondaryWorkerCount, anonymousQueueWait, anonymousQueueMax, anonymousRetryAfter,
                            timeout, RETRY_AFTER_SECONDS);
                    lg.info("data area: {} storage workers ({} for secondary storage, {} for anonymous reads, which wait up "
                                    + "to {} ms for one, at most {} at once), {} ms timeout; anonymous reads hold at most {} of "
                                    + "the {} bytes in flight", workerCount, secondaryWorkerCount, anonymousWorkerCount,
                            anonymousQueueWait.toMillis(), anonymousQueueMax, timeout.toMillis(), anonymousInflightBytes,
                            inflightBytes);
                    registerMetrics();
                }
                w = workers;
            }
        }
        return w;
    }

    /** Gauges of the worker pool, registered with the pool, so only pods that use the data area have them. */
    private void registerMetrics() {
        if (metricsRegistered) {
            return;
        }
        metricsRegistered = true;
        metrics.gauge(Metadata.builder().withName("vcell_api_data_workers_busy")
                        .withDescription("Simulation storage reads in progress (stalled ones included).").build(),
                () -> workers == null ? 0 : workers.busy());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_workers_secondary_busy")
                        .withDescription("Simulation storage reads in progress on secondary storage.").build(),
                () -> workers == null ? 0 : workers.busyOnSecondary());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_workers_saturated_seconds")
                        .withDescription("Seconds every simulation storage worker has been busy; 0 when one is free.").build(),
                () -> workers == null ? 0 : workers.saturatedFor().toSeconds());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_inflight_bytes")
                        .withDescription("Bytes reserved by field reads in flight (vcell.api.data.inflight-bytes).").build(),
                () -> fieldReader == null ? 0 : fieldReader.reservations().reservedBytes());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_anonymous_workers_busy")
                        .withDescription("Anonymous simulation storage reads in progress (vcell.api.data.anonymous-workers).").build(),
                () -> workers == null ? 0 : workers.anonymousBusy());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_anonymous_waiting")
                        .withDescription("Anonymous simulation storage reads waiting for the anonymous share now "
                                + "(vcell.api.data.anonymous-queue-max).").build(),
                () -> workers == null ? 0 : workers.anonymousWaiting());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_anonymous_secondary_waiting")
                        .withDescription("Anonymous reads of datasets on secondary storage waiting for an anonymous "
                                + "secondary-storage permit now.").build(),
                () -> workers == null ? 0 : workers.anonymousSecondaryWaiting());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_anonymous_inflight_bytes")
                        .withDescription("Bytes reserved by anonymous field reads in flight "
                                + "(vcell.api.data.anonymous-inflight-bytes).").build(),
                () -> fieldReader == null ? 0 : fieldReader.reservations().anonymousReservedBytes());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_field_cache_bytes")
                        .withDescription("Bytes held by the field cache (vcell.api.data.field-cache-bytes).").build(),
                () -> fieldReader == null ? 0 : fieldReader.cachedBytes());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_table_cache_bytes")
                        .withDescription("Bytes held by the non-spatial table cache (vcell.api.data.table-cache-bytes), "
                                + "retained from vcell.api.data.inflight-bytes.").build(),
                () -> nonSpatialReader == null ? 0 : nonSpatialReader.tableCacheBytes());
        metrics.gauge(Metadata.builder().withName("vcell_api_data_mesh_cache_bytes")
                        .withDescription("Bytes held by the FEniCSx mesh cache of located samples "
                                + "(vcell.api.data.mesh-cache-bytes), retained from vcell.api.data.inflight-bytes.").build(),
                () -> bundleReader == null ? 0 : bundleReader.meshCacheBytes());
    }

    private DatasetStorage storage() {
        DatasetStorage s = storage;
        if (s == null) {
            synchronized (this) {
                if (storage == null) {
                    File primary = primaryRoot();
                    String secondary = setting(PropertyLoader.secondarySimDataDirInternalProperty);
                    try {
                        storage = new SimulationStorage(primary, secondary == null ? null : new File(secondary), cacheBytes);
                    } catch (FileNotFoundException e) {
                        throw new IllegalStateException("data area: cannot use simulation storage at " + primary, e);
                    }
                    lg.info("data area: simulation storage {} (secondary {}), cache {} bytes ({} datasets)", primary,
                            secondary == null ? "the primary" : secondary, cacheBytes, cacheBytes / SimulationStorage.BYTES_PER_DATASET);
                }
                s = storage;
            }
        }
        return s;
    }

    private static String setting(String name) {
        return ConfigProvider.getConfig().getOptionalValue(name, String.class).filter(v -> !v.isBlank()).orElse(null);
    }

    private File primaryRoot() {
        String primary = primaryRootSetting.get();
        if (primary == null || primary.isBlank()) {
            throw new IllegalStateException("the data area needs " + PropertyLoader.primarySimDataDirInternalProperty
                    + " (VCELL_PRIMARYSIMDATADIR_INTERNAL), the root of primary simulation storage");
        }
        return new File(primary);
    }

    private static ProblemException notFound(KeyValue simulationKey) {
        return new ProblemException(ProblemType.NOT_FOUND, "No such simulation, or not one you can read.");
    }

    /**
     * {@code 404 no-results} for a dataset that resolved (a job row with data, or a field data row) and whose results
     * files storage does not have.
     */
    static ProblemException noResultsFiles(ResolvedDataset dataset) {
        return dataset.isFieldData()
                ? new ProblemException(ProblemType.NO_RESULTS, dataset.describe() + " has no data files.")
                : noResults(dataset.simulationKey(), dataset.jobIndex());
    }

    private static ProblemException noResults(KeyValue simulationKey, int jobIndex) {
        return new ProblemException(ProblemType.NO_RESULTS, "Simulation " + simulationKey + " has no results for job "
                + jobIndex + ": it has not run, or has written nothing yet.");
    }

    @PreDestroy
    void close() {
        DataStorageWorkers w = workers;
        if (w != null) {
            w.close();
        }
        StorageReadiness r = readiness;
        if (r != null) {
            r.close();
        }
    }

    // ------------------------------------------------------------------ test seams

    /** Replaces the storage (a stand-in that stalls, or fails if touched); returns the previous one, possibly null. */
    public DatasetStorage setStorageForTesting(DatasetStorage replacement) {
        synchronized (this) {
            DatasetStorage previous = storage;
            storage = replacement;
            return previous;
        }
    }

    /** Replaces the worker pool (another size or timeout); returns the previous one, possibly null. */
    public DataStorageWorkers setWorkersForTesting(DataStorageWorkers replacement) {
        synchronized (this) {
            DataStorageWorkers previous = workers;
            workers = replacement;
            return previous;
        }
    }

    /** Drops the readiness check, so the next {@link #storageReadiness()} builds it again from the configuration. */
    public void resetReadinessForTesting() {
        synchronized (this) {
            if (readiness != null) {
                readiness.close();
            }
            readiness = null;
        }
    }

    /**
     * Replaces where the primary root setting is read from (null: the configuration); returns nothing. Drops the
     * readiness check built from the previous one.
     */
    public void setPrimaryRootSettingForTesting(Supplier<String> setting) {
        synchronized (this) {
            primaryRootSetting = setting != null ? setting : () -> setting(PropertyLoader.primarySimDataDirInternalProperty);
        }
        resetReadinessForTesting();
    }

    /** Empties the caches of this store (not the {@code Cachetable} or the access policy's). */
    public void clearCachesForTesting() {
        simulationRows.invalidateAll();
        datasetInfos().invalidateAll();
        FieldReader r = fieldReader;
        if (r != null) {
            r.clearCache();
        }
        VtuReader v = vtuReader;
        if (v != null) {
            v.clearCache();
        }
        NonSpatialReader n = nonSpatialReader;
        if (n != null) {
            n.clearTableCache();
        }
        FenicsBundleReader b = bundleReader;
        if (b != null) {
            b.clearMeshCache();
        }
    }

    /**
     * Replaces the field reader with one of these limits (a null {@code inflight}: the configured one, built on next
     * use); returns the new one, or null.
     */
    public FieldReader setFieldLimitsForTesting(Long inflight, Long cacheBytes, Long maxValues, Integer batchValues) {
        return setFieldLimitsForTesting(inflight, cacheBytes, maxValues, jsonMaxValues, batchValues);
    }

    /** {@link #setFieldLimitsForTesting(Long, Long, Long, Integer)} with a JSON cap of its own ({@code json-max-values}). */
    public FieldReader setFieldLimitsForTesting(Long inflight, Long cacheBytes, Long maxValues, long jsonMax,
                                                Integer batchValues) {
        return setFieldLimitsForTesting(inflight, cacheBytes, maxValues, jsonMax, batchValues, functionMaxWork);
    }

    /** {@link #setFieldLimitsForTesting(Long, Long, Long, long, Integer)} with a {@code function-max-work} of its own. */
    public FieldReader setFieldLimitsForTesting(Long inflight, Long cacheBytes, Long maxValues, long jsonMax,
                                                Integer batchValues, long maxWork) {
        synchronized (this) {
            NonSpatialReader tables = nonSpatialReader;
            if (tables != null) {
                tables.clearTableCache();   // its entries are retained from the reservations being replaced
            }
            FenicsBundleReader bundles = bundleReader;
            if (bundles != null) {
                bundles.clearMeshCache();   // so are its
            }
            fieldReader = inflight == null ? null
                    : newFieldReader(inflight, cacheBytes, maxValues, jsonMax, batchValues, maxWork);
            return fieldReader;
        }
    }

    /**
     * Sets the anonymous share of {@code inflight-bytes} of the field readers built from now on (null: the configured
     * one); {@link #setFieldLimitsForTesting} then builds one with it.
     */
    public void setAnonymousInflightBytesForTesting(Long bytes) {
        synchronized (this) {
            anonymousInflightBytes = bytes != null ? bytes
                    : ConfigProvider.getConfig().getOptionalValue("vcell.api.data.anonymous-inflight-bytes", Long.class)
                    .orElse(AnonymousDataSharesCheck.DEFAULT_ANONYMOUS_INFLIGHT_BYTES);
        }
    }

    /**
     * Replaces the mesh reader with one of these limits (null {@code maxRows}: the configured ones, built on next use);
     * it shares the field reader's reservations.
     */
    public void setMeshLimitsForTesting(Long maxRows, Long jsonMaxValues, Integer batchRows) {
        synchronized (this) {
            meshReader = maxRows == null ? null : new MeshReader(this::storage, this::workers,
                    () -> fieldReader().reservations(), dataset -> infoOnWorker(storage(), dataset), maxRows,
                    jsonMaxValues, batchRows);
        }
    }

    /**
     * Replaces the particle reader with one of these limits (null {@code maxParticles}: the configured ones, built on
     * next use); it shares the field reader's reservations.
     */
    public void setParticleLimitsForTesting(Long maxParticles, Long jsonMaxValues, Integer batchRows) {
        synchronized (this) {
            particleReader = maxParticles == null ? null : new ParticleReader(this::storage, this::workers,
                    () -> fieldReader().reservations(), dataset -> infoOnWorker(storage(), dataset), maxParticles,
                    jsonMaxValues, batchRows);
        }
    }

    /** Replaces the VTU scratch directory (null: the configured one, made on next use); drops the VTU reader's cache. */
    public void setVtuScratchForTesting(VtuScratch scratch) {
        synchronized (this) {
            vtuScratch = scratch;
            vtuReader = null;
        }
    }

    /** The VTU scratch directory in use (made if need be). */
    public VtuScratch vtuScratchForTesting() {
        return vtuScratch();
    }

    /** Replaces the VTU reader with one of this {@code vtu-max-bytes} (null: the configured one, built on next use). */
    public void setVtuLimitsForTesting(Long vtuMaxBytes) {
        synchronized (this) {
            vtuReader = vtuMaxBytes == null ? null : new VtuReader(this::storage, this::workers,
                    () -> fieldReader().reservations(), dataset -> infoOnWorker(storage(), dataset), this::vtuScratch,
                    vtuMaxBytes, fieldMaxValues, jsonMaxValues, ArrowStream.DEFAULT_BATCH_VALUES);
        }
    }

    /**
     * Replaces the bundle reader with one of these limits (null {@code fileMaxBytes}: the configured ones, built on next
     * use): the largest file, B2's byte budget and B3's Arrow values budget.
     */
    public void setBundleLimitsForTesting(Long fileMaxBytes, Long filesMaxBytes, Long sampleMaxValues) {
        setBundleLimitsForTesting(fileMaxBytes, filesMaxBytes, sampleMaxValues, meshCacheBytes);
    }

    /** {@link #setBundleLimitsForTesting(Long, Long, Long)} with a {@code mesh-cache-bytes} of its own; the new reader. */
    public FenicsBundleReader setBundleLimitsForTesting(Long fileMaxBytes, Long filesMaxBytes, Long sampleMaxValues,
                                                        long meshCache) {
        return setBundleLimitsForTesting(fileMaxBytes, filesMaxBytes, sampleMaxValues, meshCache, jsonMaxValues);
    }

    /** {@link #setBundleLimitsForTesting(Long, Long, Long, long)} with a {@code json-max-values} of its own. */
    public FenicsBundleReader setBundleLimitsForTesting(Long fileMaxBytes, Long filesMaxBytes, Long sampleMaxValues,
                                                        long meshCache, long jsonMax) {
        synchronized (this) {
            FenicsBundleReader previous = bundleReader;
            if (previous != null) {
                previous.clearMeshCache();   // gives its retained bytes back before a replacement keeps its own
            }
            bundleReader = fileMaxBytes == null ? null : new FenicsBundleReader(this::storage, this::workers,
                    () -> fieldReader().reservations(), fileMaxBytes, jsonMax, filesMaxBytes, sampleMaxValues,
                    meshCache);
            return bundleReader;
        }
    }

    /** The bundle reader in use (built on first use; tests). */
    FenicsBundleReader bundleReaderForTesting() {
        return bundleReader();
    }

    /** Sets {@code bundle-file-max-bytes} of the Chombo mesh file (null: the configured one). */
    public void setChomboMeshFileMaxBytesForTesting(Long bytes) {
        synchronized (this) {
            bundleFileMaxBytes = bytes != null ? bytes : ConfigProvider.getConfig()
                    .getOptionalValue("vcell.api.data.bundle-file-max-bytes", Long.class).orElse(134217728L);
        }
    }

    /**
     * Replaces the non-spatial reader with one of these limits (null {@code maxValues}: the configured ones, built on
     * next use); it shares the field reader's reservations.
     */
    public void setNonSpatialLimitsForTesting(Long maxValues, Long jsonMaxValues, Long fileMaxBytes, Integer batchValues) {
        setNonSpatialLimitsForTesting(maxValues, jsonMaxValues, fileMaxBytes, batchValues, tableCacheBytes);
    }

    /** {@link #setNonSpatialLimitsForTesting(Long, Long, Long, Integer)} with a {@code table-cache-bytes} of its own. */
    public NonSpatialReader setNonSpatialLimitsForTesting(Long maxValues, Long jsonMaxValues, Long fileMaxBytes,
                                                          Integer batchValues, long tableCache) {
        synchronized (this) {
            NonSpatialReader previous = nonSpatialReader;
            if (maxValues == null && previous != null) {
                previous.clearTableCache();
            }
            nonSpatialReader = maxValues == null ? null
                    : newNonSpatialReader(maxValues, jsonMaxValues, fileMaxBytes, batchValues, tableCache);
            return nonSpatialReader;
        }
    }

    /**
     * Replaces the time-series reader with one of these caps (null {@code maxValues}: the configured ones, built on
     * next use); it shares the field reader's reservations.
     */
    public void setTimeSeriesLimitsForTesting(Long maxValues, Long maxWork, Long jsonMaxValues) {
        setTimeSeriesLimitsForTesting(maxValues, maxWork, jsonMaxValues, timeSeriesMaxTimes);
    }

    /** As {@link #setTimeSeriesLimitsForTesting(Long, Long, Long)}, with this saved-time cap too. */
    public void setTimeSeriesLimitsForTesting(Long maxValues, Long maxWork, Long jsonMaxValues, int maxTimes) {
        synchronized (this) {
            timeSeriesReader = maxValues == null ? null
                    : newTimeSeriesReader(maxValues, maxWork, jsonMaxValues, maxTimes);
        }
    }

    /** Replaces the post-processing reader with one of these limits (null: the configured ones, on next use). */
    public void setPostProcessingLimitsForTesting(Long maxValues, Long maxWork, Long jsonMaxValues) {
        synchronized (this) {
            postProcessingReader = maxValues == null ? null : newPostProcessingReader(maxValues, maxWork, jsonMaxValues);
        }
    }

    /** The {@code DatasetInfo} cache's hit count. */
    public long datasetInfoHitsForTesting() {
        return datasetInfos().stats().hitCount();
    }
}
