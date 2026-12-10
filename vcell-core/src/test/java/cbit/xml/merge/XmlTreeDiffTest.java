package cbit.xml.merge;

import cbit.vcell.xml.XmlHelper;
import cbit.xml.merge.XmlTreeDiff.DiffConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** What Compare Models reports for small VCML-like documents: how items are matched, and what reads as changed. */
@Tag("Fast")
public class XmlTreeDiffTest {

	@Test
	public void caseOnlyRenameIsAChange() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><LocalizedCompound Name=\"S0\" Structure=\"c0\"/></Model>",
				"<Model><LocalizedCompound Name=\"s0\" Structure=\"c0\"/></Model>");
		NodeInfo species = XmlTreeDiffTest.onlyChild(root, "LocalizedCompound");
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(species, "Name"), "S0", "s0");
		Assertions.assertEquals(NodeInfo.STATUS_PROBLEM, root.getStatus());
	}

	@Test
	public void renameKeepingItsKeyIsOneAlteredItem() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><LocalizedCompound Name=\"s0\" Structure=\"c0\" KeyValue=\"5\"/>"
						+ "<LocalizedCompound Name=\"s1\" Structure=\"c1\" KeyValue=\"6\"/></Model>",
				"<Model><LocalizedCompound Name=\"s0_renamed\" Structure=\"c1\" KeyValue=\"5\"/>"
						+ "<LocalizedCompound Name=\"s1\" Structure=\"c1\" KeyValue=\"6\"/></Model>");
		List<NodeInfo> species = XmlTreeDiffTest.children(root, "LocalizedCompound");
		Assertions.assertEquals(2, species.size(), "a renamed item is not split into removed and new");
		NodeInfo renamed = species.stream().filter(node -> NodeInfo.STATUS_PROBLEM == node.getStatus()).findFirst().orElseThrow();
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(renamed, "Name"), "s0", "s0_renamed");
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(renamed, "Structure"), "c0", "c1");
	}

	@Test
	public void renameOfTheOnlyLookAlikeIsOneAlteredItem() throws Exception {
		// an item added since the last save has no key: it pairs when it is the one candidate and mostly the same
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><LocalizedCompound Name=\"s0\" CompoundRef=\"s0\" Structure=\"c0\" OverrideName=\"true\"/></Model>",
				"<Model><LocalizedCompound Name=\"s0_renamed\" CompoundRef=\"s0\" Structure=\"c0\" OverrideName=\"true\"/></Model>");
		NodeInfo species = XmlTreeDiffTest.onlyChild(root, "LocalizedCompound");
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(species, "Name"), "s0", "s0_renamed");
	}

	@Test
	public void unrelatedRemovalAndAdditionStayApart() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><LocalizedCompound Name=\"a\" CompoundRef=\"a\" Structure=\"c0\" OverrideName=\"true\"/></Model>",
				"<Model><LocalizedCompound Name=\"b\" CompoundRef=\"b\" Structure=\"m0\" OverrideName=\"false\"/></Model>");
		List<NodeInfo> species = XmlTreeDiffTest.children(root, "LocalizedCompound");
		Assertions.assertEquals(2, species.size());
		Assertions.assertEquals(NodeInfo.STATUS_REMOVED, species.get(0).getStatus());
		Assertions.assertEquals(NodeInfo.STATUS_NEW, species.get(1).getStatus());
	}

	@Test
	public void renameOfTheOneNameOnlyItemLeftIsOneAlteredItem() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Math><StochasticVolumeVariable Name=\"a\"/><StochasticVolumeVariable Name=\"s0\"/></Math>",
				"<Math><StochasticVolumeVariable Name=\"a\"/><StochasticVolumeVariable Name=\"s0_renamed\"/></Math>");
		List<NodeInfo> variables = XmlTreeDiffTest.children(root, "StochasticVolumeVariable");
		Assertions.assertEquals(2, variables.size());
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(variables.get(1), "Name"), "s0", "s0_renamed");
	}

	@Test
	public void nameOnlyItemsStayApartWhenTheyCouldPairEitherWay() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Math><StochasticVolumeVariable Name=\"a\"/><StochasticVolumeVariable Name=\"b\"/></Math>",
				"<Math><StochasticVolumeVariable Name=\"c\"/><StochasticVolumeVariable Name=\"d\"/></Math>");
		Assertions.assertEquals(4, XmlTreeDiffTest.children(root, "StochasticVolumeVariable").size());
	}

	@Test
	public void renameKeepingItsTextIsOneAlteredItem() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Math><VariableInitialCount Name=\"s0\">s0_init</VariableInitialCount><VariableInitialCount Name=\"s1\">s1_init</VariableInitialCount></Math>",
				"<Math><VariableInitialCount Name=\"s0_renamed\">s0_init</VariableInitialCount><VariableInitialCount Name=\"s1\">s1_init</VariableInitialCount></Math>");
		Assertions.assertEquals(2, XmlTreeDiffTest.children(root, "VariableInitialCount").size());
	}

	@Test
	public void attributesPairByNameWhateverTheirOrder() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><X Name=\"a\" Structure=\"c0\" Other=\"1\"/></Model>",
				"<Model><X Name=\"a\" Other=\"2\" Structure=\"c1\"/></Model>");
		NodeInfo element = XmlTreeDiffTest.onlyChild(root, "X");
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(element, "Structure"), "c0", "c1");
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(element, "Other"), "1", "2");
		Assertions.assertEquals(3, element.getChildCount(), "no attribute is left over as removed or new");
	}

	@Test
	public void sameAttributesInAnotherOrderAreTheSame() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><X Name=\"a\" Structure=\"c0\" Other=\"1\"/></Model>",
				"<Model><X Other=\"1\" Name=\"a\" Structure=\"c0\"/></Model>");
		Assertions.assertEquals(NodeInfo.STATUS_NORMAL, root.getStatus());
	}

	@Test
	public void oneOfTwoReactionsEdited() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><SimpleReaction Name=\"r0\" Structure=\"c0\" FluxOption=\"a\"/>"
						+ "<SimpleReaction Name=\"r1\" Structure=\"c0\" FluxOption=\"a\"/></Model>",
				"<Model><SimpleReaction Name=\"r0\" Structure=\"c0\" FluxOption=\"b\"/>"
						+ "<SimpleReaction Name=\"r1\" Structure=\"c0\" FluxOption=\"a\"/></Model>");
		List<NodeInfo> reactions = XmlTreeDiffTest.children(root, "SimpleReaction");
		Assertions.assertEquals(2, reactions.size());
		NodeInfo edited = reactions.stream().filter(node -> NodeInfo.STATUS_PROBLEM == node.getStatus()).findFirst().orElseThrow();
		Assertions.assertEquals("r0", XmlTreeDiffTest.child(edited, "Name").getValue());
		XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(edited, "FluxOption"), "a", "b");
	}

	@Test
	public void bothReactionsEditedStillPairByName() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><SimpleReaction Name=\"r0\" Structure=\"c0\" FluxOption=\"a\"/>"
						+ "<SimpleReaction Name=\"r1\" Structure=\"c0\" FluxOption=\"a\"/></Model>",
				"<Model><SimpleReaction Name=\"r0\" Structure=\"c1\" FluxOption=\"b\"/>"
						+ "<SimpleReaction Name=\"r1\" Structure=\"c1\" FluxOption=\"b\"/></Model>");
		List<NodeInfo> reactions = XmlTreeDiffTest.children(root, "SimpleReaction");
		Assertions.assertEquals(2, reactions.size());
		for (NodeInfo reaction : reactions) XmlTreeDiffTest.assertChanged(XmlTreeDiffTest.child(reaction, "FluxOption"), "a", "b");
	}

	@Test
	public void changedTextIsAChange() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><Parameter Name=\"k\">1.0</Parameter></Model>",
				"<Model><Parameter Name=\"k\">2.0</Parameter></Model>");
		NodeInfo parameter = XmlTreeDiffTest.onlyChild(root, "Parameter");
		Assertions.assertTrue(parameter instanceof ChangedNodeInfo);
		Assertions.assertEquals("2.0", ((ChangedNodeInfo) parameter).getModified());
	}

	@Test
	public void keyOfARemovedItemIsRemovedToo() throws Exception {
		NodeInfo root = XmlTreeDiffTest.compare(
				"<Model><LocalizedCompound Name=\"a\" Structure=\"c0\" KeyValue=\"5\"><Version Name=\"a\" KeyValue=\"7\"/></LocalizedCompound>"
						+ "<LocalizedCompound Name=\"b\" Structure=\"c1\" KeyValue=\"6\"/></Model>",
				"<Model><LocalizedCompound Name=\"b\" Structure=\"c1\" KeyValue=\"6\"/></Model>");
		NodeInfo removed = XmlTreeDiffTest.children(root, "LocalizedCompound").stream()
				.filter(node -> NodeInfo.STATUS_REMOVED == node.getStatus()).findFirst().orElseThrow();
		Assertions.assertEquals(NodeInfo.STATUS_REMOVED, XmlTreeDiffTest.child(removed, "KeyValue").getStatus());
		Assertions.assertEquals(NodeInfo.STATUS_REMOVED, XmlTreeDiffTest.child(removed, "Version").getStatus());
	}

	private static NodeInfo compare(String baseline, String modified) throws Exception {
		return XmlHelper.compareMerge(baseline, modified, DiffConfiguration.COMPARE_DOCS_OTHER, true).getMergedRootNode();
	}

	private static List<NodeInfo> children(NodeInfo parent, String name){
		List<NodeInfo> children = new ArrayList<>();
		for (int index = 0; index < parent.getChildCount(); index++) {
			NodeInfo child = (NodeInfo) parent.getChildAt(index);
			if (name.equals(child.getName())) children.add(child);
		}
		return children;
	}

	private static NodeInfo child(NodeInfo parent, String name){
		List<NodeInfo> children = XmlTreeDiffTest.children(parent, name);
		Assertions.assertEquals(1, children.size(), "one " + name + " under " + parent.getName());
		return children.get(0);
	}

	private static NodeInfo onlyChild(NodeInfo parent, String name){
		Assertions.assertEquals(1, XmlTreeDiffTest.children(parent, name).size(), "one " + name + ", not a removed one and a new one");
		return XmlTreeDiffTest.child(parent, name);
	}

	private static void assertChanged(NodeInfo node, String baseline, String modified){
		Assertions.assertTrue(node instanceof ChangedNodeInfo, node.getName() + " is altered, not " + node.getStatus());
		Assertions.assertEquals(baseline, node.getValue());
		Assertions.assertEquals(modified, ((ChangedNodeInfo) node).getModified());
	}
}
