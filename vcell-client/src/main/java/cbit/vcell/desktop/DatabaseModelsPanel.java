package cbit.vcell.desktop;

import cbit.vcell.client.laf.VCellColors;
import cbit.vcell.clientdb.DatabaseEvent;
import cbit.vcell.clientdb.DatabaseListener;
import cbit.vcell.clientdb.DocumentManager;
import org.vcell.client.versions.VersionOrder;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.PublicationInfo;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import javax.swing.*;
import java.awt.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.*;

import org.vcell.util.document.VCDocument.VCDocumentType;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The VCell database's BioModels and MathModels, together, in a row of tabs as the database tree's folders sort them:
 * Personal (signed in only), itself a row of tabs: Private (the user's own, shared with no one), Shared With Others (the
 * user's own, shared with chosen users), Shared With Me (someone else's, shared with the user) and Public (the user's
 * own, public), the two shared ones filtered by any one user; then Published, Curated, Uncurated, and Tutorials.
 * Whatever shows the panel may show Personal and Tutorials beside it instead (see detachPersonal, detachTutorials).
 * Each lists the latest version of each model that belongs there, by name, as Recent Models lists the user's;
 * Published, Curated and Uncurated say how many they have. Opening one (double-click, or Enter) hands it to whatever
 * shows the panel.
 */
@SuppressWarnings("serial")
public class DatabaseModelsPanel extends JPanel {
	/** The lists, in the database tree's terms. */
	enum ModelList {
		PRIVATE("Private", "You have no private models"),
		SHARED_BY_ME("Shared With Others", "You haven't shared any models with anyone"),
		SHARED_WITH_ME("Shared With Me", "No one has shared models with you"),
		PUBLIC("Public", "You have no public models"),
		PUBLISHED("Published", "No published models"),
		CURATED("Curated", "No curated models"),
		UNCURATED("Uncurated", "No uncurated models"),
		TUTORIAL("Tutorials", "No tutorial models");

		final String title;
		final String emptyMessage;

		ModelList(String title, String emptyMessage) {
			this.title = title;
			this.emptyMessage = emptyMessage;
		}
	}

	/** Personal's tabs, in order. */
	static final List<ModelList> PERSONAL = List.of(ModelList.PRIVATE, ModelList.SHARED_BY_ME, ModelList.SHARED_WITH_ME, ModelList.PUBLIC);
	/** The tabs after Personal, in order. */
	private static final List<ModelList> TABS = List.of(ModelList.PUBLISHED, ModelList.CURATED, ModelList.UNCURATED, ModelList.TUTORIAL);
	/** The lists whose tabs say how many they have. */
	private static final Set<ModelList> COUNTED = EnumSet.of(ModelList.PUBLISHED, ModelList.CURATED, ModelList.UNCURATED);
	public static final String PERSONAL_TITLE = "Personal";
	private static final String ALL_USERS = "All users";
	private static final Set<String> TUTORIAL_OWNERS = Set.of(
			VCDocumentDbTreeModel.USER_tutorial, VCDocumentDbTreeModel.USER_tutorial610, VCDocumentDbTreeModel.USER_tutorial611);

	private final Map<ModelList, ModelListView> views = new EnumMap<>(ModelList.class);
	private final JTabbedPane tabs = new JTabbedPane();
	private final JTabbedPane personalTabs = new JTabbedPane(); // Private, Shared With Others, Shared With Me, Public
	private boolean personalDetached = false; // shown by whatever shows the panel, not in its tabs
	private boolean tutorialsDetached = false;
	private final DatabaseListener databaseListener = new DatabaseListener() {
		@Override public void databaseDelete(DatabaseEvent event) { DatabaseModelsPanel.this.refreshLater(); }
		@Override public void databaseInsert(DatabaseEvent event) { DatabaseModelsPanel.this.refreshLater(); }
		@Override public void databaseRefresh(DatabaseEvent event) { DatabaseModelsPanel.this.refreshLater(); }
		@Override public void databaseUpdate(DatabaseEvent event) { DatabaseModelsPanel.this.refreshLater(); }
	};
	private DocumentManager documentManager = null;
	private Consumer<VCDocumentInfo> opener = info -> {};
	private Function<VCDocumentInfo, JPopupMenu> menuMaker = null; // a listed model's right-click menu, if any
	private Map<ModelList, List<VCDocumentInfo>> allModels = new EnumMap<>(ModelList.class); // each list's, whatever the search
	private Map<String, List<VCDocumentInfo>> versionsByModel = Map.of(); // to offer from an entry's caret, by model
	private String searchText = "";
	private SearchOptions searchOptions = SearchOptions.defaults();
	private boolean counted = false; // someone is logged in, so the tabs say how many
	private final Set<VCDocumentType> documentTypes;

