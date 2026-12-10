package cbit.xml.merge.gui;

import cbit.vcell.client.laf.VCellColors;
import cbit.xml.merge.ChangedNodeInfo;
import cbit.xml.merge.NodeInfo;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.ToolTipManager;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.List;

/**
 * The comparison as two trees side by side: the baseline on the left, the modified model on the right, row for row.
 * An item only one of them has leaves an empty row in the other, so the rows stay level.
 *
 * <p>Both trees show the integrated tree's model and share its selection, so the comparison panel's buttons act on
 * what is selected here too. Expanding or collapsing an item in any of the three trees does the same in the others.
 */
@SuppressWarnings("serial")
final class SideBySideDiffView extends JPanel {

	/** Which model a column shows. */
	enum Side {
		BASELINE, MODIFIED
	}

	private final JTree integratedTree;
	private final JTree baselineTree;
	private final JTree modifiedTree;
	private final JLabel baselineHeader = new JLabel();
	private final JLabel modifiedHeader = new JLabel();
	private final JTextArea baselineValue = SideBySideDiffView.valueArea("BaselineValue");
	private final JTextArea modifiedValue = SideBySideDiffView.valueArea("ModifiedValue");
	private boolean mirroringExpansion = false;

	/** @param integratedTree the integrated view's tree, whose model and selection this view shows */
	SideBySideDiffView(JTree integratedTree){
		super(new BorderLayout());
		this.setName("SideBySideDiffView");
		this.integratedTree = integratedTree;
		this.baselineTree = this.sideTree(Side.BASELINE);
		this.modifiedTree = this.sideTree(Side.MODIFIED);
		JScrollPane baselineScroll = new JScrollPane(this.baselineTree);
		JScrollPane modifiedScroll = new JScrollPane(this.modifiedTree);
		// one vertical position for both, so a row on the left is beside the same row on the right
		modifiedScroll.getVerticalScrollBar().setModel(baselineScroll.getVerticalScrollBar().getModel());
		JSplitPane columns = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
				this.column(this.baselineHeader, baselineScroll, this.baselineValue, "Baseline value"),
				this.column(this.modifiedHeader, modifiedScroll, this.modifiedValue, "Modified value"));
		columns.setName("SideBySideColumns");
		columns.setResizeWeight(0.5);
		columns.setBorder(null);
		columns.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent event){
				// the columns start equal however wide their trees are; dragging the divider then sticks
				if (0 == columns.getWidth()) return;
				columns.setDividerLocation(0.5);
				columns.removeComponentListener(this);
			}
		});
		this.add(columns, BorderLayout.CENTER);

		TreeExpansionListener mirror = new ExpansionMirror();
		for (JTree tree : this.trees()) tree.addTreeExpansionListener(mirror);
		integratedTree.addPropertyChangeListener(JTree.TREE_MODEL_PROPERTY, event -> this.followModel());
		integratedTree.getSelectionModel().addTreeSelectionListener(event -> this.showSelectedValues());
		this.followModel();
	}

	/** Shows what the columns hold, such as "Saved version, Dec 2, 2025, 5:45 PM". */
	void setDescriptions(String baselineDescription, String modifiedDescription){
		this.baselineHeader.setText("Baseline: " + SideBySideDiffView.orNothing(baselineDescription));
		this.modifiedHeader.setText("Modified: " + SideBySideDiffView.orNothing(modifiedDescription));
	}

	/** Brings the columns' expanded items in line with the integrated tree, which kept them while this was hidden. */
	void matchIntegratedExpansion(){
		this.copyExpansion(this.integratedTree, this.baselineTree);
		this.copyExpansion(this.integratedTree, this.modifiedTree);
	}

	/** The tree that should have the focus when this view is shown. */
	JTree focusTree(){
		return this.modifiedTree;
	}

	/** The text of a node in one model: its value there, or empty when that model does not have it. */
	static String valueIn(Side side, Object node){
		if (!(node instanceof NodeInfo nodeInfo)) return "";
		if (SideBySideDiffView.isMissingIn(side, nodeInfo)) return "";
		if (Side.MODIFIED == side && nodeInfo instanceof ChangedNodeInfo changedNode) return SideBySideDiffView.orNothing(changedNode.getModified());
		return SideBySideDiffView.orNothing(nodeInfo.getValue());
	}

	/**
	 * @return whether one model lacks the node: one new, or inside something new, is not in the baseline; one removed,
	 * or inside something removed, is not in the modified model. (The comparison can mark an item inside a removed
	 * element as unchanged when the same value turns up elsewhere.)
	 */
	static boolean isMissingIn(Side side, NodeInfo nodeInfo){
		for (TreeNode node = nodeInfo; node instanceof NodeInfo ancestor; node = node.getParent()) {
			if (SideBySideDiffView.isMarkedMissingIn(side, ancestor)) return true;
		}
		return false;
	}

	private static boolean isMarkedMissingIn(Side side, NodeInfo nodeInfo){
		if (Side.BASELINE == side) return NodeInfo.STATUS_NEW == nodeInfo.getStatus();
		return NodeInfo.STATUS_REMOVED == nodeInfo.getStatus();
	}

	private JTree sideTree(Side side){
		JTree tree = new JTree(this.integratedTree.getModel());
		tree.setName(Side.BASELINE == side ? "BaselineTree" : "ModifiedTree");
		tree.getAccessibleContext().setAccessibleName(Side.BASELINE == side ? "Baseline model" : "Modified model");
		tree.setShowsRootHandles(true);
		tree.setRootVisible(this.integratedTree.isRootVisible());
		tree.setSelectionModel(this.integratedTree.getSelectionModel());
		tree.setCellRenderer(new SideRenderer(side));
		tree.setRowHeight(SideBySideDiffView.rowHeight(tree));
		ToolTipManager.sharedInstance().registerComponent(tree);
		return tree;
	}

	// the same height for every row of both trees, so that rows stay level however each one renders
	private static int rowHeight(JTree tree){
		return Math.max(18, tree.getFontMetrics(tree.getFont()).getHeight() + 4);
	}

	private JPanel column(JLabel header, JScrollPane treeScroll, JTextArea valueArea, String valueName){
		header.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		header.setLabelFor(header == this.baselineHeader ? this.baselineTree : this.modifiedTree);
		valueArea.getAccessibleContext().setAccessibleName(valueName);
		JScrollPane valueScroll = new JScrollPane(valueArea);
		JSplitPane treeAndValue = new JSplitPane(JSplitPane.VERTICAL_SPLIT, treeScroll, valueScroll);
		treeAndValue.setResizeWeight(0.8);
		treeAndValue.setBorder(null);
		JPanel column = new JPanel(new BorderLayout());
		column.add(header, BorderLayout.NORTH);
		column.add(treeAndValue, BorderLayout.CENTER);
		return column;
	}

	private static JTextArea valueArea(String name){
		JTextArea valueArea = new JTextArea(4, 20);
		valueArea.setName(name);
		valueArea.setEditable(false);
		valueArea.setLineWrap(true);
		valueArea.setWrapStyleWord(true);
		return valueArea;
	}

	private void followModel(){
		this.baselineTree.setModel(this.integratedTree.getModel());
		this.modifiedTree.setModel(this.integratedTree.getModel());
		this.matchIntegratedExpansion();
		this.showSelectedValues();
	}

	private void showSelectedValues(){
		TreePath selected = this.integratedTree.getSelectionPath();
		Object node = null == selected ? null : selected.getLastPathComponent();
		this.baselineValue.setText(SideBySideDiffView.valueIn(Side.BASELINE, node));
		this.modifiedValue.setText(SideBySideDiffView.valueIn(Side.MODIFIED, node));
		this.baselineValue.setCaretPosition(0);
		this.modifiedValue.setCaretPosition(0);
		if (null != selected) this.modifiedTree.scrollPathToVisible(selected);
	}

	private List<JTree> trees(){
		return List.of(this.integratedTree, this.baselineTree, this.modifiedTree);
	}

	private void copyExpansion(JTree from, JTree to){
		if (null == from.getModel() || null == from.getModel().getRoot()) return;
		this.mirroringExpansion = true;
		try {
			TreePath rootPath = new TreePath(from.getModel().getRoot());
			for (int row = to.getRowCount() - 1; row >= 0; row--) {
				TreePath path = to.getPathForRow(row);
				if (!from.isExpanded(path)) to.collapsePath(path);
			}
			java.util.Enumeration<TreePath> expanded = from.getExpandedDescendants(rootPath);
			if (null == expanded) return;
			while (expanded.hasMoreElements()) to.expandPath(expanded.nextElement());
		} finally {
			this.mirroringExpansion = false;
		}
	}

	// expanding or collapsing an item in one tree does the same in the other two
	private final class ExpansionMirror implements TreeExpansionListener {
		@Override
		public void treeExpanded(TreeExpansionEvent event){
			if (SideBySideDiffView.this.mirroringExpansion) return;
			SideBySideDiffView.this.mirror(event, true);
		}

		@Override
		public void treeCollapsed(TreeExpansionEvent event){
			if (SideBySideDiffView.this.mirroringExpansion) return;
			SideBySideDiffView.this.mirror(event, false);
		}
	}

	private void mirror(TreeExpansionEvent event, boolean expanded){
		this.mirroringExpansion = true;
		try {
			for (JTree tree : this.trees()) {
				if (tree == event.getSource()) continue;
				if (expanded) tree.expandPath(event.getPath());
				else tree.collapsePath(event.getPath());
			}
		} finally {
			this.mirroringExpansion = false;
		}
	}

	private static String orNothing(String text){
		return null == text ? "" : text;
	}

	/** Draws one model's side of each row: its value, or an empty row where that model does not have the item. */
	private static final class SideRenderer extends MyRenderer {
		private final Side side;

		SideRenderer(Side side){
			this.side = side;
		}

		@Override
		public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
				boolean leaf, int row, boolean hasFocus){
			JLabel label = (JLabel) super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
			if (!(value instanceof NodeInfo nodeInfo)) return label;
			if (SideBySideDiffView.isMissingIn(this.side, nodeInfo)) return this.missing(label, nodeInfo);
			label.setFont(tree.getFont());
			if (nodeInfo.isAttribute() && NodeInfo.STATUS_CHANGED == nodeInfo.getStatus()) {
				label.setText(nodeInfo.getName() + " : " + SideBySideDiffView.valueIn(this.side, nodeInfo));
				if (!selected) label.setForeground(VCellColors.getWarningForeground());
			}
			return label;
		}

		// the first row of something this side lacks says so; the rows inside it stay empty
		private JLabel missing(JLabel label, NodeInfo nodeInfo){
			label.setIcon(null);
			TreeNode parent = nodeInfo.getParent();
			boolean parentMissingToo = parent instanceof NodeInfo parentInfo && SideBySideDiffView.isMissingIn(this.side, parentInfo);
			if (parentMissingToo) {
				label.setText("");
				return label;
			}
			label.setText(Side.BASELINE == this.side ? "(not in the baseline)" : "(not in the modified model)");
			label.setFont(label.getFont().deriveFont(Font.ITALIC));
			label.setForeground(VCellColors.getDimForeground());
			return label;
		}
	}
}
