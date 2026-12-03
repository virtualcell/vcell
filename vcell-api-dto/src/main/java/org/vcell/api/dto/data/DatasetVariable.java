package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One variable or function of a dataset (docs/api-v2-dataset-metadata-design.md §2.2). Functions are those
 * stored with the results (DM-4): a client adds functions of its own on its side.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One variable or function of a dataset. The functions are those stored with the results.")
public record DatasetVariable(
        @Schema(required = true, description = "The variable's name, unique within the dataset.", example = "Ca_cyt")
        String name,
        @Schema(required = true, description = "The name to show to a user.", example = "Ca_cyt")
        String displayName,
        @Schema(required = true, description = "Where the variable's values live.")
        VariableKind kind,
        @Schema(description = "The subdomain or membrane the variable is defined on; null when it is defined "
                + "everywhere or the results are not spatial.", example = "cyt")
        String domain,
        @Schema(required = true, description = "True for a function of the stored variables.")
        boolean function,
        @Schema(required = true, description = "True for an internal name that viewers do not show (names "
                + "starting with 'zzz_IF_').")
        boolean hidden,
        @Schema(description = "Functions only: the expression, in VCell's infix syntax.", example = "Ca_cyt * 2.0")
        String expression,
        @Schema(description = "Functions only: where the function came from.")
        FunctionOrigin functionOrigin,
        @Schema(description = "Functions only: the error stored with the function when it could not be "
                + "evaluated; null when there is none.")
        String error) {
}
