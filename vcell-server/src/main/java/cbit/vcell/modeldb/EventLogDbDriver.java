package cbit.vcell.modeldb;

import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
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
 * SQL for {@code vc_eventlog} (docs/sched-event-log-proposal.md §3.1, §3.3, §3.6; docs/api-v2-run-control-design.md
 * §3). Every value is a bind parameter. The caller owns the connection and the transaction.
 *
 * <p>Plain SQL that runs unchanged on Oracle and PostgreSQL, except that a bound date is compared through
 * {@code CAST(? AS DATE)} on Oracle (as {@code SimulationJobQueryDbDriver} does), so the {@code DATE} column is not
 * converted and its index stays usable, and the cleanup limits its batch with {@code ROWNUM} on Oracle (see
 * {@link #deleteEventsBefore}). Covered by {@code EventLogSqlTest} on both databases.
 *
 * <p>The payload is {@code VARCHAR2(4000)}: every insert first refuses a payload over
 * {@link EventLogTable#PAYLOAD_MAX_BYTES} bytes of UTF-8 ({@link EventPayloadTooLargeException}), before any SQL runs.
 */
public class EventLogDbDriver {

	private static final EventLogTable eventTable = EventLogTable.table;
	private static final SimulationTable simTable = SimulationTable.table;

	private final DatabaseSyntax dbSyntax;

	public EventLogDbDriver(DatabaseSyntax dbSyntax) {
		this.dbSyntax = Objects.requireNonNull(dbSyntax, "dbSyntax");
	}

	/**
	 * Inserts a {@code simulation-job} event for simulation {@code simKey}, with the owner read from
	 * {@code vc_simulation.ownerRef} in the same statement (proposal §3.3):
	 * <pre>
	 * INSERT INTO vc_eventlog (id, ownerRef, serverID, eventType, subject, payload, insertDate)
	 * SELECT newSeq.NEXTVAL, s.ownerRef, ?, 'simulation-job', ?, ?, current_timestamp FROM vc_simulation s WHERE s.id = ?
	 * </pre>
	 * The owner is never taken from the caller, so a system abort's event reaches the owner, whoever the status names.
	 * A simulation that no longer exists (deleted by prod's cleanup sweep) inserts nothing and raises nothing: there is
	 * no foreign key to fail, so never an ORA-02291 ("Shared database" rule 5).
	 *
	 * @return the number of rows inserted: 1, or 0 if the simulation does not exist
	 * @throws SQLException if the insert fails (for example a null payload, or the table missing); the caller decides
	 *                      what that means for its transaction
	 * @throws EventPayloadTooLargeException if the payload is over 4,000 bytes of UTF-8; nothing is sent to the database
	 */
	public int insertJobEvent(Connection con, KeyFactory keyFactory, KeyValue simKey, VCellServerID serverID, JobEvent event) throws SQLException {
		checkPayload(event.payload());
		checkLength(event.subject(), EventLogTable.SUBJECT_MAX_BYTES, "subject");
		String sql = "INSERT INTO " + eventTable.getTableName() + " " + eventTable.getSQLColumnList()
				+ " SELECT " + keyFactory.nextSEQ() + ", s." + simTable.ownerRef.getUnqualifiedColName() + ", ?, ?, ?, ?, current_timestamp"
				+ " FROM " + simTable.getTableName() + " s"
				+ " WHERE s." + simTable.id.getUnqualifiedColName() + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, serverID.toString());
			ps.setString(2, JobEvent.EVENT_TYPE);
			ps.setString(3, event.subject());
			setPayload(ps, 4, event.payload());
			ps.setBigDecimal(5, toBigDecimal(simKey));
			return ps.executeUpdate();
		}
	}

	/**
	 * Inserts an event with an explicit owner: an export's requester (step 7), who is not always the simulation's
	 * owner, or {@code null} for an event every user receives (an announcement).
	 *
	 * @param key      the new row's id ({@code keyFactory.getNewKey(con)})
	 * @param ownerKey the receiver, or null for every user
	 * @throws EventPayloadTooLargeException if the payload is over 4,000 bytes of UTF-8; nothing is sent to the database
	 */
	public void insertEvent(Connection con, KeyValue key, KeyValue ownerKey, VCellServerID serverID, String eventType,
							String subject, String payload) throws SQLException {
		checkPayload(payload);
		checkLength(eventType, EventLogTable.EVENT_TYPE_MAX_BYTES, "eventType");
		checkLength(subject, EventLogTable.SUBJECT_MAX_BYTES, "subject");
		String sql = "INSERT INTO " + eventTable.getTableName() + " " + eventTable.getSQLColumnList()
				+ " VALUES (?,?,?,?,?,?,current_timestamp)";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, toBigDecimal(key));
			if (ownerKey == null) {
				ps.setNull(2, Types.NUMERIC);
			} else {
				ps.setBigDecimal(2, toBigDecimal(ownerKey));
			}
			ps.setString(3, serverID.toString());
			ps.setString(4, eventType);
			ps.setString(5, subject);
			setPayload(ps, 6, payload);
			ps.executeUpdate();
		}
	}

	/**
	 * The poll: up to {@code limit} events of site {@code serverID} with an id above {@code afterId} that user
	 * {@code ownerKey} receives (their own, and those for every user, {@code ownerRef IS NULL}), in id order.
	 * <pre>
	 * SELECT * FROM vc_eventlog WHERE (ownerRef = ? OR ownerRef IS NULL) AND serverID = ? AND id > ?
	 *  ORDER BY id FETCH FIRST ? ROWS ONLY
	 * </pre>
	 * Measured on Oracle Free 23 (50,500 rows with statistics, the 3a DDL rehearsal): the plan is an {@code INDEX RANGE
	 * SCAN} of the primary key on {@code id > :afterId} under {@code COUNT STOPKEY}, with the owner and the site applied
	 * as filters; it does <em>not</em> use {@code eventlog_owner_id}. That is cheap for a cursor near the head and
	 * costly for one far back. Step 7's reader has to revisit the plan. The settle window and the cursor (design §3.3)
	 * belong to that reader too, not to this query.
	 *
	 * @param ownerKey the caller; never null (there is no "all users" poll)
	 * @param limit    at most this many rows, at least 1
	 */
	public List<EventLogEntry> getEventsAfter(Connection con, KeyValue ownerKey, VCellServerID serverID, long afterId, int limit) throws SQLException {
		Objects.requireNonNull(ownerKey, "ownerKey");
		if (limit <= 0) {
			throw new IllegalArgumentException("limit must be positive, was " + limit);
		}
		String sql = "SELECT * FROM " + eventTable.getTableName()
				+ " WHERE (" + eventTable.ownerRef + " = ? OR " + eventTable.ownerRef + " IS NULL)"
				+ " AND " + eventTable.serverID + " = ?"
				+ " AND " + eventTable.id + " > ?"
				+ " ORDER BY " + eventTable.id
				+ " FETCH FIRST ? ROWS ONLY";
		List<EventLogEntry> events = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setBigDecimal(1, toBigDecimal(ownerKey));
			ps.setString(2, serverID.toString());
			ps.setLong(3, afterId);
			ps.setInt(4, limit);
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					events.add(eventTable.getEventLogEntry(rset));
				}
			}
		}
		return events;
	}

	/**
	 * Cleanup, one batch: deletes up to {@code batchSize} events of site {@code serverID} inserted before
	 * {@code insertedBefore} (proposal §3.6). Only this site's rows: a site's cleanup, with its own retention, never
	 * deletes another site's events. One statement per database:
	 * <pre>
	 * Oracle:     DELETE FROM vc_eventlog WHERE serverID = ? AND insertDate &lt; CAST(? AS DATE) AND ROWNUM &lt;= ?
	 * PostgreSQL: DELETE FROM vc_eventlog WHERE id IN
	 *               (SELECT id FROM vc_eventlog WHERE serverID = ? AND insertDate &lt; ? FETCH FIRST ? ROWS ONLY)
	 * </pre>
	 * Measured on Oracle Free 23 with statistics, run with a 10,000-row batch (step 3c): the {@code ROWNUM} form finds its
	 * rows in {@code eventlog_site_insertdate} alone under {@code COUNT STOPKEY}, as an {@code INDEX RANGE SCAN}, or as an
	 * {@code INDEX FAST FULL SCAN} that stops at the batch when most of a small index is old; it never reads the table to
	 * find them. The {@code id IN (…)} form, whenever a batch is full (a backlog), is a {@code HASH JOIN RIGHT SEMI}
	 * against a {@code TABLE ACCESS FULL} of the whole table, on every batch. PostgreSQL has no {@code ROWNUM} and no
	 * {@code DELETE … LIMIT}, so it keeps the {@code id IN (…)} form. {@code EventLogSqlTest} checks the Oracle plan.
	 *
	 * @return the number of rows deleted; fewer than {@code batchSize} means none are left
	 */
	public int deleteEventsBefore(Connection con, VCellServerID serverID, Instant insertedBefore, int batchSize) throws SQLException {
		Objects.requireNonNull(serverID, "serverID");
		Objects.requireNonNull(insertedBefore, "insertedBefore");
		if (batchSize <= 0) {
			throw new IllegalArgumentException("batchSize must be positive, was " + batchSize);
		}
		try (PreparedStatement ps = con.prepareStatement(deleteEventsBeforeSql())) {
			ps.setString(1, serverID.toString());
			ps.setTimestamp(2, Timestamp.from(insertedBefore));
			ps.setInt(3, batchSize);
			return ps.executeUpdate();
		}
	}

	/** The cleanup's statement; binds site, cutoff and batch size, in that order. Package-private for the plan test. */
	String deleteEventsBeforeSql() {
		String siteAndAge = eventTable.serverID + " = ? AND " + eventTable.insertDate + " < " + dateParam();
		if (dbSyntax == DatabaseSyntax.ORACLE) {
			return "DELETE FROM " + eventTable.getTableName() + " WHERE " + siteAndAge + " AND ROWNUM <= ?";
		}
		return "DELETE FROM " + eventTable.getTableName()
				+ " WHERE " + eventTable.id + " IN ("
				+ "SELECT " + eventTable.id + " FROM " + eventTable.getTableName()
				+ " WHERE " + siteAndAge
				+ " FETCH FIRST ? ROWS ONLY)";
	}

	/** A bound date, compared without converting the {@code DATE} column on Oracle. */
	private String dateParam() {
		return dbSyntax == DatabaseSyntax.ORACLE ? "CAST(? AS DATE)" : "?";
	}

	/** Binds the payload (at most 4,000 bytes, checked first). A null payload is passed through, so NOT NULL refuses it. */
	private static void setPayload(PreparedStatement ps, int index, String payload) throws SQLException {
		if (payload == null) {
			ps.setNull(index, Types.VARCHAR);
		} else {
			ps.setString(index, payload);
		}
	}

	/** Refuses a payload over {@link EventLogTable#PAYLOAD_MAX_BYTES} bytes of UTF-8 (bytes, not characters). */
	static void checkPayload(String payload) {
		if (payload != null) {
			int bytes = payload.getBytes(StandardCharsets.UTF_8).length;
			if (bytes > EventLogTable.PAYLOAD_MAX_BYTES) {
				throw new EventPayloadTooLargeException(bytes);
			}
		}
	}

	private static void checkLength(String value, int maxBytes, String what) {
		if (value != null && value.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
			throw new IllegalArgumentException(what + " longer than " + maxBytes + " bytes: " + value);
		}
	}

	private static BigDecimal toBigDecimal(KeyValue key) {
		return new BigDecimal(key.toString());
	}
}
