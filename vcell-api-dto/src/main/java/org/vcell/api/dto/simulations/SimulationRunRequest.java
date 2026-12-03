package org.vcell.api.dto.simulations;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.problem.Problem;

/**
 * A request to start or stop a run, which sched carries out in its next dispatch pass
 * (docs/api-v2-run-control-design.md §2.1 #1 and #12, §4.3; docs/sched-run-request-proposal.md).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A request to start or stop a simulation run. The server carries it out within a few "
        + "seconds; read it again until it is no longer 'pending'.")
public record SimulationRunRequest(
        @Schema(required = true, description = "The request.", example = "401234567")
        String requestId,
        @Schema(required = true, description = "The simulation named in the request.", example = "301234567")
        String simulationId,
        @Schema(required = true, description = "The simulation the request was recorded on, which holds the runs: "
                + "the named simulation (always, for a start), or the parent it was saved as equivalent to (its "
                + "parentSimRef) when both have the same owner and the named simulation has never been started.",
                example = "301234500")
        String dataSimulationId,
        @Schema(required = true, description = "Start or stop.")
        RunRequestKind kind,
        @Schema(required = true, description = "Where the request stands.")
        RunRequestState state,
        @Schema(description = "For an accepted start, the run it created; for a stop, the run to stop. "
                + "Otherwise null.", example = "3")
        String runId,
        @Schema(description = "Why the request was rejected ('simulation-running', 'too-many-jobs', "
                + "'wrong-site', 'not-found', ...); null unless the state is 'rejected'.")
        Problem problem,
        @Schema(description = "When the request was recorded.")
        OffsetDateTime requestedAt,
        @Schema(description = "When the server carried it out; null while it is pending.")
        OffsetDateTime processedAt) {
}
