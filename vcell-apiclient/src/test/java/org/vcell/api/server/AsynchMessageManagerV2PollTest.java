package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.events.SimulationJobEvent;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.server.JobManager;
import cbit.vcell.server.SimulationController;

/**
 * The desktop's event poll (docs/api-v2-run-control-design.md §4.1 point 4; step 8b): a signed-in session always reads
 * v2 events, with no capability check (decision of 2026-12-02); after an expired cursor the followed statuses are read
 * again <em>before</em> the events after the new cursor are delivered; v0's job events are not delivered (v0 is read
 * only for what v2 does not carry); a guest reads v0 alone; and while the log has more ({@code hasMore}) the next poll
 * is scheduled at once.
 */
@Tag("Fast")
public class AsynchMessageManagerV2PollTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));

    private final List<String> order = new CopyOnWriteArrayList<>();
    private final List<Long> scheduledDelays = new CopyOnWriteArrayList<>();
    private final V2EventSessionTest.FakeEvents v2 = new V2EventSessionTest.FakeEvents();
    private final List<MessageEvent> v0Events = new ArrayList<>();
    private final MessageEvent v0JobEvent = new SimulationJobStatusEvent(this, "SimID_1002", null, null, null, OWNER.getName());

    /** Records each scheduled poll's delay and never runs it: the test calls poll() itself. */
    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1) {
        @Override
        public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            scheduledDelays.add(unit.toSeconds(delay));
            return super.schedule(() -> { }, 1, TimeUnit.HOURS);
        }
    };

    @AfterEach
    public void stop() {
        executor.shutdownNow();
    }

    private AsynchMessageManager pollingManager() {
        return pollingManager("owner");
    }

    private AsynchMessageManager pollingManager(String userName) {
        SimulationControllerV2Facade facade = new SimulationControllerV2Facade(V2EventSessionTest.NO_RPC, v2, 0);
        ClientJobManager jobManager = new ClientJobManager(null, () -> 0L) {
            @Override
            public void resyncSimulationStatuses() {
                order.add("resync");
            }
        };
        ClientServerManager csm = new ClientServerManager(null, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", userName), null, null) {
            @Override
            public boolean isLocalConnection() {
                return false;
            }

            @Override
            public boolean isStatusConnected() {
                return true;
            }

            @Override
            public MessageEvent[] getMessageEvents() {
                MessageEvent[] events = v0Events.toArray(new MessageEvent[0]);
                v0Events.clear();
                return events;
            }

            @Override
            public synchronized SimulationController getSimulationController() {
                return facade;
            }

            @Override
            public synchronized User getUser() {
                return OWNER;
            }

            @Override
            public JobManager getJobManager() {
                return jobManager;
            }
        };
        AsynchMessageManager amm = new AsynchMessageManager(csm, executor);
        amm.addSimulationJobStatusListener(event -> order.add(event == v0JobEvent ? "v0 job event"
                : "v2 job event " + event.getVCSimulationIdentifier().getSimulationKey()));
        amm.startPolling();
        return amm;
    }

    private static SimulationJobEvent v2JobEvent(String eventId) {
        return V2EventSessionTest.v2JobEvent(eventId);
    }

    @Test
    public void afterAnExpiredCursorTheResyncRunsBeforeTheNewEventsAreDelivered() {
        AsynchMessageManager amm = pollingManager();
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();   // head
        v0Events.add(v0JobEvent);
        v2.pages.add(new ApiException(410, "HTTP 410", null,
                "{\"type\":\"/api/problems/cursor-expired\",\"title\":\"t\",\"status\":410,\"cursor\":\"h\"}"));
        v2.pages.add(new EventPage(List.of(v2JobEvent("201")), "h2", false));
        amm.poll();
        assertEquals(List.of("resync", "v2 job event 1001"), order,
                "resync first; v0's job events are not delivered (v2 carries them)");
        assertEquals(3L, scheduledDelays.get(scheduledDelays.size() - 1), "nothing more waiting: the usual 3 s");
    }

    @Test
    public void aSignedInSessionReadsV2EventsAndMakesNoCapabilitiesRequest() {
        AsynchMessageManager amm = pollingManager();
        v2.pages.add(new EventPage(List.of(v2JobEvent("201")), "c1", false));
        amm.poll();
        assertEquals(List.of("events after=null"), v2.calls, "the event log is read, and nothing is asked first");
        assertEquals(List.of("v2 job event 1001"), order);
    }

    @Test
    public void aGuestReadsV0EventsAloneAsBefore() {
        AsynchMessageManager amm = pollingManager(User.VCELL_GUEST_NAME);
        v0Events.add(v0JobEvent);
        amm.poll();
        assertEquals(List.of(), v2.calls, "a guest has no /users/me events");
        assertEquals(List.of("v0 job event"), order, "a guest's job events come from v0, as before");
    }

    @Test
    public void whileTheLogHasMoreTheNextPollIsScheduledAtOnce() {
        AsynchMessageManager amm = pollingManager();
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        for (int i = 0; i < org.vcell.api.messaging.V2EventFeed.MAX_PAGES_PER_POLL; i++) {
            v2.pages.add(new EventPage(List.of(), "c" + i, true));
        }
        amm.poll();
        assertEquals(0L, scheduledDelays.get(scheduledDelays.size() - 1), "hasMore: schedule(0)");
    }
}
