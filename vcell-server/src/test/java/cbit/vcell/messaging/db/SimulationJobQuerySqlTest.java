package cbit.vcell.messaging.db;

import cbit.vcell.server.BioModelLink;
import cbit.vcell.server.MathModelLink;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.document.KeyValue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The v2 job query's SQL ({@link SimulationJobQueryDbDriver}, docs/api-v2-run-control-design.md §2.6) on Oracle and on
 * PostgreSQL: the real {@code vc_simulationjob} DDL, stand-ins for the tables it joins (only the columns read).
 *
 * <ul>
 *   <li>newest first by {@code (submitDate, id)}: ties on the date are broken by the key;</li>
 *   <li>keyset paging: pages of 2 neither skip nor repeat a row while rows change state and new jobs arrive;</li>
 *   <li>each filter, including the owner; a hostile string in a filter is a value, never SQL;</li>
 *   <li>{@code submittedFrom}/{@code submittedTo} with a fraction of a second on Oracle's whole-second {@code DATE};</li>
 *   <li>the latest linking document per simulation (BioModel over MathModel, newest version), one row per job.</li>
 * </ul>
 *
 * <p>Rows are inserted with bound timestamps, so they keep their time of day on PostgreSQL too; sched's own job writes
 * bind them too since #2409 (the other five tables still write {@code VersionTable.formatDateToOracle} literals, #2310). Tagged Oracle_IT because it needs the Oracle image.
 */
