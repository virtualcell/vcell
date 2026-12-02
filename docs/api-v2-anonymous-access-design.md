# API v2: retire the guest account and token; true anonymous access (design)

**Status: proposed (2026-12-02).** Nothing here is decided until the lead architect rules on §8. No code changes
with this document.

**Goal (lead architect, 2026-12-02).** The desktop sometimes runs without a login. Today it does so by signing in as
the shared guest user `vcellguest` with a server-issued legacy token. That goes away. A desktop that is not signed in
sends **no token**, uses only endpoints that admit anonymous callers, and never calls endpoints that need a login.

**Related records.** D-18 in the plan (`docs/api-v0-to-v1-migration-plan.md` §3.0: "partly: anonymous access for public
data, `vcellguest` retired in v2; the legacy token is open"), style guide §10.3 ("The shared `vcellguest` account is
retired in `/api/v2`"), issue #2220 (the anonymous connection mode, shelved), DM-15 and DM-22
(`docs/api-v2-dataset-metadata-design.md` §2.5), HV-11 (`docs/api-v2-hosted-viewer-design.md`), and the open question
on the anonymous `302` (manifest, "Decisions not yet in a merged document", 2026-12-02).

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
  has one anonymous v2 read so far (dataset info), with mesh and field values in progress, and non-spatial results
  (`getODEData`), post-processing (`doDataOperation`) and NFSim species not yet designed.
- **On production, anonymous result reads stay off until D-20's rate limits exist** (DM-22). A desktop without the guest
  path on production therefore cannot show public simulation results without sign-in until then. §8 AA-3 asks how to
  handle that gap.
- The server keeps the guest token endpoint and both guest allowlists for as long as released desktops use them (plan
  §6). They retire with the rest of the v0 legacy-token machinery in Phase 8 (#1979), with deprecation signals and
  telemetry in Phase 7. **The `vcellguest` database row and everything it owns are kept** (database-design-patterns
  "Shared database" rule 6: retiring code never drops data).

---

## 2. Inventory: where the guest account and token exist

### 2.1 Identity and database

| What | Where | Used by |
|---|---|---|
| Name and key constants | `vcell-core/.../util/document/User.java:40-41` (`VCELL_GUEST_NAME = "vcellguest"`, `VCELL_GUEST` with key `140220477`) | the token endpoint (§2.2), the desktop (§2.5), v0 (§2.3) |
| `User.isGuest(name)`, `User.createGuestErrorMessage(op)` | `User.java:68-73` | every desktop gate (§2.5); v0's RPC refusal and telemetry (§2.3) |
| The user row | a real `vc_userinfo` row on the shared database (#2220: added in 2018); the test database mirrors it, `vcell-rest/src/main/resources/scripts/init.sql:117` | the token endpoint names it; tests |
| Rows it owns | its legacy tokens in `vc_apiaccesstoken` (one per guest session, §2.2), its preferences (read by every guest through `getPreferences`) and any documents saved under it. **A read-only count of what it owns is step 0 of §7** | — |

### 2.2 Token issuance (vcell-rest, `/api/v1`)

| What | Where | Notes |
|---|---|---|
| `POST /api/v1/users/guestBearerToken` (`getGuestLegacyApiToken`) | `vcell-rest/.../restq/handlers/UsersResource.java:260-271` | No security annotation; answers an anonymous caller with a legacy token for `User.VCELL_GUEST` (`:266-268`), and `null` for a signed-in caller (`:270`). In the spec at `tools/openapi.yaml:2116-2135` with no `security` |
| Token creation | `UserRestService.generateApiAccessToken`, `vcell-rest/.../services/UserRestService.java:246-254`, lifetime 30 days (`:266-272`); `AdminDBTopLevel.generateApiAccessToken` (`vcell-server/.../modeldb/AdminDBTopLevel.java:893`) → `UserDbDriver.generateApiAccessToken` (`vcell-server/.../modeldb/UserDbDriver.java:583-614`), which inserts one `vc_apiaccesstoken` row per call (`:606-609`; table `ApiAccessTokenTable.java:30`) | each guest session inserts a row |
| The signed-in counterpart | `POST /api/v1/users/bearerToken`, `UsersResource.java:244-257`, `@RolesAllowed("user")` | not part of this design; it retires with v0 (D-18's "legacy token is open") |
| Generated clients | Java `vcell-restclient/.../api/UsersResourceApi.java:186-197`; Python `python-restclient/vcell_client/api/users_resource_api.py:314-543`; TypeScript `webapp-ng/src/app/core/modules/openapi/api/users-resource.service.ts:181-217`; pyvcell's own copy (`../pyvcell/pyvcell/_internal/api/vcell_client/api/users_resource_api.py`) | **only the desktop calls it** (§2.4): webapp-ng, python-restclient, pyvcell and vcell-ai have no caller outside the generated code |
| Spectral baseline | `tools/spectral/baseline.txt:76,136,313,391,474` | legacy violations of this route |

vcell-rest does not accept legacy tokens at all: its only authentication is OIDC (`application.properties:102-108`),
and `CustomSecurityIdentityAugmentor.java:31-33` passes anonymous identities through unchanged. So the guest token is
honoured only by vcell-api (`/api/v0`).

### 2.3 `/api/v0` (vcell-api, Restlet)

| What | Where | Notes |
|---|---|---|
| Server guest allowlist for RPC | `vcell-api/.../rest/rpc/RpcRestlet.java:44-65` (`vcellguestAllowed`, "MUST keep synchronized" with the client's) | 13 names, including `getVCInfoContainer`, which the client list has retired (inventory §8 item 1) |
| The check | `RpcRestlet.java:181-186`: on the `Method` header, before the body is read; a refusal is `IllegalArgumentException(User.createGuestErrorMessage(method))` | |
| Authentication | `RpcRestlet.java:161` with `AuthenticationPolicy.prohibitInvalidCredentials`; no token is `401` (`VCellApiApplication.java:406-455`) | so an anonymous caller cannot use RPC at all |
| `/events` | `EventsRestlet` reads the caller with `prohibitInvalidCredentials` (`vcell-api/.../rest/events/EventsRestlet.java:34`) | every guest session polls the same user's events |
| Telemetry role | `RpcCallTelemetry.java:37,49,80` (`user.roles` = `guest` or `user`); `V0RequestLogLine.java:38,54,90,128`; `V0RequestLogFilter.java:117`; `PollLogAggregator.java:40,64,111` | the measure of guest use on v0 (§5.2) |
| Anonymous reads on v0 | `VCellApiApplication.DUMMY_USER` (`VCellApiApplication.java:156`), used by `RestDatabaseService` for anonymous model and publication pages (`RestDatabaseService.java:261,307,338,512,522,567,577`) | public pages; unrelated to the guest account |

**The server-side `RpcMethodAllowlist` is not a guest list.** `vcell-core/.../message/RpcMethodAllowlist.java:19-60` is
the per-queue dispatch allowlist for every caller (`VCRpcMessageHandler.java:21`); it has no guest entries and is not
changed by this design.

### 2.4 Desktop transport (vcell-apiclient)

| What | Where | Notes |
|---|---|---|
| Token choice at connect | `RemoteProxyVCellConnectionFactory.java:195-206`: the guest name selects `getGuestLegacyToken()` (`:197-198`), otherwise `getLegacyToken()` | the only caller of the guest endpoint |
| `VCellApiClient.getGuestLegacyToken()` | `vcell-apiclient/.../client/VCellApiClient.java:368-378`; stores the token for v0 requests (`:374-375`) | used at `:205` (`/events`) and `:401` (RPC) |
| Client guest allowlist | `RemoteProxyVCellConnectionFactory.java:50-70`; check at `:86-88` | 12 names |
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

With `QUARKUS_OIDC_APPLICATION_TYPE=hybrid`, which every site sets (vcell-fluxcd `kustomize/config/{dev,stage,prod,island,remote}/rest.env`),
an anonymous request to a login-only `/api/v2` endpoint is answered `302` rather than `401` (manifest open question,
2026-12-02). The generated Java client does not follow redirects (no `followRedirects` in `vcell-restclient` or
`vcell-apiclient`), so the facades see a `302` `ApiException`: preferences fall back (any non-404/405/501 does), the
document-family reads report it as an error.

### 2.7 Tests and documentation

| What | Where |
|---|---|
| Guest token tests | `vcell-rest/src/test/.../apiclient/UsersApiTest.java:175-191` (`testOldAPITokenGenerationForGuest`), `:193-208` (`testUserMiddleWare`), `:210-234` (`testOldAPITokenGenerationForMultipleGuests`) |
| Anonymous publication read (named "guest") | `PublicationApiTest.java:73-87` (`guestUserAccess`, an unauthenticated client) |
| Generated client test stubs | `vcell-restclient/src/test/.../UsersResourceApiTest.java`, `python-restclient/test/test_users_resource_api.py:37-38` |
| Desktop | `DatabaseModelsPanelTest.java:115-120` (`leavesOutPersonalForAGuest`); `LocalUserMetaDbServerMessagingPreferencesTest.java:116` |
| v0 telemetry | `RpcCallTelemetryTest.java:47-53`; `V0RequestLogLineTest.java:46-48` |
| User documentation | `vcell-client/UserDocumentation/pages/Introduction/Login.md:10-11` (the Guest button), `Account.md:10-11` ("Login as Guest") |
| Design documents | style guide §7.1 (`user.roles` `guest` on v0), §10.3; inventory §2.1, §2.3, §3 column G, §7, §8 item 1, §9.3; plan D-18, Phase 0 items 1 and 3, §7.3; dataset metadata §1.1, §1.3, §5.1 item 5; field values §5 (FM-15); database families §4.1 "Guests"; run-control §4.1 |

---

## 3. What anonymous means, per surface

"Anonymous today" is whether an anonymous caller is admitted on that version now (`tools/openapi.yaml` security, and
the handler's code where the spec declares none). v1 reads resolve the caller with
`UserRestService.getUserOrAnonymousFromIdentity` (`UserRestService.java:59-71`), which gives `null` (public records
only); v2 endpoints that admit anonymous callers are `@PermitAll` with `Callers.optionalLinkedUser` (style §10.7).

| Desktop feature a guest has today | Guest path today | v0 | v1 | v2 | Without sign-in, after this design |
|---|---|---|---|---|---|
| Lists of public models, geometries, images | v1 `GET /vcInfoContainer` (`LocalUserMetaDbServerMessaging.java:704-724`) | RPC `getVCInfoContainer` (retired in the client) | **yes** (`VCInfoContainerResource.java:41-44`, `DUMMY_USER`) | none | unchanged (v1). A v2 listing, when one exists, is `@PermitAll` |
| Summaries of one model | v1 `GET /bioModel/{id}/summary`, `/mathModel/summary/{id}` | — | yes | none | unchanged |
| Open a public BioModel, MathModel, geometry, image | v1 `vcml_download`, `GET /mathModel/{id}`, `/geometry/{id}`, `/image/{id}` (`LocalUserMetaDbServerMessaging.java:322-332` and siblings) | RPC `getBioModelXML`/`getMathModelXML` (allowlisted, unused by the current client) | yes | none | unchanged |
| Reaction diagram in the welcome window | refused for a guest (`BioModelLoader.java:76-83`) | — | yes (same v1 read) | — | offered: the gate goes (after the check in §7 step 3) |
| Publications | v1 `GET /publications`, `/publications/{id}` | public pages | yes | none | unchanged |
| Simulation status of a public model | v2 run-status reads where `simulations.runs` is listed, else RPC `getSimulationStatus` (allowlisted) | RPC, token needed | no (`@RolesAllowed`, inventory S3) | **yes**: `getSimulationRunStatus`, `list{BioModel,MathModel}SimulationRunStatuses`, `getSimulationRun` (optional sign-in) | v2 only. A server without `simulations.runs` shows no status (unknown), never RPC |
| Run locally | no server | — | — | — | unchanged (offline-capable) |
| Spatial results: variables, times, particles exist (D1, D2, D14) | RPC (allowlisted) | token needed | none | **yes**: `getDatasetInfo` (`@PermitAll`, gated by `vcell.api.data.anonymous`, `DatasetInfoResource.java:91-99, 168`) | v2 when the site serves anonymous data reads; otherwise "Sign in to view results" |
| Spatial results: mesh (D5), field values (D15) | RPC (allowlisted) | token needed | none | **in progress** (field values design steps 4–6; FM-15: as DM-22) | as above, per feature group |
| Functions of a result (D3) | not allowlisted: a guest can't read them | — | none | yes, inside `getDatasetInfo` | gained with dataset info |
| Non-spatial results (D6 `getODEData`) | RPC (allowlisted); `ODEDataManager` also calls D3 (`ODEDataManager.java:122-123`), which is not allowlisted (not verified in a running client) | token needed | none | **none designed** | not offered without sign-in until a v2 read exists (AA-4) |
| Post-processing (D18 `doDataOperation`), NFSim species (D25) | RPC (allowlisted) | token needed | none | none; D25 stays RPC (dataset metadata §5.1) | not offered without sign-in (AA-4) |
| Field viewer (3D), time series, kymographs | mostly refused (D16 and the VTU and FEniCSx reads are not allowlisted, inventory §9.3) | token needed | none | hosted viewer design (HV-11: anonymous by default) | follows the hosted viewer's anonymous reads |
| Preferences | v2 `401` → RPC `getPreferences`: shared guest preferences | token needed | none | login only | local preferences in the VCell home directory (AA-10) |
| Server announcements | v0 `/events` broadcasts (guest token) | token needed | — | **yes**: `GET /api/v2/announcement` (`AnnouncementResource.java:55`, `@PermitAll`) | v2 announcement, polled as the v2 event session does (`V2EventFeed.java:304`) |
| Version check | v0 `/swversion` (no token) | anonymous | — | `GET /api/v2/capabilities` (`CapabilitiesResource.java:37`, `@PermitAll`, `serverVersion`) | unchanged for now; capabilities later (D-16) |
| Error reports | v0 `POST /contactus` with the user name (no token) | anonymous | — | — | unchanged; the report carries no user name |
| Save, Save As, run on the server, stop, jobs, exports, field data, permissions, references, testing framework | refused by the desktop gates (§2.5) and by RPC's allowlist | — | login | login | not offered without sign-in; each offers "Sign in to …" (§4.3) |
| Document access, curation status, document geometries reads | v2 (`@PermitAll`) | — | — | yes | unchanged; only owners reach these dialogs anyway |
| References dialogs (#13, #14) | v2 `401` → RPC, which refuses a guest | — | — | login | not offered without sign-in |

**Endpoints that admit anonymous callers today** (from `tools/openapi.yaml`, checked against the handlers):
v1 `GET` `/vcInfoContainer`, `/bioModel/{id}` (and `/summary`, `/summaries`, `/vcml_download`), `/mathModel/{id}` (and
summaries), `/geometry/{id}` (and summaries), `/image/{id}` (and summaries), `/publications`, `/publications/{id}`,
`/users/me`, `/helloworld`, `POST /solver/getFVSolverInput*`, `GET /users/processMagicLink`; v2 `GET` `/capabilities`,
`/announcement`, `/biomodels/{id}/access`, `/mathmodels/{id}/access`, `/geometries/{id}/access`, `/images/{id}/access`,
`…/curation-status`, `…/geometries`, `…/simulation-run-statuses`, `/simulations/{id}/run-status`,
`/simulations/{id}/runs/{runId}`, `/data/simulations/{id}/jobs/{job}/info`. The v1 `DELETE` routes and `POST /image`
declare no security in the spec but require a login in code (`getUserFromIdentity`, e.g. `BioModelResource.java:166`,
`VCImageResource.java:43, 117`). pyvcell reports that an anonymous `GET /api/v1/bioModel/summaries` fails and guards
its listing (`../pyvcell/pyvcell/vcml/session.py:279-285`); not checked here.

**What must change on the server for the anonymous desktop:**
1. Nothing for browsing, opening, publications, status and announcements: these already admit anonymous callers.
2. Phase 3's result reads, as designed, each admitting anonymous callers under DM-22 (dataset info built; mesh and field
   values in progress). **A v2 read for non-spatial results (D6) is not designed yet**; until it is, non-spatial
   results need sign-in (AA-4).
3. `GET /api/v2/capabilities` says which feature groups answer anonymous callers on this site (§5.1, AA-8), so the
   desktop does not learn it from a `401` per call.
4. The sites answer `401`, not `302`, to an anonymous request to a login-only `/api/v2` endpoint (AA-9).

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
  (`:195-206`) gains a no-user path that requests no token. Its `RpcSender` refuses every call locally with a
  sign-in-required exception, so an RPC call that slips through never reaches the server, and the client guest
  allowlist (`:50-70`, `:86-88`) is deleted.
- **What the session uses**, all through the existing no-token REST client (`createDefaultQuarkusClient`):
  - `UserMetaDbServer`: the v1 reads of §3;
  - `SimulationController`: v2 status reads only;
  - `DataSetController`: the v2 data reads the site lists as anonymous;
  - announcements: `GET /api/v2/announcement`.
- **Polling.** `AsynchMessageManager` polls neither v0 `/events` nor exports for a session that is not signed in; it
  polls the announcement on its existing loop. Nothing else is asked for: a session that is not signed in starts no
  jobs and no exports.
- **v2 or nothing.** For a session that is not signed in, a facade that would fall back to RPC reports the feature as
  unavailable instead. The per-call fallback on `401` (§2.6) stays only for signed-in sessions, where a `401` is an
  expired token, not "a guest".
- **One check, not a guess.** The facades read `GET /api/v2/capabilities` once per session (D-16). A feature group
  listed as anonymous (§5.1) is used; one that is not is hidden or shown with "Sign in to …". A server without the
  endpoint offers browsing, opening and local runs only (§6.3).
- **Never a login-only call.** Every login-only action is gated in the desktop before any request. Tests assert it
  (§7 step 4). If a request still meets `401` (an anonymous switch turned off since the session read capabilities), or
  `302` (a hybrid site, until AA-9), the desktop treats it as "sign-in required" for that feature for the rest of the
  session, without retrying.

### 4.3 Errors and prompts

| Answer | Not signed in | Signed in |
|---|---|---|
| `401 not-authenticated` (or `302` from a hybrid site) | "Sign in to …" with a **Sign in** button; the feature is marked sign-in-only for the session; never retried | token refresh once, then the sign-in prompt (unchanged) |
| `403 account-not-linked` | — (no token is sent) | "Your login has no VCell account yet: claim or create one" (unchanged path, `ClientLogin.java:134-145`) |
| `403 forbidden` | — | "You don't have permission to …" (unchanged) |
| `404 not-found` | "Not found, or not public. If it was shared with you, sign in to open it." | "Not found, or not shared with you" |
| `429` with `Retry-After` (D-20) | wait, retry once, then "The server is busy; try again shortly" | same |

### 4.4 Wording

| Today | Proposed |
|---|---|
| Welcome: "Log In / Sign Up", "Try as Guest", "Use Offline" | "Sign in / Sign up", **"Continue without signing in"** (AA-1 on "Use Offline") |
| "Logged in as a guest" | "Not signed in" (connected), "Offline" (not connected) |
| Account menu "Login as Guest" | removed; "Sign in…" stays |
| `vcellguest not allowed to do 'saveDocument'. Register for free during login to use all VCell features.` (`User.java:68-70`) | "Sign in to save models to the VCell database." / "Sign in to run simulations on the VCell servers." / "Sign in to view these results." |
| "Signing up ends your guest session; any open models will close." (`ClientRequestManager.java:704`) | "Signing in keeps your open models." (AA-11) |
| "Reaction diagrams can't be loaded as a guest." (`BioModelLoader.java:82`) | removed (the diagram loads) |

### 4.5 Gates, from "guest" to "signed in"

Each site in §2.5 becomes `!signedIn` (save, Save As, run on the server, `canSaveToDatabase`, the Personal tab, the
Model Explorer's own folders, Recent Models). `SimulationListPanel.java:1297` reads the user's name and must read
`signedIn` instead, since a session with no user has no name. Signing in from a session that is not signed in keeps the
open windows (AA-11). Each window's document manager takes the new identity, and unsaved models stay open.

---

## 5. Server design

### 5.1 Capabilities say what is anonymous

`GET /api/v2/capabilities` gains a list of the feature groups that answer anonymous callers on this site, for example
`"anonymousFeatureGroups": ["simulations.run-status", "data.dataset-info"]`. It is additive (D-15; clients ignore what
they do not know), and it reflects `vcell.api.data.anonymous` for the data groups. Today a client learns the switch
only from a `401` on its first read. The name and shape are open (AA-8).

### 5.2 Retiring the guest token endpoint

1. **Telemetry first.** The measures already exist on dev:
   - `POST /api/v1/users/guestBearerToken` appears in vcell-rest's per-request line with `user_agent.name` and
     `user_agent.version` (style §7.1);
   - every guest RPC call is an `rpc call` line with `user.roles=guest` (`RpcCallTelemetry.java:80`), and every guest
     `/events` window a v0 `http request` line with the same role.

   Prod gets both with its first release that carries the telemetry (R1 or the move to the master line, plan §5.1). A
   read-only count of `vc_apiaccesstoken` rows for the guest key, by month, gives the history without a release (AA-5).
2. **Deprecation (Phase 7).** The endpoint answers with `Deprecation` and `Sunset` headers. The desktops that still use
   it are counted by version from the log line.
3. **Retirement (Phase 8),** with the v0 legacy-token machinery (#1979). The guest token is useful only on v0, so it has
   no purpose once v0 is gone. The route answers `410 Gone` with a problem whose detail tells an old desktop to update,
   or to work offline (AA-7). Then:
   - the generated clients drop `getGuestLegacyApiToken`;
   - the Spectral baseline loses its five lines;
   - the guest token tests (§2.7) become one test of the `410`.
   An earlier retirement is possible only if Phase 7's thresholds are met for the guest route by itself (AA-5).

### 5.3 RPC and v0

- **No new v0 work.** The two guest allowlists stay as they are until v0 retires; Phase 0 item 3 (reconcile them) stays
  as planned and is the only change. Anonymous callers are not admitted to RPC: that would add callers to an endpoint
  that retires in Phase 8 (plan §5 Phase 8; `docs/MESSAGING.md`: no investment in the Classic-side path).
- **Telemetry keeps the `guest` role** on v0 lines until v0 retires, so guest use stays countable.
- `User.isGuest` and `User.VCELL_GUEST*` stay in vcell-core while vcell-api uses them, and are deleted with vcell-api in
  Phase 8.

### 5.4 The guest user and its data

- **Kept.** The `vcellguest` row, its preferences, its tokens and any documents it owns stay. There is no DDL and no
  `DELETE`, under shared-database rule 6 ("retiring code never drops data") and rule 4 (every DDL needs the lead
  architect's OK). Prod's 8.1 desktops keep using the account on the same database until prod moves to the master line
  and later.
- **Tokens expire on their own.** Each lasts 30 days (`UserRestService.java:266-272`). Once issuance stops, the last
  guest token stops working 30 days later. Invalidating outstanding tokens early would be an `UPDATE` of shared rows,
  and is not proposed (AA-6).
- **The name and key are never reused** for another account.
- **Documents it owns stay readable as they are now.** Public ones stay public; private ones stay readable by the
  account only, which nobody can sign in as once tokens are no longer issued. The read-only inventory (§7 step 0) shows
  whether any exist; what to do with them is AA-6.

### 5.5 Timing against the plan

| Plan phase | This design |
|---|---|
| Phase 0 (telemetry) | guest counts by method and client version: built (#2254, #2255, #2313); prod from its first telemetry release |
| Phase 3 (data reads) | each result read admits anonymous callers under DM-22; **D6 needs a design** for non-spatial results (AA-4) |
| Phase 5 / 6 (desktop) | the "not signed in" session (§4); Phase 6 already says "stop requesting legacy tokens" |
| Phase 7 | `Deprecation`/`Sunset` on the guest route; thresholds as for v0 |
| Phase 8 | the guest route answers `410`; both allowlists go with `RpcRestlet`; `User.VCELL_GUEST*` with vcell-api |

---

## 6. Compatibility

### 6.1 Older desktops

Every released desktop before the anonymous release offers "Try as Guest" and calls `guestBearerToken`. That includes
prod's 8.1 line, dev's Alpha installers and older installs, which keep calling v0 indefinitely (plan §6). The server
keeps the endpoint, both allowlists and the account until Phase 8 (§5.2), so they keep working. A **phased deprecation is
needed**: telemetry, then `Deprecation`/`Sunset`, then `410`. An old desktop removed early would fail at connect with a
raw exception (`RemoteProxyVCellConnectionFactory.java:202-203`).

### 6.2 New desktop, server without v2 or without anonymous data reads

- **Lockstep releases** (plan §5.1 rule 3) mean a new desktop normally meets its own server. If it meets an older one
  (no `/api/v2/capabilities`), it offers browsing, opening and local runs without sign-in. It does **not** fall back to
  the guest token.
- **A site with `vcell.api.data.anonymous=false`** (production until D-20, DM-22) lists no anonymous data groups. The
  desktop then shows "Sign in to view results" for public results. Guests on production can view them today through
  RPC, so this is a narrower experience on production until D-20. AA-3 decides whether that is accepted or held.

### 6.3 The anonymous `302`

On hybrid sites an anonymous request to a login-only `/api/v2` endpoint is redirected. This design avoids such calls
(§4.2) and treats a `302` from `/api/v2` as "sign-in required". It still recommends `service` on every site (AA-9).
`service` answers `401 not-authenticated`, which the facades already understand.

### 6.4 DM-22 and D-20

- Anonymous desktops are anonymous callers: the strictest rate tier (style §8.3), keyed by client address
  (hosted viewer design: "anonymous per client address"). Several anonymous desktops behind one address (a classroom)
  share one budget. D-20's numbers should allow a class-sized group to browse and open models, and the desktop honours
  `429` with `Retry-After` (§4.3).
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
| 1 | Capabilities | `anonymousFeatureGroups` (AA-8) in `CapabilitiesService`, reflecting `vcell.api.data.anonymous`; spec and clients regenerated | `@QuarkusTest`: the data groups are listed with the switch on and absent with it off (the control); run-status groups always listed | 3 |
| 2 | `401`, not `302` | vcell-fluxcd: `QUARKUS_OIDC_APPLICATION_TYPE=service` on every site (AA-9); vcell-rest: a test that pins the answer | `@QuarkusTest` with the `service` type: anonymous to a login-only v2 endpoint is `401 not-authenticated` problem JSON. Control: the same request under `hybrid` is `302`. Dev smoke check after the change | 1 (style §9) |
| 3 | Desktop identity | `signedIn` on the session; every gate of §2.5 on it; `SimulationListPanel:1297`; the guest messages of §4.4; check why `BioModelLoader` refuses a guest and drop the refusal if the v1 read works | unit tests per gate with no user (refused) and a signed-in user (allowed, the control); `DatabaseModelsPanelTest` reworded for "not signed in" | 6 |
| 4 | Desktop no-token session | the no-user connection (§4.2): no legacy token, a refusing `RpcSender`, v1 reads, v2 status and data reads per capability, announcement polling, no v0 `/events`, local preferences | a recording HTTP stub: **no request carries `Authorization`**, **no request goes to `/api/v0`** (except `/swversion` and `/contactus`), no login-only route is requested while browsing, opening, viewing status and results. Control: the same script signed in sends `Authorization` and is allowed the login-only routes | 6 |
| 5 | Desktop UI | Welcome window and Account menu (§4.4); the prompts of §4.3; "Not signed in" status | swing-debug on dev: browse, open, status, results (dev has anonymous data reads on), every login-only action offers sign-in and sends nothing. Control: on a local stack with `VCELL_API_DATA_ANONYMOUS=false`, results show "Sign in to view results" | 6 |
| 6 | Sign in mid-session | signing in from "not signed in" keeps windows open (AA-11) | open an unsaved model, sign in, model still open and savable. Control: today's sign-up path closes it (`ClientRequestManager.java:704`) | 6 |
| 7 | Documentation | `Login.md`, `Account.md`; style §10.3 sentence; inventory §2.3, §7, §8; plan D-18 → decided; the field values, dataset metadata and database families "Guests" paragraphs | — | with step 5 |
| 8 | Release | dev (Alpha installers) first; prod per AA-3 and plan §5.1 rule 1 (the lead architect's permission) | dev smoke: a session not signed in on the Alpha installer, telemetry shows no `guestBearerToken` from that version | 6 |
| 9 | Deprecation | `Deprecation`/`Sunset` on `guestBearerToken` | `@QuarkusTest`: headers present on the guest route, absent on `bearerToken` (control) | 7 |
| 10 | Retirement | `guestBearerToken` → `410` problem (AA-7); both allowlists with `RpcRestlet`; `User.VCELL_GUEST*` with vcell-api; clients regenerated; account and rows kept | `@QuarkusTest`: `410` with the problem type. Control: `bearerToken` unchanged for a signed-in caller until it retires too | 8 |

Steps 3–6 belong to the desktop cut-over, but step 3 is independent and can land at any time. Step 4 needs step 1 to
decide per feature. A missing D6 read narrows step 4's non-spatial results, without blocking it (AA-4).

---

## 8. Open decisions

| # | Question | Recommended default | Why |
|---|---|---|---|
| AA-1 | Keep "Use Offline" beside "Continue without signing in"? | **Merge them.** "Continue without signing in" connects anonymously, and the session is offline only if the server can't be reached | one choice instead of three; offline is what anonymous becomes with no network |
| AA-2 | At startup with no saved login: ask, or connect anonymously? | Ask on first launch. Later launches without a saved login continue without signing in, without asking. A saved login logs in as now | #2220's direction (connect by default, sign in when needed) without surprising a first-time user |
| AA-3 | Production before D-20: anonymous result reads are off (DM-22), but guests on production can view public results today over RPC | **Accept the narrower experience.** On a site without anonymous data reads, "Sign in to view results"; the release follows the plan's ordinary prod gate | keeps guest code out of new desktops. The alternatives: hold the prod release until D-20, or keep the guest path as a fallback where anonymous reads are off. Both prolong the guest account |
| AA-4 | Non-spatial results (D6), post-processing (D18) and NFSim species (D25) have no v2 read | Not offered without sign-in until a v2 read exists. Add D6 to Phase 3's "time series and derived data" group | no new v0 work; D6 is the main gap for public ODE models |
| AA-5 | When does `guestBearerToken` retire? | With v0's legacy tokens in Phase 8 (#1979), after Phase 7 signals. Earlier only if the guest route alone meets Phase 7's thresholds. The read-only token count of step 0 runs only with the lead architect's OK | the token is useful only on v0; old installers keep calling v0 |
| AA-6 | The guest user's data | Keep the row, preferences, tokens and documents. No DDL, no deletes, no early token invalidation. Never reuse the name or key. Decide on any documents it owns after step 0 shows whether they exist | shared-database rules 4 and 6 |
| AA-7 | What a retired guest route answers | `410 Gone` with a problem (`about:blank`, detail: update VCell or work offline) | an old desktop shows a reason, not a `404` |
| AA-8 | How the desktop learns what is anonymous | `anonymousFeatureGroups` in `GET /api/v2/capabilities` (additive) | one read per session instead of a `401` per feature; the same answer serves pyvcell and the hosted viewer |
| AA-9 | Anonymous `302` on hybrid sites | `QUARKUS_OIDC_APPLICATION_TYPE=service` on every site; the desktop treats a `302` from `/api/v2` as sign-in-required until then | the designs and facades assume `401`; the manifest's open question |
| AA-10 | Preferences without sign-in | Local, in the VCell home directory; not merged into the account on sign-in | no shared guest preferences; nothing to reconcile |
| AA-11 | Signing in from "not signed in" | Keeps open windows and unsaved models (#2220) | today's sign-up from a guest closes every window |
| AA-12 | Who is "not signed in" in logs | The caller class `anonymous`, identified by `VCell-Client`/`VCell-Client-Version` only; no per-installation identifier | style §7.1 and §8.1 already cover it; adding an installation id is a separate privacy decision |
