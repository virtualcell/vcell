package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.math.VariableType;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.parser.Expression;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import cbit.vcell.simdata.DataOperationResults;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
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
import org.vcell.api.messaging.PostProcessingV2Facade;
import org.vcell.api.messaging.SimulationDataClient;
import org.vcell.restclient.ApiClient;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * The desktop's post-processing calls (RPC D18 {@code doDataOperation}) through {@link PostProcessingV2Facade} over
 * HTTP against this server, compared with what RPC ({@code DataServerImpl}, over a separate copy of the files) answers
 * for the same operation: the Java-serialized answers equal byte for byte, so every class, array, map and helper the
 * viewers read is the same (docs/api-v2-exports-postprocessing-design.md §6, §7.2). The operations the desktop makes
 * (DataProcessingResultsPanel, PDEDataViewerPostProcess, LoadFRAPData, SimulationData's fallback) on the fixtures with
 * post-processing results, signed in and signed out on public results; results without the file; the switch off. Each
 * comparison has a negative control.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class DesktopPostProcessingFacadeEquivalenceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final User FIXTURE_OWNER = MeshResourceTest.FIXTURE_OWNER;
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
        root = Files.createTempDirectory("desktop-post-processing-test");
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        previousStorage = null;
    }

    @AfterEach
    public void cleanup() throws Exception {
        if (storage != null) {
            storage.restoreRpcPrimary();
        }
        if (previousStorage != null) {
            store.setStorageForTesting(previousStorage);
        }
        store.clearCachesForTesting();
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        ViewerDataStorageTest.readOnly(root, false);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    // ------------------------------------------------------------------ fixtures

    private void use(PostProcessingResourceTest.Fixture f, boolean withoutPostProcessing) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = ViewerDataStorageTest.install(f.dir(), f.key(), base);
        storage = new ViewerDataResourceTest.ViewerStorage(primary.toFile(), f.key(), f.job());
        storage.rpcPrimary = ViewerDataStorageTest.install(f.dir(), f.key(), base.resolve("rpc")).toFile();
        if (withoutPostProcessing) {
            for (Path p : List.of(primary, storage.rpcPrimary.toPath())) {
                Files.deleteIfExists(p.resolve(ViewerDataStorageTest.OWNER.getName())
                        .resolve("SimID_" + f.key() + "_" + f.job() + "_.hdf5"));
            }
        }
        ViewerDataStorageTest.readOnly(primary, true);
        DatasetStorage replaced = store.setStorageForTesting(storage);
        if (previousStorage == null) {
            previousStorage = replaced;
        }
        store.clearCachesForTesting();
    }

    private KeyValue simulation(User owner, boolean isPublic) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DesktopPostProcessing" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue sim = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList()[0];
        if (isPublic) {
            new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory())
                    .groupSetPublic(owner, VersionableType.BioModelMetaData, saved.getVersion().getVersionKey());
        }
        rows.insert(owner, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return sim;
    }

    /**
     * RPC as the facade calls it: {@code DataServerImpl.doDataOperation} over the fixture's copy, its answer serialized
     * as the wire carries it, and labelled with the identifier asked about (the fixture has its own), so the two
     * answers can be compared byte for byte. Every call recorded.
     */
    static final class Rpc implements PostProcessingV2Facade.Legacy {
        final DataServerImpl rpc;
        final VCSimulationDataIdentifier fixtureId;
        final List<String> calls = new CopyOnWriteArrayList<>();

        Rpc(DataServerImpl rpc, VCSimulationDataIdentifier fixtureId) {
            this.rpc = rpc;
            this.fixtureId = fixtureId;
        }

        @Override
        public DataOperationResults doDataOperation(DataOperation operation) throws DataAccessException {
            calls.add(operation.getClass().getSimpleName());
            DataOperationResults answer = rpc.doDataOperation(FIXTURE_OWNER,
                    ViewerDataResourceTest.retarget(operation, fixtureId));
            if (answer == null) {
                return null;
            }
            try {
                DataOperationResults copy = ViewerDataStorageTest.overRpc(answer);
                relabel(copy, operation.getVCDataIdentifier());
                return copy;
            } catch (Exception e) {
                throw new DataAccessException(e.getMessage(), e);
            }
        }
    }

    static void relabel(DataOperationResults r, Object id) throws Exception {
        java.lang.reflect.Field f = DataOperationResults.class.getDeclaredField("vcDataIdentifier");
        f.setAccessible(true);
        f.set(r, id);
    }

    record Wired(PostProcessingV2Facade facade, Rpc rpc, VCSimulationDataIdentifier id, List<String> v2Calls) {
    }

    private Wired wire(boolean signedIn, boolean enabled) throws Exception {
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
        Rpc r = new Rpc(storage.rpc(), storage.fixtureId);
        List<String> v2Calls = new CopyOnWriteArrayList<>();
        SimulationDataClient http = SimulationDataClient.over(timeout -> client, true);
        SimulationDataClient recording = new SimulationDataClient() {
            @Override
            public Answer<org.vcell.api.dto.data.PostProcessingInfo> getPostProcessingInfo(String s, int j)
                    throws org.vcell.restclient.ApiException {
                v2Calls.add("P1");
                return http.getPostProcessingInfo(s, j);
            }

            @Override
            public Answer<org.vcell.api.dto.data.PostProcessingInfo> getPostProcessingInfo(String s, int j, Integer from)
                    throws org.vcell.restclient.ApiException {
                v2Calls.add("P1");
                return http.getPostProcessingInfo(s, j, from);
            }

            @Override
            public <T> Answer<T> getPostProcessingImage(String s, int j, String v, int t, Decoder<T> d)
                    throws org.vcell.restclient.ApiException {
                v2Calls.add("P2");
                return http.getPostProcessingImage(s, j, v, t, d);
            }

            @Override
            public <T> Answer<T> queryPostProcessingTimeSeries(String s, int j,
                                                               org.vcell.api.dto.data.PostProcessingTimeSeriesQuery q,
                                                               Decoder<T> d) throws org.vcell.restclient.ApiException {
                v2Calls.add("P3");
                return http.queryPostProcessingTimeSeries(s, j, q, d);
            }

            // the other groups: not asked for here
            @Override
            public Answer<org.vcell.api.dto.data.DatasetInfo> getDatasetInfo(String s, int j, String e) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Answer<org.vcell.api.dto.data.Mesh> getMesh(String s, int j, String m, String e) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> getMeshVolumeElements(String s, int j, String m, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> getMeshMembraneElements(String s, int j, String m, List<String> c, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> getFieldValues(String s, int j, String v, int t, String e, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> queryFieldValues(String s, int j, org.vcell.api.dto.data.FieldValuesQuery q, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> getParticles(String s, int j, int t, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Answer<org.vcell.api.dto.data.DatasetInfo> getFieldDataInfo(String f, String e) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Answer<org.vcell.api.dto.data.Mesh> getFieldDataMesh(String f, String m, String e) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> getFieldDataMeshVolumeElements(String f, String m, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> getFieldDataMeshMembraneElements(String f, String m, List<String> c, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> Answer<T> getFieldDataFieldValues(String f, String v, int t, String e, Decoder<T> d) {
                throw new UnsupportedOperationException();
            }
        };
        PostProcessingV2Facade facade = new PostProcessingV2Facade(r, recording, () -> true, () -> enabled);
        return new Wired(facade, r, new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, owner), 0), v2Calls);
    }

    static byte[] serialized(Object o) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(o);
        }
        return bos.toByteArray();
    }

    static OutputContext functions(String image) throws Exception {
        return new OutputContext(new AnnotatedFunction[] {
                new AnnotatedFunction(image + "_scaled", new Expression("2.0 * " + image + " + 1.0"), null, "scaled", null,
                        VariableType.POSTPROCESSING, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
    }

    /** The operations the desktop makes, for this dataset's catalogue (read over RPC). */
    static List<DataOperation> operations(VCSimulationDataIdentifier id, DataOperationResults.DataProcessingOutputInfo info)
            throws Exception {
        List<DataOperation> ops = new ArrayList<>();
        List<String> images = new ArrayList<>();
        for (String name : info.getVariableNames()) {
            if (info.getPostProcessDataType(name) == DataOperationResults.DataProcessingOutputInfo.PostProcessDataType.image) {
                images.add(name);
            }
        }
        OutputContext oc = images.isEmpty() ? null : functions(images.get(0));
        // DataProcessingResultsPanel (with statistics), PDEDataViewerPostProcess and LoadFRAPData (without), RasterExporter
        ops.add(new DataOperation.DataProcessingOutputInfoOP(id, true, oc));
        ops.add(new DataOperation.DataProcessingOutputInfoOP(id, false, oc));
        ops.add(new DataOperation.DataProcessingOutputInfoOP(id, false, null));
        double[] times = info.getVariableTimePoints();
        for (String image : images) {
            // PDEDataViewerPostProcess: one time, every pixel; LoadFRAPData: every time, a slice
            ops.add(new DataOperation.DataProcessingOutputDataValuesOP(id, image,
                    TimePointHelper.createSingleTimeTimePointHelper(times[times.length - 1]),
                    DataIndexHelper.createAllDataIndexesDataIndexHelper(), oc, null));
            ops.add(new DataOperation.DataProcessingOutputDataValuesOP(id, image,
                    TimePointHelper.createAllTimeTimePointHelper(), DataIndexHelper.createSliceDataIndexHelper(0), null, null));
        }
        if (!images.isEmpty()) {
            // PDEDataViewerPostProcess's time plots: the whole window, a shifted window with step 2, a step of 0, an empty one
            String[] vars = images.toArray(new String[0]);
            int[][] idx = new int[vars.length][];
            for (int v = 0; v < vars.length; v++) {
                org.vcell.util.ISize size = info.getVariableISize(vars[v]);
                int n = size.getXYZ();
                idx[v] = v % 2 == 0 ? new int[] {0, n / 2, n - 1} : new int[] {n - 1};
            }
            double last = times[times.length - 1];
            ops.add(new DataOperation.DataProcessingOutputTimeSeriesOP(id,
                    new TimeSeriesJobSpec(vars, idx, null, times[0], 1, last, null), oc, times));
            if (times.length >= 3) {
                ops.add(new DataOperation.DataProcessingOutputTimeSeriesOP(id,
                        new TimeSeriesJobSpec(vars, idx, null, times[1], 2, last, null), oc, times));
            }
            ops.add(new DataOperation.DataProcessingOutputTimeSeriesOP(id,
                    new TimeSeriesJobSpec(vars, idx, null, times[0], 0, last, null), oc, times));
            ops.add(new DataOperation.DataProcessingOutputTimeSeriesOP(id,
                    new TimeSeriesJobSpec(vars, idx, null, last + 1, 1, last + 2, null), oc, times));
        }
        return ops;
    }

    static Stream<String> fixtures() {
        return PostProcessingResourceTest.fixtures();
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    public void everyPostProcessingCallIsWhatRpcAnswers(String name) throws Exception {
        use(PostProcessingResourceTest.FIXTURES.get(name), false);
        for (boolean signedIn : List.of(true, false)) {
            Wired w = wire(signedIn, true);
            DataOperationResults.DataProcessingOutputInfo info = (DataOperationResults.DataProcessingOutputInfo)
                    w.rpc().doDataOperation(new DataOperation.DataProcessingOutputInfoOP(w.id(), true, null));
            w.rpc().calls.clear();
            for (DataOperation op : operations(w.id(), info)) {
                String what = name + (signedIn ? " signed in " : " signed out ") + describe(op);
                byte[] expected = serialized(w.rpc().doDataOperation(op));
                byte[] actual = serialized(w.facade().doDataOperation(op));
                assertArrayEquals(expected, actual, what);
            }
            assertFalse(w.v2Calls().isEmpty(), name + ": the facade read over v2");
            assertEquals(operations(w.id(), info).size(), w.rpc().calls.size(), name + ": only the comparison called RPC");
        }
    }

    /**
     * A time series over P3's caps on one call (more than 16 variables, 65,536 indices and a 64 KB body: the images
     * named again and again, one with 70,000 indices) and, with the server's work cap lowered to two images, over the
     * values one call may read: the facade's calls put back together equal RPC's answer byte for byte. The negative
     * control: without the split (the facade's caps lifted) the same request fails over v2.
     */
    @ParameterizedTest
    @MethodSource("imageFixtures")
    public void aTimeSeriesOverP3sCapsIsSplitAndPutBackAsRpcAnswersIt(String name) throws Exception {
        use(PostProcessingResourceTest.FIXTURES.get(name), false);
        Wired w = wire(true, true);
        DataOperationResults.DataProcessingOutputInfo info = (DataOperationResults.DataProcessingOutputInfo)
                w.rpc().doDataOperation(new DataOperation.DataProcessingOutputInfoOP(w.id(), false, null));
        List<String> images = new ArrayList<>();
        for (String v : info.getVariableNames()) {
            if (info.getPostProcessDataType(v) == DataOperationResults.DataProcessingOutputInfo.PostProcessDataType.image) {
                images.add(v);
            }
        }
        double[] times = info.getVariableTimePoints();
        int n = 20;
        String[] vars = new String[n];
        int[][] idx = new int[n][];
        long pixels = 0;
        for (int v = 0; v < n; v++) {
            vars[v] = images.get(v % images.size());
            int size = info.getVariableISize(vars[v]).getXYZ();
            pixels = Math.max(pixels, size);
            int count = v == 0 ? 70_000 : v == 1 ? 0 : 1 + v * 7;   // one over every index cap; one without indices
            idx[v] = new int[count];
            for (int i = 0; i < count; i++) {
                idx[v][i] = (int) ((i * 7919L + v) % size);
            }
        }
        // every time; and every other time, so that a window starting after the first is re-selected with step 2
        for (int step : new int[] {2, 1}) {
            aSplitSeries(name, w, vars, idx, times, pixels, step);
        }
        // only the comparison called RPC
        assertEquals(List.of("DataProcessingOutputInfoOP", "DataProcessingOutputTimeSeriesOP",
                "DataProcessingOutputTimeSeriesOP"), w.rpc().calls);
    }

    private void aSplitSeries(String name, Wired w, String[] vars, int[][] idx, double[] times, long pixels, int step)
            throws Exception {
        int n = vars.length;
        name = name + " step " + step;
        DataOperation op = new DataOperation.DataProcessingOutputTimeSeriesOP(w.id(),
                new TimeSeriesJobSpec(vars, idx, null, times[0], step, times[times.length - 1], null), null, times);
        byte[] expected = serialized(w.rpc().doDataOperation(op));
        int selectedTimes = (times.length + step - 1) / step;
        try {
            w.facade().setTimeSeriesLimitsForTesting(PostProcessingV2Facade.MAX_VARIABLES,
                    PostProcessingV2Facade.MAX_INDICES, PostProcessingV2Facade.MAX_BODY_BYTES, 1L << 25, 1L << 22);
            w.v2Calls().clear();
            assertArrayEquals(expected, serialized(w.facade().doDataOperation(op)), name + ": over the caps on one call");
            long p3 = w.v2Calls().stream().filter("P3"::equals).count();
            assertTrue(p3 >= 3, name + ": " + p3 + " P3 calls");

            // the server reads at most two images per call: the facade's windows of whole times within it
            store.setPostProcessingLimitsForTesting(1L << 24, 2 * pixels, 100_000L);
            w.facade().setTimeSeriesLimitsForTesting(2, PostProcessingV2Facade.MAX_INDICES,
                    PostProcessingV2Facade.MAX_BODY_BYTES, 2 * pixels, 1L << 22);
            w.v2Calls().clear();
            assertArrayEquals(expected, serialized(w.facade().doDataOperation(op)), name + ": over the work cap");
            assertTrue(w.v2Calls().stream().filter("P3"::equals).count() >= (long) (n / 2) * selectedTimes / 2,
                    name + ": windows of times " + w.v2Calls());

            // the negative controls: one call over the work cap, and one call over the query caps, are refused
            w.facade().setTimeSeriesLimitsForTesting(2, PostProcessingV2Facade.MAX_INDICES,
                    PostProcessingV2Facade.MAX_BODY_BYTES, Long.MAX_VALUE, Long.MAX_VALUE);
            assertThrows(DataAccessException.class, () -> w.facade().doDataOperation(op), name + ": work in one call");
            store.setPostProcessingLimitsForTesting(null, null, null);
            w.facade().setTimeSeriesLimitsForTesting(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE,
                    Long.MAX_VALUE, Long.MAX_VALUE);
            assertThrows(DataAccessException.class, () -> w.facade().doDataOperation(op), name + ": one query");
        } finally {
            store.setPostProcessingLimitsForTesting(null, null, null);
        }
    }

    /**
     * #2557: with the server's json-max-values below the statistics (two times a page), the facade's info pages through
     * them and its answer equals RPC's byte for byte, with and without functions; values and time series still read
     * P1 without them. The negative control: P1 without the parameter is refused at that limit.
     */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void statisticsOverOneResponseAreReadAPageAtATime(String name) throws Exception {
        use(PostProcessingResourceTest.FIXTURES.get(name), false);
        Wired w = wire(true, true);
        DataOperationResults.DataProcessingOutputInfo info = (DataOperationResults.DataProcessingOutputInfo)
                w.rpc().doDataOperation(new DataOperation.DataProcessingOutputInfoOP(w.id(), true, null));
        int times = info.getVariableTimePoints().length;
        int channels = 0;
        for (String v : info.getVariableNames()) {
            if (info.getPostProcessDataType(v) == DataOperationResults.DataProcessingOutputInfo.PostProcessDataType.statistic) {
                channels++;
            }
        }
        org.junit.jupiter.api.Assumptions.assumeTrue(channels > 0 && times > 2, name + ": statistics over several times");
        try {
            long limit = (long) times + 2L * channels + 1;
            long perPage = Math.max(1, (limit - times) / channels);   // the server's page: whole times within the limit
            org.junit.jupiter.api.Assumptions.assumeTrue((long) channels * times > limit, name + ": over one response");
            store.setPostProcessingLimitsForTesting(1L << 24, 1L << 27, limit);
            for (DataOperation op : operations(w.id(), info)) {
                assertArrayEquals(serialized(w.rpc().doDataOperation(op)), serialized(w.facade().doDataOperation(op)),
                        name + " " + describe(op));
            }
            w.v2Calls().clear();
            w.facade().doDataOperation(new DataOperation.DataProcessingOutputInfoOP(w.id(), true, null));
            assertEquals((times + perPage - 1) / perPage, w.v2Calls().stream().filter("P1"::equals).count(), name + ": pages");
            // the negative control: the whole statistics in one response are refused at this limit
            SimulationDataClient http = SimulationDataClient.over(timeout ->
                    TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob), true);
            org.vcell.restclient.ApiException refused = assertThrows(org.vcell.restclient.ApiException.class,
                    () -> http.getPostProcessingInfo(w.id().getSimulationKey().toString(), 0));
            assertEquals(413, refused.getCode());
        } finally {
            store.setPostProcessingLimitsForTesting(null, null, null);
        }
    }

    static Stream<String> imageFixtures() {
        return Stream.of(PostProcessingResourceTest.FV3D.name());   // the fixture with images (two, 71 x 71, 3 times)
    }

    static String describe(DataOperation op) {
        if (op instanceof DataOperation.DataProcessingOutputTimeSeriesOP ts) {
            TimeSeriesJobSpec s = ts.getTimeSeriesJobSpec();
            return "time series " + s.getStartTime() + ".." + s.getEndTime() + " step " + s.getStep();
        }
        if (op instanceof DataOperation.DataProcessingOutputDataValuesOP v) {
            return "values " + v.getVariableName() + " " + (v.getTimePointHelper().isAllTimePoints() ? "all times"
                    : Arrays.toString(v.getTimePointHelper().getTimePoints()));
        }
        return op.getClass().getSimpleName() + (op.getOutputContext() == null ? "" : " with functions");
    }

    /**
     * Plan §5.1.1 G2 (a): the main data viewer's D15 of a post-processing image variable is #7 (VD-5), not RPC, and
     * answers the block RPC answers (RPC reads the post-processing time closest to the one asked; so does the server).
     */
    @ParameterizedTest
    @MethodSource("fixtures")
    public void postProcessingVariablesInTheDataViewerAreReadOverFieldValues(String name) throws Exception {
        use(PostProcessingResourceTest.FIXTURES.get(name), false);
        Wired w = wire(true, true);
        DataServerImpl rpc = storage.rpc();
        DesktopDataFacadeEquivalenceTest.RecordingRpc legacy = new DesktopDataFacadeEquivalenceTest.RecordingRpc(rpc,
                storage.fixtureId);
        ApiClient client = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(client);
        DesktopDataFacadeEquivalenceTest.Recording v2 = new DesktopDataFacadeEquivalenceTest.Recording(
                SimulationDataClient.over(timeout -> client, true));
        org.vcell.api.messaging.SimulationDataV2Facade facade = new org.vcell.api.messaging.SimulationDataV2Facade(legacy, v2);
        DataOperationResults.DataProcessingOutputInfo info = (DataOperationResults.DataProcessingOutputInfo)
                w.rpc().doDataOperation(new DataOperation.DataProcessingOutputInfoOP(w.id(), false, null));
        double[] times = rpc.getDataSetTimes(FIXTURE_OWNER, storage.fixtureId);
        int compared = 0;
        for (String variable : info.getVariableNames()) {
            if (info.getPostProcessDataType(variable) != DataOperationResults.DataProcessingOutputInfo.PostProcessDataType.image) {
                continue;
            }
            for (int ti : new java.util.TreeSet<>(List.of(0, times.length / 2, times.length - 1))) {
                String what = name + " " + variable + " at " + times[ti];
                cbit.vcell.simdata.SimDataBlock expected = rpc.getSimDataBlock(DesktopDataFacadeEquivalenceTest.NONE, FIXTURE_OWNER, storage.fixtureId,
                        variable, times[ti]);
                cbit.vcell.simdata.SimDataBlock got = facade.getSimDataBlock(DesktopDataFacadeEquivalenceTest.NONE, w.id(), variable, times[ti]);
                assertEquals(expected.getVariableType(), got.getVariableType(), what);
                assertEquals(expected.getPDEDataInfo().getVarName(), got.getPDEDataInfo().getVarName(), what);
                assertEquals(expected.getPDEDataInfo().getSimTime(), got.getPDEDataInfo().getSimTime(), what);
                assertArrayEquals(expected.getData(), got.getData(), what);
                // the negative control: one ulp is seen
                double[] changed = got.getData().clone();
                changed[0] = Math.nextUp(changed[0]);
                assertFalse(Arrays.equals(expected.getData(), changed), what + ": one ulp");
                compared++;
            }
        }
        if (!name.equals(PostProcessingResourceTest.FV3D.name())) {
            // statistics only (images only in fv3d_1003): nothing more to compare
            return;
        }
        assertTrue(compared > 0, name + ": the fixture has post-processing images");
        assertTrue(legacy.calls.stream().noneMatch(c -> c.startsWith("getSimDataBlock")), name + ": " + legacy.calls);
        assertTrue(v2.requests.stream().anyMatch(r -> r.startsWith("field-values")), name + ": " + v2.requests);
    }

    /** The negative control: the comparison sees one value changed, and an answer for another time. */
    @Test
    public void theComparisonDetectsADifference() throws Exception {
        use(PostProcessingResourceTest.FV3D, false);
        Wired w = wire(true, true);
        DataOperationResults.DataProcessingOutputInfo info = (DataOperationResults.DataProcessingOutputInfo)
                w.rpc().doDataOperation(new DataOperation.DataProcessingOutputInfoOP(w.id(), true, null));
        double[] times = info.getVariableTimePoints();
        DataOperation first = new DataOperation.DataProcessingOutputDataValuesOP(w.id(), "fluor",
                TimePointHelper.createSingleTimeTimePointHelper(times[0]), DataIndexHelper.createAllDataIndexesDataIndexHelper(),
                null, null);
        DataOperation last = new DataOperation.DataProcessingOutputDataValuesOP(w.id(), "fluor",
                TimePointHelper.createSingleTimeTimePointHelper(times[times.length - 1]),
                DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null);
        assertFalse(Arrays.equals(serialized(w.rpc().doDataOperation(first)), serialized(w.facade().doDataOperation(last))));
        DataOperationResults.DataProcessingOutputDataValues v =
                (DataOperationResults.DataProcessingOutputDataValues) w.facade().doDataOperation(first);
        byte[] before = serialized(v);
        v.getDataValues()[0][0] = Math.nextUp(v.getDataValues()[0][0]);
        assertFalse(Arrays.equals(before, serialized(v)), "one ulp");
        assertArrayEquals(serialized(w.rpc().doDataOperation(first)), before);
    }

    /**
     * LoadFRAPData asks for every time with an all-times helper and one slice, and SimulationData for specific indexes
     * (#2558 restored both in the reader): the facade answers each as RPC does, byte for byte; a slice the image does
     * not have fails as RPC fails it, with the same message. The negative control: the indexes' answer is not the
     * whole image's.
     */
    @Test
    public void allTimesSlicesAndIndexesAreAnsweredAsOverRpc() throws Exception {
        use(PostProcessingResourceTest.FV3D, false);
        Wired w = wire(true, true);
        double[] times = ((DataOperationResults.DataProcessingOutputInfo) w.rpc().doDataOperation(
                new DataOperation.DataProcessingOutputInfoOP(w.id(), false, null))).getVariableTimePoints();
        List<DataOperation> ops = List.of(
                new DataOperation.DataProcessingOutputDataValuesOP(w.id(), "fluor",
                        TimePointHelper.createAllTimeTimePointHelper(), DataIndexHelper.createSliceDataIndexHelper(0), null, null),
                new DataOperation.DataProcessingOutputDataValuesOP(w.id(), "projectionZ",
                        TimePointHelper.createAllTimeTimePointHelper(), DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null),
                new DataOperation.DataProcessingOutputDataValuesOP(w.id(), "fluor",
                        TimePointHelper.createSpecificTimePointHelper(new double[] {times[2], times[0]}),
                        DataIndexHelper.createSpecificDataIndexHelper(new int[] {5000, 0, 2520}), null, null));
        for (DataOperation op : ops) {
            assertArrayEquals(serialized(w.rpc().doDataOperation(op)), serialized(w.facade().doDataOperation(op)), describe(op));
        }
        double[][] indexed = ((DataOperationResults.DataProcessingOutputDataValues) w.facade().doDataOperation(ops.get(2)))
                .getDataValues();
        assertEquals(3, indexed[0].length, "the indexes' values, not the image");
        DataOperation outside = new DataOperation.DataProcessingOutputDataValuesOP(w.id(), "fluor",
                TimePointHelper.createAllTimeTimePointHelper(), DataIndexHelper.createSliceDataIndexHelper(1), null, null);
        DataAccessException rpc = assertThrows(DataAccessException.class, () -> w.rpc().doDataOperation(outside));
        DataAccessException v2 = assertThrows(DataAccessException.class, () -> w.facade().doDataOperation(outside));
        assertEquals(rpc.getMessage(), v2.getMessage());
    }

    @Test
    public void resultsWithoutPostProcessingAreAnsweredAsRpcAnswersThem() throws Exception {
        use(PostProcessingResourceTest.FV3D, true);
        Wired w = wire(true, true);
        DataOperation info = new DataOperation.DataProcessingOutputInfoOP(w.id(), true, null);
        assertNull(w.rpc().doDataOperation(info));
        assertNull(w.facade().doDataOperation(info));
        DataOperation values = new DataOperation.DataProcessingOutputDataValuesOP(w.id(), "fluor",
                TimePointHelper.createSingleTimeTimePointHelper(0.0), DataIndexHelper.createAllDataIndexesDataIndexHelper(),
                null, null);
        DataOperation ts = new DataOperation.DataProcessingOutputTimeSeriesOP(w.id(),
                new TimeSeriesJobSpec(new String[] {"fluor"}, new int[][] {{0}}, null, 0.0, 1, 1.0, null), null, new double[] {0});
        for (DataOperation op : List.of(values, ts)) {
            DataAccessException rpc = assertThrows(DataAccessException.class, () -> w.rpc().doDataOperation(op));
            DataAccessException v2 = assertThrows(DataAccessException.class, () -> w.facade().doDataOperation(op));
            // RPC names the fixture's simulation; the facade the one asked about
            assertEquals(rpc.getMessage().replace(w.rpc().fixtureId.getID(), "ID")
                            .replace(cbit.vcell.simdata.SimulationData.createCanonicalPostProcessFileName(w.rpc().fixtureId), "FILE"),
                    v2.getMessage().replace(w.id().getID(), "ID")
                            .replace(cbit.vcell.simdata.SimulationData.createCanonicalPostProcessFileName(w.id()), "FILE"),
                    describe(op));
        }
        assertTrue(w.v2Calls().contains("P1"));
    }

    @Test
    public void withTheSwitchOffEveryCallIsRpcs() throws Exception {
        use(PostProcessingResourceTest.FV3D, false);
        Wired w = wire(true, false);
        assertTrue(w.facade().doDataOperation(new DataOperation.DataProcessingOutputInfoOP(w.id(), true, null))
                instanceof DataOperationResults.DataProcessingOutputInfo);
        assertEquals(List.of("DataProcessingOutputInfoOP"), w.rpc().calls);
        assertTrue(w.v2Calls().isEmpty());
    }
}
