package cbit.xml.merge.gui;

import cbit.xml.merge.ChangedNodeInfo;
import cbit.xml.merge.NodeInfo;
import cbit.xml.merge.gui.SideBySideDiffView.Side;
import org.jdom2.Attribute;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Fast")
public class SideBySideDiffViewTest {

	@Test
	public void changedValueShowsEachModelsOwn(){
		NodeInfo changed = new ChangedNodeInfo(new Attribute("Name", "s0"), new Attribute("Name", "s0_renamed"));
		Assertions.assertEquals("s0", SideBySideDiffView.valueIn(Side.BASELINE, changed));
		Assertions.assertEquals("s0_renamed", SideBySideDiffView.valueIn(Side.MODIFIED, changed));
	}

	@Test
	public void newItemIsOnlyInTheModifiedModel(){
		NodeInfo added = new NodeInfo("Name", "s2", NodeInfo.STATUS_NEW, true);
		Assertions.assertTrue(SideBySideDiffView.isMissingIn(Side.BASELINE, added));
		Assertions.assertFalse(SideBySideDiffView.isMissingIn(Side.MODIFIED, added));
		Assertions.assertEquals("", SideBySideDiffView.valueIn(Side.BASELINE, added));
		Assertions.assertEquals("s2", SideBySideDiffView.valueIn(Side.MODIFIED, added));
	}

	@Test
	public void unchangedItemInsideARemovedOneIsMissingToo(){
		NodeInfo removed = new NodeInfo("LocalizedCompound", null, NodeInfo.STATUS_REMOVED, false);
		NodeInfo keyValue = new NodeInfo("KeyValue", "300054444", NodeInfo.STATUS_NORMAL, true);
		removed.add(keyValue);
		Assertions.assertTrue(SideBySideDiffView.isMissingIn(Side.MODIFIED, keyValue));
		Assertions.assertFalse(SideBySideDiffView.isMissingIn(Side.BASELINE, keyValue));
		Assertions.assertEquals("", SideBySideDiffView.valueIn(Side.MODIFIED, keyValue));
		Assertions.assertEquals("300054444", SideBySideDiffView.valueIn(Side.BASELINE, keyValue));
	}

	@Test
	public void unchangedItemShowsTheSameValueOnBothSides(){
		NodeInfo same = new NodeInfo("Structure", "c0", NodeInfo.STATUS_NORMAL, true);
		Assertions.assertEquals("c0", SideBySideDiffView.valueIn(Side.BASELINE, same));
		Assertions.assertEquals("c0", SideBySideDiffView.valueIn(Side.MODIFIED, same));
		Assertions.assertEquals("", SideBySideDiffView.valueIn(Side.BASELINE, null));
	}
}
