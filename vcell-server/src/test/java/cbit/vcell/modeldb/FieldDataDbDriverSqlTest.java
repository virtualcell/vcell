package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;

/**
 * {@link FieldDataDbDriver#fieldData} on Oracle and PostgreSQL (#2434 review: it had run on PostgreSQL only, through
 * vcell-rest's tests): one field data row by its key, with its owner's key and {@code userid} and its name, as
 * {@code ExternalDataTable.getExternalDataIdentifier} reads it. The user table's own {@code id} is not selected, so the
 * row's {@code id} is the field data's (negative control: the user ids differ from the field data ids, so reading the
 * wrong {@code id} column would fail). No row answers null.
 *
 * <p>The tables are stand-ins with only the columns the query reads (and {@code annotation}), under their real names.
 * Fixture: users 101 {@code alice}, 102 {@code bob}; field data 5001 {@code alice}'s {@code cells}, 5002 {@code bob}'s
 * {@code nuclei}.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@link DataSimulationDbDriverSqlTest}.
 */
@Tag("Oracle_IT")
public class FieldDataDbDriverSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("fieldDataTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (fieldDataTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, "NUMBER", "VARCHAR2");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, "BIGINT", "VARCHAR");
			postgresUsesThePrimaryKey(con);
		}
	}

	private static void checkAll(Connection con, String keyType, String varchar) throws SQLException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + keyType + " PRIMARY KEY, userid " + varchar + "(255) NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_externaldata (id " + keyType + " PRIMARY KEY, ownerRef " + keyType
					+ " NOT NULL REFERENCES vc_userinfo(id), externaldataname " + varchar + "(255) NOT NULL, annotation "
					+ varchar + "(1024))");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (101, 'alice')");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (102, 'bob')");
			stmt.executeUpdate("INSERT INTO vc_externaldata (id, ownerRef, externaldataname, annotation) VALUES (5001, 101, 'cells', 'a')");
			stmt.executeUpdate("INSERT INTO vc_externaldata (id, ownerRef, externaldataname, annotation) VALUES (5002, 102, 'nuclei', NULL)");
		}
		ExternalDataIdentifier cells = FieldDataDbDriver.fieldData(con, new KeyValue("5001"));
		assertEquals(new KeyValue("5001"), cells.getKey());
		assertEquals("cells", cells.getName());
		assertEquals("alice", cells.getOwner().getName());
		assertEquals(new KeyValue("101"), cells.getOwner().getID());

		ExternalDataIdentifier nuclei = FieldDataDbDriver.fieldData(con, new KeyValue("5002"));
		assertEquals(new KeyValue("5002"), nuclei.getKey());
		assertEquals("nuclei", nuclei.getName());
		assertEquals("bob", nuclei.getOwner().getName());
		assertEquals(new KeyValue("102"), nuclei.getOwner().getID());

		assertNull(FieldDataDbDriver.fieldData(con, new KeyValue("5999")), "no such row");
		assertNull(FieldDataDbDriver.fieldData(con, new KeyValue("101")), "a user's key is not field data");
	}

	/** The field data row by its primary key, the user row by its; the key bound as a number: no scan, no cast. */
	private static void postgresUsesThePrimaryKey(Connection con) throws SQLException {
		try (Statement stmt = con.createStatement()) {
			stmt.execute("SET enable_seqscan = off");
		}
		StringBuilder plan = new StringBuilder();
		try (PreparedStatement ps = con.prepareStatement("EXPLAIN " + FieldDataDbDriver.FIELD_DATA_BY_KEY)) {
			ps.setLong(1, 5001);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					plan.append(rs.getString(1)).append('\n');
				}
			}
		}
		String p = plan.toString();
		assertFalse(p.contains("Seq Scan") || p.contains("::numeric"), p);
		assertTrue(p.contains("vc_externaldata_pkey") && p.contains("vc_userinfo_pkey"), p);
	}
}
