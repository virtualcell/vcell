package cbit.vcell.message.server.dispatcher;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.message.VCMessagingException;
import cbit.vcell.message.VCellTopic;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.server.htc.HtcProxy;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.messaging.db.SimRunRequest.Kind;
import cbit.vcell.messaging.db.SimRunRequest.State;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.server.StateInfo;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationInfo;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static cbit.vcell.message.server.dispatcher.DispatcherTestUtils.alice;
import static cbit.vcell.message.server.dispatcher.DispatcherTestUtils.htcJobID;
import static cbit.vcell.message.server.dispatcher.DispatcherTestUtils.testVCellServerID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * sched carries out start and stop requests recorded in {@code vc_simrunrequest}
 * (docs/sched-run-request-proposal.md §3.2–§3.5, §5 "RunRequestProcessorTest", Q4).
 *
 * <p>Every case runs through the real dispatch thread: the requests are in the table before the dispatcher is
 * created, and the test waits for completed passes. So each case fails if the processor call is removed from the
 * pass. The job table is {@link RunDB}, an in-memory copy of {@code vc_simulationjob} with the database's semantics
 * (latest task per job, site-filtered active jobs, the done-row guard, {@code sim_job_task_unique}); the request table
 * is {@link RequestTable}, with the conditional complete of {@code SimRunRequestDbDriver}. The same processor on the
 * real tables, with two processors on one database, is {@code RunRequestProcessorPostgresTest}.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class RunRequestProcessorTest {

	private static final VCellServerID THIS_SITE = testVCellServerID;
	private static final VCellServerID OTHER_SITE = VCellServerID.getServerID("other");
	/** the mock Simulation's key (DispatcherTestUtils.createMockSimulation), so it can be dispatched */
	private static final KeyValue SIM = new KeyValue("5");
	private static final KeyValue OTHER_SIM = new KeyValue("7");
	private static final User admin = new User("Root", new KeyValue("9"));
	private static final long PASS_TIMEOUT_MS = 30_000;

	private static int previousZombieDelay;

	@BeforeAll
	public static void setSystemProperties() {
		DispatcherTestUtils.setRequiredProperties();
		// the ZombieKiller and TerminalStateReporter would otherwise run at once against the same job list
		previousZombieDelay = SimulationDispatcher.INITIAL_ZOMBIE_DELAY;
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = 10;
	}

	@AfterAll
	public static void restoreSystemProperties() {
		SimulationDispatcher.INITIAL_ZOMBIE_DELAY = previousZombieDelay;
		DispatcherTestUtils.restoreRequiredProperties();
	}

	/** shared, ordered record of what the database, the request table, the broker and Slurm saw */
	private final List<String> events = Collections.synchronizedList(new ArrayList<>());
	private final RunDB db = new RunDB(events);
	private final RequestTable table = new RequestTable(events);
	private final RecordingMessaging messaging = new RecordingMessaging(events);
	private final RecordingHtc htc = new RecordingHtc(db, events);
	private SimulationDispatcher dispatcher;

	@AfterEach
	public void restoreQuota() {
		PropertyLoader.setProperty(PropertyLoader.maxPdeJobsPerUser, "100");
		PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, "100");
	}

	// ------------------------------------------------------------------------------------------------ START

	@Test
	public void anAcceptedStartIsDispatchedInTheSamePassWhenItIsRunnable() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		long id = table.start(db, SIM, alice);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(SchedulerStatus.DISPATCHED, db.status(SIM, 0, 0));
		// same pass: after the request was accepted, the next read of the active jobs is followed by the dispatch,
		// before any later pass reads them again
		int accepted = events.indexOf("complete " + id + " ACCEPTED");
		int read = indexOfFrom("pass reads active jobs", accepted);
		int dispatched = events.indexOf("update " + SIM + " job 0 task 0 DISPATCHED");
		assertTrue(accepted >= 0 && read > accepted && dispatched > read, events.toString());
		assertEquals(-1, indexOfFrom("pass reads active jobs", read + 1, dispatched), "dispatched in the pass that read it: " + events);
	}

	@Test
	public void anAcceptedStartStaysWaitingWhenItsOwnerIsAtQuota() throws Exception {
		PropertyLoader.setProperty(PropertyLoader.maxPdeJobsPerUser, "1");
		db.addSimulation(OTHER_SIM, alice, 1, false);
		db.addRun(OTHER_SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE); // alice's one allowed PDE job
		db.addSimulation(SIM, alice, 1, true);
		long id = table.start(db, SIM, alice);

		startDispatcherAndAwaitPasses(1);
		awaitFreshPass();

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 0, 0), "held by the user's quota, as any other waiting job");
		assertFalse(events.contains("update " + SIM + " job 0 task 0 DISPATCHED"), events.toString());
	}

	@Test
	public void aStartCreatesScanCountJobsThatStayWaitingWhenNoSlotIsFree() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20); // every cpu allocated
		db.addSimulation(SIM, alice, 3, true);
		long id = table.start(db, SIM, alice);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(3, db.rows(SIM).size(), "one task row per job of the scan");
		for (int job = 0; job < 3; job++) {
			assertEquals(SchedulerStatus.WAITING, db.status(SIM, job, 0), "job " + job);
		}
	}

	@Test
	public void aStartWhileARunIsActiveIsRejectedAndCreatesNothing() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE);
		long id = table.start(db, SIM, alice);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_SIMULATION_RUNNING);
		assertEquals(1, db.rows(SIM).size(), "no new task row");
	}

	@Test
	public void aStartOverThePerScanLimitIsRejectedForAUserAndAcceptedForAnAdmin() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 101, false);       // maxJobsPerScan is 100 (DispatcherTestUtils)
		db.addSimulation(OTHER_SIM, admin, 101, false);
		long userStart = table.start(db, SIM, alice);
		long adminStart = table.start(db, OTHER_SIM, admin);

		startDispatcherAndAwaitPasses(1);

		assertRequest(userStart, State.REJECTED, null, RunRequestProcessor.PROBLEM_TOO_MANY_JOBS);
		assertEquals(0, db.rows(SIM).size());
		assertRequest(adminStart, State.ACCEPTED, 0, null);
		assertEquals(101, db.rows(OTHER_SIM).size());
	}

	@Test
	public void aStartForASimulationMissingAtProcessingTimeIsRejectedNotFound() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		long id = table.start(db, SIM, alice);
		db.deleteSimulationRep(SIM); // deleted after the request was recorded (a real delete would cascade to the row)

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_NOT_FOUND);
		assertEquals(0, db.rows(SIM).size());
	}

	@Test
	public void aStartReprocessedAfterACrashIsAcceptedWithTheRunItAlreadyCreated() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 2, true);
		db.addRun(SIM, alice, 0, 2, SchedulerStatus.COMPLETED, THIS_SITE);
		long id = table.start(db, SIM, alice); // baseTaskID 0
		// sched crashed after the engine wrote run 1 and before it recorded the decision
		db.addRun(SIM, alice, 1, 2, SchedulerStatus.WAITING, THIS_SITE);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 1, null);
		assertEquals(4, db.rows(SIM).size(), "no second run: " + db.rows(SIM));
		assertNull(db.row(SIM, 0, 32), "no run 2");
	}

	@Test
	public void twoPendingStartsForOneSimulationCreateOneRunAndBothAreAcceptedWithIt() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 1, true);
		long first = table.start(db, SIM, alice);
		long second = table.start(db, SIM, alice);

		startDispatcherAndAwaitPasses(1);

		assertRequest(first, State.ACCEPTED, 0, null);
		assertRequest(second, State.ACCEPTED, 0, null);
		assertEquals(1, db.rows(SIM).size(), "one run: " + db.rows(SIM));
	}

	@Test
	public void aStartIsRejectedWhileAnotherSitesRunIsActiveOrWhenAnotherSiteStartedOneSinceTheRequest() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, OTHER_SITE);
		long whileActive = table.start(db, SIM, alice);

		db.addSimulation(OTHER_SIM, alice, 1, false);
		db.addRun(OTHER_SIM, alice, 0, 1, SchedulerStatus.COMPLETED, THIS_SITE);
		long beforeOtherSite = table.start(db, OTHER_SIM, alice); // baseTaskID 0
		db.addRun(OTHER_SIM, alice, 1, 1, SchedulerStatus.COMPLETED, OTHER_SITE); // another site ran it since

		startDispatcherAndAwaitPasses(1);

		assertRequest(whileActive, State.REJECTED, null, RunRequestProcessor.PROBLEM_SIMULATION_RUNNING);
		assertEquals(1, db.rows(SIM).size());
		assertRequest(beforeOtherSite, State.REJECTED, null, RunRequestProcessor.PROBLEM_SIMULATION_RUNNING);
		assertEquals(2, db.rows(OTHER_SIM).size());
	}

	// The engine refuses some starts without throwing: an unstored FAILED status and no rows. Job 0's latest run is then
	// the previous one and must not be recorded as this start's run (2c review).

	@Test
	public void aStartTheEngineRefusesBecauseTheSimulationVanishedIsRejectedNotFound() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.COMPLETED, THIS_SITE);
		long id = table.start(db, SIM, alice);
		db.onGetSimulationInfo = key -> db.deleteSimulationRep(key); // deleted after the processor's checks

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_NOT_FOUND);
		assertEquals(1, db.rows(SIM).size(), "no new run");
	}

	@Test
	public void aStartTheEngineRefusesOverThePerScanLimitIsRejectedTooManyJobs() throws Exception {
		db.addSimulation(SIM, alice, 2, true);
		db.addRun(SIM, alice, 0, 2, SchedulerStatus.COMPLETED, THIS_SITE);
		long id = table.start(db, SIM, alice);
		// the limit drops between the processor's check and the engine's
		db.onGetSimulationInfo = key -> PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, "1");

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_TOO_MANY_JOBS);
		assertEquals(2, db.rows(SIM).size(), "no new run");
	}

	@Test
	public void aStartTheEngineRefusesForAnotherReasonIsRejectedInternalError() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.COMPLETED, THIS_SITE);
		long id = table.start(db, SIM, alice);
		db.simulationInfoFails = true;

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_INTERNAL_ERROR);
		assertTrue(table.get(id).detail().contains("cannot be read"), table.get(id).detail());
		assertEquals(1, db.rows(SIM).size(), "no new run");
	}

	@Test
	public void aStartCancelledWhileSchedCarriesItOutHasItsNewRunStoppedAlsoWhenTheSimulationNeverRan() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 1, true); // never ran: vcell-rest records no STOP at all
		long id = table.start(db, SIM, alice);
		table.beforeComplete = r -> table.decide(r, State.REJECTED, RunRequestProcessor.PROBLEM_CANCELLED);

		startDispatcherAndAwaitPasses(1);
		table.beforeComplete = null;
		awaitFreshPass();

		assertEquals(RunRequestProcessor.PROBLEM_CANCELLED, table.get(id).problem());
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 0, 0), "the run the cancelled start created is stopped");
		assertEquals(1, messaging.stopSimulationMessages().size());
		assertEquals(List.of(kill(SIM, 0, 0)), htc.kills);
		assertEquals(1, db.rows(SIM).size());
	}

	// ------------------------------------------------------------------------- per-job task numbering (round 3)

	/**
	 * The engine numbers each job's new task from that job's own latest task. After a partial start (job 0 inserted,
	 * the rest failed, the run stopped) job 0 is one run ahead of the other jobs, and every later start creates job 0 at
	 * R+2 and the others at R+1. A start must still be accepted: completeness is judged per job, not by run number.
	 */
	@Test
	public void aStartAfterAPartialStartOfTheSameScanIsAcceptedWithAllJobs() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 3, true);
		db.insertsBeforeFailure = 1; // job 0 is inserted, job 1 fails
		long partial = table.start(db, SIM, alice);
		startDispatcherAndAwaitPasses(1);
		assertRequest(partial, State.REJECTED, null, RunRequestProcessor.PROBLEM_INTERNAL_ERROR);
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 0, 0));

		db.insertsBeforeFailure = -1;
		long next = table.start(db, SIM, alice); // baseTaskID 0 (job 0's stopped task)
		awaitFreshPass();

		assertRequest(next, State.ACCEPTED, 1, null);
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 0, 16), "job 0 at run 1");
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 1, 0), "job 1 at run 0: its first task");
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 2, 0), "job 2 at run 0: its first task");
		assertEquals(List.of(kill(SIM, 0, 0)), htc.kills, "only the partial run was stopped");
	}

	@Test
	public void aStartOfAScanWhoseJobsAreAlreadyAtDifferentRunsIsAccepted() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 3, true);
		Date earlier = new Date(System.currentTimeMillis() - 60_000);
		db.addTask(SIM, alice, 0, 32, SchedulerStatus.COMPLETED, THIS_SITE, earlier); // run 2
		db.addTask(SIM, alice, 1, 0, SchedulerStatus.COMPLETED, THIS_SITE, earlier);  // run 0
		db.addTask(SIM, alice, 2, 16, SchedulerStatus.COMPLETED, THIS_SITE, earlier); // run 1
		long id = table.start(db, SIM, alice);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 3, null);
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 0, 48));
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 1, 16));
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 2, 32));
		assertEquals(List.of(), htc.kills);
	}

	/**
	 * A run found in the table (created before a crash), with diverged numbering: job j belongs to the start when its
	 * latest task is on this site and was submitted at or after job 0's new task.
	 */
	@Test
	public void aFoundRunWithDivergedNumberingIsMatchedPerJobBySubmitDate() throws Exception {
		db.addSimulation(SIM, alice, 3, false);
		Date before = new Date(System.currentTimeMillis() - 60_000);
		db.addTask(SIM, alice, 0, 16, SchedulerStatus.STOPPED, THIS_SITE, before);
		db.addTask(SIM, alice, 1, 0, SchedulerStatus.COMPLETED, THIS_SITE, before);
		db.addTask(SIM, alice, 2, 0, SchedulerStatus.COMPLETED, THIS_SITE, before);
		long id = table.start(db, SIM, alice); // baseTaskID 16
		Date started = new Date();
		db.addTask(SIM, alice, 0, 32, SchedulerStatus.WAITING, THIS_SITE, started); // the crashed start: job 0 at run 2,
		db.addTask(SIM, alice, 1, 16, SchedulerStatus.WAITING, THIS_SITE, started); // the others at run 1
		db.addTask(SIM, alice, 2, 16, SchedulerStatus.WAITING, THIS_SITE, new Date(started.getTime() + 5));
		List<String> stops = new ArrayList<>();
		RunRequestProcessor processor = new RunRequestProcessor(table, db, new SimulationDispatcherEngine(),
				new MockVCMessageSession(), (owner, vcSimID) -> stops.add("stop"), System::currentTimeMillis);

		processor.processPendingRequests();

		assertRequest(id, State.ACCEPTED, 2, null);
		assertEquals(List.of(), stops);
		assertEquals(6, db.rows(SIM).size(), "no new task");
	}

	@Test
	public void aFoundRunMissingAJobIsPartialAndStoppedAfterTheGracePeriod() throws Exception {
		db.addSimulation(SIM, alice, 3, false);
		Date before = new Date(System.currentTimeMillis() - 60_000);
		db.addTask(SIM, alice, 0, 16, SchedulerStatus.STOPPED, THIS_SITE, before);
		db.addTask(SIM, alice, 1, 0, SchedulerStatus.COMPLETED, THIS_SITE, before);
		db.addTask(SIM, alice, 2, 0, SchedulerStatus.COMPLETED, THIS_SITE, before);
		long id = table.start(db, SIM, alice);
		Date started = new Date();
		db.addTask(SIM, alice, 0, 32, SchedulerStatus.WAITING, THIS_SITE, started);
		db.addTask(SIM, alice, 1, 16, SchedulerStatus.WAITING, THIS_SITE, started);
		// job 2's latest task is still the old one, submitted before job 0's new task: the crash came before it
		List<String> stops = new ArrayList<>();
		RunRequestProcessor processor = new RunRequestProcessor(table, db, new SimulationDispatcherEngine(),
				new MockVCMessageSession(), (owner, vcSimID) -> stops.add("stop"), System::currentTimeMillis);
		processor.incompleteRunGraceMs = 0;

		processor.processPendingRequests();

		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_INTERNAL_ERROR);
		assertTrue(table.get(id).detail().contains("2 of 3 jobs"), table.get(id).detail());
		assertEquals(List.of("stop"), stops);
	}

	/**
	 * The submit-date rule compares whole seconds. Sched's cached job 0 keeps the milliseconds of {@code new Date()}
	 * (12:00:00.900) while a job re-read from Oracle's DATE is cut to the second (12:00:00): they are the same start.
	 * The rule is covered by these Fast tests, not in RunRequestProcessorPostgresTest: they were written when the
	 * vc_simulationjob SQL stored midnight on PostgreSQL (TO_DATE); the job table keeps the time of day since #2409
	 * (the other five tables still lose it, #2310).
	 */
	@Test
	public void theSubmitDateRuleComparesWholeSecondsSoAMillisecondJob0MatchesATruncatedJob() throws Exception {
		db.addSimulation(SIM, alice, 3, false);
		long second = (System.currentTimeMillis() / 1000L - 60) * 1000L;
		Date before = new Date(second - 60_000);
		db.addTask(SIM, alice, 0, 16, SchedulerStatus.STOPPED, THIS_SITE, before);
		db.addTask(SIM, alice, 1, 0, SchedulerStatus.COMPLETED, THIS_SITE, before);
		db.addTask(SIM, alice, 2, 0, SchedulerStatus.COMPLETED, THIS_SITE, before);
		long id = table.start(db, SIM, alice); // baseTaskID 16
		db.addTask(SIM, alice, 0, 32, SchedulerStatus.WAITING, THIS_SITE, new Date(second + 900)); // cached: milliseconds
		db.addTask(SIM, alice, 1, 16, SchedulerStatus.WAITING, THIS_SITE, new Date(second));       // re-read: whole second
		db.addTask(SIM, alice, 2, 16, SchedulerStatus.WAITING, THIS_SITE, new Date(second));
		List<String> stops = new ArrayList<>();
		RunRequestProcessor processor = new RunRequestProcessor(table, db, new SimulationDispatcherEngine(),
				new MockVCMessageSession(), (owner, vcSimID) -> stops.add("stop"), System::currentTimeMillis);
		processor.incompleteRunGraceMs = 0; // a run judged partial would be stopped at once

		processor.processPendingRequests();

		assertRequest(id, State.ACCEPTED, 2, null);
		assertEquals(List.of(), stops, "a complete run, not stopped");
	}

	/**
	 * Step 3 reads job 0 again before rejecting for an active job: another sched started this request's run after the
	 * first read of job 0 (nothing yet) and before job 1 is read. The run is then this request's, not a running
	 * simulation that blocks it.
	 */
	@Test
	public void step3ReadsJob0AgainSoARunStartedMeanwhileIsAcceptedNotRejected() throws Exception {
		db.addSimulation(SIM, alice, 2, false);
		long id = table.start(db, SIM, alice); // never ran: baseTaskID -1
		db.beforeReadingJob1 = () -> {
			Date now = new Date();
			db.addTask(SIM, alice, 0, 0, SchedulerStatus.WAITING, THIS_SITE, now); // the other sched's run, job 0 first
			db.addTask(SIM, alice, 1, 0, SchedulerStatus.WAITING, THIS_SITE, now);
		};
		List<String> stops = new ArrayList<>();
		RunRequestProcessor processor = new RunRequestProcessor(table, db, new SimulationDispatcherEngine(),
				new MockVCMessageSession(), (owner, vcSimID) -> stops.add("stop"), System::currentTimeMillis);

		processor.processPendingRequests();

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(2, db.rows(SIM).size(), "no second run");
		assertEquals(List.of(), stops);
	}

	/** Round 3: a START cancelled after sched's poll and before the engine call creates no run. */
	@Test
	public void aStartCancelledAfterThePollCreatesNoRun() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		long id = table.start(db, SIM, alice);
		table.afterPoll = () -> table.decide(new KeyValue(Long.toString(id)), State.REJECTED, RunRequestProcessor.PROBLEM_CANCELLED);

		startDispatcherAndAwaitPasses(1);
		awaitFreshPass();

		assertEquals(RunRequestProcessor.PROBLEM_CANCELLED, table.get(id).problem());
		assertEquals(0, db.rows(SIM).size(), "no run was created");
		assertEquals(List.of(), htc.kills, "and none had to be stopped");
	}

	// ------------------------------------------------------------------------------------------------ STOP

	@Test
	public void aStopOfTheActiveLatestRunStopsItKillsOnceAndIsAccepted() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE);
		long id = table.stop(SIM, alice, alice, 0);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 0, 0));
		assertEquals(List.of(kill(SIM, 0, 0)), htc.kills);
		assertEquals(1, messaging.stopSimulationMessages().size());
	}

	@Test
	public void aStopAfterTheRunEndedWritesNothingButStillKills() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.COMPLETED, THIS_SITE);
		long id = table.stop(SIM, alice, alice, 0);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(SchedulerStatus.COMPLETED, db.status(SIM, 0, 0));
		assertEquals(List.of("kill _" + SIM + "_"), htc.kills, "stray processes of the simulation are still killed, as RPC stop does");
		assertEquals(0, messaging.stopSimulationMessages().size());
		assertFalse(events.stream().anyMatch(e -> e.startsWith("update " + SIM)), events.toString());
	}

	@Test
	public void aStopOfAnOlderRunLeavesTheNewerRunUntouched() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.COMPLETED, THIS_SITE);
		db.addRun(SIM, alice, 1, 1, SchedulerStatus.RUNNING, THIS_SITE);
		long id = table.stop(SIM, alice, alice, 0);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(SchedulerStatus.RUNNING, db.status(SIM, 0, 16));
		assertEquals(List.of(), htc.kills);
		assertEquals(0, messaging.stopSimulationMessages().size());
		assertFalse(events.stream().anyMatch(e -> e.startsWith("update " + SIM)), events.toString());
	}

	@Test
	public void anAdminsStopOfAnotherUsersRunRunsAsTheOwnerAndStopsIt() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE);
		long id = table.stop(SIM, alice, admin, 0);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 0, null);
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 0, 0));
		List<VCMessage> stops = messaging.stopSimulationMessages();
		assertEquals(1, stops.size());
		assertEquals(alice.getName(), stops.get(0).getStringProperty(VCMessagingConstants.USERNAME_PROPERTY), "acts as the owner");
	}

	@Test
	public void aStopOfALatestRunOnAnotherSiteIsRejectedWrongSiteWithoutMessageOrKill() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, OTHER_SITE);
		long id = table.stop(SIM, alice, alice, 0);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.REJECTED, 0, RunRequestProcessor.PROBLEM_WRONG_SITE);
		assertEquals(SchedulerStatus.RUNNING, db.status(SIM, 0, 0));
		assertEquals(List.of(), htc.kills);
		assertEquals(0, messaging.stopSimulationMessages().size());
	}

	/** The stop that RPC stop and a STOP request share, in the order RPC stop has always made these calls. */
	private static List<String> stopCalls(KeyValue simKey, boolean withStatusRead) {
		List<String> calls = new ArrayList<>(List.of(
				"read active jobs of " + THIS_SITE,
				"send ServiceControlTopic " + MessageConstants.MESSAGE_TYPE_STOPSIMULATION_VALUE + " " + simKey + " job 0 task 0",
				"update " + simKey + " job 0 task 0 STOPPED",
				"send " + VCellTopic.ClientStatusTopic.getName()));
		if (withStatusRead) {
			calls.add("read status of " + simKey);
		}
		calls.add(kill(simKey, 0, 0)); // the precise kill of the stopped task (#2442)
		return calls;
	}

	/**
	 * The recorded precise kill (#2442) of the given (jobIndex, taskID) pairs of {@code simKey}: their exact batch-job
	 * names, as {@link RecordingHtc#killJobsNamed} records them.
	 */
	private static String kill(KeyValue simKey, int... jobAndTask) {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < jobAndTask.length; i += 2) {
			names.add(HtcProxy.createHtcSimJobName(new HtcProxy.SimTaskInfo(simKey, jobAndTask[i], jobAndTask[i + 1])));
		}
		return "kill " + String.join(",", names);
	}

	/**
	 * The same calls in the same order as before the stop body was moved into the shared method, except the kill: since
	 * #2442 it names the stopped task exactly instead of the broad {@code _<simKey>_} pattern, so this fails on older code.
	 */
	@Test
	public void rpcStopMakesTheSameCallsInTheSameOrderAsBeforeTheMove() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE);
		SimulationDispatcher rpcOnly = SimulationDispatcher.simulationDispatcherCreator(db, messaging, new MockMessagingService(), htc, false);

		rpcOnly.simServiceImpl.stopSimulation(alice, new VCSimulationIdentifier(SIM, alice));

		assertEquals(stopCalls(SIM, true), events);
	}

	@Test
	public void aStopRequestMakesTheSameCallsAsRpcStopWithoutTheStatusRead() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE);
		long id = table.stop(SIM, alice, alice, 0);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.ACCEPTED, 0, null);
		List<String> requestPath = between("pass reads requests", "complete " + id + " ACCEPTED");
		requestPath.removeIf(e -> e.startsWith("read latest")); // the processor's own reads of the latest run
		assertEquals(stopCalls(SIM, false), requestPath);
	}

	// ----------------------------------------------------------------------------------- worker events, sites

	@Test
	public void aWorkerEventOfAnOlderRunChangesNothingAfterARequestStartedRun() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20); // the new run stays WAITING
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.COMPLETED, THIS_SITE);
		long id = table.start(db, SIM, alice);
		startDispatcherAndAwaitPasses(1);
		assertRequest(id, State.ACCEPTED, 1, null);
		events.clear();

		// a stray Slurm process of run 0 still reports
		VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(SIM, alice);
		dispatcher.onWorkerEvent(new WorkerEvent(WorkerEvent.JOB_PROGRESS, SIM, vcSimID, 0, "", 0, 0.5, 0.5, SimulationMessage.workerProgress(0.5)));
		dispatcher.onWorkerEvent(new WorkerEvent(WorkerEvent.JOB_COMPLETED, SIM, vcSimID, 0, "", 0, 1.0, 1.0, SimulationMessage.MESSAGE_JOB_COMPLETED));

		assertEquals(SchedulerStatus.COMPLETED, db.status(SIM, 0, 0));
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 0, 16));
		assertFalse(events.stream().anyMatch(e -> e.startsWith("update " + SIM)), events.toString());
	}

	@Test
	public void anotherSitesRequestIsLeftPending() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addSimulation(OTHER_SIM, alice, 1, false);
		db.addRun(OTHER_SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE);
		long otherSites = table.add(SIM, OTHER_SITE, Kind.START, alice, alice, -1, null);
		long thisSites = table.stop(OTHER_SIM, alice, alice, 0);

		startDispatcherAndAwaitPasses(2);

		assertRequest(thisSites, State.ACCEPTED, 0, null); // this site's request, read by the same poll, is carried out
		assertEquals(State.PENDING, table.get(otherSites).state());
		assertEquals(0, db.rows(SIM).size());
	}

	// ------------------------------------------------------------------------------------------ the pass

	@Test
	public void atMostFiftyRequestsPerPassInIdOrder() throws Exception {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			ids.add(table.stop(new KeyValue(Integer.toString(1000 + i)), alice, alice, 0)); // no such simulation
		}

		startDispatcherAndAwaitPasses(1);
		assertEquals(List.of(RunRequestProcessor.MAX_REQUESTS_PER_PASS), table.limits.subList(0, 1));
		List<Long> decidedFirst = table.decidedInOrder();
		assertTrue(decidedFirst.size() >= 50, decidedFirst.toString());
		assertEquals(ids.subList(0, 50), decidedFirst.subList(0, 50), "the first pass takes the first 50, in id order");

		awaitFreshPass();
		assertEquals(ids, table.decidedInOrder(), "the rest in the next pass");
		for (long id : ids) {
			assertRequest(id, State.REJECTED, 0, RunRequestProcessor.PROBLEM_NOT_FOUND);
		}
	}

	@Test
	public void oneFailingRequestStaysPendingAndDoesNotStopTheNextOneOrThePass() throws Exception {
		db.addSimulation(OTHER_SIM, alice, 1, false);
		db.failingRepLookups.add(OTHER_SIM);
		long failing = table.start(db, OTHER_SIM, alice);
		db.addSimulation(SIM, alice, 1, true);
		long next = table.start(db, SIM, alice);

		StringWriter log = new StringWriter();
		try (LogCapture ignored = new LogCapture(log)) {
			startDispatcherAndAwaitPasses(1);
			awaitFreshPass();
			awaitFreshPass();
		}

		assertEquals(State.PENDING, table.get(failing).state(), "left for the next pass");
		assertRequest(next, State.ACCEPTED, 0, null);
		assertEquals(SchedulerStatus.DISPATCHED, db.status(SIM, 0, 0), "the pass went on and dispatched");
		assertEquals(1, count(log.toString(), "run request " + failing + " (START"),
				"a request that keeps failing is logged once per hour, not every pass: " + log);
	}

	// ------------------------------------------------------------------------- partial runs, poison rows (2b review)

	@Test
	public void aStartWhoseEngineFailsAfterTheFirstJobOfAScanHasItsPartialRunStoppedAndIsRejected() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 3, true);
		db.insertsBeforeFailure = 1; // job 0 is inserted, job 1 fails
		long id = table.start(db, SIM, alice);

		startDispatcherAndAwaitPasses(1);

		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_INTERNAL_ERROR);
		assertTrue(table.get(id).detail().contains("1 of 3 jobs"), table.get(id).detail());
		assertEquals(1, db.rows(SIM).size());
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 0, 0), "the partial run is stopped");
		assertEquals(List.of(kill(SIM, 0, 0)), htc.kills);
	}

	@Test
	public void aPartialRunLeftByAnotherProcessIsStoppedOnlyAfterTheGracePeriod() throws Exception {
		db.addSimulation(SIM, alice, 3, false);
		long id = table.start(db, SIM, alice); // baseTaskID -1
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.WAITING, THIS_SITE); // job 0 of 3: another sched is inserting, or crashed
		AtomicLong now = new AtomicLong(1_000_000L);
		List<String> stops = new ArrayList<>();
		RunRequestProcessor processor = new RunRequestProcessor(table, db, new SimulationDispatcherEngine(),
				new MockVCMessageSession(), (owner, vcSimID) -> stops.add(owner.getName() + " " + vcSimID.getSimulationKey()), now::get);

		processor.processPendingRequests();
		now.addAndGet(RunRequestProcessor.INCOMPLETE_RUN_GRACE_MS - 1);
		processor.processPendingRequests();
		assertEquals(State.PENDING, table.get(id).state(), "the inserting process may still be at work");
		assertEquals(List.of(), stops);

		now.addAndGet(1);
		processor.processPendingRequests();
		assertRequest(id, State.REJECTED, null, RunRequestProcessor.PROBLEM_INTERNAL_ERROR);
		assertEquals(List.of(alice.getName() + " " + SIM), stops, "stopped as abandoned");
	}

	@Test
	public void aStartRecoveredAfterACrashAndCancelledMeanwhileHasItsRunStopped() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 1, true);
		long id = table.start(db, SIM, alice); // baseTaskID -1
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.WAITING, THIS_SITE); // created before a crash
		table.beforeComplete = r -> table.decide(r, State.REJECTED, RunRequestProcessor.PROBLEM_CANCELLED);

		startDispatcherAndAwaitPasses(1);

		assertEquals(RunRequestProcessor.PROBLEM_CANCELLED, table.get(id).problem());
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 0, 0), "stopped on the re-decision path too");
		assertEquals(List.of(kill(SIM, 0, 0)), htc.kills);
	}

	@Test
	public void requestsThatCanNeverBeCarriedOutAreRejectedInsteadOfStayingPending() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addSimulation(OTHER_SIM, alice, 1, false);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.COMPLETED, THIS_SITE);
		long startWithoutBase = table.add(SIM, THIS_SITE, Kind.START, alice, alice, null, null);
		long stopWithoutRun = table.add(SIM, THIS_SITE, Kind.STOP, alice, alice, null, null);
		long stopOfNegativeRun = table.add(SIM, THIS_SITE, Kind.STOP, alice, alice, null, -1);
		long stopOfNeverRun = table.add(OTHER_SIM, THIS_SITE, Kind.STOP, alice, alice, null, 0);
		long unknownKind = table.add(SIM, THIS_SITE, Kind.UNKNOWN, alice, alice, null, null);
		long good = table.stop(SIM, alice, alice, 0);

		startDispatcherAndAwaitPasses(1);

		for (long id : new long[]{startWithoutBase, stopWithoutRun, stopOfNegativeRun, stopOfNeverRun, unknownKind}) {
			SimRunRequest r = table.get(id);
			assertEquals(State.REJECTED, r.state(), r.toString());
			assertEquals(RunRequestProcessor.PROBLEM_INTERNAL_ERROR, r.problem(), r.toString());
			assertTrue(r.detail() != null && !r.detail().isEmpty(), r.toString());
		}
		assertRequest(good, State.ACCEPTED, 0, null);
		assertEquals(List.of("kill _" + SIM + "_"), htc.kills, "only the valid STOP acted");
	}

	@Test
	public void withTheTableMissingThePassStillDispatchesAndTheErrorIsLoggedOnce() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.WAITING, THIS_SITE); // an RPC-started job
		table.pollFailure = new SQLException("ORA-00942: table or view does not exist");

		StringWriter log = new StringWriter();
		try (LogCapture ignored = new LogCapture(log)) {
			startDispatcherAndAwaitPasses(1);
			awaitFreshPass();
			awaitFreshPass();
		}

		assertEquals(SchedulerStatus.DISPATCHED, db.status(SIM, 0, 0));
		assertTrue(table.polls >= 3, "polled every pass: " + table.polls);
		assertEquals(1, count(log.toString(), "cannot read the run requests"), log.toString());
	}

	@Test
	public void aPollFailureIsLoggedAgainOnlyAfterAnHour() throws Exception {
		table.pollFailure = new SQLException("table missing");
		AtomicLong now = new AtomicLong(1_000_000L);
		RunRequestProcessor processor = new RunRequestProcessor(table, db, new SimulationDispatcherEngine(),
				new MockVCMessageSession(), (owner, vcSimID) -> { }, now::get);

		StringWriter log = new StringWriter();
		try (LogCapture ignored = new LogCapture(log)) {
			processor.processPendingRequests();
			now.addAndGet(RunRequestProcessor.POLL_FAILURE_LOG_INTERVAL_MS - 1);
			processor.processPendingRequests();
			assertEquals(1, count(log.toString(), "cannot read the run requests"), log.toString());
			// a failure that comes back within the hour, after a successful poll, is not logged again either
			SQLException failure = table.pollFailure;
			table.pollFailure = null;
			processor.processPendingRequests();
			table.pollFailure = failure;
			processor.processPendingRequests();
			assertEquals(1, count(log.toString(), "cannot read the run requests"), log.toString());
			now.addAndGet(1);
			processor.processPendingRequests();
			assertEquals(2, count(log.toString(), "cannot read the run requests"), log.toString());
		}
	}

	@Test
	public void aStopWhoseDecisionCannotBeRecordedIsLoggedAndNotActedOnAgain() throws Exception {
		db.addSimulation(SIM, alice, 1, true);
		db.addRun(SIM, alice, 0, 1, SchedulerStatus.RUNNING, THIS_SITE);
		long id = table.stop(SIM, alice, alice, 0);
		// another process decides the row while sched carries it out
		table.beforeComplete = r -> table.decide(r, State.REJECTED, "cancelled");

		StringWriter log = new StringWriter();
		try (LogCapture ignored = new LogCapture(log)) {
			startDispatcherAndAwaitPasses(1);
			awaitFreshPass();
			awaitFreshPass();
		}

		assertEquals(State.REJECTED, table.get(id).state(), "the other decision stands");
		assertEquals("cancelled", table.get(id).problem());
		assertEquals(List.of(kill(SIM, 0, 0)), htc.kills, "carried out once, not again in later passes");
		assertEquals(1, count(log.toString(), "could not be recorded as ACCEPTED"), log.toString());
	}

	@Test
	public void aStartWhoseDecisionCannotBeRecordedIsLoggedAndNotActedOnAgain() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20);
		db.addSimulation(SIM, alice, 1, true);
		long id = table.start(db, SIM, alice);
		// decided differently by someone else, but not cancelled: logged, and the run is left alone
		table.beforeComplete = r -> table.decide(r, State.REJECTED, RunRequestProcessor.PROBLEM_SIMULATION_RUNNING);

		StringWriter log = new StringWriter();
		try (LogCapture ignored = new LogCapture(log)) {
			startDispatcherAndAwaitPasses(1);
			awaitFreshPass();
			awaitFreshPass();
		}

		assertEquals(RunRequestProcessor.PROBLEM_SIMULATION_RUNNING, table.get(id).problem());
		assertEquals(1, db.rows(SIM).size(), "one run, not restarted in later passes");
		assertEquals(SchedulerStatus.WAITING, db.status(SIM, 0, 0), "not stopped");
		assertEquals(List.of(), htc.kills);
		assertEquals(1, count(log.toString(), "could not be recorded as ACCEPTED"), log.toString());
	}

	/**
	 * Found by the 2c builder: a v1 stop cancels the PENDING start (REJECTED cancelled) after the engine inserted the new
	 * run and before sched records ACCEPTED. The STOP that vcell-rest records targets the previous latest run, so it
	 * would not touch the new one. sched stops the run it created, as a STOP of the latest run does.
	 */
	@Test
	public void aStartCancelledWhileSchedCarriesItOutHasItsNewRunStopped() throws Exception {
		htc.partitionStatistics = new HtcProxy.PartitionStatistics(20, 20, 20); // the new run would stay WAITING
		db.addSimulation(SIM, alice, 2, true);
		db.addRun(SIM, alice, 0, 2, SchedulerStatus.COMPLETED, THIS_SITE);
		long id = table.start(db, SIM, alice);
		table.beforeComplete = r -> {
			if (r.toString().equals(Long.toString(id))) {
				assertTrue(db.row(SIM, 0, 16) != null && db.row(SIM, 1, 16) != null, "the engine has inserted the new run");
				table.decide(r, State.REJECTED, RunRequestProcessor.PROBLEM_CANCELLED);
			}
		};
		long staleStop = table.stop(SIM, alice, alice, 0); // what vcell-rest recorded: the run latest before the new one

		StringWriter log = new StringWriter();
		try (LogCapture ignored = new LogCapture(log)) {
			startDispatcherAndAwaitPasses(1);
			table.beforeComplete = null;
			awaitFreshPass();
			awaitFreshPass();
		}

		assertEquals(RunRequestProcessor.PROBLEM_CANCELLED, table.get(id).problem(), "the cancel stands");
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 0, 16));
		assertEquals(SchedulerStatus.STOPPED, db.status(SIM, 1, 16));
		assertEquals(2, messaging.stopSimulationMessages().size(), "one StopSimulation per job of the new run");
		assertEquals(List.of(kill(SIM, 0, 16, 1, 16)), htc.kills, "a precise kill of the new run's two jobs, once");
		assertRequest(staleStop, State.ACCEPTED, 0, null); // the older run: a no-op
		assertEquals(4, db.rows(SIM).size(), "no further run");
		assertEquals(1, count(log.toString(), "was cancelled while sched carried it out"), log.toString());
	}

	// ------------------------------------------------------------------------------------------- helpers

	private void startDispatcherAndAwaitPasses(int passes) throws InterruptedException {
		dispatcher = SimulationDispatcher.simulationDispatcherCreator(db, messaging, new MockMessagingService(), htc, table, true);
		assertTrue(dispatcher.dispatchThread.finishListener.awaitCompletedPasses(passes, PASS_TIMEOUT_MS),
				"dispatch thread did not complete " + passes + " passes");
	}

	/** Waits for a pass that started after this call: the one in progress (if any) does not count. */
	private void awaitFreshPass() throws InterruptedException {
		SimulationDispatcher.DispatchThread thread = dispatcher.dispatchThread;
		int target = thread.finishListener.getCompletedPasses() + 2;
		long deadline = System.currentTimeMillis() + PASS_TIMEOUT_MS;
		while (thread.finishListener.getCompletedPasses() < target) {
			assertTrue(System.currentTimeMillis() < deadline, "no fresh dispatch pass");
			synchronized (thread.dispatcherNotifyObject) {
				thread.dispatcherNotifyObject.notifyAll();
			}
			thread.finishListener.awaitCompletedPasses(thread.finishListener.getCompletedPasses() + 1, 200);
		}
	}

	private void assertRequest(long id, State state, Integer runID, String problem) {
		SimRunRequest r = table.get(id);
		assertEquals(state, r.state(), "request " + id + ": " + r);
		assertEquals(runID, r.runID(), "request " + id + " run: " + r);
		assertEquals(problem, r.problem(), "request " + id + " problem: " + r);
	}

	private int indexOfFrom(String event, int from) {
		return indexOfFrom(event, from, events.size());
	}

	private int indexOfFrom(String event, int from, int to) {
		synchronized (events) {
			for (int i = Math.max(0, from); i < Math.min(to, events.size()); i++) {
				if (events.get(i).equals(event)) return i;
			}
		}
		return -1;
	}

	private List<String> between(String startEvent, String endEvent) {
		synchronized (events) {
			int end = events.indexOf(endEvent);
			int start = events.subList(0, end).lastIndexOf(startEvent);
			return new ArrayList<>(events.subList(start + 1, end));
		}
	}

	private static int count(String text, String part) {
		int n = 0;
		for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
		return n;
	}

	/** Captures RunRequestProcessor's log output. */
	private static final class LogCapture implements AutoCloseable {
		private final WriterAppender appender;
		private final LoggerContext context = LoggerContext.getContext(false);
		private final org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger) RunRequestProcessor.lg;

		LogCapture(StringWriter target) {
			appender = WriterAppender.newBuilder().setTarget(target).setName("RunRequestProcessorTest-" + System.nanoTime())
					.setLayout(PatternLayout.newBuilder().withPattern("%level %msg%n").build()).build();
			appender.start();
			context.getConfiguration().addLoggerAppender(logger, appender);
			context.updateLoggers();
		}

		@Override
		public void close() {
			context.getConfiguration().getLoggerConfig(logger.getName()).removeAppender(appender.getName());
			context.updateLoggers();
			appender.stop();
		}
	}

	// ---------------------------------------------------------------------------------------- test doubles

	/** {@code vc_simulationjob} and the simulation table, with the database's semantics. */
	static class RunDB extends MockSimulationDB {
		private final List<String> events;
		private final List<SimulationJobStatus> rows = new ArrayList<>();
		private final Map<String, SpecialUser> users = new TreeMap<>();
		final List<KeyValue> failingRepLookups = Collections.synchronizedList(new ArrayList<>());
		/** runs when the engine reads the simulation's info, after the processor's own checks */
		volatile Consumer<KeyValue> onGetSimulationInfo;
		volatile boolean simulationInfoFails;
		/** inserts that succeed before every further insert fails; negative: never fail */
		volatile int insertsBeforeFailure = -1;
		/** runs once, just before job 1's latest task is read (another process inserting a run meanwhile) */
		volatile Runnable beforeReadingJob1;

		RunDB(List<String> events) {
			this.events = events;
			users.put(alice.getName(), new SpecialUser(alice.getName(), alice.getID(), new SpecialUser.SPECIAL_CLAIM[0]));
			users.put(admin.getName(), new SpecialUser(admin.getName(), admin.getID(), new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.admins}));
		}

		/** @param dispatchable whether the simulation's XML can be loaded (the mock Simulation has key 5 and is alice's) */
		void addSimulation(KeyValue simKey, User owner, int scanCount, boolean dispatchable) throws Exception {
			insertSimulationRep(new SimulationRep(simKey, BigDecimal.ONE, "sim" + simKey, owner, new KeyValue("3"), null, new cbit.vcell.solver.MathOverrides.Element[0]) {
				@Override
				public int getScanCount() {
					return scanCount;
				}
			});
			if (dispatchable) {
				Simulation simulation = DispatcherTestUtils.createMockSimulation(20, 20, 20, owner);
				assertEquals(simKey, simulation.getKey(), "the mock simulation has key 5");
				insertSimulation(owner, simulation);
			}
		}

		synchronized void addRun(KeyValue simKey, User owner, int run, int jobs, SchedulerStatus status, VCellServerID site) {
			for (int job = 0; job < jobs; job++) {
				Date now = new Date();
				rows.add(new SimulationJobStatus(site, new VCSimulationIdentifier(simKey, owner), job, now, status, run << 4,
						SimulationMessage.workerAccepted("test"), null,
						new SimulationExecutionStatus(now, "host", now, status.isDone() ? now : null, false, htcJobID)));
			}
		}

		/** One task row with an explicit task id and submit date (the jobs of a scan can be at different runs). */
		synchronized void addTask(KeyValue simKey, User owner, int job, int taskID, SchedulerStatus status, VCellServerID site, Date submitted) {
			rows.add(new SimulationJobStatus(site, new VCSimulationIdentifier(simKey, owner), job, submitted, status, taskID,
					SimulationMessage.workerAccepted("test"), null,
					new SimulationExecutionStatus(submitted, "host", submitted, status.isDone() ? submitted : null, false, htcJobID)));
		}

		synchronized List<SimulationJobStatus> rows(KeyValue simKey) {
			return rows.stream().filter(r -> r.getVCSimulationIdentifier().getSimulationKey().equals(simKey)).toList();
		}

		synchronized SimulationJobStatus row(KeyValue simKey, int job, int task) {
			for (SimulationJobStatus r : rows) {
				if (r.getVCSimulationIdentifier().getSimulationKey().equals(simKey) && r.getJobIndex() == job && r.getTaskID() == task) return r;
			}
			return null;
		}

		SchedulerStatus status(KeyValue simKey, int job, int task) {
			SimulationJobStatus r = row(simKey, job, task);
			return r == null ? null : r.getSchedulerStatus();
		}

		@Override
		public synchronized SimulationJobStatus getLatestSimulationJobStatus(KeyValue simKey, int jobIndex) {
			Runnable hook = beforeReadingJob1;
			if (jobIndex == 1 && hook != null) {
				beforeReadingJob1 = null;
				hook.run();
			}
			events.add("read latest " + simKey + " job " + jobIndex);
			SimulationJobStatus latest = null;
			for (SimulationJobStatus r : rows(simKey)) {
				if (r.getJobIndex() == jobIndex && (latest == null || r.getTaskID() > latest.getTaskID())) latest = r;
			}
			return latest;
		}

		@Override
		public synchronized void insertSimulationJobStatus(SimulationJobStatus status) throws SQLException {
			KeyValue simKey = status.getVCSimulationIdentifier().getSimulationKey();
			if (insertsBeforeFailure == 0) {
				throw new SQLException("connection lost while inserting job " + status.getJobIndex());
			}
			insertsBeforeFailure--;
			if (row(simKey, status.getJobIndex(), status.getTaskID()) != null) {
				throw new SQLException("unique constraint (sim_job_task_unique) violated");
			}
			events.add("insert " + simKey + " job " + status.getJobIndex() + " task " + status.getTaskID());
			rows.add(status);
		}

		@Override
		public synchronized SimulationJobStatus[] getActiveJobs(VCellServerID serverID) {
			events.add(serverID == null ? "pass reads active jobs" : "read active jobs of " + serverID);
			return rows.stream()
					.filter(r -> r.getSchedulerStatus().isActive())
					.filter(r -> serverID == null || r.getServerID().equals(serverID))
					.toArray(SimulationJobStatus[]::new);
		}

		@Override
		public synchronized void updateSimulationJobStatus(SimulationJobStatus newStatus, StateInfo stateInfo) throws UpdateSynchronizationException {
			KeyValue simKey = newStatus.getVCSimulationIdentifier().getSimulationKey();
			SimulationJobStatus stored = row(simKey, newStatus.getJobIndex(), newStatus.getTaskID());
			if (stored == null || stored.getSchedulerStatus().isDone()) {
				throw new UpdateSynchronizationException("job " + newStatus.getJobIndex() + " task " + newStatus.getTaskID() + " is done or missing");
			}
			events.add("update " + simKey + " job " + newStatus.getJobIndex() + " task " + newStatus.getTaskID() + " " + newStatus.getSchedulerStatus().name());
			rows.set(rows.indexOf(stored), newStatus);
		}

		@Override
		public synchronized SimulationStatus getSimulationStatus(KeyValue simKey) {
			events.add("read status of " + simKey);
			return new SimulationStatus(rows(simKey).toArray(new SimulationJobStatus[0]));
		}

		@Override
		public SimulationRep getSimulationRep(KeyValue simKey) throws DataAccessException, SQLException {
			if (failingRepLookups.contains(simKey)) {
				throw new DataAccessException("simulation " + simKey + " cannot be read");
			}
			return super.getSimulationRep(simKey);
		}

		@Override
		public SimulationInfo getSimulationInfo(User user, KeyValue simKey) throws DataAccessException {
			Consumer<KeyValue> hook = onGetSimulationInfo;
			if (hook != null) {
				hook.accept(simKey);
			}
			if (simulationInfoFails) {
				throw new DataAccessException("simulation " + simKey + " cannot be read");
			}
			try {
				return getSimulationRep(simKey) == null ? null : super.getSimulationInfo(user, simKey);
			} catch (SQLException e) {
				throw new DataAccessException(e.getMessage(), e);
			}
		}

		@Override
		public SpecialUser getUser(String username) {
			return users.get(username);
		}

		@Override
		public TreeMap<SpecialUser.SPECIAL_CLAIM, TreeMap<User, String>> getSpecialUsers() {
			TreeMap<User, String> admins = new TreeMap<>(new User.UserNameComparator());
			admins.put(users.get(admin.getName()), "");
			TreeMap<SpecialUser.SPECIAL_CLAIM, TreeMap<User, String>> map = new TreeMap<>();
			map.put(SpecialUser.SPECIAL_CLAIM.admins, admins);
			return map;
		}
	}

	/** {@code vc_simrunrequest}, with the conditional complete of SimRunRequestDbDriver. */
	static class RequestTable implements RunRequestProcessor.RunRequestStore {
		private final List<String> events;
		private final TreeMap<Long, SimRunRequest> rows = new TreeMap<>();
		private final List<Long> decided = new ArrayList<>();
		private long nextId = 1;
		final List<Integer> limits = Collections.synchronizedList(new ArrayList<>());
		volatile SQLException pollFailure;
		volatile int polls;
		/** runs before each complete, as another process deciding the row concurrently would */
		volatile Consumer<KeyValue> beforeComplete;
		/** runs once after a poll returned its rows (another process acting between sched's poll and its work) */
		volatile Runnable afterPoll;

		RequestTable(List<String> events) {
			this.events = events;
		}

		/** A START as the writer records it: baseTaskID is job 0's latest task id now, or -1. */
		long start(RunDB db, KeyValue simKey, User owner) {
			List<SimulationJobStatus> job0 = db.rows(simKey).stream().filter(r -> r.getJobIndex() == 0).toList();
			int base = job0.stream().mapToInt(SimulationJobStatus::getTaskID).max().orElse(-1);
			return add(simKey, THIS_SITE, Kind.START, owner, owner, base, null);
		}

		long stop(KeyValue simKey, User owner, User requester, int run) {
			return add(simKey, THIS_SITE, Kind.STOP, owner, requester, null, run);
		}

		synchronized long add(KeyValue simKey, VCellServerID site, Kind kind, User owner, User requester, Integer baseTaskID, Integer runID) {
			long id = nextId++;
			rows.put(id, new SimRunRequest(new KeyValue(Long.toString(id)), simKey, site, kind, owner.getID(), requester.getID(),
					baseTaskID, runID, State.PENDING, null, null, java.time.Instant.now(), null));
			return id;
		}

		@Override
		public synchronized SimRunRequest getSimRunRequest(KeyValue key) {
			return rows.get(Long.parseLong(key.toString()));
		}

		synchronized SimRunRequest get(long id) {
			return rows.get(id);
		}

		synchronized List<Long> decidedInOrder() {
			return new ArrayList<>(decided);
		}

		/** Another process's conditional update (e.g. a v1 stop cancelling a pending start). */
		synchronized void decide(KeyValue key, State state, String problem) {
			SimRunRequest r = rows.get(Long.parseLong(key.toString()));
			if (r.state() == State.PENDING) {
				rows.put(Long.parseLong(key.toString()), with(r, state, r.runID(), problem, "decided elsewhere"));
			}
		}

		@Override
		public synchronized List<SimRunRequest> getPendingSimRunRequests(VCellServerID serverID, int limit) throws SQLException {
			polls++;
			limits.add(limit);
			events.add("pass reads requests");
			if (pollFailure != null) {
				throw pollFailure;
			}
			List<SimRunRequest> pending = rows.values().stream()
					.filter(r -> r.serverID().equals(serverID) && r.state() == State.PENDING)
					.limit(limit)
					.toList();
			Runnable hook = afterPoll;
			if (hook != null) {
				afterPoll = null;
				hook.run();
			}
			return pending;
		}

		@Override
		public boolean completeSimRunRequest(KeyValue key, State state, Integer runID, String problem, String detail) {
			Consumer<KeyValue> hook = beforeComplete;
			if (hook != null) {
				hook.accept(key);
			}
			synchronized (this) {
				long id = Long.parseLong(key.toString());
				SimRunRequest r = rows.get(id);
				if (r != null && r.state() == State.PENDING) {
					rows.put(id, with(r, state, runID != null ? runID : r.runID(), problem, detail));
					decided.add(id);
					events.add("complete " + id + " " + state);
					return true;
				}
				return r != null && r.state() == state && java.util.Objects.equals(r.problem(), problem)
						&& (runID == null || runID.equals(r.runID()));
			}
		}

		private static SimRunRequest with(SimRunRequest r, State state, Integer runID, String problem, String detail) {
			return new SimRunRequest(r.id(), r.simKey(), r.serverID(), r.kind(), r.ownerKey(), r.requesterKey(), r.baseTaskID(),
					runID, state, problem, detail, r.createDate(), java.time.Instant.now());
		}
	}

	/** Records what is sent on the topics, in order with the other events. */
	static class RecordingMessaging extends MockMessagingService {
		private final List<String> events;
		final List<VCMessage> serviceControl = Collections.synchronizedList(new ArrayList<>());
		private final MockVCMessageSession session = new MockVCMessageSession() {
			@Override
			public void sendTopicMessage(VCellTopic topic, VCMessage message) throws VCMessagingException {
				if (topic == VCellTopic.ServiceControlTopic) {
					serviceControl.add(message);
					events.add("send ServiceControlTopic " + message.getStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY)
							+ " " + message.getLongProperty(MessageConstants.SIMKEY_PROPERTY)
							+ " job " + message.getIntProperty(MessageConstants.JOBINDEX_PROPERTY)
							+ " task " + message.getIntProperty(MessageConstants.TASKID_PROPERTY));
				} else {
					events.add("send " + topic.getName());
				}
				super.sendTopicMessage(topic, message);
			}
		};

		RecordingMessaging(List<String> events) {
			this.events = events;
		}

		@Override
		public cbit.vcell.message.VCMessageSession createProducerSession() {
			return session;
		}

		List<VCMessage> stopSimulationMessages() {
			synchronized (serviceControl) {
				return serviceControl.stream()
						.filter(m -> {
							try {
								return MessageConstants.MESSAGE_TYPE_STOPSIMULATION_VALUE.equals(m.getStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY));
							} catch (Exception e) {
								return false;
							}
						}).toList();
			}
		}
	}

	/** Records killJobs calls; the partition can be made full so that waiting jobs are held. */
	static class RecordingHtc extends MockHtcProxy {
		private final List<String> events;
		final List<String> kills = Collections.synchronizedList(new ArrayList<>());
		volatile HtcProxy.PartitionStatistics partitionStatistics = new HtcProxy.PartitionStatistics(1, 20, 100);

		RecordingHtc(MockSimulationDB db, List<String> events) {
			super(null, "htcUser", db);
			this.events = events;
		}

		@Override
		public void killJobs(String htcJobSubstring) {
			kills.add("kill " + htcJobSubstring);
			events.add("kill " + htcJobSubstring);
		}

		/** the precise kill of the tasks a stop set STOPPED (#2442), recorded as "kill name1,name2" */
		@Override
		public void killJobsNamed(Collection<String> jobNames) {
			if (jobNames.isEmpty()) {
				return; // as HtcProxy.killJobsNamed: an empty list kills nothing
			}
			kills.add("kill " + String.join(",", jobNames));
			events.add("kill " + String.join(",", jobNames));
		}

		@Override
		public HtcProxy.PartitionStatistics getPartitionStatistics() {
			return partitionStatistics;
		}
	}
}
