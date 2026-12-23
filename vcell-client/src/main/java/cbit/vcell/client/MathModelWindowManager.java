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

import java.awt.BorderLayout;
import java.util.Collections;
import java.util.Hashtable;
import java.util.Map;
import java.util.function.Consumer;

import javax.swing.JPanel;

import org.vcell.util.BeanUtils;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VersionableTypeVersion;

import cbit.vcell.client.ChildWindowManager.ChildWindow;
import cbit.vcell.client.constants.GuiConstants;
import cbit.vcell.client.desktop.biomodel.DocumentEditor;
import cbit.vcell.client.desktop.mathmodel.MathModelEditor;
import cbit.vcell.client.desktop.simulation.SimulationWindow;
import cbit.vcell.client.desktop.simulation.SimulationWorkspace;
import org.vcell.api.server.ConnectionStatus;
import cbit.vcell.client.server.SimStatusEvent;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.geometry.Geometry;
import cbit.vcell.geometry.GeometryThumbnailImageFactoryAWT;
import cbit.vcell.geometry.gui.GeometryViewer;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.DataEvent;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationInfo;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.client.undo.HistoryHost;
import org.vcell.client.undo.SidecarState;
import org.vcell.client.undo.VcmlEditDescriber;
import org.vcell.client.undo.SimulationDirtyFlags;
/**
 * Insert the type's description here.
 * Creation date: (5/14/2004 10:52:17 AM)
 * @author: Anuradha Lakshminarayana
 */
public class MathModelWindowManager extends DocumentWindowManager implements java.beans.PropertyChangeListener, java.awt.event.ActionListener{
	private static final Logger lg = LogManager.getLogger(MathModelWindowManager.class);
	private MathModel mathModel = null;
	private MathModelEditor mathModelEditor = null;
	
	// results windows and plots
	private Hashtable<VCSimulationIdentifier, SimulationWindow> simulationWindowsHash = new Hashtable<VCSimulationIdentifier, SimulationWindow>();
	private SimulationWorkspace simulationWorkspace;
	
	//Field Data help.  Set if copied from a BioModel Application.
	//Used to substitute Field Data while saving a MathModel.
	private VersionableTypeVersion copyFromBioModelAppVersionableTypeVersion = null;


public MathModelWindowManager(JPanel panel, RequestManager aRequestManager, final MathModel aMathModel) {
	super(panel, aRequestManager, aMathModel);
	mathModel = aMathModel;
	simulationWorkspace = new SimulationWorkspace(MathModelWindowManager.this, getMathModel());
	mathModel.addPropertyChangeListener(this);
	
	getJPanel().setLayout(new BorderLayout());
	mathModelEditor = new MathModelEditor();
	mathModelEditor.setMathModel(getMathModel());
	mathModelEditor.setMathModelWindowManager(this);

	getJPanel().add(mathModelEditor, BorderLayout.CENTER);
}


