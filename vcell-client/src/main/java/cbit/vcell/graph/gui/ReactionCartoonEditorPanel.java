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
import cbit.vcell.resource.VCellConfiguration;
import org.vcell.util.gui.VCellIcons;
import org.vcell.util.gui.CollapsibleToolGroup;
import org.vcell.util.OperatingSystemInfo;
import javax.swing.KeyStroke;
import javax.swing.JTextField;
import javax.swing.JSeparator;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JMenu;
import javax.swing.JLabel;
import javax.swing.JComponent;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.BorderFactory;
import java.awt.event.KeyEvent;
import java.awt.Component;
import org.vcell.documentation.HelpIds;
import cbit.vcell.client.laf.VCellFonts;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.ButtonModel;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import org.vcell.util.graphlayout.ExpandCanvasLayouter;
import org.vcell.util.graphlayout.GenericLogicGraphLayouter;
import org.vcell.util.graphlayout.RandomLayouter;
import org.vcell.util.graphlayout.ShrinkCanvasLayouter;
import org.vcell.util.graphlayout.SimpleElipticalLayouter;
import org.vcell.util.graphlayout.energybased.EnergyMinimizingLayouter;
import org.vcell.util.gui.JToolBarToggleButton;
import org.vcell.util.gui.ViewPortStabilizer;

import cbit.gui.graph.GraphLayoutManager;
import cbit.gui.graph.gui.CartoonTool.Mode;
import cbit.gui.graph.gui.GraphPane;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.graph.ReactionCartoon;
import cbit.vcell.graph.ReactionCartoonFull;
import cbit.vcell.graph.ReactionCartoonMolecule;
import cbit.vcell.graph.ReactionCartoonRule;
import cbit.vcell.graph.structures.StructureSuite;
import cbit.vcell.model.Model;

@SuppressWarnings("serial")
public class ReactionCartoonEditorPanel extends JPanel implements ActionListener {
	public static final Dimension TOOL_BAR_SEPARATOR_SIZE = new Dimension(10,0);
	public static final Dimension NARROW_SEPARATOR_SIZE = new Dimension(2,0);
	public static final Dimension WIDE_SEPARATOR_SIZE = new Dimension(15,0);
	public static final String PROPERTY_NAME_FLOATING = "Floating";
	public static final Dimension TOOL_BAR_BUTTON_SIZE = new Dimension(28, 28);
	private GraphPane graphPane = null;
	private JToolBar toolBar = null; // the tools: the five at the left, then the groups
	private final JToolBar trailingToolBar = new JToolBar(); // at the right: the host's tools, search, help, float
	private final JPanel toolsOrSearch = new JPanel(new java.awt.CardLayout());
	private static final String TOOLS_CARD = "tools", SEARCH_CARD = "search";
	private final JTextField searchField = new JTextField(20);
	private JButton searchButton = null;
	private boolean searchShown = false;
	private final List<JComponent> hostTools = new ArrayList<>();
	private java.util.function.Supplier<List<? extends JComponent>> hostMenuItems = List::of;
	private final List<CollapsibleToolGroup> toolGroups = new ArrayList<>();
	private CollapsibleToolGroup ruleViewGroup = null;
	private boolean ruleViewShown = false; // the model has rules, so the rule views apply
	private static final String OPEN_GROUPS_KEY = "vcell.client.reactionDiagram.openToolGroups";
	private static final Dimension GROUP_GAP = new Dimension(6, 0);
	private JToolBarToggleButton speciesButton = null;
	private JToolBarToggleButton fluxReactionButton = null;
	private JToolBarToggleButton lineDirectedButton = null;
//	private JToolBarToggleButton lineCatalystButton = null;
	private JToolBarToggleButton selectButton = null;
	protected List<JToolBarToggleButton> modeButtons = null;
	protected List<JToolBarToggleButton> viewButtons = null;
	private ButtonGroup modeButtonGroup = new ButtonGroup();
	private ButtonGroup viewButtonGroup = new ButtonGroup();
	
	protected List<JToolBarToggleButton> sizeOptionsButtons = null;
	private ButtonGroup sizeOptionsButtonGroup = new ButtonGroup();
	
	private JScrollPane scrollPane = null;
	protected ViewPortStabilizer viewPortStabilizer = null;
	private JButton annealLayoutButton = null;
	private JButton circleLayoutButton = null;
	private JButton levellerLayoutButton = null;
	private JButton randomLayoutButton = null;
	private JButton relaxerLayoutButton = null;
	private JButton zoomInButton = null;
	private JButton zoomOutButton = null;
	private JButton zoomToFitButton = null;
	private JButton resetZoomButton = null;
	private JButton controlsHelpButton = null;
	private JButton glgLayoutJButton = null;
	private JButton shrinkCanvasButton = null;
	private JButton expandCanvasButton = null;
	private final ReactionCartoonFull reactionCartoonFull = new ReactionCartoonFull();
	private final ReactionCartoonMolecule reactionCartoonMolecule = new ReactionCartoonMolecule();
	private final ReactionCartoonRule reactionCartoonRule = new ReactionCartoonRule();
	private ReactionCartoon currentReactionCartoon = reactionCartoonFull;	// for simplicity we initialize with the full cartoon
	
	private final ReactionCartoonTool reactionCartoonTool = new ReactionCartoonTool();

	private boolean bFloatingRequested = false;
	private JButton floatRequestButton = null;
	
	public final static String IMAGE_PATH = "/images/layout/";
	private final static Icon randomLayoutIcon = loadIcon(IMAGE_PATH + "random.gif");
	private final static Icon circleLayoutIcon = loadIcon(IMAGE_PATH + "circular.gif");
	private final static Icon annealedLayoutIcon = loadIcon(IMAGE_PATH + "annealed.gif");
	private final static Icon levelledLayoutIcon = loadIcon(IMAGE_PATH + "levelled.gif");
	private final static Icon relaxedLayoutIcon = loadIcon(IMAGE_PATH + "relaxed.gif");
	private final static Icon glgLayoutIcon = loadIcon(IMAGE_PATH + "glg3.gif");
	private final static Icon shrinkLayoutIcon = loadIcon(IMAGE_PATH + "shrink.gif");
	private final static Icon expandLayoutIcon = loadIcon(IMAGE_PATH + "expand.gif");

	
	public ReactionCartoonEditorPanel() {
		super();
		initialize();
	}

