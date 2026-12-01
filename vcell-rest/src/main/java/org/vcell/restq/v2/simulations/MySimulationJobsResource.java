package org.vcell.restq.v2.simulations;

import java.util.List;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.Explode;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterStyle;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.mapping.simulations.SimulationJobQueryMapper;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

import static org.vcell.restq.v2.simulations.SimulationJobQueryDocs.*;

/**
 * {@code GET /api/v2/users/me/simulation-jobs}: the signed-in user's own simulation jobs, a page at a time
 * (docs/api-v2-run-control-design.md §2.1 #7, §2.6). Replaces the RPC method {@code getSimpleJobStatus} (S4) and v0's
 * {@code /simtask} and {@code /simstatus}, whose handlers stay for older clients.
 *
 * <p>Access (design §2.4 row 7; the access-matrix test is {@code MySimulationJobsResourceTest}): a signed-in caller
 * with a linked VCell account sees the jobs of simulations they own, and no others. There is no user parameter, so no
 * caller can name another user; an administrator also sees only their own jobs here (the administrators' query is
 * {@code GET /api/v2/admin/simulation-jobs}). Anonymous callers get 401 {@code not-authenticated}, a login with no
 * linked VCell account 403 {@code account-not-linked}. The owner filter is the caller's key from the database.
 *
 * <p>The caller is resolved before the parameters are checked, so an anonymous request with bad parameters is 401.
 */
@Path(ApiV2.PATH + "/users/me/simulation-jobs")
@Tag(name = ApiV2.TAG_SIMULATIONS, description = "Simulations: start and stop runs, follow them, and list their jobs.")
@Authenticated
public class MySimulationJobsResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationJobsService simulationJobsService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listMySimulationJobs", summary = "List your simulation jobs",
            description = "Returns the signed-in user's simulation jobs: one item per job (one point of a parameter "
                    + "scan of one run), with its simulation and the latest document that links it." + PAGING
                    + " Requires a signed-in user with a linked VCell account, and returns only jobs of simulations that "
                    + "user owns; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a "
                    + "login with no linked VCell account gets 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "One page of the user's jobs, newest first.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationJobPage.class)))
    @APIResponse(responseCode = "400", description = VALIDATION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public SimulationJobPage listMySimulationJobs(
            @Parameter(description = STATE, style = ParameterStyle.FORM, explode = Explode.TRUE,
                    schema = @Schema(type = SchemaType.ARRAY, implementation = JobState.class))
            @QueryParam("state") List<String> state,
            @Parameter(description = SUBMITTED_FROM, schema = @Schema(type = SchemaType.STRING, format = "date-time"))
            @QueryParam("submittedFrom") String submittedFrom,
            @Parameter(description = SUBMITTED_TO, schema = @Schema(type = SchemaType.STRING, format = "date-time"))
            @QueryParam("submittedTo") String submittedTo,
            @Parameter(description = SIMULATION_ID)
            @QueryParam("simulationId") String simulationId,
            @Parameter(description = HAS_DATA, schema = @Schema(type = SchemaType.BOOLEAN))
            @QueryParam("hasData") String hasData,
            @Parameter(description = LIMIT, schema = @Schema(type = SchemaType.INTEGER, format = "int32",
                    minimum = "1", maximum = "500", defaultValue = "100"))
            @QueryParam("limit") String limit,
            @Parameter(description = CURSOR)
            @QueryParam("cursor") String cursor) throws DataAccessException {
        User caller = callers.requireLinkedUser(securityIdentity);
        SimulationJobQueryMapper.Parameters parameters = new SimulationJobQueryMapper.Parameters(
                state, submittedFrom, submittedTo, simulationId, hasData, null, null, null, null, limit, cursor);
        List<FieldError> errors = SimulationJobQueryMapper.validate(parameters);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some query parameters are not valid.", errors);
        }
        return SimulationJobQueryMapper.toDto(
                simulationJobsService.query(SimulationJobQueryMapper.toDomain(parameters, caller.getID())), false);
    }
}
