package org.vcell.restq.v2.events;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.EventLogEntry;
import cbit.vcell.modeldb.EventLogPoll;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.events.EventCursor;
import org.vcell.api.mapping.events.EventLogPayloads;
import org.vcell.api.mapping.events.EventPollMapper;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.CursorCodec;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

/**
 * The event poll of {@code GET /api/v2/users/me/events} (docs/api-v2-run-control-design.md §3.3, "As built in step 7").
 *
 * <ul>
 *   <li><b>Who sees what.</b> The caller's own events ({@code ownerRef} = the caller's key, from the database) and
 *   every user's ({@code ownerRef} NULL: announcements), of this site only. There is no parameter that names a user,
 *   and a cursor is a position, never a permission.</li>
 *   <li><b>The cursor</b> ({@link EventCursor}) is sealed by {@link CursorCodec} (opaque and integrity-protected) and
 *   bound to the caller's user key. Input without a cursor's form ({@link CursorCodec#wellFormed}) is
 *   {@code 400 invalid-cursor}. A cursor of the right form that does not open (sealed under another key, from before
 *   cursors were sealed, another user's, altered or forged) is {@code 410 cursor-expired} with the caller's head
 *   cursor: a genuine one would otherwise lose the events in between without a signal, and a forged one gains only the
 *   sender's own head. (The job and reference listings answer {@code 400}: restarting them loses nothing.)</li>
 *   <li><b>Settle window</b> ({@code vcell.eventlog.settle}, 5 s): only events inserted at least that long ago are
 *   returned, cut at the first one that is younger, so a cursor never passes an event whose transaction may still
 *   commit.</li>
 *   <li><b>Expiry</b> ({@code vcell.eventlog.retention}, 23 h 59 min, at least a minute under the cleanup's, checked at
 *   startup by {@link EventLogSettingsCheck}): a cursor older
 *   than the retention minus the settle window is {@code 410 cursor-expired} with a head cursor. While a client is
 *   catching up ({@code hasMore}), its next cursor keeps the old issue time, because the unread events after it are as
 *   old as that; once it has caught up, the next cursor is issued now.</li>
 *   <li><b>Clock.</b> Every time is the database's {@code current_timestamp}, read in this JVM's time zone, which must
 *   be the writers' (America/New_York, docs/database-design-patterns.md "Event log").</li>
 * </ul>
 */
@ApplicationScoped
public class EventsService {

    private static final Logger lg = LogManager.getLogger(EventsService.class);
    /** A cursor dated later than the database clock by more than this was not made by this server. */
    static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(1);

    private final AdminDBTopLevel adminDBTopLevel;
    private final CursorCodec cursorCodec;
    private final AtomicLong lastUnreadableWarning = new AtomicLong(0);

    @ConfigProperty(name = "vcell.eventlog.settle", defaultValue = "5s")
    Duration settle;

    @ConfigProperty(name = "vcell.eventlog.retention", defaultValue = "PT23H59M")
    Duration retention;

    public EventsService(AgroalConnectionFactory agroalConnectionFactory, CursorCodec cursorCodec) throws SQLException {
        this.adminDBTopLevel = new AdminDBTopLevel(agroalConnectionFactory);
        this.cursorCodec = cursorCodec;
    }

    /**
     * The position in {@code cursor}, a cursor this server issued to the user with key {@code callerKey}
     * ({@link CursorCodec}, bound to the caller's user key). An expired cursor opens: its age is judged in
     * {@link #poll}. Package-visible for tests.
     *
     * @throws IllegalArgumentException for any other text: forged, altered, sealed under another key, or issued to
     *                                  another user
     */
    EventCursor.Position openCursor(KeyValue callerKey, String cursor) {
        return EventCursor.decode(cursorCodec.open(cursor, EventCursor.context(callerKey.toString())));
    }

    /** The sealed cursor of a position, for the user with key {@code callerKey}. Package-visible for tests. */
    String sealCursor(KeyValue callerKey, long lastId, Instant issuedAt) {
        return cursorCodec.seal(EventCursor.encode(lastId, issuedAt), EventCursor.context(callerKey.toString()));
    }

    /** This site's id: the site whose events are read. */
    static VCellServerID site() {
        return VCellServerID.getSystemServerID();
    }

