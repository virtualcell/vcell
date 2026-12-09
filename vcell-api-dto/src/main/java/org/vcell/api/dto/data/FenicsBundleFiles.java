package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * JSON form of {@code POST …/fenics-bundle/files/query} (docs/api-v2-3d-viewer-data-design.md §4 B2, §5; the Arrow
 * form carries the same rows and is the desktop's): the files of a prefix of the paths asked for, in request order.
 */
@Schema(description = "Files of a FEniCSx results bundle, for a prefix of the paths asked for, in request order (ask "
        + "again for the rest).")
public record FenicsBundleFiles(
        @Schema(required = true, description = "One entry per answered path.")
        List<FenicsBundleFile> files) {
}
