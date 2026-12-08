/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.client;
import java.awt.Component;
import java.util.Hashtable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.vcell.client.undo.DocumentHistory;
import org.vcell.client.undo.HistoryHost;
import org.vcell.client.undo.HistoryRecorder;

import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.VersionableType;
import org.vcell.util.importer.PathwayImportPanel.PathwayImportOption;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.ExportEvent;
import cbit.vcell.client.desktop.biomodel.DocumentEditor;
import cbit.vcell.client.desktop.simulation.SimulationWindow;
import org.vcell.api.server.ConnectionStatus;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.xml.merge.XmlTreeDiff;

public abstract class DocumentWindowManager extends TopLevelWindowManager implements java.awt.event.ActionListener, DataViewerManager {

	private final SimulationRunQueue simulationRunQueue = new SimulationRunQueue(); // this window's simulation runs, newest first

	/** The simulation runs requested from this window: on the server, and on this computer. */
	public SimulationRunQueue getSimulationRunQueue() {
		return this.simulationRunQueue;
	}
	
	/**
	 * identifying string, for hashtable passing, et. al
	 */
	public final static String IDENT = "DocumentWindowManager";
	public static final String SELECT_GEOM_POPUP = "SelectGeomPopup";

	private JPanel jPanel = null;
	private String documentID = null;
	
	public static class GeometrySelectionInfo{
		private VCDocumentInfo vcDocumentInfo;
		private VCDocument.DocumentCreationInfo selectedGeometryDocument;
		private boolean bFromCurrentGeom = false;
		
		public GeometrySelectionInfo(VCDocumentInfo vcDocumentInfo){
			if(!vcDocumentInfo.getVersionType().equals(VersionableType.BioModelMetaData) && 
				!vcDocumentInfo.getVersionType().equals(VersionableType.MathModelMetaData) &&
				!vcDocumentInfo.getVersionType().equals(VersionableType.Geometry)){
				throw new IllegalArgumentException("GeometrySelectionInfo(VCDocumentInfo vcDocumentInfo) must be of VersionableType BioModelMetaData,MathModelMetaData or Geometry");				
			}
			this.vcDocumentInfo = vcDocumentInfo;
		}
		public GeometrySelectionInfo(VCDocument.DocumentCreationInfo selectedGeometryDocument){
			if(selectedGeometryDocument.getDocumentType() != VCDocumentType.GEOMETRY_DOC){
				throw new IllegalArgumentException("GeometrySelectionInfo(VCDocument.DocumentCreationInfo selectedGeometryDocument) must be of type VCDocument.GEOMETRY_DOC");
			}
			this.selectedGeometryDocument = selectedGeometryDocument;
		}
		public GeometrySelectionInfo(){
			this.bFromCurrentGeom = true;
		}
		public VCDocumentInfo getVCDocumentInfo(){
			return vcDocumentInfo;
		}
		public VCDocument.DocumentCreationInfo getDocumentCreationInfo(){
			return selectedGeometryDocument;
		}
		public boolean bFromCurrentGeom(){
			return bFromCurrentGeom;
		}
	}
	

public DocumentWindowManager(JPanel panel, RequestManager requestManager, VCDocument vcDocument) {
	super(requestManager);
	setJPanel(panel);
	// figure out unique documentID
	setDocumentID(vcDocument);
}


public abstract void addResultsFrame(SimulationWindow simWindow);



public void compareWithSaved() {

	if (getVCDocument().getVersion() == null) { 
		// shouldn't happen (menu should not be available), but check anyway...
		PopupGenerator.showErrorDialog(this, "There is no saved version of this document");
		return;
	}
	final MDIManager mdiManager = new ClientMDIManager(getRequestManager());        
	mdiManager.blockWindow(getManagerID()); 
	
	String taskName = "Comparing with saved"; 
	AsynchClientTask task1 = new AsynchClientTask(taskName, AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {

		@Override
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			XmlTreeDiff xmlTreeDiff = getRequestManager().compareWithSaved(getVCDocument());
			hashTable.put("xmlTreeDiff", xmlTreeDiff);
		}			
	};
	AsynchClientTask task2 = new AsynchClientTask(taskName, AsynchClientTask.TASKTYPE_SWING_BLOCKING, false, false) {

		@Override
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			try {
				if (hashTable.get(ClientTaskDispatcher.TASK_ABORTED_BY_ERROR) == null) {
					XmlTreeDiff xmlTreeDiff = (XmlTreeDiff)hashTable.get("xmlTreeDiff");
					String baselineDesc = getVCDocument()+ ", " + (getVCDocument().getVersion() == null ? "not saved" : getVCDocument().getVersion().getDate());
					String modifiedDesc = "Opened document instance";
					getRequestManager().showComparisonResults(DocumentWindowManager.this, xmlTreeDiff, baselineDesc, modifiedDesc);
				}
			} finally {
				mdiManager.unBlockWindow(getManagerID());
			}
		}
	};
	ClientTaskDispatcher.dispatch(getComponent(), new Hashtable<String, Object>(), new AsynchClientTask[] {task1, task2}, false);
}


