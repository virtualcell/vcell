package org.vcell.restq.v2.simulations;

import java.sql.SQLException;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.headers.Header;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

/**
 * Run control: {@code POST /api/v2/simulations/{simulationId}/runs} (start), {@code POST
 * …/runs/{runId}/stop} (stop, a listed named action, style §1.1) and {@code GET …/run-requests/{requestId}}
 * (docs/api-v2-run-control-design.md §2.1 #1, #3, #12). They replace RPC S1/S2 and v1 {@code startSimulation} /
 * {@code stopSimulation}, which stay for older clients. The work is in {@link SimulationRunsService}.
 * Run status reads: {@code GET …/runs/{runId}} and {@code GET …/run-status} (#2, #4, step 5b), which replace RPC S3
 * (single) and v1 {@code getSimulationStatus}; the work is in {@link SimulationRunStatusService}.
 *
 * <p>Access (§2.4; the access-matrix tests are {@code SimulationRunsResourceTest} and
 * {@code SimulationRunStatusResourceTest}). Run control: a signed-in caller with a linked VCell account (anonymous:
 * 401 {@code not-authenticated}; a login with no linked account: 403 {@code account-not-linked}). Start: the owner
 * only. Stop and reading a request: the owner or an admin. Anyone else who can read the simulation's results: 403
 * {@code forbidden}; a caller who cannot see it: 404 (see {@link SimulationRunsService}). Status reads
 * ({@code @PermitAll}): whoever can read the simulation's results, anonymous callers included for a public one; anyone
 * else 404. Each method declares its own access, not the class: SmallRye OpenAPI documents a {@code @PermitAll} method
 * of an {@code @Authenticated} class as secured (a 403 and a security requirement it does not have).
 *
 * <p>Clients decide whether to use these endpoints from {@code GET /api/v2/capabilities}; Phase 5's feature group is
 * listed there only once its last endpoints (step 7) are built (design §4.1).
 */
