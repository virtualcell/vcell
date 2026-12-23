package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * {@link DocumentVersionName} on Oracle and PostgreSQL: the read and the write of {@code /api/v2}'s version-name
 * endpoints (docs/api-v2-database-families-design.md §2.10). The write must change a current version only, so a version
 * archived or published after it was read keeps its name. Stand-in version tables under their real names, with only the
 * columns the SQL uses.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@link DocumentCurationRowSqlTest}. Set
 * {@code -DdocumentVersionNameTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class DocumentVersionNameSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final VersionableType BIOMODEL = VersionableType.BioModelMetaData;
	private static final VersionableType MATHMODEL = VersionableType.MathModelMetaData;

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("documentVersionNameTest.only"))) {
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
		if (null != oracle) oracle.stop();
		if (null != postgres) postgres.stop();
	}

	@Test
	public void oracle() throws Exception {
		Assumptions.assumeTrue(null != oracle, "Oracle skipped (documentVersionNameTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			DocumentVersionNameSqlTest.checkAll(con, DatabaseSyntax.ORACLE, "NUMBER");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			DocumentVersionNameSqlTest.checkAll(con, DatabaseSyntax.POSTGRES, "BIGINT");
		}
	}

	private static void checkAll(Connection con, DatabaseSyntax dbSyntax, String keyType) throws SQLException {
		con.setAutoCommit(true);
		String columns = " (id " + keyType + " PRIMARY KEY, ownerRef " + keyType + " NOT NULL, versionFlag " + keyType + " NOT NULL)";
		try (Statement statement = con.createStatement()) {
			statement.executeUpdate(SoftwareVersionTable.table.getCreateSQL(dbSyntax));
			statement.executeUpdate("CREATE TABLE vc_biomodel" + columns);
			statement.executeUpdate("CREATE TABLE vc_mathmodel" + columns);
		}
		DocumentVersionNameSqlTest.insert(con, "vc_biomodel", "2001", VersionFlag.Current.getIntValue(), true);
		DocumentVersionNameSqlTest.insert(con, "vc_biomodel", "2002", VersionFlag.Archived.getIntValue(), true);
		DocumentVersionNameSqlTest.insert(con, "vc_biomodel", "2003", VersionFlag.Published.getIntValue(), true);
		DocumentVersionNameSqlTest.insert(con, "vc_biomodel", "2004", DbDriver.UNREACHABLE_VERSION_FLAG, true);
		DocumentVersionNameSqlTest.insert(con, "vc_biomodel", "2005", VersionFlag.Current.getIntValue(), false);
		// a key above int range: keys are bound as long
		DocumentVersionNameSqlTest.insert(con, "vc_biomodel", "300000000001", VersionFlag.Current.getIntValue(), true);
		DocumentVersionNameSqlTest.insert(con, "vc_mathmodel", "3001", VersionFlag.Current.getIntValue(), true);

		// what the read says decides the outcome before anything is written
		DocumentVersionName.Row current = DocumentVersionName.read(con, BIOMODEL, new KeyValue("2001"));
		assertEquals(new KeyValue("101"), current.ownerKey());
		assertTrue(current.nameable());
		assertNull(current.givenName());
		assertFalse(DocumentVersionName.read(con, BIOMODEL, new KeyValue("2005")).nameable(), "saved before 2005: no row");
		assertNull(DocumentVersionName.read(con, BIOMODEL, new KeyValue("9999")), "no such version");
		assertNull(DocumentVersionName.read(con, MATHMODEL, new KeyValue("2001")), "only in the other table");
		assertNull(DocumentVersionName.read(con, BIOMODEL, new KeyValue("99999999999999999999")), "a key no row can have");

		// current versions, the retired value 2 included: named, renamed, name removed
		String unicodeName = "\u03b1-actinin \u2192 \u4e2d\u6587 \u2713";
		for (String key : new String[] {"2001", "2004", "300000000001"}) {
			DocumentVersionNameSqlTest.assertNamed(con, dbSyntax, BIOMODEL, key, "Figure 3");
			DocumentVersionNameSqlTest.assertNamed(con, dbSyntax, BIOMODEL, key, unicodeName);
			DocumentVersionNameSqlTest.assertNamed(con, dbSyntax, BIOMODEL, key, null);
		}
		DocumentVersionNameSqlTest.assertNamed(con, dbSyntax, MATHMODEL, "3001", "Figure 4");

		// frozen, gone, saved before 2005, or of the other type: nothing changes
		DocumentVersionNameSqlTest.assertRefused(con, dbSyntax, BIOMODEL, "2002");
		DocumentVersionNameSqlTest.assertRefused(con, dbSyntax, BIOMODEL, "2003");
		DocumentVersionNameSqlTest.assertRefused(con, dbSyntax, BIOMODEL, "2005");
		assertEquals(0, DocumentVersionName.write(con, BIOMODEL, new KeyValue("9999"), "x", dbSyntax));
		assertEquals(0, DocumentVersionName.write(con, BIOMODEL, new KeyValue("3001"), "x", dbSyntax));
		assertEquals("Figure 4", DocumentVersionName.read(con, MATHMODEL, new KeyValue("3001")).givenName());

		// read as current, then archived before the write: the name it was archived with stays
		DocumentVersionNameSqlTest.assertNamed(con, dbSyntax, BIOMODEL, "2001", "Submitted");
		DocumentVersionName.Row read = DocumentVersionName.read(con, BIOMODEL, new KeyValue("2001"));
		assertEquals(DocumentVersionName.Outcome.CHANGE, DocumentVersionName.outcome(read, new KeyValue("101"), "Too late"));
		try (Statement statement = con.createStatement()) {
			statement.executeUpdate("UPDATE vc_biomodel SET versionFlag = " + VersionFlag.Archived.getIntValue() + " WHERE id = 2001");
		}
		DocumentVersionNameSqlTest.assertRefused(con, dbSyntax, BIOMODEL, "2001");
	}

	private static void insert(Connection con, String table, String key, int versionFlag, boolean withSoftwareVersion) throws SQLException {
		try (Statement statement = con.createStatement()) {
			statement.executeUpdate("INSERT INTO " + table + " VALUES (" + key + ", 101, " + versionFlag + ")");
			if (!withSoftwareVersion) return;
			statement.executeUpdate("INSERT INTO vc_softwareversion (id, versionableRef, softwareVersion) VALUES ("
					+ key + ", " + key + ", 'Rel_Version_8.4.1_build_01')");
		}
	}

	private static void assertNamed(Connection con, DatabaseSyntax dbSyntax, VersionableType type, String key, String name) throws SQLException {
		assertEquals(1, DocumentVersionName.write(con, type, new KeyValue(key), name, dbSyntax), type + " " + key);
		assertEquals(name, DocumentVersionName.read(con, type, new KeyValue(key)).givenName(), type + " " + key);
	}

	private static void assertRefused(Connection con, DatabaseSyntax dbSyntax, VersionableType type, String key) throws SQLException {
		String before = DocumentVersionName.read(con, type, new KeyValue(key)).givenName();
		assertEquals(0, DocumentVersionName.write(con, type, new KeyValue(key), "Changed", dbSyntax), type + " " + key);
		assertEquals(before, DocumentVersionName.read(con, type, new KeyValue(key)).givenName(), type + " " + key);
	}
}
