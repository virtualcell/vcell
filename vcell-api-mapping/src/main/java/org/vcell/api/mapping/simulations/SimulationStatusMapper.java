package org.vcell.api.mapping.simulations;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.dto.simulations.SimulationState;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.Simulation;

/**
 * Maps a simulation's run status between the wire ({@link SimulationRunStatus}, {@link SimulationRun}) and the
 * domain aggregate ({@link SimulationStatus}), in both directions (docs/api-v2-run-control-design.md §2.2, §4.1).
 *
 * <p>The server builds a {@link SimulationStatus} from the job rows, as RPC does, and maps it here. The
 * desktop maps the wire back to a {@link SimulationStatus} with the jobs' progress and estimated durations, so
 * its callers do not change. {@link #aggregate} is the aggregation rule of design §1.2 on wire jobs; it
 * agrees with {@link SimulationStatus}'s own (tested over every combination of up to three jobs).
 */
public final class SimulationStatusMapper {

    private SimulationStatusMapper() {
    }

    /** The aggregate of a run's jobs: its state, the message of the job that set it, and whether any has data. */
    public record Aggregate(SimulationState state, String detail, boolean hasData) {
    }

    /**
     * The aggregation rule (design §1.2, read from {@code SimulationStatus.initStatus}): the highest job state in
     * the order dispatched &lt; waiting &lt; queued &lt; running &lt; completed &lt; failed &lt; stopped; but
     * running if that highest state is an end state (completed, failed, stopped) while another job is still
     * active; the detail is the message of the first job, in list order, that reached the highest state (also
     * when the state became running). No jobs: {@link SimulationState#NEVER_RAN}.
     *
     * @throws IllegalArgumentException if a job's state is {@link JobState#UNKNOWN}
     */
    public static Aggregate aggregate(List<SimulationJob> jobs) {
        if (jobs == null || jobs.isEmpty()) {
            return new Aggregate(SimulationState.NEVER_RAN, null, false);
        }
        int highest = -1;
        String detail = null;
        boolean active = false;
        boolean hasData = false;
        for (SimulationJob job : jobs) {
            hasData |= job.hasData();
            active |= job.state().isActive();
            int rank = rank(job.state());
            if (rank > highest) {
                highest = rank;
                detail = job.message();
            }
        }
        SimulationState state = ORDER[highest];
        if (state.isEnded() && active) {
            state = SimulationState.RUNNING;
        }
        return new Aggregate(state, detail, hasData);
    }

    /** Job states in {@code SimulationStatus}'s numeric order (its constants DISPATCHED=3 ... STOPPED=10). */
    private static final SimulationState[] ORDER = {
            SimulationState.DISPATCHED, SimulationState.WAITING, SimulationState.QUEUED, SimulationState.RUNNING,
            SimulationState.COMPLETED, SimulationState.FAILED, SimulationState.STOPPED};

