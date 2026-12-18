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

import org.vcell.util.gui.TrashIcon;
import org.vcell.util.gui.SearchableToolBarArea;
import org.vcell.util.gui.TableRowActions;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;
import cbit.vcell.client.laf.VCellColors;
import cbit.vcell.client.laf.VCellLookAndFeel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.beans.PropertyVetoException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import javax.swing.Box;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.BorderFactory;
import javax.swing.JTabbedPane;
import javax.swing.JToolBar;
import javax.swing.JTable;
import javax.swing.TransferHandler;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

import org.vcell.model.rbm.MolecularType;
import org.vcell.model.rbm.RbmNetworkGenerator.CompartmentMode;
import org.vcell.model.rbm.RbmUtils;
import org.vcell.model.rbm.SpeciesPattern;
import org.vcell.pathway.BioPaxObject;
import org.vcell.pathway.Conversion;
import org.vcell.pathway.EntityImpl;
import org.vcell.relationship.RelationshipObject;
import org.vcell.sybil.models.miriam.MIRIAMQualifier;
import org.vcell.util.Displayable;
import org.vcell.util.Pair;
import org.vcell.util.UserCancelException;
import org.vcell.util.document.Identifiable;
import org.vcell.util.gui.DefaultScrollTableActionManager;
import org.vcell.util.gui.DefaultScrollTableCellRenderer;
import org.vcell.util.gui.DialogUtils;
import org.vcell.util.gui.EditorScrollTable;
import org.vcell.util.gui.JTabbedPaneEnhanced;
import org.vcell.util.gui.VCellIcons;
import org.vcell.util.gui.sorttable.SortPreference;

import cbit.gui.ModelProcessEquation;
import cbit.gui.TextFieldAutoCompletion;
import cbit.gui.graph.GraphModel;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.meta.MiriamManager;
import cbit.vcell.biomodel.meta.MiriamManager.MiriamRefGroup;
import cbit.vcell.client.ChildWindowListener;
import cbit.vcell.client.ChildWindowManager;
import cbit.vcell.client.ChildWindowManager.ChildWindow;
import cbit.vcell.client.PopupGenerator;
import cbit.vcell.client.UserMessage;
import cbit.vcell.client.constants.GuiConstants;
import cbit.vcell.client.desktop.biomodel.DocumentEditorTreeModel.DocumentEditorTreeFolderClass;
import cbit.vcell.client.desktop.biomodel.SelectionManager.ActiveView;
import cbit.vcell.client.desktop.biomodel.SelectionManager.ActiveViewID;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.graph.MolecularTypeSmallShape;
import cbit.vcell.graph.SpeciesPatternSmallShape;
import cbit.vcell.graph.gui.ReactionCartoonEditorPanel;
import cbit.vcell.graph.gui.ReactionCartoonTool;
import cbit.vcell.graph.gui.StructureToolShapeIcon;
import cbit.vcell.graph.structures.AllStructureSuite;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.model.BioModelEntityObject;
import cbit.vcell.model.Feature;
import cbit.vcell.model.Kinetics;
import cbit.vcell.model.Membrane;
import cbit.vcell.model.Model;
import cbit.vcell.model.Model.RbmModelContainer;
import cbit.vcell.model.ModelException;
import cbit.vcell.model.ModelProcess;
import cbit.vcell.model.ModelProcessDynamics;
import cbit.vcell.model.Product;
import cbit.vcell.model.ProductPattern;
import cbit.vcell.model.RbmKineticLaw;
import cbit.vcell.model.RbmObservable;
import cbit.vcell.model.Reactant;
import cbit.vcell.model.ReactantPattern;
import cbit.vcell.model.ReactionParticipant;
import cbit.vcell.model.ReactionRule;
import cbit.vcell.model.ReactionStep;
import cbit.vcell.model.SimpleReaction;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.model.Structure;
import cbit.vcell.model.common.VCellErrorMessages;
import cbit.vcell.parser.AutoCompleteSymbolFilter;
import cbit.vcell.parser.ExpressionBindingException;
import cbit.vcell.parser.SymbolTableEntry;
import org.vcell.client.logicalwindow.LWSize;

@SuppressWarnings("serial")
public class BioModelEditorModelPanel extends DocumentEditorSubPanel implements Model.Owner {
	protected static final String PROPERTY_NAME_BIO_MODEL = "bioModel";
	/** The help page about the open tab. */
	String helpPage() {
		int index = this.tabbedPane == null ? -1 : this.tabbedPane.getSelectedIndex();
		if (index < 0) return null;
		String title = this.tabbedPane.getTitleAt(index);
		if (ModelPanelTabID.reaction_diagram.name.equals(title)) return HelpIds.REACTION_DIAGRAM;
		if (ModelPanelTabID.reaction_table.name.equals(title)) return HelpIds.REACTIONS;
		if (ModelPanelTabID.structure_table.name.equals(title)) return HelpIds.STRUCTURES;
		if (ModelPanelTabID.species_table.name.equals(title)) return HelpIds.SPECIES;
		if (ModelPanelTabID.species_definitions_table.name.equals(title)) return HelpIds.MOLECULES;
		if (ModelPanelTabID.observables_table.name.equals(title)) return HelpIds.OBSERVABLES;
		return HelpIds.PHYSIOLOGY;
	}

	public enum ModelPanelTabID {
//		structure_diagram("Structure Diagram"),
		reaction_diagram("Reaction Diagram"),
		reaction_table("Reactions"),
		structure_table("Structures"),
		species_table("Species"),
		species_definitions_table(MolecularType.typeName + "s"),
		observables_table("Observables");
		
		private String name = null;
		ModelPanelTabID(String name) {
			this.name = name;
		}
		final String getName() {
			return name;
		}
	}
	
	private class ModelPanelTab {
		ModelPanelTabID id;
		JComponent component = null;
		Icon icon = null;
		ModelPanelTab(ModelPanelTabID id, JComponent component, Icon icon) {
			this.id = id;
			this.component = component;
			this.icon = icon;
		}
		final String getName() {
			return id.getName();
		}
		final JComponent getComponent() {
			return component;
		}
		final Icon getIcon() {
			return icon;
		}
	}
	
	private ModelPanelTab modelPanelTabs[] = new ModelPanelTab[ModelPanelTabID.values().length]; 

	private JButton deleteButton = null;
	private JButton pathwayButton = null;
	private final java.util.Map<Integer, JButton> addButtons = new java.util.LinkedHashMap<>(); // each table's Add row, by its tab
	private JPopupMenu pathwayPopupMenu = null;
	private JMenuItem showPathwayMenuItem = null;
	private JMenuItem editPathwayMenuItem = null;
	private EditorScrollTable structuresTable = null;
	private EditorScrollTable reactionsTable = null;
	private EditorScrollTable speciesTable = null;
	private EditorScrollTable molecularTypeTable = null;
	private EditorScrollTable observablesTable = null;
	private BioModelEditorStructureTableModel structureTableModel = null;
	private BioModelEditorReactionTableModel reactionTableModel = null;
	private BioModelEditorSpeciesTableModel speciesTableModel = null;
	private MolecularTypeTableModel molecularTypeTableModel = null;
	private ObservableTableModel observableTableModel = null;
	private BioModel bioModel;
	private JTextField textFieldSearch = null;
	private JTabbedPane tabbedPane = null;
	private JDialog viewReactionRulesDialog = null;
	
//	private CartoonEditorPanelFixed cartoonEditorPanel = null;
	private ReactionCartoonEditorPanel reactionCartoonEditorPanel = null;

	private InternalEventHandler eventHandler = new InternalEventHandler();
//	private ChangeListener changeListener = new ChangeListener() {
//		@Override
//		public void stateChanged(ChangeEvent e) {
//			final String prologue = "<html><b>";
//			final String epilogue = "</html></b>";
//			JTabbedPane sourceTabbedPane = (JTabbedPane) e.getSource();		// sourceTabbedPane == this.tabbedPane
//			int numTabs = sourceTabbedPane.getTabCount();
//			for(int i = 0; i < numTabs; i++) {
//				String curTitle = sourceTabbedPane.getTitleAt(i);
//				if(curTitle.startsWith(prologue)) {
//					curTitle = curTitle.substring(prologue.length());
//					curTitle = curTitle.substring(0, curTitle.indexOf(epilogue));
//					tabbedPane.setTitleAt(i, curTitle);
//				}
//			}
//			int index = sourceTabbedPane.getSelectedIndex();
//			System.out.println("Tab changed to: " + sourceTabbedPane.getTitleAt(index));
//			String selectedTitle = sourceTabbedPane.getTitleAt(index);	// we know it's clean of prologue or epilogue
//			selectedTitle = prologue + selectedTitle + epilogue;
//			tabbedPane.setTitleAt(index, selectedTitle);
//		}
//	};

	private SearchableToolBarArea tableToolBarArea; // over whichever table shows: its New buttons, Delete, Pathway Links, search
	private JButton diagramDeleteButton = null; // in the diagram's tool bar: Delete, as the row below the tables has it
	private JButton diagramPathwayButton = null; // and Pathway Links
	private PhysiologyRelationshipPanel relationshipPanel;
	
	private class InternalEventHandler implements ActionListener, PropertyChangeListener, ListSelectionListener, ChangeListener, MouseListener, DocumentListener, KeyListener {

		public void propertyChange(PropertyChangeEvent evt) {
			if (evt.getSource() == BioModelEditorModelPanel.this && evt.getPropertyName().equals(PROPERTY_NAME_BIO_MODEL)) {
				bioModelChange();
			} else if (evt.getPropertyName().equals(GraphModel.PROPERTY_NAME_SELECTED)) {
				Object[] selectedObjects = (Object[]) evt.getNewValue();
				setSelectedObjects(selectedObjects);
			} else if (evt.getSource() == reactionCartoonEditorPanel && evt.getPropertyName().equals(ReactionCartoonEditorPanel.PROPERTY_NAME_FLOATING)) {
				floatDiagramView((Boolean) evt.getNewValue());
			} else if(evt.getSource() instanceof Model && evt.getPropertyName().equals(RbmModelContainer.PROPERTY_NAME_MOLECULAR_TYPE_LIST)) {
//				ArrayList<MolecularType> mtList = (ArrayList<MolecularType>)evt.getNewValue();
//				if(mtList.isEmpty() || mtList.size() == 0) {
//					if(tabbedPane.getComponents().length == ModelPanelTabID.observables_table.ordinal()+1) {
//						tabbedPane.removeTabAt(ModelPanelTabID.observables_table.ordinal());
//					}
//				} else {
//					ModelPanelTab tab = modelPanelTabs[ModelPanelTabID.observables_table.ordinal()];
//					tab.getComponent().setBorder(GuiConstants.TAB_PANEL_BORDER);
//					tabbedPane.addTab(tab.getName(), tab.getIcon(), tab.getComponent());
//				}
			}
		}
		
		public void actionPerformed(ActionEvent e) {
			if (e.getSource() == deleteButton) {
				deleteButtonPressed();
			} else if (e.getSource() == pathwayButton) {
				getPathwayPopupMenu().show(pathwayButton, 0, pathwayButton.getHeight());
			} else if (e.getSource() == showPathwayMenuItem) {
				showPathwayLinks();
			} else if (e.getSource() == editPathwayMenuItem) {
				editPathwayLinks();
			}
		}

		public void valueChanged(ListSelectionEvent e) {
			if (bioModel == null || e.getValueIsAdjusting()) {
				return;
			}
			if (e.getSource() instanceof ListSelectionModel) {
				tableSelectionChanged();
			}
		}

		public void stateChanged(ChangeEvent e) {
			if (e.getSource() == tabbedPane) {
				tabbedPaneSelectionChanged();
			}
		}

