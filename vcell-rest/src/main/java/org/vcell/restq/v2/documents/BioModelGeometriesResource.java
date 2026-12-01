package org.vcell.restq.v2.documents;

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
import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;

/**
 * {@code GET /api/v2/biomodels/{bioModelId}/geometries} (docs/api-v2-database-families-design.md §2.1 #15): the
 * spatial geometry of each application of a BioModel version. Replaces the testing framework's
 * {@code ModelGeometryOP} (B5), which the desktop's geometry picker uses. The rules and the work are in
 * {@link DocumentGeometriesService}; the tests are {@code DocumentGeometriesResourceTest}.
 */
@Path(ApiV2.PATH + "/biomodels/{bioModelId}/geometries")
@Tag(name = ApiV2.TAG_BIOMODELS, description = "BioModels: saved biological model documents, their curation state and settings.")
public class BioModelGeometriesResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    DocumentGeometriesService documentGeometriesService;

    @GET
    @PermitAll
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    // optional sign-in (security: [{openId: []}, {}]), as getBioModelCurationStatus
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "listBioModelGeometries", summary = "List a BioModel's geometries",
            description = "Returns the spatial geometry of each application of this BioModel version, in the "
                    + "document's order: the application's name, the geometry's id and name, and its dimension (1 to "
                    + "3). Applications without a spatial geometry are not listed, so a BioModel with none gives an "
                    + "empty list. Readable by whoever can read the version: its owner, administrators, members of "
                    + "the group it is shared with, and anyone, without signing in, when it is public. A login with no "
                    + "linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a "
                    + "BioModel that does not exist. A token that is sent but invalid or expired gets 401 "
                    + "(not-authenticated).")
    @Parameter(name = "bioModelId", description = "The BioModel version.",
            schema = @Schema(type = SchemaType.STRING, example = "201234567"))
    @APIResponse(responseCode = "200", description = "The version's spatial geometries.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = DocumentGeometries.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more than one "
            + "VCell account. (A login with no linked account reads as anonymous.)",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such BioModel, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public DocumentGeometries listBioModelGeometries(@PathParam("bioModelId") String bioModelId) throws DataAccessException {
        return documentGeometriesService.forBioModel(callers.optionalLinkedUser(securityIdentity), bioModelId);
    }
}
