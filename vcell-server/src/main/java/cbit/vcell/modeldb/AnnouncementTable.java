package cbit.vcell.modeldb;

import cbit.sql.Field;
import cbit.sql.Field.SQLDataType;
import cbit.sql.Table;

import java.util.List;

/**
 * Table definition for {@code vc_announcement}: the current announcement to all users of a site, at most one row per
 * site (docs/api-v2-run-control-design.md §3.2, the {@code announcement} row; #10 and #11). A client that starts later
 * than the 24 h event log reaches reads it from {@code GET /api/v2/announcement}; every change is also an
 * {@code announcement} event in {@code vc_eventlog}, written in the same transaction.
 *
 * <p>An operational table in the database shared by dev and prod, so it follows the "Shared database" rule of
 * docs/database-design-patterns.md. It has no foreign key, so it can never block or be blocked by a delete that prod
 * makes. Sites are kept apart by {@code serverID}, unique ({@code announcement_site}), as {@code vc_eventlog} keeps
 * their events apart: dev's announcement never shows on prod.
 */
public class AnnouncementTable extends Table {
	private static final String TABLE_NAME = "vc_announcement";

	/** the site the announcement is shown on; one row per site */
	public final Field serverID   = new Field("serverID",   SQLDataType.varchar2_20,   "NOT NULL");
	/**
	 * the text, stored as ASCII ({@link AsciiStoredText#encodeText}; {@link AnnouncementDbDriver}). The writer limits it
	 * to 1,000 characters with no control characters but tab, line feed and carriage return, and refuses one whose
	 * stored form, or its event's payload, is over 4,000 bytes ({@code org.vcell.api.mapping.events.AnnouncementMapper})
	 */
	public final Field message    = new Field("message",    SQLDataType.varchar2_4000, "NOT NULL");
	/** the database clock ({@code current_timestamp}) at the last change */
	public final Field updateDate = new Field("updateDate", SQLDataType.date,          "NOT NULL");

	private final Field[] fields = {serverID, message, updateDate};

	public static final AnnouncementTable table = new AnnouncementTable();

	private AnnouncementTable() {
		super(TABLE_NAME);
		addFields(fields);
	}

	/** {@code announcement_site (serverID)}, unique: at most one announcement per site. */
	public List<String> getCreateIndexSQL() {
		return List.of(
				"CREATE UNIQUE INDEX announcement_site ON " + TABLE_NAME + "(" + serverID.getUnqualifiedColName() + ")");
	}
}
