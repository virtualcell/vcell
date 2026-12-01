package org.vcell.restq.v2.events;

import cbit.vcell.modeldb.AnnouncementDbDriver.AnnouncementEntry;
import io.quarkus.security.identity.SecurityIdentity;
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
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.events.AnnouncementMapper;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;

/**
 * {@code GET /api/v2/announcement}: this site's current announcement to all users (docs/api-v2-run-control-design.md
 * §2.1 #10), for a client that starts later than the event log reaches back. Replaces the broadcast part of v0's
 * {@code /events}.
 *
 * <p>Access (design §2.4 row 10): everyone, anonymous callers included; the answer does not depend on the caller. The
 * caller is still resolved ({@link Callers#optionalLinkedUser}), so a login linked to more than one VCell user is
 * {@code 403 forbidden} here as on every v2 endpoint (#2321). Sign-in is declared optional in the spec.
 */
@Path(ApiV2.PATH + "/announcement")
@Tag(name = ApiV2.TAG_SERVER, description = "What this server is and serves, and its announcement to all users.")
public class AnnouncementResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    AnnouncementService announcementService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @PermitAll
    // optional sign-in (security: [{openId: []}, {}]), as every v2 read that admits anonymous callers
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getAnnouncement", summary = "Get the announcement",
            description = "Returns the announcement this server shows to all users, with when it last changed; 404 when "
                    + "there is none. Changes also arrive as 'announcement' events (listMyEvents). Anyone may read it, "
                    + "signed in or not.")
    @APIResponse(responseCode = "200", description = "The current announcement.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Announcement.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent and is not valid "
            + "(send none to read anonymously).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: there is no announcement.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Announcement getAnnouncement() throws DataAccessException {
        callers.optionalLinkedUser(securityIdentity);
        AnnouncementEntry entry = announcementService.get();
        if (entry == null) {
            throw new ProblemException(ProblemType.NOT_FOUND, "There is no announcement.");
        }
        return AnnouncementMapper.toDto(entry.message(), entry.updateDate());
    }
}
