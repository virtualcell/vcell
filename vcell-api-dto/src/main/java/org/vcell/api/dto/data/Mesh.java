package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The structure of one mesh of a dataset (docs/api-v2-field-values-mesh-design.md §2.2, FM-3): the grid, how its
 * elements map to positions, and its regions and subdomains. The per-element tables are separate resources
 * ({@link MeshVolumeElements}, {@link MeshMembraneElements}).
 *
 * <p>Volume element {@code i} of a grid of {@code size} is at {@code (x, y, z)} with
 * {@code i = x + size[0] * (y + size[1] * z)} (x fastest).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The structure of one mesh: its grid, its regions and subdomains. Volume element i is the "
        + "grid point (x, y, z) with i = x + size[0] * (y + size[1] * z). The volume and membrane element tables "
        + "are separate resources.")
public record Mesh(
        @Schema(required = true, description = "The mesh's id, opaque.", example = "0")
        String meshId,
        @Schema(required = true, description = "The kind of mesh.")
        MeshKind kind,
        @Schema(required = true, description = "The spatial dimension: 1, 2 or 3.", example = "2")
        int dimension,
        @Schema(required = true, description = "Volume elements per axis, [x, y, z]; 1 on an axis the mesh does "
                + "not span.", example = "[101, 101, 1]")
        List<Integer> size,
        @Schema(required = true, description = "The grid's origin, [x, y, z], in micrometres.",
                example = "[0.0, 0.0, 0.0]")
        List<Double> origin,
        @Schema(required = true, description = "The grid's extent, [x, y, z], in micrometres.",
                example = "[10.0, 10.0, 1.0]")
        List<Double> extent,
        @Schema(required = true, description = "How a volume element's index maps to a position.")
        ElementCenters elementCenters,
        @Schema(required = true, description = "The number of volume elements: the product of size.",
                example = "10201")
        int volumeElementCount,
        @Schema(required = true, description = "The number of membrane elements.", example = "236")
        int membraneElementCount,
        @Schema(required = true, description = "The volume regions, in index order; empty for a mesh without "
                + "regions (moving boundary).")
        List<VolumeRegion> volumeRegions,
        @Schema(required = true, description = "The membrane regions, in index order.")
        List<MembraneRegion> membraneRegions,
        @Schema(description = "The compartments and membranes of the simulation's math, as its results name "
                + "them; null when the results do not name them (results of old VCell versions, moving "
                + "boundary).")
        List<MeshSubdomain> subdomains,
        @Schema(required = true, description = "Opaque version of this mesh; changes whenever it does. Also sent "
                + "as the response's ETag.", example = "9a1c44e0b7d2f315")
        String meshVersion) {
}
