package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * How a CSV export lays out its rows: one block per variable with time and value columns, or (for selections, one job) one row per time with a column per simulation and variable. {@link #UNKNOWN} is what a client reads for a value added after it was built (style §2.2 rule 1); the server
 * never sends it, and refuses it in a request.
 */
@Schema(description = "How a CSV export lays out its rows: one block per variable with time and value columns, or (for selections, one job) one row per time with a column per simulation and variable. A client must accept values it does not know.",
        enumeration = {"var-time-val", "time-sim-var"})
public enum CsvLayout {

    VAR_TIME_VAL("var-time-val"),
    TIME_SIM_VAR("time-sim-var"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    CsvLayout(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The constant with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static CsvLayout fromValue(String value) {
        for (CsvLayout v : values()) {
            if (v != UNKNOWN && v.value.equals(value)) {
                return v;
            }
        }
        return UNKNOWN;
    }
}
