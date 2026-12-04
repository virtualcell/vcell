/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.client;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;

import javax.swing.JFrame;
import javax.swing.RootPaneContainer;

import org.vcell.client.logicalwindow.LWTopFrame;
import org.vcell.util.gui.GeneralGuiUtils;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.gui.GlassPane;
import org.vcell.util.gui.VCellIcons;

import cbit.vcell.client.desktop.DocumentWindow;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.client.desktop.WelcomePanel;
import cbit.vcell.client.desktop.WelcomeWindow;
import cbit.vcell.client.desktop.DocumentWindowAboutBox;
import cbit.vcell.client.desktop.TestingFrameworkWindow;
import cbit.vcell.client.desktop.TestingFrameworkWindowPanel;
import cbit.vcell.client.desktop.TopLevelWindow;
import org.vcell.api.server.ConnectionStatus;
import cbit.vcell.client.server.SimStatusListener;
import cbit.vcell.desktop.VCDocumentDbTreeModel;
import cbit.vcell.field.gui.FieldDataGUIPanel;
import cbit.vcell.field.gui.FieldDataWindow;
/**
 * Insert the type's description here.
 * Creation date: (5/24/2004 10:58:42 AM)
 * @author: Ion Moraru
 */
public class ClientMDIManager implements MDIManager {
	private static final Dimension JFRAME_SIZE = new Dimension(1280, 720); //HD 720p default
	public final static String DATABASE_WINDOW_ID = "DatabaseWindow";
	public final static String TESTING_FRAMEWORK_WINDOW_ID = "TestingFrameworkWindow";
//	public final static String BIONETGEN_WINDOW_ID = "BioNetGenWindow";
	public final static String FIELDDATA_WINDOW_ID = "FieldDataWindow";
	public final static String WELCOME_WINDOW_ID = "WelcomeWindow";
	public final static String MODEL_EXPLORER_WINDOW_ID = "ModelExplorerWindow";
	private cbit.vcell.client.desktop.ModelExplorerWindow modelExplorerWindow = null; // made the first time it is asked for
	private static interface Creator {
		void create( );
	}
	private RequestManager requestManager = null;
	private Map<String, TopLevelWindow> windowsHash = new HashMap<String, TopLevelWindow>();
	private Map<String, TopLevelWindowManager> managersHash = new HashMap<String, TopLevelWindowManager>();
	private Map<String,Creator> creators = new HashMap<>();
	private int numCreatedDocumentWindows = 0;
	private javax.swing.Timer welcomeHideTimer = null; // see hideWelcomeWindowWhenTasksAreDone

	private WindowAdapter windowListener = new WindowAdapter() {
		public void windowClosing(WindowEvent e) {
			getRequestManager().closeWindow(((TopLevelWindow)e.getWindow()).getTopLevelWindowManager().getManagerID(), true);
		}
	};

/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 10:59:51 AM)
 * @param requestManager cbit.vcell.client.RequestManager
 */
public ClientMDIManager(RequestManager requestManager) {
	setRequestManager(requestManager);
	// a window other than a model window or the welcome window (help, the Model Explorer, a tool) closing may leave
	// nothing showing; hidden or disposed, it is hidden first
	Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
		if (event.getID() != ComponentEvent.COMPONENT_HIDDEN || !(event.getSource() instanceof LWTopFrame window)) return;
		if (window instanceof DocumentWindow || window instanceof WelcomeWindow) return;
		if (this.getRequestManager() instanceof ClientRequestManager clientRequestManager) clientRequestManager.afterOtherWindowClosed();
	}, AWTEvent.COMPONENT_EVENT_MASK);
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:45:55 PM)
 * @param windowID java.lang.String
 */
public JFrame blockWindow(final String windowID) {
	if (haveWindow(windowID)) {
		JFrame f = (JFrame)getWindowsHash().get(windowID);
		return (JFrame)blockWindow(f);
	}
	return null;
}

