package org.vcell.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.ServerApi;
import org.vcell.restclient.api.SimulationsApi;

import cbit.vcell.client.server.SignInRequired;
import cbit.vcell.client.server.SignInRequiredException;

/**
 * A session that is not signed in, answered {@code 401} (or {@code 302} by a site still on {@code hybrid}), marks that
 * operation sign-in-only for the session and never asks again (docs/api-v2-anonymous-access-design.md §4.2, §4.3).
 */
@Tag("Fast")
public class SignInOnlyOperationsTest {

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 401;
    /** Where a 302 points. */
    private volatile String location = PROVIDER + "/authorize";
    private static final String PROVIDER = "https://login.example";
    private SignInOnlyOperations marks;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            exchange.getRequestBody().readAllBytes();
            byte[] body = ("{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":" + status + "}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/problem+json");
            if (status == 302) {
                exchange.getResponseHeaders().add("Location", location);
            }
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    public void stop() {
        server.stop(0);
    }

    private ApiClient client(boolean watched) {
        ApiClient client = new ApiClient();
        client.setScheme("http");
        client.setHost("localhost");
        client.setPort(server.getAddress().getPort());
        client.setBasePath("");
        if (watched) {
            marks = SignInOnlyOperations.watch(client, URI.create(PROVIDER));
        }
        return client;
    }

    @Test
    public void a401MarksTheOperationAndItIsNeverAskedAgain() {
        SimulationsApi simulations = new SimulationsApi(client(true));
        ApiException first = assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertEquals(401, first.getCode());
        SignInRequiredException again = assertThrows(SignInRequiredException.class, () -> simulations.getSimulationRunStatus("2002"));
        assertEquals(SignInRequired.USE_FEATURE, again.getMessage());
        assertEquals(List.of("GET /api/v2/simulations/1001/run-status"), requests, "the same operation, another id: not sent");
    }

    @Test
    public void a302ToTheOidcProviderMarksIt() {
        status = 302;
        SimulationsApi simulations = new SimulationsApi(client(true));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertThrows(SignInRequiredException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertEquals(1, requests.size());
    }

    @Test
    public void aRedirectElsewhereIsNotASignIn() {
        // the control: a 302 to a maintenance page (not the OIDC provider) marks nothing; both requests are sent
        status = 302;
        location = "https://vcell.example/maintenance.html";
        SimulationsApi simulations = new SimulationsApi(client(true));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertEquals(2, requests.size());
    }

    @Test
    public void theHeartbeatAndTheVersionCheckAreNeverMarked() {
        ServerApi server = new ServerApi(client(true));
        for (int i = 0; i < 2; i++) {
            assertThrows(ApiException.class, server::getAnnouncement);
            assertThrows(ApiException.class, server::getVersion);
        }
        assertEquals(4, requests.size(), "each asked every time, 401 or not");
    }

    @Test
    public void aReconnectClearsTheMarks() {
        SimulationsApi simulations = new SimulationsApi(client(true));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertThrows(SignInRequiredException.class, () -> simulations.getSimulationRunStatus("1001"));
        marks.clear();   // as ClientServerManager.connected() does on every (re)connect
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertEquals(2, requests.size(), "asked again after the reconnect");
    }

    @Test
    public void withoutTheWatchEveryRequestIsSent() {
        // the control: the same requests on a client that is not watched both reach the server
        SimulationsApi simulations = new SimulationsApi(client(false));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("2002"));
        assertEquals(2, requests.size());
    }

    @Test
    public void resultsAreNamedAsResults() {
        assertEquals("GET /api/v2/data/simulations/{id}/jobs/{id}/info",
                SignInOnlyOperations.operationOf("GET", URI.create("http://h/api/v2/data/simulations/42/jobs/0/info")));
        assertEquals(SignInRequired.VIEW_RESULTS, SignInOnlyOperations.refusal(URI.create("http://h/api/v2/data/simulations/42/jobs/0/info")));
        assertEquals(SignInRequired.EXPORT, SignInOnlyOperations.refusal(URI.create("http://h/api/v2/data/exports")));
        assertEquals(SignInRequired.SEARCH_DATABASE, SignInOnlyOperations.refusal(URI.create("http://h/api/v2/dictionary/reactions")));
    }
}
