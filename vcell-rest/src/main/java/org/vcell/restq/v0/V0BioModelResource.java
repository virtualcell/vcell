package org.vcell.restq.v0;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.publish.ITextWriter;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.model.rbm.RbmNetworkGenerator;
import org.vcell.restq.v0.rep.BiomodelRepresentation;
import org.vcell.restq.v0.rep.SimulationRepresentation;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

/**
 * vcell-api's BioModel routes, ported to vcell-rest at the same URLs with the same answers (#2658): the list, one
 * BioModel, its simulation, and its VCML, SBML, BNGL, OMEX and diagram downloads. Not in the OpenAPI document: this is a
 * compatibility layer for existing links and clients, not an API to build on (the style guide's {@code /api/v2} is).
 *
 * <p>Two things differ from vcell-api, by decision: the caller is identified by an Auth0 token, as everywhere in
 * vcell-rest (the legacy v0 token is not accepted), and the pages' sign-in links lead to vcell-api routes that are not
 * ported ({@link V0Pages}). vcell-api never sent the {@code Content-Disposition} it meant to set on downloads (Restlet's
 * {@code setAttribute} sets a request attribute, not a header), so neither does this.
 */
@Path(V0BioModelResource.BIOMODEL)
@PermitAll
public class V0BioModelResource {

	private static final Logger lg = LogManager.getLogger(V0BioModelResource.class);

