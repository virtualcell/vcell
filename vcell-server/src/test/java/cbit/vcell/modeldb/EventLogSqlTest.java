package cbit.vcell.modeldb;

import cbit.vcell.messaging.db.SimulationJobTable;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.server.SimulationExecutionStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent.SchedulerStatus;
import cbit.vcell.server.SimulationQueueEntryStatusPersistent;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessagePersistent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import org.vcell.util.DataAccessException;

import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code vc_eventlog} store (docs/sched-event-log-proposal.md §3.1-§3.3, §3.6, §3.7, §5), on Oracle and on
 * PostgreSQL: the real {@link EventLogTable} DDL and indexes, the real {@link EventLogDbDriver} SQL, and the
 * {@link AdminDBTopLevel} row-and-event methods with the real {@code vc_simulationjob} DDL.
 *
 * <ul>
 *   <li>a job event's owner is {@code vc_simulation.ownerRef}, not the user the status names; a missing simulation
 *   inserts nothing and raises nothing; a refused (done-row) update writes no event;</li>
 *   <li>the poll returns the caller's events and everyone's ({@code ownerRef IS NULL}) of its site, in id order, after
 *   the given id, at most {@code limit};</li>
 *   <li>cleanup deletes only this site's rows older than the cutoff, in batches; on Oracle each batch finds its rows in
 *   {@code eventlog_site_insertdate} without reading the table (step 3c);</li>
 *   <li>a payload of exactly 4,000 bytes of UTF-8 (ASCII, and multi-byte) round-trips;</li>
 *   <li>a failing event insert (a null payload; a payload over 4,000 bytes; the table missing) leaves the status written
 *   and committed, the event absent, no exception, and one rate-limited ERROR;</li>
 *   <li>a row update and its event commit together (seen from a second connection at the commit);</li>
 *   <li>retention is right only when the writer and the cleaner share a time zone (a documented requirement);</li>
 *   <li>deleting a user removes their events and leaves everyone else's.</li>
 * </ul>
 *
 * <p>{@code vc_userinfo} and {@code vc_simulation} are stand-ins with only the columns the SQL reads; the stand-in
 * simulation's owner has no foreign key, so a user can be deleted under it. Tagged Oracle_IT (regression group)
 * because it needs the Oracle image, like {@code SimRunRequestSqlTest}.
 */
