package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A line through a volume (or post-processing) variable: the RPC's {@code SpatialSelectionVolume} of a poly-line. */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "A poly-line sampled through a volume, volume-region or post-processing variable.")
public record VolumeCurveSelection(
        @Schema(required = true, description = "Always 'volume-curve'.", enumeration = {VolumeCurveSelection.KIND})
        String kind,
        @Schema(description = "The selection's name, printed in the export's header; absent for none.", example = "line 1")
        String name,
        @Schema(required = true, description = "The poly-line's points, in microns, in order: at least two.")
        List<ExportPoint> points,
        @Schema(required = true, description = "The kind of variable sampled: volume, volume-region or post-processing.")
        SelectionVariableKind variableKind) implements ExportSelection {

    /** The discriminator value. */
    public static final String KIND = "volume-curve";

    public VolumeCurveSelection(String name, List<ExportPoint> points, SelectionVariableKind variableKind) {
        this(KIND, name, points, variableKind);
    }
}
