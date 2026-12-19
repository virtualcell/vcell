package cbit.vcell.modeldb;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationStatusPersistent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.db.ConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * The writer side of run control (docs/sched-run-request-proposal.md, docs/api-v2-run-control-design.md): a start or
 * stop is recorded as a request in {@code vc_simrunrequest}, and this site's sched carries it out on its next dispatch
 * pass, with its own state machine. Nothing here writes job rows ({@code vc_simulationjob}) or sends a message.
 *
 * <p>Shared by vcell-rest (v1 and v2 run control, through {@code SimulationRestService}) and vcell-api (the
 * {@code /health} canary), so that every writer applies the same checks before recording a request. The caller decides
 * who may start or stop the simulation (its owner, or an admin for a stop); this class does not.
 *
 * <p><b>Child simulations</b> (docs/api-v2-run-control-design.md §2.9). A child (a {@code parentSimRef} to a parent with
 * the same owner) that was never started shows its parent's runs and results ({@link #dataSimulationKey}). A start is
 * always recorded on the simulation's own key; a stop acts on the data simulation.
 */
public class SimRunRequestWriter {
    private static final Logger lg = LogManager.getLogger(SimRunRequestWriter.class);

    /** The problem slugs of docs/sched-run-request-proposal.md §3.1, also used in v1's 409 messages. */
    public static final String PROBLEM_SIMULATION_RUNNING = "simulation-running";
    public static final String PROBLEM_TOO_MANY_JOBS = "too-many-jobs";
    public static final String PROBLEM_CANCELLED = "cancelled";

    /** The task id's low bits are a retry counter; a run is {@code taskID >> 4} (SimulationStatus task-id layout). */
    private static final int RUN_SHIFT = 4;

    /** Whether a requester is an admin; asked only when the answer matters (a scan over the per-scan limit). */
    @FunctionalInterface
    public interface AdminCheck {
        boolean isAdmin(User user) throws DataAccessException, SQLException;
    }

    /** Points where a test can interleave another process's work (see {@link #setHookForTesting}). */
    public enum HookPoint {
        /** In a start, after every check and before the request is inserted. */
        START_BEFORE_INSERT,
        /** In a stop, before the simulation's pending starts are cancelled: sched may accept one then. */
        STOP_BEFORE_CANCEL
    }

    private final ConnectionFactory connectionFactory;
    private final DatabaseServerImpl databaseServerImpl;
    private final AdminDBTopLevel adminDBTopLevel;
    private final IntSupplier maxJobsPerScan;
    private volatile Consumer<HookPoint> hook = point -> { };

    /**
     * @param maxJobsPerScan the per-scan job limit for a non-admin requester ({@code vcell.server.maxJobsPerScan}),
     *                       read at each start whose scan count it must be compared with
     */
    public SimRunRequestWriter(ConnectionFactory connectionFactory, DatabaseServerImpl databaseServerImpl,
                               AdminDBTopLevel adminDBTopLevel, IntSupplier maxJobsPerScan) {
        this.connectionFactory = connectionFactory;
        this.databaseServerImpl = databaseServerImpl;
        this.adminDBTopLevel = adminDBTopLevel;
        this.maxJobsPerScan = maxJobsPerScan;
    }

    /** Runs {@code hook} at each {@link HookPoint}. Null restores the no-op. Tests only. */
    public void setHookForTesting(Consumer<HookPoint> hook) {
        this.hook = hook != null ? hook : point -> { };
    }

