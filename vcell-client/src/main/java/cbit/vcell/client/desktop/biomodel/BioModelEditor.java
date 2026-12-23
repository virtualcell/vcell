/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.client.desktop.biomodel;

import java.awt.Component;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.beans.PropertyVetoException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Hashtable;
import java.util.List;
import java.util.Objects;

import javax.swing.JComponent;
import javax.swing.ListSelectionModel;

import cbit.vcell.mapping.*;
import cbit.vcell.mapping.gui.*;
import org.vcell.model.rbm.MolecularType;
import org.vcell.model.rbm.SpeciesPattern;
import org.vcell.pathway.BioPaxObject;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.gui.DialogUtils;
import org.vcell.util.gui.DialogUtils.TableListResult;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.meta.MiriamManager.MiriamResource;
import cbit.vcell.biomodel.meta.VCMetaData;
import cbit.vcell.client.BioModelWindowManager;
import cbit.vcell.client.ClientTaskManager;
import cbit.vcell.client.PopupGenerator;
import cbit.vcell.client.UserMessage;
import cbit.vcell.client.constants.ApplicationActionCommand;
import cbit.vcell.client.constants.GuiConstants;
import cbit.vcell.client.ChildWindowManager;
import cbit.vcell.client.ChildWindowManager.ChildWindow;
import cbit.vcell.client.desktop.biomodel.BioModelEditorPathwayCommonsPanel.PathwayData;
import cbit.vcell.client.desktop.biomodel.DocumentEditorTreeModel.DocumentEditorTreeFolderClass;
import cbit.vcell.client.desktop.biomodel.DocumentEditorTreeModel.DocumentEditorTreeFolderNode;
import cbit.vcell.client.desktop.biomodel.SelectionManager.ActiveView;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.data.DataSymbol;
import cbit.vcell.desktop.BioModelNode;
import cbit.vcell.desktop.OpenBioModelDatabaseInfoPanel;
import cbit.vcell.geometry.CSGObject;
import cbit.vcell.geometry.gui.CSGObjectPropertiesPanel;
import cbit.vcell.mapping.SimulationContext.Application;
import cbit.vcell.mapping.SimulationContext.MathMappingCallback;
import cbit.vcell.mapping.SimulationContext.NetworkGenerationRequirements;
import cbit.vcell.mapping.spatial.SpatialObject;
import cbit.vcell.mapping.spatial.processes.SpatialProcess;
import cbit.vcell.model.Model;
import cbit.vcell.model.Parameter;
import cbit.vcell.model.Product;
import cbit.vcell.model.RbmObservable;
import cbit.vcell.model.Reactant;
import cbit.vcell.model.ReactionRule;
import cbit.vcell.model.ReactionStep;
import cbit.vcell.model.RuleParticipantSignature;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.model.Structure;
import cbit.vcell.model.common.VCellErrorMessages;
import cbit.vcell.model.gui.KineticsTypeTemplatePanel;
import cbit.vcell.modelopt.ParameterEstimationTask;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationOwner;
import cbit.vcell.solver.ode.gui.SimulationSummaryPanel;
import cbit.vcell.units.UnitSystemProvider;
import cbit.vcell.units.VCUnitSystem;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
/**
 * Insert the type's description here.
 * Creation date: (5/3/2004 2:55:18 PM)
 * @author: Ion Moraru
 */
@SuppressWarnings("serial")
public class BioModelEditor extends DocumentEditor {
	private BioModelWindowManager bioModelWindowManager = null;
	private BioModel bioModel = null;
	
	private BioModelEditorModelPanel bioModelEditorModelPanel = null;
	private BioModelEditorTreeCellRenderer bioModelEditorTreeCellRenderer = null;
	private BioModelEditorTreeModel bioModelEditorTreeModel = null;
	private BioModelPropertiesPanel bioModelPropertiesPanel = null;	
	private BioModelEditorAnnotationPanel bioModelEditorAnnotationPanel = null;
	static final String NETWORK_GENERATION_TAB_TITLE = "Network Generation Status";
	static final String PATHWAY_PREVIEW_TAB_TITLE = "Pathway Preview";
	private final OpenBioModelDatabaseInfoPanel openBioModelDatabaseInfoPanel = new OpenBioModelDatabaseInfoPanel(); // the open model's own Database File Info, shown when its root is selected
	private BioModelEditorApplicationsPanel bioModelEditorApplicationsPanel = null;
	private final NewApplicationPanel newApplicationPanel = new NewApplicationPanel(); // the navigator's New Application row
	
	private BioModelEditorPathwayPanel bioModelEditorPathwayPanel = null;
//	private BioModelEditorSabioPanel bioModelEditorSabioPanel;
	private BioModelEditorPathwayDiagramPanel bioModelEditorPathwayDiagramPanel = null;
	
	private ReactionRulePropertiesPanel reactionRulePropertiesPanel = null;
	private ReactionPropertiesPanel reactionStepPropertiesPanel = null;
	private SpeciesPropertiesPanel speciesPropertiesPanel = null;
	private MolecularTypePropertiesPanel molecularTypePropertiesPanel = null;
	private ObservablePropertiesPanel observablePropertiesPanel = null;
	private ReactionRuleParticipantSignaturePropertiesPanel reactionRuleParticipantSignaturePropertiesPanel = null;
	
	private AnnotationsPanel annotationsPanel = null;
	
	private StructurePropertiesPanel structurePropertiesPanel = null;
	private ParameterPropertiesPanel parameterPropertiesPanel = null;
	private ReactionParticipantPropertiesPanel reactionParticipantPropertiesPanel = null;
	private ApplicationPropertiesPanel applicationPropertiesPanel = null;
	private SpeciesContextSpecPanel speciesContextSpecPanel = null;
	private MolecularStructuresPropertiesPanel molecularStructuresPropertiesPanel = null;
	private KineticsTypeTemplatePanel kineticsTypeTemplatePanel = null;
	private ReactionRuleSpecPropertiesPanel reactionRuleSpecPropertiesPanel = null;
	private SimulationSummaryPanel simulationSummaryPanel = null;
	private SimulationConsolePanel simulationConsolePanel = null;
	
	private EventPanel eventPanel = null;
	private SpatialObjectPropertyPanel spatialObjectPropertyPanel = null;
	private SpatialProcessPropertyPanel spatialProcessPropertyPanel = null;
	private DataSymbolsSpecPanel dataSymbolsSpecPanel = null;
	private BioModelEditorApplicationPanel bioModelEditorApplicationPanel = null;
	private ApplicationsPropertiesPanel applicationsPropertiesPanel;
	private BioModelParametersPanel bioModelParametersPanel;
//	private DataSymbolsPanel dataSymbolsPanel = null;
	private BioPaxObjectPropertiesPanel bioPaxObjectPropertiesPanel = null;
	private PathwayToolsPanel pathwayToolsPanel = null; // the Pathway Tools window's content
	private static final String PATHWAY_TOOLS_WINDOW = "PathwayToolsWindow"; // its window, among the model window's children
	private ParameterEstimationTaskPropertiesPanel parameterEstimationTaskPropertiesPanel = null;
	
	private CSGObjectPropertiesPanel csgObjectPropertiesPanel;
	
	/**
 * BioModelEditor constructor comment.
 */
	public BioModelEditor() {
		super();
		initialize();
	}

