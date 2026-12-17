package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.stream.Stream;

import cbit.image.DisplayPreferences;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportServiceImpl;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.PDEOffscreenRenderer;
import cbit.vcell.export.server.TimeSpecs;
import cbit.vcell.export.server.VariableSpecs;
import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.SimDataConstants;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.mapping.exports.ExportDisplayMasks;
import org.vcell.util.Range;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * Chombo's display masks (exports design §4.2, the Chombo bullet; §7.2, "Chombo masks"): on the v2 path each exported
 * variable is masked, at each exported time, by its own undefined values (NaN after RPC's read, or the sentinel); the
 * renderer builds that mask per frame. The RPC path (no flag) is unchanged.
 */
public class ExportChomboMaskTest {

    static final Path FIXTURE = Paths.get("../vcell-core/src/test/resources/org/vcell/vis/chombo");
    static final String SIM = "104116603";
    static final User OWNER = new User("owner", new KeyValue("17"));
    static final VCSimulationDataIdentifier ID = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(SIM), OWNER), 0);

    private Path root;
    private DataServerImpl data;

    @BeforeEach
    public void setup() throws Exception {
        root = Files.createTempDirectory("export-chombo-masks");
        Path user = Files.createDirectories(root.resolve(OWNER.getName()));
        try (Stream<Path> files = Files.list(FIXTURE)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + SIM + "_")) {
                    Files.copy(p, user.resolve(p.getFileName().toString()));
                }
            }
        }
        data = new Punched(new DataSetControllerImpl(new Cachetable(Cachetable.minute, 50_000_000L),
                root.toFile(), root.toFile()));
    }

    /**
     * The fixture's results with more undefined elements punched in, different for each variable and each time. The
     * fixture's own NaN set is the domain's, the same for every variable of a compartment at every time, so on its own
     * it cannot tell a per-frame mask from a fixed one or one variable's from another's (§7.2 asks for a fixture whose
     * undefined elements differ between variables and between times).
     */
    static final class Punched extends DataServerImpl {
        Punched(DataSetControllerImpl controller) {
            super(controller, new ExportServiceImpl());
        }

        @Override
        public cbit.vcell.simdata.SimDataBlock getSimDataBlock(cbit.vcell.simdata.OutputContext outputContext, User user,
                                                               org.vcell.util.document.VCDataIdentifier vcdID, String var, double time)
                throws org.vcell.util.DataAccessException {
            cbit.vcell.simdata.SimDataBlock real = super.getSimDataBlock(outputContext, user, vcdID, var, time);
            double[] values = real.getData().clone();
            int shift = Math.floorMod(var.hashCode(), 5) + (int) Math.round(time * 2);
            for (int k = 0; k < values.length; k++) {
                if ((k + shift) % 5 == 0) {
                    values[k] = Double.NaN;
                }
            }
            return new cbit.vcell.simdata.SimDataBlock(real.getPDEDataInfo(), values, real.getVariableType());
        }
    }

    @AfterEach
    public void cleanup() throws Exception {
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    static DisplayPreferences display(BitSet mask, boolean perFrame) {
        DisplayPreferences d = new DisplayPreferences(new DisplayPreferences("BlueRed", new Range(0, 1), null, true, false), mask);
        d.setMaskEachFrameByOwnValues(perFrame);
        return d;
    }

    /** Defined: neither NaN nor the sentinel (DataInfoProvider.isDefined's Chombo rule, on the variable's own values). */
    static BitSet defined(double[] values) {
        BitSet b = new BitSet(values.length);
        for (int i = 0; i < values.length; i++) {
            if (!Double.isNaN(values[i]) && values[i] != SimDataConstants.BASEFAB_REAL_SETVAL) {
                b.set(i);
            }
        }
        return b;
    }

    private List<String> volumeVariables() throws Exception {
        List<String> out = new ArrayList<>();
        for (DataIdentifier d : data.getDataIdentifiers(null, OWNER, ID)) {
            if (d.getVariableType().equals(VariableType.VOLUME) && !d.isFunction()) {
                out.add(d.getName());
            }
        }
        return out;
    }

    private BitSet definedAt(String variable, double time) throws Exception {
        return defined(data.getSimDataBlock(null, OWNER, ID, variable, time).getData());
    }

    /** Every slice of a variable at a time, along z, with these display preferences. */
    private int[][] render(String variable, double time, DisplayPreferences display) throws Exception {
        CartesianMesh mesh = data.getMesh(OWNER, ID);
        int[][] slices = new int[mesh.getSizeZ()][];
        for (int z = 0; z < slices.length; z++) {
            PDEOffscreenRenderer renderer = new PDEOffscreenRenderer(null, OWNER, data, ID);
            renderer.setNormalAxis(2);
            renderer.setSlice(z);
            renderer.setVarAndTimeAndDisplay(variable, time, display);
            slices[z] = renderer.getPixelsRGB(1, 1, 0, 0);
        }
        return slices;
    }

    /** The undefined elements the fixture has: they differ between variables and between times (else nothing here tests). */
    private record Pick(String variable, double time, BitSet own, String otherVariable, BitSet otherVariablesMask,
                        double otherTime, BitSet otherTimesMask) {
    }

    private Pick pick() throws Exception {
        double[] times = data.getDataSetTimes(OWNER, ID);
        List<String> variables = volumeVariables();
        for (String v : variables) {
            for (int t = 0; t < times.length; t++) {
                BitSet own = definedAt(v, times[t]);
                if (own.cardinality() == own.length() && own.length() == data.getMesh(OWNER, ID).getDataLength(VariableType.VOLUME)) {
                    continue;   // nothing undefined
                }
                for (String w : variables) {
                    BitSet wm = definedAt(w, times[t]);
                    if (w.equals(v) || wm.equals(own)) {
                        continue;
                    }
                    for (int u = 0; u < times.length; u++) {
                        BitSet um = definedAt(v, times[u]);
                        if (u != t && !um.equals(own)) {
                            return new Pick(v, times[t], own, w, wm, times[u], um);
                        }
                    }
                }
            }
        }
        return null;
    }

    @Test
    public void theExportPodMarksChomboDisplaysForAMaskPerFrame() throws Exception {
        ExportSpecs specs = new ExportSpecs(ID, ExportFormat.GIF, new VariableSpecs(volumeVariables().subList(0, 1).toArray(new String[0]),
                ExportEnums.VariableMode.VARIABLE_MULTI), new TimeSpecs(0, 0, data.getDataSetTimes(OWNER, ID), ExportEnums.TimeMode.TIME_RANGE),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE),
                new ImageSpecs(new DisplayPreferences[] {display(null, false)}, ExportFormat.GIF,
                        ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT, ExportEnums.MirroringMethod.NO_MIRRORING,
                        0, 0, 1, 1, 1, 0, 1.0f, false, 0), "", "");
        ExportDisplayMasks.apply(specs, data.getMesh(OWNER, ID), data.getDataIdentifiers(null, OWNER, ID), () -> {
            throw new AssertionError("Chombo never reads the geometry");
        });
        DisplayPreferences d = ((ImageSpecs) specs.getFormatSpecificSpecs()).getDisplayPreferences()[0];
        assertTrue(d.isMaskEachFrameByOwnValues());
        assertNull(d.getDomainValid());
    }

    /**
     * Each frame is masked by the exported variable's own defined values at that frame's time: equal to a render given
     * that set as a fixed mask (the design's reading of RPC's mask with the variable and time on screen; the desktop's
     * own {@code isDefined} can set more, see the design's §4.2 "As built"). Negative control: the mask of another variable, or of
     * another time of the same variable, gives different frames, so a renderer that kept a fixed mask, or read the
     * wrong variable, fails.
     */
    @Test
    public void eachFrameIsMaskedByItsOwnUndefinedValues() throws Exception {
        Pick p = pick();
        assertTrue(p != null, "the punched results' undefined elements differ between variables and between times");
        int[][] perFrame = render(p.variable(), p.time(), display(null, true));
        int[][] rpcOnScreen = render(p.variable(), p.time(), display(p.own(), false));
        assertEquals(perFrame.length, rpcOnScreen.length);
        for (int z = 0; z < perFrame.length; z++) {
            assertArrayEquals(rpcOnScreen[z], perFrame[z], "slice " + z);
        }
        assertFalse(Arrays.deepEquals(perFrame, render(p.variable(), p.time(), display(p.otherVariablesMask(), false))),
                "another variable's mask (" + p.otherVariable() + ") draws other frames");
        assertFalse(Arrays.deepEquals(perFrame, render(p.variable(), p.time(), display(p.otherTimesMask(), false))),
                "another time's mask (" + p.otherTime() + ") draws other frames");
        // and at the other time, the per-frame mask follows that time
        int[][] later = render(p.variable(), p.otherTime(), display(null, true));
        assertTrue(Arrays.deepEquals(later, render(p.variable(), p.otherTime(), display(p.otherTimesMask(), false))));
        assertFalse(Arrays.deepEquals(later, render(p.variable(), p.otherTime(), display(p.own(), false))),
                "RPC's fixed mask (the time on screen) differs at another frame");
    }

    /** Without the flag (RPC) the renderer reads the mask it is given, as before. */
    @Test
    public void withoutTheFlagTheGivenMaskIsUsed() throws Exception {
        Pick p = pick();
        assertTrue(p != null);
        assertTrue(Arrays.deepEquals(render(p.variable(), p.time(), display(p.otherVariablesMask(), false)),
                render(p.variable(), p.time(), display(p.otherVariablesMask(), false))));
        assertFalse(Arrays.deepEquals(render(p.variable(), p.time(), display(p.otherVariablesMask(), false)),
                render(p.variable(), p.time(), display(p.otherVariablesMask(), true))));
    }
}
