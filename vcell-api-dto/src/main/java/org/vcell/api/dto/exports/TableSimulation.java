package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One simulation of a table export, with the jobs read and the header text printed for it. */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "A simulation of a CSV or HDF5 export: the jobs read, and optional header text.")
public record TableSimulation(
        @Schema(required = true, description = "The simulation's id.", example = "301234567") String simulationId,
        @Schema(required = true, description = "The jobs read, at least one. With several simulations every entry lists the same jobs.")
        List<Integer> jobIndexes,
        @Schema(description = "Header text: the simulation's name.") String name,
        @Schema(description = "Header text: the scan's constant names.") List<String> scanConstantNames,
        @Schema(description = "Header text: per entry of jobIndexes, the values of the scan constants.")
        List<List<String>> scanConstantValues) {
}
