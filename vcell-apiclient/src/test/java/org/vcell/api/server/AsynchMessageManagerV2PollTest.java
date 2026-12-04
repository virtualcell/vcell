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
 * is scheduled at once. A session that is not signed in polls its announcement every 60 s, a signed-in one its events
 * every 3 s (docs/api-v2-anonymous-limits-design.md D20-12, amended 2026-12-04).
 */
@Tag("Fast")
public class AsynchMessageManagerV2PollTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));

    private final List<String> order = new CopyOnWriteArrayList<>();
    private final List<Long> scheduledDelays = new CopyOnWriteArrayList<>();
    private final V2EventSessionTest.FakeEvents v2 = new V2EventSessionTest.FakeEvents();
    private final List<MessageEvent> v0Events = new ArrayList<>();
    private final MessageEvent v0JobEvent = new SimulationJobStatusEvent(this, "SimID_1002", null, null, null, OWNER.getName());
    /** Each time the poll declared the connection lost (and would start reconnecting). */
    private final List<String> disconnects = new CopyOnWriteArrayList<>();
    /** v0 /events fails with this, if set. */
    private java.io.IOException v0Failure = null;
    /** Who the session is signed in as; null: connected without signing in. */
    private volatile User signedInAs = null;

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
        signedInAs = userName == null ? null : OWNER;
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
            public MessageEvent[] getMessageEvents() throws java.io.IOException {
                if (v0Failure != null) {
                    throw v0Failure;
                }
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
                return signedInAs;   // null: connected without signing in
            }

            @Override
            void setDisconnected() {
                disconnects.add("disconnected");
            }

            @Override
            public JobManager getJobManager() {
                return jobManager;
            }
        };
        AsynchMessageManager amm = new AsynchMessageManager(csm, executor) {
            @Override
            protected void fireVCellMessageEvent(cbit.rmi.event.VCellMessageEvent event) {
                order.add("broadcast " + event.getMessageData().getData());
            }
        };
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
    public void notSignedInReadsTheAnnouncementAloneNeitherV0NorItsEvents() {
        AsynchMessageManager amm = pollingManager(null);
        v0Events.add(v0JobEvent);
        v2.announcement = "maintenance at noon";
        amm.poll();
        assertEquals(List.of(), v2.calls, "no /users/me events");
        assertEquals(List.of("announcement"), v2.announcementCalls(), "only the announcement");
        assertEquals(1, v0Events.size(), "v0 /events not read: it needs a token");
        assertEquals(List.of("broadcast maintenance at noon"), order);
        amm.poll();
        assertEquals(List.of("broadcast maintenance at noon"), order, "shown once");
    }

    @Test
    public void notSignedInThreeFailedAnnouncementPollsReconnect() {
        AsynchMessageManager amm = pollingManager(null);
        v2.announcementFailure = new ApiException(0, "no answer");
        amm.poll();
        amm.poll();
        assertEquals(0, disconnects.size(), "two failures: not yet");
        amm.poll();
        assertEquals(1, disconnects.size(), "the announcement poll is the heartbeat: the third failure reconnects");
    }

    @Test
    public void signedInThreeFailedV0PollsReconnectAsBefore() {
        // the control: signed in, the heartbeat is still v0 /events
        AsynchMessageManager amm = pollingManager();
        v0Failure = new java.io.IOException("v0 down");
        for (int i = 0; i < 3; i++) {
            v2.pages.add(new EventPage(List.of(), "c" + i, false));
            amm.poll();
        }
        assertEquals(1, disconnects.size());
    }

    private long lastDelay() {
        return scheduledDelays.get(scheduledDelays.size() - 1);
    }

    @Test
    public void notSignedInTheHeartbeatIsEverySixtySeconds() {
        // a classroom of signed-out desktops shares one address (D20-12, amended 2026-12-04)
        AsynchMessageManager amm = pollingManager(null);
        assertEquals(List.of(3L), scheduledDelays, "the first poll soon after polling starts");
        v2.announcement = "maintenance at noon";
        amm.poll();
        assertEquals(60L, lastDelay(), "then the announcement once a minute");
        assertEquals(60L, AsynchMessageManager.SIGNED_OUT_POLL_SECONDS);
        v2.announcement = null;
        amm.poll();
        assertEquals(60L, lastDelay(), "no announcement: still once a minute");
    }

    @Test
    public void signedInTheEventPollStaysEveryThreeSeconds() {
        // the control: the signed-in poll is unchanged
        AsynchMessageManager amm = pollingManager();
        for (int i = 0; i < 3; i++) {
            v2.pages.add(new EventPage(List.of(), "c" + i, false));
            amm.poll();
            assertEquals(3L, lastDelay());
        }
    }

    @Test
    public void notSignedInAFailedHeartbeatIsRetriedInThreeSecondsAndTheThirdReconnects() {
        AsynchMessageManager amm = pollingManager(null);
        amm.poll();
        assertEquals(60L, lastDelay());
        v2.announcementFailure = new ApiException(0, "no answer");
        amm.poll();
        assertEquals(3L, lastDelay(), "a failure is retried soon, not a minute later");
        amm.poll();
        assertEquals(3L, lastDelay());
        assertEquals(0, disconnects.size());
        amm.poll();
        assertEquals(1, disconnects.size(), "the third failure in a row reconnects, as before");
        // reconnected (polling started again, the reconnector's doing): soon, then once a minute again
        v2.announcementFailure = null;
        amm.startPolling();
        assertEquals(3L, lastDelay());
        amm.poll();
        assertEquals(60L, lastDelay());
    }

    @Test
    public void signingInAfterASignedOutSessionPollsEventsAtOnceNotAMinuteLater() {
        AsynchMessageManager amm = pollingManager(null);
        amm.poll();
        assertEquals(60L, lastDelay());
        // a sign-in connects again: polling is stopped and started (ClientServerManager.connect)
        signedInAs = OWNER;
        amm.stopPolling();
        amm.startPolling();
        assertEquals(3L, lastDelay(), "the signed-in session's first poll is not a minute away");
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        assertEquals(3L, lastDelay());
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
