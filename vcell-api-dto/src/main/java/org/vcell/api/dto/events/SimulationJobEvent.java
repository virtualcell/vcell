package org.vcell.api.dto.events;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.simulations.SimulationJob;

/** A simulation job changed state or reported progress. Sent to the simulation's owner. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A simulation job changed state or reported progress. Sent to the simulation's owner.")
public record SimulationJobEvent(
        @Schema(required = true, description = "Always 'simulation-job'.", example = TYPE)
        String type,
        @Schema(required = true, description = "The event's id.")
        String eventId,
        @Schema(required = true, description = "When the server recorded the event.")
        OffsetDateTime occurredAt,
        @Schema(required = true, description = "The job as it is now.")
        SimulationJob job) implements Event {

    /** The discriminator value. */
    public static final String TYPE = "simulation-job";

    /** An event of this type. */
    public SimulationJobEvent(String eventId, OffsetDateTime occurredAt, SimulationJob job) {
        this(TYPE, eventId, occurredAt, job);
    }
}
