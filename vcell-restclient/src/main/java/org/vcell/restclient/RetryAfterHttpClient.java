package org.vcell.restclient;

import java.io.IOException;
import java.io.InputStream;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * An {@link HttpClient} that honours {@code 429 Too Many Requests} once, and a transient {@code 503 Service Unavailable}
 * up to twice (docs/api-v2-anonymous-access-design.md §4.3, plan D-20):
 * <ul>
 *   <li>a request answered {@code 429} is sent again once, after the {@code Retry-After} the server gave (default
 *       1 s), if that is at most {@link #MAX_WAIT}; a second {@code 429}, or a longer wait, is returned to the caller,
 *       which tells the user that the server is busy;</li>
 *   <li>a request answered {@code 503} <b>with</b> a {@code Retry-After} of at most {@link #MAX_WAIT} (the server's
 *       anonymous capacity or data share was full, and stayed full through the server's own short wait, amended
 *       2026-12-04) is sent again after it, up to {@value #MAX_ATTEMPTS_503} attempts in all, each wait varied by
 *       &plusmn;{@code 20%} so that a classroom told the same {@code Retry-After} does not return at once, and the waits
 *       together at most {@link #MAX_TOTAL_WAIT}. A {@code 503} without {@code Retry-After} (a fault, not a full
 *       capacity) is returned at once; so is the last one, which the caller reports as "the server is busy".</li>
 * </ul>
 * Both mean the request was not processed, so sending it again is safe for every method, but only a request that can be
 * sent again is: one with no body, or a body held in memory ({@code ofString}, {@code ofByteArray}). A streamed body
 * ({@code ofInputStream} over a pipe, as the multipart uploads of field data and solver input are) is consumed by the
 * first send, so its answer is returned as it is. The wait is never made on the Swing event thread: there the answer
 * is returned at once. Only {@link #send} retries; the asynchronous sends pass through.
 */
public final class RetryAfterHttpClient extends HttpClient {

    /** The longest {@code Retry-After} waited for: a desktop call that would wait longer fails at once. */
    public static final Duration MAX_WAIT = Duration.ofSeconds(10);
    static final Duration DEFAULT_WAIT = Duration.ofSeconds(1);
    /** Attempts in all for a {@code 429}: the first and one retry. */
    static final int MAX_ATTEMPTS_429 = 2;
    /** Attempts in all for a {@code 503} with {@code Retry-After}: the first and two retries. */
    static final int MAX_ATTEMPTS_503 = 3;
    /** The most a {@code 503}'s retries wait in all. */
    public static final Duration MAX_TOTAL_WAIT = Duration.ofSeconds(20);
    /** Each {@code 503} wait is its {@code Retry-After} times a factor drawn from 1 &plusmn; this. */
    static final double JITTER = 0.2;

    /*
     * The client's numbers are Java system properties read on every send, with the constants above as defaults
     * (docs/api-v2-anonymous-limits-design.md section 4.5, amended 2026-12-04). They live in the installed desktop, so
     * vcell-fluxcd cannot tune them; an install can, with -D in its vmoptions. A value that does not parse, or is out
     * of range, is the default.
     */
    /** The longest {@code Retry-After} waited for, in seconds ({@link #MAX_WAIT}). */
    public static final String MAX_WAIT_PROPERTY = "vcell.api.retry.max-wait-seconds";
    /** Attempts in all for a {@code 503} with {@code Retry-After} ({@link #MAX_ATTEMPTS_503}); 1 retries none. */
    public static final String ATTEMPTS_503_PROPERTY = "vcell.api.retry.503-attempts";
    /** The most a {@code 503}'s retries wait in all, in seconds ({@link #MAX_TOTAL_WAIT}). */
    public static final String MAX_TOTAL_WAIT_PROPERTY = "vcell.api.retry.max-total-wait-seconds";
    /** The {@code 503} jitter, a fraction from 0 to 0.5 ({@link #JITTER}). */
    public static final String JITTER_PROPERTY = "vcell.api.retry.jitter";

    static Duration maxWait() {
        return Duration.ofSeconds(longProperty(MAX_WAIT_PROPERTY, MAX_WAIT.toSeconds(), 0, 60));
    }

    static int attempts503() {
        return (int) longProperty(ATTEMPTS_503_PROPERTY, MAX_ATTEMPTS_503, 1, 10);
    }

    static Duration maxTotalWait() {
        return Duration.ofSeconds(longProperty(MAX_TOTAL_WAIT_PROPERTY, MAX_TOTAL_WAIT.toSeconds(), 0, 120));
    }

    static double jitter() {
        String v = System.getProperty(JITTER_PROPERTY);
        if (v != null) {
            try {
                double d = Double.parseDouble(v.trim());
                if (d >= 0 && d <= 0.5) {
                    return d;
                }
            } catch (NumberFormatException ignored) {
                // the default
            }
        }
        return JITTER;
    }

    private static long longProperty(String name, long dflt, long min, long max) {
        String v = System.getProperty(name);
        if (v != null) {
            try {
                long n = Long.parseLong(v.trim());
                if (n >= min && n <= max) {
                    return n;
                }
            } catch (NumberFormatException ignored) {
                // the default
            }
        }
        return dflt;
    }

    private final HttpClient delegate;

    public RetryAfterHttpClient(HttpClient delegate) {
        this.delegate = delegate;
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler)
            throws IOException, InterruptedException {
        HttpResponse<T> response = delegate.send(request, responseBodyHandler);
        int attempts = 1;
        long waitedMillis = 0;
        while (true) {
            int status = response.statusCode();
            int allowed = status == 429 ? MAX_ATTEMPTS_429 : status == 503 ? attempts503() : 1;
            if (attempts >= allowed) {
                return response;
            }
            // a 503 is retried only when the server says it is transient: with a Retry-After
            Duration asked = status == 503 ? retryAfterHeader(response) : retryAfter(response);
            if (asked == null || asked.compareTo(maxWait()) > 0 || !replayable(request) || java.awt.EventQueue.isDispatchThread()) {
                return response;
            }
            long wait = status == 503 ? jittered(asked.toMillis()) : asked.toMillis();
            if (status == 503 && waitedMillis + wait > maxTotalWait().toMillis()) {
                return response;
            }
            if (response.body() instanceof InputStream in) {
                in.close();   // the answer is not read: free its connection
            }
            Thread.sleep(wait);
            waitedMillis += wait;
            attempts++;
            response = delegate.send(request, responseBodyHandler);
        }
    }

    /** {@code millis} ± {@link #JITTER}, so a classroom told the same {@code Retry-After} does not come back at once. */
    static long jittered(long millis) {
        double j = jitter();
        double factor = 1 - j + 2 * j * jitterSource.getAsDouble();
        return Math.max(0, Math.round(millis * factor));
    }

    /** Where {@link #jittered} draws from, in [0, 1); tests replace it. */
    static volatile java.util.function.DoubleSupplier jitterSource = () -> java.util.concurrent.ThreadLocalRandom.current().nextDouble();

    /**
     * Whether a {@code 503} with these headers is one {@link RetryAfterHttpClient} retries: it carries a
     * {@code Retry-After} in seconds of at most {@link #MAX_WAIT}. Such a {@code 503} that reaches a caller has outlasted
     * the retries, and is reported as "the server is busy", like a {@code 429} (docs/api-v2-anonymous-access-design.md
     * §4.3).
     */
    public static boolean isRetriedServiceUnavailable(int status, java.net.http.HttpHeaders headers) {
        if (status != 503 || headers == null) {
            return false;
        }
        Duration asked = retryAfterHeader(headers.firstValue("Retry-After"));
        return asked != null && asked.compareTo(maxWait()) <= 0;
    }

    /**
     * Whether {@code request} can be sent again as it was: no body (GET, HEAD, an empty body), or one the JDK holds in
     * memory ({@code BodyPublishers.ofString}, {@code ofByteArray}), which publishes it again.
     */
    static boolean replayable(HttpRequest request) {
        Optional<HttpRequest.BodyPublisher> body = request.bodyPublisher();
        if (body.isEmpty() || body.get().contentLength() == 0) {
            return true;
        }
        String publisher = body.get().getClass().getName();
        return publisher.equals("jdk.internal.net.http.RequestPublishers$ByteArrayPublisher")
                || publisher.equals("jdk.internal.net.http.RequestPublishers$StringPublisher");
    }

    /** The wait the server asked for: {@code Retry-After} in seconds, the default without one; null if unreadable. */
    static Duration retryAfter(HttpResponse<?> response) {
        Optional<String> header = response.headers().firstValue("Retry-After");
        if (header.isEmpty()) {
            return DEFAULT_WAIT;
        }
        return retryAfterHeader(header);
    }

    /** {@code Retry-After} in seconds; null without one, or if unreadable. */
    static Duration retryAfterHeader(HttpResponse<?> response) {
        return retryAfterHeader(response.headers().firstValue("Retry-After"));
    }

    private static Duration retryAfterHeader(Optional<String> header) {
        if (header.isEmpty()) {
            return null;
        }
        try {
            long seconds = Long.parseLong(header.get().trim());
            return seconds < 0 ? null : Duration.ofSeconds(seconds);
        } catch (NumberFormatException e) {
            return null;   // an HTTP date: not waited for
        }
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
        return delegate.sendAsync(request, responseBodyHandler);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler,
                                                            HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
        return delegate.sendAsync(request, responseBodyHandler, pushPromiseHandler);
    }

    @Override public Optional<CookieHandler> cookieHandler() { return delegate.cookieHandler(); }
    @Override public Optional<Duration> connectTimeout() { return delegate.connectTimeout(); }
    @Override public Redirect followRedirects() { return delegate.followRedirects(); }
    @Override public Optional<ProxySelector> proxy() { return delegate.proxy(); }
    @Override public SSLContext sslContext() { return delegate.sslContext(); }
    @Override public SSLParameters sslParameters() { return delegate.sslParameters(); }
    @Override public Optional<Authenticator> authenticator() { return delegate.authenticator(); }
    @Override public Version version() { return delegate.version(); }
    @Override public Optional<Executor> executor() { return delegate.executor(); }

    /** A builder whose clients are {@link RetryAfterHttpClient}s around what {@code delegate} builds. */
    public static HttpClient.Builder builder(HttpClient.Builder delegate) {
        return new HttpClient.Builder() {
            @Override public HttpClient.Builder cookieHandler(CookieHandler cookieHandler) { delegate.cookieHandler(cookieHandler); return this; }
            @Override public HttpClient.Builder connectTimeout(Duration duration) { delegate.connectTimeout(duration); return this; }
            @Override public HttpClient.Builder sslContext(SSLContext sslContext) { delegate.sslContext(sslContext); return this; }
            @Override public HttpClient.Builder sslParameters(SSLParameters sslParameters) { delegate.sslParameters(sslParameters); return this; }
            @Override public HttpClient.Builder executor(Executor executor) { delegate.executor(executor); return this; }
            @Override public HttpClient.Builder followRedirects(Redirect policy) { delegate.followRedirects(policy); return this; }
            @Override public HttpClient.Builder version(Version version) { delegate.version(version); return this; }
            @Override public HttpClient.Builder priority(int priority) { delegate.priority(priority); return this; }
            @Override public HttpClient.Builder proxy(ProxySelector proxySelector) { delegate.proxy(proxySelector); return this; }
            @Override public HttpClient.Builder authenticator(Authenticator authenticator) { delegate.authenticator(authenticator); return this; }
            @Override public HttpClient build() { return new RetryAfterHttpClient(delegate.build()); }
        };
    }
}
