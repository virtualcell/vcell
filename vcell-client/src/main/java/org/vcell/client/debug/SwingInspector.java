/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.client.debug;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.awt.event.FocusListener;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Supplier;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.JTextField;
import javax.swing.MenuSelectionManager;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import cbit.vcell.geometry.gui.HistogramPanel;
import cbit.vcell.mapping.SimulationContext;

/**
 * Read-only (mostly) introspection of the live Swing UI, intended to give an
 * automated agent / developer a text and pixel view of the running application
 * without a running debugger.
 *
 * <p>This is the Swing analog of a browser's DOM + accessibility tree. Every
 * node in {@link #dumpWindowsJson()} carries a stable {@code path} selector
 * (e.g. {@code "0/3/2"} = window 0, child 3, child 2) that can be handed back to
 * {@link #findByPath(String)} / {@link #click(String)} to drive the component.
 *
 * <p>All AWT/Swing state is read on the Event Dispatch Thread; callers may be on
 * any thread. Enabled only via {@link SwingDebugBridge}; has no effect in a
 * normal production launch.
 */
public final class SwingInspector {

	private static final int MAX_TEXT = 200;
	private static final int MAX_TABLE_ROWS = 25;
	private static final int MAX_TABLE_COLS = 15;
	private static final int MAX_LIST_ITEMS = 50;
	private static final int MAX_TREE_ROWS = 100;

	// ---------------------------------------------------------------------
	// Stable component registry: each component seen in a tree/window dump is
	// assigned a stable id ("c0", "c1", ...) so callers can reference it in
	// later requests without re-resolving a fragile path selector. Non-invasive
	// (does not touch Component.getName(), which VCell uses itself). Ids persist
	// for the session; a stale id whose component is gone just fails the action.
	// ---------------------------------------------------------------------
	private static final Object REGISTRY_LOCK = new Object();
	private static final java.util.Map<Component, String> idByComponent = new java.util.IdentityHashMap<>();
	private static final java.util.Map<String, Component> componentById = new java.util.HashMap<>();
	private static int idSeq = 0;

	/** @return a stable id for the component, assigning one on first sighting. */
	static String idFor(Component c) {
		synchronized (REGISTRY_LOCK) {
			String id = idByComponent.get(c);
			if (id == null) {
				id = "c" + (idSeq++);
				idByComponent.put(c, id);
				componentById.put(id, c);
			}
			return id;
		}
	}

	/** @return the component previously registered under this id, or null. */
	public static Component findById(String id) {
		synchronized (REGISTRY_LOCK) {
			return componentById.get(id);
		}
	}

	private SwingInspector() {
	}

	// ---------------------------------------------------------------------
	// Window enumeration
	// ---------------------------------------------------------------------

	/**
	 * @return the showing top-level windows, in a stable order (AWT creation
	 *         order). Index into this list is the first segment of a node path.
	 */
	public static List<Window> showingWindows() {
		return onEdt(() -> {
			List<Window> out = new ArrayList<>();
			for (Window w : Window.getWindows()) {
				if (w.isShowing()) {
					out.add(w);
				}
			}
			return out;
		});
	}

	// ---------------------------------------------------------------------
	// Tree serialization
	// ---------------------------------------------------------------------

	/** @return a JSON array of the full component tree of every showing window. */
	public static String dumpWindowsJson() {
		return dumpWindowsJson(Integer.MAX_VALUE);
	}

	/**
	 * @param maxDepth maximum component nesting depth to emit (root window = depth 0)
	 * @return a JSON array of the component tree of every showing window
	 */
	public static String dumpWindowsJson(final int maxDepth) {
		return onEdt(() -> {
			List<Window> windows = new ArrayList<>();
			for (Window w : Window.getWindows()) {
				if (w.isShowing()) {
					windows.add(w);
				}
			}
			StringBuilder sb = new StringBuilder(4096);
			sb.append('[');
			for (int i = 0; i < windows.size(); i++) {
				if (i > 0) {
					sb.append(',');
				}
				appendNode(sb, windows.get(i), Integer.toString(i), 0, maxDepth);
			}
			sb.append(']');
			return sb.toString();
		});
	}

	private static void appendNode(StringBuilder sb, Component c, String path, int depth, int maxDepth) {
		appendNode(sb, c, path, depth, maxDepth, false);
	}

	/** @param showingOnly leave out children that are not showing (and so everything under them) */
	static void appendNode(StringBuilder sb, Component c, String path, int depth, int maxDepth, boolean showingOnly) {
		sb.append('{');
		if (path != null) {
			kv(sb, "path", path);
			comma(sb);
		}
		kv(sb, "id", idFor(c));
		comma(sb);
		kv(sb, "class", c.getClass().getName());

		String name = c.getName();
		if (name != null && !name.isEmpty()) {
			comma(sb);
			kv(sb, "name", name);
		}
		String text = textOf(c);
		if (text != null && !text.isEmpty()) {
			comma(sb);
			kv(sb, "text", truncate(text));
		}
		if (c instanceof JComponent) {
			String tip = ((JComponent) c).getToolTipText();
			if (tip != null && !tip.isEmpty()) {
				comma(sb);
				kv(sb, "tooltip", tip);
			}
		}
		comma(sb);
		raw(sb, "visible", c.isVisible());
		comma(sb);
		raw(sb, "showing", c.isShowing());
		comma(sb);
		raw(sb, "enabled", c.isEnabled());
		if (c instanceof AbstractButton) {
			comma(sb);
			raw(sb, "selected", ((AbstractButton) c).isSelected());
		}

		Rectangle b = c.getBounds();
		sb.append(",\"bounds\":{\"x\":").append(b.x)
				.append(",\"y\":").append(b.y)
				.append(",\"w\":").append(b.width)
				.append(",\"h\":").append(b.height).append('}');

		appendTypeSpecific(sb, c);

		if (c instanceof Container && depth < maxDepth) {
			Component[] kids = ((Container) c).getComponents();
			boolean any = false;
			for (int i = 0; i < kids.length; i++) {
				if (showingOnly && !kids[i].isShowing()) {
					continue;
				}
				sb.append(any ? "," : ",\"children\":[");
				any = true;
				appendNode(sb, kids[i], path == null ? null : path + '/' + i, depth + 1, maxDepth, showingOnly);
			}
			if (any) {
				sb.append(']');
			}
		}
		sb.append('}');
	}

	static String textOf(Component c) {
		if (c instanceof AbstractButton) {
			return ((AbstractButton) c).getText();
		}
		if (c instanceof JLabel) {
			return ((JLabel) c).getText();
		}
		if (c instanceof JTextComponent) {
			return ((JTextComponent) c).getText();
		}
		if (c instanceof JFrame) {
			return ((JFrame) c).getTitle();
		}
		if (c instanceof JDialog) {
			return ((JDialog) c).getTitle();
		}
		return null;
	}

	/**
	 * Emit compact structural detail for content-bearing widgets that the plain
	 * component hierarchy does not otherwise reveal: tabbed-pane tab titles,
	 * combo/list selection, and table cell values (capped).
	 */
	private static void appendTypeSpecific(StringBuilder sb, Component c) {
		if (c instanceof Window) {
			// Window ownership and iconified state, so a scenario script can assert on the
			// two things that actually decide whether a user can get a window out of the way:
			//   owner     - an OWNED window is held above its owner by the OS and gets no
			//               taskbar/dock button of its own.
			//   canIconify- only a Frame has an iconified state at all; a Dialog cannot be
			//               minimized, however much the user would like to.
			Window w = (Window) c;
			Window owner = w.getOwner();
			comma(sb);
			if (owner == null) {
				sb.append("\"owner\":null");
			} else {
				kv(sb, "owner", nz(textOf(owner)));
			}
			comma(sb);
			raw(sb, "canIconify", c instanceof Frame);
			if (c instanceof Frame) {
				comma(sb);
				raw(sb, "iconified", (((Frame) c).getExtendedState() & Frame.ICONIFIED) != 0);
			}
		}
		if (c instanceof JTabbedPane) {
			JTabbedPane tp = (JTabbedPane) c;
			sb.append(",\"tabs\":{\"selected\":").append(tp.getSelectedIndex()).append(",\"titles\":[");
			for (int i = 0; i < tp.getTabCount(); i++) {
				if (i > 0) {
					sb.append(',');
				}
				sb.append('"').append(escape(nz(tp.getTitleAt(i)))).append('"');
			}
			sb.append("]}");
		} else if (c instanceof JComboBox) {
			JComboBox<?> cb = (JComboBox<?>) c;
			sb.append(",\"combo\":{\"selectedIndex\":").append(cb.getSelectedIndex());
			String sel = comboItemText(cb, cb.getSelectedIndex());
			sb.append(",\"selectedItem\":\"")
					.append(escape(truncate(sel != null ? sel : String.valueOf(cb.getSelectedItem()))))
					.append('"');
			sb.append(",\"itemCount\":").append(cb.getItemCount());
			// The items themselves, so a caller can see what is selectable rather than
			// guessing an index: these are the drop-downs the tutorials name by label
			// ("select General", "select IDA"), never by position.
			sb.append(",\"items\":[");
			for (int i = 0; i < cb.getItemCount(); i++) {
				if (i > 0) {
					sb.append(',');
				}
				String label = comboItemText(cb, i);
				sb.append('"')
						.append(escape(truncate(label != null ? label : String.valueOf(cb.getItemAt(i)))))
						.append('"');
			}
			sb.append("]}");
		} else if (c instanceof JList) {
			JList<?> jl = (JList<?>) c;
			int size = jl.getModel().getSize();
			sb.append(",\"list\":{\"size\":").append(size).append(",\"selectedIndices\":[");
			int[] sel = jl.getSelectedIndices();
			for (int i = 0; i < sel.length; i++) {
				if (i > 0) {
					sb.append(',');
				}
				sb.append(sel[i]);
			}
			sb.append("],\"items\":[");
			int shown = Math.min(size, MAX_LIST_ITEMS);
			for (int i = 0; i < shown; i++) {
				if (i > 0) {
					sb.append(',');
				}
				// What the item DISPLAYS, not its toString(): selectList matches on the
				// rendered text, so a dump that showed the model object would name items
				// that cannot then be selected. The Add Link site lists are exactly this -
				// they render a site's name where toString() gives "name~state".
				sb.append('"').append(escape(truncate(nz(listItemText(jl, i))))).append('"');
			}
			sb.append("],\"truncated\":").append(size > shown);
			List<Integer> checked = checkedIndices(jl);
			if (checked != null) {
				sb.append(",\"checked\":").append(checked.toString().replace(" ", ""));
			}
			sb.append('}');
		} else if (c instanceof JTable) {
			appendTable(sb, (JTable) c);
		} else if (c instanceof JTree) {
			appendTree(sb, (JTree) c);
		} else if (c instanceof JMenu) {
			// popup contents are not in the component hierarchy until shown;
			// serialize them statically so menus are discoverable without popups
			sb.append(",\"menuItems\":");
			appendMenuItems(sb, (JMenu) c, 0);
		}
	}

	private static final int MAX_MENU_DEPTH = 5;

	private static void appendMenuItems(StringBuilder sb, JMenu menu, int depth) {
		sb.append('[');
		for (int i = 0; i < menu.getItemCount(); i++) {
			if (i > 0) {
				sb.append(',');
			}
			JMenuItem item = menu.getItem(i);
			if (item == null) {
				sb.append("{\"separator\":true}");
				continue;
			}
			sb.append('{');
			kv(sb, "text", nz(item.getText()));
			comma(sb);
			kv(sb, "id", idFor(item));
			comma(sb);
			raw(sb, "enabled", item.isEnabled());
			if (item.getAccelerator() != null) {
				comma(sb);
				kv(sb, "accelerator", String.valueOf(item.getAccelerator()));
			}
			if (item instanceof JMenu && depth < MAX_MENU_DEPTH) {
				sb.append(",\"items\":");
				appendMenuItems(sb, (JMenu) item, depth + 1);
			}
			sb.append('}');
		}
		sb.append(']');
	}

	/**
	 * The text a {@link JTree} row actually displays.
	 *
	 * <p>A node's {@code toString()} is useless in VCell: its database trees hold domain
	 * objects and render them through a custom {@link javax.swing.tree.TreeCellRenderer},
	 * so the raw value serializes as {@code PublicationInfo@415f5f4f} while the user sees
	 * "Lee 2026 Systems-level consequences…". Ask the renderer what it would paint, so a
	 * driver reads the same labels a person does.
	 *
	 * <p>Falls back through {@link JTree#convertValueToText} (honoured by trees that
	 * override it instead of supplying a renderer) to {@code toString()}, and never
	 * propagates a renderer's exception — a renderer that assumes a paint context must
	 * not break the whole tree dump.
	 */
	/** The text a JTree row displays, for a caller that has only the row number. */
	static String rowText(JTree tree, int row) {
		javax.swing.tree.TreePath path = tree.getPathForRow(row);
		return (path == null) ? null : treeRowText(tree, row, path);
	}

	private static String treeRowText(JTree tree, int row, javax.swing.tree.TreePath path) {
		Object value = path.getLastPathComponent();
		boolean selected = tree.isRowSelected(row);
		boolean expanded = tree.isExpanded(row);
		boolean leaf = tree.getModel().isLeaf(value);

		javax.swing.tree.TreeCellRenderer renderer = tree.getCellRenderer();
		if (renderer != null) {
			try {
				Component rendered = renderer.getTreeCellRendererComponent(
						tree, value, selected, expanded, leaf, row, false);
				String text = renderedText(rendered);
				if (text != null && !text.isEmpty()) {
					return stripHtml(text);
				}
			} catch (RuntimeException e) {
				// fall through to the plainer forms below
			}
		}
		try {
			String converted = tree.convertValueToText(value, selected, expanded, leaf, row, false);
			if (converted != null && !converted.isEmpty()) {
				return stripHtml(converted);
			}
		} catch (RuntimeException e) {
			// fall through
		}
		return String.valueOf(value);
	}



	/** Renderer host for {@link #comboItemText}; a renderer needs a JList to draw into. */
	private static final JList<Object> COMBO_RENDER_HOST = new JList<>();

	/**
	 * What a combo-box item DISPLAYS, as opposed to what its value is.
	 *
	 * <p>Third time this distinction has mattered, after tree rows and table cells, and for
	 * the same reason: these combos hold live model objects. The New Reaction dialog's
	 * structure chooser installs a renderer that shows {@code Structure.getName()} - "Cyt",
	 * "NM", "Nuc" - while the raw values stringify as {@code Feature@45e36fb5(name=Cyt)}.
	 * Matching on the raw form means a caller cannot say "Nuc", which is the only name for
	 * it a person or a tutorial would use.
	 */
	static String comboItemText(JComboBox<?> cb, int index) {
		if (index < 0 || index >= cb.getItemCount()) {
			return null;
		}
		Object value = cb.getItemAt(index);
		ListCellRenderer<? super Object> renderer = castRenderer(cb);
		if (renderer != null) {
			try {
				Component rendered = renderer.getListCellRendererComponent(
						COMBO_RENDER_HOST, value, index, false, false);
				String text = renderedText(rendered);
				if (text != null && !text.isEmpty()) {
					return stripHtml(text);
				}
			} catch (RuntimeException e) {
				// a renderer that cannot draw out of context; fall through to the raw value
			}
		}
		return (value == null) ? null : String.valueOf(value);
	}

	@SuppressWarnings("unchecked")
	private static ListCellRenderer<? super Object> castRenderer(JComboBox<?> cb) {
		return (ListCellRenderer<? super Object>) cb.getRenderer();
	}

	/**
	 * What a table cell DISPLAYS, as opposed to what its model value is.
	 *
	 * <p>The distinction matters for exactly the same reason it does for a tree row. The
	 * VCell editor tables hold live model objects, so {@code getValueAt} on the structure
	 * mapping table returns a {@code Structure}, whose {@code toString} is
	 * {@code Feature@4d973a55(name=EC)} - carrying an identity hash that is different on
	 * every launch. Storing that in a recording makes the row unfindable on replay, which
	 * silently degrades to "use the index I saw last time". The renderer shows "EC".
	 */
	static String cellText(JTable table, int row, int column) {
		if (row < 0 || row >= table.getRowCount()
				|| column < 0 || column >= table.getColumnCount()) {
			return null;
		}
		try {
			Component rendered = table.prepareRenderer(
					table.getCellRenderer(row, column), row, column);
			String text = renderedText(rendered);
			if (text != null && !text.isEmpty()) {
				return stripHtml(text);
			}
		} catch (RuntimeException e) {
			// a renderer that cannot paint out of context; fall through to the raw value
		}
		Object value = table.getValueAt(row, column);
		return (value == null) ? null : String.valueOf(value);
	}

