package org.vcell.api.mapping.simulations;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.solver.server.SimulationMessage.DetailedState;

/**
 * Maps one simulation job between the wire ({@link SimulationJob}) and the domain ({@link SimulationJobStatus}),
 * in both directions (docs/api-style-guide.md §2.1 rule 3; docs/api-v2-run-control-design.md §4.1).
 *
 * <p><b>What the wire does not carry</b>, and so a rebuilt {@link SimulationJobStatus} does not have:
 * <ul>
 *   <li>the {@link SimulationMessage}'s {@link DetailedState}: it is rebuilt from the job state
 *       ({@code JOB_WAITING} ... {@code JOB_FAILED}), or {@code WORKEREVENT_PROGRESS} for a job whose solver
 *       names its phase, so that {@link SimulationMessage#progressPhase()} works; the display text is kept;</li>
 *   <li>the queue entry status (priority, queue date, queue id): {@code null};</li>
 *   <li>the time stamp, which only the desktop sets.</li>
 * </ul>
 * Compute host and batch job id are on the wire only for the owner and administrators.
 */
public final class SimulationJobMapper {

    private SimulationJobMapper() {
    }

    // ------------------------------------------------------------------ states

    /** Domain to wire. */
    public static JobState toDto(SchedulerStatus status) {
        return switch (status) {
            case WAITING -> JobState.WAITING;
            case QUEUED -> JobState.QUEUED;
            case DISPATCHED -> JobState.DISPATCHED;
            case RUNNING -> JobState.RUNNING;
            case COMPLETED -> JobState.COMPLETED;
            case STOPPED -> JobState.STOPPED;
            case FAILED -> JobState.FAILED;
        };
    }

    /**
     * Wire to domain.
     *
     * @throws IllegalArgumentException for {@link JobState#UNKNOWN} (a state added after this client was built):
     *                                  the caller ignores that job or event
     */
    public static SchedulerStatus toDomain(JobState state) {
        return switch (state) {
            case WAITING -> SchedulerStatus.WAITING;
            case QUEUED -> SchedulerStatus.QUEUED;
            case DISPATCHED -> SchedulerStatus.DISPATCHED;
            case RUNNING -> SchedulerStatus.RUNNING;
            case COMPLETED -> SchedulerStatus.COMPLETED;
            case STOPPED -> SchedulerStatus.STOPPED;
            case FAILED -> SchedulerStatus.FAILED;
            case UNKNOWN -> throw new IllegalArgumentException("unknown job state");
        };
    }

    // ------------------------------------------------------------------ ids

    /**
     * The task id's user counter (bits 4-31; bits 0-3 count retries): the run of that job's own task. A scan's run
     * is job 0's run (design P5-1a), so this is the run's id only for job 0's task; another job's own counter can sit
     * at a different number after a partial start.
     */
    public static int runOf(int taskId) {
        return (taskId & SimulationStatus.TASKID_USERCOUNTER_MASK) >>> 4;
    }

    /** {@link #runOf} as a wire id. */
    public static String runId(int taskId) {
        return Integer.toString(runOf(taskId));
    }

    /**
     * The run a stored task belongs to (design P5-1a): for job 0, its own run; for any other job, the run of job 0's
     * start that precedes it: the job-0 task submitted latest at or before this task (in the same second or earlier,
     * whole seconds as Oracle's {@code DATE} stores them), the highest task id on a tie. Falls back to the task's own
     * run when no job-0 task precedes it (job 0's rows were removed), so a listing never fails.
     *
     * <p>The rule of vcell-rest's run listings, shared here so that sched's event payloads
     * (docs/sched-event-log-proposal.md §3.4) name the same run as every v2 response.
     *
     * @param job0Tasks every stored task of job 0 of the simulation, any order; null is treated as none
     */
    public static int runOfTask(int jobIndex, int taskId, Date submitDate, List<SimulationJobQuery.Job0Task> job0Tasks) {
        if (jobIndex == 0 || job0Tasks == null || submitDate == null) {
            return runOf(taskId);
        }
        long submitted = Math.floorDiv(submitDate.getTime(), 1000L);
        SimulationJobQuery.Job0Task start = null;
        for (SimulationJobQuery.Job0Task t : job0Tasks) {
            long s = Math.floorDiv(t.submitDate().getTime(), 1000L);
            if (s > submitted) {
                continue;
            }
            if (start == null) {
                start = t;
                continue;
            }
            long best = Math.floorDiv(start.submitDate().getTime(), 1000L);
            if (s > best || (s == best && t.taskID() > start.taskID())) {
                start = t;
            }
        }
        return start == null ? runOf(taskId) : runOf(start.taskID());
    }

