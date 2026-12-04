package cbit.vcell.modeldb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;

/**
 * One field data set's row ({@code vc_externaldata}) by its key: its owner and name, which locate its files (the owner's
 * directory, {@code SimID_<key>_0_.*}) and name it to {@code DataSetControllerImpl} as an {@code ExternalDataIdentifier}.
 * Used by {@code /api/v2}'s field data reads (docs/api-v2-field-values-mesh-design.md §9 step 10) after
 * {@code org.vcell.access.AccessPolicy#canReadFieldData} has decided access, never instead of it.
 *
 * <p>One primary-key lookup joined to the owner's user row; a bind parameter; no stored text (CLOB) read; the same SQL on
 * Oracle and PostgreSQL.
 */
public final class FieldDataDbDriver {

	private static final ExternalDataTable ext = ExternalDataTable.table;
	private static final UserTable users = UserTable.table;

	/**
	 * The columns {@link ExternalDataTable#getExternalDataIdentifier} reads (id, name, owner key, owner's userid). The user
	 * table's own {@code id} is not selected, so {@code id} names the field data's.
	 */
	static final String FIELD_DATA_BY_KEY =
			"SELECT e." + ext.id.getUnqualifiedColName() + ", e." + ext.externalDataName.getUnqualifiedColName()
					+ ", e." + ext.ownerRef.getUnqualifiedColName() + ", u." + users.userid.getUnqualifiedColName()
					+ " FROM " + ext.getTableName() + " e JOIN " + users.getTableName() + " u"
					+ " ON u." + users.id.getUnqualifiedColName() + " = e." + ext.ownerRef.getUnqualifiedColName()
					+ " WHERE e." + ext.id.getUnqualifiedColName() + " = ?";

	private FieldDataDbDriver() {
	}

	/**
	 * The field data set with this key, or null when there is none. Does not decide access.
	 *
	 * @param key a field data key; not one a row can have (not a number) answers null
	 */
	public static ExternalDataIdentifier fieldData(Connection con, KeyValue key) throws SQLException {
		long id;
		try {
			id = Long.parseLong(key.toString());
		} catch (NumberFormatException e) {
			return null;
		}
		try (PreparedStatement ps = con.prepareStatement(FIELD_DATA_BY_KEY)) {
			ps.setLong(1, id);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? ext.getExternalDataIdentifier(rs) : null;
			}
		}
	}
}
