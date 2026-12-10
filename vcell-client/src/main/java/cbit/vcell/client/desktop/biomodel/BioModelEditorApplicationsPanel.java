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

import org.vcell.documentation.HelpIds;
import org.vcell.documentation.HelpContext;
import javax.swing.JPanel;
import cbit.vcell.client.desktop.biomodel.DocumentEditorTreeModel.DocumentEditorTreeFolderClass;
import java.beans.PropertyVetoException;
import java.util.ArrayList;
import java.util.Hashtable;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.UIManager;

import org.vcell.model.ssld.SsldUtils;
import org.vcell.util.gui.DialogUtils;
import org.vcell.util.gui.TableRowActions;
import org.vcell.util.gui.TrashIcon;
import org.vcell.util.gui.VCellIcons;

import cbit.util.xml.XmlUtil;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.client.ChildWindowManager;
import cbit.vcell.client.ChildWindowManager.ChildWindow;
import cbit.vcell.client.ClientTaskManager;
import cbit.vcell.client.PopupGenerator;
import cbit.vcell.client.UserMessage;
import cbit.vcell.client.constants.ApplicationActionCommand;
import cbit.vcell.client.constants.GuiConstants;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SimulationContext.MathMappingCallback;
import cbit.vcell.mapping.SimulationContext.NetworkGenerationRequirements;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.Simulation;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import cbit.vcell.xml.Xmlproducer;
import cbit.xml.merge.XmlTreeDiff;
import cbit.xml.merge.XmlTreeDiff.DiffConfiguration;
import cbit.xml.merge.gui.TMLPanel;
import org.vcell.client.logicalwindow.LWSize;

@SuppressWarnings("serial")
public class BioModelEditorApplicationsPanel extends BioModelEditorRightSidePanel<SimulationContext> {
	private JButton compareButton = null;
	// application popup menu items
	private JPopupMenu appsPopupMenu = null;
	private final RunQueuePanel runQueuePanel = new RunQueuePanel(this::openRun); // the model window's runs, newest first
	private JPopupMenu ivjMoreActionsPopupMenu = null;
	
	private JMenu menuAppCopyAs = null;
	private JMenuItem menuItemAppNonSpatialCopyStochastic = null;
	private JMenuItem menuItemNonSpatialCopyDeterministic = null;
	private JMenuItem menuItemAppNonSpatialCopyRulebased = null;
	
	private JMenu menuAppSpatialCopyAsNonSpatial = null;
	private JMenuItem menuItemAppSpatialCopyAsNonSpatialStochastic = null;
	private JMenuItem menuItemAppSpatialCopyAsNonSpatialDeterministic = null;
	private JMenu menuAppSpatialCopyAsSpatial = null;
	private JMenuItem menuItemAppSpatialCopyAsSpatialStochastic = null;
	private JMenuItem menuItemAppSpatialCopyAsSpatialDeterministic = null;
	private JMenuItem menuItemAppSpatialCopyAsSpatialSpringSaLaD = null;

	private JMenuItem appNewStochApp = null;
	private JMenuItem appNewDeterministicApp = null;
	private JMenuItem appNewRulebasedApp = null;
	private JMenuItem appNewSpringSaLaDApp = null;
	private JMenuItem ivjJMenuItemAppCopy = null;	
	
	private EventHandler eventHandler = new EventHandler();
	
	private class EventHandler implements java.awt.event.ActionListener {
		public void actionPerformed(java.awt.event.ActionEvent e) {
			if (e.getSource() == BioModelEditorApplicationsPanel.this.compareButton) {
				compareButtonPressed();
			} else if (e.getSource() == appNewStochApp
					|| e.getSource() == appNewDeterministicApp
					|| e.getSource() == appNewRulebasedApp
					|| e.getSource() == appNewSpringSaLaDApp
					|| e.getSource() == getJMenuItemAppCopy()
					|| e.getSource() == menuItemAppNonSpatialCopyStochastic
					|| e.getSource() == menuItemNonSpatialCopyDeterministic
					|| e.getSource() == menuItemAppNonSpatialCopyRulebased
					|| e.getSource() == menuItemAppSpatialCopyAsNonSpatialDeterministic
					|| e.getSource() == menuItemAppSpatialCopyAsNonSpatialStochastic
					|| e.getSource() == menuItemAppSpatialCopyAsSpatialDeterministic
					|| e.getSource() == menuItemAppSpatialCopyAsSpatialStochastic
					|| e.getSource() == menuItemAppSpatialCopyAsSpatialSpringSaLaD) {
				applicationMenuItem_ActionPerformed(e)	;
			} 
		}
	}

