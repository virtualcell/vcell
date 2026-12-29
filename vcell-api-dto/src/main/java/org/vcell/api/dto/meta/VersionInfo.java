package org.vcell.api.dto.meta;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The server's version and the desktop versions this site accepts, answered by {@code GET /api/v2/version}
 * (migration plan D-16, decision C). A VCell desktop reads it when it connects: below
 * {@link #minimumClientVersion} it must update and does not connect; below {@link #minimumRecommendedClientVersion} it offers the
 * update when it starts; of an older release (MAJOR.MINOR.PATCH; BUILD is ignored) than {@link #currentClientVersion} it
 * only shows an unobtrusive notice; against a server of an older release than itself it
 * does not connect.
 *
 * <p>Versions are VCell software version strings ({@code Rel_Version_8.3.7_build_07}), compared by MAJOR, MINOR,
 * PATCH and BUILD; the site and edition prefix does not count.
 */
@Schema(description = "This server's VCell version and the desktop versions this site accepts. A VCell desktop "
        + "reads it when it connects: below minimumClientVersion it must be updated (its /api/v2 requests are "
        + "answered 426 client-too-old); below minimumRecommendedClientVersion it should be updated, and its user is asked to; "
        + "below currentClientVersion a newer version is available.")
public record VersionInfo(
        @Schema(required = true, nullable = true,
                description = "VCell software version of this server, as configured on it (the string "
                        + "/api/v0/swversion returns). Null if the server has no version configured.",
                example = "Rel_Version_8.3.7_build_07")
        String serverVersion,
        @Schema(required = true, nullable = true,
                description = "The oldest VCell desktop version this site accepts. A desktop below it must be "
                        + "updated. Null: no minimum.",
                example = "Rel_Version_8.3.7_build_01")
        String minimumClientVersion,
        @Schema(required = true, nullable = true,
                description = "The minimum recommended VCell desktop version: this one or any later one is recommended. A desktop below it still works, "
                        + "but its user is asked to update. Never above currentClientVersion. Null: no recommendation.",
                example = "Rel_Version_8.3.7_build_05")
        String minimumRecommendedClientVersion,
        @Schema(required = true, nullable = true,
                description = "The current VCell desktop version for this site, to download. This server's own "
                        + "version unless the site sets another. Null only if neither is configured.",
                example = "Rel_Version_8.3.7_build_07")
        String currentClientVersion,
        @Schema(required = true,
                description = "Where to download the current VCell desktop.",
                example = "https://vcell.org")
        String downloadUrl) {
}
