package org.vcell.api.messaging;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.dto.simulations.SimulationJobSummary;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.api.mapping.simulations.SimulationJobSummaryMapper;
import org.vcell.api.mapping.simulations.SimulationStatusMapper;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import cbit.vcell.server.DocumentSimulationStatus;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The desktop's {@link SimulationController}: run control, run status and the caller's job queries over
 * {@code /api/v2} (docs/api-v2-run-control-design.md §4.1, steps 8a and 8b). Callers do not change: the facade
 * returns the domain {@link SimulationStatus} the RPC path returned, rebuilt by the shared mappers
 * ({@code vcell-api-mapping}).
 *
 * <p><b>Always v2, never a fallback</b> (the lead architect's decision of 2026-12-02). The facade does not read
 * {@code GET /api/v2/capabilities} and has no developer override: every call with a v2 endpoint goes over v2, and a
 * v2 failure (no answer, a timeout, a 5xx, a 401 or any other problem) is reported as a failure, never repeated over
 * RPC. It makes no RPC call at all: a job query no v2 endpoint can answer is refused locally
 * ({@link #getSimpleJobStatus}).
 *
 * <p><b>Start and stop</b> (§4.1 point 2, §2.5): a timeout or a 5xx may have taken effect, so the error is reported
 * and the call is not repeated. Problems map to the messages RPC showed; see {@link #startSimulation} and
 * {@link #stopSimulation}.
 *
 * <p><b>Status reads</b> report every problem, except that a simulation the caller cannot see ({@code 404}) has no
 * status, as one that never ran.
 *
 * <p><b>Polling while v2 events do not arrive</b> (§4.2's loop for a client without events). A v2 start answers with
 * a request, not a run (§2.1 #1), and stops are carried out by sched in its next pass. So the facade follows each
 * simulation it starts or stops, and each active one it reads, every {@value #POLL_INTERVAL_MILLIS} ms on its own
 * thread: a pending start through its request (#12) to its run id, then that run through the run status (#4) until
 * it ends. Each change goes to the {@link PolledSimulationStatusListener} (the job manager), which caches it and
 * notifies the windows as a status event does. A followed simulation is dropped when it ends. On {@code 404} or
 * {@code 403} it is shown as {@link SimulationStatus#newStatusUnavailable status unavailable} and dropped. After
 * {@value #MAX_CONSECUTIVE_FAILURES} failed polls in a row (a vcell-rest outage, say) it is shown as status
 * unavailable, never left as "running", and is still followed, every {@value #RETRY_INTERVAL_MILLIS} ms, until v2
 * answers again; then it is polled as before and its real status replaces the unavailable one. A status read that
 * fails is followed the same way, so the status the windows show as unavailable is read again over v2.
 * {@link #close()} stops all of it when the connection is replaced. Every recovery is a v2 read; nothing is read over
 * RPC.
 *
 * <p><b>While v2 job events arrive</b> (step 8b, {@link #isEventsDelivered}: a {@code simulation-job} event was received
 * in the last {@value #JOB_EVENTS_FRESH_MILLIS} ms by the monotonic clock), they carry every job change, so the facade
 * follows only what events cannot show: a start's request (#12), which has no job rows while it is pending and none at
 * all if sched rejects it, until its run is visible (one status read). Every other active run it would follow, or
 * followed before, is left to events: kept aside, not polled. A poll of the log that succeeds without job events proves
 * nothing (sched may not be writing them: its kill switch, or a sched without the writer), so only received job events
 * count. When none has arrived for that long, or the feed fails ({@link #eventsStopped}), the runs left to events are
 * followed by polling again. Freshness is also kept per simulation: a run left to events that has had no job event of
 * its own for {@value #SILENT_RUN_MILLIS} ms (its terminal event lost, say, while other runs' events keep the feed
 * fresh) gets one v2 status read, and is followed by polling until that read succeeds.
 *
 * <p><b>Job queries</b> (#7, step 8b): {@link #getSimpleJobStatus} reads the caller's own jobs over v2; a query no
 * v2 endpoint can answer (another user's jobs, a compute host ...), or one with no signed-in caller, is refused
 * locally, never sent over RPC (plan §5.1.1, G12, 2026-12-10).
 */
public class SimulationControllerV2Facade implements SimulationController {

    private static final Logger lg = LogManager.getLogger(SimulationControllerV2Facade.class);

    /**
     * Milliseconds between polls of a followed simulation. The design gives no interval for the desktop; this is the
     * one pyvcell polls run status at (§1.4), and sched carries a request out within its 5 s dispatch pass (§4.3).
     */
    public static final long POLL_INTERVAL_MILLIS = 5000;

    /**
     * Failed polls in a row after which a simulation is shown as status unavailable and polled only every
     * {@value #RETRY_INTERVAL_MILLIS} ms (one minute of failures at the default interval).
     */
    public static final int MAX_CONSECUTIVE_FAILURES = 12;

    /** Milliseconds between the polls of a simulation whose polls kept failing, until v2 answers again. */
    public static final long RETRY_INTERVAL_MILLIS = 60_000;

    /**
     * Failed polls in a row after which a simulation is no longer followed (about an hour at the retry interval): a
     * status this client can never read, or a server down that long. It stays shown as unavailable, which is not
     * cached, so the next look at it reads it again.
     */
    public static final int MAX_RETRYING_FAILURES = MAX_CONSECUTIVE_FAILURES + 60;

    /**
     * Milliseconds a run left to events may go without a job event of its own before it gets one v2 status read: ten
     * times sched's 30 s progress-event interval (§3.2), so only a run whose events stopped is read.
     */
    public static final long SILENT_RUN_MILLIS = 300_000;

    /** The largest page the jobs dialog's query asks #7 for (the endpoint's maximum). */
    static final int JOB_PAGE_LIMIT = 500;

    private final SimulationRunsClient v2;
    private final Supplier<User> caller;
    private final long pollIntervalMillis;
    private volatile PolledSimulationStatusListener listener = null;
    private final Map<KeyValue, Watch> watched = new ConcurrentHashMap<>();
    private final Object pollerLock = new Object();
    private ScheduledExecutorService scheduler = null;
    private ScheduledFuture<?> pollTask = null;
    private volatile boolean closed = false;
    /**
     * How long after the last {@code simulation-job} event the facade still counts on events: three times sched's
     * 30 s progress-event interval (§3.2), so a running job's progress keeps it fresh.
     */
    public static final long JOB_EVENTS_FRESH_MILLIS = 90_000;
    /** When the last job event arrived, by {@link #nanoClock} (monotonic); null when none counts. */
    private volatile Long lastJobEventNanos = null;
    private volatile LongSupplier nanoClock = System::nanoTime;
    /**
     * Runs not followed, or no longer followed, because job events carried them; followed again by polling when the
     * events go stale ({@link #resumeDroppedWatches}).
     */
    private final Map<KeyValue, Watch> leftToEvents = new ConcurrentHashMap<>();
    private final AtomicBoolean pollFailureLogged = new AtomicBoolean(false);
    private final AtomicBoolean unreadableLogged = new AtomicBoolean(false);
    private final AtomicBoolean jobRowSkippedLogged = new AtomicBoolean(false);

    /**
     * @param rpc                the RPC controller; no longer called (since G12, 2026-12-10, a job query no v2
     *                           endpoint can answer is refused locally). Kept so the wiring does not change
     * @param v2                 the v2 calls (with their timeouts, {@link SimulationRunsClient#of})
     * @param caller             the signed-in user, who owns the jobs #7 answers; null (or a null user): no caller
     *                           for #7, so job queries are refused (sign in first)
     * @param pollIntervalMillis the poll interval; {@code <= 0} to poll only through {@link #pollOnce()} (tests)
     */
    public SimulationControllerV2Facade(SimulationController rpc, SimulationRunsClient v2, Supplier<User> caller,
                                        long pollIntervalMillis) {
        this.v2 = v2;
        this.caller = caller == null ? () -> null : caller;
        this.pollIntervalMillis = pollIntervalMillis;
    }

    /** As the four-argument constructor, without a caller: job queries are refused (tests). */
    public SimulationControllerV2Facade(SimulationController rpc, SimulationRunsClient v2, long pollIntervalMillis) {
        this(rpc, v2, null, pollIntervalMillis);
    }

    /** Production wiring: polls every 5 s. */
    public SimulationControllerV2Facade(SimulationController rpc, SimulationRunsClient v2, Supplier<User> caller) {
        this(rpc, v2, caller, POLL_INTERVAL_MILLIS);
    }

    /** The v2 calls of this connection (the desktop's event feed reads #9 and #10 through them). */
    public SimulationRunsClient v2Client() {
        return v2;
    }

    /** The event poll received {@code simulation-job} events from the v2 log just now (step 8b). */
    public void jobEventsReceived() {
        jobEventsReceived(List.of());
    }

    /**
     * The event poll received {@code simulation-job} events from the v2 log just now, for these simulations (the keys
     * their statuses are cached under): the feed is fresh, and so is each of these simulations
     * ({@link #SILENT_RUN_MILLIS}).
     */
    public void jobEventsReceived(Collection<KeyValue> simulationKeys) {
        long now = nanoClock.getAsLong();
        lastJobEventNanos = now;
        for (KeyValue key : simulationKeys) {
            Watch left = leftToEvents.get(key);
            if (left != null) {
                left.lastHeardNanos = now;
            }
            Watch followed = watched.get(key);
            if (followed != null) {
                followed.lastHeardNanos = now;
            }
        }
    }

    /** The v2 event log could not be read: polling resumes at once, for the runs left to events too. */
    public void eventsStopped() {
        lastJobEventNanos = null;
        resumeDroppedWatches();
    }

    /**
     * Whether v2 job events reach the desktop now: one arrived in the last {@value #JOB_EVENTS_FRESH_MILLIS} ms, by the
     * monotonic clock. While true, the facade does not follow runs by polling, except a start until its run is visible;
     * when it turns false, the runs left to events are followed by polling again (at the next poll).
     */
    public boolean isEventsDelivered() {
        Long last = lastJobEventNanos;
        return last != null && nanoClock.getAsLong() - last <= TimeUnit.MILLISECONDS.toNanos(JOB_EVENTS_FRESH_MILLIS);
    }

    /** Tests: the monotonic clock (nanoseconds) that dates received job events. */
    void setNanoClock(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /** The runs left to events now, by the key their status is cached under (tests). */
    Map<KeyValue, Watch> leftToEvents() {
        return leftToEvents;
    }

    /**
     * Job events stopped arriving (or the log failed): follow by polling again every run left to events while they
     * arrived. The first poll reads each one's status; one that ended meanwhile is shown and dropped then.
     */
    private void resumeDroppedWatches() {
        if (leftToEvents.isEmpty() || closed) {
            return;
        }
        List<Watch> resumed = new ArrayList<>(leftToEvents.values());
        for (Watch watch : resumed) {
            leftToEvents.remove(watch.deliverKey, watch);
            watch.consecutiveFailures = 0;
            watched.putIfAbsent(watch.deliverKey, watch);
        }
        lg.info("run control: no recent job events; following " + resumed.size() + " simulation(s) by polling again");
        startPolling();
    }

    /** Leaves a run to events while they arrive, to be followed again if they stop. */
    private void leaveToEvents(Watch watch) {
        watched.remove(watch.deliverKey, watch);
        watch.lastHeardNanos = nanoClock.getAsLong();
        // a watch still showing "unavailable" forgets it, so a later outage is shown as unavailable again (it is read
        // before a handover, so this is a second defence); otherwise what the last poll showed is kept, so a quiet
        // run's silence read (SILENT_RUN_MILLIS) delivers nothing, and the windows reload nothing, unless it changed
        if (UNAVAILABLE_SIGNATURE.equals(watch.lastSignature)) {
            watch.lastSignature = LEFT_TO_EVENTS_SIGNATURE;
            watch.lastJobSignatures = new HashMap<>();
            watch.lastFailed = false;
        }
        watch.retrying = false;
        leftToEvents.put(watch.deliverKey, watch);
        startPolling();   // the poll notices when events go stale
    }

    /**
     * Each run left to events that has had no job event of its own for {@link #SILENT_RUN_MILLIS} is followed by
     * polling again until one v2 status read succeeds: its own events may have stopped (a lost terminal event) while
     * other runs' events keep the feed fresh.
     */
    private void readSilentRuns() {
        long now = nanoClock.getAsLong();
        long silent = TimeUnit.MILLISECONDS.toNanos(SILENT_RUN_MILLIS);
        for (Watch watch : new ArrayList<>(leftToEvents.values())) {
            if (now - watch.lastHeardNanos > silent && leftToEvents.remove(watch.deliverKey, watch)) {
                watch.mustRead = true;
                watch.consecutiveFailures = 0;
                watched.putIfAbsent(watch.deliverKey, watch);
                lg.info("run control: no job event for simulation " + watch.queryKey + " in " + SILENT_RUN_MILLIS / 1000
                        + " s; reading its status over v2");
            }
        }
    }

    /** Where polled statuses go (the job manager). */
    public void setPolledStatusListener(PolledSimulationStatusListener listener) {
        this.listener = listener;
    }

    /**
     * Stops following simulations: cancels the poll, ends its thread and forgets every followed simulation. Called
     * when the connection this facade belongs to is replaced or dropped (reconnect, logout, another user's login).
     * The facade still answers calls afterwards, but follows nothing.
     */
    public void close() {
        closed = true;
        synchronized (pollerLock) {
            if (pollTask != null) {
                pollTask.cancel(false);
                pollTask = null;
            }
            if (scheduler != null) {
                scheduler.shutdownNow();
                scheduler = null;
            }
        }
        watched.clear();
        leftToEvents.clear();
    }

    /** True once {@link #close()} ran. */
    public boolean isClosed() {
        return closed;
    }

    // ------------------------------------------------------------------ start

    /**
     * Starts a run of the simulation the caller names. The desktop has already saved a child simulation as
     * independent ({@code ClientRequestManager}: {@code clearVersion}, {@code independentSims}), so the key is the
     * simulation's own, and v2 records the start on it (§2.9). The server counts the jobs from the stored
     * simulation (P5-2); {@code numSimulationJobs} is used only for the statuses shown here.
     *
     * <p>Answers a "start requested" status at once; the run follows by polling. Refusals look as they do over RPC:
     * <ul>
     *   <li>{@code 409 simulation-running}: an exception, "Can't start, simulation[..] is running already";</li>
     *   <li>{@code 409 too-many-jobs}, {@code 404}, and a request that sched rejects: a failed status with RPC's
     *       message ("Too many simulations (n) for parameter scan.", "Can't start, simulation [..] doesn't exist"),
     *       which the windows also report as a failure;</li>
     *   <li>a transport failure, timeout or 5xx: an exception ("Start simulation '..' failed"); never repeated;</li>
     *   <li>other problems ({@code 401}, {@code 403}, {@code 400}): an exception with the problem's text, or the HTTP
     *       status when the answer has no problem body.</li>
     * </ul>
     */
    @Override
    public SimulationStatus startSimulation(VCSimulationIdentifier vcSimID, int numSimulationJobs) throws DataAccessException, RemoteProxyException {
        KeyValue key = vcSimID.getSimulationKey();
        SimulationRunRequest request;
        try {
            request = v2.startSimulationRun(key.toString());
        } catch (ApiException e) {
            Problem problem = problemOf(e);
            if (isAmbiguous(e)) {
                throw new DataAccessException("Start simulation '" + vcSimID + "' failed\n" + problemText(e, problem), e);
            }
            switch (typeOf(problem)) {
                case SIMULATION_RUNNING:
                    throw new DataAccessException(runningAlreadyMessage(vcSimID, problem), e);
                case TOO_MANY_JOBS:
                case NOT_FOUND:
                    return startFailed(vcSimID, numSimulationJobs, startRefusedMessage(vcSimID, numSimulationJobs, problem));
                default:
                    throw new DataAccessException(problemText(e, problem), e);
            }
        }
        Watch watch = new Watch(key, key, numSimulationJobs, START_REQUESTED_SIGNATURE);
        watch.requestId = request.requestId();
        follow(watch);
        return SimulationStatus.newStartRequest(numSimulationJobs);
    }

    /** RPC's text for a start refused because a run is active ({@code SimulationStateMachine}). */
    static String runningAlreadyMessage(VCSimulationIdentifier vcSimID, Problem problem) {
        return "Can't start, simulation[" + vcSimID + "] is running already"
                + (problem != null && problem.detail() != null ? " (" + problem.detail() + ")" : "");
    }

    /** RPC's text for the starts it reports as a failed status ({@code SimulationDispatcherEngine.onStartRequest}). */
    static String startRefusedMessage(VCSimulationIdentifier vcSimID, int numSimulationJobs, Problem problem) {
        return switch (typeOf(problem)) {
            case TOO_MANY_JOBS -> "Too many simulations (" + numSimulationJobs + ") for parameter scan.";
            case NOT_FOUND -> "Can't start, simulation [" + vcSimID + "] doesn't exist";
            case SIMULATION_RUNNING -> runningAlreadyMessage(vcSimID, problem);
            default -> "Failed to dispatch simulation: "
                    + (problem == null ? "the request was rejected" : ProblemMapper.toDomainException(problem).getMessage());
        };
    }

    private SimulationStatus startFailed(VCSimulationIdentifier vcSimID, int numSimulationJobs, String message) {
        SimulationStatus failed = SimulationStatus.newStartRequestFailure(message, numSimulationJobs);
        deliver(vcSimID.getSimulationKey(), failed, false, true, 0);
        return failed;
    }

    // ------------------------------------------------------------------ stop

    /**
     * Stops the simulation's latest run: reads its run status (#4) for the run id, then stops that run (#3). The
     * server stops the run its status shows, the parent's for a never-started child (§2.9). Answers the run, as
     * "stopping..." while sched has not yet carried the stop out; polling then shows it stopped. A simulation that
     * never ran has nothing to stop: null, as RPC answers. Refusals: {@code 403}: RPC's "You are not authorized to
     * stop this simulation!"; {@code 404}: "Can't stop, simulation [..] doesn't exist"; a transport failure, timeout
     * or 5xx: "Stop simulation '..' failed" (never repeated); others: the problem's text, or the HTTP status.
     */
    @Override
    public SimulationStatus stopSimulation(VCSimulationIdentifier vcSimID) throws DataAccessException, RemoteProxyException {
        KeyValue key = vcSimID.getSimulationKey();
        SimulationRun run;
        try {
            SimulationRunStatus runStatus = v2.getSimulationRunStatus(key.toString());
            if (runStatus == null || runStatus.latestRun() == null) {
                return null;
            }
            run = v2.stopSimulationRun(key.toString(), runStatus.latestRun().runId());
        } catch (ApiException e) {
            throw stopRefused(vcSimID, e);
        }
        Mapped mapped = map(new SimulationRunStatus(run.simulationId(), run.dataSimulationId(), run.state(), null,
                run.hasData(), run));
        if (!mapped.readable()) {
            follow(new Watch(key, key, run.jobCount(), UNREADABLE_SIGNATURE));
            return SimulationStatus.newUnknown(run.jobCount());
        }
        SimulationStatus status = mapped.status();
        if (status != null && status.isActive()) {
            Watch watch = new Watch(key, key, run.jobCount(), signature(status));
            watch.lastStatus = status;
            follow(watch);
            if (run.stopRequested()) {
                return SimulationStatus.newStopRequest(status);
            }
        }
        return status;
    }

    static DataAccessException stopRefused(VCSimulationIdentifier vcSimID, ApiException e) {
        Problem problem = problemOf(e);
        if (isAmbiguous(e)) {
            return new DataAccessException("Stop simulation '" + vcSimID + "' failed\n" + problemText(e, problem), e);
        }
        return switch (typeOf(problem)) {
            case FORBIDDEN -> new DataAccessException("You are not authorized to stop this simulation!", e);
            case NOT_FOUND -> new ObjectNotFoundException("Can't stop, simulation [" + vcSimID + "] doesn't exist", e);
            default -> new DataAccessException(problemText(e, problem), e);
        };
    }

    // ------------------------------------------------------------------ status

    /**
     * The simulation's status from #4, as the server resolves it ({@code dataSimulationId}, §2.9): the caller's key
     * is asked as is, never resolved to a parent here. Null if it never ran, if the caller cannot see it (404), or if
     * it holds a job state this client does not know (then it is followed until it can be read). Any other failure, a
     * transport failure, timeout, 5xx or 401 included, is reported.
     */
    @Override
    public SimulationStatus getSimulationStatus(KeyValue simulationKey) throws DataAccessException, RemoteProxyException {
        SimulationRunStatus runStatus;
        try {
            runStatus = v2.getSimulationRunStatus(simulationKey.toString());
        } catch (ApiException e) {
            if (typeOf(problemOf(e)) == ProblemType.NOT_FOUND) {
                return null;
            }
            followFailedRead(simulationKey, isAmbiguous(e));
            throw statusRefused(e);
        } catch (RuntimeException e) {
            // the request was never answered (a token refresh that failed on the way, from the client's request
            // interceptor, which runs outside the generated client's ApiException handling): as no answer
            followFailedRead(simulationKey, true);
            throw new DataAccessException("Reading the status of simulation " + simulationKey + " failed: "
                    + describe(e), new UnansweredException(e));
        }
        return followRead(dataKey(runStatus, simulationKey), simulationKey, runStatus);
    }

    /**
     * One #4 read per key, in order; an entry is null for a simulation that never ran or cannot be seen. A key whose
     * read fails does not stop the others: its entry is {@link SimulationStatus#newStatusUnavailable status
     * unavailable} (identified by its key), and it is followed until v2 answers.
     */
    @Override
    public SimulationStatus[] getSimulationStatus(KeyValue[] simKeys) throws DataAccessException, RemoteProxyException {
        SimulationStatus[] statuses = new SimulationStatus[simKeys.length];
        String unanswered = null;
        for (int i = 0; i < simKeys.length; i++) {
            if (unanswered != null) {
                // the server did not answer for an earlier key (no answer, a timeout, a 5xx): the rest are not asked
                // now, which would cost a timeout each against a struggling server; they are followed at the back-off
                statuses[i] = SimulationStatus.newStatusUnavailable(simKeys[i], null, unanswered);
                followFailedRead(simKeys[i], true);
                continue;
            }
            try {
                statuses[i] = getSimulationStatus(simKeys[i]);
            } catch (DataAccessException e) {
                statuses[i] = SimulationStatus.newStatusUnavailable(simKeys[i], null, e.getMessage());
                if (e.getCause() instanceof UnansweredException
                        || e.getCause() instanceof ApiException ae && isAmbiguous(ae)) {
                    unanswered = "not read: the server did not answer for another simulation (" + e.getMessage() + ")";
                }
            }
        }
        return statuses;
    }

    /**
     * A status read failed (no answer, a server error, a refused sign-in): follow the simulation, so that once v2
     * answers its status is delivered, replacing the "status unavailable" the windows show meanwhile.
     */
    private void followFailedRead(KeyValue key, boolean serverDidNotAnswer) {
        if (closed || watched.containsKey(key)) {
            return;
        }
        Watch watch = new Watch(key, key, 0, UNAVAILABLE_SIGNATURE);
        watch.mustRead = true;
        watch.consecutiveFailures = 1;
        if (serverDidNotAnswer) {
            // the server is struggling: asked again at the shared back-off, not every few seconds per simulation
            watch.retrying = true;
            watch.nextPollNanos = nanoClock.getAsLong() + TimeUnit.MILLISECONDS.toNanos(RETRY_INTERVAL_MILLIS);
        }
        follow(watch);
    }

    @Override
    public List<DocumentSimulationStatus> getBioModelSimulationStatuses(KeyValue bioModelKey) throws DataAccessException {
        return documentStatuses(true, bioModelKey);
    }

    @Override
    public List<DocumentSimulationStatus> getMathModelSimulationStatuses(KeyValue mathModelKey) throws DataAccessException {
        return documentStatuses(false, mathModelKey);
    }

    /**
     * #5/#6: every linked simulation's status with the key the server answered for ({@code dataSimulationId}). A
     * failed read is reported (the document's preload then reads the statuses by key, #4, over v2 as well).
     */
    private List<DocumentSimulationStatus> documentStatuses(boolean bioModel, KeyValue documentKey) throws DataAccessException {
        SimulationRunStatuses view;
        try {
            view = bioModel ? v2.listBioModelSimulationRunStatuses(documentKey.toString())
                    : v2.listMathModelSimulationRunStatuses(documentKey.toString());
        } catch (ApiException e) {
            throw statusRefused(e);
        }
        List<DocumentSimulationStatus> statuses = new ArrayList<>();
        if (view == null || view.statuses() == null) {
            return statuses;
        }
        for (SimulationRunStatus runStatus : view.statuses()) {
            KeyValue linked = new KeyValue(runStatus.simulationId());
            KeyValue data = dataKey(runStatus, linked);
            statuses.add(new DocumentSimulationStatus(linked, data, followRead(data, linked, runStatus)));
        }
        return statuses;
    }

    /**
     * The jobs dialog's query: the caller's own jobs from #7 (step 8b). #7 answers only the caller's jobs and filters
     * by state, submit time, simulation and data, so a query that names another user, a site, a compute host, a job
     * or task id, start or end times, or a start row other than the first has no v2 endpoint that answers it, and is
     * refused locally, as is a query without a caller (not signed in); neither is sent over RPC (plan §5.1.1, G12). The
     * jobs dialog builds only queries #7 answers. That refusal follows from the query, before any call. Pages (newest first) are read until {@code maxRows} rows or the last page. Every failure,
     * a transport failure, 5xx or {@code 401} included, is reported, never repeated over RPC. A row with a job state
     * this client does not know is left out.
     */
    @Override
    public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec spec) throws DataAccessException, RemoteProxyException {
        User owner = caller.get();
        if (owner == null) {
            throw new DataAccessException(SIGN_IN_TO_VIEW_JOBS);
        }
        if (!expressibleOnV2(spec, owner)) {
            throw new DataAccessException("This job query is not supported: VCell lists only your own simulation jobs, "
                    + "by job state and submit time");
        }
        try {
            return listMyJobs(spec, owner);
        } catch (ApiException e) {
            throw statusRefused(e);
        }
    }

    /** What a job query without a signed-in user answers (the jobs dialog needs sign-in; G12). */
    public static final String SIGN_IN_TO_VIEW_JOBS = "Sign in to VCell to view your simulation jobs.";

    /** True when #7 can answer this query exactly (see {@link #getSimpleJobStatus}). */
    static boolean expressibleOnV2(SimpleJobStatusQuerySpec spec, User owner) {
        return spec != null
                && (spec.userid == null || spec.userid.equals(owner.getName()))
                && spec.serverId == null && spec.computeHost == null && spec.jobId == null && spec.taskId == null
                && spec.startLowMS == null && spec.startHighMS == null && spec.endLowMS == null && spec.endHighMS == null
                && spec.startRow <= 1 && spec.maxRows > 0;
    }

    /** The states the query asks for; null for all of them (all checked, or none: RPC adds no condition then). */
    static List<JobState> statesOf(SimpleJobStatusQuerySpec spec) {
        List<JobState> states = new ArrayList<>();
        if (spec.waiting) states.add(JobState.WAITING);
        if (spec.queued) states.add(JobState.QUEUED);
        if (spec.dispatched) states.add(JobState.DISPATCHED);
        if (spec.running) states.add(JobState.RUNNING);
        if (spec.completed) states.add(JobState.COMPLETED);
        if (spec.stopped) states.add(JobState.STOPPED);
        if (spec.failed) states.add(JobState.FAILED);
        return states.isEmpty() || states.size() == 7 ? null : states;
    }

    private static OffsetDateTime timeOf(Long epochMillis) {
        return epochMillis == null ? null : OffsetDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault());
    }

    private SimpleJobStatus[] listMyJobs(SimpleJobStatusQuerySpec spec, User owner) throws ApiException {
        List<JobState> states = statesOf(spec);
        OffsetDateTime from = timeOf(spec.submitLowMS);
        OffsetDateTime to = timeOf(spec.submitHighMS);
        String simulationId = spec.simId == null ? null : spec.simId.toString();
        List<SimpleJobStatus> rows = new ArrayList<>();
        String cursor = null;
        boolean restarted = false;
        while (true) {
            int limit = Math.min(JOB_PAGE_LIMIT, spec.maxRows - rows.size());
            SimulationJobPage page;
            try {
                page = v2.listMySimulationJobs(cursor, spec.hasData, limit, simulationId, states, from, to);
            } catch (ApiException e) {
                if (cursor == null || restarted || !isInvalidCursor(e)) {
                    throw e;
                }
                // the cursor of the last page does not open here (another replica's key, a server restarted with a
                // new one): read the list again from its first page, once (review round 8, fix 3)
                lg.warn("jobs: the server refused the paging cursor (invalid-cursor); reading the list again from the first page");
                restarted = true;
                rows.clear();
                cursor = null;
                continue;
            }
            if (page == null) {
                break;
            }
            for (SimulationJobSummary item : page.items() == null ? List.<SimulationJobSummary>of() : page.items()) {
                if (rows.size() >= spec.maxRows) {
                    break;
                }
                try {
                    rows.add(SimulationJobSummaryMapper.toDomain(item, owner));
                } catch (RuntimeException e) {
                    // a job state this client does not know (a newer server's), or a row it cannot read
                    if (jobRowSkippedLogged.compareAndSet(false, true)) {
                        lg.warn("jobs: leaving out a job this client cannot read (" + e.getMessage() + ")");
                    }
                }
            }
            cursor = page.nextCursor();
            if (cursor == null || rows.size() >= spec.maxRows) {
                break;
            }
        }
        return rows.toArray(new SimpleJobStatus[0]);
    }

    /** The status a read answers; an active or unreadable one is followed. */
    private SimulationStatus followRead(KeyValue deliverKey, KeyValue queryKey, SimulationRunStatus runStatus) {
        Mapped mapped = map(runStatus);
        if (!mapped.readable()) {
            if (!watched.containsKey(deliverKey)) {
                follow(new Watch(deliverKey, queryKey, 0, UNREADABLE_SIGNATURE));
            }
            return null;
        }
        SimulationStatus status = mapped.status();
        if (status != null && status.isActive() && !watched.containsKey(deliverKey)) {
            Watch w = new Watch(deliverKey, queryKey, 0, signature(status));
            w.lastJobSignatures = jobSignatures(status);
            w.lastStatus = status;
            follow(w);
        }
        return status;
    }

    private static DataAccessException statusRefused(ApiException e) {
        return new DataAccessException(problemText(e, problemOf(e)), e);
    }

    private static KeyValue dataKey(SimulationRunStatus runStatus, KeyValue named) {
        return runStatus == null || runStatus.dataSimulationId() == null ? named : new KeyValue(runStatus.dataSimulationId());
    }

    /** A wire status mapped to the domain, or not readable (a job state this client does not know). */
    record Mapped(SimulationStatus status, boolean readable) {
    }

    private Mapped map(SimulationRunStatus runStatus) {
        try {
            return new Mapped(SimulationStatusMapper.toDomain(runStatus), true);
        } catch (RuntimeException e) {
            // a job state this client does not know (UNKNOWN) or a malformed record: not terminal, keep following
            if (unreadableLogged.compareAndSet(false, true)) {
                lg.warn("run control: a simulation status this client cannot read (" + e.getMessage() + "); following it");
            }
            return new Mapped(null, false);
        }
    }

    // ------------------------------------------------------------------ polling

    /** A simulation followed by polling. */
    static final class Watch {
        /** The key the status is cached and announced under. */
        final KeyValue deliverKey;
        /** The key #4 and #12 are asked with. */
        final KeyValue queryKey;
        final int jobCount;
        volatile String requestId;
        volatile Integer minRunId;
        volatile String lastSignature;
        volatile Map<Integer, String> lastJobSignatures = new HashMap<>();
        volatile boolean lastFailed;
        volatile int consecutiveFailures;
        /** The last status delivered or read: the "last known" an unavailable status shows. */
        volatile SimulationStatus lastStatus;
        /** True while its polls keep failing: it is shown as unavailable and polled every RETRY_INTERVAL_MILLIS. */
        volatile boolean retrying;
        /** Not polled before this time (monotonic clock), while retrying. */
        volatile long nextPollNanos;
        /** When it last had a job event of its own, or was left to events (monotonic clock). */
        volatile long lastHeardNanos;
        /** Polled until one v2 status read succeeds, even while job events arrive (a silent run, a failed read). */
        volatile boolean mustRead;

        Watch(KeyValue deliverKey, KeyValue queryKey, int jobCount, String lastSignature) {
            this.deliverKey = deliverKey;
            this.queryKey = queryKey;
            this.jobCount = jobCount;
            this.lastSignature = lastSignature;
        }
    }

    private static final String START_REQUESTED_SIGNATURE = "start-requested";
    private static final String UNREADABLE_SIGNATURE = "unreadable";
    private static final String UNAVAILABLE_SIGNATURE = "unavailable";
    private static final String LEFT_TO_EVENTS_SIGNATURE = "left-to-events";

    /** The simulations followed now, by the key their status is cached under (tests). */
    Map<KeyValue, Watch> watched() {
        return watched;
    }

    private void follow(Watch watch) {
        if (closed) {
            return;
        }
        if (isEventsDelivered() && watch.requestId == null && !watch.mustRead) {
            leaveToEvents(watch);   // v2 events carry this run's changes while they arrive
            return;
        }
        leftToEvents.remove(watch.deliverKey);
        watched.put(watch.deliverKey, watch);
        startPolling();
    }

    /** Starts the poll thread if it is not running (not in tests, which poll through {@link #pollOnce()}). */
    private void startPolling() {
        if (pollIntervalMillis <= 0) {
            return;
        }
        synchronized (pollerLock) {
            if (closed || scheduler != null) {
                return;
            }
            // its own thread, so a slow poll never delays v0 event polling or the reconnect countdown on the shared
            // VCellExecutorService
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "vcell-v2-run-status-poll");
                t.setDaemon(true);
                return t;
            });
            pollTask = scheduler.scheduleWithFixedDelay(this::pollOnce, pollIntervalMillis, pollIntervalMillis,
                    TimeUnit.MILLISECONDS);
        }
    }

    /**
     * One poll of every followed simulation. Nothing escapes it, not even an {@link Error}: an exception would end the
     * scheduled poll for the rest of the session.
     */
    public void pollOnce() {
        try {
            if (!isEventsDelivered()) {
                resumeDroppedWatches();
            } else {
                readSilentRuns();
            }
            long now = nanoClock.getAsLong();
            for (Watch watch : watched.values()) {
                if (closed) {
                    return;
                }
                if (watch.retrying && now - watch.nextPollNanos < 0) {
                    continue;   // its polls keep failing: asked again every RETRY_INTERVAL_MILLIS
                }
                try {
                    poll(watch);
                } catch (Throwable t) {
                    pollFailed(watch, t);
                }
            }
        } catch (Throwable t) {
            lg.error("run control: polling failed", t);
        }
    }

    private void pollFailed(Watch watch, Throwable t) {
        if (t instanceof ApiException e && (e.getCode() == 404 || e.getCode() == 403)) {
            // the simulation is gone or no longer readable: asking again will not change that. Its last status may
            // be "running", so it is shown as unavailable, not left as it was
            watched.remove(watch.deliverKey, watch);
            showUnavailable(watch, "HTTP " + e.getCode() + ": " + (e.getCode() == 404 ? "not found" : "not allowed"));
            lg.info("run control: no longer following simulation " + watch.queryKey + " (HTTP " + e.getCode() + ")");
            return;
        }
        countFailure(watch, t);
    }

    /** Tells the windows the simulation's status is unavailable, keeping its last known status in the details. */
    private void showUnavailable(Watch watch, String reason) {
        if (UNAVAILABLE_SIGNATURE.equals(watch.lastSignature)) {
            return;   // shown already
        }
        watch.lastSignature = UNAVAILABLE_SIGNATURE;
        watch.lastJobSignatures = new HashMap<>();
        watch.lastFailed = false;
        deliver(watch.deliverKey, SimulationStatus.newStatusUnavailable(watch.deliverKey, watch.lastStatus, reason), false, false, 0);
    }

    /** A poll of the watch succeeded: it is polled at the usual interval again. */
    private void answered(Watch watch) {
        watch.consecutiveFailures = 0;
        if (watch.retrying) {
            watch.retrying = false;
            lg.info("run control: simulation " + watch.queryKey + " can be read again; polling it as before");
        }
    }

    private void countFailure(Watch watch, Throwable t) {
        int failures = ++watch.consecutiveFailures;
        if (watch.retrying || failures >= MAX_CONSECUTIVE_FAILURES) {
            // never silently "running": shown as unavailable, and asked again at a slower pace until v2 answers. A
            // watch already at that pace stays there after each failure (a failed read starts there)
            if (failures >= MAX_RETRYING_FAILURES) {
                watched.remove(watch.deliverKey, watch);
                showUnavailable(watch, t == null ? "a status this client cannot read" : describe(t));
                lg.warn("run control: no longer following simulation " + watch.queryKey + " after " + failures
                        + " failed polls; it shows as unavailable and is read again when next looked at", t);
                return;
            }
            watch.nextPollNanos = nanoClock.getAsLong() + TimeUnit.MILLISECONDS.toNanos(RETRY_INTERVAL_MILLIS);
            watch.mustRead = true;   // shown unavailable: read once before it is left to events again
            if (!watch.retrying) {
                watch.retrying = true;
                lg.warn("run control: simulation " + watch.queryKey + " could not be read " + failures + " times in a row;"
                        + " showing its status as unavailable and asking again every " + RETRY_INTERVAL_MILLIS / 1000 + " s", t);
            }
            showUnavailable(watch, t == null ? "a status this client cannot read" : describe(t));
        } else if (pollFailureLogged.compareAndSet(false, true)) {
            lg.warn("run control: polling simulation " + watch.queryKey + " failed; trying again", t);
        } else if (lg.isDebugEnabled()) {
            lg.debug("run control: polling simulation " + watch.queryKey + " failed", t);
        }
    }

    private void poll(Watch watch) throws ApiException {
        if (isEventsDelivered() && watch.requestId == null && watch.minRunId == null && !watch.mustRead) {
            leaveToEvents(watch);   // followed before events arrived: events carry it from now on
            return;
        }
        String requestId = watch.requestId;
        if (requestId != null) {
            SimulationRunRequest request = v2.getSimulationRunRequest(watch.queryKey.toString(), requestId);
            answered(watch);
            switch (request.state()) {
                case PENDING:
                    return;
                case ACCEPTED:
                    watch.minRunId = parseRunId(request.runId());
                    break;
                case REJECTED: {
                    watched.remove(watch.deliverKey, watch);
                    VCSimulationIdentifier id = new VCSimulationIdentifier(watch.deliverKey, null);
                    SimulationStatus failed = SimulationStatus.newStartRequestFailure(
                            startRefusedMessage(id, watch.jobCount, request.problem()), watch.jobCount);
                    deliver(watch.deliverKey, failed, false, true, 0);
                    return;
                }
                default:
                    // cancelled (a stop overtook the start) or a state this client does not know: show the status
                    break;
            }
            watch.requestId = null;
        }
        SimulationRunStatus runStatus = v2.getSimulationRunStatus(watch.queryKey.toString());
        Integer minRunId = watch.minRunId;
        if (minRunId != null) {
            Integer latest = runStatus == null || runStatus.latestRun() == null ? null : parseRunId(runStatus.latestRun().runId());
            if (latest == null || latest < minRunId) {
                answered(watch);
                return; // the started run is not visible yet: never show an earlier run's end as this start's (§4.2)
            }
        }
        Mapped mapped = map(runStatus);
        if (!mapped.readable()) {
            // not terminal as far as this client knows: keep following; after a while, shown as unavailable
            countFailure(watch, null);
            return;
        }
        answered(watch);
        watch.mustRead = false;
        SimulationStatus status = mapped.status();
        watch.lastStatus = status;
        String signature = signature(status);
        if (!signature.equals(watch.lastSignature)) {
            Map<Integer, String> jobs = jobSignatures(status);
            int changedJob = 0;
            boolean found = false;
            int failedJob = -1;
            for (int i = 0; status != null && status.getJobStatus(i) != null; i++) {
                var job = status.getJobStatus(i);
                int jobIndex = job.getJobIndex();
                if (!jobs.get(jobIndex).equals(watch.lastJobSignatures.get(jobIndex))) {
                    if (!found) {
                        changedJob = jobIndex;
                        found = true;
                    }
                    if (failedJob < 0 && job.getSchedulerStatus().isFailed()) {
                        failedJob = jobIndex;
                    }
                }
            }
            boolean failed = status != null && status.isFailed();
            boolean newFailure = failed && !watch.lastFailed;
            watch.lastSignature = signature;
            watch.lastJobSignatures = jobs;
            watch.lastFailed = failed;
            deliver(watch.deliverKey, status, status != null && status.getHasData(), newFailure,
                    newFailure && failedJob >= 0 ? failedJob : changedJob);
        }
        if (status == null || !status.isActive()) {
            watched.remove(watch.deliverKey, watch);
        } else if (isEventsDelivered()) {
            // the started run is visible now and its events carry it from here, while they arrive
            watch.requestId = null;
            watch.minRunId = null;
            leaveToEvents(watch);
        }
    }

    private void deliver(KeyValue deliverKey, SimulationStatus status, boolean newData, boolean newFailure, int jobIndex) {
        PolledSimulationStatusListener l = listener;
        if (l == null || closed) {
            return;
        }
        // a status made here (start requested or refused) has no jobs, and so no identifier
        VCSimulationIdentifier statusId = status == null || status.getJobStatus(0) == null ? null
                : status.getVCSimulationIdentifier();
        l.simulationStatusPolled(new VCSimulationIdentifier(deliverKey, statusId == null ? null : statusId.getOwner()),
                status, newData, newFailure, jobIndex);
    }

    private static Integer parseRunId(String runId) {
        try {
            return runId == null ? null : Integer.valueOf(runId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** What the desktop shows of a status: a change in it is a change to announce. */
    static String signature(SimulationStatus status) {
        if (status == null) {
            return "never-ran";
        }
        StringBuilder sb = new StringBuilder(status.getStatusString()).append('|').append(status.getHasData())
                .append('|').append(status.getDetails());
        for (String job : jobSignatures(status).values()) {
            sb.append('|').append(job);
        }
        return sb.toString();
    }

    private static Map<Integer, String> jobSignatures(SimulationStatus status) {
        Map<Integer, String> jobs = new LinkedHashMap<>();
        for (int i = 0; status != null && status.getJobStatus(i) != null; i++) {
            var job = status.getJobStatus(i);
            jobs.put(job.getJobIndex(), job.getSchedulerStatus().getDescription() + "/" + job.getTaskID() + "/" + job.hasData()
                    + "/" + status.getProgressAt(job.getJobIndex()) + "/" + job.getSimulationMessage().getDisplayMessage());
        }
        return jobs;
    }

    // ------------------------------------------------------------------ problems

    /** A request that was never answered (it failed before it was sent, or on the way): treated as no answer. */
    static final class UnansweredException extends RuntimeException {
        UnansweredException(RuntimeException cause) {
            super(cause.getMessage(), cause);
        }
    }

    /** What went wrong, for an unavailable status's details. */
    private static String describe(Throwable t) {
        if (t instanceof ApiException e) {
            return problemText(e, problemOf(e));
        }
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
    }

    /** A transport failure, a timeout or a server error: the call may or may not have taken effect. */
    private static boolean isAmbiguous(ApiException e) {
        return e.getCode() == 0 || e.getCode() >= 500 || e.getCause() instanceof IOException;
    }

    /**
     * The text a user sees for a failed call: the problem's title, detail and request id; without an RFC 9457 body,
     * the HTTP status (or, with no answer at all, what went wrong on the way).
     */
    static String problemText(ApiException e, Problem problem) {
        if (problem != null) {
            return ProblemMapper.toDomainException(problem).getMessage();
        }
        if (e.getCode() == 0) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            return "no answer from the server (" + cause.getClass().getSimpleName()
                    + (cause.getMessage() == null ? "" : ": " + cause.getMessage()) + ")";
        }
        return "HTTP " + e.getCode();
    }

    private static ProblemType typeOf(Problem problem) {
        return problem == null ? ProblemType.UNKNOWN : ProblemType.fromType(problem.type());
    }

    /**
     * A cursor the server refuses as malformed or not its own: {@code 400} with an {@code invalid-cursor} field error
     * (the database clock stepped back, a cursor format the server no longer reads, or, for a paged list, a cursor
     * sealed under another key).
     */
    static boolean isInvalidCursor(ApiException e) {
        if (e.getCode() != 400) {
            return false;
        }
        Problem problem = problemOf(e);
        return problem != null && problem.errors() != null
                && problem.errors().stream().anyMatch(error -> FieldError.INVALID_CURSOR.equals(error.code()));
    }

    /** The RFC 9457 problem in an /api/v2 error response, or null if the body is not one. */
    static Problem problemOf(ApiException e) {
        try {
            Problem p = e.getResponseBody() == null || e.getResponseBody().isBlank() ? null
                    : new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
            return p == null || p.type() == null ? null : p;
        } catch (IOException | RuntimeException parseFailure) {
            return null;
        }
    }

}
