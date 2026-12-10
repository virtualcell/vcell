package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * What a line scan's samples were taken on (docs/api-v2-time-series-design.md §3.4): volume elements or regions of a
 * volume selection, or membrane elements or regions of a membrane selection. {@link #UNKNOWN} is what this side reads
 * for a value it does not know (style §2.2 rule 1); the server refuses it.
 */
@Schema(description = "What the samples were taken on: a curve through volume elements ('volume', for volume and "
        + "volume-region variables) or along membrane elements ('membrane', for membrane and membrane-region "
        + "variables).", enumeration = {"volume", "membrane"})
public enum LineScanSelection {

    VOLUME("volume"),
    MEMBRANE("membrane"),
    /** A value this side does not know. Never sent. */
    UNKNOWN("unknown");

    private final String value;

    LineScanSelection(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The selection with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static LineScanSelection fromValue(String value) {
        for (LineScanSelection s : values()) {
            if (s != UNKNOWN && s.value.equals(value)) {
                return s;
            }
        }
        return UNKNOWN;
    }
}
