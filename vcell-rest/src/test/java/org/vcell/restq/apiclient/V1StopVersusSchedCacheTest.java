package org.vcell.restq.apiclient;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.message.server.dispatcher.SimulationStateMachine;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.Simulations.StatusMessage;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.lang.reflect.Proxy;
import java.util.ArrayList;

/**
 * A v1 stop holds against sched's job-status cache (docs/sched-status-guard-proposal.md, change A).
 * Before that change this was a characterization test (#2281) and the cache-on case ended RUNNING:
 * sched's cached RUNNING overwrote the v1 STOPPED.
 *
 * <p>Two processes share one database: vcell-rest (the real {@link SimulationRestService}, v1 start
 * and stop) and sched, played here by the real vcell-server {@link SimulationStateMachine} over its
 * own {@link SimulationDatabaseDirect} with the cache on, exactly as sched builds it. The scenario:
 * v1 starts the simulation; sched receives a worker progress event (RUNNING, now in sched's cache);
 * v1 stops it (STOPPED in the database); sched receives the solver's next progress event.
 *
 * <p>The same scenario with sched's cache off must end the same way. A third case covers the race
 * that exists even without the cache: sched's dispatch pass reads a WAITING job, v1 stops it, then
 * sched writes DISPATCHED.
 */
@QuarkusTest
public class V1StopVersusSchedCacheTest {

	@Inject
	AgroalConnectionFactory agroalConnectionFactory;

	@Inject
	BioModelRestService bioModelRestService;

	@Inject
	SimulationRestService simulationRestService;

	private static String previousServerID;
	private static boolean previousMongoEnabled;

