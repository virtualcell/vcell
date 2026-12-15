package cbit.vcell.client.desktop;

import cbit.vcell.client.ChildWindowManager;
import cbit.vcell.client.TopLevelWindowManager;
import cbit.vcell.client.WelcomeWindowManager;
import cbit.vcell.client.WelcomeWindowManager.NewModel;
import cbit.vcell.client.laf.AppearanceMenus;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.desktop.BackgroundSignIn;
import org.vcell.api.server.ConnectionStatus;
import org.vcell.client.logicalwindow.LWTopFrame;
import org.vcell.util.gui.VCellIcons;

import org.vcell.documentation.HelpContext;
import javax.swing.*;
import java.awt.*;

/** The welcome window's frame: the welcome panel, a File menu for new models, and the Window menu. */
@SuppressWarnings("serial")
public class WelcomeWindow extends LWTopFrame implements TopLevelWindow {
	private final WelcomeWindowManager manager;
	private final ChildWindowManager childWindowManager;
	// the model windows' status bar, split: the connection (as a greeting) at the panel's top right, notices and memory
	// in a footer
	private final ConnectionGreeting greeting = new ConnectionGreeting();
	private final MemoryBar memoryBar = new MemoryBar();
	private ConnectionStatus connectionStatus = null; // as last shown
	private boolean signingIn = false; // while VCell signs in again as it starts, waiting for the browser

	public WelcomeWindow(WelcomeWindowManager manager) {
		super();
		this.manager = manager;
		this.setName("WelcomeWindow");
		this.setTitle("Welcome to Virtual Cell \u2014 Version " + DocumentWindowAboutBox.getVERSION_NO() + " (build " + DocumentWindowAboutBox.getBUILD_NO() + ")");
		this.setIconImage(VCellIcons.getJFrameImageIcon());
		// closing goes to the request manager, which hides it, or quits VCell if no other window is open
		this.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
		this.getContentPane().add(this.createFooter(), BorderLayout.SOUTH);
		WelcomePanel panel = (WelcomePanel) manager.getComponent();
		this.getContentPane().add(panel.createWindowContent(), BorderLayout.CENTER); // with the model details strip at its right
		panel.placeConnection(this.greeting);
		this.setJMenuBar(this.createMenuBar());
		this.childWindowManager = new ChildWindowManager(this);
		BackgroundSignIn.addWaitingListener(signIn -> { // on the event thread
			this.signingIn = null != signIn;
			this.showGreeting();
		});
	}

	// The notices' sign at the left (the most severe, while there are any: the version mismatch, the administrators'
	// notice); the memory in use at the right, as in a model window's status bar; a line over them
	private JComponent createFooter() {
		AdminNotice.check();
		JPanel footer = new JPanel(new GridBagLayout());
		footer.setName("WelcomeStatusFooter");
		Color line = UIManager.getColor("Separator.foreground");
		footer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, null == line ? Color.lightGray : line));
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridy = 0;
		constraints.weighty = 1;
		constraints.fill = GridBagConstraints.VERTICAL;
		constraints.insets = new Insets(4, 4, 4, 4);
		footer.add(new NoticeIndicator("WelcomeNotices"), constraints);
		constraints.weightx = 1; // the spare width
		footer.add(Box.createHorizontalGlue(), constraints);
		constraints.weightx = 0;
		footer.add(this.memoryBar, constraints);
		return footer;
	}

	private JMenuBar createMenuBar() {
		JMenu file = new JMenu("File");
		file.setName("WelcomeFileMenu");
		JMenu newMathModel = new JMenu("New MathModel");
		for (NewModel kind : NewModel.values()) {
			JMenuItem item = new JMenuItem(kind.label);
			item.addActionListener(e -> this.manager.newModel(kind));
			if (NewModel.BIOMODEL == kind) file.add(item);
			else newMathModel.add(item);
		}
		file.add(newMathModel);
		JMenuItem importFile = new JMenuItem("Import File...");
		importFile.setName("WelcomeImportFile");
		importFile.addActionListener(e -> this.manager.importModel());
		file.add(importFile);
		file.addSeparator();
		JMenuItem exit = new JMenuItem("Exit");
		exit.addActionListener(e -> this.manager.getRequestManager().exitApplication());
		file.add(exit);
		JMenuBar menuBar = new JMenuBar();
		menuBar.add(file);
		menuBar.add(createWindowMenu(true, AppearanceMenus.create(this))); // the theme and font, as a model window has
		menuBar.add(HelpContext.createHelpMenu()); // VCell Help opens the introduction, as Learn How to Use VCell
		return menuBar;
	}

	// as the request manager decides: with no other window showing, closing the welcome window quits
	@Override
	public boolean closingQuits() {
		return LWTopFrame.liveWindows().allMatch(window -> window.get() == this);
	}

	@Override
	public String menuDescription() {
		return "Welcome";
	}

	@Override
	public TopLevelWindowManager getTopLevelWindowManager() {
		return this.manager;
	}

	@Override
	public void updateConnectionStatus(ConnectionStatus connectionStatus) {
		this.manager.updateConnectionStatus(connectionStatus);
		this.connectionStatus = connectionStatus;
		this.showGreeting();
	}

	// who is signed in, or the connection's state; "Signing in..." while waiting for the browser, offline till then
	private void showGreeting() {
		DocumentManager documentManager = this.manager.getRequestManager().getDocumentManager();
		this.greeting.showGreeting(this.connectionStatus, null != documentManager && documentManager.isSignedIn(), this.manager.isWorkingOfflineChosen());
		boolean notConnected = null == this.connectionStatus || ConnectionStatus.NOT_CONNECTED == this.connectionStatus.getStatus();
		if (this.signingIn && notConnected) this.greeting.setText("Signing in...");
	}

	@Override
	public void updateMemoryStatus(long freeBytes, long totalBytes) {
		this.memoryBar.setUsage(freeBytes, totalBytes);
	}

	@Override
	public void updateWhileInitializing(int i) {
		// the panel's loading wheel turns while connecting
	}

	@Override
	public ChildWindowManager getChildWindowManager() {
		return this.childWindowManager;
	}
}
