package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.util.document.KeyValue;

/**
 * The data-simulation rule on Oracle and PostgreSQL (docs/api-v2-run-control-design.md §2.9), through both of its users:
 * {@link DataSimulationDbDriver#dataSimulationKey} (one simulation) and {@link DocumentSimulationsDbDriver} (every
 * simulation a document links, in one statement). The data simulation is the same-owner parent when the child's own key
 * holds no job rows and no run requests (it was never started), else the simulation itself; one hop; a missing parent or an unknown
 * simulation falls back to the key asked.
 *
 * <p>The tables are stand-ins with only the columns the queries read, under their real names, and the indexes the
 * queries rely on ({@code sim_job_task_unique}, {@code simrunreq_simref}). {@code parentSimRef} has no foreign key here
 * (it does in the real schema), so a missing parent row can be tested. Fixture keys:
 * <pre>
 *   users  A 101, B 102
 *   1001  A, no parent                                           -> 1001
 *   1002  A, parent of 1003 (job rows and a request of its own)   -> 1002
 *   1003  A, parentSimRef 1002 (same owner)                       -> 1002
 *   1004  B, parent of 1005
 *   1005  A, parentSimRef 1004 (cross-owner)                      -> 1005
 *   1006  A, parentSimRef 1999 (no such row)                       -> 1006
 *   1007  A, parentSimRef 1003 (a chain)                           -> 1003 (one hop, as the desktop)
 *   1008  A, parent of 1009
 *   1009  A, parentSimRef 1008, job rows on its own key           -> 1009 (its runs are there)
 *   1010  A, parent of 1011
 *   1011  A, parentSimRef 1010, a PENDING request on its own key  -> 1011
 *   1012  A, parent of 1013
 *   1013  A, parentSimRef 1012, only a REJECTED request on its key -> 1013 (it was started)
 *   9999  no such simulation                                     -> 9999
 *   BioModel 2001 links 1001, 1003, 1005, 1009, 1011; MathModel 3001 links 1006, 1007, 1013
 * </pre>
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like AccessPolicySqlTest.
 */
