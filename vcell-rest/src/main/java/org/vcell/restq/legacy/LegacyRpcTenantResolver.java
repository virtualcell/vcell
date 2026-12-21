package org.vcell.restq.legacy;

import io.quarkus.oidc.TenantResolver;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import org.vcell.restq.v0.gone.GoneV0Routes;

/**
 * Turns OIDC off for {@code /api/v0/rpc} ({@link LegacyRpcRefusalResource}). An 8.1 desktop sends its legacy access
 * token as {@code Authorization: Bearer}; that is not an Auth0 JWT, and with proactive authentication Quarkus would
 * answer such a call 401 before the resource could refuse it with the site's message. The tenant
 * {@value #DISABLED_TENANT} is configured with {@code tenant-enabled=false} (application.properties), and a disabled
 * tenant authenticates nobody: the call goes on anonymous.
 * <p>
 * The same goes for the v0 paths that serve no data ({@link GoneV0Routes#isUnauthenticated}): the routes answered
 * {@code 410 Gone} and {@code swversion} (#2658 step 4). An old desktop's legacy token gets the 410 or the version
 * there, not a 401. No path that serves data is listed. Every other path resolves to the default tenant (null).
 */
@ApplicationScoped
public class LegacyRpcTenantResolver implements TenantResolver {

	static final String DISABLED_TENANT = "legacy-rpc";

	@Override
	public String resolve(RoutingContext context) {
		String path = context.normalizedPath();
		return isLegacyRpcPath(path) || GoneV0Routes.isUnauthenticated(path) ? DISABLED_TENANT : null;
	}

	/** {@code /api/v0/rpc}, with or without a trailing slash. */
	static boolean isLegacyRpcPath(String normalizedPath) {
		return LegacyRpcRefusalResource.PATH.equals(normalizedPath)
				|| (LegacyRpcRefusalResource.PATH + "/").equals(normalizedPath);
	}
}
