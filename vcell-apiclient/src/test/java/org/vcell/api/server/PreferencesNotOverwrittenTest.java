package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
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
import cbit.vcell.client.server.UserPreferences;
import cbit.vcell.geometry.GeometryInfo;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.server.VCellConnection;

/**
 * Round 9, follow-up to 1: when the saved preferences could not be read at login, a later change of a preference never
 * replaces the saved preferences with the defaults plus that change. The save reads the saved preferences first and
 * merges the change onto them; if they still cannot be read, nothing is saved and the user is told, once.
 */
@Tag("Fast")
public class PreferencesNotOverwrittenTest {

    /** What the account has saved: warning 0 off, a last-used path. */
    private static final Preference[] SAVED = {new Preference("WARN0", "false"), new Preference("GEN_PREF0", "/saved/path")};

    private static final class Server {
        final AtomicBoolean readable = new AtomicBoolean(false);
        final List<Preference[]> replaced = new CopyOnWriteArrayList<>();
        final CountDownLatch replacedOnce = new CountDownLatch(1);
    }

    private static VCellConnection connection(User user, Server server) {
        UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getVCInfoContainer" -> new VCInfoContainer(user, new VCImageInfo[0], new GeometryInfo[0],
                            new MathModelInfo[0], new BioModelInfo[0]);
                    case "getPreferences" -> {
                        if (!server.readable.get()) {
                            throw new DataAccessException("/api/v2/users/me/preferences answered HTTP 503");
                        }
                        yield SAVED.clone();
                    }
                    case "replacePreferences" -> {
                        server.replaced.add((Preference[]) args[0]);
                        server.replacedOnce.countDown();
                        yield null;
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
        final List<String> warnings = new CopyOnWriteArrayList<>();

        @Override
        public void showErrorDialog(String errorMessage) {
            warnings.add("error: " + errorMessage);
        }

        @Override
        public void showWarningDialog(String warningMessage) {
            warnings.add(warningMessage);
        }

        @Override
        public void clearConnectWarning() {
        }

        @Override
        public void showConnectWarning(String message) {
        }
    }

    private static Map<String, String> asMap(Preference[] prefs) {
        Map<String, String> m = new TreeMap<>();
        for (Preference p : prefs) {
            m.put(p.getKey(), p.getValue());
        }
        return m;
    }

    private static ClientServerManager loggedInWithUnreadablePreferences(Server server, Requester requester) {
        ClientServerManager csm = new ClientServerManager(null,
                ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", "owner"), null, null);
        csm.changeConnection(requester, connection(new User("owner", new KeyValue("17")), server));
        assertEquals(ConnectionStatus.CONNECTED, csm.getConnectionStatus().getStatus());
        return csm;
    }

    @Test
    public void aChangeAfterAFailedReadIsMergedOntoTheSavedPreferences() throws Exception {
        Server server = new Server();
        ClientServerManager csm = loggedInWithUnreadablePreferences(server, new Requester());

        server.readable.set(true);   // the preferences service is back
        csm.getUserPreferences().setShowWarning(1, false);   // the user turns off another warning

        assertTrue(server.replacedOnce.await(10, TimeUnit.SECONDS), "the change is saved");
        assertEquals(Map.of("WARN0", "false", "GEN_PREF0", "/saved/path", "WARN1", "false"),
                asMap(server.replaced.get(0)), "the saved preferences plus the change, not the defaults plus the change");
        assertEquals(false, csm.getUserPreferences().getShowWarning(0), "the saved preferences are now held");
    }

    @Test
    public void aChangeIsNotSavedWhileTheSavedPreferencesCannotBeRead() throws Exception {
        Server server = new Server();
        Requester requester = new Requester();
        ClientServerManager csm = loggedInWithUnreadablePreferences(server, requester);

        csm.getUserPreferences().setShowWarning(1, false);
        csm.getUserPreferences().setShowWarning(2, false);

        long deadline = System.currentTimeMillis() + 10_000;
        while (!requester.warnings.contains(UserPreferences.CHANGE_NOT_SAVED_MESSAGE) && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        Thread.sleep(300);   // let the second save thread finish too
        assertEquals(List.of(), server.replaced, "nothing replaces the saved preferences");
        assertEquals(1, requester.warnings.stream().filter(UserPreferences.CHANGE_NOT_SAVED_MESSAGE::equals).count(),
                "told once, not once per change");
        assertEquals(false, csm.getUserPreferences().getShowWarning(1), "the change applies to this session");
    }
}
