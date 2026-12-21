package org.vcell.restq.v0.health;

import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The negative control of {@link V0HealthCanaryScheduledTest}: the same one-second schedule with the canary left off
 * (the default). The job is scheduled, but every tick is skipped, so no attempt starts, no model is saved and no
 * run request is written; {@code /api/v0/health?check=sim} answers Unknown.
 */
@QuarkusTest
@TestProfile(V0HealthCanaryOffTest.OffButTicking.class)
public class V0HealthCanaryOffTest {

	public static class OffButTicking implements QuarkusTestProfile {
		@Override
		public Map<String, String> getConfigOverrides() {
			return Map.of(
					"vcell.health.canary.every", "1s",
					"vcell.health.canary.delayed", "1s");
		}
	}

	@Inject
	V0HealthCanary canary;

	@Inject
	Scheduler scheduler;

	@Test
	public void offMeansNoAttempt() throws Exception {
		assertNotNull(scheduler.getScheduledJob(V0HealthCanary.SCHEDULE_IDENTITY), "the job exists");
		Thread.sleep(5_000);   // five ticks
		assertEquals(0, canary.healthEvents.size(), "no attempt: " + canary.healthEvents);
		assertEquals(0, canary.startRequests.size(), "no run request");
		assertEquals(3, canary.getRunsimStatus(System.currentTimeMillis()).nagiosStatusCode, "Unknown");
	}
}
