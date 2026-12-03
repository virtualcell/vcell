package org.vcell.restq.v2.documents;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.documents.CurationStatusService.DocumentType;
import org.vcell.util.DataAccessException;

/**
 * {@code GET} and {@code PUT /api/v2/mathmodels/{mathModelId}/curation-status} (docs/api-v2-database-families-design.md
 * §2.1 #11, #12): a MathModel version's curation state, read and replaced as a state, not an action (P4-7). Replaces
 * RPC {@code curate} (B2) with {@code ARCHIVE}; there is no owner-publish here (Q-2). The rules and the work are in
 * {@link CurationStatusService}; the access-matrix test is {@code CurationStatusResourceTest}.
 */
@Path(ApiV2.PATH + "/mathmodels/{mathModelId}/curation-status")
@Tag(name = ApiV2.TAG_MATHMODELS, description = "MathModels: saved math model documents, their curation state and settings.")
public class MathModelCurationStatusResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    CurationStatusService curationStatusService;

    @GET
    @PermitAll
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    // optional sign-in (security: [{openId: []}, {}]): generated clients send a token when they have one, so an owner
    // reads their own private version, and anonymous callers are still allowed
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getMathModelCurationStatus", summary = "Get a MathModel's curation state",
            description = "Returns the curation state of this MathModel version: 'current', 'archived' or 'published'. "
                    + "Readable by whoever can read the version: its owner, administrators, members of the group it is "
                    + "shared with, and anyone, without signing in, when it is public. A login with no linked VCell "
                    + "account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does "
                    + "not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).")
    @Parameter(name = "mathModelId", description = "The MathModel version.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @APIResponse(responseCode = "200", description = "The version's curation state.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CurationStatus.class)))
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
    public CurationStatus getMathModelCurationStatus(@PathParam("mathModelId") String mathModelId) throws DataAccessException {
        return curationStatusService.get(callers.optionalLinkedUser(securityIdentity), DocumentType.MATHMODEL, mathModelId);
    }

    @PUT
    @Authenticated
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "replaceMathModelCurationStatus", summary = "Set a MathModel's curation state",
            description = "Sets the curation state of this MathModel version. The owner may move it from 'current' to "
                    + "'archived', which cannot be undone: an archived version is frozen and cannot be deleted. Sending "
                    + "the state the version already has changes nothing and answers 200. Any other change is refused "
                    + "with 409 (curation-transition): a step back, and 'published' from any state, because a curator "
                    + "publishes a version through the publication workflow (/api/v1/publications), after its owner "
                    + "has shared it with everyone and archived it. Only the owner may call this: a caller who can "
                    + "read the version but does not own it, administrators included, gets 403 (forbidden); one who "
                    + "cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: "
                    + "anonymous callers get 401 (not-authenticated), a login with no linked account 403 "
                    + "(account-not-linked).")
    @Parameter(name = "mathModelId", description = "The MathModel version.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = CurationStatus.class)))
    @APIResponse(responseCode = "200", description = "The version's curation state, now stored.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CurationStatus.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed (errors[] code invalid-id for the MathModel id; "
            + "required or invalid-value for the state) or bad-request (unreadable body).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: the caller can read the MathModel but does not own it, "
            + "or the login is linked to more than one VCell account; or account-not-linked: the login has no linked "
            + "VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such MathModel, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "409", description = "Problem curation-transition: a step back, or 'published'; the detail "
            + "names the allowed step.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the request body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public CurationStatus replaceMathModelCurationStatus(@PathParam("mathModelId") String mathModelId, CurationStatus curationStatus)
            throws DataAccessException {
        return curationStatusService.replace(callers.requireLinkedUser(securityIdentity), DocumentType.MATHMODEL, mathModelId, curationStatus);
    }
}
