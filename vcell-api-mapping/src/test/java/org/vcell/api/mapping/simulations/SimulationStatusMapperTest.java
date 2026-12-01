package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.api.mapping.simulations.JobFixtures.OWNER;
import static org.vcell.api.mapping.simulations.JobFixtures.SIM_KEY;
import static org.vcell.api.mapping.simulations.JobFixtures.assertSameOnTheWire;
import static org.vcell.api.mapping.simulations.JobFixtures.job;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationState;

import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * DB-free tests of {@link SimulationStatusMapper}: {@code SimulationRunStatus} → {@code SimulationStatus} → back
 * (design §5.1), and the aggregation rule against {@code SimulationStatus}'s own (design §1.2, §5.3).
 */
@Tag("Fast")
public class SimulationStatusMapperTest {

    private static final SchedulerStatus[] STATES = SchedulerStatus.values();

    /** Every combination of one to three jobs in any state: the wire aggregate equals the domain's. */
    @Test
    public void theAggregationRuleIsSimulationStatusesForEveryCombinationOfUpToThreeJobs() {
        int combinations = 0;
        for (int jobCount = 1; jobCount <= 3; jobCount++) {
            int total = (int) Math.pow(STATES.length, jobCount);
            for (int code = 0; code < total; code++) {
                List<SimulationJobStatus> domainJobs = new ArrayList<>();
                int c = code;
                for (int i = 0; i < jobCount; i++) {
                    SchedulerStatus s = STATES[c % STATES.length];
                    c /= STATES.length;
                    // has data on some jobs only, so the OR is exercised
                    domainJobs.add(job(i, s, "job " + i + " " + s.getDescription(), (code + i) % 3 == 0 && s != SchedulerStatus.WAITING));
                }
                SimulationStatus domain = new SimulationStatus(domainJobs.toArray(new SimulationJobStatus[0]));
                List<SimulationJob> wireJobs = domainJobs.stream()
                        .map(j -> SimulationJobMapper.toDto(j, 3, null, null, false)).toList();
                SimulationStatusMapper.Aggregate aggregate = SimulationStatusMapper.aggregate(wireJobs);
                String label = domainJobs.stream().map(j -> j.getSchedulerStatus().name()).toList().toString();
                assertEquals(SimulationStatusMapper.stateOf(domain), aggregate.state(), label);
                assertEquals(domain.getStatusString(), describe(aggregate.state()), label);
                assertEquals(domain.getDetails(), aggregate.detail(), label);
                assertEquals(domain.getHasData(), aggregate.hasData(), label);
                combinations++;
            }
        }
        assertEquals(7 + 49 + 343, combinations);
    }

    /**
     * The order is SimulationStatus's numeric one, where dispatched (3) is below waiting (4). The design's §1.2
     * text (waiting &lt; queued &lt; dispatched) was corrected by this step.
     */
    @Test
    public void dispatchedRanksBelowWaiting() {
        List<SimulationJob> jobs = List.of(
                SimulationJobMapper.toDto(job(0, SchedulerStatus.DISPATCHED, "dispatched...", false), 3, null, null, false),
                SimulationJobMapper.toDto(job(1, SchedulerStatus.WAITING, "waiting", false), 3, null, null, false));
        assertEquals(SimulationState.WAITING, SimulationStatusMapper.aggregate(jobs).state());
        assertEquals("waiting", SimulationStatusMapper.aggregate(jobs).detail());
    }

    /**
     * Only an end state becomes running while another job is active; an active highest state stays itself. The
     * design's §1.2 text ("if any job is still active, it is RUNNING") was corrected by this step.
     */
    @Test
    public void onlyAnEndStateBecomesRunningWhileAnotherJobIsActive() {
        List<SimulationJob> queuedAndWaiting = List.of(
                SimulationJobMapper.toDto(job(0, SchedulerStatus.QUEUED, "queued...", false), 3, null, null, false),
                SimulationJobMapper.toDto(job(1, SchedulerStatus.WAITING, "waiting", false), 3, null, null, false));
        assertEquals(SimulationState.QUEUED, SimulationStatusMapper.aggregate(queuedAndWaiting).state());
        List<SimulationJob> completedAndQueued = List.of(
                SimulationJobMapper.toDto(job(0, SchedulerStatus.COMPLETED, "completed", true), 3, null, null, false),
                SimulationJobMapper.toDto(job(1, SchedulerStatus.QUEUED, "queued...", false), 3, null, null, false));
        SimulationStatusMapper.Aggregate a = SimulationStatusMapper.aggregate(completedAndQueued);
        assertEquals(SimulationState.RUNNING, a.state());
        assertEquals("completed", a.detail(), "the detail stays the completed job's");
    }

