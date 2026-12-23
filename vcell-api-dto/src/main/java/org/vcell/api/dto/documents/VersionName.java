package org.vcell.api.dto.documents;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The name of a saved document version, read and replaced as a state (docs/api-v2-database-families-design.md §2.10).
 * A version with a name is an Official version; one without is a Backup version, unless it was saved before versions
 * could have names (before VCell 8.4): then it counts as Official (docs/api-v2-database-families-design.md §2.10).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The name of a saved document version. A version with a name is an Official version, one the "
        + "user chose to keep; one without is a Backup version, saved along the way, unless it was saved before "
        + "versions could have names (before VCell 8.4): that one counts as Official too. A replace with no name "
        + "removes the name; a replace with the name the version already has changes nothing.")
public record VersionName(
        @Schema(description = "The version's name: 1 to 255 characters (UTF-16 code units), not blank, with no "
                + "control characters. Absent when the version has none.", maxLength = VersionName.MAX_LENGTH,
                example = "Figure 3, fitted")
        String name) {

    /** The longest name, in UTF-16 code units (Java's {@code String.length()}): the database column's size. */
    public static final int MAX_LENGTH = 255;
}