@Tag("Oracle_IT")
public class DataSimulationDbDriverSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("dataSimulationTest.only"))) {
			oracle = new GenericContainer<>(ORACLE_IMAGE)
					.withExposedPorts(1521)
					.withEnv("ORACLE_PASSWORD", PASSWORD)
					.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1)
							.withStartupTimeout(Duration.ofMinutes(10)));
			oracle.start();
		}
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (dataSimulationTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, "NUMBER", "VARCHAR2");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, "BIGINT", "VARCHAR");
			postgresUsesTheIndexes(con);
		}
	}

	private static void checkAll(Connection con, String keyType, String varchar) throws SQLException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + keyType + " PRIMARY KEY, userid " + varchar + "(255) NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + keyType + " PRIMARY KEY, ownerRef " + keyType
					+ " NOT NULL REFERENCES vc_userinfo(id), parentSimRef " + keyType + ")");
			stmt.executeUpdate("CREATE TABLE vc_simulationjob (id " + keyType + " PRIMARY KEY, simRef " + keyType
					+ " NOT NULL REFERENCES vc_simulation(id), jobIndex " + keyType + ", taskID " + keyType + " NOT NULL,"
					+ " CONSTRAINT sim_job_task_unique UNIQUE(simRef, jobIndex, taskID))");
			stmt.executeUpdate("CREATE TABLE vc_simrunrequest (id " + keyType + " PRIMARY KEY, simRef " + keyType
					+ " NOT NULL REFERENCES vc_simulation(id), state " + varchar + "(10) NOT NULL)");
			stmt.executeUpdate("CREATE INDEX simrunreq_simref ON vc_simrunrequest(simRef)");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsim (id " + keyType + " PRIMARY KEY, biomodelRef " + keyType
					+ " NOT NULL, simRef " + keyType + " NOT NULL REFERENCES vc_simulation(id))");
			stmt.executeUpdate("CREATE TABLE vc_mathmodelsim (id " + keyType + " PRIMARY KEY, mathmodelRef " + keyType
					+ " NOT NULL, simRef " + keyType + " NOT NULL REFERENCES vc_simulation(id))");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (101, 'alice')");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (102, 'bob')");
			insert(stmt, 1001, 101, null);
			insert(stmt, 1002, 101, null);
			insert(stmt, 1003, 101, 1002L);
			insert(stmt, 1004, 102, null);
			insert(stmt, 1005, 101, 1004L);
			insert(stmt, 1006, 101, 1999L);
			insert(stmt, 1007, 101, 1003L);
			insert(stmt, 1008, 101, null);
			insert(stmt, 1009, 101, 1008L);
			insert(stmt, 1010, 101, null);
			insert(stmt, 1011, 101, 1010L);
			insert(stmt, 1012, 101, null);
			insert(stmt, 1013, 101, 1012L);
			stmt.executeUpdate("INSERT INTO vc_simulationjob (id, simRef, jobIndex, taskID) VALUES (1, 1002, 0, 0)");
			stmt.executeUpdate("INSERT INTO vc_simulationjob (id, simRef, jobIndex, taskID) VALUES (2, 1009, 0, 0)");
			stmt.executeUpdate("INSERT INTO vc_simulationjob (id, simRef, jobIndex, taskID) VALUES (3, 1009, 0, 16)");
			stmt.executeUpdate("INSERT INTO vc_simrunrequest (id, simRef, state) VALUES (1, 1011, 'PENDING')");
			stmt.executeUpdate("INSERT INTO vc_simrunrequest (id, simRef, state) VALUES (2, 1013, 'REJECTED')");
			stmt.executeUpdate("INSERT INTO vc_simrunrequest (id, simRef, state) VALUES (3, 1002, 'ACCEPTED')");
			int link = 1;
			for (long s : new long[]{1001, 1003, 1005, 1009, 1011}) {
				stmt.executeUpdate("INSERT INTO vc_biomodelsim (id, biomodelRef, simRef) VALUES (" + link++ + ", 2001, " + s + ")");
			}
			for (long s : new long[]{1006, 1007, 1013}) {
				stmt.executeUpdate("INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (" + link++ + ", 3001, " + s + ")");
			}
		}
		List<String> failures = new ArrayList<>();
		expect(con, failures, "no parent: itself", 1001, 1001);
		expect(con, failures, "a parent itself (with job rows)", 1002, 1002);
		expect(con, failures, "same-owner parent: the parent", 1003, 1002);
		expect(con, failures, "cross-owner parent: not followed", 1005, 1005);
		expect(con, failures, "missing parent row: itself", 1006, 1006);
		expect(con, failures, "a chain: one hop, as the desktop", 1007, 1003);
		expect(con, failures, "job rows on its own key: itself", 1009, 1009);
		expect(con, failures, "a pending request on its own key: itself", 1011, 1011);
		expect(con, failures, "a decided request on its own key (it was started): itself", 1013, 1013);
		expect(con, failures, "no such simulation: the key asked", 9999, 9999);
		assertTrue(failures.isEmpty(), failures.size() + " rows wrong:\n  " + String.join("\n  ", failures));

		// the document views: one statement, the same answers
		assertEquals("1001->1001, 1003->1002, 1005->1005, 1009->1009, 1011->1011",
				describe(DocumentSimulationsDbDriver.simulationsOfBioModel(con, new KeyValue("2001"))));
		assertEquals("1006->1006, 1007->1003, 1013->1013",
				describe(DocumentSimulationsDbDriver.simulationsOfMathModel(con, new KeyValue("3001"))));
		assertEquals("alice", DocumentSimulationsDbDriver.simulationsOfBioModel(con, new KeyValue("2001")).get(0).owner().getName());
		assertEquals("", describe(DocumentSimulationsDbDriver.simulationsOfBioModel(con, new KeyValue("2999"))));
	}

	private static String describe(List<DocumentSimulationsDbDriver.LinkedSimulation> simulations) {
		return simulations.stream().map(s -> s.simulationKey() + "->" + s.dataSimulationKey()).collect(Collectors.joining(", "));
	}

	private static void insert(Statement stmt, long id, long owner, Long parent) throws SQLException {
		stmt.executeUpdate("INSERT INTO vc_simulation (id, ownerRef, parentSimRef) VALUES (" + id + ", " + owner + ", "
				+ (parent == null ? "NULL" : parent.toString()) + ")");
	}

	private static void expect(Connection con, List<String> failures, String row, long asked, long expected) throws SQLException {
		KeyValue actual = DataSimulationDbDriver.dataSimulationKey(con, new KeyValue(Long.toString(asked)));
		if (!new KeyValue(Long.toString(expected)).equals(actual)) {
			failures.add(row + ": " + asked + " -> " + actual + ", expected " + expected);
		}
	}

	/**
	 * The simulation rows by primary key, and the two EXISTS probes on their indexes ({@code sim_job_task_unique}'s leading
	 * {@code simRef}, {@code simrunreq_simref}), with the key bound as a number: no scan, no cast.
	 */
	private static void postgresUsesTheIndexes(Connection con) throws SQLException {
		try (Statement stmt = con.createStatement()) {
			stmt.execute("SET enable_seqscan = off");
		}
		String plan = explain(con, DataSimulationDbDriver.DATA_SIMULATION);
		assertFalse(plan.contains("Seq Scan") || plan.contains("::numeric"), plan);
		assertTrue(plan.contains("vc_simulation_pkey") && plan.contains("sim_job_task_unique") && plan.contains("simrunreq_simref"), plan);
		String documentPlan = explain(con, DocumentSimulationsDbDriver.BIOMODEL_SIMULATIONS);
		assertTrue(documentPlan.contains("sim_job_task_unique") && documentPlan.contains("simrunreq_simref"), documentPlan);
		assertFalse(documentPlan.contains("::numeric"), documentPlan);
	}

	private static String explain(Connection con, String sql) throws SQLException {
		StringBuilder plan = new StringBuilder();
		try (PreparedStatement ps = con.prepareStatement("EXPLAIN " + sql)) {
			ps.setLong(1, 1003);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					plan.append(rs.getString(1)).append('\n');
				}
			}
		}
		return plan.toString();
	}
}
