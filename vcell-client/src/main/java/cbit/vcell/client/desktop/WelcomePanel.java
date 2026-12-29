package cbit.vcell.client.desktop;

import com.centerkey.utils.BareBonesBrowserLaunch;
import cbit.vcell.client.ClientRequestManager;
import cbit.vcell.client.InstallerUpdate;
import cbit.vcell.client.WelcomeWindowManager;
import cbit.vcell.client.WelcomeWindowManager.NewModel;
import cbit.vcell.client.desktop.biomodel.BioModelsNetPanel;
import cbit.vcell.client.laf.VCellColors;
import cbit.vcell.client.laf.VCellFonts;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.desktop.BackgroundSignIn;
import cbit.vcell.desktop.BioModelLoader;
import cbit.vcell.desktop.DatabaseModelsPanel;
import cbit.vcell.desktop.ModelExplorerDetailsPanel;
import cbit.vcell.desktop.RecentModelsPanel;
import cbit.vcell.desktop.SearchOptions;
import org.vcell.api.server.ClientServerManager.VersionMismatch;
import org.vcell.api.server.ConnectionStatus;
import org.vcell.documentation.HelpButton;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;
import org.vcell.documentation.HelpViewer;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.gui.GuiUtils;
import org.vcell.util.gui.LoadingWheel;
import org.vcell.util.gui.VCellIcons;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.*;

/**
 * What the welcome window shows: VCell's logo at the left; at its right who is signed in, under it a button to
 * log out, or, not signed in or offline, buttons to sign in and to sign up, with a "?" on signing in; below those,
 * buttons for new models; then, once connected,
 * tabs of the models the user saved most recently (signed in) and of the databases' models; and at the bottom whether
 * the window stays open after a model opens, whether lists are compact and whether VCell works offline, and, once
 * connected, the Model Explorer. VCell opens straight to it, connected without signing in unless a sign-in is saved, or
 * offline if chosen. VCell's version is in the window's title.
 */
