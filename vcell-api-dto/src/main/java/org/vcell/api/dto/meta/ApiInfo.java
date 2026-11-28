package org.vcell.api.dto.meta;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Placeholder so the module's build rules have a class to check. Its shape is NOT a decision:
 * the version and capabilities endpoint (D-16) is still open, and this record will be replaced
 * or removed when it is designed.
 */
@Schema(description = "Placeholder: version information about the API.")
public record ApiInfo(
        @Schema(description = "Version of the API contract (info.version).") String apiVersion,
        @Schema(description = "VCell build that serves it.") String buildVersion) {
}
