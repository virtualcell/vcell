package cbit.vcell.message.server.dispatcher;

import cbit.vcell.modeldb.EventLogTable;
import cbit.vcell.modeldb.JobEvent;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.RunningStateInfo;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which job-row writes get a {@code simulation-job} event, and what the event holds (docs/sched-event-log-proposal.md
 * §3.4, §3.5, and the payload-size rule decided 2026-12-01). The database half is in {@code SchedEventLogSqlTest}.
 */
@Tag("Fast")
public class JobEventWriterTest {

	private static final VCellServerID SITE = VCellServerID.getServerID("test");
	private static final User OWNER = new User("owner", new KeyValue("7"));
	private static final KeyValue SIM = new KeyValue("1234");
	private static final long T0 = 1_780_000_000_000L;

	private final AtomicLong clock = new AtomicLong(T0);
	private final List<String> lost = new ArrayList<>();
	private final AtomicInteger job0Reads = new AtomicInteger();
	private List<SimulationJobQuery.Job0Task> job0Tasks = List.of();

	private JobEventWriter writer(boolean enabled) {
		return new JobEventWriter(new JobEventWriter.Settings(enabled, 30_000L), clock::get,
				simKey -> {
					job0Reads.incrementAndGet();
					return job0Tasks;
				},
				(subject, cause) -> lost.add(subject + ": " + cause));
	}

	private static SimulationJobStatus status(int jobIndex, int taskID, SchedulerStatus state, SimulationMessage message,
											  boolean hasData, HtcJobID htc, Date submitDate) {
		SimulationExecutionStatus exe = new SimulationExecutionStatus(new Date(T0), "host1", new Date(T0), null, hasData, htc);
		return new SimulationJobStatus(SITE, new VCSimulationIdentifier(SIM, OWNER), jobIndex, submitDate, state, taskID,
				message, null, exe);
	}

	private static SimulationJobStatus status(SchedulerStatus state, boolean hasData, HtcJobID htc) {
		return status(0, 16, state, SimulationMessage.workerProgress(0.5), hasData, htc, new Date(T0));
	}

	private static SimulationJob parse(JobEvent event) throws Exception {
		return WireJson.MAPPER.readValue(event.payload(), SimulationJob.class);
	}

	/** The payload's length as stored (ASCII JSON, cbit.vcell.modeldb.AsciiStoredText#json), which the limit is on. */
	private static int bytes(String s) {
		return cbit.vcell.modeldb.AsciiStoredText.json(s).length();
	}

	// ------------------------------------------------------------------ coalescing (§3.5)

	@Test
	public void progressIsCoalescedToOncePerIntervalAndTransitionsNeverAre() {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);

		RunningStateInfo firstProgress = new RunningStateInfo(0.1, 1);
		JobEvent first = w.eventForUpdate(running, firstProgress);
		assertNotNull(first, "no entry yet: the first write this process sees gets an event");
		w.written(running, firstProgress, first);

		clock.addAndGet(5_000);
		assertNull(w.eventForUpdate(running, new RunningStateInfo(0.2, 2)), "progress 5 s later is coalesced");
		clock.addAndGet(24_999);
		assertNull(w.eventForUpdate(running, new RunningStateInfo(0.3, 3)), "29.999 s: still coalesced");
		clock.addAndGet(1);
		RunningStateInfo progressAfter30 = new RunningStateInfo(0.4, 4);
		JobEvent after30 = w.eventForUpdate(running, progressAfter30);
		assertNotNull(after30, "30 s after the last event: progress gets an event");
		w.written(running, progressAfter30, after30);

