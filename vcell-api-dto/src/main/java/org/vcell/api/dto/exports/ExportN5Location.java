package org.vcell.api.dto.exports;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Where a completed N5 export is read: an S3-compatible container URL and the dataset in it. */
@Schema(description = "Where a finished N5 export is read: the container's URL (S3-compatible, readable by "
        + "TensorStore and n5-aws-s3) with the dataset name.")
public record ExportN5Location(
        @Schema(required = true) String containerUrl,
        @Schema(required = true) String datasetName) {
}
