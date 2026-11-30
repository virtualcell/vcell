package org.vcell.restq.apiclient;

import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.message.server.dispatcher.SimulationDispatcherEngine;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * Plays sched in vcell-rest's tests: sched's real engine ({@link SimulationDispatcherEngine} of vcell-server) over
 * its own {@link SimulationDatabaseDirect} with the job-status cache on, as sched builds it, sharing the test's
 * database with vcell-rest.
 *
 * <p>{@link #processRunRequests()} carries out this site's PENDING run requests the way
 * docs/sched-run-request-proposal.md §3.2 says sched's request processor (build step 2b, not on master yet) does:
 * START (not-found, the §3.4 "already carried out" check, simulation-running, then the engine's
 * {@code onStartRequest}) and STOP (an older run is a no-op; otherwise the engine's {@code onStopRequest} and one
 * {@code killJobs("_<simKey>_")}, recorded in {@link #killJobsCalls}). It leaves out what single-site tests can't
 * reach (wrong-site, the per-scan limit, which vcell-rest refuses up front and the engine checks again). It is a
 * test double, not the processor: once 2b lands, these tests can drive the real one instead.
 */
final class SchedStandIn {

	private static final int RUN_SHIFT = 4;

	final SimulationDispatcherEngine engine = new SimulationDispatcherEngine();
	final SimulationDatabaseDirect schedDb;
	private final AdminDBTopLevel adminDb;
	private final DatabaseServerImpl databaseServer;
	/** The job-name substrings sched's {@code htcProxy.killJobs} was called with, in order. */
	final List<String> killJobsCalls = new ArrayList<>();

	SchedStandIn(AgroalConnectionFactory connectionFactory) throws Exception {
		adminDb = new AdminDBTopLevel(connectionFactory);
		databaseServer = new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory());
		schedDb = new SimulationDatabaseDirect(adminDb, databaseServer, true);
	}

	/** One pass of the processor: decides this site's PENDING requests in id order. Returns how many it read. */
	int processRunRequests() throws Exception {
		List<SimRunRequest> requests = adminDb.getPendingSimRunRequests(VCellServerID.getSystemServerID(), 50);
		for (SimRunRequest request : requests) {
			if (request.kind() == SimRunRequest.Kind.START) {
				start(request);
			} else {
				stop(request);
			}
		}
		return requests.size();
	}

	private void start(SimRunRequest request) throws Exception {
		KeyValue simKey = request.simKey();
		SimulationRep rep = databaseServer.getSimulationRep(simKey);
		if (rep == null) {
			complete(request, SimRunRequest.State.REJECTED, null, "not-found");
			return;
		}
		User owner = rep.getOwner();
		SimulationJobStatus job0 = schedDb.getLatestSimulationJobStatus(simKey, 0);
		int baseRun = request.baseTaskID() < 0 ? -1 : request.baseTaskID() >> RUN_SHIFT;
		if (job0 != null && (job0.getTaskID() >> RUN_SHIFT) > baseRun) {
			complete(request, SimRunRequest.State.ACCEPTED, job0.getTaskID() >> RUN_SHIFT, null);
			return;
		}
		for (int jobIndex = 0; jobIndex < rep.getScanCount(); jobIndex++) {
			SimulationJobStatus latest = schedDb.getLatestSimulationJobStatus(simKey, jobIndex);
			if (latest != null && !latest.getSchedulerStatus().isDone()) {
				complete(request, SimRunRequest.State.REJECTED, null, "simulation-running");
				return;
			}
		}
		try {
			engine.onStartRequest(new VCSimulationIdentifier(simKey, owner), owner, rep.getScanCount(), schedDb,
					discardingSession(), discardingSession());
		} catch (RuntimeException runningAlready) {
			complete(request, SimRunRequest.State.REJECTED, null, "simulation-running");
			return;
		}
		complete(request, SimRunRequest.State.ACCEPTED, schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID() >> RUN_SHIFT, null);
	}

	private void stop(SimRunRequest request) throws Exception {
		KeyValue simKey = request.simKey();
		SimulationJobStatus job0 = schedDb.getLatestSimulationJobStatus(simKey, 0);
		if (job0 != null && request.runID() < (job0.getTaskID() >> RUN_SHIFT)) {
			complete(request, SimRunRequest.State.ACCEPTED, null, null); // an older run: leave the newer one alone
			return;
		}
		User owner = databaseServer.getSimulationRep(simKey).getOwner();
		engine.onStopRequest(new VCSimulationIdentifier(simKey, owner), owner, schedDb, discardingSession());
		killJobsCalls.add("_" + simKey + "_");
		complete(request, SimRunRequest.State.ACCEPTED, null, null);
	}

	private void complete(SimRunRequest request, SimRunRequest.State state, Integer runID, String problem) throws Exception {
		if (!adminDb.completeSimRunRequest(request.id(), state, runID, problem, null, true)) {
			throw new IllegalStateException("request " + request.id() + " was decided by someone else");
		}
	}

	/** Sched publishes each status on the client topic; the tests have no broker, so the messages go nowhere. */
	static VCMessageSession discardingSession() {
		VCMessage message = (VCMessage) Proxy.newProxyInstance(VCMessage.class.getClassLoader(),
				new Class<?>[]{VCMessage.class}, (p, m, a) -> defaultFor(m.getReturnType()));
		return (VCMessageSession) Proxy.newProxyInstance(VCMessageSession.class.getClassLoader(),
				new Class<?>[]{VCMessageSession.class},
				(p, m, a) -> VCMessage.class.isAssignableFrom(m.getReturnType()) ? message : defaultFor(m.getReturnType()));
	}

	private static Object defaultFor(Class<?> type) {
		if (!type.isPrimitive() || type == void.class) return null;
		if (type == boolean.class) return false;
		if (type == char.class) return '\0';
		if (type == long.class) return 0L;
		if (type == float.class) return 0f;
		if (type == double.class) return 0d;
		if (type == byte.class) return (byte) 0;
		if (type == short.class) return (short) 0;
		return 0;
	}
}
