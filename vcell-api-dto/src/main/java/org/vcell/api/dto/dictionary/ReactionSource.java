package org.vcell.api.dto.dictionary;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A BioModel version that contains a saved reaction, as the RPC method {@code getReactionStepInfos} returns it
 * ({@code ReactionStepInfo}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A BioModel version the caller can read that contains a saved reaction.")
public record ReactionSource(
        @Schema(required = true, description = "The reaction's id.", example = "91347998")
        String reactionId,
        @Schema(required = true, description = "The reaction's name.", example = "r0")
        String reactionName,
        @Schema(required = true, description = "The kind of structure the reaction is in, as stored: 'feature' (a "
                + "compartment), 'membrane' or 'contour'.", example = "feature")
        String structureType,
        @Schema(required = true, description = "The BioModel's name.", example = "Calcium wave")
        String bioModelName,
        @Schema(required = true, description = "The id of the BioModel's owner.", example = "7")
        String ownerId,
        @Schema(required = true, description = "The user name of the BioModel's owner.", example = "jdoe")
        String ownerName,
        @Schema(required = true, description = "The day the BioModel version was saved.", example = "2026-03-01")
        LocalDate bioModelSavedOn) {
}
