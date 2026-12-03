package org.vcell.api.dto.simulations;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One page of a job query (style §1.2, pagination): keyset paging, newest first, with an opaque cursor
 * (docs/api-v2-run-control-design.md §2.6).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One page of a job query, newest first. Pass 'nextCursor' as 'cursor' to read the next "
        + "page; it is null on the last page.")
public record SimulationJobPage(
        @Schema(required = true, description = "The jobs on this page; an empty list when none match.")
        List<SimulationJobSummary> items,
        @Schema(nullable = true, description = "Opaque cursor of the next page; null on the last page.")
        String nextCursor) {
}
