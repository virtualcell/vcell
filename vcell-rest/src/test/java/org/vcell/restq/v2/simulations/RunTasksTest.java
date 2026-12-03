package org.vcell.restq.v2.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Date;
import java.util.List;

import cbit.vcell.server.SimulationExecutionStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationJobStatusPersistent.SchedulerStatus;
import cbit.vcell.server.SimulationQueueEntryStatusPersistent;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessagePersistent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

/**
 * DB-free tests of {@link RunTasks}: which stored tasks make up a run (design P5-1a). Submit dates have their time of
 * day here. The rule was tested here, not through the database, because PostgreSQL lost it; {@code vc_simulationjob}
 * keeps it since #2409 (the other five tables still lose it, #2310).
 */
@Tag("Fast")
public class RunTasksTest {

    private static final VCSimulationIdentifier SIM = new VCSimulationIdentifier(new KeyValue("301234567"), new User("jdoe", new KeyValue("4567")));
    private static final long T = 1_764_460_800_000L;

    private static SimulationJobStatusPersistent task(int jobIndex, int taskId, long submittedMillis, SchedulerStatus status) {
        Date submitted = new Date(T + submittedMillis);
        return new SimulationJobStatusPersistent(VCellServerID.getServerID("REL"), SIM, jobIndex, submitted, status, taskId,
                SimulationMessagePersistent.MESSAGE_JOB_COMPLETED,
                new SimulationQueueEntryStatusPersistent(submitted, 0, SimulationJobStatusPersistent.SimulationQueueID.QUEUE_ID_NULL),
                new SimulationExecutionStatusPersistent(submitted, "compute-7", submitted, null, false, null));
    }

    private static List<String> ids(List<SimulationJobStatusPersistent> members) {
        return members.stream().map(t -> t.getJobIndex() + ":" + t.getTaskID()).toList();
    }

    @Test
    public void theLatestRunIsJobZerosAndNeverRanIsNull() {
        assertNull(RunTasks.latestRun(new SimulationJobStatusPersistent[0]));
        assertEquals(2, RunTasks.latestRun(new SimulationJobStatusPersistent[]{
                task(0, 16, 0, SchedulerStatus.COMPLETED), task(0, 32, 60_000, SchedulerStatus.RUNNING),
                task(1, 48, 60_000, SchedulerStatus.RUNNING)}), "job 1 is a run ahead; the run is job 0's");
    }

    /** Two complete starts of a two-job scan: each run has its own tasks. */
    @Test
    public void eachRunHasTheTasksItsStartGaveEachJob() {
        SimulationJobStatusPersistent[] all = {
                task(0, 0, 0, SchedulerStatus.COMPLETED), task(1, 0, 400, SchedulerStatus.COMPLETED),
                task(0, 16, 60_000, SchedulerStatus.RUNNING), task(1, 16, 60_300, SchedulerStatus.WAITING)};
        assertEquals(List.of("0:0", "1:0"), ids(RunTasks.membersOfRun(all, 0)));
        assertEquals(List.of("0:16", "1:16"), ids(RunTasks.membersOfRun(all, 1)));
        assertTrue(RunTasks.ended(RunTasks.membersOfRun(all, 0)));
        assertFalse(RunTasks.ended(RunTasks.membersOfRun(all, 1)));
        assertEquals(List.of(), RunTasks.membersOfRun(all, 2), "no such run");
    }

    /**
     * After a partial start (job 0 got run 1, job 1 nothing), job 0 is a run ahead: the next start gives job 0 run 2
     * and job 1 run 1. Run 2's members are job 0's task 32 and job 1's task 16, not job 1's run-2 task (none).
     */
    @Test
    public void afterAPartialStartTheMembersAreFoundByTimeNotByRunNumber() {
        SimulationJobStatusPersistent[] all = {
                task(0, 0, 0, SchedulerStatus.COMPLETED), task(1, 0, 0, SchedulerStatus.COMPLETED),
                task(0, 16, 60_000, SchedulerStatus.STOPPED),                                       // the partial start
                task(0, 32, 120_000, SchedulerStatus.RUNNING), task(1, 16, 120_000, SchedulerStatus.RUNNING)};
        assertEquals(List.of("0:32", "1:16"), ids(RunTasks.membersOfRun(all, 2)));
        assertEquals(List.of("0:16"), ids(RunTasks.membersOfRun(all, 1)), "the partial run has job 0 only");
        assertEquals(List.of("0:0", "1:0"), ids(RunTasks.membersOfRun(all, 0)));
    }

