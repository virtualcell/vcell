package org.vcell.api.dto.documents;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A saved document version that uses a geometry or field data (docs/api-v2-database-families-design.md §2.3,
 * §2.8): one per BioModel application that uses it, one per MathModel.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A saved document version that uses the object: one item per BioModel application that "
        + "uses it, and one per MathModel.")
public record ReferencingDocument(
        @Schema(required = true, description = "Whether the document is a BioModel or a MathModel.")
        DocumentKind kind,
        @Schema(required = true, description = "The document version's id.", example = "201234567")
        String documentId,
        @Schema(required = true, description = "The document's name.", example = "Calcium wave")
        String name,
        @Schema(required = true, description = "The user name of the document's owner.", example = "jdoe")
        String ownerName,
        @Schema(required = true, description = "When the version was saved.")
        OffsetDateTime savedAt,
        @Schema(description = "BioModels only: the application that uses the object. Null for a MathModel.",
                example = "3D spatial")
        String applicationName) {
}
