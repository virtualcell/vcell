/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.xml.merge.gui;

/**
 * Insert the type's description here.
 * Creation date: (7/27/2000 6:30:41 PM)
 * @author: 
 */
import cbit.vcell.client.laf.VCellColors;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JTree;

import cbit.xml.merge.NodeInfo;
 
public class MyRenderer extends javax.swing.tree.DefaultTreeCellRenderer {
	private javax.swing.ImageIcon fieldAttributeIcon = null;
	private javax.swing.ImageIcon fieldNewAttributeIcon = null;
	private javax.swing.ImageIcon fieldRemovedAttributeIcon = null;
	private javax.swing.ImageIcon fieldChangedAttributeIcon = null;
	private javax.swing.ImageIcon fieldBadAttributeIcon = null;
/**
 * MyRenderer constructor comment.
 */
public MyRenderer() {
	super();
	this.fieldAttributeIcon = new ImageIcon(getClass().getResource("/images/attribute.gif"));
	this.fieldBadAttributeIcon = new ImageIcon(getClass().getResource("/images/badattribute.gif"));
	this.fieldNewAttributeIcon = new ImageIcon(getClass().getResource("/images/attribute_new.gif"));
	this.fieldChangedAttributeIcon = new ImageIcon(getClass().getResource("/images/attribute_changed.gif"));
	this.fieldRemovedAttributeIcon = new ImageIcon(getClass().getResource("/images/attribute_removed.gif"));
}
/**
 * This method modifies the way the nodes are represented upon their status and type.
 * Creation date: (7/27/2000 6:41:57 PM)
 * @return java.awt.Component
 */
public java.awt.Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded, boolean leaf, int row, boolean hasFocus) {
	JLabel component = (JLabel) super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
	//
	if (value instanceof NodeInfo) {
		NodeInfo nodeInfo = (NodeInfo) value;

		//Check the kind of node to decide which icon to use
		if ( nodeInfo.isAttribute()) {
			switch (nodeInfo.getStatus()) {
				case NodeInfo.STATUS_NORMAL:
					component.setIcon(this.fieldAttributeIcon);
					setToolTipText(null);
					break;
				case NodeInfo.STATUS_NEW:
					component.setIcon(this.fieldNewAttributeIcon);
					component.setForeground(VCellColors.getValueForeground());
					setToolTipText("New " + nodeInfo.getName());
					break;
				case NodeInfo.STATUS_REMOVED:
					component.setIcon(this.fieldRemovedAttributeIcon);
					component.setForeground(VCellColors.getErrorForeground());
					setToolTipText("Removed " + nodeInfo.getName());
					break;
				case NodeInfo.STATUS_CHANGED:
					component.setIcon(this.fieldChangedAttributeIcon);
					component.setForeground(VCellColors.getWarningForeground());
					setToolTipText("Altered " + nodeInfo.getName());
					break;
				default:
					component.setIcon(this.fieldBadAttributeIcon);
					setToolTipText(null);
			}
		} else {
			//is an element
			java.awt.Color behind = MyRenderer.colorBehind(tree, sel);
			switch (nodeInfo.getStatus()) {
				case NodeInfo.STATUS_NORMAL:
					component.setIcon(new BadgedFolderIcon(BadgedFolderIcon.Badge.NONE, expanded, behind));
					setToolTipText(null);
					break;
				case NodeInfo.STATUS_NEW:
					component.setIcon(new BadgedFolderIcon(BadgedFolderIcon.Badge.NEW, expanded, behind));
					component.setForeground(VCellColors.getValueForeground());
					setToolTipText("New " + nodeInfo.getName());
					break;
				case NodeInfo.STATUS_REMOVED:
					component.setIcon(new BadgedFolderIcon(BadgedFolderIcon.Badge.REMOVED, expanded, behind));
					component.setForeground(VCellColors.getErrorForeground());
					setToolTipText("Removed " + nodeInfo.getName());
					break;
				case NodeInfo.STATUS_CHANGED:
					component.setIcon(new BadgedFolderIcon(BadgedFolderIcon.Badge.ALTERED, expanded, behind));
					component.setForeground(VCellColors.getWarningForeground());
					setToolTipText("Altered " + nodeInfo.getName());
					break;
				default:
					component.setIcon(new BadgedFolderIcon(BadgedFolderIcon.Badge.MODIFIED_INSIDE, expanded, behind));
					setToolTipText("Something inside " + nodeInfo.getName() + " differs");
			}
		}
	}
		
	return component;
}

// the color a row shows behind its icon: the tree's, or the selection's where a selected row is highlighted
// from edge to edge (FlatLaf's wide selection) rather than only behind its text (Aqua's)
static java.awt.Color colorBehind(JTree tree, boolean selected) {
	if (!selected || !javax.swing.UIManager.getBoolean("Tree.wideSelection")) return tree.getBackground();
	java.awt.Color selection = javax.swing.UIManager.getColor(tree.hasFocus() ? "Tree.selectionBackground" : "Tree.selectionInactiveBackground");
	if (null != selection) return selection;
	return javax.swing.UIManager.getColor("Tree.selectionBackground");
}
}
