package org.vcell.api.dto.exports;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Export the values at spatial selections (tables only). */
@Schema(description = "The values at spatial selections: points and curves (CSV and HDF5 only).")
public record ExportSelections(
        @Schema(required = true, description = "Always 'selections'.", enumeration = {ExportSelections.KIND})
        String kind,
        @Schema(required = true, description = "The selections, at least one.")
        List<ExportSelection> selections) implements ExportGeometry {

    /** The discriminator value. */
    public static final String KIND = "selections";

    public ExportSelections(List<ExportSelection> selections) {
        this(KIND, selections);
    }
}
