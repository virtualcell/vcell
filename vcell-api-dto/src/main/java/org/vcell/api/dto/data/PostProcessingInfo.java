package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The catalogue of a job's post-processing results (docs/api-v2-exports-postprocessing-design.md §5.1 P1, §5.2; RPC D18
 * {@code DataProcessingOutputInfoOP}): the post-processing times, every statistic channel with its values at each of
 * those times, and every image variable's grid. The values of an image are read at
 * {@code …/post-processing/images/{variable}}, by an index into {@link #times}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The post-processing results of a job: the post-processing times, each statistic with its value "
        + "at every one of them, and each image variable's grid. Read an image's values at "
        + "…/post-processing/images/{variable}?timeIndex= (an index into these times, which can differ from info.times).")
public record PostProcessingInfo(
        @Schema(required = true, description = "Opaque version of the post-processing results; changes whenever they "
                + "do. Also sent as the response's ETag.", example = "51be0f9a2c7d4e18")
        String postProcessingVersion,
        @Schema(required = true, description = "The post-processing times, in seconds (Float64), in the order stored.")
        @Float64
        List<Double> times,
        @Schema(required = true, description = "The statistic channels, in the order stored.")
        List<PostProcessingStatistic> statistics,
        @Schema(required = true, description = "The image variables, in the order stored.")
        List<PostProcessingImage> images) {
}
