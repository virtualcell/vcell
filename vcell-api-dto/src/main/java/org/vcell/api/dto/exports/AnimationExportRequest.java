package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.data.FunctionDefinition;

/** The body of {@code POST /api/v2/data/exports/animated-gif} and {@code …/quicktime} (the animations family). */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "An animated GIF or QuickTime export: the times as frames.")
public record AnimationExportRequest(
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
        @Schema(required = true, description = "The whole animation's duration, in milliseconds, spread over the frames.", minimum = "0")
        double durationMillis,
        @Schema(description = "Animated GIF only (required there): the GIF iteration count, 0 for forever.", minimum = "0") Integer looping,
        @Schema(description = "QuickTime only (required there): the quality, 0 to 1.", minimum = "0", maximum = "1") Float quality,
        @Schema(description = "QuickTime only (required there): whether to write a QuickTime VR movie.") Boolean qtvr,
        ExportLabels labels) {
}
