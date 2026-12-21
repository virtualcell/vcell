package org.vcell.restq.v0;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.dictionary.DBNonFormalUnboundSpecies;
import cbit.vcell.model.Catalyst;
import cbit.vcell.model.FluxReaction;
import cbit.vcell.model.Membrane;
import cbit.vcell.model.Product;
import cbit.vcell.model.Reactant;
import cbit.vcell.model.ReactionDescription;
import cbit.vcell.model.ReactionDescription.ReactionType;
import cbit.vcell.model.ReactionParticipant;
import cbit.vcell.model.ReactionStep;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.model.Structure;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.apache.commons.lang.StringEscapeUtils;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCInfoContainer;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.TreeMap;

/**
 * vcell-api's {@code /modelbrick} route, ported at the same URL with the same answer (#2658): an HTML fragment listing a
 * BioModel's compartments, species and reactions, which ModelBricks pages embed. The BioModel is read as the ModelBrick
 * account (so the fragment needs no sign-in), by {@code biomodelid} or by {@code modelname}. Copied from vcell-api's
 * {@code BiomodelVCMLModelInfoResource}. Not in the OpenAPI document.
 */
@Path("/api/v0/modelbrick")
@PermitAll
public class V0ModelBrickResource {

	static final String BIOMODELID = "biomodelid";
	static final String MODELNAME = "modelname";

	/** vcell-api's ModelBrick account, read as without signing in. */
	static final User MODELBRICK_USER = new User("ModelBrick", new KeyValue("101222366"));

	private enum ITEM_NAMES {structure, species, reactions}

	@Inject
	V0DatabaseService service;

	@Context
	UriInfo uriInfo;

