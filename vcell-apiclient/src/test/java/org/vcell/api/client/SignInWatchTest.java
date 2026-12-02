package org.vcell.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.SimulationsApi;

/**
 * Review of #2390, 3: a v2 401 to a signed-in request (or a token refresh that fails) means the session's sign-in is
 * lost, and the desktop is told once per sign-in, however many calls fail. A guest's 401 is not a lost sign-in.
 */
@Tag("Fast")
public class SignInWatchTest {

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger told = new AtomicInteger();
    private final SignInWatch watch = new SignInWatch();

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] body = "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/problem+json");
            exchange.sendResponseHeaders(401, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
            exchange.close();
        });
        server.start();
        watch.setListener(told::incrementAndGet);
    }

    @AfterEach
    public void stop() {
        server.stop(0);
    }

    private ApiClient client(boolean signedIn) {
        ApiClient client = new ApiClient();
        client.setScheme("http");
        client.setHost("localhost");
        client.setPort(server.getAddress().getPort());
        client.setBasePath("");
        if (signedIn) {
            client.setRequestInterceptor(builder -> builder.header("Authorization", "Bearer expired"));
        }
        watch.watch(client, signedIn);
        return client;
    }

    @Test
    public void aSignedInSessionsV2401IsReportedOnceNotPerCall() {
        SimulationsApi api = new SimulationsApi(client(true));
        for (int i = 0; i < 5; i++) {
            ApiException e = assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
            assertEquals(401, e.getCode(), "the call still fails as before; only the session is told");
        }
        assertEquals(5, requests.get());
        assertEquals(1, told.get(), "prompted once, not once per failing call");
        assertTrue(watch.isLost());

        watch.signedIn();   // the user signed in again: a later loss is reported again
        assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        assertEquals(2, told.get());
    }

    @Test
    public void aGuestsV2401IsNotALostSignIn() {
        SimulationsApi api = new SimulationsApi(client(false));
        assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        assertEquals(0, told.get(), "a guest sends no sign-in");
        assertFalse(watch.isLost());
    }

    /** Re-review of #2390, 1: a network blip on the way to the token endpoint fails that call, and nothing else. */
    @Test
    public void aTokenRefreshThatCannotReachTheServerIsNotALostSignIn() {
        ApiClient client = client(false);
        client.setRequestInterceptor(builder -> {
            throw new RuntimeException("failed to refresh accessToken: connect timed out",
                    new java.io.IOException("connect timed out"));
        });
        watch.watch(client, true);
        SimulationsApi api = new SimulationsApi(client);
        assertThrows(RuntimeException.class, () -> api.getSimulationRunStatus("1001"), "that one call fails");
        assertEquals(0, told.get(), "a transient failure is not a lost sign-in");
        assertFalse(watch.isLost());
    }

    @Test
    public void aTokenRefreshTheServerRefusesIsALostSignIn() {
        ApiClient client = client(false);
        client.setRequestInterceptor(builder -> {
            throw new org.vcell.restclient.auth.TokenRefreshRefusedException("the sign-in could not be renewed: invalid_grant");
        });
        watch.watch(client, true);
        SimulationsApi api = new SimulationsApi(client);
        assertThrows(RuntimeException.class, () -> api.getSimulationRunStatus("1001"));
        assertThrows(RuntimeException.class, () -> api.getSimulationRunStatus("1001"));
        assertEquals(0, requests.get(), "never sent");
        assertEquals(1, told.get());
    }
}
