package org.vcell.api.mapping.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.data.NfsimSpeciesCount;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;

/**
 * Maps an NFSim run's final species list between the wire ({@link NfsimSpecies}) and the
 * {@link NFSimMolecularConfigurations} RPC {@code getNFSimMolecularConfigurations} (D25) answers
 * (docs/api-v2-nonspatial-results-design.md §3.3): the ordered map of pattern to count, in the file's order. RPC's
 * {@code simId} and {@code timePoint} are constants never set; the desktop's object keeps their defaults.
 */
public final class NfsimSpeciesMapper {

    /** {@code validation-failed} code: an output the results do not have (§5.4). */
    public static final String NO_OUTPUT = org.vcell.api.dto.problem.FieldError.NO_OUTPUT;

    private NfsimSpeciesMapper() {
    }

    /** The {@code validation-failed} error of a request for an output the results did not save ({@value #NO_OUTPUT}). */
    public static org.vcell.api.dto.problem.FieldError noOutput(String message) {
        return new org.vcell.api.dto.problem.FieldError("jobIndex", NO_OUTPUT, message);
    }

    /** Domain to wire: the species map as the server reads it ({@code NFSimMolecularConfigurations.getTimePointMap}). */
    public static NfsimSpecies toDto(Map<String, Integer> species, String speciesVersion) {
        List<NfsimSpeciesCount> list = new ArrayList<>(species.size());
        for (Map.Entry<String, Integer> e : species.entrySet()) {
            list.add(new NfsimSpeciesCount(e.getKey(), e.getValue()));
        }
        return new NfsimSpecies(speciesVersion, List.copyOf(list));
    }

    /**
     * Wire to domain: the configurations RPC answers, the map in the list's order.
     *
     * @throws IllegalArgumentException a pattern is listed twice (the server never sends one twice)
     */
    public static NFSimMolecularConfigurations toMolecularConfigurations(NfsimSpecies species) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (NfsimSpeciesCount c : species.species()) {
            if (map.put(c.pattern(), c.count()) != null) {
                throw new IllegalArgumentException("species " + c.pattern() + " is listed twice");
            }
        }
        NFSimMolecularConfigurations configurations = new NFSimMolecularConfigurations();
        configurations.setMolecularConfigurations(map);
        return configurations;
    }
}
