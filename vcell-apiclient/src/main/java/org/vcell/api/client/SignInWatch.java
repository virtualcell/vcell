package org.vcell.api.client;

import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.auth.AuthApiClient;
import org.vcell.restclient.auth.TokenRefreshRefusedException;

/**
 * Notices that a signed-in desktop session has lost its sign-in on {@code /api/v2}, and says so once.
 *
 * <p>Since the decision of 2026-12-02 (plan D-25) the desktop never retries a failed v2 call over RPC, so a session
 * whose token can no longer be refreshed would otherwise stay "connected" (the v0 heartbeat runs on another token)
 * while every v2 feature fails. Two signs mean the sign-in is lost:
 * <ul>
 *   <li>a {@code 401} answer to a {@code /api/v2/} request that carried a sign-in ({@code Authorization}), confirmed:
 *       a single {@code 401} may be the service briefly unable to verify tokens (fetching the provider's keys), so the
 *       first one forces one token refresh ({@link AuthApiClient#refreshAccessToken}, single-flight there), and the
 *       sign-in is lost only if that refresh is refused, or if a request with the refreshed token is answered
 *       {@code 401} too at least {@value #CONFIRM_AFTER_MILLIS} ms after the refresh (earlier ones may be the same
 *       brief outage). Only the client of the current sign-in is heard: a task still running on an earlier sign-in's
 *       client reports nothing. The {@code 401}s of the same burst (requests already sent with the old token) force no
 *       further refresh: at most one forced refresh per {@value #FORCED_REFRESH_INTERVAL_MILLIS} ms. The request that
 *       got the {@code 401} is not retried; it fails with its {@code 401} as before. A guest's requests carry no
 *       sign-in, and a {@code 401} to them is not a lost sign-in;</li>
 *   <li>the signed-in client's token refresh refused ({@link TokenRefreshRefusedException}: an error response from the
 *       token endpoint, or no refresh token): the request is never sent. A transport failure on the way to the token
 *       endpoint (a laptop waking before its network is back) is not a lost sign-in: that one call fails, and the
 *       next one tries the refresh again.</li>
 * </ul>
 * The listener is told at most once per sign-in ({@link #signedIn()} re-arms it), so a burst of failing calls (the
 * status poll, the event poll, an open dialog) prompts the user once, not once per call.
 */
public final class SignInWatch {

    private static final Logger lg = LogManager.getLogger(SignInWatch.class);

    /** At most one forced token refresh in this long: the 401s of one burst force one refresh, not one each. */
    static final long FORCED_REFRESH_INTERVAL_MILLIS = 30_000;

    /**
     * After a forced refresh, a 401 to the refreshed token counts only this long after the refresh: requests queued
     * behind the 401 go out with the refreshed token at once, and a brief outage of the service's token verification
     * would answer them 401 too. Earlier 401s to it are muted (that call fails as before).
     */
    static final long CONFIRM_AFTER_MILLIS = 10_000;
    private volatile long confirmAfterNanos = java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(CONFIRM_AFTER_MILLIS);

    /** Forces a token refresh and answers the new access token; a refusal is a {@link TokenRefreshRefusedException}. */
    @FunctionalInterface
    public interface Refresher {
        String refresh() throws Exception;
    }

    private final AtomicBoolean reported = new AtomicBoolean(false);
    private volatile Runnable listener = null;
    /** The signed-in client's forced refresh; null for a guest, or a client that cannot refresh. */
    private volatile Refresher refresher = null;

    private final Object forcedRefreshLock = new Object();
    /** When the last forced refresh was made (System.nanoTime), if {@link #forcedRefreshMade}. */
    private long lastForcedRefreshNanos = 0;
    /** When the last forced refresh got its token (System.nanoTime). */
    private long refreshedNanos = 0;
    private boolean forcedRefreshMade = false;
    /** The access token the last forced refresh got, until a request with it is answered: a 401 to it is the verdict. */
    private volatile String forcedToken = null;

    /**
     * The client of the current sign-in (the last one {@link #watch}ed). A request of an earlier client (a task still
     * running on the client of a sign-in since replaced, whose refusal that client remembers) says nothing about the
     * current sign-in, and is not reported.
     */
    private volatile ApiClient current = null;

    /** Tests: how long after a forced refresh a 401 to the refreshed token counts. */
    void setConfirmAfterMillis(long millis) {
        this.confirmAfterNanos = java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(millis);
    }

    /** What to do when the sign-in is lost (the desktop: prompt to sign in again). Called at most once per sign-in. */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    /** A new sign-in: a later loss is reported again. */
    public void signedIn() {
        synchronized (forcedRefreshLock) {
            forcedRefreshMade = false;
            forcedToken = null;
        }
        reported.set(false);
    }

    /** True once the loss was reported, until the next sign-in. */
    public boolean isLost() {
        return reported.get();
    }

