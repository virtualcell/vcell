package org.vcell.api.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.api.messaging.V2EventFeed;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageData;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.server.SimulationController;

/**
 * The desktop's v2 events, as the event poll ({@link AsynchMessageManager}) reads them for every signed-in session
 * (docs/api-v2-run-control-design.md §4.1 point 4; step 8b). There is no capability check and no fallback to v0 job
 * events (decision of 2026-12-02): the session reads v2 events whatever {@code GET /api/v2/capabilities} lists.
 *
 * <p><b>v0 {@code /events} only for what v2 does not carry</b> ({@link #merge}). The v2 log replaces v1
 * {@code /export/status}, which the desktop no longer reads, and carries the job events. The v0 poll keeps running, not
 * as a fallback, but for what has no v2 writer yet: it is the connection's heartbeat, the only carrier of data-job
 * events (v2 has them with Phase 3) and of export events from the legacy JMS export path, and the carrier of broadcasts
 * from the old broadcast sender. Its job events are dropped: v2's carry every change sched writes, and where sched
 * writes none (its kill switch {@code vcell.eventlog.enabled}) the facade follows the runs by polling v2
 * ({@link SimulationControllerV2Facade#isEventsDelivered}).
 * <ul>
 *   <li><b>Broadcasts from both are shown</b> until the old broadcast sender is retired, but a text shown in the last
 *   {@value #BROADCAST_WINDOW_MILLIS} ms (of the last {@value #REMEMBERED_BROADCASTS} shown) is not shown again, so one
 *   announcement sent both ways pops up once. A deliberate repeat after the window shows, and so does a text set again
 *   after the announcement was cleared.</li>
 *   <li><b>An export's completion is delivered once</b> per export job (the download prompt), whichever feed brings it,
 *   also if a feed replays it.</li>
 * </ul>
 *
 * <p><b>One feed per user.</b> The cursor survives reconnects of the same user (the server's cursor is good on any
 * replica and after restarts). Another user's sign-in, or a guest's poll ({@link #reset}: a guest has no
 * {@code /users/me} and reads v0 events alone), starts a new feed at the head.
 *
 * <p><b>When the v2 feed fails</b> (other than an expired or invalid cursor, which the feed resynchronizes), the
 * failure is logged and the next poll asks v2 again; the facade is told job events stopped, so it follows runs by
 * polling v2 meanwhile ({@link SimulationControllerV2Facade#eventsStopped}). The failure is returned
 * ({@link Result#failure}); with the events switch off a v2 event failure never drops the connection (the v0 heartbeat
 * decides that), with it on the v2 poll is the heartbeat ({@link AsynchMessageManager}). The facade counts on v2 events only after it actually received
 * {@code simulation-job} events ({@link SimulationControllerV2Facade#jobEventsReceived}); a successful poll without any
 * proves nothing.
 */
final class V2EventSession {

    private static final Logger lg = LogManager.getLogger(V2EventSession.class);

    /** Export completions remembered for de-duplication. */
    static final int REMEMBERED_EXPORTS = 1000;

    /**
     * One poll's result: the domain events in log order, whether to resynchronize first, whether more are waiting, and
     * why the log could not be read (null when it could; with the events switch on, a failed heartbeat).
     */
    record Result(List<MessageEvent> events, boolean resync, boolean more, Exception failure) {
        static final Result NONE = new Result(List.of(), false, false, null);
    }

    private V2EventFeed feed = null;
    private String feedUser = null;
    /** A dropped feed owed a resync (review of round 8): the next feed resyncs at its start at the head. */
    private boolean resyncCarried = false;
    private int consecutiveFailures = 0;
    /** Broadcast texts remembered for de-duplication: at most this many ... */
    static final int REMEMBERED_BROADCASTS = 10;
    /** ... shown at most this long ago (the two feeds deliver one announcement seconds apart). */
    static final long BROADCAST_WINDOW_MILLIS = 120_000;

    /** A broadcast shown, with when (monotonic clock). */
    private record Shown(String text, long nanos) {
    }

    private final Deque<Shown> recentBroadcasts = new ArrayDeque<>();
    private LongSupplier nanoClock = System::nanoTime;

