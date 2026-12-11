package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.RunRequestKind;
import org.vcell.api.dto.simulations.RunRequestState;
import org.vcell.api.dto.simulations.DocumentLink;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.dto.simulations.SimulationJobSummary;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.dto.simulations.SimulationState;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.server.DocumentSimulationStatus;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The desktop's /api/v2 run-control facade (docs/api-v2-run-control-design.md §4.1, step 8a) against a fake v2
 * client and a fake RPC controller that counts its calls: always v2, with no capability check and no RPC fallback
 * (decision of 2026-12-02), start through its request to its run, stop, status mapping (including
 * {@code dataSimulationId}), and the problems mapped to RPC's messages.
 */
@Tag("Fast")
public class SimulationControllerV2FacadeTest {

    private static final String SIM = "1001";
    private static final String PARENT = "900";
    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final VCSimulationIdentifier SIM_ID = new VCSimulationIdentifier(new KeyValue(SIM), OWNER);

    // ------------------------------------------------------------------ fakes

    /** A v2 client whose answers the test queues; every call is recorded. */
    static class FakeV2 implements SimulationRunsClient {
        final List<String> calls = new ArrayList<>();
        final Deque<Object> startAnswers = new ArrayDeque<>();
        final Deque<Object> requestAnswers = new ArrayDeque<>();
        final Deque<Object> stopAnswers = new ArrayDeque<>();
        final Map<String, Deque<Object>> statusAnswers = new HashMap<>();
        Object documentAnswer;
        final Deque<Object> jobPages = new ArrayDeque<>();
        final Deque<Object> eventPages = new ArrayDeque<>();
        Object announcement = problem(404, "not-found", "no announcement");

        @Override
        public SimulationRunRequest startSimulationRun(String simulationId) throws ApiException {
            calls.add("start " + simulationId);
            return answer(startAnswers);
        }

        @Override
        public SimulationRunRequest getSimulationRunRequest(String simulationId, String requestId) throws ApiException {
            calls.add("request " + simulationId + " " + requestId);
            return answer(requestAnswers);
        }

        @Override
        public SimulationRun stopSimulationRun(String simulationId, String runId) throws ApiException {
            calls.add("stop " + simulationId + " run " + runId);
            return answer(stopAnswers);
        }

        @Override
        public SimulationRunStatus getSimulationRunStatus(String simulationId) throws ApiException {
            calls.add("status " + simulationId);
            Deque<Object> answers = statusAnswers.get(simulationId);
            if (answers == null) {
                throw problem(404, "not-found", "no such simulation");
            }
            // the last answer repeats
            return answers.size() > 1 ? answer(answers) : answerKeep(answers);
        }

        @Override
        public SimulationRunStatuses listBioModelSimulationRunStatuses(String bioModelId) throws ApiException {
            calls.add("biomodel " + bioModelId);
            return answerKeep(documentAnswer);
        }

        @Override
        public SimulationRunStatuses listMathModelSimulationRunStatuses(String mathModelId) throws ApiException {
            calls.add("mathmodel " + mathModelId);
            return answerKeep(documentAnswer);
        }

        @Override
        public SimulationJobPage listMySimulationJobs(String cursor, Boolean hasData, Integer limit, String simulationId,
                                                      List<JobState> states, OffsetDateTime submittedFrom,
                                                      OffsetDateTime submittedTo) throws ApiException {
            calls.add("jobs cursor=" + cursor + " limit=" + limit + " states=" + states + " sim=" + simulationId
                    + " hasData=" + hasData + " from=" + (submittedFrom != null) + " to=" + (submittedTo != null));
            return answer(jobPages);
        }

        @Override
        public EventPage listMyEvents(String after, Integer limit) throws ApiException {
            calls.add("events after=" + after);
            return answer(eventPages);
        }

        @Override
        public Announcement getAnnouncement() throws ApiException {
            calls.add("announcement");
            return answerKeep(announcement);
        }

        void status(String simulationId, Object... answers) {
            statusAnswers.put(simulationId, new ArrayDeque<>(List.of(answers)));
        }

        List<String> v2Calls() {
            return List.copyOf(calls);
        }

        @SuppressWarnings("unchecked")
        private static <T> T answer(Deque<Object> answers) throws ApiException {
            return answerKeep(answers.removeFirst());
        }

        @SuppressWarnings("unchecked")
        private static <T> T answerKeep(Object answer) throws ApiException {
            if (answer instanceof Deque<?> d) {
                answer = d.peekFirst();
            }
            if (answer instanceof ApiException e) {
                throw e;
            }
            if (answer instanceof RuntimeException e) {
                throw e;   // a request that failed before it was answered (a token refresh on the way)
            }
            return (T) answer;
        }
    }

    /** The RPC controller: records each call and answers fixed values. */
    static final class FakeRpc implements SimulationController {
        final List<String> calls = new ArrayList<>();
        final SimulationStatus status = SimulationStatus.newNeverRan(1);

        @Override
        public SimulationStatus startSimulation(VCSimulationIdentifier id, int jobs) {
            calls.add("start " + id.getSimulationKey());
            return status;
        }

        @Override
        public SimulationStatus stopSimulation(VCSimulationIdentifier id) {
            calls.add("stop " + id.getSimulationKey());
            return status;
        }

        @Override
        public SimulationStatus[] getSimulationStatus(KeyValue[] simKeys) {
            calls.add("status[] " + simKeys.length);
            return new SimulationStatus[]{status};
        }

        @Override
        public SimulationStatus getSimulationStatus(KeyValue simulationKey) {
            calls.add("status " + simulationKey);
            return status;
        }

