package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The answer of {@code POST …/line-scan/query} (docs/api-v2-time-series-design.md §3.4): one value per sample, in the
 * query's order. The distances along the curve are the client's, from its own sampling.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The values of a line scan: one per sample of the query, in its order. NaN and infinities are "
        + "the strings \"NaN\", \"Infinity\", \"-Infinity\".")
public record LineScan(
        @Schema(required = true, description = "The variable.", example = "Ca_cyt")
        String variable,
        @Schema(required = true, description = "Where the variable's values live.")
        VariableKind kind,
        @Schema(required = true, description = "The saved time read, an index into info.times.", example = "3")
        int timeIndex,
        @Schema(required = true, description = "That saved time itself, in seconds.", example = "0.3")
        double time,
        @Schema(required = true, description = "One value per sample (Float64).")
        @Float64
        List<Double> values) {
}