    /** Export completions delivered, by export job id (the most recent {@value #REMEMBERED_EXPORTS}). */
    private final Set<Long> completedExports = Collections.newSetFromMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
            return size() > REMEMBERED_EXPORTS;
        }
    });

    /** Marks, in one poll's events, where the announcement was cleared (never delivered). */
    static final MessageEvent ANNOUNCEMENT_CLEARED = new VCellMessageEvent(V2EventSession.class, "announcement-cleared",
            new MessageData(""), -1, null);

    /** Tests: the monotonic clock (nanoseconds) of the broadcast window and of the feed's resync rate limit. */
    synchronized void setNanoClock(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /**
     * The facade whose v2 calls the session's events are read through: every remote connection's controller. Null only
     * for a controller that is not the v2 facade (a local connection, which does not poll for events). No capability
     * is checked.
     */
    static SimulationControllerV2Facade sourceOf(SimulationController controller) {
        return controller instanceof SimulationControllerV2Facade facade ? facade : null;
    }

    /** The session reads no v2 events (a guest): forget the feed, so a later signed-in session starts at the head. */
    synchronized void reset() {
        if (feed != null) {
            lg.info("events: this session reads no v2 events; the v2 event feed starts at the head when it is used again");
        }
        dropFeed();
    }

    /** Drops the feed, carrying a resync it still owed to the next one. */
    private void dropFeed() {
        if (feed != null && feed.resyncPending()) {
            resyncCarried = true;
        }
        feed = null;
        feedUser = null;
    }

    /** One poll of the caller's v2 event log, through the facade's v2 calls. Never throws. */
    synchronized Result poll(SimulationControllerV2Facade facade, User caller) {
        if (caller == null) {
            return Result.NONE;
        }
        if (feed == null || !caller.getName().equals(feedUser)) {
            dropFeed();
            feed = new V2EventFeed(V2EventFeed.minResyncIntervalFromProperty(), () -> nanoClock.getAsLong());
            feedUser = caller.getName();
            if (resyncCarried) {
                resyncCarried = false;
                feed.oweResync();   // the dropped feed's resync was deferred or owed: the cached statuses are read again
            }
        }
        List<MessageEvent> events = new ArrayList<>();
        boolean[] resync = {false};
        try {
            boolean more = feed.poll(facade.v2Client(), caller, new V2EventFeed.Listener() {
                @Override
                public void eventReceived(MessageEvent event) {
                    events.add(event);
                }

                @Override
                public void resync() {
                    resync[0] = true;
                }

                @Override
                public void announcementCleared() {
                    events.add(ANNOUNCEMENT_CLEARED);
                }
            });
            consecutiveFailures = 0;
            List<KeyValue> heardFrom = new ArrayList<>();
            boolean jobEvents = false;
            for (MessageEvent event : events) {
                if (event instanceof SimulationJobStatusEvent jobEvent) {
                    jobEvents = true;
                    if (jobEvent.getVCSimulationIdentifier() != null) {
                        heardFrom.add(jobEvent.getVCSimulationIdentifier().getSimulationKey());
                    }
                }
            }
            if (jobEvents) {
                // the feed is fresh, and so is each of these simulations (the facade reads a silent one over v2)
                facade.jobEventsReceived(heardFrom);
            }
            return new Result(events, resync[0], more, null);
        } catch (ApiException | RuntimeException e) {
            consecutiveFailures++;
            facade.eventsStopped();
            if (consecutiveFailures == 1 || consecutiveFailures % 100 == 0) {
                lg.warn("events: reading /api/v2 events failed (" + consecutiveFailures + " in a row; HTTP "
                        + (e instanceof ApiException a ? a.getCode() : "-") + "); polling run status over v2 carries runs meanwhile", e);
            }
            // events read before the failure in this poll are still delivered; the cursor is past them
            return new Result(events, resync[0], false, e);
        }
    }

    /**
     * One poll's events from both feeds, in the order delivered (v0's, then v2's): v0's job events left out (v2 carries
     * them), and a broadcast whose text was shown recently and a repeated export completion left out.
     */
    synchronized MessageEvent[] merge(MessageEvent[] v0Events, List<MessageEvent> v2Events) {
        List<MessageEvent> merged = new ArrayList<>();
        List<MessageEvent> all = new ArrayList<>();
        if (v0Events != null) {
            for (MessageEvent event : v0Events) {
                if (!(event instanceof SimulationJobStatusEvent)) {
                    all.add(event);   // v0 is read for data-job, legacy export and broadcast events, not job events
                }
            }
        }
        all.addAll(v2Events);
        for (MessageEvent event : all) {
            if (event == ANNOUNCEMENT_CLEARED) {
                recentBroadcasts.clear();   // the same text set again is a new announcement
                continue;
            }
            if (event instanceof VCellMessageEvent broadcast
                    && broadcast.getEventTypeID() == VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST) {
                String text = broadcast.getMessageData() == null ? null : Objects.toString(broadcast.getMessageData().getData(), null);
                if (text != null && shownRecently(text)) {
                    continue;
                }
                remember(text);
            } else if (event instanceof ExportEvent export) {
                // a final event once per export job: the feed's, or the one an X2 read stands for (ExportsV2Facade);
                // nothing after it (a feed backlog read after an X2 read would put the row back to "in progress")
                boolean isFinal = export.getEventType() == ExportProgressType.EXPORT_COMPLETE
                        || export.getEventType() == ExportProgressType.EXPORT_FAILURE;
                if (isFinal ? !completedExports.add(export.getJobID()) : completedExports.contains(export.getJobID())) {
                    continue;
                }
            }
            merged.add(event);
        }
        return merged.toArray(new MessageEvent[0]);
    }

    private boolean shownRecently(String text) {
        long now = nanoClock.getAsLong();
        long window = TimeUnit.MILLISECONDS.toNanos(BROADCAST_WINDOW_MILLIS);
        recentBroadcasts.removeIf(shown -> now - shown.nanos() > window);
        return recentBroadcasts.stream().anyMatch(shown -> shown.text().equals(text));
    }

    private void remember(String text) {
        if (text == null) {
            return;
        }
        recentBroadcasts.addLast(new Shown(text, nanoClock.getAsLong()));
        while (recentBroadcasts.size() > REMEMBERED_BROADCASTS) {
            recentBroadcasts.removeFirst();
        }
    }
}
