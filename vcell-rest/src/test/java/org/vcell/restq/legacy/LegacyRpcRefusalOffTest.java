package org.vcell.restq.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

/**
 * The refusal switch unset (the default test profile): {@code POST /api/v0/rpc} answers {@code 404} with no body for
 * every call, {@code getPreferences} included, as if the route did not exist. There is no RPC behind it, so "off"
 * cannot mean "answered as before".
 */
@QuarkusTest
public class LegacyRpcRefusalOffTest {

	@Test
	public void switchOff_everyCallIs404() {
		long before = LegacyClientRefusal.refusalCount();
		for (String method : new String[]{"getPreferences", "getBioModelXML"}) {
			var response = LegacyRpcRefusalResourceTest.rpc(method, null);
			assertEquals(404, response.statusCode(), method);
			assertEquals(0, response.asByteArray().length, method);
		}
		assertEquals(before, LegacyClientRefusal.refusalCount());
	}
}
