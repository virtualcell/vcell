package org.vcell.api.dto.data;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Which outputs of a dataset exist besides its variables (docs/api-v2-dataset-metadata-design.md §2.2, DM-6).
 * Their content is read elsewhere.
 */
@Schema(description = "Which outputs of the dataset exist besides its variables. Their content is read "
        + "elsewhere.")
public record DatasetOutputs(
        @Schema(required = true, description = "True when particle positions were saved (spatial stochastic "
                + "results).")
        boolean particles,
        @Schema(required = true, description = "True when NFSim molecular configurations were saved.")
        boolean nfsimMolecularConfigurations) {
}
