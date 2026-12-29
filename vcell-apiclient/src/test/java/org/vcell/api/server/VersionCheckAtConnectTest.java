package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.ClientTooOldWatch;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.restclient.ApiException;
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
import org.vcell.util.Preference;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.server.VCellConnectionFactory;

/**
 * The desktop's version check at connect, from {@code GET /api/v2/version} (migration plan D-16, decision C; decision
 * B): below the minimum it does not connect and shows the must-update dialog; against an older server it does not
 * connect; between the minimum and the current version it connects with the notice; when the endpoint fails it
 * connects as before. A {@code 426} mid-session disconnects and shows the must-update dialog once. Each refusal has its
 * negative control (the same desktop allowed to connect).
 */
@Tag("Fast")
public class VersionCheckAtConnectTest {

    static final String SERVER = "Rel_Version_8.3.7_build_07";
    static final String URL = "https://vcell.example.org/download";

    private ClientServerManager csm;

    @AfterEach
    public void tearDown() {
        if (csm != null) {
            csm.cleanup();
        }
    }

    /** What the user was shown. */
    private static final class Requester implements InteractiveClientServerContext {
        final List<String> errors = new CopyOnWriteArrayList<>();
        final List<String> warnings = new CopyOnWriteArrayList<>();
        final List<String> mustUpdate = new CopyOnWriteArrayList<>();
        /** For each dialog: the name of the thread it was shown on, and whether that thread was interrupted. */
        final List<String> dialogThreads = new CopyOnWriteArrayList<>();
        final CountDownLatch dialogShown = new CountDownLatch(1);

        private void shown() {
            dialogThreads.add(Thread.currentThread().getName() + (Thread.currentThread().isInterrupted() ? " (interrupted)" : ""));
            dialogShown.countDown();
        }

        @Override
        public void showErrorDialog(String errorMessage) {
            errors.add(errorMessage);
            shown();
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
            warnings.add("connect: " + message);
        }

        @Override
        public void showMustUpdateDialog(String message, String downloadUrl) {
            mustUpdate.add(message + " " + downloadUrl);
            shown();
        }
    }

    /**
     * Counts connections made; each is a fake connection of a session that is not signed in (no user, so no Auth0
     * mapping is asked for: anonymous-access design §4.2), which is checked like any other.
     */
    private static final class Factory implements VCellConnectionFactory {
        final AtomicInteger made = new AtomicInteger();

