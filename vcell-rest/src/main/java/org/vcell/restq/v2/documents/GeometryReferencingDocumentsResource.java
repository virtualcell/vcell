package org.vcell.restq.v2.documents;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;

/**
 * {@code GET /api/v2/geometries/{geometryId}/referencing-documents} (docs/api-v2-database-families-design.md §2.1
 * #13): the saved document versions that use a geometry, newest first, paged. Replaces RPC {@code findReferences}
 * (B6) for a geometry, the desktop's "find models using this geometry". The rules and the work are in
 * {@link ReferencingDocumentsService}; the tests are {@code ReferencingDocumentsResourceTest}.
 */
@Path(ApiV2.PATH + "/geometries/{geometryId}/referencing-documents")
@Tag(name = ApiV2.TAG_GEOMETRIES, description = "Geometries: saved geometries and the documents that use them.")
public class GeometryReferencingDocumentsResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    ReferencingDocumentsService referencingDocumentsService;

    @GET
    @Authenticated
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listGeometryReferencingDocuments", summary = "List documents that use a geometry",
            description = "Returns the saved BioModel and MathModel versions that use this geometry, newest first: one "
                    + "item per BioModel application whose geometry it is, and one per MathModel whose math uses it. "
                    + "Geometries saved as later versions branched from this one count as this geometry, as they do in "
                    + "the desktop. Versions the caller cannot read are left out. The geometry's owner and "
                    + "administrators also get 'unreadableCount', how many were left out on this page, and "
                    + "'hasUnlinkedReferences', true when no saved version uses the geometry but stored rows left by "
                    + "earlier edits still refer to it, which keep it from being deleted until the daily cleanup; "
                    + "both are null for anyone else. Paged: pass 'nextCursor' back as 'cursor' until it is null. Each request examines a bounded "
                    + "number of rows, so a page can hold fewer items than 'limit', even none, and still have a "
                    + "'nextCursor'. Cursors are opaque and integrity-protected; one that was not issued for "
                    + "this list is refused with 400 (invalid-cursor). Callable by whoever can read "
                    + "the geometry (its owner, members of the group it is shared with, anyone when it is public or "
                    + "used by a document they can read, administrators); anyone else gets 404 (not-found), as for a "
                    + "geometry that does not exist. Requires a signed-in user with a linked VCell account: anonymous "
                    + "callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @Parameter(name = "geometryId", description = "The geometry.",
            schema = @Schema(type = SchemaType.STRING, example = "201234570"))
    @APIResponse(responseCode = "200", description = "One page of the versions that use the geometry.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ReferencingDocumentPage.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming each invalid "
            + "parameter: 'geometryId' (invalid-id), 'cursor' (invalid-cursor: not a cursor from this endpoint), "
            + "'limit' (invalid-value, out-of-range).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such geometry, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public ReferencingDocumentPage listGeometryReferencingDocuments(
            @PathParam("geometryId") String geometryId,
            @Parameter(description = "At most this many items, from 1 to 500; default 100. A page can hold fewer, even "
                    + "none, and still have a nextCursor: page until nextCursor is null.",
                    schema = @Schema(type = SchemaType.INTEGER, format = "int32", minimum = "1", maximum = "500",
                            defaultValue = "100"))
            @QueryParam("limit") String limit,
            @Parameter(description = "The page to read: 'nextCursor' of the previous page, exactly as received. "
                    + "Omit it for the first page.",
                    schema = @Schema(type = SchemaType.STRING, example = "q3v9WkS0bX2pV7cN1eRj8fT4yH6mL0aZ5uQ2iO9gD3sKwE7rY1tB4nC8xM6hJ2vF0lP5zA9"))
            @QueryParam("cursor") String cursor) throws DataAccessException {
        return referencingDocumentsService.forGeometry(callers.requireLinkedUser(securityIdentity), geometryId, limit, cursor);
    }
}
