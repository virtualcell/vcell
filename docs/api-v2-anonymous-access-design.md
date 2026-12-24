# API v2: retire the guest account and token; true anonymous access (design)

**Status: decided 2026-12-02 (all defaults).** The lead architect accepted every recommended default of §8 on
2026-12-02 (PR #2387): AA-1 to AA-12 are decided as their defaults, AA-2 in its revised form (the welcome window is not
sticky, and a session that is not signed in shows a persistent "Not signed in — Sign in" control). **AA-13 is superseded
by plan D-25** (the desktop has no RPC fallback and no capability check, for any session). Building it was on hold until
review round 9, which closed 2026-12-03. Steps 3–6 (§7) are prerequisites of the master-line prod release (decision E,
2026-12-03; §5.3). This document changes no code.

**Goal (lead architect, 2026-12-02).** The desktop sometimes runs without a login. Today it does so by signing in as
the shared guest user `vcellguest` with a server-issued legacy token. That goes away. A desktop that is not signed in
sends **no token**, uses only endpoints that admit anonymous callers, and never calls endpoints that need a login.

**Related records.** D-18 in the plan (`docs/api-v0-to-v1-migration-plan.md` §3.0: "partly: anonymous access for public
data, `vcellguest` retired in v2; the legacy token is open"), style guide §10.3 ("The shared `vcellguest` account is
retired in `/api/v2`"), issue #2220 (the anonymous connection mode, shelved), DM-15 and DM-22
(`docs/api-v2-dataset-metadata-design.md` §2.5), HV-11 (`docs/api-v2-hosted-viewer-design.md`), and the anonymous
`302` (§2.6, §6.3, AA-9): no longer an open question in the manifest; dev now answers `401`, resolved by switching dev's
OIDC application type to `service` (vcell-fluxcd #74), and the other sites follow (AA-9).

Line numbers are against `origin/master` at `f2fcfec951` (2026-12-02).

---

## 1. Summary

- **The guest already sends no token to `/api/v1` and `/api/v2`.** A guest login builds the generated REST client
  without credentials (`Auth0ConnectionUtils.java:50-51` → `VCellApiClient.createDefaultQuarkusClient`,
  `VCellApiClient.java:222-233`). The guest token is used **only on `/api/v0`**: the RPC endpoint and the `/events`
  poll (`VCellApiClient.java:205`, `:401`). So retiring the guest is, in substance, **retiring the desktop's use of
  `/api/v0` when nobody is signed in.**
- What a guest does over RPC today has to move to anonymous REST reads, or stop being offered without sign-in. Model
  browsing and opening already are anonymous REST reads (v1). Simulation status has anonymous v2 reads. Result viewing
  has one anonymous v2 read so far (dataset info), with mesh, field values and particles in progress or planned. Non-spatial
  results (`getODEData`) and NFSim species arrive with Phase 3's last group (Bulk results), post-processing
  (`doDataOperation`) with "Time series and derived data", and the VTU families stay on RPC.
- **On production, anonymous result reads stay off until D-20's rate limits exist** (DM-22). A desktop without the guest
  path on production therefore cannot show public simulation results without sign-in until then. §8 AA-3 asks how to
  handle that gap.
- The server keeps the guest token endpoint and its guest allowlist for as long as released desktops use them (plan
  §6); the desktop's own allowlist goes with the Phase 6 desktop change. They retire with the rest of the v0 legacy-token machinery in Phase 8 (#1979), with deprecation signals and
  telemetry in Phase 7. **The `vcellguest` database row and everything it owns are kept** (database-design-patterns
  "Shared database" rule 6: retiring code never drops data).
- **Since #2388 (merged 2026-12-02)** the guest account is read-only on `/api/v0` (one central check,
  `GuestReadOnlyFilter`), `guestBearerToken` hands out one shared, reused token instead of a new row per call, and
  guest `/events` carry broadcasts only. The inventory below is against that code.
- **Plan D-25 (2026-12-02)** removes every RPC fallback and every capability check from the desktop. A session that
  is not signed in therefore uses v2 for every feature that has a v2 endpoint and, like every session, never falls
  back to RPC; a feature with no v2 endpoint is not offered without sign-in, since RPC needs a token.

---

## 2. Inventory: where the guest account and token exist

### 2.1 Identity and database

| What | Where | Used by |
|---|---|---|
| Name and key constants | `vcell-core/.../util/document/User.java:40-41` (`VCELL_GUEST_NAME = "vcellguest"`, `VCELL_GUEST` with key `140220477`) | the token endpoint (§2.2), the desktop (§2.5), v0 (§2.3) |
| `User.isGuest(name)`, `User.createGuestErrorMessage(op)` | `User.java:68-73` | every desktop gate (§2.5); v0's RPC refusal and telemetry (§2.3) |
| The user row | a real `vc_userinfo` row on the shared database (#2220: added in 2018); the test database mirrors it, `vcell-rest/src/main/resources/scripts/init.sql:117` | the token endpoint names it; tests |
| Rows it owns | its legacy tokens in `vc_apiaccesstoken` (one per guest session before #2388; since then one shared 7-day token, renewed when it has 3 days or less left, so about one new row every 4 days per site, §2.2), its preferences (read by every guest through `getPreferences`) and any documents saved under it. **A read-only count of what it owns is step 0 of §7** | — |

### 2.2 Token issuance (vcell-rest, `/api/v1`)

| What | Where | Notes |
|---|---|---|
| `POST /api/v1/users/guestBearerToken` (`getGuestLegacyApiToken`) | `vcell-rest/.../restq/handlers/UsersResource.java:264-276` | No security annotation; answers an anonymous caller with the shared guest token (`GuestTokenService.guestToken()`), and `null` for a signed-in caller. In `tools/openapi.yaml` (`/api/v1/users/guestBearerToken`) with no `security` |
| Token creation | `GuestTokenService` (`vcell-rest/.../services/GuestTokenService.java:24-52`, #2388): one shared token, reused until 3 days before it expires (`RENEW_WITHIN`, `:52`), then a new one; lookups are limited per process (429 over the limit). New tokens live 7 days (`LIFETIME`, `:51`) and go through `UserRestService.generateApiAccessToken` with that expiry (`UserRestService.java:256-264`; the 30-day lifetime at `:299-304` is the signed-in token's, and the guest token's before #2388), and `UserDbDriver.generateApiAccessToken`, one `vc_apiaccesstoken` row each (table `ApiAccessTokenTable.java:30`). Matches `database-design-patterns.md` ("The guest account shares one token") | about one row per site every 4 days, not one per session |
| The signed-in counterpart | `POST /api/v1/users/bearerToken`, `UsersResource.java:248-262`, `@RolesAllowed("user")` | not part of this design; it retires with v0 (D-18's "legacy token is open") |
| Generated clients | Java `vcell-restclient/.../api/UsersResourceApi.java:186-197`; Python `python-restclient/vcell_client/api/users_resource_api.py:314-543`; TypeScript `webapp-ng/src/app/core/modules/openapi/api/users-resource.service.ts:181-217`; pyvcell's own copy (`../pyvcell/pyvcell/_internal/api/vcell_client/api/users_resource_api.py`) | **only the desktop calls it** (§2.4): webapp-ng, python-restclient, pyvcell and vcell-ai have no caller outside the generated code |
| Spectral baseline | `baseline.txt` beside `tools/spectral/vcell-api.spectral.yaml`, lines 76, 136, 313, 391, 474 | legacy violations of this route |
| Generated client docs and READMEs | `vcell-restclient/README.md:263-264`, `vcell-restclient/docs/UsersResourceApi.md:9-10, 174-263`, `vcell-restclient/api/openapi.yaml:2209-2211`; `python-restclient/README.md:167`, `python-restclient/docs/UsersResourceApi.md:8, 91-124`; pyvcell's `pyvcell/_internal/api/vcell_client_README.md` and `vcell_client/docs/UsersResourceApi.md` | regenerated with the clients |

vcell-rest does not accept legacy tokens at all: its only authentication is OIDC (`application.properties:102-108`),
and `CustomSecurityIdentityAugmentor.java:31-33` passes anonymous identities through unchanged. So the guest token is
honoured only by vcell-api (`/api/v0`).

### 2.3 `/api/v0` (vcell-api, Restlet)

| What | Where | Notes |
|---|---|---|
| Server guest allowlist for RPC | `vcell-api/.../rest/rpc/RpcRestlet.java:45-68` (`vcellguestAllowed`) | 13 names, including `getVCInfoContainer`, which the client list has retired; #2388 keeps it on the server for older desktops |
| The check | `RpcRestlet.refusal`, `RpcRestlet.java:131-136`, applied at `:197` to every RPC method on the `Method` header, before the body is read | |
| Read-only guest on every other v0 route | `GuestReadOnlyFilter` (`vcell-api/.../rest/auth/GuestReadOnlyFilter.java`, #2388): a guest request other than `GET`/`HEAD`/`OPTIONS` is refused on every route except `/rpc`; `/n5data/{simid}/export` refuses the guest outright (`VCellApiApplication.java:333-334`) | |
| Authentication | `RpcRestlet.java:161` with `AuthenticationPolicy.prohibitInvalidCredentials`; no token is `401` (`VCellApiApplication.java:406-455`) | so an anonymous caller cannot use RPC at all |
| `/events` | `EventsRestlet` reads the caller with `prohibitInvalidCredentials` (`vcell-api/.../rest/events/EventsRestlet.java:34`) | guests get broadcasts only since #2388 (`RestEventService`) |
| Telemetry role | `RpcCallTelemetry.java:37,49,80` (`user.roles` = `guest` or `user`); `V0RequestLogLine.java:38,54,90,128`; `V0RequestLogFilter.java:117`; `PollLogAggregator.java:40,64,111` | the measure of guest use on v0 (§5.2) |
| Anonymous reads on v0 | `VCellApiApplication.DUMMY_USER` (`VCellApiApplication.java:156`), used by `RestDatabaseService` for anonymous model and publication pages (`RestDatabaseService.java:261,307,338,512,522,567,577`) | public pages; unrelated to the guest account |

**The server-side `RpcMethodAllowlist` is not a guest list.** `vcell-core/.../message/RpcMethodAllowlist.java:19-60` is
the per-queue dispatch allowlist for every caller (`VCRpcMessageHandler.java:21`); it has no guest entries and is not
changed by this design.

### 2.4 Desktop transport (vcell-apiclient)

| What | Where | Notes |
|---|---|---|
| Token choice at connect | `RemoteProxyVCellConnectionFactory.java:196-207`: the guest name selects `getGuestLegacyToken()` (`:198-199`), otherwise `getLegacyToken()` | the only caller of the guest endpoint |
| `VCellApiClient.getGuestLegacyToken()` | `vcell-apiclient/.../client/VCellApiClient.java:368-378`; stores the token for v0 requests (`:374-375`) | used at `:205` (`/events`) and `:401` (RPC) |
| Client guest allowlist | `RemoteProxyVCellConnectionFactory.java:50-70`; check at `:87-89` | 12 names |
| No-token REST client for a guest | `Auth0ConnectionUtils.java:40-55` (`auth0SignIn(isGuest)`: a guest gets `createDefaultQuarkusClient`, `:51`) | v1 and v2 calls of a guest already carry no `Authorization` header |
| Connect | `ClientServerManager.java:465` (the guest keeps its name; others resolve the Auth0-mapped user), `:467` | |
| Error reports | `ClientServerManager.java:391` hands the user name to `ErrorUtils`; reports go unauthenticated to `POST /api/v0/contactus` with that name (`vcell-core/.../resource/ErrorUtils.java:235-240, 262`) | a guest's reports say `vcellguest` |
| Export poll | `AsynchMessageManager.java:167-171`: skipped for a guest (v1 `/export/status` needs a login) | v2 events are skipped too, so guests stay on v0 `/events` (run-control design §4.1 "As built in step 8b", `api-v2-run-control-design.md:1184`) |

### 2.5 Desktop UI and gates (vcell-client)

| What | Where |
|---|---|
| Welcome window: "Try as Guest", "Sign Up" for a guest, "Go Back", "Logged in as a guest", Recent Models hidden | `WelcomePanel.java:86-101, 209-221, 249-255, 413-436` |
| Welcome window manager: `logIn(guest)`, sign-up from a guest session | `WelcomeWindowManager.java:117-125` |
| Account menu "Login as Guest" | `DocumentWindow.java:79, 231-233, 424-431, 1135, 1530`; enabled only while not connected (`:1816, 1843, 1880, 1905`); `login(asGuest)` `:1645-1672` |
| Login dialog: Skip / Guest / Login | `ClientLogin.java:19-23, 26-64, 102-114, 120-157` (`createClientServerInfo(..., User.VCELL_GUEST_NAME)` at `:149-151`) |
| Log in, log out, sign up from guest | `ClientRequestManager.java:678-688, 693-699, 701-806` (a guest skips the browser logout, `:706, 728`; sign-up closes every window, `:704`) |
| Save gates | `ClientRequestManager.java:515-518, 4308-4311, 4473-4476`; `NewName.java:47-48`; `canSaveToDatabase` `ClientRequestManager.java:4436-4442` |
| Server-run gates | `ClientRequestManager.java:4183-4186`; `SimulationListPanel.java:1297-1299` (calls `getLoggedInUser().getName()`, which fails for a session with no user) |
| Lists without a Personal tab or own folders | `DatabaseModelsPanel.java:27, 155, 187-199`; `ModelExplorerTree.java:135-173` |
| Reaction diagram refused for a guest | `BioModelLoader.java:76-83`; shown by `ModelExplorerDetailsPanel.java:605` (the code does not say why a guest can't load the model; to be checked, §7 step 3) |

Counts for the wider "no user" work (#2220 gave earlier counts; recounted 2026-12-02 in `vcell-client/src/main` and
`vcell-apiclient/src/main`): `getUser()` 96, `getUserLoginInfo()` 10, `getUser().getName()` 11,
`getClientServerInfo().getUsername()` 9, `getLoggedInUser()` 4.

### 2.6 v2 facades that treat `401` as "a guest"

| Facade | Where | Behaviour for a guest |
|---|---|---|
| Preferences | `LocalUserMetaDbServerMessaging.java:488-506` (v2 first), `:1039-1057` (`fallBackFromV2Preferences`: anything but 404/405/501 falls back per call) | v2 `401` → RPC `getPreferences` with the guest token (allowlisted): the shared guest preferences |
| Document families | `DocumentFamiliesV2Facade.java:73-76` (class comment), `:666-669` (`fallsBackPerCall`: ambiguous or `401`), `:641` (`401`/`403` → `PermissionException`) | reads #1, #9, #15, #16 answer public documents anonymously; #13 and #14 answer `401` and fall back to RPC, which refuses a guest (`api-v2-database-families-design.md:668-669`) |
| Run control and status | `SimulationControllerV2Facade.java:68-72, 536-545, 920-923` | status reads are `@PermitAll` on v2, so a guest reads public statuses; a `401` falls back to RPC `getSimulationStatus` (allowlisted) |
| Dataset metadata (designed; desktop step 7 not built) | `api-v2-dataset-metadata-design.md` §5.1 item 5 | a guest reads public datasets anonymously; where `vcell.api.data.anonymous` is off it gets `401` and falls back to RPC |

These are the facades as built on 2026-12-02. **Plan D-25 removes the fallbacks and the capability checks** for every
session; the desktop change that does it is a separate PR (#2390).

**Dev answers `401`; the other sites answer `302`.** On 2026-12-02 dev's vcell-rest was switched to
`QUARKUS_OIDC_APPLICATION_TYPE=service` (vcell-fluxcd #74, `kustomize/config/dev/rest.env:29`), so an anonymous request
to a login-only `/api/v2` endpoint on dev gets `401`. Stage, prod, island and remote still run `hybrid`
(`kustomize/config/{stage,prod,island,remote}/rest.env`), where the same request is redirected (`302`). Prod switches
with a release, with the lead architect's OK (`docs/RELEASING.md`, "Before the first prod release from the
master line"). The generated Java client does not follow redirects (no `followRedirects` in `vcell-restclient` or
`vcell-apiclient`), so on a hybrid site the facades see a `302` `ApiException`: preferences fall back (any
non-404/405/501 does), and the document-family reads report it as an error.

### 2.7 Tests and documentation

| What | Where |
|---|---|
| Guest token tests | `vcell-rest/src/test/.../apiclient/UsersApiTest.java:180` (`testOldAPITokenGenerationForGuest`), `:194` (`testUserMiddleWare`), `:216` (`testOldAPITokenGenerationForMultipleGuests`), `:243` (`testGuestTokenIssuanceWritesAtMostOneRow`); `GuestTokenServiceTest`; `GuestTokenReuseSqlTest` (vcell-server) |
| Read-only guest on v0 (#2388) | `GuestReadOnlyTest`, `GuestReadOnlyHttpTest`, `GuestCookieLogoutTest`, `RestEventServiceGuestTest`, `RpcGuestAllowlistTest` (vcell-api) |
| Anonymous publication read (named "guest") | `PublicationApiTest.java:73-87` (`guestUserAccess`, an unauthenticated client) |
| Generated client test stubs | `vcell-restclient/src/test/.../UsersResourceApiTest.java`, `python-restclient/test/test_users_resource_api.py:37-38` |
| Desktop | `DatabaseModelsPanelTest.java:115-120` (`leavesOutPersonalForAGuest`); `LocalUserMetaDbServerMessagingPreferencesTest.java:116` |
| v0 telemetry | `RpcCallTelemetryTest.java:47-53`; `V0RequestLogLineTest.java:46-48` |
| User documentation | `vcell-client/UserDocumentation/pages/Introduction/Login.md:10-11` (the Guest button), `Account.md:10-11` ("Login as Guest") |
| Design documents | style guide §7.1 (`user.roles` `guest` on v0), §10.3; inventory §2.1, §2.3, §3 column G, §7, §8 item 1, §9.3; plan D-18, Phase 0 items 1 and 3, §7.3; dataset metadata §1.1, §1.3, §5.1 item 5; field values §5 (FM-15); database families §4.1 "Guests"; run-control §4.1 |

---

## 3. What anonymous means, per surface

"Anonymous today" is whether an anonymous caller is admitted on that version now (`tools/openapi.yaml` security, and
the handler's code where the spec declares none). v1 document reads resolve the caller with
`UserRestService.getReaderFromIdentity`, which gives `Main.DUMMY_USER` for an anonymous caller (public records
only); v2 endpoints that admit anonymous callers are `@PermitAll` with `Callers.optionalLinkedUser` (style §10.7).

| Desktop feature a guest has today | Guest path today | v0 | v1 | v2 | Without sign-in, after this design |
|---|---|---|---|---|---|
| Lists of public models, geometries, images | v1 `GET /vcInfoContainer` (`LocalUserMetaDbServerMessaging.java:704-724`) | RPC `getVCInfoContainer` (retired in the client) | **yes** (`VCInfoContainerResource.java:41-44`, `DUMMY_USER`) | none | unchanged (v1). A v2 listing, when one exists, is `@PermitAll` |
| Summaries of one model | v1 `GET /bioModel/{id}/summary`, `/mathModel/summary/{id}` | — | yes | none | unchanged |
| Open a public BioModel, MathModel, geometry, image | v1 `vcml_download`, `GET /mathModel/{id}`, `/geometry/{id}`, `/image/{id}` (`LocalUserMetaDbServerMessaging.java:322-332` and siblings) | RPC `getBioModelXML`/`getMathModelXML` (allowlisted, unused by the current client) | yes | none | unchanged |
| Reaction diagram in the welcome window | refused for a guest (`BioModelLoader.java:76-83`) | — | yes (same v1 read) | — | offered: the gate goes (after the check in §7 step 3) |
| Publications | v1 `GET /publications`, `/publications/{id}` | public pages | yes | none | unchanged |
| Simulation status of a public model | v2 run-status reads where `simulations.runs` is listed, else RPC `getSimulationStatus` (allowlisted) | RPC, token needed | no (`@RolesAllowed`, inventory S3) | **yes**: `getSimulationRunStatus`, `list{BioModel,MathModel}SimulationRunStatuses`, `getSimulationRun` (optional sign-in) | v2 only (D-25) |
| Run locally | no server | — | — | — | unchanged (offline-capable) |
| Spatial results: variables, times, particles exist (D1, D2, D14) | RPC (allowlisted) | token needed | none | **yes**: `getDatasetInfo` (`@PermitAll`, gated by `vcell.api.data.anonymous`, `DatasetInfoResource.java:91-99, 168`) | v2 when the site serves anonymous data reads; otherwise "Sign in to view results" |
| Spatial results: mesh (D5), field values (D15) | RPC (allowlisted) | token needed | none | **in progress** (field values design steps 4–6, `data.mesh`, `data.field-values`; FM-15: as DM-22) | as above, per feature group |
| Particles (D13 `getParticleDataBlock`) | not allowlisted: a guest can't read them | token needed | none | **planned** (`data.particles`, field values design step 8; FM-15: guests gain D13) | v2 through `data.particles` where the site serves anonymous data reads |
| VTU results: Chombo, moving boundary, COMSOL (D21–D23) | not allowlisted | token needed | none | **deferred** (field values design: D21–D23 stay on RPC) | not offered without sign-in; a session that is not signed in loses them (RPC only) |
| Functions of a result (D3) | not allowlisted: a guest can't read them | — | none | yes, inside `getDatasetInfo` | gained with dataset info |
| Non-spatial results (D6 `getODEData`) | RPC (allowlisted); `ODEDataManager` also calls D3 (`ODEDataManager.java:122-123`), which is not allowlisted (not verified in a running client) | token needed | none | **none designed**; D6 belongs to **Bulk results**, Phase 3's last group (plan §4) | not offered without sign-in until Bulk results ships (AA-4) |
| NFSim species (D25) | RPC (allowlisted) | token needed | none | none; D25 stays RPC for now (dataset metadata §5.1) and belongs to Bulk results (plan §4) | not offered without sign-in until Bulk results ships (AA-4) |
| Post-processing (D18 `doDataOperation`) | RPC (allowlisted) | token needed | none | none; D18 belongs to "Time series and derived data" (plan §4) | not offered without sign-in until that group ships (AA-4) |
| Field viewer (3D), time series, kymographs | mostly refused (D16 and the VTU and FEniCSx reads are not allowlisted, inventory §9.3) | token needed | none | hosted viewer design (HV-11: anonymous by default) | follows the hosted viewer's anonymous reads |
| Preferences | v2 `401` → RPC `getPreferences`: shared guest preferences | token needed | none | login only | local preferences in the VCell home directory (AA-10) |
| Server announcements | v0 `/events` broadcasts (guest token) | token needed | — | **yes**: `GET /api/v2/announcement` (`AnnouncementResource.java:55`, `@PermitAll`) | v2 announcement, polled as the v2 event session does (`V2EventFeed.java:304`) |
| Connection heartbeat | the v0 `/events` poll: its failure count decides reconnects (`AsynchMessageManager`; run-control design §4.1, "Where events are read") | token needed | — | the announcement read | **the announcement poll is the heartbeat** of a session that is not signed in: its failures count toward reconnects as the v0 poll's do (§4.2). Every 60 s, not 3 s (_amended 2026-12-04_, D-20 §4.1.1) |
| Version check | v0 `/swversion` (no token) | anonymous | — | `GET /api/v2/capabilities` (`CapabilitiesResource.java:37`, `@PermitAll`, `serverVersion`) | `GET /api/v2/version` (`VersionResource`, `@PermitAll`; plan D-16, decision C; built #2402): the desktop reads it, anonymously, in place of `/api/v0/swversion` (kept on the server for older clients); under D-25 the desktop does not read capabilities |
| Error reports | v0 `POST /contactus` with the user name (no token; `ErrorUtils.java:262`) | anonymous | — | — | unchanged for now, with no user name. `/contactus` is a v0 route, so it needs a non-v0 destination before Phase 8 (§5.3); that move is not part of this design. _Decided 2026-12-10 (lead architect, contract-defaults sheet CD-118):_ `POST /api/v2/support/error-reports` (`@PermitAll`, the heavy anonymous weight, a 4 MB body), the same report and email; signed-in desktops' reports move with it (they used the same v0 route) |
| Save, Save As, run on the server, stop, jobs, exports, field data, permissions, references, testing framework | refused by the desktop gates (§2.5) and by RPC's allowlist | — | login | login | not offered without sign-in; each offers "Sign in to …" (§4.3) |
| Document access, curation status, document geometries reads | v2 (`@PermitAll`) | — | — | yes | unchanged; only owners reach these dialogs anyway |
| References dialogs (#13, #14) | v2 `401` → RPC, which refuses a guest | — | — | login | not offered without sign-in |

**Endpoints that admit anonymous callers today** (from `tools/openapi.yaml`, checked against the handlers):
v1 `GET` `/vcInfoContainer`, `/bioModel/{id}` (and `/summary`, `/summaries`, `/vcml_download`), `/mathModel/{id}` (and
summaries), `/geometry/{id}` (and summaries), `/image/{id}` (and summaries), `/publications`, `/publications/{id}`,
`/users/me`, `/helloworld`, `POST /solver/getFVSolverInput*`, `GET /users/processMagicLink`; v2 `GET` `/capabilities`,
`/announcement`, `/biomodels/{id}/access`, `/mathmodels/{id}/access`, `/geometries/{id}/access`, `/images/{id}/access`,
`…/curation-status`, `…/geometries`, `…/version-name` (BioModels and MathModels), `…/simulation-run-statuses`, `/simulations/{id}/run-status`,
`/simulations/{id}/runs/{runId}`, `/data/simulations/{id}/jobs/{job}/info`. The v1 `DELETE` routes and `POST /image`
declare no security in the spec but require a login in code (`getUserFromIdentity`, e.g. `BioModelResource.java:166`,
`VCImageResource.java:43, 117`). pyvcell reports that an anonymous `GET /api/v1/bioModel/summaries` fails and guards
its listing (`../pyvcell/pyvcell/vcml/session.py:279-285`). It did, with `500`, as did the anonymous geometry and image
reads: they passed a null user to the database layer. Fixed 2026-12-07: every v1 document read resolves an anonymous
caller with `UserRestService.getReaderFromIdentity` (public records only).

**What must change on the server for the anonymous desktop:**
1. Nothing for browsing, opening, publications, status and announcements: these already admit anonymous callers.
2. Phase 3's result reads, as designed, each admitting anonymous callers under DM-22 (dataset info built; mesh, field
   values and particles in progress or planned). **Non-spatial results (D6) and NFSim species (D25) belong to Bulk
   results**, Phase 3's last group; until it ships, they need sign-in (AA-4).
3. ~~`GET /api/v2/capabilities` says which reads answer anonymous callers on this site (§5.1, AA-8)~~. _Dropped
   2026-12-10 (lead architect, contract-defaults CD-102):_ AA-8 is not built. Every client learns a switched-off read
   from its `401` (§4.2), as the desktop already does under D-25.
4. The sites answer `401`, not `302`, to an anonymous request to a login-only `/api/v2` endpoint (AA-9: done on dev,
   vcell-fluxcd #74; prod approved 2026-12-10 for the cutover, vcell-fluxcd #75; stage, island and remote pending).

---

## 4. Desktop design

### 4.1 Session states

| State | Server | Identity | Token sent |
|---|---|---|---|
| Offline | not contacted | none | none |
| **Not signed in** (new; replaces guest) | contacted, anonymous | none: `getUser()` is `null` | **none, on every request** |
| Signed in | contacted | the Auth0-mapped VCell user | the Auth0 token on v1/v2, the legacy token on v0 (until Phase 6 stops v0) |

The session's identity is one value, `signedIn` = "a VCell user is mapped and this session holds its credentials". Every
login-only feature is gated on it, **not on a name**. `User.isGuest` and `User.VCELL_GUEST_NAME` disappear from
vcell-client and vcell-apiclient.

### 4.2 The no-token connection

- **No legacy token, no RPC, no `/api/v0/events`.** `RemoteProxyVCellConnectionFactory.createVCellConnection`
  (`:196-207`) gains a no-user path that requests no token. Its `RpcSender` refuses every call locally with a
  sign-in-required exception, so an RPC call that slips through never reaches the server. The client guest allowlist
  (`:50-70`, `:87-89`) is deleted with this Phase 6 desktop change; the server's (`RpcRestlet.java:45-68`) stays
  until Phase 8, for released desktops (§5.3).
- **What the session uses**, all through the existing no-token REST client (`createDefaultQuarkusClient`):
  - `UserMetaDbServer`: the v1 reads of §3;
  - `SimulationController`: v2 status reads only;
  - `DataSetController`: the v2 data reads the site lists as anonymous;
  - announcements: `GET /api/v2/announcement`;
  - the version check: `GET /api/v2/version` (anonymous, on a client of its own; plan D-16, decision C, built #2402),
    which replaced `/api/v0/swversion`.
- **Polling and the heartbeat.** `AsynchMessageManager` polls neither v0 `/events` nor exports for a session that is
  not signed in. It polls the announcement on its existing loop, and **that poll replaces the v0 poll as the
  connection's heartbeat**: its failures count toward the reconnect the v0 poll's failures trigger today. Nothing else
  is asked for: a session that is not signed in starts no jobs and no exports. **The heartbeat is every 60 s**, not
  the signed-in session's 3 s (_amended 2026-12-04 (lead architect)_: at 3 s a classroom of 30 signed-out desktops
  behind one NAT address made 36,000 requests an hour against the address's 3,000; [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md)
  §4.1.1, which also makes the announcement cost 0 tokens). After a failed heartbeat the next is 3 s away, so three
  failures still reconnect within seconds; the first poll after a (re)connect or a sign-in is 3 s away.
- **v2 or nothing** (plan D-25; AA-13 superseded). No desktop session falls back to RPC, signed in or not, and none
  checks capabilities per feature group: the desktop uses v2 for every feature that has a v2 endpoint (lockstep
  releases, plan §5.1). For a session that is not signed in, a feature with no v2 endpoint is not offered, since RPC
  needs a token.
- **Never a login-only call.** Every login-only action is gated in the desktop before any request. Tests assert it
  (§7 step 4). If a request still meets `401` (a read the site does not serve anonymously, such as data reads with `vcell.api.data.anonymous` off), or
  `302` (a site still on `hybrid`, §2.6), the desktop treats it as "sign-in required" for that feature for the rest of
  the session, without retrying.

### 4.3 Errors and prompts

| Answer | Not signed in | Signed in |
|---|---|---|
| `401 not-authenticated` (or `302` from a site still on `hybrid`) | "Sign in to …" with a **Sign in** button; the feature is marked sign-in-only for the session; never retried | the session is lost (D-25: no RPC fallback). As built in #2390, `SignInWatch` (in `VCellApiClient`) tells `ClientServerManager.signInLost` once per sign-in: the desktop stops polling, disconnects without automatic reconnects, and asks the user to sign in again. After review round 9's fixes it does so only once a forced token refresh has also failed |
| `403 account-not-linked` | — (no token is sent) | "Your login has no VCell account yet: claim or create one" (unchanged path, `ClientLogin.java:134-145`) |
| `403 forbidden` | — | "You don't have permission to …" (unchanged) |
| `404 not-found` | "Not found, or not public. If it was shared with you, sign in to open it." | "Not found, or not shared with you" |
| `429` with `Retry-After` (D-20) | wait, retry once, then "The server is busy; try again shortly" | same |
| `503` with `Retry-After` of at most 10 s (D-20: the server's anonymous capacity or data share stayed full through its own short wait; _amended 2026-12-04 (lead architect)_, limits design §4.1.2) | wait `Retry-After` ±20%, up to 3 attempts in all and 20 s of waits, then "The server is busy; try again shortly" (`RetryAfterHttpClient`; only a request that can be replayed, never on the Swing event thread) | same |
| `503` without `Retry-After`, or with a longer one | not retried; the problem's detail is shown | same |

The retry's numbers (3 attempts, 20 s of waits, ±20%, a `Retry-After` of at most 10 s) are Java system properties of
the desktop with those defaults (`vcell.api.retry.503-attempts`, `.max-total-wait-seconds`, `.jitter`,
`.max-wait-seconds`; limits design §4.5): adjustable per install, not from a site's vcell-fluxcd configuration.

### 4.4 Wording

| Today | Proposed |
|---|---|
| Welcome: "Log In / Sign Up", "Try as Guest", "Use Offline" | **"Sign in / Sign up"** (primary, default-focused) and "Continue without signing in" (secondary); AA-1 on "Use Offline", AA-2 on startup (§4.6) |
| "Logged in as a guest" | "Not signed in" (connected), "Offline" (not connected) |
| (none: the Account menu only) | a persistent status-bar button in every main window of a session not signed in: **"Not signed in — Sign in"** (§4.6) |
| Account menu "Login as Guest" | removed; "Sign in…" stays |
| `vcellguest not allowed to do 'saveDocument'. Register for free during login to use all VCell features.` (`User.java:68-70`) | "Sign in to save models to the VCell database." / "Sign in to run simulations on the VCell servers." / "Sign in to view these results." |
| "Signing up ends your guest session; any open models will close." (`ClientRequestManager.java:704`) | "Signing in keeps your open models." (AA-11) |
| "Reaction diagrams can't be loaded as a guest." (`BioModelLoader.java:82`) | removed (the diagram loads) |

### 4.5 Gates, from "guest" to "signed in"

Each site in §2.5 becomes `!signedIn` (save, Save As, run on the server, `canSaveToDatabase`, the Personal tab, the
Model Explorer's own folders, Recent Models). `SimulationListPanel.java:1297` reads the user's name and must read
`signedIn` instead, since a session with no user has no name. Signing in from a session that is not signed in keeps the
open windows (AA-11). Each window's document manager takes the new identity, and unsaved models stay open.

### 4.6 Startup and the sign-in control (AA-2)

Continuing without signing in is **never sticky**: it lasts for the session it was chosen in.

- **Every launch without a saved login shows the welcome window.** Its primary button, focused by default (Enter
  presses it), is **"Sign in / Sign up"**. "Continue without signing in" is the secondary choice beside it. Choosing it
  is not remembered: nothing is written to the desktop's properties, and the next launch shows the welcome window
  again. Today the login choice is kept as one flag, `showLoginPopUp` in `properties.json`
  (`Auth0ConnectionUtils.java:77-102`), cleared only by a signed-in connect (`ClientLogin.java:146`) and set again by
  logging out (`ClientRequestManager.java:731`); continuing without signing in leaves it as it is.
- **A saved login logs in as now** (`ClientLogin.loginIfStillLoggedIn`, `ClientLogin.java:91-100`), without the
  welcome window's choice.
- **A persistent sign-in control.** In every main window (the document windows and the welcome window's status row)
  of a session that is not signed in, the status bar shows a button **"Not signed in — Sign in"**. It is visible for as
  long as the session is not signed in, not hidden in a menu, and starts the same sign-in as the welcome window's
  primary button (keeping open models, AA-11). It is replaced by the signed-in user's name after sign-in. The Account
  menu's "Sign in…" stays as well.
- **Offline sessions** (the server unreachable, AA-1) show "Offline — Sign in", which retries the connection and then
  signs in.

**AA-2b, the alternative (not the default).** Remember "Continue without signing in" across launches, but only if
every later launch still shows a prominent "Sign in" button on the splash or welcome screen before the session
starts, with the same persistent status-bar control afterwards. A remembered choice would then skip only the question,
never the visible way to sign in. It is not the default because it hides the choice in a setting the user may forget
they made, and the lead architect asked that not signing in should not stick.

---

## 5. Server design

### 5.1 Capabilities say what is anonymous

Today a client learns whether anonymous data reads are on only from a `401` on its first read. This section serves
clients that read capabilities, such as the hosted viewer and pyvcell; **the desktop does not read capabilities under
plan D-25** and learns a switched-off read from its `401` (§4.2).

**Shape.** `GET /api/v2/capabilities` gains `anonymousReads`, a list of **served feature-group identifiers** (style
§6.3; no new identifiers). An identifier in the list means: **this group's read operations that admit anonymous
callers answer them on this site.** That subset is fixed per group by the spec. It is the group's operations whose
`security` makes sign-in optional (`[{openId: []}, {}]`, style §10.7), all of them `GET`s. A group's writes are never
in it, whatever the list says, because groups mix anonymous reads with login-only writes. On master today that
would be:

| Group | Its anonymous reads (spec: sign-in optional) | Listed when |
|---|---|---|
| `simulations.runs` | `getSimulationRunStatus`, `getSimulationRun`, `listBioModelSimulationRunStatuses`, `listMathModelSimulationRunStatuses` | always |
| `documents.access` | `get{BioModel,MathModel,Geometry,Image}Access` | always |
| `documents.curation` | `get{BioModel,MathModel}CurationStatus` | always |
| `documents.geometries` | `list{BioModel,MathModel}Geometries` | always |
| `documents.version-names` | `get{BioModel,MathModel}VersionName` | always |
| `data.dataset-info` | `getDatasetInfo` | `vcell.api.data.anonymous` is on |
| `data.mesh`, `data.field-values`, `data.particles` (planned, FM-17) | their reads | as `data.dataset-info` |

`users.preferences` and `documents.references` have no anonymous reads and are never listed. The list is additive
(D-15; clients ignore identifiers they do not know). A test checks the table against the spec, so a group whose
optional-sign-in operations change cannot drift from it (§7 step 1).

**Which deployment's switch it reports.** `vcell.api.data.anonymous` is read by the pods that serve the `data` area.
`GET /api/v2/capabilities` is a core path, and after D-22's area split (dataset metadata §8 step 2, "open point for
stage B") a core pod answers it. **The setting is one value per site:** `VCELL_API_DATA_ANONYMOUS` lives in the site's
shared configuration, which every vcell-rest pod reads, never in one deployment's own env. The pod that answers
capabilities reports that value. Each pod already logs its value at startup (`DatasetInfoResource.java:99`), so a
mismatch shows in the logs. If per-area values are ever needed, the field becomes per area; that is not proposed.
The name and shape are AA-8. _Dropped 2026-12-10 (lead architect, CD-102): this section is kept as the record of
what was designed; nothing in it is built._

### 5.2 Retiring the guest token endpoint

1. **Telemetry first.** The measures already exist on dev:
   - `POST /api/v1/users/guestBearerToken` appears in vcell-rest's per-request line with `user_agent.name` and
     `user_agent.version` (style §7.1; #2255);
   - every guest RPC call is an `rpc call` line with `user.roles=guest` (`RpcCallTelemetry.java:80`; #2254);
   - every guest `/events` window is a v0 `http request` line with the same role (#2313).

   **On prod they arrive at different times.** The RPC line is on `vc8.1-prod` too (#2256), so prod gets the guest RPC
   counts with R1. vcell-rest's request line (#2255) and the v0 non-RPC filter (#2313) are on master only, so prod
   counts `guestBearerToken` requests and guest `/events` polls only once it moves to the master line (plan §5.1). A
   read-only count of `vc_apiaccesstoken` rows for the guest key, by month, gives the history without a release (AA-5).
2. **Deprecation (Phase 7).** The endpoint answers with `Deprecation` and `Sunset` headers and is marked
   `deprecated: true` in the spec (`@Operation(deprecated = true)`). The desktops that still use it are counted by
   version from the log line.
3. **Retirement (Phase 8),** with the v0 legacy-token machinery (#1979). The guest token is useful only on v0, so it has
   no purpose once v0 is gone. The route answers `410 Gone` **in v1's error shape** (`VCellHTTPError`, as every
   `/api/v1` error; the RFC 9457 catalogue is `/api/v2`'s contract, style §9.3), with a message that tells an old
   desktop to update, or to work offline (AA-7). Then:
   - the generated clients drop `getGuestLegacyApiToken`;
   - the Spectral baseline loses its five lines;
   - the guest token tests (§2.7) become one test of the `410`.
   An earlier retirement is possible only if Phase 7's thresholds are met for the guest route by itself (AA-5).

### 5.3 RPC and v0

- **Scope of "no RPC for guests"** (decided 2026-12-03 by the lead architect, decision E). It applies to the **desktop
  only**. The master-line release carries steps 3–6 (§7), so no released master-line desktop uses the guest token or
  RPC. The server keeps `guestBearerToken` and the read-only guest allowlist for 8.1 installs until Phase 8 (AA-5).
  8.1 installs are refused at the cutover anyway (plan D-16, decision C; `docs/RELEASING.md`, "Moving prod to the
  master line").

- **No new v0 work.** The server's guest allowlist stays until v0 retires (Phase 8); the client's goes with the Phase 6
  desktop change (§4.2). Phase 0 item 3 (reconcile them) stays as planned and is the only change before then.
- **`/contactus`** (desktop error reports) is a v0 route. Sessions that are not signed in keep using it, without a user
  name, until it has a non-v0 destination. That move belongs to v0's retirement, not to this design. Anonymous callers are not admitted to RPC: that would add callers to an endpoint
  that retires in Phase 8 (plan §5 Phase 8; `docs/MESSAGING.md`: no investment in the Classic-side path).
- **Telemetry keeps the `guest` role** on v0 lines until v0 retires, so guest use stays countable.
- `User.isGuest` and `User.VCELL_GUEST*` stay in vcell-core while vcell-api uses them, and are deleted with vcell-api in
  Phase 8.

### 5.4 The guest user and its data

- **Kept.** The `vcellguest` row, its preferences, its tokens and any documents it owns stay. There is no DDL and no
  `DELETE`, under shared-database rule 6 ("retiring code never drops data") and rule 4 (every DDL needs the lead
  architect's OK). Prod's 8.1 desktops keep using the account on the same database until prod moves to the master line
  and later.
- **Tokens expire on their own.** A guest token issued since #2388 lasts 7 days (`GuestTokenService.LIFETIME`);
  rows from earlier releases, and those prod's 8.1 release still writes, last 30 days (`UserRestService.java:299-304`).
  Once issuance stops on a site, its last guest token stops working within 7 days; a 30-day row written by prod's 8.1
  release lasts until its own expiry. Invalidating outstanding tokens early would be an `UPDATE` of shared rows,
  and is not proposed (AA-6).
- **The name and key are never reused** for another account.
- **Documents it owns stay readable as they are now.** Public ones stay public; private ones stay readable by the
  account only, which nobody can sign in as once tokens are no longer issued. The read-only inventory (§7 step 0) shows
  whether any exist; what to do with them is AA-6.

### 5.5 Timing against the plan

| Plan phase | This design |
|---|---|
| Phase 0 (telemetry) | guest counts by method and client version: built (#2254, #2255, #2313). Prod: guest RPC counts with R1 (#2256); `guestBearerToken` and guest `/events` lines only from the master line |
| Phase 3 (data reads) | each result read admits anonymous callers under DM-22; D6 and D25 arrive with **Bulk results**, the last group (AA-4) |
| Phase 5 / 6 (desktop) | the "not signed in" session (§4), with no RPC fallback (plan D-25); the client guest allowlist goes; Phase 6 already says "stop requesting legacy tokens" |
| Phase 7 | `Deprecation`/`Sunset` and `deprecated: true` on the guest route; thresholds as for v0 |
| Phase 8 | the guest route answers `410`; the server allowlist goes with `RpcRestlet`; `User.VCELL_GUEST*` with vcell-api |

---

## 6. Compatibility

### 6.1 Older desktops

Every released desktop before the anonymous release offers "Try as Guest" and calls `guestBearerToken`. That includes
prod's 8.1 line, dev's Alpha installers and older installs, which keep calling v0 indefinitely (plan §6). The server
keeps the endpoint, its guest allowlist and the account until Phase 8 (§5.2), so they keep working. A **phased deprecation is
needed**: telemetry, then `Deprecation`/`Sunset`, then `410`. An old desktop removed early would fail at connect with a
raw exception (`RemoteProxyVCellConnectionFactory.java:203-204`).

### 6.2 New desktop, server without v2 or without anonymous data reads

- **Lockstep releases** (plan §5.1 rule 3; D-25 rests on them) mean a new desktop meets its own server. It does
  **not** fall back to the guest token.
- **A site with `vcell.api.data.anonymous=false`** (production until D-20, DM-22) answers anonymous data reads `401`.
  The desktop then shows "Sign in to view results" for public results for the rest of the session (§4.2). Guests on production can view them today through
  RPC, so this is a narrower experience on production until D-20. AA-3 decides whether that is accepted or held.
  _Superseded for the master-line release 2026-12-03 (lead architect; `RELEASING.md` item 13): anonymous result viewing on prod at parity with 8.1 guests; D-20 and field values steps 7–10 are prerequisites._
- **The desktop's use of dataset info comes with field values' desktop step.** Decided 2026-12-03 (decision H):
  dataset-metadata step 7 (the desktop) is built with field-values step 9, in the same release; step 8 with
  field-values step 10; step 9 (pyvcell) now (dataset-metadata §8). Until the desktop reads dataset info over v2, a
  session that is not signed in has no result viewing on any site. §7 step 4 and AA-3 follow from it.

### 6.3 The anonymous `302`

On a site still running `hybrid` (stage, prod, island, remote), an anonymous request to a login-only `/api/v2`
endpoint is redirected. Dev runs `service` since vcell-fluxcd #74 (2026-12-02) and answers `401 not-authenticated`,
which the facades already understand. This design avoids such calls (§4.2) and treats a `302` from `/api/v2` as
"sign-in required" for as long as any site it may meet runs `hybrid`. Prod's switch to `service` is a prerequisite of
its first `/api/v2` release (`docs/RELEASING.md`), with the lead architect's OK (AA-9).

### 6.4 DM-22 and D-20

- Anonymous desktops are anonymous callers: the strictest rate tier (style §8.3), keyed by client address (assumed;
  D-20 is open). Several anonymous desktops behind one address (a classroom) would share one budget. D-20's numbers should allow a class-sized group to browse and open models, and the desktop honours
  `429` with `Retry-After` (§4.3). _Amended 2026-12-04 (lead architect), D-20 §4.1.1:_ for that class, the signed-out
  heartbeat (the announcement poll) is every 60 s, not 3 s, and costs 0 tokens, and an address may have 16 requests in
  progress, not 4.
- Every anonymous desktop request carries `VCell-Client` and `VCell-Client-Version` (already sent by
  `ClientIdentification` on v1/v2), so anonymous desktop use is counted by version, apart from crawlers that send none
  (style §8.1).

### 6.5 Other clients

- **vcell-ai** calls `/api/v0` anonymously for public model pages and downloads, and `POST /api/v1/users/bearerToken`
  with a user's Auth0 token (`../vcell-ai/backend/app/services/vcelldb_service.py:11-12, 93, 153-551`). It never uses
  the guest route, so this design does not affect it. v0's retirement does, separately.
- **pyvcell** has an anonymous session already: `connect()` sends no token (`../pyvcell/pyvcell/vcml/session.py:138-160`,
  `utils.py:332-334`). It has no guest path. Only its generated client loses `get_guest_legacy_api_token` when the spec
  drops it.
- **webapp-ng** and **python-restclient** have only the generated method, with no caller.

---

## 7. Build plan

Each step is one PR unless noted. "Negative control" is the check that the test can fail.

| # | Step | Contents | Tests and negative controls | Plan phase |
|---|---|---|---|---|
| 0 | Measure | LogQL on dev: guest token issuance per client version per day; guest RPC calls by method. Optionally, with the lead architect's OK, a read-only query on the shared database: guest tokens per month, and what `vcellguest` owns (documents by type, preferences rows) | no code. Control: a signed-in dev session must not appear under `user.roles=guest` | 0 |
| 1 | ~~Capabilities~~ **Dropped 2026-12-10 (CD-102): not built.** (For the hosted viewer and pyvcell; the desktop does not read it, D-25) | `anonymousReads` (AA-8, §5.1) in `CapabilitiesService`, reflecting `vcell.api.data.anonymous`; spec and clients regenerated | `@QuarkusTest`: the data groups are listed with the switch on and absent with it off (the control); the core groups always listed; a test that every listed group has at least one operation with optional sign-in in the generated spec, and `users.preferences` (none) is never listed (control) | 3 |
| 2 | `401`, not `302` (narrowed) | Dev is done (vcell-fluxcd #74). Here: a vcell-rest test that pins the answer, and the prod item in `docs/RELEASING.md`. Stage, island and remote follow in vcell-fluxcd when convenient; prod with its first `/api/v2` release, with the lead architect's OK (AA-9) | `@QuarkusTest` with the `service` type: anonymous to a login-only v2 endpoint is `401 not-authenticated` problem JSON. Control: the same request under `hybrid` is `302` | 1 (style §9) |
| 3 | Desktop identity | `signedIn` on the session; every gate of §2.5 on it; `SimulationListPanel:1297`; the guest messages of §4.4; check why `BioModelLoader` refuses a guest and drop the refusal if the v1 read works | unit tests per gate with no user (refused) and a signed-in user (allowed, the control); `DatabaseModelsPanelTest` reworded for "not signed in" | 6 |
| 4 | Desktop no-token session | the no-user connection (§4.2): no legacy token, a refusing `RpcSender` (no RPC fallback, D-25), the client guest allowlist deleted, v1 reads, v2 status and data reads, a `401` on a read marking that feature sign-in-only for the session, the announcement poll as heartbeat, no v0 `/events`, local preferences (#2390 already applies them to guests), the version check on `GET /api/v2/version` (plan D-16, decision C; built #2402, which replaced `/api/v0/swversion`, so `/swversion` has left the allowed list below). Its result viewing comes with dataset-metadata step 7 and field-values step 9 (§6.2, decision H) | a recording HTTP stub: **no request carries `Authorization`**, **no request goes to `/api/v0`** except `/contactus`; no login-only route is requested while browsing, opening, viewing status and results; three failed announcement polls trigger a reconnect. Control: the same script signed in sends `Authorization` and is allowed the login-only routes | 6 |
| 5 | Desktop UI | Welcome window and Account menu (§4.4); startup and the persistent "Not signed in — Sign in" status-bar button (§4.6, AA-2); the prompts of §4.3 | swing-debug on dev: browse, open, status, results (dev has anonymous data reads on), every login-only action offers sign-in and sends nothing; the welcome window's default-focused button is "Sign in / Sign up"; the status-bar button is present in every main window of a session not signed in and starts sign-in. Restart after "Continue without signing in": the welcome window shows again and `properties.json` is unchanged. Controls: after signing in the button is gone; with a saved login the next launch skips the welcome choice; on a local stack with `VCELL_API_DATA_ANONYMOUS=false`, results show "Sign in to view results" | 6 |
| 6 | Sign in mid-session | signing in from "not signed in" keeps windows open (AA-11) | open an unsaved model, sign in, model still open and savable. Control: today's sign-up path closes it (`ClientRequestManager.java:704`) | 6 |
| 7 | Documentation | the documents of §9; plan D-18 → "partly decided: anonymous access for public data, and the guest account and guest token retired; the signed-in legacy token stays open" | — | with step 5 |
| 8 | Release | dev (Alpha installers) first; prod per AA-3 and plan §5.1 rule 1 (the lead architect's permission) | dev smoke: a session not signed in on the Alpha installer, telemetry shows no `guestBearerToken` from that version | 6 |
| 9 | Deprecation | `Deprecation`/`Sunset` on `guestBearerToken`; `deprecated: true` in the spec; clients regenerated | `@QuarkusTest`: headers present on the guest route, absent on `bearerToken` (control); the generated spec marks only the guest operation deprecated | 7 |
| 10 | Retirement | `guestBearerToken` → `410` in v1's error shape (AA-7); the server allowlist with `RpcRestlet`; `User.VCELL_GUEST*` with vcell-api; clients regenerated; account and rows kept | `@QuarkusTest`: `410` with a `VCellHTTPError` body. Control: `bearerToken` unchanged for a signed-in caller until it retires too | 8 |

Steps 3–6 belong to the desktop cut-over, but step 3 is independent and can land at any time. Step 4 does not need
step 1 (D-25: the desktop reads no capabilities), and its result viewing comes with dataset-metadata step 7 and field-values step 9 (§6.2, decision H). D6 and D25
arriving only with Bulk results narrows step 4's non-spatial results without blocking it (AA-4).

---

## 8. Decisions (all defaults accepted 2026-12-02)

| # | Question | Recommended default | Why | Status |
|---|---|---|---|---|
| AA-1 | Keep "Use Offline" beside "Continue without signing in"? | **Merge them.** "Continue without signing in" connects anonymously, and the session is offline only if the server can't be reached | one choice instead of three; offline is what anonymous becomes with no network | decided (default) |
| AA-2 | At startup with no saved login: ask, or connect anonymously? | **Not sticky** (§4.6). Every launch without a saved login shows the welcome window with "Sign in / Sign up" as the primary, default-focused button and "Continue without signing in" as a secondary choice that is not remembered. A session that is not signed in shows a persistent status-bar button "Not signed in — Sign in". A saved login logs in as now. **AA-2b (alternative):** remember "continue without signing in" only if later launches show a prominent "Sign in" button on the splash or welcome screen | the lead architect (2026-12-02): not signing in should not stick unless an obvious sign-in button is always in view; the default keeps both | decided (default, as revised: not sticky; persistent "Not signed in — Sign in" control) |
| AA-3 | Production before D-20: anonymous result reads are off (DM-22), but guests on production can view public results today over RPC | **Accept the narrower experience.** On a site without anonymous data reads, "Sign in to view results"; the release follows the plan's ordinary prod gate. Result viewing without sign-in waits, on every site, for dataset-metadata step 7 and field-values step 9, which are built together (decision H, 2026-12-03; §6.2) | keeps guest code out of new desktops. The alternatives: hold the prod release until D-20, or keep the guest path as a fallback where anonymous reads are off. Both prolong the guest account | decided (default). _Superseded for the master-line release 2026-12-03 (lead architect; `RELEASING.md` item 13): anonymous result viewing on prod at parity with 8.1 guests; D-20 and field values steps 7–10 are prerequisites._ |
| AA-4 | Non-spatial results (D6), post-processing (D18) and NFSim species (D25) have no v2 read | Not offered without sign-in until their groups ship: D6 and D25 with **Bulk results**, Phase 3's last group; D18 with "Time series and derived data" (plan §4). Pulling D6 forward is a separate decision, not part of this design | no new v0 work; follows Phase 3's agreed order | decided (default) |
| AA-5 | When does `guestBearerToken` retire? | With v0's legacy tokens in Phase 8 (#1979), after Phase 7 signals. Earlier only if the guest route alone meets Phase 7's thresholds. The read-only token count of step 0 runs only with the lead architect's OK | the token is useful only on v0; old installers keep calling v0 | decided (default) |
| AA-6 | The guest user's data | Keep the row, preferences, tokens and documents. No DDL, no deletes, no early token invalidation. Never reuse the name or key. Decide on any documents it owns after step 0 shows whether they exist | shared-database rules 4 and 6 | decided (default) |
| AA-7 | What a retired guest route answers | `410 Gone` in **v1's error shape** (`VCellHTTPError`), message: update VCell or work offline. The alternative, a new catalogue type such as `endpoint-retired` (410, additive to style §9.3), is not needed for a v1 route | an old desktop shows a reason, not a `404`; the RFC 9457 catalogue stays `/api/v2`'s | decided (default) |
| AA-8 | How the desktop learns what is anonymous | `anonymousReads` in `GET /api/v2/capabilities` (additive): served group identifiers, each meaning that group's optional-sign-in reads (§5.1); `VCELL_API_DATA_ANONYMOUS` one value per site, in shared configuration | one read per session instead of a `401` per feature; no new identifiers; writes never implied; the same answer serves pyvcell and the hosted viewer | **dropped 2026-12-10 (lead architect, CD-102):** not built. Clients learn a switched-off read from its `401` |
| AA-9 | Anonymous `302` on hybrid sites | **Decided for dev and prod.** Dev runs `service` (vcell-fluxcd #74, 2026-12-02). _Prod approved 2026-12-10 (lead architect, CD-119):_ prod sets `QUARKUS_OIDC_APPLICATION_TYPE=service` as part of the cutover change (vcell-fluxcd #75, merged at the cutover; `docs/RELEASING.md`). Stage, island and remote follow. The desktop treats a `302` from `/api/v2` as sign-in-required while any site runs `hybrid` | the designs and facades assume `401` | decided: dev done; prod approved 2026-12-10, applied at the cutover (vcell-fluxcd #75) |
| AA-10 | Preferences without sign-in | Local, in the VCell home directory; not merged into the account on sign-in | no shared guest preferences; nothing to reconcile | decided (default); applied now to the existing guest session as well (#2390: guest sessions use local default preferences, with no server call) |
| AA-11 | Signing in from "not signed in" | Keeps open windows and unsaved models (#2220) | today's sign-up from a guest closes every window | decided (default) |
| AA-12 | Who is "not signed in" in logs | The caller class `anonymous`, identified by `VCell-Client`/`VCell-Client-Version` only; no per-installation identifier | style §7.1 and §8.1 already cover it; adding an installation id is a separate privacy decision | decided (default) |
| AA-13 | No RPC fallback for sessions not signed in: an exception to plan §5.1 rule 3 and §6 (facades keep their RPC fallback for at least one prod release) | **Grant it**, for sessions not signed in only; signed-in sessions keep their fallbacks. It changes the fallback lines of dataset metadata §5.1 items 1 and 5, run-control steps 8a/8b (§4.1), database families §4.1 "Guests", and field values §5 | keeping the fallback for these sessions keeps the guest token, since RPC needs a token, and D-18 retires the guest token | **superseded by plan D-25** (2026-12-02): the desktop has no RPC fallback and no capability check for any session |

---

## 9. Documents to change if adopted

| Document | Change |
|---|---|
| `docs/api-v0-to-v1-migration-plan.md` | D-18 row and links to this design (done in PR #2387); Phase 0 item 1 telemetry text (done in PR #2387); Phase 7 and 8 items (the guest route's deprecation and retirement), when those phases are planned. The no-fallback parts are recorded by D-25 (#2389) |
| `docs/api-style-guide.md` | §6.3 (`anonymousReads` in capabilities); §10.3 (the `vcellguest` sentence); §7.1 (the `guest` role stays on v0 lines only until Phase 8) |
| `docs/api-v2-dataset-metadata-design.md` | §1.1/§1.3 guest-allowlist notes; §5.1 item 5 "Guests" (a session not signed in; its fallback text is already superseded by D-25, #2389) |
| `docs/api-v2-field-values-mesh-design.md` | FM-15 and §5 "Guests" (sessions not signed in) |
| `docs/api-v2-database-families-design.md` | §4.1 "Guests" |
| `docs/api-v2-run-control-design.md` | §4.1 and steps 8a/8b ("guests keep the v0 path" → sessions not signed in poll the announcement only) |
| `docs/api-v2-hosted-viewer-design.md` | §5 anonymous reads (the `anonymousReads` capability; `401` on dev, `302` elsewhere until each site switches) |
| `docs/api-v0-rpc-inventory.md` | §2.1, §2.3, §3 column G, §7, §8 item 1, §9.3 (the client allowlist goes in Phase 6, the server's in Phase 8) |
| `docs/RELEASING.md` | the prod `QUARKUS_OIDC_APPLICATION_TYPE=service` item (added with this proposal) |
| `docs/api-v2-migration-manifest.md` | this document's status; the `302` row moved out once recorded |
| `vcell-client/UserDocumentation/pages/Introduction/Login.md` | the welcome window as in §4.6: **Sign in / Sign up** (the default button) and **Continue without signing in** ("browse and open public models and run them on your computer; sign in to save, to run on the VCell servers and, where the site requires it, to view results"). Not signing in is not remembered: the welcome window appears at each launch until you sign in, and while you are not signed in the status bar shows **Not signed in — Sign in**. The Guest and Skip entries go (AA-1) |
| `vcell-client/UserDocumentation/pages/Introduction/Account.md` | "Login as Guest" removed; "Sign in…" and the status-bar button described |
