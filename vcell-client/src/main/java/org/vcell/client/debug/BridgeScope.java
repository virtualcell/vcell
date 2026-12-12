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
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import javax.swing.AbstractButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JProgressBar;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.text.JTextComponent;

/**
 * Queries limited to one window (or one component), and the compact one-line-per-node listing.
 *
 * <p>Several VCell windows share component names, and sometimes titles, so an unscoped search answers with matches
 * from every window and leaves the caller to pick. A scope ({@code window=} / {@code within=}) is one of:
 * <ul>
 * <li>a registry id, {@code c42}: that component (a window or anything inside one);</li>
 * <li>an index into the showing windows, {@code 0};</li>
 * <li>{@code front} (the active window) or {@code newest} (the window shown most recently);</li>
 * <li>otherwise a title: every showing window whose title equals it (ignoring case), or, if none does, every one
 *     whose title contains it. Quotes around it are dropped.</li>
 * </ul>
 * All of it runs on the event thread.
 */
final class BridgeScope {

	private static final int COMPACT_TEXT = 80;
	private static final int COMPACT_ITEMS = 8;

	private BridgeScope() {
	}

	/** What a component is matched against: every non-null criterion must hold. */
	static final class Criteria {
		final String type;
		final String name;
		final String text;
		final String textContains;
		final Pattern textMatches;

		Criteria(String type, String name, String text, String textContains, Pattern textMatches) {
			this.type = type;
			this.name = name;
			this.text = text;
			this.textContains = textContains;
			this.textMatches = textMatches;
		}

		boolean isEmpty() {
			return type == null && name == null && text == null && textContains == null && textMatches == null;
		}

		boolean matches(Component c) {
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
			String t = textOrTitle(c);
			if (text != null && !text.equals(t)) {
				return false;
			}
			if (textContains != null && (t == null || !t.toLowerCase().contains(textContains.toLowerCase()))) {
				return false;
			}
			return textMatches == null || (t != null && textMatches.matcher(t).find());
		}
	}

	/** A component's text as the dump reports it, with any window's title (not only a JFrame's or JDialog's). */
	static String textOrTitle(Component c) {
		return c instanceof Window ? titleOf((Window) c) : SwingInspector.textOf(c);
	}

	static String titleOf(Window w) {
		String title = null;
		if (w instanceof Frame) {
			title = ((Frame) w).getTitle();
		} else if (w instanceof Dialog) {
			title = ((Dialog) w).getTitle();
		}
		return title == null ? "" : title;
	}

	/** The simple class name, or the nearest named superclass's for an anonymous class. */
	static String typeName(Component c) {
		for (Class<?> k = c.getClass(); k != null; k = k.getSuperclass()) {
			if (!k.getSimpleName().isEmpty()) {
				return k.getSimpleName();
			}
		}
		return c.getClass().getName();
	}

	static List<Window> showingWindows() {
		List<Window> out = new ArrayList<>();
		for (Window w : Window.getWindows()) {
			if (w.isShowing()) {
				out.add(w);
			}
		}
		return out;
	}

	/**
	 * The components a scope names. Empty if nothing showing matches (a window that is not open yet, or has
	 * closed). Must run on the event thread.
	 */
	static List<Component> resolve(String spec) {
		List<Component> out = new ArrayList<>();
		if (spec == null || spec.isEmpty()) {
			return out;
		}
		String s = spec.trim();
		if (s.length() >= 2 && (s.startsWith("\"") && s.endsWith("\"") || s.startsWith("'") && s.endsWith("'"))) {
			s = s.substring(1, s.length() - 1);
		}
		List<Window> windows = showingWindows();
		if (s.matches("c\\d+")) {
			Component c = SwingInspector.findById(s);
			if (c != null) {
				out.add(c);
			}
			return out;
		}
		if (s.matches("\\d+")) {
			int i = Integer.parseInt(s);
			if (i < windows.size()) {
				out.add(windows.get(i));
			}
			return out;
		}
		if (s.equals("front") || s.equals("active")) {
			Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
			if (active != null && active.isShowing()) {
				out.add(active);
				return out;
			}
			s = "newest"; // no active window (a background client): the newest is the best guess at what is in front
		}
		if (s.equals("newest")) {
			Window newest = newest(windows);
			if (newest != null) {
				out.add(newest);
			}
			return out;
		}
		for (Window w : windows) {
			if (titleOf(w).equalsIgnoreCase(s)) {
				out.add(w);
			}
		}
		if (out.isEmpty()) {
			String lower = s.toLowerCase();
			for (Window w : windows) {
				if (titleOf(w).toLowerCase().contains(lower)) {
					out.add(w);
				}
			}
		}
		return out;
	}

	/** The window shown most recently; among those shown before the bridge started, the last created. */
	static Window newest(List<Window> windows) {
		Window best = null;
		long bestSeq = -1;
		for (Window w : windows) {
			if (BridgeEvents.isPopup(w)) {
				continue;
			}
			long seq = BridgeEvents.shownSeq(w);
			if (seq >= bestSeq) {
				best = w;
				bestSeq = seq;
			}
		}
		return best;
	}

