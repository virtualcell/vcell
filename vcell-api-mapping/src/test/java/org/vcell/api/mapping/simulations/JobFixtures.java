package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Date;

import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationJobStatus.SimulationQueueID;
import cbit.vcell.server.SimulationQueueEntryStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;

/** Domain job statuses as sched stores them, and a field-by-field comparison of what the wire carries. */
public final class JobFixtures {

    public static final User OWNER = new User("jdoe", new KeyValue("4567"));
    public static final KeyValue SIM_KEY = new KeyValue("301234567");
    public static final VCellServerID SITE = VCellServerID.getServerID("REL");
    /** Whole seconds, as the database stores dates. */
    public static final Date SUBMITTED = new Date(1_764_460_800_000L);
    public static final Date STARTED = new Date(SUBMITTED.getTime() + 60_000);
    public static final Date UPDATED = new Date(SUBMITTED.getTime() + 120_000);
    public static final Date ENDED = new Date(SUBMITTED.getTime() + 180_000);

    private JobFixtures() {
    }

    /** A job in {@code status} with the message sched stores for it, an execution status once dispatched. */
    public static SimulationJobStatus job(int jobIndex, int taskId, SchedulerStatus status, SimulationMessage message,
                                          boolean hasData) {
        SimulationExecutionStatus exe = null;
        if (status != SchedulerStatus.WAITING && status != SchedulerStatus.QUEUED) {
            exe = new SimulationExecutionStatus(STARTED, "compute-7", UPDATED, status.isDone() ? ENDED : null, hasData,
                    new HtcJobID("1234567", HtcJobID.BatchSystemType.SLURM));
        }
        return new SimulationJobStatus(SITE, new VCSimulationIdentifier(SIM_KEY, OWNER), jobIndex, SUBMITTED, status,
                taskId, message, new SimulationQueueEntryStatus(SUBMITTED, 0, SimulationQueueID.QUEUE_ID_NULL), exe);
    }

    public static SimulationJobStatus job(int jobIndex, SchedulerStatus status, String text, boolean hasData) {
        return job(jobIndex, 48, status, SimulationMessage.create(defaultDetailedState(status), text, null), hasData);
    }

    static SimulationMessage.DetailedState defaultDetailedState(SchedulerStatus status) {
        return switch (status) {
            case WAITING -> SimulationMessage.DetailedState.JOB_WAITING;
            case QUEUED -> SimulationMessage.DetailedState.JOB_QUEUED;
            case DISPATCHED -> SimulationMessage.DetailedState.JOB_DISPATCHED;
            case RUNNING -> SimulationMessage.DetailedState.WORKEREVENT_STARTING;
            case COMPLETED -> SimulationMessage.DetailedState.WORKEREVENT_COMPLETED;
            case STOPPED -> SimulationMessage.DetailedState.SOLVER_STOPPED;
            case FAILED -> SimulationMessage.DetailedState.WORKEREVENT_FAILURE;
        };
    }

    /**
     * The fields the wire carries, and the desktop reads (status details dialog, jobs dialog, simulation list):
     * equal on both sides. Not compared: the detailed state, the queue entry status and the time stamp.
     */
    public static void assertSameOnTheWire(SimulationJobStatus expected, SimulationJobStatus actual) {
        assertEquals(expected.getVCSimulationIdentifier(), actual.getVCSimulationIdentifier(), "simulation");
        assertEquals(expected.getVCSimulationIdentifier().getOwner(), actual.getVCSimulationIdentifier().getOwner(), "owner");
        assertEquals(expected.getJobIndex(), actual.getJobIndex(), "job index");
        assertEquals(expected.getTaskID(), actual.getTaskID(), "task id");
        assertEquals(expected.getSchedulerStatus(), actual.getSchedulerStatus(), "scheduler status");
        assertEquals(expected.getSimulationMessage().getDisplayMessage(), actual.getSimulationMessage().getDisplayMessage(), "message");
        assertEquals(expected.getSimulationMessage().progressPhase(), actual.getSimulationMessage().progressPhase(), "phase");
        assertEquals(expected.getSubmitDate(), actual.getSubmitDate(), "submit date");
        assertEquals(expected.getStartDate(), actual.getStartDate(), "start date");
        assertEquals(expected.getEndDate(), actual.getEndDate(), "end date");
        assertEquals(expected.hasData(), actual.hasData(), "has data");
        assertEquals(expected.getServerID(), actual.getServerID(), "site");
        assertEquals(expected.getComputeHost(), actual.getComputeHost(), "compute host");
        SimulationExecutionStatus ee = expected.getSimulationExecutionStatus();
        SimulationExecutionStatus ae = actual.getSimulationExecutionStatus();
        assertEquals(ee == null, ae == null, "execution status present");
        if (ee != null) {
            assertEquals(ee.getLatestUpdateDate(), ae.getLatestUpdateDate(), "latest update");
            assertEquals(ee.getHtcJobID() == null ? null : ee.getHtcJobID().toDatabase(),
                    ae.getHtcJobID() == null ? null : ae.getHtcJobID().toDatabase(), "batch job id");
        }
    }
}
