package org.vcell.api.dto.data;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One mesh of a dataset, as {@code DatasetInfo} lists it (docs/api-v2-field-values-mesh-design.md §2.2; the
 * time-series plan's P-2): the mesh's id and the saved times whose values it indexes.
 */
@Schema(description = "One mesh of the dataset and the saved times whose values are indexed by it.")
public record MeshSummary(
        @Schema(required = true, description = "The mesh's id, opaque: name it as given.", example = "0")
        String meshId,
        @Schema(required = true, description = "The kind of mesh.")
        MeshKind kind,
        @Schema(required = true, description = "The first saved time it covers, an index into the dataset's "
                + "times.", example = "0")
        int fromTimeIndex,
        @Schema(required = true, description = "The last saved time it covers (inclusive), an index into the "
                + "dataset's times.", example = "100")
        int toTimeIndex) {
}
