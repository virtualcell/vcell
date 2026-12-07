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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.JTree;
import javax.swing.tree.TreePath;

import org.vcell.pathway.PathwayEvent;
import org.vcell.pathway.PathwayListener;
import org.vcell.sybil.models.miriam.MIRIAMQualifier;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.meta.MiriamManager.MiriamRefGroup;
import cbit.vcell.biomodel.meta.MiriamManager.MiriamResource;
import cbit.vcell.desktop.BioModelNode;
import cbit.vcell.geometry.GeometryOwner;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.modelopt.AnalysisTask;
import cbit.vcell.modelopt.ParameterEstimationTask;
import cbit.vcell.xml.gui.MiriamTreeModel;

@SuppressWarnings("serial")
public class BioModelEditorTreeModel extends DocumentEditorTreeModel implements PathwayListener {

	private BioModel bioModel = null;
	
	enum RunSimulationsNodeID {
		SIMULATIONS_NODE,
		OUTPUT_FUNCTIONS_NODE,
	}
	
	// first Level
	private DocumentEditorTreeFolderNode bioModelChildFolderNodes[] = {
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.MODEL_NODE, true),
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.APPLICATIONS_NODE, true),
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.BIOMODEL_PARAMETERS_NODE, true),
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.PATHWAY_NODE, true),
//			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.DATA_NODE, true),
		};
	private BioModelNode modelNode = new BioModelNode(bioModelChildFolderNodes[0], true);
	private BioModelNode applicationsNode = new BioModelNode(bioModelChildFolderNodes[1], true);	
	// after the applications, always last: the form that adds one
	private final BioModelNode newApplicationNode = new BioModelNode(new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.NEW_APPLICATION_NODE, true), false);
	private BioModelNode bioModelParametersNode = new BioModelNode(bioModelChildFolderNodes[2], false); // one panel: no children, so no chevron
//	private BioModelNode dataNode = new BioModelNode(bioModelChildFolderNodes[4], false);
	// the model's own node is the root; under it, Mathematics & Units (model-wide: its parameters span the Physiology and
	// the Applications), the Physiology, then its Applications. The pathway has no node: its views are in the Pathway
	// Tools window (Tools > Pathway Tools)
	private BioModelNode  bioModelChildNodes[] = { // in the order they're listed under the model
			bioModelParametersNode,
			modelNode,
			applicationsNode,
//			dataNode,
	};

	// Mathematics & Units has no children: one panel, its parameters and functions (VCell's predefined ones among them)

	@Deprecated
	List<BioModelNode> annotationNodes = new ArrayList<BioModelNode>();
	List<BioModelNode> childApplicationsNodeList = new ArrayList<BioModelNode>();

	// Model	
	private DocumentEditorTreeFolderNode modelChildFolderNodes[] = {			
//			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.STRUCTURE_DIAGRAM_NODE, true),
			// no Reaction Diagram node: Physiology itself opens on the diagram
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.REACTIONS_NODE, true),			
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.STRUCTURES_NODE, true),
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.SPECIES_NODE, true),
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.MOLECULAR_TYPES_NODE, true),
			new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.OBSERVABLES_NODE, true),
		};	
