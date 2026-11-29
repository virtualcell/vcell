package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import cbit.rmi.event.MessageEvent;
import cbit.vcell.message.server.bootstrap.client.RpcSender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.util.DataAccessException;
import org.vcell.util.Preference;
import org.vcell.util.document.UserLoginInfo;

/**
 * The desktop facade's switch to {@code /api/v2/users/me/preferences} with the RPC call kept as the fallback
 * (migration plan D-24), against a stub HTTP server and a stub RPC sender.
 */
@Tag("Fast")
public class LocalUserMetaDbServerMessagingPreferencesTest {

    private static final String PATH = "/api/v2/users/me/preferences";
    private static final Preference[] FROM_RPC = {new Preference("WARN1", "from rpc")};

    private HttpServer server;
    private final AtomicInteger httpCalls = new AtomicInteger();
    private final List<String> rpcCalls = new ArrayList<>();
    private volatile int status;
    private volatile String body;

    private LocalUserMetaDbServerMessaging facade(int status, String body) throws Exception {
        this.status = status;
        this.body = body;
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext(PATH, exchange -> {
            httpCalls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = this.body == null ? new byte[0] : this.body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", this.status < 400 ? "application/json" : "application/problem+json");
            exchange.sendResponseHeaders(this.status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            }
            exchange.close();
        });
        server.start();
        int port = server.getAddress().getPort();
        VCellApiClient apiClient = new VCellApiClient("localhost", port, "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        RpcSender rpc = new RpcSender() {
            @Override
            public Object sendRpcMessage(cbit.vcell.message.VCellQueue queue, cbit.vcell.message.VCRpcRequest request, boolean returnRequired,
                                         int timeoutMS, String[] specialProperties, Object[] specialValues, UserLoginInfo userLoginInfo) {
                rpcCalls.add(request.getMethodName());
                return request.getMethodName().equals("getPreferences") ? FROM_RPC : null;
            }

            @Override
            public MessageEvent[] getMessageEvents() throws IOException {
                return new MessageEvent[0];
            }
        };
        return new LocalUserMetaDbServerMessaging(new UserLoginInfo("tester"), rpc, apiClient);
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void readsThroughV2WhenTheServerHasIt() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(200, "{\"preferences\":[{\"key\":\"WARN3\",\"value\":\"true\"}]}");
        Preference[] prefs = f.getPreferences();
        assertEquals(1, prefs.length);
        assertEquals("WARN3", prefs[0].getKey());
        assertEquals(List.of(), rpcCalls, "no RPC call");
    }

    @Test
    public void writesThroughV2WhenTheServerHasIt() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(200, "{\"preferences\":[{\"key\":\"WARN3\",\"value\":\"true\"}]}");
        f.replacePreferences(new Preference[]{new Preference("WARN3", "true")});
        assertEquals(1, httpCalls.get());
        assertEquals(List.of(), rpcCalls, "no RPC call");
    }

    @Test
    public void anOlderServerWithoutV2FallsBackToRpcForTheSession() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(404, null);
        assertArrayEquals(FROM_RPC, f.getPreferences());
        f.replacePreferences(FROM_RPC);
        f.getPreferences();
        assertEquals(1, httpCalls.get(), "after a 404 the v2 endpoint is not asked again");
        assertEquals(List.of("getPreferences", "replacePreferences", "getPreferences"), rpcCalls);
    }

    @Test
    public void aRefusedLoginFallsBackToRpcForThatCallOnly() throws Exception {
        // a desktop guest has no token: the v2 endpoint answers 401 and the RPC call (guest account) is used
        LocalUserMetaDbServerMessaging f = facade(401, "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401}");
        assertArrayEquals(FROM_RPC, f.getPreferences());
        assertArrayEquals(FROM_RPC, f.getPreferences());
        assertEquals(2, httpCalls.get(), "not remembered: a later sign-in may work");
        assertEquals(List.of("getPreferences", "getPreferences"), rpcCalls);
    }

    @Test
    public void aServerErrorFallsBackToRpc() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(500, "{\"type\":\"/api/problems/internal-error\",\"title\":\"t\",\"status\":500}");
        f.replacePreferences(FROM_RPC);
        assertEquals(List.of("replacePreferences"), rpcCalls);
    }

    @Test
    public void refusedPreferencesAreAnErrorNotAFallback() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(400, "{\"type\":\"/api/problems/validation-failed\",\"title\":\"t\",\"status\":400,"
                + "\"requestId\":\"req-12345678\",\"errors\":[{\"field\":\"preferences[0].value\",\"code\":\"required\"}]}");
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.replacePreferences(FROM_RPC));
        assertTrue(e.getMessage().contains("preferences[0].value required"), e.getMessage());
        assertEquals(List.of(), rpcCalls, "the RPC call would store what /api/v2 refused");
    }
}