	private final User owner = TestEndpointUtils.administratorUser;
	private KeyValue simKey;

	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
		previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
		PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");
		previousMongoEnabled = VCMongoMessage.enabled;
		VCMongoMessage.enabled = false;
	}

	@AfterAll
	public static void restoreConfig() {
		if (previousServerID != null) PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
		VCMongoMessage.enabled = previousMongoEnabled;
	}

	@BeforeEach
	public void saveModel() throws Exception {
		String xml = XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel());
		BioModel saved = bioModelRestService.save(owner, xml, null, null);
		BioModelRep rep = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner);
		simKey = rep.getSimKeyList()[0];
	}

	@AfterEach
	public void cleanup() throws Exception {
		TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
	}

	@Test
	public void withSchedsCache_aV1StopHoldsAgainstTheNextProgressEvent() throws Exception {
		SchedulerStatus finalStatus = runScenario(true);
		Assertions.assertEquals(SchedulerStatus.STOPPED, finalStatus,
				"sched's cached RUNNING must not overwrite the v1 STOPPED");
	}

	@Test
	public void withoutSchedsCache_theV1StopHolds() throws Exception {
		SchedulerStatus finalStatus = runScenario(false);
		Assertions.assertEquals(SchedulerStatus.STOPPED, finalStatus,
				"with no cache sched reads STOPPED, discards the progress event, and the stop holds");
	}

	@Test
	public void aDispatchThatLosesTheRaceToAV1StopLeavesTheJobStopped() throws Exception {
		SimulationDatabaseDirect schedDb = new SimulationDatabaseDirect(new AdminDBTopLevel(agroalConnectionFactory),
				new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory()), true);
		SimulationDatabaseDirect uncachedReader = new SimulationDatabaseDirect(new AdminDBTopLevel(agroalConnectionFactory),
				new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory()), false);
		SimulationStateMachine sched = new SimulationStateMachine(simKey, 0);

		simulationRestService.startSimulation(simKey.toString(), owner);
		// sched's dispatch pass reads the job as WAITING ...
		SimulationJobStatus waiting = schedDb.getLatestSimulationJobStatus(simKey, 0);
		Assertions.assertEquals(SchedulerStatus.WAITING, waiting.getSchedulerStatus());
		Simulation simulation = schedDb.getSimulation(owner, simKey);
		// ... v1 stops it ...
		simulationRestService.stopSimulation(simKey.toString(), owner);
		// ... and sched dispatches from what it read
		String prevMin = PropertyLoader.getProperty(PropertyLoader.htcMinMemoryMB, null);
		String prevMax = PropertyLoader.getProperty(PropertyLoader.htcMaxMemoryMB, null);
		PropertyLoader.setProperty(PropertyLoader.htcMinMemoryMB, "100");
		PropertyLoader.setProperty(PropertyLoader.htcMaxMemoryMB, "100000");
		try {
			Assertions.assertThrows(UpdateSynchronizationException.class,
					() -> sched.onDispatch(simulation, waiting, schedDb, discardingSession()),
					"the DISPATCHED write must be refused");
		} finally {
			if (prevMin != null) PropertyLoader.setProperty(PropertyLoader.htcMinMemoryMB, prevMin);
			if (prevMax != null) PropertyLoader.setProperty(PropertyLoader.htcMaxMemoryMB, prevMax);
		}
		Assertions.assertEquals(SchedulerStatus.STOPPED, latest(uncachedReader));
	}

	/**
	 * Change E of docs/sched-stop-robustness-proposal.md, with sched's real cache: after a dispatch loses the race to
	 * a v1 stop, the task was sent anyway and its solver keeps reporting. What the ZombieKiller reads, cache-first,
	 * must be the STOPPED row of that very task, because that is what makes it kill the solver at its next pass (the
	 * kill decision itself is covered in vcell-server's ZombieKillerStoppedJobTest).
	 */
	@Test
	public void afterTheDispatchRaceSchedsCachedReadShowsTheTaskStoppedWhileItsSolverReports() throws Exception {
		SimulationDatabaseDirect schedDb = new SimulationDatabaseDirect(new AdminDBTopLevel(agroalConnectionFactory),
				new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory()), true);
		SimulationStateMachine sched = new SimulationStateMachine(simKey, 0);

		simulationRestService.startSimulation(simKey.toString(), owner);
		SimulationJobStatus waiting = schedDb.getLatestSimulationJobStatus(simKey, 0);
		Simulation simulation = schedDb.getSimulation(owner, simKey);
		simulationRestService.stopSimulation(simKey.toString(), owner);
		String prevMin = PropertyLoader.getProperty(PropertyLoader.htcMinMemoryMB, null);
		String prevMax = PropertyLoader.getProperty(PropertyLoader.htcMaxMemoryMB, null);
		PropertyLoader.setProperty(PropertyLoader.htcMinMemoryMB, "100");
		PropertyLoader.setProperty(PropertyLoader.htcMaxMemoryMB, "100000");
		try {
			Assertions.assertThrows(UpdateSynchronizationException.class,
					() -> sched.onDispatch(simulation, waiting, schedDb, discardingSession()));
		} finally {
			if (prevMin != null) PropertyLoader.setProperty(PropertyLoader.htcMinMemoryMB, prevMin);
			if (prevMax != null) PropertyLoader.setProperty(PropertyLoader.htcMaxMemoryMB, prevMax);
		}

		// the task went out anyway: its solver starts and keeps reporting, and every event is ignored
		for (double p : new double[]{0.1, 0.2, 0.3}) {
			sched.onWorkerEvent(progressEvent(waiting.getTaskID(), p), schedDb, discardingSession());
		}

		SimulationJobStatus zombieKillersView = schedDb.getLatestSimulationJobStatus(simKey, 0);
		Assertions.assertEquals(SchedulerStatus.STOPPED, zombieKillersView.getSchedulerStatus(),
				"sched's cache-first read must not show a stale WAITING or RUNNING");
		Assertions.assertEquals(waiting.getTaskID(), zombieKillersView.getTaskID(), "the same task the solver runs");
		Assertions.assertNotNull(zombieKillersView.getSimulationExecutionStatus(),
				"so the ZombieKiller takes the done branch, where change E kills a STOPPED task at once");
	}

	private SchedulerStatus runScenario(boolean schedCache) throws Exception {
		SimulationDatabaseDirect schedDb = new SimulationDatabaseDirect(new AdminDBTopLevel(agroalConnectionFactory),
				new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory()), schedCache);
		SimulationDatabaseDirect uncachedReader = new SimulationDatabaseDirect(new AdminDBTopLevel(agroalConnectionFactory),
				new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory()), false);
		SimulationStateMachine sched = new SimulationStateMachine(simKey, 0);
		VCMessageSession session = discardingSession();

		// 1. v1 start (vcell-rest): one job, WAITING
		ArrayList<StatusMessage> started = simulationRestService.startSimulation(simKey.toString(), owner);
		Assertions.assertEquals(1, started.size());
		int taskID = started.get(0).jobStatus().fieldTaskID();
		Assertions.assertEquals(SchedulerStatus.WAITING, latest(uncachedReader));

		// 2. sched: the solver reports progress -> RUNNING (and, with the cache on, cached as RUNNING)
		sched.onWorkerEvent(progressEvent(taskID, 0.25), schedDb, session);
		Assertions.assertEquals(SchedulerStatus.RUNNING, latest(uncachedReader), "precondition: sched wrote RUNNING");

		// 3. v1 stop (vcell-rest): STOPPED in the database
		simulationRestService.stopSimulation(simKey.toString(), owner);
		Assertions.assertEquals(SchedulerStatus.STOPPED, latest(uncachedReader), "precondition: v1 wrote STOPPED");

		// 4. sched: the solver, which nobody told to stop, reports progress again. With the cache on, sched
		// still holds RUNNING, so it tries to write; the database refuses (the row is done) and sched drops
		// its stale entry. With the cache off, sched reads STOPPED and discards the event as before.
		if (schedCache) {
			Assertions.assertThrows(UpdateSynchronizationException.class,
					() -> sched.onWorkerEvent(progressEvent(taskID, 0.50), schedDb, session));
			// the stale entry is gone: the next event reads STOPPED and is discarded without a write
			sched.onWorkerEvent(progressEvent(taskID, 0.75), schedDb, session);
		} else {
			sched.onWorkerEvent(progressEvent(taskID, 0.50), schedDb, session);
		}
		return latest(uncachedReader);
	}

	private SchedulerStatus latest(SimulationDatabaseDirect reader) throws Exception {
		return reader.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus();
	}

	private WorkerEvent progressEvent(int taskID, double progress) {
		return new WorkerEvent(WorkerEvent.JOB_PROGRESS, this, new VCSimulationIdentifier(simKey, owner), 0,
				"characterization-host", taskID, progress, progress, SimulationMessage.workerProgress(progress));
	}

	/** Sched publishes each status on the client topic; this test has no broker, so the messages go nowhere. */
	private static VCMessageSession discardingSession() {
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
