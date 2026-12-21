package org.vcell.restq.v0.health;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v0.health.V0HealthCanary.HealthEvent;
import org.vcell.restq.v0.health.V0HealthCanary.HealthEventType;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code GET /api/v0/health} (#2658 step 3) answers as vcell-api's {@code HealthRestlet} did, byte for byte. The
 * expected bodies are the shapes dev's vcell-api returned on 2026-12-20 ({@code check=sim}, {@code check=all},
 * {@code Check=SIM}, no {@code check}, an unknown {@code check}, a timestamp that is not a number). The canary is off
 * in this profile, so the events are put in directly.
 */
@QuarkusTest
public class V0HealthResourceTest {

	static final String EXPECTING = "failed to retrieve system health: expecting /health?check=(sim|all)"
			+ "[&start_timestamp=<start_ms>][&end_timestamp=<end_ms>][&status_timestamp=<status_ms>]";

	@Inject
	V0HealthCanary canary;

	@BeforeEach
	@AfterEach
	void clear() {
		canary.healthEvents.clear();
	}

	static Response health(String query) {
		return given().when().get("/api/v0/health" + (query.isEmpty() ? "" : "?" + query));
	}

	private void attempt(long id, long start, long end, HealthEventType outcome, String message) {
		canary.addHealthEvent(new HealthEvent(start, id, HealthEventType.RUNSIM_START, "starting simulation loop (" + id + ")"));
		canary.addHealthEvent(new HealthEvent(end, id, outcome, message));
	}

	/** The history keeps the last 24 hours: each new event drops those more than a day older than it. */
	@Test
	public void eventsOlderThanADayAreDropped() {
		long now = System.currentTimeMillis();
		long day = V0HealthCanary.EVENT_RETENTION_MS;
		attempt(1, now - day - 60_000, now - day - 50_000, HealthEventType.RUNSIM_SUCCESS, "simulation success (1)");
		attempt(2, now - day + 60_000, now - day + 70_000, HealthEventType.RUNSIM_SUCCESS, "simulation success (2)");
		assertEquals(4, canary.healthEvents.size(), "nothing is a day older than the newest event yet");
		attempt(3, now - 10_000, now, HealthEventType.RUNSIM_SUCCESS, "simulation success (3)");
		assertEquals(4, canary.healthEvents.size(), "attempt 1 dropped: " + canary.healthEvents);
		for (HealthEvent event : canary.healthEvents) {
			assertTrue(event.transactionId != 1, "attempt 1 dropped: " + event);
		}
		assertEquals(4, canary.query(0, Long.MAX_VALUE).length);
	}

	@Test
	public void noAttemptsIsUnknown() {
		Response r = health("check=sim");
		assertEquals(200, r.statusCode());
		assertEquals("application/json;charset=UTF-8", r.contentType().replace(" ", ""));
		assertEquals("{\"nagiosStatusName\":\"Unknown\",\"nagiosStatusCode\":3,\"tags\":\"WARNING\"}", r.asString());
		assertEquals("[]", health("check=all").asString());
	}

	@Test
	public void aQuickSuccessIsOk_aSlowOneAWarning_aFailureCritical() {
		long now = System.currentTimeMillis();
		attempt(1, now - 20_000, now - 13_457, HealthEventType.RUNSIM_SUCCESS, "simulation success (1)");
		assertEquals("{\"nagiosStatusName\":\"OK\",\"nagiosStatusCode\":0,\"elapsedTime_MS\":6543,\"tags\":\"UP\"}",
				health("check=sim").asString());
		// parameter names and the check value in any case, as Restlet
		assertEquals(health("check=sim").asString(), health("Check=SIM").asString());

		attempt(2, now - 12_000, now - 12_000 + 50_000, HealthEventType.RUNSIM_SUCCESS, "simulation success (2)");
		assertEquals("{\"nagiosStatusName\":\"Warning\",\"nagiosStatusCode\":1,\"elapsedTime_MS\":50000,\"tags\":\"UP WARNING\"}",
				health("check=sim&status_timestamp=" + (now + 40_000)).asString());

		attempt(3, now + 41_000, now + 42_000, HealthEventType.RUNSIM_FAILED, "simulation failed (3): boom");
		assertEquals("{\"nagiosStatusName\":\"Critical\",\"nagiosStatusCode\":2,\"message\":\"simulation failed (3): boom\","
						+ "\"elapsedTime_MS\":1000,\"tags\":\"DOWN\"}",
				health("check=sim&status_timestamp=" + (now + 43_000)).asString());
		// the status is as of status_timestamp: before attempt 3 finished it was still the warning
		assertEquals(1, (int) health("check=sim&status_timestamp=" + (now + 41_500)).jsonPath().get("nagiosStatusCode"));
	}

	@Test
	public void allIsTheWindowNewestFirst() {
		long t = 1_500_000_000_000L;   // 2017: outside the default window (the last two hours) whenever this runs
		attempt(7, t, t + 2_508, HealthEventType.RUNSIM_SUCCESS, "simulation success (7)");
		attempt(8, t + 10_000, t + 11_000, HealthEventType.RUNSIM_SUCCESS, "simulation success (8)");
		Response r = health("check=all&start_timestamp=" + t + "&end_timestamp=" + (t + 2_508));
		assertEquals(200, r.statusCode());
		assertEquals("[{\"timestamp_MS\":" + (t + 2_508) + ",\"transactionId\":7,\"eventType\":\"RUNSIM_SUCCESS\",\"message\":\"simulation success (7)\"},"
				+ "{\"timestamp_MS\":" + t + ",\"transactionId\":7,\"eventType\":\"RUNSIM_START\",\"message\":\"starting simulation loop (7)\"}]",
				r.asString());
		// the default window is the last two hours: these are years old
		assertEquals("[]", health("check=all").asString());
	}

	@Test
	public void aBadRequestIs500PlainText() {
		for (String query : new String[]{"", "check=bogus", "start_timestamp=1"}) {
			Response r = health(query);
			assertEquals(500, r.statusCode(), query);
			assertEquals("text/plain;charset=UTF-8", r.contentType().replace(" ", ""), query);
			assertEquals(EXPECTING, r.asString(), query);
		}
		Response r = health("check=sim&status_timestamp=abc");
		assertEquals(500, r.statusCode());
		assertEquals("failed to retrieve system health: For input string: \"abc\"", r.asString());
	}

	@Test
	public void theCanaryIsOffByDefault() {
		assertEquals(false, canary.enabled, "vcell.health.canary.enabled defaults to false");
	}
}