	/** BioModels and MathModels, as the welcome window lists. */
	public DatabaseModelsPanel() {
		this(VCDocumentType.BIOMODEL_DOC, VCDocumentType.MATHMODEL_DOC);
	}

	/** Only documents of these types (e.g. geometries, for choosing one). */
	public DatabaseModelsPanel(VCDocumentType... documentTypes) {
		super(new BorderLayout());
		this.documentTypes = EnumSet.copyOf(Arrays.asList(documentTypes));
		this.setName("DatabaseModelsPanel");
		for (ModelList modelList : ModelList.values()) {
			this.views.put(modelList, new ModelListView(modelList));
		}
		this.tabs.setName("DatabaseModelsTabs");
		this.personalTabs.setName("PersonalModelsTabs");
		for (ModelList modelList : PERSONAL) {
			this.personalTabs.addTab(modelList.title, this.views.get(modelList));
		}
		this.tabs.addTab(PERSONAL_TITLE, this.personalTabs);
		for (ModelList modelList : TABS) {
			this.tabs.addTab(modelList.title, this.views.get(modelList));
		}
		this.add(this.tabs, BorderLayout.CENTER);
	}

	/**
	 * Takes the Tutorials list out of these tabs, for whatever shows the panel to show elsewhere (the welcome window, as
	 * a tab of its own, named "Tutorials"); the panel still searches it.
	 */
	public JComponent detachTutorials() {
		ModelListView tutorials = this.views.get(ModelList.TUTORIAL);
		int index = this.tabs.indexOfComponent(tutorials);
		if (index >= 0) this.tabs.removeTabAt(index);
		this.tutorialsDetached = true;
		return tutorials;
	}

	/**
	 * Takes Personal's row of tabs out of these tabs, for whatever shows the panel to show elsewhere (the welcome window,
	 * as a tab of its own, named {@link #PERSONAL_TITLE}, while signed in); the panel still searches its lists.
	 */
	public JComponent detachPersonal() {
		int index = this.tabs.indexOfComponent(this.personalTabs);
		if (index >= 0) this.tabs.removeTabAt(index);
		this.personalDetached = true;
		return this.personalTabs;
	}

	/** The document manager whose models it lists (null when no one is logged in); it follows that manager's changes. */
	public void setDocumentManager(DocumentManager documentManager) {
		if (null != this.documentManager) this.documentManager.removeDatabaseListener(this.databaseListener);
		this.documentManager = documentManager;
		if (null != this.documentManager) this.documentManager.addDatabaseListener(this.databaseListener);
		this.refresh();
	}

	/** What to do with a model the user opens from a list. */
	public void setOpener(Consumer<VCDocumentInfo> opener) {
		this.opener = Objects.requireNonNull(opener);
	}

	/** Offers a model's Latest and Official versions from a caret on its entry; one chosen is opened as an entry is. */
	public void offerVersions() {
		for (ModelListView view : this.views.values()) {
			view.renderer.offerVersions(view.list, info -> this.versionsByModel.getOrDefault(ModelVersionsMenu.modelKey(info), List.of()),
					version -> this.opener.accept(version));
		}
	}

	/** What a listed model's right-click menu holds (null for none); it opens the menu for whichever model was clicked. */
	public void setMenuMaker(Function<VCDocumentInfo, JPopupMenu> menuMaker) {
		this.menuMaker = menuMaker;
	}

	/** The model selected in the list showing now, or null. */
	public VCDocumentInfo getSelectedModel() {
		Component current = this.tabs.getSelectedComponent();
		if (current == this.personalTabs) return this.getSelectedPersonal();
		return current instanceof ModelListView view ? view.list.getSelectedValue() : null;
	}

	/** The model selected in Personal's list showing now, wherever Personal shows (see detachPersonal), or null. */
	public VCDocumentInfo getSelectedPersonal() {
		Component current = this.personalTabs.getSelectedComponent();
		return current instanceof ModelListView view ? view.list.getSelectedValue() : null;
	}