//	private BioModelNode structureDiagramNode = new BioModelNode(modelChildFolderNodes[0], false); 
	private BioModelNode reactionsNode = new BioModelNode(modelChildFolderNodes[0], false); 
	private BioModelNode structuresNode = new BioModelNode(modelChildFolderNodes[1], false); 
	private BioModelNode speciesNode = new BioModelNode(modelChildFolderNodes[2], false); 
	private BioModelNode molecularTypeNode = new BioModelNode(modelChildFolderNodes[3], false); 
	private BioModelNode observablesNode = new BioModelNode(modelChildFolderNodes[4], false); 
	private BioModelNode modelChildNodes[] = new BioModelNode[] {
//			structureDiagramNode,
			reactionsNode,
			structuresNode,
			speciesNode,
			molecularTypeNode,
			observablesNode,
	};
	
	private BioModelNode defaultSelectModelNode = modelNode; // Physiology, which opens on the reaction diagram
		
	public BioModelEditorTreeModel(JTree tree) {
		super(tree);
		for (BioModelNode bioModeNode : bioModelChildNodes) {
			rootNode.add(bioModeNode);
		}
		for (BioModelNode bioModeNode : modelChildNodes) {
			modelNode.add(bioModeNode);
		}
	}
	
	public void setBioModel(BioModel newValue) {
		if (bioModel == newValue) {
			return;
		}		
		BioModel oldValue = this.bioModel;
		this.bioModel = newValue;
		populateRoot();
		
		if (oldValue != null) {	
			oldValue.removePropertyChangeListener(this);
			oldValue.getModel().removePropertyChangeListener(this);
			oldValue.getPathwayModel().removePathwayListener(this);
			for (SimulationContext simulationContext : oldValue.getSimulationContexts()) {
				simulationContext.removePropertyChangeListener(this);
				simulationContext.getDataContext().removePropertyChangeListener(this);
			}
		}
		if (newValue != null) {
			newValue.addPropertyChangeListener(this);
			newValue.getModel().addPropertyChangeListener(this);
			newValue.getPathwayModel().addPathwayListener(this);
			for (SimulationContext simulationContext : newValue.getSimulationContexts()) {
				simulationContext.addPropertyChangeListener(this);
				simulationContext.getDataContext().addPropertyChangeListener(this);
			}
		}
	}
	
	private void populateRoot() {
		if (bioModel == null){
			return;
		}
		try {
			bPopulatingRoot = true;
			rootNode.setUserObject(bioModel);
//			populateAnnotationNode();
			populateApplicationsNode(true);
			nodeStructureChanged(rootNode);
		} finally {
			bPopulatingRoot = false;
		}
		TreePath path = new TreePath(applicationsNode.getPath());	// expand the application node at initialization
		ownerTree.expandPath(path);
		
		ownerTree.expandPath(new TreePath(modelNode.getPath()));
		if (selectedBioModelNode == null) {
			selectedBioModelNode = defaultSelectModelNode;
			ownerTree.setSelectionPath(new TreePath(selectedBioModelNode.getPath()));
		} else {
			restoreTreeSelection();
		}
	}

	public void selectSimulationNode() {
		if (!childApplicationsNodeList.isEmpty()) {
			selectedBioModelNode = (BioModelNode) childApplicationsNodeList.get(0).getChildAt(3);
			ownerTree.setSelectionPath(new TreePath(selectedBioModelNode.getPath()));
		}
	}
	
	@Deprecated
	private void populateAnnotationNode() {
		for (BioModelNode node : annotationNodes) {
			if (node.isNodeDescendant(selectedBioModelNode)) {
				selectedBioModelNode = rootNode;
			}
			rootNode.remove(node);
		}
		annotationNodes.clear();
		
		int childIndex = 0;
		BioModelNode newChild = null;

		Set<MiriamRefGroup> isDescribedByAnnotation = bioModel.getVCMetaData().getMiriamManager().getMiriamRefGroups(bioModel, MIRIAMQualifier.MODEL_isDescribedBy);
		for (MiriamRefGroup refGroup : isDescribedByAnnotation){
			for (MiriamResource miriamResources : refGroup.getMiriamRefs()){
				newChild = new MiriamTreeModel.LinkNode(MIRIAMQualifier.MODEL_isDescribedBy, miriamResources);
				rootNode.insert(newChild, childIndex ++);
				annotationNodes.add(newChild);
			}
		}
		Set<MiriamRefGroup> isAnnotation = bioModel.getVCMetaData().getMiriamManager().getMiriamRefGroups(bioModel, MIRIAMQualifier.MODEL_is);
		for (MiriamRefGroup refGroup : isAnnotation){
			for (MiriamResource miriamResources : refGroup.getMiriamRefs()){
				newChild = new MiriamTreeModel.LinkNode(MIRIAMQualifier.MODEL_is, miriamResources);
				rootNode.insert(newChild, childIndex ++);
				annotationNodes.add(newChild);
			}
		}

	}
	
	private void populateApplicationsNode(boolean bFromRoot) {
		boolean newApplicationSelected = selectedBioModelNode == newApplicationNode;
		boolean bSelected = false;
		boolean bFoundSelected = false;
		Map<String, Boolean> selectedInSimulationContextMap = new HashMap<String, Boolean>();
		if (selectedBioModelNode != null && applicationsNode.isNodeDescendant(selectedBioModelNode)) {
			bSelected = true;
			for (BioModelNode node : childApplicationsNodeList) {
				Object userObject = node.getUserObject();
				if (userObject instanceof SimulationContext) {
					SimulationContext simContext = (SimulationContext)userObject;
					boolean nodeDescendant = node.isNodeDescendant(selectedBioModelNode);
					selectedInSimulationContextMap.put(simContext.getName(), nodeDescendant);
				}
			}
		}
		applicationsNode.removeAllChildren();
		childApplicationsNodeList.clear();
		SimulationContext[] simulationContexts = bioModel.getSimulationContexts();
		if (simulationContexts != null && simulationContexts.length > 0) {
			simulationContexts = simulationContexts.clone();
			Arrays.sort(simulationContexts, new Comparator<SimulationContext>() {
				public int compare(SimulationContext o1, SimulationContext o2) {
					return o1.getName().compareToIgnoreCase(o2.getName());
				}
			});
			for (SimulationContext simulationContext : simulationContexts) {
				BioModelNode appNode = new BioModelNode(simulationContext, true);
				applicationsNode.add(appNode);
				childApplicationsNodeList.add(appNode);
				Object selectedUserObject = null;
				if (selectedBioModelNode != null) {
					selectedUserObject = selectedBioModelNode.getUserObject();
				}
				if (bSelected && !bFoundSelected && selectedUserObject instanceof SimulationContext
						&& ((SimulationContext)selectedUserObject).getName().equals(((SimulationContext)appNode.getUserObject()).getName())) {
					bFoundSelected = true;
					selectedBioModelNode = appNode;
				}
				
				Boolean bSelectedInChild = selectedInSimulationContextMap.get(simulationContext.getName());
				boolean bSelectedInSimulationContext = false; 
				if (bSelectedInChild != null) {
					bSelectedInSimulationContext = bSelectedInChild;
				}

				BioModelNode geometryNode = new BioModelNode(new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.GEOMETRY_NODE, true), false);
				BioModelNode settingsNode = new BioModelNode(new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.SPECIFICATIONS_NODE, true), false);
				BioModelNode protocolsNode = new BioModelNode(new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.PROTOCOLS_NODE, true), false); 
				BioModelNode simulationsNode = new BioModelNode(new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.SIMULATIONS_NODE, true), false);
				BioModelNode fittingNode = new BioModelNode(new DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_NODE, true), true);
				
				BioModelNode[] applicationChildNodes = null;
				if (simulationContext.isValidForFitting()) {
					simulationContext.createDefaultParameterEstimationTask();
					this.addTaskNodes(fittingNode, simulationContext);
					applicationChildNodes = new BioModelNode[] {
							geometryNode,
							settingsNode,
							protocolsNode,
							simulationsNode,
							fittingNode,
					};					
				} else {
					applicationChildNodes = new BioModelNode[] {
							geometryNode,
							settingsNode,
							protocolsNode,
							simulationsNode,
					};
				}
				for (BioModelNode node : applicationChildNodes) {
					appNode.add(node);
					if (bSelectedInSimulationContext && !bFoundSelected && selectedUserObject instanceof DocumentEditorTreeFolderNode
						&& ((DocumentEditorTreeFolderNode)selectedUserObject).getName().equals(((DocumentEditorTreeFolderNode)node.getUserObject()).getName())) {
						bFoundSelected = true;
						selectedBioModelNode = node;
					}
				}
				if (bSelectedInSimulationContext && !bFoundSelected) {
					BioModelNode again = BioModelEditorTreeModel.sameTaskView(fittingNode, this.selectedBioModelNode);
					if (null != again) {
						bFoundSelected = true;
						this.selectedBioModelNode = again;
					}
				}
			}
		}
		applicationsNode.add(newApplicationNode);
		nodeStructureChanged(applicationsNode);
		ownerTree.expandPath(new TreePath(applicationsNode.getPath()));
		if (bSelected) {
			if (newApplicationSelected) {
				selectedBioModelNode = newApplicationNode;
			} else if (!bFoundSelected) {
				selectedBioModelNode = applicationsNode;
			}
			if (!bFromRoot) {
				restoreTreeSelection();
			}
		}
	}
	
	/** A node for each of the application's parameter estimation tasks, under Parameter Estimation, with the task's sections. */
	private void addTaskNodes(BioModelNode fittingNode, SimulationContext simulationContext) {
		AnalysisTask[] tasks = simulationContext.getAnalysisTasks();
		if (null == tasks) return;
		for (AnalysisTask task : tasks) {
			if (!(task instanceof ParameterEstimationTask estimationTask)) continue;
			task.removePropertyChangeListener(this);
			task.addPropertyChangeListener(this); // for its name
			BioModelNode taskNode = new BioModelNode(new ParameterEstimationTaskNode(estimationTask), true);
			for (DocumentEditorTreeFolderClass section : BioModelEditorTreeModel.TASK_SECTIONS) {
				taskNode.add(new BioModelNode(new DocumentEditorTreeFolderNode(section, false), false));
			}
			fittingNode.add(taskNode);
		}
	}

	private static final DocumentEditorTreeFolderClass[] TASK_SECTIONS = {
		DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_PARAMETERS_NODE,
		DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_EXPERIMENTAL_DATA_NODE,
		DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_DATA_MAPPING_NODE,
		DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_RUN_NODE,
	};

	/** The node under <code>fittingNode</code> that shows what <code>shown</code> (from before a rebuild) did: the same task, and section. */
	private static BioModelNode sameTaskView(BioModelNode fittingNode, BioModelNode shown) {
		if (null == shown || !(shown.getUserObject() instanceof DocumentEditorTreeFolderNode shownFolder)) return null;
		ParameterEstimationTask task = DocumentEditorTreeModel.taskOf(shown);
		if (null == task) return null;
		for (int taskIndex = 0; taskIndex < fittingNode.getChildCount(); taskIndex ++) {
			BioModelNode taskNode = (BioModelNode) fittingNode.getChildAt(taskIndex);
			if (task != DocumentEditorTreeModel.taskOf(taskNode)) continue;
			if (DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_TASK_NODE == shownFolder.getFolderClass()) return taskNode;
			for (int sectionIndex = 0; sectionIndex < taskNode.getChildCount(); sectionIndex ++) {
				BioModelNode section = (BioModelNode) taskNode.getChildAt(sectionIndex);
				if (((DocumentEditorTreeFolderNode) section.getUserObject()).getFolderClass() == shownFolder.getFolderClass()) return section;
			}
		}
		return null;
	}

	/** The application's tasks changed: its Parameter Estimation node's children again, the selection kept where it can be. */
	private void refreshTaskNodes(SimulationContext simulationContext) {
		BioModelNode appNode = this.applicationsNode.findNodeByUserObject(simulationContext);
		if (null == appNode) return;
		BioModelNode fittingNode = null;
		for (int childIndex = 0; childIndex < appNode.getChildCount(); childIndex ++) {
			BioModelNode child = (BioModelNode) appNode.getChildAt(childIndex);
			if (child.getUserObject() instanceof DocumentEditorTreeFolderNode folder
					&& DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_NODE == folder.getFolderClass()) {
				fittingNode = child;
			}
		}
		if (null == fittingNode) return;
		boolean wasInside = null != this.selectedBioModelNode && fittingNode.isNodeDescendant(this.selectedBioModelNode);
		BioModelNode shown = this.selectedBioModelNode;
		fittingNode.removeAllChildren();
		this.addTaskNodes(fittingNode, simulationContext);
		this.nodeStructureChanged(fittingNode);
		this.ownerTree.expandPath(new TreePath(fittingNode.getPath()));
		if (!wasInside) return;
		BioModelNode again = BioModelEditorTreeModel.sameTaskView(fittingNode, shown);
		this.selectedBioModelNode = null == again ? fittingNode : again;
		this.restoreTreeSelection();
	}

	public void propertyChange(java.beans.PropertyChangeEvent evt) {
		try {
			super.propertyChange(evt);
			
			Object source = evt.getSource();
			String propertyName = evt.getPropertyName();
			if (source instanceof ParameterEstimationTask task) {
				if (!"name".equals(propertyName)) return;
				for (java.util.Enumeration<?> nodes = this.applicationsNode.breadthFirstEnumeration(); nodes.hasMoreElements(); ) {
					BioModelNode node = (BioModelNode) nodes.nextElement();
					if (node.getUserObject() instanceof ParameterEstimationTaskNode taskNode && task == taskNode.getTask()) this.nodeChanged(node);
				}
				return;
			}
			if (source instanceof SimulationContext changed && SimulationContext.PROPERTY_NAME_ANALYSIS_TASKS.equals(propertyName)) {
				this.refreshTaskNodes(changed);
				return;
			}
			if (propertyName.equals("name")){
				nodeChanged(rootNode);
			} else if (source == bioModel) {
				if (propertyName.equals(BioModel.PROPERTY_NAME_SIMULATION_CONTEXTS)) {
					SimulationContext[] oldValue = (SimulationContext[]) evt.getOldValue();
					if (oldValue != null) {
						for (SimulationContext simulationContext : oldValue) {
							simulationContext.removePropertyChangeListener(this);
						}
					}
					SimulationContext[] newValue = (SimulationContext[]) evt.getNewValue();
					if (newValue != null) {
						for (SimulationContext simulationContext : newValue) {
							simulationContext.addPropertyChangeListener(this);
						}
					}
					populateApplicationsNode(false);
				} else {
					nodeChanged(rootNode);
				}
			} else if (source == bioModel.getModel()) {
				nodeChanged(rootNode);
			} else if (source instanceof SimulationContext) {
				if (evt.getPropertyName().equals(GeometryOwner.PROPERTY_NAME_GEOMETRY)) {
					SimulationContext simulationContext = (SimulationContext)source;
					if (!simulationContext.isValidForFitting()) {
						BioModelNode appNode = applicationsNode.findNodeByUserObject(source);
						for (int i = 0; i < appNode.getChildCount(); i ++) {
							BioModelNode child = (BioModelNode) appNode.getChildAt(i);
							if (child.getUserObject() instanceof DocumentEditorTreeFolderNode) {
								if (((DocumentEditorTreeFolderNode)child.getUserObject()).getFolderClass() == DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_NODE) {
									appNode.remove(child);
									nodeStructureChanged(appNode);
									restoreTreeSelection();
									return;
								}			
							}
						}
					}
				} else if(evt.getPropertyName().equals(SimulationContext.PROPERTY_NAME_ASSIGNMENTRULES)) {
					nodeChanged(rootNode);
				} else if(evt.getPropertyName().equals(SimulationContext.PROPERTY_NAME_RATERULES)) {
					nodeChanged(rootNode);
//				} else if(evt.getPropertyName().equals(SimulationContext.PROPERTY_NAME_BIOEVENTS)) {
//					nodeChanged(rootNode);
//				} else if(evt.getPropertyName().equals(// TODO: what else??? electric? )) {
//					nodeChanged(rootNode);
				}
			}
		} catch (Exception e){
			e.printStackTrace(System.out);
		}
	}

	@Override
	protected BioModelNode getDefaultSelectionNode() {
		return reactionsNode;
	}

	public void pathwayChanged(PathwayEvent event) {
		nodeChanged(rootNode);
	}
}
