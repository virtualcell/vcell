/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.graph.gui;

import javax.swing.JSeparator;
import javax.swing.JMenu;
import org.vcell.documentation.HelpIds;
import org.vcell.documentation.HelpContext;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.beans.PropertyVetoException;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.Vector;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.DefaultComboBoxModel;
import javax.swing.InputMap;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import org.vcell.util.gui.GeneralGuiUtils;
import org.vcell.model.rbm.MolecularType;
import org.vcell.model.rbm.MolecularTypePattern;
import org.vcell.model.rbm.SpeciesPattern;
import org.vcell.util.*;
import org.vcell.util.gui.DialogUtils;
import org.vcell.util.gui.DialogUtils.TableListResult;
import org.vcell.util.gui.SimpleTransferable;
import org.vcell.util.gui.VCFileChooser;

import cbit.gui.graph.ContainerShape;
import cbit.gui.graph.ElipseShape;
import cbit.gui.graph.GraphEvent;
import cbit.gui.graph.GraphListener;
import cbit.gui.graph.GraphModel;
import cbit.gui.graph.GraphResizeManager;
import cbit.gui.graph.RubberBandEdgeShape;
import cbit.gui.graph.RubberBandRectShape;
import cbit.gui.graph.Shape;
import cbit.gui.graph.ShapeUtil;
import cbit.gui.graph.actions.ActionUtil;
import cbit.gui.graph.actions.CartoonToolEditActions;
import cbit.gui.graph.actions.CartoonToolMiscActions;
import cbit.gui.graph.actions.CartoonToolSaveAsImageActions;
import cbit.gui.graph.actions.GraphLayoutTasks;
import cbit.gui.graph.actions.GraphViewAction;
import cbit.gui.graph.gui.GraphPane;
import cbit.gui.graph.visualstate.VisualState.PaintLayer;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.meta.VCMetaData;
import cbit.vcell.client.BioModelWindowManager;
import cbit.vcell.client.ChildWindowManager;
import cbit.vcell.client.PopupGenerator;
import cbit.vcell.client.ChildWindowManager.ChildWindow;
import cbit.vcell.client.desktop.DocumentWindow;
import cbit.vcell.client.desktop.biomodel.BioModelEditor;
import org.vcell.api.server.ClientServerManager;
import cbit.vcell.client.server.UserPreferences;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.desktop.VCellTransferable;
import cbit.vcell.graph.CatalystShape;
import cbit.vcell.graph.ContainerContainerShape;
import cbit.vcell.graph.FluxReactionShape;
import cbit.vcell.graph.ProductShape;
import cbit.vcell.graph.ReactantShape;
import cbit.vcell.graph.ReactionCartoon;
import cbit.vcell.graph.ReactionContainerShape;
import cbit.vcell.graph.ReactionParticipantShape;
import cbit.vcell.graph.ReactionRuleDiagramShape;
import cbit.vcell.graph.ReactionStepShape;
import cbit.vcell.graph.RuleParticipantSignatureDiagramShape;
import cbit.vcell.graph.SimpleReactionShape;
import cbit.vcell.graph.SpeciesContextShape;
import cbit.vcell.graph.structures.AllStructureSuite;
import cbit.vcell.graph.structures.StructureSuite;
import cbit.vcell.model.BioModelEntityObject;
import cbit.vcell.model.Catalyst;
import cbit.vcell.model.Diagram;
import cbit.vcell.model.Feature;
import cbit.vcell.model.FluxReaction;
import cbit.vcell.model.GeneralLumpedKinetics;
import cbit.vcell.model.Kinetics.KineticsParameter;
import cbit.vcell.model.Membrane;
import cbit.vcell.model.Model;
import cbit.vcell.model.Model.StructureTopology;
import cbit.vcell.model.Product;
import cbit.vcell.model.Reactant;
import cbit.vcell.model.ReactionDescription;
import cbit.vcell.model.ReactionParticipant;
import cbit.vcell.model.ReactionRule;
import cbit.vcell.model.ReactionRuleParticipant;
import cbit.vcell.model.ReactionSpeciesCopy;
import cbit.vcell.model.ReactionStep;
import cbit.vcell.model.ReactionStep.ReactionNameScope;
import cbit.vcell.model.RuleParticipantSignature;
import cbit.vcell.model.SimpleReaction;
import cbit.vcell.model.Species;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.model.Structure;
import cbit.vcell.model.StructureUtil;
import cbit.vcell.model.gui.DBReactionWizardPanel;
import cbit.vcell.model.gui.RXParticipantResolverPanel;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.parser.SymbolTableEntry;
import cbit.vcell.publish.ITextWriter;

public class ReactionCartoonTool extends BioCartoonTool implements BioCartoonTool.RXPasteInterface{

	public static final int MIN_DRAG_DISTANCE_TO_CREATE_NEW_ELEMENTS_SQUARED = 114;
	private static final int COMBO_MEMBRANES_WIDTH = 120;

	private ReactionCartoon reactionCartoon = null;
	// for dragging speciesContext's around
	private boolean bMoving = false;
	private Shape startShape = null;
	private Shape movingShape = null;
	private Point startPointWorld = null;
	private Point movingPointWorld = null;
	private Point movingOffsetWorld = null;
	// for dragging rectangle around
	private boolean bRectStretch = false;
	private RubberBandRectShape rectShape = null;
	// for dragging line around
	private boolean bLineStretch = false;
	private Point endPointWorld = null;
	private RubberBandEdgeShape edgeShape = null;
	private Mode mode = null;
	
	private JPanel jPanelMembraneChooser = null;			// choose a membrane dialog
	private JComboBox<String> jComboBoxMembranes = null;	// membranes, to use with RX connection tool (reaction drawing button)
	private DefaultComboBoxModel<String> defaultComboBoxModelMembranes = new DefaultComboBoxModel<>();

	private final static String SEARCHABLE_REACTIONS_CONTEXT_OBJECT = "SearchableReactionsContextObject";
	
	public static enum LineType {
		NULL("<<?>>", Color.red, Cursor.MOVE_CURSOR), CATALYST("<<C A T A L Y S T>>", Color.GRAY), 
		PRODUCT("<<P R O D U C T>>"), REACTANT("<<R E A C T A N T>>") /*, FLUX("<<F L U X>>")*/;
		
		private final String label;
		private final Color color;
		private final Cursor cursor;
		
		private LineType(String label, Color color, int cursorType) {
			this.label = label;
			this.color = color;
			this.cursor = Cursor.getPredefinedCursor(cursorType);
		};
		
		private LineType(String label, Color color) {
			this(label, color, Cursor.HAND_CURSOR);
		};
		
		private LineType(String label) {
			this(label, Color.BLACK);
		};
		
		public String getLabel() { return label; }
		public Color getColor() { return color; }
		public Cursor getCursor() { return cursor; }
	}

	public ReactionCartoonTool() {
		super();
	}

	@Override
	public GraphModel getGraphModel() {
		return getReactionCartoon();
	}

