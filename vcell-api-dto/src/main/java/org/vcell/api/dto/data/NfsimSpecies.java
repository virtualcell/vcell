package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An NFSim run's species list at its end (RPC {@code getNFSimMolecularConfigurations}, D25;
 * docs/api-v2-nonspatial-results-design.md §3.3): every species with its count, in the file's order. A pattern the
 * file lists twice appears once, with its last count, as RPC answers it.
 */
@Schema(description = "The species of an NFSim run at its end, in the order the run listed them.")
public record NfsimSpecies(
        @Schema(required = true, description = "Opaque version of this list; changes whenever it does. Also sent as "
                + "the response's ETag.", example = "51be0f9a2c7d4e18")
        String speciesVersion,
        @Schema(required = true, description = "The species with their counts.")
        List<NfsimSpeciesCount> species) {
}
