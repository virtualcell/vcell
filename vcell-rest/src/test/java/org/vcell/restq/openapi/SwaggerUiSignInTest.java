package org.vcell.restq.openapi;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * What the running server gives Swagger UI: the served spec ({@code /q/openapi}, rebuilt at start-up, when Quarkus's
 * own filter puts the openIdConnect scheme back) has only the authorization-code flow, at this deployment's OIDC
 * server, and the Swagger UI page signs in with PKCE, a client id and the three scopes, and no client secret.
 */
@QuarkusTest
public class SwaggerUiSignInTest {

    @ConfigProperty(name = "quarkus.oidc.auth-server-url")
    String authServerUrl;

    @ConfigProperty(name = "quarkus.swagger-ui.oauth-client-id")
    String clientId;

    /** Unset in the test profile; VCELL_SWAGGER_UI_AUDIENCE in the environment sets it, as on a deployed site. */
    @ConfigProperty(name = OAuth2AuthorizationCodeSecurityFilter.AUDIENCE)
    Optional<String> audience;

    @Test
    public void theServedSpecHasOnlyTheAuthorizationCodeFlowAtThisServer() {
        JsonPath spec = given().queryParam("format", "json").when().get("/q/openapi")
                .then().statusCode(200).extract().jsonPath();
        Map<String, Object> openId = spec.getMap("components.securitySchemes.openId");
        assertEquals("oauth2", openId.get("type"));
        assertNull(openId.get("openIdConnectUrl"));
        assertEquals(Set.of("authorizationCode"), spec.getMap("components.securitySchemes.openId.flows").keySet());
        assertEquals(authServerUrl + "/protocol/openid-connect/auth"
                        + audience.map(a -> "?audience=" + URLEncoder.encode(a, StandardCharsets.UTF_8)).orElse(""),
                spec.getString("components.securitySchemes.openId.flows.authorizationCode.authorizationUrl"));
        assertEquals(authServerUrl + "/protocol/openid-connect/token",
                spec.getString("components.securitySchemes.openId.flows.authorizationCode.tokenUrl"));
        assertEquals(Set.of("openid", "profile", "email"),
                spec.getMap("components.securitySchemes.openId.flows.authorizationCode.scopes").keySet());
    }

    @Test
    public void swaggerUiSignsInWithPkceAndNoSecret() {
        String page = given().when().get("/q/swagger-ui/index.html").then().statusCode(200).extract().asString();
        org.hamcrest.MatcherAssert.assertThat(page, containsString("usePkceWithAuthorizationCodeGrant: true"));
        org.hamcrest.MatcherAssert.assertThat(page, containsString("clientId: '" + clientId + "'"));
        org.hamcrest.MatcherAssert.assertThat(page, containsString("scopes: 'openid profile email'"));
        org.hamcrest.MatcherAssert.assertThat(page, org.hamcrest.CoreMatchers.not(containsString("clientSecret")));
    }
}
