package org.vcell.api.dto.documents;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A user a document version is shared with (docs/api-v2-database-families-design.md §2.3, P4-2). In a request the
 * user name identifies the user and the id, if sent, must match it; a response fills both.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A user the document version is shared with. In a request 'userName' identifies the user, "
        + "and 'userId', if sent, must be that user's id; a response fills both.")
public record SharedUser(
        @Schema(description = "The user's id. Optional in a request; always set in a response.", example = "1234567")
        String userId,
        @Schema(required = true, description = "The user's VCell user name.", example = "jdoe")
        String userName) {
}
