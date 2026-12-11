package org.vcell.api.mapping.exports;

import java.time.OffsetDateTime;

import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.exports.ExportFile;
import org.vcell.api.dto.exports.ExportJob;
import org.vcell.api.dto.exports.ExportLabels;
import org.vcell.api.dto.exports.ExportN5Location;

/**
 * An export job's status as X2 reports it (docs/api-v2-exports-postprocessing-design.md §5.2), from the values of its
 * {@code vc_exportjob} row; vcell-rest reads the row and calls this (style guide §2.1: the wire types are built here).
 */
public final class ExportJobMapper {

    private ExportJobMapper() {
    }

    /** A completed export's output: a file served by X3, or an N5 container read in place; or none yet. */
    public static final class Output {
        final String fileName;
        final long fileBytes;
        final String mediaType;
        final String fileLocation;
        final String n5Location;

        private Output(String fileName, long fileBytes, String mediaType, String fileLocation, String n5Location) {
            this.fileName = fileName;
            this.fileBytes = fileBytes;
            this.mediaType = mediaType;
            this.fileLocation = fileLocation;
            this.n5Location = n5Location;
        }

        /** No output: not completed, or its file was removed. */
        public static Output none() {
            return new Output(null, 0, null, null, null);
        }

        /** A file, downloaded at {@code location} (X3). */
        public static Output file(String fileName, long bytes, String mediaType, String location) {
            return new Output(fileName, bytes, mediaType, location, null);
        }

        /** An N5 container at {@code location}; its dataset is named after the job. */
        public static Output n5(String location) {
            return new Output(null, 0, null, null, location);
        }
    }

    public static ExportJob toDto(String exportJobId, String simulationId, int jobIndex, String dataId, String format,
                                  ExportJobState state, Double progress, String problem, OffsetDateTime createdAt,
                                  OffsetDateTime updatedAt, OffsetDateTime expiresAt, Output output, ExportLabels labels) {
        ExportFile file = output.fileName == null ? null
                : new ExportFile(output.fileName, output.fileBytes, output.mediaType, output.fileLocation);
        ExportN5Location n5 = output.n5Location == null ? null : new ExportN5Location(output.n5Location, exportJobId);
        return new ExportJob(exportJobId, simulationId, jobIndex, dataId, format, state, progress, problem, createdAt,
                updatedAt, expiresAt, file, n5, labels);
    }
}