    // ------------------------------------------------------------------ jobs

    /**
     * Domain to wire.
     *
     * @param jobStatus                the job's latest status
     * @param run                      the run the job belongs to: job 0's run (design P5-1a), which the caller decides
     *                                 from job 0's task. Not the job's own {@code taskID >> 4}: each job numbers its
     *                                 tasks from its own history, so after a partial start a scan's jobs can sit at
     *                                 different run numbers. The job's own task stays visible as {@code taskId}
     * @param progress               the job's progress from 0 to 1, from a worker event or the status cache; when
     *                                 null, it is read from a stored numeric progress message (see
     *                                 {@link #progressOf}). Sent only for a running job
     * @param estimatedDurationSeconds the job's estimated total duration, from a worker event; null or
     *                                 {@code <= 0} for unknown
     * @param includeInternalDetails   true only for the simulation's owner and administrators: compute host and
     *                                 batch job id (design §2.4)
     */
    public static SimulationJob toDto(SimulationJobStatus jobStatus, int run, Double progress,
                                      Integer estimatedDurationSeconds, boolean includeInternalDetails) {
        SimulationMessage message = jobStatus.getSimulationMessage();
        SimulationExecutionStatus exe = jobStatus.getSimulationExecutionStatus();
        HtcJobID htcJobId = exe != null && exe.getHtcJobID() != null ? exe.getHtcJobID() : message.getHtcJobId();
        boolean running = jobStatus.getSchedulerStatus().isRunning();
        Double jobProgress = !running ? null : progress != null ? progress : progressOf(message);
        return new SimulationJob(
                jobStatus.getVCSimulationIdentifier().getSimulationKey().toString(),
                Integer.toString(run),
                jobStatus.getJobIndex(),
                Integer.toString(jobStatus.getTaskID()),
                toDto(jobStatus.getSchedulerStatus()),
                message.getDisplayMessage(),
                message.progressPhase(),
                jobProgress,
                estimatedDurationSeconds != null && estimatedDurationSeconds > 0 ? estimatedDurationSeconds : null,
                toDto(jobStatus.getSubmitDate()),
                exe == null ? null : toDto(exe.getStartDate()),
                exe == null ? null : toDto(exe.getLatestUpdateDate()),
                exe == null ? null : toDto(exe.getEndDate()),
                jobStatus.hasData(),
                jobStatus.getServerID() == null ? null : jobStatus.getServerID().toString(),
                includeInternalDetails && exe != null ? exe.getComputeHost() : null,
                includeInternalDetails && htcJobId != null ? htcJobId.toDatabase() : null);
    }

