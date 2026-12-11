package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.events.SimulationJobEvent;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.api.messaging.SimulationRunsClient;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataJobID;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageData;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * How the desktop's event poll uses v2 events (docs/api-v2-run-control-design.md §4.1 point 4; step 8b): always, with
 * no capability check (decision of 2026-12-02); which v0 events it keeps (only those v2 does not carry), the feed per
 * user, and what a failure of the v2 feed does.
 */
@Tag("Fast")
public class V2EventSessionTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));

    /** The v2 calls the session makes: events only. */
    static class FakeEvents implements SimulationRunsClient {
        final List<String> calls = new ArrayList<>();
        final Deque<Object> pages = new ArrayDeque<>();

        @Override
        public EventPage listMyEvents(String after, Integer limit) throws ApiException {
            calls.add("events after=" + after);
            Object answer = pages.removeFirst();
            if (answer instanceof ApiException e) {
                throw e;
            }
            return (EventPage) answer;
        }

        /** The current announcement (null: none, 404), or a failure to read it. */
        String announcement = null;
        ApiException announcementFailure = null;
        final List<String> announcementCalls = new ArrayList<>();

        List<String> announcementCalls() {
            return announcementCalls;
        }

        @Override
        public Announcement getAnnouncement() throws ApiException {
            announcementCalls.add("announcement");
            if (announcementFailure != null) {
                throw announcementFailure;
            }
            if (announcement == null) {
                throw new ApiException(404, "none");
            }
            return new Announcement(announcement, null);
        }

        @Override
        public SimulationRunRequest startSimulationRun(String simulationId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationRunRequest getSimulationRunRequest(String simulationId, String requestId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationRun stopSimulationRun(String simulationId, String runId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationRunStatus getSimulationRunStatus(String simulationId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationRunStatuses listBioModelSimulationRunStatuses(String bioModelId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationRunStatuses listMathModelSimulationRunStatuses(String mathModelId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationJobPage listMySimulationJobs(String cursor, Boolean hasData, Integer limit, String simulationId,
                                                      List<JobState> states, OffsetDateTime submittedFrom,
                                                      OffsetDateTime submittedTo) {
            throw new UnsupportedOperationException();
        }
    }

    static final SimulationController NO_RPC = new SimulationController() {
        @Override
        public SimulationStatus startSimulation(VCSimulationIdentifier id, int n) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationStatus stopSimulation(VCSimulationIdentifier id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationStatus[] getSimulationStatus(KeyValue[] simKeys) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationStatus getSimulationStatus(KeyValue simulationKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec spec) {
            throw new UnsupportedOperationException();
        }
    };

    private final FakeEvents v2 = new FakeEvents();
    private final SimulationControllerV2Facade facade = new SimulationControllerV2Facade(NO_RPC, v2, 0);
    private final V2EventSession session = new V2EventSession();

    @Test
    public void everyRemoteSessionReadsV2EventsWithoutACapabilityCheck() {
        assertSame(facade, V2EventSession.sourceOf(facade), "v2 events, whatever the server's capabilities");
        assertEquals(List.of(), v2.calls, "choosing makes no request at all");
        assertNull(V2EventSession.sourceOf(NO_RPC), "a controller that is not the facade (a local connection)");
        assertNull(V2EventSession.sourceOf(null));
    }

    static MessageEvent broadcast(String text) {
        return new VCellMessageEvent(V2EventSessionTest.class, "1", new MessageData(text),
                VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST, null);
    }

    static MessageEvent exportDone(long jobId) {
        return new ExportEvent(V2EventSessionTest.class, jobId, OWNER, "SimID_1001_0_", new KeyValue("1001"),
                ExportProgressType.EXPORT_COMPLETE, "CSV", "loc", 1.0);
    }

    /**
     * An export's final event is delivered once, a failure as a completion: the feed's, or the one an X2 read stands
     * for (ExportsV2Facade), whichever comes first. Progress is not de-duplicated.
     */
    @Test
    public void anExportsFinalEventIsDeliveredOnceFailureToo() {
        MessageEvent failed = new ExportEvent(V2EventSessionTest.class, 8L, OWNER, "SimID_1001_0_", new KeyValue("1001"),
                ExportProgressType.EXPORT_FAILURE, "CSV", "The export failed.", null);
        MessageEvent failedAgain = new ExportEvent(V2EventSessionTest.class, 8L, OWNER, "SimID_1001_0_", new KeyValue("1001"),
                ExportProgressType.EXPORT_FAILURE, "CSV", "The export failed.", null);
        assertEquals(1, session.merge(null, List.of(failed)).length);
        assertEquals(0, session.merge(null, List.of(failedAgain)).length, "the second failure of job 8 is not shown again");
        MessageEvent progress = new ExportEvent(V2EventSessionTest.class, 9L, OWNER, "SimID_1001_0_", new KeyValue("1001"),
                ExportProgressType.EXPORT_PROGRESS, "CSV", null, 0.5);
        assertEquals(2, session.merge(null, List.of(progress, progress)).length);
        MessageEvent lateProgress = new ExportEvent(V2EventSessionTest.class, 8L, OWNER, "SimID_1001_0_", new KeyValue("1001"),
                ExportProgressType.EXPORT_PROGRESS, "CSV", null, 0.5);
        assertEquals(0, session.merge(null, List.of(lateProgress)).length, "nothing after job 8's final event");
    }

    static SimulationJobEvent v2JobEvent(String eventId) {
        OffsetDateTime t = OffsetDateTime.parse("2026-12-01T10:00:00-05:00");
        return new SimulationJobEvent(eventId, t, new SimulationJob("1001", "2", 0, "32", JobState.RUNNING, "running", null,
                0.5, null, t, t, t, null, false, "REL", null, null));
    }

    /**
     * Decision of 2026-12-02: v0 {@code /events} is read only for what v2 does not carry (data-job and legacy export
     * events, broadcasts), not as a fallback, so v0's job events are dropped; v2's carry them (and where sched writes
     * none, the facade polls v2).
     */
    @Test
    public void v0IsKeptOnlyForTheEventsV2DoesNotCarry() {
        MessageEvent job = new SimulationJobStatusEvent(this, "SimID_1001", null, null, null, OWNER.getName());
        MessageEvent dataJob = new DataJobEvent(new VCDataJobID(9L, OWNER, true), 0, new KeyValue("1001"), "SimID_1001_0_", 0.5);
        MessageEvent legacyExport = exportDone(5L);
        MessageEvent oldBroadcast = broadcast("maintenance at noon");
        MessageEvent v2Job = new SimulationJobStatusEvent(this, "SimID_1001", null, null, null, OWNER.getName());
        MessageEvent[] merged = session.merge(new MessageEvent[]{job, dataJob, legacyExport, oldBroadcast}, List.of(v2Job));
        assertEquals(List.of(dataJob, legacyExport, oldBroadcast, v2Job), List.of(merged), "v0's job event dropped, v0's others then v2's");
        assertEquals(0, session.merge(null, List.of()).length);
    }

    /** Review of #2365, risk 5: v0 broadcasts still show in a v2 session, but one text sent both ways shows once. */
    @Test
    public void aBroadcastSentBothWaysIsShownOnce() {
        MessageEvent[] first = session.merge(new MessageEvent[]{broadcast("maintenance at noon")}, List.of(broadcast("maintenance at noon")));
        assertEquals(1, first.length);
        assertEquals(0, session.merge(new MessageEvent[]{broadcast("maintenance at noon")}, List.of()).length,
                "the v0 copy arriving a poll later");
        assertEquals(1, session.merge(new MessageEvent[]{broadcast("maintenance moved to 2pm")}, List.of()).length,
                "a v0-only broadcast is shown");
    }

    /**
     * Second-pass review of #2365, 5: broadcast texts are remembered for a short window, not only the last one. One text
     * sent both ways with another in between shows once; a deliberate repeat after the window shows.
     */
    @Test
    public void broadcastsAreDeDuplicatedWithinAWindow() {
        java.util.concurrent.atomic.AtomicLong nanos = new java.util.concurrent.atomic.AtomicLong(0);
        session.setNanoClock(nanos::get);
        assertEquals(2, session.merge(new MessageEvent[]{broadcast("A"), broadcast("B")}, List.of()).length);
        assertEquals(0, session.merge(new MessageEvent[0], List.of(broadcast("A"), broadcast("B"))).length,
                "the same two by the other feed, interleaved");
        nanos.addAndGet(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(V2EventSession.BROADCAST_WINDOW_MILLIS) + 1);
        assertEquals(1, session.merge(new MessageEvent[]{broadcast("A")}, List.of()).length, "a deliberate repeat later shows");
    }

    @Test
    public void onlyTheLastFewBroadcastsAreRemembered() {
        for (int i = 0; i <= V2EventSession.REMEMBERED_BROADCASTS; i++) {
            session.merge(new MessageEvent[]{broadcast("text " + i)}, List.of());
        }
        assertEquals(1, session.merge(new MessageEvent[]{broadcast("text 0")}, List.of()).length, "the oldest was forgotten");
    }

    /** Second-pass review of #2365, 5: an announcement cleared and set again with the same text is shown again. */
    @Test
    public void theSameTextAfterAClearIsShownAgain() {
        assertEquals(1, session.merge(new MessageEvent[0], List.of(broadcast("maintenance"))).length);
        assertEquals(1, session.merge(new MessageEvent[0],
                List.of(V2EventSession.ANNOUNCEMENT_CLEARED, broadcast("maintenance"))).length, "the marker itself is not delivered");
    }

    /** Review of #2365, risk 4: an export's completion prompts one download, however often a feed brings it. */
    @Test
    public void anExportCompletionIsDeliveredOncePerExportJob() {
        assertEquals(2, session.merge(new MessageEvent[]{exportDone(7L)}, List.of(exportDone(8L))).length);
        assertEquals(0, session.merge(new MessageEvent[0], List.of(exportDone(7L), exportDone(8L))).length, "replayed");
    }

    /** Review of #2365, risk 2: a successful poll without job events proves nothing; received job events count. */
    @Test
    public void onlyReceivedJobEventsTellTheFacadeEventsArrive() {
        v2.pages.add(new EventPage(List.of(), "head", false));
        session.poll(facade, OWNER);
        v2.pages.add(new EventPage(List.of(), "c2", false));
        V2EventSession.Result result = session.poll(facade, OWNER);
        assertFalse(facade.isEventsDelivered(), "empty pages: sched may not be writing job events");
        assertFalse(result.resync());
        v2.pages.add(new EventPage(List.of(v2JobEvent("101")), "c3", false));
        session.poll(facade, OWNER);
        assertTrue(facade.isEventsDelivered());
    }

    /** Review of #2390, 1b: the facade is told which simulations had job events, so freshness is kept per simulation. */
    @Test
    public void theFacadeIsToldWhichSimulationsHadJobEvents() {
        List<List<KeyValue>> heard = new ArrayList<>();
        SimulationControllerV2Facade recording = new SimulationControllerV2Facade(NO_RPC, v2, 0) {
            @Override
            public void jobEventsReceived(java.util.Collection<KeyValue> simulationKeys) {
                heard.add(List.copyOf(simulationKeys));
                super.jobEventsReceived(simulationKeys);
            }
        };
        v2.pages.add(new EventPage(List.of(), "head", false));
        session.poll(recording, OWNER);
        v2.pages.add(new EventPage(List.of(v2JobEvent("101"), v2JobEvent("102")), "c1", false));
        session.poll(recording, OWNER);
        assertEquals(List.of(List.of(new KeyValue("1001"), new KeyValue("1001"))), heard, "the job events' simulation");
        assertTrue(recording.isEventsDelivered());
    }

    @Test
    public void aFailedPollNeverThrowsAndTurnsPollingBackOn() {
        v2.pages.add(new EventPage(List.of(), "head", false));
        session.poll(facade, OWNER);
        v2.pages.add(new EventPage(List.of(v2JobEvent("101")), "c1", false));
        session.poll(facade, OWNER);
        assertTrue(facade.isEventsDelivered());
        v2.pages.add(new ApiException(new IOException("connection reset")));
        V2EventSession.Result result = session.poll(facade, OWNER);
        assertFalse(facade.isEventsDelivered(), "the facade follows runs by polling while events do not arrive");
        assertEquals(List.of(), result.events());
        v2.pages.add(new EventPage(List.of(), "c2", false));
        session.poll(facade, OWNER);
        assertEquals("events after=c1", v2.calls.get(3), "the cursor survived the failure");
    }

    /** Review of #2365, risk 4: a session that leaves v2 and comes back starts at the head, replaying nothing. */
    @Test
    public void aSessionThatLeftV2StartsAgainAtTheHead() {
        v2.pages.add(new EventPage(List.of(), "head", false));
        session.poll(facade, OWNER);
        v2.pages.add(new EventPage(List.of(), "c1", false));
        session.poll(facade, OWNER);
        session.reset();   // a guest's poll
        v2.pages.add(new EventPage(List.of(), "head2", false));
        session.poll(facade, OWNER);
        assertEquals("events after=null", v2.calls.get(2));
    }

    @Test
    public void theCursorSurvivesAReconnectButNotAnotherUser() {
        v2.pages.add(new EventPage(List.of(), "head", false));
        session.poll(facade, OWNER);
        // a reconnect: a new connection, so a new facade, same user
        SimulationControllerV2Facade reconnected = new SimulationControllerV2Facade(NO_RPC, v2, () -> null, 0);
        v2.pages.add(new EventPage(List.of(), "c2", false));
        session.poll(reconnected, OWNER);
        assertEquals("events after=head", v2.calls.get(1));
        // another user signs in: a new feed, at the head
        v2.pages.add(new EventPage(List.of(), "head2", false));
        session.poll(reconnected, new User("other", new KeyValue("18")));
        assertEquals("events after=null", v2.calls.get(2));
    }

    private static ApiException expired(String head) {
        return new ApiException(410, "HTTP 410", null,
                "{\"type\":\"/api/problems/cursor-expired\",\"title\":\"t\",\"status\":410,\"cursor\":\"" + head + "\"}");
    }

    /**
     * Review of round 8: a resync deferred by the rate limit is not lost when the session drops the feed (it went to
     * RPC, or another user signed in): the next v2 feed resyncs once at its start at the head.
     */
    @Test
    public void aDeferredResyncIsCarriedToTheNextFeed() {
        AtomicLong nanos = new AtomicLong();
        session.setNanoClock(nanos::get);
        v2.pages.add(new EventPage(List.of(), "c1", false));
        session.poll(facade, OWNER);
        v2.pages.add(expired("h1"));
        v2.pages.add(new EventPage(List.of(), "h2", false));
        assertTrue(session.poll(facade, OWNER).resync(), "the first expiry resyncs");
        nanos.addAndGet(Duration.ofSeconds(5).toNanos());
        v2.pages.add(expired("h3"));
        v2.pages.add(new EventPage(List.of(), "h4", false));
        assertFalse(session.poll(facade, OWNER).resync(), "the second, 5 s later, is deferred");

        session.reset();   // a guest's poll came before the deferred resync was done
        v2.pages.add(new EventPage(List.of(), "head", false));
        assertTrue(session.poll(facade, OWNER).resync(), "the next v2 feed resyncs at its start at the head");
        v2.pages.add(new EventPage(List.of(), "c5", false));
        assertFalse(session.poll(facade, OWNER).resync(), "once");

        // the same across a change of user
        nanos.addAndGet(Duration.ofSeconds(120).toNanos());
        v2.pages.add(expired("h6"));
        v2.pages.add(new EventPage(List.of(), "h7", false));
        assertTrue(session.poll(facade, OWNER).resync());
        v2.pages.add(expired("h8"));
        v2.pages.add(new EventPage(List.of(), "h9", false));
        assertFalse(session.poll(facade, OWNER).resync(), "deferred");
        v2.pages.add(new EventPage(List.of(), "head2", false));
        assertTrue(session.poll(facade, new User("other", new KeyValue("18"))).resync(), "carried to the next user's feed");
    }

    @Test
    public void anExpiredCursorAsksForAResync() {
        v2.pages.add(new EventPage(List.of(), "c1", false));
        session.poll(facade, OWNER);
        v2.pages.add(new ApiException(410, "HTTP 410", null,
                "{\"type\":\"/api/problems/cursor-expired\",\"title\":\"t\",\"status\":410,\"cursor\":\"h\"}"));
        v2.pages.add(new EventPage(List.of(), "h2", false));
        assertTrue(session.poll(facade, OWNER).resync());
    }
}
