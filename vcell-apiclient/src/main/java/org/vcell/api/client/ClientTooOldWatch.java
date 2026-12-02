package org.vcell.api.client;

import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restclient.ApiClient;

/**
 * Notices that the server refused this desktop as too old in the middle of a session: a {@code 426} answer to an
 * {@code /api/v2/} request ({@code client-too-old}; migration plan D-16, decision C), which the server sends once the
 * site's minimum client version has been raised above this desktop's. The listener (the desktop: disconnect, and ask
 * the user to update) is told at most once until {@link #rearm()}, so a burst of refused calls (the status poll, the
 * event poll, an open dialog) prompts the user once. The request that got the {@code 426} fails as it would anyway.
 *
 * <p>Built like {@link SignInWatch}: it wraps the client's response interceptor, and only the client watched last is
 * heard.
 */
public final class ClientTooOldWatch {

    private static final Logger lg = LogManager.getLogger(ClientTooOldWatch.class);

    /** The status the server answers a desktop below its minimum client version with. */
    public static final int UPGRADE_REQUIRED = 426;

    private final AtomicBoolean reported = new AtomicBoolean(false);
    private volatile Runnable listener = null;
    private volatile ApiClient current = null;

    /** What to do when the server refuses this desktop as too old. Called at most once until {@link #rearm()}. */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    /** A new connection: a later refusal is reported again. */
    public void rearm() {
        reported.set(false);
    }

    /** True once a refusal was reported, until {@link #rearm()}. */
    public boolean isReported() {
        return reported.get();
    }

    /** Watches this client's answers (the client of the current session, signed in or not). */
    public void watch(ApiClient client) {
        this.current = client;
        Consumer<HttpResponse<InputStream>> responses = client.getResponseInterceptor();
        client.setResponseInterceptor(response -> {
            if (client == current && isClientTooOld(response)) {
                report("/api/v2 answered 426 to " + response.request().uri().getPath());
            }
            if (responses != null) {
                responses.accept(response);
            }
        });
    }

    /** A {@code 426} answer to an {@code /api/v2/} request. */
    static boolean isClientTooOld(HttpResponse<?> response) {
        return response != null && response.statusCode() == UPGRADE_REQUIRED && response.request() != null
                && response.request().uri() != null && response.request().uri().getPath() != null
                && response.request().uri().getPath().contains("/api/v2/");
    }

    /** Reports the refusal to the listener, once until {@link #rearm()}. */
    public void report(String why) {
        if (!reported.compareAndSet(false, true)) {
            return;
        }
        lg.warn("this VCell version was refused by the server as too old: " + why + "; the user is asked to update");
        Runnable l = listener;
        if (l != null) {
            try {
                l.run();
            } catch (RuntimeException e) {
                lg.error("client too old: the listener failed", e);
            }
        }
    }
}
