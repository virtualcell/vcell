package org.vcell.util.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A click on a ScrollTable that does not have the focus focuses it and then acts on the clicked cell,
 * as a second click would. That second click used to be a java.awt.Robot press at the pointer, which
 * crashed the JVM on macOS 27; it is now replayed on the table itself.
 * <p>
 * The table is never shown, and the focus arriving is simulated by a subclass, but the click tests
 * still need a display: the JDK's own table UI throws HeadlessException on a mouse press.
 */
@Tag("Fast")
public class ScrollTableFocusClickTest {

	private static final int NAME = 0, ENABLED = 1;

	/** A table that is not focused, and whose focus request succeeds - the focus arrives when {@link #focusArrives()} says. */
	private static class UnfocusedTable extends ScrollTable {
		boolean focused = false;
		boolean focusRequestSucceeds = true;

		@Override
		public boolean hasFocus() {
			return focused;
		}

		@Override
		public boolean requestFocusInWindow() {
			return focusRequestSucceeds;
		}

		void focusArrives() {
			focused = true;
			processFocusEvent(new FocusEvent(this, FocusEvent.FOCUS_GAINED));
		}
	}

	private static UnfocusedTable table() {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "the JDK's table UI handles no mouse press when headless");
		UnfocusedTable table = new UnfocusedTable();
		DefaultTableModel model = new DefaultTableModel(new Object[] { "Name", "Enabled" }, 0) {
			@Override
			public Class<?> getColumnClass(int column) {
				return column == ENABLED ? Boolean.class : String.class;
			}

			@Override
			public boolean isCellEditable(int row, int column) {
				return column == ENABLED;
			}
		};
		model.addRow(new Object[] { "Kf", Boolean.FALSE });
		model.addRow(new Object[] { "Kr", Boolean.FALSE });
		model.addRow(new Object[] { "J_r0", Boolean.FALSE });
		table.setModel(model);
		table.setRowHeight(30);
		table.setSize(400, 3 * table.getRowHeight());
		table.doLayout();
		return table;
	}

	/** Only the click, as the listeners see it when the click's press did not act on the cell. */
	private static void click(ScrollTable table, int row, int column, int button, int keyModifiers) {
		Rectangle cell = table.getCellRect(row, column, false);
		table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), keyModifiers,
				(int) cell.getCenterX(), (int) cell.getCenterY(), 1, false, button));
	}

	/** Runs on the EDT, then lets what the focus change queued (the replay) run too. */
	private static void onEdt(Runnable r) throws Exception {
		SwingUtilities.invokeAndWait(r);
		SwingUtilities.invokeAndWait(() -> { });
	}

	@Test
	public void theClickIsReplayedOnTheTableOnceItHasTheFocus() throws Exception {
		UnfocusedTable table = table();
		onEdt(() -> click(table, 2, NAME, MouseEvent.BUTTON1, 0));
		onEdt(() -> assertEquals(-1, table.getSelectedRow(), "nothing acted on the cell before the focus arrived"));

		onEdt(table::focusArrives);
		onEdt(() -> {
			assertEquals(2, table.getSelectedRow(), "the replayed click selected the clicked row");
			assertEquals(NAME, table.getSelectedColumn());
		});

		// once only: the next time the table gains the focus, nothing is replayed
		onEdt(() -> {
			table.clearSelection();
			table.focused = false;
		});
		onEdt(table::focusArrives);
		onEdt(() -> assertEquals(-1, table.getSelectedRow(), "a replayed click is not replayed again"));
	}

	@Test
	public void aReplayedClickOnACheckBoxTicksIt() throws Exception {
		UnfocusedTable table = table();
		onEdt(() -> click(table, 1, ENABLED, MouseEvent.BUTTON1, 0));
		onEdt(table::focusArrives);
		onEdt(() -> {
			assertFalse(table.isEditing(), "the check box edit finished with the click");
			assertEquals(Boolean.TRUE, table.getValueAt(1, ENABLED), "the replayed click ticked the box");
			assertEquals(Boolean.FALSE, table.getValueAt(0, ENABLED));
		});
	}

	// --- negative controls: the clicks that must NOT be replayed ---

	@Test
	public void noReplayWhenTheFocusRequestFails() throws Exception {
		UnfocusedTable table = table();
		table.focusRequestSucceeds = false;
		onEdt(() -> click(table, 2, NAME, MouseEvent.BUTTON1, 0));
		table.focusRequestSucceeds = true;
		onEdt(table::focusArrives); // focus arriving later, for some other reason
		onEdt(() -> assertEquals(-1, table.getSelectedRow(), "a stale click is not replayed"));
	}

	@Test
	public void noReplayWhenTheTableAlreadyHasTheFocus() throws Exception {
		UnfocusedTable table = table();
		table.focused = true;
		onEdt(() -> click(table, 2, NAME, MouseEvent.BUTTON1, 0));
		table.focused = false;
		onEdt(table::focusArrives);
		onEdt(() -> assertEquals(-1, table.getSelectedRow()));
	}

	@Test
	public void noReplayOfOtherButtonsOrSelectionToggles() throws Exception {
		UnfocusedTable table = table();
		onEdt(() -> click(table, 2, NAME, MouseEvent.BUTTON3, 0));
		onEdt(table::focusArrives);
		onEdt(() -> assertEquals(-1, table.getSelectedRow(), "a right click is not replayed"));

		UnfocusedTable toggled = table();
		onEdt(() -> click(toggled, 2, NAME, MouseEvent.BUTTON1, InputEvent.META_DOWN_MASK));
		onEdt(toggled::focusArrives);
		onEdt(() -> assertEquals(-1, toggled.getSelectedRow(), "a second Cmd-click would undo the first"));
	}

	/** The old way of doing this must not come back: ScrollTable posts no OS-level input. */
	@Test
	public void scrollTableDoesNotUseRobot() throws IOException, URISyntaxException {
		File dir = new File(ScrollTable.class.getResource("ScrollTable.class").toURI()).getParentFile();
		File[] classes = dir.listFiles((d, name) -> name.startsWith("ScrollTable") && name.endsWith(".class"));
		assertTrue(classes != null && classes.length > 1, "ScrollTable and its inner classes are found");
		for (File f : classes) {
			String bytes = new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1);
			assertFalse(bytes.contains("java/awt/Robot"), f.getName() + " refers to java.awt.Robot");
		}
	}
}
