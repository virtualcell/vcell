package org.vcell.api.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.api.messaging.V2EventFeed;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.User;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.server.SimulationController;

/**
 * The desktop's v2 events, as the event poll ({@link AsynchMessageManager}) uses them when the session's run control
 * is on /api/v2 (docs/api-v2-run-control-design.md §4.1 point 4; step 8b).
 *
 * <p><b>Both feeds, merged</b> ({@link #merge}). In a v2 session the v2 log replaces v1 {@code /export/status}, which is
 * no longer read, and the v0 poll keeps running: it is the connection's heartbeat, the only carrier of data-job events
 * (v2 has them with Phase 3) and of export events from the legacy JMS export path (no v2 writer), and a second source
 * of job events and broadcasts:
 * <ul>
 *   <li><b>Job events from both feeds are applied.</b> v2 job events exist only where sched writes them (3b; its kill
 *   switch {@code vcell.eventlog.enabled}); v0's keep a session's statuses moving where it does not. Applying one
 *   change twice is harmless: {@code SimulationStatus.updateFromJobEvent} ignores an older or superseded event, and
 *   {@code ClientJobManager} announces each failure once.</li>
 *   <li><b>Broadcasts from both are shown</b> until the old broadcast sender is retired, but a broadcast whose text is
 *   the one shown last is not shown again, so one announcement sent both ways pops up once.</li>
 *   <li><b>An export's completion is delivered once</b> per export job (the download prompt), whichever feed brings it,
 *   also if a feed replays it.</li>
 * </ul>
 *
 * <p><b>One feed per user, only while the session uses v2.</b> The cursor survives reconnects of the same user that stay
 * on v2 (the server's cursor is good on any replica and after restarts). Another user's sign-in, or any poll of a
 * session that does not use v2 ({@link #reset}), starts a new feed at the head, so a session that goes v2, RPC, v2 never
 * replays the events it saw before.
 *
 * <p><b>When the v2 feed fails</b> (other than an expired or invalid cursor, which the feed resynchronizes), the
 * failure is logged and the poll goes on with v0's events; the facade is told job events stopped, so it follows runs by
 * polling again ({@link SimulationControllerV2Facade#eventsStopped}). A v2 event failure never drops the connection:
 * the v0 heartbeat decides that. The facade counts on v2 events only after it actually received {@code simulation-job}
 * events ({@link SimulationControllerV2Facade#jobEventsReceived}); a successful poll without any proves nothing.
 */
final class V2EventSession {

    private static final Logger lg = LogManager.getLogger(V2EventSession.class);

    /** Export completions remembered for de-duplication. */
    static final int REMEMBERED_EXPORTS = 1000;

    /** One poll's result: the domain events in log order, whether to resynchronize first, whether more are waiting. */
    record Result(List<MessageEvent> events, boolean resync, boolean more) {
        static final Result NONE = new Result(List.of(), false, false);
    }

    private V2EventFeed feed = null;
    private String feedUser = null;
    private int consecutiveFailures = 0;
    private String lastBroadcastText = null;
    private final Map<Long, Boolean> completedExports = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
            return size() > REMEMBERED_EXPORTS;
        }
    };

    /**
     * The facade whose v2 calls the session's events are read through, or null when the session reads v0 events: a
     * controller that is not the v2 facade (a local connection), or a facade whose capability check chose RPC (the
     * server does not list {@code simulations.runs}). The first call makes that check, once per connection.
     */
    static SimulationControllerV2Facade sourceOf(SimulationController controller) {
        return controller instanceof SimulationControllerV2Facade facade && facade.usesV2() ? facade : null;
    }

    /** The session does not use v2 (now): forget the feed, so a later v2 session starts at the head. */
    synchronized void reset() {
        if (feed != null) {
            lg.info("events: this session reads v0 events; the v2 event feed starts at the head when it is used again");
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
            feed = new V2EventFeed();
            feedUser = caller.getName();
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
            });
            consecutiveFailures = 0;
            if (events.stream().anyMatch(e -> e instanceof SimulationJobStatusEvent)) {
                facade.jobEventsReceived();
            }
            return new Result(events, resync[0], more);
        } catch (ApiException | RuntimeException e) {
            consecutiveFailures++;
            facade.eventsStopped();
            if (consecutiveFailures == 1 || consecutiveFailures % 100 == 0) {
                lg.warn("events: reading /api/v2 events failed (" + consecutiveFailures + " in a row; HTTP "
                        + (e instanceof ApiException a ? a.getCode() : "-") + "); v0 job events and polling carry runs meanwhile", e);
            }
            // events read before the failure in this poll are still delivered; the cursor is past them
            return new Result(events, resync[0], false);
        }
    }

    /**
     * One poll's events from both feeds, in the order delivered (v0's, then v2's), with a broadcast whose text was
     * the last one shown and a repeated export completion left out.
     */
    synchronized MessageEvent[] merge(MessageEvent[] v0Events, List<MessageEvent> v2Events) {
        List<MessageEvent> merged = new ArrayList<>();
        List<MessageEvent> all = new ArrayList<>();
        if (v0Events != null) {
            all.addAll(List.of(v0Events));
        }
        all.addAll(v2Events);
        for (MessageEvent event : all) {
            if (event instanceof VCellMessageEvent broadcast
                    && broadcast.getEventTypeID() == VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST) {
                String text = broadcast.getMessageData() == null ? null : Objects.toString(broadcast.getMessageData().getData(), null);
                if (text != null && text.equals(lastBroadcastText)) {
                    continue;
                }
                lastBroadcastText = text;
            } else if (event instanceof ExportEvent export && export.getEventType() == ExportProgressType.EXPORT_COMPLETE) {
                if (completedExports.put(export.getJobID(), Boolean.TRUE) != null) {
                    continue;
                }
            }
            merged.add(event);
        }
        return merged.toArray(new MessageEvent[0]);
    }
}
