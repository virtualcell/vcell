package cbit.vcell.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.model.bngl.ParseException;
import org.vcell.model.rbm.MolecularType;
import org.vcell.model.rbm.MolecularTypePattern;
import org.vcell.model.rbm.RbmNetworkGenerator.CompartmentMode;
import org.vcell.model.rbm.RbmUtils;
import org.vcell.model.rbm.SpeciesPattern;

import cbit.vcell.graph.ModelCartoon;

public abstract class RuleParticipantSignature {
	private final static Logger lg = LogManager.getLogger(RuleParticipantSignature.class);

	// Name of the empty participant shape (the empty side of a creation / decay rule: a pattern with no molecules)
	// in the diagram node references, saved in the XML and in the database. It can't be "": the database keeps the
	// diagram as VCML text, read with CommentStringTokenizer, which drops an empty quoted string, so the next token
	// (the x coordinate) would be taken for the name. "0" is BNGL's symbol for the empty side and can't clash with
	// a real pattern, a molecule name can't start with a digit. Older files may still hold "", we accept both.
	public final static String EmptyPatternName = "0";

	protected Structure structure = null;
	protected SpeciesPattern firstSpeciesPattern = null;
	protected ModelCartoon modelCartoon = null;		// it's always a ReactionCartoon, actually
	
	protected RuleParticipantSignature() {
		super();
	}
	
	public abstract GroupingCriteria getGroupingCriteria();

	public boolean compareByCriteria(SpeciesPattern speciesPattern, GroupingCriteria criteria) {

		ArrayList<String> theirMolecularTypeNames = getListOfMolecularTypePatternSignatures(speciesPattern, criteria);
		String theirMolecularSignature = getMolecularSignature(theirMolecularTypeNames);
		
		ArrayList<String> ourMolecularTypeNames = getListOfMolecularTypePatternSignatures(this.firstSpeciesPattern, criteria);
		String ourMolecularSignature = getMolecularSignature(ourMolecularTypeNames);
			
		return ourMolecularSignature.equals(theirMolecularSignature);
	}
	public boolean compareByCriteria(String theirMolecularSignature, GroupingCriteria criteria) {

		if(theirMolecularSignature == null || theirMolecularSignature.isEmpty() || EmptyPatternName.equals(theirMolecularSignature)) {
			// the empty side of a creation / decay rule: a pattern with no molecules, saved as EmptyPatternName
			// (or "" in older files), which the BNGL parser can't read; it matches only our own empty pattern
			return firstSpeciesPattern != null && firstSpeciesPattern.getMolecularTypePatterns().isEmpty();
		}
		try {
			SpeciesPattern theirSpeciesPattern = RbmUtils.parseSpeciesPattern(theirMolecularSignature, modelCartoon.getModel());
			return compareByCriteria(theirSpeciesPattern, criteria);
		} catch (ParseException e) {
			lg.error(e);
//			throw new RuntimeException("Unable to parse species pattern signature: " + e.getMessage());
			return false;
		}
	}
	
	public ModelCartoon getModelCartoon() {
		return modelCartoon;
	}

	
	public Structure getStructure(){
		return structure;
	}
	public void setStructure(Structure structure) {
		this.structure = structure;
	}
	
	private static ArrayList<String> getListOfMolecularTypePatternSignatures(SpeciesPattern sp, GroupingCriteria crit) {
		
		ArrayList<String> mtpSignatures = new ArrayList<String>();
		for (MolecularTypePattern mtp : sp.getMolecularTypePatterns()){
			if(crit == GroupingCriteria.molecule) {
				mtpSignatures.add(mtp.getMolecularType().getName());
			} else if(crit == GroupingCriteria.rule) {
				mtpSignatures.add(mtp.getMolecularType().getName());
			} else if(crit == GroupingCriteria.full) {
				String signature = RbmUtils.toBnglString(mtp, null, CompartmentMode.hide, -1, true);
				mtpSignatures.add(signature);
			}
		}
		return mtpSignatures;
	}
	
	public String getLabel() {
		ArrayList<String> ourMolecularTypeNames = getListOfMolecularTypePatternSignatures(this.firstSpeciesPattern, GroupingCriteria.molecule);
		String ourMolecularSignature = getMolecularSignature(ourMolecularTypeNames);
		return ourMolecularSignature;
	}
	
	private static String getMolecularSignature(List<String> molecularTypePatternSignature) {		// sorted!
		Collections.sort(molecularTypePatternSignature);
		StringBuffer buffer = new StringBuffer();
		for (int i=0; i<molecularTypePatternSignature.size(); i++){
			if (i>0){
				buffer.append(".");
			}
			buffer.append(molecularTypePatternSignature.get(i));
		}
		return buffer.toString();
	}
	
// ---------------------------------------------------------------------------------------
	
	public SpeciesPattern getSpeciesPattern() {			// only used in paint for RuleParticipantSignatureDiagramShape
//		if(modelCartoon instanceof ReactionCartoon) {
//			ReactionCartoon reactionCartoon = (ReactionCartoon)modelCartoon;
//			if(reactionCartoon.getRuleParticipantGroupingCriteria() == Criteria.full) {
//				return speciesPattern;
//			} else {
//				SpeciesPattern spGroup = new SpeciesPattern();
//				for(MolecularTypePattern mtp : speciesPattern.getMolecularTypePatterns()) {
//					MolecularTypePattern mtpGroup = new MolecularTypePattern(mtp.getMolecularType());
//					spGroup.addMolecularTypePattern(mtpGroup);
//				}
//				return spGroup;
//			}
//		}
		return firstSpeciesPattern;
	}
	public String getFirstSpeciesPatternAsString() {			// sorted!
		if(firstSpeciesPattern.getMolecularTypePatterns().isEmpty()) {
			return EmptyPatternName;		// the empty participant shape, see EmptyPatternName
		}
//		return RbmUtils.toBnglString(speciesPattern, null, CompartmentMode.hide, -1);
		ArrayList<String> molecularTypeNames = getListOfMolecularTypePatternSignatures(firstSpeciesPattern, GroupingCriteria.full);
		String molecularSignature = getMolecularSignature(molecularTypeNames);
		return molecularSignature;
	}
	public static String getSpeciesPatternAsString(SpeciesPattern sp) {
		if(sp.getMolecularTypePatterns().isEmpty()) {
			return EmptyPatternName;		// the empty participant shape, see EmptyPatternName
		}
		ArrayList<String> molecularTypeNames = getListOfMolecularTypePatternSignatures(sp, GroupingCriteria.full);
		String molecularSignature = getMolecularSignature(molecularTypeNames);
		return molecularSignature;
	}

	public List<MolecularType> getMolecularTypes() {	// only used in paint for RuleParticipantSignatureDiagramShape
		ArrayList<MolecularType> molecularTypes = new ArrayList<MolecularType>();
		for(MolecularTypePattern mtp : firstSpeciesPattern.getMolecularTypePatterns()) {
			molecularTypes.add(mtp.getMolecularType());
		}
		return molecularTypes;
	}
	
}