	private LineType getLineTypeFromAttachment(SpeciesContext speciesContext, Point worldPoint) throws Exception {
		Shape mouseOverShape = getReactionCartoon().pickWorld(worldPoint);
		if (mouseOverShape instanceof ReactionStepShape) {
			// check if the ReactionStep already has a ReactionParticipant for
			// this SpeciesContext
			ReactionStep reactionStep = (ReactionStep) mouseOverShape.getModelObject();
			ReactionParticipant[] rps = reactionStep.getReactionParticipants();
			if (mouseOverShape instanceof SimpleReactionShape) {
				switch (mouseOverShape.getAttachmentFromAbs(worldPoint)) {
				case Shape.ATTACH_LEFT: {
					for (int i = 0; i < rps.length; i++) {
						if (rps[i] instanceof Reactant && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.REACTANT;
				}
				case Shape.ATTACH_CENTER: {
					for (int i = 0; i < rps.length; i++) {
						if (rps[i] instanceof Catalyst && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.CATALYST;
				}
				case Shape.ATTACH_RIGHT: {
					for (int i = 0; i < rps.length; i++) {
						if (rps[i] instanceof Product && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.PRODUCT;
				}
				}
			} else if (mouseOverShape instanceof FluxReactionShape) {
				switch (mouseOverShape.getAttachmentFromAbs(worldPoint)) {
				case Shape.ATTACH_LEFT: {
//					for (int i = 0; i < rps.length; i++) {
//						if ((rps[i] instanceof Reactant || rps[i] instanceof Product) && rps[i].getSpeciesContext() == speciesContext) {
//							return LineType.NULL;
//						}
//					}
//					return LineType.FLUX;
					for (int i = 0; i < rps.length; i++) {
						if (rps[i] instanceof Reactant && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.REACTANT;
				}
				case Shape.ATTACH_CENTER: {
					for (int i = 0; i < rps.length; i++) {
						if (rps[i] instanceof Catalyst && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.CATALYST;
				}
				case Shape.ATTACH_RIGHT: {
					for (int i = 0; i < rps.length; i++) {
//						if ((rps[i] instanceof Reactant || rps[i] instanceof Product) && rps[i].getSpeciesContext() == speciesContext) {
//							return LineType.NULL;
//						}
//					}
//					return LineType.FLUX;
						if (rps[i] instanceof Product && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.PRODUCT;
				}
				}
			}
		}
		return LineType.NULL;
	}

	private LineType getLineTypeFromDirection(Shape startingShape, Point worldPoint) throws Exception {
		Shape mouseOverShape = getReactionCartoon().pickWorld(worldPoint);
		if (mouseOverShape instanceof ReactionStepShape){
			if (startingShape instanceof SpeciesContextShape){
				SpeciesContext speciesContext = (SpeciesContext)startingShape.getModelObject();
				// check if the ReactionStep already has a Product for this SpeciesContext
				ReactionStep reactionStep = (ReactionStep)mouseOverShape.getModelObject();
				ReactionParticipant[] rps = reactionStep.getReactionParticipants();
				if ((mouseOverShape instanceof SimpleReactionShape) || (mouseOverShape instanceof FluxReactionShape)){
					for (int i = 0; i < rps.length; i++){
						if (rps[i] instanceof Reactant && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.REACTANT;
						}
//				else if (mouseOverShape instanceof FluxReactionShape){
//					for (int i = 0; i < rps.length; i++){
//						if ((rps[i] instanceof Reactant || rps[i] instanceof Product) && rps[i].getSpeciesContext() == speciesContext) {
//							return LineType.NULL;
//						}
//					}
//					return LineType.FLUX;
//				}
					}
		}else if (mouseOverShape instanceof SpeciesContextShape){
			SpeciesContext speciesContext = (SpeciesContext)mouseOverShape.getModelObject();
			if (startingShape instanceof SpeciesContextShape){
				return LineType.PRODUCT;  // straight from one species to another ... will create a reaction upon release
			}else if (startingShape instanceof ReactionStepShape){
				ReactionStep reactionStep = (ReactionStep)startingShape.getModelObject();
				ReactionParticipant[] rps = reactionStep.getReactionParticipants();
//				if (reactionStep instanceof FluxReaction){
//					for (int i = 0; i < rps.length; i++){
//						if ((rps[i] instanceof Reactant || rps[i] instanceof Product) && rps[i].getSpeciesContext() == speciesContext) {
//							return LineType.NULL;
//						}
//					}
//				} else 
				if (reactionStep instanceof SimpleReaction || reactionStep instanceof FluxReaction){
					for (int i = 0; i < rps.length; i++){
						if (rps[i] instanceof Reactant && rps[i].getSpeciesContext() == speciesContext) {
							return LineType.NULL;
						}
					}
					return LineType.REACTANT;
				}
			}
		}
		return LineType.NULL;
	}
	
	public ReactionCartoon getReactionCartoon() {
		return reactionCartoon;
	}

	private ReactionStep[] getSelectedReactionStepArray() {
		List<Shape> allSelectedShapes = getReactionCartoon().getSelectedShapes();
		if (allSelectedShapes != null && allSelectedShapes.size() > 0) {
			List<ReactionStep> rxStepsArr = new ArrayList<>();
			for (int i = 0; i < allSelectedShapes.size(); i += 1) {
				if (allSelectedShapes.get(i).getModelObject() instanceof ReactionStep){
					rxStepsArr.add((ReactionStep) allSelectedShapes.get(i).getModelObject());
				}
			}
			return (rxStepsArr.size()==0?null:rxStepsArr.toArray(new ReactionStep[0]));
		}
		return null;
	}
	private SpeciesContext[] getSelectedSpeciesContextArray() {
		List<Shape> allSelectedShapes = getReactionCartoon().getSelectedShapes();
		if (allSelectedShapes != null && allSelectedShapes.size() > 0) {
			List<SpeciesContext> speciesContextArr = new ArrayList<>();
			for (int i = 0; i < allSelectedShapes.size(); i += 1) {
				if (allSelectedShapes.get(i).getModelObject() instanceof SpeciesContext){
					speciesContextArr.add((SpeciesContext) allSelectedShapes.get(i).getModelObject());
				}
			}
			return (speciesContextArr.size()==0?null:speciesContextArr.toArray(new SpeciesContext[0]));
		}
		return null;
	}
	private ReactionParticipant[] getSelectedReactionParticipantArray() {
		List<Shape> allSelectedShapes = getReactionCartoon().getSelectedShapes();
		if (allSelectedShapes != null && allSelectedShapes.size() > 0) {
			List<ReactionParticipant> reactionParticipantArr = new ArrayList<>();
			for (int i = 0; i < allSelectedShapes.size(); i += 1) {
				if (allSelectedShapes.get(i).getModelObject() instanceof ReactionParticipant){
					reactionParticipantArr.add((ReactionParticipant) allSelectedShapes.get(i).getModelObject());
				}
			}
			return (reactionParticipantArr.size()==0?null:reactionParticipantArr.toArray(new ReactionParticipant[0]));
		}
		return null;
	}
	// -------------------------------------------------------------------------------------
	private RuleParticipantSignature[] getSelectedRuleParticipantsArray() {
		List<Shape> allSelectedShapes = getReactionCartoon().getSelectedShapes();
		if (allSelectedShapes != null && allSelectedShapes.size() > 0) {
			List<RuleParticipantSignature> rxStepsArr = new ArrayList<>();
			for (int i = 0; i < allSelectedShapes.size(); i += 1) {
				if (allSelectedShapes.get(i).getModelObject() instanceof RuleParticipantSignature){
					rxStepsArr.add((RuleParticipantSignature) allSelectedShapes.get(i).getModelObject());
				}
			}
			return (rxStepsArr.size()==0?null:rxStepsArr.toArray(new RuleParticipantSignature[0]));
		}
		return null;
	}
	private ReactionRule[] getSelectedReactionRuleArray() {
		List<Shape> allSelectedShapes = getReactionCartoon().getSelectedShapes();
		if (allSelectedShapes != null && allSelectedShapes.size() > 0) {
			List<ReactionRule> rxStepsArr = new ArrayList<>();
			for (int i = 0; i < allSelectedShapes.size(); i += 1) {
				if (allSelectedShapes.get(i).getModelObject() instanceof ReactionRule){
					rxStepsArr.add((ReactionRule) allSelectedShapes.get(i).getModelObject());
				}
			}
			return (rxStepsArr.size()==0?null:rxStepsArr.toArray(new ReactionRule[0]));
		}
		return null;
	}
	private Structure[] getSelectedStructuresArray(ReactionRule[] rrArray, ReactionStep[] rsArray, 
			SpeciesContext[] scArray, MolecularType[] mtArray) {
		// returns the structures where the species, reactions, rules and their participants are located
		Set<Structure> fSet = new HashSet<>();
		if(rrArray != null) {
			for(ReactionRule rr : rrArray) {
				fSet.add(rr.getStructure());
				for(ReactionRuleParticipant p : rr.getReactionRuleParticipants()) {
					fSet.add(p.getStructure());
				}
			}
		}
		if(rsArray != null) {
			for(ReactionStep rs : rsArray) {
				fSet.add(rs.getStructure());
				for(ReactionParticipant p : rs.getReactionParticipants()) {
					fSet.add(p.getStructure());
				}
			}
		}
		if(scArray != null) {
			for(SpeciesContext sc : scArray) {
				fSet.add(sc.getStructure());
			}
		}
		if(mtArray != null) {
			for(MolecularType mt : mtArray) {
				fSet.addAll(mt.getAnchors());
			}
		}
		return (fSet.size()==0 ? null : fSet.toArray(new Structure[0]));
	}
	private MolecularType[] getSelectedMolecularTypeArray(ReactionRule[] rrArray, ReactionStep[] rsArray, SpeciesContext[] scArray) {
		// returns the molecules mentioned within the rules, and species contexts (if they have species patterns)
		Set<MolecularType> mtSet = new HashSet<>();
		if(rrArray != null) {
			for(ReactionRule rr : rrArray) {
				for(ReactionRuleParticipant p : rr.getReactionRuleParticipants()) {
					SpeciesPattern sp = p.getSpeciesPattern();
					for(MolecularTypePattern mtp : sp.getMolecularTypePatterns()) {
						mtSet.add(mtp.getMolecularType());
					}
				}
			}
		}
		if(rsArray != null) {
			for(ReactionStep rs : rsArray) {	// the reaction participants may have species patterns
				for(ReactionParticipant p : rs.getReactionParticipants()) {
					if(p.getSpeciesContext().hasSpeciesPattern()) {
						SpeciesPattern sp = p.getSpeciesContext().getSpeciesPattern();
						for(MolecularTypePattern mtp : sp.getMolecularTypePatterns()) {
							mtSet.add(mtp.getMolecularType());
						}
					}
				}
			}
		}
		if(scArray != null) {
			for(SpeciesContext sc : scArray) {
				if(sc.hasSpeciesPattern()) {
					SpeciesPattern sp = sc.getSpeciesPattern();
					for(MolecularTypePattern mtp : sp.getMolecularTypePatterns()) {
						mtSet.add(mtp.getMolecularType());
					}
				}
			}
		}
		return (mtSet.size()==0 ? null : mtSet.toArray(new MolecularType[0]));
	}

	public void layout(String layoutName) throws Exception {
		layout(layoutName,true);
	}
	public void layout(String layoutName,boolean bWarn) throws Exception {
		System.out.println(layoutName);
		//-----Turn off user forced reaction diagram structure order
		if(getReactionCartoon().getStructureSuite() instanceof AllStructureSuite){
			AllStructureSuite allStructureSuite = ((AllStructureSuite)getReactionCartoon().getStructureSuite());
			if(allStructureSuite.getModelStructureOrder()){
				//make auto-sort
				allStructureSuite.setModelStructureOrder(false);
				//get auto-sorted structures
				List<Structure> autoSortedStructures = allStructureSuite.getStructures();
				ArrayList<Diagram> newDiagramOrderList = new ArrayList<Diagram>();
				for(Structure structure:autoSortedStructures){
					newDiagramOrderList.add(getModel().getDiagram(structure));
				}
				Diagram[] autosortDiagramOrder = newDiagramOrderList.toArray(new Diagram[0]);
				if(bWarn && autoSortedStructures.size() > 1) {	// no point in warning if there's just one structure
					final String OK = "OK";
					String response = DialogUtils.showWarningDialog(getGraphPane(), "Re-organizing species/reaction display positions...", new String[] {OK,"Cancel"},OK);
					if(response != null &&  response.equals(OK)) {
						//getModel().setDiagrams(autosortDiagramOrder);
						allStructureSuite.setModelStructureOrder(true);
					} else {
						allStructureSuite.setModelStructureOrder(true);
						return;
					}
				} else {
					getModel().setDiagrams(autosortDiagramOrder);
				}
			}
		}
		//-----
		GraphLayoutTasks.dispatchTasks(getGraphPane(), graphEmbeddingManager, this, layoutName);
	}

	@Override
	protected void menuAction(Shape shape, String menuAction) {
		if (shape == null) {
			return;
		}
		if (menuAction.equals(CartoonToolMiscActions.Properties.MENU_ACTION)) {
			if (shape instanceof FluxReactionShape) {
//				showFluxReactionPropertiesDialog((FluxReactionShape) shape);
			} else if (shape instanceof SimpleReactionShape) {
//				showSimpleReactionPropertiesDialog((SimpleReactionShape) shape);
			} else if (shape instanceof ReactantShape) {
//				Point locationOnScreen = shape.getSpaceManager().getAbsLoc();
//				Point graphPaneLocation = getGraphPane().getLocationOnScreen();
//				locationOnScreen.translate(graphPaneLocation.x,
//						graphPaneLocation.y);
//				showReactantPropertiesDialog((ReactantShape) shape,
//						locationOnScreen);
			} else if (shape instanceof ProductShape) {
//				Point locationOnScreen = shape.getSpaceManager().getAbsLoc();
//				Point graphPaneLocation = getGraphPane().getLocationOnScreen();
//				locationOnScreen.translate(graphPaneLocation.x,
//						graphPaneLocation.y);
//				showProductPropertiesDialog((ProductShape) shape,
//						locationOnScreen);
			} else if (shape instanceof SpeciesContextShape) {
//				showEditSpeciesDialog(getGraphPane(), getReactionCartoon()
//						.getModel(), ((SpeciesContextShape) shape)
//						.getSpeciesContext());
			} else if (shape instanceof ReactionContainerShape) {
//				ReactionContainerShape rcs = (ReactionContainerShape) shape;
//				if (rcs.getStructure() instanceof Feature) {
//					//
//					// showFeaturePropertyDialog is invoked in two modes:
//					//
//					// 1) parent!=null and child==null
//					// upon ok, it adds a new feature to the supplied parent.
//					//
//					// 2) parent==null and child!=null
//					// upon ok, edits the feature name
//					//
//					showFeaturePropertiesDialog(getGraphPane(),
//							(getReactionCartoon().getModel() == null ? null
//									: getReactionCartoon().getModel()), null,
//							(Feature) rcs.getStructure());
//				} else if (rcs.getStructure() instanceof Membrane) {
//					showMembranePropertiesDialog(getGraphPane(), (Membrane) rcs
//							.getStructure());
//				}
			}

		} else if (menuAction.equals(CartoonToolMiscActions.AddSpecies.MENU_ACTION)) {
			if (shape instanceof ReactionContainerShape) {
				getGraphModel().deselectShape(shape);
//				showCreateSpeciesContextDialog(getGraphPane(),
//						getReactionCartoon().getModel(),
//						((ReactionContainerShape) shape).getStructure(), null);
				SpeciesContext speciesContext = getReactionCartoon().getModel().createSpeciesContext(((ReactionContainerShape) shape).getStructure());
				getGraphModel().select(speciesContext);
			}
		} else if (menuAction.equals(CartoonToolEditActions.Copy.MENU_ACTION)) {
			if (shape instanceof SpeciesContextShape
					|| shape instanceof ReactionStepShape
					|| shape instanceof RuleParticipantSignatureDiagramShape	// rule participants whose rule is not selected won't
																				// be copied since standalone they are meaningless
					|| shape instanceof ReactionRuleDiagramShape) {
				SpeciesContext[] spArray = getSelectedSpeciesContextArray();
				ReactionStep[] rsArray = getSelectedReactionStepArray();
				ReactionRule[] rrArray = getSelectedReactionRuleArray();
				MolecularType[] mtArray = getSelectedMolecularTypeArray(rrArray, rsArray, spArray);
				Structure[] structArray = getSelectedStructuresArray(rrArray, rsArray, spArray, mtArray);
				Structure fromStruct = null;
				ReactionContainerShape rcs = null;
				Shape parentShape =  shape.getParent();
				if(parentShape instanceof ReactionContainerShape) {
					rcs = (ReactionContainerShape)parentShape;
					fromStruct = rcs.getStructure();
				}
				ReactionSpeciesCopy reactionSpeciesCopy = new ReactionSpeciesCopy(spArray, rsArray, rrArray, mtArray, fromStruct, structArray);
				VCellTransferable.sendToClipboard(reactionSpeciesCopy);
			}
		} else if (/*menuAction.equals(CartoonToolEditActions.Paste.MENU_ACTION)
				|| */menuAction.equals(CartoonToolEditActions.PasteNew.MENU_ACTION)) {
			if (shape instanceof ReactionContainerShape) {
				pasteReactionsAndSpecies(getGraphPane().getRootPane(),((ReactionContainerShape) shape).getStructure());
			}
		} else if (menuAction.equals(CartoonToolEditActions.Delete.MENU_ACTION)) {
			try {
				if(getGraphModel().getSelectedShape() instanceof ReactionContainerShape && menuAction.equals(CartoonToolEditActions.Delete.MENU_ACTION)){
					getModel().removeStructure(((ReactionContainerShape)getGraphModel().getSelectedShape()).getStructure(), false);
					return;
				}
				if (getSelectedReactionStepArray()!=null || getSelectedSpeciesContextArray()!=null) {
					deleteReactionsAndSpecies(getGraphPane(),getSelectedReactionStepArray(),getSelectedSpeciesContextArray());
				}
				if (getSelectedReactionParticipantArray() != null && menuAction.equals(CartoonToolEditActions.Delete.MENU_ACTION)) {
					ReactionParticipant[] reactionParticipantArr = getSelectedReactionParticipantArray();
					if(ReactionCartoonTool.checkAllCatalyst(reactionParticipantArr)) {
						DialogUtils.showWarningDialog(getGraphPane(), "Catalysts are determined automatically from the reaction kinetic expression.");
						return;
					}
					String response = DialogUtils.showWarningDialog(getGraphPane(),
							"Delete "+reactionParticipantArr.length+" Reaction Stoichiometries",
							new String[] {RXSPECIES_DELETE,RXSPECIES_CANCEL}, RXSPECIES_CANCEL);
					if(response != null && response.equals(RXSPECIES_DELETE)){
						for (int i = 0; i < reactionParticipantArr.length; i++) {
							if(reactionParticipantArr[i] instanceof Catalyst) {
								continue;	// Catalysts may only be deleted by editing kynetic / proxy parameters
							}
							ReactionStep reactionStep = reactionParticipantArr[i].getReactionStep();
							reactionStep.removeReactionParticipant(reactionParticipantArr[i]);						
						}
					}
				}
			} catch(UserCancelException uce){
				return;
			} catch (PropertyVetoException e) {
				DialogUtils.showErrorDialog(getGraphPane(), e.getMessage());
			} catch (Exception e) {
				DialogUtils.showErrorDialog(getGraphPane(), e.getMessage(), e);
			}

		} else if (menuAction.equals(CartoonToolMiscActions.SearchReactions.MENU_ACTION)) {
			try {
				if (shape instanceof ReactionContainerShape) {
					showReactionBrowserDialog(((ReactionContainerShape) shape).getStructure(), null);
				}
			} catch (Exception e) {
				DialogUtils.showErrorDialog(getGraphPane(), e.getMessage(), e);
			}
		} else if (menuAction.equals(CartoonToolSaveAsImageActions.MenuAction.MENU_ACTION)) {
			try {
				String resType = null;
				if (shape instanceof ReactionContainerShape) {
					showSaveReactionImageDialog();
				}
			} catch (Exception e) {
				e.printStackTrace();
				DialogUtils.showErrorDialog(getGraphPane(), e.getMessage(), e);
			}
		} else if (menuAction.equals(CartoonToolMiscActions.Annotate.MENU_ACTION)) {
			if (shape instanceof ReactionStepShape) {
				// MIRIAMHelper.showMIRIAMAnnotationDialog(((SimpleReactionShape)shape).getReactionStep());
				// System.out.println("Menu action annotate activated...");
				ReactionStep rs = ((ReactionStepShape) shape).getReactionStep();
				VCMetaData vcMetaData = rs.getModel().getVcMetaData();
				try {
					String newAnnotation = DialogUtils.showAnnotationDialog(
							getGraphPane(), vcMetaData.getFreeTextAnnotation(rs));
					vcMetaData.setFreeTextAnnotation(rs, newAnnotation);
				} catch (UtilCancelException e) {
					// Do Nothing
				} catch (Throwable exc) {
					exc.printStackTrace(System.out);
					DialogUtils.showErrorDialog(getGraphPane(),
							"Failed to edit annotation!\n" + exc.getMessage(), exc);
				}
			}
		} else {
			// default action is to ignore
		}

	}

	public static boolean checkAllCatalyst(Object[] reactionParticipantArr) {
		if(reactionParticipantArr == null || reactionParticipantArr.length == 0) {
			return false;
		}
		for (int i = 0; reactionParticipantArr!=null &&  i < reactionParticipantArr.length; i++) {
			if(!(reactionParticipantArr[i] instanceof Catalyst)) {
				return false;
			}
		}
		return true;
	}
	
	private void pasteReactionsAndSpecies(Component requester,Structure pasteToStructure){
		final String RXSPECIES_PASTERX = "Reactions";
		final String RXSPECIES_SPECIES = "Species";
		ReactionSpeciesCopy reactionSpeciesCopy = (ReactionSpeciesCopy) SimpleTransferable.getFromClipboard(VCellTransferable.REACTION_SPECIES_ARRAY_FLAVOR);
		if(reactionSpeciesCopy != null) {
			
			// TODO: here we may want to warn the user about compartment number / type / name mismatch
			// between the source and the destination
			
			String response = null;
			if((reactionSpeciesCopy.getReactStepArr() != null || reactionSpeciesCopy.getReactionRuleArr() != null) && reactionSpeciesCopy.getSpeciesContextArr() != null) {
				String msg = "There are ";
				msg += reactionSpeciesCopy.getSpeciesContextArr().length+" Species and ";
				int rlen = 0;
				if(reactionSpeciesCopy.getReactStepArr() != null) rlen += reactionSpeciesCopy.getReactStepArr().length;
				if(reactionSpeciesCopy.getReactionRuleArr() != null) rlen += reactionSpeciesCopy.getReactionRuleArr().length;
				msg += rlen + " Reactions / Rules on the clipboard, choose which set to paste.";
				response = DialogUtils.showWarningDialog(getGraphPane(),"Choose Species or Reactions to paste", msg,
						new String[] {RXSPECIES_SPECIES,RXSPECIES_PASTERX,RXSPECIES_CANCEL}, RXSPECIES_CANCEL);
				if(response == null || response.equals(RXSPECIES_CANCEL)){
					return;
				}
			}
			if(reactionSpeciesCopy.getSpeciesContextArr() != null && (response==null || response.equals(RXSPECIES_SPECIES))){
				IdentityHashMap<Species, Species> speciesHash = new IdentityHashMap<Species, Species>();
				Vector<BioModelEntityObject> pastedSpeciesContextV = new Vector<BioModelEntityObject>();
				for (int i = 0; i < reactionSpeciesCopy.getSpeciesContextArr().length; i++) {
					String rootSC = speciesContextRootFinder(reactionSpeciesCopy.getSpeciesContextArr()[i]);
					pastedSpeciesContextV.add(pasteSpecies(getGraphPane(), reactionSpeciesCopy.getSpeciesContextArr()[i].getSpecies(), rootSC, getModel(),pasteToStructure,true,speciesHash, null));
					copyRelativePosition(getGraphModel(),reactionSpeciesCopy.getSpeciesContextArr()[i], pastedSpeciesContextV.lastElement());
				}
				ReactionCartoonTool.selectAndSaveDiagram(ReactionCartoonTool.this, pastedSpeciesContextV);
			}
			
			
			if(reactionSpeciesCopy.getReactStepArr() != null && reactionSpeciesCopy.getReactionRuleArr() == null && (response == null || response.equals(RXSPECIES_PASTERX))){
				BioModel bioModel = null;
				try {
					bioModel = findBioModel(requester);
				} catch (Exception e) {
					// TODO Auto-generated catch block
					e.printStackTrace();
					DialogUtils.showErrorDialog(requester, e.getMessage());
					return;
				}
				
				Model modelSource = reactionSpeciesCopy.getReactStepArr()[0].getModel();
				Model modelDest = bioModel.getModel();
				AsynchClientTask[] asynchClientTask = new AsynchClientTask[reactionSpeciesCopy.getReactStepArr().length];
				for(int i=0; i<reactionSpeciesCopy.getReactStepArr().length; i++) {
					final int ii = i;
					AsynchClientTask pasteRXTask = new AsynchClientTask("ProcessingReaction..." + i, AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
						@Override
						public void run(Hashtable<String, Object> hashTable)throws Exception {
				
							ReactionDescription reactionDescription = DBReactionWizardPanel.createReactionDescription(reactionSpeciesCopy.getReactStepArr()[ii], null, reactionSpeciesCopy.getFromStructure().getKey());
							RXParticipantResolverPanel rxParticipantResolverPanel = new RXParticipantResolverPanel();
			//				rxParticipantResolverPanel.setPasteToModel(getModel());
							rxParticipantResolverPanel.setupRX(reactionDescription,getModel(),pasteToStructure);
			//				JDialog j = new JDialog();
			//				j.setModal(true);
			//				j.setAlwaysOnTop(true);
			//				j.getContentPane().add(rxParticipantResolverPanel);
			//				j.pack();
			//				j.setVisible(true);
			//				int result = DialogUtils.showComponentOKCancelDialog(getGraphPane(), rxParticipantResolverPanel, "Assign Reaction elements");
			//				if(result != JOptionPane.OK_OPTION) {
			//					return;
			//				}
							BioCartoonTool.AssignmentHelper assignmentHelper = new BioCartoonTool.AssignmentHelper() {
								@Override
								public JComboBox[] getStructureAssignmentJCB() {
									return rxParticipantResolverPanel.getStructureAssignmentJCB();
								}
								@Override
								public JComboBox[] getSpeciesAssignmentJCB() {
									return rxParticipantResolverPanel.getSpeciesAssignmentJCB();
								}
								@Override
								public ArrayList<JTextField> getFinalNames() {
									// TODO Auto-generated method stub
									return rxParticipantResolverPanel.getFinalNamesJTF();
								}
								@Override
								public Component getParent() {
									return getGraphPane();
								}
								@Override
								public Component getAssignmentInterface() {
									return rxParticipantResolverPanel;
								}
								@Override
								public void close() {
									//Do Nothing
								}
							};

							BioCartoonTool.pasteReactionSteps(requester, ReactionCartoonTool.this, reactionDescription,
									modelSource, reactionSpeciesCopy.getFromStructure(),reactionSpeciesCopy.getReactStepArr()[ii],
									modelDest, pasteToStructure, assignmentHelper);
						}
					};
					asynchClientTask[i] = pasteRXTask;
				}
				ClientTaskDispatcher.dispatch(requester, new Hashtable<>(), asynchClientTask, false);

			} else if(reactionSpeciesCopy.getReactionRuleArr() != null && (response == null || response.equals(RXSPECIES_PASTERX))){
			
				pasteReactionsAndRules(getGraphPane(), reactionSpeciesCopy, getModel(), pasteToStructure, ReactionCartoonTool.this);
			}
			
			
//					try {
//					for(MolecularType mtOurs : mtNewList) {
//						rbmmcOurs.addMolecularType(mtOurs, false);
//					}
//				} catch (ModelException | PropertyVetoException e) {
//					e.printStackTrace();
//				}
//			
//			// ReactionRules
//			if(reactionSpeciesCopy.getReactionRuleArr() != null) {
//				for(ReactionRule rrTheirs : reactionSpeciesCopy.getReactionRuleArr()) {
//					
//				}
//			}
		}
	}
	
	public static void selectAndSaveDiagram(RXPasteInterface rxPasteInterface,List<BioModelEntityObject> reactionAndSpecies){
		
		rxPasteInterface.getGraphPane().getGraphModel().clearSelection();
		rxPasteInterface.saveDiagram();
		for(BioModelEntityObject rxSpecies:reactionAndSpecies){
			rxPasteInterface.getGraphPane().getGraphModel().select(rxSpecies);
		}
	}
	
	public static void copyRelativePosition(GraphModel graphModel,BioModelEntityObject origEntity,BioModelEntityObject newEntity){
		Shape origEntityShape = graphModel.getShapeFromModelObject(origEntity);
		if(origEntityShape == null){//happens when using BioModel 'Searchable Reactions...'
			return;
		}
		Shape newEntityShape = graphModel.getShapeFromModelObject(newEntity);
		newEntityShape.setRelPos(new Point(origEntityShape.getRelPos()));
		
		//offset if completely overlap another shape
		for(Shape shape:graphModel.getShapes()){
			if(shape.getModelObject() instanceof BioModelEntityObject && shape != newEntityShape){
				if(shape.getRelPos().equals(newEntityShape.getRelPos())){
					newEntityShape.setRelPos(new Point(newEntityShape.getRelX()+5, newEntityShape.getRelY()+5));
					break;
				}
			}
		}
	}
	
	public static String speciesContextRootFinder(SpeciesContext speciesContext){
		String rootSC = speciesContext.getName();
		if(speciesContext.getStructure() != null && speciesContext.getStructure().getName() != null){
			String structSuffix = "_"+speciesContext.getStructure().getName();
			if(speciesContext.getName().endsWith(structSuffix)){
				rootSC = speciesContext.getName().substring(0, speciesContext.getName().length()-structSuffix.length());
			}
		}
		return rootSC;
	}
	
	private static final String RXSPECIES_BACK = "Back";
	private static final String RXSPECIES_CANCEL = "Cancel";
	private static final String RXSPECIES_DELETE = "Delete";
	private static final String RXSPECIES_ERROR = "Error";

	private static TableListResult showDeleteDetails(Component requester,DeleteSpeciesInfo deleteSpeciesInfo,ReactionStep[] reactionStepArr,boolean bShowErrorsOnly){
		if(reactionStepArr != null && reactionStepArr.length == 0){
			reactionStepArr = null;
		}
		String[][] rowData = null;
		String[] columnNames = null;
		String title = null;
		if(reactionStepArr != null){
			Arrays.sort(reactionStepArr, new Comparator<ReactionStep>() {
				@Override
				public int compare(ReactionStep o1, ReactionStep o2) {
					return o1.getName().compareToIgnoreCase(o2.getName());
				}
			});			
		}
		final String OK_TO_DELETE = "ok to delete";
		final String ERROR_IF_DELETE = "ERROR if deleted";
		ArrayList<String[]> errorRows = new ArrayList<String[]>();
		if(deleteSpeciesInfo != null && reactionStepArr != null){
			title = RXSPECIES_DELETE+" Reactions/Species."+(deleteSpeciesInfo.bAnyUnresolvable()?"  User must resolve 'error' Flags to "+RXSPECIES_DELETE+".":"");
			columnNames = new String[] {"Type","Name","Flag","Reference"};
			rowData = new String[deleteSpeciesInfo.getRowData().length+reactionStepArr.length][4];
			final int STATUS_ROW = 2;
			for (int i = 0; i < rowData.length; i++) {
				if(i< reactionStepArr.length){
					rowData[i][0] = "Reaction";
					rowData[i][1] = reactionStepArr[i].getName();
					rowData[i][STATUS_ROW] = OK_TO_DELETE;
					rowData[i][3] = "";
				}else{
					int index = i-reactionStepArr.length;
					rowData[i][0] = "Species";
					rowData[i][1] = deleteSpeciesInfo.getRowData()[index][0];
					rowData[i][STATUS_ROW] = (deleteSpeciesInfo.getRowData()[index][1].equals(RXSPECIES_ERROR)?ERROR_IF_DELETE:OK_TO_DELETE);
					rowData[i][3] = deleteSpeciesInfo.getRowData()[index][2]+" "+deleteSpeciesInfo.getRowData()[index][3];
				}
				if(rowData[i][STATUS_ROW].equals(ERROR_IF_DELETE)){
					errorRows.add(rowData[i]);
				}
			}
		}else if(deleteSpeciesInfo != null && reactionStepArr == null){
			title = RXSPECIES_DELETE+" Species."+(deleteSpeciesInfo.bAnyUnresolvable()?"  User must resolve 'error' Flags to "+RXSPECIES_DELETE+".":"");
			columnNames = new String[] {"Species","Flag","Reference"};
			rowData = new String[deleteSpeciesInfo.getRowData().length][3];
			final int STATUS_ROW = 1;
			for (int i = 0; i < deleteSpeciesInfo.getRowData().length; i++) {
				rowData[i][0] = deleteSpeciesInfo.getRowData()[i][0];
				rowData[i][STATUS_ROW] = (deleteSpeciesInfo.getRowData()[i][1].equals(RXSPECIES_ERROR)?ERROR_IF_DELETE:OK_TO_DELETE);
				rowData[i][2] = deleteSpeciesInfo.getRowData()[i][2]+" "+deleteSpeciesInfo.getRowData()[i][3];				
				if(rowData[i][STATUS_ROW].equals(ERROR_IF_DELETE)){
					errorRows.add(rowData[i]);
				}
			}
		}else if(deleteSpeciesInfo == null && reactionStepArr != null){
			title = RXSPECIES_DELETE+" Reactions.";
			columnNames = new String[] {"Reactions"};
			rowData = new String[reactionStepArr.length][1];
			for (int i = 0; i < reactionStepArr.length; i++) {
				rowData[i][0] = reactionStepArr[i].getName();
			}
		}else{
			throw new IllegalArgumentException("Unknown parameter combo 'showDeleteDetails'.");
		}
		if(bShowErrorsOnly && errorRows.size() > 0){
			rowData = errorRows.toArray(new String[0][]);
		}
		TableListResult tableListResult = DialogUtils.showComponentOptionsTableList(requester, title,columnNames, rowData, null ,null,new String[] {RXSPECIES_BACK},RXSPECIES_BACK,null);
		return tableListResult;
	}
	public static void deleteReactionsAndSpecies(Component requester,ReactionStep[] reactionStepArr,SpeciesContext[] speciesContextArr) throws Exception,UserCancelException{
		if((speciesContextArr == null && reactionStepArr == null) || 
				(reactionStepArr == null && speciesContextArr != null && speciesContextArr.length == 0) ||
				(speciesContextArr == null && reactionStepArr != null && reactionStepArr.length == 0) ||
				(speciesContextArr != null && speciesContextArr.length == 0 && reactionStepArr != null && reactionStepArr.length == 0)){
				return;
		}
		int rxCount = (reactionStepArr!=null?reactionStepArr.length:0);
		int speciesCount = (speciesContextArr!=null?speciesContextArr.length:0);
		boolean bHasBoth = speciesCount > 0 && rxCount > 0;
		
		ReactionCartoon rxCartoon = null;
		if(requester instanceof GraphPane && ((GraphPane)requester).getGraphModel() instanceof ReactionCartoon){
			rxCartoon = (ReactionCartoon)(((GraphPane)requester).getGraphModel());
		}else if(requester instanceof ReactionCartoonEditorPanel){
			rxCartoon = ((ReactionCartoonEditorPanel)requester).getReactionCartoon();
		}else{
			throw new IllegalArgumentException("ReactionCartoonTool.deleteSpeciesContext not implemented for type '"+requester.getClass().getName()+"'");
		}
		DeleteSpeciesInfo deleteSpeciesInfo = null;
		final String DETAILS = "Details...";
		while(true){
			String response = DialogUtils.showWarningDialog(requester,
					RXSPECIES_DELETE+" "+(bHasBoth?"Reactions and Species.":(rxCount > 0?"Reactions.":(speciesCount > 0?"Species.":""))),
					RXSPECIES_DELETE+" "+(bHasBoth?rxCount+" Reactions and "+speciesCount+" Species.":(rxCount > 0?rxCount+" Reactions.":(speciesCount > 0?speciesCount+" Species.":""))),
					new String[] {RXSPECIES_DELETE,DETAILS,RXSPECIES_CANCEL},RXSPECIES_DELETE);
			if(response == null || response.equals(RXSPECIES_CANCEL)){
				throw UserCancelException.CANCEL_GENERIC;
			}
			deleteSpeciesInfo = (deleteSpeciesInfo==null?detailsDeleteSpecies(requester, speciesContextArr,reactionStepArr,rxCartoon):deleteSpeciesInfo);
			if(response.equals(DETAILS)){
				TableListResult tableListResult = showDeleteDetails(requester,deleteSpeciesInfo,reactionStepArr,false);
//				if(!tableListResult.selectedOption.equals(RXSPECIES_BACK)){
//				//if(!tableListResult.selectedOption.equals((bCut?RXSPECIES_CUT:RXSPECIES_DELETE))){
//					throw UserCancelException.CANCEL_GENERIC;
//				}
			}else{
				break;
			}
		}
		if(deleteSpeciesInfo != null){
			for(Boolean errors:deleteSpeciesInfo.getbUnresolvableHashMap().values()){
				if(errors){
					while(true){
						String response = DialogUtils.showWarningDialog(requester, "Error warning.",
							"Warning: 1 or more SpeciesContexts have Model references that could cause Model corruption if "+RXSPECIES_DELETE+".", new String[] {DETAILS,RXSPECIES_CANCEL},DETAILS);
						if(response == null || response.equals(RXSPECIES_CANCEL)){
							throw UserCancelException.CANCEL_GENERIC;
						}
						showDeleteDetails(requester,deleteSpeciesInfo,reactionStepArr,true);
					}
				}
			}
		}

		if(reactionStepArr != null){
			for (int i = 0; i < reactionStepArr.length; i += 1) {
				rxCartoon.getModel().removeReactionStep(reactionStepArr[i]);
			}
		}
		
		if(deleteSpeciesInfo != null){
			//remove all ReactionParticipants ("lines" between reaction and species in "Reaction Diagram") that have this speciesContext before deleting SpeciesContext
			for (SpeciesContext objSpeciesContext:deleteSpeciesInfo.getRxPartHashMap().keySet()) {
				if(deleteSpeciesInfo.getbUnresolvableHashMap().get(objSpeciesContext)){
					continue;
				}
				Iterator<ReactionParticipant> iterRxPart = deleteSpeciesInfo.getRxPartHashMap().get(objSpeciesContext).iterator();
				while(iterRxPart.hasNext()){
					ReactionParticipant objRxPart = iterRxPart.next();
					if(rxCartoon.getObjects().contains(objRxPart)){//Reaction delete may have already removed
						objRxPart.getReactionStep().removeReactionParticipant(objRxPart);
					}
				}
			}					
			//remove the SpeciesContext
			for (int i = 0; i < speciesContextArr.length; i++) {
				if(deleteSpeciesInfo.getbUnresolvableHashMap().get(speciesContextArr[i])){
					continue;
				}
				if(rxCartoon.getObjects().contains(speciesContextArr[i])){//Reaction delete may have already removed
					rxCartoon.getModel().removeSpeciesContext(speciesContextArr[i]);
				}
			}
		}
	}
	
	private static class DeleteSpeciesInfo{
		private HashMap<SpeciesContext,HashSet<ReactionParticipant>> rxPartHashMap;
		private HashMap<SpeciesContext, Boolean> bUnresolvableHashMap;
		private String[][] rowData;
		public DeleteSpeciesInfo(
				HashMap<SpeciesContext, HashSet<ReactionParticipant>> rxPartHashMap,
				HashMap<SpeciesContext, Boolean> bUnresolvableHashMap,
				String[][] rowData) {
			this.rxPartHashMap = rxPartHashMap;
			this.bUnresolvableHashMap = bUnresolvableHashMap;
			this.rowData = rowData;
		}
		public HashMap<SpeciesContext, HashSet<ReactionParticipant>> getRxPartHashMap() {
			return rxPartHashMap;
		}
		public HashMap<SpeciesContext, Boolean> getbUnresolvableHashMap() {
			return bUnresolvableHashMap;
		}
		public String[][] getRowData(){
			return rowData;
		}
		public boolean bAllUnresolvable(){
			for(Boolean bUnresolvable:bUnresolvableHashMap.values()){
				if(!bUnresolvable){
					return false;
				}
			}
			return true;
		}
		public boolean bAnyUnresolvable(){
			for(Boolean bUnresolvable:bUnresolvableHashMap.values()){
				if(bUnresolvable){
					return true;
				}
			}
			return false;
		}
		public boolean hasReactionParticipant(ReactionParticipant reactionParticipant){
			for(HashSet<ReactionParticipant> rxPartHash:rxPartHashMap.values()){
				if(rxPartHash.contains(reactionParticipant)){
					return true;
				}
			}
			return false;
		}
	}
	private static DeleteSpeciesInfo detailsDeleteSpecies(Component requester,SpeciesContext[] speciesContextArr,ReactionStep[] toBeDeletedReactStepArr,ReactionCartoon rxCartoon) throws Exception,UserCancelException{
		if(speciesContextArr == null || speciesContextArr.length == 0){return null;}
		//Warn user that there may be some BioModel components that reference speciesContext to be removed
		//Get ReactionParticipant list
		Collection<Shape> rxPartColl = rxCartoon.getShapes();
		HashMap<SpeciesContext,HashSet<ReactionParticipant>> rxPartHashMap = new HashMap<SpeciesContext,HashSet<ReactionParticipant>>();
		for (Shape objShape:rxPartColl) {
			if(objShape instanceof ReactionParticipantShape){
				ReactionParticipant objReactionParticipant = ((ReactionParticipantShape)objShape).getReactionParticipant();
				if(Arrays.asList(speciesContextArr).contains(objReactionParticipant.getSpeciesContext())){
					if(!rxPartHashMap.containsKey(objReactionParticipant.getSpeciesContext())){
						rxPartHashMap.put(objReactionParticipant.getSpeciesContext(), new HashSet<ReactionParticipant>());
					}
					if(!rxPartHashMap.get(objReactionParticipant.getSpeciesContext()).contains(objReactionParticipant)){
						rxPartHashMap.get(objReactionParticipant.getSpeciesContext()).add(objReactionParticipant);
					}
				}
			}
		}
		int reactionParticipantCount = 0;
		for(HashSet<ReactionParticipant> objReactPart:rxPartHashMap.values()){
			reactionParticipantCount+= objReactPart.size();
		}
		BioModel bioModel = findBioModel(requester);
		HashMap<SpeciesContext,HashSet<SymbolTableEntry>> referencingSymbolsHashMap = new HashMap<SpeciesContext,HashSet<SymbolTableEntry>>();
		for (int i = 0; i < speciesContextArr.length; i++) {
			List<SymbolTableEntry> referencingSymbolsList = bioModel.findReferences(speciesContextArr[i]);
			if(referencingSymbolsList != null && referencingSymbolsList.size() > 0){
				if(!referencingSymbolsHashMap.containsKey(speciesContextArr[i])){
					referencingSymbolsHashMap.put(speciesContextArr[i], new HashSet<SymbolTableEntry>());
				}
				referencingSymbolsHashMap.get(speciesContextArr[i]).addAll(referencingSymbolsList);
			}
		}
		int referencingSymbolsCount = 0;
		for(HashSet<SymbolTableEntry> objSimTableEntry:referencingSymbolsHashMap.values()){
			referencingSymbolsCount+= objSimTableEntry.size();
		}
		//Warn user about delete
		
		
		HashMap<SpeciesContext, Boolean> bUnresolvableHashMap = new HashMap<SpeciesContext, Boolean>();
		for (int i = 0; i < speciesContextArr.length; i++) {
			bUnresolvableHashMap.put(speciesContextArr[i], Boolean.FALSE);
		}
		String[][] rowData = null;
		if(rxPartHashMap.size() == 0 && referencingSymbolsHashMap.size() == 0){
			rowData = new String[speciesContextArr.length][4];
			for (int i = 0; i < speciesContextArr.length; i++) {
				rowData[i][0] = speciesContextArr[i].getName();
				rowData[i][1] = "";
				rowData[i][2] = "";
				rowData[i][3] = "";
			}
			Arrays.sort(rowData, new Comparator<String[]>() {
				@Override
				public int compare(String[] o1, String[] o2) {
					return o1[0].compareToIgnoreCase(o2[0]);
				}
			});
		}else{
			//find SpeciesContext that had no reference warnings
			Vector<SpeciesContext> speciesContextNoReferences = new Vector<SpeciesContext>();
			for (int i = 0; i < speciesContextArr.length; i++) {
				if(!rxPartHashMap.containsKey(speciesContextArr[i]) && !referencingSymbolsHashMap.containsKey(speciesContextArr[i])){
					speciesContextNoReferences.add(speciesContextArr[i]);
				}
			}
			rowData = new String[reactionParticipantCount+referencingSymbolsCount+speciesContextNoReferences.size()][4];
			int count = 0;
			for(SpeciesContext objSpeciesContext:speciesContextNoReferences){
				rowData[count][0] = objSpeciesContext.getName();
				rowData[count][1] = "";
				rowData[count][2] = "";
				rowData[count][3] = "";
				count++;
			}
			for (SpeciesContext objSpeciesContext:rxPartHashMap.keySet()) {
				Iterator<ReactionParticipant> iterRxPart = rxPartHashMap.get(objSpeciesContext).iterator();
				while(iterRxPart.hasNext()){
					rowData[count][0] = objSpeciesContext.getName();
					rowData[count][1] = "";
					rowData[count][2] = "Reaction Diagram stoichiometry '"+iterRxPart.next().getReactionStep().getName()+"'";
					rowData[count][3] = "";
					count++;
				}
			}
			for (SpeciesContext objSpeciesContext:referencingSymbolsHashMap.keySet()) {
				Iterator<SymbolTableEntry> iterSymbolTableEntry = referencingSymbolsHashMap.get(objSpeciesContext).iterator();
				while(iterSymbolTableEntry.hasNext()){
					rowData[count][0] = objSpeciesContext.getName();
					rowData[count][1] = "";
					SymbolTableEntry objSymbolTableEntry = iterSymbolTableEntry.next();
					boolean bKineticsParameter = objSymbolTableEntry instanceof KineticsParameter;
					if(bKineticsParameter){
						KineticsParameter kp = (KineticsParameter)objSymbolTableEntry;
						boolean isOK = kp.isRegenerated();
						for (int i = 0; toBeDeletedReactStepArr != null && i < toBeDeletedReactStepArr.length; i++) {
							if(toBeDeletedReactStepArr[i] == kp.getKinetics().getReactionStep()){
								//OK to delete this Speciescontext if were deleting the reaction that contained the reference
								isOK = true;
							}
						}
						rowData[count][1] = (isOK?"":RXSPECIES_ERROR);
						bUnresolvableHashMap.put(objSpeciesContext, bUnresolvableHashMap.get(objSpeciesContext) || !isOK);
					}
					boolean bReaction = objSymbolTableEntry.getNameScope() instanceof ReactionNameScope;
					rowData[count][2] = (bReaction?"Reaction":objSymbolTableEntry.getNameScope().getClass().getName())+"( "+objSymbolTableEntry.getNameScope().getName()+" )";
					rowData[count][3] = (bKineticsParameter?"Parameter":objSymbolTableEntry.getClass().getName())+"( "+objSymbolTableEntry.getName()+" )";
					count++;
				}
			}
//			for (SymbolTableEntry referencingSTE : referencingSymbols) {
//				System.out.println("REFERENCE   "+referencingSTE.getClass().getName()+"("+referencingSTE.getName()+") nameScope "+referencingSTE.getNameScope().getClass().getName()+"("+referencingSTE.getNameScope().getName()+")");
//			}
			Arrays.sort(rowData, new Comparator<String[]>() {
				@Override
				public int compare(String[] o1, String[] o2) {
					return o1[0].compareToIgnoreCase(o2[0]);
				}
			});
		}
		if(rowData == null || rowData.length == 0){
			return null;
		}
		return new DeleteSpeciesInfo(rxPartHashMap, bUnresolvableHashMap,rowData);

	}

	private static BioModel findBioModel(Component requester) throws Exception {
		BioModelEditor bioModelEditor = (BioModelEditor) GeneralGuiUtils.findTypeParentOfComponent(requester, BioModelEditor.class);
		if(bioModelEditor == null){
			DocumentWindow documentWindow = (DocumentWindow)GeneralGuiUtils.findTypeParentOfComponent(requester, DocumentWindow.class);
			if(documentWindow == null || !(documentWindow.getTopLevelWindowManager() instanceof BioModelWindowManager)) {
				throw new Exception("Can't find BioModel from "+requester.getClass().getName());
			}
			return ((BioModelWindowManager)documentWindow.getTopLevelWindowManager()).getBioModel();
		}
		return bioModelEditor.getBioModelWindowManager().getVCDocument();
	}
	
	private int getDragDistanceSquared() {
		if(startPointWorld == null || endPointWorld == null) { return 0; }
		int dx = endPointWorld.x - startPointWorld.x;
		int dy = endPointWorld.y - startPointWorld.y;
		return dx*dx + dy*dy;
	}
	
	private MouseAdapter myStopEditAdapter = new MouseAdapter() {
		@Override
		public void mouseExited(MouseEvent e) {
			super.mouseExited(e);
			if(ReactionCartoonTool.this.getGraphPane().getComponentCount() == 0){
				return;
			}
			Component editcomponent = ReactionCartoonTool.this.getGraphPane().getComponent(0);
			MouseEvent newEvent = 
				SwingUtilities.convertMouseEvent(ReactionCartoonTool.this.getGraphPane(), e, editcomponent);

			if(newEvent.getX() >= 0 && newEvent.getY() >= 0 && newEvent.getX() < (editcomponent.getWidth()) && newEvent.getY() < (editcomponent.getHeight())){
				return;
			}
			stopEditing();
		}
	};
	
	private GraphListener myGraphListener = new GraphListener() {
		@Override
		public void graphChanged(GraphEvent event) {
			stopEditing();
		}
	};
	
	private void stopEditing(){
		getGraphPane().removeMouseListener(myStopEditAdapter);
		getGraphModel().removeGraphListener(myGraphListener);
		getGraphPane().requestFocus();
		if(getGraphPane().getComponentCount() > 0){
			getGraphPane().remove(0);
		}
		getGraphPane().validate();
		getGraphPane().repaint();
	}
	private void editInPlace(final Shape selectedShape,Point worldPoint){
		if(getGraphPane().getComponentCount() > 0){//remove any existing editor
			getGraphPane().remove(0);
		}
		Rectangle labelOutline = null;
		//What kind of thing is being edited
		if(selectedShape instanceof ReactionContainerShape){
			labelOutline = ((ReactionContainerShape)selectedShape).getLabelOutline(selectedShape.getAbsX(),selectedShape.getAbsY());
			if(!labelOutline.contains(worldPoint)){
				return;
			}
		}else if(selectedShape instanceof SpeciesContextShape){
			labelOutline = ((SpeciesContextShape)selectedShape).getLabelOutline(selectedShape.getAbsX(),selectedShape.getAbsY());
		}else if(selectedShape instanceof SimpleReactionShape){
			labelOutline = ((SimpleReactionShape)selectedShape).getLabelOutline(selectedShape.getAbsX(),selectedShape.getAbsY());
		}else if(selectedShape instanceof FluxReactionShape){
			labelOutline = ((FluxReactionShape)selectedShape).getLabelOutline(selectedShape.getAbsX(),selectedShape.getAbsY());
		}else if(selectedShape instanceof ReactionRuleDiagramShape){
			labelOutline = ((ReactionRuleDiagramShape)selectedShape).getLabelOutline(selectedShape.getAbsX(),selectedShape.getAbsY());
		}else{
			return;
		}
		//Add press 'Enter' action, 'Escape' action, editor gets focus and mouse 'Exit' parent action
		if(true){
			final JTextField jTextField = new JTextField(selectedShape.getLabel());
			jTextField.addActionListener(new ActionListener() {
				@Override
				public void actionPerformed(ActionEvent e) {
					try{
						//Type specific edit actions
						if(selectedShape instanceof ReactionContainerShape){
							((ReactionContainerShape)selectedShape).getStructure().setName(jTextField.getText(),true);
						}else if(selectedShape instanceof SpeciesContextShape){
							((SpeciesContextShape)selectedShape).getSpeciesContext().setName(jTextField.getText());
						}else if(selectedShape instanceof SimpleReactionShape){
							((SimpleReactionShape)selectedShape).getReactionStep().setName(jTextField.getText());
						}else if(selectedShape instanceof FluxReactionShape){
							((FluxReactionShape)selectedShape).getReactionStep().setName(jTextField.getText());
						}else if(selectedShape instanceof ReactionRuleDiagramShape){
							((ReactionRuleDiagramShape)selectedShape).getReactionRule().setName(jTextField.getText());
						}
					}catch(Exception e2){
						e2.printStackTrace();
						DialogUtils.showErrorDialog(ReactionCartoonTool.this.getGraphPane(), e2.getMessage());
					}
					stopEditing();
				}
			});
			ReactionCartoonTool.this.getGraphPane().removeMouseListener(myStopEditAdapter);//just to be sure
			ReactionCartoonTool.this.getGraphPane().addMouseListener(myStopEditAdapter);
			
			getGraphModel().removeGraphListener(myGraphListener);
			getGraphModel().addGraphListener(myGraphListener);
			
			InputMap im = jTextField.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
	        ActionMap am = jTextField.getActionMap();
	        im.put(KeyStroke.getKeyStroke("ESCAPE"), "cancelChange");
	        am.put("cancelChange", new AbstractAction() {
				@Override
				public void actionPerformed(ActionEvent e) {
					stopEditing();
				}
			});
	        GraphResizeManager grm = getGraphModel().getResizeManager();
			jTextField.setBounds((int)grm.zoom(labelOutline.x),(int)grm.zoom(labelOutline.y),Math.max((int)grm.zoom(labelOutline.width+2),100), Math.max((int)grm.zoom(labelOutline.height+2),20));
			getGraphPane().add(jTextField);
			getGraphPane().validate();
			jTextField.requestFocus();
		}
		return;

	}

	@Override
	public void mouseClicked(MouseEvent event) {
		Point screenPoint = new Point(event.getX(), event.getY());
		Point worldPoint = screenToWorld(screenPoint);

		try {
			if(event.getButton() != MouseEvent.BUTTON1){
				return;
			}
			switch (mode) {
			case SELECT: {
				if (event.getClickCount() == 2) {
					final Shape selectedShape = getReactionCartoon().getSelectedShape();
					if(	selectedShape instanceof ReactionContainerShape ||
						selectedShape instanceof SpeciesContextShape ||
						selectedShape instanceof SimpleReactionShape ||
						selectedShape instanceof FluxReactionShape ||
						selectedShape instanceof ReactionRuleDiagramShape ||
						selectedShape instanceof RuleParticipantSignatureDiagramShape){
						editInPlace(selectedShape,worldPoint);
					}
					if (selectedShape != null) {
						menuAction(selectedShape, CartoonToolMiscActions.Properties.MENU_ACTION);
					}
				}
				break;
			}
			case STEP: {
				Shape pickedShape = getReactionCartoon().pickWorld(worldPoint);

				if (pickedShape instanceof ReactionContainerShape) {
					Structure structure = ((ReactionContainerShape) pickedShape).getStructure();
					if (getReactionCartoon().getStructureSuite().areReactionsShownFor(structure)) {
						ReactionStep reactionStep = getReactionCartoon().getModel().createSimpleReaction(structure);
						positionShapeForObject(structure, reactionStep, worldPoint);
						saveDiagram();
					}
				}
				break;
			}
			case FLUX: {
				Shape pickedShape = getReactionCartoon().pickWorld(worldPoint);

				if (pickedShape instanceof ReactionContainerShape) {
					Structure structure = ((ReactionContainerShape) pickedShape)
							.getStructure();
					if (structure instanceof Membrane) {
						Membrane membrane = (Membrane) structure;
						FluxReaction fluxReaction = getReactionCartoon().getModel().createFluxReaction(membrane);
						ReactionStepShape frShape = (ReactionStepShape) 
							getReactionCartoon().getShapeFromModelObject(fluxReaction);
						Point parentLocation = frShape.getParent().getSpaceManager().getAbsLoc();
						frShape.getSpaceManager().setRelPos(worldPoint.x - parentLocation.x, 
						worldPoint.y - parentLocation.y);
						saveDiagram();
						// setMode(SELECT_MODE);
					} else {
						// setMode(SELECT_MODE);
						// throw new Exception("fluxes only applicable to membranes");
					}
				}
				break;
			}
			case SPECIES: {
				Shape pickedShape = getReactionCartoon().pickWorld(worldPoint);	
				if (pickedShape instanceof ReactionContainerShape){
					SpeciesContext speciesContext = getReactionCartoon().getModel().createSpeciesContext(((ReactionContainerShape) pickedShape).getStructure());
					reactionCartoon.clearSelection();
					getGraphModel().select(speciesContext);
					positionShapeForObject(speciesContext.getStructure(), speciesContext, worldPoint);
//					showCreateSpeciesContextDialog(getGraphPane(), getReactionCartoon().getModel(), ((ReactionContainerShape) pickedShape).getStructure(), scShapeLocation);
					saveDiagram();
				}
			}
			default:
				break;
			}
		} catch (Exception e) {
			System.out.println("CartoonTool.mouseClicked: uncaught exception");
			e.printStackTrace(System.out);
			Point canvasLoc = getGraphPane().getLocationOnScreen();
			canvasLoc.x += screenPoint.x;
			canvasLoc.y += screenPoint.y;
			DialogUtils.showErrorDialog(getGraphPane(), e.getMessage(), e);
		}
	}

	private HashMap<RXContainerDropTargetInfo, Boolean> lastRXContainerDropTargetInfoMap;
	private ReactionContainerShape getReactionContainerShapeAtPoint(Point dragPointWorld){
		Shape mouseShape = getReactionCartoon().pickWorld(dragPointWorld);
		if(mouseShape instanceof ReactionContainerShape){
			return (ReactionContainerShape)mouseShape;
		}else {
			while(mouseShape != null && !(mouseShape instanceof ContainerContainerShape)){
				mouseShape = mouseShape.getParent();
			}
			if(mouseShape != null){
				mouseShape = ((ContainerContainerShape)mouseShape).pick(dragPointWorld, PaintLayer.COMPARTMENT);
				if(mouseShape instanceof ReactionContainerShape){
					return (ReactionContainerShape)mouseShape;
				}
			}
		}
		return null;
	}
	private RXContainerDropTargetInfo getSelectedContainerDropTargetInfo(){
		if(lastRXContainerDropTargetInfoMap != null){
			for(RXContainerDropTargetInfo rxContainerDropTargetInfo:lastRXContainerDropTargetInfoMap.keySet()){
				if(lastRXContainerDropTargetInfoMap.get(rxContainerDropTargetInfo)){
					return rxContainerDropTargetInfo;
				}
			}
		}
		return null;
	}
	private HashMap<Rectangle, Boolean> getDropTargetRectangleMap(boolean bZoomAdjust,boolean bExcludeNonActionDropTargets){
		GraphResizeManager graphResizeManager = getGraphModel().getResizeManager();
		HashMap<Rectangle, Boolean> dropTargetRectangleMap = new HashMap<Rectangle, Boolean>();
		for(RXContainerDropTargetInfo rxContainerDropTargetInfo:lastRXContainerDropTargetInfoMap.keySet()){
			if(bExcludeNonActionDropTargets && (startShape == rxContainerDropTargetInfo.dropShape || startShape == rxContainerDropTargetInfo.closestNeighborShape)){
				continue;
			}
			Rectangle dropTargetRectangle = rxContainerDropTargetInfo.absoluteRectangle;
			if(bZoomAdjust){
				dropTargetRectangle = new Rectangle(
					(int)graphResizeManager.zoom(rxContainerDropTargetInfo.absoluteRectangle.x),
					(int)graphResizeManager.zoom(rxContainerDropTargetInfo.absoluteRectangle.y),
					(int)graphResizeManager.zoom(rxContainerDropTargetInfo.absoluteRectangle.width),
					(int)graphResizeManager.zoom(rxContainerDropTargetInfo.absoluteRectangle.height));
			}
			dropTargetRectangleMap.put(dropTargetRectangle,lastRXContainerDropTargetInfoMap.get(rxContainerDropTargetInfo));
		}
		return dropTargetRectangleMap;
	}
	@Override
	public void mouseDragged(MouseEvent event) {
		if(getGraphPane().getComponentCount() > 0){
			//we're editing, cancel
			stopEditing();
		}
		if (event.isPopupTrigger()) {
			return;
		}
		boolean bShift = (event.getModifiers() & InputEvent.SHIFT_MASK) == InputEvent.SHIFT_MASK;
		boolean bCntrl = (event.getModifiers() & InputEvent.CTRL_MASK) == InputEvent.CTRL_MASK;
		if(mode == Mode.SELECT && bStartRxContainerLabel){
			if(dragStructTimer != null){
				dragStructTimer.stop();
			}
			Point dragPointWorld = getGraphModel().getResizeManager().unzoom(event.getPoint());
			RXContainerDropTargetInfo lastTrueRXContainerDropTargetInfo = getSelectedContainerDropTargetInfo();
			lastRXContainerDropTargetInfoMap = updateRXContainerDropTargetInfoMap(dragPointWorld);
			RXContainerDropTargetInfo currentTrueRXContainerDropTargetInfo = getSelectedContainerDropTargetInfo();
//			System.out.println(lastTrueRXContainerDropTargetInfo+" "+currentTrueRXContainerDropTargetInfo);
			if(dragStructTimer != null || !Compare.isEqualOrNull(lastTrueRXContainerDropTargetInfo, currentTrueRXContainerDropTargetInfo)){
				activateDropTargetEnable();
				getGraphPane().repaint();
			}
			return;
		}
		try {
			switch (mode) {
			case SELECT: {
				Point worldPoint = screenToWorld(event.getX(), event.getY());
				if (bMoving) {
					if(movingShape instanceof  ReactionContainerShape)
					{
						bMoving = false;
						return;
					}
					List<Shape> selectedShapes = getReactionCartoon().getSelectedShapes();
					// constrain to stay within the corresponding parent for the
					// "movingShape" as well as all other selected (hence
					// moving) shapes.
					Point movingParentLoc = movingShape.getParent().getSpaceManager().getAbsLoc();
					Dimension movingParentSize = movingShape.getParent().getSpaceManager().getSize();
					worldPoint.x = Math.max(movingOffsetWorld.x
							+ movingParentLoc.x, Math.min(movingOffsetWorld.x
							+ movingParentLoc.x + movingParentSize.width
							- movingShape.getSpaceManager().getSize().width, worldPoint.x));
					worldPoint.y = Math.max(movingOffsetWorld.y
							+ movingParentLoc.y, Math.min(movingOffsetWorld.x
							+ movingParentLoc.y + movingParentSize.height
							- movingShape.getSpaceManager().getSize().height, worldPoint.y));
					for (Shape shape : selectedShapes) {
						if (shape != movingShape) {
							Point selectedParentLoc = shape.getParent().getSpaceManager().getAbsLoc();
							Dimension selectedParentSize = shape.getParent().getSpaceManager().getSize();
							int selectedMovingOffsetX = movingOffsetWorld.x + 
							(movingShape.getSpaceManager().getAbsLoc().x - 
									shape.getSpaceManager().getAbsLoc().x);
							int selectedMovingOffsetY = movingOffsetWorld.y + 
							(movingShape.getSpaceManager().getAbsLoc().y - 
									shape.getSpaceManager().getAbsLoc().y);
							worldPoint.x = Math.max(selectedMovingOffsetX + selectedParentLoc.x,
									Math.min(selectedMovingOffsetX + selectedParentLoc.x + 
											selectedParentSize.width - 
											shape.getSpaceManager().getSize().width, worldPoint.x));
							worldPoint.y = Math.max(selectedMovingOffsetY + selectedParentLoc.y,
									Math.min(selectedMovingOffsetY + selectedParentLoc.y + 
											selectedParentSize.height - 
											shape.getSpaceManager().getSize().height, worldPoint.y));
						}
					}
					getGraphPane().setCursor(
							Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
					Point newMovingPoint = new Point(worldPoint.x
							- movingOffsetWorld.x, worldPoint.y
							- movingOffsetWorld.y);
					int deltaX = newMovingPoint.x - movingPointWorld.x;
					int deltaY = newMovingPoint.y - movingPointWorld.y;
					movingPointWorld = newMovingPoint;
					movingShape.getSpaceManager().setRelPos(movingPointWorld.x - movingParentLoc.x, 
					movingPointWorld.y - movingParentLoc.y);
					// for any other "movable" shapes that are selected, move
					// them also
					for (Shape shape : selectedShapes) {
						if (shape != movingShape) {
							shape.getSpaceManager().move(deltaX, deltaY);
						}
					}
					getGraphPane().invalidate();
					((JViewport) getGraphPane().getParent()).revalidate();
					getGraphPane().repaint();
				} else if (bRectStretch) {
					// constain to stay within parent
					Point parentLoc = rectShape.getParent().getSpaceManager().getAbsLoc();
					Dimension parentSize = rectShape.getParent().getSpaceManager().getSize();
					worldPoint.x = Math.max(1, Math.min(parentSize.width - 1,
							worldPoint.x - parentLoc.x))
							+ parentLoc.x;
					worldPoint.y = Math.max(1, Math.min(parentSize.height - 1,
							worldPoint.y - parentLoc.y))
							+ parentLoc.y;
					getGraphPane().setCursor(
							Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
					// getGraphPane().repaint();
					Graphics2D g = (Graphics2D) getGraphPane().getGraphics();
					AffineTransform oldTransform = g.getTransform();
					g.scale(0.01 * getReactionCartoon().getZoomPercent(),
							0.01 * getReactionCartoon().getZoomPercent());
					g.setXORMode(Color.white);
					rectShape.setEnd(endPointWorld);
					rectShape.paint(g, 0, 0);
					endPointWorld = worldPoint;
					rectShape.setEnd(endPointWorld);
					rectShape.paint(g, 0, 0);
					g.setTransform(oldTransform);
				} else {
					Shape shape = (getGraphModel().getSelectedShape() != null ?
						getGraphModel().getSelectedShape():getReactionCartoon().pickWorld(worldPoint));
					if (!bCntrl && !bShift && (shape instanceof SpeciesContextShape 				|| shape instanceof ReactionStepShape ||
											   shape instanceof RuleParticipantSignatureDiagramShape || shape instanceof ReactionRuleDiagramShape)){
						bMoving=true;
						movingShape = shape;
						movingPointWorld = shape.getSpaceManager().getAbsLoc();
						movingOffsetWorld = new Point(worldPoint.x-movingPointWorld.x,worldPoint.y-movingPointWorld.y);
					} 
					else if (shape instanceof ReactionContainerShape || bShift || bCntrl){
						if(rectShape == null){
							return;
						}
						if(startPointWorld != null && worldPoint != null && startPointWorld.equals(worldPoint)){
							//Don't start stretching until mouse moves at least 1 from startpoint
							return;
						}
						bRectStretch = true;
						endPointWorld = new Point((startPointWorld!=null?startPointWorld.x:worldPoint.x),(startPointWorld!=null?startPointWorld.y:worldPoint.y));
						rectShape.setEnd(endPointWorld);
						if (!(shape instanceof ReactionContainerShape)) {
							shape.getParent().addChildShape(rectShape);
						} else {
							shape.addChildShape(rectShape);
						}
						Graphics2D g = (Graphics2D) getGraphPane()
								.getGraphics();
						AffineTransform oldTransform = g.getTransform();
						g.scale(0.01 * getReactionCartoon().getZoomPercent(),
								0.01 * getReactionCartoon().getZoomPercent());
						g.setXORMode(Color.white);
						rectShape.paint(g, 0, 0);
						g.setTransform(oldTransform);
					}
				}
				break;
			}
			case LINE: case LINEDIRECTED: case LINECATALYST: {
				int x = event.getX();
				int y = event.getY();
				Point worldPoint = new Point(
						(int) (x * 100.0 / getReactionCartoon().getZoomPercent()),
						(int) (y * 100.0 / getReactionCartoon().getZoomPercent()));
				if (bLineStretch) {
					// repaint last location with XOR
					Graphics2D g = (Graphics2D) getGraphPane().getGraphics();
					g.setXORMode(Color.white);
					edgeShape.setEnd(endPointWorld);
					AffineTransform oldTransform = g.getTransform();
					g.scale(getReactionCartoon().getZoomPercent() * 0.01,
							getReactionCartoon().getZoomPercent() * 0.01);
					edgeShape.paint_NoAntiAlias(g, 0, 0);
					g.setTransform(oldTransform);
					// set label and color for line depending on attachment area on ReactionStepShape
					LineType lineType;
					if(Mode.LINE.equals(mode)) {
						SpeciesContext speciesContext = 
							(SpeciesContext) edgeShape.getStartShape().getModelObject();
						lineType = getLineTypeFromAttachment(speciesContext, worldPoint);
					} else if(Mode.LINECATALYST.equals(mode)) {
						lineType = LineType.CATALYST;
					} else if (edgeShape.getStartShape() instanceof SpeciesContextShape){
						lineType = LineType.REACTANT;
					} else {
						lineType = LineType.PRODUCT;						
					}
					edgeShape.setLabel(lineType.getLabel());
					edgeShape.setForgroundColor(lineType.getColor());
					getGraphPane().setCursor(lineType.getCursor());
					// move line and paint with XOR
					endPointWorld = worldPoint;
					edgeShape.setEnd(worldPoint);
					oldTransform = g.getTransform();
					g.scale(getReactionCartoon().getZoomPercent() * 0.01,
							getReactionCartoon().getZoomPercent() * 0.01);
					edgeShape.paint_NoAntiAlias(g, 0, 0);
					g.setTransform(oldTransform);
				} else {
					if (edgeShape != null) {
						return;
					}	
					if (startShape instanceof SpeciesContextShape || 
							((Mode.LINEDIRECTED.equals(mode) || Mode.LINECATALYST.equals(mode)) 
									&& startShape instanceof ElipseShape)) {
						ElipseShape startElipseShape = (ElipseShape) startShape;
						bLineStretch = true;
						endPointWorld = worldPoint;
						edgeShape = new RubberBandEdgeShape(
								startElipseShape, null, getReactionCartoon());
						edgeShape.setEnd(worldPoint);
						Graphics2D g = (Graphics2D)getGraphPane().getGraphics();
						g.setXORMode(Color.white);
						AffineTransform oldTransform = g.getTransform();
						g.scale(getReactionCartoon().getZoomPercent() * 0.01,
								getReactionCartoon().getZoomPercent() * 0.01);
						edgeShape.paint(g, 0, 0);
						g.setTransform(oldTransform);
					} else if((Mode.LINEDIRECTED.equals(mode) || Mode.LINECATALYST.equals(mode)) 
							&& startShape instanceof ContainerShape) {
						bLineStretch = true;
						endPointWorld = worldPoint;
						edgeShape = new RubberBandEdgeShape((ElipseShape) null, null, getReactionCartoon());
						edgeShape.setStart(startPointWorld);
						edgeShape.setEnd(worldPoint);
						Graphics2D g = (Graphics2D)getGraphPane().getGraphics();
						g.setXORMode(Color.white);
						AffineTransform oldTransform = g.getTransform();
						g.scale(getReactionCartoon().getZoomPercent() * 0.01,
								getReactionCartoon().getZoomPercent() * 0.01);
						edgeShape.paint(g, 0, 0);
						g.setTransform(oldTransform);						
					}
				}
				break;
			}
			default: {
				break;
			}
			}
		} catch (Exception e) {
			System.out.println("CartoonTool.mouseDragged: uncaught exception");
			e.printStackTrace(System.out);
		}
	}

	private boolean bStartRxContainerLabel = false;
	@Override
	public void mouseMoved(MouseEvent event) {
		if(getReactionCartoon() == null){ return; }
		Point startPointWorld = 
				getGraphModel().getResizeManager().unzoom(event.getPoint());
		if(mode == Mode.STRUCTURE){
			RXContainerDropTargetInfo lastTrueRXContainerDropTargetInfo = getSelectedContainerDropTargetInfo();
			lastRXContainerDropTargetInfoMap = updateRXContainerDropTargetInfoMap(startPointWorld);
			RXContainerDropTargetInfo currentTrueRXContainerDropTargetInfo = getSelectedContainerDropTargetInfo();
			if(!Compare.isEqualOrNull(lastTrueRXContainerDropTargetInfo, currentTrueRXContainerDropTargetInfo)){
				activateDropTargetEnable();
				getGraphPane().repaint();
			}
			return;
		}
		if (mode == Mode.SELECT && this.hoverCompartmentEdge(startPointWorld)) return;
		Shape mouseShape = getReactionCartoon().pickWorld(startPointWorld);
		if(mouseShape instanceof ReactionContainerShape){
			Rectangle labelOutlineRectangle = ((ReactionContainerShape)mouseShape).getLabelOutline(mouseShape.getAbsX(), mouseShape.getAbsY());
			boolean bLabel = labelOutlineRectangle.contains(startPointWorld.x, startPointWorld.y);
			if(bLabel){
				if(!getGraphPane().getCursor().equals(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR))){
					getGraphPane().setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				}
			}else{
				if(!getGraphPane().getCursor().equals(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR))){
					getGraphPane().setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
				}
			}
		}else{
			if(!getGraphPane().getCursor().equals(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR))){
				getGraphPane().setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
			}
		}
	}
	
	private java.util.function.Supplier<List<JComponent>> menuSections = List::of; // the editor's sections, below the menu's own
	private RXContainerDropTargetInfo hoveredEdge = null; // Select mode: the compartment edge lit under the mouse

	/** What the right-click menu adds below its own items: the editor's sections, mirroring its tool bar's groups. */
	public void setMenuSections(java.util.function.Supplier<List<JComponent>> menuSections) {
		this.menuSections = null == menuSections ? List::of : menuSections;
	}

	/**
	 * The right-click menu's items for making things where it was opened, first (a reaction from the species clicked; a
	 * species there, or a compartment or membrane beside the compartment clicked), and the editor's sections last.
	 */
	@Override
	protected void addMenuItems(JPopupMenu menu, Shape shape, int x, int y) {
		Point world = this.screenToWorld(x, y);
		Shape under = null == world || null == this.getReactionCartoon() ? null : this.getReactionCartoon().pickWorld(world);
		List<JComponent> create = this.createHereItems(under, world);
		for (int index = 0; index < create.size(); index++) menu.insert(create.get(index), index);
		if (!create.isEmpty() && menu.getComponentCount() > create.size()) menu.insert(new JSeparator(), create.size());
		for (JComponent section : this.menuSections.get()) {
			// a separator only between items: not first, nor after another
			boolean afterSeparator = 0 == menu.getComponentCount() || ReactionCartoonTool.isSeparator(menu.getComponent(menu.getComponentCount() - 1));
			if (ReactionCartoonTool.isSeparator(section) && afterSeparator) continue;
			menu.add(section);
		}
	}

	// A reaction from the species clicked; or a species where the compartment was clicked, and a compartment or membrane
	// before or after it
	private List<JComponent> createHereItems(Shape under, Point world) {
		List<JComponent> items = new ArrayList<>();
		if (under instanceof SpeciesContextShape speciesShape && speciesShape.getModelObject() instanceof SpeciesContext speciesContext) {
			items.add(ReactionCartoonTool.menuItem("New Reaction From " + speciesContext.getName(), () -> this.newReactionFrom(speciesContext, speciesShape)));
			return items;
		}
		if (!(under instanceof ReactionContainerShape container)) return items;
		items.add(ReactionCartoonTool.menuItem("New Species Here", () -> this.newSpeciesAt(container, world)));
		String name = container.getStructure().getName();
		for (boolean membrane : new boolean[] {false, true}) {
			JMenu add = new JMenu(membrane ? "New Membrane" : "New Compartment");
			add.add(ReactionCartoonTool.menuItem("Before " + name, () -> this.addStructure(membrane, this.beside(container, false))));
			add.add(ReactionCartoonTool.menuItem("After " + name, () -> this.addStructure(membrane, this.beside(container, true))));
			items.add(add);
		}
		return items;
	}

	private static boolean isSeparator(Component component) {
		return component instanceof JSeparator || component instanceof JPopupMenu.Separator;
	}

	private static JMenuItem menuItem(String text, Runnable action) {
		JMenuItem item = new JMenuItem(text);
		item.addActionListener(e -> action.run());
		return item;
	}

	// Where a new structure goes, just before or just after a compartment, in the diagram's order
	private RXContainerDropTargetInfo beside(ReactionContainerShape container, boolean after) {
		List<Structure> structures = new ArrayList<>(this.getReactionCartoon().getStructureSuite().getStructures());
		int index = structures.indexOf(container.getStructure());
		if (!after) {
			if (0 == index) return new RXContainerDropTargetInfo(container, null, RXContainerDropTargetInfo.INSERT_BEGINNING);
			return new RXContainerDropTargetInfo(container, (ReactionContainerShape) this.getReactionCartoon().getShapeFromModelObject(structures.get(index - 1)), null);
		}
		if (structures.size() - 1 == index) return new RXContainerDropTargetInfo(container, null, RXContainerDropTargetInfo.INSERT_END);
		return new RXContainerDropTargetInfo((ReactionContainerShape) this.getReactionCartoon().getShapeFromModelObject(structures.get(index + 1)), container, null);
	}

	// A new species where the compartment was clicked, selected, as the Species tool makes one
	private void newSpeciesAt(ReactionContainerShape container, Point world) {
		try {
			SpeciesContext speciesContext = this.getReactionCartoon().getModel().createSpeciesContext(container.getStructure());
			this.getReactionCartoon().clearSelection();
			this.getGraphModel().select(speciesContext);
			this.positionShapeForObject(speciesContext.getStructure(), speciesContext, world);
			this.saveDiagram();
		} catch (Exception e) {
			DialogUtils.showErrorDialog(this.getGraphPane(), "Could not add the species: " + e.getMessage(), e);
		}
	}

	// A new reaction in the species' compartment, with the species as its reactant, just to its right, selected: for its
	// products to be drawn to it with the Reaction tool, or added in its properties
	private void newReactionFrom(SpeciesContext speciesContext, Shape speciesShape) {
		try {
			Structure structure = speciesContext.getStructure();
			ReactionStep reaction = this.getModel().createSimpleReaction(structure);
			reaction.addReactant(speciesContext, 1);
			this.positionShapeForObject(structure, reaction, new Point(speciesShape.getAbsX() + speciesShape.getWidth() + 40, speciesShape.getAbsY()));
			this.getReactionCartoon().notifyChangeEvent();
			this.getGraphModel().clearSelection();
			this.getGraphModel().select(reaction);
			this.saveDiagram();
		} catch (Exception e) {
			DialogUtils.showErrorDialog(this.getGraphPane(), "Could not make the reaction: " + e.getMessage(), e);
		}
	}

	// A right-click on a shape not selected selects it first, so the menu is about what was clicked
	private void selectForMenu(Point world) {
		Shape picked = null == world ? null : this.getReactionCartoon().pickWorld(world);
		if (null == picked || picked.isSelected()) return;
		this.selectEventFromWorld(world, false);
	}

	// Add Compartment and Add Membrane, at a compartment's edge
	private void showAddStructureMenu(RXContainerDropTargetInfo target, Component invoker, int x, int y) {
		JPopupMenu menu = new JPopupMenu();
		menu.setName("AddStructureMenu");
		menu.add(ReactionCartoonTool.menuItem("Add Compartment", () -> this.addStructure(false, target)));
		menu.add(ReactionCartoonTool.menuItem("Add Membrane", () -> this.addStructure(true, target)));
		menu.show(invoker, x, y);
	}

	/**
	 * Select mode: lights the edge of a compartment under the mouse (over the compartment's empty space, not a shape or
	 * its name), as the Structure tool lights its targets, for a click there to add a compartment or membrane. Says
	 * whether one is lit.
	 */
	private boolean hoverCompartmentEdge(Point pointWorld) {
		if (!(this.getReactionCartoon().getStructureSuite() instanceof AllStructureSuite)) return false;
		Shape under = this.getReactionCartoon().pickWorld(pointWorld);
		boolean emptySpace = under instanceof ReactionContainerShape container
				&& !container.getLabelOutline(container.getAbsX(), container.getAbsY()).contains(pointWorld.x, pointWorld.y);
		RXContainerDropTargetInfo edge = null;
		if (emptySpace) {
			lastRXContainerDropTargetInfoMap = this.updateRXContainerDropTargetInfoMap(pointWorld);
			edge = this.getSelectedContainerDropTargetInfo();
		}
		if (!Compare.isEqualOrNull(this.hoveredEdge, edge)) {
			this.resetDropTargets(null, true);
			if (null != edge) ReactionCartoonTool.lightEdge(edge);
			this.getGraphPane().repaint();
		}
		this.hoveredEdge = edge;
		if (null == edge) return false;
		this.getGraphPane().setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		return true;
	}

	private static void lightEdge(RXContainerDropTargetInfo edge) {
		if (null == edge.insertFlag) {
			edge.dropShape.setDropTargetEnableLow(true, true);
			edge.closestNeighborShape.setDropTargetEnableHigh(true, true);
		} else if (RXContainerDropTargetInfo.INSERT_BEGINNING == edge.insertFlag) {
			edge.dropShape.setDropTargetEnableLow(true, true);
		} else {
			edge.dropShape.setDropTargetEnableHigh(true, true);
		}
	}

	private void addStructure(boolean bMembrane,RXContainerDropTargetInfo selectedContainerDropTargetInfo){
		Integer insertFlag = selectedContainerDropTargetInfo.insertFlag;
		try{
			Structure myStructure = null;
			if(bMembrane){
				myStructure = ReactionCartoonTool.this.getModel().createMembrane();
			}else{
				myStructure = ReactionCartoonTool.this.getModel().createFeature();
			}		
			ArrayList<Structure> diagramStructures =  new ArrayList<Structure>(ReactionCartoonTool.this.getReactionCartoon().getStructureSuite().getStructures());
			diagramStructures.remove(myStructure);
			if(Integer.valueOf(RXContainerDropTargetInfo.INSERT_BEGINNING).equals(insertFlag)) {
				diagramStructures.add(0, myStructure);
			}else if(Integer.valueOf(RXContainerDropTargetInfo.INSERT_END).equals(insertFlag)) {
				diagramStructures.add(myStructure);
			}else{
				diagramStructures.add(diagramStructures.indexOf(selectedContainerDropTargetInfo.dropShape.getStructure()), myStructure);
			}
			((AllStructureSuite)getReactionCartoon().getStructureSuite()).setModelStructureOrder(true);
//			ReactionCartoonTool.this.getModel().setStructures(structures.toArray(new Structure[0]));
			ArrayList<Diagram> newDiagramOrderList = new ArrayList<Diagram>();
			for(Structure structure:diagramStructures){
				newDiagramOrderList.add(getModel().getDiagram(structure));
			}
			getModel().setDiagrams(newDiagramOrderList.toArray(new Diagram[0]));
		    lastRXContainerDropTargetInfoMap = updateRXContainerDropTargetInfoMap(new Point(-1,-1));
		    this.hoveredEdge = null;
		    // the Structure tool shows every target, unlit; otherwise none show (null)
		    this.resetDropTargets(mode == Mode.STRUCTURE ? Boolean.FALSE : null, mode == Mode.STRUCTURE);
		    getGraphPane().repaint();
		}catch(Exception e2){
			e2.printStackTrace();
			DialogUtils.showErrorDialog(getGraphPane(), "Error adding structure: "+e2.getMessage());
		}
	}
	
	private Timer dragStructTimer;
	
	@Override
	public void mousePressed(MouseEvent event) {
		if(getReactionCartoon() == null){ return; }
		try {
			int eventX = event.getX();
			int eventY = event.getY();
			startPointWorld = new java.awt.Point(
					(int) (eventX * 100.0 / getReactionCartoon().getZoomPercent()),
					(int) (eventY * 100.0 / getReactionCartoon().getZoomPercent()));
			startShape = getReactionCartoon().pickWorld(startPointWorld);
			if(event.isPopupTrigger()){//Mac popup
				this.selectForMenu(startPointWorld);
				popupMenu(getReactionCartoon().getSelectedShape(),eventX,eventY);
			}else if(event.getButton() != MouseEvent.BUTTON1){
				//this may be a win, linux popup menu gesture on mouseRELEASED, let it pass through
				return;
			}else if(mode == Mode.STRUCTURE){
				final RXContainerDropTargetInfo selectedContainerDropTargetInfo = getSelectedContainerDropTargetInfo();
				if(selectedContainerDropTargetInfo != null){
					this.showAddStructureMenu(selectedContainerDropTargetInfo, event.getComponent(), event.getX(), event.getY());
				}
			}else if(mode == Mode.SELECT && null != this.hoveredEdge){
				// the lit edge of a compartment: add one there, as the Structure tool does
				this.showAddStructureMenu(this.hoveredEdge, event.getComponent(), event.getX(), event.getY());
			}else if(mode == Mode.SELECT){
					// User force select
					boolean bShift = (event.getModifiers() & InputEvent.SHIFT_MASK) == InputEvent.SHIFT_MASK;
					
					selectEventFromWorld(startPointWorld, bShift);

					if(startShape instanceof ReactionContainerShape){//setup potential compartment 'drag'
						rectShape = new RubberBandRectShape(startPointWorld,startPointWorld, getReactionCartoon());
						Rectangle labelOutlineRectangle = ((ReactionContainerShape)startShape).getLabelOutline(startShape.getAbsX(), startShape.getAbsY());
						bStartRxContainerLabel = labelOutlineRectangle.contains(startPointWorld.x, startPointWorld.y);
						if(bStartRxContainerLabel){
							lastRXContainerDropTargetInfoMap = updateRXContainerDropTargetInfoMap(startPointWorld);
							//delay showing structure drag drop targets in case user action will turn into
							//popup menu or name double-click
							if(dragStructTimer != null){
								dragStructTimer.stop();
							}
							dragStructTimer = new Timer(500, new ActionListener() {
								@Override
								public void actionPerformed(ActionEvent e) {
									
									activateDropTargetEnable();
									getGraphPane().repaint();
								}
							});
							dragStructTimer.setRepeats(false);
							dragStructTimer.start();
						}
					}
			}
		} catch (Exception e) {
			System.out.println("CartoonTool.mousePressed: uncaught exception");
			e.printStackTrace(System.out);
		}
	}

	private class RXContainerDropTargetInfo implements Matchable{
		public final static int INSERT_BEGINNING = -1;
		public final static int INSERT_END = -2;
		public ReactionContainerShape closestNeighborShape;
		public Integer insertFlag;
		public ReactionContainerShape dropShape;
		public Rectangle absoluteRectangle;
		
		public RXContainerDropTargetInfo(ReactionContainerShape dropShape,ReactionContainerShape closestNeighborShape,Integer insertFlag) {
			this.dropShape = dropShape;
			this.closestNeighborShape = closestNeighborShape;
			this.insertFlag = insertFlag;
			this.absoluteRectangle = initAbsoluteDropTargetRectangle();
		}
		private Rectangle initAbsoluteDropTargetRectangle(){
			int x = 0;
			int width = 0;
			final int BOX_RADIUS = 10;
			if(insertFlag == null){
				x = Math.max(dropShape.getAbsX(),closestNeighborShape.getAbsX())-BOX_RADIUS;
				width = 2*BOX_RADIUS;
			}else{
				if(insertFlag == RXContainerDropTargetInfo.INSERT_BEGINNING){
					x = dropShape.getAbsX();
					width = BOX_RADIUS;
				}else{
					x = dropShape.getAbsX()+dropShape.getWidth()-BOX_RADIUS;
					width = BOX_RADIUS;
				}
			}
			return new Rectangle(x, dropShape.getAbsY(), width, dropShape.getHeight());
		}
		@Override
		public boolean compareEqual(Matchable obj) {
			if(obj instanceof RXContainerDropTargetInfo){
				return
					(this.dropShape == ((RXContainerDropTargetInfo)obj).dropShape)
					&&
					(this.closestNeighborShape == ((RXContainerDropTargetInfo)obj).closestNeighborShape)
					&&
					Compare.isEqualOrNull(this.insertFlag, ((RXContainerDropTargetInfo)obj).insertFlag)
					&&
					this.absoluteRectangle.equals(((RXContainerDropTargetInfo)obj).absoluteRectangle);
			}
			return false;
		}
	}
	
	private HashMap<RXContainerDropTargetInfo, Boolean> updateRXContainerDropTargetInfoMap(Point pointWorld){
		HashMap<RXContainerDropTargetInfo, Boolean> rxContainerDropTargetInfoMap = null;
		if(rxContainerDropTargetInfoMap == null){
//			System.out.println("-----redoing map...");
			AllStructureSuite allStructureSuite = (getReactionCartoon().getStructureSuite() instanceof AllStructureSuite?(AllStructureSuite)getReactionCartoon().getStructureSuite():null);
			if(allStructureSuite == null){
				throw new RuntimeException("Expecting "+AllStructureSuite.class.getName());
			}
			rxContainerDropTargetInfoMap = new HashMap<ReactionCartoonTool.RXContainerDropTargetInfo, Boolean>();
			Structure[] originalOrderedStructArr = allStructureSuite.getStructures().toArray(new Structure[0]);
			for(int i=0;i<originalOrderedStructArr.length;i++){
				Shape currentRXContainerShape = getReactionCartoon().getShapeFromModelObject(originalOrderedStructArr[i]);
				if(i == 0){
					rxContainerDropTargetInfoMap.put(new RXContainerDropTargetInfo((ReactionContainerShape)currentRXContainerShape, null, RXContainerDropTargetInfo.INSERT_BEGINNING), false);
				}else{
					rxContainerDropTargetInfoMap.put(new RXContainerDropTargetInfo((ReactionContainerShape)currentRXContainerShape, (ReactionContainerShape)getReactionCartoon().getShapeFromModelObject(originalOrderedStructArr[i-1]), null), false);
				}
				if (i == (originalOrderedStructArr.length-1)){
					rxContainerDropTargetInfoMap.put(new RXContainerDropTargetInfo((ReactionContainerShape)currentRXContainerShape, null, RXContainerDropTargetInfo.INSERT_END), false);
				}
			}			
		}
//		System.out.println("-----Starting to update selection..."+pointWorld);
		for(RXContainerDropTargetInfo rxcContainerDropTargetInfo:rxContainerDropTargetInfoMap.keySet()){
			if(rxcContainerDropTargetInfo.absoluteRectangle.contains(pointWorld)){
//				System.out.println(rxcContainerDropTargetInfo.dropShape.getLabel()+" "+rxcContainerDropTargetInfo.closestNeighborShape);
				rxContainerDropTargetInfoMap.put(rxcContainerDropTargetInfo,true);
			}else{
				rxContainerDropTargetInfoMap.put(rxcContainerDropTargetInfo,false);
			}
		}
		return rxContainerDropTargetInfoMap;
	}
	
	private void activateDropTargetEnable(){
		resetDropTargets(null,mode == Mode.STRUCTURE);
		for(RXContainerDropTargetInfo rxContainerDropTargetInfo:lastRXContainerDropTargetInfoMap.keySet()){
			if((mode != mode.STRUCTURE) && (startShape == rxContainerDropTargetInfo.dropShape || startShape == rxContainerDropTargetInfo.closestNeighborShape)){
				continue;
			}
			boolean bSelected = lastRXContainerDropTargetInfoMap.get(rxContainerDropTargetInfo);
			if(rxContainerDropTargetInfo.insertFlag != null){
				if(rxContainerDropTargetInfo.insertFlag == RXContainerDropTargetInfo.INSERT_BEGINNING){
					rxContainerDropTargetInfo.dropShape.setDropTargetEnableLow(bSelected,mode == Mode.STRUCTURE);
				}else if(rxContainerDropTargetInfo.insertFlag == RXContainerDropTargetInfo.INSERT_END){
					rxContainerDropTargetInfo.dropShape.setDropTargetEnableHigh(bSelected,mode == Mode.STRUCTURE);
				}
			}else{
				rxContainerDropTargetInfo.dropShape.setDropTargetEnableLow(bSelected,mode == Mode.STRUCTURE);
				rxContainerDropTargetInfo.closestNeighborShape.setDropTargetEnableHigh(bSelected,mode == Mode.STRUCTURE);
			}
		}
	}
	
	@Override
	public void mouseReleased(MouseEvent event) {
		if(getReactionCartoon() == null){ return; }
		try {
			if(dragStructTimer != null){dragStructTimer.stop();}
			endPointWorld = getReactionCartoon().getResizeManager().unzoom(event.getPoint());
			Shape endShape = getReactionCartoon().pickWorld(endPointWorld);
			if (event.isPopupTrigger() && mode == Mode.SELECT) {//win, linux popup
				this.selectForMenu(endPointWorld);
				popupMenu(getReactionCartoon().getSelectedShape(), event.getX(), event.getY());
				return;
			}
			if(mode == Mode.SELECT && bStartRxContainerLabel){
				resetDropTargets(null,mode == Mode.STRUCTURE);
				if(endShape != null && endShape instanceof ReactionContainerShape){
					Rectangle labelOutlineRectangle = ((ReactionContainerShape)endShape).getLabelOutline(endShape.getAbsX(), endShape.getAbsY());
					boolean bLabel = labelOutlineRectangle.contains(startPointWorld.x, startPointWorld.y);
					getGraphPane().setCursor((bLabel?Cursor.getPredefinedCursor(Cursor.HAND_CURSOR):Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR)));
				}
				bStartRxContainerLabel = false;
				RXContainerDropTargetInfo trueRXContainerDropTargetInfo = getSelectedContainerDropTargetInfo();
				lastRXContainerDropTargetInfoMap = null;
				if(trueRXContainerDropTargetInfo == null){
					getGraphPane().repaint();//turn off rxDropTargetRectangles
					return;
				}
				StructureSuite structureSuite = null;
				structureSuite = getReactionCartoon().getStructureSuite();
				if(structureSuite != null){
					Structure[] originalOrderedStructArr = structureSuite.getStructures().toArray(new Structure[0]);
					//find where user wants to put the structure
					try{
						if(trueRXContainerDropTargetInfo != null){
							ArrayList<Structure> newStructOrderList = new ArrayList<Structure>(Arrays.asList(originalOrderedStructArr));
							newStructOrderList.remove(((ReactionContainerShape)startShape).getStructure());
							int indexEnd = newStructOrderList.indexOf(((ReactionContainerShape)trueRXContainerDropTargetInfo.dropShape).getStructure());
							int indexClosestNeighbor =
								(trueRXContainerDropTargetInfo.closestNeighborShape==null?(trueRXContainerDropTargetInfo.insertFlag==RXContainerDropTargetInfo.INSERT_BEGINNING?0:newStructOrderList.size()):newStructOrderList.indexOf(((ReactionContainerShape)trueRXContainerDropTargetInfo.closestNeighborShape).getStructure()));
							if(indexClosestNeighbor < indexEnd){
								newStructOrderList.add(indexEnd, ((ReactionContainerShape)startShape).getStructure());
							}else{
								newStructOrderList.add(indexClosestNeighbor, ((ReactionContainerShape)startShape).getStructure());
							}
							if(structureSuite instanceof AllStructureSuite){
								((AllStructureSuite)structureSuite).setModelStructureOrder(true);
							}
							ArrayList<Diagram> newDiagramOrderList = new ArrayList<Diagram>();
							for(Structure structure:newStructOrderList){
								newDiagramOrderList.add(getModel().getDiagram(structure));
							}
							getModel().setDiagrams(newDiagramOrderList.toArray(new Diagram[0]));

						}
					}catch(Exception e){
						e.printStackTrace();
					}
				}
				return;
			}

			// else do select and move
			switch (mode) {
			case SELECT: {
				getGraphPane().setCursor(Cursor.getDefaultCursor());
				if (bMoving){
					getGraphPane().invalidate();
					((JViewport) getGraphPane().getParent()).revalidate();
					getGraphPane().repaint();
					saveDiagram();
				} else if (bRectStretch) {
					Point absLoc = rectShape.getSpaceManager().getRelPos();
					Dimension size = rectShape.getSpaceManager().getSize();
					// remove temporary rectangle
					getReactionCartoon().removeShape(rectShape);
					rectShape = null;
					Rectangle rect = new Rectangle(absLoc.x, absLoc.y, size.width, size.height);
					boolean bShift = (event.getModifiers() & InputEvent.SHIFT_MASK) == InputEvent.SHIFT_MASK;
					boolean bCntrl = (event.getModifiers() & InputEvent.CTRL_MASK) == InputEvent.CTRL_MASK;
					selectEventFromWorld(rect, bShift, bCntrl);
					getGraphPane().repaint();
				}
				bMoving = false;
				movingShape = null;
				bRectStretch = false;
				rectShape = null;
				break;
			}
			case LINEDIRECTED: {
				getGraphPane().setCursor(Cursor.getDefaultCursor());
				if (bLineStretch 
						&& getDragDistanceSquared() >= MIN_DRAG_DISTANCE_TO_CREATE_NEW_ELEMENTS_SQUARED) {
					bLineStretch = false;
					// set label and color for line depending on which shape the edge started. 
					// (rather than attachment area on ReactionStepShape)
					LineType lineType = getLineTypeFromDirection(startShape, endPointWorld);
					if (endShape instanceof SimpleReactionShape){
						SimpleReaction simpleReaction = (SimpleReaction)endShape.getModelObject();
						Object startShapeObject = null;						
						if(startShape != null) {
							startShapeObject = startShape.getModelObject();
						}
						if(startShapeObject instanceof SpeciesContext) {
							SpeciesContext speciesContext = (SpeciesContext) startShapeObject;
							lineAction(speciesContext, simpleReaction);
						} else if(startShapeObject instanceof Structure) {
							Structure structure = (Structure) startShapeObject;
							lineActon(structure, simpleReaction);
						}
					} else if (endShape instanceof SpeciesContextShape) {
						SpeciesContext speciesContextEnd = (SpeciesContext) endShape.getModelObject();
						Object startShapeObject = null;
						if(startShape != null) {
							startShapeObject = startShape.getModelObject();							
						}
						if(startShapeObject instanceof SimpleReaction) {
							SimpleReaction simpleReaction = (SimpleReaction) startShapeObject;
							lineAction(simpleReaction, speciesContextEnd);
						} else if (startShapeObject instanceof FluxReaction) {
							FluxReaction fluxReaction = (FluxReaction) startShapeObject;
							lineAction(fluxReaction, speciesContextEnd);
						} else if (startShapeObject instanceof SpeciesContext) {
							SpeciesContext speciesContextStart = (SpeciesContext) startShapeObject;
							if(!speciesContextStart.equals(speciesContextEnd)) {
								lineAction(speciesContextStart, speciesContextEnd);
									}
						} else if(startShapeObject instanceof Structure) {
							Structure startStructure = (Structure) startShapeObject;
							lineAction(startStructure, speciesContextEnd);
									}
					} else if (endShape instanceof FluxReactionShape){
						FluxReaction fluxReaction = (FluxReaction)endShape.getModelObject();
						fluxReaction.setModel(getModel());
						Object startShapeObject = null;						
						if(startShape != null) {
							startShapeObject = startShape.getModelObject();
								}
						if(startShapeObject instanceof SpeciesContext) {
							SpeciesContext speciesContext = (SpeciesContext) startShapeObject;
							lineAction(speciesContext, fluxReaction);
						} else if(startShapeObject instanceof Structure) {
							Structure structure = (Structure) startShapeObject;
							lineActon(structure, fluxReaction);
									}
						// remove temporary edge
						getReactionCartoon().removeShape(edgeShape);
						edgeShape = null;
					} else if(endShape instanceof ReactionContainerShape) {
						Structure endStructure = (Structure) endShape.getModelObject();
						Object startObject = null;
						if(startShape != null) {
							startObject = startShape.getModelObject();
									}
						if(startObject instanceof SimpleReaction) {
							SimpleReaction reaction = (SimpleReaction) startObject;
							lineAction(reaction, endStructure);
						} else if(startObject instanceof FluxReaction) {
							FluxReaction reaction = (FluxReaction) startObject;
							lineAction(reaction, endStructure);
						} else if(startObject instanceof SpeciesContext) {
							SpeciesContext speciesContextStart = (SpeciesContext) startObject;
							lineAction(speciesContextStart, endStructure);
						} else if(startObject instanceof Structure) {
							Structure startStructure = (Structure) startObject;
							lineAction(startStructure, endStructure, endShape);
						}
					}
				}
				saveDiagram();
				break;
			}
			case LINECATALYST: {
				getGraphPane().setCursor(Cursor.getDefaultCursor());
				if (bLineStretch
						&& getDragDistanceSquared() >= MIN_DRAG_DISTANCE_TO_CREATE_NEW_ELEMENTS_SQUARED){
					bLineStretch = false;
					// set label and color for line depending on which shape the edge started. 
					// (rather than attachment area on ReactionStepShape)
					Object startObject = startShape.getModelObject();
					Object endObject = endShape.getModelObject();
					ReactionStep reactionStep = null;
					SpeciesContext speciesContext = null;
					if(startObject instanceof ReactionStep) {
						reactionStep = (ReactionStep) startObject;
						if(endObject instanceof SpeciesContext) {
							if(StructureUtil.reactionHereCanHaveParticipantThere(reactionStep.getStructure(), ((SpeciesContext) endObject).getStructure())) {
								speciesContext = (SpeciesContext) endObject;															
							}
						} else if(endObject instanceof Structure) {
							Structure endStructure = (Structure) endObject;
							if(StructureUtil.reactionHereCanHaveParticipantThere(reactionStep.getStructure(), endStructure)) {
								speciesContext = getReactionCartoon().getModel().createSpeciesContext(endStructure);
								getReactionCartoon().notifyChangeEvent();
								Point endPos = edgeShape.getEnd();
								positionShapeForObject(endStructure, speciesContext, endPos);							
							}
						}
					} else if(startObject instanceof SpeciesContext) {
						speciesContext = (SpeciesContext) startObject;						
						if(endObject instanceof ReactionStep) {
							if(StructureUtil.reactionHereCanHaveParticipantThere(((ReactionStep) endObject).getStructure(),	speciesContext.getStructure())) {
								reactionStep = (ReactionStep) endObject;								
							}
						} else if(endObject instanceof Structure) {
							Structure endStructure = (Structure) endObject;
							if(StructureUtil.reactionHereCanHaveParticipantThere(endStructure, speciesContext.getStructure())) {
								reactionStep = getReactionCartoon().getModel().createSimpleReaction(endStructure);
								getReactionCartoon().notifyChangeEvent();
								Point endPos = edgeShape.getEnd();
								positionShapeForObject(endStructure, reactionStep, endPos);							
							}
						}
					} else if (startObject instanceof Structure) {
						Structure startStructure = (Structure) startObject;
						if(endObject instanceof ReactionStep) {
							reactionStep = (ReactionStep) endObject;
							if(StructureUtil.reactionHereCanHaveParticipantThere(reactionStep.getStructure(), startStructure)) {
								speciesContext = getReactionCartoon().getModel().createSpeciesContext(startStructure);
								getReactionCartoon().notifyChangeEvent();
								positionShapeForObject(startStructure, speciesContext, startPointWorld);							
							}
						} else if(endObject instanceof SpeciesContext) {
							speciesContext = (SpeciesContext) endObject;
							if(StructureUtil.reactionHereCanHaveParticipantThere(startStructure, speciesContext.getStructure())) {
								reactionStep = getReactionCartoon().getModel().createSimpleReaction(startStructure);
								getReactionCartoon().notifyChangeEvent();
								positionShapeForObject(startStructure, reactionStep, startPointWorld);
							}
						} else if(endObject instanceof Structure) {
							Structure endStructure = (Structure) endObject;
							if(StructureUtil.reactionHereCanHaveParticipantThere(startStructure, endStructure)) {
								speciesContext = 
									getReactionCartoon().getModel().createSpeciesContext(endStructure);
								reactionStep = 
									getReactionCartoon().getModel().createSimpleReaction(startStructure);
								getReactionCartoon().notifyChangeEvent();
								Point endPos = edgeShape.getEnd();
								positionShapeForObject(endStructure, speciesContext, endPos);
								positionShapeForObject(startStructure, reactionStep, startPointWorld);
							} else if(StructureUtil.reactionHereCanHaveParticipantThere(endStructure, startStructure)) {
								speciesContext = getReactionCartoon().getModel().createSpeciesContext(startStructure);
								reactionStep = getReactionCartoon().getModel().createSimpleReaction(endStructure);
								getReactionCartoon().notifyChangeEvent();
								positionShapeForObject(startStructure, speciesContext, startPointWorld);
								Point endPos = edgeShape.getEnd();
								positionShapeForObject(endStructure, reactionStep, endPos);								
							}
						}	
					}
					if (reactionStep != null && speciesContext != null) {
						Catalyst catalyst = null;
						for(ReactionParticipant participant : reactionStep.getReactionParticipants()) {
							if(participant instanceof Catalyst && participant.getSpeciesContext().equals(speciesContext)) {
								catalyst = (Catalyst) participant;
							}
						}
						if(catalyst == null) {
							reactionStep.addCatalyst(speciesContext);
							getReactionCartoon().notifyChangeEvent();
						}
						// add reactionParticipant to model
					} else{
						getGraphPane().repaint();
					}
				}
				saveDiagram();
				break;
			}
			default: {
				break;
			}
			}
		} catch (Exception e) {
			System.out.println("CartoonTool.mouseReleased: uncaught exception");
			e.printStackTrace(System.out);
		}
		resetMouseActionHistory();
		getGraphPane().repaint();
	}

	private void lineAction(Structure startStructure, Structure endStructure, Shape endShape) throws Exception, PropertyVetoException, ExpressionException {
		Point startPos = edgeShape.getStart();
		Point endPos = edgeShape.getEnd();
		if(endStructure.equals(startStructure)) {
			SpeciesContext speciesContext1 = getReactionCartoon().getModel().createSpeciesContext(endStructure);
			SpeciesContext speciesContext2 = getReactionCartoon().getModel().createSpeciesContext(endStructure);
			SimpleReaction reaction = getReactionCartoon().getModel().createSimpleReaction(endStructure);
			reaction.addReactant(speciesContext1, 1);
			reaction.addProduct(speciesContext2, 1);
			getReactionCartoon().notifyChangeEvent();
			positionShapeForObject(endStructure, speciesContext1, startPos);
			positionShapeForObject(endStructure, speciesContext2, endPos);
			positionShapeForObject(endStructure, reaction, new Point((startPos.x + endPos.x)/2, (startPos.y + endPos.y)/2));
			getGraphModel().clearSelection();
			getGraphModel().select(reaction);
		}
		else
		{
			if(endStructure instanceof Membrane && startStructure instanceof Feature)
			{
				Membrane endMembrane = (Membrane)endStructure;
				Feature startFeature = (Feature)startStructure;
//				if(structTopology.getOutsideFeature(endMembrane).equals(startFeature) || structTopology.getInsideFeature(endMembrane).equals(startFeature))
//				{
				SpeciesContext speciesContext1 = getReactionCartoon().getModel().createSpeciesContext(startFeature);
				SpeciesContext speciesContext2 = getReactionCartoon().getModel().createSpeciesContext(endMembrane);
				SimpleReaction reaction = getReactionCartoon().getModel().createSimpleReaction(endMembrane);
				reaction.addReactant(speciesContext1, 1);
				reaction.addProduct(speciesContext2, 1);
				getReactionCartoon().notifyChangeEvent();
				positionShapeForObject(startFeature, speciesContext1, startPos);
				positionShapeForObject(endMembrane, speciesContext2, endPos);
				//finding correct insertion point for reaction, statements below should be put into a utility if used often
				int memAbsXmin = endShape.getSpaceManager().getAbsLoc().x;
				int memAbsXmax = memAbsXmin + endShape.getSpaceManager().getSize().width;
				int reactionWidth = new SimpleReactionShape(reaction, getReactionCartoon()).getSpaceManager().getSize().width;
				int reactionAbsX = (startPos.x + endPos.x)/2;
				if((memAbsXmax - memAbsXmin)<=reactionWidth)
				{
					reactionAbsX = memAbsXmin;
				}
				else
				{
					reactionAbsX = Math.max(reactionAbsX, memAbsXmin);
					reactionAbsX = Math.min(reactionAbsX, (memAbsXmax-reactionWidth));
				}
				
				positionShapeForObject(endMembrane, reaction, new Point(reactionAbsX, (startPos.y + endPos.y)/2));
				getGraphModel().clearSelection();
				getGraphModel().select(reaction);
//				}
			}
			else if(endStructure instanceof Feature && startStructure instanceof Membrane)
			{
				Membrane startMembrane = (Membrane)startStructure;
				Feature endFeature = (Feature)endStructure;
//				if(structTopology.getOutsideFeature(startMembrane).equals(endFeature) || structTopology.getInsideFeature(startMembrane).equals(endFeature))
//				{
				SpeciesContext speciesContext1 = getReactionCartoon().getModel().createSpeciesContext(startMembrane);
				SpeciesContext speciesContext2 = getReactionCartoon().getModel().createSpeciesContext(endFeature);
				SimpleReaction reaction = getReactionCartoon().getModel().createSimpleReaction(startMembrane);
				reaction.addReactant(speciesContext1, 1);
				reaction.addProduct(speciesContext2, 1);
				getReactionCartoon().notifyChangeEvent();
				positionShapeForObject(startMembrane, speciesContext1, startPos);
				positionShapeForObject(endFeature, speciesContext2, endPos);
				//finding correct insertion point for reaction, statements below should be put into a utility if used often
				int memAbsXmin = startShape.getSpaceManager().getAbsLoc().x;
				int memAbsXmax = memAbsXmin + startShape.getSpaceManager().getSize().width;
				int reactionWidth = new SimpleReactionShape(reaction, getReactionCartoon()).getSpaceManager().getSize().width;
				int reactionAbsX = (startPos.x + endPos.x)/2;
				if((memAbsXmax - memAbsXmin)<=reactionWidth)
				{
					reactionAbsX = memAbsXmin;
				}
				else
				{
					reactionAbsX = Math.max(reactionAbsX, memAbsXmin);
					reactionAbsX = Math.min(reactionAbsX, (memAbsXmax-reactionWidth));
				}
				
				positionShapeForObject(startMembrane, reaction, new Point(reactionAbsX, (startPos.y + endPos.y)/2));
				getGraphModel().clearSelection();
				getGraphModel().select(reaction);
//				}
			}
			else if(endStructure instanceof Feature && startStructure instanceof Feature)
			{
				Feature startFeature = (Feature)startStructure;
				Feature endFeature = (Feature)endStructure;
				Model model = getReactionCartoon().getModel();
				SpeciesContext speciesContext1 = model.createSpeciesContext(startStructure);
				SpeciesContext speciesContext2 = model.createSpeciesContext(endStructure);
				
				// if we have one single membrane, we position the reaction on that membrane
				// if we have zero or more than one membranes we position the reaction in the start structure
				List<Membrane> membranes = new ArrayList<> ();
				for(Structure struct : model.getStructures()) {
					if(struct instanceof Membrane) {
						membranes.add((Membrane)struct);
					}
				}
				boolean lumpedKinetics = false;
				SimpleReaction reaction;
				Structure reactionStructure = startStructure;
				if(membranes.size() == 0) {
					lumpedKinetics = true;
				} else if(membranes.size() == 1) {
					reactionStructure = membranes.get(0);
				} else {
					GraphPane gp = this.getGraphPane();
//					ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(gp);
					initializeComboBoxModelMembranes(membranes);
					if(PopupGenerator.showComponentOKCancelDialog(gp, getJPanelMembraneChooser(),
							"Choose the reaction location") == JOptionPane.OK_OPTION) {
						String membraneName = (String)getJComboBoxMembranes().getSelectedItem();
						reactionStructure = model.getStructure(membraneName);
					} else {	// on Cancel we choose the compartment of the Reactant
						lumpedKinetics = true;
					}
				}
				reaction = model.createSimpleReaction(reactionStructure);
				reaction.addReactant(speciesContext1, 1);
				reaction.addProduct(speciesContext2, 1);
				if(lumpedKinetics == true) {
					lumpedKinetics = true;
				}
				
				getReactionCartoon().notifyChangeEvent();
				positionShapeForObject(startStructure, speciesContext1, startPos);
				positionShapeForObject(endStructure, speciesContext2, endPos);
				positionShapeForObject(reactionStructure, reaction, new Point((startPos.x + endPos.x)/2, (startPos.y + endPos.y)/2));
				getGraphModel().clearSelection();
				getGraphModel().select(reaction);
			}
		    else if(endStructure instanceof Membrane && startStructure instanceof Membrane) 
		    { 
				SpeciesContext speciesContext1 = getReactionCartoon().getModel().createSpeciesContext(startStructure);
				SpeciesContext speciesContext2 = getReactionCartoon().getModel().createSpeciesContext(endStructure);
				SimpleReaction reaction = getReactionCartoon().getModel().createSimpleReaction(startStructure);
				reaction.addReactant(speciesContext1, 1);
				reaction.addProduct(speciesContext2, 1);
				reaction.setKinetics(new GeneralLumpedKinetics(reaction));
				getReactionCartoon().notifyChangeEvent();
				positionShapeForObject(startStructure, speciesContext1, startPos);
				positionShapeForObject(endStructure, speciesContext2, endPos);
				positionShapeForObject(startStructure, reaction, new Point((startPos.x + endPos.x)/2, (startPos.y + endPos.y)/2));
				getGraphModel().clearSelection();
				getGraphModel().select(reaction);
			}
		}
	}

	private void lineAction(SpeciesContext speciesContextStart,	Structure endStructure) throws PropertyVetoException, Exception {
		Point startPos = edgeShape.getStart();
		Point endPos = edgeShape.getEnd();
		Model model = getModel();
		StructureTopology structTopology = model.getStructureTopology();
		Structure startStructure = speciesContextStart.getStructure();
		ReactionStep reaction = null;
		Structure reactionStructure = null;
		if (endStructure != startStructure) 
		{
			if(startStructure instanceof Feature && endStructure instanceof Feature)
			{
				// FeatureStart-speciesContext ==> FeatureEnd with NO membrane in between : create lumped reaction in FeatureStart and pdt in FeatureEnd 
				reactionStructure = startStructure;
				reaction = model.createSimpleReaction(reactionStructure);
				reaction.addReactant(speciesContextStart, 1);
				SpeciesContext endSpeciesContext = model.createSpeciesContext(endStructure);
				reaction.addProduct(endSpeciesContext,1);
				reaction.setKinetics(new GeneralLumpedKinetics(reaction));
				positionShapeForObject(endStructure, endSpeciesContext, endPos);
			}
			else if (startStructure instanceof Feature && endStructure instanceof Membrane)
			{
				// Feature-speciesContext ==> Membrane : create lumped reaction in membrane, pdt in membrane
				reactionStructure = endStructure;
				reaction = model.createSimpleReaction(reactionStructure);
				reaction.addReactant(speciesContextStart, 1);
				SpeciesContext endSpeciesContext = model.createSpeciesContext(endStructure);
				reaction.addProduct(endSpeciesContext,1);
				reaction.setKinetics(new GeneralLumpedKinetics(reaction));
				positionShapeForObject(endStructure, endSpeciesContext, endPos);
			}
			else if (startStructure instanceof Membrane && endStructure instanceof Feature)
			{
				// Membrane-speciesContext ==> Feature : create reaction in Membrane, pdt in Feature
				reactionStructure = startStructure;
				reaction = model.createSimpleReaction(reactionStructure);
				reaction.addReactant(speciesContextStart, 1);
				SpeciesContext endSpeciesContext = model.createSpeciesContext(endStructure);
				reaction.addProduct(endSpeciesContext,1);
				positionShapeForObject(endStructure, endSpeciesContext, endPos);
			} 
			else if (startStructure instanceof Membrane && endStructure instanceof Membrane) {
				// MembraneStart-speciescontext ==> MembraneEnd : create lumped reaction in MembraneStart, pdt in MembraneEnd.
				reactionStructure = startStructure;
				reaction = model.createSimpleReaction(reactionStructure);
				reaction.addReactant(speciesContextStart, 1);
				SpeciesContext endSpeciesContext = model.createSpeciesContext(endStructure);
				reaction.addProduct(endSpeciesContext,1);
				reaction.setKinetics(new GeneralLumpedKinetics(reaction));
				positionShapeForObject(endStructure, endSpeciesContext, endPos);
			}
		} else {
			// startStructure and endStructure are the same 
			// Feature1 ==> Feature1 OR Membrane1 ==> Membrane1
			reaction = model.createSimpleReaction(startStructure);
			reaction.addReactant(speciesContextStart, 1);
		}

		positionShapeForObject(reactionStructure, reaction, new Point(((8*startPos.x+2*endPos.x)/10),(8*startPos.y+2*endPos.y)/10));
		getReactionCartoon().notifyChangeEvent();
		getGraphModel().clearSelection();
		getGraphModel().select(reaction);
	}

	private void lineAction(ReactionStep reactionStart, Structure endStructure) throws Exception {
		Structure startStructure = reactionStart.getStructure();
		if(StructureUtil.reactionHereCanHaveParticipantThere(startStructure, endStructure)) {
			// if reactionStart is a SimpleRxn OR FluxRxn without a product, add speciesContext as pdt
			if ( (reactionStart instanceof SimpleReaction) || ((reactionStart instanceof FluxReaction) && !reactionStart.hasProduct()) ) {
				SpeciesContext speciesContext = getModel().createSpeciesContext(endStructure);
				reactionStart.addProduct(speciesContext, 1);
				positionShapeForObject(endStructure, speciesContext,  edgeShape.getEnd());
			}
			if ( ( (startStructure instanceof Feature && endStructure instanceof Feature) || (startStructure instanceof Membrane && endStructure instanceof Membrane) ) && startStructure != endStructure) {
				// ============ change kinetics to lumped or warn user ?????????
				// reactionStart.setKinetics(new GeneralLumpedKinetics(reactionStart));
			}

			getReactionCartoon().notifyChangeEvent();
		}
	}

	private void lineAction(Structure startStructure, SpeciesContext speciesContextEnd) throws PropertyVetoException, Exception {
		Structure endStructure = speciesContextEnd.getStructure();
		Model model = getModel();
		ReactionStep  reaction = null;
		Point startPos = edgeShape.getStart();
		Point endPos = edgeShape.getEnd();
		Structure reactionStructure = null;
		if(startStructure != endStructure)
		{
			if (startStructure instanceof Feature && endStructure instanceof Feature) 
			{
				// Feature ==> Feature-speciesContext 
				Feature startFeature = (Feature)startStructure;
				Feature endFeature = (Feature)endStructure;
				// Feature ==> feature-speciesContext with no membrane between : create a 0th-order simpleReaction in startFeature with GeneralLumpedKinetics
				reactionStructure = startStructure;
				reaction = model.createSimpleReaction(reactionStructure);
				reaction.setKinetics(new GeneralLumpedKinetics(reaction));
			}
			else if (startStructure instanceof Feature && endStructure instanceof Membrane) 
			{
				// Feature ==> membrane-species : Create volume species ; create membrane reaction ; add volume species as reactant and membrane species(End) as product.
				reactionStructure = endStructure;
				reaction = model.createSimpleReaction(reactionStructure);
				SpeciesContext startingSpeciesContext = model.createSpeciesContext(startStructure);
				reaction.addReactant(startingSpeciesContext, 1);
				positionShapeForObject(startStructure, startingSpeciesContext, startPos); 
			} 
			else if (startStructure instanceof Membrane && endStructure instanceof Feature)
			{
				// Membrane ==> Feature-species : 0th-order reaction in membrane
				reactionStructure = startStructure;
				reaction = model.createSimpleReaction(reactionStructure);
			} else if (startStructure instanceof Membrane && endStructure instanceof Membrane)
			{
				// Membrane ==> membrane-species : the 2 membranes are different : create a 0th-order lumped simpleReaction in startMembrane
				reactionStructure = startStructure;
				reaction = model.createSimpleReaction(reactionStructure);
				reaction.setKinetics(new GeneralLumpedKinetics(reaction));
			}
		} else {
			// startStructure == endStructure : 0th-order simplereaction in structure
			reactionStructure = startStructure;
			reaction = model.createSimpleReaction(reactionStructure);
		}
		
		// speciesContextEnd should be added as a product to reaction (if not flux).
		if (!(reaction instanceof FluxReaction)) {
			reaction.addProduct(speciesContextEnd, 1);
		}
		positionShapeForObject(reactionStructure, reaction, new Point((2*startPos.x+8*endPos.x)/10, (2*startPos.y+8*endPos.y)/10));
		getReactionCartoon().notifyChangeEvent();
		getGraphModel().clearSelection();
		getGraphModel().select(reaction);
	}

	private void lineAction(SpeciesContext speciesContextStart, SpeciesContext speciesContextEnd) throws Exception {
		Structure endStructure = speciesContextEnd.getStructure();
		Structure startStructure = speciesContextStart.getStructure();
		Model model = getModel();
		ReactionStep reaction = null;
		Point startPos = edgeShape.getStart();
		Point endPos = edgeShape.getEnd();
		Structure reactionStructure = null;
		boolean bLumpedKinetics = false;
		if(startStructure != endStructure)
		{
			if (startStructure instanceof Feature && endStructure instanceof Feature) 
			{
//			!!! Old way: we used to place the reaction in the startStructure !!!
//				// Feature-speciesContext ==> Feature-speciesContext 
//				Membrane membraneBetween = model.getStructureTopology().getMembrane((Feature)startStructure, (Feature)endStructure);
//				// Feature-speciesContext ==> Feature-speciesContext with membrane in between : add reaction in Membrane (scStart : reactant; scEnd : pdt)
//				if(membraneBetween != null)
//				{
//					reactionStructure = membraneBetween;
//				} else {
//					// Feature-speciesContext ==> Feature-speciesContext with no membrane between : create a lumped reaction in startFeature
//					reactionStructure = startStructure;
//					bLumpedKinetics = true;
//				}
				List<Membrane> membranes = new ArrayList<> ();
				for(Structure struct : model.getStructures()) {
					if(struct instanceof Membrane) {
						membranes.add((Membrane)struct);
					}
				}
				reactionStructure = startStructure;
				if(membranes.size() == 0) {
					bLumpedKinetics = true;
				} else if(membranes.size() == 1) {
					reactionStructure = membranes.get(0);
				} else {
					GraphPane gp = this.getGraphPane();
					initializeComboBoxModelMembranes(membranes);
					if(PopupGenerator.showComponentOKCancelDialog(gp, getJPanelMembraneChooser(),
							"Choose the reaction location") == JOptionPane.OK_OPTION) {
						String membraneName = (String)getJComboBoxMembranes().getSelectedItem();
						reactionStructure = model.getStructure(membraneName);
					} else {
						bLumpedKinetics = true;
					}
				}
			}
			else if (startStructure instanceof Feature && endStructure instanceof Membrane) 
			{
				// Feature-speciesContext ==> Membrane-speciesContext : create membrane reaction ; add scStart : reactant and scEnd : pdt.
				reactionStructure = endStructure;
			} 
			else if (startStructure instanceof Membrane && endStructure instanceof Feature)
			{
				// Membrane-speciesContext ==> Feature-speciesContext : create reaction in membrane; scStart : reactant, scEnd : pdt.
				reactionStructure = startStructure;
			} 
			else if (startStructure instanceof Membrane && endStructure instanceof Membrane)
			{
				// Membrane-speciesContext ==> Membrane-speciesContext : the 2 membranes are different : create lumped reaction in endMembrane
				reactionStructure = endStructure;
				bLumpedKinetics = true;
			}
		} else {
			// startStructure == endStructure : create reaction in structure
			reactionStructure = startStructure;
		}
		
		
		reaction = model.createSimpleReaction(reactionStructure);
		if (bLumpedKinetics) {
			reaction.setKinetics(new GeneralLumpedKinetics(reaction));
		}
		reaction.addReactant(speciesContextStart, 1);
		reaction.addProduct(speciesContextEnd, 1);
		positionShapeForObject(reactionStructure, reaction, new Point((startPos.x + endPos.x)/2, (startPos.y + endPos.y)/2));
		getReactionCartoon().notifyChangeEvent();
		getGraphModel().clearSelection();
		getGraphModel().select(reaction);
	}

	private void lineAction(ReactionStep reactionStart, SpeciesContext speciesContextEnd) throws Exception {
		Structure startStructure = reactionStart.getStructure();
		Structure endStructure = speciesContextEnd.getStructure();
		if(StructureUtil.reactionHereCanHaveParticipantThere(startStructure, endStructure)) {
			int stoichiometry = 1;
			Product product = null;
			for(ReactionParticipant participant : reactionStart.getReactionParticipants()) {
				if(participant instanceof Product && participant.getSpeciesContext().equals(speciesContextEnd)) {
					product = (Product) participant;
					Shape shape = getReactionCartoon().getShapeFromModelObject(product);
					if(shape != null) {
						shape.refreshLabel();
					}
				}
			}
			if(product != null) {
				// only increase stoichiometry if reaction is SimpleReaction
				if (reactionStart instanceof SimpleReaction) {
					product.setStoichiometry(product.getStoichiometry() + 1);
				}
			} else {
				// add speciesContextEnd as pdt to reactionStart only if reactionStart is a SimpleRxn or if it is a FluxRxn and doesn't have a pdt.
				if (reactionStart instanceof SimpleReaction || ( (reactionStart instanceof FluxReaction) && !(reactionStart.hasProduct())) ) {
					reactionStart.addProduct(speciesContextEnd, stoichiometry);
				}
			}
			if ( (startStructure != endStructure) && 
				 ((startStructure instanceof Feature && endStructure instanceof Feature) || 
				  (startStructure instanceof Membrane && endStructure instanceof Membrane) || 
				  (startStructure instanceof Feature && endStructure instanceof Membrane) ) ) {
				// ============ change kinetics to lumped or warn user ?????????
				// simpleReactionStart.setKinetics(new GeneralLumpedKinetics(simpleReactionStart));
			}
			getReactionCartoon().notifyChangeEvent();
		}
	}

	private void lineActon(Structure startStructure, ReactionStep reactionEnd) throws Exception {
		Structure endStructure = reactionEnd.getStructure();
		if(StructureUtil.reactionHereCanHaveParticipantThere(endStructure, startStructure)) {
			// if reactionStart is a SimpleRxn OR FluxRxn without a product, add speciesContext as reactant
			if ( (reactionEnd instanceof SimpleReaction) || ((reactionEnd instanceof FluxReaction) && !reactionEnd.hasReactant()) ) { 
				SpeciesContext speciesContext =  getReactionCartoon().getModel().createSpeciesContext(startStructure);
				reactionEnd.addReactant(speciesContext, 1);
				positionShapeForObject(startStructure, speciesContext, edgeShape.getStart());
								}
			if ( ( (startStructure instanceof Feature && endStructure instanceof Feature) || (startStructure instanceof Membrane && endStructure instanceof Membrane) ) && startStructure != endStructure) {
				// ============ change kinetics to lumped or warn user ?????????
				// simpleReaction.setKinetics(new GeneralLumpedKinetics(simpleReaction));
			}
			getReactionCartoon().notifyChangeEvent();
		}
	}

	private void lineAction(SpeciesContext speciesContextStart, ReactionStep reactionEnd) throws Exception {
		Structure endStructure = reactionEnd.getStructure();
		Structure startStructure = speciesContextStart.getStructure();
		if(StructureUtil.reactionHereCanHaveParticipantThere(endStructure, startStructure)) {
			int stoichiometry = 1;
			Reactant reactant = null;
			for(ReactionParticipant participant : reactionEnd.getReactionParticipants()) {
				if(participant instanceof Reactant && participant.getSpeciesContext().equals(speciesContextStart)) {
					reactant = (Reactant) participant;
				}
			}
			if(reactant != null) {
				// only increase stoichiometry if reaction is SimpleReaction
				if (reactionEnd instanceof SimpleReaction) {
					reactant.setStoichiometry(reactant.getStoichiometry() + 1);
				}
				Shape shape = getReactionCartoon().getShapeFromModelObject(reactant);
				if(shape != null) {
					shape.refreshLabel();
				}
			} else {
				// add speciesContextEnd as pdt to reactionStart only if reactionStart is a SimpleRxn or if it is a FluxRxn and doesn't have a pdt.
				if (reactionEnd instanceof SimpleReaction || ( (reactionEnd instanceof FluxReaction) && !(reactionEnd.hasReactant())) ) {
					reactionEnd.addReactant(speciesContextStart, stoichiometry);
				}
			}
			if ( ( (startStructure instanceof Feature && endStructure instanceof Feature) || (startStructure instanceof Membrane && endStructure instanceof Membrane) ) && startStructure != endStructure) {
				// ============ change kinetics to lumped or warn user ?????????
				//simpleReactionEnd.setKinetics(new GeneralLumpedKinetics(simpleReactionEnd));
			}
			getReactionCartoon().notifyChangeEvent();
		}
	}

	public Model getModel() {
		return getReactionCartoon().getModel();
	}
	
	protected void positionShapeForObject(Structure structure, Object object, Point pos) {
		Shape structureShape = getReactionCartoon().getShapeFromModelObject(structure);
		Shape shape = getReactionCartoon().getShapeFromModelObject(object);
		if(shape != null) {
			if(structureShape != null) {
				Rectangle boundary = 
					getReactionCartoon().getContainerLayout().getBoundaryForAutomaticLayout(structureShape);
				shape.getSpaceManager().setAbsLoc(pos);
				int xMax = boundary.x + boundary.width - shape.getWidth();
				if(shape.getAbsX() < boundary.x) { 
					shape.setAbsX(boundary.x); 
				} else if(shape.getAbsX() > xMax) {
					shape.setAbsX(xMax);
				}
				int yMax = boundary.y + boundary.height - shape.getHeight();
				if(shape.getAbsY() < boundary.y) { 
					shape.setAbsY(boundary.y); 
				} else if(shape.getAbsY() > yMax) {
					shape.setAbsY(yMax);
				}
			} else {
				shape.getSpaceManager().setAbsLoc(pos);		
			}
		}
	}
	
	public void saveDiagram() {
		for(Structure structure : getReactionCartoon().getStructureSuite().getStructures()) {
			getReactionCartoon().setPositionsFromReactionCartoon(
					getModel().getDiagram(structure));			
		}
	}

	private void selectEventFromWorld(Point worldPoint, boolean bShift) {
		if (getReactionCartoon() == null) {
			return;
		}
		if (!bShift) {
			Shape pickedShape = getReactionCartoon().pickWorld(worldPoint);
			if (pickedShape == null || !pickedShape.isSelected()) {
				getReactionCartoon().clearSelection();
			}
			if (pickedShape != null && pickedShape.isSelected()) {
				return;
			}
			if (pickedShape != null) {
				getReactionCartoon().selectShape(pickedShape);
			}

		} else{
			Shape pickedShape = getReactionCartoon().pickWorld(worldPoint);
			if (pickedShape == null) {
				return;
			}
			if (pickedShape instanceof ReactionContainerShape) {
				return;
			}
			if (getReactionCartoon().getSelectedShape() instanceof ReactionContainerShape) {
				getReactionCartoon().clearSelection();
			}
			if (pickedShape.isSelected()) {
				getReactionCartoon().deselectShape(pickedShape);
			} else {
				getReactionCartoon().selectShape(pickedShape);
			}
		}
//		else if (bCntrl) {
//			Shape pickedShape = getReactionCartoon().pickWorld(worldPoint);
//			if (pickedShape == null) {
//				return;
//			}
//			if (pickedShape instanceof ReactionContainerShape) {
//				return;
//			}
//			if (pickedShape.isSelected()) {
//				getReactionCartoon().deselectShape(pickedShape);
//			} else {
//				getReactionCartoon().selectShape(pickedShape);
//			}
//		}
	}

	private void selectEventFromWorld(Rectangle rect, boolean bShift,
			boolean bCntrl) {
		if (!bShift && !bCntrl) {
			getReactionCartoon().clearSelection();
			List<Shape> shapes = getReactionCartoon().pickWorld(rect);
			for (Shape shape : shapes) {
				if (ShapeUtil.isMovable(shape)) {
					getReactionCartoon().selectShape(shape);
				}
			}
		} else if (bShift) {
			if (getReactionCartoon().getSelectedShape() instanceof ReactionContainerShape) {
				getReactionCartoon().clearSelection();
			}
			List<Shape> shapes = getReactionCartoon().pickWorld(rect);
			for (Shape shape : shapes) {
				if (ShapeUtil.isMovable(shape)) {
					getReactionCartoon().selectShape(shape);
				}
			}
		} else if (bCntrl) {
			if (getReactionCartoon().getSelectedShape() instanceof ReactionContainerShape) {
				getReactionCartoon().clearSelection();
			}
			List<Shape> shapes = getReactionCartoon().pickWorld(rect);
			for (Shape shape : shapes) {
				if (ShapeUtil.isMovable(shape)) {
					if (shape.isSelected()) {
						getReactionCartoon().deselectShape(shape);
					} else {
						getReactionCartoon().selectShape(shape);
					}
				}
			}
		}
	}

	public void setReactionCartoon(ReactionCartoon newReactionCartoon) {
		reactionCartoon = newReactionCartoon;
	}

	@Override
	public boolean shapeHasMenuAction(Shape shape, String menuAction) {
		if (menuAction.equals(CartoonToolMiscActions.Annotate.MENU_ACTION)){
			if (shape instanceof ReactionStepShape){
				return true;
			}
		}
		if (menuAction.equals(CartoonToolEditActions.Copy.MENU_ACTION)) {
			if (shape instanceof SpeciesContextShape
					|| shape instanceof ReactionStepShape
					|| shape instanceof RuleParticipantSignatureDiagramShape	// rule participants don't make sense without their rule
					|| shape instanceof ReactionRuleDiagramShape) {
				return true;
			}
		}
		if (/*menuAction.equals(CartoonToolEditActions.Paste.MENU_ACTION)
				|| */menuAction.equals(CartoonToolEditActions.PasteNew.MENU_ACTION)) {
			if (shape instanceof ReactionContainerShape) {
				return true;
			}
		}
		if (menuAction.equals(CartoonToolEditActions.Delete.MENU_ACTION)) {
			if (shape instanceof ReactionContainerShape || shape instanceof ReactionStepShape
					|| shape instanceof SpeciesContextShape
					|| shape instanceof ReactantShape
					|| shape instanceof ProductShape
					|| shape instanceof CatalystShape
					|| shape instanceof ReactionRuleDiagramShape
					|| shape instanceof RuleParticipantSignatureDiagramShape) {
				return true;
			}
		}
		if (menuAction.equals(CartoonToolMiscActions.AddSpecies.MENU_ACTION)) {
			return false; // New Species Here (see createHereItems) does it now, where the menu was opened
		}
		if (menuAction.equals(CartoonToolMiscActions.SearchReactions.MENU_ACTION)) {
			if (shape instanceof ReactionContainerShape) {
				return true;
			}
		}

		if (menuAction.equals(CartoonToolSaveAsImageActions.MenuAction.MENU_ACTION)) {
			if (shape instanceof ReactionContainerShape) {
				return true;
			}
		}
		if (menuAction.equals(CartoonToolMiscActions.Properties.MENU_ACTION)) {
			if (shape instanceof ReactionStepShape
					|| shape instanceof SpeciesContextShape
					|| shape instanceof ReactantShape
					|| shape instanceof ProductShape
					|| shape instanceof CatalystShape
					|| shape instanceof ReactionContainerShape) {
				return true;
			}
		}
		GraphViewAction paintingAction = ActionUtil.getAction(paintingActions, menuAction);
		if(paintingAction != null) {
			return paintingAction.canBeAppliedToShape(shape);
		}
		GraphViewAction groupAction = ActionUtil.getAction(groupActions, menuAction);
		if(groupAction != null) {
			return groupAction.canBeAppliedToShape(shape);
		}
		return false;
	}

	@Override
	public boolean shapeHasMenuActionEnabled(Shape shape, String menuAction) {

		if (menuAction.equals(CartoonToolMiscActions.Properties.MENU_ACTION)) {
			if (shape instanceof CatalystShape) {
				return false;
			}
		}
		if (menuAction.equals(CartoonToolMiscActions.SearchReactions.MENU_ACTION)) {
			if (!(shape instanceof ReactionContainerShape)
					|| !getReactionCartoon().getStructureSuite().getStructures().contains(
							shape.getModelObject())) {
				return false;
			}
		}
		GraphViewAction paintingAction = ActionUtil.getAction(paintingActions, menuAction);
		if(paintingAction != null) {
			return paintingAction.isEnabledForShape(shape);
		}
		GraphViewAction groupAction = ActionUtil.getAction(groupActions, menuAction);
		if(groupAction != null) {
			return groupAction.isEnabledForShape(shape);
		}
		if (shape instanceof ReactionContainerShape) {
			if (menuAction.equals(CartoonToolEditActions.PasteNew.MENU_ACTION)) {
				ReactionSpeciesCopy reactionSpeciesCopy = (ReactionSpeciesCopy)VCellTransferable.getFromClipboard(VCellTransferable.REACTION_SPECIES_ARRAY_FLAVOR);
				if(reactionSpeciesCopy != null){
					Structure targetStructure = ((ReactionContainerShape) shape).getStructure();
					if(reactionSpeciesCopy.getReactStepArr() != null){
						for (int i = 0; i < reactionSpeciesCopy.getReactStepArr().length; i++) {
							if (!reactionSpeciesCopy.getReactStepArr()[i].getStructure().getClass().equals(targetStructure.getClass())) {
								return false;
							}
						}
					}
					return true;
				}else{
					return false;
				}
			}else if (menuAction.equals(CartoonToolEditActions.Delete.MENU_ACTION)) {
				if(((ReactionContainerShape) shape).getStructureSuite().getStructures().size() == 1){
					return false;
				}
			}
		}
		return true;
	}

	public void showReactionBrowserDialog(Structure struct,Point location) throws Exception{
		if(getReactionCartoon() == null || getDocumentManager() == null || getDialogOwner(getGraphPane()) == null){
			return;
		}
		
		DBReactionWizardPanel dbrqWiz = new DBReactionWizardPanel();
		dbrqWiz.setModel(getModel());
		dbrqWiz.setStructure(struct);
		dbrqWiz.setDocumentManager(getDocumentManager());
		dbrqWiz.setRXPasteInterface(ReactionCartoonTool.this);
		
		ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(this.getGraphPane());
		HelpContext.setPage(dbrqWiz, HelpIds.REACTION_SEARCH);
		ChildWindow childWindow = childWindowManager.addChildWindow( dbrqWiz, SEARCHABLE_REACTIONS_CONTEXT_OBJECT, "Create Reaction within "+struct.getTypeName()+" '" + struct.getName() + "'" );
		
		dbrqWiz.setChildWindow(childWindow); // this is needed so that the wizard can close itself.
		
		childWindow.setIsCenteredOnParent();
		childWindow.pack();
		childWindow.show();
	}

	// TO DO: allow user preferences for directory selection.
	public void showSaveReactionImageDialog() throws Exception {
		// set file filter
		String result = DialogUtils.showInputDialog0(getDialogOwner(getGraphPane()), "Enter pixel width of saved rxdiagram image (height will be proportional)", "800");
		int width = Integer.parseInt(result);
		SimpleFilenameFilter jpgFilter = new SimpleFilenameFilter("jpg");
		final java.io.File defaultFile = new java.io.File(getModel().getName()+".jpg");
		ClientServerManager csm = (ClientServerManager) getDocumentManager().getSessionManager();
		UserPreferences userPref = csm.getUserPreferences();
		File defaultPath = userPref.getCurrentDialogPath();
		VCFileChooser fileChooser = new VCFileChooser(defaultPath);
		fileChooser.setMultiSelectionEnabled(false);
		fileChooser.addChoosableFileFilter(jpgFilter);
		fileChooser.setSelectedFile(defaultFile);
		fileChooser.setDialogTitle("Save Image As...");
		// a hack to fix the jdk 1.2 problem (?) of losing the selected file
		// name once the user changes the directory.
		class FileChooserFix implements java.beans.PropertyChangeListener {
			public void propertyChange(java.beans.PropertyChangeEvent ev) {
				JFileChooser chooser = (JFileChooser) ev.getSource();
				if (JFileChooser.DIRECTORY_CHANGED_PROPERTY.equals(ev
						.getPropertyName())) {
					chooser.setSelectedFile(defaultFile);
				}
			}
		}
		fileChooser.addPropertyChangeListener(new FileChooserFix());
		// process user input
		if (fileChooser.showSaveDialog(getDialogOwner(getGraphPane())) == JFileChooser.APPROVE_OPTION) {
			java.io.File selectedFile = fileChooser.getSelectedFile();
			if (selectedFile != null) {
				if (selectedFile.exists()) {
					String question = DialogUtils.showWarningDialog(getDialogOwner(getGraphPane()), "Overwrite?", "Overwrite file: " + selectedFile.getPath() + "?", new String[]{"Yes","No"}, "Yes");
					if (!"Yes".equals(question)) {
						return;
					}
				}

				BufferedImage bufferedImage = ITextWriter.generateDocReactionsImage(this.getModel(),width);
				FileOutputStream reactionImageOutputStream = null;
				try{
					reactionImageOutputStream = new FileOutputStream(selectedFile);
					reactionImageOutputStream.write(ITextWriter.encodeJPEG(bufferedImage).toByteArray());
				}finally{
					try{if(reactionImageOutputStream != null){reactionImageOutputStream.close();}}catch(Exception e){e.printStackTrace();}
				}

				//reset the user preference for the default path, if needed.
				File newPath = selectedFile.getParentFile();
				if (!newPath.equals(defaultPath)) {
					userPref.setCurrentDialogPath(newPath);
				}
			}
		} 
	}

	// When drawing a reaction between compartments and multiple membranes are present (more than 1),
	// we ask the user to choose the membrane where the reaction will be placed
	private JPanel getJPanelMembraneChooser() {
		jPanelMembraneChooser = new JPanel();
		jPanelMembraneChooser.setLayout(new GridBagLayout());
//		jPanelNewIdentifier.setPreferredSize(new Dimension(725, 37));
//		jPanelNewIdentifier.setBorder(BorderFactory.createLineBorder(SystemColor.windowBorder, 2));
			
		int gridy = 0;		
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.insets = new Insets(3, 15, 3, 0);		// top left bottom right
		gbc.gridx = 0;
		gbc.gridy = gridy;
		gbc.anchor = GridBagConstraints.WEST;
		gbc.gridwidth = 2;
		jPanelMembraneChooser.add(new JLabel("Reactions between different compartments should be placed on a Membrane."), gbc);

		gridy++;
		gbc = new GridBagConstraints();
		gbc.insets = new Insets(3, 15, 3, 0);
		gbc.gridx = 0;
		gbc.gridy = gridy;
		gbc.anchor = GridBagConstraints.WEST;
		gbc.gridwidth = 2;
		jPanelMembraneChooser.add(new JLabel("Choose a Membrane and press OK, Cancel will place the Reaction in the Reactant compartment"), gbc);

		gridy++;
		gbc = new GridBagConstraints();
		gbc.insets = new Insets(3, 15, 3, 0);
		gbc.gridx = 0;
		gbc.gridy = gridy;
		gbc.anchor = GridBagConstraints.WEST;
		jPanelMembraneChooser.add(new JLabel("Provider: "), gbc);
		
		gbc = new GridBagConstraints();
		gbc.insets = new Insets(3, 5, 3, 4);
		gbc.gridx = 1;
		gbc.gridy = gridy;
		gbc.anchor = GridBagConstraints.WEST;
		jPanelMembraneChooser.add(getJComboBoxMembranes(), gbc);
		
		return jPanelMembraneChooser;
	}
	private JComboBox getJComboBoxMembranes() {
		if (jComboBoxMembranes == null) {
			jComboBoxMembranes = new JComboBox();
//			defaultComboBoxModelQualifier = new DefaultComboBoxModel();	// already allocated
			jComboBoxMembranes.setModel(defaultComboBoxModelMembranes);
			Dimension d = jComboBoxMembranes.getPreferredSize();
			jComboBoxMembranes.setMinimumSize(new Dimension(COMBO_MEMBRANES_WIDTH, d.height));
			jComboBoxMembranes.setPreferredSize(new Dimension(COMBO_MEMBRANES_WIDTH, d.height));
//			ComboboxToolTipRenderer renderer = new ComboboxToolTipRenderer();
//			jComboBoxMembranes.setRenderer(renderer);
		}
		return jComboBoxMembranes;
	}
	private void initializeComboBoxModelMembranes(List<Membrane> membranes) {
		defaultComboBoxModelMembranes.removeAllElements();
		for(Membrane membrane : membranes) {
			defaultComboBoxModelMembranes.addElement(membrane.getName());
		}
	}
//	public class ComboboxToolTipRenderer extends DefaultListCellRenderer {
//		List<String> tooltips;
//		@SuppressWarnings("rawtypes")
//		@Override
//		public Component getListCellRendererComponent(JList list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
//			Component comp;
//			if(value == null) {
//				comp = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
//			} else if(value instanceof DataType) {
//				DataType dt = (DataType)value;
//				comp = super.getListCellRendererComponent(list,dt.getDataTypeName(),index,isSelected,cellHasFocus);
//			} else if(value instanceof MIRIAMQualifier) {
//				MIRIAMQualifier mc = (MIRIAMQualifier)value;
//				comp = super.getListCellRendererComponent(list,mc.getDescription(),index,isSelected,cellHasFocus);
//			} else {
//				comp = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
//			}
//			if (-1 < index && null != value && null != tooltips) {
//				list.setToolTipText(tooltips.get(index));
//			}
//		return comp;
//		}
//		public void setTooltips(List<String> tooltips) {
//			this.tooltips = tooltips;
//		}
//	}
	
	public void showSimpleReactionPropertiesDialog(SimpleReactionShape simpleReactionShape) {
//		JFrame parent = (JFrame) GeneralGuiUtils.findTypeParentOfComponent(
//				getGraphPane(), JFrame.class);
//		SimpleReactionPanelDialog simpleReactionDialog = new SimpleReactionPanelDialog(
//				parent, true);
//		simpleReactionDialog.setSimpleReaction(simpleReactionShape.getSimpleReaction());
//		simpleReactionDialog.setTitle("Reaction Kinetics Editor");
//		ZEnforcer.showModalDialogOnTop(simpleReactionDialog, getJDesktopPane());
//		// cleanup listeners after window closed for GC
//		simpleReactionDialog.cleanupOnClose();
//		// update in case of name change (should really be a listener)
//		simpleReactionShape.refreshLabel();
//		getReactionCartoon().fireGraphChanged();
	}

	private void resetDropTargets(Boolean bDropTargetFlag,Boolean bStructureMode){
		Structure[] structures = getModel().getStructures();
		for (int i = 0; i < structures.length; i++) {
			((ReactionContainerShape)getGraphModel().getShapeFromModelObject(structures[i])).setDropTargetEnableLow(bDropTargetFlag,bStructureMode);
			((ReactionContainerShape)getGraphModel().getShapeFromModelObject(structures[i])).setDropTargetEnableHigh(bDropTargetFlag,bStructureMode);
		}
	}
	
	@Override
	public void updateMode(Mode newMode) {
		if (newMode == mode) {
			return;
		}
		resetMouseActionHistory();
		this.hoveredEdge = null;
		if (getReactionCartoon() != null) {
			getReactionCartoon().clearSelection();
			//turn off all structure drop targets
			resetDropTargets(null,null);
			getGraphPane().repaint();
		}
		this.mode = newMode;
		if(getGraphPane() != null){
			switch (mode){
			case LINE: case LINEDIRECTED: case LINECATALYST: case STEP: case FLUX:{
				getGraphPane().setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				break;
			}
			case SPECIES: case SELECT:{
				getGraphPane().setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
				break;
			}
			case STRUCTURE:{
				getGraphPane().setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				resetDropTargets(false,true);
				getGraphPane().repaint();
				break;
			}
			default:{
				System.out.println("ERROR: mode " + newMode + " not defined");
				break;
			}
			}
		}
		return;
	}

	protected void resetMouseActionHistory() {
		bMoving = false;
		movingShape = null;
		bRectStretch = false;
		rectShape = null;
		bLineStretch = false;
		startShape = null;
		edgeShape = null;
		startPointWorld = null;
		endPointWorld = null;
	}

	public void saveNodePositions() {
		saveDiagram();
	}
	
}
