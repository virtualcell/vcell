package org.vcell.api.dto.documents;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One page of the document versions that use a geometry or field data, newest first
 * (docs/api-v2-database-families-design.md §2.3, §2.8). Versions the caller cannot read are left out, not fatal.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One page of the document versions that use the object, newest first. Versions the caller "
        + "cannot read are left out. Pass 'nextCursor' as 'cursor' to read the next page; it is null on the last "
        + "page. A page can hold fewer items than asked for, even none, and still have a next page: each request "
        + "examines a bounded number of rows. Cursors are opaque and integrity-protected.")
public record ReferencingDocumentPage(
        @Schema(required = true, description = "The referencing versions on this page; an empty list when none.")
        List<ReferencingDocument> items,
        @Schema(nullable = true, description = "Opaque cursor of the next page; null on the last page.")
        String nextCursor,
        @Schema(nullable = true, description = "True when no saved version uses the object but stored rows that no "
                + "document links any more still do (left by earlier edits); they keep it from being deleted until the "
                + "daily database cleanup removes them. Given to the object's owner and administrators only; null for "
                + "anyone else.")
        Boolean hasUnlinkedReferences,
        @Schema(nullable = true, description = "How many referencing versions the caller cannot read and are "
                + "left out. Given to the object's owner and administrators only; null for anyone else.")
        Integer unreadableCount) {
}
