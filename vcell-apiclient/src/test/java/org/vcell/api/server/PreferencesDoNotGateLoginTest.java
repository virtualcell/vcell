package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.BioModelInfo;
import cbit.vcell.geometry.GeometryInfo;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;
import cbit.image.VCImageInfo;
import org.vcell.util.document.VCInfoContainer;

import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.server.InteractiveClientServerContext;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.server.VCellConnection;

/**
 * Round 9, 1: reading the user's saved preferences (v2 preferences 5xx, 4xx or an answer that cannot be read) never
 * gates the connection. The failure is logged, the defaults are kept, the session stays connected, and the user is
 * told without the login waiting on it.
 */
@Tag("Fast")
public class PreferencesDoNotGateLoginTest {

    private static VCellConnection connection(User user, Exception preferencesFailure) {
        UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getVCInfoContainer" -> new VCInfoContainer(user, new VCImageInfo[0], new GeometryInfo[0],
                            new MathModelInfo[0], new BioModelInfo[0]);
                    case "getPreferences" -> {
                        throw preferencesFailure;
                    }
                    case "toString" -> "fake UserMetaDbServer";
                    default -> null;
                });
        UserLoginInfo login = new UserLoginInfo(user.getName());
        login.setUser(user);
        return (VCellConnection) Proxy.newProxyInstance(VCellConnection.class.getClassLoader(),
                new Class<?>[]{VCellConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getUserMetaDbServer" -> db;
                    case "getUserLoginInfo" -> login;
                    case "toString" -> "fake VCellConnection";
                    default -> null;
                });
    }

    private static final class Requester implements InteractiveClientServerContext {
        final List<String> errors = new CopyOnWriteArrayList<>();
        final List<String> warnings = new CopyOnWriteArrayList<>();
        final CountDownLatch warned = new CountDownLatch(1);

        @Override
        public void showErrorDialog(String errorMessage) {
            errors.add(errorMessage);
        }

        @Override
        public void showWarningDialog(String warningMessage) {
            warnings.add(warningMessage);
            warned.countDown();
        }

        @Override
        public void clearConnectWarning() {
        }

        @Override
        public void showConnectWarning(String message) {
        }
    }

    @Test
    public void aPreferencesFailureKeepsTheDefaultsAndStaysConnected() throws Exception {
        for (Exception failure : List.of(
                new DataAccessException("/api/v2/users/me/preferences answered HTTP 503"),
                new DataAccessException("/api/v2/users/me/preferences answered HTTP 400"),
                new DataAccessException("the preferences answer could not be read"))) {
            User user = new User("owner", new KeyValue("17"));
            ClientServerManager csm = new ClientServerManager(null,
                    ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", "owner"), null, null);
            Requester requester = new Requester();

            csm.changeConnection(requester, connection(user, failure));

            assertEquals(ConnectionStatus.CONNECTED, csm.getConnectionStatus().getStatus(),
                    "the login goes on: " + failure.getMessage());
            assertEquals(List.of(), requester.errors, "no 'Server connection failed'");
            assertTrue(requester.warned.await(10, TimeUnit.SECONDS), "the user is told, without the login waiting");
            assertEquals(List.of(ClientServerManager.PREFERENCES_NOT_LOADED_MESSAGE), requester.warnings);
        }
    }
}
