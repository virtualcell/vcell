package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/time-series/query} (docs/api-v2-time-series-design.md §3.2): RPC D16 without statistics.
 * One series per variable, each with its own points (TS-3), all in one request, answered in order.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Asks for the values of one or more variables at given points over a window of saved times.")
public record TimeSeriesQuery(
        @Schema(required = true, description = "The mesh the points' element indexes refer to, as info.meshes lists it.",
                example = "0")
        String meshId,
        @Schema(required = true, description = "The saved times to read.")
        TimeWindow window,
        @Schema(required = true, description = "The series (1 to 64), each a variable and its points; answered in "
                + "this order.")
        List<TimeSeriesRequest> series,
        @Schema(description = "Functions defined for this request (at most 50), which a series may name as its "
                + "variable; absent or empty for none.")
        List<FunctionDefinition> functions) {
}