public static Window blockWindow(Component component) {
	Window window = (Window) GeneralGuiUtils.findTypeParentOfComponent(component, Window.class);
	if (!(window instanceof RootPaneContainer rpc)) return window;
	GlassPane glass = new GlassPane(true);
	rpc.setGlassPane(glass);
	glass.setVisible(true);
	return window;
}

/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:20:58 AM)
 * @param windowID java.lang.String
 */
public long closeWindow(String windowID) {
	if (haveWindow(windowID)) {
		JFrame window = (JFrame)getWindowsHash().get(windowID);
		if (window.isShowing()) {
			TopLevelWindowManager manager = (TopLevelWindowManager)getManagersHash().get(windowID);
			if (((TopLevelWindowManager)getManagersHash().get(windowID)).isRecyclable()) {
				// just hide the window
				window.setVisible(false);
			} else {
				// dispose both window and manager
				getManagersHash().remove(windowID);
				getWindowsHash().remove(windowID);
				if (manager instanceof DocumentWindowManager || manager instanceof TestingFrameworkWindowManager) {
					getRequestManager().getAsynchMessageManager().removeSimStatusListener((SimStatusListener)manager);
					getRequestManager().getAsynchMessageManager().removeExportListener((cbit.rmi.event.ExportListener)manager);
					getRequestManager().getAsynchMessageManager().removeDataJobListener((cbit.rmi.event.DataJobListener)manager);
				}
				window.removeWindowListener(windowListener);
				window.dispose();
			}
		}
	}
	// others need to know... (e.g. last window was closed)
	return this.numberOfDocumentWindowsShowing();
}

/**
 * @return the number of model windows showing (or minimized). Help, the Model Explorer, tool windows and the welcome
 * window don't count: closing the last model window brings back the welcome window, whatever else is open.
 */
public long numberOfDocumentWindowsShowing() {
	return this.getManagersHash().entrySet().stream()
			.filter(entry -> entry.getValue() instanceof DocumentWindowManager)
			.filter(entry -> this.getWindowsHash().get(entry.getKey()) instanceof Window window && window.isVisible())
			.count();
}

/** @return whether any of VCell's top-level windows (model, welcome, help, Model Explorer, tool) is showing or minimized */
public boolean isAnyWindowShowing() {
	return LWTopFrame.liveWindows().findAny().isPresent();
}

/**
 * Insert the method's description here.
 * Creation date: (5/27/2006 4:10:10 PM)
 * @return java.lang.String
 * @param vcDocument org.vcell.util.document.VCDocument
 * @param loginUser org.vcell.util.document.User
 */
public static String createCanonicalTitle(VCDocument vcDocument, User loginUser) {

	Version version = vcDocument.getVersion();
	VCDocumentType docType = vcDocument.getDocumentType();
	String docName = (version != null?version.getName():(vcDocument.getName()==null?"NoName":vcDocument.getName()+" (NoVersion)"));
	if(version != null && version.getOwner() != null && loginUser != null) {
		User owner = version.getOwner();
		if(docName.contains(VCDocumentDbTreeModel.ModelBricksNameSeparator) 
			&& owner.getName().contentEquals(VCDocumentDbTreeModel.USER_modelBricks) 
			&& !loginUser.getName().contentEquals(VCDocumentDbTreeModel.USER_modelBricks)) {
			docName = docName.substring(docName.indexOf(VCDocumentDbTreeModel.ModelBricksNameSeparator) + VCDocumentDbTreeModel.ModelBricksNameSeparator.length());
		}
	}
	java.util.Date docDate = (version != null?version.getDate():null);
	VersionFlag versionFlag = (version != null?version.getFlag():null);
	String title =
		(versionFlag != null && versionFlag.compareEqual(VersionFlag.Archived)? "("+CurateSpec.CURATE_TYPE_STATES[CurateSpec.ARCHIVE]+") ":"")+
		(versionFlag != null && versionFlag.compareEqual(VersionFlag.Published)?"("+CurateSpec.CURATE_TYPE_STATES[CurateSpec.PUBLISH]+") ":"")+
		(docType == VCDocumentType.BIOMODEL_DOC?"BIOMODEL: ":"")+
		(docType == VCDocumentType.MATHMODEL_DOC?"MATHMODEL: ":"")+
		(docType == VCDocumentType.GEOMETRY_DOC?"GEOMETRY: ":"")+
		docName+" "+
		"("+(docDate != null?docDate.toString():"NoDate")+")";
	title +=  " -- VCell " + DocumentWindowAboutBox.getVERSION_NO() + " (build " + DocumentWindowAboutBox.getBUILD_NO() + ")";
	return title;
}


