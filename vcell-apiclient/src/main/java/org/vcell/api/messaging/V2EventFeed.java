package org.vcell.api.messaging;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.events.AnnouncementEvent;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.events.EventMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.User;

import cbit.rmi.event.MessageEvent;

/**
 * The desktop's reader of its v2 event log, {@code GET /api/v2/users/me/events} (docs/api-v2-run-control-design.md
 * §2.1 #9, §3.3, §4.1 point 4; step 8b). The desktop's event poll calls {@link #poll} on each pass; the feed turns
 * the log's entries into the domain events v0 {@code /events} delivers ({@link EventMapper}), in log order.
 *
 * <ul>
 *   <li><b>Start at the head.</b> The first poll asks without {@code after}: the answer has no events and a cursor at
 *   the head, and the feed then reads the current announcement (#10), because the log holds only changes and a client
 *   that starts later must still see it, as v0's kept broadcast showed it.</li>
 *   <li><b>Follow the cursor.</b> Every answer carries {@code nextCursor}, also when it has no events, and the feed
 *   always continues from it; it never builds or changes a cursor. While {@code hasMore} is true it asks again at
 *   once, up to {@value #MAX_PAGES_PER_POLL} pages in one poll, and then tells the caller to poll again at once.</li>
 *   <li><b>The settle window</b> is the server's: an event reaches the log's readers only some seconds after it is
 *   written (§3.3, "As built in step 7"), so the head cursor does not pass events written just before it, and a page
 *   can end before the newest events. The feed takes each page as it comes and does not filter events by time.</li>
 *   <li><b>{@code 410 cursor-expired}</b>: events after the old cursor may be gone. The feed asks the listener to
 *   {@linkplain Listener#resync() re-read} what the desktop follows (the run statuses it has cached) and the
 *   announcement, then continues from the problem's head cursor ({@code Problem.cursor}). Without one it starts
 *   again at the head in the same poll. A cursor refused as malformed ({@code 400}, field error
 *   {@code invalid-cursor}) is treated the same way, from the head, so it is not asked again forever.</li>
 *   <li><b>Resyncs are rate-limited</b> (review round 8, fix 1): at most one per {@link #minResyncInterval()}
 *   (default {@value #DEFAULT_MIN_RESYNC_INTERVAL_SECONDS} s, system property {@value #MIN_RESYNC_INTERVAL_PROPERTY}).
 *   A server that answers {@code 410} or {@code invalid-cursor} on every poll (replicas with different cursor keys,
 *   say) would otherwise have the desktop re-read every cached run status on every poll. Within the interval the feed
 *   continues from the problem's head cursor (or the head) without resyncing, and owes one resync, done at the first
 *   poll after the interval has passed, so the statuses missed in the gap are still read again.</li>
 * </ul>
 *
 * <p>The cursor belongs to the feed, not to a connection: the desktop keeps one feed per signed-in user across
 * reconnects, so a reconnect continues where it stopped (the server's cursor survives restarts and any replica can
 * serve it), and an expired one is resynchronized as above.
 */
public final class V2EventFeed {

    private static final Logger lg = LogManager.getLogger(V2EventFeed.class);

    /** Events asked for per page (the endpoint's default; its maximum is 1,000). */
    public static final int PAGE_LIMIT = 500;

    /** Pages read in one poll while {@code hasMore} is true, before the poll returns and asks to be called again. */
    public static final int MAX_PAGES_PER_POLL = 20;

    /** Where the feed's events go. Called on the polling thread, in log order. */
    public interface Listener {

        /** A domain event to deliver as v0 delivered it. */
        void eventReceived(MessageEvent event);

        /**
         * The cursor expired: events may have been missed, so re-read the state they would have changed (the cached
         * run statuses). Called before the events after the new cursor are delivered.
         */
        void resync();

        /** The announcement was cleared (an event, or none current at a read of #10): a later same text is news. */
        default void announcementCleared() {
        }
    }

    /** Default of the shortest time between two resyncs. */
    public static final long DEFAULT_MIN_RESYNC_INTERVAL_SECONDS = 60;

    /** The largest interval the property may set (one day): longer values are clamped to it. */
    public static final long MAX_MIN_RESYNC_INTERVAL_SECONDS = 86_400;

    /** System property (seconds) overriding {@link #DEFAULT_MIN_RESYNC_INTERVAL_SECONDS}. */
    public static final String MIN_RESYNC_INTERVAL_PROPERTY = "vcell.api.v2.events.minResyncIntervalSeconds";

    private final Duration minResyncInterval;
    private final LongSupplier nanoClock;

