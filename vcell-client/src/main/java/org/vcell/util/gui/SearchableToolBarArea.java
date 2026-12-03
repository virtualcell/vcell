package org.vcell.util.gui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;

import org.vcell.util.OperatingSystemInfo;

/**
 * A tool bar's area: its tools (scrolling sideways, should they ever not fit), and at the right a tool bar of its own
 * ending in a search button. The button (or ⌘F / Ctrl+F, once {@linkplain #bindSearchKey bound}) shows a search field
 * in the tools' place; Done (or Escape) closes it, clearing it. Whoever owns the area listens to the field's text.
 */
@SuppressWarnings("serial")
public final class SearchableToolBarArea extends JPanel {
	public static final Dimension BUTTON_SIZE = new Dimension(28, 28); // a tool bar button's, an icon's
	private static final String TOOLS_CARD = "tools", SEARCH_CARD = "search";
	private final JPanel toolsOrSearch = new JPanel(new CardLayout());
	private final JToolBar trailingToolBar = new JToolBar(); // at the right: the owner's tools, then the search's button
	private final JTextField searchField = new JTextField(20);
	private final JButton searchButton = new JButton(VCellIcons.pathwayLookupIcon);
	private final Runnable afterClosing;
	private boolean searchShown = false;

	/**
	 * @param namePrefix the start of each part's name ("Diagram": "DiagramSearchField", "DiagramSearchButton")
	 * @param tools the tools, at the left
	 * @param searched what the search searches, for its tooltip and accessible names ("the diagram")
	 * @param effect what the search does, for its button's tooltip ("marks the shapes that match")
	 * @param afterClosing run once the search closes, to give the focus back to what was searched
	 */
	public SearchableToolBarArea(String namePrefix, JToolBar tools, String searched, String effect, Runnable afterClosing) {
		super(new BorderLayout());
		this.afterClosing = afterClosing;
		this.setName(namePrefix + "ToolBarArea");
		JScrollPane toolsScroll = new JScrollPane(tools, ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		toolsScroll.setName(namePrefix + "ToolBarScroll");
		toolsScroll.setBorder(null);
		toolsScroll.setViewportBorder(null);
		this.toolsOrSearch.setName(namePrefix + "ToolsOrSearch");
		this.toolsOrSearch.add(toolsScroll, TOOLS_CARD);
		this.toolsOrSearch.add(this.createSearchBar(namePrefix, searched), SEARCH_CARD);

		SearchableToolBarArea.setButtonSize(this.searchButton);
		this.searchButton.setName(namePrefix + "SearchButton");
		String key = OperatingSystemInfo.getInstance().isMac() ? "⌘F" : "Ctrl+F";
		this.searchButton.setToolTipText("Search " + searched + " (" + key + "): " + effect);
		this.searchButton.getAccessibleContext().setAccessibleName("Search " + searched);
		this.searchButton.addActionListener(e -> this.showSearch(!this.searchShown));
		this.trailingToolBar.setName(namePrefix + "TrailingToolBar");
		this.trailingToolBar.setFloatable(false);
		this.trailingToolBar.setBorder(null);
		this.addTrailingTool(this.searchButton);

		this.add(this.toolsOrSearch, BorderLayout.CENTER);
		this.add(this.trailingToolBar, BorderLayout.EAST);
	}

	/** Sizes a tool bar button that shows only an icon, as the search's is. */
	public static void setButtonSize(JButton button) {
		button.setPreferredSize(BUTTON_SIZE);
		button.setMinimumSize(BUTTON_SIZE);
		button.setMaximumSize(BUTTON_SIZE);
		button.setMargin(new Insets(2, 2, 2, 2));
	}

	/** Adds a tool to the right-hand tool bar, at its end (after the search's button). */
	public void addTrailingTool(JComponent tool) {
		this.addTrailingTool(tool, this.trailingToolBar.getComponentCount());
	}

	/** Adds a tool to the right-hand tool bar, at an index (0: before everything, the search's button too). */
	public void addTrailingTool(JComponent tool, int index) {
		tool.setFocusable(true);
		this.trailingToolBar.add(tool, index);
		this.trailingToolBar.revalidate();
		this.trailingToolBar.repaint();
	}

	public void removeTrailingTool(JComponent tool) {
		this.trailingToolBar.remove(tool);
		this.trailingToolBar.revalidate();
		this.trailingToolBar.repaint();
	}

	public JButton getSearchButton() {
		return this.searchButton;
	}

	public JTextField getSearchField() {
		return this.searchField;
	}

	public boolean isSearchShown() {
		return this.searchShown;
	}

	/** ⌘F / Ctrl+F, anywhere in {@code owner}, shows the search. */
	public void bindSearchKey(JComponent owner, String actionName) {
		int menuKey = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		owner.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_F, menuKey), actionName);
		owner.getActionMap().put(actionName, new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				SearchableToolBarArea.this.showSearch(true);
			}
		});
	}

	/** The search in the tools' place, focused; or the tools back, the search cleared. */
	public void showSearch(boolean shown) {
		boolean wasShown = this.searchShown;
		this.searchShown = shown;
		((CardLayout) this.toolsOrSearch.getLayout()).show(this.toolsOrSearch, shown ? SEARCH_CARD : TOOLS_CARD);
		this.searchButton.setSelected(shown);
		if (shown) {
			this.searchField.requestFocusInWindow();
			this.searchField.selectAll();
			return;
		}
		this.searchField.setText("");
		if (wasShown) this.afterClosing.run();
	}

	// the search, over the tools: a field, and Done
	private JComponent createSearchBar(String namePrefix, String searched) {
		this.searchField.setName(namePrefix + "SearchField");
		this.searchField.putClientProperty("JTextField.variant", "search");
		this.searchField.getAccessibleContext().setAccessibleName("Search " + searched);
		this.searchField.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeSearch");
		this.searchField.getActionMap().put("closeSearch", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				SearchableToolBarArea.this.showSearch(false);
			}
		});
		JLabel label = new JLabel("Search");
		label.setLabelFor(this.searchField);
		JButton done = new JButton("Done");
		done.setName(namePrefix + "SearchDone");
		done.setToolTipText("Closes the search, and clears it");
		done.addActionListener(e -> this.showSearch(false));
		JPanel bar = new JPanel(new BorderLayout(6, 0));
		bar.setName(namePrefix + "SearchBar");
		bar.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 4));
		bar.add(label, BorderLayout.WEST);
		bar.add(this.searchField, BorderLayout.CENTER);
		bar.add(done, BorderLayout.EAST);
		return bar;
	}

	// every tool reachable with Tab, as the tools of a tool bar are not by default
	@Override
	public void addNotify() {
		super.addNotify();
		for (Component tool : this.trailingToolBar.getComponents()) tool.setFocusable(true);
	}
}
