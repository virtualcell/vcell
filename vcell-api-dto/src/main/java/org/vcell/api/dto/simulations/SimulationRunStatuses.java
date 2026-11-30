package org.vcell.api.dto.simulations;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The run status of every simulation one document version links: an aggregate view beside the single read
 * (docs/api-v2-run-control-design.md §2.1, #5 and #6; style §1.3).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The run status of every simulation the document links, one entry per simulation.")
public record SimulationRunStatuses(
        @Schema(required = true, description = "One entry per simulation; an empty list when the document "
                + "links none.")
        List<SimulationRunStatus> statuses) {
}
