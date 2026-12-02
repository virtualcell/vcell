package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The data store of the data area (docs/api-v2-dataset-metadata-design.md §8 step 5) against the test database:
 * <ul>
 *   <li><b>resolution</b> (§2.7 steps 2-5) through the run-control resolver (#2328): a named simulation, a never-started
 *       child of a same-owner parent, a child of another owner's parent, a started child; access on the named
 *       simulation; job index against the scan count;</li>
 *   <li><b>DM-7</b>: no job row, or a latest row without {@code hasData}, is {@code no-results} without touching
 *       storage;</li>
 *   <li><b>storage stalls</b> (DM-9): {@code 503} with {@code Retry-After} within the timeout;</li>
 *   <li>the <b>{@code DatasetInfo} cache</b>: a miss reads storage, a hit does not, a new {@code resultsVersion} reads
 *       again; and a real read of the finite volume fixture.</li>
 * </ul>
 * Storage is replaced by stand-ins through the store's test seams; documents are saved, and child links and job rows
 * written, as {@code ChildSimulationResolutionTest} does.
 */
@QuarkusTest
public class SimulationDataStoreTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";

    @Inject
    SimulationDataStore store;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private DataStorageWorkers previousWorkers;
    private DataStorageWorkers testWorkers;
    private int documents;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, SITE);
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
    }

    @AfterAll
    public static void restoreConfig() {
        if (previousServerID != null) PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
        VCMongoMessage.enabled = previousMongoEnabled;
    }

    @BeforeEach
    public void setup() throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        previousStorage = store.setStorageForTesting(new UntouchableStorage());
        testWorkers = new DataStorageWorkers(2, 1, Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS);
        previousWorkers = store.setWorkersForTesting(testWorkers);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        DataStorageWorkers replaced = store.setWorkersForTesting(previousWorkers);
        testWorkers.close();
        if (replaced != testWorkers) {
            replaced.close();
        }
        store.clearCachesForTesting();
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ fixtures

    /** A saved BioModel of {@code owner}; returns the key of its one simulation. */
    private KeyValue simulation(User owner) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DataStoreModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        assertEquals(1, sims.length, "fixture: one simulation");
        return sims[0];
    }

    /** Points {@code child}'s parentSimRef at {@code parent}, as a math-equivalent re-save does. */
    private void setParent(KeyValue child, KeyValue parent) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement("UPDATE vc_simulation SET parentSimRef = ? WHERE id = ?")) {
            ps.setLong(1, Long.parseLong(parent.toString()));
            ps.setLong(2, Long.parseLong(child.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        }
    }

    /** A completed job 0 with data, task {@code taskId}. */
    private void ranWithData(User owner, KeyValue sim, int taskId) throws Exception {
        rows.insert(owner, sim, 0, taskId, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
    }

    private static void assertProblem(ProblemType type, ThrowingRunnable call) {
        ProblemException e = assertThrows(ProblemException.class, call::run);
        assertEquals(type, e.type(), e.getMessage());
    }

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws Exception;
    }

    // ------------------------------------------------------------------ resolution

    @Test
    public void aNamedSimulationWithDataResolvesToItself() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        ResolvedDataset d = store.resolve(NAGIOS, sim, 0);
        assertEquals(sim, d.simulationKey());
        assertEquals(sim, d.dataSimulationKey());
        assertEquals(NAGIOS.getID(), d.owner().getID());
        assertEquals(16, d.taskId());
        assertTrue(d.resultsFinal());
        assertEquals(sim, d.dataIdentifier().getSimulationKey());
        assertEquals("vcellNagios", d.dataIdentifier().getOwner().getName(), "the named simulation's owner names the directory");
    }

    @Test
    public void theLatestJobRowDecides() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        rows.insert(NAGIOS, sim, 0, 32, SimulationJobRows.DAY2, SchedulerStatus.RUNNING, SITE, "nodeB", true);
        ResolvedDataset d = store.resolve(NAGIOS, sim, 0);
        assertEquals(32, d.taskId());
        assertTrue(!d.resultsFinal(), "a running job's results still change");
    }

    @Test
    public void aNeverStartedChildOfASameOwnerParentReadsTheParentsResults() throws Exception {
        KeyValue parent = simulation(NAGIOS);
        KeyValue child = simulation(NAGIOS);
        setParent(child, parent);
        ranWithData(NAGIOS, parent, 16);
        ResolvedDataset d = store.resolve(NAGIOS, child, 0);
        assertEquals(child, d.simulationKey(), "named as asked");
        assertEquals(parent, d.dataSimulationKey(), "the parent's results");
        assertEquals(parent, d.dataIdentifier().getSimulationKey());
    }

    @Test
    public void aChildOfAnotherOwnersParentIsItsOwnDataSimulation() throws Exception {
        KeyValue parent = simulation(NAGIOS);
        KeyValue child = simulation(OTHER);
        setParent(child, parent);
        ranWithData(NAGIOS, parent, 16);
        // the parent's results are not followed: the child has none of its own
        assertProblem(ProblemType.NO_RESULTS, () -> store.resolve(OTHER, child, 0));
        ranWithData(OTHER, child, 16);
        assertEquals(child, store.resolve(OTHER, child, 0).dataSimulationKey());
    }

    @Test
    public void aStartedChildReadsItsOwnResults() throws Exception {
        KeyValue parent = simulation(NAGIOS);
        KeyValue child = simulation(NAGIOS);
        setParent(child, parent);
        ranWithData(NAGIOS, parent, 16);
        assertEquals(parent, store.resolve(NAGIOS, child, 0).dataSimulationKey(), "before the start");
        // started: its own job row (still without data) makes it independent at once, not cached
        rows.insert(NAGIOS, child, 0, 16, SimulationJobRows.DAY2, SchedulerStatus.WAITING, SITE, null, false);
        assertProblem(ProblemType.NO_RESULTS, () -> store.resolve(NAGIOS, child, 0));
        rows.insert(NAGIOS, child, 0, 32, SimulationJobRows.DAY3, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        ResolvedDataset d = store.resolve(NAGIOS, child, 0);
        assertEquals(child, d.dataSimulationKey());
        assertEquals(32, d.taskId());
    }

    @Test
    public void accessIsDecidedOnTheNamedSimulation() throws Exception {
        KeyValue sim = simulation(NAGIOS);     // private: owner only
        ranWithData(NAGIOS, sim, 16);
        assertProblem(ProblemType.NOT_FOUND, () -> store.resolve(OTHER, sim, 0));
        assertProblem(ProblemType.NOT_FOUND, () -> store.resolve(null, sim, 0));
        // the parent is readable by its owner, the child is not readable by another user: refused before resolution
        KeyValue child = simulation(NAGIOS);
        setParent(child, sim);
        assertProblem(ProblemType.NOT_FOUND, () -> store.resolve(OTHER, child, 0));
    }

    @Test
    public void unknownSimulationsAndJobsAreNotFound() throws Exception {
        assertProblem(ProblemType.NOT_FOUND, () -> store.resolve(NAGIOS, new KeyValue("999999999"), 0));
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        assertProblem(ProblemType.NOT_FOUND, () -> store.resolve(NAGIOS, sim, 1));   // scan count 1
        assertThrows(IllegalArgumentException.class, () -> store.resolve(NAGIOS, sim, -1));
    }

    // ------------------------------------------------------------------ DM-7: before storage

    @Test
    public void noJobRowIsNoResultsWithoutTouchingStorage() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        assertProblem(ProblemType.NO_RESULTS, () -> store.resolve(NAGIOS, sim, 0));   // UntouchableStorage installed
    }

    @Test
    public void aLatestJobRowWithoutDataIsNoResultsWithoutTouchingStorage() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        // a new run, not written anything yet: its row decides, not the earlier run's
        rows.insert(NAGIOS, sim, 0, 32, SimulationJobRows.DAY2, SchedulerStatus.FAILED, SITE, "nodeA", false);
        assertProblem(ProblemType.NO_RESULTS, () -> store.resolve(NAGIOS, sim, 0));
    }

    @Test
    public void aJobRowWithDataButNoFilesIsNoResults() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        ResolvedDataset d = store.resolve(NAGIOS, sim, 0);
        store.setStorageForTesting(new CountingStorage(null));
        assertProblem(ProblemType.NO_RESULTS, () -> store.datasetInfo(d));
        assertProblem(ProblemType.NO_RESULTS, () -> store.resultsVersion(d));
    }

    // ------------------------------------------------------------------ DM-9: stalls

    @Test
    public void aStalledStorageAnswers503WithinTheTimeout() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        ResolvedDataset d = store.resolve(NAGIOS, sim, 0);
        CountDownLatch storageAnswers = new CountDownLatch(1);
        store.setStorageForTesting(new StalledStorage(storageAnswers));
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                long start = System.nanoTime();
                ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class, () -> store.datasetInfo(d));
                long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                assertEquals(ProblemType.SERVICE_UNAVAILABLE, e.type());
                assertEquals(30, e.retryAfterSeconds());
                assertTrue(ms < 300 + 1_000, "within the timeout: " + ms + " ms");
                // the second stall fills the pool; the third request is refused at once
                assertThrows(ServiceUnavailableException.class, () -> store.resultsVersion(d));
                long s = System.nanoTime();
                assertThrows(ServiceUnavailableException.class, () -> store.datasetInfo(d));
                assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - s) < 300, "refused without waiting");
                assertEquals(2, testWorkers.busy(), "the pool is bounded");
            });
        } finally {
            storageAnswers.countDown();
        }
    }

    /**
     * A stalled secondary server holds at most vcell.api.data.secondary-workers workers: with 4 workers and 2 secondary
     * permits, requests for a dataset on secondary storage stall two workers, the next ones are refused at once, and a
     * dataset on primary storage is still read.
     */
    @Test
    public void aSecondaryStallDoesNotBlockAPrimaryRead() throws Exception {
        KeyValue onSecondary = simulation(NAGIOS);
        KeyValue onPrimary = simulation(NAGIOS);
        ranWithData(NAGIOS, onSecondary, 16);
        ranWithData(NAGIOS, onPrimary, 16);
        ResolvedDataset secondaryDataset = store.resolve(NAGIOS, onSecondary, 0);
        ResolvedDataset primaryDataset = store.resolve(NAGIOS, onPrimary, 0);
        CountDownLatch secondaryAnswers = new CountDownLatch(1);
        DataStorageWorkers four = new DataStorageWorkers(4, 2, Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS);
        store.setWorkersForTesting(four);
        store.setStorageForTesting(new SecondaryStalledStorage(onSecondary, secondaryAnswers));
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                for (int i = 0; i < 6; i++) {
                    assertThrows(ServiceUnavailableException.class, () -> store.datasetInfo(secondaryDataset));
                }
                assertEquals(2, four.busyOnSecondary());
                assertEquals(2, four.busy(), "the stalls hold only the secondary permits' workers");
                DatasetInfo info = store.datasetInfo(primaryDataset);
                assertEquals(onPrimary.toString(), info.simulationId(), "a primary dataset is still read");
            });
        } finally {
            secondaryAnswers.countDown();
        }
    }

    /** Primary storage answers; the one simulation on secondary storage stalls until released. */
    static final class SecondaryStalledStorage implements DatasetStorage {
        private final KeyValue onSecondary;
        private final CountDownLatch secondaryAnswers;

        SecondaryStalledStorage(KeyValue onSecondary, CountDownLatch secondaryAnswers) {
            this.onSecondary = onSecondary;
            this.secondaryAnswers = secondaryAnswers;
        }

        @Override
        public boolean onPrimary(VCSimulationDataIdentifier id) {
            return !id.getSimulationKey().equals(onSecondary);
        }

        @Override
        public String fingerprint(VCSimulationDataIdentifier id) {
            if (onPrimary(id)) {
                return "log:1:1|functions:1:1";
            }
            while (true) {
                try {
                    secondaryAnswers.await();
                    return "late";
                } catch (InterruptedException ignored) {
                    // a hard mount cannot be interrupted
                }
            }
        }

        @Override
        public StoredMetadata read(VCSimulationDataIdentifier id) {
            return new StoredMetadata(ResultsFormat.NONSPATIAL, new double[]{0, 1}, new DataIdentifier[0],
                    new AnnotatedFunction[0], false, false);
        }
    }

    // ------------------------------------------------------------------ readiness

    @Test
    public void readinessWithoutThePrimaryRootSettingIsDownWithTheReason() {
        store.setPrimaryRootSettingForTesting(() -> null);
        try {
            StorageReadiness.Result r = store.storageReadiness();
            assertTrue(!r.up());
            assertTrue(r.reason().contains(PropertyLoader.primarySimDataDirInternalProperty), r.reason());
        } finally {
            store.setPrimaryRootSettingForTesting(null);
        }
    }

    @Test
    public void readinessOfAnUnreachableRootIsDown() {
        store.setPrimaryRootSettingForTesting(() -> "/no/such/simdata/root");
        try {
            StorageReadiness.Result r = store.storageReadiness();
            assertTrue(!r.up());
            assertTrue(r.reason().contains("not a readable directory"), r.reason());
        } finally {
            store.setPrimaryRootSettingForTesting(null);
        }
        assertTrue(store.storageReadiness().up(), "the test profile's root is a directory");
    }

    // ------------------------------------------------------------------ the DatasetInfo cache

    @Test
    public void theDatasetInfoCacheHitsUntilTheResultsVersionChanges() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        ResolvedDataset d = store.resolve(NAGIOS, sim, 0);
        CountingStorage storage = new CountingStorage("log:1:1|functions:1:1");
        store.setStorageForTesting(storage);

        long hits = store.datasetInfoHitsForTesting();
        DatasetInfo first = store.datasetInfo(d);
        assertEquals(1, storage.reads.get(), "a miss reads storage");
        DatasetInfo second = store.datasetInfo(d);
        assertEquals(1, storage.reads.get(), "a hit does not");
        assertEquals(hits + 1, store.datasetInfoHitsForTesting());
        assertEquals(first, second);
        assertEquals(first.resultsVersion(), store.resultsVersion(d));
        assertEquals(3, storage.fingerprints.get(), "the version alone is one fingerprint...");
        assertEquals(1, storage.reads.get(), "...and no read");

        // a live run saves another time: the version changes, and the next read misses
        storage.fingerprint = "log:2:2|functions:1:1";
        DatasetInfo third = store.datasetInfo(d);
        assertEquals(2, storage.reads.get());
        assertNotEquals(first.resultsVersion(), third.resultsVersion());

        // a new run of the simulation (new task id) with the same files is a new version too
        rows.insert(NAGIOS, sim, 0, 32, SimulationJobRows.DAY2, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        DatasetInfo fourth = store.datasetInfo(store.resolve(NAGIOS, sim, 0));
        assertEquals(3, storage.reads.get());
        assertNotEquals(third.resultsVersion(), fourth.resultsVersion());
    }

    /** Concurrent misses of one dataset version read storage once; every request gets that one answer. */
    @Test
    public void concurrentMissesReadStorageOnce() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        ResolvedDataset d = store.resolve(NAGIOS, sim, 0);
        int n = 6;
        DataStorageWorkers wide = new DataStorageWorkers(n, 1, Duration.ofSeconds(5), SimulationDataStore.RETRY_AFTER_SECONDS);
        store.setWorkersForTesting(wide);
        CountingStorage storage = new CountingStorage("log:1:1|functions:1:1") {
            @Override
            public StoredMetadata read(VCSimulationDataIdentifier id) {
                // hold the first read until every request has asked for the version, so all of them miss together
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (fingerprints.get() < n && System.nanoTime() < deadline) {
                    Thread.onSpinWait();
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return super.read(id);
            }
        };
        store.setStorageForTesting(storage);
        ExecutorService requests = Executors.newFixedThreadPool(n);
        try {
            List<Future<DatasetInfo>> answers = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                answers.add(requests.submit(() -> store.datasetInfo(d)));
            }
            DatasetInfo first = answers.get(0).get(10, TimeUnit.SECONDS);
            for (Future<DatasetInfo> a : answers) {
                assertEquals(first, a.get(10, TimeUnit.SECONDS));
            }
        } finally {
            requests.shutdownNow();
        }
        assertEquals(n, storage.fingerprints.get(), "every request asked for the version");
        assertEquals(1, storage.reads.get(), "one storage read for all concurrent misses");
    }

    @Test
    public void theCacheWeighsByTimesAndVariables() throws Exception {
        KeyValue sim = simulation(NAGIOS);
        ranWithData(NAGIOS, sim, 16);
        store.setStorageForTesting(new CountingStorage("log:1:1|functions:1:1"));
        DatasetInfo info = store.datasetInfo(store.resolve(NAGIOS, sim, 0));
        assertEquals(SimulationDataStore.INFO_OVERHEAD_BYTES + 2 * SimulationDataStore.INFO_BYTES_PER_TIME,
                SimulationDataStore.weigh(info));
    }

    @Test
    public void aChildAndItsParentShareTheVersionButNotTheEntry() throws Exception {
        KeyValue parent = simulation(NAGIOS);
        KeyValue child = simulation(NAGIOS);
        setParent(child, parent);
        ranWithData(NAGIOS, parent, 16);
        CountingStorage storage = new CountingStorage("log:1:1|functions:1:1");
        store.setStorageForTesting(storage);
        DatasetInfo viaParent = store.datasetInfo(store.resolve(NAGIOS, parent, 0));
        DatasetInfo viaChild = store.datasetInfo(store.resolve(NAGIOS, child, 0));
        assertEquals(viaParent.resultsVersion(), viaChild.resultsVersion(), "the same results");
        assertEquals(parent.toString(), viaChild.dataSimulationId());
        assertEquals(child.toString(), viaChild.simulationId(), "each names the simulation as asked");
        assertEquals(parent.toString(), viaParent.simulationId());
    }

    @Test
    public void readsTheFiniteVolumeFixture() throws Exception {
        DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        TestEndpointUtils.insertAdminsSimulation(db, agroalConnectionFactory);
        KeyValue sim = new KeyValue("597714292");
        User admin = TestEndpointUtils.administratorUser;
        ranWithData(admin, sim, 16);
        File simdata = new File(SimulationDataStoreTest.class.getResource("/simdata").getPath());
        store.setStorageForTesting(new SimulationStorage(simdata, null, 500_000));

        ResolvedDataset d = store.resolve(admin, sim, 0);
        DatasetInfo info = store.datasetInfo(d);
        assertEquals("597714292", info.simulationId());
        assertEquals("597714292", info.dataSimulationId());
        assertEquals(0, info.jobIndex());
        assertEquals(ResultsFormat.FINITE_VOLUME, info.format());
        assertEquals(List.of(0.0, 0.5, 1.0, 1.5, 2.0), info.times());
        assertTrue(info.resultsFinal());
        assertTrue(info.resultsVersion().matches("[0-9a-f]{16}"));
        assertTrue(info.variables().stream().anyMatch(v -> v.function()), "stored functions are listed");
        assertEquals(info, store.datasetInfo(d), "the second read is the cached one");
    }

    /**
     * Field reads through the store (field-values design step 4): resolution, then the field reader on the store's
     * workers, its configured limits, the cache and the release of the reservation; and {@code 503} with
     * {@code Retry-After} when the memory budget is spent.
     */
    @Test
    public void readsAFieldOfTheFiniteVolumeFixtureWithinItsMemoryBudget() throws Exception {
        DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        TestEndpointUtils.insertAdminsSimulation(db, agroalConnectionFactory);
        KeyValue sim = new KeyValue("597714292");
        User admin = TestEndpointUtils.administratorUser;
        ranWithData(admin, sim, 16);
        File simdata = new File(SimulationDataStoreTest.class.getResource("/simdata").getPath());
        store.setStorageForTesting(new SimulationStorage(simdata, null, 500_000));
        ResolvedDataset d = store.resolve(admin, sim, 0);
        DatasetInfo info = store.datasetInfo(d);
        String variable = info.variables().stream()
                .filter(v -> !v.function() && v.kind() == org.vcell.api.dto.data.VariableKind.VOLUME)
                .findFirst().orElseThrow().name();
        org.vcell.restq.v2.arrow.BulkRepresentations.Form arrow = org.vcell.restq.v2.arrow.BulkRepresentations.Form.ARROW;
        try {
            String version = store.fieldValuesVersion(d, variable, 1, null, arrow);
            FieldRead first = store.fieldValues(d, variable, 1, null, arrow);
            assertEquals(225, first.size(), "15 x 15");
            assertEquals(version, first.valuesVersion());
            long oneField = first.reservedBytes();
            assertTrue(oneField > 8 * 225, "the array and the Arrow batch are reserved");
            first.toArrow().writeTo(new java.io.ByteArrayOutputStream());
            assertTrue(first.released(), "the stream released its reservation");
            try (FieldRead second = store.fieldValues(d, variable, 1, null, arrow)) {
                assertTrue(second.fromCache());
            }

            // a budget of one field: a second response while the first is held is 503 at once
            FieldReader tight = store.setFieldLimitsForTesting(oneField + 100, 64L << 20, 1L << 24, 1 << 20);
            try (FieldRead held = store.fieldValues(d, variable, 0, null, arrow)) {
                ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class,
                        () -> store.fieldValues(d, variable, 2, null, arrow));
                assertEquals(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, e.retryAfterSeconds());
            }
            assertEquals(0, tight.reservations().reservedBytes());
            store.fieldValues(d, variable, 2, null, arrow).close();   // free again
        } finally {
            store.setFieldLimitsForTesting(null, null, null, null);
        }
    }

    @Test
    public void theConfiguredFieldLimitsAreTheDesigns() {
        org.eclipse.microprofile.config.Config config = org.eclipse.microprofile.config.ConfigProvider.getConfig();
        assertEquals(16_777_216L, config.getValue("vcell.api.data.field-max-values", Long.class));
        assertEquals(268_435_456L, config.getValue("vcell.api.data.inflight-bytes", Long.class));
        assertEquals(67_108_864L, config.getValue("vcell.api.data.field-cache-bytes", Long.class));
        assertEquals(Duration.ofMinutes(5), config.getValue("vcell.api.data.write-timeout", Duration.class));
        assertEquals(Duration.ofSeconds(60), config.getValue("vcell.api.data.unwritten-timeout", Duration.class));
    }

    // ------------------------------------------------------------------ storage stand-ins

    /** Fails the test if touched: resolution must not read storage. */
    static final class UntouchableStorage implements DatasetStorage {
        @Override
        public boolean onPrimary(VCSimulationDataIdentifier id) {
            throw new AssertionError("storage touched: onPrimary of " + id);
        }

        @Override
        public String fingerprint(VCSimulationDataIdentifier id) {
            throw new AssertionError("storage touched: fingerprint of " + id);
        }

        @Override
        public StoredMetadata read(VCSimulationDataIdentifier id) {
            throw new AssertionError("storage touched: read of " + id);
        }
    }

    /** Answers a fixed fingerprint (null: no files) and counts its calls. */
    static class CountingStorage implements DatasetStorage {
        volatile String fingerprint;
        final AtomicInteger fingerprints = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();

        CountingStorage(String fingerprint) {
            this.fingerprint = fingerprint;
        }

        @Override
        public boolean onPrimary(VCSimulationDataIdentifier id) {
            return true;
        }

        @Override
        public String fingerprint(VCSimulationDataIdentifier id) {
            fingerprints.incrementAndGet();
            return fingerprint;
        }

        @Override
        public StoredMetadata read(VCSimulationDataIdentifier id) {
            reads.incrementAndGet();
            return new StoredMetadata(ResultsFormat.NONSPATIAL, new double[]{0, 1}, new DataIdentifier[0],
                    new AnnotatedFunction[0], false, false);
        }
    }

    /** Blocks until released, ignoring interrupts, as a call on a stalled hard NFS mount does. */
    static final class StalledStorage implements DatasetStorage {
        private final CountDownLatch storageAnswers;

        StalledStorage(CountDownLatch storageAnswers) {
            this.storageAnswers = storageAnswers;
        }

        @Override
        public boolean onPrimary(VCSimulationDataIdentifier id) {
            return true;
        }

        @Override
        public String fingerprint(VCSimulationDataIdentifier id) {
            while (true) {
                try {
                    storageAnswers.await();
                    return "late";
                } catch (InterruptedException ignored) {
                    // a hard mount cannot be interrupted
                }
            }
        }

        @Override
        public StoredMetadata read(VCSimulationDataIdentifier id) throws DataAccessException {
            throw new DataAccessException("not reached");
        }
    }
}