	/**
	 * Invoked when an action occurs.
	 */
public void actionPerformed(java.awt.event.ActionEvent e) {
	
	String actionCommand = e.getActionCommand();
	final Object source = e.getSource();

	if(source instanceof GeometryViewer && actionCommand.equals(GuiConstants.ACTIONCMD_CREATE_GEOMETRY) || actionCommand.equals(GuiConstants.ACTIONCMD_EDITCURRENTSPATIAL_GEOMETRY)){
			AsynchClientTask geomRegionsTask = new AsynchClientTask("Update Geometric regions", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
				@Override
					public void run(Hashtable<String, Object> hashTable) throws Exception {
						Geometry newGeom = (Geometry)hashTable.get("doc");
						ClientRequestManager.continueAfterMathModelGeomChangeWarning(MathModelWindowManager.this, newGeom);
						newGeom.precomputeAll(new GeometryThumbnailImageFactoryAWT());					}
			};
			AsynchClientTask applyGeomTask = new AsynchClientTask("Apply Geometry", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
				@Override
					public void run(Hashtable<String, Object> hashTable) throws Exception {
						Geometry newGeom = (Geometry)hashTable.get("doc");
						if(newGeom.getName() == null){
							newGeom.setName(
								getMathModel().getName()+"_"+
								BeanUtils.generateDateTimeString());
						}
						((MathModel)getVCDocument()).getMathDescription().setGeometry(newGeom);
					}
			};

		createGeometry(getMathModel().getMathDescription().getGeometry(),
				new AsynchClientTask[] {/*editSelectTask,*/geomRegionsTask,applyGeomTask}
		,TopLevelWindowManager.DEFAULT_CREATEGEOM_SELECT_DIALOG_TITLE,TopLevelWindowManager.APPLY_GEOMETRY_BUTTON_TEXT,
		(actionCommand.equals(GuiConstants.ACTIONCMD_EDITCURRENTSPATIAL_GEOMETRY)?new DocumentWindowManager.GeometrySelectionInfo():null));
	}

	if (source instanceof GeometryViewer && actionCommand.equals(GuiConstants.ACTIONCMD_CHANGE_GEOMETRY)) {
		Hashtable<String, Object> hashTable = new Hashtable<String, Object>();
		hashTable.put(SELECT_GEOM_POPUP, true);
		getRequestManager().changeGeometry(this, null,hashTable);
	}	
}


public void addResultsFrame(SimulationWindow simWindow) {
	simulationWindowsHash.put(simWindow.getVcSimulationIdentifier(), simWindow);
	
	ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(getJPanel());
	ChildWindow childWindow = childWindowManager.getChildWindowFromContext(simWindow);
	if (childWindow==null){
		// help: the data viewers (ODEDataViewer, PDEDataViewer) say the page about their open tab
		childWindow = childWindowManager.addChildWindow(simWindow.getDataViewer(), simWindow, "simulation results for "+simWindow.getSimulation().getName());
		simWindow.setChildWindow(childWindow);
		childWindow.setIsCenteredOnParent();
		childWindow.pack();
	}
	childWindow.show();
}


/**
 * Insert the method's description here.
 * Creation date: (7/20/2004 1:13:06 PM)
 */
private void checkValidSimulationDataViewerFrames() {
	SimulationWindow[] simWindows = Collections.list(simulationWindowsHash.elements()).toArray(SimulationWindow[]::new);
	Simulation[] sims = getMathModel().getSimulations();
	Hashtable<VCSimulationIdentifier, Simulation> hash = new Hashtable<>();
    for (Simulation sim : sims) {
        SimulationInfo simInfo = sim.getSimulationInfo();
        if (simInfo != null) {
            VCSimulationIdentifier vcSimulationIdentifier = simInfo.getAuthoritativeVCSimulationIdentifier();
            hash.put(vcSimulationIdentifier, sim);
        }
    }
    for (SimulationWindow simWindow : simWindows) {
        if (hash.containsKey(simWindow.getVcSimulationIdentifier())) {
            simWindow.resetSimulation(hash.get(simWindow.getVcSimulationIdentifier()));
        } else {
            ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(getJPanel());
            ChildWindow childWindow = childWindowManager.getChildWindowFromContext(simWindow);
            if (childWindow != null) {
                childWindow.close();
            }
        }
    }
}

/**
 * Insert the method's description here.
 * Creation date: (5/27/2004 1:46:17 PM)
 * @return javax.swing.JPanel
 */
private javax.swing.JPanel getJPanel() {
	return (JPanel)getComponent();
}


/**
 * Insert the method's description here.
 * Creation date: (5/14/2004 11:08:35 AM)
 * @return cbit.vcell.mathmodel.MathModel
 */
public MathModel getMathModel() {
	return mathModel;
}

public VersionableTypeVersion getCopyFromBioModelAppVersionableTypeVersion(){
	return copyFromBioModelAppVersionableTypeVersion;
}
public void setCopyFromBioModelAppVersionableTypeVersion(VersionableTypeVersion bioModelAppVTV){
	copyFromBioModelAppVersionableTypeVersion = bioModelAppVTV;
}

/**
 * Insert the method's description here.
 * Creation date: (5/17/2004 4:56:56 PM)
 * @return cbit.vcell.document.VCDocument
 */
public VCDocument getVCDocument() {
	return getMathModel();
}

public boolean hasUnappliedChanges() {
	return mathModelEditor.hasUnappliedChanges();
}

/**
 * Insert the method's description here.
 * Creation date: (6/11/2004 7:55:48 AM)
 * @return boolean
 * @param vcSimulationIdentifier cbit.vcell.server.VCSimulationIdentifier
 */
public SimulationWindow haveSimulationWindow(VCSimulationIdentifier vcSimulationIdentifier) {
	if (simulationWindowsHash.containsKey(vcSimulationIdentifier)) {
		return (SimulationWindow)simulationWindowsHash.get(vcSimulationIdentifier);
	} else {
		return null;
	}
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 3:32:02 PM)
 * @return boolean
 */
public boolean isRecyclable() {
	return false;
}


