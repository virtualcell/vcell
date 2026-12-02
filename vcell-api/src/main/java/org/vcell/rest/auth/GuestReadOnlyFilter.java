package org.vcell.rest.auth;

import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.restlet.Context;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.Restlet;
import org.restlet.data.MediaType;
import org.restlet.data.Method;
import org.restlet.data.Status;
import org.restlet.routing.Filter;
import org.vcell.rest.VCellApiApplication;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;

/**
 * The guest account ({@link User#VCELL_GUEST}, shared by every "Login as Guest" desktop) is read-only on the legacy
 * API. One check for every route, so a new endpoint is covered without doing anything:
 * <ul>
 * <li>{@link Mode#REFUSE_GUEST_WRITES}, in front of the whole router: a guest's request with any method other than
 * GET, HEAD or OPTIONS is refused, except on the routes named as handling the guest themselves (the RPC endpoint,
 * whose per-method allowlist is in {@code RpcRestlet}).</li>
 * <li>{@link Mode#REFUSE_GUEST}, attached in front of a single route whose GET changes something (an export): the
 * guest is refused whatever the method.</li>
 * </ul>
 * The guest is refused with 401, the status the v0 write endpoints already answer to a caller who may not do the
 * operation. Browsing (GET) keeps working for the guest, as old desktops use it.
 *
 * <p>The caller is looked up as the endpoints look it up ({@link VCellApiApplication#lookupApiAccessToken}, bearer
 * token first, then cookie), and only for a request this filter could refuse: GETs on the open routes cost nothing.
 * A guest token is refused whatever its expiry or status. If the lookup fails, such a request is refused with 503
 * (fail closed) rather than passed on as anonymous, since the endpoint's own lookup might then succeed.
 *
 * <p>The method checked is the request's method after Restlet's {@link org.restlet.service.TunnelService} has
 * applied any method override, because the application runs its tunnel filter before this one.
 */
public final class GuestReadOnlyFilter extends Filter {
	private static final Logger lg = LogManager.getLogger(GuestReadOnlyFilter.class);

	public enum Mode {
		/** Refuse the guest's non-read methods, except on the exempt paths. */
		REFUSE_GUEST_WRITES,
		/** Refuse the guest whatever the method (a route whose GET has an effect). */
		REFUSE_GUEST
	}

	private static final Set<Method> READ_METHODS = Set.of(Method.GET, Method.HEAD, Method.OPTIONS);

	private final VCellApiApplication application;
	private final Mode mode;
	private final Set<String> exemptPaths;

	/**
	 * @param exemptPaths request paths (exactly, without query) that handle the guest themselves; only used with
	 *                    {@link Mode#REFUSE_GUEST_WRITES}. A path that only resembles one (other case, encoding,
	 *                    trailing slash) is not exempt, so a mismatch refuses rather than lets through.
	 */
	public GuestReadOnlyFilter(Context context, VCellApiApplication application, Mode mode, Set<String> exemptPaths, Restlet next) {
		super(context, next);
		this.application = application;
		this.mode = mode;
		this.exemptPaths = Set.copyOf(exemptPaths);
	}

	@Override
	protected int beforeHandle(Request request, Response response) {
		if (!mayRefuse(request)) {
			return CONTINUE;
		}
		ApiAccessToken token;
		try {
			token = application.lookupApiAccessToken(request.getChallengeResponse());
		} catch (Exception e) {
			// fail closed: a request this check could refuse is not let through as anonymous when the caller is unknown
			lg.warn("could not look up the caller's token, refusing {} {}: {}", request.getMethod(),
					request.getResourceRef().getPath(), e.getMessage());
			response.setStatus(Status.SERVER_ERROR_SERVICE_UNAVAILABLE, "could not check the caller's account");
			response.setEntity("could not check the caller's account, try again later", MediaType.TEXT_PLAIN);
			return STOP;
		}
		if (token == null || token.getUser() == null || !User.isGuest(token.getUser().getName())) {
			return CONTINUE;
		}
		String operation = request.getMethod() + " " + request.getResourceRef().getPath();
		lg.info("guest account refused (read-only on the legacy API): {}", operation);
		response.setStatus(Status.CLIENT_ERROR_UNAUTHORIZED, "the guest account is read-only");
		response.setEntity(User.createGuestErrorMessage(operation), MediaType.TEXT_PLAIN);
		return STOP;
	}

	private boolean mayRefuse(Request request) {
		if (mode == Mode.REFUSE_GUEST) {
			return true;
		}
		if (READ_METHODS.contains(request.getMethod())) {
			return false;
		}
		String path = request.getResourceRef() == null ? null : request.getResourceRef().getPath();
		return path == null || !exemptPaths.contains(path);
	}
}
