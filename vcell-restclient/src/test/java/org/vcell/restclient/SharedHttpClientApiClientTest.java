package org.vcell.restclient;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.net.URI;
import java.time.Duration;

import com.nimbusds.oauth2.sdk.token.BearerAccessToken;
import com.nimbusds.oauth2.sdk.token.RefreshToken;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.auth.AuthApiClient;

/** {@link SharedHttpClientApiClient}: one {@code HttpClient} per client, rebuilt only when its builder changes. */
@Tag("Fast")
public class SharedHttpClientApiClientTest {

    @Test
    public void oneHttpClientUntilTheBuilderChanges() {
        SharedHttpClientApiClient c = new SharedHttpClientApiClient();
        c.setHttpClientBuilder(CustomApiClientCode.createHttpClientBuilder(false));
        assertSame(c.getHttpClient(), c.getHttpClient());
        // built through VCell's builder: the one HttpClient is the 429 retrying one (D-20, RetryAfterHttpClient)
        assertInstanceOf(RetryAfterHttpClient.class, c.getHttpClient());
        var first = c.getHttpClient();
        c.setConnectTimeout(Duration.ofSeconds(5));
        assertNotSame(first, c.getHttpClient(), "a new connect timeout is a new client");
        var second = c.getHttpClient();
        c.setHttpClientBuilder(CustomApiClientCode.createHttpClientBuilder(false));
        assertNotSame(second, c.getHttpClient(), "a new builder is a new client");
        // negative control: the generated client builds one per call
        ApiClient generated = new ApiClient();
        assertNotSame(generated.getHttpClient(), generated.getHttpClient());
    }

    @Test
    public void theSignedInClientSharesItsHttpClient() throws Exception {
        AuthApiClient signedIn = new AuthApiClient(new URI("http://localhost:1/api"), new URI("http://localhost:1/token"),
                new BearerAccessToken("t", 3600, null), new RefreshToken("r"), false);
        assertInstanceOf(SharedHttpClientApiClient.class, signedIn);
        assertSame(signedIn.getHttpClient(), signedIn.getHttpClient());
        assertInstanceOf(RetryAfterHttpClient.class, signedIn.getHttpClient());
    }
}
