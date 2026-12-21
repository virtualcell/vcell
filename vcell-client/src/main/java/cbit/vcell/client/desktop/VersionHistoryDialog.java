package cbit.vcell.client.desktop;

import org.vcell.client.logicalwindow.LWChildDialog;
import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.undo.RecoveryVersion;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;
import org.vcell.util.document.VCDocumentInfo;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A model's Version History: the versions saved to the VCell database, named and record versions, and the recovery
 * versions VCell kept on this computer by itself, newest first. Saved versions are in key order, the order they were
 * saved in; the newest is marked Latest. Any version can be opened in a window of its own or compared with the model
 * in its window; the owner can rename a saved version, remove its name, or delete it (docs/undo-redo-design.md §12.2 F).
 * <p>
 * One of VCell's own windows, owned by the model's window: what it opens, its error messages included, is owned by it
 * in turn and shows in front of it.
 */
public final class VersionHistoryDialog extends LWChildDialog {
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
			.withZone(ZoneId.systemDefault());
	private static final String[] COLUMNS = {"When", "Kind", "Version name", "Model", "Last change"};

	/**
	 * One row: a saved version or a recovery version.
	 * @param when         when it was saved or kept
	 * @param kind         for a recovery version, why it was kept ("Autosaved", ...); for a saved one, "Saved version"
	 * @param name         the model's name in it
	 * @param note         the last change it holds, if known
	 * @param recovery     the recovery version, or null for a saved one
	 * @param saved        the saved version, or null for a recovery one
	 * @param inThisWindow whether it is the version open in the model's window
	 */
	public record Entry(Instant when, String kind, String name, String note, RecoveryVersion recovery, VCDocumentInfo saved,
						boolean inThisWindow) {

		public static Entry of(RecoveryVersion recovery){
			return new Entry(recovery.savedAt(), recovery.reason().description(), recovery.documentName(), recovery.label(), recovery, null, false);
		}

		public static Entry of(VCDocumentInfo saved, boolean inThisWindow){
			return new Entry(saved.getVersion().getDate().toInstant(), "Saved version", saved.getVersion().getName(), null, null, saved, inThisWindow);
		}

		/** The saved version's name, or null: a record version, or a recovery version. */
		public String versionName(){
			return null == this.saved ? null : this.saved.getGivenName();
		}

		/** The same row, for the saved version as it now is (renamed, say). */
		public Entry withSaved(VCDocumentInfo changed){
			return new Entry(this.when, this.kind, changed.getVersion().getName(), this.note, null, changed, this.inThisWindow);
		}

		BigDecimal key(){
			return new BigDecimal(this.saved.getVersion().getVersionKey().toString());
		}
	}

	/** What the Show drop-down keeps. */
	public enum Show {
		ALL("All versions"), NAMED("Named versions"), RECORD("Record versions"), RECOVERY("Kept on this computer");

		private final String label;

		Show(String label){
			this.label = label;
		}

		@Override
		public String toString(){
			return this.label;
		}

		public boolean keeps(Entry entry){
			return switch (this) {
				case ALL -> true;
				case NAMED -> null != entry.saved() && null != entry.versionName();
				case RECORD -> null != entry.saved() && null == entry.versionName();
				case RECOVERY -> null != entry.recovery();
			};
		}
	}

	/** What the owner can do to a saved version; each runs in the background and reports back on the Swing thread. */
	public interface SavedVersionActions {
		/** Whether this user may rename or delete it: their own, neither archived nor published. */
		boolean canChange(VCDocumentInfo saved);

		/** Names or renames it (name), or removes its name (null); then done gets the version as it now is. */
		void rename(VCDocumentInfo saved, String name, Consumer<VCDocumentInfo> done);

		/** Deletes it; then done runs. */
		void delete(VCDocumentInfo saved, Runnable done);
	}