	/**
	 * What the row IS, as opposed to what it says.
	 *
	 * <p>VCell's trees carry domain objects, and the rendered label often does not identify
	 * them: four applications called Application0/2 and two copies say nothing about being
	 * NFSim, SpringSaLaD, ODE or PDE, and only the row's icon distinguishes them on screen.
	 * The model knows exactly, so report it rather than making a caller guess from an icon
	 * or from which tabs happen to appear.
	 *
	 * <p>Read through {@link SimulationContext} directly. This class lives in
	 * {@code vcell-client}, which already depends on the biology model, so naming the type
	 * costs nothing a reflective lookup would have saved - and it gets compiler checking,
	 * so renaming {@code getApplicationType} or the enum breaks the build here rather than
	 * silently emptying a field at runtime.
	 */
	private static void appendUserObject(StringBuilder sb, javax.swing.tree.TreePath path) {
		Object node = path.getLastPathComponent();
		Object userObject = node;
		if (node instanceof javax.swing.tree.DefaultMutableTreeNode) {
			userObject = ((javax.swing.tree.DefaultMutableTreeNode) node).getUserObject();
		}
		if (userObject == null) {
			return;
		}
		sb.append(",\"userType\":\"").append(escape(userObject.getClass().getSimpleName())).append('"');
		String appType = applicationTypeOf(path);
		if (appType != null) {
			sb.append(",\"applicationType\":\"").append(escape(appType)).append('"');
		}
	}

	/** @return the row's application type, or null if the row is not an application. */
	private static String applicationTypeOf(javax.swing.tree.TreePath path) {
		Object node = path.getLastPathComponent();
		Object userObject = node;
		if (node instanceof javax.swing.tree.DefaultMutableTreeNode) {
			userObject = ((javax.swing.tree.DefaultMutableTreeNode) node).getUserObject();
		}
		if (!(userObject instanceof SimulationContext)) {
			return null; // most rows are not applications
		}
		SimulationContext.Application type = ((SimulationContext) userObject).getApplicationType();
		return (type == null) ? null : type.name();
	}

	/** Text carried by a renderer's component; composite renderers are flattened. */
	private static String renderedText(Component c) {
		if (c instanceof JLabel) {
			return ((JLabel) c).getText();
		}
		if (c instanceof AbstractButton) {
			return ((AbstractButton) c).getText();
		}
		if (c instanceof JTextComponent) {
			return ((JTextComponent) c).getText();
		}
		if (c instanceof Container) {
			StringBuilder sb = new StringBuilder();
			for (Component kid : ((Container) c).getComponents()) {
				String kidText = renderedText(kid);
				if (kidText != null && !kidText.isEmpty()) {
					if (sb.length() > 0) {
						sb.append(' ');
					}
					sb.append(kidText);
				}
			}
			return sb.toString();
		}
		return null;
	}

	/** VCell renderers often emit {@code <html>…} for styling; report the readable text. */
	private static String stripHtml(String s) {
		if (s == null || !s.regionMatches(true, 0, "<html", 0, 5)) {
			return s;
		}
		String text = s.replaceAll("(?i)<br\\s*/?>", " ")
				.replaceAll("<[^>]*>", "")
				.replace("&nbsp;", " ")
				.replace("&amp;", "&")
				.replace("&lt;", "<")
				.replace("&gt;", ">")
				.replaceAll("\\s+", " ")
				.trim();
		return text.isEmpty() ? s : text;
	}

	private static void appendTree(StringBuilder sb, JTree t) {
		int rows = t.getRowCount();
		int maxR = Math.min(rows, MAX_TREE_ROWS);
		sb.append(",\"tree\":{\"rowCount\":").append(rows);
		sb.append(",\"selectedRow\":").append(t.getMinSelectionRow());
		sb.append(",\"rows\":[");
		for (int r = 0; r < maxR; r++) {
			if (r > 0) {
				sb.append(',');
			}
			javax.swing.tree.TreePath path = t.getPathForRow(r);
			String text;
			try {
				text = treeRowText(t, r, path);
			} catch (Exception e) {
				text = "?";
			}
			sb.append("{\"row\":").append(r);
			sb.append(",\"depth\":").append(path.getPathCount() - 1);
			sb.append(",\"expanded\":").append(t.isExpanded(r));
			sb.append(",\"text\":\"").append(escape(truncate(text))).append('"');
			appendUserObject(sb, path);
			sb.append('}');
		}
		sb.append("],\"truncated\":").append(rows > maxR).append('}');
	}

	private static void appendTable(StringBuilder sb, JTable t) {
		int rows = t.getRowCount();
		int cols = t.getColumnCount();
		int maxR = Math.min(rows, MAX_TABLE_ROWS);
		int maxC = Math.min(cols, MAX_TABLE_COLS);
		sb.append(",\"table\":{\"rowCount\":").append(rows).append(",\"columnCount\":").append(cols);
		sb.append(",\"selectedRow\":").append(t.getSelectedRow());
		sb.append(",\"columns\":[");
		for (int col = 0; col < maxC; col++) {
			if (col > 0) {
				sb.append(',');
			}
			sb.append('"').append(escape(nz(t.getColumnName(col)))).append('"');
		}
		sb.append("],\"cells\":[");
		for (int r = 0; r < maxR; r++) {
			if (r > 0) {
				sb.append(',');
			}
			sb.append('[');
			for (int col = 0; col < maxC; col++) {
				if (col > 0) {
					sb.append(',');
				}
				// The RENDERED text, for the same reason findRow matches on it: these
				// tables hold live model objects whose toString carries an identity hash,
				// so a raw dump reads Feature@4d973a55(name=EC) where the user sees EC -
				// and anything written against the dump then fails to match the UI.
				String cell;
				try {
					cell = cellText(t, r, col);
					if (cell == null) {
						cell = String.valueOf(t.getValueAt(r, col));
					}
				} catch (Exception e) {
					cell = "?";
				}
				sb.append('"').append(escape(truncate(cell))).append('"');
			}
			sb.append(']');
		}
		sb.append("],\"truncated\":").append(rows > maxR || cols > maxC).append('}');
	}

	// ---------------------------------------------------------------------
	// Lookup + interaction
	// ---------------------------------------------------------------------

	private static final java.util.regex.Pattern NAME_WITH_INDEX =
			java.util.regex.Pattern.compile("^(.*)\\[(\\d+)\\]$");

	/**
	 * Resolve a selector to a live component. Every endpoint that takes a
	 * {@code path} parameter accepts any of these three forms, which are
	 * syntactically distinct:
	 *
	 * <ul>
	 * <li><b>registry id</b> — {@code c42}, as emitted in each node's {@code id}.
	 *     Stable across dumps.</li>
	 * <li><b>name</b> — {@code name=SearchButton}, matching
	 *     {@link Component#getName()}. The most robust form: it survives layout
	 *     changes entirely. When several components share a name (VCell reuses
	 *     panels — e.g. one database search panel per tab), a <i>showing</i> match
	 *     wins over a hidden one; add an index, {@code name=SearchButton[1]}, to
	 *     pick a specific one out of the {@code /find} ordering.</li>
	 * <li><b>node path</b> — {@code 0/3/2}, as emitted in {@code path}. First
	 *     segment indexes {@link #showingWindows()}, the rest index
	 *     {@link Container#getComponents()}. Brittle; prefer the forms above.</li>
	 * </ul>
	 *
	 * @return the component, or {@code null} if the selector does not resolve
	 *         (including a malformed selector — resolution never throws)
	 */
	public static Component findByPath(final String path) {
		if (path == null || path.isEmpty()) {
			return null;
		}
		if (path.matches("c\\d+")) {
			return findById(path);
		}
		if (path.startsWith("name=")) {
			return findByNameSelector(path.substring("name=".length()));
		}
		if (path.startsWith("text=")) {
			return findByTextSelector(path.substring("text=".length()));
		}
		if (path.startsWith("type=")) {
			return findByTypeSelector(path.substring("type=".length()));
		}
		return onEdt(() -> {
			String[] segs = path.split("/");
			List<Window> windows = new ArrayList<>();
			for (Window w : Window.getWindows()) {
				if (w.isShowing()) {
					windows.add(w);
				}
			}
			Component cur = null;
			for (int s = 0; s < segs.length; s++) {
				int i;
				try {
					i = Integer.parseInt(segs[s]);
				} catch (NumberFormatException e) {
					return null; // not a node path after all; report "did not resolve"
				}
				if (s == 0) {
					if (i < 0 || i >= windows.size()) {
						return null;
					}
					cur = windows.get(i);
					continue;
				}
				if (!(cur instanceof Container)) {
					return null;
				}
				Component[] kids = ((Container) cur).getComponents();
				if (i < 0 || i >= kids.length) {
					return null;
				}
				cur = kids[i];
			}
			return cur;
		});
	}

	/** Resolve the {@code name=...} selector form, with optional {@code [index]} suffix. */
	private static Component findByNameSelector(String spec) {
		return findBySelector(spec, Match.NAME);
	}

	/**
	 * Resolve the {@code text=...} selector form, with optional {@code [index]} suffix.
	 *
	 * <p>Menu and popup items are the components that most need this: VCell builds them
	 * on the fly with no {@code setName}, so their visible label is the only handle they
	 * have. {@code /find} already matched on text while the acting endpoints did not,
	 * which made {@code text=} look supported and then silently resolve to nothing.
	 */
	private static Component findByTextSelector(String spec) {
		return findBySelector(spec, Match.TEXT);
	}

	/**
	 * Resolve the {@code type=...} selector form, with optional {@code [index]} suffix.
	 *
	 * <p>For the components a dialog builds generically and never names: the geometry-type
	 * chooser is a bare {@code JSortTable} inside a {@code JOptionPane}, so its only stable
	 * description is its class. Matching is on the simple class name, and the first
	 * SHOWING match wins, which is what makes it usable while a modal dialog is up.
	 */
	private static Component findByTypeSelector(String spec) {
		return findBySelector(spec, Match.TYPE);
	}

	/** Which attribute a {@code name=} / {@code text=} / {@code type=} selector matches on. */
	private enum Match { NAME, TEXT, TYPE }

	private static Component findBySelector(String spec, final Match on) {
		String key = spec;
		int index = -1;
		java.util.regex.Matcher m = NAME_WITH_INDEX.matcher(spec);
		if (m.matches()) {
			key = m.group(1);
			index = Integer.parseInt(m.group(2));
		}
		final String target = key;
		final int wanted = index;
		return onEdt(() -> {
			List<PathMatch> matches;
			switch (on) {
				case TEXT: matches = collectAll(null, null, target, null); break;
				case TYPE: matches = collectAll(target, null, null, null); break;
				default:   matches = collectAll(null, target, null, null); break;
			}
			if (matches.isEmpty()) {
				return null;
			}
			if (wanted >= 0) {
				return wanted < matches.size() ? matches.get(wanted).component : null;
			}
			// An unqualified selector should act on what the user is actually looking at.
			// When a dialog is up that means the dialog: a modal one is where input goes by
			// definition, and the same generic type ("a JComboBox") usually also matches
			// something in the window behind it. Prefer the active window, then anything
			// showing, then give up gracefully.
			Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager()
					.getActiveWindow();
			if (active != null) {
				for (PathMatch pm : matches) {
					if (pm.component.isShowing()
							&& SwingUtilities.getWindowAncestor(pm.component) == active) {
						return pm.component;
					}
				}
			}
			for (PathMatch pm : matches) {
				if (pm.component.isShowing()) {
					return pm.component;
				}
			}
			return matches.get(0).component;
		});
	}

	/**
	 * Dump the listeners registered on the component at the given path as JSON:
	 * action listeners (with their class names) plus counts of the generic
	 * component/mouse listeners. Answers "is this control actually wired up?".
	 */
	public static String dumpListenersJson(final String path) {
		return onEdt(() -> {
			Component c = findByPath(path);
			if (c == null) {
				return "{\"error\":\"path did not resolve\"}";
			}
			StringBuilder sb = new StringBuilder(256);
			sb.append('{');
			kv(sb, "class", c.getClass().getName());
			sb.append(',');
			kv(sb, "name", String.valueOf(c.getName()));
			if (c instanceof AbstractButton) {
				sb.append(",\"actionListeners\":[");
				java.awt.event.ActionListener[] als = ((AbstractButton) c).getActionListeners();
				for (int i = 0; i < als.length; i++) {
					if (i > 0) {
						sb.append(',');
					}
					sb.append('"').append(escape(als[i].getClass().getName())).append('"');
				}
				sb.append(']');
				sb.append(",\"actionCommand\":\"")
						.append(escape(String.valueOf(((AbstractButton) c).getActionCommand()))).append('"');
			}
			sb.append(",\"mouseListeners\":").append(c.getMouseListeners().length);
			sb.append('}');
			return sb.toString();
		});
	}

	/** Depth-first search for the first component whose {@link Component#getName()} matches. */
	public static Component findByName(final String targetName) {
		return onEdt(() -> {
			for (Window w : Window.getWindows()) {
				if (w.isShowing()) {
					Component hit = searchByName(w, targetName);
					if (hit != null) {
						return hit;
					}
				}
			}
			return null;
		});
	}

	private static Component searchByName(Component c, String targetName) {
		if (targetName.equals(c.getName())) {
			return c;
		}
		if (c instanceof Container) {
			for (Component kid : ((Container) c).getComponents()) {
				Component hit = searchByName(kid, targetName);
				if (hit != null) {
					return hit;
				}
			}
		}
		return null;
	}

	// ---------------------------------------------------------------------
	// Semantic finders: locate components by what they ARE (type/name/text)
	// instead of where they sit (index path), so automation survives layout
	// shifts between builds and sessions.
	// ---------------------------------------------------------------------

	/** A matched component plus the index path it was found at. */
	private static final class PathMatch {
		final Component component;
		final String path;

		PathMatch(Component component, String path) {
			this.component = component;
			this.path = path;
		}
	}

	/**
	 * JSON array of components matching ALL given criteria (null criteria are
	 * ignored). Each element is a full node as in the tree dump, minus children.
	 *
	 * @param type         simple class name matched against the component's class
	 *                     or any superclass (e.g. "JButton", "AbstractButton")
	 * @param name         exact {@link Component#getName()} match
	 * @param text         exact match on the node's {@code text} (button/label
	 *                     text, text-component content, window title)
	 * @param textContains case-insensitive substring of that text
	 * @param limit        maximum matches to emit (&lt;=0 = unlimited)
	 */
	public static String findMatchesJson(String type, String name, String text, String textContains, int limit) {
		return onEdt(() -> emitMatches(collectAll(type, name, text, textContains),
				limit <= 0 ? Integer.MAX_VALUE : limit));
	}

	/**
	 * Poll the semantic finder until the requested state holds or the timeout
	 * elapses. States: {@code showing} (default) — at least one match is showing;
	 * {@code enabled} — at least one match is showing and enabled; {@code gone} —
	 * no showing match. Callers must be off the EDT (each poll hops onto it).
	 *
	 * @return JSON {@code {"satisfied":bool,"state":..,"elapsedMs":N,"matches":[..]}}
	 */
	public static String waitFor(String type, String name, String text, String textContains,
			String state, long timeoutMs, long intervalMs) {
		String st = (state == null || state.isEmpty()) ? "showing" : state;
		boolean wantGone = "gone".equals(st);
		boolean needEnabled = "enabled".equals(st);
		long start = System.currentTimeMillis();
		while (true) {
			String matches = matchesInStateJson(type, name, text, textContains, needEnabled, 10);
			boolean present = !"[]".equals(matches);
			boolean satisfied = wantGone != present;
			long elapsed = System.currentTimeMillis() - start;
			if (satisfied || elapsed >= timeoutMs) {
				return "{\"satisfied\":" + satisfied + ",\"state\":\"" + escape(st) + "\",\"elapsedMs\":" + elapsed
						+ ",\"matches\":" + matches + '}';
			}
			try {
				Thread.sleep(intervalMs);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return "{\"satisfied\":false,\"interrupted\":true,\"elapsedMs\":"
						+ (System.currentTimeMillis() - start) + '}';
			}
		}
	}

