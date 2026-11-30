package org.vcell.api.dto.simulations;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * What a {@link SimulationRunRequest} asks for. {@link #UNKNOWN} is what a client reads for a value it does not know
 * (style §2.2 rule 1); the server also sends it for a stored request of a kind this server version does not know
 * (one a newer writer recorded), rather than failing the read.
 */
@Schema(description = "What a run request asks for: start a new run, or stop a run; 'unknown' for a request of a kind "
        + "this server version does not know. A client must accept values it does not know.",
        enumeration = {"start", "stop", "unknown"})
public enum RunRequestKind {

    START("start"),
    STOP("stop"),
    /** A value this client does not know; sent by the server for a stored kind it does not know. */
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
