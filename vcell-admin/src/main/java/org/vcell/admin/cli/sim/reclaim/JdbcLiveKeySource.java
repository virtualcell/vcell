package org.vcell.admin.cli.sim.reclaim;

import org.vcell.db.ConnectionFactory;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

/**
 * Reads live keys from the VCell schema with plain read-only {@code SELECT}s. Nothing here writes.
 * <p>
 * Never exercised by the tests (they use a fake source): the tool has never been run against a real database.
 */
public final class JdbcLiveKeySource implements LiveKeySource {

    private final ConnectionFactory connectionFactory;
    private final Object lock = new Object();

    public JdbcLiveKeySource(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    private interface Query<T> {
        T run(Connection con) throws SQLException;
    }

    private <T> T withConnection(Query<T> query) throws SQLException {
        Connection con = connectionFactory.getConnection(lock);
        try {
            con.setReadOnly(true);
            return query.run(con);
        } finally {
            connectionFactory.release(con, lock);
        }
    }

    @Override
    public DatabaseIdentity identity() throws SQLException {
        return withConnection(con -> {
            DatabaseMetaData md = con.getMetaData();
            return new DatabaseIdentity(md.getURL(), md.getUserName());
        });
    }

    @Override
    public long simulationRowCount() throws SQLException {
        return count("SELECT COUNT(*) FROM vc_simulation");
    }

    @Override
    public long externalDataRowCount() throws SQLException {
        return count("SELECT COUNT(*) FROM vc_externaldata");
    }

    private long count(String sql) throws SQLException {
        return withConnection(con -> {
            try (PreparedStatement ps = con.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("no row from: " + sql);
                }
                return rs.getLong(1);
            }
        });
    }

    private void keys(String sql, String param, LiveKeys.Builder keys) throws SQLException {
        withConnection(con -> {
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setFetchSize(10_000);
                if (param != null) {
                    ps.setString(1, param);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        // keys are NUMBER/bigint; longValueExact throws rather than truncate a malformed one
                        keys.add(rs.getBigDecimal(1).longValueExact());
                    }
                }
            }
            return null;
        });
    }

    @Override
    public LiveKeys globalLiveKeys() throws SQLException {
        LiveKeys.Builder all = new LiveKeys.Builder();
        keys("SELECT id FROM vc_simulation", null, all);
        keys("SELECT parentSimRef FROM vc_simulation WHERE parentSimRef IS NOT NULL", null, all);
        keys("SELECT id FROM vc_externaldata", null, all);
        return all.build();
    }

    @Override
    public LiveKeys userOwnedKeys(String userid) throws SQLException {
        LiveKeys.Builder owned = new LiveKeys.Builder();
        keys("SELECT s.id FROM vc_simulation s, vc_userinfo u WHERE s.ownerRef = u.id AND u.userid = ?", userid, owned);
        keys("SELECT e.id FROM vc_externaldata e, vc_userinfo u WHERE e.ownerRef = u.id AND u.userid = ?", userid, owned);
        return owned.build();
    }

    @Override
    public Set<String> knownUserids() throws SQLException {
        return withConnection(con -> {
            Set<String> userids = new HashSet<>();
            try (PreparedStatement ps = con.prepareStatement("SELECT userid FROM vc_userinfo");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    userids.add(rs.getString(1));
                }
            }
            return userids;
        });
    }

    @Override
    public boolean isLiveKey(long key) throws SQLException {
        return withConnection(con -> {
            String sql = "SELECT COUNT(*) FROM vc_simulation WHERE id = ? OR parentSimRef = ?";
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setLong(1, key);
                ps.setLong(2, key);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getLong(1) > 0) {
                        return true;
                    }
                }
            }
            try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM vc_externaldata WHERE id = ?")) {
                ps.setLong(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() && rs.getLong(1) > 0;
                }
            }
        });
    }
}
