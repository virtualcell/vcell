package org.vcell.restq.v0;

import cbit.vcell.modeldb.PublicationRep;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.restq.v0.rep.PublicationRepresentation;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * vcell-api's publication routes, ported at the same URLs with the same JSON (#2658). Reads only: vcell-api's
 * {@code POST /publication/{id}} edit form is not ported (the webapp edits publications through {@code /api/v1}).
 * Not in the OpenAPI document. See {@link V0BioModelResource} for what differs from vcell-api.
 */
@Path("/api/v0/publication")
@PermitAll
public class V0PublicationResource {

	@Inject
	V0Callers callers;

	@Inject
	V0DatabaseService service;

	@Context
	UriInfo uriInfo;

	@GET
	@Operation(hidden = true)
	public Response list(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			PublicationRep[] reps = service.queryPublications(new V0Query(uriInfo.getQueryParameters()), vcellUser);
			PublicationRepresentation[] publications = new PublicationRepresentation[reps.length];
			for (int i = 0; i < reps.length; i++) {
				publications[i] = new PublicationRepresentation(reps[i]);
			}
			return V0Responses.json(publications);
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve biomodels from VCell Database : " + e.getMessage(), e);
		}
	}

	@GET
	@Path("{publicationid}")
	@Operation(hidden = true)
	public Response get(@PathParam("publicationid") String publicationId, @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			return V0Responses.json(new PublicationRepresentation(service.getPublicationRep(new KeyValue(publicationId), vcellUser)));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("publication not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}
}
