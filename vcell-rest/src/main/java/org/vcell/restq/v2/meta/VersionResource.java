package org.vcell.restq.v2.meta;

import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.Cache;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;

/**
 * {@code GET /api/v2/version}: this server's version and the desktop versions this site accepts (migration plan D-16,
 * decision C). A master-line desktop reads it when it connects, in place of {@code /api/v0/swversion} (which stays for
 * older clients): below the minimum it must update, and it refuses a server older than itself. It is the one
 * {@code /api/v2} path the {@code 426 client-too-old} filter ({@link ClientVersionGate}) never refuses, so a desktop
 * that was refused can always learn why and where to download.
 *
 * <p>Access (docs/api-style-guide.md §10.3): public. Anonymous callers, logins without a linked VCell account and users
 * all get the same answer. A token that is sent but invalid is still refused with 401 by proactive authentication.
 *
 * <p>{@code Cache-Control: max-age=60}: the answer changes only when the site's settings change (a release), and a
 * minute's delay in raising the minimum is harmless.
 */
@Path(ApiV2.PATH + "/version")
@Tag(name = ApiV2.TAG_SERVER, description = "What this server is and what it serves.")
@PermitAll
public class VersionResource {

    /** The path the 426 filter exempts. */
    public static final String PATH = ApiV2.PATH + "/version";

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    ClientVersionSettings settings;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Cache(maxAge = 60)
    @Operation(operationId = "getVersion", summary = "Get the server's version and the supported client versions",
            description = "Returns this server's VCell version, the oldest VCell desktop version this site accepts "
                    + "(minimumClientVersion; null for none), the oldest one it recommends (minimumRecommendedClientVersion; null "
                    + "for none), the current desktop version (currentClientVersion) and "
                    + "where to download it. A VCell desktop below minimumClientVersion must be updated: its other "
                    + "/api/v2 requests are answered 426 (client-too-old). This endpoint is never refused that way. "
                    + "Versions compare by MAJOR.MINOR.PATCH.BUILD. Public: no sign-in is needed and the answer is the "
                    + "same for every caller. A token that is sent but invalid or expired gets 401 (not-authenticated).")
    @APIResponse(responseCode = "200", description = "The server's version and the supported client versions.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = VersionInfo.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public VersionInfo getVersion() {
        return settings.versionInfo();
    }
}
