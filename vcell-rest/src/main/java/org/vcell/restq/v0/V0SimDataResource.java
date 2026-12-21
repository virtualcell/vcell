package org.vcell.restq.v0;

import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.simdata.DataSetMetadata;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.restq.v0.rep.SimDataRepresentation;
import org.vcell.restq.v0.rep.SimDataValuesRepresentation;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.User;

/**
 * vcell-api's {@code /simdata} routes, ported at the same URLs with the same JSON (#2658): a simulation's results
 * (variables and times) and one job's values, read in-process from storage ({@link V0SimResultsReader}) for a caller
 * who may read them ({@code AccessPolicy.canReadResults}). Not in the OpenAPI document. See {@link V0BioModelResource}
 * for what differs from vcell-api.
 */
@Path("/api/v0/simdata/{simdataid}")
@PermitAll
public class V0SimDataResource {

	@Inject
	V0Callers callers;

	@Inject
	V0DatabaseService service;

	@GET
	@Operation(hidden = true)
	public Response simData(@PathParam("simdataid") String simId, @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			DataSetMetadata dataSetMetadata = service.getDataSetMetadata(simId, vcellUser);
			SimulationRep simRep = service.getSimulationRep(dataSetMetadata.getSimKey());
			return V0Responses.json(new SimDataRepresentation(dataSetMetadata, simRep.getScanCount()));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound(e.getMessage());
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	@GET
	@Path("jobindex/{jobindex}")
	@Operation(hidden = true)
	public Response simDataValues(@PathParam("simdataid") String simId, @PathParam("jobindex") String jobIndex,
								  @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			return V0Responses.json(new SimDataValuesRepresentation(service.getDataSetTimeSeries(simId, jobIndex, vcellUser)));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized to stop simulation");
		} catch (ObjectNotFoundException e) {
			// a simulation that does not exist, or whose results the caller may not read
			throw V0Error.notFound("simulation not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}
}
