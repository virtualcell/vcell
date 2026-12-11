package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A protein of the reference dictionary (Swiss-Prot), as the RPC method {@code getDatabaseSpecies} returns it
 * ({@code FormalProtein}, or {@code BoundProtein} when the search asked for bound entries).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A protein of the reference dictionary (Swiss-Prot).")
public record DictionaryProtein(
        @Schema(required = true, description = "The dictionary entry's id.", example = "3051")
        String proteinId,
        @Schema(required = true, description = "The Swiss-Prot entry name.", example = "KHK_HUMAN")
        String swissProtId,
        @Schema(required = true, description = "The protein's names, the preferred name first. Never empty.")
        List<String> names,
        @Schema(description = "The organism.", example = "Homo sapiens (Human)")
        String organism,
        @Schema(description = "The accession number.", example = "P50053")
        String accession,
        @Schema(description = "The keywords, as Swiss-Prot lists them.")
        String keywords,
        @Schema(description = "The description.")
        String description,
        @Schema(description = "The molecular weight in daltons; null when the dictionary does not record it.",
                example = "32713")
        Double molecularWeight,
        @Schema(description = "The binding that links this entry to species in saved models, when the search asked "
                + "for bound entries (scope 'bound' or 'mine'); null otherwise.", example = "1200347")
        String bindingId) {
}
