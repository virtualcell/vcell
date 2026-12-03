package org.vcell.restq.v2.events;

import java.util.ArrayList;
import java.util.List;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.events.EventPollMapper;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.CursorCodec;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

/**
 * {@code GET /api/v2/users/me/events}: the signed-in user's event log (docs/api-v2-run-control-design.md §2.1 #9, §3.3).
 * Replaces v0's {@code /events} and v1's {@code /export/status}, whose handlers stay for older clients.
 *
 * <p>Access (design §2.4 row 9; the access-matrix test is {@code MyEventsResourceTest}): a signed-in caller with a
 * linked VCell account receives the events of their own simulations and exports, and the announcements every user
 * receives, of this site; never another user's. There is no user parameter. An administrator receives only their own
 * here too. Anonymous callers get 401 {@code not-authenticated}, a login with no linked VCell account 403
 * {@code account-not-linked}.
 */
@Path(ApiV2.PATH + "/users/me/events")
@Tag(name = ApiV2.TAG_USERS, description = "The signed-in user's account and own settings.")
@Authenticated
public class MyEventsResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    EventsService eventsService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listMyEvents", summary = "Poll your events",
            description = "Returns the signed-in user's events after a cursor, oldest first: changes of their simulation "
                    + "jobs and export jobs, and announcements to all users. Events are notifications; the resources "
                    + "they name are the truth. Start without 'after': the answer has no events and a cursor at the "
                    + "head of the log. Then poll with 'after' set to the last answer's nextCursor, which every answer "
                    + "carries, even an empty one; when hasMore is true, poll again at once. Events appear a few "
                    + "seconds after they happen (the server holds the newest back until they are settled). A cursor "
                    + "older than the log's retention (about a day), or one the server can no longer read (for example "
                    + "after a server change), is refused with 410 (cursor-expired): re-read the resources you follow "
                    + "(simulation run statuses, export jobs) and continue from the cursor the problem carries. Requires "
                    + "a signed-in user with a linked VCell account, and returns only that user's events and "
                    + "announcements; there is no way to name another user. Anonymous callers get 401 "
                    + "(not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "The events after the cursor, with the next cursor.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = EventPage.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming each invalid "
            + "parameter: 'after' (invalid-cursor: not in a cursor's form, or dated in the future), 'limit' "
            + "(invalid-value, out-of-range).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "410", description = "Problem cursor-expired: the cursor is older than the log's "
            + "retention, or this server can no longer read it (it was issued before a server change, or not issued to "
            + "you). Its 'cursor' member is a head cursor: re-read the resources you follow, then poll with it.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public EventPage listMyEvents(
            @Parameter(description = "The cursor to continue from: nextCursor of the previous answer, exactly as "
                    + "received. Omit it to start at the head of the log.")
            @QueryParam("after") String after,
            @Parameter(description = "At most this many events, from 1 to " + EventPollMapper.MAX_LIMIT + "; default "
                    + EventPollMapper.DEFAULT_LIMIT + ".",
                    schema = @Schema(type = SchemaType.INTEGER, format = "int32", minimum = "1", maximum = "1000",
                            defaultValue = "500"))
            @QueryParam("limit") String limit) throws DataAccessException {
        User caller = callers.requireLinkedUser(securityIdentity);
        List<FieldError> errors = new ArrayList<>(EventPollMapper.validateLimit(limit));
        // malformed input is 400; a cursor of the right form that does not open is 410 with a head cursor (EventsService)
        if (after != null && !CursorCodec.wellFormed(after)) {
            errors.add(EventPollMapper.invalidCursor());
        }
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some query parameters are not valid.", errors);
        }
        return eventsService.poll(caller, after, EventPollMapper.limitOf(limit));
    }
}
