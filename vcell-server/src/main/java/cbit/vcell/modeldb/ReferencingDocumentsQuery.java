package cbit.vcell.modeldb;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.vcell.db.DatabaseSyntax;
import org.vcell.util.document.KeyValue;

/**
 * The document versions that use a geometry or field data, as one flattened SQL query with keyset paging
 * (docs/api-v2-database-families-design.md §2.2, §2.8; build step 5). It answers what the RPC reference walk
 * ({@code DbDriver.getAllReferences}, flattened by {@code ReferencingDocumentMapper}) answers, without walking the
 * family graph: one row per (BioModel version, application) and one per MathModel version.
 *
 * <h2>What the walk lists, written as SQL</h2>
 * The walk starts at the object and follows every table that refers to the current node
 * ({@code VersionTable.getReferencingVersionableTypes}), including a node's own branch descendants
 * ({@code versionPRef}). A BioModel application, or a MathModel's math description, is then listed when it links an
 * object <b>of the queried type</b> that the walk reached. Objects of the queried type are reached only through
 * {@code versionPRef}, so the rows are:
 * <ul>
 *   <li><b>geometry T:</b> let F be T and every geometry whose {@code versionPRef} chain leads to T. A row for each
 *       BioModel version that links ({@code vc_biomodelsimcontext}) an application whose {@code geometryRef} is in F,
 *       and for each MathModel version whose math description's {@code geometryRef} is in F. An application that
 *       reaches T only through its math description is not listed, as in the walk.</li>
 *   <li><b>field data X:</b> let F be the math descriptions that link X ({@code vc_mathdescextdata}) and their branch
 *       descendants. A row for each BioModel version that links an application whose {@code mathRef} is in F, and
 *       for each MathModel version whose {@code mathRef} is in F.</li>
 * </ul>
 * F is a recursive common table expression ({@code WITH RECURSIVE} on PostgreSQL, {@code WITH} with a column list on
 * Oracle). The equivalence with the walk is tested on Oracle and PostgreSQL ({@code ReferencingDocumentsSqlTest}).
 *
 * <h2>Order and paging</h2>
 * Newest first by the key {@code (savedAt, documentId, applicationId)}, all descending; {@code applicationId} is the
 * application's key, {@value #NO_APPLICATION} for a MathModel row (keys are positive). After a position, the
 * comparison is written out, not as a row value, so Oracle uses it as written:
 * {@code savedAt < ? OR (savedAt = ? AND documentId < ?) OR (savedAt = ? AND documentId = ? AND applicationId < ?)}.
 * {@code savedAt} is the version row's {@code versionDate} as stored, a wall-clock time (Oracle {@code DATE}, whole
 * seconds, compared through {@code CAST(? AS DATE)}; PostgreSQL {@code timestamp}, through
 * {@code CAST(? AS TIMESTAMP)} of its text), never converted through the JVM's zone ({@link #bindDate}).
 *
 * <p><b>No permission filter.</b> Every row is returned; the caller decides which rows its user may read
 * ({@code AccessPolicy}) and counts the others. No write of any kind (P4-10: the RPC field-data path's orphan sweep is
 * not here). Every value is a bind parameter ({@code setLong} for keys, as {@code AccessPolicy}).
 */
public final class ReferencingDocumentsQuery {

	/** The object whose references are listed. */
	public enum Target { GEOMETRY, FIELD_DATA }

	/** The {@code applicationId} of a MathModel row. */
	public static final long NO_APPLICATION = 0;

	/** A row's place in the order; the cursor holds the last returned row's. */
	public record Position(LocalDateTime savedAt, long documentId, long applicationId) {
		public Position {
			Objects.requireNonNull(savedAt, "savedAt");
		}
	}

	/**
	 * One referencing (document version, application).
	 *
	 * @param bioModel        true for a BioModel version, false for a MathModel version
	 * @param applicationName the application's name; null for a MathModel
	 */
	public record Row(Position position, boolean bioModel, String name, String ownerName, String applicationName) {
		public KeyValue documentKey() {
			return new KeyValue(BigDecimal.valueOf(position.documentId()));
		}
	}

