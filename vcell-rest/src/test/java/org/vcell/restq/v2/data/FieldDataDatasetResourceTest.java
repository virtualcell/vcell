package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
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
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshSubdomain;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetVariableMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.DataAccessException;
import org.vcell.util.ISize;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.User;

/**
 * HTTP-level tests of field data read as a dataset (docs/api-v2-field-values-mesh-design.md §2.1 "under {@code {fd}}",
 * §9 step 10; docs/api-v2-dataset-metadata-design.md §2.1 #2, §2.5 row 2): {@code GET /api/v2/data/field-data/{id}/info},
 * {@code …/meshes/{meshId}}, {@code …/volume-elements}, {@code …/membrane-elements} and {@code …/field-values}. Every
 * response is validated against tools/openapi.yaml, except Arrow bodies (read back through the mappers instead).
 *
 * <p>The field data is real: rows written by {@code DatabaseServerImpl.saveFieldDataEDI} and files written by
 * {@code DataSetControllerImpl}, exactly as {@code FieldDataService} writes them: {@code fieldDataCopySim} from the
 * repository's finite volume result fixtures (the "save as field data" of a simulation's results, which copies its
 * {@code .functions} too), and {@code fieldDataAdd} from an image (two channels, three times, including a NaN and an
 * infinity). Storage is a real {@link SimulationStorage} over those files, counted so a refused read can be shown not to
 * touch it. RPC answers come from a separate {@code DataServerImpl} over the same files, as from another pod.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class FieldDataDatasetResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final User FIXTURE_OWNER = MeshResourceTest.FIXTURE_OWNER;
    static final String SITE = "TEST2";
    static final String ARROW = ArrowStream.MEDIA_TYPE;
    static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);
    static final String MISSING = "999999999";

    /** The image field data's grid and channels. */
    static final ISize IMAGE_SIZE = FieldDataFixtures.IMAGE_SIZE;
    static final List<String> CHANNELS = FieldDataFixtures.CHANNELS;
    static final List<Double> IMAGE_TIMES = FieldDataFixtures.IMAGE_TIMES;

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

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private Path root;
    private File primary;
    private CountingStorage storage;
    private DatasetStorage previousStorage;
    private ByteReservations reservations;
    private FieldDataFixtures fixtures;
    private int names;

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
        root = Files.createTempDirectory("field-data-dataset-test");
        primary = Files.createDirectories(root.resolve("primary")).toFile();
        fixtures = new FieldDataFixtures(agroalConnectionFactory, primary);
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        store.setMeshLimitsForTesting(null, null, null);
        storage = new CountingStorage(new SimulationStorage(primary, null, new Cachetable(20 * Cachetable.minute, 10_000_000L)));
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.setMeshLimitsForTesting(null, null, null);
        store.clearCachesForTesting();
        fixtures.deleteRows();
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    // ------------------------------------------------------------------ fixtures: real field data (FieldDataFixtures)

    /** A {@code vc_externaldata} row of {@code owner}, as {@code FieldDataService} writes one; no files. */
    private ExternalDataIdentifier row(User owner) throws Exception {
        return fixtures.row(owner);
    }

    /** Field data of {@code owner} copied from a result fixture's job 0 ({@code fieldDataCopySim}). */
    private ExternalDataIdentifier copied(User owner, String[] fixture) throws Exception {
        return fixtures.copied(owner, fixture);
    }

    /** The image's value of channel {@code c} at time index {@code t}, element {@code i}: distinct for every triple. */
    static double imageValue(int t, int c, int i) {
        return FieldDataFixtures.imageValue(t, c, i);
    }

    /** Field data of {@code owner} from an image ({@code fieldDataAdd}). */
    private ExternalDataIdentifier image(User owner) throws Exception {
        return fixtures.image(owner);
    }

    /** RPC's data service over the same files, its own controller and cache, as a separate pod. */
    private DataServerImpl rpc() throws Exception {
        return fixtures.rpc();
    }

    /** What RPC {@code getMesh} answers for the field data, after Java serialization: what the desktop holds today. */
    private CartesianMesh rpcMesh(ExternalDataIdentifier edi) throws Exception {
        return fixtures.rpcMesh(edi);
    }

    private File file(ExternalDataIdentifier edi, String suffix) {
        return fixtures.file(edi, suffix);
    }

    // ------------------------------------------------------------------ storage, counted

    /** The real storage, counting every call, and able to refuse a field block read. */
    static final class CountingStorage implements DatasetStorage {
        final SimulationStorage real;
        final AtomicInteger touched = new AtomicInteger();
        final AtomicInteger fieldReads = new AtomicInteger();
        final AtomicInteger meshReads = new AtomicInteger();
        volatile boolean refuseFieldReads;

        CountingStorage(SimulationStorage real) {
            this.real = real;
        }

        @Override
        public boolean onPrimary(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.onPrimary(id);
        }

        @Override
        public String fingerprint(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.fingerprint(id);
        }

        @Override
        public StoredMetadata read(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.read(id);
        }

        /** Time series, statistics and line scans read (docs/api-v2-time-series-design.md, build step 4). */
        final AtomicInteger timeSeriesReads = new AtomicInteger();
        /** When set, reading a time series or line scan fails the test's request: the caps come before reading. */
        volatile boolean refuseTimeSeriesReads;

        @Override
        public TimeSeriesPlan timeSeriesPlan(SimResampleInfoProvider id, org.vcell.util.document.TimeSeriesJobSpec spec,
                                             int numTimes, cbit.vcell.solver.AnnotatedFunction[] clientFunctions)
                throws DataAccessException {
            touched.incrementAndGet();
            return real.timeSeriesPlan(id, spec, numTimes, clientFunctions);
        }

        @Override
        public org.vcell.util.document.TimeSeriesJobResults timeSeries(SimResampleInfoProvider id,
                org.vcell.util.document.TimeSeriesJobSpec spec, cbit.vcell.solver.AnnotatedFunction[] clientFunctions,
                cbit.vcell.simdata.DataSetControllerImpl.TimeSeriesRule rule) throws DataAccessException {
            touched.incrementAndGet();
            timeSeriesReads.incrementAndGet();
            if (refuseTimeSeriesReads) {
                throw new AssertionError("a time series was read");
            }
            return real.timeSeries(id, spec, clientFunctions, rule);
        }

        @Override
        public double[] lineScan(SimResampleInfoProvider id, String variable, double time, boolean volumeSelection,
                                 cbit.vcell.math.VariableType selectionType, int[] sampledIndexes, int[] crossings,
                                 cbit.vcell.solver.AnnotatedFunction[] clientFunctions) throws DataAccessException {
            touched.incrementAndGet();
            timeSeriesReads.incrementAndGet();
            if (refuseTimeSeriesReads) {
                throw new AssertionError("a line scan was read");
            }
            return real.lineScan(id, variable, time, volumeSelection, selectionType, sampledIndexes, crossings,
                    clientFunctions);
        }

        @Override
        public CartesianMesh mesh(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            meshReads.incrementAndGet();
            return real.mesh(id);
        }

        @Override
        public String meshFingerprint(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.meshFingerprint(id);
        }

        @Override
        public String timeFingerprint(SimResampleInfoProvider id, double time, boolean function) throws DataAccessException {
            touched.incrementAndGet();
            return real.timeFingerprint(id, time, function);
        }

        @Override
        public FieldDataInputs fieldDataInputs(SimResampleInfoProvider id,
                                               java.util.List<cbit.vcell.field.FieldFunctionArguments> calls)
                throws DataAccessException {
            touched.incrementAndGet();
            return real.fieldDataInputs(id, calls);
        }

        @Override
        public StoredField readField(SimResampleInfoProvider id, String variable, double time, boolean function)
                throws DataAccessException {
            touched.incrementAndGet();
            fieldReads.incrementAndGet();
            if (refuseFieldReads) {
                throw new AssertionError("the field's block was read: " + variable + " at " + time);
            }
            return real.readField(id, variable, time, function);
        }

        @Override
        public StoredField readField(SimResampleInfoProvider id, String variable, double time,
                                     cbit.vcell.solver.AnnotatedFunction[] clientFunctions) throws DataAccessException {
            touched.incrementAndGet();
            fieldReads.incrementAndGet();
            return real.readField(id, variable, time, clientFunctions);
        }
    }

    // ------------------------------------------------------------------ callers and paths

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    private RequestSpecification as(Caller caller) {
        return as(caller, true);
    }

    /** A request as {@code caller}; {@code validated} adds the OpenAPI filter (not for Arrow bodies: it reads them as text). */
    private RequestSpecification as(Caller caller, boolean validated) {
        RequestSpecification spec = validated ? given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC) : given();
        try {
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
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String fd(Object id) {
        return "/api/v2/data/field-data/" + id;
    }

    static String info(Object id) {
        return fd(id) + "/info";
    }

    static String mesh(Object id, String meshId) {
        return fd(id) + "/meshes/" + meshId;
    }

    static String volume(Object id) {
        return mesh(id, "0") + "/volume-elements";
    }

    static String membrane(Object id, String columns) {
        return mesh(id, "0") + "/membrane-elements" + (columns == null ? "" : "?columns=" + columns);
    }

    static String values(Object id, String variable, String timeIndex, String subdomain) {
        StringBuilder query = new StringBuilder();
        for (String[] p : new String[][]{{FieldValuesMapper.VARIABLE_PARAM, variable},
                {FieldValuesMapper.TIME_INDEX_PARAM, timeIndex}, {FieldValuesMapper.SUBDOMAIN_PARAM, subdomain}}) {
            if (p[1] != null) {
                query.append(query.length() == 0 ? "?" : "&").append(p[0]).append('=')
                        .append(URLEncoder.encode(p[1], StandardCharsets.UTF_8));
            }
        }
        return fd(id) + "/field-values" + query;
    }

    /** The five endpoints of one field data set, each with a valid request. */
    static List<String> allEndpoints(Object id, String variable) {
        return List.of(info(id), mesh(id, "0"), volume(id), membrane(id, "inside,outside,region"), values(id, variable, "0", null));
    }

    static void assertProblem(Response response, int status, ProblemType type) {
        DatasetInfoResourceTest.assertProblem(response, status, type);
    }

    static void assertFieldError(Response response, String field, String code) {
        response.then().body("errors[0].field", equalTo(field)).body("errors[0].code", equalTo(code));
    }

    private DatasetInfo infoOf(Caller caller, ExternalDataIdentifier edi) throws Exception {
        return objectMapper.readValue(as(caller).get(info(edi.getKey())).then().statusCode(200).extract().asString(),
                DatasetInfo.class);
    }

    private FieldValues valuesOf(ExternalDataIdentifier edi, String variable, int timeIndex, String subdomain, String accept)
            throws Exception {
        Response r = as(Caller.BOB, !ARROW.equals(accept)).accept(accept)
                .get(values(edi.getKey(), variable, Integer.toString(timeIndex), subdomain));
        assertEquals(200, r.statusCode(), variable + " at " + timeIndex + ": " + r.asString());
        return ARROW.equals(accept)
                ? FieldValuesMapper.fromArrow(new ByteArrayInputStream(r.asByteArray()))
                : objectMapper.readValue(r.asString(), FieldValues.class);
    }

    private void assertReservationsReleased() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((reservations.reservedBytes() != 0 || reservations.openCount() != 0) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, reservations.reservedBytes(), "reserved bytes after the responses ended");
        assertEquals(0, reservations.openCount(), "open reservations after the responses ended");
    }

    // ------------------------------------------------------------------ time series, statistics, line scans (TS-1)

    /**
     * The three POSTs under {@code /field-data/{id}}: a time series of field data copied from FV_2D_101 is its field
     * values at those elements, time by time; region statistics and a line scan answer 200; another user's is 404
     * before storage.
     */
    @Test
    public void timeSeriesOfFieldDataAreItsFieldValues() throws Exception {
        ExternalDataIdentifier edi = copied(NAGIOS, MeshResourceTest.FV_2D_101);
        DatasetInfo info = infoOf(Caller.BOB, edi);
        DatasetVariable v = info.variables().stream().filter(x -> !x.function() && x.kind() == VariableKind.VOLUME)
                .findFirst().orElseThrow();
        String meshId = info.meshes().get(0).meshId();
        int last = info.times().size() - 1;
        // three elements inside the variable's domain (one twice) and one outside, from its field at time 0
        List<Double> first = valuesOf(edi, v.name(), 0, null, "application/json").values();
        List<Integer> in = new java.util.ArrayList<>();
        Integer out = null;
        for (int i = 0; i < first.size() && (in.size() < 3 || out == null); i += 37) {
            if (first.get(i) != null && in.size() < 3) {
                in.add(i);
            } else if (first.get(i) == null && out == null) {
                out = i;
            }
        }
        assertEquals(3, in.size(), "elements inside the domain");
        List<Integer> points = out == null ? List.of(in.get(0), in.get(1), in.get(0), in.get(2))
                : List.of(in.get(0), out, in.get(0), in.get(2));
        var window = new org.vcell.api.dto.data.TimeWindow(0, last, 1);
        var q = new org.vcell.api.dto.data.TimeSeriesQuery(meshId, window, List.of(new org.vcell.api.dto.data.TimeSeriesRequest(
                v.name(), new org.vcell.api.dto.data.IndexPoints(org.vcell.api.dto.data.IndexPoints.KIND, points, null))), null);
        String base = "/api/v2/data/field-data/" + edi.getKey() + "/";
        Response r = as(Caller.BOB).contentType("application/json").body(objectMapper.writeValueAsString(q))
                .post(base + "time-series/query");
        assertEquals(200, r.statusCode(), r.asString());
        var ts = objectMapper.readValue(r.asString(), org.vcell.api.dto.data.TimeSeries.class);
        List<Double> values = ts.series().get(0).values();
        int times = last + 1;
        int compared = 0;
        for (int t = 0; t <= last; t++) {
            List<Double> field = valuesOf(edi, v.name(), t, null, "application/json").values();
            for (int p = 0; p < points.size(); p++) {
                Double f = field.get(points.get(p));
                // outside the variable's domain field values are null (FM-5); a time series gives the stored value, as RPC
                if (f != null) {
                    assertEquals(f, values.get(p * times + t), v.name() + " point " + p + " time " + t);
                    compared++;
                } else {
                    assertTrue(values.get(p * times + t) != null, "a time series has a value outside the domain too");
                }
            }
        }
        assertTrue(compared >= 3 * times, compared + " in-domain comparisons");
        // the saved-time cap (time-series design §5.2) holds for field data too: one time under the window, 413 with it
        if (times >= 2) {
            store.setTimeSeriesLimitsForTesting(1L << 24, 1L << 27, 100_000L, times - 1);
            try {
                Response over = as(Caller.BOB).contentType("application/json").body(objectMapper.writeValueAsString(q))
                        .post(base + "time-series/query");
                assertProblem(over, 413, ProblemType.TOO_LARGE);
                over.then().body("maxTimes", org.hamcrest.Matchers.equalTo(times - 1));
            } finally {
                store.setTimeSeriesLimitsForTesting(null, null, null);
            }
        }
        int a = in.get(0);
        var rq = new org.vcell.api.dto.data.RegionStatisticsQuery(meshId, window, List.of(
                new org.vcell.api.dto.data.RegionStatisticsRequest(v.name(), new org.vcell.api.dto.data.ElementRanges(
                        org.vcell.api.dto.data.ElementRanges.KIND, List.of(List.of(in.get(0), in.get(2)))))), null);
        as(Caller.BOB).contentType("application/json").body(objectMapper.writeValueAsString(rq))
                .post(base + "region-statistics/query").then().statusCode(200);
        var lq = new org.vcell.api.dto.data.LineScanQuery(meshId, last, v.name(), org.vcell.api.dto.data.LineScanSelection.VOLUME,
                new org.vcell.api.dto.data.IndexPoints(org.vcell.api.dto.data.IndexPoints.KIND, List.of(a, a + 1, a + 2), null), null);
        Response line = as(Caller.BOB).contentType("application/json").body(objectMapper.writeValueAsString(lq))
                .post(base + "line-scan/query");
        assertEquals(200, line.statusCode(), line.asString());
        List<Double> field = valuesOf(edi, v.name(), last, null, "application/json").values();
        List<Double> scanned = objectMapper.readValue(line.asString(), org.vcell.api.dto.data.LineScan.class).values();
        for (int j = 0; j < 3; j++) {
            if (field.get(a + j) != null) {
                assertEquals(field.get(a + j), scanned.get(j), "line scan sample " + j);
            }
        }
        ExternalDataIdentifier others = copied(OTHER_OWNER, MeshResourceTest.FV_2D_101);
        int before = storage.touched.get();
        assertProblem(as(Caller.BOB).contentType("application/json").body(objectMapper.writeValueAsString(q))
                .post("/api/v2/data/field-data/" + others.getKey() + "/time-series/query"), 404, ProblemType.NOT_FOUND);
        assertEquals(before, storage.touched.get(), "another's field data: refused before storage");
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ the access matrix (DM §2.5 row 2, DM-17)

    enum Whose { BOBS, OTHERS, MISSING, BOBS_SIMULATION }

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of("anonymous, the owner's field data", Caller.ANONYMOUS, Whose.BOBS, 404),
                Arguments.of("anonymous, another's field data", Caller.ANONYMOUS, Whose.OTHERS, 404),
                Arguments.of("unlinked login, the owner's field data", Caller.UNLINKED_LOGIN, Whose.BOBS, 404),
                Arguments.of("owner", Caller.BOB, Whose.BOBS, 200),
                Arguments.of("other user", Caller.BOB, Whose.OTHERS, 404),
                Arguments.of("admin, not owner (DM-14)", Caller.ALICE, Whose.OTHERS, 200),
                Arguments.of("owner, no such field data", Caller.BOB, Whose.MISSING, 404),
                Arguments.of("admin, no such field data", Caller.ALICE, Whose.MISSING, 404),
                // negative control of the id space: a key of the caller's own simulation is not field data
                Arguments.of("owner, the key of the caller's own simulation", Caller.BOB, Whose.BOBS_SIMULATION, 404));
    }

    /** Each row against all five endpoints: decided before storage, and a refusal is 404, never 403. */
    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, Caller caller, Whose whose, int status) throws Exception {
        Object id = switch (whose) {
            case BOBS -> image(NAGIOS).getKey();
            case OTHERS -> image(OTHER_OWNER).getKey();
            case MISSING -> MISSING;
            case BOBS_SIMULATION -> bobsSimulation();
        };
        int before = storage.touched.get();
        for (String path : allEndpoints(id, CHANNELS.get(0))) {
            Response response = as(caller).get(path);
            if (status == 404) {
                assertProblem(response, 404, ProblemType.NOT_FOUND);
                continue;
            }
            response.then().statusCode(200).contentType("application/json")
                    .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
            assertNotNull(response.header("ETag"), path);
        }
        if (status == 404) {
            assertEquals(before, storage.touched.get(), row + ": a refused read never touches storage");
        }
        assertReservationsReleased();
    }

    private KeyValue bobsSimulation() throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("FieldDataAccess" + (++names));
        BioModel saved = bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(model), null, null);
        return bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), NAGIOS).getSimKeyList()[0];
    }

    // ------------------------------------------------------------------ info (DM #2) equal to RPC D1, D2

    static Stream<String> fixtures() {
        return Stream.of("IMAGE", "COPY_FV_3D_MEMBRANE", "COPY_FV_2D_101");
    }

    private ExternalDataIdentifier fixture(String name) throws Exception {
        return switch (name) {
            case "IMAGE" -> image(NAGIOS);
            case "COPY_FV_3D_MEMBRANE" -> copied(NAGIOS, MeshResourceTest.FV_3D_MEMBRANE);
            case "COPY_FV_2D_101" -> copied(NAGIOS, MeshResourceTest.FV_2D_101);
            default -> throw new IllegalArgumentException(name);
        };
    }

    /**
     * {@code info} is the field data's: its id as {@code simulationId} and {@code dataSimulationId}, job 0, final,
     * finite volume, RPC's times ({@code getDataSetTimes}) and RPC's variables and functions ({@code getDataIdentifiers}
     * with {@code getFunctions}, in D1's order), one mesh; the {@code ETag} is its {@code resultsVersion}. Decided
     * 2026-12-04 (option a): field data copied from a simulation's results lists the copied functions, as RPC does; field
     * data made from an image lists none.
     */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void infoIsTheFieldDatasMetadataAsRpcListsIt(String name) throws Exception {
        ExternalDataIdentifier edi = fixture(name);
        Response response = as(Caller.BOB).get(info(edi.getKey()));
        response.then().statusCode(200);
        DatasetInfo info = objectMapper.readValue(response.asString(), DatasetInfo.class);
        String id = edi.getKey().toString();
        assertEquals(id, info.simulationId(), name);
        assertEquals(id, info.dataSimulationId(), name);
        assertEquals(0, info.jobIndex(), name);
        assertTrue(info.resultsFinal(), name);
        assertEquals(ResultsFormat.FINITE_VOLUME, info.format(), name);
        assertEquals("\"" + info.resultsVersion() + "\"", response.header("ETag"), name);
        DataServerImpl rpc = rpc();
        double[] times = rpc.getDataSetTimes(NAGIOS, edi);
        assertEquals(Arrays.stream(times).boxed().toList(), info.times(), name + ": times");
        DataIdentifier[] d1 = rpc.getDataIdentifiers(NONE, NAGIOS, edi);
        java.util.Map<String, AnnotatedFunction> d3 = Arrays.stream(rpc.getFunctions(NONE, NAGIOS, edi))
                .collect(Collectors.toMap(AnnotatedFunction::getName, f -> f));
        List<DatasetVariable> expected = Arrays.stream(d1)
                .map(d -> DatasetVariableMapper.toDto(d, d.isFunction() ? d3.get(d.getName()) : null)).toList();
        assertEquals(expected, info.variables(), name + ": RPC D1 (with D3's functions), in its order");
        long functions = info.variables().stream().filter(DatasetVariable::function).count();
        if (name.startsWith("COPY")) {
            assertTrue(functions > 0, name + ": the copied functions are listed");
            assertEquals(Arrays.stream(d1).filter(DataIdentifier::isFunction).count(), functions, name);
        } else {
            assertEquals(0, functions, name + ": image field data has no functions");
            assertEquals(0, rpc.getFunctions(NONE, NAGIOS, edi).length, name + ": nor does RPC list any");
            assertEquals(CHANNELS, info.variables().stream().map(DatasetVariable::name).toList());
        }
        assertEquals(1, info.meshes().size(), name);
        assertEquals("0", info.meshes().get(0).meshId(), name);
    }

    // ------------------------------------------------------------------ the mesh (#4-#6) equal to RPC D5

    /** The mesh the desktop rebuilds from #4-#6, JSON and Arrow, is the one RPC {@code getMesh} answers. */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void theMeshTheDesktopRebuildsIsTheMeshRpcAnswers(String name) throws Exception {
        ExternalDataIdentifier edi = fixture(name);
        Object id = edi.getKey();
        CartesianMesh rpc = rpcMesh(edi);
        Mesh mesh = objectMapper.readValue(as(Caller.BOB).get(mesh(id, "0")).then().statusCode(200).extract().asString(), Mesh.class);
        String all = String.join(",", MeshMapper.MEMBRANE_COLUMNS);
        CartesianMesh fromJson = MeshMapper.toCartesianMesh(mesh,
                objectMapper.readValue(as(Caller.BOB).get(volume(id)).asString(), MeshVolumeElements.class),
                objectMapper.readValue(as(Caller.BOB).get(membrane(id, all)).asString(), MeshMembraneElements.class));
        CartesianMesh fromArrow = MeshMapper.toCartesianMesh(mesh,
                MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(arrowBytes(volume(id)))),
                MeshMapper.membraneElementsFromArrow(new ByteArrayInputStream(arrowBytes(membrane(id, all)))));
        for (CartesianMesh v2 : List.of(fromJson, fromArrow)) {
            assertEquals(CartesianMeshFactory.describe(rpc), CartesianMeshFactory.describe(v2), name);
            assertTrue(rpc.compareEqual(v2), name + ": compareEqual");
        }
        DatasetInfo info = infoOf(Caller.BOB, edi);
        assertEquals(rpc.getGeometryDimension(), info.dimension());
        assertEquals(List.of(rpc.getExtent().getX(), rpc.getExtent().getY(), rpc.getExtent().getZ()), info.extent());
        if (name.equals("COPY_FV_3D_MEMBRANE")) {
            assertTrue(rpc.getNumMembraneElements() > 0, "not vacuous: the copy has membrane elements");
        }
        assertReservationsReleased();
    }

    private byte[] arrowBytes(String path) {
        Response r = as(Caller.BOB, false).accept(ARROW).get(path);
        r.then().statusCode(200).contentType(ARROW);
        return r.asByteArray();
    }

    // ------------------------------------------------------------------ field values (#7) equal to RPC D15

    /**
     * Every variable and stored function of every fixture at its first, a middle and its last time, JSON and Arrow,
     * mapped back by the desktop ({@code toSimDataBlock}) is RPC {@code getSimDataBlock} on the
     * {@code ExternalDataIdentifier}, with RPC's block type as {@code kind}: a stored variable at every element, a
     * function inside its domain (FM-5: outside it v2's values are missing, which the desktop fills with 0.0, where RPC
     * has the expression's value); where RPC cannot evaluate a function, v2 does not answer {@code 200} either.
     */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void everyVariableIsTheBlockRpcAnswers(String name) throws Exception {
        ExternalDataIdentifier edi = fixture(name);
        DatasetInfo info = infoOf(Caller.BOB, edi);
        DataServerImpl rpc = rpc();
        double fill = FieldValuesMapper.fillFor(info.format());
        int last = info.times().size() - 1;
        Set<Integer> indexes = new TreeSet<>(List.of(0, last / 2, last));
        CartesianMesh mesh = rpcMesh(edi);
        int compared = 0;
        List<DatasetVariable> fields = info.variables().stream()
                .filter(v -> FieldValuesMapper.FIELD_KINDS.contains(v.kind())).toList();
        for (DatasetVariable v : fields) {
            for (int ti : indexes) {
                double time = info.times().get(ti);
                SimDataBlock block;
                try {
                    block = rpc.getSimDataBlock(NONE, NAGIOS, edi, v.name(), time);
                } catch (DataAccessException e) {
                    assertTrue(v.function(), name + " " + v.name() + ": RPC fails on a stored variable: " + e.getMessage());
                    assertNotEquals(200, as(Caller.BOB, false).get(values(edi.getKey(), v.name(), Integer.toString(ti), null))
                            .statusCode(), name + " " + v.name() + ": RPC fails, v2 answered 200");
                    continue;
                }
                for (String accept : new String[]{"application/json", ARROW}) {
                    String what = name + " " + v.name() + " at " + ti + " " + accept;
                    FieldValues values = valuesOf(edi, v.name(), ti, null, accept);
                    assertEquals(v.name(), values.variable(), what);
                    assertEquals(ti, values.timeIndex(), what);
                    assertEquals(DatasetVariableMapper.kindOf(block.getVariableType()), values.kind(), what);
                    double[] desktop = FieldValuesMapper.toSimDataBlock(values, NAGIOS, edi.getID(), 1L, fill).getData();
                    BitSet outside = v.function() ? FieldValuesMapper.outsideDomain(mesh, values.kind(), v.domain()) : new BitSet();
                    assertNull(FieldValuesResourceTest.difference(block.getData(), desktop, outside), what);
                    compared++;
                }
            }
        }
        assertTrue(compared > 0, name + ": " + compared + " comparisons");
        assertReservationsReleased();
    }

    /**
     * Decided 2026-12-04 (option a): field data copied from a simulation's results serves the copied functions as a
     * simulation serves its stored functions. On the FV_2D_101 copy, every copied function at the first, a middle and
     * the last time, JSON and Arrow, mapped back by the desktop, equals RPC {@code getSimDataBlock} on the
     * {@code ExternalDataIdentifier} inside its domain, with RPC's block type; where RPC fails to evaluate one, v2 does
     * not answer {@code 200} either.
     */
    @Test
    public void everyCopiedFunctionIsTheBlockRpcAnswersInsideItsDomain() throws Exception {
        ExternalDataIdentifier edi = copied(NAGIOS, MeshResourceTest.FV_2D_101);
        DatasetInfo info = infoOf(Caller.BOB, edi);
        DataServerImpl rpc = rpc();
        CartesianMesh mesh = rpcMesh(edi);
        double fill = FieldValuesMapper.fillFor(info.format());
        int last = info.times().size() - 1;
        Set<Integer> indexes = new TreeSet<>(List.of(0, last / 2, last));
        List<DatasetVariable> functions = info.variables().stream()
                .filter(v -> v.function() && FieldValuesMapper.FIELD_KINDS.contains(v.kind())).toList();
        assertFalse(functions.isEmpty(), "the copy has field functions");
        int compared = 0;
        int rpcFailures = 0;
        for (DatasetVariable v : functions) {
            for (int ti : indexes) {
                double time = info.times().get(ti);
                String what = v.name() + " = " + v.expression() + " at " + ti;
                SimDataBlock block;
                try {
                    block = rpc.getSimDataBlock(NONE, NAGIOS, edi, v.name(), time);
                } catch (DataAccessException e) {
                    rpcFailures++;
                    int status = as(Caller.BOB, false).get(values(edi.getKey(), v.name(), Integer.toString(ti), null)).statusCode();
                    assertNotEquals(200, status, what + ": RPC fails (" + e.getMessage() + "), v2 answered 200");
                    continue;
                }
                for (String accept : new String[]{"application/json", ARROW}) {
                    FieldValues values = valuesOf(edi, v.name(), ti, null, accept);
                    assertEquals(DatasetVariableMapper.kindOf(block.getVariableType()), values.kind(), what + " " + accept);
                    double[] desktop = FieldValuesMapper.toSimDataBlock(values, NAGIOS, edi.getID(), 1L, fill).getData();
                    BitSet outside = FieldValuesMapper.outsideDomain(mesh, values.kind(), v.domain());
                    assertNull(FieldValuesResourceTest.difference(block.getData(), desktop, outside), what + " " + accept);
                    compared++;
                }
            }
        }
        assertTrue(compared > 0, compared + " comparisons, " + rpcFailures + " functions RPC could not evaluate");
        assertReservationsReleased();
    }

    /**
     * A function stored with field data that reads field data ({@code vcField}, through the lookup #2427 wired): served
     * as RPC evaluates it. The FV_2D_101 copy gets one more stored function reading its own {@code RanC_cyt} at times 0
     * and 1 as field data (the copy's own row and files, as {@code StoredFieldDataFunctionTest} does for a simulation):
     * at every saved time, JSON and Arrow, RPC's block inside its domain, and 2 RanC_cyt(0) + RanC_cyt(1) + RanC_cyt(t)
     * there, known without RPC.
     */
    @Test
    public void aCopiedFunctionReadingFieldDataIsWhatRpcAnswers() throws Exception {
        ExternalDataIdentifier edi = copied(NAGIOS, MeshResourceTest.FV_2D_101);
        String call = "vcField('" + edi.getName() + "','RanC_cyt',%s,'Volume')";
        Files.writeString(file(edi, ".functions").toPath(), "subdomain1::fieldFn; (((2.0 * " + String.format(call, "0.0")
                + ") + " + String.format(call, "1.0") + ") + RanC_cyt); ; Volume_VariableType; false\n",
                StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
        store.clearCachesForTesting();
        DatasetInfo info = infoOf(Caller.BOB, edi);
        DatasetVariable fn = info.variables().stream().filter(v -> v.name().equals("fieldFn")).findFirst()
                .orElseThrow(() -> new AssertionError("fieldFn is listed"));
        assertTrue(fn.function());
        DataServerImpl rpc = rpc();
        CartesianMesh mesh = rpcMesh(edi);
        BitSet outside = FieldValuesMapper.outsideDomain(mesh, fn.kind(), fn.domain());
        double fill = FieldValuesMapper.fillFor(info.format());
        double[] at0 = rpc.getSimDataBlock(NONE, NAGIOS, edi, "RanC_cyt", info.times().get(0)).getData();
        double[] at1 = rpc.getSimDataBlock(NONE, NAGIOS, edi, "RanC_cyt", 1.0).getData();
        int compared = 0;
        for (int ti = 0; ti < info.times().size(); ti++) {
            double time = info.times().get(ti);
            double[] expected = rpc.getSimDataBlock(NONE, NAGIOS, edi, "fieldFn", time).getData();
            double[] atT = rpc.getSimDataBlock(NONE, NAGIOS, edi, "RanC_cyt", time).getData();
            for (int i = outside.nextClearBit(0); i < expected.length; i = outside.nextClearBit(i + 1)) {
                double known = 2.0 * at0[i] + at1[i] + atT[i];
                assertEquals(known, expected[i], 1e-12 * Math.max(1, Math.abs(known)), "RPC at " + i + ", time " + time);
            }
            for (String accept : new String[]{"application/json", ARROW}) {
                FieldValues values = valuesOf(edi, "fieldFn", ti, null, accept);
                double[] desktop = FieldValuesMapper.toSimDataBlock(values, NAGIOS, edi.getID(), 1L, fill).getData();
                assertNull(FieldValuesResourceTest.difference(expected, desktop, outside), "fieldFn at " + ti + " " + accept);
                compared++;
            }
        }
        assertEquals(2 * info.times().size(), compared);
        assertReservationsReleased();
    }

    /**
     * Negative control of the function comparison: one copied function's values served for another's, and a function's
     * values at the last time served for the first, both differ from RPC's block inside the domain.
     */
    @Test
    public void theFunctionComparisonCatchesAnotherFunctionAndTheWrongTime() throws Exception {
        ExternalDataIdentifier edi = copied(NAGIOS, MeshResourceTest.FV_2D_101);
        DatasetInfo info = infoOf(Caller.BOB, edi);
        DataServerImpl rpc = rpc();
        CartesianMesh mesh = rpcMesh(edi);
        double fill = FieldValuesMapper.fillFor(info.format());
        int last = info.times().size() - 1;
        List<DatasetVariable> volumeFunctions = info.variables().stream()
                .filter(v -> v.function() && v.kind() == VariableKind.VOLUME).toList();
        DatasetVariable changing = null;
        double[] atFirst = null;
        for (DatasetVariable v : volumeFunctions) {
            double[] first = rpc.getSimDataBlock(NONE, NAGIOS, edi, v.name(), info.times().get(0)).getData();
            double[] lastServed = FieldValuesMapper.toSimDataBlock(valuesOf(edi, v.name(), last, null, ARROW), NAGIOS,
                    edi.getID(), 1L, fill).getData();
            if (FieldValuesResourceTest.difference(first, lastServed, FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME,
                    v.domain())) != null) {
                changing = v;
                atFirst = first;
                break;
            }
        }
        assertNotNull(changing, "some copied volume function changes over time, so a wrong time would be caught");
        BitSet outside = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, changing.domain());
        boolean otherDiffers = false;
        for (DatasetVariable other : volumeFunctions) {
            if (other == changing) {
                continue;
            }
            double[] served = FieldValuesMapper.toSimDataBlock(valuesOf(edi, other.name(), 0, null, ARROW), NAGIOS,
                    edi.getID(), 1L, fill).getData();
            if (FieldValuesResourceTest.difference(atFirst, served, outside) != null) {
                otherDiffers = true;
                break;
            }
        }
        assertTrue(otherDiffers || volumeFunctions.size() == 1, "another function's values differ from " + changing.name() + "'s");
        assertReservationsReleased();
    }

    /** The image's values are the ones written: the NaN and the infinity arrive as written, in both representations. */
    @Test
    public void theImagesValuesAreTheOnesWritten() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        for (String accept : new String[]{"application/json", ARROW}) {
            for (int t = 0; t < IMAGE_TIMES.size(); t++) {
                for (int c = 0; c < CHANNELS.size(); c++) {
                    List<Double> served = valuesOf(edi, CHANNELS.get(c), t, null, accept).values();
                    assertEquals(IMAGE_SIZE.getXYZ(), served.size());
                    for (int i = 0; i < served.size(); i++) {
                        assertEquals(imageValue(t, c, i), served.get(i), 0.0, accept + " t" + t + " c" + c + " i" + i);
                    }
                }
            }
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ E2: the caller's own functions (3D viewer data)

    private Response query(Caller caller, ExternalDataIdentifier edi, org.vcell.api.dto.data.FieldValuesQuery q,
                           String accept) throws Exception {
        return as(caller, !ARROW.equals(accept)).contentType("application/json").accept(accept)
                .body(objectMapper.writeValueAsString(q)).post(fd(edi.getKey()) + "/field-values/query");
    }

    /**
     * {@code POST …/field-data/{id}/field-values/query} (docs/api-v2-3d-viewer-data-design.md §4 E2): a function of the
     * caller's own is evaluated over the field data's values, in both representations; a variable of the field data is
     * what the GET answers; it is not cached (no ETag).
     */
    @Test
    public void aQueryEvaluatesTheCallersFunctionOverTheFieldData() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        String c0 = CHANNELS.get(0), c1 = CHANNELS.get(1);
        org.vcell.api.dto.data.FieldValuesQuery q = new org.vcell.api.dto.data.FieldValuesQuery("twice", 1, null,
                List.of(new org.vcell.api.dto.data.FunctionDefinition("twice", "2 * " + c0 + " + " + c1, null, null)));
        for (String accept : new String[]{"application/json", ARROW}) {
            Response r = query(Caller.BOB, edi, q, accept);
            assertEquals(200, r.statusCode(), r.asString());
            assertEquals(null, r.header("ETag"), "a POST is not cached");
            FieldValues served = ARROW.equals(accept) ? FieldValuesMapper.fromArrow(new ByteArrayInputStream(r.asByteArray()))
                    : objectMapper.readValue(r.asString(), FieldValues.class);
            assertEquals(IMAGE_SIZE.getXYZ(), served.values().size());
            for (int i = 0; i < served.values().size(); i++) {
                double expected = 2 * imageValue(1, 0, i) + imageValue(1, 1, i);
                Double got = served.values().get(i);
                if (Double.isNaN(expected)) {
                    assertTrue(got == null || Double.isNaN(got), accept + " i" + i);
                } else {
                    assertEquals(expected, got, 0.0, accept + " i" + i);
                }
            }
        }
        // a variable of the field data: the GET's values
        org.vcell.api.dto.data.FieldValuesQuery plain = new org.vcell.api.dto.data.FieldValuesQuery(c1, 2, null, null);
        assertEquals(valuesOf(edi, c1, 2, null, "application/json").values(),
                objectMapper.readValue(query(Caller.BOB, edi, plain, "application/json").asString(), FieldValues.class).values());
        assertReservationsReleased();
    }

    /** E2's access is the field data's (DM-17): its owner and administrators only; a bad body is 400 before any read. */
    @Test
    public void aQueryIsReadByWhoeverReadsTheFieldDataOnly() throws Exception {
        ExternalDataIdentifier bobs = image(NAGIOS);
        ExternalDataIdentifier others = image(OTHER_OWNER);
        org.vcell.api.dto.data.FieldValuesQuery q = new org.vcell.api.dto.data.FieldValuesQuery(CHANNELS.get(0), 0, null, null);
        assertEquals(200, query(Caller.BOB, bobs, q, "application/json").statusCode());
        assertEquals(200, query(Caller.ALICE, others, q, "application/json").statusCode(), "an administrator");
        DatasetInfoResourceTest.assertProblem(query(Caller.BOB, others, q, "application/json"), 404, ProblemType.NOT_FOUND);
        DatasetInfoResourceTest.assertProblem(query(Caller.ANONYMOUS, bobs, q, "application/json"), 404, ProblemType.NOT_FOUND);
        int touched = storage.touched.get();
        Response bad = query(Caller.BOB, bobs, new org.vcell.api.dto.data.FieldValuesQuery("f", 0, null,
                List.of(new org.vcell.api.dto.data.FunctionDefinition("f", "exec(1)", null, null))), "application/json");
        DatasetInfoResourceTest.assertProblem(bad, 400, ProblemType.VALIDATION_FAILED);
        assertEquals(touched, storage.touched.get(), "refused before any storage read");
        assertReservationsReleased();
    }

    /**
     * Negative controls of the comparison: the last time served for the first, and another field data set's values
     * for this one's, both differ from RPC's block.
     */
    @Test
    public void theComparisonCatchesTheWrongTimeAndTheWrongFieldData() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        ExternalDataIdentifier copy = copied(NAGIOS, MeshResourceTest.FV_2D_101);
        DataServerImpl rpc = rpc();
        double[] first = rpc.getSimDataBlock(NONE, NAGIOS, edi, CHANNELS.get(0), 0.0).getData();
        double[] lastServed = FieldValuesMapper.toSimDataBlock(valuesOf(edi, CHANNELS.get(0), IMAGE_TIMES.size() - 1, null, ARROW),
                NAGIOS, edi.getID(), 1L, 0.0).getData();
        assertNotEquals(null, FieldValuesResourceTest.difference(first, lastServed, new BitSet()));
        double[] otherChannel = FieldValuesMapper.toSimDataBlock(valuesOf(edi, CHANNELS.get(1), 0, null, ARROW),
                NAGIOS, edi.getID(), 1L, 0.0).getData();
        assertNotEquals(null, FieldValuesResourceTest.difference(first, otherChannel, new BitSet()));
        // the copy's variable at time 0 is not the image's
        DatasetInfo copyInfo = infoOf(Caller.BOB, copy);
        String variable = copyInfo.variables().get(0).name();
        double[] copyFirst = rpc.getSimDataBlock(NONE, NAGIOS, copy, variable, copyInfo.times().get(0)).getData();
        assertNotEquals(null, FieldValuesResourceTest.difference(copyFirst, first, new BitSet()));
        assertReservationsReleased();
    }

    /** {@code subdomain=} serves the whole field's values at that subdomain's elements, as on a simulation's results. */
    @Test
    public void aSubdomainIsTheWholeFieldAtItsElements() throws Exception {
        ExternalDataIdentifier edi = copied(NAGIOS, MeshResourceTest.FV_3D_MEMBRANE);
        DatasetInfo info = infoOf(Caller.BOB, edi);
        Mesh mesh = objectMapper.readValue(as(Caller.BOB).get(mesh(edi.getKey(), "0")).asString(), Mesh.class);
        CartesianMesh cartesian = rpcMesh(edi);
        int checked = 0;
        for (DatasetVariable v : info.variables()) {
            if (v.kind() != VariableKind.VOLUME && v.kind() != VariableKind.MEMBRANE) {
                continue;
            }
            List<Double> whole = valuesOf(edi, v.name(), 1, null, "application/json").values();
            for (MeshSubdomain s : mesh.subdomains()) {
                boolean membrane = s.insideSubdomain() != null;
                if (membrane != (v.kind() == VariableKind.MEMBRANE)) {
                    continue;
                }
                int[] elements = FieldValuesMapper.elementsOf(cartesian, v.kind(), s.name());
                List<Double> sub = valuesOf(edi, v.name(), 1, s.name(), ARROW).values();
                assertEquals(elements.length, sub.size(), v.name() + " in " + s.name());
                for (int k = 0; k < elements.length; k++) {
                    assertEquals(whole.get(elements[k]), sub.get(k), v.name() + " in " + s.name() + " at " + elements[k]);
                }
                checked++;
            }
        }
        assertTrue(checked > 0, "some variable has a subdomain");
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ errors (§2.6), as on a simulation's results

    @Test
    public void malformedIdsAreInvalidIdOnEveryEndpoint() {
        for (String bad : List.of("abc", "0123", "-1")) {
            for (String path : allEndpoints(bad, "x")) {
                Response r = as(Caller.BOB).get(path);
                assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
                assertFieldError(r, FieldDataDatasetResource.FIELD_DATA_ID, FieldError.INVALID_ID);
            }
        }
        assertEquals(0, storage.touched.get(), "a malformed request never touches storage");
    }

    /** Every {@code 400} of {@code field-values} and the element tables, with its code and field. */
    @Test
    public void everyValidationErrorHasItsCode() throws Exception {
        ExternalDataIdentifier edi = copied(NAGIOS, MeshResourceTest.FV_3D_MEMBRANE);
        Object id = edi.getKey();
        DatasetInfo info = infoOf(Caller.BOB, edi);
        // the copy's stored variables are membrane variables (r_PM, rf_PM): a compartment is the wrong domain for them
        String variable = info.variables().stream().filter(v -> v.kind() == VariableKind.MEMBRANE).findFirst()
                .orElseThrow().name();
        Mesh mesh = objectMapper.readValue(as(Caller.BOB).get(mesh(id, "0")).asString(), Mesh.class);
        String compartment = mesh.subdomains().stream().filter(s -> s.insideSubdomain() == null).findFirst().orElseThrow().name();
        // before resolution: nothing touches storage
        int before = storage.touched.get();
        String[][] syntax = {
                {values(id, null, "0", null), FieldValuesMapper.VARIABLE_PARAM, FieldError.REQUIRED},
                {values(id, "", "0", null), FieldValuesMapper.VARIABLE_PARAM, FieldError.REQUIRED},
                {values(id, variable, null, null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.REQUIRED},
                {values(id, variable, "1.5", null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {values(id, variable, "0", ""), FieldValuesMapper.SUBDOMAIN_PARAM, FieldError.INVALID_VALUE},
                {values(id, variable, "0", null) + "&variable=" + variable, FieldValuesMapper.VARIABLE_PARAM,
                        FieldError.INVALID_VALUE},
                {membrane(id, null), MeshResource.COLUMNS, FieldError.REQUIRED},
                {membrane(id, "inside,volume"), MeshResource.COLUMNS, FieldValuesMapper.UNKNOWN_NAME}};
        for (String[] c : syntax) {
            Response r = as(Caller.BOB).get(c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, c[1], c[2]);
        }
        assertEquals(before, storage.touched.get(), "a malformed request never touches storage");
        // against the field data
        int last = info.times().size() - 1;
        String[][] semantic = {
                {values(id, variable, Integer.toString(last + 1), null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE},
                {values(id, variable, "-1", null), FieldValuesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE},
                {values(id, "noSuchVariable", "0", null), FieldValuesMapper.VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME},
                {values(id, variable, "0", "noSuchSubdomain"), FieldValuesMapper.SUBDOMAIN_PARAM, FieldValuesMapper.UNKNOWN_NAME},
                {values(id, variable, "0", compartment), FieldValuesMapper.SUBDOMAIN_PARAM, FieldValuesMapper.WRONG_DOMAIN}};
        storage.refuseFieldReads = true;
        for (String[] c : semantic) {
            Response r = as(Caller.BOB).get(c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, c[1], c[2]);
        }
        storage.refuseFieldReads = false;
        assertEquals(0, storage.fieldReads.get(), "refused before any block is read");
        assertReservationsReleased();
    }

    @Test
    public void aMeshTheFieldDataDoesNotHaveIsNotFound() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        Object id = edi.getKey();
        for (String path : List.of(mesh(id, "1"), mesh(id, "1") + "/volume-elements",
                mesh(id, "x") + "/membrane-elements?columns=inside")) {
            assertProblem(as(Caller.BOB).get(path), 404, ProblemType.NOT_FOUND);
        }
    }

    /** A field data row whose files storage does not have: {@code 404 no-results}, on every endpoint. */
    @Test
    public void aRowWithoutFilesIsNoResults() throws Exception {
        ExternalDataIdentifier edi = row(NAGIOS);
        for (String path : allEndpoints(edi.getKey(), "chan0")) {
            assertProblem(as(Caller.BOB).get(path), 404, ProblemType.NO_RESULTS);
        }
        assertEquals(0, storage.fieldReads.get());
        assertEquals(0, storage.meshReads.get());
    }

    @Test
    public void anUnacceptableTypeIs406() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        for (String path : List.of(volume(edi.getKey()), membrane(edi.getKey(), "inside"), values(edi.getKey(), "chan0", "0", null))) {
            as(Caller.BOB).accept("text/csv").get(path).then().statusCode(406)
                    .contentType(Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.ABOUT_BLANK));
        }
    }

    /** The JSON caps are the simulation endpoints': over them {@code 413 too-large}, and Arrow answers. */
    @Test
    public void theJsonFormOverItsCapIs413AndArrowAnswers() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);   // 35 volume elements
        Object id = edi.getKey();
        store.setMeshLimitsForTesting(1L << 24, 30L, ArrowStream.DEFAULT_BATCH_VALUES);
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, 30L, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        for (String path : List.of(volume(id), values(id, "chan0", "0", null))) {
            Response json = as(Caller.BOB).get(path);
            assertProblem(json, 413, ProblemType.TOO_LARGE);
            assertTrue(json.path("detail").toString().contains(ARROW), "names the Arrow media type");
            as(Caller.BOB, false).accept(ARROW).get(path).then().statusCode(200).contentType(ARROW);
        }
        // field-max-values: refused before the block is read
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 30L, 100_000L, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        storage.refuseFieldReads = true;
        assertProblem(as(Caller.BOB, false).accept(ARROW).get(values(id, "chan0", "0", null)), 413, ProblemType.TOO_LARGE);
        storage.refuseFieldReads = false;
        assertReservationsReleased();
    }

    @Test
    public void aStalledStorageIs503WithRetryAfter() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        CountDownLatch storageAnswers = new CountDownLatch(1);
        DataStorageWorkers one = new DataStorageWorkers(1, 1, Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(one);
        store.setStorageForTesting(new SimulationDataStoreTest.StalledStorage(storageAnswers));
        try {
            Response timedOut = as(Caller.BOB).get(values(edi.getKey(), "chan0", "0", null));
            assertProblem(timedOut, 503, ProblemType.SERVICE_UNAVAILABLE);
            timedOut.then().header("Retry-After", equalTo("30"));
        } finally {
            storageAnswers.countDown();
            store.setWorkersForTesting(previousWorkers);
            one.close();
        }
        assertReservationsReleased();
    }

    @Test
    public void anInvalidTokenIs401() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        assertProblem(given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token")
                .get(info(edi.getKey())), 401, ProblemType.NOT_AUTHENTICATED);
    }

    // ------------------------------------------------------------------ ETag revalidation (§5.2, DM-13)

    /** Each endpoint's {@code ETag} revalidates to {@code 304} without reading a block or the mesh. */
    @Test
    public void eachEndpointAnswers304ForItsETagWithoutReading() throws Exception {
        ExternalDataIdentifier edi = copied(NAGIOS, MeshResourceTest.FV_3D_MEMBRANE);
        Object id = edi.getKey();
        String variable = infoOf(Caller.BOB, edi).variables().get(0).name();
        String[][] requests = {{info(id), "application/json"}, {mesh(id, "0"), "application/json"},
                {volume(id), "application/json"}, {volume(id), ARROW},
                {membrane(id, "inside,region"), "application/json"}, {membrane(id, "inside,region"), ARROW},
                {values(id, variable, "1", null), "application/json"}, {values(id, variable, "1", null), ARROW}};
        for (String[] request : requests) {
            String etag = as(Caller.BOB, false).accept(request[1]).get(request[0]).then().statusCode(200).extract().header("ETag");
            int fieldReads = storage.fieldReads.get();
            int meshReads = storage.meshReads.get();
            as(Caller.BOB, !ARROW.equals(request[1])).accept(request[1]).header("If-None-Match", etag).get(request[0])
                    .then().statusCode(304).header("ETag", equalTo(etag))
                    .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL)).body(emptyString());
            assertEquals(fieldReads, storage.fieldReads.get(), request[0] + ": a 304 reads no block");
            if (!request[0].equals(info(id))) {
                // the served checks read the cached info, never the mesh again (the Cachetable holds it)
                assertTrue(storage.meshReads.get() - meshReads <= 1, request[0] + ": a 304 parses no mesh");
            }
            // the other representation does not match this ETag
            boolean bulk = !request[0].equals(info(id)) && !request[0].equals(mesh(id, "0"));
            if (bulk) {
                String other = ARROW.equals(request[1]) ? "application/json" : ARROW;
                as(Caller.BOB, false).accept(other).header("If-None-Match", etag).get(request[0]).then().statusCode(200);
            }
            // If-None-Match: * for one that exists
            as(Caller.BOB, false).accept(request[1]).header("If-None-Match", "*").get(request[0]).then().statusCode(304);
        }
        assertReservationsReleased();
    }

    /** The {@code ETag}s change when the field data's files change: the times' {@code .log}, the mesh, the values' zip. */
    @Test
    public void theETagsChangeWhenTheFilesChange() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        Object id = edi.getKey();
        String[][] requests = {{info(id), ".log"}, {mesh(id, "0"), ".mesh"}, {values(id, "chan0", "1", null), "00.zip"}};
        for (String[] request : requests) {
            String etag = as(Caller.BOB).get(request[0]).then().statusCode(200).extract().header("ETag");
            File f = file(edi, request[1]);
            assertTrue(f.isFile(), f.toString());
            assertTrue(f.setLastModified(f.lastModified() + 10_000));
            store.clearCachesForTesting();
            Response again = as(Caller.BOB).header("If-None-Match", etag).get(request[0]);
            again.then().statusCode(200);
            assertNotEquals(etag, again.header("ETag"), request[0]);
        }
        assertReservationsReleased();
    }

    /** Revalidation runs the access check again: the admin's {@code ETag} gets the owner-only answer for anyone else. */
    @Test
    public void revalidationRunsTheAccessCheck() throws Exception {
        ExternalDataIdentifier others = image(OTHER_OWNER);
        for (String path : List.of(info(others.getKey()), mesh(others.getKey(), "0"), values(others.getKey(), "chan0", "0", null))) {
            String etag = as(Caller.ALICE).get(path).then().statusCode(200).extract().header("ETag");
            assertProblem(as(Caller.BOB).header("If-None-Match", etag).get(path), 404, ProblemType.NOT_FOUND);
            assertProblem(as(Caller.ANONYMOUS).header("If-None-Match", "*").get(path), 404, ProblemType.NOT_FOUND);
        }
        assertReservationsReleased();
    }

    /**
     * A field data set and a simulation never share a cache entry or a version: the same files read as field data and
     * as a simulation's results (negative control of {@code ResolvedDataset.storageKey}) give other {@code ETag}s.
     */
    @Test
    public void fieldDataVersionsAreNotASimulationsVersions() throws Exception {
        ExternalDataIdentifier edi = image(NAGIOS);
        ResolvedDataset asFieldData = ResolvedDataset.ofFieldData(edi);
        ResolvedDataset asSimulation = new ResolvedDataset(edi.getKey(), 0, edi.getKey(), edi.getOwner(), 0, true);
        assertNotEquals(asFieldData.storageKey(), asSimulation.storageKey());
        assertEquals(edi.getKey().toString(), asSimulation.storageKey(), "a simulation's key is unchanged");
        String fingerprint = storage.real.fingerprint(edi);
        assertNotEquals(asFieldData.resultsVersion(fingerprint), asSimulation.resultsVersion(fingerprint));
        assertNotEquals(store.mesh(asFieldData, "0").meshVersion(), store.mesh(asSimulation, "0").meshVersion());
        assertFalse(store.fieldValuesVersion(asFieldData, "chan0", 0, null, org.vcell.restq.v2.arrow.BulkRepresentations.Form.JSON)
                .equals(store.fieldValuesVersion(asSimulation, "chan0", 0, null, org.vcell.restq.v2.arrow.BulkRepresentations.Form.JSON)));
        // and the info answers name the dataset they were asked for
        assertEquals(edi.getKey().toString(), store.datasetInfo(asFieldData).simulationId());
        assertTrue(store.datasetInfo(asSimulation).variables().stream().map(DatasetVariable::name).collect(Collectors.toSet())
                .containsAll(CHANNELS));
    }
}