    private String cursor = null;
    private String shownAnnouncement = null;
    /** A resync was asked, but the start at the head after it failed: resync again after the next one. */
    private boolean resyncOwed = false;
    /** When the last resync was asked (monotonic clock); null before the first. */
    private Long lastResyncNanos = null;
    /** A resync was needed within the interval of the last one: do it at the first poll after the interval. */
    private boolean resyncDeferred = false;
    private boolean unreadableLogged = false;

    /** A feed whose resyncs are at most one per {@value #MIN_RESYNC_INTERVAL_PROPERTY} seconds (default 60). */
    public V2EventFeed() {
        this(minResyncIntervalFromProperty(), System::nanoTime);
    }

    /**
     * A feed with this shortest time between two resyncs, read on this monotonic clock (nanoseconds).
     */
    public V2EventFeed(Duration minResyncInterval, LongSupplier nanoClock) {
        this.minResyncInterval = clamp(Objects.requireNonNull(minResyncInterval));
        this.nanoClock = Objects.requireNonNull(nanoClock);
    }

    /** The shortest time between two resyncs: {@value #MIN_RESYNC_INTERVAL_PROPERTY} seconds, default 60. */
    public static Duration minResyncIntervalFromProperty() {
        String value = System.getProperty(MIN_RESYNC_INTERVAL_PROPERTY);
        if (value != null) {
            try {
                long seconds = Long.parseLong(value.trim());
                if (seconds >= 0) {
                    if (seconds > MAX_MIN_RESYNC_INTERVAL_SECONDS) {
                        lg.warn("events: " + MIN_RESYNC_INTERVAL_PROPERTY + "=" + value + " is more than a day; using one day");
                    }
                    return clamp(Duration.ofSeconds(seconds));
                }
            } catch (NumberFormatException e) {
                // fall through to the default
            }
            lg.warn("events: ignoring " + MIN_RESYNC_INTERVAL_PROPERTY + "=" + value + " (not a whole number of seconds >= 0)");
        }
        return Duration.ofSeconds(DEFAULT_MIN_RESYNC_INTERVAL_SECONDS);
    }

    /** The shortest time between two resyncs. */
    public Duration minResyncInterval() {
        return minResyncInterval;
    }

    /** At most {@value #MAX_MIN_RESYNC_INTERVAL_SECONDS} s, so the interval in nanoseconds cannot overflow. */
    private static Duration clamp(Duration interval) {
        Duration max = Duration.ofSeconds(MAX_MIN_RESYNC_INTERVAL_SECONDS);
        return interval.isNegative() ? Duration.ZERO : interval.compareTo(max) > 0 ? max : interval;
    }

    /**
     * Whether this feed owes a resync it has not done yet (deferred by the rate limit, or owed after a failed start at
     * the head). A session that drops the feed carries it to the next one ({@link #oweResync}).
     */
    public synchronized boolean resyncPending() {
        return resyncDeferred || resyncOwed;
    }

    /**
     * A resync owed from an earlier feed (dropped with one pending): done at this feed's first start at the head,
     * before any event after it is delivered.
     */
    public synchronized void oweResync() {
        resyncOwed = true;
    }

    /** The cursor the next poll continues from; null before the first poll (tests and logging). */
    public synchronized String cursor() {
        return cursor;
    }

