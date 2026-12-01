package cbit.vcell.message.server.dispatcher;

import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect.SimJobStatusKey;
import cbit.vcell.modeldb.EventLogTable;
import cbit.vcell.modeldb.JobEvent;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.RunningStateInfo;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.StateInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.api.mapping.simulations.SimulationJobMapper;
import org.vcell.util.document.KeyValue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Decides which of sched's job-row writes get a {@code simulation-job} event, and builds that event
 * (docs/sched-event-log-proposal.md §3.4, §3.5). {@link SimulationDatabaseDirect} asks it before each write, passes the
 * event to the {@code AdminDBTopLevel} method that writes the row and the event in one transaction, and tells it about
 * the write after the commit. It never writes anything itself and never throws: a failure to build an event is a lost
 * event (§3.7), and the status is written without it.
 *
 * <p><b>Which writes get an event</b> (§3.5), compared with the last event this process committed for the task
 * ({@code simKey, jobIndex, taskId}):
 * <ul>
 *   <li>every insert (a start's {@code waiting});</li>
 *   <li>no entry: the first write this process sees for the task (after a restart, say);</li>
 *   <li>the scheduler status differs: a transition is never coalesced;</li>
 *   <li>{@code hasData} changed (first data), or the batch job id changed (the "accepted" event);</li>
 *   <li>otherwise only when at least the progress interval (default 30 s) has passed since that event.</li>
 * </ul>
 * The entry is recorded only after the commit ({@link #written}), so a failed write never suppresses the next event; a
 * done status drops it. There is no trailing flush. With the kill switch off nothing is built and nothing is recorded.
 *
 * <p><b>The event</b> (§3.4): the {@link SimulationJob} record of {@link SimulationJobMapper#toDto}, with internal
 * details (events go only to the owner), progress from the worker event's {@link RunningStateInfo} when there is one,
 * no estimated duration (Q4), and the run of job 0's start (P5-1a): a job's own run for job 0, otherwise the rule of
 * {@link SimulationJobMapper#runOfTask} over job 0's stored tasks, read once per task and cached. Serialized with
 * {@link WireJson#MAPPER}. The payload column holds at most 4,000 bytes of UTF-8, so the message (and the solver's
 * phase, which is the same text) is cut to {@value #MESSAGE_MAX_CHARS} characters, and then shorter, or dropped, until
 * the serialized event fits; a payload that still does not fit is refused by the store as a lost event. The job row
 * keeps its full message.
 */
final class JobEventWriter {
	private static final Logger lg = LogManager.getLogger(JobEventWriter.class);

	/** The message (and phase) are cut to this many characters before the byte check (decided 2026-12-01). */
	static final int MESSAGE_MAX_CHARS = 2000;
	/** Appended to a cut message. */
	static final String CUT_MARK = "…";

	static final boolean DEFAULT_ENABLED = true;
	static final int DEFAULT_PROGRESS_INTERVAL_SECONDS = 30;

	/** The two runtime settings (§3.8, Q6). */
	record Settings(boolean enabled, long progressIntervalMillis) {

		/** {@code vcell.eventlog.enabled} (default true), {@code vcell.eventlog.progressIntervalSeconds} (default 30). */
		static Settings fromProperties() {
			String enabled = PropertyLoader.getProperty(PropertyLoader.eventLogEnabled, null);
			String interval = PropertyLoader.getProperty(PropertyLoader.eventLogProgressIntervalSeconds, null);
			return new Settings(parseEnabled(enabled), 1000L * parseIntervalSeconds(interval));
		}

		/** Blank or absent: on. Otherwise {@code false} (any case) turns events off. */
		static boolean parseEnabled(String value) {
			if (value == null || value.isBlank()) {
				return DEFAULT_ENABLED;
			}
			return !value.trim().equalsIgnoreCase("false");
		}

		/** Blank, absent, negative or unreadable: the default. 0 means no coalescing. */
		static int parseIntervalSeconds(String value) {
			if (value == null || value.isBlank()) {
				return DEFAULT_PROGRESS_INTERVAL_SECONDS;
			}
			try {
				int seconds = Integer.parseInt(value.trim());
				return seconds >= 0 ? seconds : DEFAULT_PROGRESS_INTERVAL_SECONDS;
			} catch (NumberFormatException e) {
				lg.warn("unreadable " + PropertyLoader.eventLogProgressIntervalSeconds + " '" + value + "', using "
						+ DEFAULT_PROGRESS_INTERVAL_SECONDS);
				return DEFAULT_PROGRESS_INTERVAL_SECONDS;
			}
		}
	}

	/** Job 0's stored tasks of a simulation (an indexed read of {@code vc_simulationjob}). */
	interface Job0Tasks {
		List<SimulationJobQuery.Job0Task> of(KeyValue simKey) throws Exception;
	}

	/** Where a lost event is reported: the store's rate-limited ERROR log (§3.7). */
	interface LossReporter {
		void lost(String subject, Throwable cause);
	}

	/** The last event committed for a task. */
	private record Committed(SchedulerStatus status, boolean hasData, String batchJobId, long timeMillis) {
	}

	private final Settings settings;
	private final LongSupplier clockMillis;
	private final Job0Tasks job0Tasks;
	private final LossReporter lossReporter;
	/** per task: the last event committed; a Guava cache like the status cache, independent of it */
	private final Cache<SimJobStatusKey, Committed> committed = CacheBuilder.newBuilder()
			.maximumSize(1000).expireAfterAccess(30, TimeUnit.MINUTES).build();
	/** per task: its run (job 0's run, P5-1a), so job 0's tasks are read once per task, not once per event */
	private final Cache<SimJobStatusKey, Integer> runs = CacheBuilder.newBuilder()
			.maximumSize(1000).expireAfterAccess(30, TimeUnit.MINUTES).build();

	JobEventWriter(Settings settings, LongSupplier clockMillis, Job0Tasks job0Tasks, LossReporter lossReporter) {
		this.settings = Objects.requireNonNull(settings, "settings");
		this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
		this.job0Tasks = Objects.requireNonNull(job0Tasks, "job0Tasks");
		this.lossReporter = Objects.requireNonNull(lossReporter, "lossReporter");
	}

	boolean isEnabled() {
		return settings.enabled();
	}

	/** The event for inserting {@code status}'s row, or null (events off, or the event could not be built). */
	JobEvent eventForInsert(SimulationJobStatus status) {
		if (!settings.enabled()) {
			return null;
		}
		return build(status, null);
	}

	/** The event for updating {@code status}'s row, or null (events off, coalesced, or could not be built). */
	JobEvent eventForUpdate(SimulationJobStatus status, StateInfo stateInfo) {
		if (!settings.enabled()) {
			return null;
		}
		Committed last = committed.getIfPresent(key(status));
		if (last != null
				&& last.status() == status.getSchedulerStatus()
				&& last.hasData() == status.hasData()
				&& Objects.equals(last.batchJobId(), batchJobId(status))
				&& clockMillis.getAsLong() - last.timeMillis() < settings.progressIntervalMillis()) {
			return null; // progress within the interval: the row is written, the event skipped
		}
		return build(status, stateInfo);
	}

	/**
	 * After a committed write of {@code status}: records its event (if one was passed) for coalescing; a done status
	 * drops the task's entries.
	 */
	void written(SimulationJobStatus status, JobEvent event) {
		if (!settings.enabled()) {
			return;
		}
		SimJobStatusKey key = key(status);
		if (status.getSchedulerStatus().isDone()) {
			committed.invalidate(key);
			runs.invalidate(key);
		} else if (event != null) {
			committed.put(key, new Committed(status.getSchedulerStatus(), status.hasData(), batchJobId(status), clockMillis.getAsLong()));
		}
	}

	private JobEvent build(SimulationJobStatus status, StateInfo stateInfo) {
		KeyValue simKey = status.getVCSimulationIdentifier().getSimulationKey();
		String subject = JobEvent.subjectOf(simKey, status.getJobIndex());
		try {
			Double progress = stateInfo instanceof RunningStateInfo r ? r.progress : null;
			SimulationJob job = SimulationJobMapper.toDto(status, runOf(status), progress, null, true);
			return new JobEvent(subject, payload(job));
		} catch (Exception e) {
			lossReporter.lost(subject, e);
			return null;
		}
	}

	/** The run of job 0's start this task belongs to (P5-1a). */
	private int runOf(SimulationJobStatus status) throws Exception {
		if (status.getJobIndex() == 0) {
			return SimulationJobMapper.runOf(status.getTaskID());
		}
		SimJobStatusKey key = key(status);
		Integer run = runs.getIfPresent(key);
		if (run == null) {
			List<SimulationJobQuery.Job0Task> tasks = job0Tasks.of(key.getSimKey());
			run = SimulationJobMapper.runOfTask(status.getJobIndex(), status.getTaskID(), status.getSubmitDate(), tasks);
			runs.put(key, run);
		}
		return run;
	}

	/**
	 * The event body as JSON, within {@link EventLogTable#PAYLOAD_MAX_BYTES} bytes of UTF-8 when it can be: the message
	 * and phase cut to {@value #MESSAGE_MAX_CHARS} characters, then halved until the payload fits, then dropped. If even
	 * that does not fit, the payload is returned as it is and the store refuses it (a lost event).
	 */
	static String payload(SimulationJob job) throws JsonProcessingException {
		int maxChars = MESSAGE_MAX_CHARS;
		while (true) {
			String json = WireJson.MAPPER.writeValueAsString(withText(job, cut(job.message(), maxChars), cut(job.phase(), maxChars)));
			if (json.getBytes(StandardCharsets.UTF_8).length <= EventLogTable.PAYLOAD_MAX_BYTES || maxChars == 0) {
				return json;
			}
			maxChars = maxChars > 16 ? maxChars / 2 : 0;
		}
	}

	/** {@code text} cut to {@code maxChars} code points plus {@link #CUT_MARK}; null for 0. */
	static String cut(String text, int maxChars) {
		if (text == null || text.codePointCount(0, text.length()) <= maxChars) {
			return text;
		}
		if (maxChars == 0) {
			return null;
		}
		return text.substring(0, text.offsetByCodePoints(0, maxChars)) + CUT_MARK;
	}

	private static SimulationJob withText(SimulationJob j, String message, String phase) {
		if (Objects.equals(message, j.message()) && Objects.equals(phase, j.phase())) {
			return j;
		}
		return new SimulationJob(j.simulationId(), j.runId(), j.jobIndex(), j.taskId(), j.state(), message, phase,
				j.progress(), j.estimatedDurationSeconds(), j.submittedAt(), j.startedAt(), j.updatedAt(), j.endedAt(),
				j.hasData(), j.site(), j.computeHost(), j.batchJobId());
	}

	/** The batch job id as the mapper takes it: the execution status's, else the message's. */
	private static String batchJobId(SimulationJobStatus status) {
		SimulationExecutionStatus exe = status.getSimulationExecutionStatus();
		HtcJobID id = exe != null && exe.getHtcJobID() != null ? exe.getHtcJobID()
				: status.getSimulationMessage() != null ? status.getSimulationMessage().getHtcJobId() : null;
		return id == null ? null : id.toDatabase();
	}

	private static SimJobStatusKey key(SimulationJobStatus status) {
		return new SimJobStatusKey(status.getVCSimulationIdentifier().getSimulationKey(), status.getJobIndex(), status.getTaskID());
	}
}
