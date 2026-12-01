package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The metadata of one dataset: one job of a simulation's results, or one field data set
 * (docs/api-v2-dataset-metadata-design.md §2.2). It answers in one read what the desktop asked in four RPC calls
 * (the variables and functions, the saved times, and whether particle data exists).
 *
 * <p>For field data, {@code simulationId} and {@code dataSimulationId} name the field data, {@code jobIndex} is 0,
 * {@code format} is {@link ResultsFormat#FINITE_VOLUME}, {@code resultsFinal} is true, and there are no functions.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The metadata of one dataset: the results of one job of a simulation (one point of its "
        + "parameter scan), or one field data set. Lists the saved times and the variables and functions stored "
        + "with the results, and which other outputs exist.")
public record DatasetInfo(
        @Schema(required = true, description = "The simulation as the request names it (for field data: the "
                + "field data id).", example = "301234567")
        String simulationId,
        @Schema(required = true, description = "The job's index, from 0: its parameter scan point (0 for field "
                + "data).", example = "0")
        int jobIndex,
        @Schema(required = true, description = "The simulation whose stored results answer: the named "
                + "simulation, or, while the named simulation has never been started, the parent it was saved as "
                + "equivalent to (its parentSimRef) when both have the same owner (for field data: the field data "
                + "id).", example = "301234500")
        String dataSimulationId,
        @Schema(required = true, description = "Opaque version of these results; changes whenever they do. Also "
                + "sent as the response's ETag.", example = "4f9c2a17e0b3d685")
        String resultsVersion,
        @Schema(required = true, description = "True once the job has ended: the results change only if the "
                + "simulation is run again.")
        boolean resultsFinal,
        @Schema(required = true, description = "How the results are stored.")
        ResultsFormat format,
        @Schema(required = true, description = "The saved times, ascending. Always finite numbers.")
        List<Double> times,
        @Schema(required = true, description = "The variables and the functions stored with the results, in the "
                + "server's order.")
        List<DatasetVariable> variables,
        @Schema(required = true, description = "Which other outputs exist.")
        DatasetOutputs outputs) {
}