		public void mouseClicked(MouseEvent e) {
			if (e.getSource() == tabbedPane) {
				showDiagramView();
			} else if (e.getClickCount() == 2) {
				if(e.getSource() == reactionsTable) {
					EditorScrollTable table = reactionsTable;
					int row = table.getSelectedRow();
					int col = table.getSelectedColumn();
					Object tableSelection = table.getValueAt(row, col);
					if(col == BioModelEditorReactionTableModel.COLUMN_LINK && tableSelection instanceof BioPaxObject) {
						selectionManager.followHyperlink(new ActiveView(null,DocumentEditorTreeFolderClass.PATHWAY_DIAGRAM_NODE, ActiveViewID.pathway_diagram),new Object[]{tableSelection});
					} else if(col == BioModelEditorReactionTableModel.COLUMN_NOTES) {
						Object entity = currentSelectedTableModel.getValueAt(row);
						selectionManager.firePropertyChange(SelectionManager.PROPERTY_NAME_SELECTED_PANEL, null, selectionManager.getAnnotationNavigator(entity));
					}
				} else if(e.getSource() == speciesTable) {
					EditorScrollTable table = speciesTable;
					int row = table.getSelectedRow();
					int col = table.getSelectedColumn();
					Object tableSelection = table.getValueAt(row, col);
					if(col == BioModelEditorSpeciesTableModel.COLUMN_LINK && tableSelection instanceof BioPaxObject) {
						selectionManager.followHyperlink(new ActiveView(null, DocumentEditorTreeFolderClass.PATHWAY_DIAGRAM_NODE, ActiveViewID.pathway_diagram), new Object[]{tableSelection});
					} else if(col == BioModelEditorSpeciesTableModel.COLUMN_NOTES) {
						Object entity = currentSelectedTableModel.getValueAt(row);
						selectionManager.firePropertyChange(SelectionManager.PROPERTY_NAME_SELECTED_PANEL, null, selectionManager.getAnnotationNavigator(entity));
					}
				} else if(e.getSource() == molecularTypeTable) {
					EditorScrollTable table = molecularTypeTable;
					int row = table.getSelectedRow();
					int col = table.getSelectedColumn();
					Object tableSelection = table.getValueAt(row, col);
					if(col == MolecularTypeTableModel.Column.link.ordinal() && tableSelection instanceof BioPaxObject) {
						selectionManager.followHyperlink(new ActiveView(null,DocumentEditorTreeFolderClass.PATHWAY_DIAGRAM_NODE, ActiveViewID.pathway_diagram),new Object[]{tableSelection});
					} else if(col == MolecularTypeTableModel.Column.notes.ordinal()) {
						Object entity = currentSelectedTableModel.getValueAt(row);
						selectionManager.firePropertyChange(SelectionManager.PROPERTY_NAME_SELECTED_PANEL, null, selectionManager.getAnnotationNavigator(entity));
					}
				} else if(e.getSource() == observablesTable) {
					EditorScrollTable table = observablesTable;
					int row = table.getSelectedRow();
					int col = table.getSelectedColumn();
					if(col == ObservableTableModel.Column.notes.ordinal()) {
						Object entity = currentSelectedTableModel.getValueAt(row);
						selectionManager.firePropertyChange(SelectionManager.PROPERTY_NAME_SELECTED_PANEL, null, selectionManager.getAnnotationNavigator(entity));
					}
					
				} else if(e.getSource() == structuresTable) {
					EditorScrollTable table = structuresTable;
					int row = table.getSelectedRow();
					int col = table.getSelectedColumn();
					if(col == BioModelEditorStructureTableModel.COLUMN_NOTES) {
						Object entity = currentSelectedTableModel.getValueAt(row);
						selectionManager.firePropertyChange(SelectionManager.PROPERTY_NAME_SELECTED_PANEL, null, selectionManager.getAnnotationNavigator(entity));
					}
				}
/*				
				BioModelEditorReactionTableModel.COLUMN_NOTES
				BioModelEditorSpeciesTableModel.COLUMN_NOTES
				MolecularTypeTableModel.Column.notes.ordinal()
				ObservableTableModel.Column.notes.ordinal()
				BioModelEditorStructureTableModel.COLUMN_NOTES
*/
				
					// TODO: different behavior depending on whether we clicked on icon vs. the rest of the cell's body
//					if(col == MolecularTypeTableModel.Column.link.ordinal()) {
//						Point whereClicked = e.getPoint();
//						Rectangle cellRectangle = table.getCellRect(row, col, true);
//						Icon icon = VCellIcons.noteIcon;
//						Rectangle iconRectangle = new Rectangle(cellRectangle.x, cellRectangle.y, icon.getIconWidth(), icon.getIconHeight());
//						if(iconRectangle.contains(whereClicked)) {
//							// if we clicked in the annotation icon general area we navigate to that panel.
//							selectionManager.firePropertyChange(SelectionManager.PROPERTY_NAME_SELECTED_PANEL, null, selectionManager.getAnnotationNavigator());
//						} else {
//							Object tableSelection = table.getValueAt(row, col);
//							if(tableSelection instanceof BioPaxObject) {
//								// if we have a link to a BioPaxObject, navigate to it
//								selectionManager.followHyperlink(new ActiveView(null,DocumentEditorTreeFolderClass.PATHWAY_DIAGRAM_NODE, ActiveViewID.pathway_diagram),new Object[]{tableSelection});
//							}
//						}
//					}
			}
		}
		public void mousePressed(MouseEvent e) {
		}
		public void mouseReleased(MouseEvent e) {
		}
		public void mouseEntered(MouseEvent e) {
		}
		public void mouseExited(MouseEvent e) {
		}

		public void insertUpdate(DocumentEvent e) {
			search();
		}

		public void removeUpdate(DocumentEvent e) {
			search();
		}

		public void changedUpdate(DocumentEvent e) {
			search();
		}
		
		public void keyTyped(KeyEvent e) {
		}
		
		public void keyReleased(KeyEvent e) {
		}
		
		public void keyPressed(KeyEvent e) {
			if (e.getModifiersEx() == 0) {
				if (e.getKeyCode() == KeyEvent.VK_DELETE || e.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
					deleteButtonPressed();
				}
			}
		}
	}
	
	/**
	 * Right click menu of the Reactions, Species, Molecules and Observables tables, on top:
	 * - "Copy Selection": same as Ctrl+C (JTable's own copy), the selected rows with their cells as tab separated text
	 * - "Copy BioNetGen Definition": the plain BioNetGen Definition of each selected row, one per line, in table order;
	 *   rows without a definition (e.g. a species without a pattern) are skipped
	 * then the usual "Specify Column Value for Selected Row(s)" items of DefaultScrollTableActionManager.
	 */
	private static class BnglCopyScrollTableActionManager extends DefaultScrollTableActionManager {
		private final BnglDefinitionProvider definitionProvider;
		private final JMenuItem copySelectionMenuItem = new JMenuItem("Copy Selection");
		private final JMenuItem copyMenuItem = new JMenuItem("Copy BioNetGen Definition");
		private final JSeparator copySeparator = new JSeparator();

		BnglCopyScrollTableActionManager(JTable table, BnglDefinitionProvider definitionProvider) {
			super(table);
			this.definitionProvider = definitionProvider;
			// runs the table's own copy action, the one Ctrl+C runs
			copySelectionMenuItem.addActionListener(e -> TransferHandler.getCopyAction().actionPerformed(
					new ActionEvent(ownerTable, ActionEvent.ACTION_PERFORMED, "copy")));
			copyMenuItem.addActionListener(e -> copySelectedDefinitions());
		}

		@Override
		protected void constructPopupMenu() {
			// super returns early, without clearing the menu, when no selected cell is editable;
			// clear it first so we never show the items of a previous right click
			if (popupMenu != null) {
				popupMenu.removeAll();
			}
			super.constructPopupMenu();
			if (popupMenu == null) {
				popupMenu = new JPopupMenu();
			}
			// super puts its label first; the label alone (no column item after it) is useless, drop it
			if (popupMenu.getComponentCount() == 1 && popupMenu.getComponent(0) == popupLabel) {
				popupMenu.removeAll();
			}
			if (ownerTable.getSelectedRowCount() == 0) {
				return;		// right click below the last row: nothing to copy, no Copy items
			}
			if (popupMenu.getComponentCount() > 0) {
				popupMenu.insert(copySeparator, 0);
			}
			popupMenu.insert(copyMenuItem, 0);
			popupMenu.insert(copySelectionMenuItem, 0);
			copyMenuItem.setEnabled(!getSelectedDefinitions().isEmpty());
		}

		private String getSelectedDefinitions() {
			return Arrays.stream(ownerTable.getSelectedRows())
					.mapToObj(definitionProvider::getBnglDefinition)
					.filter(definition -> definition != null && !definition.isEmpty())
					.collect(Collectors.joining(System.lineSeparator()));
		}

		private void copySelectedDefinitions() {
			popupMenu.setVisible(false);
			String text = getSelectedDefinitions();
			if (!text.isEmpty()) {
				Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
			}
		}
	}

	public BioModelEditorModelPanel() {
		super();
		addPropertyChangeListener(eventHandler);
		initialize();
	}
	
	public void specialLayout(){
		reactionCartoonEditorPanel.specialLayout();
	}
	private BioModelEntityObject getSelectedBioModelEntityObject() {
		BioModelEntityObject selectedBioModelEntityObject = null;
		ArrayList<Object> selectedObjects = selectionManager.getSelectedObjects(BioModelEntityObject.class);
		if (selectedObjects.size() == 1) {				
			if (selectedObjects.size() == 1 && selectedObjects.get(0) instanceof BioModelEntityObject) {
				selectedBioModelEntityObject = (BioModelEntityObject) selectedObjects.get(0);
			}
		}
		return selectedBioModelEntityObject;
	}
	private void refreshButtons() {
		int selectedIndex = tabbedPane.getSelectedIndex();
		this.refreshAddRows();
		this.moveTableToolBar();
		deleteButton.setEnabled(false);
		pathwayButton.setEnabled(false);
		getShowPathwayMenuItem().setEnabled(false);
		Object[] selectedObjects = null;
		if (selectedIndex == ModelPanelTabID.reaction_diagram.ordinal()) {
			selectedObjects = reactionCartoonEditorPanel.getReactionCartoon().getSelectedObjects();
//		} else if (selectedIndex == ModelPanelTabID.structure_diagram.ordinal()) {
//			selectedObjects = cartoonEditorPanel.getStructureCartoon().getSelectedObjects();
		} else {
			computeCurrentSelectedTable();
			if (currentSelectedTableModel != null) {
				int[] rows = currentSelectedTable.getSelectedRows();
				ArrayList<Object> objectList = new ArrayList<Object>();
				for (int r = 0; r < rows.length; r ++) {
					Object object = currentSelectedTableModel.getValueAt(rows[r]);
					if (object != null) {
						objectList.add(object);
					}
				}
				selectedObjects = objectList.toArray(new Object[0]);
			}
		}
		if (selectedObjects != null) {
			if(ReactionCartoonTool.checkAllCatalyst(selectedObjects)) {
				deleteButton.setEnabled(false);
			}else {
				deleteButton.setEnabled(selectedObjects.length > 0);
			}
			if (selectedObjects.length == 1 && selectedObjects[0] instanceof BioModelEntityObject) {
				pathwayButton.setEnabled(true);
				if (bioModel.getRelationshipModel().getRelationshipObjects((BioModelEntityObject) selectedObjects[0]).size() > 0) {
					getShowPathwayMenuItem().setEnabled(true);
				}
			}
		}
	}

	public void tabbedPaneSelectionChanged() {
		textFieldSearch.setText(null);
		reactionTableModel.setSearchText(null);
		structureTableModel.setSearchText(null);
		speciesTableModel.setSearchText(null);
		molecularTypeTableModel.setSearchText(null);
		observableTableModel.setSearchText(null);
		
		int selectedIndex = tabbedPane.getSelectedIndex();
		ActiveView activeView = null;
		if (selectedIndex == ModelPanelTabID.reaction_table.ordinal()) {
			activeView = new ActiveView(null, DocumentEditorTreeFolderClass.REACTIONS_NODE, ActiveViewID.reactions);
		} else if (selectedIndex == ModelPanelTabID.structure_table.ordinal()) {
			activeView = new ActiveView(null, DocumentEditorTreeFolderClass.STRUCTURES_NODE, ActiveViewID.structures);
		} else if (selectedIndex == ModelPanelTabID.species_table.ordinal()) {
			activeView = new ActiveView(null, DocumentEditorTreeFolderClass.SPECIES_NODE, ActiveViewID.species);
		} else if (selectedIndex == ModelPanelTabID.species_definitions_table.ordinal()) {
			activeView = new ActiveView(null, DocumentEditorTreeFolderClass.MOLECULAR_TYPES_NODE, ActiveViewID.species_definitions);
		} else if (selectedIndex == ModelPanelTabID.observables_table.ordinal()) {
			activeView = new ActiveView(null, DocumentEditorTreeFolderClass.OBSERVABLES_NODE, ActiveViewID.observables);
		} else if (selectedIndex == ModelPanelTabID.reaction_diagram.ordinal()) {
			activeView = new ActiveView(null, DocumentEditorTreeFolderClass.REACTION_DIAGRAM_NODE, ActiveViewID.reaction_diagram);
//		} else if (selectedIndex == ModelPanelTabID.structure_diagram.ordinal()) {
//			activeView = new ActiveView(null, DocumentEditorTreeFolderClass.STRUCTURE_DIAGRAM_NODE, ActiveViewID.structure_diagram);
		}
		if (activeView != null) {
			setActiveView(activeView);
		}
		refreshButtons();
	}

	@Override
	public void onSelectedObjectsChange(Object[] selectedObjects) {
		reactionCartoonEditorPanel.getReactionCartoon().setSelectedObjects(selectedObjects);
		reactionCartoonEditorPanel.selectedObjectsChanged();
//		cartoonEditorPanel.getStructureCartoon().setSelectedObjects(selectedObjects);
		setTableSelections(selectedObjects, structuresTable, structureTableModel);
		setTableSelections(selectedObjects, reactionsTable, reactionTableModel);
		setTableSelections(selectedObjects, speciesTable, speciesTableModel);
		setTableSelections(selectedObjects, molecularTypeTable, molecularTypeTableModel);
		setTableSelections(selectedObjects, observablesTable, observableTableModel);
		refreshButtons();
	}

