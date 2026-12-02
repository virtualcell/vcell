package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.events.AnnouncementEvent;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.events.ExportJobEvent;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.events.SimulationJobEvent;
import org.vcell.api.dto.events.UnknownEvent;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;

/**
 * The desktop's reader of its v2 event log (docs/api-v2-run-control-design.md §3.3, §4.1 point 4; step 8b): it starts
 * at the head, follows {@code nextCursor} and {@code hasMore}, resynchronizes on {@code 410 cursor-expired} and maps
 * each event to the domain event v0 delivered.
 */
@Tag("Fast")
public class V2EventFeedTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final OffsetDateTime T = OffsetDateTime.parse("2026-12-01T10:00:00-05:00");

    private final SimulationControllerV2FacadeTest.FakeV2 v2 = new SimulationControllerV2FacadeTest.FakeV2();
    private final long[] nanos = {1_000_000_000L};
    private final V2EventFeed feed = new V2EventFeed(Duration.ofSeconds(60), () -> nanos[0]);
    private final List<Object> received = new ArrayList<>();   // events, and "resync"

    private final V2EventFeed.Listener listener = new V2EventFeed.Listener() {
        @Override
        public void eventReceived(MessageEvent event) {
            received.add(event);
        }

        @Override
        public void resync() {
            received.add("resync");
        }
    };

    static EventPage page(String nextCursor, boolean hasMore, Event... events) {
        return new EventPage(List.of(events), nextCursor, hasMore);
    }

    static SimulationJobEvent jobEvent(String id, JobState state) {
        return new SimulationJobEvent(id, T, SimulationControllerV2FacadeTest.job("1001", 2, 0, state, false));
    }

    static ApiException expired(String headCursor) {
        String body = "{\"type\":\"/api/problems/cursor-expired\",\"title\":\"t\",\"status\":410"
                + (headCursor == null ? "" : ",\"cursor\":\"" + headCursor + "\"") + "}";
        return new ApiException(410, "HTTP 410", null, body);
    }

    private boolean poll() throws ApiException {
        return feed.poll(v2, OWNER, listener);
    }

    private void advanceSeconds(long seconds) {
        nanos[0] += Duration.ofSeconds(seconds).toNanos();
    }

    @Test
    public void theFirstPollStartsAtTheHeadWithoutAfter() throws Exception {
        v2.eventPages.add(page("head", false));
        assertFalse(poll());
        assertEquals(List.of("events after=null", "announcement"), v2.calls);
        assertEquals("head", feed.cursor());
        assertEquals(List.of(), received, "the head has no events");

        v2.eventPages.add(page("c2", false, jobEvent("101", JobState.RUNNING)));
        poll();
        assertEquals("events after=head", v2.calls.get(2), "then it continues from the head's cursor");
        assertEquals(1, received.size());
    }

    @Test
    public void itFollowsNextCursorAndAsksAgainAtOnceWhileHasMore() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.calls.clear();
        v2.eventPages.add(page("c2", true, jobEvent("101", JobState.QUEUED)));
        v2.eventPages.add(page("c3", true));
        v2.eventPages.add(page("c4", false, jobEvent("102", JobState.RUNNING)));
        assertFalse(poll());
        assertEquals(List.of("events after=c1", "events after=c2", "events after=c3"), v2.calls);
        assertEquals("c4", feed.cursor());
        assertEquals(2, received.size(), "in log order");
        assertTrue(((SimulationJobStatusEvent) received.get(0)).getJobStatus().getSchedulerStatus().isQueued());
        assertTrue(((SimulationJobStatusEvent) received.get(1)).getJobStatus().getSchedulerStatus().isRunning());
    }

    @Test
    public void aLongBacklogIsReadInBoundedPollsThatAskToBeCalledAgain() throws Exception {
        v2.eventPages.add(page("c0", false));
        poll();
        for (int i = 1; i <= V2EventFeed.MAX_PAGES_PER_POLL + 1; i++) {
            v2.eventPages.add(page("c" + i, true));
        }
        assertTrue(poll(), "more is waiting");
        assertEquals("c" + V2EventFeed.MAX_PAGES_PER_POLL, feed.cursor());
    }

    @Test
    public void anEmptyPageStillMovesTheCursor() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.eventPages.add(page("c2", false));
        poll();
        assertEquals("c2", feed.cursor());
    }

    @Test
    public void anExpiredCursorResyncsThenContinuesFromTheProblemsHeadCursor() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.calls.clear();
        v2.eventPages.add(expired("h"));
        v2.eventPages.add(page("h2", false, jobEvent("201", JobState.COMPLETED)));
        assertFalse(poll());
        assertEquals(List.of("events after=c1", "announcement", "events after=h"), v2.calls);
        assertEquals("resync", received.get(0), "the statuses are read again before newer events are delivered");
        assertInstanceOf(SimulationJobStatusEvent.class, received.get(1));
        assertEquals("h2", feed.cursor());
    }

    /** Review of #2365, nit 6: without a head cursor the feed starts at the head in the same poll. */
    @Test
    public void anExpiredCursorWithoutAHeadCursorStartsAgainAtTheHeadInTheSamePoll() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.calls.clear();
        v2.eventPages.add(expired(null));
        v2.eventPages.add(page("head2", false));
        assertFalse(poll());
        assertEquals(List.of("events after=c1", "events after=null", "announcement"), v2.calls);
        assertEquals(List.of("resync"), received);
        assertEquals("head2", feed.cursor());
    }

    static ApiException invalidCursor() {
        String body = "{\"type\":\"/api/problems/validation-failed\",\"title\":\"t\",\"status\":400,"
                + "\"errors\":[{\"field\":\"after\",\"code\":\"invalid-cursor\",\"message\":\"not a cursor of this server\"}]}";
        return new ApiException(400, "HTTP 400", null, body);
    }

    /**
     * Review of #2365, risk 3: a cursor the server refuses as malformed (the database clock stepped back, a new cursor
     * format) would be refused forever; the feed resyncs and starts at the head, as for an expired cursor.
     */
    @Test
    public void aCursorRefusedAsInvalidStartsAgainAtTheHeadWithAResync() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.calls.clear();
        v2.eventPages.add(invalidCursor());
        v2.eventPages.add(page("head2", false));
        assertFalse(poll());
        assertEquals(List.of("events after=c1", "events after=null", "announcement"), v2.calls);
        assertEquals(List.of("resync"), received);
        assertEquals("head2", feed.cursor());
    }

    /**
     * Second-pass review of #2365, 6: when the start at the head after a resync fails, events between that resync and
     * the next head are unread, so the next successful start at the head resyncs once more.
     */
    @Test
    public void aFailedStartAtTheHeadAfterAResyncResyncsAgainAtTheNextHead() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.eventPages.add(expired(null));
        v2.eventPages.add(SimulationControllerV2FacadeTest.problem(503, "internal-error", null));
        assertThrows(ApiException.class, this::poll);
        assertEquals(List.of("resync"), received);
        advanceSeconds(60);
        v2.eventPages.add(page("head2", false));
        poll();
        assertEquals(List.of("resync", "resync"), received, "once more, after the head");
        v2.eventPages.add(page("c3", false));
        poll();
        assertEquals(2, received.size(), "and only once");
    }

    /** Round 8, fix 1: the owed resync after a failed start at the head also waits for the rate limit's interval. */
    @Test
    public void aResyncOwedWithinTheIntervalWaitsForIt() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.eventPages.add(expired(null));
        v2.eventPages.add(SimulationControllerV2FacadeTest.problem(503, "internal-error", null));
        assertThrows(ApiException.class, this::poll);
        v2.eventPages.add(page("head2", false));
        poll();
        assertEquals(List.of("resync"), received, "the owed resync is deferred: the last one was just now");
        advanceSeconds(59);
        v2.eventPages.add(page("c3", false));
        poll();
        assertEquals(List.of("resync"), received);
        advanceSeconds(1);
        v2.eventPages.add(page("c4", false));
        poll();
        assertEquals(List.of("resync", "resync"), received, "done at the first poll after the interval");
    }

    /**
     * Round 8, fix 1: a server that answers {@code 410} to every cursor (replicas with different cursor keys, say) would
     * have the desktop re-read every cached run status on every poll. Resyncs are at most one per interval; in between
     * the feed continues from the problem's head cursor without one, and the one owed is done once the interval passes.
     */
    @Test
    public void aServerThatAlwaysAnswers410ResyncsAtMostOncePerInterval() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        for (int i = 0; i < 12; i++) {   // a poll every 5 s for a minute
            v2.eventPages.add(expired("h" + i));
            v2.eventPages.add(expired("h" + i));
            assertThrows(ApiException.class, this::poll, "the second 410 in one poll is still an error");
            assertEquals("h" + i, feed.cursor(), "the feed continues from the problem's head cursor");
            advanceSeconds(5);
        }
        assertEquals(List.of("resync"), received, "one resync in the first minute, not one per poll");
        v2.eventPages.add(expired("h12"));
        v2.eventPages.add(expired("h12"));
        assertThrows(ApiException.class, this::poll);
        assertEquals(List.of("resync", "resync"), received, "the next one after the interval");
    }

    /** Round 8, fix 1: the same for a server that refuses every cursor as invalid (no head cursor: from the head). */
    @Test
    public void aServerThatRefusesEveryCursorResyncsAtMostOncePerInterval() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        for (int i = 0; i < 12; i++) {
            v2.eventPages.add(invalidCursor());
            v2.eventPages.add(page("head" + i, false));
            assertFalse(poll());
            assertEquals("head" + i, feed.cursor());
            advanceSeconds(5);
        }
        assertEquals(List.of("resync"), received);
        v2.eventPages.add(page("c2", false));
        poll();
        assertEquals(List.of("resync", "resync"), received,
                "the resync deferred within the interval is done at the first poll after it, even without a new refusal");
        v2.eventPages.add(page("c3", false));
        poll();
        assertEquals(2, received.size(), "and only once");
    }

    @Test
    public void theIntervalIsConfigurable() {
        String old = System.getProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY);
        try {
            System.clearProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY);
            assertEquals(Duration.ofSeconds(60), new V2EventFeed().minResyncInterval());
            System.setProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY, "300");
            assertEquals(Duration.ofSeconds(300), new V2EventFeed().minResyncInterval());
            System.setProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY, String.valueOf(Long.MAX_VALUE));
            assertEquals(Duration.ofDays(1), new V2EventFeed().minResyncInterval(),
                    "review of round 8: clamped to a day, so the interval in nanoseconds cannot overflow");
            System.setProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY, "86401");
            assertEquals(Duration.ofDays(1), new V2EventFeed().minResyncInterval());
            System.setProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY, "soon");
            assertEquals(Duration.ofSeconds(60), new V2EventFeed().minResyncInterval(), "an unreadable value: the default");
        } finally {
            if (old == null) {
                System.clearProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY);
            } else {
                System.setProperty(V2EventFeed.MIN_RESYNC_INTERVAL_PROPERTY, old);
            }
        }
    }

    /**
     * Review of round 8: an interval set past a day is clamped, so the rate limit keeps working (an overflowed
     * interval in nanoseconds would throw or never defer).
     */
    @Test
    public void aHugeIntervalIsClampedAndStillLimitsResyncs() throws Exception {
        long[] clock = {0};
        V2EventFeed huge = new V2EventFeed(Duration.ofSeconds(Long.MAX_VALUE), () -> clock[0]);
        assertEquals(Duration.ofDays(1), huge.minResyncInterval());
        v2.eventPages.add(page("c1", false));
        huge.poll(v2, OWNER, listener);
        for (int i = 0; i < 3; i++) {
            v2.eventPages.add(expired("h" + i));
            v2.eventPages.add(page("n" + i, false));
            huge.poll(v2, OWNER, listener);
            clock[0] += Duration.ofHours(1).toNanos();
        }
        assertEquals(List.of("resync"), received, "one resync, then deferred");
    }

    @Test
    public void aClearedAnnouncementIsSignalled() throws Exception {
        List<String> cleared = new ArrayList<>();
        V2EventFeed.Listener l = new V2EventFeed.Listener() {
            @Override
            public void eventReceived(MessageEvent event) {
            }

            @Override
            public void resync() {
            }

            @Override
            public void announcementCleared() {
                cleared.add("cleared");
            }
        };
        v2.eventPages.add(page("c1", false));
        feed.poll(v2, OWNER, l);   // head; #10 answers 404: none now
        v2.eventPages.add(page("c2", false, new AnnouncementEvent("401", T, "a"), new AnnouncementEvent("402", T, null)));
        feed.poll(v2, OWNER, l);
        assertEquals(List.of("cleared", "cleared"), cleared);
    }

    @Test
    public void anotherValidationProblemIsAnErrorAndKeepsTheCursor() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.eventPages.add(SimulationControllerV2FacadeTest.problem(400, "validation-failed", "limit out of range"));
        assertThrows(ApiException.class, this::poll);
        assertEquals("c1", feed.cursor());
        assertEquals(List.of(), received);
    }

    @Test
    public void aSecondExpiryInOnePollIsAnError() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.eventPages.add(expired("h"));
        v2.eventPages.add(expired("h"));
        ApiException e = assertThrows(ApiException.class, this::poll);
        assertEquals(410, e.getCode());
        assertEquals(List.of("resync"), received, "one resync, not a loop");
    }

    @Test
    public void aFailedPollKeepsTheCursor() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.eventPages.add(SimulationControllerV2FacadeTest.problem(500, "internal-error", null));
        assertThrows(ApiException.class, this::poll);
        assertEquals("c1", feed.cursor());
        v2.calls.clear();
        v2.eventPages.add(page("c2", false));
        poll();
        assertEquals(List.of("events after=c1"), v2.calls, "asked again from the same place");
    }

    @Test
    public void eachEventIsMappedToWhatV0Delivered() throws Exception {
        v2.eventPages.add(page("c1", false));
        poll();
        v2.eventPages.add(page("c2", false,
                jobEvent("301", JobState.FAILED),
                new ExportJobEvent("302", T, "77", "1001", "SimID_1001_0_", ExportJobState.COMPLETED, 1.0, "CSV", "https://x/y.zip"),
                new AnnouncementEvent("303", T, "maintenance at noon"),
                new AnnouncementEvent("304", T, null),
                new UnknownEvent("data-job", "305", T),
                jobEvent("306", JobState.UNKNOWN)));
        poll();
        assertEquals(3, received.size(), "a cleared announcement, an unknown type and an unknown state are dropped");

        SimulationJobStatusEvent job = (SimulationJobStatusEvent) received.get(0);
        assertEquals(new KeyValue("1001"), job.getVCSimulationIdentifier().getSimulationKey());
        assertEquals(OWNER, job.getVCSimulationIdentifier().getOwner(), "the caller owns its events");
        assertTrue(job.getJobStatus().getSchedulerStatus().isFailed());

        ExportEvent export = (ExportEvent) received.get(1);
        assertEquals(77L, export.getJobID());
        assertEquals(ExportProgressType.EXPORT_COMPLETE, export.getEventType());
        assertEquals("https://x/y.zip", export.getLocation());

        VCellMessageEvent broadcast = (VCellMessageEvent) received.get(2);
        assertEquals(VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST, broadcast.getEventTypeID());
        assertEquals("maintenance at noon", broadcast.getMessageData().getData());
    }

    @Test
    public void theCurrentAnnouncementIsShownAtTheStartAndNotAgainAfterAResync() throws Exception {
        v2.announcement = new Announcement("maintenance at noon", T);
        v2.eventPages.add(page("c1", false));
        poll();
        assertEquals(1, received.size());
        assertEquals("maintenance at noon", ((VCellMessageEvent) received.get(0)).getMessageData().getData());

        v2.eventPages.add(expired("h"));
        v2.eventPages.add(page("h2", false));
        poll();
        assertEquals(List.of(received.get(0), "resync"), received, "the same announcement is not shown twice");

        v2.announcement = new Announcement("maintenance moved to 2pm", T);
        advanceSeconds(60);
        v2.eventPages.add(expired("h3"));
        v2.eventPages.add(page("h4", false));
        poll();
        assertEquals(4, received.size(), "a change missed while the cursor was expired is shown");
    }

    @Test
    public void anAnnouncementThatCannotBeReadDoesNotFailThePoll() throws Exception {
        v2.announcement = SimulationControllerV2FacadeTest.transportFailure();
        v2.eventPages.add(page("c1", false));
        assertFalse(poll());
        assertEquals("c1", feed.cursor());
    }
}