    private static int rank(JobState state) {
        return switch (state) {
            case DISPATCHED -> 0;
            case WAITING -> 1;
            case QUEUED -> 2;
            case RUNNING -> 3;
            case COMPLETED -> 4;
            case FAILED -> 5;
            case STOPPED -> 6;
            case UNKNOWN -> throw new IllegalArgumentException("unknown job state");
        };
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * The state of a domain aggregate. {@code null} is a simulation that never ran (RPC answers null for it).
     *
     * @throws IllegalArgumentException for the desktop-only states (not saved, start or stop requested,
     *                                  unknown), which the server never builds
     */
    public static SimulationState stateOf(SimulationStatus status) {
        if (status == null || status.isNeverRan()) {
            return SimulationState.NEVER_RAN;
        }
        if (status.isWaiting()) {
            return SimulationState.WAITING;
        }
        if (status.isQueued()) {
            return SimulationState.QUEUED;
        }
        if (status.isDispatched()) {
            return SimulationState.DISPATCHED;
        }
        if (status.isRunning()) {
            return SimulationState.RUNNING;
        }
        if (status.isFailed()) {
            return SimulationState.FAILED;
        }
        if (status.isStopped()) {
            return SimulationState.STOPPED;
        }
        // what is left: completed, or a desktop-only state (none of which has job statuses)
        if (!status.isStartRequested() && !status.isStopRequested() && !status.isUnknown()
                && status.getJobStatus(0) != null) {
            return SimulationState.COMPLETED;
        }
        throw new IllegalArgumentException("not a server-side simulation status: " + status.getStatusString());
    }

    /**
     * Domain to wire: a simulation's run status.
     *
     * @param simulationId           the simulation (a never-ran status names none)
     * @param status                 its aggregate, built from its latest job rows; null when it never ran
     * @param stopRequested          true while a stop of the latest run is pending
     * @param includeInternalDetails true only for the owner and administrators (compute host, batch job id)
     */
    public static SimulationRunStatus toDto(String simulationId, SimulationStatus status, boolean stopRequested,
                                            boolean includeInternalDetails) {
        SimulationRun run = toRunDto(status, stopRequested, includeInternalDetails);
        if (run == null) {
            return new SimulationRunStatus(simulationId, simulationId, SimulationState.NEVER_RAN, null, false, null);
        }
        return new SimulationRunStatus(simulationId, run.dataSimulationId(), run.state(), status.getDetails(),
                status.getHasData(), run);
    }

    /**
     * Domain to wire: a simulation's run status, as {@link #toDto(String, SimulationStatus, boolean, boolean)}, with the
     * owner given by the caller (the server reads it from the database, never from the request).
     *
     * @param simulationId           the simulation
     * @param status                 the aggregate of its latest run's jobs (P5-1a); null when it never ran
     * @param owner                  the simulation's owner, with id and name (unused when it never ran)
     * @param stopRequested          true while a stop of the latest run is pending
     * @param includeInternalDetails true only for the owner and administrators (compute host, batch job id)
     */
    public static SimulationRunStatus toDto(String simulationId, SimulationStatus status, User owner, boolean stopRequested,
                                            boolean includeInternalDetails) {
        return toDto(simulationId, simulationId, status, owner, stopRequested, includeInternalDetails);
    }

    /**
     * Domain to wire: the run status of simulation {@code simulationId}, whose runs and results are those of
     * {@code dataSimulationId} (itself, or its same-owner parent; design §2.9). The status's jobs are the data
     * simulation's.
     *
     * @param simulationId           the simulation the caller named
     * @param dataSimulationId       the simulation that holds its runs and results
     * @param status                 the aggregate of the data simulation's latest run's jobs (P5-1a); null when it never ran
     * @param owner                  the simulation's owner, with id and name (unused when it never ran)
     * @param stopRequested          true while a stop of the latest run is pending
     * @param includeInternalDetails true only for the owner and administrators (compute host, batch job id)
     */
    public static SimulationRunStatus toDto(String simulationId, String dataSimulationId, SimulationStatus status, User owner,
                                            boolean stopRequested, boolean includeInternalDetails) {
        if (jobStatuses(status).isEmpty()) {
            return new SimulationRunStatus(simulationId, dataSimulationId, SimulationState.NEVER_RAN, null, false, null);
        }
        SimulationRun run = toRunDto(simulationId, status, owner, stopRequested, includeInternalDetails);
        return new SimulationRunStatus(simulationId, dataSimulationId, run.state(), status.getDetails(), status.getHasData(), run);
    }

    /** Domain to wire: the run statuses of a document's simulations (#5, #6), in the order given. */
    public static SimulationRunStatuses toStatusesDto(List<SimulationRunStatus> statuses) {
        return new SimulationRunStatuses(List.copyOf(statuses));
    }

    /**
     * Domain to wire: the run in a domain aggregate, its jobs by job index; null when it has no jobs. The run id is
     * job 0's run (design P5-1a): the scheduler numbers each job's tasks separately, so after a partial start a
     * scan's jobs can sit at different run numbers, and job 0 is always inserted first. Progress and estimated
     * durations are those the aggregate holds (from worker events), and otherwise read from stored progress
     * messages. The owner is the one the jobs name.
     *
     * @throws IllegalArgumentException if the jobs name no owner with an id and a name (both are required on the wire)
     */
    public static SimulationRun toRunDto(SimulationStatus status, boolean stopRequested, boolean includeInternalDetails) {
        List<SimulationJobStatus> jobStatuses = jobStatuses(status);
        if (jobStatuses.isEmpty()) {
            return null;
        }
        return toRunDto(status, jobStatuses.get(0).getVCSimulationIdentifier().getOwner(), stopRequested, includeInternalDetails);
    }

    /**
     * Domain to wire, as {@link #toRunDto(SimulationStatus, boolean, boolean)}, with the owner given by the caller
     * (the server reads it from the database).
     *
     * @throws IllegalArgumentException if {@code owner} has no id or no name: {@code ownerId} and {@code ownerName} are
     *                                  required on the wire, so a run is never sent without them
     */
    public static SimulationRun toRunDto(SimulationStatus status, User owner, boolean stopRequested, boolean includeInternalDetails) {
        List<SimulationJobStatus> jobStatuses = jobStatuses(status);
        return toRunDto(jobStatuses.isEmpty() ? null : jobStatuses.get(0).getVCSimulationIdentifier().getSimulationKey().toString(),
                status, owner, stopRequested, includeInternalDetails);
    }

    /**
     * Domain to wire, as {@link #toRunDto(SimulationStatus, User, boolean, boolean)}, for simulation {@code simulationId}:
     * the run's {@code dataSimulationId} is the simulation its jobs belong to (itself, or its same-owner parent; design
     * §2.9), its {@code simulationId} the one the caller named.
     *
     * @throws IllegalArgumentException if {@code owner} has no id or no name
     */
    public static SimulationRun toRunDto(String simulationId, SimulationStatus status, User owner, boolean stopRequested,
                                         boolean includeInternalDetails) {
        if (owner == null || owner.getID() == null || owner.getName() == null) {
            throw new IllegalArgumentException("a run needs its owner's id and name");
        }
        List<SimulationJobStatus> jobStatuses = jobStatuses(status);
        if (jobStatuses.isEmpty()) {
            return null;
        }
        List<SimulationJob> jobs = new ArrayList<>();
        OffsetDateTime submittedAt = null;
        // jobStatuses is sorted by job index: the first is job 0 (or, if job 0 is missing, the lowest index)
        int run = SimulationJobMapper.runOf(jobStatuses.get(0).getTaskID());
        for (SimulationJobStatus js : jobStatuses) {
            // every job reports the run's id, not its own task's counter (P5-1a); its taskId stays its own
            SimulationJob job = SimulationJobMapper.toDto(js, run, status.getProgressAt(js.getJobIndex()),
                    status.getEstimatedTimeAt(js.getJobIndex()), includeInternalDetails);
            jobs.add(job);
            if (job.submittedAt() != null && (submittedAt == null || job.submittedAt().isBefore(submittedAt))) {
                submittedAt = job.submittedAt();
            }
        }
        return new SimulationRun(
                simulationId,
                jobStatuses.get(0).getVCSimulationIdentifier().getSimulationKey().toString(),
                Integer.toString(run),
                owner.getID().toString(),
                owner.getName(),
                stateOf(status),
                jobs.size(),
                stopRequested,
                submittedAt,
                status.getHasData(),
                List.copyOf(jobs));
    }

    /** The job statuses of a domain aggregate, by job index; empty for null or a status without jobs. */
    static List<SimulationJobStatus> jobStatuses(SimulationStatus status) {
        List<SimulationJobStatus> list = new ArrayList<>();
        if (status == null) {
            return list;
        }
        for (int i = 0; status.getJobStatus(i) != null; i++) {
            list.add(status.getJobStatus(i));
        }
        list.sort(Comparator.comparingInt(SimulationJobStatus::getJobIndex));
        return list;
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain, for the desktop: the aggregate RPC would have returned, with each job's progress and
     * estimated duration as a status event would have set them. Null for a simulation that never ran, as RPC
     * answers (the desktop then makes its own never-ran status).
     *
     * @throws IllegalArgumentException if a job's state is {@link JobState#UNKNOWN}
     */
    public static SimulationStatus toDomain(SimulationRunStatus dto) {
        if (dto == null || dto.latestRun() == null || dto.latestRun().jobs() == null || dto.latestRun().jobs().isEmpty()) {
            return null;
        }
        SimulationRun run = dto.latestRun();
        User owner = new User(run.ownerName(), run.ownerId() == null ? null : new KeyValue(run.ownerId()));
        SimulationStatus status = null;
        List<SimulationJob> jobs = new ArrayList<>(run.jobs());
        jobs.sort(Comparator.comparingInt(SimulationJob::jobIndex));
        for (SimulationJob job : jobs) {
            SimulationJobStatus jobStatus = SimulationJobMapper.toDomain(job, owner);
            SimulationJobStatusEvent event = new SimulationJobStatusEvent(SimulationStatusMapper.class,
                    Simulation.createSimulationID(jobStatus.getVCSimulationIdentifier().getSimulationKey()), jobStatus,
                    job.progress(), job.estimatedDurationSeconds(), null, owner.getName());
            status = SimulationStatus.updateFromJobEvent(status, event);
        }
        return status;
    }
}
