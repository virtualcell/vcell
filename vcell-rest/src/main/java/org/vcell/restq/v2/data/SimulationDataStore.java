package org.vcell.restq.v2.data;

import java.io.File;
import java.io.FileNotFoundException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationExecutionStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.data.DatasetInfoMapper;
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
 * {@code 503} with {@code Retry-After}; when every worker is busy, {@code 503} at once. Reads go through an in-process
 * {@code DataSetControllerImpl} with a {@code Cachetable} of {@code vcell.simdataCacheSize} bytes (DM-10, DM-19).
 *
 * <p><b>Caches</b> (§4.1): simulation rows (10,000, 10 minutes; a deleted simulation answers 404 within 10 minutes);
 * {@code DatasetInfo} by its {@code resultsVersion} and the named simulation (2,000, least recently used), so an unchanged
 * dataset costs two {@code stat}s and no parse; access decisions are {@link AccessPolicy}'s own (60 s).
 *
 * <p>The beans of the data area are {@code @ApplicationScoped}, so a pod that never serves the data area never builds
 * the {@code DataSetControllerImpl}, its {@code Cachetable} or the worker pool (§3.2).
 */
@ApplicationScoped
public class SimulationDataStore {

    private static final Logger lg = LogManager.getLogger(SimulationDataStore.class);

    /** {@code Retry-After} of a storage {@code 503} (design §3.3). */
    public static final int RETRY_AFTER_SECONDS = 30;

    static final long SIMULATION_ROWS = 10_000;
    static final Duration SIMULATION_ROW_TTL = Duration.ofMinutes(10);
    static final long DATASET_INFOS = 2_000;

    @Inject
    AccessPolicy accessPolicy;

    @Inject
    SimulationRestService simulations;

    @ConfigProperty(name = "vcell.api.data.workers", defaultValue = "16")
    int workerCount;

    @ConfigProperty(name = "vcell.api.data.timeout", defaultValue = "30s")
    Duration timeout;

    @ConfigProperty(name = "vcell.api.data.health-timeout", defaultValue = "2s")
    Duration healthTimeout;

    /** Bytes the {@code Cachetable} may hold, counted at 2,000 per dataset (DM-19). */
    @ConfigProperty(name = "vcell.simdataCacheSize", defaultValue = "500000")
    long cacheBytes;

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

    private final Cache<String, DatasetInfo> datasetInfos = CacheBuilder.newBuilder()
            .maximumSize(DATASET_INFOS).recordStats().build();

    private volatile DataStorageWorkers workers;
    private volatile DatasetStorage storage;
    private volatile StorageReadiness readiness;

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
                latest.getSchedulerStatus().isDone());
    }

    // ------------------------------------------------------------------ storage (worker pool only)

    /**
     * The dataset's metadata (§2.7 steps 6-7): from the {@code DatasetInfo} cache when its {@code resultsVersion} is
     * unchanged, else read from storage. One worker, one timeout, for the whole read.
     *
     * @throws ProblemException {@code no-results} when storage has no results files; {@code 503} (with
     *                          {@code Retry-After}) when storage is busy or does not answer in time
     */
    public DatasetInfo datasetInfo(ResolvedDataset dataset) throws DataAccessException {
        DatasetStorage store = storage();
        return workers().call("dataset info of " + dataset, () -> {
            String version = version(store, dataset);
            String cacheKey = dataset.simulationKey() + "/" + version;
            DatasetInfo cached = datasetInfos.getIfPresent(cacheKey);
            if (cached != null) {
                return cached;
            }
            DatasetStorage.StoredMetadata stored = store.read(dataset.dataIdentifier());
            DatasetInfo info = DatasetInfoMapper.toDto(dataset.simulationKey().toString(), dataset.jobIndex(),
                    dataset.dataSimulationKey().toString(), version, dataset.resultsFinal(), stored.format, stored.times,
                    stored.identifiers, stored.functions, stored.particles, stored.nfsimMolecularConfigurations);
            datasetInfos.put(cacheKey, info);
            return info;
        });
    }

    /**
     * The dataset's {@code resultsVersion} alone (design §4.2: a conditional request costs the database steps and one
     * {@code stat}, without reading {@code .functions}).
     */
    public String resultsVersion(ResolvedDataset dataset) throws DataAccessException {
        DatasetStorage store = storage();
        return workers().call("results version of " + dataset, () -> version(store, dataset));
    }

    /** The readiness of primary simulation storage (§3.4, DM-23); bounded by {@code vcell.api.data.health-timeout}. */
    public StorageReadiness.Result storageReadiness() {
        StorageReadiness r = readiness;
        if (r == null) {
            synchronized (this) {
                if (readiness == null) {
                    readiness = StorageReadiness.ofRoot(primaryRoot(), healthTimeout);
                }
                r = readiness;
            }
        }
        return r.check();
    }

    private static String version(DatasetStorage store, ResolvedDataset dataset) throws DataAccessException {
        String fingerprint = store.fingerprint(dataset.dataIdentifier());
        if (fingerprint == null) {
            // the job row says it has data, storage has none (removed, or never written where it is looked for)
            lg.warn("{}: the job row has data but storage has no results files", dataset);
            throw noResults(dataset.simulationKey(), dataset.jobIndex());
        }
        return dataset.resultsVersion(fingerprint);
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

    private DataStorageWorkers workers() {
        DataStorageWorkers w = workers;
        if (w == null) {
            synchronized (this) {
                if (workers == null) {
                    workers = new DataStorageWorkers(workerCount, timeout, RETRY_AFTER_SECONDS);
                    lg.info("data area: {} storage workers, {} ms timeout", workerCount, timeout.toMillis());
                }
                w = workers;
            }
        }
        return w;
    }

    private DatasetStorage storage() {
        DatasetStorage s = storage;
        if (s == null) {
            synchronized (this) {
                if (storage == null) {
                    File primary = primaryRoot();
                    String secondary = PropertyLoader.getProperty(PropertyLoader.secondarySimDataDirInternalProperty, null);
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

    private static File primaryRoot() {
        String primary = PropertyLoader.getProperty(PropertyLoader.primarySimDataDirInternalProperty, null);
        if (primary == null || primary.isBlank()) {
            throw new IllegalStateException("the data area needs " + PropertyLoader.primarySimDataDirInternalProperty
                    + " (VCELL_PRIMARYSIMDATADIR_INTERNAL), the root of primary simulation storage");
        }
        return new File(primary);
    }

    private static ProblemException notFound(KeyValue simulationKey) {
        return new ProblemException(ProblemType.NOT_FOUND, "No simulation " + simulationKey + " that you can read.");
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

    /** Empties the caches of this store (not the {@code Cachetable} or the access policy's). */
    public void clearCachesForTesting() {
        simulationRows.invalidateAll();
        datasetInfos.invalidateAll();
    }

    /** The {@code DatasetInfo} cache's hit count. */
    public long datasetInfoHitsForTesting() {
        return datasetInfos.stats().hitCount();
    }
}
