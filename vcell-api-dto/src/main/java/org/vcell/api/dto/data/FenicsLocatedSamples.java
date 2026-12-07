package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The JSON form of {@code POST …/fenics-bundle/located-samples/query} (docs/api-v2-3d-viewer-data-design.md §5): the
 * ten fields of the desktop's {@code FenicsLocatedSamples}, under its names. {@code rows} is a prefix of the rows asked
 * for; the client asks again for the rest. Where the desktop's class holds {@code null} (a {@code cellVertices} entry
 * outside the mesh, a {@code snapped} row with nothing moved), the JSON form holds an empty list: neither is ever empty
 * otherwise, so the mapping is one to one and the schema needs no nullable arrays.
 */
@Schema(description = "Points located in a moving FEniCSx mesh row by row, for a prefix of the rows asked for (ask "
        + "again for the rest), with the located cells' vertices, their positions and the arrays' values there.")
public record FenicsLocatedSamples(
        @Schema(required = true, description = "The rows answered: a prefix of the rows asked for.")
        List<Integer> rows,
        @Schema(required = true, description = "cells[row][point]: the cell holding the point, -1 outside.")
        List<List<Integer>> cells,
        @Schema(required = true, description = "cellVertices[row][point]: that cell's vertices, empty outside.")
        List<List<List<Integer>>> cellVertices,
        @Schema(required = true, description = "cellTypes[row][point]: that cell's VTK type, -1 outside.")
        List<List<Integer>> cellTypes,
        @Schema(required = true, description = "snapped[row]: empty when no point of the row was moved; else x, y, z "
                + "per point where the snap moved it, NaN where it did not (Float64).")
        @Float64
        List<List<Double>> snapped,
        @Schema(required = true, description = "vertices[row]: the located cells' vertices, strictly increasing.")
        List<List<Integer>> vertices,
        @Schema(required = true, description = "coords[row]: x, y, z of each of vertices[row] in that row's mesh "
                + "(Float64).")
        @Float64
        List<List<Double>> coords,
        @Schema(required = true, description = "coordsWritten[row]: false where the row's point positions are not "
                + "written yet.")
        List<Boolean> coordsWritten,
        @Schema(required = true, description = "values[array][row][i]: the array's value at vertices[row][i] "
                + "(Float64).")
        @Float64
        List<List<List<Double>>> values,
        @Schema(required = true, description = "written[array][row]: false where the row is not written yet.")
        List<List<Boolean>> written) {
}
