package org.vcell.api.dto.simulations;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The state of one simulation job (one job index of a run). {@link #UNKNOWN} is what a client reads for a
 * value added after it was built (docs/api-style-guide.md §2.2 rule 1); the server never sends it.
 */
@Schema(description = "The state of one simulation job. A client must accept values it does not know.",
        enumeration = {"waiting", "queued", "dispatched", "running", "completed", "stopped", "failed"})
public enum JobState {

    WAITING("waiting"),
    QUEUED("queued"),
    DISPATCHED("dispatched"),
    RUNNING("running"),
    COMPLETED("completed"),
    STOPPED("stopped"),
    FAILED("failed"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    JobState(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The state with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static JobState fromValue(String value) {
        for (JobState s : values()) {
            if (s != UNKNOWN && s.value.equals(value)) {
                return s;
            }
        }
        return UNKNOWN;
    }

    /** True for a job that has not ended: waiting, queued, dispatched or running. */
    public boolean isActive() {
        return this == WAITING || this == QUEUED || this == DISPATCHED || this == RUNNING;
    }
}
