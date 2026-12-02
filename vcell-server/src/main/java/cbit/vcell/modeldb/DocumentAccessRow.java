package cbit.vcell.modeldb;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.vcell.db.DatabaseSyntax;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessAll;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * The access of one saved BioModel, MathModel, geometry or image version, read straight from its version row and
 * {@code vc_group}, without a permission filter: the caller has already decided that the version may be read
 * ({@code AccessPolicy}). Used by {@code /api/v2}'s access endpoints (docs/api-v2-database-families-design.md §2.1
 * #1-#8, §2.6), which must answer an administrator who is not the owner and an anonymous caller of a public version,
 * so the owner-filtered {@code DbDriver.getVersionableInfos} does not fit; and which must not depend on the
 * process-wide group cache of {@code DbDriver.getGroupAccessFromGroupID}.
 *
 * <p>Reads only, every value a bind parameter. Every change of access goes through {@link DbDriver#groupReplace}.
 * {@code privacy} is read as a {@link BigDecimal}: a group id comes from the key sequence, beyond int range
 * (docs/database-design-patterns.md, "Cached VCML").
 */
public final class DocumentAccessRow {

	/** The owner's key, the version's {@code privacy} (0 public, 1 private, else a group id) and its curation state. */
	public record Row(KeyValue ownerKey, BigDecimal privacy, VersionFlag versionFlag) { }

	private DocumentAccessRow() {
	}

	/** The version table of a top-level type: BioModel, MathModel, geometry or image. */
	static VersionTable versionTable(VersionableType type) {
		if (type == null || !type.getIsTopLevel()) {
			throw new IllegalArgumentException("not a BioModel, MathModel, geometry or image type: " + type);
		}
		return VersionTable.getVersionTable(type);
	}

	/** The SQL for one type; package-visible for the SQL test. */
	static String sql(VersionableType type) {
		VersionTable table = versionTable(type);
		return "SELECT " + table.ownerRef.getUnqualifiedColName() + ", " + table.privacy.getUnqualifiedColName() + ", "
				+ table.versionFlag.getUnqualifiedColName()
				+ " FROM " + table.getTableName() + " WHERE " + table.id.getUnqualifiedColName() + " = ?";
	}

	/**
	 * The row of version {@code key}, or null if there is none (or {@code key} is not a whole number in {@code long}
	 * range, which no row can have).
	 */
	public static Row read(Connection con, VersionableType type, KeyValue key) throws SQLException {
		return read(con, sql(type), key);
	}

	/**
	 * As {@link #read(Connection, VersionableType, KeyValue)}, locking the row for the rest of the caller's transaction
	 * ({@code SELECT … FOR UPDATE}): a writer of the row holds its lock until it commits, so this waits for it and then
	 * reads the committed row (null if it deleted it). The wait is limited <b>by the database</b>, not by a JDBC
	 * cancel (which did not stop an Oracle lock wait in testing):
	 * <ul>
	 *   <li>Oracle: {@code FOR UPDATE WAIT <lockWaitSeconds>} (ORA-30006 when it expires);</li>
	 *   <li>PostgreSQL: {@code FOR NO KEY UPDATE} (it excludes every writer of the row, but not the {@code FOR KEY SHARE}
	 *       a child-row insert takes), with {@code lock_timeout} set for the rest of the transaction
	 *       ({@code set_config(…, true)}, a bind parameter), so every later statement of the transaction is limited too
	 *       (SQLState 55P03).</li>
	 * </ul>
	 * {@code DbDriver.isLockTimeout} recognizes both. The caller's connection must not be in auto-commit mode.
	 *
	 * @param lockWaitSeconds at least 1
	 */
	public static Row readForUpdate(Connection con, DatabaseSyntax syntax, VersionableType type, KeyValue key, int lockWaitSeconds)
			throws SQLException {
		if (lockWaitSeconds < 1) {
			throw new IllegalArgumentException("lockWaitSeconds must be at least 1: " + lockWaitSeconds);
		}
		return read(con, forUpdateSql(syntax, type, lockWaitSeconds, con), key);
	}

	/** The locking select for one engine; on PostgreSQL it first sets the transaction's {@code lock_timeout}. */
	private static String forUpdateSql(DatabaseSyntax syntax, VersionableType type, int lockWaitSeconds, Connection con) throws SQLException {
		switch (syntax) {
			case ORACLE:
				return sql(type) + " FOR UPDATE WAIT " + lockWaitSeconds;   // an int, never caller text
			case POSTGRES:
				try (PreparedStatement ps = con.prepareStatement("SELECT set_config('lock_timeout', ?, true)")) {
					ps.setString(1, lockWaitSeconds + "s");
					ps.executeQuery().close();
				}
				// FOR NO KEY UPDATE, not FOR UPDATE: it still excludes every other writer of the row, but not the FOR KEY
				// SHARE that inserting a child row takes (a cached VCML row of this version, a new version whose
				// versionPRef is this one), so a concurrent cache write or save neither waits for nor deadlocks with it
				return sql(type) + " FOR NO KEY UPDATE";
			default:
				throw new IllegalArgumentException("unexpected database syntax " + syntax);
		}
	}

	private static Row read(Connection con, String sql, KeyValue key) throws SQLException {
		Long id = toLong(key);
		if (id == null) {
			return null;
		}
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, id);
			try (ResultSet rs = ps.executeQuery()) {
				if (!rs.next()) {
					return null;
				}
				return new Row(new KeyValue(rs.getBigDecimal(1)), rs.getBigDecimal(2), VersionFlag.fromInt(rs.getInt(3)));
			}
		}
	}

	/**
	 * The access a {@code privacy} value stands for: {@link GroupAccessAll} for 0, {@link GroupAccessNone} for 1,
	 * otherwise the group's members, normal and hidden, with their names. The group's stored hash is checked against
	 * its members, as {@code DbDriver.getGroupAccessFromGroupID} does.
	 *
	 * @throws DataAccessException if the group has no member rows, or rows whose hash does not match them
	 */
	public static GroupAccess access(Connection con, BigDecimal privacy) throws SQLException, DataAccessException {
		if (GroupAccess.GROUPACCESS_ALL.compareTo(privacy) == 0) {
			return new GroupAccessAll();
		}
		if (GroupAccess.GROUPACCESS_NONE.compareTo(privacy) == 0) {
			return new GroupAccessNone();
		}
		GroupTable g = GroupTable.table;
		UserTable u = UserTable.table;
		String sql = "SELECT " + g.userRef.getQualifiedColName() + ", " + u.userid.getQualifiedColName() + ", "
				+ g.isHiddenFromOwner.getQualifiedColName() + ", " + g.groupMemberHash.getQualifiedColName()
				+ " FROM " + g.getTableName() + ", " + u.getTableName()
				+ " WHERE " + g.groupid.getQualifiedColName() + " = ?"
				+ " AND " + u.id.getQualifiedColName() + " = " + g.userRef.getQualifiedColName()
				+ " ORDER BY " + g.id.getQualifiedColName();
		List<User> members = new ArrayList<>();
		List<Boolean> hidden = new ArrayList<>();
		BigDecimal hash = null;
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, privacy);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					members.add(new User(rs.getString(2), new KeyValue(rs.getBigDecimal(1))));
					hidden.add(rs.getInt(3) == 1);
					hash = rs.getBigDecimal(4);
				}
			}
		}
		if (members.isEmpty()) {
			throw new DataAccessException("sharing group " + privacy + " has no members");
		}
		boolean[] hiddenArray = new boolean[hidden.size()];
		for (int i = 0; i < hiddenArray.length; i++) {
			hiddenArray[i] = hidden.get(i);
		}
		try {
			return new GroupAccessSome(privacy, hash, members.toArray(new User[0]), hiddenArray);
		} catch (IllegalArgumentException e) {
			throw new DataAccessException("sharing group " + privacy + " is inconsistent: " + e.getMessage(), e);
		}
	}

	/**
	 * The users with these user names ({@code vc_userinfo.userid}, an exact match, as RPC's {@code groupAddUser}
	 * looks names up), by name. A name with no account is absent from the map.
	 */
	public static Map<String, User> usersByName(Connection con, Collection<String> names) throws SQLException {
		Map<String, User> users = new HashMap<>();
		List<String> distinct = new ArrayList<>(new LinkedHashSet<>(names));
		distinct.removeIf(n -> n == null);
		if (distinct.isEmpty()) {
			return users;
		}
		UserTable u = UserTable.table;
		String sql = "SELECT " + u.id.getUnqualifiedColName() + ", " + u.userid.getUnqualifiedColName()
				+ " FROM " + u.getTableName() + " WHERE " + u.userid.getUnqualifiedColName() + " IN ("
				+ "?, ".repeat(distinct.size() - 1) + "?)";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			for (int i = 0; i < distinct.size(); i++) {
				ps.setString(i + 1, distinct.get(i));
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					String name = rs.getString(2);
					User previous = users.put(name, new User(name, new KeyValue(rs.getBigDecimal(1))));
					if (previous != null) {
						throw new SQLException("more than one account for user name '" + name + "'");
					}
				}
			}
		}
		return users;
	}

	private static Long toLong(KeyValue key) {
		try {
			return new BigDecimal(key.toString()).longValueExact();
		} catch (ArithmeticException | NumberFormatException e) {
			return null;
		}
	}
}
