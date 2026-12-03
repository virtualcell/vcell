package org.vcell.restq;

import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.resource.PropertyLoader;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.EventLogCleanup;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code vc_eventlog} cleanup job (docs/sched-event-log-proposal.md §3.6, §5 "Cleanup job"), on the PostgreSQL test
 * database with the real schema: it deletes only this site's events older than the retention, in batches that end, and
 * {@code every=off} (this test profile's setting) runs nothing. {@link EventLogCleanupScheduledTest} covers the job
 * when the scheduler runs it.
 */
@QuarkusTest
public class EventLogCleanupTest {

	static final String THIS_SITE = "TEST3C";
	static final String OTHER_SITE = "OTHER3C";
	static final String SUBJECT_PREFIX = "eventlog-cleanup-test/";

	@Inject
	AgroalConnectionFactory connectionFactory;

	@Inject
	EventLogCleanup eventLogCleanup;

	@Inject
	Scheduler scheduler;

	private static String previousServerID;
	private AdminDBTopLevel adminDb;

	@BeforeAll
	public static void setupConfig() {
		previousServerID = useSite(THIS_SITE);
	}

	@AfterAll
	public static void restoreConfig() {
		restoreSite(previousServerID);
	}

	@BeforeEach
	public void setup() throws Exception {
		adminDb = new AdminDBTopLevel(connectionFactory);
	}

	@AfterEach
	public void removeRows() throws Exception {
		deleteTestRows(connectionFactory);
	}

	/**
	 * Review of #2340, finding 1: the cutoff is the database clock minus the retention, the clock the events endpoint
	 * measures on, not this JVM's. Events dated on the database clock just inside and just outside the retention are
	 * kept and deleted.
	 */
	@Test
	public void theCutoffIsTheDatabaseClockMinusTheRetention() throws Exception {
		Instant databaseNow;
		Connection con = connectionFactory.getConnection(new Object());
		try (ResultSet rs = con.prepareStatement("SELECT current_timestamp").executeQuery()) {
			rs.next();
			databaseNow = rs.getTimestamp(1).toInstant();
		} finally {
			con.close();
		}
		Instant cutoff = eventLogCleanup.cutoff(Duration.ofHours(24));
		long offByMillis = Math.abs(Duration.between(databaseNow.minus(Duration.ofHours(24)), cutoff).toMillis());
		assertTrue(offByMillis < 5_000, "cutoff " + cutoff + " vs database clock " + databaseNow + " minus 24 h");

		insertEvents(adminDb, connectionFactory, THIS_SITE, "inside", 1, null);
		insertEvents(adminDb, connectionFactory, THIS_SITE, "outside", 1, null);
		sql("UPDATE vc_eventlog SET insertDate = current_timestamp - interval '23 hours 58 minutes' WHERE subject LIKE '"
				+ SUBJECT_PREFIX + THIS_SITE + "/inside/%'");
		sql("UPDATE vc_eventlog SET insertDate = current_timestamp - interval '24 hours 2 minutes' WHERE subject LIKE '"
				+ SUBJECT_PREFIX + THIS_SITE + "/outside/%'");
		assertEquals(1, eventLogCleanup.deleteExpiredEvents(Duration.ofHours(24), 10_000));
		assertEquals(1, count(connectionFactory, THIS_SITE, "inside"), "inside the retention on the database clock: kept");
		assertEquals(0, count(connectionFactory, THIS_SITE, "outside"), "outside it: deleted");
	}

	private void sql(String statement) throws Exception {
		Connection con = connectionFactory.getConnection(new Object());
		try {
			con.prepareStatement(statement).executeUpdate();
			con.commit();
		} finally {
			con.close();
		}
	}

	@Test
	public void deletesOnlyThisSitesEventsOlderThanTheRetention() throws Exception {
		Instant twoDaysAgo = Instant.now().minus(2, ChronoUnit.DAYS);
		insertEvents(adminDb, connectionFactory, THIS_SITE, "old", 5, twoDaysAgo);
		insertEvents(adminDb, connectionFactory, OTHER_SITE, "old", 3, twoDaysAgo);
		insertEvents(adminDb, connectionFactory, THIS_SITE, "new", 2, null);
		insertEvents(adminDb, connectionFactory, OTHER_SITE, "new", 1, null);

		assertEquals(5, eventLogCleanup.deleteExpiredEvents(Duration.ofHours(24), 10_000), "this site's five old events");
		assertEquals(0, count(connectionFactory, THIS_SITE, "old"), "this site's old events are gone");
		assertEquals(2, count(connectionFactory, THIS_SITE, "new"), "this site's newer events stay");
		assertEquals(3, count(connectionFactory, OTHER_SITE, "old"), "another site's old events stay");
		assertEquals(1, count(connectionFactory, OTHER_SITE, "new"), "another site's newer events stay");

		assertEquals(0, eventLogCleanup.deleteExpiredEvents(Duration.ofHours(24), 10_000), "a second run deletes nothing more");
		assertEquals(0, eventLogCleanup.deleteExpiredEvents(Duration.ofDays(3), 10_000), "nothing is older than three days");
	}

	@Test
	public void batchingTerminates() throws Exception {
		Instant twoDaysAgo = Instant.now().minus(2, ChronoUnit.DAYS);
		// an exact multiple of the batch size: three full batches, then an empty one ends the loop
		insertEvents(adminDb, connectionFactory, THIS_SITE, "old", 6, twoDaysAgo);
		insertEvents(adminDb, connectionFactory, OTHER_SITE, "old", 3, twoDaysAgo);
		assertEquals(6, assertTimeoutPreemptively(Duration.ofSeconds(60),
				() -> eventLogCleanup.deleteExpiredEvents(Duration.ofHours(24), 2)), "three batches of 2");
		// a remainder: one full batch of 4, then a short one ends the loop
		insertEvents(adminDb, connectionFactory, THIS_SITE, "old", 5, twoDaysAgo);
		assertEquals(5, assertTimeoutPreemptively(Duration.ofSeconds(60),
				() -> eventLogCleanup.deleteExpiredEvents(Duration.ofHours(24), 4)), "a batch of 4 and one of 1");
		// another site's old events, which this site never deletes, do not keep the loop going
		assertEquals(0, assertTimeoutPreemptively(Duration.ofSeconds(60),
				() -> eventLogCleanup.deleteExpiredEvents(Duration.ofHours(24), 1)), "nothing of this site is left");
		assertEquals(3, count(connectionFactory, OTHER_SITE, "old"));
	}

	@Test
	public void aRetentionThatIsNotPositiveIsRefused() throws Exception {
		insertEvents(adminDb, connectionFactory, THIS_SITE, "new", 1, null);
		assertThrows(IllegalArgumentException.class, () -> eventLogCleanup.deleteExpiredEvents(Duration.ZERO, 10_000));
		assertThrows(IllegalArgumentException.class, () -> eventLogCleanup.deleteExpiredEvents(Duration.ofHours(-1), 10_000));
		assertEquals(1, count(connectionFactory, THIS_SITE, "new"), "nothing deleted");
	}

	/**
	 * The test profile sets {@code vcell.eventlog.cleanup.every=off} with a 1 s start delay: the job is never scheduled,
	 * and old events stay well past the time an enabled job would have deleted them.
	 */
	@Test
	public void theDisabledSettingDeletesNothing() throws Exception {
		insertEvents(adminDb, connectionFactory, THIS_SITE, "old", 3, Instant.now().minus(2, ChronoUnit.DAYS));
		assertNull(scheduler.getScheduledJob("eventlog-cleanup"), "no job scheduled");
		Thread.sleep(4_000); // an enabled job (every 1 s after 1 s, as EventLogCleanupScheduledTest) has run by now
		assertEquals(3, count(connectionFactory, THIS_SITE, "old"), "the old events stay");
	}

	// ---- shared with EventLogCleanupScheduledTest ----

	/** Points {@link VCellServerID#getSystemServerID()} at {@code site}; returns the previous value. */
	static String useSite(String site) {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
		String previous = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
		PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, site);
		return previous;
	}

	static void restoreSite(String previous) {
		if (previous != null) {
			PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previous);
		} else {
			System.clearProperty(PropertyLoader.vcellServerIDProperty);
		}
	}

	/** Inserts {@code n} events of {@code site}, with {@code insertDate} set to {@code insertedAt} (null: now). */
	static void insertEvents(AdminDBTopLevel adminDb, AgroalConnectionFactory connectionFactory, String site, String age,
							 int n, Instant insertedAt) throws Exception {
		for (int i = 0; i < n; i++) {
			KeyValue key = adminDb.insertEvent(null, VCellServerID.getServerID(site), "test",
					SUBJECT_PREFIX + site + "/" + age + "/" + i, "{}");
			if (insertedAt != null) {
				Object lock = new Object();
				Connection con = connectionFactory.getConnection(lock);
				try (PreparedStatement ps = con.prepareStatement("UPDATE vc_eventlog SET insertDate = ? WHERE id = ?")) {
					ps.setTimestamp(1, Timestamp.from(insertedAt));
					ps.setLong(2, Long.parseLong(key.toString()));
					assertEquals(1, ps.executeUpdate());
					con.commit();
				} finally {
					connectionFactory.release(con, lock);
				}
			}
		}
	}

	static int count(AgroalConnectionFactory connectionFactory, String site, String age) throws Exception {
		Object lock = new Object();
		Connection con = connectionFactory.getConnection(lock);
		try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM vc_eventlog WHERE serverID = ? AND subject LIKE ?")) {
			ps.setString(1, site);
			ps.setString(2, SUBJECT_PREFIX + site + "/" + age + "/%");
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getInt(1);
			}
		} finally {
			con.rollback();
			connectionFactory.release(con, lock);
		}
	}

	static void deleteTestRows(AgroalConnectionFactory connectionFactory) throws Exception {
		Object lock = new Object();
		Connection con = connectionFactory.getConnection(lock);
		try (PreparedStatement ps = con.prepareStatement("DELETE FROM vc_eventlog WHERE subject LIKE ?")) {
			ps.setString(1, SUBJECT_PREFIX + "%");
			ps.executeUpdate();
			con.commit();
		} finally {
			connectionFactory.release(con, lock);
		}
	}
}