	// the panel shown says which of its tabs is open: choosing a tree node alone doesn't say
	@Override
	protected String helpPage() {
		Component top = this.rightSplitPane.getTopComponent();
		String page = null;
		if (top == this.bioModelEditorModelPanel) page = this.bioModelEditorModelPanel.helpPage();
		if (top == this.bioModelEditorApplicationPanel) page = this.bioModelEditorApplicationPanel.helpPage();
		return page != null ? page : super.helpPage();
	}

	public void specialLayout(){
		bioModelEditorModelPanel.specialLayout();
		bioModelEditorTreeModel.selectSimulationNode();
	}

@Override
protected void popupMenuActionPerformed(DocumentEditorPopupMenuAction action, String actionCommand) {	
	Model model = bioModel.getModel();
	final SimulationContext selectedSimulationContext = getSelectedSimulationContext();
	switch (action) {
	case add_new: 
		try {
			Object obj = documentEditorTree.getLastSelectedPathComponent();
			if (obj == null || !(obj instanceof BioModelNode)) {
				return;
			}
			BioModelNode selectedNode = (BioModelNode) obj;
			Object userObject = selectedNode.getUserObject();
			if (userObject instanceof DocumentEditorTreeFolderNode) {
				DocumentEditorTreeFolderClass folderClass = ((DocumentEditorTreeFolderNode) userObject).getFolderClass();
				Object newObject = null;
				switch (folderClass) {
				case REACTIONS_NODE:
					// TODO: should add a Add New Rule menu item
					newObject = model.createSimpleReaction(model.getStructure(0));
					break;
				case STRUCTURES_NODE:
					newObject = model.createFeature();
					break;
				case SPECIES_NODE:
					newObject = model.createSpeciesContext(model.getStructure(0));
					break;
				case MOLECULAR_TYPES_NODE:
					MolecularType mt = model.getRbmModelContainer().createMolecularType();
					model.getRbmModelContainer().addMolecularType(mt, true);
					newObject = mt;
					break;
				case OBSERVABLES_NODE:
					if(bioModel.getModel().getRbmModelContainer().getMolecularTypeList().isEmpty()) {
						PopupGenerator.showInfoDialog(this, VCellErrorMessages.MustBeRuleBased);
						return;
					}
					RbmObservable o = model.getRbmModelContainer().createObservable(RbmObservable.ObservableType.Molecules);
					model.getRbmModelContainer().addObservable(o);
					SpeciesPattern sp = new SpeciesPattern();
					o.addSpeciesPattern(sp);
					newObject = o;
					break;
				case SIMULATIONS_NODE:
					if (selectedSimulationContext != null) {
						AsynchClientTask task1 = new AsynchClientTask("new simulation", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
							
							@Override
							public void run(Hashtable<String, Object> hashTable) throws Exception {
								MathMappingCallback callback = new MathMappingCallbackTaskAdapter(getClientTaskStatusSupport());
								selectedSimulationContext.refreshMathDescription(callback,NetworkGenerationRequirements.AllowTruncatedStandardTimeout);
							}
						};
						AsynchClientTask task2 = new AsynchClientTask("new simulation", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
							
							@Override
							public void run(Hashtable<String, Object> hashTable) throws Exception {
								MathMappingCallback callback = new MathMappingCallbackTaskAdapter(getClientTaskStatusSupport());
								Object newsim = selectedSimulationContext.addNewSimulation(SimulationOwner.DEFAULT_SIM_NAME_PREFIX,callback,NetworkGenerationRequirements.AllowTruncatedStandardTimeout);
								selectionManager.setSelectedObjects(new Object[]{newsim});
							}
						};
						ClientTaskDispatcher.dispatch(this, new Hashtable<String, Object>(), new AsynchClientTask[] {task1, task2});
					}
					break;
				default:
					break;
				}
				if (newObject != null) {
					selectionManager.setSelectedObjects(new Object[]{newObject});
				}
			}
		} catch (Exception ex) {
			DialogUtils.showErrorDialog(this, ex.getMessage());
		}
		break;
	case add_new_app_deterministic:
		newApplication(Application.NETWORK_DETERMINISTIC);
		break;
	case add_new_app_stochastic:
		newApplication(Application.NETWORK_STOCHASTIC);
		break;
	case add_new_app_rulebased: {
//		if(model.getStructures().length > 1) {
//			DialogUtils.showErrorDialog(this, VCellErrorMessages.NFSimAppNotAllowedForMultipleStructures);
//			return;
//		}
		newApplication(Application.RULE_BASED_STOCHASTIC);
		break;
	}
	case add_new_app_springsalad: {
		newApplication(Application.SPRINGSALAD);
		break;
	}
	case copyName:
		String name = bioModel.getName();
		StringSelection data = new StringSelection(name);
		Clipboard c = Toolkit.getDefaultToolkit().getSystemClipboard();
		c.setContents(data, data);
		break;
	case copy_app:
		ApplicationActionCommand acc = ApplicationActionCommand.lookup(actionCommand);
		switch (acc.actionType()) {
		case COPY_AS_IS:
			copyApplication();
			break;
		case COPY_CHANGE:
			boolean bothSpatial = acc.isSourceSpatial() && acc.isDestSpatial();
//			if(acc.getAppType().equals(SimulationContext.Application.RULE_BASED_STOCHASTIC) && model.getStructures().length > 1) {
//				DialogUtils.showErrorDialog(this, VCellErrorMessages.NFSimAppNotAllowedForMultipleStructures);
//				return;
//			}
			copyApplication(bothSpatial,acc.getAppType());
			break;
		case CREATE:
			//not used in this menu
			throw new UnsupportedOperationException();
		}
		break;
	case app_new_biomodel:
		if(actionCommand.equals(GuiConstants.MENU_TEXT_APP_NEWBIOMODEL)){
			createNewBiomodelFromApp();
		}
		break;
	case delete:
		try {
			if (selectedSimulationContext != null) {
				String confirm = PopupGenerator.showOKCancelWarningDialog(this, "Deleting application", "You are going to delete the Application '" + selectedSimulationContext.getName() + "'. Continue?");
				if (confirm.equals(UserMessage.OPTION_CANCEL)) {
					return;
				}
				deleteSimulationcontexts(new SimulationContext[] {selectedSimulationContext});
			}
		} catch (Exception ex) {
			DialogUtils.showErrorDialog(this, ex.getMessage());
		}
		break;
	case deleteChoose:
		try {
			SimulationContext[] allSimContexts =
				Arrays.copyOf(getBioModelWindowManager().getVCDocument().getSimulationContexts(), getBioModelWindowManager().getVCDocument().getSimulationContexts().length);
			Arrays.sort(allSimContexts, new Comparator<SimulationContext>() {
				@Override
				public int compare(SimulationContext o1, SimulationContext o2) {
					return o1.getName().compareToIgnoreCase(o2.getName());
				}
			});
			String[][] rowDataOrig = new String[allSimContexts.length][2];
			for (int i = 0; i < allSimContexts.length; i++) {
				rowDataOrig[i][0] = allSimContexts[i].getName();
				rowDataOrig[i][1] = allSimContexts[i].getSimulations().length+"";
			}
			final String DELETE = "Delete";
			final String CANCEL = "Cancel";
			TableListResult result =
				DialogUtils.showComponentOptionsTableList(this, "Select Applications (and associated Simulations) to delete.",
				new String[] {"Application","# of Sims"}, rowDataOrig,ListSelectionModel.MULTIPLE_INTERVAL_SELECTION, null, new String[] {DELETE,CANCEL}, CANCEL, null);
			if(result != null && result.selectedOption != null && result.selectedOption.equals(DELETE) && result.selectedTableRows != null && result.selectedTableRows.length > 0){
				ArrayList<SimulationContext> deleteTheseSimcontexts = new ArrayList<SimulationContext>();
				for (int i = 0; i < result.selectedTableRows.length; i++) {
					deleteTheseSimcontexts.add(allSimContexts[result.selectedTableRows[i]]);
				}
				deleteSimulationcontexts(deleteTheseSimcontexts.toArray(new SimulationContext[0]));					
			}
		} catch (Exception ex) {
			DialogUtils.showErrorDialog(this, ex.getMessage());
		}
		break;
	default:
		break;
	}
}

/**
 * add new Application to BioModel
 * @param appType type to add (non-null)
 */
private void newApplication(SimulationContext.Application appType) {
	Objects.requireNonNull(appType);
	ActiveView startingView = this.selectionManager.getActiveView();
	boolean fromNewApplicationRow = null != startingView
			&& DocumentEditorTreeFolderClass.NEW_APPLICATION_NODE == startingView.getDocumentEditorTreeFolderClass();
	AsynchClientTask task = new AsynchClientTask("show application", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
		
		@Override
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			SimulationContext newSimulationContext = (SimulationContext)hashTable.get("newSimulationContext");
			if (fromNewApplicationRow) {
				// its form doesn't list applications: open the new one, as the form's Create Application does
				BioModelEditor.this.selectionManager.setActiveView(new ActiveView(newSimulationContext, null, null));
				return;
			}
			selectionManager.setSelectedObjects(new Object[]{newSimulationContext});
		}
	};
	AsynchClientTask[] newApplicationTasks = ClientTaskManager.newApplication(this,bioModel, appType);
	AsynchClientTask[] tasks = new AsynchClientTask[newApplicationTasks.length + 1];
	System.arraycopy(newApplicationTasks, 0, tasks, 0, newApplicationTasks.length);
	tasks[newApplicationTasks.length] = task;
	ClientTaskDispatcher.dispatch(this, new Hashtable<String, Object>(), tasks);	
}
private void deleteSimulationcontexts(SimulationContext[] deleteTheseSimcontexts) throws PropertyVetoException{
	for (int i = 0; i < deleteTheseSimcontexts.length; i++) {
		Simulation[] simulations = deleteTheseSimcontexts[i].getSimulations();
		if(simulations != null && simulations.length != 0){
			for (Simulation simulation : simulations) {
				bioModel.removeSimulation(simulation);
			}
		}
		bioModel.removeSimulationContext(deleteTheseSimcontexts[i]);
	}
}
private void copyApplication() {
	SimulationContext simulationContext = getSelectedSimulationContext();
	if (simulationContext == null) {
		PopupGenerator.showErrorDialog(this, "Please select an application.");
		return;
	}
	copyApplication(simulationContext.getGeometry().getDimension() > 0, simulationContext.getApplicationType());
}

