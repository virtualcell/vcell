package org.vcell.restq.v2.simulations;

import java.sql.SQLException;
import java.util.List;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.SimulationJobStatusPersistent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.mapping.simulations.RunRequestMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.api.mapping.simulations.SimulationStatusMapper;
import org.vcell.restq.services.RunRequestRefusedException;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

/**
 * Run control of {@code /api/v2}: start a run, stop a run, read a run request (docs/api-v2-run-control-design.md
 * §2.1 #1, #3, #12). vcell-rest never writes job rows: it records a request in {@code vc_simrunrequest}, through the
 * same writer and checks as v1 ({@link SimulationRestService}), and this site's sched carries it out on its next
 * dispatch pass (docs/sched-run-request-proposal.md).
 *
 * <p><b>Access</b> (design §2.4, rows 1, 3 and 12). The owner always comes from the database. Who is an admin is
 * decided by {@link Callers#isAdmin}.
 * <ul>
 *   <li>start: the owner; an admin who is not the owner gets 403 {@code forbidden} (a start runs as the owner);</li>
 *   <li>stop: the owner or an admin;</li>
 *   <li>read a request: the owner or an admin;</li>
 *   <li>anyone else gets 404 {@code not-found}, whether or not they can read the simulation's documents. The design
 *       answers 403 to a caller who can reach the simulation (a group member, or anyone for a public model); that
 *       needs the reachability check of style §10.4 ({@code AccessPolicy.canReadResults}), built in its own step.
 *       Until then every caller who may not act is answered as one who cannot see, which reveals nothing.</li>
 * </ul>
 */
@ApplicationScoped
public class SimulationRunsService {

    private static final Logger lg = LogManager.getLogger(SimulationRunsService.class);

    @Inject
    SimulationRestService writer;

    @Inject
    Callers callers;

    private enum Role { OWNER, ADMIN, NONE }

