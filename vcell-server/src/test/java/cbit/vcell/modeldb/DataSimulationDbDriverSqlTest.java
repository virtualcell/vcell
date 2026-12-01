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
 * {@link DataSimulationDbDriver} on Oracle and PostgreSQL (docs/api-v2-run-control-design.md §2.9): the data simulation is
 * the same-owner parent, else the simulation itself; one hop; a missing parent or an unknown simulation falls back to the
 * key asked.
 *
 * <p>The tables are stand-ins with only the columns the query reads, under their real names. {@code parentSimRef} has no
 * foreign key here (it does in the real schema), so a missing parent row can be tested. Fixture keys:
 * <pre>
 *   users  A 101, B 102
 *   1001  A, no parent                         -> 1001
 *   1002  A, parent of 1003                    -> 1002
 *   1003  A, parentSimRef 1002 (same owner)    -> 1002
 *   1004  B, parent of 1005
 *   1005  A, parentSimRef 1004 (cross-owner)   -> 1005
 *   1006  A, parentSimRef 1999 (no such row)    -> 1006
 *   1007  A, parentSimRef 1003 (a chain)        -> 1003 (one hop, as the desktop)
 *   9999  no such simulation                   -> 9999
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
			checkAll(con, "NUMBER");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, "BIGINT");
			postgresLooksUpBothRowsByPrimaryKey(con);
		}
	}

	private static void checkAll(Connection con, String keyType) throws SQLException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + keyType + " PRIMARY KEY)");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + keyType + " PRIMARY KEY, ownerRef " + keyType
					+ " NOT NULL REFERENCES vc_userinfo(id), parentSimRef " + keyType + ")");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id) VALUES (101)");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id) VALUES (102)");
			insert(stmt, 1001, 101, null);
			insert(stmt, 1002, 101, null);
			insert(stmt, 1003, 101, 1002L);
			insert(stmt, 1004, 102, null);
			insert(stmt, 1005, 101, 1004L);
			insert(stmt, 1006, 101, 1999L);
			insert(stmt, 1007, 101, 1003L);
		}
		List<String> failures = new ArrayList<>();
		expect(con, failures, "no parent: itself", 1001, 1001);
		expect(con, failures, "a parent itself", 1002, 1002);
		expect(con, failures, "same-owner parent: the parent", 1003, 1002);
		expect(con, failures, "cross-owner parent: not followed", 1005, 1005);
		expect(con, failures, "missing parent row: itself", 1006, 1006);
		expect(con, failures, "a chain: one hop, as the desktop", 1007, 1003);
		expect(con, failures, "no such simulation: the key asked", 9999, 9999);
		assertTrue(failures.isEmpty(), failures.size() + " rows wrong:\n  " + String.join("\n  ", failures));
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

	/** Both rows are found by primary key, with the key bound as a number (no cast of the column, no scan). */
	private static void postgresLooksUpBothRowsByPrimaryKey(Connection con) throws SQLException {
		try (Statement stmt = con.createStatement()) {
			stmt.execute("SET enable_seqscan = off");
		}
		StringBuilder plan = new StringBuilder();
		try (PreparedStatement ps = con.prepareStatement("EXPLAIN " + DataSimulationDbDriver.SAME_OWNER_PARENT)) {
			ps.setLong(1, 1003);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					plan.append(rs.getString(1)).append('\n');
				}
			}
		}
		assertFalse(plan.toString().contains("Seq Scan") || plan.toString().contains("::numeric"), plan.toString());
		assertEquals(2, plan.toString().split("vc_simulation_pkey", -1).length - 1, "two primary-key lookups:\n" + plan);
	}
}
