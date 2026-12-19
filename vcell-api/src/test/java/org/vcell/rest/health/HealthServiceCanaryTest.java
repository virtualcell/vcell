package org.vcell.rest.health;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.rest.health.HealthService.HealthEvent;
import org.vcell.rest.health.HealthService.HealthEventType;
import org.vcell.rest.server.SimResultsReader;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.util.document.VCellServerID;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.SimRunRequestWriter;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationJobStatus.SimulationQueueID;
import cbit.vcell.server.SimulationQueueEntryStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.DataSetTimeSeries;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * The {@code /health} canary starts its simulation with a START run request in the database, as {@code /api/v2} run
 * control does, not over RPC (plan §5.1.2 item 2, D-26): it waits for sched to accept the request before it follows
 * the run's status, fails on a rejected start, and stops (cancels) a run that does not finish. The database, sched and
 * storage are stood in for; {@code SimRunRequestWriter}'s checks and inserts are covered by vcell-rest's run-control
 * tests against a database.
 */
@Tag("Fast")
public class HealthServiceCanaryTest {

	private static final User NAGIOS = new User("vcellNagios", new KeyValue("33"));
	private static final KeyValue BIOMODEL = new KeyValue("5001");
	private static final KeyValue SIM = new KeyValue("5002");
	private static final KeyValue START_REQUEST = new KeyValue("900");
	private static final KeyValue STOP_REQUEST = new KeyValue("901");

	/** What happened, in order: every run-control and storage call, and every health event. */
	private final List<String> log = new ArrayList<>();
	/** The start request's state at each read; the last one repeats. */
	private final Deque<SimRunRequest.State> startStates = new ArrayDeque<>();
	/** The simulation's status at each read after acceptance; the last one repeats. */
	private final Deque<SchedulerStatus> statuses = new ArrayDeque<>();

	private static SimRunRequest request(KeyValue id, SimRunRequest.Kind kind, SimRunRequest.State state, Integer runID,
										 String problem, String detail) {
		return new SimRunRequest(id, SIM, VCellServerID.getServerID("REL"), kind, NAGIOS.getID(), NAGIOS.getID(),
				kind == SimRunRequest.Kind.START ? -1 : null, runID, state, problem, detail, Instant.now(),
				state == SimRunRequest.State.PENDING ? null : Instant.now());
	}

	private static SimulationStatus status(SchedulerStatus schedulerStatus) {
		Date now = new Date();
		SimulationExecutionStatus exe = new SimulationExecutionStatus(now, "compute-1", now,
				schedulerStatus.isDone() ? now : null, schedulerStatus == SchedulerStatus.COMPLETED,
				new HtcJobID("1234", HtcJobID.BatchSystemType.SLURM));
		SimulationJobStatus job = new SimulationJobStatus(VCellServerID.getServerID("REL"), new VCSimulationIdentifier(SIM, NAGIOS), 0,
				now, schedulerStatus, 16, SimulationMessage.create(SimulationMessage.DetailedState.JOB_WAITING, "test", null),
				new SimulationQueueEntryStatus(now, 0, SimulationQueueID.QUEUE_ID_NULL), exe);
		return new SimulationStatus(new SimulationJobStatus[]{job});
	}

	/** Sched's side of run control: the requests the canary records, and their states as sched decides them. */
	private final class FakeRunRequests extends SimRunRequestWriter {
		FakeRunRequests() {
			super(null, null, null, () -> 100);
		}

		@Override
		public SimRunRequest recordStartRequest(SimulationRep simRep, User requester, AdminCheck adminCheck) {
			log.add("record START of " + simRep.getKey() + " by " + requester.getName());
			return request(START_REQUEST, SimRunRequest.Kind.START, SimRunRequest.State.PENDING, null, null, null);
		}

