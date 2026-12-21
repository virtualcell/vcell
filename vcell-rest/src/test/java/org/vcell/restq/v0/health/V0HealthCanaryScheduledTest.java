package org.vcell.restq.v0.health;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.resource.PropertyLoader;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.vcell.restq.config.CDIVCellConfigProvider;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v0.health.V0HealthCanary.HealthEvent;
import org.vcell.restq.v0.health.V0HealthCanary.HealthEventType;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The canary switched on, ticking every second (#2658 step 3). There is no sched in a test, so its start request is
 * never carried out: each attempt saves the canary model, records a START run request as v2 run control does, waits
 * out its (shortened) timeout, fails, cancels the pending start and deletes the model. That is the whole path short
 * of sched, and it shows the canary only writes run requests: nothing here dispatches.
 */
@QuarkusTest
@TestProfile(V0HealthCanaryScheduledTest.On.class)
public class V0HealthCanaryScheduledTest {

	public static class On implements QuarkusTestProfile {
		@Override
		public Map<String, String> getConfigOverrides() {
			return Map.of(
					"vcell.health.canary.enabled", "true",
					"vcell.health.canary.every", "1s",
					"vcell.health.canary.delayed", "5s",
					"vcell.health.canary.timeout", "3s",
					"vcell.health.canary.stop-wait", "1s");
		}
	}

	@Inject
	V0HealthCanary canary;

	@Inject
	Scheduler scheduler;

	private static String previousServerID;

	/**
	 * What {@code Main.run} does on a site, which a {@code @QuarkusTest} never runs: without it, PropertyLoader reads
	 * System properties only, and the model save finds no {@code vcell.softwareVersion}. The site
	 * ({@code vcell.server.id}) is set here too, as the other database-writing tests do. Without it, the attempt fails
	 * at once when no earlier test in the JVM has left one set, which happens when this class runs first in its CI
	 * shard. The first tick is 5 s after startup, after this.
	 */
	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
		V0HealthCanaryScheduledTest.previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
		PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");
	}

	@AfterAll
	public static void restoreConfig() {
		if (null == V0HealthCanaryScheduledTest.previousServerID) {
			System.clearProperty(PropertyLoader.vcellServerIDProperty);
			return;
		}
		PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, V0HealthCanaryScheduledTest.previousServerID);
	}

	@Test
	public void anAttemptRecordsAStartRequestAndCleansUp() throws Exception {
		assertNotNull(scheduler.getScheduledJob(V0HealthCanary.SCHEDULE_IDENTITY), "the canary is scheduled");
		long deadline = System.currentTimeMillis() + 120_000;
		HealthEvent failed = null;
		while (failed == null) {
			if (System.currentTimeMillis() > deadline) {
				fail("no attempt finished within 120 s; events: " + canary.healthEvents);
			}
			Thread.sleep(250);
			failed = canary.healthEvents.stream()
					.filter(e -> e.eventType == HealthEventType.RUNSIM_FAILED && canary.finishedAttempts.contains(e.transactionId)
							&& canary.startRequests.containsKey(e.transactionId))
					.findFirst().orElse(null);
		}
		long attempt = failed.transactionId;
		assertTrue(failed.message.contains("its start request was never carried out by sched"), failed.message);
		assertTrue(canary.healthEvents.stream().anyMatch(e -> e.eventType == HealthEventType.RUNSIM_START
				&& e.transactionId == attempt), "the attempt's START event");

		SimRunRequest start = canary.startRequests.get(attempt);
		assertNotNull(start, "the attempt recorded a start request");
		assertEquals(SimRunRequest.Kind.START, start.kind());
		assertEquals(SimRunRequest.State.PENDING, start.state(), "recorded for sched, not carried out here");
		// the cleanup cancelled the pending start (or the request went with the deleted model)
		SimRunRequest after = canary.readRunRequest(start.id());
		assertTrue(after == null || after.state().isFinal(), "pending after cleanup: " + after);

		// what a monitor sees: the attempt failed
		var status = canary.getRunsimStatus(System.currentTimeMillis());
		assertEquals(2, status.nagiosStatusCode);
	}
}
