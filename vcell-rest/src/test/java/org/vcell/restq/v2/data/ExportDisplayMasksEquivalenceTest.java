package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.BitSet;
import java.util.Map;
import java.util.stream.Stream;

import cbit.image.DisplayPreferences;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportServiceImpl;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.TimeSpecs;
import cbit.vcell.export.server.VariableSpecs;
import cbit.vcell.solver.AnnotatedFunction.FunctionCategory;
import cbit.vcell.math.Variable;
import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataInfoProvider;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.ServerPDEDataContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.SimulationModelInfo;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.mapping.exports.ExportDisplayMasks;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The server's display masks (exports design §4.2) against the desktop's, bit for bit (§7.2, "Display masks"). The
 * desktop's is computed as {@code PDEExportDataPanel.startExport} does: {@code DataInfoProvider.isDefined} over
 * {@code mesh.getDataLength(type)}, with a {@code SimulationModelInfo} naming the fixture geometry's sub-volumes. The
 * server's is {@link ExportDisplayMasks#apply}, the export pod's step.
 *
 * <p>The fixture is a finite volume run (2D FRAP geometry, compartments {@code Cyt} (handle 1) and {@code EC} (handle
 * 0), membrane {@code Cyt_EC_membrane}), once as written and once without its {@code .subdomains} file (older runs).
 */
public class ExportDisplayMasksEquivalenceTest {

    static final Path FIXTURE = Paths.get("src/test/resources/simdata/Administrator");
    static final String SIM = "597714292";
    static final User OWNER = new User("Administrator", new KeyValue("2"));
    /** The fixture geometry's sub-volumes, by handle (its simulation task's geometry). */
    static final Map<Integer, String> GEOMETRY = Map.of(0, "EC", 1, "Cyt");

    private Path root;

    @BeforeEach
    public void setup() throws Exception {
        root = Files.createTempDirectory("export-masks");
    }

    @AfterEach
    public void cleanup() throws Exception {
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    /** The fixture's results in a primary directory of their own; with or without {@code .subdomains}. */
    static DataServerImpl install(Path root, boolean subdomains) throws Exception {
        Path user = Files.createDirectories(root.resolve(OWNER.getName()));
        try (Stream<Path> files = Files.list(FIXTURE)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                String name = p.getFileName().toString();
                if (Files.isRegularFile(p) && name.startsWith("SimID_" + SIM + "_") && (subdomains || !name.endsWith(".subdomains"))) {
                    Files.copy(p, user.resolve(name));
                }
            }
        }
        return new DataServerImpl(new DataSetControllerImpl(new Cachetable(Cachetable.minute, 50_000_000L),
                root.toFile(), root.toFile()), new ExportServiceImpl());
    }

