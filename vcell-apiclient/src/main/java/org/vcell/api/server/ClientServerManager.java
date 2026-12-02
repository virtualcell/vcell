/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.api.server;

import cbit.rmi.event.MessageEvent;
import cbit.vcell.client.server.*;
import cbit.vcell.client.server.ClientServerInfo.ServerType;
import cbit.vcell.clientdb.ClientDocumentManager;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import cbit.vcell.model.common.VCellErrorMessages;
import cbit.vcell.resource.ErrorUtils;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.*;
import cbit.vcell.simdata.VCDataManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.client.SignInWatch;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.messaging.RemoteProxyVCellConnectionFactory;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.api.utils.Auth0ConnectionUtils;
import org.vcell.util.Compare;
import org.vcell.util.DataAccessException;
import org.vcell.util.VCellThreadChecker;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellSoftwareVersion;
import org.vcell.util.document.VCellSoftwareVersion.VCellSite;

import java.io.IOException;
import java.net.URL;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Insert the type's description here.
 * Creation date: (5/12/2004 4:31:18 PM)
 * @author: Ion Moraru
 */
public class ClientServerManager implements ClientServerInterface {
	private final static Logger lg = LogManager.getLogger(ClientServerManager.class);
	private final VCellConnectionFactory vcellConnectionFactory;
	public final Auth0ConnectionUtils auth0ConnectionUtils;

	/**
	 * True when the connection runs the server classes in this process instead of going through the API
	 * (admin tools such as MathGenerationDebugger). Such connections have no server to poll for events.
	 */
	public boolean isLocalConnection() {
		return !(vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory);
	}

	public interface InteractiveContextDefaultProvider {
		InteractiveClientServerContext getInteractiveContext();
	}
	
	private static final String PROPERTY_NAME_CONNECTION_STATUS = "connectionStatus";
	private class ClientConnectionStatus implements ConnectionStatus {
		// actual status info
		private String apihost = null;
		private Integer apiport = null;
		private String userName = null;
		private int status = NOT_CONNECTED;

		private ClientConnectionStatus(String userName, String apihost, Integer apiport, int status) {
			switch (status) {
				case NOT_CONNECTED: {
					setUserName(null);
					setApihost(null);
					setApiport(null);
					break;
				}
				case INITIALIZING:
				case CONNECTED:
				case DISCONNECTED: {
					// null: connected without signing in (docs/api-v2-anonymous-access-design.md §4.1)
					setUserName(userName);
					setApihost(apihost);
					setApiport(apiport);
					break;
				}
				default: {
					throw new RuntimeException("unknown connection status: " + status);
				}
			}
			setStatus(status);
		}


		public String getApihost() {
			return apihost;
		}

		public Integer getApiport() {
			return apiport;
		}

		public int getStatus() {
			return status;
		}

		public java.lang.String getUserName() {
			return userName;
		}


		private void setApihost(java.lang.String newApihost) {
			this.apihost = newApihost;
		}

		private void setApiport(Integer newApiport) {
			this.apiport = newApiport;
		}


		private void setStatus(int newStatus) {
			status = newStatus;
		}

		private void setUserName(java.lang.String newUserName) {
			userName = newUserName;
		}

		public String toString() {
			return "status " + getStatus() + " apihost " + getApihost() + " apiport " + getApiport() + " user " + getUserName();
		}



		@Override
		public Reconnector getReconnector() {
			return ClientServerManager.this.getReconnector();
		}

		@Override
		public int hashCode() {
			final int prime = 31;
			int result = 1;
			result = prime * result + ((apihost == null) ? 0 : apihost.hashCode());
			result = prime * result + ((apiport == null) ? 0 : apiport.hashCode());
			result = prime * result + status;
			result = prime * result + ((userName == null) ? 0 : userName.hashCode());
			return result;
		}

		@Override
		public boolean equals(Object obj) {
			if (obj instanceof ClientConnectionStatus) {
				return false;
			}
			ClientConnectionStatus other = (ClientConnectionStatus) obj;
			if (!Compare.isEqualOrNull(apihost, other.apihost)) {
				return false;
			}
			if (!Compare.isEqualOrNull(apiport, other.apiport)) {
				return false;
			}
			if (status != other.status) {
				return false;
			}
			if (!Compare.isEqualOrNull(userName, other.userName)) {
				return false;
			}
			return true;
		}

	}
	private enum ReconnectStatus {
		NOT("Not reconnecting"),
		FIRST("First reconnection attempt"),
		SUBSEQUENT("Subsequent reconnect attempt");

		private String label;

