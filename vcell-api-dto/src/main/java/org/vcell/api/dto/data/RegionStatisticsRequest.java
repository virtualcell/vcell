package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One region of a {@link RegionStatisticsQuery}: a variable and its elements (docs/api-v2-time-series-design.md §3.3). */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One region: a variable, stored function or function of the query, and its elements.")
public record RegionStatisticsRequest(
        @Schema(required = true, description = "The variable, a function stored with the results, or one of the "
                + "query's functions.", example = "Ca_cyt")
        String variable,
        @Schema(required = true, description = "The elements the statistics are computed over.")
        RegionSpec region) {
}
