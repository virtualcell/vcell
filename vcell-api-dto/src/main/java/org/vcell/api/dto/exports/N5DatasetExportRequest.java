package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.data.FunctionDefinition;

import java.util.Map;

/**
 * The body of {@code POST /api/v2/data/exports/n5} (the N5 family). Not named {@code N5ExportRequest}: v1's schema of
 * that name is still in the spec (style §2.1).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "An N5 export of one job: a dataset in a new N5 container.")
public record N5DatasetExportRequest(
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
        @Schema(required = true) N5Compression compression,
        @Schema(required = true, description = "The dataset's display name.") String datasetName,
        @Schema(description = "Sub-volume handle to name, written into the N5 metadata.") Map<Integer, String> subVolumes,
        ExportLabels labels) {
}
