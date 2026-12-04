package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import org.vcell.util.document.SimResampleInfoProvider;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.math.VariableType;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.xml.XmlHelper;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info}
 * (docs/api-v2-dataset-metadata-design.md §2.1 #1, §6.1; style §3.1): the access matrix of §2.5, the error cases with
 * their problem types, and {@code ETag} revalidation (§4.2). Every response is validated against the committed spec,
 * tools/openapi.yaml. Storage is a stand-in through the store's test seams (the real reads are
 * {@code DatasetInfoEquivalenceTest}'s).
 *
 * <p>Users: bob's login is linked to {@code vcellNagios} (not an admin), alice's to {@code Administrator} (in the
 * database's {@code admins}). The other owner, {@code randomUser}, has no login.
 */
@QuarkusTest
public class DatasetInfoResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    @Inject
    SimulationDataStore store;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private SimulationJobRows rows;
    private FixedStorage storage;
    private DatasetStorage previousStorage;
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

    /** Also before: a mapping or model left by another test class would change what these see. */
    @BeforeEach
    public void setup() throws Exception {
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        storage = new FixedStorage();
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.clearCachesForTesting();
        cleanupData();
    }

    private void cleanupData() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ callers and fixtures

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    private RequestSpecification as(Caller caller) throws Exception {
        return switch (caller) {
            case ANONYMOUS -> given().filter(RESPONSES_MATCH_THE_SPEC);
            case UNLINKED_LOGIN -> given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case BOB -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
            case ALICE -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    /** A saved BioModel version of {@code owner} with one simulation. */
    record Doc(KeyValue docKey, KeyValue simKey, User owner) {
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private Doc bioModel(User owner) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DatasetInfoModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        assertEquals(1, sims.length, "fixture: one simulation");
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
    }

    private void makePublic(Doc doc) throws Exception {
        databaseServer().groupSetPublic(doc.owner(), VersionableType.BioModelMetaData, doc.docKey());
    }

    private void shareWithBob(Doc doc) throws Exception {
        databaseServer().groupAddUser(doc.owner(), VersionableType.BioModelMetaData, doc.docKey(), NAGIOS.getName(), false);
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

    /** Removes every document link of {@code sim}: a simulation linked by no document (style §10.4). */
    private void unlink(KeyValue sim) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement("DELETE FROM vc_biomodelsim WHERE simRef = ?")) {
            ps.setLong(1, Long.parseLong(sim.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        }
    }

    /** A completed job 0 with data, task {@code taskId}. */
    private void ranWithData(User owner, KeyValue sim, int taskId) throws Exception {
        rows.insert(owner, sim, 0, taskId, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
    }

    static String info(Object simulationId, Object jobIndex) {
        return "/api/v2/data/simulations/" + simulationId + "/jobs/" + jobIndex + "/info";
    }

    static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    // ------------------------------------------------------------------ the access matrix (design §2.5 row 1)

    /** How the simulation the path names is reached. */
    enum Reach {
        /** bob's own, in his private BioModel. */
        OWN_PRIVATE,
        /** bob's own, linked by no document. */
        OWN_UNLINKED,
        /** randomUser's, in a private BioModel. */
        OTHER_PRIVATE,
        /** randomUser's, in a private BioModel shared with bob. */
        OTHER_SHARED_WITH_BOB,
        /** randomUser's, in a public BioModel. */
        OTHER_PUBLIC,
        /**
         * randomUser's, linked only by a private BioModel, while a public BioModel of randomUser links a never-started
         * child of it (DM-3): the path names the parent, which holds the child's results.
         */
        OTHER_PARENT_OF_PUBLIC_CHILD,
        /** The same, but the public child belongs to bob, another owner: it does not count (§2.8). */
        OTHER_PARENT_OF_CROSS_OWNER_PUBLIC_CHILD
    }

    /** The simulation the path names, reached as the row says, with a completed job 0 that has data. */
    private KeyValue simulation(Reach reach) throws Exception {
        Doc doc = bioModel(reach == Reach.OWN_PRIVATE || reach == Reach.OWN_UNLINKED ? NAGIOS : OTHER_OWNER);
        switch (reach) {
            case OWN_UNLINKED -> unlink(doc.simKey());
            case OTHER_SHARED_WITH_BOB -> shareWithBob(doc);
            case OTHER_PUBLIC -> makePublic(doc);
            case OTHER_PARENT_OF_PUBLIC_CHILD, OTHER_PARENT_OF_CROSS_OWNER_PUBLIC_CHILD -> {
                Doc child = bioModel(reach == Reach.OTHER_PARENT_OF_PUBLIC_CHILD ? OTHER_OWNER : NAGIOS);
                makePublic(child);
                setParent(child.simKey(), doc.simKey());
            }
            default -> { }
        }
        ranWithData(doc.owner(), doc.simKey(), 16);
        return doc.simKey();
    }

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of("anonymous, public", Caller.ANONYMOUS, Reach.OTHER_PUBLIC, 200),
                Arguments.of("anonymous, private", Caller.ANONYMOUS, Reach.OTHER_PRIVATE, 404),
                Arguments.of("anonymous, parent of a public child", Caller.ANONYMOUS, Reach.OTHER_PARENT_OF_PUBLIC_CHILD, 200),
                Arguments.of("unlinked login, public", Caller.UNLINKED_LOGIN, Reach.OTHER_PUBLIC, 200),
                Arguments.of("unlinked login, private", Caller.UNLINKED_LOGIN, Reach.OTHER_PRIVATE, 404),
                Arguments.of("owner", Caller.BOB, Reach.OWN_PRIVATE, 200),
                Arguments.of("owner, linked by no document", Caller.BOB, Reach.OWN_UNLINKED, 200),
                Arguments.of("group member", Caller.BOB, Reach.OTHER_SHARED_WITH_BOB, 200),
                Arguments.of("other user, public", Caller.BOB, Reach.OTHER_PUBLIC, 200),
                Arguments.of("other user, parent of a public child (DM-3)", Caller.BOB, Reach.OTHER_PARENT_OF_PUBLIC_CHILD, 200),
                Arguments.of("other user, parent of another owner's public child", Caller.BOB, Reach.OTHER_PARENT_OF_CROSS_OWNER_PUBLIC_CHILD, 404),
                Arguments.of("other user, private", Caller.BOB, Reach.OTHER_PRIVATE, 404),
                Arguments.of("admin, not owner (DM-14)", Caller.ALICE, Reach.OTHER_PRIVATE, 200),
                Arguments.of("admin, linked by no document", Caller.ALICE, Reach.OWN_UNLINKED, 200),
                Arguments.of("anonymous, linked by no document", Caller.ANONYMOUS, Reach.OWN_UNLINKED, 404));
    }

    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, Caller caller, Reach reach, int status) throws Exception {
        KeyValue sim = simulation(reach);
        Response response = as(caller).get(info(sim, 0));
        if (status == 404) {
            assertProblem(response, 404, ProblemType.NOT_FOUND);
            assertEquals(0, storage.touched.get(), "a refused read never touches storage");
            return;
        }
        response.then().statusCode(200).contentType("application/json")
                .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                .body("simulationId", equalTo(sim.toString()))
                .body("dataSimulationId", equalTo(sim.toString()))
                .body("jobIndex", equalTo(0))
                .body("format", equalTo("nonspatial"))
                .body("times", equalTo(java.util.List.of(0.0f, 1.0f)))
                .body("variables.name", hasItem("A"));
    }

    /**
     * The access matrix's rows of callers who may read the dataset, with whether their reads take the anonymous shares of
     * the data area (docs/api-v2-anonymous-limits-design.md §3.3, D20-2, D20-6; step 2): anonymous callers and logins
     * with no linked VCell account do, linked users (owner, group member, other user, admin) do not. Shared by the
     * data endpoints' tests, as {@link #accessMatrix} is.
     */
    static Stream<Arguments> anonymousShareMatrix() {
        return Stream.of(
                Arguments.of("anonymous, public", Caller.ANONYMOUS, Reach.OTHER_PUBLIC, true),
                Arguments.of("unlinked login, public", Caller.UNLINKED_LOGIN, Reach.OTHER_PUBLIC, true),
                Arguments.of("owner", Caller.BOB, Reach.OWN_PRIVATE, false),
                Arguments.of("group member", Caller.BOB, Reach.OTHER_SHARED_WITH_BOB, false),
                Arguments.of("other user, public", Caller.BOB, Reach.OTHER_PUBLIC, false),
                Arguments.of("admin, not owner", Caller.ALICE, Reach.OTHER_PRIVATE, false));
    }

    /**
     * Row of the access matrix for the anonymous worker share (D20-6): with every anonymous storage worker held, an
     * anonymous caller or an unlinked login gets {@code 503} with {@code Retry-After: 5} and the share's detail, and a
     * linked user still reads (the info endpoint reserves no bytes, so its share is the workers').
     */
    @ParameterizedTest(name = "{0}, anonymous workers held -> anonymous share {3}")
    @MethodSource("anonymousShareMatrix")
    public void anonymousWorkerShareMatrix(String row, Caller caller, Reach reach, boolean anonymousShare) throws Exception {
        KeyValue sim = simulation(reach);
        CountDownLatch held = new CountDownLatch(1);
        DataStorageWorkers workers = new DataStorageWorkers(4, 2, 1, Duration.ofSeconds(10), SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
        try {
            holdAnonymousWorkers(workers, held);
            Response response = as(caller).get(info(sim, 0));
            if (anonymousShare) {
                assertProblem(response, 503, ProblemType.SERVICE_UNAVAILABLE);
                response.then().header("Retry-After", equalTo("5"))
                        .body("detail", equalTo(DataShare.ANONYMOUS_BUSY_DETAIL));
            } else {
                response.then().statusCode(200).body("simulationId", equalTo(sim.toString()));
            }
        } finally {
            held.countDown();
            store.setWorkersForTesting(previousWorkers);
            workers.close();
        }
    }

    @Inject
    DataShareCallers dataShareCallers;

    // ------------------------------------------------------------------ waiting for the worker share (2026-12-04)

    /**
     * Holds one permit of {@code workers}' anonymous share with a read that waits for {@code until}, on its own thread,
     * and returns once it holds it.
     */
    private void holdOneAnonymousWorker(DataStorageWorkers workers, CountDownLatch until) {
        DataShare anonymous = dataShareCallers.forCaller(null);
        int before = workers.anonymousBusy();
        Thread t = new Thread(() -> {
            try {
                workers.call(anonymous, "held anonymous read", () -> {
                    until.await();
                    return null;
                });
            } catch (Exception e) {
                // released
            }
        }, "held-anonymous-read");
        t.setDaemon(true);
        t.start();
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (workers.anonymousBusy() <= before) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("the anonymous permit was not held");
            }
            Thread.onSpinWait();
        }
    }

    private static void awaitAnonymousWaiting(DataStorageWorkers workers, int n) throws InterruptedException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (workers.anonymousWaiting() != n && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(n, workers.anonymousWaiting(), "anonymous reads waiting for the share");
    }

    /**
     * The D-20 trial's classroom burst (amended 2026-12-04, design §4.2): with the share's 4 workers held, a fifth
     * anonymous read waits for one instead of being refused, and is served when one frees within the wait; a signed-in
     * read meanwhile is served at once (it never queues behind anonymous ones).
     */
    @Test
    public void aFifthAnonymousReadWaitsForTheWorkerShareAndIsServedWhenOneFrees() throws Exception {
        KeyValue sim = simulation(Reach.OTHER_PUBLIC);
        DataStorageWorkers workers = new DataStorageWorkers(8, 2, 4, Duration.ofSeconds(8), 50, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
        java.util.List<CountDownLatch> holds = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 4; i++) {
                CountDownLatch l = new CountDownLatch(1);
                holds.add(l);
                holdOneAnonymousWorker(workers, l);
            }
            java.util.concurrent.CompletableFuture<Response> fifth = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return as(Caller.ANONYMOUS).get(info(sim, 0));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, CLIENTS);
            awaitAnonymousWaiting(workers, 1);
            assertFalse(fifth.isDone(), "it waits");
            // fairness: a signed-in read is served at once while an anonymous one waits
            as(Caller.BOB).get(info(simulation(Reach.OTHER_PUBLIC), 0)).then().statusCode(200);
            holds.get(0).countDown();
            fifth.get(20, java.util.concurrent.TimeUnit.SECONDS).then().statusCode(200)
                    .body("simulationId", equalTo(sim.toString()));
            assertEquals(0, workers.anonymousWaiting());
        } finally {
            holds.forEach(CountDownLatch::countDown);
            store.setWorkersForTesting(previousWorkers);
            workers.close();
        }
    }

    /**
     * Review of #2450, item 1: a conditional {@code info} reads storage twice (the results version, then the metadata).
     * It waits for the worker share at most once: once it holds a permit, its second read reuses it, instead of queuing
     * again behind a request that arrived after it (which would put two 10 s waits, plus the limiter's, against the
     * desktop's 30 s). Here a second anonymous request B queues behind A; when A gets its permit, A's two reads run
     * without B being served in between, and the share has seen exactly two waits (A's and B's), not three.
     */
    @Test
    public void aConditionalAnonymousReadWaitsForTheWorkerShareOnlyOnce() throws Exception {
        KeyValue simA = simulation(Reach.OTHER_PUBLIC);
        KeyValue simB = simulation(Reach.OTHER_PUBLIC);
        DataStorageWorkers workers = new DataStorageWorkers(8, 2, 4, Duration.ofSeconds(8), 50, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
        java.util.List<CountDownLatch> holds = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 4; i++) {
                CountDownLatch l = new CountDownLatch(1);
                holds.add(l);
                holdOneAnonymousWorker(workers, l);
            }
            java.util.concurrent.CompletableFuture<Response> a = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    // an ETag that does not match: the version is read, then the metadata
                    return as(Caller.ANONYMOUS).header("If-None-Match", "\"0000000000000000\"").get(info(simA, 0));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, CLIENTS);
            awaitAnonymousWaiting(workers, 1);
            java.util.concurrent.CompletableFuture<Response> b = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return as(Caller.ANONYMOUS).get(info(simB, 0));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, CLIENTS);
            awaitAnonymousWaiting(workers, 2);
            assertEquals(2, workers.anonymousWaits());
            holds.get(0).countDown();   // one permit frees: A's
            a.get(20, java.util.concurrent.TimeUnit.SECONDS).then().statusCode(200).body("simulationId", equalTo(simA.toString()));
            b.get(20, java.util.concurrent.TimeUnit.SECONDS).then().statusCode(200).body("simulationId", equalTo(simB.toString()));
            assertEquals(2, workers.anonymousWaits(), "A waited once, B once: A's second read did not queue again");
        } finally {
            holds.forEach(CountDownLatch::countDown);
            store.setWorkersForTesting(previousWorkers);
            workers.close();
        }
    }

    /**
     * Storage where every dataset is on secondary storage (as the D-20 trial's simulations were on 8.3.7.13), whose
     * metadata read of a simulation in {@link #held} waits for its latch.
     */
    static final class AllOnSecondaryStorage implements DatasetStorage {
        final java.util.Map<String, CountDownLatch> held = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public boolean onPrimary(SimResampleInfoProvider id) {
            return false;
        }

        @Override
        public String fingerprint(SimResampleInfoProvider id) {
            return "log:1:1|functions:1:1";
        }

        @Override
        public StoredMetadata read(SimResampleInfoProvider id) {
            CountDownLatch l = held.get(id.getSimulationKey().toString());
            if (l != null) {
                try {
                    l.await(20, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return new StoredMetadata(ResultsFormat.NONSPATIAL, new double[]{0, 1}, new DataIdentifier[0],
                    new AnnotatedFunction[0], false, false);
        }
    }

    private java.util.concurrent.CompletableFuture<Response> infoAsync(Caller caller, KeyValue sim,
                                                                       io.restassured.config.RestAssuredConfig config) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                RequestSpecification r = as(caller);
                return (config == null ? r : r.config(config)).get(info(sim, 0));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, CLIENTS);
    }

    /**
     * The D-20 trial on 8.3.7.13: its datasets are on secondary storage, whose anonymous permits (3 of 4) refused at once,
     * so 18 of 20 opens got {@code 503} with no wait. Now, with the 3 held by anonymous reads, a fourth anonymous
     * {@code GET …/info} waits for one and is served when it frees; a signed-in read of a secondary dataset is served at
     * once meanwhile (it keeps a secondary permit, and never waits); and a waiting client that disconnects leaks nothing.
     * The control, with the wait at 0, is {@link #controlWithNoWaitAnAnonymousSecondaryReadIs503AtOnce}.
     */
    @Test
    public void anAnonymousReadOfASecondaryDatasetWaitsForTheSecondaryShare() throws Exception {
        DataStorageWorkers workers = new DataStorageWorkers(8, 4, 4, 0, Duration.ofSeconds(8), 50, 5, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        AllOnSecondaryStorage secondary = new AllOnSecondaryStorage();
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
        DatasetStorage previousStorage = store.setStorageForTesting(secondary);
        java.util.List<CountDownLatch> holds = new java.util.ArrayList<>();
        try {
            assertEquals(3, workers.anonymousSecondarySize());
            java.util.List<java.util.concurrent.CompletableFuture<Response>> heldReads = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) {
                KeyValue sim = simulation(Reach.OTHER_PUBLIC);
                CountDownLatch l = new CountDownLatch(1);
                holds.add(l);
                secondary.held.put(sim.toString(), l);
                heldReads.add(infoAsync(Caller.ANONYMOUS, sim, null));
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
                while (workers.anonymousSecondaryBusy() < i + 1 && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                }
            }
            assertEquals(3, workers.anonymousSecondaryBusy(), "the anonymous secondary permits are held");
            // a client that leaves while it waits gives up its place, holding nothing
            io.restassured.config.RestAssuredConfig impatient = io.restassured.config.RestAssuredConfig.config()
                    .httpClient(io.restassured.config.HttpClientConfig.httpClientConfig().setParam("http.socket.timeout", 500));
            java.util.concurrent.CompletableFuture<Response> leaving = infoAsync(Caller.ANONYMOUS, simulation(Reach.OTHER_PUBLIC), impatient);
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class, () -> leaving.get(20, java.util.concurrent.TimeUnit.SECONDS));
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while ((workers.anonymousSecondaryWaiting() > 0 || workers.anonymousBusy() > 3) && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(0, workers.anonymousSecondaryWaiting(), "its place was given up before its 8 s wait ended");
            assertEquals(3, workers.anonymousSecondaryBusy(), "it took no secondary permit");
            assertEquals(3, workers.anonymousBusy(), "and gave its worker-share permit back");
            // a fourth anonymous read waits, and a signed-in one is served meanwhile
            KeyValue fourth = simulation(Reach.OTHER_PUBLIC);
            java.util.concurrent.CompletableFuture<Response> waiting = infoAsync(Caller.ANONYMOUS, fourth, null);
            deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            while (workers.anonymousSecondaryWaiting() != 1 && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(1, workers.anonymousSecondaryWaiting(), "it waits for a secondary permit");
            assertEquals(3, workers.busy(), "waiting, it holds no storage worker");
            long start = System.nanoTime();
            as(Caller.BOB).get(info(simulation(Reach.OTHER_PUBLIC), 0)).then().statusCode(200);
            assertTrue(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2000, "at once");
            assertFalse(waiting.isDone());
            holds.get(0).countDown();
            waiting.get(20, java.util.concurrent.TimeUnit.SECONDS).then().statusCode(200).body("simulationId", equalTo(fourth.toString()));
            holds.forEach(CountDownLatch::countDown);
            for (java.util.concurrent.CompletableFuture<Response> f : heldReads) {
                f.get(20, java.util.concurrent.TimeUnit.SECONDS).then().statusCode(200);
            }
            deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            while ((workers.anonymousSecondaryBusy() > 0 || workers.anonymousBusy() > 0) && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(0, workers.anonymousSecondaryBusy(), "every secondary permit came back");
            assertEquals(0, workers.anonymousBusy(), "every worker-share permit came back");
        } finally {
            holds.forEach(CountDownLatch::countDown);
            store.setStorageForTesting(previousStorage);
            store.setWorkersForTesting(previousWorkers);
            workers.close();
        }
    }

    /** The control: with the wait at 0, an anonymous read of a secondary dataset is the share's {@code 503} at once. */
    @Test
    public void controlWithNoWaitAnAnonymousSecondaryReadIs503AtOnce() throws Exception {
        DataStorageWorkers workers = new DataStorageWorkers(8, 4, 4, 0, Duration.ZERO, 50, 5, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        AllOnSecondaryStorage secondary = new AllOnSecondaryStorage();
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
        DatasetStorage previousStorage = store.setStorageForTesting(secondary);
        CountDownLatch held = new CountDownLatch(1);
        try {
            for (int i = 0; i < 3; i++) {
                KeyValue sim = simulation(Reach.OTHER_PUBLIC);
                secondary.held.put(sim.toString(), held);
                infoAsync(Caller.ANONYMOUS, sim, null);
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
                while (workers.anonymousSecondaryBusy() < i + 1 && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                }
            }
            long start = System.nanoTime();
            Response response = as(Caller.ANONYMOUS).get(info(simulation(Reach.OTHER_PUBLIC), 0));
            assertProblem(response, 503, ProblemType.SERVICE_UNAVAILABLE);
            response.then().header("Retry-After", equalTo("5")).body("detail", equalTo(DataShare.ANONYMOUS_BUSY_DETAIL));
            assertTrue(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2000, "at once");
        } finally {
            held.countDown();
            store.setStorageForTesting(previousStorage);
            store.setWorkersForTesting(previousWorkers);
            workers.close();
        }
    }

    /** The control: with the wait at 0, the same fifth anonymous read is the share's {@code 503} at once. */
    @Test
    public void controlWithNoWaitTheFifthAnonymousReadIs503AtOnce() throws Exception {
        KeyValue sim = simulation(Reach.OTHER_PUBLIC);
        DataStorageWorkers workers = new DataStorageWorkers(8, 2, 4, Duration.ZERO, 50, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
        CountDownLatch held = new CountDownLatch(1);
        try {
            for (int i = 0; i < 4; i++) {
                holdOneAnonymousWorker(workers, held);
            }
            long start = System.nanoTime();
            Response response = as(Caller.ANONYMOUS).get(info(sim, 0));
            assertProblem(response, 503, ProblemType.SERVICE_UNAVAILABLE);
            response.then().header("Retry-After", equalTo("5")).body("detail", equalTo(DataShare.ANONYMOUS_BUSY_DETAIL));
            assertTrue(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2000, "at once");
        } finally {
            held.countDown();
            store.setWorkersForTesting(previousWorkers);
            workers.close();
        }
    }

    /** A waiting anonymous client that disconnects gives up its place: no permit taken or leaked, the gauge back to 0. */
    @Test
    public void anAnonymousReadWhoseClientLeavesWhileItWaitsLeaksNoPermit() throws Exception {
        KeyValue sim = simulation(Reach.OTHER_PUBLIC);
        DataStorageWorkers workers = new DataStorageWorkers(8, 2, 4, Duration.ofSeconds(8), 50, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
        CountDownLatch held = new CountDownLatch(1);
        try {
            for (int i = 0; i < 4; i++) {
                holdOneAnonymousWorker(workers, held);
            }
            io.restassured.config.RestAssuredConfig impatient = io.restassured.config.RestAssuredConfig.config()
                    .httpClient(io.restassured.config.HttpClientConfig.httpClientConfig().setParam("http.socket.timeout", 500));
            java.util.concurrent.CompletableFuture<Boolean> gaveUp = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    as(Caller.ANONYMOUS).config(impatient).get(info(sim, 0));
                    return false;
                } catch (Exception e) {   // read timed out: the client closed its connection
                    return true;
                }
            }, CLIENTS);
            assertTrue(gaveUp.get(20, java.util.concurrent.TimeUnit.SECONDS), "the client gave up");
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (workers.anonymousWaiting() > 0 && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(0, workers.anonymousWaiting(), "its place was given up before its 8 s wait ended");
            assertEquals(4, workers.anonymousBusy(), "it never took a permit");
            held.countDown();
            deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            while (workers.anonymousBusy() > 0 && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(0, workers.anonymousBusy(), "every permit came back");
            // the control: the share serves again
            as(Caller.ANONYMOUS).get(info(simulation(Reach.OTHER_PUBLIC), 0)).then().statusCode(200);
        } finally {
            held.countDown();
            store.setWorkersForTesting(previousWorkers);
            workers.close();
        }
    }

    /** The test's own client threads (not the common pool, whose few threads a blocked request could hold). */
    static final java.util.concurrent.ExecutorService CLIENTS = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "dataset-info-test-client");
        t.setDaemon(true);
        return t;
    });

    /** Holds every anonymous permit of {@code workers} with reads that wait for {@code held}. */
    private void holdAnonymousWorkers(DataStorageWorkers workers, CountDownLatch held) {
        holdAnonymousWorkers(workers, dataShareCallers.forCaller(null), held);
    }

    /** Holds every permit of {@code workers}' anonymous share with reads of {@code anonymous} that wait for {@code held}. */
    static void holdAnonymousWorkers(DataStorageWorkers workers, DataShare anonymous, CountDownLatch held) {
        // each held read waits on its own thread (not the common pool), so the test does not wait out the worker timeout
        for (int i = workers.anonymousBusy(); i < workers.anonymousSize(); i++) {
            Thread t = new Thread(() -> {
                try {
                    workers.call(anonymous, "held anonymous read", () -> {
                        held.await();
                        return null;
                    });
                } catch (Exception e) {
                    // released, or 503 after the timeout: the read held its permit until the latch
                }
            }, "held-anonymous-read");
            t.setDaemon(true);
            t.start();
        }
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (workers.anonymousBusy() < workers.anonymousSize()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("the anonymous share was not held: " + workers.anonymousBusy());
            }
            Thread.onSpinWait();
        }
    }

    /**
     * DM-22 as decided 2026-12-01: with the default configuration (this class overrides nothing), anonymous callers read
     * public datasets and still get 404 for private ones.
     */
    @Test
    public void byDefaultAnonymousCallersReadPublicDatasetsAndNotPrivateOnes() throws Exception {
        assertTrue(org.eclipse.microprofile.config.ConfigProvider.getConfig()
                .getValue(DatasetInfoResource.ANONYMOUS_SETTING, Boolean.class), "on by default");
        KeyValue publicSim = simulation(Reach.OTHER_PUBLIC);
        KeyValue privateSim = simulation(Reach.OTHER_PRIVATE);
        as(Caller.ANONYMOUS).get(info(publicSim, 0)).then().statusCode(200)
                .body("simulationId", equalTo(publicSim.toString()));
        assertProblem(as(Caller.ANONYMOUS).get(info(privateSim, 0)), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ resolution (§2.7 step 5)

    @Test
    public void aNeverStartedChildServesItsSameOwnerParentsResults() throws Exception {
        Doc parent = bioModel(NAGIOS);
        Doc child = bioModel(NAGIOS);
        setParent(child.simKey(), parent.simKey());
        ranWithData(NAGIOS, parent.simKey(), 16);
        as(Caller.BOB).get(info(child.simKey(), 0)).then().statusCode(200)
                .body("simulationId", equalTo(child.simKey().toString()))
                .body("dataSimulationId", equalTo(parent.simKey().toString()));
        assertEquals(parent.simKey(), storage.lastRead.getSimulationKey(), "the parent's results were read");
    }

    @Test
    public void aStartedChildServesItsOwnResults() throws Exception {
        Doc parent = bioModel(NAGIOS);
        Doc child = bioModel(NAGIOS);
        setParent(child.simKey(), parent.simKey());
        ranWithData(NAGIOS, parent.simKey(), 16);
        ranWithData(NAGIOS, child.simKey(), 16);
        as(Caller.BOB).get(info(child.simKey(), 0)).then().statusCode(200)
                .body("dataSimulationId", equalTo(child.simKey().toString()));
    }

    @Test
    public void aCrossOwnerParentIsNotFollowed() throws Exception {
        Doc parent = bioModel(OTHER_OWNER);
        Doc child = bioModel(NAGIOS);
        setParent(child.simKey(), parent.simKey());
        ranWithData(OTHER_OWNER, parent.simKey(), 16);
        assertProblem(as(Caller.BOB).get(info(child.simKey(), 0)), 404, ProblemType.NO_RESULTS);
    }

    // ------------------------------------------------------------------ errors (§2.4)

    @Test
    public void malformedIdsAreValidationFailedWithInvalidId() throws Exception {
        for (String[] bad : new String[][]{{"abc", "0", "simulationId"}, {"0", "0", "simulationId"},
                {"0123", "0", "simulationId"}, {"123", "-1", "jobIndex"}, {"123", "x", "jobIndex"},
                {"123", "01", "jobIndex"}, {"123", "9999999999", "jobIndex"}}) {
            Response response = as(Caller.ANONYMOUS).get(info(bad[0], bad[1]));
            assertProblem(response, 400, ProblemType.VALIDATION_FAILED);
            response.then().body("errors[0].field", equalTo(bad[2])).body("errors[0].code", equalTo(FieldError.INVALID_ID));
        }
    }

    /** Nothing in the answer tells a simulation the caller may not read from one that does not exist. */
    @Test
    public void anUnknownSimulationIsTheSame404AsAnUnreadableOne() throws Exception {
        KeyValue hidden = simulation(Reach.OTHER_PRIVATE);
        Response unknown = as(Caller.BOB).get(info("999999999", 0));
        Response unreadable = as(Caller.BOB).get(info(hidden, 0));
        assertProblem(unknown, 404, ProblemType.NOT_FOUND);
        assertProblem(unreadable, 404, ProblemType.NOT_FOUND);
        assertEquals(bodyWithoutRequestFields(unknown), bodyWithoutRequestFields(unreadable));
        assertEquals(unknown.getHeaders().asList().stream().map(h -> h.getName()).filter(n -> !n.equalsIgnoreCase("X-Request-Id")
                        && !n.equalsIgnoreCase("Content-Length")).sorted().toList(),
                unreadable.getHeaders().asList().stream().map(h -> h.getName()).filter(n -> !n.equalsIgnoreCase("X-Request-Id")
                        && !n.equalsIgnoreCase("Content-Length")).sorted().toList(), "the same headers");
    }

    /** The problem body without the members that name the request: {@code instance} (its path) and the request id. */
    static java.util.Map<String, Object> bodyWithoutRequestFields(Response response) {
        java.util.Map<String, Object> body = new java.util.TreeMap<>(response.jsonPath().getMap("$"));
        body.remove("instance");
        body.remove("requestId");
        return body;
    }

    @Test
    public void aJobIndexBeyondTheScanIsNotFound() throws Exception {
        KeyValue sim = simulation(Reach.OWN_PRIVATE);
        assertProblem(as(Caller.BOB).get(info(sim, 1)), 404, ProblemType.NOT_FOUND);   // scan count 1
    }

    @Test
    public void noJobRowIsNoResultsWithoutTouchingStorage() throws Exception {
        Doc doc = bioModel(NAGIOS);
        store.setStorageForTesting(new SimulationDataStoreTest.UntouchableStorage());
        assertProblem(as(Caller.BOB).get(info(doc.simKey(), 0)), 404, ProblemType.NO_RESULTS);
    }

    @Test
    public void aLatestJobRowWithoutDataIsNoResultsWithoutTouchingStorage() throws Exception {
        Doc doc = bioModel(NAGIOS);
        ranWithData(NAGIOS, doc.simKey(), 16);
        rows.insert(NAGIOS, doc.simKey(), 0, 32, SimulationJobRows.DAY2, SchedulerStatus.RUNNING, SITE, "nodeA", false);
        store.setStorageForTesting(new SimulationDataStoreTest.UntouchableStorage());
        assertProblem(as(Caller.BOB).get(info(doc.simKey(), 0)), 404, ProblemType.NO_RESULTS);
    }

    @Test
    public void aJobRowWithDataButNoFilesIsNoResults() throws Exception {
        KeyValue sim = simulation(Reach.OWN_PRIVATE);
        storage.fingerprint = null;
        assertProblem(as(Caller.BOB).get(info(sim, 0)), 404, ProblemType.NO_RESULTS);
    }

    @Test
    public void aStalledStorageIs503WithRetryAfter() throws Exception {
        KeyValue sim = simulation(Reach.OWN_PRIVATE);
        CountDownLatch storageAnswers = new CountDownLatch(1);
        DataStorageWorkers one = new DataStorageWorkers(1, 1, Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(one);
        store.setStorageForTesting(new SimulationDataStoreTest.StalledStorage(storageAnswers));
        try {
            Response timedOut = as(Caller.BOB).get(info(sim, 0));
            assertProblem(timedOut, 503, ProblemType.SERVICE_UNAVAILABLE);
            timedOut.then().header("Retry-After", equalTo("30"));
            Response busy = as(Caller.BOB).get(info(sim, 0));   // the one worker is still stalled
            assertProblem(busy, 503, ProblemType.SERVICE_UNAVAILABLE);
            busy.then().header("Retry-After", equalTo("30"));
        } finally {
            storageAnswers.countDown();
            store.setWorkersForTesting(previousWorkers);
            one.close();
        }
    }

    @Test
    public void anInvalidTokenIs401EvenThoughAnonymousCallersAreAllowed() throws Exception {
        KeyValue sim = simulation(Reach.OTHER_PUBLIC);
        assertProblem(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token").get(info(sim, 0)),
                401, ProblemType.NOT_AUTHENTICATED);
    }

    // ------------------------------------------------------------------ ETag revalidation (§4.2, DM-13)

    @Test
    public void theETagIsTheResultsVersionAndAMatchIs304WithoutReadingTheMetadata() throws Exception {
        KeyValue sim = simulation(Reach.OWN_PRIVATE);
        Response first = as(Caller.BOB).get(info(sim, 0));
        first.then().statusCode(200);
        String version = first.path("resultsVersion");
        String etag = first.header("ETag");
        assertEquals("\"" + version + "\"", etag, "a strong ETag of the resultsVersion");
        int reads = storage.reads.get();

        as(Caller.BOB).header("If-None-Match", etag).get(info(sim, 0)).then().statusCode(304)
                .header("ETag", equalTo(etag))
                .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                .body(emptyString());
        assertEquals(reads, storage.reads.get(), "a 304 reads no metadata");
        // the other forms of If-None-Match (RFC 9110 §13.1.2)
        as(Caller.BOB).header("If-None-Match", "\"other\", W/" + etag).get(info(sim, 0)).then().statusCode(304);
        as(Caller.BOB).header("If-None-Match", "*").get(info(sim, 0)).then().statusCode(304);
        as(Caller.BOB).header("If-None-Match", "\"other\"").get(info(sim, 0)).then().statusCode(200).header("ETag", equalTo(etag));
        // several If-None-Match lines: every one counts, not only the first
        as(Caller.BOB).header("If-None-Match", "\"other\"").header("If-None-Match", etag).get(info(sim, 0)).then().statusCode(304);
    }

    @Test
    public void theETagChangesWhenTheResultsChange() throws Exception {
        KeyValue sim = simulation(Reach.OWN_PRIVATE);
        String etag = as(Caller.BOB).get(info(sim, 0)).then().statusCode(200).extract().header("ETag");

        // a live run saved another time: the storage fingerprint changes
        storage.fingerprint = "log:2:2|functions:1:1";
        Response changed = as(Caller.BOB).header("If-None-Match", etag).get(info(sim, 0));
        changed.then().statusCode(200);
        String etag2 = changed.header("ETag");
        assertNotEquals(etag, etag2);
        assertEquals("\"" + changed.path("resultsVersion") + "\"", etag2);

        // a new run of the simulation (a new task id), same files
        rows.insert(NAGIOS, sim, 0, 32, SimulationJobRows.DAY2, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        Response rerun = as(Caller.BOB).header("If-None-Match", etag2).get(info(sim, 0));
        rerun.then().statusCode(200);
        assertNotEquals(etag2, rerun.header("ETag"));
    }

    /**
     * Revoking access (unpublishing the document) stops revalidation for a caller whose decision is not cached. The access
     * decision is AccessPolicy's, cached 60 s per (caller, simulation) (design §4.2): a caller who read the dataset just
     * before still revalidates (304) within that minute. The expiry itself is not tested: AccessPolicyProducer builds the
     * policy with its fixed 60 s TTL and the system clock, and there is no test hook or setting for either, so the only
     * test would wait over a minute.
     */
    @Test
    public void revalidationAfterAccessIsRevokedIsNotFound() throws Exception {
        Doc doc = bioModel(OTHER_OWNER);
        makePublic(doc);
        ranWithData(OTHER_OWNER, doc.simKey(), 16);
        String etag = as(Caller.ANONYMOUS).get(info(doc.simKey(), 0)).then().statusCode(200).extract().header("ETag");
        databaseServer().groupSetPrivate(OTHER_OWNER, VersionableType.BioModelMetaData, doc.docKey());
        assertProblem(as(Caller.BOB).header("If-None-Match", etag).get(info(doc.simKey(), 0)), 404, ProblemType.NOT_FOUND);
        // within AccessPolicy's 60 s, the anonymous caller's cached decision still stands
        as(Caller.ANONYMOUS).header("If-None-Match", etag).get(info(doc.simKey(), 0)).then().statusCode(304);
    }

    @Test
    public void revalidationRunsTheAccessCheck() throws Exception {
        KeyValue sim = simulation(Reach.OTHER_PRIVATE);
        String etag = as(Caller.ALICE).get(info(sim, 0)).then().statusCode(200).extract().header("ETag");
        // the ETag of a dataset someone else may read does not open it to bob
        assertProblem(as(Caller.BOB).header("If-None-Match", etag).get(info(sim, 0)), 404, ProblemType.NOT_FOUND);
    }

    @Test
    public void ifNoneMatchParsing() {
        assertTrue(DatasetInfoResource.matches("\"abc\"", "abc"));
        assertTrue(DatasetInfoResource.matches("W/\"abc\"", "abc"));
        assertTrue(DatasetInfoResource.matches(" \"x\" ,\"abc\" ", "abc"));
        assertTrue(DatasetInfoResource.matches("*", "abc"));
        assertFalse(DatasetInfoResource.matches("abc", "abc"), "an entity tag is quoted");
        assertFalse(DatasetInfoResource.matches("\"abcd\"", "abc"));
        assertFalse(DatasetInfoResource.matches("", "abc"));
    }

    // ------------------------------------------------------------------ storage stand-in

    /**
     * Answers a fixed non-spatial dataset (times 0 and 1, one variable {@code A}) with a settable fingerprint (null: no
     * results files), and records what it read.
     */
    static final class FixedStorage implements DatasetStorage {
        volatile String fingerprint = "log:1:1|functions:1:1";
        final AtomicInteger touched = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();
        volatile SimResampleInfoProvider lastRead;

        @Override
        public boolean onPrimary(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return true;
        }

        @Override
        public String fingerprint(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return fingerprint;
        }

        @Override
        public StoredMetadata read(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            reads.incrementAndGet();
            lastRead = id;
            return new StoredMetadata(ResultsFormat.NONSPATIAL, new double[]{0, 1},
                    new DataIdentifier[]{new DataIdentifier("A", VariableType.NONSPATIAL, null, false, "A")},
                    new AnnotatedFunction[0], false, false);
        }
    }
}
