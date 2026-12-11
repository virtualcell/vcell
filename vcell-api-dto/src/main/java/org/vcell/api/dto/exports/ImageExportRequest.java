package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.data.FunctionDefinition;

/** The body of {@code POST /api/v2/data/exports/gif} and {@code …/jpeg} (the images family). */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "A GIF or JPEG export: one image per time (and per variable unless overlaid).")
public record ImageExportRequest(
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
        @Schema(required = true, description = "slice or full (with axis).") ExportGeometry geometry,
        @Schema(required = true) ExportRendering rendering,
        @Schema(description = "JPEG only (required there): the quality, 0 to 1.", minimum = "0", maximum = "1") Float quality,
        ExportLabels labels) {
}