    /**
     * Wire to domain, for the desktop. The owner is not in a {@link SimulationJob}: it comes from the run
     * ({@code SimulationRun.ownerId}/{@code ownerName}) or, for the caller's own events, is the caller.
     *
     * @throws IllegalArgumentException for a job in {@link JobState#UNKNOWN}
     */
    public static SimulationJobStatus toDomain(SimulationJob job, User owner) {
        SchedulerStatus schedulerStatus = toDomain(job.state());
        HtcJobID htcJobId = htcJobId(job.batchJobId());
        SimulationExecutionStatus exe = null;
        if (job.updatedAt() != null) {
            exe = new SimulationExecutionStatus(toDomain(job.startedAt()), job.computeHost(), toDomain(job.updatedAt()),
                    toDomain(job.endedAt()), job.hasData(), htcJobId);
        } else if (job.hasData() || job.startedAt() != null || job.computeHost() != null || htcJobId != null) {
            // the domain keeps these only in an execution status, which needs an update time
            Date updated = job.startedAt() != null ? toDomain(job.startedAt())
                    : job.submittedAt() != null ? toDomain(job.submittedAt()) : new Date(0);
            exe = new SimulationExecutionStatus(toDomain(job.startedAt()), job.computeHost(), updated,
                    toDomain(job.endedAt()), job.hasData(), htcJobId);
        }
        return new SimulationJobStatus(
                job.site() == null ? null : VCellServerID.getServerID(job.site()),
                new VCSimulationIdentifier(new KeyValue(job.simulationId()), owner),
                job.jobIndex(),
                toDomain(job.submittedAt()),
                schedulerStatus,
                Integer.parseInt(job.taskId()),
                message(job.state(), job.message(), job.phase(), htcJobId),
                null,
                exe);
    }

    /**
     * The progress a stored status message holds: a progress message ({@code WORKEREVENT_PROGRESS|0.37},
     * design §3.2) whose text is a number from 0 to 1; otherwise null.
     */
    public static Double progressOf(SimulationMessage message) {
        if (message == null) {
            return null;
        }
        DetailedState ds = message.getDetailedState();
        if (ds != DetailedState.WORKEREVENT_PROGRESS && ds != DetailedState.SOLVEREVENT_PROGRESS) {
            return null;
        }
        String text = message.getDisplayMessage();
        if (text == null) {
            return null;
        }
        try {
            double p = Double.parseDouble(text.trim());
            return p >= 0 && p <= 1 ? p : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The domain message for a job's state, text and phase (see the class comment). */
    static SimulationMessage message(JobState state, String text, String phase, HtcJobID htcJobId) {
        if (phase != null) {
            return SimulationMessage.create(DetailedState.WORKEREVENT_PROGRESS, phase, htcJobId);
        }
        DetailedState ds = switch (state) {
            case WAITING -> DetailedState.JOB_WAITING;
            case QUEUED -> DetailedState.JOB_QUEUED;
            case DISPATCHED -> DetailedState.JOB_DISPATCHED;
            case RUNNING -> DetailedState.JOB_RUNNING;
            case COMPLETED -> DetailedState.JOB_COMPLETED;
            case STOPPED -> DetailedState.JOB_STOPPED;
            case FAILED -> DetailedState.JOB_FAILED;
            case UNKNOWN -> DetailedState.UNKNOWN;
        };
        return SimulationMessage.create(ds, text, htcJobId);
    }

    /**
     * A batch job id as stored ({@code SLURM:1234567}, {@code PBS:123.host}); the same parsing as
     * {@code SimulationJobTable.fromDatabase} in vcell-server. Null for null; null for a value that does not
     * parse, since the id is only shown to the user.
     */
    static HtcJobID htcJobId(String batchJobId) {
        if (batchJobId == null || batchJobId.isEmpty()) {
            return null;
        }
        try {
            for (HtcJobID.BatchSystemType type : HtcJobID.BatchSystemType.values()) {
                String prefix = type.name() + ":";
                if (batchJobId.startsWith(prefix)) {
                    return new HtcJobID(batchJobId.substring(prefix.length()), type);
                }
            }
            return new HtcJobID(batchJobId, HtcJobID.BatchSystemType.PBS);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ times

    /** A domain date as UTC; null for null. */
    public static OffsetDateTime toDto(Date date) {
        return date == null ? null : date.toInstant().atOffset(ZoneOffset.UTC);
    }

    /** A wire time as a domain date; null for null. */
    public static Date toDomain(OffsetDateTime time) {
        return time == null ? null : Date.from(time.toInstant());
    }
}
