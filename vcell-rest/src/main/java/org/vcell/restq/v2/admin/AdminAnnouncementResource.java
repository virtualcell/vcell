package org.vcell.restq.v2.admin;

import java.util.List;

import cbit.vcell.modeldb.AnnouncementDbDriver.AnnouncementEntry;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.events.AnnouncementMapper;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.events.AnnouncementService;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;

/**
 * {@code PUT} and {@code DELETE /api/v2/admin/announcement}: replace or clear this site's announcement to all users
 * (docs/api-v2-run-control-design.md §2.1 #11). Replaces v0's broadcasts, whose sender is outside the repository.
 *
 * <p>Access (design §2.4 row 11; the access-matrix test is {@code AnnouncementResourceTest}): VCell administrators only,
 * decided by {@link Callers#requireAdmin} ({@code AccessPolicy.isAdmin}: the database's {@code admins}, cached for 60 s;
 * never a token claim). Anonymous callers get 401; a login with no linked account 403 {@code account-not-linked};
 * everyone else 403 {@code forbidden}.
 */
@Path(ApiV2.PATH + "/admin/announcement")
@Tag(name = ApiV2.TAG_ADMIN, description = "Operations for VCell administrators only.")
@Authenticated
public class AdminAnnouncementResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;
    private static final String WHO = " VCell administrators only (listed in VCell's database; a role in the token is "
            + "not consulted). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets "
            + "403 (account-not-linked); any other user 403 (forbidden).";

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    AnnouncementService announcementService;

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "replaceAnnouncement", summary = "Replace the announcement",
            description = "Sets the announcement this server shows to all users, replacing any earlier one, and returns "
                    + "what is now stored. Every user receives an 'announcement' event. The message is required, not "
                    + "blank, at most " + AnnouncementMapper.MAX_MESSAGE_CHARS + " characters, and has no control "
                    + "characters other than tab and line breaks; updatedAt is set by the server and ignored if sent." + WHO)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = Announcement.class)))
    @APIResponse(responseCode = "200", description = "The announcement now stored.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Announcement.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed (errors[] on 'message': required, "
            + "too-long, invalid-value) or bad-request (unreadable body).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the user is not an administrator, or the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the request body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Announcement replaceAnnouncement(Announcement announcement) throws DataAccessException {
        callers.requireAdmin(securityIdentity);
        List<FieldError> errors = AnnouncementMapper.validate(announcement);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "The announcement is not valid.", errors);
        }
        AnnouncementEntry stored = announcementService.replace(announcement.message());
        return AnnouncementMapper.toDto(stored.message(), stored.updateDate());
    }

    @DELETE
    @Operation(operationId = "deleteAnnouncement", summary = "Clear the announcement",
            description = "Removes the announcement this server shows to all users. Every user receives an "
                    + "'announcement' event with no message. Clearing when there is none changes nothing and also "
                    + "answers 204." + WHO)
    @APIResponse(responseCode = "204", description = "There is no announcement now.")
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the user is not an administrator, or the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public void deleteAnnouncement() throws DataAccessException {
        callers.requireAdmin(securityIdentity);
        announcementService.delete();
    }
}
