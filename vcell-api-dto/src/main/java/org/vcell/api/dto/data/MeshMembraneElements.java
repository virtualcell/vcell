package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The membrane element table of a mesh, column-major (docs/api-v2-field-values-mesh-design.md §2.2): each column
 * has one entry per membrane element in element index order, so an entry's position is the element index that
 * field values use. Only the columns asked for ({@code ?columns=}) are present; the others are null (absent). The
 * Arrow form carries the same columns.
 *
 * <p>The metric columns ({@code area}, normal, centroid) are null at an element whose results stored no metrics
 * (style §2.3 rule 1; results of old VCell versions).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The membrane element table: each column is an array with one entry per membrane element, "
        + "in element index order. Only the columns asked for are present. The metric columns (area, normal, "
        + "centroid) hold null where the results stored no metrics.")
public record MeshMembraneElements(
        @Schema(required = true, description = "The mesh's id.", example = "0")
        String meshId,
        @Schema(required = true, description = "The mesh's version, as in the mesh.", example = "9a1c44e0b7d2f315")
        String meshVersion,
        @Schema(required = true, description = "The number of rows: the mesh's membrane element count.",
                example = "236")
        int count,
        @Schema(description = "The volume element on the element's inside (of its membrane's inside compartment).")
        List<Integer> inside,
        @Schema(description = "The volume element on the element's outside.")
        List<Integer> outside,
        @Schema(description = "The element's membrane region (an index into the mesh's membraneRegions).")
        List<Integer> region,
        @Schema(description = "The element's first neighbouring membrane element; -1 for none. Neighbours fill "
                + "n0 to n3 in order, so a -1 is followed only by -1.")
        List<Integer> n0,
        @Schema(description = "The second neighbouring membrane element; -1 for none.")
        List<Integer> n1,
        @Schema(description = "The third neighbouring membrane element; -1 for none.")
        List<Integer> n2,
        @Schema(description = "The fourth neighbouring membrane element; -1 for none.")
        List<Integer> n3,
        @Schema(description = "The element's area, in square micrometres (micrometres in 2D); null where not "
                + "stored.")
        @Float64(nullable = true)
        List<Double> area,
        @Schema(description = "The x component of the element's unit normal; null where not stored.")
        @Float64(nullable = true)
        List<Double> normalX,
        @Schema(description = "The y component of the element's unit normal; null where not stored.")
        @Float64(nullable = true)
        List<Double> normalY,
        @Schema(description = "The z component of the element's unit normal; null where not stored.")
        @Float64(nullable = true)
        List<Double> normalZ,
        @Schema(description = "The x coordinate of the element's centroid, in micrometres; null where not stored.")
        @Float64(nullable = true)
        List<Double> centroidX,
        @Schema(description = "The y coordinate of the element's centroid; null where not stored.")
        @Float64(nullable = true)
        List<Double> centroidY,
        @Schema(description = "The z coordinate of the element's centroid; null where not stored.")
        @Float64(nullable = true)
        List<Double> centroidZ) {
}