	/**
	 * This method gets called when a bound property is changed.
	 * @param evt A PropertyChangeEvent object describing the event source 
	 *   	and the property that has changed.
	 */
public void propertyChange(java.beans.PropertyChangeEvent evt) {
//	if(evt.getSource() instanceof GeometrySpec && evt.getPropertyName().equals("sampledImage") && evt.getNewValue() != null){
//		updateGeometryRegions(false);
//	}
//	if(evt.getSource() instanceof SubVolume && evt.getPropertyName().equals("name")){
//		if(getMathModel() != null && getMathModel().getMathDescription() != null){
//			updateGeometryRegions(false);
//		}
//	}

//	if(evt.getSource() == getMathModel() && evt.getPropertyName().equals(GeometryOwner.PROPERTY_NAME_GEOMETRY)){
//		resetGeometryListeners((Geometry)evt.getOldValue(),(Geometry)evt.getNewValue());
//	}
//	
//	if (evt.getSource() == getMathModel() && evt.getPropertyName().equals("mathDescription")) {
//		resetMathDescriptionListeners((MathDescription)evt.getOldValue(),(MathDescription)evt.getNewValue());
//	}
	
	if (evt.getSource() == getMathModel() && evt.getPropertyName().equals("simulations")) {
		checkValidSimulationDataViewerFrames();
	}
}

//private void updateGeometryRegions(final boolean bChange){	
//	AsynchClientTask geomRegionsTask = new AsynchClientTask("Update Geometric regions", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
//		@Override
//			public void run(Hashtable<String, Object> hashTable) throws Exception {
//				Geometry newGeom = ((MathModel)getVCDocument()).getMathDescription().getGeometry();
//				if (newGeom.getGeometrySurfaceDescription()!=null){
//					newGeom.getGeometrySurfaceDescription().updateAll();
//				}
//			}
//	};
//	
//	ClientTaskDispatcher.dispatch(getComponent(),
//			new Hashtable<String, Object>(),
//			new AsynchClientTask[] {geomRegionsTask}, false);
//}

//private void resetGeometryListeners(Geometry oldGeometry, Geometry newGeometry){
//	if(oldGeometry != null){
//		oldGeometry.removePropertyChangeListener(this);
//		if(oldGeometry.getGeometrySpec() != null){
//			oldGeometry.getGeometrySpec().removePropertyChangeListener(this);
//			SubVolume subVolumes[] = oldGeometry.getGeometrySpec().getSubVolumes();
//			for (int i = 0;subVolumes!=null && i < subVolumes.length; i++){
//				subVolumes[i].removePropertyChangeListener(this);
//			}
//		}
//	}
//
//	if(newGeometry != null ){
//		newGeometry.removePropertyChangeListener(this);
//		newGeometry.addPropertyChangeListener(this);
//		if(newGeometry.getGeometrySpec() != null){
//			newGeometry.getGeometrySpec().removePropertyChangeListener(this);
//			newGeometry.getGeometrySpec().addPropertyChangeListener(this);
//			SubVolume subVolumes[] = newGeometry.getGeometrySpec().getSubVolumes();
//			for (int i = 0;subVolumes!=null && i < subVolumes.length; i++){
//				subVolumes[i].removePropertyChangeListener(this);
//				subVolumes[i].addPropertyChangeListener(this);
//			}
//		}
//	}
//
//}

/**
 * Insert the method's description here.
 * Creation date: (5/28/2004 3:40:45 AM)
 * @param newDocument cbit.vcell.document.VCDocument
 */
public void resetDocument(VCDocument newDocument) {
	mathModel = (MathModel)newDocument;
	setDocumentID(getMathModel());
	simulationWorkspace.setSimulationOwner((MathModel)newDocument);
	mathModelEditor.setMathModel(mathModel);

	checkValidSimulationDataViewerFrames();
	
	ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(getJPanel());
	childWindowManager.closeAllChildWindows();

	getRequestManager().updateStatusNow();
	this.resetHistory();
}

@Override
protected HistoryHost createHistoryHost() {
	return new MathModelHistoryHost();
}

/** Undo/redo for a MathModel: the model as VCML, and back into this window without closing its result windows. */
private final class MathModelHistoryHost implements HistoryHost {
	@Override
	public String describeEdit(String beforeVcml, String afterVcml) {
		return VcmlEditDescriber.MATHMODEL.describe(beforeVcml, afterVcml);
	}

