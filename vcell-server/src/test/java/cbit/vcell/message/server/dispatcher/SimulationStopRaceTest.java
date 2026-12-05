package cbit.vcell.message.server.dispatcher;

import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCellTopic;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.server.htc.HtcException;
import cbit.vcell.message.server.htc.HtcJobStatus;
import cbit.vcell.message.server.htc.HtcProxy;
import cbit.vcell.message.server.htc.HtcProxy.HtcJobInfo;
import cbit.vcell.message.server.htc.HtcProxy.SimTaskInfo;
import cbit.vcell.server.HtcJobID;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
		/** job whose first STOPPED write is refused although it is still active (sched's cache was stale) */
		int staleOnceJob = -1;
		/** job that a new start replaces with a newer task right after the stop reads the active jobs */
		int restartedJob = -1;
		/** job whose re-read (after its refused STOPPED write) fails, as a lost database connection would (#2442) */
		int rereadFailsJob = -1;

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
			List<SimulationJobStatus> activeList = new ArrayList<>();
			for (SimulationJobStatus r : rows) if (r.getSchedulerStatus().isActive()) activeList.add(r);
			SimulationJobStatus[] active = activeList.toArray(new SimulationJobStatus[0]);
			if (finishingJob >= 0) {
				replaceRow(row(finishingJob, SchedulerStatus.COMPLETED));
			}
			if (restartedJob >= 0) {
				replaceRow(row(restartedJob, SchedulerStatus.COMPLETED));
				Date later = new Date(System.currentTimeMillis() + 1000);
				rows.add(new SimulationJobStatus(VCellServerID.getSystemServerID(), simID, restartedJob, later,
						SchedulerStatus.WAITING, taskID + 16, SimulationMessage.MESSAGE_JOB_WAITING, null,
						new SimulationExecutionStatus(null, null, later, null, false, null)));
			}
			return active;
		}

		@Override
		public void updateSimulationJobStatus(SimulationJobStatus newStatus, StateInfo stateInfo) throws DataAccessException, UpdateSynchronizationException, SQLException {
			if (newStatus.getJobIndex() == staleOnceJob) {
				staleOnceJob = -1;
				throw new UpdateSynchronizationException("refused once: stale cache");
			}
			// the real guard matches simRef, jobIndex AND taskID, and refuses a done row
			SimulationJobStatus stored = row(newStatus.getJobIndex(), newStatus.getTaskID());
			if (stored == null || stored.getSchedulerStatus().isDone()) {
				throw new UpdateSynchronizationException("job " + newStatus.getJobIndex() + " task " + newStatus.getTaskID() + " is done or missing");
			}
			replaceRow(newStatus);
		}

		final List<SimulationJobStatus> rows = new ArrayList<>();

		@Override
		public void insertSimulationJobStatus(SimulationJobStatus status) throws DataAccessException, SQLException {
			rows.add(status);
		}

		@Override
		public SimulationJobStatus getLatestSimulationJobStatus(KeyValue key, int job) throws SQLException {
			if (job == rereadFailsJob) {
				throw new SQLException("connection lost while re-reading job " + job);
			}
			return latest(job);
		}

		SimulationJobStatus latest(int job) {
			SimulationJobStatus latest = null;
			for (SimulationJobStatus r : rows) {
				if (r.getJobIndex() == job && (latest == null || r.getTaskID() > latest.getTaskID())) latest = r;
			}
			return latest;
		}

		@Override
		public cbit.vcell.server.SimulationStatus getSimulationStatus(KeyValue key) {
			return new cbit.vcell.server.SimulationStatus(rows.toArray(new SimulationJobStatus[0]));
		}

		SimulationJobStatus row(int job, int task) {
			for (SimulationJobStatus r : rows) {
				if (r.getJobIndex() == job && r.getTaskID() == task) return r;
			}
			return null;
		}

		void replaceRow(SimulationJobStatus status) {
			for (int i = 0; i < rows.size(); i++) {
				if (rows.get(i).getJobIndex() == status.getJobIndex() && rows.get(i).getTaskID() == status.getTaskID()) {
					rows.set(i, status);
				}
			}
		}

		SchedulerStatus status(int job) {
			return latest(job).getSchedulerStatus();
		}

		SchedulerStatus status(int job, int task) {
			return row(job, task).getSchedulerStatus();
		}
	}

	/**
	 * Records the job-name substrings RPC stop asks Slurm to kill (the broad kill), and plays Slurm's queue for the
	 * precise kill (#2442): {@link HtcProxy#killJobsNamed} lists {@link #running} and kills those it names, recorded
	 * in {@code jobsKilledSafely}.
	 */
	static class RecordingHtcProxy extends MockHtcProxy {
		final List<String> killedSubstrings = new ArrayList<>();
		final Map<HtcJobInfo, HtcJobStatus> running = new LinkedHashMap<>();

		RecordingHtcProxy(MockSimulationDB db, String... runningJobNames) {
			super(null, "htcUser", db);
			int slurmId = 1000;
			for (String name : runningJobNames) {
				running.put(new HtcJobInfo(new HtcJobID(Integer.toString(slurmId++), HtcJobID.BatchSystemType.SLURM), name), null);
			}
		}

		@Override
		public void killJobs(String htcJobSubstring) throws HtcException {
			killedSubstrings.add(htcJobSubstring);
		}

		@Override
		public Map<HtcJobInfo, HtcJobStatus> getRunningJobs() {
			return running;
		}

		List<String> killedJobNames() {
			return jobsKilledSafely.stream().map(HtcJobInfo::getJobName).toList();
		}
	}

	/** the batch-job name of a task of the test simulation on this site */
	private static String jobName(int job, int task) {
		return HtcProxy.createHtcSimJobName(new SimTaskInfo(simKey, job, task));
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
	public void aStaleRefusalOfAStillActiveJobIsRetriedWithTheFreshStatus() throws Exception {
		ScanDB db = new ScanDB(3, -1);
		db.staleOnceJob = 1;

		Assertions.assertDoesNotThrow(() -> new SimulationDispatcherEngine().onStopRequest(simID, alice, db, new MockVCMessageSession()));

		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(0));
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(1), "retried once with the re-read status and stopped");
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(2));
	}

	@Test
	public void aJobReplacedByANewerTaskIsSkippedAndTheNewTaskIsNotStopped() throws Exception {
		ScanDB db = new ScanDB(3, -1);
		db.restartedJob = 1;

		Assertions.assertDoesNotThrow(() -> new SimulationDispatcherEngine().onStopRequest(simID, alice, db, new MockVCMessageSession()));

		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(0));
		Assertions.assertEquals(SchedulerStatus.COMPLETED, db.status(1, taskID), "the old task finished");
		Assertions.assertEquals(SchedulerStatus.WAITING, db.status(1, taskID + 16), "the newer task (a later start) is left alone");
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(2));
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
	public void rpcStopOfAScanWithAFinishingJobSucceedsAndKillsOnlyTheStoppedJobs() throws Exception {
		ScanDB db = new ScanDB(3, 1);
		RecordingHtcProxy htc = new RecordingHtcProxy(db, jobName(0, taskID), jobName(1, taskID), jobName(2, taskID));
		SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
				new MockMessagingService(), htc, false);

		Assertions.assertDoesNotThrow(() -> dispatcher.simServiceImpl.stopSimulation(alice, simID));
		Assertions.assertEquals(List.of(), htc.killedSubstrings, "the stop succeeded: no broad kill");
		Assertions.assertEquals(List.of(jobName(0, taskID), jobName(2, taskID)), htc.killedJobNames(),
				"the two stopped jobs; the job that completed during the stop was not stopped, so not killed");
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(2));
	}

	// ---- #2442: precise kill on stop, and a stop that goes on after a failed re-read

	/**
	 * A stop kills only the batch jobs of the tasks it set STOPPED, by exact name: a newer task of the same simulation
	 * (a run started just after the stop) keeps its solver, and so do names that a substring would also match.
	 */
	@Test
	public void aStopKillsOnlyTheStoppedTasksBatchJobsAndANewerTaskOfTheSimulationSurvives() throws Exception {
		ScanDB db = new ScanDB(2, -1);
		String newerTask = jobName(0, taskID + 16);  // the next run of job 0, already queued in Slurm
		String jobTen = jobName(10, taskID);         // shares the prefix of job 1's name
		RecordingHtcProxy htc = new RecordingHtcProxy(db, jobName(0, taskID), jobName(1, taskID), newerTask, jobTen);
		SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
				new MockMessagingService(), htc, false);

		dispatcher.simServiceImpl.stopSimulation(alice, simID);

		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(0));
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(1));
		Assertions.assertEquals(List.of(jobName(0, taskID), jobName(1, taskID)), htc.killedJobNames());
		Assertions.assertFalse(htc.killedJobNames().contains(newerTask), "the newer task of the same simulation survives");
		Assertions.assertEquals(List.of(), htc.killedSubstrings, "no broad kill");
	}

	/** A stop that finds no active job still kills every batch job of the simulation on this site (stray solvers). */
	@Test
	public void aStopThatFindsNoActiveJobKeepsTheBroadKill() throws Exception {
		ScanDB db = new ScanDB(0, -1);
		RecordingHtcProxy htc = new RecordingHtcProxy(db, jobName(0, taskID));
		SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
				new MockMessagingService(), htc, false);

		dispatcher.simServiceImpl.stopSimulation(alice, simID);

		Assertions.assertEquals(List.of("_" + simKey + "_"), htc.killedSubstrings);
	}

	/** A stop refused because the user does not own the simulation stops no job, so it kills no batch job. */
	@Test
	public void aStopByAUserWhoDoesNotOwnTheSimulationKillsNothing() throws Exception {
		ScanDB db = new ScanDB(1, -1);
		RecordingHtcProxy htc = new RecordingHtcProxy(db, jobName(0, taskID));
		SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
				new MockMessagingService(), htc, false);

		dispatcher.simServiceImpl.stopSimulation(bob, simID);

		Assertions.assertEquals(SchedulerStatus.RUNNING, db.status(0));
		Assertions.assertEquals(List.of(), htc.killedSubstrings);
		Assertions.assertEquals(List.of(), htc.killedJobNames());
	}

	/**
	 * A failed re-read of one job no longer skips the remaining jobs: they are still stopped, and the failure is
	 * thrown after the loop.
	 */
	@Test
	public void aFailedReReadStillStopsTheLaterJobsAndThenThrows() throws Exception {
		ScanDB db = new ScanDB(3, -1);
		db.staleOnceJob = 1;     // job 1's STOPPED write is refused, so the stop re-reads job 1
		db.rereadFailsJob = 1;   // and that re-read fails
		MockVCMessageSession session = new MockVCMessageSession();

		SQLException thrown = Assertions.assertThrows(SQLException.class,
				() -> new SimulationDispatcherEngine().onStopRequest(simID, alice, db, session));

		Assertions.assertTrue(thrown.getMessage().contains("job 1"), thrown.getMessage());
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(0));
		Assertions.assertEquals(SchedulerStatus.RUNNING, db.status(1), "its stop could not be completed");
		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(2), "the job after the failed re-read is still stopped");
	}

	/**
	 * Through RPC stop, the re-read failure is thrown to the caller, and because which tasks were stopped is then
	 * unknown, the kill falls back to every batch job of the simulation: no solver is left running.
	 */
	@Test
	public void rpcStopWithAFailedReReadThrowsAndFallsBackToTheBroadKill() throws Exception {
		ScanDB db = new ScanDB(3, -1);
		db.staleOnceJob = 1;
		db.rereadFailsJob = 1;
		RecordingHtcProxy htc = new RecordingHtcProxy(db, jobName(0, taskID), jobName(1, taskID), jobName(2, taskID));
		SimulationDispatcher dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, new MockMessagingService(),
				new MockMessagingService(), htc, false);

		Assertions.assertThrows(DataAccessException.class, () -> dispatcher.simServiceImpl.stopSimulation(alice, simID));

		Assertions.assertEquals(SchedulerStatus.STOPPED, db.status(2));
		Assertions.assertEquals(List.of("_" + simKey + "_"), htc.killedSubstrings);
		Assertions.assertEquals(List.of(), htc.killedJobNames(), "no precise kill");
	}
}
