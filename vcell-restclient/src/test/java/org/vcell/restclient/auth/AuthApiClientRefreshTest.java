package org.vcell.restclient.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.nimbusds.oauth2.sdk.token.BearerAccessToken;
import com.nimbusds.oauth2.sdk.token.RefreshToken;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Re-reviews of #2390 (1, round 3; 1 and 2, round 4): only an OAuth refusal of the refresh is a
 * {@link TokenRefreshRefusedException} (sign in again); no answer, a timeout, a 5xx, a 429 or a proxy's error page is
 * an IOException (transient). The refresh is single-flight, has timeouts, and after a transient failure the requests
 * waiting behind it do not each try again. A refresh answered without a new refresh token keeps the one held.
 */
@Tag("Fast")
public class AuthApiClientRefreshTest {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();

    private URI tokenEndpoint(int status, String contentType, String body, long delayMillis) throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/oauth/token", exchange -> {
            calls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException ignored) {
                // stopped with the server
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            } catch (IOException ignored) {
                // the client gave up (a timeout test)
            }
            exchange.close();
        });
        server.start();
        return new URI("http://localhost:" + server.getAddress().getPort() + "/oauth/token");
    }

    private URI tokenEndpoint(int status, String body) throws Exception {
        return tokenEndpoint(status, "application/json", body, 0);
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static AuthApiClient client(URI tokenEndpoint, RefreshToken refreshToken, long accessLifetimeSeconds) throws Exception {
        return new AuthApiClient(new URI("http://localhost:1/api"), tokenEndpoint,
                new BearerAccessToken("old", accessLifetimeSeconds, null), refreshToken, true);
    }

    private static AuthApiClient client(URI tokenEndpoint, RefreshToken refreshToken) throws Exception {
        return client(tokenEndpoint, refreshToken, 3600);
    }

    private static final String OK = "{\"access_token\":\"new\",\"token_type\":\"Bearer\",\"expires_in\":3600}";

    @Test
    public void aRefusedRefreshIsARefusal() throws Exception {
        AuthApiClient c = client(tokenEndpoint(400, "{\"error\":\"invalid_grant\",\"error_description\":\"Unknown or invalid refresh token.\"}"),
                new RefreshToken("rt"));
        assertThrows(TokenRefreshRefusedException.class, c::refreshAccessToken);
        assertEquals("old", c.getAccessToken(), "nothing replaced");
    }

    /** Round 5, 1: Auth0 answers an expired, revoked or reused refresh token with 403 invalid_grant: a refusal. */
    @Test
    public void auth0sForbiddenInvalidGrantIsARefusal() throws Exception {
        AuthApiClient c = client(tokenEndpoint(403, "{\"error\":\"invalid_grant\",\"error_description\":\"Unknown or invalid refresh token.\"}"),
                new RefreshToken("rt"));
        assertThrows(TokenRefreshRefusedException.class, c::refreshAccessToken);
        assertEquals("old", c.getAccessToken(), "nothing replaced");
    }

    /**
     * Round 9, 3: a refusal is remembered. Later requests (the request interceptor) and later refreshes fail with it,
     * without sending the dead refresh token to the token endpoint again.
     */
    @Test
    public void aRefusalIsRememberedWithoutAskingTheTokenEndpointAgain() throws Exception {
        AuthApiClient c = client(tokenEndpoint(403, "{\"error\":\"invalid_grant\",\"error_description\":\"Unknown or invalid refresh token.\"}"),
                new RefreshToken("rt"), 0);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:1/api/v2/x"));
        assertThrows(TokenRefreshRefusedException.class, () -> c.getRequestInterceptor().accept(request));
        assertEquals(1, calls.get());
        for (int i = 0; i < 3; i++) {
            assertThrows(TokenRefreshRefusedException.class, () -> c.getRequestInterceptor().accept(request));
        }
        assertThrows(TokenRefreshRefusedException.class, c::refreshAccessToken);
        assertEquals(1, calls.get(), "the token endpoint was asked once, not once per request");
    }

    /** Round 5, 1: a rate limit is transient even when it carries a refusal code. */
    @Test
    public void aRateLimitIsTransientWhateverItsCode() throws Exception {
        AuthApiClient c = client(tokenEndpoint(429, "{\"error\":\"invalid_grant\"}"), new RefreshToken("rt"));
        assertInstanceOf(IOException.class, assertThrows(Exception.class, c::refreshAccessToken));
    }

    @Test
    public void noRefreshTokenIsARefusal() throws Exception {
        assertThrows(TokenRefreshRefusedException.class, () -> client(new URI("http://localhost:1/oauth/token"), null).refreshAccessToken());
    }

    @Test
    public void anUnreachableTokenEndpointIsTransient() throws Exception {
        URI endpoint = tokenEndpoint(200, OK);
        server.stop(0);
        server = null;
        Exception e = assertThrows(Exception.class, () -> client(endpoint, new RefreshToken("rt")).refreshAccessToken());
        assertInstanceOf(IOException.class, e, "a transport failure, not a refusal");
    }

    /** Round 4, 1: an Auth0 incident (5xx), a rate limit (429) or a proxy's error page is not a refusal. */
    @Test
    public void aServerErrorARateLimitOrAnErrorPageIsTransient() throws Exception {
        for (Object[] answer : List.of(
                new Object[]{503, "application/json", "{\"error\":\"temporarily_unavailable\"}"},
                new Object[]{500, "application/json", "{\"error\":\"server_error\"}"},
                new Object[]{429, "application/json", "{\"error\":\"too_many_requests\"}"},
                new Object[]{502, "text/html", "<html><body>502 Bad Gateway</body></html>"},
                new Object[]{504, "text/html", "<html><body>504 Gateway Timeout</body></html>"},
                new Object[]{400, "application/json", "{\"error\":\"temporarily_unavailable\"}"})) {
            stop();
            AuthApiClient c = client(tokenEndpoint((Integer) answer[0], (String) answer[1], (String) answer[2], 0), new RefreshToken("rt"));
            Exception e = assertThrows(Exception.class, c::refreshAccessToken);
            assertInstanceOf(IOException.class, e, "HTTP " + answer[0] + " is transient: " + e);
            assertEquals("old", c.getAccessToken());
        }
    }

    @Test
    public void aRefreshWithoutANewRefreshTokenKeepsTheOneHeld() throws Exception {
        AuthApiClient c = client(tokenEndpoint(200, OK), new RefreshToken("rt"));
        c.refreshAccessToken();
        assertEquals("new", c.getAccessToken());
        assertEquals("rt", c.getRefreshToken(), "kept: the provider rotates it only when it sends one");
        assertEquals(1, calls.get());
    }

    /** Round 4, 2: a hung token endpoint is given up on after the read timeout, not waited for forever. */
    @Test
    public void aHungTokenEndpointTimesOut() throws Exception {
        AuthApiClient c = client(tokenEndpoint(200, "application/json", OK, 3_000), new RefreshToken("rt"));
        c.setTokenTimeoutsMillis(1_000, 300);
        long start = System.currentTimeMillis();
        assertInstanceOf(IOException.class, assertThrows(Exception.class, c::refreshAccessToken));
        assertTrue(System.currentTimeMillis() - start < 2_500, "gave up after the read timeout");
    }

    /** Runs the request interceptor (where the refresh happens) on {@code n} threads at once; their failures. */
    private static List<Throwable> concurrently(AuthApiClient c, int n) throws Exception {
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Thread t = new Thread(() -> {
                try {
                    go.await();
                    c.getRequestInterceptor().accept(HttpRequest.newBuilder(URI.create("http://localhost:1/api/v2/x")));
                } catch (Throwable e) {
                    failures.add(e);
                }
            });
            t.start();
            threads.add(t);
        }
        go.countDown();
        for (Thread t : threads) {
            t.join(10_000);
        }
        return failures;
    }

    /** Round 4, nit: concurrent requests with an expired token make one refresh, not one each. */
    @Test
    public void concurrentRequestsMakeOneRefresh() throws Exception {
        AuthApiClient c = client(tokenEndpoint(200, "application/json", OK, 300), new RefreshToken("rt"), 0);
        assertEquals(List.of(), concurrently(c, 6));
        assertEquals(1, calls.get(), "one refresh for six requests");
        assertEquals("new", c.getAccessToken());
    }

    /** Round 4, 2: requests waiting behind a refresh that failed on the way fail with it, without trying again. */
    @Test
    public void requestsWaitingBehindAFailedRefreshDoNotEachTryAgain() throws Exception {
        AuthApiClient c = client(tokenEndpoint(503, "application/json", "{\"error\":\"temporarily_unavailable\"}", 300),
                new RefreshToken("rt"), 0);
        List<Throwable> failures = concurrently(c, 6);
        assertEquals(6, failures.size(), "every request fails");
        for (Throwable t : failures) {
            assertInstanceOf(IOException.class, t.getCause(), "transient: " + t);
        }
        assertEquals(1, calls.get(), "one attempt for the six, not six in a row");
    }
}
