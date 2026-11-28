package org.vcell.api.dto.problem;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One invalid field of a request that failed validation (docs/api-style-guide.md §9.1, {@code errors[]}). */
@Schema(description = "One invalid field of a request that failed validation.")
public record FieldError(
        @Schema(required = true, description = "Path of the field in the request body, for example "
                + "'preferences[2].value'.", example = "preferences[2].value")
        String field,
        @Schema(required = true, description = "Stable machine-readable reason: 'required', 'too-long' or "
                + "'duplicate'. Clients branch on this, not on the message.", example = "too-long")
        String code,
        @Schema(description = "Human-readable explanation, safe to show to a user.")
        String message) {

    public static final String REQUIRED = "required";
    public static final String TOO_LONG = "too-long";
    public static final String DUPLICATE = "duplicate";
}
