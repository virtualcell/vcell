package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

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
import org.vcell.db.KeyFactory;
import org.vcell.util.document.KeyValue;

import cbit.vcell.resource.PropertyLoader;

/**
 * The {@code givenName} column of {@code vc_softwareversion} (#2541) on Oracle and PostgreSQL: an Official version has one,
 * a Backup version has null. The table as {@link SoftwareVersionTable} creates it, the row a save writes through
 * {@link SoftwareVersionTable#getSQLValueList(KeyValue, KeyFactory)}, naming, renaming and unnaming a saved version
 * through {@link SoftwareVersionTable#getSQLGivenNameUpdate(KeyValue)}, every name bound with
 * {@link SoftwareVersionTable#bindGivenName}, and the three-column insert of a release without the column (prod's),
 * which must keep working once it exists.
 *
 * <p>The Oracle container's database character set is AL32UTF8, so it can't show what setString would lose on the
 * shared database (WE8MSWIN1252); only that database can. After merge, a named save on dev should read back a name
 * outside Windows-1252 unchanged.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code DocumentCurationRowSqlTest}.
 * Set {@code -DsoftwareVersionGivenNameTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class SoftwareVersionGivenNameSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final String SERVER_VERSION = "Rel_Version_8.3.12_build_1";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;
	private static String savedServerVersion;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		savedServerVersion = System.getProperty(PropertyLoader.vcellSoftwareVersion);
		System.setProperty(PropertyLoader.vcellSoftwareVersion, SERVER_VERSION);
		if (!"postgres".equals(System.getProperty("softwareVersionGivenNameTest.only"))) {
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
		if (null == savedServerVersion) System.clearProperty(PropertyLoader.vcellSoftwareVersion);
		else System.setProperty(PropertyLoader.vcellSoftwareVersion, savedServerVersion);
	}

	@Test
	public void oracle() throws Exception {
		Assumptions.assumeTrue(null != oracle, "Oracle skipped (softwareVersionGivenNameTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			SoftwareVersionGivenNameSqlTest.checkAll(con, DatabaseSyntax.ORACLE);
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			SoftwareVersionGivenNameSqlTest.checkAll(con, DatabaseSyntax.POSTGRES);
		}
	}

	private static void checkAll(Connection con, DatabaseSyntax dbSyntax) throws SQLException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(SoftwareVersionTable.table.getCreateSQL(dbSyntax));
			// a release without the column names its own three
			stmt.executeUpdate("INSERT INTO vc_softwareversion (id, versionableRef, softwareVersion) VALUES (1, 1001, 'Rel_Version_8.1.0_build_3')");
		}
		String unicodeName = "\u03b1-actinin \u2192 \u4e2d\u6587 \u2713";
		String twoByteName = "\u00e9".repeat(128);
		SoftwareVersionGivenNameSqlTest.insert(con, dbSyntax, 1002, "Before the reviewer's changes");
		SoftwareVersionGivenNameSqlTest.insert(con, dbSyntax, 1003, null);
		// a blank name is a Backup version on both: Oracle would store '' as null, PostgreSQL would not
		SoftwareVersionGivenNameSqlTest.insert(con, dbSyntax, 1004, "   ");
		// 255 letters fit on both; on Oracle nvarchar2 counts characters, so two-byte letters fit too
		SoftwareVersionGivenNameSqlTest.insert(con, dbSyntax, 1005, "n".repeat(255));
		SoftwareVersionGivenNameSqlTest.insert(con, dbSyntax, 1006, twoByteName);
		// outside Windows-1252
		SoftwareVersionGivenNameSqlTest.insert(con, dbSyntax, 1007, unicodeName);

		SoftwareVersionGivenNameSqlTest.assertRow(con, 1001, "Rel_Version_8.1.0_build_3", null);
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1002, SERVER_VERSION, "Before the reviewer's changes");
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1003, SERVER_VERSION, null);
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1004, SERVER_VERSION, null);
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1005, SERVER_VERSION, "n".repeat(255));
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1006, SERVER_VERSION, twoByteName);
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1007, SERVER_VERSION, unicodeName);

		// name a Backup version, a version prod's release saved included; rename a named one; unname one, blank or null
		assertEquals(1, SoftwareVersionGivenNameSqlTest.setGivenName(con, dbSyntax, 1003, "Kept: the fitted rates"));
		assertEquals(1, SoftwareVersionGivenNameSqlTest.setGivenName(con, dbSyntax, 1001, unicodeName));
		assertEquals(1, SoftwareVersionGivenNameSqlTest.setGivenName(con, dbSyntax, 1002, "After the reviewer's changes"));
		assertEquals(1, SoftwareVersionGivenNameSqlTest.setGivenName(con, dbSyntax, 1005, null));
		assertEquals(1, SoftwareVersionGivenNameSqlTest.setGivenName(con, dbSyntax, 1006, " "));
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1003, SERVER_VERSION, "Kept: the fitted rates");
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1001, "Rel_Version_8.1.0_build_3", unicodeName);
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1002, SERVER_VERSION, "After the reviewer's changes");
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1005, SERVER_VERSION, null);
		SoftwareVersionGivenNameSqlTest.assertRow(con, 1006, SERVER_VERSION, null);
		// a version with no row (saved before 2005) changes nothing: the caller has to decide what that means
		assertEquals(0, SoftwareVersionGivenNameSqlTest.setGivenName(con, dbSyntax, 999, "Saved before rows"));

		// the delete every release makes takes the name with the row
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("DELETE FROM vc_softwareversion WHERE versionableRef = 1002");
			try (ResultSet rset = stmt.executeQuery("SELECT COUNT(*) FROM vc_softwareversion WHERE versionableRef = 1002")) {
				rset.next();
				assertEquals(0, rset.getInt(1));
			}
		}
	}

	private static void insert(Connection con, DatabaseSyntax dbSyntax, long versionKey, String givenName) throws SQLException {
		String sql = "INSERT INTO vc_softwareversion " + SoftwareVersionTable.table.getSQLColumnList() + " VALUES "
				+ SoftwareVersionTable.table.getSQLValueList(new KeyValue(Long.toString(versionKey)), SoftwareVersionGivenNameSqlTest.keyFactory());
		try (PreparedStatement statement = con.prepareStatement(sql)) {
			SoftwareVersionTable.bindGivenName(statement, 1, givenName, dbSyntax);
			assertEquals(1, statement.executeUpdate());
		}
	}

	private static int setGivenName(Connection con, DatabaseSyntax dbSyntax, long versionKey, String givenName) throws SQLException {
		try (PreparedStatement statement = con.prepareStatement(SoftwareVersionTable.table.getSQLGivenNameUpdate(new KeyValue(Long.toString(versionKey))))) {
			SoftwareVersionTable.bindGivenName(statement, 1, givenName, dbSyntax);
			return statement.executeUpdate();
		}
	}

	private static void assertRow(Connection con, long versionKey, String serverVersion, String givenName) throws SQLException {
		SoftwareVersionTable table = SoftwareVersionTable.table;
		String sql = "SELECT " + table.softwareVersion.getUnqualifiedColName() + "," + table.givenName.getUnqualifiedColName()
				+ " FROM vc_softwareversion WHERE versionableRef = " + versionKey;
		try (Statement stmt = con.createStatement(); ResultSet rset = stmt.executeQuery(sql)) {
			rset.next();
			assertEquals(serverVersion, rset.getString(1), "the server's version, key " + versionKey);
			// bound, so stored as typed: no escaping to undo
			assertEquals(givenName, rset.getString(2), "given name, key " + versionKey);
		}
	}

	// ids from a counter; the sequence itself is not under test
	private static KeyFactory keyFactory() {
		return new KeyFactory() {
			private static final AtomicLong NEXT = new AtomicLong(100);

			public String getCreateSQL() { return null; }
			public String getDestroySQL() { return null; }
			public String nextSEQ() { return Long.toString(NEXT.incrementAndGet()); }
			public String currSEQ() { return Long.toString(NEXT.get()); }
			public KeyValue getNewKey(Connection con) { return null; }
			public BigDecimal getUniqueBigDecimal(Connection con) { return null; }
		};
	}
}
