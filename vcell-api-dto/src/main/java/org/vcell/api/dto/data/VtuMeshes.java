package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The VTU meshes of one saved time, JSON form of {@code GET …/vtu/meshes} (docs/api-v2-3d-viewer-data-design.md §4
 * V2, §5; the Arrow form carries the same rows and is the desktop's): {@code VtuFileContainer}, one entry per domain in
 * its order. The JSON form carries the files in base64, up to the JSON limit.
 */
@Schema(description = "The VTU meshes of one saved time, one per VTU domain (the files in base64; the Arrow form "
        + "carries them as binary).")
public record VtuMeshes(
        @Schema(required = true, description = "The saved time, an index into the dataset's times.", example = "0")
        int timeIndex,
        @Schema(required = true, description = "Opaque version of these meshes; changes whenever they do. Also sent as "
                + "the response's ETag.", example = "51be0f9a2c7d4e18")
        String meshVersion,
        @Schema(required = true, description = "The meshes, one per domain.")
        List<VtuMesh> meshes) {
}
