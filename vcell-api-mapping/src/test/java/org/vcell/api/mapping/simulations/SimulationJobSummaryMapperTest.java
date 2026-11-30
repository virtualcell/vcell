package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.vcell.api.mapping.simulations.JobFixtures.OWNER;
import static org.vcell.api.mapping.simulations.JobFixtures.job;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.simulations.DocumentLink;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJobSummary;

import cbit.vcell.server.BioModelLink;
import cbit.vcell.server.MathModelLink;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.SimulationMetadata;
import cbit.vcell.solver.SolverDescription;

/** DB-free round trips of {@link SimulationJobSummaryMapper}: {@code SimulationJobSummary} ↔ {@code SimpleJobStatus} (design §5.1). */
@Tag("Fast")
public class SimulationJobSummaryMapperTest {

    private static final SolverDescription SOLVER = SolverDescription.CombinedSundials;

    private static SimpleJobStatus domain(SchedulerStatus state, boolean hasData,
                                          cbit.vcell.server.SimulationDocumentLink link) {
        SimulationJobStatus js = job(1, 50, state, cbit.vcell.solver.server.SimulationMessage.create(
                JobFixtures.defaultDetailedState(state), "message " + state, null), hasData);
        SimulationMetadata md = new SimulationMetadata(js.getVCSimulationIdentifier(), "Simulation 3", OWNER,
                SimulationJobSummaryMapper.solverTaskDescription(SOLVER.getDisplayLabel()), 10, 10, null, 4);
        return new SimpleJobStatus(md, link, js, null);
    }

    /** The columns of the desktop's "Simulation jobs" dialog (SimulationJobsTableModel), plus the owner. */
    private static void assertSameColumns(SimpleJobStatus expected, SimpleJobStatus actual) {
        assertEquals(expected.simulationMetadata.vcSimID.getSimulationKey(), actual.simulationMetadata.vcSimID.getSimulationKey());
        assertEquals(expected.simulationMetadata.simname, actual.simulationMetadata.simname);
        assertEquals(expected.simulationMetadata.owner, actual.simulationMetadata.owner);
        assertEquals(expected.simulationMetadata.solverTaskDesc.getSolverDescription(),
                actual.simulationMetadata.solverTaskDesc.getSolverDescription());
        assertEquals(expected.jobStatus.getJobIndex(), actual.jobStatus.getJobIndex());
        assertEquals(expected.jobStatus.getTaskID(), actual.jobStatus.getTaskID());
        assertEquals(expected.jobStatus.getSubmitDate(), actual.jobStatus.getSubmitDate());
        assertEquals(expected.jobStatus.hasData(), actual.jobStatus.hasData());
        assertEquals(expected.jobStatus.getSchedulerStatus(), actual.jobStatus.getSchedulerStatus());
        assertEquals(expected.jobStatus.getSimulationMessage().getDisplayMessage(),
                actual.jobStatus.getSimulationMessage().getDisplayMessage());
        assertEquals(expected.jobStatus.getServerID(), actual.jobStatus.getServerID());
        if (expected.simulationDocumentLink instanceof BioModelLink e) {
            BioModelLink a = assertInstanceOf(BioModelLink.class, actual.simulationDocumentLink);
            assertEquals(e.bioModelKey, a.bioModelKey);
            assertEquals(e.bioModelName, a.bioModelName);
            assertEquals(e.simContextName, a.simContextName);
        } else if (expected.simulationDocumentLink instanceof MathModelLink e) {
            MathModelLink a = assertInstanceOf(MathModelLink.class, actual.simulationDocumentLink);
            assertEquals(e.mathModelKey, a.mathModelKey);
            assertEquals(e.mathModelName, a.mathModelName);
        } else {
            assertNull(actual.simulationDocumentLink);
        }
    }

    @Test
    public void domainToDtoToDomainKeepsTheJobsDialogColumns() {
        BioModelLink bml = new BioModelLink("201234567", "201000000", "My model", "211234567", "211000000", "Application 1");
        MathModelLink mml = new MathModelLink("201234568", "201000001", "My math model");
        for (SchedulerStatus s : SchedulerStatus.values()) {
            for (cbit.vcell.server.SimulationDocumentLink link : new cbit.vcell.server.SimulationDocumentLink[]{bml, mml, null}) {
                SimpleJobStatus original = domain(s, s.isDone(), link);
                SimulationJobSummary dto = SimulationJobSummaryMapper.toDto(original, original.jobStatus.getTaskID() >> 4, false);
                assertSameColumns(original, SimulationJobSummaryMapper.toDomain(dto, OWNER));
            }
        }
    }

    @Test
    public void dtoToDomainToDtoIsIdentity() {
        OffsetDateTime t = OffsetDateTime.of(2026, 11, 30, 12, 0, 0, 0, ZoneOffset.UTC);
        SimulationJobSummary bio = new SimulationJobSummary("301234567", "Simulation 3", "3", 1, "50", JobState.COMPLETED,
                "completed", SOLVER.getDisplayLabel(), t, true, "REL",
                new DocumentLink("201234567", "My model", "Application 1", null, null), null);
        assertEquals(bio, SimulationJobSummaryMapper.toDto(SimulationJobSummaryMapper.toDomain(bio, OWNER), 3, false));
        SimulationJobSummary math = new SimulationJobSummary("301234567", "Simulation 3", "3", 0, "48", JobState.QUEUED,
                "queued...", null, t, false, "ALPHA", new DocumentLink(null, null, null, "201234568", "My math model"), null);
        assertEquals(math, SimulationJobSummaryMapper.toDto(SimulationJobSummaryMapper.toDomain(math, OWNER), 3, false));
    }

    @Test
    public void theRunIsTheOneGivenNotTheJobsOwnTaskCounter() {
        // P5-1a: job 1's task 32 (its own counter says run 2) belongs to job 0's run 4 after a partial start
        SimpleJobStatus job1 = domain(SchedulerStatus.RUNNING, false, null);
        SimulationJobStatus js = job(1, 32, SchedulerStatus.RUNNING, cbit.vcell.solver.server.SimulationMessage.create(
                JobFixtures.defaultDetailedState(SchedulerStatus.RUNNING), "running", null), false);
        SimpleJobStatus status = new SimpleJobStatus(job1.simulationMetadata, null, js, null);
        SimulationJobSummary dto = SimulationJobSummaryMapper.toDto(status, 4, false);
        assertEquals("4", dto.runId());
        assertEquals("32", dto.taskId(), "the job's own task stays visible");
    }

    @Test
    public void theOwnerNameIsForTheAdministratorsQueryOnly() {
        SimpleJobStatus s = domain(SchedulerStatus.RUNNING, false, null);
        assertNull(SimulationJobSummaryMapper.toDto(s, 3, false).ownerName());
        assertEquals(OWNER.getName(), SimulationJobSummaryMapper.toDto(s, 3, true).ownerName());
    }

    @Test
    public void aSolverThisClientDoesNotKnowIsLeftOut() {
        assertNull(SimulationJobSummaryMapper.solverTaskDescription("A solver added next year"));
        assertNull(SimulationJobSummaryMapper.solverTaskDescription(null));
        for (SolverDescription sd : SolverDescription.values()) {
            assertEquals(sd, SimulationJobSummaryMapper.solverTaskDescription(sd.getDisplayLabel()).getSolverDescription(),
                    sd.name());
        }
    }
}
