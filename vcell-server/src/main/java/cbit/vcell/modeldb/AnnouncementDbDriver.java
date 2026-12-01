package cbit.vcell.modeldb;

import org.vcell.db.KeyFactory;
import org.vcell.util.document.VCellServerID;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;

/**
 * SQL for {@code vc_announcement} ({@link AnnouncementTable}): read, replace and delete a site's announcement. Every
 * value is a bind parameter; the caller owns the connection and the transaction. The same SQL runs on Oracle and
 * PostgreSQL.
 */
public class AnnouncementDbDriver {

	private static final AnnouncementTable table = AnnouncementTable.table;

	/** The {@code eventType} of the event written with every change ({@code vc_eventlog}, owner NULL: every user). */
	public static final String EVENT_TYPE = "announcement";
	/** The {@code subject} of that event: there is one announcement per site. */
	public static final String EVENT_SUBJECT = "announcement";

	/** The site's announcement, or null if it has none. */
	public AnnouncementEntry getAnnouncement(Connection con, VCellServerID serverID) throws SQLException {
		Objects.requireNonNull(serverID, "serverID");
		String sql = "SELECT " + table.message + ", " + table.updateDate + " FROM " + table.getTableName()
				+ " WHERE " + table.serverID + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, serverID.toString());
			try (ResultSet rset = ps.executeQuery()) {
				if (!rset.next()) {
					return null;
				}
				Timestamp updated = rset.getTimestamp(table.updateDate.toString());
				return new AnnouncementEntry(rset.getString(table.message.toString()), updated == null ? null : updated.toInstant());
			}
		}
	}

	/**
	 * Replaces the site's announcement: updates its row, or inserts one if it has none. Two writers that both find no
	 * row both insert; the unique index {@code announcement_site} refuses the second, which fails its transaction.
	 */
	public void replaceAnnouncement(Connection con, KeyFactory keyFactory, VCellServerID serverID, String message) throws SQLException {
		Objects.requireNonNull(serverID, "serverID");
		Objects.requireNonNull(message, "message");
		String update = "UPDATE " + table.getTableName() + " SET " + table.message + " = ?, "
				+ table.updateDate + " = current_timestamp WHERE " + table.serverID + " = ?";
		try (PreparedStatement ps = con.prepareStatement(update)) {
			ps.setString(1, message);
			ps.setString(2, serverID.toString());
			if (ps.executeUpdate() > 0) {
				return;
			}
		}
		String insert = "INSERT INTO " + table.getTableName() + " " + table.getSQLColumnList()
				+ " VALUES (" + keyFactory.nextSEQ() + ", ?, ?, current_timestamp)";
		try (PreparedStatement ps = con.prepareStatement(insert)) {
			ps.setString(1, serverID.toString());
			ps.setString(2, message);
			ps.executeUpdate();
		}
	}

	/** Deletes the site's announcement. @return true if there was one */
	public boolean deleteAnnouncement(Connection con, VCellServerID serverID) throws SQLException {
		Objects.requireNonNull(serverID, "serverID");
		String sql = "DELETE FROM " + table.getTableName() + " WHERE " + table.serverID + " = ?";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, serverID.toString());
			return ps.executeUpdate() > 0;
		}
	}

	/** A site's announcement as stored. */
	public record AnnouncementEntry(String message, Instant updateDate) {
	}
}