	/**
	 * Wait for the EDT to drain: two no-op round-trips (the first flushes events
	 * queued before the call, the second anything the first batch enqueued).
	 *
	 * @return milliseconds the round-trips took
	 */
	public static long waitForIdle() {
		long start = System.currentTimeMillis();
		onEdt(() -> null);
		onEdt(() -> null);
		return System.currentTimeMillis() - start;
	}

	/** JSON array of childless nodes for these hits, at most {@code limit} of them. On the EDT. */
	static String hitsJson(List<BridgeScope.Hit> hits, int limit) {
		StringBuilder sb = new StringBuilder(1024).append('[');
		for (int i = 0; i < Math.min(hits.size(), limit); i++) {
			if (i > 0) {
				sb.append(',');
			}
			appendNode(sb, hits.get(i).component, hits.get(i).path, 0, 0, false);
		}
		return sb.append(']').toString();
	}

	/** JSON array: each root's component tree, to {@code maxDepth} below it. On the EDT. */
	static String treeJson(List<? extends Component> roots, int maxDepth, boolean showingOnly) {
		StringBuilder sb = new StringBuilder(4096).append('[');
		for (int i = 0; i < roots.size(); i++) {
			if (i > 0) {
				sb.append(',');
			}
			appendNode(sb, roots.get(i), pathOf(roots.get(i)), 0, maxDepth, showingOnly);
		}
		return sb.append(']').toString();
	}

	/**
	 * {@link #waitFor} with a scope, a regular expression, new windows and the session.
	 *
	 * @param scope     only under what this names (see {@link BridgeScope}); re-resolved on every poll, so it may name
	 *                  a window that is not open yet. With no criteria, the scope's own components are the matches:
	 *                  {@code window="Export Settings"} waits for that window
	 * @param newWindow only windows shown after {@code since} (and what is inside them)
	 * @param session   {@code signedIn}, {@code signedOut}, {@code connected} or {@code offline}: wait for the
	 *                  client's own session state instead of a component
	 */
	static String waitForScoped(final String scope, final BridgeScope.Criteria criteria, String state,
			final boolean newWindow, final long since, final String session, long timeoutMs, long intervalMs) {
		boolean wantGone = "gone".equals(state);
		final boolean needEnabled = "enabled".equals(state);
		long start = System.currentTimeMillis();
		while (true) {
			String matches;
			boolean present;
			if (session != null) {
				String[] now = SessionProbe.jsonAndMatch(session);
				present = Boolean.parseBoolean(now[1]);
				matches = now[0];
			} else {
				final List<BridgeScope.Hit> hits = onEdt(() -> {
					List<Component> roots = new ArrayList<>();
					if (scope != null) {
						roots.addAll(BridgeScope.resolve(scope));
					} else if (newWindow) {
						roots.addAll(BridgeScope.showingWindows());
					}
					if (newWindow) {
						roots.removeIf(r -> !(r instanceof Window) || BridgeEvents.shownSeq((Window) r) <= since);
					}
					List<BridgeScope.Hit> found;
					if (criteria.isEmpty()) {
						found = new ArrayList<>();
						for (Component r : roots) {
							found.add(new BridgeScope.Hit(r, pathOf(r)));
						}
					} else if (scope == null && !newWindow) {
						found = BridgeScope.collect(BridgeScope.showingWindows(), criteria, true);
					} else {
						found = BridgeScope.collect(roots, criteria, true);
					}
					found.removeIf(h -> !h.component.isShowing() || needEnabled && !h.component.isEnabled());
					return found;
				});
				present = !hits.isEmpty();
				matches = onEdt(() -> hitsJson(hits, 10));
			}
			boolean satisfied = wantGone != present;
			long elapsed = System.currentTimeMillis() - start;
			if (satisfied || elapsed >= timeoutMs) {
				return "{\"satisfied\":" + satisfied + ",\"state\":\"" + escape(session != null ? session : state)
						+ "\",\"elapsedMs\":" + elapsed + (session != null ? ",\"session\":" : ",\"matches\":") + matches + '}';
			}
			try {
				Thread.sleep(intervalMs);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return "{\"satisfied\":false,\"interrupted\":true,\"elapsedMs\":"
						+ (System.currentTimeMillis() - start) + '}';
			}
		}
	}

	/** Matches that are showing (and optionally enabled), as a JSON array. EDT-hopping. */
	private static String matchesInStateJson(String type, String name, String text, String textContains,
			boolean needEnabled, int limit) {
		return onEdt(() -> {
			List<PathMatch> filtered = new ArrayList<>();
			for (PathMatch m : collectAll(type, name, text, textContains)) {
				if (m.component.isShowing() && (!needEnabled || m.component.isEnabled())) {
					filtered.add(m);
				}
			}
			return emitMatches(filtered, limit);
		});
	}

	/** DFS every showing window for criteria matches. Must run on the EDT. */
	private static List<PathMatch> collectAll(String type, String name, String text, String textContains) {
		List<PathMatch> out = new ArrayList<>();
		List<Window> windows = new ArrayList<>();
		for (Window w : Window.getWindows()) {
			if (w.isShowing()) {
				windows.add(w);
			}
		}
		for (int i = 0; i < windows.size(); i++) {
			collectMatches(windows.get(i), Integer.toString(i), type, name, text, textContains, out);
		}
		return out;
	}

	private static void collectMatches(Component c, String path, String type, String name, String text,
			String textContains, List<PathMatch> out) {
		if (matchesCriteria(c, type, name, text, textContains)) {
			out.add(new PathMatch(c, path));
		}
		if (c instanceof Container) {
			Component[] kids = ((Container) c).getComponents();
			for (int i = 0; i < kids.length; i++) {
				collectMatches(kids[i], path + '/' + i, type, name, text, textContains, out);
			}
		}
	}

	private static boolean matchesCriteria(Component c, String type, String name, String text, String textContains) {
		if (type != null) {
			boolean hit = false;
			for (Class<?> k = c.getClass(); k != null; k = k.getSuperclass()) {
				if (k.getSimpleName().equals(type)) {
					hit = true;
					break;
				}
			}
			if (!hit) {
				return false;
			}
		}
		if (name != null && !name.equals(c.getName())) {
			return false;
		}
		String t = textOf(c);
		if (text != null && !text.equals(t)) {
			return false;
		}
		if (textContains != null && (t == null || !t.toLowerCase().contains(textContains.toLowerCase()))) {
			return false;
		}
		return true;
	}

	/** Emit matches as a JSON array of childless nodes. Must run on the EDT. */
	private static String emitMatches(List<PathMatch> hits, int limit) {
		StringBuilder sb = new StringBuilder(1024);
		sb.append('[');
		int shown = Math.min(hits.size(), limit);
		for (int i = 0; i < shown; i++) {
			if (i > 0) {
				sb.append(',');
			}
			// depth == maxDepth, so appendNode emits the node without children
			appendNode(sb, hits.get(i).component, hits.get(i).path, 0, 0);
		}
		sb.append(']');
		return sb.toString();
	}

	// ---------------------------------------------------------------------
	// Menus: enumerate and activate by visible text, no popup choreography
	// ---------------------------------------------------------------------

	/**
	 * @return JSON array: for every showing window with a {@link JMenuBar}, its
	 *         complete menu structure (nested items, separators, accelerators),
	 *         read from the models without opening any popup.
	 */
	public static String menusJson() {
		return menusJson(null);
	}

	/** @param only the one window to report, or null for all of them */
	static String menusJson(final Window only) {
		return onEdt(() -> {
			StringBuilder sb = new StringBuilder(2048);
			sb.append('[');
			List<Window> windows = showingWindows();
			boolean first = true;
			for (int i = 0; i < windows.size(); i++) {
				if (only != null && windows.get(i) != only) {
					continue;
				}
				JMenuBar bar = menuBarOf(windows.get(i));
				if (bar == null) {
					continue;
				}
				if (!first) {
					sb.append(',');
				}
				first = false;
				sb.append("{\"window\":").append(i).append(',');
				kv(sb, "title", nz(textOf(windows.get(i))));
				sb.append(",\"menus\":[");
				for (int m = 0; m < bar.getMenuCount(); m++) {
					if (m > 0) {
						sb.append(',');
					}
					JMenu menu = bar.getMenu(m);
					if (menu == null) {
						sb.append("{}");
						continue;
					}
					sb.append('{');
					kv(sb, "text", nz(menu.getText()));
					comma(sb);
					kv(sb, "id", idFor(menu));
					comma(sb);
					raw(sb, "enabled", menu.isEnabled());
					sb.append(",\"items\":");
					appendMenuItems(sb, menu, 0);
					sb.append('}');
				}
				sb.append("]}");
			}
			sb.append(']');
			return sb.toString();
		});
	}

	/**
	 * Activate a menu item addressed by its visible text, e.g.
	 * {@code "Account > Login"} — segments separated by {@code '>'}, matched
	 * case-insensitively against menu/item text. The leaf item's action fires
	 * via {@code doClick()} without animating popups, so callers no longer walk
	 * transient popup windows by index. Menus that build their items lazily in
	 * a {@link javax.swing.event.MenuListener} get that listener fired first,
	 * the same way opening the menu would.
	 *
	 * @param windowIndex restrict the search to one window (index into
	 *                    {@link #showingWindows()}), or -1 for all windows
	 * @return JSON describing what was clicked, or an error
	 */
	public static String clickMenu(final String menuPath, final int windowIndex) {
		return clickMenu(menuPath, windowIndex, null);
	}

	/** @param only restrict the search to this window, or null (then {@code windowIndex} decides) */
	static String clickMenu(final String menuPath, final int windowIndex, final Window only) {
		return onEdt(() -> {
			String[] segs = menuPath.split(">");
			for (int i = 0; i < segs.length; i++) {
				segs[i] = segs[i].trim();
			}
			if (segs.length == 0 || segs[0].isEmpty()) {
				return "{\"clicked\":false,\"error\":\"empty menu path\"}";
			}
			List<Window> windows = showingWindows();
			for (int i = 0; i < windows.size(); i++) {
				if (windowIndex >= 0 && windowIndex != i || only != null && windows.get(i) != only) {
					continue;
				}
				JMenuBar bar = menuBarOf(windows.get(i));
				if (bar == null) {
					continue;
				}
				JMenu top = null;
				for (int m = 0; m < bar.getMenuCount(); m++) {
					JMenu menu = bar.getMenu(m);
					if (menu != null && segs[0].equalsIgnoreCase(nz(menu.getText()).trim())) {
						top = menu;
						break;
					}
				}
				if (top == null) {
					continue;
				}
				if (segs.length == 1) {
					return "{\"clicked\":false,\"error\":\"path must name an item inside menu '"
							+ escape(segs[0]) + "', e.g. " + escape(segs[0]) + ">Item\"}";
				}
				JMenuItem cur = top;
				StringBuilder resolved = new StringBuilder(nz(top.getText()));
				for (int s = 1; s < segs.length; s++) {
					if (!(cur instanceof JMenu)) {
						return "{\"clicked\":false,\"error\":\"'" + escape(resolved.toString())
								+ "' is not a submenu\"}";
					}
					JMenuItem next = childItem((JMenu) cur, segs[s]);
					if (next == null) {
						return "{\"clicked\":false,\"error\":\"no item '" + escape(segs[s]) + "' under '"
								+ escape(resolved.toString()) + "'\"}";
					}
					cur = next;
					resolved.append(" > ").append(nz(cur.getText()));
				}
				if (!cur.isEnabled()) {
					return "{\"clicked\":false,\"error\":\"item '" + escape(resolved.toString())
							+ "' is disabled\"}";
				}
				final JMenuItem target = cur;
				UiRecorder.noteMenu(resolved.toString(), target);
				// fire-and-forget: the action may open a modal dialog
				SwingUtilities.invokeLater(target::doClick);
				return "{\"clicked\":true,\"item\":\"" + escape(resolved.toString()) + "\",\"id\":\""
						+ idFor(target) + "\",\"window\":" + i + '}';
			}
			return "{\"clicked\":false,\"error\":\"no showing window has a menu '" + escape(segs[0]) + "'\"}";
		});
	}

	/**
	 * Click an item in an OPEN pop-up menu, naming it by path: {@code Copy As>Spatial>Stochastic}.
	 *
	 * <p>Driving a pop-up one level at a time - open the submenu, look for its items,
	 * click one - depends on Swing actually showing each submenu, and that turned out not
	 * to be reliable: a heavyweight pop-up window from an earlier pick can still be around
	 * and the next submenu then never appears, so the step fails several levels from where
	 * the trouble is. It is also unnecessary. A {@link JMenu}'s items exist in its model
	 * whether or not anything is on screen, so the whole path can be walked there and only
	 * the leaf clicked - which is the same code the menu-bar verb has always used.
	 *
	 * <p>The pop-up is identified by what it CONTAINS rather than by a selector: the one
	 * whose top level has an item named by the first segment. That is what makes it immune
	 * to a stale pop-up hanging around, which a {@code type=JPopupMenu} selector is not.
	 */
	public static String clickPopupItem(final String itemPath) {
		final String[] segs = itemPath.split(">");
		return onEdt(() -> {
			JMenuItem cur = null;
			for (Window w : Window.getWindows()) {
				JPopupMenu popup = findPopupWithItem(w, segs[0].trim());
				if (popup != null) {
					cur = popupItem(popup, segs[0].trim());
					break;
				}
			}
			if (cur == null) {
				return "{\"clicked\":false,\"error\":\"no open pop-up has an item '"
						+ escape(segs[0].trim()) + "'\"}";
			}
			StringBuilder resolved = new StringBuilder(nz(cur.getText()).trim());
			for (int i = 1; i < segs.length; i++) {
				if (!(cur instanceof JMenu)) {
					return "{\"clicked\":false,\"error\":\"'" + escape(resolved.toString())
							+ "' is not a submenu\"}";
				}
				JMenuItem next = childItem((JMenu) cur, segs[i].trim());
				if (next == null) {
					return "{\"clicked\":false,\"error\":\"no item '" + escape(segs[i].trim())
							+ "' under '" + escape(resolved.toString()) + "'\"}";
				}
				cur = next;
				resolved.append(" > ").append(nz(cur.getText()).trim());
			}
			if (!cur.isEnabled()) {
				return "{\"clicked\":false,\"error\":\"item '" + escape(resolved.toString())
						+ "' is disabled\"}";
			}
			final JMenuItem target = cur;
			if (target instanceof JMenu) {
				// The path stopped on a door rather than an action - open it, and leave
				// the caller to pick from what appears. Naming the whole path in one call
				// is better, but this keeps the two-step idiom working.
				openSubmenu((JMenu) target);
				return "{\"clicked\":true,\"opened\":\"" + escape(resolved.toString()) + "\"}";
			}
			UiRecorder.noteMenu(resolved.toString(), target);
			// Dismiss first, then fire: a real click closes the pop-up on its way to the
			// action, and a pop-up left showing shadows every later text= lookup.
			MenuSelectionManager.defaultManager().clearSelectedPath();
			SwingUtilities.invokeLater(target::doClick);
			return "{\"clicked\":true,\"item\":\"" + escape(resolved.toString()) + "\"}";
		});
	}

