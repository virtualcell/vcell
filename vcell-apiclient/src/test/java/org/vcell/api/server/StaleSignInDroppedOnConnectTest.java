package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.messaging.RemoteProxyVCellConnectionFactory;
import org.vcell.restclient.ApiClient;

import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.server.InteractiveClientServerContext;
import cbit.vcell.resource.PropertyLoader;

/**
 * Re-review of #2404: a browser sign-in begun and never committed (its dispatch cancelled before the identity was
 * looked up) is dropped by the next connect, so its token is never used by a later lookup.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig") // sets this JVM-wide property, and CI runs test classes in parallel
public class StaleSignInDroppedOnConnectTest {

    private HttpServer server;
    private String previousIsHttp;
    private ClientServerManager csm;

    private static final InteractiveClientServerContext QUIET = new InteractiveClientServerContext() {
        @Override public void showErrorDialog(String errorMessage) { }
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
            boolean lists = path.equals("/api/v1/vcInfoContainer");
            byte[] bytes = (lists ? "{\"bioModelSummaries\":[],\"mathModelSummaries\":[],\"geometrySummaries\":[],\"vcImageSummaries\":[]}"
                    : "{\"type\":\"/api/problems/not-found\",\"title\":\"t\",\"status\":404}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(lists ? 200 : 404, bytes.length);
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

    private static Object pending(VCellApiClient api) throws Exception {
        Field f = VCellApiClient.class.getDeclaredField("pendingSignIn");
        f.setAccessible(true);
        return f.get(api);
    }

    @Test
    public void theNextConnectDropsASignInNeverCommitted() throws Exception {
        int port = server.getAddress().getPort();
        RemoteProxyVCellConnectionFactory factory = new RemoteProxyVCellConnectionFactory("localhost", port);
        factory.getAuth0ConnectionUtils().auth0SignIn(true);
        VCellApiClient api = factory.getVCellApiClient();
        Method begin = VCellApiClient.class.getDeclaredMethod("beginSignIn", ApiClient.class);
        begin.setAccessible(true);
        begin.invoke(api, new ApiClient());   // a browser sign-in whose dispatch was then cancelled
        assertNotNull(pending(api));

        csm = new ClientServerManager(factory, ClientServerInfo.createRemoteServerInfo("localhost", port, null),
                () -> QUIET, factory.getAuth0ConnectionUtils());
        csm.getAsynchMessageManager();
        csm.setVersionCheck("Alpha_Version_devel_build_x", () -> new VersionInfo(null, null, null, null, null));
        csm.connect(QUIET);   // continue without signing in, say

        assertEquals(ConnectionStatus.CONNECTED, csm.getConnectionStatus().getStatus());
        assertNull(pending(api), "the stale sign-in was dropped");
    }
}
