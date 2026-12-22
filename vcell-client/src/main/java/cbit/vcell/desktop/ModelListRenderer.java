package cbit.vcell.desktop;

import cbit.vcell.client.laf.VCellColors;
import cbit.vcell.client.laf.VCellFonts;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.PublicationInfo;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.gui.DefaultScrollTableCellRenderer;
import org.vcell.util.gui.VCellIcons;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.DateFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Each model in a list of models on two lines: its icon and name, then what it is, whose (if asked for), and when it
 * was saved; or, {@linkplain #setOneLine on one line}, the two side by side, cut off where the list ends; a model shared with the user, in a list of the user's own, says so, with the icon VCell's trees give other
 * users. While searching, a model found only by its description says so. Its tooltip is its Database File Info, then its description. Every other entry is striped, as VCell's tables are. Shared by the lists of
 * models the welcome window shows.
 * <p>
 * A model with Official versions, where they are {@linkplain #offerVersions offered}, has a caret at its bottom right,
 * after how many versions there are (not on one line); it lists them, and only it does: opening the entry opens the
 * model it is of.
 */
@SuppressWarnings("serial")
final class ModelListRenderer extends JPanel implements ListCellRenderer<VCDocumentInfo> {
	private static final Map<VCDocumentType, String> TYPE_NAMES = Map.of(
			VCDocumentType.BIOMODEL_DOC, "BioModel", VCDocumentType.MATHMODEL_DOC, "MathModel", VCDocumentType.GEOMETRY_DOC, "Geometry");
	private static final Map<VCDocumentType, Icon> TYPE_ICONS = Map.of(
			VCDocumentType.BIOMODEL_DOC, Objects.requireNonNull(VCellIcons.makeIcon("/icons/biomodel.png")),
			VCDocumentType.MATHMODEL_DOC, Objects.requireNonNull(VCellIcons.makeIcon("/icons/mathModel.png")),
			VCDocumentType.GEOMETRY_DOC, Objects.requireNonNull(VCellIcons.makeIcon("/images/geometry2_16x16.gif")));
	private static final Icon SHARED_ICON = Objects.requireNonNull(VCellIcons.makeIcon("/icons/aUsers.png"));
	private static final int TOOL_TIP_LINE_LENGTH = 70; // characters
	private static final int DETAILS_INDENT = 22, SHARED_ICON_GAP = 6; // the details under the name, past the icon
	private static final int CARET_GAP = 6; // before the caret, and before the count of versions
	private static final int ONE_LINE_GAP = 12; // between the name and the details beside it

	private final boolean showOwner;
	private final Predicate<VCDocumentInfo> isShared;
	private String searchText = "";
	private Set<SearchOptions.Field> searchFields = SearchOptions.defaults().getFields();
	private final JLabel name = new JLabel();
	private final JLabel details = new JLabel();
	private final JLabel versionCount = new JLabel();
	private final JLabel versionsCaret = new JLabel("\u25BE");
	private Function<VCDocumentInfo, List<VCDocumentInfo>> versionsOf = info -> List.of();
	private Dimension cellSize = new Dimension(); // of the entry last made, to find its caret in
	private boolean oneLine = false;

	/** A renderer whose second line names each model's owner too, if {@code showOwner}. */
	ModelListRenderer(boolean showOwner) {
		this(showOwner, info -> false);
	}

	/** A renderer that marks the models {@code isShared} says someone else shared with the user, naming who. */
	ModelListRenderer(boolean showOwner, Predicate<VCDocumentInfo> isShared) {
		super(null);
		this.setLayout(new LinesLayout());
		this.showOwner = showOwner;
		this.isShared = isShared;
		this.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		this.add(this.name);
		this.add(this.details);
		this.add(this.versionCount);
		this.add(this.versionsCaret);
		this.details.setIconTextGap(SHARED_ICON_GAP);
	}

	@Override
	public Component getListCellRendererComponent(JList<? extends VCDocumentInfo> list, VCDocumentInfo info, int index, boolean selected, boolean focused) {
		VCDocumentType type = ModelListRenderer.getDocumentType(info);
		Version version = info.getVersion();
		this.name.setText(version.getName());
		this.name.setIcon(TYPE_ICONS.get(type));
		boolean shared = this.isShared.test(info);
		String owner = null == version.getOwner() ? "" : shared ? "  ·  Shared by " + version.getOwner().getName()
				: this.showOwner ? "  ·  " + version.getOwner().getName() : "";
		// found only by its description: so it's clear why it's listed (early in the line, where it isn't cut off)
		String why = ModelSearch.IN_DESCRIPTION == ModelSearch.rank(info, this.searchText, this.searchFields) ? "  ·  in description" : "";
		this.details.setText(TYPE_NAMES.get(type) + why + owner + "  ·  " + ModelListRenderer.describeDate(version.getDate()));
		// a shared model's mark sits under its type icon; the text lines up under the name either way
		this.details.setIcon(shared ? SHARED_ICON : null);
		int indent = this.oneLine ? ONE_LINE_GAP : shared ? DETAILS_INDENT - SHARED_ICON.getIconWidth() - SHARED_ICON_GAP : DETAILS_INDENT;
		this.details.setBorder(BorderFactory.createEmptyBorder(0, Math.max(0, indent), 0, 0));
		// read as each is drawn, so they follow the text size and theme
		this.name.setFont(VCellFonts.getFont(VCellFonts.Category.BODY));
		this.details.setFont(VCellFonts.getFont(VCellFonts.Category.CAPTION));
		Color background = 1 == index % 2 ? DefaultScrollTableCellRenderer.getEveryOtherRowColor(list.getBackground()) : list.getBackground();
		this.setBackground(selected ? list.getSelectionBackground() : background);
		this.name.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
		this.details.setForeground(selected ? list.getSelectionForeground() : VCellColors.getDimForeground());
		this.setToolTipText(ModelListRenderer.toolTipFor(info));
		this.showVersionCount(this.versionsOf.apply(info).size());
		this.cellSize = new Dimension(list.getWidth(), 0 < list.getFixedCellHeight() ? list.getFixedCellHeight() : this.getPreferredSize().height);
		return this;
	}

	// after the entry's name and details have their fonts and colors, which these follow
	private void showVersionCount(int versions){
		this.versionsCaret.setVisible(0 < versions);
		this.versionCount.setVisible(0 < versions && !this.oneLine);
		this.versionCount.setText(1 == versions ? "1 version" : versions + " versions");
		this.versionCount.setFont(this.details.getFont().deriveFont(Font.ITALIC));
		this.versionsCaret.setFont(this.name.getFont());
		this.versionCount.setForeground(this.details.getForeground());
		this.versionsCaret.setForeground(this.name.getForeground());
	}

	// where a click lists the entry's versions: the count and the caret, out to the entry's bottom right corner; empty
	// for an entry with none
	private Rectangle versionsArea(){
		if (!this.versionsCaret.isVisible()) return new Rectangle();
		this.setSize(this.cellSize);
		this.doLayout();
		int left = (this.versionCount.isVisible() ? this.versionCount : this.versionsCaret).getX() - CARET_GAP;
		int top = this.oneLine ? 0 : this.details.getY();
		return new Rectangle(left, top, this.cellSize.width - left, this.cellSize.height - top);
	}

	@Override
	public String getToolTipText(MouseEvent event){
		return this.versionsArea().contains(event.getPoint()) ? "Lists this model's versions, to open one (Alt+Down)" : super.getToolTipText(event);
	}

	// whether this point of the list is on an entry's versions; the entry's index, or -1
	private int versionsIndexAt(JList<VCDocumentInfo> list, Point point){
		int index = list.locationToIndex(point);
		if (0 > index) return -1;
		Rectangle cell = list.getCellBounds(index, index);
		if (!cell.contains(point)) return -1;
		this.getListCellRendererComponent(list, list.getModel().getElementAt(index), index, false, false);
		return this.versionsArea().contains(point.x - cell.x, point.y - cell.y) ? index : -1;
	}

	/**
	 * Puts a caret on the entries of models with versions to offer ({@code versionsOf}; none for the rest). A click on
	 * it, or Alt+Down with the entry selected, lists them in a menu, where choosing one hands it to {@code opener}.
	 */
	void offerVersions(JList<VCDocumentInfo> list, Function<VCDocumentInfo, List<VCDocumentInfo>> versionsOf, Consumer<VCDocumentInfo> opener){
		this.versionsOf = versionsOf;
		CaretMouse caretMouse = new CaretMouse(list, opener);
		list.addMouseListener(caretMouse);
		list.addMouseMotionListener(caretMouse);
		list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK), "showModelVersions");
		list.getActionMap().put("showModelVersions", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event){
				int index = list.getSelectedIndex();
				if (0 > index || versionsOf.apply(list.getSelectedValue()).isEmpty()) return;
				list.ensureIndexIsVisible(index);
				JPopupMenu menu = ModelListRenderer.this.showVersions(list, index, opener);
				MenuSelectionManager.defaultManager().setSelectedPath(new MenuElement[] {menu, (MenuElement) menu.getComponent(0)});
			}
		});
	}

	/** The mouse on the entries' carets: a press lists the entry's versions, and a second one closes the list. */
	private final class CaretMouse extends MouseAdapter implements PopupMenuListener {
		private static final long CLOSING_PRESS_MILLIS = 300; // a menu hidden this recently was closed by the same press

		private final JList<VCDocumentInfo> list;
		private final Consumer<VCDocumentInfo> opener;
		private int menuIndex = -1; // the entry whose menu showed last
		private long menuHiddenAt = 0;

		private CaretMouse(JList<VCDocumentInfo> list, Consumer<VCDocumentInfo> opener){
			this.list = list;
			this.opener = opener;
		}

		@Override
		public void mousePressed(MouseEvent event){
			if (!SwingUtilities.isLeftMouseButton(event) || event.isPopupTrigger()) return;
			int index = ModelListRenderer.this.versionsIndexAt(this.list, event.getPoint());
			if (0 > index) return;
			boolean closedIt = index == this.menuIndex && CLOSING_PRESS_MILLIS > System.currentTimeMillis() - this.menuHiddenAt;
			if (closedIt) return;
			this.menuIndex = index;
			ModelListRenderer.this.showVersions(this.list, index, this.opener).addPopupMenuListener(this);
		}

		@Override
		public void mouseMoved(MouseEvent event){
			boolean onCaret = 0 <= ModelListRenderer.this.versionsIndexAt(this.list, event.getPoint());
			this.list.setCursor(onCaret ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
		}

		@Override
		public void popupMenuWillBecomeVisible(PopupMenuEvent event){}

		@Override
		public void popupMenuWillBecomeInvisible(PopupMenuEvent event){
			this.menuHiddenAt = System.currentTimeMillis();
		}

		@Override
		public void popupMenuCanceled(PopupMenuEvent event){}
	}

	// the menu of an entry's versions, under the entry, its right edge at the caret's
	private JPopupMenu showVersions(JList<VCDocumentInfo> list, int index, Consumer<VCDocumentInfo> opener){
		Rectangle cell = list.getCellBounds(index, index);
		JPopupMenu menu = ModelVersionsMenu.create(this.versionsOf.apply(list.getModel().getElementAt(index)), opener);
		menu.show(list, Math.max(cell.x, cell.x + cell.width - menu.getPreferredSize().width), cell.y + cell.height);
		return menu;
	}

	/** Whether each model takes one line, its details beside its name and cut off where the list ends, or two. */
	void setOneLine(boolean oneLine) {
		this.oneLine = oneLine;
	}

	/** The search the list shows the results of, to say which were found only by their description. */
	void setSearch(String searchText, Set<SearchOptions.Field> fields) {
		this.searchText = null == searchText ? "" : searchText;
		this.searchFields = fields;
	}

	/** Calls {@code open} when the user double-clicks an entry of the list, or presses Enter in it. */
	static void openOnDoubleClickOrEnter(JList<VCDocumentInfo> list, Runnable open) {
		list.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (2 != e.getClickCount() || !SwingUtilities.isLeftMouseButton(e)) return;
				int index = list.locationToIndex(e.getPoint());
				if (index < 0 || !list.getCellBounds(index, index).contains(e.getPoint())) return;
				if (list.getCellRenderer() instanceof ModelListRenderer renderer && 0 <= renderer.versionsIndexAt(list, e.getPoint())) return; // the caret's
				open.run();
			}
		});
		list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openModel");
		list.getActionMap().put("openModel", new AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				open.run();
			}
		});
	}

	/**
	 * Shows a model's menu on a right-click (selecting the model under the mouse first), or from the keyboard with
	 * Shift+F10 or the context-menu key (for the selected model). <code>menuMaker</code> gives the current menu maker,
	 * which may be null for none.
	 */
	static void showMenuOnRightClick(JList<VCDocumentInfo> list, java.util.function.Supplier<java.util.function.Function<VCDocumentInfo, JPopupMenu>> menuMaker) {
		list.addMouseListener(new MouseAdapter() {
			@Override public void mousePressed(MouseEvent e) { this.maybeShow(e); }
			@Override public void mouseReleased(MouseEvent e) { this.maybeShow(e); } // the popup trigger is on release on Windows

			private void maybeShow(MouseEvent e) {
				if (!e.isPopupTrigger()) return;
				int index = list.locationToIndex(e.getPoint());
				if (index < 0 || !list.getCellBounds(index, index).contains(e.getPoint())) return;
				list.setSelectedIndex(index);
				ModelListRenderer.showMenu(list, menuMaker, e.getX(), e.getY());
			}
		});
		AbstractAction showForSelected = new AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				int index = list.getSelectedIndex();
				if (index < 0) return;
				Rectangle cell = list.getCellBounds(index, index);
				ModelListRenderer.showMenu(list, menuMaker, cell.x + 12, cell.y + cell.height / 2);
			}
		};
		list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_F10, java.awt.event.InputEvent.SHIFT_DOWN_MASK), "showModelMenu");
		list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_CONTEXT_MENU, 0), "showModelMenu");
		list.getActionMap().put("showModelMenu", showForSelected);
	}

	private static void showMenu(JList<VCDocumentInfo> list, java.util.function.Supplier<java.util.function.Function<VCDocumentInfo, JPopupMenu>> menuMaker, int x, int y) {
		java.util.function.Function<VCDocumentInfo, JPopupMenu> maker = menuMaker.get();
		VCDocumentInfo selected = list.getSelectedValue();
		if (maker == null || selected == null) return;
		maker.apply(selected).show(list, x, y);
	}

	/** The icon VCell gives a kind of document. */
	static Icon iconFor(VCDocumentType type) {
		return ModelListRenderer.TYPE_ICONS.get(type);
	}

	/** "BioModel", "MathModel" or "Geometry". */
	static String typeName(VCDocumentType type) {
		return ModelListRenderer.TYPE_NAMES.get(type);
	}

	static VCDocumentType getDocumentType(VCDocumentInfo info) {
		if (info instanceof BioModelInfo) return VCDocumentType.BIOMODEL_DOC;
		if (info instanceof MathModelInfo) return VCDocumentType.MATHMODEL_DOC;
		return VCDocumentType.GEOMETRY_DOC;
	}

	// "Today, 2:05 PM", "Yesterday, 9:12 AM", or a date
	static String describeDate(Date date) {
		LocalDate day = date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
		LocalDate today = LocalDate.now();
		String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(date);
		if (day.equals(today)) return "Today, " + time;
		if (day.equals(today.minusDays(1))) return "Yesterday, " + time;
		return DateFormat.getDateInstance(DateFormat.MEDIUM).format(date);
	}

	/**
	 * The model's Database File Info, as VCell's database trees give it (its name, owner, when it was saved, its
	 * permissions and VCell ID), then its description, if it has one: an HTML tooltip.
	 */
	static String toolTipFor(VCDocumentInfo info) {
		Version version = info.getVersion();
		StringBuilder html = new StringBuilder("<html><b>").append(ModelListRenderer.escape(version.getName())).append("</b>");
		if (null != version.getOwner()) html.append("<br>Owner: ").append(ModelListRenderer.escape(version.getOwner().getName()));
		if (null != version.getDate()) {
			html.append("<br>Saved: ").append(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(version.getDate()));
		}
		html.append("<br>Permissions: ").append(ModelListRenderer.escape(ModelListRenderer.permissionsOf(info)));
		if (null != version.getVersionKey()) html.append("<br>VCell ID: ").append(ModelListRenderer.escape(version.getVersionKey().toString()));
		String annotation = version.getAnnot();
		if (null != annotation && !annotation.isBlank()) html.append("<br><br>").append(ModelListRenderer.wrapLines(annotation));
		return html.append("</html>").toString();
	}

	/**
	 * Who may see the model, as the Database File Info says it: Public, Private, or who it's shared with; Published or
	 * Curated instead, if it has a publication; Archived as well, if it's archived.
	 */
	static String permissionsOf(VCDocumentInfo info) {
		Version version = info.getVersion();
		GroupAccess groupAccess = version.getGroupAccess();
		BigDecimal groupId = null == groupAccess ? GroupAccess.GROUPACCESS_NONE : groupAccess.getGroupid();
		boolean archived = null != version.getFlag() && version.getFlag().compareEqual(VersionFlag.Archived);
		PublicationInfo[] publications = info.getPublicationInfos();
		if (null != publications && publications.length > 0) {
			return null != version.getFlag() && version.getFlag().compareEqual(VersionFlag.Published) ? "Published" : "Curated";
		}
		String permissions = GroupAccess.GROUPACCESS_ALL.equals(groupId) ? "Public"
				: GroupAccess.GROUPACCESS_NONE.equals(groupId) ? "Private" : ModelListRenderer.sharedWith(groupAccess);
		return archived ? permissions + ", Archived" : permissions;
	}

	// "Shared with ann, bob": the members the owner can see (a hidden member isn't named)
	private static String sharedWith(GroupAccess groupAccess) {
		if (!(groupAccess instanceof GroupAccessSome some) || null == some.getNormalGroupMembers()) return "Shared";
		StringJoiner names = new StringJoiner(", ", "Shared with ", "");
		names.setEmptyValue("Shared");
		for (User member : some.getNormalGroupMembers()) names.add(member.getName());
		return names.toString();
	}

	/** The text as an HTML tooltip, its lines broken between words so none is longer than about 70 characters. */
	static String wrapForToolTip(String text) {
		return "<html>" + ModelListRenderer.wrapLines(text) + "</html>";
	}

	// The text as HTML (escaped), its lines broken between words so none is longer than about 70 characters
	private static String wrapLines(String text) {
		StringBuilder html = new StringBuilder();
		String[] paragraphs = text.strip().split("\\R");
		for (int p = 0; p < paragraphs.length; p++) {
			if (p > 0) html.append("<br>");
			int lineLength = 0;
			for (String word : paragraphs[p].trim().split("\\s+")) {
				if (word.isEmpty()) continue;
				if (lineLength > 0 && lineLength + 1 + word.length() > TOOL_TIP_LINE_LENGTH) {
					html.append("<br>");
					lineLength = 0;
				} else if (lineLength > 0) {
					html.append(' ');
					lineLength++;
				}
				html.append(ModelListRenderer.escape(word));
				lineLength += word.length();
			}
		}
		return html.toString();
	}

	private static String escape(String text) {
		return null == text ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	// The name over the details or, on one line, the two side by side: the name as wide as it needs, as long as the
	// details keep at least what's left of their own width or two fifths of the line; each cut off with "..." past that
	private final class LinesLayout implements LayoutManager {
		private static final int LINE_GAP = 1;

		@Override
		public void addLayoutComponent(String name, Component component) {
		}

		@Override
		public void removeLayoutComponent(Component component) {
		}

		@Override
		public Dimension preferredLayoutSize(Container parent) {
			Insets insets = parent.getInsets();
			Dimension name = ModelListRenderer.this.name.getPreferredSize(), details = ModelListRenderer.this.details.getPreferredSize();
			Dimension size = ModelListRenderer.this.oneLine ? new Dimension(name.width + details.width, Math.max(name.height, details.height))
					: new Dimension(Math.max(name.width, details.width), name.height + LINE_GAP + details.height);
			return new Dimension(size.width + insets.left + insets.right, size.height + insets.top + insets.bottom);
		}

		@Override
		public Dimension minimumLayoutSize(Container parent) {
			return this.preferredLayoutSize(parent);
		}

		@Override
		public void layoutContainer(Container parent) {
			Insets insets = parent.getInsets();
			int x = insets.left, y = insets.top;
			int width = Math.max(0, parent.getWidth() - insets.left - insets.right), height = Math.max(0, parent.getHeight() - insets.top - insets.bottom);
			JLabel name = ModelListRenderer.this.name, details = ModelListRenderer.this.details;
			Dimension namePreferred = name.getPreferredSize(), detailsPreferred = details.getPreferredSize();
			JLabel count = ModelListRenderer.this.versionCount, caret = ModelListRenderer.this.versionsCaret;
			int versionsWidth = 0; // at the right of the line the details are on, which end before it
			if (caret.isVisible()) {
				Dimension caretPreferred = caret.getPreferredSize(), countPreferred = count.getPreferredSize();
				int lineY = ModelListRenderer.this.oneLine ? y : y + namePreferred.height + LINE_GAP;
				int lineHeight = ModelListRenderer.this.oneLine ? height : detailsPreferred.height;
				caret.setBounds(x + width - caretPreferred.width, lineY + (lineHeight - caretPreferred.height) / 2, caretPreferred.width, caretPreferred.height);
				versionsWidth = caretPreferred.width + CARET_GAP;
				if (count.isVisible()) {
					int countX = caret.getX() - CARET_GAP - countPreferred.width;
					count.setBounds(countX, lineY + (lineHeight - countPreferred.height) / 2, countPreferred.width, countPreferred.height);
					versionsWidth += countPreferred.width + CARET_GAP;
				}
			}
			if (!ModelListRenderer.this.oneLine) {
				name.setBounds(x, y, width, namePreferred.height);
				details.setBounds(x, y + namePreferred.height + LINE_GAP, Math.max(0, width - versionsWidth), detailsPreferred.height);
				return;
			}
			width = Math.max(0, width - versionsWidth);
			int nameWidth = Math.min(namePreferred.width, width - Math.min(detailsPreferred.width, width * 2 / 5));
			name.setBounds(x, y + (height - namePreferred.height) / 2, nameWidth, namePreferred.height);
			details.setBounds(x + nameWidth, y + (height - detailsPreferred.height) / 2, width - nameWidth, detailsPreferred.height);
		}
	}
}
