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

import java.util.Arrays;
import java.util.Map;

import static org.vcell.restq.v0.V0DatabaseService.*;

/**
 * vcell-api's {@code /simstatus} route, ported at the same URL with the same JSON and page (#2658): the statuses of the
 * caller's own simulations, from the database. Anonymous callers get an empty list, as from vcell-api. Not in the
 * OpenAPI document. See {@link V0BioModelResource} for what differs from vcell-api.
 *
 * <p>Its class path is the whole route, not {@code /api/v0}: RESTEasy Reactive matches the class path first, and a
 * class at bare {@code /api/v0} would take {@code /api/v0} and {@code /api/v0/swversion} from their resource.
 */
@Path("/api/v0/simstatus")
@PermitAll
public class V0SimulationStatusResource {

	/** vcell-api's {@code SimulationStatusServerResource.PARAM_STATUS_NEVERRAN}: shown on the page, not a filter. */
	static final String PARAM_STATUS_NEVERRAN = "neverran";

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
	public Response simulationStatuses(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		V0Query query = new V0Query(uriInfo.getQueryParameters());
		SimulationStatusRepresentation[] simStatuses;
		try {
			simStatuses = service.querySimulationStatuses(query, vcellUser);
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve active jobs from VCell Database : " + e.getMessage(), e);
		}
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(simStatuses);
		}
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		putStatusQuery(dataModel, query);
		dataModel.put("simStatuses", Arrays.asList(simStatuses));
		dataModel.put("jsonResponse", V0Pages.jsonResponse(simStatuses));
		return pages.page("simulationStatus.ftl", dataModel);
	}

	/** The status page's echo of its query, as vcell-api's {@code SimulationStatusServerResource.get_html} built it. */
	static void putStatusQuery(Map<String, Object> dataModel, V0Query query) {
		dataModel.put("userId", null);   // vcell-api's getAttribute("user"): no route has that variable
		dataModel.put("simId", query.value(PARAM_SIM_ID));
		dataModel.put("hasData", query.value(PARAM_HAS_DATA));
		dataModel.put("neverran", query.booleanValue(PARAM_STATUS_NEVERRAN, false));
		dataModel.put("active", query.booleanValue(PARAM_STATUS_ACTIVE, false));
		dataModel.put("completed", query.booleanValue(PARAM_STATUS_COMPLETED, false));
		dataModel.put("failed", query.booleanValue(PARAM_STATUS_FAILED, false));
		dataModel.put("stopped", query.booleanValue(PARAM_STATUS_STOPPED, false));
		V0SimulationTasksResource.putTimes(dataModel, query);
		V0Pages.putRows(dataModel, query);
	}
}
