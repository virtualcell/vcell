package org.vcell.restq.v0.gone;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * #2658 step 4: the vcell-api routes that are not ported answer {@code 410 Gone} with a plain-text message, for every
 * method, and for an old desktop's legacy (non-JWT) bearer token too. {@code /swversion} answers the version as
 * vcell-api did. Negative controls: neighbouring paths that are not gone, and {@code /api/v0/rpc}, keep their own
 * answers.
 */
@QuarkusTest
public class GoneV0RoutesTest {

	/** An 8.1 desktop's legacy access token: not an Auth0 JWT. */
	static final String LEGACY_BEARER = "Bearer an-8.1-legacy-access-token";

	static final String TEXT_PLAIN_UTF8 = "text/plain;charset=UTF-8";

	record Gone(String method, String path, String message) {
	}

	static final List<Gone> GONE = List.of(
			new Gone("POST", "/api/v0/biomodel/123/simulation/456/startSimulation", GoneV0Routes.START_SIMULATION),
			new Gone("POST", "/api/v0/biomodel/123/simulation/456/stopSimulation", GoneV0Routes.STOP_SIMULATION),
			new Gone("POST", "/api/v0/biomodel/123/simulation/456/save", GoneV0Routes.SAVE_SIMULATION),
			new Gone("GET", "/api/v0/biomodel/123/simulation/456/startSimulation", GoneV0Routes.START_SIMULATION),
			new Gone("GET", "/api/v0/login", GoneV0Routes.SIGN_IN),
			new Gone("POST", "/api/v0/login", GoneV0Routes.SIGN_IN),
			new Gone("GET", "/api/v0/loginform", GoneV0Routes.SIGN_IN),
			new Gone("GET", "/api/v0/logout", GoneV0Routes.SIGN_IN),
			new Gone("GET", "/api/v0/registrationform", GoneV0Routes.SIGN_IN),
			new Gone("POST", "/api/v0/newuser", GoneV0Routes.SIGN_IN),
			new Gone("GET", "/api/v0/newuserverify", GoneV0Routes.SIGN_IN),
			new Gone("POST", "/api/v0/lostpassword", GoneV0Routes.SIGN_IN),
			new Gone("GET", "/api/v0/access_token", GoneV0Routes.SIGN_IN),
			new Gone("GET", "/api/v0/auth/user", GoneV0Routes.SIGN_IN),
			new Gone("GET", "/api/v0/webapp/index.html", GoneV0Routes.WEB_APP),
			new Gone("GET", "/api/v0/webapp", GoneV0Routes.WEB_APP),
			new Gone("GET", "/api/v0/scripts/x.js", GoneV0Routes.WEB_APP),
			new Gone("GET", "/api/v0/admin/jobs", GoneV0Routes.ADMIN),
			new Gone("GET", "/api/v0/admin/stats", GoneV0Routes.ADMIN),
			new Gone("GET", "/api/v0/n5data/123/info", GoneV0Routes.N5_DATA),
			new Gone("GET", "/api/v0/n5data/123/export", GoneV0Routes.N5_DATA),
			new Gone("DELETE", "/api/v0/n5data/123/export", GoneV0Routes.N5_DATA));

	static Response call(String method, String path, String authorization) {
		var request = given().redirects().follow(false);
		if (authorization != null) {
			request = request.header("Authorization", authorization);
		}
		return request.when().request(method, path);
	}

	@Test
	public void everyGoneRouteAnswers410WithItsMessage() {
		for (Gone g : GONE) {
			Response r = call(g.method(), g.path(), null);
			assertEquals(410, r.statusCode(), g.toString());
			assertEquals(TEXT_PLAIN_UTF8, r.contentType().replace(" ", ""), g.toString());
			assertEquals(g.message(), r.asString(), g.toString());
		}
	}

	@Test
	public void aLegacyBearerTokenGetsThe410NotA401() {
		for (Gone g : GONE) {
			Response r = call(g.method(), g.path(), LEGACY_BEARER);
			assertEquals(410, r.statusCode(), g.toString());
			assertEquals(g.message(), r.asString(), g.toString());
		}
	}

	@Test
	public void swversionAnswersTheVersionAsPlainText() {
		for (String path : new String[]{"/swversion", "/api/v0/swversion", "/api/v0/", "/api/v0"}) {
			for (String auth : new String[]{null, LEGACY_BEARER}) {
				Response r = call("GET", path, auth);
				assertEquals(200, r.statusCode(), path + " " + auth);
				assertEquals(TEXT_PLAIN_UTF8, r.contentType().replace(" ", ""), path);
				assertEquals("8.0.0", r.asString(), path); // %test vcell.softwareVersion
			}
		}
	}

	@Test
	public void negativeControl_neighboursAreNotGone() {
		assertNotEquals(410, call("GET", "/api/v0/loginx", null).statusCode());
		assertNotEquals(410, call("GET", "/api/v0/biomodel/123/simulation/456/run", null).statusCode());
	}

	@Test
	public void theRpcRefusalPathIsUntouched() {
		// with the refusal switch off (the test default), /api/v0/rpc is the route-absent 404, not a 410
		Response r = given().header("Authorization", LEGACY_BEARER).header("method", "getPreferences")
				.contentType("application/octet-stream").body(new byte[]{1, 2, 3}).when().post("/api/v0/rpc");
		assertEquals(404, r.statusCode());
	}
}