		private ReconnectStatus(String label) {
			this.label = label;
		}
		@Override
		public String toString( ) {
			return label;
		}
	}
	private ClientServerInfo clientServerInfo = null;
	//
	// remote references
	//
	private VCellConnection vcellConnection = null;
	private SimulationController simulationController = null;
	private UserMetaDbServer userMetaDbServer = null;
	private DataSetController dataSetController = null;
	// gotten from call to vcellConnection
	private User user = null;

	private DocumentManager documentManager = new ClientDocumentManager(this, 10000000L);;
	private JobManager jobManager = null;
	private ExportController exportController = null;
	private AsynchMessageManager asynchMessageManager = null;
	private VCDataManager vcDataManager = null;
	private UserPreferences userPreferences = new UserPreferences(this);
	protected transient java.beans.PropertyChangeSupport propertyChange;
	private ClientConnectionStatus fieldConnectionStatus = new ClientConnectionStatus(null, null, null, ConnectionStatus.NOT_CONNECTED);
	private ReconnectStatus reconnectStat = ReconnectStatus.NOT;
	private final InteractiveContextDefaultProvider defaultInteractiveContextProvider;
	/**
	 * modeless window to warn about lost connection
	 */
	private Reconnector reconnector = null;

	/** The property fired as the client's and server's versions stop or start matching; its value is a {@link VersionMismatch}, or null. */
	public static final String PROPERTY_VERSION_MISMATCH = "versionMismatch";

	/** The client's and server's VCell versions, when they differ in MAJOR, MINOR or PATCH. */
	public record VersionMismatch(VCellSoftwareVersion client, VCellSoftwareVersion server) {}

