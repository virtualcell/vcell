package org.vcell.api.dto.simulations;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The latest document version that links a simulation: a BioModel application or a MathModel. Exactly one of
 * the two kinds is set.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (docs/api-style-guide.md §2.2 rule 2)
@Schema(description = "The latest document that links a simulation: either a BioModel and one of its "
        + "applications, or a MathModel. Exactly one of the two kinds is set.")
public record DocumentLink(
        @Schema(description = "The BioModel, for a simulation of a BioModel application.", example = "201234567")
        String bioModelId,
        @Schema(description = "The BioModel's name.")
        String bioModelName,
        @Schema(description = "The BioModel application's name.")
        String applicationName,
        @Schema(description = "The MathModel, for a simulation of a MathModel.", example = "201234568")
        String mathModelId,
        @Schema(description = "The MathModel's name.")
        String mathModelName) {
}
