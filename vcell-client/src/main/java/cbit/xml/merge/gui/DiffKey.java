package cbit.xml.merge.gui;

import cbit.vcell.client.laf.VCellColors;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * The key to the comparison's trees: what each mark and color means, each shown as the trees draw it. The comparison
 * panel's "?" shows it, above a link to the Compare Models help page.
 */
@SuppressWarnings("serial")
final class DiffKey extends JPanel {

	private int row = 0;

	DiffKey(){
		super(new GridBagLayout());
		this.setName("CompareModelsKey");
		this.setOpaque(false);
		this.setBorder(BorderFactory.createEmptyBorder(8, 10, 4, 10));
		JLabel title = new JLabel("How to read the comparison");
		title.setFont(title.getFont().deriveFont(Font.BOLD));
		this.addWide(title);
		this.addRow(DiffKey.folder(BadgedFolderIcon.Badge.NONE), "Compartment", null, "the same in both models");
		this.addRow(DiffKey.folder(BadgedFolderIcon.Badge.MODIFIED_INSIDE), "Model", null, "something inside differs: follow these marks down");
		this.addRow(DiffKey.folder(BadgedFolderIcon.Badge.ALTERED), DiffKey.icon("attribute_changed.gif"), "Name",
				VCellColors.getWarningForeground(), "altered: in both models, with different values");
		this.addRow(DiffKey.folder(BadgedFolderIcon.Badge.NEW), DiffKey.icon("attribute_new.gif"), "Name : s2",
				VCellColors.getValueForeground(), "new: only in the modified model");
		this.addRow(DiffKey.folder(BadgedFolderIcon.Badge.REMOVED), DiffKey.icon("attribute_removed.gif"), "Name : s0",
				VCellColors.getErrorForeground(), "removed: only in the baseline");
		JLabel missing = new JLabel("(not in the baseline)");
		missing.setFont(missing.getFont().deriveFont(Font.ITALIC));
		missing.setForeground(VCellColors.getDimForeground());
		this.addRow(missing, "Side by Side: the item is only in the other model");
		this.addWide(new JLabel("Folders are marked like their items. Select an item to see its value in each model."));
	}

	private void addRow(Icon icon, String sampleText, Color sampleColor, String meaning){
		JLabel sample = new JLabel(sampleText, icon, JLabel.LEADING);
		if (null != sampleColor) sample.setForeground(sampleColor);
		this.addRow(sample, meaning);
	}

	// a folder's mark beside an item's, both meaning the same
	private void addRow(Icon folderIcon, Icon itemIcon, String sampleText, Color sampleColor, String meaning){
		JPanel sample = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
		sample.setOpaque(false);
		sample.add(new JLabel(folderIcon));
		sample.add(Box.createHorizontalStrut(4));
		JLabel item = new JLabel(sampleText, itemIcon, JLabel.LEADING);
		item.setForeground(sampleColor);
		sample.add(item);
		this.addRow(sample, meaning);
	}

	private void addRow(JComponent sample, String meaning){
		GridBagConstraints sampleConstraints = new GridBagConstraints();
		sampleConstraints.gridx = 0;
		sampleConstraints.gridy = this.row;
		sampleConstraints.anchor = GridBagConstraints.LINE_START;
		sampleConstraints.insets = new Insets(2, 0, 2, 12);
		this.add(sample, sampleConstraints);
		GridBagConstraints meaningConstraints = (GridBagConstraints) sampleConstraints.clone();
		meaningConstraints.gridx = 1;
		meaningConstraints.insets = new Insets(2, 0, 2, 0);
		this.add(new JLabel(meaning), meaningConstraints);
		this.row++;
	}

	private void addWide(JLabel label){
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = this.row;
		constraints.gridwidth = 2;
		constraints.anchor = GridBagConstraints.LINE_START;
		constraints.insets = new Insets(2, 0, 6, 0);
		this.add(label, constraints);
		this.row++;
	}

	private static Icon folder(BadgedFolderIcon.Badge badge){
		return new BadgedFolderIcon(badge, false, null);
	}

	private static ImageIcon icon(String fileName){
		return new ImageIcon(DiffKey.class.getResource("/images/" + fileName));
	}
}
