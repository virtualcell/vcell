package org.vcell.api.dto.documents;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The spatial geometry of one BioModel application, or of a MathModel (docs/api-v2-database-families-design.md
 * §2.3; replaces the testing framework's {@code ModelGeometryOP}, §1.6).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The spatial geometry of one BioModel application, or of a MathModel.")
public record DocumentGeometry(
        @Schema(description = "The BioModel application that uses the geometry. Null for a MathModel.",
                example = "3D spatial")
        String applicationName,
        @Schema(required = true, description = "The geometry's id.", example = "201234570")
        String geometryId,
        @Schema(required = true, description = "The geometry's name.", example = "cell3d")
        String geometryName,
        @Schema(required = true, minimum = "1", maximum = "3", description = "The geometry's dimension: 1, 2 or 3.",
                example = "3")
        int dimension) {
}
