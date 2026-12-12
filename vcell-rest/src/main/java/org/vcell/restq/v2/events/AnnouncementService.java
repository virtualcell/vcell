package org.vcell.restq.v2.events;

import java.sql.SQLException;

import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.AnnouncementDbDriver.AnnouncementEntry;
import jakarta.enterprise.context.ApplicationScoped;
import org.vcell.api.mapping.events.EventLogPayloads;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;

/**
 * This site's announcement to all users (docs/api-v2-run-control-design.md §2.1 #10, #11; §3.2's {@code announcement}
 * row): the current text in {@code vc_announcement}, one row per site, and an {@code announcement} event for every
 * user ({@code ownerRef} NULL) in {@code vc_eventlog} with each change, in the same transaction. Who may change it is
 * decided by the caller of this class ({@code AdminAnnouncementResource}).
 */
@ApplicationScoped
public class AnnouncementService {

    private final AdminDBTopLevel adminDBTopLevel;

    public AnnouncementService(AgroalConnectionFactory agroalConnectionFactory) throws SQLException {
        this.adminDBTopLevel = new AdminDBTopLevel(agroalConnectionFactory);
    }

    /** The site's announcement, or null if it has none. */
    public AnnouncementEntry get() throws DataAccessException {
        try {
            return adminDBTopLevel.getAnnouncement(EventsService.site(), true);
        } catch (SQLException e) {
            throw new DataAccessException("reading the announcement failed", e);
        }
    }

    /**
     * Replaces the site's announcement (a message already validated by {@code AnnouncementMapper}) and records its
     * event; returns what is now stored.
     */
    public AnnouncementEntry replace(String message) throws DataAccessException {
        String payload = EventLogPayloads.announcement(message);
        if (!EventLogPayloads.fits(payload)) {
            // AnnouncementMapper.validate refuses such a message first; refuse rather than store a change without its event
            throw new IllegalStateException("announcement event over " + EventLogPayloads.MAX_BYTES + " bytes");
        }
        try {
            return adminDBTopLevel.replaceAnnouncement(EventsService.site(), message, payload);
        } catch (SQLException e) {
            throw new DataAccessException("replacing the announcement failed", e);
        }
    }

    /** Deletes the site's announcement and records the event that clears it, if there was one. */
    public boolean delete() throws DataAccessException {
        try {
            return adminDBTopLevel.deleteAnnouncement(EventsService.site(), EventLogPayloads.announcement(null));
        } catch (SQLException e) {
            throw new DataAccessException("deleting the announcement failed", e);
        }
    }
}