private void createNewBiomodelFromApp(){
	SimulationContext simulationContext = getSelectedSimulationContext();
	if (simulationContext == null) {
		PopupGenerator.showErrorDialog(this, "Please select an application.");
		return;
	}
	//getBioModelWindowManager().getRequestManager().getDocumentManager().getSessionManager().getUserMetaDbServer().getBioModelXML(key);
	//getBioModelWindowManager().getRequestManager().exportDocument(manager);
//	bioModel.getVCMetaData().cleanupMetadata();
	try {
		String newBMXML = XmlHelper.bioModelToXML(bioModel);
		BioModel newBioModel = XmlHelper.XMLToBioModel(new XMLSource(newBMXML));
		User user = getBioModelWindowManager().getUser();
		if (newBioModel.getVersion() != null && user != null && !newBioModel.getVersion().getOwner().compareEqual(user)){
			throw new UnsupportedOperationException("Operation not implemented for BioModels owned by others. Please save BioModel first.");
		}
		newBioModel.clearVersion();
		SimulationContext[] newBMSimcontexts = newBioModel.getSimulationContexts();
		for (int i = 0; i < newBMSimcontexts.length; i++) {
			if(!newBMSimcontexts[i].getName().equals(simulationContext.getName())){
				//Remove sims before removing simcontext
				Simulation[] newBMSims = newBMSimcontexts[i].getSimulations();
				for (int j = 0; j < newBMSims.length; j++) {
					newBMSimcontexts[i].removeSimulation(newBMSims[j]);
				}
				newBioModel.removeSimulationContext(newBMSimcontexts[i]);
			}
		}
		VCDocument.DocumentCreationInfo newBMDocCreateInfo = new VCDocument.DocumentCreationInfo(VCDocumentType.BIOMODEL_DOC,VCDocument.BIO_OPTION_DEFAULT);
		newBMDocCreateInfo.setPreCreatedDocument(newBioModel);
		AsynchClientTask[] newBMTasks = getBioModelWindowManager().newDocument(newBMDocCreateInfo);
		ClientTaskDispatcher.dispatch(this, new Hashtable<String, Object>(), newBMTasks);
	} catch (Exception e) {
		e.printStackTrace();
		PopupGenerator.showErrorDialog(this, "Error creating new BioModel from Application '"+simulationContext.getName()+"'\n"+e.getMessage());
	}
}
private void copyApplication(final boolean bSpatial, final SimulationContext.Application appType) {		
	final SimulationContext simulationContext = getSelectedSimulationContext();
	if (simulationContext == null) {
		PopupGenerator.showErrorDialog(this, "Please select an application.");
		return;
	}
	AsynchClientTask[] copyTasks = ClientTaskManager.copyApplication(this, bioModel, simulationContext, bSpatial, appType);
	AsynchClientTask[] allTasks = new AsynchClientTask[copyTasks.length + 1];
	System.arraycopy(copyTasks, 0, allTasks, 0, copyTasks.length);
	allTasks[allTasks.length - 1] = new AsynchClientTask("showing", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {			
		@Override
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			SimulationContext newSimulationContext = (SimulationContext)hashTable.get("newSimulationContext");
			selectionManager.setActiveView(new ActiveView(newSimulationContext, null, null));
		}
	};
	ClientTaskDispatcher.dispatch(this, new Hashtable<String, Object>(), allTasks,  false);
}

private BioModelEditorPathwayDiagramPanel getBioModelEditorPathwayDiagramPanel() {
	if (bioModelEditorPathwayDiagramPanel == null) {
		bioModelEditorPathwayDiagramPanel = new BioModelEditorPathwayDiagramPanel();		
	}
	return bioModelEditorPathwayDiagramPanel;
}

/**
 * Shows the Pathway Tools window, a child of this model's window: the pathway's diagram, objects, BioPAX views and
 * Lookup, with what's chosen in them beneath. It's made the first time and brought forward after that.
 */