	/** A showing pop-up under {@code w} whose top level has an item with this text. */
	private static JPopupMenu findPopupWithItem(Component c, String text) {
		if (c instanceof JPopupMenu && c.isShowing() && popupItem((JPopupMenu) c, text) != null) {
			return (JPopupMenu) c;
		}
		if (c instanceof Container) {
			for (Component child : ((Container) c).getComponents()) {
				JPopupMenu found = findPopupWithItem(child, text);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static JMenuItem popupItem(JPopupMenu popup, String text) {
		for (Component child : popup.getComponents()) {
			if (child instanceof JMenuItem
					&& text.equalsIgnoreCase(nz(((JMenuItem) child).getText()).trim())) {
				return (JMenuItem) child;
			}
		}
		return null;
	}

	private static JMenuBar menuBarOf(Window w) {
		if (w instanceof JFrame) {
			return ((JFrame) w).getJMenuBar();
		}
		if (w instanceof JDialog) {
			return ((JDialog) w).getJMenuBar();
		}
		return null;
	}

	/** Find a direct child item by text, first firing the menu's MenuListeners as opening it would. */
	private static JMenuItem childItem(JMenu menu, String text) {
		// menus built on menuSelected (recent-file lists, the Window menu) are empty until opened, or hold what they
		// held when last opened (a Window menu offering Quit VCell before another window opened); fire their
		// listeners every time, the way opening them would, so the items matched are the ones a user would see
		javax.swing.event.MenuEvent ev = new javax.swing.event.MenuEvent(menu);
		for (javax.swing.event.MenuListener l : menu.getMenuListeners()) {
			try {
				l.menuSelected(ev);
			} catch (RuntimeException e) {
				// a listener assuming a visible popup may object; matching below still gets its chance
			}
		}
		return SwingInspector.scanItems(menu, text);
	}

	private static JMenuItem scanItems(JMenu menu, String text) {
		for (int i = 0; i < menu.getItemCount(); i++) {
			JMenuItem item = menu.getItem(i);
			if (item != null && text.equalsIgnoreCase(nz(item.getText()).trim())) {
				return item;
			}
		}
		return null;
	}

	/**
	 * Click a component identified by node path. Buttons/checkboxes use
	 * {@link AbstractButton#doClick()} (EDT-safe, no native cursor movement);
	 * anything else gets a synthetic {@link Robot} mouse click at its center.
	 *
	 * @return true if a component resolved and was clicked
	 */
	/**
	 * Ask a window to iconify (minimize) or restore, and report what the OS actually did.
	 *
	 * Deliberately NOT "did we call setExtendedState" - the caller needs to know whether the
	 * window really minimized, because the interesting case is the one where it CANNOT. A
	 * Dialog has no iconified state at all, so an owned child window silently refuses to
	 * minimize; that refusal is the thing worth asserting on, and it is invisible from the
	 * Java call alone.
	 *
	 * @return the window's iconified state after the attempt, or null if there is no such window
	 */
	public static Boolean iconify(String path, boolean iconified) {
		Component c = findByPath(path);
		if (!(c instanceof Window)) {
			return null;
		}
		final Window w = (Window) c;
		onEdt(() -> {
			if (w instanceof Frame) {
				Frame f = (Frame) w;
				int st = f.getExtendedState();
				f.setExtendedState(iconified ? (st | Frame.ICONIFIED) : (st & ~Frame.ICONIFIED));
				if (!iconified) {
					// de-iconifying is not enough on its own for every window manager
					f.toFront();
				}
			}
			// a Dialog has no iconified state; nothing to do, and that is the point
			return null;
		});
		// Poll rather than sleep a fixed amount. Minimize/restore is animated and asynchronous
		// (the macOS dock genie, Windows' own transition), and how long it takes is not ours to
		// predict - a fixed wait either flakes on a slow machine or wastes time on a fast one.
		// A window that is never going to honour the request simply costs the full timeout once.
		final long deadline = System.currentTimeMillis() + 3000;
		Boolean state;
		do {
			state = onEdt(() -> (w instanceof Frame)
					&& ((((Frame) w).getExtendedState() & Frame.ICONIFIED) != 0));
			if (state != null && state == iconified) {
				return state;
			}
			try {
				Thread.sleep(100);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
		} while (System.currentTimeMillis() < deadline);
		return state;
	}

	/**
	 * Move/resize a window, so a scenario can put it somewhere the user might have dragged it
	 * to. Worth having as a first-class action: a window that is never moved sits wherever it
	 * was opened, which is exactly where "helpfully" re-centring it would put it back - so a
	 * test that does not move the window cannot see that bug at all.
	 *
	 * @return the window's bounds afterwards, or null if there is no window at that path
	 */
	public static Rectangle setWindowBounds(String path, Rectangle r) {
		Component c = findByPath(path);
		if (!(c instanceof Window)) {
			return null;
		}
		final Window w = (Window) c;
		return onEdt(() -> {
			w.setBounds(r);
			return w.getBounds();
		});
	}

	/**
	 * Open a {@link JMenu}'s submenu, the way hovering over it does.
	 *
	 * <p>A JMenu is a JMenuItem, but it is not an action: it is a door. Clicking it the
	 * way this bridge clicks other menu items - clear the selected path, then doClick -
	 * closes the pop-up it lives in and opens nothing, so a two-level pick like
	 * "Copy As > Non-Spatial > Stochastic" failed at the first level with the pop-up
	 * already gone, and the error surfaced as "menu item 'Non-Spatial' never took".
	 *
	 * <p>What actually opens a submenu is a selection path ending in the menu's own
	 * pop-up, which is what {@code BasicMenuUI} installs on mouse-over. Saying that
	 * directly opens the submenu without disturbing the ancestors that got us here.
	 */
	private static boolean openSubmenu(final JMenu menu) {
		UiRecorder.noteClick(menu);
		SwingUtilities.invokeLater(() -> {
			java.util.List<javax.swing.MenuElement> path = new java.util.ArrayList<>();
			for (Component c = menu; c != null; ) {
				if (c instanceof javax.swing.MenuElement) {
					path.add(0, (javax.swing.MenuElement) c);
				}
				c = (c instanceof JPopupMenu) ? ((JPopupMenu) c).getInvoker() : c.getParent();
			}
			path.add(menu.getPopupMenu());
			MenuSelectionManager.defaultManager()
					.setSelectedPath(path.toArray(new javax.swing.MenuElement[0]));
		});
		return true;
	}

	public static boolean click(String path) {
		Component c = findByPath(path);
		if (c == null) {
			return false;
		}
		if (c instanceof AbstractButton) {
			// Report before acting: the action may open a modal dialog, and the step
			// belongs in the script whether or not anything blocks afterwards.
			UiRecorder.noteClick(c);
			// A plain button gets a real press/release rather than doClick(). doClick
			// invokes only the ACTION listeners, and not every button here keeps its
			// behaviour there: the Kinematics "New" button builds and shows its pop-up
			// from a MouseAdapter.mousePressed, so doClick fired the (empty) action and
			// reported success while nothing opened. Press/release drives the button's
			// own UI listener, which fires the action exactly once, AND reaches the
			// mouse listeners - so both wirings work. Menu items keep doClick, because
			// a menu item's behaviour always lives in its action.
			if (c instanceof JMenu) {
				return openSubmenu((JMenu) c);
			}
			final boolean isMenuItem = c instanceof JMenuItem;
			final Point centre = onEdt(() -> {
				Dimension d = c.getSize();
				return (d.width == 0 || d.height == 0) ? null : new Point(d.width / 2, d.height / 2);
			});
			// fire-and-forget: the action may open a modal dialog, which would
			// block invokeAndWait (and with it the whole bridge) until dismissed
			SwingUtilities.invokeLater(() -> {
				if (!isMenuItem && centre != null) {
					long when = System.currentTimeMillis();
					for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED,
							MouseEvent.MOUSE_CLICKED }) {
						c.dispatchEvent(new MouseEvent(c, id, when, InputEvent.BUTTON1_DOWN_MASK,
								centre.x, centre.y, 1, false, MouseEvent.BUTTON1));
					}
					return;
				}
				{
					// A real click on a menu item closes the menu on the way to firing
					// the action; doClick only fires the action, so without this the
					// pop-up stays open. It then SHADOWS later lookups - a stale
					// "New Application" submenu still showing means the next
					// text=Rename resolves into the wrong menu, or into nothing - and
					// the failure surfaces several steps later, nowhere near its cause.
					// Cleared first: dismissing after doClick would race a dialog the
					// action opens.
					MenuSelectionManager.defaultManager().clearSelectedPath();
				}
				((AbstractButton) c).doClick();
			});
			return true;
		}
		// non-button: dispatch a click at the component centre. Not a Robot click - see
		// popupTriggerAt for why driving the physical mouse is the wrong default.
		Dimension size = onEdt(c::getSize);
		if (size == null || size.width == 0 || size.height == 0) {
			return false;
		}
		return dispatchClicks(path, new Point(size.width / 2, size.height / 2),
				InputEvent.BUTTON1_DOWN_MASK, 1);
	}

	// ---------------------------------------------------------------------
	// JTable rows — the counterpart to the JTree row operations below. Needed
	// for any list-of-things rendered as a table rather than a tree, including
	// the file chooser, where selecting a row is the only way to pick a file.
	// ---------------------------------------------------------------------

	/**
	 * Select (and scroll to) a row of the {@link JTable} at the given path. Rows and
	 * columns are as reported by the {@code table} block in the JSON dump — note that
	 * both are <b>view</b> indices, so they follow the user's current sort order.
	 *
	 * @param column column to make lead, or -1 to select the whole row
	 * @return true if the table resolved and the row was in range
	 */
	public static boolean selectTableRow(final String path, final int row, final int column) {
		return Boolean.TRUE.equals(onEdt(() -> {
			JTable table = tableAt(path, row, column);
			if (table == null) {
				return false;
			}
			int col = column < 0 ? 0 : column;
			UiRecorder.noteRow("selectTableRow", table, row,
					(table.getColumnCount() > 0) ? cellText(table, row, 0) : null);
			table.setRowSelectionInterval(row, row);
			if (column >= 0 && table.getColumnSelectionAllowed()) {
				table.setColumnSelectionInterval(col, col);
			}
			table.scrollRectToVisible(table.getCellRect(row, col, true));
			return true;
		}));
	}

	/**
	 * Move a slider to a value, the way dragging its knob would.
	 *
	 * <p>The SpringSaLaD trajectory viewer is driven by one: its frame slider is the time
	 * axis of a finished run, and "look at the last frame" is the single most useful thing
	 * a script can say about a result. A drag cannot be synthesised usefully here - the
	 * knob's pixel position is a function of the slider's own geometry - so the value is
	 * set on the model, which fires the same ChangeEvent the drag would.
	 *
	 * <p>Accepts an integer, or {@code min} / {@code max}, or {@code -1} meaning the
	 * maximum - the same "-1 is the end" convention {@code readcell} already uses for the
	 * last row of a results table. Values outside the slider's range are clamped rather
	 * than refused, because a caller asking for frame 10000 of a 201-frame run means the
	 * end.
	 *
	 * <p>Not recorded by {@link UiRecorder}, which does not observe sliders at all - a
	 * human dragging this one is not captured either, so nothing is lost that was there.
	 *
	 * @return false if the path is not a slider
	 */
	public static boolean setSlider(final String path, final String value) {
		return Boolean.TRUE.equals(onEdt(() -> {
			Component c = findByPath(path);
			if (!(c instanceof JSlider)) {
				return false;
			}
			JSlider slider = (JSlider) c;
			int min = slider.getMinimum();
			int max = slider.getMaximum();
			int want;
			if ("max".equalsIgnoreCase(value) || "end".equalsIgnoreCase(value)) {
				want = max;
			} else if ("min".equalsIgnoreCase(value) || "start".equalsIgnoreCase(value)) {
				want = min;
			} else {
				try {
					want = Integer.parseInt(value.trim());
				} catch (NumberFormatException e) {
					return false;
				}
				if (want < 0) {
					want = max;
				}
			}
			slider.setValue(Math.max(min, Math.min(max, want)));
			return true;
		}));
	}

	/**
	 * Select a contiguous range of table rows, {@code lo-hi} or open-ended {@code lo-}.
	 *
	 * <p>What ctrl+A means, said as a range. Several tutorials select a whole page of a
	 * table and act on it - "press ctrl+a and click Import > Selected Only" - and the
	 * statement is about the rows the table currently shows, not about the keystroke. That
	 * matters because these tables are filtered: after typing in the Search field the
	 * range is over what survived the filter, which is exactly what the user selects too.
	 *
	 * @return false if the path is not a table or the range falls outside it
	 */
	public static boolean selectTableRange(final String path, final String range) {
		return Boolean.TRUE.equals(onEdt(() -> {
			Component c = findByPath(path);
			if (!(c instanceof JTable)) {
				return false;
			}
			JTable table = (JTable) c;
			int count = table.getRowCount();
			String[] ends = range.split("-", -1);
			if (ends.length != 2) {
				return false;
			}
			int low = Integer.parseInt(ends[0]);
			int high = ends[1].isEmpty() ? count - 1 : Integer.parseInt(ends[1]);
			if (count == 0 || low < 0 || high >= count || low > high) {
				return false;
			}
			table.setRowSelectionInterval(low, high);
			table.scrollRectToVisible(table.getCellRect(high, 0, true));
			return true;
		}));
	}

	/**
	 * Double-click a row of the {@link JTable} at the given path. A synthetic
	 * {@link Robot} click pair is required rather than a selection change because
	 * table-backed UIs commonly act on the raw {@code MouseEvent} click count — the
	 * file chooser opens the selected file that way.
	 *
	 * @return true if the table/row resolved and the double-click was issued
	 */
	public static boolean doubleClickTableRow(final String path, final int row, final int column) {
		return clickTableRow(path, row, column, InputEvent.BUTTON1_DOWN_MASK, 2);
	}

	/**
	 * Right-click a row of the {@link JTable} at the given path, to open its context
	 * menu. The row is selected first, as a real right-click would.
	 *
	 * @return true if the table/row resolved and the right-click was issued
	 */
	public static boolean rightClickTableRow(final String path, final int row, final int column) {
		return clickTableRow(path, row, column, InputEvent.BUTTON3_DOWN_MASK, 1);
	}

	private static boolean clickTableRow(final String path, final int row, final int column,
			final int buttonMask, final int clickCount) {
		Point localPt = onEdt(() -> {
			JTable table = tableAt(path, row, column);
			if (table == null || !table.isShowing()) {
				return null;
			}
			int col = column < 0 ? 0 : column;
			table.setRowSelectionInterval(row, row);
			Rectangle cell = table.getCellRect(row, col, true);
			table.scrollRectToVisible(cell);
			// re-read: scrolling moves the cell under the viewport
			cell = table.getCellRect(row, col, true);
			return new Point(cell.x + Math.min(cell.width / 2, 60), cell.y + cell.height / 2);
		});
		if (localPt == null) {
			return false;
		}
		// Dispatched rather than driven with a Robot, for the reasons in popupTriggerAt:
		// a real click moves the user's cursor, depends on where the window sits, and
		// needs the application to be active.
		final Component target = findByPath(path);
		if (target == null) {
			return false;
		}
		final boolean popup = (buttonMask & InputEvent.BUTTON3_DOWN_MASK) != 0;
		final int button = popup ? MouseEvent.BUTTON3 : MouseEvent.BUTTON1;
		return Boolean.TRUE.equals(onEdt(() -> {
			long when = System.currentTimeMillis();
			for (int i = 1; i <= clickCount; i++) {
				for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED,
						MouseEvent.MOUSE_CLICKED }) {
					target.dispatchEvent(new MouseEvent(target, id, when, buttonMask,
							localPt.x, localPt.y, i, popup, button));
				}
			}
			return true;
		}));
	}

	/** Resolve a selector to a JTable and bounds-check row/column. Must run on the EDT. */
	private static JTable tableAt(String path, int row, int column) {
		Component c = findByPath(path);
		if (!(c instanceof JTable)) {
			return null;
		}
		JTable table = (JTable) c;
		if (row < 0 || row >= table.getRowCount()) {
			return null;
		}
		if (column >= table.getColumnCount()) {
			return null;
		}
		return table;
	}

	/**
	 * Select (and scroll to) a specific row of the {@link JTree} at the given
	 * path. Rows are as reported by the {@code tree} block in the JSON dump.
	 *
	 * @return true if the tree resolved and the row was in range
	 */
	public static boolean selectTreeRow(final String path, final int row) {
		return onEdt(() -> {
			Component c = findByPath(path);
			if (!(c instanceof JTree)) {
				return false;
			}
			JTree tree = (JTree) c;
			if (row < 0 || row >= tree.getRowCount()) {
				return false;
			}
			UiRecorder.noteRow("selectTreeRow", tree, row, rowText(tree, row));
			tree.setSelectionRow(row);
			tree.scrollRowToVisible(row);
			return true;
		});
	}