	private final List<Entry> entries;
	private final BigDecimal latestKey;
	private final SavedVersionActions actions;
	private final EntryTableModel tableModel = new EntryTableModel();
	private final JTable table;
	private final TableRowSorter<EntryTableModel> sorter; // made once the entries are there: it counts the rows
	private final JComboBox<Show> showBox = new JComboBox<>(Show.values());
	private final JTextField findField = new JTextField(16);
	private final JButton openButton = new JButton("Open");
	private final JButton compareButton = new JButton("Compare with Current");
	private final JButton renameButton = new JButton("Rename…");
	private final JButton removeNameButton = new JButton("Remove Name…");
	private final JButton deleteButton = new JButton("Delete…");

	/**
	 * @param owner     the model's window, as VCell's windows know it
	 * @param modelName the model's name, for the title
	 * @param entries   its versions, any order
	 * @param opener    opens a version in a window of its own
	 * @param comparer  compares a version with the model in its window
	 * @param actions   renames and deletes saved versions
	 * @param note      a line under the list (what is missing and why), or null
	 */
	public VersionHistoryDialog(LWContainerHandle owner, String modelName, List<Entry> entries, Consumer<Entry> opener,
								Consumer<Entry> comparer, SavedVersionActions actions, String note){
		super(owner, "Version History - " + modelName);
		this.setName("VersionHistoryDialog");
		this.entries = VersionHistoryDialog.newestFirst(entries);
		this.latestKey = this.entries.stream().filter(entry -> null != entry.saved()).map(Entry::key).max(Comparator.naturalOrder()).orElse(null);
		this.actions = actions;
		this.sorter = new TableRowSorter<>(this.tableModel);
		this.table = new JTable(this.tableModel);
		this.table.setName("VersionHistoryTable");
		this.table.getAccessibleContext().setAccessibleName("Versions");
		this.table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		this.table.setFillsViewportHeight(true);
		this.table.setRowSorter(this.sorter);
		for (int column = 0; column < COLUMNS.length; column++) this.sorter.setSortable(column, false); // the order is the history's
		int[] widths = {140, 190, 160, 140, 200};
		for (int column = 0; column < widths.length; column++) this.table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
		// Tab leaves the table for the buttons rather than moving between cells
		this.table.setFocusTraversalKeys(java.awt.KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
		this.table.setFocusTraversalKeys(java.awt.KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
		this.table.getSelectionModel().addListSelectionListener(event -> this.updateButtons());
		this.table.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent event){
				if (2 == event.getClickCount() && null != VersionHistoryDialog.this.selectedEntry()) opener.accept(VersionHistoryDialog.this.selectedEntry());
			}
		});
		this.table.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openVersion");
		this.table.getActionMap().put("openVersion", new javax.swing.AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent event){
				if (null != VersionHistoryDialog.this.selectedEntry()) opener.accept(VersionHistoryDialog.this.selectedEntry());
			}
		});

		this.showBox.setName("VersionHistoryShow");
		this.showBox.addActionListener(event -> this.applyFilter());
		this.findField.setName("VersionHistoryFind");
		this.findField.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event){ VersionHistoryDialog.this.applyFilter(); }
			@Override public void removeUpdate(DocumentEvent event){ VersionHistoryDialog.this.applyFilter(); }
			@Override public void changedUpdate(DocumentEvent event){ VersionHistoryDialog.this.applyFilter(); }
		});
		JLabel showLabel = new JLabel("Show:");
		showLabel.setLabelFor(this.showBox);
		JLabel findLabel = new JLabel("Find:");
		findLabel.setLabelFor(this.findField);
		JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
		filters.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
		filters.add(showLabel);
		filters.add(this.showBox);
		filters.add(findLabel);
		filters.add(this.findField);

		this.openButton.setName("VersionHistoryOpenButton");
		this.openButton.setToolTipText("Opens the selected version in a window of its own");
		this.openButton.addActionListener(event -> opener.accept(this.selectedEntry()));
		this.compareButton.setName("VersionHistoryCompareButton");
		this.compareButton.setToolTipText("Shows how the selected version differs from the model in its window");
		this.compareButton.addActionListener(event -> comparer.accept(this.selectedEntry()));
		this.renameButton.setName("VersionHistoryRenameButton");
		this.renameButton.setToolTipText("Names the selected saved version, or changes its name");
		this.renameButton.addActionListener(event -> this.renameSelected());
		this.removeNameButton.setName("VersionHistoryRemoveNameButton");
		this.removeNameButton.setToolTipText("Makes the selected version a record version, which VCell may clean up as it ages");
		this.removeNameButton.addActionListener(event -> this.removeSelectedName());
		this.deleteButton.setName("VersionHistoryDeleteButton");
		this.deleteButton.setToolTipText("Deletes the selected saved version from the VCell database");
		this.deleteButton.addActionListener(event -> this.deleteSelected());
		JButton closeButton = new JButton("Close");
		closeButton.setName("VersionHistoryCloseButton");
		closeButton.addActionListener(event -> this.dispose());

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
		buttons.add(this.openButton);
		buttons.add(this.compareButton);
		buttons.add(this.renameButton);
		buttons.add(this.removeNameButton);
		buttons.add(this.deleteButton);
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
		content.add(filters, BorderLayout.NORTH);
		content.add(new JScrollPane(this.table), BorderLayout.CENTER);
		content.add(bottom, BorderLayout.SOUTH);
		this.setContentPane(content);
		HelpContext.setPage(this.getRootPane(), HelpIds.VERSION_HISTORY); // F1
		this.getRootPane().registerKeyboardAction(event -> this.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
		if (!this.entries.isEmpty()) this.table.setRowSelectionInterval(0, 0);
		this.updateButtons();
		this.setSize(900, 440);
		this.setLocationRelativeTo(null == owner ? null : owner.getWindow());
	}

	/**
	 * The history's order: newest first, saved versions by key (the order they were saved in, whatever their clocks
	 * said), recovery versions by when they were kept, the two merged by time.
	 */
	public static List<Entry> newestFirst(List<Entry> entries){
		List<Entry> saved = new ArrayList<>(entries.stream().filter(entry -> null != entry.saved()).toList());
		saved.sort(Comparator.comparing(Entry::key).reversed());
		List<Entry> recovery = new ArrayList<>(entries.stream().filter(entry -> null == entry.saved()).toList());
		recovery.sort(Comparator.comparing(Entry::when).reversed());
		List<Entry> merged = new ArrayList<>(entries.size());
		int savedIndex = 0;
		int recoveryIndex = 0;
		while (savedIndex < saved.size() || recoveryIndex < recovery.size()) {
			boolean takeSaved = recoveryIndex == recovery.size()
					|| (savedIndex < saved.size() && !saved.get(savedIndex).when().isBefore(recovery.get(recoveryIndex).when()));
			merged.add(takeSaved ? saved.get(savedIndex++) : recovery.get(recoveryIndex++));
		}
		return merged;
	}

	/** The Kind column: why a recovery version was kept, or a saved version's kind and marks. */
	public static String kindOf(Entry entry, boolean latest){
		if (null == entry.saved()) return entry.kind();
		StringBuilder kind = new StringBuilder(null == entry.versionName() ? "Record version" : "Named version");
		if (latest) kind.append(" · Latest");
		if (entry.inThisWindow()) kind.append(" · open here");
		return kind.toString();
	}

	private boolean isLatest(Entry entry){
		return null != entry.saved() && null != this.latestKey && 0 == entry.key().compareTo(this.latestKey);
	}

	private void applyFilter(){
		Show show = (Show) this.showBox.getSelectedItem();
		String find = this.findField.getText().trim().toLowerCase(Locale.ROOT);
		this.sorter.setRowFilter(new RowFilter<>() {
			@Override
			public boolean include(Entry<? extends EntryTableModel, ? extends Integer> row){
				VersionHistoryDialog.Entry entry = VersionHistoryDialog.this.entries.get(row.getIdentifier());
				if (null != show && !show.keeps(entry)) return false;
				if (find.isEmpty()) return true;
				for (int column = 0; column < COLUMNS.length; column++) {
					if (row.getStringValue(column).toLowerCase(Locale.ROOT).contains(find)) return true;
				}
				return false;
			}
		});
		if (0 < this.table.getRowCount() && 0 > this.table.getSelectedRow()) this.table.setRowSelectionInterval(0, 0);
		this.updateButtons();
	}

	private Entry selectedEntry(){
		int row = this.table.getSelectedRow();
		return 0 > row ? null : this.entries.get(this.table.convertRowIndexToModel(row));
	}

	private void updateButtons(){
		Entry selected = this.selectedEntry();
		this.openButton.setEnabled(null != selected);
		this.compareButton.setEnabled(null != selected);
		boolean changeable = null != selected && null != selected.saved() && this.actions.canChange(selected.saved());
		this.renameButton.setEnabled(changeable);
		this.removeNameButton.setEnabled(changeable && null != selected.versionName());
		this.deleteButton.setEnabled(changeable && !selected.inThisWindow()); // never the version the window is editing
	}

	private void renameSelected(){
		Entry selected = this.selectedEntry();
		if (null == selected || null == selected.saved()) return;
		String current = selected.versionName();
		String suggestion = null != current ? current
				: org.vcell.client.versions.VersionNames.forNewVersion(java.time.LocalDateTime.ofInstant(selected.when(), ZoneId.systemDefault()));
		VersionNameDialog.Answer answer;
		try {
			answer = VersionNameDialog.ask(this, new VersionNameDialog.Question("Rename Version",
					"Names the version saved " + WHEN.format(selected.when()) + ". A named version is kept until you delete it.",
					"Version name:", suggestion, "Rename", true, null, HelpIds.VERSION_HISTORY));
		} catch (Exception notAsked) {
			throw new IllegalStateException(notAsked); // asked on the Swing thread: nothing to wait for
		}
		if (VersionNameDialog.Choice.PRIMARY != answer.choice() || null == answer.name() || answer.name().equals(current)) return;
		this.actions.rename(selected.saved(), answer.name(), changed -> this.replace(selected, changed));
	}

	private void removeSelectedName(){
		Entry selected = this.selectedEntry();
		if (null == selected || null == selected.versionName()) return;
		boolean confirmed = VersionHistoryDialog.confirm(this, "Remove Name",
				"Remove the name \"" + selected.versionName() + "\"? The version becomes a record version, which VCell may clean up as it ages.",
				"Remove Name");
		if (!confirmed) return;
		this.actions.rename(selected.saved(), null, changed -> this.replace(selected, changed));
	}

	private void deleteSelected(){
		Entry selected = this.selectedEntry();
		if (null == selected || null == selected.saved()) return;
		String which = null == selected.versionName() ? "the version saved " + WHEN.format(selected.when())
				: "\"" + selected.versionName() + "\", saved " + WHEN.format(selected.when());
		String latest = this.isLatest(selected) ? " It is Latest: the version saved before it becomes Latest." : "";
		boolean confirmed = VersionHistoryDialog.confirm(this, "Delete Version",
				"Delete " + which + " from the VCell database? Its simulation results that no other version shares are deleted with it."
						+ latest + " This can't be undone.", "Delete");
		if (!confirmed) return;
		this.actions.delete(selected.saved(), () -> {
			this.entries.remove(selected);
			this.tableModel.fireTableDataChanged();
			if (0 < this.table.getRowCount()) this.table.setRowSelectionInterval(0, 0);
			this.updateButtons();
		});
	}

	private void replace(Entry before, VCDocumentInfo changed){
		int index = this.entries.indexOf(before);
		if (0 > index) return;
		this.entries.set(index, before.withSaved(changed));
		this.tableModel.fireTableRowsUpdated(index, index);
		int viewRow = this.table.convertRowIndexToView(index);
		if (0 <= viewRow) this.table.setRowSelectionInterval(viewRow, viewRow);
		this.updateButtons();
	}

	// a question with the action's own name on its button, and Cancel, the default; one of VCell's own windows
	private static boolean confirm(java.awt.Component parent, String title, String message, String action){
		String[] options = {action, "Cancel"};
		String choice = org.vcell.util.gui.DialogUtils.showWarningDialog(parent, title, message, options, "Cancel");
		return action.equals(choice); // the action's name, never null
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
				case 1 -> VersionHistoryDialog.kindOf(entry, VersionHistoryDialog.this.isLatest(entry));
				case 2 -> null == entry.versionName() ? "" : entry.versionName();
				case 3 -> null == entry.name() ? "" : entry.name();
				default -> null == entry.note() ? "" : entry.note();
			};
		}
	}
}
