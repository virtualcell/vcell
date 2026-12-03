package org.vcell.restq;

import cbit.vcell.modeldb.AdminDBTopLevel;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.vcell.restq.db.AgroalConnectionFactory;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;
import static org.vcell.restq.EventLogCleanupTest.OTHER_SITE;
import static org.vcell.restq.EventLogCleanupTest.THIS_SITE;
import static org.vcell.restq.EventLogCleanupTest.count;
import static org.vcell.restq.EventLogCleanupTest.deleteTestRows;
import static org.vcell.restq.EventLogCleanupTest.insertEvents;

/**
 * The cleanup job as the scheduler runs it (docs/sched-event-log-proposal.md §5, "Cleanup job"): with
 * {@code vcell.eventlog.cleanup.every=1s} it deletes this site's old events on its own, and leaves newer events and
 * another site's. A test profile of its own, because the default test profile disables the job.
 */
@QuarkusTest
@TestProfile(EventLogCleanupScheduledTest.EverySecond.class)
public class EventLogCleanupScheduledTest {

	public static class EverySecond implements QuarkusTestProfile {
		@Override
		public Map<String, String> getConfigOverrides() {
			// the %test key, so it replaces application.properties' %test.vcell.eventlog.cleanup.every=off
			return Map.of(
					"%test.vcell.eventlog.cleanup.every", "1s",
					"%test.vcell.eventlog.cleanup.delayed", "1s");
		}
	}

	@Inject
	AgroalConnectionFactory connectionFactory;

	@Inject
	Scheduler scheduler;

	private static String previousServerID;

	@BeforeAll
	public static void setupConfig() {
		previousServerID = EventLogCleanupTest.useSite(THIS_SITE);
	}

	@AfterAll
	public static void restoreConfig() {
		EventLogCleanupTest.restoreSite(previousServerID);
	}

	@AfterEach
	public void removeRows() throws Exception {
		deleteTestRows(connectionFactory);
	}

	@Test
	public void theScheduledJobDeletesThisSitesOldEvents() throws Exception {
		assertNotNull(scheduler.getScheduledJob("eventlog-cleanup"), "the job is scheduled");
		AdminDBTopLevel adminDb = new AdminDBTopLevel(connectionFactory);
		Instant twoDaysAgo = Instant.now().minus(2, ChronoUnit.DAYS);
		insertEvents(adminDb, connectionFactory, THIS_SITE, "new", 2, null);
		insertEvents(adminDb, connectionFactory, OTHER_SITE, "old", 2, twoDaysAgo);
		insertEvents(adminDb, connectionFactory, THIS_SITE, "old", 3, twoDaysAgo);

		long deadline = System.currentTimeMillis() + 30_000;
		while (count(connectionFactory, THIS_SITE, "old") > 0) {
			if (System.currentTimeMillis() > deadline) {
				fail("the scheduled job did not delete this site's old events within 30 s");
			}
			Thread.sleep(250);
		}
		assertEquals(2, count(connectionFactory, THIS_SITE, "new"), "newer events stay");
		assertEquals(2, count(connectionFactory, OTHER_SITE, "old"), "another site's old events stay");
	}
}
