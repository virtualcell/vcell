package org.vcell.restq.v2.auth;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.errors.exceptions.DataAccessWebException;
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

    /**
     * The VCell user linked to the signed-in caller.
     *
     * @throws ProblemException {@code not-authenticated} (401) for an anonymous caller;
     *                          {@code account-not-linked} (403) for a login with no linked VCell account
     */
    public User requireLinkedUser(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            // @Authenticated normally refuses these first; this keeps the method safe on its own
            throw new ProblemException(ProblemType.NOT_AUTHENTICATED, "Sign in to use this endpoint.");
        }
        User user;
        try {
            user = userRestService.getUserOrAnonymousFromIdentity(identity);
        } catch (DataAccessWebException e) {
            // a v1 exception type: not declared here, so SmallRye does not document v1's error body on v2
            throw new ProblemException(ProblemType.INTERNAL_ERROR, null, null, e);
        }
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
     * @throws ProblemException {@code internal-error} if the identity mapping cannot be read
     */
    public User optionalLinkedUser(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            return null;
        }
        try {
            return userRestService.getUserOrAnonymousFromIdentity(identity);
        } catch (DataAccessWebException e) {
            throw new ProblemException(ProblemType.INTERNAL_ERROR, null, null, e);
        }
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