	private static Icon loadIcon(String fileName) {
		return new ImageIcon(ReactionCartoonEditorPanel.class.getResource(fileName));
	}
	
	public void actionPerformed(ActionEvent event) {
		try {
			Object source = event.getSource();
			if (getModeButtons().contains(source)) {
				getReactionCartoonTool().setModeString(event.getActionCommand());
			} else if (getViewButtons().contains(source)) {
				String command = event.getActionCommand();
				setViewMode(command);
			} else if (getSizeOptionsButtons().contains(source)) {
				String command = event.getActionCommand();
				setSizeMode(command);
			} else if(source == getHighlightCatalystsButton()) {
				currentReactionCartoon.setHighlightCatalystMode(getHighlightCatalystsButton().isSelected() ? true : false);
				currentReactionCartoon.refreshAll();
			}
			else if (source == getRandomLayoutButton())
				getReactionCartoonTool().layout(RandomLayouter.LAYOUT_NAME);
			else if (source == getAnnealLayoutButton())
				getReactionCartoonTool().layout(GraphLayoutManager.OldLayouts.ANNEALER);
			else if (source == getCircleLayoutButton())
				getReactionCartoonTool().layout(SimpleElipticalLayouter.LAYOUT_NAME);
			else if (source == getRelaxerLayoutButton())
				getReactionCartoonTool().layout(GraphLayoutManager.OldLayouts.RELAXER);
			else if (source == getLevellerLayoutButton())
				getReactionCartoonTool().layout(GraphLayoutManager.OldLayouts.LEVELLER);


			else if (source == getGlgLayoutJButton())
//				System.out.println("GLG Layout has been removed");
				getReactionCartoonTool().layout(GenericLogicGraphLayouter.LAYOUT_NAME);
			else if (source == getShrinkCanvasButton())
				getReactionCartoonTool().layout(ShrinkCanvasLayouter.LAYOUT_NAME);
			else if (source == getExpandCanvasButton())
				getReactionCartoonTool().layout(ExpandCanvasLayouter.LAYOUT_NAME);
			else if (source == getFloatRequestButton()) 
				setFloatingRequested(!bFloatingRequested);
		} catch (Throwable throwable) {
			handleException(throwable);
		}
	}

	@Deprecated
	public void cleanupOnClose() {
		reactionCartoonFull.cleanupAll();
		reactionCartoonMolecule.cleanupAll();
		reactionCartoonRule.cleanupAll();
	}
	
