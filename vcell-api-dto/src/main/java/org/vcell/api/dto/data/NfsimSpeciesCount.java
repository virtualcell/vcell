package org.vcell.api.dto.data;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One species of an NFSim run's final species list (docs/api-v2-nonspatial-results-design.md §3.3). */
@Schema(description = "One species at the end of an NFSim run: its pattern and how many molecules have it.")
public record NfsimSpeciesCount(
        @Schema(required = true, description = "The species, as a BioNetGen pattern.",
                example = "Cargo(AAA~cyt,AAB~0,carrier!1).Carrier(AAA~cyt,AAB~0,cargo!1)")
        String pattern,
        @Schema(required = true, description = "The number of molecules of the species.", example = "306")
        int count) {
}
