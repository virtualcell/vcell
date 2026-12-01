package org.vcell.api.dto.simulations;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The run status of one simulation: the state of its latest run, or never ran. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The run status of one simulation: the state of its latest run, or 'never-ran'.")
public record SimulationRunStatus(
        @Schema(required = true, description = "The simulation, as the request names it or the document links it.", example = "301234567")
        String simulationId,
        @Schema(required = true, description = "The simulation that holds the runs and results: the named "
                + "simulation, or, while the named simulation has never been started, the parent it was saved as "
                + "equivalent to (its parentSimRef) when both have the same owner. Read the results with this id.",
                example = "301234500")
        String dataSimulationId,
        @Schema(required = true, description = "The latest run's state, or 'never-ran'.")
        SimulationState state,
        @Schema(description = "The status message of the job that decided the state, safe to show to a user; "
                + "null when the simulation never ran.", example = "completed")
        String detail,
        @Schema(required = true, description = "True once the latest run has results that can be read.")
        boolean hasData,
        @Schema(description = "The latest run; null when the simulation never ran.")
        SimulationRun latestRun) {
}