    /** #1: records a start request of the caller's simulation and answers it, pending, with its location. */
    public RestResponse<SimulationRunRequest> startRun(User caller, String simulationId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId);
        KeyValue simKey = new KeyValue(simulationId);
        SimulationRep simRep = requireSimulation(simKey);
        Role role = roleOf(caller, simRep.getOwner().getID());
        if (role == Role.NONE) {
            throw notFound(simulationId);
        }
        if (role == Role.ADMIN) {
            throw new ProblemException(ProblemType.FORBIDDEN, "Only the simulation's owner can start a run of it.");
        }
        SimRunRequest request;
        try {
            request = writer.recordStartRequest(simRep, caller, callers.isAdmin(caller));
        } catch (RunRequestRefusedException e) {
            throw new ProblemException(problemType(e.problem()), e.detail());
        } catch (ObjectNotFoundException e) {
            // deleted between the lookup and the insert (the foreign-key race, proposal §3.5)
            throw notFound(simulationId);
        }
        String location = requestPath(simulationId, request.id().toString());
        return RestResponse.ResponseBuilder.accepted(toDto(request, location)).header("Location", location).build();
    }

    /**
     * #3: stops run {@code runId}. For the simulation's latest run, of this site: cancels a pending start, records a
     * stop request (unless one of this run is already pending) and answers 202 with the run while it is active, 200
     * once it has ended. A stop is recorded for an ended latest run too, so sched also clears stray solver processes
     * of the simulation, as RPC and v1 stops do (proposal §3.2). An older run has ended: nothing is recorded, 200.
     */
    public RestResponse<SimulationRun> stopRun(User caller, String simulationId, String runId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId, SimulationIds.RUN_ID, runId);
        KeyValue simKey = new KeyValue(simulationId);
        int run = Integer.parseInt(runId);
        SimulationRep simRep = requireSimulation(simKey);
        if (roleOf(caller, simRep.getOwner().getID()) == Role.NONE) {
            throw notFound(simulationId);
        }
        SimulationJobStatusPersistent[] allTasks = writer.readAllJobTasks(simKey);
        Integer latestRun = RunTasks.latestRun(allTasks);
        List<SimulationJobStatusPersistent> members = latestRun == null || run > latestRun ? List.of() : RunTasks.membersOfRun(allTasks, run);
        if (members.isEmpty()) {
            throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationId + " has no run " + runId + ".");
        }
        if (run < latestRun) {
            // an older run has ended; stopping it must not touch the newer one, so nothing is recorded
            return RestResponse.ResponseBuilder.ok(toDto(members, false)).build();
        }
        VCellServerID site = members.get(0).getServerID();
        if (!VCellServerID.getSystemServerID().equals(site)) {
            throw new ProblemException(ProblemType.WRONG_SITE, "Run " + runId + " of simulation " + simulationId
                    + " belongs to VCell site " + site + "; stop it there.");
        }
        try {
            writer.cancelPendingStarts(simKey, caller);
            boolean stopPending = writer.getPendingRunRequests(simKey).stream().anyMatch(r ->
                    r.kind() == SimRunRequest.Kind.STOP && r.runID() != null && r.runID() == run);
            if (!stopPending) {
                writer.recordStopRequest(simKey, caller, run);
            } else {
                lg.info("stop of run {} of simulation {} by {}: a stop of it is already pending", run, simKey, caller.getName());
            }
        } catch (ObjectNotFoundException e) {
            throw notFound(simulationId);
        }
        SimulationRun body = toDto(members, true);
        return RunTasks.ended(members)
                ? RestResponse.ResponseBuilder.ok(body).build()
                : RestResponse.ResponseBuilder.accepted(body).build();
    }

    /** #12: a run request of the simulation, for its owner or an admin. */
    public SimulationRunRequest getRunRequest(User caller, String simulationId, String requestId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId, "requestId", requestId);
        SimRunRequest request = writer.getRunRequest(new KeyValue(requestId));
        if (request == null || !request.simKey().equals(new KeyValue(simulationId))) {
            throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationId + " has no run request " + requestId + ".");
        }
        // the owner recorded with the request was read from the database by the writer
        if (roleOf(caller, request.ownerKey()) == Role.NONE) {
            throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationId + " has no run request " + requestId + ".");
        }
        return toDto(request, requestPath(simulationId, requestId));
    }

    // ------------------------------------------------------------------ helpers

    private Role roleOf(User caller, KeyValue ownerKey) throws DataAccessException {
        if (caller.getID().equals(ownerKey)) {
            return Role.OWNER;
        }
        return callers.isAdmin(caller) ? Role.ADMIN : Role.NONE;
    }

    private SimulationRep requireSimulation(KeyValue simKey) throws DataAccessException, SQLException {
        SimulationRep simRep = writer.readSimulationRep(simKey);
        if (simRep == null) {
            throw notFound(simKey.toString());
        }
        return simRep;
    }

    private static void validate(String... namesAndValues) {
        List<FieldError> errors = SimulationIds.validate(namesAndValues);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "An id in the path is not valid.", errors);
        }
    }

    private static ProblemException notFound(String simulationId) {
        return new ProblemException(ProblemType.NOT_FOUND, "No simulation " + simulationId + " that you can run or stop.");
    }

    /** The catalogued type of a writer's refusal; the writer refuses only with these two. */
    private static ProblemType problemType(String slug) {
        return switch (slug) {
            case SimulationRestService.PROBLEM_SIMULATION_RUNNING -> ProblemType.SIMULATION_RUNNING;
            case SimulationRestService.PROBLEM_TOO_MANY_JOBS -> ProblemType.TOO_MANY_JOBS;
            default -> ProblemType.INTERNAL_ERROR;
        };
    }

    static String requestPath(String simulationId, String requestId) {
        return ApiV2.PATH + "/simulations/" + simulationId + "/run-requests/" + requestId;
    }

    private static SimulationRunRequest toDto(SimRunRequest r, String path) {
        return RunRequestMapper.toDto(r.id().toString(), r.simKey().toString(), r.kind().name(), r.state().name(),
                r.runID(), r.problem(), r.detail(), r.createDate(), r.processDate(), path);
    }

    /** The run on the wire; compute host and batch job id are filled, as only the owner and admins get here. */
    private static SimulationRun toDto(List<SimulationJobStatusPersistent> members, boolean stopRequested) {
        return SimulationStatusMapper.toRunDto(RunTasks.toDomain(members), stopRequested, true);
    }
}
