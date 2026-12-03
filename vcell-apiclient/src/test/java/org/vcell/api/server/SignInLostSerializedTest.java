package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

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
 * Round 9, 4: a lost sign-in's disconnect runs on a thread of its own ({@code vcell-sign-in-lost}). It is serialized
 * with a connect, so a connect in progress is not undone half-way (or the disconnect undone by the connect's end), and
 * a sign-in lost on a connection since replaced by a new login changes nothing.
 */
@Tag("Fast")
public class SignInLostSerializedTest {

    /** A connection whose preferences read waits for {@code preferencesAnswer}. */
    private static VCellConnection connection(CountDownLatch inPreferences, CountDownLatch preferencesAnswer) {
        User user = new User("owner", new KeyValue("17"));
        UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getVCInfoContainer" -> new VCInfoContainer(user, new VCImageInfo[0], new GeometryInfo[0],
                            new MathModelInfo[0], new BioModelInfo[0]);
                    case "getPreferences" -> {
                        inPreferences.countDown();
                        preferencesAnswer.await(10, TimeUnit.SECONDS);
                        yield new Preference[0];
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

    private static ClientServerManager manager() {
        return new ClientServerManager(null, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", "owner"), null, null);
    }

    @Test
    public void aSignInLostDuringAConnectIsAppliedAfterItNotUndoneByIt() throws Exception {
        ClientServerManager csm = manager();
        Requester requester = new Requester();
        CountDownLatch inPreferences = new CountDownLatch(1);
        CountDownLatch preferencesAnswer = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        Thread connecting = new Thread(() -> {
            try {
                csm.changeConnection(requester, connection(inPreferences, preferencesAnswer));
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "connecting");
        connecting.start();
        assertTrue(inPreferences.await(10, TimeUnit.SECONDS), "the connect is under way");

        // the sign-in is lost while the connect is under way, on a thread of its own as in production
        Thread lost = new Thread(() -> csm.signInLost(requester), "vcell-sign-in-lost");
        lost.start();
        lost.join(500);   // without serialization, the disconnect finishes here, before the connect does
        preferencesAnswer.countDown();
        connecting.join(10_000);
        lost.join(10_000);

        assertFalse(connecting.isAlive());
        assertFalse(lost.isAlive());
        assertEquals(null, failure.get());
        assertEquals(ConnectionStatus.NOT_CONNECTED, csm.getConnectionStatus().getStatus(),
                "the lost sign-in is not undone by the end of the connect");
        assertEquals(List.of(ClientServerManager.SIGN_IN_LOST_MESSAGE), requester.warnings);
    }

    @Test
    public void aSignInLostOnAReplacedConnectionChangesNothing() {
        ClientServerManager csm = manager();
        Requester requester = new Requester();
        CountDownLatch answered = new CountDownLatch(0);
        csm.changeConnection(requester, connection(new CountDownLatch(1), answered));
        long lostOn = csm.connectionGeneration();

        csm.changeConnection(requester, connection(new CountDownLatch(1), answered));   // a new login
        csm.signInLost(requester, lostOn);

        assertEquals(ConnectionStatus.CONNECTED, csm.getConnectionStatus().getStatus());
        assertEquals(List.of(), requester.warnings);
    }
}
