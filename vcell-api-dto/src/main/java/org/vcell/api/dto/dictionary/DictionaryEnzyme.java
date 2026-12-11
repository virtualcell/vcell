package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An enzyme of the reference dictionary (KEGG), as the RPC method {@code getDatabaseSpecies} returns it
 * ({@code FormalEnzyme}, or {@code BoundEnzyme} when the search asked for bound entries).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "An enzyme of the reference dictionary (KEGG).")
public record DictionaryEnzyme(
        @Schema(required = true, description = "The dictionary entry's id.", example = "2017")
        String enzymeId,
        @Schema(required = true, description = "The EC number.", example = "2.7.1.1")
        String ecNumber,
        @Schema(required = true, description = "The enzyme's names, the preferred name first. Never empty.")
        List<String> names,
        @Schema(description = "The reaction the enzyme catalyses, as KEGG writes it.")
        String reaction,
        @Schema(description = "The systematic name.", example = "ATP:D-hexose 6-phosphotransferase")
        String systematicName,
        @Schema(description = "The CAS registry number.", example = "9001-51-8")
        String casId,
        @Schema(description = "The binding that links this entry to species in saved models, when the search asked "
                + "for bound entries (scope 'bound' or 'mine'); null otherwise.", example = "1200346")
        String bindingId) {
}