/**
 * Insert the method's description here.
 * Creation date: (5/5/2004 9:07:12 PM)
 */
private DocumentWindow createDocumentWindow() {
	DocumentWindow documentWindow = new DocumentWindow();
	// stagger 90% screen size windows
	documentWindow.setSize(JFRAME_SIZE);
	GeneralGuiUtils.centerOnScreen(documentWindow);
	Point p = documentWindow.getLocation();
	int numDocWindow = Math.max(0, getWindowsHash().size() - 3);
	Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
	int offset = 20;
	int newX = p.x + offset * numDocWindow;
	int newY = p.y + offset * numDocWindow;
	if (newX < screenSize.width && newY < screenSize.height) {
		documentWindow.setLocation(newX, newY);
	}
//	if (getNewlyCreatedDesktops() == 0) {
//		// first window
//		// cbit.util.BeanUtils.attemptMaximize(documentWindow);
//	}
	return documentWindow;
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:20:58 AM)
 * @param windowManager cbit.vcell.client.DocumentWindowManager
 */
public DocumentWindow createNewDocumentWindow(final DocumentWindowManager windowManager) {
	// used for opening new document windows
	// assumes caller checked for having this document already open

	// keep track of things
	String windowID = windowManager.getManagerID();
	if(getWindowsHash().containsKey(windowID) || getManagersHash().containsKey(windowID)) {
		if(getManagersHash().get(windowID) instanceof DocumentWindowManager) {
			VCDocument vcDoc = ((DocumentWindowManager)getManagersHash().get(windowID)).getVCDocument();
			throw new RuntimeException(vcDoc.getDocumentType().name()+" already open for documentID="+windowID+" '"+vcDoc.getName()+
				"', This can happen when importing a model from a local .vcml file that was exported from a model that is currently open on the desktop (Can't have 2 models open with the same id).");			
		}else {
			throw new RuntimeException(getManagersHash().get(windowID).getClass().getName()+" window="+getWindowsHash().containsKey(windowID)+" manager="+getManagersHash().containsKey(windowID)+" already exists for ID="+windowID);
		}
	}
	// make the window
	DocumentWindow documentWindow = createDocumentWindow();
	documentWindow.setWorkArea(windowManager.getComponent());

	getWindowsHash().put(windowID, documentWindow);
	getManagersHash().put(windowID, windowManager);
	// wire manager to events
	getRequestManager().getAsynchMessageManager().addSimStatusListener(windowManager);
	getRequestManager().getAsynchMessageManager().addExportListener(windowManager);
	getRequestManager().getAsynchMessageManager().addDataJobListener(windowManager);
	// get the window ready
	setCanonicalTitle(windowID);
	documentWindow.setWindowManager(windowManager);
	documentWindow.addWindowListener(windowListener); // listen for event when user clicks window close button and send request to manager
	setNewlyCreatedDesktops(getNumCreatedDocumentWindows() + 1);
	getRequestManager().updateStatusNow(); // initialize status bar with current status (also syncs all other windows)
	// done
	documentWindow.setVisible(true);
	// a model opened or created from the welcome window takes its place, unless the user keeps it open
	if (isWelcomeWindowShowing() && !WelcomeWindowManager.isKeptOpen()) hideWelcomeWindowWhenTasksAreDone();
	// the work area is only inside a realized window now, which is what any child
	// window of this document needs in order to attach itself
	windowManager.documentWindowShown();
	return documentWindow;
}


