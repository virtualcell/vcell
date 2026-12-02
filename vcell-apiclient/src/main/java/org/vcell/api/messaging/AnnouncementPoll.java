package org.vcell.api.messaging;

import java.util.Objects;

import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.events.AnnouncementEvent;
import org.vcell.api.mapping.events.EventMapper;
import org.vcell.restclient.ApiException;

import cbit.rmi.event.MessageEvent;

/**
 * What a session that is not signed in polls (docs/api-v2-anonymous-access-design.md §4.2): the current announcement,
 * {@code GET /api/v2/announcement}, which admits anonymous callers. It has no v0 {@code /events} (they need a token)
 * and no event log of its own ({@code /users/me}), so this poll is also the connection's heartbeat: unlike the
 * signed-in event feed's read of the announcement, a failure is thrown, and counts toward a reconnect as the v0 poll's
 * failures do. {@code 404} is no announcement, not a failure.
 */
public final class AnnouncementPoll {

    private String shown = null;

    /**
     * One poll: the current announcement as a broadcast, if it is not the one shown last; {@code null} otherwise.
     * Throws when the server cannot be read (the heartbeat failed).
     */
    public synchronized MessageEvent poll(SimulationRunsClient v2) throws ApiException {
        Announcement current;
        try {
            current = v2.getAnnouncement();
        } catch (ApiException e) {
            if (e.getCode() == 404) {
                shown = null;   // none now: the same text announced again later is shown again
                return null;
            }
            throw e;
        }
        String message = current == null ? null : current.message();
        if (message == null || Objects.equals(message, shown)) {
            return null;
        }
        shown = message;
        return EventMapper.toDomain(new AnnouncementEvent("announcement", current.updatedAt(), message));
    }

    /** Forget what was shown: a new session shows the current announcement again. */
    public synchronized void reset() {
        shown = null;
    }
}
