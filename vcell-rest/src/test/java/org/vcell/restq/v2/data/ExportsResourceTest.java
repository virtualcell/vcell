package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.ExportJobDBTopLevel;
import cbit.vcell.modeldb.ExportJobRecord;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.xml.XmlHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusMock;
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
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.CsvLayout;
import org.vcell.api.dto.exports.ExportDisplay;
import org.vcell.api.dto.exports.ExportFull;
import org.vcell.api.dto.exports.ExportGeometry;
import org.vcell.api.dto.exports.ExportLabels;
import org.vcell.api.dto.exports.ExportMeshMode;
import org.vcell.api.dto.exports.ExportMirroring;
import org.vcell.api.dto.exports.ExportParticleMode;
import org.vcell.api.dto.exports.ExportPoint;
import org.vcell.api.dto.exports.ExportRendering;
import org.vcell.api.dto.exports.ExportSelection;
import org.vcell.api.dto.exports.ExportSelections;
import org.vcell.api.dto.exports.ExportSlice;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.N5Compression;
import org.vcell.api.dto.exports.N5DatasetExportRequest;
import org.vcell.api.dto.exports.NrrdLayout;
import org.vcell.api.dto.exports.SelectionVariableKind;
import org.vcell.api.dto.exports.TableDataType;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.exports.TableSimulation;
import org.vcell.api.dto.exports.VolumeExportRequest;
import org.vcell.api.dto.exports.VolumePointSelection;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.activemq.ExportRequestPublisher;
import org.vcell.restq.activemq.ExportRequestV2Message;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of the export endpoints (docs/api-v2-exports-postprocessing-design.md §4, §7.1, build step 5): X1
 * (the twelve {@code POST /api/v2/data/exports/{format}}), X2 (the job) and X3 (its file). The access matrix, on X1 for
 * every simulation of a multi-simulation table export; X2 and X3 creator only; each {@code invalid-options} row of §4.8
 * on each path it names; the other problem codes; {@code 304}s; the caps and the body limit; idempotency; a broker
 * refusal; {@code 409}/{@code 410}; {@code Range}; the file-name check. The message to the export pod goes to a
 * recording publisher (the export pod is step 4); one test sends it through the test broker. JSON responses are
 * validated against tools/openapi.yaml.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class ExportsResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";

    private static final Path FV3D = Paths.get("../vcell-core/src/test/resources/cbit/vcell/simdata/fields/fv3d_1003");

    @ConfigProperty(name = "quarkus.http.test-port")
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
    ObjectMapper objectMapper;

    @Inject
    org.vcell.access.AccessPolicy accessPolicy;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private Path root;
    private Path exportDir;
    private static String previousServerID;
    private static boolean previousMongoEnabled;
    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private ViewerDataResourceTest.ViewerStorage storage;
    private RecordingPublisher publisher;
    private int documents;
    private String variable;

    /** The export pod's queue, as the endpoint sees it: what was sent, or a refusal. */
    static class RecordingPublisher extends ExportRequestPublisher {
        final List<ExportRequestV2Message> sent = new CopyOnWriteArrayList<>();
        volatile boolean refuse;
        /** Runs before a refusal: the export pod taking the job while the publish has not confirmed. */
        volatile java.util.function.LongConsumer beforeRefusal;

        @Override
        public void publish(ExportRequestV2Message message) throws PublishFailedException {
            if (refuse) {
                if (beforeRefusal != null) {
                    beforeRefusal.accept(Long.parseLong(message.exportJobId()));
                }
                throw new PublishFailedException("refused (test)", null);
            }
            sent.add(message);
        }
    }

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
    public void setup(org.junit.jupiter.api.TestInfo info) throws Exception {
        root = Files.createTempDirectory("exports-test");
        exportDir = Files.createDirectories(root.resolve("export-v2"));
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        Path base = Files.createDirectories(root.resolve("s"));
        Path primary = ViewerDataStorageTest.install(FV3D, "1003", base);
        storage = new ViewerDataResourceTest.ViewerStorage(primary.toFile(), "1003", 0);
        previousStorage = store.setStorageForTesting(storage);
        publisher = new RecordingPublisher();
        if (!info.getTestMethod().map(m -> m.getName().equals("theRealPublisherQueuesTheJob")).orElse(false)) {
            QuarkusMock.installMockForType(publisher, ExportRequestPublisher.class);
        }
        service.setV2DirForTesting(exportDir);
        service.setIdsForTesting(null);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.clearCachesForTesting();
        service.setV2DirForTesting(null);
        service.setIdsForTesting(null);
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

    // ------------------------------------------------------------------ callers and documents

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    private RequestSpecification as(Caller caller) throws Exception {
        RequestSpecification spec = given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC);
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
        model.setName("ExportsModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
    }

    /** A simulation reached as {@code reach} says, with a completed job 0 that has results. */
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
        lastDoc = doc;
        return doc.simKey();
    }

    private Doc lastDoc;

    private KeyValue bobsSimulation() throws Exception {
        return simulation(DatasetInfoResourceTest.Reach.OWN_PRIVATE);
    }

    /** A variable of the fixture's results (not a function), read through {@code info}. */
    private String variable(KeyValue sim) throws Exception {
        if (variable == null) {
            Response info = as(Caller.BOB).get("/api/v2/data/simulations/" + sim + "/jobs/0/info");
            assertEquals(200, info.statusCode(), info.asString());
            DatasetVariable[] vars = objectMapper.readValue(objectMapper.writeValueAsString(info.jsonPath().getList("variables")),
                    DatasetVariable[].class);
            variable = Arrays.stream(vars).filter(v -> !v.function()).findFirst().orElseThrow().name();
        }
        return variable;
    }

    // ------------------------------------------------------------------ bodies

    static final ExportDisplay DISPLAY = new ExportDisplay("Default", null, null, null, true, false);
    static final ExportRendering RENDERING = new ExportRendering(List.of(DISPLAY), ExportMirroring.NONE, 1, 1, 1,
            ExportMeshMode.NORMAL, false, ExportParticleMode.NONE);
    static final ExportGeometry SELECTIONS = new ExportSelections(List.<ExportSelection>of(
            new VolumePointSelection("p", new ExportPoint(1, 1, 1), SelectionVariableKind.VOLUME)));
    static final ExportGeometry SLICE = new ExportSlice(2, 0);
    static final ExportLabels LABELS = new ExportLabels("model", "app", "sim", "spatial", null, false);

    static TableExportRequest table(List<TableSimulation> sims, String variable, TableDataType type, ExportGeometry g,
                                    CsvLayout layout) {
        return new TableExportRequest(sims, List.of(variable), 0, 0, null, type, g, false, layout, null, LABELS);
    }

    static TableSimulation tsim(Object id, Integer... jobs) {
        return new TableSimulation(id.toString(), List.of(jobs), null, null, null);
    }

    static ImageExportRequest image(Object sim, String v, ExportGeometry g, ExportRendering r, Float quality) {
        return new ImageExportRequest(sim.toString(), 0, List.of(v), 0, 0, null, g, r, quality, LABELS);
    }

    static AnimationExportRequest animation(Object sim, String v, Integer looping, Float quality, Boolean qtvr) {
        return new AnimationExportRequest(sim.toString(), 0, List.of(v), 0, 0, null, SLICE, RENDERING, 100, looping,
                quality, qtvr, LABELS);
    }

    static VolumeExportRequest volume(Object sim, String v, ExportGeometry g, NrrdLayout layout, Boolean separate,
                                      List<ExportDisplay> displays) {
        return new VolumeExportRequest(sim.toString(), 0, List.of(v), 0, 0, null, g, layout, separate, displays, LABELS);
    }

    static N5DatasetExportRequest n5(Object sim, String v) {
        return new N5DatasetExportRequest(sim.toString(), 0, List.of(v), 0, 0, null, N5Compression.GZIP, "d", Map.of(0, "EC"),
                LABELS);
    }

    /** A valid body for each path, on {@code sim}. */
    static Map<String, Object> validBodies(KeyValue sim, String v) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("csv", table(List.of(tsim(sim, 0)), v, TableDataType.VARIABLES, SELECTIONS, CsvLayout.VAR_TIME_VAL));
        b.put("hdf5", table(List.of(tsim(sim, 0)), v, TableDataType.VARIABLES, new ExportFull(2), null));
        b.put("gif", image(sim, v, SLICE, RENDERING, null));
        b.put("jpeg", image(sim, v, new ExportFull(0), RENDERING, 0.5f));
        b.put("animated-gif", animation(sim, v, 0, null, null));
        b.put("quicktime", animation(sim, v, null, 0.8f, false));
        b.put("nrrd", volume(sim, v, new ExportFull(null), NrrdLayout.SINGLE, true, null));
        b.put("ucd", volume(sim, v, null, null, null, null));
        b.put("vtk-image", volume(sim, v, null, null, null, null));
        b.put("vtk-unstructured", volume(sim, v, null, null, null, null));
        b.put("ply", volume(sim, v, null, null, null, List.of(DISPLAY)));
        b.put("n5", n5(sim, v));
        return b;
    }

    static String create(String path) {
        return "/api/v2/data/exports/" + path;
    }

    private Response post(Caller caller, String path, Object body) throws Exception {
        return post(caller, path, body, null);
    }

    private Response post(Caller caller, String path, Object body, String key) throws Exception {
        RequestSpecification spec = as(caller).contentType("application/json").body(objectMapper.writeValueAsString(body));
        if (key != null) {
            spec = spec.header(ExportJobsService.IDEMPOTENCY_KEY, key);
        }
        return spec.post(create(path));
    }

    static void assertProblem(Response response, int status, ProblemType type) {
        DatasetInfoResourceTest.assertProblem(response, status, type);
    }

    private ExportJobDBTopLevel db() {
        return new ExportJobDBTopLevel(agroalConnectionFactory);
    }

    private int jobRows() throws Exception {
        try (var con = agroalConnectionFactory.getConnection(new Object());
             var ps = con.prepareStatement("SELECT count(*) FROM vc_exportjob");
             var rs = ps.executeQuery()) {
            rs.next();
            int n = rs.getInt(1);
            con.commit();
            return n;
        }
    }

    // ------------------------------------------------------------------ X1: every format

    /** Each format's valid body is accepted: 202, Location, the job (state assembling), one message, one row. */
    @Test
    public void everyFormatIsAccepted() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        int n = 0;
        for (Map.Entry<String, Object> e : validBodies(sim, v).entrySet()) {
            Response r = post(Caller.BOB, e.getKey(), e.getValue());
            assertEquals(202, r.statusCode(), e.getKey() + ": " + r.asString());
            String id = r.jsonPath().getString("exportJobId");
            assertEquals("/api/v2/data/exports/" + id, java.net.URI.create(r.header("Location")).getPath(), e.getKey());
            r.then().body("state", equalTo("assembling")).body("format", equalTo(e.getKey()))
                    .body("simulationId", equalTo(sim.toString())).body("jobIndex", equalTo(0))
                    .body("dataId", equalTo("SimID_" + sim + "_0_")).body("labels.bioModelName", equalTo("model"));
            n++;
            assertEquals(n, publisher.sent.size(), e.getKey());
            ExportRequestV2Message m = publisher.sent.get(n - 1);
            assertEquals(ExportRequestV2Message.VERSION, m.version());
            assertEquals(id, m.exportJobId());
            assertEquals(SITE, m.site());
            ExportJobRecord row = db().get(Long.parseLong(id), SITE);
            assertEquals(ExportJobRecord.State.ASSEMBLING, row.state(), e.getKey());
            assertEquals(e.getKey(), row.format());
            // the stored request is the body as the server read it
            assertEquals(objectMapper.readTree(objectMapper.writeValueAsString(e.getValue())),
                    objectMapper.readTree(row.request()), e.getKey());
            // finish it, so the next one fits the active limit
            db().fail(row.id(), "test");
        }
        assertEquals(12, n);
    }

    // ------------------------------------------------------------------ X1: access

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    /**
     * Each row of the data area's matrix against X1: signed in only (anonymous {@code 401}, an unlinked login
     * {@code 403}), otherwise {@code info}'s answer; a refusal writes and sends nothing.
     */
    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue mine = bobsSimulation();
        String v = variable(mine);
        KeyValue sim = simulation(reach);
        storage.touched.set(0);
        Caller c = Caller.valueOf(caller.name());
        if (c == Caller.UNLINKED_LOGIN) {
            TestEndpointUtils.removeAllMappings(agroalConnectionFactory);   // variable() above linked bob's login
        }
        Response r = post(c, "gif", image(sim, v, SLICE, RENDERING, null));
        int expected = switch (c) {
            case ANONYMOUS -> 401;
            case UNLINKED_LOGIN -> 403;
            default -> status == 200 ? 202 : 404;
        };
        assertEquals(expected, r.statusCode(), row + ": " + r.asString());
        if (expected == 401) {
            assertProblem(r, 401, ProblemType.NOT_AUTHENTICATED);
        } else if (expected == 403) {
            assertProblem(r, 403, ProblemType.ACCOUNT_NOT_LINKED);
        } else if (expected == 404) {
            assertProblem(r, 404, ProblemType.NOT_FOUND);
        }
        if (expected != 202) {
            assertEquals(0, jobRows(), row + ": nothing recorded");
            assertTrue(publisher.sent.isEmpty(), row + ": nothing queued");
            assertEquals(0, storage.touched.get(), row + ": a refused export never touches storage");
        }
    }

    /**
     * A table export of several simulations is refused whole when one of them is not readable (or not there), wherever
     * it is in the list; with all readable it is accepted. The negative control for the per-simulation check.
     */
    @Test
    public void everySimulationOfATableExportIsChecked() throws Exception {
        KeyValue a = bobsSimulation();
        String v = variable(a);
        KeyValue b = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        KeyValue hidden = simulation(DatasetInfoResourceTest.Reach.OTHER_PRIVATE);
        for (List<TableSimulation> sims : List.of(
                List.of(tsim(a, 0), tsim(b, 0), tsim(hidden, 0)),
                List.of(tsim(hidden, 0), tsim(a, 0)),
                List.of(tsim(a, 0), tsim("987654321", 0)))) {
            Response r = post(Caller.BOB, "csv", table(sims, v, TableDataType.VARIABLES, SELECTIONS, CsvLayout.VAR_TIME_VAL));
            assertProblem(r, 404, ProblemType.NOT_FOUND);
            assertTrue(r.jsonPath().getString("detail").contains("simulations["), r.asString());
        }
        assertEquals(0, jobRows());
        assertTrue(publisher.sent.isEmpty());
        // control: all readable
        Response ok = post(Caller.BOB, "csv", table(List.of(tsim(a, 0), tsim(b, 0)), v, TableDataType.VARIABLES, SELECTIONS,
                CsvLayout.VAR_TIME_VAL));
        assertEquals(202, ok.statusCode(), ok.asString());
    }

    /** A job index outside a simulation's jobs is {@code 404}, naming the field; a job without results {@code no-results}. */
    @Test
    public void jobIndexesAreChecked() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        Response r = post(Caller.BOB, "gif", new ImageExportRequest(sim.toString(), 1, List.of(v), 0, 0, null, SLICE,
                RENDERING, null, null));
        assertProblem(r, 404, ProblemType.NOT_FOUND);
        Doc noResults = bioModel(NAGIOS);
        Response r2 = post(Caller.BOB, "gif", image(noResults.simKey(), v, SLICE, RENDERING, null));
        assertProblem(r2, 404, ProblemType.NO_RESULTS);
        assertEquals(0, jobRows());
    }

    // ------------------------------------------------------------------ X1: problems

    /** Every invalid-options row of §4.8, on each path it names (the cases of ExportRequestValidatorTest, over HTTP). */
    /** By name: Quarkus copies a parameterized test's arguments, which a record cannot be. */
    static final Map<String, Object[]> INVALID_OPTIONS = invalidOptionCases();

    static Stream<String> invalidOptions() {
        return INVALID_OPTIONS.keySet().stream();
    }

    private static Map<String, Object[]> invalidOptionCases() {
        Map<String, Object[]> cases = new LinkedHashMap<>();
        for (Arguments a : invalidOptionArguments()) {
            Object[] x = a.get();
            cases.put(x[0] + ": " + x[1], x);
        }
        return cases;
    }

    private static List<Arguments> invalidOptionArguments() {
        KeyValue s = new KeyValue("12");
        String v = "v";
        List<Arguments> a = new ArrayList<>();
        for (String p : List.of("gif", "jpeg")) a.add(Arguments.of(p, "selections", image(s, v, SELECTIONS, RENDERING, p.equals("jpeg") ? 1f : null), "geometry"));
        a.add(Arguments.of("nrrd", "selections", volume(s, v, SELECTIONS, NrrdLayout.SINGLE, true, null), "geometry"));
        for (String p : List.of("ucd", "vtk-image", "vtk-unstructured")) a.add(Arguments.of(p, "geometry present", volume(s, v, SLICE, null, null, null), "geometry"));
        a.add(Arguments.of("ply", "geometry present", volume(s, v, SLICE, null, null, List.of(DISPLAY)), "geometry"));
        for (String p : List.of("csv", "hdf5")) a.add(Arguments.of(p, "geometry with particles", table(List.of(tsim(s, 0)), v, TableDataType.PARTICLES, SLICE, p.equals("csv") ? CsvLayout.VAR_TIME_VAL : null), "geometry"));
        a.add(Arguments.of("csv", "geometry absent", table(List.of(tsim(s, 0)), v, TableDataType.VARIABLES, null, CsvLayout.VAR_TIME_VAL), "geometry"));
        a.add(Arguments.of("hdf5", "geometry absent", table(List.of(tsim(s, 0)), v, TableDataType.VARIABLES, null, null), "geometry"));
        for (String p : List.of("gif", "jpeg")) a.add(Arguments.of(p, "geometry absent", image(s, v, null, RENDERING, p.equals("jpeg") ? 1f : null), "geometry"));
        a.add(Arguments.of("animated-gif", "geometry absent", new AnimationExportRequest("12", 0, List.of(v), 0, 0, null, null, RENDERING, 100, 0, null, null, null), "geometry"));
        a.add(Arguments.of("quicktime", "geometry absent", new AnimationExportRequest("12", 0, List.of(v), 0, 0, null, null, RENDERING, 100, null, 0.5f, false, null), "geometry"));
        a.add(Arguments.of("nrrd", "geometry absent", volume(s, v, null, NrrdLayout.SINGLE, true, null), "geometry"));
        a.add(Arguments.of("hdf5", "full without axis", table(List.of(tsim(s, 0)), v, TableDataType.VARIABLES, new ExportFull(null), null), "geometry.axis"));
        a.add(Arguments.of("gif", "full without axis", image(s, v, new ExportFull(null), RENDERING, null), "geometry.axis"));
        a.add(Arguments.of("nrrd", "full with axis", volume(s, v, new ExportFull(2), NrrdLayout.SINGLE, true, null), "geometry.axis"));
        a.add(Arguments.of("hdf5", "layout", table(List.of(tsim(s, 0)), v, TableDataType.VARIABLES, SELECTIONS, CsvLayout.VAR_TIME_VAL), "layout"));
        a.add(Arguments.of("csv", "no layout", table(List.of(tsim(s, 0)), v, TableDataType.VARIABLES, SELECTIONS, null), "layout"));
        a.add(Arguments.of("gif", "quality", image(s, v, SLICE, RENDERING, 0.5f), "quality"));
        a.add(Arguments.of("jpeg", "no quality", image(s, v, SLICE, RENDERING, null), "quality"));
        a.add(Arguments.of("quicktime", "looping", animation(s, v, 0, 0.8f, false), "looping"));
        a.add(Arguments.of("animated-gif", "no looping", animation(s, v, null, null, null), "looping"));
        a.add(Arguments.of("animated-gif", "quality", animation(s, v, 0, 0.8f, null), "quality"));
        a.add(Arguments.of("animated-gif", "qtvr", animation(s, v, 0, null, true), "qtvr"));
        a.add(Arguments.of("quicktime", "no quality", animation(s, v, null, null, false), "quality"));
        a.add(Arguments.of("quicktime", "no qtvr", animation(s, v, null, 0.8f, null), "qtvr"));
        a.add(Arguments.of("ucd", "layout", volume(s, v, null, NrrdLayout.SINGLE, null, null), "layout"));
        a.add(Arguments.of("vtk-image", "separateHeader", volume(s, v, null, null, true, null), "separateHeader"));
        a.add(Arguments.of("nrrd", "no layout", volume(s, v, SLICE, null, true, null), "layout"));
        a.add(Arguments.of("nrrd", "no separateHeader", volume(s, v, SLICE, NrrdLayout.SINGLE, null, null), "separateHeader"));
        a.add(Arguments.of("nrrd", "displays", volume(s, v, SLICE, NrrdLayout.SINGLE, true, List.of(DISPLAY)), "displays"));
        a.add(Arguments.of("ply", "no displays", volume(s, v, null, null, null, null), "displays"));
        a.add(Arguments.of("csv", "time-sim-var without selections", table(List.of(tsim(s, 0)), v, TableDataType.VARIABLES, new ExportFull(2), CsvLayout.TIME_SIM_VAR), "layout"));
        a.add(Arguments.of("csv", "particles with two simulations", table(List.of(tsim(s, 0), tsim("13", 0)), v, TableDataType.PARTICLES, null, CsvLayout.VAR_TIME_VAL), "simulations"));
        a.add(Arguments.of("gif", "displays not one per variable", image(s, v, SLICE, new ExportRendering(List.of(DISPLAY, DISPLAY), ExportMirroring.NONE, 1, 1, 1, ExportMeshMode.NORMAL, false, ExportParticleMode.NONE), null), "rendering.displays"));
        return a;
    }

    /**
     * Each refused before anything is resolved or written: {@code 400 validation-failed}, an {@code invalid-options}
     * error naming the field (on a simulation id that does not exist, so a 404 would show the check came too late).
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidOptions")
    public void invalidOptionsOnEachPath(String name) throws Exception {
        Object[] c = INVALID_OPTIONS.get(name);
        String path = (String) c[0];
        String row = (String) c[1];
        String field = (String) c[3];
        Response r = post(Caller.BOB, path, c[2]);
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        List<Map<String, String>> errors = r.jsonPath().getList("errors");
        assertTrue(errors.stream().anyMatch(e -> FieldError.INVALID_OPTIONS.equals(e.get("code"))
                        && e.get("field").startsWith(field)), path + " " + row + ": " + r.asString());
        assertEquals(0, jobRows());
    }

    /** A body of another family than the path's is refused (here a volume request on csv). */
    @Test
    public void aBodyOfAnotherFamilyIsRefused() throws Exception {
        KeyValue sim = bobsSimulation();
        Response r = post(Caller.BOB, "csv", volume(sim, "v", null, null, null, null));
        assertEquals(400, r.statusCode(), r.asString());
        assertEquals(0, jobRows());
    }

    /** A time index outside the results' times, and a variable that is neither the results' nor a request function. */
    @Test
    public void timesAndVariablesAreCheckedAgainstTheResults() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        Response r = post(Caller.BOB, "gif", new ImageExportRequest(sim.toString(), 0, List.of(v), 0, 100000, null, SLICE,
                RENDERING, null, null));
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].field", equalTo("endTimeIndex")).body("errors[0].code", equalTo(FieldError.OUT_OF_RANGE));
        Response r2 = post(Caller.BOB, "gif", image(sim, "noSuchVariable", SLICE, RENDERING, null));
        assertProblem(r2, 400, ProblemType.VALIDATION_FAILED);
        r2.then().body("errors[0].field", equalTo("variables[0]")).body("errors[0].code", equalTo(FieldError.UNKNOWN_NAME));
        // a request function's name is a variable of the export (control)
        Response r3 = post(Caller.BOB, "gif", new ImageExportRequest(sim.toString(), 0, List.of("twice"), 0, 0,
                List.of(new org.vcell.api.dto.data.FunctionDefinition("twice", v + " * 2", null, null)), SLICE, RENDERING,
                null, null));
        assertEquals(202, r3.statusCode(), r3.asString());
        // a function that is not valid
        Response r4 = post(Caller.BOB, "gif", new ImageExportRequest(sim.toString(), 0, List.of("bad"), 0, 0,
                List.of(new org.vcell.api.dto.data.FunctionDefinition("bad", "1 +", null, null)), SLICE, RENDERING,
                null, null));
        assertProblem(r4, 400, ProblemType.VALIDATION_FAILED);
        assertEquals(1, jobRows());
    }

    @Test
    public void anInvalidIdempotencyKeyIs400() throws Exception {
        KeyValue sim = bobsSimulation();
        Response r = post(Caller.BOB, "gif", image(sim, variable(sim), SLICE, RENDERING, null), "has space");
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        r.then().body("errors[0].field", equalTo(ExportJobsService.IDEMPOTENCY_KEY));
        assertEquals(0, jobRows());
    }

    // ------------------------------------------------------------------ X1: caps

    /** A body over 256 KB is refused before it is read (413), a chunked body 411, more than 1000 selections 413. */
    @Test
    public void bodyAndCountCaps() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        List<ExportSelection> many = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            many.add(new VolumePointSelection("p" + i, new ExportPoint(1, 1, 1), SelectionVariableKind.VOLUME));
        }
        Response tooMany = post(Caller.BOB, "csv", table(List.of(tsim(sim, 0)), v, TableDataType.VARIABLES,
                new ExportSelections(many), CsvLayout.VAR_TIME_VAL));
        assertProblem(tooMany, 413, ProblemType.REQUEST_TOO_LARGE);
        tooMany.then().body("errors[0].code", equalTo(FieldError.TOO_MANY));

        String big = "{\"simulationId\":\"" + sim + "\",\"pad\":\"" + "x".repeat(256 * 1024) + "\"}";
        Response tooLarge = as(Caller.BOB).contentType("application/json").body(big).post(create("gif"));
        assertProblem(tooLarge, 413, ProblemType.REQUEST_TOO_LARGE);
        tooLarge.then().body("errors[0].field", equalTo("body"));

        // over the limit and chunked: answered from the headers alone, no body byte sent
        String token = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
        String head = "POST " + create("gif") + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                + "Authorization: Bearer " + token + "\r\n";
        String over = rawStatus(head + "Content-Length: " + (256 * 1024 + 1) + "\r\n\r\n");
        assertTrue(over.startsWith("HTTP/1.1 413"), over);
        String chunked = rawStatus(head + "Transfer-Encoding: chunked\r\n\r\n");
        assertTrue(chunked.startsWith("HTTP/1.1 411"), chunked);
        String within = rawStatus(head + "Content-Length: 100\r\n\r\n");
        assertEquals("timeout", within, "a body within the limit is waited for: the server reads it");

        // anonymous with a large body: 401 before it is read
        Response anonymous = given().contentType("application/json").body(big).post(create("gif"));
        assertProblem(anonymous, 401, ProblemType.NOT_AUTHENTICATED);
        assertEquals(0, jobRows());
    }

    /** A fifth active export is 429 with reason active-exports and Retry-After; a finished one frees its slot. */
    @Test
    public void atMostFourActiveExports() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Response r = post(Caller.BOB, "gif", image(sim, v, SLICE, RENDERING, null));
            assertEquals(202, r.statusCode(), r.asString());
            ids.add(r.jsonPath().getString("exportJobId"));
        }
        Response fifth = post(Caller.BOB, "gif", image(sim, v, SLICE, RENDERING, null));
        assertProblem(fifth, 429, ProblemType.TOO_MANY_REQUESTS);
        fifth.then().body("reason", equalTo(ExportJobsService.REASON_ACTIVE_EXPORTS));
        assertEquals("30", fifth.header("Retry-After"));
        assertEquals(4, jobRows());
        assertEquals(4, publisher.sent.size());
        // another user is not limited by bob's
        KeyValue alices = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        assertEquals(202, post(Caller.ALICE, "gif", image(alices, v, SLICE, RENDERING, null)).statusCode());
        db().complete(Long.parseLong(ids.get(0)), "f.zip", 1, Duration.ofDays(30));
        assertEquals(202, post(Caller.BOB, "gif", image(sim, v, SLICE, RENDERING, null)).statusCode());
    }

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

    // ------------------------------------------------------------------ X1: idempotency

    @Test
    public void idempotency() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        ImageExportRequest body = image(sim, v, SLICE, RENDERING, null);
        Response first = post(Caller.BOB, "gif", body, "key-1");
        assertEquals(202, first.statusCode(), first.asString());
        String id = first.jsonPath().getString("exportJobId");
        // the same key and body: the same job, 200, nothing new sent
        Response again = post(Caller.BOB, "gif", body, "key-1");
        assertEquals(200, again.statusCode(), again.asString());
        assertEquals(id, again.jsonPath().getString("exportJobId"));
        assertEquals("/api/v2/data/exports/" + id, java.net.URI.create(again.header("Location")).getPath());
        assertEquals(1, publisher.sent.size());
        // the same key, another body: 422
        Response other = post(Caller.BOB, "gif", image(sim, v, new ExportSlice(1, 0), RENDERING, null), "key-1");
        assertProblem(other, 422, ProblemType.IDEMPOTENCY_KEY_REUSED);
        // the same key and body on another path: 422
        Response otherPath = post(Caller.BOB, "jpeg", image(sim, v, SLICE, RENDERING, 0.5f), "key-1");
        assertProblem(otherPath, 422, ProblemType.IDEMPOTENCY_KEY_REUSED);
        // the same key and an identical body on another path of the same family (ucd and vtk-image take the same
        // request): 422 from the path, not the hash
        Response ucd = post(Caller.BOB, "ucd", volume(sim, v, null, null, null, null), "key-3");
        assertEquals(202, ucd.statusCode(), ucd.asString());
        Response vtk = post(Caller.BOB, "vtk-image", volume(sim, v, null, null, null, null), "key-3");
        assertProblem(vtk, 422, ProblemType.IDEMPOTENCY_KEY_REUSED);
        // another user's same key: independent
        KeyValue alices = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        Response alice = post(Caller.ALICE, "gif", image(alices, v, SLICE, RENDERING, null), "key-1");
        assertEquals(202, alice.statusCode(), alice.asString());
        assertNotEquals(id, alice.jsonPath().getString("exportJobId"));
        // a non-ASCII label round-trips through the replay comparison (the stored form is escaped)
        ImageExportRequest greek = new ImageExportRequest(sim.toString(), 0, List.of(v), 0, 0, null, SLICE, RENDERING, null,
                new ExportLabels("μ-model ⁶ 模型 😀", "app", "sim", "spatial", null, false));
        Response g1 = post(Caller.BOB, "gif", greek, "key-2");
        assertEquals(202, g1.statusCode(), g1.asString());
        g1.then().body("labels.bioModelName", equalTo("μ-model ⁶ 模型 😀"));
        Response g2 = post(Caller.BOB, "gif", greek, "key-2");
        assertEquals(200, g2.statusCode(), g2.asString());
        assertEquals(g1.jsonPath().getString("exportJobId"), g2.jsonPath().getString("exportJobId"));
    }

    // ------------------------------------------------------------------ X1: the broker

    /** The broker refuses: 503 with Retry-After, and the row is failed ("could not be queued"); a new key works later. */
    @Test
    public void aBrokerRefusalFailsTheJob() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        publisher.refuse = true;
        Response r = post(Caller.BOB, "gif", image(sim, v, SLICE, RENDERING, null), "k");
        assertProblem(r, 503, ProblemType.SERVICE_UNAVAILABLE);
        assertNotNull(r.header("Retry-After"));
        assertEquals(1, jobRows());
        ExportJobRecord row;
        try (var con = agroalConnectionFactory.getConnection(new Object());
             var ps = con.prepareStatement("SELECT id FROM vc_exportjob");
             var rs = ps.executeQuery()) {
            rs.next();
            row = db().get(rs.getLong(1), SITE);
            con.commit();
        }
        assertEquals(ExportJobRecord.State.FAILED, row.state());
        assertEquals(ExportJobsService.NOT_QUEUED, row.problem());
        // a retry with the same key answers the failed job
        publisher.refuse = false;
        Response same = post(Caller.BOB, "gif", image(sim, v, SLICE, RENDERING, null), "k");
        assertEquals(200, same.statusCode(), same.asString());
        same.then().body("state", equalTo("failed"));
        assertEquals(202, post(Caller.BOB, "gif", image(sim, v, SLICE, RENDERING, null), "k2").statusCode());
    }

    /**
     * The publish did not confirm in time, but the broker delivered and the export pod claimed the job meanwhile: the
     * job is running, so the answer is the 202 and the row is left to the pod (the review of #2570). The negative
     * control is {@link #aBrokerRefusalFailsTheJob}: unclaimed, the job fails with a 503.
     */
    @Test
    public void aPublishTimeoutAfterThePodClaimedTheJobIsAccepted() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        publisher.refuse = true;
        publisher.beforeRefusal = id -> {
            try {
                assertTrue(db().claim(id));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        Response r = post(Caller.BOB, "gif", image(sim, v, SLICE, RENDERING, null));
        assertEquals(202, r.statusCode(), r.asString());
        assertEquals(ExportJobRecord.State.STARTED,
                db().get(Long.parseLong(r.jsonPath().getString("exportJobId")), SITE).state());
    }

    // ------------------------------------------------------------------ X2

    private String accepted(KeyValue sim, String path, Object body) throws Exception {
        Response r = post(Caller.BOB, path, body);
        assertEquals(202, r.statusCode(), r.asString());
        return r.jsonPath().getString("exportJobId");
    }

    @Test
    public void statusIsTheCreatorsOnly() throws Exception {
        KeyValue sim = bobsSimulation();
        String id = accepted(sim, "gif", image(sim, variable(sim), SLICE, RENDERING, null));
        Response mine = as(Caller.BOB).get(create(id));
        assertEquals(200, mine.statusCode(), mine.asString());
        mine.then().body("exportJobId", equalTo(id)).body("state", equalTo("assembling"));
        assertEquals("private, no-cache", mine.header("Cache-Control"));
        String etag = mine.header("ETag");
        assertNotNull(etag);
        // revalidation: 304 while unchanged, 200 with another tag once it changes
        assertEquals(304, as(Caller.BOB).header("If-None-Match", etag).get(create(id)).statusCode());
        db().updateProgress(Long.parseLong(id), ExportJobRecord.State.PROGRESS, 0.5);
        Response changed = as(Caller.BOB).header("If-None-Match", etag).get(create(id));
        assertEquals(200, changed.statusCode());
        changed.then().body("state", equalTo("progress")).body("progress", equalTo(0.5f));
        assertNotEquals(etag, changed.header("ETag"));
        // anyone else, admin included: 404; anonymous 401; an unknown or malformed id 404
        assertProblem(as(Caller.ALICE).get(create(id)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ANONYMOUS).get(create(id)), 401, ProblemType.NOT_AUTHENTICATED);
        assertProblem(as(Caller.BOB).get(create("123")), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.BOB).get(create("12x")), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ X3

    /** A completed job with its file in the v2 directory. */
    private String completed(KeyValue sim, String fileName, byte[] content) throws Exception {
        String id = accepted(sim, "gif", image(sim, variable(sim), SLICE, RENDERING, null));
        Path dir = Files.createDirectories(exportDir.resolve(id));
        Files.write(dir.resolve(fileName), content);
        db().complete(Long.parseLong(id), fileName, content.length, Duration.ofDays(30));
        return id;
    }

    static String file(String id, String name) {
        return create(id) + "/file/" + name;
    }

    @Test
    public void downloadAndRanges() throws Exception {
        KeyValue sim = bobsSimulation();
        byte[] content = new byte[200_000];
        new java.util.Random(7).nextBytes(content);
        String id = completed(sim, "SimID_" + sim + "_0__exported.zip", content);
        String name = "SimID_" + sim + "_0__exported.zip";

        Response job = as(Caller.BOB).get(create(id));
        job.then().body("state", equalTo("completed")).body("file.fileName", equalTo(name))
                .body("file.bytes", equalTo(content.length)).body("file.mediaType", equalTo("application/zip"))
                .body("file.location", equalTo(file(id, name)));

        Response whole = as(Caller.BOB).get(file(id, name));
        assertEquals(200, whole.statusCode());
        assertArrayEquals(content, whole.asByteArray());
        assertEquals("application/zip", whole.contentType());
        assertEquals("attachment; filename=\"" + name + "\"", whole.header("Content-Disposition"));
        assertEquals("bytes", whole.header("Accept-Ranges"));
        String etag = whole.header("ETag");
        assertEquals(String.valueOf(content.length), whole.header("Content-Length"));

        Response part = as(Caller.BOB).header("Range", "bytes=70000-140000").get(file(id, name));
        assertEquals(206, part.statusCode());
        assertEquals("bytes 70000-140000/" + content.length, part.header("Content-Range"));
        assertArrayEquals(Arrays.copyOfRange(content, 70000, 140001), part.asByteArray());
        assertEquals("70001", part.header("Content-Length"));

        Response suffix = as(Caller.BOB).header("Range", "bytes=-10").get(file(id, name));
        assertEquals(206, suffix.statusCode());
        assertArrayEquals(Arrays.copyOfRange(content, content.length - 10, content.length), suffix.asByteArray());

        Response open = as(Caller.BOB).header("Range", "bytes=199990-").get(file(id, name));
        assertArrayEquals(Arrays.copyOfRange(content, 199990, content.length), open.asByteArray());

        Response past = as(Caller.BOB).header("Range", "bytes=200000-").get(file(id, name));
        assertEquals(416, past.statusCode());
        assertEquals("bytes */" + content.length, past.header("Content-Range"));

        // several ranges, or an If-Range of another version: the whole file
        Response several = as(Caller.BOB).header("Range", "bytes=0-1,5-6").get(file(id, name));
        assertEquals(200, several.statusCode());
        Response stale = as(Caller.BOB).header("Range", "bytes=0-1").header("If-Range", "\"other\"").get(file(id, name));
        assertEquals(200, stale.statusCode());
        assertEquals(content.length, stale.asByteArray().length);
        Response fresh = as(Caller.BOB).header("Range", "bytes=0-1").header("If-Range", etag).get(file(id, name));
        assertEquals(206, fresh.statusCode());

        assertEquals(304, as(Caller.BOB).header("If-None-Match", etag).get(file(id, name)).statusCode());

        // the file name must be the job's; another user, admin included, gets 404
        assertProblem(as(Caller.BOB).get(file(id, "other.zip")), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ALICE).get(file(id, name)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ANONYMOUS).get(file(id, name)), 401, ProblemType.NOT_AUTHENTICATED);
    }

    @Test
    public void notCompleteExpiredAndN5() throws Exception {
        KeyValue sim = bobsSimulation();
        String v = variable(sim);
        String running = accepted(sim, "gif", image(sim, v, SLICE, RENDERING, null));
        assertProblem(as(Caller.BOB).get(file(running, "x.zip")), 409, ProblemType.NOT_COMPLETE);
        db().fail(Long.parseLong(running), "broken");
        assertProblem(as(Caller.BOB).get(file(running, "x.zip")), 409, ProblemType.NOT_COMPLETE);
        as(Caller.BOB).get(create(running)).then().body("state", equalTo("failed")).body("problem", equalTo("broken"));

        // after the sweeper removed the file: 410, and X2 shows no file
        String swept = completed(sim, "a.zip", new byte[]{1, 2, 3});
        assertEquals(200, as(Caller.BOB).get(file(swept, "a.zip")).statusCode());
        db().markFileRemoved(Long.parseLong(swept), "a.zip");
        assertProblem(as(Caller.BOB).get(file(swept, "a.zip")), 410, ProblemType.EXPORT_EXPIRED);
        assertNull(as(Caller.BOB).get(create(swept)).jsonPath().get("file"));

        // past its expiry, not yet swept: 410
        String expired = completed(sim, "b.zip", new byte[]{1});
        try (var con = agroalConnectionFactory.getConnection(new Object());
             var ps = con.prepareStatement("UPDATE vc_exportjob SET expireDate = ? WHERE id = ?")) {
            ps.setObject(1, java.time.LocalDateTime.now().minusDays(1));
            ps.setLong(2, Long.parseLong(expired));
            ps.executeUpdate();
            con.commit();
        }
        assertProblem(as(Caller.BOB).get(file(expired, "b.zip")), 410, ProblemType.EXPORT_EXPIRED);

        // the file missing from the directory: 410
        String missing = completed(sim, "c.zip", new byte[]{1});
        Files.delete(exportDir.resolve(missing).resolve("c.zip"));
        assertProblem(as(Caller.BOB).get(file(missing, "c.zip")), 410, ProblemType.EXPORT_EXPIRED);

        // N5: no file (404), and X2 gives its location
        db().fail(Long.parseLong(accepted(sim, "gif", image(sim, v, SLICE, RENDERING, null))), "free a slot");
        String n5 = accepted(sim, "n5", n5(sim, v));
        db().complete(Long.parseLong(n5), "0123456789abcdef0123456789abcdef.n5", 0, Duration.ofDays(30));
        as(Caller.BOB).get(create(n5)).then().body("state", equalTo("completed"))
                .body("n5.datasetName", equalTo(n5))
                .body("n5.containerUrl", org.hamcrest.Matchers.endsWith("/n5Data/0123456789abcdef0123456789abcdef.n5"));
        assertNull(as(Caller.BOB).get(create(n5)).jsonPath().get("file"));
        assertProblem(as(Caller.BOB).get(file(n5, "0123456789abcdef0123456789abcdef.n5")), 404, ProblemType.NOT_FOUND);
    }

    /** Download re-checks read access on every simulation the export read (EX-7): unshared since, 404. */
    @Test
    public void downloadRechecksAccessOnEverySimulation() throws Exception {
        KeyValue mine = bobsSimulation();
        String v = variable(mine);
        KeyValue shared = simulation(DatasetInfoResourceTest.Reach.OTHER_SHARED_WITH_BOB);
        Doc sharedDoc = lastDoc;
        Response r = post(Caller.BOB, "csv", table(List.of(tsim(mine, 0), tsim(shared, 0)), v, TableDataType.VARIABLES,
                SELECTIONS, CsvLayout.VAR_TIME_VAL));
        assertEquals(202, r.statusCode(), r.asString());
        String id = r.jsonPath().getString("exportJobId");
        Files.createDirectories(exportDir.resolve(id));
        Files.write(exportDir.resolve(id).resolve("t.zip"), "tables".getBytes(StandardCharsets.US_ASCII));
        db().complete(Long.parseLong(id), "t.zip", 6, Duration.ofDays(30));
        assertEquals(200, as(Caller.BOB).get(file(id, "t.zip")).statusCode());
        // the second simulation stops being readable by bob
        databaseServer().groupRemoveUser(sharedDoc.owner(), VersionableType.BioModelMetaData, sharedDoc.docKey(),
                NAGIOS.getName(), false);
        accessPolicy.accessChanged(sharedDoc.docKey());   // as an access change made in this process does (else the TTL)
        assertProblem(as(Caller.BOB).get(file(id, "t.zip")), 404, ProblemType.NOT_FOUND);
    }

    /**
     * A HEAD runs the GET method, whose entity is never written: it must not open the file (the review of #2569: each
     * HEAD left an open channel behind).
     */
    @Test
    public void headDoesNotOpenTheFile() throws Exception {
        KeyValue sim = bobsSimulation();
        byte[] content = new byte[1000];
        String name = "SimID_" + sim + "_0__exported.zip";
        String id = completed(sim, name, content);
        List<java.nio.channels.FileChannel> opened = java.util.Collections.synchronizedList(new ArrayList<>());
        service.setFileOpenerForTesting(f -> {
            java.nio.channels.FileChannel c = java.nio.channels.FileChannel.open(f, java.nio.file.StandardOpenOption.READ);
            opened.add(c);
            return c;
        });
        try {
            Response head = as(Caller.BOB).head(file(id, name));
            assertEquals(200, head.statusCode());
            assertEquals(String.valueOf(content.length), head.header("Content-Length"));
            assertEquals(0, opened.size(), "HEAD opened the file");
            // the negative control: a GET opens it, and closes it once streamed
            assertEquals(content.length, as(Caller.BOB).get(file(id, name)).asByteArray().length);
            assertEquals(1, opened.size());
            assertFalse(opened.get(0).isOpen());
        } finally {
            service.setFileOpenerForTesting(null);
        }
    }

    /**
     * An open that answers only after the worker timeout: the caller gets 503, and the channel the worker opens late
     * is closed, not leaked (the review of #2569).
     */
    @Test
    public void aLateOpenIsClosed() throws Exception {
        KeyValue sim = bobsSimulation();
        String name = "SimID_" + sim + "_0__exported.zip";
        String id = completed(sim, name, new byte[1000]);
        java.util.concurrent.atomic.AtomicReference<java.nio.channels.FileChannel> opened = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        DataStorageWorkers previous = store.setWorkersForTesting(
                new DataStorageWorkers(4, 2, java.time.Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS));
        service.setFileOpenerForTesting(f -> {
            try {
                Thread.sleep(1000);
                java.nio.channels.FileChannel c = java.nio.channels.FileChannel.open(f, java.nio.file.StandardOpenOption.READ);
                opened.set(c);
                return c;
            } catch (InterruptedException e) {
                throw new java.io.IOException(e);
            } finally {
                done.countDown();
            }
        });
        try {
            Response r = as(Caller.BOB).get(file(id, name));
            assertProblem(r, 503, ProblemType.SERVICE_UNAVAILABLE);
            assertTrue(done.await(10, java.util.concurrent.TimeUnit.SECONDS));
            long until = System.currentTimeMillis() + 5000;
            while (opened.get().isOpen() && System.currentTimeMillis() < until) {
                Thread.sleep(20);
            }
            assertFalse(opened.get().isOpen(), "the late channel was leaked");
        } finally {
            service.setFileOpenerForTesting(null);
            store.setWorkersForTesting(previous);
        }
    }

    // ------------------------------------------------------------------ the queue, for real

    /**
     * Through the test broker: the real publisher sends the message and the 202 follows, and the export pod's consumer
     * (this test build has it) takes the job: it leaves {@code assembling}. The fixture's results are not where the
     * export pod reads, so the export fails; {@link ExportV2RunnerTest} runs one to completion.
     */
    @Test
    public void theRealPublisherQueuesTheJob() throws Exception {
        KeyValue sim = bobsSimulation();
        Response r = post(Caller.BOB, "gif", image(sim, variable(sim), SLICE, RENDERING, null));
        assertEquals(202, r.statusCode(), r.asString());
        long id = Long.parseLong(r.jsonPath().getString("exportJobId"));
        long until = System.currentTimeMillis() + 30_000;
        while (db().get(id, SITE).state() == ExportJobRecord.State.ASSEMBLING && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        assertNotEquals(ExportJobRecord.State.ASSEMBLING, db().get(id, SITE).state(), "the export pod took the job");
    }
}
