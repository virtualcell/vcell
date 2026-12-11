package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.time.OffsetDateTime;

import org.vcell.api.dto.events.ExportJobState;

/** An export job (exports design §4.2, CD-92): the answer of every create endpoint and of the status read. */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "An export job: its state, and once completed its file (or N5 location).")
public record ExportJob(
        @Schema(required = true, description = "The job's id: a decimal string, opaque.", example = "4611686018427387904") String exportJobId,
        @Schema(required = true, description = "The simulation named in the request (a table export's first).") String simulationId,
        @Schema(required = true) int jobIndex,
        @Schema(description = "The exported dataset, as VCell names it.", example = "SimID_301234567_0_") String dataId,
        @Schema(required = true, description = "The format's path segment.", example = "csv") String format,
        @Schema(required = true) ExportJobState state,
        @Schema(description = "Progress from 0 to 1; absent before the first.") Double progress,
        @Schema(description = "For a failed job, why it failed.") String problem,
        @Schema(required = true) OffsetDateTime createdAt,
        @Schema(required = true) OffsetDateTime updatedAt,
        @Schema(description = "When the output is (or was) removed; absent until completed.") OffsetDateTime expiresAt,
        @Schema(description = "A completed export's file; absent for N5 and before completion.") ExportFile file,
        @Schema(description = "A completed N5 export's location.") ExportN5Location n5,
        @Schema(description = "The request's labels.") ExportLabels labels) {
}