@Tag("Oracle_IT")
@ResourceLock("jvmDefaultTimeZone") // daylightSavingGap sets the JVM's default zone; tests that do take this lock
public class SimulationJobQuerySqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static final LocalDateTime DAY1 = LocalDateTime.of(2026, 11, 28, 9, 0, 0);
	private static final LocalDateTime DAY2 = LocalDateTime.of(2026, 11, 29, 9, 0, 0);
	private static final LocalDateTime DAY3 = LocalDateTime.of(2026, 11, 30, 9, 0, 0);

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
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, DatabaseSyntax.ORACLE);
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, DatabaseSyntax.POSTGRES);
		}
	}

	private static void checkAll(Connection con, DatabaseSyntax syntax) throws Exception {
		con.setAutoCommit(true);
		createTables(con, syntax);
		SimulationJobQueryDbDriver driver = new SimulationJobQueryDbDriver(syntax);
		fixtures(con);
		newestFirstWithTiesBrokenByKey(con, driver);
		pagingNeitherSkipsNorRepeatsWhileRowsChange(con, driver);
		filters(con, driver);
		hostileFilterValuesAreValues(con, driver);
		submitTimeBoundsWithFractions(con, driver);
		latestDocumentPerSimulation(con, driver);
		unreadableRowsAreLeftOutAndPagedPast(con, driver);
		daylightSavingGap(con, driver);
	}

	/**
	 * Pods run with -Duser.timezone=America/New_York (#2335). A job submitted at 02:30 on 2026-03-08, in New York's
	 * spring-forward gap, keeps its stored wall-clock time: read and bound as LocalDateTime, never through
	 * java.sql.Timestamp, which moves it to 03:30, so that paging repeats the job submitted at 03:15 and a bound at
	 * 02:30 misses it.
	 */
	private static void daylightSavingGap(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		update(con, "INSERT INTO vc_userinfo (id, userid) VALUES (3, 'carol')");
		update(con, "INSERT INTO vc_simulation (id, name, ownerRef, mathRef) VALUES (30, 'sim thirty', 3, 300)");
		job(con, 3001, 30, 0, 16, DAY1, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
		job(con, 3002, 30, 1, 16, DAY1, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
		job(con, 3003, 30, 2, 16, DAY1, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
		// wall-clock literals, whatever the JVM's zone
		update(con, "UPDATE vc_simulationjob SET submitDate = TIMESTAMP '2026-03-08 03:15:00' WHERE id = 3001");
		update(con, "UPDATE vc_simulationjob SET submitDate = TIMESTAMP '2026-03-08 02:30:00' WHERE id = 3002");
		update(con, "UPDATE vc_simulationjob SET submitDate = TIMESTAMP '2026-03-08 01:45:00' WHERE id = 3003");
		LocalDateTime gap = LocalDateTime.of(2026, 3, 8, 2, 30, 0);
		KeyValue carol = new KeyValue("3");
		java.util.TimeZone saved = java.util.TimeZone.getDefault();
		java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"));
		try {
			SimulationJobQuery.Page all = driver.query(con, query(carol, null, null, 100));
			assertEquals(List.of(3001L, 3002L, 3003L), keys(all), "order");
			assertEquals(gap, all.rows().get(1).position().submitDate(), "the wall-clock time in the gap is kept");

			List<Long> seen = new ArrayList<>();
			SimulationJobQuery.Position after = null;
			int pages = 0;
			do {
				SimulationJobQuery.Page page = driver.query(con, query(carol, null, after, 1));
				seen.addAll(keys(page));
				after = page.next();
				assertTrue(++pages <= 4, "paging terminates");
			} while (after != null);
			assertEquals(List.of(3001L, 3002L, 3003L), seen, "pages of 1 neither repeat nor skip a job");

			assertEquals(List.of(3002L), keys(driver.query(con,
					new SimulationJobQuery(carol, null, gap, gap, null, null, null, null, null, null, 100))), "bounds in the gap");
		} finally {
			java.util.TimeZone.setDefault(saved);
		}
	}

	private static void createTables(Connection con, DatabaseSyntax syntax) throws Exception {
		String number = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC";
		String text = syntax == DatabaseSyntax.ORACLE ? "VARCHAR2(255)" : "VARCHAR(255)";
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + number + " PRIMARY KEY, userid " + text + ")");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + number + " PRIMARY KEY, name " + text + ", ownerRef " + number
					+ " NOT NULL, mathRef " + number + ", taskDesc " + text + ")");
			stmt.executeUpdate(SimulationJobTable.table.getCreateSQL(syntax));
			stmt.executeUpdate("CREATE TABLE vc_biomodel (id " + number + " PRIMARY KEY, name " + text + ", versionBranchID " + number + ")");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsim (id " + number + " PRIMARY KEY, biomodelRef " + number + ", simRef " + number + ")");
			stmt.executeUpdate("CREATE TABLE vc_simcontext (id " + number + " PRIMARY KEY, name " + text + ", versionBranchID " + number
					+ ", mathRef " + number + ")");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsimcontext (id " + number + " PRIMARY KEY, biomodelRef " + number
					+ ", simContextRef " + number + ")");
			stmt.executeUpdate("CREATE TABLE vc_mathmodel (id " + number + " PRIMARY KEY, name " + text + ", versionBranchID " + number + ")");
			stmt.executeUpdate("CREATE TABLE vc_mathmodelsim (id " + number + " PRIMARY KEY, mathmodelRef " + number + ", simRef " + number + ")");
		}
	}

	/*
	 * Users 1 (alice) and 2 (bob). Simulations: 10 (alice, math 100), 11 (alice, math 101), 20 (bob, math 200).
	 * Jobs (id: sim, submitted, state, site, host, hasData):
	 *   1001: 10, DAY1, completed, REL,   nodeA, data
	 *   1002: 10, DAY2, completed, REL,   nodeA, data
	 *   1003: 11, DAY2, running,   ALPHA, nodeB, -        (same date as 1002: the key breaks the tie)
	 *   1004: 11, DAY2, queued,    ALPHA, -,     -
	 *   1005: 10, DAY3, failed,    REL,   nodeC, -
	 *   2001: 20, DAY3, completed, REL,   nodeA, data     (bob)
	 */
	private static void fixtures(Connection con) throws Exception {
		update(con, "INSERT INTO vc_userinfo (id, userid) VALUES (1, 'alice')");
		update(con, "INSERT INTO vc_userinfo (id, userid) VALUES (2, 'bob')");
		update(con, "INSERT INTO vc_simulation (id, name, ownerRef, mathRef) VALUES (10, 'sim ten', 1, 100)");
		update(con, "INSERT INTO vc_simulation (id, name, ownerRef, mathRef) VALUES (11, 'sim eleven', 1, 101)");
		update(con, "INSERT INTO vc_simulation (id, name, ownerRef, mathRef) VALUES (20, 'sim twenty', 2, 200)");
		job(con, 1001, 10, 0, 16, DAY1, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
		job(con, 1002, 10, 0, 32, DAY2, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
		job(con, 1003, 11, 0, 16, DAY2, SchedulerStatus.RUNNING, "ALPHA", "nodeB", false);
		job(con, 1004, 11, 1, 16, DAY2, SchedulerStatus.QUEUED, "ALPHA", null, false);
		job(con, 1005, 10, 0, 48, DAY3, SchedulerStatus.FAILED, "REL", "nodeC", false);
		job(con, 2001, 20, 0, 16, DAY3, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
	}

	private static SimulationJobQuery query(KeyValue owner, Set<SchedulerStatus> states, SimulationJobQuery.Position after, int limit) {
		return new SimulationJobQuery(owner, states, null, null, null, null, null, null, null, after, limit);
	}

	private static List<Long> keys(SimulationJobQuery.Page page) {
		List<Long> keys = new ArrayList<>();
		for (SimulationJobQuery.Row r : page.rows()) {
			keys.add(Long.parseLong(r.position().jobKey().toString()));
		}
		return keys;
	}

	private static Set<Integer> job0TaskIds(SimulationJobQuery.Page page, String simKey) {
		Set<Integer> ids = new java.util.HashSet<>();
		for (SimulationJobQuery.Job0Task t : page.job0Tasks().getOrDefault(new KeyValue(simKey), List.of())) {
			ids.add(t.taskID());
		}
		return ids;
	}

	private static void newestFirstWithTiesBrokenByKey(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		SimulationJobQuery.Page all = driver.query(con, query(null, null, null, 500));
		assertEquals(List.of(2001L, 1005L, 1004L, 1003L, 1002L, 1001L), keys(all));
		assertFalse(all.hasMore());
		assertNull(all.next());
		// job 0's tasks of each simulation on the page, which decide each job's run (P5-1a)
		assertEquals(Set.of(16, 32, 48), job0TaskIds(all, "10"));
		assertEquals(Set.of(16), job0TaskIds(all, "11"));
		assertEquals(Set.of(16), job0TaskIds(all, "20"));
		assertEquals(DAY3, all.job0Tasks().get(new KeyValue("10")).stream().filter(t -> t.taskID() == 48).findFirst().orElseThrow()
				.submitDate().toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDateTime());
		SimulationJobQuery.Row first = all.rows().get(0);
		assertEquals(DAY3, first.position().submitDate());
		assertEquals("bob", first.status().simulationMetadata.owner.getName());
		assertEquals("sim twenty", first.status().simulationMetadata.simname);
		assertEquals(SchedulerStatus.COMPLETED, first.status().jobStatus.getSchedulerStatus());
		assertTrue(first.status().jobStatus.hasData());
	}

	private static void pagingNeitherSkipsNorRepeatsWhileRowsChange(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		KeyValue alice = new KeyValue("1");
		SimulationJobQuery.Page p1 = driver.query(con, query(alice, null, null, 2));
		assertEquals(List.of(1005L, 1004L), keys(p1));
		assertTrue(p1.hasMore());

		// between pages: a row already read and a row not yet read change state, and a new job arrives
		update(con, "UPDATE vc_simulationjob SET schedulerStatus = " + SchedulerStatus.RUNNING.getDatabaseNumber() + " WHERE id = 1004");
		update(con, "UPDATE vc_simulationjob SET schedulerStatus = " + SchedulerStatus.COMPLETED.getDatabaseNumber() + " WHERE id = 1003");
		job(con, 1006, 11, 0, 64, DAY3.plusHours(1), SchedulerStatus.WAITING, "ALPHA", null, false);

		SimulationJobQuery.Page p2 = driver.query(con, query(alice, null, p1.next(), 2));
		assertEquals(List.of(1003L, 1002L), keys(p2));
		assertEquals(SchedulerStatus.COMPLETED, p2.rows().get(0).status().jobStatus.getSchedulerStatus(), "the page shows the current state");
		assertTrue(p2.hasMore());
		SimulationJobQuery.Page p3 = driver.query(con, query(alice, null, p2.next(), 2));
		assertEquals(List.of(1001L), keys(p3));
		assertFalse(p3.hasMore());
		assertNull(p3.next());

		// an exactly full last page says there is no more
		SimulationJobQuery.Page exact = driver.query(con, query(alice, null, p2.next(), 1));
		assertEquals(List.of(1001L), keys(exact));
		assertFalse(exact.hasMore());

		update(con, "DELETE FROM vc_simulationjob WHERE id = 1006");
		update(con, "UPDATE vc_simulationjob SET schedulerStatus = " + SchedulerStatus.QUEUED.getDatabaseNumber() + " WHERE id = 1004");
		update(con, "UPDATE vc_simulationjob SET schedulerStatus = " + SchedulerStatus.RUNNING.getDatabaseNumber() + " WHERE id = 1003");
	}

	private static void filters(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		KeyValue alice = new KeyValue("1");
		assertEquals(List.of(1005L, 1004L, 1003L, 1002L, 1001L), keys(driver.query(con, query(alice, null, null, 100))), "owner");
		assertEquals(List.of(2001L), keys(driver.query(con, query(new KeyValue("2"), null, null, 100))), "other owner");
		assertEquals(List.of(1004L, 1003L), keys(driver.query(con,
				query(alice, EnumSet.of(SchedulerStatus.RUNNING, SchedulerStatus.QUEUED), null, 100))), "states");
		assertEquals(List.of(1005L, 1002L, 1001L), keys(driver.query(con,
				new SimulationJobQuery(null, null, null, null, new KeyValue("10"), null, null, null, null, null, 100))), "simulation");
		assertEquals(List.of(2001L, 1002L, 1001L), keys(driver.query(con,
				new SimulationJobQuery(null, null, null, null, null, true, null, null, null, null, 100))), "has data");
		assertEquals(List.of(1005L, 1004L, 1003L), keys(driver.query(con,
				new SimulationJobQuery(null, null, null, null, null, false, null, null, null, null, 100))), "has no data");
		assertEquals(List.of(1004L, 1003L), keys(driver.query(con,
				new SimulationJobQuery(null, null, null, null, null, null, "alpha", null, null, null, 100))), "site, any case");
		assertEquals(List.of(1003L), keys(driver.query(con,
				new SimulationJobQuery(null, null, null, null, null, null, null, "NODEB", null, null, 100))), "host, any case");
		assertEquals(List.of(1005L), keys(driver.query(con,
				new SimulationJobQuery(null, null, null, null, null, null, null, null, 48, null, 100))), "task id");
		assertEquals(List.of(1004L, 1003L, 1002L), keys(driver.query(con,
				new SimulationJobQuery(alice, null, DAY2, DAY2, null, null, null, null, null, null, 100))), "submitted, inclusive");
	}

	private static void hostileFilterValuesAreValues(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		for (String hostile : List.of("REL' OR '1'='1", "x') OR 1=1 --", "'; DELETE FROM vc_simulationjob; --")) {
			assertEquals(List.of(), keys(driver.query(con,
					new SimulationJobQuery(null, null, null, null, null, null, hostile, hostile, null, null, 100))), hostile);
		}
		assertEquals(6, keys(driver.query(con, query(null, null, null, 100))).size(), "nothing was deleted");
	}

	private static void submitTimeBoundsWithFractions(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		// DAY2 is 09:00:00 exactly: a lower bound half a second later excludes it, an upper bound half a second later includes it
		LocalDateTime justAfter = DAY2.plusNanos(500_000_000);
		assertEquals(List.of(2001L, 1005L), keys(driver.query(con,
				new SimulationJobQuery(null, null, justAfter, null, null, null, null, null, null, null, 100))), "from, rounded up");
		assertEquals(List.of(1004L, 1003L, 1002L, 1001L), keys(driver.query(con,
				new SimulationJobQuery(null, null, null, justAfter, null, null, null, null, null, null, 100))), "to, rounded down");
	}

	private static void latestDocumentPerSimulation(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		// sim 10: two BioModel versions link it (500 old, 501 new); the newer one has two applications, one with sim 10's math
		update(con, "INSERT INTO vc_biomodel (id, name, versionBranchID) VALUES (500, 'model v1', 499)");
		update(con, "INSERT INTO vc_biomodel (id, name, versionBranchID) VALUES (501, 'model v2', 499)");
		update(con, "INSERT INTO vc_biomodelsim (id, biomodelRef, simRef) VALUES (1, 500, 10)");
		update(con, "INSERT INTO vc_biomodelsim (id, biomodelRef, simRef) VALUES (2, 501, 10)");
		update(con, "INSERT INTO vc_simcontext (id, name, versionBranchID, mathRef) VALUES (600, 'app old', 599, 100)");
		update(con, "INSERT INTO vc_simcontext (id, name, versionBranchID, mathRef) VALUES (601, 'app', 599, 100)");
		update(con, "INSERT INTO vc_simcontext (id, name, versionBranchID, mathRef) VALUES (602, 'other app', 598, 999)");
		update(con, "INSERT INTO vc_biomodelsimcontext (id, biomodelRef, simContextRef) VALUES (1, 500, 600)");
		update(con, "INSERT INTO vc_biomodelsimcontext (id, biomodelRef, simContextRef) VALUES (2, 501, 601)");
		update(con, "INSERT INTO vc_biomodelsimcontext (id, biomodelRef, simContextRef) VALUES (3, 501, 602)");
		// sim 11: two MathModel versions
		update(con, "INSERT INTO vc_mathmodel (id, name, versionBranchID) VALUES (700, 'math v1', 699)");
		update(con, "INSERT INTO vc_mathmodel (id, name, versionBranchID) VALUES (701, 'math v2', 699)");
		update(con, "INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (1, 700, 11)");
		update(con, "INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (2, 701, 11)");

		SimulationJobQuery.Page page = driver.query(con, query(null, null, null, 100));
		assertEquals(List.of(2001L, 1005L, 1004L, 1003L, 1002L, 1001L), keys(page), "one row per job, however many links");
		for (SimulationJobQuery.Row r : page.rows()) {
			SimpleJobStatus s = r.status();
			String sim = s.jobStatus.getVCSimulationIdentifier().getSimulationKey().toString();
			switch (sim) {
				case "10" -> {
					BioModelLink link = assertInstanceOf(BioModelLink.class, s.simulationDocumentLink);
					assertEquals("501", link.bioModelKey);
					assertEquals("model v2", link.bioModelName);
					assertEquals("app", link.simContextName);
				}
				case "11" -> {
					MathModelLink link = assertInstanceOf(MathModelLink.class, s.simulationDocumentLink);
					assertEquals("701", link.mathModelKey);
					assertEquals("math v2", link.mathModelName);
				}
				default -> assertNull(s.simulationDocumentLink, "no document links sim " + sim);
			}
		}
	}

	/**
	 * Rows the parser cannot read (a scheduler status this software does not know; a NULL queueID, as on old data) are
	 * left out, never fail the page, and never stop paging: the cursor moves past them, so a page can be empty and still
	 * have a next page.
	 */
	private static void unreadableRowsAreLeftOutAndPagedPast(Connection con, SimulationJobQueryDbDriver driver) throws Exception {
		job(con, 1007, 10, 1, 32, DAY2, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
		job(con, 1008, 11, 1, 8, DAY1, SchedulerStatus.COMPLETED, "REL", "nodeA", true);
		update(con, "UPDATE vc_simulationjob SET schedulerStatus = 99 WHERE id = 1007");
		update(con, "UPDATE vc_simulationjob SET queueID = NULL WHERE id = 1008");
		KeyValue alice = new KeyValue("1");
		List<Long> good = List.of(1005L, 1004L, 1003L, 1002L, 1001L);

		assertEquals(good, keys(driver.query(con, query(alice, null, null, 100))), "one page");
		for (int limit : new int[]{1, 2, 3}) {
			List<Long> seen = new ArrayList<>();
			int pages = 0;
			boolean sawAnEmptyPageWithMore = false;
			SimulationJobQuery.Position after = null;
			do {
				SimulationJobQuery.Page page = driver.query(con, query(alice, null, after, limit));
				seen.addAll(keys(page));
				sawAnEmptyPageWithMore |= page.rows().isEmpty() && page.hasMore();
				after = page.next();
				assertTrue(++pages <= 7, "paging terminates");
			} while (after != null);
			assertEquals(good, seen, "limit " + limit);
			if (limit == 1) {
				assertEquals(7, pages, "a page for each of the 7 rows read, two of them empty");
				assertTrue(sawAnEmptyPageWithMore);
			}
		}
		update(con, "DELETE FROM vc_simulationjob WHERE id IN (1007, 1008)");
	}

	private static void job(Connection con, long id, long simKey, int jobIndex, int taskID, LocalDateTime submitted,
							SchedulerStatus status, String site, String host, boolean hasData) throws Exception {
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO vc_simulationjob"
				+ " (id, simRef, submitDate, taskID, schedulerStatus, latestUpdateDate, serverID, jobIndex, computeHost, hasData, statusMsg, queueID)"
				+ " VALUES (?,?,?,?,?,?,?,?,?,?,?,2)")) {   // queueID 2 = QUEUE_ID_NULL; sched always writes one
			ps.setLong(1, id);
			ps.setLong(2, simKey);
			ps.setTimestamp(3, Timestamp.valueOf(submitted));
			ps.setInt(4, taskID);
			ps.setInt(5, status.getDatabaseNumber());
			ps.setTimestamp(6, Timestamp.valueOf(submitted));
			ps.setString(7, site);
			ps.setInt(8, jobIndex);
			ps.setString(9, host);
			ps.setString(10, hasData ? "Y" : null);
			ps.setString(11, "job " + id);   // the row parser needs a stored message; sched always writes one
			ps.executeUpdate();
		}
	}

	private static int update(Connection con, String sql) throws Exception {
		try (Statement stmt = con.createStatement()) {
			return stmt.executeUpdate(sql);
		}
	}
}
