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

/**
 * vcell-api's BioModel routes, ported to vcell-rest at the same URLs with the same answers (#2658): the list, one
 * BioModel, its simulation, and its VCML, SBML, BNGL, OMEX and diagram downloads. Not in the OpenAPI document: this is a
 * compatibility layer for existing links and clients, not an API to build on (the style guide's {@code /api/v2} is).
 *
 * <p>Two things differ from vcell-api, by decision: the caller is identified by an Auth0 token, as everywhere in
 * vcell-rest (the legacy v0 token is not accepted), and the HTML variants answer {@code 406} until step 2 of #2658
 * ports their pages. vcell-api never sent the {@code Content-Disposition} it meant to set on downloads (Restlet's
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

	@Context
	UriInfo uriInfo;

	@GET
	@Operation(hidden = true)
	public Response list(@HeaderParam(HttpHeaders.ACCEPT) String accept) {
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			ArrayList<BiomodelRepresentation> reps = new ArrayList<>();
			for (BioModelRep bioModelRep : service.queryBioModels(new V0Query(uriInfo.getQueryParameters()), vcellUser)) {
				reps.add(new BiomodelRepresentation(bioModelRep));
			}
			return V0Responses.json(reps.toArray(new BiomodelRepresentation[0]));
		} catch (ParseException e) {
			throw V0Error.badRequest(e.getMessage());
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
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			return V0Responses.json(new BiomodelRepresentation(service.getBioModelRep(new KeyValue(biomodelId), vcellUser)));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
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
			SimulationContext simulationContext = appName != null
					? bioModel.getSimulationContext(appName)
					: bioModel.getSimulationContext(0);
			boolean bRoundTripValidation = true;
			String sbml = XmlHelper.exportSBML(simulationContext.getBioModel(), 3, 1, 0,
					simulationContext.getGeometryContext().getGeometry().getDimension() > 0, simulationContext, bRoundTripValidation);
			return Response.ok(sbml, SBML).build();
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (Exception e) {
			// as vcell-api: every other failure, a missing BioModel included, is a 500 naming the exception
			throw V0Error.internal(e.toString(), e);
		}
	}

	@GET
	@Path("{biomodelid}/biomodel.bngl")
	@Operation(hidden = true)
	public Response bngl(@PathParam("biomodelid") String biomodelId) {
		User vcellUser = callers.caller();
		try {
			BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(storedVcml(biomodelId, vcellUser)));
			SimulationContext[] applications = bioModel.getSimulationContexts();
			if (applications == null || applications.length == 0) {
				// BNGL is written per application; a BioModel with none has nothing to export (#2079)
				throw V0Error.notFound("BioModel " + biomodelId + " has no applications; BNGL is exported per application");
			}
			StringWriter bngl = new StringWriter();
			RbmNetworkGenerator.writeBngl(applications[0], new PrintWriter(bngl), false, true);
			return Response.ok(bngl.toString(), BNGL).build();
		} catch (V0Error e) {
			throw e;
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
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
		V0Responses.refuseHtml(accept);
		User vcellUser = callers.caller();
		try {
			SimulationRepresentation simulation = service.getSimulation(biomodelId, simulationId, vcellUser);
			return V0Responses.json(simulation);
		} catch (PermissionException e) {
			throw V0Error.unauthorized("not authorized");
		} catch (ObjectNotFoundException e) {
			// a simulation that is not one of this BioModel's
			throw V0Error.notFound("simulation not found");
		} catch (Exception e) {
			throw V0Error.internal("failed to retrieve biomodels from VCell Database : " + e.getMessage(), e);
		}
	}
}
