package cbit.vcell.messaging.db;

import cbit.vcell.modeldb.SimulationTable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * SQL for {@code vc_simrunrequest} (docs/sched-run-request-proposal.md §3.1, §3.4, §4). Every value is a bind
 * parameter. The caller owns the connection and the transaction.
 *
 * <p>Plain SQL that runs unchanged on Oracle and PostgreSQL; covered by {@code SimRunRequestSqlTest} on both.
 */
public class SimRunRequestDbDriver {
	private static final Logger lg = LogManager.getLogger(SimRunRequestDbDriver.class);

	private static final SimRunRequestTable reqTable = SimRunRequestTable.table;
	private static final SimulationTable simTable = SimulationTable.table;
	private static final SimulationJobTable jobTable = SimulationJobTable.table;

	/** The task id stored in {@code baseTaskID} when job 0 of the simulation has never had a task. */
	public static final int NO_TASK = -1;

	/**
	 * Records a PENDING request. In the caller's transaction, it reads the simulation's owner and, for a START,
	 * job 0's latest task id on any site ({@code baseTaskID}, proposal §3.4), then inserts the row.
	 *
	 * @param runID for STOP, the run to stop (required); for START, must be null
	 * @return the row as stored
	 * @throws ObjectNotFoundException if the simulation does not exist, or if it or the requester is deleted
	 *                                 between the lookup and the insert (the foreign key refuses the insert)
	 */
	public SimRunRequest insertSimRunRequest(Connection con, KeyValue key, KeyValue simKey, VCellServerID serverID,
											 SimRunRequest.Kind kind, KeyValue requesterKey, Integer runID)
			throws SQLException, ObjectNotFoundException {
		if (kind == null || kind == SimRunRequest.Kind.UNKNOWN) {
			throw new IllegalArgumentException("a request is a START or a STOP, not " + kind);
		}
		if (kind == SimRunRequest.Kind.STOP && runID == null) {
			throw new IllegalArgumentException("a STOP request needs the run to stop");
		}
		if (kind == SimRunRequest.Kind.START && runID != null) {
			throw new IllegalArgumentException("a START request has no run yet");
		}
		BigDecimal ownerKey = getSimulationOwner(con, simKey);
		if (ownerKey == null) {
			throw new ObjectNotFoundException("simulation " + simKey + " not found");
		}
		Integer baseTaskID = (kind == SimRunRequest.Kind.START) ? getLatestTaskIDOfJobZero(con, simKey) : null;

		String sql = "INSERT INTO " + reqTable.getTableName() + " " + reqTable.getSQLColumnList()
				+ " VALUES (?,?,?,?,?,?,?,?,?,NULL,NULL,current_timestamp,NULL)";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, toBigDecimal(key));
			ps.setBigDecimal(2, toBigDecimal(simKey));
			ps.setString(3, serverID.toString());
			ps.setString(4, kind.name());
			ps.setBigDecimal(5, ownerKey);
			ps.setBigDecimal(6, toBigDecimal(requesterKey));
			setNullableInt(ps, 7, baseTaskID);
			setNullableInt(ps, 8, runID);
			ps.setString(9, SimRunRequest.State.PENDING.name());
			ps.executeUpdate();
		} catch (SQLException e) {
			if (isForeignKeyViolation(e)) {
				// the simulation (or the requester) was deleted after the lookup: the ORA-02291 race of
				// "Shared database" rule 5, reported as not found
				throw new ObjectNotFoundException("simulation " + simKey + " or user " + requesterKey + " no longer exists", e);
			}
			throw e;
		}
		return getSimRunRequest(con, key);
	}

	/**
	 * Up to {@code limit} PENDING requests of site {@code serverID}, in id order (sched's poll, proposal §3.2).
	 */
	public List<SimRunRequest> getPendingSimRunRequests(Connection con, VCellServerID serverID, int limit) throws SQLException {
		if (limit <= 0) {
			throw new IllegalArgumentException("limit must be positive, was " + limit);
		}
		String sql = "SELECT * FROM " + reqTable.getTableName()
				+ " WHERE " + reqTable.serverID + " = ? AND " + reqTable.state + " = ?"
				+ " ORDER BY " + reqTable.id;
		List<SimRunRequest> requests = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setMaxRows(limit);
			ps.setString(1, serverID.toString());
			ps.setString(2, SimRunRequest.State.PENDING.name());
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next() && requests.size() < limit) {
					requests.add(reqTable.getSimRunRequest(rset));
				}
			}
		}
		return requests;
	}

	/**
	 * The PENDING requests of simulation {@code simKey} on any site, in id order (oldest first). vcell-rest reads these
	 * to refuse a second start, to cancel a pending start, and to report a pending request as the v1 status
	 * (proposal §3.8). Uses the {@code simRef} index.
	 */
	public List<SimRunRequest> getPendingSimRunRequestsOfSimulation(Connection con, KeyValue simKey) throws SQLException {
		String sql = "SELECT * FROM " + reqTable.getTableName()
				+ " WHERE " + reqTable.simRef + " = ? AND " + reqTable.state + " = ?"
				+ " ORDER BY " + reqTable.id;
		List<SimRunRequest> requests = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, toBigDecimal(simKey));
			ps.setString(2, SimRunRequest.State.PENDING.name());
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					requests.add(reqTable.getSimRunRequest(rset));
				}
			}
		}
		return requests;
	}

	/**
	 * The newest request of simulation {@code simKey} (highest id), on any site and in any state, or null if there is
	 * none. vcell-rest's v1 status reads it to report a START that sched rejected. Uses the {@code simRef} index.
	 */
	public SimRunRequest getNewestSimRunRequestOfSimulation(Connection con, KeyValue simKey) throws SQLException {
		String sql = "SELECT * FROM " + reqTable.getTableName()
				+ " WHERE " + reqTable.simRef + " = ?"
				+ " ORDER BY " + reqTable.id + " DESC";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setMaxRows(1);
			ps.setBigDecimal(1, toBigDecimal(simKey));
			try (ResultSet rset = ps.executeQuery()) {
				return rset.next() ? reqTable.getSimRunRequest(rset) : null;
			}
		}
	}

	/**
	 * The ACCEPTED START request of simulation {@code simKey} that made run {@code runID}, on any site, or null if there
	 * is none (the run was made without a request, by an RPC start, or its request was deleted). vcell-rest's v2 stop reads
	 * it to tell whether a run newer than the one named was made by a start it could not cancel; another request recorded
	 * since then does not hide it, as it would from {@link #getNewestSimRunRequestOfSimulation} (#2321). Uses the
	 * {@code simRef} index.
	 */
	public SimRunRequest getAcceptedStartOfRun(Connection con, KeyValue simKey, int runID) throws SQLException {
		String sql = "SELECT * FROM " + reqTable.getTableName()
				+ " WHERE " + reqTable.simRef + " = ? AND " + reqTable.kind + " = ? AND " + reqTable.state + " = ?"
				+ " AND " + reqTable.runID + " = ?"
				+ " ORDER BY " + reqTable.id + " DESC";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setMaxRows(1);
			ps.setBigDecimal(1, toBigDecimal(simKey));
			ps.setString(2, SimRunRequest.Kind.START.name());
			ps.setString(3, SimRunRequest.State.ACCEPTED.name());
			ps.setInt(4, runID);
			try (ResultSet rset = ps.executeQuery()) {
				return rset.next() ? reqTable.getSimRunRequest(rset) : null;
			}
		}
	}

	/** The request with id {@code key}, or null if there is none. */
	public SimRunRequest getSimRunRequest(Connection con, KeyValue key) throws SQLException {
		String sql = "SELECT * FROM " + reqTable.getTableName() + " WHERE " + reqTable.id + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, toBigDecimal(key));
			try (ResultSet rset = ps.executeQuery()) {
				return rset.next() ? reqTable.getSimRunRequest(rset) : null;
			}
		}
	}

	/**
	 * Records sched's decision, only while the request is still PENDING: {@code ... WHERE id = ? AND state = 'PENDING'}.
	 * A request is decided at most once; a second decision (or one for a missing row) changes nothing.
	 *
	 * <p>The result says whether the row now holds <em>this</em> decision. When the update changes no row, the row is
	 * read back: if it is already decided with the same state, problem and (when {@code runID} is given) runID, the
	 * call returns true. That makes a repeat of the same decision idempotent, in particular a retry after a lost
	 * commit reply, where the first attempt did write the row. The detail is not compared.
	 *
	 * @param state   ACCEPTED or REJECTED
	 * @param runID   the run (an accepted START's new run); null leaves the stored runID unchanged
	 * @param problem the problem slug for REJECTED, or null
	 * @param detail  human-readable reason, or null; truncated to fit the column
	 * @return true if the row is now decided as requested (by this call, or already by an identical one); false if the
	 *         row is missing or was decided differently
	 */
	public boolean completeSimRunRequest(Connection con, KeyValue key, SimRunRequest.State state, Integer runID,
										 String problem, String detail) throws SQLException {
		if (state == null || state == SimRunRequest.State.PENDING || state == SimRunRequest.State.UNKNOWN) {
			throw new IllegalArgumentException("a request is completed as ACCEPTED or REJECTED, not " + state);
		}
		if (problem != null && problem.getBytes(StandardCharsets.UTF_8).length > SimRunRequestTable.PROBLEM_MAX_BYTES) {
			throw new IllegalArgumentException("problem slug longer than " + SimRunRequestTable.PROBLEM_MAX_BYTES + " bytes: " + problem);
		}
		String sql = "UPDATE " + reqTable.getTableName()
				+ " SET " + reqTable.state + " = ?,"
				+ (runID != null ? " " + reqTable.runID + " = ?," : "")
				+ " " + reqTable.problem + " = ?,"
				+ " " + reqTable.detail + " = ?,"
				+ " " + reqTable.processDate + " = current_timestamp"
				+ " WHERE " + reqTable.id + " = ? AND " + reqTable.state + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			int i = 1;
			ps.setString(i++, state.name());
			if (runID != null) {
				ps.setLong(i++, runID);
			}
			setNullableString(ps, i++, problem);
			setNullableString(ps, i++, truncateUtf8(detail, SimRunRequestTable.DETAIL_MAX_BYTES));
			ps.setBigDecimal(i++, toBigDecimal(key));
			ps.setString(i, SimRunRequest.State.PENDING.name());
			if (ps.executeUpdate() == 1) {
				return true;
			}
		}
		SimRunRequest stored = getSimRunRequest(con, key);
		boolean sameDecision = stored != null
				&& stored.state() == state
				&& Objects.equals(stored.problem(), problem)
				&& (runID == null || runID.equals(stored.runID()));
		if (!sameDecision && lg.isDebugEnabled()) {
			lg.debug("run request " + key + " not completed as " + state + ": " + (stored == null ? "missing"
					: "already " + stored.state() + " (problem " + stored.problem() + ", run " + stored.runID() + ")"));
		}
		return sameDecision;
	}

	/**
	 * Deletes ACCEPTED and REJECTED requests decided before {@code processedBefore}. Never deletes a PENDING
	 * request: a start waiting for sched must survive a long sched outage (proposal §3.1).
	 *
	 * @return the number of rows deleted
	 */
	public int deleteFinishedSimRunRequests(Connection con, Instant processedBefore) throws SQLException {
		String sql = "DELETE FROM " + reqTable.getTableName()
				+ " WHERE " + reqTable.state + " IN (?, ?)"
				+ " AND " + reqTable.processDate + " < ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, SimRunRequest.State.ACCEPTED.name());
			ps.setString(2, SimRunRequest.State.REJECTED.name());
			ps.setTimestamp(3, Timestamp.from(processedBefore));
			return ps.executeUpdate();
		}
	}

	private static BigDecimal getSimulationOwner(Connection con, KeyValue simKey) throws SQLException {
		String sql = "SELECT " + simTable.ownerRef.getUnqualifiedColName() + " FROM " + simTable.getTableName()
				+ " WHERE " + simTable.id.getUnqualifiedColName() + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, toBigDecimal(simKey));
			try (ResultSet rset = ps.executeQuery()) {
				return rset.next() ? rset.getBigDecimal(1) : null;
			}
		}
	}

	/** Job 0's latest task id on any site (task ids are shared across sites), or {@link #NO_TASK}. */
	private static int getLatestTaskIDOfJobZero(Connection con, KeyValue simKey) throws SQLException {
		String sql = "SELECT MAX(" + jobTable.taskID.getUnqualifiedColName() + ") FROM " + jobTable.getTableName()
				+ " WHERE " + jobTable.simRef.getUnqualifiedColName() + " = ?"
				+ " AND " + jobTable.jobIndex.getUnqualifiedColName() + " = 0";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, toBigDecimal(simKey));
			try (ResultSet rset = ps.executeQuery()) {
				if (!rset.next()) {
					return NO_TASK;
				}
				BigDecimal max = rset.getBigDecimal(1);
				return max == null ? NO_TASK : max.intValueExact();
			}
		}
	}

	/** PostgreSQL SQLState 23503 (foreign_key_violation) */
	private static final String POSTGRES_FOREIGN_KEY_VIOLATION = "23503";
	/** ORA-02291: integrity constraint violated - parent key not found */
	private static final int ORACLE_PARENT_KEY_NOT_FOUND = 2291;

	/**
	 * Only a foreign-key violation (parent row missing): PostgreSQL 23503, Oracle ORA-02291. Other integrity errors
	 * (a duplicate key, a NOT NULL violation) share SQLState class 23 but are not "not found".
	 */
	static boolean isForeignKeyViolation(SQLException e) {
		return POSTGRES_FOREIGN_KEY_VIOLATION.equals(e.getSQLState()) || e.getErrorCode() == ORACLE_PARENT_KEY_NOT_FOUND;
	}

	/** {@code value} cut to at most {@code maxBytes} bytes of UTF-8, never splitting a character. */
	static String truncateUtf8(String value, int maxBytes) {
		if (value == null || value.getBytes(StandardCharsets.UTF_8).length <= maxBytes) {
			return value;
		}
		int bytes = 0;
		int end = 0;
		while (end < value.length()) {
			int cp = value.codePointAt(end);
			int cpBytes = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
			if (bytes + cpBytes > maxBytes) {
				break;
			}
			bytes += cpBytes;
			end += Character.charCount(cp);
		}
		return value.substring(0, end);
	}

	private static BigDecimal toBigDecimal(KeyValue key) {
		return new BigDecimal(key.toString());
	}

	private static void setNullableInt(PreparedStatement ps, int index, Integer value) throws SQLException {
		if (value == null) {
			ps.setNull(index, Types.BIGINT);
		} else {
			ps.setLong(index, value);
		}
	}

	private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
		if (value == null) {
			ps.setNull(index, Types.VARCHAR);
		} else {
			ps.setString(index, value);
		}
	}
}
