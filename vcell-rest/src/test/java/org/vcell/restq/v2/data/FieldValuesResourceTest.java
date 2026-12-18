package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.math.VariableType;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.xml.XmlHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetVariableMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.arrow.BulkRepresentationsTest;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of {@code GET …/jobs/{jobIndex}/field-values} (docs/api-v2-field-values-mesh-design.md §2.1 #7,
 * §2.4, §7.2, §7.3; build step 6): the access matrix of the first design (§2.5); every error with its problem type
 * and code; {@code ETag} revalidation per representation, without reading a block; both representations, Arrow read
 * back through {@link FieldValuesMapper#fromArrow} with its row-count check; the {@code Accept} matrix; the memory
 * reservation released when each response ends, also for a client that leaves during the read; and, over HTTP, every
 * field of every fixture family mapped back by the desktop's mapper equal to what RPC {@code getSimDataBlock} answers
 * through {@code DataServerImpl}. Every response but an Arrow body is validated against tools/openapi.yaml.
 *
 * <p>Storage is the repository's result fixtures through {@link MeshResourceTest.FixtureStorage}, which answers every
 * dataset with one fixture's files, so the access rows can use the test database's own simulations.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class FieldValuesResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";
    static final String ARROW = ArrowStream.MEDIA_TYPE;
    static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    @Inject
    SimulationDataStore store;

    @Inject
    ObjectMapper objectMapper;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private Path root;

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private MeshResourceTest.FixtureStorage storage;
    private ByteReservations reservations;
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
        root = Files.createTempDirectory("field-values-resource-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = limits(1L << 24, 100_000L);
        storage = install(MeshResourceTest.FV_2D_101);
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.clearCachesForTesting();
        cleanupData();
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    private void cleanupData() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    /** A field reader of these limits (256 MB in flight, a 64 MB cache, batches of 1 M), so the test watches it. */
    private ByteReservations limits(long fieldMaxValues, long jsonMaxValues) {
        return store.setFieldLimitsForTesting(256L << 20, 64L << 20, fieldMaxValues, jsonMaxValues,
                ArrowStream.DEFAULT_BATCH_VALUES).reservations();
    }

    // ------------------------------------------------------------------ fixtures

    /** A fixture's files under {@code root/<n>/primary/schaff}, answered for every dataset. */
    private MeshResourceTest.FixtureStorage install(String[] fixture) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = Files.createDirectories(base.resolve("primary"));
        Path userDir = Files.createDirectories(primary.resolve(MeshResourceTest.FIXTURE_OWNER.getName()));
        try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + fixture[1] + "_")) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
        return new MeshResourceTest.FixtureStorage(primary.toFile(), fixture[1]);
    }

    private void use(String[] fixture) throws Exception {
        storage = install(fixture);
        store.setStorageForTesting(storage);
        store.clearCachesForTesting();
    }

    /** The data service's answers over the fixture's files: its own controller and cache, as a separate pod. */
    private DataServerImpl rpc() throws Exception {
        File primary = storage.primary;
        return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                primary, primary), null);
    }

    /** The fixture's first stored volume variable with a domain (outside of which values are missing). */
    private String volumeVariable() throws Exception {
        for (DataIdentifier d : storage.real.read(storage.fixtureId).identifiers) {
            if (!d.isFunction() && d.getVariableType().equals(VariableType.VOLUME) && d.getDomain() != null) {
                return d.getName();
            }
        }
        throw new AssertionError("the fixture has a volume variable with a domain");
    }

    // ------------------------------------------------------------------ callers and documents

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    private RequestSpecification as(Caller caller) throws Exception {
        return as(caller, true);
    }

    /** A request as {@code caller}; {@code validated} adds the OpenAPI filter (not for an Arrow body: it reads text). */
    private RequestSpecification as(Caller caller, boolean validated) throws Exception {
        RequestSpecification spec = validated ? given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC) : given();
        return switch (caller) {
            case ANONYMOUS -> spec;
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case BOB -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
            case ALICE -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    record Doc(KeyValue docKey, KeyValue simKey, User owner) {
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private Doc bioModel(User owner) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("FieldModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
    }

    private void execute(String sql, KeyValue a, KeyValue b) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setLong(1, Long.parseLong(a.toString()));
            if (b != null) ps.setLong(2, Long.parseLong(b.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        }
    }

    /** As {@code DatasetInfoResourceTest}'s rows: the simulation the path names, reached as the row says. */
    private KeyValue simulation(DatasetInfoResourceTest.Reach reach) throws Exception {
        boolean own = reach == DatasetInfoResourceTest.Reach.OWN_PRIVATE || reach == DatasetInfoResourceTest.Reach.OWN_UNLINKED;
        Doc doc = bioModel(own ? NAGIOS : OTHER_OWNER);
        switch (reach) {
            case OWN_UNLINKED -> execute("DELETE FROM vc_biomodelsim WHERE simRef = ?", doc.simKey(), null);
            case OTHER_SHARED_WITH_BOB -> databaseServer().groupAddUser(doc.owner(), VersionableType.BioModelMetaData,
                    doc.docKey(), NAGIOS.getName(), false);
            case OTHER_PUBLIC -> databaseServer().groupSetPublic(doc.owner(), VersionableType.BioModelMetaData, doc.docKey());
            case OTHER_PARENT_OF_PUBLIC_CHILD, OTHER_PARENT_OF_CROSS_OWNER_PUBLIC_CHILD -> {
                Doc child = bioModel(reach == DatasetInfoResourceTest.Reach.OTHER_PARENT_OF_PUBLIC_CHILD ? OTHER_OWNER : NAGIOS);
                databaseServer().groupSetPublic(child.owner(), VersionableType.BioModelMetaData, child.docKey());
                execute("UPDATE vc_simulation SET parentSimRef = ? WHERE id = ?", doc.simKey(), child.simKey());
            }
            default -> { }
        }
        rows.insert(doc.owner(), doc.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return doc.simKey();
    }

    private KeyValue bobsSimulation() throws Exception {
        return simulation(DatasetInfoResourceTest.Reach.OWN_PRIVATE);
    }

    /** The path of a field-values request; a null parameter is left out. */
    static String fieldValues(Object sim, Object job, String variable, String timeIndex, String subdomain) {
        StringBuilder query = new StringBuilder();
        for (String[] p : new String[][]{{FieldValuesMapper.VARIABLE_PARAM, variable},
                {FieldValuesMapper.TIME_INDEX_PARAM, timeIndex}, {FieldValuesMapper.SUBDOMAIN_PARAM, subdomain}}) {
            if (p[1] != null) {
                query.append(query.length() == 0 ? "?" : "&").append(p[0]).append('=')
                        .append(URLEncoder.encode(p[1], StandardCharsets.UTF_8));
            }
        }
        return "/api/v2/data/simulations/" + sim + "/jobs/" + job + "/field-values" + query;
    }

    static void assertProblem(Response response, int status, ProblemType type) {
        DatasetInfoResourceTest.assertProblem(response, status, type);
    }

    static void assertFieldError(Response response, String field, String code) {
        response.then().body("errors[0].field", equalTo(field)).body("errors[0].code", equalTo(code));
    }

    /** Every reservation is released once the responses have ended (the end handler runs just after the last byte). */
    private void assertReservationsReleased() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((reservations.reservedBytes() != 0 || reservations.openCount() != 0) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, reservations.reservedBytes(), "reserved bytes after the responses ended");
        assertEquals(0, reservations.openCount(), "open reservations after the responses ended");
    }

    private FieldValues json(Response r) throws Exception {
        r.then().statusCode(200).contentType("application/json");
        return objectMapper.readValue(r.asString(), FieldValues.class);
    }

    /** An Arrow response's values, read without the validation filter, through the row-count-checking reader. */
    private FieldValues arrow(Caller caller, String path) throws Exception {
        Response r = as(caller, false).accept(ARROW).get(path);
        r.then().statusCode(200).contentType(ARROW);
        return FieldValuesMapper.fromArrow(new ByteArrayInputStream(r.asByteArray()));
    }

    /** The record without its {@code valuesVersion}, which differs between the representations of one field. */
    static FieldValues withoutVersion(FieldValues f) {
        return new FieldValues(f.variable(), f.kind(), f.domain(), f.timeIndex(), f.time(), f.meshId(), f.subdomain(),
                null, f.values());
    }

    private DatasetInfo info(KeyValue sim) throws Exception {
        return objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .extract().asString(), DatasetInfo.class);
    }

    // ------------------------------------------------------------------ the access matrix (first design §2.5)

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        String variable = volumeVariable();
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        String path = fieldValues(sim, 0, variable, "0", null);
        Response response = as(c).get(path);
        if (status == 404) {
            assertProblem(response, 404, ProblemType.NOT_FOUND);
            assertEquals(0, storage.touched.get(), row + ": a refused read never touches storage");
        } else {
            response.then().statusCode(200).contentType("application/json")
                    .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                    .header("Vary", equalTo(MeshResource.VARY))
                    .body("variable", equalTo(variable)).body("values.size()", equalTo(10_201));
            assertEquals(10_201, arrow(c, path).values().size(), row + ": the Arrow form too");
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ anonymous shares (D-20 step 2)

    @Inject
    DataShareCallers dataShareCallers;

    @Inject
    org.vcell.restq.limits.AnonymousLimits anonymousLimits;

    @Inject
    org.vcell.restq.limits.CallerKinds callerKinds;

    @Inject
    org.vcell.restq.limits.AnonymousLimitSettings limitSettings;

    private static final java.util.concurrent.atomic.AtomicInteger NEXT_ADDRESS = new java.util.concurrent.atomic.AtomicInteger(1);

    /** A client address ({@code X-Real-IP}) no other request of this run uses: 198.18.0.0/15, the benchmarking range. */
    private static String newAddress() {
        int n = NEXT_ADDRESS.getAndIncrement();
        return "198." + (18 + (n >> 16)) + "." + ((n >> 8) & 0xff) + "." + (n & 0xff);
    }

    /** The anonymous refill rate per second ({@code vcell.api.anonymous.rate}), for the refill a measurement allows. */
    private static double rate() {
        return org.eclipse.microprofile.config.ConfigProvider.getConfig()
                .getOptionalValue(org.vcell.restq.limits.AnonymousLimitSettings.RATE, Double.class).orElse(3.0);
    }

    /**
     * The fixtures' fields are far below 8 MB (10,201 values: about 0.2 MB reserved), so the tests of the size debit
     * charge a token per {@value #TEST_BYTES_PER_TOKEN} bytes instead of per 8 MB.
     */
    static final long TEST_BYTES_PER_TOKEN = 16_384;

    /** A field reader whose anonymous share of the 256 MB in flight is {@code anonymousBytes}. */
    private ByteReservations limitsWithAnonymousShare(long anonymousBytes) {
        store.setAnonymousInflightBytesForTesting(anonymousBytes);
        try {
            return limits(1L << 24, 100_000L);
        } finally {
            store.setAnonymousInflightBytesForTesting(null);
        }
    }

    /**
     * Row of the access matrix for the anonymous byte share (docs/api-v2-anonymous-limits-design.md §3.3, D20-6): a read
     * needing more than the anonymous share (here 1,000 bytes; 96 MB by default) is {@code 413 too-large} with "sign
     * in" for an anonymous caller and an unlinked login, in both forms, and is read by a linked user.
     */
    @ParameterizedTest(name = "{0}, over the anonymous byte share -> anonymous share {3}")
    @MethodSource("org.vcell.restq.v2.data.DatasetInfoResourceTest#anonymousShareMatrix")
    public void anonymousByteShareMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                                         boolean anonymousShare) throws Exception {
        reservations = limitsWithAnonymousShare(1_000);
        String variable = volumeVariable();
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        String path = fieldValues(sim, 0, variable, "0", null);
        for (String type : List.of("application/json", ARROW)) {
            Response response = as(c).accept(type).get(path);
            if (anonymousShare) {
                assertProblem(response, 413, ProblemType.TOO_LARGE);
                assertTrue(response.path("detail").toString().contains("Sign in"), row + ": " + response.path("detail"));
            } else {
                response.then().statusCode(200);
            }
        }
        assertReservationsReleased();
        assertEquals(0, reservations.anonymousReservedBytes());
    }

    /**
     * The fairness proof (§3.3, §6.1 row 2): with the anonymous worker share held, a signed-in field read succeeds and
     * an anonymous one is {@code 503} with {@code Retry-After: 5}. <b>Control:</b> with the share set to every worker,
     * the same signed-in read is {@code 503} (the pod-wide pool's, {@code Retry-After: 30}).
     */
    @Test
    public void fairnessWithTheAnonymousWorkerShareHeldASignedInReadSucceeds() throws Exception {
        String variable = volumeVariable();
        String bobs = fieldValues(bobsSimulation(), 0, variable, "0", null);
        String published = fieldValues(simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC), 0, variable, "0", null);
        DataShare anonymous = dataShareCallers.forCaller(null);
        for (boolean control : new boolean[]{false, true}) {
            CountDownLatch held = new CountDownLatch(1);
            // 2 workers: a share of 1, or (control) a share of both
            // a timeout a real, uncached field read meets on a slow CI runner (the held reads wait on the latch, not it)
            DataStorageWorkers workers = new DataStorageWorkers(2, 1, control ? 2 : 1, Duration.ofSeconds(10),
                    SimulationDataStore.RETRY_AFTER_SECONDS);
            DataStorageWorkers previousWorkers = store.setWorkersForTesting(workers);
            try {
                DatasetInfoResourceTest.holdAnonymousWorkers(workers, anonymous, held);
                Response signedIn = as(Caller.BOB).get(bobs);
                if (control) {
                    assertProblem(signedIn, 503, ProblemType.SERVICE_UNAVAILABLE);
                    signedIn.then().header("Retry-After", equalTo("30"));
                } else {
                    signedIn.then().statusCode(200).body("values.size()", equalTo(10_201));
                    Response refused = as(Caller.ANONYMOUS).get(published);
                    assertProblem(refused, 503, ProblemType.SERVICE_UNAVAILABLE);
                    refused.then().header("Retry-After", equalTo("5")).body("detail", equalTo(DataShare.ANONYMOUS_BUSY_DETAIL));
                }
            } finally {
                held.countDown();
                store.setWorkersForTesting(previousWorkers);
                workers.close();
            }
        }
        assertReservationsReleased();
    }

    /**
     * The fairness proof for bytes: with the anonymous byte share held (64 MB of 256 MB), a signed-in field read
     * succeeds and an anonymous one is {@code 503} with {@code Retry-After: 5}. <b>Control:</b> with the share set to the
     * whole budget and held whole, the same signed-in read is {@code 503} (the budget's, {@code Retry-After: 10}).
     */
    @Test
    public void fairnessWithTheAnonymousByteShareHeldASignedInReadSucceeds() throws Exception {
        String variable = volumeVariable();
        String bobs = fieldValues(bobsSimulation(), 0, variable, "0", null);
        String published = fieldValues(simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC), 0, variable, "0", null);
        DataShare anonymous = dataShareCallers.forCaller(null);
        for (boolean control : new boolean[]{false, true}) {
            long share = control ? 256L << 20 : 64L << 20;
            reservations = limitsWithAnonymousShare(share);
            ByteReservations.Reservation hold = reservations.open("held anonymous read", anonymous);
            try {
                hold.resize(share);
                Response signedIn = as(Caller.BOB).get(bobs);
                if (control) {
                    assertProblem(signedIn, 503, ProblemType.SERVICE_UNAVAILABLE);
                    signedIn.then().header("Retry-After", equalTo("10"));
                } else {
                    signedIn.then().statusCode(200).body("values.size()", equalTo(10_201));
                    Response refused = as(Caller.ANONYMOUS).get(published);
                    assertProblem(refused, 503, ProblemType.SERVICE_UNAVAILABLE);
                    refused.then().header("Retry-After", equalTo("5")).body("detail", equalTo(DataShare.ANONYMOUS_BUSY_DETAIL));
                }
            } finally {
                hold.close();
            }
            assertReservationsReleased();
        }
    }

    /**
     * The size debit (§3.2, D20-5) on step 1's buckets: an anonymous read's address loses 1 token up front and 1 more for
     * every {@code bytes-per-token} its reservation held at most; an unlinked login's address too; a linked user's
     * address is not charged at all (control: the limiter never tracks it). Each balance is measured right before and
     * after the read, allowing for what refilled between.
     */
    @Test
    public void anAnonymousReadChargesItsReservedSizeAndASignedInReadDoesNot() throws Exception {
        String variable = volumeVariable();
        KeyValue published = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        String path = fieldValues(published, 0, variable, "0", null);
        String info = DatasetInfoResourceTest.info(published, 0);
        // the limiter caches a login's link for 60 s: bob's login was linked by other tests within the minute
        callerKinds.forgetCachedLinksForTesting();
        anonymousLimits.setBytesPerTokenForTesting(TEST_BYTES_PER_TOKEN);
        try {
            // the unlinked login before bob's first request, which links his login (as() maps it)
            for (Caller caller : List.of(Caller.ANONYMOUS, Caller.UNLINKED_LOGIN)) {
                String address = newAddress();
                as(caller).header("X-Real-IP", address).get(info).then().statusCode(200);   // the address is tracked
                reservations.resetPeak();
                // the window opens before the first balance and closes after the second, so it covers all the refill
                // between them: opened after it, a pause between the two clock reads came out as a charge (CI, Dec 18)
                long start = System.nanoTime();
                double before = anonymousLimits.burstBalanceForTesting(address);
                as(caller, false).header("X-Real-IP", address).accept(ARROW).get(path).then().statusCode(200);
                assertReservationsReleased();
                double after = anonymousLimits.burstBalanceForTesting(address);
                double refilled = rate() * (System.nanoTime() - start) / 1e9;
                long debited = reservations.peakBytes() / TEST_BYTES_PER_TOKEN;
                assertTrue(debited >= 2, caller + ": the read's reservation: " + reservations.peakBytes());
                double charged = before - after;
                assertTrue(charged <= 1 + debited + 1e-6 && charged >= 1 + debited - refilled - 1e-6,
                        caller + ": charged " + charged + ", expected 1 + " + debited + " less up to " + refilled + " refilled");
            }
            // control: an address the limiter tracks (an anonymous request spent a token from it), so a debit to it would
            // show; a linked user's reads from the same address leave its balance where it was (refill only adds)
            String address = newAddress();
            as(Caller.ANONYMOUS).header("X-Real-IP", address).get(info).then().statusCode(200);
            RequestSpecification bob = as(Caller.BOB);   // links bob's login (its own requests are cached as unlinked)
            callerKinds.forgetCachedLinksForTesting();
            double before = anonymousLimits.burstBalanceForTesting(address);
            assertFalse(Double.isNaN(before), "the address is tracked");
            bob.header("X-Real-IP", address).get(info).then().statusCode(200);
            as(Caller.BOB, false).header("X-Real-IP", address).accept(ARROW).get(path).then().statusCode(200);
            assertReservationsReleased();
            assertTrue(anonymousLimits.burstBalanceForTesting(address) >= before - 1e-9,
                    "control: a linked user is never charged, by request or by size (an anonymous read would lose "
                            + "at least 2 tokens here)");
        } finally {
            anonymousLimits.setBytesPerTokenForTesting(null);
        }
        assertReservationsReleased();
    }

    /**
     * The debit makes the next request wait (§3.2, §6.1 row 2): an address left 2 tokens reads a field anonymously
     * (1 token up front), with the size debit on: the read's reservation (about 0.2 MB) at a token per 16 KB takes the
     * balance below zero, and the address's next request is {@code 429 too-many-requests} with a {@code Retry-After}.
     * <b>Control:</b> the same read with {@code bytes-per-token} at its 8 MB default debits nothing, leaving 1 token:
     * the next request is admitted.
     */
    @Test
    public void theDebitMakesTheNextRequestWait() throws Exception {
        String variable = volumeVariable();
        KeyValue published = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        String path = fieldValues(published, 0, variable, "0", null);
        String info = DatasetInfoResourceTest.info(published, 0);
        as(Caller.ANONYMOUS, false).header("X-Real-IP", newAddress()).accept(ARROW).get(path).then().statusCode(200);   // cached
        limitSettings.setModeForTesting(org.vcell.restq.limits.LimitMode.ENFORCE);   // the test profile observes only
        try {
            for (boolean control : new boolean[]{true, false}) {
                anonymousLimits.setBytesPerTokenForTesting(control ? null : TEST_BYTES_PER_TOKEN);
                String address = newAddress();
                as(Caller.ANONYMOUS).header("X-Real-IP", address).get(info).then().statusCode(200);   // the address is tracked
                anonymousLimits.debitForTesting(address, anonymousLimits.burstBalanceForTesting(address) - 2.0);
                as(Caller.ANONYMOUS, false).header("X-Real-IP", address).accept(ARROW).get(path).then().statusCode(200);
                Response next = as(Caller.ANONYMOUS).header("X-Real-IP", address).get(info);
                if (control) {
                    next.then().statusCode(200);
                } else {
                    assertProblem(next, 429, ProblemType.TOO_MANY_REQUESTS);
                    assertTrue(Integer.parseInt(next.header("Retry-After")) >= 1, "Retry-After " + next.header("Retry-After"));
                }
            }
        } finally {
            anonymousLimits.setBytesPerTokenForTesting(null);
            limitSettings.setModeForTesting(null);
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ the answers

    @Test
    public void theJsonAndArrowFormsAreTheSameValues() throws Exception {
        KeyValue sim = bobsSimulation();
        String variable = volumeVariable();
        String path = fieldValues(sim, 0, variable, "1", null);
        Response jsonResponse = as(Caller.BOB).accept("application/json").get(path);
        FieldValues fromJson = json(jsonResponse);
        FieldValues fromArrow = arrow(Caller.BOB, path);
        assertEquals(withoutVersion(fromJson), withoutVersion(fromArrow));
        assertEquals("\"" + fromJson.valuesVersion() + "\"", jsonResponse.header("ETag"), "the ETag is the valuesVersion");
        Response arrowResponse = as(Caller.BOB, false).accept(ARROW).get(path);
        assertEquals("\"" + fromArrow.valuesVersion() + "\"", arrowResponse.header("ETag"));
        assertNotEquals(fromJson.valuesVersion(), fromArrow.valuesVersion(), "one URL, two representations");
        arrowResponse.then().header("Vary", equalTo(MeshResource.VARY))
                .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
        assertEquals(variable, fromJson.variable());
        assertEquals(1, fromJson.timeIndex());
        assertEquals("0", fromJson.meshId());
        assertTrue(fromJson.values().contains(null), "values outside the variable's domain are missing (FM-5)");
        // gzip when asked, for both
        for (String type : List.of("application/json", ARROW)) {
            as(Caller.BOB, false).accept(type).header("Accept-Encoding", "gzip").get(path).then().statusCode(200)
                    .header("Content-Encoding", equalTo("gzip"));
        }
        assertReservationsReleased();
    }

    /** §2.4: a subdomain's values are the whole field's at the mesh's elements of that subdomain, none missing. */
    @Test
    public void aSubdomainIsTheWholeFieldAtItsElements() throws Exception {
        for (String[] fixture : List.of(MeshResourceTest.FV_2D_101, MeshResourceTest.FV_3D_MEMBRANE)) {
            use(fixture);
            KeyValue sim = bobsSimulation();
            DatasetInfo info = info(sim);
            CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
            int checked = 0;
            for (DatasetVariable v : info.variables()) {
                if (v.function() || v.domain() == null || !FieldValuesMapper.FIELD_KINDS.contains(v.kind())
                        || (v.kind() != VariableKind.VOLUME && v.kind() != VariableKind.MEMBRANE)) {
                    continue;
                }
                String last = Integer.toString(info.times().size() - 1);
                FieldValues whole = json(as(Caller.BOB).get(fieldValues(sim, 0, v.name(), last, null)));
                int[] elements = FieldValuesMapper.elementsOf(mesh, v.kind(), v.domain());
                List<Double> expected = new ArrayList<>();
                for (int e : elements) {
                    expected.add(whole.values().get(e));
                }
                String path = fieldValues(sim, 0, v.name(), last, v.domain());
                FieldValues sub = json(as(Caller.BOB).get(path));
                assertEquals(expected, sub.values(), fixture[1] + " " + v.name());
                assertFalse(sub.values().contains(null), "nothing is missing inside the variable's own domain");
                assertEquals(v.domain(), sub.subdomain());
                assertEquals(withoutVersion(sub), withoutVersion(arrow(Caller.BOB, path)));
                checked++;
            }
            assertTrue(checked > 0, fixture[1] + ": checked a subdomain");
        }
        assertReservationsReleased();
    }

    /**
     * For every {@code Accept} (ties, wildcards, {@code q=0}, garbage; #2407 review), the body is what its
     * {@code Content-Type} says, in the form {@code BulkRepresentations} chose, or the answer is 406.
     */
    @Test
    public void everyAcceptGetsTheBodyItsContentTypeSays() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = fieldValues(sim, 0, volumeVariable(), "0", null);
        for (String accept : BulkRepresentationsTest.HEADERS) {
            RequestSpecification spec = as(Caller.BOB, false);
            Response r = accept.isEmpty() ? spec.get(path) : spec.header("Accept", accept).get(path);
            BulkRepresentations.Form form = BulkRepresentations.choose(accept);
            String what = "Accept: " + accept;
            if (form == null) {
                assertEquals(406, r.statusCode(), what);
                continue;
            }
            assertEquals(200, r.statusCode(), what);
            byte[] body = r.asByteArray();
            if (form == BulkRepresentations.Form.ARROW) {
                assertTrue(r.contentType().startsWith(ARROW), what + ": " + r.contentType());
                assertEquals(10_201, FieldValuesMapper.fromArrow(new ByteArrayInputStream(body)).values().size(), what);
            } else {
                assertTrue(r.contentType().startsWith("application/json"), what + ": " + r.contentType());
                assertEquals(10_201, objectMapper.readValue(body, FieldValues.class).values().size(), what);
            }
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ equivalence with RPC over HTTP (§7.3 D15)

    static Stream<String> fixtures() {
        return Stream.of("FV_2D_15", "FV_2D_101", "FV_3D_MEMBRANE", "FV_3D_PARTICLES", "CHOMBO", "MOVING_BOUNDARY");
    }

    static String[] fixture(String name) {
        return switch (name) {
            case "FV_2D_15" -> MeshResourceTest.FV_2D_15;
            case "FV_2D_101" -> MeshResourceTest.FV_2D_101;
            case "FV_3D_MEMBRANE" -> MeshResourceTest.FV_3D_MEMBRANE;
            case "FV_3D_PARTICLES" -> MeshResourceTest.FV_3D_PARTICLES;
            case "CHOMBO" -> MeshResourceTest.CHOMBO;
            default -> MeshResourceTest.MOVING_BOUNDARY;
        };
    }

    /**
     * §7.3: for every field variable and stored function at the first, a middle and the last time, both
     * representations over HTTP, mapped back by the desktop's mapper ({@code toSimDataBlock} with FM-5's fill), equal
     * RPC's {@code getSimDataBlock}: stored variables at every element (Chombo: NaN where RPC has NaN from the
     * sentinel), functions inside their domain; where RPC fails, v2 does not answer 200. Not vacuous: some field
     * differs between its first and last time (so serving one time for every index fails it).
     */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void everyFieldOverHttpIsWhatRpcAnswers(String name) throws Exception {
        use(fixture(name));
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DataServerImpl rpc = rpc();
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        int last = info.times().size() - 1;
        Set<Integer> times = new LinkedHashSet<>(List.of(0, last / 2, last));
        double fill = FieldValuesMapper.fillFor(info.format());
        int compared = 0;
        int rpcFailures = 0;
        int evaluatedAsAnotherKind = 0;
        boolean someFieldChanges = false;
        for (DatasetVariable v : info.variables()) {
            if (!FieldValuesMapper.FIELD_KINDS.contains(v.kind())) {
                continue;
            }
            double[] first = null;
            for (int ti : times) {
                String what = name + " " + v.name() + " at " + ti;
                double time = info.times().get(ti);
                String path = fieldValues(sim, 0, v.name(), Integer.toString(ti), null);
                SimDataBlock expected;
                try {
                    expected = rpc.getSimDataBlock(NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, v.name(), time);
                } catch (Exception e) {
                    // §1.4: the same failures where RPC fails (the moving boundary fixture's region-size functions)
                    rpcFailures++;
                    int status = as(Caller.BOB, false).get(path).statusCode();
                    assertNotEquals(200, status, what + ": RPC fails (" + e.getMessage() + "), v2 answered 200");
                    continue;
                }
                FieldValues fromJson = json(as(Caller.BOB).accept("application/json").get(path));
                FieldValues fromArrow = arrow(Caller.BOB, path);
                assertEquals(withoutVersion(fromJson), withoutVersion(fromArrow), what + ": JSON and Arrow");
                assertEquals(time, fromJson.time(), what);
                SimDataBlock desktopBlock = FieldValuesMapper.toSimDataBlock(fromArrow, MeshResourceTest.FIXTURE_OWNER,
                        storage.fixtureId.getID(), 1L, fill);
                // the kind evaluation produced, as RPC labels the block: Chombo's constant volume-region functions
                // (KFlux_nm_cyt = 1.0) are evaluated over every volume element, so they are volume fields
                assertEquals(expected.getVariableType(), desktopBlock.getVariableType(), what + ": the block's type");
                assertEquals(DatasetVariableMapper.kindOf(expected.getVariableType()), fromJson.kind(), what + ": kind");
                if (fromJson.kind() != v.kind()) {
                    evaluatedAsAnotherKind++;
                }
                double[] desktop = desktopBlock.getData();
                BitSet outside = v.function() ? FieldValuesMapper.outsideDomain(mesh, fromJson.kind(), v.domain()) : new BitSet();
                String difference = difference(expected.getData(), desktop, outside);
                assertEquals(null, difference, what);
                if (first == null) {
                    first = desktop;
                } else if (difference(first, desktop, new BitSet()) != null) {
                    someFieldChanges = true;
                }
                compared++;
            }
        }
        assertTrue(compared > 0, name + ": compared some fields");
        assertTrue(someFieldChanges, name + ": some field changes over time, so a wrong time index would be caught");
        if (name.equals("MOVING_BOUNDARY")) {
            assertTrue(rpcFailures > 0, "the moving boundary fixture's region-size functions fail on RPC (§1.4)");
        }
        if (name.equals("CHOMBO")) {
            // not vacuous: KFlux_nm_cyt and KFlux_nm_nuc, declared volume-region, at three times
            assertEquals(6, evaluatedAsAnotherKind, "Chombo's constant volume-region functions are served as volume fields");
        }
        assertReservationsReleased();
    }

    /**
     * FM-20: a stored point variable (the moving boundary point object's position, posX and posY) is served as its one
     * value at each saved time: both representations equal, {@code kind: point}, and mapped back by the desktop
     * ({@code toSimDataBlock}) RPC's {@code getSimDataBlock} block exactly (its type, {@code Point_VariableType}, and the
     * value's bits). Not vacuous: the values change over time, and serving the last time for the first fails the
     * comparison (negative control). An explicit {@code If-None-Match} revalidates (the version {@code readPoint} issues
     * is the one {@code valuesVersion} computes); a subdomain is {@code 400 invalid-value}.
     */
    @Test
    public void pointVariablesAreTheirOneValueAsRpcAnswersThem() throws Exception {
        use(MeshResourceTest.MOVING_BOUNDARY_POINT);
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DataServerImpl rpc = rpc();
        double fill = FieldValuesMapper.fillFor(info.format());
        List<String> points = info.variables().stream().filter(FieldValuesMapper::isStoredPoint)
                .map(DatasetVariable::name).sorted().toList();
        assertEquals(List.of("posX", "posY"), points, "the fixture's point variables");
        int last = info.times().size() - 1;
        for (String v : points) {
            double[] served = new double[last + 1];
            for (int ti = 0; ti <= last; ti++) {
                String what = v + " at " + ti;
                double time = info.times().get(ti);
                String path = fieldValues(sim, 0, v, Integer.toString(ti), null);
                SimDataBlock expected = rpc.getSimDataBlock(NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, v, time);
                assertEquals(VariableType.POINT_VARIABLE, expected.getVariableType(), what + ": RPC's block");
                Response response = as(Caller.BOB).accept("application/json").get(path);
                FieldValues fromJson = json(response);
                FieldValues fromArrow = arrow(Caller.BOB, path);
                assertEquals(withoutVersion(fromJson), withoutVersion(fromArrow), what + ": JSON and Arrow");
                assertEquals(VariableKind.POINT, fromJson.kind(), what);
                assertEquals(1, fromJson.values().size(), what);
                assertEquals(time, fromJson.time(), what);
                SimDataBlock desktop = FieldValuesMapper.toSimDataBlock(fromArrow, MeshResourceTest.FIXTURE_OWNER,
                        storage.fixtureId.getID(), 1L, fill);
                assertEquals(expected.getVariableType(), desktop.getVariableType(), what + ": the block's type");
                assertEquals(null, difference(expected.getData(), desktop.getData(), new BitSet()), what);
                served[ti] = desktop.getData()[0];
                as(Caller.BOB).accept("application/json").header("If-None-Match", response.getHeader("ETag"))
                        .get(path).then().statusCode(304);
            }
            double[] first = rpc.getSimDataBlock(NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, v,
                    info.times().get(0)).getData();
            assertNotEquals(null, difference(first, new double[]{served[last]}, new BitSet()),
                    v + ": the last time served for the first is caught");
        }
        Response r = as(Caller.BOB).get(fieldValues(sim, 0, "posX", "0", "subdomain1"));
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, FieldValuesMapper.SUBDOMAIN_PARAM, FieldError.INVALID_VALUE);
        // the POST query path reads it the same way (the same answer as the GET's)
        FieldValues posted = objectMapper.readValue(as(Caller.BOB).contentType("application/json").accept("application/json")
                .body(objectMapper.writeValueAsString(new org.vcell.api.dto.data.FieldValuesQuery("posX", last, null, List.of())))
                .post("/api/v2/data/simulations/" + sim + "/jobs/0/field-values/query").then().statusCode(200)
                .extract().asString(), FieldValues.class);
        assertEquals(withoutVersion(json(as(Caller.BOB).accept("application/json")
                .get(fieldValues(sim, 0, "posX", Integer.toString(last), null)))), withoutVersion(posted), "POST query");
        assertReservationsReleased();
    }

    /**
     * CD-14 (2), lead architect 2026-12-10: outside its domain a Chombo function's value is missing (null in JSON, a
     * cleared validity bit in Arrow), as on finite volume, never "NaN". Negative control: before the change the same
     * reads sent "NaN" there (DSI evaluates the function with NaN for its arguments' sentinel), so this test failed;
     * and the values that are present still equal RPC's (the equivalence test above).
     */
    @Test
    public void aChomboFunctionIsMissingOutsideItsDomainNotNaN() throws Exception {
        use(fixture("CHOMBO"));
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        int last = info.times().size() - 1;
        int functions = 0;
        int missingSeen = 0;
        for (DatasetVariable v : info.variables()) {
            if (!v.function() || !FieldValuesMapper.FIELD_KINDS.contains(v.kind())) {
                continue;
            }
            String path = fieldValues(sim, 0, v.name(), Integer.toString(last), null);
            Response r = as(Caller.BOB).accept("application/json").get(path);
            if (r.statusCode() != 200) {
                continue;   // a function RPC cannot evaluate either (the equivalence test checks those)
            }
            functions++;
            FieldValues fromJson = json(r);
            FieldValues fromArrow = arrow(Caller.BOB, path);
            assertEquals(withoutVersion(fromJson), withoutVersion(fromArrow), v.name() + ": JSON and Arrow");
            for (Double value : fromJson.values()) {
                if (value == null) {
                    missingSeen++;
                } else {
                    assertFalse(value.isNaN(), v.name() + ": a Chombo function sends no NaN; missing is null");
                }
            }
        }
        assertTrue(functions > 0, "the Chombo fixture has functions with field values");
        assertTrue(missingSeen > 0, "not vacuous: some Chombo function has values outside its domain");
        assertReservationsReleased();
    }

    /**
     * Null when {@code actual} equals {@code expected} at every element not in {@code skip}, bit for bit (any NaN equal
     * to any NaN: RPC and the desktop fill both use {@code Double.NaN}); else the first difference.
     */
    static String difference(double[] expected, double[] actual, BitSet skip) {
        if (expected.length != actual.length) {
            return "length " + actual.length + " vs RPC " + expected.length;
        }
        for (int i = 0; i < expected.length; i++) {
            if (!skip.get(i) && Double.doubleToLongBits(expected[i]) != Double.doubleToLongBits(actual[i])) {
                return "element " + i + ": " + actual[i] + " vs RPC " + expected[i];
            }
        }
        return null;
    }

    /** Negative control of the comparison: serving the last time for every index differs from RPC's first time. */
    @Test
    public void theComparisonCatchesTheWrongTime() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String variable = volumeVariable();
        int last = info.times().size() - 1;
        FieldValues lastValues = arrow(Caller.BOB, fieldValues(sim, 0, variable, Integer.toString(last), null));
        double[] served = FieldValuesMapper.toSimDataBlock(lastValues, MeshResourceTest.FIXTURE_OWNER,
                storage.fixtureId.getID(), 1L, 0.0).getData();
        double[] rpcFirst = rpc().getSimDataBlock(NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, variable,
                info.times().get(0)).getData();
        assertNotEquals(null, difference(rpcFirst, served, new BitSet()));
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ errors (§2.6)

    @Test
    public void malformedQueriesAre400WithoutTouchingStorage() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = volumeVariable();
        Object[][] cases = {
                {fieldValues(sim, 0, null, "0", null), FieldValuesMapper.VARIABLE_PARAM, FieldError.REQUIRED},
                {fieldValues(sim, 0, "", "0", null), FieldValuesMapper.VARIABLE_PARAM, FieldError.REQUIRED},
                {fieldValues(sim, 0, v, null, null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.REQUIRED},
                {fieldValues(sim, 0, v, "first", null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {fieldValues(sim, 0, v, "0.5", null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {fieldValues(sim, 0, v, "0", ""), FieldValuesMapper.SUBDOMAIN_PARAM, FieldError.INVALID_VALUE},
                {fieldValues("abc", 0, v, "0", null), "simulationId", FieldError.INVALID_ID},
                {fieldValues(sim, "-1", v, "0", null), "jobIndex", FieldError.INVALID_ID},
                // a single-valued parameter sent twice is ambiguous, even with the same value
                {fieldValues(sim, 0, v, "0", null) + "&variable=other", FieldValuesMapper.VARIABLE_PARAM, FieldError.INVALID_VALUE},
                {fieldValues(sim, 0, v, "0", null) + "&variable=" + v, FieldValuesMapper.VARIABLE_PARAM, FieldError.INVALID_VALUE},
                {fieldValues(sim, 0, v, "0", null) + "&timeIndex=1", FieldValuesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {fieldValues(sim, 0, v, "0", "a") + "&subdomain=b", FieldValuesMapper.SUBDOMAIN_PARAM, FieldError.INVALID_VALUE},
        };
        for (Object[] c : cases) {
            Response r = as(Caller.BOB).get((String) c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, (String) c[1], (String) c[2]);
        }
        assertEquals(0, storage.touched.get(), "a malformed request never touches storage");
    }

    @Test
    public void requestsTheDatasetCannotAnswerAre400() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable volume = info.variables().stream()
                .filter(x -> !x.function() && x.kind() == VariableKind.VOLUME && x.domain() != null).findFirst().orElseThrow();
        String membrane = storage.real.mesh(storage.fixtureId) == null ? null
                : cbit.vcell.solvers.CartesianMeshFactory.subdomainInfo(storage.real.mesh(storage.fixtureId))
                        .getMembraneSubdomainInfos()[0].getName();
        String times = Integer.toString(info.times().size());
        Object[][] cases = {
                {fieldValues(sim, 0, volume.name(), times, null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE},
                {fieldValues(sim, 0, volume.name(), "-1", null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE},
                {fieldValues(sim, 0, "no_such_variable", "0", null), FieldValuesMapper.VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME},
                {fieldValues(sim, 0, volume.name(), "0", "no_such_subdomain"), FieldValuesMapper.SUBDOMAIN_PARAM, FieldValuesMapper.UNKNOWN_NAME},
                {fieldValues(sim, 0, volume.name(), "0", membrane), FieldValuesMapper.SUBDOMAIN_PARAM, FieldValuesMapper.WRONG_DOMAIN},
        };
        for (Object[] c : cases) {
            Response r = as(Caller.BOB).get((String) c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, (String) c[1], (String) c[2]);
        }
        assertEquals(0, storage.fieldReads.get(), "refused before any block is read");
        // a contour variable: no field values here (§2.6); a post-processing variable is served since VD-5
        // (docs/api-v2-3d-viewer-data-design.md §4 E1, ViewerDataResourceTest), but never with a subdomain
        storage.metadataEdit = m -> {
            DataIdentifier[] ids = java.util.Arrays.copyOf(m.identifiers, m.identifiers.length + 2);
            ids[ids.length - 2] = new DataIdentifier("contour1", VariableType.CONTOUR, null, false, "contour1");
            ids[ids.length - 1] = new DataIdentifier("projectionZ", VariableType.POSTPROCESSING, null, false, "projectionZ");
            return new DatasetStorage.StoredMetadata(m.format, m.times, ids, m.functions, m.particles, m.nfsimMolecularConfigurations);
        };
        store.clearCachesForTesting();
        Response contour = as(Caller.BOB).get(fieldValues(sim, 0, "contour1", "0", null));
        assertProblem(contour, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(contour, FieldValuesMapper.VARIABLE_PARAM, FieldValuesMapper.UNSUPPORTED_VARIABLE);
        Response post = as(Caller.BOB).get(fieldValues(sim, 0, "projectionZ", "0", "cyt"));
        assertProblem(post, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(post, FieldValuesMapper.SUBDOMAIN_PARAM, FieldError.INVALID_VALUE);
        // non-spatial results
        store.setStorageForTesting(new DatasetInfoResourceTest.FixedStorage());
        store.clearCachesForTesting();
        Response nonSpatial = as(Caller.BOB).get(fieldValues(sim, 0, "A", "0", null));
        assertProblem(nonSpatial, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(nonSpatial, FieldValuesMapper.VARIABLE_PARAM, FieldValuesMapper.NOT_SPATIAL);
        assertReservationsReleased();
    }

    @Test
    public void noJobRowIsNoResultsWithoutTouchingStorage() throws Exception {
        Doc doc = bioModel(NAGIOS);
        store.setStorageForTesting(new SimulationDataStoreTest.UntouchableStorage());
        assertProblem(as(Caller.BOB).get(fieldValues(doc.simKey(), 0, "C", "0", null)), 404, ProblemType.NO_RESULTS);
    }

    @Test
    public void anUnacceptableTypeIs406() throws Exception {
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).accept("text/csv").get(fieldValues(sim, 0, volumeVariable(), "0", null)).then().statusCode(406)
                .contentType(org.vcell.api.dto.problem.Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.ABOUT_BLANK));
    }

    @Test
    public void anInvalidTokenIs401() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        assertProblem(given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token")
                .get(fieldValues(sim, 0, volumeVariable(), "0", null)), 401, ProblemType.NOT_AUTHENTICATED);
    }

    @Test
    public void theJsonFormOverItsCapIs413AndArrowAnswers() throws Exception {
        reservations = limits(1L << 24, 5_000L);   // 10,201 values
        KeyValue sim = bobsSimulation();
        String variable = volumeVariable();
        String path = fieldValues(sim, 0, variable, "0", null);
        Response json = as(Caller.BOB).get(path);
        assertProblem(json, 413, ProblemType.TOO_LARGE);
        assertTrue(json.path("detail").toString().contains(ARROW), "names the Arrow media type");
        as(Caller.BOB, false).accept(ARROW).get(path).then().statusCode(200).contentType(ARROW);
        assertEquals(1, storage.fieldReads.get(), "the JSON refusal read no block; Arrow read it once");
        assertReservationsReleased();
    }

    /** §7.2: a field over {@code field-max-values} is 413 for either form, checked without reading the block. */
    @Test
    public void aFieldOverTheLimitIs413WithoutReadingTheBlock() throws Exception {
        reservations = limits(10_000L, 100_000L);   // 10,201 values
        KeyValue sim = bobsSimulation();
        storage.refuseFieldReads = true;
        for (String type : List.of("application/json", ARROW)) {
            Response r = as(Caller.BOB).accept(type).get(fieldValues(sim, 0, volumeVariable(), "0", null));
            assertProblem(r, 413, ProblemType.TOO_LARGE);
        }
        assertEquals(0, storage.fieldReads.get(), "no block was read");
        assertReservationsReleased();
    }

    @Test
    public void aStalledStorageIs503WithRetryAfter() throws Exception {
        KeyValue sim = bobsSimulation();
        String variable = volumeVariable();
        CountDownLatch storageAnswers = new CountDownLatch(1);
        DataStorageWorkers one = new DataStorageWorkers(1, 1, Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(one);
        store.setStorageForTesting(new SimulationDataStoreTest.StalledStorage(storageAnswers));
        try {
            Response timedOut = as(Caller.BOB).get(fieldValues(sim, 0, variable, "0", null));
            assertProblem(timedOut, 503, ProblemType.SERVICE_UNAVAILABLE);
            timedOut.then().header("Retry-After", equalTo("30"));
        } finally {
            storageAnswers.countDown();
            store.setWorkersForTesting(previousWorkers);
            one.close();
        }
        assertReservationsReleased();
    }

    /** §4.3: no byte reservation free is 503 at once, with the field reads' Retry-After; free again afterwards. */
    @Test
    public void noReservationFreeIs503() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = fieldValues(sim, 0, volumeVariable(), "0", null);
        ByteReservations.Reservation others = reservations.open("other reads");
        others.resize(reservations.capacity() - 1024);
        try {
            for (String type : List.of("application/json", ARROW)) {
                Response r = as(Caller.BOB).accept(type).get(path);
                assertProblem(r, 503, ProblemType.SERVICE_UNAVAILABLE);
                r.then().header("Retry-After", equalTo(Integer.toString(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS)));
            }
            assertEquals(reservations.capacity() - 1024, reservations.reservedBytes(), "the refused reads hold nothing");
        } finally {
            others.close();
        }
        as(Caller.BOB).get(path).then().statusCode(200);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ ETag revalidation (§5.2, DM-13)

    /** §7.2: {@code 304} per representation (and per subdomain), without reading a block or reserving memory. */
    @Test
    public void eachRepresentationAnswers304ForItsETagWithoutReadingABlock() throws Exception {
        KeyValue sim = bobsSimulation();
        String variable = volumeVariable();
        String domain = info(sim).variables().stream().filter(x -> x.name().equals(variable)).findFirst().orElseThrow().domain();
        for (String subdomain : java.util.Arrays.asList(null, domain)) {
            String path = fieldValues(sim, 0, variable, "1", subdomain);
            for (String type : List.of("application/json", ARROW)) {
                String etag = as(Caller.BOB, false).accept(type).get(path).then().statusCode(200).extract().header("ETag");
                int reads = storage.fieldReads.get();
                as(Caller.BOB).accept(type).header("If-None-Match", etag).get(path).then().statusCode(304)
                        .header("ETag", equalTo(etag)).header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                        .header("Vary", equalTo(MeshResource.VARY)).body(emptyString());
                // several tags in one header, as a cache holding both forms sends
                as(Caller.BOB).accept(type).header("If-None-Match", "\"other\", " + etag).get(path).then().statusCode(304);
                assertEquals(reads, storage.fieldReads.get(), path + " " + type + ": a 304 reads no block");
                // the other representation does not match this ETag
                String other = type.equals(ARROW) ? "application/json" : ARROW;
                as(Caller.BOB, false).accept(other).header("If-None-Match", etag).get(path).then().statusCode(200);
                // nor another time
                as(Caller.BOB, false).accept(type).header("If-None-Match", etag)
                        .get(fieldValues(sim, 0, variable, "0", subdomain)).then().statusCode(200);
            }
        }
        assertReservationsReleased();
    }

    /** {@code If-None-Match: *} matches only a field that exists: it takes the read path. */
    @Test
    public void ifNoneMatchStarMatchesOnlyAnExistingField() throws Exception {
        KeyValue sim = bobsSimulation();
        String variable = volumeVariable();
        for (String type : List.of("application/json", ARROW)) {
            as(Caller.BOB).accept(type).header("If-None-Match", "*").get(fieldValues(sim, 0, variable, "0", null))
                    .then().statusCode(304).header("ETag", org.hamcrest.Matchers.notNullValue());
        }
        assertReservationsReleased();
        Response time = as(Caller.BOB).header("If-None-Match", "*").get(fieldValues(sim, 0, variable, "999", null));
        assertProblem(time, 400, ProblemType.VALIDATION_FAILED);
        Response name = as(Caller.BOB).header("If-None-Match", "*").get(fieldValues(sim, 0, "nothing", "0", null));
        assertProblem(name, 400, ProblemType.VALIDATION_FAILED);
        Response sub = as(Caller.BOB).header("If-None-Match", "*").get(fieldValues(sim, 0, variable, "0", "nowhere"));
        assertProblem(sub, 400, ProblemType.VALIDATION_FAILED);
        store.setStorageForTesting(new DatasetInfoResourceTest.FixedStorage());
        store.clearCachesForTesting();
        assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(fieldValues(sim, 0, "A", "0", null)), 400,
                ProblemType.VALIDATION_FAILED);
        assertReservationsReleased();
    }

    /** An ETag issued while a field was served does not revalidate once it is not (the served checks run first). */
    @Test
    public void anEarlierETagDoesNotRevalidateAFieldNoLongerServed() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = fieldValues(sim, 0, volumeVariable(), "0", null);
        String etag = as(Caller.BOB).get(path).then().statusCode(200).extract().header("ETag");
        storage.noSavedTimes = true;   // the same files (the same version), but info lists no saved time
        store.clearCachesForTesting();
        Response r = as(Caller.BOB).header("If-None-Match", etag).get(path);
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, FieldValuesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE);
        assertReservationsReleased();
    }

    /** §7.3 negative control: storage rewritten between two reads changes the version; the old ETag is not 304. */
    @Test
    public void theETagChangesWhenThatTimesFilesChange() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = fieldValues(sim, 0, volumeVariable(), "0", null);
        String etag = as(Caller.BOB).get(path).then().statusCode(200).extract().header("ETag");
        as(Caller.BOB).header("If-None-Match", etag).get(path).then().statusCode(304);
        File userDir = new File(storage.primary, MeshResourceTest.FIXTURE_OWNER.getName());
        int touched = 0;
        for (File f : userDir.listFiles()) {
            if (f.getName().endsWith(".sim") || f.getName().endsWith(".zip")) {
                assertTrue(f.setLastModified(f.lastModified() + 10_000));
                touched++;
            }
        }
        assertTrue(touched > 0, "the fixture has data files");
        Response r = as(Caller.BOB).header("If-None-Match", etag).get(path);
        r.then().statusCode(200);
        assertNotEquals(etag, r.header("ETag"));
        assertReservationsReleased();
    }

    @Test
    public void revalidationRunsTheAccessCheck() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PRIVATE);
        String path = fieldValues(sim, 0, volumeVariable(), "0", null);
        String etag = as(Caller.ALICE).get(path).then().statusCode(200).extract().header("ETag");
        assertProblem(as(Caller.BOB).header("If-None-Match", etag).get(path), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(path), 404, ProblemType.NOT_FOUND);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ memory (§4.3; build plan row 6)

    /**
     * A client that leaves while its field is read (a slow storage) has already ended its response; the read's
     * reservation must still be released at once, not at the write deadline (#2407 review, risk 2; row 6).
     */
    @Test
    public void aClientGoneDuringTheReadDoesNotKeepItsReservation() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);   // anonymous: no token on the socket
        String path = fieldValues(sim, 0, volumeVariable(), "0", null);
        for (String type : List.of("application/json", ARROW)) {
            store.clearCachesForTesting();
            CountDownLatch gate = new CountDownLatch(1);
            MeshResourceTest.FixtureStorage s = install(MeshResourceTest.FV_2D_101);
            storage = s;
            store.setStorageForTesting(s);
            s.meshGate = gate;
            try (java.net.Socket socket = new java.net.Socket("localhost", testPort)) {
                socket.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nAccept: " + type + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                assertTrue(s.meshWaiting.await(10, java.util.concurrent.TimeUnit.SECONDS), "the read reached storage");
            }   // the client leaves
            Thread.sleep(500);   // the server sees the connection close
            s.meshGate = null;
            gate.countDown();    // storage answers; the read reserves the field's memory
            assertReservationsReleased();
            assertTrue(s.fieldReads.get() <= 1, type + ": the field was read at most once");
        }
    }
}
