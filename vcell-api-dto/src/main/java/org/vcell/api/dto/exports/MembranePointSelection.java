package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One membrane segment picked at a point: the RPC's {@code SpatialSelectionMembrane} whose source is a
 * {@code SinglePoint}. The membrane curve and its indexes are those of the dataset's mesh in the viewed slice.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "A point on a membrane: one segment of a membrane curve of the viewed slice.")
public record MembranePointSelection(
        @Schema(required = true, description = "Always 'membrane-point'.", enumeration = {MembranePointSelection.KIND})
        String kind,
        @Schema(description = "The selection's name, printed in the export's header; absent for none.")
        String name,
        @Schema(required = true, description = "The picked point, in microns, printed in the export's header.")
        ExportPoint point,
        @Schema(required = true, description = "The membrane curve's points, in microns, in order.")
        List<ExportPoint> membraneCurve,
        @Schema(required = true, description = "Whether the membrane curve is closed.")
        boolean membraneCurveClosed,
        @Schema(required = true, description = "Per segment of the membrane curve, the index it samples: the membrane "
                + "element for a membrane variable, the membrane region for a membrane-region variable.")
        List<Integer> membraneIndexes,
        @Schema(required = true, description = "The picked segment of the membrane curve.")
        int segment,
        @Schema(required = true, description = "The kind of variable sampled: membrane or membrane-region.")
        SelectionVariableKind variableKind) implements ExportSelection {

    /** The discriminator value. */
    public static final String KIND = "membrane-point";
}
