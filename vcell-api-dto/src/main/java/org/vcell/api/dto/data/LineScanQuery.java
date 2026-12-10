package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/line-scan/query} (docs/api-v2-time-series-design.md §3.4, TS-4): RPC D4 with the drawn
 * curve already sampled by the client on the dataset's mesh: the sampled element indexes along the curve and, for a
 * volume selection, the membrane crossed at each sample.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Asks for the values of one variable at one saved time at the samples of a curve, already "
        + "sampled into element indexes on the dataset's mesh.")
public record LineScanQuery(
        @Schema(required = true, description = "The mesh the samples' element indexes refer to.", example = "0")
        String meshId,
        @Schema(required = true, description = "The saved time, an index into info.times.", minimum = "0",
                example = "3")
        Integer timeIndex,
        @Schema(required = true, description = "The variable, a function stored with the results, or one of the "
                + "query's functions.", example = "Ca_cyt")
        String variable,
        @Schema(required = true, description = "What the curve was sampled on.")
        LineScanSelection selection,
        @Schema(required = true, description = "The samples along the curve, in order; crossings for a volume "
                + "selection only.")
        IndexPoints samples,
        @Schema(description = "Functions defined for this request (at most 50); absent or empty for none.")
        List<FunctionDefinition> functions) {
}
