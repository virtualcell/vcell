package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * How an image is mirrored before it is written: not at all, or onto the left, top, right or bottom. {@link #UNKNOWN} is what a client reads for a value added after it was built (style §2.2 rule 1); the server
 * never sends it, and refuses it in a request.
 */
@Schema(description = "How an image is mirrored before it is written: not at all, or onto the left, top, right or bottom. A client must accept values it does not know.",
        enumeration = {"none", "left", "top", "right", "bottom"})
public enum ExportMirroring {

    NONE("none"),
    LEFT("left"),
    TOP("top"),
    RIGHT("right"),
    BOTTOM("bottom"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    ExportMirroring(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The constant with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static ExportMirroring fromValue(String value) {
        for (ExportMirroring v : values()) {
            if (v != UNKNOWN && v.value.equals(value)) {
                return v;
            }
        }
        return UNKNOWN;
    }
}
