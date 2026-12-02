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
 * The desktop's preferences over {@code /api/v2/users/me/preferences} with no RPC fallback (decision of 2026-12-02),
 * against a stub HTTP server and a stub RPC sender that counts its calls. A guest, who has no account for
 * {@code /users/me}, keeps the guest's RPC call.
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
        return facade(status, body, "tester");
    }

    private LocalUserMetaDbServerMessaging facade(int status, String body, String userName) throws Exception {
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
        return new LocalUserMetaDbServerMessaging(new UserLoginInfo(userName), rpc, apiClient);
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

    /** Each failure that used to be answered over RPC is now reported, for a read and for a write, every time. */
    private void assertReportedWithZeroRpcCalls(LocalUserMetaDbServerMessaging f, String expectedText) {
        for (int i = 0; i < 2; i++) {
            DataAccessException read = assertThrows(DataAccessException.class, f::getPreferences);
            DataAccessException write = assertThrows(DataAccessException.class, () -> f.replacePreferences(FROM_RPC));
            assertTrue(read.getMessage().contains(expectedText), read.getMessage());
            assertTrue(write.getMessage().contains(expectedText), write.getMessage());
        }
        assertEquals(4, httpCalls.get(), "each call asks v2, none is skipped or remembered as absent");
        assertEquals(0, rpcCalls.size(), "zero RPC calls: " + rpcCalls);
    }

    @Test
    public void aServerWithoutTheEndpointIsReportedNotAnsweredOverRpc() throws Exception {
        assertReportedWithZeroRpcCalls(facade(404, null), "HTTP 404");
    }

    @Test
    public void aRefusedTokenIsReportedNotAnsweredOverRpc() throws Exception {
        assertReportedWithZeroRpcCalls(facade(401,
                "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401,\"detail\":\"sign in again\"}"),
                "sign in again");
    }

    @Test
    public void aServerErrorIsReportedNotAnsweredOverRpc() throws Exception {
        assertReportedWithZeroRpcCalls(facade(500,
                "{\"type\":\"/api/problems/internal-error\",\"title\":\"t\",\"status\":500,\"detail\":\"boom\"}"), "boom");
    }

    @Test
    public void noAnswerIsReportedNotAnsweredOverRpc() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(200, "{}");
        server.stop(0);   // the port is closed: no answer at all
        server = null;
        assertThrows(DataAccessException.class, f::getPreferences);
        assertThrows(DataAccessException.class, () -> f.replacePreferences(FROM_RPC));
        assertEquals(0, rpcCalls.size(), "zero RPC calls: " + rpcCalls);
    }

    @Test
    public void aGuestKeepsTheGuestsRpcCallAndNeverAsksV2() throws Exception {
        // a guest has no account for /users/me: the route is the guest's RPC call, chosen before any call
        LocalUserMetaDbServerMessaging f = facade(200, "{\"preferences\":[]}", org.vcell.util.document.User.VCELL_GUEST_NAME);
        assertArrayEquals(FROM_RPC, f.getPreferences());
        assertEquals(0, httpCalls.get());
        assertEquals(List.of("getPreferences"), rpcCalls);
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
