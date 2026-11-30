package cbit.vcell.message.server.dispatcher;

import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.messages.StatusMessage;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Carries out the start and stop requests that a writer (vcell-rest) records in {@code vc_simrunrequest} for this
 * site (docs/sched-run-request-proposal.md §3.2–§3.5).
 *
 * <p>{@link SimulationDispatcher.DispatchThread} calls {@link #processPendingRequests()} as the first step of each
 * dispatch pass, before the pass reads the active jobs. So a start accepted here goes through the same
 * {@link BatchScheduler#schedule} as every other waiting job in that pass, and is dispatched in it only if the
 * scheduler finds it runnable (proposal Q4). There is no other path to dispatch.
 *
 * <p>This class adds no state-machine logic. A start calls the engine's existing
 * {@link SimulationDispatcherEngine#onStartRequest}, and a stop calls the same code as RPC stop (the engine's
 * {@link SimulationDispatcherEngine#onStopRequest} and the site-filtered {@code killJobs}). The checks made here
 * before calling the engine (missing simulation, a run already active, too many jobs) only give the request a reason
 * the API can map to a problem type; the engine's own checks still run and still decide.
 *
 * <ul>
 *   <li>At most {@link #MAX_REQUESTS_PER_PASS} PENDING requests of this site per pass, in id order.</li>
 *   <li>The engine always acts as the simulation's owner; who asked is recorded in the row (§3.3).</li>
 *   <li>An exception in one request is logged and leaves that row PENDING for the next pass. It never ends the pass.</li>
 *   <li>A request is carried out at most once: a START compares job 0's latest run with the run of the
 *       {@code baseTaskID} recorded with the request (§3.4).</li>
 *   <li>If the table cannot be read, the failure is logged at most once per hour and the pass goes on (§3.5).</li>
 * </ul>
 */
public class RunRequestProcessor {
	public static final Logger lg = LogManager.getLogger(RunRequestProcessor.class);

	/** At most this many requests are handled in one dispatch pass (proposal §3.2, Q2). */
	public static final int MAX_REQUESTS_PER_PASS = 50;
	/** A poll failure is logged at most once in this interval (proposal §3.5). */
	static final long POLL_FAILURE_LOG_INTERVAL_MS = 60L * 60L * 1000L;

	// problem slugs stored with a REJECTED request; the API maps them to its problem types (org.vcell.api.dto.problem.ProblemType)
	public static final String PROBLEM_NOT_FOUND = "not-found";
	public static final String PROBLEM_SIMULATION_RUNNING = "simulation-running";
	public static final String PROBLEM_TOO_MANY_JOBS = "too-many-jobs";
	public static final String PROBLEM_WRONG_SITE = "wrong-site";
	/** the engine refused a start for a reason the other slugs do not name (its FAILED status is in the detail) */
	public static final String PROBLEM_INTERNAL_ERROR = "internal-error";
	/** written by vcell-rest, not by sched: a v1 stop cancelled a PENDING start (proposal §3.8) */
	public static final String PROBLEM_CANCELLED = "cancelled";

	/** The two calls the processor needs from the request table; {@link #of(AdminDBTopLevel)} is the real one. */
	public interface RunRequestStore {
		/** Up to {@code limit} PENDING requests of {@code serverID}, in id order. */
		List<SimRunRequest> getPendingSimRunRequests(VCellServerID serverID, int limit) throws SQLException, DataAccessException;

		/**
		 * Records a decision with a conditional update on {@code state = 'PENDING'}.
		 *
		 * @return true if the row now holds this decision; false if it is missing or was decided differently
		 */
		boolean completeSimRunRequest(KeyValue requestKey, SimRunRequest.State state, Integer runID, String problem, String detail)
				throws SQLException, DataAccessException;

		/** The request as stored now, or null if there is none. */
		SimRunRequest getSimRunRequest(KeyValue requestKey) throws SQLException, DataAccessException;

		static RunRequestStore of(AdminDBTopLevel adminDbTopLevel) {
			return new RunRequestStore() {
				@Override
				public List<SimRunRequest> getPendingSimRunRequests(VCellServerID serverID, int limit) throws SQLException, DataAccessException {
					return adminDbTopLevel.getPendingSimRunRequests(serverID, limit);
				}

				@Override
				public boolean completeSimRunRequest(KeyValue requestKey, SimRunRequest.State state, Integer runID, String problem, String detail)
						throws SQLException, DataAccessException {
					return adminDbTopLevel.completeSimRunRequest(requestKey, state, runID, problem, detail, true);
				}

				@Override
				public SimRunRequest getSimRunRequest(KeyValue requestKey) throws SQLException, DataAccessException {
					return adminDbTopLevel.getSimRunRequest(requestKey, true);
				}
			};
		}
	}

	/** What RPC stop does: the engine's stop and the site-filtered batch-job kill (SimulationDispatcher). */
	@FunctionalInterface
	interface StopAction {
		void stop(User owner, VCSimulationIdentifier vcSimID) throws DataAccessException;
	}

	private final RunRequestStore store;
	private final SimulationDatabase simulationDatabase;
	private final SimulationDispatcherEngine simDispatcherEngine;
	private final VCMessageSession dispatcherQueueSession;
	private final StopAction stopAction;
	private final LongSupplier clock;
	/** when a poll failure was last logged, or null if never */
	private Long lastPollFailureLogMillis = null;
	private boolean pollFailing = false;

	RunRequestProcessor(RunRequestStore store, SimulationDatabase simulationDatabase, SimulationDispatcherEngine simDispatcherEngine,
						VCMessageSession dispatcherQueueSession, StopAction stopAction, LongSupplier clock) {
		this.store = store;
		this.simulationDatabase = simulationDatabase;
		this.simDispatcherEngine = simDispatcherEngine;
		this.dispatcherQueueSession = dispatcherQueueSession;
		this.stopAction = stopAction;
		this.clock = clock;
	}

	/**
	 * Reads this site's PENDING requests and carries them out, one at a time. Never throws: the dispatch pass that
	 * calls it goes on whatever happens here.
	 */
	public void processPendingRequests() {
		VCellServerID serverID = VCellServerID.getSystemServerID();
		List<SimRunRequest> requests;
		try {
			requests = store.getPendingSimRunRequests(serverID, MAX_REQUESTS_PER_PASS);
		} catch (Exception e) {
			logPollFailure(serverID, e);
			return;
		}
		if (pollFailing) {
			lg.info("run requests of site {} can be read again", serverID);
			pollFailing = false;
		}
		for (SimRunRequest request : requests) {
			try {
				switch (request.kind()) {
					case START -> processStart(request);
					case STOP -> processStop(request);
				}
			} catch (Exception e) {
				lg.error("run request " + request.id() + " (" + request.kind() + " of simulation " + request.simKey()
						+ ") failed; it stays PENDING for the next pass", e);
			}
		}
	}

	private void logPollFailure(VCellServerID serverID, Exception e) {
		pollFailing = true;
		long now = clock.getAsLong();
		if (lastPollFailureLogMillis == null || now - lastPollFailureLogMillis >= POLL_FAILURE_LOG_INTERVAL_MS) {
			lg.error("cannot read the run requests of site " + serverID + "; dispatching goes on without them"
					+ " (logged at most once per hour)", e);
			lastPollFailureLogMillis = now;
		}
	}

	/** The run of a task id: the task id without its low four bits (the retry counter, SimulationStatus). */
	static int runOf(int taskID) {
		return taskID >> 4;
	}

	private void processStart(SimRunRequest request) throws Exception {
		KeyValue simKey = request.simKey();

		// 1. the simulation must exist
		SimulationRep simRep = simulationDatabase.getSimulationRep(simKey);
		if (simRep == null) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_NOT_FOUND, "simulation " + simKey + " not found");
			return;
		}
		if (request.baseTaskID() == null) {
			throw new IllegalStateException("START request without baseTaskID");
		}
		int baseRun = runOf(request.baseTaskID());

		// 2. already carried out (§3.4)? 3. a run active on any site?
		if (decideFromExistingRuns(request, simRep, baseRun)) {
			return;
		}

		// 4. per-scan limit for non-admins, as the engine applies it
		User owner = simRep.getOwner();
		int scanCount = simRep.getScanCount();
		int maxJobsPerScan = Integer.parseInt(PropertyLoader.getRequiredProperty(PropertyLoader.maxJobsPerScan));
		if (scanCount > maxJobsPerScan && !isAdmin(owner)) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_TOO_MANY_JOBS,
					"the simulation has " + scanCount + " jobs; at most " + maxJobsPerScan + " are allowed");
			return;
		}

		// 5. the engine's existing start, exactly as RPC start calls it, with the owner as the acting user (§3.3)
		VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
		List<StatusMessage> statusMessages;
		try {
			statusMessages = simDispatcherEngine.onStartRequest(vcSimID, owner, scanCount, simulationDatabase,
					dispatcherQueueSession, dispatcherQueueSession);
		} catch (Exception e) {
			// 6. the engine refused: another start (RPC, or a second sched during a rolling restart) got there
			// first, or its insert hit sim_job_task_unique. Decide again from what is stored now.
			if (decideFromExistingRuns(request, simRep, baseRun)) {
				lg.info("start request {} of simulation {} decided after the engine refused it: {}", request.id(), simKey, e.getMessage());
				return;
			}
			throw e;
		}
		SimulationJobStatus job0 = simulationDatabase.getLatestSimulationJobStatus(simKey, 0);
		if (job0 == null || runOf(job0.getTaskID()) <= baseRun || !job0.getServerID().equals(VCellServerID.getSystemServerID())) {
			// The engine created no run of this site. It refuses some starts without throwing: it sends an unstored
			// FAILED status and inserts nothing (simulation unreadable, per-scan limit). Job 0's latest run is then the
			// previous one, which must not be recorded as this start's run.
			rejectStartTheEngineRefused(request, simKey, baseRun, describe(statusMessages));
			return;
		}
		int run = runOf(job0.getTaskID());
		if (!complete(request, SimRunRequest.State.ACCEPTED, run, null, "started")) {
			stopRunIfCancelled(request, vcSimID, owner, run);
		}
	}

	/**
	 * The engine returned without creating a run of this site. A run that appeared meanwhile decides the request as in
	 * steps 2 and 3; otherwise the engine's reason is recovered by repeating its checks: a simulation that is gone is
	 * {@code not-found}, a scan over the limit is {@code too-many-jobs}, anything else is {@code internal-error}.
	 */
	private void rejectStartTheEngineRefused(SimRunRequest request, KeyValue simKey, int baseRun, String engineStatus) throws Exception {
		lg.warn("start request {} of simulation {}: the engine created no run ({})", request.id(), simKey, engineStatus);
		SimulationRep simRep = simulationDatabase.getSimulationRep(simKey);
		if (simRep == null) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_NOT_FOUND, "simulation " + simKey + " not found: " + engineStatus);
			return;
		}
		if (decideFromExistingRuns(request, simRep, baseRun)) {
			return;
		}
		int maxJobsPerScan = Integer.parseInt(PropertyLoader.getRequiredProperty(PropertyLoader.maxJobsPerScan));
		if (simRep.getScanCount() > maxJobsPerScan && !isAdmin(simRep.getOwner())) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_TOO_MANY_JOBS, engineStatus);
			return;
		}
		complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_INTERNAL_ERROR, "the start was refused: " + engineStatus);
	}

	/**
	 * A v1 stop can cancel a PENDING start (vcell-rest's conditional update to REJECTED cancelled) while this pass is
	 * carrying it out. The engine has then created a run that nobody will stop: the STOP that vcell-rest recorded
	 * targets the run that was latest before this one existed. So if the request now reads REJECTED cancelled, the
	 * new run is stopped as a STOP of the latest run would stop it. Any other decision is left as it is.
	 */
	private void stopRunIfCancelled(SimRunRequest request, VCSimulationIdentifier vcSimID, User owner, int run) throws Exception {
		SimRunRequest stored = store.getSimRunRequest(request.id());
		if (stored != null && stored.state() == SimRunRequest.State.REJECTED && PROBLEM_CANCELLED.equals(stored.problem())) {
			lg.warn("start request {} of simulation {} was cancelled while sched carried it out; stopping run {} that it created",
					request.id(), request.simKey(), run);
			stopAction.stop(owner, vcSimID);
		}
	}

	/**
	 * START steps 2 and 3. A run newer than the request's base run means the request was already carried out (by this
	 * site: ACCEPTED with that run) or another site started one (REJECTED simulation-running). Otherwise, any active job
	 * of the latest run, on any site, rejects the start.
	 *
	 * @return true if the request was decided
	 */
	private boolean decideFromExistingRuns(SimRunRequest request, SimulationRep simRep, int baseRun) throws Exception {
		KeyValue simKey = request.simKey();
		SimulationJobStatus job0 = simulationDatabase.getLatestSimulationJobStatus(simKey, 0);
		if (job0 != null && runOf(job0.getTaskID()) > baseRun) {
			int run = runOf(job0.getTaskID());
			if (job0.getServerID().equals(VCellServerID.getSystemServerID())) {
				complete(request, SimRunRequest.State.ACCEPTED, run, null, "run " + run + " was started after the request");
			} else {
				complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_SIMULATION_RUNNING,
						"run " + run + " was started on site " + job0.getServerID());
			}
			return true;
		}
		int scanCount = simRep.getScanCount();
		for (int jobIndex = 0; jobIndex < scanCount; jobIndex++) {
			SimulationJobStatus job = (jobIndex == 0) ? job0 : simulationDatabase.getLatestSimulationJobStatus(simKey, jobIndex);
			if (job != null && !job.getSchedulerStatus().isDone()) {
				complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_SIMULATION_RUNNING,
						"job " + jobIndex + " of run " + runOf(job.getTaskID()) + " is " + job.getSchedulerStatus().getDescription()
								+ " on site " + job.getServerID());
				return true;
			}
		}
		return false;
	}

	private void processStop(SimRunRequest request) throws Exception {
		KeyValue simKey = request.simKey();
		SimulationRep simRep = simulationDatabase.getSimulationRep(simKey);
		if (simRep == null) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_NOT_FOUND, "simulation " + simKey + " not found");
			return;
		}
		if (request.runID() == null) {
			throw new IllegalStateException("STOP request without runID");
		}
		int run = request.runID();
		SimulationJobStatus job0 = simulationDatabase.getLatestSimulationJobStatus(simKey, 0);
		int latestRun = (job0 == null) ? -1 : runOf(job0.getTaskID());
		if (run < latestRun) {
			// an older run: stopping it must not touch the newer one (onStopRequest and killJobs act on the simulation)
			complete(request, SimRunRequest.State.ACCEPTED, null, null, "run " + run + " is not the latest run (" + latestRun + "); nothing to stop");
			return;
		}
		if (run > latestRun) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_NOT_FOUND, "run " + run + " does not exist");
			return;
		}
		if (!job0.getServerID().equals(VCellServerID.getSystemServerID())) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_WRONG_SITE, "run " + run + " belongs to site " + job0.getServerID());
			return;
		}
		// the latest run of this site: exactly what RPC stop does, whether or not a job is still active
		User owner = simRep.getOwner();
		stopAction.stop(owner, new VCSimulationIdentifier(simKey, owner));
		complete(request, SimRunRequest.State.ACCEPTED, null, null, "stopped");
	}

	private boolean isAdmin(User owner) throws DataAccessException, SQLException {
		SpecialUser specialUser = simulationDatabase.getUser(owner.getName());
		return Arrays.asList(specialUser.getMySpecials()).contains(SpecialUser.SPECIAL_CLAIM.admins);
	}

	/**
	 * Records the decision. A false result means the row is missing or was decided differently (e.g. a start cancelled
	 * by a stop while it was being processed). It is logged and the request is not acted on again: it is no longer
	 * PENDING, so no later poll returns it.
	 */
	private boolean complete(SimRunRequest request, SimRunRequest.State state, Integer runID, String problem, String detail)
			throws SQLException, DataAccessException {
		boolean decided = store.completeSimRunRequest(request.id(), state, runID, problem, detail);
		if (decided) {
			if (lg.isDebugEnabled()) {
				lg.debug("run request {} ({} of simulation {}) {}{}{}: {}", request.id(), request.kind(), request.simKey(), state,
						runID == null ? "" : " run " + runID, problem == null ? "" : " " + problem, detail);
			}
		} else {
			lg.warn("run request {} ({} of simulation {}) could not be recorded as {}{}{}: it is missing or was already decided"
							+ " differently; it is not acted on again", request.id(), request.kind(), request.simKey(), state,
					runID == null ? "" : " run " + runID, problem == null ? "" : " " + problem);
		}
		return decided;
	}

	private static String describe(List<StatusMessage> statusMessages) {
		if (statusMessages == null || statusMessages.isEmpty()) {
			return "no status";
		}
		StatusMessage first = statusMessages.get(0);
		SimulationJobStatus status = first.getJobStatus();
		return status == null ? "no status" : status.getSchedulerStatus().getDescription() + ": " + status.getSimulationMessage().getDisplayMessage();
	}
}
