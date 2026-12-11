package org.vcell.api.dto.exports;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Export one slice of the geometry. */
@Schema(description = "One slice: the plane normal to 'axis' at 'sliceIndex'.")
public record ExportSlice(
        @Schema(required = true, description = "Always 'slice'.", enumeration = {ExportSlice.KIND})
        String kind,
        @Schema(required = true, description = "The axis normal to the slice: 0 x, 1 y, 2 z.", minimum = "0", maximum = "2")
        int axis,
        @Schema(required = true, description = "The slice's index along the axis, from 0.", minimum = "0")
        int sliceIndex) implements ExportGeometry {

    /** The discriminator value. */
    public static final String KIND = "slice";

    public ExportSlice(int axis, int sliceIndex) {
        this(KIND, axis, sliceIndex);
    }
}
