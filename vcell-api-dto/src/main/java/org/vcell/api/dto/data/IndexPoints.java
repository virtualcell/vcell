package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Points given by their element indexes (the time-series plan's P-1 {@code index} point, batched;
 * docs/api-v2-time-series-design.md §3.1): positions in the variable's own array, as {@code field-values} numbers
 * them (volume or membrane elements, or regions for a region variable), in the caller's order, on the query's mesh.
 * A membrane crossing is an attribute of the point.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Points given by element index: positions in the variable's own array (volume elements, "
        + "membrane elements, or regions for a region variable), as field-values numbers them, answered in the order "
        + "given.")
public record IndexPoints(
        @Schema(required = true, description = "Always 'indices'.", example = "indices",
                enumeration = {IndexPoints.KIND})
        String kind,
        @Schema(required = true, description = "The element indexes, in the order the answer gives their values; "
                + "for a point variable, 0: the point's single value.")
        List<Integer> indices,
        @Schema(description = "For a volume variable only: per index, the membrane element the point sits on, whose "
                + "side's value is read there instead of the voxel's, or -1 for none. Absent for none.")
        List<Integer> crossingMembraneIndices) implements PointSpec {

    /** The discriminator value. */
    public static final String KIND = "indices";

    /** Points at {@code indices}, without crossings. */
    public IndexPoints(List<Integer> indices) {
        this(KIND, indices, null);
    }
}
