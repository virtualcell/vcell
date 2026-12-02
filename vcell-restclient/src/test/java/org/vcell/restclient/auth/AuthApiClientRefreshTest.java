package org.vcell.restclient.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import com.nimbusds.oauth2.sdk.token.BearerAccessToken;
import com.nimbusds.oauth2.sdk.token.RefreshToken;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Re-review of #2390, 1: a refresh the token endpoint refuses is a {@link TokenRefreshRefusedException} (sign in
 * again); a token endpoint that cannot be reached is an IOException (transient). A refresh answered without a new
 * refresh token keeps the one held.
 */
@Tag("Fast")
public class AuthApiClientRefreshTest {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();

    private URI tokenEndpoint(int status, String body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/oauth/token", exchange -> {
            calls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            exchange.close();
        });
        server.start();
        return new URI("http://localhost:" + server.getAddress().getPort() + "/oauth/token");
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static AuthApiClient client(URI tokenEndpoint, RefreshToken refreshToken) throws Exception {
        return new AuthApiClient(new URI("http://localhost:1/api"), tokenEndpoint, new BearerAccessToken("old", 3600, null),
                refreshToken, true);
    }

    @Test
    public void aRefusedRefreshIsARefusal() throws Exception {
        AuthApiClient c = client(tokenEndpoint(400, "{\"error\":\"invalid_grant\",\"error_description\":\"Unknown or invalid refresh token.\"}"),
                new RefreshToken("rt"));
        assertThrows(TokenRefreshRefusedException.class, c::refreshAccessToken);
        assertEquals("old", c.getAccessToken(), "nothing replaced");
    }

    @Test
    public void noRefreshTokenIsARefusal() throws Exception {
        assertThrows(TokenRefreshRefusedException.class, () -> client(new URI("http://localhost:1/oauth/token"), null).refreshAccessToken());
    }

    @Test
    public void anUnreachableTokenEndpointIsTransient() throws Exception {
        URI endpoint = tokenEndpoint(200, "{}");
        server.stop(0);
        server = null;
        Exception e = assertThrows(Exception.class, () -> client(endpoint, new RefreshToken("rt")).refreshAccessToken());
        assertInstanceOf(java.io.IOException.class, e, "a transport failure, not a refusal");
    }

    @Test
    public void aRefreshWithoutANewRefreshTokenKeepsTheOneHeld() throws Exception {
        AuthApiClient c = client(tokenEndpoint(200, "{\"access_token\":\"new\",\"token_type\":\"Bearer\",\"expires_in\":3600}"),
                new RefreshToken("rt"));
        c.refreshAccessToken();
        assertEquals("new", c.getAccessToken());
        assertEquals("rt", c.getRefreshToken(), "kept: the provider rotates it only when it sends one");
        assertEquals(1, calls.get());
    }
}
