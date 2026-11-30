package org.vcell.api.dto.simulations;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One simulation job in a job query: the job and the simulation and document it belongs to. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (docs/api-style-guide.md §2.2 rule 2)
@Schema(description = "One simulation job in a job query, with the simulation and document it belongs to.")
public record SimulationJobSummary(
        @Schema(required = true, description = "The simulation.", example = "301234567")
        String simulationId,
        @Schema(description = "The simulation's name.")
        String simulationName,
        @Schema(required = true, description = "The run this job belongs to.", example = "3")
        String runId,
        @Schema(required = true, description = "The job's index in the run, from 0.", example = "0")
        int jobIndex,
        @Schema(required = true, description = "The job's task id.", example = "48")
        String taskId,
        @Schema(required = true, description = "The job's state.")
        JobState state,
        @Schema(description = "The job's latest status message, safe to show to a user.")
        String message,
        @Schema(description = "The solver, by the name VCell shows for it.", example = "Combined Stiff Solver (IDA/CVODE)")
        String solver,
        @Schema(description = "When the run was requested.")
        OffsetDateTime submittedAt,
        @Schema(required = true, description = "True once the job has written results that can be read.")
        boolean hasData,
        @Schema(description = "The VCell site that runs the job.", example = "REL")
        String site,
        @Schema(description = "The latest document that links the simulation; null when none does.")
        DocumentLink document,
        @Schema(description = "The simulation owner's user name. Filled only in the administrators' query.")
        String ownerName) {
}
