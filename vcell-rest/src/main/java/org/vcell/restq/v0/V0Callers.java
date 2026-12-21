package org.vcell.restq.v0;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.vcell.restq.errors.exceptions.DataAccessWebException;
import org.vcell.restq.services.UserRestService;
import org.vcell.util.document.User;

/**
 * The caller of a ported {@code /api/v0} route (#2658): the VCell user of the request's Auth0 identity, as everywhere in
 * vcell-rest, or null for anonymous. An identity not linked to a VCell account reads as anonymous, as vcell-api's
 * {@code ignoreInvalidCredentials} did. The legacy v0 token is not accepted (decided with #2658).
 */
@ApplicationScoped
public class V0Callers {

	@Inject
	SecurityIdentity securityIdentity;

	@Inject
	UserRestService userRestService;

	public User caller() {
		try {
			return userRestService.getUserOrAnonymousFromIdentity(securityIdentity);
		} catch (DataAccessWebException e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}
}
