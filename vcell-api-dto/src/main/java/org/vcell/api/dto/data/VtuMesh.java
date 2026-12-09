package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One VTU domain's mesh file of one saved time (docs/api-v2-3d-viewer-data-design.md §5): {@code VtuFileContainer.VtuMesh}. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The VTU mesh file of one domain at one saved time.")
public record VtuMesh(
        @Schema(description = "The VTU domain.", example = "subdomain1")
        String domain,
        @Schema(required = true, description = "The saved time, in seconds.", example = "0.0")
        double time,
        @Schema(required = true, description = "The VTU file's bytes, unchanged (base64 in JSON).")
        byte[] content) {
}