    @Test
    public void noJobsNeverRan() {
        assertEquals(SimulationState.NEVER_RAN, SimulationStatusMapper.aggregate(List.of()).state());
        SimulationRunStatus dto = SimulationStatusMapper.toDto("301234567", null, false, true);
        assertEquals(new SimulationRunStatus("301234567", "301234567", SimulationState.NEVER_RAN, null, false, null), dto);
        assertNull(SimulationStatusMapper.toDomain(dto), "RPC answers null for a simulation that never ran");
    }

    @Test
    public void desktopOnlyStatesAreNeverMapped() {
        SimulationStatus running = new SimulationStatus(new SimulationJobStatus[]{job(0, SchedulerStatus.RUNNING, "r", false)});
        assertThrows(IllegalArgumentException.class, () -> SimulationStatusMapper.stateOf(SimulationStatus.newStartRequest(1)));
        assertThrows(IllegalArgumentException.class, () -> SimulationStatusMapper.stateOf(SimulationStatus.newStopRequest(running)));
        assertThrows(IllegalArgumentException.class, () -> SimulationStatusMapper.stateOf(SimulationStatus.newNotSaved(1)));
        assertThrows(IllegalArgumentException.class, () -> SimulationStatusMapper.stateOf(SimulationStatus.newUnknown(1)));
        assertEquals(SimulationState.NEVER_RAN, SimulationStatusMapper.stateOf(SimulationStatus.newNeverRan(1)));
    }

    @Test
    public void domainToDtoToDomainKeepsStatusDetailsDataJobsProgressAndEstimates() {
        // a scan of four jobs in mixed states, built as the desktop builds it from status events
        SimulationJobStatus[] jobs = {
                job(0, SchedulerStatus.COMPLETED, "completed", true),
                job(1, SchedulerStatus.RUNNING, "running...", true),
                job(2, SchedulerStatus.FAILED, "solver exited (code=1)", false),
                job(3, SchedulerStatus.QUEUED, "queued...", false)};
        SimulationStatus original = null;
        for (SimulationJobStatus js : jobs) {
            Double progress = js.getSchedulerStatus().isRunning() ? 0.4 : null;
            Integer eta = js.getSchedulerStatus().isRunning() ? 7200 : null;
            original = SimulationStatus.updateFromJobEvent(original, new SimulationJobStatusEvent(this,
                    Simulation.createSimulationID(SIM_KEY), js, progress, eta, null, OWNER.getName()));
        }
        SimulationRunStatus dto = SimulationStatusMapper.toDto(SIM_KEY.toString(), original, false, true);
        assertEquals(SimulationState.RUNNING, dto.state());
        assertEquals(4, dto.latestRun().jobCount());
        assertEquals(OWNER.getName(), dto.latestRun().ownerName());
        assertEquals(OWNER.getID().toString(), dto.latestRun().ownerId());
        assertEquals("3", dto.latestRun().runId());

        SimulationStatus back = SimulationStatusMapper.toDomain(dto);
        assertNotNull(back);
        assertEquals(original.getStatusString(), back.getStatusString());
        assertEquals(original.getDetails(), back.getDetails());
        assertEquals(original.getHasData(), back.getHasData());
        assertEquals(original.getProgress(), back.getProgress());
        assertEquals(original.numberOfJobsDone(), back.numberOfJobsDone());
        for (int i = 0; i < jobs.length; i++) {
            assertEquals(original.getProgressAt(i), back.getProgressAt(i), "progress of job " + i);
            assertEquals(original.getEstimatedTimeAt(i), back.getEstimatedTimeAt(i), "estimate of job " + i);
        }
        List<SimulationJobStatus> originalJobs = SimulationStatusMapper.jobStatuses(original);
        List<SimulationJobStatus> backJobs = SimulationStatusMapper.jobStatuses(back);
        assertEquals(originalJobs.size(), backJobs.size());
        for (int i = 0; i < originalJobs.size(); i++) {
            assertSameOnTheWire(originalJobs.get(i), backJobs.get(i));
        }
    }

    @Test
    public void dtoToDomainToDtoIsIdentity() {
        OffsetDateTime t = OffsetDateTime.of(2026, 11, 30, 12, 0, 0, 0, ZoneOffset.UTC);
        List<SimulationJob> jobs = List.of(
                new SimulationJob("301234567", "3", 0, "48", JobState.COMPLETED, "completed", null, null, null, t, t,
                        t.plusMinutes(3), t.plusMinutes(3), true, "REL", "compute-7", "SLURM:11"),
                new SimulationJob("301234567", "3", 1, "49", JobState.RUNNING, "solving", "solving", 0.6, 600, t,
                        t.plusMinutes(1), t.plusMinutes(2), null, true, "REL", "compute-8", "SLURM:12"),
                new SimulationJob("301234567", "3", 2, "48", JobState.WAITING, "waiting to be dispatched", null, null,
                        null, t, null, null, null, false, "REL", null, null));
        // running while any job is active; the detail is the highest job's (completed), as SimulationStatus has it
        SimulationRunStatus dto = new SimulationRunStatus("301234567", "301234567", SimulationState.RUNNING, "completed", true,
                new SimulationRun("301234567", "301234567", "3", "4567", "jdoe", SimulationState.RUNNING, 3, false, t, true, jobs));
        SimulationStatus domain = SimulationStatusMapper.toDomain(dto);
        assertEquals(dto, SimulationStatusMapper.toDto("301234567", domain, false, true));
        assertEquals(new SimulationStatusMapper.Aggregate(dto.state(), dto.detail(), dto.hasData()),
                SimulationStatusMapper.aggregate(jobs));
    }

