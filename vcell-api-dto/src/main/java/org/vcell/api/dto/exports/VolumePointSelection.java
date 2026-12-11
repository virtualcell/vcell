package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A point in a volume (or post-processing) variable: the RPC's {@code SpatialSelectionVolume} of a {@code SinglePoint}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "A point sampled from a volume, volume-region or post-processing variable.")
public record VolumePointSelection(
        @Schema(required = true, description = "Always 'volume-point'.", enumeration = {VolumePointSelection.KIND})
        String kind,
        @Schema(description = "The selection's name, printed in the export's header; absent for none.", example = "volume point 1")
        String name,
        @Schema(required = true, description = "Where the point is, in microns.")
        ExportPoint point,
        @Schema(required = true, description = "The kind of variable sampled: volume, volume-region or post-processing.")
        SelectionVariableKind variableKind) implements ExportSelection {

    /** The discriminator value. */
    public static final String KIND = "volume-point";

    public VolumePointSelection(String name, ExportPoint point, SelectionVariableKind variableKind) {
        this(KIND, name, point, variableKind);
    }
}