	@GET
	@Operation(hidden = true)
	public Response get(@QueryParam(BIOMODELID) String biomodelId, @QueryParam(MODELNAME) String modelName) {
		BioModel bm;
		if (biomodelId != null) {
			KeyValue bmKey;
			try {
				bmKey = new KeyValue(biomodelId);
			} catch (NumberFormatException e) {
				// as vcell-api: a failure reading the BioModel, written by the v0 status body
				throw V0Error.internal("invalid " + BIOMODELID + " '" + biomodelId + "'", e);
			}
			bm = getBiomodel(bmKey);
		} else if (modelName != null) {
			bm = getBiomodel(modelName);
		} else {
			throw V0Error.internal("expecting '" + BIOMODELID + "' or '" + MODELNAME + "' in query parameters, "
					+ uriInfo.getRequestUri().getRawQuery(), null);
		}
		try {
			return Response.ok(createHtml(bm).toString(), "text/html; charset=UTF-8").build();
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	private BioModel getBiomodel(KeyValue bmKey) {
		try {
			return XmlHelper.XMLToBioModel(new XMLSource(service.getBioModelXML(bmKey, MODELBRICK_USER).toString()));
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	private BioModel getBiomodel(String modelName) {
		try {
			VCInfoContainer vcInfoContainer = service.getVCInfoContainer(MODELBRICK_USER);
			for (BioModelInfo bioModelInfo : vcInfoContainer.getBioModelInfos()) {
				if (bioModelInfo.getVersion().getName().equals(modelName)) {
					String vcml = service.getBioModelXML(bioModelInfo.getVersion().getVersionKey(), MODELBRICK_USER).toString();
					return XmlHelper.XMLToBioModel(new XMLSource(vcml));
				}
			}
			throw new Exception("VCDocument named '" + modelName + "'" + " not found");
		} catch (PermissionException e) {
			throw V0Error.unauthorized("permission denied to requested resource");
		} catch (ObjectNotFoundException e) {
			throw V0Error.notFound("biomodel not found");
		} catch (Exception e) {
			throw V0Error.internal(e.getMessage(), e);
		}
	}

	@SuppressWarnings("unchecked")
	static StringBuffer createHtml(BioModel bm) {
		final SpeciesContext[] speciesContexts = bm.getModel().getSpeciesContexts();
		final ReactionStep[] reactionSteps = bm.getModel().getReactionSteps();
		// a structure's name mapped to its structure, species and reactions
		TreeMap<String, ArrayList<Object>[]> structName_Species_Reactions_TS = new TreeMap<>();
		for (SpeciesContext speciesContext : speciesContexts) {
			final String name = speciesContext.getStructure().getName();
			ArrayList<Object>[] items = structName_Species_Reactions_TS.get(name);
			if (items == null) {
				items = new ArrayList[]{new ArrayList<Structure>(), new ArrayList<SpeciesContext>(), new ArrayList<ReactionStep>()};
				items[ITEM_NAMES.structure.ordinal()].add(speciesContext.getStructure());
				structName_Species_Reactions_TS.put(name, items);
			}
			items[ITEM_NAMES.species.ordinal()].add(speciesContext);
		}
		for (ReactionStep reactionStep : reactionSteps) {
			final String name = reactionStep.getStructure().getName();
			ArrayList<Object>[] items = structName_Species_Reactions_TS.get(name);
			if (items == null) {
				items = new ArrayList[]{new ArrayList<Structure>(), new ArrayList<SpeciesContext>(), new ArrayList<ReactionStep>()};
				items[ITEM_NAMES.structure.ordinal()].add(reactionStep.getStructure());
				structName_Species_Reactions_TS.put(name, items);
			}
			items[ITEM_NAMES.reactions.ordinal()].add(reactionStep);
		}
		StringBuffer sb = new StringBuffer();
		sb.append("<strong>Compartments, Species, Reactions</strong><br/>");
		final Iterator<String> iterator = structName_Species_Reactions_TS.keySet().iterator();
		while (iterator.hasNext()) {
			final String structName = iterator.next();
			final ArrayList<Object>[] items = structName_Species_Reactions_TS.get(structName);
			sb.append("<ul><li> Compartment <strong>\"" + structName + "\"</strong>.  &nbsp; (type: " + ((Structure) items[ITEM_NAMES.structure.ordinal()].get(0)).getTypeName() + ")<ul>");
			for (int i = 0; i < items[ITEM_NAMES.species.ordinal()].size(); i++) {
				sb.append("<li>Species <strong>\"" + StringEscapeUtils.escapeHtml(((SpeciesContext) items[ITEM_NAMES.species.ordinal()].get(i)).getName()) + "\"</strong></li>");
			}
			for (int i = 0; i < items[ITEM_NAMES.reactions.ordinal()].size(); i++) {
				final ReactionStep rxStep = (ReactionStep) items[ITEM_NAMES.reactions.ordinal()].get(i);
				ReactionDescription reactionDescription = createReactionDescription(rxStep, bm.getVersion().getVersionKey(), ((Structure) items[ITEM_NAMES.structure.ordinal()].get(0)).getKey());
				sb.append("<li>Reaction <strong>\"" + rxStep.getName() + "\"</strong> &nbsp; " + rxStep.getClass().getSimpleName() + " &nbsp; (" + StringEscapeUtils.escapeHtml(reactionDescription.toString()) + ")</li>");
			}
			sb.append("</ul></li></ul>");
		}
		return sb;
	}

	/** Copied from vcell-api (from {@code DBReactionWizardPanel}), showing species context names in a reaction's text. */
	static ReactionDescription createReactionDescription(ReactionStep rxStep, KeyValue bmid, KeyValue structRef) {
		ReactionType rxType;
		if (rxStep instanceof FluxReaction) {
			rxType = rxStep.isReversible() ? ReactionType.REACTTYPE_FLUX_REVERSIBLE : ReactionType.REACTTYPE_FLUX_IRREVERSIBLE;
		} else {
			rxType = rxStep.isReversible() ? ReactionType.REACTTYPE_SIMPLE_REVERSIBLE : ReactionType.REACTTYPE_SIMPLE_IRREVERSIBLE;
		}
		ReactionDescription dbfr = new ReactionDescription(rxStep.getName(), rxType, rxStep.getKey(), bmid, structRef);
		ReactionParticipant[] rpArr = rxStep.getReactionParticipants();
		for (ReactionParticipant rp : rpArr) {
			DBNonFormalUnboundSpecies dbnfu = new DBNonFormalUnboundSpecies(rp.getSpeciesContext().getName());
			char role;
			if (rp instanceof Reactant) {
				role = ReactionDescription.RX_ELEMENT_REACTANT;
			} else if (rp instanceof Product) {
				role = ReactionDescription.RX_ELEMENT_PRODUCT;
			} else if (rp instanceof Catalyst) {
				role = ReactionDescription.RX_ELEMENT_CATALYST;
			} else {
				throw new RuntimeException("Unsupported ReationParticiapnt=" + rp.getClass().getName());
			}
			dbfr.addReactionElement(dbnfu, rp.getSpeciesContext().getName(), rp.getSpeciesContext().getStructure().getName(), rp.getStoichiometry(), role);
		}
		if (dbfr.isFluxReaction()) { // make sure flux is in the right direction
			Structure outsideStruct = rxStep.getModel().getStructureTopology().getOutsideFeature((Membrane) rxStep.getStructure());
			String defaultOutsideSCName = dbfr.getOrigSpeciesContextName(dbfr.getFluxIndexOutside());
			for (ReactionParticipant rp : rpArr) {
				if (rp.getSpeciesContext().getName().equals(defaultOutsideSCName)) {
					if (!rp.getStructure().equals(outsideStruct)) {
						dbfr.swapFluxSCNames();
					}
					break;
				}
			}
		}
		return dbfr;
	}
}
