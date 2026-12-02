package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The volume element table of a mesh, column-major (docs/api-v2-field-values-mesh-design.md §2.2): one column, one
 * entry per volume element in element index order, so an entry's position is the element index that field values
 * use. The Arrow form carries the same column.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The volume element table: each column is an array with one entry per volume element, in "
        + "element index order.")
public record MeshVolumeElements(
        @Schema(required = true, description = "The mesh's id.", example = "0")
        String meshId,
        @Schema(required = true, description = "The mesh's version, as in the mesh.", example = "9a1c44e0b7d2f315")
        String meshVersion,
        @Schema(required = true, description = "The number of rows: the mesh's volume element count.",
                example = "10201")
        int count,
        @Schema(required = true, description = "Each volume element's volume region (an index into the mesh's "
                + "volumeRegions).")
        List<Integer> region) {
}
