package org.vcell.restq.v2.users;

import java.util.List;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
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
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.users.Preferences;
import org.vcell.api.mapping.users.PreferenceMapper;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

/**
 * The signed-in user's preferences: {@code GET} and {@code PUT /api/v2/users/me/preferences}. Replaces the
 * legacy RPC methods B11 ({@code getPreferences}) and B23 ({@code replacePreferences}), whose server
 * handlers stay for older desktop clients.
 *
 * <p>Access (docs/api-style-guide.md §10.3, the access-matrix test is {@code PreferencesResourceTest}):
 * a signed-in caller with a linked VCell account reads and replaces only their own preferences; there is
 * no way to name another user. Anonymous callers get 401 {@code not-authenticated}: preferences of
 * anonymous desktop users are kept locally (migration plan D-18, #2220). A login without a linked VCell
 * account gets 403 {@code account-not-linked}. No role is consulted, so no claim in the token decides
 * anything (§10.7).
 *
 * <p>Errors: validation and size problems are thrown here as {@link ProblemException}; a database failure
 * ({@link DataAccessException}) propagates to the one v2 exception mapping (v1's catch-all hands v2
 * requests to {@code ProblemResponses}), which answers 500 internal-error without the message.
 */
@Path(ApiV2.PATH + "/users/me/preferences")
@Tag(name = ApiV2.TAG_USERS, description = "The signed-in user's account and own settings.")
@Authenticated
public class PreferencesResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;
    private static final String WHO = " Requires a signed-in user with a linked VCell account, and acts on that "
            + "user's own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users "
            + "keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).";

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    PreferencesService preferencesService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "getMyPreferences", summary = "Get your preferences",
            description = "Returns all preferences stored for the signed-in user, sorted by key; an empty list if "
                    + "there are none." + WHO)
    @APIResponse(responseCode = "200", description = "The user's preferences.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Preferences.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Preferences getMyPreferences() throws DataAccessException {
        User user = callers.requireLinkedUser(securityIdentity);
        return PreferenceMapper.toDto(preferencesService.getPreferences(user));
    }

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "replaceMyPreferences", summary = "Replace your preferences",
            description = "Replaces all preferences of the signed-in user with the ones sent, in one transaction, "
                    + "and returns what is now stored (sorted by key). Preferences not in the request are removed; "
                    + "an empty list removes them all. Keys must be unique; keys and values must be non-empty and at "
                    + "most 128 and 4000 characters as stored (a single quote is stored as 6 characters); at most "
                    + "500 preferences." + WHO)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = Preferences.class)))
    @APIResponse(responseCode = "200", description = "The preferences now stored.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Preferences.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed (with errors[] naming each invalid "
            + "field: required, too-long, duplicate) or bad-request (unreadable body).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem request-too-large: more than 500 preferences.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the request body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Preferences replaceMyPreferences(Preferences preferences) throws DataAccessException {
        User user = callers.requireLinkedUser(securityIdentity);
        if (PreferenceMapper.exceedsSizeLimit(preferences)) {
            throw new ProblemException(ProblemType.REQUEST_TOO_LARGE,
                    "At most " + Preferences.MAX_PREFERENCES + " preferences can be stored.");
        }
        List<FieldError> errors = PreferenceMapper.validate(preferences);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some preferences are not valid.", errors);
        }
        preferencesService.replacePreferences(user, PreferenceMapper.toDomain(preferences));
        return PreferenceMapper.toDto(preferencesService.getPreferences(user));
    }
}
