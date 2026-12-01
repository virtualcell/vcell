package org.vcell.restq.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.eclipse.microprofile.openapi.OASFactory;
import org.eclipse.microprofile.openapi.models.security.OAuthFlow;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The spec advertises one way to sign in, the OAuth2 authorization-code flow, so Swagger UI's Authorize dialog offers
 * exactly that (with PKCE) instead of every grant type in Auth0's discovery document. Checks the committed spec, which
 * the generated clients are built from (CI checks it matches the code), and the filter that writes it.
 */
@Tag("Fast")
public class OAuth2AuthorizationCodeSecurityFilterTest {

    static final Path SPEC = Path.of("../tools/openapi.yaml");
    static final String AUTH0 = "https://dev-dzhx7i2db3x3kkvq.us.auth0.com";

    @Test
    public void theCommittedSpecHasOnlyTheAuthorizationCodeFlow() {
        OpenAPI spec = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString());
        Map<String, SecurityScheme> schemes = spec.getComponents().getSecuritySchemes();
        assertEquals(List.of("openId"), List.copyOf(schemes.keySet()));

        SecurityScheme openId = schemes.get("openId");
        assertEquals(SecurityScheme.Type.OAUTH2, openId.getType());
        assertNull(openId.getOpenIdConnectUrl());
        OAuthFlows flows = openId.getFlows();
        assertNull(flows.getImplicit(), "implicit flow");
        assertNull(flows.getPassword(), "password flow");
        assertNull(flows.getClientCredentials(), "client-credentials flow");
        assertNotNull(flows.getAuthorizationCode(), "authorization-code flow");
        assertEquals(AUTH0 + "/authorize", flows.getAuthorizationCode().getAuthorizationUrl(),
                "the build-time spec carries no site's audience");
        assertEquals(AUTH0 + "/oauth/token", flows.getAuthorizationCode().getTokenUrl());
        assertEquals(List.of("openid", "profile", "email"), List.copyOf(flows.getAuthorizationCode().getScopes().keySet()));
    }

    /** Every operation's requirement names a scheme that exists (the scheme kept its name). */
    @Test
    public void everySecurityRequirementNamesTheScheme() {
        OpenAPI spec = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString());
        int secured = 0;
        for (PathItem item : spec.getPaths().values()) {
            for (Operation operation : item.readOperations()) {
                if (operation.getSecurity() == null) continue;
                for (SecurityRequirement requirement : operation.getSecurity()) {
                    for (String name : requirement.keySet()) {
                        assertEquals("openId", name);
                        secured++;
                    }
                }
            }
        }
        assertTrue(secured > 0, "no operation is secured: the check is vacuous");
    }

    @Test
    public void theFilterReplacesTheSchemeAndAddsTheSiteAudience() {
        org.eclipse.microprofile.openapi.models.OpenAPI openAPI = withOpenIdConnectScheme();

        OAuth2AuthorizationCodeSecurityFilter.replaceScheme(openAPI, Optional.of("openId"),
                Optional.of(AUTH0 + "/authorize"), Optional.of(AUTH0 + "/oauth/token"),
                Optional.of("https://vcell-dev.cam.uchc.edu"));

        org.eclipse.microprofile.openapi.models.security.SecurityScheme scheme =
                openAPI.getComponents().getSecuritySchemes().get("openId");
        assertEquals(org.eclipse.microprofile.openapi.models.security.SecurityScheme.Type.OAUTH2, scheme.getType());
        assertNull(scheme.getOpenIdConnectUrl());
        assertEquals("Authentication", scheme.getDescription());
        assertNull(scheme.getFlows().getImplicit());
        OAuthFlow code = scheme.getFlows().getAuthorizationCode();
        assertEquals(AUTH0 + "/authorize?audience=https%3A%2F%2Fvcell-dev.cam.uchc.edu", code.getAuthorizationUrl());
        assertEquals(AUTH0 + "/oauth/token", code.getTokenUrl());
        assertEquals(List.of("openid", "profile", "email"), List.copyOf(code.getScopes().keySet()));
    }

    @Test
    public void withoutAnAudienceTheAuthorizationUrlIsPlain() {
        org.eclipse.microprofile.openapi.models.OpenAPI openAPI = withOpenIdConnectScheme();
        OAuth2AuthorizationCodeSecurityFilter.replaceScheme(openAPI, Optional.of("openId"),
                Optional.of(AUTH0 + "/authorize"), Optional.of(AUTH0 + "/oauth/token"), Optional.empty());
        assertEquals(AUTH0 + "/authorize",
                openAPI.getComponents().getSecuritySchemes().get("openId").getFlows().getAuthorizationCode().getAuthorizationUrl());
    }

    /** At build time in the test profile the OIDC URL is not known yet ("" + "/authorize"): leave the scheme alone. */
    @Test
    public void aRelativeUrlLeavesTheGeneratedScheme() {
        org.eclipse.microprofile.openapi.models.OpenAPI openAPI = withOpenIdConnectScheme();
        org.eclipse.microprofile.openapi.models.security.SecurityScheme before =
                openAPI.getComponents().getSecuritySchemes().get("openId");
        OAuth2AuthorizationCodeSecurityFilter.replaceScheme(openAPI, Optional.of("openId"),
                Optional.of("/authorize"), Optional.of("/oauth/token"), Optional.empty());
        assertSame(before, openAPI.getComponents().getSecuritySchemes().get("openId"));
    }

    private static org.eclipse.microprofile.openapi.models.OpenAPI withOpenIdConnectScheme() {
        return OASFactory.createOpenAPI().components(OASFactory.createComponents()
                .addSecurityScheme("openId", OASFactory.createSecurityScheme()
                        .type(org.eclipse.microprofile.openapi.models.security.SecurityScheme.Type.OPENIDCONNECT)
                        .description("Authentication")
                        .openIdConnectUrl(AUTH0 + "/.well-known/openid-configuration")));
    }
}
