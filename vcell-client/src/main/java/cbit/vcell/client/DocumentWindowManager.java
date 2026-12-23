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
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.client.logicalwindow.LWNamespace;
import org.vcell.client.undo.DocumentHistory;
import org.vcell.client.undo.HistoryHost;
import org.vcell.client.undo.HistoryRecorder;
import org.vcell.client.undo.RecoveryDocument;
import org.vcell.client.undo.RecoveryReason;
import org.vcell.client.undo.RecoveryStore;
import org.vcell.client.undo.RecoveryVersion;
import org.vcell.client.versions.VersionOrder;

import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionInfo;
import org.vcell.util.document.VersionableType;
import org.vcell.util.importer.PathwayImportPanel.PathwayImportOption;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.ExportEvent;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.client.desktop.VersionHistoryDialog;
import cbit.vcell.client.desktop.biomodel.DocumentEditor;
import cbit.vcell.client.desktop.simulation.SimulationWindow;
import org.vcell.api.server.ConnectionStatus;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.clientdb.DatabaseEvent;
import cbit.vcell.clientdb.DatabaseListener;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import cbit.xml.merge.XmlTreeDiff;

public abstract class DocumentWindowManager extends TopLevelWindowManager implements java.awt.event.ActionListener, DataViewerManager {
	private static final Logger lg = LogManager.getLogger(DocumentWindowManager.class);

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

// recovery versions (RecoveryStore): written on save, every few minutes while there are unsaved edits, when undo steps
// fall off the history, and on closing without saving
private static final int RECOVERY_INTERVAL_MILLIS = 1000 * Integer.getInteger("vcell.recoveryIntervalSeconds", 5 * 60); // shorter for testing
private final SavedVersionsFollower savedVersionsFollower = new SavedVersionsFollower();
private VersionHistoryDialog versionHistoryDialog = null; // the one last opened, if any
private String recoveryWindowId = UUID.randomUUID().toString(); // this window in the store; also names the document until it is saved
private RecoveryDocument openRecoveryDocument = null; // the document as marked open in the store
private Timer recoveryTimer = null;
private int lastRecoveryHash = 0;     // the VCML last written as a recovery version, so an unchanged one isn't written again
private int lastRecoveryLength = -1;
private long lastRecoveryMillis = 0;
private boolean nextResetIsSave = false;
private VCDocument savedOnClose = null; // what the save before closing saved: closing leaves the window as it was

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
	this.startRecovery();
	this.getRequestManager().getDocumentManager().addDatabaseListener(this.savedVersionsFollower);
}

/**
 * @return which document recovery versions of this window belong to: its version branch once saved, else an id of the
 * window's own; null for documents without recovery versions
 */
public RecoveryDocument recoveryDocument() {
	if (null == this.documentHistory) return null;
	return this.recoveryDocumentOf(this.getVCDocument());
}

private RecoveryDocument recoveryDocumentOf(VCDocument document) {
	if (null == document) return null;
	String documentType = switch (document.getDocumentType()) {
		case BIOMODEL_DOC -> "BioModel";
		case MATHMODEL_DOC -> "MathModel";
		default -> null;
	};
	if (null == documentType) return null;
	Version version = document.getVersion();
	String versionBranch = null == version || null == version.getBranchID() ? null : version.getBranchID().toString();
	return RecoveryDocument.of(documentType, document.getName(), versionBranch, this.recoveryWindowId);
}

private void startRecovery() {
	RecoveryDocument recoveryDocument = this.recoveryDocument();
	if (null == recoveryDocument) return;
	this.followRecoveryDocument(recoveryDocument);
	this.documentHistory.setOverflowListener(this::undoStepOverflowed);
	this.recoveryTimer = new Timer(RECOVERY_INTERVAL_MILLIS, event -> this.autosaveRecoveryVersion());
	this.recoveryTimer.start();
}

// marks the document open in the store, moving the mark if the document's key changed (its first save)
private void followRecoveryDocument(RecoveryDocument recoveryDocument) {
	RecoveryDocument previous = this.openRecoveryDocument;
	if (null != previous && previous.equals(recoveryDocument)) return;
	this.openRecoveryDocument = recoveryDocument;
	RecoveryStore recoveryStore = RecoveryStore.shared();
	recoveryStore.afterWrites(() -> {
		if (null != previous && !previous.key().equals(recoveryDocument.key())) recoveryStore.markClosed(previous);
		recoveryStore.markOpen(recoveryDocument);
	});
}

private void writeRecoveryVersion(String vcml, RecoveryReason reason, String label) {
	this.writeRecoveryVersion(this.recoveryDocument(), vcml, reason, label);
}

