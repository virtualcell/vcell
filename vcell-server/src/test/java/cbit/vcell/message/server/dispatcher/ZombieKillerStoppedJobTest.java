package cbit.vcell.message.server.dispatcher;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.server.htc.HtcJobStatus;
import cbit.vcell.message.server.htc.HtcProxy;
import cbit.vcell.message.server.htc.HtcProxy.HtcJobInfo;
import cbit.vcell.message.server.htc.HtcProxy.SimTaskInfo;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.server.SimulationMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.document.VCellServerID;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cbit.vcell.message.server.dispatcher.DispatcherTestUtils.*;

/**
 * docs/sched-stop-robustness-proposal.md, change E: a solver whose job is STOPPED in the database is killed at the
 * ZombieKiller's next pass, even while it keeps sending worker events. Before, the ZombieKiller waited for 10 minutes
 * without activity, and every worker event (including ignored ones) restarted that clock, so a reporting solver of a
 * stopped job was never killed. That is how a stop landing during dispatch left a solver running. COMPLETED and
 * FAILED jobs keep the 10-minute grace, which is deliberate.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class ZombieKillerStoppedJobTest {

	private static int previousZombieDelay;

	@BeforeAll
	public static void setSystemProperties() {
		DispatcherTestUtils.setRequiredProperties();
		previousZombieDelay = SimulationDispatcher.INITIAL_ZOMBIE_DELAY;
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = 10; // minutes: the scheduled run never fires during the test
	}

	@AfterAll
	public static void restoreSystemProperties() {
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = previousZombieDelay;
		DispatcherTestUtils.restoreRequiredProperties();
	}

	/** Slurm still runs the job's solver (this site's job name). */
	static class SolverStillRunning extends MockHtcProxy {
		final HtcJobInfo solver = new HtcJobInfo(htcJobID, HtcProxy.createHtcSimJobName(new SimTaskInfo(simKey, jobIndex, taskID)));

		SolverStillRunning(MockSimulationDB db) {
			super(null, "htcUser", db);
		}

		@Override
		public Map<HtcJobInfo, HtcJobStatus> getRunningJobs() {
			Map<HtcJobInfo, HtcJobStatus> running = new LinkedHashMap<>();
			running.put(solver, null);
			return running;
		}
	}

	private final MockSimulationDB db = new MockSimulationDB();
	private final SolverStillRunning htc = new SolverStillRunning(db);
	private final SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
			new MockMessagingService(), htc, false);

	private void storedRow(SchedulerStatus status) throws Exception {
		Date now = new Date();
		db.insertSimulationJobStatus(new SimulationJobStatus(VCellServerID.getSystemServerID(), simID, jobIndex, now, status, taskID,
				SimulationMessage.solverStopped("test"), null, new SimulationExecutionStatus(now, "", now, now, false, htcJobID)));
	}

	/** The solver keeps reporting: the event is ignored (the job is done) but still restarts the activity clock. */
	private void solverReports() {
		dispatcher.onWorkerEvent(new WorkerEvent(WorkerEvent.JOB_PROGRESS, simKey, simID, jobIndex, "", taskID, 0.5, 0.5,
				SimulationMessage.workerProgress(0.5)));
	}

	@Test
	public void aStoppedJobsReportingSolverIsKilledAtTheNextPass() throws Exception {
		storedRow(SchedulerStatus.STOPPED);
		solverReports();

		dispatcher.simMonitor.initialZombieKiller.run();

		Assertions.assertEquals(List.of(htc.solver), htc.jobsKilledSafely);
	}

	@Test
	public void aCompletedJobsSolverKeepsTheGrace() throws Exception {
		storedRow(SchedulerStatus.COMPLETED);
		solverReports();

		dispatcher.simMonitor.initialZombieKiller.run();

		Assertions.assertTrue(htc.jobsKilledSafely.isEmpty(), "COMPLETED keeps the deliberate 10-minute grace");
	}

	@Test
	public void aCompletedJobsSolverIsKilledOnceTheGraceHasPassed() throws Exception {
		// positive control: the grace is a delay, not an exemption; without this a removed grace branch would go unnoticed
		storedRow(SchedulerStatus.COMPLETED);
		dispatcher.simDispatcherEngine.getSimulationStateMachine(simKey, jobIndex)
				.setSolverProcessTimestamp(System.currentTimeMillis() - 11 * 60 * 1000L);

		dispatcher.simMonitor.initialZombieKiller.run();

		Assertions.assertEquals(List.of(htc.solver), htc.jobsKilledSafely);
	}

	@Test
	public void aFailedJobsSolverKeepsTheGrace() throws Exception {
		storedRow(SchedulerStatus.FAILED);
		solverReports();

		dispatcher.simMonitor.initialZombieKiller.run();

		Assertions.assertTrue(htc.jobsKilledSafely.isEmpty(), "FAILED keeps the deliberate 10-minute grace");
	}
}
