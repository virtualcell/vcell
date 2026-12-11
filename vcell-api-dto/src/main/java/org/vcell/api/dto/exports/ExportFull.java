package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Export the whole geometry. Tables, images and animations slice it along {@code axis} (required); NRRD writes the
 * whole volume and takes no axis.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "The whole geometry. CSV, HDF5, images and animations need 'axis', the axis it is sliced along "
        + "(0 x, 1 y, 2 z); NRRD takes none.")
public record ExportFull(
        @Schema(required = true, description = "Always 'full'.", enumeration = {ExportFull.KIND})
        String kind,
        @Schema(description = "The axis the volume is sliced along; absent for NRRD.", minimum = "0", maximum = "2")
        Integer axis) implements ExportGeometry {

    /** The discriminator value. */
    public static final String KIND = "full";

    public ExportFull(Integer axis) {
        this(KIND, axis);
    }
}