	private static final BioModelTable bm = BioModelTable.table;
	private static final MathModelTable mm = MathModelTable.table;
	private static final BioModelSimContextLinkTable bmsc = BioModelSimContextLinkTable.table;
	private static final SimContextTable sc = SimContextTable.table;
	private static final MathDescTable math = MathDescTable.table;
	private static final GeometryTable geom = GeometryTable.table;
	private static final UserTable users = UserTable.table;
	private static final ExternalDataTable extData = ExternalDataTable.table;
	private static final MathDescExternalDataLinkTable mathExtData = MathDescExternalDataLinkTable.table;

	private static final String BRANCH_REF = VersionTable.versionBranchPointRef_ColumnName;

	private ReferencingDocumentsQuery() {
	}

	// ------------------------------------------------------------------ SQL

	/**
	 * The page query: rows of {@code target} strictly after {@code after} (all rows when false), newest first, at most
	 * the last bind's count. Binds: the object key; with {@code after}, the position's six values; the row count.
	 */
	static String pageSql(DatabaseSyntax syntax, Target target, boolean after) {
		String id = "id";
		String family;
		String bioModelLink;
		String mathModelLink;
		if (target == Target.GEOMETRY) {
			// T and its branch descendants
			family = "SELECT " + geom.id.getUnqualifiedColName() + " FROM " + geom.getTableName()
					+ " WHERE " + geom.id.getUnqualifiedColName() + " = ?"
					+ " UNION ALL SELECT c." + geom.id.getUnqualifiedColName() + " FROM " + geom.getTableName() + " c, fam"
					+ " WHERE c." + BRANCH_REF + " = fam." + id;
			bioModelLink = "a." + sc.geometryRef.getUnqualifiedColName();
			mathModelLink = "d." + math.geometryRef.getUnqualifiedColName();
		} else {
			// the math descriptions that link the field data, and their branch descendants
			family = "SELECT " + mathExtData.mathDescRef.getUnqualifiedColName() + " FROM " + mathExtData.getTableName()
					+ " WHERE " + mathExtData.extDataRef.getUnqualifiedColName() + " = ?"
					+ " UNION ALL SELECT c." + math.id.getUnqualifiedColName() + " FROM " + math.getTableName() + " c, fam"
					+ " WHERE c." + BRANCH_REF + " = fam." + id;
			bioModelLink = "a." + sc.mathRef.getUnqualifiedColName();
			mathModelLink = "m." + mm.mathRef.getUnqualifiedColName();
		}
		String with = (syntax == DatabaseSyntax.POSTGRES ? "WITH RECURSIVE" : "WITH") + " fam (" + id + ") AS (" + family + ")";
		String bioModels = "SELECT 1 AS kind, b." + bm.id.getUnqualifiedColName() + " AS docid"
				+ ", b." + bm.name.getUnqualifiedColName() + " AS docname"
				+ ", u." + users.userid.getUnqualifiedColName() + " AS ownername"
				+ ", b." + bm.versionDate.getUnqualifiedColName() + " AS savedat"
				+ ", a." + sc.id.getUnqualifiedColName() + " AS appid"
				+ ", a." + sc.name.getUnqualifiedColName() + " AS appname"
				+ " FROM " + bm.getTableName() + " b"
				+ " JOIN " + users.getTableName() + " u ON u." + users.id.getUnqualifiedColName() + " = b." + bm.ownerRef.getUnqualifiedColName()
				+ " JOIN " + bmsc.getTableName() + " l ON l." + bmsc.bioModelRef.getUnqualifiedColName() + " = b." + bm.id.getUnqualifiedColName()
				+ " JOIN " + sc.getTableName() + " a ON a." + sc.id.getUnqualifiedColName() + " = l." + bmsc.simContextRef.getUnqualifiedColName()
				+ " WHERE " + bioModelLink + " IN (SELECT " + id + " FROM fam)";
		String mathModelJoin = target == Target.GEOMETRY
				? " JOIN " + math.getTableName() + " d ON d." + math.id.getUnqualifiedColName() + " = m." + mm.mathRef.getUnqualifiedColName()
				: "";
		String mathModels = "SELECT 2 AS kind, m." + mm.id.getUnqualifiedColName() + " AS docid"
				+ ", m." + mm.name.getUnqualifiedColName() + " AS docname"
				+ ", u." + users.userid.getUnqualifiedColName() + " AS ownername"
				+ ", m." + mm.versionDate.getUnqualifiedColName() + " AS savedat"
				+ ", " + NO_APPLICATION + " AS appid"
				+ ", CAST(NULL AS VARCHAR(255)) AS appname"
				+ " FROM " + mm.getTableName() + " m"
				+ " JOIN " + users.getTableName() + " u ON u." + users.id.getUnqualifiedColName() + " = m." + mm.ownerRef.getUnqualifiedColName()
				+ mathModelJoin
				+ " WHERE " + mathModelLink + " IN (SELECT " + id + " FROM fam)";
		String date = syntax == DatabaseSyntax.ORACLE ? "CAST(? AS DATE)" : "CAST(? AS TIMESTAMP)";
		String keyset = after
				? " WHERE (r.savedat < " + date
				+ " OR (r.savedat = " + date + " AND r.docid < ?)"
				+ " OR (r.savedat = " + date + " AND r.docid = ? AND r.appid < ?))"
				: "";
		return with + " SELECT r.kind, r.docid, r.docname, r.ownername, r.savedat, r.appid, r.appname FROM ("
				+ bioModels + " UNION ALL " + mathModels + ") r"
				+ keyset
				+ " ORDER BY r.savedat DESC, r.docid DESC, r.appid DESC"
				+ " FETCH FIRST ? ROWS ONLY";
	}