	private VersionMismatch versionMismatch = null;

/**
 * The addPropertyChangeListener method was generated to support the propertyChange field.
 */
public synchronized void addPropertyChangeListener(java.beans.PropertyChangeListener listener) {
	getPropertyChange().addPropertyChangeListener(listener);
}


public ClientServerManager(VCellConnectionFactory vcellConnectionFactory, ClientServerInfo clientServerInfo,
						   InteractiveContextDefaultProvider defaultInteractiveContextProvider, Auth0ConnectionUtils auth0ConnectionUtils) {
	this.vcellConnectionFactory = vcellConnectionFactory;
	this.clientServerInfo = clientServerInfo;
	this.defaultInteractiveContextProvider = defaultInteractiveContextProvider;
	this.auth0ConnectionUtils = auth0ConnectionUtils;
	if (vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory remote) {
		// a signed-in session whose /api/v2 calls are refused (a refused token refresh, or a 401 that a forced token
		// refresh does not cure) has lost its sign-in:
		// the user is told once, on a thread of its own (the failing call may be the status poll, or a dialog's task),
		// for the connection it was lost on
		watchSignIn(remote.getVCellApiClient().getSignInWatch(), () -> {
			long generation = connectionGeneration.get();
			Thread t = new Thread(() -> signInLost(defaultInteractiveContextProvider == null ? null
					: defaultInteractiveContextProvider.getInteractiveContext(), generation), "vcell-sign-in-lost");
			t.setDaemon(true);
			t.start();
		});
	}
}

/** The watch on the session's sign-in (null for a local connection). */
private SignInWatch signInWatch = null;

/**
 * Serializes the connection's changes: a connect or reconnect ({@link #changeConnection}, with the polling it starts)
 * and a lost sign-in's disconnect ({@link #signInLost}), which runs on a thread of its own. Never taken on the EDT,
 * and never held while a lost sign-in's dialog is up.
 */
private final Object connectionChangeLock = new Object();

/** Counts the connections made and dropped: a sign-in lost on one connection never disconnects a later one. */
private final AtomicLong connectionGeneration = new AtomicLong();

/** Tests: the current connection's count. */
long connectionGeneration() {
	return connectionGeneration.get();
}

/** Listens to this watch (production: the API client's; tests: their own). */
void watchSignIn(SignInWatch watch, Runnable onLost) {
	this.signInWatch = watch;
	watch.setListener(onLost);
}

/**
 * The session connected (a login, or Server > Reconnect, which connects without signing in again): a lost sign-in is
 * reported again from now on, once.
 */
void connected() {
	SignInWatch watch = signInWatch;
	if (watch != null) {
		watch.signedIn();
	}
}

/** What the user is told when the session's sign-in is lost ({@link #signInLost}). */
public static final String SIGN_IN_LOST_MESSAGE = "Your VCell sign-in has expired or was refused by the server, so VCell "
		+ "can no longer read or change your simulations and models.\n\nVCell has disconnected. Log in again "
		+ "(Log In / Sign Up on the welcome window) to continue. Open documents stay open; save them after you log in.";

/**
 * The signed-in session lost its sign-in on /api/v2 (a refused token refresh, or a 401 that one forced refresh does not cure;
 * {@link org.vcell.api.client.SignInWatch}), while the v0 heartbeat may still succeed on its own token. The session
 * is not kept "connected" with every v2 feature failing: polling stops, the connection is dropped without automatic
 * reconnects (which would reuse the lost sign-in), and the user is asked, once, to log in again. The watch reports
 * once per sign-in, so this neither loops nor repeats.
 */
void signInLost(InteractiveClientServerContext requester) {
	signInLost(requester, connectionGeneration.get());
}

/**
 * As {@link #signInLost(InteractiveClientServerContext)}, for the connection {@code generation} counted: serialized
 * with {@link #changeConnection}, so a connect in progress is not undone half-way, and a sign-in lost on a connection
 * that has since been replaced (a new login) or dropped changes nothing.
 */
void signInLost(InteractiveClientServerContext requester, long generation) {
	synchronized (connectionChangeLock) {
		if (generation != connectionGeneration.get()) {
			lg.info("a sign-in was lost on a connection that has since been replaced or dropped; nothing to do");
			return;
		}
		lg.warn("the session's sign-in was lost; disconnecting and asking the user to log in again");
		getAsynchMessageManager().stopPolling();
		cleanup();
	}
	// outside the lock: the dialog waits for the user
	if (requester != null) {
		requester.showWarningDialog(SIGN_IN_LOST_MESSAGE);
	}
}

/**
 * Insert the method's description here.
 * Creation date: (5/12/2004 4:48:13 PM)
 */
void changeConnection(InteractiveClientServerContext requester, VCellConnection newVCellConnection) {
	synchronized (connectionChangeLock) {
		connectionGeneration.incrementAndGet();
		changeConnectionSerialized(requester, newVCellConnection);
	}
}

private void changeConnectionSerialized(InteractiveClientServerContext requester, VCellConnection newVCellConnection) {
	VCellThreadChecker.checkRemoteInvocation();

	VCellConnection lastVCellConnection = getVcellConnection();
	setVcellConnection(newVCellConnection);
	if (getVcellConnection() != null) {
		try {
			/* new credentials; need full init */
			// throw it away; doesn't properly support full reinits
			// preload the document manager cache
			((ClientDocumentManager)getDocumentManager()).initAllDatabaseInfos();

			// load user preferences: they never gate the connection (a failure keeps the defaults)
			loadPreferences(requester);

			setConnectionStatus(new ClientConnectionStatus(getClientServerInfo().getUsername(), getClientServerInfo().getApihost(), getClientServerInfo().getApiport(), ConnectionStatus.CONNECTED));
			connected();
		} catch (DataAccessException exc) {
			// unlikely, since we just connected, but it looks like we did loose the connection...
			lastVCellConnection = getVcellConnection();
			setVcellConnection(null);
			setConnectionStatus(new ClientConnectionStatus(getClientServerInfo().getUsername(), getClientServerInfo().getApihost(), getClientServerInfo().getApiport(), ConnectionStatus.DISCONNECTED));
			lg.error("Server connection failed", exc);
			requester.showErrorDialog("Server connection failed:\n\n" + exc.getMessage());
		}
	} else if(lastVCellConnection != null) {
		setConnectionStatus(new ClientConnectionStatus(getClientServerInfo().getUsername(), getClientServerInfo().getApihost(), getClientServerInfo().getApiport(),  ConnectionStatus.DISCONNECTED));
	} else {
		setConnectionStatus(new ClientConnectionStatus(null, null, null, ConnectionStatus.NOT_CONNECTED));
	}
}

/** What the user is told, without blocking the login, when the saved preferences could not be read ({@link #loadPreferences}). */
public static final String PREFERENCES_NOT_LOADED_MESSAGE = "VCell could not read your saved preferences, so the "
		+ "defaults are used for this session. You are logged in, and everything else works as usual.";

/**
 * Reads the user's saved preferences (a guest's are local; #2387 AA-10). A failure to read them (a v2 preferences
 * 5xx or 4xx, or an answer that cannot be read) does not gate the connection: it is logged, the defaults are kept,
 * the session stays connected, and the user is told on a thread of its own, so the login does not wait on the notice.
 * A later change of a preference never saves the defaults over the saved preferences
 * ({@link UserPreferences#resetToDefaultsAfterFailedLoad}).
 */
void loadPreferences(InteractiveClientServerContext requester) {
	try {
		getUserPreferences().resetFromSaved(getDocumentManager().getPreferences());
	} catch (DataAccessException | RuntimeException e) {
		lg.warn("could not read the user's saved preferences; using the defaults for this session", e);
		// a later change is saved only merged onto the saved preferences, once they can be read: never the defaults
		getUserPreferences().resetToDefaultsAfterFailedLoad(message -> showNotice(requester, message));
		showNotice(requester, PREFERENCES_NOT_LOADED_MESSAGE);
	}
}

/** Shows {@code message} on a thread of its own, so the caller does not wait for the user. */
private static void showNotice(InteractiveClientServerContext requester, String message) {
	if (requester != null) {
		Thread t = new Thread(() -> requester.showWarningDialog(message), "vcell-preferences-notice");
		t.setDaemon(true);
		t.start();
	}
}

/**
 * Insert the method's description here.
 * Creation date: (5/25/2004 2:03:47 AM)
 * @return int
 */
public void cleanup() {
	connectionGeneration.incrementAndGet();
	// logged out: no reconnecting, which would log the user back in
	if (reconnector != null) reconnector.stop();
	setVcellConnection(null);
	setConnectionStatus(new ClientConnectionStatus(null, null, null, ConnectionStatus.NOT_CONNECTED));
}

public MessageEvent[] getMessageEvents() throws RemoteProxyException, IOException{
	if (vcellConnection!=null && isStatusConnected()){
		return vcellConnection.getMessageEvents();
	} else {
		return null;
	}
}

/**
 * Why the version check is running. The comparison is the same either way -- any
 * difference in MAJOR, MINOR or PATCH -- but the two situations need different advice.
 */
private enum VersionCheck {
	/** At login, or a reconnect the user asked for: the client was already out of date. */
	ON_CONNECT,
	/** After an automatic reconnect: the server was redeployed underneath a running client. */
	AFTER_SERVER_CHANGED
}

private void checkClientServerSoftwareVersion(InteractiveClientServerContext requester, ClientServerInfo clientServerInfo, VersionCheck when) {
	String clientSoftwareVersion = System.getProperty(PropertyLoader.vcellSoftwareVersion);
	if (clientSoftwareVersion != null &&  clientSoftwareVersion.toLowerCase().contains("devel") ) {
		return;
	}
	if (clientServerInfo.getServerType() == ServerType.SERVER_REMOTE) {
		String apihost = clientServerInfo.getApihost();
		Integer apiport = clientServerInfo.getApiport();
		String pathPrefixV0 = clientServerInfo.getPathPrefix_v0();
		String serverSoftwareVersion = RemoteProxyVCellConnectionFactory.getVCellSoftwareVersion(apihost,apiport,pathPrefixV0);
		if (serverSoftwareVersion != null && !serverSoftwareVersion.equals(clientSoftwareVersion)) {
			VCellSoftwareVersion clientVersion = VCellSoftwareVersion.fromString(clientSoftwareVersion);
			VCellSoftwareVersion serverVersion = VCellSoftwareVersion.fromString(serverSoftwareVersion);
			if (clientVersion.getSite()==VCellSite.beta) {
				requester.showWarningDialog("VCell Public Beta program has been discontinued - please use our Release VCell version\n\n"
					+ "We have adopted a Release Early, Release Often software development approach\n\n"
					+ "\nPlease exit VCell and download the latest client from VCell Software page (http://vcell.org).");
			}
			//
			// MAJOR, MINOR and PATCH all matter. A VCell PATCH release can carry a breaking
			// API change, so a client and server differing in any of the three are not known
			// to be compatible. Only BUILD is ignored. This is what the check has always
			// meant to do; it could not, because getPatchVersion() returned MINOR (#2011).
			//
			if (clientVersion.getMajorVersion()!=serverVersion.getMajorVersion() ||
				clientVersion.getMinorVersion()!=serverVersion.getMinorVersion() ||
				clientVersion.getPatchVersion()!=serverVersion.getPatchVersion()) {
				VersionMismatch previous = this.versionMismatch;
				setVersionMismatch(new VersionMismatch(clientVersion, serverVersion));
				//
				// The welcome window shows the mismatch (see PROPERTY_VERSION_MISMATCH) rather than a dialog at
				// every login and reconnect. A dialog is kept for a server updated underneath a running client,
				// which may have unsaved work: only when the server's version is new since the last check, not at
				// each automatic reconnect to the same mismatched server.
				//
				boolean serverChanged = previous == null
						|| !previous.server().getSoftwareVersionString().equals(serverVersion.getSoftwareVersionString());
				if (when == VersionCheck.AFTER_SERVER_CHANGED && serverChanged) {
					requester.showWarningDialog("The VCell server was updated while you were working:\n"
						+ "client VCell version : " + clientSoftwareVersion + "\n"
						+ "server VCell version : " + serverSoftwareVersion + "\n"
						+ "\nThis client no longer matches the server."
						+ "\nPlease save your work, then exit and restart VCell to install the matching version.");
				}
				return;
			}
		}
		setVersionMismatch(null);
	}
}

/** The client's and server's versions, if the last check found them not matching; otherwise null. */
public VersionMismatch getVersionMismatch() {
	return versionMismatch;
}

private void setVersionMismatch(VersionMismatch newValue) {
	VersionMismatch oldValue = versionMismatch;
	if (oldValue != null && newValue != null // the same versions, checked again: nothing new to tell
			&& oldValue.client().getSoftwareVersionString().equals(newValue.client().getSoftwareVersionString())
			&& oldValue.server().getSoftwareVersionString().equals(newValue.server().getSoftwareVersionString())) {
		return;
	}
	versionMismatch = newValue;
	getPropertyChange().firePropertyChange(PROPERTY_VERSION_MISMATCH, oldValue, newValue);
}


public void connectNewServer(InteractiveClientServerContext requester, ClientServerInfo csi) {
	clientServerInfo = csi;
	connect(requester);
}

/**
 * Insert the method's description here.
 * Creation date: (5/17/2004 6:26:14 PM)
 */
public void connect(InteractiveClientServerContext requester) {
	asynchMessageManager.stopPolling();
	reconnectStat = ReconnectStatus.NOT;
	checkClientServerSoftwareVersion(requester,clientServerInfo,VersionCheck.ON_CONNECT);
	//
	// Tell the error reporter who is logged in. It was told once at startup, from the
	// command line, where the user name is normally absent because people log in through
	// the dialog -- so every error report was arriving anonymous and support had no way
	// to follow one up.
	//
	ErrorUtils.setClientServerInfo(clientServerInfo);

	// get new server connection
	VCellConnection newVCellConnection = connectToServer(requester,true);
	// update managers, status, etc.; a lost sign-in waits until the polling is started, then stops it
	synchronized (connectionChangeLock) {
		changeConnection(requester, newVCellConnection);
		if (fieldConnectionStatus.getStatus() == ConnectionStatus.CONNECTED) {
			//start polling if haven't already
			asynchMessageManager.startPolling();
		}
	}
}

/**
 * same as {@link #connect(InteractiveClientServerContext)} but pause {@link Reconnector}
 * @param requester
 */
public void reconnect(InteractiveClientServerContext requester) {
	Reconnector rc = getReconnector();
	try {
		rc.start();
		rc.notificationPause(true);
		connect(requester);
		// the check and the start together: a lost sign-in either came first (not connected, no polling) or comes after
		// (and stops the polling)
		synchronized (connectionChangeLock) {
			if (fieldConnectionStatus.getStatus() == ConnectionStatus.CONNECTED) {
				rc.stop( );
				asynchMessageManager.startPolling();
			}
		}
	}
	finally {
		rc.notificationPause(false);
	}
}

public void connectAs(InteractiveClientServerContext requester, String user) {
	reconnectStat = ReconnectStatus.NOT;
	switch (getClientServerInfo().getServerType()) {
		case SERVER_LOCAL: {
			clientServerInfo = ClientServerInfo.createLocalServerInfo(user);
			break;
		}
		case SERVER_REMOTE: {
			clientServerInfo = ClientServerInfo.createRemoteServerInfo(
					getClientServerInfo().getApihost(), getClientServerInfo().getApiport(), getClientServerInfo().getPathPrefix_v0(),
					user);
			break;
		}
	}
	connect(requester);
}


/**
 * Insert the method's description here.
 * Creation date: (5/12/2004 4:48:13 PM)
 */
private VCellConnection connectToServer(InteractiveClientServerContext requester, boolean bShowErrors) {
	try {
		// see static-files-config ConfigMap for definitions of dynamic properties as deployed
		String url_path = PropertyLoader.getProperty(PropertyLoader.DYNAMIC_PROPERTIES_URL_PATH, "/vcell_dynamic_properties.csv");
		boolean isHTTP = PropertyLoader.getBooleanProperty(PropertyLoader.isHTTP, false);
		String webapp_base_url = isHTTP ? "http://" : "https://" + getClientServerInfo().getApihost() + ":" + getClientServerInfo().getApiport();
		URL vcell_dynamic_client_properties_url = new URL(webapp_base_url + url_path);
		DynamicClientProperties.updateDynamicClientProperties(vcell_dynamic_client_properties_url);
	} catch (Exception e) {
		lg.error(e.getMessage(), e);
	}
	VCellThreadChecker.checkRemoteInvocation();

	VCellConnection newVCellConnection = null;
	String badConnStr = "";
	try {
		try {
			String apihost = getClientServerInfo().getApihost();
			Integer apiport = getClientServerInfo().getApiport();

			// no user name: a session that is not signed in, which has no Auth0 mapping to ask for
			String username = getClientServerInfo().getUsername() == null ? null : auth0ConnectionUtils.getAuth0MappedUser();
			setConnectionStatus(new ClientConnectionStatus(username, apihost, apiport, ConnectionStatus.INITIALIZING));
			newVCellConnection = vcellConnectionFactory.createVCellConnection(getClientServerInfo().getUserLoginInfo());
			requester.clearConnectWarning();
			reconnectStat = ReconnectStatus.NOT;
		}catch(Exception e) {
			lg.error(e.getMessage(), e);
			if(bShowErrors) {
				throw e;
			}
		}
	} catch (ConnectionException cexc) {
		String msg = badConnectMessage(badConnStr) + "\n" + cexc.getMessage();
		lg.error(cexc);
		if (reconnectStat != ReconnectStatus.SUBSEQUENT) {
			requester.showConnectWarning(msg);
		}
	} catch (Exception exc) {
		lg.error(exc.getMessage(), exc);
		String msg = "Exception: "+exc.getMessage() + "\n\n" + badConnectMessage(badConnStr);
		requester.showErrorDialog(msg);
	}

	return newVCellConnection;
}

private String badConnectMessage(String badConnStr) {
	String ctype = reconnectStat == ReconnectStatus.NOT ? "connect" : "reconnect";
	return VCellErrorMessages.getErrorMessage(VCellErrorMessages.BAD_CONNECTION_MESSAGE, ctype, badConnStr);
}

/**
 * The firePropertyChange method was generated to support the propertyChange field.
 */
public void firePropertyChange(java.beans.PropertyChangeEvent evt) {
	getPropertyChange().firePropertyChange(evt);
}


/**
 * The firePropertyChange method was generated to support the propertyChange field.
 */
public void firePropertyChange(java.lang.String propertyName, int oldValue, int newValue) {
	getPropertyChange().firePropertyChange(propertyName, oldValue, newValue);
}


/**
 * The firePropertyChange method was generated to support the propertyChange field.
 */
public void firePropertyChange(java.lang.String propertyName, java.lang.Object oldValue, java.lang.Object newValue) {
	getPropertyChange().firePropertyChange(propertyName, oldValue, newValue);
}


/**
 * The firePropertyChange method was generated to support the propertyChange field.
 */
public void firePropertyChange(java.lang.String propertyName, boolean oldValue, boolean newValue) {
	getPropertyChange().firePropertyChange(propertyName, oldValue, newValue);
}


/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 3:21:46 PM)
 * @return cbit.vcell.client.AsynchMessageManager
 */