	/**
	 * Expand or collapse a row of the {@link JTree} at the given path. Needed to reach
	 * nodes that are not visible yet: row indices only cover currently-expanded rows,
	 * so a driver walks down a tree by expanding and re-reading the rows.
	 *
	 * @return true if the tree resolved and the row was in range
	 */
	public static boolean expandTreeRow(final String path, final int row, final boolean expand) {
		return Boolean.TRUE.equals(onEdt(() -> {
			Component c = findByPath(path);
			if (!(c instanceof JTree)) {
				return false;
			}
			JTree tree = (JTree) c;
			if (row < 0 || row >= tree.getRowCount()) {
				return false;
			}
			UiRecorder.noteExpand(tree, row, rowText(tree, row), expand);
			if (expand) {
				tree.expandRow(row);
			} else {
				tree.collapseRow(row);
			}
			tree.scrollRowToVisible(row);
			return true;
		}));
	}

	/**
	 * Double-click a row of the {@link JTree} at the given path with a synthetic
	 * {@link Robot} click pair. A real double-click is required (rather than firing a
	 * listener directly) because VCell's database trees open a document from the raw
	 * {@link java.awt.event.MouseEvent} — {@code MOUSE_PRESSED} with
	 * {@code getClickCount() == 2} — so no higher-level API reproduces it.
	 *
	 * @return true if the tree/row resolved and the double-click was issued
	 */
	public static boolean doubleClickTreeRow(final String path, final int row) {
		Point localPt = onEdt(() -> {
			Component c = findByPath(path);
			if (!(c instanceof JTree)) {
				return null;
			}
			JTree tree = (JTree) c;
			if (row < 0 || row >= tree.getRowCount() || !tree.isShowing()) {
				return null;
			}
			tree.setSelectionRow(row);
			tree.scrollRowToVisible(row);
			Rectangle rb = tree.getRowBounds(row);
			if (rb == null) {
				return null;
			}
			return new Point(rb.x + Math.min(rb.width / 2, 40), rb.y + rb.height / 2);
		});
		return dispatchClicks(path, localPt, InputEvent.BUTTON1_DOWN_MASK, 2);
	}

	/**
	 * Right-click a specific row of the {@link JTree} at the given path, which is
	 * how VCell's tree explorer opens a node's context menu (e.g. right-clicking
	 * the "Applications" node to create a new Application). The row is selected
	 * first, then a synthetic {@link Robot} right-click (button 3) is issued at
	 * the row's on-screen location so the resulting {@link javax.swing.JPopupMenu}
	 * can be driven with {@link #click(String)}.
	 *
	 * @return true if the tree/row resolved and the right-click was issued
	 */
	public static boolean rightClickTreeRow(final String path, final int row) {
		Point localPt = onEdt(() -> {
			Component c = findByPath(path);
			if (!(c instanceof JTree)) {
				return null;
			}
			JTree tree = (JTree) c;
			if (row < 0 || row >= tree.getRowCount() || !tree.isShowing()) {
				return null;
			}
			tree.setSelectionRow(row);
			tree.scrollRowToVisible(row);
			Rectangle rb = tree.getRowBounds(row);
			if (rb == null) {
				return null;
			}
			return new Point(rb.x + Math.min(rb.width / 2, 24), rb.y + rb.height / 2);
		});
		return SwingInspector.popupTriggerAt(path, localPt);
	}

	/**
	 * Right-click the center of the (non-tree) component at the given path, to
	 * open its context menu.
	 *
	 * @return true if a showing component resolved and the right-click was issued
	 */
	/** A right-click at a point of a component, in its own coordinates, as {@link #rightClick(String)} at its middle. */
	public static boolean rightClickAt(final String path, final Point localPt) {
		return SwingInspector.popupTriggerAt(path, localPt);
	}

	/** A left click at a point of a component, in its own coordinates, dispatched as {@link #dispatchClicks} does. */
	public static boolean clickAt(final String path, final Point localPt) {
		return SwingInspector.dispatchClicks(path, localPt, InputEvent.BUTTON1_DOWN_MASK, 1);
	}

	/**
	 * The mouse moved to a point of a component, in its own coordinates: a MOUSE_MOVED event to its listeners (for
	 * hover effects), the physical cursor left where it is.
	 */
	public static boolean moveTo(final String path, final Point localPt) {
		Component component = SwingInspector.findByPath(path);
		if (null == component || null == localPt) {
			return false;
		}
		return Boolean.TRUE.equals(SwingInspector.onEdt(() -> {
			component.dispatchEvent(new MouseEvent(component, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, localPt.x, localPt.y, 0, false, MouseEvent.NOBUTTON));
			return true;
		}));
	}

	public static boolean rightClick(final String path) {
		Point localPt = onEdt(() -> {
			Component c = findByPath(path);
			if (c == null || !c.isShowing()) {
				return null;
			}
			Dimension d = c.getSize();
			return new Point(d.width / 2, d.height / 2);
		});
		return SwingInspector.popupTriggerAt(path, localPt);
	}

