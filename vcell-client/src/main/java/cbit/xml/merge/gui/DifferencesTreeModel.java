package cbit.xml.merge.gui;

import cbit.xml.merge.NodeInfo;

import javax.swing.event.EventListenerList;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A comparison's tree as the views show it: all of it, or, with only differences on, just what differs and the items
 * needed to place it. The comparison panel changes the tree it wraps (Associate, Keep New, ...); this follows.
 *
 * <p>With only differences on, an item shows when it differs, holds something that differs, or is inside something
 * only one model has (all of a new or removed element shows), and the Name of an element that shows stays beside it,
 * so a changed LocalizedCompound still says which species it is.
 */
final class DifferencesTreeModel implements TreeModel {

	static final String NAME_ATTRIBUTE = "Name";

	private final DefaultTreeModel diffModel;
	private final EventListenerList listeners = new EventListenerList();
	private final Map<TreeNode, List<TreeNode>> shownChildren = new HashMap<>();
	private final Map<TreeNode, Boolean> differing = new HashMap<>();
	private boolean onlyDifferences = false;

	DifferencesTreeModel(DefaultTreeModel diffModel){
		this.diffModel = diffModel;
		diffModel.addTreeModelListener(new Forwarder());
	}

	/** The comparison's whole tree, which the panel changes. */
	DefaultTreeModel diffModel(){
		return this.diffModel;
	}

	boolean isOnlyDifferences(){
		return this.onlyDifferences;
	}

	/** Shows only what differs (and what places it), or everything. */
	void setOnlyDifferences(boolean onlyDifferences){
		if (onlyDifferences == this.onlyDifferences) return;
		this.onlyDifferences = onlyDifferences;
		this.forget();
		this.fireStructureChanged(null == this.getRoot() ? null : new TreePath(this.getRoot()));
	}

	@Override
	public Object getRoot(){
		return this.diffModel.getRoot();
	}

	@Override
	public Object getChild(Object parent, int index){
		return this.childrenShown((TreeNode) parent).get(index);
	}

	@Override
	public int getChildCount(Object parent){
		return this.childrenShown((TreeNode) parent).size();
	}

	@Override
	public boolean isLeaf(Object node){
		return this.diffModel.isLeaf(node);
	}

	@Override
	public void valueForPathChanged(TreePath path, Object newValue){
		this.diffModel.valueForPathChanged(path, newValue);
	}

	@Override
	public int getIndexOfChild(Object parent, Object child){
		if (null == parent || null == child) return -1;
		return this.childrenShown((TreeNode) parent).indexOf(child);
	}

	@Override
	public void addTreeModelListener(TreeModelListener listener){
		this.listeners.add(TreeModelListener.class, listener);
	}

	@Override
	public void removeTreeModelListener(TreeModelListener listener){
		this.listeners.remove(TreeModelListener.class, listener);
	}

	/** @return whether the item would show with only differences on */
	boolean isShown(TreeNode node){
		if (!this.onlyDifferences || null == node.getParent()) return true;
		if (this.differs(node)) return true;
		if (DifferencesTreeModel.isWhollyInOneModel(node.getParent())) return true;
		return DifferencesTreeModel.isName(node) && this.differs(node.getParent());
	}

	private List<TreeNode> childrenShown(TreeNode parent){
		return this.shownChildren.computeIfAbsent(parent, this::listChildrenShown);
	}

	private List<TreeNode> listChildrenShown(TreeNode parent){
		List<TreeNode> children = new ArrayList<>(parent.getChildCount());
		for (int index = 0; index < parent.getChildCount(); index++) {
			TreeNode child = parent.getChildAt(index);
			if (this.isShown(child)) children.add(child);
		}
		return children;
	}

	// whether the item, or anything inside it, is new, removed or altered
	private boolean differs(TreeNode node){
		Boolean known = this.differing.get(node);
		if (null != known) return known;
		boolean differs = node instanceof NodeInfo nodeInfo && NodeInfo.STATUS_NORMAL != nodeInfo.getStatus();
		for (int index = 0; !differs && index < node.getChildCount(); index++) {
			differs = this.differs(node.getChildAt(index));
		}
		this.differing.put(node, differs);
		return differs;
	}

	private static boolean isWhollyInOneModel(TreeNode node){
		if (!(node instanceof NodeInfo nodeInfo)) return false;
		return NodeInfo.STATUS_NEW == nodeInfo.getStatus() || NodeInfo.STATUS_REMOVED == nodeInfo.getStatus();
	}

	private static boolean isName(TreeNode node){
		return node instanceof NodeInfo nodeInfo && nodeInfo.isAttribute() && NAME_ATTRIBUTE.equals(nodeInfo.getName());
	}

	private void forget(){
		this.shownChildren.clear();
		this.differing.clear();
	}

	private void fireStructureChanged(TreePath path){
		TreeModelEvent event = new TreeModelEvent(this, path);
		for (TreeModelListener listener : this.listeners.getListeners(TreeModelListener.class)) {
			listener.treeStructureChanged(event);
		}
	}

	private void fireNodesChanged(TreeModelEvent original){
		TreeModelEvent event = new TreeModelEvent(this, original.getTreePath(), original.getChildIndices(), original.getChildren());
		for (TreeModelListener listener : this.listeners.getListeners(TreeModelListener.class)) {
			listener.treeNodesChanged(event);
		}
	}

	// the wrapped tree changed: what shows may have too, so the views rebuild below the change; showing everything,
	// a change that moved nothing passes on as it is
	private final class Forwarder implements TreeModelListener {
		@Override
		public void treeNodesChanged(TreeModelEvent event){
			DifferencesTreeModel.this.forget();
			if (DifferencesTreeModel.this.onlyDifferences) DifferencesTreeModel.this.fireStructureChanged(this.rebuiltFrom(event));
			else DifferencesTreeModel.this.fireNodesChanged(event);
		}

		@Override
		public void treeNodesInserted(TreeModelEvent event){
			DifferencesTreeModel.this.forget();
			DifferencesTreeModel.this.fireStructureChanged(event.getTreePath());
		}

		@Override
		public void treeNodesRemoved(TreeModelEvent event){
			DifferencesTreeModel.this.forget();
			DifferencesTreeModel.this.fireStructureChanged(event.getTreePath());
		}

		@Override
		public void treeStructureChanged(TreeModelEvent event){
			DifferencesTreeModel.this.forget();
			DifferencesTreeModel.this.fireStructureChanged(event.getTreePath());
		}

		// a changed item can appear or vanish, and take its ancestors with it: rebuild from the root
		private TreePath rebuiltFrom(TreeModelEvent event){
			Object root = DifferencesTreeModel.this.getRoot();
			return null == root ? event.getTreePath() : new TreePath(root);
		}
	}
}
