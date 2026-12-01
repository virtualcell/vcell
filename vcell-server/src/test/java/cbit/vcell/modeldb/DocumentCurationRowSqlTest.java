package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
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
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * {@link DocumentCurationRow} on Oracle and PostgreSQL: the one read of {@code /api/v2}'s curation endpoints
 * (docs/api-v2-database-families-design.md §2.7). Stand-in version tables under their real names, with only the columns
 * the read uses, typed as {@code init.sql} (PostgreSQL) and the shared Oracle schema type them.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code AccessPolicySqlTest}. Set
 * {@code -DdocumentCurationRowTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class DocumentCurationRowSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("documentCurationRowTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (documentCurationRowTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, "NUMBER");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, "BIGINT");
		}
	}

	private static void checkAll(Connection con, String keyType) throws SQLException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_biomodel (id " + keyType + " PRIMARY KEY, ownerRef " + keyType
					+ " NOT NULL, versionFlag " + keyType + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_mathmodel (id " + keyType + " PRIMARY KEY, ownerRef " + keyType
					+ " NOT NULL, versionFlag " + keyType + " NOT NULL)");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (2001, 101, " + VersionFlag.Current.getIntValue() + ")");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (2002, 102, " + VersionFlag.Archived.getIntValue() + ")");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (2003, 101, " + VersionFlag.Published.getIntValue() + ")");
			// a key above int range: keys are bound as long
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (300000000001, 101, " + VersionFlag.Archived.getIntValue() + ")");
			stmt.executeUpdate("INSERT INTO vc_mathmodel VALUES (2001, 103, " + VersionFlag.Published.getIntValue() + ")");
		}

		assertRow(con, VersionableType.BioModelMetaData, "2001", "101", VersionFlag.Current);
		assertRow(con, VersionableType.BioModelMetaData, "2002", "102", VersionFlag.Archived);
		assertRow(con, VersionableType.BioModelMetaData, "2003", "101", VersionFlag.Published);
		assertRow(con, VersionableType.BioModelMetaData, "300000000001", "101", VersionFlag.Archived);
		// the same key in the other table: the type picks the table
		assertRow(con, VersionableType.MathModelMetaData, "2001", "103", VersionFlag.Published);

		assertNull(DocumentCurationRow.read(con, VersionableType.BioModelMetaData, new KeyValue("9999")), "no such row");
		assertNull(DocumentCurationRow.read(con, VersionableType.MathModelMetaData, new KeyValue("2002")), "only in the other table");
		assertNull(DocumentCurationRow.read(con, VersionableType.BioModelMetaData, new KeyValue("99999999999999999999")),
				"a key no row can have");
		assertTrue(DocumentCurationRow.sql(VersionableType.BioModelMetaData).endsWith("= ?"), "the key is a bind parameter");
	}

	private static void assertRow(Connection con, VersionableType type, String key, String owner, VersionFlag flag) throws SQLException {
		DocumentCurationRow.Row row = DocumentCurationRow.read(con, type, new KeyValue(key));
		assertEquals(new KeyValue(owner), row.ownerKey(), type + " " + key);
		assertEquals(flag.getIntValue(), row.versionFlag().getIntValue(), type + " " + key);
	}
}
