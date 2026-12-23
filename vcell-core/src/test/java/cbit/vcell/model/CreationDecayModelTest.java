package cbit.vcell.model;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.model.rbm.MolecularTypePattern;
import org.vcell.model.rbm.SpeciesPattern;
import org.vcell.util.CommentStringTokenizer;
import org.vcell.util.Compare;
import org.vcell.util.Issue;
import org.vcell.util.IssueContext;
import org.vcell.util.document.DocumentValidUtil;

import java.awt.Point;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Creation and decay reactions and rules: load, validity, xml round trip, diagram vcml (database) round trip.
 *
 * The model (CreationDecayModelTest.vcml, same folder in the test resources) holds one of each form,
 * all in Intracellular, mass action kinetics, no applications yet:
 *   decay_react   'MT0 ->'                    plain decay
 *   create_react  '-> MT1'                    plain creation (with mass action it is really degradation of MT1,
 *                                             until we have the Creation kinetic law)
 *   empty_rule    empty -> empty              rule with BOTH sides empty, not legitimate, must keep its warnings
 *   decay_rule    'MT0(Site0) -> 0'           decay rule, Site0 in any state (wildcard)
 *   create_rule   '0 -> MT1(Site0~state0)'    creation rule of a concrete species
 * The empty side of a rule is ONE pattern whose species pattern has an empty molecule list (not "no pattern"),
 * the diagram draws it as one shared empty shape, saved under RuleParticipantSignature.EmptyPatternName.
 *
 * To be extended (more models / applications) as the creation / decay work goes on.
 */
@Tag("Fast")
public class CreationDecayModelTest {

	private static final String ModelFileName = "CreationDecayModelTest.vcml";

	@Test
	public void test_load_validity_roundtrip() throws Exception {

		BioModel bioModel = loadBioModel();
		checkModel(bioModel.getModel(), "original");

		// validity: no error issues (an error issue would also prevent saving the model)
		DocumentValidUtil.checkIssuesForErrors(bioModel);

		// the 'no molecules' warnings: only the rule with both sides empty may have them,
		// one empty side (creation / decay) is legitimate and must not be reported
		List<Issue> issueList = new Vector<>();
		bioModel.gatherIssues(new IssueContext(), issueList);
		ReactionRule emptyRule = bioModel.getModel().getRbmModelContainer().getReactionRule("empty_rule");
		// texts from ReactionRule.checkReactantPatterns / checkProductPatterns and SpeciesPattern.gatherIssues
		String emptyPatternMessage = MolecularTypePattern.typeName + " of " + SpeciesPattern.typeName + " is empty.";
		List<Issue> emptyIssues = new ArrayList<>();
		for(Issue issue : issueList) {
			if(issue.getMessage().contains("does not have any molecules") || issue.getMessage().contains(emptyPatternMessage)) {
				emptyIssues.add(issue);
			}
		}
		assertFalse(emptyIssues.isEmpty(), "expecting 'no molecules' warnings for 'empty_rule'");
		for(Issue issue : emptyIssues) {
			assertSame(emptyRule, issue.getSource(), "unexpected 'no molecules' issue: " + issue.getMessage());
			assertEquals(Issue.Severity.WARNING, issue.getSeverity(), "expecting a warning: " + issue.getMessage());
		}

		// xml round trip: write, read back, compare; writing the copy again must give the same xml
		String xml1 = XmlHelper.bioModelToXML(bioModel);
		BioModel bioModel2 = XmlHelper.XMLToBioModel(new XMLSource(xml1));
		checkModel(bioModel2.getModel(), "after round trip");
		assertTrue(bioModel.getModel().compareEqual(bioModel2.getModel()), "model changed in the xml round trip");
		String xml2 = XmlHelper.bioModelToXML(bioModel2);
		assertEquals(xml1, xml2, "xml changed in the second round trip");
	}

