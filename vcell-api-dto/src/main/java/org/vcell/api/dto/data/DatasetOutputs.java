package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Which outputs of a dataset exist besides its variables (docs/api-v2-dataset-metadata-design.md §2.2, DM-6;
 * docs/api-v2-nonspatial-results-design.md §3.4; docs/api-v2-3d-viewer-data-design.md §7 for {@code vtu};
 * docs/api-v2-exports-postprocessing-design.md §5.1 for {@code postProcessing}). Their content
 * is read elsewhere.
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
        boolean langevinSiteIds,
        @Schema(required = true, description = "True when the dataset has VTU meshes (read them at …/vtu/variables, "
                + "…/vtu/meshes and …/vtu/field-values): Chombo results saved in Chombo's format, and moving boundary "
                + "results. False for every other result, including Chombo results saved only in VCell's format.")
        boolean vtu,
        @Schema(required = true, description = "True when the run saved post-processing results (statistics and images "
                + "of a data-processing step; read them at …/post-processing).")
        boolean postProcessing) {

    /** The outputs of a dataset without non-spatial tables, a Langevin trajectory, VTU meshes or post-processing results. */
    public DatasetOutputs(boolean particles, boolean nfsimMolecularConfigurations) {
        this(particles, nfsimMolecularConfigurations, List.of(), false, false, false, false);
    }

    /** The outputs of a dataset without post-processing results. */
    public DatasetOutputs(boolean particles, boolean nfsimMolecularConfigurations, List<NonSpatialTableId> tables,
                          boolean langevinTrajectory, boolean langevinSiteIds, boolean vtu) {
        this(particles, nfsimMolecularConfigurations, tables, langevinTrajectory, langevinSiteIds, vtu, false);
    }
}