public void showPathwayTools() {
	ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(this);
	if (childWindowManager == null) return;
	ChildWindow window = childWindowManager.getChildWindowFromContext(PATHWAY_TOOLS_WINDOW);
	if (window == null) {
		if (pathwayToolsPanel == null) {
			pathwayToolsPanel = new PathwayToolsPanel(getBioModelEditorPathwayDiagramPanel(), bioPaxObjectPropertiesPanel, getBioModelEditorPathwayPanel());
			pathwayToolsPanel.setSelectionManager(selectionManager);
		}
		getBioModelEditorPathwayDiagramPanel().setBioModel(bioModel);
		// help: PathwayToolsPanel says the page about its open tab
		window = childWindowManager.addChildWindow(pathwayToolsPanel, PATHWAY_TOOLS_WINDOW, "Pathway Tools", true);
		window.setSize(1000, 760);
		window.setIsCenteredOnParent();
	}
	window.show();
}

// the run queue, given each saved simulation's last server run: read in the background (a server round trip each),
// whenever the model or its window manager is set, so runs from before this window opened are listed too
private void seedRunQueue() {
	if (bioModel == null || bioModelWindowManager == null) return;
	final cbit.vcell.client.SimulationRunQueue queue = bioModelWindowManager.getSimulationRunQueue();
	final cbit.vcell.client.RequestManager requestManager = bioModelWindowManager.getRequestManager();
	final Simulation[] simulations = bioModel.getSimulations();
	queue.forgetServerRuns();
	Thread seeding = new Thread(() -> {
		for (Simulation simulation : simulations) {
			if (simulation.getSimulationInfo() == null) continue; // never saved: never ran on the server
			cbit.vcell.server.SimulationStatus status = requestManager.getServerSimulationStatus(simulation.getSimulationInfo());
			queue.serverStatus(simulation, status);
		}
	}, "Run queue: reading server runs");
	seeding.setDaemon(true);
	seeding.start();
}

private BioModelEditorPathwayPanel getBioModelEditorPathwayPanel() {
	if (bioModelEditorPathwayPanel == null) {
		bioModelEditorPathwayPanel = new BioModelEditorPathwayPanel();		
	}
	return bioModelEditorPathwayPanel;
}

/**
 * Called whenever the part throws an exception.
 * @param exception java.lang.Throwable
 */
private void handleException(java.lang.Throwable exception) {

	/* Uncomment the following lines to print uncaught exceptions to stdout */
	System.out.println("--------- UNCAUGHT EXCEPTION ---------");
	exception.printStackTrace(System.out);
}

private DataSymbolsSpecPanel getDataSymbolsSpecPanel() {
	if (dataSymbolsSpecPanel == null) {
		try {
			dataSymbolsSpecPanel = new DataSymbolsSpecPanel();
			dataSymbolsSpecPanel.setName("DataSymbolsSpecPanel");
		} catch (java.lang.Throwable ivjExc) {
			handleException(ivjExc);
		}
	}
	return dataSymbolsSpecPanel;
}

private EventPanel getEventPanel() {
	if (eventPanel == null) {
		eventPanel = new EventPanel();
		eventPanel.setName("EventPanel");
	}
	return eventPanel;
}

private SpatialObjectPropertyPanel getSpatialObjectPropertyPanel() {
	if (spatialObjectPropertyPanel == null) {
		spatialObjectPropertyPanel = new SpatialObjectPropertyPanel();
		spatialObjectPropertyPanel.setName("SpatialObjectPanel");
	}
	return spatialObjectPropertyPanel;
}
private SpatialProcessPropertyPanel getSpatialProcessPropertyPanel() {
	if (spatialProcessPropertyPanel == null) {
		spatialProcessPropertyPanel = new SpatialProcessPropertyPanel();
		spatialProcessPropertyPanel.setName("SpatialProcessPanel");
	}
	return spatialProcessPropertyPanel;
}
private SimulationSummaryPanel getSimulationSummaryPanel() {
	if (simulationSummaryPanel == null) {
		try {
			simulationSummaryPanel = new SimulationSummaryPanel();
			simulationSummaryPanel.setName("SimulationSummaryPanel1");
		} catch (java.lang.Throwable ivjExc) {
			handleException(ivjExc);
		}
	}
	return simulationSummaryPanel;
}
public SimulationConsolePanel getSimulationConsolePanel() {
	if (simulationConsolePanel == null) {
		try {
			simulationConsolePanel = new SimulationConsolePanel();
			simulationConsolePanel.setName("SimulationConsolePanel");
		} catch (java.lang.Throwable ivjExc) {
			handleException(ivjExc);
		}
	}
	return simulationConsolePanel;
}
private ApplicationPropertiesPanel getApplicationPropertiesPanel() {
	if (applicationPropertiesPanel == null) {
		applicationPropertiesPanel = new ApplicationPropertiesPanel();
	}
	return applicationPropertiesPanel;
}
private ReactionParticipantPropertiesPanel getReactionParticipantPropertiesPanel() {
	if (reactionParticipantPropertiesPanel == null) {
		reactionParticipantPropertiesPanel = new ReactionParticipantPropertiesPanel();
	}
	return reactionParticipantPropertiesPanel;
}
private ReactionPropertiesPanel getReactionPropertiesPanel() {
	if (reactionStepPropertiesPanel == null) {
		reactionStepPropertiesPanel = new ReactionPropertiesPanel();
	}
	return reactionStepPropertiesPanel;
}
private ReactionRulePropertiesPanel getReactionRulePropertiesPanel() {
	if (reactionRulePropertiesPanel == null) {
		reactionRulePropertiesPanel = new ReactionRulePropertiesPanel();
	}
	return reactionRulePropertiesPanel;
}
private KineticsTypeTemplatePanel getKineticsTypeTemplatePanel() {
	if (kineticsTypeTemplatePanel == null) {
		try {
			kineticsTypeTemplatePanel = new KineticsTypeTemplatePanel(false);
			kineticsTypeTemplatePanel.setName("SimpleReactionPanel");
		} catch (java.lang.Throwable ivjExc) {
			handleException(ivjExc);
		}
	}
	return kineticsTypeTemplatePanel;
}
private ReactionRuleSpecPropertiesPanel getReactionRuleSpecPropertiesPanel() {
	if(reactionRuleSpecPropertiesPanel == null) {
		try {
			reactionRuleSpecPropertiesPanel = new ReactionRuleSpecPropertiesPanel();
			reactionRuleSpecPropertiesPanel.setName("ReactionRuleSpecPropertiesPanel");
		} catch (java.lang.Throwable ivjExc) {
			handleException(ivjExc);
		}
	}
	return reactionRuleSpecPropertiesPanel;
}
private SpeciesPropertiesPanel getSpeciesPropertiesPanel() {
	if (speciesPropertiesPanel == null) {
		speciesPropertiesPanel = new SpeciesPropertiesPanel();
	}
	return speciesPropertiesPanel;
}
private AnnotationsPanel getAnnotationsPanel() {
	if (annotationsPanel == null) {
		annotationsPanel = new AnnotationsPanel();
	}
	return annotationsPanel;
}
private ReactionRuleParticipantSignaturePropertiesPanel getReactionRuleParticipantSignaturePropertiesPanel() {
	if (reactionRuleParticipantSignaturePropertiesPanel == null) {
		reactionRuleParticipantSignaturePropertiesPanel = new ReactionRuleParticipantSignaturePropertiesPanel();
	}
	return reactionRuleParticipantSignaturePropertiesPanel;
}
private MolecularTypePropertiesPanel getMolecularTypePropertiesPanel() {
	if (molecularTypePropertiesPanel == null) {
		molecularTypePropertiesPanel = new MolecularTypePropertiesPanel();
	}
	return molecularTypePropertiesPanel;
}
private ObservablePropertiesPanel getObservablePropertiesPanel() {
	if (observablePropertiesPanel == null) {
		observablePropertiesPanel = new ObservablePropertiesPanel();
	}
	return observablePropertiesPanel;
}

