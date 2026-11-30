package org.vcell.api.dto.simulations;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The run status of one simulation: the state of its latest run, or never ran. */
@Schema(description = "The run status of one simulation: the state of its latest run, or 'never-ran'.")
public record SimulationRunStatus(
        @Schema(required = true, description = "The simulation.", example = "301234567")
        String simulationId,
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
