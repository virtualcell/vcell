package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/post-processing/time-series/query} (§5.1 P3, §5.2): post-processing image variables, pixel
 * indices per variable, and a window of post-processing times by index.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Image variables of the post-processing results, the pixel indices to read of each (x fastest, "
        + "then y, then z), and the post-processing times to read: indexes into …/post-processing's times, from "
        + "fromTimeIndex to toTimeIndex inclusive, every step-th one.")
public record PostProcessingTimeSeriesQuery(
        @Schema(required = true, description = "The image variables, 1 to 16.", example = "[\"fluor\"]")
        List<String> variables,
        @Schema(required = true, description = "The pixel indices of each variable, one list per variable in its order; "
                + "at most 65,536 indices in all.", example = "[[0, 2520]]")
        List<List<Integer>> indices,
        @Schema(required = true, description = "The first post-processing time, an index into …/post-processing's times.",
                minimum = "0", example = "0")
        Integer fromTimeIndex,
        @Schema(required = true, description = "The last post-processing time that may be read, inclusive, at or after "
                + "fromTimeIndex.", minimum = "0", example = "2")
        Integer toTimeIndex,
        @Schema(description = "Read every step-th post-processing time from fromTimeIndex; 1 (the default) for all.",
                minimum = "1", example = "1")
        Integer step) {
}
