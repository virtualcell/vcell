package org.vcell.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.ApiClient;
import org.vcell.util.UserCancelException;

/**
 * A browser sign-in cancelled ({@link VCellApiClient#cancelPendingSignIn}: the user chose to continue without signing
 * in, to sign in again, to log out) is never committed, even once its VCell identity is found: its identity is not
 * looked up again, and the session's client (here, one not signed in) is unchanged. The identity of a sign-in is
 * looked up only with the sign-in's own client, never with the session's.
 */
@Tag("Fast")
public class SignInCancelTest {

    private HttpServer server;
    /** Each request: path and Authorization ("-" for none). */
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requests.add(path + " " + (authorization == null ? "-" : authorization));
            exchange.getRequestBody().readAllBytes();
            boolean mappedUser = path.equals("/api/v1/users/mappedUser") && authorization != null;
            int status = mappedUser ? 200 : 401;
            byte[] bytes = (mappedUser ? "{\"userName\":\"owner\"}"
                    : "{\"type\":\"/api/problems/unauthorized\",\"title\":\"t\",\"status\":401}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    public void stop() {
        server.stop(0);
    }

    private VCellApiClient notSignedIn() throws Exception {
        VCellApiClient api = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        api.createNotSignedInClient(true);
        return api;
    }

    private ApiClient browserSignIn() {
        ApiClient signedIn = new ApiClient();
        signedIn.setScheme("http");
        signedIn.setHost("localhost");
        signedIn.setPort(server.getAddress().getPort());
        signedIn.setBasePath("");
        signedIn.setRequestInterceptor(builder -> builder.header("Authorization", "Bearer new-account"));
        return signedIn;
    }

    @Test
    public void aCancelledSignInIsNeverCommitted() throws Exception {
        VCellApiClient api = notSignedIn();
        ApiClient before = api.currentClient();
        api.beginSignIn(browserSignIn());

        api.cancelPendingSignIn();   // the user continued without signing in while the identity was looked up

        requests.clear();
        assertThrows(UserCancelException.class, api::isPendingSignInMapped, "cancelled: no identity to look up");
        assertEquals(List.of(), requests, "nothing asked, with either client");
        assertFalse(api.commitSignIn(), "nothing to commit");
        assertSame(before, api.currentClient(), "the session's client without credentials stays");
        assertEquals(null, api.getCachedVCellUserName());
    }

    @Test
    public void aSignInNotCancelledIsCommitted() throws Exception {
        // the control: the same sign-in, not cancelled, is looked up with its own client and committed
        VCellApiClient api = notSignedIn();
        ApiClient before = api.currentClient();
        ApiClient signedIn = browserSignIn();
        api.beginSignIn(signedIn);

        assertTrue(api.isPendingSignInMapped());
        assertEquals(List.of("/api/v1/users/mappedUser Bearer new-account"), requests, "with the sign-in's own client");
        assertTrue(api.commitSignIn());
        assertSame(signedIn, api.currentClient());
        assertEquals("owner", api.getCachedVCellUserName());
        assertTrue(before != api.currentClient());
    }

    @Test
    public void withNoSignInPendingTheSessionsClientIsNotAsked() throws Exception {
        VCellApiClient api = notSignedIn();
        assertThrows(UserCancelException.class, api::isPendingSignInMapped);
        assertEquals(List.of(), requests);
    }

    @Test
    public void cancellingWithNothingPendingChangesNothing() throws Exception {
        VCellApiClient api = notSignedIn();
        ApiClient before = api.currentClient();
        api.cancelPendingSignIn();
        assertSame(before, api.currentClient());
        // a sign-in begun after the cancel is not affected by it
        api.beginSignIn(browserSignIn());
        assertTrue(api.isPendingSignInMapped());
        assertTrue(api.commitSignIn());
    }
}
