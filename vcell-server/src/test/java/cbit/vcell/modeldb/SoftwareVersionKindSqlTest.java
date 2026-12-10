package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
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
import org.vcell.util.TokenMangler;
import org.vcell.util.document.KeyValue;

import cbit.vcell.modeldb.SoftwareVersionTable.VersionKind;
import cbit.vcell.resource.PropertyLoader;

/**
 * The version kind, name and client version columns of {@code vc_softwareversion} (#2541) on Oracle and PostgreSQL:
 * the table as {@link SoftwareVersionTable} creates it, the row a save writes through
 * {@link SoftwareVersionTable#getSQLValueList(KeyValue, KeyFactory, VersionKind, String, String)}, and the three-column
 * insert of a release without the columns (prod's), which must keep working once they exist.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code DocumentCurationRowSqlTest}.
 * Set {@code -DsoftwareVersionKindTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class SoftwareVersionKindSqlTest {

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
		if (!"postgres".equals(System.getProperty("softwareVersionKindTest.only"))) {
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
		Assumptions.assumeTrue(null != oracle, "Oracle skipped (softwareVersionKindTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			SoftwareVersionKindSqlTest.checkAll(con, DatabaseSyntax.ORACLE);
			// Oracle's varchar2(255) counts bytes: a 128-letter name of two-byte letters is refused, not cut short.
			// The desktop must cap a version's name by its UTF-8 length.
			assertThrows(SQLException.class, () -> SoftwareVersionKindSqlTest.insert(con, 9, VersionKind.NAMED, "é".repeat(128), null),
					"a name over 255 bytes is refused");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			SoftwareVersionKindSqlTest.checkAll(con, DatabaseSyntax.POSTGRES);
		}
	}

	private static void checkAll(Connection con, DatabaseSyntax dbSyntax) throws SQLException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(SoftwareVersionTable.table.getCreateSQL(dbSyntax));
			// a release without the columns names its own three
			stmt.executeUpdate("INSERT INTO vc_softwareversion (id, versionableRef, softwareVersion) VALUES (1, 1001, 'Rel_Version_8.1.0_build_3')");
		}
		SoftwareVersionKindSqlTest.insert(con, 1002, VersionKind.NAMED, "Before the reviewer's changes", "Rel_Version_8.3.12_build_1");
		SoftwareVersionKindSqlTest.insert(con, 1003, VersionKind.RECORD, null, "Rel_Version_8.3.12_build_1");
		// an older desktop sends no client version; the two-argument form writes the three as null
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("INSERT INTO vc_softwareversion " + SoftwareVersionTable.table.getSQLColumnList()
					+ " VALUES " + SoftwareVersionTable.table.getSQLValueList(new KeyValue("1004"), SoftwareVersionKindSqlTest.keyFactory()));
		}
		// 255 one-byte letters fit on both
		SoftwareVersionKindSqlTest.insert(con, 1005, VersionKind.NAMED, "n".repeat(255), null);

		SoftwareVersionKindSqlTest.assertRow(con, 1001, "Rel_Version_8.1.0_build_3", null, null, null);
		SoftwareVersionKindSqlTest.assertRow(con, 1002, SERVER_VERSION, VersionKind.NAMED, "Before the reviewer's changes", "Rel_Version_8.3.12_build_1");
		SoftwareVersionKindSqlTest.assertRow(con, 1003, SERVER_VERSION, VersionKind.RECORD, null, "Rel_Version_8.3.12_build_1");
		SoftwareVersionKindSqlTest.assertRow(con, 1004, SERVER_VERSION, null, null, null);
		SoftwareVersionKindSqlTest.assertRow(con, 1005, SERVER_VERSION, VersionKind.NAMED, "n".repeat(255), null);

		// the delete every release makes takes the new values with the row
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("DELETE FROM vc_softwareversion WHERE versionableRef = 1002");
			try (ResultSet rset = stmt.executeQuery("SELECT COUNT(*) FROM vc_softwareversion WHERE versionableRef = 1002")) {
				rset.next();
				assertEquals(0, rset.getInt(1));
			}
		}
	}

	@Test
	public void unknownCodesReadAsNull() {
		assertEquals(VersionKind.NAMED, VersionKind.fromCode("named"));
		assertEquals(VersionKind.RECORD, VersionKind.fromCode("record"));
		assertNull(VersionKind.fromCode(null), "saved before kinds");
		assertNull(VersionKind.fromCode("pinned"), "a newer writer's kind");
	}

	private static void insert(Connection con, long versionKey, VersionKind kind, String name, String clientVersion) throws SQLException {
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("INSERT INTO vc_softwareversion " + SoftwareVersionTable.table.getSQLColumnList() + " VALUES "
					+ SoftwareVersionTable.table.getSQLValueList(new KeyValue(Long.toString(versionKey)), SoftwareVersionKindSqlTest.keyFactory(), kind, name, clientVersion));
		}
	}

	private static void assertRow(Connection con, long versionKey, String serverVersion, VersionKind kind, String name, String clientVersion) throws SQLException {
		SoftwareVersionTable table = SoftwareVersionTable.table;
		String sql = "SELECT " + table.softwareVersion.getUnqualifiedColName() + "," + table.versionKind.getUnqualifiedColName() + ","
				+ table.versionName.getUnqualifiedColName() + "," + table.clientSoftwareVersion.getUnqualifiedColName()
				+ " FROM vc_softwareversion WHERE versionableRef = " + versionKey;
		try (Statement stmt = con.createStatement(); ResultSet rset = stmt.executeQuery(sql)) {
			rset.next();
			assertEquals(serverVersion, rset.getString(1), "the server's version, key " + versionKey);
			assertEquals(kind, VersionKind.fromCode(rset.getString(2)), "kind, key " + versionKey);
			// stored escaped, as every name is (an apostrophe as &apos;), and read back restored, as VersionTable reads names
			String storedName = rset.getString(3);
			assertEquals(name, null == storedName ? null : TokenMangler.getSQLRestoredString(storedName), "name, key " + versionKey);
			assertEquals(clientVersion, rset.getString(4), "client version, key " + versionKey);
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
