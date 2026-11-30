package org.vcell.api.mapping.simulations;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.RunRequestKind;
import org.vcell.api.dto.simulations.RunRequestState;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.mapping.problem.ProblemMapper;

/**
 * Maps a stored run request (a row of {@code vc_simrunrequest}, docs/sched-run-request-proposal.md §3.1) to the
 * wire, {@link SimulationRunRequest} (docs/api-v2-run-control-design.md §2.2, #1 and #12). Server side only: the
 * desktop reads the record itself.
 *
 * <p>The table and the wire differ in one place. The table stores a start that a stop overtook while it was
 * pending as {@code REJECTED} with problem {@value #STORED_CANCELLED} (proposal §3.8). On the wire it is its own
 * state, {@link RunRequestState#CANCELLED}, with no problem: it never ran, and nothing went wrong.
 *
 * <p>The stored values are taken as the strings the table holds, so this module needs no dependency on the
 * server's table classes.
 */
public final class RunRequestMapper {

    /** The stored problem slug of a start that a stop cancelled while it was pending. */
    public static final String STORED_CANCELLED = "cancelled";

    private RunRequestMapper() {
    }

    /**
     * Domain to wire.
     *
     * @param requestId    the request
     * @param simulationId the simulation
     * @param storedKind   {@code START} or {@code STOP}
     * @param storedState  {@code PENDING}, {@code ACCEPTED} or {@code REJECTED}
     * @param runId        for a STOP the run to stop; for an accepted START the run it created; otherwise null
     * @param problemSlug  for a rejection, the stored problem slug; otherwise null
     * @param detail       the stored human-readable reason, or null. Put on the wire only in the problem of a
     *                     rejection of a catalogued type other than {@code internal-error}, whose stored reasons are
     *                     the scheduler's own and are not written for users (style §9.1)
     * @param requestedAt  when the request was recorded
     * @param processedAt  when it was decided; null while pending
     * @param instance     the request's own path, the {@code instance} of a rejection's problem
     * @throws IllegalArgumentException for a kind or state this server does not know (a row from a newer writer)
     */
    public static SimulationRunRequest toDto(String requestId, String simulationId, String storedKind,
                                             String storedState, Integer runId, String problemSlug, String detail,
                                             Instant requestedAt, Instant processedAt, String instance) {
        RunRequestKind kind = switch (String.valueOf(storedKind)) {
            case "START" -> RunRequestKind.START;
            case "STOP" -> RunRequestKind.STOP;
            default -> throw new IllegalArgumentException("unknown stored run request kind " + storedKind);
        };
        RunRequestState state;
        Problem problem = null;
        switch (String.valueOf(storedState)) {
            case "PENDING" -> state = RunRequestState.PENDING;
            case "ACCEPTED" -> state = RunRequestState.ACCEPTED;
            case "REJECTED" -> {
                if (STORED_CANCELLED.equals(problemSlug)) {
                    state = RunRequestState.CANCELLED;
                } else {
                    state = RunRequestState.REJECTED;
                    problem = rejection(problemSlug, detail, instance);
                }
            }
            default -> throw new IllegalArgumentException("unknown stored run request state " + storedState);
        }
        return new SimulationRunRequest(requestId, simulationId, kind, state,
                runId == null ? null : Integer.toString(runId), problem, toDto(requestedAt), toDto(processedAt));
    }

    /**
     * The problem of a rejection: its catalogued type, or {@code internal-error} for a slug the catalogue does not
     * have (a missing slug, or one a newer scheduler writes).
     */
    static Problem rejection(String problemSlug, String detail, String instance) {
        ProblemType type = problemSlug == null ? ProblemType.UNKNOWN : ProblemType.fromType(ProblemType.TYPE_PREFIX + problemSlug);
        if (type == ProblemType.UNKNOWN) {
            type = ProblemType.INTERNAL_ERROR;
        }
        String shown = type == ProblemType.INTERNAL_ERROR ? null : detail;
        return ProblemMapper.problem(type, shown, instance, null, null);
    }

    private static OffsetDateTime toDto(Instant time) {
        return time == null ? null : time.atOffset(ZoneOffset.UTC);
    }
}
