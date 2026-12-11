package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One image variable of a job's post-processing results: its grid of {@code sizeX × sizeY × sizeZ} pixels and where it
 * lies (§5.2). Its values at a post-processing time are x-fastest, then y, then z.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One image variable of the post-processing results: its grid (sizeX by sizeY by sizeZ pixels; "
        + "values x fastest, then y, then z) and its origin and extent in micrometres.")
public record PostProcessingImage(
        @Schema(required = true, description = "The image variable's name.", example = "fluor")
        String name,
        @Schema(required = true, description = "Pixels along x.", minimum = "1", example = "71")
        int sizeX,
        @Schema(required = true, description = "Pixels along y.", minimum = "1", example = "71")
        int sizeY,
        @Schema(required = true, description = "Pixels along z.", minimum = "1", example = "1")
        int sizeZ,
        @Schema(required = true, description = "The origin along x.")
        double originX,
        @Schema(required = true, description = "The origin along y.")
        double originY,
        @Schema(required = true, description = "The origin along z.")
        double originZ,
        @Schema(required = true, description = "The extent along x.")
        double extentX,
        @Schema(required = true, description = "The extent along y.")
        double extentY,
        @Schema(required = true, description = "The extent along z.")
        double extentZ) {
}
