package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import cbit.image.DisplayPreferences;
import cbit.rmi.event.ExportEventController;
import cbit.vcell.export.server.ExportServiceImpl;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.math.MathDescription;
import cbit.vcell.math.Variable;
import cbit.vcell.math.VariableType;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.ExportJobDBTopLevel;
import cbit.vcell.modeldb.ExportJobRecord;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.parser.Expression;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.ExportDisplay;
import org.vcell.api.dto.exports.ExportMeshMode;
import org.vcell.api.dto.exports.ExportMirroring;
import org.vcell.api.dto.exports.ExportParticleMode;
import org.vcell.api.dto.exports.ExportRendering;
import org.vcell.api.dto.exports.ExportSlice;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.mapping.exports.ExportRequestMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.activemq.ExportRequestPublisher;
import org.vcell.restq.activemq.ExportRequestV2Message;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * Images and animations over v2 equal RPC's (exports design §7.2): GIF and animated GIF run by the export pod from a
 * v2 request (which carries no mask; the pod computes it, §4.2) against the same export run as RPC runs it, with the
 * mask the desktop builds ({@code DataInfoProvider.isDefined} naming the document geometry's sub-volumes). Decoded
 * frames are compared pixel for pixel, for a volume and a membrane variable, on a finite volume run with two
 * compartments and a membrane, with and without its {@code .subdomains} file. For results without it, the export pod
 * reads the sub-volume names from the simulation's stored geometry; the document here is a MathModel whose geometry is
 * the run's own.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class ExportImagesV2Test {

    static final User BOB = TestEndpointUtils.vcellNagiosUser;
    static final String SITE = "TEST2";
    static final Path FIXTURE = Paths.get("src/test/resources/simdata/Administrator");
    static final String FIXTURE_SIM = "597714292";
    /** The run's geometry: its sub-volumes by handle, as the open document names them on the desktop. */
    static final Map<Integer, String> GEOMETRY = Map.of(0, "EC", 1, "Cyt");

    @org.eclipse.microprofile.config.inject.ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    SimulationDataStore store;

    @Inject
    ExportJobsService service;

    @Inject
    ExportV2Runner runner;

    @Inject
    ObjectMapper objectMapper;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private Path root;
    private Path primary;
    private Path exportDir;
    private Path rpcDir;
    private static String previousServerID;
    private static boolean previousMongoEnabled;
    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private DataServerImpl dataServer;
    private int documents;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, SITE);
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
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
    public void setup() throws Exception {
        root = Files.createTempDirectory("export-images-test");
        exportDir = Files.createDirectories(root.resolve("export-v2"));
        rpcDir = Files.createDirectories(root.resolve("export-rpc"));
        primary = Files.createDirectories(root.resolve("primary"));
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        previousStorage = store.setStorageForTesting(new SimulationStorage(primary.toFile(), null, 50_000_000L));
        dataServer = new DataServerImpl(new DataSetControllerImpl(
                new Cachetable(20 * Cachetable.minute, 50_000_000L), primary.toFile(), primary.toFile()), new ExportServiceImpl());
        runner.setDataServerForTesting(dataServer);
        runner.setV2DirForTesting(exportDir);
        runner.setTimeoutForTesting(Duration.ofHours(4));
        service.setV2DirForTesting(exportDir);
        QuarkusMock.installMockForType(new ExportsResourceTest.RecordingPublisher(), ExportRequestPublisher.class);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.clearCachesForTesting();
        runner.setDataServerForTesting(null);
        runner.setV2DirForTesting(null);
        service.setV2DirForTesting(null);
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

    // ------------------------------------------------------------------ fixtures

    private io.restassured.specification.RequestSpecification bob() throws Exception {
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient,
                testPort, TestOIDCUsers.bob));
        return given().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
    }

    /**
     * A MathModel of bob's whose math (and so geometry) is the fixture run's, its simulation with a completed job 0 and
     * the fixture's results installed under its key; with or without {@code .subdomains}.
     */
    private KeyValue simulation(boolean subdomains) throws Exception {
        String xml = Files.readString(FIXTURE.resolve("SimID_" + FIXTURE_SIM + "_0__0.simtask.xml"), StandardCharsets.UTF_8);
        SimulationTask task = XmlHelper.XMLToSimTask(xml);
        MathDescription math = task.getSimulation().getMathDescription();
        math.getGeometry().clearVersion();
        math.clearVersion();
        MathModel model = new MathModel(null);
        model.setName("ExportImagesModel" + (++documents) + "_" + System.nanoTime());
        model.setMathDescription(math);
        Simulation sim = new Simulation(math, model);
        sim.setName("FRAP");
        model.addSimulation(sim);
        DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        MathModel saved = XmlHelper.XMLToMathModel(new XMLSource(db.saveMathModel(BOB,
                new BigString(XmlHelper.mathModelToXML(model)), null).toString()));
        KeyValue simKey = saved.getSimulations()[0].getVersion().getVersionKey();
        rows.insert(BOB, simKey, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        Path user = Files.createDirectories(primary.resolve(BOB.getName()));
        String from = "SimID_" + FIXTURE_SIM + "_";
        String to = "SimID_" + simKey + "_";
        try (Stream<Path> files = Files.list(FIXTURE)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                String name = p.getFileName().toString();
                if (!Files.isRegularFile(p) || !name.startsWith(from) || (!subdomains && name.endsWith(".subdomains"))) {
                    continue;
                }
                Path target = user.resolve(to + name.substring(from.length()));
                if (name.endsWith(".log")) {
                    Files.writeString(target, Files.readString(p, StandardCharsets.UTF_8).replace(from + "0_00.zip", to + "0_00.zip"),
                            StandardCharsets.UTF_8);
                } else {
                    Files.copy(p, target);
                }
            }
        }
        return simKey;
    }

    static final ExportDisplay DISPLAY = new ExportDisplay("BlueRed", null, null, null, true, false);
    static final ExportRendering RENDERING = new ExportRendering(List.of(DISPLAY), ExportMirroring.NONE, 1, 4, 2,
            ExportMeshMode.NORMAL, false, ExportParticleMode.NONE);

    /** The request's functions: a volume function on {@code volumeDomain}, a membrane function on the membrane. */
    static List<FunctionDefinition> functions(String volumeDomain) {
        return List.of(new FunctionDefinition("fVol", "Dex * 2 + 1", volumeDomain, VariableKind.VOLUME),
                new FunctionDefinition("fMem", "x + y", "Cyt_EC_membrane", VariableKind.MEMBRANE));
    }

    /** The desktop's own functions, as its {@code OutputContext} carries them to RPC. */
    static OutputContext desktopFunctions(String volumeDomain) throws Exception {
        return new OutputContext(new AnnotatedFunction[] {
                new AnnotatedFunction("fVol", new Expression("Dex * 2 + 1"), new Variable.Domain(volumeDomain), null,
                        VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION),
                new AnnotatedFunction("fMem", new Expression("x + y"), new Variable.Domain("Cyt_EC_membrane"), null,
                        VariableType.MEMBRANE, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
    }

    static ImageExportRequest gif(KeyValue sim, String variable, String volumeDomain, int timeIndex) {
        return new ImageExportRequest(sim.toString(), 0, List.of(variable), timeIndex, timeIndex, functions(volumeDomain),
                new ExportSlice(2, 0), RENDERING, null, null);
    }

    static AnimationExportRequest animatedGif(KeyValue sim, String variable, String volumeDomain) {
        return new AnimationExportRequest(sim.toString(), 0, List.of(variable), 0, 4, functions(volumeDomain),
                new ExportSlice(2, 0), RENDERING, 1000, 0, null, null, null);
    }

    /** X1 as bob, then the export pod's run; the file it wrote. */
    private Path v2(String path, Object body) throws Exception {
        Response r = bob().contentType("application/json").body(objectMapper.writeValueAsString(body))
                .post("/api/v2/data/exports/" + path);
        assertEquals(202, r.statusCode(), r.asString());
        long id = Long.parseLong(r.jsonPath().getString("exportJobId"));
        ExportJobRecord row = new ExportJobDBTopLevel(agroalConnectionFactory).get(id, SITE);
        CompletableFuture<Void> work = runner.run(ExportRequestV2Message.of(id, SITE, row.format()));
        assertNotNull(work);
        work.get(120, TimeUnit.SECONDS);
        long until = System.currentTimeMillis() + 30_000;
        row = new ExportJobDBTopLevel(agroalConnectionFactory).get(id, SITE);
        while (!row.state().isFinal() && System.currentTimeMillis() < until) {
            Thread.sleep(100);
            row = new ExportJobDBTopLevel(agroalConnectionFactory).get(id, SITE);
        }
        assertEquals(ExportJobRecord.State.COMPLETED, row.state(), "problem: " + row.problem());
        return exportDir.resolve(Long.toString(id)).resolve(row.fileName());
    }

    /**
     * The same export as RPC runs it: the specification the desktop sends (the request mapped back, which the mapper
     * tests show is the desktop's own), with the desktop's masks, through {@code ExportServiceImpl} as the data pod runs
     * it; the file it wrote.
     */
    private Path rpc(String path, Object body, KeyValue sim, OutputContext desktopFunctions) throws Exception {
        VCSimulationIdentifier simId = new VCSimulationIdentifier(sim, BOB);
        VCSimulationDataIdentifier vcd = new VCSimulationDataIdentifier(simId, 0);
        double[] times = dataServer.getDataSetTimes(BOB, vcd);
        ExportSpecs specs = ExportRequestMapper.toExportSpecs(path, body, s -> new ExportRequestMapper.SimulationRef(simId, 1), times, null);
        DisplayPreferences[] displays = ((ImageSpecs) specs.getFormatSpecificSpecs()).getDisplayPreferences();
        String[] variables = specs.getVariableSpecs().getVariableNames();
        for (int i = 0; i < displays.length; i++) {
            BitSet mask = ExportDisplayMasksEquivalenceTest.desktopMask(dataServer, desktopFunctions, variables[i], GEOMETRY, vcd, BOB);
            displays[i] = new DisplayPreferences(displays[i], mask);
        }
        long jobId = Math.abs(System.nanoTime());
        AtomicReference<String> location = new AtomicReference<>();
        AtomicReference<String> failure = new AtomicReference<>();
        ExportEventController events = (ExportEventController) java.lang.reflect.Proxy.newProxyInstance(
                ExportEventController.class.getClassLoader(), new Class<?>[] {ExportEventController.class}, (proxy, method, args) -> {
                    if (method.getName().equals("fireExportCompleted")) {
                        location.set((String) args[3]);
                    } else if (method.getName().equals("fireExportFailed")) {
                        failure.set((String) args[3]);
                    }
                    return null;
                });
        ExportServiceImpl.makeRemoteFile(desktopFunctions, BOB, dataServer, specs, events, jobId,
                rpcDir.toString() + File.separator, "http://localhost/rpc/");
        assertEquals(null, failure.get());
        assertNotNull(location.get());
        return rpcDir.resolve(location.get().substring(location.get().lastIndexOf('/') + 1));
    }

    /** The decoded frames of a GIF, as ARGB pixels. */
    static List<int[]> frames(Path gif) throws Exception {
        List<int[]> out = new ArrayList<>();
        try (ImageInputStream in = ImageIO.createImageInputStream(gif.toFile())) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
            reader.setInput(in);
            int n = reader.getNumImages(true);
            for (int i = 0; i < n; i++) {
                BufferedImage image = reader.read(i);
                out.add(image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()));
            }
            reader.dispose();
        }
        assertFalse(out.isEmpty(), gif.toString());
        return out;
    }

    static void assertSameFrames(List<int[]> expected, List<int[]> actual, String what) {
        assertEquals(expected.size(), actual.size(), what + ": frames");
        for (int i = 0; i < expected.size(); i++) {
            assertArrayEquals(expected.get(i), actual.get(i), what + ": frame " + i);
        }
    }

    static boolean sameFrames(List<int[]> a, List<int[]> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!Arrays.equals(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ tests

    private void assertV2EqualsRpc(boolean subdomains) throws Exception {
        KeyValue sim = simulation(subdomains);
        String where = subdomains ? "" : ", without .subdomains";
        // a volume variable with a domain (the state variable), a request function on the other compartment, a membrane function
        for (String variable : List.of("Dex", "fVol", "fMem")) {
            ImageExportRequest still = gif(sim, variable, "EC", 2);
            assertSameFrames(frames(rpc("gif", still, sim, desktopFunctions("EC"))), frames(v2("gif", still)), "gif " + variable + where);
            AnimationExportRequest movie = animatedGif(sim, variable, "EC");
            List<int[]> rpcFrames = frames(rpc("animated-gif", movie, sim, desktopFunctions("EC")));
            assertTrue(rpcFrames.size() > 1, "an animation");
            assertSameFrames(rpcFrames, frames(v2("animated-gif", movie)), "animated gif " + variable + where);
        }
    }

    @Test
    public void imagesAndAnimationsEqualRpcsWithSubdomains() throws Exception {
        assertV2EqualsRpc(true);
    }

    @Test
    public void imagesAndAnimationsEqualRpcsWithoutSubdomains() throws Exception {
        assertV2EqualsRpc(false);
    }

    /**
     * The negative control: a request function whose domain names the other compartment draws different frames (the
     * not-in-domain colour moves), so a mask that is ignored, or computed from the wrong domain, fails the tests above.
     * And without {@code .subdomains} a membrane function gets the desktop's empty mask, drawn all in the not-in-domain
     * colour, which a missing mask would not draw.
     */
    @Test
    public void anotherDomainDrawsOtherFrames() throws Exception {
        KeyValue sim = simulation(true);
        List<int[]> onEc = frames(rpc("gif", gif(sim, "fVol", "EC", 2), sim, desktopFunctions("EC")));
        List<int[]> onCyt = frames(v2("gif", gif(sim, "fVol", "Cyt", 2)));
        assertFalse(sameFrames(onEc, onCyt));
        assertSameFrames(frames(rpc("gif", gif(sim, "fVol", "Cyt", 2), sim, desktopFunctions("Cyt"))), onCyt, "fVol on Cyt");

        KeyValue old = simulation(false);
        List<int[]> membrane = frames(v2("gif", gif(old, "fMem", "EC", 2)));
        List<int[]> unmasked = frames(rpc("gif", gif(old, "fMem", "EC", 2), old, desktopFunctions("EC")));
        assertSameFrames(unmasked, membrane, "fMem without .subdomains");
        KeyValue named = simulation(true);
        assertFalse(sameFrames(membrane, frames(v2("gif", gif(named, "fMem", "EC", 2)))),
                "the empty mask (no .subdomains) and the full one draw the membrane differently");
    }
}
