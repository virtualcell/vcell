# Swagger UI sign-in

The deployed API's Swagger UI (`https://<site>/q/swagger-ui/`) signs in the way the webapp does:
Auth0 tenant `dev-dzhx7i2db3x3kkvq.us.auth0.com`, the webapp's public SPA client
`vlqdkd4MYoJz8nmcJD37MMA7UTEtLeTc`, authorization code with PKCE, no client secret, scopes
`openid profile email`, and the site URL as the Auth0 audience. All sites share the one tenant and client.

## How it fits together

- **The spec advertises one flow.** Quarkus 3.5.2 can only generate an `openIdConnect` scheme (whose
  discovery document makes the Authorize dialog list every grant Auth0 supports) or an OAuth2 implicit
  flow. `OAuth2AuthorizationCodeSecurityFilter` (vcell-rest, `org.vcell.restq.openapi`) replaces it with
  an OAuth2 `authorizationCode` flow under the same name, `openId`. Its URLs come from
  `vcell.openapi.oauth2.authorization-url` / `token-url` in `application.properties`, derived from
  `quarkus.oidc.auth-server-url` (Auth0's `/authorize` and `/oauth/token`; Keycloak's endpoints in `%test`).
- **The filter runs at build time and at start-up.** Build time writes `tools/openapi.yaml`, the input to
  the generated clients. Start-up rewrites the served `/q/openapi`, which Swagger UI reads: Quarkus's own
  filter puts the `openIdConnect` scheme back there otherwise.
- **The audience is per site, at run time.** `VCELL_SWAGGER_UI_AUDIENCE` (property
  `vcell.swagger-ui.audience`) is added to the served spec's authorization URL as `?audience=<site URL>`;
  Swagger UI keeps that query when it appends its own parameters. Without an audience Auth0 issues an
  opaque token, which the API rejects. Set it in vcell-fluxcd `kustomize/config/<site>/rest.env`. `%dev`
  (localhost) uses `https://vcell-dev.cam.uchc.edu`.
- **Every `quarkus.swagger-ui.*` setting is fixed at build time.** The Swagger UI page is generated into
  the image, so the client id, PKCE and scopes are set once in `application.properties`, and an env var
  such as `QUARKUS_SWAGGER_UI_OAUTH_CLIENT_ID` on a pod only logs "Build time property cannot be changed
  at runtime". That is why the audience does not use `quarkus.swagger-ui.oauth-additional-query-string-params`.

## The one manual Auth0 step

In the Auth0 dashboard, Applications → the SPA client `vlqdkd4MYoJz8nmcJD37MMA7UTEtLeTc` → Settings:

- **Allowed Callback URLs**: add Swagger UI's redirect page for each site
  - `https://vcell-dev.cam.uchc.edu/q/swagger-ui/oauth2-redirect.html`
  - `https://vcell-stage.cam.uchc.edu/q/swagger-ui/oauth2-redirect.html`
  - `https://vcell.cam.uchc.edu/q/swagger-ui/oauth2-redirect.html`
  - optionally, for a local `quarkus:dev`: `http://localhost:9000/q/swagger-ui/oauth2-redirect.html`
- **Allowed Web Origins** (and **Allowed Origins (CORS)**): check each site origin is listed
  (`https://vcell-dev.cam.uchc.edu`, ...). The webapp already needs them. Swagger UI's token request, the
  PKCE code exchange, is a cross-origin `POST` to Auth0 from the site origin.

Each audience (site URL) must also exist as an Auth0 API; the webapp already uses them.
