package org.vcell.restq.apiclient;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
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
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.util.List;

/**
 * A v1 stop holds against sched's job-status cache (docs/sched-status-guard-proposal.md, change A).
 * Before that change this was a characterization test (#2281) and the cache-on case ended RUNNING:
 * sched's cached RUNNING overwrote the v1 STOPPED.
 *
 * <p>Since step 2c (docs/sched-run-request-proposal.md §3.8) a v1 start or stop only records a request, and
 * sched writes every job row. Two processes share one database: vcell-rest (the real
 * {@link SimulationRestService}) and sched ({@link SchedStandIn}: the real RunRequestProcessor and engine over
 * its own {@link SimulationDatabaseDirect} with the cache on, as sched builds it). The scenario: v1 starts the
 * simulation and sched carries the start out; sched receives a worker progress event (RUNNING, now in sched's
 * cache); v1 stops it and sched carries the stop out (STOPPED, written through sched's cache); sched receives
 * the solver's next progress event. Because sched itself writes STOPPED, its cache can no longer hold a stale
 * RUNNING, so the event is discarded without the refused write the cache-on case used to need.
 *
 * <p>The same scenario with sched's cache off must end the same way. Two more cases cover the dispatch race:
 * sched's dispatch pass reads a WAITING job, a v1 stop is recorded, sched dispatches. The dispatch now succeeds
 * (nothing was written under it), and sched's next pass stops the dispatched job and kills its batch job.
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
				"sched's cached RUNNING must not overwrite the v1 stop");
	}

	@Test
	public void withoutSchedsCache_theV1StopHolds() throws Exception {
		SchedulerStatus finalStatus = runScenario(false);
		Assertions.assertEquals(SchedulerStatus.STOPPED, finalStatus,
				"with no cache sched reads STOPPED, discards the progress event, and the stop holds");
	}

	@Test
	public void aV1StopRecordedDuringADispatchStopsTheDispatchedJob() throws Exception {
		SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);
		SimulationDatabaseDirect uncachedReader = uncachedReader();

		simulationRestService.startSimulation(simKey.toString(), owner);
		Assertions.assertEquals(1, sched.processRunRequests(), "sched carries out the start");
		// sched's dispatch pass reads the job as WAITING ...
		SimulationJobStatus waiting = sched.schedDb.getLatestSimulationJobStatus(simKey, 0);
		Assertions.assertEquals(SchedulerStatus.WAITING, waiting.getSchedulerStatus());
		Simulation simulation = sched.schedDb.getSimulation(owner, simKey);
		// ... v1 records a stop, which writes no job row ...
		simulationRestService.stopSimulation(simKey.toString(), owner);
		Assertions.assertEquals(SchedulerStatus.WAITING, latest(uncachedReader), "v1 wrote no job row");
		// ... so sched's dispatch from what it read succeeds ...
		dispatch(sched, simulation, waiting);
		Assertions.assertEquals(SchedulerStatus.DISPATCHED, latest(uncachedReader));
		// ... and its next pass stops the dispatched job and kills its batch job
		Assertions.assertEquals(1, sched.processRunRequests(), "sched carries out the stop");
		Assertions.assertEquals(SchedulerStatus.STOPPED, latest(uncachedReader));
		Assertions.assertEquals(List.of(), sched.killJobsCalls, "the stop succeeded: no broad kill (#2442)");
		Assertions.assertEquals(List.of(List.of(sched.jobNameOfLatestTask(simKey, 0))), sched.killJobsNamedCalls,
				"the dispatched task's batch job, by exact name");
	}

	/**
	 * Change E of docs/sched-stop-robustness-proposal.md, with sched's real cache: after a v1 stop recorded during a
	 * dispatch, the task went out and its solver keeps reporting until the kill lands. What the ZombieKiller reads,
	 * cache-first, must be the STOPPED row of that very task, because that is what makes it kill the solver at its
	 * next pass (the kill decision itself is covered in vcell-server's ZombieKillerStoppedJobTest).
	 */
	@Test
	public void afterTheDispatchRaceSchedsCachedReadShowsTheTaskStoppedWhileItsSolverReports() throws Exception {
		SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);

		simulationRestService.startSimulation(simKey.toString(), owner);
		sched.processRunRequests();
		SimulationJobStatus waiting = sched.schedDb.getLatestSimulationJobStatus(simKey, 0);
		Simulation simulation = sched.schedDb.getSimulation(owner, simKey);
		simulationRestService.stopSimulation(simKey.toString(), owner);
		dispatch(sched, simulation, waiting);
		sched.processRunRequests();

		// the task went out: its solver starts and keeps reporting, and every event is ignored
		for (double p : new double[]{0.1, 0.2, 0.3}) {
			sched.engine.onWorkerEvent(progressEvent(waiting.getTaskID(), p), sched.schedDb, SchedStandIn.discardingSession());
		}

		SimulationJobStatus zombieKillersView = sched.schedDb.getLatestSimulationJobStatus(simKey, 0);
		Assertions.assertEquals(SchedulerStatus.STOPPED, zombieKillersView.getSchedulerStatus(),
				"sched's cache-first read must not show a stale WAITING or RUNNING");
		Assertions.assertEquals(waiting.getTaskID(), zombieKillersView.getTaskID(), "the same task the solver runs");
		Assertions.assertNotNull(zombieKillersView.getSimulationExecutionStatus(),
				"so the ZombieKiller takes the done branch, where change E kills a STOPPED task at once");
	}

	private SchedulerStatus runScenario(boolean schedCache) throws Exception {
		// sched's request processing goes through sched's own cached database; with schedCache off, the worker
		// events go through an uncached one
		SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);
		SimulationDatabaseDirect eventDb = schedCache ? sched.schedDb : uncachedReader();
		SimulationDatabaseDirect uncachedReader = uncachedReader();
		VCMessageSession session = SchedStandIn.discardingSession();

		// 1. v1 start (vcell-rest) records a request; sched carries it out: one job, WAITING
		Assertions.assertTrue(simulationRestService.startSimulation(simKey.toString(), owner).isEmpty());
		Assertions.assertNull(uncachedReader.getLatestSimulationJobStatus(simKey, 0), "v1 writes no job row");
		Assertions.assertEquals(1, sched.processRunRequests());
		int taskID = uncachedReader.getLatestSimulationJobStatus(simKey, 0).getTaskID();
		Assertions.assertEquals(SchedulerStatus.WAITING, latest(uncachedReader));

		// 2. sched: the solver reports progress -> RUNNING (and, with the cache on, cached as RUNNING)
		sched.engine.onWorkerEvent(progressEvent(taskID, 0.25), eventDb, session);
		Assertions.assertEquals(SchedulerStatus.RUNNING, latest(uncachedReader), "precondition: sched wrote RUNNING");

		// 3. v1 stop (vcell-rest) records a request; sched carries it out: STOPPED, and the batch job is killed
		Assertions.assertTrue(simulationRestService.stopSimulation(simKey.toString(), owner).isEmpty());
		Assertions.assertEquals(SchedulerStatus.RUNNING, latest(uncachedReader), "v1 writes no job row");
		Assertions.assertEquals(1, sched.processRunRequests());
		Assertions.assertEquals(SchedulerStatus.STOPPED, latest(uncachedReader), "precondition: sched wrote STOPPED");
		Assertions.assertEquals(List.of(), sched.killJobsCalls, "the stop succeeded: no broad kill (#2442)");
		Assertions.assertEquals(List.of(List.of(sched.jobNameOfLatestTask(simKey, 0))), sched.killJobsNamedCalls,
				"the running task's batch job, by exact name");

		// 4. sched: the solver reports progress again before the kill lands. Sched wrote STOPPED itself, so with
		// or without the cache it reads STOPPED and discards the event without a write.
		sched.engine.onWorkerEvent(progressEvent(taskID, 0.50), eventDb, session);
		return latest(uncachedReader);
	}

	private SimulationDatabaseDirect uncachedReader() throws Exception {
		return new SimulationDatabaseDirect(new AdminDBTopLevel(agroalConnectionFactory),
				new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory()), false);
	}

	private static void dispatch(SchedStandIn sched, Simulation simulation, SimulationJobStatus waiting) throws Exception {
		String prevMin = PropertyLoader.getProperty(PropertyLoader.htcMinMemoryMB, null);
		String prevMax = PropertyLoader.getProperty(PropertyLoader.htcMaxMemoryMB, null);
		PropertyLoader.setProperty(PropertyLoader.htcMinMemoryMB, "100");
		PropertyLoader.setProperty(PropertyLoader.htcMaxMemoryMB, "100000");
		try {
			sched.engine.onDispatch(simulation, waiting, sched.schedDb, SchedStandIn.discardingSession());
		} finally {
			if (prevMin != null) PropertyLoader.setProperty(PropertyLoader.htcMinMemoryMB, prevMin);
			if (prevMax != null) PropertyLoader.setProperty(PropertyLoader.htcMaxMemoryMB, prevMax);
		}
	}

	private SchedulerStatus latest(SimulationDatabaseDirect reader) throws Exception {
		return reader.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus();
	}

	private WorkerEvent progressEvent(int taskID, double progress) {
		return new WorkerEvent(WorkerEvent.JOB_PROGRESS, this, new VCSimulationIdentifier(simKey, owner), 0,
				"characterization-host", taskID, progress, progress, SimulationMessage.workerProgress(progress));
	}
}
