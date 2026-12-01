package org.vcell.api.dto.problem;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One invalid field of a request that failed validation (docs/api-style-guide.md §9.1, {@code errors[]}). */
@Schema(description = "One invalid field of a request that failed validation.")
public record FieldError(
        @Schema(required = true, description = "Path of the field in the request body, for example "
                + "'preferences[2].value', or the name of a path or query parameter, for example 'simulationId' or "
                + "'limit'.",
                example = "preferences[2].value")
        String field,
        @Schema(required = true, description = "Stable machine-readable reason: 'required', 'too-long', "
                + "'duplicate', 'invalid-id' (a path id not of the id's form), 'invalid-value', 'out-of-range' or "
                + "'invalid-cursor'. Clients branch on this, not on the message; more codes may be added.",
                example = "too-long")
        String code,
        @Schema(description = "Human-readable explanation, safe to show to a user.")
        String message) {

    public static final String REQUIRED = "required";
    public static final String TOO_LONG = "too-long";
    public static final String DUPLICATE = "duplicate";
    /** A path parameter that is not of its id's form (a simulation id that is not a number, ...). */
    public static final String INVALID_ID = "invalid-id";
    /** A value that is not of the parameter's type or not one of its allowed values. */
    public static final String INVALID_VALUE = "invalid-value";
    /** A number or date outside the documented range. */
    public static final String OUT_OF_RANGE = "out-of-range";
    /** A paging cursor this server did not issue, or one that was altered (docs/api-style-guide.md §1.2). */
    public static final String INVALID_CURSOR = "invalid-cursor";
}