	private JMenuItem getShowPathwayMenuItem() {
		if (showPathwayMenuItem == null) {
			showPathwayMenuItem = new JMenuItem("Show Linked Pathway Objects");
			showPathwayMenuItem.addActionListener(eventHandler);			
		}
		return showPathwayMenuItem;
	}
	// Delete and Pathway Links in the diagram's tool bar, enabled as the row's are, and Pathway Links in its right-click menu
	private void addDiagramTools() {
		this.diagramDeleteButton = new JButton(new TrashIcon());
		this.diagramDeleteButton.setName("DiagramDeleteButton");
		this.diagramDeleteButton.setToolTipText("Delete the selected items");
		this.diagramDeleteButton.getAccessibleContext().setAccessibleName("Delete");
		ReactionCartoonEditorPanel.setToolBarButtonSizes(this.diagramDeleteButton);
		this.diagramDeleteButton.addActionListener(e -> this.deleteButtonPressed());
		this.diagramPathwayButton = new JButton("\u25BE", VCellIcons.linkIcon);
		this.diagramPathwayButton.setName("DiagramPathwayLinksButton");
		this.diagramPathwayButton.setToolTipText("Pathway Links of the selected item");
		this.diagramPathwayButton.getAccessibleContext().setAccessibleName("Pathway Links");
		this.diagramPathwayButton.setHorizontalTextPosition(SwingConstants.RIGHT);
		this.diagramPathwayButton.setIconTextGap(1);
		this.diagramPathwayButton.addActionListener(e -> this.getPathwayPopupMenu().show(this.diagramPathwayButton, 0, this.diagramPathwayButton.getHeight()));
		BioModelEditorModelPanel.mirrorEnabled(this.deleteButton, this.diagramDeleteButton);
		BioModelEditorModelPanel.mirrorEnabled(this.pathwayButton, this.diagramPathwayButton);
		this.reactionCartoonEditorPanel.setHostTools(java.util.List.of(this.diagramDeleteButton, this.diagramPathwayButton));
		this.reactionCartoonEditorPanel.setHostMenuItems(() -> java.util.List.of(this.createPathwayLinksMenu()));
	}

	// The tables' tool bar: the New buttons (each table shows those that apply), and at the right Delete, Pathway Links
	// and the search, which shows the rows that match in the search's place; Cmd-F / Ctrl-F opens it
	private void createTableToolBar() {
		JToolBar tools = new JToolBar();
		tools.setName("ModelTableToolBar");
		tools.setFloatable(false);
		tools.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
		// New is each table's last row; Duplicate and Delete, each row's buttons
		this.tableToolBarArea = new SearchableToolBarArea("Model", tools, "the table", "shows only the rows that match", () -> {
			this.computeCurrentSelectedTable();
			if (null != this.currentSelectedTable) this.currentSelectedTable.requestFocusInWindow();
		});
		this.tableToolBarArea.addTrailingTool(pathwayButton, 0);
		this.tableToolBarArea.bindSearchKey(this, "searchTable");
		textFieldSearch = this.tableToolBarArea.getSearchField();
	}

	// a table, in a tab of its own, with room above it for the tables' tool bar
	private static JComponent underToolBar(EditorScrollTable table) {
		JPanel tab = new JPanel(new BorderLayout());
		tab.setName(table.getName() + "Tab");
		JComponent scrollPane = table.getEnclosingScrollPane();
		scrollPane.setBorder(BorderFactory.createEmptyBorder());
		tab.add(scrollPane, BorderLayout.CENTER);
		return tab;
	}

	// the tables' tool bar, over the table showing (the diagram has a tool bar of its own)
	private void moveTableToolBar() {
		int selectedIndex = tabbedPane.getSelectedIndex();
		if (selectedIndex < 0 || selectedIndex == ModelPanelTabID.reaction_diagram.ordinal()) return;
		if (!(tabbedPane.getComponentAt(selectedIndex) instanceof JPanel tab) || this.tableToolBarArea.getParent() == tab) return;
		tab.add(this.tableToolBarArea, BorderLayout.NORTH);
		tab.revalidate();
		tab.repaint();
	}

	// a button enabled whenever another is
	private static void mirrorEnabled(JButton from, JButton to) {
		to.setEnabled(from.isEnabled());
		from.addPropertyChangeListener("enabled", e -> to.setEnabled(from.isEnabled()));
	}

	// Pathway Links, for the diagram's right-click menu: its two items, doing what the tool bar's menu does
	private javax.swing.JMenu createPathwayLinksMenu() {
		javax.swing.JMenu menu = new javax.swing.JMenu("Pathway Links");
		menu.setEnabled(this.pathwayButton.isEnabled());
		this.getPathwayPopupMenu(); // makes its items
		JMenuItem show = new JMenuItem(this.getShowPathwayMenuItem().getText());
		show.setEnabled(this.getShowPathwayMenuItem().isEnabled());
		show.addActionListener(e -> this.getShowPathwayMenuItem().doClick());
		JMenuItem edit = new JMenuItem(this.editPathwayMenuItem.getText());
		edit.addActionListener(e -> this.editPathwayMenuItem.doClick());
		menu.add(show);
		menu.add(edit);
		return menu;
	}

	private JPopupMenu getPathwayPopupMenu() {
		if (pathwayPopupMenu == null) {
			pathwayPopupMenu = new JPopupMenu();
			editPathwayMenuItem = new JMenuItem("Edit Pathway Links...");
			editPathwayMenuItem.addActionListener(eventHandler);
			pathwayPopupMenu.add(getShowPathwayMenuItem());
			pathwayPopupMenu.add(editPathwayMenuItem);
		}
		return pathwayPopupMenu;
	}
	
