package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.utils.Auth0ConnectionUtils;
import org.vcell.util.Preference;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;
import org.vcell.util.document.VCInfoContainer;

import cbit.image.VCImageInfo;
import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.server.InteractiveClientServerContext;
import cbit.vcell.geometry.GeometryInfo;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.server.VCellConnectionFactory;

/**
 * Review of #2404: a sign-in made while an automatic reconnect is in flight wins. The reconnect, built for the session
 * before (not signed in), finishes after the sign-in; it must not install its connection with no user, which would
 * leave the session "not signed in" while its REST calls carry the new token. A user-initiated connect stops the
 * reconnector and moves the connection generation on, so the stale attempt installs nothing.
 */
@Tag("Fast")
public class ReconnectRaceTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private ClientServerManager csm;

    @AfterEach
    public void tearDown() {
        if (csm != null) {
            csm.cleanup();
        }
    }

    private static final InteractiveClientServerContext QUIET = new InteractiveClientServerContext() {
        @Override public void showErrorDialog(String errorMessage) { }
        @Override public void showWarningDialog(String warningMessage) { }
        @Override public void clearConnectWarning() { }
        @Override public void showConnectWarning(String message) { }
    };

    /** A connection for {@code user} (null: not signed in). */
    static VCellConnection connection(User user) {
        UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getVCInfoContainer" -> new VCInfoContainer(user, new VCImageInfo[0], new GeometryInfo[0],
                            new MathModelInfo[0], new BioModelInfo[0]);
                    case "getPreferences" -> new Preference[0];
                    default -> null;
                });
        UserLoginInfo login = new UserLoginInfo(user == null ? null : user.getName());
        if (user != null) {
            login.setUser(user);
        }
        return (VCellConnection) Proxy.newProxyInstance(VCellConnection.class.getClassLoader(),
                new Class<?>[]{VCellConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getUserMetaDbServer" -> db;
                    case "getUserLoginInfo" -> login;
                    case "toString" -> "connection of " + user;
                    default -> null;
                });
    }

    /** A session connected without signing in, whose sign-in connects ({@code signInFails} false) or fails. */
    private ClientServerManager anonymousSession(boolean signInFails) throws Exception {
        VCellConnectionFactory factory = userLoginInfo -> {
            if (userLoginInfo.getUserName() == null) {
                return connection(null);
            }
            if (signInFails) {
                throw new RuntimeException("v0 is down: no legacy token");
            }
            return connection(OWNER);
        };
        VCellApiClient api = new VCellApiClient("localhost", 1, "/api/v0") {
            @Override
            public String getVCellUserNameFromAuth0Mapping() {
                return OWNER.getName();
            }
        };
        ClientServerManager session = new ClientServerManager(factory, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", null),
                () -> QUIET, new Auth0ConnectionUtils(api));
        session.getAsynchMessageManager();
        session.setVersionCheck("Alpha_Version_devel_build_x", () -> new VersionInfo(null, null, null, null));
        session.connect(QUIET);
        assertEquals(ConnectionStatus.CONNECTED, session.getConnectionStatus().getStatus(), "connected, not signed in");
        return session;
    }

    @Test
    public void aSignInThatConnectsStopsTheReconnector() throws Exception {
        csm = anonymousSession(false);
        csm.getConnectionStatus().getReconnector().start();   // reconnecting, as after a dropped poll
        csm.connectNewServer(QUIET, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", OWNER.getName()));
        assertTrue(csm.isSignedIn());
        assertFalse(csm.getConnectionStatus().getReconnector().isActive(), "connected: nothing left to retry");
    }

    @Test
    public void aSignInThatFailsKeepsReconnecting() throws Exception {
        csm = anonymousSession(true);
        csm.connectNewServer(QUIET, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", OWNER.getName()));
        assertEquals(ConnectionStatus.DISCONNECTED, csm.getConnectionStatus().getStatus());
        assertTrue(csm.getConnectionStatus().getReconnector().isActive(), "the failed sign-in is retried, as any lost connection");
    }

    @Test
    public void aSignInDuringAnAutomaticReconnectWins() throws Exception {
        CountDownLatch reconnectBuilding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // the reconnect's connection (no user name: the session before) waits until the sign-in has connected
        VCellConnectionFactory factory = userLoginInfo -> {
            if (userLoginInfo.getUserName() == null) {
                reconnectBuilding.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return connection(null);
            }
            return connection(OWNER);
        };
        VCellApiClient api = new VCellApiClient("localhost", 1, "/api/v0") {
            @Override
            public String getVCellUserNameFromAuth0Mapping() {
                return OWNER.getName();
            }
        };
        csm = new ClientServerManager(factory, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", null),
                () -> QUIET, new Auth0ConnectionUtils(api));
        csm.getAsynchMessageManager();
        csm.setVersionCheck("Alpha_Version_devel_build_x", () -> new VersionInfo(null, null, null, null));

        Thread reconnect = new Thread(csm::reconnect, "automatic reconnect");
        reconnect.start();
        assertTrue(reconnectBuilding.await(10, TimeUnit.SECONDS), "the automatic reconnect is building its connection");

        csm.connectNewServer(QUIET, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", OWNER.getName()));
        assertTrue(csm.isSignedIn(), "signed in");

        release.countDown();   // the stale reconnect finishes now
        reconnect.join(10_000);
        assertTrue(csm.isSignedIn(), "the sign-in stays: the stale reconnect installed nothing");
        assertEquals(OWNER, csm.getUser());
        assertEquals(ConnectionStatus.CONNECTED, csm.getConnectionStatus().getStatus());
    }
}
