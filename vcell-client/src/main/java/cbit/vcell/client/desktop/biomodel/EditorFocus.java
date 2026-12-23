package cbit.vcell.client.desktop.biomodel;

import cbit.vcell.client.task.ClientTaskDispatcher;

import javax.swing.DefaultListSelectionModel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Window;

/**
 * Where the keyboard is in an editor: the control with the focus, and its table cell or text caret. Taken before undo or
 * redo replaces the document, and given back after, since showing another document moves or drops all of it.
 */
public final class EditorFocus {
	private static final int TASKS_CHECK_MILLIS = 50;
	private static final int MAX_TASKS_CHECKS = 100; // 5 seconds: tasks elsewhere in the client may go on much longer

	private final Component component; // null when the focus is elsewhere
	private final int row, column, rowCount; // of a table
	private final boolean rowSelected;
	private final int caret; // of a text field

	private EditorFocus(Component component){
		this.component = component;
		JTable table = component instanceof JTable jTable ? jTable : null;
		this.row = null == table ? -1 : table.getSelectionModel().getLeadSelectionIndex();
		this.column = null == table ? -1 : table.getColumnModel().getSelectionModel().getLeadSelectionIndex();
		this.rowCount = null == table ? 0 : table.getRowCount();
		this.rowSelected = null != table && 0 <= this.row && table.isRowSelected(this.row);
		this.caret = component instanceof JTextComponent text ? text.getCaretPosition() : 0;
	}

	/** The focus in the editor now, or as its window last had it, should another window have it. */
	public static EditorFocus in(DocumentEditor editor){
		Window window = SwingUtilities.getWindowAncestor(editor);
		Component focusOwner = null == window ? null : window.getMostRecentFocusOwner();
		boolean inEditor = null != focusOwner && SwingUtilities.isDescendingFrom(focusOwner, editor);
		return new EditorFocus(inEditor ? focusOwner : null);
	}

	/** @return whether the editor had the keyboard, so there is something to give back */
	public boolean isInEditor(){
		return null != this.component;
	}

	/**
	 * Puts the keyboard back, if the control still shows; its window need not be in front. Showing an application loads
	 * it in tasks of their own, which block the window again, so this waits for them.
	 */
	public void giveBack(){
		if (!ClientTaskDispatcher.isBusy()) {
			this.giveBackNow();
			return;
		}
		int[] checks = {0};
		Timer tasksCheck = new Timer(TASKS_CHECK_MILLIS, null);
		tasksCheck.addActionListener(event -> {
			if (ClientTaskDispatcher.isBusy() && MAX_TASKS_CHECKS > ++checks[0]) return;
			tasksCheck.stop();
			SwingUtilities.invokeLater(this::giveBackNow); // after the tasks' own last step, which moves the focus too
		});
		tasksCheck.start();
	}

	private void giveBackNow(){
		if (null == this.component || !this.component.isShowing()) return;
		if (this.component instanceof JTable table) this.selectCell(table);
		if (this.component instanceof JTextComponent text) text.setCaretPosition(Math.min(this.caret, text.getDocument().getLength()));
		this.component.requestFocusInWindow();
	}

	private void selectCell(JTable table){
		// with rows added or removed, the same row number may be another row
		if (this.rowCount != table.getRowCount() || 0 > this.row || this.row >= this.rowCount) return;
		// rows selected again as objects of the model stay so; adding a row already selected only moves the keyboard to it
		if (0 < table.getSelectedRowCount() && !table.isRowSelected(this.row)) return;
		if (this.rowSelected) table.addRowSelectionInterval(this.row, this.row);
		else if (table.getSelectionModel() instanceof DefaultListSelectionModel rowSelection) rowSelection.moveLeadSelectionIndex(this.row);
		if (0 > this.column || this.column >= table.getColumnCount()) return;
		table.getColumnModel().getSelectionModel().setSelectionInterval(this.column, this.column);
	}
}
