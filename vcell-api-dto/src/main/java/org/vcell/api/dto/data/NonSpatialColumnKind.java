package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Whether a column of a non-spatial table carries stored values or is a function of the data columns
 * (docs/api-v2-nonspatial-results-design.md §3.1, NS-1). {@link #UNKNOWN} is what a client reads for a value added
 * after it was built; the server never sends it.
 */
@Schema(description = "'data': a column of stored values; 'function': a function of the data columns, sent as its "
        + "expression only, which the client evaluates row by row. A client must accept values it does not know.",
        enumeration = {"data", "function"})
public enum NonSpatialColumnKind {

    DATA("data"),
    FUNCTION("function"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    NonSpatialColumnKind(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The kind with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static NonSpatialColumnKind fromValue(String value) {
        for (NonSpatialColumnKind k : values()) {
            if (k != UNKNOWN && k.value.equals(value)) {
                return k;
            }
        }
        return UNKNOWN;
    }
}
