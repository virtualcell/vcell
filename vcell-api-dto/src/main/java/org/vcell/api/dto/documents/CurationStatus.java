package org.vcell.api.dto.documents;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The curation state of a document version, read and replaced as a state, not an action
 * (docs/api-v2-database-families-design.md §2.7, P4-7).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The curation state of a document version. A replace with the current state changes "
        + "nothing; the owner may move 'current' to 'archived', which cannot be undone. Any other change, "
        + "including to 'published', is refused with the problem type curation-transition.")
public record CurationStatus(
        @Schema(required = true, description = "The version's curation state.")
        CurationState state) {
}
