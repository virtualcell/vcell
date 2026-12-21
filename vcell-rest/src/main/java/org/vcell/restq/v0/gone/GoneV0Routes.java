package org.vcell.restq.v0.gone;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The {@code /api/v0} routes vcell-api served that are not ported to vcell-rest (#2658 step 4). Each is answered
 * {@code 410 Gone} for every HTTP method, with a one-line plain-text message naming what replaces it. The
 * {@code startSimulation} and {@code stopSimulation} messages are vcell-api's own, byte for byte (its
 * {@code BiomodelSimulationStartServerResource} and {@code BiomodelSimulationStopServerResource}).
 * <p>
 * vcell-api's Restlet router matched routes by prefix, so {@code /api/v0/login/anything} reached the login route as
 * well. Here the directory-like routes ({@code webapp}, {@code scripts}, {@code n5data}) are matched by prefix. The
 * rest are matched exactly, with or without a trailing slash.
 */
public final class GoneV0Routes {

	public static final String PREFIX = "/api/v0";

	/** vcell-api's {@code BiomodelSimulationStartServerResource.GONE_MESSAGE}. */
	static final String START_SIMULATION = "v0 startSimulation has been removed; start simulations with /api/v2 run control: POST /api/v2/simulations/{simulationId}/runs";
	/** vcell-api's {@code BiomodelSimulationStopServerResource.GONE_MESSAGE}. */
	static final String STOP_SIMULATION = "v0 stopSimulation has been removed; stop simulations with /api/v2 run control: POST /api/v2/simulations/{simulationId}/runs/{runId}/stop";
	static final String SAVE_SIMULATION = "v0 simulation save has been removed; change and save simulations in the VCell desktop";
	static final String SIGN_IN = "v0 sign-in has been removed; sign in with your VCell account on the VCell web site or in the VCell desktop";
	static final String WEB_APP = "the v0 web app has been removed; use the VCell web site";
	static final String ADMIN = "v0 admin reports have been removed; see GET /api/v2/admin/simulation-jobs and GET /api/v1/admin/usage";
	static final String N5_DATA = "v0 n5data has been removed; export simulation results with the VCell desktop or /api/v1/export";

	private static final Pattern SIMULATION_ACTION =
			Pattern.compile("^/api/v0/biomodel/[^/]+/simulation/[^/]+/(startSimulation|stopSimulation|save)/?$");

	/** Matched exactly (with or without a trailing slash). */
	private static final Map<String, String> EXACT = Map.ofEntries(
			Map.entry("login", SIGN_IN),
			Map.entry("loginform", SIGN_IN),
			Map.entry("logout", SIGN_IN),
			Map.entry("registrationform", SIGN_IN),
			Map.entry("newuser", SIGN_IN),
			Map.entry("newuserverify", SIGN_IN),
			Map.entry("lostpassword", SIGN_IN),
			Map.entry("access_token", SIGN_IN),
			Map.entry("auth/user", SIGN_IN),
			Map.entry("admin/jobs", ADMIN),
			Map.entry("admin/stats", ADMIN));

	/** Matched with everything below them. */
	private static final List<Map.Entry<String, String>> TREES = List.of(
			Map.entry("webapp", WEB_APP),
			Map.entry("scripts", WEB_APP),
			Map.entry("n5data", N5_DATA));

	private GoneV0Routes() {
	}

	/** The 410 message for a request path (no query string), or null when the path is not a gone route. */
	public static String messageFor(String path) {
		if (path == null || !path.startsWith(PREFIX + "/")) {
			return null;
		}
		var action = SIMULATION_ACTION.matcher(path);
		if (action.matches()) {
			return switch (action.group(1)) {
				case "startSimulation" -> START_SIMULATION;
				case "stopSimulation" -> STOP_SIMULATION;
				default -> SAVE_SIMULATION;
			};
		}
		String rest = path.substring(PREFIX.length() + 1);
		String exact = EXACT.get(rest.endsWith("/") ? rest.substring(0, rest.length() - 1) : rest);
		if (exact != null) {
			return exact;
		}
		for (Map.Entry<String, String> tree : TREES) {
			if (rest.equals(tree.getKey()) || rest.startsWith(tree.getKey() + "/")) {
				return tree.getValue();
			}
		}
		return null;
	}

	/**
	 * The paths that serve no data and need no caller: the gone routes, {@code swversion}, and the bare
	 * {@code /api/v0}. An 8.1 desktop sends its legacy token as a bearer token, which is not an Auth0 JWT. OIDC is
	 * turned off on these paths ({@code LegacyRpcTenantResolver}), so that caller gets the 410 or the version, not a
	 * 401.
	 */
	public static boolean isUnauthenticated(String path) {
		return messageFor(path) != null || SwVersionResource.isSwVersionPath(path);
	}
}