    @Test
    public void stopRequestedAndOwnerOnlyFieldsAreTheCallersChoice() {
        SimulationStatus status = new SimulationStatus(new SimulationJobStatus[]{job(0, SchedulerStatus.RUNNING, "r", false)});
        SimulationRunStatus forOthers = SimulationStatusMapper.toDto(SIM_KEY.toString(), status, true, false);
        assertTrue(forOthers.latestRun().stopRequested());
        assertNull(forOthers.latestRun().jobs().get(0).computeHost());
        assertNull(forOthers.latestRun().jobs().get(0).batchJobId());
    }

    /**
     * P5-1a: a run is job 0's run. The scheduler numbers each job's tasks separately, so a scan's jobs can sit at
     * different run numbers; the run id must not be taken from another job (here job 1, one run ahead).
     */
    @Test
    public void theRunIdIsJobZerosRunEvenWhenAnotherJobIsAtAHigherRun() {
        SimulationStatus status = new SimulationStatus(new SimulationJobStatus[]{
                job(0, 32, SchedulerStatus.COMPLETED, SimulationMessage.create(SimulationMessage.DetailedState.WORKEREVENT_COMPLETED, "completed", null), true),
                job(1, 48, SchedulerStatus.COMPLETED, SimulationMessage.create(SimulationMessage.DetailedState.WORKEREVENT_COMPLETED, "completed", null), true)});
        SimulationRun run = SimulationStatusMapper.toRunDto(status, false, true);
        assertEquals("2", run.runId(), "job 0's task 32 is run 2");
        assertEquals("2", run.jobs().get(1).runId(), "every job reports the run's id");
        assertEquals("48", run.jobs().get(1).taskId(), "each job keeps its own task");
    }

    /**
     * P5-1a, review round 4: job 1 is behind job 0 (task 16, its own run 1, after a partial start), and the jobs in
     * the run report the run's id, job 0's run 2, not their own tasks' counters; each taskId stays per job.
     */
    @Test
    public void everyJobOfARunReportsJobZerosRunAndItsOwnTask() {
        SimulationStatus status = new SimulationStatus(new SimulationJobStatus[]{
                job(0, 32, SchedulerStatus.RUNNING, SimulationMessage.MESSAGE_JOB_RUNNING_UNKNOWN, false),
                job(1, 16, SchedulerStatus.RUNNING, SimulationMessage.MESSAGE_JOB_RUNNING_UNKNOWN, false)});
        SimulationRun run = SimulationStatusMapper.toRunDto(status, false, true);
        assertEquals("2", run.runId());
        assertEquals(List.of("2", "2"), run.jobs().stream().map(SimulationJob::runId).toList());
        assertEquals(List.of("32", "16"), run.jobs().stream().map(SimulationJob::taskId).toList());
        SimulationRunStatus dto = SimulationStatusMapper.toDto(SIM_KEY.toString(), status, false, true);
        assertEquals(List.of("2", "2"), dto.latestRun().jobs().stream().map(SimulationJob::runId).toList());
    }

    /** ownerId and ownerName are required on the wire: a run is never mapped without them. */
    @Test
    public void aRunIsNeverMappedWithoutItsOwnersIdAndName() {
        SimulationStatus status = new SimulationStatus(new SimulationJobStatus[]{job(0, SchedulerStatus.RUNNING, "r", false)});
        assertThrows(IllegalArgumentException.class, () -> SimulationStatusMapper.toRunDto(status, null, false, true));
        assertThrows(IllegalArgumentException.class, () -> SimulationStatusMapper.toRunDto(status,
                new org.vcell.util.document.User(null, OWNER.getID()), false, true));
        assertEquals(OWNER.getName(), SimulationStatusMapper.toRunDto(status, OWNER, false, true).ownerName());
    }

