package cbit.vcell.modeldb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

/**
 * A query whose values are bound, not written into its text: the SQL with a {@code ?} for each value, and the values in
 * placeholder order. Keys are {@code Long}s: PostgreSQL compares a {@code bigint} column with a {@code numeric} parameter
 * by casting the column, which uses no index.
 */
public record BoundQuery(String sql, List<Object> parameters) {

	public BoundQuery {
		parameters = List.copyOf(parameters);
	}

	/** The prepared statement with every parameter bound; the caller closes it. */
	public PreparedStatement prepare(Connection con) throws SQLException {
		PreparedStatement ps = con.prepareStatement(sql);
		try {
			DbDriver.bindParameters(ps, parameters.toArray());
		} catch (SQLException | RuntimeException e) {
			ps.close();
			throw e;
		}
		return ps;
	}
}