public AsynchMessageManager getAsynchMessageManager() {
	if (asynchMessageManager == null) {
		asynchMessageManager = new AsynchMessageManager(this);
	}
	return asynchMessageManager;
}


/**
 * Insert the method's description here.
 * Creation date: (5/12/2004 4:45:19 PM)
 * @return cbit.vcell.client.server.ClientServerInfo
 */
public ClientServerInfo getClientServerInfo() {
	return clientServerInfo;
}


/**
 * Gets the connectionStatus property (org.vcell.api.server.ConnectionStatus) value.
 * @return The connectionStatus property value.
 * @see #setConnectionStatus
 */
public ConnectionStatus getConnectionStatus() {
	return fieldConnectionStatus;
}

public boolean isStatusConnected(){
	return (fieldConnectionStatus.getStatus() == ConnectionStatus.CONNECTED);
}

/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 1:54:04 PM)
 * @return UserMetaDbServer
 */
public synchronized DataSetController getDataSetController() throws DataAccessException {
	VCellThreadChecker.checkRemoteInvocation();
	if (dataSetController!=null){
		return dataSetController;
	}else if (getVcellConnection()==null){
		throw new RuntimeException("cannot get Simulation Data Server, no VCell Connection\ntry Server->Reconnect");
	}else{
		try {
			dataSetController = getVcellConnection().getDataSetController();
			return dataSetController;
		} catch (RemoteProxyException rexc) {
			lg.error(rexc);
			try {
				// one more time before we fail../
				dataSetController = getVcellConnection().getDataSetController();
				return dataSetController;
			} catch (RemoteProxyException rexc2) {
				throw new DataAccessException("RemoteProxyException: "+rexc2.getMessage(), rexc2);
			}
		}
	}
}


