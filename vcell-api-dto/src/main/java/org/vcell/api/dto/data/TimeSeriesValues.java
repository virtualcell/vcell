package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The values of one series of a {@link TimeSeries} (docs/api-v2-time-series-design.md §3.2): point-major, the values of
 * point {@code p} at the answer's time {@code t} at {@code values[p * times + t]} (RPC's {@code values[var][1 + p][t]}).
 * As stored: NaN included, nothing missing.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The values of one series: for each point in the query's order, its values at each time read "
        + "(point-major: the value of point p at the answer's t-th time is values[p * times.length + t]). NaN and "
        + "infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".")
public record TimeSeriesValues(
        @Schema(required = true, description = "The series' variable.", example = "Ca_cyt")
        String variable,
        @Schema(required = true, description = "Where the variable's values live, which says what its indexes number.")
        VariableKind kind,
        @Schema(required = true, description = "The number of points.", example = "2")
        int pointCount,
        @Schema(required = true, description = "pointCount times the number of times read values (Float64), point-major.")
        @Float64
        List<Double> values) {
}
