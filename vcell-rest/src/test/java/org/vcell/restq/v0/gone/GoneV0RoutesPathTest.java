package org.vcell.restq.v0.gone;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #2658 step 4, without a server: which paths are gone and with which message, and which paths OIDC is turned off on
 * (only those that serve no data). {@link GoneV0RoutesTest} checks the same routes over HTTP.
 */
public class GoneV0RoutesPathTest {

	@Test
	public void startAndStopKeepVcellApisExactMessages() {
		assertEquals("v0 startSimulation has been removed; start simulations with /api/v2 run control: "
				+ "POST /api/v2/simulations/{simulationId}/runs", GoneV0Routes.START_SIMULATION);
		assertEquals("v0 stopSimulation has been removed; stop simulations with /api/v2 run control: "
				+ "POST /api/v2/simulations/{simulationId}/runs/{runId}/stop", GoneV0Routes.STOP_SIMULATION);
	}

	@Test
	public void goneRoutesAndTheirMessages() {
		assertEquals(GoneV0Routes.START_SIMULATION, GoneV0Routes.messageFor("/api/v0/biomodel/1/simulation/2/startSimulation"));
		assertEquals(GoneV0Routes.STOP_SIMULATION, GoneV0Routes.messageFor("/api/v0/biomodel/1/simulation/2/stopSimulation/"));
		assertEquals(GoneV0Routes.SAVE_SIMULATION, GoneV0Routes.messageFor("/api/v0/biomodel/1/simulation/2/save"));
		for (String p : new String[]{"login", "loginform", "logout", "registrationform", "newuser", "newuserverify",
				"lostpassword", "access_token", "auth/user", "login/"}) {
			assertEquals(GoneV0Routes.SIGN_IN, GoneV0Routes.messageFor("/api/v0/" + p), p);
		}
		assertEquals(GoneV0Routes.ADMIN, GoneV0Routes.messageFor("/api/v0/admin/jobs"));
		assertEquals(GoneV0Routes.ADMIN, GoneV0Routes.messageFor("/api/v0/admin/stats"));
		assertEquals(GoneV0Routes.WEB_APP, GoneV0Routes.messageFor("/api/v0/webapp"));
		assertEquals(GoneV0Routes.WEB_APP, GoneV0Routes.messageFor("/api/v0/scripts/a/b.js"));
		assertEquals(GoneV0Routes.N5_DATA, GoneV0Routes.messageFor("/api/v0/n5data/123/export"));
	}

	@Test
	public void negativeControl_neighboursAreNotGone() {
		for (String path : new String[]{"/api/v0/loginx", "/api/v0/login/x", "/api/v0/admin", "/api/v0/admin/other",
				"/api/v0/webappx", "/api/v0/n5datax", "/api/v0/biomodel/123/simulation/456",
				"/api/v0/biomodel/123/simulation/456/run", "/api/v0/biomodel/123/simulation/456/save/x",
				"/api/v0/biomodel", "/api/v0/publication", "/api/v0/simdata/1", "/api/v1/login", "/api/v0",
				"/api/v0/", "/api/v0/rpc", "/login", "/api/v2/admin/simulation-jobs", "", null}) {
			assertNull(GoneV0Routes.messageFor(path), String.valueOf(path));
		}
	}

	@Test
	public void onlyNoDataPathsAreUnauthenticated() {
		for (String p : new String[]{"/api/v0/login", "/api/v0/n5data/1/info", "/api/v0/swversion", "/swversion",
				"/api/v0", "/api/v0/"}) {
			assertTrue(GoneV0Routes.isUnauthenticated(p), p);
		}
		for (String dataPath : new String[]{"/api/v0/biomodel", "/api/v0/biomodel/123", "/api/v0/publication",
				"/api/v0/simdata/1", "/api/v0/simstatus", "/api/v1/users/me", "/api/v2/version", "/", ""}) {
			assertFalse(GoneV0Routes.isUnauthenticated(dataPath), dataPath);
		}
	}
}
