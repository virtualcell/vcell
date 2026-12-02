package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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

/**
 * The session's one identity value (docs/api-v2-anonymous-access-design.md §4.1, step 3): signed in means a VCell user
 * is connected with its credentials. Offline is not signed in, and neither is the shared guest account; every
 * login-only feature is gated on this value, never on a name. The document manager answers the same.
 */
@Tag("Fast")
public class SignedInSessionTest {

    private static VCellConnection connection(User user) {
        UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getVCInfoContainer" -> new VCInfoContainer(user, new VCImageInfo[0], new GeometryInfo[0],
                            new MathModelInfo[0], new BioModelInfo[0]);
                    case "getPreferences" -> new Preference[0];
                    case "toString" -> "fake UserMetaDbServer";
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
                    case "toString" -> "fake VCellConnection";
                    default -> null;
                });
    }

    private static final InteractiveClientServerContext QUIET = new InteractiveClientServerContext() {
        @Override public void showErrorDialog(String errorMessage) { }
        @Override public void showWarningDialog(String warningMessage) { }
        @Override public void clearConnectWarning() { }
        @Override public void showConnectWarning(String message) { }
    };

    private static ClientServerManager session(String userName) {
        return new ClientServerManager(null, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", userName), null, null);
    }

    @Test
    public void offlineIsNotSignedIn() {
        ClientServerManager csm = session(null);
        assertFalse(csm.isSignedIn());
        assertFalse(csm.getDocumentManager().isSignedIn());
    }

    @Test
    public void aConnectedUserIsSignedIn() {
        ClientServerManager csm = session("owner");
        csm.changeConnection(QUIET, connection(new User("owner", new KeyValue("17"))));
        assertTrue(csm.isSignedIn());
        assertTrue(csm.getDocumentManager().isSignedIn());

        csm.cleanup(); // logged out
        assertFalse(csm.isSignedIn());
    }

    @Test
    public void connectedWithNoUserIsNotSignedIn() {
        ClientServerManager csm = session(null);
        csm.changeConnection(QUIET, connection(null));
        assertTrue(csm.isStatusConnected(), "connected, without signing in");
        assertFalse(csm.isSignedIn());
        assertFalse(csm.getDocumentManager().isSignedIn());
    }
}
