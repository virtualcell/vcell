package cbit.vcell.messaging.db;

import cbit.vcell.messaging.db.SimRunRequest.Kind;
import cbit.vcell.messaging.db.SimRunRequest.State;
import cbit.vcell.modeldb.AbstractDBTopLevel;
import cbit.vcell.modeldb.AdminDBTopLevel;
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
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code vc_simrunrequest} store (docs/sched-run-request-proposal.md §3.1, §3.4, §4, §5): the real
 * {@link SimRunRequestTable} DDL and indexes and the real {@link SimRunRequestDbDriver} SQL, on Oracle and on
 * PostgreSQL.
 *
 * <ul>
 *   <li>insert, then read PENDING rows by site, in id order, with the limit; another site's rows are not returned;</li>
 *   <li>read one simulation's PENDING rows, on any site, in id order (vcell-rest's v1 start, stop and status);</li>
 *   <li>the owner and {@code baseTaskID} are read from the database at insert;</li>
 *   <li>the conditional complete changes one row once and zero rows the second time;</li>
 *   <li>{@code ON DELETE CASCADE} from {@code vc_simulation} and from {@code vc_userinfo} (owner and requester);</li>
 *   <li>cleanup deletes old ACCEPTED and REJECTED rows and never a PENDING one;</li>
 *   <li>a missing simulation or requester is {@link ObjectNotFoundException}, not an SQL error.</li>
 * </ul>
 *
 * <p>{@code vc_userinfo} and {@code vc_simulation} are stand-ins with only the columns the driver reads; the
 * stand-in simulation's owner has no foreign key, so a user can be deleted under it. Tagged Oracle_IT (regression
 * group) because it needs the Oracle image, like SimulationJobDoneIsFinalSqlTest.
 */
