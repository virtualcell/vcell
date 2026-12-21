package cbit.xml.merge.gui;

import cbit.xml.merge.NodeInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import javax.swing.tree.DefaultTreeModel;

@Tag("Fast")
public class DifferencesTreeModelTest {

	// vcml > Model > { Name, Compound(same) > Name, LocalizedCompound(problem) > { Name, Structure(new) },
	//                  LocalizedCompound(removed) > { Name, KeyValue(normal) } }
	private final NodeInfo root = DifferencesTreeModelTest.element("vcml", NodeInfo.STATUS_PROBLEM);
	private final NodeInfo model = DifferencesTreeModelTest.element("Model", NodeInfo.STATUS_PROBLEM);
	private final NodeInfo modelName = DifferencesTreeModelTest.attribute("Name", "model", NodeInfo.STATUS_NORMAL);
	private final NodeInfo sameCompound = DifferencesTreeModelTest.element("Compound", NodeInfo.STATUS_NORMAL);
	private final NodeInfo changedSpecies = DifferencesTreeModelTest.element("LocalizedCompound", NodeInfo.STATUS_PROBLEM);
	private final NodeInfo changedSpeciesName = DifferencesTreeModelTest.attribute("Name", "s1", NodeInfo.STATUS_NORMAL);
	private final NodeInfo newStructure = DifferencesTreeModelTest.attribute("Structure", "c1", NodeInfo.STATUS_NEW);
	private final NodeInfo removedSpecies = DifferencesTreeModelTest.element("LocalizedCompound", NodeInfo.STATUS_REMOVED);
	private final NodeInfo removedKey = DifferencesTreeModelTest.attribute("KeyValue", "300054444", NodeInfo.STATUS_NORMAL);

	public DifferencesTreeModelTest(){
		this.root.add(this.model);
		this.model.add(this.modelName);
		this.model.add(this.sameCompound);
		this.sameCompound.add(DifferencesTreeModelTest.attribute("Name", "s1", NodeInfo.STATUS_NORMAL));
		this.model.add(this.changedSpecies);
		this.changedSpecies.add(this.changedSpeciesName);
		this.changedSpecies.add(this.newStructure);
		this.model.add(this.removedSpecies);
		this.removedSpecies.add(DifferencesTreeModelTest.attribute("Name", "s0", NodeInfo.STATUS_REMOVED));
		this.removedSpecies.add(this.removedKey);
	}

	@Test
	public void everythingShowsUntilAskedOtherwise(){
		DifferencesTreeModel shown = new DifferencesTreeModel(new DefaultTreeModel(this.root));
		Assertions.assertEquals(4, shown.getChildCount(this.model));
		Assertions.assertEquals(1, shown.getChildCount(this.sameCompound));
	}

	@Test
	public void onlyDifferencesKeepsWhatDiffersAndNamesIt(){
		DifferencesTreeModel shown = new DifferencesTreeModel(new DefaultTreeModel(this.root));
		shown.setOnlyDifferences(true);
		// the model's own Name stays to say which model; the unchanged compound goes
		Assertions.assertEquals(3, shown.getChildCount(this.model));
		Assertions.assertEquals(this.modelName, shown.getChild(this.model, 0));
		Assertions.assertEquals(-1, shown.getIndexOfChild(this.model, this.sameCompound));
		// a changed species keeps its Name beside what changed
		Assertions.assertEquals(2, shown.getChildCount(this.changedSpecies));
		// all of a removed species shows, even what the comparison marked unchanged inside it
		Assertions.assertEquals(2, shown.getChildCount(this.removedSpecies));
		Assertions.assertTrue(shown.isShown(this.removedKey));
	}

	@Test
	public void followsChangesToTheComparison(){
		DefaultTreeModel diffModel = new DefaultTreeModel(this.root);
		DifferencesTreeModel shown = new DifferencesTreeModel(diffModel);
		shown.setOnlyDifferences(true);
		Assertions.assertEquals(3, shown.getChildCount(this.model));
		diffModel.removeNodeFromParent(this.removedSpecies);
		Assertions.assertEquals(2, shown.getChildCount(this.model));
	}

	private static NodeInfo element(String name, int status){
		return new NodeInfo(name, null, status, false);
	}

	private static NodeInfo attribute(String name, String value, int status){
		return new NodeInfo(name, value, status, true);
	}
}
