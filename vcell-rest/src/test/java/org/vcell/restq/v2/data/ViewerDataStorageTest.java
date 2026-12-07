package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.mapping.data.FenicsBundleMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.solver.fenics.FenicsBundle;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

/**
 * The storage half of the 3D viewer's thin v2 data endpoints against RPC, on the repository's fixtures
 * (docs/api-v2-3d-viewer-data-design.md §8 items 2 and 3; build step 2): {@link SimulationStorage}'s VTU and FEniCSx
 * bundle reads, on storage made read-only, must answer exactly what {@code DataServerImpl} (the data service's RPC
 * implementation) answers over a writable copy of the same files, through the same Java serialization the desktop
 * receives; the VTU files must go to the scratch directory only, leaving storage byte-identical; and, as the negative
 * control, the data service's own VTU paths fail on the read-only copy.
 */
public class ViewerDataStorageTest {

    static final User OWNER = new User("schaff", new KeyValue("17"));
    static final Path CORE = Paths.get("../vcell-core/src/test/resources");
    static final Path CLIENT = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");
    static final OutputContext EMPTY = new OutputContext(new AnnotatedFunction[0]);

    /** The VTU fixtures: Chombo 3D 8^3 (3 saved times), moving boundary 2D 12x12. */
    static Stream<String[]> vtuFixtures() {
        return Stream.of(new String[]{CORE.resolve("org/vcell/vis/chombo").toString(), "104116603"},
                new String[]{CLIENT.resolve("mb").toString(), "1737498523"});
    }

    /** The six FEniCSx bundle fixtures. */
    static Stream<String> bundles() {
        return Stream.of("membrane_efflux", "moving_translate", "nucleus_2d", "receptor_2d", "receptor_3d",
                "receptor_3d_particles");
    }

    @TempDir
    Path root;

