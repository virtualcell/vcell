package org.vcell.restq.v2.simulations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationQueueEntryStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * Which stored tasks make up a run (docs/api-v2-run-control-design.md P5-1a, decided 2026-11-30): a run is
 * <b>job 0's</b> run, {@code taskID >> 4} of job 0's task, and its members are the tasks each job got from that
 * start. The scheduler numbers each job's tasks from that job's own history, so after a partial start a scan's jobs
 * can sit at different run numbers; a member is therefore found by time, with the rule sched's request processor
 * uses (docs/sched-run-request-proposal.md §3.2, "Only a complete run is accepted"): the engine inserts job 0 first
 * and the other jobs after it, so job j's member is its latest task submitted in the same second as job 0's task of
 * the run or later, and before job 0's next start. Dates are compared in whole seconds (Oracle's {@code DATE}).
 *
 * <p>Limits, as for the processor: a clock stepped back during the insert loop, an earlier start's task submitted in
 * the same second, and a DST fall-back can misplace a member. On PostgreSQL submit dates lose their time of day
 * (#2310), so the time rule is tested by the Fast {@code RunTasksTest}, not on PostgreSQL.
 */
final class RunTasks {

    /** The task id's low four bits are a retry counter; a run is {@code taskID >> 4} (SimulationStatus). */
    static final int RUN_SHIFT = 4;

    private RunTasks() {
    }

    static int runOf(int taskID) {
        return taskID >> RUN_SHIFT;
    }

    /** The latest run: job 0's latest task's run; null if the simulation never ran. */
    static Integer latestRun(SimulationJobStatusPersistent[] allTasks) {
        Integer latest = null;
        for (SimulationJobStatusPersistent t : allTasks) {
            if (t.getJobIndex() == 0 && (latest == null || runOf(t.getTaskID()) > latest)) {
                latest = runOf(t.getTaskID());
            }
        }
        return latest;
    }

    /**
     * The tasks of run {@code run}, by job index: job 0's (latest) task of that run, and for every other job its
     * latest task submitted within the run's window. Empty if job 0 has no task of that run.
     */
    static List<SimulationJobStatusPersistent> membersOfRun(SimulationJobStatusPersistent[] allTasks, int run) {
        SimulationJobStatusPersistent job0 = null;
        SimulationJobStatusPersistent nextJob0 = null;
        for (SimulationJobStatusPersistent t : allTasks) {
            if (t.getJobIndex() != 0) {
                continue;
            }
            int r = runOf(t.getTaskID());
            if (r == run && (job0 == null || t.getTaskID() > job0.getTaskID())) {
                job0 = t;
            } else if (r > run && (nextJob0 == null || t.getTaskID() < nextJob0.getTaskID())) {
                nextJob0 = t;
            }
        }
        if (job0 == null) {
            return List.of();
        }
        long from = wholeSeconds(job0);
        long until = nextJob0 == null ? Long.MAX_VALUE : wholeSeconds(nextJob0);
        Map<Integer, SimulationJobStatusPersistent> members = new TreeMap<>();
        members.put(0, job0);
        for (SimulationJobStatusPersistent t : allTasks) {
            if (t.getJobIndex() == 0) {
                continue;
            }
            long submitted = wholeSeconds(t);
            if (submitted < from || submitted >= until) {
                continue;
            }
            SimulationJobStatusPersistent current = members.get(t.getJobIndex());
            if (current == null || t.getTaskID() > current.getTaskID()) {
                members.put(t.getJobIndex(), t);
            }
        }
        return new ArrayList<>(members.values());
    }

    /**
     * The run a stored task belongs to, for listings of single tasks (the job queries): for job 0, its own run; for
     * any other job, the run of job 0's start that precedes it, by the same whole-second rule as
     * {@link #membersOfRun}: the job-0 task submitted latest at or before this task (in the same second or earlier),
     * the highest run on a tie. Falls back to the task's own run when no job-0 task precedes it (job 0's rows were
     * removed), so a listing never fails.
     */
    static int runOfTask(int jobIndex, int taskID, java.util.Date submitDate, List<SimulationJobQuery.Job0Task> job0Tasks) {
        if (jobIndex == 0 || job0Tasks == null || submitDate == null) {
            return runOf(taskID);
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
        return start == null ? runOf(taskID) : runOf(start.taskID());
    }

    /** True when every member has ended (completed, stopped or failed). */
    static boolean ended(List<SimulationJobStatusPersistent> members) {
        return members.stream().allMatch(t -> t.getSchedulerStatus().isDone());
    }

    /** The run as a domain aggregate, which the shared mapper puts on the wire. */
    static SimulationStatus toDomain(List<SimulationJobStatusPersistent> members) {
        SimulationJobStatus[] jobs = members.stream()
                .sorted(Comparator.comparingInt(SimulationJobStatusPersistent::getJobIndex))
                .map(RunTasks::toDomain).toArray(SimulationJobStatus[]::new);
        return new SimulationStatus(jobs);
    }

    /**
     * A stored task as the domain job status, field by field as sched reads it
     * ({@code SimulationDatabaseDirect.translateToSimulationJobStatusTransient}, which is private to sched).
     */
    static SimulationJobStatus toDomain(SimulationJobStatusPersistent t) {
        SimulationMessage message = SimulationMessage.fromSerializedMessage(t.getSimulationMessage().toSerialization());
        SimulationQueueEntryStatus queue = new SimulationQueueEntryStatus(
                t.getSimulationQueueEntryStatus().getQueueDate(),
                t.getSimulationQueueEntryStatus().getQueuePriority(),
                SimulationJobStatus.SimulationQueueID.valueOf(t.getSimulationQueueEntryStatus().getQueueID().name()));
        SimulationExecutionStatus exe = new SimulationExecutionStatus(
                t.getSimulationExecutionStatus().getStartDate(),
                t.getSimulationExecutionStatus().getComputeHost(),
                t.getSimulationExecutionStatus().getLatestUpdateDate(),
                t.getSimulationExecutionStatus().getEndDate(),
                t.getSimulationExecutionStatus().hasData(),
                t.getSimulationExecutionStatus().getHtcJobID());
        return new SimulationJobStatus(t.getServerID(), t.getVCSimulationIdentifier(), t.getJobIndex(), t.getSubmitDate(),
                SimulationJobStatus.SchedulerStatus.valueOf(t.getSchedulerStatus().name()), t.getTaskID(), message, queue, exe);
    }

    private static long wholeSeconds(SimulationJobStatusPersistent t) {
        return Math.floorDiv(t.getSubmitDate().getTime(), 1000L);
    }
}
