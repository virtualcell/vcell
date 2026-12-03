package org.vcell.api.dto.simulations;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One job of a simulation run: one point of the parameter scan (docs/api-v2-run-control-design.md §1.2). A
 * run has one job per scan point; trials of a stochastic solver run inside a job and are never jobs.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One job of a simulation run: one point of its parameter scan. A run has one job per "
        + "scan point; the trials of a stochastic solver run inside a job and are not listed.")
public record SimulationJob(
        @Schema(required = true, description = "The simulation.", example = "301234567")
        String simulationId,
        @Schema(required = true, description = "The run this job belongs to, unique within the simulation.",
                example = "3")
        String runId,
        @Schema(required = true, description = "The job's index in the run, from 0: its scan point.", example = "0")
        int jobIndex,
        @Schema(required = true, description = "The job's task id: the run, plus a server retry counter.",
                example = "48")
        String taskId,
        @Schema(required = true, description = "The job's state.")
        JobState state,
        @Schema(description = "The job's latest status message, safe to show to a user.",
                example = "running...")
        String message,
        @Schema(description = "The phase a running solver names ('meshing', 'solving'), when it names one; "
                + "otherwise null.", example = "solving")
        String phase,
        @Schema(description = "Progress of a running job, from 0 to 1; null when not known or not running.",
                example = "0.37")
        Double progress,
        @Schema(description = "The job's estimated total duration in seconds (not the time remaining), from "
                + "solvers that estimate it; null when not known.", example = "86400")
        Integer estimatedDurationSeconds,
        @Schema(description = "When the run was requested.")
        OffsetDateTime submittedAt,
        @Schema(description = "When the job started; null before it starts.")
        OffsetDateTime startedAt,
        @Schema(description = "When the job's status last changed; null before it is dispatched.")
        OffsetDateTime updatedAt,
        @Schema(description = "When the job ended; null while it is active.")
        OffsetDateTime endedAt,
        @Schema(required = true, description = "True once the job has written results that can be read.")
        boolean hasData,
        @Schema(description = "The VCell site that runs the job.", example = "REL")
        String site,
        @Schema(description = "The compute host. Filled only for the simulation's owner and administrators; "
                + "null for everyone else.")
        String computeHost,
        @Schema(description = "The batch scheduler's job id. Filled only for the simulation's owner and "
                + "administrators; null for everyone else.", example = "SLURM:1234567")
        String batchJobId) {
}
