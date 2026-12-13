package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;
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
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.data.VtuFieldValues;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.FenicsBundleMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.solver.fenics.FenicsBundle;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

/**
 * HTTP-level tests of the 3D viewer's thin v2 data endpoints (docs/api-v2-3d-viewer-data-design.md §4, §8 items 1-3):
 * VTU (V1-V3), FEniCSx bundles (B1-B4), the Chombo mesh file (M1) and post-processing field values (E1). The access
 * matrix of every data endpoint; every answer mapped back to the class the desktop holds and compared with what RPC
 * ({@code DataServerImpl}, over a separate writable copy of the files) answers, on the repository's fixtures; the
 * problems of §7; {@code ETag} revalidation; the size caps; the VTU written only into the scratch directory with
 * storage left byte-identical. JSON responses are validated against tools/openapi.yaml; binary ones are read back
 * through the mappers instead (the validation filter reads a body as text).
 *
 * <p>Storage is the repository's fixtures through {@link ViewerStorage}, which answers every dataset with one fixture's
 * files, so the access rows can use the test database's own simulations.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class ViewerDataResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";
    static final User FIXTURE_OWNER = MeshResourceTest.FIXTURE_OWNER;
    static final String ARROW = ArrowStream.MEDIA_TYPE;
    static final OutputContext EMPTY = new OutputContext(new AnnotatedFunction[0]);

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");
    private static final Path CLIENT = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");

    static final String[] CHOMBO = {CORE.resolve("org/vcell/vis/chombo").toString(), "104116603"};
    static final String[] MOVING_BOUNDARY = {CLIENT.resolve("mb").toString(), "1737498523"};
    static final String[] POST_PROCESSING = {CORE.resolve("cbit/vcell/simdata/fields/fv3d_1003").toString(), "1003"};
    static final String[] FINITE_VOLUME = {CORE.resolve("simdata/MembraneFrap3D").toString(), "956955326"};
    /** A bundle fixture: the directory name under the client's viz resources, and the key it is installed as. */
    static final String[] RECEPTOR_2D = {"receptor_2d", "9001"};
    static final String[] MOVING_TRANSLATE = {"moving_translate", "9002"};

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
    private ViewerStorage storage;
    private ByteReservations reservations;
    private VtuScratch scratch;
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
        root = Files.createTempDirectory("viewer-data-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        scratch = new VtuScratch(root.resolve("scratch"), 1L << 30);
        store.setVtuScratchForTesting(scratch);
        store.setVtuLimitsForTesting(null);
        store.setBundleLimitsForTesting(null, null, null);
        storage = install(MOVING_BOUNDARY);
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.setVtuScratchForTesting(null);
        store.setVtuLimitsForTesting(null);
        store.setBundleLimitsForTesting(null, null, null);
        store.setChomboMeshFileMaxBytesForTesting(null);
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

    /** A result fixture under {@code root/<n>/primary/schaff}, read-only, answered for every dataset. */
    private ViewerStorage install(String[] fixture) throws Exception {
        return install(fixture, false);
    }

    /**
     * {@link #install(String[])}; with {@code vcellFormatOnly}, the Chombo fixture as a run that saved its results only
     * in VCell's format (the solver's 'VCell' data format): its {@code .simtask.xml} says not to save Chombo output, and
     * Chombo's per-time HDF5 files are absent. Most public Chombo results on the servers are such runs.
     */
    private ViewerStorage install(String[] fixture, boolean vcellFormatOnly) throws Exception {
        return install(fixture, vcellFormatOnly, null);
    }

    /**
     * {@link #install(String[], boolean)}, with {@code functions} (lines of a {@code .functions} file) added to the
     * run's functions when not null.
     */
    private ViewerStorage install(String[] fixture, boolean vcellFormatOnly, String functions) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = ViewerDataStorageTest.install(Paths.get(fixture[0]), fixture[1], base);
        ViewerStorage s = new ViewerStorage(primary.toFile(), fixture[1]);
        // RPC reads a writable copy of its own, as the data service does (its VTU writes go there)
        s.rpcPrimary = ViewerDataStorageTest.install(Paths.get(fixture[0]), fixture[1], base.resolve("rpc")).toFile();
        if (vcellFormatOnly) {
            ViewerDataStorageTest.vcellFormatOnly(primary, fixture[1]);
            ViewerDataStorageTest.vcellFormatOnly(s.rpcPrimary.toPath(), fixture[1]);
        }
        if (functions != null) {
            for (Path p : List.of(primary, s.rpcPrimary.toPath())) {
                Files.writeString(p.resolve(ViewerDataStorageTest.OWNER.getName()).resolve("SimID_" + fixture[1] + "_0_.functions"),
                        "\n" + functions, java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
            }
        }
        s.before = ViewerDataStorageTest.tree(primary);
        ViewerDataStorageTest.readOnly(primary, true);
        return s;
    }

    /** A bundle fixture installed as {@code SimID_<key>_0_.fenics}, answered for every dataset. */
    private ViewerStorage installBundle(String[] fixture) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = ViewerDataStorageTest.installBundle(fixture[0], fixture[1], base);
        ViewerStorage s = new ViewerStorage(primary.toFile(), fixture[1]);
        s.rpcPrimary = primary.toFile();
        return s;
    }

    private void use(ViewerStorage s) {
        storage = s;
        store.setStorageForTesting(s);
        store.clearCachesForTesting();
    }

    /**
     * Storage that answers every dataset with one fixture's files (job 0 of the fixture's simulation, under its owner):
     * a real {@link SimulationStorage}, counted.
     */
    static final class ViewerStorage implements DatasetStorage {
        final File primary;
        File rpcPrimary;
        TreeMap<String, String> before;
        final VCSimulationDataIdentifier fixtureId;
        final SimulationStorage real;
        final java.util.concurrent.atomic.AtomicInteger touched = new java.util.concurrent.atomic.AtomicInteger();
        /** Every post-processing operation asked of this storage, in order. */
        final List<cbit.vcell.simdata.DataOperation> postProcessingOperations =
                java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        ViewerStorage(File primary, String simKey) throws Exception {
            this(primary, simKey, 0);
        }

        /** Every dataset answered with job {@code jobIndex} of the fixture. */
        ViewerStorage(File primary, String simKey, int jobIndex) throws Exception {
            this.primary = primary;
            this.fixtureId = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(simKey), FIXTURE_OWNER),
                    jobIndex);
            this.real = new SimulationStorage(primary, null, new Cachetable(20 * Cachetable.minute, 10_000_000L));
        }

        /** RPC over the writable copy, its own controller and cache, as a separate pod. */
        DataServerImpl rpc() throws Exception {
            String previous = PropertyLoader.getProperty(PropertyLoader.primarySimDataDirInternalProperty, null);
            PropertyLoader.setProperty(PropertyLoader.primarySimDataDirInternalProperty, rpcPrimary.getPath());
            rpcPreviousPrimary = previous;
            return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                    rpcPrimary, rpcPrimary), null);
        }

        String rpcPreviousPrimary;

        void restoreRpcPrimary() {
            if (rpcPreviousPrimary != null) {
                PropertyLoader.setProperty(PropertyLoader.primarySimDataDirInternalProperty, rpcPreviousPrimary);
            }
        }

        @Override
        public boolean onPrimary(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.onPrimary(fixtureId);
        }

        @Override
        public String fingerprint(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.fingerprint(fixtureId);
        }

        @Override
        public StoredMetadata read(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.read(fixtureId);
        }

        @Override
        public CartesianMesh mesh(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.mesh(fixtureId);
        }

        @Override
        public String meshFingerprint(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.meshFingerprint(fixtureId);
        }

        @Override
        public String timeFingerprint(SimResampleInfoProvider id, double time, boolean function) throws DataAccessException {
            touched.incrementAndGet();
            return real.timeFingerprint(fixtureId, time, function);
        }

        @Override
        public FieldDataInputs fieldDataInputs(SimResampleInfoProvider id,
                                               java.util.List<cbit.vcell.field.FieldFunctionArguments> calls)
                throws DataAccessException {
            touched.incrementAndGet();
            return real.fieldDataInputs(fixtureId, calls);
        }

        @Override
        public StoredField readField(SimResampleInfoProvider id, String variable, double time, boolean function)
                throws DataAccessException {
            touched.incrementAndGet();
            return real.readField(fixtureId, variable, time, function);
        }

        @Override
        public VtuVarInfo[] vtuVariables(SimResampleInfoProvider id, ResultsFormat format) throws DataAccessException {
            touched.incrementAndGet();
            return real.vtuVariables(fixtureId, format);
        }

        @Override
        public VtuFileContainer vtuMeshes(SimResampleInfoProvider id, ResultsFormat format, int timeIndex, File directory)
                throws DataAccessException {
            touched.incrementAndGet();
            return real.vtuMeshes(fixtureId, format, timeIndex, directory);
        }

        @Override
        public double[] vtuFieldValues(SimResampleInfoProvider id, ResultsFormat format, VtuVarInfo variable, double time,
                                       File directory) throws DataAccessException {
            touched.incrementAndGet();
            return real.vtuFieldValues(fixtureId, format, variable, time, directory);
        }

        @Override
        public File chomboMeshFile(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.chomboMeshFile(fixtureId);
        }

        @Override
        public boolean hasFenicsBundle(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.hasFenicsBundle(fixtureId);
        }

        @Override
        public boolean fenicsBundleOnPrimary(SimResampleInfoProvider id) {
            return real.fenicsBundleOnPrimary(fixtureId);
        }

        @Override
        public Path fenicsBundleFile(SimResampleInfoProvider id, String relativePath) throws DataAccessException {
            touched.incrementAndGet();
            return real.fenicsBundleFile(fixtureId, relativePath);
        }

        @Override
        public FenicsSamples fenicsBundleSamples(SimResampleInfoProvider id, String[] arrays, int[] indices, int[] rows,
                                                 long maxValues) throws DataAccessException {
            touched.incrementAndGet();
            return real.fenicsBundleSamples(fixtureId, arrays, indices, rows, maxValues);
        }

        @Override
        public FenicsLocatedSamples fenicsBundleLocatedSamples(SimResampleInfoProvider id, String meshPath, String coordsPath,
                                                               String[] arrays, double[] points, boolean snap, int[] rows,
                                                               long maxValues, long maxWork) throws DataAccessException {
            touched.incrementAndGet();
            return real.fenicsBundleLocatedSamples(fixtureId, meshPath, coordsPath, arrays, points, snap, rows, maxValues,
                    maxWork);
        }

        @Override
        public FenicsLocatedSamples fenicsBundleLocatedSamples(SimResampleInfoProvider id,
                                                               org.vcell.solver.fenics.FenicsBundle.MeshLoader meshes,
                                                               String meshPath, String coordsPath, String[] arrays,
                                                               double[] points, boolean snap, int[] rows, long maxValues,
                                                               long maxWork) throws DataAccessException {
            touched.incrementAndGet();
            return real.fenicsBundleLocatedSamples(fixtureId, meshes, meshPath, coordsPath, arrays, points, snap, rows,
                    maxValues, maxWork);
        }

        @Override
        public String postProcessingFingerprint(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.postProcessingFingerprint(fixtureId);
        }

        @Override
        public cbit.vcell.simdata.DataOperationResults postProcessing(SimResampleInfoProvider id,
                                                                      cbit.vcell.simdata.DataOperation operation)
                throws DataAccessException {
            touched.incrementAndGet();
            postProcessingOperations.add(operation);
            return real.postProcessing(fixtureId, retarget(operation, fixtureId));
        }
    }

    /** The same post-processing operation, for the fixture's identifier (the operation names its dataset). */
    static cbit.vcell.simdata.DataOperation retarget(cbit.vcell.simdata.DataOperation op,
                                                     cbit.vcell.solver.VCSimulationDataIdentifier id) {
        if (op instanceof cbit.vcell.simdata.DataOperation.DataProcessingOutputInfoOP i) {
            return new cbit.vcell.simdata.DataOperation.DataProcessingOutputInfoOP(id, i.shouldIncludeStatValuesInInfo(),
                    i.getOutputContext());
        }
        if (op instanceof cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP v) {
            return new cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP(id, v.getVariableName(),
                    v.getTimePointHelper(), v.getDataIndexHelper(), v.getOutputContext(), v.getVCDataJobID());
        }
        if (op instanceof cbit.vcell.simdata.DataOperation.DataProcessingOutputTimeSeriesOP t) {
            return new cbit.vcell.simdata.DataOperation.DataProcessingOutputTimeSeriesOP(id, t.getTimeSeriesJobSpec(),
                    t.getOutputContext(), t.getAllDatasetTimes());
        }
        throw new IllegalArgumentException("not a post-processing operation: " + op);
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
        model.setName("ViewerModel" + (++documents));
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

    static String job(Object sim) {
        return "/api/v2/data/simulations/" + sim + "/jobs/0";
    }

    static String vtuVariables(Object sim) {
        return job(sim) + "/vtu/variables";
    }

    static String vtuMeshes(Object sim, Object timeIndex) {
        return job(sim) + "/vtu/meshes" + (timeIndex == null ? "" : "?timeIndex=" + timeIndex);
    }

    static String vtuValues(Object sim, String variable, String domain, Object timeIndex) {
        return job(sim) + "/vtu/field-values?variable=" + enc(variable) + "&domain=" + enc(domain) + "&timeIndex=" + timeIndex;
    }

    static String bundleFile(Object sim, String path) {
        return job(sim) + "/fenics-bundle/file?path=" + enc(path);
    }

    /** As is: RestAssured encodes the query of a URL it is given. */
    static String enc(String s) {
        return s;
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

    private void assertStorageUnchanged(ViewerStorage s) throws Exception {
        ViewerDataStorageTest.readOnly(s.primary.toPath(), false);
        assertEquals(s.before, ViewerDataStorageTest.tree(s.primary.toPath()), "storage is byte-identical");
        ViewerDataStorageTest.readOnly(s.primary.toPath(), true);
    }

    // ------------------------------------------------------------------ the access matrix

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    /** Each row against every endpoint family: the same resolution answers each, before any storage read. */
    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        List<Response> answers = new ArrayList<>();
        ViewerStorage vtu = storage;
        answers.add(as(c).get(vtuVariables(sim)));
        answers.add(as(c).accept("application/json").get(vtuMeshes(sim, 0)));
        answers.add(as(c).accept("application/json").get(vtuValues(sim, "u", "fakeInsideDomain", 0)));
        int vtuTouched = vtu.touched.get();
        use(installBundle(RECEPTOR_2D));
        int touched = storage.touched.get();
        answers.add(as(c, false).get(bundleFile(sim, ".zgroup")));
        answers.add(post(c, job(sim) + "/fenics-bundle/files/query", new FenicsBundleFilesQuery(List.of(".zgroup")),
                "application/json"));
        answers.add(post(c, job(sim) + "/fenics-bundle/samples/query",
                new FenicsSamplesQuery(List.of("mem_dom/R"), List.of(0), List.of(0)), "application/json"));
        for (Response r : answers) {
            if (status == 404) {
                assertProblem(r, 404, ProblemType.NOT_FOUND);
            } else {
                assertTrue(r.statusCode() == 200 || r.statusCode() == 400, row + ": " + r.statusCode() + " " + r.asString());
                if (r.statusCode() == 400) {
                    // the moving boundary fixture names its variables as the results do: this row only checks access
                    assertFieldError(r, VtuMapper.VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME);
                }
            }
        }
        if (status == 404) {
            assertEquals(0, vtuTouched, row + ": a refused read never touches storage");
            assertEquals(touched, storage.touched.get(), row + ": a refused read never touches storage");
        }
        assertReservationsReleased();
    }

    @Test
    public void anonymousReadsOffIs401() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        assertProblem(given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token")
                .get(vtuVariables(sim)), 401, ProblemType.NOT_AUTHENTICATED);
    }

    // ------------------------------------------------------------------ VTU: equality with RPC over HTTP (§8 item 2)

    static Stream<String> vtuFixtures() {
        return Stream.of("CHOMBO", "MOVING_BOUNDARY");
    }

    @ParameterizedTest
    @MethodSource("vtuFixtures")
    public void vtuOverHttpIsWhatRpcAnswers(String name) throws Exception {
        use(install(name.equals("CHOMBO") ? CHOMBO : MOVING_BOUNDARY));
        KeyValue sim = bobsSimulation();
        DataServerImpl rpc = storage.rpc();
        try {
            VCSimulationDataIdentifier id = storage.fixtureId;
            // V1
            Response v1 = as(Caller.BOB).get(vtuVariables(sim));
            v1.then().statusCode(200).header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
            VtuVariables variables = objectMapper.readValue(v1.asString(), VtuVariables.class);
            VtuVarInfo[] rpcVariables = ViewerDataStorageTest.overRpc(rpc.getVtuVarInfos(FIXTURE_OWNER, EMPTY, id));
            ViewerDataStorageTest.assertSameVariables(rpcVariables, VtuMapper.fromDto(variables));
            as(Caller.BOB).header("If-None-Match", v1.header("ETag")).get(vtuVariables(sim)).then().statusCode(304);

            double[] times = storage.real.read(id).times;
            ResultsFormat format = storage.real.read(id).format;
            int meshTimes = format == ResultsFormat.CHOMBO ? 1 : times.length;
            // V2: Arrow (the desktop's) and JSON, both what RPC answers
            for (int t = 0; t < meshTimes; t++) {
                VtuFileContainer expected = ViewerDataStorageTest.overRpc(rpc.getEmptyVtuMeshFiles(FIXTURE_OWNER, id, t));
                Response arrow = as(Caller.BOB, false).accept(ARROW).get(vtuMeshes(sim, t));
                arrow.then().statusCode(200).contentType(ARROW);
                ViewerDataStorageTest.assertSameMeshes(expected, VtuMapper.meshesFromArrow(new ByteArrayInputStream(arrow.asByteArray())),
                        name + " t" + t + " Arrow");
                Response json = as(Caller.BOB).accept("application/json").get(vtuMeshes(sim, t));
                json.then().statusCode(200);
                ViewerDataStorageTest.assertSameMeshes(expected, VtuMapper.meshesFromDto(objectMapper.readValue(json.asString(),
                        org.vcell.api.dto.data.VtuMeshes.class)), name + " t" + t + " JSON");
                assertFalse(arrow.header("ETag").equals(json.header("ETag")), "one URL, two representations");
                as(Caller.BOB, false).accept(ARROW).header("If-None-Match", arrow.header("ETag")).get(vtuMeshes(sim, t))
                        .then().statusCode(304);
            }
            // V3: every variable at every time, bit-identical to RPC, or failing on both
            int compared = 0;
            for (VtuVarInfo var : rpcVariables) {
                for (int t = 0; t < times.length; t++) {
                    double[] expected;
                    try {
                        expected = ViewerDataStorageTest.overRpc(rpc.getVtuMeshData(FIXTURE_OWNER, EMPTY, id, var, times[t]));
                    } catch (DataAccessException e) {
                        // never a server error: what has no values on the mesh is a 400
                        assertProblem(as(Caller.BOB, false).accept(ARROW).get(vtuValues(sim, var.name, var.domainName, t)),
                                400, ProblemType.VALIDATION_FAILED);
                        continue;
                    }
                    Response r = as(Caller.BOB, false).accept(ARROW).get(vtuValues(sim, var.name, var.domainName, t));
                    if (expected == null) {
                        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
                        continue;
                    }
                    r.then().statusCode(200);
                    double[] actual = VtuMapper.fieldFromArrow(new ByteArrayInputStream(r.asByteArray()), VtuMapper.fillFor(format));
                    ViewerDataStorageTest.assertBitIdentical(expected, actual, name + " " + var.name + " t" + t);
                    compared++;
                }
            }
            assertTrue(compared > 0, "some values compared");
            // the JSON form, once, validated against the spec
            VtuVarInfo first = rpcVariables[0];
            Response json = as(Caller.BOB).accept("application/json").get(vtuValues(sim, first.name, first.domainName, 0));
            if (json.statusCode() == 200) {
                VtuFieldValues dto = objectMapper.readValue(json.asString(), VtuFieldValues.class);
                assertEquals(first.name, dto.variable());
                as(Caller.BOB).accept("application/json").header("If-None-Match", json.header("ETag"))
                        .get(vtuValues(sim, first.name, first.domainName, 0)).then().statusCode(304);
            }
            // the VTU went to the scratch directory, never into storage
            assertTrue(scratch.sizeBytes() > 0, "the VTU files are in scratch");
            assertStorageUnchanged(storage);
            assertReservationsReleased();
        } finally {
            storage.restoreRpcPrimary();
        }
    }

    /**
     * Functions on Chombo's VTU meshes (dev, 2026-12-09: every function of a two-domain Chombo result was a 500, and
     * RPC D22 failed the same way, because the evaluation looked {@code x} and a variable of the other domain up as
     * variables stored in the cell's domain). The fixture's functions name a domain, which its VTU listing does not
     * match, so it lists none; the functions added here name none, as on dev. Each is evaluated on v2 bit-identically
     * to RPC at every time, and what the writers do not evaluate (a size function, a Chombo membrane function) is a
     * {@code 400 unsupported-variable} on v2 where RPC fails (the membrane function was all zeros on both).
     */
    @Test
    public void chomboVtuFunctionsAreWhatRpcAnswers() throws Exception {
        use(install(CHOMBO, false, String.join("\n",
                "vtuFnXyz; ((x + (100.0 * y)) + (10000.0 * z)); ; Volume_VariableType; false",
                "vtuFnSum; (RanC_cyt + (2.0 * C_cyt)); ; Volume_VariableType; false",
                "vtuFnNested; (t * vtuFnSum); ; Volume_VariableType; false",
                "vtuFnRegion; (C_cyt / vcRegionVolume('subdomain1')); ; Volume_VariableType; false",
                "vtuFnMembrane; (2.0 * s2); ; Membrane_VariableType; false",
                "")));
        KeyValue sim = bobsSimulation();
        DataServerImpl rpc = storage.rpc();
        try {
            VCSimulationDataIdentifier id = storage.fixtureId;
            VtuVarInfo[] rpcVariables = ViewerDataStorageTest.overRpc(rpc.getVtuVarInfos(FIXTURE_OWNER, EMPTY, id));
            ViewerDataStorageTest.assertSameVariables(rpcVariables, VtuMapper.fromDto(objectMapper.readValue(
                    as(Caller.BOB).get(vtuVariables(sim)).then().statusCode(200).extract().asString(), VtuVariables.class)));
            double[] times = storage.real.read(id).times;
            ResultsFormat format = storage.real.read(id).format;
            java.util.Map<String, double[]> served = new java.util.HashMap<>();
            for (String name : List.of("vtuFnXyz", "vtuFnSum", "vtuFnNested")) {
                VtuVarInfo var = java.util.Arrays.stream(rpcVariables).filter(v -> v.name.equals(name)).findFirst().orElseThrow();
                assertNotNull(var.functionExpression, name + " is a function");
                for (int t = 0; t < times.length; t++) {
                    double[] expected = ViewerDataStorageTest.overRpc(rpc.getVtuMeshData(FIXTURE_OWNER, EMPTY, id, var, times[t]));
                    Response r = as(Caller.BOB, false).accept(ARROW).get(vtuValues(sim, var.name, var.domainName, t));
                    r.then().statusCode(200);
                    double[] actual = VtuMapper.fieldFromArrow(new ByteArrayInputStream(r.asByteArray()), VtuMapper.fillFor(format));
                    ViewerDataStorageTest.assertBitIdentical(expected, actual, name + " t" + t);
                    served.put(name + "@" + t, actual);
                }
                // the JSON form too (the web viewer's)
                Response json = as(Caller.BOB).accept("application/json").get(vtuValues(sim, var.name, var.domainName, 0));
                json.then().statusCode(200);
                assertEquals(name, objectMapper.readValue(json.asString(), VtuFieldValues.class).variable());
            }
            // the comparison can fail: one function's values are not another's (negative control)
            assertThrows(org.opentest4j.AssertionFailedError.class, () -> ViewerDataStorageTest.assertBitIdentical(
                    served.get("vtuFnSum@0"), served.get("vtuFnXyz@0"), "a different function"));
            // the values depend on where and when: x, y, z vary over the cells, t scales the nested function
            double[] xyz = served.get("vtuFnXyz@0");
            assertTrue(java.util.Arrays.stream(xyz).distinct().count() > 1, "x, y, z vary over the cells");

            for (String[] refused : new String[][] {{"vtuFnRegion", "vcRegionVolume"}, {"vtuFnMembrane", "membrane function"}}) {
                VtuVarInfo var = java.util.Arrays.stream(rpcVariables).filter(v -> v.name.equals(refused[0])).findFirst().orElseThrow();
                DataAccessException e = assertThrows(DataAccessException.class,
                        () -> rpc.getVtuMeshData(FIXTURE_OWNER, EMPTY, id, var, times[0]), refused[0] + " fails on RPC");
                assertTrue(e.getMessage().contains(refused[1]), e.getMessage());
                for (String accept : List.of(ARROW, "application/json")) {
                    Response r = as(Caller.BOB, !ARROW.equals(accept)).accept(accept).get(vtuValues(sim, var.name, var.domainName, 0));
                    assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
                    assertFieldError(r, VtuMapper.VARIABLE_PARAM, FieldValuesMapper.UNSUPPORTED_VARIABLE);
                    r.then().body("errors[0].message", org.hamcrest.Matchers.containsString(refused[1]));
                }
            }
            assertStorageUnchanged(storage);
            assertReservationsReleased();
        } finally {
            storage.restoreRpcPrimary();
        }
    }

    /**
     * Chombo results saved only in VCell's format have no VTU meshes (RPC's VTU paths throw a {@code RuntimeException},
     * which was a 500 here): info says so ({@code outputs.vtu} false), every VTU endpoint answers 400
     * {@code unsupported-format} before any VTU read, and the Chombo mesh file and field values still serve them. RPC is
     * unchanged: it still fails the same way.
     */
    @Test
    public void chomboResultsSavedInVCellFormatHaveNoVtu() throws Exception {
        use(install(CHOMBO));
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).get(job(sim) + "/info").then().statusCode(200)
                .body("format", equalTo("chombo")).body("outputs.vtu", equalTo(true));

        use(install(CHOMBO, true));
        as(Caller.BOB).get(job(sim) + "/info").then().statusCode(200)
                .body("format", equalTo("chombo")).body("outputs.vtu", equalTo(false));
        for (String path : List.of(vtuVariables(sim), vtuMeshes(sim, 0), vtuValues(sim, "C_cyt", "subdomain1", 0))) {
            for (String accept : List.of("application/json", ARROW)) {
                if (path.equals(vtuVariables(sim)) && accept.equals(ARROW)) {
                    continue;
                }
                Response r = as(Caller.BOB, !ARROW.equals(accept)).accept(accept).get(path);
                assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
                assertFieldError(r, "simulationId", VtuMapper.UNSUPPORTED_FORMAT);
                r.then().body("errors[0].message", org.hamcrest.Matchers.containsString("VCell's format"));
            }
        }
        // the results are still served as they are: the Chombo mesh file, and the values of their variables
        as(Caller.BOB, false).get(job(sim) + "/meshes/0/chombo-file").then().statusCode(200);
        String variable = as(Caller.BOB).get(job(sim) + "/info").then().extract()
                .path("variables.find { !it.function }.name");
        assertNotNull(variable, "a state variable");
        as(Caller.BOB).accept("application/json").get(job(sim) + "/field-values?variable=" + variable + "&timeIndex=0")
                .then().statusCode(200);
        assertStorageUnchanged(storage);
        assertReservationsReleased();

        // RPC unchanged: its VTU paths still fail on these results
        DataServerImpl rpc = storage.rpc();
        try {
            DataAccessException e = assertThrows(DataAccessException.class,
                    () -> rpc.getVtuVarInfos(FIXTURE_OWNER, EMPTY, storage.fixtureId));
            assertTrue(String.valueOf(e.getMessage()).contains("requires chombo data"), e.getMessage());
        } finally {
            storage.restoreRpcPrimary();
        }
    }

    @Test
    public void vtuRequestsTheResultsCannotAnswerAre400() throws Exception {
        use(install(CHOMBO));
        KeyValue sim = bobsSimulation();
        Object[][] cases = {
                {vtuMeshes(sim, null), VtuMapper.TIME_INDEX_PARAM, FieldError.REQUIRED},
                {vtuMeshes(sim, "x"), VtuMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {vtuMeshes(sim, "0&timeIndex=0"), VtuMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {vtuMeshes(sim, 1), VtuMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE},
                {vtuMeshes(sim, 99), VtuMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE},
                {vtuValues(sim, "nope", "subdomain1", 0), VtuMapper.VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME},
                {job(sim) + "/vtu/field-values?variable=a&timeIndex=0", VtuMapper.DOMAIN_PARAM, FieldError.REQUIRED},
        };
        for (Object[] c : cases) {
            Response r = as(Caller.BOB).accept("application/json").get((String) c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, (String) c[1], (String) c[2]);
        }
        // finite volume results: no VTU here, and no bundle
        use(install(FINITE_VOLUME));
        for (String path : List.of(vtuVariables(sim), vtuMeshes(sim, 0), vtuValues(sim, "a", "b", 0))) {
            Response r = as(Caller.BOB).accept("application/json").get(path);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "simulationId", VtuMapper.UNSUPPORTED_FORMAT);
        }
        Response notBundle = as(Caller.BOB, false).get(bundleFile(sim, ".zattrs"));
        assertProblem(notBundle, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(notBundle, "simulationId", VtuMapper.UNSUPPORTED_FORMAT);
        Response notChombo = as(Caller.BOB, false).get(job(sim) + "/meshes/0/chombo-file");
        assertProblem(notChombo, 400, ProblemType.VALIDATION_FAILED);
        assertReservationsReleased();
    }

    @Test
    public void vtuOverItsCapsIs413() throws Exception {
        use(install(MOVING_BOUNDARY));
        KeyValue sim = bobsSimulation();
        store.setVtuLimitsForTesting(1000L);
        // a first write: refused once written; then from the files' sizes, before they are read
        for (int i = 0; i < 2; i++) {
            assertProblem(as(Caller.BOB, false).accept(ARROW).get(vtuMeshes(sim, 0)), 413, ProblemType.TOO_LARGE);
        }
        store.setVtuLimitsForTesting(null);
        as(Caller.BOB, false).accept(ARROW).get(vtuMeshes(sim, 0)).then().statusCode(200);
        assertReservationsReleased();
    }

    @ParameterizedTest(name = "{0}, over the anonymous byte share -> anonymous share {3}")
    @MethodSource("org.vcell.restq.v2.data.DatasetInfoResourceTest#anonymousShareMatrix")
    public void anonymousByteShareMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                                         boolean anonymousShare) throws Exception {
        store.setAnonymousInflightBytesForTesting(1_000L);
        try {
            reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                    .reservations();
        } finally {
            store.setAnonymousInflightBytesForTesting(null);
        }
        KeyValue sim = simulation(reach);
        Response r = as(Caller.valueOf(caller.name()), false).accept(ARROW).get(vtuMeshes(sim, 0));
        if (anonymousShare) {
            assertProblem(r, 413, ProblemType.TOO_LARGE);
            assertTrue(r.path("detail").toString().contains("Sign in"), row + ": " + r.path("detail"));
        } else {
            r.then().statusCode(200);
        }
        assertReservationsReleased();
        assertEquals(0, reservations.anonymousReservedBytes());
    }

    // ------------------------------------------------------------------ the scratch directory (VD-1)

    @Test
    public void theScratchDirectoryIsWrittenOnceAndSwept() throws Exception {
        use(install(MOVING_BOUNDARY));
        KeyValue sim = bobsSimulation();
        as(Caller.BOB, false).accept(ARROW).get(vtuMeshes(sim, 1)).then().statusCode(200);
        long size = scratch.sizeBytes();
        assertTrue(size > 0);
        int writes = storage.touched.get();
        as(Caller.BOB, false).accept(ARROW).get(vtuMeshes(sim, 1)).then().statusCode(200);
        assertEquals(size, scratch.sizeBytes(), "taken from scratch, not written again");
        // the sweeper keeps the budget
        VtuScratch small = new VtuScratch(scratch.root(), 1);
        small.sweep();
        assertEquals(0, scratch.sizeBytes(), "over a budget of 1 byte everything goes");
        as(Caller.BOB, false).accept(ARROW).get(vtuMeshes(sim, 1)).then().statusCode(200);
        assertTrue(scratch.sizeBytes() > 0, "written again on the next request");
        assertTrue(storage.touched.get() > writes);
        assertStorageUnchanged(storage);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ FEniCSx bundles (B1-B4)

    static Stream<String> bundleFixtures() {
        return Stream.of("RECEPTOR_2D", "MOVING_TRANSLATE");
    }

    @ParameterizedTest
    @MethodSource("bundleFixtures")
    public void bundlesOverHttpAreWhatRpcAnswers(String name) throws Exception {
        String[] fixture = name.equals("RECEPTOR_2D") ? RECEPTOR_2D : MOVING_TRANSLATE;
        use(installBundle(fixture));
        KeyValue sim = bobsSimulation();
        DataSetControllerImpl dsc = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                storage.rpcPrimary, storage.rpcPrimary);
        DataServerImpl rpc = new DataServerImpl(dsc, null);
        VCSimulationDataIdentifier id = storage.fixtureId;
        Path bundle = storage.primary.toPath().resolve(FIXTURE_OWNER.getName()).resolve("SimID_" + fixture[1] + "_0_.fenics");
        List<String> paths = new ArrayList<>();
        try (Stream<Path> files = Files.walk(bundle)) {
            files.filter(Files::isRegularFile).forEach(p -> paths.add(bundle.relativize(p).toString().replace(File.separatorChar, '/')));
        }
        java.util.Collections.sort(paths);
        // B1: every file
        for (String path : paths) {
            Response r = as(Caller.BOB, false).get(bundleFile(sim, path));
            r.then().statusCode(200).contentType(FenicsBundleReader.mediaTypeOf(path));
            assertArrayEquals(rpc.getFenicsBundleFile(FIXTURE_OWNER, id, path), r.asByteArray(), path);
        }
        String vtu = paths.stream().filter(p -> p.endsWith(".vtu")).findFirst().orElseThrow();
        Response first = as(Caller.BOB, false).header("Accept-Encoding", "gzip").get(bundleFile(sim, vtu));
        first.then().statusCode(200).header("Content-Encoding", equalTo("gzip"));
        as(Caller.BOB, false).header("If-None-Match", first.header("ETag")).get(bundleFile(sim, vtu)).then().statusCode(304);
        assertProblem(as(Caller.BOB, false).get(bundleFile(sim, "no/such/0.0")), 404, ProblemType.NOT_FOUND);
        // B2: a prefix at a reduced budget, then the rest, as RPC answers
        store.setBundleLimitsForTesting(128L << 20, 4096L, (long) FenicsBundle.MAX_SAMPLE_VALUES);
        List<String> asked = new ArrayList<>(paths.subList(0, Math.min(paths.size(), 20)));
        asked.add(2, "no/such/0.0");
        Response files = post(Caller.BOB, job(sim) + "/fenics-bundle/files/query", new FenicsBundleFilesQuery(asked), ARROW);
        files.then().statusCode(200).contentType(ARROW);
        byte[][] got = FenicsBundleMapper.filesFromArrow(new ByteArrayInputStream(files.asByteArray()));
        byte[][] expected = dsc.getFenicsBundleFiles(id, asked.toArray(new String[0]), 4096L);
        assertEquals(expected.length, got.length, "the same prefix");
        for (int i = 0; i < got.length; i++) {
            assertArrayEquals(expected[i], got[i], asked.get(i));
        }
        byte[][] json = FenicsBundleMapper.filesFromDto(objectMapper.readValue(post(Caller.BOB, job(sim) + "/fenics-bundle/files/query",
                new FenicsBundleFilesQuery(asked), "application/json").asString(), org.vcell.api.dto.data.FenicsBundleFiles.class));
        assertArrayEquals(expected[0], json[0]);
        store.setBundleLimitsForTesting(null, null, null);
        // B3: an array's rows, Arrow and JSON
        TreeMap<String, int[]> arrays = ViewerDataStorageTest.arrays(bundle);
        String array = arrays.keySet().stream().filter(a -> !a.startsWith("stats") && !a.endsWith("_coords")).findFirst().orElseThrow();
        int[] shape = arrays.get(array);
        int n = ViewerDataStorageTest.rowLength(shape);
        List<Integer> indices = List.of(0, n / 2, n - 1);
        List<Integer> rowList = new ArrayList<>();
        for (int r = 0; r < shape[0]; r++) {
            rowList.add(r);
        }
        FenicsSamplesQuery q = new FenicsSamplesQuery(List.of(array), indices, rowList);
        FenicsSamples rpcSamples = rpc.getFenicsBundleSamples(FIXTURE_OWNER, id, new String[]{array},
                FenicsBundleMapper.ints(indices), FenicsBundleMapper.ints(rowList));
        Response samples = post(Caller.BOB, job(sim) + "/fenics-bundle/samples/query", q, ARROW);
        samples.then().statusCode(200);
        ViewerDataStorageTest.assertSameSamples(rpcSamples,
                FenicsBundleMapper.samplesFromArrow(new ByteArrayInputStream(samples.asByteArray())), array + " Arrow");
        Response samplesJson = post(Caller.BOB, job(sim) + "/fenics-bundle/samples/query", q, "application/json");
        samplesJson.then().statusCode(200);
        ViewerDataStorageTest.assertSameSamples(rpcSamples, FenicsBundleMapper.samplesFromDto(objectMapper.readValue(
                samplesJson.asString(), org.vcell.api.dto.data.FenicsSamples.class)), array + " JSON");
        // CD-106: one row of the JSON form over the JSON reply's values is a reply-size cap, 413 too-large (it was 400
        // invalid-value); the Arrow form of the same query is served. A JSON cap of 2 values makes 3 indices too many.
        store.setBundleLimitsForTesting(128L << 20, FenicsBundleMapper.MAX_FILES_BYTES, (long) FenicsBundle.MAX_SAMPLE_VALUES,
                0L, 2L);
        FenicsSamplesQuery oneRow = new FenicsSamplesQuery(List.of(array), indices, List.of(0));
        Response overJson = post(Caller.BOB, job(sim) + "/fenics-bundle/samples/query", oneRow, "application/json");
        assertProblem(overJson, 413, ProblemType.TOO_LARGE);
        post(Caller.BOB, job(sim) + "/fenics-bundle/samples/query", oneRow, ARROW).then().statusCode(200);
        store.setBundleLimitsForTesting(null, null, null);
        // B4: the moving mesh
        if (fixture == MOVING_TRANSLATE) {
            List<Double> points = new ArrayList<>();
            double[] pts = new double[3 * 41];
            for (int i = 0; i <= 40; i++) {
                pts[3 * i] = 0.5 + 9.3 * i / 40;
                pts[3 * i + 1] = 5.01 + 0.07 * (i % 5);
            }
            for (double p : pts) {
                points.add(p);
            }
            FenicsLocatedSamplesQuery lq = new FenicsLocatedSamplesQuery("mesh/cell.vtu", "cell/_coords",
                    List.of("cell/RanC_cyt", "cell/C_cyt"), points, true, List.of(0, 3, 7));
            Response located = post(Caller.BOB, job(sim) + "/fenics-bundle/located-samples/query", lq, "application/json");
            located.then().statusCode(200);
            ViewerDataStorageTest.assertSameLocated(rpc.getFenicsBundleLocatedSamples(FIXTURE_OWNER, id, "mesh/cell.vtu",
                    "cell/_coords", new String[]{"cell/RanC_cyt", "cell/C_cyt"}, pts, true, new int[]{0, 3, 7}),
                    FenicsBundleMapper.locatedFromDto(objectMapper.readValue(located.asString(),
                            org.vcell.api.dto.data.FenicsLocatedSamples.class)));
            // CD-106: one located row over json-max-values is a reply-size cap, 413 too-large (it was 400
            // invalid-value); a JSON cap of 2 values makes the first row too many
            store.setBundleLimitsForTesting(128L << 20, FenicsBundleMapper.MAX_FILES_BYTES,
                    (long) FenicsBundle.MAX_SAMPLE_VALUES, 0L, 2L);
            assertProblem(post(Caller.BOB, job(sim) + "/fenics-bundle/located-samples/query", lq, "application/json"),
                    413, ProblemType.TOO_LARGE);
            store.setBundleLimitsForTesting(null, null, null);
        }
        assertReservationsReleased();
    }

    @Test
    public void bundleRequestsTheBundleCannotAnswerAre400() throws Exception {
        use(installBundle(RECEPTOR_2D));
        KeyValue sim = bobsSimulation();
        Object[][] files = {
                {bundleFile(sim, "../x"), "path", FieldError.INVALID_VALUE},
                {bundleFile(sim, "/abs"), "path", FieldError.INVALID_VALUE},
                {job(sim) + "/fenics-bundle/file", "path", FieldError.REQUIRED},
                {bundleFile(sim, "mem_dom"), "path", FieldError.INVALID_VALUE},   // a directory, not a file
        };
        for (Object[] c : files) {
            Response r = as(Caller.BOB, false).get((String) c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, (String) c[1], (String) c[2]);
        }
        Response tooMany = post(Caller.BOB, job(sim) + "/fenics-bundle/files/query",
                new FenicsBundleFilesQuery(java.util.Collections.nCopies(257, ".zgroup")), "application/json");
        assertProblem(tooMany, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(tooMany, "paths", ClientFunctions.TOO_MANY);
        Response badArray = post(Caller.BOB, job(sim) + "/fenics-bundle/samples/query",
                new FenicsSamplesQuery(List.of("no_such"), List.of(0), List.of(0)), "application/json");
        assertProblem(badArray, 400, ProblemType.VALIDATION_FAILED);
        Response pastRows = post(Caller.BOB, job(sim) + "/fenics-bundle/samples/query",
                new FenicsSamplesQuery(List.of("mem_dom/R"), List.of(0), List.of(9999)), "application/json");
        assertProblem(pastRows, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(pastRows, "rows", FieldError.OUT_OF_RANGE);
        Response nonFinite = as(Caller.BOB).contentType("application/json")
                .body("{\"meshPath\":\"mesh/cyto_dom.vtu\",\"coordsPath\":\"c\",\"arrays\":[],\"points\":[0,\"NaN\",0],\"rows\":[0]}")
                .post(job(sim) + "/fenics-bundle/located-samples/query");
        assertProblem(nonFinite, 400, ProblemType.VALIDATION_FAILED);
        // a body over the limit is refused before it is read: 413 request-too-large (CD-30; it was 400 too-many)
        Response huge = as(Caller.BOB).contentType("application/json")
                .body("{\"paths\":[\"" + "a".repeat((int) FenicsBundleResource.MAX_BODY_BYTES) + "\"]}")
                .post(job(sim) + "/fenics-bundle/files/query");
        assertProblem(huge, 413, ProblemType.REQUEST_TOO_LARGE);
        assertFieldError(huge, "body", ClientFunctions.TOO_MANY);
        // a file over the size cap, from its size, before it is read
        store.setBundleLimitsForTesting(10L, FenicsBundleMapper.MAX_FILES_BYTES, (long) FenicsBundle.MAX_SAMPLE_VALUES);
        assertProblem(as(Caller.BOB, false).get(bundleFile(sim, ".zattrs")), 413, ProblemType.TOO_LARGE);
        assertProblem(post(Caller.BOB, job(sim) + "/fenics-bundle/files/query", new FenicsBundleFilesQuery(List.of(".zattrs")),
                ARROW), 413, ProblemType.TOO_LARGE);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ M1: the Chombo mesh file (VD-4)

    @Test
    public void theChomboMeshFileIsTheMeshRpcAnswers() throws Exception {
        use(install(CHOMBO));
        KeyValue sim = bobsSimulation();
        Response r = as(Caller.BOB, false).get(job(sim) + "/meshes/0/chombo-file");
        r.then().statusCode(200).contentType(SimulationDataStore.CHOMBO_MESH_MEDIA_TYPE);
        File file = storage.real.chomboMeshFile(storage.fixtureId);
        assertNotNull(file);
        assertArrayEquals(Files.readAllBytes(file.toPath()), r.asByteArray(), "the file's bytes unchanged");
        // the desktop reads it with the server's own reader: the mesh RPC answers
        Path copy = Files.write(root.resolve("received.mesh.hdf5"), r.asByteArray());
        CartesianMeshChombo read = CartesianMeshChombo.readMeshFile(copy.toFile());
        DataServerImpl rpc = storage.rpc();
        try {
            CartesianMesh rpcMesh = ViewerDataStorageTest.overRpc(rpc.getMesh(FIXTURE_OWNER, storage.fixtureId));
            assertTrue(rpcMesh instanceof CartesianMeshChombo);
            // the same mesh: what RPC sends and what the desktop reads from the file serialize alike
            java.io.ByteArrayOutputStream a = new java.io.ByteArrayOutputStream(), b = new java.io.ByteArrayOutputStream();
            try (java.io.ObjectOutputStream oa = new java.io.ObjectOutputStream(a); java.io.ObjectOutputStream ob = new java.io.ObjectOutputStream(b)) {
                oa.writeObject(rpcMesh);
                ob.writeObject(read);
            }
            assertArrayEquals(a.toByteArray(), b.toByteArray(), "the same Chombo mesh");
        } finally {
            storage.restoreRpcPrimary();
        }
        as(Caller.BOB, false).header("If-None-Match", r.header("ETag")).get(job(sim) + "/meshes/0/chombo-file").then().statusCode(304);
        assertProblem(as(Caller.BOB, false).get(job(sim) + "/meshes/1/chombo-file"), 404, ProblemType.NOT_FOUND);
        store.setChomboMeshFileMaxBytesForTesting(10L);
        assertProblem(as(Caller.BOB, false).get(job(sim) + "/meshes/0/chombo-file"), 413, ProblemType.TOO_LARGE);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ E1: post-processing variables (VD-5)

    @Test
    public void aPostProcessingVariableIsTheBlockRpcAnswers() throws Exception {
        use(install(POST_PROCESSING));
        KeyValue sim = bobsSimulation();
        double[] times = storage.real.read(storage.fixtureId).times;
        DataServerImpl rpc = storage.rpc();
        try {
            for (String variable : List.of("projectionZ", "fluor")) {
                for (int t = 0; t < times.length; t++) {
                    double[] expected = ViewerDataStorageTest.overRpc(
                            rpc.getSimDataBlock(EMPTY, FIXTURE_OWNER, storage.fixtureId, variable, times[t])).getData();
                    String path = job(sim) + "/field-values?variable=" + variable + "&timeIndex=" + t;
                    Response json = as(Caller.BOB).accept("application/json").get(path);
                    json.then().statusCode(200).body("kind", equalTo(VariableKind.POST_PROCESSING.value()))
                            .body("meshId", equalTo(FieldReader.POST_PROCESSING_MESH_ID));
                    FieldValues dto = objectMapper.readValue(json.asString(), FieldValues.class);
                    double[] actual = dto.values().stream().mapToDouble(v -> v == null ? Double.NaN : v).toArray();
                    ViewerDataStorageTest.assertBitIdentical(expected, actual, variable + " t" + t + " JSON");
                    Response arrow = as(Caller.BOB, false).accept(ARROW).get(path);
                    FieldValues fromArrow = FieldValuesMapper.fromArrow(new ByteArrayInputStream(arrow.asByteArray()));
                    assertEquals(dto.values(), fromArrow.values(), variable + " t" + t + " Arrow");
                    as(Caller.BOB).accept("application/json").header("If-None-Match", json.header("ETag")).get(path)
                            .then().statusCode(304);
                }
            }
        } finally {
            storage.restoreRpcPrimary();
        }
        assertReservationsReleased();
    }
}
