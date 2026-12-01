package org.vcell.api.dto.documents;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The spatial geometries of one document version: one per spatial BioModel application, in the document's order,
 * or the MathModel's own (docs/api-v2-database-families-design.md §2.3). A bounded list, not a paged collection.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The spatial geometries of a document version: one per spatial BioModel application, in "
        + "the document's order, or the MathModel's geometry. Non-spatial applications are not listed.")
public record DocumentGeometries(
        @Schema(required = true, description = "The geometries; an empty list when the document has no spatial "
                + "geometry.")
        List<DocumentGeometry> geometries) {
}
