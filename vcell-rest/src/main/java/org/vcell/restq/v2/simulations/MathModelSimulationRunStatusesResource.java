package org.vcell.restq.v2.simulations;

import java.sql.SQLException;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;

/**
 * {@code GET /api/v2/mathmodels/{mathModelId}/simulation-run-statuses} (docs/api-v2-run-control-design.md §2.1 #6): the run
 * status of every simulation one MathModel version links, an aggregate view beside {@code getSimulationRunStatus} (style
 * §1.3), built for the desktop, which reads the status of every simulation of a document when it opens one (RPC S3
 * batch). The work is in {@link SimulationRunStatusService}.
 *
 * <p>Access (design §2.4 row 6; the access-matrix test is {@code SimulationRunStatusResourceTest}): whoever can read
 * the MathModel version ({@code AccessPolicy.canReadMathModel}): its owner, administrators, members of the group it is
 * shared with, and anyone, anonymous included, when it is public. Reading the document grants reach to every
 * simulation it links (style §10.4), so the simulations are not checked one by one. Anyone else gets 404, as for a
 * document that does not exist. A login with no linked VCell account is anonymous here.
 */
@Path(ApiV2.PATH + "/mathmodels/{mathModelId}/simulation-run-statuses")
@Tag(name = ApiV2.TAG_SIMULATIONS, description = "Simulations: start and stop runs, follow them, and list their jobs.")
@PermitAll
public class MathModelSimulationRunStatusesResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationRunStatusService statusService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    // optional sign-in (security: [{openId: []}, {}]): generated clients send a token when they have one, so an owner
    // reads their own private simulation, and anonymous callers are still allowed
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "listMathModelSimulationRunStatuses", summary = "List the run status of a MathModel's simulations",
            description = "Returns the run status of every simulation this MathModel version links, one entry per "
                    + "simulation, in the shape getSimulationRunStatus returns for one (the latest run, or "
                    + "'never-ran'); an empty list when it links none. Compute host and batch job id are filled only "
                    + "for a simulation's owner and administrators. Readable by whoever can read the MathModel version: "
                    + "its owner, administrators, members of the group it is shared with, and anyone, without signing "
                    + "in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else "
                    + "gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or "
                    + "expired gets 401 (not-authenticated).")
    @Parameter(name = "mathModelId", description = "The MathModel version.",
            schema = @Schema(type = SchemaType.STRING, example = "211234567"))
    @APIResponse(responseCode = "200", description = "The run status of each simulation the MathModel version links.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SimulationRunStatuses.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more than one "
            + "VCell account. (A login with no linked account reads as anonymous.)",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such MathModel, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public SimulationRunStatuses listMathModelSimulationRunStatuses(@PathParam("mathModelId") String mathModelId)
            throws DataAccessException, SQLException {
        return statusService.listMathModelRunStatuses(callers.optionalLinkedUser(securityIdentity), mathModelId);
    }
}
