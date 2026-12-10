package org.vcell.restq.v2.users;

import java.time.ZoneId;

import cbit.vcell.modeldb.UserIdentity;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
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
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.users.MyAccount;
import org.vcell.api.mapping.users.MyAccountMapper;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

/**
 * The signed-in caller's VCell account and roles: {@code GET /api/v2/users/me} (docs/api-v2-identity-events-design.md
 * §2-§4, decided 2026-12-09). Replaces v1 {@code GET /users/mappedUser} for its readers, and the caller's own part of
 * RPC B1 {@code getSpecialUsers}.
 *
 * <p>Access (the access-matrix test is {@code MyAccountResourceTest}): anonymous callers get 401
 * {@code not-authenticated}; a login with no linked VCell account gets 200 with {@code linked: false} (ID-4: the
 * answer to the question, not a refusal); a login linked to several VCell users gets 403 {@code forbidden}. Every
 * caller reads only their own account: the path names no user.
 *
 * <p>Roles come from VCell's database ({@code vc_specialusers}) through {@link AccessPolicy#rolesOf}, cached like
 * {@link AccessPolicy#isAdmin} (ID-8); no claim or role in the token is read (style §10.7). They are for display:
 * nothing is authorized from this answer.
 */
@Path(ApiV2.PATH + "/users/me")
@Tag(name = ApiV2.TAG_USERS)
@Authenticated
public class MyAccountResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    AccessPolicy accessPolicy;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "getMyAccount", summary = "Get your VCell account and roles",
            description = "Returns the VCell account linked to the signed-in login: its user id and name, when it was "
                    + "linked, and the VCell roles it holds. Roles come from VCell's database, never from a claim in "
                    + "the sign-in token; a change of roles shows within a minute. A login with no linked VCell account "
                    + "gets 200 with linked false and no roles. Anonymous callers get 401 (not-authenticated).")
    @APIResponse(responseCode = "200", description = "The caller's account, or linked false for a login with no linked "
            + "VCell account.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = MyAccount.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: the login is linked to more than one VCell "
            + "account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public MyAccount getMyAccount() throws DataAccessException {
        UserIdentity linked = callers.requireSignedInLinkedIdentity(securityIdentity);
        if (linked == null) {
            return MyAccount.notLinked();
        }
        User user = linked.user();
        // insertDate is the database's local time, read in this JVM's zone (UserIdentityTable)
        return MyAccountMapper.toDto(user,
                linked.insertDate() == null ? null : linked.insertDate().atZone(ZoneId.systemDefault()).toInstant(),
                accessPolicy.rolesOf(user));
    }
}
