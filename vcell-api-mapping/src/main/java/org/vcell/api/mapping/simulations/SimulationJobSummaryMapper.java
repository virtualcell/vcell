package org.vcell.api.mapping.simulations;

import java.util.Date;

import org.vcell.api.dto.simulations.DocumentLink;
import org.vcell.api.dto.simulations.SimulationJobSummary;
import org.vcell.util.CommentStringTokenizer;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import cbit.vcell.math.VCML;
import cbit.vcell.server.BioModelLink;
import cbit.vcell.server.MathModelLink;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimulationDocumentLink;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.solver.SimulationMetadata;
import cbit.vcell.solver.SolverDescription;
import cbit.vcell.solver.SolverTaskDescription;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * Maps one row of a job query between the wire ({@link SimulationJobSummary}) and the domain
 * ({@link SimpleJobStatus}), in both directions (docs/api-v2-run-control-design.md §2.2, §4.1).
 *
 * <p>A summary carries what the desktop's "Simulation jobs" dialog shows. A rebuilt {@link SimpleJobStatus}
 * therefore lacks the rest: execution dates, compute host and batch job id (an execution status holds only
 * {@code hasData}), the solver settings other than the solver, mesh sizes, scan count, the documents' branch
 * ids and application key, and the state info (queue ordinal or progress).
 */
public final class SimulationJobSummaryMapper {

    private SimulationJobSummaryMapper() {
    }

    /**
     * Domain to wire.
     *
     * @param run              the run the job belongs to: job 0's run (design P5-1a), which the caller decides from job
     *                         0's tasks ({@code RunTasks.runOfTask} in vcell-rest). Not the job's own {@code taskID >> 4}:
     *                         each job numbers its tasks from its own history, so after a partial start a scan's jobs
     *                         can sit at different run numbers.
     * @param includeOwnerName true for the administrators' query only (design §2.2)
     */
    public static SimulationJobSummary toDto(SimpleJobStatus status, int run, boolean includeOwnerName) {
        SimulationJobStatus js = status.jobStatus;
        SimulationMetadata md = status.simulationMetadata;
        String solver = null;
        if (md != null && md.solverTaskDesc != null && md.solverTaskDesc.getSolverDescription() != null) {
            solver = md.solverTaskDesc.getSolverDescription().getDisplayLabel();
        }
        User owner = md != null && md.owner != null ? md.owner : js.getVCSimulationIdentifier().getOwner();
        return new SimulationJobSummary(
                js.getVCSimulationIdentifier().getSimulationKey().toString(),
                md == null ? null : md.simname,
                Integer.toString(run),
                js.getJobIndex(),
                Integer.toString(js.getTaskID()),
                SimulationJobMapper.toDto(js.getSchedulerStatus()),
                js.getSimulationMessage().getDisplayMessage(),
                solver,
                SimulationJobMapper.toDto(js.getSubmitDate()),
                js.hasData(),
                js.getServerID() == null ? null : js.getServerID().toString(),
                toDto(status.simulationDocumentLink),
                includeOwnerName && owner != null ? owner.getName() : null);
    }

    /**
     * Wire to domain, for the desktop's jobs dialog. The owner is the caller for its own jobs.
     *
     * @throws IllegalArgumentException if the job's state is {@code UNKNOWN}
     */
    public static SimpleJobStatus toDomain(SimulationJobSummary dto, User owner) {
        VCSimulationIdentifier vcSimId = new VCSimulationIdentifier(new KeyValue(dto.simulationId()), owner);
        Date submitDate = SimulationJobMapper.toDomain(dto.submittedAt());
        SimulationExecutionStatus exe = dto.hasData()
                ? new SimulationExecutionStatus(null, null, submitDate == null ? new Date(0) : submitDate, null, true, null)
                : null;
        SimulationJobStatus js = new SimulationJobStatus(
                dto.site() == null ? null : VCellServerID.getServerID(dto.site()),
                vcSimId,
                dto.jobIndex(),
                submitDate,
                SimulationJobMapper.toDomain(dto.state()),
                Integer.parseInt(dto.taskId()),
                SimulationJobMapper.message(dto.state(), dto.message(), null, null),
                null,
                exe);
        SimulationMetadata md = new SimulationMetadata(vcSimId, dto.simulationName(), owner,
                solverTaskDescription(dto.solver()), null, null, null, null);
        return new SimpleJobStatus(md, toDomain(dto.document()), js, null);
    }

    /** Domain to wire; null for null or an unknown kind of link. */
    public static DocumentLink toDto(SimulationDocumentLink link) {
        if (link instanceof BioModelLink bml) {
            return new DocumentLink(bml.bioModelKey, bml.bioModelName, bml.simContextName, null, null);
        }
        if (link instanceof MathModelLink mml) {
            return new DocumentLink(null, null, null, mml.mathModelKey, mml.mathModelName);
        }
        return null;
    }

    /** Wire to domain; null for null or a link of neither kind. Branch ids and the application key are not on the wire. */
    public static SimulationDocumentLink toDomain(DocumentLink link) {
        if (link == null) {
            return null;
        }
        if (link.bioModelId() != null) {
            return new BioModelLink(link.bioModelId(), null, link.bioModelName(), null, null, link.applicationName());
        }
        if (link.mathModelId() != null) {
            return new MathModelLink(link.mathModelId(), null, link.mathModelName());
        }
        return null;
    }

    /**
     * A solver task description that names only the solver, as the jobs query on the server builds one from
     * stored VCML; null when there is no solver or this client does not know it (one added later).
     */
    static SolverTaskDescription solverTaskDescription(String solverDisplayLabel) {
        if (solverDisplayLabel == null) {
            return null;
        }
        try {
            SolverDescription sd = SolverDescription.fromDisplayLabel(solverDisplayLabel);
            if (sd == null) {
                return null;
            }
            String vcml = VCML.SolverTaskDescription + " " + VCML.BeginBlock + " " + VCML.SolverDescription + " \""
                    + sd.getDatabaseName() + "\" " + VCML.EndBlock;
            return new SolverTaskDescription(new CommentStringTokenizer(vcml));
        } catch (IllegalArgumentException | DataAccessException e) {
            return null;
        }
    }
}
