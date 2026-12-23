package cbit.vcell.client.desktop;

import org.vcell.client.logicalwindow.LWChildDialog;
import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.undo.RecoveryVersion;
import org.vcell.client.versions.VersionKind;
import org.vcell.documentation.HelpButton;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.gui.DialogUtils;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A model's Version History: the versions saved to the VCell database, Official and Backup versions, and the recovery
 * versions VCell kept on this computer by itself, newest first. Saved versions are in key order, the order they were
 * saved in; the newest is marked Latest. Any version can be opened in a window of its own or compared with the model
 * in its window; the owner can name or rename a saved version, or delete it (docs/undo-redo-design.md §12.2 F). The
 * model's window {@linkplain #showVersions shows it the versions} again whenever they change.
 * <p>
 * One of VCell's own windows, owned by the model's window: what it opens, its error messages included, is owned by it
 * in turn and shows in front of it.
 * <p>
 * Every row is the same model's, so no column names it: a Save keeps the model's name and version branch, Save As
 * starts a new model with a history of its own, and recovery versions are kept by branch too.
 */
public final class VersionHistoryDialog extends LWChildDialog {
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
			.withZone(ZoneId.systemDefault());
	private static final String[] COLUMNS = {"Tags", "When", "Version Kind", "Version Name", "Last Change"};
	private static final int TAGS_COLUMN = 0;

	/**
	 * One row: a saved version or a recovery version.
	 * @param when         when it was saved or kept
	 * @param kind         for a recovery version, why it was kept ("Autosaved", ...); for a saved one, "Saved version"
	 * @param note         the last change it holds, if known
	 * @param recovery     the recovery version, or null for a saved one
	 * @param saved        the saved version, or null for a recovery one
	 * @param inThisWindow whether it is the version open in the model's window
	 */
	public record Entry(Instant when, String kind, String note, RecoveryVersion recovery, VCDocumentInfo saved, boolean inThisWindow) {

		public static Entry of(RecoveryVersion recovery){
			return new Entry(recovery.savedAt(), recovery.reason().description(), recovery.label(), recovery, null, false);
		}

		public static Entry of(VCDocumentInfo saved, boolean inThisWindow){
			return new Entry(saved.getVersion().getDate().toInstant(), "Saved version", null, null, saved, inThisWindow);
		}

		/** The saved version's name, or null: a Backup version, one saved before versions could have names, or a recovery version. */
		public String versionName(){
			return null == this.saved ? null : this.saved.getGivenName();
		}

		/** Whether both are the same version, though one of them may have been renamed since. */
		public boolean isSameVersion(Entry other){
			if (null == other || (null == this.saved) != (null == other.saved)) return false;
			return null == this.saved ? Objects.equals(this.recovery, other.recovery) : this.key().equals(other.key());
		}

		BigDecimal key(){
			return new BigDecimal(this.saved.getVersion().getVersionKey().toString());
		}
	}

	/** What the Tags column marks a version with. */
	public enum Tag {
		CURRENT("★", "Current", "The current version: the one open in this model's window"),
		LATEST("L", "Latest", "The latest version: the newest one saved to the VCell database");

		private final String symbol;
		private final String label;
		private final String meaning;

		Tag(String symbol, String label, String meaning){
			this.symbol = symbol;
			this.label = label;
			this.meaning = meaning;
		}

		public String symbol(){
			return this.symbol;
		}

		public String label(){
			return this.label;
		}

		public String meaning(){
			return this.meaning;
		}
	}

	/** The kinds of version, each with a box under Filters. */
	public enum Kind {
		OFFICIAL("Official"), BACKUP("Backup"), RECOVERY("Kept on this computer");

		private final String label;

		Kind(String label){
			this.label = label;
		}

		public String label(){
			return this.label;
		}

		public static Kind of(Entry entry){
			if (null == entry.saved()) return Kind.RECOVERY;
			return VersionKind.isOfficial(entry.saved()) ? Kind.OFFICIAL : Kind.BACKUP;
		}
	}

	/** What the owner can do to a saved version; each runs in the background, and the list then follows the database. */
	public interface SavedVersionActions {
		/** Whether this user may rename or delete it: their own, neither archived nor published. */
		boolean canChange(VCDocumentInfo saved);

		/** Names or renames it. */
		void rename(VCDocumentInfo saved, String name);

		/** Deletes it; then finished runs on the Swing thread, whether or not it could be deleted. */
		void delete(VCDocumentInfo saved, Runnable finished);
	}

