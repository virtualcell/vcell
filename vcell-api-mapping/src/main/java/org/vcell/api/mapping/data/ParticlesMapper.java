package org.vcell.api.mapping.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.vcell.api.dto.data.ParticleSpecies;
import org.vcell.api.dto.data.Particles;
import org.vcell.util.Coordinate;
import org.vcell.util.document.User;

import cbit.vcell.simdata.ParticleDataBlock;

/**
 * Maps the particle positions at one time between the wire ({@link Particles}) and the {@link ParticleDataBlock}
 * RPC {@code getParticleDataBlock} (D13) answers (docs/api-v2-field-values-mesh-design.md §2.2, §2.5).
 *
 * <p>Species are sorted by name (a block keeps them in a hash map, so RPC has no order to keep); each species'
 * positions keep the order of the results file.
 */
public final class ParticlesMapper {

    private ParticlesMapper() {
    }

    /** Domain to wire: the block at saved time {@code timeIndex}. */
    public static Particles toDto(ParticleDataBlock block, int timeIndex) {
        List<ParticleSpecies> species = new ArrayList<>();
        for (String name : new TreeSet<>(block.getSpecies())) {
            List<List<Double>> positions = new ArrayList<>();
            for (Coordinate c : block.getCoordinates(name)) {
                positions.add(List.of(c.getX(), c.getY(), c.getZ()));
            }
            species.add(new ParticleSpecies(name, positions.size(), List.copyOf(positions)));
        }
        return new Particles(timeIndex, block.getParticleDataInfo().getSimTime(), List.copyOf(species));
    }

    /**
     * Wire to domain: the block RPC answers.
     *
     * @param owner     the dataset's owner, as the desktop's identifier names it
     * @param simId     the dataset's id, as the desktop's identifier names it
     * @param timeStamp the results file's modification time
     * @throws IllegalArgumentException if a count disagrees with its positions, a position is not [x, y, z], or a
     *                                  species is named twice
     */
    public static ParticleDataBlock toParticleDataBlock(Particles particles, User owner, String simId, long timeStamp) {
        Map<String, List<Coordinate>> bySpecies = new LinkedHashMap<>();
        for (ParticleSpecies s : particles.species()) {
            if (s.count() != s.positions().size()) {
                throw new IllegalArgumentException("species " + s.name() + " counts " + s.count() + " particles but has "
                        + s.positions().size() + " positions");
            }
            List<Coordinate> coordinates = new ArrayList<>(s.count());
            for (List<Double> p : s.positions()) {
                if (p == null || p.size() != 3 || p.stream().anyMatch(java.util.Objects::isNull)) {
                    throw new IllegalArgumentException("a position of species " + s.name() + " is not [x, y, z]: " + p);
                }
                coordinates.add(new Coordinate(p.get(0), p.get(1), p.get(2)));
            }
            if (bySpecies.put(s.name(), coordinates) != null) {
                throw new IllegalArgumentException("species " + s.name() + " is named twice");
            }
        }
        return new ParticleDataBlock(owner, simId, particles.time(), timeStamp, bySpecies);
    }
}
