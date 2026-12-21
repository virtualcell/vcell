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

import java.util.Arrays;
import java.util.Map;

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

	@Inject
	V0Pages pages;

	@Context
	UriInfo uriInfo;

	@GET
	@Operation(hidden = true)
	public Response list(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		V0Query query = new V0Query(uriInfo.getQueryParameters());
		PublicationRepresentation[] publications;
		try {
			PublicationRep[] reps = service.queryPublications(query, vcellUser);
			publications = new PublicationRepresentation[reps.length];
			for (int i = 0; i < reps.length; i++) {
				publications[i] = new PublicationRepresentation(reps[i]);
			}
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve biomodels from VCell Database : " + e.getMessage(), e);
		}
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(publications);
		}
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		dataModel.put("pubId", query.value(V0DatabaseService.PARAM_PUB_ID));
		dataModel.put("orderBy", query.value(V0DatabaseService.PARAM_ORDERBY));
		dataModel.put("publications", Arrays.asList(publications));
		dataModel.put("jsonResponse", V0Pages.jsonResponse(publications));
		return pages.page("publications.ftl", dataModel);
	}

	@GET
	@Path("{publicationid}")
	@Operation(hidden = true)
	public Response get(@PathParam("publicationid") String publicationId, @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		PublicationRepresentation publication;
		try {
			publication = new PublicationRepresentation(service.getPublicationRep(new KeyValue(publicationId), vcellUser));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("publication not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(publication);
		}
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		dataModel.put("pubId", uriInfo.getQueryParameters().getFirst("publicationid"));   // as vcell-api: a query value, usually absent
		dataModel.put("publication", publication);
		dataModel.put("jsonResponse", V0Pages.jsonResponse(publication));
		return pages.page("publication.ftl", dataModel);
	}
}
