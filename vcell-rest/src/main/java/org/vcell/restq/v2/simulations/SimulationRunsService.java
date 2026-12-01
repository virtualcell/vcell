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
import org.vcell.access.AccessPolicy;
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
 *   <li>anyone else who can read the simulation's results ({@link AccessPolicy#canReadResults}, style §10.4: a group
 *       member of a document linking it, or anyone for a public one) gets 403 {@code forbidden}: they can see it, but
 *       may not act on it;</li>
 *   <li>a caller who cannot see the simulation gets 404 {@code not-found}, as for one that does not exist, so its
 *       existence is not revealed.</li>
 * </ul>
 * The order is: no such simulation (or request) → 404; owner or admin → proceed; can read its results → 403; else
 * 404. Reachability is asked only of a caller who may not act, so an owner's or admin's call makes no extra query.
 *
 * <p><b>Child simulations</b> (design §2.9). Access is decided on the simulation the caller names, as above. A start is
 * always recorded on the named simulation's own key: running a child makes it independent, as the desktop does, so a run
 * never writes into its parent's key. A stop acts on the <b>data simulation</b>
 * ({@link SimulationRestService#dataSimulationKey}: the same-owner parent of a child never started, else the simulation
 * itself): it cancels that key's pending starts and stops that key's run. A run request of the named simulation is one
 * recorded on either key. Responses carry both ids: {@code simulationId} as named, {@code dataSimulationId} the key that
 * holds the runs.
 */
@ApplicationScoped
public class SimulationRunsService {

    private static final Logger lg = LogManager.getLogger(SimulationRunsService.class);

    @Inject
    SimulationRestService writer;

    @Inject
    Callers callers;

    @Inject
    AccessPolicy accessPolicy;

    private enum Role { OWNER, ADMIN, NONE }

    /** #1: records a start request of the caller's simulation and answers it, pending, with its location. */
    public RestResponse<SimulationRunRequest> startRun(User caller, String simulationId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId);
        KeyValue simKey = new KeyValue(simulationId);
        SimulationRep simRep = requireSimulation(simKey);
        Role role = roleOf(caller, simRep.getOwner().getID());
        if (role == Role.NONE) {
            throw mayNotAct(caller, simKey, "Only the simulation's owner can start a run of it.");
        }
        if (role == Role.ADMIN) {
            throw new ProblemException(ProblemType.FORBIDDEN, "Only the simulation's owner can start a run of it.");
        }
        SimRunRequest request;
        try {
            // Always on the simulation's own key, never its parent's: running a child makes it independent, as the
            // desktop does (design §2.9). Its own request then keeps every later read and stop on its own key.
            request = writer.recordStartRequest(simRep, caller, callers::isAdmin);
        } catch (RunRequestRefusedException e) {
            throw new ProblemException(problemType(e.problem()), e.detail());
        } catch (ObjectNotFoundException e) {
            // deleted between the lookup and the insert (the foreign-key race, proposal §3.5)
            throw notFound(simulationId);
        }
        String location = requestPath(simulationId, request.id().toString());
        return RestResponse.ResponseBuilder.accepted(toDto(request, simulationId, location)).header("Location", location).build();
    }

    /**
     * #3: stops run {@code runId}.
     * <ul>
     *   <li>An older run (not the latest when the stop arrives) has ended: nothing is recorded, 200. A run only ever
     *       becomes older, so this needs no lock.</li>
     *   <li>The latest run: first the simulation's pending starts are cancelled, then the runs are read again and the
     *       stop decided, in v1's order (proposal §3.8). If the run is no longer the latest because sched accepted a
     *       start request meanwhile (before it could be cancelled), that start's run is stopped instead, as v1 would (its
     *       stop targets the latest run read after the cancel); the answer is the named run, ended, 200. A newer run
     *       made without a request (an RPC start) leaves the named run an older one: 200, nothing recorded. Otherwise a stop of the named run is
     *       recorded, unless one of it is already pending for this site, and the answer is 202 while it is active, 200
     *       once it has ended. A stop is recorded for an ended latest run too, so sched also clears stray solver
     *       processes of the simulation, as RPC and v1 stops do (proposal §3.2).</li>
     *   <li>A run of another site: 409 wrong-site, nothing recorded (but a pending start is still cancelled).</li>
     * </ul>
     */
    public RestResponse<SimulationRun> stopRun(User caller, String simulationId, String runId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId, SimulationIds.RUN_ID, runId);
        KeyValue simKey = new KeyValue(simulationId);
        int run = Integer.parseInt(runId);
        SimulationRep simRep = requireSimulation(simKey);
        User owner = simRep.getOwner();
        if (roleOf(caller, owner.getID()) == Role.NONE) {
            throw mayNotAct(caller, simKey, "Only the simulation's owner and administrators can stop its runs.");
        }
        // The runs are the data simulation's (design §2.9); access was decided on the simulation named. A same-owner
        // parent has the same owner, so the owner above is the runs' owner too.
        KeyValue dataKey = writer.dataSimulationKey(simKey);
        // Which run is named: read first only to answer 404 and to tell an older run from the latest.
        SimulationJobStatusPersistent[] tasks = writer.readAllJobTasks(dataKey);
        Integer latestRun = RunTasks.latestRun(tasks);
        List<SimulationJobStatusPersistent> members = latestRun == null || run > latestRun ? List.of() : RunTasks.membersOfRun(tasks, run);
        if (members.isEmpty()) {
            throw noSuchRun(simulationId, runId);
        }
        if (run < latestRun) {
            // an older run has ended; stopping it must not touch the newer one, so nothing is recorded
            return RestResponse.ResponseBuilder.ok(toDto(simulationId, members, owner, false)).build();
        }
        try {
            // v1's order: cancel the pending starts, then read the runs and decide
            writer.cancelPendingStarts(dataKey, caller);
            tasks = writer.readAllJobTasks(dataKey);
            latestRun = RunTasks.latestRun(tasks);
            members = RunTasks.membersOfRun(tasks, run);
            if (latestRun == null || members.isEmpty()) {
                // the simulation was deleted meanwhile (its job rows cascade with it), or the run's rows were removed:
                // the run is gone, as for a run that never existed (review round 4, finding 2)
                throw noSuchRun(simulationId, runId);
            }
            int target = run;
            if (latestRun > run) {
                // Made by a start request sched accepted before it could be cancelled? No stop is recorded yet, so that
                // start is the simulation's newest request (the cancel found it no longer pending).
                int newer = latestRun;
                SimRunRequest newest = writer.getNewestRunRequest(dataKey);
                boolean madeByAStartThatWasNotCancelled = newest != null && newest.kind() == SimRunRequest.Kind.START
                        && newest.state() == SimRunRequest.State.ACCEPTED && newest.runID() != null && newest.runID() == newer;
                if (!madeByAStartThatWasNotCancelled) {
                    // a run started meanwhile by another path (RPC): the named run is now an older one
                    return RestResponse.ResponseBuilder.ok(toDto(simulationId, members, owner, false)).build();
                }
                lg.info("stop of run {} of simulation {} by {}: a pending start was accepted before it could be cancelled; "
                        + "stopping the run it made, {}", run, dataKey, caller.getName(), newer);
                target = newer;
            }
            List<SimulationJobStatusPersistent> targetMembers = target == run ? members : RunTasks.membersOfRun(tasks, target);
            if (targetMembers.isEmpty()) {
                // cannot happen while target is the latest run of the same read, but a 500 is the wrong answer if it does
                throw noSuchRun(simulationId, runId);
            }
            VCellServerID site = targetMembers.get(0).getServerID();
            if (!VCellServerID.getSystemServerID().equals(site)) {
                throw new ProblemException(ProblemType.WRONG_SITE, "Run " + target + " of simulation " + simulationId
                        + " belongs to VCell site " + site + "; stop it there.");
            }
            int stopRun = target;
            boolean stopPending = writer.getPendingRunRequests(dataKey).stream().anyMatch(r ->
                    r.kind() == SimRunRequest.Kind.STOP && r.runID() != null && r.runID() == stopRun
                            && VCellServerID.getSystemServerID().equals(r.serverID()));
            if (!stopPending) {
                writer.recordStopRequest(dataKey, caller, stopRun);
            } else {
                lg.info("stop of run {} of simulation {} by {}: a stop of it is already pending", stopRun, dataKey, caller.getName());
            }
            if (target != run) {
                return RestResponse.ResponseBuilder.ok(toDto(simulationId, members, owner, false)).build();
            }
        } catch (ObjectNotFoundException e) {
            throw notFound(simulationId);
        }
        SimulationRun body = toDto(simulationId, members, owner, true);
        return RunTasks.ended(members)
                ? RestResponse.ResponseBuilder.ok(body).build()
                : RestResponse.ResponseBuilder.accepted(body).build();
    }

    /**
     * #12: a run request of the simulation, for its owner or an admin (design §2.4 row 12; an admin may read any
     * request, §2.7). Another caller who can read the simulation's results gets 403, anyone else 404.
     */
    public SimulationRunRequest getRunRequest(User caller, String simulationId, String requestId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId, "requestId", requestId);
        KeyValue simKey = new KeyValue(simulationId);
        SimRunRequest request = writer.getRunRequest(new KeyValue(requestId));
        // A request of the named simulation is one recorded on it, or on its data simulation (design §2.9): a never-started
        // child shows its parent's runs, and a stop through it is recorded on the parent, so those requests are its too.
        // The resolver is asked only for a request recorded on another key.
        if (request == null || !(request.simKey().equals(simKey) || request.simKey().equals(writer.dataSimulationKey(simKey)))) {
            throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationId + " has no run request " + requestId + ".");
        }
        // The owner recorded with the request was read from the database by the writer; a same-owner parent's owner is
        // the named simulation's. Reachability is asked of the simulation named, not of the key the request is on.
        if (roleOf(caller, request.ownerKey()) == Role.NONE) {
            if (accessPolicy.canReadResults(caller, simKey)) {
                throw new ProblemException(ProblemType.FORBIDDEN,
                        "Only the simulation's owner and administrators can read its run requests.");
            }
            throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationId + " has no run request " + requestId + ".");
        }
        return toDto(request, simulationId, requestPath(simulationId, requestId));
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

    /**
     * The refusal of a caller who is neither the owner nor an admin: 403 {@code forbidden} with {@code detail} if they
     * can read the simulation's results (style §10.4), else 404 {@code not-found}, as if it did not exist.
     */
    private ProblemException mayNotAct(User caller, KeyValue simKey, String detail) throws DataAccessException {
        if (accessPolicy.canReadResults(caller, simKey)) {
            return new ProblemException(ProblemType.FORBIDDEN, detail);
        }
        return notFound(simKey.toString());
    }

    private static ProblemException notFound(String simulationId) {
        return new ProblemException(ProblemType.NOT_FOUND, "No simulation " + simulationId + " that you can run or stop.");
    }

    private static ProblemException noSuchRun(String simulationId, String runId) {
        return new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationId + " has no run " + runId + ".");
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

    /** The request on the wire: {@code simulationId} as the caller named it, {@code dataSimulationId} the key it is on. */
    private static SimulationRunRequest toDto(SimRunRequest r, String simulationId, String path) {
        return RunRequestMapper.toDto(r.id().toString(), simulationId, r.simKey().toString(), r.kind().name(), r.state().name(),
                r.runID(), r.problem(), r.detail(), r.createDate(), r.processDate(), path);
    }

    /**
     * The run on the wire, with the owner read from the database; compute host and batch job id are filled, as only
     * the owner and admins get here. {@code simulationId} is the simulation named; the run's {@code dataSimulationId} is
     * the key its jobs are under.
     */
    private static SimulationRun toDto(String simulationId, List<SimulationJobStatusPersistent> members, User owner, boolean stopRequested) {
        return SimulationStatusMapper.toRunDto(simulationId, RunTasks.toDomain(members), owner, stopRequested, true);
    }
}
