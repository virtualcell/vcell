package org.vcell.api.dto.simulations;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Where a {@link SimulationRunRequest} stands. Sched carries a request out in its next dispatch pass
 * (docs/sched-run-request-proposal.md §3.2): until then it is {@link #PENDING}; then {@link #ACCEPTED} or
 * {@link #REJECTED} (with a problem). A start that a stop of the same simulation overtook while it was still
 * pending is {@link #CANCELLED}: it never ran, and nothing went wrong (proposal §3.8).
 * {@link #UNKNOWN} is client side only (style §2.2 rule 1).
 */
@Schema(description = "Where a run request stands: 'pending' until the server carries it out (within a few "
        + "seconds); then 'accepted', 'rejected' (with a problem saying why) or, for a start that a stop overtook "
        + "while it was pending, 'cancelled'. A client must accept values it does not know.",
        enumeration = {"pending", "accepted", "rejected", "cancelled"})
public enum RunRequestState {

    PENDING("pending"),
    ACCEPTED("accepted"),
    REJECTED("rejected"),
    CANCELLED("cancelled"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    RunRequestState(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The state with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static RunRequestState fromValue(String value) {
        for (RunRequestState s : values()) {
            if (s != UNKNOWN && s.value.equals(value)) {
                return s;
            }
        }
        return UNKNOWN;
    }
}
