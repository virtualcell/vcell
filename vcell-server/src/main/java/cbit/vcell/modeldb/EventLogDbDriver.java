package cbit.vcell.modeldb;

import cbit.vcell.resource.PropertyLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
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
import java.sql.Statement;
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
 * converted and its index stays usable, the cleanup limits its batch with {@code ROWNUM} on Oracle (see
 * {@link #deleteEventsBefore}), and the database clock is read {@code FROM dual} on Oracle ({@link #databaseNow}).
 * Covered by {@code EventLogSqlTest} on both databases.
 *
 * <p>The payload is {@code VARCHAR2(4000)}, and the shared Oracle database is Windows-1252
 * (docs/database-design-patterns.md, "Character set"): every insert stores the payload as pure ASCII JSON
 * ({@link AsciiStoredText#json}: each character above U+007F as {@code \}{@code uXXXX}, which a JSON parser reads back
 * as the same character), on both databases, and first refuses one whose stored form is over
 * {@link EventLogTable#PAYLOAD_MAX_BYTES} bytes ({@link EventPayloadTooLargeException}), before any SQL runs.
 */
public class EventLogDbDriver {

	private static final Logger lg = LogManager.getLogger(EventLogDbDriver.class);

	private static final EventLogTable eventTable = EventLogTable.table;
	private static final SimulationTable simTable = SimulationTable.table;

	private final DatabaseSyntax dbSyntax;

	public EventLogDbDriver(DatabaseSyntax dbSyntax) {
		this.dbSyntax = Objects.requireNonNull(dbSyntax, "dbSyntax");
	}

	/** The job-event insert's query timeout when {@code vcell.eventlog.insertTimeoutSeconds} is not set (§3.7). */
	public static final int DEFAULT_INSERT_TIMEOUT_SECONDS = 2;

	/**
	 * The job-event insert's query timeout, {@code vcell.eventlog.insertTimeoutSeconds}
	 * ({@code VCELL_EVENTLOG_INSERTTIMEOUTSECONDS}) read through {@code PropertyLoader}; see
	 * {@link #parseInsertTimeoutSeconds}.
	 */
	public static int insertTimeoutSecondsFromProperties() {
		return parseInsertTimeoutSeconds(PropertyLoader.getProperty(PropertyLoader.eventLogInsertTimeoutSeconds, null));
	}

	/**
	 * Blank, absent, negative or unreadable: {@value #DEFAULT_INSERT_TIMEOUT_SECONDS}. 0 means no timeout (the JDBC
	 * meaning), which lets a slow insert hold sched's job-row lock: only for a test or an emergency.
	 */
	static int parseInsertTimeoutSeconds(String value) {
		if (value == null || value.isBlank()) {
			return DEFAULT_INSERT_TIMEOUT_SECONDS;
		}
		try {
			int seconds = Integer.parseInt(value.trim());
			return seconds >= 0 ? seconds : DEFAULT_INSERT_TIMEOUT_SECONDS;
		} catch (NumberFormatException e) {
			lg.warn("unreadable " + PropertyLoader.eventLogInsertTimeoutSeconds + " '" + value + "', using "
					+ DEFAULT_INSERT_TIMEOUT_SECONDS);
			return DEFAULT_INSERT_TIMEOUT_SECONDS;
		}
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
	 * <p>The statement runs with a query timeout of {@code timeoutSeconds} ({@link Statement#setQueryTimeout}; 0: none),
	 * so a slow insert (a lock wait, DDL on the table, a slow tablespace) fails instead of holding the caller's
	 * transaction, and with it sched's job-row lock, for as long as it takes (proposal §3.7). The timeout cancels the
	 * statement: on Oracle {@code ORA-01013} ({@link java.sql.SQLTimeoutException}), which undoes the statement only; on
	 * PostgreSQL SQLState {@code 57014} (a plain {@code PSQLException}), which aborts the transaction until the caller
	 * rolls back to its savepoint. Either way it is an {@link SQLException} like any other insert failure. On Oracle the
	 * cancel interrupts a lock wait only as an out-of-band break: with out-of-band breaks off, or a network path that
	 * drops them, the statement waits as if there were no timeout (proposal §3.7).
	 *
	 * @param timeoutSeconds the statement's query timeout in seconds; 0 for none
	 * @return the number of rows inserted: 1, or 0 if the simulation does not exist
	 * @throws SQLException if the insert fails or times out (for example a null payload, the table missing, or a lock
	 *                      wait longer than the timeout); the caller decides what that means for its transaction
	 * @throws EventPayloadTooLargeException if the payload is over 4,000 bytes as stored; nothing is sent to the database
	 */
	public int insertJobEvent(Connection con, KeyFactory keyFactory, KeyValue simKey, VCellServerID serverID, JobEvent event,
							  int timeoutSeconds) throws SQLException {
		String payload = stored(event.payload());
		checkPayload(payload);
		checkLength(event.subject(), EventLogTable.SUBJECT_MAX_BYTES, "subject");
		String sql = "INSERT INTO " + eventTable.getTableName() + " " + eventTable.getSQLColumnList()
				+ " SELECT " + keyFactory.nextSEQ() + ", s." + simTable.ownerRef.getUnqualifiedColName() + ", ?, ?, ?, ?, current_timestamp"
				+ " FROM " + simTable.getTableName() + " s"
				+ " WHERE s." + simTable.id.getUnqualifiedColName() + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setQueryTimeout(timeoutSeconds);
			ps.setString(1, serverID.toString());
			ps.setString(2, JobEvent.EVENT_TYPE);
			ps.setString(3, event.subject());
			setPayload(ps, 4, payload);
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
	 * @throws EventPayloadTooLargeException if the payload is over 4,000 bytes as stored; nothing is sent to the database
	 */
	public void insertEvent(Connection con, KeyValue key, KeyValue ownerKey, VCellServerID serverID, String eventType,
							String subject, String jsonPayload) throws SQLException {
		String payload = stored(jsonPayload);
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

	/** A comment carried by the poll's SQL, so a DBA (and {@code EventLogSqlTest}'s plan check) can find it in {@code v$sql}. */
	public static final String POLL_MARKER = "vcell-eventlog-poll";

	/**
	 * The poll: up to {@code limit} events of site {@code serverID} with an id above {@code afterId} that user
	 * {@code ownerKey} receives (their own, and the announcements every user receives: {@code ownerRef IS NULL} <em>and</em>
	 * {@code eventType = 'announcement'}), in id order. No settle
	 * window here: the caller cuts the result at the first event that is not yet settled
	 * ({@link AdminDBTopLevel#pollEvents}).
	 * <pre>
	 * SELECT * FROM (
	 *     SELECT * FROM (SELECT * FROM vc_eventlog WHERE ownerRef = ?   AND id &gt; ? AND serverID = ? ORDER BY id FETCH FIRST ? ROWS ONLY) mine
	 *   UNION ALL
	 *     SELECT * FROM (SELECT * FROM vc_eventlog WHERE ownerRef IS NULL AND id &gt; ? AND serverID = ? AND eventType = 'announcement'
	 *                    ORDER BY id FETCH FIRST ? ROWS ONLY) everyone
	 * ) e ORDER BY id FETCH FIRST ? ROWS ONLY
	 * </pre>
	 * Two branches instead of {@code (ownerRef = ? OR ownerRef IS NULL)}: each branch is one range of
	 * {@code eventlog_owner_id (ownerRef, id)}, read in id order and stopped after {@code limit} rows, so its cost
	 * depends on the caller's own events after the cursor, not on everyone's. With the {@code OR}, Oracle range-scanned
	 * the primary key on {@code id > :afterId} and filtered owner and site row by row (3a's rehearsal), reading every
	 * user's events after the cursor. Oracle indexes a {@code NULL} {@code ownerRef} because {@code id} is never null, so
	 * the {@code IS NULL} branch is a range scan too. The same SQL runs on Oracle and PostgreSQL; {@code EventLogSqlTest}
	 * checks the plan on both.
	 *
	 * <p>The every-user branch also requires {@code eventType = 'announcement'} (review of #2340): announcements are the
	 * only events meant for everyone, so a writer that one day inserts another event with a null owner by mistake
	 * reaches no one instead of every user.
	 *
	 * @param ownerKey the caller; never null (there is no "all users" poll)
	 * @param limit    at most this many rows, at least 1
	 */
	public List<EventLogEntry> getEventsAfter(Connection con, KeyValue ownerKey, VCellServerID serverID, long afterId, int limit) throws SQLException {
		Objects.requireNonNull(ownerKey, "ownerKey");
		Objects.requireNonNull(serverID, "serverID");
		if (limit <= 0) {
			throw new IllegalArgumentException("limit must be positive, was " + limit);
		}
		String sql = pollSql();
		List<EventLogEntry> events = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			// bound as a long, not a BigDecimal: PostgreSQL compares a bigint column with a numeric parameter by casting
			// the column (ownerref::numeric = $1), which cannot use the index
			ps.setLong(1, Long.parseLong(ownerKey.toString()));
			ps.setLong(2, afterId);
			ps.setString(3, serverID.toString());
			ps.setInt(4, limit);
			ps.setLong(5, afterId);
			ps.setString(6, serverID.toString());
			ps.setInt(7, limit);
			ps.setInt(8, limit);
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					events.add(eventTable.getEventLogEntry(rset));
				}
			}
		}
		return events;
	}

	/** The poll's SQL, with eight bind parameters (see {@link #getEventsAfter}). Package-private for the plan test. */
	static String pollSql() {
		String table = eventTable.getTableName();
		String id = eventTable.id.getUnqualifiedColName();
		String owner = eventTable.ownerRef.getUnqualifiedColName();
		String site = eventTable.serverID.getUnqualifiedColName();
		String type = eventTable.eventType.getUnqualifiedColName();
		return "SELECT /* " + POLL_MARKER + " */ * FROM ("
				+ "SELECT * FROM (SELECT * FROM " + table + " WHERE " + owner + " = ? AND " + id + " > ? AND " + site + " = ?"
				+ " ORDER BY " + id + " FETCH FIRST ? ROWS ONLY) mine"
				+ " UNION ALL "
				+ "SELECT * FROM (SELECT * FROM " + table + " WHERE " + owner + " IS NULL AND " + id + " > ? AND " + site + " = ?"
				+ " AND " + type + " = '" + AnnouncementDbDriver.EVENT_TYPE + "'"   // a constant, not caller input
				+ " ORDER BY " + id + " FETCH FIRST ? ROWS ONLY) everyone"
				+ ") e ORDER BY " + id + " FETCH FIRST ? ROWS ONLY";
	}

	/**
	 * The database clock now ({@code current_timestamp}), the clock {@code insertDate} is written with. Read through the
	 * JDBC session, whose time zone is the JVM's, as every {@code insertDate} write and read is.
	 */
	public Instant databaseNow(Connection con) throws SQLException {
		String sql = dbSyntax == DatabaseSyntax.ORACLE ? "SELECT current_timestamp FROM dual" : "SELECT current_timestamp";
		try (PreparedStatement ps = con.prepareStatement(sql); ResultSet rset = ps.executeQuery()) {
			rset.next();
			return rset.getTimestamp(1).toInstant();
		}
	}

	/**
	 * The head of the log, for a new cursor: the highest event id, of any site and owner, inserted at or before
	 * {@code settledBefore}; 0 when there is none. Ids are allocated in insert order, so an event a reader could still
	 * be waiting for (its transaction not yet committed) is above it, unless it is older than the settle window.
	 * <pre>
	 * SELECT id FROM vc_eventlog WHERE insertDate &lt;= ? ORDER BY id DESC FETCH FIRST 1 ROWS ONLY
	 * </pre>
	 * Reads the primary key from its high end and stops at the first settled row, normally within the last few
	 * seconds' events: on Oracle an {@code INDEX FULL SCAN DESCENDING} of the primary key under {@code COUNT STOPKEY}, on
	 * PostgreSQL an {@code Index Scan Backward} of it under {@code Limit} ({@code EventLogSqlTest}, the head's plan).
	 */
	public long getSettledHeadId(Connection con, Instant settledBefore) throws SQLException {
		Objects.requireNonNull(settledBefore, "settledBefore");
		try (PreparedStatement ps = con.prepareStatement(headSql())) {
			ps.setTimestamp(1, Timestamp.from(settledBefore));
			try (ResultSet rset = ps.executeQuery()) {
				return rset.next() ? rset.getLong(1) : 0L;
			}
		}
	}

	/** A comment carried by the head query's SQL, for its plan check. */
	static final String HEAD_MARKER = "vcell-eventlog-head";

	/** The head query's SQL, with one bind parameter (see {@link #getSettledHeadId}). Package-private for the plan test. */
	String headSql() {
		return "SELECT /* " + HEAD_MARKER + " */ " + eventTable.id + " FROM " + eventTable.getTableName()
				+ " WHERE " + eventTable.insertDate + " <= " + dateParam()
				+ " ORDER BY " + eventTable.id + " DESC FETCH FIRST 1 ROWS ONLY";
	}

	/**
	 * The settled prefix of a poll's rows (design §3.3): the rows, in id order, up to (not including) the first one
	 * inserted after {@code settledBefore}. Cutting at the first unsettled row, rather than filtering each row by its
	 * date, keeps a cursor from passing an event that is not settled yet: a lower id with a later date (two inserts
	 * around a second's boundary, stored as whole seconds) is never skipped.
	 */
	static List<EventLogEntry> settledPrefix(List<EventLogEntry> rows, Instant settledBefore) {
		List<EventLogEntry> prefix = new ArrayList<>();
		for (EventLogEntry row : rows) {
			if (row.insertDate() == null || row.insertDate().isAfter(settledBefore)) {
				break;
			}
			prefix.add(row);
		}
		return prefix;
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

	/** The payload as stored: ASCII JSON ({@link AsciiStoredText#json}); null stays null (NOT NULL refuses it). */
	static String stored(String payload) {
		return payload == null ? null : AsciiStoredText.json(payload);
	}

	/**
	 * Refuses a stored payload over {@link EventLogTable#PAYLOAD_MAX_BYTES} bytes (of UTF-8, which for the ASCII stored
	 * form is its length).
	 */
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