/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 1:54:04 PM)
 * @return cbit.vcell.clientdb.DocumentManager
 */
public DocumentManager getDocumentManager() {
	return documentManager;
}


/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 1:54:04 PM)
 */
public ExportController getExportController() {
	if (exportController == null) {
		exportController = new ClientExportController(this);
	}
	return exportController;
}


/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 1:54:04 PM)
 * @return cbit.vcell.clientdb.JobManager
 */
public JobManager getJobManager() {
	if (jobManager == null) {
		jobManager = new ClientJobManager(this);
		getAsynchMessageManager().addSimulationJobStatusListener(jobManager);
		jobManager.addSimStatusListener(getAsynchMessageManager());
	}
	return jobManager;
}


/**
 * Accessor for the propertyChange field.
 */
protected java.beans.PropertyChangeSupport getPropertyChange() {
	if (propertyChange == null) {
		propertyChange = new java.beans.PropertyChangeSupport(this);
	};
	return propertyChange;
}

/**
 * The /api/v2 run-control facade follows runs by polling until the desktop reads v2 events (run-control design
 * §4.1, step 8a); the job manager caches what it reads and tells the windows.
 */
private void listenForPolledStatus(SimulationController controller) {
	if (controller instanceof SimulationControllerV2Facade facade && getJobManager() instanceof ClientJobManager clientJobManager) {
		facade.setPolledStatusListener(clientJobManager);
	}
}

