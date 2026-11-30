package org.vcell.api.dto.simulations;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** What a {@link SimulationRunRequest} asks for. {@link #UNKNOWN} is client side only (style §2.2 rule 1). */
@Schema(description = "What a run request asks for: start a new run, or stop a run. A client must accept "
        + "values it does not know.", enumeration = {"start", "stop"})
public enum RunRequestKind {

    START("start"),
    STOP("stop"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    RunRequestKind(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The kind with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static RunRequestKind fromValue(String value) {
        for (RunRequestKind k : values()) {
            if (k != UNKNOWN && k.value.equals(value)) {
                return k;
            }
        }
        return UNKNOWN;
    }
}
