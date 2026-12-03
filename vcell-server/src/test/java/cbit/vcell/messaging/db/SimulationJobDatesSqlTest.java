package cbit.vcell.messaging.db;

import cbit.vcell.modeldb.VersionTable;
import cbit.vcell.server.SimulationExecutionStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent.SchedulerStatus;
import cbit.vcell.server.SimulationQueueEntryStatusPersistent;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessagePersistent;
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
import org.vcell.util.TokenMangler;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The dates a job status gives (submit, queue, start, end) keep their time of day on both databases, through
 * {@link SimulationJobDbDriver#insertSimulationJobStatus} and {@link SimulationJobDbDriver#updateSimulationJobStatus}
 * (#2310). They were {@code TO_DATE('dd-MMM-yyyy HH:mm:ss')} literals, which PostgreSQL's {@code to_date} cut to
 * midnight; they are now bound {@code Timestamp}s.
 *
 * <p>Each date is read back two ways: through JDBC ({@code getTimestamp}, as {@link SimulationJobTable} reads a row)
 * and as the stored wall-clock text ({@code TO_CHAR}). The wall clock is this JVM's zone, as the literal was
 * formatted, so Oracle stores what it stored before. Dates are cut to whole seconds, as the literal cut them. The
 * status message carries a {@code ?} to show that a question mark inside a quoted literal is not a placeholder.
 *
 * <p>{@link #oracleInProdZone} and {@link #postgresInProdZone} run in prod's zone, America/New_York, with a date in
 * daylight saving time and one outside it: on Oracle the bound date stores the same wall-clock text as the old
 * {@code formatDateToOracle} literal written from the same {@code Date}; on PostgreSQL it keeps the time of day.
 *
 * <p>Runs the real {@code vc_simulationjob} DDL on Oracle and PostgreSQL. Tagged Oracle_IT (regression group).
 */
@Tag("Oracle_IT")
@ResourceLock("jvmDefaultTimeZone") // reads, and in the prod-zone checks sets, the JVM's default zone
public class SimulationJobDatesSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final User OWNER = new User("jobDates", new KeyValue("7101"));
	private static final DateTimeFormatter WALL_CLOCK = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() throws Exception {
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
		// the tables once per database: Oracle commits DDL, so a test cannot roll it back
		for (DatabaseSyntax syntax : DatabaseSyntax.values()) {
			try (Connection con = connect(syntax); Statement stmt = con.createStatement()) {
				stmt.executeUpdate("CREATE TABLE vc_simulation (id " + (syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC") + " PRIMARY KEY)");
				stmt.executeUpdate(SimulationJobTable.table.getCreateSQL(syntax));
			}
		}
	}

	private static Connection connect(DatabaseSyntax syntax) throws Exception {
		return syntax == DatabaseSyntax.ORACLE
				? DriverManager.getConnection("jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1", "system", PASSWORD)
				: DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD);
	}

	@AfterAll
	public static void stopDatabases() {
		if (oracle != null) oracle.stop();
		if (postgres != null) postgres.stop();
	}

	@Test
	public void oracle() throws Exception {
		try (Connection con = connect(DatabaseSyntax.ORACLE)) {
			check(con, DatabaseSyntax.ORACLE);
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = connect(DatabaseSyntax.POSTGRES)) {
			check(con, DatabaseSyntax.POSTGRES);
		}
	}

	@Test
	public void oracleInProdZone() throws Exception {
		inProdZone(DatabaseSyntax.ORACLE);
	}

	@Test
	public void postgresInProdZone() throws Exception {
		inProdZone(DatabaseSyntax.POSTGRES);
	}

	/** prod's zone; the instants are given in UTC, the expected wall clock is New York's */
	private static final String PROD_ZONE = "America/New_York";
	private static final Object[][] PROD_ZONE_DATES = {
			{Instant.parse("2026-07-15T18:23:45.678Z"), "2026-07-15 14:23:45"}, // EDT, UTC-4
			{Instant.parse("2026-01-15T14:08:07.400Z"), "2026-01-15 09:08:07"}, // EST, UTC-5
	};

	/**
	 * For each date, one row's submit date is written through the old literal and another's through the bound path,
	 * from the same {@code Date}, with the JVM (and the connection, opened after) in America/New_York.
	 */
	private static void inProdZone(DatabaseSyntax syntax) throws Exception {
		TimeZone previous = TimeZone.getDefault();
		TimeZone.setDefault(TimeZone.getTimeZone(PROD_ZONE));
		try (Connection con = connect(syntax)) {
			con.setAutoCommit(false);
			SimulationJobDbDriver driver = new SimulationJobDbDriver(syntax);
			long key = 300_000;
			for (Object[] d : PROD_ZONE_DATES) {
				Date date = Date.from((Instant) d[0]);
				String expected = (String) d[1];
				KeyValue literalSim = new KeyValue(Long.toString(++key));
				KeyValue boundSim = new KeyValue(Long.toString(++key));
				try (Statement stmt = con.createStatement()) {
					stmt.executeUpdate("INSERT INTO vc_simulation (id) VALUES (" + literalSim + ")");
					stmt.executeUpdate("INSERT INTO vc_simulation (id) VALUES (" + boundSim + ")");
				}
				SimulationJobStatusPersistent waiting = waiting(literalSim, date);
				driver.insertSimulationJobStatus(con, waiting, new KeyValue(Long.toString(key * 10)));
				try (Statement stmt = con.createStatement()) {
					// the old path: the same column written through the literal (#2310)
					stmt.executeUpdate("UPDATE vc_simulationjob SET submitDate = " + VersionTable.formatDateToOracle(date)
							+ " WHERE simRef = " + literalSim);
				}
				driver.insertSimulationJobStatus(con, waiting(boundSim, date), new KeyValue(Long.toString(key * 10 + 1)));

				String at = syntax + " in " + PROD_ZONE + ", " + d[0] + ": ";
				String bound = wallClock(con, boundSim, "submitDate");
				String literal = wallClock(con, literalSim, "submitDate");
				assertEquals(expected, bound, at + "the bound date keeps New York's wall-clock time");
				if (syntax == DatabaseSyntax.ORACLE) {
					assertEquals(literal, bound, at + "the bound date stores what the literal stored");
				} else {
					assertEquals(expected.substring(0, 10) + " 00:00:00", literal, at + "the literal stores midnight on PostgreSQL (#2310)");
				}
			}
			con.rollback();
		} finally {
			TimeZone.setDefault(previous);
		}
	}

	private static SimulationJobStatusPersistent waiting(KeyValue simKey, Date submitted) {
		return new SimulationJobStatusPersistent(VCellServerID.getServerID("TEST"), new VCSimulationIdentifier(simKey, OWNER), 0,
				submitted, SchedulerStatus.WAITING, 0, SimulationMessagePersistent.MESSAGE_JOB_WAITING, null, null);
	}

	private static String wallClock(Connection con, KeyValue simKey, String column) throws Exception {
		try (Statement stmt = con.createStatement();
			 ResultSet rs = stmt.executeQuery("SELECT TO_CHAR(" + column + ", 'YYYY-MM-DD HH24:MI:SS') FROM vc_simulationjob WHERE simRef = " + simKey)) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static void check(Connection con, DatabaseSyntax syntax) throws Exception {
		con.setAutoCommit(false);
		SimulationJobDbDriver driver = new SimulationJobDbDriver(syntax);
		KeyValue simKey = new KeyValue("200001");
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("INSERT INTO vc_simulation (id) VALUES (" + simKey + ")");
		}

		// times of day far from midnight, with milliseconds, which are cut
		LocalDateTime submitted = LocalDateTime.of(2026, 12, 2, 21, 35, 42, 789_000_000);
		LocalDateTime queued = LocalDateTime.of(2026, 12, 2, 21, 35, 43, 1_000_000);
		LocalDateTime started = LocalDateTime.of(2026, 12, 2, 21, 36, 5, 999_000_000);
		LocalDateTime ended = LocalDateTime.of(2026, 12, 2, 23, 59, 59, 500_000_000);

		// insert: submit, queue and start dates from the status; no end date
		SimulationJobStatusPersistent running = status(simKey, SchedulerStatus.RUNNING, submitted, queued, started, null,
				SimulationMessagePersistent.MESSAGE_JOB_RUNNING_UNKNOWN);
		driver.insertSimulationJobStatus(con, running, new KeyValue("1"));
		String at = syntax + " insert: ";
		assertDate(con, simKey, "submitDate", submitted, at);
		assertDate(con, simKey, "queueDate", queued, at);
		assertDate(con, simKey, "startDate", started, at);
		assertEquals(null, read(con, simKey, "endDate"), at + "endDate");

		// update: a stop with an explicit end date (as sched's onStopRequest writes it, #2373)
		SimulationJobStatusPersistent stopped = status(simKey, SchedulerStatus.STOPPED, submitted, queued, started, ended,
				SimulationMessagePersistent.solverStopped("stopped by the user? yes"));
		assertEquals(1, driver.updateSimulationJobStatus(con, stopped), syntax + ": the update changes the row");
		at = syntax + " update: ";
		assertDate(con, simKey, "submitDate", submitted, at);
		assertDate(con, simKey, "queueDate", queued, at);
		assertDate(con, simKey, "startDate", started, at);
		assertDate(con, simKey, "endDate", ended, at);
		try (Statement stmt = con.createStatement();
			 ResultSet rs = stmt.executeQuery("SELECT statusMsg FROM vc_simulationjob WHERE simRef = " + simKey)) {
			rs.next();
			assertEquals(stopped.getSimulationMessage().toSerialization(), TokenMangler.getSQLRestoredString(rs.getString(1)),
					at + "the message, with its question mark, is stored as written");
		}
		con.rollback();
	}

	private static SimulationJobStatusPersistent status(KeyValue simKey, SchedulerStatus schedulerStatus,
			LocalDateTime submitted, LocalDateTime queued, LocalDateTime started, LocalDateTime ended, SimulationMessagePersistent message) {
		return new SimulationJobStatusPersistent(VCellServerID.getServerID("TEST"), new VCSimulationIdentifier(simKey, OWNER), 0,
				date(submitted), schedulerStatus, 0, message,
				new SimulationQueueEntryStatusPersistent(date(queued), 0, SimulationJobStatusPersistent.SimulationQueueID.QUEUE_ID_SIMULATIONJOB),
				new SimulationExecutionStatusPersistent(date(started), "node-1", new Date(), date(ended), false, null));
	}

	private static Date date(LocalDateTime t) {
		return t == null ? null : Date.from(t.atZone(ZoneId.systemDefault()).toInstant());
	}

	/** the date as JDBC reads it back, and as the database's own wall-clock text: both the given time in whole seconds */
	private static void assertDate(Connection con, KeyValue simKey, String column, LocalDateTime expected, String at) throws Exception {
		LocalDateTime seconds = expected.withNano(0);
		assertEquals(seconds, read(con, simKey, column), at + column + " read back");
		assertEquals(WALL_CLOCK.format(seconds), wallClock(con, simKey, column), at + column + " stored wall clock");
	}

	private static LocalDateTime read(Connection con, KeyValue simKey, String column) throws Exception {
		try (Statement stmt = con.createStatement();
			 ResultSet rs = stmt.executeQuery("SELECT " + column + " FROM vc_simulationjob WHERE simRef = " + simKey)) {
			rs.next();
			java.sql.Timestamp t = rs.getTimestamp(1);
			return t == null ? null : t.toLocalDateTime();
		}
	}
}
