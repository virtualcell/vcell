package cbit.vcell.messaging.db;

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
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A done job (COMPLETED, STOPPED, FAILED) takes no further status updates: the update changes no row,
 * whatever status it tries to write (docs/sched-status-guard-proposal.md, change A). An active job
 * (WAITING, QUEUED, DISPATCHED, RUNNING) still takes every update.
 *
 * <p>Runs the real {@link SimulationJobDbDriver} SQL against the real {@code vc_simulationjob} DDL
 * ({@link SimulationJobTable#getCreateSQL}) on both Oracle and PostgreSQL. Tagged Oracle_IT (regression
 * group) because it needs the Oracle image, like DatabaseCleanupOracleSqlTest.
 */
@Tag("Oracle_IT")
public class SimulationJobDoneIsFinalSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final User OWNER = new User("doneIsFinal", new KeyValue("7001"));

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
		try (Connection con = DriverManager.getConnection(
				"jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1", "system", PASSWORD)) {
			check(con, DatabaseSyntax.ORACLE);
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			check(con, DatabaseSyntax.POSTGRES);
		}
	}

	private static void check(Connection con, DatabaseSyntax syntax) throws Exception {
		con.setAutoCommit(false);
		try (Statement stmt = con.createStatement()) {
			// vc_simulationjob.simRef references vc_simulation(id); only the id matters here
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + (syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC") + " PRIMARY KEY)");
			stmt.executeUpdate(SimulationJobTable.table.getCreateSQL(syntax));
		}
		SimulationJobDbDriver driver = new SimulationJobDbDriver(syntax);

		long nextKey = 1;
		for (SchedulerStatus stored : SchedulerStatus.values()) {
			for (SchedulerStatus attempted : SchedulerStatus.values()) {
				KeyValue simKey = new KeyValue(Long.toString(100_000 + nextKey));
				try (Statement stmt = con.createStatement()) {
					stmt.executeUpdate("INSERT INTO vc_simulation (id) VALUES (" + simKey + ")");
				}
				driver.insertSimulationJobStatus(con, status(simKey, stored), new KeyValue(Long.toString(nextKey++)));

				int rows = driver.updateSimulationJobStatus(con, status(simKey, attempted));

				int expectedRows = stored.isDone() ? 0 : 1;
				assertEquals(expectedRows, rows, syntax + ": stored " + stored + ", attempted " + attempted);
				assertEquals(stored.isDone() ? stored : attempted, storedStatus(con, simKey),
						syntax + ": stored " + stored + ", attempted " + attempted);
			}
		}
		con.rollback();
	}

	private static SimulationJobStatusPersistent status(KeyValue simKey, SchedulerStatus schedulerStatus) {
		Date now = new Date();
		return new SimulationJobStatusPersistent(VCellServerID.getServerID("TEST"), new VCSimulationIdentifier(simKey, OWNER), 0, now,
				schedulerStatus, 0, SimulationMessagePersistent.MESSAGE_JOB_WAITING,
				new SimulationQueueEntryStatusPersistent(now, 0, SimulationJobStatusPersistent.SimulationQueueID.QUEUE_ID_NULL),
				new SimulationExecutionStatusPersistent(now, null, now, null, false, null));
	}

	private static SchedulerStatus storedStatus(Connection con, KeyValue simKey) throws Exception {
		try (Statement stmt = con.createStatement();
			 ResultSet rs = stmt.executeQuery("SELECT schedulerStatus FROM vc_simulationjob WHERE simRef = " + simKey)) {
			rs.next();
			int number = rs.getInt(1);
			for (SchedulerStatus s : SchedulerStatus.values()) {
				if (s.getDatabaseNumber() == number) return s;
			}
			throw new IllegalStateException("unknown schedulerStatus " + number);
		}
	}
}
