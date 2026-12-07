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

import javax.swing.JTree;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

import org.vcell.util.gui.DialogUtils;

import cbit.vcell.client.desktop.biomodel.SelectionManager.ActiveView;
import cbit.vcell.desktop.BioModelNode;
import cbit.vcell.mapping.AssignmentRule;
import cbit.vcell.mapping.BioEvent;
import cbit.vcell.mapping.RateRule;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SimulationContextEntity;
import cbit.vcell.modelopt.ParameterEstimationTask;

@SuppressWarnings("serial")
public abstract class DocumentEditorTreeModel extends DefaultTreeModel
	implements java.beans.PropertyChangeListener, TreeExpansionListener/*, TreeSelectionListener*/ {

	public static class DocumentEditorTreeFolderNode {
		private DocumentEditorTreeFolderClass folderClass;
		private boolean bBold;
		boolean bSupported = true;
		
		public DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass c) {
			this(c, false);
		}
		public DocumentEditorTreeFolderNode(DocumentEditorTreeFolderClass c, boolean bBold) {
			this.folderClass = c;
			this.bBold = bBold;
		}		
		public boolean isSupported() {
			return bSupported;
		}		
		public void setSupported(boolean bSupported) {
			this.bSupported = bSupported;
		}
		public final String getName() {
			return folderClass.title;
		}
		public final DocumentEditorTreeFolderClass getFolderClass() {
			return folderClass;
		}
		public boolean isBold() {
			return bBold;
		}
		public String toString() {
			return getName();
		}
	}

	/** A parameter estimation task's node, under Parameter Estimation: the task's sections are its children. */
	public static class ParameterEstimationTaskNode extends DocumentEditorTreeFolderNode {
		private final ParameterEstimationTask task;

		public ParameterEstimationTaskNode(ParameterEstimationTask task) {
			super(DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_TASK_NODE, false);
			this.task = task;
		}
		public ParameterEstimationTask getTask() {
			return this.task;
		}
		@Override
		public String toString() {
			return this.task.getName();
		}
	}

	/** The parameter estimation task a node is, or is a section of; null for any other node. */
	public static ParameterEstimationTask taskOf(BioModelNode node) {
		for (javax.swing.tree.TreeNode at = node; null != at; at = at.getParent()) {
			if (!(at instanceof BioModelNode)) return null;
			if (((BioModelNode) at).getUserObject() instanceof ParameterEstimationTaskNode taskNode) return taskNode.getTask();
		}
		return null;
	}
	
	public enum DocumentEditorTreeFolderClass {
		BIOCHEMISTRY_NODE(			cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_BIOCHEMISTRY),
		PATHWAY_NODE(				cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PATHWAY),
		MODEL_NODE(					cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MODEL),	
		DATA_NODE(					cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_DATA),	
		APPLICATIONS_NODE(			cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_APPLICATIONS),	
		BIOMODEL_PARAMETERS_NODE(	cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_BIOMODEL_PARAMETERS),
		PARAMETERS_FUNCTIONS_NODE(	cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PARAMETERS_FUNCTIONS),
		PREDEFINED_SYMBOLS_NODE(	cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PREDEFINED_SYMBOLS),
		MODEL_UNIT_SYSTEM_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MODEL_UNIT_SYSTEM),	
		REACTIONS_NODE(				cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_REACTIONS),
		REACTION_DIAGRAM_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_DIAGRAM),
		STRUCTURES_NODE(			cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_STRUCTURES),