	private void initialize(){
		deleteButton = new JButton(new TrashIcon());
		deleteButton.setName("ModelDeleteButton");
		deleteButton.setToolTipText("Delete the selected items");
		deleteButton.getAccessibleContext().setAccessibleName("Delete");
		SearchableToolBarArea.setButtonSize(deleteButton);
		pathwayButton = new JButton("\u25BE", VCellIcons.linkIcon);
		pathwayButton.setName("ModelPathwayLinksButton");
		pathwayButton.setToolTipText("Pathway Links of the selected item");
		pathwayButton.getAccessibleContext().setAccessibleName("Pathway Links");
		pathwayButton.setHorizontalTextPosition(SwingConstants.RIGHT);
		pathwayButton.setIconTextGap(1);
		
		structuresTable = new EditorScrollTable();
		reactionsTable = new EditorScrollTable();

		speciesTable = new EditorScrollTable();
		molecularTypeTable = new EditorScrollTable();
		observablesTable = new EditorScrollTable();
		// Named so UI scripts and the debug bridge can address each table by name
		// rather than by its position in the container hierarchy.
		structuresTable.setName("StructuresTable");
		reactionsTable.setName("ReactionsTable");
		speciesTable.setName("SpeciesTable");
		molecularTypeTable.setName("MolecularTypeTable");
		observablesTable.setName("ObservablesTable");
		structureTableModel = new BioModelEditorStructureTableModel(structuresTable);
		reactionTableModel = new BioModelEditorReactionTableModel(reactionsTable);
		speciesTableModel = new BioModelEditorSpeciesTableModel(speciesTable);
		molecularTypeTableModel = new MolecularTypeTableModel(molecularTypeTable);
		observableTableModel = new ObservableTableModel(observablesTable);
		structuresTable.setModel(structureTableModel);
		reactionsTable.setModel(reactionTableModel);
		speciesTable.setModel(speciesTableModel);
		molecularTypeTable.setModel(molecularTypeTableModel);
		observablesTable.setModel(observableTableModel);
		// right click menu with "Copy BioNetGen Definition" (see BnglCopyScrollTableActionManager)
		reactionsTable.setScrollTableActionManager(new BnglCopyScrollTableActionManager(reactionsTable, reactionTableModel));
		speciesTable.setScrollTableActionManager(new BnglCopyScrollTableActionManager(speciesTable, speciesTableModel));
		molecularTypeTable.setScrollTableActionManager(new BnglCopyScrollTableActionManager(molecularTypeTable, molecularTypeTableModel));
		observablesTable.setScrollTableActionManager(new BnglCopyScrollTableActionManager(observablesTable, observableTableModel));
		
		reactionCartoonEditorPanel = new ReactionCartoonEditorPanel();
		reactionCartoonEditorPanel.addPropertyChangeListener(eventHandler);
		reactionCartoonEditorPanel.getReactionCartoonFull().addPropertyChangeListener(eventHandler);
		reactionCartoonEditorPanel.getReactionCartoonMolecule().addPropertyChangeListener(eventHandler);
		reactionCartoonEditorPanel.getReactionCartoonRule().addPropertyChangeListener(eventHandler);
//		cartoonEditorPanel  = new CartoonEditorPanelFixed();
//		cartoonEditorPanel.getStructureCartoon().addPropertyChangeListener(eventHandler);
		
		this.createTableToolBar();
		
		tabbedPane = new JTabbedPaneEnhanced();
		tabbedPane.setName("ModelTabbedPane");
		tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
		modelPanelTabs[ModelPanelTabID.reaction_diagram.ordinal()] = new ModelPanelTab(ModelPanelTabID.reaction_diagram, reactionCartoonEditorPanel, VCellIcons.diagramIcon);
//		modelPanelTabs[ModelPanelTabID.structure_diagram.ordinal()] = new ModelPanelTab(ModelPanelTabID.structure_diagram, cartoonEditorPanel, VCellIcons.structureIcon);
		modelPanelTabs[ModelPanelTabID.reaction_table.ordinal()] = new ModelPanelTab(ModelPanelTabID.reaction_table, BioModelEditorModelPanel.underToolBar(reactionsTable), VCellIcons.tableIcon);
		modelPanelTabs[ModelPanelTabID.structure_table.ordinal()] = new ModelPanelTab(ModelPanelTabID.structure_table, BioModelEditorModelPanel.underToolBar(structuresTable), VCellIcons.tableIcon);
		modelPanelTabs[ModelPanelTabID.species_table.ordinal()] = new ModelPanelTab(ModelPanelTabID.species_table, BioModelEditorModelPanel.underToolBar(speciesTable), VCellIcons.tableIcon);
		modelPanelTabs[ModelPanelTabID.species_definitions_table.ordinal()] = new ModelPanelTab(ModelPanelTabID.species_definitions_table, BioModelEditorModelPanel.underToolBar(molecularTypeTable), VCellIcons.tableIcon);
		modelPanelTabs[ModelPanelTabID.observables_table.ordinal()] = new ModelPanelTab(ModelPanelTabID.observables_table, BioModelEditorModelPanel.underToolBar(observablesTable), VCellIcons.tableIcon);
		this.installRowButtons();
		tabbedPane.addChangeListener(eventHandler);
		tabbedPane.addMouseListener(eventHandler);
		
		for (ModelPanelTab tab : modelPanelTabs) {
			tab.getComponent().setBorder(GuiConstants.TAB_PANEL_BORDER);
			tabbedPane.addTab(tab.getName(), tab.getIcon(), tab.getComponent());
		}
//		tabbedPane.addChangeListener(changeListener);
		
		setLayout(new BorderLayout());
		add(tabbedPane, BorderLayout.CENTER);
		this.moveTableToolBar();
						
		deleteButton.addActionListener(eventHandler);
		deleteButton.setEnabled(false);
		pathwayButton.addActionListener(eventHandler);
		pathwayButton.setEnabled(false);
		this.addDiagramTools();
		textFieldSearch.getDocument().addDocumentListener(eventHandler);
		structuresTable.getSelectionModel().addListSelectionListener(eventHandler);
		reactionsTable.getSelectionModel().addListSelectionListener(eventHandler);
		speciesTable.getSelectionModel().addListSelectionListener(eventHandler);
		molecularTypeTable.getSelectionModel().addListSelectionListener(eventHandler);
		observablesTable.getSelectionModel().addListSelectionListener(eventHandler);
		
		DefaultScrollTableCellRenderer tableRenderer = new DefaultScrollTableCellRenderer(){
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus,
					int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus,
						row, column);
				if (value instanceof Structure) {
					setText(((Structure)value).getName());
				} else if (value instanceof Kinetics) {
					setText(((Kinetics) value).getKineticsDescription().getDescription());
				} else if (value instanceof RbmKineticLaw) {
					setText(((RbmKineticLaw) value).getRateLawType().name());
				}
				return this;
			}			
		};
		
		RbmTableRenderer rbmTableRenderer = new RbmTableRenderer();
		structuresTable.setDefaultRenderer(Structure.class, tableRenderer);
		speciesTable.setDefaultRenderer(Structure.class, tableRenderer);
		reactionsTable.setDefaultRenderer(Structure.class, tableRenderer);
		reactionsTable.setDefaultRenderer(Kinetics.class, tableRenderer);
		reactionsTable.setDefaultRenderer(RbmKineticLaw.class, tableRenderer);
		reactionsTable.setDefaultRenderer(ModelProcessDynamics.class, tableRenderer);
		
		// Link to biopax object Table Cell Renderer
		DefaultScrollTableCellRenderer linkTableCellRenderer = new DefaultScrollTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus,
					int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				BioModelEntityObject bioModelEntityObject = null;
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					if (table.getModel() == reactionTableModel && reactionTableModel.getValueAt(row) instanceof BioModelEntityObject) {
						bioModelEntityObject = (BioModelEntityObject)reactionTableModel.getValueAt(row);
					} else if (table.getModel() == speciesTableModel){
						bioModelEntityObject = speciesTableModel.getValueAt(row);
					} else if(table.getModel() == molecularTypeTableModel) {
						bioModelEntityObject = molecularTypeTableModel.getValueAt(row);
					}
					if (bioModelEntityObject != null) {
						Set<RelationshipObject> relationshipSet = bioModel.getRelationshipModel().getRelationshipObjects(bioModelEntityObject);
						if (relationshipSet.size() > 0) {
							StringBuilder tooltip = new StringBuilder("<html>Links to Pathway objects:<br>");
							for (RelationshipObject ro : relationshipSet) {
								tooltip.append("<li>" + ro.getBioPaxObject() + "</li>");
							}
							if (!isSelected) {
								setForeground(VCellColors.getValueForeground());
							}
							String finalName = null;
							BioPaxObject bioPaxObject = relationshipSet.iterator().next().getBioPaxObject();
							if(bioPaxObject instanceof EntityImpl && ((EntityImpl)bioPaxObject).getName() != null && ((EntityImpl)bioPaxObject).getName().size() > 0) {
								finalName = ((EntityImpl)bioPaxObject).getName().get(0);
							} else if(bioPaxObject instanceof Conversion) {
								Conversion mp = (Conversion)bioPaxObject;
								finalName = "[" + bioPaxObject.getIDShort() + "]";
							} else {
								finalName = bioModelEntityObject.getName();
							}
							final int LIMIT = 40;
							final String DOTS = "...";
							if(finalName != null && finalName.length() > LIMIT){
								finalName = finalName.substring(0, LIMIT-DOTS.length()-1)+DOTS;
							}
							setText("<html><u>" + finalName + "</u></html>");
							setToolTipText(tooltip.toString());
						}
					}
				}
				return this;
			}
		};
		// Annotations icon column renderer
		DefaultScrollTableCellRenderer annotationTableCellRenderer = new DefaultScrollTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus,
					int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				Identifiable entity = null;
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					if (table.getModel() == reactionTableModel) {
						entity = (BioModelEntityObject)reactionTableModel.getValueAt(row);
					} else if (table.getModel() == speciesTableModel) {
						entity = speciesTableModel.getValueAt(row);
					} else if(table.getModel() == molecularTypeTableModel) {
						entity = molecularTypeTableModel.getValueAt(row);
					} else if(table.getModel() == observableTableModel) {
						entity = observableTableModel.getValueAt(row);
					} else if(table.getModel() == structureTableModel) {
						entity = structureTableModel.getValueAt(row);
					}
					if (entity != null) {
						if(isSelected) {
							setBackground(VCellColors.getSoftSelectionBackground());
						}
						Identifiable identifiable = AnnotationsPanel.getIdentifiable(entity);
						String freeText = bioModel.getVCMetaData().getFreeTextAnnotation(identifiable);
						MiriamManager miriamManager = bioModel.getVCMetaData().getMiriamManager();
						TreeMap<Identifiable, Map<MiriamRefGroup, MIRIAMQualifier>> miriamDescrHeir = miriamManager.getMiriamTreeMap();
						Map<MiriamRefGroup, MIRIAMQualifier> refGroupMap = miriamDescrHeir.get(identifiable);

						Icon icon1 = VCellIcons.issueGoodIcon;
						Icon icon2 = VCellIcons.issueGoodIcon;
						if(freeText != null && !freeText.isEmpty()) {
							icon2 = VCellIcons.noteIcon;
//							icon = VCellIcons.bookmarkIcon;
//							icon = VCellIcons.addIcon(icon, VCellIcons.linkIcon);
//							icon = VCellIcons.addIcon(icon, VCellIcons.certificateIcon);
//							icon = VCellIcons.addIcon(icon, VCellIcons.noteIcon);
						} 
						if(refGroupMap != null && !refGroupMap.isEmpty()) {
							icon1 = VCellIcons.linkIcon;
						}
						Icon icon = VCellIcons.addIcon(icon1, icon2);
						setIcon(icon);
					}
				}
				return this;
			}
		};

		DefaultScrollTableCellRenderer rbmReactionExpressionCellRenderer = new DefaultScrollTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus,
					int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == reactionTableModel) {
						selectedObject = reactionTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						if(selectedObject instanceof ReactionRule && value instanceof ModelProcessEquation) {
							String text = "<html>";
							text += "Reaction Rule";
							text += "</html>";
							setText(text);
						} else if(selectedObject instanceof ReactionRule && !(value instanceof ModelProcessEquation)) {
							throw new RuntimeException("Unexpected 'value' class.");
						} else if(selectedObject instanceof ReactionStep) {		// plain reaction, check if reactants have species pattern
							ReactionStep rs = (ReactionStep)selectedObject;
							String text = "<html>";
							for(int i = 0; i<rs.getNumReactants(); i++) {
								Reactant p = rs.getReactant(i);
								if(p.getSpeciesContext().hasSpeciesPattern()) {
									text += p.getStoichiometry()>1 ? (p.getStoichiometry()+"") : "";
									text += p.getName();			//		text += "<b>" + p.getName() + "</b>";
								} else {
									text += p.getStoichiometry()>1 ? (p.getStoichiometry()+"") : "";
									text += p.getName();
								}
								if(i < rs.getNumReactants()-1) {
									text += " + ";
								}
							}
							text += " -&gt; ";
							for(int i = 0; i<rs.getNumProducts(); i++) {
								Product p = rs.getProduct(i);
								if(p.getSpeciesContext().hasSpeciesPattern()) {
									text += p.getStoichiometry()>1 ? (p.getStoichiometry()+"") : "";
									text += p.getName();			//			text += "<b>" + p.getName() + "</b>";
								} else {
									text += p.getStoichiometry()>1 ? (p.getStoichiometry()+"") : "";
									text += p.getName();
								}
								if(i < rs.getNumProducts()-1) {
									text += " + ";
								}
							}								
							text += "</html>";
							setText(text);
						} else {
							throw new RuntimeException("Unexpected 'selectedObject' class");
						}
					}
				}
				return this;
			}
		};
		DefaultScrollTableCellRenderer rbmReactionDefinitionCellRenderer = new DefaultScrollTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus, int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == reactionTableModel) {
						selectedObject = reactionTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						// the text is built by the table model ("Copy BioNetGen Definition" uses it too), here it only becomes html
						String text = reactionTableModel.getBnglDefinition(row);
						if(text != null) {
							setText("<html>" + text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</html>");
						}
					}
				}
				return this;
			}
		};
		DefaultScrollTableCellRenderer rbmObservablePatternCellRenderer = new DefaultScrollTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus,
					int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == observableTableModel) {
						selectedObject = observableTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						if(selectedObject instanceof RbmObservable && value instanceof String) {
							RbmObservable o = (RbmObservable)selectedObject;
							String text = "<html>";
							for(int i=0; i<o.getSpeciesPatternList().size(); i++) {
								SpeciesPattern sp = o.getSpeciesPattern(i);
								text += RbmTableRenderer.toHtml(sp, isSelected);
								if(i<o.getSpeciesPatternList().size()-1) {
									text += " ";
								}
							}
							text = RbmUtils.appendSequence(text, o);
							text += "</html>";
							setText(text);
						}
					}
				}
				return this;
			}
		};
		DefaultScrollTableCellRenderer rbmSpeciesNameCellRenderer = new DefaultScrollTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus,
					int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == speciesTableModel) {
						selectedObject = speciesTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						if(selectedObject instanceof SpeciesContext) {
							SpeciesContext sc = (SpeciesContext)selectedObject;
							String text = "<html>";
							if(sc.hasSpeciesPattern()) {
								text += "<b>" + sc.getName() + "</b>";
							} else {
								text += sc.getName();
							}
							text += "</html>";
							setText(text);
						}
					}
				}
				return this;
			}
		};
		DefaultScrollTableCellRenderer reactionNameCellRenderer = new DefaultScrollTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table,
					Object value, boolean isSelected, boolean hasFocus,
					int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == reactionTableModel) {
						selectedObject = reactionTableModel.getValueAt(row);
					}
					setToolTipText(null);
					if (selectedObject != null) {
						if(selectedObject instanceof ReactionStep) {
							ReactionStep rs = (ReactionStep)selectedObject;
							String sbmlName = rs.getSbmlName();
							if(sbmlName != null && !sbmlName.isEmpty()) {
								String text = "<html>";
								text += sbmlName;
								text += "</html>";
								setToolTipText(text);
							} else {
								setToolTipText(rs.getDisplayName());
							}
						} else if(selectedObject instanceof ReactionRule) {
							ReactionRule rr = (ReactionRule)selectedObject;
							setToolTipText(rr.getDisplayName());
						}
					}
				}
				return this;
			}
		};
		
		//
		// this renderer only paints the molecular type small shape in the MolecularType Table
		//
		DefaultScrollTableCellRenderer rbmMolecularTypeShapeDepictionCellRenderer = new DefaultScrollTableCellRenderer() {
			MolecularTypeSmallShape stls = null;
			
			@Override
			public Component getTableCellRendererComponent(JTable table, Object value, 
					boolean isSelected, boolean hasFocus, int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == molecularTypeTableModel) {
						selectedObject = molecularTypeTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						if(selectedObject instanceof MolecularType) {
							MolecularType mt = (MolecularType)selectedObject;
							Graphics cellContext = table.getGraphics();
							if(mt != null) {
								stls = new MolecularTypeSmallShape(4, 3, mt, null, cellContext, mt, null, issueManager);
							}
						}
					} else {
						stls = null;
					}
				}
				return this;
			}
			@Override
			public void paintComponent(Graphics g) {
				super.paintComponent(g);
				if(stls != null) {
					stls.paintCentered(g, this);
				}
			}
		};
		// painting of species patterns small shapes inside the species context table
		DefaultScrollTableCellRenderer rbmSpeciesShapeDepictionCellRenderer = new DefaultScrollTableCellRenderer() {
			SpeciesPatternSmallShape spss = null;
			
			@Override
			public Component getTableCellRendererComponent(JTable table, Object value, 
					boolean isSelected, boolean hasFocus, int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == speciesTableModel) {
						selectedObject = speciesTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						if(selectedObject instanceof SpeciesContext) {
							SpeciesContext sc = (SpeciesContext)selectedObject;
							SpeciesPattern sp = sc.getSpeciesPattern();		// sp may be null for "plain" species contexts
							Graphics panelContext = table.getGraphics();
							spss = new SpeciesPatternSmallShape(4, 2, sp, panelContext, sc, isSelected, issueManager);
						}
					} else {
						spss = null;
					}
				}
				setText("");
				return this;
			}
			@Override
			public void paintComponent(Graphics g) {
				super.paintComponent(g);
				if(spss != null) {
					spss.paintCentered(g, this);
				}
			}
		};
