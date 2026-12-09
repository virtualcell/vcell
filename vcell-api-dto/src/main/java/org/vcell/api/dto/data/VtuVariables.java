package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The variables of a dataset's VTU meshes (Chombo and moving boundary results), JSON form of
 * {@code GET …/vtu/variables} (docs/api-v2-3d-viewer-data-design.md §4 V1, §5), in the order the results list them.
 */
@Schema(description = "The variables of a job's VTU meshes (Chombo and moving boundary results), in the order the "
        + "results list them.")
public record VtuVariables(
        @Schema(required = true, description = "Opaque version of these results; changes whenever they do. Also sent "
                + "as the response's ETag.", example = "51be0f9a2c7d4e18")
        String resultsVersion,
        @Schema(required = true, description = "The variables.")
        List<VtuVariable> variables) {
}