    /**
     * The checks and the insert of a START request (docs/api-v2-run-control-design.md §4.3): refused when a run is
     * active on any site or a start is already pending; for a simulation whose data simulation is another key (a
     * never-started child, design §2.9), also when that key's latest run is active or a start is pending on it, though
     * the request is still recorded on the simulation's own key; and, for a non-admin requester, when the scan count is
     * above the per-scan limit. The caller has checked that {@code requester} may start the simulation (its owner); the
     * request records the owner from the database.
     *
     * @param adminCheck whether the requester is an admin (exempt from the per-scan limit); asked only when the scan is
     *                   over the limit, so an ordinary start makes no admin query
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
        int maxJobs = maxJobsPerScan.getAsInt();
        if (scanCount > maxJobs && !adminCheck.isAdmin(requester)) {
            throw new RunRequestRefusedException(PROBLEM_TOO_MANY_JOBS, "simulation " + simKey + " has " + scanCount
                    + " parameter-scan jobs, more than the limit of " + maxJobs);
        }
        // Two concurrent starts of this key can both pass the checks above. Sched then gives both requests the one run
        // it creates (proposal §3.4), so at most one run starts per key. Not across keys: a parent's start does not
        // check its children, so a child's start and its parent's can each make a run of the same math (design §2.9).
        hook.accept(HookPoint.START_BEFORE_INSERT);
        SimRunRequest request = adminDBTopLevel.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(),
                SimRunRequest.Kind.START, requester.getID(), null);
        lg.info("recorded start request {} for simulation {} by {}", request.id(), simKey, requester.getName());
        return request;
    }

    /**
     * Cancels a pending start and records a STOP request for the latest run of {@code dataSimKey}, whether or not it is
     * active, so that sched also clears stray solver processes (proposal §3.8). The caller has resolved the data
     * simulation ({@link #dataSimulationKey}) and checked that {@code requester} may stop it.
     *
     * @return the PENDING STOP request, or null when the simulation has never run (nothing to stop)
     * @throws ObjectNotFoundException if the simulation is deleted before the request is recorded
     */
    public SimRunRequest stopLatestRun(KeyValue dataSimKey, User requester) throws ObjectNotFoundException, DataAccessException, SQLException {
        cancelPendingStarts(dataSimKey, requester);
        Integer latestRun = latestRun(databaseServerImpl.getSimulationStatus(dataSimKey));
        if (latestRun == null) {
            lg.info("stop of simulation {}: it has never run, nothing to stop", dataSimKey);
            return null;
        }
        return recordStopRequest(dataSimKey, requester, latestRun);
    }

    /**
     * Cancels the simulation's PENDING start requests (stored as {@code REJECTED} {@value #PROBLEM_CANCELLED}). Each
     * cancel is conditional on PENDING: a start sched decided first is left as sched decided it, and sched stops a run
     * whose start it finds cancelled after creating it (proposal §3.2, "A start cancelled while sched carries it out").
     */
    public void cancelPendingStarts(KeyValue simKey, User requester) throws DataAccessException, SQLException {
        hook.accept(HookPoint.STOP_BEFORE_CANCEL);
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
     * Records a STOP request of {@code run} for this site's sched. The caller has checked that {@code requester} may
     * stop the simulation (its owner, or an admin); the request records the owner from the database, and sched runs the
     * stop as the owner (proposal §3.3).
     *
     * @throws ObjectNotFoundException if the simulation is deleted before the request is recorded
     */
    public SimRunRequest recordStopRequest(KeyValue simKey, User requester, int run) throws ObjectNotFoundException, DataAccessException, SQLException {
        SimRunRequest request = adminDBTopLevel.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(),
                SimRunRequest.Kind.STOP, requester.getID(), run);
        lg.info("recorded stop request {} for run {} of simulation {} by {}", request.id(), run, simKey, requester.getName());
        return request;
    }

    /** The request with this id, or null. */
    public SimRunRequest getRunRequest(KeyValue requestKey) throws DataAccessException, SQLException {
        return adminDBTopLevel.getSimRunRequest(requestKey, true);
    }

    /**
     * The key that holds the simulation's runs and results (docs/api-v2-run-control-design.md §2.9): its
     * {@code parentSimRef} when that parent exists, has the same owner, and the simulation's own key holds no job rows
     * and no run requests (it was never started); else the simulation's own key (also when the simulation does not
     * exist). One statement; not cached (the answer changes when the child is started).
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

    /** Whether any job's latest task is not done, on any site. */
    public static boolean isActive(SimulationStatusPersistent status) {
        if (status == null) return false;
        for (SimulationJobStatusPersistent jobStatus : status.getJobStatuses()) {
            if (jobStatus != null && !jobStatus.getSchedulerStatus().isDone()) {
                return true;
            }
        }
        return false;
    }

    /** The run of job 0's latest task (the run a START records as {@code baseTaskID}), or null if it never ran. */
    public static Integer latestRun(SimulationStatusPersistent status) {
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
