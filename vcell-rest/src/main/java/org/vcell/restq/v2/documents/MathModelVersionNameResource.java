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
import org.vcell.api.dto.documents.VersionName;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.documents.CurationStatusService.DocumentType;
import org.vcell.util.DataAccessException;

/**
 * {@code GET} and {@code PUT /api/v2/mathmodels/{mathModelId}/version-name} (docs/api-v2-database-families-design.md
 * §2.10, #24, #25): a MathModel version's name, read and replaced as a state. Naming a version makes it an Official
 * version; removing the name makes it a Backup version, unless it was saved before VCell 8.4. The rules and the work
 * are in {@link VersionNameService}; the access-matrix test is {@code VersionNameResourceTest}.
 */
@Path(ApiV2.PATH + "/mathmodels/{mathModelId}/version-name")
@Tag(name = ApiV2.TAG_MATHMODELS, description = "MathModels: saved math model documents, their curation state and settings.")
public class MathModelVersionNameResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    VersionNameService versionNameService;

    @GET
    @PermitAll
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    // optional sign-in (security: [{openId: []}, {}]): generated clients send a token when they have one, so an owner
    // reads their own private version, and anonymous callers are still allowed
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getMathModelVersionName", summary = "Get a MathModel version's name",
            description = "Returns the name of this MathModel version. A version with a name is an Official version, one "
                    + "its owner chose to keep. One without has no 'name' in the response: it is a Backup version, "
                    + "saved along the way, or was saved before versions could have names (before VCell 8.4) and "
                    + "counts as Official too. Readable by whoever can read the version: its owner, administrators, members of "
                    + "the group it is shared with, and anyone, without signing in, when it is public. A login with no "
                    + "linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a "
                    + "MathModel that does not exist. A token that is sent but invalid or expired gets 401 "
                    + "(not-authenticated).")
    @Parameter(name = "mathModelId", description = "The MathModel version.",
            schema = @Schema(type = SchemaType.STRING, example = "201234567"))
    @APIResponse(responseCode = "200", description = "The version's name; no 'name' when it has none.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = VersionName.class)))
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
    public VersionName getMathModelVersionName(@PathParam("mathModelId") String mathModelId) throws DataAccessException {
        return this.versionNameService.get(this.callers.optionalLinkedUser(this.securityIdentity), DocumentType.MATHMODEL, mathModelId);
    }

    @PUT
    @Authenticated
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "replaceMathModelVersionName", summary = "Name, rename or unname a MathModel version",
            description = "Sets the name of this MathModel version, or removes it when the request has no 'name', "
                    + "making it a Backup version (one saved before VCell 8.4 counts as Official even without a name). "
                    + "Only the name changes: the version's content and id stay "
                    + "as they are, so this is not a save. Sending the name the version already has changes nothing "
                    + "and answers 200. A name is 1 to 255 characters (UTF-16 code units), not blank, with no control "
                    + "characters; it is stored as sent. An archived or published version, and one saved before 2005, "
                    + "cannot change its name: 409 (version-name-locked). Only the owner may call this: a caller who "
                    + "can read the version but does not own it, administrators included, gets 403 (forbidden); one "
                    + "who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: "
                    + "anonymous callers get 401 (not-authenticated), a login with no linked account 403 "
                    + "(account-not-linked).")
    @Parameter(name = "mathModelId", description = "The MathModel version.",
            schema = @Schema(type = SchemaType.STRING, example = "201234567"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = VersionName.class)))
    @APIResponse(responseCode = "200", description = "The version's name, now stored; no 'name' when it has none.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = VersionName.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed (errors[] code invalid-id for the MathModel id; "
            + "too-long or invalid-value for the name, required for no body at all) or bad-request (unreadable body).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: the caller can read the MathModel but does not own it, "
            + "or the login is linked to more than one VCell account; or account-not-linked: the login has no linked "
            + "VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such MathModel, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "409", description = "Problem version-name-locked: the version is archived or published, or "
            + "was saved before 2005; the detail says which.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the request body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public VersionName replaceMathModelVersionName(@PathParam("mathModelId") String mathModelId, VersionName versionName)
            throws DataAccessException {
        return this.versionNameService.replace(this.callers.requireLinkedUser(this.securityIdentity), DocumentType.MATHMODEL, mathModelId, versionName);
    }
}
