package org.vcell.api.dto.exports;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A completed export's file, downloaded from {@code location}. */
@Schema(description = "The finished export's file.")
public record ExportFile(
        @Schema(required = true, example = "4611686018427387904.zip") String fileName,
        @Schema(required = true, description = "Its size in bytes.") long bytes,
        @Schema(required = true, example = "application/zip") String mediaType,
        @Schema(required = true, description = "Where to download it: this API's download path.") String location) {
}
