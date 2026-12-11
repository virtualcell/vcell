package org.vcell.restq.activemq;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The message rest-data publishes on Artemis {@code export-request} for a v2 export (docs/api-v2-exports-postprocessing-
 * design.md §4.3, EX-2): which {@code vc_exportjob} row to run. The row is the request: the export pod reads the body,
 * the owner and the simulations from it, so the message carries nothing a reader could trust instead of the row.
 *
 * <p>The export pod's consumer of {@code export-request} also receives v1 messages ({@code POST /api/v1/export/N5},
 * {@link ExportRequestListenerMQ.ExportJob}), which have no {@code version}; {@link #isV2} tells them apart.
 *
 * @param version     {@value #VERSION}
 * @param exportJobId the row's id, as a decimal string
 * @param site        the row's {@code serverID} (the site that accepted the export)
 * @param format      the format's path segment (for the log; the row's own is the one used)
 */
public record ExportRequestV2Message(int version, String exportJobId, String site, String format) {

    public static final int VERSION = 2;

    public static ExportRequestV2Message of(long exportJobId, String site, String format) {
        return new ExportRequestV2Message(VERSION, Long.toString(exportJobId), site, format);
    }

    /** Whether a parsed {@code export-request} message is a v2 one: it has a {@code version} of 2 or more. */
    public static boolean isV2(JsonNode message) {
        JsonNode version = message == null ? null : message.get("version");
        return version != null && version.canConvertToInt() && version.asInt() >= VERSION;
    }
}
