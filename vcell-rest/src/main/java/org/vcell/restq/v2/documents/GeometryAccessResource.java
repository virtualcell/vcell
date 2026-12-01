package org.vcell.restq.v2.documents;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.headers.Header;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.documents.DocumentAccessService.DocumentType;
import org.vcell.util.DataAccessException;

/**
 * {@code GET} and {@code PUT /api/v2/geometries/{geometryId}/access} (docs/api-v2-database-families-design.md §2.1 #5,
 * #6): who may read a geometry, read and replaced as one setting (P4-1). Replaces RPC {@code groupAddUser},
 * {@code groupRemoveUser}, {@code groupSetPrivate} and {@code groupSetPublic} (B19-B22). The rules and the work are in
 * {@link DocumentAccessService}; the access-matrix test is {@code DocumentAccessResourceTest}.
 */
@Path(ApiV2.PATH + "/geometries/{geometryId}/access")
@Tag(name = ApiV2.TAG_GEOMETRIES, description = "Geometries: saved geometries and the documents that use them.")
public class GeometryAccessResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    DocumentAccessService documentAccessService;

    @GET
    @PermitAll
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    // optional sign-in (security: [{openId: []}, {}]): generated clients send a token when they have one, so an owner
    // reads their own private version, and anonymous callers are still allowed
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getGeometryAccess", summary = "Get who may read a geometry",
            description = "Returns who may read this geometry: only its owner ('private'), everyone ('public'), "
                    + "or its owner and the users it is shared with ('shared'). The owner and administrators also get "
                    + "the users, in 'sharedWith'; any other reader gets the visibility only ('sharedWith' absent). "
                    + "The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers "
                    + "other than the owner and administrators get an ETag made from what they are shown, which does not "
                    + "change when only the users the version is shared with change. "
                    + "Readable by whoever can read the version: its owner, administrators, members of the group it is "
                    + "shared with, anyone, without signing in, when it is public, "
                    + "and anyone who can read a BioModel or MathModel version that uses it. A login with no linked VCell "
                    + "account is treated as anonymous. Anyone else gets 404 (not-found), as for a geometry that does "
                    + "not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).")
    @Parameter(name = "geometryId", description = "The geometry.",
            schema = @Schema(type = SchemaType.STRING, example = "401234567"))
    @APIResponse(responseCode = "200", description = "The version's access setting.",
            headers = @Header(name = "ETag", description = "Identifies the version of the content returned (see the operation).",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = DocumentAccess.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the geometry id is not a number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more than one "
            + "VCell account. (A login with no linked account reads as anonymous.)",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such geometry, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<DocumentAccess> getGeometryAccess(@PathParam("geometryId") String geometryId) throws DataAccessException {
        return documentAccessService.get(callers.optionalLinkedUser(securityIdentity), DocumentType.GEOMETRY, geometryId);
    }

    @PUT
    @Authenticated
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "replaceGeometryAccess", summary = "Set who may read a geometry",
            description = "Replaces who may read this geometry with the setting sent: 'private', 'public', or "
                    + "'shared' with the users listed by user name in 'sharedWith' (1 to 100; more is 413, "
                    + "request-too-large). The whole setting is applied at once, or nothing is: a user name with no "
                    + "VCell account, the owner, a user listed twice or a 'userId' that is not the named user's id "
                    + "refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, "
                    + "duplicate-user, user-id-mismatch). Only this version changes; other versions of the document "
                    + "keep their own setting. A published version stays public: changing it is refused with 409 "
                    + "(document-published). Send the ETag of the setting you read in If-Match: if the setting changed "
                    + "since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the "
                    + "setting the version already has changes nothing and answers 200. Only the owner may call this: "
                    + "a caller who can read the version but does not own it, administrators included, gets 403 "
                    + "(forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a "
                    + "linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked "
                    + "account 403 (account-not-linked).")
    @Parameter(name = "geometryId", description = "The geometry.",
            schema = @Schema(type = SchemaType.STRING, example = "401234567"))
    @Parameter(name = "If-Match", in = ParameterIn.HEADER, required = false,
            description = "The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.",
            schema = @Schema(type = SchemaType.STRING))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = DocumentAccess.class)))
    @APIResponse(responseCode = "200", description = "The version's access setting, now stored.",
            headers = @Header(name = "ETag", description = "Identifies the version of the content returned (see the operation).",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = DocumentAccess.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed (errors[] code invalid-id for the geometry id; "
            + "required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, "
            + "owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: the caller can read the geometry but does not own it, "
            + "or the login is linked to more than one VCell account; or account-not-linked: the login has no linked "
            + "VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such geometry, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "409", description = "Problem document-published: the version is published, and stays public.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "412", description = "Problem precondition-failed: the access setting changed since it was read "
            + "(If-Match), or while it was being replaced.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem request-too-large: more than 100 users in 'sharedWith'.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the request body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: another request held the version for longer "
            + "than the server waits; nothing was changed. Retry after the Retry-After delay.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<DocumentAccess> replaceGeometryAccess(@PathParam("geometryId") String geometryId,
                                                              @HeaderParam("If-Match") String ifMatch,
                                                              DocumentAccess documentAccess) throws DataAccessException {
        return documentAccessService.replace(callers.requireLinkedUser(securityIdentity), DocumentType.GEOMETRY, geometryId,
                ifMatch, documentAccess);
    }
}
