package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The statistics of one region of a {@link RegionStatistics}, per saved time read (the time-series plan's P-4, as
 * written; docs/api-v2-time-series-design.md §0 TS-7, §3.3): over the region's elements in the variable's own domain
 * ({@code count} of them; {@code missingCount} outside it are skipped), weighted by element volume (volume variables)
 * or membrane element area (membrane variables). A NaN value makes every statistic of that time NaN, min and max too.
 * The weighted ones are absent for the whole answer when a membrane element's area is undefined.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The statistics of one region at each time read, over the region's elements in the variable's "
        + "own domain, weighted by element volume (volume variables) or membrane element area (membrane variables). A "
        + "NaN value makes the statistics of its time NaN, min and max included. weightedMean, integral and regionSize "
        + "are absent when the mesh lacks an element's area. A region with no element in the domain has min Infinity, "
        + "max -Infinity, mean and weightedMean NaN, sum, integral and regionSize 0.")
public record RegionStatisticsValues(
        @Schema(required = true, description = "The region's variable.", example = "Ca_cyt")
        String variable,
        @Schema(required = true, description = "Where the variable's values live, which says what its indexes number.")
        VariableKind kind,
        @Schema(required = true, description = "The region's elements in the variable's own domain: those counted.",
                example = "120")
        int count,
        @Schema(required = true, description = "The region's elements outside the variable's own domain: skipped.",
                example = "0")
        int missingCount,
        @Schema(description = "The total volume or area of the counted elements (Float64); absent with the weighted "
                + "statistics.")
        @Float64
        Double regionSize,
        @Schema(required = true, description = "Per time read: the smallest value (Float64).")
        @Float64
        List<Double> min,
        @Schema(required = true, description = "Per time read: the largest value (Float64).")
        @Float64
        List<Double> max,
        @Schema(required = true, description = "Per time read: the mean, unweighted (Float64).")
        @Float64
        List<Double> mean,
        @Schema(description = "Per time read: the mean weighted by volume or area (Float64); absent when weights are "
                + "unavailable.")
        @Float64
        List<Double> weightedMean,
        @Schema(required = true, description = "Per time read: the sum of the values (Float64).")
        @Float64
        List<Double> sum,
        @Schema(description = "Per time read: the sum of value times volume or area, about the total amount (Float64); "
                + "absent when weights are unavailable.")
        @Float64
        List<Double> integral) {
}