	/**
	 * Deliver a click to a component as AWT events, in the component's own coordinates.
	 *
	 * <p>The counterpart to {@link #popupTriggerAt} for ordinary clicks, and the same
	 * reasoning: the physical mouse belongs to whoever is at the keyboard. Only
	 * {@link #glide} and {@link #robotClick} move it, and they say so in their names.
	 */
	private static boolean dispatchClicks(String path, Point localPt, int buttonMask,
			int clickCount) {
		if (localPt == null) {
			return false;
		}
		Component c = findByPath(path);
		if (c == null) {
			return false;
		}
		return Boolean.TRUE.equals(onEdt(() -> {
			long when = System.currentTimeMillis();
			for (int i = 1; i <= clickCount; i++) {
				for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED,
						MouseEvent.MOUSE_CLICKED }) {
					c.dispatchEvent(new MouseEvent(c, id, when, buttonMask,
							localPt.x, localPt.y, i, false, MouseEvent.BUTTON1));
				}
			}
			return true;
		}));
	}

	/**
	 * Open a component's context menu by DISPATCHING the popup trigger to it, rather
	 * than driving the physical mouse.
	 *
	 * <p>This used to be a {@link Robot} right-click at screen coordinates, which has two
	 * problems. It moves the user's real cursor and issues a real click, so a scripted run
	 * fights whoever is at the keyboard - and it lands wherever the window happens to be,
	 * so moving the window out of the way breaks it. It also needs the application to be
	 * active: run the client as a macOS accessory app (VCELL_UI_BACKGROUND=true) and a
	 * real right-click never raises the pop-up at all, while the endpoint still reports
	 * success.
	 *
	 * <p>Swing decides to show a context menu from {@code MouseEvent.isPopupTrigger()},
	 * so a press/release pair carrying that flag reaches the same listeners the real
	 * gesture would. Which button sets the flag is platform-specific - it is the PRESS on
	 * X11 and macOS and the RELEASE on Windows - so both carry it here.
	 *
	 * @param localPt where to click, in the component's own coordinates
	 */
	private static boolean popupTriggerAt(String path, Point localPt) {
		if (localPt == null) {
			return false;
		}
		Component c = findByPath(path);
		if (c == null) {
			return false;
		}
		return Boolean.TRUE.equals(onEdt(() -> {
			long when = System.currentTimeMillis();
			for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED }) {
				c.dispatchEvent(new MouseEvent(c, id, when, InputEvent.BUTTON3_DOWN_MASK,
						localPt.x, localPt.y, 1, true, MouseEvent.BUTTON3));
			}
			return true;
		}));
	}


	/** What a list item DISPLAYS, via its renderer - see {@link #comboItemText}. */
	static String listItemText(JList<?> list, int index) {
		if (index < 0 || index >= list.getModel().getSize()) {
			return null;
		}
		Object value = list.getModel().getElementAt(index);
		ListCellRenderer<? super Object> renderer = castListRenderer(list);
		if (renderer != null) {
			try {
				Component rendered = renderer.getListCellRendererComponent(
						castList(list), value, index, false, false);
				String text = renderedText(rendered);
				if (text != null && !text.isEmpty()) {
					return stripHtml(text);
				}
			} catch (RuntimeException e) {
				// fall through to the raw value
			}
		}
		return (value == null) ? null : String.valueOf(value);
	}

	/** Each piece of text a list item's renderer draws (for one drawn in parts: a name over its details, say). */
	static List<String> listItemParts(JList<?> list, int index) {
		List<String> parts = new ArrayList<>();
		ListCellRenderer<? super Object> renderer = castListRenderer(list);
		if (renderer == null || index < 0 || index >= list.getModel().getSize()) {
			return parts;
		}
		try {
			collectRenderedParts(renderer.getListCellRendererComponent(castList(list), list.getModel().getElementAt(index), index, false, false), parts);
		} catch (RuntimeException e) {
			// a renderer that can't draw it offscreen: no parts to match on
		}
		return parts;
	}

	private static void collectRenderedParts(Component c, List<String> parts) {
		String text = c instanceof JLabel ? ((JLabel) c).getText()
				: c instanceof AbstractButton ? ((AbstractButton) c).getText()
				: c instanceof JTextComponent ? ((JTextComponent) c).getText() : null;
		if (text != null && !text.isBlank()) {
			parts.add(stripHtml(text).strip());
		} else if (c instanceof Container) {
			for (Component kid : ((Container) c).getComponents()) {
				collectRenderedParts(kid, parts);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static ListCellRenderer<? super Object> castListRenderer(JList<?> l) {
		return (ListCellRenderer<? super Object>) l.getCellRenderer();
	}

	@SuppressWarnings("unchecked")
	private static JList<Object> castList(JList<?> l) {
		return (JList<Object>) l;
	}

	/**
	 * Select one or more items in a {@link JList} by their displayed text.
	 *
	 * <p>The results window's variable chooser is the case this exists for: which species
	 * are selected there decides which columns the data table has, so reading four
	 * concentrations out of a run means selecting four names first. The tutorials say
	 * "press Ctrl and click the other species", never "select rows 0, 3, 4 and 5".
	 *
	 * <p>A few lists are not like that. The geometry editor's Domain Regions list is one
	 * per connected region of the segmented image - a hundred and more of them, labelled
	 * by a region index that differs every run - and what the tutorial says about it is
	 * positional: "select all the regions except the two top ones, and Auto-Merge". For
	 * those, {@code items} may instead be a range of positions, written {@code 2-148}
	 * or open-ended as {@code 2-}. Ranges are 0-based, like the indices this returns to.
	 *
	 * @param items  displayed labels, comma-separated; more than one implies a
	 *               multi-select. Or a single {@code lo-hi} / {@code lo-} position range.
	 * @return false if the path is not a list, or if any named item is not in it - a
	 *         partial selection would silently produce a table missing columns
	 */
	public static boolean selectList(String path, final String items) {
		Component c = listAt(path);
		if (!(c instanceof JList)) {
			return false;
		}
		// A list of check boxes is ticked, not selected: what it reports is which boxes are ticked, and selecting a
		// row ticks nothing. The export dialog's variable list is one - selecting there left Start Export disabled.
		final JList<?> jl = (JList<?>) c;
		if (Boolean.TRUE.equals(onEdt(() -> checkedIndices(jl) != null))) {
			return checkListJson(path, items, true).startsWith("{\"ok\":true");
		}
		if (items.matches("\\d+-\\d*")) {
			return selectListRange((JList<?>) c, items);
		}
		return Boolean.TRUE.equals(onEdt(() -> {
			JList<?> list = (JList<?>) c;
			String[] wanted = items.split("\\s*,\\s*");
			int[] indices = new int[wanted.length];
			for (int w = 0; w < wanted.length; w++) {
				indices[w] = indexOfItem(list, wanted[w]);
				if (indices[w] < 0) {
					return false;
				}
			}
			list.setSelectedIndices(indices);
			list.ensureIndexIsVisible(indices[indices.length - 1]);
			return true;
		}));
	}

	/** The item showing this label (ignoring case), or showing it as one of its parts; -1 if none. On the EDT. */
	private static int indexOfItem(JList<?> list, String wanted) {
		for (int i = 0; i < list.getModel().getSize(); i++) {
			String label = listItemText(list, i);
			if (label != null && label.equalsIgnoreCase(wanted)) {
				return i;
			}
		}
		// an item drawn in parts (a name over details, say) also matches on any one part: the name alone
		for (int i = 0; i < list.getModel().getSize(); i++) {
			if (listItemParts(list, i).stream().anyMatch(part -> part.equalsIgnoreCase(wanted))) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * The list a selector names: the component itself, or the first list inside it - so the panel a check-box list
	 * is wrapped in (named, where its inner list is not) works as well as the list.
	 */
	private static Component listAt(String path) {
		Component c = findByPath(path);
		if (c == null || c instanceof JList) {
			return c;
		}
		return onEdt(() -> firstList(c));
	}

	private static JList<?> firstList(Component c) {
		if (c instanceof JList) {
			return (JList<?>) c;
		}
		if (c instanceof Container) {
			for (Component kid : ((Container) c).getComponents()) {
				JList<?> hit = firstList(kid);
				if (hit != null) {
					return hit;
				}
			}
		}
		return null;
	}

	/**
	 * Which items of a list of check boxes are ticked, read from what its renderer draws; null if its items are not
	 * drawn as check boxes. On the EDT.
	 */
	static List<Integer> checkedIndices(JList<?> list) {
		int size = list.getModel().getSize();
		if (size == 0) {
			return null;
		}
		List<Integer> checked = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			Component drawn = renderedItem(list, i);
			if (!(drawn instanceof javax.swing.JToggleButton)) {
				return null;
			}
			if (((AbstractButton) drawn).isSelected()) {
				checked.add(i);
			}
		}
		return checked;
	}

	private static Component renderedItem(JList<?> list, int index) {
		ListCellRenderer<? super Object> renderer = castListRenderer(list);
		if (renderer == null) {
			return null;
		}
		try {
			return renderer.getListCellRendererComponent(castList(list), list.getModel().getElementAt(index), index,
					false, false);
		} catch (RuntimeException e) {
			return null;
		}
	}

	/**
	 * Tick or untick items of a list drawn as check boxes, by their labels.
	 *
	 * <p>Such a list (VCell's {@code CheckBoxScrollList}) toggles a box on the MOUSE PRESS in its row, not on a
	 * selection change, so this presses and releases the mouse in each row whose box is not already as asked - with
	 * the box drawn at the row's left, the press lands on it - and then reads the boxes back.
	 *
	 * @param path    the list, or a component it is inside
	 * @param items   labels, comma-separated
	 * @param checked tick ({@code true}) or untick
	 * @return JSON {@code {"ok":bool,"changed":[..],"unchanged":[..],"missing":[..],"checked":[indices]}}; ok is true
	 *         when every item exists and ends up as asked
	 */
	static String checkListJson(String path, final String items, final boolean checked) {
		Component c = listAt(path);
		if (!(c instanceof JList)) {
			return "{\"ok\":false,\"error\":\"no list at '" + escape(path) + "'\"}";
		}
		final JList<?> list = (JList<?>) c;
		return onEdt(() -> {
			if (checkedIndices(list) == null) {
				return "{\"ok\":false,\"error\":\"the list's items are not check boxes; use selectList\"}";
			}
			List<String> changed = new ArrayList<>();
			List<String> unchanged = new ArrayList<>();
			List<String> missing = new ArrayList<>();
			boolean ok = true;
			List<String> names = new ArrayList<>();
			List<Integer> positions = new ArrayList<>();
			if (items.matches("\\d+-\\d*")) { // a position range, as selectList takes
				String[] ends = items.split("-", -1);
				int size = list.getModel().getSize();
				int low = Integer.parseInt(ends[0]);
				int high = ends[1].isEmpty() ? size - 1 : Integer.parseInt(ends[1]);
				if (low < 0 || high >= size || low > high) {
					return "{\"ok\":false,\"error\":\"range " + escape(items) + " is outside 0-" + (size - 1) + "\"}";
				}
				for (int i = low; i <= high; i++) {
					names.add(String.valueOf(listItemText(list, i)));
					positions.add(i);
				}
			} else {
				for (String wanted : items.split("\\s*,\\s*")) {
					names.add(wanted);
					positions.add(indexOfItem(list, wanted));
				}
			}
			for (int n = 0; n < names.size(); n++) {
				String wanted = names.get(n);
				int i = positions.get(n);
				if (i < 0) {
					missing.add(wanted);
					ok = false;
					continue;
				}
				if (isChecked(list, i) == checked) {
					unchanged.add(wanted);
					continue;
				}
				list.ensureIndexIsVisible(i);
				Rectangle cell = list.getCellBounds(i, i);
				if (cell == null) {
					ok = false;
					continue;
				}
				Point at = new Point(cell.x + Math.min(8, cell.width / 2), cell.y + cell.height / 2);
				long when = System.currentTimeMillis();
				for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED }) {
					list.dispatchEvent(new MouseEvent(list, id, when, id == MouseEvent.MOUSE_PRESSED
							? InputEvent.BUTTON1_DOWN_MASK : 0, at.x, at.y, 1, false, MouseEvent.BUTTON1));
				}
				if (isChecked(list, i) == checked) {
					changed.add(wanted);
				} else {
					ok = false;
				}
			}
			StringBuilder sb = new StringBuilder("{\"ok\":").append(ok);
			sb.append(",\"changed\":").append(jsonStrings(changed));
			sb.append(",\"unchanged\":").append(jsonStrings(unchanged));
			sb.append(",\"missing\":").append(jsonStrings(missing));
			sb.append(",\"checked\":").append(String.valueOf(checkedIndices(list)).replace(" ", ""));
			return sb.append('}').toString();
		});
	}

	private static boolean isChecked(JList<?> list, int index) {
		Component drawn = renderedItem(list, index);
		return drawn instanceof AbstractButton && ((AbstractButton) drawn).isSelected();
	}

	static String jsonStrings(List<String> values) {
		StringBuilder sb = new StringBuilder("[");
		for (int i = 0; i < values.size(); i++) {
			sb.append(i > 0 ? "," : "").append('"').append(escape(values.get(i))).append('"');
		}
		return sb.append(']').toString();
	}

	/** Select a 0-based position range, {@code lo-hi} or open-ended {@code lo-}. */
	private static boolean selectListRange(JList<?> list, String range) {
		return Boolean.TRUE.equals(onEdt(() -> {
			int size = list.getModel().getSize();
			String[] ends = range.split("-", -1);
			int low = Integer.parseInt(ends[0]);
			int high = ends[1].isEmpty() ? size - 1 : Integer.parseInt(ends[1]);
			if (low < 0 || high >= size || low > high) {
				return false;
			}
			list.setSelectionInterval(low, high);
			list.ensureIndexIsVisible(high);
			return true;
		}));
	}

	/**
	 * Select a range of pixel intensities on the geometry editor's histogram.
	 *
	 * <p>The image segmentation tools divide cleanly in two. The paint and eraser tools are
	 * irreducibly per-pixel - there is no model-level way to say which pixels they touch,
	 * and this bridge deliberately offers none. The histogram threshold is not like that:
	 * its axis is pixel VALUE, and dragging across it means "include intensities from here
	 * to here". That is a statement a script can make exactly, and durably.
	 *
	 * @param path a selector resolving to the {@link HistogramPanel}, or to its window
	 * @return false if no histogram was found - never a silent no-op
	 */
	public static boolean selectPixelRange(String path, final int low, final int high) {
		Component from = findByPath(path);
		if (from == null) {
			return false;
		}
		final HistogramPanel histogram = onEdt(() -> findHistogram(from));
		if (histogram == null) {
			return false;
		}
		return Boolean.TRUE.equals(onEdt(() -> {
			histogram.selectPixelRange(low, high);
			return true;
		}));
	}

	/** The histogram at or under {@code c}, else the one under {@code c}'s window. */
	private static HistogramPanel findHistogram(Component c) {
		HistogramPanel found = descendantHistogram(c);
		if (found != null) {
			return found;
		}
		Window w = (c instanceof Window) ? (Window) c : SwingUtilities.getWindowAncestor(c);
		return (w == null) ? null : descendantHistogram(w);
	}

	private static HistogramPanel descendantHistogram(Component c) {
		if (c instanceof HistogramPanel) {
			return (HistogramPanel) c;
		}
		if (c instanceof Container) {
			for (Component child : ((Container) c).getComponents()) {
				HistogramPanel found = descendantHistogram(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	/**
	 * Answer a file dialog with a path, through the chooser's own model.
	 *
	 * <p>A {@link JFileChooser} cannot be driven the way the rest of this bridge drives a
	 * dialog. Its visible controls are a directory listing and an approve button, and the
	 * text field that looks like somewhere to type a path is, on the Aqua look and feel,
	 * the hidden "go to folder" field - {@code setText} on it reports success and changes
	 * nothing. Typing into the listing is worse: it depends on the current directory, the
	 * sort order and the file's position in it.
	 *
	 * <p>So say what the dialog is for instead. {@code setSelectedFile} plus
	 * {@code approveSelection} is exactly what the approve button does, and it fires the
	 * same {@code APPROVE_SELECTION} action, so whatever was waiting on the dialog
	 * proceeds as it would for a real choice.
	 *
	 * @param path a selector resolving to the chooser, or to anything inside its window
	 * @param file absolute path to select; may be a directory for a chooser that wants one
	 * @return false if no chooser was found, or if the path names nothing that could be
	 *         chosen - the two ways this silently does nothing otherwise. A SAVE dialog's
	 *         target does not exist yet, so a writable parent directory is enough.
	 */
	public static boolean chooseFile(String path, final String file) {
		java.io.File target = new java.io.File(file);
		java.io.File parent = target.getParentFile();
		if (!target.exists() && (parent == null || !parent.isDirectory())) {
			return false;
		}
		Component from = findByPath(path);
		if (from == null) {
			return false;
		}
		final javax.swing.JFileChooser chooser = onEdt(() -> findChooser(from));
		if (chooser == null) {
			return false;
		}
		return Boolean.TRUE.equals(onEdt(() -> {
			if (target.isDirectory()) {
				chooser.setCurrentDirectory(target);
			}
			chooser.setSelectedFile(target);
			chooser.approveSelection();
			return true;
		}));
	}

	/** The chooser at or under {@code c}, else the one under {@code c}'s window. */
	private static javax.swing.JFileChooser findChooser(Component c) {
		javax.swing.JFileChooser found = descendantChooser(c);
		if (found != null) {
			return found;
		}
		Window w = (c instanceof Window) ? (Window) c : SwingUtilities.getWindowAncestor(c);
		return (w == null) ? null : descendantChooser(w);
	}

	private static javax.swing.JFileChooser descendantChooser(Component c) {
		if (c instanceof javax.swing.JFileChooser) {
			return (javax.swing.JFileChooser) c;
		}
		if (c instanceof Container) {
			for (Component child : ((Container) c).getComponents()) {
				javax.swing.JFileChooser found = descendantChooser(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	/**
	 * Select an item in a {@link JComboBox}, by its displayed text.
	 *
	 * <p>The tutorials name these by label - "select General [uM/s]", "select IDA
	 * (Variable Order, Variable Time Step)", "select Circle" - and never by position,
	 * which is the right instinct: the list of solvers and kinetic types grows between
	 * releases. Matching is exact first, then by prefix, so a caller may pass the part
	 * of the label a human would say.
	 *
	 * <p>Selection goes through {@code setSelectedIndex}, which fires the same
	 * {@code ActionEvent} the pop-up does, so dependent panels rebuild as they would
	 * for a real choice.
	 *
	 * @return false if the path is not a combo box or nothing matched - never a silent
	 *         no-op leaving the previous selection in place
	 */
	public static boolean selectCombo(String path, final String item) {
		Component c = findByPath(path);
		if (!(c instanceof JComboBox)) {
			return false;
		}
		// find the item first, select it second: a selection listener may open a modal dialog, and the recording
		// must contain the step even though the selection does not come back here until that dialog is answered
		Integer picked = onEdt(() -> {
			JComboBox<?> cb = (JComboBox<?>) c;
			int fallback = -1;
			for (int i = 0; i < cb.getItemCount(); i++) {
				String label = comboItemText(cb, i);
				if (label == null) {
					continue;
				}
				if (label.equalsIgnoreCase(item)) {
					return i;
				}
				if (fallback < 0 && label.toLowerCase().startsWith(item.toLowerCase())) {
					fallback = i;
				}
			}
			return fallback;
		});
		if (picked == null || picked < 0) {
			return false;
		}
		UiRecorder.noteSelectCombo(c, picked, item);
		final int index = picked;
		onEdt(() -> {
			((JComboBox<?>) c).setSelectedIndex(index);
			return null;
		});
		return true;
	}

	/**
	 * Commit a value into one table cell through the table's own model.
	 *
	 * <p>Every one of these editor tables states the model one value per column, and the
	 * tutorials read the same way: "type 20 in the Diffusion Constant column". Driving
	 * that as a double-click plus a setText means addressing the cell editor, which is a
	 * transient component created on edit and destroyed on commit, with no name to hold
	 * onto. Going through {@code setValueAt} instead targets what the editor itself calls
	 * when the user presses Enter, so validation and side effects are the real ones - in
	 * VCell that includes creating a row from the "(add new here)" placeholder.
	 *
	 * <p>The value arrives over HTTP as text, but a checkbox column is not a text column:
	 * its model casts what it is handed straight to {@link Boolean}, so passing a String
	 * throws on the EDT and the caller sees nothing but a cell that did not change. The
	 * column's own declared class says which columns those are, so convert for them.
	 *
	 * @param row    view row index
	 * @param column view column index
	 * @return false if the path is not a table, the cell is out of range, or the model
	 *         declares the cell read-only - never silently a no-op
	 */
	public static boolean setCell(String path, final int row, final int column,
			final String value) {
		Component c = findByPath(path);
		if (!(c instanceof JTable)) {
			return false;
		}
		final JTable table = (JTable) c;
		// read before the edit: an edit that opens a modal dialog does not come back here until it is answered
		final String[] noted = onEdt(() -> (row >= 0 && row < table.getRowCount() && column >= 0
				&& column < table.getColumnCount())
						? new String[] { table.getColumnCount() > 0 ? cellText(table, row, 0) : null, table.getColumnName(column) }
						: null);
		Boolean ok;
		try {
			ok = onEdt(() -> {
				JTable t = (JTable) c;
				if (row < 0 || row >= t.getRowCount() || column < 0 || column >= t.getColumnCount()) {
					return false;
				}
				if (!t.isCellEditable(row, column)) {
					return false;
				}
				Object typed = value;
				Class<?> columnClass = t.getColumnClass(column);
				if (columnClass == Boolean.class || columnClass == Boolean.TYPE) {
					typed = Boolean.valueOf("true".equalsIgnoreCase(value) || "1".equals(value));
				} else if (columnClass != String.class && columnClass != Object.class) {
					Object item = comboItemMatching(t, row, column, value);
					if (item != null) {
						typed = item;
					}
				}
				t.setValueAt(typed, row, column);
				return true;
			});
		} catch (BlockedByModal pending) {
			// the edit happened and its model is showing a dialog (a veto): a recording must still contain it
			if (noted != null) {
				UiRecorder.noteSetCell(c, row, noted[0], column, noted[1], value);
			}
			throw pending;
		}
		if (Boolean.TRUE.equals(ok) && noted != null) {
			UiRecorder.noteSetCell(c, row, noted[0], column, noted[1], value);
		}
		return Boolean.TRUE.equals(ok);
	}

	/**
	 * The item in this cell's combo-box editor whose displayed text is {@code text}.
	 *
	 * <p>Some columns are not text columns and not checkboxes either: they hold a model
	 * OBJECT and their editor is a combo box of the objects that are legal there. The
	 * SpringSaLaD site table is the clearest case - its Location column declares
	 * {@code Structure.class}, and its model does {@code if (aValue instanceof Structure)}
	 * and otherwise returns, so handing it a String changes nothing and reports nothing.
	 *
	 * <p>The editor already holds the legal values, so the string a caller would read off
	 * the screen can be turned back into the object the model wants. Columns whose editor
	 * is not a combo box (a plain text field, an Expression column) return null here and
	 * keep the String, which is what those models expect.
	 */
	private static Object comboItemMatching(JTable table, int row, int column, String text) {
		javax.swing.table.TableCellEditor editor = table.getCellEditor(row, column);
		if (!(editor instanceof javax.swing.DefaultCellEditor)) {
			return null;
		}
		Component c = ((javax.swing.DefaultCellEditor) editor).getComponent();
		if (!(c instanceof JComboBox)) {
			return null;
		}
		JComboBox<?> combo = (JComboBox<?>) c;
		for (int i = 0; i < combo.getItemCount(); i++) {
			Object item = combo.getItemAt(i);
			if (item != null && text.equals(String.valueOf(item))) {
				return item;
			}
		}
		// second pass through the renderer, for items whose toString() is not what is shown
		for (int i = 0; i < combo.getItemCount(); i++) {
			if (text.equals(comboItemText(combo, i))) {
				return combo.getItemAt(i);
			}
		}
		return null;
	}

	/**
	 * Set the text of a {@link JTextComponent} at the given path. This drives the
	 * document model directly (firing document listeners); it does not simulate
	 * per-key events.
	 *
	 * @param commit if true and the target is a {@link JTextField}, also fire its
	 *               action event (equivalent to pressing Enter), which is how many
	 *               VCell fields commit their value
	 * @return true if a text component resolved and was updated
	 */
	public static boolean setText(String path, String text, boolean commit) {
		Component c = findByPath(path);
		if (!(c instanceof JTextComponent)) {
			return false;
		}
		UiRecorder.noteSetText((JTextComponent) c, text, commit);
		onEdt(() -> {
			JTextComponent tc = (JTextComponent) c;
			tc.setText(text);
			if (commit) {
				if (tc instanceof JTextField) {
					((JTextField) tc).postActionEvent();
				}
				// Much of VCell's older GUI commits a field on focusLost, not on Enter:
				// TimeBoundsPanel, the mesh and output panels all read getText() from a
				// FocusListener. setText moves no focus, so without this the value is
				// merely DISPLAYED and then silently discarded - the dialog reopens
				// showing the old number and the script appears to have done nothing.
				//
				// The listeners are called directly rather than through dispatchEvent:
				// AWT routes focus events via the KeyboardFocusManager, which drops a
				// synthetic FOCUS_LOST aimed at a component that never held focus, so
				// dispatching one is silently a no-op. Requesting real focus and then
				// transferring it away would also work, but depends on the window being
				// focused - untrue for a scripted run behind other windows.
				FocusEvent lost = new FocusEvent(tc, FocusEvent.FOCUS_LOST, false, null);
				for (FocusListener fl : tc.getFocusListeners()) {
					fl.focusLost(lost);
				}
			}
			return null;
		});
		return true;
	}

	/**
	 * Select a tab by index on a {@link JTabbedPane} at the given path.
	 *
	 * @return true if the pane resolved and the index was valid
	 */
	public static boolean selectTab(String path, int index) {
		return selectTab(path, index, null);
	}

	/**
	 * Select a tab, by its TITLE when one is given and the index only as a fallback.
	 *
	 * <p>An index is not a durable way to name a tab here. The application tab strip is
	 * built from the application itself: a spatial application shows Geometry,
	 * Specifications, Protocols and Simulations, while a non-spatial one also carries
	 * Parameter Estimation - so "index 3" is Simulations in one and something else in
	 * the other. Same argument as row text and column headers.
	 */
	public static boolean selectTab(String path, final int index, final String title) {
		Component c = findByPath(path);
		if (!(c instanceof JTabbedPane)) {
			return false;
		}
		return Boolean.TRUE.equals(onEdt(() -> {
			JTabbedPane tp = (JTabbedPane) c;
			int target = -1;
			if (title != null && !title.isEmpty()) {
				for (int i = 0; i < tp.getTabCount(); i++) {
					if (title.equals(tp.getTitleAt(i))) {
						target = i;
						break;
					}
				}
			}
			if (target < 0) {
				target = index;
			}
			if (target < 0 || target >= tp.getTabCount()) {
				return false;
			}
			UiRecorder.noteTab(tp, target);
			tp.setSelectedIndex(target);
			return true;
		}));
	}

	// ---------------------------------------------------------------------
	// Deep inspection of a single component
	// ---------------------------------------------------------------------

	/**
	 * Extended property dump for one component — everything the tree dump
	 * deliberately omits for brevity: full class hierarchy, focus state,
	 * colors/font, accessible role/name/description, widget-specific detail
	 * and listener counts.
	 */
	public static String propsJson(final String selector) {
		return onEdt(() -> {
			Component c = findByPath(selector);
			if (c == null) {
				return "{\"error\":\"selector did not resolve\"}";
			}
			StringBuilder sb = new StringBuilder(1024);
			sb.append('{');
			kv(sb, "id", idFor(c));
			sb.append(",\"classChain\":[");
			boolean first = true;
			for (Class<?> k = c.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
				if (!first) {
					sb.append(',');
				}
				first = false;
				sb.append('"').append(escape(k.getName())).append('"');
			}
			sb.append(']');
			comma(sb);
			kv(sb, "name", nz(c.getName()));
			String text = textOf(c);
			if (text != null) {
				comma(sb);
				kv(sb, "text", text.length() <= 2000 ? text : text.substring(0, 2000) + "…");
			}
			comma(sb);
			raw(sb, "visible", c.isVisible());
			comma(sb);
			raw(sb, "showing", c.isShowing());
			comma(sb);
			raw(sb, "enabled", c.isEnabled());
			comma(sb);
			raw(sb, "focusable", c.isFocusable());
			comma(sb);
			raw(sb, "hasFocus", c.hasFocus());
			comma(sb);
			raw(sb, "opaque", c.isOpaque());
			Rectangle b = c.getBounds();
			sb.append(",\"bounds\":{\"x\":").append(b.x).append(",\"y\":").append(b.y)
					.append(",\"w\":").append(b.width).append(",\"h\":").append(b.height).append('}');
			if (c.isShowing()) {
				Point p = c.getLocationOnScreen();
				sb.append(",\"screen\":{\"x\":").append(p.x).append(",\"y\":").append(p.y).append('}');
			}
			java.awt.Font f = c.getFont();
			if (f != null) {
				sb.append(",\"font\":\"").append(escape(f.getName() + ' ' + f.getSize()
						+ (f.isBold() ? " bold" : "") + (f.isItalic() ? " italic" : ""))).append('"');
			}
			sb.append(",\"foreground\":\"").append(hexColor(c.getForeground()));
			sb.append("\",\"background\":\"").append(hexColor(c.getBackground())).append('"');
			if (c instanceof JComponent) {
				JComponent jc = (JComponent) c;
				if (jc.getToolTipText() != null) {
					comma(sb);
					kv(sb, "tooltip", jc.getToolTipText());
				}
				if (jc.getBorder() != null) {
					comma(sb);
					kv(sb, "border", jc.getBorder().getClass().getName());
				}
			}
			javax.accessibility.AccessibleContext ac = c.getAccessibleContext();
			if (ac != null) {
				sb.append(",\"accessible\":{");
				kv(sb, "role", ac.getAccessibleRole().toDisplayString());
				comma(sb);
				kv(sb, "name", nz(ac.getAccessibleName()));
				comma(sb);
				kv(sb, "description", nz(ac.getAccessibleDescription()));
				sb.append('}');
			}
			if (c instanceof AbstractButton) {
				AbstractButton btn = (AbstractButton) c;
				comma(sb);
				kv(sb, "actionCommand", nz(btn.getActionCommand()));
				comma(sb);
				raw(sb, "selected", btn.isSelected());
			}
			if (c instanceof JTextComponent) {
				JTextComponent tc = (JTextComponent) c;
				comma(sb);
				raw(sb, "editable", tc.isEditable());
				sb.append(",\"caretPosition\":").append(tc.getCaretPosition());
				sb.append(",\"documentLength\":").append(tc.getDocument().getLength());
			}
			sb.append(",\"listeners\":{");
			if (c instanceof AbstractButton) {
				sb.append("\"action\":").append(((AbstractButton) c).getActionListeners().length).append(',');
			}
			sb.append("\"mouse\":").append(c.getMouseListeners().length);
			sb.append(",\"key\":").append(c.getKeyListeners().length);
			sb.append(",\"focus\":").append(c.getFocusListeners().length);
			sb.append('}');
			sb.append('}');
			return sb.toString();
		});
	}

	private static String hexColor(java.awt.Color c) {
		return c == null ? "" : String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
	}

	// ---------------------------------------------------------------------
	// Highlight: show a human where a selector points
	// ---------------------------------------------------------------------

	private static final class GlassState {
		final Component pane;
		final boolean wasVisible;

		GlassState(Component pane, boolean wasVisible) {
			this.pane = pane;
			this.wasVisible = wasVisible;
		}
	}

	/** Original glass pane per root, saved while a highlight overlay is up. EDT-confined. */
	private static final java.util.Map<javax.swing.JRootPane, GlassState> savedGlass = new java.util.IdentityHashMap<>();

	/**
	 * Flash a translucent red overlay over the component so a human watching the
	 * screen can see what a selector resolves to. Swaps the window's glass pane
	 * for the duration and restores the original (and its visibility — VCell
	 * uses visible glass panes to block input during long tasks) afterwards.
	 *
	 * @return true if the component resolved and is showing
	 */
	public static boolean highlight(final String selector, final int durationMs) {
		return Boolean.TRUE.equals(onEdt(() -> {
			Component c = findByPath(selector);
			if (c == null || !c.isShowing()) {
				return false;
			}
			javax.swing.JRootPane root = SwingUtilities.getRootPane(c);
			if (root == null) {
				return false;
			}
			if (!savedGlass.containsKey(root)) {
				Component old = root.getGlassPane();
				savedGlass.put(root, new GlassState(old, old != null && old.isVisible()));
			}
			final Rectangle r = (c.getParent() == null) ? new Rectangle(0, 0, c.getWidth(), c.getHeight())
					: SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), root.getGlassPane());
			JComponent overlay = new JComponent() {
				@Override
				protected void paintComponent(java.awt.Graphics g) {
					java.awt.Graphics2D g2 = (java.awt.Graphics2D) g;
					g2.setColor(new java.awt.Color(255, 0, 0, 60));
					g2.fillRect(r.x, r.y, r.width, r.height);
					g2.setStroke(new java.awt.BasicStroke(3f));
					g2.setColor(java.awt.Color.RED);
					g2.drawRect(r.x, r.y, r.width, r.height);
				}
			};
			overlay.setOpaque(false);
			root.setGlassPane(overlay);
			overlay.setVisible(true);
			javax.swing.Timer timer = new javax.swing.Timer(durationMs, e -> {
				GlassState orig = savedGlass.remove(root);
				if (orig != null && orig.pane != null) {
					root.setGlassPane(orig.pane);
					orig.pane.setVisible(orig.wasVisible);
				}
			});
			timer.setRepeats(false);
			timer.start();
			return true;
		}));
	}

	// ---------------------------------------------------------------------
	// Screenshots
	// ---------------------------------------------------------------------

	/**
	 * Render a window to a PNG by asking Swing to paint it into an off-screen
	 * buffer ({@link Component#printAll}). Unlike a Robot screen grab this shows
	 * the window's own content even when other applications overlap it, and it
	 * does not require the window to be front-most.
	 *
	 * @param windowIndex index into {@link #showingWindows()}, or -1 for the
	 *                    active/focused window
	 * @param outDir      directory to write into (created if needed)
	 * @return the written file
	 */
	public static File screenshot(int windowIndex, File outDir) throws Exception {
		return screenshot(windowIndex, outDir, 1.0, null);
	}

	/**
	 * As above, but scaled and named.
	 *
	 * <p>Scaling belongs here rather than in a caller because the help system wants images under
	 * 500KB ({@code HelpBookTest.PREFERRED_MAX_IMAGE_BYTES}), and a full-size capture of a
	 * maximised window blows past that. Doing it in Java keeps documentation capture free of
	 * platform image tools.
	 *
	 * @param scale multiplier, 1.0 for full size
	 * @param name  base file name without extension, or null for the default
	 */
	public static File screenshot(int windowIndex, File outDir, double scale, String name) throws Exception {
		return screenshot(windowIndex, null, outDir, scale, name);
	}

	/** @param only the window to capture (then {@code windowIndex} only names the file), or null */
	static File screenshot(int windowIndex, final Window only, File outDir, double scale, String name) throws Exception {
		if (GraphicsEnvironment.isHeadless()) {
			throw new IllegalStateException("cannot screenshot in a headless environment");
		}
		final BufferedImage img = onEdt(() -> {
			List<Window> windows = new ArrayList<>();
			for (Window w : Window.getWindows()) {
				if (w.isShowing()) {
					windows.add(w);
				}
			}
			Window target = null;
			if (only != null) {
				target = only.isShowing() ? only : null;
			} else if (windowIndex >= 0 && windowIndex < windows.size()) {
				target = windows.get(windowIndex);
			} else {
				for (Window w : windows) {
					if (w.isActive()) {
						target = w;
						break;
					}
				}
				if (target == null && !windows.isEmpty()) {
					target = windows.get(windows.size() - 1);
				}
			}
			if (target == null || target.getWidth() <= 0 || target.getHeight() <= 0) {
				return null;
			}
			BufferedImage buf = new BufferedImage(target.getWidth(), target.getHeight(), BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g = buf.createGraphics();
			try {
				target.printAll(g);
			} finally {
				g.dispose();
			}
			return buf;
		});
		if (img == null) {
			throw new IllegalStateException("no showing window to capture (index=" + windowIndex + ")");
		}
		BufferedImage written = img;
		if (scale > 0 && scale != 1.0) {
			int w = Math.max(1, (int) Math.round(img.getWidth() * scale));
			int h = Math.max(1, (int) Math.round(img.getHeight() * scale));
			BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g2 = scaled.createGraphics();
			try {
				g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
						java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				g2.drawImage(img, 0, 0, w, h, null);
			} finally {
				g2.dispose();
			}
			written = scaled;
		}
		outDir.mkdirs();
		String base = (name != null && !name.isEmpty()) ? name
				: "vcell-window-" + (windowIndex < 0 ? "active" : windowIndex);
		File out = new File(outDir, base + ".png");
		ImageIO.write(written, "png", out);
		return out;
	}

	// ---------------------------------------------------------------------
	// EDT + JSON helpers
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// Selector emission and the real-input (Robot) driver.
	//
	// The endpoints above answer "act on the component I name". These two
	// sections answer the inverse questions a recorder and a demo replay ask:
	// "what selector names THIS component?" and "drive it the way a hand would,
	// with the cursor actually moving there".
	// ---------------------------------------------------------------------

	/**
	 * Find a row of a {@link JTree} or {@link JTable} by what it displays, searching the
	 * whole model rather than the capped serialization in {@code /tree}.
	 *
	 * <p>Two reasons this is not optional. The dump stops at {@link #MAX_TABLE_ROWS} /
	 * {@link #MAX_TREE_ROWS} rows and says so, so anything further down is unreachable from
	 * it - a file chooser in a 137-entry directory, a database tree of a thousand models.
	 * And a row INDEX is not a durable way to name a thing: the same model sits at a
	 * different row as soon as anything above it changes, so a script that has to survive
	 * needs to ask for a row by its text.
	 *
	 * @param exact  match the displayed text exactly, else case-insensitive substring
	 * @return JSON {@code {"row": N, "text": "..."}}, or {@code {"row": -1}} if not found
	 */
	public static String findRowJson(String path, final String query, final boolean exact) {
		return findRowJson(path, query, exact, null);
	}

	/**
	 * As above, but able to match on the row's application type rather than its label.
	 *
	 * <p>This is the only reliable way to find, say, the SpringSaLaD application: a model
	 * carries zero or more applications of any type in any order, the names are whatever
	 * the author chose ("Application2", "Copy of Application0"), and on screen only the
	 * icon distinguishes them. The type is a property of the model, so ask the model.
	 *
	 * @param appType a {@link SimulationContext.Application} name - {@code SPRINGSALAD},
	 *                {@code RULE_BASED_STOCHASTIC}, {@code NETWORK_DETERMINISTIC},
	 *                {@code NETWORK_STOCHASTIC} - or null to match on text instead
	 */
	public static String findRowJson(String path, final String query, final boolean exact,
			final String appType) {
		return findRowJson(path, query, exact, appType, 0);
	}

	/**
	 * As above, but searching a nominated column rather than the first.
	 *
	 * <p>Column 0 is the row's identity in most of these tables, but not all: a spatial
	 * process's parameter table leads with a prose description ("surface velocity (x
	 * coord)") and carries the name the tutorial actually says - {@code velocityX} - in
	 * the next column. Searching only column 0 there finds nothing and returns -1, which
	 * the caller then feeds to setCell as a row index.
	 *
	 * @param searchColumn view column index to match against
	 */
	public static String findRowJson(String path, final String query, final boolean exact,
			final String appType, final int searchColumn) {
		Component c = findByPath(path);
		if (c == null) {
			return "{\"error\":\"selector did not resolve\",\"row\":-1}";
		}
		String[] found = onEdt(() -> {
			int count;
			if (c instanceof JTree) {
				count = ((JTree) c).getRowCount();
			} else if (c instanceof JTable) {
				count = ((JTable) c).getRowCount();
			} else {
				return null;
			}
			for (int row = 0; row < count; row++) {
				if (appType != null) {
					if (!(c instanceof JTree)) {
						return null;
					}
					javax.swing.tree.TreePath tp = ((JTree) c).getPathForRow(row);
					if (tp != null && appType.equalsIgnoreCase(applicationTypeOf(tp))) {
						return new String[] { String.valueOf(row), rowText((JTree) c, row) };
					}
					continue;
				}
				String text;
				if (c instanceof JTree) {
					text = rowText((JTree) c, row);
				} else {
					JTable t = (JTable) c;
					int sc = (searchColumn > 0 && searchColumn < t.getColumnCount()) ? searchColumn : 0;
					text = (t.getColumnCount() > 0) ? cellText(t, row, sc) : null;
				}
				if (text == null) {
					continue;
				}
				// A file chooser reports absolute paths; callers think in file names, so a
				// trailing path segment counts as a match too.
				String tail = text;
				int slash = Math.max(tail.lastIndexOf('/'), tail.lastIndexOf('\\'));
				if (slash >= 0 && slash < tail.length() - 1) {
					tail = tail.substring(slash + 1);
				}
				boolean hit = exact
						? (text.equals(query) || tail.equals(query))
						: (text.toLowerCase().contains(query.toLowerCase())
								|| tail.toLowerCase().contains(query.toLowerCase()));
				if (hit) {
					return new String[] { String.valueOf(row), text };
				}
			}
			return new String[] { "-1", null };
		});
		if (found == null) {
			return "{\"error\":\"not a JTree or JTable\",\"row\":-1}";
		}
		String text = found[1];
		return "{\"row\":" + found[0]
				+ (text == null ? "" : ",\"text\":\"" + escape(text) + "\"") + '}';
	}


	/**
	 * Read one table cell's DISPLAYED text, without the row cap the tree dump applies.
	 *
	 * <p>{@link #dumpJson} truncates a table to the first 25 rows, which is the right
	 * default for reading a UI but useless for reading a RESULT: a simulation's steady
	 * state is the last row of a series hundreds long, and that is exactly the row a
	 * tutorial copies forward into its next application. The row count itself is already
	 * reported un-truncated, so a caller can ask for the final row by index.
	 *
	 * @param row    view row index; negative counts back from the end, so -1 is the last row
	 * @param column view column index
	 */
	public static String readCellJson(String path, final int row, final int column) {
		Component c = findByPath(path);
		if (!(c instanceof JTable)) {
			return "{\"error\":\"selector is not a JTable\"}";
		}
		String[] found = onEdt(() -> {
			JTable t = (JTable) c;
			int r = (row < 0) ? t.getRowCount() + row : row;
			if (r < 0 || r >= t.getRowCount() || column < 0 || column >= t.getColumnCount()) {
				return null;
			}
			return new String[] { String.valueOf(r), cellText(t, r, column),
					t.getColumnName(column), String.valueOf(t.getRowCount()) };
		});
		if (found == null) {
			return "{\"error\":\"row or column out of range\"}";
		}
		return "{\"row\":" + found[0]
				+ ",\"column\":" + column
				+ ",\"columnName\":\"" + escape(nz(found[2])) + '"'
				+ ",\"rowCount\":" + found[3]
				+ ",\"value\":" + (found[1] == null ? "null" : "\"" + escape(found[1]) + "\"")
				+ '}';
	}

	/**
	 * Resolve a table column by its HEADER TEXT to its current view index.
	 *
	 * <p>Same argument as {@link #findRowJson}, one axis over. These editor tables carry
	 * one model value per column - initial condition, diffusion constant, size - so a
	 * script naming a column by index edits whatever happens to sit in that position
	 * today. The header is what a tutorial actually names, and what survives a reorder.
	 *
	 * <p>Matching is case-insensitive, exact first and then by prefix, so a caller may
	 * say "Initial Condition" for a header rendered as "Initial Condition (uM)".
	 */
	public static String findColumnJson(String path, final String header) {
		Component c = findByPath(path);
		if (!(c instanceof JTable)) {
			return "{\"error\":\"selector is not a JTable\",\"column\":-1}";
		}
		String[] found = onEdt(() -> {
			JTable t = (JTable) c;
			int fallback = -1;
			for (int col = 0; col < t.getColumnCount(); col++) {
				String name = t.getColumnName(col);
				if (name == null) {
					continue;
				}
				if (name.equalsIgnoreCase(header)) {
					return new String[] { String.valueOf(col), name };
				}
				if (fallback < 0 && name.toLowerCase().startsWith(header.toLowerCase())) {
					fallback = col;
				}
			}
			return (fallback < 0)
					? new String[] { "-1", null }
					: new String[] { String.valueOf(fallback), t.getColumnName(fallback) };
		});
		String name = found[1];
		return "{\"column\":" + found[0]
				+ (name == null ? "" : ",\"name\":\"" + escape(name) + "\"") + '}';
	}

	/** @return the screen centre of one tree row, table row or tab, or null if unresolvable. */
	private static Point rowCenterOnScreen(final Component c, final int row) {
		return onEdt(() -> {
			if (!c.isShowing()) {
				return null;
			}
			Rectangle r;
			if (c instanceof JTabbedPane) {
				JTabbedPane tp = (JTabbedPane) c;
				if (row < 0 || row >= tp.getTabCount()) {
					return null;
				}
				r = tp.getBoundsAt(row); // a tab is a "row" for aiming purposes
			} else if (c instanceof JTree) {
				r = ((JTree) c).getRowBounds(row);
			} else if (c instanceof JTable) {
				JTable t = (JTable) c;
				if (row < 0 || row >= t.getRowCount()) {
					return null;
				}
				r = t.getCellRect(row, 0, true);
			} else {
				return null;
			}
			if (r == null) {
				return null;
			}
			Point loc = c.getLocationOnScreen();
			return new Point(loc.x + r.x + Math.min(r.width / 2, 60), loc.y + r.y + r.height / 2);
		});
	}

	/** @return the centre of the component in screen coordinates, or null if it is not showing. */
	private static Point centerOnScreen(final Component c) {
		return onEdt(() -> {
			if (!c.isShowing()) {
				return null;
			}
			Point loc = c.getLocationOnScreen();
			Dimension d = c.getSize();
			return new Point(loc.x + d.width / 2, loc.y + d.height / 2);
		});
	}

	/**
	 * The node path of a live component — the inverse of {@link #findByPath(String)}'s
	 * third selector form, computed by walking up to the owning window.
	 *
	 * @return e.g. {@code "0/3/2"}, or null if the component is not inside a showing window
	 */
	static String pathOf(final Component c) {
		if (c == null) {
			return null;
		}
		return onEdt(() -> {
			LinkedList<Integer> indices = new LinkedList<>();
			Component cur = c;
			while (!(cur instanceof Window)) {
				Container parent = cur.getParent();
				if (parent == null) {
					return null; // detached from any window
				}
				Component[] kids = parent.getComponents();
				int found = -1;
				for (int i = 0; i < kids.length; i++) {
					if (kids[i] == cur) {
						found = i;
						break;
					}
				}
				if (found < 0) {
					return null;
				}
				indices.addFirst(found);
				cur = parent;
			}
			List<Window> windows = showingWindows();
			int windowIndex = -1;
			for (int i = 0; i < windows.size(); i++) {
				if (windows.get(i) == cur) {
					windowIndex = i;
					break;
				}
			}
			if (windowIndex < 0) {
				return null;
			}
			StringBuilder sb = new StringBuilder().append(windowIndex);
			for (int i : indices) {
				sb.append('/').append(i);
			}
			return sb.toString();
		});
	}

	/**
	 * The most durable selector that resolves to this component, for a recorder writing a
	 * script meant to survive into later sessions.
	 *
	 * <p>Preference order is deliberate and is NOT the same as "most specific":
	 * <ol>
	 * <li>{@code name=Foo} — survives layout changes, so it still works after the UI is
	 *     rearranged. An {@code [index]} is added only when a bare name would resolve to a
	 *     different component than this one.</li>
	 * <li>{@code 0/3/2} — structural, so it at least survives a restart.</li>
	 * <li>{@code c42} — last resort. Registry ids are stable only <i>within</i> a session, so
	 *     a recording that leans on one replays correctly today and resolves to nothing
	 *     tomorrow.</li>
	 * </ol>
	 *
	 * @return a selector accepted by {@link #findByPath(String)}, never null
	 */
	static String bestSelector(final Component c) {
		if (c == null) {
			return null;
		}
		String name = onEdt(c::getName);
		if (name != null && !name.isEmpty()) {
			final String targetName = name;
			String selector = onEdt(() -> {
				List<PathMatch> matches = collectAll(null, targetName, null, null);
				if (matches.size() <= 1) {
					return "name=" + targetName;
				}
				// does the unqualified form land on THIS component? (a showing match wins,
				// mirroring findByNameSelector, so the common case needs no index at all)
				Component unqualified = null;
				for (PathMatch pm : matches) {
					if (pm.component.isShowing()) {
						unqualified = pm.component;
						break;
					}
				}
				if (unqualified == null) {
					unqualified = matches.get(0).component;
				}
				if (unqualified == c) {
					return "name=" + targetName;
				}
				for (int i = 0; i < matches.size(); i++) {
					if (matches.get(i).component == c) {
						return "name=" + targetName + "[" + i + "]";
					}
				}
				return null; // named, but not reachable by that name — fall through
			});
			if (selector != null) {
				return selector;
			}
		}
		// No usable name, but a label that IS the identity. Menu and popup items are the
		// case that matters: VCell builds them on the fly, none of them is named, and a
		// recorded node path for a pop-up encodes both the window index and the item's
		// position in a menu whose contents depend on the model. Restricted to buttons
		// and menu items on purpose - a JLabel's text is often a live value, which would
		// make a selector that goes stale the moment the value changes.
		if (c instanceof AbstractButton) {
			String text = onEdt(() -> textOf(c));
			if (text != null && !text.isEmpty() && text.length() <= 80) {
				String candidate = "text=" + text;
				// Only claim it if it actually resolves BACK to this component.
				if (findByPath(candidate) == c) {
					return candidate;
				}
			}
		}
		String path = pathOf(c);
		return path != null ? path : idFor(c);
	}

	/**
	 * Move the real cursor to the component, easing in and out the way a hand does.
	 *
	 * <p>Only useful for a watched replay: {@link #click(String)} fires buttons through
	 * {@code doClick()} and never moves the pointer, which is right for a test and wrong for
	 * a recording someone is going to film — the UI changes with no cursor anywhere near it.
	 *
	 * @return true if the component resolved and is on screen
	 */
	public static boolean glide(String path, int ms) {
		Component c = findByPath(path);
		if (c == null) {
			return false;
		}
		Point target = centerOnScreen(c);
		if (target == null) {
			return false;
		}
		try {
			Robot robot = new Robot();
			java.awt.PointerInfo pi = MouseInfo.getPointerInfo();
			Point from = (pi == null) ? target : pi.getLocation();
			int hops = Math.max(1, ms / 15);
			for (int i = 1; i <= hops; i++) {
				double t = (double) i / hops;
				double eased = t * t * (3 - 2 * t); // smoothstep: accelerate, then settle
				robot.mouseMove((int) Math.round(from.x + (target.x - from.x) * eased),
						(int) Math.round(from.y + (target.y - from.y) * eased));
				robot.delay(15);
			}
			return true;
		} catch (Exception e) {
			throw new RuntimeException("robot glide failed towards " + target, e);
		}
	}

	/**
	 * Click via real native press/release rather than {@code doClick()}.
	 *
	 * <p>Two things need this. A filmed replay needs the cursor to be where the click lands.
	 * And {@link UiRecorder} can only see input that reaches the AWT event queue — a
	 * {@code doClick()} calls its listeners directly and is invisible to it — so this is the
	 * only way to drive a button while recording.
	 *
	 * <p>Unlike {@link #click(String)} this blocks until the press is delivered, so a button
	 * that opens a modal dialog will hold the calling request until the dialog is up.
	 *
	 * @return true if the component resolved and is on screen
	 */
	public static boolean robotClick(String path, int glideMs) {
		return robotClick(path, glideMs, -1);
	}

	/**
	 * As above, but aimed at one row of a {@link JTree} or {@link JTable}, or one tab of a
	 * {@link JTabbedPane}.
	 *
	 * <p>Needed because {@code /selectTreeRow} and {@code /selectTableRow} act through the
	 * selection model, which posts no input event and so is invisible to
	 * {@link UiRecorder}. Tree navigation is how most of VCell is reached, so without this
	 * a scripted recording session could not capture the app's commonest interaction.
	 *
	 * @param row row to aim at, or -1 for the component's centre
	 */
	public static boolean robotClick(String path, int glideMs, final int row) {
		Component c = findByPath(path);
		if (c == null) {
			return false;
		}
		Point rowPoint = (row < 0) ? null : rowCenterOnScreen(c, row);
		if (row >= 0 && rowPoint == null) {
			return false;
		}
		if (rowPoint == null && glideMs > 0 && !glide(path, glideMs)) {
			return false;
		}
		Point target = (rowPoint != null) ? rowPoint : centerOnScreen(c);
		if (target == null) {
			return false;
		}
		try {
			Robot robot = new Robot();
			robot.mouseMove(target.x, target.y);
			robot.delay(40);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.delay(40);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			return true;
		} catch (Exception e) {
			throw new RuntimeException("robot click failed at " + target, e);
		}
	}

	static <T> T onEdt(Supplier<T> supplier) {
		if (SwingUtilities.isEventDispatchThread()) {
			return supplier.get();
		}
		// Not invokeAndWait: when the task reaches app code that opens a modal dialog (a vetoed table edit shows
		// one from inside setValueAt), the task runs that dialog's event loop and returns only when someone answers
		// it - and invokeAndWait would hold this bridge thread, and so the caller, until then. Instead, notice the
		// new modal dialog and let the caller have it (BlockedByModal); the task finishes when the dialog closes.
		java.util.Set<Window> modalsBefore = showingModals();
		// Only a task that has STARTED can be the one inside a new modal dialog: one still queued is waiting behind
		// something else (a progress popup's own work), and must not be blamed for that dialog.
		java.util.concurrent.atomic.AtomicBoolean started = new java.util.concurrent.atomic.AtomicBoolean();
		java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(() -> {
			started.set(true);
			return supplier.get();
		});
		SwingUtilities.invokeLater(task);
		long start = System.nanoTime();
		long blockedSince = 0;
		while (true) {
			try {
				return task.get(POLL_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
			} catch (java.util.concurrent.TimeoutException e) {
				long now = System.nanoTime();
				Window modal = started.get() ? newModal(modalsBefore) : null;
				if (modal == null) {
					blockedSince = 0;
				} else if (blockedSince == 0) {
					blockedSince = now;
				} else if (now - blockedSince >= MODAL_GRACE_MS * 1_000_000L) {
					throw new BlockedByModal(modal);
				}
				if (now - start >= EDT_LIMIT_MS * 1_000_000L) {
					throw new EdtBusy(EDT_LIMIT_MS, started.get());
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new RuntimeException("interrupted waiting on EDT", e);
			} catch (java.util.concurrent.ExecutionException e) {
				throw new RuntimeException(e.getCause());
			}
		}
	}

	/** How often a caller waiting on the event thread looks for a modal dialog the task opened. */
	private static final long POLL_MS = 50;
	/** How long a new modal dialog must be showing, with the task still not done, before the caller gives up waiting. */
	private static final long MODAL_GRACE_MS = 300;
	/** The longest any request waits for the event thread: past it, the event thread is stuck, and the reply says so. */
	static final long EDT_LIMIT_MS = 30_000;

	/**
	 * The event-thread task opened a modal dialog and is inside it, waiting for an answer. Not a failure: an action
	 * reports it as pending, with the dialog, so the caller can read it and answer it ({@code /dialogs}, {@code /answer}).
	 */
	static final class BlockedByModal extends RuntimeException {
		final transient Window dialog;

		BlockedByModal(Window dialog) {
			super("waiting for a modal dialog to be answered", null, false, false);
			this.dialog = dialog;
		}
	}

	/**
	 * A request did not finish within {@link #EDT_LIMIT_MS}: either the event thread never got to it (busy, or stuck,
	 * with something else) or it started and is still running - in which case it may yet take effect, so a caller
	 * must not simply retry it.
	 */
	static final class EdtBusy extends RuntimeException {
		EdtBusy(long ms, boolean started) {
			super((started ? "this request started on the event thread but has not finished within " + ms
					+ " ms; it is still running and may yet take effect - don't repeat it blindly. The event thread is in: "
					: "the event thread did not start this request within " + ms + " ms; it is busy in: ") + edtTop(),
					null, false, false);
		}
	}

	/** The top of the event thread's stack, to say what it is doing instead. */
	static String edtTop() {
		for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
			if (e.getKey().getName().startsWith("AWT-EventQueue")) {
				StringBuilder sb = new StringBuilder();
				StackTraceElement[] st = e.getValue();
				for (int i = 0; i < Math.min(6, st.length); i++) {
					sb.append(i == 0 ? "" : " < ").append(st[i]);
				}
				return sb.toString();
			}
		}
		return "(no event thread found)";
	}

	/** The modal dialogs showing now. Safe off the event thread: it only reads. */
	static java.util.Set<Window> showingModals() {
		java.util.Set<Window> out = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (Window w : Window.getWindows()) {
			if (w instanceof java.awt.Dialog && ((java.awt.Dialog) w).isModal() && w.isShowing()) {
				out.add(w);
			}
		}
		return out;
	}

	private static Window newModal(java.util.Set<Window> before) {
		for (Window w : showingModals()) {
			if (!before.contains(w)) {
				return w;
			}
		}
		return null;
	}

	private static void comma(StringBuilder sb) {
		sb.append(',');
	}

	private static void kv(StringBuilder sb, String key, String value) {
		sb.append('"').append(key).append("\":\"").append(escape(value)).append('"');
	}

	private static void raw(StringBuilder sb, String key, boolean value) {
		sb.append('"').append(key).append("\":").append(value);
	}

	private static String truncate(String s) {
		return s.length() <= MAX_TEXT ? s : s.substring(0, MAX_TEXT) + "…";
	}

	private static String nz(String s) {
		return s == null ? "" : s;
	}

	/** Package-private so {@link UiRecorder} reuses it rather than carrying a third copy. */
	static String escape(String s) {
		StringBuilder sb = new StringBuilder(s.length() + 8);
		for (int i = 0; i < s.length(); i++) {
			char ch = s.charAt(i);
			switch (ch) {
				case '"':
					sb.append("\\\"");
					break;
				case '\\':
					sb.append("\\\\");
					break;
				case '\n':
					sb.append("\\n");
					break;
				case '\r':
					sb.append("\\r");
					break;
				case '\t':
					sb.append("\\t");
					break;
				default:
					if (ch < 0x20) {
						sb.append(String.format("\\u%04x", (int) ch));
					} else {
						sb.append(ch);
					}
			}
		}
		return sb.toString();
	}
}
