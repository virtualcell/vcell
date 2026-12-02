package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One volume region of a mesh: a connected set of volume elements of one compartment subdomain
 * (docs/api-v2-field-values-mesh-design.md §2.2).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A volume region: a connected set of volume elements in one compartment subdomain. The "
        + "volume elements table gives each element's region.")
public record VolumeRegion(
        @Schema(required = true, description = "The region's index, as the volume elements table and region "
                + "variables use it.", example = "0")
        int index,
        @Schema(description = "The compartment subdomain the region belongs to; null when the results do not "
                + "name their subdomains (results of old VCell versions).", example = "cyt")
        String subdomain,
        @Schema(required = true, description = "The region's volume, in cubic micrometres (square micrometres in "
                + "2D).", example = "1250.0")
        double volume,
        @Schema(required = true, description = "The compartment subdomain's handle: the number VCell's math "
                + "gives it, also in the mesh's subdomains.", example = "1")
        int subdomainHandle) {
}
