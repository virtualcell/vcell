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
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.meta.CapabilitiesMapper;
import org.vcell.restq.v2.ApiV2;

/**
 * {@code GET /api/v2/capabilities}: the server's version and the API areas and feature groups it serves
 * (migration plan D-16). The desktop reads it once per session and uses {@code /api/v2} for a feature group
 * only if it is listed; otherwise, and against an older server that answers 404, it keeps using RPC. Its
 * {@code serverVersion} is also in {@code GET /api/v2/version} ({@link VersionResource}), which the desktop reads in
 * place of {@code /api/v0/swversion} (decision C).
 *
 * <p>Access (docs/api-style-guide.md §10.3; the access-matrix test is {@code CapabilitiesResourceTest}): public.
 * Anonymous callers, logins without a linked VCell account and users all get the same answer; nothing in it
 * depends on the caller. Anonymous use falls under the strictest rate tier (§8.3) once D-20's limits exist. A
 * token that is sent but invalid is still refused with 401 by proactive authentication, before this resource
 * runs, as on every v2 path.
 *
 * <p>{@code Cache-Control: no-cache}: the answer changes when the server is upgraded, and a client reads it
 * once per session, so caching gains nothing.
 */
@Path(ApiV2.PATH + "/capabilities")
@Tag(name = ApiV2.TAG_SERVER, description = "What this server is and what it serves.")
@PermitAll
public class CapabilitiesResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    CapabilitiesService capabilitiesService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "getCapabilities", summary = "Get the server's capabilities",
            description = "Returns this server's VCell version, the API areas it serves (core, data) and the "
                    + "feature groups it offers, each a set of /api/v2 endpoints a client switches to together "
                    + "(users.preferences today). Read it once per session: use /api/v2 for a feature group only "
                    + "if it is listed, and the older path otherwise, or when this endpoint answers 404 (an older "
                    + "server). Both lists only grow; ignore identifiers you do not know. Public: no sign-in is "
                    + "needed and the answer is the same for every caller. A token that is sent but invalid or "
                    + "expired gets 401 (not-authenticated).")
    @APIResponse(responseCode = "200", description = "What this server serves.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Capabilities.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Capabilities getCapabilities() {
        return CapabilitiesMapper.toDto(capabilitiesService.serverVersion().orElse(null),
                capabilitiesService.servedAreas(), capabilitiesService.featureGroups());
    }
}