    static final VCSimulationDataIdentifier ID = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(SIM), OWNER), 0);

    /** A request function, as the desktop's {@code AnnotatedFunction} carries it and the server rebuilds it. */
    static AnnotatedFunction function(String name, String expression, String domain, VariableType type) throws Exception {
        return new AnnotatedFunction(name, new Expression(expression), domain == null ? null : new Variable.Domain(domain),
                null, type, FunctionCategory.OUTPUTFUNCTION);
    }

    /** The request's functions: a volume function on each compartment, a membrane function, one with no domain. */
    static OutputContext requestFunctions(String volumeDomain) throws Exception {
        return new OutputContext(new AnnotatedFunction[] {
                function("fVol", "Dex * 2", volumeDomain, VariableType.VOLUME),
                function("fMem", "x + y", "Cyt_EC_membrane", VariableType.MEMBRANE),
                function("fAll", "Dex + 1", null, VariableType.VOLUME)});
    }

    /** The cases of §7.2: a state variable, a dataset function and a request function with a domain, a membrane one, one without. */
    static final String[] VARIABLES = {"Dex", "Dex_init_uM", "fVol", "fMem", "fAll"};

    /** {@code SimulationModelInfo} naming the geometry's sub-volumes, as {@code SimulationWorkspaceModelInfo} does. */
    static SimulationModelInfo modelInfo(Map<Integer, String> geometry) {
        return (SimulationModelInfo) Proxy.newProxyInstance(SimulationModelInfo.class.getClassLoader(),
                new Class<?>[] {SimulationModelInfo.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getVolumeNameGeometry" -> geometry.get((Integer) args[0]);
                    case "isSpringSaLad" -> false;
                    default -> null;
                });
    }

    /** The desktop's mask: {@code PDEExportDataPanel.startExport} (:1985-2028). */
    static BitSet desktopMask(DataServerImpl data, OutputContext outputContext, String variable, Map<Integer, String> geometry) throws Exception {
        return desktopMask(data, outputContext, variable, geometry, ID, OWNER);
    }

    static BitSet desktopMask(DataServerImpl data, OutputContext outputContext, String variable, Map<Integer, String> geometry,
                              VCSimulationDataIdentifier dataId, User user) throws Exception {
        ServerPDEDataContext context = new ServerPDEDataContext(outputContext, user, data, dataId);
        DataInfoProvider provider = new DataInfoProvider(context, modelInfo(geometry));
        DataIdentifier id = null;
        for (DataIdentifier d : context.getDataIdentifiers()) {
            if (d.getName().equals(variable)) {
                id = d;
            }
        }
        assertNotNull(id, variable);
        CartesianMesh mesh = context.getCartesianMesh();
        int length = mesh.getDataLength(id.getVariableType());
        BitSet mask = new BitSet(length);
        for (int j = 0; j < length; j++) {
            if (provider.isDefined(id, j)) {
                mask.set(j);
            }
        }
        return mask;
    }

    /** The server's masks: the export pod's step on an image export of {@code variables}. */
    static DisplayPreferences[] serverDisplays(DataServerImpl data, OutputContext outputContext, String[] variables,
                                               Map<Integer, String> geometry, int[] geometryReads) throws Exception {
        DisplayPreferences[] displays = new DisplayPreferences[variables.length];
        for (int i = 0; i < displays.length; i++) {
            displays[i] = new DisplayPreferences("BlueRed", new org.vcell.util.Range(0, 1), null, false, false);
        }
        ExportSpecs specs = imageSpecs(variables, displays);
        ExportDisplayMasks.apply(specs, data.getMesh(OWNER, ID), data.getDataIdentifiers(outputContext, OWNER, ID), () -> {
            geometryReads[0]++;
            return geometry;
        });
        return ((ImageSpecs) specs.getFormatSpecificSpecs()).getDisplayPreferences();
    }

    static ExportSpecs imageSpecs(String[] variables, DisplayPreferences[] displays) {
        ImageSpecs image = new ImageSpecs(displays, ExportFormat.GIF, ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT,
                ExportEnums.MirroringMethod.NO_MIRRORING, 0, 0, 1, 1, 1, 0, 1.0f, false, 0);
        return new ExportSpecs(ID, ExportFormat.GIF, new VariableSpecs(variables, ExportEnums.VariableMode.VARIABLE_MULTI),
                new TimeSpecs(0, 0, new double[] {0.0}, ExportEnums.TimeMode.TIME_RANGE),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE), image, "", "");
    }

    private void assertEqualMasks(boolean subdomains) throws Exception {
        DataServerImpl data = install(root, subdomains);
        OutputContext functions = requestFunctions("EC");
        int[] reads = {0};
        DisplayPreferences[] server = serverDisplays(data, functions, VARIABLES, GEOMETRY, reads);
        for (int i = 0; i < VARIABLES.length; i++) {
            BitSet desktop = desktopMask(data, functions, VARIABLES[i], GEOMETRY);
            assertEquals(desktop, server[i].getDomainValid(), VARIABLES[i] + (subdomains ? "" : ", without .subdomains"));
            assertFalse(server[i].isMaskEachFrameByOwnValues(), "only Chombo is masked per frame");
        }
        // the stored geometry is read only when the results do not name their compartments, and then once
        assertEquals(subdomains ? 0 : 1, reads[0]);
    }

    @Test
    public void theServersMaskIsTheDesktopsWithSubdomains() throws Exception {
        assertEqualMasks(true);
        DataServerImpl data = install(Files.createDirectories(root.resolve("again")), true);
        DisplayPreferences[] server = serverDisplays(data, requestFunctions("EC"), VARIABLES, GEOMETRY, new int[1]);
        CartesianMesh mesh = data.getMesh(OWNER, ID);
        int volume = mesh.getDataLength(VariableType.VOLUME);
        int membrane = mesh.getDataLength(VariableType.MEMBRANE);
        // what the cases are: a partial mask for each variable with a domain, all set without one
        for (int i : new int[] {0, 1, 2}) {
            int n = server[i].getDomainValid().cardinality();
            assertTrue(n > 0 && n < volume, VARIABLES[i] + ": " + n + " of " + volume);
        }
        assertEquals(membrane, server[3].getDomainValid().cardinality(), "the fixture's only membrane");
        assertTrue(membrane > 0);
        assertEquals(volume, server[4].getDomainValid().cardinality(), "no domain: everywhere");
        // Cyt and EC split the volume
        BitSet cyt = (BitSet) server[0].getDomainValid().clone();
        BitSet ec = server[2].getDomainValid();
        assertFalse(cyt.intersects(ec));
        cyt.or(ec);
        assertEquals(volume, cyt.cardinality());
    }

    /**
     * Older results have no {@code .subdomains}: the server names volume elements from the stored geometry, as the
     * desktop does from the open document's, and a membrane variable with a domain gets the desktop's empty mask
     * (its lookup throws on every element).
     */
    @Test
    public void theServersMaskIsTheDesktopsWithoutSubdomains() throws Exception {
        assertEqualMasks(false);
        DataServerImpl data = install(Files.createDirectories(root.resolve("again")), false);
        DisplayPreferences[] server = serverDisplays(data, requestFunctions("EC"), VARIABLES, GEOMETRY, new int[1]);
        assertTrue(server[3].getDomainValid().isEmpty(), "the desktop's membrane lookup throws without .subdomains");
        assertTrue(server[0].getDomainValid().cardinality() > 0);
    }

    /**
     * The negative control: a request function whose domain names the other compartment has a different mask (the
     * complement within the volume), so a mask computed from the wrong domain, or ignored, fails the tests above.
     */
    @Test
    public void theOtherCompartmentsDomainGivesAnotherMask() throws Exception {
        for (boolean subdomains : new boolean[] {true, false}) {
            DataServerImpl data = install(Files.createDirectories(root.resolve("s" + subdomains)), subdomains);
            BitSet onEc = serverDisplays(data, requestFunctions("EC"), new String[] {"fVol"}, GEOMETRY, new int[1])[0].getDomainValid();
            BitSet onCyt = serverDisplays(data, requestFunctions("Cyt"), new String[] {"fVol"}, GEOMETRY, new int[1])[0].getDomainValid();
            assertNotEquals(onEc, onCyt);
            assertEquals(desktopMask(data, requestFunctions("Cyt"), "fVol", GEOMETRY), onCyt);
            assertNotEquals(desktopMask(data, requestFunctions("EC"), "fVol", GEOMETRY), onCyt);
        }
    }

    /** A variable the dataset does not list is refused, as the desktop refuses the export ("No DataIdentifer found"). */
    @Test
    public void anUnknownVariableIsRefused() throws Exception {
        DataServerImpl data = install(root, true);
        IllegalArgumentException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> serverDisplays(data, requestFunctions("EC"), new String[] {"nope"}, GEOMETRY, new int[1]));
        assertTrue(e.getMessage().contains("nope"));
    }

    /** Formats other than images and animations are left alone (PLY's exporter does not read a mask). */
    @Test
    public void otherFormatsAreLeftAlone() throws Exception {
        DataServerImpl data = install(root, true);
        DisplayPreferences display = new DisplayPreferences("BlueRed", new org.vcell.util.Range(0, 1), null, false, false);
        ExportSpecs ply = new ExportSpecs(ID, ExportFormat.PLY, new VariableSpecs(new String[] {"Dex"}, ExportEnums.VariableMode.VARIABLE_MULTI),
                new TimeSpecs(0, 0, new double[] {0.0}, ExportEnums.TimeMode.TIME_RANGE),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL),
                new cbit.vcell.export.server.PLYSpecs(true, new DisplayPreferences[] {display}), "", "");
        ExportDisplayMasks.apply(ply, data.getMesh(OWNER, ID), data.getDataIdentifiers(null, OWNER, ID), () -> {
            throw new AssertionError("not read");
        });
        assertNull(((cbit.vcell.export.server.PLYSpecs) ply.getFormatSpecificSpecs()).getDisplayPreferences()[0].getDomainValid());
    }
}
