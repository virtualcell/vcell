package org.vcell.restq.v2.auth;

import java.sql.SQLException;
import java.util.Arrays;

import cbit.vcell.modeldb.AdminDBTopLevel;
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
 * from a claim in the token.
 */
@ApplicationScoped
public class Callers {

    @Inject
    UserRestService userRestService;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    private volatile AdminDBTopLevel adminDb;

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
     * Whether {@code user} is a VCell administrator: listed in the database's {@code admins} special users, matched
     * by user key (style §10.7; docs/database-design-patterns.md, "Administrative operations"), never from a token
     * claim. Read on every call, so a revoked admin loses the role at once.
     *
     * <p><b>Every admin check of {@code /api/v2} goes through this method</b> (lead architect, 2026-11-30: "admin"
     * means listed in {@code admins}, with no elevation for now), so that a later requirement, such as an elevation
     * step or the {@code SecurityIdentityAugmentor} of §10.7, is added in one place.
     */
    public boolean isAdmin(User user) throws DataAccessException {
        if (user == null || user.getID() == null) {
            return false;
        }
        try {
            SpecialUser specialUser = adminDb().getUser(user.getName(), true);
            return specialUser != null
                    && specialUser.getID().equals(user.getID())
                    && specialUser.getMySpecials() != null
                    && Arrays.asList(specialUser.getMySpecials()).contains(SpecialUser.SPECIAL_CLAIM.admins);
        } catch (SQLException e) {
            throw new DataAccessException("reading the admins special users failed", e);
        }
    }

    private AdminDBTopLevel adminDb() throws SQLException {
        AdminDBTopLevel db = adminDb;
        if (db == null) {
            db = new AdminDBTopLevel(agroalConnectionFactory);
            adminDb = db;
        }
        return db;
    }
}
