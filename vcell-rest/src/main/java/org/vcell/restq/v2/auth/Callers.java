package org.vcell.restq.v2.auth;

import java.util.List;

import cbit.vcell.modeldb.UserIdentity;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.errors.exceptions.DataAccessWebException;
import org.vcell.restq.errors.exceptions.NotAuthenticatedWebException;
import org.vcell.restq.services.UserRestService;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

/**
 * Resolves the VCell user behind an {@code /api/v2} request (docs/api-style-guide.md §10). The token
 * proves identity only (§10.7); the VCell user comes from VCell's database (the identity mapping), never
 * from a claim in the token.
 */
@ApplicationScoped
public class Callers {

    @Inject
    UserRestService userRestService;

    @Inject
    AccessPolicy accessPolicy;

    /** The detail of the {@code forbidden} problem for a login linked to more than one VCell user. */
    static final String LINKED_TO_SEVERAL_USERS = "This login is linked to more than one VCell account, so the server "
            + "cannot tell which one to act as. Unlink the accounts you do not use from this login, or contact VCell "
            + "support, then try again.";

    /**
     * The VCell user linked to the signed-in caller.
     *
     * @throws ProblemException {@code not-authenticated} (401) for an anonymous caller;
     *                          {@code account-not-linked} (403) for a login with no linked VCell account;
     *                          {@code forbidden} (403) for a login linked to more than one VCell user
     */
    public User requireLinkedUser(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            // @Authenticated normally refuses these first; this keeps the method safe on its own
            throw new ProblemException(ProblemType.NOT_AUTHENTICATED, "Sign in to use this endpoint.");
        }
        User user = linkedUser(identity);
        if (user == null) {
            throw new ProblemException(ProblemType.ACCOUNT_NOT_LINKED,
                    "This login is not linked to a VCell account. Link one, then try again.");
        }
        return user;
    }

    /**
     * The VCell user linked to the caller, for an endpoint that also admits anonymous callers (a public read): null for
     * an anonymous caller and for a login with no linked VCell account, which such an endpoint treats as anonymous
     * (docs/api-v2-run-control-design.md §2.4, "Unlinked login: as anonymous"). A token that is sent but invalid never
     * gets here: proactive authentication refuses it with 401 first.
     *
     * @throws ProblemException {@code forbidden} (403) for a login linked to more than one VCell user, which is not
     *                          treated as anonymous: the caller would silently lose access to their own private objects;
     *                          {@code internal-error} if the identity mapping cannot be read
     */
    public User optionalLinkedUser(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            return null;
        }
        return linkedUser(identity);
    }

    /**
     * The VCell user the identity mapping links to this login, or null if none (as
     * {@link UserRestService#getUserOrAnonymousFromIdentity}, whose bare {@code WebApplicationException} for a login
     * linked to several users would otherwise reach v2 as an unexplained {@code internal-error}, #2321). A login can be
     * linked to two users through v1 (registering a new user from a login that is already linked); the caller can
     * unlink one, so it is a {@code 4xx}, not a server fault.
     */
    private User linkedUser(SecurityIdentity identity) {
        UserIdentity linked = linkedIdentity(identity);
        return linked == null ? null : linked.user();
    }

    /**
     * The identity mapping row ({@code vc_useridentity}) that links the signed-in caller's login to a VCell user, or
     * null for a login with no linked VCell user ({@code GET /api/v2/users/me}, which answers that as {@code linked:
     * false}). Same rules as {@link #requireLinkedUser} otherwise.
     *
     * @throws ProblemException {@code not-authenticated} (401) for an anonymous caller; {@code forbidden} (403) for a
     *                          login linked to more than one VCell user; {@code internal-error} if the identity mapping
     *                          cannot be read
     */
    public UserIdentity requireSignedInLinkedIdentity(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            // @Authenticated normally refuses these first; this keeps the method safe on its own
            throw new ProblemException(ProblemType.NOT_AUTHENTICATED, "Sign in to use this endpoint.");
        }
        return linkedIdentity(identity);
    }

    private UserIdentity linkedIdentity(SecurityIdentity identity) {
        List<UserIdentity> identities;
        try {
            identities = userRestService.getUserIdentities(identity);
        } catch (NotAuthenticatedWebException e) {
            // a token with no subject or issuer: no linked user, as getUserOrAnonymousFromIdentity answers
            return null;
        } catch (DataAccessWebException e) {
            // a v1 exception type: not declared here, so SmallRye does not document v1's error body on v2
            throw new ProblemException(ProblemType.INTERNAL_ERROR, null, null, e);
        }
        if (identities == null || identities.isEmpty()) {
            return null;
        }
        if (identities.size() > 1) {
            throw new ProblemException(ProblemType.FORBIDDEN, LINKED_TO_SEVERAL_USERS);
        }
        return identities.get(0);
    }

    /**
     * Whether {@code user} is a VCell administrator. Delegates to {@link AccessPolicy#isAdmin}, the single admin check
     * of the {@code /api/v2} authorization code (listed in the database's {@code admins} special users, cached briefly;
     * no elevation for now, lead architect 2026-11-30), so this class makes no admin query of its own. Kept as the
     * entry point endpoints already use.
     */
    public boolean isAdmin(User user) throws DataAccessException {
        return accessPolicy.isAdmin(user);
    }

    /**
     * The VCell user linked to the signed-in caller, who must be a VCell administrator ({@link #isAdmin}: listed in the
     * database's {@code admins}; a role or claim in the token is never consulted).
     *
     * @throws ProblemException as {@link #requireLinkedUser}; {@code forbidden} (403) for a user who is not an
     *                          administrator; {@code internal-error} if the check cannot be read
     */
    public User requireAdmin(SecurityIdentity identity) {
        User user = requireLinkedUser(identity);
        boolean admin;
        try {
            admin = isAdmin(user);
        } catch (DataAccessException e) {
            throw new ProblemException(ProblemType.INTERNAL_ERROR, null, null, e);
        }
        if (!admin) {
            throw new ProblemException(ProblemType.FORBIDDEN, "Only VCell administrators may use this endpoint.");
        }
        return user;
    }
}
