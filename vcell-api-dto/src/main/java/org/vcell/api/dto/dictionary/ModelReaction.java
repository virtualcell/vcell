package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A reaction saved in a BioModel version the caller can read, as the RPC method {@code getUserReactionDescriptions}
 * returns it ({@code ReactionDescription}): one item per reaction and BioModel version.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A reaction saved in a BioModel version: one item per reaction and BioModel version that "
        + "contains it.")
public record ModelReaction(
        @Schema(required = true, description = "The reaction's id.", example = "91347998")
        String reactionId,
        @Schema(required = true, description = "The reaction's name.", example = "r0")
        String name,
        @Schema(description = "The kind of reaction; null when the database records none that this server knows.")
        ModelReactionType type,
        @Schema(required = true, description = "The BioModel version that contains the reaction.",
                example = "201234567")
        String bioModelId,
        @Schema(required = true, description = "The id of the structure (compartment or membrane) the reaction is "
                + "in.", example = "91347990")
        String structureId,
        @Schema(required = true, description = "The reaction's species, fluxes first, then by role and name.")
        List<ModelReactionParticipant> participants) {
}
