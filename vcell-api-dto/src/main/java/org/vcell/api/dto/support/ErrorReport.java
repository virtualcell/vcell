package org.vcell.api.dto.support;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An error report for the VCell team, sent by the desktop when the user agrees to report an error
 * ({@code POST /api/v2/support/error-reports}, contract-defaults sheet CD-118): the fields of the report the desktop
 * posted to {@code /api/v0/contactus} ({@code ErrorUtils.ErrorReport}), with camelCase names. The server mails it to
 * VCell support as {@code /api/v0/contactus} did. Every field is optional; a report with none is refused.
 */
@Schema(description = "An error report for the VCell team, as the VCell desktop sends it when the user agrees to "
        + "report an error. Delivered to VCell support by email. Every field is optional, but a report must have at "
        + "least one.")
public record ErrorReport(
        @Schema(nullable = true, description = "The VCell user name the client says it is signed in as; absent when "
                + "it is not signed in. Not verified by the server.", example = "jdoe")
        String userName,
        @Schema(nullable = true, description = "What the user wrote about the error.")
        String userMessage,
        @Schema(nullable = true, description = "The exception: its type and message.",
                example = "java.lang.NullPointerException: geometry is null")
        String exceptionMessage,
        @Schema(nullable = true, description = "The exception's stack trace.")
        String stackTrace,
        @Schema(nullable = true, description = "The client's VCell software version.",
                example = "Rel_Version_8.3.7_build_07")
        String softwareVersion,
        @Schema(nullable = true, description = "The client's Java and operating system.")
        String platform,
        @Schema(nullable = true, description = "The report's layout: absent or 1, the client log is in "
                + "exceptionMessage and at the head of stackTrace; 2, each part has its own field.", example = "2")
        Integer reportVersion,
        @Schema(nullable = true, description = "Layout 2: the model the user was working on.")
        String modelInfo,
        @Schema(nullable = true, description = "Layout 2: the client's recent log.")
        String clientLog,
        @Schema(nullable = true, description = "Layout 2: the user's recorded actions before the error.")
        String userEvents) {
}