@Path(ApiV2.PATH + "/simulations/{simulationId}")
@Tag(name = ApiV2.TAG_SIMULATIONS, description = "Simulations: start and stop runs, follow them, and list their jobs.")
public class SimulationRunsResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;
    private static final String WHO = " Requires a signed-in user with a linked VCell account: anonymous callers get 401 "
            + "(not-authenticated), a login with no linked VCell account 403 (account-not-linked).";
    /** Who may read run status: whoever can read the simulation's results (design §2.4 rows 2 and 4, style §10.4). */
    static final String READERS = "Readable by whoever can read the simulation's results: its owner, administrators, "
            + "members of a group a document linking it is shared with, and anyone, without signing in, when a "
            + "document version linking it is public. A login with no linked VCell account is treated as anonymous. "
            + "Anyone else gets 404 (not-found), as for a simulation that does not exist. A token that is sent but "
            + "invalid or expired gets 401 (not-authenticated).";

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationRunsService service;

    @Inject
    SimulationRunStatusService statusService;

    @POST
    @Path("/runs")
    @Produces(MediaType.APPLICATION_JSON)
    @Authenticated
    @Operation(operationId = "startSimulationRun", summary = "Start a run of a simulation",
            description = "Asks the server to start a new run of the simulation: one job per point of its parameter "
                    + "scan, counted by the server from the stored simulation. The scheduler carries the request out "
                    + "within a few seconds; the answer is the pending request, and the Location header names it. "
                    + "Read it (getSimulationRunRequest) until it is 'accepted' (with the new run's runId), "
                    + "'rejected' (with a problem saying why) or 'cancelled' (a stop overtook it). Refused at once "
                    + "with 409 simulation-running while the latest run its status shows is active or a start of it is "
                    + "already pending (for a simulation whose runs are another's, dataSimulationId in its status: also "
                    + "while a start is pending on that one; the start is still recorded on the simulation "
                    + "named), and with 409 too-many-jobs when its scan has more jobs than a "
                    + "non-administrator may run. Do not repeat a start after a lost response: read the simulation's "
                    + "requests and runs instead. Only the simulation's owner may start it; an administrator who is "
                    + "not the owner, or another user who can read the simulation's results (through a public or "
                    + "group-shared document), gets 403 (forbidden), and a caller who cannot see it 404 (not-found)." + WHO)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @APIResponse(responseCode = "202", description = "The start request, pending.",
            headers = @Header(name = "Location", description = "The request's path, to read it until it is decided.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationRunRequest.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the simulation id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: an administrator who is not the owner, or another user who can read the simulation's results, "
            + "or a login linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation, or not one the caller can see.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "409", description = "Problem simulation-running (the simulation's latest run, or the run its status shows, is active, "
            + "or a start is pending) "
            + "or too-many-jobs (the scan is over the per-scan limit).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<SimulationRunRequest> startSimulationRun(@PathParam("simulationId") String simulationId)
            throws DataAccessException, SQLException {
        User caller = callers.requireLinkedUser(securityIdentity);
        return service.startRun(caller, simulationId);
    }

    @GET
    @Path("/runs/{runId}")
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @PermitAll
    // optional sign-in (security: [{openId: []}, {}]): generated clients send a token when they have one, so an owner
    // reads their own private simulation, and anonymous callers are still allowed
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getSimulationRun", summary = "Get a run of a simulation",
            description = "Returns one run of the simulation: its state, aggregated over its jobs, and each job (one "
                    + "per point of the parameter scan) with its state, message, progress and times. stopRequested is "
                    + "true while a stop of the run is pending. A run's id is job 0's run, and every job reports it; "
                    + "each job's taskId is its own. Compute host and batch job id are filled only for the "
                    + "simulation's owner and administrators. " + READERS)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = "runId", description = "The run: a SimulationRun's runId, or an accepted start request's.",
            schema = @Schema(type = SchemaType.STRING, example = "3"))
    @APIResponse(responseCode = "200", description = "The run.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationRun.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more than one "
            + "VCell account. (A login with no linked account reads as anonymous.)",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation or run, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public SimulationRun getSimulationRun(@PathParam("simulationId") String simulationId,
                                          @PathParam("runId") String runId)
            throws DataAccessException, SQLException {
        return statusService.getRun(callers.optionalLinkedUser(securityIdentity), simulationId, runId);
    }

    @GET
    @Path("/run-status")
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @PermitAll
    // optional sign-in (security: [{openId: []}, {}]): generated clients send a token when they have one, so an owner
    // reads their own private simulation, and anonymous callers are still allowed
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getSimulationRunStatus", summary = "Get a simulation's run status",
            description = "Returns the state of the simulation's latest run, aggregated over its jobs, with that run "
                    + "(latestRun), or 'never-ran' when it has none. latestRun.stopRequested is true while a stop of it "
                    + "is pending. A start that is still pending is not shown here (it has no run yet): after starting "
                    + "a run, read its request (getSimulationRunRequest) for the run's id and wait for that run, so an "
                    + "earlier run's 'completed' is never taken for the new one's. Compute host and batch job id are "
                    + "filled only for the simulation's owner and administrators. " + READERS)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @APIResponse(responseCode = "200", description = "The simulation's run status.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationRunStatus.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the simulation id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more than one "
            + "VCell account. (A login with no linked account reads as anonymous.)",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public SimulationRunStatus getSimulationRunStatus(@PathParam("simulationId") String simulationId)
            throws DataAccessException, SQLException {
        return statusService.getRunStatus(callers.optionalLinkedUser(securityIdentity), simulationId);
    }

    @POST
    @Path("/runs/{runId}/stop")
    @Produces(MediaType.APPLICATION_JSON)
    @Authenticated
    @Operation(operationId = "stopSimulationRun", summary = "Stop a run of a simulation",
            description = "Asks the server to stop the run: its jobs are stopped and their batch jobs killed by the "
                    + "scheduler within a few seconds. The run, its partial results and its history are kept. Answers "
                    + "202 with the run while it is still active (stopRequested is true), and 200 with the run if it "
                    + "had already ended; repeating a stop is harmless. A start of the simulation that is still pending "
                    + "is cancelled (its request reads 'cancelled'). A stop of the latest run also asks the scheduler to "
                    + "clear any stray solver processes of the simulation, even when the run has ended. A run that "
                    + "belongs to another VCell site is refused with 409 wrong-site. The simulation's owner and "
                    + "administrators may stop a run; another user who can read the simulation's results (through a "
                    + "public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 "
                    + "(not-found)." + WHO)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = "runId", description = "The run: a SimulationRun's runId, or an accepted start request's.",
            schema = @Schema(type = SchemaType.STRING, example = "3"))
    @APIResponse(responseCode = "200", description = "The run had already ended; nothing more to stop.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationRun.class)))
    @APIResponse(responseCode = "202", description = "The run, with its stop requested.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationRun.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: a user who can read the simulation's results but is neither its owner nor an administrator, "
            + "or a login linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation or run, or not one the caller can see.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "409", description = "Problem wrong-site: the run belongs to another VCell site.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<SimulationRun> stopSimulationRun(@PathParam("simulationId") String simulationId,
                                                         @PathParam("runId") String runId)
            throws DataAccessException, SQLException {
        User caller = callers.requireLinkedUser(securityIdentity);
        return service.stopRun(caller, simulationId, runId);
    }

    @GET
    @Path("/run-requests/{requestId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Authenticated
    @NoCache
    @Operation(operationId = "getSimulationRunRequest", summary = "Get a run request",
            description = "Returns a start or stop request of the simulation and where it stands: 'pending' until the "
                    + "scheduler carries it out (within a few seconds), then 'accepted' (a start carries the run it "
                    + "created), 'rejected' (with a problem: simulation-running, too-many-jobs, wrong-site, not-found "
                    + "or internal-error), or 'cancelled' (a start that a stop overtook while it was pending). "
                    + "Decided requests are kept for at least 24 hours (removed within the hour after); then reading "
                    + "one is 404 (not-found). The simulation's owner and administrators may read "
                    + "it; another user who can read the simulation's results (through a public or group-shared "
                    + "document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found)." + WHO)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = "requestId", description = "The request, from a start's answer.",
            schema = @Schema(type = SchemaType.STRING, example = "401234567"))
    @APIResponse(responseCode = "200", description = "The request.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationRunRequest.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: a user who can read the simulation's results but is neither its owner nor an administrator, "
            + "or a login linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such request of this simulation, or not one the caller can see.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public SimulationRunRequest getSimulationRunRequest(@PathParam("simulationId") String simulationId,
                                                        @PathParam("requestId") String requestId)
            throws DataAccessException, SQLException {
        User caller = callers.requireLinkedUser(securityIdentity);
        return service.getRunRequest(caller, simulationId, requestId);
    }
}