	/** The one window a single-target endpoint (menu, screenshot) acts on: the newest of those the scope names. */
	static Window resolveWindow(String spec) {
		List<Window> windows = new ArrayList<>();
		for (Component c : resolve(spec)) {
			Window w = c instanceof Window ? (Window) c : javax.swing.SwingUtilities.getWindowAncestor(c);
			if (w != null && w.isShowing() && !windows.contains(w)) {
				windows.add(w);
			}
		}
		return newest(windows);
	}

	/** A component plus its node path (null when it is not in a showing window). */
	static final class Hit {
		final Component component;
		final String path;

		Hit(Component component, String path) {
			this.component = component;
			this.path = path;
		}
	}

	/** Every component under the roots (roots included) that matches; depth-first, in dump order. */
	static List<Hit> collect(List<? extends Component> roots, Criteria criteria, boolean showingOnly) {
		List<Hit> out = new ArrayList<>();
		for (Component root : roots) {
			collect(root, SwingInspector.pathOf(root), criteria, showingOnly, out);
		}
		return out;
	}

	private static void collect(Component c, String path, Criteria criteria, boolean showingOnly, List<Hit> out) {
		if (showingOnly && !c.isShowing()) {
			return; // nothing under a component that isn't showing is showing either
		}
		if (criteria.matches(c)) {
			out.add(new Hit(c, path));
		}
		if (c instanceof Container) {
			Component[] kids = ((Container) c).getComponents();
			for (int i = 0; i < kids.length; i++) {
				collect(kids[i], path == null ? null : path + '/' + i, criteria, showingOnly, out);
			}
		}
	}

	// ---------------------------------------------------------------------
	// Compact listing: one line per node that a caller could want to read or act on
	// ---------------------------------------------------------------------

	/**
	 * The roots and what is under them, one line per node that is a window, has a name or text, or is a control
	 * (buttons, text fields, lists, tables, trees, tabs, drop-downs, sliders). Indented by the number of listed
	 * ancestors.
	 *
	 * @param maxDepth    component depth below each root to descend to
	 * @param showingOnly leave out components that are not showing
	 */
	static String compactTree(List<? extends Component> roots, int maxDepth, boolean showingOnly) {
		StringBuilder sb = new StringBuilder(2048);
		for (Component root : roots) {
			compactNode(sb, root, 0, 0, maxDepth, showingOnly);
		}
		return sb.toString();
	}

	private static void compactNode(StringBuilder sb, Component c, int depth, int indent, int maxDepth,
			boolean showingOnly) {
		// a root that isn't showing still gets its own line (marked hidden), so a scope never answers with nothing
		if (showingOnly && !c.isShowing() && depth > 0) {
			return;
		}
		if (c instanceof JScrollBar) {
			return;
		}
		boolean listed = depth == 0 || isListed(c);
		if (listed) {
			for (int i = 0; i < indent; i++) {
				sb.append("  ");
			}
			sb.append(compactLine(c)).append('\n');
		}
		// A drop-down's, table's, tree's, list's or spinner's children are its own machinery (arrow buttons,
		// editors, renderers): the line above already says what it shows.
		if (depth >= maxDepth || showingOnly && !c.isShowing() || !(c instanceof Container) || c instanceof JComboBox || c instanceof JTable
				|| c instanceof JTree || c instanceof JList || c instanceof JSpinner) {
			return;
		}
		for (Component kid : ((Container) c).getComponents()) {
			compactNode(sb, kid, depth + 1, listed ? indent + 1 : indent, maxDepth, showingOnly);
		}
	}

	private static boolean isListed(Component c) {
		if (c instanceof Window || isControl(c)) {
			return true;
		}
		String name = c.getName();
		// JRootPane names its own panes "<name>.glassPane" etc.: structure, not anything to read or act on
		if (name != null && !name.isEmpty() && !name.endsWith(".glassPane") && !name.endsWith(".layeredPane")
				&& !name.endsWith(".contentPane")) {
			return true;
		}
		String text = SwingInspector.textOf(c);
		return text != null && !text.isBlank();
	}

	private static boolean isControl(Component c) {
		return c instanceof AbstractButton || c instanceof JTextComponent || c instanceof JComboBox
				|| c instanceof JList || c instanceof JTable || c instanceof JTree || c instanceof JTabbedPane
				|| c instanceof JSlider || c instanceof JSpinner || c instanceof JProgressBar;
	}

	/** One node: {@code id Type name=Name "text" details flags}. */
	static String compactLine(Component c) {
		StringBuilder sb = new StringBuilder(96);
		sb.append(SwingInspector.idFor(c)).append(' ').append(typeName(c));
		String name = c.getName();
		if (name != null && !name.isEmpty()) {
			sb.append(" name=").append(name);
		}
		String text = textOrTitle(c);
		if (text != null && !text.isBlank()) {
			sb.append(' ').append(quote(text));
		}
		appendDetails(sb, c);
		if (!c.isEnabled()) {
			sb.append(" disabled");
		}
		if (!c.isShowing()) {
			sb.append(" hidden");
		}
		return sb.toString();
	}

