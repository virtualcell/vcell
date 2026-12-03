package org.vcell.api.dto.events;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One poll of the event log (docs/api-v2-run-control-design.md §3.3). Every response carries a fresh cursor,
 * even when it has no events.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One poll of the event log, oldest first. Poll again with 'after' set to 'nextCursor'; "
        + "every response has one, even when it has no events.")
public record EventPage(
        @Schema(required = true, description = "The events since the cursor, oldest first; an empty list when "
                + "there are none.")
        List<Event> items,
        @Schema(required = true, description = "Opaque cursor to pass as 'after' in the next poll.")
        String nextCursor,
        @Schema(required = true, description = "True when more events are waiting: poll again at once.")
        boolean hasMore) {
}