@Tag("Oracle_IT")
public class EventLogSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static final VCellServerID SITE_A = VCellServerID.getServerID("SITEA");
	private static final VCellServerID SITE_B = VCellServerID.getServerID("SITEB");
	private static final VCellServerID SITE_C = VCellServerID.getServerID("SITEC");

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		oracle = new GenericContainer<>(ORACLE_IMAGE)
				.withExposedPorts(1521)
				.withEnv("ORACLE_PASSWORD", PASSWORD)
				.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1)
						.withStartupTimeout(Duration.ofMinutes(10)));
		oracle.start();
		postgres = new PostgreSQLContainer<>(POSTGRES_IMAGE)
				.withUsername("vcell").withPassword(PASSWORD).withDatabaseName("vcelltest");
		postgres.start();
	}

	@AfterAll
	public static void stopDatabases() {
		if (oracle != null) oracle.stop();
		if (postgres != null) postgres.stop();
	}

	@Test
	public void oracle() throws Exception {
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		checkAll(new TestConnectionFactory(url, "system", DatabaseSyntax.ORACLE, new OracleKeyFactory()));
	}

	@Test
	public void postgres() throws Exception {
		checkAll(new TestConnectionFactory(postgres.getJdbcUrl(), "vcell", DatabaseSyntax.POSTGRES, new PostgresKeyFactory()));
	}

	private static void checkAll(TestConnectionFactory conFactory) throws Exception {
		DatabaseSyntax syntax = conFactory.getDatabaseSyntax();
		try (Connection con = conFactory.open()) {
			con.setAutoCommit(true);
			createTables(con, conFactory);
			AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
			EventLogDbDriver driver = new EventLogDbDriver(syntax);
			jobInsertResolvesOwner(con, conFactory, adminDb, driver, syntax);
			pollReturnsOwnAndEveryonesInIdOrderBounded(con, adminDb, syntax);
			cleanupDeletesOnlyThisSitesOldRows(con, adminDb, syntax);
			failedEventInsertNeverFailsTheStatusWrite(con, adminDb, syntax);
			deletingAUserCascades(con, adminDb, syntax);
			rowUpdateAndEventCommitTogether(con, conFactory, adminDb, syntax);
			retentionNeedsWriterAndCleanerInOneTimeZone(con, adminDb, syntax);
			if (syntax == DatabaseSyntax.ORACLE) {
				cleanupFindsItsRowsInTheSiteIndexOnOracle(con, driver);
			}
		}
	}

	private static void createTables(Connection con, TestConnectionFactory conFactory) throws Exception {
		DatabaseSyntax syntax = conFactory.getDatabaseSyntax();
		String number = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC";
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(conFactory.getKeyFactory().getCreateSQL());
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + number + " PRIMARY KEY)");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + number + " PRIMARY KEY, ownerRef " + number + " NOT NULL)");
			stmt.executeUpdate(SimulationJobTable.table.getCreateSQL(syntax));
			stmt.executeUpdate(EventLogTable.table.getCreateSQL(syntax));
			for (String indexSql : EventLogTable.table.getCreateIndexSQL()) {
				stmt.executeUpdate(indexSql);
			}
		}
	}

	/** §3.3: the owner comes from vc_simulation; a missing simulation is silent; a refused update has no event. */
	private static void jobInsertResolvesOwner(Connection con, TestConnectionFactory conFactory, AdminDBTopLevel adminDb,
											   EventLogDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 1); user(con, 2);
		sim(con, 10, 1);
		// the status names user 2 (as a system abort's message names "All"); the event must reach the owner, user 1
		User notTheOwner = new User("notTheOwner", key(2));
		JobEvent waiting = new JobEvent(JobEvent.subjectOf(key(10), 0), "{\"state\":\"waiting\"}");
		adminDb.insertSimulationJobStatus(status(key(10), notTheOwner, 0, 16, SchedulerStatus.WAITING, SITE_A), waiting, true);

		List<EventLogEntry> events = eventsOfSubject(con, waiting.subject());
		assertEquals(1, events.size(), syntax + ": one event with the inserted row");
		EventLogEntry event = events.get(0);
		assertEquals(key(1), event.ownerKey(), syntax + ": owner from vc_simulation, not the status's user");
		assertEquals(SITE_A, event.serverID(), syntax + ": the status's site");
		assertEquals(JobEvent.EVENT_TYPE, event.eventType(), syntax.toString());
		assertEquals("simulations/10/jobs/0", event.subject(), syntax.toString());
		assertEquals(waiting.payload(), event.payload(), syntax.toString());
		assertNotNull(event.insertDate(), syntax.toString());
		assertEquals(1, count(con, "SELECT COUNT(*) FROM vc_simulationjob WHERE simRef = 10"), syntax + ": the row");

		// an update with its event; a payload of exactly 4,000 bytes (the VARCHAR2(4000) limit) round-trips
		String fullPayload = payloadOfBytes(4000, "x");
		assertEquals(4000, fullPayload.getBytes(StandardCharsets.UTF_8).length);
		JobEvent running = new JobEvent(waiting.subject(), fullPayload);
		adminDb.updateSimulationJobStatus(status(key(10), notTheOwner, 0, 16, SchedulerStatus.RUNNING, SITE_A), running, true);
		events = eventsOfSubject(con, waiting.subject());
		assertEquals(2, events.size(), syntax + ": a second event with the update");
		assertEquals(fullPayload, events.get(1).payload(), syntax + ": 4,000-byte payload round-trips");
		assertEquals(key(1), events.get(1).ownerKey(), syntax.toString());
		assertTrue(Long.parseLong(events.get(0).id().toString()) < Long.parseLong(events.get(1).id().toString()), syntax + ": ids grow");
		// multi-byte UTF-8 at the limit: 1,996 two-byte characters, 4,000 bytes in all, 2,004 characters
		String multiBytePayload = payloadOfBytes(4000, "é");
		assertEquals(4000, multiBytePayload.getBytes(StandardCharsets.UTF_8).length);
		adminDb.updateSimulationJobStatus(status(key(10), notTheOwner, 0, 16, SchedulerStatus.RUNNING, SITE_A),
				new JobEvent(waiting.subject(), multiBytePayload), true);
		events = eventsOfSubject(con, waiting.subject());
		assertEquals(3, events.size(), syntax.toString());
		assertEquals(multiBytePayload, events.get(2).payload(), syntax + ": 4,000-byte multi-byte payload round-trips");
		update(con, "DELETE FROM vc_eventlog WHERE id = " + id(events.get(2).id()));

		// a refused update (the row is done) throws and writes no event
		adminDb.updateSimulationJobStatus(status(key(10), notTheOwner, 0, 16, SchedulerStatus.COMPLETED, SITE_A),
				new JobEvent(waiting.subject(), "{\"state\":\"completed\"}"), true);
		assertEquals(3, eventsOfSubject(con, waiting.subject()).size(), syntax.toString());
		assertThrows(UpdateSynchronizationException.class,
				() -> adminDb.updateSimulationJobStatus(status(key(10), notTheOwner, 0, 16, SchedulerStatus.FAILED, SITE_A),
						new JobEvent(waiting.subject(), "{\"state\":\"failed\"}"), true), syntax + ": done row");
		assertEquals(3, eventsOfSubject(con, waiting.subject()).size(), syntax + ": a refused update has no event");

		// a write without an event writes the row alone
		adminDb.insertSimulationJobStatus(status(key(10), notTheOwner, 1, 16, SchedulerStatus.WAITING, SITE_A), null, true);
		assertEquals(0, eventsOfSubject(con, JobEvent.subjectOf(key(10), 1)).size(), syntax + ": no event asked, none written");
		assertEquals(2, count(con, "SELECT COUNT(*) FROM vc_simulationjob WHERE simRef = 10"), syntax.toString());

		// a simulation that no longer exists: nothing inserted, nothing raised
		assertEquals(0, driver.insertJobEvent(con, conFactory.getKeyFactory(), key(99), SITE_A,
				new JobEvent(JobEvent.subjectOf(key(99), 0), "{}")), syntax + ": no simulation, no row");
		assertEquals(0, eventsOfSubject(con, JobEvent.subjectOf(key(99), 0)).size(), syntax.toString());

		update(con, "DELETE FROM vc_eventlog");
	}

	/** The poll: the caller's rows and everyone's, of this site, after an id, in id order, at most limit. */
	private static void pollReturnsOwnAndEveryonesInIdOrderBounded(Connection con, AdminDBTopLevel adminDb, DatabaseSyntax syntax) throws Exception {
		user(con, 30); user(con, 31);
		sim(con, 32, 30); sim(con, 33, 31);
		long a1 = id(adminDb.insertEvent(key(30), SITE_A, "export-job", "exports/1", "{\"n\":1}"));
		long b1 = id(adminDb.insertEvent(key(31), SITE_A, "export-job", "exports/2", "{\"n\":2}"));
		long all1 = id(adminDb.insertEvent(null, SITE_A, "announcement", "announcement", "{\"n\":3}"));
		long aOtherSite = id(adminDb.insertEvent(key(30), SITE_B, "export-job", "exports/3", "{\"n\":4}"));
		long allOtherSite = id(adminDb.insertEvent(null, SITE_B, "announcement", "announcement", "{\"n\":5}"));
		adminDb.insertSimulationJobStatus(status(key(32), new User("a", key(30)), 0, 0, SchedulerStatus.WAITING, SITE_A),
				new JobEvent(JobEvent.subjectOf(key(32), 0), "{\"n\":6}"), true);
		long a2 = eventsOfSubject(con, JobEvent.subjectOf(key(32), 0)).stream().mapToLong(e -> id(e.id())).max().orElseThrow();
		adminDb.insertSimulationJobStatus(status(key(33), new User("b", key(31)), 0, 0, SchedulerStatus.WAITING, SITE_A),
				new JobEvent(JobEvent.subjectOf(key(33), 0), "{\"n\":7}"), true);
		long all2 = id(adminDb.insertEvent(null, SITE_A, "announcement", "announcement", "{\"n\":8}"));

		assertEquals(List.of(a1, all1, a2, all2), ids(adminDb.getEventsAfter(key(30), SITE_A, 0, 100, true)),
				syntax + ": A sees its own and everyone's, of its site, in id order");
		List<Long> bSees = ids(adminDb.getEventsAfter(key(31), SITE_A, 0, 100, true));
		assertEquals(4, bSees.size(), syntax + ": B sees " + bSees);
		assertEquals(List.of(b1, all1), bSees.subList(0, 2), syntax.toString());
		assertEquals(all2, bSees.get(3), syntax.toString());
		assertTrue(bSees.stream().noneMatch(id -> id == a1 || id == a2), syntax + ": never another user's");
		assertEquals(List.of(aOtherSite, allOtherSite), ids(adminDb.getEventsAfter(key(30), SITE_B, 0, 100, true)),
				syntax + ": another site's rows only on that site");

		assertEquals(List.of(a1, all1), ids(adminDb.getEventsAfter(key(30), SITE_A, 0, 2, true)), syntax + ": bounded by limit");
		assertEquals(List.of(a2, all2), ids(adminDb.getEventsAfter(key(30), SITE_A, all1, 2, true)), syntax + ": after an id");
		assertEquals(List.of(), ids(adminDb.getEventsAfter(key(30), SITE_A, all2, 2, true)), syntax + ": nothing newer");

		List<EventLogEntry> first = adminDb.getEventsAfter(key(30), SITE_A, 0, 1, true);
		assertEquals(key(30), first.get(0).ownerKey(), syntax.toString());
		assertEquals("export-job", first.get(0).eventType(), syntax.toString());
		assertEquals("exports/1", first.get(0).subject(), syntax.toString());
		assertEquals("{\"n\":1}", first.get(0).payload(), syntax.toString());
		assertNull(adminDb.getEventsAfter(key(31), SITE_A, b1, 1, true).get(0).ownerKey(), syntax + ": everyone's row has no owner");

		update(con, "DELETE FROM vc_eventlog");
	}

	/** §3.6: only this site's rows older than the cutoff, in batches; never newer rows, never another site's. */
	private static void cleanupDeletesOnlyThisSitesOldRows(Connection con, AdminDBTopLevel adminDb, DatabaseSyntax syntax) throws Exception {
		user(con, 40);
		Instant twoDaysAgo = Instant.now().minus(2, ChronoUnit.DAYS);
		for (int i = 0; i < 5; i++) {
			setInsertDate(con, adminDb.insertEvent(key(40), SITE_A, "export-job", "old/a/" + i, "{}"), twoDaysAgo);
		}
		for (int i = 0; i < 3; i++) {
			setInsertDate(con, adminDb.insertEvent(key(40), SITE_B, "export-job", "old/b/" + i, "{}"), twoDaysAgo);
		}
		adminDb.insertEvent(key(40), SITE_A, "export-job", "new/a", "{}");
		adminDb.insertEvent(null, SITE_A, "announcement", "new/all", "{}");

		Instant cutoff = Instant.now().minus(1, ChronoUnit.DAYS);
		assertEquals(5, adminDb.deleteEventsBefore(SITE_A, cutoff, 2, true), syntax + ": all five old site-A rows, in batches of 2");
		assertEquals(0, count(con, "SELECT COUNT(*) FROM vc_eventlog WHERE subject LIKE 'old/a/%'"), syntax.toString());
		assertEquals(3, count(con, "SELECT COUNT(*) FROM vc_eventlog WHERE subject LIKE 'old/b/%'"), syntax + ": another site's old rows stay");
		assertEquals(2, count(con, "SELECT COUNT(*) FROM vc_eventlog WHERE subject LIKE 'new/%'"), syntax + ": newer rows stay");
		assertEquals(0, adminDb.deleteEventsBefore(SITE_A, cutoff, 2, true), syntax + ": nothing left to delete");

		assertEquals(3, adminDb.deleteEventsBefore(SITE_B, cutoff, 10_000, true), syntax + ": site B's own cleanup");
		update(con, "DELETE FROM vc_eventlog");
	}

	/**
	 * §3.7: the event insert fails (a null payload; then the table missing); the status row is written and committed,
	 * the event is absent, nothing is thrown, and the losses produce one ERROR line.
	 */
	private static void failedEventInsertNeverFailsTheStatusWrite(Connection con, AdminDBTopLevel adminDb, DatabaseSyntax syntax) throws Exception {
		user(con, 50);
		sim(con, 51, 50);
		User owner = new User("owner50", key(50));
		AdminDBTopLevel.EVENT_LOSS_LOG.reset();
		StringWriter log = new StringWriter();
		try (LogCapture ignored = new LogCapture(log, syntax)) {
			// insert path: a null payload violates NOT NULL
			adminDb.insertSimulationJobStatus(status(key(51), owner, 0, 0, SchedulerStatus.WAITING, SITE_A),
					new JobEvent(JobEvent.subjectOf(key(51), 0), null), true);
			assertEquals(SchedulerStatus.WAITING, storedStatus(con, 51, 0), syntax + ": the inserted row is committed");
			// update path, same failure
			adminDb.updateSimulationJobStatus(status(key(51), owner, 0, 0, SchedulerStatus.DISPATCHED, SITE_A),
					new JobEvent(JobEvent.subjectOf(key(51), 0), null), true);
			assertEquals(SchedulerStatus.DISPATCHED, storedStatus(con, 51, 0), syntax + ": the update is committed");
			assertEquals(0, count(con, "SELECT COUNT(*) FROM vc_eventlog"), syntax + ": no event");

			// a payload over 4,000 bytes is refused before the database (a lost event), and the status commits:
			// 4,001 ASCII bytes on the insert path; 4,001 bytes of multi-byte UTF-8 (2,001 characters) on the update path
			adminDb.insertSimulationJobStatus(status(key(51), owner, 2, 0, SchedulerStatus.WAITING, SITE_A),
					new JobEvent(JobEvent.subjectOf(key(51), 2), payloadOfBytes(4001, "x")), true);
			assertEquals(SchedulerStatus.WAITING, storedStatus(con, 51, 2), syntax + ": committed despite a 4,001-byte payload");
			String multiByteOver = payloadOfBytes(4001, "é");
			assertTrue(multiByteOver.length() < 4000, "under 4,000 characters, over 4,000 bytes");
			adminDb.updateSimulationJobStatus(status(key(51), owner, 2, 0, SchedulerStatus.DISPATCHED, SITE_A),
					new JobEvent(JobEvent.subjectOf(key(51), 2), multiByteOver), true);
			assertEquals(SchedulerStatus.DISPATCHED, storedStatus(con, 51, 2), syntax + ": committed despite 4,001 multi-byte bytes");
			assertEquals(0, count(con, "SELECT COUNT(*) FROM vc_eventlog"), syntax + ": no oversized event");
			// the explicit-owner insert refuses it too (no status to protect, so the caller gets the error)
			DataAccessException refused = assertThrows(DataAccessException.class,
					() -> adminDb.insertEvent(key(50), SITE_A, "export-job", "exports/big", payloadOfBytes(4001, "é")), syntax.toString());
			assertTrue(refused.getCause() instanceof EventPayloadTooLargeException, syntax + ": " + refused.getCause());
			assertEquals(0, count(con, "SELECT COUNT(*) FROM vc_eventlog"), syntax + ": nothing inserted");

			// the table missing (DDL not applied, or a missing grant)
			update(con, "ALTER TABLE vc_eventlog RENAME TO vc_eventlog_away");
			try {
				adminDb.updateSimulationJobStatus(status(key(51), owner, 0, 0, SchedulerStatus.RUNNING, SITE_A),
						new JobEvent(JobEvent.subjectOf(key(51), 0), "{}"), true);
				assertEquals(SchedulerStatus.RUNNING, storedStatus(con, 51, 0), syntax + ": committed with the table missing");
				adminDb.insertSimulationJobStatus(status(key(51), owner, 1, 0, SchedulerStatus.WAITING, SITE_A),
						new JobEvent(JobEvent.subjectOf(key(51), 1), "{}"), true);
				assertEquals(SchedulerStatus.WAITING, storedStatus(con, 51, 1), syntax + ": insert committed with the table missing");
			} finally {
				update(con, "ALTER TABLE vc_eventlog_away RENAME TO vc_eventlog");
			}
		}
		assertEquals(0, count(con, "SELECT COUNT(*) FROM vc_eventlog"), syntax + ": no event");
		long errorLines = log.toString().lines().filter(l -> l.startsWith("ERROR") && l.contains("lost")).count();
		assertEquals(1, errorLines, syntax + ": six losses, one ERROR line within the minute:\n" + log);
		assertTrue(log.toString().contains("simulations/51/jobs/0"), syntax + ": names the event:\n" + log);

		// the next event, once the table is back, is written
		adminDb.updateSimulationJobStatus(status(key(51), owner, 0, 0, SchedulerStatus.COMPLETED, SITE_A),
				new JobEvent(JobEvent.subjectOf(key(51), 0), "{\"state\":\"completed\"}"), true);
		assertEquals(1, count(con, "SELECT COUNT(*) FROM vc_eventlog"), syntax + ": written again");
		update(con, "DELETE FROM vc_eventlog");
	}

	/** Rule 3: deleting a user removes their events (cascade); other users' and everyone's events stay. */
	private static void deletingAUserCascades(Connection con, AdminDBTopLevel adminDb, DatabaseSyntax syntax) throws Exception {
		user(con, 60); user(con, 61);
		sim(con, 62, 60);
		adminDb.insertSimulationJobStatus(status(key(62), new User("u60", key(60)), 0, 0, SchedulerStatus.WAITING, SITE_A),
				new JobEvent(JobEvent.subjectOf(key(62), 0), "{}"), true);
		adminDb.insertEvent(key(60), SITE_B, "export-job", "exports/60", "{}");
		long neighbour = id(adminDb.insertEvent(key(61), SITE_A, "export-job", "exports/61", "{}"));
		long everyone = id(adminDb.insertEvent(null, SITE_A, "announcement", "announcement", "{}"));
		assertEquals(2, count(con, "SELECT COUNT(*) FROM vc_eventlog WHERE ownerRef = 60"), syntax.toString());

		assertEquals(1, update(con, "DELETE FROM vc_userinfo WHERE id = 60"), syntax + ": the delete is not refused");
		assertEquals(0, count(con, "SELECT COUNT(*) FROM vc_eventlog WHERE ownerRef = 60"), syntax + ": the user's events are gone");
		assertEquals(List.of(neighbour, everyone), ids(adminDb.getEventsAfter(key(61), SITE_A, 0, 100, true)), syntax + ": neighbours untouched");
	}

	/**
	 * Proposal §5: the row update and its event commit together. Observed from a second connection at the moment of the
	 * commit: before it neither the new status nor the event is visible, after it both are.
	 */
	private static void rowUpdateAndEventCommitTogether(Connection con, TestConnectionFactory conFactory, AdminDBTopLevel adminDb,
														DatabaseSyntax syntax) throws Exception {
		user(con, 70);
		sim(con, 71, 70);
		User owner = new User("owner70", key(70));
		String subject = JobEvent.subjectOf(key(71), 0);
		adminDb.insertSimulationJobStatus(status(key(71), owner, 0, 0, SchedulerStatus.WAITING, SITE_A), null, true);

		List<String> observed = new ArrayList<>();
		conFactory.commitObserver = phase -> observed.add(phase + ": " + storedStatus(con, 71, 0) + ", events=" + eventsOfSubject(con, subject).size());
		try {
			adminDb.updateSimulationJobStatus(status(key(71), owner, 0, 0, SchedulerStatus.DISPATCHED, SITE_A),
					new JobEvent(subject, "{\"state\":\"dispatched\"}"), true);
		} finally {
			conFactory.commitObserver = null;
		}
		assertEquals(List.of("before commit: WAITING, events=0", "after commit: DISPATCHED, events=1"), observed,
				syntax + ": one commit; neither visible before it, both after it");
		update(con, "DELETE FROM vc_eventlog");
	}

	/**
	 * Documents a deployment requirement (proposal §3.8): {@code insertDate} is the database's {@code current_timestamp}
	 * in the <em>writer's</em> session time zone, stored as a zone-less wall-clock time, and the cleanup cutoff is bound
	 * as a wall-clock time in the <em>cleaner's</em> JVM zone. Both JDBC drivers take the session zone from the JVM's
	 * default. So the writer and the cleaner must run in one time zone; otherwise retention is off by the offset. Observed
	 * on dev on 2026-12-01: {@code rest} runs UTC and {@code sched} runs America/New_York, with no {@code TZ} set.
	 */
	private static void retentionNeedsWriterAndCleanerInOneTimeZone(Connection con, AdminDBTopLevel adminDb, DatabaseSyntax syntax) throws Exception {
		user(con, 80);
		TimeZone original = TimeZone.getDefault();
		try {
			// writer (sched) in New York; every AdminDBTopLevel call opens a new connection, which takes the JVM's zone
			TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
			adminDb.insertEvent(key(80), SITE_C, "export-job", "tz/1", "{}");

			// cleaner in the same zone: an event seconds old is not older than an hour
			assertEquals(0, adminDb.deleteEventsBefore(SITE_C, Instant.now().minus(1, ChronoUnit.HOURS), 100, true),
					syntax + ": same zone, retention right");

			// cleaner in UTC (5 h ahead of New York in December): the same event looks 5 h old and is deleted
			TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
			assertEquals(1, adminDb.deleteEventsBefore(SITE_C, Instant.now().minus(1, ChronoUnit.HOURS), 100, true),
					syntax + ": cleaner in another zone deletes a fresh event: retention too short by the offset");

			// writer in UTC, cleaner in New York: an event that should go (cutoff an hour from now) stays
			adminDb.insertEvent(key(80), SITE_C, "export-job", "tz/2", "{}");
			TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
			assertEquals(0, adminDb.deleteEventsBefore(SITE_C, Instant.now().plus(1, ChronoUnit.HOURS), 100, true),
					syntax + ": cleaner behind the writer's zone keeps events too long by the offset");
		} finally {
			TimeZone.setDefault(original);
		}
		update(con, "DELETE FROM vc_eventlog");
	}

	/**
	 * Step 3c: on Oracle, a cleanup batch finds its rows in {@code eventlog_site_insertdate} and never reads the whole table.
	 * 50,000 events over two days and two sites, payloads of 300-900 bytes, with gathered statistics. The plan is the one
	 * Oracle chose when running the statement with production's binds (a 10,000-row batch, a 24 h cutoff), read from
	 * {@code V$SQL_PLAN}: {@code EXPLAIN PLAN} cannot see the binds, and the batch size decides the plan (unbound, 3a's
	 * form explains as nested loops). The control is 3a's {@code id IN (SELECT … FETCH FIRST ? ROWS ONLY)} form, which on
	 * the same data and binds reads the whole table for every batch: the check would catch a return to it.
	 */
	private static void cleanupFindsItsRowsInTheSiteIndexOnOracle(Connection con, EventLogDbDriver driver) throws Exception {
		update(con, "INSERT INTO vc_eventlog (id, ownerRef, serverID, eventType, subject, payload, insertDate)"
				+ " SELECT 1000000 + level, NULL, CASE WHEN MOD(level, 4) = 0 THEN 'SITEB' ELSE 'SITEA' END, 'simulation-job',"
				+ " 'simulations/' || MOD(level, 5000) || '/jobs/0',"
				+ " '{\"message\":\"' || RPAD('x', 300 + MOD(level * 7, 600), 'x') || '\"}',"
				+ " SYSDATE - 2 + level / 25000"
				+ " FROM dual CONNECT BY level <= 50000");
		update(con, "BEGIN DBMS_STATS.GATHER_TABLE_STATS(USER, 'VC_EVENTLOG', cascade => TRUE); END;");
		try {
			List<String> plan = executedPlan(con, driver.deleteEventsBeforeSql());
			// the rows are found in the index alone, under COUNT STOPKEY: a range scan, or (with many old rows in a small
			// index, as here) a fast full scan of the index that stops at the batch size; the table is never read to find them
			assertTrue(plan.contains("COUNT STOPKEY"), "cleanup plan: " + plan);
			assertTrue(plan.contains("INDEX RANGE SCAN EVENTLOG_SITE_INSERTDATE")
					|| plan.contains("INDEX FAST FULL SCAN EVENTLOG_SITE_INSERTDATE"), "cleanup plan: " + plan);
			assertTrue(plan.stream().noneMatch(step -> step.startsWith("TABLE ACCESS")), "cleanup plan: " + plan);

			String step3aForm = "DELETE FROM vc_eventlog WHERE vc_eventlog.id IN (SELECT vc_eventlog.id FROM vc_eventlog"
					+ " WHERE vc_eventlog.serverID = ? AND vc_eventlog.insertDate < CAST(? AS DATE) FETCH FIRST ? ROWS ONLY)";
			List<String> controlPlan = executedPlan(con, step3aForm);
			assertTrue(controlPlan.contains("TABLE ACCESS FULL VC_EVENTLOG"), "control: 3a's form reads the whole table: " + controlPlan);
		} finally {
			update(con, "DELETE FROM vc_eventlog");
			update(con, "BEGIN DBMS_STATS.DELETE_TABLE_STATS(USER, 'VC_EVENTLOG', cascade_indexes => TRUE); END;");
		}
	}

	/**
	 * Runs the cleanup statement {@code sql} once on Oracle with production's binds (site A, a 24 h cutoff, 10,000 rows),
	 * rolls it back, and returns the plan Oracle ran, each step as "OPERATION OPTIONS OBJECT" in plan order. A marker
	 * comment makes the cursor new, so its plan is chosen with these binds and these statistics.
	 */
	private static List<String> executedPlan(Connection con, String sql) throws Exception {
		String marker = "eventlog3c-" + java.util.UUID.randomUUID();
		con.setAutoCommit(false);
		try (PreparedStatement ps = con.prepareStatement(sql + " /* " + marker + " */")) {
			ps.setString(1, SITE_A.toString());
			ps.setTimestamp(2, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
			ps.setInt(3, 10_000);
			assertEquals(10_000, ps.executeUpdate(), "a full batch");
		} finally {
			con.rollback();
			con.setAutoCommit(true);
		}
		List<String> steps = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement("SELECT p.operation, p.options, p.object_name FROM v$sql_plan p"
				+ " WHERE p.sql_id = (SELECT s.sql_id FROM v$sql s WHERE s.sql_text LIKE ? AND s.sql_text LIKE 'DELETE%' AND ROWNUM = 1)"
				+ " AND p.child_number = 0 ORDER BY p.id")) {
			ps.setString(1, "%" + marker + "%");
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					steps.add((rs.getString(1) + " " + (rs.getString(2) == null ? "" : rs.getString(2)) + " "
							+ (rs.getString(3) == null ? "" : rs.getString(3))).replaceAll("\\s+", " ").trim());
				}
			}
		}
		assertTrue(!steps.isEmpty(), "found the plan of " + marker);
		return steps;
	}

	// ---- helpers ----

	/** A JSON payload of exactly {@code bytes} bytes of UTF-8, filled with {@code fill} (1 or 2 bytes) plus ASCII padding. */
	private static String payloadOfBytes(int bytes, String fill) {
		String head = "{\"m\":\"";
		String tail = "\"}";
		int room = bytes - head.length() - tail.length();
		int fillBytes = fill.getBytes(StandardCharsets.UTF_8).length;
		StringBuilder body = new StringBuilder(fill.repeat(room / fillBytes));
		body.append("x".repeat(room % fillBytes));
		return head + body + tail;
	}

	private static SimulationJobStatusPersistent status(KeyValue simKey, User user, int jobIndex, int taskID,
														SchedulerStatus schedulerStatus, VCellServerID site) {
		Date now = new Date();
		return new SimulationJobStatusPersistent(site, new VCSimulationIdentifier(simKey, user), jobIndex, now,
				schedulerStatus, taskID, SimulationMessagePersistent.MESSAGE_JOB_WAITING,
				new SimulationQueueEntryStatusPersistent(now, 0, SimulationJobStatusPersistent.SimulationQueueID.QUEUE_ID_NULL),
				new SimulationExecutionStatusPersistent(now, null, now, null, false, null));
	}

	private static SchedulerStatus storedStatus(Connection con, long simKey, int jobIndex) throws Exception {
		int number = count(con, "SELECT schedulerStatus FROM vc_simulationjob WHERE simRef = " + simKey + " AND jobIndex = " + jobIndex);
		for (SchedulerStatus s : SchedulerStatus.values()) {
			if (s.getDatabaseNumber() == number) return s;
		}
		throw new IllegalStateException("unknown schedulerStatus " + number);
	}

	private static List<EventLogEntry> eventsOfSubject(Connection con, String subject) throws Exception {
		try (PreparedStatement ps = con.prepareStatement("SELECT * FROM vc_eventlog WHERE subject = ? ORDER BY id")) {
			ps.setString(1, subject);
			try (ResultSet rs = ps.executeQuery()) {
				List<EventLogEntry> events = new java.util.ArrayList<>();
				while (rs.next()) {
					events.add(EventLogTable.table.getEventLogEntry(rs));
				}
				return events;
			}
		}
	}

	private static void setInsertDate(Connection con, KeyValue eventKey, Instant insertDate) throws Exception {
		try (PreparedStatement ps = con.prepareStatement("UPDATE vc_eventlog SET insertDate = ? WHERE id = ?")) {
			ps.setTimestamp(1, Timestamp.from(insertDate));
			ps.setLong(2, id(eventKey));
			assertEquals(1, ps.executeUpdate());
		}
	}

	private static KeyValue key(long id) {
		return new KeyValue(Long.toString(id));
	}

	private static long id(KeyValue key) {
		return Long.parseLong(key.toString());
	}

	private static List<Long> ids(List<EventLogEntry> events) {
		return events.stream().map(e -> id(e.id())).toList();
	}

	private static void user(Connection con, long id) throws Exception {
		update(con, "INSERT INTO vc_userinfo (id) VALUES (" + id + ")");
	}

	private static void sim(Connection con, long id, long owner) throws Exception {
		update(con, "INSERT INTO vc_simulation (id, ownerRef) VALUES (" + id + "," + owner + ")");
	}

	private static int update(Connection con, String sql) throws Exception {
		try (Statement stmt = con.createStatement()) {
			return stmt.executeUpdate(sql);
		}
	}

	private static int count(Connection con, String sql) throws Exception {
		try (Statement stmt = con.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
			assertTrue(rs.next(), sql);
			return rs.getInt(1);
		}
	}

	/** Captures AdminDBTopLevel's log (the logger EventLossLog writes to). */
	private static final class LogCapture implements AutoCloseable {
		private final WriterAppender appender;
		private final LoggerContext context = LoggerContext.getContext(false);
		private final org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger) AbstractDBTopLevel.lg;

		LogCapture(StringWriter target, DatabaseSyntax syntax) {
			appender = WriterAppender.newBuilder().setTarget(target).setName("EventLogSqlTest-" + syntax)
					.setLayout(PatternLayout.newBuilder().withPattern("%level %msg%n").build()).build();
			appender.start();
			context.getConfiguration().addLoggerAppender(logger, appender);
			context.updateLoggers();
		}

		@Override public void close() {
			context.getConfiguration().getLoggerConfig(logger.getName()).removeAppender(appender.getName());
			context.updateLoggers();
			appender.stop();
		}
	}

	interface CommitObserver {
		void observe(String phase) throws Exception;
	}

	/** One fresh JDBC connection per call, with a real key factory (the job insert uses {@code newSeq}). */
	private static final class TestConnectionFactory implements ConnectionFactory {
		private final String url;
		private final String dbUser;
		private final DatabaseSyntax syntax;
		private final KeyFactory keyFactory;

		TestConnectionFactory(String url, String dbUser, DatabaseSyntax syntax, KeyFactory keyFactory) {
			this.url = url;
			this.dbUser = dbUser;
			this.syntax = syntax;
			this.keyFactory = keyFactory;
		}

		/** when set, called just before and just after every commit of a connection this factory hands out */
		volatile CommitObserver commitObserver;

		Connection open() throws SQLException {
			return DriverManager.getConnection(url, dbUser, PASSWORD);
		}

		@Override public Connection getConnection(Object lock) throws SQLException {
			Connection con = open();
			con.setAutoCommit(false);
			return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
					(proxy, method, args) -> {
						CommitObserver observer = commitObserver;
						boolean commit = method.getName().equals("commit") && method.getParameterCount() == 0;
						if (commit && observer != null) observer.observe("before commit");
						try {
							Object result = method.invoke(con, args);
							if (commit && observer != null) observer.observe("after commit");
							return result;
						} catch (InvocationTargetException e) {
							throw e.getCause();
						}
					});
		}
		@Override public void failed(Connection con, Object lock) throws SQLException { release(con, lock); }
		@Override public void release(Connection con, Object lock) throws SQLException { if (!con.isClosed()) con.close(); }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { return keyFactory; }
		@Override public DatabaseSyntax getDatabaseSyntax() { return syntax; }
	}
}
