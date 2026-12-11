package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.users.MyAccount;
import org.vcell.api.dto.users.VCellRole;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.restclient.ApiClient;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;

import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The identity switch (docs/api-v2-identity-events-design.md §6, step 3; plan §5.1.1 G8, G9) against a recording HTTP
 * stub. On: connecting asks {@code GET /api/v2/users/me} for the user and key, and <b>not</b> the legacy token;
 * {@code getSpecialUsers} answers from {@code users/me}'s roles with no RPC; the legacy token is requested once, at the
 * first RPC that needs it. The control, off: the legacy token at connect and B1 over RPC, as before.
 */
@Tag("Fast")
public class IdentityV2HttpTest {

    private static final String MY_ACCOUNT = "{\"linked\":true,\"userId\":\"17\",\"userName\":\"owner\","
            + "\"roles\":[\"power-user\",\"some-later-role\"],\"linkedAt\":\"2026-01-01T00:00:00Z\"}";

    private HttpServer server;
    /** Each request: method, path and Authorization. */
    private final List<String[]> requests = new CopyOnWriteArrayList<>();
    private volatile String myAccount = MY_ACCOUNT;
    /** The legacy token request's answer status (200: the token), and its delay. */
    private volatile int bearerTokenStatus = 200;
    private volatile long bearerTokenDelayMillis = 0;
    private String previousIsHttp;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requests.add(new String[] {exchange.getRequestMethod(), path, authorization == null ? "-" : authorization});
            exchange.getRequestBody().readAllBytes();
            int status = 200;
            String contentType = "application/json";
            byte[] body;
            if (path.equals("/api/v1/users/bearerToken") && bearerTokenStatus != 200) {
                status = bearerTokenStatus;
                contentType = "application/problem+json";
                body = "{\"type\":\"/api/problems/internal-error\",\"title\":\"t\",\"status\":500}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v1/users/bearerToken")) {
                try {
                    Thread.sleep(bearerTokenDelayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                body = ("{\"token\":\"legacy-token\",\"creationDateSeconds\":1,\"expireDateSeconds\":2,"
                        + "\"userId\":\"owner\",\"userKey\":\"17\"}").getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v2/users/me")) {
                body = myAccount.getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v0/rpc")) {
                contentType = "application/octet-stream";
                body = DTOModelTransformerV0.toCompressedSerialized(new TreeMap<SPECIAL_CLAIM, TreeMap<User, String>>());
            } else {
                status = 404;
                contentType = "application/problem+json";
                body = "{\"type\":\"/api/problems/not-found\",\"title\":\"Not found\",\"status\":404}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
            exchange.close();
        });
        server.start();
        previousIsHttp = System.getProperty(PropertyLoader.isHTTP);
        System.setProperty(PropertyLoader.isHTTP, "true");
    }

    @AfterEach
    public void stop() {
        server.stop(0);
        if (previousIsHttp == null) {
            System.clearProperty(PropertyLoader.isHTTP);
        } else {
            System.setProperty(PropertyLoader.isHTTP, previousIsHttp);
        }
    }

    /** The identity switch, with the events switch on (the case the token on demand is for). */
    private RemoteProxyVCellConnectionFactory factory(boolean identityV2) throws Exception {
        return factory(identityV2, true);
    }

    private RemoteProxyVCellConnectionFactory factory(boolean identityV2, boolean eventsV2) throws Exception {
        int port = server.getAddress().getPort();
        RemoteProxyVCellConnectionFactory factory = new RemoteProxyVCellConnectionFactory("localhost", port, "/api/v0", "localhost", port);
        factory.setIdentityV2ForTests(() -> identityV2);
        factory.setV0DemandForTests(new V0EventsOnDemand(() -> eventsV2, System::nanoTime));
        factory.getAuth0ConnectionUtils().auth0SignIn(true);
        Field field = VCellApiClient.class.getDeclaredField("apiClient");
        field.setAccessible(true);
        ApiClient client = (ApiClient) field.get(factory.getVCellApiClient());
        var interceptor = client.getRequestInterceptor();
        client.setRequestInterceptor(builder -> {
            interceptor.accept(builder);
            builder.header("Authorization", "Bearer auth0-token");
        });
        return factory;
    }

    private VCellConnection connect(RemoteProxyVCellConnectionFactory factory, boolean identityV2) throws Exception {
        VCellConnection connection = factory.createVCellConnection(new UserLoginInfo("owner"));
        ((LocalUserMetaDbServerMessaging) connection.getUserMetaDbServer()).setIdentityV2ForTests(() -> identityV2,
                IdentityV2.MyAccountSource.of(factory.getVCellApiClient()));
        return connection;
    }

    private List<String> paths() {
        return requests.stream().map(r -> r[0] + " " + r[1]).toList();
    }

    /** An RPC with no v2 path (D19), to see the legacy token requested when needed. */
    private static void anRpc(VCellConnection connection) {
        try {
            connection.getDataSetController().getDataSetMetadata(new VCSimulationDataIdentifier(
                    new VCSimulationIdentifier(new KeyValue("1001"), new User("owner", new KeyValue("17"))), 0));
        } catch (Exception e) {
            // the stub's answer is not a DataSetMetadata: only the requests matter here
        }
    }

    @Test
    public void switchOnTheUserFromUsersMeRolesFromUsersMeTheLegacyTokenOnlyWhenAnRpcNeedsIt() throws Exception {
        RemoteProxyVCellConnectionFactory factory = factory(true);
        VCellConnection connection = connect(factory, true);
        assertEquals(List.of("GET /api/v2/users/me"), paths(), "connecting: users/me only, no legacy token");
        assertEquals(new User("owner", new KeyValue("17")), connection.getUserLoginInfo().getUser());
        assertEquals("17", connection.getUserLoginInfo().getUser().getID().toString(), "the key from users/me (ID-6)");

        requests.clear();
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> special = connection.getUserMetaDbServer().getSpecialUsers();
        assertEquals(List.of("GET /api/v2/users/me"), paths(), "B1 from users/me: no RPC");
        assertTrue(special.get(SPECIAL_CLAIM.powerUsers).containsKey(new User("owner", new KeyValue("17"))),
                "the caller is a power user, as both callers test");
        assertEquals(List.of(SPECIAL_CLAIM.powerUsers), List.copyOf(special.keySet()), "a role this client does not know is left out");

        requests.clear();
        anRpc(connection);
        anRpc(connection);
        assertEquals(List.of("POST /api/v1/users/bearerToken", "POST /api/v0/rpc", "POST /api/v0/rpc"), paths(),
                "the legacy token once, at the first RPC that needs it");
        assertEquals("Bearer legacy-token", requests.get(1)[2]);
        assertEquals("Bearer legacy-token", requests.get(2)[2]);

        // a reconnect drops the token: the next RPC asks for it again, as connecting did before
        requests.clear();
        VCellConnection again = connect(factory, true);
        anRpc(again);
        assertEquals(List.of("GET /api/v2/users/me", "POST /api/v1/users/bearerToken", "POST /api/v0/rpc"), paths());
    }

    @Test
    public void switchOnConcurrentRpcsRequestTheLegacyTokenOnce() throws Exception {
        VCellConnection connection = connect(factory(true), true);
        requests.clear();
        bearerTokenDelayMillis = 300;
        List<Thread> threads = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Thread thread = new Thread(() -> anRpc(connection));
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) {
            thread.join(10_000);
        }
        assertEquals(1, paths().stream().filter(p -> p.equals("POST /api/v1/users/bearerToken")).count(), paths().toString());
        assertEquals(4, paths().stream().filter(p -> p.equals("POST /api/v0/rpc")).count());
    }

    @Test
    public void switchOnAFailedLegacyTokenIsNotAskedAgainForAMinute() throws Exception {
        VCellConnection connection = connect(factory(true), true);
        requests.clear();
        bearerTokenStatus = 500;
        anRpc(connection);
        anRpc(connection);
        assertEquals(List.of("POST /api/v1/users/bearerToken"), paths(), "asked once; the RPCs are not sent without it");
    }

    @Test
    public void switchOnACancelledLegacyTokenRequestIsNoFailure() throws Exception {
        VCellConnection connection = connect(factory(true), true);
        requests.clear();
        bearerTokenDelayMillis = 2_000;
        Thread cancelled = new Thread(() -> anRpc(connection));
        cancelled.start();
        long deadline = System.currentTimeMillis() + 5_000;
        while (paths().isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }
        cancelled.interrupt();   // a progress dialog's Cancel
        cancelled.join(5_000);
        bearerTokenDelayMillis = 0;
        anRpc(connection);
        assertEquals(2, paths().stream().filter(p -> p.equals("POST /api/v1/users/bearerToken")).count(),
                "asked again at once: a cancel is not a failed request: " + paths());
    }

    @Test
    public void switchOnWithTheEventsSwitchOffTheLegacyTokenAtConnectAndItsFailureFailsTheConnect() throws Exception {
        // the v0 /events poll needs it at once: as before, rather than connect, fail three polls and reconnect
        RemoteProxyVCellConnectionFactory factory = factory(true, false);
        connect(factory, true);
        assertEquals(List.of("GET /api/v2/users/me", "POST /api/v1/users/bearerToken"), paths());
        bearerTokenStatus = 500;
        assertThrows(RuntimeException.class, () -> factory.createVCellConnection(new UserLoginInfo("owner")));
    }

    @Test
    public void switchOnAPowerUserlessCallerHasNoClaims() throws Exception {
        myAccount = "{\"linked\":true,\"userId\":\"17\",\"userName\":\"owner\",\"roles\":[]}";
        VCellConnection connection = connect(factory(true), true);
        assertTrue(connection.getUserMetaDbServer().getSpecialUsers().isEmpty());
    }

    @Test
    public void switchOnAnUnlinkedLoginCannotConnect() throws Exception {
        myAccount = "{\"linked\":false,\"roles\":[]}";
        RemoteProxyVCellConnectionFactory factory = factory(true);
        assertThrows(IllegalStateException.class, () -> factory.createVCellConnection(new UserLoginInfo("owner")));
    }

    @Test
    public void switchOffTheLegacyTokenAtConnectAndB1OverRpc() throws Exception {
        // the control: as before
        VCellConnection connection = connect(factory(false), false);
        assertEquals(List.of("POST /api/v1/users/bearerToken"), paths());
        requests.clear();
        connection.getUserMetaDbServer().getSpecialUsers();
        assertEquals(List.of("POST /api/v0/rpc"), paths());
    }

    @Test
    public void specialUsersMapsEveryKnownRole() {
        MyAccount all = new MyAccount(true, "17", "owner",
                List.of(VCellRole.ADMIN, VCellRole.POWER_USER, VCellRole.PUBLICATION_EDITOR, VCellRole.SUPPORT, VCellRole.UNKNOWN), null);
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> special = IdentityV2.specialUsers(all);
        assertEquals(4, special.size());
        for (TreeMap<User, String> users : special.values()) {
            assertEquals(1, users.size(), "only the caller");
            assertTrue(users.containsKey(new User("owner", new KeyValue("17"))));
        }
        assertTrue(IdentityV2.specialUsers(MyAccount.notLinked()).isEmpty());
        assertFalse(IdentityV2.specialUsers(null).containsKey(SPECIAL_CLAIM.admins));
    }
}
