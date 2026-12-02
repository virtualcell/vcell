package org.vcell.api.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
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
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.SimulationsApi;

import cbit.vcell.client.server.SignInRequiredException;

/**
 * Review of #2404: a browser sign-in from a session that is not signed in becomes the session's only once its VCell
 * identity is found. If the mapping is not found (or fails), the sign-in is abandoned and the session keeps its client
 * without credentials unchanged, with what that client marked sign-in-only; nothing is left half-switched.
 */
@Tag("Fast")
public class SignInCommitTest {

    private HttpServer server;
    /** Each request: path and Authorization ("-" for none). */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile boolean mapped = false;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requests.add(path + " " + (authorization == null ? "-" : authorization));
            exchange.getRequestBody().readAllBytes();
            int status;
            String body;
            if (path.equals("/api/v1/users/mappedUser")) {
                status = mapped ? 200 : 404;
                body = mapped ? "{\"userName\":\"owner\"}" : "{\"type\":\"/api/problems/not-found\",\"title\":\"t\",\"status\":404}";
            } else {
                status = authorization == null ? 401 : 404;
                body = "{\"type\":\"/api/problems/not-found\",\"title\":\"t\",\"status\":" + status + "}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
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

    /** A session that is not signed in, which has marked one read sign-in-only. */
    private VCellApiClient notSignedIn() throws Exception {
        VCellApiClient api = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        api.createNotSignedInClient(true);
        SimulationsApi simulations = api.getSimulationsApi(java.time.Duration.ofSeconds(5));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("1001"));   // 401: marked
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
    public void aSignInWithNoIdentityIsAbandonedAndTheSessionIsUnchanged() throws Exception {
        VCellApiClient api = notSignedIn();
        ApiClient before = api.currentClient();

        api.beginSignIn(browserSignIn());
        assertSame(before, api.currentClient(), "not switched while the identity is looked up");
        assertFalse(api.isVCellIdentityMapped(), "the new account has no VCell identity");
        assertTrue(requests.contains("/api/v1/users/mappedUser Bearer new-account"), "looked up with the sign-in's own client");
        api.abandonSignIn();

        assertSame(before, api.currentClient(), "the client without credentials stays");
        SimulationsApi simulations = api.getSimulationsApi(java.time.Duration.ofSeconds(5));
        assertThrows(SignInRequiredException.class, () -> simulations.getSimulationRunStatus("2002"), "its marks stay too");
        api.commitSignIn();   // nothing pending any more: a no-op
        assertSame(before, api.currentClient());
    }

    @Test
    public void aPendingLookupLeavesTheSessionsUserNameAlone() throws Exception {
        VCellApiClient api = notSignedIn();
        mapped = true;
        assertEquals("owner", api.getVCellUserNameFromAuth0Mapping(), "a lookup of the session itself caches its name");
        assertEquals("owner", api.getCachedVCellUserName());

        mapped = false;   // the new account has no identity yet
        api.beginSignIn(browserSignIn());
        for (int poll = 0; poll < 3; poll++) {
            assertEquals(null, api.getVCellUserNameFromAuth0Mapping(), "the sign-in's own answer");
        }
        assertEquals("owner", api.getCachedVCellUserName(), "the session's name is not touched by the sign-in's polls");
        api.abandonSignIn();
        assertEquals("owner", api.getCachedVCellUserName());
    }

    @Test
    public void theNameACommittedSignInFoundBecomesTheSessions() throws Exception {
        VCellApiClient api = notSignedIn();
        mapped = true;
        api.beginSignIn(browserSignIn());
        assertEquals("owner", api.getVCellUserNameFromAuth0Mapping());
        assertEquals(null, api.getCachedVCellUserName(), "not before the commit");
        api.commitSignIn();
        assertEquals("owner", api.getCachedVCellUserName());
    }

    @Test
    public void aNewSignInReplacesOneNeverCommitted() throws Exception {
        VCellApiClient api = notSignedIn();
        mapped = true;
        ApiClient first = browserSignIn();
        api.beginSignIn(first);            // its dispatch cancelled before the identity was looked up
        ApiClient second = browserSignIn();
        second.setRequestInterceptor(builder -> builder.header("Authorization", "Bearer second"));
        api.beginSignIn(second);
        api.getVCellUserNameFromAuth0Mapping();
        assertTrue(requests.contains("/api/v1/users/mappedUser Bearer second"));
        assertFalse(requests.contains("/api/v1/users/mappedUser Bearer new-account"), "the stale sign-in's token never goes out");
    }

    @Test
    public void aSignInWithAnIdentityBecomesTheSessions() throws Exception {
        // the control: the identity is found, so the sign-in is committed and its token goes out
        VCellApiClient api = notSignedIn();
        ApiClient before = api.currentClient();
        mapped = true;

        api.beginSignIn(browserSignIn());
        assertTrue(api.isVCellIdentityMapped());
        api.commitSignIn();

        assertNotSame(before, api.currentClient());
        requests.clear();
        SimulationsApi simulations = api.getSimulationsApi(java.time.Duration.ofSeconds(5));
        assertThrows(ApiException.class, () -> simulations.getSimulationRunStatus("2002"));
        assertEquals(List.of("/api/v2/simulations/2002/run-status Bearer new-account"), requests);
    }
}
