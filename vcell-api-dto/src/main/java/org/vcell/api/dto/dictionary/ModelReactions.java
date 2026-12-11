package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The saved reactions a search found, by reaction id and then BioModel version id. A bounded result. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The saved reactions a search found, by reaction id and then BioModel version id, at most "
        + "'limit'.")
public record ModelReactions(
        @Schema(required = true, description = "The reactions found; an empty list when none.")
        List<ModelReaction> items,
        @Schema(required = true, description = "True when more reactions match than 'limit': narrow the search.")
        boolean truncated) {
}