public class WelcomePanel extends JPanel {
	private final WelcomeWindowManager manager;
	private final RecentModelsPanel recentModels = new RecentModelsPanel();
	private final DatabaseModelsPanel databaseModels = new DatabaseModelsPanel(); // the database's models, as its tree's folders sort them
	private final BioModelsNetPanel bioModelsNetPanel = new BioModelsNetPanel(); // the BioModels Database browser, which model windows no longer carry
	// recent models, the user's own, VCell's database, the BioModels Database and tutorials; wide enough for its own row
	// of tabs (all five, as when signed in, so the window keeps one width) and for the database's
	private final JTabbedPane modelTabs = new JTabbedPane() {
		@Override
		public Dimension getPreferredSize() {
			Dimension size = super.getPreferredSize(); // a copy
			if (null == WelcomePanel.this.databaseModels) return size; // still being made
			FontMetrics metrics = this.getFontMetrics(this.getFont());
			int ownRow = NESTED_TABS_MARGIN;
			for (String title : MODEL_TAB_TITLES) ownRow += metrics.stringWidth(title) + TAB_PADDING;
			size.width = Math.max(size.width, Math.max(ownRow, WelcomePanel.this.databaseModels.getTabRowWidth() + NESTED_TABS_MARGIN));
			return size;
		}
	};
	/** The tab of the models the user saved most recently (signed in only). */
	public static final String RECENT_TITLE = "Recent";
	private static final java.util.List<String> MODEL_TAB_TITLES = java.util.List.of(RECENT_TITLE, DatabaseModelsPanel.PERSONAL_TITLE, "VCell Database", "BMDB", "Tutorials");
	private static final int TAB_PADDING = 18; // a tab's width beyond its name's, as Aqua's segmented tabs have it
	// the outer tabs' border and the database panel's around its tabs, and about 7px to spare with three-digit counts on
	// every tab (DatabaseModelsPanel.getTabRowWidth); measured on Aqua, whose tabs overflow (an arrow in place of the
	// last) with any less
	private static final int NESTED_TABS_MARGIN = 26;
	private JComponent tutorials = null; // the Tutorials tab: the database panel's list, shown here
	private JComponent personal = null; // the Personal tab, signed in only: the database panel's own row of tabs, shown here
	private final BioModelLoader bioModelLoader = new BioModelLoader(() -> this.documentManager); // for the details' reaction diagram
	private final WelcomeDetailsSide detailsSide; // at the window's right edge: the selected model's details, as the Model Explorer shows them
	private final JPanel modelsArea = new JPanel(new BorderLayout(0, 8)); // one search, over all the tabs, and the tabs; only when logged in
	private final JPanel modelsOrBackdrop = new JPanel(new CardLayout()); // as big as the models, either way
	private static final String MODELS_CARD = "models", BACKDROP_CARD = "backdrop";
	private boolean modelsShown = false;
	private final SearchField searchField = new SearchField("Search models");
	private final Timer searchPause = new Timer(150, e -> this.search()); // searching once typing pauses, not at each key
	// how long the suggested button stays highlighted each time the window comes to the front: Aqua repaints a window's
	// default button 20 times a second for as long as it is the default, which in an idle VCell cost about 8% of a CPU core
	private static final int HIGHLIGHT_MILLIS = 10_000;
	private final Timer highlightEnd = new Timer(HIGHLIGHT_MILLIS, e -> this.endHighlight());
	private final java.awt.event.WindowAdapter activation = new java.awt.event.WindowAdapter() {
		@Override
		public void windowActivated(java.awt.event.WindowEvent e) {
			WelcomePanel.this.highlightNextStep();
		}

		@Override
		public void windowDeactivated(java.awt.event.WindowEvent e) {
			WelcomePanel.this.endHighlight();
		}
	};
	private Window followedWindow = null; // whose activation is followed, while the panel is in it
	private JButton lastSuggested = null; // the next step when last suggested
	private JRootPane enterRootPane = null; // whose Enter signs in while the highlight lasts (see bindEnterToSignIn)
	private final SearchOptionsPanel searchOptions = new SearchOptionsPanel(this.searchPause::restart); // the advanced search
	private final JToggleButton filtersButton = new JToggleButton(); // shows the search options, in the header's place
	private final JPanel headerArea = new JPanel(new BorderLayout()); // the header, or the search options while they show
	private JComponent headerSection = null; // the logo, the account and the new model buttons
	private int optionsGrowth = 0, optionsRise = 0; // how much taller the window grew, and how far up it moved, for the search options
	private JComponent startSection = null; // the new model buttons, in a row under the logo and account
	private final JPanel besideLogo = new JPanel(new GridBagLayout()); // the account, at the right
	private final JPanel connectionRow = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0)); // above the account: who is signed in
	private final JButton signInButton = new JButton(SIGN_IN); // not signed in, or offline
	private final JButton signUpButton = new JButton(SIGN_UP); // beside it
	private final JButton logOutButton = new JButton("Log Out"); // signed in
	private final JButton cancelSignInButton = new JButton("Cancel"); // in Sign in's place, while VCell signs in again as it starts
	private BackgroundSignIn waitingSignIn = null; // that sign-in, while it waits for the browser
	private final JButton exploreButton = new JButton("Open Model Database Explorer"); // at the bottom, once connected
	private final JCheckBox keepOpen = new JCheckBox("Keep Open");
	private final JCheckBox workOffline = new JCheckBox("Work Offline");
	private final JCheckBox oneLine = new JCheckBox("Compact Mode");
	private DocumentManager documentManager = null;
	private int state = ConnectionStatus.NOT_CONNECTED;
	private boolean loggedOut = true; // not connected, or a connection that failed to start
	private boolean notSignedIn = false; // connected without signing in
	private final JPanel header = new JPanel(new BorderLayout(14, 0));
	private final Icon logoIcon = new ImageIcon(VCellIcons.getJFrameImageIcon());
	private final JLabel logo = new JLabel(this.logoIcon, SwingConstants.CENTER);
	private final ModelsBackdrop backdrop = new ModelsBackdrop(); // in the models' place until they're there (after the logo it shows)
	private int fittedWidth = -1; // the window's width as last fitted here: a different one, its user gave it

	/** Signs in through the browser: the window's default button while not signed in, or offline. */
	public static final String SIGN_IN = "Sign in";
	/** Makes an account on the sign-up screen, then signs in with it. */
	public static final String SIGN_UP = "Sign up";
	/** The control, always in view, of a session that is not signed in (§4.6). */
	public static final String NOT_SIGNED_IN_SIGN_IN = "Not signed in — Sign in";
	/** The same, offline: retries the connection, then signs in. */
	public static final String OFFLINE_SIGN_IN = "Offline — Sign in";

	public WelcomePanel(WelcomeWindowManager manager) {
		super(new BorderLayout(0, 14));
		this.manager = manager;
		this.databaseModels.setOpener(manager::openModel);
		this.databaseModels.setMenuMaker(manager::createModelMenu);
		this.bioModelsNetPanel.setDocumentWindowManager(manager);
		this.setName("WelcomePanel");
		HelpContext.setPage(this, HelpIds.INTRODUCTION); // Help > VCell Help, as Learn How to Use VCell
		this.logo.setName("WelcomeLogo");
		this.logo.getAccessibleContext().setAccessibleName("VCell");
		this.setBorder(BorderFactory.createEmptyBorder(18, 22, 16, 22));
		this.startSection = this.createNewModels();
		this.startSection.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
		JPanel top = new JPanel(new BorderLayout());
		top.setOpaque(false);
		top.add(this.createHeader(), BorderLayout.NORTH);
		top.add(this.startSection, BorderLayout.CENTER);
		this.headerSection = top;
		this.headerArea.setOpaque(false);
		this.headerArea.add(top, BorderLayout.CENTER);
		this.add(this.headerArea, BorderLayout.NORTH);
		this.add(this.createModelTabs(), BorderLayout.CENTER);
		this.add(this.createFooter(), BorderLayout.SOUTH);
		this.recentModels.setOpener(manager::openModel);
		this.recentModels.setMenuMaker(manager::createModelMenu);
		this.detailsSide = this.createDetailsSide();
		this.updateConnectionStatus(null, null);
	}

	/** What the welcome window holds: this panel, and at its right the strip that opens the selected model's details. */
	public JComponent createWindowContent() {
		return WelcomeDetailsSide.besideWelcome(this, this.detailsSide);
	}

	// The selected model's details, following the selection in whichever tab shows
	private WelcomeDetailsSide createDetailsSide() {
		ModelExplorerDetailsPanel details = new ModelExplorerDetailsPanel();
		details.setOpener(this.manager::openModel);
		details.setImporter(info -> BioModelsNetPanel.importModel(info, this.manager));
		details.setModelLoader(this.bioModelLoader);
		WelcomeDetailsSide side = new WelcomeDetailsSide(details, this::selectedModel, () -> {
			Window window = SwingUtilities.getWindowAncestor(this);
			if (null != window) this.fittedWidth = window.getWidth(); // sized here, not by its user
		});
		this.recentModels.addSelectionListener(side::selectionChanged);
		this.databaseModels.addSelectionListener(side::selectionChanged); // the Tutorials list's too
		this.bioModelsNetPanel.addSelectionListener(side::selectionChanged);
		this.modelTabs.addChangeListener(e -> side.selectionChanged());
		side.setAvailable(false); // until someone logs in
		return side;
	}

	// The model (or BioModels Database model) selected in the tab showing, or null
	private Object selectedModel() {
		Component tab = this.modelTabs.getSelectedComponent();
		if (tab == this.recentModels) return this.recentModels.getSelectedModel();
		if (tab == this.databaseModels) return this.databaseModels.getSelectedModel();
		if (tab == this.bioModelsNetPanel) return this.bioModelsNetPanel.getSelectedModel();
		if (null != tab && tab == this.tutorials) return this.databaseModels.getSelectedTutorial();
		if (null != tab && tab == this.personal) return this.databaseModels.getSelectedPersonal();
		return null;
	}

	/** Who is logged in, and their recent models; called as the connection changes, and on every status update. */
	public void updateConnectionStatus(ConnectionStatus status, DocumentManager documentManager) {
		int state = null == status ? ConnectionStatus.NOT_CONNECTED : status.getStatus();
		this.state = state;
		// Logged in, the models stay through a dropped connection and the reconnecting after it (no shrinking and
		// growing as the connection comes and goes); they go only on logging out
		boolean reconnecting = (ConnectionStatus.DISCONNECTED == state || ConnectionStatus.INITIALIZING == state) && null != this.documentManager;
		// not signed in: the session's state, never the user's name (anonymous-access design §4.1)
		boolean signedIn = ConnectionStatus.CONNECTED == state && null != documentManager && documentManager.isSignedIn();
		this.loggedOut = ConnectionStatus.NOT_CONNECTED == state || ConnectionStatus.DISCONNECTED == state && !reconnecting;
		boolean wasNotSignedIn = this.notSignedIn;
		if (ConnectionStatus.CONNECTED == state) this.notSignedIn = !signedIn; // and while reconnecting
		if (this.loggedOut) this.notSignedIn = false;
		this.showAccountButtons();
		DocumentManager current = ConnectionStatus.CONNECTED == state ? documentManager : reconnecting ? this.documentManager : null;
		// signing in from a session that was not signed in keeps the session's document manager: the lists (and Recent
		// Models) follow the change of identity all the same
		boolean identityChanged = ConnectionStatus.CONNECTED == state && null != current && wasNotSignedIn != this.notSignedIn;
		if (current != this.documentManager || identityChanged) { // status updates come often; only a new login changes the lists
			this.documentManager = current;
			this.bioModelLoader.clear();
			this.recentModels.setDocumentManager(current);
			this.databaseModels.setDocumentManager(current);
			if (null != current) this.chooseModelTabs();
		}
		if (this.modelsShown != (null != current)) {
			if (null == current) this.showSearchOptions(false); // offline: the header, with the ways to sign in
			this.showModels(null != current);
			this.detailsSide.setAvailable(null != current);
		}
	}

	// While logging in (or reconnecting), the loading wheel turns over the backdrop's logo
	private void showLoading(boolean loading) {
		this.backdrop.setLoading(loading);
	}

	// The models (logged in), or in their place, at their size, the backdrop
	private void showModels(boolean shown) {
		this.modelsShown = shown;
		this.exploreButton.setVisible(shown); // the database's models, as the lists are: only once connected
		((CardLayout) this.modelsOrBackdrop.getLayout()).show(this.modelsOrBackdrop, shown ? MODELS_CARD : BACKDROP_CARD);
	}

	// On connecting: Recent Models, but not when not signed in (no models of one's own); and the tab to start at, the
	// database's models if there are no recent ones (not signed in, or a new user)
	private void chooseModelTabs() {
		int recentIndex = this.modelTabs.indexOfComponent(this.recentModels);
		if (this.notSignedIn && recentIndex >= 0) this.modelTabs.removeTabAt(recentIndex);
		if (!this.notSignedIn && recentIndex < 0) this.modelTabs.insertTab(RECENT_TITLE, null, this.recentModels, null, 0);
		// Personal, after Recent Models: the user's own models and those shared with them, so signed in only
		int personalIndex = this.modelTabs.indexOfComponent(this.personal);
		if (this.notSignedIn && personalIndex >= 0) this.modelTabs.removeTabAt(personalIndex);
		if (!this.notSignedIn && personalIndex < 0) this.modelTabs.insertTab(DatabaseModelsPanel.PERSONAL_TITLE, null, this.personal,
				"Your own models, private, shared or public, and those shared with you", 1);
		this.modelTabs.setSelectedComponent(this.notSignedIn || !this.recentModels.hasModels() ? this.databaseModels : this.recentModels);
		this.searchField.setText(""); // a new login starts with every model
		this.searchOptions.reset();
		this.showSearchOptions(false);
		this.search();
	}

	/**
	 * Fits the window to what it shows, centered on the screen as it is once logged in: logging in grows it downward,
	 * into the middle of the screen, rather than past the bottom.
	 */
	public void packAndCenter() {
		Window window = SwingUtilities.getWindowAncestor(this);
		window.pack(); // the models' size, shown or not
		WelcomePanel.fitToScreen(window);
		Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds(); // below the menu bar
		window.setLocation(screen.x + (screen.width - window.getWidth()) / 2, screen.y + (screen.height - window.getHeight()) / 2);
		this.fittedWidth = window.getWidth();
	}

	// Fits the window to what it now shows: the model tabs come and go with the login. Growing, it keeps a width its user
	// gave it, if wider; otherwise it fits snugly. Hidden (logging out from a model window), it is fitted all the same, to
	// come back at its new size.
	private void packWindow() {
		Window window = SwingUtilities.getWindowAncestor(this);
		if (null == window || !window.isDisplayable()) return; // not yet shown: packAndCenter() fits it then
		int width = window.getWidth(), height = window.getHeight();
		boolean resizedByUser = width != this.fittedWidth;
		window.pack();
		if (resizedByUser && window.getHeight() > height) window.setSize(Math.max(width, window.getWidth()), window.getHeight());
		WelcomePanel.fitToScreen(window);
		this.fittedWidth = window.getWidth();
	}

	// No taller than the screen, and moved up if it now runs past the bottom (the model tabs make do with less room)
	private static void fitToScreen(Window window) {
		Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		if (window.getHeight() > screen.height) window.setSize(window.getWidth(), screen.height);
		int overBottom = window.getY() + window.getHeight() - (screen.y + screen.height);
		if (overBottom > 0) window.setLocation(window.getX(), Math.max(screen.y, window.getY() - overBottom));
	}

	// The logo; beside it, the account
	private JComponent createHeader() {
		this.besideLogo.setOpaque(false);
		this.besideLogo.add(this.createAccount(), WelcomePanel.accountBesideLogo());

		this.header.setOpaque(false);
		this.header.add(this.logo, BorderLayout.WEST);
		this.header.add(this.besideLogo, BorderLayout.CENTER);
		return this.header;
	}

	/** The version mismatch's notice: its key in {@link Notices}. */
	public static final String VERSION_MISMATCH_NOTICE = "version-mismatch";

	/**
	 * Shows, among the window footer's notices, that a newer VCell is available: a quiet notification, or a warning if the
	 * site recommends updating. Withdraws the notice when there is none.
	 */
	public void showVersionMismatch(VersionMismatch mismatch) {
		if (null == mismatch) {
			Notices.withdraw(VERSION_MISMATCH_NOTICE);
			return;
		}
		Notices.post(WelcomePanel.updateNotice(mismatch, InstallerUpdate.isInstalled(), () -> InstallerUpdate.updateNow(
				(ClientRequestManager) this.manager.getRequestManager(), DOWNLOAD_URL)));
	}

	private static final String DOWNLOAD_URL = "https://vcell.org";

	/** An installed VCell updates itself, with {@code updateNow}; a source build can only open the download page. */
	static Notice updateNotice(VersionMismatch mismatch, boolean installed, Runnable updateNow) {
		String available = mismatch.server().getVersionNumber() + " (build " + mismatch.server().getBuildNumber() + ")";
		String current = mismatch.client().getVersionNumber() + " (build " + mismatch.client().getBuildNumber() + ")";
		String detail = "VCell " + available + " is available; this is " + current + ". "
				+ (mismatch.recommended() ? "Updating is recommended." : "You can keep working with this one, and update when it suits you.")
				+ (installed ? " To update, VCell closes, asking to save your changes, and the installer opens." : "");
		return new Notice(VERSION_MISMATCH_NOTICE, mismatch.recommended() ? Notice.Level.WARNING : Notice.Level.NOTIFICATION,
				mismatch.recommended() ? "Update recommended" : "Newer version available", detail,
				installed ? "Update Now..." : "Open Download Page", installed ? updateNow : () -> BareBonesBrowserLaunch.openURL(DOWNLOAD_URL),
				HelpIds.VERSION_MISMATCH);
	}

	// At the right: who is signed in (the window's connection greeting, once placed); under it, the ways to sign in and
	// to sign up (not signed in, or offline) or to log out (signed in), and a "?" on what signing in gives
	private JComponent createAccount() {
		this.signInButton.setName("WelcomeSignIn");
		this.bindEnterToSignIn();
		this.highlightEnd.setRepeats(false);
		this.signInButton.setToolTipText("Signs in through your browser, to save models, run simulations on the VCell servers and see your own models");
		this.signInButton.addActionListener(e -> {
			this.leaveOffline();
			this.manager.signIn(); // keeps any open models (AA-11)
		});
		this.signUpButton.setName("WelcomeSignUp");
		this.signUpButton.setToolTipText("Makes a VCell account in your browser, then signs in with it");
		this.signUpButton.addActionListener(e -> {
			this.leaveOffline();
			this.manager.signUp();
		});
		this.logOutButton.setName("WelcomeLogOut");
		this.logOutButton.addActionListener(e -> this.manager.logOut());
		this.cancelSignInButton.setName("WelcomeCancelSignIn");
		this.cancelSignInButton.setToolTipText("Stops waiting for your browser, and connects without signing in");
		this.cancelSignInButton.setVisible(false);
		this.cancelSignInButton.addActionListener(e -> {
			BackgroundSignIn signIn = this.waitingSignIn;
			if (null != signIn) signIn.continueWithoutSigningIn();
		});
		BackgroundSignIn.addWaitingListener(signIn -> { // on the event thread
			this.waitingSignIn = signIn;
			this.showAccountButtons();
		});
		HelpButton accountHelp = new HelpButton("WelcomeAccountHelp", "signing in");
		accountHelp.setExplanation("""
				<html>Most features of VCell, including building models, running simulations on this computer<br>
				and browsing public models, are available even when not signed in. Having a VCell account<br>
				allows you to save your models, run simulations on the VCell servers and share models with others.<br><br>
				Once you sign in, you stay signed in, even after VCell restarts, until you log out.</html>""");
		accountHelp.setPage(HelpIds.LOGIN);
		accountHelp.setLeadingGap(4);
		JPanel buttons = new JPanel();
		buttons.setLayout(new BoxLayout(buttons, BoxLayout.X_AXIS));
		buttons.setOpaque(false);
		buttons.add(Box.createHorizontalGlue());
		buttons.add(this.signInButton);
		buttons.add(this.cancelSignInButton);
		buttons.add(Box.createHorizontalStrut(6));
		buttons.add(this.signUpButton);
		buttons.add(this.logOutButton);
		buttons.add(accountHelp);

		JPanel account = new JPanel(new BorderLayout(0, 6));
		account.setName("WelcomeAccount");
		account.setOpaque(false);
		this.connectionRow.setOpaque(false);
		account.add(this.connectionRow, BorderLayout.NORTH);
		account.add(buttons, BorderLayout.CENTER);
		return account;
	}

	/** Shows the window's connection, as a greeting ("Welcome, name"), at the top right, above the account's buttons. */
	public void placeConnection(JComponent connection) {
		this.connectionRow.removeAll();
		this.connectionRow.add(connection);
		this.connectionRow.revalidate();
	}

	// Not signed in, or offline: the ways to sign in and up, in view for as long as that lasts; signed in, logging out.
	// While VCell signs in again as it starts, Cancel in Sign in's place, and the loading wheel turning.
	private void showAccountButtons() {
		boolean waiting = null != this.waitingSignIn;
		boolean signInShown = this.loggedOut || this.notSignedIn;
		this.signInButton.setVisible(signInShown && !waiting);
		this.cancelSignInButton.setVisible(signInShown && waiting);
		this.signUpButton.setVisible(signInShown);
		this.logOutButton.setVisible(!signInShown);
		boolean settled = ConnectionStatus.INITIALIZING != this.state;
		this.signInButton.setEnabled(settled);
		this.signUpButton.setEnabled(settled);
		this.logOutButton.setEnabled(settled);
		this.showLoading(ConnectionStatus.INITIALIZING == this.state || waiting);
		this.suggestNextStep();
	}

	// Signing in or up from offline: VCell is to be online from now on
	private void leaveOffline() {
		if (!this.workOffline.isSelected()) return;
		this.workOffline.setSelected(false);
		this.manager.rememberWorkingOffline(false);
	}

	// The button to draw attention to: signing up, when not signed in or offline (someone without an account yet is the one
	// most likely to need pointing at it); none, when signed in or while signing in. The theme draws it as the one to press
	// for a while after the window comes to the front, or after it changes, and never while the window is behind another.
	// Enter signs in all the same (see bindEnterToSignIn)
	private JButton nextStep() {
		return (this.loggedOut || this.notSignedIn) && null == this.waitingSignIn ? this.signUpButton : null;
	}

	// on every change of the connection (a reconnect counts down each second): highlighted again only for a new suggestion
	private void suggestNextStep() {
		JButton nextStep = this.nextStep();
		if (null == nextStep) {
			this.lastSuggested = null;
			this.endHighlight();
			return;
		}
		if (nextStep == this.lastSuggested) return;
		this.lastSuggested = nextStep;
		if (null != this.followedWindow && this.followedWindow.isActive()) this.highlightNextStep();
	}

	/** The next step as the window's default button, until {@link #HIGHLIGHT_MILLIS} have passed. */
	public void highlightNextStep() {
		JRootPane rootPane = SwingUtilities.getRootPane(this);
		JButton nextStep = this.nextStep();
		if (null == rootPane || null == nextStep) return;
		if (rootPane.getDefaultButton() != nextStep) rootPane.setDefaultButton(nextStep);
		this.takeOverRootPaneEnter(rootPane);
		this.highlightEnd.restart();
	}

	/** No default button: drawn as any other, and no longer repainted 20 times a second. */
	public void endHighlight() {
		this.highlightEnd.stop();
		this.giveBackRootPaneEnter();
		JRootPane rootPane = SwingUtilities.getRootPane(this);
		if (null == rootPane || null == rootPane.getDefaultButton()) return;
		rootPane.setDefaultButton(null);
	}

	// Enter signs in whenever Sign in shows, whichever button is highlighted. With no default button, the panel's own
	// binding takes it. While Sign up is highlighted as the default, the root pane's binding takes Enter first, so for as
	// long as the highlight lasts its "press" action is one that signs in
	private void bindEnterToSignIn() {
		KeyStroke enter = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0);
		this.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(enter, "signIn");
		this.getActionMap().put("signIn", new AbstractAction() {
			@Override
			public boolean isEnabled() {
				return WelcomePanel.this.canSignIn();
			}

			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				WelcomePanel.this.signInButton.doClick();
			}
		});
	}

	private boolean canSignIn() {
		return this.signInButton.isVisible() && this.signInButton.isEnabled();
	}

	// The root pane's Enter while it has a default button: signs in when Sign in shows; otherwise presses the default
	// button as the theme's own action does
	private final class EnterSignsIn extends AbstractAction {
		private final Action themePress;

		private EnterSignsIn(Action themePress) {
			this.themePress = themePress;
		}

		@Override
		public boolean isEnabled() {
			if (WelcomePanel.this.canSignIn()) return true;
			return null != this.themePress && this.themePress.isEnabled();
		}

		@Override
		public void actionPerformed(java.awt.event.ActionEvent e) {
			if (WelcomePanel.this.canSignIn()) {
				WelcomePanel.this.signInButton.doClick();
				return;
			}
			if (null != this.themePress) this.themePress.actionPerformed(e);
		}
	}

	private void takeOverRootPaneEnter(JRootPane rootPane) {
		if (rootPane == this.enterRootPane) return;
		this.giveBackRootPaneEnter();
		this.enterRootPane = rootPane;
		ActionMap rootActions = rootPane.getActionMap();
		Action themePress = null == rootActions.getParent() ? null : rootActions.getParent().get("press");
		rootActions.put("press", new EnterSignsIn(themePress));
	}

	private void giveBackRootPaneEnter() {
		if (null == this.enterRootPane) return;
		this.enterRootPane.getActionMap().remove("press");
		this.enterRootPane = null;
	}

	@Override
	public void addNotify() {
		super.addNotify();
		this.followedWindow = SwingUtilities.getWindowAncestor(this);
		if (null != this.followedWindow) this.followedWindow.addWindowListener(this.activation);
		this.suggestNextStep();
	}

	@Override
	public void removeNotify() {
		this.endHighlight();
		if (null != this.followedWindow) this.followedWindow.removeWindowListener(this.activation);
		this.followedWindow = null;
		super.removeNotify();
	}

	// The account beside the logo, its top level with the logo's, at the right: all the room there is, to stay at the
	// right (a grid with no weight centers what it holds)
	private static GridBagConstraints accountBesideLogo() {
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 1;
		constraints.anchor = GridBagConstraints.FIRST_LINE_END;
		constraints.fill = GridBagConstraints.NONE;
		constraints.weightx = 1;
		return constraints;
	}

	// New BioModel, New MathModel with a menu of its kinds (as File > New > MathModel has), and Import from File, side by
	// side
	private JComponent createNewModels() {
		// short labels, under the section's heading, to keep the row narrow; the tooltips say the rest
		JButton newBioModel = new JButton("BioModel", VCellIcons.makeIcon("/icons/biomodel.png"));
		newBioModel.setName("Welcome" + NewModel.BIOMODEL.name());
		newBioModel.setToolTipText(NewModel.BIOMODEL.label);
		newBioModel.addActionListener(e -> this.manager.newModel(NewModel.BIOMODEL));

		JPopupMenu mathModels = new JPopupMenu();
		for (NewModel kind : NewModel.values()) {
			if (VCDocumentType.MATHMODEL_DOC != kind.documentType) continue;
			JMenuItem item = new JMenuItem(kind.label);
			item.setName("Welcome" + kind.name());
			item.addActionListener(e -> this.manager.newModel(kind));
			mathModels.add(item);
		}
		JButton newMathModel = new JButton("MathModel \u25BE", VCellIcons.makeIcon("/icons/mathModel.png"));
		newMathModel.setName("WelcomeNewMathModel");
		newMathModel.setToolTipText("New MathModel: choose its kind");
		newMathModel.addActionListener(e -> mathModels.show(newMathModel, 0, newMathModel.getHeight()));

		JButton importModel = new JButton("Import File", VCellIcons.makeIcon("/icons/File.gif"));
		importModel.setName("WelcomeImport");
		importModel.setToolTipText("""
				<html>Opens a model from a file: VCML (.vcml), SBML (.sbml, .xml), COMBINE archive (.omex),<br>
				SED-ML (.sedml), BioNetGen (.bngl), Virtual FRAP (.vfrap) or SpringSaLaD (.ssld)</html>""");
		importModel.addActionListener(e -> this.manager.importModel());

		JPanel buttons = new JPanel(new GridLayout(1, 0, 6, 0)); // side by side, each as wide as the widest
		buttons.setOpaque(false);
		buttons.add(newBioModel);
		buttons.add(newMathModel);
		buttons.add(importModel);
		JPanel row = new JPanel(new BorderLayout());
		row.setOpaque(false);
		row.add(WelcomePanel.section("Start a new Model", buttons), BorderLayout.CENTER);
		return row;
	}

	// The models the user saved recently, the VCell database's (in tabs as its tree's folders sort them), the BioModels
	// Database (EBI's, "BMDB" as a BioModel window's tab has it), and the tutorials' models, out of the database's tabs so
	// there are only two rows of tabs; takes whatever height is left
	private JComponent createModelTabs() {
		this.recentModels.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
		this.modelTabs.setName("WelcomeModelTabs");
		this.modelTabs.addTab(RECENT_TITLE, this.recentModels);
		this.modelTabs.addTab("VCell Database", this.databaseModels);
		this.modelTabs.addTab("BMDB", null, this.bioModelsNetPanel, "The BioModels Database: EBI's curated models, to import");
		this.tutorials = this.databaseModels.detachTutorials();
		this.modelTabs.addTab("Tutorials", null, this.tutorials, "Models that VCell's tutorials use");
		this.personal = this.databaseModels.detachPersonal(); // added once signed in (chooseModelTabs)
		// the filters as the tab showing takes them: BMDB has only the search text to go by
		this.searchOptions.setResetBelow(true); // by the Filters button: the options open upward from it
		this.modelTabs.addChangeListener(e -> this.showFiltersForTab());
		this.showFiltersForTab();
		this.modelTabs.setPreferredSize(new Dimension(420, 380));

		// one search for every tab, rather than one in each; typing searches once it pauses, Escape clears it
		this.bioModelsNetPanel.hideSearch();
		this.searchField.setName("WelcomeSearch");
		this.searchField.setToolTipText("Finds models by name, owner or description, best matches first; Filters narrows the search");
		this.searchField.putClientProperty("JTextField.variant", "search");
		this.searchPause.setRepeats(false);
		this.searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { WelcomePanel.this.searchPause.restart(); }
			@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { WelcomePanel.this.searchPause.restart(); }
			@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { WelcomePanel.this.searchPause.restart(); }
		});
		this.searchField.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "clearSearch");
		this.searchField.getActionMap().put("clearSearch", new AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				WelcomePanel.this.searchField.setText("");
			}
		});

		// Filters opens the search options upward, over the header: someone searching is past logging in or starting a
		// model, and the lists keep their room
		this.filtersButton.setName("WelcomeFilters");
		this.filtersButton.setToolTipText("More ways to search: where to look, which models, and their order");
		this.filtersButton.addActionListener(e -> this.showSearchOptions(this.filtersButton.isSelected()));
		this.showFiltersChanged(SearchOptions.defaults());
		JPanel searchRow = new JPanel(new BorderLayout(6, 0));
		searchRow.setOpaque(false);
		searchRow.add(this.searchField, BorderLayout.CENTER);
		searchRow.add(this.filtersButton, BorderLayout.EAST);

		this.modelsArea.setOpaque(false);
		// headed as Start is
		JPanel openSection = new JPanel(new BorderLayout(0, 6));
		openSection.setOpaque(false);
		openSection.add(WelcomePanel.heading("Open existing Model"), BorderLayout.NORTH);
		openSection.add(searchRow, BorderLayout.CENTER);
		this.modelsArea.add(openSection, BorderLayout.NORTH);
		this.modelsArea.add(this.modelTabs, BorderLayout.CENTER);
		this.modelsOrBackdrop.setName("WelcomeModelsOrBackdrop");
		this.modelsOrBackdrop.setOpaque(false);
		this.modelsOrBackdrop.add(this.modelsArea, MODELS_CARD);
		this.modelsOrBackdrop.add(this.backdrop, BACKDROP_CARD);
		this.showModels(false); // until someone logs in
		return this.modelsOrBackdrop;
	}

	/**
	 * In the models' place until they're there: VCell's logo, faded, in the middle; while connecting, the loading wheel
	 * turning over it.
	 */
	private final class ModelsBackdrop extends JPanel { // a panel, for its accessible context (a bare JComponent has none)
		private static final float LOGO_ALPHA = 0.18f;
		private final LoadingWheel wheel = new LoadingWheel(WelcomePanel.this.logoIcon.getIconWidth());
		private final Timer turns = this.wheel.animate(this);
		private boolean loading = false;

		ModelsBackdrop() {
			this.setName("WelcomeBackdrop");
			this.setOpaque(false);
			this.getAccessibleContext().setAccessibleName("VCell");
		}

		void setLoading(boolean loading) {
			if (loading == this.loading) return;
			this.loading = loading;
			this.getAccessibleContext().setAccessibleName(loading ? "Connecting" : "VCell");
			if (loading) this.turns.start();
			else this.turns.stop();
			this.repaint();
		}

		@Override
		protected void paintComponent(Graphics g) {
			Icon logo = WelcomePanel.this.logoIcon;
			int x = (this.getWidth() - logo.getIconWidth()) / 2, y = (this.getHeight() - logo.getIconHeight()) / 2;
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, LOGO_ALPHA));
			logo.paintIcon(this, g2, x, y);
			g2.dispose();
			if (this.loading) this.wheel.paintIcon(this, g, (this.getWidth() - this.wheel.getIconWidth()) / 2, (this.getHeight() - this.wheel.getIconHeight()) / 2);
		}
	}

	// Each tab shows only the models the search (and its options) matches
	private void search() {
		this.searchPause.stop();
		String text = this.searchField.getText();
		SearchOptions options = this.searchOptions.getOptions();
		this.recentModels.setSearch(text, options);
		this.databaseModels.setSearch(text, options);
		this.bioModelsNetPanel.setSearchText(text); // by name and ID only: none of the filters apply to it
		this.showFiltersChanged(options);
	}

	// On the BMDB tab, the note on how it's searched, and the filters (none of which apply to it) disabled
	private void showFiltersForTab() {
		boolean bioModelsDatabase = this.modelTabs.getSelectedComponent() == this.bioModelsNetPanel;
		this.searchOptions.setNoteShown(bioModelsDatabase);
		this.searchOptions.setNoneApply(bioModelsDatabase ? "Not for BMDB, which is searched by its models' names and IDs only" : null);
	}

	// The search options in the header's place, or the header back. They're taller than the header: the window grows by
	// the difference at its top, so the options open upward and the lists keep their room; it shrinks back after.
	private void showSearchOptions(boolean shown) {
		if (shown == (this.searchOptions.getParent() == this.headerArea)) return;
		this.filtersButton.setSelected(shown);
		Window window = SwingUtilities.getWindowAncestor(this);
		int extra = shown ? Math.max(0, this.searchOptions.getPreferredSize().height - this.headerSection.getHeight()) : 0;
		this.headerArea.removeAll();
		this.headerArea.add(shown ? this.searchOptions : this.headerSection, BorderLayout.CENTER);
		this.showFiltersChanged(this.searchOptions.getOptions());
		if (null != window && window.isShowing() && shown && 0 != extra) {
			Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			int top = Math.max(screen.y, window.getY() - extra); // no room above: it grows down instead
			this.optionsRise = window.getY() - top;
			int heightBefore = window.getHeight();
			window.setBounds(window.getX(), top, window.getWidth(), window.getHeight() + extra);
			WelcomePanel.fitToScreen(window);
			this.optionsGrowth = window.getHeight() - heightBefore;
		} else if (null != window && window.isShowing() && !shown && 0 != this.optionsGrowth) { // undo just that
			window.setBounds(window.getX(), window.getY() + this.optionsRise, window.getWidth(), window.getHeight() - this.optionsGrowth);
			this.optionsGrowth = 0;
			this.optionsRise = 0;
		}
		this.headerArea.revalidate();
		this.headerArea.repaint();
	}

	// The Filters button says how many options narrow the search, so a narrowed search is never invisible; and which
	// way it opens (the options open upward)
	private void showFiltersChanged(SearchOptions options) {
		int changed = options.changedCount();
		this.filtersButton.setText("Filters" + (changed > 0 ? " (" + changed + ")" : "") + (this.filtersButton.isSelected() ? " \u25BE" : " \u25B4"));
	}

	/** A text field that says what it searches while it's empty. */
	static final class SearchField extends JTextField { // also the model picker's
		private final String hint;

		SearchField(String hint) {
			this.hint = hint;
			this.getAccessibleContext().setAccessibleName(hint);
		}

		@Override
		protected void paintComponent(Graphics g) {
			super.paintComponent(g);
			if (!this.getText().isEmpty()) return;
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g2.setColor(VCellColors.getDimForeground());
			g2.setFont(this.getFont());
			Insets insets = this.getInsets();
			FontMetrics metrics = g2.getFontMetrics();
			int baseline = insets.top + (this.getHeight() - insets.top - insets.bottom - metrics.getHeight()) / 2 + metrics.getAscent();
			g2.drawString(this.hint, insets.left + 2, baseline);
			g2.dispose();
		}
	}

	// Whether the window stays open after a model opens, whether lists are compact, and whether VCell works offline; at
	// their right, once connected, the Model Explorer
	private JComponent createFooter() {
		this.keepOpen.setName("WelcomeKeepOpen");
		this.keepOpen.setSelected(WelcomeWindowManager.isKeptOpen());
		this.keepOpen.addActionListener(e -> WelcomeWindowManager.setKeptOpen(this.keepOpen.isSelected()));
		this.workOffline.setName("WelcomeWorkOffline");
		this.workOffline.setSelected(this.manager.isWorkingOfflineChosen());
		this.workOffline.addActionListener(e -> this.manager.setWorkingOffline(this.workOffline.isSelected()));
		this.oneLine.setName("WelcomeOneLine");
		this.oneLine.setSelected(WelcomeWindowManager.isOneLine());
		this.showOnOneLine(this.oneLine.isSelected());
		this.oneLine.addActionListener(e -> {
			WelcomeWindowManager.setOneLine(this.oneLine.isSelected());
			this.showOnOneLine(this.oneLine.isSelected());
		});

		this.exploreButton.setName("WelcomeModelExplorer");
		this.exploreButton.setToolTipText("Opens the Model Explorer: the database's models in folders, with each one's details");
		this.exploreButton.addActionListener(e -> this.manager.showModelExplorer(null));

		JButton learn = new JButton("Learn How to Use VCell");
		learn.setName("WelcomeLearn");
		learn.setToolTipText("Opens VCell's help at its introduction");
		learn.addActionListener(e -> HelpViewer.showHelp(HelpIds.INTRODUCTION));

		// the checkboxes at the left; at the right, Learn How to Use VCell above the Model Explorer (once connected),
		// as wide as each other, the lower level with the last checkbox
		JPanel footer = new JPanel(new GridBagLayout());
		footer.setOpaque(false);
		JPanel checkboxes = new JPanel();
		checkboxes.setLayout(new BoxLayout(checkboxes, BoxLayout.Y_AXIS));
		checkboxes.setOpaque(false);
		checkboxes.add(WelcomePanel.withHelp(this.keepOpen, "keeping this window open",
				"When selected, keeps this Welcome Window open even after loading a model", null));
		checkboxes.add(WelcomePanel.withHelp(this.oneLine, "compact mode",
				"When selected, entries in the above model chooser will take up less space", null));
		checkboxes.add(WelcomePanel.withHelp(this.workOffline, "working offline",
				"When selected, VCell will not attempt to connect to the VCell Servers.<br><b>WARNING:</b> Some VCell features will not be available in this mode.",
				HelpIds.LOGIN));
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.weightx = 1;
		constraints.anchor = GridBagConstraints.LAST_LINE_START;
		footer.add(checkboxes, constraints);
		JPanel buttons = new JPanel(new GridBagLayout()); // a column: what is hidden takes no room
		buttons.setOpaque(false);
		GridBagConstraints inColumn = new GridBagConstraints();
		inColumn.gridx = 0;
		inColumn.fill = GridBagConstraints.HORIZONTAL;
		inColumn.insets = new Insets(0, 0, 6, 0);
		buttons.add(learn, inColumn);
		inColumn.insets = new Insets(0, 0, 0, 0);
		buttons.add(this.exploreButton, inColumn);
		constraints.gridx = 1;
		constraints.weightx = 0;
		constraints.anchor = GridBagConstraints.LAST_LINE_END;
		footer.add(buttons, constraints);
		return footer;
	}

	// a checkbox, and beside it a "?" that explains it (and opens a help page, if given one)
	private static JComponent withHelp(JCheckBox checkBox, String subject, String explanation, String pageId) {
		HelpButton help = new HelpButton(checkBox.getName() + "Help", subject);
		help.setExplanation("<html>" + explanation + "</html>");
		if (null != pageId) help.setPage(pageId);
		help.setLeadingGap(4);
		JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
		row.setOpaque(false);
		row.add(checkBox);
		row.add(help);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		return row;
	}

	// every list of models, the Tutorials' included, one line or two to a model
	private void showOnOneLine(boolean oneLine) {
		this.recentModels.setOneLine(oneLine);
		this.databaseModels.setOneLine(oneLine);
	}

	private static JComponent section(String title, JComponent content) {
		JPanel section = new JPanel(new BorderLayout(0, 6));
		section.setOpaque(false);
		section.add(WelcomePanel.heading(title), BorderLayout.NORTH);
		section.add(content, BorderLayout.CENTER);
		return section;
	}

	private static JLabel heading(String text) {
		return GuiUtils.createBoldJLabel(text);
	}
}
