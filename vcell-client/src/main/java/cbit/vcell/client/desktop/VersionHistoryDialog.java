package cbit.vcell.client.desktop;

import org.vcell.client.logicalwindow.LWChildDialog;
import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.undo.RecoveryVersion;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;
import org.vcell.util.document.VCDocumentInfo;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * A model's Version History: the versions saved to the VCell database (Save New Version keeps them) and the recovery
 * versions VCell kept on this computer by itself, newest first. Either kind can be opened in a window of its own or
 * compared with the model as it is in its window.
 * <p>
 * One of VCell's own windows, owned by the model's window: what it opens, its error messages included, is owned by it
 * in turn and shows in front of it.
 */
public final class VersionHistoryDialog extends LWChildDialog {
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
			.withZone(ZoneId.systemDefault());
	private static final String[] COLUMNS = {"When", "Kind", "Name", "Last change"};

	/**
	 * One row: a saved version or a recovery version.
	 * @param when     when it was saved or kept
	 * @param kind     "Saved version", "Autosaved", ...
	 * @param name     the model's name in it
	 * @param note     the last change it holds, if known
	 * @param recovery the recovery version, or null for a saved one
	 * @param saved    the saved version, or null for a recovery one
	 */
	public record Entry(Instant when, String kind, String name, String note, RecoveryVersion recovery, VCDocumentInfo saved) {

		public static Entry of(RecoveryVersion recovery){
			return new Entry(recovery.savedAt(), recovery.reason().description(), recovery.documentName(), recovery.label(), recovery, null);
		}

		public static Entry of(VCDocumentInfo saved, boolean inThisWindow){
			String kind = inThisWindow ? "Saved version (open here)" : "Saved version";
			return new Entry(saved.getVersion().getDate().toInstant(), kind, saved.getVersion().getName(), null, null, saved);
		}
	}

	private final List<Entry> entries;
	private final JTable table;
	private final JButton openButton = new JButton("Open");
	private final JButton compareButton = new JButton("Compare with Current");

	/**
	 * @param owner     the model's window, as VCell's windows know it
	 * @param modelName the model's name, for the title
	 * @param entries   its versions, any order
	 * @param opener    opens a version in a window of its own
	 * @param comparer  compares a version with the model in its window
	 * @param note      a line under the list (what is missing and why), or null
	 */
	public VersionHistoryDialog(LWContainerHandle owner, String modelName, List<Entry> entries, Consumer<Entry> opener, Consumer<Entry> comparer, String note){
		super(owner, "Version History - " + modelName);
		this.setName("VersionHistoryDialog");
		this.entries = new ArrayList<>(entries);
		this.entries.sort(Comparator.comparing(Entry::when).reversed());
		this.table = new JTable(new EntryTableModel());
		this.table.setName("VersionHistoryTable");
		this.table.getAccessibleContext().setAccessibleName("Versions");
		this.table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		this.table.setFillsViewportHeight(true);
		this.table.getColumnModel().getColumn(0).setPreferredWidth(150);
		this.table.getColumnModel().getColumn(1).setPreferredWidth(170);
		this.table.getColumnModel().getColumn(2).setPreferredWidth(170);
		this.table.getColumnModel().getColumn(3).setPreferredWidth(220);
		// Tab leaves the table for the buttons rather than moving between cells
		this.table.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
		this.table.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
		this.table.getSelectionModel().addListSelectionListener(event -> this.updateButtons());
		this.table.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent event){
				if (2 == event.getClickCount() && null != VersionHistoryDialog.this.selectedEntry()) opener.accept(VersionHistoryDialog.this.selectedEntry());
			}
		});
		this.table.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openVersion");
		this.table.getActionMap().put("openVersion", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event){
				if (null != VersionHistoryDialog.this.selectedEntry()) opener.accept(VersionHistoryDialog.this.selectedEntry());
			}
		});

		this.openButton.setName("VersionHistoryOpenButton");
		this.openButton.setToolTipText("Opens the selected version in a window of its own");
		this.openButton.addActionListener(event -> opener.accept(this.selectedEntry()));
		this.compareButton.setName("VersionHistoryCompareButton");
		this.compareButton.setToolTipText("Shows how the selected version differs from the model in its window");
		this.compareButton.addActionListener(event -> comparer.accept(this.selectedEntry()));
		JButton closeButton = new JButton("Close");
		closeButton.setName("VersionHistoryCloseButton");
		closeButton.addActionListener(event -> this.dispose());

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
		buttons.add(this.openButton);
		buttons.add(this.compareButton);
		buttons.add(closeButton);
		JPanel bottom = new JPanel(new BorderLayout());
		if (null != note) {
			JLabel noteLabel = new JLabel(note);
			noteLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));
			bottom.add(noteLabel, BorderLayout.NORTH);
		}
		bottom.add(buttons, BorderLayout.SOUTH);

		JPanel content = new JPanel(new BorderLayout());
		content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		JLabel listLabel = new JLabel("Saved versions are in the VCell database; the others VCell kept on this computer by itself.");
		listLabel.setLabelFor(this.table);
		listLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
		content.add(listLabel, BorderLayout.NORTH);
		content.add(new JScrollPane(this.table), BorderLayout.CENTER);
		content.add(bottom, BorderLayout.SOUTH);
		this.setContentPane(content);
		HelpContext.setPage(this.getRootPane(), HelpIds.VERSION_HISTORY); // F1
		this.getRootPane().registerKeyboardAction(event -> this.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		if (!this.entries.isEmpty()) this.table.setRowSelectionInterval(0, 0);
		this.updateButtons();
		this.setSize(760, 420);
		this.setLocationRelativeTo(null == owner ? null : owner.getWindow());
	}

	/** @return when a version was saved or kept, as lists and messages show it: "Dec 8, 2026, 12:05 PM" */
	public static String describeWhen(Instant when){
		return WHEN.format(when);
	}

	private Entry selectedEntry(){
		int row = this.table.getSelectedRow();
		return 0 > row ? null : this.entries.get(this.table.convertRowIndexToModel(row));
	}

	private void updateButtons(){
		boolean selected = null != this.selectedEntry();
		this.openButton.setEnabled(selected);
		this.compareButton.setEnabled(selected);
	}

	private final class EntryTableModel extends AbstractTableModel {
		@Override
		public int getRowCount(){
			return VersionHistoryDialog.this.entries.size();
		}

		@Override
		public int getColumnCount(){
			return COLUMNS.length;
		}

		@Override
		public String getColumnName(int column){
			return COLUMNS[column];
		}

		@Override
		public Object getValueAt(int row, int column){
			Entry entry = VersionHistoryDialog.this.entries.get(row);
			return switch (column) {
				case 0 -> WHEN.format(entry.when());
				case 1 -> entry.kind();
				case 2 -> entry.name();
				default -> null == entry.note() ? "" : entry.note();
			};
		}
	}
}
