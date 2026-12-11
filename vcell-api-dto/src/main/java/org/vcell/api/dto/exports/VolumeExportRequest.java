package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.data.FunctionDefinition;

/** The body of {@code POST /api/v2/data/exports/nrrd}, {@code ucd}, {@code vtk-image}, {@code vtk-unstructured} and {@code ply}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "An NRRD, UCD, VTK or PLY export of one job.")
public record VolumeExportRequest(
        @Schema(required = true, description = "The simulation's id.", example = "301234567")
        String simulationId,
        @Schema(required = true, description = "The job (scan index), from 0.", minimum = "0")
        int jobIndex,
        @Schema(required = true, description = "The variables exported, at least one: names of the dataset's variables and functions, or of 'functions'.")
        List<String> variables,
        @Schema(required = true, description = "The first time exported, an index into the dataset's times.", minimum = "0")
        int beginTimeIndex,
        @Schema(required = true, description = "The last time exported, an index into the dataset's times, at least beginTimeIndex.", minimum = "0")
        int endTimeIndex,
        @Schema(description = "Functions defined for this export only.")
        List<FunctionDefinition> functions,
        @Schema(description = "NRRD only (required there): slice, or full without axis.") ExportGeometry geometry,
        @Schema(description = "NRRD only (required there).") NrrdLayout layout,
        @Schema(description = "NRRD only (required there): whether the header is a separate file.") Boolean separateHeader,
        @Schema(description = "PLY only (required there): one per variable.") List<ExportDisplay> displays,
        ExportLabels labels) {
}
