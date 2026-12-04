package org.vcell.restclient.auth;

import org.vcell.restclient.CustomObjectMapper;
import com.nimbusds.oauth2.sdk.*;
import com.nimbusds.oauth2.sdk.http.HTTPResponse;
import com.nimbusds.oauth2.sdk.id.ClientID;
import com.nimbusds.oauth2.sdk.token.AccessToken;
import com.nimbusds.oauth2.sdk.token.RefreshToken;
import com.nimbusds.openid.connect.sdk.OIDCTokenResponseParser;
import org.vcell.restclient.*;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.Set;
import java.util.function.Consumer;

import com.nimbusds.oauth2.sdk.http.HTTPRequest;

/**
 * An HTTP client that stores all login information, in addition to renewing access tokens automatically when they expire.
 */
public class AuthApiClient extends SharedHttpClientApiClient {
    private final URI oidcProviderTokenEndpoint;
    private RefreshToken refreshToken;
    private AccessToken accessToken;
    private long accessTokenExpirationTimeMS;
    private final RenewingRequestInterceptor renewingRequestInterceptor = new RenewingRequestInterceptor();
    private final CustomObjectMapper customObjectMapper = new CustomObjectMapper();

    /**
     * The OAuth error codes that refuse a refresh for good (RFC 6749 §5.2), when the token endpoint answers them with a
     * {@code 4xx} other than {@code 429}: the user has to sign in again. Auth0 answers an expired, revoked or reused
     * refresh token with {@code 403 invalid_grant}. Any other answer (a {@code 5xx}, a {@code 429} rate limit, a
     * proxy's HTML error page, a {@code 4xx} without one of these codes) is transient.
     */
    static final Set<String> REFUSAL_CODES = Set.of("invalid_grant", "invalid_client", "unauthorized_client",
            "unsupported_grant_type", "invalid_request", "invalid_scope", "access_denied");

    /** Connect and read timeouts of the token request: a hung token endpoint must not hold every request. */
    static final int TOKEN_CONNECT_TIMEOUT_MILLIS = 10_000;
    static final int TOKEN_READ_TIMEOUT_MILLIS = 15_000;
    private int tokenConnectTimeoutMillis = TOKEN_CONNECT_TIMEOUT_MILLIS;
    private int tokenReadTimeoutMillis = TOKEN_READ_TIMEOUT_MILLIS;

    /**
     * After a refresh that failed on the way (transient), the requests that waited behind it, and any for this long,
     * fail with that failure instead of each trying the refresh again in turn.
     */
    static final long FAILED_REFRESH_WINDOW_MILLIS = 5_000;
    private Exception lastFailedRefresh = null;
    private long lastFailedRefreshNanos = 0;

    /**
     * The refusal of the refresh token, once the token endpoint refused it (or there was none): asking again will not
     * help, so every later request, and every later {@link #refreshAccessToken}, fails with it without contacting the
     * token endpoint. A new sign-in replaces this client, and with it the tokens and the refusal.
     */
    private TokenRefreshRefusedException refusal = null;

    private class RenewingRequestInterceptor implements Consumer<HttpRequest.Builder> {
        @Override
        public void accept(HttpRequest.Builder request) {
            request.header("Authorization", "Bearer " + freshAccessToken().getValue());
        }
    }

    /**
     * The access token, refreshed first if it expires within a minute. Single-flight: concurrent requests (the status
     * poll, the event poll, a dialog) wait for one refresh instead of each sending the refresh token, which the
     * provider's refresh-token reuse detection could take for a stolen token. A refusal is a
     * {@link TokenRefreshRefusedException} (sign in again); a transport failure is a RuntimeException caused by the
     * IOException (that request fails; the next one tries again).
     */
    private synchronized AccessToken freshAccessToken() {
        final long one_minute_ms = 60 * 1000;
        if (System.currentTimeMillis() > accessTokenExpirationTimeMS - one_minute_ms) {
            if (refusal != null) {
                // refused for good: the token endpoint is not asked again with the same refresh token
                throw refusal;
            }
            if (lastFailedRefresh != null
                    && System.nanoTime() - lastFailedRefreshNanos < java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(FAILED_REFRESH_WINDOW_MILLIS)) {
                // the refresh just failed on the way: fail with it, do not ask the token endpoint again at once
                throw new RuntimeException("failed to refresh accessToken: " + lastFailedRefresh.getMessage(), lastFailedRefresh);
            }
            try {
                refreshAccessToken();
                lastFailedRefresh = null;
            } catch (IOException | ParseException e) {
                lastFailedRefresh = e;
                lastFailedRefreshNanos = System.nanoTime();
                throw new RuntimeException("failed to refresh accessToken: " + e.getMessage(), e);
            }
        }
        return accessToken;
    }