private void writeRecoveryVersion(RecoveryDocument recoveryDocument, String vcml, RecoveryReason reason, String label) {
	if (null == recoveryDocument || null == vcml) return;
	this.followRecoveryDocument(recoveryDocument);
	this.lastRecoveryHash = vcml.hashCode();
	this.lastRecoveryLength = vcml.length();
	this.lastRecoveryMillis = System.currentTimeMillis();
	RecoveryStore.shared().writeLater(recoveryDocument, vcml, reason, label);
}

private boolean isLastRecoveryVersion(String vcml) {
	return vcml.length() == this.lastRecoveryLength && vcml.hashCode() == this.lastRecoveryHash;
}

// every few minutes: the unsaved edits, unless nothing changed since the last recovery version
private void autosaveRecoveryVersion() {
	if (null == this.documentHistory || this.documentHistory.isRestoring() || ClientTaskDispatcher.hasOutstandingTasks()) return;
	this.documentHistory.record();
	if (!this.documentHistory.hasEditsSinceReset()) return;
	String vcml = this.documentHistory.currentVcml();
	if (null == vcml || this.isLastRecoveryVersion(vcml)) return;
	this.writeRecoveryVersion(vcml, RecoveryReason.AUTOSAVE, this.documentHistory.undoLabel());
}

// an undo step fell off the history: keep it on disk, at most once per autosave interval
private void undoStepOverflowed(String label, Supplier<String> vcml) {
	if (System.currentTimeMillis() - this.lastRecoveryMillis < RECOVERY_INTERVAL_MILLIS) return;
	this.writeRecoveryVersion(vcml.get(), RecoveryReason.UNDO_OVERFLOW, label);
}

/**
 * Carries on for the window a crash left behind: its recovered document keeps one history, a never-saved one included,
 * and is no longer offered once this window has it open. Called before the window is shown.
 * @param recoveredVersion the version this window opens with
 */
public void continueRecoveryOf(RecoveryVersion recoveredVersion) {
	this.recoveryWindowId = recoveredVersion.windowId();
}

/** @return whether this window's document has a Version History: BioModels and MathModels do, geometries don't */
public boolean hasVersionHistory() {
	return null != this.recoveryDocument();
}

/** What Version History shows: the model's name, its versions, and what is missing and why (or null). */
private record ListedVersions(String modelName, List<VersionHistoryDialog.Entry> entries, String note) {}

/**
 * Shows the document's Version History: its versions saved to the database and its recovery versions. Lists them in
 * the background, after any recovery version still being written. One already open comes to the front instead.
 */
public void showVersionHistory() {
	if (null != this.versionHistoryDialog && this.versionHistoryDialog.isDisplayable()) {
		this.refreshVersionHistory();
		this.versionHistoryDialog.toFront();
		return;
	}
	VCDocument document = this.getVCDocument();
	RecoveryDocument recoveryDocument = this.recoveryDocument();
	final String listedKey = "listedVersions";
	AsynchClientTask listTask = new AsynchClientTask("Listing versions", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
		@Override
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			if (null != recoveryDocument) {
				CountDownLatch written = new CountDownLatch(1);
				RecoveryStore.shared().afterWrites(written::countDown);
				written.await(30, TimeUnit.SECONDS);
			}
			hashTable.put(listedKey, DocumentWindowManager.this.listVersions(document, recoveryDocument));
		}
	};
	AsynchClientTask showTask = new AsynchClientTask("Showing versions", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
		@Override
		public void run(Hashtable<String, Object> hashTable) {
			ListedVersions listed = (ListedVersions) hashTable.get(listedKey);
			ClientRequestManager requestManager = (ClientRequestManager) DocumentWindowManager.this.getRequestManager();
			VersionHistoryDialog dialog = new VersionHistoryDialog(
					LWNamespace.findLWOwner(DocumentWindowManager.this.getComponent()), listed.modelName(), listed.entries(),
					entry -> requestManager.openVersion(entry, DocumentWindowManager.this),
					entry -> requestManager.compareVersionWithWindow(entry, DocumentWindowManager.this),
					DocumentWindowManager.this.savedVersionActions(requestManager), listed.note());
			DocumentWindowManager.this.versionHistoryDialog = dialog;
			dialog.setVisible(true);
		}
	};
	ClientTaskDispatcher.dispatch(this.getComponent(), new Hashtable<>(), new AsynchClientTask[] {listTask, showTask});
}