private StructurePropertiesPanel getStructurePropertiesPanel() {
	if (structurePropertiesPanel == null) {
		structurePropertiesPanel = new StructurePropertiesPanel();
	}
	return structurePropertiesPanel;
}
private ParameterPropertiesPanel getParameterPropertiesPanel() {
	if (parameterPropertiesPanel == null) {
		parameterPropertiesPanel = new ParameterPropertiesPanel(new UnitSystemProvider() {
			public VCUnitSystem getUnitSystem() {
				return bioModel.getModel().getUnitSystem();
			}
		});
	}
	return parameterPropertiesPanel;
}
private ApplicationsPropertiesPanel getApplicationsPropertiesPanel() {
	if (applicationsPropertiesPanel == null) {
		applicationsPropertiesPanel = new ApplicationsPropertiesPanel();
	}
	return applicationsPropertiesPanel;
}

private SpeciesContextSpecPanel getSpeciesContextSpecPanel() {
	if (speciesContextSpecPanel == null) {
		try {
			speciesContextSpecPanel = new SpeciesContextSpecPanel();
			speciesContextSpecPanel.setName("SpeciesContextSpecPanel");
			// user code begin {1}
			// user code end
		} catch (java.lang.Throwable ivjExc) {
			// user code begin {2}
			// user code end
			handleException(ivjExc);
		}
	}
	return speciesContextSpecPanel;
}
	private MolecularStructuresPropertiesPanel getMolecularStructuresPropertiesPanel() {
		if (molecularStructuresPropertiesPanel == null) {
			try {
				molecularStructuresPropertiesPanel = new MolecularStructuresPropertiesPanel();
				molecularStructuresPropertiesPanel.setName("MolecularStructuresPropertiesPanel");
			} catch (java.lang.Throwable ivjExc) {
				handleException(ivjExc);
			}
		}
		return molecularStructuresPropertiesPanel;
	}

private void initialize() {
	try {
		bioModelPropertiesPanel = new BioModelPropertiesPanel();
		bioModelEditorAnnotationPanel = new BioModelEditorAnnotationPanel();
		bioModelEditorModelPanel = new BioModelEditorModelPanel();
		bioModelEditorModelPanel.setMinimumSize(new java.awt.Dimension(198, 148));
		
		rightSplitPane.setTopComponent(bioModelEditorModelPanel);
		
		bioModelEditorTreeModel = new BioModelEditorTreeModel(documentEditorTree);
		bioModelEditorTreeCellRenderer = new BioModelEditorTreeCellRenderer();
		documentEditorTree.setModel(bioModelEditorTreeModel);
		documentEditorTree.addTreeExpansionListener(bioModelEditorTreeModel);
		documentEditorTree.setCellRenderer(bioModelEditorTreeCellRenderer);
		
		bioModelParametersPanel = new BioModelParametersPanel();
		bioModelParametersPanel.setSelectionManager(selectionManager);
		bioModelParametersPanel.setIssueManager(issueManager);
		
		bioModelEditorApplicationPanel = new BioModelEditorApplicationPanel();
		bioModelEditorApplicationPanel.setSelectionManager(selectionManager);
		bioModelEditorApplicationPanel.setIssueManager(issueManager);
				
//		dataSymbolsPanel = new DataSymbolsPanel();
//		dataSymbolsPanel.setSelectionManager(selectionManager);
		
		bioPaxObjectPropertiesPanel = new BioPaxObjectPropertiesPanel();
		bioPaxObjectPropertiesPanel.setSelectionManager(selectionManager);
		
		parameterEstimationTaskPropertiesPanel = new ParameterEstimationTaskPropertiesPanel();
		parameterEstimationTaskPropertiesPanel.setSelectionManager(selectionManager);
		
		bioModelEditorAnnotationPanel.setSelectionManager(selectionManager);
		bioModelEditorTreeModel.setSelectionManager(selectionManager);		
		bioModelEditorModelPanel.setSelectionManager(selectionManager);
		bioModelEditorModelPanel.setIssueManager(issueManager);
		getBioModelEditorApplicationsPanel().setSelectionManager(selectionManager);
		this.newApplicationPanel.setSelectionManager(selectionManager);
		this.newApplicationPanel.setDatabaseGeometryChooser(this::chooseDatabaseGeometry);
		this.newApplicationPanel.setUserSupplier(() -> null == this.bioModelWindowManager ? null : this.bioModelWindowManager.getUser());
		this.newApplicationPanel.setSaveAs(() -> {
			if (null != this.bioModelWindowManager) this.bioModelWindowManager.saveDocumentAsNew();
		});
		getReactionRulePropertiesPanel().setSelectionManager(selectionManager);
		getReactionPropertiesPanel().setSelectionManager(selectionManager);
		getSpeciesContextSpecPanel().setSelectionManager(selectionManager);
		getMolecularStructuresPropertiesPanel().setSelectionManager(selectionManager);
		getReactionRuleSpecPropertiesPanel().setSelectionManager(selectionManager);
		getSpatialObjectPropertyPanel().setSelectionManager(selectionManager);
		getSpatialProcessPropertyPanel().setSelectionManager(selectionManager);
		getKineticsTypeTemplatePanel().setSelectionManager(selectionManager);
		getSimulationSummaryPanel().setSelectionManager(selectionManager);
		getEventPanel().setSelectionManager(selectionManager);
		getDataSymbolsSpecPanel().setSelectionManager(selectionManager);
		getBioModelEditorPathwayPanel().setSelectionManager(selectionManager);
		getBioModelEditorPathwayDiagramPanel().setSelectionManager(selectionManager);
		// the pathway's views are in their own window (Tools > Pathway Tools); asking for one, from a link or a summary, opens it
		selectionManager.addPropertyChangeListener(evt -> {
			if (!evt.getPropertyName().startsWith(SelectionManager.PROPERTY_NAME_ACTIVE_VIEW)) return;
			ActiveView activeView = selectionManager.getActiveView();
			if (activeView != null && activeView.getSimulationContext() == null && PathwayToolsPanel.isPathwayView(activeView.getDocumentEditorTreeFolderClass())) {
				showPathwayTools();
			}
		});
//		bioModelEditorSabioPanel.setSelectionManager(selectionManager);
		getApplicationPropertiesPanel().setSelectionManager(selectionManager);
		getStructurePropertiesPanel().setSelectionManager(selectionManager);
		getSpeciesPropertiesPanel().setSelectionManager(selectionManager);
		getReactionRuleParticipantSignaturePropertiesPanel().setSelectionManager(selectionManager);
		getMolecularTypePropertiesPanel().setSelectionManager(selectionManager);
		getObservablePropertiesPanel().setSelectionManager(selectionManager);
		getParameterPropertiesPanel().setSelectionManager(selectionManager);
		getReactionParticipantPropertiesPanel().setSelectionManager(selectionManager);
		
		getAnnotationsPanel().setSelectionManager(selectionManager);
		
		// any other panels above which may display shapes (large / small) may need to have their issue manager set here
		getSpeciesPropertiesPanel().setIssueManager(issueManager);
		getReactionRuleParticipantSignaturePropertiesPanel().setIssueManager(issueManager);
		getMolecularTypePropertiesPanel().setIssueManager(issueManager);
		getObservablePropertiesPanel().setIssueManager(issueManager);
		getReactionRulePropertiesPanel().setIssueManager(issueManager);
		
		csgObjectPropertiesPanel = new CSGObjectPropertiesPanel();
		csgObjectPropertiesPanel.setSelectionManager(selectionManager);
		csgObjectPropertiesPanel.setIssueManager(issueManager);
	} catch (java.lang.Throwable ivjExc) {
		handleException(ivjExc);
	}
}