    /** Dates compare in whole seconds (Oracle DATE): a job inserted in the same second as job 0 belongs to its run. */
    @Test
    public void aTaskSubmittedInTheSameSecondAsJobZerosBelongsToTheRun() {
        SimulationJobStatusPersistent[] all = {
                task(0, 16, 900, SchedulerStatus.RUNNING), task(1, 16, 0, SchedulerStatus.RUNNING)};
        assertEquals(List.of("0:16", "1:16"), ids(RunTasks.membersOfRun(all, 1)));
    }

    @Test
    public void aRetryOfJobZerosTaskIsTheSameRun() {
        SimulationJobStatusPersistent[] all = {task(0, 16, 0, SchedulerStatus.FAILED), task(0, 17, 5_000, SchedulerStatus.RUNNING)};
        assertEquals(List.of("0:17"), ids(RunTasks.membersOfRun(all, 1)));
        assertEquals(1, RunTasks.latestRun(all));
    }

    private static cbit.vcell.server.SimulationJobQuery.Job0Task start(int taskId, long submittedMillis) {
        return new cbit.vcell.server.SimulationJobQuery.Job0Task(taskId, new Date(T + submittedMillis));
    }

    @Test
    public void aListedTaskBelongsToTheRunOfTheJob0StartBeforeIt() {
        // job 0 ran as run 0 (task 0), run 1 (task 16, a partial start: job 1 got no task) and run 2 (task 32);
        // job 1's tasks are numbered from its own history, so its task of run 2 is 16 (its own counter says run 1)
        List<cbit.vcell.server.SimulationJobQuery.Job0Task> job0 = List.of(start(0, 0), start(16, 60_000), start(32, 120_000));
        assertEquals(2, RunTasks.runOfTask(1, 16, new Date(T + 120_400), job0), "job 1's task of run 2");
        assertEquals(0, RunTasks.runOfTask(1, 0, new Date(T + 100), job0), "job 1's task of run 0");
        assertEquals(2, RunTasks.runOfTask(1, 16, new Date(T + 120_000), job0), "same second as job 0: that run");
        assertEquals(1, RunTasks.runOfTask(0, 16, new Date(T + 60_000), job0), "job 0: its own run");
    }

    @Test
    public void aTieInTheSameSecondGoesToTheHigherRun() {
        List<cbit.vcell.server.SimulationJobQuery.Job0Task> job0 = List.of(start(16, 0), start(32, 300));
        assertEquals(2, RunTasks.runOfTask(1, 16, new Date(T + 500), job0));
    }

    @Test
    public void withoutAPrecedingJob0TaskATaskKeepsItsOwnRun() {
        assertEquals(3, RunTasks.runOfTask(1, 48, new Date(T), List.of(start(64, 60_000))), "job 0's start is later");
        assertEquals(3, RunTasks.runOfTask(1, 48, new Date(T), List.of()), "no job 0 rows");
        assertEquals(3, RunTasks.runOfTask(1, 48, new Date(T), null));
    }

    @Test
    public void aStoredTaskBecomesTheSameDomainJob() {
        SimulationJobStatusPersistent stored = task(3, 48, 0, SchedulerStatus.COMPLETED);
        var job = RunTasks.toDomain(stored);
        assertEquals(3, job.getJobIndex());
        assertEquals(48, job.getTaskID());
        assertEquals(stored.getSubmitDate(), job.getSubmitDate());
        assertEquals(stored.getServerID(), job.getServerID());
        assertEquals(stored.getSchedulerStatus().name(), job.getSchedulerStatus().name());
        assertEquals(stored.getSimulationMessage().getDisplayMessage(), job.getSimulationMessage().getDisplayMessage());
    }
}
