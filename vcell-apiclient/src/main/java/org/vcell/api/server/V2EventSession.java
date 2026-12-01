package org.vcell.api.server;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.api.messaging.V2EventFeed;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.User;

import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.server.SimulationController;

/**
 * The desktop's v2 events, as the event poll ({@link AsynchMessageManager}) uses them when the session's run control
 * is on /api/v2 (docs/api-v2-run-control-design.md §4.1 point 4; step 8b).
 *
 * <p><b>Which feed delivers what.</b> A session reads v2 events <em>or</em> v0's job and broadcast events plus v1
 * {@code /export/status}, never both for the same events:
 * <ul>
 *   <li>v2 {@code simulation-job} events replace v0's job events, v2 {@code announcement} events and #10 replace v0's
 *   broadcasts, and v2 {@code export-job} events replace v1 {@code /export/status} (the export pod writes both from
 *   the same events). So in a v2 session those v0 events are dropped ({@link #withoutKindsV2Carries}) and v1 export
 *   status is not read.</li>
 *   <li>The v0 poll itself keeps running: it is the connection's heartbeat (three failed polls in a row reconnect),
 *   and it still carries what v2 has no writer for: data-job events (background time series, Phase 3) and export
 *   events of the legacy JMS export path, which sends nothing to the log (§3.2, §3.8). Nothing else carries those,
 *   so they cannot arrive twice.</li>
 * </ul>
 *
 * <p><b>One feed per user.</b> The cursor survives reconnects of the same user (the server's cursor is good on any
 * replica and after restarts); another user's sign-in starts a new feed at the head.
 *
 * <p><b>When the feed fails</b> (other than an expired cursor, which the feed resynchronizes), the failure is logged
 * and the poll goes on; the facade is told events are not arriving, so it follows runs by polling again
 * ({@link SimulationControllerV2Facade#setEventsDelivered}). A v2 event failure never drops the connection: the v0
 * heartbeat decides that.
 */
final class V2EventSession {

    private static final Logger lg = LogManager.getLogger(V2EventSession.class);

    /** One poll's result: the domain events in log order, whether to resynchronize first, whether more are waiting. */
    record Result(List<MessageEvent> events, boolean resync, boolean more) {
        static final Result NONE = new Result(List.of(), false, false);
    }

    private V2EventFeed feed = null;
    private String feedUser = null;
    private int consecutiveFailures = 0;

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
            facade.setEventsDelivered(true);
            return new Result(events, resync[0], more);
        } catch (ApiException | RuntimeException e) {
            consecutiveFailures++;
            facade.setEventsDelivered(false);
            if (consecutiveFailures == 1 || consecutiveFailures % 100 == 0) {
                lg.warn("events: reading /api/v2 events failed (" + consecutiveFailures + " in a row; HTTP "
                        + (e instanceof ApiException a ? a.getCode() : "-") + "); runs are followed by polling meanwhile", e);
            }
            // events read before the failure in this poll are still delivered; the cursor is past them
            return new Result(events, resync[0], false);
        }
    }

    /**
     * The facade whose v2 calls the session's events are read through, or null when the session reads v0 events: a
     * controller that is not the v2 facade (a local connection), or a facade whose capability check chose RPC (the
     * server does not list {@code simulations.runs}). The first call makes that check, once per connection.
     */
    static SimulationControllerV2Facade sourceOf(SimulationController controller) {
        return controller instanceof SimulationControllerV2Facade facade && facade.usesV2() ? facade : null;
    }

    /** The v0 events a v2 session drops because v2 carries them: job status events and broadcasts. */
    static MessageEvent[] withoutKindsV2Carries(MessageEvent[] v0Events) {
        if (v0Events == null) {
            return new MessageEvent[0];
        }
        return Stream.of(v0Events)
                .filter(e -> !(e instanceof SimulationJobStatusEvent) && !(e instanceof VCellMessageEvent))
                .toArray(MessageEvent[]::new);
    }
}