@Override
protected void setRightBottomPanelOnSelection(Object[] selections) {
	if (selections == null) {
		return;
	}
	// TODO: here
	JComponent bottomComponent = rightBottomEmptyPanel;
	JComponent annotationComponent = rightBottomEmptyAnnotationsPanel;
	int destComponentIndex = DocumentEditorTabID.object_properties.ordinal();	// properties panel
	int annComponentIndex = DocumentEditorTabID.annotations.ordinal();			// annotations panel
	boolean bShowPathway = false;
	if (selections.length == 1 && (selections[0] instanceof BioPaxObject || selections[0] instanceof PathwayData)) {
		return; // shown beneath the pathway's tabs, in the Pathway Tools window: this window keeps what it shows
	}
	if (selections.length == 1) {
		annotationComponent = getAnnotationsPanel();
		Object singleSelection = selections[0];
		if (singleSelection instanceof ReactionStep) {
			bottomComponent = getReactionPropertiesPanel();
		} else if (singleSelection instanceof ReactionRule) {
			bottomComponent = getReactionRulePropertiesPanel();
		} else if (singleSelection instanceof SpeciesContext) {
			bottomComponent = getSpeciesPropertiesPanel();
		} else if (singleSelection instanceof MolecularType) {
			bottomComponent = getMolecularTypePropertiesPanel();
		} else if (singleSelection instanceof RbmObservable) {
			bottomComponent = getObservablePropertiesPanel();
		} else if (singleSelection instanceof Structure) {
			bottomComponent = getStructurePropertiesPanel();
			getStructurePropertiesPanel().setModel(bioModel.getModel());
		} else if (singleSelection instanceof Parameter) {
			bottomComponent = getParameterPropertiesPanel();
		} else if (singleSelection instanceof SimulationContext) {
			bottomComponent = getApplicationPropertiesPanel();
		} else if (singleSelection instanceof ParameterEstimationTask) {
			bottomComponent = parameterEstimationTaskPropertiesPanel;
		} else if (singleSelection instanceof Product || singleSelection instanceof Reactant) {
			bottomComponent = getReactionParticipantPropertiesPanel();
		} else if (singleSelection instanceof SpeciesContextSpec) {
			SpeciesContextSpec scs = (SpeciesContextSpec)singleSelection;
			switch(scs.provenance) {
				case LangevinSpecs:
					bottomComponent = getMolecularStructuresPropertiesPanel();
					break;
				case LangevinInitialConditions:	// TODO: we'll have here a simplified SpeciesContextSpecPanel
					bottomComponent = getSpeciesContextSpecPanel();
					break;
				case GeneralInitialConditions:
				default:
					bottomComponent = getSpeciesContextSpecPanel();
					break;
			}
		} else if (singleSelection instanceof ReactionSpec) {
			bottomComponent = getKineticsTypeTemplatePanel();
		} else if (singleSelection instanceof ReactionRuleSpec) {		// 
			bottomComponent = getReactionRuleSpecPropertiesPanel();
		} else if (singleSelection instanceof Simulation) {
			bottomComponent = getSimulationSummaryPanel();
		} else if (singleSelection instanceof DataSymbol) {
			bottomComponent = getDataSymbolsSpecPanel();
		} else if (singleSelection instanceof BioEvent) {
			bottomComponent = getEventPanel();
		} else if (singleSelection instanceof SpatialObject) {
			bottomComponent = getSpatialObjectPropertyPanel();
		} else if (singleSelection instanceof SpatialProcess) {
			bottomComponent = getSpatialProcessPropertyPanel();
		} else if (singleSelection instanceof BioPaxObject) {
			bottomComponent = bioPaxObjectPropertiesPanel;
		} else if (singleSelection instanceof BioModel) {
			bottomComponent = bioModelEditorAnnotationPanel;	// only contains Notes, is displayed in the Object Properties Panel
		} else if (singleSelection instanceof VCMetaData) {
			bottomComponent = bioModelEditorAnnotationPanel;
		} else if (singleSelection instanceof PathwayData) {
			bShowPathway = true;
			bottomComponent = getBioModelEditorPathwayPanel();
		} else if (singleSelection instanceof Model) {
		} else if (singleSelection instanceof RuleParticipantSignature) {
			bottomComponent = getReactionRuleParticipantSignaturePropertiesPanel();
		} else if (singleSelection instanceof CSGObject) {
			bottomComponent = csgObjectPropertiesPanel;
			csgObjectPropertiesPanel.setSimulationContext(getSelectedSimulationContext());
		} else if (singleSelection instanceof DocumentEditorTreeFolderNode) {
			DocumentEditorTreeFolderClass folderClass = ((DocumentEditorTreeFolderNode)singleSelection).getFolderClass();
			if ((folderClass == DocumentEditorTreeFolderClass.REACTIONS_NODE) && !(singleSelection instanceof ReactionRule)) {
				bottomComponent = getReactionPropertiesPanel();
			} else if ((folderClass == DocumentEditorTreeFolderClass.REACTIONS_NODE) && (singleSelection instanceof ReactionRule)) {
				bottomComponent = getReactionRulePropertiesPanel();
			} else if (folderClass == DocumentEditorTreeFolderClass.STRUCTURES_NODE) {
				bottomComponent = getStructurePropertiesPanel();
			} else if (folderClass == DocumentEditorTreeFolderClass.SPECIES_NODE) {
				bottomComponent = getSpeciesPropertiesPanel();
			} else if (folderClass == DocumentEditorTreeFolderClass.MOLECULAR_TYPES_NODE) {
				bottomComponent = getMolecularTypePropertiesPanel();
			} else if (folderClass == DocumentEditorTreeFolderClass.OBSERVABLES_NODE) {
				bottomComponent = getObservablePropertiesPanel();
			} else if (folderClass == DocumentEditorTreeFolderClass.APPLICATIONS_NODE) {
				bottomComponent = getApplicationsPropertiesPanel();
				getApplicationsPropertiesPanel().setBioModel(bioModel);
			} else if (folderClass == DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_NODE) {
				bottomComponent = parameterEstimationTaskPropertiesPanel;
			}
		} else if(singleSelection instanceof SelectionManager.AnnotationNavigator) {
			Object entity = ((SelectionManager.AnnotationNavigator)singleSelection).getEntity();
			if(entity instanceof ReactionStep) {
				bottomComponent = getReactionPropertiesPanel();
			} else if(entity instanceof SpeciesContext) {
				bottomComponent = getSpeciesPropertiesPanel();
			} else if(entity instanceof Structure) {		// Observables. MolecularType, Structures
				bottomComponent = getStructurePropertiesPanel();
			} else if(entity instanceof MolecularType) {
				bottomComponent = getMolecularTypePropertiesPanel();
			} else if(entity instanceof RbmObservable) {
				bottomComponent = getObservablePropertiesPanel();
			} else {
				bottomComponent = bioModelEditorAnnotationPanel;
			}
		}
	}
	if (bShowPathway) {
		int numTabs = rightBottomTabbedPane.getTabCount();
		for (destComponentIndex = 0; destComponentIndex < numTabs; destComponentIndex ++) {
			Component current = rightBottomTabbedPane.getComponentAt(destComponentIndex);
			if ( current == bottomComponent) {
				break;
			}
		}
		String tabTitle = PATHWAY_PREVIEW_TAB_TITLE;
		if (rightBottomTabbedPane.getTabCount() == destComponentIndex) {
			rightBottomTabbedPane.addTab(tabTitle, new TabCloseIcon(), bottomComponent);
		}
	}
	if (selections.length == 1 && selections[0] instanceof BioModel) {
		this.showOpenBioModelDatabaseInfo();
	}
	if (rightBottomTabbedPane.getComponentAt(destComponentIndex) != bottomComponent) {
		bottomComponent.setBorder(GuiConstants.TAB_PANEL_BORDER);
		annotationComponent.setBorder(GuiConstants.TAB_PANEL_BORDER);
		rightBottomTabbedPane.setComponentAt(destComponentIndex, bottomComponent);
		rightBottomTabbedPane.setComponentAt(annComponentIndex, annotationComponent);
		rightSplitPane.repaint();
	}
	Component selectedComponent = rightBottomTabbedPane.getSelectedComponent();
	if(selections.length == 1 && selections[0] instanceof BioModel && bottomComponent instanceof BioModelEditorAnnotationPanel) {
		// if the biomodel name is selected in the upper left tree, we select the Annotations tab
		rightBottomTabbedPane.setSelectedComponent(annotationComponent);
	} else if(selections.length == 1 && selections[0] instanceof SelectionManager.AnnotationNavigator && selections[0] instanceof SelectionManager.AnnotationNavigator) {
		// we want to navigate to the AnnotationPanel
		rightBottomTabbedPane.setSelectedComponent(annotationComponent);
//	} else if(selections.length == 1 && selections[0] instanceof SelectionManager.AnnotationNavigator && bottomComponent instanceof BioModelEditorAnnotationPanel) {
//		// we want to navigate to the AnnotationPanel (old way)
//		rightBottomTabbedPane.setSelectedComponent(annotationComponent);
	} else if(selectedComponent != bottomComponent /* && rightBottomTabbedPane.getSelectedComponent() != annotationComponent */ ) {
		rightBottomTabbedPane.setSelectedComponent(bottomComponent);
	}
}


