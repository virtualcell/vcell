package org.vcell.api.dto.dictionary;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The readable BioModel versions that contain the asked-for reactions, by reaction id. A bounded list. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The BioModel versions the caller can read that contain the asked-for reactions, by reaction "
        + "id. A reaction no readable version contains is left out.")
public record ReactionSources(
        @Schema(required = true, description = "One item per reaction and BioModel version; an empty list when none.")
        List<ReactionSource> items) {
}
