package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.math.VariableType;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.parser.Expression;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.messaging.SimulationDataClient;
import org.vcell.api.messaging.SimulationDataV2Facade;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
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
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.util.document.VersionableType;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

/**
 * The desktop's results facade with the 3D viewer data group switched on ({@link SimulationDataV2Facade}, design
 * docs/api-v2-3d-viewer-data-design.md §8 items 2 and 4, build step 10) against this server, on the repository's
 * fixtures: every answer {@code FieldViewerServer} and {@code DataServerBundleStore} get equals what
 * {@link DataServerImpl} answers for the same files over RPC (serialized and read back, as the desktop holds it):
 * <ul>
 *   <li>VTU, Chombo 3D and moving boundary 2D: D23, D21 at every mesh time (byte-identical VTU per domain), D22 for every
 *       variable at every time (bit-identical, Chombo's sentinel included, or failing where RPC fails), D24;</li>
 *   <li>D5 of Chombo results (M1): the same {@code CartesianMeshChombo}, then revalidated with a {@code 304};</li>
 *   <li>FEniCSx bundles, all six fixtures: D9 for every file, an absent file (a running run's missing chunk) and a
 *       bundle-less dataset both {@code null}; D12 as a prefix at a reduced budget, read to the end by asking again as
 *       {@code DataServerBundleStore} does; D11 as a prefix at a reduced budget; D10, the moving mesh, on
 *       {@code moving_translate} as a prefix, and each answered row what RPC answers for it;</li>
 *   <li>failures: Chombo results saved only in VCell's format fail on both (v2's {@code 400 unsupported-format} is the
 *       {@link DataAccessException} RPC throws), and a non-empty {@code OutputContext} is refused;</li>
 *   <li>a signed-out caller reads a public dataset; with the group switch off (negative control) nothing reaches the
 *       3D viewer endpoints and every call is RPC's, except the Chombo mesh, which is M1 whatever the group switch says
 *       (lead architect, 2026-12-09).</li>
 * </ul>
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class DesktopViewerDataFacadeEquivalenceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final User FIXTURE_OWNER = MeshResourceTest.FIXTURE_OWNER;
    static final String SITE = "TEST2";
    static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    @Inject
    SimulationDataStore store;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private Path root;
    private static String previousServerID;
    private static boolean previousMongoEnabled;
    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private ViewerDataResourceTest.ViewerStorage storage;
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
        root = Files.createTempDirectory("desktop-viewer-data-test");
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        store.setVtuScratchForTesting(new VtuScratch(root.resolve("scratch"), 1L << 30));
        store.setVtuLimitsForTesting(null);
        store.setBundleLimitsForTesting(null, null, null);
        previousStorage = null;
    }

    @AfterEach
    public void cleanup() throws Exception {
        if (previousStorage != null) {
            store.setStorageForTesting(previousStorage);
        }
        store.setVtuScratchForTesting(null);
        store.setVtuLimitsForTesting(null);
        store.setBundleLimitsForTesting(null, null, null);
        store.clearCachesForTesting();
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        ViewerDataStorageTest.readOnly(root, false);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    // ------------------------------------------------------------------ fixtures

    private void use(ViewerDataResourceTest.ViewerStorage s) {
        storage = s;
        DatasetStorage replaced = store.setStorageForTesting(s);
        if (previousStorage == null) {
            previousStorage = replaced;
        }
        store.clearCachesForTesting();
    }

    /** A results fixture (storage read-only), with a writable copy of its own for RPC. */
    private ViewerDataResourceTest.ViewerStorage install(String[] fixture, boolean vcellFormatOnly) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = ViewerDataStorageTest.install(Paths.get(fixture[0]), fixture[1], base);
        ViewerDataResourceTest.ViewerStorage s = new ViewerDataResourceTest.ViewerStorage(primary.toFile(), fixture[1]);
        s.rpcPrimary = ViewerDataStorageTest.install(Paths.get(fixture[0]), fixture[1], base.resolve("rpc")).toFile();
        if (vcellFormatOnly) {
            ViewerDataStorageTest.vcellFormatOnly(primary, fixture[1]);
            ViewerDataStorageTest.vcellFormatOnly(s.rpcPrimary.toPath(), fixture[1]);
        }
        s.before = ViewerDataStorageTest.tree(primary);
        ViewerDataStorageTest.readOnly(primary, true);
        return s;
    }

    /** A bundle fixture, read by both sides from the same files. */
    private ViewerDataResourceTest.ViewerStorage installBundle(String fixture) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = ViewerDataStorageTest.installBundle(fixture, "900" + documents, base);
        ViewerDataResourceTest.ViewerStorage s = new ViewerDataResourceTest.ViewerStorage(primary.toFile(), "900" + documents);
        s.rpcPrimary = primary.toFile();
        return s;
    }

    private Path bundleDir() {
        return storage.primary.toPath().resolve(FIXTURE_OWNER.getName())
                .resolve("SimID_" + storage.fixtureId.getSimulationKey() + "_0_.fenics");
    }

    /** A simulation of {@code owner} with a completed job 0 that has data; public if asked. */
    private KeyValue simulation(User owner, boolean isPublic) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DesktopViewer" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue sim = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList()[0];
        if (isPublic) {
            new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory())
                    .groupSetPublic(owner, VersionableType.BioModelMetaData, saved.getVersion().getVersionKey());
        }
        rows.insert(owner, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return sim;
    }

    /** RPC as the facade calls it: {@code DataServerImpl} over the fixture, its answers serialized; every call recorded. */
    static final class Rpc implements SimulationDataV2Facade.Legacy {
        final DataServerImpl rpc;
        final VCSimulationDataIdentifier fixtureId;
        final List<String> calls = new CopyOnWriteArrayList<>();

        Rpc(DataServerImpl rpc, VCSimulationDataIdentifier fixtureId) {
            this.rpc = rpc;
            this.fixtureId = fixtureId;
        }

        private <T> T over(String call, Answer<T> a) throws DataAccessException {
            calls.add(call);
            try {
                return ViewerDataStorageTest.overRpc(a.get());
            } catch (DataAccessException e) {
                throw e;
            } catch (Exception e) {
                throw new DataAccessException(e.getMessage(), e);
            }
        }

        interface Answer<T> {
            T get() throws Exception;
        }

        @Override
        public DataIdentifier[] getDataIdentifiers(OutputContext oc, VCDataIdentifier id) throws DataAccessException {
            return over("getDataIdentifiers", () -> rpc.getDataIdentifiers(oc, FIXTURE_OWNER, fixtureId));
        }

        @Override
        public double[] getDataSetTimes(VCDataIdentifier id) throws DataAccessException {
            return over("getDataSetTimes", () -> rpc.getDataSetTimes(FIXTURE_OWNER, fixtureId));
        }

        @Override
        public AnnotatedFunction[] getFunctions(OutputContext oc, VCDataIdentifier id) throws DataAccessException {
            return over("getFunctions", () -> rpc.getFunctions(oc, FIXTURE_OWNER, fixtureId));
        }

        @Override
        public boolean getParticleDataExists(VCDataIdentifier id) throws DataAccessException {
            return over("getParticleDataExists", () -> rpc.getParticleDataExists(FIXTURE_OWNER, fixtureId));
        }

        @Override
        public double[] getVtuTimes(VCDataIdentifier id) throws DataAccessException {
            return over("getVtuTimes", () -> rpc.getVtuTimes(FIXTURE_OWNER, fixtureId));
        }

        @Override
        public CartesianMesh getMesh(VCDataIdentifier id) throws DataAccessException {
            return over("getMesh", () -> rpc.getMesh(FIXTURE_OWNER, fixtureId));
        }

        @Override
        public SimDataBlock getSimDataBlock(OutputContext oc, VCDataIdentifier id, String variable, double time)
                throws DataAccessException {
            return over("getSimDataBlock", () -> rpc.getSimDataBlock(oc, FIXTURE_OWNER, fixtureId, variable, time));
        }

        @Override
        public ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) throws DataAccessException {
            return over("getParticleDataBlock", () -> rpc.getParticleDataBlock(FIXTURE_OWNER, fixtureId, time));
        }

        @Override
        public VtuVarInfo[] getVtuVarInfos(OutputContext oc, VCDataIdentifier id) throws DataAccessException {
            return over("getVtuVarInfos", () -> rpc.getVtuVarInfos(FIXTURE_OWNER, oc, fixtureId));
        }

        @Override
        public VtuFileContainer getEmptyVtuMeshFiles(VCDataIdentifier id, int timeIndex) throws DataAccessException {
            return over("getEmptyVtuMeshFiles", () -> rpc.getEmptyVtuMeshFiles(FIXTURE_OWNER, fixtureId, timeIndex));
        }

        @Override
        public double[] getVtuMeshData(OutputContext oc, VCDataIdentifier id, VtuVarInfo variable, double time)
                throws DataAccessException {
            return over("getVtuMeshData", () -> rpc.getVtuMeshData(FIXTURE_OWNER, oc, fixtureId, variable, time));
        }

        @Override
        public byte[] getFenicsBundleFile(VCDataIdentifier id, String relativePath) throws DataAccessException {
            return over("getFenicsBundleFile", () -> rpc.getFenicsBundleFile(FIXTURE_OWNER, fixtureId, relativePath));
        }

        @Override
        public byte[][] getFenicsBundleFiles(VCDataIdentifier id, String[] relativePaths) throws DataAccessException {
            return over("getFenicsBundleFiles", () -> rpc.getFenicsBundleFiles(FIXTURE_OWNER, fixtureId, relativePaths));
        }

        @Override
        public FenicsSamples getFenicsBundleSamples(VCDataIdentifier id, String[] arrayPaths, int[] indices, int[] rows)
                throws DataAccessException {
            return over("getFenicsBundleSamples", () -> rpc.getFenicsBundleSamples(FIXTURE_OWNER, fixtureId, arrayPaths, indices, rows));
        }

        @Override
        public FenicsLocatedSamples getFenicsBundleLocatedSamples(VCDataIdentifier id, String meshPath, String coordsPath,
                                                                  String[] arrayPaths, double[] points, boolean snap, int[] rows)
                throws DataAccessException {
            return over("getFenicsBundleLocatedSamples", () -> rpc.getFenicsBundleLocatedSamples(FIXTURE_OWNER, fixtureId,
                    meshPath, coordsPath, arrayPaths, points, snap, rows));
        }
    }

    /** The v2 client, recording the 3D viewer data requests too. */
    static final class Recording extends DesktopDataFacadeEquivalenceTest.Recording {
        final List<String> viewer = new CopyOnWriteArrayList<>();

        Recording(SimulationDataClient http) {
            super(http);
        }

        private <T> Answer<T> note(String what, Answer<T> a) {
            viewer.add(what + (a.notModified() ? " 304" : " 200"));
            return a;
        }

        @Override
        public Answer<VtuVariables> getVtuVariables(String s, int j) throws ApiException {
            return note("vtu/variables", http.getVtuVariables(s, j));
        }

        @Override
        public <T> Answer<T> getVtuMeshes(String s, int j, int t, Decoder<T> d) throws ApiException {
            return note("vtu/meshes@" + t, http.getVtuMeshes(s, j, t, d));
        }

        @Override
        public <T> Answer<T> getVtuFieldValues(String s, int j, String v, String dom, int t, Decoder<T> d) throws ApiException {
            return note("vtu/field-values", http.getVtuFieldValues(s, j, v, dom, t, d));
        }

        @Override
        public <T> Answer<T> getChomboMeshFile(String s, int j, String m, String inm, Decoder<T> d) throws ApiException {
            return note("chombo-file", http.getChomboMeshFile(s, j, m, inm, d));
        }

        @Override
        public <T> Answer<T> getFenicsBundleFile(String s, int j, String p, Decoder<T> d) throws ApiException {
            return note("bundle/file", http.getFenicsBundleFile(s, j, p, d));
        }

        @Override
        public <T> Answer<T> queryFenicsBundleFiles(String s, int j, FenicsBundleFilesQuery q, Decoder<T> d) throws ApiException {
            return note("bundle/files", http.queryFenicsBundleFiles(s, j, q, d));
        }

        @Override
        public <T> Answer<T> queryFenicsBundleSamples(String s, int j, FenicsSamplesQuery q, Decoder<T> d) throws ApiException {
            return note("bundle/samples", http.queryFenicsBundleSamples(s, j, q, d));
        }

        @Override
        public Answer<org.vcell.api.dto.data.FenicsLocatedSamples> queryFenicsBundleLocatedSamples(String s, int j,
                FenicsLocatedSamplesQuery q) throws ApiException {
            return note("bundle/located", http.queryFenicsBundleLocatedSamples(s, j, q));
        }
    }

    record Wired(SimulationDataV2Facade facade, Rpc rpc, Recording v2, VCSimulationDataIdentifier id) {
    }

    /** The facade as bob (linked to vcellNagios) on a simulation of vcellNagios, or signed out on a public one. */
    private Wired wire(boolean signedIn, boolean viewerData, DataServerImpl rpc) throws Exception {
        ApiClient client;
        KeyValue sim;
        User owner;
        if (signedIn) {
            client = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
            TestEndpointUtils.mapApiClientToNagios(client);
            owner = NAGIOS;
            sim = simulation(NAGIOS, false);
        } else {
            client = TestEndpointUtils.createUnAuthenticatedAPIClient(testPort);
            owner = OTHER_OWNER;
            sim = simulation(OTHER_OWNER, true);
        }
        Rpc r = new Rpc(rpc, storage.fixtureId);
        Recording v2 = new Recording(SimulationDataClient.over(timeout -> client, true));
        return new Wired(new SimulationDataV2Facade(r, v2, () -> viewerData), r, v2,
                new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, owner), 0));
    }

    private DataServerImpl bundleRpc() throws Exception {
        return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                storage.rpcPrimary, storage.rpcPrimary), null);
    }

    static byte[] serialized(Object o) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
            oos.writeObject(o);
        }
        return bos.toByteArray();
    }

    // ------------------------------------------------------------------ VTU (D21-D24) and the Chombo mesh (D5, M1)

    static Stream<String> vtuFixtures() {
        return Stream.of("CHOMBO", "MOVING_BOUNDARY", "CHOMBO signed out");
    }

    @ParameterizedTest
    @MethodSource("vtuFixtures")
    public void vtuAnswersAreWhatRpcAnswers(String name) throws Exception {
        assertTrue(ArrowStream.available(), "the test JVM has --add-opens for Arrow");
        boolean chombo = name.startsWith("CHOMBO");
        use(install(chombo ? ViewerDataResourceTest.CHOMBO : ViewerDataResourceTest.MOVING_BOUNDARY, false));
        DataServerImpl rpc = storage.rpc();
        try {
            Wired w = wire(!name.endsWith("signed out"), true, rpc);
            SimulationDataV2Facade facade = w.facade();
            VCSimulationDataIdentifier fid = storage.fixtureId;

            // D24, D2 (the times D22 is asked at, as FieldViewerServer does)
            double[] times = facade.getDataSetTimes(w.id());
            assertArrayEquals(ViewerDataStorageTest.overRpc(rpc.getVtuTimes(FIXTURE_OWNER, fid)), facade.getVtuTimes(w.id()), name + ": D24");

            // D5: the mesh class FieldViewerServer picks the VTU family by; Chombo's over M1
            CartesianMesh mesh = facade.getMesh(w.id());
            if (chombo) {
                assertTrue(mesh instanceof CartesianMeshChombo, name);
                assertArrayEquals(serialized(ViewerDataStorageTest.overRpc(rpc.getMesh(FIXTURE_OWNER, fid))), serialized(mesh),
                        name + ": D5 Chombo, the same mesh");
                w.v2().viewer.clear();
                assertTrue(facade.getMesh(w.id()) == mesh, name + ": cached");
                assertEquals(List.of("chombo-file 304"), w.v2().viewer, name + ": the Chombo mesh revalidated, not read again");
            }

            // D23
            VtuVarInfo[] expectedVars = ViewerDataStorageTest.overRpc(rpc.getVtuVarInfos(FIXTURE_OWNER, NONE, fid));
            VtuVarInfo[] vars = facade.getVtuVarInfos(NONE, w.id());
            ViewerDataStorageTest.assertSameVariables(expectedVars, vars);

            // D21 at every mesh time (Chombo: one static mesh)
            int meshTimes = chombo ? 1 : times.length;
            for (int t = 0; t < meshTimes; t++) {
                ViewerDataStorageTest.assertSameMeshes(ViewerDataStorageTest.overRpc(rpc.getEmptyVtuMeshFiles(FIXTURE_OWNER, fid, t)),
                        facade.getEmptyVtuMeshFiles(w.id(), t), name + " D21 t" + t);
            }
            if (chombo) {
                // a Chombo time index past 0: RPC throws, v2 400 out-of-range, both a DataAccessException-family failure
                assertThrows(Exception.class, () -> rpc.getEmptyVtuMeshFiles(FIXTURE_OWNER, fid, 1));
                assertThrows(DataAccessException.class, () -> facade.getEmptyVtuMeshFiles(w.id(), 1));
            }

            // D22: every variable at every time, bit-identical, or failing on both
            int compared = 0;
            boolean someChange = false;
            for (VtuVarInfo var : vars) {
                double[] first = null;
                for (int t = 0; t < times.length; t++) {
                    String what = name + " " + var.name + "@" + var.domainName + " t" + t;
                    double[] expected;
                    try {
                        expected = ViewerDataStorageTest.overRpc(rpc.getVtuMeshData(FIXTURE_OWNER, NONE, fid, var, times[t]));
                    } catch (Exception e) {
                        double time = times[t];
                        assertThrows(DataAccessException.class, () -> facade.getVtuMeshData(NONE, w.id(), var, time),
                                what + ": RPC fails (" + e.getMessage() + ")");
                        continue;
                    }
                    if (expected == null) {
                        double time = times[t];
                        assertThrows(DataAccessException.class, () -> facade.getVtuMeshData(NONE, w.id(), var, time), what);
                        continue;
                    }
                    double[] got = facade.getVtuMeshData(NONE, w.id(), var, times[t]);
                    ViewerDataStorageTest.assertBitIdentical(expected, got, what);
                    if (first == null) {
                        first = got;
                    } else if (!Arrays.equals(first, got)) {
                        someChange = true;
                    }
                    compared++;
                }
            }
            assertTrue(compared > 0, name + ": compared some values");
            assertTrue(someChange, name + ": some variable changes over time (negative control: one time for every index fails)");

            // a time the results do not have: RPC's message
            DataAccessException missing = assertThrows(DataAccessException.class,
                    () -> facade.getVtuMeshData(NONE, w.id(), vars[0], -12.5));
            assertTrue(missing.getMessage().contains("not found at time -12.5"), missing.getMessage());
            // an OutputContext with functions: refused, never sent
            OutputContext withFunction = new OutputContext(new AnnotatedFunction[]{new AnnotatedFunction("f2", new Expression("1.0"),
                    null, "f2", null, VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
            int before = w.v2().viewer.size();
            assertThrows(DataAccessException.class, () -> facade.getVtuVarInfos(withFunction, w.id()));
            assertEquals(before, w.v2().viewer.size());

            // only v2 for the 3D viewer's data: RPC was called by this test, never by the facade
            assertEquals(List.of(), w.rpc().calls, name + ": the facade made no RPC call");
            assertTrue(w.v2().viewer.contains("vtu/variables 200"), name);
            // storage unchanged: the server wrote only to scratch
            ViewerDataStorageTest.readOnly(storage.primary.toPath(), false);
            assertEquals(storage.before, ViewerDataStorageTest.tree(storage.primary.toPath()), name + ": storage byte-identical");
        } finally {
            storage.restoreRpcPrimary();
        }
    }

    /** Chombo results saved only in VCell's format: RPC throws, and v2's 400 unsupported-format is the same exception. */
    @Test
    public void vtuOfChomboResultsWithoutChomboOutputFailsAsOnRpc() throws Exception {
        use(install(ViewerDataResourceTest.CHOMBO, true));
        DataServerImpl rpc = storage.rpc();
        try {
            Wired w = wire(true, true, rpc);
            DataAccessException onRpc = assertThrows(DataAccessException.class,
                    () -> w.rpc().getVtuVarInfos(NONE, w.id()));
            DataAccessException onV2 = assertThrows(DataAccessException.class, () -> w.facade().getVtuVarInfos(NONE, w.id()));
            assertTrue(onRpc.getMessage().contains("requires chombo data"), onRpc.getMessage());
            assertTrue(onV2.getMessage().contains("VCell's format"), onV2.getMessage());
            assertThrows(DataAccessException.class, () -> w.facade().getEmptyVtuMeshFiles(w.id(), 0));
            // the mesh is still served (M1), as RPC serves it
            assertArrayEquals(serialized(ViewerDataStorageTest.overRpc(rpc.getMesh(FIXTURE_OWNER, storage.fixtureId))),
                    serialized(w.facade().getMesh(w.id())));
            assertEquals(List.of("getVtuVarInfos"), w.rpc().calls, "only the test's own RPC call");
        } finally {
            storage.restoreRpcPrimary();
        }
    }

    /** Negative control: with the group switch off, every 3D viewer call is RPC's; only the Chombo mesh is still M1. */
    @Test
    public void withTheGroupSwitchOffEveryCallIsRpc() throws Exception {
        use(install(ViewerDataResourceTest.CHOMBO, false));
        DataServerImpl rpc = storage.rpc();
        try {
            Wired w = wire(true, false, rpc);
            double[] times = w.facade().getDataSetTimes(w.id());
            assertTrue(w.facade().getMesh(w.id()) instanceof CartesianMeshChombo);
            VtuVarInfo[] vars = w.facade().getVtuVarInfos(NONE, w.id());
            w.facade().getEmptyVtuMeshFiles(w.id(), 0);
            w.facade().getVtuMeshData(NONE, w.id(), vars[0], times[0]);
            assertNull(w.facade().getFenicsBundleFile(w.id(), ".zattrs"), "no bundle: RPC's null");
            // the Chombo mesh is not in the group (lead architect, 2026-12-09): M1 with the group switch off too
            assertEquals(List.of("chombo-file 200"), w.v2().viewer, "no 3D viewer data request, only M1");
            assertEquals(List.of("getVtuVarInfos", "getEmptyVtuMeshFiles", "getVtuMeshData", "getFenicsBundleFile"),
                    w.rpc().calls);
        } finally {
            storage.restoreRpcPrimary();
        }
    }

    // ------------------------------------------------------------------ FEniCSx bundles (D9-D12)

    static Stream<String> bundles() {
        return ViewerDataStorageTest.bundles();
    }

    @ParameterizedTest
    @MethodSource("bundles")
    public void bundleAnswersAreWhatRpcAnswers(String fixture) throws Exception {
        assertTrue(ArrowStream.available(), "the test JVM has --add-opens for Arrow");
        use(installBundle(fixture));
        DataServerImpl rpc = bundleRpc();
        Wired w = wire(true, true, rpc);
        SimulationDataV2Facade facade = w.facade();
        VCSimulationDataIdentifier fid = storage.fixtureId;
        Path bundle = bundleDir();
        List<String> paths = new ArrayList<>();
        try (Stream<Path> files = Files.walk(bundle)) {
            files.filter(Files::isRegularFile).forEach(p -> paths.add(bundle.relativize(p).toString().replace(File.separatorChar, '/')));
        }
        Collections.sort(paths);
        assertTrue(paths.size() > 10, fixture);

        // D9: every file
        for (String path : paths) {
            assertArrayEquals(rpc.getFenicsBundleFile(FIXTURE_OWNER, fid, path), facade.getFenicsBundleFile(w.id(), path), path);
        }
        // a running run: a chunk not written yet is null on both
        String chunk = paths.stream().filter(p -> p.matches(".*/\\d+(\\.\\d+)*$")).reduce((a, b) -> b).orElseThrow();
        Files.delete(bundle.resolve(chunk));
        assertNull(rpc.getFenicsBundleFile(FIXTURE_OWNER, fid, chunk));
        assertNull(facade.getFenicsBundleFile(w.id(), chunk), chunk + ": absent, as RPC");
        paths.remove(chunk);

        // D12: a prefix at a reduced budget, then the rest by asking again (DataServerBundleStore's loop), with the absent
        // chunk in the middle
        store.setBundleLimitsForTesting(128L << 20, 4096L, (long) FenicsBundle.MAX_SAMPLE_VALUES);
        String vtu = paths.stream().filter(p -> p.endsWith(".vtu")).findFirst().orElseThrow();
        List<String> asked = new ArrayList<>(List.of(vtu));   // over the budget alone: the first reply is one file
        asked.addAll(paths.subList(0, Math.min(paths.size(), 40)));
        asked.add(Math.min(3, asked.size()), chunk);
        byte[][] first = facade.getFenicsBundleFiles(w.id(), asked.toArray(new String[0]));
        DataSetControllerImpl dsc = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                storage.rpcPrimary, storage.rpcPrimary);
        byte[][] rpcFirst = dsc.getFenicsBundleFiles(fid, asked.toArray(new String[0]), 4096L);
        assertEquals(rpcFirst.length, first.length, fixture + ": the same prefix as RPC at the same budget");
        assertTrue(first.length < asked.size(), fixture + ": a prefix (negative control of the loop below)");
        List<byte[]> all = new ArrayList<>();
        int next = 0;
        while (next < asked.size()) {
            byte[][] got = facade.getFenicsBundleFiles(w.id(), asked.subList(next, asked.size()).toArray(new String[0]));
            assertTrue(got.length > 0 && got.length <= asked.size() - next);
            all.addAll(Arrays.asList(got));
            next += got.length;
        }
        for (int i = 0; i < asked.size(); i++) {
            assertArrayEquals(rpc.getFenicsBundleFile(FIXTURE_OWNER, fid, asked.get(i)), all.get(i), asked.get(i));
        }
        store.setBundleLimitsForTesting(null, null, null);

        // D11: an array's rows, at RPC's budget and as a prefix at a reduced one
        TreeMap<String, int[]> arrays = ViewerDataStorageTest.arrays(bundle);
        String array = arrays.keySet().stream().filter(a -> !a.startsWith("stats") && !a.endsWith("_coords")).findFirst().orElseThrow();
        int[] shape = arrays.get(array);
        int n = ViewerDataStorageTest.rowLength(shape);
        int[] indices = n == 1 ? new int[]{0} : new int[]{0, n / 2, n - 1};
        int[] allRows = java.util.stream.IntStream.range(0, shape[0]).toArray();
        String[] one = {array};
        ViewerDataStorageTest.assertSameSamples(ViewerDataStorageTest.overRpc(rpc.getFenicsBundleSamples(FIXTURE_OWNER, fid, one, indices, allRows)),
                facade.getFenicsBundleSamples(w.id(), one, indices, allRows), fixture + " " + array);
        if (allRows.length > 1) {
            long budget = (long) indices.length;   // one row per reply
            store.setBundleLimitsForTesting(128L << 20, 8L << 20, budget);
            FenicsSamples prefix = facade.getFenicsBundleSamples(w.id(), one, indices, allRows);
            ViewerDataStorageTest.assertSameSamples(ViewerDataStorageTest.overRpc(dsc.getFenicsBundleSamples(fid, one, indices, allRows, budget)),
                    prefix, fixture + " prefix");
            assertTrue(prefix.rows.length < allRows.length, fixture + ": a prefix");
            store.setBundleLimitsForTesting(null, null, null);
        }

        // no bundle at all (a results fixture): null, as RPC answers
        assertEquals(List.of(), w.rpc().calls, fixture + ": the facade made no RPC call");
    }

    /** D10, the moving mesh (the path of a moving-boundary FEniCSx run): each answered row is what RPC answers for it. */
    @Test
    public void locatedSamplesOfTheMovingMeshAreWhatRpcAnswers() throws Exception {
        use(installBundle("moving_translate"));
        DataServerImpl rpc = bundleRpc();
        Wired w = wire(true, true, rpc);
        VCSimulationDataIdentifier fid = storage.fixtureId;
        double[] pts = new double[3 * 41];
        for (int i = 0; i <= 40; i++) {
            pts[3 * i] = 0.5 + 9.3 * i / 40;
            pts[3 * i + 1] = 5.01 + 0.07 * (i % 5);
        }
        String[] arrays = {"cell/RanC_cyt", "cell/C_cyt"};
        int rowCount = ViewerDataStorageTest.arrays(bundleDir()).get("cell/_coords")[0];
        int[] rowsAsked = java.util.stream.IntStream.range(0, rowCount).toArray();
        for (boolean snap : new boolean[]{true, false}) {
            int next = 0;
            while (next < rowsAsked.length) {
                int[] ask = Arrays.copyOfRange(rowsAsked, next, rowsAsked.length);
                FenicsLocatedSamples got = w.facade().getFenicsBundleLocatedSamples(w.id(), "mesh/cell.vtu", "cell/_coords", arrays,
                        pts, snap, ask);
                assertNotNull(got.rows);
                assertTrue(got.rows.length > 0 && got.rows.length <= ask.length, "a non-empty prefix");
                assertArrayEquals(Arrays.copyOf(ask, got.rows.length), got.rows, "a prefix, in order");
                ViewerDataStorageTest.assertSameLocated(ViewerDataStorageTest.overRpc(rpc.getFenicsBundleLocatedSamples(FIXTURE_OWNER, fid,
                        "mesh/cell.vtu", "cell/_coords", arrays, pts, snap, got.rows)), got);
                next += got.rows.length;
            }
        }
        // a coordinates path the bundle does not have: a failure on both (DataServerBundleStore then reads whole rows)
        assertThrows(DataAccessException.class, () -> rpc.getFenicsBundleLocatedSamples(FIXTURE_OWNER, fid, "mesh/cell.vtu",
                "no/such", arrays, pts, true, new int[]{0}));
        assertThrows(DataAccessException.class, () -> w.facade().getFenicsBundleLocatedSamples(w.id(), "mesh/cell.vtu",
                "no/such", arrays, pts, true, new int[]{0}));
        assertEquals(List.of(), w.rpc().calls);
    }

    /**
     * Negative control of the absent file's null: signed out, a private simulation's bundle file is not found (RPC
     * refuses it too), never a null the viewer would read as "not written yet".
     */
    @Test
    public void aPrivateBundleSignedOutIsNotFoundRatherThanAbsent() throws Exception {
        use(installBundle("receptor_2d"));
        KeyValue sim = simulation(OTHER_OWNER, false);
        ApiClient anonymous = TestEndpointUtils.createUnAuthenticatedAPIClient(testPort);
        Rpc rpc = new Rpc(bundleRpc(), storage.fixtureId);
        SimulationDataV2Facade facade = new SimulationDataV2Facade(rpc, SimulationDataClient.over(timeout -> anonymous, true), () -> true);
        VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, OTHER_OWNER), 0);
        assertThrows(org.vcell.util.ObjectNotFoundException.class, () -> facade.getFenicsBundleFile(id, ".zattrs"));
        assertThrows(org.vcell.util.ObjectNotFoundException.class, () -> facade.getFenicsBundleFile(id, "no/such/0.0"));
        assertThrows(DataAccessException.class, () -> facade.getFenicsBundleFiles(id, new String[]{".zattrs"}));
        assertEquals(List.of(), rpc.calls);
    }

    /** A dataset without a bundle, signed out on public results: RPC's null file, and every file of a batch null. */
    @Test
    public void bundleReadsOfResultsWithoutABundleAreRpcsNulls() throws Exception {
        use(install(ViewerDataResourceTest.MOVING_BOUNDARY, false));
        DataServerImpl rpc = storage.rpc();
        try {
            Wired w = wire(false, true, rpc);
            assertNull(rpc.getFenicsBundleFile(FIXTURE_OWNER, storage.fixtureId, ".zattrs"));
            assertNull(w.facade().getFenicsBundleFile(w.id(), ".zattrs"));
            byte[][] rpcFiles = rpc.getFenicsBundleFiles(FIXTURE_OWNER, storage.fixtureId, new String[]{".zattrs", "a/0"});
            byte[][] files = w.facade().getFenicsBundleFiles(w.id(), new String[]{".zattrs", "a/0"});
            assertEquals(rpcFiles.length, files.length);
            assertNull(files[0]);
            assertNull(files[1]);
            assertThrows(DataAccessException.class, () -> w.facade().getFenicsBundleSamples(w.id(), new String[]{"a"}, new int[]{0},
                    new int[]{0}));
            assertEquals(List.of(), w.rpc().calls);
        } finally {
            storage.restoreRpcPrimary();
        }
    }
}
