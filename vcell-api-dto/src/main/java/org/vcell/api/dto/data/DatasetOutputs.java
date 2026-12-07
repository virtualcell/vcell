package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Which outputs of a dataset exist besides its variables (docs/api-v2-dataset-metadata-design.md §2.2, DM-6;
 * docs/api-v2-nonspatial-results-design.md §3.4). Their content is read elsewhere.
 */
@Schema(description = "Which outputs of the dataset exist besides its variables. Their content is read "
        + "elsewhere.")
public record DatasetOutputs(
        @Schema(required = true, description = "True when particle positions were saved (spatial stochastic "
                + "results).")
        boolean particles,
        @Schema(required = true, description = "True when NFSim molecular configurations were saved (read them at "
                + "…/nfsim-species).")
        boolean nfsimMolecularConfigurations,
        @Schema(required = true, description = "The non-spatial tables the dataset has (read each at "
                + "…/tables/{table}): 'values' for every non-spatial result, and the Langevin batch tables whose "
                + "files exist. Empty for spatial results.")
        List<NonSpatialTableId> tables,
        @Schema(required = true, description = "True when a SpringSaLaD (Langevin) trajectory of the first run was "
                + "saved (read it at …/langevin-trajectory).")
        boolean langevinTrajectory,
        @Schema(required = true, description = "True when the names of the trajectory's sites were saved (read them "
                + "at …/langevin-trajectory/site-ids).")
        boolean langevinSiteIds) {

    /** The outputs of a dataset without non-spatial tables or a Langevin trajectory. */
    public DatasetOutputs(boolean particles, boolean nfsimMolecularConfigurations) {
        this(particles, nfsimMolecularConfigurations, List.of(), false, false);
    }
}
