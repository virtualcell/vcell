package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One membrane region of a mesh: a connected set of membrane elements between two volume regions
 * (docs/api-v2-field-values-mesh-design.md §2.2).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A membrane region: a connected set of membrane elements between two volume regions. The "
        + "membrane elements table gives each element's region.")
public record MembraneRegion(
        @Schema(required = true, description = "The region's index, as the membrane elements table and region "
                + "variables use it.", example = "0")
        int index,
        @Schema(description = "The membrane the region belongs to; null when the results do not name their "
                + "subdomains (results of old VCell versions).", example = "pm")
        String membrane,
        @Schema(required = true, description = "The volume region on the solver's inside of the region.",
                example = "1")
        int insideVolumeRegion,
        @Schema(required = true, description = "The volume region on the solver's outside of the region.",
                example = "0")
        int outsideVolumeRegion,
        @Schema(required = true, description = "The region's area, in square micrometres (micrometres in 2D).",
                example = "88.5")
        double area) {
}
