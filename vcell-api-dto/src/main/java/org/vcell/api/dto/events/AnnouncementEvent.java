package org.vcell.api.dto.events;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The announcement to all users changed, or was cleared. Sent to every user. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The announcement to all users changed, or was cleared (message null). Sent to every "
        + "user.")
public record AnnouncementEvent(
        @Schema(required = true, description = "Always 'announcement'.", example = TYPE)
        String type,
        @Schema(required = true, description = "The event's id.")
        String eventId,
        @Schema(required = true, description = "When the server recorded the event.")
        OffsetDateTime occurredAt,
        @Schema(description = "The new announcement; null when it was cleared.")
        String message) implements Event {

    /** The discriminator value. */
    public static final String TYPE = "announcement";

    /** An event of this type. */
    public AnnouncementEvent(String eventId, OffsetDateTime occurredAt, String message) {
        this(TYPE, eventId, occurredAt, message);
    }
}
