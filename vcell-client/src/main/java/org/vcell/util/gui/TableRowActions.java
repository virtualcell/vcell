package org.vcell.util.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.IntPredicate;

import javax.swing.BorderFactory;
import javax.swing.CellRendererPane;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.TableModelListener;

/**
 * A table's row buttons and its Add row: at the right of each row, a button per action (Copy, Delete...), and under
 * the last row a row-wide button adding one. Neither touches the table's model: the buttons are drawn in a strip
 * beside the table, row for row, and the Add button sits under it, all scrolling together in the table's scroll pane.
 */
@SuppressWarnings("serial")
public final class TableRowActions extends JComponent {
	private static final int CELL_WIDTH = 28; // a 16-pixel icon and room around it

	/** What a row's button does: to the row (a view row), with the button's bounds in the strip, for a menu to drop from. */
	public interface RowHandler {
		void act(int row, Component invoker, Rectangle button);
	}

	/**
	 * A button on each row it applies to (a blank where it doesn't).
	 * @param name the button's, for tool tips: "Delete this species"
	 */
	public record Action(Icon icon, String name, IntPredicate appliesTo, RowHandler handler) {
		public static Action always(Icon icon, String name, RowHandler handler) {
			return new Action(icon, name, row -> true, handler);
		}
	}

	private final JTable table;
	private final List<Action> actions;
	private final JButton face = new JButton(); // stamps each button, as a renderer would
	private final CellRendererPane stamp = new CellRendererPane();
	private int hoverRow = -1, hoverAction = -1;

	private TableRowActions(JTable table, List<Action> actions) {
		this.table = table;
		this.actions = List.copyOf(actions);
		this.setName(table.getName() + "RowActions");
		this.face.putClientProperty("JButton.buttonType", "toolBarButton");
		this.face.setBorder(BorderFactory.createEmptyBorder());
		this.face.setOpaque(true);
		this.add(this.stamp);
		this.setToolTipText(""); // tool tips on, each one per button (getToolTipText(MouseEvent))
		MouseAdapter mouse = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent event) {
				if (!SwingUtilities.isLeftMouseButton(event)) return;
				TableRowActions.this.pressAt(event.getPoint());
			}

			@Override
			public void mouseMoved(MouseEvent event) {
				TableRowActions.this.hover(event.getPoint());
			}

