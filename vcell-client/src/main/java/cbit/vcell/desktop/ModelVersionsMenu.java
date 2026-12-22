package cbit.vcell.desktop;

import org.vcell.client.versions.VersionOrder;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;

import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The versions the welcome window's entries offer behind their caret: a model's Latest and its Official versions, for
 * models that have an Official one; and the menu that lists them, where a click opens one.
 */
final class ModelVersionsMenu {
	/** How many versions the menu lists before the older ones go in a submenu. */
	static final int MAX_ITEMS = 15;
	private static final int MAX_NAME_LENGTH = 60; // characters; the tooltip has all of it

	private ModelVersionsMenu(){
	}

	/** Which model a version is of: its versions share a branch. */
	static String modelKey(VCDocumentInfo info){
		Version version = info.getVersion();
		return ModelListRenderer.getDocumentType(info) + ":" + (null == version.getBranchID() ? version.getVersionKey() : version.getBranchID());
	}

	/** Each model's versions to offer, by its {@link #modelKey}; a model with no Official version is not in it. */
	static Map<String, List<VCDocumentInfo>> versionsByModel(Collection<? extends VCDocumentInfo> infos){
		Map<String, List<VCDocumentInfo>> officialModels = new HashMap<>();
		for (VCDocumentInfo info : infos) {
			if (null != info.getVersion() && null != info.getGivenName()) officialModels.put(ModelVersionsMenu.modelKey(info), new ArrayList<>());
		}
		if (officialModels.isEmpty()) return Map.of();
		for (VCDocumentInfo info : infos) {
			if (null == info.getVersion() || null == info.getVersion().getDate()) continue;
			List<VCDocumentInfo> versions = officialModels.get(ModelVersionsMenu.modelKey(info));
			if (null != versions) versions.add(info);
		}
		officialModels.replaceAll((model, versions) -> VersionOrder.latestAndOfficial(versions));
		return officialModels;
	}

	/** The menu of these versions, Latest first; choosing one opens it. */
	static JPopupMenu create(List<VCDocumentInfo> versions, Consumer<VCDocumentInfo> opener){
		JPopupMenu menu = new JPopupMenu();
		menu.setName("ModelVersionsMenu");
		ModelVersionsMenu.addItems(menu, versions, 0, opener);
		return menu;
	}

	private static void addItems(JComponent menu, List<VCDocumentInfo> versions, int from, Consumer<VCDocumentInfo> opener){
		int to = Math.min(versions.size(), from + MAX_ITEMS);
		for (int index = from; index < to; index++) {
			VCDocumentInfo info = versions.get(index);
			JMenuItem item = new JMenuItem();
			item.putClientProperty("html.disable", Boolean.TRUE); // a name is shown as typed
			item.setText(ModelVersionsMenu.textOf(info, 0 == index));
			item.setToolTipText(ModelListRenderer.toolTipFor(info));
			item.addActionListener(event -> opener.accept(info));
			menu.add(item);
		}
		if (to == versions.size()) return;
		JMenu older = new JMenu("Older versions (" + (versions.size() - to) + ")");
		ModelVersionsMenu.addItems(older.getPopupMenu(), versions, to, opener);
		menu.add(older);
	}

	/** A version in the menu: "Latest", its name if it has one, and when it was saved. */
	static String textOf(VCDocumentInfo info, boolean latest){
		String name = info.getGivenName();
		if (null != name && MAX_NAME_LENGTH < name.length()) name = name.substring(0, MAX_NAME_LENGTH - 1).stripTrailing() + "\u2026";
		String which = null == name ? "Latest" : latest ? "Latest: " + name : name;
		return which + "  \u00B7  " + ModelListRenderer.describeDate(info.getVersion().getDate());
	}
}
