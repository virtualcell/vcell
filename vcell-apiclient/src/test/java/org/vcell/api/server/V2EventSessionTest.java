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
import org.vcell.api.dto.meta.Capabilities;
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
 * How the desktop's event poll uses v2 events in a v2 session (docs/api-v2-run-control-design.md §4.1 point 4;
 * step 8b): which v0 events it keeps, the feed per user, and what a failure of the v2 feed does.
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

        @Override
        public Announcement getAnnouncement() throws ApiException {
            throw new ApiException(404, "none");
        }

        @Override
        public Capabilities getCapabilities() {
            return new Capabilities("v", List.of(Capabilities.AREA_CORE), List.of(Capabilities.FEATURE_SIMULATIONS_RUNS));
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
    private final SimulationControllerV2Facade facade = new SimulationControllerV2Facade(NO_RPC, v2, () -> null, 0);
    private final V2EventSession session = new V2EventSession();

    @Test
    public void aSessionReadsV2EventsOnlyWhenTheServerListsTheFeatureGroup() {
        assertSame(facade, V2EventSession.sourceOf(facade), "simulations.runs listed: v2 events");

        FakeEvents older = new FakeEvents() {
            @Override
            public Capabilities getCapabilities() {
                return new Capabilities("v", List.of(Capabilities.AREA_CORE), List.of(Capabilities.FEATURE_USERS_PREFERENCES));
            }
        };
        SimulationControllerV2Facade withoutGroup = new SimulationControllerV2Facade(NO_RPC, older, () -> null, 0);
        assertNull(V2EventSession.sourceOf(withoutGroup), "not listed: v0 /events and v1 export status, as today");

        FakeEvents noEndpoint = new FakeEvents() {
            @Override
            public Capabilities getCapabilities() {
                throw new RuntimeException("404");
            }
        };
        assertNull(V2EventSession.sourceOf(new SimulationControllerV2Facade(NO_RPC, noEndpoint, () -> null, 0)));
        assertNull(V2EventSession.sourceOf(NO_RPC), "a controller that is not the facade (a local connection)");
        assertNull(V2EventSession.sourceOf(null));
        assertEquals(List.of(), older.calls, "no event read is made by the gate");
    }

    static MessageEvent broadcast(String text) {
        return new VCellMessageEvent(V2EventSessionTest.class, "1", new MessageData(text),
                VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST, null);
    }

    static MessageEvent exportDone(long jobId) {
        return new ExportEvent(V2EventSessionTest.class, jobId, OWNER, "SimID_1001_0_", new KeyValue("1001"),
                ExportProgressType.EXPORT_COMPLETE, "CSV", "loc", 1.0);
    }

    static SimulationJobEvent v2JobEvent(String eventId) {
        OffsetDateTime t = OffsetDateTime.parse("2026-12-01T10:00:00-05:00");
        return new SimulationJobEvent(eventId, t, new SimulationJob("1001", "2", 0, "32", JobState.RUNNING, "running", null,
                0.5, null, t, t, t, null, false, "REL", null, null));
    }

    /**
     * Review of #2365, risk 2: in a v2 session v0's job events still apply (sched may not write v2 events), and so do
     * data-job and legacy export events, which v2 does not carry.
     */
    @Test
    public void aV2SessionAppliesEveryV0EventKind() {
        MessageEvent job = new SimulationJobStatusEvent(this, "SimID_1001", null, null, null, OWNER.getName());
        MessageEvent dataJob = new DataJobEvent(new VCDataJobID(9L, OWNER, true), 0, new KeyValue("1001"), "SimID_1001_0_", 0.5);
        MessageEvent legacyExport = exportDone(5L);
        MessageEvent v2Job = new SimulationJobStatusEvent(this, "SimID_1001", null, null, null, OWNER.getName());
        MessageEvent[] merged = session.merge(new MessageEvent[]{job, dataJob, legacyExport}, List.of(v2Job));
        assertEquals(List.of(job, dataJob, legacyExport, v2Job), List.of(merged), "v0's, then v2's, none dropped");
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

    /**
     * Second-pass review of #2365, 7: completions delivered over RPC (v1 export status) are remembered, so a switch to
     * v2 does not prompt again; completions v2 delivered are not delivered again over RPC after a switch back; an RPC
     * session otherwise delivers what it read, as before.
     */
    @Test
    public void exportCompletionsAreDeliveredOnceAcrossSessionSwitches() {
        assertEquals(1, session.rpcSessionEvents(new MessageEvent[]{exportDone(21L)}).length);
        assertEquals(0, session.merge(new MessageEvent[0], List.of(exportDone(21L))).length, "RPC to v2: not again");
        assertEquals(1, session.merge(new MessageEvent[0], List.of(exportDone(22L))).length);
        assertEquals(0, session.rpcSessionEvents(new MessageEvent[]{exportDone(22L)}).length, "v2 to RPC: not again");
        assertEquals(1, session.rpcSessionEvents(new MessageEvent[]{exportDone(21L)}).length,
                "an RPC session's own repeat is delivered as before 8b");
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
        session.reset();   // a poll of a session on RPC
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

        session.reset();   // the session went to RPC before the deferred resync was done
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