private String createTempID() {
	return "TempID" + System.currentTimeMillis();
}



public void dataJobMessage(DataJobEvent event){

	// just pass them along...
	fireDataJobMessage(event);
}


public void exportMessage(ExportEvent exportEvent) {
	//
	// may not come from a simulation, but we'll create a VCSimulationIdentifer to match with the window just in case
	// if it is not a match, no harm.
	//
	VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(exportEvent.getDataKey(),exportEvent.getUser());
	if (haveSimulationWindow(vcSimID) == null) {// && exportEvent.getEventTypeID() != ExportEvent.EXPORT_COMPLETE) {
		return;
	}
	// just pass them along...
	fireExportMessage(exportEvent);
}


public JComponent getComponent() {
	return jPanel;
}


public String getManagerID() {
	return documentID;
}




public User getUser() {
	return getRequestManager().getDocumentManager().getUser();
}

/** Whether a VCell user is signed in ({@link cbit.vcell.clientdb.DocumentManager#isSignedIn()}): the gate on every login-only action. */
public boolean isSignedIn() {
	return getRequestManager().getDocumentManager().isSignedIn();
}


public abstract VCDocument getVCDocument();


abstract SimulationWindow haveSimulationWindow(VCSimulationIdentifier vcSimulationIdentifier);

public void openDocument(VCDocumentType documentType) {
	getRequestManager().openDocument(documentType, this);
}

public void importPathway(PathwayImportOption pathwayImportOption) {
	getRequestManager().openPathway(this, pathwayImportOption);
}


public void reconnect() {
	getRequestManager().reconnect(this);
}



public abstract void resetDocument(VCDocument newDocument);


private DocumentHistory documentHistory = null; // null until the window is shown, and for documents without undo
private HistoryRecorder historyRecorder = null;

/**
 * @return what records and restores this kind of document for undo/redo, or null if it has no undo/redo; called once,
 * when the window is shown
 */
protected HistoryHost createHistoryHost() {
	return null;
}

/** @return this document's undo/redo history, or null if it has none */
public DocumentHistory getDocumentHistory() {
	return this.documentHistory;
}

/**
 * Starts this document's undo/redo history at the document as opened, and records a step after each edit gesture in
 * its window. Called once its window is shown.
 */
public void startHistory() {
	if (null != this.documentHistory) return;
	HistoryHost historyHost = this.createHistoryHost();
	if (null == historyHost) return;
	this.documentHistory = new DocumentHistory(historyHost);
	this.historyRecorder = new HistoryRecorder(this.documentHistory, ClientTaskDispatcher::hasOutstandingTasks);
	this.documentHistory.reset();
	DocumentEditor documentEditor = this.getDocumentEditor();
	if (null != documentEditor) documentEditor.addEditGestureListener(this.historyRecorder::gestureEnded);
}

/** Reads a history step's VCML back into a document; runs off the Swing event thread. */
protected interface HistoryDocumentReader {
	VCDocument read(String vcml) throws Exception;
}

/**
 * Restores a history step: reads its VCML in the background (with the usual progress popup, since a large model takes
 * seconds), then has <code>installer</code> put the document into this window on the Swing event thread.
 * @param vcml      the step's document
 * @param reader    reads the VCML into a document
 * @param installer swaps the read document into this window; must replace the document before anything that can fail
 * @param whenDone  told whether the window now shows the restored document
 */
protected void dispatchHistoryRestore(String vcml, HistoryDocumentReader reader, java.util.function.Consumer<VCDocument> installer,
		java.util.function.Consumer<Boolean> whenDone) {
	final String restoredDocumentKey = "historyRestoredDocument";
	AsynchClientTask readTask = new AsynchClientTask("Reading the earlier version", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
		@Override
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			hashTable.put(restoredDocumentKey, reader.read(vcml));
		}
	};
	AsynchClientTask installTask = new AsynchClientTask("Showing the earlier version", AsynchClientTask.TASKTYPE_SWING_BLOCKING, false, false) {
		@Override
		public void run(Hashtable<String, Object> hashTable) {
			VCDocument restoredDocument = (VCDocument) hashTable.get(restoredDocumentKey);
			if (null == restoredDocument) {
				whenDone.accept(false); // reading failed or was cancelled: the window still shows its document
				return;
			}
			try {
				installer.accept(restoredDocument);
			} finally {
				whenDone.accept(true); // the installer replaces the document first, so even a later failure leaves it shown
			}
		}
	};
	ClientTaskDispatcher.dispatch(this.getComponent(), new Hashtable<>(), new AsynchClientTask[] {readTask, installTask});
}

