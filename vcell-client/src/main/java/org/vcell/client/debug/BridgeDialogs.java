package org.vcell.client.debug;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JRootPane;
import javax.swing.text.JTextComponent;

/**
 * The open dialogs, read as a person reads them - title, message, buttons - and answered by pressing a button in ONE
 * named dialog ({@code /dialogs}, {@code /answer}). A selector like {@code text=OK} cannot say which dialog's OK when
 * two are open; a dialog id (or a unique title) plus a button label can.
 */
final class BridgeDialogs {

	/** The most message text reported per dialog: a stack trace in a details pane would otherwise flood the reply. */
	static final int MAX_MESSAGE = 2_000;

	private BridgeDialogs() {
	}

	/** The dialogs showing now, oldest first. Must run on the event thread. */
	static List<Dialog> showing() {
		List<Dialog> out = new ArrayList<>();
		for (Window w : BridgeScope.showingWindows()) {
			if (w instanceof Dialog && !BridgeEvents.isPopup(w)) {
				out.add((Dialog) w);
			}
		}
		return out;
	}

	/** JSON for {@code /dialogs}. Must run on the event thread. */
	static String listJson() {
		StringBuilder sb = new StringBuilder("{\"dialogs\":[");
		List<Dialog> dialogs = showing();
		for (int i = 0; i < dialogs.size(); i++) {
			sb.append(i == 0 ? "" : ",").append(json(dialogs.get(i)));
		}
		return sb.append("]}").toString();
	}

	/** Compact text for {@code /dialogs?compact}: one block per dialog. Must run on the event thread. */
	static String listCompact() {
		StringBuilder sb = new StringBuilder();
		for (Dialog d : showing()) {
			sb.append(SwingInspector.idFor(d)).append(" \"").append(BridgeScope.titleOf(d)).append('"')
					.append(d.isModal() ? " modal" : "").append('\n');
			String message = message(d);
			if (!message.isEmpty()) {
				sb.append("  ").append(message.replace("\n", "\n  ")).append('\n');
			}
			StringBuilder buttons = new StringBuilder();
			for (AbstractButton b : buttons(d)) {
				buttons.append(buttons.length() == 0 ? "" : "  ").append('[').append(label(b)).append(']')
						.append(b.isEnabled() ? "" : "(disabled)").append(' ').append(SwingInspector.idFor(b));
			}
			if (buttons.length() > 0) {
				sb.append("  ").append(buttons).append('\n');
			}
		}
		return sb.length() == 0 ? "(no dialogs)\n" : sb.toString();
	}

	/** One dialog: id, title, modal, owner, message and buttons. Must run on the event thread. */
	static String json(Dialog d) {
		StringBuilder sb = new StringBuilder("{\"id\":\"").append(SwingInspector.idFor(d))
				.append("\",\"title\":\"").append(SwingInspector.escape(BridgeScope.titleOf(d)))
				.append("\",\"class\":\"").append(d.getClass().getSimpleName())
				.append("\",\"modal\":").append(d.isModal())
				.append(",\"active\":").append(d.isActive());
		Window owner = d.getOwner();
		if (owner != null) {
			sb.append(",\"owner\":\"").append(SwingInspector.escape(BridgeScope.titleOf(owner))).append('"');
		}
		sb.append(",\"message\":\"").append(SwingInspector.escape(message(d))).append("\",\"buttons\":[");
		boolean first = true;
		JRootPane root = d instanceof javax.swing.RootPaneContainer ? ((javax.swing.RootPaneContainer) d).getRootPane() : null;
		for (AbstractButton b : buttons(d)) {
			sb.append(first ? "" : ",").append("{\"id\":\"").append(SwingInspector.idFor(b))
					.append("\",\"text\":\"").append(SwingInspector.escape(label(b)))
					.append("\",\"enabled\":").append(b.isEnabled());
			if (root != null && root.getDefaultButton() == b) {
				sb.append(",\"default\":true");
			}
			sb.append('}');
			first = false;
		}
		return sb.append("]}").toString();
	}

	/**
	 * What the dialog says: a JOptionPane's message, else the text of its labels and read-only text areas, in
	 * layout order. Buttons, editable fields and the title are not the message.
	 */
	static String message(Dialog d) {
		StringBuilder sb = new StringBuilder();
		JOptionPane pane = first(d, JOptionPane.class);
		if (pane != null && pane.getMessage() instanceof String) {
			sb.append((String) pane.getMessage());
		} else {
			collectText(pane != null && pane.getMessage() instanceof Component ? (Component) pane.getMessage() : d, sb);
		}
		String s = sb.toString().trim();
		return s.length() > MAX_MESSAGE ? s.substring(0, MAX_MESSAGE) + "..." : s;
	}

	private static void collectText(Component c, StringBuilder sb) {
		if (!c.isVisible()) {
			return;
		}
		String text = null;
		if (c instanceof JLabel) {
			text = ((JLabel) c).getText();
		} else if (c instanceof JEditorPane && "text/html".equals(((JEditorPane) c).getContentType())) {
			JEditorPane pane = (JEditorPane) c;
			try {
				text = pane.getDocument().getText(0, pane.getDocument().getLength());
			} catch (javax.swing.text.BadLocationException e) {
				text = null;
			}
		} else if (c instanceof JTextComponent && !((JTextComponent) c).isEditable()) {
			text = ((JTextComponent) c).getText();
		}
		if (text != null) {
			text = stripHtml(text).trim();
			if (!text.isEmpty()) {
				sb.append(sb.length() == 0 ? "" : "\n").append(text);
			}
		}
		if (c instanceof Container && !(c instanceof AbstractButton)) {
			for (Component child : ((Container) c).getComponents()) {
				collectText(child, sb);
			}
		}
	}

