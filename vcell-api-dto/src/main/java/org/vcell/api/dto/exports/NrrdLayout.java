package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * How an NRRD export splits its output: one file, one per time, or one per variable. {@link #UNKNOWN} is what a client reads for a value added after it was built (style §2.2 rule 1); the server
 * never sends it, and refuses it in a request.
 */
@Schema(description = "How an NRRD export splits its output: one file, one per time, or one per variable. A client must accept values it does not know.",
        enumeration = {"single", "by-time", "by-variable"})
public enum NrrdLayout {

    SINGLE("single"),
    BY_TIME("by-time"),
    BY_VARIABLE("by-variable"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    NrrdLayout(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The constant with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static NrrdLayout fromValue(String value) {
        for (NrrdLayout v : values()) {
            if (v != UNKNOWN && v.value.equals(value)) {
                return v;
            }
        }
        return UNKNOWN;
    }
}