/** Shows the welcome window, making it the first time. */
public void showWelcomeWindow() {
	if (!getWindowsHash().containsKey(WELCOME_WINDOW_ID)) {
		WelcomeWindowManager welcomeWindowManager = new WelcomeWindowManager(getRequestManager());
		WelcomeWindow welcomeWindow = new WelcomeWindow(welcomeWindowManager);
		getWindowsHash().put(WELCOME_WINDOW_ID, welcomeWindow);
		getManagersHash().put(WELCOME_WINDOW_ID, welcomeWindowManager);
		welcomeWindow.addWindowListener(windowListener); // closing goes to the request manager
		welcomeWindowManager.updateConnectionStatus(getRequestManager().getConnectionStatus());
		// as tall as it needs, and centered as it is once logged in; it packs again as the model tabs come and go
		((WelcomePanel) welcomeWindowManager.getComponent()).packAndCenter();
	}
	if (null != this.welcomeHideTimer) this.welcomeHideTimer.stop(); // asked for again: a model opened earlier no longer takes its place
	this.welcomeHideTimer = null;
	showWindow(WELCOME_WINDOW_ID);
	((Window) getWindowsHash().get(WELCOME_WINDOW_ID)).toFront();
}

// Once the tasks that opened the model are done and their progress dialog has closed: it belongs to the welcome window,
// and hidden with it rather than closed, it would come back with it later, frozen. One wait at a time: showing the
// welcome window again ends it, and so does the last model window closing.
private void hideWelcomeWindowWhenTasksAreDone() {
	Window welcome = (Window) getWindowsHash().get(WELCOME_WINDOW_ID);
	if (null != this.welcomeHideTimer) this.welcomeHideTimer.stop();
	javax.swing.Timer timer = new javax.swing.Timer(200, null);
	timer.addActionListener(e -> {
		if (this.numberOfDocumentWindowsShowing() == 0) { // the model it made way for has closed (or never opened)
			timer.stop();
			return;
		}
		if (ClientTaskDispatcher.hasOutstandingTasks()) return;
		for (Window owned : welcome.getOwnedWindows()) {
			if (owned.isVisible()) return;
		}
		timer.stop();
		if (welcome.isShowing() && !WelcomeWindowManager.isKeptOpen()) welcome.setVisible(false);
	});
	this.welcomeHideTimer = timer;
	timer.start();
}

/**
 * Shows the Model Explorer, making it the first time, and selects this model in it (if given one: a model window's, or one
 * right-clicked in the welcome window).
 * @return the Model Explorer's manager
 */
public ModelExplorerWindowManager showModelExplorer(org.vcell.util.document.VCDocumentInfo model) {
	boolean wasShowing = null != modelExplorerWindow && modelExplorerWindow.isShowing();
	if (modelExplorerWindow == null) {
		ModelExplorerWindowManager manager = new ModelExplorerWindowManager(getRequestManager());
		modelExplorerWindow = new cbit.vcell.client.desktop.ModelExplorerWindow(manager);
		manager.updateConnectionStatus(getRequestManager().getConnectionStatus());
	}
	modelExplorerWindow.setState(Frame.NORMAL);
	modelExplorerWindow.setVisible(true);
	modelExplorerWindow.toFront();
	// open, it keeps what's expanded; shown again, it starts over, as shallow as it can be
	if (wasShowing) modelExplorerWindow.getManager().showModel(model);
	else modelExplorerWindow.getManager().startOver(model);
	return modelExplorerWindow.getManager();
}

