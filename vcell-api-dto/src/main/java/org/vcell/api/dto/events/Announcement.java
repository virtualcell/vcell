package org.vcell.api.dto.events;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The current announcement to all users (docs/api-v2-run-control-design.md §2.1, #10 and #11). */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The current announcement to all users.")
public record Announcement(
        @Schema(required = true, description = "The announcement, safe to show to a user.")
        String message,
        @Schema(description = "When it was last changed.")
        OffsetDateTime updatedAt) {
}
