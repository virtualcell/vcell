package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.restclient.ApiClient;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;

import cbit.vcell.client.server.SignInRequired;
import cbit.vcell.client.server.SignInRequiredException;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The desktop's session that is not signed in, against a recording HTTP stub (docs/api-v2-anonymous-access-design.md
 * §4.2, §7 step 4): it browses, opens, reads run status and polls the announcement with <b>no {@code Authorization} on
 * any request</b>, makes <b>no request to {@code /api/v0}</b> (no legacy token, no RPC, no {@code /events}, no
 * {@code /swversion}: the version check is {@code /api/v2/version}, #2402), and
 * requests no login-only route; results are read over {@code /api/v2/data} anonymously (field values step 9), and a
 * results call with no v2 endpoint yet (D19) is refused locally.
 * The control runs the same script signed in: it sends {@code Authorization}, and is allowed the login-only routes.
 */
@Tag("Fast")
public class NoTokenSessionHttpTest {

    private static final String PROBLEM_404 = "{\"type\":\"/api/problems/not-found\",\"title\":\"Not found\",\"status\":404}";

    private HttpServer server;
    /** Each request: method, path, and the Authorization header (or "-"). */
    private final List<String[]> requests = new CopyOnWriteArrayList<>();
    private String previousIsHttp;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requests.add(new String[]{method, path, authorization == null ? "-" : authorization});
            exchange.getRequestBody().readAllBytes();
            int status;
            String contentType = "application/json";
            String body;
            if (path.equals("/api/v2/version")) {
                status = 200;
                body = "{\"serverVersion\":\"Rel_Version_8.3.7_build_07\",\"minimumClientVersion\":null,"
                        + "\"currentClientVersion\":\"Rel_Version_8.3.7_build_07\"}";
            } else if (path.equals("/api/v1/vcInfoContainer")) {
                status = 200;
                body = "{\"bioModelSummaries\":[],\"mathModelSummaries\":[],\"geometrySummaries\":[],\"vcImageSummaries\":[]}";
            } else if (path.endsWith("/vcml_download")) {
                status = 200;   // as dev answers it: raw XML, not a JSON string
                contentType = "text/xml;charset=UTF-8";
                body = "<vcml/>";
            } else if (path.equals("/api/v1/users/bearerToken")) {
                status = 200;
                body = "{\"token\":\"legacy-token\",\"creationDateSeconds\":1,\"expireDateSeconds\":2,\"userId\":\"owner\",\"userKey\":\"17\"}";
            } else {
                status = 404;
                contentType = "application/problem+json";
                body = PROBLEM_404;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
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
        server.stop(0);
        if (previousIsHttp == null) {
            System.clearProperty(PropertyLoader.isHTTP);
        } else {
            System.setProperty(PropertyLoader.isHTTP, previousIsHttp);
        }
    }

    /** The session's connection factory (its API client), made by {@link #factory()}. */
    private RemoteProxyVCellConnectionFactory factory;

    private RemoteProxyVCellConnectionFactory factory() throws Exception {
        int port = server.getAddress().getPort();
        RemoteProxyVCellConnectionFactory factory = new RemoteProxyVCellConnectionFactory("localhost", port, "/api/v0", "localhost", port);
        factory.getAuth0ConnectionUtils().auth0SignIn(true);   // the REST client, built with no credentials
        this.factory = factory;
        return factory;
    }

    /** Browse, open, read run status, poll the announcement, and ask for results. */
    private void browseOpenStatusResults(VCellConnection connection) throws Exception {
        // the version check made on connecting (D-16, decision C; #2402): /api/v2/version, anonymous
        factory.getVCellApiClient().getVersionInfo(java.time.Duration.ofSeconds(10));
        connection.getUserMetaDbServer().getVCInfoContainer();
        assertEquals("<vcml/>", connection.getUserMetaDbServer().getBioModelXML(new KeyValue("303256593")).toString(), "opened");
        SimulationControllerV2Facade simulations = (SimulationControllerV2Facade) connection.getSimulationController();
        try {
            simulations.getSimulationStatus(new KeyValue("1001"));
        } catch (Exception e) {
            // the stub has no status for it: only the request matters here
        }
        new AnnouncementPoll().poll(simulations.v2Client());
        VCSimulationDataIdentifier results =
                new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("1001"), new User("owner", new KeyValue("17"))), 0);
        // results over /api/v2/data (field values step 9, dataset metadata step 7): anonymous where not signed in
        try {
            connection.getDataSetController().getDataSetTimes(results);
        } catch (SignInRequiredException e) {
            throw new AssertionError("results metadata is read over v2, not refused locally", e);
        } catch (Exception e) {
            // the stub has no such dataset (404): only the request matters here
        }
        // a results call with no v2 endpoint yet (D19) stays on RPC
        try {
            connection.getDataSetController().getDataSetMetadata(results);
        } catch (SignInRequiredException e) {
            throw e;
        } catch (Exception e) {
            // signed in, the stub refuses the RPC: only the request matters here
        }
    }

    private List<String> paths() {
        return requests.stream().map(r -> r[0] + " " + r[1]).toList();
    }

    @Test
    public void notSignedInSendsNoTokenAndNothingToV0() throws Exception {
        RemoteProxyVCellConnectionFactory factory = factory();
        VCellConnection connection = factory.createVCellConnection(new UserLoginInfo(null));
        assertEquals(null, connection.getUserLoginInfo().getUser(), "no user");

        SignInRequiredException results = assertThrows(SignInRequiredException.class, () -> browseOpenStatusResults(connection));
        assertEquals(SignInRequired.VIEW_RESULTS, results.getMessage(), "results over RPC (D19): refused here, not sent");
        assertThrows(SignInRequiredException.class, connection::getMessageEvents, "no v0 /events");

        assertEquals(List.of("GET /api/v2/version", "GET /api/v1/vcInfoContainer", "GET /api/v1/bioModel/303256593/vcml_download",
                "GET /api/v2/simulations/1001/run-status", "GET /api/v2/announcement",
                "GET /api/v2/data/simulations/1001/jobs/0/info"), paths(), "results metadata over v2, anonymously");
        for (String[] request : requests) {
            assertEquals("-", request[2], "no Authorization on " + request[0] + " " + request[1]);
            assertTrue(!request[1].startsWith("/api/v0"), "no /api/v0 request at all, /swversion included: " + request[1]);
        }
    }

    @Test
    public void signedInSendsItsTokenAndIsAllowedTheLoginOnlyRoutes() throws Exception {
        RemoteProxyVCellConnectionFactory factory = factory();
        // the control: as a browser sign-in would, the REST client carries the user's token
        Field field = VCellApiClient.class.getDeclaredField("apiClient");
        field.setAccessible(true);
        ApiClient client = (ApiClient) field.get(factory.getVCellApiClient());
        var interceptor = client.getRequestInterceptor();
        client.setRequestInterceptor(builder -> {
            interceptor.accept(builder);
            builder.header("Authorization", "Bearer auth0-token");
        });

        VCellConnection connection = factory.createVCellConnection(new UserLoginInfo("owner"));
        browseOpenStatusResults(connection);

        List<String> paths = paths();
        assertEquals("POST /api/v1/users/bearerToken", paths.get(0), "the legacy token, for v0: login only");
        assertTrue(paths.contains("GET /api/v2/data/simulations/1001/jobs/0/info"), "results metadata over v2: " + paths);
        assertTrue(paths.contains("POST /api/v0/rpc"), "D19 over RPC, with the legacy token: " + paths);
        for (String[] request : requests) {
            // the version check is asked without a sign-in for every session (#2402)
            String expected = request[1].equals("/api/v2/version") ? "-"
                    : request[1].startsWith("/api/v0/") ? "Bearer legacy-token" : "Bearer auth0-token";
            assertEquals(expected, request[2], request[0] + " " + request[1]);
        }
    }
}