// ---------------------------------------------------------------------------------------------------------------------------------
		DefaultScrollTableCellRenderer rbmReactionShapeDepictionCellRenderer = new DefaultScrollTableCellRenderer() {
			List<SpeciesPatternSmallShape> spssList = new ArrayList<SpeciesPatternSmallShape>();
			SpeciesPatternSmallShape spss = null;
			
			@Override
			public Component getTableCellRendererComponent(JTable table, Object value, 
					boolean isSelected, boolean hasFocus, int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == reactionTableModel) {
						selectedObject = reactionTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						if(selectedObject instanceof ReactionRule) {
							ReactionRule rr = (ReactionRule)selectedObject;
							Graphics panelContext = table.getGraphics();

							spssList.clear();
							List<ReactantPattern> rpList = rr.getReactantPatterns();
							int xPos = 4;
							for(int i = 0; i<rpList.size(); i++) {
								SpeciesPattern sp = rr.getReactantPattern(i).getSpeciesPattern();
								spss = new SpeciesPatternSmallShape(xPos, 2, sp, null, panelContext, rr, isSelected, issueManager);
								if(i < rpList.size()-1) {
									spss.addEndText("+");
								} else {
									if(rr.isReversible()) {
										spss.addEndText("<->");
										xPos += 7;
									} else {
										spss.addEndText("->");
									}
								}
								xPos += spss.getWidth() + 15;
								spssList.add(spss);
							}
							List<ProductPattern> ppList = rr.getProductPatterns();
							xPos+= 7;
							for(int i = 0; i<ppList.size(); i++) {
								SpeciesPattern sp = rr.getProductPattern(i).getSpeciesPattern();
								spss = new SpeciesPatternSmallShape(xPos, 2, sp, null, panelContext, rr, isSelected, issueManager);
								if(i < ppList.size()-1) {
									spss.addEndText("+");
								}
								xPos += spss.getWidth() + 15;
								spssList.add(spss);
							}
						} else {
							ReactionStep rs = (ReactionStep)selectedObject;
							Graphics panelContext = table.getGraphics();
							spssList.clear();
							int xPos = 4;
							int extraSpace = 0;
							for(int i = 0; i<rs.getNumReactants(); i++) {
								SpeciesPattern sp = rs.getReactant(i).getSpeciesContext().getSpeciesPattern();
								spss = new SpeciesPatternSmallShape(xPos, 2, sp, panelContext, rs, isSelected, issueManager);
								if(i < rs.getNumReactants()-1) {
									spss.addEndText("+");
								} else {
									if(rs.isReversible()) {
										spss.addEndText("<->");
										extraSpace += 7;
									} else {
										spss.addEndText("->");
									}
								}
								int offset = sp == null ? 17 : 15;
								offset += extraSpace;
								int w = spss.getWidth();
								xPos += w + offset;
								spssList.add(spss);
							}
							xPos+= 8;
							for(int i = 0; i<rs.getNumProducts(); i++) {
								SpeciesPattern sp = rs.getProduct(i).getSpeciesContext().getSpeciesPattern();
								if(i==0 && rs.getNumReactants() == 0) {
									xPos += 14;
								}
								spss = new SpeciesPatternSmallShape(xPos, 2, sp, panelContext, rs, isSelected, issueManager);
								if(i==0 && rs.getNumReactants() == 0) {
									spss.addStartText("->");
								}
								if(i < rs.getNumProducts()-1) {
									spss.addEndText("+");
								}
								int offset = sp == null ? 17 : 15;
								int w = spss.getWidth();
								xPos += w + offset;
								spssList.add(spss);
							}
						}
					} else {
						spssList.clear();
					}
				}
				setText("");
				return this;
			}
			@Override
			public void paintComponent(Graphics g) {
				super.paintComponent(g);
				for(SpeciesPatternSmallShape spss : spssList) {
					if(spss == null) {
						continue;
					}
					spss.paintCentered(g, this);
				}
			}
		};
