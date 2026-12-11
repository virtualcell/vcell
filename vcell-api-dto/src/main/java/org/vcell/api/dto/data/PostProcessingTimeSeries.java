package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The answer of {@code POST …/post-processing/time-series/query}, JSON form (§5.1 P3, §5.2; the Arrow form carries the
 * same data): the post-processing times read, and one column per (variable, pixel index) of the query, in its order.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Post-processing image values at pixels over post-processing times: the times read and one "
        + "column per variable and pixel index of the query, variables in its order and each variable's indices in "
        + "theirs.")
public record PostProcessingTimeSeries(
        @Schema(required = true, description = "The post-processing times read, indexes into …/post-processing's times.")
        List<Integer> timeIndexes,
        @Schema(required = true, description = "Those times themselves, in seconds (Float64).")
        @Float64
        List<Double> times,
        @Schema(required = true, description = "One column per variable and pixel index, in the query's order.")
        List<PostProcessingTimeSeriesColumn> columns) {
}