/**
 * Puts the open model's own Database File Info in the bottom right's "Database File Info" tab (adding the tab if
 * it isn't there), refreshed so a save made since it was last shown is picked up. While the model has never been
 * saved, the tab's title calls attention to itself.
 */
private void showOpenBioModelDatabaseInfo() {
	this.openBioModelDatabaseInfoPanel.setBioModel(this.bioModel);
	int tabIndex = this.rightBottomTabbedPane.indexOfComponent(this.openBioModelDatabaseInfoPanel);
	if (tabIndex < 0) {
		this.rightBottomTabbedPane.addTab(DATABASE_PROPERTIES_TAB_TITLE, new TabCloseIcon(), this.openBioModelDatabaseInfoPanel);
		tabIndex = this.rightBottomTabbedPane.getTabCount() - 1;
	}
	this.openBioModelDatabaseInfoPanel.setBorder(GuiConstants.TAB_PANEL_BORDER);
	String title = DATABASE_PROPERTIES_TAB_TITLE;
	if (this.openBioModelDatabaseInfoPanel.isUnsaved()) {
		// bold, in the tab's own color: a colored title can't be read on the selected tab's background in every theme
		title = "<html><b>" + DATABASE_PROPERTIES_TAB_TITLE + " \u2014 NOT SAVED</b></html>";
	}
	this.rightBottomTabbedPane.setTitleAt(tabIndex, title);
}

@Override
protected void treeSelectionChanged() {
	try {
		Object lastSelectedPathComponent = documentEditorTree.getLastSelectedPathComponent();
		if (lastSelectedPathComponent == null || !(lastSelectedPathComponent instanceof BioModelNode)) {
			return;
		}
		BioModelNode selectedNode = (BioModelNode)lastSelectedPathComponent;
	    Object selectedObject = selectedNode.getUserObject();
	    SimulationContext simulationContext = getSelectedSimulationContext();
	    setRightTopPanel(selectedObject, simulationContext);
	}catch (Exception ex){
		ex.printStackTrace(System.out);
	}
}

private void setRightTopPanel(Object selectedObject, SimulationContext simulationContext) {
	 JComponent newTopPanel = emptyPanel;
	int dividerLocation = rightSplitPane.getDividerLocation();//DEFAULT_DIVIDER_LOCATION;
	if (selectedObject instanceof Model) {
		newTopPanel = bioModelEditorModelPanel;
	} else if (selectedObject instanceof BioModel || selectedObject instanceof VCMetaData || selectedObject instanceof MiriamResource) {			
		newTopPanel = bioModelPropertiesPanel;
		bioModelPropertiesPanel.setBioModel(bioModel);
	} else if (selectedObject instanceof SimulationContext) {
		newTopPanel = bioModelEditorApplicationPanel;
		bioModelEditorApplicationPanel.setSimulationContext(simulationContext);
	} else if (selectedObject instanceof DocumentEditorTreeFolderNode) {
		DocumentEditorTreeFolderNode folderNode = (DocumentEditorTreeFolderNode) selectedObject;
		DocumentEditorTreeFolderClass folderClass = folderNode.getFolderClass();
		if (folderClass == DocumentEditorTreeFolderClass.MODEL_NODE) {
			newTopPanel = bioModelEditorModelPanel;
		} else if (folderClass == DocumentEditorTreeFolderClass.STRUCTURES_NODE
				|| folderClass == DocumentEditorTreeFolderClass.SPECIES_NODE
				|| folderClass == DocumentEditorTreeFolderClass.MOLECULAR_TYPES_NODE
				|| folderClass == DocumentEditorTreeFolderClass.OBSERVABLES_NODE
				|| folderClass == DocumentEditorTreeFolderClass.REACTIONS_NODE
				|| folderClass == DocumentEditorTreeFolderClass.REACTION_DIAGRAM_NODE
//				|| folderClass == DocumentEditorTreeFolderClass.STRUCTURE_DIAGRAM_NODE
				) {
			newTopPanel = bioModelEditorModelPanel;
		} else if (folderClass == DocumentEditorTreeFolderClass.BIOMODEL_PARAMETERS_NODE
				|| folderClass == DocumentEditorTreeFolderClass.PARAMETERS_FUNCTIONS_NODE
				|| folderClass == DocumentEditorTreeFolderClass.PREDEFINED_SYMBOLS_NODE
				|| folderClass == DocumentEditorTreeFolderClass.MODEL_UNIT_SYSTEM_NODE) {
			newTopPanel = bioModelParametersPanel;
		} else if (folderClass == DocumentEditorTreeFolderClass.APPLICATIONS_NODE) {
			newTopPanel = bioModelEditorApplicationsPanel;
		} else if (folderClass == DocumentEditorTreeFolderClass.NEW_APPLICATION_NODE) {
			newTopPanel = this.newApplicationPanel;
			this.newApplicationPanel.setBioModel(bioModel); // starting over, each time it's chosen
//		} else if (folderClass == DocumentEditorTreeFolderClass.DATA_NODE) {
//			newTopPanel = dataSymbolsPanel;
		} else if (folderClass == DocumentEditorTreeFolderClass.SPECIFICATIONS_NODE
				|| folderClass == DocumentEditorTreeFolderClass.PROTOCOLS_NODE
				|| folderClass == DocumentEditorTreeFolderClass.SIMULATIONS_NODE
				|| folderClass == DocumentEditorTreeFolderClass.GEOMETRY_NODE
				|| folderClass == DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_NODE
				|| folderClass.isOfEstimationTask()) {
			newTopPanel = bioModelEditorApplicationPanel;
			bioModelEditorApplicationPanel.setSimulationContext(simulationContext);
		}
	}
	Component rightTopComponent = rightSplitPane.getTopComponent();
	if (rightTopComponent != newTopPanel) {		
		rightSplitPane.setTopComponent(newTopPanel);
	}
	rightSplitPane.setDividerLocation(dividerLocation);
	
	getSimulationConsolePanel().setSimulationContext(simulationContext);
	if(simulationContext == null) {
		rightBottomTabbedPane.remove(getSimulationConsolePanel());
	} else {		// show the console only for bionetgen deterministic applications (flattened network)
		if(simulationContext.getApplicationType() == Application.RULE_BASED_STOCHASTIC) {
//		if(simulationContext.isRuleBased() || simulationContext.isStoch()) {
//		if(simulationContext.isStoch()) {
			rightBottomTabbedPane.remove(getSimulationConsolePanel());
			return;
		}
		
		boolean bHasRules = simulationContext.getModel().getRbmModelContainer().hasRules();
		if(!bHasRules) {
			rightBottomTabbedPane.remove(getSimulationConsolePanel());
			return;
		}
//		rightBottomTabbedPane.addTab("Network Console", new TabCloseIcon(), getSimulationConsolePanel());
		this.rightBottomTabbedPane.addTab(NETWORK_GENERATION_TAB_TITLE, this.getSimulationConsolePanel());
	}
}

