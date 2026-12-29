package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.messaging.RemoteProxyVCellConnectionFactory;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.UserLoginInfo;

import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.server.InteractiveClientServerContext;
import cbit.vcell.client.server.SignInRequired;
import cbit.vcell.client.server.SignInRequiredException;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.server.VCellConnectionFactory;

/**
 * Re-review of #2403: a read of the connect path that the session's client without credentials marked sign-in-only
 * (the model lists, answered 401 during an outage, say) must not keep the session from ever reconnecting. The marks are
 * cleared at the start of every connect and reconnect, before the connection is made; and a refusal for want of a
 * sign-in that still escapes the connect path is a failed connect (DISCONNECTED, the reconnector going on), not an
 * exception out of it.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig") // sets this JVM-wide property, and CI runs test classes in parallel
public class ReconnectAfterSignInOnlyMarkTest {

    private HttpServer server;
    private volatile int listsStatus = 401;
    private final List<String> errors = new CopyOnWriteArrayList<>();
    private String previousIsHttp;
    private ClientServerManager csm;

    private final InteractiveClientServerContext requester = new InteractiveClientServerContext() {
        @Override public void showErrorDialog(String errorMessage) { errors.add(errorMessage); }
        @Override public void showWarningDialog(String warningMessage) { }
        @Override public void clearConnectWarning() { }
        @Override public void showConnectWarning(String message) { }
    };

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            exchange.getRequestBody().readAllBytes();
            int status;
            String body;
            if (path.equals("/api/v1/vcInfoContainer")) {
                status = listsStatus;
                body = status == 200
                        ? "{\"bioModelSummaries\":[],\"mathModelSummaries\":[],\"geometrySummaries\":[],\"vcImageSummaries\":[]}"
                        : "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401}";
            } else {
                status = 404;
                body = "{\"type\":\"/api/problems/not-found\",\"title\":\"t\",\"status\":404}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            exchange.close();
        });
        server.start();
        previousIsHttp = System.getProperty(PropertyLoader.isHTTP);
        System.setProperty(PropertyLoader.isHTTP, "true");
    }

    @AfterEach
    public void stop() {
        if (csm != null) {
            csm.cleanup();
        }
        server.stop(0);
        if (previousIsHttp == null) {
            System.clearProperty(PropertyLoader.isHTTP);
        } else {
            System.setProperty(PropertyLoader.isHTTP, previousIsHttp);
        }
    }

    @Test
    public void anAutomaticReconnectAsksAMarkedReadAgain() throws Exception {
        int port = server.getAddress().getPort();
        RemoteProxyVCellConnectionFactory factory = new RemoteProxyVCellConnectionFactory("localhost", port);
        factory.getAuth0ConnectionUtils().auth0SignIn(true);   // the client without credentials
        // during an outage the model lists answered 401: marked sign-in-only
        assertThrows(ApiException.class, () -> factory.getVCellApiClient().getVcInfoContainerApi().getVCInfoContainer());
        assertThrows(SignInRequiredException.class, () -> factory.getVCellApiClient().getVcInfoContainerApi().getVCInfoContainer());

        listsStatus = 200;   // the server is back
        csm = new ClientServerManager(factory, ClientServerInfo.createRemoteServerInfo("localhost", port, null),
                () -> requester, factory.getAuth0ConnectionUtils());
        csm.getAsynchMessageManager();
        csm.setVersionCheck("Alpha_Version_devel_build_x", () -> new VersionInfo(null, null, null, null, null));

        csm.reconnect();   // the Reconnector's attempt
        assertEquals(ConnectionStatus.CONNECTED, csm.getConnectionStatus().getStatus(), "reconnected: " + errors);
    }

    @Test
    public void aRefusalOnTheConnectPathIsAFailedConnectAndTheReconnectorGoesOn() {
        // the model lists refused for want of a sign-in, whatever the marks: the attempt fails like any other
        VCellConnectionFactory factory = userLoginInfo -> connectionWhoseListsAreRefused();
        csm = new ClientServerManager(factory, ClientServerInfo.createRemoteServerInfo("localhost", 1, null),
                () -> requester, null);
        csm.getAsynchMessageManager();
        csm.setVersionCheck("Alpha_Version_devel_build_x", () -> new VersionInfo(null, null, null, null, null));

        csm.attemptReconnect();   // the reconnector is running, as after a lost connection
        csm.reconnect();          // one attempt: no exception escapes it

        assertEquals(ConnectionStatus.DISCONNECTED, csm.getConnectionStatus().getStatus());
        assertTrue(errors.stream().anyMatch(e -> e.contains(SignInRequired.USE_FEATURE)), "said why: " + errors);
        assertTrue(csm.getConnectionStatus().getReconnector().isActive(), "the reconnector keeps trying");
    }

    private static VCellConnection connectionWhoseListsAreRefused() {
        UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getVCInfoContainer")) {
                        throw new SignInRequiredException(SignInRequired.USE_FEATURE);
                    }
                    return null;
                });
        UserLoginInfo login = new UserLoginInfo(null);
        return (VCellConnection) Proxy.newProxyInstance(VCellConnection.class.getClassLoader(),
                new Class<?>[]{VCellConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getUserMetaDbServer" -> db;
                    case "getUserLoginInfo" -> login;
                    default -> null;
                });
    }
}