        @Override
        public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec spec) {
            calls.add("jobs");
            return new SimpleJobStatus[0];
        }
    }

    /** What the job manager would receive. */
    static final class Polled implements PolledSimulationStatusListener {
        record Notice(KeyValue key, SimulationStatus status, boolean newData, boolean newFailure, int jobIndex) {
        }

        final List<Notice> notices = new ArrayList<>();

        @Override
        public void simulationStatusPolled(VCSimulationIdentifier id, SimulationStatus status, boolean newData,
                                           boolean newFailure, int jobIndex) {
            notices.add(new Notice(id.getSimulationKey(), status, newData, newFailure, jobIndex));
        }
    }

    private final FakeV2 v2 = new FakeV2();
    private final FakeRpc rpc = new FakeRpc();
    private final Polled polled = new Polled();

    private SimulationControllerV2Facade facade() {
        SimulationControllerV2Facade f = new SimulationControllerV2Facade(rpc, v2, 0);
        f.setPolledStatusListener(polled);
        return f;
    }

    // ------------------------------------------------------------------ records

    static ApiException problem(int status, String slug, String detail) {
        String body = "{\"type\":\"/api/problems/" + slug + "\",\"title\":\"t\",\"status\":" + status
                + (detail == null ? "" : ",\"detail\":\"" + detail + "\"") + "}";
        return new ApiException(status, "HTTP " + status, null, body);
    }

    static ApiException transportFailure() {
        return new ApiException(new IOException("connection reset"));
    }

    static SimulationJob job(String simulationId, int run, int jobIndex, JobState state, boolean hasData) {
        OffsetDateTime t = OffsetDateTime.parse("2026-12-01T10:00:00-05:00");
        boolean ended = state == JobState.COMPLETED || state == JobState.FAILED || state == JobState.STOPPED;
        return new SimulationJob(simulationId, Integer.toString(run), jobIndex, Integer.toString(run << 4), state,
                state == JobState.FAILED ? "solver failed" : state.value(), null,
                state == JobState.RUNNING ? 0.5 : null, null, t, t, t, ended ? t : null, hasData, "REL", null, null);
    }

    static SimulationRunStatus runStatus(String simulationId, String dataSimulationId, int run, SimulationState state,
                                         boolean stopRequested, SimulationJob... jobs) {
        boolean hasData = List.of(jobs).stream().anyMatch(SimulationJob::hasData);
        SimulationRun r = new SimulationRun(simulationId, dataSimulationId, Integer.toString(run), "17", "owner", state,
                jobs.length, stopRequested, OffsetDateTime.parse("2026-12-01T10:00:00-05:00"), hasData, List.of(jobs));
        return new SimulationRunStatus(simulationId, dataSimulationId, state, state.value(), hasData, r);
    }

    static SimulationRunStatus neverRan(String simulationId, String dataSimulationId) {
        return new SimulationRunStatus(simulationId, dataSimulationId, SimulationState.NEVER_RAN, null, false, null);
    }

    static SimulationRunRequest request(String requestId, RunRequestState state, String runId, Problem problem) {
        return new SimulationRunRequest(requestId, SIM, SIM, RunRequestKind.START, state, runId, problem, null, null);
    }

    // ------------------------------------------------------------------ always v2, never a fallback (2026-12-02)

    @Test
    public void everyCallGoesOverV2WithoutACapabilityCheck() throws Exception {
        v2.startAnswers.add(request("41", RunRequestState.PENDING, null, null));
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        v2.stopAnswers.add(runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)).latestRun());
        v2.documentAnswer = new SimulationRunStatuses(List.of(neverRan(SIM, SIM)));
        v2.jobPages.add(new SimulationJobPage(List.of(), null));
        SimulationControllerV2Facade f = facadeWithCaller();
        f.startSimulation(SIM_ID, 1);
        f.stopSimulation(SIM_ID);
        f.getSimulationStatus(new KeyValue(SIM));
        f.getSimulationStatus(new KeyValue[]{new KeyValue(SIM)});
        assertNotNull(f.getBioModelSimulationStatuses(new KeyValue("5")));
        assertNotNull(f.getMathModelSimulationStatuses(new KeyValue("6")));
        f.getSimpleJobStatus(dialogQuery(200));
        assertEquals(List.of("start 1001", "status 1001", "stop 1001 run 2", "status 1001", "status 1001", "biomodel 5", "mathmodel 6",
                "jobs cursor=null limit=200 states=[WAITING, QUEUED, DISPATCHED, RUNNING] sim=null hasData=null from=true to=true"),
                v2.calls, "no capabilities request, nothing else first");
        assertEquals(List.of(), rpc.calls);
    }

    /** The failures the facade used to answer over RPC: no answer, a server error, a refused token. */
    static List<ApiException> failuresThatUsedToFallBack() {
        return List.of(transportFailure(), problem(500, "internal-error", "boom"),
                new ApiException(502, "HTTP 502", null, "<html>bad gateway</html>"), problem(503, "service-unavailable", null),
                problem(401, "not-authenticated", "sign in again"));
    }

    @Test
    public void aFailedStatusReadIsReportedAndNeverRetriedOverRpc() {
        for (ApiException failure : failuresThatUsedToFallBack()) {
            v2.status(SIM, failure);
            SimulationControllerV2Facade f = facade();
            assertThrows(DataAccessException.class, () -> f.getSimulationStatus(new KeyValue(SIM)), failure.getMessage());
            SimulationStatus[] batch = assertDoesNotThrow(() -> f.getSimulationStatus(new KeyValue[]{new KeyValue(SIM)}));
            assertTrue(batch[0].isStatusUnavailable(), failure.getMessage());
            assertTrue(f.watched().containsKey(new KeyValue(SIM)), "followed, to be read again over v2");
        }
        assertEquals(0, rpc.calls.size(), "zero RPC calls: " + rpc.calls);
    }

    @Test
    public void aFailedDocumentViewIsReportedAndNeverRetriedOverRpc() {
        for (ApiException failure : failuresThatUsedToFallBack()) {
            v2.documentAnswer = failure;
            assertThrows(DataAccessException.class, () -> facade().getBioModelSimulationStatuses(new KeyValue("5")), failure.getMessage());
            assertThrows(DataAccessException.class, () -> facade().getMathModelSimulationStatuses(new KeyValue("6")), failure.getMessage());
        }
        assertEquals(0, rpc.calls.size(), "zero RPC calls: " + rpc.calls);
    }

    @Test
    public void aFailedJobQueryIsReportedAndNeverRetriedOverRpc() {
        for (ApiException failure : failuresThatUsedToFallBack()) {
            v2.jobPages.add(failure);
            assertThrows(DataAccessException.class, () -> facadeWithCaller().getSimpleJobStatus(dialogQuery(200)), failure.getMessage());
            // a failure on a later page too: the partial rows are not shown, and nothing is read over RPC
            v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.RUNNING)), "c2"));
            v2.jobPages.add(failure);
            assertThrows(DataAccessException.class, () -> facadeWithCaller().getSimpleJobStatus(dialogQuery(200)), failure.getMessage());
        }
        assertEquals(0, rpc.calls.size(), "zero RPC calls: " + rpc.calls);
    }

    @Test
    public void aFailedStartOrStopIsReportedAndNeverRetriedOverRpc() {
        for (ApiException failure : failuresThatUsedToFallBack()) {
            v2.startAnswers.add(failure);
            assertThrows(DataAccessException.class, () -> facade().startSimulation(SIM_ID, 1), failure.getMessage());
            v2.status(SIM, failure);
            assertThrows(DataAccessException.class, () -> facade().stopSimulation(SIM_ID), failure.getMessage());
        }
        assertEquals(0, rpc.calls.size(), "zero RPC calls: " + rpc.calls);
    }

    @Test
    public void aRefusedTokenIsReportedWithTheProblemsText() {
        v2.status(SIM, problem(401, "not-authenticated", "sign in again"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getSimulationStatus(new KeyValue(SIM)));
        assertTrue(e.getMessage().contains("sign in again"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    // ------------------------------------------------------------------ the jobs dialog (#7, step 8b)

    private SimulationControllerV2Facade facadeWithCaller() {
        SimulationControllerV2Facade f = new SimulationControllerV2Facade(rpc, v2, () -> OWNER, 0);
        f.setPolledStatusListener(polled);
        return f;
    }

    /** The dialog's query: the caller's jobs of the past day in the states checked. */
    static SimpleJobStatusQuerySpec dialogQuery(int maxRows) {
        SimpleJobStatusQuerySpec spec = new SimpleJobStatusQuerySpec();
        spec.userid = OWNER.getName();
        spec.maxRows = maxRows;
        spec.completed = false;
        spec.stopped = false;
        spec.failed = false;
        spec.submitLowMS = 1_000_000L;
        spec.submitHighMS = 2_000_000L;
        return spec;
    }

    static SimulationJobSummary jobRow(String simulationId, int jobIndex, JobState state) {
        return new SimulationJobSummary(simulationId, "sim" + simulationId, "2", jobIndex, "32", state, state.value(),
                "Combined Stiff Solver (IDA/CVODE)", OffsetDateTime.parse("2026-12-01T10:00:00-05:00"), false, "REL",
                new DocumentLink("5", "model", "app", null, null), null);
    }

    @Test
    public void theJobsDialogReadsTheCallersJobsOverV2PageByPage() throws Exception {
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.RUNNING), jobRow(SIM, 1, JobState.QUEUED)), "c2"));
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow("1002", 0, JobState.WAITING)), null));
        SimpleJobStatus[] rows = facadeWithCaller().getSimpleJobStatus(dialogQuery(200));
        assertEquals(3, rows.length);
        assertEquals(List.of(
                "jobs cursor=null limit=200 states=[WAITING, QUEUED, DISPATCHED, RUNNING] sim=null hasData=null from=true to=true",
                "jobs cursor=c2 limit=198 states=[WAITING, QUEUED, DISPATCHED, RUNNING] sim=null hasData=null from=true to=true"),
                v2.v2Calls());
        assertEquals(List.of(), rpc.calls);
        SimpleJobStatus first = rows[0];
        assertEquals(new KeyValue(SIM), first.simulationMetadata.vcSimID.getSimulationKey());
        assertEquals(OWNER, first.simulationMetadata.vcSimID.getOwner(), "the caller owns the jobs");
        assertEquals("sim1001", first.simulationMetadata.simname);
        assertTrue(first.jobStatus.getSchedulerStatus().isRunning());
        assertEquals(32, first.jobStatus.getTaskID());
        assertEquals("REL", first.jobStatus.getServerID().toString());
    }

    @Test
    public void theJobsDialogStopsAtItsRowLimit() throws Exception {
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.RUNNING), jobRow(SIM, 1, JobState.RUNNING)), "c2"));
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 2, JobState.RUNNING), jobRow(SIM, 3, JobState.RUNNING)), "c3"));
        assertEquals(3, facadeWithCaller().getSimpleJobStatus(dialogQuery(3)).length);
        assertEquals(2, v2.v2Calls().size(), "no page after the limit is reached");
        assertTrue(v2.v2Calls().get(1).contains("limit=1"));
    }

    @Test
    public void allStatesOrNoneAskForEveryState() {
        SimpleJobStatusQuerySpec all = new SimpleJobStatusQuerySpec();
        assertNull(SimulationControllerV2Facade.statesOf(all));
        SimpleJobStatusQuerySpec none = new SimpleJobStatusQuerySpec();
        none.waiting = none.queued = none.dispatched = none.running = none.completed = none.stopped = none.failed = false;
        assertNull(SimulationControllerV2Facade.statesOf(none), "RPC adds no state condition when none is checked");
    }

    /**
     * No v2 endpoint answers these queries, and the jobs dialog never builds one (it names the caller and sets only job
     * states and a submit range), so they are refused locally: never sent over RPC (plan §5.1.1, G12).
     */
    @Test
    public void aJobQueryV2CannotSayIsRefusedWithoutRpc() throws Exception {
        SimulationControllerV2Facade f = facadeWithCaller();
        SimpleJobStatusQuerySpec otherUser = dialogQuery(200);
        otherUser.userid = "someoneelse";
        SimpleJobStatusQuerySpec host = dialogQuery(200);
        host.computeHost = "node1";
        SimpleJobStatusQuerySpec started = dialogQuery(200);
        started.startLowMS = 1L;
        SimpleJobStatusQuerySpec secondPage = dialogQuery(200);
        secondPage.startRow = 201;
        for (SimpleJobStatusQuerySpec spec : List.of(otherUser, host, started, secondPage)) {
            assertThrows(DataAccessException.class, () -> f.getSimpleJobStatus(spec));
        }
        assertThrows(DataAccessException.class, () -> f.getSimpleJobStatus(null));
        assertEquals(List.of(), v2.v2Calls());
        assertEquals(List.of(), rpc.calls, "nothing over RPC");
    }

    /** Signed out, the jobs dialog's query is refused locally with a sign-in message, never sent over RPC (G12). */
    @Test
    public void withoutACallerTheJobQueryIsRefusedWithoutRpc() throws Exception {
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getSimpleJobStatus(dialogQuery(200)));
        assertTrue(e.getMessage().contains("Sign in"), e.getMessage());
        assertEquals(List.of(), v2.v2Calls());
        assertEquals(List.of(), rpc.calls, "nothing over RPC");
    }

    /**
     * Round 8, fix 3: a page cursor the server refuses ({@code 400 invalid-cursor}) restarts the jobs list from its
     * first page once, with the full row limit again; a second refusal is reported as before, not sent to RPC.
     */
    @Test
    public void anInvalidPageCursorRestartsTheJobListOnceFromTheFirstPage() throws Exception {
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.RUNNING), jobRow(SIM, 1, JobState.QUEUED)), "c2"));
        v2.jobPages.add(V2EventFeedTest.invalidCursor());
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.RUNNING), jobRow(SIM, 1, JobState.QUEUED)), "d2"));
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow("1002", 0, JobState.WAITING)), null));
        SimpleJobStatus[] rows = facadeWithCaller().getSimpleJobStatus(dialogQuery(200));
        assertEquals(3, rows.length, "each row once");
        List<String> cursors = v2.v2Calls().stream().map(c -> c.substring(0, c.indexOf(" limit="))).toList();
        assertEquals(List.of("jobs cursor=null", "jobs cursor=c2", "jobs cursor=null", "jobs cursor=d2"), cursors);
        assertTrue(v2.v2Calls().get(2).contains("limit=200"), "the restart asks for the full limit");
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void anInvalidPageCursorAfterTheRestartIsReported() {
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.RUNNING)), "c2"));
        v2.jobPages.add(V2EventFeedTest.invalidCursor());
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.RUNNING)), "d2"));
        v2.jobPages.add(V2EventFeedTest.invalidCursor());
        assertThrows(DataAccessException.class, () -> facadeWithCaller().getSimpleJobStatus(dialogQuery(200)));
        assertEquals(4, v2.v2Calls().size(), "one restart, not a loop");
        assertEquals(List.of(), rpc.calls, "not repeated over RPC");
    }

    @Test
    public void aRefusedJobQueryIsReportedNotRetriedOverRpc() {
        v2.jobPages.add(problem(400, "validation-failed", "bad submittedFrom"));
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> facadeWithCaller().getSimpleJobStatus(dialogQuery(200)));
        assertTrue(e.getMessage().contains("bad submittedFrom"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aJobRowInAStateThisClientDoesNotKnowIsLeftOut() throws Exception {
        v2.jobPages.add(new SimulationJobPage(List.of(jobRow(SIM, 0, JobState.UNKNOWN), jobRow(SIM, 1, JobState.RUNNING)), null));
        SimpleJobStatus[] rows = facadeWithCaller().getSimpleJobStatus(dialogQuery(200));
        assertEquals(1, rows.length);
        assertEquals(1, rows[0].jobStatus.getJobIndex());
    }

    // ------------------------------------------------------------------ polling once v2 events arrive (step 8b)

    @Test
    public void withEventsReadsAndStopsAreNotFollowed() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        v2.stopAnswers.add(runStatus(SIM, SIM, 2, SimulationState.RUNNING, true, job(SIM, 2, 0, JobState.RUNNING, false)).latestRun());
        SimulationControllerV2Facade f = facade();
        f.jobEventsReceived();
        assertTrue(f.getSimulationStatus(new KeyValue(SIM)).isRunning());
        f.stopSimulation(SIM_ID);
        assertTrue(f.watched().isEmpty(), "events carry the run's changes");
    }

    @Test
    public void withEventsAStartIsFollowedOnlyUntilItsRunIsVisible() throws Exception {
        v2.startAnswers.add(request("41", RunRequestState.PENDING, null, null));
        v2.requestAnswers.add(request("41", RunRequestState.ACCEPTED, "2", null));
        v2.status(SIM,
                runStatus(SIM, SIM, 1, SimulationState.COMPLETED, false, job(SIM, 1, 0, JobState.COMPLETED, true)),
                runStatus(SIM, SIM, 2, SimulationState.WAITING, false, job(SIM, 2, 0, JobState.WAITING, false)));
        SimulationControllerV2Facade f = facade();
        f.jobEventsReceived();
        f.startSimulation(SIM_ID, 1);
        assertTrue(f.watched().containsKey(new KeyValue(SIM)), "a pending request has no job rows, so no events");
        f.pollOnce();   // accepted; run 2 not visible yet
        assertTrue(f.watched().containsKey(new KeyValue(SIM)));
        assertEquals(0, polled.notices.size());
        f.pollOnce();   // run 2 visible: shown once, then left to events
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).status().isActive());
        assertTrue(f.watched().isEmpty());
    }

    @Test
    public void whatWasFollowedBeforeEventsArrivedIsLeftToEvents() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.getSimulationStatus(new KeyValue(SIM));
        assertTrue(f.watched().containsKey(new KeyValue(SIM)));
        f.jobEventsReceived();
        v2.calls.clear();
        f.pollOnce();
        assertTrue(f.watched().isEmpty());
        assertEquals(List.of(), v2.calls, "dropped without another read");
    }

    @Test
    public void whenEventsStopArrivingPollingResumes() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.jobEventsReceived();
        f.eventsStopped();
        f.getSimulationStatus(new KeyValue(SIM));
        assertTrue(f.watched().containsKey(new KeyValue(SIM)));
    }

    /**
     * Review of #2365, risk 2: "events delivered" means job events were received recently, not that a poll of the log
     * succeeded. With sched's event writer off, no job event arrives, and the facade keeps following runs by polling.
     */
    @Test
    public void jobEventsCountOnlyWhileTheyAreRecent() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        java.util.concurrent.atomic.AtomicLong nanos = new java.util.concurrent.atomic.AtomicLong(Long.MIN_VALUE / 2 + 1_000);   // nanoTime may take any value: 'none yet' is not a time
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        assertFalse(f.isEventsDelivered(), "no job event yet");
        f.jobEventsReceived();
        assertTrue(f.isEventsDelivered());
        nanos.addAndGet(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(SimulationControllerV2Facade.JOB_EVENTS_FRESH_MILLIS) + 1);
        assertFalse(f.isEventsDelivered(), "none for a while: the writer may be off");
        f.getSimulationStatus(new KeyValue(SIM));
        assertTrue(f.watched().containsKey(new KeyValue(SIM)), "so a running simulation is followed by polling again");
    }

    /**
     * Second-pass review of #2365, 3: runs left to events while they arrived are followed by polling again when they go
     * stale, and at once when the feed fails.
     */
    @Test
    public void runsLeftToEventsArePolledAgainWhenEventsGoStale() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)),
                runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        java.util.concurrent.atomic.AtomicLong nanos = new java.util.concurrent.atomic.AtomicLong(0);
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        f.jobEventsReceived();
        assertTrue(f.getSimulationStatus(new KeyValue(SIM)).isRunning());
        assertTrue(f.watched().isEmpty());
        assertTrue(f.leftToEvents().containsKey(new KeyValue(SIM)), "kept aside while events arrive");
        f.pollOnce();
        assertTrue(f.watched().isEmpty(), "still fresh: not polled");

        nanos.addAndGet(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(SimulationControllerV2Facade.JOB_EVENTS_FRESH_MILLIS) + 1);
        f.pollOnce();   // stale: followed again, read, and its end shown
        assertTrue(f.leftToEvents().isEmpty());
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).status().isCompleted());
        assertTrue(f.watched().isEmpty(), "dropped once it ended");
    }

    @Test
    public void runsLeftToEventsArePolledAgainAtOnceWhenTheFeedFails() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.jobEventsReceived();
        f.getSimulationStatus(new KeyValue(SIM));
        assertTrue(f.leftToEvents().containsKey(new KeyValue(SIM)));
        f.eventsStopped();
        assertTrue(f.watched().containsKey(new KeyValue(SIM)));
        assertTrue(f.leftToEvents().isEmpty());
    }

    // ------------------------------------------------------------------ start

    @Test
    public void aStartFollowsItsRequestToItsRunAndThatRunToItsEnd() throws Exception {
        v2.startAnswers.add(request("41", RunRequestState.PENDING, null, null));
        v2.requestAnswers.add(request("41", RunRequestState.PENDING, null, null));
        v2.requestAnswers.add(request("41", RunRequestState.ACCEPTED, "2", null));
        v2.status(SIM,
                runStatus(SIM, SIM, 1, SimulationState.COMPLETED, false, job(SIM, 1, 0, JobState.COMPLETED, true)),
                runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, true)),
                runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, true)),
                runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        SimulationControllerV2Facade f = facade();

        SimulationStatus started = f.startSimulation(SIM_ID, 1);
        assertTrue(started.isStartRequested(), "a start answers 'start requested' at once");

        f.pollOnce();   // the request is pending: the status is not read
        assertEquals(List.of(), polled.notices);
        f.pollOnce();   // accepted with run 2, but the status still shows run 1: not this start's, not shown
        assertEquals(List.of(), polled.notices);
        f.pollOnce();   // run 2 is running
        f.pollOnce();   // unchanged: nothing to announce
        f.pollOnce();   // run 2 completed: announced, and no longer followed
        f.pollOnce();

        assertEquals(2, polled.notices.size(), polled.notices.toString());
        assertTrue(polled.notices.get(0).status().isRunning());
        assertTrue(polled.notices.get(1).status().isCompleted());
        assertTrue(polled.notices.get(1).newData());
        assertEquals(new KeyValue(SIM), polled.notices.get(1).key());
        assertTrue(f.watched().isEmpty());
        assertEquals(List.of("start 1001", "request 1001 41", "request 1001 41", "status 1001", "status 1001",
                "status 1001", "status 1001"), v2.v2Calls());
    }

    @Test
    public void aRunningSimulationIsRefusedWithRpcsMessage() {
        v2.startAnswers.add(problem(409, "simulation-running", "run 3 is running"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().startSimulation(SIM_ID, 1));
        assertTrue(e.getMessage().startsWith("Can't start, simulation[" + SIM_ID + "] is running already"), e.getMessage());
        assertTrue(e.getMessage().contains("run 3 is running"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
        assertTrue(polled.notices.isEmpty());
    }

    @Test
    public void tooManyJobsIsAFailedStatusAsOverRpc() throws Exception {
        v2.startAnswers.add(problem(409, "too-many-jobs", "scan of 500 jobs"));
        SimulationStatus status = facade().startSimulation(SIM_ID, 500);
        assertTrue(status.isFailed());
        assertEquals("Too many simulations (500) for parameter scan.", status.getDetails());
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).newFailure(), "the windows report the failure, as RPC's failed status event did");
    }

    @Test
    public void aSimulationThatDoesNotExistIsAFailedStatusAsOverRpc() throws Exception {
        v2.startAnswers.add(problem(404, "not-found", null));
        SimulationStatus status = facade().startSimulation(SIM_ID, 1);
        assertTrue(status.isFailed());
        assertEquals("Can't start, simulation [" + SIM_ID + "] doesn't exist", status.getDetails());
    }

    @Test
    public void aStartSomeoneElseOwnsIsRefused() {
        v2.startAnswers.add(problem(403, "forbidden", "only the owner may start it"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().startSimulation(SIM_ID, 1));
        assertTrue(e.getMessage().contains("only the owner may start it"), e.getMessage());
    }

    @Test
    public void anAmbiguousStartFailureIsReportedAndNeverRepeated() {
        v2.startAnswers.add(transportFailure());
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().startSimulation(SIM_ID, 1));
        assertTrue(e.getMessage().startsWith("Start simulation '" + SIM_ID + "' failed"), e.getMessage());
        assertEquals(List.of("start 1001"), v2.v2Calls(), "one POST");
        assertEquals(List.of(), rpc.calls, "no RPC start after a start that may have been recorded");

        v2.startAnswers.add(problem(503, "service-unavailable", null));
        assertThrows(DataAccessException.class, () -> facade().startSimulation(SIM_ID, 1));
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aStartSchedRejectsIsReportedAsAFailure() throws Exception {
        v2.startAnswers.add(request("41", RunRequestState.PENDING, null, null));
        v2.requestAnswers.add(request("41", RunRequestState.REJECTED, null,
                new Problem("/api/problems/too-many-jobs", "t", 409, "too many", null, null, null)));
        SimulationControllerV2Facade f = facade();
        f.startSimulation(SIM_ID, 300);
        f.pollOnce();
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).newFailure());
        assertEquals("Too many simulations (300) for parameter scan.", polled.notices.get(0).status().getDetails());
        assertTrue(f.watched().isEmpty());
    }

    @Test
    public void aCancelledStartShowsTheCurrentStatus() throws Exception {
        v2.startAnswers.add(request("41", RunRequestState.PENDING, null, null));
        v2.requestAnswers.add(request("41", RunRequestState.CANCELLED, null, null));
        v2.status(SIM, neverRan(SIM, SIM));
        SimulationControllerV2Facade f = facade();
        f.startSimulation(SIM_ID, 1);
        f.pollOnce();
        assertEquals(1, polled.notices.size(), "'submitted...' is replaced");
        assertNull(polled.notices.get(0).status(), "never ran");
        assertTrue(f.watched().isEmpty());
    }

    @Test
    public void aFailedRunIsAnnouncedOnceAsAFailure() throws Exception {
        v2.startAnswers.add(request("41", RunRequestState.PENDING, null, null));
        v2.requestAnswers.add(request("41", RunRequestState.ACCEPTED, "1", null));
        v2.status(SIM, runStatus(SIM, SIM, 1, SimulationState.FAILED, false,
                job(SIM, 1, 0, JobState.COMPLETED, true), job(SIM, 1, 1, JobState.FAILED, false)));
        SimulationControllerV2Facade f = facade();
        f.startSimulation(SIM_ID, 2);
        f.pollOnce();
        f.pollOnce();
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).newFailure());
        assertEquals(1, polled.notices.get(0).jobIndex(), "the failed job");
    }

    // ------------------------------------------------------------------ stop

    @Test
    public void aStopNamesTheLatestRunAndShowsStoppingUntilSchedStopsIt() throws Exception {
        SimulationRunStatus running = runStatus(SIM, SIM, 3, SimulationState.RUNNING, false, job(SIM, 3, 0, JobState.RUNNING, false));
        v2.status(SIM, running,
                runStatus(SIM, SIM, 3, SimulationState.STOPPED, false, job(SIM, 3, 0, JobState.STOPPED, false)));
        v2.stopAnswers.add(runStatus(SIM, SIM, 3, SimulationState.RUNNING, true, job(SIM, 3, 0, JobState.RUNNING, false)).latestRun());
        SimulationControllerV2Facade f = facade();

        SimulationStatus status = f.stopSimulation(SIM_ID);
        assertTrue(status.isStopRequested(), "'stopping...' while sched has not stopped it");
        assertEquals(List.of("status 1001", "stop 1001 run 3"), v2.v2Calls());

        f.pollOnce();
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).status().isStopped());
        assertTrue(f.watched().isEmpty());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aStopOfARunThatEndedAnswersItsStatus() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 3, SimulationState.COMPLETED, false, job(SIM, 3, 0, JobState.COMPLETED, true)));
        v2.stopAnswers.add(runStatus(SIM, SIM, 3, SimulationState.COMPLETED, false, job(SIM, 3, 0, JobState.COMPLETED, true)).latestRun());
        SimulationStatus status = facade().stopSimulation(SIM_ID);
        assertTrue(status.isCompleted());
    }

    @Test
    public void aStopOfASimulationThatNeverRanStopsNothing() throws Exception {
        v2.status(SIM, neverRan(SIM, SIM));
        assertNull(facade().stopSimulation(SIM_ID));
        assertEquals(List.of("status 1001"), v2.v2Calls());
    }

    @Test
    public void aStopSomeoneElseOwnsUsesRpcsMessage() {
        v2.status(SIM, runStatus(SIM, SIM, 3, SimulationState.RUNNING, false, job(SIM, 3, 0, JobState.RUNNING, false)));
        v2.stopAnswers.add(problem(403, "forbidden", null));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().stopSimulation(SIM_ID));
        assertEquals("You are not authorized to stop this simulation!", e.getMessage());
    }

    @Test
    public void aStopOfASimulationTheCallerCannotSeeIsNotFound() {
        // no status answer queued: the fake answers 404
        ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, () -> facade().stopSimulation(SIM_ID));
        assertEquals("Can't stop, simulation [" + SIM_ID + "] doesn't exist", e.getMessage());
    }

    @Test
    public void anAmbiguousStopFailureIsReportedAndNeverRepeatedOverRpc() {
        v2.status(SIM, runStatus(SIM, SIM, 3, SimulationState.RUNNING, false, job(SIM, 3, 0, JobState.RUNNING, false)));
        v2.stopAnswers.add(transportFailure());
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().stopSimulation(SIM_ID));
        assertTrue(e.getMessage().startsWith("Stop simulation '" + SIM_ID + "' failed"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void anotherSitesRunIsReportedWithTheProblemsText() {
        v2.status(SIM, runStatus(SIM, SIM, 3, SimulationState.RUNNING, false, job(SIM, 3, 0, JobState.RUNNING, false)));
        v2.stopAnswers.add(problem(409, "wrong-site", "the run belongs to site test"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().stopSimulation(SIM_ID));
        assertTrue(e.getMessage().contains("the run belongs to site test"), e.getMessage());
    }

    // ------------------------------------------------------------------ status

    @Test
    public void statusIsTheServersAndTheKeyIsAskedAsGiven() throws Exception {
        // a never-started child: the server answers its parent's run (dataSimulationId), with jobs under the parent
        v2.status(SIM, runStatus(SIM, PARENT, 4, SimulationState.COMPLETED, false,
                job(PARENT, 4, 0, JobState.COMPLETED, true), job(PARENT, 4, 1, JobState.COMPLETED, true)));
        SimulationStatus status = facade().getSimulationStatus(new KeyValue(SIM));
        assertEquals(List.of("status 1001"), v2.v2Calls(), "the facade does not resolve a parent itself");
        assertTrue(status.isCompleted());
        assertTrue(status.getHasData());
        assertEquals(new KeyValue(PARENT), status.getVCSimulationIdentifier().getSimulationKey(), "the data simulation");
        assertEquals(OWNER, status.getVCSimulationIdentifier().getOwner());
        assertEquals(64, status.getJobStatus(0).getTaskID());
    }

    @Test
    public void statusOfASimulationThatNeverRanIsNullAsOverRpc() throws Exception {
        v2.status(SIM, neverRan(SIM, SIM));
        assertNull(facade().getSimulationStatus(new KeyValue(SIM)));
    }

    @Test
    public void statusOfASimulationTheCallerCannotSeeIsNull() throws Exception {
        assertNull(facade().getSimulationStatus(new KeyValue(SIM)));
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aRefusedStatusReadIsReportedNotRetriedOverRpc() {
        v2.status(SIM, problem(403, "forbidden", "linked to more than one VCell user"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getSimulationStatus(new KeyValue(SIM)));
        assertTrue(e.getMessage().contains("linked to more than one VCell user"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void anActiveStatusIsFollowedUntilItEnds() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)),
                runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        SimulationControllerV2Facade f = facade();
        assertTrue(f.getSimulationStatus(new KeyValue(SIM)).isRunning());
        assertTrue(f.watched().containsKey(new KeyValue(SIM)));
        f.pollOnce();
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).status().isCompleted());
        assertTrue(f.watched().isEmpty());
    }

    @Test
    public void theDocumentViewListsEachLinkedSimulationUnderItsOwnKey() throws Exception {
        String child = "1002";
        String running = "1003";
        v2.documentAnswer = new SimulationRunStatuses(List.of(
                neverRan(SIM, SIM),
                runStatus(child, PARENT, 1, SimulationState.COMPLETED, false, job(PARENT, 1, 0, JobState.COMPLETED, true)),
                runStatus(running, running, 1, SimulationState.RUNNING, false, job(running, 1, 0, JobState.RUNNING, false))));
        SimulationControllerV2Facade f = facade();
        List<DocumentSimulationStatus> statuses = f.getBioModelSimulationStatuses(new KeyValue("5"));
        assertEquals(List.of("biomodel 5"), v2.v2Calls(), "one request for the document");
        assertEquals(3, statuses.size());
        assertEquals(new DocumentSimulationStatus(new KeyValue(SIM), new KeyValue(SIM), null), statuses.get(0), "never ran");
        assertEquals(new KeyValue(child), statuses.get(1).simulationKey());
        assertEquals(new KeyValue(PARENT), statuses.get(1).dataSimulationKey(), "the key the server answered for");
        assertEquals(new KeyValue(PARENT), statuses.get(1).status().getVCSimulationIdentifier().getSimulationKey());
        assertTrue(statuses.get(2).status().isRunning());
        assertEquals(List.of(new KeyValue(running)), List.copyOf(f.watched().keySet()), "the active run is followed");

        v2.calls.clear();
        assertNotNull(f.getMathModelSimulationStatuses(new KeyValue("6")));
        assertEquals(List.of("mathmodel 6"), v2.v2Calls());
    }

    @Test
    public void aDocumentViewThatCannotBeReadIsReported() throws Exception {
        v2.documentAnswer = problem(404, "not-found", null);
        assertInstanceOf(DataAccessException.class,
                assertThrows(DataAccessException.class, () -> facade().getBioModelSimulationStatuses(new KeyValue("5"))));
        assertEquals(List.of(), rpc.calls);
    }

    // ------------------------------------------------------------------ the poller's lifetime and failures

    @Test
    public void aClosedFacadeStopsPolling() throws Exception {
        AtomicInteger polls = new AtomicInteger();
        SimulationRunsClient counting = new FakeV2() {
            @Override
            public SimulationRunStatus getSimulationRunStatus(String simulationId) {
                polls.incrementAndGet();
                return runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false));
            }
        };
        SimulationControllerV2Facade f = new SimulationControllerV2Facade(rpc, counting, 20);
        f.getSimulationStatus(new KeyValue(SIM));   // active: followed, which starts the poll thread
        long deadline = System.currentTimeMillis() + 5000;
        while (polls.get() < 3 && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(polls.get() >= 3, "the poll runs on its own");

        f.close();   // the connection is replaced
        Thread.sleep(50);
        int afterClose = polls.get();
        Thread.sleep(200);
        assertEquals(afterClose, polls.get(), "no poll after close");
        assertTrue(f.watched().isEmpty());
        f.getSimulationStatus(new KeyValue(SIM));
        assertTrue(f.watched().isEmpty(), "a closed facade follows nothing new");
    }

    @Test
    public void aSimulationThatIsGoneIsShownUnavailableAndDroppedAtOnce() throws Exception {
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.getSimulationStatus(new KeyValue(SIM));
        v2.status(SIM, problem(404, "not-found", null));
        f.pollOnce();
        assertTrue(f.watched().isEmpty(), "404: not asked again");
        assertTrue(polled.notices.get(0).status().isStatusUnavailable(), "not left as running");

        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        f.getSimulationStatus(new KeyValue(SIM));
        v2.status(SIM, problem(403, "forbidden", null));
        f.pollOnce();
        assertTrue(f.watched().isEmpty(), "403: not asked again");
        assertTrue(polled.notices.get(1).status().isStatusUnavailable(), "not left as running");
    }

    /**
     * Review of #2390, 1a and 1c: a vcell-rest outage longer than a minute. After MAX_CONSECUTIVE_FAILURES failed
     * polls the running simulation is shown as "status unavailable" (its last known status in the details), never
     * left as "running"; it is still followed, asked again every RETRY_INTERVAL_MILLIS, and once v2 answers, its real
     * status replaces the unavailable one and it is polled as before. Never over RPC.
     */
    @Test
    public void aVcellRestOutageLongerThanAMinuteShowsUnavailableAndRecoversOverV2() throws Exception {
        AtomicLong nanos = new AtomicLong(0);
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        assertTrue(f.getSimulationStatus(new KeyValue(SIM)).isRunning());

        v2.status(SIM, transportFailure());   // vcell-rest is down
        for (int i = 1; i < SimulationControllerV2Facade.MAX_CONSECUTIVE_FAILURES; i++) {
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
            f.pollOnce();
            assertEquals(List.of(), polled.notices, "nothing shown yet after " + i + " failures");
        }
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
        f.pollOnce();
        assertEquals(1, polled.notices.size());
        SimulationStatus shown = polled.notices.get(0).status();
        assertTrue(shown.isStatusUnavailable(), "shown as unavailable, not running");
        assertFalse(shown.isRunning());
        assertTrue(shown.getDetails().contains("last known (may be out of date): running"), shown.getDetails());
        assertTrue(f.watched().containsKey(new KeyValue(SIM)), "still followed");

        // the outage goes on: asked only every RETRY_INTERVAL_MILLIS, and shown unavailable once
        int calls = v2.calls.size();
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(30));
        f.pollOnce();
        assertEquals(calls, v2.calls.size(), "not asked again before the retry interval");
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(31));
        f.pollOnce();
        assertEquals(calls + 1, v2.calls.size(), "asked again after the retry interval");
        assertEquals(1, polled.notices.size(), "unavailable is shown once");

        // vcell-rest is back: the real status replaces "unavailable", and the polling is as before
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)),
                runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(61));
        f.pollOnce();
        assertEquals(2, polled.notices.size());
        assertTrue(polled.notices.get(1).status().isRunning(), "the real status replaces unavailable");
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
        f.pollOnce();
        assertTrue(polled.notices.get(2).status().isCompleted(), "polled at the usual interval again");
        assertTrue(f.watched().isEmpty());
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Review of #2390, 1b: a run left to events whose terminal event was lost, while another simulation's events keep
     * the feed fresh. After SILENT_RUN_MILLIS without an event of its own it gets one v2 status read, which shows it
     * ended. A run whose own events keep arriving is not read.
     */
    @Test
    public void aLostTerminalEventIsReadOverV2WhileOtherRunsEventsFlow() throws Exception {
        AtomicLong nanos = new AtomicLong(0);
        KeyValue other = new KeyValue("1002");
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        v2.status("1002", runStatus("1002", "1002", 1, SimulationState.RUNNING, false, job("1002", 1, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        f.jobEventsReceived(List.of(other));
        f.getSimulationStatus(new KeyValue(SIM));
        f.getSimulationStatus(other);
        assertTrue(f.leftToEvents().containsKey(new KeyValue(SIM)), "left to events while they arrive");
        v2.calls.clear();

        // four minutes: both runs have events of their own
        for (int minute = 1; minute <= 4; minute++) {
            nanos.addAndGet(TimeUnit.MINUTES.toNanos(1));
            f.jobEventsReceived(List.of(other, new KeyValue(SIM)));
            f.pollOnce();
        }
        assertEquals(List.of(), v2.calls, "a run whose events arrive is not read");

        // SIM's events stop (its completion is lost); the other run's keep coming
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        for (int minute = 1; minute <= 5; minute++) {
            nanos.addAndGet(TimeUnit.MINUTES.toNanos(1));
            f.jobEventsReceived(List.of(other));
            f.pollOnce();
        }
        assertEquals(List.of(), v2.calls, "five minutes of silence are not yet too long");
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(30));
        f.jobEventsReceived(List.of(other));
        f.pollOnce();
        assertEquals(List.of("status 1001"), v2.calls, "one v2 read of the silent run, none of the other");
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).status().isCompleted(), "its end is shown");
        assertFalse(f.leftToEvents().containsKey(new KeyValue(SIM)));
        assertTrue(f.watched().isEmpty());
        assertTrue(f.leftToEvents().containsKey(other), "the other run is still left to its events");
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Review of #2390, 2: a status read that fails is followed, and its status is read again over v2; after no answer
     * or a 5xx, at the shared back-off (re-review 4), not every few seconds.
     */
    @Test
    public void aFailedStatusReadIsReadAgainOverV2() throws Exception {
        AtomicLong nanos = new AtomicLong(0);
        v2.status(SIM, problem(503, "service-unavailable", null));
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        assertThrows(DataAccessException.class, () -> f.getSimulationStatus(new KeyValue(SIM)));
        v2.calls.clear();
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
        f.pollOnce();
        assertEquals(List.of(), v2.calls, "not asked again before the back-off: the server did not answer");

        // round 4, 3: the first retry fails too; the key stays at the back-off, not back to every 5 s
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(60));
        f.pollOnce();
        assertEquals(List.of("status 1001"), v2.calls, "the first retry");
        for (int i = 0; i < 11; i++) {
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
            f.pollOnce();
        }
        assertEquals(List.of("status 1001"), v2.calls, "not asked again for 55 s after the failed retry");

        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(10));
        f.pollOnce();
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).status().isCompleted(), "the read status replaces the unavailable one");
        assertTrue(f.watched().isEmpty());
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Re-review of #2390, 4: when the server does not answer for one key of the preload's batch, the rest are not
     * asked (a timeout each against a hung server) but marked unavailable and followed at the back-off. A key the
     * server refuses (4xx) does not stop the batch.
     */
    @Test
    public void aBatchStopsAskingAfterTheServerDidNotAnswer() throws Exception {
        AtomicLong nanos = new AtomicLong(0);
        v2.status(SIM, problem(403, "forbidden", null));
        v2.status("1002", transportFailure());
        v2.status("1003", runStatus("1003", "1003", 1, SimulationState.COMPLETED, false, job("1003", 1, 0, JobState.COMPLETED, true)));
        v2.status("1004", runStatus("1004", "1004", 1, SimulationState.COMPLETED, false, job("1004", 1, 0, JobState.COMPLETED, true)));
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        SimulationStatus[] statuses = f.getSimulationStatus(new KeyValue[]{new KeyValue(SIM), new KeyValue("1002"),
                new KeyValue("1003"), new KeyValue("1004")});
        assertEquals(List.of("status 1001", "status 1002"), v2.calls, "a 4xx goes on; no answer stops the asking");
        for (SimulationStatus s : statuses) {
            assertTrue(s.isStatusUnavailable());
        }
        assertEquals(new KeyValue("1004"), statuses[3].getVCSimulationIdentifier().getSimulationKey());
        v2.calls.clear();
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
        f.pollOnce();
        assertEquals(List.of("status 1001"), v2.calls, "only the key refused for its own reason is asked at the usual pace");
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Re-review of #2390, round 4, 4: a request that failed before it was answered (a token refresh on the way, a
     * RuntimeException from the client's request interceptor) is a failed read, as no answer: reported as a
     * DataAccessException, followed at the back-off, and in a batch it stops the asking.
     */
    @Test
    public void aRequestThatFailedBeforeItWasAnsweredIsAsNoAnswer() throws Exception {
        RuntimeException refreshFailed = new RuntimeException("failed to refresh accessToken: connect timed out",
                new IOException("connect timed out"));
        v2.status(SIM, refreshFailed);
        v2.status("1002", runStatus("1002", "1002", 1, SimulationState.COMPLETED, false, job("1002", 1, 0, JobState.COMPLETED, true)));
        SimulationControllerV2Facade f = facade();
        assertThrows(DataAccessException.class, () -> f.getSimulationStatus(new KeyValue(SIM)));
        assertTrue(f.watched().get(new KeyValue(SIM)).retrying, "followed at the back-off");
        v2.calls.clear();
        SimulationStatus[] statuses = assertDoesNotThrow(() -> f.getSimulationStatus(new KeyValue[]{new KeyValue(SIM), new KeyValue("1002")}));
        assertTrue(statuses[0].isStatusUnavailable());
        assertTrue(statuses[1].isStatusUnavailable(), "the rest are not asked");
        assertEquals(List.of("status 1001"), v2.calls);
        assertEquals(List.of(), rpc.calls);
    }

    /** Round 4, nit: a quiet run left to events is read after its silence, and nothing is delivered if it did not change. */
    @Test
    public void aQuietRunsSilenceReadDeliversNothingNew() throws Exception {
        AtomicLong nanos = new AtomicLong(0);
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        f.getSimulationStatus(new KeyValue(SIM));
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
        f.pollOnce();   // read once while no events arrive: nothing changed
        f.jobEventsReceived(List.of(new KeyValue("1002")));
        f.pollOnce();   // events arrive (for another run): SIM is left to them
        assertTrue(f.leftToEvents().containsKey(new KeyValue(SIM)));
        for (int minute = 0; minute < 6; minute++) {
            nanos.addAndGet(TimeUnit.MINUTES.toNanos(1));
            f.jobEventsReceived(List.of(new KeyValue("1002")));
            f.pollOnce();
        }
        assertTrue(v2.calls.stream().filter("status 1001"::equals).count() >= 3, "read after its silence: " + v2.calls);
        assertEquals(List.of(), polled.notices, "the same status is not delivered again (no data reload)");
    }

    /**
     * Re-review of #2390, 5: a run handed over to events and back. After its first outage it was shown unavailable,
     * recovered, and was left to events; a second outage is shown as unavailable again.
     */
    @Test
    public void aSecondOutageAfterAnEventsHandoverIsShownUnavailableAgain() throws Exception {
        AtomicLong nanos = new AtomicLong(0);
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        f.getSimulationStatus(new KeyValue(SIM));
        v2.status(SIM, transportFailure());
        for (int i = 0; i < SimulationControllerV2Facade.MAX_CONSECUTIVE_FAILURES; i++) {
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
            f.pollOnce();
        }
        assertEquals(1, polled.notices.size(), "first outage: shown unavailable");

        // events start arriving; the server answers again
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false)));
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(61));
        f.jobEventsReceived(List.of(new KeyValue(SIM)));
        f.pollOnce();
        assertTrue(polled.notices.get(1).status().isRunning(), "read once before the handover");
        assertTrue(f.leftToEvents().containsKey(new KeyValue(SIM)), "then left to events");

        // events stop, and the server goes down again
        v2.status(SIM, transportFailure());
        nanos.addAndGet(TimeUnit.MINUTES.toNanos(2));
        for (int i = 0; i < SimulationControllerV2Facade.MAX_CONSECUTIVE_FAILURES; i++) {
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(5));
            f.pollOnce();
        }
        assertEquals(3, polled.notices.size(), "second outage: shown unavailable again");
        assertTrue(polled.notices.get(2).status().isStatusUnavailable());
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Review of #2390, 2: the preload's batch read goes on past a key the server refuses, which is marked unavailable
     * (a key the server does not answer for stops the asking: {@link #aBatchStopsAskingAfterTheServerDidNotAnswer}).
     */
    @Test
    public void aBatchReadGoesOnPastAFailedKey() throws Exception {
        v2.status(SIM, problem(403, "forbidden", "linked to more than one VCell user"));
        v2.status("1002", runStatus("1002", "1002", 1, SimulationState.COMPLETED, false, job("1002", 1, 0, JobState.COMPLETED, true)));
        SimulationStatus[] statuses = facade().getSimulationStatus(new KeyValue[]{new KeyValue(SIM), new KeyValue("1002"), new KeyValue("1003")});
        assertTrue(statuses[0].isStatusUnavailable());
        assertEquals(new KeyValue(SIM), statuses[0].getVCSimulationIdentifier().getSimulationKey(), "identified by its key");
        assertTrue(statuses[1].isCompleted(), "the next key is still read");
        assertNull(statuses[2], "never ran (404)");
        assertEquals(List.of("status 1001", "status 1002", "status 1003"), v2.calls);
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void anUnknownJobStateDoesNotStopThePoll() throws Exception {
        SimulationRunStatus unknown = runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.UNKNOWN, false));
        SimulationRunStatus other = runStatus("1009", "1009", 1, SimulationState.RUNNING, false, job("1009", 1, 0, JobState.RUNNING, false));
        v2.status(SIM, unknown);
        v2.status("1009", other, runStatus("1009", "1009", 1, SimulationState.COMPLETED, false, job("1009", 1, 0, JobState.COMPLETED, true)));
        SimulationControllerV2Facade f = facade();

        assertNull(f.getSimulationStatus(new KeyValue(SIM)), "unreadable: no status, and no exception");
        assertTrue(f.watched().containsKey(new KeyValue(SIM)), "not terminal: followed");
        f.getSimulationStatus(new KeyValue("1009"));

        f.pollOnce();
        assertEquals(1, polled.notices.size(), "the other simulation is still polled");
        assertTrue(polled.notices.get(0).status().isCompleted());
        assertTrue(f.watched().containsKey(new KeyValue(SIM)));

        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.COMPLETED, false, job(SIM, 2, 0, JobState.COMPLETED, true)));
        f.pollOnce();
        assertEquals(2, polled.notices.size(), "readable again: shown");
        assertTrue(f.watched().isEmpty());
    }

    @Test
    public void anUnknownStateIsShownUnavailableAfterABoundedNumberOfPolls() throws Exception {
        AtomicLong nanos = new AtomicLong(0);
        v2.status(SIM, runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.UNKNOWN, false)));
        SimulationControllerV2Facade f = facade();
        f.setNanoClock(nanos::get);
        f.getSimulationStatus(new KeyValue(SIM));
        for (int i = 0; i < SimulationControllerV2Facade.MAX_CONSECUTIVE_FAILURES; i++) {
            f.pollOnce();
        }
        assertEquals(1, polled.notices.size());
        assertTrue(polled.notices.get(0).status().isStatusUnavailable());
        assertTrue(f.watched().containsKey(new KeyValue(SIM)), "still asked, at the retry interval");

        // round 4, nit: a status this client can never read is not asked every 60 s forever
        for (int i = SimulationControllerV2Facade.MAX_CONSECUTIVE_FAILURES; i < SimulationControllerV2Facade.MAX_RETRYING_FAILURES; i++) {
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(61));
            f.pollOnce();
        }
        assertTrue(f.watched().isEmpty(), "given up after about an hour of retries");
        assertEquals(1, polled.notices.size(), "still shown as unavailable, once");
    }

    @Test
    public void anErrorInAPollDoesNotEndPolling() throws Exception {
        AtomicInteger statusCalls = new AtomicInteger();
        SimulationRunsClient throwing = new FakeV2() {
            @Override
            public SimulationRunStatus getSimulationRunStatus(String simulationId) {
                if (statusCalls.incrementAndGet() == 2) {
                    throw new OutOfMemoryError("simulated");
                }
                return runStatus(SIM, SIM, 2, SimulationState.RUNNING, false, job(SIM, 2, 0, JobState.RUNNING, false));
            }
        };
        SimulationControllerV2Facade f = new SimulationControllerV2Facade(rpc, throwing, 0);
        f.getSimulationStatus(new KeyValue(SIM));
        f.pollOnce();   // the Error is caught and counted
        f.pollOnce();
        assertEquals(3, statusCalls.get());
        assertTrue(f.watched().containsKey(new KeyValue(SIM)));
    }

    @Test
    public void aRefusalWithoutAProblemBodyNamesTheHttpStatus() {
        v2.startAnswers.add(new ApiException(400, "HTTP 400", null, "<html>bad request</html>"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().startSimulation(SIM_ID, 1));
        assertEquals("HTTP 400", e.getMessage());

        v2.status(SIM, runStatus(SIM, SIM, 3, SimulationState.RUNNING, false, job(SIM, 3, 0, JobState.RUNNING, false)));
        v2.stopAnswers.add(new ApiException(409, "HTTP 409", null, null));
        e = assertThrows(DataAccessException.class, () -> facade().stopSimulation(SIM_ID));
        assertEquals("HTTP 409", e.getMessage());

        v2.startAnswers.add(new ApiException(502, "HTTP 502", null, "<html>bad gateway</html>"));
        e = assertThrows(DataAccessException.class, () -> facade().startSimulation(SIM_ID, 1));
        assertTrue(e.getMessage().endsWith("HTTP 502"), e.getMessage());
    }
}