// off the Swing thread: reads the recovery versions' index
private ListedVersions listVersions(VCDocument document, RecoveryDocument recoveryDocument) {
	List<VersionHistoryDialog.Entry> entries = new ArrayList<>();
	if (null != recoveryDocument) {
		for (RecoveryVersion version : RecoveryStore.shared().versions(recoveryDocument.key())) {
			entries.add(VersionHistoryDialog.Entry.of(version));
		}
	}
	Version version = document.getVersion();
	String note = null == version || null == version.getBranchID()
			? "This model has not been saved to the VCell database."
			: this.addSavedVersions(entries, version);
	return new ListedVersions(document.getName(), entries, note);
}

// lists the versions again in an open Version History, in the background: one was saved, renamed or deleted
private void refreshVersionHistory() {
	VersionHistoryDialog dialog = this.versionHistoryDialog;
	if (null == dialog || !dialog.isDisplayable()) return;
	VCDocument document = this.getVCDocument();
	RecoveryDocument recoveryDocument = this.recoveryDocument();
	RecoveryStore.shared().afterWrites(() -> {
		ListedVersions listed = this.listVersions(document, recoveryDocument);
		SwingUtilities.invokeLater(() -> {
			if (dialog.isDisplayable()) dialog.showVersions(listed.modelName(), listed.entries(), listed.note());
		});
	});
}

/** Follows the database's changes to this model's versions, whichever window made them. */
private final class SavedVersionsFollower implements DatabaseListener {
	@Override
	public void databaseInsert(DatabaseEvent event) {
		this.follow(event.getNewVersionInfo());
	}

	@Override
	public void databaseDelete(DatabaseEvent event) {
		this.follow(event.getOldVersionInfo());
	}

	@Override
	public void databaseUpdate(DatabaseEvent event) {
		this.follow(event.getNewVersionInfo());
	}

	@Override
	public void databaseRefresh(DatabaseEvent event) {
		DocumentWindowManager.this.savedVersionsChanged();
	}

	private void follow(VersionInfo changed) {
		Version version = DocumentWindowManager.this.getVCDocument().getVersion();
		if (null == version || null == version.getBranchID() || null == changed) return;
		if (version.getBranchID().equals(changed.getVersion().getBranchID())) DocumentWindowManager.this.savedVersionsChanged();
	}
}

// Latest may have moved, or the version's name changed
private void savedVersionsChanged() {
	((ClientRequestManager) this.getRequestManager()).updateTitle(this);
	this.refreshVersionHistory();
}

/**
 * Which saved version the window's edits are based on, for its title: "Latest" when it is the newest of its model's
 * versions (by key), else its name in quotes, else null (it has no name; the title shows its date). From the cached
 * version lists: a title needn't wait for the server.
 */
public String baseVersionLabel() {
	Version version = this.getVCDocument().getVersion();
	if (null == version || null == version.getBranchID()) return null;
	try {
		List<VCDocumentInfo> savedVersions = this.savedVersionsOf(version.getBranchID());
		for (VCDocumentInfo savedVersion : savedVersions) {
			if (!savedVersion.getVersion().getVersionKey().equals(version.getVersionKey())) continue;
			if (savedVersion == VersionOrder.newestOf(savedVersions)) return "Latest";
			String givenName = savedVersion.getGivenName();
			return null == givenName ? null : "\u201C" + givenName + "\u201D";
		}
		return null;
	} catch (RuntimeException | DataAccessException notListed) {
		return null;
	}
}

// Version History's rename and Delete, for the user's own versions that are neither archived nor published
private VersionHistoryDialog.SavedVersionActions savedVersionActions(ClientRequestManager requestManager) {
	return new VersionHistoryDialog.SavedVersionActions() {
		@Override
		public boolean canChange(VCDocumentInfo saved) {
			Version version = saved.getVersion();
			User user = requestManager.getDocumentManager().getUser();
			if (null == user || !version.getOwner().compareEqual(user)) return false;
			return version.getFlag().compareEqual(VersionFlag.Current);
		}

		@Override
		public void rename(VCDocumentInfo saved, String name) {
			requestManager.renameVersion(saved, name, DocumentWindowManager.this);
		}

		@Override
		public void delete(VCDocumentInfo saved, Runnable finished) {
			requestManager.deleteVersion(saved, DocumentWindowManager.this, finished);
		}
	};
}

