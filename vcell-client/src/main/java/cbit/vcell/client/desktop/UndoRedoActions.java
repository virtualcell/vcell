package cbit.vcell.client.desktop;

import cbit.vcell.client.DocumentWindowManager;
import org.vcell.client.undo.DocumentHistory;
import org.vcell.util.gui.ShortcutsWizard;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A document window's Undo and Redo: the actions behind its Edit menu and the shortcuts, kept enabled and labelled
 * ("Undo Delete Reaction") from the window's <code>DocumentHistory</code>.
 */
public final class UndoRedoActions {
	private static final String UNDO_TEXT = "Undo";
	private static final String REDO_TEXT = "Redo";

	private final Supplier<DocumentWindowManager> windowManagerSupplier;
	private final Action undoAction;
	private final Action redoAction;
	private final Runnable historyChangeListener = this::refresh;
	private DocumentHistory listenedHistory = null;

	/** @param windowManagerSupplier the window's manager, which may not be set yet */
	UndoRedoActions(Supplier<DocumentWindowManager> windowManagerSupplier){
		this.windowManagerSupplier = windowManagerSupplier;
		this.undoAction = new AbstractAction(UNDO_TEXT) {
			@Override
			public void actionPerformed(ActionEvent actionEvent){
				UndoRedoActions.this.runOnceMenuClosed(DocumentWindowManager::undo);
			}
		};
		this.redoAction = new AbstractAction(REDO_TEXT) {
			@Override
			public void actionPerformed(ActionEvent actionEvent){
				UndoRedoActions.this.runOnceMenuClosed(DocumentWindowManager::redo);
			}
		};
		this.undoAction.putValue(Action.ACCELERATOR_KEY, ShortcutsWizard.keyStrokeFor(ShortcutsWizard.Shortcut.UNDO));
		this.redoAction.putValue(Action.ACCELERATOR_KEY, ShortcutsWizard.keyStrokeFor(ShortcutsWizard.Shortcut.REDO));
		this.refresh();
	}

	// an open menu gives its window's root pane the keyboard, and gives it back just after its item runs: undo and redo
	// go by where the keyboard is (a table cell being edited, the control to return to), so they wait for that
	private void runOnceMenuClosed(Consumer<DocumentWindowManager> undoOrRedo){
		DocumentWindowManager windowManager = this.windowManagerSupplier.get();
		if (null == windowManager) return;
		if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JRootPane) {
			SwingUtilities.invokeLater(() -> undoOrRedo.accept(windowManager));
			return;
		}
		undoOrRedo.accept(windowManager);
	}

	Action undoAction(){
		return this.undoAction;
	}

	Action redoAction(){
		return this.redoAction;
	}

	/** @return the Edit menu: Undo and Redo, refreshed each time it opens */
	JMenu createEditMenu(){
		JMenu editMenu = new JMenu("Edit");
		editMenu.setName("EditMenu");
		JMenuItem undoMenuItem = new JMenuItem(this.undoAction);
		undoMenuItem.setName("UndoMenuItem");
		JMenuItem redoMenuItem = new JMenuItem(this.redoAction);
		redoMenuItem.setName("RedoMenuItem");
		editMenu.add(undoMenuItem);
		editMenu.add(redoMenuItem);
		editMenu.addMenuListener(new MenuListener() {
			@Override
			public void menuSelected(MenuEvent menuEvent){
				UndoRedoActions.this.refresh();
			}

			@Override
			public void menuDeselected(MenuEvent menuEvent){}

			@Override
			public void menuCanceled(MenuEvent menuEvent){}
		});
		return editMenu;
	}

	/** Brings the actions up to date with the window's history, starting to follow it if it is new. */
	void refresh(){
		DocumentHistory documentHistory = this.currentHistory();
		this.followHistory(documentHistory);
		boolean canUndo = null != documentHistory && documentHistory.canUndo();
		boolean canRedo = null != documentHistory && documentHistory.canRedo();
		this.undoAction.setEnabled(canUndo);
		this.redoAction.setEnabled(canRedo);
		this.undoAction.putValue(Action.NAME, UndoRedoActions.withLabel(UNDO_TEXT, canUndo ? documentHistory.undoLabel() : null));
		this.redoAction.putValue(Action.NAME, UndoRedoActions.withLabel(REDO_TEXT, canRedo ? documentHistory.redoLabel() : null));
	}

	// listens to documentHistory instead of the history listened to so far, if it is a different one
	private void followHistory(DocumentHistory documentHistory){
		if (documentHistory == this.listenedHistory) return;
		if (null != this.listenedHistory) this.listenedHistory.removeChangeListener(this.historyChangeListener);
		if (null != documentHistory) documentHistory.addChangeListener(this.historyChangeListener);
		this.listenedHistory = documentHistory;
	}

	private DocumentHistory currentHistory(){
		DocumentWindowManager windowManager = this.windowManagerSupplier.get();
		if (null == windowManager) return null;
		return windowManager.getDocumentHistory();
	}

	private static String withLabel(String verb, String label){
		if (null == label || label.isBlank()) return verb;
		return verb + " " + label;
	}
}