public boolean isWelcomeWindowShowing() {
	TopLevelWindow welcome = getWindowsHash().get(WELCOME_WINDOW_ID);
	return welcome instanceof Window window && window.isShowing();
}

/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 12:55:28 PM)
 */
void createRecyclableWindows() {
	// we make'em only once, during application initialization sequence; happens before first connection attempt
	/* database window */
	if (! getWindowsHash().containsKey(DATABASE_WINDOW_ID)) {
		// make the manager
		DatabaseWindowManager windowManager = new DatabaseWindowManager(null, getRequestManager());
		// keep track of things
		getManagersHash().put(DATABASE_WINDOW_ID, windowManager);
	}
	creators.put(TESTING_FRAMEWORK_WINDOW_ID, this::createTestingFramework);
//	creators.put(BIONETGEN_WINDOW_ID,this::createBioNetGen);
	creators.put(FIELDDATA_WINDOW_ID,this::createFieldData);
}

private void createTestingFramework( ) {

	if (! getWindowsHash().containsKey(TESTING_FRAMEWORK_WINDOW_ID) /*&& currentUser!=null && currentUser.isTestAccount()*/) {
		// make the window
		TestingFrameworkWindow testingFrameworkWindow = new TestingFrameworkWindow();
		TestingFrameworkWindowPanel testingFrameworkWindowPanel = new TestingFrameworkWindowPanel();
		testingFrameworkWindow.setWorkArea(testingFrameworkWindowPanel);
		testingFrameworkWindow.setSize(JFRAME_SIZE);
		testingFrameworkWindow.setIconImage(VCellIcons.getJFrameImageIcon());
		GeneralGuiUtils.centerOnScreen(testingFrameworkWindow);
		// make the manager
		TestingFrameworkWindowManager windowManager = new TestingFrameworkWindowManager(testingFrameworkWindowPanel, getRequestManager());
		// keep track of things
		getWindowsHash().put(TESTING_FRAMEWORK_WINDOW_ID, testingFrameworkWindow);
		getManagersHash().put(TESTING_FRAMEWORK_WINDOW_ID, windowManager);
		// get window ready
		setCanonicalTitle(TESTING_FRAMEWORK_WINDOW_ID);
		testingFrameworkWindow.setTestingFrameworkWindowManager(windowManager);
		testingFrameworkWindowPanel.setTestingFrameworkWindowManager(windowManager);
		blockWindow(TESTING_FRAMEWORK_WINDOW_ID);

		// wiring up export and simStatus listener to update viewing simulations
		getRequestManager().getAsynchMessageManager().addSimStatusListener(windowManager);
		getRequestManager().getAsynchMessageManager().addExportListener(windowManager);
		getRequestManager().getAsynchMessageManager().addDataJobListener(windowManager);

		// listen for event when user clicks window close button
		testingFrameworkWindow.addWindowListener(windowListener);
	}
}
//private void createBioNetGen( ) {
//
//	if (! getWindowsHash().containsKey(BIONETGEN_WINDOW_ID) ) {
//		// make the window
//		BNGWindow bngWindow = new BNGWindow();
//		cbit.vcell.client.bionetgen.BNGOutputPanel bngOutputPanel = new cbit.vcell.client.bionetgen.BNGOutputPanel();
//		bngWindow.setWorkArea(bngOutputPanel);
//		bngWindow.setSize(JFRAME_SIZE);
//		bngWindow.setIconImage(VCellIcons.getJFrameImageIcon());
//		GeneralGuiUtils.centerOnScreen(bngWindow);
//		// make the manager
//		BNGWindowManager windowManager = new BNGWindowManager(bngOutputPanel, getRequestManager());
//		// keep track of things
//		getWindowsHash().put(BIONETGEN_WINDOW_ID, bngWindow);
//		getManagersHash().put(BIONETGEN_WINDOW_ID, windowManager);
//		// get window ready
//		setCanonicalTitle(BIONETGEN_WINDOW_ID);
//		// set bngService for bngOutputPanel - thro' clientServerManager or separate manager for bionetgen?
//		bngWindow.setBngWindowManager(windowManager);
//		bngOutputPanel.setBngWindowManager(windowManager);
//		//		blockWindow(BIONETGEN_WINDOW_ID);
//
//		// listen for event when user clicks window close button
//		bngWindow.addWindowListener(windowListener);
//	}
//}

