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
import java.util.function.Consumer;

/**
 * An HTTP client that stores all login information, in addition to renewing access tokens automatically when they expire.
 */
public class AuthApiClient extends ApiClient {
    private final URI oidcProviderTokenEndpoint;
    private RefreshToken refreshToken;
    private AccessToken accessToken;
    private long accessTokenExpirationTimeMS;
    private final RenewingRequestInterceptor renewingRequestInterceptor = new RenewingRequestInterceptor();
    private final CustomObjectMapper customObjectMapper = new CustomObjectMapper();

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
            try {
                refreshAccessToken();
            } catch (IOException | ParseException e) {
                throw new RuntimeException("failed to refresh accessToken: " + e.getMessage(), e);
            }
        }
        return accessToken;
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
     * Exchanges the refresh token for a new access token. A refusal (an error response from the token endpoint, or no
     * refresh token) is a {@link TokenRefreshRefusedException}; a transport failure is the IOException.
     */
    public synchronized void refreshAccessToken() throws IOException, ParseException {
        if (refreshToken == null) {
            throw new TokenRefreshRefusedException("No refresh token available");
        }

        // Create the token request
        TokenRequest request = new TokenRequest(
                oidcProviderTokenEndpoint,
                new ClientID(InteractiveLogin.authClientID),
                new RefreshTokenGrant(refreshToken)
        );

        HTTPResponse httpResponse = request.toHTTPRequest().send();
        TokenResponse response = OIDCTokenResponseParser.parse(httpResponse);

        if (response instanceof TokenErrorResponse errorResponse) {
            // refused: the refresh token is expired, revoked or reused; asking again will not help
            throw new TokenRefreshRefusedException("the sign-in could not be renewed: " + errorResponse.getErrorObject());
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