	private JButton getAnnealLayoutButton() {
		if (annealLayoutButton == null) {
			try {
				annealLayoutButton = createToolBarButton();
				annealLayoutButton.setName("AnnealLayoutButton");
				annealLayoutButton.setToolTipText("Annealing Layout");
				annealLayoutButton.setIcon(annealedLayoutIcon);
				annealLayoutButton.setActionCommand("AnnealLayout");
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return annealLayoutButton;
	}

	private JButton getCircleLayoutButton() {
		if (circleLayoutButton == null) {
			try {
				circleLayoutButton = createToolBarButton();
				circleLayoutButton.setName("CircleLayoutButton");
				circleLayoutButton.setToolTipText("Circular Layout");
				circleLayoutButton.setIcon(circleLayoutIcon);
				circleLayoutButton.setActionCommand("CircleLayout");
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return circleLayoutButton;
	}

	public DocumentManager getDocumentManager() {
		return getReactionCartoonTool().getDocumentManager();
	}

//	private JToolBarToggleButton getFluxButton() {
//		if (fluxButton == null) {
//			try {
//				fluxButton = new JToolBarToggleButton();
//				fluxButton.setName("FluxButton");
//				fluxButton.setToolTipText("Flux Tool");
//				fluxButton.setText("");
//				fluxButton.setMaximumSize(TOOL_BAR_BUTTON_SIZE);
//				fluxButton.setActionCommand(Mode.FLUX.getActionCommand());
//				fluxButton.setIcon(new ImageIcon(getClass().getResource("/images/flux.gif")));
//				fluxButton.setPreferredSize(TOOL_BAR_BUTTON_SIZE);
//				fluxButton.setEnabled(true);
//				fluxButton.setMinimumSize(TOOL_BAR_BUTTON_SIZE);
//			} catch (Throwable throwable) {
//				handleException(throwable);
//			}
//		}
//		return fluxButton;
//	}

	private JButton getGlgLayoutJButton() {
		if (glgLayoutJButton == null) {
			try {
				glgLayoutJButton = createToolBarButton();
				glgLayoutJButton.setName("GlgLayoutJButton");
				glgLayoutJButton.setToolTipText("Layout GLG");
				glgLayoutJButton.setIcon(glgLayoutIcon);
				glgLayoutJButton.setEnabled(true);
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return glgLayoutJButton;
	}

	private JButton getShrinkCanvasButton() {
		if (shrinkCanvasButton == null) {
			try {
				shrinkCanvasButton = createToolBarButton();
				shrinkCanvasButton.setName("ShrinkCanvasButton");
				ResizeCanvasShapeIcon.setCanvasNormalMod(shrinkCanvasButton, ResizeCanvasShapeIcon.Sign.shrink);
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return shrinkCanvasButton;
	}

	private JButton getExpandCanvasButton() {
		if (expandCanvasButton == null) {
			try {
				expandCanvasButton = createToolBarButton();
				expandCanvasButton.setName("ExpandCanvasButton");
				ResizeCanvasShapeIcon.setCanvasNormalMod(expandCanvasButton, ResizeCanvasShapeIcon.Sign.expand);
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return expandCanvasButton;
	}

	private GraphPane getGraphPane() {
		if (graphPane == null) {
			try {
				graphPane = new GraphPane();
				graphPane.setName("GraphPane");
				graphPane.setBounds(0, 0, 372, 364);
				// both cartoons (shown in turn) zoom together, so switching between them keeps the zoom
				graphPane.setZoomApplier(zoomPercent -> {
					try {
						reactionCartoonFull.getResizeManager().setZoomPercent(zoomPercent);
						reactionCartoonMolecule.getResizeManager().setZoomPercent(zoomPercent);
					} catch (Exception e) {
						handleException(e);
					}
				});
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return graphPane;
	}

	private JScrollPane getJScrollPane() {
		if (scrollPane == null) {
			try {
				scrollPane = new JScrollPane();
				scrollPane.setName("JScrollPane1");
				scrollPane.setPreferredSize(new Dimension(22, 396));
				scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS);
				scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
//				scrollPane.setMinimumSize(new Dimension(22, 396));
				getJScrollPane().setViewportView(getGraphPane());
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return scrollPane;
	}

	// The tool bar's area: its tools (scrolling sideways, should they ever not fit), or the search in their place; and at
	// the right, whatever shows the diagram adds (Delete, Pathway Links), the search's button, help and float
	private JComponent createToolBarArea() {
		JScrollPane toolsScroll = new JScrollPane(this.getJToolBar(), ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		toolsScroll.setName("ToolBarScroll");
		toolsScroll.setBorder(null);
		toolsScroll.setViewportBorder(null);
		this.toolsOrSearch.add(toolsScroll, TOOLS_CARD);
		this.toolsOrSearch.add(this.createSearchBar(), SEARCH_CARD);
		this.toolsOrSearch.setName("ToolsOrSearch");

		this.trailingToolBar.setName("TrailingToolBar");
		this.trailingToolBar.setFloatable(false);
		this.trailingToolBar.setBorder(null);
		this.trailingToolBar.add(this.getSearchButton());
		this.trailingToolBar.add(getControlsHelpButton(), getControlsHelpButton().getName());
		this.trailingToolBar.add(getFloatRequestButton());
		for (Component tool : this.trailingToolBar.getComponents()) tool.setFocusable(true);

		JPanel area = new JPanel(new BorderLayout());
		area.setName("ToolBarArea");
		area.add(this.toolsOrSearch, BorderLayout.CENTER);
		area.add(this.trailingToolBar, BorderLayout.EAST);
		// Cmd-F / Ctrl-F searches, Escape closes the search
		int menuKey = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		this.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_F, menuKey), "searchDiagram");
		this.getActionMap().put("searchDiagram", new javax.swing.AbstractAction() {
			@Override public void actionPerformed(ActionEvent e) { ReactionCartoonEditorPanel.this.showSearch(true); }
		});
		return area;
	}

	/**
	 * Tools of whatever shows the diagram (its Delete and Pathway Links, say), at the tool bar's right, before the
	 * search's button.
	 */
	public void setHostTools(List<? extends JComponent> tools) {
		for (JComponent tool : this.hostTools) this.trailingToolBar.remove(tool);
		this.hostTools.clear();
		this.hostTools.addAll(tools);
		for (int index = 0; index < tools.size(); index++) {
			JComponent tool = tools.get(index);
			tool.setFocusable(true);
			this.trailingToolBar.add(tool, index);
		}
		this.trailingToolBar.revalidate();
		this.trailingToolBar.repaint();
	}

	/** Menu items of whatever shows the diagram (Pathway Links, say), for the diagram's right-click menu. */
	public void setHostMenuItems(java.util.function.Supplier<List<? extends JComponent>> hostMenuItems) {
		this.hostMenuItems = null == hostMenuItems ? List::of : hostMenuItems;
	}

	// The search, over the tools: it marks the diagram's matching shapes as it is typed; Done (or Escape) closes it
	private JComponent createSearchBar() {
		this.searchField.setName("DiagramSearchField");
		this.searchField.putClientProperty("JTextField.variant", "search");
		this.searchField.getAccessibleContext().setAccessibleName("Search the diagram");
		this.searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { ReactionCartoonEditorPanel.this.searchDiagram(); }
			@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { ReactionCartoonEditorPanel.this.searchDiagram(); }
			@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { ReactionCartoonEditorPanel.this.searchDiagram(); }
		});
		this.searchField.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeSearch");
		this.searchField.getActionMap().put("closeSearch", new javax.swing.AbstractAction() {
			@Override public void actionPerformed(ActionEvent e) { ReactionCartoonEditorPanel.this.showSearch(false); }
		});
		JLabel label = new JLabel("Search");
		label.setLabelFor(this.searchField);
		JButton done = new JButton("Done");
		done.setName("DiagramSearchDone");
		done.setToolTipText("Closes the search, and clears it");
		done.addActionListener(e -> this.showSearch(false));
		JPanel bar = new JPanel(new BorderLayout(6, 0));
		bar.setName("DiagramSearchBar");
		bar.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 4));
		bar.add(label, BorderLayout.WEST);
		bar.add(this.searchField, BorderLayout.CENTER);
		bar.add(done, BorderLayout.EAST);
		return bar;
	}

	private JButton getSearchButton() {
		if (null == this.searchButton) {
			this.searchButton = createToolBarButton();
			this.searchButton.setName("DiagramSearchButton");
			this.searchButton.setIcon(VCellIcons.pathwayLookupIcon);
			this.searchButton.setToolTipText("Search the diagram (" + (OperatingSystemInfo.getInstance().isMac() ? "\u2318" : "Ctrl+") + "F): marks the shapes that match");
			this.searchButton.getAccessibleContext().setAccessibleName("Search the diagram");
			this.searchButton.addActionListener(e -> this.showSearch(!this.searchShown));
		}
		return this.searchButton;
	}

	// The search in the tools' place, focused; or the tools back, the search cleared
	private void showSearch(boolean shown) {
		this.searchShown = shown;
		this.toolsOrSearch.getLayout();
		((java.awt.CardLayout) this.toolsOrSearch.getLayout()).show(this.toolsOrSearch, shown ? SEARCH_CARD : TOOLS_CARD);
		this.getSearchButton().setSelected(shown);
		if (shown) {
			this.searchField.requestFocusInWindow();
			this.searchField.selectAll();
			return;
		}
		this.searchField.setText("");
		this.getGraphPane().requestFocusInWindow();
	}

	private void searchDiagram() {
		if (null == this.currentReactionCartoon) return;
		String text = this.searchField.getText();
		this.currentReactionCartoon.searchText(null == text || text.isBlank() ? null : text);
		this.getGraphPane().repaint();
	}

	// The groups the user left open, remembered across windows and launches
	private static java.util.Set<String> openGroupNames() {
		try {
			String saved = VCellConfiguration.getValue(OPEN_GROUPS_KEY, "");
			return new java.util.HashSet<>(java.util.Arrays.asList(saved.split(",")));
		} catch (Exception e) {
			return new java.util.HashSet<>();
		}
	}

	private void saveOpenGroups() {
		String open = this.toolGroups.stream().filter(CollapsibleToolGroup::isOpen).map(CollapsibleToolGroup::getName).collect(java.util.stream.Collectors.joining(","));
		try {
			VCellConfiguration.putValue(OPEN_GROUPS_KEY, open);
		} catch (Exception e) {
			// unsaved: it holds until VCell closes
		}
	}

	/**
	 * The five tools as one stop for Tab (the one chosen, as Swing has it for a button group), and Left and Right to
	 * choose the one before or after, as a group of radio buttons has it: otherwise only the chosen tool is reachable by
	 * keyboard.
	 */
	private static void stepWithArrows(List<? extends AbstractButton> tools) {
		for (int index = 0; index < tools.size(); index++) {
			AbstractButton tool = tools.get(index);
			tool.setFocusable(true);
			AbstractButton before = tools.get((index + tools.size() - 1) % tools.size());
			AbstractButton after = tools.get((index + 1) % tools.size());
			ReactionCartoonEditorPanel.bindKey(tool, KeyEvent.VK_LEFT, "chooseToolBefore", before);
			ReactionCartoonEditorPanel.bindKey(tool, KeyEvent.VK_RIGHT, "chooseToolAfter", after);
		}
	}

	private static void bindKey(AbstractButton tool, int key, String name, AbstractButton target) {
		tool.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, 0), name);
		tool.getActionMap().put(name, new javax.swing.AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				target.doClick();
				target.requestFocusInWindow();
			}
		});
	}

	// A group of the tool bar's tools, folded behind one button, open if the user left it open
	private CollapsibleToolGroup addToolGroup(JToolBar bar, String name, Icon icon, List<? extends AbstractButton> tools, java.util.Set<String> openNames) {
		CollapsibleToolGroup group = new CollapsibleToolGroup(name, icon, tools);
		for (AbstractButton tool : tools) tool.setFocusable(true);
		group.addTo(bar);
		group.setOpen(openNames.contains(name));
		group.setOpenListener(open -> this.saveOpenGroups());
		bar.addSeparator(GROUP_GAP);
		this.toolGroups.add(group);
		return group;
	}

	/**
	 * The right-click menu's sections that mirror the tool bar's groups (View, Layout, Rule View, Display), and whatever
	 * shows the diagram adds (Pathway Links), each set apart by a separator: what the menu adds below its own items.
	 */
	List<JComponent> createMenuSections() {
		List<JComponent> sections = new ArrayList<>();
		List<? extends JComponent> host = this.hostMenuItems.get();
		if (!host.isEmpty()) {
			sections.add(new JSeparator());
			sections.addAll(host);
		}
		sections.add(new JSeparator());
		for (AbstractButton tool : List.of(this.getZoomInButton(), this.getZoomOutButton(), this.getZoomToFitButton(), this.getResetZoomButton(), this.getExpandCanvasButton(), this.getShrinkCanvasButton())) {
			sections.add(ReactionCartoonEditorPanel.menuItemFor(tool));
		}
		sections.add(new JSeparator());
		JMenu layout = new JMenu("Layout");
		for (AbstractButton tool : List.of(this.getRandomLayoutButton(), this.getCircleLayoutButton(), this.getAnnealLayoutButton(), this.getLevellerLayoutButton(), this.getRelaxerLayoutButton(), this.getGlgLayoutJButton())) {
			layout.add(ReactionCartoonEditorPanel.menuItemFor(tool));
		}
		sections.add(layout);
		if (this.getUngroupButton().isEnabled() && this.ruleViewShown) {
			JMenu ruleView = new JMenu("Rule View");
			for (JToolBarToggleButton tool : List.of(this.getUngroupButton(), this.getGroupMoleculeButton())) ruleView.add(ReactionCartoonEditorPanel.choiceFor(tool, true));
			sections.add(ruleView);
		}
		JMenu display = new JMenu("Display");
		display.add(ReactionCartoonEditorPanel.choiceFor(this.getHighlightCatalystsButton(), false));
		display.addSeparator();
		for (JToolBarToggleButton tool : List.of(this.getEqualSizeButton(), this.getSizeByWeightButton(), this.getSizeByLengthButton())) display.add(ReactionCartoonEditorPanel.choiceFor(tool, true));
		sections.add(display);
		return sections;
	}

	// A menu item that does what a tool bar button does, named by its tooltip (without its icon)
	private static JMenuItem menuItemFor(AbstractButton tool) {
		JMenuItem item = new JMenuItem(ReactionCartoonEditorPanel.toolLabel(tool));
		item.setEnabled(tool.isEnabled());
		item.addActionListener(e -> tool.doClick());
		return item;
	}

	// A check (or, among a tool bar's choices, a radio) item showing a toggle button's state, and pressing it
	private static JMenuItem choiceFor(AbstractButton tool, boolean radio) {
		JMenuItem item = radio ? new JRadioButtonMenuItem(ReactionCartoonEditorPanel.toolLabel(tool), tool.isSelected())
				: new JCheckBoxMenuItem(ReactionCartoonEditorPanel.toolLabel(tool), tool.isSelected());
		item.setEnabled(tool.isEnabled());
		item.addActionListener(e -> {
			if (!radio || !tool.isSelected()) tool.doClick();
		});
		return item;
	}

	private static String toolLabel(AbstractButton tool) {
		String text = null != tool.getToolTipText() ? tool.getToolTipText() : tool.getText();
		return null == text ? "" : text.replaceAll("<[^>]*>", "").replaceAll("\\s*\\(.*\\)$", "").strip();
	}

	private JToolBar getJToolBar() {
		if (toolBar == null) {
			try {
				toolBar = new JToolBar();
				toolBar.setName("toolBar");
				toolBar.setFloatable(false);
				toolBar.setOrientation(SwingConstants.HORIZONTAL);
				toolBar.addSeparator(TOOL_BAR_SEPARATOR_SIZE);
				toolBar.add(getSelectButton(), getSelectButton().getName());
				toolBar.addSeparator(TOOL_BAR_SEPARATOR_SIZE);
				toolBar.add(getStructureButton(), getStructureButton().getName());
				toolBar.add(getSpeciesButton(), getSpeciesButton().getName());
				toolBar.add(getLineDirectedButton(), getLineDirectedButton().getName());
//				toolBar.add(getLineCatalystButton(), getLineCatalystButton().getName());
				toolBar.add(getFluxReactionButton(), getFluxReactionButton().getName());
				//toolBar.add(getStepButton(), getStepButton().getName());
				//toolBar.add(getFluxButton(), getFluxButton().getName());
				//toolBar.add(getLineButton(), getLineButton().getName());
				toolBar.addSeparator(TOOL_BAR_SEPARATOR_SIZE);
				// the rest in groups, each folded behind one button, open where the user left it open
				java.util.Set<String> openNames = ReactionCartoonEditorPanel.openGroupNames();
				this.addToolGroup(toolBar, "View", this.getZoomInButton().getIcon(), List.of(this.getZoomInButton(), this.getZoomOutButton(),
						this.getZoomToFitButton(), this.getResetZoomButton(), this.getExpandCanvasButton(), this.getShrinkCanvasButton()), openNames);
				this.addToolGroup(toolBar, "Layout", relaxedLayoutIcon, List.of(this.getRandomLayoutButton(), this.getCircleLayoutButton(),
						this.getAnnealLayoutButton(), this.getLevellerLayoutButton(), this.getRelaxerLayoutButton(), this.getGlgLayoutJButton()), openNames);
				this.ruleViewGroup = this.addToolGroup(toolBar, "Rule View", VCellIcons.moleculesIcon,
						List.of(this.getUngroupButton(), this.getGroupMoleculeButton()), openNames);
				this.addToolGroup(toolBar, "Display", VCellIcons.speciesIcon, List.of(this.getHighlightCatalystsButton(),
						this.getEqualSizeButton(), this.getSizeByWeightButton(), this.getSizeByLengthButton()), openNames);
				ReactionCartoonEditorPanel.stepWithArrows(List.of(this.getSelectButton(), this.getStructureButton(), this.getSpeciesButton(), this.getLineDirectedButton(), this.getFluxReactionButton()));
				
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return toolBar;
	}

	private JButton createToolBarButton() {
		JButton button = new JButton();
		setToolBarButtonSizes(button);
		button.setMargin(new Insets(2, 2, 2, 2));

		return button;
	}
	
	private JButton getLevellerLayoutButton() {
		if (levellerLayoutButton == null) {
			try {
				levellerLayoutButton = createToolBarButton();
				levellerLayoutButton.setName("LevellerLayoutButton");
				levellerLayoutButton.setToolTipText("Leveller Layout");
				levellerLayoutButton.setIcon(levelledLayoutIcon);
				levellerLayoutButton.setActionCommand("LevellerLayout");
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return levellerLayoutButton;
	}

//	private JToolBarToggleButton getLineButton() {
//		if (lineButton == null) {
//			try {
//				lineButton = new JToolBarToggleButton();
//				lineButton.setName("LineButton");
//				lineButton.setToolTipText("RX Connection Tool");
//				lineButton.setText("");
//				lineButton.setMaximumSize(TOOL_BAR_BUTTON_SIZE);
//				lineButton.setActionCommand(Mode.LINE.getActionCommand());
//				lineButton.setIcon(new ImageIcon(getClass().getResource("/images/line.gif")));
//				lineButton.setPreferredSize(TOOL_BAR_BUTTON_SIZE);
//				lineButton.setMinimumSize(TOOL_BAR_BUTTON_SIZE);
//			} catch (Throwable throwable) {
//				handleException(throwable);
//			}
//		}
//		return lineButton;
//	}

	private JToolBarToggleButton getLineDirectedButton() {
		if (lineDirectedButton == null) {
			try {
//				JToolBarToggleButton button = new JToolBarToggleButton();
//				ReactionToolShapeIcon.setPlainReactionToolMod(button);
//				button.setActionCommand(Mode.LINEDIRECTED.getActionCommand());
//				lineDirectedButton = button;
				lineDirectedButton = createModeButton("LineButton", "RX Connection Tool", Mode.LINEDIRECTED, loadIcon("/images/lineDirected.gif"));
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return lineDirectedButton;
	}
//	private JToolBarToggleButton getLineCatalystButton() {
//		if (lineCatalystButton == null) {
//			try {
////				JToolBarToggleButton button = new JToolBarToggleButton();
////				ReactionToolShapeIcon.setCatalystToolMod(button);
////				button.setActionCommand(Mode.LINECATALYST.getActionCommand());
////				lineCatalystButton = button;
//				lineCatalystButton = createModeButton("LineCatalystButton", "Set a catalyst", Mode.LINECATALYST, loadIcon("/images/lineCatalyst.gif"));
//			} catch (Throwable throwable) {
//				handleException(throwable);
//			}
//		}
//		return lineCatalystButton;
//	}
	private JToolBarToggleButton getFluxReactionButton() {
		if (fluxReactionButton == null) {
			try {
//				JToolBarToggleButton button = new JToolBarToggleButton();
//				ReactionToolShapeIcon.setFluxTransportToolMod(button);
//				button.setActionCommand(Mode.FLUX.getActionCommand());
//				fluxReactionButton = button;
				fluxReactionButton = createModeButton("FluxReactionButton", "FluxReaction Tool", Mode.FLUX, loadIcon("/images/fluxItem.gif"));
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return fluxReactionButton;
	}

	public Model getModel() {
		return currentReactionCartoon.getModel();
	}

	private JButton getRandomLayoutButton() {
		if (randomLayoutButton == null) {
			try {
				randomLayoutButton = createToolBarButton();
				randomLayoutButton.setName("RandomLayoutButton");
				randomLayoutButton.setToolTipText("Random Layout");
				randomLayoutButton.setIcon(randomLayoutIcon);
				randomLayoutButton.setActionCommand("RandomLayout");
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return randomLayoutButton;
	}

	public ReactionCartoon getReactionCartoonFull() { return reactionCartoonFull; }
	public ReactionCartoon getReactionCartoonMolecule() { return reactionCartoonMolecule; }
	public ReactionCartoon getReactionCartoonRule() { return reactionCartoonRule; }
	public ReactionCartoon getReactionCartoon() { return currentReactionCartoon; }
	private ReactionCartoonTool getReactionCartoonTool() { return reactionCartoonTool; }

	private JButton getRelaxerLayoutButton() {
		if (relaxerLayoutButton == null) {
			try {
				relaxerLayoutButton = createToolBarButton();
				relaxerLayoutButton.setName("RelaxerLayoutButton");
				relaxerLayoutButton.setToolTipText("Relaxer Layou");
				relaxerLayoutButton.setIcon(relaxedLayoutIcon);
				relaxerLayoutButton.setActionCommand("RelaxerLayout");
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return relaxerLayoutButton;
	}

	private JToolBarToggleButton getSelectButton() {
		if (selectButton == null) {
			try {
				selectButton = createModeButton("SelectButton", "Select Tool", 
						Mode.SELECT, loadIcon("/images/select.gif"));
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return selectButton;
	}
	
	protected List<JToolBarToggleButton> getModeButtons() {
		if(modeButtons == null) {
			modeButtons = new ArrayList<JToolBarToggleButton>();
			modeButtons.add(getSelectButton());
			modeButtons.add(getSpeciesButton());
			modeButtons.add(getFluxReactionButton());
			//modeButtons.add(getStepButton());
			//modeButtons.add(getFluxButton());
			//modeButtons.add(getLineButton());
			modeButtons.add(getLineDirectedButton());
//			modeButtons.add(getLineCatalystButton());
			modeButtons.add(getStructureButton());
		}
		return modeButtons;
	}
	protected List<JToolBarToggleButton> getViewButtons() {
		if(viewButtons == null) {
			viewButtons = new ArrayList<JToolBarToggleButton>();
			viewButtons.add(getUngroupButton());
			viewButtons.add(getGroupMoleculeButton());
//			viewButtons.add(getGroupRuleButton());
		}
		return viewButtons;
	}
	protected List<JToolBarToggleButton> getSizeOptionsButtons() {
		if(sizeOptionsButtons == null) {
			sizeOptionsButtons = new ArrayList<JToolBarToggleButton>();
			sizeOptionsButtons.add(getEqualSizeButton());
			sizeOptionsButtons.add(getSizeByWeightButton());
			sizeOptionsButtons.add(getSizeByLengthButton());
		}
		return sizeOptionsButtons;
	}
	
	private JToolBarToggleButton createModeButton(String name, String toolTip, Mode mode, Icon icon) {
		JToolBarToggleButton button = new JToolBarToggleButton();
		button.setName(name);
		button.setToolTipText(toolTip);
		button.setActionCommand(mode.getActionCommand());
		button.setIcon(icon);
		setToolBarButtonSizes(button);
		return button;
	}

	private JToolBarToggleButton getSpeciesButton() {
		if (speciesButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				SpeciesToolShapeIcon.setSpeciesToolMod(button);
				button.setActionCommand(Mode.SPECIES.getActionCommand());
				speciesButton = button;
//				speciesButton = createModeButton("SpeciesButton", "Species Tool", Mode.SPECIES, loadIcon("/images/species.gif"));
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return speciesButton;
	}

	private JToolBarToggleButton structureButton;
	private JToolBarToggleButton getStructureButton() {
		if (structureButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				StructureToolShapeIcon.setStructureToolMod(button);
				button.setActionCommand(Mode.STRUCTURE.getActionCommand());
				structureButton = button;
//				structureButton = createModeButton("StructureButton", "Structure Tool", Mode.STRUCTURE, loadIcon("/images/feature.gif"));
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return structureButton;
	}

//	private JToolBarToggleButton getStepButton() {
//		if (stepButton == null) {
//			try {
//				stepButton = new JToolBarToggleButton();
//				stepButton.setName("StepButton");
//				stepButton.setToolTipText("Reaction Tool");
//				stepButton.setText("");
//				stepButton.setMaximumSize(TOOL_BAR_BUTTON_SIZE);
//				stepButton.setActionCommand(Mode.STEP.getActionCommand());
//				stepButton.setIcon(new ImageIcon(getClass().getResource("/images/step.gif")));
//				stepButton.setPreferredSize(TOOL_BAR_BUTTON_SIZE);
//				stepButton.setMinimumSize(TOOL_BAR_BUTTON_SIZE);
//			} catch (Throwable throwable) {
//				handleException(throwable);
//			}
//		}
//		return stepButton;
//	}

	private JButton getZoomInButton() {
		if (zoomInButton == null) zoomInButton = getGraphPane().createZoomButton(GraphPane.ZoomButton.ZOOM_IN, TOOL_BAR_BUTTON_SIZE);
		return zoomInButton;
	}

	private JButton getZoomOutButton() {
		if (zoomOutButton == null) zoomOutButton = getGraphPane().createZoomButton(GraphPane.ZoomButton.ZOOM_OUT, TOOL_BAR_BUTTON_SIZE);
		return zoomOutButton;
	}

	private JButton getZoomToFitButton() {
		if (zoomToFitButton == null) zoomToFitButton = getGraphPane().createZoomButton(GraphPane.ZoomButton.FIT, TOOL_BAR_BUTTON_SIZE);
		return zoomToFitButton;
	}

	private JButton getResetZoomButton() {
		if (resetZoomButton == null) resetZoomButton = getGraphPane().createZoomButton(GraphPane.ZoomButton.ACTUAL_SIZE, TOOL_BAR_BUTTON_SIZE);
		return resetZoomButton;
	}

	private JButton getControlsHelpButton() {
		if (this.controlsHelpButton == null) this.controlsHelpButton = GraphPane.createControlsHelpButton(TOOL_BAR_BUTTON_SIZE, HelpIds.REACTION_DIAGRAM);
		return controlsHelpButton;
	}

	private JButton getFloatRequestButton() {
		if (floatRequestButton == null) {
			try {
				floatRequestButton = createToolBarButton();
				floatRequestButton.setText("\u21b1");
				floatRequestButton.setName("FloatingButton");
				VCellFonts.setCategory(floatRequestButton, VCellFonts.Category.HEADING);
				floatRequestButton.setToolTipText("\u21b1 Float");
			} catch (Throwable ivjExc) {
				handleException(ivjExc);
			}
		}
		return floatRequestButton;
	}
// ------------------------------------------------------------------------------------

	private JToolBarToggleButton highlightCatalystsButton = null;
	private JToolBarToggleButton getHighlightCatalystsButton() {
		if (highlightCatalystsButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				HighlightCatalystShapeIcon.setStructureToolMod(button);
				button.setActionCommand(Mode.HIGHLIGHTCATALYST.getActionCommand());
				highlightCatalystsButton = button;
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return highlightCatalystsButton;
	}
	private JToolBarToggleButton equalSizeButton = null;
	private JToolBarToggleButton getEqualSizeButton() {
		if (equalSizeButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				SpeciesSizeShapeIcon.setSpeciesSizeShapeMod(button, SpeciesSizeShapeIcon.Kind.equal);
				button.setActionCommand(Mode.EQUALSIZE.getActionCommand());
				equalSizeButton = button;
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return equalSizeButton;
	}
	private JToolBarToggleButton sizeByWeightButton = null;
	private JToolBarToggleButton getSizeByWeightButton() {
		if (sizeByWeightButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				SpeciesSizeShapeIcon.setSpeciesSizeShapeMod(button, SpeciesSizeShapeIcon.Kind.weight);
				button.setActionCommand(Mode.SIZEBYWEIGHT.getActionCommand());
				sizeByWeightButton = button;
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return sizeByWeightButton;
	}
	private JToolBarToggleButton sizeByLengthButton = null;
	private JToolBarToggleButton getSizeByLengthButton() {
		if (sizeByLengthButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				SpeciesSizeShapeIcon.setSpeciesSizeShapeMod(button, SpeciesSizeShapeIcon.Kind.length);
				button.setActionCommand(Mode.SIZEBYLENGTH.getActionCommand());
				sizeByLengthButton = button;
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return sizeByLengthButton;
	}


	// TODO centralize exception handling
	private void handleException(Throwable exception) {
		System.out.println("--------- UNCAUGHT EXCEPTION --------- in CartoonPanel");
		exception.printStackTrace(System.out);
	}

	private void initConnections() throws Exception {
		for(JToolBarToggleButton modeButton : getModeButtons()) {
			modeButton.addActionListener(this);
		}
		for(JToolBarToggleButton viewButton : getViewButtons()) {
			viewButton.addActionListener(this);
		}
		ButtonModel selection = modeButtonGroup.getSelection();
		if(selection != null) {
			getReactionCartoonTool().setModeString(selection.getActionCommand());
		} else {
			getReactionCartoonTool().setMode(Mode.SELECT);
		}
		getRandomLayoutButton().addActionListener(this);
		getAnnealLayoutButton().addActionListener(this);
		getCircleLayoutButton().addActionListener(this);
		getRelaxerLayoutButton().addActionListener(this);
		getLevellerLayoutButton().addActionListener(this);
		getGlgLayoutJButton().addActionListener(this);
		getShrinkCanvasButton().addActionListener(this);
		getExpandCanvasButton().addActionListener(this);
		getFloatRequestButton().addActionListener(this);
		
		getHighlightCatalystsButton().addActionListener(this);
		for(JToolBarToggleButton sizeButton : getSizeOptionsButtons()) {
			sizeButton.addActionListener(this);
		}

	}

	private void initialize() {
		try {
			setName("CartoonPanel");
			setPreferredSize(new Dimension(54, 425));
			setLayout(new BorderLayout());
			setSize(472, 422);
//			setMinimumSize(new Dimension(54, 425));
			add(getJScrollPane(), BorderLayout.CENTER);
			viewPortStabilizer = new ViewPortStabilizer(getJScrollPane());			
			
			this.add(this.createToolBarArea(), BorderLayout.NORTH);
			this.getReactionCartoonTool().setMenuSections(this::createMenuSections);
			initConnections();
			//getModeButtonGroup().add(getStepButton());
			//getModeButtonGroup().add(getFluxButton());
			//getModeButtonGroup().add(getLineButton());
			modeButtonGroup.add(getLineDirectedButton());
//			modeButtonGroup.add(getLineCatalystButton());
			modeButtonGroup.add(getSelectButton());
			modeButtonGroup.add(getSpeciesButton());
			modeButtonGroup.add(getFluxReactionButton());
			modeButtonGroup.add(getStructureButton());
			viewButtonGroup.add(getUngroupButton());
			viewButtonGroup.add(getGroupMoleculeButton());
			sizeOptionsButtonGroup.add(getEqualSizeButton());
			sizeOptionsButtonGroup.add(getSizeByWeightButton());
			sizeOptionsButtonGroup.add(getSizeByLengthButton());
			
//			viewButtonGroup.add(getGroupRuleButton());
			getReactionCartoonTool().setReactionCartoon(currentReactionCartoon);
			getReactionCartoonTool().setGraphPane(getGraphPane());
			getReactionCartoonTool().setButtonGroup(modeButtonGroup);
			getReactionCartoonTool().setButtonGroup(viewButtonGroup);
//			getGraphPane().setGraphModel(reactionCartoonFull);
//			getGraphPane().setGraphModel(reactionCartoonMolecule);
//			getGraphPane().setGraphModel(reactionCartoonRule);
			getGraphPane().setGraphModel(currentReactionCartoon);
			refreshButtons();
			ButtonModel m = getEqualSizeButton().getModel();
			sizeOptionsButtonGroup.setSelected(m, true);
//			setViewMode(Mode.GROUP.getActionCommand());
		} catch (Throwable throwable) {
			handleException(throwable);
		}
	}
	
	public static void setToolBarButtonSizes(AbstractButton button) {
		button.setPreferredSize(TOOL_BAR_BUTTON_SIZE);
		button.setMinimumSize(TOOL_BAR_BUTTON_SIZE);
		button.setMaximumSize(TOOL_BAR_BUTTON_SIZE);
	}
	
	private JToolBarToggleButton groupMoleculeButton;
	private JToolBarToggleButton getGroupMoleculeButton() {
		if (groupMoleculeButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				GroupMoleculeToolShape.setMod(button);
				button.setActionCommand(Mode.GROUPMOLECULE.getActionCommand());
				groupMoleculeButton = button;
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return groupMoleculeButton;
	}
//	private JToolBarToggleButton groupRuleButton;
//	private JToolBarToggleButton getGroupRuleButton() {
//		if (groupRuleButton == null) {
//			try {
//				JToolBarToggleButton button = new JToolBarToggleButton();
//				GroupRuleToolShape.setMod(button);
//				button.setActionCommand(Mode.GROUPRULE.getActionCommand());
//				groupRuleButton = button;
//			} catch (Throwable throwable) {
//				handleException(throwable);
//			}
//		}
//		return groupRuleButton;
//	}
	private JToolBarToggleButton ungroupButton;
	private JToolBarToggleButton getUngroupButton() {
		if (ungroupButton == null) {
			try {
				JToolBarToggleButton button = new JToolBarToggleButton();
				UngroupToolShapeIcon.setMod(button);
				button.setActionCommand(Mode.UNGROUP.getActionCommand());
				ungroupButton = button;
			} catch (Throwable throwable) {
				handleException(throwable);
			}
		}
		return ungroupButton;
	}
	private void setViewMode(String command) {
		System.out.println("ReactionCartoonEditorPanel, setViewMode");
		if(command.equalsIgnoreCase(Mode.GROUPMOLECULE.getActionCommand())) {	// group participants by signature
			currentReactionCartoon = reactionCartoonMolecule;
			getReactionCartoonTool().setReactionCartoon(currentReactionCartoon);
			getGraphPane().setGraphModel(currentReactionCartoon);
			currentReactionCartoon.refreshAll();
			currentReactionCartoon.setSelectedObjects(new Object[] {});
		} else if(command.equalsIgnoreCase(Mode.GROUPRULE.getActionCommand())) {	// group rules with similar participant signatures
			currentReactionCartoon = reactionCartoonRule;
			getReactionCartoonTool().setReactionCartoon(currentReactionCartoon);
			getGraphPane().setGraphModel(currentReactionCartoon);
			currentReactionCartoon.refreshAll();
			currentReactionCartoon.setSelectedObjects(new Object[] {});
		} else if(command.equalsIgnoreCase(Mode.UNGROUP.getActionCommand())) {	// show participants individually
			currentReactionCartoon = reactionCartoonFull;
			getReactionCartoonTool().setReactionCartoon(currentReactionCartoon);
			getGraphPane().setGraphModel(currentReactionCartoon);
			currentReactionCartoon.refreshAll();
			currentReactionCartoon.setSelectedObjects(new Object[] {});
		}
	}
	
	private void setSizeMode(String command) {
		System.out.println("ReactionCartoonEditorPanel, setSizeMode");
		if(command.equalsIgnoreCase(Mode.EQUALSIZE.getActionCommand())) {
			currentReactionCartoon.setSizeMode(ReactionCartoon.SpeciesSizeOptions.normal);
		} else if(command.equalsIgnoreCase(Mode.SIZEBYWEIGHT.getActionCommand())) {
			currentReactionCartoon.setSizeMode(ReactionCartoon.SpeciesSizeOptions.weight);
		} else if(command.equalsIgnoreCase(Mode.SIZEBYLENGTH.getActionCommand())) {
			currentReactionCartoon.setSizeMode(ReactionCartoon.SpeciesSizeOptions.length);
		}
		currentReactionCartoon.refreshAll();
	}

	public static void main(String[] args) {
		try {
			Frame frame = new Frame();
			ReactionCartoonEditorPanel aReactionCartoonEditorPanel;
			aReactionCartoonEditorPanel = new ReactionCartoonEditorPanel();
			frame.add("Center", aReactionCartoonEditorPanel);
			frame.setSize(aReactionCartoonEditorPanel.getSize());
			frame.addWindowListener(new WindowAdapter() {
				@Override
				public void windowClosing(WindowEvent event) {
					System.exit(0);
				};
			});
			frame.setVisible(true);
		} catch (Throwable exception) {
			System.err.println("Exception occurred in main() of java.awt.Panel");
			exception.printStackTrace(System.out);
		}
	}

	public void setDocumentManager(DocumentManager documentManager) {
		getReactionCartoonTool().setDocumentManager(documentManager);
	}

	public void setModel(Model model) {
		reactionCartoonFull.setModel(model);
		reactionCartoonMolecule.setModel(model);
		reactionCartoonRule.setModel(model);
		refreshButtons();
		if(getModel() != null) {
			if(!getModel().getRbmModelContainer().getReactionRuleList().isEmpty()) {
				getGroupMoleculeButton().setSelected(true);	// select by default the grouped by molecule button
				setViewMode("groupmolecule");				// show by default the groupmolecule view
			} else {
				getUngroupButton().setSelected(true);		// select by default the ungrouped by molecule button
				setViewMode("ungroup");						// show by default the ungrouped view
			}
		}
	}
	public void selectedObjectsChanged() {
		refreshButtons();
	}
	// The rule views apply only to a model with rules: otherwise their group is left out
	private void refreshButtons() {
		this.ruleViewShown = null != this.getModel() && !this.getModel().getRbmModelContainer().getReactionRuleList().isEmpty();
		if (null == this.ruleViewGroup) return; // the tool bar isn't made yet
		this.ruleViewGroup.setToolShown(this.getGroupMoleculeButton(), this.ruleViewShown);
		this.ruleViewGroup.setToolShown(this.getUngroupButton(), this.ruleViewShown);
	}

	public void setStructureSuite(StructureSuite structureSuite) {
		reactionCartoonFull.setStructureSuite(structureSuite);
		reactionCartoonMolecule.setStructureSuite(structureSuite);
		reactionCartoonRule.setStructureSuite(structureSuite);
	}
	public void specialLayout(){
		//if(getModel() != null && getModel().getDiagrams() != null && getModel().getDiagrams().length == 1 && getModel().getDiagrams()[0].getNodeList().size() == 0){
			try{
				getReactionCartoonTool().layout(GenericLogicGraphLayouter.LAYOUT_NAME, false);
			}catch(Exception e){
				System.out.println("Error:  "+this.getClass().getName()+" setStructureSuite(...)->reactioncartoontool.layout(...)");
				e.printStackTrace();
			}
		//}
	}
	public final void setFloatingRequested(boolean newValue) {
		boolean oldValue = bFloatingRequested;
		this.bFloatingRequested = newValue;
		floatRequestButton.setVisible(!bFloatingRequested);
		firePropertyChange(PROPERTY_NAME_FLOATING, oldValue, newValue);
	}

}
