package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import cbit.vcell.simdata.DataOperationResults;
import cbit.vcell.simdata.DataServerImpl;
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
import org.opentest4j.AssertionFailedError;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.PostProcessingImage;
import org.vcell.api.dto.data.PostProcessingImageValues;
import org.vcell.api.dto.data.PostProcessingInfo;
import org.vcell.api.dto.data.PostProcessingStatistic;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.PostProcessingMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of the post-processing endpoints (docs/api-v2-exports-postprocessing-design.md §5, §8 step 6; RPC
 * D18 {@code doDataOperation}): P1 the catalogue, P2 an image, P3 the time series. Every answer is mapped back to the
 * class the desktop holds and compared, bit for bit, with what RPC ({@code DataServerImpl.doDataOperation}, over a
 * separate copy of the files) answers, on the repository's fixtures with post-processing results; the access matrix;
 * {@code ETag} revalidation; the problems; the caps; storage left byte-identical. JSON responses are validated against
 * tools/openapi.yaml; Arrow ones are read back through the mapper.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class PostProcessingResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";
    static final User FIXTURE_OWNER = MeshResourceTest.FIXTURE_OWNER;
    static final String ARROW = ArrowStream.MEDIA_TYPE;

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");

    /** A fixture: its directory, simulation key and job; each has post-processing results. */
    record Fixture(String name, Path dir, String key, int job) {
        @Override
        public String toString() {
            return name;
        }
    }

    static final Fixture FV3D = new Fixture("fv3d_1003 (images and statistics)",
            CORE.resolve("cbit/vcell/simdata/fields/fv3d_1003"), "1003", 0);
    static final Fixture FRAP = new Fixture("MembraneFrap3D", CORE.resolve("simdata/MembraneFrap3D"), "956955326", 0);
    static final Fixture SCAN_0 = new Fixture("scan_1002 job 0", CORE.resolve("cbit/vcell/simdata/fields/scan_1002"), "1002", 0);
    /** A Chombo run that wrote a post-processing file: statistics only (Chombo runs can, so P1 serves them). */
    static final Fixture CHOMBO = new Fixture("Chombo 104116603 (statistics only)",
            Paths.get(ViewerDataResourceTest.CHOMBO[0]), ViewerDataResourceTest.CHOMBO[1], 0);
    static final Fixture SCAN_1 = new Fixture("scan_1002 job 1", CORE.resolve("cbit/vcell/simdata/fields/scan_1002"), "1002", 1);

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
    private ViewerDataResourceTest.ViewerStorage storage;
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
        root = Files.createTempDirectory("post-processing-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        store.setPostProcessingLimitsForTesting(null, null, null);
        storage = install(FV3D, false);
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.setPostProcessingLimitsForTesting(null, null, null);
        store.clearCachesForTesting();
        cleanupData();
        ViewerDataStorageTest.readOnly(root, false);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    private void cleanupData() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ fixtures

    /**
     * The fixture under {@code root/<n>/primary/schaff}, read-only, answered for every dataset; RPC reads a copy of its
     * own. Without {@code postProcessing}, the run's post-processing file is removed from both.
     */
    private ViewerDataResourceTest.ViewerStorage install(Fixture fixture, boolean withoutPostProcessing) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = ViewerDataStorageTest.install(fixture.dir(), fixture.key(), base);
        ViewerDataResourceTest.ViewerStorage s = new ViewerDataResourceTest.ViewerStorage(primary.toFile(), fixture.key(),
                fixture.job());
        s.rpcPrimary = ViewerDataStorageTest.install(fixture.dir(), fixture.key(), base.resolve("rpc")).toFile();
        if (withoutPostProcessing) {
            for (Path p : List.of(primary, s.rpcPrimary.toPath())) {
                Files.delete(p.resolve(ViewerDataStorageTest.OWNER.getName())
                        .resolve("SimID_" + fixture.key() + "_" + fixture.job() + "_.hdf5"));
            }
        }
        s.before = ViewerDataStorageTest.tree(primary);
        ViewerDataStorageTest.readOnly(primary, true);
        return s;
    }

    private void use(ViewerDataResourceTest.ViewerStorage s) {
        storage = s;
        store.setStorageForTesting(s);
        store.clearCachesForTesting();
    }

    // ------------------------------------------------------------------ callers and documents

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    private RequestSpecification as(Caller caller) throws Exception {
        return as(caller, true);
    }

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
        model.setName("PostProcessingModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
    }

    private KeyValue simulation(DatasetInfoResourceTest.Reach reach) throws Exception {
        boolean own = reach == DatasetInfoResourceTest.Reach.OWN_PRIVATE || reach == DatasetInfoResourceTest.Reach.OWN_UNLINKED;
        Doc doc = bioModel(own ? NAGIOS : OTHER_OWNER);
        switch (reach) {
            case OWN_UNLINKED -> {
                try (var con = agroalConnectionFactory.getConnection(new Object());
                     var ps = con.prepareStatement("DELETE FROM vc_biomodelsim WHERE simRef = ?")) {
                    ps.setLong(1, Long.parseLong(doc.simKey().toString()));
                    ps.executeUpdate();
                    con.commit();
                }
            }
            case OTHER_SHARED_WITH_BOB -> databaseServer().groupAddUser(doc.owner(), VersionableType.BioModelMetaData,
                    doc.docKey(), NAGIOS.getName(), false);
            case OTHER_PUBLIC -> databaseServer().groupSetPublic(doc.owner(), VersionableType.BioModelMetaData, doc.docKey());
            case OTHER_PARENT_OF_PUBLIC_CHILD, OTHER_PARENT_OF_CROSS_OWNER_PUBLIC_CHILD -> {
                Doc child = bioModel(reach == DatasetInfoResourceTest.Reach.OTHER_PARENT_OF_PUBLIC_CHILD ? OTHER_OWNER : NAGIOS);
                databaseServer().groupSetPublic(child.owner(), VersionableType.BioModelMetaData, child.docKey());
                try (var con = agroalConnectionFactory.getConnection(new Object());
                     var ps = con.prepareStatement("UPDATE vc_simulation SET parentSimRef = ? WHERE id = ?")) {
                    ps.setLong(1, Long.parseLong(doc.simKey().toString()));
                    ps.setLong(2, Long.parseLong(child.simKey().toString()));
                    ps.executeUpdate();
                    con.commit();
                }
            }
            default -> { }
        }
        rows.insert(doc.owner(), doc.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return doc.simKey();
    }

    private KeyValue bobsSimulation() throws Exception {
        return simulation(DatasetInfoResourceTest.Reach.OWN_PRIVATE);
    }

    static String info(Object sim) {
        return "/api/v2/data/simulations/" + sim + "/jobs/0/post-processing";
    }

    static String image(Object sim, String variable, Object timeIndex) {
        return info(sim) + "/images/" + variable + (timeIndex == null ? "" : "?timeIndex=" + timeIndex);
    }

    static String query(Object sim) {
        return info(sim) + "/time-series/query";
    }

    private Response post(Caller caller, String path, Object body, String accept) throws Exception {
        return as(caller, !ARROW.equals(accept)).contentType("application/json").accept(accept)
                .body(objectMapper.writeValueAsString(body)).post(path);
    }

    static void assertProblem(Response response, int status, ProblemType type) {
        DatasetInfoResourceTest.assertProblem(response, status, type);
    }

    static void assertFieldError(Response response, String field, String code) {
        response.then().body("errors[0].field", equalTo(field)).body("errors[0].code", equalTo(code));
    }

    private void assertReservationsReleased() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((reservations.reservedBytes() != 0 || reservations.openCount() != 0) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, reservations.reservedBytes(), "reserved bytes after the responses ended");
        assertEquals(0, reservations.openCount(), "open reservations after the responses ended");
    }

    private void assertStorageUnchanged(ViewerDataResourceTest.ViewerStorage s) throws Exception {
        ViewerDataStorageTest.readOnly(s.primary.toPath(), false);
        assertEquals(s.before, ViewerDataStorageTest.tree(s.primary.toPath()), "storage is byte-identical");
        ViewerDataStorageTest.readOnly(s.primary.toPath(), true);
    }

    static byte[] serialized(Object o) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(o);
        }
        return bos.toByteArray();
    }

    static double[] unboxed(List<Double> values) {
        return values.stream().mapToDouble(v -> v == null ? Double.NaN : v).toArray();
    }

    // ------------------------------------------------------------------ the access matrix

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    /** Each row against P1, P2 and P3: the same resolution as info answers each, before any storage read. */
    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        List<Response> answers = new ArrayList<>();
        answers.add(as(c).get(info(sim)));
        answers.add(as(c).accept("application/json").get(image(sim, "fluor", 0)));
        answers.add(post(c, query(sim), new PostProcessingTimeSeriesQuery(List.of("fluor"), List.of(List.of(0)), 0, 0, null),
                "application/json"));
        for (Response r : answers) {
            if (status == 404) {
                assertProblem(r, 404, ProblemType.NOT_FOUND);
            } else {
                assertEquals(200, r.statusCode(), row + ": " + r.asString());
            }
        }
        if (status == 404) {
            assertEquals(0, storage.touched.get(), row + ": a refused read never touches storage");
        }
        assertReservationsReleased();
    }

    @Test
    public void anInvalidTokenIs401() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        assertProblem(given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token")
                .get(info(sim)), 401, ProblemType.NOT_AUTHENTICATED);
    }

    // ------------------------------------------------------------------ equality with RPC over HTTP

    /** By name: Quarkus copies a parameterized test's arguments, which a record cannot be. */
    static final java.util.Map<String, Fixture> FIXTURES = Stream.of(FV3D, FRAP, SCAN_0, SCAN_1, CHOMBO)
            .collect(java.util.stream.Collectors.toMap(Fixture::name, f -> f, (a, b) -> a, java.util.LinkedHashMap::new));

    static Stream<String> fixtures() {
        return FIXTURES.keySet().stream();
    }

    /**
     * P1, P2 at every image and time, and P3 over the whole window and a shifted window with step 2 (the reader fixed in
     * #2532), each mapped back to RPC's class and compared with RPC's answer: serialized bytes for the catalogue, raw
     * bits for values. Arrow is read back and compared with JSON; each {@code ETag} revalidates.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    public void answersAreWhatRpcAnswers(String name) throws Exception {
        Fixture fixture = FIXTURES.get(name);
        use(install(fixture, false));
        KeyValue sim = bobsSimulation();
        DataServerImpl rpc = storage.rpc();
        try {
            // the dataset's info says it has post-processing results
            DatasetInfo datasetInfo = objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200).extract().asString(), DatasetInfo.class);
            assertTrue(datasetInfo.outputs().postProcessing(), fixture + ": info.outputs.postProcessing");

            // P1
            Response p1 = as(Caller.BOB).get(info(sim));
            p1.then().statusCode(200).header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
            PostProcessingInfo dto = objectMapper.readValue(p1.asString(), PostProcessingInfo.class);
            assertEquals("\"" + dto.postProcessingVersion() + "\"", p1.header("ETag"));
            DataOperationResults.DataProcessingOutputInfo expected = (DataOperationResults.DataProcessingOutputInfo)
                    ViewerDataStorageTest.overRpc(rpc.doDataOperation(FIXTURE_OWNER,
                            new DataOperation.DataProcessingOutputInfoOP(storage.fixtureId, true, null)));
            assertArrayEquals(serialized(expected),
                    serialized(PostProcessingMapper.toInfo(dto, storage.fixtureId, null)), fixture + ": P1 is RPC's info");
            as(Caller.BOB).header("If-None-Match", p1.header("ETag")).get(info(sim)).then().statusCode(304)
                    .header("ETag", equalTo(p1.header("ETag")));

            double[] times = expected.getVariableTimePoints();
            assertFalse(dto.statistics().isEmpty() && dto.images().isEmpty(), fixture + ": has post-processing variables");

            // P2
            for (PostProcessingImage im : dto.images()) {
                for (int t = 0; t < times.length; t++) {
                    DataOperationResults.DataProcessingOutputDataValues rpcValues =
                            (DataOperationResults.DataProcessingOutputDataValues) ViewerDataStorageTest.overRpc(
                                    rpc.doDataOperation(FIXTURE_OWNER, new DataOperation.DataProcessingOutputDataValuesOP(
                                            storage.fixtureId, im.name(), TimePointHelper.createSingleTimeTimePointHelper(times[t]),
                                            DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null)));
                    String path = image(sim, im.name(), t);
                    Response json = as(Caller.BOB).accept("application/json").get(path);
                    json.then().statusCode(200);
                    PostProcessingImageValues values = objectMapper.readValue(json.asString(), PostProcessingImageValues.class);
                    assertEquals(Double.doubleToRawLongBits(times[t]), Double.doubleToRawLongBits(values.time()));
                    ViewerDataStorageTest.assertBitIdentical(rpcValues.getDataValues()[0], unboxed(values.values()),
                            fixture + " " + im.name() + " t" + t + " JSON");
                    Response arrow = as(Caller.BOB, false).accept(ARROW).get(path);
                    arrow.then().statusCode(200);
                    PostProcessingImageValues fromArrow =
                            PostProcessingMapper.imageValuesFromArrow(new ByteArrayInputStream(arrow.asByteArray()));
                    ViewerDataStorageTest.assertBitIdentical(rpcValues.getDataValues()[0], unboxed(fromArrow.values()),
                            fixture + " " + im.name() + " t" + t + " Arrow");
                    assertNotEquals(json.header("ETag"), arrow.header("ETag"), "the representations have their own versions");
                    as(Caller.BOB).accept("application/json").header("If-None-Match", json.header("ETag")).get(path)
                            .then().statusCode(304);
                }
            }

            // P3: every image, its first, middle and last pixel; the whole window, then a shifted one with step 2
            if (!dto.images().isEmpty()) {
                List<String> variables = dto.images().stream().map(PostProcessingImage::name).toList();
                List<List<Integer>> indices = dto.images().stream().map(im -> {
                    int n = (int) PostProcessingMapper.pixelCount(im);
                    return List.of(0, n / 2, n - 1);
                }).toList();
                List<PostProcessingTimeSeriesQuery> queries = new ArrayList<>();
                queries.add(new PostProcessingTimeSeriesQuery(variables, indices, 0, times.length - 1, null));
                if (times.length >= 3) {
                    queries.add(new PostProcessingTimeSeriesQuery(variables, indices, 1, times.length - 1, 2));
                }
                for (PostProcessingTimeSeriesQuery q : queries) {
                    String what = fixture + " P3 " + q.fromTimeIndex() + ".." + q.toTimeIndex() + " step " + q.step();
                    DataOperationResults.DataProcessingOutputTimeSeriesValues rpcTs =
                            (DataOperationResults.DataProcessingOutputTimeSeriesValues) ViewerDataStorageTest.overRpc(
                                    rpc.doDataOperation(FIXTURE_OWNER, new DataOperation.DataProcessingOutputTimeSeriesOP(
                                            storage.fixtureId, PostProcessingMapper.toJobSpec(q, dto.times()), null, times)));
                    TSJobResultsNoStats rpcResults = (TSJobResultsNoStats) rpcTs.getTimeSeriesJobResults();
                    Response json = post(Caller.BOB, query(sim), q, "application/json");
                    json.then().statusCode(200);
                    PostProcessingTimeSeries ts = objectMapper.readValue(json.asString(), PostProcessingTimeSeries.class);
                    assertEquals(IntStream.of(PostProcessingMapper.timeIndexes(q)).boxed().toList(), ts.timeIndexes(), what);
                    String[] vars = variables.toArray(new String[0]);
                    int[][] idx = indices.stream().map(l -> l.stream().mapToInt(Integer::intValue).toArray()).toArray(int[][]::new);
                    TSJobResultsNoStats actual = PostProcessingMapper.toResults(ts, vars, idx);
                    assertResultsBitIdentical(rpcResults, actual, what + " JSON");
                    Response arrow = post(Caller.BOB, query(sim), q, ARROW);
                    arrow.then().statusCode(200);
                    PostProcessingTimeSeries fromArrow =
                            PostProcessingMapper.timeSeriesFromArrow(new ByteArrayInputStream(arrow.asByteArray()));
                    assertResultsBitIdentical(rpcResults, PostProcessingMapper.toResults(fromArrow, vars, idx), what + " Arrow");
                }
            }
        } finally {
            storage.restoreRpcPrimary();
        }
        assertStorageUnchanged(storage);
        assertReservationsReleased();
    }

    static void assertResultsBitIdentical(TSJobResultsNoStats expected, TSJobResultsNoStats actual, String what) {
        assertArrayEquals(expected.getVariableNames(), actual.getVariableNames(), what + ": variables");
        assertEquals(expected.getIndices().length, actual.getIndices().length, what + ": index lists");
        for (int v = 0; v < expected.getIndices().length; v++) {
            assertArrayEquals(expected.getIndices()[v], actual.getIndices()[v], what + ": indices of " + v);
        }
        ViewerDataStorageTest.assertBitIdentical(expected.getTimes(), actual.getTimes(), what + ": times");
        for (String variable : expected.getVariableNames()) {
            double[][] ev = expected.getTimesAndValuesForVariable(variable);
            double[][] av = actual.getTimesAndValuesForVariable(variable);
            assertEquals(ev.length, av.length, what + ": rows of " + variable);
            for (int r = 0; r < ev.length; r++) {
                ViewerDataStorageTest.assertBitIdentical(ev[r], av[r], what + ": " + variable + " row " + r);
            }
        }
    }

    /** The negative control: the comparison sees a value one bit off, and a time other than the one asked for. */
    @Test
    public void theComparisonDetectsADifference() throws Exception {
        KeyValue sim = bobsSimulation();
        PostProcessingInfo dto = objectMapper.readValue(as(Caller.BOB).get(info(sim)).asString(), PostProcessingInfo.class);
        PostProcessingImage im = dto.images().get(0);
        DataServerImpl rpc = storage.rpc();
        try {
            double[] t0 = ((DataOperationResults.DataProcessingOutputDataValues) rpc.doDataOperation(FIXTURE_OWNER,
                    new DataOperation.DataProcessingOutputDataValuesOP(storage.fixtureId, im.name(),
                            TimePointHelper.createSingleTimeTimePointHelper(dto.times().get(0)),
                            DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null))).getDataValues()[0];
            double[] last = unboxed(objectMapper.readValue(as(Caller.BOB).accept("application/json")
                    .get(image(sim, im.name(), dto.times().size() - 1)).asString(), PostProcessingImageValues.class).values());
            assertThrows(AssertionFailedError.class, () -> ViewerDataStorageTest.assertBitIdentical(t0, last, "t0 vs last"));
            double[] nudged = t0.clone();
            nudged[nudged.length / 2] = Math.nextUp(nudged[nudged.length / 2]);
            assertThrows(AssertionFailedError.class, () -> ViewerDataStorageTest.assertBitIdentical(t0, nudged, "one ulp"));
            DataOperationResults.DataProcessingOutputInfo expected = (DataOperationResults.DataProcessingOutputInfo)
                    rpc.doDataOperation(FIXTURE_OWNER, new DataOperation.DataProcessingOutputInfoOP(storage.fixtureId, true, null));
            List<Double> shifted = new ArrayList<>(dto.times());
            shifted.set(0, Math.nextUp(shifted.get(0)));
            PostProcessingInfo changed = new PostProcessingInfo(dto.postProcessingVersion(), shifted, dto.statistics(),
                    dto.images());
            assertFalse(java.util.Arrays.equals(serialized(expected),
                    serialized(PostProcessingMapper.toInfo(changed, storage.fixtureId, null))), "one time one ulp off");
        } finally {
            storage.restoreRpcPrimary();
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ problems

    @Test
    public void resultsWithoutPostProcessingAre400NoOutput() throws Exception {
        use(install(FV3D, true));
        KeyValue sim = bobsSimulation();
        int before = storage.touched.get();
        List<Response> answers = List.of(as(Caller.BOB).get(info(sim)),
                as(Caller.BOB).accept("application/json").get(image(sim, "fluor", 0)),
                post(Caller.BOB, query(sim), new PostProcessingTimeSeriesQuery(List.of("fluor"), List.of(List.of(0)), 0, 0, null),
                        "application/json"));
        for (Response r : answers) {
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "jobIndex", NfsimSpeciesMapper.NO_OUTPUT);
        }
        assertTrue(storage.touched.get() > before);
        assertReservationsReleased();
    }

    /**
     * The post-processing file is part of the results' version: when it appears after info was read (or goes), info is
     * read again, not answered from the cache, and the endpoints follow. Without it in the version (the negative control,
     * the cache left as it was) info would still say false.
     */
    @Test
    public void aPostProcessingFileThatAppearsChangesInfo() throws Exception {
        use(install(FV3D, true));
        KeyValue sim = bobsSimulation();
        Response before = as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0));
        assertFalse(objectMapper.readValue(before.asString(), DatasetInfo.class).outputs().postProcessing());
        assertProblem(as(Caller.BOB).get(info(sim)), 400, ProblemType.VALIDATION_FAILED);
        Path user = storage.primary.toPath().resolve(ViewerDataStorageTest.OWNER.getName());
        ViewerDataStorageTest.readOnly(storage.primary.toPath(), false);
        Files.copy(FV3D.dir().resolve("SimID_1003_0_.hdf5"), user.resolve("SimID_1003_0_.hdf5"));
        ViewerDataStorageTest.readOnly(storage.primary.toPath(), true);
        Response after = as(Caller.BOB).header("If-None-Match", before.header("ETag")).get(DatasetInfoResourceTest.info(sim, 0));
        after.then().statusCode(200);
        assertTrue(objectMapper.readValue(after.asString(), DatasetInfo.class).outputs().postProcessing());
        as(Caller.BOB).get(info(sim)).then().statusCode(200);
        assertReservationsReleased();
    }

    /**
     * Info, an image and a time series read no statistic's values: over a post-processing file whose statistics'
     * datasets are removed (names, units, times and images kept), each answers what it answers over the whole file.
     * Before, info's variable list read every statistic (one dataset per post-processing time: minutes and most of the
     * heap on a run of ~16k times, signed out too), and so did the image's and the time series' catalogue.
     * Negative control: P1, which carries the statistics' values, cannot be answered from that file.
     */
    @Test
    public void infoImagesAndTimeSeriesReadNoStatisticValues() throws Exception {
        use(install(FV3D, false));
        KeyValue sim = bobsSimulation();
        PostProcessingTimeSeriesQuery q = new PostProcessingTimeSeriesQuery(List.of("fluor"), List.of(List.of(0, 17, 1234)),
                0, 2, null);
        DatasetInfo expectedInfo = objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0))
                .then().statusCode(200).extract().asString(), DatasetInfo.class);
        PostProcessingImageValues expectedImage = objectMapper.readValue(as(Caller.BOB).accept("application/json")
                .get(image(sim, "fluor", 2)).then().statusCode(200).extract().asString(), PostProcessingImageValues.class);
        PostProcessingTimeSeries expectedSeries = objectMapper.readValue(post(Caller.BOB, query(sim), q, "application/json")
                .then().statusCode(200).extract().asString(), PostProcessingTimeSeries.class);

        // a fresh storage (its own Cachetable: a cached SimulationData keeps its variable list), the stripped file in
        // place before its first read
        use(install(FV3D, false));
        Path user = storage.primary.toPath().resolve(ViewerDataStorageTest.OWNER.getName());
        ViewerDataStorageTest.readOnly(storage.primary.toPath(), false);
        Files.copy(CORE.resolve("cbit/vcell/simdata/fv3d_1003_postprocessing_without_statistic_values.hdf5"),
                user.resolve("SimID_1003_0_.hdf5"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        ViewerDataStorageTest.readOnly(storage.primary.toPath(), true);
        assertEquals(0, storage.touched.get(), "nothing read from the new storage yet");

        DatasetInfo actualInfo = objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0))
                .then().statusCode(200).extract().asString(), DatasetInfo.class);
        assertEquals(expectedInfo.variables(), actualInfo.variables());
        assertEquals(expectedInfo.outputs(), actualInfo.outputs());
        assertTrue(actualInfo.variables().stream().anyMatch(v -> v.name().equals("fluor")), "the image is listed");
        PostProcessingImageValues actualImage = objectMapper.readValue(as(Caller.BOB).accept("application/json")
                .get(image(sim, "fluor", 2)).then().statusCode(200).extract().asString(), PostProcessingImageValues.class);
        assertEquals(expectedImage.time(), actualImage.time());
        assertEquals(expectedImage.values(), actualImage.values());
        PostProcessingTimeSeries actualSeries = objectMapper.readValue(post(Caller.BOB, query(sim), q, "application/json")
                .then().statusCode(200).extract().asString(), PostProcessingTimeSeries.class);
        assertEquals(expectedSeries, actualSeries);

        // negative control: the statistics' values are not there to read
        Response p1 = as(Caller.BOB, false).get(info(sim));
        assertTrue(p1.statusCode() >= 500, "P1 over a file without statistics' values: " + p1.statusCode() + " " + p1.asString());
        assertReservationsReleased();
    }

    /**
     * Results that never write a post-processing file (moving boundary; also FEniCSx and spatial Smoldyn): info
     * says so, and every endpoint answers the typed {@code 400 no-output}, never a 500. RPC answers no info for them (null,
     * or once the missing-file fix lands, a "no post-processing output" DataAccessException for values).
     */
    @ParameterizedTest
    @MethodSource("org.vcell.restq.v2.data.PostProcessingResourceTest#withoutPostProcessingFixtures")
    public void resultsThatNeverWritePostProcessingAre400NoOutput(String name) throws Exception {
        String[] fixture = ViewerDataResourceTest.MOVING_BOUNDARY;
        use(install(new Fixture(name, Paths.get(fixture[0]), fixture[1], 0), false));
        KeyValue sim = bobsSimulation();
        DatasetInfo datasetInfo = objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200).extract().asString(), DatasetInfo.class);
        assertFalse(datasetInfo.outputs().postProcessing(), name + ": info.outputs.postProcessing");
        List<Response> answers = List.of(as(Caller.BOB).get(info(sim)),
                as(Caller.BOB).accept("application/json").get(image(sim, "fluor", 0)),
                post(Caller.BOB, query(sim), new PostProcessingTimeSeriesQuery(List.of("fluor"), List.of(List.of(0)), 0, 0, null),
                        "application/json"));
        for (Response r : answers) {
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "jobIndex", NfsimSpeciesMapper.NO_OUTPUT);
        }
        DataServerImpl rpc = storage.rpc();
        try {
            DataOperationResults rpcInfo;
            try {
                rpcInfo = rpc.doDataOperation(FIXTURE_OWNER,
                        new DataOperation.DataProcessingOutputInfoOP(storage.fixtureId, true, null));
            } catch (org.vcell.util.DataAccessException e) {
                rpcInfo = null;
            }
            assertEquals(null, rpcInfo, name + ": RPC has no post-processing info either");
        } finally {
            storage.restoreRpcPrimary();
        }
        assertStorageUnchanged(storage);
        assertReservationsReleased();
    }

    static Stream<String> withoutPostProcessingFixtures() {
        return Stream.of("moving boundary");
    }

    @Test
    public void imageRequestsTheResultsCannotAnswerAre400() throws Exception {
        KeyValue sim = bobsSimulation();
        PostProcessingInfo dto = objectMapper.readValue(as(Caller.BOB).get(info(sim)).asString(), PostProcessingInfo.class);
        String variable = dto.images().get(0).name();
        Response r = as(Caller.BOB).accept("application/json").get(image(sim, variable, null));
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, FieldValuesMapper.TIME_INDEX_PARAM, FieldError.REQUIRED);
        r = as(Caller.BOB).accept("application/json").get(image(sim, variable, "x"));
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, FieldValuesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE);
        r = as(Caller.BOB).accept("application/json").get(image(sim, variable, "0") + "&timeIndex=1");
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, FieldValuesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE);
        r = as(Caller.BOB).accept("application/json").get(image(sim, variable, dto.times().size()));
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, FieldValuesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE);
        r = as(Caller.BOB).accept("application/json").get(image(sim, "noSuchImage", 0));
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, PostProcessingMapper.VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME);
        if (!dto.statistics().isEmpty()) {
            r = as(Caller.BOB).accept("application/json").get(image(sim, dto.statistics().get(0).name(), 0));
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, PostProcessingMapper.VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME);
        }
        assertReservationsReleased();
    }

    @Test
    public void timeSeriesRequestsTheResultsCannotAnswerAre400() throws Exception {
        KeyValue sim = bobsSimulation();
        PostProcessingInfo dto = objectMapper.readValue(as(Caller.BOB).get(info(sim)).asString(), PostProcessingInfo.class);
        PostProcessingImage im = dto.images().get(0);
        String v = im.name();
        int last = dto.times().size() - 1;
        int pixels = (int) PostProcessingMapper.pixelCount(im);
        Object[][] cases = {
                {new PostProcessingTimeSeriesQuery(null, List.of(List.of(0)), 0, 0, null), PostProcessingMapper.VARIABLES, FieldError.REQUIRED},
                {new PostProcessingTimeSeriesQuery(List.of(v), List.of(List.of(0)), 0, 0, 0), PostProcessingMapper.STEP, FieldError.INVALID_VALUE},
                {new PostProcessingTimeSeriesQuery(List.of(v), List.of(List.of(0)), 0, last + 1, null), PostProcessingMapper.TO_TIME_INDEX, FieldError.OUT_OF_RANGE},
                {new PostProcessingTimeSeriesQuery(List.of(v), List.of(List.of(pixels)), 0, 0, null), PostProcessingMapper.INDICES, FieldError.OUT_OF_RANGE},
                {new PostProcessingTimeSeriesQuery(List.of("noSuchImage"), List.of(List.of(0)), 0, 0, null), PostProcessingMapper.VARIABLES, FieldValuesMapper.UNKNOWN_NAME},
        };
        for (Object[] c : cases) {
            Response r = post(Caller.BOB, query(sim), c[0], "application/json");
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            List<String> fields = r.path("errors.field");
            List<String> codes = r.path("errors.code");
            assertTrue(fields.stream().anyMatch(f -> f.startsWith((String) c[1])) && codes.contains((String) c[2]),
                    c[0] + ": " + r.asString());
        }
        // more than 16 variables: a size cap, 413 request-too-large (CD-48 with CD-106), not 400
        Response many = post(Caller.BOB, query(sim), new PostProcessingTimeSeriesQuery(
                java.util.Collections.nCopies(PostProcessingMapper.MAX_VARIABLES + 1, v),
                java.util.Collections.nCopies(PostProcessingMapper.MAX_VARIABLES + 1, List.of(0)), 0, 0, null), "application/json");
        assertProblem(many, 413, ProblemType.REQUEST_TOO_LARGE);
        assertFieldError(many, PostProcessingMapper.VARIABLES, ClientFunctions.TOO_MANY);
        // toTimeIndex before fromTimeIndex, when there are two times
        if (last >= 1) {
            Response r = post(Caller.BOB, query(sim), new PostProcessingTimeSeriesQuery(List.of(v), List.of(List.of(0)), 1, 0, null),
                    "application/json");
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        }
        assertReservationsReleased();
    }

    @Test
    public void aBodyOver64KBIs413RequestTooLarge() throws Exception {
        KeyValue sim = bobsSimulation();
        List<Integer> many = IntStream.range(0, 20_000).boxed().toList();
        Response r = post(Caller.BOB, query(sim), new PostProcessingTimeSeriesQuery(List.of("fluor"), List.of(many), 0, 0, null),
                "application/json");
        assertProblem(r, 413, ProblemType.REQUEST_TOO_LARGE);
        assertFieldError(r, "body", ClientFunctions.TOO_MANY);
        assertEquals(0, storage.touched.get(), "refused before storage");
    }

    /**
     * Statistics over the JSON limit, a page at a time ({@code statisticsFromTimeIndex}): the pages put together are the
     * whole answer; past the last time, the times and images without statistic values. Negative control: without the
     * parameter the same limit is {@code 413}.
     */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void statisticsOverTheLimitAreReadAPageAtATime(String name) throws Exception {
        use(install(FIXTURES.get(name), false));
        KeyValue sim = bobsSimulation();
        PostProcessingInfo whole = objectMapper.readValue(as(Caller.BOB).get(info(sim)).asString(), PostProcessingInfo.class);
        int channels = whole.statistics().size();
        int times = whole.times().size();
        String param = "?" + PostProcessingMapper.STATISTICS_FROM_PARAM + "=";
        // past the last time: no values, the rest as whole
        PostProcessingInfo bare = objectMapper.readValue(as(Caller.BOB).get(info(sim) + param + times).asString(),
                PostProcessingInfo.class);
        assertEquals(whole.times(), bare.times());
        assertEquals(whole.images(), bare.images());
        assertEquals(whole.postProcessingVersion(), bare.postProcessingVersion());
        assertEquals(whole.statistics().stream().map(PostProcessingStatistic::name).toList(),
                bare.statistics().stream().map(PostProcessingStatistic::name).toList());
        assertTrue(bare.statistics().stream().allMatch(st -> st.values().isEmpty()), name);
        if (channels == 0 || times < 2) {
            return;
        }
        // a limit of the times plus a bit more than two times' values: pages of two times
        long limit = times + 2L * channels + 1;
        store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, limit);
        if ((long) channels * times > limit) {
            // the negative control: without the parameter the same limit refuses
            assertProblem(as(Caller.BOB).get(info(sim)), 413, ProblemType.TOO_LARGE);
        }
        List<List<Double>> merged = new ArrayList<>();
        whole.statistics().forEach(st -> merged.add(new ArrayList<>()));
        int pages = 0;
        for (int from = 0; from < times; pages++) {
            PostProcessingInfo page = objectMapper.readValue(as(Caller.BOB).get(info(sim) + param + from).asString(),
                    PostProcessingInfo.class);
            int n = page.statistics().get(0).values().size();
            assertEquals(Math.min(2, times - from), n, name + " page at " + from);
            assertEquals(whole.postProcessingVersion(), page.postProcessingVersion());
            int pageSize = n;
            assertTrue(page.statistics().stream().allMatch(st -> st.values().size() == pageSize), name);
            for (int c = 0; c < channels; c++) {
                merged.get(c).addAll(page.statistics().get(c).values());
            }
            from += n;
        }
        assertEquals((times + 1) / 2, pages, name);
        for (int c = 0; c < channels; c++) {
            assertEquals(whole.statistics().get(c).values(), merged.get(c), name + " " + whole.statistics().get(c).name());
        }
        // the times and one time's statistics over the limit: 413 even a page at a time
        store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, times + channels - 1L);
        assertProblem(as(Caller.BOB).get(info(sim) + param + "0"), 413, ProblemType.TOO_LARGE);
        // past the last time a page has no values: the times and images alone are answered whatever the limit, as
        // the request without the parameter answers results without statistics (the desktop's values and time series)
        store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, 1L);
        Response past = as(Caller.BOB).get(info(sim) + param + times);
        assertEquals(200, past.statusCode(), name + ": " + past.asString());
        PostProcessingInfo none = objectMapper.readValue(past.asString(), PostProcessingInfo.class);
        assertEquals(whole.times(), none.times());
        assertTrue(none.statistics().stream().allMatch(st -> st.values().isEmpty()), name);
        store.setPostProcessingLimitsForTesting(null, null, null);
        for (String bad : List.of("-1", "x", "1.5")) {
            Response r = as(Caller.BOB).get(info(sim) + param + bad);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, PostProcessingMapper.STATISTICS_FROM_PARAM, FieldError.INVALID_VALUE);
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ caps

    /**
     * P1 over its caps answers its {@code 413} from the catalogue, before reading a statistic's values (one dataset per
     * post-processing time: minutes on a run of ~16k times): the whole catalogue over {@code json-max-values}, and a
     * page when one page cannot carry one time. Under the caps the answer is unchanged. Negative control: the same
     * spy sees the statistics read for the request under the caps.
     */
    @Test
    public void p1OverItsCapsIs413WithoutReadingTheStatistics() throws Exception {
        KeyValue sim = bobsSimulation();
        String whole = as(Caller.BOB).get(info(sim)).then().statusCode(200).extract().asString();
        PostProcessingInfo dto = objectMapper.readValue(whole, PostProcessingInfo.class);
        long statistics = dto.statistics().stream().mapToLong(s -> s.values().size()).sum();
        int channels = dto.statistics().size();
        int times = dto.times().size();
        assertTrue(statistics > 0 && statistics == (long) channels * times, "fixture: " + channels + " x " + times);
        java.util.function.Supplier<Long> statisticsReads = () -> storage.postProcessingOperations.stream()
                .filter(op -> op instanceof DataOperation.DataProcessingOutputInfoOP i && i.shouldIncludeStatValuesInInfo())
                .count();
        java.util.function.Supplier<Long> catalogueReads = () -> storage.postProcessingOperations.stream()
                .filter(op -> op instanceof DataOperation.DataProcessingOutputInfoOP i && !i.shouldIncludeStatValuesInInfo())
                .count();
        try {
            // the whole catalogue over json-max-values: the 413 it answered after the read, without the read
            storage.postProcessingOperations.clear();
            store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, statistics - 1);
            Response r = as(Caller.BOB).get(info(sim));
            assertProblem(r, 413, ProblemType.TOO_LARGE);
            assertTrue(r.path("detail").toString().contains("have " + statistics + " statistic values, more than the "
                    + (statistics - 1)), r.asString());
            assertEquals(0L, statisticsReads.get(), "no statistic's values read for the 413");
            assertEquals(1L, catalogueReads.get(), "the catalogue read for it");

            // a page that cannot carry one time (the times and one value of each statistic)
            storage.postProcessingOperations.clear();
            store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, (long) times + channels - 1);
            r = as(Caller.BOB).get(info(sim) + "?" + PostProcessingMapper.STATISTICS_FROM_PARAM + "=0");
            assertProblem(r, 413, ProblemType.TOO_LARGE);
            assertTrue(r.path("detail").toString().contains("more than one response may page through"), r.asString());
            assertEquals(0L, statisticsReads.get(), "no statistic's values read for the page's 413");

            // negative control: under the caps, the statistics are read (the spy sees them) and the answer is unchanged
            storage.postProcessingOperations.clear();
            store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, statistics);
            String again = as(Caller.BOB).get(info(sim)).then().statusCode(200).extract().asString();
            assertEquals(dto, objectMapper.readValue(again, PostProcessingInfo.class));
            assertEquals(1L, statisticsReads.get(), "the statistics read once under the caps");
        } finally {
            store.setPostProcessingLimitsForTesting(null, null, null);
        }
        assertReservationsReleased();
    }

    @Test
    public void overTheCapsIs413() throws Exception {
        KeyValue sim = bobsSimulation();
        PostProcessingInfo dto = objectMapper.readValue(as(Caller.BOB).get(info(sim)).asString(), PostProcessingInfo.class);
        PostProcessingImage im = dto.images().get(0);
        long pixels = PostProcessingMapper.pixelCount(im);
        int last = dto.times().size() - 1;
        PostProcessingTimeSeriesQuery q = new PostProcessingTimeSeriesQuery(List.of(im.name()), List.of(List.of(0)), 0, last, null);

        // an image over the values one answer may carry, in either form
        store.setPostProcessingLimitsForTesting(pixels - 1, 1L << 40, 1L << 40);
        assertProblem(as(Caller.BOB, false).accept(ARROW).get(image(sim, im.name(), 0)), 413, ProblemType.TOO_LARGE);
        // over the JSON limit, Arrow still answers
        store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, pixels - 1);
        assertProblem(as(Caller.BOB).accept("application/json").get(image(sim, im.name(), 0)), 413, ProblemType.TOO_LARGE);
        as(Caller.BOB, false).accept(ARROW).get(image(sim, im.name(), 0)).then().statusCode(200);
        // P3 reads whole images: over the work cap though the answer is small
        long work = pixels * (last + 1);
        store.setPostProcessingLimitsForTesting(1L << 40, work - 1, 1L << 40);
        Response r = post(Caller.BOB, query(sim), q, "application/json");
        assertProblem(r, 413, ProblemType.TOO_LARGE);
        assertTrue(r.path("detail").toString().contains("reads about " + work), r.asString());
        store.setPostProcessingLimitsForTesting(1L << 40, work, 1L << 40);
        post(Caller.BOB, query(sim), q, "application/json").then().statusCode(200);
        // a quarter of it for visitors who are not signed in
        KeyValue pub = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        store.setPostProcessingLimitsForTesting(1L << 40, 4 * work - 1, 1L << 40);
        Response anonymous = post(Caller.ANONYMOUS, query(pub), q, "application/json");
        assertProblem(anonymous, 413, ProblemType.TOO_LARGE);
        assertTrue(anonymous.path("detail").toString().contains("not signed in"), anonymous.asString());
        post(Caller.BOB, query(pub), q, "application/json").then().statusCode(200);
        store.setPostProcessingLimitsForTesting(1L << 40, 4 * work, 1L << 40);
        post(Caller.ANONYMOUS, query(pub), q, "application/json").then().statusCode(200);
        // P1 is JSON only: statistics over the JSON limit
        long statistics = dto.statistics().stream().mapToLong(s -> s.values().size()).sum();
        if (statistics > 0) {
            store.setPostProcessingLimitsForTesting(1L << 40, 1L << 40, statistics - 1);
            assertProblem(as(Caller.BOB).get(info(sim)), 413, ProblemType.TOO_LARGE);
        }
        store.setPostProcessingLimitsForTesting(null, null, null);
        as(Caller.BOB).get(info(sim)).then().statusCode(200);
        assertReservationsReleased();
    }

    @Test
    public void ifNoneMatchStarIs304AndAStaleVersionIs200() throws Exception {
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).header("If-None-Match", "*").get(info(sim)).then().statusCode(304);
        as(Caller.BOB).header("If-None-Match", "\"0000000000000000\"").get(info(sim)).then().statusCode(200);
        as(Caller.BOB).accept("application/json").header("If-None-Match", "*").get(image(sim, "fluor", 0)).then().statusCode(304);
        assertReservationsReleased();
    }
}