    /**
     * One poll for {@code caller}.
     *
     * @param after the cursor as received, already checked to have a cursor's form ({@link CursorCodec#wellFormed});
     *              null to start at the head (no events, a head cursor)
     * @param limit 1 to {@link EventPollMapper#MAX_LIMIT}
     * @throws ProblemException {@code validation-failed} ({@code invalid-cursor}) for a cursor dated in the future;
     *                          {@code cursor-expired} (410) with a head cursor for an expired one, and for one this
     *                          server cannot open
     */
    public EventPage poll(User caller, String after, int limit) throws DataAccessException {
        try {
            if (after == null) {
                EventLogPoll head = adminDBTopLevel.pollEvents(caller.getID(), site(), null, limit, settle, true);
                return EventPollMapper.toPage(List.of(), sealCursor(caller.getID(), head.lastId(), head.databaseNow()), false);
            }
            EventCursor.Position position;
            try {
                position = openCursor(caller.getID(), after);
            } catch (IllegalArgumentException e) {
                // A cursor of the right form this server cannot open: sealed under another key (the key changed, or a
                // pod ran without it), from before cursors were sealed, another user's, or forged. A client holding a
                // genuine one would otherwise restart at the head and silently lose the events in between, so it gets
                // the resynchronization signal. Safe: whoever sent it receives only their own head.
                if (lg.isDebugEnabled()) {
                    lg.debug("event cursor that does not open for user " + caller.getID() + ": " + e.getMessage());
                }
                throw expired(caller, limit, "This cursor cannot be read here (it was issued before a server change, "
                        + "or not by this server). Re-read the resources you follow, then poll again with the cursor "
                        + "this problem carries.");
            }
            EventLogPoll poll = adminDBTopLevel.pollEvents(caller.getID(), site(), position.lastId(), limit, settle, true);
            Instant now = poll.databaseNow();
            if (position.issuedAt().isAfter(now.plus(FUTURE_TOLERANCE))) {
                throw new ProblemException(ProblemType.VALIDATION_FAILED, "The cursor is not valid.",
                        List.of(EventPollMapper.invalidCursor()));
            }
            if (Duration.between(position.issuedAt(), now).compareTo(retention.minus(settle)) > 0) {
                throw expired(caller, limit, "Events after this cursor may have been deleted. Re-read the "
                        + "resources you follow, then poll again with the cursor this problem carries.");
            }
            List<Event> items = new ArrayList<>(poll.events().size());
            for (EventLogEntry entry : poll.events()) {
                Event event = toEvent(entry);
                if (event != null) {
                    items.add(event);
                }
            }
            Instant issuedAt = poll.hasMore() ? position.issuedAt() : now;
            return EventPollMapper.toPage(items, sealCursor(caller.getID(), poll.lastId(), issuedAt), poll.hasMore());
        } catch (SQLException e) {
            throw new DataAccessException("event poll failed", e);
        }
    }

    /** {@code 410 cursor-expired} carrying a head cursor sealed for {@code caller}. */
    private ProblemException expired(User caller, int limit, String detail) throws SQLException, DataAccessException {
        EventLogPoll head = adminDBTopLevel.pollEvents(caller.getID(), site(), null, limit, settle, true);
        return ProblemException.cursorExpired(detail, sealCursor(caller.getID(), head.lastId(), head.databaseNow()));
    }

    /**
     * The wire event of a row, or null for one this server leaves out: a type it does not know (a newer writer's), or
     * a payload it cannot read (logged at WARN at most once a minute). The cursor still moves past it.
     */
    private Event toEvent(EventLogEntry entry) {
        try {
            Event event = EventLogPayloads.toEvent(entry.eventType(), entry.id().toString(), entry.insertDate(), entry.payload());
            if (event == null && lg.isDebugEnabled()) {
                lg.debug("event " + entry.id() + " of unknown type " + entry.eventType() + " left out");
            }
            return event;
        } catch (IllegalArgumentException e) {
            long now = System.currentTimeMillis();
            long last = lastUnreadableWarning.get();
            if (now - last >= 60_000L && lastUnreadableWarning.compareAndSet(last, now)) {
                lg.warn("event " + entry.id() + " (" + entry.eventType() + ", " + entry.subject() + ") left out: " + e.getMessage(), e);
            }
            return null;
        }
    }
}
