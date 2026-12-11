package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The BioModel versions the caller can read whose species names match every pattern of a search (thin v2 of
 * {@code getDatabaseSpecies} with {@code speciesMatchSearch}, which the desktop's species-name filter of the BioModel
 * list uses). A bounded result, newest first.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The BioModel versions the caller can read that have, for every pattern, a species whose name "
        + "matches it. Newest first, at most 'limit'.")
public record SpeciesNameMatches(
        @Schema(required = true, description = "The BioModel version ids; an empty list when none.")
        List<String> bioModelIds,
        @Schema(required = true, description = "True when there are more matching versions than 'limit'.")
        boolean truncated) {
}
