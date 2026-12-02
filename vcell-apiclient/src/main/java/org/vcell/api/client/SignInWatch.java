package org.vcell.api.client;

import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.auth.TokenRefreshRefusedException;

/**
 * Notices that a signed-in desktop session has lost its sign-in on {@code /api/v2}, and says so once.
 *
 * <p>Since the decision of 2026-12-02 (plan D-25) the desktop never retries a failed v2 call over RPC, so a session
 * whose token can no longer be refreshed would otherwise stay "connected" (the v0 heartbeat runs on another token)
 * while every v2 feature fails. Two signs mean the sign-in is lost:
 * <ul>
 *   <li>a {@code 401} answer to a {@code /api/v2/} request that carried a sign-in ({@code Authorization}); a guest's
 *       requests carry none, and a {@code 401} to them is not a lost sign-in;</li>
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

    private final AtomicBoolean reported = new AtomicBoolean(false);
    private volatile Runnable listener = null;

    /** What to do when the sign-in is lost (the desktop: prompt to sign in again). Called at most once per sign-in. */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    /** A new sign-in: a later loss is reported again. */
    public void signedIn() {
        reported.set(false);
    }

    /** True once the loss was reported, until the next sign-in. */
    public boolean isLost() {
        return reported.get();
    }

    /**
     * Watches this client's requests and answers. {@code signedIn} says whether the client carries a sign-in (its
     * request interceptor adds the token): only then does a failing request interceptor mean a failed token refresh.
     */
    public void watch(ApiClient client, boolean signedIn) {
        Consumer<HttpRequest.Builder> requests = client.getRequestInterceptor();
        if (signedIn && requests != null) {
            client.setRequestInterceptor(builder -> {
                try {
                    requests.accept(builder);
                } catch (RuntimeException e) {
                    if (isRefusal(e)) {
                        lost("the sign-in could not be renewed (" + e.getMessage() + ")");
                    }
                    throw e;
                }
            });
        }
        Consumer<HttpResponse<InputStream>> responses = client.getResponseInterceptor();
        client.setResponseInterceptor(response -> {
            if (isLostSignIn(response)) {
                lost("/api/v2 answered 401 to a signed-in request (" + response.request().uri().getPath() + ")");
            }
            if (responses != null) {
                responses.accept(response);
            }
        });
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
