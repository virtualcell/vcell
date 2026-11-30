package org.vcell.api.dto.events;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** An export job started, progressed, completed or failed. Sent to the user who requested the export. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "An export job started, progressed, completed or failed. Sent to the user who "
        + "requested the export.")
public record ExportJobEvent(
        @Schema(required = true, description = "Always 'export-job'.", example = TYPE)
        String type,
        @Schema(required = true, description = "The event's id.")
        String eventId,
        @Schema(required = true, description = "When the server recorded the event.")
        OffsetDateTime occurredAt,
        @Schema(required = true, description = "The export job.", example = "1732900000123")
        String exportJobId,
        @Schema(description = "The simulation whose results are exported; null for an export that is not of "
                + "one simulation.", example = "301234567")
        String simulationId,
        @Schema(description = "The exported dataset, as VCell names it (a simulation job's results, or field "
                + "data).", example = "SimID_301234567_0_")
        String dataId,
        @Schema(required = true, description = "The export job's state.")
        ExportJobState state,
        @Schema(description = "Progress from 0 to 1, for state 'progress'; otherwise null.", example = "0.5")
        Double progress,
        @Schema(description = "The export format.", example = "CSV")
        String format,
        @Schema(description = "Where the finished export can be downloaded, for state 'completed'.")
        String location) implements Event {

    /** The discriminator value. */
    public static final String TYPE = "export-job";

    /** An event of this type. */
    public ExportJobEvent(String eventId, OffsetDateTime occurredAt, String exportJobId, String simulationId,
                          String dataId, ExportJobState state, Double progress, String format, String location) {
        this(TYPE, eventId, occurredAt, exportJobId, simulationId, dataId, state, progress, format, location);
    }
}