	/*
	 * The database does not keep the diagram as xml: it stores Diagram.getVCML() (one line per node,
	 * 'RuleParticipantShortSignature "<name>" x y', see NodeReference.write) and reads it back with
	 * Diagram.fromTokens(new CommentStringTokenizer(text)) (vcell-server DiagramTable.getDiagram).
	 * We repeat those 2 lines here, so this covers the database path without a database.
	 */
	@Test
	public void test_diagram_vcml_roundtrip() throws Exception {

		Model model = loadBioModel().getModel();
		Diagram diagram = model.getDiagram(model.getStructure("Intracellular"));

		// same as DiagramTable.getDiagram: the structure is null, it's attached later
		Diagram copy = new Diagram(null, diagram.getName());
		copy.fromTokens(new CommentStringTokenizer(diagram.getVCML()));

		// NodeReference.compareEqual checks mode, name, type and location
		// (not Diagram.compareEqual: it also compares the structure, null in the copy)
		assertTrue(Compare.isEqual(diagram.getNodeFullList(), copy.getNodeFullList()), "full nodes changed in the vcml round trip");
		assertTrue(Compare.isEqual(diagram.getNodeMoleculeList(), copy.getNodeMoleculeList()), "molecule nodes changed in the vcml round trip");
		assertTrue(Compare.isEqual(diagram.getNodeRuleList(), copy.getNodeRuleList()), "rule nodes changed in the vcml round trip");

		// the actual bug: the shared empty participant shape keeps its name and its position
		Point emptyLocation = null;
		for(NodeReference node : diagram.getNodeMoleculeList()) {
			if(node.nodeType == NodeReference.RULE_PARTICIPANT_SIGNATURE_SHORT_NODE && RuleParticipantSignature.EmptyPatternName.equals(node.getName())) {
				emptyLocation = node.location;
			}
		}
		assertNotNull(emptyLocation, "missing the empty participant shape '" + RuleParticipantSignature.EmptyPatternName + "' in the original");
		boolean bFound = false;
		for(NodeReference node : copy.getNodeMoleculeList()) {
			if(node.nodeType == NodeReference.RULE_PARTICIPANT_SIGNATURE_SHORT_NODE && RuleParticipantSignature.EmptyPatternName.equals(node.getName())) {
				assertEquals(emptyLocation, node.location, "the empty participant shape moved in the vcml round trip");
				bFound = true;
			}
		}
		assertTrue(bFound, "the empty participant shape '" + RuleParticipantSignature.EmptyPatternName + "' was lost in the vcml round trip");
	}

	/*
	 * Why the empty shape is named RuleParticipantSignature.EmptyPatternName and not "":
	 * CommentStringTokenizer drops an empty quoted string, so a "" node name is lost in the vcml round trip
	 * and fromTokens takes the following tokens as the name until 2 of them parse as x y.
	 * E.g. the 2 nodes below come back as ONE node named '269 126 RuleParticipantShortSignature MT0(Site0)'
	 * at (54, 124).
	 * If this test fails, the tokenizer now keeps "" and EmptyPatternName may no longer be needed
	 * (keep it anyway for the files and database rows already saved with it).
	 */
	@Test
	public void test_empty_name_lost_in_vcml() throws Exception {

		Diagram diagram = new Diagram(new Feature("Intracellular"), "c0");
		List<NodeReference> nodes = new ArrayList<>();
		nodes.add(new NodeReference(NodeReference.Mode.molecule, NodeReference.RULE_PARTICIPANT_SIGNATURE_SHORT_NODE, "", new Point(269, 126)));
		nodes.add(new NodeReference(NodeReference.Mode.molecule, NodeReference.RULE_PARTICIPANT_SIGNATURE_SHORT_NODE, "MT0(Site0)", new Point(54, 124)));
		diagram.setNodeReferences(nodes);

		Diagram copy = new Diagram(null, diagram.getName());
		copy.fromTokens(new CommentStringTokenizer(diagram.getVCML()));

		assertFalse(Compare.isEqual(diagram.getNodeMoleculeList(), copy.getNodeMoleculeList()), "expecting the \"\" node name to be lost in the vcml round trip");
		for(NodeReference node : copy.getNodeMoleculeList()) {
			assertNotEquals("", node.getName(), "a \"\" node name survived the vcml round trip");
		}
	}