private void createFieldData( ) {
	if (! getWindowsHash().containsKey(FIELDDATA_WINDOW_ID) ) {
		// make the window
		FieldDataWindow fieldDataWindow = new FieldDataWindow();
		FieldDataGUIPanel fieldDataGUIPanel = new FieldDataGUIPanel();
		fieldDataWindow.setWorkArea(fieldDataGUIPanel);
		fieldDataWindow.pack();
		fieldDataWindow.setIconImage(VCellIcons.getJFrameImageIcon());
		GeneralGuiUtils.centerOnScreen(fieldDataWindow);
		// make the manager
		FieldDataWindowManager fieldDataWindowManager =
				new FieldDataWindowManager(fieldDataGUIPanel,getRequestManager());
		// keep track of things
		getWindowsHash().put(FIELDDATA_WINDOW_ID, fieldDataWindow);
		getManagersHash().put(FIELDDATA_WINDOW_ID, fieldDataWindowManager);
		// get window ready
		setCanonicalTitle(FIELDDATA_WINDOW_ID);
		fieldDataWindow.setFieldDataWindowManager(fieldDataWindowManager);
		fieldDataGUIPanel.setFieldDataWindowManager(fieldDataWindowManager);
		blockWindow(FIELDDATA_WINDOW_ID);
		// listen for event when user clicks window close button
		fieldDataWindow.addWindowListener(windowListener);
	}
}

/**
 * lazily get window from hash; build recyclable window on demand
 * @param key not null
 * @return existing window, or new recyclable window, or null
 */
public TopLevelWindow getWindow(String key) {
	TopLevelWindow w = windowsHash.get(key);
	if (w != null) {
		return w;
	}
	Creator c = creators.get(key);
	if (c != null) {
		c.create();
	}

	return windowsHash.get(key);
}
///**
// * Insert the method's description here.
// * Creation date: (5/24/2004 8:57:53 PM)
// * @return cbit.vcell.client.desktop.DatabaseWindowManager
// */
//public BNGWindowManager getBNGWindowManager() {
//	return (BNGWindowManager)getWindowManager(BIONETGEN_WINDOW_ID);
//}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 8:57:53 PM)
 * @return cbit.vcell.client.desktop.DatabaseWindowManager
 */
public DatabaseWindowManager getDatabaseWindowManager() {
	return (DatabaseWindowManager)getWindowManager(DATABASE_WINDOW_ID);
}


public FieldDataWindowManager getFieldDataWindowManager() {
	return (FieldDataWindowManager)getWindowManager(FIELDDATA_WINDOW_ID);
}
/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 12:48:08 PM)
 * @return java.util.Hashtable
 */
private Map<String, TopLevelWindowManager> getManagersHash() {
	return managersHash;
}


/**
 * Return the value of the field newlyCreatedDesktops
 */
public int getNumCreatedDocumentWindows() {
	return numCreatedDocumentWindows;
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:13:23 AM)
 * @return cbit.vcell.client.RequestManager
 */
private RequestManager getRequestManager() {
	return requestManager;
}


/**
 * @return TestingFrameworkWindowManager if it's been created, null if it hasn't
 */
public TestingFrameworkWindowManager getTestingFrameworkWindowManager() {
	return (TestingFrameworkWindowManager) managersHash.get(TESTING_FRAMEWORK_WINDOW_ID);
}


/**
 * lazily get / create TopLevelWindowManager
 * @return existing or new window manager
 */