// -------------------------------------------------------------------------------------------------------------------------------
		DefaultScrollTableCellRenderer rbmObservableShapeDepictionCellRenderer = new DefaultScrollTableCellRenderer() {
			List<SpeciesPatternSmallShape> spssList = new ArrayList<SpeciesPatternSmallShape>();
			SpeciesPatternSmallShape spss = null;
			
			@Override
			public Component getTableCellRendererComponent(JTable table, Object value, 
					boolean isSelected, boolean hasFocus, int row, int column) {
				super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
				if (table.getModel() instanceof VCellSortTableModel<?>) {
					Object selectedObject = null;
					if (table.getModel() == observableTableModel) {
						selectedObject = observableTableModel.getValueAt(row);
					}
					if (selectedObject != null) {
						if(selectedObject instanceof RbmObservable) {
							RbmObservable observable = (RbmObservable)selectedObject;
							Graphics panelContext = table.getGraphics();

							int xPos = 4;
							spssList.clear();
							for(int i = 0; i<observable.getSpeciesPatternList().size(); i++) {
								SpeciesPattern sp = observable.getSpeciesPatternList().get(i);
								spss = new SpeciesPatternSmallShape(xPos, 2, sp, panelContext, observable, isSelected, issueManager);
								xPos += spss.getWidth() + 6;
								spssList.add(spss);
							}
						}
					} else {
						spssList.clear();
					}
				}
				setText("");
				return this;
			}
			@Override
			public void paintComponent(Graphics g) {
				super.paintComponent(g);
				for(SpeciesPatternSmallShape spss : spssList) {
					if(spss == null) {
						continue;
					}
					spss.paintCentered(g, this);
				}
			}
		};
		
		
		// TODO: here are the renderers associated with the columns
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_NAME).setCellRenderer(reactionNameCellRenderer);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_LINK).setCellRenderer(linkTableCellRenderer);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_EQUATION).setCellRenderer(rbmReactionExpressionCellRenderer);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_DEFINITION).setCellRenderer(rbmReactionDefinitionCellRenderer);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_NOTES).setCellRenderer(annotationTableCellRenderer);
		speciesTable.getColumnModel().getColumn(BioModelEditorSpeciesTableModel.COLUMN_NAME).setCellRenderer(rbmSpeciesNameCellRenderer);
		speciesTable.getColumnModel().getColumn(BioModelEditorSpeciesTableModel.COLUMN_LINK).setCellRenderer(linkTableCellRenderer);
		speciesTable.getColumnModel().getColumn(BioModelEditorSpeciesTableModel.COLUMN_NOTES).setCellRenderer(annotationTableCellRenderer);
		molecularTypeTable.getColumnModel().getColumn(MolecularTypeTableModel.Column.link.ordinal()).setCellRenderer(linkTableCellRenderer);
		molecularTypeTable.getColumnModel().getColumn(MolecularTypeTableModel.Column.notes.ordinal()).setCellRenderer(annotationTableCellRenderer);
		observablesTable.getColumnModel().getColumn(ObservableTableModel.Column.species_pattern.ordinal()).setCellRenderer(rbmObservablePatternCellRenderer);
		observablesTable.getColumnModel().getColumn(ObservableTableModel.Column.structure.ordinal()).setCellRenderer(tableRenderer);
		observablesTable.getColumnModel().getColumn(ObservableTableModel.Column.notes.ordinal()).setCellRenderer(annotationTableCellRenderer);
		structuresTable.getColumnModel().getColumn(BioModelEditorStructureTableModel.COLUMN_NOTES).setCellRenderer(annotationTableCellRenderer);
		
		// fixed width columns
		final int notesWidth = 65;
		molecularTypeTable.getColumnModel().getColumn(MolecularTypeTableModel.Column.depiction.ordinal()).setMaxWidth(180);
		molecularTypeTable.getColumnModel().getColumn(MolecularTypeTableModel.Column.notes.ordinal()).setPreferredWidth(notesWidth);
		molecularTypeTable.getColumnModel().getColumn(MolecularTypeTableModel.Column.notes.ordinal()).setMaxWidth(notesWidth);
		speciesTable.getColumnModel().getColumn(BioModelEditorSpeciesTableModel.COLUMN_NOTES).setPreferredWidth(notesWidth);
		speciesTable.getColumnModel().getColumn(BioModelEditorSpeciesTableModel.COLUMN_NOTES).setMaxWidth(notesWidth);
		observablesTable.getColumnModel().getColumn(ObservableTableModel.Column.notes.ordinal()).setPreferredWidth(notesWidth);
		observablesTable.getColumnModel().getColumn(ObservableTableModel.Column.notes.ordinal()).setMaxWidth(notesWidth);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_DEPICTION).setPreferredWidth(180);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_NOTES).setPreferredWidth(notesWidth);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_NOTES).setMaxWidth(notesWidth);
		structuresTable.getColumnModel().getColumn(BioModelEditorStructureTableModel.COLUMN_NOTES).setPreferredWidth(notesWidth);
		structuresTable.getColumnModel().getColumn(BioModelEditorStructureTableModel.COLUMN_NOTES).setMaxWidth(notesWidth);

		// all "depictions" have their own renderer
		molecularTypeTable.getColumnModel().getColumn(MolecularTypeTableModel.Column.depiction.ordinal()).setCellRenderer(rbmMolecularTypeShapeDepictionCellRenderer);
		speciesTable.getColumnModel().getColumn(BioModelEditorSpeciesTableModel.COLUMN_DEPICTION).setCellRenderer(rbmSpeciesShapeDepictionCellRenderer);
		speciesTable.getColumnModel().getColumn(BioModelEditorSpeciesTableModel.COLUMN_DEFINITION).setCellRenderer(rbmTableRenderer);
		observablesTable.getColumnModel().getColumn(ObservableTableModel.Column.depiction.ordinal()).setCellRenderer(rbmObservableShapeDepictionCellRenderer);
		reactionsTable.getColumnModel().getColumn(BioModelEditorReactionTableModel.COLUMN_DEPICTION).setCellRenderer(rbmReactionShapeDepictionCellRenderer);
		
		observablesTable.getColumnModel().getColumn(ObservableTableModel.Column.type.ordinal()).setCellEditor(observableTableModel.getObservableTypeComboBoxEditor());
		observableTableModel.updateObservableTypeComboBox();
		
		reactionsTable.addMouseListener(eventHandler);
		reactionsTable.addKeyListener(eventHandler);
		speciesTable.addMouseListener(eventHandler);
		speciesTable.addKeyListener(eventHandler);
		molecularTypeTable.addMouseListener(eventHandler);
		molecularTypeTable.addKeyListener(eventHandler);
		observablesTable.addMouseListener(eventHandler);
		observablesTable.addKeyListener(eventHandler);
		structuresTable.addMouseListener(eventHandler);
		structuresTable.addKeyListener(eventHandler);
	}
	
	public void setBioModel(BioModel newValue) {
		BioModel oldValue = bioModel;
		bioModel = newValue;		
		firePropertyChange(PROPERTY_NAME_BIO_MODEL, oldValue, newValue);
		if(oldValue != null && oldValue.getModel() != null) {
			oldValue.getModel().removePropertyChangeListener(eventHandler);
		}
		if(bioModel != null && bioModel.getModel() != null) {
			bioModel.getModel().addPropertyChangeListener(eventHandler);
		}
		SortPreference sp = new SortPreference(true, BioModelEditorReactionTableModel.COLUMN_NAME);
		reactionTableModel.setSortPreference(sp);
	}
	
	public Model getModel() {
		return bioModel.getModel();
	}
	
	private void search() {
		String searchText = textFieldSearch.getText();
		int selectedIndex = tabbedPane.getSelectedIndex();
		if (selectedIndex == ModelPanelTabID.reaction_diagram.ordinal()) {
			reactionCartoonEditorPanel.getReactionCartoon().searchText(searchText);
//		} else if (selectedIndex == ModelPanelTabID.structure_diagram.ordinal()) {
//			cartoonEditorPanel.getStructureCartoon().searchText(searchText);
		} else {
			computeCurrentSelectedTable();
			if (currentSelectedTableModel != null) {
				currentSelectedTableModel.setSearchText(searchText);
			}
		}
	}
	
	Object newObject;
	// a New's own choices (which compartment, say), under its button
	private void showChoiceMenu(JPopupMenu menu, Component invoker) {
		menu.show(invoker, 0, invoker.getHeight());
	}

	// A choice the + offers: a new row, or (with choices of its own) a submenu of them
	private record NewChoice(String text, Icon icon, Runnable action, java.util.List<NewChoice> choices) {
		static NewChoice of(String text, Icon icon, Runnable action) {
			return new NewChoice(text, icon, action, java.util.List.of());
		}

		static NewChoice menu(String text, java.util.List<NewChoice> choices) {
			return new NewChoice(text, null, null, choices);
		}

		// what it does when it's the only choice in its menu: its own action, or its one choice's
		NewChoice sole() {
			return this.choices.isEmpty() ? this : this.choices.get(0);
		}
	}

	// makes a row in a structure; may fail, and is then said so
	private interface StructureMaker {
		Object make(Structure structure) throws Exception;
	}

	// makes a row; may fail, and is then said so
	private interface RowMaker {
		Object make() throws Exception;
	}

	// What the + offers on a tab: none where it has nothing to add (the diagram, which has its own tools; Species,
	// with no structure to put one in)
	private java.util.List<NewChoice> newChoices(int tabIndex) {
		if (null == this.bioModel) return java.util.List.of();
		Model model = this.bioModel.getModel();
		boolean ruleBased = !model.getRbmModelContainer().getMolecularTypeList().isEmpty();
		if (ModelPanelTabID.structure_table.ordinal() == tabIndex) {
			return java.util.List.of(
					NewChoice.of("Compartment", null, () -> this.makeNew(model::createFeature)),
					NewChoice.of("Membrane", null, () -> this.makeNew(model::createMembrane)));
		}
		if (ModelPanelTabID.species_definitions_table.ordinal() == tabIndex) {
			return java.util.List.of(NewChoice.of("Molecule", null, () -> this.makeNew(this::newMolecule)));
		}
		if (ModelPanelTabID.species_table.ordinal() == tabIndex) {
			return this.inEachStructure(model::createSpeciesContext);
		}
		if (ModelPanelTabID.observables_table.ordinal() == tabIndex) {
			if (ruleBased) return this.inEachStructure(this::newObservable);
			return java.util.List.of(NewChoice.of("Observable", null, () -> PopupGenerator.showInfoDialog(this, VCellErrorMessages.MustBeRuleBased)));
		}
		if (ModelPanelTabID.reaction_table.ordinal() != tabIndex) return java.util.List.of();
		java.util.List<NewChoice> reactions = new ArrayList<>(this.inEachStructure(model::createSimpleReaction));
		if (1 < model.getNumStructures()) reactions.add(NewChoice.of("From an Equation...", null, this::addNewReaction));
		if (!ruleBased) return reactions;
		return java.util.List.of(NewChoice.menu("Reaction", reactions), NewChoice.menu("Rule", this.inEachStructure(this::makeReactionRule)));
	}

	// a choice for each of the model's structures, making a row in it
	private java.util.List<NewChoice> inEachStructure(StructureMaker maker) {
		java.util.List<NewChoice> choices = new ArrayList<>();
		for (Structure structure : this.bioModel.getModel().getStructures()) {
			String text = "In " + structure.getTypeName() + " " + structure.getName();
			choices.add(NewChoice.of(text, new StructureToolShapeIcon(17), () -> this.makeNew(() -> maker.make(structure))));
		}
		return choices;
	}

	// a choice to make; whether the + opens a menu of them, or makes the one row there is to make
	private static boolean isMenu(java.util.List<NewChoice> choices) {
		return 1 < choices.size() || (1 == choices.size() && 1 < choices.get(0).choices().size());
	}

	private void newButtonPressed(Component invoker) {
		java.util.List<NewChoice> choices = this.newChoices(this.tabbedPane.getSelectedIndex());
		if (choices.isEmpty()) return;
		if (!BioModelEditorModelPanel.isMenu(choices)) {
			choices.get(0).sole().action().run();
			return;
		}
		JPopupMenu menu = new JPopupMenu();
		for (NewChoice choice : choices) menu.add(BioModelEditorModelPanel.menuItemFor(choice));
		this.showChoiceMenu(menu, invoker);
	}

	// a choice as a menu item: a submenu of its choices, or (one, or none) an item doing it
	private static JMenuItem menuItemFor(NewChoice choice) {
		if (1 < choice.choices().size()) {
			javax.swing.JMenu submenu = new javax.swing.JMenu(choice.text());
			for (NewChoice inner : choice.choices()) submenu.add(BioModelEditorModelPanel.menuItemFor(inner));
			return submenu;
		}
		NewChoice sole = choice.sole();
		JMenuItem item = new JMenuItem(choice.text(), sole.icon());
		item.addActionListener(e -> sole.action().run());
		return item;
	}

	// a new row made, and selected; or what went wrong, said
	private void makeNew(RowMaker maker) {
		try {
			this.selectNewRow(maker.make());
		} catch (Exception exception) {
			exception.printStackTrace();
			DialogUtils.showErrorDialog(this, exception.getMessage(), exception);
		}
	}

	private void selectNewRow(Object row) {
		this.computeCurrentSelectedTable();
		if (null == row || null == this.currentSelectedTableModel) return;
		for (int rowIndex = 0; rowIndex < this.currentSelectedTableModel.getRowCount(); rowIndex++) {
			if (this.currentSelectedTableModel.getValueAt(rowIndex) != row) continue;
			this.currentSelectedTable.setRowSelectionInterval(rowIndex, rowIndex);
			return;
		}
	}

	private Object newMolecule() throws ModelException, PropertyVetoException {
		MolecularType molecule = this.bioModel.getModel().getRbmModelContainer().createMolecularType();
		this.bioModel.getModel().getRbmModelContainer().addMolecularType(molecule, true);
		return molecule;
	}

	private Object newObservable(Structure structure) throws ModelException, PropertyVetoException {
		RbmObservable observable = this.bioModel.getModel().getRbmModelContainer().createObservable(RbmObservable.ObservableType.Molecules, null, structure);
		observable.setStructure(structure);
		this.bioModel.getModel().getRbmModelContainer().addObservable(observable);
		observable.addSpeciesPattern(new SpeciesPattern());
		return observable;
	}

	// Each table's Add row: hidden with nothing to add; its text saying what, with "..." when it opens a menu
	private void refreshAddRows() {
		for (java.util.Map.Entry<Integer, JButton> addRow : this.addButtons.entrySet()) {
			int tabIndex = addRow.getKey();
			java.util.List<NewChoice> choices = this.newChoices(tabIndex);
			boolean kinds = 1 < choices.size();
			JButton add = addRow.getValue();
			add.setVisible(!choices.isEmpty());
			add.setText(BioModelEditorModelPanel.addText(tabIndex, kinds) + (BioModelEditorModelPanel.isMenu(choices) ? "..." : ""));
			add.setToolTipText(BioModelEditorModelPanel.addToolTip(tabIndex, kinds));
		}
	}

	// what a table's Add row says, before its "..." when it opens a menu
	private static String addText(int tabIndex, boolean kinds) {
		if (ModelPanelTabID.structure_table.ordinal() == tabIndex) return "Add Compartment or Membrane";
		if (ModelPanelTabID.reaction_table.ordinal() == tabIndex) return kinds ? "Add Reaction or Rule" : "Add Reaction";
		if (ModelPanelTabID.species_table.ordinal() == tabIndex) return "Add Species";
		if (ModelPanelTabID.species_definitions_table.ordinal() == tabIndex) return "Add Molecule";
		return "Add Observable";
	}

	// Each table's rows get Delete (and, where rows can be duplicated, Duplicate) as buttons at their right, and the
	// table an Add row under its last, offering what the + did (named ModelNewButton, as the + was, for scripts)
	private void installRowButtons() {
		this.installRowButtons(ModelPanelTabID.reaction_table, this.reactionsTable, "reaction", true);
		this.installRowButtons(ModelPanelTabID.structure_table, this.structuresTable, "structure", false);
		this.installRowButtons(ModelPanelTabID.species_table, this.speciesTable, "species", true);
		this.installRowButtons(ModelPanelTabID.species_definitions_table, this.molecularTypeTable, "molecule", false);
		this.installRowButtons(ModelPanelTabID.observables_table, this.observablesTable, "observable", true);
	}

	private void installRowButtons(ModelPanelTabID tab, EditorScrollTable table, String noun, boolean duplicating) {
		JButton add = new JButton(BioModelEditorModelPanel.addText(tab.ordinal(), false));
		add.setName("ModelNewButton");
		add.addActionListener(event -> this.newButtonPressed(add));
		this.addButtons.put(tab.ordinal(), add);
		java.util.List<TableRowActions.Action> actions = new ArrayList<>();
		if (duplicating) {
			actions.add(new TableRowActions.Action(VCellIcons.copySimIcon, "Duplicate this " + noun + " (in a compartment of the same kind)",
					row -> BioModelEditorModelPanel.canDuplicate(BioModelEditorModelPanel.rowValue(table, row)),
					(row, invoker, button) -> this.duplicateButtonPressed(invoker, button.x, button.y + button.height)));
		}
		actions.add(new TableRowActions.Action(new TrashIcon(), "Delete this " + noun, row -> null != BioModelEditorModelPanel.rowValue(table, row),
				(row, invoker, button) -> this.deleteButtonPressed()));
		TableRowActions.install(table, actions, add);
	}

	private static Object rowValue(EditorScrollTable table, int row) {
		if (!(table.getModel() instanceof VCellSortTableModel<?> model) || row >= model.getRowCount()) return null;
		return model.getValueAt(row);
	}

	// a rule, an observable, or a species with a molecular pattern: what Duplicate copies
	private static boolean canDuplicate(Object row) {
		if (row instanceof ReactionRule || row instanceof RbmObservable) return true;
		return row instanceof SpeciesContext species && species.hasSpeciesPattern();
	}

	private static String addToolTip(int tabIndex, boolean kinds) {
		if (ModelPanelTabID.structure_table.ordinal() == tabIndex) return "New compartment or membrane";
		if (ModelPanelTabID.reaction_table.ordinal() == tabIndex) return kinds ? "New reaction or rule" : "New reaction";
		if (ModelPanelTabID.species_table.ordinal() == tabIndex) return "New species";
		if (ModelPanelTabID.species_definitions_table.ordinal() == tabIndex) return "New molecule";
		if (ModelPanelTabID.observables_table.ordinal() == tabIndex) return "New observable";
		return null;
	}

	private Object makeReactionRule(Structure structure) {
		ReactionRule rr = bioModel.getModel().getRbmModelContainer().createReactionRule(structure);
		if(rr != null) {
			try {
			rr.setReversible(false);
			bioModel.getModel().getRbmModelContainer().addReactionRule(rr);
			SpeciesPattern sp = new SpeciesPattern();
			ReactantPattern rp = new ReactantPattern(sp, rr.getStructure());
			rr.addReactant(rp);
			sp = new SpeciesPattern();
			ProductPattern pp = new ProductPattern(sp, rr.getStructure());
			rr.addProduct(pp);
			return rr;
			} catch (Exception e){
				e.printStackTrace();
				DialogUtils.showErrorDialog(this, e.getMessage(), e);
			}
		} else {
			throw new RuntimeException("Reaction Rule is null");
		}
		return null;
	}

	// a copy of the chosen row (a rule, a species or an observable, by its molecular pattern); with several structures
	// of its kind, a menu of them, dropping from the point of the invoker given
	private void duplicateButtonPressed(Component invoker, int x, int y) {

		computeCurrentSelectedTable();
		int row = currentSelectedTable.getSelectedRow();
		System.out.println("Duplicate Button Pressed for row " + row);
		if (currentSelectedTable == reactionsTable) {
			ModelProcess mp = reactionTableModel.getValueAt(row);
			if(!(mp instanceof ReactionRule)) {
				return;
			}
			ReactionRule oldRule = (ReactionRule)mp;
				
			if( bioModel.getModel().getNumStructures() == 1) {
				duplicateReactionRule(oldRule, oldRule.getStructure());
			} else if( bioModel.getModel().getNumStructures() > 1) {
				final JPopupMenu menu = new JPopupMenu("Choose compartment");
				for(int i=0; i<bioModel.getModel().getNumStructures(); i++) {
					String ourType = oldRule.getStructure().getTypeName();
					Structure s = bioModel.getModel().getStructure(i);
					String theirType = s.getTypeName();
					if(!ourType.equals(theirType)) {
						continue;	// offer to duplicate only within structures of the same type as the original, 
									// otherwise units will be meaningless (surface vs volume)
					}
					String sName = s.getName();
					JMenuItem menuItem = new JMenuItem("In " + s.getTypeName() + " " + sName);
					menuItem.setIcon(new StructureToolShapeIcon(17));
					menu.add(menuItem);
					menuItem.addActionListener(new ActionListener() {
						@Override
						public void actionPerformed(ActionEvent e) {
							newObject = duplicateReactionRule(oldRule, s);
							// moves selection on the newly created object
//							if (newObject != null) {
//								for (int i = 0; i < currentSelectedTableModel.getRowCount(); i ++) {
//									if (currentSelectedTableModel.getValueAt(i) == newObject) {
//										currentSelectedTable.setRowSelectionInterval(i, i);
//										break;
//									}
//								}
//							}
						}
					});
				}
				menu.show(invoker, x, y);
			}
		} else if(currentSelectedTable == speciesTable) {
			SpeciesContext sc = speciesTableModel.getValueAt(row);
			if(!sc.hasSpeciesPattern()) {
				return;
			}
			if( bioModel.getModel().getNumStructures() == 1) {
				duplicateSpecies(sc, sc.getStructure(), bioModel.getModel());
			} else if( bioModel.getModel().getNumStructures() > 1) {
				final JPopupMenu menu = new JPopupMenu("Choose compartment");
				for(int i=0; i<bioModel.getModel().getNumStructures(); i++) {
					String ourType = sc.getStructure().getTypeName();
					Structure s = bioModel.getModel().getStructure(i);
					String theirType = s.getTypeName();
					if(!ourType.equals(theirType)) {
						continue;
					}
					String sName = s.getName();
					JMenuItem menuItem = new JMenuItem("In " + s.getTypeName() + " " + sName);
					menuItem.setIcon(new StructureToolShapeIcon(17));
					menu.add(menuItem);
					menuItem.addActionListener(new ActionListener() {
						@Override
						public void actionPerformed(ActionEvent e) {
							newObject = duplicateSpecies(sc, s, bioModel.getModel());
						}
					});
				}
				menu.show(invoker, x, y);
			}
		} else if(currentSelectedTable == observablesTable) {
			RbmObservable o = observableTableModel.getValueAt(row);
			if(o.getSpeciesPatternList().isEmpty()) {
				return;
			}
			if( bioModel.getModel().getNumStructures() == 1) {
				duplicateObservable(o, o.getStructure(), bioModel.getModel());
			} else if( bioModel.getModel().getNumStructures() > 1) {
				final JPopupMenu menu = new JPopupMenu("Choose compartment");
				for(int i=0; i<bioModel.getModel().getNumStructures(); i++) {
					Structure s = bioModel.getModel().getStructure(i);
					String sName = s.getName();
					JMenuItem menuItem = new JMenuItem("In " + s.getTypeName() + " " + sName);
					menuItem.setIcon(new StructureToolShapeIcon(17));
					menu.add(menuItem);
					menuItem.addActionListener(new ActionListener() {
						@Override
						public void actionPerformed(ActionEvent e) {
							newObject = duplicateObservable(o, s, bioModel.getModel());
						}
					});
				}
				menu.show(invoker, x, y);
			}
		}
	}
	private ReactionRule duplicateReactionRule(ReactionRule oldRule, Structure structure) {
		try {
			ReactionRule newRule = ReactionRule.duplicate(oldRule, structure);
			Model m = oldRule.getModel();
			m.getRbmModelContainer().addReactionRule(newRule);
			return newRule;
		} catch (PropertyVetoException | ExpressionBindingException e) {
			e.printStackTrace();
			throw new RuntimeException("Problem duplicating " + ReactionRule.typeName + " " + oldRule.getDisplayName());
		}
	}
	private SpeciesContext duplicateSpecies(SpeciesContext oldSpecies, Structure structure, Model model) {
		try {
			SpeciesContext newSpecies = SpeciesContext.duplicate(oldSpecies, structure, model);
			return newSpecies;
		} catch (PropertyVetoException | ExpressionBindingException e) {
			e.printStackTrace();
			throw new RuntimeException("Problem duplicating " + SpeciesContext.typeName + " " + oldSpecies.getDisplayName());
		}
	}
	private RbmObservable duplicateObservable(RbmObservable oldObservable, Structure structure, Model model) {
		try {
			RbmObservable newObservable = RbmObservable.duplicate(oldObservable, structure, model);
			return newObservable;
		} catch (PropertyVetoException | ExpressionBindingException | ModelException e) {
			e.printStackTrace();
			throw new RuntimeException("Problem duplicating " + RbmObservable.typeName + " " + oldObservable.getDisplayName());
		}
	}
	
	private void deleteButtonPressed() {
		try {
			ArrayList<Object> deleteList = new ArrayList<Object>();
			int selectedIndex = tabbedPane.getSelectedIndex();
			if (selectedIndex == ModelPanelTabID.reaction_diagram.ordinal()) {
				deleteList.addAll(Arrays.asList(reactionCartoonEditorPanel.getReactionCartoon().getSelectedObjects()));			
//			} else if (selectedIndex == ModelPanelTabID.structure_diagram.ordinal()) {
//				deleteList.addAll(Arrays.asList(cartoonEditorPanel.getStructureCartoon().getSelectedObjects()));
			} else {
				computeCurrentSelectedTable();
				int[] rows = currentSelectedTable.getSelectedRows();
				if (rows == null || rows.length == 0) {
					return;
				}
				if (currentSelectedTable == speciesTable) {
					for (int r : rows) {
						if (r < speciesTableModel.getRowCount()) {
							SpeciesContext speciesContext = speciesTableModel.getValueAt(r);
							if (speciesContext != null) {
								deleteList.add(speciesContext);
							}
						}
					}
				} else if (currentSelectedTable == molecularTypeTable) {
					// TODO: delete stuff
					for (int r : rows) {
						if (r < molecularTypeTableModel.getRowCount()) {
							MolecularType mt = molecularTypeTableModel.getValueAt(r);
							if (mt != null) {
								deleteList.add(mt);
							}
						}
					}
				} else if (currentSelectedTable == observablesTable) {
					for (int r : rows) {
						if (r < observableTableModel.getRowCount()) {
							RbmObservable o = observableTableModel.getValueAt(r);
							if (o != null) {
								deleteList.add(o);
							}
						}
					}
				} else if (currentSelectedTable == structuresTable) {
					for (int r : rows) {
						if (r < structureTableModel.getRowCount()) {
							Structure rowValue = structureTableModel.getValueAt(r);
							if (rowValue instanceof Feature || rowValue instanceof Membrane) {
								deleteList.add(rowValue);
							}
						}
					}
				} else if (currentSelectedTable == reactionsTable) {
					for (int r : rows) {
						if (r < reactionTableModel.getRowCount()) {
							ModelProcess reaction = reactionTableModel.getValueAt(r);
							if (reaction != null) {
								deleteList.add(reaction);
							}
						}
					}
				}
			}
			if (deleteList.size() == 0) {
				return;
			}
			StringBuilder deleteListText = new StringBuilder();
			for (Object object : deleteList) {
				if (object instanceof SpeciesContext) {
					deleteListText.append("Species\t'" + ((SpeciesContext)object).getName() + "'\n");
				} else if (object instanceof MolecularType) {
					deleteListText.append(((MolecularType)object).getDisplayType() + "\t'" + ((MolecularType)object).getDisplayName() + "'\n");
				} else if (object instanceof RbmObservable) {
					deleteListText.append("Observable\t'" + ((RbmObservable)object).getName() + "'\n");
				} else if (object instanceof ReactionStep) {
					deleteListText.append("Reaction\t'" + ((ReactionStep)object).getName() + "'\n");
				} else if (object instanceof ReactionRule) {
					deleteListText.append("Reaction rule\t'" + ((ReactionRule)object).getName() + "'\n");
				} else if (object instanceof Structure) {
					deleteListText.append("Structure\t'" + ((Structure)object).getName() + "'\n");
				}
			}
			// TODO: once we display reaction rules in the carton editor panel we'll have to change the way we delete reaction rules
			if(deleteList.get(0) instanceof SpeciesContext || deleteList.get(0) instanceof ReactionStep){
				try{
					ArrayList<SpeciesContext> speciesContextArrList = new ArrayList<SpeciesContext>();
					ArrayList<ReactionStep> reactionStepArrList = new ArrayList<ReactionStep>();
					for(Object obj:deleteList){
						if(obj instanceof SpeciesContext){
							speciesContextArrList.add((SpeciesContext)obj);
						}else if(obj instanceof ReactionStep){
							reactionStepArrList.add((ReactionStep)obj);
						}else{
							throw new Exception("Unexpected delete object "+obj.getClass().getName());
						}
					}
					ReactionCartoonTool.deleteReactionsAndSpecies(reactionCartoonEditorPanel,reactionStepArrList.toArray(new ReactionStep[0]),speciesContextArrList.toArray(new SpeciesContext[0]));
				}catch(UserCancelException uce){
					return;
				}
				return;
			}else{
				String confirm = DialogUtils.showOKCancelWarningDialog(this, "Deleting", "You are going to delete the following:\n\n" + deleteListText + "\n Continue?");
				if (confirm.equals(UserMessage.OPTION_CANCEL)) {
					return;
				}
				for (Object object : deleteList) {
					if(object instanceof ReactionRule) {
						ReactionRule rr = (ReactionRule)object;
						bioModel.getModel().getRbmModelContainer().removeReactionRule(rr);
					} else if(object instanceof MolecularType) {
						Map<String, Pair<Displayable, SpeciesPattern>> usedHere = new LinkedHashMap<String, Pair<Displayable, SpeciesPattern>>();
						MolecularType mt = (MolecularType)object;
						if(!bioModel.getModel().getRbmModelContainer().isDeleteAllowed(mt, usedHere)) {
							String errMsg = mt.getDisplayType() + " <b>'" + mt + "'</b> cannot be deleted because it's already being used by:<br>";
							final int MaxListSize = 7;
							int count = 0;
							for(String key : usedHere.keySet()) {
								System.out.println(key);
								if(count >= MaxListSize) {
									errMsg += "<br> ... and more.";
									break;
								}
								Pair<Displayable, SpeciesPattern> o = usedHere.get(key);
								Displayable e = o.one;
								SpeciesPattern sp = o.two;
								errMsg += "<br> - " + e.getDisplayType().toLowerCase() + " <b>" + e.getDisplayName() + "</b>";
								errMsg += ", " + sp.getDisplayType().toLowerCase() + " " + " <b>" + sp.getDisplayName() + "</b>";
								count++;
							}
							errMsg = "<html>" + errMsg + "</html>";
							throw new RuntimeException(errMsg);
						}
						bioModel.getModel().getRbmModelContainer().removeMolecularType(mt);
					} else if(object instanceof RbmObservable) {
						RbmObservable o = (RbmObservable)object;
						bioModel.getModel().getRbmModelContainer().removeObservable(o);
					} else {
						bioModel.getModel().removeObject(object);
					}
				}
			}
		} catch (Exception ex) {
			ex.printStackTrace();
			DialogUtils.showErrorDialog(this, ex.getMessage());
		}
	}
	
	private void bioModelChange() {
		if (bioModel == null) {
			return;
		}
		reactionCartoonEditorPanel.setModel(bioModel.getModel());
		reactionCartoonEditorPanel.setStructureSuite(new AllStructureSuite(this));
		bioModel.getRelationshipModel().removeRelationShipListener(reactionCartoonEditorPanel.getReactionCartoonFull());
		bioModel.getRelationshipModel().removeRelationShipListener(reactionCartoonEditorPanel.getReactionCartoonMolecule());
		bioModel.getRelationshipModel().removeRelationShipListener(reactionCartoonEditorPanel.getReactionCartoonRule());
		bioModel.getRelationshipModel().addRelationShipListener(reactionCartoonEditorPanel.getReactionCartoonFull());
		bioModel.getRelationshipModel().addRelationShipListener(reactionCartoonEditorPanel.getReactionCartoonMolecule());
		bioModel.getRelationshipModel().addRelationShipListener(reactionCartoonEditorPanel.getReactionCartoonRule());
		reactionCartoonEditorPanel.getReactionCartoonFull().refreshRelationshipInfo(bioModel.getRelationshipModel());
		reactionCartoonEditorPanel.getReactionCartoonMolecule().refreshRelationshipInfo(bioModel.getRelationshipModel());
		reactionCartoonEditorPanel.getReactionCartoonRule().refreshRelationshipInfo(bioModel.getRelationshipModel());
//		cartoonEditorPanel.setBioModel(bioModel);
		reactionTableModel.setBioModel(bioModel);
		structureTableModel.setBioModel(bioModel);
		speciesTableModel.setBioModel(bioModel);
		molecularTypeTableModel.setBioModel(bioModel);
		observableTableModel.setBioModel(bioModel);
//		reactionCartoonEditorPanel.specialLayout();
	}
	
	private JTable currentSelectedTable = null;
	private BioModelEditorRightSideTableModel<?> currentSelectedTableModel = null;
	private void computeCurrentSelectedTable() {
		currentSelectedTable = null;
		currentSelectedTableModel = null;
		int selectedIndex = tabbedPane.getSelectedIndex();
		if (selectedIndex == ModelPanelTabID.reaction_table.ordinal()) {
			currentSelectedTable = reactionsTable;
			currentSelectedTableModel = reactionTableModel;
		} else if (selectedIndex == ModelPanelTabID.structure_table.ordinal()) {
			currentSelectedTable = structuresTable;
			currentSelectedTableModel = structureTableModel;
		} else if (selectedIndex == ModelPanelTabID.species_table.ordinal()) {
			currentSelectedTable = speciesTable;
			currentSelectedTableModel = speciesTableModel;
		} else if (selectedIndex == ModelPanelTabID.species_definitions_table.ordinal()) {
			currentSelectedTable = molecularTypeTable;
			currentSelectedTableModel = molecularTypeTableModel;
		} else if (selectedIndex == ModelPanelTabID.observables_table.ordinal()) {
			currentSelectedTable = observablesTable;
			currentSelectedTableModel = observableTableModel;
		}
	}
	
	private void tableSelectionChanged() {
		computeCurrentSelectedTable();
		if (currentSelectedTableModel != null) {
			setSelectedObjectsFromTable(currentSelectedTable, currentSelectedTableModel);
			int[] rows = currentSelectedTable.getSelectedRows();
			deleteButton.setEnabled(rows != null && rows.length > 0 && (rows.length > 1 || currentSelectedTableModel.getValueAt(rows[0]) != null));			
		}
	}
	
	public void setDocumentManager(DocumentManager documentManager) {
//		cartoonEditorPanel.setDocumentManager(documentManager);	
		reactionCartoonEditorPanel.setDocumentManager(documentManager);
	}
	
	private void showDiagramView() {
		if (tabbedPane.getSelectedIndex() == ModelPanelTabID.reaction_diagram.ordinal()) {
			if (tabbedPane.getComponentAt(ModelPanelTabID.reaction_diagram.ordinal()) != modelPanelTabs[ModelPanelTabID.reaction_diagram.ordinal()].getComponent()) {
				ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(this);
				if (childWindowManager!=null){
					ChildWindow childWindow = childWindowManager.getChildWindowFromContext(this.reactionCartoonEditorPanel);
					if (childWindow!=null){
						childWindow.setIsCenteredOnParent();
						childWindow.show();
					}
				}
			}
		}
	}
	
	private ChildWindowManager lastChildWindowManager = null;
	private void floatDiagramView(boolean bFloating) {
	
		ChildWindowManager childWindowManager = null;
		try {
			childWindowManager = ChildWindowManager.findChildWindowManager(this);
			if(childWindowManager != null) {
				lastChildWindowManager = childWindowManager;
			}
		} catch(Exception e) {
			if(childWindowManager == null && lastChildWindowManager != null) {
				childWindowManager = lastChildWindowManager;
			} else {
				throw(e);
			}
		}
		
		if (bFloating) {
			//
			// insert dummy panel into tabbed pane, real one is floating now.
			//
			tabbedPane.setComponentAt(ModelPanelTabID.reaction_diagram.ordinal(), new JPanel());  
			
			//
			// create new panel to add to client window (and hold the reactionCartoonEditorPanel)
			//
			JPanel panel = new JPanel();
			panel.setLayout(new BorderLayout());
			JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT));
			panel.add(p, BorderLayout.NORTH);
			panel.add(reactionCartoonEditorPanel, BorderLayout.CENTER);
			HelpContext.setPage(panel, HelpIds.REACTION_DIAGRAM);
			ChildWindow childWindow = childWindowManager.addChildWindow(panel, reactionCartoonEditorPanel, "model diagram");
			childWindow.setSize(LWSize.ems(42, 33));
			childWindow.setIsCenteredOnParent();
			childWindow.addChildWindowListener(new ChildWindowListener() {				
				public void closing(ChildWindow childWindow) {
					reactionCartoonEditorPanel.setFloatingRequested(false);
				}				
			});

			childWindow.show();