@Tag("Oracle_IT")
public class SimRunRequestSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static final VCellServerID SITE_A = VCellServerID.getServerID("SITEA");
	private static final VCellServerID SITE_B = VCellServerID.getServerID("SITEB");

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
		pollFailureIsQuietAndNotRetried(url, "system", DatabaseSyntax.ORACLE);
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, DatabaseSyntax.POSTGRES);
		}
		pollFailureIsQuietAndNotRetried(postgres.getJdbcUrl(), "vcell", DatabaseSyntax.POSTGRES);
	}

	private static void checkAll(Connection con, DatabaseSyntax syntax) throws Exception {
		con.setAutoCommit(true);
		createTables(con, syntax);
		SimRunRequestDbDriver driver = new SimRunRequestDbDriver();
		insertAndReadPendingBySiteInOrder(con, driver, syntax);
		baseTaskIdIsJobZerosLatestTaskOnAnySite(con, driver, syntax);
		completeChangesOneRowOnce(con, driver, syntax);
		cascadeFromSimulation(con, driver, syntax);
		cascadeFromUser(con, driver, syntax);
		cleanupNeverDeletesPending(con, driver, syntax);
		missingSimulationOrRequesterIsNotFound(con, driver, syntax);
		acceptedStartOfRunIsFoundUnderNewerRequests(con, driver, syntax);
	}

	private static void createTables(Connection con, DatabaseSyntax syntax) throws Exception {
		String number = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC";
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + number + " PRIMARY KEY)");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + number + " PRIMARY KEY, ownerRef " + number + " NOT NULL)");
			stmt.executeUpdate(SimulationJobTable.table.getCreateSQL(syntax));
			stmt.executeUpdate(SimRunRequestTable.table.getCreateSQL(syntax));
			for (String indexSql : SimRunRequestTable.table.getCreateIndexSQL()) {
				stmt.executeUpdate(indexSql);
			}
		}
	}

	private static void insertAndReadPendingBySiteInOrder(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 1); user(con, 2);
		sim(con, 10, 1); sim(con, 11, 1);

		// inserted out of key order: the poll orders by id, not by insertion
		driver.insertSimRunRequest(con, key(104), key(10), SITE_A, Kind.START, key(1), null);
		SimRunRequest start = driver.insertSimRunRequest(con, key(101), key(10), SITE_A, Kind.START, key(1), null);
		driver.insertSimRunRequest(con, key(102), key(11), SITE_A, Kind.STOP, key(2), 3);
		driver.insertSimRunRequest(con, key(103), key(11), SITE_B, Kind.START, key(1), null);

		assertEquals(key(101), start.id(), syntax.toString());
		assertEquals(key(10), start.simKey(), syntax.toString());
		assertEquals(SITE_A, start.serverID(), syntax.toString());
		assertEquals(Kind.START, start.kind(), syntax.toString());
		assertEquals(key(1), start.ownerKey(), syntax + ": owner read from vc_simulation");
		assertEquals(key(1), start.requesterKey(), syntax.toString());
		assertEquals(SimRunRequestDbDriver.NO_TASK, start.baseTaskID(), syntax + ": no task yet");
		assertNull(start.runID(), syntax.toString());
		assertEquals(State.PENDING, start.state(), syntax.toString());
		assertNull(start.problem(), syntax.toString());
		assertNull(start.detail(), syntax.toString());
		assertNotNull(start.createDate(), syntax.toString());
		assertNull(start.processDate(), syntax.toString());

		SimRunRequest stop = driver.getSimRunRequest(con, key(102));
		assertEquals(Kind.STOP, stop.kind(), syntax.toString());
		assertEquals(key(1), stop.ownerKey(), syntax + ": the owner, not the requester");
		assertEquals(key(2), stop.requesterKey(), syntax.toString());
		assertNull(stop.baseTaskID(), syntax + ": STOP has no baseTaskID");
		assertEquals(3, stop.runID(), syntax.toString());

		assertEquals(List.of(key(101), key(102), key(104)), ids(driver.getPendingSimRunRequests(con, SITE_A, 50)), syntax + ": site A in id order");
		assertEquals(List.of(key(101), key(102)), ids(driver.getPendingSimRunRequests(con, SITE_A, 2)), syntax + ": limit");
		assertEquals(List.of(key(103)), ids(driver.getPendingSimRunRequests(con, SITE_B, 50)), syntax + ": site B only");
		assertEquals(List.of(), ids(driver.getPendingSimRunRequests(con, VCellServerID.getServerID("SITEC"), 50)), syntax + ": no rows");

		assertEquals(List.of(key(101), key(104)), ids(driver.getPendingSimRunRequestsOfSimulation(con, key(10))), syntax + ": one simulation's, in id order");
		assertEquals(List.of(key(102), key(103)), ids(driver.getPendingSimRunRequestsOfSimulation(con, key(11))), syntax + ": on any site");
		assertEquals(List.of(), ids(driver.getPendingSimRunRequestsOfSimulation(con, key(12))), syntax + ": none");

		assertThrows(IllegalArgumentException.class,
				() -> driver.insertSimRunRequest(con, key(105), key(10), SITE_A, Kind.STOP, key(1), null), "STOP needs a run");
		assertThrows(IllegalArgumentException.class,
				() -> driver.insertSimRunRequest(con, key(105), key(10), SITE_A, Kind.START, key(1), 4), "START has no run");

		// leave the shared rows decided, so later scenarios see only their own PENDING rows
		for (int id : new int[]{101, 102, 103, 104}) {
			assertTrue(driver.completeSimRunRequest(con, key(id), State.REJECTED, null, "test", null), syntax.toString());
		}
		assertEquals(List.of(), ids(driver.getPendingSimRunRequestsOfSimulation(con, key(10))), syntax + ": decided rows are not pending");
		// the newest request of a simulation, decided or not, on any site
		assertEquals(key(104), driver.getNewestSimRunRequestOfSimulation(con, key(10)).id(), syntax + ": newest of simulation 10");
		assertEquals(key(103), driver.getNewestSimRunRequestOfSimulation(con, key(11)).id(), syntax + ": newest of simulation 11, another site's");
		assertNull(driver.getNewestSimRunRequestOfSimulation(con, key(12)), syntax + ": none");
	}

	private static void baseTaskIdIsJobZerosLatestTaskOnAnySite(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 20);
		sim(con, 21, 20);
		job(con, 2001, 21, 0, 0, SITE_A);
		job(con, 2002, 21, 0, 16, SITE_A);
		job(con, 2003, 21, 0, 32, SITE_B);   // job 0's latest task, on another site
		job(con, 2004, 21, 1, 48, SITE_A);   // a higher task id, but of job 1

		SimRunRequest start = driver.insertSimRunRequest(con, key(201), key(21), SITE_A, Kind.START, key(20), null);
		assertEquals(32, start.baseTaskID(), syntax + ": job 0's latest task, whatever the site");
		assertTrue(driver.completeSimRunRequest(con, key(201), State.REJECTED, null, "test", null), syntax.toString());
	}

	private static void completeChangesOneRowOnce(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 30);
		sim(con, 31, 30);
		driver.insertSimRunRequest(con, key(301), key(31), SITE_A, Kind.START, key(30), null);
		driver.insertSimRunRequest(con, key(302), key(31), SITE_A, Kind.STOP, key(30), 7);

		assertTrue(driver.completeSimRunRequest(con, key(301), State.ACCEPTED, 2, null, "started"), syntax + ": first decision");
		assertFalse(driver.completeSimRunRequest(con, key(301), State.REJECTED, 9, "simulation-running", "late"), syntax + ": a different second decision");
		assertFalse(driver.completeSimRunRequest(con, key(301), State.ACCEPTED, 3, null, "started"), syntax + ": same state, different run");
		assertFalse(driver.completeSimRunRequest(con, key(301), State.ACCEPTED, 2, "simulation-running", "started"), syntax + ": same state, different problem");
		// the same decision again (a retry after a lost commit reply) reports success; the detail is not compared
		assertTrue(driver.completeSimRunRequest(con, key(301), State.ACCEPTED, 2, null, "started"), syntax + ": identical repeat");
		assertTrue(driver.completeSimRunRequest(con, key(301), State.ACCEPTED, 2, null, "other detail"), syntax + ": repeat, other detail");
		assertTrue(driver.completeSimRunRequest(con, key(301), State.ACCEPTED, null, null, null), syntax + ": repeat, run unchanged");
		SimRunRequest accepted = driver.getSimRunRequest(con, key(301));
		assertEquals(State.ACCEPTED, accepted.state(), syntax + ": the first decision stands");
		assertEquals(2, accepted.runID(), syntax.toString());
		assertNull(accepted.problem(), syntax.toString());
		assertEquals("started", accepted.detail(), syntax.toString());
		assertNotNull(accepted.processDate(), syntax.toString());

		// a null runID leaves a STOP's run in place; the detail is cut to the column's size in bytes
		String longDetail = "é".repeat(2000);
		assertTrue(driver.completeSimRunRequest(con, key(302), State.REJECTED, null, "wrong-site", longDetail), syntax.toString());
		SimRunRequest rejected = driver.getSimRunRequest(con, key(302));
		assertEquals(State.REJECTED, rejected.state(), syntax.toString());
		assertEquals(7, rejected.runID(), syntax + ": runID unchanged");
		assertEquals("wrong-site", rejected.problem(), syntax.toString());
		assertEquals(SimRunRequestTable.DETAIL_MAX_BYTES, rejected.detail().getBytes(StandardCharsets.UTF_8).length, syntax.toString());

		assertFalse(driver.completeSimRunRequest(con, key(399), State.ACCEPTED, 1, null, null), syntax + ": missing row");
		assertThrows(IllegalArgumentException.class,
				() -> driver.completeSimRunRequest(con, key(301), State.PENDING, null, null, null), "PENDING is not a decision");
		String problem33Chars66Bytes = "é".repeat(33);
		assertThrows(IllegalArgumentException.class,
				() -> driver.completeSimRunRequest(con, key(301), State.REJECTED, null, problem33Chars66Bytes, null), "problem over 64 bytes");
		assertEquals(List.of(), ids(driver.getPendingSimRunRequests(con, SITE_A, 50)), syntax + ": decided rows are not pending");
	}

	/** #2321: the v2 stop's question "was this run made by an accepted start?", with newer requests recorded since. */
	private static void acceptedStartOfRunIsFoundUnderNewerRequests(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 80);
		sim(con, 81, 80); sim(con, 82, 80);
		driver.insertSimRunRequest(con, key(801), key(81), SITE_A, Kind.START, key(80), null);
		driver.completeSimRunRequest(con, key(801), State.ACCEPTED, 5, null, null);
		driver.insertSimRunRequest(con, key(802), key(81), SITE_A, Kind.STOP, key(80), 5);      // newer: a stop of that run
		driver.completeSimRunRequest(con, key(802), State.ACCEPTED, null, null, null);
		driver.insertSimRunRequest(con, key(803), key(81), SITE_B, Kind.START, key(80), null);  // newer still, rejected
		driver.completeSimRunRequest(con, key(803), State.REJECTED, 6, "simulation-running", null);
		driver.insertSimRunRequest(con, key(804), key(82), SITE_A, Kind.START, key(80), null);  // another simulation's
		driver.completeSimRunRequest(con, key(804), State.ACCEPTED, 6, null, null);

		assertEquals(key(801), driver.getAcceptedStartOfRun(con, key(81), 5).id(), syntax + ": found under newer requests");
		assertNull(driver.getAcceptedStartOfRun(con, key(81), 6), syntax + ": a rejected start, or another simulation's");
		assertNull(driver.getAcceptedStartOfRun(con, key(81), 4), syntax + ": no request made run 4");
	}

	private static void cascadeFromSimulation(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 40);
		sim(con, 41, 40); sim(con, 42, 40);
		driver.insertSimRunRequest(con, key(401), key(41), SITE_A, Kind.START, key(40), null);
		driver.insertSimRunRequest(con, key(402), key(41), SITE_B, Kind.STOP, key(40), 1);
		driver.insertSimRunRequest(con, key(403), key(42), SITE_A, Kind.START, key(40), null);

		assertEquals(1, update(con, "DELETE FROM vc_simulation WHERE id = 41"), syntax + ": the delete is not refused");
		assertNull(driver.getSimRunRequest(con, key(401)), syntax.toString());
		assertNull(driver.getSimRunRequest(con, key(402)), syntax.toString());
		assertNotNull(driver.getSimRunRequest(con, key(403)), syntax + ": another simulation's request stays");
		driver.completeSimRunRequest(con, key(403), State.REJECTED, null, "test", null);
	}

	private static void cascadeFromUser(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 50); user(con, 51); user(con, 52);
		sim(con, 53, 50); sim(con, 54, 52);
		driver.insertSimRunRequest(con, key(501), key(53), SITE_A, Kind.START, key(50), null);
		driver.insertSimRunRequest(con, key(502), key(53), SITE_A, Kind.STOP, key(51), 1);   // an admin's stop
		driver.insertSimRunRequest(con, key(503), key(54), SITE_A, Kind.START, key(52), null);

		assertEquals(1, update(con, "DELETE FROM vc_userinfo WHERE id = 51"), syntax + ": deleting a requester is not refused");
		assertNull(driver.getSimRunRequest(con, key(502)), syntax + ": requesterRef cascades");
		assertNotNull(driver.getSimRunRequest(con, key(501)), syntax.toString());

		assertEquals(1, update(con, "DELETE FROM vc_userinfo WHERE id = 50"), syntax + ": deleting an owner is not refused");
		assertNull(driver.getSimRunRequest(con, key(501)), syntax + ": ownerRef cascades");
		assertNotNull(driver.getSimRunRequest(con, key(503)), syntax + ": another user's request stays");
		driver.completeSimRunRequest(con, key(503), State.REJECTED, null, "test", null);
	}

	private static void cleanupNeverDeletesPending(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 60);
		sim(con, 61, 60);
		driver.insertSimRunRequest(con, key(601), key(61), SITE_A, Kind.START, key(60), null);
		driver.insertSimRunRequest(con, key(602), key(61), SITE_A, Kind.START, key(60), null);
		driver.insertSimRunRequest(con, key(603), key(61), SITE_A, Kind.STOP, key(60), 1);
		driver.completeSimRunRequest(con, key(602), State.ACCEPTED, 1, null, null);
		driver.completeSimRunRequest(con, key(603), State.REJECTED, null, "not-found", null);

		Instant now = Instant.now();
		assertEquals(0, driver.deleteFinishedSimRunRequests(con, now.minus(1, ChronoUnit.DAYS)), syntax + ": nothing is old yet");
		assertNotNull(driver.getSimRunRequest(con, key(602)), syntax.toString());

		int deleted = driver.deleteFinishedSimRunRequests(con, now.plus(1, ChronoUnit.DAYS));
		assertTrue(deleted >= 2, syntax + ": deleted " + deleted);
		assertNull(driver.getSimRunRequest(con, key(602)), syntax + ": ACCEPTED deleted");
		assertNull(driver.getSimRunRequest(con, key(603)), syntax + ": REJECTED deleted");
		SimRunRequest pending = driver.getSimRunRequest(con, key(601));
		assertNotNull(pending, syntax + ": PENDING never deleted");
		assertEquals(State.PENDING, pending.state(), syntax.toString());
		assertEquals(1, count(con, "SELECT COUNT(*) FROM vc_simrunrequest"), syntax + ": only the PENDING row is left");
	}

	private static void missingSimulationOrRequesterIsNotFound(Connection con, SimRunRequestDbDriver driver, DatabaseSyntax syntax) throws Exception {
		user(con, 70);
		sim(con, 71, 70);
		assertThrows(ObjectNotFoundException.class,
				() -> driver.insertSimRunRequest(con, key(701), key(79), SITE_A, Kind.START, key(70), null), syntax + ": no such simulation");
		assertThrows(ObjectNotFoundException.class,
				() -> driver.insertSimRunRequest(con, key(702), key(71), SITE_A, Kind.START, key(79), null), syntax + ": no such requester (foreign key)");
		assertNull(driver.getSimRunRequest(con, key(701)), syntax.toString());
		assertNull(driver.getSimRunRequest(con, key(702)), syntax.toString());

		// another integrity error (a duplicate key) is not "not found": it propagates as an SQLException
		driver.insertSimRunRequest(con, key(703), key(71), SITE_A, Kind.START, key(70), null);
		SQLException duplicate = assertThrows(SQLException.class,
				() -> driver.insertSimRunRequest(con, key(703), key(71), SITE_A, Kind.START, key(70), null), syntax + ": duplicate key");
		assertFalse(SimRunRequestDbDriver.isForeignKeyViolation(duplicate), syntax + ": " + duplicate.getSQLState() + "/" + duplicate.getErrorCode());
		// a NOT NULL violation (as a stray writer would cause) is not a foreign-key violation either
		SQLException notNull = assertThrows(SQLException.class,
				() -> update(con, "INSERT INTO vc_simrunrequest (id, simRef, serverID, kind, ownerRef, requesterRef, state, createDate)"
						+ " VALUES (704, 71, 'SITEA', NULL, 70, 70, 'PENDING', current_timestamp)"), syntax + ": NOT NULL");
		assertFalse(SimRunRequestDbDriver.isForeignKeyViolation(notNull), syntax + ": " + notNull.getSQLState() + "/" + notNull.getErrorCode());
		driver.completeSimRunRequest(con, key(703), State.REJECTED, null, "test", null);
	}

	/**
	 * sched's poll through AdminDBTopLevel, with the table gone (missing DDL or grant): it throws once, logs no ERROR
	 * and does not retry. Runs last: it drops the table.
	 */
	private static void pollFailureIsQuietAndNotRetried(String url, String dbUser, DatabaseSyntax syntax) throws Exception {
		try (Connection con = DriverManager.getConnection(url, dbUser, PASSWORD); Statement stmt = con.createStatement()) {
			stmt.executeUpdate("DROP TABLE vc_simrunrequest");
		}
		CountingConnectionFactory conFactory = new CountingConnectionFactory(url, dbUser, syntax);
		AdminDBTopLevel adminDbTopLevel = new AdminDBTopLevel(conFactory);

		StringWriter logOutput = new StringWriter();
		WriterAppender appender = WriterAppender.newBuilder().setTarget(logOutput).setName("SimRunRequestSqlTest-" + syntax)
				.setLayout(PatternLayout.newBuilder().withPattern("%level %logger %msg%n").build()).build();
		appender.start();
		LoggerContext context = LoggerContext.getContext(false);
		org.apache.logging.log4j.core.Logger adminLogger = (org.apache.logging.log4j.core.Logger) AbstractDBTopLevel.lg;
		org.apache.logging.log4j.core.Logger driverLogger = context.getLogger(SimRunRequestDbDriver.class.getName());
		context.getConfiguration().addLoggerAppender(adminLogger, appender);
		context.getConfiguration().addLoggerAppender(driverLogger, appender);
		context.updateLoggers();
		try {
			assertThrows(SQLException.class, () -> adminDbTopLevel.getPendingSimRunRequests(SITE_A, 50), syntax + ": poll of a missing table");
		} finally {
			context.getConfiguration().getLoggerConfig(adminLogger.getName()).removeAppender(appender.getName());
			context.getConfiguration().getLoggerConfig(driverLogger.getName()).removeAppender(appender.getName());
			context.updateLoggers();
			appender.stop();
		}
		assertEquals(1, conFactory.connections, syntax + ": one connection, no retry");
		assertEquals(0, conFactory.failures, syntax + ": the connection is not reported bad");
		assertFalse(logOutput.toString().contains("ERROR"), syntax + ": no ERROR logged:\n" + logOutput);
	}

	/** One fresh JDBC connection per call, counted. */
	private static final class CountingConnectionFactory implements ConnectionFactory {
		private final String url;
		private final String dbUser;
		private final DatabaseSyntax syntax;
		int connections = 0;
		int failures = 0;

		CountingConnectionFactory(String url, String dbUser, DatabaseSyntax syntax) {
			this.url = url;
			this.dbUser = dbUser;
			this.syntax = syntax;
		}

		@Override public Connection getConnection(Object lock) throws SQLException {
			connections++;
			Connection con = DriverManager.getConnection(url, dbUser, PASSWORD);
			con.setAutoCommit(false);
			return con;
		}
		@Override public void failed(Connection con, Object lock) throws SQLException { failures++; release(con, lock); }
		@Override public void release(Connection con, Object lock) throws SQLException { if (!con.isClosed()) con.close(); }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { throw new UnsupportedOperationException("not needed by the poll"); }
		@Override public DatabaseSyntax getDatabaseSyntax() { return syntax; }
	}

	private static KeyValue key(long id) {
		return new KeyValue(Long.toString(id));
	}

	private static List<KeyValue> ids(List<SimRunRequest> requests) {
		return requests.stream().map(SimRunRequest::id).toList();
	}

	private static void user(Connection con, long id) throws Exception {
		update(con, "INSERT INTO vc_userinfo (id) VALUES (" + id + ")");
	}

	private static void sim(Connection con, long id, long owner) throws Exception {
		update(con, "INSERT INTO vc_simulation (id, ownerRef) VALUES (" + id + "," + owner + ")");
	}

	private static void job(Connection con, long id, long simKey, int jobIndex, int taskID, VCellServerID site) throws Exception {
		update(con, "INSERT INTO vc_simulationjob (id, simRef, submitDate, taskID, schedulerStatus, latestUpdateDate, serverID, jobIndex)"
				+ " VALUES (" + id + "," + simKey + ",current_timestamp," + taskID + ",4,current_timestamp,'" + site + "'," + jobIndex + ")");
	}

	private static int update(Connection con, String sql) throws Exception {
		try (Statement stmt = con.createStatement()) {
			return stmt.executeUpdate(sql);
		}
	}

	private static int count(Connection con, String sql) throws Exception {
		try (Statement stmt = con.createStatement(); java.sql.ResultSet rs = stmt.executeQuery(sql)) {
			rs.next();
			return rs.getInt(1);
		}
	}
}