	/** The model selected in the Tutorials list, wherever it shows (see detachTutorials), or null. */
	/** Whether each model of every list takes one line, cut off where the list ends, or two. */
	public void setOneLine(boolean oneLine) {
		for (ModelListView view : this.views.values()) view.setOneLine(oneLine);
	}

	public VCDocumentInfo getSelectedTutorial() {
		return this.views.get(ModelList.TUTORIAL).list.getSelectedValue();
	}

	/** Called whenever a list's selection, or the list showing, changes. */
	public void addSelectionListener(Runnable listener) {
		for (ModelListView view : this.views.values()) {
			view.list.addListSelectionListener(e -> listener.run());
		}
		this.tabs.addChangeListener(e -> listener.run());
		this.personalTabs.addChangeListener(e -> listener.run());
	}

	/** Lists the models again, from what the document manager knows now. */
	public void refresh() {
		// a session that is not signed in has no user, and still lists the public models (anonymous-access design §3)
		User user = null == this.documentManager ? null : this.documentManager.getUser();
		boolean listed = null != this.documentManager;
		List<VCDocumentInfo> infos = new ArrayList<>();
		if (listed) {
			if (this.documentTypes.contains(VCDocumentType.BIOMODEL_DOC)) infos.addAll(Arrays.asList(this.documentManager.getBioModelInfos()));
			if (this.documentTypes.contains(VCDocumentType.MATHMODEL_DOC)) infos.addAll(Arrays.asList(this.documentManager.getMathModelInfos()));
			if (this.documentTypes.contains(VCDocumentType.GEOMETRY_DOC)) infos.addAll(Arrays.asList(this.documentManager.getGeometryInfos()));
		}
		this.allModels = !listed ? new EnumMap<>(ModelList.class) : DatabaseModelsPanel.sortIntoLists(infos, user);
		this.versionsByModel = ModelVersionsMenu.versionsByModel(infos);
		this.counted = listed;
		this.showPersonalTab(!listed || this.documentManager.isSignedIn());
		this.showSearched();
	}

	/** Lists only the models this search matches, best first (see ModelSearch); all of them, by name, for none. */
	public void setSearchText(String searchText) {
		this.setSearch(searchText, this.searchOptions);
	}

	/** Lists only the models this search matches and its options let through, in the options' order (see ModelSearch). */
	public void setSearch(String searchText, SearchOptions options) {
		String text = null == searchText ? "" : searchText;
		if (text.strip().equals(this.searchText.strip()) && options.equals(this.searchOptions)) return;
		this.searchText = text;
		this.searchOptions = options;
		this.showSearched();
	}

	// Each list's models the search matches, and the tabs' counts of them
	private void showSearched() {
		boolean filtering = 0 < this.searchOptions.changedCount();
		String noMatches = !this.searchText.isBlank() ? "No models match \u201C" + this.searchText.strip() + "\u201D"
				: filtering ? "No models match the filters" : null;
		Date now = new Date();
		for (ModelList modelList : ModelList.values()) {
			ModelListView view = this.views.get(modelList);
			List<VCDocumentInfo> all = this.allModels.getOrDefault(modelList, List.of());
			view.setUsers(DatabaseModelsPanel.usersIn(modelList, all)); // whatever the search, so a choice stays
			List<VCDocumentInfo> models = ModelSearch.search(all, this.searchText, this.searchOptions, now);
			String user = view.getChosenUser();
			if (null != user) models = models.stream().filter(info -> DatabaseModelsPanel.usersOf(modelList, info).contains(user)).toList();
			String empty = null != noMatches ? noMatches : null == user ? modelList.emptyMessage
					: ModelList.SHARED_WITH_ME == modelList ? "No models shared with you by " + user : "No models shared with " + user;
			view.renderer.setSearch(this.searchText, this.searchOptions.getFields());
			view.setModels(models, empty);
		}
		this.showCounts(this.counted);
	}

	// A session that is not signed in has no models of its own, and nothing is shared with it: no Personal tab, which
	// would be empty (shown elsewhere, its shower decides)
	private void showPersonalTab(boolean shown) {
		if (this.personalDetached) return;
		int index = this.tabs.indexOfComponent(this.personalTabs);
		if (shown && index < 0) this.tabs.insertTab(PERSONAL_TITLE, null, this.personalTabs, null, 0); // first
		if (!shown && index >= 0) this.tabs.removeTabAt(index);
	}