	private static BioModel loadBioModel() throws Exception {
		BioModel bioModel;
		try (InputStream inputStream = CreationDecayModelTest.class.getResourceAsStream(ModelFileName)) {
			assertNotNull(inputStream, "resource not found: " + ModelFileName);
			bioModel = XmlHelper.XMLToBioModel(new XMLSource(IOUtils.toString(inputStream, StandardCharsets.UTF_8)));
		}
		assertNotNull(bioModel, "expecting a non-null biomodel");
		return bioModel;
	}

	// the content we expect, checked on the original and on the round trip copy
	private static void checkModel(Model model, String when) {
		ReactionStep decayReact = model.getReactionStep("decay_react");
		assertNotNull(decayReact, when + ": missing 'decay_react'");
		assertEquals(1, decayReact.getNumReactants(), when + ": 'decay_react' reactants");
		assertEquals(0, decayReact.getNumProducts(), when + ": 'decay_react' products");

		ReactionStep createReact = model.getReactionStep("create_react");
		assertNotNull(createReact, when + ": missing 'create_react'");
		assertEquals(0, createReact.getNumReactants(), when + ": 'create_react' reactants");
		assertEquals(1, createReact.getNumProducts(), when + ": 'create_react' products");

		Model.RbmModelContainer rbm = model.getRbmModelContainer();
		ReactionRule emptyRule = rbm.getReactionRule("empty_rule");
		ReactionRule decayRule = rbm.getReactionRule("decay_rule");
		ReactionRule createRule = rbm.getReactionRule("create_rule");
		assertNotNull(emptyRule, when + ": missing 'empty_rule'");
		assertNotNull(decayRule, when + ": missing 'decay_rule'");
		assertNotNull(createRule, when + ": missing 'create_rule'");

		// both sides empty: neither a creation nor a decay
		assertFalse(emptyRule.hasEmptyReactantSide(), when + ": 'empty_rule' is not a creation");
		assertFalse(emptyRule.hasEmptyProductSide(), when + ": 'empty_rule' is not a decay");
		assertTrue(decayRule.hasEmptyProductSide(), when + ": 'decay_rule' must be a decay");
		assertFalse(decayRule.hasEmptyReactantSide(), when + ": 'decay_rule' is not a creation");
		assertTrue(createRule.hasEmptyReactantSide(), when + ": 'create_rule' must be a creation");
		assertFalse(createRule.hasEmptyProductSide(), when + ": 'create_rule' is not a decay");

		// the empty side is one pattern with an empty (non-null) molecule list
		assertEquals(1, createRule.getReactantPatterns().size(), when + ": 'create_rule' reactant patterns");
		assertTrue(createRule.getReactantPattern(0).getSpeciesPattern().getMolecularTypePatterns().isEmpty(),
				when + ": 'create_rule' reactant must have no molecules");
		assertEquals(1, decayRule.getProductPatterns().size(), when + ": 'decay_rule' product patterns");
		assertTrue(decayRule.getProductPattern(0).getSpeciesPattern().getMolecularTypePatterns().isEmpty(),
				when + ": 'decay_rule' product must have no molecules");

		// the diagram keeps the shared empty participant shape under its name ("" would be lost in the database)
		Diagram diagram = model.getDiagram(model.getStructure("Intracellular"));
		boolean bFound = false;
		for(NodeReference node : diagram.getNodeMoleculeList()) {
			if(node.nodeType == NodeReference.RULE_PARTICIPANT_SIGNATURE_SHORT_NODE) {
				assertFalse(node.getName() == null || node.getName().isEmpty(), when + ": participant shape with an empty name");
				if(RuleParticipantSignature.EmptyPatternName.equals(node.getName())) {
					bFound = true;
				}
			}
		}
		assertTrue(bFound, when + ": missing the empty participant shape '" + RuleParticipantSignature.EmptyPatternName + "'");
	}
}
