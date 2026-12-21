package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.export.server.ExportServiceImpl;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.ExportJobDBTopLevel;
import cbit.vcell.modeldb.ExportJobRecord;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.xml.XmlHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.exports.CsvLayout;
import org.vcell.api.dto.exports.TableDataType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.activemq.ExportRequestPublisher;
import org.vcell.restq.activemq.ExportRequestV2Message;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.Exports.ExportJobRowUpdater;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;

/**
 * The export pod's v2 consumer (docs/api-v2-exports-postprocessing-design.md §4.3, build step 4): a request accepted by
 * X1 is run by {@link ExportV2Runner} from its {@code vc_exportjob} row, its file written to the v2 directory, the row
 * moved by the events, and the file downloaded through X3. The results are the {@code fv3d_1003} fixture, installed
 * under the test simulation's key so the export pod's own {@code DataServerImpl} reads them.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class ExportV2RunnerTest {

    static final User BOB = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";

    private static final Path FV3D = Paths.get("../vcell-core/src/test/resources/cbit/vcell/simdata/fields/fv3d_1003");

    @org.eclipse.microprofile.config.inject.ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    @Inject
    SimulationDataStore store;

    @Inject
    ExportJobsService service;

    @Inject
    ExportV2Runner runner;

    @Inject
    ExportV2RetentionSweeper sweeper;

    @Inject
    org.vcell.restq.activemq.ExportRequestListenerMQ listener;

    @Inject
    ExportJobRowUpdater rowUpdater;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    org.vcell.restq.services.Exports.ServerExportEventController exportEvents;

    @Inject
    org.vcell.access.AccessPolicy accessPolicy;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private Path root;
    private Path primary;
    private Path exportDir;
    private static String previousServerID;
    private static boolean previousMongoEnabled;
    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private ExportsResourceTest.RecordingPublisher publisher;
    private int documents;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, SITE);
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
        // the export pod's listener reads these when it is created (the first message): unset, it never consumes
        String tmp = System.getProperty("java.io.tmpdir");
        TestEndpointUtils.setSystemProperties(tmp, tmp);
    }

    @AfterAll
    public static void restoreConfig() {
        if (previousServerID != null) PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
        VCMongoMessage.enabled = previousMongoEnabled;
        TestEndpointUtils.restoreSystemProperties();
    }

    @BeforeEach
    public void setup(TestInfo info) throws Exception {
        root = Files.createTempDirectory("exports-runner-test");
        exportDir = Files.createDirectories(root.resolve("export-v2"));
        primary = Files.createDirectories(root.resolve("primary"));
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        previousStorage = store.setStorageForTesting(new SimulationStorage(primary.toFile(), null, 50_000_000L));
        runner.setDataServerForTesting(new DataServerImpl(new DataSetControllerImpl(
                new Cachetable(20 * Cachetable.minute, 50_000_000L), primary.toFile(), primary.toFile()), new ExportServiceImpl()));
        runner.setV2DirForTesting(exportDir);
        runner.setTimeoutForTesting(Duration.ofHours(4));
        service.setV2DirForTesting(exportDir);
        sweeper.setV2DirForTesting(exportDir);
        sweeper.setForTesting(null, null);
        publisher = new ExportsResourceTest.RecordingPublisher();
        if (!info.getTestMethod().map(m -> m.getName().equals("aCsvExportRunsToCompletionThroughTheBroker")).orElse(false)) {
            QuarkusMock.installMockForType(publisher, ExportRequestPublisher.class);
        }
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.clearCachesForTesting();
        runner.setDataServerForTesting(null);
        runner.setV2DirForTesting(null);
        runner.setTimeoutForTesting(Duration.ofHours(4));
        service.setV2DirForTesting(null);
        sweeper.setV2DirForTesting(null);
        sweeper.setForTesting(null, null);
        java.util.logging.Logger.getLogger("").removeHandler(capture);
        String tmp = System.getProperty("java.io.tmpdir");
        TestEndpointUtils.setSystemProperties(tmp, tmp);
        cleanupData();
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    private void cleanupData() throws Exception {
        try (var con = agroalConnectionFactory.getConnection(new Object());
             var ps = con.prepareStatement("DELETE FROM vc_exportjob")) {
            ps.executeUpdate();
            con.commit();
        }
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ fixtures

    private RequestSpecification bob() throws Exception {
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient,
                testPort, TestOIDCUsers.bob));
        return given().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
    }

    private record Doc(KeyValue docKey, KeyValue simKey, User owner) {
    }

    /** A saved BioModel of {@code owner}, its first simulation with a completed job 0 and the fixture's results. */
    private Doc simulation(User owner) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("ExportsRunnerModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue sim = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList()[0];
        rows.insert(owner, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        install(owner, sim);
        return new Doc(saved.getVersion().getVersionKey(), sim, owner);
    }

    /**
     * The fixture's files renamed to {@code sim}'s key in its owner's directory; the log's zip column too (its
     * {@code .sim} entry names are the names inside the zip, and stay).
     */
    private void install(User owner, KeyValue sim) throws Exception {
        Path user = Files.createDirectories(primary.resolve(owner.getName()));
        String from = "SimID_1003_";
        String to = "SimID_" + sim + "_";
        try (Stream<Path> files = Files.list(FV3D)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                String name = p.getFileName().toString();
                if (!Files.isRegularFile(p) || !name.startsWith(from)) {
                    continue;
                }
                Path target = user.resolve(to + name.substring(from.length()));
                if (name.endsWith(".log")) {
                    String log = Files.readString(p, StandardCharsets.UTF_8);
                    Files.writeString(target, log.replace(from + "0_00.zip", to + "0_00.zip"), StandardCharsets.UTF_8);
                } else {
                    Files.copy(p, target);
                }
            }
        }
    }

    private String variable(KeyValue sim) throws Exception {
        Response info = bob().get("/api/v2/data/simulations/" + sim + "/jobs/0/info");
        assertEquals(200, info.statusCode(), info.asString());
        List<java.util.Map<String, Object>> vars = info.jsonPath().getList("variables");
        return vars.stream().filter(v -> !Boolean.TRUE.equals(v.get("function"))).findFirst().orElseThrow().get("name").toString();
    }

    private Object csv(KeyValue sim) throws Exception {
        return ExportsResourceTest.table(List.of(ExportsResourceTest.tsim(sim, 0)), variable(sim), TableDataType.VARIABLES,
                ExportsResourceTest.SELECTIONS, CsvLayout.VAR_TIME_VAL);
    }

    /** X1 as bob; the id of the accepted job. */
    private long accepted(String path, Object body) throws Exception {
        Response r = bob().contentType("application/json").body(objectMapper.writeValueAsString(body))
                .post("/api/v2/data/exports/" + path);
        assertEquals(202, r.statusCode(), r.asString());
        return Long.parseLong(r.jsonPath().getString("exportJobId"));
    }

    private ExportJobDBTopLevel db() {
        return new ExportJobDBTopLevel(agroalConnectionFactory);
    }

    private ExportJobRecord row(long id) throws Exception {
        return db().get(id, SITE);
    }

    private ExportJobRecord awaitFinal(long id, Duration within) throws Exception {
        long until = System.currentTimeMillis() + within.toMillis();
        ExportJobRecord r = row(id);
        while (!r.state().isFinal() && System.currentTimeMillis() < until) {
            Thread.sleep(100);
            r = row(id);
        }
        return r;
    }

    private void runAndWait(long id) throws Exception {
        CompletableFuture<Void> work = runner.run(ExportRequestV2Message.of(id, SITE, row(id).format()));
        assertNotNull(work);
        work.get(120, TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------------ the whole path

    /**
     * X1 → the test broker → the export pod's consumer → ExportServiceImpl → the v2 directory → the row (moved by the
     * events, on the writer thread) → X2 → X3. Without the consumer registering the job's owner, the first event
     * would throw "Did not find entry" and the row would never complete.
     */
    @Test
    public void aCsvExportRunsToCompletionThroughTheBroker() throws Exception {
        Doc doc = simulation(BOB);
        long id = accepted("csv", csv(doc.simKey()));
        ExportJobRecord done = awaitFinal(id, Duration.ofSeconds(120));
        assertEquals(ExportJobRecord.State.COMPLETED, done.state(), "problem: " + done.problem());
        assertEquals(id + ".zip", done.fileName());
        Path file = exportDir.resolve(Long.toString(id)).resolve(done.fileName());
        assertTrue(Files.isRegularFile(file));
        assertEquals(Files.size(file), done.fileBytes());
        assertNotNull(done.expireDate());
        long days = Duration.between(done.updateDate(), done.expireDate()).toDays();
        assertTrue(days >= 29 && days <= 30, "expires 30 days after completion: " + days);

        Response status = bob().get("/api/v2/data/exports/" + id);
        assertEquals(200, status.statusCode(), status.asString());
        assertEquals("completed", status.jsonPath().getString("state"));
        String location = status.jsonPath().getString("file.location");
        assertTrue(location.endsWith("/api/v2/data/exports/" + id + "/file/" + id + ".zip"), location);

        Response download = bob().get("/api/v2/data/exports/" + id + "/file/" + id + ".zip");
        assertEquals(200, download.statusCode());
        byte[] zip = download.asByteArray();
        assertEquals(done.fileBytes(), zip.length);
        boolean csvFound = false;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                if (e.getName().endsWith(".csv")) {
                    String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    csvFound = text.contains(variable(doc.simKey()));
                }
            }
        }
        assertTrue(csvFound, "the zip holds the variable's CSV");
    }

    /** Another format, another file name: {@code <id>.hdf5}, which X3 serves by that name. */
    @Test
    public void anHdf5ExportIsServedByItsName() throws Exception {
        Doc doc = simulation(BOB);
        Object body = ExportsResourceTest.table(List.of(ExportsResourceTest.tsim(doc.simKey(), 0)), variable(doc.simKey()),
                TableDataType.VARIABLES, ExportsResourceTest.SELECTIONS, null);
        long id = accepted("hdf5", body);
        runAndWait(id);
        ExportJobRecord done = awaitFinal(id, Duration.ofSeconds(60));
        assertEquals(ExportJobRecord.State.COMPLETED, done.state(), "problem: " + done.problem());
        assertEquals(id + ".hdf5", done.fileName());
        Response download = bob().get("/api/v2/data/exports/" + id + "/file/" + id + ".hdf5");
        assertEquals(200, download.statusCode());
        assertEquals(done.fileBytes(), download.asByteArray().length);
        assertTrue(done.fileBytes() > 0);
    }

    /**
     * A job whose row stopped changing (its pod restarted mid-export, its message was lost, a final update was lost)
     * is failed by the sweep, so X2 reports it final; a recent one, and another site's, are left alone.
     */
    @Test
    public void theStaleJobSweepFailsStuckJobs() throws Exception {
        Doc doc = simulation(BOB);
        long stuck = accepted("csv", csv(doc.simKey()));
        long recent = accepted("csv", csv(doc.simKey()));
        assertTrue(db().claim(stuck));
        try (var con = agroalConnectionFactory.getConnection(new Object());
             var ps = con.prepareStatement("UPDATE vc_exportjob SET updateDate = updateDate - INTERVAL '6 hours' WHERE id = ?")) {
            ps.setLong(1, stuck);
            ps.executeUpdate();
            con.commit();
        }
        runner.failStaleJobs();
        assertEquals(ExportJobRecord.State.FAILED, row(stuck).state());
        assertEquals(ExportV2Runner.STALE_PROBLEM, row(stuck).problem());
        assertEquals(ExportJobRecord.State.ASSEMBLING, row(recent).state());
        Response status = bob().get("/api/v2/data/exports/" + stuck);
        assertEquals("failed", status.jsonPath().getString("state"));
    }

    // ------------------------------------------------------------------ what is not run

    /** A publish that timed out failed the row, and the broker delivered the message later: never run. */
    @Test
    public void aJobFailedBeforeDeliveryIsNotRun() throws Exception {
        Doc doc = simulation(BOB);
        long id = accepted("csv", csv(doc.simKey()));
        assertTrue(db().fail(id, ExportJobsService.NOT_QUEUED));
        runAndWait(id);
        assertEquals(ExportJobRecord.State.FAILED, row(id).state());
        assertEquals(ExportJobsService.NOT_QUEUED, row(id).problem());
        assertFalse(Files.exists(exportDir.resolve(Long.toString(id))), "not run");
    }

    /** Two deliveries of one request: the claim lets one run; here another pod has it already. */
    @Test
    public void aClaimedJobIsNotRunAgain() throws Exception {
        Doc doc = simulation(BOB);
        long id = accepted("csv", csv(doc.simKey()));
        assertTrue(db().claim(id));
        runAndWait(id);
        assertEquals(ExportJobRecord.State.STARTED, row(id).state());
        assertFalse(Files.exists(exportDir.resolve(Long.toString(id))), "not run");
        // the negative control: an assembling job is run
        long other = accepted("csv", csv(doc.simKey()));
        runAndWait(other);
        assertEquals(ExportJobRecord.State.COMPLETED, awaitFinal(other, Duration.ofSeconds(30)).state());
    }

    @Test
    public void anotherSitesMessageIsDropped() throws Exception {
        Doc doc = simulation(BOB);
        long id = accepted("csv", csv(doc.simKey()));
        assertNull(runner.run(ExportRequestV2Message.of(id, "OTHER", "csv")));
        assertNull(runner.run(new ExportRequestV2Message(2, "x", SITE, "csv")));
        assertEquals(ExportJobRecord.State.ASSEMBLING, row(id).state());
    }

    /** The v2 address takes v2 requests only: anything else is refused (nacked: rejected, and with no dead-letter address the broker drops it). */
    @Test
    public void theV2AddressRefusesAnythingElse() throws Exception {
        java.util.concurrent.atomic.AtomicInteger acks = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger nacks = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Function<String, org.eclipse.microprofile.reactive.messaging.Message<String>> message =
                payload -> org.eclipse.microprofile.reactive.messaging.Message.of(payload,
                        () -> { acks.incrementAndGet(); return java.util.concurrent.CompletableFuture.completedFuture(null); },
                        e -> { nacks.incrementAndGet(); return java.util.concurrent.CompletableFuture.completedFuture(null); });
        listener.consumeExportRequestV2(message.apply("{\"id\":7,\"format\":\"N5\"}")).await().indefinitely();
        listener.consumeExportRequestV2(message.apply("not json")).await().indefinitely();
        assertEquals(0, acks.get());
        assertEquals(2, nacks.get());
        // the negative control: a v2 request (for another site, so nothing runs) is taken
        listener.consumeExportRequestV2(message.apply(objectMapper.writeValueAsString(
                ExportRequestV2Message.of(1, "OTHER", "csv")))).await().indefinitely();
        assertEquals(1, acks.get());
        assertEquals(2, nacks.get());
    }

    /** Access is checked again when the job runs, as its creator: lost since X1 accepted it, the job fails. */
    @Test
    public void accessLostBeforeTheRunFailsTheJob() throws Exception {
        Doc doc = simulation(OTHER_OWNER);
        DatabaseServerImpl databases = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        databases.groupSetPublic(OTHER_OWNER, VersionableType.BioModelMetaData, doc.docKey());
        long id = accepted("csv", csv(doc.simKey()));
        databases.groupSetPrivate(OTHER_OWNER, VersionableType.BioModelMetaData, doc.docKey());
        accessPolicy.accessChanged(doc.docKey());
        accessPolicy.accessChanged(doc.simKey());
        runAndWait(id);
        ExportJobRecord r = row(id);
        assertEquals(ExportJobRecord.State.FAILED, r.state());
        assertEquals("No such simulation, or not one you can read.", r.problem());
        assertFalse(Files.exists(exportDir.resolve(Long.toString(id)).resolve(id + ".zip")), "nothing exported");
    }

    /** {@value ExportV2Runner#TIMEOUT_SETTING}: past it the job fails with a problem saying so, and stays failed. */
    @Test
    public void aJobPastItsTimeoutFails() throws Exception {
        Doc doc = simulation(BOB);
        long id = accepted("csv", csv(doc.simKey()));
        runner.setTimeoutForTesting(Duration.ofMillis(1));
        runAndWait(id);
        ExportJobRecord r = awaitFinal(id, Duration.ofSeconds(10));
        assertEquals(ExportJobRecord.State.FAILED, r.state());
        assertEquals("The export did not finish within 1 ms.", r.problem());
        // the export thread was interrupted; whether it stops or finishes, its end must not move the row
        long until = System.currentTimeMillis() + 60_000;
        while (runner.runningForTesting() > 0 && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }
        assertEquals(0, runner.runningForTesting(), "the export ended");
        Thread.sleep(500);   // the writer thread has had the export's last event
        assertEquals(ExportJobRecord.State.FAILED, row(id).state());
        assertEquals("The export did not finish within 1 ms.", row(id).problem());
    }

    /**
     * A job claimed, then queued behind busy export slots, can be failed by the stale sweep while it waits: it must not
     * run then (its file would be orphaned under a failed row).
     */
    @Test
    public void aJobFailedWhileQueuedIsNotRun() throws Exception {
        Doc doc = simulation(BOB);
        long queued = accepted("csv", csv(doc.simKey()));
        java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        runner.setStartHooksForTesting(jobId -> {
            if (jobId == queued) {
                reached.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }, null);
        try {
            CompletableFuture<Void> work = runner.run(ExportRequestV2Message.of(queued, SITE, "csv"));
            assertNotNull(work);
            assertTrue(reached.await(60, TimeUnit.SECONDS), "the job reached its pool slot");
            assertTrue(db().fail(queued, ExportV2Runner.STALE_PROBLEM), "the sweep fails it while it waits");
            release.countDown();
            work.get(60, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            runner.setStartHooksForTesting(null, null);
        }
        Thread.sleep(500);   // the writer thread has had any event
        assertEquals(ExportJobRecord.State.FAILED, row(queued).state());
        assertEquals(ExportV2Runner.STALE_PROBLEM, row(queued).problem());
        assertFalse(Files.exists(exportDir.resolve(Long.toString(queued)).resolve(queued + ".zip")), "not run");
    }

    /**
     * The stale sweep counts from the export's start, not its claim: a job claimed 6 h ago (it waited in the queue)
     * that has just started is not failed by a sweep run then, and completes.
     */
    @Test
    public void theSweepCountsFromTheStartNotTheClaim() throws Exception {
        Doc doc = simulation(BOB);
        long id = accepted("csv", csv(doc.simKey()));
        java.util.concurrent.atomic.AtomicBoolean swept = new java.util.concurrent.atomic.AtomicBoolean();
        runner.setStartHooksForTesting(jobId -> {
            try (var con = agroalConnectionFactory.getConnection(new Object());
                 var ps = con.prepareStatement("UPDATE vc_exportjob SET updateDate = updateDate - INTERVAL '6 hours' WHERE id = ?")) {
                ps.setLong(1, jobId);
                ps.executeUpdate();
                con.commit();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, jobId -> {
            runner.failStaleJobs();
            swept.set(true);
        });
        try {
            runAndWait(id);
        } finally {
            runner.setStartHooksForTesting(null, null);
        }
        assertTrue(swept.get(), "the sweep ran once the job had started");
        ExportJobRecord done = awaitFinal(id, Duration.ofSeconds(60));
        assertEquals(ExportJobRecord.State.COMPLETED, done.state(), "problem: " + done.problem());
    }

    /**
     * A healthy pod with both slots busy keeps its queued jobs: the sweep re-stamps a job waiting in this pod's queue,
     * however old its claim, and it runs once a slot frees.
     */
    @Test
    public void aJobWaitingForASlotIsNotStale() throws Exception {
        Doc doc = simulation(BOB);
        long a = accepted("csv", csv(doc.simKey()));
        long b = accepted("csv", csv(doc.simKey()));
        long waiting = accepted("csv", csv(doc.simKey()));
        java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        runner.setStartHooksForTesting(jobId -> {
            if (jobId == a || jobId == b) {
                busy.countDown();
                try {
                    release.await(60, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }, null);
        CompletableFuture<Void> third;
        try {
            CompletableFuture<Void> first = runner.run(ExportRequestV2Message.of(a, SITE, "csv"));
            CompletableFuture<Void> second = runner.run(ExportRequestV2Message.of(b, SITE, "csv"));
            assertTrue(busy.await(60, TimeUnit.SECONDS), "both slots busy");
            third = runner.run(ExportRequestV2Message.of(waiting, SITE, "csv"));
            // in the pool's queue, not only claimed: the claim marks the row started before the job is prepared and
            // queued, and a sweep between the two failed it (CI, Dec 18)
            long until = System.currentTimeMillis() + 30_000;
            while (!runner.isQueuedForTesting(waiting) && System.currentTimeMillis() < until) {
                Thread.sleep(50);
            }
            assertTrue(runner.isQueuedForTesting(waiting), "the third job waits in the pool's queue");
            assertEquals(ExportJobRecord.State.STARTED, row(waiting).state(), "claimed");
            try (var con = agroalConnectionFactory.getConnection(new Object());
                 var ps = con.prepareStatement("UPDATE vc_exportjob SET updateDate = updateDate - INTERVAL '6 hours' WHERE id = ?")) {
                ps.setLong(1, waiting);
                ps.executeUpdate();
                con.commit();
            }
            runner.failStaleJobs();
            assertEquals(ExportJobRecord.State.STARTED, row(waiting).state(), "waiting for a slot is not stale");
            release.countDown();
            first.get(60, TimeUnit.SECONDS);
            second.get(60, TimeUnit.SECONDS);
            third.get(60, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            runner.setStartHooksForTesting(null, null);
        }
        assertEquals(ExportJobRecord.State.COMPLETED, awaitFinal(waiting, Duration.ofSeconds(60)).state());
    }

    /**
     * A completion that arrives after its job ended (a timeout) is dropped: no size held for it in the row updater, no
     * exception from the event controller (it has no owner for the job any more).
     */
    @Test
    public void aLateCompletionIsQuietAndHoldsNothing() throws Exception {
        long jobId = 987_654_321L;
        Path dir = Files.createTempDirectory("late-completion");
        Files.writeString(dir.resolve("f.zip"), "x");
        cbit.vcell.solver.VCSimulationDataIdentifier dataId = new cbit.vcell.solver.VCSimulationDataIdentifier(
                new cbit.vcell.solver.VCSimulationIdentifier(new KeyValue("1"), BOB), 0);
        // the job ended: the completion is dropped before it is measured
        ExportV2Runner.Measuring ended = new ExportV2Runner.Measuring(exportEvents, dir, rowUpdater, () -> false);
        assertNull(ended.fireExportCompleted(jobId, dataId, "CSV", "https://h/f.zip", null));
        assertFalse(rowUpdater.holdsSizeForTesting(jobId));
        // the job ended between the check and the event (its owner is gone): measured, then forgotten; no exception
        ExportV2Runner.Measuring racing = new ExportV2Runner.Measuring(exportEvents, dir, rowUpdater, () -> true);
        assertNull(racing.fireExportCompleted(jobId, dataId, "CSV", "https://h/f.zip", null));
        assertFalse(rowUpdater.holdsSizeForTesting(jobId), "no size left behind");
    }

    /** rest-data's active-job limit stops counting a job after the export pod's timeout plus an hour, as its sweep does. */
    @Test
    public void theActiveLimitFollowsTheExportTimeout() {
        ExportJobsService configured = new ExportJobsService();   // not the CDI proxy: its field is the one read
        configured.exportTimeout = Duration.ofHours(2);
        assertEquals(Duration.ofHours(3), configured.activeStaleAfter());
    }

    /** N5 under random keys is a later step: a v2 N5 job fails rather than writing where X3 cannot serve it. */
    @Test
    public void n5IsNotRunYet() throws Exception {
        Doc doc = simulation(BOB);
        long id = accepted("n5", ExportsResourceTest.n5(doc.simKey(), variable(doc.simKey())));
        runAndWait(id);
        ExportJobRecord r = row(id);
        assertEquals(ExportJobRecord.State.FAILED, r.state());
        assertTrue(r.problem().contains("N5"), r.problem());
    }

    // ------------------------------------------------------------------ retention (design §4.5, EX-9)

    private static final String OTHER_SITE = "OTHERSITE";

    /** A row created directly (no X1): site, completed with {@code retention} (negative: expired) or failed. */
    private long job(String site, KeyValue sim, Duration retention) throws Exception {
        return job(site, sim, "csv", retention);
    }

    private long job(String site, KeyValue sim, String format, Duration retention) throws Exception {
        ExportJobDBTopLevel.CreateResult r = db().create(new ExportJobDBTopLevel.NewJob(site, Long.parseLong(BOB.getID().toString()),
                        Long.parseLong(sim.toString()), Long.parseLong(sim.toString()), 0, format, "{}", null),
                1000, Duration.ofHours(5), Duration.ofDays(1),
                () -> java.util.concurrent.ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
        long id = ((ExportJobDBTopLevel.CreateResult.Created) r).job().id();
        if (retention != null) {
            assertTrue(db().complete(id, id + ".csv", 3, retention));
        }
        return id;
    }

    /** {@code <v2-dir>/<id>/<id>.csv}, 3 bytes, and a nested file of 2 (the export never nests; the sweep still copes). */
    private Path files(long id) throws Exception {
        Path dir = Files.createDirectories(exportDir.resolve(Long.toString(id)));
        Files.write(dir.resolve(id + ".csv"), new byte[]{1, 2, 3});
        Files.write(Files.createDirectories(dir.resolve("sub")).resolve("x"), new byte[]{4, 5});
        return dir;
    }

    /** The legacy export directory and the N5 directory: siblings of the v2 directory, as on the deployed sites. */
    private Path legacyDirs() throws Exception {
        Path legacy = Files.createDirectories(root.resolve("export"));
        PropertyLoader.setProperty(PropertyLoader.exportBaseDirInternalProperty, legacy.toString());
        PropertyLoader.setProperty(PropertyLoader.n5DataDir, Files.createDirectories(root.resolve("n5")).toString());
        return legacy;
    }

    private final List<String> logged = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private final java.util.logging.Handler capture = new java.util.logging.Handler() {
        @Override
        public void publish(java.util.logging.LogRecord r) {
            if (ExportV2RetentionSweeper.class.getName().equals(r.getLoggerName())
                    && r.getLevel().intValue() >= java.util.logging.Level.INFO.intValue()) {
                logged.add(r instanceof org.jboss.logmanager.ExtLogRecord e ? e.getFormattedMessage() : r.getMessage());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    private void captureLog() {
        logged.clear();
        java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
        root.removeHandler(capture);
        root.addHandler(capture);
    }

    /**
     * On: a sweep removes the directories of this site's completed, expired rows (and records each, so X2 shows no file
     * and X3 answers 410), and handles a row whose directory is already gone. It leaves another site's expired row, an
     * unexpired row, a failed row with a late file, a directory with no row, the legacy directory (a file and a
     * directory named by an expired job's id) and a file beside the v2 directory. Negative controls: without the
     * sweep the expired directories stay; without the site filter another site's directory goes.
     */
    @Test
    public void theRetentionSweepRemovesOnlyThisSitesExpiredFiles() throws Exception {
        Path legacy = legacyDirs();
        Doc doc = simulation(BOB);
        long expired = accepted("csv", csv(doc.simKey()));
        Path expiredDir = Files.createDirectories(exportDir.resolve(Long.toString(expired)));
        Files.write(expiredDir.resolve(expired + ".csv"), new byte[]{1, 2, 3});
        assertTrue(db().complete(expired, expired + ".csv", 3, Duration.ofDays(-1)));
        long expired2 = job(SITE, doc.simKey(), Duration.ofDays(-2));
        Path expired2Dir = files(expired2);
        long gone = job(SITE, doc.simKey(), Duration.ofDays(-3));                // no directory
        long otherSite = job(OTHER_SITE, doc.simKey(), Duration.ofDays(-1));
        Path otherSiteDir = files(otherSite);
        long unexpired = job(SITE, doc.simKey(), Duration.ofDays(30));
        Path unexpiredDir = files(unexpired);
        long failed = job(SITE, doc.simKey(), null);
        assertTrue(db().fail(failed, "timed out"));
        Path failedDir = files(failed);                                            // a timed-out export's late file
        Path noRowDir = files(4_242_424_242L);
        Path legacyFile = Files.write(legacy.resolve(expired + ".csv"), new byte[]{9});
        Path legacyDir = Files.createDirectories(legacy.resolve(Long.toString(expired2)));
        Files.write(legacyDir.resolve("y"), new byte[]{9});
        Path beside = Files.write(root.resolve("beside.txt"), new byte[]{9});

        sweeper.setForTesting(true, null);
        captureLog();
        ExportV2RetentionSweeper.Result result = sweeper.sweep();

        assertNotNull(result);
        assertTrue(result.removing());
        assertEquals(List.of(gone, expired2, expired), result.ids(), "oldest expiry first, this site's only");
        assertEquals(2, result.removed());
        assertEquals(1, result.alreadyGone());
        assertEquals(0, result.refused());
        assertEquals(3 + 5, result.bytes());
        assertFalse(Files.exists(expiredDir), "removed");
        assertFalse(Files.exists(expired2Dir), "removed, with what is in it");
        for (Path left : List.of(otherSiteDir, unexpiredDir, failedDir, noRowDir, legacyFile, legacyDir.resolve("y"), beside,
                exportDir)) {
            assertTrue(Files.exists(left), "left: " + left);
        }
        assertTrue(Files.exists(otherSiteDir.resolve(otherSite + ".csv")));
        for (long id : List.of(expired, expired2, gone)) {
            assertNull(row(id).fileName(), "recorded: " + id);
            assertNotNull(row(id).expireDate(), "the expiry is kept: " + id);
            assertEquals(ExportJobRecord.State.COMPLETED, row(id).state());
        }
        assertEquals(otherSite + ".csv", db().get(otherSite, OTHER_SITE).fileName(), "another site's row untouched");
        assertEquals(unexpired + ".csv", row(unexpired).fileName());

        // what X3 expects of a removed file: 410 export-expired; X2 shows no file
        DatasetInfoResourceTest.assertProblem(bob().get("/api/v2/data/exports/" + expired + "/file/" + expired + ".csv"),
                410, org.vcell.api.dto.problem.ProblemType.EXPORT_EXPIRED);
        Response status = bob().get("/api/v2/data/exports/" + expired);
        assertEquals("completed", status.jsonPath().getString("state"));
        assertNull(status.jsonPath().get("file"));

        assertTrue(logged.stream().anyMatch(l -> l.contains("(removing)") && l.contains(String.valueOf(expired))
                && l.contains("8 bytes")), String.valueOf(logged));

        // the next run finds nothing more
        assertEquals(List.of(), sweeper.sweep().ids());
        assertTrue(Files.exists(otherSiteDir) && Files.exists(unexpiredDir) && Files.exists(failedDir) && Files.exists(noRowDir));
    }

    /** Off (the default): nothing is removed and no row changes; the report (count, ids, bytes) is logged at INFO. */
    @Test
    public void theRetentionSweepOnlyReportsWhenOff() throws Exception {
        legacyDirs();
        Doc doc = simulation(BOB);
        long expired = job(SITE, doc.simKey(), Duration.ofDays(-1));
        Path dir = files(expired);
        long gone = job(SITE, doc.simKey(), Duration.ofDays(-2));
        Path otherSiteDir = files(job(OTHER_SITE, doc.simKey(), Duration.ofDays(-3)));

        captureLog();
        ExportV2RetentionSweeper.Result result = sweeper.sweep();   // the configured default

        assertFalse(result.removing());
        assertEquals(List.of(gone, expired), result.ids());
        assertEquals(1, result.removed(), "would remove");
        assertEquals(1, result.alreadyGone());
        assertEquals(5, result.bytes());
        assertTrue(Files.exists(dir.resolve(expired + ".csv")) && Files.exists(dir.resolve("sub").resolve("x")), "nothing removed");
        assertEquals(expired + ".csv", row(expired).fileName(), "no row changed");
        assertEquals(gone + ".csv", row(gone).fileName(), "no row changed, even with its directory gone");
        String report = logged.stream().filter(l -> l.contains("report only")).findFirst()
                .orElseThrow(() -> new AssertionError("no report logged: " + logged));
        assertTrue(report.contains("would remove 1 ") && report.contains(String.valueOf(expired)) && report.contains(String.valueOf(gone))
                && report.contains("5 bytes"), report);
        // and again: the same report, still nothing removed
        assertEquals(List.of(gone, expired), sweeper.sweep().ids());
        assertTrue(Files.exists(dir) && Files.exists(otherSiteDir));
    }

    /** At most the cap a run, oldest expiry first; the next run takes the rest. */
    @Test
    public void theRetentionSweepRespectsItsCap() throws Exception {
        legacyDirs();
        Doc doc = simulation(BOB);
        List<Long> ids = new java.util.ArrayList<>();
        for (int i = 5; i >= 1; i--) {
            long id = job(SITE, doc.simKey(), Duration.ofDays(-i));
            files(id);
            ids.add(id);
        }
        Path otherSiteDir = files(job(OTHER_SITE, doc.simKey(), Duration.ofDays(-10)));   // the oldest, not this site's
        sweeper.setForTesting(true, 2);
        assertEquals(ids.subList(0, 2), sweeper.sweep().ids());
        assertFalse(Files.exists(exportDir.resolve(Long.toString(ids.get(0)))));
        assertFalse(Files.exists(exportDir.resolve(Long.toString(ids.get(1)))));
        for (long id : ids.subList(2, 5)) {
            assertTrue(Files.exists(exportDir.resolve(Long.toString(id))), "over the cap: " + id);
        }
        assertEquals(ids.subList(2, 4), sweeper.sweep().ids());
        assertEquals(ids.subList(4, 5), sweeper.sweep().ids());
        assertEquals(List.of(), sweeper.sweep().ids());
        assertTrue(Files.exists(otherSiteDir));
    }

    /**
     * What the sweep refuses: a v2 directory that is, or is inside, the legacy export directory (it does not run); an
     * expired job's path that is a link (left, and so is what it points to); an N5 job (its container is elsewhere).
     */
    @Test
    public void theRetentionSweepRefusesLinksAndOverlaps() throws Exception {
        Path legacy = legacyDirs();
        Doc doc = simulation(BOB);
        long linked = job(SITE, doc.simKey(), Duration.ofDays(-1));
        Path target = Files.createDirectories(legacy.resolve("target"));
        Files.write(target.resolve("keep"), new byte[]{1});
        Files.createSymbolicLink(exportDir.resolve(Long.toString(linked)), target);
        Path otherSiteDir = files(job(OTHER_SITE, doc.simKey(), Duration.ofDays(-2)));
        long n5 = job(SITE, doc.simKey(), "n5", null);
        assertTrue(db().complete(n5, "0123456789abcdef0123456789abcdef.n5", 0, Duration.ofDays(-3)));
        sweeper.setForTesting(true, null);

        ExportV2RetentionSweeper.Result result = sweeper.sweep();
        assertEquals(List.of(linked), result.ids());
        assertEquals(1, result.refused());
        assertTrue(Files.exists(target.resolve("keep")));
        assertTrue(Files.isSymbolicLink(exportDir.resolve(Long.toString(linked))));
        assertEquals(linked + ".csv", row(linked).fileName(), "not recorded: the next run sees it again");
        assertTrue(Files.exists(otherSiteDir));
        assertEquals("0123456789abcdef0123456789abcdef.n5", row(n5).fileName(), "N5 is not swept: X2 keeps its location");

        // a v2 directory inside the legacy one: not run at all
        PropertyLoader.setProperty(PropertyLoader.exportBaseDirInternalProperty, root.toString());
        assertNull(sweeper.sweep());
        PropertyLoader.setProperty(PropertyLoader.exportBaseDirInternalProperty, exportDir.toString());
        assertNull(sweeper.sweep());
        assertTrue(Files.exists(target.resolve("keep")));

        // an empty v2 directory (an unmounted volume): not run, so an expired row is not recorded as "already gone"
        PropertyLoader.setProperty(PropertyLoader.exportBaseDirInternalProperty, legacy.toString());
        Path empty = Files.createDirectories(root.resolve("empty-v2"));
        sweeper.setV2DirForTesting(empty);
        assertNull(sweeper.sweep());
        assertEquals(linked + ".csv", row(linked).fileName());
        sweeper.setV2DirForTesting(exportDir);

        // presence: gone only when storage says so
        assertEquals(Boolean.FALSE, ExportV2RetentionSweeper.present(exportDir.resolve("404")));
        assertEquals(Boolean.TRUE, ExportV2RetentionSweeper.present(exportDir.resolve(Long.toString(linked))));

        // a path that is not a direct child named by a positive id
        assertNull(ExportV2RetentionSweeper.jobDir(exportDir, 0));
        assertNull(ExportV2RetentionSweeper.jobDir(exportDir, -5));
        assertEquals(exportDir.resolve("12"), ExportV2RetentionSweeper.jobDir(exportDir, 12));
    }
}
