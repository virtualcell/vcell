package org.vcell.restq.db;

import org.vcell.util.document.KeyValue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Row-level reads and fixture writes for the document characterization tests (docs/api-v2-documents-design.md §7,
 * build step 1), on the test database only.
 */
final class DocumentRows {

    /** Privacy (group id) values on the version tables: 0 is public, 1 is private (the void user's groups). */
    static final long PUBLIC = 0;
    static final long PRIVATE = 1;

    /** {@code versionFlag} values ({@link org.vcell.util.document.VersionFlag}). */
    static final int CURRENT = 0;
    static final int ARCHIVED = 1;
    static final int PUBLISHED = 3;

    /**
     * The version columns every document table shares ({@code VersionTable}). {@code name} and {@code annot} are as
     * stored: a single quote is stored as {@code &apos;} ({@code TokenMangler.getSQLEscapedString}).
     */
    record VersionRow(long id, String name, long ownerRef, long privacy, int versionFlag, long branchId, Long versionPRef,
                      Timestamp versionDate, String annot) {}

    private final AgroalConnectionFactory connectionFactory;

    DocumentRows(AgroalConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    /** The version row of {@code table} with this key, or null. */
    VersionRow version(String table, KeyValue key) throws Exception {
        List<VersionRow> rows = versions(table, "id = " + key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** The version rows of {@code table} on one branch, in key order. */
    List<VersionRow> branch(String table, long branchId) throws Exception {
        return versions(table, "versionBranchID = " + branchId);
    }

    private List<VersionRow> versions(String table, String where) throws Exception {
        String sql = "SELECT id, name, ownerRef, privacy, versionFlag, versionBranchID, versionPRef, versionDate, versionAnnot FROM "
                + table + " WHERE " + where + " ORDER BY id";
        List<VersionRow> rows = new ArrayList<>();
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                long pref = rs.getLong(7);
                Long versionPRef = rs.wasNull() ? null : pref;
                rows.add(new VersionRow(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getInt(5), rs.getLong(6),
                        versionPRef, rs.getTimestamp(8), rs.getString(9)));
            }
        } finally {
            connectionFactory.release(con, lock);
        }
        return rows;
    }

    long count(String sql) throws Exception {
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        } finally {
            connectionFactory.release(con, lock);
        }
    }

    long countRows(String table) throws Exception {
        return count("SELECT COUNT(*) FROM " + table);
    }

    /** The values of one numeric column, as a sorted set. */
    Set<Long> longs(String sql) throws Exception {
        Set<Long> values = new TreeSet<>();
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) values.add(rs.getLong(1));
        } finally {
            connectionFactory.release(con, lock);
        }
        return values;
    }

    void execute(String sql, Object... params) throws Exception {
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
            ps.executeUpdate();
            con.commit();
        } finally {
            connectionFactory.release(con, lock);
        }
    }
}
