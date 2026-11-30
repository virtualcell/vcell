package cbit.vcell.message.server.dispatcher;

import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCellTopic;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.server.htc.HtcException;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.StateInfo;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.solver.server.SimulationMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static cbit.vcell.message.server.dispatcher.DispatcherTestUtils.*;

/**
 * docs/sched-stop-robustness-proposal.md, change D: a stop must not fail because one of the simulation's jobs
 * finishes between the moment the stop reads the active jobs and the moment it writes STOPPED. Since change A
 * (#2283) that write is refused for a done job; the old retry reused the stale status, was refused again, and
 * the exception skipped the remaining jobs and the batch-job kill.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class SimulationStopRaceTest {

	private static int previousZombieDelay;

	@BeforeAll
	public static void setSystemProperties() {
		DispatcherTestUtils.setRequiredProperties();
		previousZombieDelay = SimulationDispatcher.INITIAL_ZOMBIE_DELAY;
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = 10;
	}

	@AfterAll
	public static void restoreSystemProperties() {
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = previousZombieDelay;
		DispatcherTestUtils.restoreRequiredProperties();
	}

	/**
	 * A three-job scan. Updates are refused for a stored row that is already done, as the database does since
	 * change A. Right after the stop reads the active jobs, job {@code finishingJob} completes.
	 */
	static class ScanDB extends MockSimulationDB {
		final int finishingJob;
		boolean getActiveJobsFails;

		ScanDB(int jobCount, int finishingJob) throws Exception {
			this.finishingJob = finishingJob;
			for (int j = 0; j < jobCount; j++) {
				insertSimulationJobStatus(row(j, SchedulerStatus.RUNNING));
			}
		}

		static SimulationJobStatus row(int job, SchedulerStatus status) {
			Date now = new Date();
			return new SimulationJobStatus(VCellServerID.getSystemServerID(), simID, job, now, status, taskID,
					SimulationMessage.workerAccepted("test"), null,
					new SimulationExecutionStatus(now, "", now, now, false, htcJobID));
		}

		@Override
		public SimulationJobStatus[] getActiveJobs(VCellServerID vcellServerID) throws DataAccessException, SQLException {
			if (getActiveJobsFails) {
				throw new SQLException("database unavailable");
			}
			SimulationJobStatus[] active = super.getActiveJobs(vcellServerID);
			if (finishingJob >= 0) {
				super.updateSimulationJobStatus(row(finishingJob, SchedulerStatus.COMPLETED), null);
			}
			return active;
		}

		@Override
		public void updateSimulationJobStatus(SimulationJobStatus newStatus, StateInfo stateInfo) throws DataAccessException, UpdateSynchronizationException, SQLException {
			SimulationJobStatus stored = getLatestSimulationJobStatus(newStatus.getVCSimulationIdentifier().getSimulationKey(), newStatus.getJobIndex());
			if (stored != null && stored.getSchedulerStatus().isDone()) {
				throw new UpdateSynchronizationException("job " + newStatus.getJobIndex() + " is already " + stored.getSchedulerStatus());
			}
			super.updateSimulationJobStatus(newStatus, stateInfo);
		}

		SchedulerStatus status(int job) throws Exception {
			return getLatestSimulationJobStatus(simKey, job).getSchedulerStatus();
		}
	}

	/** Records the job-name substrings RPC stop asks Slurm to kill. */
	static class RecordingHtcProxy extends MockHtcProxy {
		final List<String> killedSubstrings = new ArrayList<>();

		RecordingHtcProxy(MockSimulationDB db) {
			super(null, "htcUser", db);
		}

		@Override
		public void killJobs(String htcJobSubstring) throws HtcException {
			killedSubstrings.add(htcJobSubstring);
		}
	}

	private static List<Integer> stopMessageJobIndexes(MockVCMessageSession session) throws Exception {
		List<Integer> jobs = new ArrayList<>();
		VCMessage m;
		while ((m = nextOrNull(session)) != null) {
			jobs.add(m.getIntProperty(MessageConstants.JOBINDEX_PROPERTY));
		}
		return jobs;
	}

	private static VCMessage nextOrNull(MockVCMessageSession session) {
		try {
			return session.getTopicMessage(VCellTopic.ServiceControlTopic);
		} catch (RuntimeException e) {
			return null;
		}
	}

	@Test
	public void aJobThatFinishesDuringTheStopIsSkippedAndTheOthersAreStopped() throws Exception {
		ScanDB db = new ScanDB(3, 1);
		MockVCMessageSession session = new MockVCMessageSession();

		Assertions.assertDoesNotThrow(() -> new SimulationDispatcherEngine().onStopRequest(simID, alice, db, session));

		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(0));
		Assertions.assertEquals(SchedulerStatus.COMPLETED, db.status(1), "a job that completed stays completed");
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(2), "the job after the finished one is still stopped");
		// the state machine sends StopSimulation before it writes STOPPED, so the finishing job gets one too (harmless,
		// its solver is done); before the fix it got two, because the stale retry sent another
		Assertions.assertEquals(List.of(0, 1, 2), stopMessageJobIndexes(session), "exactly one StopSimulation per job");
	}

	@Test
	public void rpcStopKillsTheBatchJobsEvenWhenTheStatusPartFails() throws Exception {
		ScanDB db = new ScanDB(1, -1);
		db.getActiveJobsFails = true;
		RecordingHtcProxy htc = new RecordingHtcProxy(db);
		SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
				new MockMessagingService(), htc, false);

		Assertions.assertThrows(DataAccessException.class, () -> dispatcher.simServiceImpl.stopSimulation(alice, simID));
		Assertions.assertEquals(List.of("_" + simKey + "_"), htc.killedSubstrings);
	}

	@Test
	public void rpcStopOfAScanWithAFinishingJobSucceedsAndKillsOnce() throws Exception {
		ScanDB db = new ScanDB(3, 1);
		RecordingHtcProxy htc = new RecordingHtcProxy(db);
		SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
				new MockMessagingService(), htc, false);

		Assertions.assertDoesNotThrow(() -> dispatcher.simServiceImpl.stopSimulation(alice, simID));
		Assertions.assertEquals(List.of("_" + simKey + "_"), htc.killedSubstrings);
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(2));
	}
}