			@Override
			public void mouseExited(MouseEvent event) {
				TableRowActions.this.hover(null);
			}
		};
		this.addMouseListener(mouse);
		this.addMouseMotionListener(mouse);
		// the rows' number, heights and selection change with the table's
		TableModelListener rowsChanged = event -> this.rowsChanged();
		table.getModel().addTableModelListener(rowsChanged);
		table.addPropertyChangeListener("model", event -> {
			((javax.swing.table.TableModel) event.getOldValue()).removeTableModelListener(rowsChanged);
			((javax.swing.table.TableModel) event.getNewValue()).addTableModelListener(rowsChanged);
			this.rowsChanged();
		});
		table.getSelectionModel().addListSelectionListener(event -> this.repaint());
		// the theme dims the chosen row's color while the table hasn't the focus
		table.addFocusListener(new java.awt.event.FocusAdapter() {
			@Override
			public void focusGained(java.awt.event.FocusEvent event) {
				TableRowActions.this.repaint();
			}

			@Override
			public void focusLost(java.awt.event.FocusEvent event) {
				TableRowActions.this.repaint();
			}
		});
		int noKeys = 0;
		table.getInputMap(JComponent.WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_CONTEXT_MENU, noKeys), "rowActionsMenu");
		table.getInputMap(JComponent.WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F10, java.awt.event.InputEvent.SHIFT_DOWN_MASK), "rowActionsMenu");
		table.getActionMap().put("rowActionsMenu", new javax.swing.AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent event) {
				TableRowActions.this.showRowMenu();
			}
		});
		table.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent event) {
				TableRowActions.this.rowsChanged();
			}
		});
		table.addMouseMotionListener(new MouseAdapter() { // the table's row hover shows here too
			@Override
			public void mouseMoved(MouseEvent event) {
				TableRowActions.this.repaint();
			}
		});
	}

	/**
	 * Gives a table, already in its scroll pane, these row buttons and (when {@code add} isn't null) an Add row.
	 * @return the strip of row buttons
	 */
	public static TableRowActions install(JTable table, List<Action> actions, JButton add) {
		TableRowActions strip = new TableRowActions(table, actions);
		JScrollPane scrollPane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, table);
		scrollPane.setViewportView(new RowsAndAdd(table, strip, add));
		JPanel header = new JPanel(new BorderLayout());
		header.setOpaque(false);
		header.add(table.getTableHeader(), BorderLayout.CENTER);
		header.add(new HeaderFiller(table, strip), BorderLayout.EAST);
		scrollPane.setColumnHeaderView(header);
		if (null != add) TableRowActions.styleAdd(add);
		return strip;
	}

	/** Makes a button the table's Add row: the green cross of New, its text at the left. */
	public static void styleAdd(JButton add) {
		add.setIcon(VCellIcons.addIcon);
		add.setHorizontalAlignment(SwingConstants.LEFT);
	}

	private void rowsChanged() {
		this.revalidate();
		this.repaint();
	}

	@Override
	public Dimension getPreferredSize() {
		return new Dimension(this.actions.size() * TableRowActions.CELL_WIDTH, this.table.getPreferredSize().height);
	}

	@Override
	public Dimension getMinimumSize() {
		return this.getPreferredSize();
	}

	// the row and action under a point, or null
	private int[] buttonAt(Point point) {
		if (null == point) return null;
		int row = this.table.rowAtPoint(new Point(0, point.y));
		int action = point.x / TableRowActions.CELL_WIDTH;
		if (0 > row || 0 > action || action >= this.actions.size()) return null;
		if (!this.actions.get(action).appliesTo().test(row)) return null;
		return new int[] { row, action };
	}

	private void hover(Point point) {
		int[] at = this.buttonAt(point);
		this.hoverRow = null == at ? -1 : at[0];
		this.hoverAction = null == at ? -1 : at[1];
		this.repaint();
	}

	// the row chosen (and the table focused), then the action done to it
	private void pressAt(Point point) {
		int[] at = this.buttonAt(point);
		if (null == at) return;
		this.press(at[0], at[1]);
	}

	private void press(int row, int action) {
		this.table.changeSelection(row, 0, false, false); // as a click on the row's first cell chooses it
		this.table.requestFocusInWindow();
		this.actions.get(action).handler().act(row, this, this.buttonBounds(row, action));
	}

	// the keyboard's way to the buttons: the chosen row's, as a menu under them
	private void showRowMenu() {
		int[] rows = this.table.getSelectedRows();
		if (1 != rows.length) return;
		int row = rows[0];
		javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
		for (int action = 0; action < this.actions.size(); action++) {
			Action rowAction = this.actions.get(action);
			if (!rowAction.appliesTo().test(row)) continue;
			int chosen = action;
			javax.swing.JMenuItem item = new javax.swing.JMenuItem(rowAction.name(), rowAction.icon());
			item.addActionListener(event -> this.press(row, chosen));
			menu.add(item);
		}
		if (0 == menu.getComponentCount()) return;
		this.table.scrollRectToVisible(this.table.getCellRect(row, 0, true));
		Rectangle first = this.buttonBounds(row, 0);
		menu.show(this, first.x, first.y + first.height);
	}

	private Rectangle buttonBounds(int row, int action) {
		Rectangle cell = this.table.getCellRect(row, 0, true);
		return new Rectangle(action * TableRowActions.CELL_WIDTH, cell.y, TableRowActions.CELL_WIDTH, cell.height);
	}

	@Override
	public String getToolTipText(MouseEvent event) {
		int[] at = this.buttonAt(event.getPoint());
		return null == at ? null : this.actions.get(at[1]).name();
	}

	@Override
	protected void paintComponent(Graphics graphics) {
		Rectangle clip = graphics.getClipBounds();
		int first = this.table.rowAtPoint(new Point(0, clip.y));
		int last = this.table.rowAtPoint(new Point(0, clip.y + clip.height - 1));
		if (0 > first) return;
		if (0 > last) last = this.table.getRowCount() - 1;
		for (int row = first; row <= last; row++) {
			Color background = this.rowBackground(row);
			Rectangle cell = this.table.getCellRect(row, 0, true);
			graphics.setColor(background);
			graphics.fillRect(0, cell.y, this.getWidth(), cell.height);
			for (int action = 0; action < this.actions.size(); action++) {
				Action rowAction = this.actions.get(action);
				if (!rowAction.appliesTo().test(row)) continue;
				this.face.setIcon(rowAction.icon());
				this.face.setBackground(background);
				this.face.setForeground(this.isChosen(row) ? this.selectionColor("Foreground", this.table.getSelectionForeground()) : this.table.getForeground());
				this.face.getModel().setRollover(row == this.hoverRow && action == this.hoverAction);
				Rectangle bounds = this.buttonBounds(row, action);
				this.stamp.paintComponent(graphics, this.face, this, bounds.x, bounds.y, bounds.width, bounds.height, true);
			}
		}
	}

	// as the table shows it: a cell of it chosen (where the table chooses cells, choosing a row alone colors none)
	private boolean isChosen(int row) {
		if (!this.table.isRowSelected(row)) return false;
		for (int column = 0; column < this.table.getColumnCount(); column++) {
			if (this.table.isCellSelected(row, column)) return true;
		}
		return false;
	}

	// the chosen row's color: the table's own while it has the focus (it, or its cell editor), else the theme's dimmer
	// "inactive" one, which the theme paints the table's cells in only while it paints them
	private Color selectionColor(String part, Color active) {
		Component focused = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner();
		if (null != focused && (focused == this.table || SwingUtilities.isDescendingFrom(focused, this.table))) return active;
		Color inactive = UIManager.getColor("Table.selectionInactive" + part);
		return null == inactive ? active : inactive;
	}

	// as the table's cells color the row: chosen, hovered, or striped on odd rows
	private Color rowBackground(int row) {
		if (this.isChosen(row)) return this.selectionColor("Background", this.table.getSelectionBackground());
		if (this.table instanceof ScrollTable scrollTable && row == scrollTable.getHoverRow()) {
			return DefaultScrollTableCellRenderer.getHoverColor(this.table.getBackground());
		}
		if (1 == row % 2) return DefaultScrollTableCellRenderer.getEveryOtherRowColor(this.table.getBackground());
		return this.table.getBackground();
	}

	// the header's part over the row buttons: blank, as the header looks
	private static final class HeaderFiller extends JComponent {
		private final JTable table;
		private final TableRowActions strip;

		HeaderFiller(JTable table, TableRowActions strip) {
			this.table = table;
			this.strip = strip;
		}

		@Override
		public Dimension getPreferredSize() {
			return new Dimension(this.strip.getPreferredSize().width, this.table.getTableHeader().getPreferredSize().height);
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			Color background = UIManager.getColor("TableHeader.background");
			graphics.setColor(null == background ? this.table.getTableHeader().getBackground() : background);
			graphics.fillRect(0, 0, this.getWidth(), this.getHeight());
		}
	}

	// the rows (the table and its buttons), then the Add row under the last, scrolling as one
	private static final class RowsAndAdd extends JPanel implements Scrollable {
		private final JTable table;

		RowsAndAdd(JTable table, TableRowActions strip, JButton add) {
			super(new BorderLayout());
			this.table = table;
			this.setOpaque(false);
			JPanel rows = new JPanel(new BorderLayout());
			rows.setOpaque(false);
			rows.add(table, BorderLayout.CENTER);
			rows.add(strip, BorderLayout.EAST);
			this.add(rows, BorderLayout.NORTH);
			JPanel under = new JPanel(new BorderLayout());
			under.setName(table.getName() + "BlankSpace");
			under.setOpaque(false);
			if (null != add) under.add(add, BorderLayout.NORTH);
			this.add(under, BorderLayout.CENTER);
		}

		@Override
		public Dimension getPreferredScrollableViewportSize() {
			return this.table.getPreferredScrollableViewportSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
			return this.table.getScrollableUnitIncrement(visible, orientation, direction);
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
			return this.table.getScrollableBlockIncrement(visible, orientation, direction);
		}

		@Override
		public boolean getScrollableTracksViewportWidth() {
			return this.table.getScrollableTracksViewportWidth(); // as wide as the view, unless the table scrolls sideways
		}

		@Override
		public boolean getScrollableTracksViewportHeight() {
			return this.getParent() instanceof JViewport viewport && this.getPreferredSize().height < viewport.getHeight();
		}
	}
}
