package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.Date;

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
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * Caller-supplied values reach the SQL of {@link DbDriver} as bind parameters, on Oracle and PostgreSQL: the user-name
 * lookup behind the sharing calls ({@link DbDriver#getUserFromUserid}, reached directly and through
 * {@link DbDriver#groupAddUser} / {@link DbDriver#groupRemoveUser}), a publication's save and delete, and the
 * document-name check ({@link DbDriver#isNameUsed}). A value containing quotes and
 * other SQL characters is an ordinary value: a name that does not exist is not found, a name that does is stored and
 * read back exactly, and no other row changes. Stand-in tables under their real names, with only the columns these
 * statements use.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code GroupReplaceSqlTest}. Set
 * {@code -DcallerValueBindingTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class CallerValueBindingSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	/** Quoted text that, pasted into a quoted literal, would match every row. */
	private static final String MATCHES_ALL = "nobody' OR '1'='1";
	/** Quoted text that, pasted into a quoted literal, would end the statement and start another. */
	private static final String SECOND_STATEMENT = "nobody'; DELETE FROM vc_userinfo WHERE '1'='1";
	/** Comment and LIKE characters. */
	private static final String COMMENT = "nobody' --";
	/** A real user name with an apostrophe. */
	private static final String APOSTROPHE = "o'brien";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("callerValueBindingTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (callerValueBindingTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, DatabaseSyntax.ORACLE, new OracleKeyFactory(), "NUMBER", "VARCHAR2(4000)", "DATE");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, DatabaseSyntax.POSTGRES, new PostgresKeyFactory(), "BIGINT", "VARCHAR(4000)", "DATE");
		}
	}

	private static void checkAll(Connection con, DatabaseSyntax syntax, KeyFactory keys, String keyType, String textType, String dateType) throws Exception {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(keys.getCreateSQL());
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + keyType + " PRIMARY KEY, userid " + textType + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_publication (id " + keyType + " PRIMARY KEY, title " + textType + ", authors " + textType
					+ ", year INTEGER, citation " + textType + ", pubmedid " + textType + ", doi " + textType + ", endnoteid INTEGER, url "
					+ textType + ", wittid INTEGER, pubDate " + dateType + ")");
			stmt.executeUpdate("CREATE TABLE vc_publicationmodellink (id " + keyType + " PRIMARY KEY, pubRef " + keyType
					+ " NOT NULL, biomodelRef " + keyType + ", mathmodelRef " + keyType + ")");
			stmt.executeUpdate("CREATE TABLE vc_biomodel (id " + keyType + " PRIMARY KEY, name " + textType + " NOT NULL, ownerRef " + keyType + " NOT NULL)");
		}
		con.setAutoCommit(false);
		insert(con, "INSERT INTO vc_userinfo (id, userid) VALUES (?, ?)", 101, "owner");
		insert(con, "INSERT INTO vc_userinfo (id, userid) VALUES (?, ?)", 102, "alice");
		insert(con, "INSERT INTO vc_userinfo (id, userid) VALUES (?, ?)", 103, APOSTROPHE);
		con.commit();

		checkUserLookup(con);
		checkSharingCallsRefuseUnknownNames(con, keys, syntax);
		checkPublication(con, keys, syntax);
		checkNameUsed(con);
	}

	/**
	 * {@link DbDriver#getUserFromUserid}: the same exact match as before (no case folding, no pattern), the name
	 * returned as given, and a name with quotes and SQL characters is just a name that does not exist.
	 */
	private static void checkUserLookup(Connection con) throws SQLException {
		User alice = DbDriver.getUserFromUserid(con, "alice");
		assertNotNull(alice, "a normal name resolves");
		assertEquals("alice", alice.getName());
		assertEquals(new KeyValue("102"), alice.getID());

		User obrien = DbDriver.getUserFromUserid(con, APOSTROPHE);
		assertNotNull(obrien, "a name with an apostrophe resolves");
		assertEquals(new KeyValue("103"), obrien.getID());

		assertNull(DbDriver.getUserFromUserid(con, "ALICE"), "an exact match, as before");
		assertNull(DbDriver.getUserFromUserid(con, "ali%"), "not a pattern");
		assertNull(DbDriver.getUserFromUserid(con, "nobody"));
		for (String name : new String[]{MATCHES_ALL, SECOND_STATEMENT, COMMENT}) {
			assertNull(DbDriver.getUserFromUserid(con, name), "a plain name, not found: " + name);
		}
		con.commit();
		assertEquals(3, count(con, "vc_userinfo"), "the user table is unchanged");
	}

	/**
	 * The sharing calls look the named user up first; a name that is not a user is refused before anything else is
	 * read or written.
	 */
	private static void checkSharingCallsRefuseUnknownNames(Connection con, KeyFactory keys, DatabaseSyntax syntax) throws SQLException {
		User owner = new User("owner", new KeyValue("101"));
		for (String name : new String[]{MATCHES_ALL, SECOND_STATEMENT, COMMENT}) {
			IllegalArgumentException add = assertThrows(IllegalArgumentException.class, () -> DbDriver.groupAddUser(con, keys, owner,
					VersionableType.BioModelMetaData, new KeyValue("1"), name, false, syntax));
			assertTrue(add.getMessage().contains("not found"), add.getMessage());
			IllegalArgumentException remove = assertThrows(IllegalArgumentException.class, () -> DbDriver.groupRemoveUser(con, keys, owner,
					VersionableType.BioModelMetaData, new KeyValue("1"), name, false, syntax));
			assertTrue(remove.getMessage().contains("not found"), remove.getMessage());
		}
		con.rollback();
		assertEquals(3, count(con, "vc_userinfo"), "the user table is unchanged");
	}

	/**
	 * A publication's text is stored exactly as given, on insert and on update; the numeric endnote id is still a
	 * number; and the delete removes only its own row.
	 */
	private static void checkPublication(Connection con, KeyFactory keys, DatabaseSyntax syntax) throws Exception {
		SpecialUser curator = new SpecialUser("curator", new KeyValue("104"), new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.publicationEditors});
		Date date = new SimpleDateFormat("yyyy-MM-dd").parse("2024-03-15");
		String title = "O'Brien's model', title=(SELECT userid FROM vc_userinfo) --";
		String citation = "J. Biol. 1(2): 3-4; " + SECOND_STATEMENT;
		PublicationRep rep = new PublicationRep(null, title, new String[]{"O'Brien A", "Smith B"}, 2024, citation, "123'4", "10.1/x'y",
				" 42 ", "https://example.org/?q=a'b", new BioModelReferenceRep[0], new MathModelReferenceRep[0], "7", date);
		KeyValue pubKey = DbDriver.savePublicationRep(con, rep, curator, keys, syntax);
		con.commit();
		assertPublication(con, pubKey, title, "O'Brien A;Smith B", 2024, citation, "123'4", "10.1/x'y", 42L, "https://example.org/?q=a'b", 7L, "2024-03-15");

		PublicationRep update = new PublicationRep(pubKey, MATCHES_ALL, null, null, null, null, null, "", null,
				new BioModelReferenceRep[0], new MathModelReferenceRep[0], null, null);
		assertEquals(pubKey, DbDriver.savePublicationRep(con, update, curator, keys, syntax));
		con.commit();
		assertPublication(con, pubKey, MATCHES_ALL, null, null, null, null, null, null, null, -1L, null);

		PublicationRep badEndnote = new PublicationRep(null, "t", new String[]{"a"}, 2024, "c", "p", "d", "1 OR 1=1", "u",
				new BioModelReferenceRep[0], new MathModelReferenceRep[0], null, date);
		assertThrows(DataAccessException.class, () -> DbDriver.savePublicationRep(con, badEndnote, curator, keys, syntax));
		con.rollback();
		assertEquals(1, count(con, "vc_publication"), "a non-numeric endnote id is refused, not stored");

		KeyValue second = DbDriver.savePublicationRep(con, rep, curator, keys, syntax);
		con.commit();
		assertEquals(2, count(con, "vc_publication"));
		assertEquals(1, DbDriver.deletePublicationRep(con, second, curator, syntax));
		con.commit();
		assertEquals(1, count(con, "vc_publication"), "only the deleted publication's row is gone");
		assertEquals(3, count(con, "vc_userinfo"), "the user table is unchanged");
	}

	/**
	 * {@link DbDriver#isNameUsed}: document names are stored escaped, and the escaped name is what is compared.
	 */
	private static void checkNameUsed(Connection con) throws SQLException {
		User owner = new User("owner", new KeyValue("101"));
		insert(con, "INSERT INTO vc_biomodel (id, name, ownerRef) VALUES (?, ?, ?)", 201, "it&apos;s mine", 101);
		insert(con, "INSERT INTO vc_biomodel (id, name, ownerRef) VALUES (?, ?, ?)", 202, "plain", 101);
		con.commit();
		assertTrue(DbDriver.isNameUsed(con, VersionableType.BioModelMetaData, owner, "it's mine"));
		assertTrue(DbDriver.isNameUsed(con, VersionableType.BioModelMetaData, owner, "plain"));
		assertFalse(DbDriver.isNameUsed(con, VersionableType.BioModelMetaData, owner, "PLAIN"));
		assertFalse(DbDriver.isNameUsed(con, VersionableType.BioModelMetaData, new User("alice", new KeyValue("102")), "plain"));
		assertFalse(DbDriver.isNameUsed(con, VersionableType.BioModelMetaData, owner, MATCHES_ALL));
		assertFalse(DbDriver.isNameUsed(con, VersionableType.BioModelMetaData, owner, "x\\' OR 1=1 --"));
		con.rollback();
	}

	private static void assertPublication(Connection con, KeyValue key, String title, String authors, Integer year, String citation,
			String pubmedid, String doi, Long endnoteid, String url, Long wittid, String date) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("SELECT title, authors, year, citation, pubmedid, doi, endnoteid, url, wittid, pubDate"
				+ " FROM vc_publication WHERE id = ?")) {
			ps.setLong(1, Long.parseLong(key.toString()));
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next(), "publication " + key);
				assertEquals(title, rs.getString(1));
				assertEquals(authors, rs.getString(2));
				assertEquals(year, rs.getObject(3) == null ? null : rs.getInt(3));
				assertEquals(citation, rs.getString(4));
				assertEquals(pubmedid, rs.getString(5));
				assertEquals(doi, rs.getString(6));
				assertEquals(endnoteid, rs.getObject(7) == null ? null : rs.getLong(7));
				assertEquals(url, rs.getString(8));
				assertEquals(wittid, rs.getObject(9) == null ? null : rs.getLong(9));
				java.sql.Date pubDate = rs.getDate(10);
				assertEquals(date, pubDate == null ? null : new SimpleDateFormat("yyyy-MM-dd").format(pubDate));
				assertFalse(rs.next());
			}
		}
	}

	private static void insert(Connection con, String sql, Object... values) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			for (int i = 0; i < values.length; i++) {
				ps.setObject(i + 1, values[i]);
			}
			ps.executeUpdate();
		}
	}

	private static int count(Connection con, String table) throws SQLException {
		try (Statement stmt = con.createStatement(); ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
			rs.next();
			return rs.getInt(1);
		}
	}
}