	@Override
	public String captureVcml() {
		try {
			return XmlHelper.mathModelToXML(MathModelWindowManager.this.getMathModel());
		} catch (XmlParseException | RuntimeException notWritable) {
			lg.warn("undo history could not record the model", notWritable);
			return null;
		}
	}

	@Override
	public SidecarState captureSidecar() {
		MathModelWindowManager windowManager = MathModelWindowManager.this;
		Map<String, Boolean> dirtyFlags = SimulationDirtyFlags.capture(windowManager.getMathModel().getSimulations());
		return new SidecarState(dirtyFlags, windowManager.mathModelEditor.treeSelectionKeys());
	}

	@Override
	public void restore(String vcml, SidecarState sidecarState, Consumer<Boolean> whenDone) {
		MathModelWindowManager.this.dispatchHistoryRestore(vcml, restoredVcml -> {
			MathModel restoredMathModel = XmlHelper.XMLToMathModel(new XMLSource(restoredVcml));
			SimulationDirtyFlags.apply(restoredMathModel.getSimulations(), sidecarState.simulationDirtyFlags());
			return restoredMathModel;
		}, restoredDocument -> MathModelWindowManager.this.installRestoredMathModel((MathModel) restoredDocument, sidecarState), whenDone);
	}
}

// as resetDocument, but keeps the result windows (re-pointed to the restored simulations) and the history
private void installRestoredMathModel(MathModel restoredMathModel, SidecarState sidecarState) {
	this.mathModel = restoredMathModel;
	this.setDocumentID(restoredMathModel);
	this.simulationWorkspace.setSimulationOwner(restoredMathModel);
	this.mathModelEditor.showRestored(() -> {
		this.mathModelEditor.setMathModel(restoredMathModel);
		this.checkValidSimulationDataViewerFrames();
		ChildWindowManager.findChildWindowManager(this.getJPanel()).closeChildWindowsExcept(DocumentWindowManager::survivesHistoryRestore);
	}, sidecarState.treeSelectionKeys(), () -> replaced -> null); // its editor selects no parts of the model, only places in it
	this.getRequestManager().updateStatusNow();
}

//private void setMathModel(MathModel newMathModel) {	
//	resetGeometryListeners((getMathModel() != null?(getMathModel().getMathDescription() != null?getMathModel().getMathDescription().getGeometry():null):null),
//			(newMathModel != null?(newMathModel.getMathDescription() != null?newMathModel.getMathDescription().getGeometry():null):null));
//	
//	resetMathDescriptionListeners(
//		(getMathModel() != null?getMathModel().getMathDescription():null),
//		(newMathModel != null?newMathModel.getMathDescription():null));
	
//	if (getMathModel() != null) {
//		getMathModel().removePropertyChangeListener(this);
//	}
//	mathModel = newMathModel;
//	if (getMathModel() != null) {
//		getMathModel().addPropertyChangeListener(this);
//	}
//}

//private void resetMathDescriptionListeners(MathDescription oldMathDescription,MathDescription newMathDescription){
//	if(oldMathDescription != null){
//		oldMathDescription.removePropertyChangeListener(this);
//	}
//	if(newMathDescription != null){
//		newMathDescription.addPropertyChangeListener(this);
//	}
//}

///**
// * Insert the method's description here.
// * Creation date: (6/14/2004 10:55:40 PM)
// * @param newDocument cbit.vcell.document.VCDocument
// */
//private void showDataViewerPlotsFrame(final javax.swing.JInternalFrame plotFrame) {
//	dataViewerPlotsFramesVector.add(plotFrame);
//	showFrame(plotFrame);
//	plotFrame.addInternalFrameListener(new javax.swing.event.InternalFrameAdapter() {
//		public void internalFrameClosing(javax.swing.event.InternalFrameEvent e) {
//			dataViewerPlotsFramesVector.remove(plotFrame);
//		}
//	});
//}
	
///**
// * Insert the method's description here.
// * Creation date: (6/14/2004 10:55:40 PM)
// * @param newDocument cbit.vcell.document.VCDocument
// */
//public void showDataViewerPlotsFrames(javax.swing.JInternalFrame[] plotFrames) {
//	for (int i = 0; i < plotFrames.length; i++){
//		showDataViewerPlotsFrame(plotFrames[i]);
//	}
//}
	

public void simStatusChanged(SimStatusEvent simStatusEvent) {
	// ** events are only generated from server side job statuses **
	KeyValue simKey = simStatusEvent.getVCSimulationIdentifier().getSimulationKey();
	// do we have the sim?
	Simulation[] sims = getMathModel().getSimulations();
	if (sims == null) {
		// we don't have it
		return;
	}
	Simulation simulation = null;
	for (int i = 0; i < sims.length; i++){
		if (simKey.equals(sims[i].getKey()) || ((sims[i].getSimulationVersion() != null) && simKey.equals(sims[i].getSimulationVersion().getParentSimulationReference()))) {
			simulation = sims[i];
			break;
		}	
	}
	if (simulation == null) {
		// we don't have it
		return;
	}
	// we have it; get current server side status
	SimulationStatus simStatus = getRequestManager().getServerSimulationStatus(simulation.getSimulationInfo());
	// if failed, notify
	if (simStatusEvent.isNewFailureEvent()) {
		String qualifier = "";
		if (simulation.getJobCount() > 1) {
			qualifier += "One job from ";
		}
		PopupGenerator.showErrorDialog(this, qualifier + "Simulation '" + simulation.getName() + "' failed\n" + simStatus.getDetails());
	}
	// update status display
	ClientSimManager simManager = simulationWorkspace.getClientSimManager();
	simManager.updateStatusFromServer(simulation);
	// is there new data?
	if (simStatusEvent.isNewDataEvent()) {
		fireNewData(new DataEvent(this, new VCSimulationDataIdentifier(simulation.getSimulationInfo().getAuthoritativeVCSimulationIdentifier(), simStatusEvent.getJobIndex())));
	}
}

public final SimulationWorkspace getSimulationWorkspace() {
	return simulationWorkspace;
}

@Override
public void updateConnectionStatus(ConnectionStatus connStatus) {
	// nothing in the window depends on the connection since its database browser moved to the welcome window
}


@Override
public DocumentEditor getDocumentEditor() {
	return mathModelEditor; 
}

}
