package org.vcell.api.dto.simulations;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One start of a simulation: the jobs one start request created, one per scan point
 * (docs/api-v2-run-control-design.md §2.1, "A run").
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One run of a simulation: the jobs one start created, one per point of its parameter "
        + "scan.")
public record SimulationRun(
        @Schema(required = true, description = "The simulation, as the request names it or the document links it.", example = "301234567")
        String simulationId,
        @Schema(required = true, description = "The simulation that holds the runs and results: the named "
                + "simulation, or, while the named simulation has never been started, the parent it was saved as "
                + "equivalent to (its parentSimRef) when both have the same owner. Read the results with this id.",
                example = "301234500")
        String dataSimulationId,
        @Schema(required = true, description = "The run, unique within the simulation.", example = "3")
        String runId,
        @Schema(required = true, description = "The simulation's owner, who started the run.", example = "4567")
        String ownerId,
        @Schema(required = true, description = "The owner's user name.", example = "jdoe")
        String ownerName,
        @Schema(required = true, description = "The run's state, aggregated over its jobs.")
        SimulationState state,
        @Schema(required = true, description = "How many jobs the run has (its scan count).", example = "1")
        int jobCount,
        @Schema(required = true, description = "True while a stop of this run has been requested and not yet "
                + "carried out.")
        boolean stopRequested,
        @Schema(description = "When the run was requested.")
        OffsetDateTime submittedAt,
        @Schema(required = true, description = "True once any job has written results that can be read.")
        boolean hasData,
        @Schema(required = true, description = "The run's jobs, by job index.")
        List<SimulationJob> jobs) {
}