//		STRUCTURE_DIAGRAM_NODE("Structure Diagram"),
		SPECIES_NODE(				cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_SPECIES),
		MOLECULAR_TYPES_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MOLECULAR_TYPE),
		OBSERVABLES_NODE(			cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_OBSERVABLES),
		
		PATHWAY_DIAGRAM_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PATHWAYDIAGRAM),
		PATHWAY_OBJECTS_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PATHWAYOBJECTS),
		BIOPAX_SUMMARY_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_BIOPAXSUMMARY),
		BIOPAX_TREE_NODE(			cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_BIOPAXTREE),
		PATHWAY_LOOKUP_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PATHWAYLOOKUP),
		
		GEOMETRY_NODE(				cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_GEOMETRY),
		SPECIFICATIONS_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_SPECIFICATIONS),
		PROTOCOLS_NODE(				cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PROTOCOLS),
		SIMULATIONS_NODE(			cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_SIMULATIONS),
		PARAMETER_ESTIMATION_NODE(	cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_PARAMETERESTIMATION),
		// one task under Parameter Estimation, and its sections
		PARAMETER_ESTIMATION_TASK_NODE(				"Parameter Estimation Task"),
		PARAMETER_ESTIMATION_PARAMETERS_NODE(		cbit.vcell.client.constants.GuiConstants.PARAMETER_ESTIMATION_TAB_PARAMETERS),
		PARAMETER_ESTIMATION_EXPERIMENTAL_DATA_NODE(cbit.vcell.client.constants.GuiConstants.PARAMETER_ESTIMATION_TAB_EXPDATAIMPORT),
		PARAMETER_ESTIMATION_DATA_MAPPING_NODE(		cbit.vcell.client.constants.GuiConstants.PARAMETER_ESTIMATION_TAB_EXPDATAMAPPING),
		PARAMETER_ESTIMATION_RUN_NODE(				cbit.vcell.client.constants.GuiConstants.PARAMETER_ESTIMATION_TAB_RUNTASK),
		
		MATH_ANNOTATION_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MATH_ANNOTATION),
		MATH_VCML_NODE(				cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MATH_VCML),
		MATH_GEOMETRY_NODE(			cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MATH_GEOMETRY),
		MATH_SIMULATIONS_NODE(		cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MATH_SIMULATIONS),
		MATH_OUTPUT_FUNCTIONS_NODE(	cbit.vcell.client.constants.GuiConstants.DOCUMENT_EDITOR_FOLDERNAME_MATH_OUTPUTFUNCTIONS),

		NEW_APPLICATION_NODE(		"New Application"); // the last row under Applications: a form to add one
		
		private String title = null;
		DocumentEditorTreeFolderClass(String n) {
			title = n;
		}
		public final String getTitle() {
			return title;
		}

		/**
		 * The tree node that shows this view. The diagrams have no node of their own: their parent's node (Physiology,
		 * Pathway) opens on them, so they're found there.
		 */
		public final DocumentEditorTreeFolderClass getTreeNodeClass() {
			return switch (this) {
				case REACTION_DIAGRAM_NODE -> MODEL_NODE;
				case PATHWAY_DIAGRAM_NODE -> PATHWAY_NODE;
				// Mathematics & Units is one panel now: its former tabs' views are its own node's
				case PARAMETERS_FUNCTIONS_NODE, PREDEFINED_SYMBOLS_NODE, MODEL_UNIT_SYSTEM_NODE -> BIOMODEL_PARAMETERS_NODE;
				default -> this;
			};
		}

		/** A view of one parameter estimation task: there's a node of this class under each task. */
		public final boolean isOfEstimationTask() {
			return switch (this) {
				case PARAMETER_ESTIMATION_TASK_NODE, PARAMETER_ESTIMATION_PARAMETERS_NODE, PARAMETER_ESTIMATION_EXPERIMENTAL_DATA_NODE,
					 PARAMETER_ESTIMATION_DATA_MAPPING_NODE, PARAMETER_ESTIMATION_RUN_NODE -> true;
				default -> false;
			};
		}
	}
	
	protected boolean bPopulatingRoot = false;
	protected BioModelNode rootNode = null;
	protected JTree ownerTree = null;
	private transient java.beans.PropertyChangeSupport propertyChange;
	protected BioModelNode selectedBioModelNode = null;
	protected SelectionManager selectionManager = null;
			
	public DocumentEditorTreeModel(JTree tree) {
		super(new BioModelNode("empty",true),true);
		rootNode = (BioModelNode)root;
		this.ownerTree = tree;
	}	
	
	public void propertyChange(java.beans.PropertyChangeEvent evt) {
		try {
			Object source = evt.getSource();
			if (source != this.selectionManager) return;
			String propertyName = evt.getPropertyName();
			if (propertyName.startsWith(SelectionManager.PROPERTY_NAME_ACTIVE_VIEW)) {
				String suffix = propertyName.substring(SelectionManager.PROPERTY_NAME_ACTIVE_VIEW.length()).strip();
				if (!suffix.startsWith("(") || !suffix.endsWith(")")) return;
				this.onActiveViewChange(this.selectionManager.getActiveView());
			} else if (evt.getPropertyName().startsWith(SelectionManager.PROPERTY_NAME_SELECTED_OBJECTS)) {
				String suffix = propertyName.substring(SelectionManager.PROPERTY_NAME_SELECTED_OBJECTS.length()).strip();
				if (!suffix.startsWith("(") || !suffix.endsWith(")")) return;
				this.onSelectedObjectChange(this.selectionManager.getActiveView(), evt);
			}
		} catch (Exception e){
			e.printStackTrace(System.out);
		}
	}
	
	// hack to deselect the Application node and select the Protocols node when clicking in any table belonging to protocols
	private void onSelectedObjectChange(ActiveView activeView, java.beans.PropertyChangeEvent evt) {
		SimulationContext simulationContext = activeView.getSimulationContext();
		if(simulationContext == null || selectionManager == null) {
			return;
		}
		if(selectionManager.getSelectedObjects() == null || selectionManager.getSelectedObjects().length == 0) {
			return;
		}
		if(selectionManager.getSelectedObjects()[0] instanceof SimulationContextEntity) {
			
			// Switch tree selection to the proper Application child node if necessary
			// for example, select the Protocols node if the selected object is a BioEvent, a RateRule or an AssignmentRule
			SimulationContextEntity sce = (SimulationContextEntity)selectionManager.getSelectedObjects()[0];
			switch (sce.getSimulationContextKind()) {
			case GEOMETRY_KIND:
				// For Spatial, the Geometry Definition tab shows ImageSubvolume objects in the table
				// and selecting one fires to here...
				// but they don't have PropertiesPanel so, for consistency, we don't navigate to GEOMETRY_NODE
				navigateToSelectedObjectNode(DocumentEditorTreeFolderClass.GEOMETRY_NODE, simulationContext);
				break;
			case SPECIFICATIONS_KIND:
				navigateToSelectedObjectNode(DocumentEditorTreeFolderClass.SPECIFICATIONS_NODE, simulationContext);
				break;
			case PROTOCOLS_KIND:
				// Electrical and Microscope things don't fire a PROPERTY_NAME_SELECTED_OBJECTS property change event to here
				// TODO: investigate why
				// not important right now because they don't have a PropertiesPanel to show
				navigateToSelectedObjectNode(DocumentEditorTreeFolderClass.PROTOCOLS_NODE, simulationContext);
				break;
			case SIMULATIONS_KIND:
				navigateToSelectedObjectNode(DocumentEditorTreeFolderClass.SIMULATIONS_NODE, simulationContext);
				break;
			case PARAMETER_ESTIMATION_KIND:
				// nothing here has PropertiesPanel
				navigateToSelectedObjectNode(DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_NODE, simulationContext);
				break;
			default:
				System.err.println("Not a valid SimulationContextEntity Kind.");
				break;
			}
		}
	}
	private void navigateToSelectedObjectNode(DocumentEditorTreeFolderClass nodeClass, SimulationContext simulationContext) {
		Object userObject = selectedBioModelNode.getUserObject();
		if (userObject instanceof DocumentEditorTreeFolderNode && nodeClass.equals(((DocumentEditorTreeFolderNode)userObject).getFolderClass())) {
			return;				// the nodeClass we want is selected already, no need to select it again
		}
		if (DocumentEditorTreeFolderClass.PARAMETER_ESTIMATION_NODE == nodeClass && null != DocumentEditorTreeModel.taskOf(selectedBioModelNode)) {
			return;				// a task, or one of its sections, is under it already
		}
		BioModelNode startNode = rootNode;
		if (simulationContext != null) {
			startNode = rootNode.findNodeByUserObject(simulationContext);
		}
		BioModelNode node = findNodeByFolderClass(startNode, nodeClass);
		if (node != null) {
			selectedBioModelNode = node;				
			restoreTreeSelection();
		}		
	}

	public void treeCollapsed(TreeExpansionEvent e) {
	}
	
	public void treeExpanded(TreeExpansionEvent e) {
	}
	
	protected void restoreTreeSelection() {
		if (bPopulatingRoot) {
			return;
		}
		if (selectedBioModelNode == null || !rootNode.isNodeDescendant(selectedBioModelNode)) {
			selectedBioModelNode = getDefaultSelectionNode();
		}
		
		TreePath path = new TreePath(selectedBioModelNode.getPath());
		if (ownerTree.isPathSelected(path)) {
			return;
		}
		ownerTree.setSelectionPath(path);
		ownerTree.scrollPathToVisible(path);				
	}
	
	protected abstract BioModelNode getDefaultSelectionNode();
	
	private BioModelNode findNode(SimulationContext simulationContext, DocumentEditorTreeFolderClass folderClass) {
		BioModelNode startNode = rootNode;
		if (simulationContext != null) {
			startNode = rootNode.findNodeByUserObject(simulationContext);
		}
		if (folderClass == null) {
			return startNode;
		}
		if (folderClass.isOfEstimationTask()) {
			// every task has these: look under the task chosen now
			BioModelNode taskNode = this.chosenTaskNode(startNode);
			if (null == taskNode) return null;
			startNode = taskNode;
		}
		return findNodeByFolderClass(startNode, folderClass);
	}

	/**
	 * The node of the parameter estimation task to show, if it's under <code>startNode</code>: the task the view comes
	 * with (as Parameter Estimation's list opens one), else the one the tree's selection is in.
	 */
	private BioModelNode chosenTaskNode(BioModelNode startNode) {
		Object[] selected = null == this.selectionManager ? null : this.selectionManager.getSelectedObjects();
		if (null != selected && 1 == selected.length && selected[0] instanceof ParameterEstimationTask task) {
			for (java.util.Enumeration<?> nodes = startNode.breadthFirstEnumeration(); nodes.hasMoreElements(); ) {
				BioModelNode node = (BioModelNode) nodes.nextElement();
				if (node.getUserObject() instanceof ParameterEstimationTaskNode taskNode && task == taskNode.getTask()) return node;
			}
		}
		for (javax.swing.tree.TreeNode at = this.selectedBioModelNode; null != at; at = at.getParent()) {
			if (!(at instanceof BioModelNode node)) return null;
			if (!(node.getUserObject() instanceof ParameterEstimationTaskNode)) continue;
			return startNode.isNodeDescendant(node) ? node : null;
		}
		return null;
	}
	
	private BioModelNode findNodeByFolderClass(BioModelNode startNode, DocumentEditorTreeFolderClass viewClass) {
		DocumentEditorTreeFolderClass folderClass = viewClass.getTreeNodeClass();
		Object userObject = startNode.getUserObject();
		if (userObject instanceof DocumentEditorTreeFolderNode && folderClass.equals(((DocumentEditorTreeFolderNode)userObject).getFolderClass())) {
			return startNode;
		}
		for (int i = 0; i < startNode.getChildCount(); i ++) {
			BioModelNode childNode = (BioModelNode) startNode.getChildAt(i);
			BioModelNode node = findNodeByFolderClass(childNode, folderClass);
			if (node != null) {
				return node;
			}
		}
		return null;
	}

	private void onActiveViewChange(ActiveView activeView) {
		SimulationContext simulationContext = activeView.getSimulationContext();
		DocumentEditorTreeFolderClass folderClass = activeView.getDocumentEditorTreeFolderClass();
		BioModelNode node = findNode(simulationContext, folderClass);		
		if (node != null) {
			selectedBioModelNode = node;				
			restoreTreeSelection();
		}		
	}

	public synchronized void addPropertyChangeListener(java.beans.PropertyChangeListener listener) {
		getPropertyChange().addPropertyChangeListener(listener);
	}

	public void firePropertyChange(java.lang.String propertyName, java.lang.Object oldValue, java.lang.Object newValue) {
		getPropertyChange().firePropertyChange(propertyName, oldValue, newValue);
	}

	public synchronized void removePropertyChangeListener(java.beans.PropertyChangeListener listener) {
		getPropertyChange().removePropertyChangeListener(listener);
	}
	
	private java.beans.PropertyChangeSupport getPropertyChange() {
		if (propertyChange == null) {
			propertyChange = new java.beans.PropertyChangeSupport(this);
		};
		return propertyChange;
	}
	
	public void setSelectionManager(SelectionManager selectionManager) {
		this.selectionManager = selectionManager;
		if (selectionManager != null) {
			selectionManager.removePropertyChangeListener(this);
			selectionManager.addPropertyChangeListener(this);
		}
	}

	@Override
	public void valueForPathChanged(TreePath path, Object newValue) {
		if (!(newValue instanceof String)) {
			return;
		}
		String newName = (String)newValue;
		try {
			if (newName == null || newName.length() == 0) {
				return;
			}
			Object obj = path.getLastPathComponent();
			if (obj == null || !(obj instanceof BioModelNode)) {
				return;
			}
			BioModelNode selectedNode = (BioModelNode) obj;
			Object userObject = selectedNode.getUserObject();
			if (userObject instanceof SimulationContext) {
				((SimulationContext) userObject).setName(newName);
			}
		} catch (Exception ex) {
			DialogUtils.showErrorDialog(ownerTree, ex.getMessage());			
		}
	}
}
