package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The values of one post-processing image variable at one post-processing time, JSON form (§5.1 P2; the Arrow form
 * carries the same data): every pixel of its grid, x fastest, then y, then z. Never missing.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The values of a post-processing image at one post-processing time: one per pixel of its grid, "
        + "x fastest, then y, then z (see the image's sizes in …/post-processing). NaN and infinities are the strings "
        + "\"NaN\", \"Infinity\", \"-Infinity\".")
public record PostProcessingImageValues(
        @Schema(required = true, description = "The image variable's name.", example = "fluor")
        String variable,
        @Schema(required = true, description = "The post-processing time, an index into …/post-processing's times.",
                example = "2")
        int timeIndex,
        @Schema(required = true, description = "The post-processing time itself, in seconds.", example = "0.2")
        double time,
        @Schema(required = true, description = "Opaque version of these values; changes whenever they do. Also sent as "
                + "the response's ETag.", example = "51be0f9a2c7d4e18")
        String valuesVersion,
        @Schema(required = true, description = "The values (Float64).")
        @Float64
        List<Double> values) {
}
