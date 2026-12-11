package cbit.vcell.modeldb;

import cbit.sql.Field;
import cbit.sql.Field.SQLDataType;
import cbit.sql.Table;

import java.util.List;

/**
 * Table definition for {@code vc_exportjob}: one row per {@code /api/v2} export job
 * (docs/api-v2-exports-postprocessing-design.md §4.4, EX-3). rest-data inserts the row when it accepts an export and
 * the export pod updates it as the export runs; the export-status read ({@code GET /api/v2/data/exports/{id}}) and the
 * download read it.
 *
 * <p>An operational table in the database shared by dev, stage and prod, so it follows the "Shared database" rules of
 * docs/database-design-patterns.md: it is new (additive), each of its three foreign keys cascades, and each is indexed
 * ({@link #getCreateIndexSQL}), so a delete prod makes in {@code vc_userinfo} or {@code vc_simulation} is never refused
 * by, and never scans or locks, this table. Sites keep their rows apart by {@code serverID}, as {@code vc_eventlog} does.
 *
 * <p><b>Ids</b> are not from {@code newSeq}: they are 63-bit positive {@code SecureRandom} values (EX-4), so the id is
 * also the output's file name and never collides across sites; a primary-key collision is retried by the writer.
 *
 * <p><b>The idempotency key is never NULL.</b> On Oracle a composite unique key treats two rows with the same non-null
 * columns and a NULL in the rest as duplicates, so {@code UNIQUE (ownerRef, serverID, idempotencyKey)} with a nullable
 * key would refuse a caller's second export sent without one (PostgreSQL would accept it: its NULLs are distinct). A
 * request without an {@code Idempotency-Key} header, and a key whose 24 h have passed, are stored as
 * {@link #noKey(long)}: text with a space, which no client key may contain ({@link #isValidClientKey}), and unique per
 * row. The same text is portable to both databases.
 */
public class ExportJobTable extends Table {
	private static final String TABLE_NAME = "vc_exportjob";

	/** the site that accepted the export, as {@code vc_simulationjob.serverID} */
	public final Field serverID       = new Field("serverID",       SQLDataType.varchar2_20,   "NOT NULL");
	/** the user who requested the export: the only reader of the row and the file (EX-7) */
	public final Field ownerRef       = new Field("ownerRef",       SQLDataType.integer,       "NOT NULL " + UserTable.REF_TYPE + " ON DELETE CASCADE");
	/** the simulation the request named (for a table export, its first simulation) */
	public final Field simRef         = new Field("simRef",         SQLDataType.integer,       "NOT NULL " + SimulationTable.REF_TYPE + " ON DELETE CASCADE");
	/** the simulation whose results are read: {@link #simRef}, or the parent it reuses results from (run control §2.9) */
	public final Field dataSimRef     = new Field("dataSimRef",     SQLDataType.integer,       "NOT NULL " + SimulationTable.REF_TYPE + " ON DELETE CASCADE");
	public final Field jobIndex       = new Field("jobIndex",       SQLDataType.integer,       "NOT NULL");
	/** the path segment of the format: {@code csv}, ..., {@code vtk-unstructured}, {@code n5} */
	public final Field format         = new Field("format",         SQLDataType.varchar2_20,   "NOT NULL");
	/** the {@code ExportJobState} wire value: {@code assembling}, {@code started}, {@code progress}, {@code completed}, {@code failed} */
	public final Field state          = new Field("state",          SQLDataType.varchar2_20,   "NOT NULL");
	/** 0..1, or NULL before the first progress */
	public final Field progress       = new Field("progress",       SQLDataType.number_as_real, "");
	/** the output's name once completed: the file in the v2 export directory, or for N5 the container's name */
	public final Field fileName       = new Field("fileName",       SQLDataType.varchar2_255,  "");
	public final Field fileBytes      = new Field("fileBytes",      SQLDataType.integer,       "");
	/** the failure text, for a failed job, stored ASCII-encoded ({@link AsciiStoredText#encodeText}); at most
	 *  {@link #PROBLEM_MAX_BYTES} characters of that encoding, cut by the writer on whole characters */
	public final Field problem        = new Field("problem",        SQLDataType.varchar2_1024, "");
	/** the request body as JSON in its stored, pure-ASCII form ({@link AsciiStoredText#json}; up to about 3 times the
	 *  body's UTF-8 size), so the download can re-check every simulation it read */
	public final Field request        = new Field("request",        SQLDataType.clob_text,     "NOT NULL");
	/** SHA-256 of the stored (escaped) request, lower-case hex: an idempotent retry must send the same body */
	public final Field requestHash    = new Field("requestHash",    SQLDataType.varchar2_64,   "NOT NULL");
	/** the client's {@code Idempotency-Key}, or {@link #noKey(long)} */
	public final Field idempotencyKey = new Field("idempotencyKey", SQLDataType.varchar2_255,  "NOT NULL");
	/** the database clock at insert */
	public final Field createDate     = new Field("createDate",     SQLDataType.date,          "NOT NULL");
	/** the database clock at the last change */
	public final Field updateDate     = new Field("updateDate",     SQLDataType.date,          "NOT NULL");
	/** when the output is (or was) removed: completion + the retention (EX-9); NULL until completed */
	public final Field expireDate     = new Field("expireDate",     SQLDataType.date,          "");

