package cbit.vcell.modeldb;

import cbit.sql.Field;
import cbit.sql.Field.SQLDataType;
import cbit.sql.Table;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;

/**
 * Table definition for {@code vc_eventlog}: the event log that v2 clients poll (docs/api-v2-run-control-design.md §3,
 * docs/sched-event-log-proposal.md §3.1). Sched writes a {@code simulation-job} event with each job-status change;
 * exports and announcements write theirs later (step 7).
 *
 * <p>An operational table in the database shared by dev and prod, so it follows the "Shared database" rule of
 * docs/database-design-patterns.md: its one foreign key ({@code ownerRef}) cascades and is indexed by
 * {@code eventlog_owner_id (ownerRef, id)}, so deleting a user never scans, locks or is refused by this table.
 * There is deliberately no foreign key to {@code vc_simulation}: {@code subject} is text.
 */
public class EventLogTable extends Table {
	private static final String TABLE_NAME = "vc_eventlog";

	/** {@code NULL} = every user (announcements). */
	public final Field ownerRef   = new Field("ownerRef",   SQLDataType.integer,      UserTable.REF_TYPE + " ON DELETE CASCADE");
	/** the site whose process wrote the event, as {@code vc_simulationjob.serverID} */
	public final Field serverID   = new Field("serverID",   SQLDataType.varchar2_20,  "NOT NULL");
	/** {@code simulation-job}; later {@code export-job}, {@code announcement} */
	public final Field eventType  = new Field("eventType",  SQLDataType.varchar2_64,  "NOT NULL");
	/** for example {@code simulations/<simKey>/jobs/<jobIndex>} */
	public final Field subject    = new Field("subject",    SQLDataType.varchar2_255, "NOT NULL");
	/**
	 * the event body as JSON (proposal §3.4), stored as ASCII ({@link AsciiStoredText#json}), at most
	 * {@link #PAYLOAD_MAX_BYTES} bytes. {@code VARCHAR2(4000)},
	 * not a CLOB, by the lead architect's decision (2026-12-01): events are bounded by their writer, which truncates
	 * the message to fit
	 */
	public final Field payload    = new Field("payload",    SQLDataType.varchar_4000, "NOT NULL");
	/** the database clock ({@code current_timestamp}) at insert */
	public final Field insertDate = new Field("insertDate", SQLDataType.date,         "NOT NULL");

	/** Maximum length of {@link #eventType}, in bytes of UTF-8 (Oracle's default VARCHAR2 length semantics is bytes). */
	public static final int EVENT_TYPE_MAX_BYTES = 64;
	/** Maximum length of {@link #subject}, in bytes of UTF-8. */
	public static final int SUBJECT_MAX_BYTES = 255;
	/**
	 * Maximum length of {@link #payload} as stored ({@link AsciiStoredText#json}). The stored form is ASCII, so its
	 * bytes (which Oracle's {@code VARCHAR2(4000)} counts) are its characters (which PostgreSQL's {@code varchar(4000)}
	 * counts), and both databases agree.
	 */
	public static final int PAYLOAD_MAX_BYTES = 4000;

	private final Field[] fields = {ownerRef, serverID, eventType, subject, payload, insertDate};

	public static final EventLogTable table = new EventLogTable();

	private EventLogTable() {
		super(TABLE_NAME);
		addFields(fields);
	}

	/**
	 * The indexes this table needs, as {@code CREATE INDEX} statements valid on Oracle and PostgreSQL:
	 * <ul>
	 *   <li>{@code eventlog_owner_id (ownerRef, id)}: indexes the foreign key (a user delete never scans or locks this
	 *   table), and serves the poll by owner after an id (Oracle indexes a {@code NULL} {@code ownerRef} too, because
	 *   {@code id} is never null). The poll is written as two ranges of it, one per owner value
	 *   ({@link EventLogDbDriver#getEventsAfter}, step 7): the 3a form, {@code (ownerRef = ? OR ownerRef IS NULL)}, got a
	 *   primary-key range on {@code id > :afterId} with owner and site as filters in the 3a rehearsal;</li>
	 *   <li>{@code eventlog_site_insertdate (serverID, insertDate)}: the cleanup, which deletes only its own site's rows.</li>
	 * </ul>
	 */
	public List<String> getCreateIndexSQL() {
		return List.of(
				"CREATE INDEX eventlog_owner_id ON " + TABLE_NAME + "(" + ownerRef.getUnqualifiedColName() + "," + id.getUnqualifiedColName() + ")",
				"CREATE INDEX eventlog_site_insertdate ON " + TABLE_NAME + "(" + serverID.getUnqualifiedColName() + "," + insertDate.getUnqualifiedColName() + ")");
	}

	public EventLogEntry getEventLogEntry(ResultSet rset) throws SQLException {
		BigDecimal owner = rset.getBigDecimal(ownerRef.toString());
		Timestamp inserted = rset.getTimestamp(insertDate.toString());
		return new EventLogEntry(
				new KeyValue(rset.getBigDecimal(id.toString())),
				owner == null ? null : new KeyValue(owner),
				VCellServerID.getServerID(rset.getString(serverID.toString())),
				rset.getString(eventType.toString()),
				rset.getString(subject.toString()),
				rset.getString(payload.toString()),
				inserted == null ? null : inserted.toInstant());
	}
}
