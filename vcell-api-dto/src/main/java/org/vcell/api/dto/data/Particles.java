package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The particle positions of a spatial stochastic dataset at one saved time, JSON form
 * (docs/api-v2-field-values-mesh-design.md §2.2; the Arrow form carries the same data as columns species, x, y,
 * z).
 */
@Schema(description = "The positions of the particles at one saved time, per species.")
public record Particles(
        @Schema(required = true, description = "The saved time, an index into the dataset's times.", example = "3")
        int timeIndex,
        @Schema(required = true, description = "The saved time itself, in seconds.", example = "0.3")
        double time,
        @Schema(required = true, description = "The species with particles at that time, by name.")
        List<ParticleSpecies> species) {
}
