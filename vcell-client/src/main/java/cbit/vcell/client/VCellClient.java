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

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.client.desktop.DocumentWindowAboutBox;
import cbit.vcell.client.laf.VCellLookAndFeel;
import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.desktop.ClientLogin;
import cbit.vcell.geometry.Geometry;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.server.VCellConnectionFactory;
import com.google.inject.Inject;
import com.install4j.api.launcher.ApplicationLauncher;
import org.vcell.util.gui.DialogUtils;
import org.vcell.api.messaging.RemoteProxyVCellConnectionFactory;
import org.vcell.api.server.ClientServerManager;
import org.vcell.api.server.ClientServerManager.InteractiveContextDefaultProvider;
import org.vcell.api.utils.Auth0ConnectionUtils;
import org.vcell.restclient.auth.InteractiveLogin;
import org.vcell.restclient.auth.SystemBrowser;
import org.vcell.util.VCellThreadChecker;
import org.vcell.util.document.VCDocument;

import javax.swing.*;
import java.awt.Desktop;
import java.awt.desktop.QuitResponse;
import java.util.Hashtable;
/**
 * Insert the type's description here.
 * Creation date: (5/5/2004 1:24:03 PM)
 * @author: Ion Moraru
 */
public class VCellClient {
	private static final org.apache.logging.log4j.Logger lg =
			org.apache.logging.log4j.LogManager.getLogger(VCellClient.class);

	/** install4j id of the "Updater with silent version check" application in VCell.install4j. */
	private static final String UPDATER_APPLICATION_ID = "127";
	/** Set by the update-check task when it fails, so the GUI task can report it with an owner. */
	private static final String UPDATE_CHECK_FAILURE = "updateCheckFailure";

	private final VCellConnectionFactory vcellConnectionFactory; // injected in constructor
	private final Auth0ConnectionUtils auth0ConnectionUtils;

	private ClientServerManager clientServerManager = null;
	private StatusUpdater statusUpdater = null;
	private RequestManager requestManager = null;
	private MDIManager mdiManager = null;

	private static VCellClient instance = null;

	private static void setInstance(VCellClient instance) {
		VCellClient.instance = instance;
	}
	public static VCellClient getInstance() {
		return instance;
	}
	
	public static class CheckThreadViolationRepaintManager extends RepaintManager {
	    // it is recommended to pass the complete check
	    private final boolean completeCheck = true;

	    public synchronized void addInvalidComponent(JComponent component) {
	        checkThreadViolations(component);
	        super.addInvalidComponent(component);
	    }

	    // A panel that comes into view after a theme switch must be brought up to date before it is laid out or painted
	    @Override
	    public void validateInvalidComponents() {
	        VCellLookAndFeel.refreshStaleComponentsIfPending();
	        super.validateInvalidComponents();
	    }

	    @Override
	    public void paintDirtyRegions() {
	        VCellLookAndFeel.refreshStaleComponentsIfPending();
	        super.paintDirtyRegions();
	    }

	    public void addDirtyRegion(JComponent component, int x, int y, int w, int h) {
	    	// thought to be safe to call off the Event Dispatch Thread (EDT) ... actual painting is done on EDT.
	        super.addDirtyRegion(component, x, y, w, h);
	    }

