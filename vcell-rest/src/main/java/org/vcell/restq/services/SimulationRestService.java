package org.vcell.restq.services;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.*;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationStatusPersistent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy;
import org.vcell.restq.Simulations.SimulationStatusPersistentRecord;
import org.vcell.restq.Simulations.StatusMessage;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.errors.exceptions.ConflictWebException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * v1 simulation start, stop and status.
 *
 * <p>vcell-rest never writes job rows ({@code vc_simulationjob}). A v1 start or stop records a request in
 * {@code vc_simrunrequest}, and this site's sched carries it out on its next dispatch pass, with its own state
 * machine. While a request is pending, the v1 status reports it (docs/sched-run-request-proposal.md §3.8).
 *
 * <p><b>Child simulations</b> (docs/api-v2-run-control-design.md §2.9). A child (a {@code parentSimRef} to a parent with
 * the same owner) that was never started shows its parent's runs and results; once it has a request or a job row of its
 * own it is independent and uses its own key ({@link #dataSimulationKey}). v1's stop, status and export check the caller
 * against the simulation it names, then act on and read that key, as the desktop does on the client
 * ({@code SimulationInfo.getAuthoritativeVCSimulationIdentifier()}). A start is always recorded on the simulation's own
 * key: the desktop makes a child independent before running it. v2 uses the same resolver.
 */
@ApplicationScoped
public class SimulationRestService {
    private final static Logger lg = LogManager.getLogger(SimulationRestService.class);

    /** The problem slugs of docs/sched-run-request-proposal.md §3.1, also used in v1's 409 messages. */
    public static final String PROBLEM_SIMULATION_RUNNING = "simulation-running";
    public static final String PROBLEM_TOO_MANY_JOBS = "too-many-jobs";
    public static final String PROBLEM_CANCELLED = "cancelled";

    /** The task id's low bits are a retry counter; a run is {@code taskID >> 4} (SimulationStatus task-id layout). */
    private static final int RUN_SHIFT = 4;

    private final AgroalConnectionFactory connectionFactory;
    private final DatabaseServerImpl databaseServerImpl;
    private final AdminDBTopLevel adminDBTopLevel;
    /** The single admin check (AccessPolicy.isAdmin), shared with v2. */
    private final AccessPolicy accessPolicy;
    private final BioModelRestService bioModelRestService;

    /** Points where a test can interleave another process's work (see {@link #setRaceHookForTesting}). */
    public enum RacePoint {
        /** In the v1 status, after the pending requests are read and before the job rows are read. */
        STATUS_BETWEEN_READS,
        /** In the v1 start, after every check and before the request is inserted. */
        START_BEFORE_INSERT,
        /**
         * In a stop (v1 or v2), before the simulation's pending starts are cancelled: sched may accept one then, so
         * the cancel loses.
         */
        STOP_BEFORE_CANCEL
    }

    /** Whether a requester is an admin; asked only when the answer matters (a scan over the per-scan limit). */
    @FunctionalInterface
    public interface AdminCheck {
        boolean isAdmin(User user) throws DataAccessException, SQLException;
    }

    private volatile java.util.function.Consumer<RacePoint> raceHook = point -> { };

    @Inject
    public SimulationRestService(AgroalConnectionFactory agroalConnectionFactory, AccessPolicy accessPolicy) throws DataAccessException, SQLException {
        this.accessPolicy = accessPolicy;
        this.connectionFactory = agroalConnectionFactory;
        databaseServerImpl = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        adminDBTopLevel = new AdminDBTopLevel(agroalConnectionFactory);
        bioModelRestService = new BioModelRestService(this, databaseServerImpl);
    }

    ConcurrentHashMap<KeyValue, SimulationRep> simMap = new ConcurrentHashMap<KeyValue, SimulationRep>();
    ConcurrentHashMap<KeyValue, SimContextRep> scMap = new ConcurrentHashMap<KeyValue, SimContextRep>();

    public SimulationRep getSimulationRep(KeyValue key) throws DataAccessException, SQLException {
        SimulationRep simulationRep = simMap.get(key);
        if (simulationRep!=null){
            return simulationRep;
        }else{
            lg.info("getting simulation rep for simKey = "+key);
            simulationRep = databaseServerImpl.getSimulationRep(key);
            if (simulationRep!=null){
                lg.info("found simulation key = " + key + " number of cached simulations is " + simMap.size());
                simMap.put(key, simulationRep);
            }else{
                lg.info("couldn't find simulation key = " + key);
            }
            return simulationRep;
        }
    }

    public SimContextRep getSimContextRep(KeyValue key) throws DataAccessException, SQLException{
        SimContextRep simContextRep = scMap.get(key);
        if (simContextRep!=null){
            return simContextRep;
        }else{
            lg.info("getting simulation context rep for scKey = "+key);
            simContextRep = databaseServerImpl.getSimContextRep(key);
            if (simContextRep!=null){
                lg.info("found simulation context key = " + key + " number of cached simContexts is " + simMap.size());
                scMap.put(key, simContextRep);
            }else{
                lg.info("couldn't find simulation key = " + key);
            }
            return simContextRep;
        }
    }

    /**
     * Runs {@code hook} at each {@link RacePoint}, so a test can put another process's work (sched's pass, a
     * delete) exactly between two reads. Null restores the no-op. Tests only.
     */
    public void setRaceHookForTesting(java.util.function.Consumer<RacePoint> hook) {
        this.raceHook = hook != null ? hook : point -> { };
    }

    /**
     * The simulation read from the database, not from {@link #simMap}: that cache never evicts, so a deleted
     * simulation would still be found and a start or stop of it would not be 404.
     */
    private SimulationRep getAndCheckSimRep(String simId, User vcellUser) throws DataAccessException, SQLException {
        KeyValue simKey = new KeyValue(simId);
        SimulationRep simRep = databaseServerImpl.getSimulationRep(simKey);
        if (simRep == null){
            throw new ObjectNotFoundException("Simulation with key "+simKey+" not found");
        }
        User owner = simRep.getOwner();
        if (!owner.compareEqual(vcellUser)){
            throw new PermissionException("Not authorized to start/stop simulation");
        }
        return simRep;
    }

    /**
     * Records a START request for this site's sched and returns an empty list; the job rows appear when sched
     * accepts the request (proposal §3.8). The request is recorded on the simulation's own key, never on its parent's:
     * running a child makes it independent, as the desktop does (design §2.9).
     *
     * @throws ObjectNotFoundException if the simulation does not exist, or is deleted before the request is recorded
     * @throws ConflictWebException    {@value #PROBLEM_SIMULATION_RUNNING} when a run is active (on any site) or a
     *                                 start is already pending; {@value #PROBLEM_TOO_MANY_JOBS} when a non-admin's
     *                                 scan count is above {@code vcell.server.maxJobsPerScan}
     */
    public ArrayList<StatusMessage> startSimulation(String simId, User vcellUser) throws PermissionException, ObjectNotFoundException, DataAccessException, SQLException, ConflictWebException {
        // on the simulation's own key, never its parent's: running a child makes it independent (design §2.9)
        SimulationRep simRep = getAndCheckSimRep(simId, vcellUser);
        try {
            recordStartRequest(simRep, vcellUser, accessPolicy::isAdmin);
        } catch (RunRequestRefusedException e) {
            throw new ConflictWebException(e.problem() + ": " + e.detail());
        }
        return new ArrayList<>();
    }

    /**
     * The checks and the insert of a START request, shared by v1 and v2 (docs/api-v2-run-control-design.md §4.3):
     * refused when a run is active on any site or a start is already pending; for a simulation whose data simulation
     * is another key (a never-started child, design §2.9), also when that key's latest run is active or a start is
     * pending on it, though the request is still recorded on the simulation's own key; and, for a non-admin
     * requester, when
     * the scan count is above {@code vcell.server.maxJobsPerScan}. The caller has checked that {@code requester} may
     * start the simulation (its owner); the request records the owner from the database.
     *
     * @param adminCheck       whether the requester is an admin (exempt from the per-scan limit); asked only when the
     *                         scan is over the limit, so an ordinary start makes no admin query
     * @return the PENDING request
     * @throws RunRequestRefusedException {@value #PROBLEM_SIMULATION_RUNNING} or {@value #PROBLEM_TOO_MANY_JOBS}
     * @throws ObjectNotFoundException    if the simulation is deleted before the request is recorded
     */
    public SimRunRequest recordStartRequest(SimulationRep simRep, User requester, AdminCheck adminCheck) throws RunRequestRefusedException, ObjectNotFoundException, DataAccessException, SQLException {
        KeyValue simKey = simRep.getKey();

        for (SimRunRequest pending : adminDBTopLevel.getPendingSimRunRequestsOfSimulation(simKey, true)) {
            if (pending.kind() == SimRunRequest.Kind.START) {
                throw new RunRequestRefusedException(PROBLEM_SIMULATION_RUNNING, "a start of simulation " + simKey + " is already pending");
            }
        }
        SimulationStatusPersistent status = databaseServerImpl.getSimulationStatus(simKey);
        if (isActive(status)) {
            throw new RunRequestRefusedException(PROBLEM_SIMULATION_RUNNING, "simulation " + simKey + " is running (" + status.getStatusString() + ")");
        }
        // A never-started child's status, stop and run requests are its parent's (design §2.9). Its start is still
        // recorded on its own key, but not while the run its status shows is active or a start is pending on that key,
        // the same two checks as on the own key: otherwise a second run of the same math would start beside the
        // parent's. A pending STOP there does not refuse: once this START is recorded the child is independent, and
        // the STOP only stops the parent's run (default taken; the lead architect may overturn it).
        KeyValue dataSimKey = dataSimulationKey(simKey);
        if (!dataSimKey.equals(simKey)) {
            for (SimRunRequest pending : adminDBTopLevel.getPendingSimRunRequestsOfSimulation(dataSimKey, true)) {
                if (pending.kind() == SimRunRequest.Kind.START) {
                    throw new RunRequestRefusedException(PROBLEM_SIMULATION_RUNNING, "simulation " + simKey
                            + " shows the runs of simulation " + dataSimKey + ", a start of which is pending");
                }
            }
            SimulationStatusPersistent dataStatus = databaseServerImpl.getSimulationStatus(dataSimKey);
            if (isActive(dataStatus)) {
                throw new RunRequestRefusedException(PROBLEM_SIMULATION_RUNNING, "simulation " + simKey
                        + " shows the runs of simulation " + dataSimKey + ", which is running ("
                        + dataStatus.getStatusString() + ")");
            }
        }
        int scanCount = simRep.getScanCount();
        int maxJobsPerScan = Integer.parseInt(PropertyLoader.getRequiredProperty(PropertyLoader.maxJobsPerScan));
        if (scanCount > maxJobsPerScan && !adminCheck.isAdmin(requester)) {
            throw new RunRequestRefusedException(PROBLEM_TOO_MANY_JOBS, "simulation " + simKey + " has " + scanCount
                    + " parameter-scan jobs, more than the limit of " + maxJobsPerScan);
        }
        // Two concurrent starts of this key can both pass the checks above. Sched then gives both requests the one run
        // it creates (proposal §3.4), so at most one run starts per key. Not across keys: a parent's start does not
        // check its children, so a child's start and its parent's can each make a run of the same math (design §2.9).
        raceHook.accept(RacePoint.START_BEFORE_INSERT);
        SimRunRequest request = adminDBTopLevel.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(),
                SimRunRequest.Kind.START, requester.getID(), null);
        lg.info("recorded start request {} for simulation {} by {}", request.id(), simKey, requester.getName());
        return request;
    }

    /**
     * Cancels a pending start and records a STOP request for the simulation's latest run, whether or not it is
     * active, so that sched also clears stray solver processes (proposal §3.8). Returns an empty list. Both act on the
     * simulation's data simulation (design §2.9).
     *
     * @throws ObjectNotFoundException if the simulation does not exist, or is deleted before the request is recorded
     */
    public ArrayList<StatusMessage> stopSimulation(String simId, User vcellUser) throws PermissionException, ObjectNotFoundException, DataAccessException, SQLException {
        SimulationRep simRep = getAndCheckSimRep(simId, vcellUser);
        // the runs are the data simulation's (design §2.9); the owner was checked on the simulation named
        KeyValue simKey = dataSimulationKey(simRep.getKey());

        cancelPendingStarts(simKey, vcellUser);
        Integer latestRun = getLatestRun(databaseServerImpl.getSimulationStatus(simKey));
        if (latestRun == null) {
            lg.info("stop of simulation {}: it has never run, nothing to stop", simKey);
            return new ArrayList<>();
        }
        recordStopRequest(simKey, vcellUser, latestRun);
        return new ArrayList<>();
    }

    /**
     * Cancels the simulation's PENDING start requests (stored as {@code REJECTED} {@value #PROBLEM_CANCELLED}), shared
     * by v1 and v2 stops. Each cancel is conditional on PENDING: a start sched decided first is left as sched decided
     * it, and sched stops a run whose start it finds cancelled after creating it (proposal §3.2, "A start cancelled
     * while sched carries it out").
     */
    public void cancelPendingStarts(KeyValue simKey, User requester) throws DataAccessException, SQLException {
        raceHook.accept(RacePoint.STOP_BEFORE_CANCEL);
        for (SimRunRequest pending : adminDBTopLevel.getPendingSimRunRequestsOfSimulation(simKey, true)) {
            if (pending.kind() != SimRunRequest.Kind.START) {
                continue;
            }
            // Conditional on PENDING: if sched decided the start first, this changes nothing, and the STOP
            // recorded after this read stops the run it created.
            boolean cancelled = adminDBTopLevel.completeSimRunRequest(pending.id(), SimRunRequest.State.REJECTED, null,
                    PROBLEM_CANCELLED, "cancelled by a stop request from " + requester.getName(), true);
            lg.info("start request {} of simulation {}: {}", pending.id(), simKey,
                    cancelled ? "cancelled by a stop" : "already decided by sched, not cancelled");
        }
    }

    /**
     * Records a STOP request of {@code run} for this site's sched, shared by v1 and v2. The caller has checked that
     * {@code requester} may stop the simulation (its owner, or an admin); the request records the owner from the
     * database, and sched runs the stop as the owner (proposal §3.3).
     *
     * @throws ObjectNotFoundException if the simulation is deleted before the request is recorded
     */
    public SimRunRequest recordStopRequest(KeyValue simKey, User requester, int run) throws ObjectNotFoundException, DataAccessException, SQLException {
        SimRunRequest request = adminDBTopLevel.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(),
                SimRunRequest.Kind.STOP, requester.getID(), run);
        lg.info("recorded stop request {} for run {} of simulation {} by {}", request.id(), run, simKey, requester.getName());
        return request;
    }

    /** The simulation read from the database (never from {@link #simMap}, which keeps deleted ones), or null. */
    public SimulationRep readSimulationRep(KeyValue simKey) throws DataAccessException, SQLException {
        return databaseServerImpl.getSimulationRep(simKey);
    }

    /**
     * The key that holds the simulation's runs and results (docs/api-v2-run-control-design.md §2.9): its
     * {@code parentSimRef} when that parent exists, has the same owner, and the simulation's own key holds no job rows
     * and no run requests (it was never started); else the simulation's own key (also when the simulation does not
     * exist). The one resolver of v1 and v2 stop, status, run requests and result reads ({@link DataSimulationDbDriver}):
     * access is decided on the simulation the caller named, and every effect and read then uses this key. Starts do not
     * use it. One statement; not cached (the answer changes when the child is started).
     */
    public KeyValue dataSimulationKey(KeyValue simKey) throws SQLException {
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try {
            return DataSimulationDbDriver.dataSimulationKey(con, simKey);
        } finally {
            connectionFactory.release(con, lock);
        }
    }

    /** Every task of every job of the simulation (all runs), from the database; empty if it never ran. */
    public SimulationJobStatusPersistent[] readAllJobTasks(KeyValue simKey) throws DataAccessException, SQLException {
        SimulationJobStatusPersistent[] tasks = adminDBTopLevel.getSimulationJobStatusArray(simKey, true);
        return tasks == null ? new SimulationJobStatusPersistent[0] : tasks;
    }

    /** Every task of one job of the simulation (all runs), from the database; empty if that job never ran. */
    public SimulationJobStatusPersistent[] readJobTasks(KeyValue simKey, int jobIndex) throws DataAccessException, SQLException {
        SimulationJobStatusPersistent[] tasks = adminDBTopLevel.getSimulationJobStatusArray(simKey, jobIndex, true);
        return tasks == null ? new SimulationJobStatusPersistent[0] : tasks;
    }

    /** The simulation's PENDING requests, on every site, in id order. */
    public List<SimRunRequest> getPendingRunRequests(KeyValue simKey) throws DataAccessException, SQLException {
        return adminDBTopLevel.getPendingSimRunRequestsOfSimulation(simKey, true);
    }

    /** The simulation's newest request (highest id), of any kind, state and site; null if it has none. */
    public SimRunRequest getNewestRunRequest(KeyValue simKey) throws DataAccessException, SQLException {
        return adminDBTopLevel.getNewestSimRunRequestOfSimulation(simKey, true);
    }

    /** The ACCEPTED START request of the simulation that made run {@code runID} (any site), or null if there is none. */
    public SimRunRequest getAcceptedStartOfRun(KeyValue simKey, int runID) throws DataAccessException, SQLException {
        return adminDBTopLevel.getAcceptedStartOfRun(simKey, runID, true);
    }

    /** The request with this id, or null. */
    public SimRunRequest getRunRequest(KeyValue requestKey) throws DataAccessException, SQLException {
        return adminDBTopLevel.getSimRunRequest(requestKey, true);
    }

    /**
     * The simulation's stored status, or {@code START_REQUESTED} / {@code STOP_REQUESTED} while a request is pending
     * (proposal §3.8). The pending state keeps a client from taking the previous run's {@code COMPLETED} as the
     * outcome of a start sched has not accepted yet.
     *
     * <p>For the same reason, when the newest request is a START that sched rejected (for any reason but
     * {@code cancelled} or {@code simulation-running}) and no run newer than the one it was recorded against exists,
     * the status is {@code FAILED} with the rejection in the details, not the previous run's status. A later request
     * or a newer run supersedes it. A {@code simulation-running} rejection means another run is going (it can have
     * been started between this start's check and its request, so the request's base already is that run): the
     * status is then the stored one, that run's, so a client follows it instead of failing.
     * A simulation that never ran is {@code NEVER_RAN}, not an empty body. Everything is read from the simulation's data
     * simulation ({@link #dataSimulationKey}; design §2.9).
     *
     * @throws ObjectNotFoundException if the simulation is not one of the BioModel version's simulations
     */
    public SimulationStatusPersistentRecord getBioModelSimulationStatus(String simID, String bioModelID, User vcellUser) throws DataAccessException, SQLException {
        BioModelRep bioModelRep = bioModelRestService.getBioModelRep(new KeyValue(bioModelID), vcellUser);
        User[] users = bioModelRep.getGroupUsers();
        User owner = bioModelRep.getOwner();
        if (!Arrays.stream(users).toList().contains(vcellUser) && !owner.compareEqual(vcellUser)){
            throw new PermissionException("Not authorized to access BioModel");
        }
        KeyValue simKey = new KeyValue(simID);
        // Input validation: the simulation must belong to the given BioModel version. A mismatched pair is
        // answered like an unknown simulation.
        KeyValue[] bioModelSims = bioModelRep.getSimKeyList();
        if (bioModelSims == null || Arrays.stream(bioModelSims).noneMatch(simKey::equals)) {
            throw new ObjectNotFoundException("Simulation with key " + simKey + " not found");
        }
        // The runs and results are the data simulation's (design §2.9; dataSimulationKey). Access
        // was decided above on the BioModel and the simulation named.
        simKey = dataSimulationKey(simKey);
        // Pending requests first, job rows second. Sched commits a new run's rows before it marks the START
        // ACCEPTED, so when no START is pending here, any run accepted since is visible to the read below. In
        // the other order a poll could read the previous run's COMPLETED, then miss a START accepted in between,
        // and return that COMPLETED as the outcome of the new start.
        List<SimRunRequest> pending = adminDBTopLevel.getPendingSimRunRequestsOfSimulation(simKey, true);
        SimRunRequest newestRequest = pending.isEmpty() ? adminDBTopLevel.getNewestSimRunRequestOfSimulation(simKey, true) : null;
        raceHook.accept(RacePoint.STATUS_BETWEEN_READS);
        SimulationStatusPersistent stored = databaseServerImpl.getSimulationStatus(simKey);
        if (!pending.isEmpty()) {
            // the newest pending request is what the caller asked for last
            SimRunRequest newest = pending.get(pending.size() - 1);
            boolean hasData = stored != null && stored.getHasData();
            return newest.kind() == SimRunRequest.Kind.START
                    ? new SimulationStatusPersistentRecord(SimulationStatusPersistentRecord.Status.START_REQUESTED,
                            "start requested, waiting for the scheduler", hasData)
                    : new SimulationStatusPersistentRecord(SimulationStatusPersistentRecord.Status.STOP_REQUESTED,
                            "stop requested, waiting for the scheduler", hasData);
        }
        if (isRejectedStartNotSuperseded(newestRequest, stored)) {
            return new SimulationStatusPersistentRecord(SimulationStatusPersistentRecord.Status.FAILED,
                    "start rejected by the scheduler (" + newestRequest.problem() + ")"
                            + (newestRequest.detail() != null ? ": " + newestRequest.detail() : ""),
                    stored != null && stored.getHasData());
        }
        if (stored == null) {
            return new SimulationStatusPersistentRecord(SimulationStatusPersistentRecord.Status.NEVER_RAN,
                    SimulationStatusPersistentRecord.Status.NEVER_RAN.statusDescription, false);
        }
        return SimulationStatusPersistentRecord.fromSimulationStatusPersistent(stored);
    }

    /**
     * Whether {@code newest} is a START that sched rejected (not cancelled by a stop, and not because another run is
     * going) and no run newer than the one it was recorded against exists: the stored status is then the previous
     * run's, which must not be reported as the outcome of this start.
     */
    private static boolean isRejectedStartNotSuperseded(SimRunRequest newest, SimulationStatusPersistent stored) {
        if (newest == null || newest.kind() != SimRunRequest.Kind.START || newest.state() != SimRunRequest.State.REJECTED
                || PROBLEM_CANCELLED.equals(newest.problem()) || PROBLEM_SIMULATION_RUNNING.equals(newest.problem())) {
            return false;
        }
        int baseRun = newest.baseTaskID() == null ? -1 : newest.baseTaskID() >> RUN_SHIFT;
        Integer latestRun = getLatestRun(stored);
        return latestRun == null || latestRun <= baseRun;
    }

    /**
     * Deletes ACCEPTED and REJECTED requests decided more than {@code retention} ago; never a PENDING one.
     *
     * @return the number of requests deleted
     */
    public int deleteFinishedRunRequests(Duration retention) throws DataAccessException, SQLException {
        return adminDBTopLevel.deleteFinishedSimRunRequests(Instant.now().minus(retention), true);
    }

    /** Whether any job's latest task is not done, on any site. */
    private static boolean isActive(SimulationStatusPersistent status) {
        if (status == null) return false;
        for (SimulationJobStatusPersistent jobStatus : status.getJobStatuses()) {
            if (jobStatus != null && !jobStatus.getSchedulerStatus().isDone()) {
                return true;
            }
        }
        return false;
    }

    /** The run of job 0's latest task (the run a START records as {@code baseTaskID}), or null if it never ran. */
    private static Integer getLatestRun(SimulationStatusPersistent status) {
        if (status == null) return null;
        Integer latestTaskID = null;
        for (SimulationJobStatusPersistent jobStatus : status.getJobStatuses()) {
            if (jobStatus != null && jobStatus.getJobIndex() == 0) {
                latestTaskID = jobStatus.getTaskID();
            }
        }
        return latestTaskID == null ? null : latestTaskID >> RUN_SHIFT;
    }
}
