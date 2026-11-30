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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 *   <li>An exception in one request leaves that row PENDING for the next pass and never ends the pass. It is logged
 *       with a stack trace at most once per hour per request. A request that can never be carried out (malformed,
 *       or of a kind this sched does not know) is REJECTED internal-error instead of staying PENDING.</li>
 *   <li>A START is ACCEPTED only with a complete run of this site (every job of the scan); a partial run is stopped and
 *       the request REJECTED internal-error.</li>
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
	/**
	 * How long a partial run that another process may still be inserting (a second sched in a rolling restart) is
	 * given before it is treated as abandoned, stopped, and its request REJECTED. Inserting a scan's rows takes
	 * seconds; a crash mid-insert leaves the run partial for good.
	 */
	static final long INCOMPLETE_RUN_GRACE_MS = 2L * 60L * 1000L;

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
	/** {@link #INCOMPLETE_RUN_GRACE_MS}; tests set it to 0 */
	long incompleteRunGraceMs = INCOMPLETE_RUN_GRACE_MS;
	/** when a poll failure was last logged, or null if never */
	private Long lastPollFailureLogMillis = null;
	private boolean pollFailing = false;
	/** per PENDING request: when its last failure was logged (failures are logged at most once per hour per request) */
	private final Map<KeyValue, Long> lastRequestFailureLog = new HashMap<>();
	/** per PENDING request: when this sched first saw its run incomplete while another process may still be creating it */
	private final Map<KeyValue, Long> incompleteRunFirstSeen = new HashMap<>();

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
		// forget requests that are no longer PENDING (decided, or deleted with their simulation)
		Set<KeyValue> pending = new HashSet<>();
		for (SimRunRequest request : requests) {
			pending.add(request.id());
		}
		lastRequestFailureLog.keySet().retainAll(pending);
		incompleteRunFirstSeen.keySet().retainAll(pending);

		for (SimRunRequest request : requests) {
			try {
				switch (request.kind()) {
					case START -> processStart(request);
					case STOP -> processStop(request);
					default -> reject(request, "this sched does not know the request kind (written by a newer writer?)");
				}
			} catch (Exception e) {
				logRequestFailure(request, e);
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

	/** A request that failed stays PENDING; its failure is logged with a stack trace at most once per hour. */
	private void logRequestFailure(SimRunRequest request, Exception e) {
		long now = clock.getAsLong();
		Long last = lastRequestFailureLog.get(request.id());
		String message = "run request " + request.id() + " (" + request.kind() + " of simulation " + request.simKey()
				+ ") failed; it stays PENDING for the next pass";
		if (last == null || now - last >= POLL_FAILURE_LOG_INTERVAL_MS) {
			lg.error(message + " (logged at most once per hour per request)", e);
			lastRequestFailureLog.put(request.id(), now);
		} else if (lg.isDebugEnabled()) {
			lg.debug(message + ": " + e.getMessage());
		}
	}

	/** The run of a task id: the task id without its low four bits (the retry counter, SimulationStatus). */
	static int runOf(int taskID) {
		return taskID >> 4;
	}

	private static boolean isThisSite(SimulationJobStatus job) {
		return job.getServerID().equals(VCellServerID.getSystemServerID());
	}

	private void processStart(SimRunRequest request) throws Exception {
		KeyValue simKey = request.simKey();
		if (request.baseTaskID() == null) {
			reject(request, "START request without baseTaskID");
			return;
		}
		int baseRun = runOf(request.baseTaskID());

		// 1. the simulation must exist
		SimulationRep simRep = simulationDatabase.getSimulationRep(simKey);
		if (simRep == null) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_NOT_FOUND, "simulation " + simKey + " not found");
			return;
		}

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

		// 5. the engine's existing start, exactly as RPC start calls it, with the owner as the acting user (§3.3). The
		// database is wrapped only to count the rows this start inserts.
		VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
		InsertCountingSimulationDatabase counting = new InsertCountingSimulationDatabase(simulationDatabase);
		List<StatusMessage> statusMessages;
		try {
			statusMessages = simDispatcherEngine.onStartRequest(vcSimID, owner, scanCount, counting,
					dispatcherQueueSession, dispatcherQueueSession);
		} catch (Exception e) {
			if (counting.getInserted() > 0) {
				// the engine failed after inserting rows: the run in the table is this start's own, possibly partial
				lg.warn("start request {} of simulation {}: the engine failed after inserting {} of {} jobs: {}",
						request.id(), simKey, counting.getInserted(), scanCount, e.getMessage());
				SimulationJobStatus job0 = simulationDatabase.getLatestSimulationJobStatus(simKey, 0);
				acceptRun(request, simRep, runOf(job0.getTaskID()), true);
				return;
			}
			// 6. the engine refused before inserting anything: another start (RPC, or a second sched during a rolling
			// restart) got there first, or its insert hit sim_job_task_unique. Decide again from what is stored now.
			if (decideFromExistingRuns(request, simRep, baseRun)) {
				lg.info("start request {} of simulation {} decided after the engine refused it: {}", request.id(), simKey, e.getMessage());
				return;
			}
			throw e;
		}
		SimulationJobStatus job0 = simulationDatabase.getLatestSimulationJobStatus(simKey, 0);
		if (counting.getInserted() == 0 || job0 == null || runOf(job0.getTaskID()) <= baseRun || !isThisSite(job0)) {
			// The engine created no run of this site. It refuses some starts without throwing: it sends an unstored
			// FAILED status and inserts nothing (simulation unreadable, per-scan limit). Job 0's latest run is then the
			// previous one, which must not be recorded as this start's run.
			rejectStartTheEngineRefused(request, simKey, baseRun, describe(statusMessages));
			return;
		}
		acceptRun(request, simRep, runOf(job0.getTaskID()), true);
	}

	/**
	 * Records an accepted START with run {@code run} of this site, after checking that the run is complete: every job
	 * of the scan has a task of that run on this site. A partial run (the engine failed midway, or a sched crashed while
	 * inserting) is stopped and the request is REJECTED internal-error.
	 *
	 * @param createdHere true if this processor's own engine call inserted the run's rows. A partial run created by
	 *                    another process may still be being inserted (a second sched in a rolling restart), so it is
	 *                    only stopped after it has stayed partial for {@link #incompleteRunGraceMs}; until then the
	 *                    request stays PENDING.
	 */
	private void acceptRun(SimRunRequest request, SimulationRep simRep, int run, boolean createdHere) throws Exception {
		KeyValue simKey = request.simKey();
		User owner = simRep.getOwner();
		VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
		int scanCount = simRep.getScanCount();
		int jobsOfRun = 0;
		for (int jobIndex = 0; jobIndex < scanCount; jobIndex++) {
			SimulationJobStatus job = simulationDatabase.getLatestSimulationJobStatus(simKey, jobIndex);
			if (job != null && runOf(job.getTaskID()) == run && isThisSite(job)) {
				jobsOfRun++;
			}
		}
		if (jobsOfRun < scanCount) {
			if (!createdHere) {
				long now = clock.getAsLong();
				Long firstSeen = incompleteRunFirstSeen.putIfAbsent(request.id(), now);
				if (firstSeen == null) {
					firstSeen = now;
				}
				if (now - firstSeen < incompleteRunGraceMs) {
					throw new IllegalStateException("run " + run + " has " + jobsOfRun + " of " + scanCount
							+ " jobs; waiting for the process that creates it");
				}
			}
			lg.warn("start request {} of simulation {}: run {} has only {} of {} jobs; stopping it", request.id(), simKey, run, jobsOfRun, scanCount);
			stopAction.stop(owner, vcSimID); // if this fails the request stays PENDING and the next pass tries again
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_INTERNAL_ERROR,
					"run " + run + " was created with " + jobsOfRun + " of " + scanCount + " jobs and was stopped");
			return;
		}
		if (!complete(request, SimRunRequest.State.ACCEPTED, run, null, "run " + run)) {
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
	 * carrying it out. The run is then stopped because the request was cancelled: vcell-rest's STOP, if it recorded one,
	 * targets the run that was latest before this one, and it records none for a simulation that never ran. Any other
	 * decision is left as it is.
	 */
	private void stopRunIfCancelled(SimRunRequest request, VCSimulationIdentifier vcSimID, User owner, int run) throws Exception {
		SimRunRequest stored = store.getSimRunRequest(request.id());
		if (stored != null && stored.state() == SimRunRequest.State.REJECTED && PROBLEM_CANCELLED.equals(stored.problem())) {
			lg.warn("start request {} of simulation {} was cancelled while sched carried it out; stopping run {}",
					request.id(), request.simKey(), run);
			try {
				stopAction.stop(owner, vcSimID);
			} catch (Exception e) {
				// the request is decided, so nothing retries this: the run may still be dispatched
				lg.error("start request " + request.id() + " of simulation " + request.simKey() + " was cancelled, but stopping run "
						+ run + " failed; the run may still be dispatched", e);
			}
		}
	}

	/**
	 * START steps 2 and 3, over every job of the scan. A job with a run newer than the request's base run means a run
	 * was started since the request was recorded: by this site, the request is carried out with that run (§3.4, also
	 * when another sched is still inserting it); by another site, it is REJECTED simulation-running. Otherwise, an
	 * active job of the latest run, on any site, rejects the start.
	 *
	 * @return true if the request was decided
	 */
	private boolean decideFromExistingRuns(SimRunRequest request, SimulationRep simRep, int baseRun) throws Exception {
		KeyValue simKey = request.simKey();
		int scanCount = simRep.getScanCount();
		for (int jobIndex = 0; jobIndex < scanCount; jobIndex++) {
			SimulationJobStatus job = simulationDatabase.getLatestSimulationJobStatus(simKey, jobIndex);
			if (job == null) {
				continue;
			}
			int run = runOf(job.getTaskID());
			if (run > baseRun) {
				if (isThisSite(job)) {
					acceptRun(request, simRep, run, false);
				} else {
					complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_SIMULATION_RUNNING,
							"run " + run + " was started on site " + job.getServerID());
				}
				return true;
			}
			if (!job.getSchedulerStatus().isDone()) {
				complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_SIMULATION_RUNNING,
						"job " + jobIndex + " of run " + run + " is " + job.getSchedulerStatus().getDescription()
								+ " on site " + job.getServerID());
				return true;
			}
		}
		return false;
	}

	private void processStop(SimRunRequest request) throws Exception {
		KeyValue simKey = request.simKey();
		if (request.runID() == null || request.runID() < 0) {
			reject(request, "STOP request without a valid runID (" + request.runID() + ")");
			return;
		}
		int run = request.runID();
		SimulationRep simRep = simulationDatabase.getSimulationRep(simKey);
		if (simRep == null) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_NOT_FOUND, "simulation " + simKey + " not found");
			return;
		}
		SimulationJobStatus job0 = simulationDatabase.getLatestSimulationJobStatus(simKey, 0);
		if (job0 == null) {
			reject(request, "STOP of run " + run + " of a simulation that has never run");
			return;
		}
		int latestRun = runOf(job0.getTaskID());
		if (run < latestRun) {
			// an older run: stopping it must not touch the newer one (onStopRequest and killJobs act on the simulation)
			complete(request, SimRunRequest.State.ACCEPTED, null, null, "run " + run + " is not the latest run (" + latestRun + "); nothing to stop");
			return;
		}
		if (run > latestRun) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_NOT_FOUND, "run " + run + " does not exist");
			return;
		}
		if (!isThisSite(job0)) {
			complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_WRONG_SITE, "run " + run + " belongs to site " + job0.getServerID());
			return;
		}
		// the latest run of this site: exactly what RPC stop does, whether or not a job is still active
		User owner = simRep.getOwner();
		stopAction.stop(owner, new VCSimulationIdentifier(simKey, owner));
		complete(request, SimRunRequest.State.ACCEPTED, null, null, "stopped");
	}

	/** A request that can never be carried out (malformed, or of a kind this sched does not know): REJECTED internal-error. */
	private void reject(SimRunRequest request, String detail) throws SQLException, DataAccessException {
		lg.warn("run request {} ({} of simulation {}) rejected: {}", request.id(), request.kind(), request.simKey(), detail);
		complete(request, SimRunRequest.State.REJECTED, null, PROBLEM_INTERNAL_ERROR, detail);
	}

	private boolean isAdmin(User owner) throws DataAccessException, SQLException {
		SpecialUser specialUser = simulationDatabase.getUser(owner.getName());
		return Arrays.asList(specialUser.getMySpecials()).contains(SpecialUser.SPECIAL_CLAIM.admins);
	}

	/**
	 * Records the decision. A false result means the row is missing or was decided differently (e.g. a start cancelled
	 * by a stop while it was being processed). It is logged and the request is not acted on again: it is no longer
	 * PENDING, so no later poll returns it. (The one exception, a cancelled start, is handled by the caller.)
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