	// Published's, Curated's and Uncurated's names with how many models they have (connected)
	private void showCounts(boolean counted) {
		for (ModelList modelList : COUNTED) {
			int index = this.tabs.indexOfComponent(this.views.get(modelList));
			if (index >= 0) this.tabs.setTitleAt(index, DatabaseModelsPanel.withCount(modelList.title, this.views.get(modelList).getModels().size(), counted));
		}
	}

	// The users a shared list can be filtered by: whom the user's own are shared with, or who shared the others', by name
	private static List<String> usersIn(ModelList modelList, List<VCDocumentInfo> models) {
		if (ModelList.SHARED_BY_ME != modelList && ModelList.SHARED_WITH_ME != modelList) return List.of();
		Set<String> users = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		for (VCDocumentInfo info : models) users.addAll(DatabaseModelsPanel.usersOf(modelList, info));
		return new ArrayList<>(users);
	}

	// Whom one of the user's own models is shared with (those the owner sees), or who shared someone else's with the user
	static List<String> usersOf(ModelList modelList, VCDocumentInfo info) {
		Version version = info.getVersion();
		if (ModelList.SHARED_WITH_ME == modelList) return List.of(version.getOwner().getName());
		if (!(version.getGroupAccess() instanceof GroupAccessSome some)) return List.of();
		return Arrays.stream(some.getNormalGroupMembers()).map(User::getName).toList();
	}

	private static String withCount(String title, int count, boolean counted) {
		return counted ? title + " (" + NumberFormat.getIntegerInstance().format(count) + ")" : title;
	}

	/**
	 * How wide its row of tabs needs to be to show every tab's name with its count, in one row: room for a three-digit
	 * count at least (more only once a list has more models than that, whatever the search), so it's the same whether
	 * or not anyone is logged in, and whatever is searched for, and whoever shows the panel can keep one width.
	 */
	public int getTabRowWidth() {
		java.awt.FontMetrics metrics = this.tabs.getFontMetrics(this.tabs.getFont());
		int width = this.personalDetached ? 0 : metrics.stringWidth(PERSONAL_TITLE) + TAB_PADDING;
		for (ModelList modelList : TABS) {
			if (ModelList.TUTORIAL == modelList && this.tutorialsDetached) continue; // shown elsewhere
			int count = Math.max(999, this.allModels.getOrDefault(modelList, List.of()).size());
			String title = COUNTED.contains(modelList) ? DatabaseModelsPanel.withCount(modelList.title, count, true) : modelList.title;
			width += metrics.stringWidth(title) + TAB_PADDING;
		}
		return width;
	}

	private static final int TAB_PADDING = 18; // a tab's width beyond its name's, as Aqua's segmented tabs have it

	/** The tabs' names, as shown. */
	List<String> getTabTitles() {
		List<String> titles = new ArrayList<>();
		for (int index = 0; index < this.tabs.getTabCount(); index++) titles.add(this.tabs.getTitleAt(index));
		return titles;
	}

	/** Personal's tabs' names, as shown. */
	List<String> getPersonalTabTitles() {
		List<String> titles = new ArrayList<>();
		for (int index = 0; index < this.personalTabs.getTabCount(); index++) titles.add(this.personalTabs.getTitleAt(index));
		return titles;
	}

	/** Filters a shared list by one user (null: all of them), as its drop-down does. */
	void chooseUser(ModelList modelList, String user) {
		this.views.get(modelList).userFilter.setSelectedItem(null == user ? ALL_USERS : user);
	}

	/** The users a shared list's drop-down offers, after "All users". */
	List<String> getUserChoices(ModelList modelList) {
		JComboBox<String> filter = this.views.get(modelList).userFilter;
		List<String> users = new ArrayList<>();
		for (int index = 1; index < filter.getItemCount(); index++) users.add(filter.getItemAt(index));
		return users;
	}

	/** The models a list shows now. */
	List<VCDocumentInfo> getShown(ModelList modelList) {
		return this.views.get(modelList).getModels();
	}

