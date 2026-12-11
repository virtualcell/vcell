package org.vcell.api.dto.exports;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A point in the model's world coordinates, in microns. */
@Schema(description = "A point in the model's world coordinates, in microns.")
public record ExportPoint(
        @Schema(required = true) double x,
        @Schema(required = true) double y,
        @Schema(required = true) double z) {
}
