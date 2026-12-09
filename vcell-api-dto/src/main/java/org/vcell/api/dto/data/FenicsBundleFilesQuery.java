package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/fenics-bundle/files/query} (docs/api-v2-3d-viewer-data-design.md §4 B2, §5): files of a
 * FEniCSx results bundle, by their paths relative to the bundle.
 */
@Schema(description = "Files of a FEniCSx results bundle, by their paths relative to the bundle (desktop transport: the "
        + "bundle's layout is the solver's, not a stable contract).")
public record FenicsBundleFilesQuery(
        @Schema(required = true, description = "1 to 256 paths relative to the bundle, such as 'cyto/u/3.0' or "
                + "'.zattrs'.", example = "[\".zattrs\", \"mesh_cyto.vtu\"]")
        List<String> paths) {
}
