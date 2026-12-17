package cbit.vcell.modeldb;

import org.vcell.db.DatabaseSyntax;

import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * SQL for {@code vc_exportjob} (docs/api-v2-exports-postprocessing-design.md §4.4). Every value is a bind parameter;
 * keys are bound with {@code setLong} (PostgreSQL compares a {@code bigint} column with a {@code numeric} parameter by
 * casting the column, which uses no index). The caller owns the connection and the transaction.
 *
 * <p>Dates are wall-clock times: written as the database's {@code current_timestamp} or bound as {@link LocalDateTime}
 * through {@link ReferencingDocumentsQuery#bindDate}, and read with {@code getObject(..., LocalDateTime.class)}, never
 * through {@code java.sql.Timestamp} ("Cross-database SQL patterns"). The request is a CLOB ({@code text} on
 * PostgreSQL), written with {@code setCharacterStream}, which both drivers accept at any length.
 *
 * <p>State changes are guarded in the WHERE clause ("Conditional UPDATE"): a {@code completed} or {@code failed} row
 * is final, so a late progress event never moves a finished job back. Covered by {@code ExportJobSqlTest} on both
 * databases.
 */
public class ExportJobDbDriver {

	private static final ExportJobTable t = ExportJobTable.table;

	private static final String ACTIVE_STATES = "('" + ExportJobRecord.State.ASSEMBLING.dbValue + "','"
			+ ExportJobRecord.State.STARTED.dbValue + "','" + ExportJobRecord.State.PROGRESS.dbValue + "')";
	private static final String FINAL_STATES = "('" + ExportJobRecord.State.COMPLETED.dbValue + "','"
			+ ExportJobRecord.State.FAILED.dbValue + "')";

	private final DatabaseSyntax dbSyntax;

	public ExportJobDbDriver(DatabaseSyntax dbSyntax) {
		this.dbSyntax = Objects.requireNonNull(dbSyntax, "dbSyntax");
	}

	private static String col(cbit.sql.Field f) {
		return f.getUnqualifiedColName();
	}

	private static final String SELECT_COLUMNS = String.join(",",
			col(t.id), col(t.serverID), col(t.ownerRef), col(t.simRef), col(t.dataSimRef), col(t.jobIndex), col(t.format),
			col(t.state), col(t.progress), col(t.fileName), col(t.fileBytes), col(t.problem), col(t.request),
			col(t.requestHash), col(t.idempotencyKey), col(t.createDate), col(t.updateDate), col(t.expireDate));

	/**
	 * Inserts a new job in state {@code assembling}, with {@code createDate} and {@code updateDate} the database clock.
	 * The row's own {@code state}, dates, progress and output fields are ignored.
	 *
	 * @throws SQLException a unique-key violation (the id, or the owner's key: the caller tells them apart), or a
	 *                      foreign-key violation (the user or a simulation deleted meanwhile, "Shared database" rule 5)
	 */
	public void insert(Connection con, ExportJobRecord row) throws SQLException {
		checkBytes(row.serverID(), 20, "serverID");
		checkBytes(row.format(), 20, "format");
		checkBytes(row.idempotencyKey(), 255, "idempotencyKey");
		checkBytes(row.requestHash(), 64, "requestHash");
		if (!AsciiStoredText.isAscii(row.request())) {
			// prod's character set is WE8MSWIN1252: non-ASCII would be lost (docs/database-design-patterns.md)
			throw new IllegalArgumentException("request must be stored as ASCII (AsciiStoredText.json)");
		}
		String sql = "INSERT INTO " + t.getTableName() + " ("
				+ String.join(",", col(t.id), col(t.serverID), col(t.ownerRef), col(t.simRef), col(t.dataSimRef),
				col(t.jobIndex), col(t.format), col(t.state), col(t.request), col(t.requestHash), col(t.idempotencyKey),
				col(t.createDate), col(t.updateDate))
				+ ") VALUES (?,?,?,?,?,?,?,?,?,?,?,current_timestamp,current_timestamp)";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, row.id());
			ps.setString(2, row.serverID());
			ps.setLong(3, row.ownerKey());
			ps.setLong(4, row.simKey());
			ps.setLong(5, row.dataSimKey());
			ps.setInt(6, row.jobIndex());
			ps.setString(7, row.format());
			ps.setString(8, ExportJobRecord.State.ASSEMBLING.dbValue);
			ps.setCharacterStream(9, new StringReader(row.request()), row.request().length());
			ps.setString(10, row.requestHash());
			ps.setString(11, row.idempotencyKey());
			ps.executeUpdate();
		}
	}

	/** The job of site {@code serverID} with this id, or null. */
	public ExportJobRecord get(Connection con, long id, String serverID) throws SQLException {
		String sql = "SELECT " + SELECT_COLUMNS + " FROM " + t.getTableName()
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.serverID) + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, id);
			ps.setString(2, serverID);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? read(rs) : null;
			}
		}
	}

	/** Whether any row, of any site, has this id (a new id must be unique across sites: it names the output). */
	public boolean idExists(Connection con, long id) throws SQLException {
		String sql = "SELECT " + col(t.id) + " FROM " + t.getTableName() + " WHERE " + col(t.id) + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, id);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
	}

	/** The owner's job of site {@code serverID} stored under this idempotency key, or null. */
	public ExportJobRecord getByKey(Connection con, long ownerKey, String serverID, String idempotencyKey) throws SQLException {
		String sql = "SELECT " + SELECT_COLUMNS + " FROM " + t.getTableName()
				+ " WHERE " + col(t.ownerRef) + " = ? AND " + col(t.serverID) + " = ? AND " + col(t.idempotencyKey) + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, ownerKey);
			ps.setString(2, serverID);
			ps.setString(3, idempotencyKey);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? read(rs) : null;
			}
		}
	}

	/**
	 * Releases a client key whose 24 h have passed: the row keeps its job and gets {@link ExportJobTable#noKey}, so the
	 * key can name a new job. Guarded on the key, so two releases of one key change one row once.
	 *
	 * @return true if the row still had the key
	 */
	public boolean releaseKey(Connection con, long id, String idempotencyKey) throws SQLException {
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.idempotencyKey) + " = ?"
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.idempotencyKey) + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, ExportJobTable.noKey(id));
			ps.setLong(2, id);
			ps.setString(3, idempotencyKey);
			return ps.executeUpdate() == 1;
		}
	}

	/**
	 * The owner's active jobs ({@code assembling}, {@code started}, {@code progress}) of site {@code serverID} changed
	 * at or after {@code updatedSince}: a job whose export pod went away without finishing it stops counting once it
	 * has not changed for a while, so it cannot hold one of the user's slots for ever.
	 */
	public int countActive(Connection con, long ownerKey, String serverID, LocalDateTime updatedSince) throws SQLException {
		String sql = "SELECT COUNT(*) FROM " + t.getTableName()
				+ " WHERE " + col(t.ownerRef) + " = ? AND " + col(t.serverID) + " = ?"
				+ " AND " + col(t.state) + " IN " + ACTIVE_STATES
				+ " AND " + col(t.updateDate) + " >= " + dateParam();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, ownerKey);
			ps.setString(2, serverID);
			ReferencingDocumentsQuery.bindDate(ps, 3, updatedSince, dbSyntax);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getInt(1);
			}
		}
	}

	/**
	 * Claims an {@code assembling} job for the export pod that will run it: moves it to {@code started} only if it is
	 * still {@code assembling} (a conditional update), so of two deliveries of one request only one runs it, and a job
	 * failed meanwhile (its request could not be queued in time) is never run.
	 *
	 * @return true if this call moved the job
	 */
	public boolean claim(Connection con, long id) throws SQLException {
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.state) + " = ?, "
				+ col(t.updateDate) + " = current_timestamp"
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.state) + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, ExportJobRecord.State.STARTED.dbValue);
			ps.setLong(2, id);
			ps.setString(3, ExportJobRecord.State.ASSEMBLING.dbValue);
			return ps.executeUpdate() == 1;
		}
	}

	/**
	 * Moves a job that is not final to {@code state} ({@code started} or {@code progress}) with its progress (null keeps
	 * it), and stamps {@code updateDate}.
	 *
	 * @return false if the job does not exist or is already final
	 */
	public boolean updateProgress(Connection con, long id, ExportJobRecord.State state, Double progress) throws SQLException {
		if (state.isFinal() || state == ExportJobRecord.State.UNKNOWN) {
			throw new IllegalArgumentException("not a progress state: " + state);
		}
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.state) + " = ?, "
				+ col(t.progress) + " = COALESCE(?, " + col(t.progress) + "), "
				+ col(t.updateDate) + " = current_timestamp"
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.state) + " NOT IN " + FINAL_STATES;
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, state.dbValue);
			if (progress == null) {
				ps.setNull(2, Types.DOUBLE);
			} else {
				ps.setDouble(2, progress);
			}
			ps.setLong(3, id);
			return ps.executeUpdate() == 1;
		}
	}

	/**
	 * Completes a job that is not final: progress 1, its output, and when the output is removed.
	 *
	 * @return false if the job does not exist or is already final
	 */
	public boolean complete(Connection con, long id, String fileName, long fileBytes, LocalDateTime expireDate) throws SQLException {
		checkBytes(fileName, ExportJobTable.FILE_NAME_MAX_BYTES, "fileName");
		if (fileName != null && !AsciiStoredText.isAscii(fileName)) {
			// names are generated by the export pod (<id>.<ext>, an N5 container's random hex key; design EX-8): ASCII,
			// so they survive prod's WE8MSWIN1252 and match exactly when looked up
			throw new IllegalArgumentException("fileName must be ASCII");
		}
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.state) + " = ?, " + col(t.progress) + " = 1, "
				+ col(t.fileName) + " = ?, " + col(t.fileBytes) + " = ?, " + col(t.expireDate) + " = " + dateParam() + ", "
				+ col(t.problem) + " = NULL, " + col(t.updateDate) + " = current_timestamp"
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.state) + " NOT IN " + FINAL_STATES;
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, ExportJobRecord.State.COMPLETED.dbValue);
			ps.setString(2, fileName);
			ps.setLong(3, fileBytes);
			ReferencingDocumentsQuery.bindDate(ps, 4, expireDate, dbSyntax);
			ps.setLong(5, id);
			return ps.executeUpdate() == 1;
		}
	}

	/**
	 * Fails a job that is not final. The problem text is stored ASCII-encoded ({@link AsciiStoredText#encodeText}; prod's
	 * character set is WE8MSWIN1252) and cut to {@link ExportJobTable#PROBLEM_MAX_BYTES} characters of that encoding,
	 * never inside an escape or a surrogate pair; reads decode it.
	 *
	 * @return false if the job does not exist or is already final
	 */
	public boolean fail(Connection con, long id, String problem) throws SQLException {
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.state) + " = ?, " + col(t.problem) + " = ?, "
				+ col(t.updateDate) + " = current_timestamp"
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.state) + " NOT IN " + FINAL_STATES;
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, ExportJobRecord.State.FAILED.dbValue);
			ps.setString(2, AsciiStoredText.truncateEncoded(AsciiStoredText.encodeText(problem == null ? "" : problem),
					ExportJobTable.PROBLEM_MAX_BYTES));
			ps.setLong(3, id);
			return ps.executeUpdate() == 1;
		}
	}

	/**
	 * Fails a job only while it is still {@code assembling}: rest-data's publish timed out, but the export pod may have
	 * the message and have claimed the job meanwhile, and then it is the pod's.
	 *
	 * @return true if this call failed the job
	 */
	public boolean failIfUnclaimed(Connection con, long id, String problem) throws SQLException {
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.state) + " = ?, " + col(t.problem) + " = ?, "
				+ col(t.updateDate) + " = current_timestamp"
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.state) + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, ExportJobRecord.State.FAILED.dbValue);
			ps.setString(2, AsciiStoredText.truncateEncoded(AsciiStoredText.encodeText(problem == null ? "" : problem),
					ExportJobTable.PROBLEM_MAX_BYTES));
			ps.setLong(3, id);
			ps.setString(4, ExportJobRecord.State.ASSEMBLING.dbValue);
			return ps.executeUpdate() == 1;
		}
	}

	/**
	 * Fails this site's jobs that are not final and have not changed since {@code updatedBefore}: their export pod went
	 * away (a restart, a crash), their message was lost, or a final update was lost. Never another site's.
	 *
	 * @return how many jobs it failed
	 */
	public int failStale(Connection con, String serverID, LocalDateTime updatedBefore, String problem) throws SQLException {
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.state) + " = ?, " + col(t.problem) + " = ?, "
				+ col(t.updateDate) + " = current_timestamp"
				+ " WHERE " + col(t.serverID) + " = ? AND " + col(t.state) + " IN " + ACTIVE_STATES
				+ " AND " + col(t.updateDate) + " < " + dateParam();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, ExportJobRecord.State.FAILED.dbValue);
			ps.setString(2, AsciiStoredText.truncateEncoded(AsciiStoredText.encodeText(problem == null ? "" : problem),
					ExportJobTable.PROBLEM_MAX_BYTES));
			ps.setString(3, serverID);
			ReferencingDocumentsQuery.bindDate(ps, 4, updatedBefore, dbSyntax);
			return ps.executeUpdate();
		}
	}

	/**
	 * Records that a completed job's output was removed: clears {@code fileName}, keeps {@code expireDate} (so the
	 * download answers {@code 410}). Guarded on the state and the file name, so it never touches another output.
	 *
	 * @return false if the job is not completed with that file name
	 */
	public boolean markFileRemoved(Connection con, long id, String fileName) throws SQLException {
		String sql = "UPDATE " + t.getTableName() + " SET " + col(t.fileName) + " = NULL, " + col(t.updateDate) + " = current_timestamp"
				+ " WHERE " + col(t.id) + " = ? AND " + col(t.state) + " = ? AND " + col(t.fileName) + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, id);
			ps.setString(2, ExportJobRecord.State.COMPLETED.dbValue);
			ps.setString(3, fileName);
			return ps.executeUpdate() == 1;
		}
	}

	/**
	 * Up to {@code limit} completed jobs of site {@code serverID} whose output expired before {@code now} and still has
	 * a file name, other than those of format {@code skipFormat}, oldest expiry first: what the retention sweep removes
	 * next (design §4.5). Read-only; the sweep records each removal with {@link #markFileRemoved}, so the next call
	 * reaches the following rows. {@code skipFormat} is N5's: an N5 container is not in the v2 directory, and §4.7 gives
	 * it no retention. Only this site's rows, as {@link #failStale}. A row deleted before its file (a cascade from a
	 * deleted user or simulation, or the 90-day row cleanup) is not listed, and its directory is left: the sweep never
	 * removes a directory without a row (the directory is shared by every site).
	 */
	public List<ExportJobRecord> getExpired(Connection con, String serverID, String skipFormat, LocalDateTime now, int limit)
			throws SQLException {
		Objects.requireNonNull(skipFormat, "skipFormat");
		if (limit < 1) {
			throw new IllegalArgumentException("limit " + limit);
		}
		String sql = "SELECT " + SELECT_COLUMNS + " FROM " + t.getTableName()
				+ " WHERE " + col(t.serverID) + " = ? AND " + col(t.state) + " = ? AND " + col(t.fileName) + " IS NOT NULL"
				+ " AND " + col(t.format) + " <> ? AND " + col(t.expireDate) + " < " + dateParam()
				+ " ORDER BY " + col(t.expireDate) + ", " + col(t.id) + " FETCH FIRST ? ROWS ONLY";
		List<ExportJobRecord> rows = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, serverID);
			ps.setString(2, ExportJobRecord.State.COMPLETED.dbValue);
			ps.setString(3, skipFormat);
			ReferencingDocumentsQuery.bindDate(ps, 4, now, dbSyntax);
			ps.setInt(5, limit);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					rows.add(read(rs));
				}
			}
		}
		return rows;
	}

	/**
	 * Deletes up to {@code batchSize} rows of site {@code serverID} created before {@code cutoff} (EX-9: rows are kept
	 * 90 days). Only this site's rows: dev's cleanup never deletes prod's. On Oracle the batch is limited by
	 * {@code ROWNUM}, as {@code EventLogDbDriver.deleteEventsBefore} does.
	 *
	 * @return the number of rows deleted
	 */
	public int deleteCreatedBefore(Connection con, String serverID, LocalDateTime cutoff, int batchSize) throws SQLException {
		String where = col(t.serverID) + " = ? AND " + col(t.createDate) + " < " + dateParam();
		String sql = dbSyntax == DatabaseSyntax.ORACLE
				? "DELETE FROM " + t.getTableName() + " WHERE " + where + " AND ROWNUM <= ?"
				: "DELETE FROM " + t.getTableName() + " WHERE " + col(t.id) + " IN (SELECT " + col(t.id) + " FROM "
				+ t.getTableName() + " WHERE " + where + " LIMIT ?)";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, serverID);
			ReferencingDocumentsQuery.bindDate(ps, 2, cutoff, dbSyntax);
			ps.setInt(3, batchSize);
			return ps.executeUpdate();
		}
	}

	/** The database clock as a wall-clock time of the session's zone (the JVM's), as the date columns hold it. */
	public LocalDateTime databaseNow(Connection con) throws SQLException {
		String sql = dbSyntax == DatabaseSyntax.ORACLE ? "SELECT LOCALTIMESTAMP FROM dual" : "SELECT LOCALTIMESTAMP";
		try (PreparedStatement ps = con.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
			rs.next();
			return rs.getObject(1, LocalDateTime.class);
		}
	}

	private String dateParam() {
		return dbSyntax == DatabaseSyntax.ORACLE ? "CAST(? AS DATE)" : "CAST(? AS TIMESTAMP)";
	}

	private static ExportJobRecord read(ResultSet rs) throws SQLException {
		BigDecimal progress = rs.getBigDecimal(col(t.progress));
		BigDecimal bytes = rs.getBigDecimal(col(t.fileBytes));
		return new ExportJobRecord(
				rs.getLong(col(t.id)),
				rs.getString(col(t.serverID)),
				rs.getLong(col(t.ownerRef)),
				rs.getLong(col(t.simRef)),
				rs.getLong(col(t.dataSimRef)),
				rs.getInt(col(t.jobIndex)),
				rs.getString(col(t.format)),
				ExportJobRecord.State.fromDatabase(rs.getString(col(t.state))),
				progress == null ? null : progress.doubleValue(),
				rs.getString(col(t.fileName)),
				bytes == null ? null : bytes.longValueExact(),
				AsciiStoredText.decodeText(rs.getString(col(t.problem))),
				rs.getString(col(t.request)),
				rs.getString(col(t.requestHash)),
				rs.getString(col(t.idempotencyKey)),
				rs.getObject(col(t.createDate), LocalDateTime.class),
				rs.getObject(col(t.updateDate), LocalDateTime.class),
				rs.getObject(col(t.expireDate), LocalDateTime.class));
	}

	private static void checkBytes(String value, int maxBytes, String what) {
		if (value != null && value.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
			throw new IllegalArgumentException(what + " is over " + maxBytes + " bytes");
		}
	}
}
