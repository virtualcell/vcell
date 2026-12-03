package org.vcell.restq.openapi;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.openapi.OASFactory;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.OpenAPI;
import org.eclipse.microprofile.openapi.models.security.SecurityScheme;
import org.jboss.jandex.IndexView;
import org.jboss.logging.Logger;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Replaces the auto-generated {@code openIdConnect} security scheme with an OAuth2 <b>authorization-code</b> flow, the
 * one flow VCell clients sign in with (the webapp and Swagger UI, both with PKCE).
 * <p>
 * Quarkus 3.5.2 can only generate an {@code openIdConnect} scheme (whose discovery document makes Swagger UI offer
 * every grant type the identity provider supports: client credentials, password, implicit, device code, ...) or an
 * OAuth2 <i>implicit</i> flow. Neither is what we want, so this filter rewrites the scheme, keeping its name
 * ({@code quarkus.smallrye-openapi.security-scheme-name}) so every operation's security requirement stays valid.
 * <p>
 * It runs at both stages. At build time it writes the scheme into the stored spec ({@code tools/openapi.yaml}, the
 * input to the generated clients). At run time it runs again because Quarkus's own auto-security filter re-applies the
 * {@code openIdConnect} scheme to the served document ({@code /q/openapi}, which Swagger UI reads), and so that the
 * served document carries the URLs and audience of the running deployment.
 * <p>
 * Configuration:
 * <ul>
 *     <li>{@value #AUTHORIZATION_URL} and {@value #TOKEN_URL}: the flow's endpoints, derived from
 *     {@code quarkus.oidc.auth-server-url} in {@code application.properties}.</li>
 *     <li>{@value #AUDIENCE} (env {@code VCELL_SWAGGER_UI_AUDIENCE}), optional, read at run time: the Auth0 API
 *     audience, normally the site URL. It is added to the authorization URL as {@code ?audience=...}, which Swagger UI
 *     keeps when it appends its own parameters; Auth0 issues a JWT access token only when an audience is requested.
 *     {@code quarkus.swagger-ui.oauth-additional-query-string-params} cannot do this: every {@code quarkus.swagger-ui.*}
 *     setting is fixed when the image is built, and one image serves every site.</li>
 * </ul>
 */
@OpenApiFilter(OpenApiFilter.RunStage.BOTH)
public class OAuth2AuthorizationCodeSecurityFilter implements OASFilter {

    private static final Logger LOG = Logger.getLogger(OAuth2AuthorizationCodeSecurityFilter.class);

    static final String SCHEME_NAME = "quarkus.smallrye-openapi.security-scheme-name";
    static final String AUTHORIZATION_URL = "vcell.openapi.oauth2.authorization-url";
    static final String TOKEN_URL = "vcell.openapi.oauth2.token-url";
    static final String AUDIENCE = "vcell.swagger-ui.audience";

    public OAuth2AuthorizationCodeSecurityFilter() {
    }

    public OAuth2AuthorizationCodeSecurityFilter(IndexView view) {
    }

    @Override
    public void filterOpenAPI(OpenAPI openAPI) {
        Config config = ConfigProvider.getConfig();
        replaceScheme(openAPI, value(config, SCHEME_NAME), value(config, AUTHORIZATION_URL), value(config, TOKEN_URL),
                value(config, AUDIENCE));
    }

    /**
     * Replaces the scheme named {@code schemeName} with the authorization-code flow. Leaves the document as it is when
     * a value is missing or the scheme does not exist.
     */
    static void replaceScheme(OpenAPI openAPI, Optional<String> schemeName, Optional<String> authorizationUrl,
                              Optional<String> tokenUrl, Optional<String> audience) {
        if (schemeName.isEmpty() || !isAbsolute(authorizationUrl) || !isAbsolute(tokenUrl)
                || openAPI.getComponents() == null || openAPI.getComponents().getSecuritySchemes() == null
                || !openAPI.getComponents().getSecuritySchemes().containsKey(schemeName.get())) {
            // e.g. at build time in the test profile, where the OIDC server URL only exists once Dev Services run.
            LOG.debugf("security scheme left as generated: scheme %s, authorization URL %s, token URL %s",
                    schemeName, authorizationUrl, tokenUrl);
            return;
        }
        SecurityScheme generated = openAPI.getComponents().getSecuritySchemes().get(schemeName.get());

        String authorize = authorizationUrl.get();
        if (audience.isPresent()) {
            authorize += (authorize.contains("?") ? "&" : "?")
                    + "audience=" + URLEncoder.encode(audience.get(), StandardCharsets.UTF_8);
        }

        SecurityScheme scheme = OASFactory.createSecurityScheme()
                .type(SecurityScheme.Type.OAUTH2)
                .description(generated.getDescription())
                .flows(OASFactory.createOAuthFlows()
                        .authorizationCode(OASFactory.createOAuthFlow()
                                .authorizationUrl(authorize)
                                .tokenUrl(tokenUrl.get())
                                .scopes(scopes())));
        scheme.setExtensions(generated.getExtensions());
        openAPI.getComponents().addSecurityScheme(schemeName.get(), scheme);
    }

    /** The scopes a VCell client asks for, in a fixed order: an OpenID Connect sign-in with profile and email. */
    static Map<String, String> scopes() {
        Map<String, String> scopes = new LinkedHashMap<>();
        scopes.put("openid", "Sign in with OpenID Connect");
        scopes.put("profile", "The user's name and profile");
        scopes.put("email", "The user's email address");
        return scopes;
    }

    private static boolean isAbsolute(Optional<String> url) {
        return url.isPresent() && (url.get().startsWith("https://") || url.get().startsWith("http://"));
    }

    /** A config value, empty when it is missing, blank, or an expression that cannot be expanded yet. */
    private static Optional<String> value(Config config, String name) {
        try {
            return config.getOptionalValue(name, String.class).map(String::trim).filter(v -> !v.isEmpty());
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
