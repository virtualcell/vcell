package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import cbit.plot.PlotData;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.geometry.CurveSelectionInfo;
import cbit.vcell.geometry.PolyLine;
import cbit.vcell.math.VariableType;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.simdata.SpatialSelectionVolume;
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
import org.vcell.api.dto.data.ElementRanges;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.IndexPoints;
import org.vcell.api.dto.data.LineScan;
import org.vcell.api.dto.data.LineScanQuery;
import org.vcell.api.dto.data.LineScanSelection;
import org.vcell.api.dto.data.RegionStatistics;
import org.vcell.api.dto.data.RegionStatisticsQuery;
import org.vcell.api.dto.data.RegionStatisticsRequest;
import org.vcell.api.dto.data.TimeSeries;
import org.vcell.api.dto.data.TimeSeriesValues;
import org.vcell.api.dto.data.TimeSeriesQuery;
import org.vcell.api.dto.data.TimeSeriesRequest;
import org.vcell.api.dto.data.TimeWindow;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.LineScanMapper;
import org.vcell.api.mapping.data.TimeSeriesMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.Coordinate;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TSJobResultsSpaceStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataJobID;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of {@code POST …/jobs/{jobIndex}/time-series/query}, {@code …/region-statistics/query} and
 * {@code …/line-scan/query} (docs/api-v2-time-series-design.md, TS-1 to TS-7): the GET's access matrix, for the three
 * POSTs; the desktop's RPC requests, mapped to queries and their answers mapped back, equal over HTTP to RPC's answers
 * with the same {@code OutputContext} (values bit for bit in JSON and Arrow, statistics where RPC and P-4 agree, line
 * scans), and P-4's documented differences; every cap a 413 before storage or before reading (TS-6); the refusals;
 * the reservations released. Every response but an Arrow body is validated against tools/openapi.yaml.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class TimeSeriesResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";
    static final String ARROW = ArrowStream.MEDIA_TYPE;
    static final String JSON = "application/json";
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
        root = Files.createTempDirectory("time-series-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        store.setTimeSeriesLimitsForTesting(null, null, null);
        storage = install(MeshResourceTest.FV_2D_101);
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.setTimeSeriesLimitsForTesting(null, null, null);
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

    // ------------------------------------------------------------------ fixtures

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

    private CartesianMesh mesh() throws Exception {
        return storage.real.mesh(storage.fixtureId);
    }

    // ------------------------------------------------------------------ callers and documents

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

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
        model.setName("TimeSeriesModel" + (++documents));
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

    static String path(Object sim, String what) {
        return "/api/v2/data/simulations/" + sim + "/jobs/0/" + what + "/query";
    }

    private DatasetInfo info(KeyValue sim) throws Exception {
        return objectMapper.readValue(as(Caller.BOB, true).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .extract().asString(), DatasetInfo.class);
    }

    private Response post(Caller caller, KeyValue sim, String what, String accept, Object body) throws Exception {
        return as(caller, !ARROW.equals(accept)).contentType(JSON).accept(accept)
                .body(body instanceof String s ? s : objectMapper.writeValueAsString(body)).post(path(sim, what));
    }

    private TimeSeries timeSeries(KeyValue sim, String accept, TimeSeriesQuery q) throws Exception {
        Response r = post(Caller.BOB, sim, "time-series", accept, q);
        r.then().statusCode(200).contentType(accept);
        return ARROW.equals(accept) ? TimeSeriesMapper.timeSeriesFromArrow(new ByteArrayInputStream(r.asByteArray()))
                : objectMapper.readValue(r.asString(), TimeSeries.class);
    }

    private RegionStatistics regionStatistics(KeyValue sim, String accept, RegionStatisticsQuery q) throws Exception {
        Response r = post(Caller.BOB, sim, "region-statistics", accept, q);
        r.then().statusCode(200).contentType(accept);
        return ARROW.equals(accept) ? TimeSeriesMapper.regionStatisticsFromArrow(new ByteArrayInputStream(r.asByteArray()))
                : objectMapper.readValue(r.asString(), RegionStatistics.class);
    }

    private void assertReservationsReleased() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((reservations.reservedBytes() != 0 || reservations.openCount() != 0) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, reservations.reservedBytes(), "reserved bytes after the responses ended");
        assertEquals(0, reservations.openCount(), "open reservations after the responses ended");
    }

    /** C_cyt's domain (its compartment). */
    private static String domainOf(DatasetInfo info) {
        return info.variables().stream().filter(v -> v.name().equals("C_cyt")).findFirst().orElseThrow().domain();
    }

    private static TimeWindow all(DatasetInfo info) {
        return new TimeWindow(0, info.times().size() - 1, 1);
    }

    private static TimeSeriesQuery pointsOf(String meshId, TimeWindow window, String variable, Integer... indices) {
        return new TimeSeriesQuery(meshId, window, List.of(new TimeSeriesRequest(variable,
                new IndexPoints(IndexPoints.KIND, List.of(indices), null))), null);
    }

    private static RegionStatisticsQuery regionOf(String meshId, TimeWindow window, String variable, int start, int end) {
        return new RegionStatisticsQuery(meshId, window, List.of(new RegionStatisticsRequest(variable,
                new ElementRanges(ElementRanges.KIND, List.of(List.of(start, end))))), null);
    }

    private static AnnotatedFunction outputFunction(String name, String expression, String domain) throws Exception {
        return FieldValuesQueryResourceTest.outputFunction(name, expression, domain, VariableKind.VOLUME);
    }

    private static double[] unboxed(List<Double> values) {
        return values.stream().mapToDouble(d -> d == null ? Double.NaN : d).toArray();
    }

    private static void assertBitEqual(double[] expected, double[] actual, String what) {
        assertEquals(expected.length, actual.length, what + ": length");
        for (int i = 0; i < expected.length; i++) {
            if (Double.doubleToRawLongBits(expected[i]) != Double.doubleToRawLongBits(actual[i])) {
                throw new AssertionError(what + "[" + i + "]: RPC " + expected[i] + ", v2 " + actual[i]);
            }
        }
    }

    private static final VCDataJobID JOB = new VCDataJobID(1L, MeshResourceTest.FIXTURE_OWNER, false);

    // ------------------------------------------------------------------ access (the GET's, for each POST)

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    /** Each POST is held to the GET's read access, row for row: a 404 row never reaches storage. */
    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        TimeWindow w = new TimeWindow(0, 1, 1);
        Object[][] calls = {
                {"time-series", pointsOf("0", w, "C_cyt", 0, 5050)},
                {"region-statistics", regionOf("0", w, "C_cyt", 5000, 5100)},
                {"line-scan", new LineScanQuery("0", 0, "C_cyt", LineScanSelection.VOLUME,
                        new IndexPoints(IndexPoints.KIND, List.of(5050, 5051), null), null)}};
        for (Object[] call : calls) {
            storage.touched.set(0);
            Response response = post(c, sim, (String) call[0], JSON, call[1]);
            if (status == 404) {
                FieldValuesResourceTest.assertProblem(response, 404, ProblemType.NOT_FOUND);
                assertEquals(0, storage.touched.get(), row + " " + call[0] + ": a refused read never touches storage");
            } else {
                response.then().statusCode(200).contentType(JSON)
                        .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
            }
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ equivalence with RPC

    /**
     * The desktop's time plot: points of a stored variable, a stored function's and its own function's, mapped by the
     * facade's mapper to a query and back: RPC's {@code TSJobResultsNoStats} bit for bit, JSON and Arrow, whole and in
     * windows of two times (TS-5's windowing).
     */
    @Test
    public void theDesktopsTimePlotIsRpcs() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String cyt = domainOf(info);
        OutputContext context = new OutputContext(new AnnotatedFunction[]{outputFunction("tw", "C_cyt * 2 + t", cyt)});
        String[] names = {"C_cyt", "RanC_nuc", "tw"};
        int[][] indices = {{5050, 0, 5050, 77}, {5050, 5051}, {5050, 4000, 6000}};
        double[] times = info.times().stream().mapToDouble(Double::doubleValue).toArray();
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(names, indices, null, times[0], 1, times[times.length - 1], JOB);
        TSJobResultsNoStats rpc = (TSJobResultsNoStats) rpc().getTimeSeriesValues(context, MeshResourceTest.FIXTURE_OWNER,
                storage.fixtureId, spec);
        TimeWindow window = TimeSeriesMapper.windowOf(spec, times);
        int[][] sent = TimeSeriesMapper.indicesOf(spec);
        for (String accept : new String[]{JSON, ARROW}) {
            for (int per : new int[]{1000, 2}) {
                List<TimeSeries> parts = new ArrayList<>();
                for (TimeWindow slice : TimeSeriesMapper.slices(window, per)) {
                    parts.add(timeSeries(sim, accept, TimeSeriesMapper.timeSeriesQueryOf(spec, sent, slice, "0", context)));
                }
                TSJobResultsNoStats v2 = TimeSeriesMapper.toResults(TimeSeriesMapper.concat(parts), names, sent);
                assertBitEqual(rpc.getTimes(), v2.getTimes(), accept + " times");
                for (int v = 0; v < names.length; v++) {
                    double[][] e = rpc.getTimesAndValues(v);
                    double[][] a = v2.getTimesAndValues(v);
                    for (int p = 0; p < e.length; p++) {
                        assertBitEqual(e[p], a[p], accept + " windows of " + per + " " + names[v] + " row " + p);
                    }
                }
            }
        }
        assertReservationsReleased();
    }

    /**
     * The desktop's region statistics of a region inside the variable's domain: RPC's {@code TSJobResultsSpaceStats}
     * bit for bit, JSON and Arrow; P-4's count and missingCount alongside.
     */
    @Test
    public void statisticsInsideTheDomainAreRpcs() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String cyt = domainOf(info);
        int[] inCyt = FieldValuesMapper.elementsOf(mesh(), VariableKind.VOLUME, cyt);
        int[] region = Arrays.copyOfRange(inCyt, inCyt.length / 3, inCyt.length / 3 + 400);
        double[] times = info.times().stream().mapToDouble(Double::doubleValue).toArray();
        String[] names = {"C_cyt"};
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(names, new int[][]{region},
                times[0], 1, times[times.length - 1], true, false, JOB);
        TSJobResultsSpaceStats rpc = (TSJobResultsSpaceStats) rpc().getTimeSeriesValues(NONE,
                MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, spec);
        int[][] sent = TimeSeriesMapper.indicesOf(spec);
        for (String accept : new String[]{JSON, ARROW}) {
            RegionStatistics rs = regionStatistics(sim, accept, TimeSeriesMapper.regionStatisticsQueryOf(spec, sent,
                    TimeSeriesMapper.windowOf(spec, times), "0", NONE));
            assertEquals(region.length, rs.regions().get(0).count(), accept + ": count");
            assertEquals(0, rs.regions().get(0).missingCount(), accept + ": missingCount");
            TSJobResultsSpaceStats v2 = TimeSeriesMapper.toResults(rs, names, sent);
            assertBitEqual(rpc.getMinimums()[0], v2.getMinimums()[0], accept + " min");
            assertBitEqual(rpc.getMaximums()[0], v2.getMaximums()[0], accept + " max");
            assertBitEqual(rpc.getUnweightedMean()[0], v2.getUnweightedMean()[0], accept + " mean");
            assertBitEqual(rpc.getWeightedMean()[0], v2.getWeightedMean()[0], accept + " weightedMean");
            assertBitEqual(rpc.getUnweightedSum()[0], v2.getUnweightedSum()[0], accept + " sum");
            assertBitEqual(rpc.getWeightedSum()[0], v2.getWeightedSum()[0], accept + " integral");
        }
        assertReservationsReleased();
    }

    /**
     * TS-7 difference (1), the domain rule: a region across C_cyt's domain counts only its in-domain elements
     * (missingCount the rest) and equals RPC's statistics of those elements; RPC's own of the whole region differ
     * (negative control: they include values outside the domain).
     */
    @Test
    public void aRegionAcrossTheDomainCountsItsInDomainElements() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String cyt = domainOf(info);
        java.util.BitSet outside = FieldValuesMapper.outsideDomain(mesh(), VariableKind.VOLUME, cyt);
        int[] all = new int[mesh().getNumVolumeElements()];
        Arrays.setAll(all, i -> i);
        int[] inside = TimeSeriesMapper.inDomain(all, outside);
        assertTrue(inside.length > 0 && inside.length < all.length, "the domain is part of the mesh");
        double[] times = info.times().stream().mapToDouble(Double::doubleValue).toArray();
        RegionStatistics rs = regionStatistics(sim, JSON, regionOf("0", all(info), "C_cyt", 0, all.length - 1));
        assertEquals(inside.length, rs.regions().get(0).count());
        assertEquals(all.length - inside.length, rs.regions().get(0).missingCount());
        TSJobResultsSpaceStats ofInside = (TSJobResultsSpaceStats) rpc().getTimeSeriesValues(NONE,
                MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, new TimeSeriesJobSpec(new String[]{"C_cyt"},
                        new int[][]{inside}, times[0], 1, times[times.length - 1], true, false, JOB));
        TSJobResultsSpaceStats ofAll = (TSJobResultsSpaceStats) rpc().getTimeSeriesValues(NONE,
                MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, new TimeSeriesJobSpec(new String[]{"C_cyt"},
                        new int[][]{all}, times[0], 1, times[times.length - 1], true, false, JOB));
        double[] mean = unboxed(rs.regions().get(0).mean());
        assertBitEqual(ofInside.getUnweightedMean()[0], mean, "mean of the in-domain elements");
        assertFalse(Arrays.equals(ofAll.getUnweightedMean()[0], mean), "negative control: RPC's of the whole region");
        assertReservationsReleased();
    }

    /** A region with no element in its variable's domain: 400 wrong-domain, nothing to average. */
    @Test
    public void aRegionOutsideTheDomainIs400() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String cyt = domainOf(info);
        java.util.BitSet outside = FieldValuesMapper.outsideDomain(mesh(), VariableKind.VOLUME, cyt);
        int out = outside.nextSetBit(0);
        assertTrue(out >= 0, "the mesh has elements outside cyt");
        Response r = post(Caller.BOB, sim, "region-statistics", JSON, regionOf("0", all(info), "C_cyt", out, out));
        FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].code", equalTo(FieldValuesMapper.WRONG_DOMAIN));
        assertReservationsReleased();
    }

    /** The desktop's line scan, a stored variable and its own function: RPC's {@code getLineScan} values bit for bit. */
    @Test
    public void theDesktopsLineScanIsRpcs() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String cyt = domainOf(info);
        CartesianMesh mesh = mesh();
        int ti = info.times().size() - 1;
        double time = info.times().get(ti);
        OutputContext context = new OutputContext(new AnnotatedFunction[]{outputFunction("lf", "C_cyt * 3 - x", cyt)});
        Coordinate a = mesh.getCoordinateFromVolumeIndex(0);
        Coordinate b = mesh.getCoordinateFromVolumeIndex(mesh.getNumVolumeElements() - 1);
        for (String name : new String[]{"C_cyt", "lf"}) {
            SpatialSelectionVolume selection = new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(
                    new Coordinate[]{a, b})), VariableType.VOLUME, mesh);
            PlotData rpc = rpc().getLineScan(context, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, name, time, selection);
            SpatialSelection.SSHelper h = new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(
                    new Coordinate[]{a, b})), VariableType.VOLUME, mesh).getIndexSamples(0, 1);
            LineScanQuery q = LineScanMapper.toQuery("0", ti, name, true, h, TimeSeriesMapper.functionsOf(context));
            Response r = post(Caller.BOB, sim, "line-scan", JSON, q);
            r.then().statusCode(200).contentType(JSON);
            LineScan scan = objectMapper.readValue(r.asString(), LineScan.class);
            assertBitEqual(rpc.getDependent(), unboxed(scan.values()), name + " values");
            assertArrayEquals(rpc.getIndependent(), h.getWorldCoordinateLengths(), name + " distances (client side)");
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ caps (TS-6): 413 before reading

    /** Over 64 series, 65,536 points or the body limit: 413 request-too-large, storage untouched. */
    @Test
    public void requestCapsAre413WithoutTouchingStorage() throws Exception {
        KeyValue sim = bobsSimulation();
        TimeWindow w = new TimeWindow(0, 1, 1);
        List<TimeSeriesRequest> many = new ArrayList<>();
        for (int i = 0; i <= TimeSeriesMapper.MAX_SERIES; i++) {
            many.add(new TimeSeriesRequest("C_cyt", new IndexPoints(IndexPoints.KIND, List.of(0), null)));
        }
        List<Integer> points = Collections.nCopies(TimeSeriesMapper.MAX_POINTS + 1, 0);
        Object[][] bodies = {
                {"time-series", new TimeSeriesQuery("0", w, many, null)},
                {"time-series", new TimeSeriesQuery("0", w, List.of(new TimeSeriesRequest("C_cyt",
                        new IndexPoints(IndexPoints.KIND, points, null))), null)}};
        for (Object[] body : bodies) {
            storage.touched.set(0);
            Response r = post(Caller.BOB, sim, (String) body[0], JSON, body[1]);
            FieldValuesResourceTest.assertProblem(r, 413, ProblemType.REQUEST_TOO_LARGE);
            assertEquals(0, storage.touched.get(), "a capped request never touches storage");
        }
        // the body limit, by Content-Length before the body is read (over a raw socket: a client that sends the body
        // would block on a server that never reads it); negative control: a length within the limit is waited for
        KeyValue open = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        for (String what : new String[]{"time-series", "region-statistics", "line-scan"}) {
            String head = "POST " + path(open, what) + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n";
            String over = rawStatus(head + "Content-Length: " + ((1 << 20) + 1) + "\r\n\r\n");
            assertTrue(over.startsWith("HTTP/1.1 413"), what + ": " + over);
            assertEquals("timeout", rawStatus(head + "Content-Length: 100\r\n\r\n"), what + ": a body within the limit is read");
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
        assertReservationsReleased();
    }

    /** The status line the server answers to {@code head} sent alone on a socket within 3 s, or "timeout". */
    String rawStatus(String head) throws Exception {
        try (java.net.Socket socket = new java.net.Socket("localhost", testPort)) {
            socket.setSoTimeout(3_000);
            socket.getOutputStream().write(head.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),
                    java.nio.charset.StandardCharsets.US_ASCII));
            try {
                String line = in.readLine();
                return line == null ? "closed" : line;
            } catch (java.net.SocketTimeoutException e) {
                return "timeout";
            }
        }
    }

    /**
     * The work cap (values read) and the result cap: 413 too-large before any series is read; a signed-out caller's
     * work cap is a quarter of a signed-in one's.
     */
    @Test
    public void workAndResultCapsAre413BeforeReading() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        DatasetInfo info = info(sim);
        int n = info.times().size();
        TimeSeriesQuery q = pointsOf("0", all(info), "C_cyt", 0, 1, 2, 3);
        // the indexed read: n times x (the headers' page and the page of the four points), not the whole variable
        long read = (long) n * cbit.vcell.simdata.SimDataReader.valuesRead(new int[]{0, 1, 2, 3});
        storage.refuseTimeSeriesReads = true;
        store.setTimeSeriesLimitsForTesting(1L << 24, read - 1, 100_000L);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, "time-series", JSON, q), 413, ProblemType.TOO_LARGE);
        store.setTimeSeriesLimitsForTesting(1L << 24, read, 100_000L);
        FieldValuesResourceTest.assertProblem(post(Caller.ANONYMOUS, sim, "time-series", JSON, q), 413, ProblemType.TOO_LARGE);
        store.setTimeSeriesLimitsForTesting(3L, 1L << 27, 100_000L);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, "time-series", JSON, q), 413, ProblemType.TOO_LARGE);
        assertEquals(0, storage.timeSeriesReads.get(), "no series read past a cap");
        storage.refuseTimeSeriesReads = false;
        store.setTimeSeriesLimitsForTesting(1L << 24, read, 100_000L);
        post(Caller.BOB, sim, "time-series", JSON, q).then().statusCode(200);
        store.setTimeSeriesLimitsForTesting(1L << 24, 4 * read, 100_000L);
        post(Caller.ANONYMOUS, sim, "time-series", JSON, q).then().statusCode(200);
        // CD-42 with CD-106: a line scan's reply is JSON only, so over json-max-values (reachable only below 65,536,
        // the points cap) it is 413 too-large, not 400 too-many; at the limit it is served
        LineScanQuery scan = new LineScanQuery("0", 0, "C_cyt", LineScanSelection.VOLUME,
                new IndexPoints(IndexPoints.KIND, List.of(5050, 5051, 5052), null), null);
        store.setTimeSeriesLimitsForTesting(1L << 24, 1L << 27, 2L);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, "line-scan", JSON, scan), 413, ProblemType.TOO_LARGE);
        store.setTimeSeriesLimitsForTesting(1L << 24, 1L << 27, 3L);
        post(Caller.BOB, sim, "line-scan", JSON, scan).then().statusCode(200);
        assertReservationsReleased();
    }

    /**
     * Review of #2511, finding 1: the work counts every series and region (the controller reads each one's variable
     * itself), and a region-statistics query of many whole regions is refused before any region is decoded or read.
     */
    @Test
    public void workCountsEverySeriesAndRegionBeforeDecoding() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        DatasetInfo info = info(sim);
        int n = info.times().size();
        long one = (long) n * 10_201;   // one whole region of C_cyt: its whole field at every time
        // one series of one point of C_cyt: its pages at every time (the indexed path)
        long onePoint = (long) n * cbit.vcell.simdata.SimDataReader.valuesRead(new int[]{1});
        storage.refuseTimeSeriesReads = true;
        store.setTimeSeriesLimitsForTesting(1L << 24, onePoint, 100_000L);
        TimeSeriesQuery twice = new TimeSeriesQuery("0", all(info), List.of(
                new TimeSeriesRequest("C_cyt", new IndexPoints(IndexPoints.KIND, List.of(1), null)),
                new TimeSeriesRequest("C_cyt", new IndexPoints(IndexPoints.KIND, List.of(2), null))), null);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, "time-series", JSON, twice), 413, ProblemType.TOO_LARGE);
        List<RegionStatisticsRequest> whole = new ArrayList<>();
        for (int i = 0; i < TimeSeriesMapper.MAX_SERIES; i++) {
            whole.add(new RegionStatisticsRequest("C_cyt", new ElementRanges(ElementRanges.KIND, List.of(List.of(0, 10_200)))));
        }
        // a signed-out caller's cap (a quarter) holds two whole regions, not 64
        store.setTimeSeriesLimitsForTesting(1L << 24, 8 * one, 100_000L);
        FieldValuesResourceTest.assertProblem(post(Caller.ANONYMOUS, sim, "region-statistics", JSON,
                new RegionStatisticsQuery("0", all(info), whole, null)), 413, ProblemType.TOO_LARGE);
        assertEquals(0, storage.timeSeriesReads.get(), "nothing read past the work cap");
        // the control: one of those regions is within it
        storage.refuseTimeSeriesReads = false;
        post(Caller.ANONYMOUS, sim, "region-statistics", JSON, new RegionStatisticsQuery("0", all(info), whole.subList(0, 1),
                null)).then().statusCode(200);
        assertReservationsReleased();
    }

    /**
     * The work of a time series is measured by the path the controller reads it by (design §5.2, as amended
     * 2026-12-17): a few points take the indexed path, which reads a page around them in each saved time's file, so
     * a request of four points over every time is within a cap far below the variable's whole field at every time.
     * Negative control: before 2026-12-17 the same request was measured as whole fields (n x 10,201) and refused at
     * this cap. Control of the measure: 2,100 points (over 20 % of 10,201) take the special path and are measured, and
     * refused, as whole fields; and the indexed read is still refused one value below its measure.
     */
    @Test
    public void aFewPointsAreMeasuredByThePagesTheyRead() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        DatasetInfo info = info(sim);
        int n = info.times().size();
        long pages = (long) n * cbit.vcell.simdata.SimDataReader.valuesRead(new int[]{0, 50, 5050, 10_200});
        long whole = (long) n * 10_201;
        assertTrue(pages < whole / 2, pages + " against " + whole);
        TimeSeriesQuery few = pointsOf("0", all(info), "C_cyt", 0, 50, 5050, 10_200);
        store.setTimeSeriesLimitsForTesting(1L << 24, pages, 100_000L);
        TimeSeries ts = timeSeries(sim, JSON, few);
        assertEquals(n, ts.timeIndexes().size());
        // the special path: more than 20 % of the elements, measured as whole fields
        Integer[] many = new Integer[2_100];
        for (int i = 0; i < many.length; i++) {
            many[i] = i;
        }
        int reads = storage.timeSeriesReads.get();
        storage.refuseTimeSeriesReads = true;
        store.setTimeSeriesLimitsForTesting(1L << 24, whole - 1, 100_000L);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, "time-series", ARROW, pointsOf("0", all(info), "C_cyt",
                many)), 413, ProblemType.TOO_LARGE);
        store.setTimeSeriesLimitsForTesting(1L << 24, pages - 1, 100_000L);
        Response refused = post(Caller.BOB, sim, "time-series", JSON, few);
        FieldValuesResourceTest.assertProblem(refused, 413, ProblemType.TOO_LARGE);
        assertTrue(refused.asString().contains("reads about " + pages + " values"), refused.asString());
        assertEquals(reads, storage.timeSeriesReads.get(), "nothing read past the work cap");
        storage.refuseTimeSeriesReads = false;
        assertReservationsReleased();
    }

    @ConfigProperty(name = "vcell.api.data.time-series.max-times")
    int configuredMaxTimes;

    /**
     * The saved-time cap (design §5.2; decided 2026-12-18 by the lead architect: 512 saved-time files per request): a
     * time series or region statistics reads at most that many saved times, counted after the window's {@code every}.
     * A window of exactly the cap is answered; one more is {@code 413 too-large} with the cap as {@code maxTimes},
     * before anything is read; the same window with a stride under the cap is answered. The fixture has a few saved
     * times, so the cap is lowered to its count: the boundary is the setting's, whatever its value.
     */
    @Test
    public void aWindowOverTheSavedTimeCapIs413WithTheCap() throws Exception {
        assertEquals(512, configuredMaxTimes, "the decided default (2026-12-18)");
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        DatasetInfo info = info(sim);
        int n = info.times().size();
        assertTrue(n >= 3, n + " saved times: the fixture needs a window that a stride brings under the cap");
        TimeSeriesQuery whole = pointsOf("0", all(info), "C_cyt", 0, 50);
        RegionStatisticsQuery regions = regionOf("0", all(info), "C_cyt", 5000, 5100);
        // at the cap: answered
        store.setTimeSeriesLimitsForTesting(1L << 24, 1L << 27, 100_000L, n);
        assertEquals(n, timeSeries(sim, JSON, whole).timeIndexes().size());
        post(Caller.ANONYMOUS, sim, "region-statistics", JSON, regions).then().statusCode(200);
        // one saved time over it: 413 too-large with the cap, nothing read, for signed-in and anonymous callers alike
        int reads = storage.timeSeriesReads.get();
        storage.refuseTimeSeriesReads = true;
        store.setTimeSeriesLimitsForTesting(1L << 24, 1L << 27, 100_000L, n - 1);
        for (Caller caller : List.of(Caller.BOB, Caller.ANONYMOUS)) {
            Response refused = post(caller, sim, "time-series", ARROW, whole);
            FieldValuesResourceTest.assertProblem(refused, 413, ProblemType.TOO_LARGE);
            refused.then().body("maxTimes", org.hamcrest.Matchers.equalTo(n - 1));
            assertTrue(refused.asString().contains("reads " + n + " saved times"), refused.asString());
            Response statistics = post(caller, sim, "region-statistics", JSON, regions);
            FieldValuesResourceTest.assertProblem(statistics, 413, ProblemType.TOO_LARGE);
            statistics.then().body("maxTimes", org.hamcrest.Matchers.equalTo(n - 1));
        }
        assertEquals(reads, storage.timeSeriesReads.get(), "nothing read past the saved-time cap");
        storage.refuseTimeSeriesReads = false;
        // the same window read every 2nd time: ceil(n / 2) saved times, under the cap
        TimeWindow strided = new TimeWindow(0, n - 1, 2);
        assertEquals((n + 1) / 2, timeSeries(sim, JSON, pointsOf("0", strided, "C_cyt", 0, 50)).timeIndexes().size());
        post(Caller.BOB, sim, "region-statistics", JSON, regionOf("0", strided, "C_cyt", 5000, 5100))
                .then().statusCode(200);
        // other caps' 413s carry no maxTimes: a client re-splits by it only for this cap
        store.setTimeSeriesLimitsForTesting(1L << 24, 1L, 100_000L, n);
        Response work = post(Caller.BOB, sim, "time-series", JSON, whole);
        FieldValuesResourceTest.assertProblem(work, 413, ProblemType.TOO_LARGE);
        work.then().body("$", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasKey("maxTimes")));
        assertReservationsReleased();
    }

    /**
     * Review round 10: the regions' decoded memory (40 bytes an element, REGION_BYTES_PER_ELEMENT) is reserved before
     * any region is decoded: 64 whole regions within the work cap but over the read memory are 413 with nothing read;
     * the negative control, with that memory cap raised, answers them.
     */
    @Test
    public void manyWholeRegionsAreReservedBeforeTheyAreDecoded() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        List<RegionStatisticsRequest> whole = new ArrayList<>();
        for (int i = 0; i < TimeSeriesMapper.MAX_SERIES; i++) {
            whole.add(new RegionStatisticsRequest("C_cyt", new ElementRanges(ElementRanges.KIND, List.of(List.of(0, 10_200)))));
        }
        RegionStatisticsQuery q = new RegionStatisticsQuery("0", all(info), whole, null);
        long decoded = TimeSeriesReader.REGION_BYTES_PER_ELEMENT * 64 * 10_201;   // ~26 MB
        reservations = store.setFieldLimitsForTesting(decoded / 2, decoded / 2, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        store.setTimeSeriesLimitsForTesting(1L << 24, 1L << 27, 100_000L);
        storage.refuseTimeSeriesReads = true;
        Response refused = post(Caller.BOB, sim, "region-statistics", JSON, q);
        FieldValuesResourceTest.assertProblem(refused, 413, ProblemType.TOO_LARGE);
        // exactly the regions' decoded bytes: refused at the reservation made before decoding, not at a later one
        assertTrue(refused.asString().contains("needs " + decoded + " bytes of server memory"), refused.asString());
        assertEquals(0, storage.timeSeriesReads.get(), "nothing read");
        assertReservationsReleased();
        // negative control: with the memory for them, the same query is answered
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        store.setTimeSeriesLimitsForTesting(1L << 24, 1L << 27, 100_000L);
        storage.refuseTimeSeriesReads = false;
        post(Caller.BOB, sim, "region-statistics", JSON, q).then().statusCode(200);
        assertReservationsReleased();
    }

    /**
     * Review of #2511, finding 4: statistics of a volume-region or membrane-region variable are refused (the controller
     * would weigh them by the mesh elements of the same index); their time series are served.
     */
    @Test
    public void statisticsOfRegionVariablesAreRefused() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        var region = info.variables().stream().filter(v -> v.kind() == VariableKind.VOLUME_REGION
                || v.kind() == VariableKind.MEMBRANE_REGION).findFirst();
        org.junit.jupiter.api.Assumptions.assumeTrue(region.isPresent(), "the fixture has a region variable");
        storage.refuseTimeSeriesReads = true;
        Response r = post(Caller.BOB, sim, "region-statistics", JSON, regionOf("0", all(info), region.get().name(), 0, 0));
        FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].code", equalTo(FieldValuesMapper.UNSUPPORTED_VARIABLE));
        storage.refuseTimeSeriesReads = false;
        post(Caller.BOB, sim, "time-series", JSON, pointsOf("0", all(info), region.get().name(), 0)).then().statusCode(200);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ refusals

    @Test
    public void malformedQueriesAre400WithoutTouchingStorage() throws Exception {
        KeyValue sim = bobsSimulation();
        Object[][] bodies = {
                {"time-series", "{"},
                {"time-series", new TimeSeriesQuery("0", null, List.of(), null)},
                {"time-series", pointsOf("0", new TimeWindow(2, 1, 1), "C_cyt", 0)},
                {"region-statistics", regionOf("0", new TimeWindow(0, 0, 1), "C_cyt", 5, 4)},
                {"line-scan", new LineScanQuery("0", null, "C_cyt", LineScanSelection.VOLUME, null, null)}};
        for (Object[] body : bodies) {
            storage.touched.set(0);
            Response r = post(Caller.BOB, sim, (String) body[0], JSON, body[1]);
            assertEquals(400, r.statusCode(), body[0] + " " + body[1] + ": " + r.asString());
            assertEquals(0, storage.touched.get(), "a malformed query never touches storage");
        }
    }

    /** Checked against the dataset: unknown variable, index past the array, time past the last: 400, nothing read. */
    @Test
    public void queriesThatDoNotFitTheDatasetAre400() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        storage.refuseTimeSeriesReads = true;
        Object[][] bodies = {
                {"time-series", pointsOf("0", all(info), "nope", 0), FieldValuesMapper.UNKNOWN_NAME},
                {"time-series", pointsOf("0", all(info), "C_cyt", 10_201), "out-of-range"},
                {"time-series", pointsOf("0", new TimeWindow(0, info.times().size(), 1), "C_cyt", 0), "out-of-range"},
                {"line-scan", new LineScanQuery("0", 0, "C_cyt", LineScanSelection.MEMBRANE,
                        new IndexPoints(IndexPoints.KIND, List.of(0), null), null), FieldValuesMapper.WRONG_DOMAIN}};
        for (Object[] body : bodies) {
            Response r = post(Caller.BOB, sim, (String) body[0], JSON, body[1]);
            FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            r.then().body("errors[0].code", equalTo(body[2]));
        }
        assertEquals(0, storage.timeSeriesReads.get());
        assertReservationsReleased();
    }

    @Test
    public void anUnknownMeshIs404() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, "time-series", JSON,
                pointsOf("7", all(info), "C_cyt", 0)), 404, ProblemType.NOT_FOUND);
        assertReservationsReleased();
    }

    /** The first stored volume variable of the dataset. */
    private static String firstVolume(DatasetInfo info) {
        return info.variables().stream().filter(v -> v.kind() == VariableKind.VOLUME && !v.function())
                .map(org.vcell.api.dto.data.DatasetVariable::name).findFirst().orElseThrow();
    }

    /**
     * Chombo (design §0.1 (a), FM-8): served. Values: the sentinel is NaN, never sent as a number; region statistics: the
     * sentinel elements are missing (left out, counted in missingCount), so count + missingCount is the region.
     */
    @Test
    public void chomboIsServedWithTheSentinelMissing() throws Exception {
        use(MeshResourceTest.CHOMBO);
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String v = firstVolume(info);
        int size = 512;
        Integer[] points = java.util.stream.IntStream.range(0, size).filter(i -> i % 7 == 0).boxed().toArray(Integer[]::new);
        TimeSeries ts = timeSeries(sim, ARROW, pointsOf("0", all(info), v, points));
        double[] values = unboxed(ts.series().get(0).values());
        assertTrue(java.util.Arrays.stream(values).noneMatch(x -> x == org.vcell.api.mapping.data.FieldValuesMapper.CHOMBO_SENTINEL),
                "no sentinel on the wire");
        assertTrue(java.util.Arrays.stream(values).anyMatch(Double::isNaN), "the sentinel elements are NaN");
        RegionStatistics rs = regionStatistics(sim, ARROW, regionOf("0", all(info), v, 0, size - 1));
        var region = rs.regions().get(0);
        assertTrue(region.missingCount() > 0 && region.count() > 0, region.toString());
        assertEquals(size, region.count() + region.missingCount());
        assertTrue(region.min().stream().noneMatch(x -> x == null || Double.isNaN(x)), "statistics of the held elements");
        RegionStatistics json = regionStatistics(sim, JSON, regionOf("0", all(info), v, 0, size - 1));
        assertEquals(region.count(), json.regions().get(0).count());
        // the no-value read is counted once per variable, not per region (review finding 2): 64 whole regions of one
        // variable need 64 x size x times plus one size; exactly that is served, one less is 413
        List<RegionStatisticsRequest> many = new ArrayList<>();
        for (int i = 0; i < TimeSeriesMapper.MAX_SERIES; i++) {
            many.add(new RegionStatisticsRequest(v, new ElementRanges(ElementRanges.KIND, List.of(List.of(0, size - 1)))));
        }
        long need = (long) TimeSeriesMapper.MAX_SERIES * size * info.times().size() + size;
        RegionStatisticsQuery q = new RegionStatisticsQuery("0", all(info), many, null);
        store.setTimeSeriesLimitsForTesting(1L << 24, need - 1, 100_000L);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, "region-statistics", JSON, q), 413, ProblemType.TOO_LARGE);
        store.setTimeSeriesLimitsForTesting(1L << 24, need, 100_000L);
        RegionStatistics all64 = regionStatistics(sim, JSON, q);
        assertTrue(all64.regions().stream().allMatch(x -> x.count() == region.count()), "every region the same mask");
        assertReservationsReleased();
    }

    /**
     * Moving boundary (design §0.1 (a)): served a whole block at a time. RPC fails on the same small request (its
     * indexed read opens the results by a bare file name), the negative control; v2's values are the field values.
     */
    @Test
    public void movingBoundaryIsServedWhereRpcFails() throws Exception {
        use(MeshResourceTest.MOVING_BOUNDARY);
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        String v = firstVolume(info);
        TimeSeriesQuery q = pointsOf("0", all(info), v, 0, 9, 18);
        TimeSeries ts = timeSeries(sim, ARROW, q);
        TimeSeriesJobSpec spec = TimeSeriesMapper.toJobSpec(q, info.times(), JOB);
        org.junit.jupiter.api.Assertions.assertThrows(org.vcell.util.DataAccessException.class, () -> rpc().getTimeSeriesValues(NONE,
                MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, spec), "RPC's indexed read fails for moving boundary");
        double[] values = unboxed(ts.series().get(0).values());
        int times = info.times().size();
        int[] idx = {0, 9, 18};
        for (int t = 0; t < times; t++) {
            double[] field = rpc().getSimDataBlock(NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, v,
                    info.times().get(t)).getData();
            for (int p = 0; p < idx.length; p++) {
                assertEquals(Double.doubleToLongBits(field[idx[p]]), Double.doubleToLongBits(values[p * times + t]),
                        "point " + p + " time " + t);
            }
        }
        regionStatistics(sim, JSON, regionOf("0", all(info), v, 0, 20));
        assertReservationsReleased();
    }
    /**
     * FM-20: a point variable's time series is its one value (index 0) at each saved time, read a whole block at a time
     * as every moving boundary series is. RPC's indexed read fails for it as for every moving boundary variable (the
     * negative control), so the values are compared, bit for bit, with RPC's field values ({@code getSimDataBlock}),
     * which RPC answers; the values change over time, so a wrong time would be caught. Index 1 is {@code out-of-range};
     * region statistics and line scans of a point variable stay {@code unsupported-variable}.
     */
    @Test
    public void aPointVariablesTimeSeriesIsItsOneValueAtEachTime() throws Exception {
        use(MeshResourceTest.MOVING_BOUNDARY_POINT);
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        int times = info.times().size();
        for (String v : List.of("posX", "posY")) {
            TimeSeriesQuery q = pointsOf("0", all(info), v, 0);
            TimeSeries fromJson = timeSeries(sim, JSON, q);
            TimeSeries fromArrow = timeSeries(sim, ARROW, q);
            assertEquals(fromJson.series(), fromArrow.series(), v + ": JSON and Arrow");
            TimeSeriesValues series = fromArrow.series().get(0);
            assertEquals(VariableKind.POINT, series.kind(), v);
            assertEquals(1, series.pointCount(), v);
            TimeSeriesJobSpec spec = TimeSeriesMapper.toJobSpec(q, info.times(), JOB);
            org.junit.jupiter.api.Assertions.assertThrows(org.vcell.util.DataAccessException.class, () -> rpc().getTimeSeriesValues(
                    NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, spec), v + ": RPC's indexed read fails");
            double[] values = unboxed(series.values());
            assertEquals(times, values.length, v);
            for (int t = 0; t < times; t++) {
                double[] field = rpc().getSimDataBlock(NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, v,
                        info.times().get(t)).getData();
                assertEquals(1, field.length, v + ": RPC's block is the one value");
                assertEquals(Double.doubleToLongBits(field[0]), Double.doubleToLongBits(values[t]), v + " at time " + t);
            }
            org.junit.jupiter.api.Assertions.assertNotEquals(values[0], values[times - 1], v + " moves");
        }
        Response r = post(Caller.BOB, sim, "time-series", JSON, pointsOf("0", all(info), "posX", 1));
        FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].code", equalTo(org.vcell.api.dto.problem.FieldError.OUT_OF_RANGE))
                .body("errors[0].field", equalTo("series[0].points.indices[0]"));
        r = post(Caller.BOB, sim, "time-series", JSON, new TimeSeriesQuery("0", all(info), List.of(new TimeSeriesRequest(
                "posX", new IndexPoints(IndexPoints.KIND, List.of(0), List.of(0)))), null));
        FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].code", equalTo(FieldValuesMapper.WRONG_DOMAIN));
        r = post(Caller.BOB, sim, "region-statistics", JSON, regionOf("0", all(info), "posX", 0, 0));
        FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].code", equalTo(FieldValuesMapper.UNSUPPORTED_VARIABLE));
        r = post(Caller.BOB, sim, "line-scan", JSON, new LineScanQuery("0", 0, "posX", LineScanSelection.VOLUME,
                new IndexPoints(IndexPoints.KIND, List.of(0, 1), null), null));
        FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].code", equalTo(FieldValuesMapper.UNSUPPORTED_VARIABLE));
        assertReservationsReleased();
    }

    /**
     * A running solver's HDF5 results file the data area cannot read yet (dev, 2026-12-10: a moving boundary run's
     * {@code .h5} had its size and no HDF5 signature over NFS for its first ~30 s, and info answered {@code 500}). While the
     * run is not done, info, the mesh, field values and the time series answer {@code 404 no-results} ("still being
     * written, try again shortly"), as for results not written yet; RPC throws a {@code DataAccessException} for the same
     * file. A run that has ended keeps the {@code 500}. Nothing is cached on that path: once the file is readable, the
     * same requests answer.
     */
    @Test
    public void aRunningResultsFileNotReadableYetIsNoResultsNotA500() throws Exception {
        use(MeshResourceTest.MOVING_BOUNDARY);
        KeyValue ended = bobsSimulation();
        DatasetInfo readable = info(ended);
        String v = firstVolume(readable);
        TimeSeriesQuery q = pointsOf("0", all(readable), v, 0, 9, 18);
        Doc doc = bioModel(NAGIOS);
        rows.insert(doc.owner(), doc.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.RUNNING, SITE, "nodeA", true);
        KeyValue running = doc.simKey();

        Path h5 = storage.file(".h5").toPath();
        byte[] content = Files.readAllBytes(h5);
        java.nio.file.attribute.FileTime written = Files.getLastModifiedTime(h5);
        // as the data area saw the file mid-run: its size, not yet its signature
        Files.write(h5, new byte[content.length]);
        Files.setLastModifiedTime(h5, java.nio.file.attribute.FileTime.fromMillis(written.toMillis() + 60_000L));
        store.clearCachesForTesting();
        org.junit.jupiter.api.Assertions.assertThrows(org.vcell.util.DataAccessException.class,
                () -> rpc().getDataIdentifiers(NONE, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId),
                "RPC D1 fails on the same file");

        String[] gets = {DatasetInfoResourceTest.info(running, 0), MeshResourceTest.mesh(running, 0, "0"),
                FieldValuesResourceTest.fieldValues(running, 0, v, "0", null)};
        for (String path : gets) {
            Response r = as(Caller.BOB, true).get(path);
            MeshResourceTest.assertProblem(r, 404, ProblemType.NO_RESULTS);
            String detail = r.then().extract().path("detail");
            assertTrue(detail.contains("still being written") && detail.contains("Try again shortly"), path + ": " + detail);
        }
        MeshResourceTest.assertProblem(post(Caller.BOB, running, "time-series", JSON, q), 404, ProblemType.NO_RESULTS);

        // a run that has ended has closed its file: unreadable then is a fault
        MeshResourceTest.assertProblem(as(Caller.BOB, true).get(DatasetInfoResourceTest.info(ended, 0)), 500,
                ProblemType.INTERNAL_ERROR);

        // the writer's pages arrive: nothing of the failed reads was kept
        Files.write(h5, content);
        Files.setLastModifiedTime(h5, java.nio.file.attribute.FileTime.fromMillis(written.toMillis() + 120_000L));
        as(Caller.BOB, true).get(DatasetInfoResourceTest.info(running, 0)).then().statusCode(200);
        as(Caller.BOB, true).get(MeshResourceTest.mesh(running, 0, "0")).then().statusCode(200);
        as(Caller.BOB, false).accept(ARROW).get(FieldValuesResourceTest.fieldValues(running, 0, v, "0", null)).then().statusCode(200);
        timeSeries(running, ARROW, q);
        assertReservationsReleased();
    }

    /**
     * The correctness review of the fix above, risk 3: the solver rewrites a moving boundary run's {@code .h5} between
     * info's metadata read and its mesh read, so only the mesh read fails. For a running dataset info must not be
     * answered (and cached, by a version built from {@code .log} and {@code .functions}) without spatial fields: it is
     * {@code no-results}, and the next request, the file readable, has its mesh. A run that has ended keeps info without
     * spatial fields (#2407 review).
     */
    @Test
    public void aRunningMeshUnreadableAfterTheMetadataIsNoResultsNotInfoWithoutAMesh() throws Exception {
        use(MeshResourceTest.MOVING_BOUNDARY);
        KeyValue ended = bobsSimulation();
        Doc doc = bioModel(NAGIOS);
        rows.insert(doc.owner(), doc.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.RUNNING, SITE, "nodeA", true);
        KeyValue running = doc.simKey();
        storage.meshFailure = new org.vcell.util.DataAccessException("mid-write",
                new io.jhdf.exceptions.HdfException("Invalid object header signature"));
        MeshResourceTest.assertProblem(as(Caller.BOB, true).get(DatasetInfoResourceTest.info(running, 0)), 404,
                ProblemType.NO_RESULTS);
        DatasetInfo endedInfo = info(ended);
        assertTrue(endedInfo.meshes() == null || endedInfo.meshes().isEmpty(), "an ended run: info without spatial fields");
        storage.meshFailure = null;
        DatasetInfo info = info(running);
        assertFalse(info.meshes() == null || info.meshes().isEmpty(), "the failed read was not kept: the mesh is listed");
    }
}