	static String stripHtml(String s) {
		if (s == null || !s.regionMatches(true, 0, "<html", 0, 5)) {
			return s;
		}
		return s.replaceAll("(?i)<br\\s*/?>|</p>|</div>|</li>", "\n").replaceAll("<[^>]*>", "")
				.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
				.replaceAll("[ \\t]+", " ").replaceAll("\\n\\s*\\n+", "\n");
	}

	/** The dialog's showing buttons (not menu items), in layout order. */
	static List<AbstractButton> buttons(Container root) {
		List<AbstractButton> out = new ArrayList<>();
		addButtons(root, out);
		return out;
	}

	private static void addButtons(Component c, List<AbstractButton> out) {
		if (!c.isShowing()) {
			return;
		}
		if (c instanceof AbstractButton && !(c instanceof JMenuItem)) {
			out.add((AbstractButton) c);
			return;
		}
		if (c instanceof Container) {
			for (Component child : ((Container) c).getComponents()) {
				addButtons(child, out);
			}
		}
	}

	/** A button's label: its text, else its tooltip (icon-only buttons), else its accessible name. */
	static String label(AbstractButton b) {
		String t = BridgeDialogs.stripHtml(b.getText());
		if (t == null || t.trim().isEmpty()) {
			t = b.getToolTipText();
		}
		if ((t == null || t.trim().isEmpty()) && b.getAccessibleContext() != null) {
			t = b.getAccessibleContext().getAccessibleName();
		}
		return t == null ? "" : t.trim();
	}

	private static <T> T first(Component c, Class<T> type) {
		if (type.isInstance(c)) {
			return type.cast(c);
		}
		if (c instanceof Container) {
			for (Component child : ((Container) c).getComponents()) {
				T found = first(child, type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	/**
	 * The one dialog {@code spec} names (an id, or a title: exact, else substring, case ignored) and, in it, the one
	 * button labelled {@code label} (exact, else case and surrounding space ignored). Anything else - no such dialog,
	 * two dialogs with that title, no such button, a disabled one - is a {@link SwingDebugBridge.BadRequest} that
	 * names what IS there. Must run on the event thread.
	 */
	static AbstractButton target(String spec, String label) {
		List<Dialog> dialogs = new ArrayList<>();
		String s = spec.trim();
		if (s.matches("c\\d+")) { // an id: the dialog it is, or the one it is in
			for (Component c : BridgeScope.resolve(s)) {
				Window w = c instanceof Window ? (Window) c : javax.swing.SwingUtilities.getWindowAncestor(c);
				if (w instanceof Dialog && w.isShowing() && !BridgeEvents.isPopup(w)) {
					dialogs.add((Dialog) w);
				}
			}
		} else { // a title, among DIALOGS only: a frame with that exact title must not hide a dialog containing it
			for (Dialog d : showing()) {
				if (BridgeScope.titleOf(d).equalsIgnoreCase(s)) {
					dialogs.add(d);
				}
			}
			if (dialogs.isEmpty()) {
				for (Dialog d : showing()) {
					if (BridgeScope.titleOf(d).toLowerCase().contains(s.toLowerCase())) {
						dialogs.add(d);
					}
				}
			}
		}
		if (dialogs.isEmpty()) {
			throw new SwingDebugBridge.BadRequest("no open dialog matches '" + spec + "'; open dialogs: " + summary(showing()));
		}
		if (dialogs.size() > 1) {
			throw new SwingDebugBridge.BadRequest(dialogs.size() + " open dialogs match '" + spec + "': "
					+ summary(dialogs) + " - name one by its id");
		}
		Dialog d = dialogs.get(0);
		List<AbstractButton> all = buttons(d);
		List<AbstractButton> hits = new ArrayList<>();
		for (AbstractButton b : all) {
			if (label(b).equals(label)) {
				hits.add(b);
			}
		}
		if (hits.isEmpty()) {
			for (AbstractButton b : all) {
				if (label(b).equalsIgnoreCase(label.trim())) {
					hits.add(b);
				}
			}
		}
		String id = SwingInspector.idFor(d);
		if (hits.isEmpty()) {
			List<String> labels = new ArrayList<>();
			for (AbstractButton b : all) {
				labels.add(label(b));
			}
			throw new SwingDebugBridge.BadRequest("dialog " + id + " \"" + BridgeScope.titleOf(d) + "\" has no button '"
					+ label + "'; its buttons: " + labels);
		}
		if (hits.size() > 1) {
			throw new SwingDebugBridge.BadRequest("dialog " + id + " has " + hits.size() + " buttons labelled '" + label
					+ "': press one by id with /click");
		}
		if (!hits.get(0).isEnabled()) {
			throw new SwingDebugBridge.BadRequest("button '" + label + "' in dialog " + id + " is disabled");
		}
		return hits.get(0);
	}

	private static String summary(List<Dialog> dialogs) {
		if (dialogs.isEmpty()) {
			return "none";
		}
		StringBuilder sb = new StringBuilder();
		for (Dialog d : dialogs) {
			sb.append(sb.length() == 0 ? "" : ", ").append(SwingInspector.idFor(d)).append(" \"")
					.append(BridgeScope.titleOf(d)).append('"');
		}
		return sb.toString();
	}
}