    /** Copies {@code SimID_<key>_*} of {@code fixture} under {@code base/primary/schaff}; answers {@code base/primary}. */
    static Path install(Path fixture, String simKey, Path base) throws IOException {
        Path user = Files.createDirectories(base.resolve("primary").resolve(OWNER.getName()));
        try (Stream<Path> files = Files.list(fixture)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + simKey + "_")) {
                    Files.copy(p, user.resolve(p.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        return base.resolve("primary");
    }

    /**
     * Makes an installed Chombo fixture a run that saved its results only in VCell's format (the solver's 'VCell' data
     * format): its {@code .simtask.xml} says not to save Chombo output, and Chombo's per-time HDF5 files
     * ({@code SimID_<key>_0_<iteration>_<feature>_vol<n>.hdf5}) are gone. The VCell-format files stay.
     */
    static void vcellFormatOnly(Path userDirParent, String simKey) throws IOException {
        Path user = userDirParent.resolve(OWNER.getName());
        Pattern chomboFile = Pattern.compile("SimID_" + simKey + "_0_\\d+_.+_vol\\d+\\.hdf5");
        int removed = 0;
        try (Stream<Path> files = Files.list(user)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (chomboFile.matcher(p.getFileName().toString()).matches()) {
                    Files.delete(p);
                    removed++;
                }
            }
        }
        assertTrue(removed > 0, "the fixture had Chombo's HDF5 files");
        Path simtask = user.resolve("SimID_" + simKey + "_0__0.simtask.xml");
        String xml = Files.readString(simtask, StandardCharsets.UTF_8);
        String vcellFormat = xml.replace("<SaveChomboOutput>true</SaveChomboOutput>", "<SaveChomboOutput>false</SaveChomboOutput>");
        assertFalse(vcellFormat.equals(xml), "the fixture saved Chombo output");
        Files.writeString(simtask, vcellFormat, StandardCharsets.UTF_8);
    }

    /** Copies a bundle fixture to {@code base/primary/schaff/SimID_<key>_0_.fenics}; answers {@code base/primary}. */
    static Path installBundle(String fixture, String simKey, Path base) throws IOException {
        Path source = CLIENT.resolve(fixture + ".fenics");
        Path target = Files.createDirectories(base.resolve("primary").resolve(OWNER.getName()))
                .resolve("SimID_" + simKey + "_0_.fenics");
        try (Stream<Path> files = Files.walk(source)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                Path t = target.resolve(source.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(t);
                } else {
                    Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        return base.resolve("primary");
    }

    static VCSimulationDataIdentifier id(String simKey) {
        return new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(simKey), OWNER), 0);
    }

    /** Every file under {@code dir} with its SHA-256: what "byte-identical storage" compares. */
    static TreeMap<String, String> tree(Path dir) throws Exception {
        TreeMap<String, String> out = new TreeMap<>();
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p)) {
                    out.put(dir.relativize(p).toString(),
                            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));
                } else if (Files.isDirectory(p)) {
                    out.put(dir.relativize(p) + "/", "dir");
                }
            }
        }
        return out;
    }

    static void readOnly(Path dir, boolean readOnly) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                p.toFile().setWritable(!readOnly, false);
            }
        }
    }

    /** What the desktop holds after RPC: the answer serialized and read back. */
    @SuppressWarnings("unchecked")
    static <T> T overRpc(T answer) throws Exception {
        if (answer == null) {
            return null;
        }
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
            oos.writeObject(answer);
        }
        try (java.io.ObjectInputStream ois = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bos.toByteArray()))) {
            return (T) ois.readObject();
        }
    }

    static void assertSameVariables(VtuVarInfo[] expected, VtuVarInfo[] actual) {
        assertEquals(expected.length, actual.length, "variables");
        for (int i = 0; i < expected.length; i++) {
            VtuVarInfo e = expected[i], a = actual[i];
            String what = "variable " + i + " " + e.name;
            assertEquals(e.name, a.name, what);
            assertEquals(e.displayName, a.displayName, what);
            assertEquals(e.domainName, a.domainName, what);
            assertEquals(e.variableDomain, a.variableDomain, what);
            assertEquals(e.functionExpression, a.functionExpression, what);
            assertEquals(e.dataType, a.dataType, what);
            assertEquals(e.bMeshVariable, a.bMeshVariable, what);
        }
    }

    static void assertSameMeshes(VtuFileContainer expected, VtuFileContainer actual, String what) {
        assertEquals(expected.getVtuMeshes().size(), actual.getVtuMeshes().size(), what + ": meshes");
        for (int i = 0; i < expected.getVtuMeshes().size(); i++) {
            VtuFileContainer.VtuMesh e = expected.getVtuMeshes().get(i), a = actual.getVtuMeshes().get(i);
            assertEquals(e.domainName, a.domainName, what);
            assertEquals(Double.doubleToRawLongBits(e.time), Double.doubleToRawLongBits(a.time), what);
            assertArrayEquals(e.vtuMeshContents, a.vtuMeshContents, what + ": the VTU bytes of " + e.domainName);
        }
    }

    static void assertBitIdentical(double[] expected, double[] actual, String what) {
        assertEquals(expected.length, actual.length, what + ": values");
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Double.doubleToRawLongBits(expected[i]), Double.doubleToRawLongBits(actual[i]), what + " at " + i);
        }
    }

    // ------------------------------------------------------------------ VTU (V1-V3), read-only storage (§8 item 3)

    @ParameterizedTest(name = "{1}")
    @MethodSource("vtuFixtures")
    public void vtuOnReadOnlyStorageIsWhatRpcAnswersAndWritesOnlyToScratch(String fixture, String simKey) throws Exception {
        VCSimulationDataIdentifier id = id(simKey);
        // RPC over a writable copy, as the data service reads it (its VTU writes go into that copy)
        Path rpcPrimary = install(Paths.get(fixture), simKey, root.resolve("rpc"));
        String previous = PropertyLoader.getProperty(PropertyLoader.primarySimDataDirInternalProperty, null);
        PropertyLoader.setProperty(PropertyLoader.primarySimDataDirInternalProperty, rpcPrimary.toString());
        Path v2Primary = install(Paths.get(fixture), simKey, root.resolve("v2"));
        TreeMap<String, String> before = tree(v2Primary);
        readOnly(v2Primary, true);
        try {
            DataServerImpl rpc = new DataServerImpl(new DataSetControllerImpl(
                    new Cachetable(20 * Cachetable.minute, 10_000_000L), rpcPrimary.toFile(), rpcPrimary.toFile()), null);
            SimulationStorage storage = new SimulationStorage(v2Primary.toFile(), null, 500_000L);
            DatasetStorage.StoredMetadata metadata = storage.read(id);
            ResultsFormat format = metadata.format;
            assertTrue(VtuMapper.VTU_FORMATS.contains(format), "a VTU fixture: " + format);

            // V1
            VtuVarInfo[] rpcVariables = overRpc(rpc.getVtuVarInfos(OWNER, EMPTY, id));
            VtuVarInfo[] v2Variables = storage.vtuVariables(id, format);
            assertSameVariables(rpcVariables, v2Variables);
            // and through the wire DTO and back
            assertSameVariables(rpcVariables, VtuMapper.fromDto(VtuMapper.toDto("v", v2Variables)));

            // V2, into scratch, per time
            Path scratch = Files.createDirectories(root.resolve("scratch"));
            int meshTimes = format == ResultsFormat.CHOMBO ? 1 : metadata.times.length;
            for (int t = 0; t < meshTimes; t++) {
                Path dir = Files.createDirectories(scratch.resolve("t" + t));
                VtuFileContainer v2 = storage.vtuMeshes(id, format, t, dir.toFile());
                VtuFileContainer rpcMeshes = overRpc(rpc.getEmptyVtuMeshFiles(OWNER, id, t));
                assertSameMeshes(rpcMeshes, v2, simKey + " t" + t);
                // read back from the files written (the second request's path)
                assertSameMeshes(rpcMeshes, storage.vtuMeshes(id, format, t, dir.toFile()), simKey + " t" + t + " again");
                assertTrue(VtuReader.vtuBytes(dir) > 0, "the VTU files are in scratch");
            }

            // V3: every variable at every time, bit-identical, or failing both ways
            int compared = 0;
            for (VtuVarInfo var : rpcVariables) {
                for (int t = 0; t < metadata.times.length; t++) {
                    double time = metadata.times[t];
                    File dir = scratch.resolve("t" + (format == ResultsFormat.CHOMBO ? 0 : t)).toFile();
                    double[] expected;
                    try {
                        expected = overRpc(rpc.getVtuMeshData(OWNER, EMPTY, id, var, time));
                    } catch (DataAccessException e) {
                        String name = var.name;
                        assertThrows(DataAccessException.class, () -> storage.vtuFieldValues(id, format, var, time, dir),
                                name + " fails on RPC, so on v2");
                        continue;
                    }
                    double[] actual = storage.vtuFieldValues(id, format, var, time, dir);
                    if (expected == null) {
                        assertNull(actual, var.name + ": RPC answers null");
                        continue;
                    }
                    assertBitIdentical(expected, actual, simKey + " " + var.name + " (" + var.domainName + ") t" + t);
                    // the wire's missing values filled back as RPC answered them
                    java.util.BitSet missing = VtuMapper.missingOf(actual, format);
                    assertBitIdentical(expected, VtuMapper.fieldFromDto(VtuMapper.fieldToDto(var.name, var.domainName, t, time,
                            "v", actual, missing), VtuMapper.fillFor(format)), var.name + " over JSON");
                    compared++;
                }
            }
            assertTrue(compared > 0, "some variables compared");

            // nothing was written into storage
            readOnly(v2Primary, false);
            assertEquals(before, tree(v2Primary), "storage is byte-identical");
        } finally {
            readOnly(v2Primary, false);
            if (previous != null) {
                PropertyLoader.setProperty(PropertyLoader.primarySimDataDirInternalProperty, previous);
            }
        }
    }

    /**
     * The negative control (§8 item 3): the data service's own VTU paths, which write the VTU and its index files into
     * storage, fail on the same read-only copy, so the test above shows the scratch directory is what makes it work.
     */
    @ParameterizedTest(name = "{1}")
    @MethodSource("vtuFixtures")
    public void theDataServicesOwnVtuPathFailsOnReadOnlyStorage(String fixture, String simKey) throws Exception {
        VCSimulationDataIdentifier id = id(simKey);
        Path primary = install(Paths.get(fixture), simKey, root.resolve("ro"));
        String previous = PropertyLoader.getProperty(PropertyLoader.primarySimDataDirInternalProperty, null);
        PropertyLoader.setProperty(PropertyLoader.primarySimDataDirInternalProperty, primary.toString());
        readOnly(primary, true);
        try {
            assumeFalse(Files.isWritable(primary.resolve(OWNER.getName())), "running as a user that ignores permissions");
            DataServerImpl rpc = new DataServerImpl(new DataSetControllerImpl(
                    new Cachetable(20 * Cachetable.minute, 10_000_000L), primary.toFile(), primary.toFile()), null);
            if (simKey.equals("104116603")) {
                assertThrows(DataAccessException.class, () -> rpc.getEmptyVtuMeshFiles(OWNER, id, 0),
                        "Chombo: writes the VTU into the owner's directory");
            } else {
                VtuVarInfo var = rpc.getVtuVarInfos(OWNER, EMPTY, id)[0];
                double time = new SimulationStorage(primary.toFile(), null, 500_000L).read(id).times[0];
                assertThrows(DataAccessException.class, () -> rpc.getVtuMeshData(OWNER, EMPTY, id, var, time),
                        "moving boundary: writes its index file next to the results' .h5");
            }
        } finally {
            readOnly(primary, false);
            if (previous != null) {
                PropertyLoader.setProperty(PropertyLoader.primarySimDataDirInternalProperty, previous);
            }
        }
    }

    // ------------------------------------------------------------------ FEniCSx bundles (B1-B4)

    /** The arrays of a bundle, with their shapes, from their {@code .zarray} files. */
    static TreeMap<String, int[]> arrays(Path bundle) throws IOException {
        TreeMap<String, int[]> out = new TreeMap<>();
        Pattern shape = Pattern.compile("\"shape\"\\s*:\\s*\\[([^\\]]*)\\]");
        try (Stream<Path> files = Files.walk(bundle)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (p.getFileName().toString().equals(".zarray")) {
                    Matcher m = shape.matcher(Files.readString(p, StandardCharsets.UTF_8));
                    if (m.find()) {
                        String[] parts = m.group(1).split(",");
                        int[] dims = new int[parts.length];
                        for (int i = 0; i < parts.length; i++) {
                            dims[i] = Integer.parseInt(parts[i].trim());
                        }
                        out.put(bundle.relativize(p.getParent()).toString().replace(File.separatorChar, '/'), dims);
                    }
                }
            }
        }
        return out;
    }

    static int rowLength(int[] shape) {
        int n = 1;
        for (int i = 1; i < shape.length; i++) {
            n *= shape[i];
        }
        return n;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bundles")
    public void bundleReadsAreWhatRpcAnswers(String fixture) throws Exception {
        String simKey = "900" + Math.abs(fixture.hashCode() % 1000);
        VCSimulationDataIdentifier id = id(simKey);
        Path primary = installBundle(fixture, simKey, root.resolve(fixture));
        Path bundle = primary.resolve(OWNER.getName()).resolve("SimID_" + simKey + "_0_.fenics");
        DataSetControllerImpl dsc = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                primary.toFile(), primary.toFile());
        DataServerImpl rpc = new DataServerImpl(dsc, null);
        SimulationStorage storage = new SimulationStorage(primary.toFile(), null, 500_000L);
        assertTrue(storage.hasFenicsBundle(id));
        assertTrue(storage.fenicsBundleOnPrimary(id));

        // B1: every file, as RPC reads it
        List<String> paths = new ArrayList<>();
        try (Stream<Path> files = Files.walk(bundle)) {
            files.filter(Files::isRegularFile).forEach(p -> paths.add(bundle.relativize(p).toString().replace(File.separatorChar, '/')));
        }
        java.util.Collections.sort(paths);
        for (String path : paths) {
            Path file = storage.fenicsBundleFile(id, path);
            assertNotNull(file, path);
            assertArrayEquals(overRpc(rpc.getFenicsBundleFile(OWNER, id, path)), Files.readAllBytes(file), path);
        }
        assertNull(storage.fenicsBundleFile(id, "no/such/0.0"), "an absent file");
        assertNull(rpc.getFenicsBundleFile(OWNER, id, "no/such/0.0"), "RPC: null");
        assertThrows(IllegalArgumentException.class, () -> storage.fenicsBundleFile(id, "../x"), "a path out of the bundle");

        // B3: each array's rows at three indices, whole and as prefixes at a reduced budget
        TreeMap<String, int[]> arrays = arrays(bundle);
        assertFalse(arrays.isEmpty(), fixture + " has arrays");
        int sampled = 0;
        for (var e : arrays.entrySet()) {
            int[] shape = e.getValue();
            if (shape.length < 2) {
                continue;
            }
            int n = rowLength(shape);
            int[] indices = n >= 3 ? new int[]{0, n / 2, n - 1} : n == 2 ? new int[]{0, 1} : new int[]{0};
            int[] rows = java.util.stream.IntStream.range(0, shape[0]).toArray();
            String[] arrayPaths = {e.getKey()};
            FenicsSamples expected = overRpc(rpc.getFenicsBundleSamples(OWNER, id, arrayPaths, indices, rows));
            FenicsSamples actual = storage.fenicsBundleSamples(id, arrayPaths, indices, rows, FenicsBundle.MAX_SAMPLE_VALUES);
            assertSameSamples(expected, actual, e.getKey());
            // through both wire forms and back
            assertSameSamples(expected, FenicsBundleMapper.samplesFromDto(FenicsBundleMapper.samplesToDto(actual)), e.getKey());
            // a prefix: RPC's own overload at the same budget
            long budget = Math.max(indices.length, (long) indices.length * Math.max(1, rows.length / 2));
            assertSameSamples(overRpc(dsc.getFenicsBundleSamples(id, arrayPaths, indices, rows, budget)),
                    storage.fenicsBundleSamples(id, arrayPaths, indices, rows, budget), e.getKey() + " prefix");
            sampled++;
        }
        assertTrue(sampled > 0, fixture + ": some arrays sampled");

        // B4: a moving mesh
        if (fixture.equals("moving_translate")) {
            double[] points = new double[3 * 41];
            for (int i = 0; i <= 40; i++) {
                points[3 * i] = 0.5 + 9.3 * i / 40;
                points[3 * i + 1] = 5.01 + 0.07 * (i % 5);
            }
            String[] vars = {"cell/RanC_cyt", "cell/C_cyt"};
            for (boolean snap : new boolean[]{false, true}) {
                int[] rows = {0, 3, 7};
                FenicsLocatedSamples expected = overRpc(rpc.getFenicsBundleLocatedSamples(OWNER, id, "mesh/cell.vtu",
                        "cell/_coords", vars, points, snap, rows));
                FenicsLocatedSamples actual = storage.fenicsBundleLocatedSamples(id, "mesh/cell.vtu", "cell/_coords", vars,
                        points, snap, rows, FenicsBundle.MAX_SAMPLE_VALUES, FenicsBundle.MAX_LOCATE_WORK);
                assertSameLocated(expected, actual);
                assertSameLocated(expected, FenicsBundleMapper.locatedFromDto(FenicsBundleMapper.locatedToDto(actual)));
            }
        }
    }

    /** A running solver's bundle: chunks not written yet are absent (B1, B2) and unwritten (B3), as RPC answers. */
    @Test
    public void aRunningBundleAnswersAsRpc() throws Exception {
        String simKey = "9011";
        VCSimulationDataIdentifier id = id(simKey);
        Path primary = installBundle("receptor_2d", simKey, root.resolve("running"));
        Path bundle = primary.resolve(OWNER.getName()).resolve("SimID_" + simKey + "_0_.fenics");
        Files.delete(bundle.resolve("mem_dom/R/3.0"));   // the last row not written yet
        DataSetControllerImpl dsc = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                primary.toFile(), primary.toFile());
        DataServerImpl rpc = new DataServerImpl(dsc, null);
        SimulationStorage storage = new SimulationStorage(primary.toFile(), null, 500_000L);
        assertNull(storage.fenicsBundleFile(id, "mem_dom/R/3.0"));
        assertNull(rpc.getFenicsBundleFile(OWNER, id, "mem_dom/R/3.0"));
        int[] shape = arrays(bundle).get("mem_dom/R");
        int[] rows = java.util.stream.IntStream.range(0, shape[0]).toArray();
        FenicsSamples actual = storage.fenicsBundleSamples(id, new String[]{"mem_dom/R"}, new int[]{0}, rows,
                FenicsBundle.MAX_SAMPLE_VALUES);
        assertSameSamples(overRpc(rpc.getFenicsBundleSamples(OWNER, id, new String[]{"mem_dom/R"}, new int[]{0}, rows)), actual,
                "running");
        assertFalse(actual.written[0][3], "row 3 is not written yet");
    }

    static void assertSameSamples(FenicsSamples e, FenicsSamples a, String what) {
        assertArrayEquals(e.rows, a.rows, what + ": rows");
        assertEquals(e.values.length, a.values.length, what);
        for (int i = 0; i < e.values.length; i++) {
            assertArrayEquals(e.written[i], a.written[i], what + ": written");
            for (int r = 0; r < e.values[i].length; r++) {
                assertBitIdentical(e.values[i][r], a.values[i][r], what + " array " + i + " row " + r);
            }
        }
    }

    static void assertSameLocated(FenicsLocatedSamples e, FenicsLocatedSamples a) {
        assertArrayEquals(e.rows, a.rows, "rows");
        assertEquals(e.cells.length, a.cells.length);
        for (int r = 0; r < e.rows.length; r++) {
            assertArrayEquals(e.cells[r], a.cells[r], "cells");
            assertArrayEquals(e.cellTypes[r], a.cellTypes[r], "cellTypes");
            assertArrayEquals(e.vertices[r], a.vertices[r], "vertices");
            assertBitIdentical(e.coords[r], a.coords[r], "coords");
            assertEquals(e.snapped[r] == null, a.snapped[r] == null, "snapped");
            if (e.snapped[r] != null) {
                assertBitIdentical(e.snapped[r], a.snapped[r], "snapped");
            }
            for (int p = 0; p < e.cellVertices[r].length; p++) {
                assertArrayEquals(e.cellVertices[r][p], a.cellVertices[r][p], "cellVertices");
            }
        }
        assertArrayEquals(e.coordsWritten, a.coordsWritten, "coordsWritten");
        for (int i = 0; i < e.values.length; i++) {
            assertArrayEquals(e.written[i], a.written[i], "written");
            for (int r = 0; r < e.values[i].length; r++) {
                assertBitIdentical(e.values[i][r], a.values[i][r], "values");
            }
        }
    }
}
