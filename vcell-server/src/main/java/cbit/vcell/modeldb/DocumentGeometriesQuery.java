package cbit.vcell.modeldb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.vcell.db.DatabaseSyntax;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;

/**
 * The geometries one BioModel or MathModel version links, read straight from its rows without a permission filter
 * (the caller has decided that the version may be read, {@code AccessPolicy}). Serves {@code /api/v2}'s document
 * geometries (docs/api-v2-database-families-design.md §2.1 #15/#16), which replace the testing framework's
 * {@code ModelGeometryOP} ({@code DbDriver}: the geometry of one application by name, or of a MathModel's math).
 *
 * <p>Two lookups per document, each by an indexed key with bind parameters: the version row (its stored child summary,
 * which the desktop already has and which gives the applications' order) and its geometry links
 * ({@code vc_biomodelsimcontext} → {@code vc_simcontext} → {@code vc_geometry}, or {@code vc_mathmodel} →
 * {@code vc_math} → {@code vc_geometry}). Reads only.
 */
public final class DocumentGeometriesQuery {

	/** The stored child summary of a version (null when none is stored) and whether the version exists. */
	public record Summary(boolean exists, String serialized) { }

	/** One application's (or the MathModel's) geometry; {@code applicationName} null for a MathModel. */
	public record Link(String applicationName, KeyValue geometryKey, String geometryName, int dimension) { }

	private static final BioModelTable bm = BioModelTable.table;
	private static final MathModelTable mm = MathModelTable.table;
	private static final BioModelSimContextLinkTable bmsc = BioModelSimContextLinkTable.table;
	private static final SimContextTable sc = SimContextTable.table;
	private static final MathDescTable math = MathDescTable.table;
	private static final GeometryTable geom = GeometryTable.table;

	private DocumentGeometriesQuery() {
	}

	static final String BIOMODEL_SUMMARY = "SELECT " + bm.childSummarySmall.getUnqualifiedColName() + ", "
			+ bm.childSummaryLarge.getUnqualifiedColName() + " FROM " + bm.getTableName()
			+ " WHERE " + bm.id.getUnqualifiedColName() + " = ?";

	static final String MATHMODEL_SUMMARY = "SELECT " + mm.childSummarySmall.getUnqualifiedColName() + ", "
			+ mm.childSummaryLarge.getUnqualifiedColName() + " FROM " + mm.getTableName()
			+ " WHERE " + mm.id.getUnqualifiedColName() + " = ?";

	static final String BIOMODEL_LINKS = "SELECT a." + sc.name.getUnqualifiedColName() + " AS appname"
			+ ", g." + geom.id.getUnqualifiedColName() + " AS geomid"
			+ ", g." + geom.name.getUnqualifiedColName() + " AS geomname"
			+ ", g." + geom.dimension.getUnqualifiedColName() + " AS geomdim"
			+ " FROM " + bmsc.getTableName() + " l"
			+ " JOIN " + sc.getTableName() + " a ON a." + sc.id.getUnqualifiedColName() + " = l." + bmsc.simContextRef.getUnqualifiedColName()
			+ " JOIN " + geom.getTableName() + " g ON g." + geom.id.getUnqualifiedColName() + " = a." + sc.geometryRef.getUnqualifiedColName()
			+ " WHERE l." + bmsc.bioModelRef.getUnqualifiedColName() + " = ?"
			+ " ORDER BY a." + sc.name.getUnqualifiedColName();

	static final String MATHMODEL_LINK = "SELECT g." + geom.id.getUnqualifiedColName() + " AS geomid"
			+ ", g." + geom.name.getUnqualifiedColName() + " AS geomname"
			+ ", g." + geom.dimension.getUnqualifiedColName() + " AS geomdim"
			+ " FROM " + mm.getTableName() + " m"
			+ " JOIN " + math.getTableName() + " d ON d." + math.id.getUnqualifiedColName() + " = m." + mm.mathRef.getUnqualifiedColName()
			+ " JOIN " + geom.getTableName() + " g ON g." + geom.id.getUnqualifiedColName() + " = d." + math.geometryRef.getUnqualifiedColName()
			+ " WHERE m." + mm.id.getUnqualifiedColName() + " = ?";

	/** The stored child summary of BioModel version {@code key}. */
	public static Summary bioModelSummary(Connection con, DatabaseSyntax syntax, long key) throws SQLException, DataAccessException {
		return summary(con, syntax, BIOMODEL_SUMMARY, key, bm.childSummarySmall, bm.childSummaryLarge);
	}

	/** The stored child summary of MathModel version {@code key}. */
	public static Summary mathModelSummary(Connection con, DatabaseSyntax syntax, long key) throws SQLException, DataAccessException {
		return summary(con, syntax, MATHMODEL_SUMMARY, key, mm.childSummarySmall, mm.childSummaryLarge);
	}

	/** Every application of BioModel version {@code key} with its geometry, by application name. */
	public static List<Link> bioModelLinks(Connection con, long key) throws SQLException {
		List<Link> links = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(BIOMODEL_LINKS)) {
			ps.setLong(1, key);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					links.add(new Link(rs.getString("appname"), new KeyValue(rs.getBigDecimal("geomid")),
							rs.getString("geomname"), rs.getInt("geomdim")));
				}
			}
		}
		return links;
	}

	/** The geometry of MathModel version {@code key}'s math description, or null if the version does not exist. */
	public static Link mathModelLink(Connection con, long key) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(MATHMODEL_LINK)) {
			ps.setLong(1, key);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? new Link(null, new KeyValue(rs.getBigDecimal("geomid")), rs.getString("geomname"),
						rs.getInt("geomdim")) : null;
			}
		}
	}

	private static Summary summary(Connection con, DatabaseSyntax syntax, String sql, long key,
								   cbit.sql.Field small, cbit.sql.Field large) throws SQLException, DataAccessException {
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, key);
			try (ResultSet rs = ps.executeQuery()) {
				if (!rs.next()) {
					return new Summary(false, null);
				}
				return new Summary(true, DbDriver.varchar2_CLOB_get(rs, small, large, syntax));
			}
		}
	}
}
