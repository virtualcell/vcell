package org.vcell.api.dto.data;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A function a client defines for one request, not stored with the results (docs/api-v1-plan-timeseries.md §5,
 * P-5; docs/api-v2-field-values-mesh-design.md FM-10). Sent only in {@code POST} query bodies (D-9).
 */
@Schema(description = "A function the client defines for this request only: a name and an expression of the "
        + "dataset's variables, functions and t, in VCell's infix syntax.")
public record FunctionDefinition(
        @Schema(required = true, description = "The function's name; it must not be a name of the dataset.",
                example = "Ca_total")
        String name,
        @Schema(required = true, description = "The expression, in VCell's infix syntax.",
                example = "Ca_cyt + Ca_er")
        String expression) {
}
