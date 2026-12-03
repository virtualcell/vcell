package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A function a client defines for one request, not stored with the results (docs/api-v1-plan-timeseries.md §5,
 * P-5; docs/api-v2-field-values-mesh-design.md FM-10). Sent only in {@code POST} query bodies (D-9).
 *
 * <p>{@code domain} and {@code kind} are what the desktop's own functions carry ({@code AnnotatedFunction}'s domain
 * and function type; dataset-metadata design §2.6: "their domain and type are already set by the client"). The server
 * evaluates a function at one value per element of its kind, so the same function with the same kind and domain gives
 * the same values as RPC (field-values design step 7). Added to the time-series plan's sketch, which had only
 * {@code name} and {@code expression}; both are optional.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A function the client defines for this request only: a name and an expression of the "
        + "dataset's variables, functions and t, x, y, z, in VCell's infix syntax.")
public record FunctionDefinition(
        @Schema(required = true, description = "The function's name: letters, digits and underscores, not starting "
                + "with a digit; it must not be a name of the dataset or of another function of the request.",
                example = "Ca_total")
        String name,
        @Schema(required = true, description = "The expression, in VCell's infix syntax.",
                example = "Ca_cyt + Ca_er")
        String expression,
        @Schema(description = "The compartment or membrane the function is defined on, as the mesh names it; values "
                + "outside it are missing. Null (absent) when it is defined everywhere.", example = "cyt")
        String domain,
        @Schema(description = "Where the function has values: one value per volume element, membrane element, "
                + "volume region or membrane region. Null (absent) to let the server infer it from the expression's "
                + "variables (volume when nothing in the expression tells).")
        VariableKind kind) {

    /** A function with no domain whose kind the server infers. */
    public FunctionDefinition(String name, String expression) {
        this(name, expression, null, null);
    }
}
