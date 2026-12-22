package org.vcell.restq.v0.health;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.v0.health.V0HealthCanary.HealthEvent;
import org.vcell.restq.v0.health.V0HealthCanary.HealthEventType;
import org.vcell.util.document.User;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The negative control of {@link V0HealthCanaryScheduledTest}: the same one-second schedule with the canary left off
 * (the default). The job is scheduled, but every tick is skipped, so no attempt starts, no model is saved and no
 * run request is written; {@code /api/v0/health?check=sim} answers Unknown.
 * <p>
 * With no scheduled attempts in the way, it also drives single attempts by hand: one cut short by shutdown, and a
 * later attempt's removal of a canary model an earlier one left behind.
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

	/** Saving the canary model reads vcell.softwareVersion through PropertyLoader, which Main sets up on sites. */
	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
	}

	@Inject
	V0HealthCanary canary;

	@Inject
	Scheduler scheduler;

	/** Far enough ahead that every canary model counts as stale. */
	private static long farFuture() {
		return System.currentTimeMillis() + 24 * 60 * 60 * 1000L;
	}

	@AfterEach
	void reset() {
		canary.stopping = false;
		canary.healthEvents.clear();
		canary.startRequests.clear();
		canary.finishedAttempts.clear();
		canary.maxStaleDeletesPerAttempt = V0HealthCanary.MAX_STALE_DELETES_PER_ATTEMPT;
	}

	@Test
	public void offMeansNoAttempt() throws Exception {
		assertNotNull(scheduler.getScheduledJob(V0HealthCanary.SCHEDULE_IDENTITY), "the job exists");
		Thread.sleep(5_000);   // five ticks
		assertEquals(0, canary.healthEvents.size(), "no attempt: " + canary.healthEvents);
		assertEquals(0, canary.startRequests.size(), "no run request");
		assertEquals(3, canary.getRunsimStatus(System.currentTimeMillis()).nagiosStatusCode, "Unknown");
	}

	/**
	 * On shutdown an attempt gives up at once, records its STOP without waiting the stop wait (60 s by default) for
	 * sched, and still deletes its model.
	 */
	@Test
	public void shutdownEndsAnAttemptQuicklyAndStillDeletesItsModel() throws Exception {
		User user = canary.testUser();
		canary.deleteStaleCanaryModels(user, farFuture());   // anything an earlier test class left
		canary.stopping = true;

		long start = System.currentTimeMillis();
		canary.runCanaryOnce(user);
		long elapsed = System.currentTimeMillis() - start;

		assertTrue(elapsed < 15_000, "bounded by a few database calls, not the 60 s stop wait: " + elapsed + " ms");
		HealthEvent newest = canary.healthEvents.peekFirst();
		assertNotNull(newest);
		assertEquals(HealthEventType.RUNSIM_FAILED, newest.eventType);
		assertTrue(newest.message.contains("shutting down"), newest.message);
		assertEquals(1, canary.startRequests.size(), "the attempt got as far as its start request");
		assertEquals(0, canary.deleteStaleCanaryModels(user, farFuture()), "its model was deleted");
	}

	/**
	 * A canary model an attempt could not delete (its pod was killed) is deleted by a later attempt once it is older
	 * than an attempt can live; a younger one, possibly another replica's attempt in flight, is left alone.
	 */
	@Test
	public void aLeftoverCanaryModelIsDeletedOnceStale() throws Exception {
		User user = canary.testUser();
		canary.deleteStaleCanaryModels(user, farFuture());   // anything an earlier test class left
		canary.saveCanaryModel(user);                         // as if its attempt had been cut off

		assertEquals(0, canary.deleteStaleCanaryModels(user, System.currentTimeMillis()), "too young: may be in flight");
		long attemptLife = canary.timeout.toMillis() + canary.stopWait.toMillis() + V0HealthCanary.STALE_MARGIN_MS;
		assertEquals(1, canary.deleteStaleCanaryModels(user, System.currentTimeMillis() + attemptLife + 1_000), "stale");
		assertEquals(0, canary.deleteStaleCanaryModels(user, farFuture()), "gone");
	}

	/**
	 * A backlog of leftovers drains a few per attempt, oldest first, not all at once: unbounded, the first attempt on
	 * dev (2026-12-21) deleted 12,234 of them in about five minutes on the shared database.
	 */
	@Test
	public void leftoversAreDeletedAFewPerAttemptOldestFirst() throws Exception {
		User user = canary.testUser();
		canary.deleteStaleCanaryModels(user, farFuture());   // anything an earlier test class left
		java.util.List<org.vcell.util.document.KeyValue> saved = new java.util.ArrayList<>();
		for (int i = 0; i < 3; i++) {
			saved.add(canary.saveCanaryModel(user).bioModelKey());
			Thread.sleep(5);                                  // distinct test_<ms> names, so a defined order
		}
		canary.maxStaleDeletesPerAttempt = 2;

		assertEquals(2, canary.deleteStaleCanaryModels(user, farFuture()), "capped");
		java.util.Set<org.vcell.util.document.KeyValue> left = new java.util.HashSet<>();
		for (org.vcell.util.document.BioModelInfo info : canary.databaseServer.getBioModelInfos(user, false)) {
			if (info.getVersion().getName().startsWith("test_")) left.add(info.getVersion().getVersionKey());
		}
		assertEquals(java.util.Set.of(saved.get(2)), left, "the newest is left: oldest first");
		assertEquals(1, canary.deleteStaleCanaryModels(user, farFuture()), "the next attempt");
		assertEquals(0, canary.deleteStaleCanaryModels(user, farFuture()), "gone");
	}
}
