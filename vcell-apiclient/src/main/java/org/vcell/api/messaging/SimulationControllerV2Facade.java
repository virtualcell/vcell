package org.vcell.api.messaging;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.api.mapping.simulations.SimulationStatusMapper;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;

import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The desktop's {@link SimulationController}: run control and run status over {@code /api/v2} when the server
 * offers them, the RPC controller otherwise (docs/api-v2-run-control-design.md §4.1, step 8a). Callers do not
 * change: the facade returns the domain {@link SimulationStatus} the RPC path returns, rebuilt by the shared
 * mappers ({@code vcell-api-mapping}).
 *
 * <p><b>v2 or RPC, once per session</b> (§4.1 point 1). The first call decides, and the decision holds for this
 * connection: v2 only if {@code GET /api/v2/capabilities} lists the Phase 5 feature group {@value #FEATURE_GROUP}
 * in the {@code core} area. A server without the endpoint (an older server), one that does not list the group, or
 * no answer at all (the request failed) means RPC for the session. The system property {@value #OVERRIDE_PROPERTY}
 * overrides the check for testing: {@code v2} (or {@code true}) forces v2, {@code rpc} (or {@code false}) forces
 * RPC.
 *
 * <p><b>Start and stop never fall back per call</b> (§4.1 point 2, §2.5): a timeout or a 5xx may have taken
 * effect, so the error is reported and neither v2 nor RPC repeats the call. Problems map to the messages RPC
 * shows today; see {@link #startSimulation} and {@link #stopSimulation}.
 *
 * <p><b>Status reads may fall back per call</b> (§4.1 point 3) to RPC on a transport failure, a 5xx or a refused
 * token (401); other problems are reported, and a simulation the caller cannot see ({@code 404}) has no status, as
 * one that never ran.
 *
 * <p><b>Polling, until the desktop reads v2 events</b> (step 8b). A v2 start answers with a request, not a run
 * (§2.1 #1), and stops are carried out by sched in its next pass. So the facade follows each simulation it starts or
 * stops, and each active one it reads, every {@value #POLL_INTERVAL_SECONDS} s: a pending start through its
 * request (#12) to its run id, then that run through the run status (#4) until it ends (§4.2's loop for a client
 * without events). Each change goes to the {@link PolledSimulationStatusListener} (the job manager), which caches it
 * and notifies the windows as a status event does. v0 {@code /events} keeps running unchanged in 8a.
 */
public class SimulationControllerV2Facade implements SimulationController {

    private static final Logger lg = LogManager.getLogger(SimulationControllerV2Facade.class);

    /**
     * The Phase 5 feature group in {@code GET /api/v2/capabilities}: run control, status, jobs and events, switched
     * to together (§4.1). TODO switch to {@code Capabilities.FEATURE_SIMULATIONS_RUNS} once step 7 adds it.
     */
    public static final String FEATURE_GROUP = "simulations.runs";

    /** Developer override of the capability check: {@code v2}/{@code true} or {@code rpc}/{@code false}. */
    public static final String OVERRIDE_PROPERTY = "vcell.api.v2.runControl";

    /**
     * Seconds between polls of a followed simulation. The design gives no interval for the desktop; this is the
     * one pyvcell polls run status at (§1.4), and sched carries a request out within its 5 s dispatch pass (§4.3).
     */
    public static final long POLL_INTERVAL_SECONDS = 5;

    private final SimulationController rpc;
    private final SimulationRunsClient v2;
    private final Supplier<String> override;
    private final ScheduledExecutorService scheduler;
    private final Object decisionLock = new Object();
    private volatile Boolean useV2 = null;
    private volatile PolledSimulationStatusListener listener = null;
    private final Map<KeyValue, Watch> watched = new ConcurrentHashMap<>();
    private final AtomicBoolean pollerStarted = new AtomicBoolean(false);
    private final AtomicBoolean pollFailureLogged = new AtomicBoolean(false);
    private final AtomicBoolean statusFallbackLogged = new AtomicBoolean(false);

    /**
     * @param rpc       the RPC controller, used when this server has no v2 run control and as the per-call fallback
     *                  of status reads
     * @param v2        the v2 calls
     * @param override  the developer override's value (normally the system property), read once
     * @param scheduler runs the poll every {@value #POLL_INTERVAL_SECONDS} s; null to poll only through
     *                  {@link #pollOnce()} (tests)
     */
    public SimulationControllerV2Facade(SimulationController rpc, SimulationRunsClient v2, Supplier<String> override,
                                        ScheduledExecutorService scheduler) {
        this.rpc = rpc;
        this.v2 = v2;
        this.override = override;
        this.scheduler = scheduler;
    }

    /** Production wiring: the override is the system property {@value #OVERRIDE_PROPERTY}. */
    public SimulationControllerV2Facade(SimulationController rpc, SimulationRunsClient v2, ScheduledExecutorService scheduler) {
        this(rpc, v2, () -> System.getProperty(OVERRIDE_PROPERTY), scheduler);
    }

    /** Where polled statuses go (the job manager). */
    public void setPolledStatusListener(PolledSimulationStatusListener listener) {
        this.listener = listener;
    }

    // ------------------------------------------------------------------ the decision

    /** True if this session uses /api/v2 for run control and status; decided on the first call (§4.1 point 1). */
    public boolean usesV2() {
        Boolean decided = useV2;
        if (decided == null) {
            synchronized (decisionLock) {
                if (useV2 == null) {
                    useV2 = decide();
                }
                decided = useV2;
            }
        }
        return decided;
    }

    private boolean decide() {
        String forced = override.get();
        if (forced != null && !forced.isBlank()) {
            String f = forced.trim().toLowerCase();
            if (f.equals("v2") || f.equals("true")) {
                lg.warn("run control: /api/v2 forced by -D" + OVERRIDE_PROPERTY + "=" + forced + " (capability check skipped)");
                return true;
            }
            if (f.equals("rpc") || f.equals("false")) {
                lg.info("run control: RPC forced by -D" + OVERRIDE_PROPERTY + "=" + forced);
                return false;
            }
            lg.warn("run control: ignoring -D" + OVERRIDE_PROPERTY + "=" + forced + " (use v2 or rpc)");
        }
        try {
            Capabilities capabilities = v2.getCapabilities();
            boolean offered = capabilities != null && capabilities.servesArea(Capabilities.AREA_CORE)
                    && capabilities.offersFeatureGroup(FEATURE_GROUP);
            lg.info("run control: " + (offered ? "/api/v2" : "RPC") + " for this session (server "
                    + (capabilities == null ? "?" : capabilities.serverVersion()) + " "
                    + (offered ? "offers " : "does not offer ") + FEATURE_GROUP + ")");
            return offered;
        } catch (ApiException e) {
            // no capabilities endpoint (an older server: 404) or no answer: the older path, for the whole session
            lg.info("run control: RPC for this session (GET /api/v2/capabilities failed: "
                    + (e.getCode() == 0 ? String.valueOf(e.getCause()) : "HTTP " + e.getCode()) + ")");
            return false;
        } catch (RuntimeException e) {
            lg.warn("run control: RPC for this session (GET /api/v2/capabilities unreadable)", e);
            return false;
        }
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
     *   <li>a transport failure or 5xx: an exception ("Start simulation '..' failed"); never repeated;</li>
     *   <li>other problems ({@code 401}, {@code 403}, {@code 400}): an exception with the problem's text.</li>
     * </ul>
     */
    @Override
    public SimulationStatus startSimulation(VCSimulationIdentifier vcSimID, int numSimulationJobs) throws DataAccessException, RemoteProxyException {
        if (!usesV2()) {
            return rpc.startSimulation(vcSimID, numSimulationJobs);
        }
        KeyValue key = vcSimID.getSimulationKey();
        SimulationRunRequest request;
        try {
            request = v2.startSimulationRun(key.toString());
        } catch (ApiException e) {
            Problem problem = problemOf(e);
            ProblemType type = typeOf(problem);
            if (isAmbiguous(e)) {
                throw new DataAccessException("Start simulation '" + vcSimID + "' failed\n" + failureText(e, problem), e);
            }
            switch (type) {
                case SIMULATION_RUNNING:
                    throw new DataAccessException(runningAlreadyMessage(vcSimID, problem), e);
                case TOO_MANY_JOBS:
                case NOT_FOUND:
                    return startFailed(vcSimID, numSimulationJobs, startRefusedMessage(vcSimID, numSimulationJobs, problem));
                default:
                    throw new DataAccessException(ProblemMapper.toDomainException(problem).getMessage(), e);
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
            default -> "Failed to dispatch simulation: " + ProblemMapper.toDomainException(problem).getMessage();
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
     * stop this simulation!"; {@code 404}: "Can't stop, simulation [..] doesn't exist"; a transport failure or 5xx:
     * "Stop simulation '..' failed" (never repeated); others: the problem's text.
     */
    @Override
    public SimulationStatus stopSimulation(VCSimulationIdentifier vcSimID) throws DataAccessException, RemoteProxyException {
        if (!usesV2()) {
            return rpc.stopSimulation(vcSimID);
        }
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
        SimulationStatus status = toDomain(new SimulationRunStatus(run.simulationId(), run.dataSimulationId(), run.state(),
                null, run.hasData(), run));
        if (status != null && status.isActive()) {
            follow(new Watch(key, key, run.jobCount(), signature(status)));
            if (run.stopRequested()) {
                return SimulationStatus.newStopRequest(status);
            }
        }
        return status;
    }

    static DataAccessException stopRefused(VCSimulationIdentifier vcSimID, ApiException e) {
        Problem problem = problemOf(e);
        if (isAmbiguous(e)) {
            return new DataAccessException("Stop simulation '" + vcSimID + "' failed\n" + failureText(e, problem), e);
        }
        return switch (typeOf(problem)) {
            case FORBIDDEN -> new DataAccessException("You are not authorized to stop this simulation!", e);
            case NOT_FOUND -> new ObjectNotFoundException("Can't stop, simulation [" + vcSimID + "] doesn't exist", e);
            default -> new DataAccessException(ProblemMapper.toDomainException(problem).getMessage(), e);
        };
    }

    // ------------------------------------------------------------------ status

    /**
     * The simulation's status from #4, as the server resolves it ({@code dataSimulationId}, §2.9): the caller's key
     * is asked as is, never resolved to a parent here. Null if it never ran, or if the caller cannot see it (404).
     */
    @Override
    public SimulationStatus getSimulationStatus(KeyValue simulationKey) throws DataAccessException, RemoteProxyException {
        if (!usesV2()) {
            return rpc.getSimulationStatus(simulationKey);
        }
        SimulationRunStatus runStatus;
        try {
            runStatus = v2.getSimulationRunStatus(simulationKey.toString());
        } catch (ApiException e) {
            if (fallsBackPerCall(e)) {
                logStatusFallback("GET run-status", e);
                return rpc.getSimulationStatus(simulationKey);
            }
            if (typeOf(problemOf(e)) == ProblemType.NOT_FOUND) {
                return null;
            }
            throw statusRefused(e);
        }
        SimulationStatus status = toDomain(runStatus);
        followIfActive(dataKey(runStatus, simulationKey), simulationKey, status);
        return status;
    }

    /** One #4 read per key, in order; an entry is null for a simulation that never ran or cannot be seen. */
    @Override
    public SimulationStatus[] getSimulationStatus(KeyValue[] simKeys) throws DataAccessException, RemoteProxyException {
        if (!usesV2()) {
            return rpc.getSimulationStatus(simKeys);
        }
        SimulationStatus[] statuses = new SimulationStatus[simKeys.length];
        for (int i = 0; i < simKeys.length; i++) {
            statuses[i] = getSimulationStatus(simKeys[i]);
        }
        return statuses;
    }

    @Override
    public Map<KeyValue, SimulationStatus> getBioModelSimulationStatuses(KeyValue bioModelKey) throws DataAccessException {
        return documentStatuses(true, bioModelKey);
    }

    @Override
    public Map<KeyValue, SimulationStatus> getMathModelSimulationStatuses(KeyValue mathModelKey) throws DataAccessException {
        return documentStatuses(false, mathModelKey);
    }

    /**
     * #5/#6: every linked simulation's status by its own key, resolved on the server. Null (read by key) on the RPC
     * path, and when the view could not be read for a reason a status read falls back on.
     */
    private Map<KeyValue, SimulationStatus> documentStatuses(boolean bioModel, KeyValue documentKey) throws DataAccessException {
        if (!usesV2()) {
            return null;
        }
        SimulationRunStatuses view;
        try {
            view = bioModel ? v2.listBioModelSimulationRunStatuses(documentKey.toString())
                    : v2.listMathModelSimulationRunStatuses(documentKey.toString());
        } catch (ApiException e) {
            if (fallsBackPerCall(e)) {
                logStatusFallback(bioModel ? "GET biomodel run statuses" : "GET mathmodel run statuses", e);
                return null;
            }
            throw statusRefused(e);
        }
        Map<KeyValue, SimulationStatus> byLinkedKey = new LinkedHashMap<>();
        if (view == null || view.statuses() == null) {
            return byLinkedKey;
        }
        for (SimulationRunStatus runStatus : view.statuses()) {
            KeyValue linked = new KeyValue(runStatus.simulationId());
            SimulationStatus status = toDomain(runStatus);
            byLinkedKey.put(linked, status);
            followIfActive(dataKey(runStatus, linked), linked, status);
        }
        return byLinkedKey;
    }

    /** Job queries (#7) are not part of step 8a: always RPC. */
    @Override
    public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec simStatusQuerySpec) throws DataAccessException, RemoteProxyException {
        return rpc.getSimpleJobStatus(simStatusQuerySpec);
    }

    private static DataAccessException statusRefused(ApiException e) {
        return new DataAccessException(ProblemMapper.toDomainException(problemOf(e)).getMessage(), e);
    }

    private static KeyValue dataKey(SimulationRunStatus runStatus, KeyValue named) {
        return runStatus == null || runStatus.dataSimulationId() == null ? named : new KeyValue(runStatus.dataSimulationId());
    }

    private static SimulationStatus toDomain(SimulationRunStatus runStatus) throws DataAccessException {
        try {
            return SimulationStatusMapper.toDomain(runStatus);
        } catch (RuntimeException e) {
            // a job state this client does not know (UNKNOWN) or a malformed record
            throw new DataAccessException("unreadable simulation status: " + e.getMessage(), e);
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

        Watch(KeyValue deliverKey, KeyValue queryKey, int jobCount, String lastSignature) {
            this.deliverKey = deliverKey;
            this.queryKey = queryKey;
            this.jobCount = jobCount;
            this.lastSignature = lastSignature;
        }
    }

    private static final String START_REQUESTED_SIGNATURE = "start-requested";

    /** The simulations followed now, by the key their status is cached under (tests). */
    Map<KeyValue, Watch> watched() {
        return watched;
    }

    private void followIfActive(KeyValue deliverKey, KeyValue queryKey, SimulationStatus status) {
        if (status != null && status.isActive() && !watched.containsKey(deliverKey)) {
            Watch w = new Watch(deliverKey, queryKey, 0, signature(status));
            w.lastJobSignatures = jobSignatures(status);
            follow(w);
        }
    }

    private void follow(Watch watch) {
        watched.put(watch.deliverKey, watch);
        if (scheduler != null && pollerStarted.compareAndSet(false, true)) {
            scheduler.scheduleWithFixedDelay(this::pollOnce, POLL_INTERVAL_SECONDS, POLL_INTERVAL_SECONDS, TimeUnit.SECONDS);
        }
    }

    /** One poll of every followed simulation. Failures are logged and the simulation is asked again next time. */
    public void pollOnce() {
        for (Watch watch : watched.values()) {
            try {
                poll(watch);
            } catch (Exception e) {
                if (pollFailureLogged.compareAndSet(false, true)) {
                    lg.warn("run control: polling simulation " + watch.queryKey + " failed; trying again in "
                            + POLL_INTERVAL_SECONDS + " s", e);
                } else if (lg.isDebugEnabled()) {
                    lg.debug("run control: polling simulation " + watch.queryKey + " failed", e);
                }
            }
        }
    }

    private void poll(Watch watch) throws ApiException, DataAccessException {
        String requestId = watch.requestId;
        if (requestId != null) {
            SimulationRunRequest request = v2.getSimulationRunRequest(watch.queryKey.toString(), requestId);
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
                return; // the started run is not visible yet: never show an earlier run's end as this start's (§4.2)
            }
        }
        SimulationStatus status = toDomain(runStatus);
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
        }
    }

    private void deliver(KeyValue deliverKey, SimulationStatus status, boolean newData, boolean newFailure, int jobIndex) {
        PolledSimulationStatusListener l = listener;
        if (l == null) {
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

    /** A transport failure or a server error: the call may or may not have taken effect. */
    private static boolean isAmbiguous(ApiException e) {
        return e.getCode() == 0 || e.getCode() >= 500 || e.getCause() instanceof IOException;
    }

    /** Status reads fall back to RPC for one call on these (§4.1 point 3; the pilot's 401 rule). */
    private static boolean fallsBackPerCall(ApiException e) {
        return isAmbiguous(e) || e.getCode() == 401;
    }

    private static String failureText(ApiException e, Problem problem) {
        if (problem != null) {
            return ProblemMapper.toDomainException(problem).getMessage();
        }
        return e.getCode() == 0 ? String.valueOf(e.getCause() == null ? e.getMessage() : e.getCause().getMessage())
                : "HTTP " + e.getCode();
    }

    private static ProblemType typeOf(Problem problem) {
        return problem == null ? ProblemType.UNKNOWN : ProblemType.fromType(problem.type());
    }

    /** The RFC 9457 problem in an /api/v2 error response, or null if the body is not one. */
    static Problem problemOf(ApiException e) {
        try {
            return e.getResponseBody() == null || e.getResponseBody().isBlank() ? null
                    : new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
        } catch (IOException | RuntimeException parseFailure) {
            return null;
        }
    }

    private void logStatusFallback(String call, ApiException e) {
        String message = "run control: " + call + " failed (" + (e.getCode() == 0 ? "no answer" : "HTTP " + e.getCode())
                + "); reading this status over RPC";
        if (statusFallbackLogged.compareAndSet(false, true)) {
            lg.warn(message, e);
        } else if (lg.isDebugEnabled()) {
            lg.debug(message, e);
        }
    }
}
