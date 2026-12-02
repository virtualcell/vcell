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
 * An {@link HttpClient} that honours {@code 429 Too Many Requests} once (docs/api-v2-anonymous-access-design.md §4.3,
 * plan D-20): a request answered {@code 429} is sent again once, after the {@code Retry-After} the server gave
 * (default 1 s), if that is at most {@link #MAX_WAIT}; a second {@code 429}, or a longer wait, is returned to the
 * caller, which tells the user that the server is busy. A {@code 429} means the request was not processed, so sending
 * it again is safe for every method, but only a request that can be sent again is: one with no body, or a body held in
 * memory ({@code ofString}, {@code ofByteArray}). A streamed body ({@code ofInputStream} over a pipe, as the multipart
 * uploads of field data and solver input are) is consumed by the first send, so its {@code 429} is returned as it is.
 * The wait is never made on the Swing event thread: there the {@code 429} is returned at once. Only {@link #send}
 * retries; the asynchronous sends pass through.
 */
public final class RetryAfterHttpClient extends HttpClient {

    /** The longest {@code Retry-After} waited for: a desktop call that would wait longer fails at once. */
    public static final Duration MAX_WAIT = Duration.ofSeconds(10);
    static final Duration DEFAULT_WAIT = Duration.ofSeconds(1);

    private final HttpClient delegate;

    public RetryAfterHttpClient(HttpClient delegate) {
        this.delegate = delegate;
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler)
            throws IOException, InterruptedException {
        HttpResponse<T> response = delegate.send(request, responseBodyHandler);
        if (response.statusCode() != 429) {
            return response;
        }
        Duration wait = retryAfter(response);
        if (wait == null || wait.compareTo(MAX_WAIT) > 0 || !replayable(request) || java.awt.EventQueue.isDispatchThread()) {
            return response;
        }
        if (response.body() instanceof InputStream in) {
            in.close();   // the first answer is not read: free its connection
        }
        Thread.sleep(wait.toMillis());
        return delegate.send(request, responseBodyHandler);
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