public TopLevelWindowManager getWindowManager(java.lang.String windowID) {
	TopLevelWindowManager tlwm = managersHash.get(windowID);
	if (tlwm != null) {
		return tlwm;
	}
	Creator c = creators.get(windowID);
	if (c != null) {
		c.create();
	}
	return managersHash.get(windowID);
}


/**
 * @return unmodifiable collection of managers
 */
public Collection<TopLevelWindowManager> getWindowManagers( ) {
	return Collections.unmodifiableCollection(managersHash.values());

}

/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:21:31 AM)
 * @return java.util.Hashtable
 */
private Map<String, TopLevelWindow> getWindowsHash() {
	return windowsHash;
}

public TopLevelWindowManager getFocusedWindowManager() {
	Set<Entry<String, TopLevelWindow>> entrySet = getWindowsHash().entrySet();
	Iterator<Entry<String, TopLevelWindow>> iter = entrySet.iterator();
	TopLevelWindowManager showingTopLevelWindowManager = null;
	TopLevelWindowManager firstTopLevelWindowManager = null;
	while (iter.hasNext()) {
		Entry<String, TopLevelWindow> entry = iter.next();
		JFrame window = (JFrame)entry.getValue();
		TopLevelWindowManager topLevelWindowManager = getManagersHash().get(entry.getKey());
		if (window == KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow()) {
			return topLevelWindowManager;
		}
		if (firstTopLevelWindowManager == null) {
			firstTopLevelWindowManager = topLevelWindowManager;
		}
		if (window.isShowing() && showingTopLevelWindowManager == null) {
			showingTopLevelWindowManager = topLevelWindowManager;
		}
	}
	// if none has focus, pick one that are showing
	if (showingTopLevelWindowManager != null) {
		return showingTopLevelWindowManager;
	}

	// pick anything
	return firstTopLevelWindowManager;
}

/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 8:29:15 PM)
 * @return boolean
 * @param windowID java.lang.String
 */
public boolean haveWindow(java.lang.String windowID) {
	TopLevelWindow w = getWindow(windowID);
	return w != null;
}

/**
 * Insert the method's description here.
 * Creation date: (1/19/2005 5:28:51 PM)
 */
public void refreshRecyclableWindows() {
	createRecyclableWindows();
}


/**
 * Insert the method's description here.
 * Creation date: (6/10/2004 1:21:27 AM)
 * @param windowID java.lang.String
 */
public void setCanonicalTitle(java.lang.String windowID) {
	if (! haveWindow(windowID)) {
		return;
	}
	String windowTitle = null;
	TopLevelWindowManager manager = getWindowManager(windowID);
	if (manager instanceof DocumentWindowManager) {
		windowTitle =
			createCanonicalTitle(
				((DocumentWindowManager)manager).getVCDocument(), ((DocumentWindowManager)manager).getUser());
	} else if (manager instanceof DatabaseWindowManager) {
		windowTitle = "Database Manager";
	} else if (manager instanceof TestingFrameworkWindowManager) {
		windowTitle = "VCell Testing Framework";
	} else if (manager instanceof BNGWindowManager) {
		windowTitle = "BioNetGen";
	} else if (manager instanceof FieldDataWindowManager) {
		windowTitle = "Field Data Manager";
	}
	((JFrame)getWindowsHash().get(windowID)).setTitle(windowTitle);
	// the model opened, replaced or saved: whose it is, in its status bar
	if (getWindowsHash().get(windowID) instanceof DocumentWindow documentWindow) documentWindow.showOwnership();
}

/**
 * Set the value of the field newlyCreatedDesktops
 */
private void setNewlyCreatedDesktops(int aNewlyCreatedDesktops) {
	numCreatedDocumentWindows = aNewlyCreatedDesktops;
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:13:23 AM)
 * @param newRequestManager cbit.vcell.client.RequestManager
 */
private void setRequestManager(RequestManager newRequestManager) {
	requestManager = newRequestManager;
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:20:58 AM)
 * @param windowID java.lang.String
 */