/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 1:54:04 PM)
 * @return UserMetaDbServer
 */
public synchronized SimulationController getSimulationController() {
	VCellThreadChecker.checkRemoteInvocation();
	if (simulationController!=null){
		return simulationController;
	}else if (getVcellConnection()==null){
		throw new RuntimeException("cannot get Simulation Server, no VCell Connection\ntry Server->Reconnect");
	}else{
		try {
			simulationController = getVcellConnection().getSimulationController();
			listenForPolledStatus(simulationController);
			return simulationController;
		} catch (RemoteProxyException rexc) {
			lg.error(rexc);
			try {
				// one more time before we fail../
				simulationController = getVcellConnection().getSimulationController();
				listenForPolledStatus(simulationController);
				return simulationController;
			} catch (RemoteProxyException rexc2) {
				throw new RuntimeException("RemoteProxyException: "+rexc2.getMessage(), rexc2);
			}
		}
	}
}


/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 1:54:04 PM)
 * @return cbit.vcell.server.URLFinder
 */
public synchronized User getUser() {
	if (user!=null){
		return user;
	}else if (getVcellConnection()==null){
		return null;
	}else{
		// the connection's own record, no call to a server: asked often (on the event thread too) while not signed in,
		// when it is null
		try {
			user = getVcellConnection().getUserLoginInfo().getUser();
			return user;
		} catch (RemoteProxyException rexc) {
			throw new RuntimeException("RemoteProxyException: "+rexc.getMessage(), rexc);
		}
	}
}


