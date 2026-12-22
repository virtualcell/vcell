package cbit.vcell.desktop;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** Which versions a welcome window entry's caret offers, and the menu that lists them. */
@Tag("Fast")
public class ModelVersionsMenuTest {

	private static BioModelInfo version(int branch, long key, String givenName){
		Version version = new Version(new KeyValue(String.valueOf(key)), "Model " + branch, new User("me", new KeyValue("1")),
				new GroupAccessNone(), null, BigDecimal.valueOf(branch), new Date(1_700_000_000_000L), VersionFlag.Current, null);
		BioModelInfo info = new BioModelInfo(version, (String) null, null);
		info.setGivenName(givenName);
		return info;
	}

	@Test
	public void offersLatestAndTheOfficialVersionsOfModelsThatHaveOne(){
		BioModelInfo first = ModelVersionsMenuTest.version(1, 10, "First");
		BioModelInfo backup = ModelVersionsMenuTest.version(1, 11, null);
		BioModelInfo second = ModelVersionsMenuTest.version(1, 12, "Second");
		BioModelInfo latest = ModelVersionsMenuTest.version(1, 13, null);
		BioModelInfo officialLatest = ModelVersionsMenuTest.version(2, 20, "Submitted");
		BioModelInfo onlyBackups = ModelVersionsMenuTest.version(3, 30, null);
		Map<String, List<VCDocumentInfo>> offered = ModelVersionsMenu.versionsByModel(List.of(first, backup, second, latest, officialLatest, onlyBackups));
		Assertions.assertEquals(List.of(latest, second, first), offered.get(ModelVersionsMenu.modelKey(first)), "Latest counts though it has no name");
		Assertions.assertEquals(List.of(officialLatest), offered.get(ModelVersionsMenu.modelKey(officialLatest)), "Latest is not counted twice");
		Assertions.assertFalse(offered.containsKey(ModelVersionsMenu.modelKey(onlyBackups)), "no Official version, no caret");
	}

	@Test
	public void choosingAVersionOpensThatVersion(){
		BioModelInfo latest = ModelVersionsMenuTest.version(1, 13, null);
		BioModelInfo figure = ModelVersionsMenuTest.version(1, 10, "<b>Figure 3</b>");
		List<VCDocumentInfo> opened = new ArrayList<>();
		JPopupMenu menu = ModelVersionsMenu.create(List.of(latest, figure), opened::add);
		Assertions.assertTrue(((JMenuItem) menu.getComponent(0)).getText().startsWith("Latest"));
		JMenuItem second = (JMenuItem) menu.getComponent(1);
		Assertions.assertTrue(second.getText().startsWith("<b>Figure 3</b>"), "the name as typed");
		Assertions.assertEquals(Boolean.TRUE, second.getClientProperty("html.disable"));
		second.doClick(0);
		Assertions.assertEquals(List.of(figure), opened);
	}

	@Test
	public void aLongHistoryGoesInASubmenuWithNothingLeftOut(){
		List<VCDocumentInfo> versions = new ArrayList<>();
		for (int key = 40; key > 0; key--) versions.add(ModelVersionsMenuTest.version(1, key, "Version " + key));
		JPopupMenu menu = ModelVersionsMenu.create(versions, info -> {});
		Assertions.assertEquals(ModelVersionsMenu.MAX_ITEMS + 1, menu.getComponentCount());
		JMenu older = (JMenu) menu.getComponent(ModelVersionsMenu.MAX_ITEMS);
		Assertions.assertEquals("Older versions (25)", older.getText());
		JMenu oldest = (JMenu) older.getMenuComponent(ModelVersionsMenu.MAX_ITEMS);
		Assertions.assertEquals(10, oldest.getMenuComponentCount());
	}
}
