package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The JSON form of {@code POST …/fenics-bundle/samples/query} (docs/api-v2-3d-viewer-data-design.md §5): one to one
 * with the desktop's {@code FenicsSamples}. {@code rows} is a prefix of the rows asked for; the client asks again for
 * the rest.
 */
@Schema(description = "Values of some arrays of a FEniCSx results bundle at some indices, for a prefix of the rows "
        + "asked for (ask again for the rest).")
public record FenicsSamples(
        @Schema(required = true, description = "The rows answered: a prefix of the rows asked for.")
        List<Integer> rows,
        @Schema(required = true, description = "values[array][row][index]: an unwritten row holds the array's fill "
                + "value (Float64).")
        @Float64
        List<List<List<Double>>> values,
        @Schema(required = true, description = "written[array][row]: false where the row is not written yet (a "
                + "running solver).")
        List<List<Boolean>> written) {
}