        @Override
        public VCellConnection createVCellConnection(UserLoginInfo userLoginInfo) {
            made.incrementAndGet();
            UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                    new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getVCInfoContainer" -> new VCInfoContainer(null, new VCImageInfo[0], new GeometryInfo[0],
                                new MathModelInfo[0], new BioModelInfo[0]);
                        case "getPreferences" -> new Preference[0];
                        case "toString" -> "fake UserMetaDbServer";
                        default -> null;
                    });
            UserLoginInfo login = new UserLoginInfo(null);
            return (VCellConnection) Proxy.newProxyInstance(VCellConnection.class.getClassLoader(),
                    new Class<?>[]{VCellConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getUserMetaDbServer" -> db;
                        case "getUserLoginInfo" -> login;
                        case "toString" -> "fake VCellConnection";
                        default -> null;
                    });
        }
    }

    private final Factory factory = new Factory();
    private final Requester requester = new Requester();

    private ClientServerManager manager(String clientVersion, ClientServerManager.VersionSource source) {
        csm = new ClientServerManager(factory,
                ClientServerInfo.createRemoteServerInfo("localhost", 1, null),
                () -> requester, null);
        csm.getAsynchMessageManager();
        csm.setVersionCheck(clientVersion, source);
        return csm;
    }

    private static VersionInfo info(String minimum, String current) {
        return new VersionInfo(SERVER, minimum, null, current, URL);
    }

    private int status() {
        return csm.getConnectionStatus().getStatus();
    }

    @Test
    public void belowTheMinimumTheDesktopDoesNotConnectAndMustUpdate() {
        manager("Rel_Version_8.3.7_build_04", () -> info("Rel_Version_8.3.7_build_05", SERVER)).connect(requester);

        assertEquals(0, factory.made.get(), "no connection is made");
        assertEquals(ConnectionStatus.NOT_CONNECTED, status(), "offline");
        assertEquals(List.of(ClientVersionCheck.MUST_UPDATE_MESSAGE + " " + URL), requester.mustUpdate);
        assertEquals(List.of(), requester.errors);
    }

    @Test
    public void atTheMinimumTheDesktopConnects() {
        // negative control of the refusal above
        manager("Rel_Version_8.3.7_build_05", () -> info("Rel_Version_8.3.7_build_05", SERVER)).connect(requester);

        assertEquals(1, factory.made.get());
        assertEquals(ConnectionStatus.CONNECTED, status());
        assertEquals(List.of(), requester.mustUpdate);
        assertEquals(List.of(), requester.errors);
        assertNull(csm.getVersionMismatch(), "same release as the current one: no notice");
    }

    @Test
    public void anOlderServerIsRefused() {
        manager("Rel_Version_8.3.8_build_01", () -> info(null, SERVER)).connect(requester);

        assertEquals(0, factory.made.get());
        assertEquals(ConnectionStatus.NOT_CONNECTED, status());
        assertEquals(List.of(ClientVersionCheck.SERVER_TOO_OLD_MESSAGE), requester.errors);
        assertEquals(List.of(), requester.mustUpdate);
    }

    @Test
    public void aServerWithoutTheVersionEndpointIsOlderAndRefused() {
        manager("Rel_Version_8.3.8_build_01", () -> {
            throw new ApiException(404, "Not Found");
        }).connect(requester);

        assertEquals(0, factory.made.get());
        assertEquals(List.of(ClientVersionCheck.SERVER_TOO_OLD_MESSAGE), requester.errors);
    }

    @Test
    public void betweenTheMinimumAndTheCurrentTheDesktopConnectsWithTheNotice() {
        manager("Rel_Version_8.3.6_build_02", () -> info("Rel_Version_8.3.5_build_01", SERVER)).connect(requester);

        assertEquals(1, factory.made.get());
        assertEquals(ConnectionStatus.CONNECTED, status());
        ClientServerManager.VersionMismatch notice = csm.getVersionMismatch();
        assertNotNull(notice, "the welcome window's notice");
        assertEquals("Rel_Version_8.3.6_build_02", notice.client().getSoftwareVersionString());
        assertEquals(SERVER, notice.server().getSoftwareVersionString());
        assertEquals(List.of(), requester.errors);
        assertEquals(List.of(), requester.warnings, "no dialog at connect");
        assertEquals(List.of(), requester.mustUpdate);
    }

    @Test
    public void theEndpointFailingDoesNotBlock() {
        for (ClientServerManager.VersionSource failing : List.<ClientServerManager.VersionSource>of(
                () -> {
                    throw new ApiException(503, "Service Unavailable");
                },
                () -> {
                    throw new ApiException(500, "Internal Server Error");
                },
                () -> {
                    throw new IOException("connection refused");
                })) {
            factory.made.set(0);
            manager("Rel_Version_8.3.7_build_04", failing).connect(requester);

            assertEquals(1, factory.made.get(), "connects as the /swversion check did");
            assertEquals(ConnectionStatus.CONNECTED, status());
            csm.cleanup();
        }
        assertEquals(List.of(), requester.errors);
        assertEquals(List.of(), requester.mustUpdate);
    }

    @Test
    public void developerBuildsAreNotChecked() {
        manager("Alpha_Version_devel_build_x", () -> info("Rel_Version_99.0.0_build_01", SERVER)).connect(requester);
        assertEquals(ConnectionStatus.CONNECTED, status());
    }

    @Test
    public void anAutomaticReconnectBelowTheMinimumIsRefusedAndStopsReconnecting() throws Exception {
        // review of #2402, 1: the automatic reconnect runs on the Reconnector's task thread, which stopping the
        // reconnector interrupts (cancel(true)); the dialog must not be shown on that interrupted thread
        manager("Rel_Version_8.3.7_build_04", () -> info("Rel_Version_8.3.7_build_05", SERVER));
        csm.attemptReconnect();     // the Reconnector calls reconnect() after its 1 s countdown

        assertTrue(requester.dialogShown.await(20, TimeUnit.SECONDS), "the must-update dialog is shown");
        assertEquals(List.of(ClientVersionCheck.MUST_UPDATE_MESSAGE + " " + URL), requester.mustUpdate);
        assertEquals(List.of("vcell-version-refusal"), requester.dialogThreads,
                "on a thread of its own, not the reconnector's interrupted one");
        assertEquals(1, factory.made.get(), "the server answered, so the reconnect got as far as the check");
        assertEquals(ConnectionStatus.NOT_CONNECTED, status(), "the refused connection is never used");
        Thread.sleep(2500);     // longer than the next countdown: no further attempt
        assertEquals(1, factory.made.get(), "automatic reconnects stopped");
        assertEquals(1, requester.mustUpdate.size());
    }

    @Test
    public void anAutomaticReconnectAtTheMinimumReconnects() throws Exception {
        // negative control of the refusal above
        manager("Rel_Version_8.3.7_build_05", () -> info("Rel_Version_8.3.7_build_05", SERVER));
        csm.attemptReconnect();
        for (int i = 0; i < 200 && status() != ConnectionStatus.CONNECTED; i++) {
            Thread.sleep(100);
        }
        assertEquals(ConnectionStatus.CONNECTED, status());
        assertEquals(List.of(), requester.mustUpdate);
        assertEquals(List.of(), requester.errors);
    }

    @Test
    public void a426MidSessionDisconnectsAndAsksOnce() {
        manager(SERVER, () -> info(null, SERVER)).connect(requester);
        assertEquals(ConnectionStatus.CONNECTED, status());
        ClientTooOldWatch watch = new ClientTooOldWatch();
        csm.watchClientTooOld(watch, () -> csm.clientTooOld(requester, csm.connectionGeneration()));
        csm.connected();    // re-arms the watch, as every connect does

        // the site raised its minimum: the status poll, the event poll and a dialog all get 426
        csm.setVersionCheck(SERVER, () -> info("Rel_Version_8.3.8_build_01", "Rel_Version_8.3.8_build_01"));
        for (int i = 0; i < 3; i++) {
            watch.report("426 from /api/v2 (call " + i + ")");
        }

        assertEquals(ConnectionStatus.NOT_CONNECTED, status(), "disconnected, offline");
        assertEquals(List.of(ClientVersionCheck.MUST_UPDATE_MESSAGE + " " + URL), requester.mustUpdate, "asked once");

        // and a connect after it is refused by the check at connect
        csm.connect(requester);
        assertEquals(1, factory.made.get(), "no second connection");
        assertEquals(2, requester.mustUpdate.size());
    }

    @Test
    public void a426OnAConnectionSinceReplacedChangesNothing() {
        manager(SERVER, () -> info(null, SERVER)).connect(requester);
        long stale = csm.connectionGeneration();
        csm.connect(requester);     // a new login replaced the connection

        csm.clientTooOld(requester, stale);

        assertEquals(ConnectionStatus.CONNECTED, status());
        assertEquals(List.of(), requester.mustUpdate);
    }

    private static VersionInfo recommending(String recommended) {
        return new VersionInfo(SERVER, null, recommended, SERVER, URL);
    }

    @Test
    public void belowTheRecommendedVersionTheDesktopConnectsWithTheStrongerNotice() {
        manager("Rel_Version_8.3.6_build_02", () -> recommending("8.3.6.03")).connect(requester);

        assertEquals(ConnectionStatus.CONNECTED, status(), "login is allowed");
        assertTrue(csm.getVersionMismatch().recommended());
        assertEquals(List.of(), requester.mustUpdate);
        assertEquals(List.of(), requester.errors);

        // negative control: at the minimum recommended version, the quiet notice
        manager("Rel_Version_8.3.6_build_03", () -> recommending("8.3.6.03")).connect(requester);
        assertEquals(false, csm.getVersionMismatch().recommended());
    }

    @Test
    public void noNoticeUntilTheInstallerIsPublished() {
        manager("Rel_Version_8.3.6_build_02", () -> recommending("8.3.6.03"));
        csm.setPublishedUpdateSource(() -> new ClientServerManager.PublishedUpdate(true, null));
        csm.connect(requester);
        assertEquals(ConnectionStatus.CONNECTED, status());
        assertNull(csm.getVersionMismatch(), "nothing to install yet");

        csm.setPublishedUpdateSource(() -> new ClientServerManager.PublishedUpdate(true, "8.3.7.06"));
        csm.connect(requester);
        assertEquals("06", csm.getVersionMismatch().server().getBuildNumber(), "the published version is the one named");

        csm.setPublishedUpdateSource(() -> {
            throw new NoClassDefFoundError("no installer runtime");
        });
        csm.connect(requester);
        assertNotNull(csm.getVersionMismatch(), "unknown: the server's answer decides");
    }

    @Test
    public void theMinimumIsEnforcedWhateverIsPublished() {
        manager("Rel_Version_8.3.7_build_04", () -> info("Rel_Version_8.3.7_build_05", SERVER));
        csm.setPublishedUpdateSource(() -> new ClientServerManager.PublishedUpdate(true, null));
        csm.connect(requester);
        assertEquals(0, factory.made.get());
        assertEquals(1, requester.mustUpdate.size());
    }

    @Test
    public void startingAsksTheServerWhetherToOfferTheUpdate() {
        assertTrue(manager("Rel_Version_8.3.6_build_02", () -> recommending("8.3.6.03")).isUpdateToBeOfferedAtStart());
        assertEquals(false, manager("Rel_Version_8.3.6_build_02", () -> recommending(null)).isUpdateToBeOfferedAtStart());
        assertEquals(false, manager("Alpha_Version_devel_build_x", () -> recommending("8.3.6.03")).isUpdateToBeOfferedAtStart());
        assertEquals(false, manager("Rel_Version_8.3.6_build_02", () -> {
            throw new IOException("connection refused");
        }).isUpdateToBeOfferedAtStart(), "starting never depends on the server");
        assertEquals(0, factory.made.get(), "asked without connecting");
    }
}