		clock.addAndGet(1_000);
		JobEvent completed = w.eventForUpdate(status(SchedulerStatus.COMPLETED, false, null), null); // only the status differs
		assertNotNull(completed, "a transition 1 s after a progress event is never coalesced");
	}

	@Test
	public void firstDataAndANewBatchJobIdAreNotCoalesced() {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);
		w.written(running, w.eventForUpdate(running, null));

		clock.addAndGet(1_000);
		SimulationJobStatus withBatchId = status(SchedulerStatus.RUNNING, false, new HtcJobID("777", HtcJobID.BatchSystemType.SLURM));
		JobEvent accepted = w.eventForUpdate(withBatchId, null);
		assertNotNull(accepted, "the batch job id changed");
		w.written(withBatchId, accepted);

		clock.addAndGet(1_000);
		SimulationJobStatus withData = status(SchedulerStatus.RUNNING, true, new HtcJobID("777", HtcJobID.BatchSystemType.SLURM));
		JobEvent data = w.eventForUpdate(withData, null);
		assertNotNull(data, "first data");
		w.written(withData, data);

		clock.addAndGet(1_000);
		assertNull(w.eventForUpdate(withData, null), "nothing changed, within the interval");
	}

	@Test
	public void theFirstProgressAfterTheRunningTransitionIsNotCoalesced() {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);
		// the STARTING worker event: RUNNING without progress
		w.written(running, null, w.eventForUpdate(running, null));

		clock.addAndGet(12_000);
		RunningStateInfo firstProgress = new RunningStateInfo(0.087, 1);
		JobEvent first = w.eventForUpdate(running, firstProgress);
		assertNotNull(first, "the first progress 12 s after 'running' gets an event inside the interval");
		w.written(running, firstProgress, first);

		clock.addAndGet(10_000);
		assertNull(w.eventForUpdate(running, new RunningStateInfo(0.232, 2)), "after that, progress is coalesced as before");
	}

	// ------------------------------------------------------------------ estimated duration (langevin only)

	@Test
	public void theEstimateReachesTheEvent() throws Exception {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);
		SimulationJob job = parse(w.eventForUpdate(running, new RunningStateInfo(0.5, 10, 185)));
		assertEquals(185, job.estimatedDurationSeconds(), "total duration in seconds, as the worker event sent it");
		assertEquals(0.5, job.progress());
	}

	@Test
	public void anEstimateThatAppearsOrMovesMoreThanTheThresholdIsNotCoalesced() {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);
		// the values follow ESTIMATE_CHANGE_PERCENT: step = that percent of 1000 s (50 s at 5%)
		int step = 1000 * JobEventWriter.ESTIMATE_CHANGE_PERCENT / 100;
		RunningStateInfo noEstimate = new RunningStateInfo(0.1, 1);
		w.written(running, noEstimate, w.eventForUpdate(running, noEstimate));

		clock.addAndGet(5_000);
		RunningStateInfo appears = new RunningStateInfo(0.2, 2, 1000);
		JobEvent first = w.eventForUpdate(running, appears);
		assertNotNull(first, "the first estimate gets an event inside the interval");
		w.written(running, appears, first);

		clock.addAndGet(5_000);
		RunningStateInfo up = new RunningStateInfo(0.3, 3, 1000 + step + 1);
		JobEvent longer = w.eventForUpdate(running, up);
		assertNotNull(longer, "more than ESTIMATE_CHANGE_PERCENT longer");
		w.written(running, up, longer);

		clock.addAndGet(5_000);
		assertNotNull(w.eventForUpdate(running, new RunningStateInfo(0.4, 4, 1000 + step + 1 - 2 * step)),
				"more than ESTIMATE_CHANGE_PERCENT shorter");
	}

	@Test
	public void aSmallEstimateChangeIsStillCoalesced() throws Exception {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);
		// the values follow ESTIMATE_CHANGE_PERCENT: step = that percent of 1000 s (50 s at 5%)
		int step = 1000 * JobEventWriter.ESTIMATE_CHANGE_PERCENT / 100;
		RunningStateInfo start = new RunningStateInfo(0.1, 1, 1000);
		w.written(running, start, w.eventForUpdate(running, start));

		clock.addAndGet(5_000);
		assertNull(w.eventForUpdate(running, new RunningStateInfo(0.2, 2, 1000 + step)), "exactly ESTIMATE_CHANGE_PERCENT longer: coalesced");
		clock.addAndGet(5_000);
		assertNull(w.eventForUpdate(running, new RunningStateInfo(0.3, 3, 1000 - step)), "exactly ESTIMATE_CHANGE_PERCENT shorter: coalesced");
		clock.addAndGet(5_000);
		assertNull(w.eventForUpdate(running, new RunningStateInfo(0.4, 4)), "no estimate is no change");
		clock.addAndGet(5_000);
		assertNull(w.eventForUpdate(running, new RunningStateInfo(0.5, 5, 0)), "0 is unknown, no change");

		clock.addAndGet(10_000);  // 30 s after the last event
		JobEvent after30 = w.eventForUpdate(running, new RunningStateInfo(0.6, 6, 1000 + step / 2));
		assertNotNull(after30, "the progress interval still applies");
		assertEquals(1000 + step / 2, parse(after30).estimatedDurationSeconds(), "and the event carries the current estimate");
	}

	@Test
	public void aWriteThatWasNotCommittedDoesNotSuppressTheNextEvent() {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);
		assertNotNull(w.eventForUpdate(running, null));
		// the write failed (no written() call): the next write still gets its event
		clock.addAndGet(1_000);
		assertNotNull(w.eventForUpdate(running, null));
	}

	@Test
	public void aDoneStatusDropsTheEntry() {
		JobEventWriter w = writer(true);
		SimulationJobStatus running = status(SchedulerStatus.RUNNING, false, null);
		w.written(running, w.eventForUpdate(running, null));
		SimulationJobStatus stopped = status(SchedulerStatus.STOPPED, false, null);
		w.written(stopped, w.eventForUpdate(stopped, null));
		clock.addAndGet(1_000);
		assertNotNull(w.eventForUpdate(running, null), "the entry went with the done status");
	}

	@Test
	public void everyInsertGetsAnEvent() {
		JobEventWriter w = writer(true);
		SimulationJobStatus waiting = status(0, 16, SchedulerStatus.WAITING, SimulationMessage.MESSAGE_JOB_WAITING, false, null, new Date(T0));
		JobEvent e = w.eventForInsert(waiting);
		assertNotNull(e);
		w.written(waiting, e);
		assertNotNull(w.eventForInsert(waiting), "an insert is never coalesced");
	}

	@Test
	public void killSwitchOffBuildsNothing() {
		JobEventWriter w = writer(false);
		SimulationJobStatus waiting = status(1, 16, SchedulerStatus.WAITING, SimulationMessage.MESSAGE_JOB_WAITING, false, null, new Date(T0));
		assertNull(w.eventForInsert(waiting));
		assertNull(w.eventForUpdate(status(SchedulerStatus.RUNNING, false, null), null));
		assertNull(w.eventForUpdate(status(SchedulerStatus.COMPLETED, true, null), null));
		assertEquals(0, job0Reads.get(), "not even job 0's tasks are read");
		assertEquals(List.of(), lost);
	}

	@Test
	public void settingsDefaultToOnAnd30Seconds() {
		assertTrue(JobEventWriter.Settings.parseEnabled(null));
		assertTrue(JobEventWriter.Settings.parseEnabled(""), "an empty value is not 'off'");
		assertTrue(JobEventWriter.Settings.parseEnabled("true"));
		assertFalse(JobEventWriter.Settings.parseEnabled("false"));
		assertFalse(JobEventWriter.Settings.parseEnabled(" FALSE "));
		for (String off : List.of("0", "off", "OFF", "Off", "no", "NO", " No ")) {
			assertFalse(JobEventWriter.Settings.parseEnabled(off), "'" + off + "' turns events off");
		}
		for (String on : List.of("1", "on", "yes", "TRUE")) {
			assertTrue(JobEventWriter.Settings.parseEnabled(on), "'" + on + "' leaves events on");
		}
		assertEquals(30, JobEventWriter.Settings.parseIntervalSeconds(null));
		assertEquals(30, JobEventWriter.Settings.parseIntervalSeconds(" "));
		assertEquals(30, JobEventWriter.Settings.parseIntervalSeconds("-5"));
		assertEquals(30, JobEventWriter.Settings.parseIntervalSeconds("thirty"));
		assertEquals(5, JobEventWriter.Settings.parseIntervalSeconds("5"));
		assertEquals(0, JobEventWriter.Settings.parseIntervalSeconds("0"));
	}

	// ------------------------------------------------------------------ the payload (§3.4)

	@Test
	public void thePayloadIsTheSimulationJobRecordWithInternalDetails() throws Exception {
		JobEventWriter w = writer(true);
		HtcJobID htc = new HtcJobID("777", HtcJobID.BatchSystemType.SLURM);
		SimulationJobStatus running = status(0, 33, SchedulerStatus.RUNNING, SimulationMessage.workerProgress(0.25), true, htc, new Date(T0));
		JobEvent e = w.eventForUpdate(running, new RunningStateInfo(0.5, 10));
		assertEquals("simulations/1234/jobs/0", e.subject());
		SimulationJob job = parse(e);
		assertEquals("1234", job.simulationId());
		assertEquals("2", job.runId(), "job 0: its own run (33 >> 4)");
		assertEquals("33", job.taskId());
		assertEquals(JobState.RUNNING, job.state());
		assertEquals(0.5, job.progress(), "progress from the worker event, not the stored message");
		assertNull(job.estimatedDurationSeconds(), "no estimate given: none in the event");
		assertEquals("host1", job.computeHost(), "internal details: events go only to the owner");
		assertEquals("SLURM:777", job.batchJobId());
		assertEquals("TEST", job.site());
		assertTrue(job.hasData());
		assertEquals(0, job0Reads.get(), "job 0 needs no read");
	}

	@Test
	public void anotherJobsRunIsJob0sRunReadOncePerTask() throws Exception {
		JobEventWriter w = writer(true);
		// job 0 started at run 0 and run 2 (a partial start in between moved only job 0); job 1's task 16 belongs to
		// job 0's run 2 start, submitted in the same second
		job0Tasks = List.of(new SimulationJobQuery.Job0Task(0, new Date(T0 - 600_000)), new SimulationJobQuery.Job0Task(32, new Date(T0)));
		SimulationJobStatus job1 = status(1, 16, SchedulerStatus.WAITING, SimulationMessage.MESSAGE_JOB_WAITING, false, null, new Date(T0 + 400));
		JobEvent waiting = w.eventForInsert(job1);
		assertEquals("2", parse(waiting).runId(), "job 0's run, not the job's own (16 >> 4 = 1)");
		assertEquals("16", parse(waiting).taskId(), "the job's own task");
		assertEquals("simulations/1234/jobs/1", waiting.subject());
		w.written(job1, waiting);
		SimulationJobStatus dispatched = status(1, 16, SchedulerStatus.DISPATCHED, SimulationMessage.MESSAGE_JOB_DISPATCHED, false, null, new Date(T0 + 400));
		assertEquals("2", parse(w.eventForUpdate(dispatched, null)).runId());
		assertEquals(1, job0Reads.get(), "job 0's tasks read once for the task");
	}

	@Test
	public void anEventThatCannotBeBuiltIsLostAndTheWriteGoesOn() {
		JobEventWriter w = new JobEventWriter(new JobEventWriter.Settings(true, 30_000L), clock::get,
				simKey -> {
					throw new SQLException("connection refused");
				},
				(subject, cause) -> lost.add(subject + ": " + cause.getMessage()));
		SimulationJobStatus job1 = status(1, 16, SchedulerStatus.WAITING, SimulationMessage.MESSAGE_JOB_WAITING, false, null, new Date(T0));
		assertNull(w.eventForInsert(job1), "no event, no exception");
		assertEquals(List.of("simulations/1234/jobs/1: connection refused"), lost);
	}

	@Test
	public void aShortMessageIsKeptWhole() throws Exception {
		SimulationJobStatus failed = status(0, 16, SchedulerStatus.FAILED, SimulationMessage.jobFailed("solver diverged"), false, null, new Date(T0));
		JobEvent e = writer(true).eventForUpdate(failed, null);
		assertEquals("solver diverged", parse(e).message());
	}

	@Test
	public void aLongAsciiMessageIsCutTo2000CharactersAndFits() throws Exception {
		String message = "x".repeat(5000);
		SimulationJobStatus failed = status(0, 16, SchedulerStatus.FAILED, SimulationMessage.jobFailed(message), false, null, new Date(T0));
		JobEvent e = writer(true).eventForUpdate(failed, null);
		assertTrue(bytes(e.payload()) <= EventLogTable.PAYLOAD_MAX_BYTES, bytes(e.payload()) + " bytes");
		String cut = parse(e).message();
		assertEquals("x".repeat(JobEventWriter.MESSAGE_MAX_CHARS) + JobEventWriter.CUT_MARK, cut);
		assertEquals(message, failed.getSimulationMessage().getDisplayMessage(), "the status (the job row) keeps its message");
	}

	@Test
	public void aLongMultiByteMessageIsCutFurtherUntilThePayloadFits() throws Exception {
		// 2,000 characters of 'é' are 12,000 bytes as stored (6 each, ASCII-escaped), and the message and the phase
		// carry the same text: halved to 250 characters, 3,000 bytes for the two (the job row keeps the full message)
		String message = "é".repeat(3000);
		SimulationJobStatus failed = status(0, 16, SchedulerStatus.FAILED, SimulationMessage.jobFailed(message), false, null, new Date(T0));
		JobEvent e = writer(true).eventForUpdate(failed, null);
		assertTrue(bytes(e.payload()) <= EventLogTable.PAYLOAD_MAX_BYTES, bytes(e.payload()) + " bytes");
		String cut = parse(e).message();
		assertTrue(cut.length() > 200 && cut.endsWith(JobEventWriter.CUT_MARK), "cut, but still useful: " + cut.length());
		assertTrue(message.startsWith(cut.substring(0, cut.length() - 1)), "a prefix of the message");
		// control: by bytes of UTF-8 the payload is well under the limit, so only the stored measure cut it this far
		assertTrue(e.payload().getBytes(StandardCharsets.UTF_8).length < 2000, "control");
	}

	@Test
	public void fourByteCharactersAreNeverSplit() throws Exception {
		String message = "😀".repeat(3000); // U+1F600, a surrogate pair, 4 bytes of UTF-8
		SimulationJobStatus failed = status(0, 16, SchedulerStatus.FAILED, SimulationMessage.jobFailed(message), false, null, new Date(T0));
		JobEvent e = writer(true).eventForUpdate(failed, null);
		assertTrue(bytes(e.payload()) <= EventLogTable.PAYLOAD_MAX_BYTES, bytes(e.payload()) + " bytes");
		String cut = parse(e).message();
		String body = cut.substring(0, cut.length() - 1);
		assertEquals(0, body.length() % 2, "whole surrogate pairs only");
		assertTrue(message.startsWith(body));
		assertEquals(body, new String(body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8), "no lone surrogate");
	}

	@Test
	public void controlCharactersThatJsonEscapesToSixBytesStillFit() throws Exception {
		String message = "\u0001".repeat(2000); // each is written as \u0001: 12,000 bytes of JSON
		SimulationJobStatus failed = status(0, 16, SchedulerStatus.FAILED, SimulationMessage.jobFailed(message), false, null, new Date(T0));
		JobEvent e = writer(true).eventForUpdate(failed, null);
		assertTrue(bytes(e.payload()) <= EventLogTable.PAYLOAD_MAX_BYTES, bytes(e.payload()) + " bytes");
		assertNotNull(parse(e).message());
	}

	@Test
	public void aLongPhaseIsCutLikeTheMessage() throws Exception {
		String phase = "meshing ".repeat(800).trim(); // 6,399 characters
		SimulationJobStatus running = status(0, 16, SchedulerStatus.RUNNING, SimulationMessage.solverProgressPhase(phase), false, null, new Date(T0));
		JobEvent e = writer(true).eventForUpdate(running, null);
		assertTrue(bytes(e.payload()) <= EventLogTable.PAYLOAD_MAX_BYTES, bytes(e.payload()) + " bytes");
		SimulationJob job = parse(e);
		assertTrue(job.phase().endsWith(JobEventWriter.CUT_MARK));
		assertTrue(job.message().endsWith(JobEventWriter.CUT_MARK));
	}

	@Test
	public void cutCountsCodePoints() {
		assertNull(JobEventWriter.cut(null, 5));
		assertEquals("abc", JobEventWriter.cut("abc", 3));
		assertEquals("ab" + JobEventWriter.CUT_MARK, JobEventWriter.cut("abc", 2));
		assertNull(JobEventWriter.cut("abc", 0));
		assertEquals("😀" + JobEventWriter.CUT_MARK, JobEventWriter.cut("😀😀", 1));
	}

	// ------------------------------------------------------------------ dates and host as the row SQL stores them

	private static SimulationJobStatus withExe(SchedulerStatus state, SimulationExecutionStatus exe) {
		return new SimulationJobStatus(SITE, new VCSimulationIdentifier(SIM, OWNER), 0, new Date(T0), state, 16,
				SimulationMessage.workerProgress(0.5), null, exe);
	}

	private static java.time.OffsetDateTime at(long millis) {
		return java.time.Instant.ofEpochMilli(millis).atOffset(java.time.ZoneOffset.UTC);
	}

	@Test
	public void updatedAtIsTheWriteTimeInWholeSecondsAndAdvancesWithProgress() throws Exception {
		JobEventWriter w = writer(true);
		// sched's in-memory copy keeps an old latestUpdateDate; the row SQL writes current_timestamp
		SimulationJobStatus running = withExe(SchedulerStatus.RUNNING, new SimulationExecutionStatus(new Date(T0), "host1", new Date(T0), null, false, null));
		clock.set(T0 + 5_700);
		JobEvent first = w.eventForUpdate(running, new RunningStateInfo(0.1, 1));
		assertEquals(at(T0 + 5_000), parse(first).updatedAt(), "now, in whole seconds");
		w.written(running, first);
		clock.set(T0 + 35_700);
		JobEvent later = w.eventForUpdate(running, new RunningStateInfo(0.2, 2));
		assertEquals(at(T0 + 35_000), parse(later).updatedAt(), "advances with each write, though the status's date did not");
	}

	@Test
	public void dispatchedSetsStartedAtWhenTheStatusHasNone() throws Exception {
		JobEventWriter w = writer(true);
		clock.set(T0 + 9_250);
		// onDispatch: new SimulationExecutionStatus(null, null, new Date(), null, false, null)
		SimulationJobStatus dispatched = withExe(SchedulerStatus.DISPATCHED, new SimulationExecutionStatus(null, null, new Date(T0), null, false, null));
		assertEquals(at(T0 + 9_000), parse(w.eventForUpdate(dispatched, null)).startedAt(), "update, not waiting: current_timestamp");
		SimulationJobStatus waiting = withExe(SchedulerStatus.WAITING, new SimulationExecutionStatus(null, null, new Date(T0), null, false, null));
		assertNull(parse(writer(true).eventForUpdate(waiting, null)).startedAt(), "update, waiting: null");
		assertNull(parse(writer(true).eventForInsert(waiting)).startedAt(), "insert, not completed: null");
		SimulationJobStatus completed = withExe(SchedulerStatus.COMPLETED, new SimulationExecutionStatus(null, null, new Date(T0), null, true, null));
		assertEquals(at(T0 + 9_000), parse(writer(true).eventForInsert(completed)).startedAt(), "insert, completed: current_timestamp");
		SimulationJobStatus given = withExe(SchedulerStatus.RUNNING, new SimulationExecutionStatus(new Date(T0 + 1_500), null, new Date(T0), null, false, null));
		assertEquals(at(T0 + 1_000), parse(writer(true).eventForUpdate(given, null)).startedAt(), "a given date, in whole seconds");
	}

	@Test
	public void aStopSetsEndedAtWhenTheStatusHasNone() throws Exception {
		JobEventWriter w = writer(true);
		clock.set(T0 + 61_999);
		// onStopRequest keeps the running job's execution status, whose end date is null
		SimulationExecutionStatus runningExe = new SimulationExecutionStatus(new Date(T0), "host1", new Date(T0), null, false, null);
		JobEvent stopped = w.eventForUpdate(withExe(SchedulerStatus.STOPPED, runningExe), null);
		assertEquals(at(T0 + 61_000), parse(stopped).endedAt(), "done: current_timestamp");
		assertEquals(at(T0 + 61_000), parse(writer(true).eventForUpdate(withExe(SchedulerStatus.FAILED, runningExe), null)).endedAt(),
				"a memory-limit or system-abort FAILED too");
		assertNull(parse(writer(true).eventForUpdate(withExe(SchedulerStatus.RUNNING, runningExe), null)).endedAt(), "not done: null");
		SimulationJobStatus insertNoExe = withExe(SchedulerStatus.FAILED, null);
		JobEvent inserted = writer(true).eventForInsert(insertNoExe);
		assertNull(parse(inserted).endedAt(), "insert with no execution status: null, as the SQL writes");
		assertNull(parse(inserted).startedAt());
		assertEquals(at(T0 + 61_000), parse(inserted).updatedAt());
		SimulationExecutionStatus ended = new SimulationExecutionStatus(new Date(T0), "host1", new Date(T0), new Date(T0 + 2_900), true, null);
		assertEquals(at(T0 + 2_000), parse(writer(true).eventForUpdate(withExe(SchedulerStatus.COMPLETED, ended), null)).endedAt(),
				"a given date, in whole seconds");
	}

	@Test
	public void theComputeHostIsLowercasedAsStored() throws Exception {
		SimulationJobStatus running = withExe(SchedulerStatus.RUNNING, new SimulationExecutionStatus(new Date(T0), "Node-07.CLUSTER.Example", new Date(T0), null, false, null));
		assertEquals("node-07.cluster.example", parse(writer(true).eventForUpdate(running, null)).computeHost());
		assertEquals("node-07.cluster.example", parse(writer(true).eventForInsert(running)).computeHost());
	}

	@Test
	public void aLinkageErrorLosesTheEventAndNeverReachesTheStatusWrite() {
		JobEventWriter w = new JobEventWriter(new JobEventWriter.Settings(true, 30_000L), clock::get, simKey -> job0Tasks,
				(subject, cause) -> lost.add(subject + ": " + cause), job -> {
					throw new NoClassDefFoundError("com/fasterxml/jackson/databind/ObjectMapper");
				});
		SimulationJobStatus waiting = status(0, 16, SchedulerStatus.WAITING, SimulationMessage.MESSAGE_JOB_WAITING, false, null, new Date(T0));
		assertNull(w.eventForInsert(waiting), "no event, nothing thrown");
		assertNull(w.eventForUpdate(status(SchedulerStatus.RUNNING, false, null), null));
		assertEquals(2, lost.size(), String.valueOf(lost));
		assertTrue(lost.get(0).contains("NoClassDefFoundError"), lost.get(0));
	}

	@Test
	public void aFailedJob0ReadIsReportedOnlyThroughTheLossReporter() {
		List<Throwable> reported = new ArrayList<>();
		JobEventWriter w = new JobEventWriter(new JobEventWriter.Settings(true, 30_000L), clock::get,
				simKey -> {
					throw new org.vcell.util.DataAccessException("ORA-03113: end-of-file on communication channel");
				},
				(subject, cause) -> reported.add(cause));
		for (int task = 0; task < 5; task++) {
			SimulationJobStatus job1 = status(1, task << 4, SchedulerStatus.WAITING, SimulationMessage.MESSAGE_JOB_WAITING, false, null, new Date(T0));
			assertNull(w.eventForInsert(job1));
		}
		assertEquals(5, reported.size(), "each loss goes to the (rate-limited) loss log, nothing else");
		assertTrue(reported.stream().allMatch(t -> t instanceof org.vcell.util.DataAccessException));
	}
}
