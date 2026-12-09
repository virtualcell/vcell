package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One answered path of {@code POST …/fenics-bundle/files/query} (docs/api-v2-3d-viewer-data-design.md §5). */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One file of a FEniCSx results bundle: absent (no content) when the bundle has no such file yet.")
public record FenicsBundleFile(
        @Schema(required = true, description = "The path asked for, relative to the bundle.", example = "cyto/u/3.0")
        String path,
        @Schema(description = "The file's bytes (base64 in JSON); absent when the bundle has no such file (yet).")
        byte[] content) {
}
