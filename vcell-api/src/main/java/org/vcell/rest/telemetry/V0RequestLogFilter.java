package org.vcell.rest.telemetry;

import java.util.Set;

import org.restlet.Application;
import org.restlet.Context;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.Restlet;
import org.restlet.data.Status;
import org.restlet.representation.Representation;
import org.restlet.resource.ResourceException;
import org.restlet.routing.Filter;
import org.restlet.service.StatusService;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.resource.ClientIdentification;

/**
 * Wraps the whole {@code /api/v0} service and writes one {@link V0RequestLogLine} per request, after the
 * request is handled. The route template comes from {@link RouteRecordingRouter}; the user comes from the
 * token verifiers ({@link #recordUser}), so logging costs no database call. Routes named as logging their own
 * line are left out (none since the RPC endpoint was removed, plan §5.1.2 item 3, D-26).
 */
public class V0RequestLogFilter extends Filter {

	/** Request attribute holding the matched route template. */
	public static final String ROUTE_ATTRIBUTE = "org.vcell.rest.telemetry.route";
	/** Request attribute holding the name of the user whose token was verified. */
	static final String USER_ATTRIBUTE = "org.vcell.rest.telemetry.user";

	private final Set<String> excludedRoutes;
	private final Set<String> polledRoutes;
	private final PollLogAggregator pollAggregator;

	/** @param excludedRoutes route templates that are not logged here (they log their own line) */
	public V0RequestLogFilter(Context context, Restlet next, Set<String> excludedRoutes) {
		this(context, next, excludedRoutes, Set.of(), null);
	}

	/**
	 * @param excludedRoutes route templates that are not logged here (they log their own line)
	 * @param polledRoutes route templates polled so often that their lines go through {@code pollAggregator}
	 *                     (at most one line per caller and client version per window); every other route
	 *                     gets one line per request
	 */
	public V0RequestLogFilter(Context context, Restlet next, Set<String> excludedRoutes,
							  Set<String> polledRoutes, PollLogAggregator pollAggregator) {
		super(context, next);
		this.excludedRoutes = Set.copyOf(excludedRoutes);
		this.polledRoutes = pollAggregator == null ? Set.of() : Set.copyOf(polledRoutes);
		this.pollAggregator = pollAggregator;
	}

	/**
	 * Remembers, for the log line, the user of a token that a verifier has just accepted. An expired or
	 * invalidated token is not a user: the resources then treat the call as anonymous too.
	 */
	public static void recordUser(Request request, ApiAccessToken token) {
		if (request == null || token == null || token.getUser() == null
				|| token.isExpired() || token.getStatus() == ApiAccessToken.AccessTokenStatus.invalidated) {
			return;
		}
		request.getAttributes().put(USER_ATTRIBUTE, token.getUser().getName());
	}

	@Override
	protected int doHandle(Request request, Response response) {
		V0RequestLogLine line = new V0RequestLogLine(System.nanoTime());
		Throwable thrown = null;
		try {
			return super.doHandle(request, response);
		} catch (RuntimeException | Error e) {
			thrown = e;
			throw e;
		} finally {
			write(line, request, response, thrown);
		}
	}

	/**
	 * The status Restlet answers for an exception that escaped the handler: the application's status
	 * service maps it ({@link StatusService#toStatus}), so a {@link ResourceException} keeps its own status.
	 */
	int statusFor(Throwable thrown, Request request, Response response) {
		try {
			Application app = getApplication();
			StatusService statusService = app == null ? null : app.getStatusService();
			Status status = statusService == null ? null : statusService.toStatus(thrown, request, response);
			if (status != null) {
				return status.getCode();
			}
		} catch (RuntimeException e) {
			// fall through to the default mapping
		}
		if (thrown instanceof ResourceException && ((ResourceException) thrown).getStatus() != null) {
			return ((ResourceException) thrown).getStatus().getCode();
		}
		return Status.SERVER_ERROR_INTERNAL.getCode();
	}

	/** Fills and writes the line. Never throws: telemetry must not break a request. */
	void write(V0RequestLogLine line, Request request, Response response, Throwable thrown) {
		try {
			Object route = request.getAttributes().get(ROUTE_ATTRIBUTE);
			if (route != null && excludedRoutes.contains(route.toString())) {
				return;
			}
			line.method(request.getMethod() == null ? null : request.getMethod().getName())
					.route(route == null ? null : route.toString())
					.client(request.getHeaders().getFirstValue(ClientIdentification.CLIENT_HEADER, true),
							request.getHeaders().getFirstValue(ClientIdentification.VERSION_HEADER, true),
							request.getClientInfo() == null ? null : request.getClientInfo().getAgent());
			Object userName = request.getAttributes().get(USER_ATTRIBUTE);
			if (userName != null) {
				line.user(userName.toString(), User.isGuest(userName.toString()));
			}
			if (thrown != null) {
				line.failed(thrown).finish(statusFor(thrown, request, response), -1);
			} else {
				Status status = response.getStatus();
				Representation entity = response.getEntity();
				long bytes = entity == null ? 0 : entity.getSize(); // -1 (unknown) for a streamed entity
				line.finish(status == null ? -1 : status.getCode(), bytes);
			}
			if (route != null && polledRoutes.contains(route.toString())) {
				pollAggregator.record(line);
			} else {
				line.log();
			}
		} catch (RuntimeException e) {
			V0RequestLogLine.lg.debug("v0 request telemetry failed: " + e.getMessage());
		}
	}
}