    /**
     * Step 5b: the server's status read gives the owner it read from the database, which the run carries, whoever the
     * jobs name; a simulation that never ran is 'never-ran' with no run, and needs no owner.
     */
    @Test
    public void aStatusWithTheDatabasesOwnerCarriesThatOwnerAndNeverRanNeedsNone() {
        org.vcell.util.document.User databaseOwner = new org.vcell.util.document.User("owner-from-db", new org.vcell.util.document.KeyValue("8901"));
        SimulationStatus status = new SimulationStatus(new SimulationJobStatus[]{job(0, SchedulerStatus.COMPLETED, "done", true)});
        SimulationRunStatus dto = SimulationStatusMapper.toDto(SIM_KEY.toString(), status, databaseOwner, true, false);
        assertEquals(SimulationState.COMPLETED, dto.state());
        assertTrue(dto.hasData());
        assertEquals("8901", dto.latestRun().ownerId());
        assertEquals("owner-from-db", dto.latestRun().ownerName());
        assertTrue(dto.latestRun().stopRequested());
        assertNull(dto.latestRun().jobs().get(0).computeHost(), "owner-only fields are the caller's choice");
        assertEquals(SimulationStatusMapper.toDto(SIM_KEY.toString(), status, false, false).detail(), dto.detail());

        SimulationRunStatus neverRan = SimulationStatusMapper.toDto(SIM_KEY.toString(), null, null, false, true);
        assertEquals(new SimulationRunStatus(SIM_KEY.toString(), SIM_KEY.toString(), SimulationState.NEVER_RAN, null, false, null), neverRan);
        assertNull(SimulationStatusMapper.toDomain(neverRan), "the desktop reads never-ran as RPC's null");
    }

    /** #5/#6: the statuses keep the order given, and an empty document has an empty list (never null). */
    @Test
    public void aDocumentsStatusesKeepTheirOrderAndMayBeEmpty() {
        SimulationRunStatus a = new SimulationRunStatus("2", "2", SimulationState.NEVER_RAN, null, false, null);
        SimulationRunStatus b = new SimulationRunStatus("1", "1", SimulationState.NEVER_RAN, null, false, null);
        assertEquals(List.of(a, b), SimulationStatusMapper.toStatusesDto(List.of(a, b)).statuses());
        assertEquals(List.of(), SimulationStatusMapper.toStatusesDto(List.of()).statuses());
    }

    /**
     * Design §2.9: a child simulation's status names the child as {@code simulationId} (status and run) and the
     * simulation whose jobs these are, its same-owner parent, as {@code dataSimulationId}; each job keeps the parent's
     * key, where it ran. A never-ran status carries the data simulation the server resolved.
     */
    @Test
    public void aChildsStatusNamesTheChildAndTheParentThatHoldsItsRuns() {
        String child = "301234999";
        SimulationStatus status = new SimulationStatus(new SimulationJobStatus[]{job(0, SchedulerStatus.COMPLETED, "done", true)});
        SimulationRunStatus dto = SimulationStatusMapper.toDto(child, SIM_KEY.toString(), status, OWNER, false, true);
        assertEquals(child, dto.simulationId());
        assertEquals(SIM_KEY.toString(), dto.dataSimulationId());
        assertEquals(child, dto.latestRun().simulationId());
        assertEquals(SIM_KEY.toString(), dto.latestRun().dataSimulationId());
        assertEquals(SIM_KEY.toString(), dto.latestRun().jobs().get(0).simulationId());

        SimulationRunStatus neverRan = SimulationStatusMapper.toDto(child, SIM_KEY.toString(), null, OWNER, false, true);
        assertEquals(new SimulationRunStatus(child, SIM_KEY.toString(), SimulationState.NEVER_RAN, null, false, null), neverRan);

        SimulationRunStatus own = SimulationStatusMapper.toDto(SIM_KEY.toString(), status, OWNER, false, true);
        assertEquals(own.simulationId(), own.dataSimulationId(), "a simulation with no parent holds its own runs");
        assertEquals(own.simulationId(), own.latestRun().dataSimulationId());
    }

    @Test
    public void aJobInAStateThisClientDoesNotKnowCannotBeAggregated() {
        SimulationJob future = new SimulationJob("1", "0", 0, "0", JobState.UNKNOWN, null, null, null, null, null,
                null, null, null, false, "REL", null, null);
        assertThrows(IllegalArgumentException.class, () -> SimulationStatusMapper.aggregate(List.of(future)));
    }

    /** SimulationStatus's display names, for the states the server sends. */
    private static String describe(SimulationState state) {
        return switch (state) {
            case NEVER_RAN -> "never ran";
            case DISPATCHED -> "dispatched...";
            case WAITING -> "waiting: too many jobs";
            case QUEUED -> "queued";
            case RUNNING -> "running...";
            case COMPLETED -> "completed";
            case FAILED -> "failed";
            case STOPPED -> "stopped";
            case UNKNOWN -> "unknown";
        };
    }
}
