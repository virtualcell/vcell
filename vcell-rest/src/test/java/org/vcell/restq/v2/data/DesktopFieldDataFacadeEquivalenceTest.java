package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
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
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetVariableMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.messaging.SimulationDataClient;
import org.vcell.api.messaging.SimulationDataV2Facade;
import org.vcell.restclient.ApiClient;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;

/**
 * The desktop's results facade ({@link SimulationDataV2Facade}, vcell-apiclient) reading <b>field data</b> from this
 * server under {@code /api/v2/data/field-data/{id}} (field values step 10, desktop part; FM §9 row 10, DM §5.1): every
 * answer the field data viewer and ROI painting get equals what {@link DataServerImpl} answers over RPC on the
 * {@code ExternalDataIdentifier}, on real field data ({@link FieldDataFixtures}: from an image, and copies of the
 * FV_3D_MEMBRANE and FV_2D_101 result fixtures):
 * <ul>
 *   <li>D1 and D3 ({@code info}, with and without the viewer's own output functions appended), D2, D14, D24;</li>
 *   <li>D5: the mesh rebuilt from {@code {fd}/meshes/0} and its element tables {@code describe}s and
 *       {@code compareEqual}s as RPC's, and a second read is one {@code 304};</li>
 *   <li>D15: every stored variable and every copied stored function at the first, a middle and the last time
 *       bit-identical (functions inside their domain, FM-5), over {@code GET {fd}/field-values}; a second read is one
 *       {@code 304};</li>
 *   <li>the viewer's output functions (not stored with the field data): over {@code POST {fd}/field-values/query}
 *       (3D viewer data design §4 E2, §10), equal to RPC's block at the first, a middle and the last time (type, name,
 *       time, and values inside the function's domain, FM-5, as for a job's #8; where RPC fails, so does the
 *       facade);</li>
 *   <li>D13: refused with exactly RPC's message, without the call (§10: no particles under {@code {fd}}).</li>
 * </ul>
 * Every v2 request and RPC call is recorded: nothing reaches RPC. Negative controls: some field
 * changes over time (a facade serving one time for every index fails), another variable's values differ, another
 * field data set's info is not this one's, and field data the caller does not own is a final {@code 404} with no RPC.
 *
 * <p>Caller: bob, linked to vcellNagios, who owns the field data.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class DesktopFieldDataFacadeEquivalenceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final String SITE = "TEST2";
    static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    SimulationDataStore store;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private Path root;
    private FieldDataFixtures fixtures;
    private DatasetStorage previousStorage;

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
        root = Files.createTempDirectory("desktop-field-data-facade-test");
        File primary = Files.createDirectories(root.resolve("primary")).toFile();
        fixtures = new FieldDataFixtures(agroalConnectionFactory, primary);
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        store.clearCachesForTesting();
        previousStorage = store.setStorageForTesting(
                new SimulationStorage(primary, null, new Cachetable(20 * Cachetable.minute, 10_000_000L)));
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.clearCachesForTesting();
        fixtures.deleteRows();
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    // ------------------------------------------------------------------ the facade, wired to this server and to RPC

    /** RPC as the facade calls it: the data service over the field data's files, as the owner, every call recorded. */
    static final class RecordingRpc implements SimulationDataV2Facade.Legacy {
        final DataServerImpl rpc;
        final List<String> calls = new CopyOnWriteArrayList<>();

        RecordingRpc(DataServerImpl rpc) {
            this.rpc = rpc;
        }

        @Override
        public DataIdentifier[] getDataIdentifiers(OutputContext oc, VCDataIdentifier id) throws DataAccessException {
            calls.add("getDataIdentifiers");
            return rpc.getDataIdentifiers(oc, NAGIOS, id);
        }

        @Override
        public double[] getDataSetTimes(VCDataIdentifier id) throws DataAccessException {
            calls.add("getDataSetTimes");
            return rpc.getDataSetTimes(NAGIOS, id);
        }

        @Override
        public AnnotatedFunction[] getFunctions(OutputContext oc, VCDataIdentifier id) throws DataAccessException {
            calls.add("getFunctions");
            return rpc.getFunctions(oc, NAGIOS, id);
        }

        @Override
        public boolean getParticleDataExists(VCDataIdentifier id) throws DataAccessException {
            calls.add("getParticleDataExists");
            return rpc.getParticleDataExists(NAGIOS, id);
        }

        @Override
        public double[] getVtuTimes(VCDataIdentifier id) throws DataAccessException {
            calls.add("getVtuTimes");
            return rpc.getVtuTimes(NAGIOS, id);
        }

        @Override
        public CartesianMesh getMesh(VCDataIdentifier id) throws DataAccessException {
            calls.add("getMesh");
            return rpc.getMesh(NAGIOS, id);
        }

        @Override
        public SimDataBlock getSimDataBlock(OutputContext oc, VCDataIdentifier id, String variable, double time)
                throws DataAccessException {
            calls.add("getSimDataBlock " + variable);
            return rpc.getSimDataBlock(oc, NAGIOS, id, variable, time);
        }

        @Override
        public ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) throws DataAccessException {
            calls.add("getParticleDataBlock");
            return rpc.getParticleDataBlock(NAGIOS, id, time);
        }
    }

    record Wired(SimulationDataV2Facade facade, RecordingRpc rpc, DesktopDataFacadeEquivalenceTest.Recording v2) {
    }

    private Wired wire() throws Exception {
        ApiClient bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(bob);
        RecordingRpc rpc = new RecordingRpc(fixtures.rpc());
        DesktopDataFacadeEquivalenceTest.Recording v2 =
                new DesktopDataFacadeEquivalenceTest.Recording(SimulationDataClient.over(timeout -> bob, true));
        return new Wired(new SimulationDataV2Facade(rpc, v2), rpc, v2);
    }

    static Stream<String> fixtures() {
        return Stream.of("IMAGE", "COPY_FV_3D_MEMBRANE", "COPY_FV_2D_101");
    }

    private ExternalDataIdentifier fixture(String name) throws Exception {
        return switch (name) {
            case "IMAGE" -> fixtures.image(NAGIOS);
            case "COPY_FV_3D_MEMBRANE" -> fixtures.copied(NAGIOS, MeshResourceTest.FV_3D_MEMBRANE);
            case "COPY_FV_2D_101" -> fixtures.copied(NAGIOS, MeshResourceTest.FV_2D_101);
            default -> throw new IllegalArgumentException(name);
        };
    }

    // ------------------------------------------------------------------ the equivalence

    @ParameterizedTest
    @MethodSource("fixtures")
    public void everyAnswerTheFieldDataViewerGetsIsWhatRpcAnswers(String name) throws Exception {
        assertTrue(ArrowStream.available(), "the test JVM has --add-opens for Arrow");
        ExternalDataIdentifier edi = fixture(name);
        Wired w = wire();
        SimulationDataV2Facade facade = w.facade();
        DataServerImpl rpc = fixtures.rpc();
        CartesianMesh rpcMesh = fixtures.rpcMesh(edi);

        // ---- D2, D24, D14
        double[] times = rpc.getDataSetTimes(NAGIOS, edi);
        assertArrayEquals(times, facade.getDataSetTimes(edi), name + ": D2");
        assertArrayEquals(rpc.getVtuTimes(NAGIOS, edi), facade.getVtuTimes(edi), name + ": D24");
        assertEquals(rpc.getParticleDataExists(NAGIOS, edi), facade.getParticleDataExists(edi), name + ": D14");
        assertEquals(List.of("fd-info 200"), w.v2().requests, name + ": one GET {fd}/info for the three");

        // ---- D1 and D3, without and with the viewer's own output functions appended
        DatasetInfo info = w.v2().http.getFieldDataInfo(edi.getKey().toString(), null).body();
        List<AnnotatedFunction> outputFunctions = FieldValuesQueryResourceTest.desktopFunctions(info, rpcMesh);
        assertFalse(outputFunctions.isEmpty(), name + ": some output functions");
        OutputContext context = new OutputContext(outputFunctions.toArray(new AnnotatedFunction[0]));
        for (OutputContext oc : new OutputContext[]{NONE, context}) {
            String what = name + (oc == NONE ? "" : " with the viewer's output functions");
            assertEquals(DesktopDataFacadeEquivalenceTest.describeIdentifiers(rpc.getDataIdentifiers(oc, NAGIOS, edi)),
                    DesktopDataFacadeEquivalenceTest.describeIdentifiers(facade.getDataIdentifiers(oc, edi)), what + ": D1");
            assertEquals(DesktopDataFacadeEquivalenceTest.describeFunctions(rpc.getFunctions(oc, NAGIOS, edi)),
                    DesktopDataFacadeEquivalenceTest.describeFunctions(facade.getFunctions(oc, edi)), what + ": D3 (as a set)");
        }
        long stored = info.variables().stream().filter(DatasetVariable::function).count();
        assertEquals(name.startsWith("COPY"), stored > 0, name + ": a copy lists its copied functions, an image none");

        // ---- D5
        CartesianMesh mesh = facade.getMesh(edi);
        assertEquals(CartesianMeshFactory.describe(rpcMesh), CartesianMeshFactory.describe(mesh), name + ": D5");
        assertTrue(rpcMesh.compareEqual(mesh), name + ": D5 compareEqual");
        if (name.equals("COPY_FV_3D_MEMBRANE")) {
            assertTrue(mesh.getNumMembraneElements() > 0, "not vacuous: the copy has membrane elements");
        }
        w.v2().requests.clear();
        assertSame(mesh, facade.getMesh(edi));
        assertEquals(List.of("fd-mesh 304"), w.v2().requests, name + ": the mesh is revalidated, not read again");

        // ---- D15: every stored variable and stored function at the first, a middle and the last time
        int last = times.length - 1;
        Set<Integer> indexes = new LinkedHashSet<>(List.of(0, last / 2, last));
        int compared = 0;
        int functionsCompared = 0;
        boolean someFieldChanges = false;
        double[] firstOfFirst = null;
        boolean anotherVariableDiffers = false;
        for (DatasetVariable v : info.variables()) {
            if (!FieldValuesMapper.FIELD_KINDS.contains(v.kind()) || v.functionOrigin() == FunctionOrigin.POST_PROCESSING) {
                continue;
            }
            double[] first = null;
            for (int ti : indexes) {
                String what = name + " " + v.name() + " at " + ti;
                SimDataBlock expected;
                try {
                    expected = rpc.getSimDataBlock(NONE, NAGIOS, edi, v.name(), times[ti]);
                } catch (DataAccessException e) {
                    assertTrue(v.function(), what + ": RPC fails on a stored variable: " + e.getMessage());
                    assertThrows(DataAccessException.class, () -> facade.getSimDataBlock(NONE, edi, v.name(), times[ti]),
                            what + ": RPC fails (" + e.getMessage() + ")");
                    continue;
                }
                SimDataBlock block = facade.getSimDataBlock(NONE, edi, v.name(), times[ti]);
                assertEquals(expected.getVariableType(), block.getVariableType(), what + ": variable type");
                assertEquals(expected.getPDEDataInfo().getVarName(), block.getPDEDataInfo().getVarName(), what + ": name");
                assertEquals(expected.getPDEDataInfo().getSimTime(), block.getPDEDataInfo().getSimTime(), what + ": time");
                assertEquals(expected.getPDEDataInfo().getSimID(), block.getPDEDataInfo().getSimID(), what + ": id");
                BitSet outside = v.function() ? FieldValuesMapper.outsideDomain(rpcMesh, v.kind(), v.domain()) : new BitSet();
                double[] got = block.getData();
                assertEquals(null, FieldValuesResourceTest.difference(expected.getData(), got, outside), what);
                if (first == null) {
                    first = got;
                } else if (FieldValuesResourceTest.difference(first, got, new BitSet()) != null) {
                    someFieldChanges = true;
                }
                if (ti == 0 && !v.function()) {
                    if (firstOfFirst == null) {
                        firstOfFirst = got;
                    } else if (FieldValuesResourceTest.difference(firstOfFirst, got, new BitSet()) != null) {
                        anotherVariableDiffers = true;
                    }
                }
                compared++;
                if (v.function()) {
                    functionsCompared++;
                }
            }
        }
        assertTrue(compared > 0, name + ": compared some fields");
        assertEquals(name.startsWith("COPY"), functionsCompared > 0, name + ": copied functions compared: " + functionsCompared);
        assertTrue(someFieldChanges, name + ": some field changes over time (negative control: one time for every index fails)");
        assertTrue(anotherVariableDiffers, name + ": another variable's values differ (negative control: one variable for all fails)");
        assertTrue(w.v2().requests.stream().allMatch(r -> r.startsWith("fd-")), name + ": only {fd} requests " + w.v2().requests);

        // the duplicate read of a viewer opening a dataset: one 304, the values unchanged
        DatasetVariable firstStored = info.variables().stream().filter(v -> !v.function()
                && FieldValuesMapper.FIELD_KINDS.contains(v.kind())).findFirst().orElseThrow();
        facade.getSimDataBlock(NONE, edi, firstStored.name(), times[0]);
        w.v2().requests.clear();
        SimDataBlock again = facade.getSimDataBlock(NONE, edi, firstStored.name(), times[0]);
        assertEquals(List.of("fd-field-values " + firstStored.name() + "@0 304"), w.v2().requests, name + ": the field cache revalidates");
        assertEquals(null, FieldValuesResourceTest.difference(rpc.getSimDataBlock(NONE, NAGIOS, edi, firstStored.name(),
                times[0]).getData(), again.getData(), new BitSet()));

        // ---- the viewer's output functions: POST {fd}/field-values/query (E2), equal to RPC's answer, no RPC call
        w.rpc().calls.clear();
        w.v2().requests.clear();
        int outputCompared = 0;
        for (AnnotatedFunction f : outputFunctions) {
            for (int ti : indexes) {
                String what = name + " " + f.getName() + " = " + f.getExpression().infix() + " at " + ti;
                SimDataBlock expected;
                try {
                    expected = rpc.getSimDataBlock(context, NAGIOS, edi, f.getName(), times[ti]);
                } catch (DataAccessException e) {
                    assertThrows(DataAccessException.class, () -> facade.getSimDataBlock(context, edi, f.getName(), times[ti]), what);
                    continue;
                }
                VariableKind kind = DatasetVariableMapper.kindOf(f.getFunctionType());
                if (FieldReader.expectedValues(rpcMesh, kind) == 0) {
                    // a kind without elements on this mesh: v2 refuses it (as for a job's #8), the facade reports it
                    assertThrows(DataAccessException.class, () -> facade.getSimDataBlock(context, edi, f.getName(), times[ti]), what);
                    continue;
                }
                SimDataBlock block = facade.getSimDataBlock(context, edi, f.getName(), times[ti]);
                assertEquals(expected.getVariableType(), block.getVariableType(), what);
                assertEquals(f.getName(), block.getPDEDataInfo().getVarName(), what + ": name");
                assertEquals(expected.getPDEDataInfo().getSimTime(), block.getPDEDataInfo().getSimTime(), what + ": time");
                // functions inside their domain (FM-5: v2 leaves them missing outside it, RPC evaluates everywhere), as
                // DesktopDataFacadeEquivalenceTest compares a job's #8
                String domain = f.getDomain() == null ? null : f.getDomain().getName();
                BitSet outside = FieldValuesMapper.outsideDomain(rpcMesh, kind, domain);
                assertEquals(null, FieldValuesResourceTest.difference(expected.getData(), block.getData(), outside), what);
                outputCompared++;
            }
        }
        assertTrue(outputCompared > 0, name + ": compared some output functions");
        assertEquals(List.of(), w.rpc().calls, name + ": no output function reached RPC");
        assertTrue(w.v2().requests.stream().anyMatch(r -> r.startsWith("fd-query ")), name + ": the query under {fd} " + w.v2().requests);
        assertTrue(w.v2().requests.stream().allMatch(r -> r.startsWith("fd-query ") || r.startsWith("fd-info")),
                name + ": only {fd} queries (and the description) for the output functions " + w.v2().requests);

        // ---- D13: no particles under {fd}: RPC's own message, without the call
        w.rpc().calls.clear();
        for (double t : new double[]{times[0], times[last], 0.123456}) {
            DataAccessException expected = assertThrows(DataAccessException.class, () -> rpc.getParticleDataBlock(NAGIOS, edi, t),
                    name + ": RPC has no particles of field data at " + t);
            DataAccessException got = assertThrows(DataAccessException.class, () -> facade.getParticleDataBlock(edi, t),
                    name + ": no particles at " + t);
            assertEquals(expected.getMessage(), got.getMessage(), name + ": RPC's message at " + t);
        }
        assertEquals(List.of(), w.rpc().calls, name + ": D13 made no RPC call");
    }

    /**
     * ROI painting from field data ({@code ROIMultiPaintManager}: variable 0 at time 0 with a {@code null}
     * {@code OutputContext}, straight on the connection's {@code DataSetController}, which delegates to this facade):
     * RPC's block, over {@code GET {fd}/field-values}, with no RPC call.
     */
    @Test
    public void roiPaintingsReadIsRpcsBlockOverV2() throws Exception {
        ExternalDataIdentifier edi = fixtures.image(NAGIOS);
        Wired w = wire();
        // the variable as ROIMultiPaintManager takes it: getFieldDataShape(key).variableInformation[0], which the v1
        // endpoint (getShapeFromID, FieldDataService) answers from DataSetControllerImpl.fieldDataInfo
        String variable = new cbit.vcell.simdata.DataSetControllerImpl(null, fixtures.primary, fixtures.primary)
                .fieldDataInfo(edi.getKey(), NAGIOS, 0).variableInformation[0].getName();
        assertEquals(FieldDataFixtures.CHANNELS.get(0), variable, "not vacuous: the image's first channel");
        SimDataBlock expected = fixtures.rpc().getSimDataBlock(null, NAGIOS, edi, variable, 0.0);
        SimDataBlock block = w.facade().getSimDataBlock(null, edi, variable, 0.0);
        assertEquals(null, FieldValuesResourceTest.difference(expected.getData(), block.getData(), new BitSet()));
        // the cast ROIMultiPaintManager applies to each value
        for (int i = 0; i < expected.getData().length; i++) {
            assertEquals((short) expected.getData()[i], (short) block.getData()[i], "element " + i);
        }
        assertEquals(List.of("fd-info 200", "fd-field-values " + variable + "@0 200"), w.v2().requests);
        assertEquals(List.of(), w.rpc().calls);
    }

    /**
     * Negative controls: field data the caller does not own (DM-17) and field data that does not exist are a final
     * {@code 404} ({@link ObjectNotFoundException}), never repeated over RPC; and two field data sets are not each
     * other's ({@code info} of one is not the other's).
     */
    @Test
    public void fieldDataTheCallerCannotReadIsAFinalNotFoundWithoutRpc() throws Exception {
        ExternalDataIdentifier others = fixtures.image(TestEndpointUtils.randomUser);
        ExternalDataIdentifier missing = new ExternalDataIdentifier(new KeyValue("999999999"), NAGIOS, "missing");
        Wired w = wire();
        for (ExternalDataIdentifier edi : List.of(others, missing)) {
            assertInstanceOf(ObjectNotFoundException.class,
                    assertThrows(DataAccessException.class, () -> w.facade().getDataSetTimes(edi)), edi.getName());
            assertInstanceOf(ObjectNotFoundException.class,
                    assertThrows(DataAccessException.class, () -> w.facade().getSimDataBlock(null, edi, "chan0", 0.0)), edi.getName());
        }
        assertEquals(List.of(), w.rpc().calls, "a 404 is final (D-25)");
        ExternalDataIdentifier image = fixtures.image(NAGIOS);
        ExternalDataIdentifier copy = fixtures.copied(NAGIOS, MeshResourceTest.FV_2D_101);
        assertNotEquals(DesktopDataFacadeEquivalenceTest.describeIdentifiers(w.facade().getDataIdentifiers(NONE, image)),
                DesktopDataFacadeEquivalenceTest.describeIdentifiers(w.facade().getDataIdentifiers(NONE, copy)));
    }
}