	/** Maximum length of {@link #problem}: characters of its ASCII encoding, so also bytes in any database encoding. */
	public static final int PROBLEM_MAX_BYTES = 1024;
	/** Maximum length of {@link #fileName}. Names are generated by the server and ASCII (the writer refuses others). */
	public static final int FILE_NAME_MAX_BYTES = 255;
	/** Maximum length of a client's {@code Idempotency-Key}: {@link #idempotencyKey} holds it with room to spare. */
	public static final int CLIENT_KEY_MAX_LENGTH = 200;

	private final Field[] fields = {
			serverID, ownerRef, simRef, dataSimRef, jobIndex, format, state, progress, fileName, fileBytes,
			problem, request, requestHash, idempotencyKey, createDate, updateDate, expireDate
	};

	public static final ExportJobTable table = new ExportJobTable();

	private ExportJobTable() {
		super(TABLE_NAME);
		addFields(fields);
	}

	/**
	 * The stored key of a row created without an {@code Idempotency-Key}, or whose key has been released after 24 h:
	 * unique per row, and never equal to a client key, because it contains a space.
	 */
	public static String noKey(long exportJobId) {
		return "none " + exportJobId;
	}

	/**
	 * A client key is 1 to {@value #CLIENT_KEY_MAX_LENGTH} visible ASCII characters (0x21-0x7E): no space, so it can
	 * never equal {@link #noKey(long)}; ASCII, so its length in bytes is its length in characters on both databases.
	 */
	public static boolean isValidClientKey(String key) {
		if (key == null || key.isEmpty() || key.length() > CLIENT_KEY_MAX_LENGTH) {
			return false;
		}
		for (int i = 0; i < key.length(); i++) {
			char c = key.charAt(i);
			if (c < 0x21 || c > 0x7E) {
				return false;
			}
		}
		return true;
	}

	/**
	 * The indexes this table needs, as {@code CREATE INDEX} statements valid on Oracle and PostgreSQL:
	 * <ul>
	 *   <li>{@code exportjob_owner_key} UNIQUE {@code (ownerRef, serverID, idempotencyKey)}: the idempotency rule (EX-5),
	 *   the count of a user's active exports, and the index of the {@code ownerRef} foreign key (its leading column);</li>
	 *   <li>{@code exportjob_simref}, {@code exportjob_datasimref}: the other two foreign keys;</li>
	 *   <li>{@code exportjob_site_created (serverID, createDate)}: the row cleanup, which deletes only its own site's rows.</li>
	 * </ul>
	 */
	public List<String> getCreateIndexSQL() {
		return List.of(
				"CREATE UNIQUE INDEX exportjob_owner_key ON " + TABLE_NAME + "(" + ownerRef.getUnqualifiedColName() + "," + serverID.getUnqualifiedColName() + "," + idempotencyKey.getUnqualifiedColName() + ")",
				"CREATE INDEX exportjob_simref ON " + TABLE_NAME + "(" + simRef.getUnqualifiedColName() + ")",
				"CREATE INDEX exportjob_datasimref ON " + TABLE_NAME + "(" + dataSimRef.getUnqualifiedColName() + ")",
				"CREATE INDEX exportjob_site_created ON " + TABLE_NAME + "(" + serverID.getUnqualifiedColName() + "," + createDate.getUnqualifiedColName() + ")");
	}
}
