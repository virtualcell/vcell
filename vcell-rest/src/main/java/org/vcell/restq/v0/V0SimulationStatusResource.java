package org.vcell.restq.v0;

import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.restq.v0.rep.SimulationStatusRepresentation;
import org.vcell.util.PermissionException;
import org.vcell.util.document.User;

/**
 * vcell-api's {@code /simstatus} route, ported at the same URL with the same JSON (#2658): the statuses of the caller's
 * own simulations, from the database. Anonymous callers get an empty list, as from vcell-api. Not in the OpenAPI
 * document. See {@link V0BioModelResource} for what differs from vcell-api.
 *
 * <p>Its class path is the whole route, not {@code /api/v0}: RESTEasy Reactive matches the class path first, and a
 * class at bare {@code /api/v0} would take {@code /api/v0} and {@code /api/v0/swversion} from their resource.
 */
@Path("/api/v0/simstatus")
@PermitAll
public class V0SimulationStatusResource {

	@Inject
	V0Callers callers;

	@Inject
	V0DatabaseService service;

	@Context
	UriInfo uriInfo;

	@GET
	@Operation(hidden = true)
	public Response simulationStatuses(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		SimulationStatusRepresentation[] simStatuses;
		try {
			simStatuses = service.querySimulationStatuses(new V0Query(uriInfo.getQueryParameters()), vcellUser);
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve active jobs from VCell Database : " + e.getMessage(), e);
		}
		return V0Responses.json(simStatuses);
	}
}
