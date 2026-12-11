package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The compounds a dictionary search found, in the order of their entry ids. A bounded result, not a paged collection:
 * the search reads at most {@code limit} names (thin v2 of {@code getDatabaseSpecies}, whose {@code rowLimit} counts
 * names, not entries).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The compounds a dictionary search found, in the order of their entry ids. The search reads at "
        + "most 'limit' names (one entry has one or more names), so when 'truncated' is true the last entry may lack "
        + "some of its names and more entries may match: narrow the pattern.")
public record DictionaryCompounds(
        @Schema(required = true, description = "The entries found; an empty list when none.")
        List<DictionaryCompound> items,
        @Schema(required = true, description = "True when the search stopped at 'limit' names: there may be more "
                + "matches, and the last entry may lack some of its names.")
        boolean truncated) {
}