	/**
	 * Each list's models: the latest version of each model (its versions share a branch) among the versions that
	 * belong in that list, by name.
	 */
	static Map<ModelList, List<VCDocumentInfo>> sortIntoLists(Collection<VCDocumentInfo> infos, User user) {
		Map<ModelList, Map<String, VCDocumentInfo>> latestPerModel = new EnumMap<>(ModelList.class);
		for (VCDocumentInfo info : infos) {
			Version version = info.getVersion();
			if (null == version || null == version.getDate() || null == version.getOwner()) continue;
			String model = ModelVersionsMenu.modelKey(info);
			for (ModelList modelList : DatabaseModelsPanel.listsFor(info, user)) {
				latestPerModel.computeIfAbsent(modelList, list -> new HashMap<>())
						.merge(model, info, VersionOrder::newer); // Latest: by key, not date
			}
		}
		Comparator<VCDocumentInfo> byName = Comparator.comparing((VCDocumentInfo info) -> info.getVersion().getName(), String.CASE_INSENSITIVE_ORDER)
				.thenComparing(info -> ModelListRenderer.getDocumentType(info).ordinal());
		Map<ModelList, List<VCDocumentInfo>> lists = new EnumMap<>(ModelList.class);
		latestPerModel.forEach((modelList, models) -> lists.put(modelList, models.values().stream().sorted(byName).toList()));
		return lists;
	}

	/**
	 * Which lists a version belongs in, by the database tree's rules: the user's own, as private, shared with chosen
	 * users, or public; those shared with the user by someone else; the tutorial users'; published (with a publication,
	 * and flagged Published) or curated (with a publication otherwise, or a public Model Brick); uncurated (public, with
	 * no publication, and not a tutorial's or a Model Brick).
	 */
	static Set<ModelList> listsFor(VCDocumentInfo info, User user) {
		Version version = info.getVersion();
		String owner = version.getOwner().getName();
		boolean mine = null != user && user.compareEqual(version.getOwner()); // no user: not signed in, nothing is mine
		BigDecimal access = null == version.getGroupAccess() ? GroupAccess.GROUPACCESS_NONE : version.getGroupAccess().getGroupid();
		boolean isPublic = GroupAccess.GROUPACCESS_ALL.equals(access);
		boolean isShared = !isPublic && !GroupAccess.GROUPACCESS_NONE.equals(access);
		PublicationInfo[] publications = info.getPublicationInfos();
		boolean hasPublication = null != publications && publications.length > 0;

		Set<ModelList> lists = EnumSet.noneOf(ModelList.class);
		if (mine) lists.add(isPublic ? ModelList.PUBLIC : isShared ? ModelList.SHARED_BY_ME : ModelList.PRIVATE);
		boolean sharedWithMe = isShared && null != user && !mine;
		if (hasPublication) lists.add(null != version.getFlag() && version.getFlag().compareEqual(VersionFlag.Published) ? ModelList.PUBLISHED : ModelList.CURATED);
		if (DatabaseModelsPanel.TUTORIAL_OWNERS.contains(owner)) {
			lists.add(ModelList.TUTORIAL);
			return lists;
		}
		if (VCDocumentDbTreeModel.USER_modelBricks.equals(owner)) {
			if (isPublic) lists.add(ModelList.CURATED);
			if (sharedWithMe) lists.add(ModelList.SHARED_WITH_ME);
			return lists;
		}
		if (isPublic && !hasPublication) lists.add(ModelList.UNCURATED);
		if (sharedWithMe) lists.add(ModelList.SHARED_WITH_ME);
		return lists;
	}

	private void openSelected(JList<VCDocumentInfo> list) {
		VCDocumentInfo selected = list.getSelectedValue();
		if (null != selected) this.opener.accept(selected);
	}

	private void refreshLater() {
		SwingUtilities.invokeLater(this::refresh);
	}

	// One list's models, scrolling, or a message when it has none; a shared list's, under a drop-down of its users
	private final class ModelListView extends JPanel {
		private static final String LIST = "list", MESSAGE = "message";
		private final DefaultListModel<VCDocumentInfo> listModel = new DefaultListModel<>();
		private final JList<VCDocumentInfo> list = new JList<>(this.listModel) {
			@Override
			public boolean getScrollableTracksViewportWidth() {
				return true; // as wide as it shows: a long name ends in "...", rather than scrolling sideways
			}
		};
		private final ModelListRenderer renderer;
		private final JLabel message;
		private final CardLayout cards = new CardLayout();
		private final JPanel cardsPanel = new JPanel(this.cards);
		private final JComboBox<String> userFilter = new JComboBox<>(new String[] {ALL_USERS}); // shown on the shared lists only
		private boolean settingUsers = false; // the users changing, not the user's choice