/** Lets the history go when the window closes. */
public void disposeHistory() {
	if (null == this.documentHistory) return;
	this.historyRecorder.stop();
	this.documentHistory.dispose();
}

/**
 * Starts the history over at the document as it is now: called whenever the document is replaced from outside (save,
 * Revert to Saved, merge, unit conversion), since an older step would bring back keys and versions the save replaced.
 */
protected void resetHistory() {
	if (null == this.documentHistory) return;
	this.historyRecorder.stop();
	this.documentHistory.reset();
}

/** Undoes the last edit; while a table cell is being edited, cancels that edit instead. */
public void undo() {
	if (null == this.documentHistory || DocumentWindowManager.isModalDialogActive()) return;
	if (DocumentWindowManager.cancelFocusedTableEdit()) return;
	this.historyRecorder.stop();
	this.documentHistory.undo();
}

/** Redoes the last undone edit. */
public void redo() {
	if (null == this.documentHistory || DocumentWindowManager.isModalDialogActive()) return;
	if (DocumentWindowManager.cancelFocusedTableEdit()) return;
	this.historyRecorder.stop();
	this.documentHistory.redo();
}

// a modal dialog (such as the simulation editor) may be editing a copy that it writes back on OK: leave the model alone
private static boolean isModalDialogActive() {
	java.awt.Window activeWindow = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
	return activeWindow instanceof java.awt.Dialog dialog && dialog.isModal();
}

// an edit typed into a table cell is not in the model yet: Undo throws it away, as a text field's own undo would
private static boolean cancelFocusedTableEdit() {
	Component focusOwner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
	JTable table = (JTable) SwingUtilities.getAncestorOfClass(JTable.class, focusOwner);
	if (null == table || !table.isEditing()) return false;
	table.getCellEditor().cancelCellEditing();
	return true;
}

/**
 * Whether a child window may stay open when undo/redo replaces the document: only windows that hold no objects of the
 * replaced document, or that the restore re-points (simulation results). Any other kind closes, so a new kind of child
 * window is safe until someone decides it can stay.
 */
protected static boolean survivesHistoryRestore(Object childWindowContext) {
	return childWindowContext instanceof SimulationWindow
			|| childWindowContext instanceof cbit.plot.gui.PlotPane
			|| childWindowContext instanceof cbit.vcell.client.data.KymographPanel
			|| childWindowContext instanceof cbit.vcell.simdata.gui.PdeTimePlotMultipleVariablesPanel
			|| childWindowContext instanceof cbit.vcell.client.data.ODETimePlotMultipleScansPanel
			|| childWindowContext instanceof XmlTreeDiff
			|| TopLevelWindowManager.isPreferencesWindow(childWindowContext);
}



public void revertToSaved() {
	if (getVCDocument().getVersion() == null) {
		// shouldn't happen (menu should not be available), but check anyway...
		PopupGenerator.showErrorDialog(this, "There is no saved version of this document");
		return;
	}
	String confirm = PopupGenerator.showWarningDialog(this, getRequestManager().getUserPreferences(), UserMessage.warn_RevertToSaved,null);
	if (confirm.equals(UserMessage.OPTION_CANCEL)){
		//user canceled
		return;
	}
	getRequestManager().revertToSaved(this);
}



public void saveDocument(boolean replace) {
	getRequestManager().saveDocument(this, replace);
}



public void saveDocumentAsNew() {
	getRequestManager().saveDocumentAsNew(this);
}


protected void setDocumentID(VCDocument vcDocument) {
	String oldID = getManagerID();
	if (vcDocument.getVersion() != null) {
		setDocumentID(vcDocument.getVersion().getVersionKey().toString());
	} else {
		// if vcDocument has no Version it was never saved, it was created in this session
		// we generate a temporary ID (until first save occurs, if ever)
		setDocumentID(createTempID());
	}
	getRequestManager().managerIDchanged(oldID, getManagerID());
}


private void setDocumentID(java.lang.String newDocumentID) {
	documentID = newDocumentID;
}



private void setJPanel(javax.swing.JPanel newJPanel) {
	jPanel = newJPanel;
}



public void showFieldDataWindow() {
	getRequestManager().showFieldDataWindow(null);
}



public void startExport(Component requester,OutputContext outputContext,ExportSpecs exportSpecs) {
	getRequestManager().startExport(outputContext,requester, exportSpecs);
}

public abstract void updateConnectionStatus(ConnectionStatus connStatus);

public abstract DocumentEditor getDocumentEditor( );

/**
 * Called once this document's top-level window has been made visible. Only then is
 * the work-area panel inside a realized window, which is what child windows need in
 * order to find their {@link cbit.vcell.client.ChildWindowManager}. Managers whose
 * content lives in a child window rather than in the work area itself override this
 * to open that child window; the default is to do nothing.
 */
public void documentWindowShown() {
}
}