// A model from the database, and one of its geometries, for an application: as its Geometry tab's Replace does
private void chooseDatabaseGeometry(SimulationContext simulationContext) {
	if (null == bioModelWindowManager) return;
	java.util.Hashtable<String, Object> hashTable = new java.util.Hashtable<>();
	hashTable.put(cbit.vcell.client.DocumentWindowManager.SELECT_GEOM_POPUP, Boolean.TRUE);
	bioModelWindowManager.getRequestManager().changeGeometry(bioModelWindowManager, simulationContext, hashTable);
}

private BioModelEditorApplicationsPanel getBioModelEditorApplicationsPanel() {
	if (bioModelEditorApplicationsPanel == null) {
		try {
			bioModelEditorApplicationsPanel   = new BioModelEditorApplicationsPanel();
		} catch (java.lang.Throwable ivjExc) {
			handleException(ivjExc);
		}
	}
	return bioModelEditorApplicationsPanel;
}

/**
 * Sets the bioModel property (cbit.vcell.biomodel.BioModel) value.
 * @param bioModel The new value for the property.
 */
public void setBioModel(BioModel bioModel) {
	if (this.bioModel == bioModel) {
		return;
	}
	this.bioModel = bioModel;
	this.seedRunQueue(); // the new model's server runs
	if (this.rightBottomTabbedPane.indexOfComponent(this.openBioModelDatabaseInfoPanel) >= 0) {
		this.showOpenBioModelDatabaseInfo(); // after a save the open model is replaced; keep its tab current
	}
	bioModelEditorModelPanel.setBioModel(bioModel);
	this.newApplicationPanel.setBioModel(bioModel); // after Save As, the user's own: applications can be added
	getBioModelEditorApplicationsPanel().setBioModel(bioModel);
	getSpeciesContextSpecPanel().setBioModel(bioModel);
	getMolecularStructuresPropertiesPanel().setBioModel(bioModel);
	getReactionRuleSpecPropertiesPanel().setBioModel(bioModel);
	getBioModelEditorPathwayPanel().setBioModel(bioModel);
	getBioModelEditorPathwayDiagramPanel().setBioModel(bioModel);
	bioModelEditorTreeModel.setBioModel(bioModel);
	bioModelEditorAnnotationPanel.setBioModel(bioModel);
	bioModelParametersPanel.setBioModel(bioModel);
	issueManager.setVCDocument(bioModel);
	
	bioModelEditorTreeCellRenderer.setBioModel(bioModel);
	
	getReactionRulePropertiesPanel().setBioModel(bioModel); 
	getReactionPropertiesPanel().setBioModel(bioModel); 
	getSpeciesPropertiesPanel().setBioModel(bioModel);
	getReactionRuleParticipantSignaturePropertiesPanel().setBioModel(bioModel);
	getMolecularTypePropertiesPanel().setBioModel(bioModel);
	getObservablePropertiesPanel().setBioModel(bioModel);
	bioPaxObjectPropertiesPanel.setBioModel(bioModel);
	
	getAnnotationsPanel().setBioModel(bioModel);
}

/**
 * Shows a BioModel undo or redo restored, keeping the user's place if the step was recorded there (see <code>showRestored</code>).
 * @param closeStaleWindows closes the windows still on the replaced model; it can move the view, as a detached diagram's does
 */
public void setRestoredBioModel(BioModel restoredBioModel, List<String> stepTreeKeys, Runnable closeStaleWindows) {
	BioModel replacedBioModel = this.bioModel;
	this.showRestored(() -> {
		this.setBioModel(restoredBioModel);
		closeStaleWindows.run();
	}, stepTreeKeys, () -> new RestoredObjects(replacedBioModel, restoredBioModel)::find);
}

/**
 * Insert the method's description here.
 * Creation date: (5/7/2004 5:40:13 PM)
 * @param bioModelWindowManager cbit.vcell.client.desktop.BioModelWindowManager
 */
public void setBioModelWindowManager(BioModelWindowManager bioModelWindowManager) {
	if (this.bioModelWindowManager == bioModelWindowManager) {
		return;
	}
	this.bioModelWindowManager = bioModelWindowManager;
	bioModelPropertiesPanel.setBioModelWindowManager(bioModelWindowManager);
	bioModelParametersPanel.setBioModelWindowManager(bioModelWindowManager);
	getBioModelEditorApplicationsPanel().setSimulationRunQueue(bioModelWindowManager == null ? null : bioModelWindowManager.getSimulationRunQueue());
	seedRunQueue();
	
	DocumentManager documentManager = bioModelWindowManager.getRequestManager().getDocumentManager();
	bioModelEditorModelPanel.setDocumentManager(documentManager);
	this.openBioModelDatabaseInfoPanel.setDocumentManager(documentManager);
	
	bioModelEditorApplicationPanel.setBioModelWindowManager(bioModelWindowManager);
}

public final BioModelWindowManager getBioModelWindowManager() {
	return bioModelWindowManager;
}

}
