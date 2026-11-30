package cbit.vcell.message.server.dispatcher;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.message.VCellTopic;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.server.htc.HtcProxy;
import cbit.vcell.message.server.htc.HtcProxy.HtcJobInfo;
import cbit.vcell.message.server.htc.HtcProxy.SimTaskInfo;
import cbit.vcell.message.server.htc.HtcJobStatus;
import cbit.vcell.server.StateInfo;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.solver.server.SimulationMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.document.KeyValue;

import cbit.vcell.server.SimulationExecutionStatus;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static cbit.vcell.message.server.dispatcher.DispatcherTestUtils.*;

/**
 * Change B1 of docs/sched-status-guard-proposal.md, as changed by E of docs/sched-stop-robustness-proposal.md: when
 * sched's status update for a worker event is refused because another process already stopped the job (a v1 stop),
 * sched sends StopSimulation on the service-control topic at once; the ZombieKiller kills the batch job at its next
 * pass.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class SimulationDispatcherExternalStopTest {

	private static int previousZombieDelay;

	@BeforeAll
	public static void setSystemProperties() {
		DispatcherTestUtils.setRequiredProperties();
		// the ZombieKiller would otherwise run at once on its own thread against the same running-job list
		// and kill the target job itself, which is not what is under test (SimulationDispatcherTest does the same)
		previousZombieDelay = SimulationDispatcher.INITIAL_ZOMBIE_DELAY;
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = 10;
	}

	@AfterAll
	public static void restoreSystemProperties() {
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = previousZombieDelay;
		DispatcherTestUtils.restoreRequiredProperties();
	}

	/**
	 * Plays SimulationDatabaseDirect with its cache on: reads return sched's cached (stale) copy until an
	 * update is refused because the stored row is done, which drops the cached copy - as change A does.
	 */
	static class CachedSchedDB extends MockSimulationDB {
		SimulationJobStatus cached;

		@Override
		public SimulationJobStatus getLatestSimulationJobStatus(KeyValue simKey, int jobIndex) throws org.vcell.util.DataAccessException, java.sql.SQLException {
			return cached != null ? cached : super.getLatestSimulationJobStatus(simKey, jobIndex);
		}

		@Override
		public void updateSimulationJobStatus(SimulationJobStatus newStatus, StateInfo stateInfo) throws org.vcell.util.DataAccessException, UpdateSynchronizationException, java.sql.SQLException {
			SimulationJobStatus stored = super.getLatestSimulationJobStatus(newStatus.getVCSimulationIdentifier().getSimulationKey(), newStatus.getJobIndex());
			if (stored != null && stored.getSchedulerStatus().isDone()) {
				cached = null;
				throw new UpdateSynchronizationException("already done: " + stored.getSchedulerStatus());
			}
			super.updateSimulationJobStatus(newStatus, stateInfo);
			cached = newStatus;
		}

		@Override
		public void insertSimulationJobStatus(SimulationJobStatus newStatus) throws org.vcell.util.DataAccessException, java.sql.SQLException {
			super.insertSimulationJobStatus(newStatus);
			cached = newStatus;
		}

		/** another process (vcell-rest) writes the row directly, behind sched's cache */
		void writeBehindTheCache(SchedulerStatus status) throws Exception {
			Date now = new Date();
			super.updateSimulationJobStatus(new SimulationJobStatus(testVCellServerID, simID, jobIndex, now, status, taskID,
					SimulationMessage.solverStopped("written by another process"), null,
					new SimulationExecutionStatus(now, "", now, now, false, htcJobID)), null);
		}
	}

	/** Slurm still lists the solver's batch job, plus two whose names a substring match would confuse. */
	static class RunningJobsHtcProxy extends MockHtcProxy {
		final HtcJobInfo target = job(simKey, jobIndex, taskID);
		final HtcJobInfo otherTask = job(simKey, jobIndex, taskID + 10);
		final HtcJobInfo otherJobIndex = job(simKey, jobIndex + 1, taskID);

		RunningJobsHtcProxy(MockSimulationDB db) {
			super(null, "htcUser", db);
		}

		private static HtcJobInfo job(KeyValue simKey, int jobIndex, int taskID) {
			return new HtcJobInfo(htcJobID, HtcProxy.createHtcSimJobName(new SimTaskInfo(simKey, jobIndex, taskID)));
		}

		int runningJobsCalls;

		@Override
		public Map<HtcJobInfo, HtcJobStatus> getRunningJobs() {
			runningJobsCalls++;
			Map<HtcJobInfo, HtcJobStatus> running = new LinkedHashMap<>();
			for (HtcJobInfo j : List.of(target, otherTask, otherJobIndex)) running.put(j, null);
			return running;
		}
	}

	private final CachedSchedDB db = new CachedSchedDB();
	private final RunningJobsHtcProxy htc = new RunningJobsHtcProxy(db);
	private final MockMessagingService messagingInternal = new MockMessagingService();
	private final SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, messagingInternal,
			new MockMessagingService(), htc, false);

	private WorkerEvent progress(double p) {
		return new WorkerEvent(WorkerEvent.JOB_PROGRESS, simKey, simID, jobIndex, "", taskID, p, p, SimulationMessage.workerProgress(p));
	}

	private VCMessage nextServiceControlMessage() {
		return messagingInternal.mockVCMessageSession.getTopicMessage(VCellTopic.ServiceControlTopic);
	}

	@Test
	public void aJobStoppedElsewhereGetsStopSimulationAtOnceAndTheZombieKillerKillsItsBatchJob() throws Exception {
		DispatcherTestUtils.insertOrUpdateStatus(db, SchedulerStatus.RUNNING); // sched wrote RUNNING, and caches it
		db.writeBehindTheCache(SchedulerStatus.STOPPED);                       // v1 stop

		dispatcher.onWorkerEvent(progress(0.5));

		Assertions.assertEquals(SchedulerStatus.STOPPED, db.getLatestSimulationJobStatus(simKey, jobIndex).getSchedulerStatus());
		VCMessage stop = nextServiceControlMessage();
		Assertions.assertEquals(MessageConstants.MESSAGE_TYPE_STOPSIMULATION_VALUE, stop.getStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY));
		Assertions.assertEquals(Long.parseLong(simKey.toString()), stop.getLongProperty(MessageConstants.SIMKEY_PROPERTY));
		Assertions.assertEquals(taskID, stop.getIntProperty(MessageConstants.TASKID_PROPERTY));
		// change E: B1 no longer queries Slurm on the worker-event thread; the ZombieKiller kills the batch job
		Assertions.assertTrue(htc.jobsKilledSafely.isEmpty(), "B1 itself kills nothing");
		Assertions.assertEquals(0, htc.runningJobsCalls, "no squeue call on the worker-event thread");

		// the solver may report again before it dies: the cached copy is gone, so nothing more happens
		dispatcher.onWorkerEvent(progress(0.6));
		Assertions.assertThrows(NoSuchElementException.class, this::nextServiceControlMessage);

		// the next ZombieKiller pass kills the reporting task's batch job, although its events keep the clock fresh
		dispatcher.simMonitor.initialZombieKiller.run();
		// exactly: the stopped task's solver (change E), and otherJobIndex, which has no row at all (the existing
		// "no jobStatus" zombie rule); not otherTask, a task the stop didn't cover, which keeps the grace
		Assertions.assertEquals(java.util.Set.of(htc.target, htc.otherJobIndex), new java.util.HashSet<>(htc.jobsKilledSafely));
	}

	@Test
	public void aJobCompletedElsewhereIsLeftAlone() throws Exception {
		DispatcherTestUtils.insertOrUpdateStatus(db, SchedulerStatus.RUNNING);
		db.writeBehindTheCache(SchedulerStatus.COMPLETED);

		dispatcher.onWorkerEvent(progress(0.5));

		Assertions.assertEquals(SchedulerStatus.COMPLETED, db.getLatestSimulationJobStatus(simKey, jobIndex).getSchedulerStatus());
		Assertions.assertTrue(htc.jobsKilledSafely.isEmpty());
		Assertions.assertThrows(NoSuchElementException.class, this::nextServiceControlMessage);
	}

	@Test
	public void anOrdinaryProgressEventKillsNothing() throws Exception {
		DispatcherTestUtils.insertOrUpdateStatus(db, SchedulerStatus.RUNNING);

		dispatcher.onWorkerEvent(progress(0.5));

		Assertions.assertEquals(SchedulerStatus.RUNNING, db.getLatestSimulationJobStatus(simKey, jobIndex).getSchedulerStatus());
		Assertions.assertTrue(htc.jobsKilledSafely.isEmpty());
		Assertions.assertThrows(NoSuchElementException.class, this::nextServiceControlMessage);
	}
}