/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 1:54:04 PM)
 * @return UserMetaDbServer
 */
/**
 * A VCell user is signed in to this session, with its credentials (docs/api-v2-anonymous-access-design.md §4.1):
 * connected with a user. A session that is not signed in is connected with none (no token, no user), and offline
 * has no connection. The one place the session's identity is decided; every login-only feature is gated on it,
 * never on a name.
 */
@Override
public boolean isSignedIn() {
	return getUser() != null;
}


public synchronized UserMetaDbServer getUserMetaDbServer() throws DataAccessException {
	VCellThreadChecker.checkRemoteInvocation();
	if (userMetaDbServer!=null){
		return userMetaDbServer;
	}else if (getVcellConnection()==null){
		throw new RuntimeException("cannot get Database Server, no VCell Connection\ntry Server->Reconnect");
	}else{
		try {
			userMetaDbServer = getVcellConnection().getUserMetaDbServer();
			return userMetaDbServer;
		} catch (RemoteProxyException rexc) {
			lg.error(rexc);
			try {
				// one more time before we fail../
				userMetaDbServer = getVcellConnection().getUserMetaDbServer();
				return userMetaDbServer;
			} catch (RemoteProxyException rexc2) {
				throw new DataAccessException("RemoteProxyException: "+rexc2.getMessage(), rexc2);
			}
		}
	}
}


/**
 * Insert the method's description here.
 * Creation date: (5/24/2004 8:19:36 PM)
 * @return cbit.vcell.client.UserPreferences
 */
public UserPreferences getUserPreferences() {
	return userPreferences;
}


/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 3:21:46 PM)
 * @return cbit.vcell.client.VCDataManager
 */
public VCDataManager getVCDataManager() {
	if (vcDataManager == null) {
		vcDataManager = new VCDataManager(this);
	}
	return vcDataManager;
}


/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 12:26:57 PM)
 * @return VCellConnection
 */
private VCellConnection getVcellConnection() {
	return vcellConnection;
}


/**
 * The hasListeners method was generated to support the propertyChange field.
 */
public synchronized boolean hasListeners(java.lang.String propertyName) {
	return getPropertyChange().hasListeners(propertyName);
}
/**
 * @return lazily created {@link Reconnector }
 */
private Reconnector getReconnector( ) {
	if (reconnector == null) {
		reconnector = new Reconnector(this);
	}
	return reconnector;
}

/**
 * commence automatic reconnect attempts
 */
void attemptReconnect( ) {
	getReconnector( ).start();
}

/**
 * attempt reconnect now
 */
