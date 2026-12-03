package cbit.vcell.modeldb;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * The owner and curation state ({@code versionFlag}) of one saved BioModel or MathModel version, read straight from
 * its version row, without a permission filter: the caller has already decided that the version may be read
 * ({@code AccessPolicy}). Used by {@code /api/v2}'s curation endpoints (docs/api-v2-database-families-design.md §2.7),
 * which must answer an administrator who is neither the owner nor a reader, and an anonymous caller of a public
 * version, so the owner-filtered {@code DbDriver.getVersionableInfos} does not fit.
 *
 * <p>One indexed lookup by primary key; the key is a bind parameter ({@code setLong}, as {@code AccessPolicy}). Reads
 * only: every curation change goes through {@code DbDriver.curate}.
 */
public final class DocumentCurationRow {

	/** The owner's key and the version's curation state. */
	public record Row(KeyValue ownerKey, VersionFlag versionFlag) { }

	private DocumentCurationRow() {
	}

	/** The SQL for one document type; package-visible for the SQL test. */
	static String sql(VersionableType type) {
		VersionTable table = versionTable(type);
		return "SELECT " + table.ownerRef.getUnqualifiedColName() + ", " + table.versionFlag.getUnqualifiedColName()
				+ " FROM " + table.getTableName() + " WHERE " + table.id.getUnqualifiedColName() + " = ?";
	}

	/**
	 * The row of version {@code key}, or null if there is none (or {@code key} is not a whole number in {@code long}
	 * range, which no row can have).
	 *
	 * @param type {@link VersionableType#BioModelMetaData} or {@link VersionableType#MathModelMetaData}
	 */
	public static Row read(Connection con, VersionableType type, KeyValue key) throws SQLException {
		Long id = toLong(key);
		if (id == null) {
			return null;
		}
		try (PreparedStatement ps = con.prepareStatement(sql(type))) {
			ps.setLong(1, id);
			try (ResultSet rs = ps.executeQuery()) {
				if (!rs.next()) {
					return null;
				}
				return new Row(new KeyValue(rs.getBigDecimal(1)), VersionFlag.fromInt(rs.getInt(2)));
			}
		}
	}

	private static VersionTable versionTable(VersionableType type) {
		if (VersionableType.BioModelMetaData.equals(type)) {
			return BioModelTable.table;
		}
		if (VersionableType.MathModelMetaData.equals(type)) {
			return MathModelTable.table;
		}
		throw new IllegalArgumentException("not a BioModel or MathModel type: " + type);
	}

	private static Long toLong(KeyValue key) {
		try {
			return new BigDecimal(key.toString()).longValueExact();
		} catch (ArithmeticException | NumberFormatException e) {
			return null;
		}
	}
}
