package org.vcell.api.dto.dictionary;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One species of a saved reaction: its species-context name in the model, its role and its stoichiometry. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One species of a saved reaction.")
public record ModelReactionParticipant(
        @Schema(required = true, description = "The species' name in the model (its species context).",
                example = "Ca_cyt")
        String speciesContextName,
        @Schema(required = true, description = "The species' role in the reaction.")
        ReactionParticipantRole role,
        @Schema(required = true, description = "The stoichiometry: at least 1 for a reactant or product, 0 for a "
                + "catalyst, 1 for a flux.", example = "1")
        int stoichiometry) {
}
