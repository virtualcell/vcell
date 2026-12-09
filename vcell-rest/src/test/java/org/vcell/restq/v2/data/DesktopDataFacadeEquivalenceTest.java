package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mongodb.VCMongoMessage;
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
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetVariableMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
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
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;

/**
 * The desktop's results facade ({@link SimulationDataV2Facade}, vcell-apiclient; field values step 9, dataset metadata
 * step 7) against this server, on the repository's six result fixtures (finite volume 2D and 3D, with membranes, with
 * particles, Chombo, moving boundary): every answer the viewers get equals what {@link DataServerImpl} answers for the
 * same files, as the data service would over RPC (FM §7.3, DM §6.2):
 * <ul>
 *   <li>D1 and D3 with the desktop's own functions ({@code FieldValuesQueryResourceTest.desktopFunctions}) appended,
 *       D2, D14, D24;</li>
 *   <li>D5: the rebuilt mesh {@code describe}s as RPC's (moving boundary: its grid); Chombo's is M1 (with the 3D viewer
 *       data switch off, as here: lead architect, 2026-12-09), the same mesh as RPC's;</li>
 *   <li>D15: every stored field variable and function at the first, a middle and the last time bit-identical (functions
 *       inside their domain, FM-5), every desktop function through #8 likewise, and a failure where RPC fails;</li>
 *   <li>D13: every saved time of the particle fixture.</li>
 * </ul>
 * Every v2 request is recorded: a second read of a field is a {@code 304} (the field cache's revalidation against the
 * real {@code ETag}), and the only RPC calls are those of what has no v2 endpoint. Negative control: some field differs
 * between its first and last time, so a facade serving one time for every index would fail.
 *
 * <p>Caller: bob, linked to vcellNagios; the simulation is vcellNagios's, the files the fixture's.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class DesktopDataFacadeEquivalenceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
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
    private boolean replacedStorage;
    private MeshResourceTest.FixtureStorage storage;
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
        root = Files.createTempDirectory("desktop-data-facade-test");
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        replacedStorage = false;
    }

    @AfterEach
    public void cleanup() throws Exception {
        if (replacedStorage) {
            store.setStorageForTesting(previousStorage);
        }
        store.clearCachesForTesting();
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    // ------------------------------------------------------------------ fixtures and the facade

    private void use(String[] fixture) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = Files.createDirectories(base.resolve("primary"));
        Path userDir = Files.createDirectories(primary.resolve(MeshResourceTest.FIXTURE_OWNER.getName()));
        try (Stream<Path> files = Files.list(Path.of(fixture[0]))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + fixture[1] + "_")) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
        storage = new MeshResourceTest.FixtureStorage(primary.toFile(), fixture[1]);
        DatasetStorage replaced = store.setStorageForTesting(storage);
        if (!replacedStorage) {
            previousStorage = replaced;
            replacedStorage = true;
        }
        store.clearCachesForTesting();
    }

    /** vcellNagios's simulation in a private BioModel, with a completed job 0 that has data. */
    private KeyValue nagiosSimulation() throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DesktopFacade" + (++documents));
        BioModel saved = bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(model), null, null);
        KeyValue sim = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), NAGIOS).getSimKeyList()[0];
        rows.insert(NAGIOS, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return sim;
    }

    /** The data service's answers over the fixture's files: its own controller and cache, as a separate pod. */
    private DataServerImpl rpc() throws Exception {
        File primary = storage.primary;
        return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                primary, primary), null);
    }

    /** RPC as the facade calls it: the data service over the fixture, every call recorded. */
    static final class RecordingRpc implements SimulationDataV2Facade.Legacy {
        final DataServerImpl rpc;
        final VCSimulationDataIdentifier fixtureId;
        final List<String> calls = new CopyOnWriteArrayList<>();

        RecordingRpc(DataServerImpl rpc, VCSimulationDataIdentifier fixtureId) {
            this.rpc = rpc;
            this.fixtureId = fixtureId;
        }

        private User owner() {
            return MeshResourceTest.FIXTURE_OWNER;
        }

        @Override
        public DataIdentifier[] getDataIdentifiers(OutputContext oc, VCDataIdentifier id) throws DataAccessException {
            calls.add("getDataIdentifiers");
            return rpc.getDataIdentifiers(oc, owner(), fixtureId);
        }

        @Override
        public double[] getDataSetTimes(VCDataIdentifier id) throws DataAccessException {
            calls.add("getDataSetTimes");
            return rpc.getDataSetTimes(owner(), fixtureId);
        }

        @Override
        public AnnotatedFunction[] getFunctions(OutputContext oc, VCDataIdentifier id) throws DataAccessException {
            calls.add("getFunctions");
            return rpc.getFunctions(oc, owner(), fixtureId);
        }

        @Override
        public boolean getParticleDataExists(VCDataIdentifier id) throws DataAccessException {
            calls.add("getParticleDataExists");
            return rpc.getParticleDataExists(owner(), fixtureId);
        }

        @Override
        public double[] getVtuTimes(VCDataIdentifier id) throws DataAccessException {
            calls.add("getVtuTimes");
            return rpc.getVtuTimes(owner(), fixtureId);
        }

        @Override
        public CartesianMesh getMesh(VCDataIdentifier id) throws DataAccessException {
            calls.add("getMesh");
            return rpc.getMesh(owner(), fixtureId);
        }

        @Override
        public SimDataBlock getSimDataBlock(OutputContext oc, VCDataIdentifier id, String variable, double time)
                throws DataAccessException {
            calls.add("getSimDataBlock " + variable);
            return rpc.getSimDataBlock(oc, owner(), fixtureId, variable, time);
        }

        @Override
        public ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) throws DataAccessException {
            calls.add("getParticleDataBlock");
            return rpc.getParticleDataBlock(owner(), fixtureId, time);
        }
    }

    /** The v2 client, recording each request and whether it was answered 304. */
    static class Recording implements SimulationDataClient {
        final SimulationDataClient http;
        final List<String> requests = new CopyOnWriteArrayList<>();

        Recording(SimulationDataClient http) {
            this.http = http;
        }

        private <T> Answer<T> note(String what, Answer<T> a) {
            requests.add(what + (a.notModified() ? " 304" : " 200"));
            return a;
        }

        @Override
        public Answer<DatasetInfo> getDatasetInfo(String s, int j, String inm) throws ApiException {
            return note("info", http.getDatasetInfo(s, j, inm));
        }

        @Override
        public Answer<Mesh> getMesh(String s, int j, String m, String inm) throws ApiException {
            return note("mesh", http.getMesh(s, j, m, inm));
        }

        @Override
        public <T> Answer<T> getChomboMeshFile(String s, int j, String m, String inm, Decoder<T> d) throws ApiException {
            return note("chombo-file", http.getChomboMeshFile(s, j, m, inm, d));
        }

        @Override
        public <T> Answer<T> getMeshVolumeElements(String s, int j, String m, Decoder<T> d) throws ApiException {
            return note("volume-elements", http.getMeshVolumeElements(s, j, m, d));
        }

        @Override
        public <T> Answer<T> getMeshMembraneElements(String s, int j, String m, List<String> c, Decoder<T> d) throws ApiException {
            return note("membrane-elements", http.getMeshMembraneElements(s, j, m, c, d));
        }

        @Override
        public <T> Answer<T> getFieldValues(String s, int j, String v, int t, String inm, Decoder<T> d) throws ApiException {
            return note("field-values " + v + "@" + t, http.getFieldValues(s, j, v, t, inm, d));
        }

        @Override
        public <T> Answer<T> queryFieldValues(String s, int j, FieldValuesQuery q, Decoder<T> d) throws ApiException {
            return note("query " + q.variable() + "@" + q.timeIndex() + " " + q.functions().size() + " functions",
                    http.queryFieldValues(s, j, q, d));
        }

        @Override
        public <T> Answer<T> getParticles(String s, int j, int t, Decoder<T> d) throws ApiException {
            return note("particles@" + t, http.getParticles(s, j, t, d));
        }

        @Override
        public Answer<DatasetInfo> getFieldDataInfo(String fd, String inm) throws ApiException {
            return note("fd-info", http.getFieldDataInfo(fd, inm));
        }

        @Override
        public Answer<Mesh> getFieldDataMesh(String fd, String m, String inm) throws ApiException {
            return note("fd-mesh", http.getFieldDataMesh(fd, m, inm));
        }

        @Override
        public <T> Answer<T> getFieldDataMeshVolumeElements(String fd, String m, Decoder<T> d) throws ApiException {
            return note("fd-volume-elements", http.getFieldDataMeshVolumeElements(fd, m, d));
        }

        @Override
        public <T> Answer<T> getFieldDataMeshMembraneElements(String fd, String m, List<String> c, Decoder<T> d)
                throws ApiException {
            return note("fd-membrane-elements", http.getFieldDataMeshMembraneElements(fd, m, c, d));
        }

        @Override
        public <T> Answer<T> getFieldDataFieldValues(String fd, String v, int t, String inm, Decoder<T> d) throws ApiException {
            return note("fd-field-values " + v + "@" + t, http.getFieldDataFieldValues(fd, v, t, inm, d));
        }
    }

    record Wired(SimulationDataV2Facade facade, RecordingRpc rpc, Recording v2, VCSimulationDataIdentifier id) {
    }

    private Wired wire(KeyValue sim) throws Exception {
        ApiClient bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(bob);
        RecordingRpc rpc = new RecordingRpc(rpc(), storage.fixtureId);
        Recording v2 = new Recording(SimulationDataClient.over(timeout -> bob, true));
        VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, NAGIOS), 0);
        return new Wired(new SimulationDataV2Facade(rpc, v2), rpc, v2, id);
    }

    static Stream<String> fixtures() {
        return FieldValuesResourceTest.fixtures();
    }

    // ------------------------------------------------------------------ the equivalence

    @ParameterizedTest
    @MethodSource("fixtures")
    public void everyAnswerTheViewersGetIsWhatRpcAnswers(String name) throws Exception {
        assertTrue(ArrowStream.available(), "the test JVM has --add-opens for Arrow");
        use(FieldValuesResourceTest.fixture(name));
        Wired w = wire(nagiosSimulation());
        SimulationDataV2Facade facade = w.facade();
        DataServerImpl rpc = rpc();
        User owner = MeshResourceTest.FIXTURE_OWNER;
        VCSimulationDataIdentifier fixtureId = storage.fixtureId;
        CartesianMesh storedMesh = storage.real.mesh(fixtureId);

        // ---- D2, D24, D14
        double[] times = rpc.getDataSetTimes(owner, fixtureId);
        assertArrayEquals(times, facade.getDataSetTimes(w.id()), name + ": D2");
        assertArrayEquals(rpc.getVtuTimes(owner, fixtureId), facade.getVtuTimes(w.id()), name + ": D24");
        assertEquals(rpc.getParticleDataExists(owner, fixtureId), facade.getParticleDataExists(w.id()), name + ": D14");

        // ---- D1 and D3, with the desktop's own functions appended
        DatasetInfo info = storageInfo(w);
        List<AnnotatedFunction> desktop = FieldValuesQueryResourceTest.desktopFunctions(info, storedMesh);
        OutputContext context = new OutputContext(desktop.toArray(new AnnotatedFunction[0]));
        for (OutputContext oc : new OutputContext[]{NONE, context}) {
            String what = name + (oc == NONE ? "" : " with the desktop's functions");
            assertEquals(describeIdentifiers(rpc.getDataIdentifiers(oc, owner, fixtureId)),
                    describeIdentifiers(facade.getDataIdentifiers(oc, w.id())), what + ": D1");
            assertEquals(describeFunctions(rpc.getFunctions(oc, owner, fixtureId)),
                    describeFunctions(facade.getFunctions(oc, w.id())), what + ": D3 (as a set)");
        }

        // ---- D5
        CartesianMesh facadeMesh = facade.getMesh(w.id());
        if (info.format() == ResultsFormat.CHOMBO) {
            // M1 whatever the 3D viewer data switch says (off here): the mesh RPC serves, Java-serialized byte for byte
            assertTrue(facadeMesh instanceof cbit.vcell.solvers.CartesianMeshChombo, name);
            assertArrayEquals(DesktopViewerDataFacadeEquivalenceTest.serialized(ViewerDataStorageTest.overRpc(rpc.getMesh(owner, fixtureId))),
                    DesktopViewerDataFacadeEquivalenceTest.serialized(facadeMesh), name + ": D5 Chombo, the same mesh");
            assertTrue(w.v2().requests.contains("chombo-file 200"), name + ": over M1");
        } else if (info.format() == ResultsFormat.MOVING_BOUNDARY) {
            CartesianMesh expected = storage.rpcMesh();
            assertEquals(expected.getGeometryDimension(), facadeMesh.getGeometryDimension());
            assertEquals(expected.getISize().toString(), facadeMesh.getISize().toString());
            assertEquals(expected.getOrigin().toString(), facadeMesh.getOrigin().toString());
            assertEquals(expected.getExtent().toString(), facadeMesh.getExtent().toString());
        } else {
            assertEquals(CartesianMeshFactory.describe(storage.rpcMesh()), CartesianMeshFactory.describe(facadeMesh), name + ": D5");
            w.v2().requests.clear();
            facade.getMesh(w.id());
            assertEquals(List.of("mesh 304"), w.v2().requests, name + ": the mesh is revalidated, not read again");
        }

        // ---- D15: stored variables and functions, then the desktop's functions
        int last = times.length - 1;
        Set<Integer> indexes = new LinkedHashSet<>(List.of(0, last / 2, last));
        double fill = FieldValuesMapper.fillFor(info.format());
        int compared = 0;
        boolean someFieldChanges = false;
        for (DatasetVariable v : info.variables()) {
            if (!FieldValuesMapper.FIELD_KINDS.contains(v.kind()) || v.functionOrigin() == FunctionOrigin.POST_PROCESSING) {
                continue;
            }
            double[] first = null;
            for (int ti : indexes) {
                String what = name + " " + v.name() + " at " + ti;
                SimDataBlock expected;
                try {
                    expected = rpc.getSimDataBlock(NONE, owner, fixtureId, v.name(), times[ti]);
                } catch (Exception e) {
                    assertThrows(DataAccessException.class, () -> facade.getSimDataBlock(NONE, w.id(), v.name(), times[ti]),
                            what + ": RPC fails (" + e.getMessage() + ")");
                    continue;
                }
                SimDataBlock block = facade.getSimDataBlock(NONE, w.id(), v.name(), times[ti]);
                assertEquals(expected.getVariableType(), block.getVariableType(), what + ": variable type");
                assertEquals(expected.getPDEDataInfo().getVarName(), block.getPDEDataInfo().getVarName(), what + ": name");
                assertEquals(expected.getPDEDataInfo().getSimTime(), block.getPDEDataInfo().getSimTime(), what + ": time");
                double[] got = block.getData();
                BitSet outside = v.function() ? FieldValuesMapper.outsideDomain(storedMesh, v.kind(), v.domain()) : new BitSet();
                assertEquals(null, FieldValuesResourceTest.difference(expected.getData(), got, outside), what);
                if (first == null) {
                    first = got;
                } else if (FieldValuesResourceTest.difference(first, got, new BitSet()) != null) {
                    someFieldChanges = true;
                }
                compared++;
            }
        }
        assertTrue(compared > 0, name + ": compared some fields");
        assertTrue(someFieldChanges, name + ": some field changes over time (negative control: one time for every index fails)");

        // the duplicate read of a viewer opening a dataset: one 304
        DatasetVariable firstStored = info.variables().stream().filter(v -> !v.function()
                && FieldValuesMapper.FIELD_KINDS.contains(v.kind())).findFirst().orElseThrow();
        facade.getSimDataBlock(NONE, w.id(), firstStored.name(), times[0]);
        w.v2().requests.clear();
        SimDataBlock again = facade.getSimDataBlock(NONE, w.id(), firstStored.name(), times[0]);
        assertEquals(List.of("field-values " + firstStored.name() + "@0 304"), w.v2().requests, name + ": the field cache revalidates");
        assertArrayEquals(rpc.getSimDataBlock(NONE, owner, fixtureId, firstStored.name(), times[0]).getData(), again.getData());

        // an OutputContext defining a stored variable's name: RPC logs the clash and reads the stored values (D15),
        // while D1 refuses it
        OutputContext clashing = new OutputContext(new AnnotatedFunction[]{desktop.get(0),
                FieldValuesQueryResourceTest.outputFunction(firstStored.name(), "2.0", firstStored.domain(), firstStored.kind())});
        SimDataBlock rpcClash = rpc.getSimDataBlock(clashing, owner, fixtureId, firstStored.name(), times[last]);
        SimDataBlock v2Clash = facade.getSimDataBlock(clashing, w.id(), firstStored.name(), times[last]);
        assertEquals(null, FieldValuesResourceTest.difference(rpcClash.getData(), v2Clash.getData(), new BitSet()),
                name + ": a clashing OutputContext reads the stored values");
        assertThrows(DataAccessException.class, () -> rpc.getDataIdentifiers(clashing, owner, fixtureId), name + ": RPC D1");
        assertThrows(DataAccessException.class, () -> facade.getDataIdentifiers(clashing, w.id()), name + ": facade D1");

        int functionsCompared = 0;
        for (AnnotatedFunction f : desktop) {
            for (int ti : indexes) {
                String what = name + " " + f.getName() + " = " + f.getExpression().infix() + " at " + ti;
                SimDataBlock expected;
                try {
                    expected = rpc.getSimDataBlock(context, owner, fixtureId, f.getName(), times[ti]);
                } catch (Exception e) {
                    assertThrows(DataAccessException.class, () -> facade.getSimDataBlock(context, w.id(), f.getName(), times[ti]),
                            what + ": RPC fails (" + e.getMessage() + ")");
                    continue;
                }
                VariableKind kind = DatasetVariableMapper.kindOf(f.getFunctionType());
                if (FieldReader.expectedValues(storedMesh, kind) == 0) {
                    // a kind without elements on this mesh: v2 refuses it (step 7's default), the facade reports it
                    assertThrows(DataAccessException.class, () -> facade.getSimDataBlock(context, w.id(), f.getName(), times[ti]), what);
                    continue;
                }
                w.v2().requests.clear();
                SimDataBlock block = facade.getSimDataBlock(context, w.id(), f.getName(), times[ti]);
                assertEquals(expected.getVariableType(), block.getVariableType(), what + ": variable type");
                assertEquals(expected.getPDEDataInfo().getVarName(), block.getPDEDataInfo().getVarName(), what + ": name");
                double[] got = block.getData();
                String domain = f.getDomain() == null ? null : f.getDomain().getName();
                BitSet outside = FieldValuesMapper.outsideDomain(storedMesh, kind, domain);
                assertEquals(null, FieldValuesResourceTest.difference(expected.getData(), got, outside), what);
                int sent = Integer.parseInt(w.v2().requests.get(0).replaceAll(".* (\\d+) functions.*", "$1"));
                assertTrue(sent <= desktop.size(), what);
                functionsCompared++;
            }
        }
        assertTrue(functionsCompared > 0, name + ": compared some of the desktop's functions");
        // q_<first variable> uses nothing else: its query carries one function, not the whole OutputContext
        AnnotatedFunction alone = desktop.get(0);
        assertTrue(alone.getName().startsWith("q_"), alone.getName());
        w.v2().requests.clear();
        facade.getSimDataBlock(context, w.id(), alone.getName(), times[0]);
        assertEquals(List.of("query " + alone.getName() + "@0 1 functions 200"), w.v2().requests,
                name + ": only the function itself, of " + desktop.size() + " in the OutputContext");

        // ---- D13
        if (info.outputs().particles()) {
            for (int ti = 0; ti < times.length; ti++) {
                ParticleDataBlock expected = rpc.getParticleDataBlock(owner, fixtureId, times[ti]);
                ParticleDataBlock got = facade.getParticleDataBlock(w.id(), times[ti]);
                assertEquals(new TreeMap<>(positions(expected)), new TreeMap<>(positions(got)), name + " particles at " + ti);
            }
        }

        // ---- what went to RPC: only what has no v2 endpoint
        assertEquals(List.of(), w.rpc().calls.stream().filter(c -> !c.startsWith("getSimDataBlock")).toList(), name);
        for (String call : w.rpc().calls) {
            if (call.startsWith("getSimDataBlock ")) {
                DatasetVariable v = FieldValuesMapper.variableOf(info, call.substring("getSimDataBlock ".length()));
                assertTrue(v != null && (!FieldValuesMapper.FIELD_KINDS.contains(v.kind())
                        || v.functionOrigin() == FunctionOrigin.POST_PROCESSING), name + ": " + call + " has a v2 endpoint");
            }
        }
    }

    /** The dataset's info as the facade read it (one more conditional read). */
    private DatasetInfo storageInfo(Wired w) throws Exception {
        return w.v2().http.getDatasetInfo(w.id().getSimulationKey().toString(), 0, null).body();
    }

    static List<String> describeIdentifiers(DataIdentifier[] ids) {
        List<String> list = new ArrayList<>();
        for (DataIdentifier d : ids) {
            list.add(d.getName() + " | " + d.getDisplayName() + " | " + d.getVariableType() + " | "
                    + (d.getDomain() == null ? null : d.getDomain().getName()) + " | " + d.isFunction());
        }
        return list;
    }

    static Set<String> describeFunctions(AnnotatedFunction[] functions) {
        Set<String> set = new java.util.TreeSet<>();
        for (AnnotatedFunction f : functions) {
            set.add(f.getName() + " | " + (f.getExpression() == null ? null : f.getExpression().infix()) + " | "
                    + (f.getDomain() == null ? null : f.getDomain().getName()) + " | " + f.getFunctionType() + " | "
                    + f.getFunctionCatogery() + " | " + (f.getErrorString() == null || f.getErrorString().isEmpty() ? "" : f.getErrorString()));
        }
        return set;
    }

    static Map<String, String> positions(ParticleDataBlock block) {
        Map<String, String> map = new TreeMap<>();
        for (String s : block.getSpecies()) {
            map.put(s, block.getCoordinates(s).toString());
        }
        return map;
    }
}