	/** Whether anything still refers to the object directly: what the walk records as a dependant of it. */
	static String dependantsSql(Target target) {
		if (target == Target.GEOMETRY) {
			return "SELECT 1 FROM " + geom.getTableName() + " WHERE " + BRANCH_REF + " = ?"
					+ " UNION ALL SELECT 1 FROM " + math.getTableName() + " WHERE " + math.geometryRef.getUnqualifiedColName() + " = ?"
					+ " UNION ALL SELECT 1 FROM " + sc.getTableName() + " WHERE " + sc.geometryRef.getUnqualifiedColName() + " = ?";
		}
		return "SELECT 1 FROM " + mathExtData.getTableName() + " WHERE " + mathExtData.extDataRef.getUnqualifiedColName() + " = ?";
	}

	static String ownerSql(Target target) {
		if (target == Target.GEOMETRY) {
			return "SELECT " + geom.ownerRef.getUnqualifiedColName() + " FROM " + geom.getTableName()
					+ " WHERE " + geom.id.getUnqualifiedColName() + " = ?";
		}
		return "SELECT " + extData.ownerRef.getUnqualifiedColName() + " FROM " + extData.getTableName()
				+ " WHERE " + extData.id.getUnqualifiedColName() + " = ?";
	}

	// ------------------------------------------------------------------ reads

	/**
	 * One read of the page query.
	 *
	 * @param rows     the rows, in key order, each (document, application) once
	 * @param rawCount how many rows the database returned, duplicates included. A read that returned fewer than it
	 *                 asked for reached the end; {@code rows.size()} can be smaller than {@code rawCount} when
	 *                 {@code vc_biomodelsimcontext} links one application to one version twice (it has no unique
	 *                 constraint), so it never decides whether rows remain.
	 */
	public record Batch(List<Row> rows, int rawCount) {
	}

