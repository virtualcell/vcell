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
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * {@link DocumentCurationRow} on Oracle and PostgreSQL: the one read of {@code /api/v2}'s curation endpoints
 * (docs/api-v2-database-families-design.md §2.7), and {@link DbDriver#updateVersionFlagIfUnchanged}, the
 * compare-and-set update {@code DbDriver.curate} makes. Stand-in version tables under their real names, with only the columns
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

		checkCurationCompareAndSet(con);
	}

	/**
	 * {@link DbDriver#updateVersionFlagIfUnchanged}, the update {@code DbDriver.curate} makes: it sets the flag only if
	 * it still holds the value read before, so a version published between curate's read and its update is not turned
	 * back into archived.
	 */
	private static void checkCurationCompareAndSet(Connection con) throws SQLException {
		User owner = new User("owner", new KeyValue("101"));
		VersionTable table = BioModelTable.table;
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (2101, 101, " + VersionFlag.Current.getIntValue() + ")");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (2102, 101, " + VersionFlag.Current.getIntValue() + ")");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (2103, 102, " + VersionFlag.Current.getIntValue() + ")");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (2104, 101, " + DbDriver.UNREACHABLE_VERSION_FLAG + ")");
		}

		// read as current, then a curator publishes it before the archive's update: the update changes nothing
		DocumentCurationRow.Row read = DocumentCurationRow.read(con, VersionableType.BioModelMetaData, new KeyValue("2101"));
		assertEquals(VersionFlag.Current.getIntValue(), read.versionFlag().getIntValue());
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("UPDATE vc_biomodel SET versionFlag = " + VersionFlag.Published.getIntValue() + " WHERE id = 2101");
		}
		assertEquals(0, DbDriver.updateVersionFlagIfUnchanged(con, owner, table, new KeyValue("2101"), read.versionFlag(), VersionFlag.Archived),
				"a version published since it was read is not updated");
		assertFlag(con, "2101", VersionFlag.Published);

		// unchanged since the read: archived
		assertEquals(1, DbDriver.updateVersionFlagIfUnchanged(con, owner, table, new KeyValue("2102"), VersionFlag.Current, VersionFlag.Archived));
		assertFlag(con, "2102", VersionFlag.Archived);
		// and not again from current
		assertEquals(0, DbDriver.updateVersionFlagIfUnchanged(con, owner, table, new KeyValue("2102"), VersionFlag.Current, VersionFlag.Archived));

		// another owner's row is never updated (enforceOwnershipUpdate, as before)
		assertEquals(0, DbDriver.updateVersionFlagIfUnchanged(con, owner, table, new KeyValue("2103"), VersionFlag.Current, VersionFlag.Archived));
		assertFlag(con, "2103", VersionFlag.Current);

		// the retired value 2 reads as current and is archived as before
		assertEquals(1, DbDriver.updateVersionFlagIfUnchanged(con, owner, table, new KeyValue("2104"), VersionFlag.Current, VersionFlag.Archived));
		assertFlag(con, "2104", VersionFlag.Archived);

		// a key above int range is bound as a long
		assertEquals(1, DbDriver.updateVersionFlagIfUnchanged(con, owner, table, new KeyValue("300000000001"), VersionFlag.Archived, VersionFlag.Published));
		assertFlag(con, "300000000001", VersionFlag.Published);
	}

	private static void assertFlag(Connection con, String key, VersionFlag flag) throws SQLException {
		assertEquals(flag.getIntValue(), DocumentCurationRow.read(con, VersionableType.BioModelMetaData, new KeyValue(key)).versionFlag().getIntValue(), key);
	}

	private static void assertRow(Connection con, VersionableType type, String key, String owner, VersionFlag flag) throws SQLException {
		DocumentCurationRow.Row row = DocumentCurationRow.read(con, type, new KeyValue(key));
		assertEquals(new KeyValue(owner), row.ownerKey(), type + " " + key);
		assertEquals(flag.getIntValue(), row.versionFlag().getIntValue(), type + " " + key);
	}
}
