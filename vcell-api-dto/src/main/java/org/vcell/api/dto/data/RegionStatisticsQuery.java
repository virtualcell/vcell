package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/region-statistics/query} (docs/api-v2-time-series-design.md §3.3): RPC D16 with space
 * statistics. One region per variable (TS-3), all in one request, answered in order.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Asks for statistics over regions of one or more variables, per saved time of a window.")
public record RegionStatisticsQuery(
        @Schema(required = true, description = "The mesh the regions' element indexes refer to, as info.meshes lists "
                + "it.", example = "0")
        String meshId,
        @Schema(required = true, description = "The saved times to read.")
        TimeWindow window,
        @Schema(required = true, description = "The regions (1 to 64), each a variable and its elements; answered in "
                + "this order.")
        List<RegionStatisticsRequest> regions,
        @Schema(description = "Functions defined for this request (at most 50), which a region may name as its "
                + "variable; absent or empty for none.")
        List<FunctionDefinition> functions) {
}
