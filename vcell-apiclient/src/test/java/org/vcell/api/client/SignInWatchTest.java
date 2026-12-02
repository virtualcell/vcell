package org.vcell.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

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
    /** The tokens the server accepts (answered 404, not 401); every other request is answered 401. */
    private final java.util.Set<String> accepted = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final AtomicInteger told = new AtomicInteger();
    private final SignInWatch watch = new SignInWatch();

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            String token = exchange.getRequestHeaders().getFirst("Authorization");
            int status = token != null && accepted.contains(token) ? 404 : 401;
            byte[] body = ("{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":" + status + "}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/problem+json");
            exchange.sendResponseHeaders(status, body.length);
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

    /** A signed-in client whose token is {@code token} and whose forced refresh is {@code refresher}. */
    private SimulationsApi signedIn(AtomicReference<String> token, SignInWatch.Refresher refresher) {
        ApiClient client = new ApiClient();
        client.setScheme("http");
        client.setHost("localhost");
        client.setPort(server.getAddress().getPort());
        client.setBasePath("");
        client.setRequestInterceptor(builder -> builder.header("Authorization", "Bearer " + token.get()));
        watch.watch(client, true, refresher);
        return new SimulationsApi(client);
    }

    /**
     * Round 9, 2: a single 401 (vcell-rest briefly unable to verify tokens) forces one token refresh; the next request,
     * with the refreshed token, is answered: the sign-in is not lost.
     */
    @Test
    public void aSingle401ForcesARefreshAndIsNotALostSignIn() {
        AtomicReference<String> token = new AtomicReference<>("t0");
        AtomicInteger refreshes = new AtomicInteger();
        accepted.add("Bearer t1");   // the blip: the server could not verify t0, the one request that carried it
        SimulationsApi api = signedIn(token, () -> {
            refreshes.incrementAndGet();
            token.set("t1");
            return "t1";
        });
        assertEquals(401, assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001")).getCode(),
                "the request that got the 401 fails as before");
        assertEquals(1, refreshes.get(), "one forced refresh");
        assertEquals(404, assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001")).getCode());
        assertEquals(0, told.get(), "not a lost sign-in");
        assertFalse(watch.isLost());
    }

    /**
     * Round 9, 2, and its review (#2394, 2): a request with the refreshed token answered 401 right after the refresh
     * (requests queued behind the first 401 go out with it at once, during the same brief outage) is not yet a
     * verdict; one answered 401 after the confirmation delay is: the sign-in is lost, once.
     */
    @Test
    public void a401AfterAForcedRefreshIsALostSignIn() throws Exception {
        watch.setConfirmAfterMillis(300);
        AtomicReference<String> token = new AtomicReference<>("t0");
        AtomicInteger refreshes = new AtomicInteger();
        SimulationsApi api = signedIn(token, () -> {
            token.set("t" + refreshes.incrementAndGet());
            return token.get();
        });
        assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        assertEquals(0, told.get(), "one 401 is not yet a lost sign-in");
        for (int i = 0; i < 3; i++) {
            assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        }
        assertEquals(0, told.get(), "401s to the refreshed token right after the refresh are not yet a verdict");
        Thread.sleep(400);
        assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        assertEquals(1, told.get(), "the refreshed token refused after the confirmation delay");
        for (int i = 0; i < 4; i++) {
            assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        }
        assertEquals(1, told.get(), "told once");
        assertEquals(1, refreshes.get(), "no loop of refreshes");
    }

    /**
     * Review of #2394, 3: after a new sign-in replaced the client, a task still running on the old client (whose refusal
     * that client remembers) reports nothing; the new client's own refusal is still reported.
     */
    @Test
    public void anEarlierSignInsClientDoesNotReportALoss() {
        ApiClient old = new ApiClient();
        old.setScheme("http");
        old.setHost("localhost");
        old.setPort(server.getAddress().getPort());
        old.setBasePath("");
        old.setRequestInterceptor(builder -> {
            throw new org.vcell.restclient.auth.TokenRefreshRefusedException("the sign-in could not be renewed: invalid_grant");
        });
        watch.watch(old, true, () -> "unused");   // the first sign-in's client, as VCellApiClient.authenticate watches it
        watch.signedIn();
        SimulationsApi fresh = signedIn(new AtomicReference<>("t0"), () -> {
            throw new org.vcell.restclient.auth.TokenRefreshRefusedException("the sign-in could not be renewed: invalid_grant");
        });   // a new sign-in: its client watched
        watch.signedIn();

        SimulationsApi stale = new SimulationsApi(old);
        assertThrows(RuntimeException.class, () -> stale.getSimulationRunStatus("1001"), "the old client's call fails");
        assertEquals(0, told.get(), "the old client's remembered refusal says nothing about the new sign-in");
        assertFalse(watch.isLost());

        assertThrows(ApiException.class, () -> fresh.getSimulationRunStatus("1001"));
        assertEquals(1, told.get(), "the new client's own refusal is reported");
    }

    /** Round 9, 2: the forced refresh refused: the sign-in is lost at once. */
    @Test
    public void a401WhoseForcedRefreshIsRefusedIsALostSignIn() {
        SimulationsApi api = signedIn(new AtomicReference<>("t0"), () -> {
            throw new org.vcell.restclient.auth.TokenRefreshRefusedException("the sign-in could not be renewed: invalid_grant");
        });
        assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        assertEquals(1, told.get());
        assertTrue(watch.isLost());
    }

    /**
     * Round 9, 2: the 401s of one burst (requests already sent with the old token) force one refresh, not one each; a
     * forced refresh that fails on the way is not a lost sign-in.
     */
    @Test
    public void aBurstOf401sForcesOneRefresh() {
        AtomicInteger refreshes = new AtomicInteger();
        SimulationsApi api = signedIn(new AtomicReference<>("t0"), () -> {
            refreshes.incrementAndGet();
            throw new java.io.IOException("connect timed out");
        });
        for (int i = 0; i < 5; i++) {
            assertThrows(ApiException.class, () -> api.getSimulationRunStatus("1001"));
        }
        assertEquals(1, refreshes.get(), "one forced refresh for the burst");
        assertEquals(0, told.get(), "a refresh that could not reach the server is not a lost sign-in");
    }

    /** A signed-in client that cannot refresh its token (no {@link SignInWatch.Refresher}): a 401 is a lost sign-in. */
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
