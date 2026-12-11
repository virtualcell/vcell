package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A run of membrane segments: the RPC's {@code SpatialSelectionMembrane} whose source is a curve drawn along a
 * membrane, which runs from {@code start} to {@code end}. The exporter reads of it only its name and its first point.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "A run of segments along a membrane curve of the viewed slice.")
public record MembraneCurveSelection(
        @Schema(required = true, description = "Always 'membrane-curve'.", enumeration = {MembraneCurveSelection.KIND})
        String kind,
        @Schema(description = "The selection's name, printed in the export's header; absent for none.")
        String name,
        @Schema(required = true, description = "The first point of the drawn curve, in microns, printed in the export's header.")
        ExportPoint start,
        @Schema(required = true, description = "The last point of the drawn curve, in microns.")
        ExportPoint end,
        @Schema(required = true, description = "The membrane curve's points, in microns, in order.")
        List<ExportPoint> membraneCurve,
        @Schema(required = true, description = "Whether the membrane curve is closed.")
        boolean membraneCurveClosed,
        @Schema(required = true, description = "Per segment of the membrane curve, the index it samples: the membrane "
                + "element for a membrane variable, the membrane region for a membrane-region variable.")
        List<Integer> membraneIndexes,
        @Schema(required = true, description = "The first selected segment.")
        int beginSegment,
        @Schema(required = true, description = "The last selected segment.")
        int endSegment,
        @Schema(required = true, description = "Whether the selection runs from beginSegment to endSegment in the curve's negative direction.")
        boolean directionNegative,
        @Schema(required = true, description = "The kind of variable sampled: membrane or membrane-region.")
        SelectionVariableKind variableKind) implements ExportSelection {

    /** The discriminator value. */
    public static final String KIND = "membrane-curve";
}
