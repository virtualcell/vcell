package org.vcell.api.dto.events;

import java.time.OffsetDateTime;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Client side only: an event whose {@code type} this client does not know (one added after it was built).
 * The client ignores it; the server never sends it (the event form of style §2.2 rule 1).
 */
@Schema(hidden = true)
public record UnknownEvent(String type, String eventId, OffsetDateTime occurredAt) implements Event {
}