		@Override
		public SimRunRequest getRunRequest(KeyValue requestKey) {
			if (STOP_REQUEST.equals(requestKey)) {
				return request(STOP_REQUEST, SimRunRequest.Kind.STOP, SimRunRequest.State.ACCEPTED, 1, null, null);
			}
			SimRunRequest.State state = startStates.size() > 1 ? startStates.poll() : startStates.peek();
			log.add("start request " + state);
			return state == SimRunRequest.State.REJECTED
					? request(START_REQUEST, SimRunRequest.Kind.START, state, null, "too-many-jobs", "over the limit")
					: request(START_REQUEST, SimRunRequest.Kind.START, state, state == SimRunRequest.State.ACCEPTED ? 1 : null, null, null);
		}

		@Override
		public KeyValue dataSimulationKey(KeyValue simKey) {
			return simKey;
		}

		@Override
		public SimRunRequest stopLatestRun(KeyValue dataSimKey, User requester) {
			log.add("stop " + dataSimKey + " by " + requester.getName());
			return request(STOP_REQUEST, SimRunRequest.Kind.STOP, SimRunRequest.State.PENDING, 1, null, null);
		}
	}

	private final class FakeResults extends SimResultsReader {
		FakeResults(File root) throws Exception {
			super(root, null, 100_000);
		}

		@Override
		public DataSetTimeSeries getDataSetTimeSeries(VCDataIdentifier vcdID, String[] variableNames) {
			log.add("read results " + vcdID.getID() + " " + Arrays.toString(variableNames));
			return null;
		}
	}

	/** The canary over the fakes, with a clock that {@link #pause} moves on. */
	private final class TestHealthService extends HealthService {
		long clock = 1_000_000;

		TestHealthService() throws Exception {
			super(null, new FakeRunRequests(), new FakeResults(Files.createTempDirectory("simdata").toFile()), true, true, null);
		}

		@Override
		protected SavedCanary saveCanaryModel(User user) {
			log.add("save model as " + user.getName());
			return new SavedCanary(BIOMODEL, SIM, user);
		}

		@Override
		protected SimulationRep readSimulationRep(KeyValue simKey) {
			return new SimulationRep(simKey, new BigDecimal(simKey.toString()), "sim", NAGIOS, new KeyValue("7"), null,
					new MathOverrides.Element[0]);
		}

		@Override
		protected SimulationStatus readSimulationStatus(KeyValue simKey) {
			// before sched accepts the start there are no job rows (the previous status is never read here)
			SchedulerStatus s = statuses.size() > 1 ? statuses.poll() : statuses.peek();
			log.add("status " + s);
			return s == null ? null : status(s);
		}

		@Override
		protected void deleteCanaryModel(User user, KeyValue bioModelKey) {
			log.add("delete model " + bioModelKey);
		}

		@Override
		protected long now() {
			return clock;
		}

		@Override
		protected void pause(long millis) {
			clock += millis;
		}
	}

	private List<String> run(TestHealthService health) {
		health.runCanaryOnce(NAGIOS);
		List<String> events = new ArrayList<>();
		for (HealthEvent e : health.query(0, Long.MAX_VALUE)) {
			// a failure's message is "simulation failed (<id>): <why>"; keep the why
			events.add(e.eventType + (e.eventType == HealthEventType.RUNSIM_FAILED ? ": " + e.message.substring(e.message.indexOf("): ") + 3) : ""));
		}
		return events;
	}

	@Test
	public void theCanaryStartsWithARunRequestAndFollowsTheRunOnceSchedAcceptsIt() throws Exception {
		startStates.addAll(List.of(SimRunRequest.State.PENDING, SimRunRequest.State.PENDING, SimRunRequest.State.ACCEPTED));
		statuses.addAll(List.of(SchedulerStatus.RUNNING, SchedulerStatus.COMPLETED));
		TestHealthService health = new TestHealthService();

		List<String> events = run(health);

		assertEquals(List.of("RUNSIM_START", "RUNSIM_SUBMIT", "RUNSIM_SUCCESS"), events);
		assertEquals(List.of(
				"save model as vcellNagios",
				"record START of 5002 by vcellNagios",
				"start request PENDING",
				"start request PENDING",
				"start request ACCEPTED",
				"status RUNNING",
				"status COMPLETED",
				"read results SimID_5002_0_ [t]",
				"delete model 5001"), log);
		// the status is read only after sched accepted the start, and nothing is stopped after a completed run
	}