	private List<Entry> entries;
	private Entry deleting = null; // being deleted now, so it can't be asked for twice
	private final SavedVersionActions actions;
	private final EntryTableModel tableModel = new EntryTableModel();
	private final JTable table;
	private final TableRowSorter<EntryTableModel> sorter; // made once the entries are there: it counts the rows
	private final WelcomePanel.SearchField searchField = new WelcomePanel.SearchField("Search versions");
	private final JToggleButton filtersButton = new JToggleButton(); // shows the filters, under the search
	private final JPanel filters = new JPanel(new BorderLayout(8, 0));
	private final Map<Kind, JCheckBox> kindBoxes = new EnumMap<>(Kind.class);
	private final JButton openButton = new JButton("Open");
	private final JButton compareButton = new JButton("Compare with Current");
	private final JButton renameButton = new JButton();
	private final JButton deleteButton = new JButton("Delete…");
	private final JLabel noteLabel = new JLabel();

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
		super(owner, VersionHistoryDialog.titleFor(modelName));
		this.setName("VersionHistoryDialog");
		this.entries = VersionHistoryDialog.newestFirst(entries);
		this.actions = actions;
		this.sorter = new TableRowSorter<>(this.tableModel);
		this.table = new JTable(this.tableModel);
		this.table.setName("VersionHistoryTable");
		this.table.getAccessibleContext().setAccessibleName("Versions");
		this.table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		this.table.setFillsViewportHeight(true);
		this.table.setRowSorter(this.sorter);
		for (int column = 0; column < COLUMNS.length; column++) this.sorter.setSortable(column, false); // the order is the history's
		this.table.setTableHeader(new HeaderWithTagsKey(this.table.getColumnModel()));
		this.table.getColumnModel().getColumn(TAGS_COLUMN).setCellRenderer(new TagsRenderer());
		((JComponent) this.table.getDefaultRenderer(Object.class)).putClientProperty("html.disable", Boolean.TRUE); // a name is shown as typed
		int[] widths = {70, 150, 170, 240, 210};
		for (int column = 0; column < widths.length; column++) this.table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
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
		this.renameButton.setName("VersionHistoryRenameButton");
		VersionHistoryDialog.fitEitherText(this.renameButton);
		this.renameButton.addActionListener(event -> this.renameSelected());
		this.deleteButton.setName("VersionHistoryDeleteButton");
		this.deleteButton.addActionListener(event -> this.deleteSelected());
		JButton closeButton = new JButton("Close");
		closeButton.setName("VersionHistoryCloseButton");
		closeButton.addActionListener(event -> this.dispose());

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
		buttons.add(this.openButton);
		buttons.add(this.compareButton);
		buttons.add(this.renameButton);
		buttons.add(this.deleteButton);
		buttons.add(closeButton);
		JPanel bottom = new JPanel(new BorderLayout());
		this.noteLabel.setName("VersionHistoryNote");
		this.noteLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));
		this.showNote(note);
		bottom.add(this.noteLabel, BorderLayout.NORTH);
		bottom.add(buttons, BorderLayout.SOUTH);

		JPanel content = new JPanel(new BorderLayout());
		content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		content.add(this.createTop(), BorderLayout.NORTH);
		content.add(new JScrollPane(this.table), BorderLayout.CENTER);
		content.add(bottom, BorderLayout.SOUTH);
		this.setContentPane(content);
		HelpContext.setPage(this.getRootPane(), HelpIds.VERSION_HISTORY); // F1
		this.getRootPane().registerKeyboardAction(event -> this.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		if (!this.entries.isEmpty()) this.table.setRowSelectionInterval(0, 0);
		this.updateButtons();
		this.setSize(900, 440);
		this.setLocationRelativeTo(null == owner ? null : owner.getWindow());
	}

	private static String titleFor(String modelName){
		return "Version History - " + modelName;
	}

	/**
	 * Shows the versions as they now are: one saved, renamed or deleted since, wherever that was done. The selected
	 * version stays selected; with it gone, the one that takes its place is.
	 */
	public void showVersions(String modelName, List<Entry> entries, String note){
		Entry selected = this.selectedEntry();
		int selectedRow = this.table.getSelectedRow();
		this.setTitle(VersionHistoryDialog.titleFor(modelName));
		this.showNote(note);
		this.entries = VersionHistoryDialog.newestFirst(entries);
		this.tableModel.fireTableDataChanged();
		int row = this.viewRowOf(selected);
		if (0 > row) row = Math.min(Math.max(0, selectedRow), this.table.getRowCount() - 1);
		if (0 <= row) {
			this.table.setRowSelectionInterval(row, row);
			this.table.scrollRectToVisible(this.table.getCellRect(row, 0, true));
		}
		this.updateButtons();
	}

	private void showNote(String note){
		this.noteLabel.setText(note);
		this.noteLabel.setVisible(null != note);
	}

	// the row that shows this version, or -1: gone, or filtered out
	private int viewRowOf(Entry version){
		for (int row = 0; row < this.table.getRowCount(); row++) {
			if (this.entries.get(this.table.convertRowIndexToModel(row)).isSameVersion(version)) return row;
		}
		return -1;
	}

	/** @return when a version was saved or kept, as lists and messages show it: "Dec 8, 2026, 12:05 PM" */
	public static String describeWhen(Instant when){
		return WHEN.format(when);
	}

	// The search, and the Filters button that shows the filters under it, as in the welcome window and the Model Explorer
	private JComponent createTop(){
		this.searchField.setName("VersionHistorySearch");
		this.searchField.setToolTipText("Finds versions by any column: tags (current, latest), when, kind, name or last change; Filters narrows the list by kind");
		this.searchField.putClientProperty("JTextField.variant", "search");
		this.searchField.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event){ VersionHistoryDialog.this.applyFilter(); }
			@Override public void removeUpdate(DocumentEvent event){ VersionHistoryDialog.this.applyFilter(); }
			@Override public void changedUpdate(DocumentEvent event){ VersionHistoryDialog.this.applyFilter(); }
		});
		// Escape clears the search; with nothing to clear, it closes the window, as elsewhere in it
		this.searchField.registerKeyboardAction(event -> {
			if (this.searchField.getText().isEmpty()) this.dispose();
			else this.searchField.setText("");
		}, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_FOCUSED);
		this.filtersButton.setName("VersionHistoryFilters");
		this.filtersButton.addActionListener(event -> this.showFilters(this.filtersButton.isSelected()));

		JPanel boxes = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
		boxes.add(new JLabel("Version Kind"));
		for (Kind kind : Kind.values()) {
			JCheckBox box = new JCheckBox(kind.label(), true);
			box.setName("VersionHistoryKind" + kind.name());
			box.addActionListener(event -> this.filtersChanged());
			this.kindBoxes.put(kind, box);
			boxes.add(box);
		}
		JButton resetButton = new JButton("Reset");
		resetButton.setName("VersionHistoryFiltersReset");
		resetButton.setToolTipText("Lists every kind of version again");
		resetButton.addActionListener(event -> {
			for (JCheckBox box : this.kindBoxes.values()) box.setSelected(true);
			this.filtersChanged();
		});
		this.filters.setName("VersionHistoryFilterPanel");
		this.filters.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		this.filters.add(boxes, BorderLayout.CENTER);
		this.filters.add(resetButton, BorderLayout.EAST);

		JPanel searchRow = new JPanel(new BorderLayout(8, 0));
		searchRow.add(this.searchField, BorderLayout.CENTER);
		searchRow.add(this.filtersButton, BorderLayout.EAST);
		JPanel top = new JPanel(new BorderLayout());
		top.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
		top.add(searchRow, BorderLayout.NORTH);
		top.add(this.filters, BorderLayout.CENTER);
		this.showFilters(false);
		return top;
	}

	private void showFilters(boolean shown){
		this.filters.setVisible(shown);
		this.showFiltersButtonState();
		this.revalidate();
	}

	private void filtersChanged(){
		this.lockLastChecked();
		this.showFiltersButtonState();
		this.applyFilter();
	}

	// the last kind checked can't be unchecked: the list would be empty
	private void lockLastChecked(){
		Set<Kind> shown = this.shownKinds();
		for (Map.Entry<Kind, JCheckBox> kindBox : this.kindBoxes.entrySet()) {
			boolean locked = 1 == shown.size() && shown.contains(kindBox.getKey());
			kindBox.getValue().setEnabled(!locked);
			kindBox.getValue().setToolTipText(locked ? "At least one must stay checked" : null);
		}
	}

	// how many kinds are hidden, and whether the filters show
	private void showFiltersButtonState(){
		int hidden = Kind.values().length - this.shownKinds().size();
		this.filtersButton.setText("Filters" + (0 < hidden ? " (" + hidden + ")" : "") + (this.filtersButton.isSelected() ? " ▴" : " ▾"));
		this.filtersButton.setToolTipText(0 < hidden ? "Which kinds of version to list; hidden now: " + hidden : "Which kinds of version to list");
	}

	private Set<Kind> shownKinds(){
		Set<Kind> shown = EnumSet.noneOf(Kind.class);
		for (Map.Entry<Kind, JCheckBox> kindBox : this.kindBoxes.entrySet()) {
			if (kindBox.getValue().isSelected()) shown.add(kindBox.getKey());
		}
		return shown;
	}

	// wide enough for either of the button's texts, so the buttons stay put as the selection changes
	private static void fitEitherText(JButton button){
		button.setText(VersionHistoryDialog.renameText(true));
		Dimension forOfficial = button.getPreferredSize();
		button.setText(VersionHistoryDialog.renameText(false));
		Dimension forBackup = button.getPreferredSize();
		button.setPreferredSize(new Dimension(Math.max(forOfficial.width, forBackup.width), forBackup.height));
	}

	/** What renaming a saved version is called: an Official version is one already, a Backup one becomes one. */
	public static String renameText(boolean official){
		return official ? "Rename this Version" : "Make this Version Official";
	}

	// what the rename button does to this version, or why it can't
	private static String renameToolTip(Entry selected, boolean changeable){
		if (null == selected) return null;
		if (null == selected.saved()) return "VCell kept this version on this computer: open it and save it to give it a name";
		if (!changeable) return "Only for your own versions, neither archived nor published";
		return Kind.OFFICIAL == Kind.of(selected) ? "Changes the selected version's name"
				: "Gives the selected version a name, so it is kept until you delete it";
	}

	// what Delete does to this version, or why it can't
	private static String deleteToolTip(Entry selected, boolean changeable){
		if (null == selected) return null;
		if (null == selected.saved()) return "VCell kept this version on this computer, and drops it by itself in time";
		if (!changeable) return "Only for your own versions, neither archived nor published";
		return selected.inThisWindow() ? "Not for the version open in this model's window" : "Deletes the selected version from the VCell database";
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

	/** The Version Kind column: why a recovery version was kept, or a saved version's kind. */
	public static String kindOf(Entry entry){
		if (null == entry.saved()) return entry.kind();
		return Kind.of(entry).label();
	}

	/** The Tags column: whether it is the version in the window, and whether it is Latest. */
	public static List<Tag> tagsOf(Entry entry, boolean latest){
		List<Tag> tags = new ArrayList<>();
		if (entry.inThisWindow()) tags.add(Tag.CURRENT);
		if (latest) tags.add(Tag.LATEST);
		return tags;
	}

	/** The tags in words, "Current, Latest": what a search finds and a screen reader reads; empty for none. */
	public static String tagLabels(List<Tag> tags){
		return String.join(", ", tags.stream().map(Tag::label).toList());
	}

	/** The key to the tags, for the "?" in their column's heading. */
	public static String tagsKey(){
		StringBuilder html = new StringBuilder("<html><b>Tags</b><table cellpadding='3'>");
		for (Tag tag : Tag.values()) {
			html.append("<tr><td align='center'><b>").append(tag.symbol()).append("</b></td><td>").append(tag.meaning()).append("</td></tr>");
		}
		return html.append("</table></html>").toString();
	}

	private List<Tag> tagsOf(Entry entry){
		return VersionHistoryDialog.tagsOf(entry, this.isLatest(entry));
	}

	private boolean isLatest(Entry entry){
		if (null == entry.saved()) return false;
		for (Entry other : this.entries) {
			if (null != other.saved()) return other == entry; // newest first, so the first saved one
		}
		return false;
	}

	private void applyFilter(){
		Set<Kind> shown = this.shownKinds();
		String find = this.searchField.getText().trim().toLowerCase(Locale.ROOT);
		this.sorter.setRowFilter(new RowFilter<>() {
			@Override
			public boolean include(Entry<? extends EntryTableModel, ? extends Integer> row){
				VersionHistoryDialog.Entry entry = VersionHistoryDialog.this.entries.get(row.getIdentifier());
				if (!shown.contains(Kind.of(entry))) return false;
				if (find.isEmpty()) return true;
				if (VersionHistoryDialog.tagLabels(VersionHistoryDialog.this.tagsOf(entry)).toLowerCase(Locale.ROOT).contains(find)) return true;
				for (int column = 0; column < COLUMNS.length; column++) {
					if (TAGS_COLUMN == column) continue; // found by its words, not its symbols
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
		boolean official = null != selected && Kind.OFFICIAL == Kind.of(selected);
		this.renameButton.setText(VersionHistoryDialog.renameText(official));
		this.renameButton.setToolTipText(VersionHistoryDialog.renameToolTip(selected, changeable));
		this.renameButton.setEnabled(changeable);
		this.deleteButton.setToolTipText(VersionHistoryDialog.deleteToolTip(selected, changeable));
		this.deleteButton.setEnabled(changeable && !selected.inThisWindow() && !selected.isSameVersion(this.deleting)); // never the version the window is editing
	}

	private void renameSelected(){
		Entry selected = this.selectedEntry();
		if (null == selected || null == selected.saved()) return;
		VersionNameDialog.Answer answer = VersionNameDialog.askToRename(this, selected.saved());
		if (answer.cancelled()) return;
		this.actions.rename(selected.saved(), answer.name());
	}

	private void deleteSelected(){
		Entry selected = this.selectedEntry();
		if (null == selected || null == selected.saved()) return;
		String when = VersionHistoryDialog.describeWhen(selected.when());
		String which = null == selected.versionName() ? "the version saved " + when : "\"" + selected.versionName() + "\", saved " + when;
		String latest = this.isLatest(selected) ? " It is Latest: the version saved before it becomes Latest." : "";
		boolean confirmed = VersionHistoryDialog.confirm(this, "Delete Version",
				"Delete " + which + " from the VCell database? Its simulation results that no other version shares are deleted with it."
						+ latest + " This can't be undone.", "Delete");
		if (!confirmed) return;
		this.deleting = selected;
		this.updateButtons();
		this.actions.delete(selected.saved(), () -> {
			this.deleting = null;
			this.updateButtons();
		});
	}

	// a question with the action's own name on its button, and Cancel, the default; one of VCell's own windows
	private static boolean confirm(Component parent, String title, String message, String action){
		String[] options = {action, "Cancel"};
		String choice = DialogUtils.showWarningDialog(parent, title, message, options, "Cancel");
		return action.equals(choice); // the action's name, never null
	}

	/** The table's heading, with a "?" beside Tags: the key to the tags, on hover and on a click. */
	private static final class HeaderWithTagsKey extends JTableHeader {
		private final HelpButton tagsKey = new HelpButton("VersionHistoryTagsKey", "the tags");

		HeaderWithTagsKey(TableColumnModel columns){
			super(columns);
			this.setReorderingAllowed(false);
			this.tagsKey.setExplanation(VersionHistoryDialog.tagsKey());
			this.tagsKey.setPage(HelpIds.VERSION_HISTORY);
			this.add(this.tagsKey);
		}

		@Override
		public void doLayout(){
			super.doLayout();
			Rectangle heading = this.getHeaderRect(TAGS_COLUMN);
			Dimension size = this.tagsKey.getPreferredSize();
			this.tagsKey.setBounds(heading.x + heading.width - size.width - 4, (this.getHeight() - size.height) / 2, size.width, size.height);
		}

		@Override
		public Dimension getPreferredSize(){
			Dimension size = super.getPreferredSize();
			if (null != this.tagsKey) size.height = Math.max(size.height, this.tagsKey.getPreferredSize().height + 2); // null while super constructs
			return size;
		}
	}

	/** The tags' symbols, their meanings in the tooltip and their words for a screen reader. */
	private static final class TagsRenderer extends DefaultTableCellRenderer {
		@Override
		public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused, int row, int column){
			super.getTableCellRendererComponent(table, "", selected, focused, row, column);
			if (!(value instanceof List<?> values)) return this;
			List<Tag> tags = values.stream().map(Tag.class::cast).toList();
			this.setHorizontalAlignment(DefaultTableCellRenderer.CENTER);
			this.setText(String.join(" ", tags.stream().map(Tag::symbol).toList()));
			this.setToolTipText(tags.isEmpty() ? null : "<html>" + String.join("<br>", tags.stream().map(Tag::meaning).toList()) + "</html>");
			this.getAccessibleContext().setAccessibleName(VersionHistoryDialog.tagLabels(tags));
			return this;
		}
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
				case TAGS_COLUMN -> VersionHistoryDialog.this.tagsOf(entry);
				case 1 -> VersionHistoryDialog.describeWhen(entry.when());
				case 2 -> VersionHistoryDialog.kindOf(entry);
				case 3 -> null == entry.versionName() ? "" : entry.versionName();
				default -> null == entry.note() ? "" : entry.note();
			};
		}
	}
}
