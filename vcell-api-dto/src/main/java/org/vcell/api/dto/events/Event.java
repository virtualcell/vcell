package org.vcell.api.dto.events;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.eclipse.microprofile.openapi.annotations.media.DiscriminatorMapping;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One entry of the signed-in user's event log (docs/api-v2-run-control-design.md §3): a discriminated union on
 * {@code type} (style §1.3). The union is open to additions (style §6.1): a client reads a {@code type} it does
 * not know as an {@link UnknownEvent} and ignores it.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "type",
        visible = true, defaultImpl = UnknownEvent.class)
@JsonSubTypes({
        @JsonSubTypes.Type(value = SimulationJobEvent.class, name = SimulationJobEvent.TYPE),
        @JsonSubTypes.Type(value = ExportJobEvent.class, name = ExportJobEvent.TYPE),
        @JsonSubTypes.Type(value = AnnouncementEvent.class, name = AnnouncementEvent.TYPE)})
@Schema(description = "One event: a notification that a resource changed. Branch on 'type' and ignore types "
        + "you do not know; new types may be added.",
        oneOf = {SimulationJobEvent.class, ExportJobEvent.class, AnnouncementEvent.class},
        discriminatorProperty = "type",
        discriminatorMapping = {
                @DiscriminatorMapping(value = SimulationJobEvent.TYPE, schema = SimulationJobEvent.class),
                @DiscriminatorMapping(value = ExportJobEvent.TYPE, schema = ExportJobEvent.class),
                @DiscriminatorMapping(value = AnnouncementEvent.TYPE, schema = AnnouncementEvent.class)})
public sealed interface Event permits SimulationJobEvent, ExportJobEvent, AnnouncementEvent, UnknownEvent {

    /** The discriminator: what kind of event this is. */
    String type();

    /** The event's id, unique in the log. */
    String eventId();

    /** When the server recorded the event. */
    OffsetDateTime occurredAt();
}
