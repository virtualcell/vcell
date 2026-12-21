package org.vcell.restq.v0;

import cbit.vcell.server.SimpleJobStatus;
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
import org.vcell.restq.v0.rep.SimulationTaskRepresentation;
import org.vcell.util.PermissionException;
import org.vcell.util.document.User;

/**
 * vcell-api's {@code /simstatus} and {@code /simtask} routes, ported at the same URLs with the same JSON (#2658): the
 * caller's own simulations and jobs, from the database. Anonymous callers get an empty list, as from vcell-api. Not in
 * the OpenAPI document. See {@link V0BioModelResource} for what differs from vcell-api.
 */
@Path("/api/v0")
@PermitAll
public class V0SimulationJobsResource {

	@Inject
	V0Callers callers;

	@Inject
	V0DatabaseService service;

	@Context
	UriInfo uriInfo;

	@GET
	@Path("simstatus")
	@Operation(hidden = true)
	public Response simulationStatuses(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			return V0Responses.json(service.querySimulationStatuses(new V0Query(uriInfo.getQueryParameters()), vcellUser));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve active jobs from VCell Database : " + e.getMessage(), e);
		}
	}

	@GET
	@Path("simtask")
	@Operation(hidden = true)
	public Response simulationTasks(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			SimpleJobStatus[] jobs = service.querySimulationTasks(new V0Query(uriInfo.getQueryParameters()), vcellUser);
			SimulationTaskRepresentation[] tasks = new SimulationTaskRepresentation[jobs.length];
			for (int i = 0; i < jobs.length; i++) {
				tasks[i] = new SimulationTaskRepresentation(jobs[i]);
			}
			return V0Responses.json(tasks);
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve active jobs from VCell Database : " + e.getMessage(), e);
		}
	}

	/**
	 * vcell-api never implemented one task: it refused an anonymous caller ({@code prohibitInvalidCredentials}) and
	 * answered a signed-in one with no content. Kept as it was.
	 */
	@GET
	@Path("simtask/{simtaskid}")
	@Operation(hidden = true)
	public Response simulationTask(@PathParam("simtaskid") String simTaskId) {
		if (callers.caller() == null) {
			throw V0Error.unauthorized("Unauthorized (401) - access_token invalid");
		}
		return Response.noContent().build();
	}
}
