package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/** The particles of one species at one saved time (docs/api-v2-field-values-mesh-design.md §2.2). */
@Schema(description = "The particles of one species: each position is [x, y, z] in micrometres (Float64), in the "
        + "order the results store them.")
public record ParticleSpecies(
        @Schema(required = true, description = "The species' name.", example = "Ran_cyt")
        String name,
        @Schema(required = true, description = "The number of particles: the length of positions.", example = "165")
        int count,
        @Schema(required = true, description = "The positions, [[x, y, z], …] (each a Float64: a number, or "
                + "\"NaN\", \"Infinity\", \"-Infinity\").")
        @Float64
        List<List<Double>> positions) {
}
