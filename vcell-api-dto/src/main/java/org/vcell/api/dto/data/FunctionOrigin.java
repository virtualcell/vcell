package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Where a function stored with a dataset's results came from (docs/api-v2-dataset-metadata-design.md §2.2, §2.6).
 * {@link #UNKNOWN} is what a client reads for a value added after it was built (docs/api-style-guide.md §2.2
 * rule 1); the server never sends it.
 */
@Schema(description = "Where the function came from: 'predefined' (generated from the model's math), "
        + "'legacy-user-defined' (a user function of an old VCell version, stored with the first job's results), "
        + "'output-function' (an output function of the simulation's application), or 'post-processing'. A "
        + "client must accept values it does not know.",
        enumeration = {"predefined", "legacy-user-defined", "output-function", "post-processing"})
public enum FunctionOrigin {

    PREDEFINED("predefined"),
    LEGACY_USER_DEFINED("legacy-user-defined"),
    OUTPUT_FUNCTION("output-function"),
    POST_PROCESSING("post-processing"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    FunctionOrigin(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The origin with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static FunctionOrigin fromValue(String value) {
        for (FunctionOrigin o : values()) {
            if (o != UNKNOWN && o.value.equals(value)) {
                return o;
            }
        }
        return UNKNOWN;
    }
}