void reconnect() {
	Reconnector rc = getReconnector();
	rc.notificationPause(true);
	try {
		switch (reconnectStat) {
		case NOT:
			reconnectStat = ReconnectStatus.FIRST;
			break;
		case FIRST:
			reconnectStat = ReconnectStatus.SUBSEQUENT;
			break;
		default:
		}
		InteractiveClientServerContext requester = defaultInteractiveContextProvider.getInteractiveContext();
		VCellConnection connection = connectToServer(requester,false);
		if (connection != null) { //success
			synchronized (connectionChangeLock) {
				changeConnection(requester,connection);
				rc.stop();
				asynchMessageManager.startPolling();
			}
			//
			// Only once the reconnect has succeeded -- a failed attempt says nothing about
			// the server's version, and this check makes an HTTP call of its own that the
			// retry loop should not repeat.
			//
			checkClientServerSoftwareVersion(requester,clientServerInfo,VersionCheck.AFTER_SERVER_CHANGED);
			return;
		}
		setConnectionStatus(new ClientConnectionStatus(getClientServerInfo().getUsername(), getClientServerInfo().getApihost(), getClientServerInfo().getApiport(), ConnectionStatus.DISCONNECTED));
	} finally {
		rc.notificationPause(false);
	}
}


/**
 * The removePropertyChangeListener method was generated to support the propertyChange field.
 */
public synchronized void removePropertyChangeListener(java.beans.PropertyChangeListener listener) {
	getPropertyChange().removePropertyChangeListener(listener);
}


/**
 * The removePropertyChangeListener method was generated to support the propertyChange field.
 */
public synchronized void removePropertyChangeListener(java.lang.String propertyName, java.beans.PropertyChangeListener listener) {
	getPropertyChange().removePropertyChangeListener(propertyName, listener);
}


/**
 * Insert the method's description here.
 * Creation date: (5/12/2004 4:45:19 PM)
 * @param newClientServerInfo cbit.vcell.client.server.ClientServerInfo
 */
//public void setClientServerInfo(ClientServerInfo newClientServerInfo) {
//	clientServerInfo = newClientServerInfo;
//}


/**
 * Sets the connectionStatus property (org.vcell.api.server.ConnectionStatus) value.
 * @param connectionStatus The new value for the property.
 * @see #getConnectionStatus
 */
private void setConnectionStatus(ClientConnectionStatus connectionStatus) {
	ConnectionStatus oldValue = fieldConnectionStatus;
	fieldConnectionStatus = connectionStatus;
	firePropertyChange(PROPERTY_NAME_CONNECTION_STATUS, oldValue, connectionStatus);
}

/**
 * Insert the method's description here.
 * Creation date: (5/13/2004 12:26:57 PM)
 * @param newVcellConnection VCellConnection
 * @throws DataAccessException
 */
private void setVcellConnection(VCellConnection newVcellConnection) {
	if (newVcellConnection != vcellConnection && simulationController instanceof SimulationControllerV2Facade oldFacade) {
		// the old connection's run-status poll stops with it (reconnect, logout, another user's login)
		oldFacade.close();
	}
	vcellConnection = newVcellConnection;
	user = null;
	simulationController = null;
	dataSetController = null;
	userMetaDbServer = null;

	if (vcellConnection == null) {
		return;
	}
	try {
		getUser();
		getSimulationController();
		getDataSetController();
		getUserMetaDbServer();
	} catch (DataAccessException ex) {
		throw new RuntimeException("DataAccessException: "+ex.getMessage(), ex);
	}
}


/**
 * calls {@link #sendErrorReport(Throwable, cbit.vcell.server.VCellConnection.ExtraContext)} with null ExtraContext
 * @param exception
 */
public void sendErrorReport(Throwable exception ) {
	sendErrorReport(exception, null);
}
/**
 * @param exception
 * @param extraContext may be null
 */
public void sendErrorReport(Throwable exception, VCellConnection.ExtraContext extraContext) {
	try {
		getVcellConnection().sendErrorReport(exception, extraContext);
	} catch (Exception ex) {
		lg.error(ex.getMessage(), ex);
	}
}

/**
 * start {@link Reconnector}, set status to {@link ConnectionStatus#DISCONNECTED}
 */
void setDisconnected() {
	getReconnector().start();
	setConnectionStatus(new ClientConnectionStatus(getClientServerInfo().getUsername(), getClientServerInfo().getApihost(), getClientServerInfo().getApiport(), ConnectionStatus.DISCONNECTED));
}

	public VCellApiClient getVCellApiClient(){
		if (vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory remoteProxyVCellConnectionFactory){
			return remoteProxyVCellConnectionFactory.getVCellApiClient();
		}
		throw new UnsupportedOperationException("This function should only be called with RemoteProxyVCellConnectionFactory");
	}

}
