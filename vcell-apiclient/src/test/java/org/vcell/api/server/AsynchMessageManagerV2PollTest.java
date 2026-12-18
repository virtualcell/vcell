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
import org.vcell.api.messaging.V0EventsOnDemand;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.server.JobManager;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.server.SimulationController;

/**
 * The desktop's event poll (docs/api-v2-run-control-design.md §4.1 point 4; step 8b): a signed-in session always reads
 * v2 events, with no capability check (decision of 2026-12-02); after an expired cursor the followed statuses are read
 * again <em>before</em> the events after the new cursor are delivered; v0's job events are not delivered (v0 is read
 * only for what v2 does not carry); a guest reads v0 alone; and while the log has more ({@code hasMore}) the next poll
 * is scheduled at once. A session that is not signed in polls its announcement every 60 s, a signed-in one its events
 * every 3 s (docs/api-v2-anonymous-limits-design.md D20-12, amended 2026-12-04).
 * <p>
 * With the events switch on (docs/api-v2-identity-events-design.md §5.3, EV-1) the v2 poll is the signed-in heartbeat,
 * and v0 is read only while an RPC waits for its events ({@link V0EventsOnDemand}), its failures not counted.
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
    /** getSimulationController() throws this, if set (no connection's controller: no v2 feed). */
    private volatile RuntimeException noController = null;
    /** The events switch the manager is built with. */
    private boolean eventsV2 = false;
    /** v0 /events requests made (each read of the stubbed v0). */
    private int v0Requests = 0;
    /** With the switch on, the sender's on-demand reader (as RemoteProxyRpcSender uses it). */
    private final V0EventsOnDemand v0Demand = new V0EventsOnDemand(() -> true, System::nanoTime);

    /** Each scheduled poll's delay in milliseconds. */
    private final List<Long> scheduledMillis = new CopyOnWriteArrayList<>();
    /** Each scheduled poll's handle. */
    private final List<ScheduledFuture<?>> scheduledHandles = new CopyOnWriteArrayList<>();
    /** The fast interval the manager is built with (ms). */
    private long exportPollMillis = AsynchMessageManager.DEFAULT_EXPORT_POLL_MILLIS;

    /**
     * Records each scheduled poll's delay and never runs it (the test calls poll() itself): its handle is a no-op an
     * hour away that reports the requested delay as its remaining delay, so no assertion depends on the wall clock.
     */
    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1) {
        @Override
        public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            scheduledDelays.add(unit.toSeconds(delay));
            scheduledMillis.add(unit.toMillis(delay));
            ScheduledFuture<?> handle = new ReportedDelay(super.schedule(() -> { }, 1, TimeUnit.HOURS), unit.toNanos(delay));
            scheduledHandles.add(handle);
            return handle;
        }
    };

    /** A scheduled no-op whose remaining delay is fixed at the delay asked for. */
    private record ReportedDelay(ScheduledFuture<?> delegate, long delayNanos) implements ScheduledFuture<Object> {
        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(delayNanos, TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(java.util.concurrent.Delayed other) {
            return Long.compare(delayNanos, other.getDelay(TimeUnit.NANOSECONDS));
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            return delegate.cancel(mayInterruptIfRunning);
        }

        @Override
        public boolean isCancelled() {
            return delegate.isCancelled();
        }

        @Override
        public boolean isDone() {
            return delegate.isDone();
        }

        @Override
        public Object get() throws InterruptedException, java.util.concurrent.ExecutionException {
            return delegate.get();
        }

        @Override
        public Object get(long timeout, TimeUnit unit)
                throws InterruptedException, java.util.concurrent.ExecutionException, java.util.concurrent.TimeoutException {
            return delegate.get(timeout, unit);
        }
    }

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
                V0EventsOnDemand.V0Reader v0 = () -> {
                    v0Requests++;
                    if (v0Failure != null) {
                        throw v0Failure;
                    }
                    MessageEvent[] events = v0Events.toArray(new MessageEvent[0]);
                    v0Events.clear();
                    return events;
                };
                return eventsV2 ? v0Demand.poll(v0) : v0.read();
            }

            @Override
            public synchronized SimulationController getSimulationController() {
                if (noController != null) {
                    throw noController;
                }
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
        AsynchMessageManager amm = new AsynchMessageManager(csm, executor, () -> eventsV2, () -> exportPollMillis) {
            @Override
            protected void fireVCellMessageEvent(cbit.rmi.event.VCellMessageEvent event) {
                order.add("broadcast " + event.getMessageData().getData());
            }
        };
        amm.addExportListener(event -> order.add("export " + event.getEventType()));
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

    // ---- the events switch on (EV-1) ----

    private AsynchMessageManager pollingManagerWithEventsV2(String userName) {
        eventsV2 = true;
        return pollingManager(userName);
    }

    private static void drainEventDispatchThread() {
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> { });
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static final ApiException V2_DOWN = new ApiException(503, "HTTP 503");

    @Test
    public void eventsV2SignedInThreeFailedV2PollsReconnect() {
        AsynchMessageManager amm = pollingManagerWithEventsV2("owner");
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        v2.pages.add(V2_DOWN);
        amm.poll();
        assertEquals(3L, lastDelay(), "a failed heartbeat is retried in 3 s");
        v2.pages.add(V2_DOWN);
        amm.poll();
        assertEquals(0, disconnects.size(), "two failures: not yet");
        v2.pages.add(V2_DOWN);
        amm.poll();
        assertEquals(1, disconnects.size(), "the v2 poll is the heartbeat: the third failure in a row reconnects");
    }

    @Test
    public void eventsV2SignedInWithNoV2FeedThreePollsReconnect() {
        // no controller to read v2 events through: the connection check cannot run, a failed heartbeat
        AsynchMessageManager amm = pollingManagerWithEventsV2("owner");
        noController = new RuntimeException("no controller");
        for (int i = 0; i < 3; i++) {
            amm.poll();
        }
        assertEquals(1, disconnects.size(), "three polls without a heartbeat reconnect");
        assertEquals(0, v0Requests, "and v0 is still not read with nothing outstanding");
    }

    @Test
    public void eventsV2OffWithNoV2FeedV0IsStillTheHeartbeat() {
        // the control: off, v0 is read and answers, so the connection holds
        AsynchMessageManager amm = pollingManager();
        noController = new RuntimeException("no controller");
        for (int i = 0; i < 3; i++) {
            amm.poll();
        }
        assertEquals(0, disconnects.size());
        assertTrue(v0Requests >= 3);
    }

    @Test
    public void eventsV2OffFailedV2PollsDoNotReconnect() {
        // the control: off, v2 failures are only logged (v0 is the heartbeat)
        AsynchMessageManager amm = pollingManager();
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        for (int i = 0; i < 3; i++) {
            v2.pages.add(V2_DOWN);
            amm.poll();
        }
        assertEquals(0, disconnects.size());
        assertTrue(v0Requests >= 4, "and v0 is read on every poll");
    }

    @Test
    public void eventsV2ALostSignInIsAnAnswerNotAFailedHeartbeat() {
        // 401: the sign-in watch asks to sign in again; the server is there, so no reconnect
        AsynchMessageManager amm = pollingManagerWithEventsV2("owner");
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        for (int i = 0; i < 3; i++) {
            v2.pages.add(new ApiException(401, "HTTP 401"));
            amm.poll();
        }
        assertEquals(0, disconnects.size());
        v2.pages.add(new ApiException(0, "no answer"));
        amm.poll();
        v2.pages.add(new ApiException(502, "HTTP 502"));
        amm.poll();
        v2.pages.add(new ApiException(0, "no answer"));
        amm.poll();
        assertEquals(1, disconnects.size(), "no answer and 5xx are failed heartbeats");
    }

    @Test
    public void eventsV2ASuccessfulV2PollStartsTheCountAgain() {
        AsynchMessageManager amm = pollingManagerWithEventsV2("owner");
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        v2.pages.add(V2_DOWN);
        amm.poll();
        v2.pages.add(V2_DOWN);
        amm.poll();
        v2.pages.add(new EventPage(List.of(), "c1", false));
        amm.poll();
        v2.pages.add(V2_DOWN);
        amm.poll();
        v2.pages.add(V2_DOWN);
        amm.poll();
        assertEquals(0, disconnects.size(), "never three in a row");
    }

    @Test
    public void eventsV2EventsReadBeforeAFailureAreDeliveredAndTheFailureCounts() {
        AsynchMessageManager amm = pollingManagerWithEventsV2("owner");
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        for (int i = 0; i < 3; i++) {
            v2.pages.add(new EventPage(List.of(v2JobEvent("20" + i)), "c" + i, true));
            v2.pages.add(V2_DOWN);
            amm.poll();
        }
        assertEquals(List.of("v2 job event 1001", "v2 job event 1001", "v2 job event 1001"), order);
        assertEquals(1, disconnects.size());
    }

    @Test
    public void eventsV2NoV0RequestWhileNoRpcWaitsAndV0FailuresAreNotCounted() throws java.io.IOException {
        AsynchMessageManager amm = pollingManagerWithEventsV2("owner");
        v0Events.add(v0JobEvent);
        for (int i = 0; i < 5; i++) {
            v2.pages.add(new EventPage(List.of(), "c" + i, false));
            amm.poll();
        }
        assertEquals(0, v0Requests, "no RPC waits for v0 events: no /api/v0/events request at all");
        // an export over RPC: v0 is read until it completes, and v0 failures are only logged
        VCSimulationDataIdentifier data = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("1001"), OWNER), 0);
        v0Events.clear();
        V0EventsOnDemand.Ticket ticket = v0Demand.beforeRpc("makeRemoteFile",
                new Object[] {null, OWNER, new ExportSpecs(data, ExportFormat.CSV, null, null, null, null, "s", "a")}, () -> new MessageEvent[0]);
        v0Demand.afterRpc(ticket);
        v0Failure = new java.io.IOException("v0 down");
        for (int i = 0; i < 3; i++) {
            v2.pages.add(new EventPage(List.of(), "d" + i, false));
            amm.poll();
        }
        assertEquals(3, v0Requests);
        assertEquals(0, disconnects.size(), "v0 failures are not the heartbeat's");
        v0Failure = null;
        v0Events.add(new ExportEvent(this, 7L, OWNER, data.getID(), data.getDataKey(), ExportProgressType.EXPORT_COMPLETE, "CSV", "https://h/7.zip", null));
        v2.pages.add(new EventPage(List.of(), "e", false));
        amm.poll();
        drainEventDispatchThread();   // export listeners are called on the EDT
        assertEquals(List.of("export EXPORT_COMPLETE"), order, "the completion reaches the export listeners");
        int requests = v0Requests;
        v2.pages.add(new EventPage(List.of(), "f", false));
        amm.poll();
        assertEquals(requests, v0Requests, "completed: no more v0 requests");
    }

    @Test
    public void eventsV2NotSignedInStillReadsTheAnnouncementAlone() {
        AsynchMessageManager amm = pollingManagerWithEventsV2(null);
        v2.announcement = "maintenance at noon";
        amm.poll();
        assertEquals(0, v0Requests);
        assertEquals(List.of(), v2.calls);
        assertEquals(60L, lastDelay());
    }

    // ---- the fast poll while an export is outstanding (exports design §7.4, decided 2026-12-18) ----

    private static final OffsetDateTime T = OffsetDateTime.parse("2026-12-18T10:00:00-05:00");

    private static org.vcell.api.dto.events.ExportJobEvent exportEvent(String eventId, long jobId,
            org.vcell.api.dto.events.ExportJobState state) {
        boolean done = state == org.vcell.api.dto.events.ExportJobState.COMPLETED;
        return new org.vcell.api.dto.events.ExportJobEvent(eventId, T, Long.toString(jobId), "1001", "SimID_1001_0_",
                state, done ? 1.0 : null, "CSV", done ? "https://h/" + jobId + ".zip" : null);
    }

    private long lastMillis() {
        return scheduledMillis.get(scheduledMillis.size() - 1);
    }

    /** Scheduled polls not yet cancelled (nor run): there is one poller, so never more than one. */
    private long pendingPolls() {
        return scheduledHandles.stream().filter(h -> !h.isCancelled() && !h.isDone()).count();
    }

    /**
     * A signed-in manager with the events switch on (the fast pace is for the v2-only feed) that has read the head of
     * its events, following the fixture's exports.
     */
    private AsynchMessageManager followingExports(org.vcell.api.messaging.ExportsV2Fixture exports) {
        eventsV2 = true;
        AsynchMessageManager amm = pollingManager();
        amm.setExportsV2(exports.facade);
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        assertEquals(3000L, lastMillis(), "no export outstanding: the usual 3 s");
        return amm;
    }

    @Test
    public void anExportStartingBringsTheNextPollToOneSecondAndItsCompletionEndsIt() throws Exception {
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(exports);
        exports.start(42);
        assertEquals(1000L, lastMillis(), "the poll 3 s away is brought forward to 1 s when the export starts");
        assertEquals(1, pendingPolls());
        v2.pages.add(new EventPage(List.of(exportEvent("e1", 42, org.vcell.api.dto.events.ExportJobState.PROGRESS)), "c1", false));
        amm.poll();
        assertEquals(1000L, lastMillis(), "outstanding: every second");
        v2.pages.add(new EventPage(List.of(exportEvent("e2", 42, org.vcell.api.dto.events.ExportJobState.COMPLETED)), "c2", false));
        amm.poll();
        assertEquals(3000L, lastMillis(), "its final event: back to 3 s");
        drainEventDispatchThread();
        assertTrue(order.contains("export EXPORT_COMPLETE"), "the completion is delivered: " + order);
    }

    @Test
    public void aFailedExportEndsTheFastPace() throws Exception {
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(exports);
        exports.start(42);
        v2.pages.add(new EventPage(List.of(), "c1", false));
        amm.poll();
        assertEquals(1000L, lastMillis());
        v2.pages.add(new EventPage(List.of(exportEvent("e1", 42, org.vcell.api.dto.events.ExportJobState.FAILED)), "c2", false));
        amm.poll();
        assertEquals(3000L, lastMillis(), "a failure is final too: back to 3 s");
    }

    @Test
    public void twoExportsOutstandingShareOnePoll() throws Exception {
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(exports);
        exports.start(42);
        exports.start(43);
        assertEquals(1, pendingPolls(), "two exports, still one scheduled poll");
        assertEquals(1000L, lastMillis());
        int calls = v2.calls.size();
        for (int i = 0; i < 3; i++) {
            v2.pages.add(new EventPage(List.of(), "c" + i, false));
            amm.poll();
            assertEquals(1, pendingPolls());
            assertEquals(1000L, lastMillis(), "every second, not every half second");
        }
        assertEquals(calls + 3, v2.calls.size(), "one events request a poll, whatever the number of exports");
        v2.pages.add(new EventPage(List.of(exportEvent("e1", 42, org.vcell.api.dto.events.ExportJobState.COMPLETED)), "d1", false));
        amm.poll();
        assertEquals(1000L, lastMillis(), "43 still outstanding");
        v2.pages.add(new EventPage(List.of(exportEvent("e2", 43, org.vcell.api.dto.events.ExportJobState.COMPLETED)), "d2", false));
        amm.poll();
        assertEquals(3000L, lastMillis(), "none outstanding");
        assertEquals(1, pendingPolls());
    }

    @Test
    public void theFastPaceStopsAtTheCeilingEvenWithNoFinalEvent() throws Exception {
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(exports);
        exports.start(42);
        long ceiling = org.vcell.api.messaging.ExportsV2Facade.FAST_POLL_CEILING.toNanos();
        exports.clock.set(ceiling - TimeUnit.SECONDS.toNanos(1));
        v2.pages.add(new EventPage(List.of(), "c1", false));
        amm.poll();
        assertEquals(1000L, lastMillis(), "a second before the ceiling: still fast");
        exports.clock.set(ceiling);
        v2.pages.add(new EventPage(List.of(), "c2", false));
        amm.poll();
        assertEquals(3000L, lastMillis(), "at the ceiling (30 min from its start): 3 s, though no final event came");
        exports.start(43);
        assertEquals(1000L, lastMillis(), "a new export is fast again for its own 30 minutes");
    }

    @Test
    public void aFailedPollWithAnExportOutstandingRetriesAtTheUsualPace() throws Exception {
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(exports);   // switch on: the v2 poll is the heartbeat
        exports.start(42);
        v2.pages.add(new ApiException(503, "HTTP 503"));
        amm.poll();
        assertEquals(3000L, lastMillis(), "a failed heartbeat retries in 3 s, not 1 s (three in a row reconnect)");
        v2.pages.add(new EventPage(List.of(), "c1", false));
        amm.poll();
        assertEquals(1000L, lastMillis(), "answered again: fast again");
    }

    @Test
    public void anExportStartingDoesNotBringAFailedPollsRetryForward() throws Exception {
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(exports);
        v2.pages.add(new ApiException(503, "HTTP 503"));
        amm.poll();
        assertEquals(3000L, lastMillis());
        int scheduled = scheduledMillis.size();
        exports.start(42);
        assertEquals(scheduled, scheduledMillis.size(), "the retry stays 3 s away (three failures in a row reconnect)");
        v2.pages.add(new EventPage(List.of(), "c1", false));
        amm.poll();
        assertEquals(1000L, lastMillis(), "answered: fast");
    }

    @Test
    public void withTheEventsSwitchOffThePollStaysAtThreeSeconds() throws Exception {
        // off (the fallback): every poll reads v0 /events, the heartbeat, which must not be read every second
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = pollingManager();
        amm.setExportsV2(exports.facade);
        v2.pages.add(new EventPage(List.of(), "head", false));
        amm.poll();
        int scheduled = scheduledMillis.size();
        exports.start(42);
        assertEquals(scheduled, scheduledMillis.size(), "the start does not bring the poll forward");
        int v0 = v0Requests;
        v2.pages.add(new EventPage(List.of(), "c1", false));
        amm.poll();
        assertEquals(v0 + 1, v0Requests, "v0 read on this poll");
        assertEquals(3000L, lastMillis(), "not every second");
        assertTrue(exports.facade.wantsFastPoll(), "though the export is outstanding");
    }

    @Test
    public void theFastIntervalIsASetting() throws Exception {
        exportPollMillis = 500;
        org.vcell.api.messaging.ExportsV2Fixture exports = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(exports);
        exports.start(42);
        assertEquals(500L, lastMillis());
        assertEquals("vcell.desktop.events.exportPollMillis", AsynchMessageManager.EXPORT_POLL_PROPERTY);
        assertEquals(1000L, AsynchMessageManager.exportPollMillisOf(null));
        assertEquals(1000L, AsynchMessageManager.exportPollMillisOf(" "));
        assertEquals(1000L, AsynchMessageManager.exportPollMillisOf("fast"));
        assertEquals(1000L, AsynchMessageManager.exportPollMillisOf("0"));
        assertEquals(1500L, AsynchMessageManager.exportPollMillisOf("1500"));
        assertEquals(250L, AsynchMessageManager.exportPollMillisOf("10"), "a typo must not flood the server");
    }

    @Test
    public void aReconnectsNewFacadeKeepsTheFastPace() throws Exception {
        org.vcell.api.messaging.ExportsV2Fixture before = new org.vcell.api.messaging.ExportsV2Fixture();
        AsynchMessageManager amm = followingExports(before);
        before.start(42);
        org.vcell.api.messaging.ExportsV2Fixture after = new org.vcell.api.messaging.ExportsV2Fixture();
        amm.setExportsV2(after.facade);   // adopts 42
        v2.pages.add(new EventPage(List.of(), "c1", false));
        amm.poll();
        assertEquals(1000L, lastMillis(), "the adopted export still counts");
        v2.pages.add(new EventPage(List.of(exportEvent("e1", 42, org.vcell.api.dto.events.ExportJobState.COMPLETED)), "c2", false));
        amm.poll();
        assertEquals(3000L, lastMillis());
        int scheduled = scheduledMillis.size();
        before.start(7);   // the old connection's facade no longer moves the poll
        assertEquals(scheduled, scheduledMillis.size(), "the old facade's hook was removed");
        assertEquals(3000L, lastMillis());
    }
}
