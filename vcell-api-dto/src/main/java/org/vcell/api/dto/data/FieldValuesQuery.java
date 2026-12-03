package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of {@code POST …/field-values/query}: one variable at one time, which may be one of the client's own
 * functions (docs/api-v2-field-values-mesh-design.md §2.2, FM-10).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Asks for the values of one variable at one saved time, where the variable may be one of "
        + "the functions defined in the body.")
public record FieldValuesQuery(
        @Schema(required = true, description = "The variable: a name of the dataset or of a function in "
                + "functions.", example = "Ca_total")
        String variable,
        @Schema(required = true, description = "The saved time, an index into the dataset's times, from 0.",
                minimum = "0", example = "3")
        Integer timeIndex,
        @Schema(description = "Only this subdomain's elements; null (absent) for the whole mesh.", example = "cyt")
        String subdomain,
        @Schema(description = "Functions defined for this request (at most 50); absent or empty for none.")
        List<FunctionDefinition> functions) {
}
