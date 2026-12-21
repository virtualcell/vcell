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
import org.vcell.restq.v0.rep.SimulationStatusRepresentation;
import org.vcell.restq.v0.rep.SimulationTaskRepresentation;
import org.vcell.util.PermissionException;
import org.vcell.util.document.User;

import java.util.Arrays;
import java.util.Map;

import static org.vcell.restq.v0.V0DatabaseService.*;

/**
 * vcell-api's {@code /simstatus} and {@code /simtask} routes, ported at the same URLs with the same JSON and pages
 * (#2658): the caller's own simulations and jobs, from the database. Anonymous callers get an empty list, as from
 * vcell-api. Not in the OpenAPI document. See {@link V0BioModelResource} for what differs from vcell-api.
 */
@Path("/api/v0")
@PermitAll
public class V0SimulationJobsResource {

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
	@Path("simstatus")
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
		putTimes(dataModel, query);
		V0Pages.putRows(dataModel, query);
	}

	@GET
	@Path("simtask")
	@Operation(hidden = true)
	public Response simulationTasks(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		V0Query query = new V0Query(uriInfo.getQueryParameters());
		SimulationTaskRepresentation[] tasks;
		try {
			SimpleJobStatus[] jobs = service.querySimulationTasks(query, vcellUser);
			tasks = new SimulationTaskRepresentation[jobs.length];
			for (int i = 0; i < jobs.length; i++) {
				tasks[i] = new SimulationTaskRepresentation(jobs[i]);
			}
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve active jobs from VCell Database : " + e.getMessage(), e);
		}
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(tasks);
		}
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		putTaskQuery(dataModel, query);
		dataModel.put("simTasks", Arrays.asList(tasks));
		dataModel.put("jsonResponse", V0Pages.jsonResponse(tasks));
		return pages.page("simulationTasks.ftl", dataModel);
	}

	/** The task page's echo of its query, as vcell-api's {@code SimulationTasksServerResource.get_html} built it. */
	static void putTaskQuery(Map<String, Object> dataModel, V0Query query) {
		dataModel.put("userId", null);   // vcell-api's getAttribute("user"): no route has that variable
		dataModel.put("simId", query.value(PARAM_SIM_ID));
		dataModel.put("jobId", query.longValue(PARAM_JOB_ID));
		dataModel.put("taskId", query.longValue(PARAM_TASK_ID));
		dataModel.put("computeHost", query.value(PARAM_COMPUTE_HOST));
		dataModel.put("serverId", query.value(PARAM_SERVER_ID));
		dataModel.put("hasData", query.value(PARAM_HAS_DATA));
		dataModel.put("waiting", query.booleanValue(PARAM_STATUS_WAITING, false));
		dataModel.put("queued", query.booleanValue(PARAM_STATUS_QUEUED, false));
		dataModel.put("dispatched", query.booleanValue(PARAM_STATUS_DISPATCHED, false));
		dataModel.put("running", query.booleanValue(PARAM_STATUS_RUNNING, false));
		dataModel.put("completed", query.booleanValue(PARAM_STATUS_COMPLETED, false));
		dataModel.put("failed", query.booleanValue(PARAM_STATUS_FAILED, false));
		dataModel.put("stopped", query.booleanValue(PARAM_STATUS_STOPPED, false));
		putTimes(dataModel, query);
		V0Pages.putRows(dataModel, query);
	}

	private static void putTimes(Map<String, Object> dataModel, V0Query query) {
		dataModel.put("submitLow", query.longValue(PARAM_SUBMIT_LOW));
		dataModel.put("submitHigh", query.longValue(PARAM_SUBMIT_HIGH));
		dataModel.put("startLow", query.longValue(PARAM_START_LOW));
		dataModel.put("startHigh", query.longValue(PARAM_START_HIGH));
		dataModel.put("endLow", query.longValue(PARAM_END_LOW));
		dataModel.put("endHigh", query.longValue(PARAM_END_HIGH));
	}

	/**
	 * vcell-api never implemented one task: it refused an anonymous caller ({@code prohibitInvalidCredentials}) and
	 * answered a signed-in one with no content. Kept as it was; it had no page.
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
