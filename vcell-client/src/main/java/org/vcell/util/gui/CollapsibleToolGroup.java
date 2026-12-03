package org.vcell.util.gui;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JToolBar;
import javax.swing.SwingConstants;

/**
 * Some of a tool bar's buttons, folded behind one button: closed, the group shows a button of its own (its icon, its
 * name and "▸"); opened, by that button, it shows its tools in its place, followed by a narrow sliver that folds them
 * back. Any number of groups can be open at once. A tool its owner hides (one that doesn't apply) stays hidden when the
 * group opens, and a group none of whose tools apply is left out altogether.
 */
public final class CollapsibleToolGroup {
	private static final int BUTTON_HEIGHT = 30; // the tool bar's buttons' height, as the tool bar lays them out
	private final String name;
	private final List<AbstractButton> tools;
	private final JButton opener;
	private final JButton closer;
	private final List<Boolean> toolsShown = new ArrayList<>(); // whether each tool applies, as its owner last said
	private boolean open = false;
	private boolean available = true;
	private Consumer<Boolean> openListener = open -> {};

	/**
	 * @param name the group's name, on its button ("Layout")
	 * @param icon its button's icon
	 * @param tools its tools, in order; the group takes over showing and hiding them (see {@link #setToolShown})
	 */
	public CollapsibleToolGroup(String name, Icon icon, List<? extends AbstractButton> tools) {
		this.name = name;
		this.tools = new ArrayList<>(tools);
		for (int index = 0; index < this.tools.size(); index++) this.toolsShown.add(true);
		String toolNames = this.tools.stream().map(CollapsibleToolGroup::toolName).filter(text -> !text.isBlank()).collect(Collectors.joining(", "));

		this.opener = new JButton(name + " ▸", icon) {
			// as tall as the tool bar's buttons, whatever its icon's height, so every group's button lines up with them
			@Override
			public Dimension getPreferredSize() {
				return new Dimension(super.getPreferredSize().width, CollapsibleToolGroup.BUTTON_HEIGHT);
			}

			@Override
			public Dimension getMinimumSize() {
				return this.getPreferredSize();
			}

			@Override
			public Dimension getMaximumSize() {
				return this.getPreferredSize();
			}
		};
		this.opener.setName(name.replace(" ", "") + "GroupButton");
		this.opener.setHorizontalTextPosition(SwingConstants.RIGHT);
		this.opener.setIconTextGap(4);
		this.opener.setToolTipText("<html>Show the " + name + " tools" + (toolNames.isEmpty() ? "" : ":<br>" + toolNames) + "</html>");
		this.opener.getAccessibleContext().setAccessibleName("Show the " + name + " tools");
		this.opener.setFocusable(true);
		this.opener.addActionListener(e -> this.setOpen(true, true));

		this.closer = new JButton(new ChevronIcon()) {
			// narrow, and as tall as the tool bar's buttons: Aqua would make a button taller than its preferred size
			private final Dimension size = new Dimension(12, CollapsibleToolGroup.BUTTON_HEIGHT);

			@Override
			public Dimension getPreferredSize() {
				return this.size;
			}

			@Override
			public Dimension getMinimumSize() {
				return this.size;
			}

			@Override
			public Dimension getMaximumSize() {
				return this.size;
			}
		};
		this.closer.setName(name.replace(" ", "") + "GroupCollapse");
		this.closer.setToolTipText("Hide the " + name + " tools");
		this.closer.getAccessibleContext().setAccessibleName("Hide the " + name + " tools");
		this.closer.setFocusable(true);
		this.closer.addActionListener(e -> this.setOpen(false, true));
		this.show();
	}

	/** Adds the group to a tool bar: its button, its tools and its sliver, of which only the button or the rest show. */
	public void addTo(JToolBar toolBar) {
		toolBar.add(this.opener);
		for (AbstractButton tool : this.tools) toolBar.add(tool);
		toolBar.add(this.closer);
	}

	public String getName() {
		return this.name;
	}

	public boolean isOpen() {
		return this.open;
	}

	/** Opens or closes the group, as its button and sliver do, without telling its open listener. */
	public void setOpen(boolean open) {
		this.setOpen(open, false);
	}

	// by the user (told to the listener, and the focus moved to what took the place of the button pressed) or not
	private void setOpen(boolean open, boolean byUser) {
		if (open == this.open) return;
		this.open = open;
		this.show();
		if (!byUser) return;
		this.openListener.accept(open);
		Component focused = open ? this.firstShownTool() : this.opener;
		if (null != focused) focused.requestFocusInWindow();
	}

	/** Whether a tool applies now: one that doesn't stays hidden, open or not; with none, the group is left out. */
	public void setToolShown(AbstractButton tool, boolean shown) {
		int index = this.tools.indexOf(tool);
		if (index < 0) return;
		this.toolsShown.set(index, shown);
		this.available = this.toolsShown.contains(true);
		this.show();
	}

	/** Told when the user opens (true) or closes (false) the group, to remember it, say. */
	public void setOpenListener(Consumer<Boolean> openListener) {
		this.openListener = null == openListener ? open -> {} : openListener;
	}

	// the button, or the tools that apply and the sliver; nothing, if no tool applies
	private void show() {
		this.opener.setVisible(this.available && !this.open);
		for (int index = 0; index < this.tools.size(); index++) this.tools.get(index).setVisible(this.available && this.open && this.toolsShown.get(index));
		this.closer.setVisible(this.available && this.open);
		Component parent = this.opener.getParent();
		if (null == parent) return;
		parent.revalidate();
		parent.repaint();
	}

	private Component firstShownTool() {
		for (int index = 0; index < this.tools.size(); index++) {
			if (this.toolsShown.get(index)) return this.tools.get(index);
		}
		return null;
	}

	// a tool's name for the group button's tooltip: its tooltip, or its text
	private static String toolName(AbstractButton tool) {
		String text = null != tool.getToolTipText() ? tool.getToolTipText() : tool.getText();
		return null == text ? "" : text.replaceAll("<[^>]*>", "").strip();
	}

	// a small "‹", in the button's text color
	private static final class ChevronIcon implements Icon {
		@Override
		public void paintIcon(Component component, Graphics graphics, int x, int y) {
			Graphics2D g = (Graphics2D) graphics.create();
			try {
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setColor(component.isEnabled() ? component.getForeground() : javax.swing.UIManager.getColor("Label.disabledForeground"));
				g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.drawLine(x + 5, y + 2, x + 2, y + 6);
				g.drawLine(x + 2, y + 6, x + 5, y + 10);
			} finally {
				g.dispose();
			}
		}

		@Override
		public int getIconWidth() {
			return 7;
		}

		@Override
		public int getIconHeight() {
			return 12;
		}
	}
}
