package cbit.vcell.modeldb;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;

import org.vcell.db.DatabaseSyntax;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * The name of one saved BioModel or MathModel version ({@code vc_softwareversion.givenName}), with what decides who may
 * change it: the version's owner and curation state, and whether the version has a {@code vc_softwareversion} row at
 * all (versions saved before 2005 have none, and so cannot be named). Read straight from the version row, without a
 * permission filter: the caller has already decided that the version may be read ({@code AccessPolicy}). Used by
 * {@code /api/v2}'s version-name endpoints (docs/api-v2-database-families-design.md §2.10).
 *
 * <p>A version with a name is an Official version; one without is a Backup version, or one from before names, which
 * counts as Official. Names are bound, never escaped, with
 * {@link SoftwareVersionTable#bindGivenName}.
 */
public final class DocumentVersionName {

	/**
	 * The owner's key, the curation state, whether a {@code vc_softwareversion} row exists, and the name (null when it
	 * has none).
	 */
	public record Row(KeyValue ownerKey, VersionFlag versionFlag, boolean nameable, String givenName) { }

	/** What a request to set a version's name comes to, by the rules every caller applies. */
	public enum Outcome {
		/** The caller does not own the version. */
		NOT_OWNER,
		/** The version already has the name asked for (or, for a removal, has none): nothing to change. */
		UNCHANGED,
		/** The version was saved before 2005 and has no {@code vc_softwareversion} row to keep a name in. */
		UNNAMEABLE,
		/** The version is archived or published, which freezes its name. */
		FROZEN,
		/** The name may be stored. */
		CHANGE
	}

	/**
	 * The rules for setting the name of the version {@code row} describes to {@code givenName} (null to remove it), asked
	 * by the user whose key is {@code callerKey}: the owner only; the same name again changes nothing; an archived,
	 * published or pre-2005 version cannot change. Whether the caller may read the version is decided before this.
	 */
	public static Outcome outcome(Row row, KeyValue callerKey, String givenName) {
		if (!row.ownerKey().equals(callerKey)) {
			return Outcome.NOT_OWNER;
		}
		if (Objects.equals(row.givenName(), givenName)) {
			return Outcome.UNCHANGED;
		}
		if (!row.nameable()) {
			return Outcome.UNNAMEABLE;
		}
		if (!row.versionFlag().isCurrent()) {
			return Outcome.FROZEN;
		}
		return Outcome.CHANGE;
	}

	private DocumentVersionName() {
	}

	/** The SQL that reads one version; package-visible for the SQL test. */
	static String readSql(VersionableType type) {
		VersionTable table = DocumentVersionName.versionTable(type);
		SoftwareVersionTable names = SoftwareVersionTable.table;
		return "SELECT v." + table.ownerRef.getUnqualifiedColName() + ", v." + table.versionFlag.getUnqualifiedColName()
				+ ", s." + names.id.getUnqualifiedColName() + ", s." + names.givenName.getUnqualifiedColName()
				+ " FROM " + table.getTableName() + " v LEFT OUTER JOIN " + names.getTableName() + " s ON s."
				+ names.versionableRef.getUnqualifiedColName() + " = v." + table.id.getUnqualifiedColName()
				+ " WHERE v." + table.id.getUnqualifiedColName() + " = ?";
	}

	/**
	 * The row of version {@code key}, or null if there is none (or {@code key} is not a whole number in {@code long}
	 * range, which no row can have).
	 *
	 * @param type {@link VersionableType#BioModelMetaData} or {@link VersionableType#MathModelMetaData}
	 */
	public static Row read(Connection con, VersionableType type, KeyValue key) throws SQLException {
		Long id = DocumentVersionName.toLong(key);
		if (null == id) {
			return null;
		}
		try (PreparedStatement statement = con.prepareStatement(DocumentVersionName.readSql(type))) {
			statement.setLong(1, id);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					return null;
				}
				KeyValue ownerKey = new KeyValue(resultSet.getBigDecimal(1));
				VersionFlag versionFlag = VersionFlag.fromInt(resultSet.getInt(2));
				boolean nameable = null != resultSet.getBigDecimal(3);
				String givenName = resultSet.getString(4);
				return new Row(ownerKey, versionFlag, nameable, givenName);
			}
		}
	}

	/**
	 * The SQL that sets one version's name, while the version is still current: the update itself checks the curation
	 * state, so a version archived or published since it was read keeps its name. Package-visible for the SQL test.
	 */
	static String writeSql(VersionableType type, KeyValue key) {
		VersionTable table = DocumentVersionName.versionTable(type);
		return SoftwareVersionTable.table.getSQLGivenNameUpdate(key)
				+ " AND EXISTS (SELECT 1 FROM " + table.getTableName() + " v"
				+ " WHERE v." + table.id.getUnqualifiedColName() + " = " + key
				+ " AND v." + table.versionFlag.getUnqualifiedColName()
				+ " IN (" + VersionFlag.Current.getIntValue() + ", " + DbDriver.UNREACHABLE_VERSION_FLAG + "))";
	}

	/**
	 * Names version {@code key}, renames it, or (null) removes its name, if the version is current. Returns the number
	 * of rows changed: 1, or 0 for a version that is gone, frozen or has no {@code vc_softwareversion} row; a caller
	 * that read it as changeable just before reads it again to say which. The caller commits.
	 *
	 * @param type {@link VersionableType#BioModelMetaData} or {@link VersionableType#MathModelMetaData}
	 */
	public static int write(Connection con, VersionableType type, KeyValue key, String givenName, DatabaseSyntax dbSyntax) throws SQLException {
		Long id = DocumentVersionName.toLong(key);
		if (null == id) {
			return 0;
		}
		String sql = DocumentVersionName.writeSql(type, new KeyValue(BigDecimal.valueOf(id)));
		try (PreparedStatement statement = con.prepareStatement(sql)) {
			SoftwareVersionTable.bindGivenName(statement, 1, givenName, dbSyntax);
			return statement.executeUpdate();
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