    /** Tests: the token request's connect and read timeouts. */
    synchronized void setTokenTimeoutsMillis(int connect, int read) {
        this.tokenConnectTimeoutMillis = connect;
        this.tokenReadTimeoutMillis = read;
    }

    public AuthApiClient(URI apiBaseUrl, URI oidcProviderTokenEndpoint, AccessToken accessToken, RefreshToken refreshToken, boolean ignoreSSLCertProblems) {
        // always, not only for insecure certs: the builder also carries the HTTP/1.1 retry
        // workaround for issue #2051
        setHttpClientBuilder(CustomApiClientCode.createHttpClientBuilder(ignoreSSLCertProblems));
        this.oidcProviderTokenEndpoint = oidcProviderTokenEndpoint;
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.accessTokenExpirationTimeMS = System.currentTimeMillis() + accessToken.getLifetime() * 1000;

        this.setRequestInterceptor(renewingRequestInterceptor);
        this.setHost(apiBaseUrl.getHost());
        this.setPort(apiBaseUrl.getPort());
        this.setBasePath(apiBaseUrl.getPath());
        this.setObjectMapper(customObjectMapper);
    }

    /**
     * Exchanges the refresh token for a new access token. A refusal (a {@code 4xx} other than {@code 429} with one of
     * {@link #REFUSAL_CODES}, or no refresh token) is a {@link TokenRefreshRefusedException}, remembered: later calls
     * throw it again without a network call. Anything else that fails (no answer, a timeout, a {@code 5xx}, a
     * {@code 429}, an error page) is an IOException: transient.
     */
    public synchronized void refreshAccessToken() throws IOException, ParseException {
        if (refusal != null) {
            throw refusal;
        }
        if (refreshToken == null) {
            throw refusal = new TokenRefreshRefusedException("No refresh token available");
        }

        // Create the token request
        TokenRequest request = new TokenRequest(
                oidcProviderTokenEndpoint,
                new ClientID(InteractiveLogin.authClientID),
                new RefreshTokenGrant(refreshToken)
        );

        HTTPRequest httpRequest = request.toHTTPRequest();
        httpRequest.setConnectTimeout(tokenConnectTimeoutMillis);
        httpRequest.setReadTimeout(tokenReadTimeoutMillis);
        HTTPResponse httpResponse = httpRequest.send();
        TokenResponse response = OIDCTokenResponseParser.parse(httpResponse);

        if (response instanceof TokenErrorResponse errorResponse) {
            // the parser turns every non-200 answer into an error response: only an OAuth refusal is for good
            int status = httpResponse.getStatusCode();
            String code = errorResponse.getErrorObject() == null ? null : errorResponse.getErrorObject().getCode();
            if (status >= 400 && status < 500 && status != 429 && code != null && REFUSAL_CODES.contains(code)) {
                // refused: the refresh token is expired, revoked or reused; asking again will not help
                throw refusal = new TokenRefreshRefusedException("the sign-in could not be renewed: " + errorResponse.getErrorObject());
            }
            throw new IOException("the token endpoint answered HTTP " + status + (code == null ? "" : " (" + code + ")")
                    + "; the refresh is tried again with the next request");
        } else {
            AccessTokenResponse successResponse = (AccessTokenResponse) response;
            this.accessToken = successResponse.getTokens().getAccessToken();
            this.accessTokenExpirationTimeMS = System.currentTimeMillis() + this.accessToken.getLifetime() * 1000;
            if (successResponse.getTokens().getRefreshToken() != null) {
                // rotated; without rotation the provider sends none, and the one held stays valid
                this.refreshToken = successResponse.getTokens().getRefreshToken();
            }
        }
    }

    public String getAccessToken(){
        return accessToken.getValue();
    }

    public String getRefreshToken(){
        return refreshToken.getValue();
    }

}