	    private void checkThreadViolations(JComponent c) {
	        if (!SwingUtilities.isEventDispatchThread() && (completeCheck || c.isShowing())) {
	            Exception exception = new Exception();
	            boolean repaint = false;
	            boolean fromSwing = false;
	            StackTraceElement[] stackTrace = exception.getStackTrace();
	            for (StackTraceElement st : stackTrace) {
	                if (repaint && st.getClassName().startsWith("javax.swing.")) {
	                    fromSwing = true;
	                }
	                if ("repaint".equals(st.getMethodName())) {
	                    repaint = true;
	                }
	            }
	            if (repaint && !fromSwing) {
	                //no problems here, since repaint() is thread safe
	                return;
	            }
	            exception.printStackTrace();
	         //   throw new RuntimeException("Swing Thread Violation");
	        }
	    }
	}


@Inject
public VCellClient(VCellConnectionFactory vcellConnectionFactory, Auth0ConnectionUtils auth0ConnectionUtils) {
	this.vcellConnectionFactory = vcellConnectionFactory;
	if (vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory){
		this.auth0ConnectionUtils = ((RemoteProxyVCellConnectionFactory)vcellConnectionFactory).getAuth0ConnectionUtils();
	} else{
		this.auth0ConnectionUtils = auth0ConnectionUtils;
	}
	VCellThreadChecker.setGUIThreadChecker(SwingUtilities::isEventDispatchThread);
}


private DocumentWindowManager createAndShowGUI(VCDocument startupDoc) {
	DocumentWindowManager windowManager = null;
	/* Create the first document desktop */
	switch (startupDoc.getDocumentType()) {
		case BIOMODEL_DOC: {
			windowManager = new BioModelWindowManager(new JPanel(), getRequestManager(), (BioModel)startupDoc);
//				((BioModelWindowManager)windowManager).preloadApps();
			break;
		}
		case MATHMODEL_DOC: {
			windowManager = new MathModelWindowManager(new JPanel(), getRequestManager(), (MathModel)startupDoc);
			break;
		}
		case GEOMETRY_DOC: {
			windowManager = new GeometryWindowManager(new JPanel(), getRequestManager(), (Geometry)startupDoc);
			break;
		}
	}	
	getMdiManager().createNewDocumentWindow(windowManager);
	/* Create database window, testing framework window, etc. */
	((ClientMDIManager)getMdiManager()).createRecyclableWindows();
	return windowManager;
}

// Starts at the welcome window, with the database window and the others made ready as for a model
private TopLevelWindowManager createAndShowWelcome() {
	ClientMDIManager mdiManager = (ClientMDIManager) getMdiManager();
	mdiManager.showWelcomeWindow();
	mdiManager.createRecyclableWindows();
	return mdiManager.getWindowManager(ClientMDIManager.WELCOME_WINDOW_ID);
}

public ClientServerManager getClientServerManager() {
	return clientServerManager;
}


public MDIManager getMdiManager() {
	return mdiManager;
}


public RequestManager getRequestManager() {
	return requestManager;
}


StatusUpdater getStatusUpdater() {
	return statusUpdater;
}

private void setClientServerManager(ClientServerManager newClientServerManager) {
	clientServerManager = newClientServerManager;
}

private void setMdiManager(MDIManager newMdiManager) {
	mdiManager = newMdiManager;
}

private void setRequestManager(RequestManager newRequestManager) {
	requestManager = newRequestManager;
}

private void setStatusUpdater(StatusUpdater newStatusUpdater) {
	statusUpdater = newStatusUpdater;
}

/**
 * On macOS, Cmd-Q, the app menu's Quit VCell and the Dock's Quit would otherwise just end the JVM: route them through
 * the normal exit instead, with its checks (unsaved changes, ...), so that cancelling there keeps VCell running.
 * Other platforms have no such handler and behave as before.
 */
private void registerQuitHandler() {
	if (!Desktop.isDesktopSupported()) return;
	Desktop desktop = Desktop.getDesktop();
	if (!desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) return;
	desktop.setQuitHandler((quitEvent, quitResponse) -> {
		if (SwingUtilities.isEventDispatchThread()) {
			this.quitFromSystem(quitResponse);
			return;
		}
		SwingUtilities.invokeLater(() -> this.quitFromSystem(quitResponse));
	});
}

/**
 * A quit asked for by the system (see {@link #registerQuitHandler()}). The quit is cancelled unless the normal exit goes
 * ahead; when it does, the exit ends the JVM itself (at once, or once outstanding tasks end), so the response is left
 * pending until then, as a system log-out expects.
 */
private void quitFromSystem(QuitResponse quitResponse) {
	if (!(this.getRequestManager() instanceof ClientRequestManager clientRequestManager)) {
		quitResponse.performQuit();
		return;
	}
	boolean exiting = false;
	try {
		exiting = clientRequestManager.exitApplication(false);
	} finally {
		if (!exiting) quitResponse.cancelQuit();
	}
}

public void startClient(final VCDocument startupDoc, final ClientServerInfo clientServerInfo) {
	VCellLookAndFeel.initializeVCellLookAndFeel();
	// when login cannot open a browser, its window offers to report that to VCell
	InteractiveLogin.setContactVCellAction(owner -> DialogUtils.showErrorReportDialog(owner,
			"VCell could not open your web browser to log in.",
			new Exception(SystemBrowser.describeBrowserSupport()), null));

	Hashtable<String, Object> hash = new Hashtable<String, Object>();	
	AsynchClientTask task1  = new AsynchClientTask("Starting Virtual Cell", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			// start management layer
			InteractiveContextDefaultProvider defaultRequester = new VCellGuiInteractiveContextDefaultProvider();
			VCellClient.this.setClientServerManager(new ClientServerManager(vcellConnectionFactory, clientServerInfo, defaultRequester, auth0ConnectionUtils));
			VCellClient.this.getClientServerManager().setPublishedUpdateSource(PublishedInstallers::newerForThisPlatform);
			VCellClient.this.setRequestManager(new ClientRequestManager(VCellClient.this));
			VCellClient.this.setMdiManager(new ClientMDIManager(VCellClient.this.getRequestManager()));
			VCellClient.setInstance(VCellClient.this);
			VCellClient.this.registerQuitHandler();
			// start auxilliary stuff
			VCellClient.this.startStatusThreads();
			// a model to open at startup; without one, VCell starts at the welcome window
			if (startupDoc != null) {
				hashTable.put("startupDoc",startupDoc);
			}
			DocumentWindowAboutBox.parseVCellVersion();
		}
	};
	AsynchClientTask task2  = new AsynchClientTask("Creating GUI", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			// fire up the GUI
			VCDocument startupDoc = (VCDocument)hashTable.get("startupDoc");

			// needs to be set first, else throw away dirty/needs paint information stored in previous instance.
			RepaintManager.setCurrentManager(new VCellClient.CheckThreadViolationRepaintManager());

			TopLevelWindowManager currWindowManager = startupDoc != null ? VCellClient.this.createAndShowGUI(startupDoc) : VCellClient.this.createAndShowWelcome();
		    if (currWindowManager != null) {
		    	hashTable.put("currWindowManager", currWindowManager);
		    }

		    // unsaved work from a VCell that stopped without closing its windows
		    ((ClientRequestManager) VCellClient.this.getRequestManager()).offerUnclosedWork(currWindowManager);

		    // dev-only introspection surface; no-op unless -Dvcell.debugBridge=true
		    org.vcell.client.debug.SwingDebugBridge.startIfEnabled();

		    // Report a failed update check now that there is a window to own the dialog.
		    // Startup continues either way — the user is told, not blocked.
		    String updateCheckFailure = (String) hashTable.get(UPDATE_CHECK_FAILURE);
		    if (updateCheckFailure != null) {
		    	DialogUtils.showWarningDialog(currWindowManager == null ? null : currWindowManager.getComponent(),
		    			"VCell could not check whether a newer version is available:\n\n"
		    			+ updateCheckFailure
		    			+ "\n\nVCell will continue with the version already installed."
		    			+ " The latest version can be downloaded from https://vcell.org.");
		    }
		}
	};
	
	AsynchClientTask task2a  = new AsynchClientTask("Checking for Updates", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {

		@Override
		public void run(Hashtable<String, Object> hashTable) throws Exception {
			try {
				// Only for an update the site requires or recommends. Any other newer version is a notice in
				// the window's footer (see WelcomePanel.showVersionMismatch), and does not hold up starting.
				if (!VCellClient.this.getClientServerManager().isUpdateToBeOfferedAtStart()) {
					return;
				}
				// Blocking, and scheduled before the GUI is created. The updater's dialog belongs
				// to install4j, so it can never be an LW-owned child and nothing can raise it back
				// once something covers it. Previously this launched non-blocking, so the main
				// window appeared and the Auth0 browser flow handed focus back while the update
				// alert was still up — the alert flashed and sank behind VCell. Holding startup
				// here means nothing of ours is on screen to bury it.
				//
				// Declining the update just ends the updater, which returns normally: VCell then
				// carries on starting with the installed version.
				ApplicationLauncher.launchApplication(UPDATER_APPLICATION_ID, null, true, null);
			} catch (Throwable e) {
				// A failed update check must never stop VCell from starting. Throwable rather than
				// Exception because a source build has no install4j runtime, which surfaces as a
				// LinkageError; and an AsynchClientTask that throws aborts every later task,
				// including login.
				//
				// It also must not be silent — this used to be swallowed by printStackTrace. The
				// message is handed to the GUI task so the dialog is owned by the main window,
				// rather than floating unparented here where no window exists yet.
				lg.error("VCell update check failed", e);
				if (System.getProperty("install4j.launcherId") != null) {
					hashTable.put(UPDATE_CHECK_FAILURE, e.getMessage() == null ? e.toString() : e.getMessage());
				}
			}
		}

	};

	// Started at the welcome window, VCell connects without asking: signed in again if the user didn't log out last
	// time, otherwise without signing in (or not at all, working offline). With a model to open, the login dialog asks.
	AsynchClientTask task3a = null != startupDoc ? ClientLogin.popupLogin() : ClientLogin.connectAtStartup();

	// Signing in through the browser waits for it on a thread of its own, with Cancel in the welcome window's Sign in
	// place, to continue without signing in: a sign-in abandoned in the browser holds no dispatch, so nothing else waits behind it. It then skips
	// task3b and task4, which connect without signing in (or not at all, offline) as before.
	AsynchClientTask task3aSignIn = ClientLogin.signInInBackground(auth0ConnectionUtils, clientServerInfo);

	AsynchClientTask task3b = ClientLogin.loginWithAuth0(auth0ConnectionUtils);
	
	AsynchClientTask task4  = ClientLogin.connectToServer(auth0ConnectionUtils, clientServerInfo);

	// task2a (update check) runs before task2 (GUI) so the install4j update alert has the
	// screen to itself; it blocks, so login only starts once the user has dealt with it.
	AsynchClientTask[] taskArray = new AsynchClientTask[] { task1, task2a, task2, task3a, task3aSignIn, task3b, task4};
	ClientTaskDispatcher.dispatch(null, hash, taskArray);
}


public static ClientServerInfo createClientServerInfo(ClientServerInfo clientServerInfo,String userid){
	switch (clientServerInfo.getServerType()) {
		case SERVER_LOCAL: {
			return ClientServerInfo.createLocalServerInfo(userid);
		}
		case SERVER_REMOTE: {
			return ClientServerInfo.createRemoteServerInfo(clientServerInfo.getApihost(), clientServerInfo.getApiport(), userid);
		}
	};
	return null;
}
	

private void startStatusThreads() {
	StatusUpdater statusUpdater = new StatusUpdater(getMdiManager());
	setStatusUpdater(statusUpdater);
}
}