    /**
     * One poll of the log.
     *
     * @param v2       the connection's v2 calls
     * @param caller   the signed-in user, who owns every job and export event it receives (§3.3)
     * @param listener where events and the resync request go
     * @return true when more events are waiting: poll again at once
     * @throws ApiException when the log cannot be read (other than an expired cursor); the cursor is unchanged, so the
     *                      next poll asks again from the same place
     */
    public synchronized boolean poll(SimulationRunsClient v2, User caller, Listener listener) throws ApiException {
        if (cursor == null) {
            startAtHead(v2, caller, listener);
            if (resyncOwed || resyncDeferred) {
                // a resync whose start at the head failed: events between that resync and this head were not read;
                // or one deferred by the rate limit
                resyncOwed = false;
                resync(listener, null);
            }
            return false;
        }
        if (resyncDeferred) {
            resync(listener, null);   // done once the interval since the last one has passed
        }
        boolean recovered = false;
        for (int pages = 0; pages < MAX_PAGES_PER_POLL; pages++) {
            EventPage page;
            try {
                page = v2.listMyEvents(cursor, PAGE_LIMIT);
            } catch (ApiException e) {
                boolean expired = e.getCode() == 410;
                boolean invalid = isInvalidCursor(e);
                if (!(expired || invalid) || recovered) {
                    throw e;
                }
                Problem problem = SimulationControllerV2Facade.problemOf(e);
                String head = expired && problem != null ? problem.cursor() : null;
                recovered = true;
                resync(listener, "the event cursor " + (expired ? "expired" : "was refused as invalid")
                        + "; continuing from " + (head == null ? "the head" : "the server's head cursor"));
                if (head == null) {
                    // no cursor to continue from: start at the head now, so nothing after it is skipped; if that
                    // fails, the next successful start at the head resyncs once more
                    cursor = null;
                    resyncOwed = true;
                    startAtHead(v2, caller, listener);
                    resyncOwed = false;
                    return false;
                }
                cursor = head;
                readAnnouncement(v2, listener);
                continue;
            }
            deliver(page, caller, listener);
            if (page.nextCursor() != null) {
                cursor = page.nextCursor();
            }
            if (!page.hasMore()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Asks the listener to resync, unless the last resync was less than {@link #minResyncInterval} ago: then the resync
     * is deferred to the first poll after the interval.
     *
     * @param why what made the resync necessary, for the log; null for a resync owed or deferred earlier
     */
    private void resync(Listener listener, String why) {
        long now = nanoClock.getAsLong();
        if (lastResyncNanos != null && now - lastResyncNanos < minResyncInterval.toNanos()) {
            if (!resyncDeferred) {
                lg.warn("events: " + (why == null ? "a resync is owed" : why) + "; the followed statuses were read again"
                        + " less than " + minResyncInterval.toSeconds() + " s ago, so they are read again once that has passed");
            } else if (lg.isDebugEnabled() && why != null) {
                lg.debug("events: " + why + "; resync still deferred");
            }
            resyncDeferred = true;
            return;
        }
        lg.warn("events: " + (why == null ? "a resync is owed" : why) + "; reading the followed statuses again");
        lastResyncNanos = now;
        resyncDeferred = false;
        listener.resync();
    }

    /**
     * A cursor the server refuses as malformed ({@code 400} with an {@code invalid-cursor} field error): after the
     * database clock stepped back (a cursor dated ahead of it), or a cursor format this server no longer reads. Asking
     * again with it would fail forever, so the feed starts again at the head, as for an expired cursor.
     */
    static boolean isInvalidCursor(ApiException e) {
        return SimulationControllerV2Facade.isInvalidCursor(e);
    }

    private void startAtHead(SimulationRunsClient v2, User caller, Listener listener) throws ApiException {
        EventPage head = v2.listMyEvents(null, PAGE_LIMIT);
        deliver(head, caller, listener);   // none, by the endpoint's contract
        cursor = head.nextCursor();
        lg.info("events: reading /api/v2 events from the head of the log");
        readAnnouncement(v2, listener);
    }

    private void deliver(EventPage page, User caller, Listener listener) {
        if (page.items() == null) {
            return;
        }
        for (Event event : page.items()) {
            MessageEvent domain;
            try {
                domain = EventMapper.toDomain(event, caller);
            } catch (RuntimeException e) {
                if (!unreadableLogged) {
                    unreadableLogged = true;
                    lg.warn("events: leaving out an event this client cannot read (" + e.getMessage() + ")", e);
                }
                continue;
            }
            if (event instanceof AnnouncementEvent a) {
                shownAnnouncement = a.message();   // null: cleared
                if (a.message() == null) {
                    listener.announcementCleared();
                }
            }
            if (domain != null) {
                listener.eventReceived(domain);
            }
        }
    }

    /**
     * The current announcement (#10), shown unless it is the one shown last: a change while the feed was not reading
     * (before its start, or past an expired cursor) is shown once. Failures are logged; they never fail the poll.
     */
    private void readAnnouncement(SimulationRunsClient v2, Listener listener) {
        try {
            Announcement current = v2.getAnnouncement();
            String message = current == null ? null : current.message();
            if (message != null && !Objects.equals(message, shownAnnouncement)) {
                shownAnnouncement = message;
                MessageEvent broadcast = EventMapper.toDomain(new AnnouncementEvent("announcement", current.updatedAt(), message));
                if (broadcast != null) {
                    listener.eventReceived(broadcast);
                }
            }
        } catch (ApiException e) {
            if (e.getCode() == 404) {
                shownAnnouncement = null;   // none now: the same text announced again later is shown again
                listener.announcementCleared();
            } else {
                lg.warn("events: reading the current announcement failed (HTTP " + e.getCode() + ")", e);
            }
        } catch (RuntimeException e) {
            lg.warn("events: reading the current announcement failed", e);
        }
    }
}
