package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A compound of the reference dictionary (KEGG), as the RPC method {@code getDatabaseSpecies} returns it
 * ({@code FormalCompound}, or {@code BoundCompound} when the search asked for bound entries).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A compound of the reference dictionary (KEGG).")
public record DictionaryCompound(
        @Schema(required = true, description = "The dictionary entry's id.", example = "1004")
        String compoundId,
        @Schema(required = true, description = "The KEGG compound id.", example = "C00002")
        String keggId,
        @Schema(required = true, description = "The compound's names, the preferred name first. Never empty.")
        List<String> names,
        @Schema(description = "The chemical formula.", example = "C10H16N5O13P3")
        String formula,
        @Schema(description = "The CAS registry number.", example = "56-65-5")
        String casId,
        @Schema(description = "The binding that links this entry to species in saved models, when the search asked "
                + "for bound entries (scope 'bound' or 'mine'); null otherwise.", example = "1200345")
        String bindingId) {
}
