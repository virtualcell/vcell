package org.vcell.restq.v2.admin;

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
import org.vcell.restq.v2.simulations.SimulationJobsService;
import org.vcell.util.DataAccessException;

import static org.vcell.restq.v2.simulations.SimulationJobQueryDocs.*;

/**
 * {@code GET /api/v2/admin/simulation-jobs}: every user's simulation jobs, for VCell administrators
 * (docs/api-v2-run-control-design.md §2.1 #8, §2.6). Replaces v0's {@code /admin/jobs}, whose handler stays until
 * telemetry retires v0; vcell-admin's {@code showjobs} moves onto it later (design §7 step 9).
 *
 * <p>Access (design §2.4 row 8; the access-matrix test is {@code AdminSimulationJobsResourceTest}): administrators
 * only, as listed ({@code admins}) in the database's special users, through {@link Callers#requireAdmin}
 * and the single admin check {@code AccessPolicy.isAdmin} (cached per user for 60 s).
 * A role or claim in the token is never consulted. Anonymous callers get 401 {@code not-authenticated}, a login with no
 * linked VCell account 403 {@code account-not-linked}, any other user 403 {@code forbidden}. Items carry the
 * simulation owner's name ({@code ownerName}), which the own-jobs query leaves out.
 */
@Path(ApiV2.PATH + "/admin/simulation-jobs")
@Tag(name = ApiV2.TAG_ADMIN, description = "Operations for VCell administrators only.")
@Authenticated
public class AdminSimulationJobsResource {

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
    @Operation(operationId = "listSimulationJobs", summary = "List all users' simulation jobs",
            description = "Returns the simulation jobs of every user, for administrators: one item per job, with its "
                    + "simulation, the latest document that links it and the owner's user name." + PAGING
                    + " Administrators may also filter by owner (userId), site, compute host and task id. Requires a "
                    + "VCell administrator, as recorded in VCell's database (not a role in the token). Anonymous callers "
                    + "get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); "
                    + "any other user gets 403 (forbidden).")
    @APIResponse(responseCode = "200", description = "One page of jobs, newest first.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationJobPage.class)))
    @APIResponse(responseCode = "400", description = VALIDATION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked (the login has no linked VCell account) "
            + "or forbidden (the user is not a VCell administrator, or the login is linked to more than one VCell account).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public SimulationJobPage listSimulationJobs(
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
            @Parameter(description = "Only jobs of simulations this user owns: the user's VCell id (key).")
            @QueryParam("userId") String userId,
            @Parameter(description = "Only jobs of this VCell site, ignoring case.", example = "REL",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 100))
            @QueryParam("site") String site,
            @Parameter(description = "Only jobs that ran on this compute host, ignoring case.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 100))
            @QueryParam("computeHost") String computeHost,
            @Parameter(description = "Only jobs with this task id.")
            @QueryParam("taskId") String taskId,
            @Parameter(description = LIMIT, schema = @Schema(type = SchemaType.INTEGER, format = "int32",
                    minimum = "1", maximum = "500", defaultValue = "100"))
            @QueryParam("limit") String limit,
            @Parameter(description = CURSOR)
            @QueryParam("cursor") String cursor) throws DataAccessException {
        callers.requireAdmin(securityIdentity);
        SimulationJobQueryMapper.Parameters parameters = new SimulationJobQueryMapper.Parameters(
                state, submittedFrom, submittedTo, simulationId, hasData, userId, site, computeHost, taskId, limit, cursor);
        List<FieldError> errors = SimulationJobQueryMapper.validate(parameters);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some query parameters are not valid.", errors);
        }
        return SimulationJobQueryMapper.toDto(simulationJobsService.query(SimulationJobQueryMapper.toDomain(parameters, null)), true);
    }
}
