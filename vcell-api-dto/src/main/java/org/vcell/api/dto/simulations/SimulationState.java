package org.vcell.api.dto.simulations;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The state of a simulation's latest run, aggregated over its jobs (docs/api-v2-run-control-design.md §1.2,
 * "Aggregation rule"): the highest job state in the order dispatched &lt; waiting &lt; queued &lt; running &lt;
 * completed &lt; failed &lt; stopped, except that an end state counts as running while another job is still
 * active. {@link #NEVER_RAN} when the simulation has no run. {@link #UNKNOWN} is client side only (§2.2 rule 1).
 */
@Schema(description = "The state of a simulation's latest run, aggregated over its jobs: 'never-ran' when "
        + "there is no run; otherwise the highest job state in the order dispatched < waiting < queued < running "
        + "< completed < failed < stopped, except that an end state (completed, failed, stopped) counts as "
        + "'running' while another job is still active. A client must accept values it does not know.",
        enumeration = {"never-ran", "waiting", "queued", "dispatched", "running", "completed", "stopped", "failed"})
public enum SimulationState {

    NEVER_RAN("never-ran"),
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

    SimulationState(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The state with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static SimulationState fromValue(String value) {
        for (SimulationState s : values()) {
            if (s != UNKNOWN && s.value.equals(value)) {
                return s;
            }
        }
        return UNKNOWN;
    }

    /** True while the run has an active job: waiting, queued, dispatched or running. */
    public boolean isActive() {
        return this == WAITING || this == QUEUED || this == DISPATCHED || this == RUNNING;
    }

    /** True once every job of the run has ended: completed, stopped or failed. */
    public boolean isEnded() {
        return this == COMPLETED || this == STOPPED || this == FAILED;
    }
}
