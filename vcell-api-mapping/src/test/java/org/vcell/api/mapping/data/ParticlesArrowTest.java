package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.ParticleSpecies;
import org.vcell.api.dto.data.Particles;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.arrow.ShortArrowStreamException;
import org.vcell.util.DataAccessException;

import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimulationData;

/**
 * The particles' table, JSON and Arrow forms (docs/api-v2-field-values-mesh-design.md §2.1 #9, §2.3, §2.6, §7.3 D13;
 * build step 8): a results file read one line at a time ({@link ParticleDataBlock#readParticles} into a
 * {@link ParticlesMapper.ParticleTable}) gives, in both forms and back through the desktop's
 * {@link ParticlesMapper#toParticleDataBlock}, the same species and the same positions in the same order as RPC
 * {@code getParticleDataBlock}, on the particle fixture and on a copy of it with three interleaved species; one
 * species is the whole answer's species. Each rule has a negative control.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class ParticlesArrowTest {

    @TempDir
    Path root;

    static byte[] bytes(ArrowStream stream) throws Exception {
        return FieldValuesArrowTest.bytes(stream);
    }

    /** The table of a particle file, read as the v2 server reads it. */
    static ParticlesMapper.ParticleTable read(File file, String only) throws Exception {
        ParticlesMapper.ParticleTable.Collector c = new ParticlesMapper.ParticleTable.Collector(only);
        try (BufferedReader r = Files.newBufferedReader(file.toPath(), java.nio.charset.Charset.defaultCharset())) {
            ParticleDataBlock.readParticles(r, c);
        }
        return c.build();
    }

    static Particles viaArrow(ParticlesMapper.ParticleTable table, int timeIndex, double time, String only, int batch)
            throws Exception {
        return ParticlesMapper.fromArrow(new ByteArrayInputStream(bytes(ParticlesMapper.toArrow(table, timeIndex, time,
                only, batch))));
    }

    /** The particle fixture with its first saved time rewritten as three species, interleaved, unsorted. */
    private DataFixtures.Server threeSpecies() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_3D_PARTICLES, root);
        File file = particleFile(s, 0);
        List<String> lines = Files.readAllLines(file.toPath());
        List<String> rewritten = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String[] w = lines.get(i).split(" ", 2);
            String species = i % 5 == 0 ? "Z_first" : i % 3 == 0 ? "B" : w[0];
            rewritten.add(species + " " + w[1]);
        }
        Files.write(file.toPath(), rewritten);
        return s;
    }

    static File particleFile(DataFixtures.Server s, int timeIndex) throws Exception {
        SimulationData sd = (SimulationData) s.controller().getVCData(s.id());
        return sd.getParticleDataFileOf(s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id())[timeIndex]);
    }

    // ------------------------------------------------------------------ equivalence with RPC (§7.3 D13)

    @Test
    public void everySavedTimeReadsAsRpcAnswersItInBothForms() throws Exception {
        for (boolean three : new boolean[]{false, true}) {
            DataFixtures.Server s = three ? threeSpecies()
                    : DataFixtures.install(DataFixtures.FV_3D_PARTICLES, root.resolve("one"));
            double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
            for (int ti = 0; ti < times.length; ti++) {
                String what = (three ? "three species" : "fixture") + " at " + ti;
                ParticleDataBlock rpc = DataFixtures.overRpc(s.rpc().getParticleDataBlock(DataFixtures.OWNER, s.id(), times[ti]));
                ParticlesMapper.ParticleTable table = read(particleFile(s, ti), null);
                Particles json = MeshMapperTest.viaJson(ParticlesMapper.toDto(table, ti, times[ti]), Particles.class);
                assertEquals(ParticlesMapper.toDto(rpc, ti), json, what + ": the JSON form is RPC's block on the wire");
                for (int batch : new int[]{1, 7, ArrowStream.DEFAULT_BATCH_VALUES}) {
                    assertEquals(json, viaArrow(table, ti, times[ti], null, batch), what + ", batch " + batch);
                }
                ParticleDataBlock back = ParticlesMapper.toParticleDataBlock(viaArrow(table, ti, times[ti], null, 16),
                        DataFixtures.OWNER, s.id().getID(), rpc.getTimeStamp());
                ParticlesMapperTest.assertSameBlock(rpc, back);
                if (three && ti == 0) {
                    assertEquals(List.of("A(solution)", "B", "Z_first"), table.species(), "sorted by name");
                    assertEquals(3, rpc.getSpecies().size());
                }
                // one species: the whole answer's, alone
                for (ParticleSpecies sp : json.species()) {
                    Particles only = new Particles(ti, times[ti], List.of(sp));
                    ParticlesMapper.ParticleTable t = read(particleFile(s, ti), sp.name());
                    assertEquals(only, ParticlesMapper.toDto(t, ti, times[ti]), what + " " + sp.name());
                    assertEquals(only, viaArrow(t, ti, times[ti], sp.name(), 5), what + " " + sp.name() + " (Arrow)");
                }
            }
        }
    }

    @Test
    public void noParticlesAndAnAbsentSpeciesAreEmpty() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_3D_PARTICLES, root);
        ParticlesMapper.ParticleTable none = read(particleFile(s, 0), "no such species");
        assertEquals(0, none.count());
        Particles empty = new Particles(0, 0.0, List.of());
        assertEquals(empty, ParticlesMapper.toDto(none, 0, 0.0));
        assertEquals(empty, viaArrow(none, 0, 0.0, "no such species", 8));
        ParticlesMapper.ParticleTable blank = new ParticlesMapper.ParticleTable.Collector(null).build();
        assertEquals(empty, viaArrow(blank, 0, 0.0, null, 8));
    }

    /** The Arrow form's schema: dictionary-encoded species, three non-null float64 columns, the time metadata. */
    @Test
    public void theArrowFormIsSpeciesAndThreeColumns() throws Exception {
        ParticlesMapper.ParticleTable.Collector c = new ParticlesMapper.ParticleTable.Collector(null);
        c.accept("B", 1, 2, 3);
        c.accept("A", -0.0, Double.NaN, Double.POSITIVE_INFINITY);
        c.accept("B", 4, 5, 6);
        ArrowStream stream = ParticlesMapper.toArrow(c.build(), 2, 0.5, null, 2);
        assertEquals(List.of("species", "x", "y", "z"),
                stream.schema().getFields().stream().map(f -> f.getName()).collect(Collectors.toList()));
        assertTrue(stream.schema().findField("species").getDictionary() != null, "species is dictionary-encoded");
        assertEquals("3", stream.schema().getCustomMetadata().get(ArrowStream.ROW_COUNT_KEY));
        Particles back = ParticlesMapper.fromArrow(new ByteArrayInputStream(bytes(stream)));
        assertEquals(2, back.timeIndex());
        assertEquals(0.5, back.time());
        assertEquals(List.of("A", "B"), back.species().stream().map(ParticleSpecies::name).toList());
        List<Double> a = back.species().get(0).positions().get(0);
        assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(a.get(0)));
        assertTrue(Double.isNaN(a.get(1)));
        assertEquals(Double.POSITIVE_INFINITY, a.get(2));
        assertEquals(List.of(List.of(1.0, 2.0, 3.0), List.of(4.0, 5.0, 6.0)), back.species().get(1).positions(),
                "a species' positions in file order");
    }

    // ------------------------------------------------------------------ negative controls

    /** The comparison sees x and y swapped by a broken reader. */
    @Test
    public void swappedCoordinatesAreDetected() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_3D_PARTICLES, root);
        double time = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id())[0];
        ParticleDataBlock rpc = s.rpc().getParticleDataBlock(DataFixtures.OWNER, s.id(), time);
        ParticlesMapper.ParticleTable.Collector swapped = new ParticlesMapper.ParticleTable.Collector(null);
        try (BufferedReader r = Files.newBufferedReader(particleFile(s, 0).toPath())) {
            ParticleDataBlock.readParticles(r, (sp, x, y, z) -> swapped.accept(sp, y, x, z));
        }
        ParticleDataBlock back = ParticlesMapper.toParticleDataBlock(viaArrow(swapped.build(), 0, time, null, 16),
                DataFixtures.OWNER, s.id().getID(), rpc.getTimeStamp());
        assertThrows(AssertionError.class, () -> ParticlesMapperTest.assertSameBlock(rpc, back));
    }

    /** The comparison sees species mislabelled (a writer whose dictionary is not the table's species order). */
    @Test
    public void mislabelledSpeciesAreDetected() throws Exception {
        DataFixtures.Server s = threeSpecies();
        double time = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id())[0];
        ParticleDataBlock rpc = s.rpc().getParticleDataBlock(DataFixtures.OWNER, s.id(), time);
        ParticlesMapper.ParticleTable t = read(particleFile(s, 0), null);
        List<String> reversed = new ArrayList<>(t.species());
        java.util.Collections.reverse(reversed);
        ParticlesMapper.ParticleTable broken = new ParticlesMapper.ParticleTable(reversed.toArray(new String[0]),
                t.counts(), column(t, 0), column(t, 1), column(t, 2));
        ParticleDataBlock back = ParticlesMapper.toParticleDataBlock(viaArrow(broken, 0, time, null, 16),
                DataFixtures.OWNER, s.id().getID(), rpc.getTimeStamp());
        assertThrows(AssertionError.class, () -> ParticlesMapperTest.assertSameBlock(rpc, back));
    }

    private static double[] column(ParticlesMapper.ParticleTable t, int c) {
        Particles p = ParticlesMapper.toDto(t, 0, 0);
        return p.species().stream().flatMap(sp -> sp.positions().stream()).mapToDouble(xyz -> xyz.get(c)).toArray();
    }

    /** Serving the last time for every index differs from RPC's first time. */
    @Test
    public void theWrongTimeIsDetected() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_3D_PARTICLES, root);
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        ParticleDataBlock first = s.rpc().getParticleDataBlock(DataFixtures.OWNER, s.id(), times[0]);
        ParticlesMapper.ParticleTable last = read(particleFile(s, times.length - 1), null);
        assertNotEquals(ParticlesMapper.toDto(first, 0).species(), ParticlesMapper.toDto(last, 0, times[0]).species());
    }

    /** The reader checks the declared row count: a stream cut at a batch boundary is not a smaller set. */
    @Test
    public void aShortStreamIsRefused() throws Exception {
        ParticlesMapper.ParticleTable.Collector c = new ParticlesMapper.ParticleTable.Collector(null);
        for (int i = 0; i < 64; i++) {
            c.accept(i % 2 == 0 ? "A" : "B", i, i, i);
        }
        byte[] whole = bytes(ParticlesMapper.toArrow(c.build(), 0, 0, null, 8));
        boolean refused = false;
        for (int cut = whole.length - 8; cut > whole.length / 2 && !refused; cut -= 8) {
            try {
                Particles p = ParticlesMapper.fromArrow(new ByteArrayInputStream(Arrays.copyOf(whole, cut)));
                assertEquals(64, p.species().stream().mapToInt(ParticleSpecies::count).sum(), "a prefix that reads is whole");
            } catch (ShortArrowStreamException e) {
                refused = true;
            } catch (IOException e) {
                // cut inside a message: malformed, also refused
            }
        }
        assertTrue(refused, "some cut at a batch boundary reads as short and is refused");
    }

    @Test
    public void aStreamThatIsNotParticlesIsRefused() throws Exception {
        byte[] field = bytes(FieldValuesMapper.toArrow("C", org.vcell.api.dto.data.VariableKind.VOLUME, null, 0, 0, "0",
                null, "v", new double[]{1, 2}, null, 8));
        assertThrows(IOException.class, () -> ParticlesMapper.fromArrow(new ByteArrayInputStream(field)));
    }

    // ------------------------------------------------------------------ the file, read as RPC reads it

    /** A file RPC refuses is refused the same way, and what the sink throws propagates unchanged. */
    @Test
    public void aMalformedFileIsRefusedAsRpcRefusesIt() throws Exception {
        for (String text : new String[]{"A 1 2\n", "A 1 2 x\n", "A 1 2 3\n\nA 1 2 3\n"}) {
            DataAccessException e = assertThrows(DataAccessException.class, () -> ParticleDataBlock.readParticles(
                    new BufferedReader(new StringReader(text)), new ParticlesMapper.ParticleTable.Collector(null)));
            assertTrue(e.getMessage().startsWith("Particle data file invalid."), e.getMessage());
            File f = root.resolve("p.smoldynOutput").toFile();
            Files.writeString(f.toPath(), text, StandardCharsets.UTF_8);
            assertThrows(DataAccessException.class, () -> new ParticleDataBlock(DataFixtures.OWNER, "1", 0, f, null),
                    "RPC's block refuses it too");
        }
        IllegalStateException stop = new IllegalStateException("limit");
        assertEquals(stop, assertThrows(IllegalStateException.class, () -> ParticleDataBlock.readParticles(
                new BufferedReader(new StringReader("A 1 2 3\n")), (sp, x, y, z) -> {
                    throw stop;
                })));
    }

    // ------------------------------------------------------------------ validation (§2.6)

    @Test
    public void theQueryAndTheDatasetAreValidated() {
        assertEquals(List.of(), ParticlesMapper.validateQuery(List.of("0"), List.of()));
        assertEquals(List.of(), ParticlesMapper.validateQuery(List.of("3"), List.of("A")));
        Object[][] cases = {
                {List.of(), List.of(), ParticlesMapper.TIME_INDEX_PARAM, FieldError.REQUIRED},
                {List.of(""), List.of(), ParticlesMapper.TIME_INDEX_PARAM, FieldError.REQUIRED},
                {List.of("x"), List.of(), ParticlesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {List.of("0.5"), List.of(), ParticlesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {List.of("0"), List.of(""), ParticlesMapper.SPECIES_PARAM, FieldError.INVALID_VALUE},
                {List.of("0", "0"), List.of(), ParticlesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {List.of("0"), List.of("A", "B"), ParticlesMapper.SPECIES_PARAM, FieldError.INVALID_VALUE},
        };
        for (Object[] c : cases) {
            @SuppressWarnings("unchecked")
            List<FieldError> errors = ParticlesMapper.validateQuery((List<String>) c[0], (List<String>) c[1]);
            assertEquals(c[2], errors.get(0).field(), Arrays.toString(c));
            assertEquals(c[3], errors.get(0).code(), Arrays.toString(c));
        }
        DatasetInfo particles = info(ResultsFormat.FINITE_VOLUME, true);
        assertEquals(List.of(), ParticlesMapper.validate(particles, 0));
        assertEquals(List.of(), ParticlesMapper.validate(particles, 1));
        assertEquals(FieldError.OUT_OF_RANGE, ParticlesMapper.validate(particles, 2).get(0).code());
        assertEquals(FieldError.OUT_OF_RANGE, ParticlesMapper.validate(particles, -1).get(0).code());
        assertEquals(ParticlesMapper.NO_PARTICLES, ParticlesMapper.validate(info(ResultsFormat.FINITE_VOLUME, false), 0).get(0).code());
        assertEquals(FieldValuesMapper.NOT_SPATIAL, ParticlesMapper.validate(info(ResultsFormat.NONSPATIAL, false), 0).get(0).code());
    }

    private static DatasetInfo info(ResultsFormat format, boolean particles) {
        return new DatasetInfo("1", 0, "1", "v", true, format, List.of(0.0, 0.5), List.of(),
                new DatasetOutputs(particles, false), null, null, null, null, null);
    }
}
