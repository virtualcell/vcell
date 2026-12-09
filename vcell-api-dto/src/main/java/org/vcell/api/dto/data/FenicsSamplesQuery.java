package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/fenics-bundle/samples/query} (docs/api-v2-3d-viewer-data-design.md §4 B3, §5): some values
 * of some arrays of a FEniCSx results bundle, as the desktop's RPC {@code getFenicsBundleSamples} asks for them.
 */
@Schema(description = "Some values of some arrays of a FEniCSx results bundle: for each array, at each row, the values "
        + "at the indices (desktop transport: the bundle's layout is the solver's, not a stable contract).")
public record FenicsSamplesQuery(
        @Schema(required = true, description = "1 to 16 array paths relative to the bundle, all with the same row "
                + "length.", example = "[\"cyto/u\"]")
        List<String> arrays,
        @Schema(required = true, description = "1 to 65,536 indices within a row, strictly increasing.",
                example = "[0, 5, 9]")
        List<Integer> indices,
        @Schema(required = true, description = "1 to 1,000 rows of the arrays.", example = "[0, 1, 2]")
        List<Integer> rows) {
}