//			diagramViewInternalFrame.setFrameIcon(new ImageIcon(getClass().getResource("/images/step.gif")));
		} else {
			if (childWindowManager!=null){
				ChildWindow childWindow = childWindowManager.getChildWindowFromContext(reactionCartoonEditorPanel);
				if (childWindow!=null){
					childWindowManager.closeChildWindow(childWindow);
				}
			}
			tabbedPane.setComponentAt(ModelPanelTabID.reaction_diagram.ordinal(), modelPanelTabs[ModelPanelTabID.reaction_diagram.ordinal()].getComponent());
			tabbedPane.setSelectedIndex(ModelPanelTabID.reaction_diagram.ordinal());
		}
	}
	
	private void selectTab(ModelPanelTabID tabid) {		
		tabbedPane.setSelectedIndex(tabid.ordinal());
	}
	
	@Override
	protected void onActiveViewChange(ActiveView activeView) {
		super.onActiveViewChange(activeView);
		SimulationContext selectedSimContext = activeView.getSimulationContext();
		DocumentEditorTreeFolderClass folderClass = activeView.getDocumentEditorTreeFolderClass();
		if (selectedSimContext != null || folderClass == null) {
			return;
		}		
		switch (folderClass) {
		case MODEL_NODE: // Physiology has no diagram node: it opens on the diagram
			selectTab(ModelPanelTabID.reaction_diagram);
			break;
		case REACTIONS_NODE:
			selectTab(ModelPanelTabID.reaction_table);
			break;
		case STRUCTURES_NODE:
			selectTab(ModelPanelTabID.structure_table);
			break;
		case SPECIES_NODE:
			selectTab(ModelPanelTabID.species_table);
			break;
		case MOLECULAR_TYPES_NODE:
			selectTab(ModelPanelTabID.species_definitions_table);
			break;
		case OBSERVABLES_NODE:
			selectTab(ModelPanelTabID.observables_table);
			break;
		case REACTION_DIAGRAM_NODE:
			selectTab(ModelPanelTabID.reaction_diagram);
			break;
//		case STRUCTURE_DIAGRAM_NODE:
//			selectTab(ModelPanelTabID.structure_diagram);
//			break;
		}
	}
	
	@Override
	public void setIssueManager(IssueManager issueManager) {
		super.setIssueManager(issueManager);
		reactionTableModel.setIssueManager(issueManager);
		speciesTableModel.setIssueManager(issueManager);
		molecularTypeTableModel.setIssueManager(issueManager);
		observableTableModel.setIssueManager(issueManager);
		structureTableModel.setIssueManager(issueManager);
//		AbstractComponentShape.setIssueListProvider( () -> issueManager.getIssueList() );
	}

	private void showPathwayLinks() {
		BioModelEntityObject selectedBioModelEntityObject = getSelectedBioModelEntityObject();
		if (selectedBioModelEntityObject != null) {
			Set<RelationshipObject> relationshipSet = bioModel.getRelationshipModel().getRelationshipObjects(selectedBioModelEntityObject);
			if (relationshipSet.size() > 0) {
				ArrayList<BioPaxObject> selectedBioPaxObjects = new ArrayList<BioPaxObject>();
				for(RelationshipObject re: relationshipSet){
					selectedBioPaxObjects.add(re.getBioPaxObject());
				}
				selectionManager.followHyperlink(new ActiveView(null,DocumentEditorTreeFolderClass.PATHWAY_NODE, ActiveViewID.pathway),selectedBioPaxObjects.toArray(new BioPaxObject[0]));
			}
		}
	}

	private void editPathwayLinks() {
		BioModelEntityObject selectedBioModelEntityObject = getSelectedBioModelEntityObject();
		if (relationshipPanel == null) {
			relationshipPanel = new PhysiologyRelationshipPanel();
		}
		relationshipPanel.setBioModel(bioModel);
		relationshipPanel.setBioModelEntityObject(selectedBioModelEntityObject);
		DialogUtils.showComponentCloseDialog(BioModelEditorModelPanel.this, relationshipPanel, "Edit Pathway Links");
		refreshButtons();
	}
	
	ReactionEditorPanel reactionEditorPanel = null;
	private static class ReactionEditorPanel extends JPanel {
		JComboBox structureComboBox = new JComboBox();
		JTextField nameTextField = new JTextField(); 
		TextFieldAutoCompletion equationTextField = new TextFieldAutoCompletion();
		
		public ReactionEditorPanel() {
			super();
			// Named so a UI script can fill this dialog in: it is the one place that asks
			// for all three of a new reaction's defining properties at once.
			structureComboBox.setName("ReactionStructureComboBox");
			nameTextField.setName("ReactionNameTextField");
			equationTextField.setName("ReactionEquationTextField");
			equationTextField.setColumns(30);
			equationTextField.setAutoCompleteSymbolFilter(new AutoCompleteSymbolFilter() {
				
				public boolean acceptFunction(String funcName) {
					return false;
				}
				
				public boolean accept(SymbolTableEntry ste) {
					Structure structure = (Structure) structureComboBox.getSelectedItem();
					
					if (ste instanceof SpeciesContext) {
//						SpeciesContext sc = (SpeciesContext) ste;
//						if (sc.getStructure() == structure) {
//							return true;
//						}
//						if (structure instanceof Membrane) {
//							if (((Membrane)structure).getInsideFeature() == sc.getStructure() 
//									|| ((Membrane)structure).getOutsideFeature() == sc.getStructure()) {
//								return true;
//							}
//						}
							return true;
						}
					return false;					
				}
			});
			
			setLayout(new GridBagLayout());
			int gridy = 0;
			GridBagConstraints gbc = new java.awt.GridBagConstraints();
			gbc.gridx = 0; 
			gbc.gridy = gridy;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_END;		
			JLabel label = new JLabel("Structure");
			add(label, gbc);
			
			gbc.gridx = 1; 
			gbc.gridy = gridy;
			gbc.weightx = 1.0;
			gbc.fill = java.awt.GridBagConstraints.BOTH;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_START;		
			add(structureComboBox, gbc);

			gbc.gridx = 2; 
			gbc.gridy = gridy;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_END;		
			label = new JLabel("(where reaction occurs)");
			add(label, gbc);
			
			gridy ++;
			gbc = new java.awt.GridBagConstraints();
			gbc.gridx = 0; 
			gbc.gridy = gridy;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_END;		
			label = new JLabel("Reaction Name");
			add(label, gbc);
			
			gbc.gridx = 1; 
			gbc.gridy = gridy;
			gbc.weightx = 1.0;
			gbc.fill = java.awt.GridBagConstraints.BOTH;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_START;		
			add(nameTextField, gbc);			
			
			gridy ++;
			gbc = new java.awt.GridBagConstraints();
			gbc.gridx = 0; 
			gbc.gridy = gridy;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_END;		
			label = new JLabel("Equation");
			add(label, gbc);
			
			gbc.gridx = 1; 
			gbc.gridy = gridy;
			gbc.weightx = 1.0;
			gbc.fill = java.awt.GridBagConstraints.BOTH;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_START;		
			add(equationTextField, gbc);
			
			gbc.gridx = 2; 
			gbc.gridy = gridy;
			gbc.weightx = 1.0;
			gbc.fill = java.awt.GridBagConstraints.BOTH;
			gbc.insets = new Insets(4, 4, 4, 4);
			gbc.anchor = GridBagConstraints.LINE_START;		
			label = new JLabel("(e.g. a+b->c)");
			add(label, gbc);
			
			structureComboBox.setRenderer(new DefaultListCellRenderer() {

				@Override
				public Component getListCellRendererComponent(JList list,
						Object value, int index, boolean isSelected,
						boolean cellHasFocus) {
					super.getListCellRendererComponent(list, value, index, isSelected,
							cellHasFocus);
					if (value instanceof Structure) {
						setText(((Structure) value).getName());
					}
					return this;
				}
				
			});
			setBackground(VCellLookAndFeel.getContentBackground());
		}

		void setModel(Model model) {			
			DefaultComboBoxModel dataModel = new DefaultComboBoxModel();
			for (Structure s : model.getStructures()) {
				dataModel.addElement(s);
			}
			structureComboBox.setModel(dataModel);
			nameTextField.setText(model.getReactionName());
			equationTextField.setSymbolTable(model);
			equationTextField.setText(null);
		}
		
		Structure getStructure() {
			return (Structure) structureComboBox.getSelectedItem();
		}
		String getEquationString() {
			return equationTextField.getText();
		}

		public String getReactionName() {
			return nameTextField.getText();
		}
	}
	
	private void addNewReaction() {
		if (reactionEditorPanel == null) {
			reactionEditorPanel = new ReactionEditorPanel();
		}
		Model model = getModel();
		reactionEditorPanel.setModel(model);
		while (true) {
			int confirm = DialogUtils.showComponentOKCancelDialog(this, reactionEditorPanel, "New Reaction");
			if (confirm == javax.swing.JOptionPane.OK_OPTION) {
				Structure reactionStructure = reactionEditorPanel.getStructure();
				String reactionName = reactionEditorPanel.getReactionName();
				String equationString = reactionEditorPanel.getEquationString();
				try {
					if (reactionName == null || reactionName.trim().length() == 0 || equationString == null || equationString.trim().length() == 0) {
						throw new RuntimeException("Reaction name or equation cannot be empty.");
					}
					if (getModel().getReactionStep(reactionName) != null) {
						throw new RuntimeException("Reaction '" + reactionName + "' already exists.");
					}
					ReactionStep simpleReaction = new SimpleReaction(model, reactionStructure, "dummy", true);
					ReactionParticipant[] rpArray = ModelProcessEquation.parseReaction(simpleReaction, getModel(), equationString);
//					StructureTopology structTopology = getModel().getStructureTopology();
//					for (ReactionParticipant reactionParticipant : rpArray) {
//						if (reactionParticipant.getStructure() == reactionStructure) {
//							continue;
//						}
//						if (reactionStructure instanceof Feature) {
//							throw new RuntimeException("Species '" + reactionParticipant.getSpeciesContext().getName() + "' must be in the same volume compartment as reaction.");
//						} else if (reactionStructure instanceof Membrane) {
//							if (structTopology.getInsideFeature((Membrane)reactionStructure) != reactionParticipant.getStructure()
//									&& (structTopology.getOutsideFeature((Membrane)reactionStructure)) != reactionParticipant.getStructure()) {
//								throw new RuntimeException("Species '" + reactionParticipant.getSpeciesContext().getName() + "' must be adjacent to " +
//										"or within reaction's structure '" + reactionStructure.getName() + "'.");
//							}
//						}
//					}
					simpleReaction = getModel().createSimpleReaction(reactionStructure);
					for (ReactionParticipant rp : rpArray) {
						SpeciesContext speciesContext = rp.getSpeciesContext();
						if (bioModel.getModel().getSpeciesContext(speciesContext.getName()) == null) {
							bioModel.getModel().addSpecies(speciesContext.getSpecies());
							bioModel.getModel().addSpeciesContext(speciesContext);
						}
					}
					simpleReaction.setReactionParticipants(rpArray);
					simpleReaction.setName(reactionName);
					setSelectedObjects(new Object[]{simpleReaction});
					break;
				} catch (Exception e) {
					e.printStackTrace();
					DialogUtils.showErrorDialog(this, e.getMessage());
				}
			} else {
				break;
			}
		}
	}
	private boolean hasAnnotation(Identifiable identifiable) {
		Identifiable entity = AnnotationsPanel.getIdentifiable(identifiable);
		String freeText = bioModel.getVCMetaData().getFreeTextAnnotation(entity);
		MiriamManager miriamManager = bioModel.getVCMetaData().getMiriamManager();
		TreeMap<Identifiable, Map<MiriamRefGroup, MIRIAMQualifier>> miriamDescrHeir = miriamManager.getMiriamTreeMap();
		Map<MiriamRefGroup, MIRIAMQualifier> refGroupMap = miriamDescrHeir.get(entity);

		Icon icon = VCellIcons.issueGoodIcon;
		if(freeText != null && !freeText.isEmpty()) {
			return true;
		} else if(refGroupMap != null && !refGroupMap.isEmpty()) {
			return true;
		}
		return false;
	}
}
