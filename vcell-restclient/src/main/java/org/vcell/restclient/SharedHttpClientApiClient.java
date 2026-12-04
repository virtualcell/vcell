package org.vcell.restclient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * An {@link ApiClient} whose {@link HttpClient} is built once and then shared by every call made through it.
 *
 * <p>The generated {@link ApiClient#getHttpClient()} builds a new {@code HttpClient} on each call, and every generated
 * API class, and every call of the desktop's {@code /api/v2} seams, asks for one. A new {@code HttpClient} has an empty
 * connection pool, so each request opened its own TCP connection and TLS session: about 60 ms per request from a
 * workstation to the dev site, against 30 ms for the request itself (docs/api-v2-field-values-mesh-design.md §7.4,
 * measured 2026-12-03), and one selector thread per client until it is collected. Sharing one keeps the connections
 * alive between calls. The retry behaviour of {@link CustomApiClientCode#createHttpClientBuilder} (issue #2051) is for
 * exactly such reused connections.
 *
 * <p>Changing the builder ({@link #setHttpClientBuilder}, {@link #setConnectTimeout}) builds a new one on next use.
 */
public class SharedHttpClientApiClient extends ApiClient {

    private HttpClient httpClient;

    @Override
    public synchronized HttpClient getHttpClient() {
        if (httpClient == null) {
            httpClient = super.getHttpClient();
        }
        return httpClient;
    }

    @Override
    public synchronized ApiClient setHttpClientBuilder(HttpClient.Builder builder) {
        httpClient = null;
        return super.setHttpClientBuilder(builder);
    }

    @Override
    public synchronized ApiClient setConnectTimeout(Duration connectTimeout) {
        httpClient = null;
        return super.setConnectTimeout(connectTimeout);
    }
}
