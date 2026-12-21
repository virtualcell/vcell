package org.vcell.restq.v0.health;

import com.google.gson.Gson;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.restq.v0.health.V0HealthCanary.HealthEvent;
import org.vcell.restq.v0.health.V0HealthCanary.NagiosStatus;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /api/v0/health}, ported from vcell-api's {@code HealthRestlet} (#2658 step 3) with the same answers, so
 * the monitors that read it keep working when {@code /api/v0} moves to vcell-rest:
 * <ul>
 *   <li>{@code ?check=sim[&status_timestamp=<ms>]}: {@code 200}, the canary's {@link NagiosStatus} as JSON;</li>
 *   <li>{@code ?check=all[&start_timestamp=<ms>][&end_timestamp=<ms>]}: {@code 200}, the canary's events in that window
 *       (default: the last two hours), newest first;</li>
 *   <li>anything else, or a timestamp that is not a number: {@code 500}, {@code text/plain},
 *       {@code failed to retrieve system health: <reason>}.</li>
 * </ul>
 * Parameter names are matched in any case, and the {@code check} value too, as Restlet did. Anonymous. Hidden from
 * the OpenAPI spec: a compatibility route, not part of the API (style guide; #2658).
 */
@Path("/api/v0/health")
public class V0HealthResource {
	private static final Logger lg = LogManager.getLogger(V0HealthResource.class);

	static final String CHECK = "check";
	static final String CHECK_SIM = "sim";
	static final String CHECK_ALL = "all";
	static final String STATUS_TIMESTAMP = "status_timestamp";
	static final String START_TIMESTAMP = "start_timestamp";
	static final String END_TIMESTAMP = "end_timestamp";

	static final String JSON = "application/json; charset=UTF-8";
	static final String TEXT = "text/plain; charset=UTF-8";

	@Inject
	V0HealthCanary canary;

	@GET
	@PermitAll
	@Operation(hidden = true)
	public Response health(@Context UriInfo uriInfo) {
		try {
			MultivaluedMap<String, String> query = uriInfo.getQueryParameters();
			String check = first(query, CHECK);
			boolean sim = CHECK_SIM.equalsIgnoreCase(check);
			boolean all = CHECK_ALL.equalsIgnoreCase(check);
			if (!sim && !all) {
				throw new RuntimeException("expecting /health?" + CHECK + "=(" + CHECK_SIM + "|" + CHECK_ALL + ")"
						+ "[&" + START_TIMESTAMP + "=<start_ms>]"
						+ "[&" + END_TIMESTAMP + "=<end_ms>]"
						+ "[&" + STATUS_TIMESTAMP + "=<status_ms>]");
			}
			long now = System.currentTimeMillis();
			long statusTimestamp = longOr(first(query, STATUS_TIMESTAMP), now);        // the current status
			long startTimestamp = longOr(first(query, START_TIMESTAMP), now - (2 * 60 * 60 * 1000)); // two hours ago
			long endTimestamp = longOr(first(query, END_TIMESTAMP), now);              // up to now

			Gson gson = new Gson();
			if (all) {
				List<HealthEvent> events = new java.util.ArrayList<>(List.of(canary.query(startTimestamp, endTimestamp)));
				Collections.reverse(events);
				return Response.ok(gson.toJson(events.toArray(new HealthEvent[0])), JSON).build();
			}
			NagiosStatus status = canary.getRunsimStatus(statusTimestamp);
			return Response.ok(gson.toJson(status), JSON).build();
		} catch (Exception e) {
			lg.error(e.getMessage(), e);
			return Response.serverError().entity("failed to retrieve system health: " + e.getMessage()).type(TEXT).build();
		}
	}

	/** The first value of a query parameter, its name matched in any case (as Restlet's {@code getFirstValue(name, true)}). */
	static String first(MultivaluedMap<String, String> query, String name) {
		for (Map.Entry<String, List<String>> e : query.entrySet()) {
			if (e.getKey().equalsIgnoreCase(name) && e.getValue() != null && !e.getValue().isEmpty()) {
				return e.getValue().get(0);
			}
		}
		return null;
	}

	private static long longOr(String value, long otherwise) {
		return value == null ? otherwise : Long.parseLong(value);
	}
}
