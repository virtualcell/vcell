package org.vcell.restq.legacy;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

/**
 * {@code POST /api/v0/rpc} as an 8.1 desktop sends it, with the refusal switch on: its legacy token as a bearer token
 * (not a JWT), the {@code Method} header, and a body this server never reads. The refusal is byte for byte what
 * vcell-api sent ({@link LegacyClientRefusalTest}'s oracle). Negative controls: another method, an 8.3 desktop and a
 * call without a method get the route-absent {@code 404}; {@link LegacyRpcRefusalOffTest} has the switch off.
 */
@QuarkusTest
@TestProfile(LegacyRpcRefusalResourceTest.RefusalOn.class)
public class LegacyRpcRefusalResourceTest {

	public static class RefusalOn implements QuarkusTestProfile {
		@Override
		public Map<String, String> getConfigOverrides() {
			// surrounding white space and a control character, which the cleaning removes
			return Map.of(PropertyLoader.legacyClientRefusalMessage, "  " + LegacyClientRefusalTest.MESSAGE + "\u0007 ");
		}
	}

	/** Not a serialized RPC body: if the server read it, it would fail. */
	static final byte[] UNREADABLE_BODY = {0x01, 0x02, 0x03, (byte) 0xff};

	static Response rpc(String method, String clientVersion) {
		var request = given()
				.header("Authorization", "Bearer an-8.1-legacy-access-token")
				.header("username", "alice")
				.header("destination", "DbRequestQueue")
				.header("compressed", "zip")
				.contentType("application/octet-stream")
				.body(UNREADABLE_BODY);
		if (method != null) {
			request = request.header("method", method);
		}
		if (clientVersion != null) {
			request = request.header("VCell-Client-Version", clientVersion);
		}
		return request.when().post("/api/v0/rpc");
	}

	@Test
	public void an81LoginGetsExactlyTheBytesVcellApiSent() throws Exception {
		long before = LegacyClientRefusal.refusalCount();
		Response response = rpc("getPreferences", null);
		assertEquals(500, response.statusCode());
		assertEquals("application/octet-stream", response.contentType());
		byte[] body = response.asByteArray();
		assertArrayEquals(LegacyClientRefusalTest.asVcellApiSentIt(LegacyClientRefusalTest.MESSAGE), body);
		assertArrayEquals(LegacyClientRefusalTest.golden(), LegacyClientRefusalTest.inflate(body));
		assertEquals(before + 1, LegacyClientRefusal.refusalCount(), "one logged refusal");
	}

	@Test
	public void an81VersionHeaderIsRefusedToo() throws Exception {
		Response response = rpc("getPreferences", "Rel_Version_8.1.9_build_3");
		assertEquals(500, response.statusCode());
		assertArrayEquals(LegacyClientRefusalTest.golden(), LegacyClientRefusalTest.inflate(response.asByteArray()));
	}

	@Test
	public void negativeControl_otherMethodsAnd83DesktopsAndNoMethodAre404() {
		long before = LegacyClientRefusal.refusalCount();
		assertEquals(404, rpc("getBioModelXML", null).statusCode());
		assertEquals(404, rpc("getPreferences", "Rel_Version_8.3.5_build_2").statusCode());
		assertEquals(404, rpc(null, null).statusCode());
		assertEquals(before, LegacyClientRefusal.refusalCount(), "nothing logged as a refusal");
	}

	@Test
	public void negativeControl_theBearerTokenIsStillCheckedElsewhere() {
		// the disabled tenant covers /api/v0/rpc only: the same non-JWT token is refused on an authenticated path
		int status = given().header("Authorization", "Bearer an-8.1-legacy-access-token")
				.when().get("/api/v2/users/me").statusCode();
		assertTrue(status == 401, "a non-JWT bearer token must not authenticate elsewhere, got " + status);
	}
}
