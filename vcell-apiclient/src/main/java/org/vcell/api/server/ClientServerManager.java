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
import org.vcell.api.client.ClientTooOldWatch;
import org.vcell.api.client.SignInWatch;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.mapping.meta.ClientVersions;
import org.vcell.api.mapping.meta.VersionInfoMapper;
import org.vcell.api.messaging.RemoteProxyVCellConnectionFactory;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.api.utils.Auth0ConnectionUtils;
import org.vcell.util.Compare;
import org.vcell.util.DataAccessException;
import org.vcell.util.VCellThreadChecker;
import org.vcell.util.document.User;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.VCellSoftwareVersion;

import java.io.IOException;
import java.net.URL;
import java.time.Duration;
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

	/**
	 * This desktop's VCell version and the current one its site offers ({@code currentClientVersion} of
	 * {@code GET /api/v2/version}, by default the server's version), when this desktop's release (MAJOR, MINOR, PATCH)
	 * is older: the non-blocking "newer version available" notice. {@code recommended}: it is below the version
	 * the site recommends, so the notice is a warning.
	 */
	public record VersionMismatch(VCellSoftwareVersion client, VCellSoftwareVersion server, boolean recommended) {}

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
		// a 426 client-too-old mid-session (the site raised its minimum client version): disconnect and ask the user,
		// once, to update; on a thread of its own, for the connection it happened on, like a lost sign-in
		watchClientTooOld(remote.getVCellApiClient().getClientTooOldWatch(), () -> {
			long generation = connectionGeneration.get();
			Thread t = new Thread(() -> clientTooOld(defaultInteractiveContextProvider == null ? null
					: defaultInteractiveContextProvider.getInteractiveContext(), generation), "vcell-client-too-old");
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
/**
 * Before a connect or reconnect: what the session's client without credentials marked sign-in-only is asked again.
 * The connect path's own reads (the model lists) would otherwise be refused locally on every attempt, and the session
 * could never reconnect.
 */
private void clearSignInOnlyMarks() {
	if (vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory remote) {
		remote.getVCellApiClient().clearSignInOnlyOperations();
	}
}

void connected() {
	SignInWatch watch = signInWatch;
	if (watch != null) {
		watch.signedIn();
	}
	// not signed in: what an earlier connection found sign-in-only is asked again (an outage's 401s do not outlive it)
	if (vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory remote) {
		remote.getVCellApiClient().clearSignInOnlyOperations();
	}
	ClientTooOldWatch tooOld = clientTooOldWatch;
	if (tooOld != null) {
		tooOld.rearm();
	}
}

/** The watch on the server refusing this desktop as too old mid-session (null for a local connection). */
private ClientTooOldWatch clientTooOldWatch = null;

/** Listens to this watch (production: the API client's; tests: their own). */
void watchClientTooOld(ClientTooOldWatch watch, Runnable onTooOld) {
	this.clientTooOldWatch = watch;
	watch.setListener(onTooOld);
}

/**
 * The server answered {@code 426 client-too-old} mid-session: the site's minimum client version was raised above this
 * desktop's (migration plan D-16, decision C). As for a lost sign-in ({@link #signInLost}), serialized with
 * {@link #changeConnection} and only for the connection {@code generation} it happened on: polling stops, the
 * connection is dropped without automatic reconnects, and the user gets the blocking must-update dialog, once (the
 * watch reports once per connection). Offline work goes on; a later connect is refused by the check at connect.
 */
void clientTooOld(InteractiveClientServerContext requester, long generation) {
	synchronized (connectionChangeLock) {
		if (generation != connectionGeneration.get()) {
			lg.info("a 426 client-too-old came on a connection that has since been replaced or dropped; nothing to do");
			return;
		}
		lg.warn("the server refused this VCell version as too old; disconnecting and asking the user to update");
		getAsynchMessageManager().stopPolling();
		cleanup();
	}
	// outside the lock: the download URL may need the server, and the dialog waits for the user
	if (requester != null) {
		requester.showMustUpdateDialog(ClientVersionCheck.MUST_UPDATE_MESSAGE, downloadUrl(readVersionInfoOrNull()));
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
		} catch (DataAccessException | SignInRequiredException exc) {
			// unlikely, since we just connected, but it looks like we did loose the connection... (or, not signed in, a
			// read of the connect path was refused for want of a sign-in: a failed connect, not an error escaping it)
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

/** Reads {@code GET /api/v2/version} (production: the API client; tests: their own). */
@FunctionalInterface
interface VersionSource {
	VersionInfo read() throws Exception;
}

/** How long the version check waits for {@code GET /api/v2/version}. */
static final Duration VERSION_TIMEOUT = Duration.ofSeconds(20);

/** Tests: the version source, and this desktop's version (null: the {@code vcell.softwareVersion} property). */
private volatile VersionSource versionSource = null;
private volatile String clientVersionForTests = null;

/** The last answer of {@code GET /api/v2/version}, for the download URL of a mid-session 426. */
private volatile VersionInfo lastVersionInfo = null;

/**
 * What can be installed, as the published installers say (install4j's {@code updates.xml}).
 *
 * @param known      whether it could be read; not for a source build, or without a network
 * @param newVersion the version of a newer installer for this platform, or null if there is none
 */
public record PublishedUpdate(boolean known, String newVersion) {
	public static final PublishedUpdate UNKNOWN = new PublishedUpdate(false, null);
}

private volatile java.util.function.Supplier<PublishedUpdate> publishedUpdateSource = () -> PublishedUpdate.UNKNOWN;

/** Where to ask for the published installers. The desktop sets it; this module has no installer runtime. */
public void setPublishedUpdateSource(java.util.function.Supplier<PublishedUpdate> source) {
	this.publishedUpdateSource = source;
}

private PublishedUpdate publishedUpdate() {
	try {
		PublishedUpdate published = publishedUpdateSource.get();
		return published == null ? PublishedUpdate.UNKNOWN : published;
	} catch (Throwable e) { // LinkageError too: a source build has no installer runtime
		lg.warn("could not read which VCell installers are published", e);
		return PublishedUpdate.UNKNOWN;
	}
}

/** How long starting VCell may wait for the version check that decides whether to offer an update. */
static final Duration START_VERSION_TIMEOUT = Duration.ofSeconds(5);

/**
 * Whether to offer the update before VCell's windows open: only if the site requires or recommends it. Asks the server,
 * without connecting or signing in. False if it can't be asked: starting VCell must not depend on it, and connecting
 * checks the minimum again.
 */
public boolean isUpdateToBeOfferedAtStart() {
	String clientSoftwareVersion = clientSoftwareVersion();
	if (clientSoftwareVersion == null || clientSoftwareVersion.toLowerCase().contains("devel")) {
		return false;
	}
	VersionSource source = versionSource;
	if (source == null && vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory remote) {
		source = () -> remote.getVCellApiClient().getVersionInfo(START_VERSION_TIMEOUT);
	}
	if (source == null) {
		return false;
	}
	try {
		return ClientVersionCheck.offerUpdateAtStart(clientSoftwareVersion, source.read());
	} catch (Exception e) {
		lg.warn("could not read the server's version at start-up; not offering an update: " + e.getMessage());
		return false;
	}
}

/** Tests: read the server's version from {@code source}, as a desktop of version {@code clientVersion}. */
void setVersionCheck(String clientVersion, VersionSource source) {
	this.clientVersionForTests = clientVersion;
	this.versionSource = source;
}

/** Why a connect was refused by the version check (null: not refused). */
enum VersionRefusal { MUST_UPDATE, SERVER_TOO_OLD }

private String clientSoftwareVersion() {
	String v = clientVersionForTests;
	return v != null ? v : System.getProperty(PropertyLoader.vcellSoftwareVersion);
}

/** The version source of this session, or null for a connection with no API client (a local connection). */
private VersionSource versionSource() {
	VersionSource source = versionSource;
	if (source == null && vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory remote) {
		source = () -> remote.getVCellApiClient().getVersionInfo(VERSION_TIMEOUT);
	}
	return source;
}

/** {@code GET /api/v2/version}, or null if it could not be read (logged). */
private VersionInfo readVersionInfoOrNull() {
	VersionSource source = versionSource();
	if (source != null) {
		try {
			VersionInfo info = source.read();
			lastVersionInfo = info;
			return info;
		} catch (Exception e) {
			lg.warn("could not read the server's version (GET /api/v2/version): " + e.getMessage());
		}
	}
	return lastVersionInfo;
}

/** Where to download the current desktop: the server's answer, or vcell.org. */
static String downloadUrl(VersionInfo info) {
	return info != null && info.downloadUrl() != null && !info.downloadUrl().isBlank()
			? info.downloadUrl() : VersionInfoMapper.DEFAULT_DOWNLOAD_URL;
}

/**
 * The version check at connect (migration plan D-16, decision C; decision B), from {@code GET /api/v2/version}; a
 * master-line desktop no longer reads {@code /api/v0/swversion}. Returns why the connect is refused, or null to
 * connect:
 * <ul>
 *   <li>below the site's minimum client version: {@link VersionRefusal#MUST_UPDATE};</li>
 *   <li>a server of an older release (MAJOR.MINOR.PATCH) than this desktop, or a server without the endpoint
 *       ({@code 404}: it predates it, so it is older): {@link VersionRefusal#SERVER_TOO_OLD};</li>
 *   <li>a release below the current one, or below the minimum recommended version: connect, with a notice
 *       ({@link #PROPERTY_VERSION_MISMATCH}), once its installer is published; a dialog only when the update is
 *       recommended and the server was updated underneath a running client;</li>
 *   <li>the endpoint failing otherwise ({@code 5xx}, the network, an unreadable answer): connect, as the
 *       {@code /swversion} check did; the failure is logged.</li>
 * </ul>
 * Developer builds and local connections are not checked. The refusal's dialog is the caller's
 * ({@link #showVersionRefusal}), after it has dropped the connection.
 */
private VersionRefusal checkClientServerSoftwareVersion(InteractiveClientServerContext requester, ClientServerInfo clientServerInfo, VersionCheck when) {
	String clientSoftwareVersion = clientSoftwareVersion();
	if (clientSoftwareVersion != null &&  clientSoftwareVersion.toLowerCase().contains("devel") ) {
		return null;
	}
	if (clientServerInfo.getServerType() != ServerType.SERVER_REMOTE) {
		return null;
	}
	VersionSource source = versionSource();
	if (source == null) {
		return null;
	}
	VersionInfo info;
	try {
		info = source.read();
	} catch (ApiException e) {
		if (e.getCode() == 404) {
			lg.warn("the server has no GET /api/v2/version: it is older than this VCell (" + clientSoftwareVersion + ")");
			return VersionRefusal.SERVER_TOO_OLD;
		}
		lg.warn("could not read the server's version (GET /api/v2/version, HTTP " + e.getCode() + "); connecting without the version check", e);
		return null;
	} catch (Exception e) {
		lg.warn("could not read the server's version (GET /api/v2/version); connecting without the version check", e);
		return null;
	}
	lastVersionInfo = info;
	ClientVersionCheck.Outcome outcome = ClientVersionCheck.evaluate(clientSoftwareVersion, info);
	switch (outcome) {
		case MUST_UPDATE -> {
			lg.warn("this VCell (" + clientSoftwareVersion + ") is below the site's minimum client version ("
					+ info.minimumClientVersion() + "): not connecting");
			return VersionRefusal.MUST_UPDATE;
		}
		case SERVER_TOO_OLD -> {
			lg.warn("the server (" + info.serverVersion() + ") is older than this VCell (" + clientSoftwareVersion + "): not connecting");
			return VersionRefusal.SERVER_TOO_OLD;
		}
		case UPDATE_AVAILABLE, UPDATE_RECOMMENDED -> {
			boolean recommended = outcome == ClientVersionCheck.Outcome.UPDATE_RECOMMENDED;
			String current = info.currentClientVersion() != null ? info.currentClientVersion() : info.serverVersion();
			PublishedUpdate published = publishedUpdate();
			if (published.known() && published.newVersion() == null) {
				// The server is updated before its installers are published: until then there is nothing to install.
				lg.info("the site's current client version is " + current + ", but no newer installer is published yet");
				setVersionMismatch(null);
				return null;
			}
			if (published.newVersion() != null && ClientVersions.isKnown(published.newVersion())) {
				current = published.newVersion();
			}
			VCellSoftwareVersion clientVersion = VCellSoftwareVersion.fromString(clientSoftwareVersion);
			VCellSoftwareVersion currentVersion = VCellSoftwareVersion.fromString(ClientVersions.softwareVersionString(current));
			VersionMismatch previous = this.versionMismatch;
			setVersionMismatch(new VersionMismatch(clientVersion, currentVersion, recommended));
			//
			// A notice, not a dialog, at every login and reconnect. A recommended update was offered when VCell started;
			// a dialog is kept for one that became recommended because the server was updated underneath a running client,
			// which may have unsaved work: only when it is new since the last check, not at each automatic reconnect. It
			// is shown on a thread of its own, so the reconnect does not wait for the user.
			//
			boolean changed = previous == null || !previous.recommended()
					|| !String.valueOf(previous.server().getSoftwareVersionString()).equals(currentVersion.getSoftwareVersionString());
			if (recommended && when == VersionCheck.AFTER_SERVER_CHANGED && changed) {
				showNotice(requester, "The VCell server was updated while you were working, and a newer VCell ("
						+ currentVersion.getDescription() + ") is recommended.\n\n"
						+ "Please save your work, then restart VCell to install it.");
			}
			return null;
		}
		default -> {
			setVersionMismatch(null);
			return null;
		}
	}
}

/** The blocking dialog of a refused connect. */
private void showVersionRefusal(InteractiveClientServerContext requester, VersionRefusal refusal) {
	if (requester == null) {
		return;
	}
	switch (refusal) {
		case MUST_UPDATE -> requester.showMustUpdateDialog(ClientVersionCheck.MUST_UPDATE_MESSAGE, downloadUrl(lastVersionInfo));
		case SERVER_TOO_OLD -> requester.showErrorDialog(ClientVersionCheck.SERVER_TOO_OLD_MESSAGE);
	}
}

/**
 * A connect refused by the version check: whatever connection there was is dropped (no polling, no automatic
 * reconnects), so the desktop works offline, and the user gets the blocking dialog.
 */
private void refuseConnection(InteractiveClientServerContext requester, VersionRefusal refusal) {
	synchronized (connectionChangeLock) {
		cleanup();
	}
	showVersionRefusal(requester, refusal);
}

/**
 * As {@link #refuseConnection}, for an automatic reconnect: that runs on the {@link Reconnector}'s task thread, which
 * {@link #cleanup()} interrupts when it stops the reconnector ({@code cancel(true)}), so the blocking dialog is shown
 * on a thread of its own, as {@link #showNotice} does.
 */
private void refuseReconnection(InteractiveClientServerContext requester, VersionRefusal refusal) {
	synchronized (connectionChangeLock) {
		cleanup();
	}
	Thread t = new Thread(() -> showVersionRefusal(requester, refusal), "vcell-version-refusal");
	t.setDaemon(true);
	t.start();
}

/** The client's and server's versions, if the last check found them not matching; otherwise null. */
public VersionMismatch getVersionMismatch() {
	return versionMismatch;
}

private void setVersionMismatch(VersionMismatch newValue) {
	VersionMismatch oldValue = versionMismatch;
	if (oldValue != null && newValue != null // the same versions, checked again: nothing new to tell
			&& oldValue.recommended() == newValue.recommended()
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
	connect(requester, true);
}

/**
 * Connects ({@link #connect(InteractiveClientServerContext)}). Any automatic reconnect still in flight is made stale
 * first (the connection generation moves on, so {@link #reconnect()} will not install what it was building: a
 * sign-in is never followed by a connection built for the session before, with no user). If {@code stopReconnecting}
 * (a sign-in, a login, a new server: anything but Server > Reconnect, which keeps the reconnector going until it
 * succeeds), the reconnector is stopped once the new connection is installed; if this connect fails where a connection
 * had been, the reconnector is started, so a failed sign-in is retried rather than left disconnected.
 */
private void connect(InteractiveClientServerContext requester, boolean stopReconnecting) {
	synchronized (connectionChangeLock) {
		// an automatic reconnect in flight is stale from now on: it cannot install over this connect
		connectionGeneration.incrementAndGet();
	}
	// a sign-in in progress that was never committed (its dispatch cancelled, say) is dropped
	abandonPendingSignIn();
	clearSignInOnlyMarks();
	asynchMessageManager.stopPolling();
	reconnectStat = ReconnectStatus.NOT;
	VersionRefusal refusal = checkClientServerSoftwareVersion(requester,clientServerInfo,VersionCheck.ON_CONNECT);
	if (refusal != null) {
		refuseConnection(requester, refusal);
		return;
	}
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
			// connected: only now is the reconnector no longer needed (a sign-in, a login, a new server)
			if (stopReconnecting && reconnector != null) {
				reconnector.stop();
			}
			//start polling if haven't already
			asynchMessageManager.startPolling();
		} else if (stopReconnecting && fieldConnectionStatus.getStatus() == ConnectionStatus.DISCONNECTED) {
			// the connect failed where a connection had been (a sign-in with v0 down, say): keep trying, as after any
			// lost connection, rather than leave the session disconnected with nothing retrying
			getReconnector().start();
		}
	}
}

/** Drops a browser sign-in that was begun but never committed ({@link org.vcell.api.client.VCellApiClient#abandonSignIn}). */
private void abandonPendingSignIn() {
	if (vcellConnectionFactory instanceof RemoteProxyVCellConnectionFactory remote) {
		remote.getVCellApiClient().abandonSignIn();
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
		connect(requester, false);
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
					getClientServerInfo().getApihost(), getClientServerInfo().getApiport(), user);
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
/**
 * The progress of a background time-series job read over API v2 is reported by the facade, not by the data service:
 * it goes to this session's AsynchMessageManager, which delivers it to the viewers' DataJobListeners as the service's
 * events were (docs/api-v2-time-series-design.md §6.2).
 */
private void deliverDataJobEvents(DataSetController controller) {
	if (controller instanceof org.vcell.api.messaging.LocalDataSetControllerMessaging) {
		((org.vcell.api.messaging.LocalDataSetControllerMessaging) controller).setDataJobEvents(event -> getAsynchMessageManager().fireDataJobEvent(event));
		// exports over v2: the event poll follows them (docs/api-v2-exports-postprocessing-design.md §6)
		getAsynchMessageManager().setExportsV2(((org.vcell.api.messaging.LocalDataSetControllerMessaging) controller).exportsV2());
	}
}

/**
 * The session's exports over v2, for the download of their files; null before any data set controller. Read from
 * the event manager, which keeps the latest across a reconnect (the data set controller is null during one).
 */
public org.vcell.api.messaging.ExportsV2Facade getExportsV2() {
	return getAsynchMessageManager().getExportsV2();
}

public synchronized DataSetController getDataSetController() throws DataAccessException {
	VCellThreadChecker.checkRemoteInvocation();
	if (dataSetController!=null){
		return dataSetController;
	}else if (getVcellConnection()==null){
		throw new RuntimeException("cannot get Simulation Data Server, no VCell Connection\ntry Server->Reconnect");
	}else{
		try {
			dataSetController = getVcellConnection().getDataSetController();
			deliverDataJobEvents(dataSetController);
			return dataSetController;
		} catch (RemoteProxyException rexc) {
			lg.error(rexc);
			try {
				// one more time before we fail../
				dataSetController = getVcellConnection().getDataSetController();
				deliverDataJobEvents(dataSetController);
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
	clearSignInOnlyMarks();
	// a connect made meanwhile (a sign-in, a logout) moves the generation on: this attempt then installs nothing
	long generation = connectionGeneration.get();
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
			//
			// Only once the server answers -- a failed attempt says nothing about the server's
			// version, and this check makes an HTTP call of its own that the retry loop should
			// not repeat. Before the new connection is used: a refused one is never started.
			//
			VersionRefusal refusal = checkClientServerSoftwareVersion(requester,clientServerInfo,VersionCheck.AFTER_SERVER_CHANGED);
			if (refusal != null) {
				refuseReconnection(requester, refusal);
				return;
			}
			synchronized (connectionChangeLock) {
				if (generation != connectionGeneration.get()) {
					lg.info("an automatic reconnect finished after a newer connect or a logout; its connection is dropped");
					return;
				}
				changeConnection(requester,connection);
				if (fieldConnectionStatus.getStatus() == ConnectionStatus.CONNECTED) {
					rc.stop();
					asynchMessageManager.startPolling();
				}
				// otherwise the connection failed as it started (DISCONNECTED): the reconnector keeps trying
			}
			return;
		}
		synchronized (connectionChangeLock) {
			if (generation != connectionGeneration.get()) {
				return; // a newer connect owns the status now
			}
			setConnectionStatus(new ClientConnectionStatus(getClientServerInfo().getUsername(), getClientServerInfo().getApihost(), getClientServerInfo().getApiport(), ConnectionStatus.DISCONNECTED));
		}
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
