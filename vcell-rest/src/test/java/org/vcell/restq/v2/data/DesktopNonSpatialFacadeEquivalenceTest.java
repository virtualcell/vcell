package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.math.VariableType;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.parser.Expression;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.DataSetController;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.simdata.LangevinSolverResultSet;
import cbit.vcell.simdata.ODEDataManager;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.simdata.SpringSaladTrajectory;
import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solvers.CartesianMesh;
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
import org.vcell.api.dto.data.NfsimSpecies;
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
import org.vcell.restq.v2.data.NonSpatialResourceTest.Fixture;
import org.vcell.restq.v2.data.NonSpatialResourceTest.FixtureStorage;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.util.document.VersionableType;

/**
 * The desktop's results facade with the non-spatial group switched on ({@link SimulationDataV2Facade},
 * docs/api-v2-nonspatial-results-design.md §6 and §7.2, build step 6) against this server, on the repository's
 * non-spatial fixtures (ODE {@code .ode}, IDA scan jobs 0 and 2, NFSim {@code .gdat} + {@code .species}, a Langevin
 * batch with stored functions, a trajectory and its site names): every answer equals what {@link DataServerImpl}
 * answers for the same files over RPC (serialized and read back, as the desktop holds it), signed in and signed out:
 * <ul>
 *   <li>D6 and each of D7's tables: columns, kinds, display and parameter names, every function's infix, and every
 *       column's values bit for bit ({@link NonSpatialResourceTest#difference}); D7 {@code null} where RPC's set is
 *       empty or {@code null};</li>
 *   <li>D25: the same map, in order; D8: the same trajectory, site names included;</li>
 *   <li>{@code ODEDataManager}, the desktop's one entry point, built over the facade and over RPC with the same
 *       {@code OutputContext} function: equal result sets, batch (after {@code postProcess}), trajectory and species;</li>
 *   <li>an ODE open is {@code info} and one table; a private dataset signed out is a failure, not RPC's answer; with the
 *       group switch off (negative control) nothing reaches the non-spatial endpoints and every call is RPC's.</li>
 * </ul>
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class DesktopNonSpatialFacadeEquivalenceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final User FIXTURE_OWNER = NonSpatialResourceTest.FIXTURE_OWNER;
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

    private Path root;
    private static String previousServerID;
    private static boolean previousMongoEnabled;
    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private FixtureStorage storage;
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
        root = Files.createTempDirectory("desktop-nonspatial-test");
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        previousStorage = null;
    }

    @AfterEach
    public void cleanup() throws Exception {
        if (previousStorage != null) {
            store.setStorageForTesting(previousStorage);
        }
        store.clearCachesForTesting();
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    // ------------------------------------------------------------------ fixtures

    private void use(Fixture f) throws Exception {
        storage = NonSpatialResourceTest.install(Files.createDirectories(root.resolve("s" + (++documents))), f);
        DatasetStorage replaced = store.setStorageForTesting(storage);
        if (previousStorage == null) {
            previousStorage = replaced;
        }
        store.clearCachesForTesting();
    }

    /** A simulation of {@code owner} with a completed job 0 that has data; public if asked. */
    private KeyValue simulation(User owner, boolean isPublic) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DesktopNonSpatial" + (++documents));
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

        interface Answer<T> {
            T get() throws Exception;
        }

        private <T extends java.io.Serializable> T over(String call, Answer<T> a) throws DataAccessException {
            calls.add(call);
            try {
                T answer = a.get();
                return answer == null ? null : NonSpatialResourceTest.overRpc(answer);
            } catch (DataAccessException e) {
                throw e;
            } catch (Exception e) {
                throw new DataAccessException(e.getMessage(), e);
            }
        }

        @Override
        public ODESimData getODEData(VCDataIdentifier id) throws DataAccessException {
            return over("getODEData", () -> rpc.getODEData(FIXTURE_OWNER, fixtureId));
        }

        @Override
        public LangevinBatchResultSet getLangevinBatchResultSet(VCDataIdentifier id) throws DataAccessException {
            return over("getLangevinBatchResultSet", () -> rpc.getLangevinBatchResultSet(FIXTURE_OWNER, fixtureId));
        }

        @Override
        public SpringSaladTrajectory getLangevinTrajectory(VCDataIdentifier id) throws DataAccessException {
            return over("getLangevinTrajectory", () -> rpc.getLangevinTrajectory(FIXTURE_OWNER, fixtureId));
        }

        @Override
        public NFSimMolecularConfigurations getNFSimMolecularConfigurations(VCDataIdentifier id) throws DataAccessException {
            return over("getNFSimMolecularConfigurations", () -> rpc.getNFSimMolecularConfigurations(FIXTURE_OWNER, fixtureId));
        }

        // the other groups: not asked for here

        @Override
        public DataIdentifier[] getDataIdentifiers(OutputContext oc, VCDataIdentifier id) {
            throw new UnsupportedOperationException("getDataIdentifiers");
        }

        @Override
        public double[] getDataSetTimes(VCDataIdentifier id) {
            throw new UnsupportedOperationException("getDataSetTimes");
        }

        @Override
        public AnnotatedFunction[] getFunctions(OutputContext oc, VCDataIdentifier id) {
            throw new UnsupportedOperationException("getFunctions");
        }

        @Override
        public boolean getParticleDataExists(VCDataIdentifier id) {
            throw new UnsupportedOperationException("getParticleDataExists");
        }

        @Override
        public double[] getVtuTimes(VCDataIdentifier id) {
            throw new UnsupportedOperationException("getVtuTimes");
        }

        @Override
        public CartesianMesh getMesh(VCDataIdentifier id) {
            throw new UnsupportedOperationException("getMesh");
        }

        @Override
        public SimDataBlock getSimDataBlock(OutputContext oc, VCDataIdentifier id, String variable, double time) {
            throw new UnsupportedOperationException("getSimDataBlock");
        }

        @Override
        public ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) {
            throw new UnsupportedOperationException("getParticleDataBlock");
        }
    }

    /** The v2 client, recording the non-spatial requests too. */
    static final class Recording extends DesktopDataFacadeEquivalenceTest.Recording {
        final List<String> nonSpatial = new CopyOnWriteArrayList<>();

        Recording(SimulationDataClient http) {
            super(http);
        }

        private <T> Answer<T> note(String what, Answer<T> a) {
            nonSpatial.add(what);
            return a;
        }

        @Override
        public <T> Answer<T> getNonSpatialTable(String s, int j, String table, Decoder<T> d) throws ApiException {
            return note("tables/" + table, http.getNonSpatialTable(s, j, table, d));
        }

        @Override
        public <T> Answer<T> getLangevinTrajectory(String s, int j, Decoder<T> d) throws ApiException {
            return note("langevin-trajectory", http.getLangevinTrajectory(s, j, d));
        }

        @Override
        public <T> Answer<T> getLangevinSiteIds(String s, int j, Decoder<T> d) throws ApiException {
            return note("langevin-trajectory/site-ids", http.getLangevinSiteIds(s, j, d));
        }

        @Override
        public Answer<NfsimSpecies> getNfsimSpecies(String s, int j) throws ApiException {
            return note("nfsim-species", http.getNfsimSpecies(s, j));
        }
    }

    record Wired(SimulationDataV2Facade facade, Rpc rpc, Recording v2, VCSimulationDataIdentifier id) {
    }

    /**
     * The facade as bob (linked to vcellNagios) on a private simulation of vcellNagios, or signed out on a public one of
     * another user; {@code privateSignedOut}: signed out on a private one.
     */
    private Wired wire(boolean signedIn, boolean nonSpatial, boolean privateSignedOut) throws Exception {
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
            sim = simulation(OTHER_OWNER, !privateSignedOut);
        }
        Rpc r = new Rpc(storage.rpc(), storage.fixtureId);
        Recording v2 = new Recording(SimulationDataClient.over(timeout -> client, true));
        return new Wired(new SimulationDataV2Facade(r, v2, () -> false, () -> nonSpatial), r, v2,
                new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, owner), 0));
    }

    private Wired wire(boolean signedIn, boolean nonSpatial) throws Exception {
        return wire(signedIn, nonSpatial, false);
    }

    // ------------------------------------------------------------------ comparisons

    static void assertSameTable(ODESimData rpc, ODESimData v2, String what) throws Exception {
        assertNotNull(v2, what + ": v2 answered a table");
        assertNull(NonSpatialResourceTest.difference(rpc, v2, false), what);
    }

    /** RPC's batch: {@code null} when it has no table (RPC answers an all-empty set for IDA results without batch files). */
    static List<ODESimData> parts(LangevinBatchResultSet b) {
        List<ODESimData> parts = new ArrayList<>();
        if (b != null) {
            parts.add(b.getOdeSimDataAvg());
            parts.add(b.getOdeSimDataMin());
            parts.add(b.getOdeSimDataMax());
            parts.add(b.getOdeSimDataStd());
            parts.add(b.getOdeSimDataClusterCounts());
            parts.add(b.getOdeSimDataClusterMean());
            parts.add(b.getOdeSimDataClusterOverall());
        }
        return parts;
    }

    static boolean empty(LangevinBatchResultSet b) {
        return parts(b).stream().allMatch(p -> p == null);
    }

    static void assertSameBatch(LangevinBatchResultSet rpc, LangevinBatchResultSet v2, String what) throws Exception {
        if (empty(rpc)) {
            assertNull(v2, what + ": RPC's batch is empty or null, the facade's null (ODEDataManager takes both alike)");
            return;
        }
        assertNotNull(v2, what);
        List<ODESimData> e = parts(rpc), a = parts(v2);
        String[] names = {"avg", "min", "max", "std", "cluster counts", "cluster mean", "cluster overall"};
        for (int i = 0; i < e.size(); i++) {
            if (e.get(i) == null) {
                assertNull(a.get(i), what + " " + names[i]);
            } else {
                assertSameTable(e.get(i), a.get(i), what + " " + names[i]);
            }
        }
        assertEquals(rpc.getOdeDataInfo().getTimeStamp(), v2.getOdeDataInfo().getTimeStamp(), what + ": modified");
    }

    static void assertSameSpecies(NFSimMolecularConfigurations rpc, NFSimMolecularConfigurations v2, String what) {
        if (rpc == null) {
            assertNull(v2, what);
            return;
        }
        assertNotNull(v2, what);
        assertEquals(new ArrayList<>(rpc.getMolecularConfigurations().entrySet()),
                new ArrayList<>(v2.getMolecularConfigurations().entrySet()), what + ": the map, in order");
    }

    static void assertSameTrajectory(SpringSaladTrajectory rpc, SpringSaladTrajectory v2, String what) {
        if (rpc == null) {
            assertNull(v2, what);
            return;
        }
        assertNotNull(v2, what);
        assertEquals(NonSpatialResourceTest.describe(rpc), NonSpatialResourceTest.describe(v2), what);
    }

    // ------------------------------------------------------------------ every call over HTTP equals RPC's

    static Stream<String> cases() {
        List<String> cases = new ArrayList<>();
        for (String f : NonSpatialResourceTest.FIXTURES.keySet()) {
            cases.add(f);
            cases.add(f + " | signed out");
        }
        return cases.stream();
    }

    @ParameterizedTest
    @MethodSource("cases")
    public void everyNonSpatialCallIsWhatRpcAnswers(String name) throws Exception {
        assertTrue(ArrowStream.available(), "the test JVM has --add-opens for Arrow");
        boolean signedOut = name.endsWith(" | signed out");
        Fixture f = NonSpatialResourceTest.FIXTURES.get(signedOut ? name.substring(0, name.length() - 13) : name);
        use(f);
        Wired w = wire(!signedOut, true);
        SimulationDataV2Facade facade = w.facade();
        DataServerImpl rpc = storage.rpc();
        VCSimulationDataIdentifier fid = storage.fixtureId;

        // in ODEDataManager.connect's order: D7, then D6 and D25, then D8
        LangevinBatchResultSet rpcBatch = rpc.getLangevinBatchResultSet(FIXTURE_OWNER, fid);
        assertSameBatch(rpcBatch == null ? null : NonSpatialResourceTest.overRpc(rpcBatch),
                facade.getLangevinBatchResultSet(w.id()), name + ": D7");

        assertSameTable(NonSpatialResourceTest.overRpc(rpc.getODEData(FIXTURE_OWNER, fid)), facade.getODEData(w.id()),
                name + ": D6");
        assertEquals(w.id().getID(), facade.getODEData(w.id()).getMathName(), name + ": D6's mathName is its dataset's, as RPC's");

        NFSimMolecularConfigurations rpcSpecies = rpc.getNFSimMolecularConfigurations(FIXTURE_OWNER, fid);
        assertSameSpecies(rpcSpecies == null ? null : NonSpatialResourceTest.overRpc(rpcSpecies),
                facade.getNFSimMolecularConfigurations(w.id()), name + ": D25");

        SpringSaladTrajectory rpcTrajectory = rpc.getLangevinTrajectory(FIXTURE_OWNER, fid);
        assertSameTrajectory(rpcTrajectory == null ? null : NonSpatialResourceTest.overRpc(rpcTrajectory),
                facade.getLangevinTrajectory(w.id()), name + ": D8");

        assertEquals(List.of(), w.rpc().calls, name + ": nothing over RPC");
        assertTrue(w.v2().nonSpatial.contains("tables/values"), name + ": " + w.v2().nonSpatial);
        if (f == NonSpatialResourceTest.ODE || f == NonSpatialResourceTest.SCAN_0 || f == NonSpatialResourceTest.SCAN_2) {
            // the gain: an ODE open (D7, D6, D25, D8) is one info and one table (the second D6 above is the second table)
            assertEquals(List.of("tables/values", "tables/values"), w.v2().nonSpatial, name);
            assertEquals(1, w.v2().requests.stream().filter(r -> r.startsWith("info")).count(), name + ": " + w.v2().requests);
        }
        if (f == NonSpatialResourceTest.BATCH) {
            assertTrue(rpcTrajectory != null && !rpcTrajectory.getSiteIdentities().isEmpty(), "the batch fixture has a named trajectory");
            assertTrue(w.v2().nonSpatial.contains("langevin-trajectory/site-ids"), name);
        }
        if (f == NonSpatialResourceTest.NFSIM) {
            assertNotNull(rpcSpecies, "the NFSim fixture has species");
        }
    }

    // ------------------------------------------------------------------ ODEDataManager, the desktop's one entry point

    /** A {@code DataSetController} over the facade, as {@code LocalDataSetControllerMessaging} delegates to it. */
    static DataSetController controller(SimulationDataV2Facade facade) {
        return (DataSetController) java.lang.reflect.Proxy.newProxyInstance(DataSetController.class.getClassLoader(),
                new Class<?>[]{DataSetController.class}, (proxy, method, args) -> {
                    VCDataIdentifier id = (VCDataIdentifier) args[args.length - 1];
                    try {
                        return switch (method.getName()) {
                            case "getODEData" -> facade.getODEData(id);
                            case "getLangevinBatchResultSet" -> facade.getLangevinBatchResultSet(id);
                            case "getLangevinTrajectory" -> facade.getLangevinTrajectory(id);
                            case "getNFSimMolecularConfigurations" -> facade.getNFSimMolecularConfigurations(id);
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    } catch (DataAccessException e) {
                        throw e;
                    }
                });
    }

    static ODEDataManager manager(SimulationDataV2Facade facade, VCDataIdentifier id, OutputContext oc) throws Exception {
        DataSetController c = controller(facade);
        return new ODEDataManager(oc, new VCDataManager(() -> c), id);
    }

    @ParameterizedTest
    @MethodSource("cases")
    public void odeDataManagerOverTheFacadeIsAsOverRpc(String name) throws Exception {
        boolean signedOut = name.endsWith(" | signed out");
        Fixture f = NonSpatialResourceTest.FIXTURES.get(signedOut ? name.substring(0, name.length() - 13) : name);
        use(f);
        Wired w = wire(!signedOut, true);
        SimulationDataV2Facade overRpc = new SimulationDataV2Facade(w.rpc(), w.v2(), () -> false, () -> false);

        // the same user function on both: client-side on both (§4), added by ODEDataManager.setOutputContext
        ODESimData plain = NonSpatialResourceTest.overRpc(storage.rpc().getODEData(FIXTURE_OWNER, storage.fixtureId));
        String column = plain.getColumnDescriptions(plain.getDataColumnCount() - 1).getName();
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{new AnnotatedFunction("userTwice",
                new Expression("2.0 * " + column), null, "userTwice", null, VariableType.NONSPATIAL,
                AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});

        ODEDataManager expected = manager(overRpc, w.id(), oc);
        List<String> calls = List.copyOf(w.rpc().calls);
        assertTrue(calls.equals(List.of("getLangevinBatchResultSet", "getLangevinTrajectory"))
                || calls.equals(List.of("getLangevinBatchResultSet", "getODEData", "getNFSimMolecularConfigurations",
                "getLangevinTrajectory")), name + ": RPC's manager made its calls over RPC: " + calls);
        assertEquals(List.of(), w.v2().nonSpatial, name + ": and none over v2");
        w.rpc().calls.clear();
        ODEDataManager actual = manager(w.facade(), w.id(), oc);
        assertEquals(List.of(), w.rpc().calls, name + ": the facade's manager made none over RPC");

        assertNull(NonSpatialResourceTest.difference((ODESimData) expected.getODESolverResultSet(),
                (ODESimData) actual.getODESolverResultSet(), false), name + ": the result set, user function included"
                + " (a batch run's is its average table, whose mathName here is the fixture's on RPC's side)");
        ODESimData rs = (ODESimData) actual.getODESolverResultSet();
        assertTrue(rs.findColumn("userTwice") >= 0, name + ": the user function was added");
        assertSameSpecies(expected.getNFSimMolecularConfigurations(), actual.getNFSimMolecularConfigurations(), name + ": species");
        assertSameTrajectory(expected.getLangevinTrajectory(), actual.getLangevinTrajectory(), name + ": trajectory");

        LangevinSolverResultSet le = expected.getLangevinSolverResultSet(), la = actual.getLangevinSolverResultSet();
        assertEquals(le.isAverageDataAvailable(), la.isAverageDataAvailable(), name);
        assertEquals(le.isClusterDataAvailable(), la.isClusterDataAvailable(), name);
        if (le.isAverageDataAvailable() && le.isClusterDataAvailable()) {
            // a batch run: ODEDataManager post-processed both
            assertNull(NonSpatialResourceTest.difference(le.getClusterCounts(), la.getClusterCounts(), false), name);
            assertNull(NonSpatialResourceTest.difference(le.getClusterMean(), la.getClusterMean(), false), name);
            assertNull(NonSpatialResourceTest.difference(le.getClusterOverall(), la.getClusterOverall(), false), name);
            assertEquals(le.getMaxClusterCountOverall(), la.getMaxClusterCountOverall(), name);
            assertEquals(le.getMaxClusterMassOverall(), la.getMaxClusterMassOverall(), name);
            assertEquals(new ArrayList<>(le.metadataMap.keySet()), new ArrayList<>(la.metadataMap.keySet()), name);
        }
        if (f == NonSpatialResourceTest.BATCH) {
            assertTrue(la.isAverageDataAvailable() && la.isClusterDataAvailable(), "the batch fixture is a batch run");
        }
    }

    // ------------------------------------------------------------------ failures and the negative control

    @Test
    public void aPrivateDatasetSignedOutIsAFailureNotRpcsAnswer() throws Exception {
        use(NonSpatialResourceTest.ODE);
        Wired w = wire(false, true, true);
        assertThrows(ObjectNotFoundException.class, () -> w.facade().getODEData(w.id()));
        assertThrows(DataAccessException.class, () -> w.facade().getLangevinBatchResultSet(w.id()));
        assertThrows(DataAccessException.class, () -> w.facade().getNFSimMolecularConfigurations(w.id()));
        assertThrows(DataAccessException.class, () -> w.facade().getLangevinTrajectory(w.id()));
        assertEquals(List.of(), w.rpc().calls, "never RPC (D-25)");
    }

    @Test
    public void withTheGroupSwitchOffEveryCallIsRpcs() throws Exception {
        use(NonSpatialResourceTest.BATCH);
        Wired w = wire(true, false);
        SimulationDataV2Facade facade = w.facade();
        DataServerImpl rpc = storage.rpc();
        VCSimulationDataIdentifier fid = storage.fixtureId;
        assertSameBatch(NonSpatialResourceTest.overRpc(rpc.getLangevinBatchResultSet(FIXTURE_OWNER, fid)),
                facade.getLangevinBatchResultSet(w.id()), "D7");
        facade.getODEData(w.id());
        facade.getNFSimMolecularConfigurations(w.id());
        assertSameTrajectory(NonSpatialResourceTest.overRpc(rpc.getLangevinTrajectory(FIXTURE_OWNER, fid)),
                facade.getLangevinTrajectory(w.id()), "D8");
        assertEquals(List.of("getLangevinBatchResultSet", "getODEData", "getNFSimMolecularConfigurations",
                "getLangevinTrajectory"), w.rpc().calls);
        assertEquals(List.of(), w.v2().nonSpatial, "no non-spatial request");
        assertEquals(List.of(), w.v2().requests, "no info request either");
    }

    static Stream<String> fixtureNames() {
        return NonSpatialResourceTest.FIXTURES.keySet().stream();
    }

    /**
     * docs/api-v2-3d-viewer-data-design.md §10 on every non-spatial fixture: D5 is RPC's own answer, {@code null}; D15
     * and D13 are refused (RPC fails them too, with a NullPointerException's text; D13 uses RPC's wording for missing
     * particles instead); none of the three makes an RPC call (this
     * {@link Rpc} throws on all three, so a call would fail the test). Each of RPC's answers is checked on the same files.
     */
    @ParameterizedTest
    @MethodSource("fixtureNames")
    public void theMeshFieldsAndParticlesOfNonSpatialResultsAreAnsweredWithoutRpc(String name) throws Exception {
        use(NonSpatialResourceTest.FIXTURES.get(name));
        Wired w = wire(true, true);
        SimulationDataV2Facade facade = w.facade();
        DataServerImpl rpc = storage.rpc();
        VCSimulationDataIdentifier fid = storage.fixtureId;
        double t = facade.getDataSetTimes(w.id())[0];
        DataIdentifier[] identifiers = facade.getDataIdentifiers(null, w.id());
        String variable = identifiers.length > 0 ? identifiers[0].getName() : "t";

        assertEquals(null, rpc.getMesh(FIXTURE_OWNER, fid), name + ": RPC's D5 is null");
        assertEquals(null, facade.getMesh(w.id()), name + ": D5, RPC's null");

        assertThrows(DataAccessException.class, () -> rpc.getSimDataBlock(null, FIXTURE_OWNER, fid, variable, t),
                name + ": RPC fails D15 too");
        DataAccessException field = assertThrows(DataAccessException.class, () -> facade.getSimDataBlock(null, w.id(), variable, t));
        assertEquals("These results are not spatial: they have no field values.", field.getMessage(), name + ": D15");

        DataAccessException rpcParticles = assertThrows(DataAccessException.class,
                () -> rpc.getParticleDataBlock(FIXTURE_OWNER, fid, t), name + ": RPC fails D13 too");
        DataAccessException particles = assertThrows(DataAccessException.class, () -> facade.getParticleDataBlock(w.id(), t));
        assertEquals("particle data doesn't exist for time = " + t, particles.getMessage(), name + ": D13, RPC's wording");
        // RPC's own answer here is no message for a person: SimulationData never sets pdeDataMap for these results
        assertTrue(String.valueOf(rpcParticles.getMessage()).contains("pdeDataMap"),
                name + ": RPC's D13 is a NullPointerException's text: " + rpcParticles.getMessage());

        assertEquals(List.of(), w.rpc().calls, name + ": no RPC call");
    }
}
