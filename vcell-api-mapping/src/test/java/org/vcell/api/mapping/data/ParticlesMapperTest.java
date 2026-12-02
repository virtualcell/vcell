package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.dto.data.ParticleSpecies;
import org.vcell.api.dto.data.Particles;
import org.vcell.util.Coordinate;

import cbit.vcell.simdata.ParticleDataBlock;

/**
 * {@link ParticlesMapper} on the particle fixture (docs/api-v2-field-values-mesh-design.md §7.3 D13): every saved
 * time RPC {@code getParticleDataBlock} answers, through the wire and JSON and back, has the same species and the
 * same positions in the same order.
 */
@Tag("Fast")
public class ParticlesMapperTest {

    @TempDir
    Path root;

    @Test
    public void everySavedTimeComesBackAsRpcAnswersIt() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_3D_PARTICLES, root);
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        int compared = 0;
        int skipped = 0;
        for (int ti = 0; ti < times.length; ti++) {
            ParticleDataBlock rpc;
            try {
                rpc = DataFixtures.overRpc(s.rpc().getParticleDataBlock(DataFixtures.OWNER, s.id(), times[ti]));
            } catch (org.vcell.util.DataAccessException e) {
                // only "no particle file at this time" is a reason to skip a time
                assertTrue(String.valueOf(e.getMessage()).contains("particle data doesn't exist"), e.toString());
                skipped++;
                continue;
            }
            Particles wire = MeshMapperTest.viaJson(ParticlesMapper.toDto(rpc, ti), Particles.class);
            assertEquals(ti, wire.timeIndex());
            assertEquals(new ArrayList<>(new TreeSet<>(rpc.getSpecies())),
                    wire.species().stream().map(ParticleSpecies::name).toList(), "species by name");
            ParticleDataBlock back = ParticlesMapper.toParticleDataBlock(wire, DataFixtures.OWNER, s.id().getID(),
                    rpc.getTimeStamp());
            assertSameBlock(rpc, back);
            assertEquals(wire, ParticlesMapper.toDto(back, ti), "the wire survives the domain and back");
            compared++;
        }
        assertEquals(0, skipped, "every saved time of the fixture has a particle file");
        assertEquals(times.length, compared);
    }

    static void assertSameBlock(ParticleDataBlock a, ParticleDataBlock b) {
        assertEquals(a.getSpecies(), b.getSpecies());
        for (String species : a.getSpecies()) {
            List<Coordinate> ca = a.getCoordinates(species), cb = b.getCoordinates(species);
            assertEquals(ca.size(), cb.size(), species);
            for (int i = 0; i < ca.size(); i++) {
                assertEquals(Double.doubleToRawLongBits(ca.get(i).getX()), Double.doubleToRawLongBits(cb.get(i).getX()));
                assertEquals(Double.doubleToRawLongBits(ca.get(i).getY()), Double.doubleToRawLongBits(cb.get(i).getY()));
                assertEquals(Double.doubleToRawLongBits(ca.get(i).getZ()), Double.doubleToRawLongBits(cb.get(i).getZ()));
            }
        }
        assertEquals(Double.doubleToRawLongBits(a.getParticleDataInfo().getSimTime()),
                Double.doubleToRawLongBits(b.getParticleDataInfo().getSimTime()));
        assertEquals(a.getTimeStamp(), b.getTimeStamp());
    }

    @Test
    public void theWireIsSpeciesWithPositions() throws Exception {
        ParticleDataBlock block = new ParticleDataBlock(DataFixtures.OWNER, "1", 0.5, 7L, Map.of(
                "B", List.of(new Coordinate(1, 2, 3)),
                "A", List.of(new Coordinate(-0.0, 1e-300, 4.5), new Coordinate(0, 0, 0))));
        Particles wire = ParticlesMapper.toDto(block, 2);
        assertEquals(new Particles(2, 0.5, List.of(
                new ParticleSpecies("A", 2, List.of(List.of(-0.0, 1e-300, 4.5), List.of(0.0, 0.0, 0.0))),
                new ParticleSpecies("B", 1, List.of(List.of(1.0, 2.0, 3.0))))), wire);
        String json = WireJsonText.of(wire);
        assertTrue(json.contains("\"positions\":[[-0.0,1.0E-300,4.5],[0.0,0.0,0.0]]"), json);
    }

    // ------------------------------------------------------------------ negative controls and refusals

    /** The comparison sees a reordered species. */
    @Test
    public void reorderedPositionsAreDetected() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_3D_PARTICLES, root);
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        ParticleDataBlock rpc = DataFixtures.overRpc(s.rpc().getParticleDataBlock(DataFixtures.OWNER, s.id(), times[times.length - 1]));
        Particles wire = ParticlesMapper.toDto(rpc, times.length - 1);
        ParticleSpecies first = wire.species().stream().filter(sp -> sp.count() > 1).findFirst().orElseThrow();
        List<List<Double>> reversed = new ArrayList<>(first.positions());
        java.util.Collections.reverse(reversed);
        assertNotEquals(first.positions(), reversed);
        List<ParticleSpecies> species = new ArrayList<>(wire.species());
        species.set(species.indexOf(first), new ParticleSpecies(first.name(), first.count(), reversed));
        ParticleDataBlock back = ParticlesMapper.toParticleDataBlock(new Particles(wire.timeIndex(), wire.time(), species),
                DataFixtures.OWNER, "1", rpc.getTimeStamp());
        assertThrows(AssertionError.class, () -> assertSameBlock(rpc, back));
    }

    @Test
    public void inconsistentParticlesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> ParticlesMapper.toParticleDataBlock(new Particles(0, 0.0,
                List.of(new ParticleSpecies("A", 2, List.of(List.of(1.0, 2.0, 3.0))))), DataFixtures.OWNER, "1", 0L));
        assertThrows(IllegalArgumentException.class, () -> ParticlesMapper.toParticleDataBlock(new Particles(0, 0.0,
                List.of(new ParticleSpecies("A", 1, List.of(List.of(1.0, 2.0))))), DataFixtures.OWNER, "1", 0L));
        assertThrows(IllegalArgumentException.class, () -> ParticlesMapper.toParticleDataBlock(new Particles(0, 0.0,
                List.of(new ParticleSpecies("A", 1, List.of(List.of(1.0, 2.0, 3.0))),
                        new ParticleSpecies("A", 0, List.of()))), DataFixtures.OWNER, "1", 0L));
        assertFalse(ParticlesMapper.toParticleDataBlock(new Particles(0, 0.0, List.of()), DataFixtures.OWNER, "1", 0L)
                .getSpecies().iterator().hasNext());
    }

    private static final class WireJsonText {
        static String of(Object o) throws Exception {
            return org.vcell.api.mapping.events.WireJson.MAPPER.writeValueAsString(o);
        }
    }
}
