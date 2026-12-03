package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VersionFlag;

/**
 * The SQL of the curator's publish, {@link DbDriver#publishVersions} (docs/api-v2-database-families-design.md §2.7,
 * "The curator path"; build step 4b), on Oracle and PostgreSQL: the publication's links, the read of each version, the
 * conditional {@code UPDATE} ({@link DbDriver#publishVersionSql}) and the cached VCML delete, all with bind parameters.
 * Stand-in tables under their real names, with only the columns the publish uses, typed as {@code init.sql}
 * (PostgreSQL) and the shared Oracle schema type them. The HTTP-level and race tests are vcell-rest's
 * {@code PublishModelsTest} (PostgreSQL).
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code DocumentCurationRowSqlTest}. Set
 * {@code -DpublishDirectlyTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class PublishDirectlySqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static final int CURRENT = VersionFlag.Current.getIntValue();
	private static final int ARCHIVED = VersionFlag.Archived.getIntValue();
	private static final int PUBLISHED = VersionFlag.Published.getIntValue();
	private static final int PUBLIC = 0;
	private static final int PRIVATE = 1;
	/** A group id above 2^31-1 whose low 32 bits are 0: read as an int it would be 0, "public". */
	private static final long BIG_GROUP = 4294967296L;
	private static final long OWNER = 101;

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("publishDirectlyTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (publishDirectlyTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, "NUMBER", "VARCHAR2(255)");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, "BIGINT", "VARCHAR(255)");
		}
	}

	private static void checkAll(Connection con, String keyType, String nameType) throws SQLException, DataAccessException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			for (String table : new String[]{"vc_biomodel", "vc_mathmodel"}) {
				stmt.executeUpdate("CREATE TABLE " + table + " (id " + keyType + " PRIMARY KEY, name " + nameType
						+ " NOT NULL, ownerRef " + keyType + " NOT NULL, privacy " + keyType + " NOT NULL, versionFlag " + keyType + " NOT NULL)");
			}
			stmt.executeUpdate("CREATE TABLE vc_biomodelxml (id " + keyType + " PRIMARY KEY, biomodelRef " + keyType + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_mathmodelxml (id " + keyType + " PRIMARY KEY, mathmodelRef " + keyType + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_publication (id " + keyType + " PRIMARY KEY)");
			stmt.executeUpdate("CREATE TABLE vc_publicationmodellink (id " + keyType + " PRIMARY KEY, pubRef " + keyType
					+ " NOT NULL, biomodelRef " + keyType + ", mathmodelRef " + keyType + ")");
		}
		con.setAutoCommit(false);

		// publication 1: BioModels 11 (archived, public), 12 (published, public), 300000000001 (archived, public, a key
		// above int range) and MathModel 11 (archived, public; the same key in the other table)
		version(con, "vc_biomodel", 11, PUBLIC, ARCHIVED);
		version(con, "vc_biomodel", 12, PUBLIC, PUBLISHED);
		version(con, "vc_biomodel", 300000000001L, PUBLIC, ARCHIVED);
		version(con, "vc_mathmodel", 11, PUBLIC, ARCHIVED);
		publication(con, 1, new long[]{11, 12, 300000000001L}, new long[]{11});
		DbDriver.publishVersions(con, new KeyValue("1"), keys("11", "12", "300000000001"), keys("11"));
		con.commit();
		for (long bm : new long[]{11, 12, 300000000001L}) {
			assertVersion(con, "vc_biomodel", bm, PUBLIC, PUBLISHED, 0);
		}
		assertVersion(con, "vc_mathmodel", 11, PUBLIC, PUBLISHED, 0);

		// publication 2: BioModels 21 (current, public), 22 (archived, private), 23 (archived, a group), 24 (archived,
		// public, the one that would pass), MathModel 21 (archived, public, not linked)
		version(con, "vc_biomodel", 21, PUBLIC, CURRENT);
		version(con, "vc_biomodel", 22, PRIVATE, ARCHIVED);
		version(con, "vc_biomodel", 23, 9001, ARCHIVED);
		version(con, "vc_biomodel", 24, PUBLIC, ARCHIVED);
		version(con, "vc_biomodel", 25, BIG_GROUP, ARCHIVED);
		version(con, "vc_mathmodel", 21, PUBLIC, ARCHIVED);
		publication(con, 2, new long[]{21, 22, 23, 24, 25}, new long[0]);
		con.commit();

		assertRefused(con, "2", keys("24", "21"), keys(), "\"v21\" (21) is not archived");
		assertRefused(con, "2", keys("24", "22"), keys(), "\"v22\" (22) is not public");
		assertRefused(con, "2", keys("24", "23"), keys(), "\"v23\" (23) is not public");
		// a group id above 2^31-1 (ids come from the key sequence); read as an int it would wrap to 0, "public"
		assertRefused(con, "2", keys("24", "25"), keys(), "\"v25\" (25) is not public");
		assertRefused(con, "2", keys("24"), keys("21"), "MathModel 21 is not linked to publication 2");
		assertRefused(con, "2", keys("24", "11"), keys(), "BioModel 11 is not linked to publication 2");
		assertRefused(con, "2", keys("24", "99999999999999999999"), keys(), "BioModel 99999999999999999999 is not linked to publication 2");
		assertVersion(con, "vc_biomodel", 21, PUBLIC, CURRENT, 1);
		assertVersion(con, "vc_biomodel", 22, PRIVATE, ARCHIVED, 1);
		assertVersion(con, "vc_biomodel", 23, 9001, ARCHIVED, 1);
		assertVersion(con, "vc_biomodel", 24, PUBLIC, ARCHIVED, 1);
		assertVersion(con, "vc_biomodel", 25, BIG_GROUP, ARCHIVED, 1);
		assertVersion(con, "vc_mathmodel", 21, PUBLIC, ARCHIVED, 1);

		assertThrows(ObjectNotFoundException.class, () -> DbDriver.publishVersions(con, new KeyValue("99"), keys("24"), keys()));
		con.rollback();

		// the UPDATE's own precondition, as the race reaches it: a version changed after the read matches no row
		assertEquals(0, publishUpdate(con, "vc_biomodel", 21), "current: not updated");
		assertEquals(0, publishUpdate(con, "vc_biomodel", 22), "private: not updated");
		assertEquals(0, publishUpdate(con, "vc_biomodel", 23), "a group: not updated");
		assertEquals(0, publishUpdate(con, "vc_biomodel", 99), "no row");
		assertEquals(1, publishUpdate(con, "vc_biomodel", 24), "archived and public");
		assertEquals(1, publishUpdate(con, "vc_biomodel", 12), "already published: repeatable");
		con.rollback();
		assertTrue(DbDriver.publishVersionSql(BioModelTable.table).endsWith("IN (?, ?)"), "bind parameters");

		checkSharingUnlessPublished(con);
	}

	/**
	 * {@link DbDriver#updatePrivacyUnlessPublished}, the final write of the RPC sharing calls: a version published
	 * since {@code permissionInit} read it keeps its privacy (0 rows), as does another owner's; otherwise the group id
	 * is written, including one above int range. The 0 rows of a version published meanwhile leads to the expected
	 * refusal ({@link DbDriver#refuseIfPublished}), so nothing is logged at ERROR on the way to it.
	 */
	private static void checkSharingUnlessPublished(Connection con) throws SQLException {
		org.vcell.util.document.User owner = new org.vcell.util.document.User("owner", new KeyValue(String.valueOf(OWNER)));
		org.vcell.util.document.User other = new org.vcell.util.document.User("other", new KeyValue("102"));
		version(con, "vc_biomodel", 31, PUBLIC, PUBLISHED);
		version(con, "vc_biomodel", 32, PUBLIC, ARCHIVED);
		version(con, "vc_mathmodel", 31, PRIVATE, CURRENT);
		con.commit();
		List<LogEvent> errors = new ArrayList<>();
		AbstractAppender capture = new AbstractAppender("privacy-refusal-capture", null, null, true, Property.EMPTY_ARRAY) {
			@Override
			public void append(LogEvent event) {
				if (event.getLevel().isMoreSpecificThan(Level.ERROR)) {
					errors.add(event.toImmutable());
				}
			}
		};
		org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger) DbDriver.lg;
		Level previousLevel = logger.getLevel();
		capture.start();
		logger.setLevel(Level.INFO);
		logger.addAppender(capture);
		try {
			assertEquals(0, DbDriver.updatePrivacyUnlessPublished(con, owner, BioModelTable.table, new KeyValue("31"),
					java.math.BigDecimal.valueOf(PRIVATE)), "published: privacy not changed");
			DataAccessException refused = assertThrows(DataAccessException.class,
					() -> DbDriver.refuseIfPublished(con, BioModelTable.table, new KeyValue("31")));
			assertEquals("Cannot change permission of PUBLISHED documents", refused.getMessage());
			assertEquals(List.of(), errors.stream().map(e -> e.getMessage().getFormattedMessage()).toList(),
					"the expected refusal is not logged as an error");
		} finally {
			logger.removeAppender(capture);
			logger.setLevel(previousLevel);
			capture.stop();
		}
		assertEquals(0, DbDriver.updatePrivacyUnlessPublished(con, other, BioModelTable.table, new KeyValue("32"),
				java.math.BigDecimal.valueOf(PRIVATE)), "another owner's: not changed");
		assertEquals(1, DbDriver.updatePrivacyUnlessPublished(con, owner, BioModelTable.table, new KeyValue("32"),
				java.math.BigDecimal.valueOf(BIG_GROUP)), "archived: a group id above int range is written");
		assertEquals(1, DbDriver.updatePrivacyUnlessPublished(con, owner, MathModelTable.table, new KeyValue("31"),
				java.math.BigDecimal.valueOf(PUBLIC)), "current: made public");
		con.commit();
		assertVersion(con, "vc_biomodel", 31, PUBLIC, PUBLISHED, 1);
		assertVersion(con, "vc_biomodel", 32, BIG_GROUP, ARCHIVED, 1);
		assertVersion(con, "vc_mathmodel", 31, PUBLIC, CURRENT, 1);
	}

	private static KeyValue[] keys(String... keys) {
		KeyValue[] values = new KeyValue[keys.length];
		for (int i = 0; i < keys.length; i++) values[i] = new KeyValue(keys[i]);
		return values;
	}

	private static int nextId = 100000;

	private static void version(Connection con, String table, long key, long privacy, int flag) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO " + table + " VALUES (?, ?, ?, ?, ?)")) {
			ps.setLong(1, key);
			ps.setString(2, "v" + key);
			ps.setLong(3, OWNER);
			ps.setLong(4, privacy);
			ps.setInt(5, flag);
			ps.executeUpdate();
		}
		String xmlTable = table + "xml";
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO " + xmlTable + " VALUES (?, ?)")) {
			ps.setLong(1, nextId++);
			ps.setLong(2, key);
			ps.executeUpdate();
		}
	}

	private static void publication(Connection con, long pub, long[] bioModels, long[] mathModels) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO vc_publication VALUES (?)")) {
			ps.setLong(1, pub);
			ps.executeUpdate();
		}
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO vc_publicationmodellink VALUES (?, ?, ?, ?)")) {
			for (long bm : bioModels) {
				ps.setLong(1, nextId++);
				ps.setLong(2, pub);
				ps.setLong(3, bm);
				ps.setNull(4, java.sql.Types.NUMERIC);
				ps.executeUpdate();
			}
			for (long mm : mathModels) {
				ps.setLong(1, nextId++);
				ps.setLong(2, pub);
				ps.setNull(3, java.sql.Types.NUMERIC);
				ps.setLong(4, mm);
				ps.executeUpdate();
			}
		}
	}

	/** Refused with a message containing {@code expected}, before anything is written; rolled back as DBTopLevel does. */
	private static void assertRefused(Connection con, String pub, KeyValue[] bms, KeyValue[] mms, String expected) throws SQLException {
		DataAccessException e = assertThrows(DataAccessException.class, () -> DbDriver.publishVersions(con, new KeyValue(pub), bms, mms));
		assertTrue(e.getMessage().contains(expected), "expected '" + expected + "' in: " + e.getMessage());
		assertTrue(e.getMessage().contains("nothing was published"), e.getMessage());
		con.rollback();
	}

	private static int publishUpdate(Connection con, String table, long key) throws SQLException {
		VersionTable vTable = table.equals("vc_biomodel") ? BioModelTable.table : MathModelTable.table;
		return DbDriver.updateBoundSQL(con, DbDriver.publishVersionSql(vTable), DbDriver.UpdateExpectation.ROW_UPDATE_IS_POSSIBLE,
				PUBLISHED, key, PUBLIC, ARCHIVED, PUBLISHED);
	}

	private static void assertVersion(Connection con, String table, long key, long privacy, int flag, int cachedRows) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("SELECT privacy, versionFlag FROM " + table + " WHERE id = ?")) {
			ps.setLong(1, key);
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next(), table + " " + key);
				assertEquals(privacy, rs.getLong(1), table + " " + key + " privacy");
				assertEquals(flag, rs.getInt(2), table + " " + key + " versionFlag");
			}
		}
		String ref = table.equals("vc_biomodel") ? "biomodelRef" : "mathmodelRef";
		try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM " + table + "xml WHERE " + ref + " = ?")) {
			ps.setLong(1, key);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				assertEquals(cachedRows, rs.getInt(1), table + " " + key + " cached VCML rows");
			}
		}
	}
}