	/**
	 * Up to {@code maxRows} database rows that use the object, strictly after {@code after} (from the newest when null),
	 * in key order. A row repeated by a duplicated link row is returned once; a duplicate of {@code after}'s own row in
	 * a later read is excluded by the strict comparison. See {@link Batch#rawCount()} for the end of the rows.
	 *
	 * <p>Dates are read as {@link LocalDateTime} ({@code getObject}) and bound by {@link #bindDate}, never through
	 * {@code java.sql.Timestamp}, whose conversion through the JVM's zone moves a wall-clock time in a daylight-saving
	 * gap (pods run with {@code -Duser.timezone=America/New_York}) and would repeat or skip rows.
	 */
	public static Batch page(Connection con, DatabaseSyntax syntax, Target target, long objectKey, Position after,
							 int maxRows) throws SQLException {
		if (maxRows < 1) {
			throw new IllegalArgumentException("maxRows " + maxRows);
		}
		List<Row> rows = new ArrayList<>();
		int raw = 0;
		try (PreparedStatement ps = con.prepareStatement(pageSql(syntax, target, after != null))) {
			int i = 1;
			ps.setLong(i++, objectKey);
			if (after != null) {
				LocalDateTime at = after.savedAt();
				bindDate(ps, i++, at, syntax);
				bindDate(ps, i++, at, syntax);
				ps.setLong(i++, after.documentId());
				bindDate(ps, i++, at, syntax);
				ps.setLong(i++, after.documentId());
				ps.setLong(i++, after.applicationId());
			}
			ps.setInt(i, maxRows);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					raw++;
					Position p = new Position(rs.getObject("savedat", LocalDateTime.class), rs.getLong("docid"), rs.getLong("appid"));
					if (!rows.isEmpty() && rows.get(rows.size() - 1).position().equals(p)) {
						continue; // the same (document, application) linked twice
					}
					rows.add(new Row(p, rs.getInt("kind") == 1, rs.getString("docname"), rs.getString("ownername"),
							rs.getString("appname")));
				}
			}
		}
		return new Batch(rows, raw);
	}

	/**
	 * Binds a wall-clock time exactly. Oracle: {@code setObject} of the {@link LocalDateTime}. PostgreSQL: its text,
	 * cast to {@code timestamp} in the SQL, because pgjdbc sends a {@code LocalDateTime} with an offset taken from the
	 * JVM's zone (42.6 {@code TimestampUtils.toString(LocalDateTime)} uses {@code atZone}), which moves a time in a
	 * daylight-saving gap by an hour. The SQL casts the placeholder: {@code CAST(? AS DATE)} on Oracle,
	 * {@code CAST(? AS TIMESTAMP)} on PostgreSQL. Also used by the v2 job query ({@code SimulationJobQueryDbDriver}).
	 */
	public static void bindDate(PreparedStatement ps, int index, LocalDateTime value, DatabaseSyntax syntax) throws SQLException {
		if (syntax == DatabaseSyntax.POSTGRES) {
			ps.setString(index, value.format(PG_TIMESTAMP));
		} else {
			ps.setObject(index, value);
		}
	}

	private static final java.time.format.DateTimeFormatter PG_TIMESTAMP =
			java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSSSSS");

	/**
	 * Whether anything refers to the object directly. For a geometry: a geometry branched from it, a math description
	 * or an application that uses it. For field data: a math description that links it.
	 */
	public static boolean hasDependants(Connection con, Target target, long objectKey) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(dependantsSql(target))) {
			int binds = target == Target.GEOMETRY ? 3 : 1;
			for (int i = 1; i <= binds; i++) {
				ps.setLong(i, objectKey);
			}
			ps.setMaxRows(1);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
	}

	/** The key of the object's owner, or null if there is no such object. */
	public static KeyValue ownerOf(Connection con, Target target, long objectKey) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(ownerSql(target))) {
			ps.setLong(1, objectKey);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? new KeyValue(rs.getBigDecimal(1)) : null;
			}
		}
	}
}