	static final String BIOMODEL = "/api/v0/biomodel";
	static final String VCML = "application/vcml+xml; charset=UTF-8";
	static final String SBML = "application/sbml+xml; charset=UTF-8";
	static final String BNGL = "application/bngl+xml; charset=UTF-8";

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
		if (!V0Negotiation.prefersHtml(accept)) {
			try {
				return V0Responses.json(biomodels(query, vcellUser));
			} catch (ParseException e) {
				throw V0Error.badRequest(e.getMessage());
			}
		}
		BiomodelRepresentation[] biomodels = new BiomodelRepresentation[0];
		boolean bFormatErr = false;
		try {
			biomodels = biomodels(query, vcellUser);
		} catch (ParseException e) {
			// as vcell-api: the page still renders, with the date fields marked as errors, and answers 400
			bFormatErr = true;
		}
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		dataModel.put("userId", null);   // vcell-api's getAttribute("user"): no route has that variable
		dataModel.put("bmName", query.value(V0DatabaseService.PARAM_BM_NAME));
		dataModel.put("bmId", query.value(V0DatabaseService.PARAM_BM_ID));
		dataModel.put("savedLow", bFormatErr ? "Error" : query.value(V0DatabaseService.PARAM_SAVED_LOW));
		dataModel.put("savedHigh", bFormatErr ? "Error" : query.value(V0DatabaseService.PARAM_SAVED_HIGH));
		dataModel.put("ownerName", query.value(V0DatabaseService.PARAM_BM_OWNER));
		dataModel.put("category", query.value(V0DatabaseService.PARAM_CATEGORY));
		dataModel.put("orderBy", query.value(V0DatabaseService.PARAM_ORDERBY));
		V0Pages.putRows(dataModel, query);
		dataModel.put("biomodels", Arrays.asList(biomodels));
		dataModel.put("jsonResponse", V0Pages.jsonResponse(biomodels));
		return pages.page(bFormatErr ? 400 : 200, "biomodels.ftl", dataModel);
	}

	/** The list; a malformed date is the caller's to answer (JSON: 400; page: 400 with the date fields marked). */
	private BiomodelRepresentation[] biomodels(V0Query query, User vcellUser) throws ParseException {
		try {
			ArrayList<BiomodelRepresentation> reps = new ArrayList<>();
			for (BioModelRep bioModelRep : service.queryBioModels(query, vcellUser)) {
				reps.add(new BiomodelRepresentation(bioModelRep));
			}
			return reps.toArray(new BiomodelRepresentation[0]);
		} catch (ParseException e) {
			throw e;
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve biomodels from VCell Database : " + e.getMessage(), e);
		}
	}

	@GET
	@Path("{biomodelid}")
	@Operation(hidden = true)
	public Response get(@PathParam("biomodelid") String biomodelId, @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		BiomodelRepresentation biomodel;
		try {
			biomodel = new BiomodelRepresentation(service.getBioModelRep(new KeyValue(biomodelId), vcellUser));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(biomodel);
		}
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		dataModel.put("bmId", uriInfo.getQueryParameters().getFirst("biomodelid"));   // as vcell-api: a query value, usually absent
		dataModel.put("biomodel", biomodel);
		dataModel.put("jsonResponse", V0Pages.jsonResponse(biomodel));
		return pages.page("biomodel.ftl", dataModel);
	}

	/** The stored VCML, as stored: for the downloads that convert it. */
	private String storedVcml(String biomodelId, User vcellUser) throws Exception {
		return service.getBioModelXML(new KeyValue(biomodelId), vcellUser).toString();
	}

	@GET
	@Path("{biomodelid}/biomodel.vcml")
	@Operation(hidden = true)
	public Response vcml(@PathParam("biomodelid") String biomodelId) {
		User vcellUser = callers.caller();
		try {
			// as vcell-api: the stored VCML read and written again, in the current VCML language
			BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(storedVcml(biomodelId, vcellUser)));
			return Response.ok(XmlHelper.bioModelToXML(bioModel), VCML).build();
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	@GET
	@Path("{biomodelid}/biomodel.sbml")
	@Operation(hidden = true)
	public Response sbml(@PathParam("biomodelid") String biomodelId, @QueryParam("appname") String appName) {
		User vcellUser = callers.caller();
		try {
			BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(storedVcml(biomodelId, vcellUser)));
			SimulationContext simulationContext = application(bioModel, biomodelId, appName, "SBML");
			boolean bRoundTripValidation = true;
			String sbml = XmlHelper.exportSBML(simulationContext.getBioModel(), 3, 1, 0,
					simulationContext.getGeometryContext().getGeometry().getDimension() > 0, simulationContext, bRoundTripValidation);
			return Response.ok(sbml, SBML).build();
		} catch (V0Error e) {
			throw e;
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			// missing, or not readable by the caller: 404 as .vcml and /diagram (vcell-api answered 500)
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			// as vcell-api: a failed export (a model SBML can't express) is a 500 naming the exception
			throw V0Error.internal(e.toString(), e);
		}
	}

	@GET
	@Path("{biomodelid}/biomodel.bngl")
	@Operation(hidden = true)
	public Response bngl(@PathParam("biomodelid") String biomodelId, @QueryParam("appname") String appName) {
		User vcellUser = callers.caller();
		try {
			BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(storedVcml(biomodelId, vcellUser)));
			// the named application, as .sbml takes it (vcell-api ignored appname and always wrote the first)
			SimulationContext application = application(bioModel, biomodelId, appName, "BNGL");
			StringWriter bngl = new StringWriter();
			RbmNetworkGenerator.writeBngl(application, new PrintWriter(bngl), false, true);
			return Response.ok(bngl.toString(), BNGL).build();
		} catch (V0Error e) {
			throw e;
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	/**
	 * The application an export is written for: the one named by {@code appname}, else the first. 404 when the BioModel
	 * has no applications (#2079) or none by that name (vcell-api: a NullPointerException, so a 500).
	 */
	private static SimulationContext application(BioModel bioModel, String biomodelId, String appName, String format) {
		SimulationContext[] applications = bioModel.getSimulationContexts();
		if (applications == null || applications.length == 0) {
			throw V0Error.notFound("BioModel " + biomodelId + " has no applications; " + format + " is exported per application");
		}
		if (appName == null || appName.isEmpty()) {
			return applications[0];
		}
		SimulationContext named = bioModel.getSimulationContext(appName);
		if (named == null) {
			throw V0Error.notFound("application not found");
		}
		return named;
	}

	/**
	 * vcell-api answers {@code 501} here: its OMEX resource was never finished (plan Phase 8, "the 501 stubs"). The port
	 * keeps the answer. When it is finished, it must call {@code SEDMLExporter.writeBioModel} with {@code bHasPython}
	 * false: vcell-rest's image has no Python, and Python only runs the optional final check of the archive.
	 */
	@GET
	@Path("{biomodelid}/biomodel.omex")
	@Operation(hidden = true)
	public Response omex(@PathParam("biomodelid") String biomodelId) {
		throw new V0Error(501, "biomodel.omex endpoint not implemented");
	}

	@GET
	@Path("{biomodelid}/diagram")
	@Operation(hidden = true)
	public Response diagram(@PathParam("biomodelid") String biomodelId) {
		User vcellUser = callers.caller();
		String vcml;
		try {
			vcml = storedVcml(biomodelId, vcellUser);
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
		try {
			BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(vcml));
			BufferedImage image = ITextWriter.generateDocReactionsImage(bioModel.getModel(), 1000);
			ByteArrayOutputStream png = new ByteArrayOutputStream();
			ImageIO.write(image, "png", png);
			return Response.ok(png.toByteArray(), "image/png").build();
		} catch (Exception e) {
			lg.error(e.getMessage(), e);
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	@GET
	@Path("{biomodelid}/simulation/{simulationid}")
	@Operation(hidden = true)
	public Response simulation(@PathParam("biomodelid") String biomodelId, @PathParam("simulationid") String simulationId,
							   @HeaderParam(HttpHeaders.ACCEPT) String accept) {
		User vcellUser = callers.caller();
		SimulationRepresentation simulation;
		try {
			simulation = service.getSimulation(biomodelId, simulationId, vcellUser);
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized");
		} catch (ObjectNotFoundException e) {
			// a simulation that is not one of this BioModel's
			throw V0Error.notFound("simulation not found");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve biomodels from VCell Database : " + e.getMessage(), e);
		}
		if (!V0Negotiation.prefersHtml(accept)) {
			return V0Responses.json(simulation);
		}
		Map<String, Object> dataModel = pages.baseModel(vcellUser, uriInfo, true);
		dataModel.put("simulation", simulation);
		dataModel.put("jsonResponse", V0Pages.jsonResponse(simulation));
		return pages.page("simulation.ftl", dataModel);
	}
}
