package org.vcell.api.dto.events;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The state an export job reports in an {@link ExportJobEvent}. {@link #UNKNOWN} is client side only. */
@Schema(description = "The state of an export job. A client must accept values it does not know.",
        enumeration = {"started", "assembling", "progress", "completed", "failed"})
public enum ExportJobState {

    STARTED("started"),
    ASSEMBLING("assembling"),
    PROGRESS("progress"),
    COMPLETED("completed"),
    FAILED("failed"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    ExportJobState(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The state with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static ExportJobState fromValue(String value) {
        for (ExportJobState s : values()) {
            if (s != UNKNOWN && s.value.equals(value)) {
                return s;
            }
        }
        return UNKNOWN;
    }
}
