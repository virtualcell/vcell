package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/fenics-bundle/located-samples/query} (docs/api-v2-3d-viewer-data-design.md §4 B4, §5):
 * lab-frame points to locate in a moving FEniCSx mesh row by row, as the desktop's RPC
 * {@code getFenicsBundleLocatedSamples} asks.
 */
@Schema(description = "Lab-frame points to locate in a moving FEniCSx mesh row by row, with the values of some arrays "
        + "there (desktop transport: the bundle's layout is the solver's, not a stable contract).")
public record FenicsLocatedSamplesQuery(
        @Schema(required = true, description = "The segment's VTU mesh, relative to the bundle.", example = "mesh_cyto.vtu")
        String meshPath,
        @Schema(required = true, description = "The segment's point positions array, relative to the bundle.",
                example = "cyto/coords")
        String coordsPath,
        @Schema(required = true, description = "0 to 16 array paths relative to the bundle, one value per mesh point.",
                example = "[\"cyto/u\"]")
        List<String> arrays,
        @Schema(required = true, description = "x, y, z of each point, flat: 1 to 4,096 points, finite numbers.",
                example = "[0.5, 0.5, 0.0]")
        List<Double> points,
        @Schema(description = "Move a point that falls outside the mesh onto it; false when absent.")
        Boolean snap,
        @Schema(required = true, description = "1 to 1,000 rows of the arrays.", example = "[0, 1]")
        List<Integer> rows) {
}