	public BioModelEditorApplicationsPanel() {
		super();
		initialize();
	}
        
	private void initialize() {
		this.setName("ApplicationsPanel");
		this.compareButton = new JButton("Compare Applications...");
		this.compareButton.setName("CompareApplicationsButton");
		this.compareButton.setToolTipText("Compare two applications: choose both in the table (Ctrl- or Cmd-click the second)");
		this.addNewButton.setText("Add Application...");
		this.addNewButton.setName("AddApplicationButton");
		this.addNewButton.setToolTipText("A new application: deterministic, stochastic, rule-based...");
		this.table.setName("ApplicationsTable");
		this.table.getAccessibleContext().setAccessibleName("Applications");
		this.configureRowButtons();

		// the applications, the last row adding one; then, between them and the runs requested, on the Run Queue's
		// title line, the tab's buttons and its search
		this.runQueuePanel.setHeaderTools(this.createToolRow());
		JComponent applications = this.table.getEnclosingScrollPane();
		JScrollPane scrollPane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this.table);
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, applications, this.runQueuePanel);
		split.setName("ApplicationsRunQueueSplit");
		split.setResizeWeight(0.5);
		split.setContinuousLayout(true);
		split.setBorder(null);
		this.setLayout(new BorderLayout());
		this.setBorder(BorderFactory.createEmptyBorder(4, 4, 0, 4));
		this.add(split, BorderLayout.CENTER);
		this.deselectOnBlankClicks(scrollPane);

		this.compareButton.setEnabled(false);
		this.compareButton.addActionListener(this.eventHandler);
		this.getJMenuAppCopyAs().addActionListener(this.eventHandler);
		this.getJMenuItemAppCopy().addActionListener(this.eventHandler);
	}

	// Compare Applications..., Open Detailed Run View... and the search, narrowing the applications (Cmd-F / Ctrl-F
	// goes to it): a row that wraps rather than insisting on its width
	private JComponent createToolRow() {
		JPanel row = org.vcell.util.gui.ButtonRowLayout.withSearch(
				java.util.List.of(this.compareButton, this.runQueuePanel.getDetailedViewButton()), this.textFieldSearch);
		row.setName("ApplicationsToolRow");
		this.textFieldSearch.setName("ApplicationsSearchField");
		this.textFieldSearch.getAccessibleContext().setAccessibleName("Search the applications");
		int menuKey = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		this.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_F, menuKey), "searchApplications");
		this.getActionMap().put("searchApplications", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event) {
				BioModelEditorApplicationsPanel.this.textFieldSearch.requestFocusInWindow();
				BioModelEditorApplicationsPanel.this.textFieldSearch.selectAll();
			}
		});
		return row;
	}

	// A click on no control: on a table's empty space, that table's rows unchosen; anywhere else, both tables'. (The
	// runs table, filling its view, sees to its own.) With no application chosen, the runs show every application's.
	// A click goes to the deepest component listening for clicks, so each of the tab's backgrounds listens.
	private void deselectOnBlankClicks(JScrollPane applicationsScroll) {
		MouseAdapter blankClick = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent event) {
				Component clicked = event.getComponent();
				boolean inApplications = SwingUtilities.isDescendingFrom(clicked, applicationsScroll);
				boolean inRuns = BioModelEditorApplicationsPanel.this.runQueuePanel.holdsRunsArea(clicked);
				if (!inRuns) BioModelEditorApplicationsPanel.this.table.clearSelection();
				if (!inApplications) BioModelEditorApplicationsPanel.this.runQueuePanel.clearSelection();
			}
		};
		BioModelEditorApplicationsPanel.listenOnBackgrounds(this, blankClick);
	}

	// the listener on a component and each of its descendants that's only a background: a panel, a label, a scroll
	// pane or its view, a split pane; not a control, nor what a table or a control holds
	private static void listenOnBackgrounds(Component component, MouseAdapter listener) {
		boolean background = component instanceof JPanel || component instanceof JLabel || component instanceof JScrollPane
				|| component instanceof JViewport || component instanceof JSplitPane;
		if (!background) return;
		component.addMouseListener(listener);
		if (!(component instanceof java.awt.Container container)) return;
		for (Component child : container.getComponents()) BioModelEditorApplicationsPanel.listenOnBackgrounds(child, listener);
	}

	// each row's Copy (a menu of the ways to copy it) and Delete, as buttons; the keyboard's Delete does the same to
	// the chosen rows
	private void configureRowButtons() {
		TableRowActions.install(this.table, java.util.List.of(
				TableRowActions.Action.always(VCellIcons.copySimIcon, "Copy this application...",
						(row, invoker, button) -> this.getMoreActionsPopupMenu().show(invoker, button.x, button.y + button.height)),
				TableRowActions.Action.always(new TrashIcon(), "Delete this application", (row, invoker, button) -> this.deleteButtonPressed())),
				this.addNewButton);
		this.table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteApplications");
		this.table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "deleteApplications");
		this.table.getActionMap().put("deleteApplications", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event) {
				BioModelEditorApplicationsPanel.this.deleteButtonPressed();
			}
		});
	}

	public static void main(java.lang.String[] args) {
		try {
			UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
			
			JFrame frame = new javax.swing.JFrame();
			BioModelEditorApplicationsPanel panel = new BioModelEditorApplicationsPanel();
			frame.add(panel);
			frame.addWindowListener(new java.awt.event.WindowAdapter() {
				public void windowClosing(java.awt.event.WindowEvent e) {
					System.exit(0);
				};
			});
			frame.pack();
			frame.setVisible(true);
		} catch (Throwable exception) {
			System.err.println("Exception occurred in main() of javax.swing.JPanel");
			exception.printStackTrace(System.out);
		}
	}
	
	protected void newButtonPressed() {
		getNewAppPopupMenu().show(addNewButton, 0, addNewButton.getHeight());
	}

	/** The model window's simulation runs, to list beside the applications. */
	public void setSimulationRunQueue(cbit.vcell.client.SimulationRunQueue queue) {
		runQueuePanel.setQueue(queue);
	}

	// a run's simulation, chosen in its application's Simulations
	private void openRun(cbit.vcell.client.SimulationRunQueue.Run run) {
		if (selectionManager == null || !(run.getSimulation().getSimulationOwner() instanceof SimulationContext simulationContext)) return;
		selectionManager.followHyperlink(new SelectionManager.ActiveView(simulationContext, DocumentEditorTreeFolderClass.SIMULATIONS_NODE,
				SelectionManager.ActiveViewID.simulations), run.getSimulation());
	}

	/** The New Application menu (which kind: deterministic, stochastic...), shown at this point of the invoker. */
	public void showNewApplicationMenu(java.awt.Component invoker, int x, int y) {
		getNewAppPopupMenu().show(invoker, x, y);
	}

	private void compareButtonPressed() {
		int[] rows = table.getSelectedRows();
		if (rows == null || rows.length != 2) {
			return;
		}
		try {
			SimulationContext simContext1 = tableModel.getValueAt(rows[0]);
			SimulationContext simContext2 = tableModel.getValueAt(rows[1]);
			BioModel bioModel = simContext1.getBioModel();
			MathMappingCallback callback = new MathMappingCallback() {
				@Override
				public void setProgressFraction(float fractionDone) {
					Thread.dumpStack();
					System.out.println("---> stdout mathMapping: progress = "+(fractionDone*100.0)+"% done");
				}
				
				@Override
				public void setMessage(String message) {
					Thread.dumpStack();
					System.out.println("---> stdout mathMapping: message = "+message);
				}
				
				@Override
				public boolean isInterrupted() {
					return false;
				}
			};
			simContext1.refreshMathDescription(callback, NetworkGenerationRequirements.ComputeFullStandardTimeout);
			simContext2.refreshMathDescription(callback, NetworkGenerationRequirements.ComputeFullStandardTimeout);

			Xmlproducer xmlProducer = new Xmlproducer(false);
			String simContext1XML = XmlUtil.xmlToString(xmlProducer.getXML(simContext1,bioModel));
			String simContext2XML = XmlUtil.xmlToString(xmlProducer.getXML(simContext2,bioModel));

			DiffConfiguration comparisonSetting = DiffConfiguration.COMPARE_DOCS_OTHER;
			XmlTreeDiff diffTree = XmlHelper.compareMerge(simContext1XML, simContext2XML, comparisonSetting , true);
			String baselineDesc = "application "+simContext1.getName();
			String modifiedDesc = "application "+simContext2.getName();
			TMLPanel comparePanel = new TMLPanel();
			comparePanel.setXmlTreeDiff(diffTree);
			comparePanel.setBaselineVersionDescription(baselineDesc);
			comparePanel.setModifiedVersionDescription(modifiedDesc);

			ChildWindowManager childWindowManager = ChildWindowManager.findChildWindowManager(this);
			String title = "comparing application "+simContext1.getName()+" and "+simContext2.getName();
			HelpContext.setPage(comparePanel, HelpIds.COMPARE_APPLICATIONS);
			comparePanel.setHelpPage(HelpIds.COMPARE_APPLICATIONS);
			ChildWindow childWindow = childWindowManager.addChildWindow(comparePanel, diffTree, title, true);
			childWindow.setSize(LWSize.ems(50, 50));
			childWindow.show();
		} catch (XmlParseException e) {
			e.printStackTrace();
			DialogUtils.showErrorDialog(this, "failed to compare applications: \n\n"+e.getMessage());
		}
		
	}
	
	protected void deleteButtonPressed() {
		java.util.List<SimulationContext> applications = new ArrayList<>();
		for (int row : this.table.getSelectedRows()) {
			SimulationContext application = this.tableModel.getValueAt(row);
			if (null != application) applications.add(application);
		}
		this.confirmAndDelete(applications);
	}

	// the applications deleted, with their simulations, once the user says so
	private void confirmAndDelete(java.util.List<SimulationContext> applications) {
		if (applications.isEmpty()) return;
		int simulations = 0;
		for (SimulationContext application : applications) simulations += application.getSimulations().length;
		String what = 1 == applications.size() ? "application '" + applications.get(0).getName() + "'" : applications.size() + " applications";
		String whose = 1 == applications.size() ? "its" : "their";
		String along = 0 == simulations ? "" : ", with " + whose + " " + (1 == simulations ? "simulation" : simulations + " simulations") + ",";
		String confirm = PopupGenerator.showOKCancelWarningDialog(this, "Delete " + (1 == applications.size() ? "Application" : "Applications"),
				"Delete " + what + along + " from the model?");
		if (UserMessage.OPTION_CANCEL.equals(confirm)) return;
		try {
			for (SimulationContext application : applications) this.deleteApplication(application);
		} catch (PropertyVetoException exception) {
			exception.printStackTrace();
			DialogUtils.showErrorDialog(this, exception.getMessage());
		}
	}

	@Override
	protected BioModelEditorRightSideTableModel<SimulationContext> createTableModel() {
		return new BioModelEditorApplicationsTableModel(table);
	}

	@Override
	protected void tableSelectionChanged() {
		super.tableSelectionChanged();
		int[] rows = this.table.getSelectedRows();
		this.compareButton.setEnabled(2 == rows.length);
		java.util.List<SimulationContext> chosen = new ArrayList<>();
		for (int row : rows) {
			SimulationContext application = this.tableModel.getValueAt(row);
			if (null != application) chosen.add(application);
		}
		this.runQueuePanel.showOnly(chosen);
	}

	private javax.swing.JPopupMenu getMoreActionsPopupMenu() {
		if (ivjMoreActionsPopupMenu == null) {
			try {
				ivjMoreActionsPopupMenu = new javax.swing.JPopupMenu();
				ivjMoreActionsPopupMenu.setName("AppPopupMenu");
				// user code begin {1}
				// user code end
			} catch (java.lang.Throwable ivjExc) {
				// user code begin {2}
				// user code end
				handleException(ivjExc);
			}
		}
		ivjMoreActionsPopupMenu.removeAll();
		ivjMoreActionsPopupMenu.add(getJMenuItemAppCopy());
		ivjMoreActionsPopupMenu.add(getJMenuAppCopyAs());
		return ivjMoreActionsPopupMenu;
	}

	private javax.swing.JPopupMenu getNewAppPopupMenu() {
		if (appsPopupMenu == null) {
			try {
				appsPopupMenu = new javax.swing.JPopupMenu();
				appsPopupMenu.setName("AppPopupMenu");
				
				//Menu items in Menu-New
				appNewStochApp=new JMenuItem(GuiConstants.MENU_TEXT_STOCHASTIC_APPLICATION);
				appNewStochApp.setActionCommand(GuiConstants.ACTIONCMD_CREATE_STOCHASTIC_APPLICATION);
				appNewStochApp.addActionListener(eventHandler);
				
				appNewDeterministicApp = new javax.swing.JMenuItem(GuiConstants.MENU_TEXT_DETERMINISTIC_APPLICATION);
				appNewDeterministicApp.setActionCommand(GuiConstants.ACTIONCMD_CREATE_DETERMINISTIC_APPLICATION);
				appNewDeterministicApp.addActionListener(eventHandler);
				
				appNewRulebasedApp = new javax.swing.JMenuItem(GuiConstants.MENU_TEXT_RULEBASED_APPLICATION);
				appNewRulebasedApp.setActionCommand(GuiConstants.ACTIONCMD_CREATE_RULEBASED_APPLICATION);
				appNewRulebasedApp.addActionListener(eventHandler);

				appNewSpringSaLaDApp = new javax.swing.JMenuItem(GuiConstants.MENU_TEXT_SPRINGSALAD_APPLICATION);
				appNewSpringSaLaDApp.setActionCommand(GuiConstants.ACTIONCMD_CREATE_SPRINGSALAD_APPLICATION);
				appNewSpringSaLaDApp.addActionListener(eventHandler);

				//add menu items to menu
				appsPopupMenu.add(appNewDeterministicApp);
				appsPopupMenu.add(appNewStochApp);
				appsPopupMenu.add(appNewRulebasedApp);
				boolean enableSpringSaLaD = SsldUtils.isSsldEnabled();
				if (enableSpringSaLaD) {
					appsPopupMenu.add(appNewSpringSaLaDApp);
				}
				// user code begin {1}
				// user code end
			} catch (java.lang.Throwable ivjExc) {
				// user code begin {2}
				// user code end
				handleException(ivjExc);
			}
		}
		return appsPopupMenu;
	}

	/**
	 * Return the JMenuItemCopy property value.
	 * @return javax.swing.JMenuItem
	 */
	/* WARNING: THIS METHOD WILL BE REGENERATED. */
	private javax.swing.JMenu getJMenuAppCopyAs() {
		if (menuAppCopyAs == null) {
			try {
				menuAppCopyAs = new javax.swing.JMenu(GuiConstants.MENU_TEXT_APP_COPYAS);

				menuItemAppNonSpatialCopyStochastic=new JMenuItem(GuiConstants.MENU_TEXT_STOCHASTIC_APPLICATION);
				menuItemAppNonSpatialCopyStochastic.setActionCommand(GuiConstants.ACTIONCMD_NON_SPATIAL_COPY_TO_STOCHASTIC_APPLICATION);
				menuItemAppNonSpatialCopyStochastic.addActionListener(eventHandler);
				
				menuItemNonSpatialCopyDeterministic = new javax.swing.JMenuItem(GuiConstants.MENU_TEXT_DETERMINISTIC_APPLICATION);
				menuItemNonSpatialCopyDeterministic.setActionCommand(GuiConstants.ACTIONCMD_NON_SPATIAL_COPY_TO_DETERMINISTIC_APPLICATION);
				menuItemNonSpatialCopyDeterministic.addActionListener(eventHandler);				
				
				menuItemAppNonSpatialCopyRulebased = new javax.swing.JMenuItem(GuiConstants.MENU_TEXT_RULEBASED_APPLICATION);
				menuItemAppNonSpatialCopyRulebased.setActionCommand(GuiConstants.ACTIONCMD_NON_SPATIAL_COPY_TO_RULEBASED_APPLICATION);
				menuItemAppNonSpatialCopyRulebased.addActionListener(eventHandler);				

				menuAppSpatialCopyAsNonSpatial = new JMenu(GuiConstants.MENU_TEXT_NON_SPATIAL_APPLICATION);
				menuItemAppSpatialCopyAsNonSpatialDeterministic = new JMenuItem(GuiConstants.MENU_TEXT_DETERMINISTIC_APPLICATION);
				menuItemAppSpatialCopyAsNonSpatialDeterministic.setActionCommand(GuiConstants.ACTIONCMD_SPATIAL_COPY_TO_NON_SPATIAL_DETERMINISTIC_APPLICATION);
				menuItemAppSpatialCopyAsNonSpatialDeterministic.addActionListener(eventHandler);
				menuItemAppSpatialCopyAsNonSpatialStochastic = new JMenuItem(GuiConstants.MENU_TEXT_STOCHASTIC_APPLICATION);
				menuItemAppSpatialCopyAsNonSpatialStochastic.setActionCommand(GuiConstants.ACTIONCMD_SPATIAL_COPY_TO_NON_SPATIAL_STOCHASTIC_APPLICATION);
				menuItemAppSpatialCopyAsNonSpatialStochastic.addActionListener(eventHandler);
				menuAppSpatialCopyAsNonSpatial.add(menuItemAppSpatialCopyAsNonSpatialDeterministic);
				menuAppSpatialCopyAsNonSpatial.add(menuItemAppSpatialCopyAsNonSpatialStochastic);
				
				menuAppSpatialCopyAsSpatial = new JMenu(GuiConstants.MENU_TEXT_SPATIAL_APPLICATION);
				menuItemAppSpatialCopyAsSpatialDeterministic = new JMenuItem(GuiConstants.MENU_TEXT_DETERMINISTIC_APPLICATION);
				menuItemAppSpatialCopyAsSpatialDeterministic.setActionCommand(GuiConstants.ACTIONCMD_SPATIAL_COPY_TO_SPATIAL_DETERMINISTIC_APPLICATION);
				menuItemAppSpatialCopyAsSpatialDeterministic.addActionListener(eventHandler);
				menuItemAppSpatialCopyAsSpatialStochastic = new JMenuItem(GuiConstants.MENU_TEXT_STOCHASTIC_APPLICATION);
				menuItemAppSpatialCopyAsSpatialStochastic.setActionCommand(GuiConstants.ACTIONCMD_SPATIAL_COPY_TO_SPATIAL_STOCHASTIC_APPLICATION);
				menuItemAppSpatialCopyAsSpatialStochastic.addActionListener(eventHandler);
				menuItemAppSpatialCopyAsSpatialSpringSaLaD = new JMenuItem(GuiConstants.MENU_TEXT_SPRINGSALAD_APPLICATION);
				menuItemAppSpatialCopyAsSpatialSpringSaLaD.setActionCommand(GuiConstants.ACTIONCMD_SPATIAL_COPY_TO_SPATIAL_SPRINGSALAD_APPLICATION);
				menuItemAppSpatialCopyAsSpatialSpringSaLaD.addActionListener(eventHandler);
				menuAppSpatialCopyAsSpatial.add(menuItemAppSpatialCopyAsSpatialDeterministic);
				menuAppSpatialCopyAsSpatial.add(menuItemAppSpatialCopyAsSpatialStochastic);
//				menuAppSpatialCopyAsSpatial.add(menuItemAppSpatialCopyAsSpatialSpringSaLaD);
			} catch (java.lang.Throwable ivjExc) {
				handleException(ivjExc);
			}
		}
		menuAppCopyAs.removeAll();
		SimulationContext selectedSimContext = getSelectedSimulationContext();
		if (selectedSimContext != null) {
			if (selectedSimContext.getGeometry().getDimension() == 0) {
				menuAppCopyAs.add(menuItemNonSpatialCopyDeterministic);
				menuAppCopyAs.add(menuItemAppNonSpatialCopyStochastic);
				menuAppCopyAs.add(menuItemAppNonSpatialCopyRulebased);
			} else {
				menuAppCopyAs.add(menuAppSpatialCopyAsNonSpatial);
				menuAppCopyAs.add(menuAppSpatialCopyAsSpatial);
			}
		}
		return menuAppCopyAs;
	}

	private javax.swing.JMenuItem getJMenuItemAppCopy() {
		if (ivjJMenuItemAppCopy == null) {
			try {
				ivjJMenuItemAppCopy = new javax.swing.JMenuItem(GuiConstants.MENU_TEXT_APP_COPY);
				ivjJMenuItemAppCopy.setName("JMenuItemCopy");
				ivjJMenuItemAppCopy.setMnemonic('c');
				ivjJMenuItemAppCopy.setActionCommand(GuiConstants.ACTIONCMD_COPY_APPLICATION);
			} catch (java.lang.Throwable ivjExc) {
				// user code begin {2}
				// user code end
				handleException(ivjExc);
			}
		}
		return ivjJMenuItemAppCopy;
	}

	private void handleException(java.lang.Throwable exception) {

		/* Uncomment the following lines to print uncaught exceptions to stdout */
		System.out.println("--------- UNCAUGHT EXCEPTION ---------");
		exception.printStackTrace(System.out);
	}
	
	public void applicationMenuItem_ActionPerformed(java.awt.event.ActionEvent e) {
		String actionCommand = e.getActionCommand();
		ApplicationActionCommand acc = ApplicationActionCommand.lookup(actionCommand);
		switch (acc.actionType()) {
		case CREATE:
			newApplication(e, acc.getAppType());
			break;
		case COPY_AS_IS:
			copyApplication();
			break;
		case COPY_CHANGE:
			boolean bothSpatial = acc.isSourceSpatial() && acc.isDestSpatial();
			copyApplication(bothSpatial,acc.getAppType());
			break;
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
	
	private SimulationContext getSelectedSimulationContext() {
		int[] rows = table.getSelectedRows();
		if (rows != null && rows.length == 1) {					
			return tableModel.getValueAt(rows[0]);
		}
		return null;
	}

	private void copyApplication(final boolean bSpatial, SimulationContext.Application appType) { 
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
				setSelectedObjects(new Object[]{newSimulationContext});
			}
		};
		ClientTaskDispatcher.dispatch(this, new Hashtable<String, Object>(), allTasks,  false);
	}
	private void newApplication(java.awt.event.ActionEvent event,SimulationContext.Application appType) {
		AsynchClientTask[] newApplicationTasks = ClientTaskManager.newApplication(this,bioModel,appType);
		AsynchClientTask[] tasks = new AsynchClientTask[newApplicationTasks.length + 1];
		System.arraycopy(newApplicationTasks, 0, tasks, 0, newApplicationTasks.length);
		tasks[newApplicationTasks.length] = new AsynchClientTask("show application", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
			
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				SimulationContext newSimulationContext = (SimulationContext)hashTable.get("newSimulationContext");
				setSelectedObjects(new Object[]{newSimulationContext});
			}
		};
		ClientTaskDispatcher.dispatch(this, new Hashtable<String, Object>(), tasks);
	}

	private void deleteApplication(SimulationContext simulationContext) throws PropertyVetoException {
		//
		// BioModel enforces that there be no orphaned Simulations in BioModel.vetoableChange(...)
		// Check for no Simulations in SimualtionContext that is to be removed
		// otherwise a nonsense error message will be generated by BioModel
		//
		Simulation[] simulations = simulationContext.getSimulations();
		if(simulations != null && simulations.length != 0){
			for (Simulation simulation : simulations) {
				bioModel.removeSimulation(simulation);
			}
		}
		bioModel.removeSimulationContext(simulationContext);
	}
	
	public void onSelectedObjectsChange(Object[] selectedObjects) {
		setTableSelections(selectedObjects, table, tableModel);
	}
}
