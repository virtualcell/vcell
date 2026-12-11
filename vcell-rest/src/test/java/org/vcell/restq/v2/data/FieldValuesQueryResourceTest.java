package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.math.Variable;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.parser.Expression;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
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
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.DatasetVariableMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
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
 * HTTP-level tests of {@code POST …/jobs/{jobIndex}/field-values/query} (docs/api-v2-field-values-mesh-design.md
 * §2.1 #8, §2.6, §4.3, §7.3; build step 7): the GET's access matrix, now for a POST; the client's own functions over
 * every fixture family equal, through the desktop's mapper ({@code queryOf} then {@code toSimDataBlock}), to RPC
 * {@code getSimDataBlock} with the <b>same {@code OutputContext}</b>, in both representations, and failing where RPC
 * fails; every refusal of the body and its functions with its code, before storage or before any block is read; the
 * work limit; the field cache keyed by the functions (a changed function is never served from a cached one); and the
 * reservation released. Every response but an Arrow body is validated against tools/openapi.yaml.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class FieldValuesQueryResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";
    static final String ARROW = ArrowStream.MEDIA_TYPE;
    static final String JSON = "application/json";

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
        root = Files.createTempDirectory("field-values-query-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = limits(FieldReader.DEFAULT_FUNCTION_MAX_WORK);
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

    /** A field reader of the usual limits and this {@code function-max-work}, so the test watches its reservations. */
    private ByteReservations limits(long maxWork) {
        return store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, 100_000L,
                ArrowStream.DEFAULT_BATCH_VALUES, maxWork).reservations();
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
        model.setName("QueryModel" + (++documents));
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

    /** The path of a field-values query. */
    static String query(Object sim, Object job) {
        return "/api/v2/data/simulations/" + sim + "/jobs/" + job + "/field-values/query";
    }

    private DatasetInfo info(KeyValue sim) throws Exception {
        return objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .extract().asString(), DatasetInfo.class);
    }

    private Response post(Caller caller, KeyValue sim, String accept, Object body) throws Exception {
        return as(caller, !ARROW.equals(accept)).contentType(JSON).accept(accept)
                .body(body instanceof String s ? s : objectMapper.writeValueAsString(body)).post(query(sim, 0));
    }

    private FieldValues json(Response r) throws Exception {
        r.then().statusCode(200).contentType(JSON);
        return objectMapper.readValue(r.asString(), FieldValues.class);
    }

    private FieldValues arrow(Response r) throws Exception {
        r.then().statusCode(200).contentType(ARROW);
        return FieldValuesMapper.fromArrow(new ByteArrayInputStream(r.asByteArray()));
    }

    private void assertReservationsReleased() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((reservations.reservedBytes() != 0 || reservations.openCount() != 0) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, reservations.reservedBytes(), "reserved bytes after the responses ended");
        assertEquals(0, reservations.openCount(), "open reservations after the responses ended");
    }

    /** The fixture's first stored volume variable, with a domain or not. */
    private DatasetVariable anyVolumeVariable(DatasetInfo info) {
        return info.variables().stream().filter(v -> !v.function() && v.kind() == VariableKind.VOLUME)
                .findFirst().orElseThrow();
    }

    /** The fixture's first stored volume variable with a domain. */
    private DatasetVariable volumeVariable(DatasetInfo info) {
        return info.variables().stream().filter(v -> !v.function() && v.kind() == VariableKind.VOLUME && v.domain() != null)
                .findFirst().orElseThrow();
    }

    /** A desktop output function, as its {@code OutputContext} holds it. */
    static AnnotatedFunction outputFunction(String name, String expression, String domain, VariableKind kind) throws Exception {
        return new AnnotatedFunction(name, new Expression(expression), domain == null ? null : new Variable.Domain(domain),
                null, DatasetVariableMapper.toVariableType(kind), AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION);
    }

    private static AnnotatedFunction uncheckedOutputFunction(String name, String expression, String domain, VariableKind kind) {
        try {
            return outputFunction(name, expression, domain, kind);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ access (first design §2.5): as the GET

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    /** A POST is held to the GET's read access, row for row: a 404 row never reaches storage. */
    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        String v = "C_cyt";
        FieldValuesQuery q = new FieldValuesQuery("twice", 0, null, List.of(new FunctionDefinition("twice", v + " * 2")));
        Response response = post(c, sim, JSON, q);
        if (status == 404) {
            FieldValuesResourceTest.assertProblem(response, 404, ProblemType.NOT_FOUND);
            assertEquals(0, storage.touched.get(), row + ": a refused read never touches storage");
        } else {
            response.then().statusCode(200).contentType(JSON)
                    .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                    .header("Vary", equalTo(MeshResource.VARY)).header("ETag", nullValue())
                    .body("variable", equalTo("twice")).body("values.size()", equalTo(10_201));
            assertEquals(10_201, arrow(post(c, sim, ARROW, q)).values().size(), row + ": the Arrow form too");
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ equivalence with RPC, the same OutputContext (§7.3)

    static Stream<String> fixtures() {
        return FieldValuesResourceTest.fixtures();
    }

    /**
     * The desktop's own functions for a dataset, built from what its info lists, as a viewer's output functions are: per
     * stored field variable, a function of it and of t on its domain with its kind; a function of another of these (so
     * substitution of the request's own functions is exercised); a function of a stored function; and, beside a
     * membrane, a membrane function of a volume variable's inside and outside values; on the moving boundary fixture,
     * the region-size function that fails on RPC (§1.4).
     */
    static List<AnnotatedFunction> desktopFunctions(DatasetInfo info, CartesianMesh mesh) throws Exception {
        List<AnnotatedFunction> out = new ArrayList<>();
        String firstOwn = null;
        DatasetVariable firstOwnVariable = null;
        for (DatasetVariable v : info.variables()) {
            if (!FieldValuesMapper.FIELD_KINDS.contains(v.kind()) || v.hidden()) {
                continue;
            }
            if (!v.function()) {
                String name = "q_" + v.name();
                out.add(outputFunction(name, v.name() + " * 2.5 + t", v.domain(), v.kind()));
                if (firstOwn == null) {
                    firstOwn = name;
                    firstOwnVariable = v;
                }
            } else if (out.stream().noneMatch(f -> f.getName().startsWith("s_"))) {
                out.add(outputFunction("s_" + v.name(), v.name() + " * 0.5 - 1", v.domain(), v.kind()));
            }
        }
        if (firstOwn != null) {
            out.add(outputFunction("q2", firstOwn + " / 2 + sin(x)", firstOwnVariable.domain(), firstOwnVariable.kind()));
            // three levels: RPC substitutes one and evaluates the rest by looking them up; v2 expands them all
            out.add(outputFunction("q3", "q2 * 1.5 - " + firstOwn, firstOwnVariable.domain(), firstOwnVariable.kind()));
        }
        // a constant on a compartment's regions: evaluated per region where the mesh has them, and over every volume
        // element where it does not (Chombo, moving boundary), as RPC evaluates it, so its kind is the evaluation's
        info.variables().stream().filter(v -> v.kind() == VariableKind.VOLUME_REGION && v.domain() != null).findFirst()
                .ifPresent(v -> out.add(uncheckedOutputFunction("c_region", "1.25", v.domain(), VariableKind.VOLUME_REGION)));
        if (mesh != null && cbit.vcell.solvers.CartesianMeshFactory.subdomainInfo(mesh) != null
                && cbit.vcell.solvers.CartesianMeshFactory.subdomainInfo(mesh).getMembraneSubdomainInfos().length > 0
                && info.format() == ResultsFormat.FINITE_VOLUME) {
            var membrane = cbit.vcell.solvers.CartesianMeshFactory.subdomainInfo(mesh).getMembraneSubdomainInfos()[0];
            String inside = membrane.getInsideCompartmentSubdomainInfo().getName();
            DatasetVariable volume = info.variables().stream().filter(v -> !v.function() && v.kind() == VariableKind.VOLUME
                    && inside.equals(v.domain())).findFirst().orElse(null);
            if (volume != null) {
                out.add(outputFunction("across", volume.name() + "_INSIDE * 3 - " + volume.name() + "_OUTSIDE",
                        membrane.getName(), VariableKind.MEMBRANE));
            }
        }
        if (info.format() == ResultsFormat.MOVING_BOUNDARY) {
            out.add(outputFunction("size", "vcRegionVolume('" + info.variables().stream().filter(v -> v.domain() != null)
                    .findFirst().orElseThrow().domain() + "') * 2", null, VariableKind.VOLUME));
        }
        return out;
    }

    /**
     * §7.3: every function of the desktop's {@code OutputContext} ({@link #desktopFunctions}) at the first, a middle and
     * the last time, asked through {@code FieldValuesMapper.queryOf} with that context, in both representations, mapped
     * back by {@code toSimDataBlock}, equals RPC {@code getSimDataBlock} with the same context inside the function's
     * domain (where FM-5 makes v2 missing and the desktop fills 0.0, RPC evaluated the function anyway). Where RPC
     * fails, v2 does not answer 200. Not vacuous: some function changes between its first and last time.
     */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void theDesktopsFunctionsOverHttpAreWhatRpcAnswersWithTheSameContext(String name) throws Exception {
        use(FieldValuesResourceTest.fixture(name));
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        List<AnnotatedFunction> functions = desktopFunctions(info, mesh);
        assertTrue(functions.size() >= 2, name + ": functions to compare");
        OutputContext context = new OutputContext(functions.toArray(new AnnotatedFunction[0]));
        DataServerImpl rpc = rpc();
        int last = info.times().size() - 1;
        Set<Integer> times = new LinkedHashSet<>(List.of(0, last / 2, last));
        double fill = FieldValuesMapper.fillFor(info.format());
        int compared = 0;
        int rpcFailures = 0;
        int kindsWithoutElements = 0;
        int evaluatedAsAnotherKind = 0;
        boolean someChange = false;
        for (AnnotatedFunction f : functions) {
            double[] first = null;
            for (int ti : times) {
                String what = name + " " + f.getName() + " = " + f.getExpression().infix() + " at " + ti;
                double time = info.times().get(ti);
                FieldValuesQuery q = FieldValuesMapper.queryOf(f.getName(), ti, null, context);
                SimDataBlock expected;
                try {
                    expected = rpc.getSimDataBlock(context, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, f.getName(), time);
                } catch (Exception e) {
                    rpcFailures++;
                    Response r = post(Caller.BOB, sim, JSON, q);
                    assertNotEquals(200, r.statusCode(), what + ": RPC fails (" + e.getMessage() + "), v2 answered 200");
                    FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
                    r.then().body("errors[0].code", equalTo(ClientFunctions.EXPRESSION_REJECTED));
                    continue;
                }
                VariableKind kind = DatasetVariableMapper.kindOf(f.getFunctionType());
                if (FieldReader.expectedValues(mesh, kind) == 0) {
                    // a kind the mesh has no elements of (membrane regions without membranes): RPC sizes the result by
                    // the arguments instead and labels it with their kind; v2 refuses the function's kind
                    kindsWithoutElements++;
                    Response r = post(Caller.BOB, sim, JSON, q);
                    FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
                    r.then().body("errors[0].code", equalTo(FieldError.INVALID_VALUE));
                    assertNotEquals(0, expected.getData().length, what + ": RPC answered values of another kind");
                    continue;
                }
                FieldValues fromJson = json(post(Caller.BOB, sim, JSON, q));
                FieldValues fromArrow = arrow(post(Caller.BOB, sim, ARROW, q));
                assertEquals(FieldValuesResourceTest.withoutVersion(fromJson), FieldValuesResourceTest.withoutVersion(fromArrow),
                        what + ": JSON and Arrow");
                assertEquals(f.getName(), fromJson.variable());
                // the kind evaluation produced, as RPC labels the block (Chombo's c_region: volume, not volume-region)
                assertEquals(DatasetVariableMapper.kindOf(expected.getVariableType()), fromJson.kind(), what + ": kind");
                SimDataBlock desktopBlock = FieldValuesMapper.toSimDataBlock(fromArrow, MeshResourceTest.FIXTURE_OWNER,
                        storage.fixtureId.getID(), 1L, fill);
                assertEquals(expected.getVariableType(), desktopBlock.getVariableType(), what + ": the block's type");
                if (fromJson.kind() != DatasetVariableMapper.kindOf(f.getFunctionType())) {
                    evaluatedAsAnotherKind++;
                }
                double[] desktop = desktopBlock.getData();
                String domain = f.getDomain() == null ? null : f.getDomain().getName();
                BitSet outside = FieldValuesMapper.outsideDomain(mesh, fromJson.kind(), domain);
                String difference = FieldValuesResourceTest.difference(expected.getData(), desktop, outside);
                assertEquals(null, difference, what);
                if (first == null) {
                    first = desktop;
                } else if (FieldValuesResourceTest.difference(first, desktop, new BitSet()) != null) {
                    someChange = true;
                }
                compared++;
            }
        }
        assertTrue(compared > 0, name + ": compared some functions");
        assertTrue(someChange, name + ": some function changes over time");
        if (name.equals("MOVING_BOUNDARY")) {
            assertTrue(rpcFailures > 0, "the moving boundary fixture's region-size function fails on RPC (§1.4)");
        }
        if (name.equals("CHOMBO")) {
            // not vacuous: c_region, a constant declared volume-region, is evaluated over every volume element
            assertTrue(evaluatedAsAnotherKind >= 3, "Chombo's c_region is served as a volume field: " + evaluatedAsAnotherKind);
        }
        // step 7's review: evaluating X_INSIDE/X_OUTSIDE no longer adds them to the dataset's shared identifiers, which
        // every later caller's D1 and info then listed (the RPC reads above bound them on their own controller, these
        // on the store's)
        assertEquals(List.of(), besideMembraneNames(storage.real.read(storage.fixtureId).identifiers), name + ": D1");
        store.clearCachesForTesting();
        assertEquals(List.of(), besideMembraneNames(info(sim).variables().stream().map(DatasetVariableMapper::toDataIdentifier)
                .toArray(cbit.vcell.simdata.DataIdentifier[]::new)), name + ": info");
        assertReservationsReleased();
    }

    /** The identifiers named X_INSIDE or X_OUTSIDE. */
    static List<String> besideMembraneNames(cbit.vcell.simdata.DataIdentifier[] identifiers) {
        return Arrays.stream(identifiers).map(cbit.vcell.simdata.DataIdentifier::getName)
                .filter(n -> n.endsWith("_INSIDE") || n.endsWith("_OUTSIDE")).toList();
    }

    /**
     * Negative control of that check: the results' D1 answered with a beside-membrane name (as a binding added one
     * before step 7's review) is caught by {@link #besideMembraneNames}, and {@code info} leaves it out.
     */
    @Test
    public void aBesideMembraneIdentifierIsNotListedByInfo() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetVariable v = anyVolumeVariable(info(sim));
        storage.metadataEdit = m -> {
            cbit.vcell.simdata.DataIdentifier[] ids = Arrays.copyOf(m.identifiers, m.identifiers.length + 1);
            ids[ids.length - 1] = new cbit.vcell.simdata.DataIdentifier(v.name() + "_INSIDE",
                    cbit.vcell.math.VariableType.VOLUME, null, false, v.name() + "_INSIDE");
            return new DatasetStorage.StoredMetadata(m.format, m.times, ids, m.functions, m.particles, m.nfsimMolecularConfigurations);
        };
        assertEquals(List.of(v.name() + "_INSIDE"), besideMembraneNames(storage.read(storage.fixtureId).identifiers));
        store.clearCachesForTesting();
        DatasetInfo info = info(sim);
        assertTrue(info.variables().stream().noneMatch(x -> x.name().equals(v.name() + "_INSIDE")));
        assertTrue(info.variables().stream().anyMatch(x -> x.name().equals(v.name())));
    }

    /**
     * Negative control of the comparison: the same function name with another expression (another context) differs from
     * RPC's answer; and the field cache, which keys a client function by the hash of the query's functions, never serves
     * the first expression's values for the second.
     */
    @Test
    public void anotherContextGivesOtherValuesAndIsNotServedFromTheCache() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable v = volumeVariable(info);
        AnnotatedFunction twice = outputFunction("f", v.name() + " * 2", v.domain(), VariableKind.VOLUME);
        AnnotatedFunction thrice = outputFunction("f", v.name() + " * 3", v.domain(), VariableKind.VOLUME);
        int ti = info.times().size() - 1;
        double time = info.times().get(ti);
        OutputContext a = new OutputContext(new AnnotatedFunction[]{twice});
        OutputContext b = new OutputContext(new AnnotatedFunction[]{thrice});
        double[] rpcA = rpc().getSimDataBlock(a, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId, "f", time).getData();
        FieldValues va = arrow(post(Caller.BOB, sim, ARROW, FieldValuesMapper.queryOf("f", ti, null, a)));
        FieldValues vb = arrow(post(Caller.BOB, sim, ARROW, FieldValuesMapper.queryOf("f", ti, null, b)));
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        BitSet outside = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, v.domain());
        double[] desktopA = FieldValuesMapper.toSimDataBlock(va, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId.getID(), 1L, 0.0).getData();
        double[] desktopB = FieldValuesMapper.toSimDataBlock(vb, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId.getID(), 1L, 0.0).getData();
        assertEquals(null, FieldValuesResourceTest.difference(rpcA, desktopA, outside), "the first context is RPC's");
        assertNotEquals(null, FieldValuesResourceTest.difference(rpcA, desktopB, outside),
                "the other context's values differ from the first's (the comparison can fail)");
        assertNotEquals(va.valuesVersion(), vb.valuesVersion());
        assertEquals(2, storage.fieldReads.get(), "each expression evaluated once, neither from the other's cache entry");
        // the same body again is the cache's answer
        FieldValues again = arrow(post(Caller.BOB, sim, ARROW, FieldValuesMapper.queryOf("f", ti, null, a)));
        assertEquals(va, again);
        assertEquals(2, storage.fieldReads.get(), "a repeated query is served from the field cache");
        assertReservationsReleased();
    }

    /** A query for a stored variable, whatever functions it defines, is the GET's read: the same values and cache entry. */
    @Test
    public void aStoredVariableIsTheGetsRead() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable v = volumeVariable(info);
        FieldValues get = objectMapper.readValue(as(Caller.BOB).get(FieldValuesResourceTest.fieldValues(sim, 0, v.name(), "1", null))
                .then().statusCode(200).extract().asString(), FieldValues.class);
        int reads = storage.fieldReads.get();
        FieldValues posted = json(post(Caller.BOB, sim, JSON, new FieldValuesQuery(v.name(), 1, null,
                List.of(new FunctionDefinition("unused", v.name() + " + 1")))));
        assertEquals(get, posted);
        assertEquals(reads, storage.fieldReads.get(), "served from the GET's cache entry");
        // and a subdomain, as the GET's
        FieldValues sub = json(post(Caller.BOB, sim, JSON, new FieldValuesQuery(v.name(), 1, v.domain(), null)));
        assertEquals(v.domain(), sub.subdomain());
        assertReservationsReleased();
    }

    /** §2.4: {@code subdomain} of a client function is the whole function at that subdomain's elements. */
    @Test
    public void aClientFunctionsSubdomainIsTheWholeAtItsElements() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable v = volumeVariable(info);
        List<FunctionDefinition> fs = List.of(new FunctionDefinition("g", v.name() + " - t", v.domain(), VariableKind.VOLUME));
        FieldValues whole = json(post(Caller.BOB, sim, JSON, new FieldValuesQuery("g", 1, null, fs)));
        FieldValues sub = json(post(Caller.BOB, sim, JSON, new FieldValuesQuery("g", 1, v.domain(), fs)));
        int[] elements = FieldValuesMapper.elementsOf(storage.real.mesh(storage.fixtureId), VariableKind.VOLUME, v.domain());
        assertEquals(elements.length, sub.values().size());
        for (int i = 0; i < elements.length; i++) {
            assertEquals(whole.values().get(elements[i]), sub.values().get(i));
        }
        assertTrue(whole.values().contains(null), "outside its domain the function is missing (FM-5)");
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ refusals (§2.6)

    /** The body and each function, refused before the dataset is resolved: storage is never touched. */
    @Test
    public void malformedQueriesAre400WithoutTouchingStorage() throws Exception {
        KeyValue sim = bobsSimulation();
        List<FunctionDefinition> many = new ArrayList<>();
        for (int i = 0; i <= ClientFunctions.MAX_FUNCTIONS; i++) {
            many.add(new FunctionDefinition("f" + i, "C_cyt + " + i));
        }
        Object[][] cases = {
                {new FieldValuesQuery(null, 0, null, null), "variable", FieldError.REQUIRED},
                {"{\"variable\":\"C_cyt\"}", "timeIndex", FieldError.REQUIRED},
                {new FieldValuesQuery("C_cyt", 0, "", null), "subdomain", FieldError.INVALID_VALUE},
                {new FieldValuesQuery("f50", 0, null, many), "functions", ClientFunctions.TOO_MANY},
                {query1("g", "C_cyt +"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {query1("g", "vcField('secret', 'v', 0.0, 'Volume')"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {query1("g", "Runtime(1)"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {query1("g", "(".repeat(20_000) + "C_cyt" + ")".repeat(20_000)), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {query1("t", "1"), "functions[0].name", FieldError.INVALID_VALUE},
                {new FieldValuesQuery("g", 0, null, List.of(new FunctionDefinition("g", "1"), new FunctionDefinition("g", "2"))),
                        "functions[1].name", FieldError.DUPLICATE},
                {new FieldValuesQuery("g", 0, null, List.of(new FunctionDefinition("g", "1", null, VariableKind.POST_PROCESSING))),
                        "functions[0].kind", FieldError.INVALID_VALUE},
        };
        for (Object[] c : cases) {
            Response r = post(Caller.BOB, sim, JSON, c[0]);
            FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            FieldValuesResourceTest.assertFieldError(r, (String) c[1], (String) c[2]);
        }
        // not JSON of this shape: the framework's 400
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, JSON, "{\"variable\": "), 400, ProblemType.BAD_REQUEST);
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, sim, JSON, "{\"variable\":\"g\",\"timeIndex\":\"first\"}"),
                400, ProblemType.BAD_REQUEST);
        // the path's ids, as the GET's
        Response badId = as(Caller.BOB).contentType(JSON).body(objectMapper.writeValueAsString(query1("g", "1"))).post(query("abc", 0));
        FieldValuesResourceTest.assertProblem(badId, 400, ProblemType.VALIDATION_FAILED);
        FieldValuesResourceTest.assertFieldError(badId, "simulationId", FieldError.INVALID_ID);
        assertEquals(0, storage.touched.get(), "a malformed query never touches storage");
    }

    private static FieldValuesQuery query1(String name, String expression) {
        return new FieldValuesQuery(name, 0, null, List.of(new FunctionDefinition(name, expression)));
    }

    /**
     * §4.3: a body over 64 KB is {@code 413 request-too-large} (CD-106, lead architect 2026-12-10: every size cap answers
     * 413; it was {@code 400 too-many}): refused by its {@code Content-Length} before it is read; the bytes read are
     * checked again after the read, in case the length understated the body. A body sent without a length (chunked) is
     * {@code 411}, never read. Just under the limit is read.
     */
    @Test
    public void aBodyOver64KbIs413() throws Exception {
        KeyValue sim = bobsSimulation();
        String padding = " ".repeat(ClientFunctions.MAX_BODY_BYTES);
        String big = "{\"variable\":\"g\",\"timeIndex\":0,\"functions\":[{\"name\":\"g\",\"expression\":\"C_cyt" + padding + "\"}]}";
        Response withLength = post(Caller.BOB, sim, JSON, big);
        FieldValuesResourceTest.assertProblem(withLength, 413, ProblemType.REQUEST_TOO_LARGE);
        FieldValuesResourceTest.assertFieldError(withLength, "body", ClientFunctions.TOO_MANY);
        assertEquals(0, storage.touched.get(), "refused before storage");
        String fits = "{\"variable\":\"g\",\"timeIndex\":0,\"functions\":[{\"name\":\"g\",\"expression\":\"C_cyt"
                + " ".repeat(ClientFunctions.MAX_BODY_BYTES - 200) + "\"}]}";
        json(post(Caller.BOB, sim, JSON, fits));
        assertReservationsReleased();
    }

    /**
     * Step 7's review: the limits hold <b>before the body is read</b>. Over a raw socket, the headers alone, with no body
     * sent: a {@code Content-Length} over 64 KB is answered {@code 413 request-too-large} and a chunked body {@code 411} at once.
     * Without the pre-read filter (the negative control this test is) the server would wait for the body and the
     * socket read would time out, failing the test; a length within the limit (the third case) is indeed waited for.
     */
    @Test
    public void theBodyLimitsHoldBeforeTheBodyIsRead() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);   // anonymous: no token on the socket
        String path = query(sim, 0);
        String over = rawStatus("POST " + path + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                + "Content-Length: " + (ClientFunctions.MAX_BODY_BYTES + 1) + "\r\n\r\n");
        assertTrue(over.startsWith("HTTP/1.1 413"), over);
        String chunked = rawStatus("POST " + path + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n");
        assertTrue(chunked.startsWith("HTTP/1.1 411"), chunked);
        String within = rawStatus("POST " + path + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                + "Content-Length: 100\r\n\r\n");
        assertEquals("timeout", within, "a body within the limit is waited for: the server reads it");
        assertEquals(0, storage.touched.get(), "refused before storage");
    }

    /**
     * #2422 re-review: the path forms the router may send to the endpoint. For a trailing slash and a matrix parameter,
     * whatever a small valid body gets (200 when the router serves the variant), an over-limit {@code Content-Length}
     * is refused before the body is read (400 at once, not a read that times out) whenever the variant is served.
     * Negative control: {@code isQueryPath} without normalization does not match these forms (so the filter would let a
     * served variant past).
     */
    @Test
    public void theBodyLimitsHoldForEveryPathFormTheEndpointServes() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        String body = objectMapper.writeValueAsString(query1("g", "C_cyt * 2"));
        int served = 0;
        for (String path : List.of(query(sim, 0) + "/", query(sim, 0) + ";x=1", query(sim, 0))) {
            int status = given().contentType(JSON).accept(JSON).body(body).post(path).statusCode();
            System.out.println("step 7 re-review: POST " + path.substring(path.lastIndexOf("/field-values")) + " -> " + status);
            String over = rawStatus("POST " + path + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                    + "Content-Length: " + (ClientFunctions.MAX_BODY_BYTES + 1) + "\r\n\r\n");
            if (status == 200) {
                served++;
                assertTrue(over.startsWith("HTTP/1.1 413"), path + " is served, so its body limit holds before reading: " + over);
            } else {
                assertNotEquals("timeout", over, path + " is not served, and is not read either");
            }
        }
        assertTrue(served >= 1, "the plain path is served");
        assertTrue(FieldValuesQueryBodyLimit.isQueryPath("/api/v2/data/simulations/1/jobs/0/field-values/query/"));
        assertTrue(FieldValuesQueryBodyLimit.isQueryPath("/api/v2/data/simulations/1/jobs/0/field-values/query;x=1"));
        assertTrue(FieldValuesQueryBodyLimit.isQueryPath("/api/v2/data/simulations/1/jobs/0;j=2/field-values;a=b/query;x=1/"));
        assertTrue(!FieldValuesQueryBodyLimit.isQueryPath("/api/v2/data/simulations/1/jobs/0/field-values"));
        // the control: the comparison this filter made before normalizing
        java.util.function.Predicate<String> before = p -> p.endsWith(FieldValuesQueryBodyLimit.SUFFIX) && p.contains("/data/simulations/");
        assertTrue(!before.test("/api/v2/data/simulations/1/jobs/0/field-values/query/")
                && !before.test("/api/v2/data/simulations/1/jobs/0/field-values/query;x=1"));
    }

    /** The status line the server answers to {@code head} sent alone on a socket within 3 s, or "timeout". */
    String rawStatus(String head) throws Exception {
        try (java.net.Socket socket = new java.net.Socket("localhost", testPort)) {
            socket.setSoTimeout(3_000);
            socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),
                    StandardCharsets.US_ASCII));
            try {
                String line = in.readLine();
                return line == null ? "closed" : line;
            } catch (java.net.SocketTimeoutException e) {
                return "timeout";
            }
        }
    }

    /**
     * Refused against the dataset (names, symbols, cycles), its mesh (domains) and the work limit, all before any block is
     * read; and a function storage cannot evaluate (a region size the results do not store) is 400, not 500.
     */
    @Test
    public void functionsTheDatasetCannotAnswerAre400BeforeAnyBlockIsRead() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable v = volumeVariable(info);
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        String membrane = cbit.vcell.solvers.CartesianMeshFactory.subdomainInfo(mesh).getMembraneSubdomainInfos()[0].getName();
        Object[][] cases = {
                {query1(v.name(), "1"), "functions[0].name", FieldError.DUPLICATE},
                {query1("g", "no_such_variable * 2"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {new FieldValuesQuery("a", 0, null, List.of(new FunctionDefinition("a", "b + 1"), new FunctionDefinition("b", "a + 1"))),
                        "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {new FieldValuesQuery("g", 0, null, List.of(new FunctionDefinition("g", v.name(), "no_such_domain", VariableKind.VOLUME))),
                        "functions[0].domain", FieldValuesMapper.UNKNOWN_NAME},
                {new FieldValuesQuery("g", 0, null, List.of(new FunctionDefinition("g", v.name(), membrane, VariableKind.VOLUME))),
                        "functions[0].domain", FieldValuesMapper.WRONG_DOMAIN},
                {new FieldValuesQuery("g", info.times().size(), null, List.of(new FunctionDefinition("g", v.name()))),
                        "timeIndex", FieldError.OUT_OF_RANGE},
                {new FieldValuesQuery("nothing", 0, null, List.of(new FunctionDefinition("g", v.name()))),
                        "variable", FieldValuesMapper.UNKNOWN_NAME},
                {new FieldValuesQuery("g", 0, membrane, List.of(new FunctionDefinition("g", v.name()))),
                        "subdomain", FieldValuesMapper.WRONG_DOMAIN},
        };
        for (Object[] c : cases) {
            Response r = post(Caller.BOB, sim, JSON, c[0]);
            FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            FieldValuesResourceTest.assertFieldError(r, (String) c[1], (String) c[2]);
        }
        assertEquals(0, storage.fieldReads.get(), "refused before any block is read");
        // a membrane function's region size of a subdomain the results do not have (vcRegionVolume_no_such_subdomain):
        // storage cannot bind it, which is the expression's fault (a volume function's vcRegionVolume(...) is the
        // stored vcRegionVolume whatever it names, as on RPC)
        Response unbound = post(Caller.BOB, sim, JSON, new FieldValuesQuery("g", 0, null, List.of(new FunctionDefinition(
                "g", "vcRegionVolume('no_such_subdomain') + 1", null, VariableKind.MEMBRANE))));
        assertEquals(400, unbound.statusCode(), unbound.asString());
        FieldValuesResourceTest.assertFieldError(unbound, "variable", ClientFunctions.EXPRESSION_REJECTED);
        assertReservationsReleased();
    }

    /**
     * {@code function-max-work}: the evaluation's work over the limit is {@code 413 too-large} (CD-12; it was
     * {@code 400 too-many}), like the time-series work limit, before any block is read; the
     * same query fits a limit of exactly its work. The work counts (step 7's review) the operations at every value
     * (10,201 values; {@code C_cyt * 2 + t} is 5 operations), the argument blocks read, and the stored functions
     * re-read and re-bound once per lookup: the negative control is that a limit of operations × values alone, the
     * first estimate, is now refused.
     */
    @Test
    public void theWorkLimitIsCheckedBeforeAnyBlockIsRead() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable v = volumeVariable(info);
        FieldValuesQuery q = query1("g", v.name() + " * 2 + t");
        ClientFunctions.Resolved resolved = ClientFunctions.resolve(info, q);
        DatasetVariable g = resolved.info().variables().stream().filter(x -> x.name().equals("g")).findFirst().orElseThrow();
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        long work = FieldReader.evaluationWork(resolved, "g", VariableKind.VOLUME, 10_201,
                FieldReader.argumentSizes(resolved.info(), g, mesh, 10_201), mesh);
        assertTrue(work > 5L * 10_201 + 10_201, "reads and re-binding are counted: " + work);
        for (long limit : new long[]{5L * 10_201, work - 1}) {
            reservations = limits(limit);
            Response refused = post(Caller.BOB, sim, JSON, q);
            FieldValuesResourceTest.assertProblem(refused, 413, ProblemType.TOO_LARGE);
            assertTrue(refused.jsonPath().getString("detail").contains("Simplify the function"), refused.asString());
        }
        assertEquals(0, storage.fieldReads.get(), "refused before any block is read");
        reservations = limits(work);
        json(post(Caller.BOB, sim, JSON, q));
        assertEquals(1, storage.fieldReads.get());
        assertReservationsReleased();
    }

    /**
     * The complexity limit ({@value ClientFunctions#MAX_NODES} operations, {@value ClientFunctions#MAX_DEPTH} levels,
     * with the functions a function uses substituted) is a work cap: {@code 413 too-large} (lead architect 2026-12-10,
     * CD-106; it was {@code 400 too-many}), with the function's field and code {@code too-many} in {@code errors}, both
     * for one expression over it (checked before resolution) and for one that is over it only once its functions are
     * substituted (checked in resolution). Negative control: on master both were {@code 400 validation-failed}. Just
     * under the limit is served.
     */
    @Test
    public void aFunctionOverTheComplexityLimitIs413() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetVariable v = volumeVariable(info(sim));
        // "+name" tokens without spaces keep the bodies under the 64 KB body cap (else that 413 would answer first)
        assertTrue(v.name().length() <= 8, v.name());
        String own = v.name() + ("+" + v.name()).repeat(ClientFunctions.MAX_NODES / 2 + 1);
        Response big = post(Caller.BOB, sim, JSON, query1("g", own));
        FieldValuesResourceTest.assertProblem(big, 413, ProblemType.TOO_LARGE);
        assertEquals("functions[0].expression", big.jsonPath().getString("errors[0].field"));
        assertEquals(ClientFunctions.TOO_MANY, big.jsonPath().getString("errors[0].code"));
        // each under the limit alone; h = f + f + f + f is over it with f substituted
        String half = v.name() + ("+" + v.name()).repeat(ClientFunctions.MAX_NODES / 6);
        FieldValuesQuery substituted = new FieldValuesQuery("h", 0, null, List.of(new FunctionDefinition("f", half),
                new FunctionDefinition("h", "f + f + f + f")));
        Response expanded = post(Caller.BOB, sim, JSON, substituted);
        FieldValuesResourceTest.assertProblem(expanded, 413, ProblemType.TOO_LARGE);
        assertEquals(ClientFunctions.TOO_MANY, expanded.jsonPath().getString("errors[0].code"));
        assertEquals(0, storage.fieldReads.get(), "refused before any block is read");
        json(post(Caller.BOB, sim, JSON, query1("g", v.name() + ("+" + v.name()).repeat(ClientFunctions.MAX_NODES / 2 - 1))));
        assertReservationsReleased();
    }

    /**
     * The membrane-region scan is counted: a membrane-region function with {@code _INSIDE}/{@code _OUTSIDE} arguments
     * makes evaluation look, per region and per such argument, through the membrane elements (regions × membrane
     * elements × arguments); the same function without them does not.
     */
    @Test
    public void theMembraneRegionScanIsCounted() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable region = info.variables().stream().filter(x -> !x.function() && x.kind() == VariableKind.VOLUME_REGION)
                .findFirst().orElse(null);
        DatasetVariable volume = anyVolumeVariable(info);
        String base = region != null ? region.name() : volume.name();
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        long regions = FieldReader.expectedValues(mesh, VariableKind.MEMBRANE_REGION);
        long membrane = FieldReader.expectedValues(mesh, VariableKind.MEMBRANE);
        assertTrue(regions > 0 && membrane > 0);
        long[] work = new long[2];
        String[] expressions = {base + "_INSIDE - " + base + "_OUTSIDE", base + " * 2"};
        for (int i = 0; i < 2; i++) {
            FieldValuesQuery q = new FieldValuesQuery("m", 0, null, List.of(new FunctionDefinition("m", expressions[i],
                    null, VariableKind.MEMBRANE_REGION)));
            ClientFunctions.Resolved r = ClientFunctions.resolve(info, q);
            assertEquals(List.of(), r.errors());
            work[i] = FieldReader.evaluationWork(r, "m", VariableKind.MEMBRANE_REGION, regions, new long[0], mesh);
        }
        assertTrue(work[0] >= regions * membrane * 2, "the scan of two beside-membrane arguments: " + work[0]);
        assertTrue(work[1] < regions * membrane, "no scan without them: " + work[1]);
    }

    @Test
    public void anUnacceptableTypeIs406AndAnotherBodyTypeIs415() throws Exception {
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).contentType(JSON).accept("text/csv").body(objectMapper.writeValueAsString(query1("g", "C_cyt")))
                .post(query(sim, 0)).then().statusCode(406);
        as(Caller.BOB).contentType("text/plain").accept(JSON).body("C_cyt * 2").post(query(sim, 0)).then().statusCode(415);
        assertEquals(0, storage.fieldReads.get());
    }

    @Test
    public void noJobRowIsNoResultsWithoutTouchingStorage() throws Exception {
        Doc doc = bioModel(NAGIOS);
        store.setStorageForTesting(new SimulationDataStoreTest.UntouchableStorage());
        FieldValuesResourceTest.assertProblem(post(Caller.BOB, doc.simKey(), JSON, query1("g", "C_cyt * 2")), 404,
                ProblemType.NO_RESULTS);
    }

    /** §4.3: no byte reservation free is 503 at once; a client function's arguments are part of what it reserves. */
    @Test
    public void noReservationFreeIs503() throws Exception {
        KeyValue sim = bobsSimulation();
        FieldValuesQuery q = query1("g", "C_cyt * 2 + C_cyt");
        ByteReservations.Reservation others = reservations.open("other reads");
        others.resize(reservations.capacity() - 1024);
        try {
            Response r = post(Caller.BOB, sim, JSON, q);
            FieldValuesResourceTest.assertProblem(r, 503, ProblemType.SERVICE_UNAVAILABLE);
            r.then().header("Retry-After", equalTo(Integer.toString(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS)));
            assertEquals(reservations.capacity() - 1024, reservations.reservedBytes(), "the refused read holds nothing");
        } finally {
            others.close();
        }
        json(post(Caller.BOB, sim, JSON, q));
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ step 7's review: concurrency and memory

    /** Two bodies defining the same nested names differently (h uses k uses g), on different domains. */
    private List<FieldValuesQuery> conflictingNestedQueries(DatasetInfo info) {
        DatasetVariable v = volumeVariable(info);
        DatasetVariable other = info.variables().stream().filter(x -> !x.function() && x.kind() == VariableKind.VOLUME
                && x.domain() != null && !x.domain().equals(v.domain())).findFirst().orElse(v);
        return List.of(
                new FieldValuesQuery("h", 1, null, List.of(new FunctionDefinition("h", "k * 2", v.domain(), VariableKind.VOLUME),
                        new FunctionDefinition("k", "g + 0", v.domain(), VariableKind.VOLUME),
                        new FunctionDefinition("g", v.name() + " * 3", v.domain(), VariableKind.VOLUME))),
                new FieldValuesQuery("h", 1, null, List.of(new FunctionDefinition("h", "k * 5", other.domain(), VariableKind.VOLUME),
                        new FunctionDefinition("k", "g - 1", other.domain(), VariableKind.VOLUME),
                        new FunctionDefinition("g", other.name() + " * 7 + t", other.domain(), VariableKind.VOLUME))));
    }

    /**
     * Runs the two conflicting nested queries many times on 8 threads, beside GETs of a stored variable and of info (each
     * of which rebuilds the dataset's function list for its own, empty, output context), with the field cache off so
     * every query is evaluated; the number of answers that were not 200 with the values the same query gave alone.
     */
    private int concurrentNestedQueries(KeyValue sim, DatasetInfo info, int rounds) throws Exception {
        List<FieldValuesQuery> queries = conflictingNestedQueries(info);
        List<List<Double>> expected = new ArrayList<>();
        for (FieldValuesQuery q : queries) {
            expected.add(json(post(Caller.BOB, sim, JSON, q)).values());
        }
        assertNotEquals(expected.get(0), expected.get(1), "the two definitions give different values");
        String token = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
        String stored = FieldValuesResourceTest.fieldValues(sim, 0, volumeVariable(info).name(), "1", null);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        java.util.concurrent.atomic.AtomicInteger wrong = new java.util.concurrent.atomic.AtomicInteger();
        try {
            List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < rounds; i++) {
                int which = i % 3;
                futures.add(pool.submit(() -> {
                    if (which == 2) {
                        given().auth().oauth2(token).get(stored).then().statusCode(200);
                        given().auth().oauth2(token).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200);
                        return null;
                    }
                    Response r = given().auth().oauth2(token).contentType(JSON).accept(JSON)
                            .body(objectMapper.writeValueAsString(queries.get(which))).post(query(sim, 0));
                    if (r.statusCode() != 200
                            || !objectMapper.readValue(r.asString(), FieldValues.class).values().equals(expected.get(which))) {
                        wrong.incrementAndGet();
                    }
                    return null;
                }));
            }
            for (java.util.concurrent.Future<?> f : futures) {
                f.get(120, java.util.concurrent.TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        return wrong.get();
    }

    /**
     * Step 7's review, finding 1: concurrent queries defining the same nested names differently, beside GETs that
     * rebuild the dataset's function list, each get their own values, every time. Negative control: with the nested
     * functions handed to storage as sent (looked up by name while evaluated, the code before the fix), the same
     * workload goes wrong.
     */
    @Test
    public void concurrentNestedFunctionsGetTheirOwnValues() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        reservations = store.setFieldLimitsForTesting(256L << 20, 0L, 1L << 24, 100_000L,
                ArrowStream.DEFAULT_BATCH_VALUES, FieldReader.DEFAULT_FUNCTION_MAX_WORK).reservations();   // no field cache
        assertEquals(0, concurrentNestedQueries(sim, info, 600), "wrong or failed answers");
        FieldReader.nestedClientFunctionsForTesting = true;
        try {
            // the race is a narrow window: up to 10 batches of the same load, stopping at the first wrong answer
            int wrong = 0;
            int batches = 0;
            while (wrong == 0 && batches < 10) {
                wrong += concurrentNestedQueries(sim, info, 600);
                batches++;
            }
            System.out.println("step 7 review control: nested evaluation, " + wrong + " wrong or failed answers in "
                    + batches + " batches of 400 queries");
            assertTrue(wrong > 0, "the nested evaluation, looked up by name, goes wrong under the same load");
        } finally {
            FieldReader.nestedClientFunctionsForTesting = false;
        }
        assertReservationsReleased();
    }

    /**
     * Two interleaved chains of 11 levels, each level using both chains' level before: evaluated nested, a level holds
     * the first function argument's evaluated block while it evaluates the second, one more frame every two levels.
     * (A chain whose levels use only the level before holds about three arrays at any time whatever its length: the
     * probe measured it; each level's frame has released its arrays before the next one reads.)
     */
    private FieldValuesQuery chain(DatasetVariable v) {
        List<FunctionDefinition> fs = new ArrayList<>();
        fs.add(new FunctionDefinition("f0", v.name() + " + t", v.domain(), VariableKind.VOLUME));
        fs.add(new FunctionDefinition("g0", v.name() + " - t", v.domain(), VariableKind.VOLUME));
        for (int i = 1; i <= 10; i++) {
            fs.add(new FunctionDefinition("f" + i, "f" + (i - 1) + " * 0.5 + g" + (i - 1) + " * 0.25", v.domain(), VariableKind.VOLUME));
            fs.add(new FunctionDefinition("g" + i, "g" + (i - 1) + " * 0.5 - f" + (i - 1) + " * 0.25", v.domain(), VariableKind.VOLUME));
        }
        return new FieldValuesQuery("f10", 1, null, fs);
    }

    /**
     * Step 7's review, finding 2: the reservation covers the value arrays the evaluation actually holds at its peak
     * (measured by {@code FunctionEvaluationProbe} inside {@code DataSetControllerImpl.evaluateFunction}), for a chain of
     * 40 functions. Negative control: the nested evaluation (each level looked up and evaluated in its own frame, each
     * frame holding its arrays) holds more than that reservation, so the probe can show an undercount.
     */
    @Test
    public void theReservationCoversAChainsEvaluation() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        FieldValuesQuery q = chain(volumeVariable(info));
        long[] expanded = measure(sim, q);
        assertTrue(expanded[0] > 0, "the probe saw the evaluation");
        assertTrue(expanded[0] <= expanded[1], "evaluation held " + expanded[0] + " bytes; the read reserved " + expanded[1]);
        FieldReader.nestedClientFunctionsForTesting = true;
        try {
            long[] nested = measure(sim, q);
            System.out.println("step 7 review: expanded evaluation held " + expanded[0] + " bytes of " + expanded[1]
                    + " reserved; nested evaluation held " + nested[0]);
            assertTrue(nested[0] > expanded[1], "the nested evaluation held " + nested[0]
                    + " bytes, more than the " + expanded[1] + " reserved for the expanded one");
        } finally {
            FieldReader.nestedClientFunctionsForTesting = false;
        }
        assertReservationsReleased();
    }

    /** {evaluation arrays' peak, reservation's peak} for one uncached Arrow read of {@code q}. */
    private long[] measure(KeyValue sim, FieldValuesQuery q) throws Exception {
        store.clearCachesForTesting();
        assertReservationsReleased();
        reservations.resetPeak();
        cbit.vcell.simdata.FunctionEvaluationProbe.start();
        long peak;
        try {
            arrow(post(Caller.BOB, sim, ARROW, q));
        } finally {
            peak = cbit.vcell.simdata.FunctionEvaluationProbe.stop();
        }
        assertReservationsReleased();
        return new long[]{peak, reservations.peakBytes()};
    }

    /** The Java and JSON client's view: the query's record round-trips, its functions' optional fields left out. */
    @Test
    public void theQueryIsWhatTheDesktopSends() throws Exception {
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                outputFunction("f", "C_cyt * 2", "subdomain1", VariableKind.VOLUME)});
        String body = objectMapper.writeValueAsString(FieldValuesMapper.queryOf("f", 0, null, context));
        assertEquals(Map.of("variable", "f", "timeIndex", 0, "functions",
                List.of(Map.of("name", "f", "expression", "(C_cyt * 2.0)", "domain", "subdomain1", "kind", "volume"))),
                objectMapper.readValue(body, Map.class));
    }
}