public void showWindow(java.lang.String windowID) {
	if (haveWindow(windowID)) {
		JFrame frame = (JFrame)getWindowsHash().get(windowID);
		frame.setState(Frame.NORMAL);
		frame.setVisible(true);
	}
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 11:45:55 PM)
 * @param windowID java.lang.String
 */
public void unBlockWindow(final String windowID) {
	if (haveWindow(windowID)) {
		JFrame f = (JFrame)getWindowsHash().get(windowID);
		unBlockWindow(f);
	}
}

public static void unBlockWindow(Component component) {
	Window window = (Window) GeneralGuiUtils.findTypeParentOfComponent(component, Window.class);
	if (window instanceof RootPaneContainer) {
		((RootPaneContainer)window).getGlassPane().setVisible(false);
	}
}

/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 3:15:04 PM)
 * @param connectionStatus org.vcell.api.server.ConnectionStatus
 */
public void updateConnectionStatus(ConnectionStatus connectionStatus) {
	if (connectionStatus.getStatus() == ConnectionStatus.CONNECTED) {
//		unBlockWindow(DATABASE_WINDOW_ID);
		if (isTestAccount(connectionStatus)) {
			unBlockWindow(TESTING_FRAMEWORK_WINDOW_ID);
		}
//		unBlockWindow(BIONETGEN_WINDOW_ID);
		unBlockWindow(FIELDDATA_WINDOW_ID);
	} else {
//		blockWindow(DATABASE_WINDOW_ID);
		if (isTestAccount(connectionStatus)) {
			blockWindow(TESTING_FRAMEWORK_WINDOW_ID);
		}
//		blockWindow(BIONETGEN_WINDOW_ID);
		blockWindow(FIELDDATA_WINDOW_ID);
	}
	for (TopLevelWindow window : windowsHash.values()) {
		window.updateConnectionStatus(connectionStatus);
	}
	if (modelExplorerWindow != null) modelExplorerWindow.getManager().updateConnectionStatus(connectionStatus);

	for (TopLevelWindowManager topLevelWindowManager : managersHash.values()) {
		if (topLevelWindowManager instanceof DocumentWindowManager) {
			((DocumentWindowManager) topLevelWindowManager).updateConnectionStatus(connectionStatus);
		}
	}
}

private static boolean isTestAccount(ConnectionStatus connectionStatus) {
	String uname = connectionStatus.getUserName();
	if (uname != null) {
		return User.isTestAccount(connectionStatus.getUserName());
	}
	return false;
}


/**
 * Insert the method's description here.
 * Creation date: (5/28/2004 3:17:39 AM)
 * @param oldID java.lang.String
 * @param newID java.lang.String
 */
public void updateDocumentID(java.lang.String oldID, java.lang.String newID) {
	Objects.requireNonNull(oldID);
	Objects.requireNonNull(newID);
	TopLevelWindow window = windowsHash.get(oldID);
	TopLevelWindowManager manager = managersHash.get(oldID);
	Objects.requireNonNull(window);
	Objects.requireNonNull(manager);
	windowsHash.remove(oldID);
	managersHash.remove(oldID);
	windowsHash.put(newID, window);//Null pointer exception on VCellSupport 4/27/2016 -- added requireNonNull statements for localization of problem
	managersHash.put(newID, manager);
	setCanonicalTitle(newID);
}
/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 3:15:04 PM)
 * @param freeBytes long
 * @param totalBytes long
 */
public void updateMemoryStatus(long freeBytes, long totalBytes) {
	for (TopLevelWindow window : windowsHash.values()) {
		window.updateMemoryStatus(freeBytes, totalBytes);
	}
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 3:15:04 PM)
 * @param progress int
 */
public void updateWhileInitializing(int progress) {
	for (TopLevelWindow window : windowsHash.values()) {
		window.updateWhileInitializing(progress);
	}
}
}
