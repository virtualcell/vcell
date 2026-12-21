package org.vcell.restq.v0;

import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.simdata.DataSetMetadata;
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
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.restq.v0.rep.SimDataRepresentation;
import org.vcell.restq.v0.rep.SimDataValuesRepresentation;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.User;

import java.util.Map;

/**
 * vcell-api's {@code /simdata} routes, ported at the same URLs with the same JSON and pages (#2658): a simulation's
 * results (variables and times) and one job's values, read in-process from storage ({@link V0SimResultsReader}) for a
 * caller who may read them ({@code AccessPolicy.canReadResults}). Not in the OpenAPI document. See
 * {@link V0BioModelResource} for what differs from vcell-api.
 */
@Path("/api/v0/simdata/{simdataid}")
@PermitAll
public class V0SimDataResource {

	private static final Logger lg = LogManager.getLogger(V0SimDataResource.class);

	@Inject
	V0Callers callers;

	@Inject
	V0DatabaseService service;

	@Inject
	V0Pages pages;

	@Context
	UriInfo uriInfo;

	private SimDataRepresentation simDataRepresentation(String simId, User vcellUser) {
		try {
			DataSetMetadata dataSetMetadata = service.getDataSetMetadata(simId, vcellUser);
			SimulationRep simRep = service.getSimulationRep(dataSetMetadata.getSimKey());
			return new SimDataRepresentation(dataSetMetadata, simRep.getScanCount());
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound(e.getMessage());
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	@GET
	@Operation(hidden = true)
	public Response simData(@PathParam("simdataid") String simId, @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(simDataRepresentation(simId, vcellUser));
		}
		SimDataRepresentation simData = null;
		try {
			simData = simDataRepresentation(simId, vcellUser);
		} catch (V0Error e) {
			// as vcell-api: a simulation with no results is the ordinary case here (crawlers walk this page for every
			// simulation of every published BioModel), so the page renders without its data section, with 200
			if (e.status() < 500) {
				if (lg.isDebugEnabled()) lg.debug("no simulation data to show: " + e.getMessage());
			} else {
				lg.error(e.getMessage(), e.getCause() != null ? e.getCause() : e);
			}
		}
		V0Query query = new V0Query(uriInfo.getQueryParameters());
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		dataModel.put("userId", null);   // vcell-api's getAttribute("user"): no route has that variable
		dataModel.put("simId", query.value(V0DatabaseService.PARAM_SIM_ID));
		V0Pages.putRows(dataModel, query);
		dataModel.put("simdata", simData);
		dataModel.put("jsonResponse", V0Pages.jsonResponse(simData));
		return pages.page("simdata.ftl", dataModel);
	}

	@GET
	@Path("jobindex/{jobindex}")
	@Operation(hidden = true)
	public Response simDataValues(@PathParam("simdataid") String simId, @PathParam("jobindex") String jobIndex,
								  @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		SimDataValuesRepresentation simDataValues;
		try {
			simDataValues = new SimDataValuesRepresentation(service.getDataSetTimeSeries(simId, jobIndex, vcellUser));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized to stop simulation");
		} catch (ObjectNotFoundException e) {
			// a simulation that does not exist, or whose results the caller may not read
			throw V0Error.notFound("simulation not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(simDataValues);
		}
		V0Query query = new V0Query(uriInfo.getQueryParameters());
		// as vcell-api: this page's sign-in links were not prefixed
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, false);
		dataModel.put("userId", null);
		dataModel.put("simId", query.value(V0DatabaseService.PARAM_SIM_ID));
		V0Pages.putRows(dataModel, query);
		dataModel.put("simdatavalues", simDataValues);
		String csvdata = csvData(simDataValues);
		if (csvdata == null) {
			return Response.ok(NO_VALUES_PAGE, V0Pages.HTML).build();
		}
		dataModel.put("csvdata", csvdata);
		dataModel.put("jsonResponse", V0Pages.jsonResponse(simDataValues));
		return pages.page("simdatavalues.ftl", dataModel);
	}

	/** vcell-api's page for a job with one variable or none (its markup, unbalanced tags included). */
	static final String NO_VALUES_PAGE = "<html>\n" +
			"<head>\n" +
			"No simulation data values found.\n" +
			"</body>\n" +
			"</html>";

	/**
	 * {@code text} for the inside of a double-quoted JavaScript string in a page's script: quotes, backslashes, control
	 * characters, line separators and the characters that could end the script element are written as escapes.
	 */
	static String jsStringContent(String text) {
		if (text == null) {
			return "";
		}
		StringBuilder out = new StringBuilder(text.length());
		for (char c : text.toCharArray()) {
			if (c == '"' || c == '\'' || c == '\\' || c == '<' || c == '>' || c == '&' || c == ' ' || c == ' ' || c < 0x20) {
				out.append(String.format("\\u%04x", (int) c));
			} else {
				out.append(c);
			}
		}
		return out.toString();
	}

	/**
	 * The values as the lines of a JavaScript string expression the page's chart reads ({@code "t,x\n" + "0,1\n"}), as
	 * vcell-api built them; null with fewer than two variables. Written into the page's script unescaped
	 * ({@code ?no_esc}): the names go through {@link #jsStringContent} and the values are numbers.
	 */
	static String csvData(SimDataValuesRepresentation simDataValues) {
		int numVars = simDataValues.getVariables().length;
		if (numVars <= 1) {
			return null;
		}
		StringBuilder buffer = new StringBuilder();
		StringBuilder firstRow = new StringBuilder("\"");
		for (int i = 0; i < numVars; i++) {
			firstRow.append(jsStringContent(simDataValues.getVariables()[i].getName()));
			if (i < numVars - 1) {
				firstRow.append(",");
			}
		}
		firstRow.append("\\n\" + \n");
		buffer.append(firstRow);
		int numTimes = simDataValues.getVariables()[0].getValues().length;
		for (int t = 0; t < numTimes; t++) {
			StringBuilder row = new StringBuilder("\"");
			for (int v = 0; v < numVars; v++) {
				row.append(simDataValues.getVariables()[v].getValues()[t]);
				if (v < numVars - 1) {
					row.append(",");
				}
			}
			row.append("\\n\"");
			if (t < numTimes - 1) {
				row.append(" + \n");
			}
			buffer.append(row);
		}
		return buffer.toString();
	}
}
