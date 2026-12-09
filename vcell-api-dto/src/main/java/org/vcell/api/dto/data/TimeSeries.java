package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The answer of {@code POST …/time-series/query}, JSON form (docs/api-v2-time-series-design.md §3.2; the Arrow form
 * carries the same data): the saved times read and, per series in the query's order, its values.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Time series: the saved times read and, per series of the query, in its order, the values at "
        + "its points.")
public record TimeSeries(
        @Schema(required = true, description = "The mesh the points refer to.", example = "0")
        String meshId,
        @Schema(required = true, description = "The saved times read, indexes into info.times.")
        List<Integer> timeIndexes,
        @Schema(required = true, description = "Those saved times themselves, in seconds (Float64).")
        @Float64
        List<Double> times,
        @Schema(required = true, description = "One per series of the query, in its order.")
        List<TimeSeriesValues> series) {
}
