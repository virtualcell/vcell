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
 * against a stub HTTP server and a stub RPC sender that counts its calls: a read that failed on the way or with a
 * server error is asked again once over v2, never over RPC; an answer that cannot be mapped is reported as the login
 * handles it. A guest's preferences are local (#2387 AA-10): no server call of any kind.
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
    /** Answers ({status, body}) given before the fixed one, in order. */
    private final java.util.Deque<Object[]> firstAnswers = new java.util.concurrent.ConcurrentLinkedDeque<>();
    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path home;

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
            Object[] first = firstAnswers.poll();
            int answerStatus = first == null ? this.status : (Integer) first[0];
            String answerBody = first == null ? this.body : (String) first[1];
            byte[] bytes = answerBody == null ? new byte[0] : answerBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", answerStatus < 400 ? "application/json" : "application/problem+json");
            exchange.sendResponseHeaders(answerStatus, bytes.length == 0 ? -1 : bytes.length);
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
        UserLoginInfo login = new UserLoginInfo(userName);
        if (userName != null) {
            login.setUser(new org.vcell.util.document.User(userName, new org.vcell.util.document.KeyValue("17")));   // signed in
        }
        return new LocalUserMetaDbServerMessaging(login, rpc, apiClient,
                new LocalPreferencesStore(home.resolve(LocalPreferencesStore.FILE_NAME).toFile()), 10);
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

    /**
     * Each failure that used to be answered over RPC is now reported, for a read and for a write, every time.
     * {@code readAttempts}: the v2 requests one read makes (2 when its failure is retried once).
     */
    private void assertReportedWithZeroRpcCalls(LocalUserMetaDbServerMessaging f, String expectedText, int readAttempts) {
        for (int i = 0; i < 2; i++) {
            DataAccessException read = assertThrows(DataAccessException.class, f::getPreferences);
            DataAccessException write = assertThrows(DataAccessException.class, () -> f.replacePreferences(FROM_RPC));
            assertTrue(read.getMessage().contains(expectedText), read.getMessage());
            assertTrue(write.getMessage().contains(expectedText), write.getMessage());
        }
        assertEquals(2 * (readAttempts + 1), httpCalls.get(), "each call asks v2, none is skipped or remembered as absent");
        assertEquals(0, rpcCalls.size(), "zero RPC calls: " + rpcCalls);
    }

    @Test
    public void aServerWithoutTheEndpointIsReportedNotAnsweredOverRpc() throws Exception {
        assertReportedWithZeroRpcCalls(facade(404, null), "HTTP 404", 1);
    }

    @Test
    public void aRefusedTokenIsReportedNotAnsweredOverRpc() throws Exception {
        assertReportedWithZeroRpcCalls(facade(401,
                "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401,\"detail\":\"sign in again\"}"),
                "sign in again", 1);
    }

    @Test
    public void aServerErrorIsReportedNotAnsweredOverRpc() throws Exception {
        assertReportedWithZeroRpcCalls(facade(500,
                "{\"type\":\"/api/problems/internal-error\",\"title\":\"t\",\"status\":500,\"detail\":\"boom\"}"), "boom", 2);
    }

    /** Review of #2390, 5: a transient failure of the read (a reconnect meeting a restarting server) is asked again once, over v2. */
    @Test
    public void aTransientReadFailureIsAskedAgainOnceOverV2() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(200, "{\"preferences\":[{\"key\":\"WARN3\",\"value\":\"true\"}]}");
        firstAnswers.add(new Object[]{503, "{\"type\":\"/api/problems/service-unavailable\",\"title\":\"t\",\"status\":503}"});
        Preference[] prefs = f.getPreferences();
        assertEquals("WARN3", prefs[0].getKey(), "the second v2 read answered");
        assertEquals(2, httpCalls.get(), "one retry");
        assertEquals(0, rpcCalls.size(), "zero RPC calls: " + rpcCalls);
    }

    @Test
    public void aRefusalIsNotRetried() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(200, "{\"preferences\":[]}");
        firstAnswers.add(new Object[]{401, "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401}"});
        assertThrows(DataAccessException.class, f::getPreferences);
        assertEquals(1, httpCalls.get(), "a 401 is not transient");
    }

    /** Review of #2390, 4: an answer this client cannot map is a DataAccessException, which the login handles. */
    @Test
    public void anAnswerThatCannotBeMappedIsADataAccessException() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(200, "{\"preferences\":[{\"key\":null,\"value\":\"x\"}]}");
        DataAccessException e = assertThrows(DataAccessException.class, f::getPreferences);
        assertTrue(e.getMessage().startsWith("Reading your preferences failed"), e.getMessage());
        assertThrows(DataAccessException.class, () -> f.replacePreferences(new Preference[]{null}));
        assertEquals(0, rpcCalls.size());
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

    /**
     * #2387 AA-10 (accepted 2026-12-02): a session that is not signed in (no user) reads its preferences locally, the
     * defaults at first, and makes no preference call of any kind; its changes stay on this computer and are never sent.
     */
    @Test
    public void preferencesNotSignedInAreLocalWithNoServerCall() throws Exception {
        LocalUserMetaDbServerMessaging f = facade(200, "{\"preferences\":[{\"key\":\"WARN3\",\"value\":\"true\"}]}",
                null);
        assertArrayEquals(new Preference[0], f.getPreferences(), "the defaults");
        f.replacePreferences(new Preference[]{new Preference("WARN1", "false")});
        Preference[] again = f.getPreferences();
        assertEquals(1, again.length);
        assertEquals("WARN1", again[0].getKey());
        assertEquals("false", again[0].getValue());
        assertTrue(home.resolve(LocalPreferencesStore.FILE_NAME).toFile().isFile(), "kept in the VCell home directory");
        assertEquals(0, httpCalls.get(), "no v2 call");
        assertEquals(List.of(), rpcCalls, "no RPC call");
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