    /**
     * Watches this client's requests and answers. {@code signedIn} says whether the client carries a sign-in (its
     * request interceptor adds the token): only then does a failing request interceptor mean a failed token refresh.
     * A signed-in {@link AuthApiClient}'s 401 forces one refresh of its token before the sign-in is declared lost.
     */
    public void watch(ApiClient client, boolean signedIn) {
        Refresher r = null;
        if (signedIn && client instanceof AuthApiClient auth) {
            r = () -> {
                auth.refreshAccessToken();
                return auth.getAccessToken();
            };
        }
        watch(client, signedIn, r);
    }

    /** As {@link #watch(ApiClient, boolean)}, with the forced refresh given (tests; null: a 401 is a lost sign-in). */
    public void watch(ApiClient client, boolean signedIn, Refresher refresher) {
        this.refresher = signedIn ? refresher : null;
        this.current = client;
        Consumer<HttpRequest.Builder> requests = client.getRequestInterceptor();
        if (signedIn && requests != null) {
            client.setRequestInterceptor(builder -> {
                try {
                    requests.accept(builder);
                } catch (RuntimeException e) {
                    if (isRefusal(e) && client == current) {
                        lost("the sign-in could not be renewed (" + e.getMessage() + ")");
                    }
                    throw e;
                }
            });
        }
        Consumer<HttpResponse<InputStream>> responses = client.getResponseInterceptor();
        client.setResponseInterceptor(response -> {
            if (client != current) {
                // a client of an earlier sign-in: nothing it is answered says anything about the current one
            } else if (isLostSignIn(response)) {
                unauthorized(response.request());
            } else if (forcedToken != null && response != null && response.request() != null
                    && bearer(forcedToken).equals(authorization(response.request()))) {
                // the refreshed token was accepted: the 401 was not a lost sign-in
                synchronized (forcedRefreshLock) {
                    forcedToken = null;
                }
            }
            if (responses != null) {
                responses.accept(response);
            }
        });
    }

    /**
     * A 401 to a signed-in /api/v2 request: lost if the request carried the token a forced refresh got; otherwise one
     * forced refresh (unless one was made within {@link #FORCED_REFRESH_INTERVAL_MILLIS}: the same burst), and lost
     * only if it is refused. A refresh that fails on the way (transient) is not a lost sign-in.
     */
    private void unauthorized(HttpRequest request) {
        String path = request.uri().getPath();
        Refresher r = refresher;
        if (r == null) {
            lost("/api/v2 answered 401 to a signed-in request (" + path + ")");
            return;
        }
        synchronized (forcedRefreshLock) {
            String sent = authorization(request);
            long now = System.nanoTime();
            if (forcedToken != null && bearer(forcedToken).equals(sent)) {
                if (now - refreshedNanos < confirmAfterNanos) {
                    lg.info("/api/v2 answered 401 (" + path + ") to the refreshed token right after the forced refresh:"
                            + " not yet a verdict");
                    return;
                }
                forcedToken = null;
                lost("/api/v2 answered 401 to a signed-in request (" + path + ") after a forced token refresh");
                return;
            }
            if (forcedRefreshMade && now - lastForcedRefreshNanos < java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(FORCED_REFRESH_INTERVAL_MILLIS)) {
                lg.info("/api/v2 answered 401 (" + path + ") within " + FORCED_REFRESH_INTERVAL_MILLIS
                        + " ms of a forced token refresh: no further refresh");
                return;
            }
            forcedRefreshMade = true;
            lastForcedRefreshNanos = now;
            try {
                forcedToken = r.refresh();
                refreshedNanos = System.nanoTime();
                lg.warn("/api/v2 answered 401 to a signed-in request (" + path + "); the token was refreshed, and the "
                        + "next request with it decides whether the sign-in is lost");
            } catch (Exception e) {
                forcedToken = null;
                if (isRefusal(e)) {
                    lost("/api/v2 answered 401 (" + path + ") and the sign-in could not be renewed (" + e.getMessage() + ")");
                } else {
                    lg.warn("/api/v2 answered 401 (" + path + "); the forced token refresh failed on the way ("
                            + e.getMessage() + "), not a lost sign-in");
                }
            }
        }
    }

    private static String authorization(HttpRequest request) {
        return request.headers().firstValue("Authorization").orElse("");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    /** A refused token refresh, not a transport failure on the way to the token endpoint. */
    static boolean isRefusal(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof TokenRefreshRefusedException) {
                return true;
            }
        }
        return false;
    }

    /** A 401 to a /api/v2 request that carried a sign-in. */
    static boolean isLostSignIn(HttpResponse<?> response) {
        if (response == null || response.statusCode() != 401 || response.request() == null) {
            return false;
        }
        HttpRequest request = response.request();
        return request.uri() != null && request.uri().getPath() != null && request.uri().getPath().contains("/api/v2/")
                && request.headers().firstValue("Authorization").isPresent();
    }

    /** Reports the loss to the listener, once per sign-in. */
    public void lost(String why) {
        if (!reported.compareAndSet(false, true)) {
            return;
        }
        lg.warn("sign-in lost: " + why + "; the user is asked to sign in again");
        Runnable l = listener;
        if (l != null) {
            try {
                l.run();
            } catch (RuntimeException e) {
                lg.error("sign-in lost: the listener failed", e);
            }
        }
    }
}
