package org.vcell.restclient.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.nimbusds.oauth2.sdk.AuthorizationResponse;
import com.nimbusds.oauth2.sdk.AuthorizationSuccessResponse;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.UserCancelException;

/**
 * A browser login waiting for the browser ends at once, with {@link UserCancelException}, when it is cancelled from
 * another thread ({@link InteractiveLogin#cancelPendingLogin}): the user chose something else in VCell (to continue
 * without signing in, to sign in again, to log out). Its callback server, on a real port, is closed, and a login
 * cancelled before it reached the browser opens none. No browser opens in these tests: the opener only records.
 */
@Tag("Fast")
public class PendingLoginCancelTest {

    private static final String CALLBACK = "/oidc_test_callback";
    private final List<URI> opened = new CopyOnWriteArrayList<>();
    private final ExecutorService executor = Executors.newCachedThreadPool();

    @AfterEach
    public void restore() {
        InteractiveLogin.cancelPendingLogin();
        InteractiveLogin.setBrowserOpener(null);
        executor.shutdownNow();
    }

    /** Waits for the browser on another thread, as a login does, with a browser that opens nothing. */
    private Future<AuthorizationResponse> waitForTheBrowser(InteractiveLogin.PendingLogin login, HttpServer callbackServer) {
        InteractiveLogin.setBrowserOpener(uri -> opened.add(uri));
        return executor.submit(() -> {
            try {
                return InteractiveLogin.getAuthorizationResponseAutomated(login, callbackServer, CALLBACK,
                        URI.create("https://localhost/auth?client_id=test"), URI.create("https://localhost/login_success"));
            } finally {
                InteractiveLogin.endLogin(login);
            }
        });
    }

    private void awaitBrowserOpened() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (opened.isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(1, opened.size(), "the login page was opened (in the stand-in browser)");
    }

    private static boolean acceptsConnections(int port) {
        try (Socket ignored = new Socket("localhost", port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @Test
    public void aCancelEndsTheWaitAtOnce() throws Exception {
        HttpServer callbackServer = InteractiveLogin.createCallbackServer(List.of(0));
        int port = callbackServer.getAddress().getPort();
        InteractiveLogin.PendingLogin login = InteractiveLogin.beginLogin();
        Future<AuthorizationResponse> waiting = waitForTheBrowser(login, callbackServer);
        awaitBrowserOpened();

        assertThrows(TimeoutException.class, () -> waiting.get(300, TimeUnit.MILLISECONDS), "still waiting for the browser");
        assertTrue(InteractiveLogin.isLoginPending());
        assertTrue(acceptsConnections(port), "the callback server listens while the login waits");

        long start = System.nanoTime();
        assertTrue(InteractiveLogin.cancelPendingLogin(), "there was a login to cancel");
        ExecutionException ended = assertThrows(ExecutionException.class, () -> waiting.get(5, TimeUnit.SECONDS),
                "the wait ends once cancelled, not after its 10 minutes");
        assertInstanceOf(UserCancelException.class, ended.getCause());
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2000, "promptly");
        assertFalse(InteractiveLogin.isLoginPending());
        assertFalse(acceptsConnections(port), "the callback server is closed");
        assertFalse(InteractiveLogin.cancelPendingLogin(), "nothing is left to cancel");
    }

    @Test
    public void theBrowsersRedirectStillSignsIn() throws Exception {
        HttpServer callbackServer = InteractiveLogin.createCallbackServer(List.of(0));
        int port = callbackServer.getAddress().getPort();
        Future<AuthorizationResponse> waiting = waitForTheBrowser(InteractiveLogin.beginLogin(), callbackServer);
        awaitBrowserOpened();

        HttpResponse<String> redirect = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
                .send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + CALLBACK + "?code=the-code&state=the-state")).build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(303, redirect.statusCode(), "the browser is sent on to the success page");
        AuthorizationResponse response = waiting.get(5, TimeUnit.SECONDS);
        assertEquals("the-code", ((AuthorizationSuccessResponse) response).getAuthorizationCode().getValue());
    }

    @Test
    public void aLoginCancelledBeforeItWaitsOpensNoBrowser() throws Exception {
        HttpServer callbackServer = InteractiveLogin.createCallbackServer(List.of(0));
        InteractiveLogin.PendingLogin login = InteractiveLogin.beginLogin();
        assertTrue(InteractiveLogin.cancelPendingLogin());

        ExecutionException ended = assertThrows(ExecutionException.class,
                () -> waitForTheBrowser(login, callbackServer).get(5, TimeUnit.SECONDS));
        assertInstanceOf(UserCancelException.class, ended.getCause());
        assertTrue(opened.isEmpty(), "no browser was opened");
    }

    @Test
    public void aNewLoginSupersedesTheOneWaiting() throws Exception {
        HttpServer callbackServer = InteractiveLogin.createCallbackServer(List.of(0));
        Future<AuthorizationResponse> first = waitForTheBrowser(InteractiveLogin.beginLogin(), callbackServer);
        awaitBrowserOpened();

        InteractiveLogin.PendingLogin second = InteractiveLogin.beginLogin();
        ExecutionException ended = assertThrows(ExecutionException.class, () -> first.get(5, TimeUnit.SECONDS));
        assertInstanceOf(UserCancelException.class, ended.getCause());
        assertTrue(InteractiveLogin.isLoginPending(), "the new login is the one pending");
        InteractiveLogin.endLogin(second);
        assertFalse(InteractiveLogin.isLoginPending());
    }
}
