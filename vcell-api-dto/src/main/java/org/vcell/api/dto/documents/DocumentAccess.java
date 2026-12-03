package org.vcell.api.dto.documents;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The access setting of a document version, for both reading and replacing it
 * (docs/api-v2-database-families-design.md §2.3, §2.6). No group ids, hashes or hidden members are on the wire
 * (P4-3): a replace keeps the hidden members the caller cannot see.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Who may read a document version. The same body is read and written: a replace sets the "
        + "whole setting at once.")
public record DocumentAccess(
        @Schema(required = true, description = "Who may read the version.")
        AccessVisibility visibility,
        @Schema(nullable = true, maxItems = DocumentAccess.MAX_SHARED_WITH,
                description = "The users the version is shared with, by name: the members when 'visibility' is "
                        + "'shared', otherwise an empty list. Null in a response to anyone but the owner and "
                        + "administrators, who see only the visibility.")
        List<SharedUser> sharedWith) {

    /** Most {@code sharedWith} entries a replace may send (design P4-25; more is {@code 413}). */
    public static final int MAX_SHARED_WITH = 100;
}