	private static void appendDetails(StringBuilder sb, Component c) {
		if (c instanceof Window) {
			if (c instanceof Dialog && ((Dialog) c).isModal()) {
				sb.append(" modal");
			}
			if (((Window) c).isActive()) {
				sb.append(" active");
			}
		} else if (c instanceof JToggleButton || c instanceof JCheckBoxMenuItem || c instanceof JRadioButtonMenuItem) {
			sb.append(((AbstractButton) c).isSelected() ? " [x]" : " [ ]");
		} else if (c instanceof JMenu) {
			sb.append(" menu");
		} else if (c instanceof JTextComponent) {
			if (!((JTextComponent) c).isEditable()) {
				sb.append(" readonly");
			}
		} else if (c instanceof JTabbedPane) {
			JTabbedPane tp = (JTabbedPane) c;
			sb.append(" tabs=[");
			for (int i = 0; i < tp.getTabCount(); i++) {
				if (i > 0) {
					sb.append('|');
				}
				String title = String.valueOf(tp.getTitleAt(i));
				sb.append(i == tp.getSelectedIndex() ? "*" + title + "*" : title);
			}
			sb.append(']');
		} else if (c instanceof JComboBox) {
			JComboBox<?> cb = (JComboBox<?>) c;
			String sel = SwingInspector.comboItemText(cb, cb.getSelectedIndex());
			sb.append(" combo=").append(quote(sel == null ? String.valueOf(cb.getSelectedItem()) : sel))
					.append(" n=").append(cb.getItemCount());
		} else if (c instanceof JList) {
			appendList(sb, (JList<?>) c);
		} else if (c instanceof JTable) {
			JTable t = (JTable) c;
			sb.append(" table rows=").append(t.getRowCount()).append(" sel=").append(t.getSelectedRow())
					.append(" cols=[");
			for (int col = 0; col < Math.min(t.getColumnCount(), COMPACT_ITEMS); col++) {
				if (col > 0) {
					sb.append('|');
				}
				sb.append(t.getColumnName(col));
			}
			sb.append(t.getColumnCount() > COMPACT_ITEMS ? "|…]" : "]");
		} else if (c instanceof JTree) {
			JTree t = (JTree) c;
			int sel = t.getMinSelectionRow();
			sb.append(" tree rows=").append(t.getRowCount()).append(" sel=").append(sel);
			if (sel >= 0) {
				try {
					sb.append(' ').append(quote(SwingInspector.rowText(t, sel)));
				} catch (RuntimeException e) {
					// a renderer that can't draw off screen: the row number is still there
				}
			}
		} else if (c instanceof JSlider) {
			JSlider s = (JSlider) c;
			sb.append(" value=").append(s.getValue()).append(" [").append(s.getMinimum()).append("..")
					.append(s.getMaximum()).append(']');
		} else if (c instanceof JSpinner) {
			sb.append(" value=").append(quote(String.valueOf(((JSpinner) c).getValue())));
		} else if (c instanceof JProgressBar) {
			JProgressBar p = (JProgressBar) c;
			sb.append(p.isIndeterminate() ? " progress=busy" : " progress=" + p.getValue() + "/" + p.getMaximum());
		}
		if (c instanceof JComponent && !(c instanceof Window)) {
			String tip = ((JComponent) c).getToolTipText();
			String text = SwingInspector.textOf(c);
			if (tip != null && !tip.isBlank() && (text == null || text.isBlank())) {
				sb.append(" tip=").append(quote(tip));
			}
		}
	}

	private static void appendList(StringBuilder sb, JList<?> list) {
		int size = list.getModel().getSize();
		sb.append(" list n=").append(size).append(" sel=[");
		int[] sel = list.getSelectedIndices();
		for (int i = 0; i < sel.length; i++) {
			sb.append(i > 0 ? "," : "").append(sel[i]);
		}
		sb.append(']');
		List<Integer> checked = SwingInspector.checkedIndices(list);
		if (checked != null) {
			sb.append(" checked=").append(checked.toString().replace(" ", ""));
		}
		sb.append(" items=[");
		for (int i = 0; i < Math.min(size, COMPACT_ITEMS); i++) {
			if (i > 0) {
				sb.append('|');
			}
			sb.append(String.valueOf(SwingInspector.listItemText(list, i)));
		}
		sb.append(size > COMPACT_ITEMS ? "|…]" : "]");
	}

	private static String quote(String s) {
		String one = s.replace("\r", "").replace("\n", "⏎");
		if (one.length() > COMPACT_TEXT) {
			one = one.substring(0, COMPACT_TEXT) + "…";
		}
		return '"' + one + '"';
	}
}