	@Test
	public void submittedIsReportedWhenSchedAcceptsTheStart() throws Exception {
		startStates.addAll(List.of(SimRunRequest.State.PENDING, SimRunRequest.State.ACCEPTED));
		statuses.add(SchedulerStatus.COMPLETED);
		TestHealthService health = new TestHealthService();
		health.runCanaryOnce(NAGIOS);

		HealthEvent[] events = health.query(0, Long.MAX_VALUE);
		assertEquals(HealthEventType.RUNSIM_SUBMIT, events[1].eventType);
		assertTrue(events[1].message.contains("simulation SimID_5002_0_0 submitted"), events[1].message);
	}

	@Test
	public void aRejectedStartFailsTheCheck_andTheModelIsDeleted() throws Exception {
		startStates.addAll(List.of(SimRunRequest.State.PENDING, SimRunRequest.State.REJECTED));
		TestHealthService health = new TestHealthService();

		List<String> events = run(health);

		assertEquals(2, events.size(), events.toString());
		assertEquals("RUNSIM_START", events.get(0));
		assertTrue(events.get(1).startsWith("RUNSIM_FAILED: start request 900 was REJECTED: too-many-jobs: over the limit"), events.get(1));
		assertTrue(log.stream().noneMatch(l -> l.startsWith("status ")), "no status read for a rejected start: " + log);
		assertEquals("delete model 5001", log.get(log.size() - 1));
	}

	@Test
	public void aStartSchedNeverCarriesOutTimesOut_isCancelledByAStop_beforeTheModelIsDeleted() throws Exception {
		startStates.add(SimRunRequest.State.PENDING);
		TestHealthService health = new TestHealthService();

		List<String> events = run(health);

		assertEquals(2, events.size(), events.toString());
		assertTrue(events.get(1).startsWith("RUNSIM_FAILED: simulation took longer than"), events.get(1));
		assertTrue(events.get(1).contains("never carried out by sched"), events.get(1));
		int stop = log.indexOf("stop 5002 by vcellNagios");
		assertTrue(stop > 0, log.toString());
		assertEquals(log.size() - 1, log.indexOf("delete model 5001"), "the model is deleted last, after the stop: " + log);
	}

	@Test
	public void aRunThatDoesNotFinishIsStopped() throws Exception {
		startStates.add(SimRunRequest.State.ACCEPTED);
		statuses.add(SchedulerStatus.RUNNING);
		TestHealthService health = new TestHealthService();

		List<String> events = run(health);

		assertTrue(events.get(events.size() - 1).startsWith("RUNSIM_FAILED: simulation took longer than"), events.toString());
		assertTrue(log.contains("stop 5002 by vcellNagios"), log.toString());
	}

	@Test
	public void aRunThatFailsFailsTheCheck_withoutAStop() throws Exception {
		startStates.add(SimRunRequest.State.ACCEPTED);
		statuses.addAll(List.of(SchedulerStatus.WAITING, SchedulerStatus.FAILED));
		TestHealthService health = new TestHealthService();

		List<String> events = run(health);

		assertEquals(List.of("RUNSIM_START", "RUNSIM_SUBMIT"), events.subList(0, 2));
		assertTrue(events.get(2).startsWith("RUNSIM_FAILED: failed: "), events.toString());
		assertTrue(log.stream().noneMatch(l -> l.startsWith("stop ")), log.toString());
		assertTrue(log.stream().noneMatch(l -> l.startsWith("read results")), log.toString());
	}
}
