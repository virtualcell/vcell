package org.vcell.access;

import cbit.vcell.modeldb.BioModelTable;
import cbit.vcell.modeldb.ReactStepTable;
import cbit.vcell.modeldb.SpeciesContextModelTable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy.ListPredicate;
import org.vcell.access.AccessPolicy.ListScope;
import org.vcell.db.ConnectionFactory;
import org.vcell.util.BeanUtils;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Read access for the dictionary's RPC methods that return saved model content ({@code getReactionStepAsModel} and
 * the species-name search of {@code getDatabaseSpecies}), by the same rules as their {@code /api/v2} counterparts
 * (docs/api-v2-database-families-design.md §2.9):
 * <ul>
 *   <li><b>A reaction's model</b> is readable when the caller can read a BioModel version that links the model that
 *       contains the reaction ({@link AccessPolicy#canReadPhysiology}: owner, group, public, support staff, admin).</li>
 *   <li><b>Species-name matches</b> list only the BioModel versions the caller can read by the version's own access
 *       ({@link AccessPolicy#listPredicate} with every scope; an admin's list is a user's list).</li>
 * </ul>
 * The reaction search ({@code getUserReactionDescriptions}) and reaction sources ({@code getReactionStepInfos}) already
 * apply the version's own access in their SQL ({@code DatabasePolicySQL.enforceOwnershipSelect} with the permission
 * check on), as v2 does.
 */
public class RpcDictionaryReadAccess {
	private static final Logger lg = LogManager.getLogger(RpcDictionaryReadAccess.class);

	private final AccessPolicy accessPolicy;
	private final ConnectionFactory connectionFactory;

	public RpcDictionaryReadAccess(AccessPolicy accessPolicy, ConnectionFactory connectionFactory) {
		this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy");
		this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory");
	}

	/**
	 * May {@code caller} read the model that contains reaction {@code reactionKey}? False when the reaction does not
	 * exist, so a caller can't tell an unreadable reaction from an unknown one.
	 *
	 * @param caller the signed-in user (only its key is used), or null for an anonymous caller
	 */
	public boolean canReadReactionModel(User caller, KeyValue reactionKey) throws DataAccessException {
		Long k = toLong(reactionKey);
		if (k == null) {
			return false;
		}
		ReactStepTable rs = ReactStepTable.table;
		String sql = "SELECT " + rs.modelRef.getUnqualifiedColName() + " FROM " + rs.getTableName()
				+ " WHERE " + rs.id.getUnqualifiedColName() + " = ?";
		KeyValue modelKey = read(con -> {
			try (PreparedStatement ps = con.prepareStatement(sql)) {
				ps.setLong(1, k);
				try (ResultSet r = ps.executeQuery()) {
					return r.next() ? new KeyValue(r.getBigDecimal(1)) : null;
				}
			}
		}, "reaction lookup");
		return modelKey != null && accessPolicy.canReadPhysiology(caller, modelKey);
	}

	/**
	 * The keys of the BioModel versions {@code caller} can read (by the version's own access) whose model has, for
	 * every pattern, a species context whose lower-cased name is {@code LIKE} it ({@code /} escapes), in ascending key
	 * order. The patterns are used as given, as the RPC method always has.
	 *
	 * @param caller the signed-in user (only its key is used), or null for an anonymous caller (public versions only)
	 */
	public List<KeyValue> speciesNameMatches(User caller, String[] patterns) throws DataAccessException {
		Objects.requireNonNull(patterns, "patterns");
		ListPredicate readable = accessPolicy.listPredicate(caller, VersionableType.BioModelMetaData, "d",
				EnumSet.allOf(ListScope.class));
		BioModelTable bm = BioModelTable.table;
		SpeciesContextModelTable sc = SpeciesContextModelTable.table;
		StringBuilder sql = new StringBuilder("SELECT d.").append(bm.id.getUnqualifiedColName())
				.append(" FROM ").append(bm.getTableName()).append(" d WHERE ").append(readable.sql());
		for (int i = 0; i < patterns.length; i++) {
			sql.append(" AND EXISTS (SELECT 1 FROM ").append(sc.getTableName()).append(" sc WHERE sc.")
					.append(sc.modelRef.getUnqualifiedColName()).append(" = d.").append(bm.modelRef.getUnqualifiedColName())
					.append(" AND LOWER(sc.").append(sc.name.getUnqualifiedColName()).append(") LIKE ? ESCAPE '")
					.append(BeanUtils.SQL_ESCAPE_CHARACTER).append("')");
		}
		sql.append(" ORDER BY d.").append(bm.id.getUnqualifiedColName());
		return read(con -> {
			List<KeyValue> keys = new ArrayList<>();
			try (PreparedStatement ps = con.prepareStatement(sql.toString())) {
				int next = readable.bind(ps, 1);
				for (String p : patterns) {
					ps.setString(next++, p);
				}
				try (ResultSet r = ps.executeQuery()) {
					while (r.next()) {
						keys.add(new KeyValue(r.getBigDecimal(1)));
					}
				}
			}
			return keys;
		}, "species name search");
	}

	private static Long toLong(KeyValue key) {
		if (key == null) {
			return null;
		}
		try {
			return new BigDecimal(key.toString()).longValueExact();
		} catch (ArithmeticException | NumberFormatException e) {
			return null;
		}
	}

	private interface Read<T> {
		T apply(Connection con) throws SQLException;
	}

	private <T> T read(Read<T> work, String what) throws DataAccessException {
		Object lock = new Object();
		Connection con = null;
		try {
			con = connectionFactory.getConnection(lock);
			return work.apply(con);
		} catch (SQLException e) {
			lg.error(what + " failed: " + e.getMessage(), e);
			throw new DataAccessException(what + " failed: " + e.getMessage(), e);
		} finally {
			if (con != null) {
				try {
					connectionFactory.release(con, lock);
				} catch (SQLException e) {
					lg.warn("releasing a connection failed: " + e.getMessage(), e);
				}
			}
		}
	}
}