		ModelListView(ModelList modelList) {
			super(new BorderLayout(0, 6));
			this.setName(modelList.name() + "ModelsView");
			// whose, unless they are the user's own
			this.renderer = new ModelListRenderer(!PERSONAL.contains(modelList) || ModelList.SHARED_WITH_ME == modelList);
			this.message = new JLabel(modelList.emptyMessage, SwingConstants.CENTER);
			this.message.setForeground(VCellColors.getDimForeground());
			this.list.setName(modelList.name() + "ModelsList");
			this.list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
			this.list.setCellRenderer(this.renderer);
			ModelListRenderer.openOnDoubleClickOrEnter(this.list, () -> DatabaseModelsPanel.this.openSelected(this.list));
			ModelListRenderer.showMenuOnRightClick(this.list, () -> DatabaseModelsPanel.this.menuMaker);
			// every entry the same height, measured in the current font: quick to lay out, however long the list
			this.list.addPropertyChangeListener("font", e -> SwingUtilities.invokeLater(this::fixCellHeight));
			// always with its scroll bar, as Recent Models has: the same width however many match
			this.cardsPanel.add(new JScrollPane(this.list, ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER), LIST);
			this.cardsPanel.add(this.message, MESSAGE);
			this.add(this.cardsPanel, BorderLayout.CENTER);
			if (ModelList.SHARED_BY_ME == modelList || ModelList.SHARED_WITH_ME == modelList) this.add(this.createUserFilter(modelList), BorderLayout.NORTH);
		}

		// "Shared with:" or "Shared by:", and the drop-down of all users, or one
		private JComponent createUserFilter(ModelList modelList) {
			JLabel label = new JLabel(ModelList.SHARED_WITH_ME == modelList ? "Shared by:" : "Shared with:");
			label.setLabelFor(this.userFilter);
			this.userFilter.setName(modelList.name() + "UserFilter");
			this.userFilter.addActionListener(e -> {
				if (!this.settingUsers) DatabaseModelsPanel.this.showSearched();
			});
			JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
			row.setOpaque(false);
			row.add(label);
			row.add(this.userFilter);
			return row;
		}

		// The drop-down's users, after "All users"; the one chosen stays chosen while it is still among them
		void setUsers(List<String> users) {
			List<String> current = new ArrayList<>();
			for (int index = 1; index < this.userFilter.getItemCount(); index++) current.add(this.userFilter.getItemAt(index));
			if (current.equals(users)) return;
			Object chosen = this.userFilter.getSelectedItem();
			this.settingUsers = true;
			try {
				this.userFilter.removeAllItems();
				this.userFilter.addItem(ALL_USERS);
				for (String user : users) this.userFilter.addItem(user);
				this.userFilter.setSelectedItem(users.contains(chosen) ? chosen : ALL_USERS);
			} finally {
				this.settingUsers = false;
			}
		}

		// the user the list is filtered by, or null for all of them
		String getChosenUser() {
			Object chosen = this.userFilter.getSelectedItem();
			return null == chosen || ALL_USERS.equals(chosen) ? null : chosen.toString();
		}

		void setModels(List<VCDocumentInfo> models, String emptyMessage) {
			this.message.setText(emptyMessage);
			this.cards.show(this.cardsPanel, models.isEmpty() ? MESSAGE : LIST);
			if (models.equals(this.getModels())) { // database events come often; keep the scroll and selection
				// equal by version key: one renamed is a new info for the same version
				for (int index = 0; index < models.size(); index++) {
					if (this.listModel.get(index) != models.get(index)) this.listModel.set(index, models.get(index));
				}
				this.list.repaint(); // the versions offered may have changed
				return;
			}
			VCDocumentInfo selected = this.list.getSelectedValue();
			this.listModel.clear();
			this.listModel.addAll(models);
			if (null != selected) this.list.setSelectedValue(selected, false);
			this.fixCellHeight();
		}

		List<VCDocumentInfo> getModels() {
			return Collections.list(this.listModel.elements());
		}

		void setOneLine(boolean oneLine) {
			this.renderer.setOneLine(oneLine);
			this.fixCellHeight();
			this.list.repaint();
		}

		private void fixCellHeight() {
			if (this.listModel.isEmpty()) return;
			this.list.setFixedCellHeight(this.renderer.getListCellRendererComponent(this.list, this.listModel.get(0), 0, false, false).getPreferredSize().height);
		}
	}
}
