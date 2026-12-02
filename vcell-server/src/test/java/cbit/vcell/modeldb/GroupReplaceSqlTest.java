package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessAll;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

import cbit.vcell.modeldb.DbDriver.GroupMember;
import cbit.vcell.modeldb.DbDriver.SharingOutcome;
import cbit.vcell.modeldb.DbDriver.SharingResult;
import cbit.vcell.modeldb.DbDriver.SharingVisibility;

/**
 * The SQL of v2's sharing write, {@link DbDriver#groupReplace}, and its reads, {@link DocumentAccessRow}
 * (docs/api-v2-database-families-design.md §2.6; build step 3), on Oracle and PostgreSQL: a group reused only for an
 * exact member set, a new group written with RPC's columns and hash, hidden members kept by a shared replace, the
 * conditional {@code UPDATE} (not published, still the {@code privacy} read, the owner's row), the cached VCML row
 * deleted only by a change, geometries and images (no cached VCML), and group ids beyond int range. Stand-in tables
 * under their real names, with only the columns these statements use, typed as {@code init.sql} (PostgreSQL) and the
 * shared Oracle schema type them, and the key sequence. The HTTP-level, race and RPC-equivalence tests are
 * vcell-rest's {@code DocumentAccessResourceTest} (PostgreSQL).
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code GroupExactMembersSqlTest}. Set
 * {@code -DgroupReplaceTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class GroupReplaceSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static final BigDecimal PUBLIC = GroupAccess.GROUPACCESS_ALL;
	private static final BigDecimal PRIVATE = GroupAccess.GROUPACCESS_NONE;
	private static final int CURRENT = VersionFlag.Current.getIntValue();
	private static final int ARCHIVED = VersionFlag.Archived.getIntValue();
	private static final int PUBLISHED = VersionFlag.Published.getIntValue();

	private static final User OWNER = new User("owner", new KeyValue("101"));
	private static final User OTHER_OWNER = new User("otherOwner", new KeyValue("102"));
	private static final User U1 = new User("u1", new KeyValue("111"));
	private static final User U2 = new User("u2", new KeyValue("112"));
	private static final User HIDDEN = new User("hiddenMember", new KeyValue("113"));
	/** {P} and {Q} have the same hash (keys chosen as in vcell-rest's SharingGroupReuseTest). */
	private static final User P = new User("groupReuseP", new KeyValue("715722710132"));
	private static final User Q = new User("groupReuseQ", new KeyValue("554998828024"));
	/** A group id above 2^31-1 whose low 32 bits are 0: read as an int it would be 0, "public". */
	private static final BigDecimal BIG_GROUP = new BigDecimal("4294967296");

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("groupReplaceTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (groupReplaceTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD);
		     Connection other = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, other, DatabaseSyntax.ORACLE, new OracleKeyFactory(), "NUMBER", "NUMBER", "VARCHAR2(255)");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD);
		     Connection other = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, other, DatabaseSyntax.POSTGRES, new PostgresKeyFactory(), "BIGINT", "NUMERIC", "VARCHAR(255)");
		}
	}

	private static void checkAll(Connection con, Connection other, DatabaseSyntax syntax, KeyFactory keys, String keyType, String hashType, String nameType) throws Exception {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(keys.getCreateSQL() + (keyType.equals("NUMBER") ? " START WITH 1000000" : " START 1000000"));
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + keyType + " PRIMARY KEY, userid " + nameType + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_group (id " + keyType + " PRIMARY KEY, groupid " + keyType + " NOT NULL, userRef "
					+ keyType + " NOT NULL, isHiddenFromOwner " + keyType + " NOT NULL, groupMemberHash " + hashType + " NOT NULL)");
			for (String table : new String[]{"vc_biomodel", "vc_mathmodel", "vc_geometry", "vc_image"}) {
				stmt.executeUpdate("CREATE TABLE " + table + " (id " + keyType + " PRIMARY KEY, ownerRef " + keyType
						+ " NOT NULL, privacy " + keyType + " NOT NULL, versionFlag " + keyType + " NOT NULL)");
			}
			stmt.executeUpdate("CREATE TABLE vc_biomodelxml (id " + keyType + " PRIMARY KEY, biomodelRef " + keyType
					+ " NOT NULL REFERENCES vc_biomodel(id) ON DELETE CASCADE)");   // as init.sql: inserting a row locks its version (KEY SHARE)
			stmt.executeUpdate("CREATE TABLE vc_mathmodelxml (id " + keyType + " PRIMARY KEY, mathmodelRef " + keyType + " NOT NULL)");
		}
		for (User u : List.of(OWNER, OTHER_OWNER, U1, U2, HIDDEN, P, Q)) {
			exec(con, "INSERT INTO vc_userinfo VALUES (?, ?)", key(u), u.getName());
		}
		con.setAutoCommit(false);

		checkSharingReusesOnlyExactGroups(con, keys);
		checkHiddenMembers(con, keys);
		checkTheConditionalUpdate(con, keys);
		checkEveryType(con, keys);
		checkTheReads(con);
		checkTheLockTimeout(con, other, syntax);
	}

	/**
	 * Another transaction holds the version's row lock: {@link DocumentAccessRow#readForUpdate} gives up after its
	 * server-side wait limit ({@code FOR UPDATE WAIT} on Oracle, {@code lock_timeout} on PostgreSQL) with an error
	 * {@link DbDriver#isLockTimeout} recognizes, and nothing is written; once the lock is released it locks and reads
	 * the row. On PostgreSQL the limit also covers the rest of the transaction, the guarded {@code UPDATE} included.
	 */
	private static void checkTheLockTimeout(Connection con, Connection other, DatabaseSyntax syntax) throws Exception {
		version(con, "vc_biomodel", 40, OWNER, PRIVATE, CURRENT);
		con.commit();
		other.setAutoCommit(false);
		try (PreparedStatement ps = other.prepareStatement("UPDATE vc_biomodel SET versionFlag = versionFlag WHERE id = ?")) {
			ps.setLong(1, 40);
			assertEquals(1, ps.executeUpdate());
		}
		try {
			long started = System.currentTimeMillis();
			SQLException read = assertThrows(SQLException.class,
					() -> DocumentAccessRow.readForUpdate(con, syntax, VersionableType.BioModelMetaData, new KeyValue("40"), 1));
			assertTrue(DbDriver.isLockTimeout(read), "the locking read's limit is recognized: " + read);
			assertTrue(System.currentTimeMillis() - started < 30_000, "the database ended the wait");
			con.rollback();
			if (syntax == DatabaseSyntax.POSTGRES) {
				// the transaction's lock_timeout also limits the guarded UPDATE
				try (PreparedStatement ps = con.prepareStatement("SELECT set_config('lock_timeout', '1s', true)")) {
					ps.executeQuery().close();
				}
				SQLException update = assertThrows(SQLException.class, () -> DbDriver.groupReplace(con, new PostgresKeyFactory(),
						OWNER, VersionableType.BioModelMetaData, new KeyValue("40"), PRIVATE, SharingVisibility.PUBLIC, List.of()));
				assertTrue(DbDriver.isLockTimeout(update), "the UPDATE's limit is recognized: " + update);
				con.rollback();
			}
		} finally {
			other.rollback();
		}
		assertVersion(con, "vc_biomodel", 40, PRIVATE, CURRENT, 1);
		assertEquals(PRIVATE.longValue(), DocumentAccessRow.readForUpdate(con, syntax, VersionableType.BioModelMetaData,
				new KeyValue("40"), 1).privacy().longValue(), "once the lock is released, the locking read returns the row");
		assertNull(DocumentAccessRow.readForUpdate(con, syntax, VersionableType.BioModelMetaData, new KeyValue("41"), 1), "no row");
		con.rollback();
		assertThrows(IllegalArgumentException.class,
				() -> DocumentAccessRow.readForUpdate(con, syntax, VersionableType.BioModelMetaData, new KeyValue("40"), 0));

		// a child-row insert in another transaction (a cached VCML row of the version: on PostgreSQL it takes FOR KEY
		// SHARE on the version's row) does not block the locking read, which on PostgreSQL is FOR NO KEY UPDATE
		try (PreparedStatement ps = con.prepareStatement("DELETE FROM vc_biomodelxml WHERE biomodelRef = ?")) {
			ps.setLong(1, 40);
			ps.executeUpdate();
		}
		con.commit();
		try (PreparedStatement ps = other.prepareStatement("INSERT INTO vc_biomodelxml VALUES (?, ?)")) {
			ps.setLong(1, 990040);
			ps.setLong(2, 40);
			assertEquals(1, ps.executeUpdate());
		}
		try {
			assertEquals(PRIVATE.longValue(), DocumentAccessRow.readForUpdate(con, syntax, VersionableType.BioModelMetaData,
					new KeyValue("40"), 1).privacy().longValue(), "a concurrent child-row insert does not block the locking read");
			con.rollback();
		} finally {
			other.rollback();
		}

		// a deadlock the database broke is recognized (the service answers it 503), and is not a lock timeout
		assertTrue(DbDriver.isDeadlock(new SQLException("deadlock detected", "40P01")));
		assertTrue(DbDriver.isDeadlock(new SQLException("ORA-00060: deadlock detected", "61000", 60)));
		assertTrue(DbDriver.isDeadlock(new SQLException("wrapped", "XX000", 0, new SQLException("deadlock detected", "40P01"))));
		assertFalse(DbDriver.isDeadlock(new SQLException("lock timeout", "55P03")));
		assertFalse(DbDriver.isLockTimeout(new SQLException("deadlock detected", "40P01")));
	}

	/** New groups with RPC's rows and hash; an exact member set reused, an equal hash with other members not; unchanged writes nothing. */
	private static void checkSharingReusesOnlyExactGroups(Connection con, KeyFactory keys) throws Exception {
		version(con, "vc_biomodel", 1, OWNER, PRIVATE, CURRENT);
		version(con, "vc_biomodel", 2, OWNER, PRIVATE, CURRENT);
		con.commit();

		SharingResult first = replace(con, keys, "vc_biomodel", 1, PRIVATE, SharingVisibility.SHARED, U1, U2);
		con.commit();
		assertEquals(SharingOutcome.CHANGED, first.outcome());
		BigDecimal group = first.privacy();
		assertTrue(group.compareTo(BigDecimal.ONE) > 0, "a group id");
		assertEquals(Set.of(normal(U1), normal(U2)), members(con, group), "the requested members, normal");
		assertEquals(Set.of(hash(normal(U1), normal(U2))), hashes(con, group), "every row carries GroupAccess.calculateHash, as RPC writes it");
		assertVersion(con, "vc_biomodel", 1, group, CURRENT, 0);

		// the same set, in another order: the group is reused, no row is added
		int groupRows = count(con, "SELECT COUNT(*) FROM vc_group");
		SharingResult second = replace(con, keys, "vc_biomodel", 2, PRIVATE, SharingVisibility.SHARED, U2, U1);
		con.commit();
		assertEquals(SharingOutcome.CHANGED, second.outcome());
		assertEquals(0, group.compareTo(second.privacy()), "an exact member set reuses the group");
		assertEquals(groupRows, count(con, "SELECT COUNT(*) FROM vc_group"), "no new rows");

		// the same setting again: nothing written, the cached VCML row kept
		cache(con, "vc_biomodel", 1);
		con.commit();
		SharingResult again = replace(con, keys, "vc_biomodel", 1, group, SharingVisibility.SHARED, U1, U2);
		con.commit();
		assertEquals(SharingOutcome.UNCHANGED, again.outcome());
		assertVersion(con, "vc_biomodel", 1, group, CURRENT, 1);

		// an equal hash with other members is not reused: {Q} exists with the hash of {P}
		assertEquals(hash(normal(P)), hash(normal(Q)), "fixture: {P} and {Q} have the same hash");
		BigDecimal qGroup = new BigDecimal("5000");
		insertGroup(con, qGroup, normal(Q));
		version(con, "vc_biomodel", 3, OWNER, PRIVATE, CURRENT);
		con.commit();
		SharingResult p = replace(con, keys, "vc_biomodel", 3, PRIVATE, SharingVisibility.SHARED, P);
		con.commit();
		assertNotEquals(0, qGroup.compareTo(p.privacy()), "a group with the same hash and other members is not reused");
		assertEquals(Set.of(normal(P)), members(con, p.privacy()));
		assertEquals(Set.of(normal(Q)), members(con, qGroup), "the other group is unchanged");

		// public and private: the fixed ids, the group left in place for other documents
		assertEquals(SharingOutcome.CHANGED, replace(con, keys, "vc_biomodel", 1, group, SharingVisibility.PUBLIC).outcome());
		con.commit();
		assertVersion(con, "vc_biomodel", 1, PUBLIC, CURRENT, 0);
		assertEquals(SharingOutcome.CHANGED, replace(con, keys, "vc_biomodel", 1, PUBLIC, SharingVisibility.PRIVATE).outcome());
		con.commit();
		assertVersion(con, "vc_biomodel", 1, PRIVATE, CURRENT, 0);
		assertEquals(Set.of(normal(U1), normal(U2)), members(con, group), "groups are never edited");
	}

	/** A shared replace keeps the hidden members of the group read (P4-3); public and private drop them, as RPC does. */
	private static void checkHiddenMembers(Connection con, KeyFactory keys) throws Exception {
		BigDecimal withHidden = new BigDecimal("6000");
		insertGroup(con, withHidden, normal(U1), hidden(HIDDEN));
		version(con, "vc_biomodel", 10, OWNER, withHidden, CURRENT);
		version(con, "vc_biomodel", 11, OWNER, withHidden, CURRENT);
		con.commit();

		SharingResult r = replace(con, keys, "vc_biomodel", 10, withHidden, SharingVisibility.SHARED, U2);
		con.commit();
		assertEquals(Set.of(normal(U2), hidden(HIDDEN)), members(con, r.privacy()), "the hidden member stays");
		assertEquals(Set.of(hash(normal(U2), hidden(HIDDEN))), hashes(con, r.privacy()));

		// a hidden member named as a normal one too: both rows, as RPC's groupAddUser allows
		SharingResult both = replace(con, keys, "vc_biomodel", 11, withHidden, SharingVisibility.SHARED, U1, HIDDEN);
		con.commit();
		assertEquals(Set.of(normal(U1), normal(HIDDEN), hidden(HIDDEN)), members(con, both.privacy()));

		// unchanged when the members equal the group's normal ones: the hidden member keeps the same group
		version(con, "vc_biomodel", 12, OWNER, withHidden, CURRENT);
		con.commit();
		assertEquals(SharingOutcome.UNCHANGED, replace(con, keys, "vc_biomodel", 12, withHidden, SharingVisibility.SHARED, U1).outcome());
		con.commit();

		assertEquals(PUBLIC, replace(con, keys, "vc_biomodel", 12, withHidden, SharingVisibility.PUBLIC).privacy());
		con.commit();
		assertVersion(con, "vc_biomodel", 12, PUBLIC, CURRENT, 0);
	}

	/**
	 * The {@code UPDATE}'s own conditions, as a race reaches them: a version published, re-shared, deleted, or another
	 * owner's matches no row (CONFLICT), and nothing (the cached VCML row included) is changed once the caller rolls back.
	 */
	private static void checkTheConditionalUpdate(Connection con, KeyFactory keys) throws Exception {
		version(con, "vc_biomodel", 20, OWNER, PRIVATE, PUBLISHED);
		version(con, "vc_biomodel", 21, OWNER, PUBLIC, CURRENT);
		version(con, "vc_biomodel", 22, OTHER_OWNER, PRIVATE, CURRENT);
		version(con, "vc_biomodel", 23, OWNER, BIG_GROUP, ARCHIVED);
		insertGroup(con, BIG_GROUP, normal(U1));
		con.commit();
		int groupRows = count(con, "SELECT COUNT(*) FROM vc_group");

		assertConflict(con, keys, 20, PRIVATE, "published since it was read");
		assertConflict(con, keys, 21, PRIVATE, "privacy changed since it was read (0, not 1)");
		assertConflict(con, keys, 22, PRIVATE, "another owner's row");
		assertConflict(con, keys, 99, PRIVATE, "no row");
		assertEquals(groupRows, count(con, "SELECT COUNT(*) FROM vc_group"), "the rolled-back conflicts left no group rows");
		assertVersion(con, "vc_biomodel", 20, PRIVATE, PUBLISHED, 1);
		assertVersion(con, "vc_biomodel", 21, PUBLIC, CURRENT, 1);
		assertVersion(con, "vc_biomodel", 22, PRIVATE, CURRENT, 1);

		// an archived version can still be changed (only published ones are frozen); a group id above int range is
		// compared and replaced exactly
		SharingResult r = replace(con, keys, "vc_biomodel", 23, BIG_GROUP, SharingVisibility.SHARED, U2);
		con.commit();
		assertEquals(SharingOutcome.CHANGED, r.outcome());
		assertVersion(con, "vc_biomodel", 23, r.privacy(), ARCHIVED, 0);
		assertConflict(con, keys, 23, BIG_GROUP, "stale group id above int range");

		String sql = DbDriver.groupReplaceUpdateSql(BioModelTable.table);
		assertEquals("UPDATE vc_biomodel SET privacy = ? WHERE id = ? AND versionFlag <> ? AND privacy = ? AND ownerRef = ?", sql,
				"every value a bind parameter");
	}

	/** MathModels clear their own cached VCML; geometries and images have none, and their rows change the same way. */
	private static void checkEveryType(Connection con, KeyFactory keys) throws Exception {
		version(con, "vc_mathmodel", 30, OWNER, PRIVATE, CURRENT);
		version(con, "vc_geometry", 30, OWNER, PRIVATE, CURRENT);
		version(con, "vc_image", 30, OWNER, PRIVATE, CURRENT);
		version(con, "vc_biomodel", 30, OWNER, PRIVATE, CURRENT);   // the same key in another table: untouched
		con.commit();
		BigDecimal mm = replace(con, keys, "vc_mathmodel", 30, PRIVATE, SharingVisibility.SHARED, U1).privacy();
		BigDecimal geom = replace(con, keys, "vc_geometry", 30, PRIVATE, SharingVisibility.SHARED, U1).privacy();
		BigDecimal img = replace(con, keys, "vc_image", 30, PRIVATE, SharingVisibility.PUBLIC).privacy();
		con.commit();
		assertEquals(0, mm.compareTo(geom), "one group for one member set, whatever the type");
		assertVersion(con, "vc_mathmodel", 30, mm, CURRENT, 0);
		assertVersion(con, "vc_geometry", 30, geom, CURRENT, -1);
		assertVersion(con, "vc_image", 30, img, CURRENT, -1);
		assertVersion(con, "vc_biomodel", 30, PRIVATE, CURRENT, 1);
		assertThrows(IllegalArgumentException.class, () -> DbDriver.groupReplace(con, keys, OWNER, VersionableType.Simulation,
				new KeyValue("30"), PRIVATE, SharingVisibility.PUBLIC, List.of()), "only top-level types");
		con.rollback();
	}

	/** {@link DocumentAccessRow}: the row, the group it names with names and hidden flags, users by exact name. */
	private static void checkTheReads(Connection con) throws Exception {
		DocumentAccessRow.Row row = DocumentAccessRow.read(con, VersionableType.BioModelMetaData, new KeyValue("23"));
		assertEquals(OWNER.getID(), row.ownerKey());
		assertEquals(ARCHIVED, row.versionFlag().getIntValue());
		assertNull(DocumentAccessRow.read(con, VersionableType.BioModelMetaData, new KeyValue("99")));
		assertNull(DocumentAccessRow.read(con, VersionableType.BioModelMetaData, new KeyValue("99999999999999999999")));
		DocumentAccessRow.Row big = DocumentAccessRow.read(con, VersionableType.BioModelMetaData, new KeyValue("10"));
		assertTrue(big.privacy().compareTo(BigDecimal.ONE) > 0);

		assertInstanceOf(GroupAccessAll.class, DocumentAccessRow.access(con, PUBLIC));
		assertInstanceOf(GroupAccessNone.class, DocumentAccessRow.access(con, PRIVATE));
		GroupAccessSome some = (GroupAccessSome) DocumentAccessRow.access(con, new BigDecimal("6000"));
		assertEquals(List.of("u1"), Arrays.stream(some.getNormalGroupMembers()).map(User::getName).toList());
		assertEquals(List.of("hiddenMember"), Arrays.stream(some.getHiddenGroupMembers()).map(User::getName).toList());
		GroupAccessSome bigGroup = (GroupAccessSome) DocumentAccessRow.access(con, BIG_GROUP);
		assertEquals(0, BIG_GROUP.compareTo(bigGroup.getGroupid()), "a group id above int range");

		assertThrows(DataAccessException.class, () -> DocumentAccessRow.access(con, new BigDecimal("7777")), "a group with no rows");
		exec(con, "INSERT INTO vc_group VALUES (?, ?, ?, ?, ?)", 900001L, 8000L, key(U1), 0, new BigDecimal("12345"));
		assertThrows(DataAccessException.class, () -> DocumentAccessRow.access(con, new BigDecimal("8000")), "a stored hash that does not match");
		con.rollback();

		Map<String, User> users = DocumentAccessRow.usersByName(con, List.of("u1", "U2", "u1", "nobody"));
		assertEquals(Set.of("u1"), users.keySet(), "exact names only; duplicates read once");
		assertEquals(U1.getID(), users.get("u1").getID());
		assertTrue(DocumentAccessRow.usersByName(con, List.of()).isEmpty());
		con.rollback();
	}

	// ------------------------------------------------------------------ helpers

	private static SharingResult replace(Connection con, KeyFactory keys, String table, long id, BigDecimal expected,
	                                     SharingVisibility visibility, User... members) throws SQLException {
		return DbDriver.groupReplace(con, keys, owner(table, id, con), type(table), new KeyValue(Long.toString(id)), expected,
				visibility, List.of(members));
	}

	private static void assertConflict(Connection con, KeyFactory keys, long id, BigDecimal expected, String why) throws SQLException {
		SharingResult r = DbDriver.groupReplace(con, keys, OWNER, VersionableType.BioModelMetaData, new KeyValue(Long.toString(id)),
				expected, SharingVisibility.SHARED, List.of(U2, HIDDEN));
		assertEquals(SharingOutcome.CONFLICT, r.outcome(), why);
		con.rollback();
	}

	/** The owner the service would pass: the row's owner, or OWNER for a row that does not exist. */
	private static User owner(String table, long id, Connection con) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("SELECT ownerRef FROM " + table + " WHERE id = ?")) {
			ps.setLong(1, id);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next() && rs.getLong(1) == key(OTHER_OWNER)) {
					return OTHER_OWNER;
				}
			}
		}
		return OWNER;
	}

	private static VersionableType type(String table) {
		return switch (table) {
			case "vc_biomodel" -> VersionableType.BioModelMetaData;
			case "vc_mathmodel" -> VersionableType.MathModelMetaData;
			case "vc_geometry" -> VersionableType.Geometry;
			case "vc_image" -> VersionableType.VCImage;
			default -> throw new IllegalArgumentException(table);
		};
	}

	private static long key(User u) {
		return Long.parseLong(u.getID().toString());
	}

	private static GroupMember normal(User u) { return new GroupMember(key(u), false); }
	private static GroupMember hidden(User u) { return new GroupMember(key(u), true); }

	/** {@link GroupAccess#calculateHash}, the function RPC's group methods and reader use, computed here independently. */
	private static BigDecimal hash(GroupMember... members) {
		KeyValue[] refs = new KeyValue[members.length];
		boolean[] hidden = new boolean[members.length];
		for (int i = 0; i < members.length; i++) {
			refs[i] = new KeyValue(Long.toString(members[i].userRef()));
			hidden[i] = members[i].hiddenFromOwner();
		}
		return GroupAccess.calculateHash(refs, hidden);
	}

	private static int nextId = 100;

	private static void version(Connection con, String table, long id, User owner, BigDecimal privacy, int flag) throws SQLException {
		exec(con, "INSERT INTO " + table + " VALUES (?, ?, ?, ?)", id, key(owner), privacy, flag);
		if (table.equals("vc_biomodel") || table.equals("vc_mathmodel")) {
			cache(con, table, id);
		}
	}

	private static void cache(Connection con, String table, long id) throws SQLException {
		exec(con, "INSERT INTO " + table + "xml VALUES (?, ?)", (long) nextId++, id);
	}

	private static void insertGroup(Connection con, BigDecimal groupId, GroupMember... members) throws SQLException {
		BigDecimal hash = hash(members);
		for (GroupMember m : members) {
			exec(con, "INSERT INTO vc_group VALUES (?, ?, ?, ?, ?)", (long) nextId++, groupId, m.userRef(), m.hiddenFromOwner() ? 1 : 0, hash);
		}
	}

	private static Set<GroupMember> members(Connection con, BigDecimal groupId) throws SQLException {
		Set<GroupMember> members = DbDriver.readGroupMembers(con, groupId);
		assertEquals(members.size(), count(con, "SELECT COUNT(*) FROM vc_group WHERE groupid = " + groupId.toPlainString()),
				"no duplicate rows in group " + groupId);
		return members;
	}

	private static Set<BigDecimal> hashes(Connection con, BigDecimal groupId) throws SQLException {
		Set<BigDecimal> hashes = new HashSet<>();
		try (PreparedStatement ps = con.prepareStatement("SELECT groupMemberHash FROM vc_group WHERE groupid = ?")) {
			ps.setBigDecimal(1, groupId);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					hashes.add(rs.getBigDecimal(1).stripTrailingZeros().setScale(0));
				}
			}
		}
		return hashes;
	}

	/** {@code cachedRows} -1: the type has no cached VCML table. */
	private static void assertVersion(Connection con, String table, long id, BigDecimal privacy, int flag, int cachedRows) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("SELECT privacy, versionFlag FROM " + table + " WHERE id = ?")) {
			ps.setLong(1, id);
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next(), table + " " + id);
				assertEquals(0, privacy.compareTo(rs.getBigDecimal(1)), table + " " + id + " privacy");
				assertEquals(flag, rs.getInt(2), table + " " + id + " versionFlag");
			}
		}
		if (cachedRows >= 0) {
			String ref = table.equals("vc_biomodel") ? "biomodelRef" : "mathmodelRef";
			assertEquals(cachedRows, count(con, "SELECT COUNT(*) FROM " + table + "xml WHERE " + ref + " = " + id),
					table + " " + id + " cached VCML rows");
		}
	}

	private static int count(Connection con, String sql) throws SQLException {
		try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getInt(1);
		}
	}

	private static void exec(Connection con, String sql, Object... values) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			for (int i = 0; i < values.length; i++) {
				Object v = values[i];
				if (v instanceof BigDecimal d) ps.setBigDecimal(i + 1, d);
				else if (v instanceof Long l) ps.setLong(i + 1, l);
				else if (v instanceof Integer n) ps.setInt(i + 1, n);
				else ps.setString(i + 1, (String) v);
			}
			ps.executeUpdate();
		}
	}
}
