package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.vcell.api.mapping.simulations.JobFixtures.OWNER;
import static org.vcell.api.mapping.simulations.JobFixtures.assertSameOnTheWire;
import static org.vcell.api.mapping.simulations.JobFixtures.job;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJob;

import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.server.SimulationMessage;

/** DB-free round trips of {@link SimulationJobMapper}: {@code SimulationJob} ↔ {@code SimulationJobStatus} (design §5.1). */
@Tag("Fast")
public class SimulationJobMapperTest {

    @Test
    public void everySchedulerStatusMapsToItsJobStateAndBack() {
        for (SchedulerStatus s : SchedulerStatus.values()) {
            JobState wire = SimulationJobMapper.toDto(s);
            assertEquals(s.name(), wire.name());
            assertEquals(s.getDescription(), wire.value(), "wire values are the domain's descriptions");
            assertEquals(s, SimulationJobMapper.toDomain(wire));
            assertEquals(s.isActive(), wire.isActive());
        }
        assertThrows(IllegalArgumentException.class, () -> SimulationJobMapper.toDomain(JobState.UNKNOWN));
    }

    @Test
    public void domainToDtoToDomainKeepsWhatTheDesktopShows() {
        for (SchedulerStatus s : SchedulerStatus.values()) {
            SimulationJobStatus original = job(2, s, "message for " + s, s.isDone());
            SimulationJob dto = SimulationJobMapper.toDto(original, null, null, true);
            assertSameOnTheWire(original, SimulationJobMapper.toDomain(dto, OWNER));
        }
    }

    @Test
    public void dtoToDomainToDtoIsIdentity() {
        OffsetDateTime t = OffsetDateTime.of(2026, 11, 30, 12, 0, 0, 0, ZoneOffset.UTC);
        SimulationJob running = new SimulationJob("301234567", "3", 1, "49", JobState.RUNNING, "solving", "solving",
                0.37, 86400, t, t.plusMinutes(1), t.plusMinutes(2), null, true, "REL", "compute-7", "SLURM:1234567");
        SimulationJobStatus domain = SimulationJobMapper.toDomain(running, OWNER);
        assertEquals(running, SimulationJobMapper.toDto(domain, running.progress(), running.estimatedDurationSeconds(), true));

        SimulationJob waiting = new SimulationJob("301234567", "3", 0, "48", JobState.WAITING, "waiting to be dispatched",
                null, null, null, t, null, null, null, false, "REL", null, null);
        assertEquals(waiting, SimulationJobMapper.toDto(SimulationJobMapper.toDomain(waiting, OWNER), null, null, true));

        SimulationJob failed = new SimulationJob("301234567", "3", 0, "48", JobState.FAILED, "solver exited (code=1)",
                null, null, null, t, t, t.plusMinutes(5), t.plusMinutes(5), false, "REL", "compute-7", "PBS:99.master");
        assertEquals(failed, SimulationJobMapper.toDto(SimulationJobMapper.toDomain(failed, OWNER), null, null, true));
    }

    @Test
    public void hostAndBatchJobIdAreForTheOwnerAndAdministratorsOnly() {
        SimulationJobStatus running = job(0, SchedulerStatus.RUNNING, "running...", false);
        SimulationJob forOwner = SimulationJobMapper.toDto(running, null, null, true);
        assertEquals("compute-7", forOwner.computeHost());
        assertEquals("SLURM:1234567", forOwner.batchJobId());
        SimulationJob forOthers = SimulationJobMapper.toDto(running, null, null, false);
        assertNull(forOthers.computeHost());
        assertNull(forOthers.batchJobId());
    }

    @Test
    public void runIdIsTheTaskIdsUserCounter() {
        assertEquals("0", SimulationJobMapper.runId(0));
        assertEquals("3", SimulationJobMapper.runId(48));
        assertEquals("3", SimulationJobMapper.runId(49), "retries (bits 0-3) are the same run");
        SimulationJob dto = SimulationJobMapper.toDto(job(0, 50, SchedulerStatus.RUNNING,
                SimulationMessage.MESSAGE_JOB_RUNNING_UNKNOWN, false), null, null, true);
        assertEquals("3", dto.runId());
        assertEquals("50", dto.taskId());
    }

    @Test
    public void progressComesFromTheEventOrTheStoredProgressMessageAndOnlyWhileRunning() {
        SimulationJobStatus storedProgress = job(0, 48, SchedulerStatus.RUNNING, SimulationMessage.workerProgress(0.25), false);
        assertEquals(0.25, SimulationJobMapper.toDto(storedProgress, null, null, true).progress());
        assertEquals(0.5, SimulationJobMapper.toDto(storedProgress, 0.5, null, true).progress(), "the event's value wins");
        SimulationJobStatus done = job(0, 48, SchedulerStatus.COMPLETED, SimulationMessage.MESSAGE_JOB_COMPLETED, true);
        assertNull(SimulationJobMapper.toDto(done, 1.0, null, true).progress());
        assertNull(SimulationJobMapper.progressOf(SimulationMessage.MESSAGE_JOB_RUNNING_UNKNOWN));
        assertNull(SimulationJobMapper.progressOf(SimulationMessage.solverProgressPhase("meshing")));
    }

    @Test
    public void aSolversPhaseSurvivesTheRoundTrip() {
        SimulationJobStatus meshing = job(0, 48, SchedulerStatus.RUNNING, SimulationMessage.solverProgressPhase("meshing"), false);
        SimulationJob dto = SimulationJobMapper.toDto(meshing, 0.1, null, true);
        assertEquals("meshing", dto.phase());
        assertEquals("meshing", SimulationJobMapper.toDomain(dto, OWNER).getSimulationMessage().progressPhase());
        // a running message that is not a phase does not become one
        SimulationJob plain = SimulationJobMapper.toDto(job(0, SchedulerStatus.RUNNING, "worker starting", false), null, null, true);
        assertNull(plain.phase());
        assertNull(SimulationJobMapper.toDomain(plain, OWNER).getSimulationMessage().progressPhase());
    }

    @Test
    public void anUnknownEstimatedDurationIsNull() {
        SimulationJobStatus running = job(0, SchedulerStatus.RUNNING, "running...", false);
        assertNull(SimulationJobMapper.toDto(running, null, 0, true).estimatedDurationSeconds());
        assertEquals(3600, SimulationJobMapper.toDto(running, null, 3600, true).estimatedDurationSeconds());
    }

    @Test
    public void anUnparsableBatchJobIdIsDropped() {
        assertNull(SimulationJobMapper.htcJobId("SLURM:not-a-number"));
        assertNull(SimulationJobMapper.htcJobId(null));
        assertEquals("SGE:42", SimulationJobMapper.htcJobId("SGE:42").toDatabase());
    }
}
