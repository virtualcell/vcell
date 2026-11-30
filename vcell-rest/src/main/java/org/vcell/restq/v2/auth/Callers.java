package org.vcell.restq.v2.auth;

import java.util.Map;
import java.util.TreeMap;

import cbit.vcell.modeldb.DatabaseServerImpl;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.errors.exceptions.DataAccessWebException;
import org.vcell.restq.services.UserRestService;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;

/**
 * Resolves the VCell user behind an {@code /api/v2} request (docs/api-style-guide.md §10). The token
 * proves identity only (§10.7); the VCell user comes from VCell's database (the identity mapping), never
 * from a claim in the token. Roles come from VCell's database too: administrators are the {@code admins} entries
 * of the special-users table (docs/database-design-patterns.md, "Administrative operations"; run-control design
 * §2.4), until the role augmentor of §10.7 item 2 exists.
 */
@ApplicationScoped
public class Callers {

    @Inject
    UserRestService userRestService;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    private volatile DatabaseServerImpl databaseServer;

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
     * The VCell user linked to the signed-in caller, who must be a VCell administrator: listed as {@code admins} in
     * the database's special users, looked up for this request. A role or claim in the token is never consulted.
     *
     * @throws ProblemException as {@link #requireLinkedUser}; {@code forbidden} (403) for a user who is not an
     *                          administrator
     */
    public User requireAdmin(SecurityIdentity identity) {
        User user = requireLinkedUser(identity);
        if (!isAdmin(user)) {
            throw new ProblemException(ProblemType.FORBIDDEN, "Only VCell administrators may use this endpoint.");
        }
        return user;
    }

    private boolean isAdmin(User user) {
        Map<SpecialUser.SPECIAL_CLAIM, TreeMap<User, String>> specialUsers;
        try {
            specialUsers = databaseServer().getSpecialUsers(user);
        } catch (DataAccessException e) {
            throw new ProblemException(ProblemType.INTERNAL_ERROR, null, null, e);
        }
        TreeMap<User, String> admins = specialUsers.get(SpecialUser.SPECIAL_CLAIM.admins);
        if (admins == null || user.getID() == null) {
            return false;
        }
        for (User admin : admins.keySet()) {
            if (user.getID().equals(admin.getID())) {
                return true;
            }
        }
        return false;
    }

    private DatabaseServerImpl databaseServer() throws DataAccessException {
        DatabaseServerImpl server = databaseServer;
        if (server == null) {
            server = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
            databaseServer = server;
        }
        return server;
    }
}
