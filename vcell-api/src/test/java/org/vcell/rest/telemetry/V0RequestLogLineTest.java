package org.vcell.rest.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Fast")
public class V0RequestLogLineTest {

	@Test
	public void aSuccessfulRequestRecordsRouteStatusUserAndClient() {
		Map<String, String> f = new V0RequestLogLine(System.nanoTime()).method("GET").route("/api/v0/biomodel/{biomodelid}")
				.user("alice", false).client("pyvcell", "0.1.10", "python-requests/2.32")
				.finish(200, 1234).fields();
		assertEquals("http-request", f.get("event.action"));
		assertEquals("success", f.get("event.outcome"));
		assertTrue(Long.parseLong(f.get("event.duration")) >= 0, "ECS event.duration is in nanoseconds");
		assertFalse(f.containsKey("error.type"));
		assertEquals("GET", f.get("http.request.method"));
		assertEquals("/api/v0/biomodel/{biomodelid}", f.get("http.route"));
		assertEquals("200", f.get("http.response.status_code"));
		assertEquals("1234", f.get("http.response.body.bytes"));
		assertEquals("alice", f.get("user.name"));
		assertEquals("user", f.get("user.roles"));
		assertEquals("pyvcell", f.get("user_agent.name"));
		assertEquals("0.1.10", f.get("user_agent.version"));
		assertEquals("python-requests/2.32", f.get("user_agent.original"));
	}

	@Test
	public void outcomeFollowsStatusAndExceptions() {
		assertEquals("failure", new V0RequestLogLine(0).finish(404, -1).fields().get("event.outcome"));
		assertEquals("success", new V0RequestLogLine(0).finish(302, -1).fields().get("event.outcome"));
		assertEquals("unknown", new V0RequestLogLine(0).fields().get("event.outcome"));
		Map<String, String> f = new V0RequestLogLine(0).failed(new IllegalStateException("x")).finish(500, -1).fields();
		assertEquals("failure", f.get("event.outcome"));
		assertEquals("IllegalStateException", f.get("error.type"));
	}

	@Test
	public void aGuestIsLoggedAsGuest() {
		Map<String, String> f = new V0RequestLogLine(0).user("vcellguest", true).finish(200, 0).fields();
		assertEquals("guest", f.get("user.roles"));
	}

	@Test
	public void absentValuesAreOmittedNotPlaceholders() {
		Map<String, String> f = new V0RequestLogLine(0).method("GET").client(null, "  ", null).finish(200, -1).fields();
		assertFalse(f.containsKey("http.route"), "an unmatched path has no route");
		assertFalse(f.containsKey("http.response.body.bytes"), "a streamed body has no known size");
		assertFalse(f.containsKey("user.name"), "an anonymous request has no user fields");
		assertFalse(f.containsKey("user.roles"));
		assertFalse(f.containsKey("user_agent.name"));
		assertFalse(f.containsKey("user_agent.version"), "an old client sends no version header");
		assertFalse(f.containsKey("user_agent.original"));
		f.values().forEach(v -> assertTrue(v != null && !v.isBlank()));
	}

	@Test
	public void callerSuppliedValuesAreCleanedAndCapped() {
		Map<String, String> f = new V0RequestLogLine(0).method("GET\r\nX").route("/r")
				.client("x".repeat(5000), "v\u0000", "ua\nua").finish(200, 0).fields();
		assertEquals("GET??X", f.get("http.request.method"));
		assertEquals(64, f.get("user_agent.name").length());
		assertEquals("v?", f.get("user_agent.version"));
		assertEquals("ua?ua", f.get("user_agent.original"));
	}
}