// adds the database's versions of this document to entries (version: the one in this window); returns why they could
// not be listed, or null
private String addSavedVersions(List<VersionHistoryDialog.Entry> entries,
		Version version) {
	try {
		for (VCDocumentInfo savedVersion : this.savedVersionsOf(version.getBranchID())) {
			boolean inThisWindow = savedVersion.getVersion().getVersionKey().equals(version.getVersionKey());
			entries.add(VersionHistoryDialog.Entry.of(savedVersion, inThisWindow));
		}
		return null;
	} catch (RuntimeException | DataAccessException notListed) {
		lg.warn("could not list the saved versions", notListed);
		return null == notListed.getMessage() ? "The saved versions could not be listed."
				: "The saved versions could not be listed: " + notListed.getMessage();
	}
}

// the database's versions of this document: those sharing its version branch
private List<VCDocumentInfo> savedVersionsOf(BigDecimal versionBranch) throws DataAccessException {
	DocumentManager documentManager = this.getRequestManager().getDocumentManager();
	VCDocumentInfo[] candidates = switch (this.getVCDocument().getDocumentType()) {
		case BIOMODEL_DOC -> documentManager.getBioModelInfos();
		case MATHMODEL_DOC -> documentManager.getMathModelInfos();
		default -> new VCDocumentInfo[0];
	};
	List<VCDocumentInfo> savedVersions = new ArrayList<>();
	for (VCDocumentInfo candidate : candidates) {
		if (null == candidate || null == candidate.getVersion()) continue;
		if (!versionBranch.equals(candidate.getVersion().getBranchID())) continue;
		savedVersions.add(candidate);
	}
	return savedVersions;
}

/** Puts the document a save returned into this window; its recovery version is marked as saved. */
public void resetToSaved(VCDocument savedDocument) {
	this.nextResetIsSave = true;
	try {
		this.resetDocument(savedDocument);
	} finally {
		this.nextResetIsSave = false;
	}
}

/** Says that the document was saved in order to close this window, which keeps showing it as it was until it closes. */
public void noteSavedOnClose(VCDocument savedDocument) {
	this.savedOnClose = savedDocument;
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
	this.getRequestManager().getDocumentManager().removeDatabaseListener(this.savedVersionsFollower);
	this.historyRecorder.stop();
	this.closeRecovery();
	this.documentHistory.dispose();
}

// keeps what was saved, or the edits when closing without saving, as a recovery version, then marks the document closed
private void closeRecovery() {
	if (null == this.recoveryTimer) return;
	this.recoveryTimer.stop();
	if (!this.documentHistory.isRestoring()) this.documentHistory.record();
	if (null != this.savedOnClose) {
		this.writeRecoveryVersion(this.recoveryDocumentOf(this.savedOnClose), DocumentWindowManager.vcmlOf(this.savedOnClose),
				RecoveryReason.SAVED, this.documentHistory.undoLabel());
	} else if (this.documentHistory.hasEditsSinceReset()) {
		this.writeRecoveryVersion(this.documentHistory.currentVcml(), RecoveryReason.CLOSED_UNSAVED, this.documentHistory.undoLabel());
	}
	RecoveryDocument closedDocument = this.openRecoveryDocument;
	if (null != closedDocument) RecoveryStore.shared().afterWrites(() -> RecoveryStore.shared().markClosed(closedDocument));
	this.openRecoveryDocument = null;
}

private static String vcmlOf(VCDocument document) {
	try {
		if (document instanceof BioModel bioModel) return XmlHelper.bioModelToXML(bioModel, true);
		if (document instanceof MathModel mathModel) return XmlHelper.mathModelToXML(mathModel);
		return null;
	} catch (XmlParseException | RuntimeException notWritable) {
		lg.warn("could not write the saved document as a recovery version", notWritable);
		return null;
	}
}

/**
 * Starts the history over at the document as it is now: called whenever the document is replaced from outside (save,
 * Revert to Saved, merge, unit conversion), since an older step would bring back keys and versions the save replaced.
 */
protected void resetHistory() {
	if (null == this.documentHistory) return;
	this.historyRecorder.stop();
	boolean saved = this.nextResetIsSave;
	this.nextResetIsSave = false;
	boolean edited = this.documentHistory.hasEditsSinceReset();
	// replaced from outside (Revert, a change of units, ...): keep the edits being replaced
	if (edited && !saved) this.writeRecoveryVersion(this.documentHistory.currentVcml(), RecoveryReason.REPLACED, this.documentHistory.undoLabel());
	String lastLabel = this.documentHistory.undoLabel();
	this.documentHistory.reset();
	// saved: keep what was saved, as it now is (with the keys of its new version). Unedited too: a recovered model saved
	// at once is no longer unsaved work, which its newest recovery version has to say
	if (saved) this.writeRecoveryVersion(this.documentHistory.currentVcml(), RecoveryReason.SAVED, lastLabel);
	this.refreshVersionHistory();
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

