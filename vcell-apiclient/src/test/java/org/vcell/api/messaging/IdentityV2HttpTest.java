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
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.users.MyAccount;
import org.vcell.api.dto.users.VCellRole;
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
 * The desktop's identity (docs/api-v2-identity-events-design.md §6, step 3; plan §5.1.1 G8, G9) against a recording
 * HTTP stub: connecting asks {@code GET /api/v2/users/me} for the user and key, and <b>never</b> the legacy token (D-26);
 * {@code getSpecialUsers} answers from {@code users/me}'s roles with no RPC.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig") // sets this JVM-wide property, and CI runs test classes in parallel
public class IdentityV2HttpTest {

    private static final String MY_ACCOUNT = "{\"linked\":true,\"userId\":\"17\",\"userName\":\"owner\","
            + "\"roles\":[\"power-user\",\"some-later-role\"],\"linkedAt\":\"2026-01-01T00:00:00Z\"}";

    private HttpServer server;
    /** Each request: method, path and Authorization. */
    private final List<String[]> requests = new CopyOnWriteArrayList<>();
    private volatile String myAccount = MY_ACCOUNT;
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
            if (path.equals("/api/v2/users/me")) {
                body = myAccount.getBytes(StandardCharsets.UTF_8);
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

    private RemoteProxyVCellConnectionFactory factory() throws Exception {
        int port = server.getAddress().getPort();
        RemoteProxyVCellConnectionFactory factory = new RemoteProxyVCellConnectionFactory("localhost", port);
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

    private VCellConnection connect(RemoteProxyVCellConnectionFactory factory) throws Exception {
        VCellConnection connection = factory.createVCellConnection(new UserLoginInfo("owner"));
        ((LocalUserMetaDbServerMessaging) connection.getUserMetaDbServer()).setMyAccountForTests(
                IdentityV2.MyAccountSource.of(factory.getVCellApiClient()));
        return connection;
    }

    private List<String> paths() {
        return requests.stream().map(r -> r[0] + " " + r[1]).toList();
    }

    /** A call that went to RPC before D-26 (D19, no v2 path): now refused here, with no request and no legacy token. */
    private static void aFormerRpc(VCellConnection connection) {
        assertThrows(org.vcell.util.DataAccessException.class, () -> connection.getDataSetController().getDataSetMetadata(
                new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("1001"), new User("owner", new KeyValue("17"))), 0)));
    }

    @Test
    public void theUserFromUsersMeRolesFromUsersMeAndNeverTheLegacyToken() throws Exception {
        RemoteProxyVCellConnectionFactory factory = factory();
        VCellConnection connection = connect(factory);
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
        aFormerRpc(connection);
        assertEquals(List.of(), paths(), "no RPC, and no legacy token for one");

        // a reconnect reads users/me again, and still asks for no legacy token
        requests.clear();
        VCellConnection again = connect(factory);
        aFormerRpc(again);
        assertEquals(List.of("GET /api/v2/users/me"), paths());
    }

    @Test
    public void notSignedInNoUserAndNoRolesWithNoRequest() throws Exception {
        VCellConnection connection = factory().createVCellConnection(new UserLoginInfo(null));
        assertEquals(null, connection.getUserLoginInfo().getUser());
        assertTrue(connection.getUserMetaDbServer().getSpecialUsers().isEmpty());
        assertEquals(List.of(), paths());
    }

    @Test
    public void aPowerUserlessCallerHasNoClaims() throws Exception {
        myAccount = "{\"linked\":true,\"userId\":\"17\",\"userName\":\"owner\",\"roles\":[]}";
        VCellConnection connection = connect(factory());
        assertTrue(connection.getUserMetaDbServer().getSpecialUsers().isEmpty());
    }

    @Test
    public void anUnlinkedLoginCannotConnect() throws Exception {
        myAccount = "{\"linked\":false,\"roles\":[]}";
        RemoteProxyVCellConnectionFactory factory = factory();
        assertThrows(IllegalStateException.class, () -> factory.createVCellConnection(new UserLoginInfo("owner")));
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
