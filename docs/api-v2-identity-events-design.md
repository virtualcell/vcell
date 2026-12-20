# API v2: users/me, roles and the desktop's last v0 events, thin v2 (design)

Status: **decided 2026-12-09** (lead architect's rulings on ID-1 to ID-9 and EV-1 to EV-4, recorded in §0 below; §11
keeps the questions as asked). Proposed 2026-12-07. Where §0 and the body disagree, §0 rules. ~~Nothing here is built.~~
_Built (updated 2026-12-16; §10 gives each step):_ steps 1 and 2 (#2508: `GET /api/v2/users/me`, v1 `getMe` removed,
RPC B1 narrowed to the caller), step 3 (#2560: the desktop identity facade behind `vcell.desktop.identityV2`), and step 6
with step 8 as amended (#2552, EV-1: the v2 poll is the heartbeat, behind `vcell.desktop.eventsV2`); operators send the
v2 announcement with `send-broadcast.sh --to v2|both` (#2571). Not built: steps 4 (webapp-ng), 5 (Auth0 roles unread)
and 7 (VCell-AI). It
designs three related pieces of the plan ([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md)):

1. **Identity and roles** (plan §4 "Identity and roles"; Phase 6b area 2, first half): `GET /api/v2/users/me`, which
   replaces v1 `GET /users/mappedUser` and `GET /users/me` (style guide [`api-style-guide.md`](api-style-guide.md)
   §10.7 item 3), and RPC B1 `getSpecialUsers` ([`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md) §3), which D-21
   already decided not to port ("roles on `/users/me` replace it").
2. **Events** (plan §4 "Events", Phase 5 and 6): what still keeps the desktop on v0 `/events` now that
   `GET /api/v2/users/me/events` and `GET /api/v2/announcement` are built and read
   ([`api-v2-run-control-design.md`](api-v2-run-control-design.md) §3.8, §4.1 "As built in step 8b"), the gaps, and the
   switch that ends the v0 poll.
3. **The other v1 `/users/*` endpoints**: what happens to `processMagicLink` and the account-linking calls, which
   `/api/v1` may keep (style §6.2).

It is a **thin v2** port (lead architect, 2026-12-06): the same semantics, DTOs, v2 conventions, the desktop switched
behind its existing interfaces by a facade, **no redesign**. There is no RPC fallback (D-25). It follows the structure
of [`api-v2-nonspatial-results-design.md`](api-v2-nonspatial-results-design.md).

Line numbers are from `master` at `d1a005bd80`. UR = `vcell-rest/.../restq/handlers/UsersResource.java`, AP =
`vcell-server/.../org/vcell/access/AccessPolicy.java`, AMM = `vcell-apiclient/.../api/server/AsynchMessageManager.java`,
VAC = `vcell-apiclient/.../api/client/VCellApiClient.java`.

---

## 0. Rulings (lead architect, 2026-12-09)

Every question was decided as recommended; the notes below record what each ruling fixes and what it leaves to later.

- **ID-1 and ID-5: (a).** `GET /api/v2/users/me` carries the caller's own roles. Its fields are `linked`, `userId`,
  `userName`, `roles`, `linkedAt` (§3); the identity row `id` and `subject` are dropped.
- **ID-2: (a).** No v2 list of special users.
- **ID-3: (a), both parts.**
  - (a) RPC B1 `getSpecialUsers` is narrowed **now** to the caller's own entries: the same type, fewer rows, so it stays
    wire-compatible (build step 2).
  - (b) Once webapp-ng reads `users/me`, the augmentor stops copying the Auth0 roles claim, and `vc_specialusers`
    becomes the only role source (build step 5).
- **ID-4: (a).** A login with no linked account gets `200 {linked: false}`; an anonymous caller gets `401`.
- **ID-6: (a).** The desktop takes its user key from `users/me` (build step 3).
- **ID-7: (a).** The desktop's power-user checks are kept as they are. The desktop/sched scan-limit mismatch (§1.2) is
  fixed separately, and that change goes to the lead architect first under the scheduler rule.
- **ID-8: (a).** `AccessPolicy.rolesOf`, using the `isAdmin` cache.
- **ID-9: (a).** v1 `getMe` is dropped (build step 1, not step 5); account linking and `processMagicLink` stay on v1.
- **EV-1: (a).** The v2 events poll becomes the signed-in desktop's heartbeat now (build step 6).
  _Amended 2026-12-10 (lead architect):_ the desktop moves to the v2 events feed **before the release candidate**
  (about Dec 29), as part of the goal that the Jan 5, 2027 desktop makes no `/api/v0` call (plan §5.1.1). That takes
  step 6 and step 8 (the end of the v0 poll) before the RC. Step 8 can no longer wait for both other groups to finish:
  a signed-in session polls v0 `/events` only while the exports or the time-series desktop switch is off, since those
  are the only paths whose results arrive through v0 (plan §5.1.1, fallback rule 5). With both switches on, it makes
  no v0 request.
- **EV-2: (a)**, _amended 2026-12-10 by EV-1's amendment above_. The v0 poll ends once time series and exports have moved to v2. Time-series design TS-5 (decided
  2026-12-09, PR #2488) removed data-job events: the desktop splits long time-series jobs into synchronous windows, so
  time series need no events at all. In practice the v0 poll therefore ends when **exports** move, after the
  2027-01-05 release.
- **EV-3: (a).** The desktop keeps showing v0 broadcasts (de-duplicated, as built) until then.
- **EV-4: (a).** The export-completion gap is closed by the exports work: the export-status read X2
  (`GET /api/v2/data/exports/{exportJobId}`, [`api-v2-exports-postprocessing-design.md`](api-v2-exports-postprocessing-design.md),
  PR #2489).

---

## 1. Today's behaviour

### 1.1 Where roles live, and which source is authoritative

Two sources of "special" status exist today. **The database is the only one that authorizes anything.**

| Source | What it holds | Who reads it | Authorizes |
|---|---|---|---|
| **`vc_specialusers`** (`SPECIAL`, `USERREF`, `USERDETAIL` free text; `SpecialUsersTable.java`) | per user key, any of `admins` (old value `special0`), `powerUsers` (`special1`), `publicationEditors` (`publication`), `vcellSupport` (`SpecialUser.SPECIAL_CLAIM.fromDatabase`) | v2 `AccessPolicy.isAdmin` (AP:295, query AP:570, 640); v1 usage report (`AdminRestService.java:29`); publication edits and the curator publish (`DbDriver.checkRolePermission` :256, `publishDirectly` :85); sched's power-user timeout override (`SimulationStateMachine.java:491-495`); sched's per-scan admin exemption (`RunRequestProcessor.java:261, 409, 533`; `SimulationDispatcherEngine.java:75, 101`); the legacy `vcellSupport` read path (`DatabasePolicySQL.java:309`); RPC B1 | **yes, everywhere** |
| **Auth0 roles claim** `vcellapi.cam.uchc.edu/roles` (`admin`, `curator`, `owner`) | in the Auth0 tokens | `CustomSecurityIdentityAugmentor` copies it into the Quarkus identity's roles (:39-68) and adds `user` to every token; webapp-ng's `AuthorizationService` reads it from the ID token (`isCurator`, `isAdmin`, `isOwner`); the request log labels a request `admin` from it (`RequestLogLine.java:67`); v1 `getMe` echoes it | **no**: every `@RolesAllowed("admin")` and `@RolesAllowed("curator")` in vcell-rest is commented out (`AdminResource.java:56`, `PublicationResource.java:73, 97, 174`); the only active one is `"user"` |

So the inventory's note on B1 ("partial: Auth0 roles claim") overstates it: the claim gates **UI only** (webapp-ng's
curator and admin menus), and it can disagree with the database. A curator in Auth0 but not in `publicationEditors`
sees the controls and gets `403` from the server; the reverse does not see them. Style §10.7 (D-19) already decided the
database is the single source and that the Auth0 roles "are mapped onto the database claims once and then no longer
used"; that last step has not happened, because webapp-ng has nothing else to read. `GET /api/v2/users/me` is that
thing.

Style §10.7 item 2 (a `SecurityIdentityAugmentor` loading database roles per request) is **not built**; v2 asks
`AccessPolicy.isAdmin` directly (`Callers.requireAdmin`), cached 60 s. This design does not need the augmentor.

### 1.2 RPC B1 `getSpecialUsers`

- **Answer**: `TreeMap<SPECIAL_CLAIM, TreeMap<User, String>>`, the whole table: for every claim, every user holding it
  (name and key) with the row's `USERDETAIL` text (`DbDriver.getSpecialUsers`, :1465-1491; no `WHERE` on the caller).
  Answered inside the api pod (`RpcRestlet.java:264-265`), not over JMS; not in the guest allowlist
  (`RpcGuestAllowlistTest`); in the RPC wire-compatibility gate (`RpcWireConfig.java:54`).
- **Callers: two, both in the desktop, both asking one question, "is the signed-in user a power user?"**
  - `SimulationWorkspace.runSimulations` (:817-831): a power user skips the desktop's own size, time-point and
    scan-count checks (`checkSimulationParameters`, :142-215). On any exception it returns without setting the flag,
    so the checks apply (fail closed).
  - `SolverTaskDescriptionAdvancedPanel` (:1124-1138): a power user gets the "timeout disabled" check box enabled.
    Exceptions are printed and the box stays disabled.
  - Both test `specialUsers.get(powerUsers).containsKey(loginUser)` (`User.UserNameComparator`, by name). Neither
    reads any other user, any other claim, or the detail text.
- **Not callers**: webapp-ng, pyvcell and VCell-AI (§1.4); vcell-admin's `JobAdmin` (:90) and every server check read
  the table in-process, not over RPC.
- **Server checks behind the UI.** sched honours the time-out override only for `powerUsers`
  (`SimulationStateMachine.java:491-495`), so the check box is a convenience, not the control. The scan-count limit is
  enforced by sched with an **admin** exemption, not a power-user one (`RunRequestProcessor.java:261, 409`): the desktop
  lets a power user past its scan-count check, sched then refuses; an admin who is not a power user is stopped by the
  desktop although sched would accept. That mismatch is today's, and is not changed here (ID-7).

### 1.3 v1 identity endpoints

| v1 | Answer | Notes |
|---|---|---|
| `GET /users/mappedUser` `getMappedUser` (UR:228-245) | `UserIdentityJSONSafe {mapped, userName, id, subject, insertDate}`; **`200 {mapped: false}`** for a login with no linked account; `409` when linked to several | `id` is the **identity row's** id (`vc_useridentity`), not the VCell user key; `insertDate` is a Java `Timestamp` string. `@RolesAllowed("user")`, so anonymous is `401` |
| `GET /users/me` `getMe` (UR:64-74) | `Identity {principal_name, roles, attributes, credentials}`: the Auth0 roles plus `user`, every identity attribute as `key=value` text, every credential's `toString()` | anonymous gets `principal_name: "anonymous"`. Its `attributes` include the augmentor's `rawtoken` and `permissions` (augmentor :41-42), so the answer repeats the caller's own token back to the caller |

### 1.4 Who calls what (all four clients)

| Client | `mappedUser` | v1 `me` | B1 | Auth0 roles claim | Account linking (`mapUser`, `newUser`, `unmapUser`, `requestRecoveryEmail`) |
|---|---|---|---|---|---|
| **desktop** | sign-in: `ClientLogin.java:142` polls `isVCellIdentityMapped` every 5 s until linked (VAC:463-499, reads `userName` only) | none | the two sites of §1.2 (via `LocalUserMetaDbServerMessaging.java:91`) | none | none |
| **webapp-ng** | `vcell-identity.component.ts:80`, `login-success.component.ts:28` (read `userName`) | none | none | `authorization.service.ts`: `isCurator` (nav bar, publication list and edit), `isAdmin` (nav bar, admin page); `isOwner` defined, never used | `vcell-identity.component.ts` (all four) |
| **pyvcell** (`main`, `28bf509`) | none (generated `UsersResourceApi` only; no hand-written call) | none | none | none | none |
| **VCell-AI** (`main`, `28a07df`) | `backend/app/services/vcell_identity_service.py:55`, passed through to `frontend/app/profile/page.tsx` (reads `mapped`, `userName`, `insertDate` as the "linked" date; `subject` declared, unused) | none | none | none (its own `/users/me/role` is its application role, Supabase, style §10.7 item 4) | `vcell_identity_service.py:77, 100, 127, 155` |

**The desktop's user key does not come from `mappedUser`.** A signed-in connection takes its `User` (name and key)
from the legacy token's answer (`RemoteProxyVCellConnectionFactory.java:211`, `getLegacyApiToken`). D-18 retires that
token with v0 (Phase 8). Until then the desktop cannot learn its own key from v2.

### 1.5 Events: what still uses v0 `/events`

After #2390 (D-25) and anonymous-access steps 3-6:

- **A session not signed in** reads no v0 `/events`: its heartbeat is the announcement poll, every 60 s
  (AMM:167-178, `AnnouncementPoll`).
- **A signed-in session** polls every 3 s: v0 `/events` (`clientServerManager.getMessageEvents()`, AMM:181) **and**
  `GET /api/v2/users/me/events` (AMM:184), merged by `V2EventSession.merge`. Of v0's events it keeps:

| v0 event | Still applied? | Why | v2 carrier |
|---|---|---|---|
| (the poll itself) | yes: **the heartbeat**; three failed polls in a row disconnect (AMM:223-227) | historical | none; a v2 poll failure is only logged (`V2EventSession`) |
| `SimJob` | **no**, dropped | v2 `simulation-job` events (sched, 3b), plus the facade's polling when none arrive | built |
| `ExportEvent` from the **legacy JMS export path** | yes | non-N5 exports still go over RPC D17 `makeRemoteFile` (`LocalDataSetControllerMessaging.java:462-475`); the data service's events reach the desktop only through v0. N5 exports' events come from the export pod's v2 writer | none for D17 (decided 2026-12-01: the legacy path gets no v2 writer, run-control §3.8) |
| `DataJob` | yes | background time series, statistics and kymographs over RPC D16 (`VCDataJobID.createVCDataJobID(…, true)`: `PDEDataViewer.java:1210, 2673, 3065, 3124`, `KymographPanel.java:2031`, `FieldViewerServer.java:324, 1439, 1501, 1573, 2093`) deliver their results only as v0 events | none (P5-18: `data-job` with the Phase 3 time-series port) |
| `Broadcast` | yes, de-duplicated with the v2 announcement by text within 2 min | the operator tool `tools/release/send-broadcast.sh` sends over JMS to v0 by default; _since 2026-12-11_ `--to v2` sets the v2 announcement and `--to both` sends one notice both ways (`tools/release/README.md`); 8.1 desktops read only v0 | `announcement` (built; `PUT /api/v2/admin/announcement`) |

**Stale text found** (not changed here): the plan's §9 events risk row and run-control §4.1's banner say guests "still
read v0 `/events` alone", and `V2EventSession`'s javadoc says the same; since anonymous-access steps 3-6 a session not
signed in reads only the announcement (AMM:167-178).

---

## 2. Endpoint

| Replaces | Endpoint | operationId | Tag |
|---|---|---|---|
| v1 `GET /users/mappedUser`, v1 `GET /users/me`, RPC B1 (the caller's part) | `GET /api/v2/users/me` | `getMyAccount` (v1 and v2 share one spec, and v1 already has `getMe`) | Users & accounts |

- **One endpoint.** `users/me` is the parent of the built `users/me/preferences` and `users/me/events`; it answers who
  the caller is and what VCell roles they hold. No list of other users (ID-2).
- **No `PUT`/`PATCH`.** Account linking is not part of this port (§8, ID-9).
- **Feature group** `users.me` in `GET /api/v2/capabilities` (for pyvcell and other clients; the desktop reads none,
  D-25).

---

## 3. DTO

```java
// org.vcell.api.dto.users
record MyAccount(boolean linked,                 // false: a login with no linked VCell account (200, ID-4)
                 String userId,                  // the VCell user key; null when not linked
                 String userName,                // null when not linked
                 List<VCellRole> roles,          // the caller's own claims, sorted; [] when none or not linked
                 OffsetDateTime linkedAt)        // vc_useridentity.insertDate; null when not linked
enum VCellRole { ADMIN("admin"), POWER_USER("power-user"), PUBLICATION_EDITOR("publication-editor"),
                 SUPPORT("support"), UNKNOWN("unknown") }
```

_Decided 2026-12-10 (lead architect, contract defaults CD-70): the four values are kept, `support` included (the
database claim it reads is `vcellSupport`)._

- **Names are the API's** (style §2.1): `userId`/`userName` as `SharedUser` and the documents design; roles as
  lowercase hyphenated enum values with `UNKNOWN` for values a client does not know (style §2.2 rule 1). The mapper
  (`vcell-api-mapping`, `MyAccountMapper`) is the only code that knows `SPECIAL_CLAIM`.
- **Dropped from `mappedUser`**: `id` (the identity row id: no reader, internal), `subject` (the caller's own token
  `sub`, which it already holds; no reader). `insertDate` becomes `linkedAt`, an ISO-8601 time (VCell-AI's only date
  field; style §2.2). ID-5.
- **Dropped from v1 `me`**: `principal_name`, Auth0 `roles`, `attributes`, `credentials`. None has a reader (§1.4).
- **Not carried**: `USERDETAIL` (free text about the grant; ID-2), email, other users.

---

## 4. Access, errors, caching

| Caller | Answer |
|---|---|
| anonymous | `401 not-authenticated` (`@Authenticated`; nothing to say about no one) |
| login with no linked account | **`200 {linked: false, roles: []}`** (ID-4) |
| linked user | `200` with key, name, roles, `linkedAt` |
| login linked to several users | `403 forbidden`, `Callers.LINKED_TO_SEVERAL_USERS` (v2's rule, #2321; v1 answered `409`) |
| admin | as a linked user: their own account only |

- **Roles** come from `vc_specialusers` through a new `AccessPolicy.rolesOf(User)`: the same `SPECIAL_CLAIMS` query as
  `isAdmin` (AP:570, one indexed read by `USERREF`), cached 60 s per caller like every `AccessPolicy` decision. An
  unknown claim value grants and shows nothing, as in `queryIsAdmin`. `isAdmin` stays the single admin check; this is
  a read for display, never used to authorize (ID-8). _As built (#2508):_ the identity lookup before it
  (`UserDbDriver.getUserIdentitiesFromSubjectAndIssuer`) and the whole-table read (`DbDriver.getSpecialUsers`) still
  throw on an unknown claim value, as they did before, so such a row makes every v2 call of that user (and the RPC
  B1 answer, and sched's read) fail with `500` rather than show nothing. Not changed here: the whole-table read is
  under sched, and making those parsers skip unknown values is a separate change. _Scheduled after Jan 5 (#2531;
  contract defaults CD-72)._
- **No token claim is read** for roles (style §10.7).
- `Cache-Control: no-cache` (`@NoCache`, as `users/me/preferences`; corrected from "no-store" as built in #2508).
  Revoking a role shows within 60 s.
- Errors: problem+json (style §9); `500 internal-error` if the mapping or the claims cannot be read.

---

## 5. Events: what remains, the gaps, the switch

### 5.1 What remains on v0, and what ends it

| Still on v0 | Ends when | Owner |
|---|---|---|
| the heartbeat | the v2 event poll becomes the heartbeat (EV-1) | this design, step 6 |
| `DataJob` events (D16 background) | background time series, statistics and kymographs move to v2; since TS-5 (decided 2026-12-09) they answer synchronously in time windows and need no events (§0, EV-2) | time-series group (plan Phase 3, [`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md)) |
| legacy JMS `ExportEvent`s (D17, non-N5) | non-N5 exports move to the v2 export resource, whose pod already writes `export-job` events | Export group (plan §4; Phase 6b area 4) |
| `Broadcast` | the old sender is retired, or kept for 8.1 only (EV-3) | operators, `RELEASING.md` |

So **v0 `/events` cannot be dropped by this design alone**; it ends with the last of D16 background and D17 (EV-2).
What this design can do now is make v0 a **side channel**, not the connection's lifeline.

### 5.2 Gaps

1. **Heartbeat on the wrong pod.** A signed-in desktop disconnects when the api pod (Restlet, OOM-prone, plan goal 5)
   fails three polls, although every feature it is using may be on vcell-rest. Its v2 event poll's failures do not
   count. EV-1.
2. **No v2 writer for data-job or legacy export events.** By decision (P5-18; run-control §3.8). EV-2.
3. **Two broadcast senders.** `send-broadcast.sh` reaches signed-in desktops of every version through v0; the v2
   announcement reaches master-line desktops, signed in or not. A signed-out master-line desktop never sees the v0
   broadcast. EV-3.
4. **Export completion has no v2 read** (#2390's known gap: a dropped `export-job` event means no download prompt). It
   belongs to the Export group's v2 export-status read (plan §4), not here; listed so it is not lost. EV-4.

### 5.3 The switch (desktop, `AsynchMessageManager` and `V2EventSession`)

1. **Now (step 6):** the v2 poll is the heartbeat for signed-in sessions: a failed `listMyEvents` counts toward the
   three-in-a-row reconnect, as the signed-out announcement poll already does. The v0 poll goes on in the same loop,
   its failures logged (at most once a minute) and not counted. An `IOException` from v0 no longer disconnects.
2. **When D16 background and D17 have both moved (step 8):** _(amended 2026-12-10: before the RC, per session, by
   the export and time-series switches; §0, EV-1)_ a signed-in session stops calling `getMessageEvents()`;
   `V2EventSession.merge` and the broadcast de-duplication go; `RemoteProxyRpcSender.getMessageEvents` and the
   `lastProcessedEventTimestamp` cursor are deleted. The desktop then makes no v0 request.
3. The server keeps v0 `/events` (and `send-broadcast.sh` keeps working) for 8.1 desktops until telemetry retires it
   (Phases 7-8).
   _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has
   no switch; v2 on every site._ vcell-api's v0 `/events` was removed in #2639; 8.1 desktops are refused.

_As built (EV-1, 2026-12-10), behind the desktop switch `vcell.desktop.eventsV2` (installer gate
`VCELL_EVENTS_V2_ENABLED`: on for `alpha` and `test`, off for `rel`; off is today's behaviour, the fallback):_

- **Points 1 and 2 together, with the switch on.** The signed-in heartbeat is the v2 poll: three reads of
  `listMyEvents` in a row with no answer or a `5xx` reconnect. A `4xx` is an answer: a lost sign-in (`401`) is left
  to the sign-in watch, as before, and does not start reconnecting. The events read before a failure in the same poll
  are still delivered. The v0
  poll is not dropped per switch but **per outstanding RPC** (`V0EventsOnDemand`, in `RemoteProxyRpcSender`): v0
  `/events` is read only while an RPC sent by this session waits for events that only v0 carries, namely
  - a D16 `getTimeSeriesValues` with a background `VCDataJobID`, while the call is in flight (its `DATA_PROGRESS`
    events, for the progress bar), and
  - a D17 `makeRemoteFile`, from the call until an `EXPORT_COMPLETE` or `EXPORT_FAILURE` for its dataset arrives,
    or 120 minutes pass with nothing heard about it. A failed call is waited for too, since a failure on the way back
    may come after the server queued the export. The reply names no export job, so the export is matched by dataset.
    If the same user exports the same dataset from two desktops at once, the first completion ends both waits
    (accepted; with the switch off both desktops saw both).

  Otherwise no `/api/v0/events` request is made. Only those events are delivered (not v0's job events or
  broadcasts). Starting a demand, v0's backlog (its cursor starts at 0 and v0 keeps a day) is read once and
  discarded. If that read fails, an export is not sent (the user sees an error and can try again: v0 `/events` and
  `/rpc` are the same api pod, and discarding later could discard the export's own completion); a background time
  series goes ahead, as its new job id cannot match an earlier event. While another demand is outstanding a new
  export does not skip (the cursor is current), so the final event of an earlier export of the same dataset that
  this session no longer follows (dropped after 120 min of silence, or started on another desktop) and that arrives
  within the same poll interval could end its wait (accepted, like the two-desktop case above). A poll's read is filtered under the same lock
  that registers an RPC, so an export registered after a read is never matched against it. On-demand v0 reads time
  out after 30 s (per read, not in total; they share the RPCs' connection pool) and are never made while holding
  the lock that registers an RPC needing no v0 events, so such an RPC never waits for one. A v0 failure is logged
  at most once a minute and never counted. With no v2 feed in a poll (no connection's controller), the poll is a
  failed heartbeat. This is fallback rule 5 of plan §5.1.1
  made exact: with the export and time-series switches on and no edge case that falls back to RPC (time-series
  design §6.3a), the session makes no v0 request; with either off, v0 is read only while such an RPC is outstanding,
  and also for the time-series switch's RPC edge cases with the switch on.
- **Correction to §1.5 and §5.1:** an RPC "background" time series does **not** deliver its result through v0.
  `getTimeSeriesValues` is a blocking RPC whose reply carries the result (`PDEDataViewer.TimeSeriesDataRetrievalTask`);
  its `DataJobEvent`s carry only `DATA_PROGRESS` for the progress dialog, whose `DATA_COMPLETE`/`DATA_FAILURE` cases
  are empty. Without v0, such a plot still completes; only its progress bar would not move.
- **Broadcasts**: with the switch on, a master-line desktop sees only the v2 announcement (EV-3's second command,
  `PUT /api/v2/admin/announcement`, is then required to reach it); `send-broadcast.sh` reaches 8.1 and switch-off
  desktops. _2026-12-11:_ `send-broadcast.sh --to both <site> "<text>"` sends both commands at once (v2 first, as a
  VCell administrator; `tools/release/README.md`, "Notices to desktops").
- **Signed out**: unchanged; the announcement alone every 60 s, no v0 (guests have had no v0 events since
  anonymous-access steps 3-6). **Sign-out and sign-in**: a connection for another user, or none, forgets the earlier
  user's outstanding demands; the v2 feed starts at the head for a new user, as before. **Cursor resync** (`410`,
  `invalid-cursor`): unchanged (`V2EventFeed`); a `410` is not a heartbeat failure.
- **Polling cadence**: unchanged, every 3 s signed in (the v2 poll already ran at that rate beside v0; the anonymous
  limiter does not apply to signed-in calls), so the switch removes the v0 request from each poll and adds none. The
  5 s settle window and the 30 s per-job progress interval of the v2 log are unchanged; sim progress already came
  from v2 only.
- No server change was needed.

---

## 6. The desktop facade switch (identity)

All in vcell-apiclient; no caller changes.

| Today | After |
|---|---|
| `VCellApiClient.mappedUserName` (VAC:480-492): v1 `getMappedUser().getUserName()` | `GET /api/v2/users/me`: `linked ? userName : null`; the sign-in poll (`ClientLogin.java:142`) is unchanged. `403` (several accounts) shows the problem's `detail` and stops the poll |
| connection `User` from the legacy token (`RemoteProxyVCellConnectionFactory.java:211`) | from `users/me` (`userName`, `userId`), ID-6; the legacy token is still requested while RPC lives, only for RPC |
| `LocalUserMetaDbServerMessaging.getSpecialUsers()` (:91), RPC B1 | the facade reads `users/me` and answers a map holding **only the caller**, under each claim it holds (detail `null`). Both callers test only the caller's membership (§1.2), so they behave as before. Javadoc on `UserMetaDbServer.getSpecialUsers` says it now holds only the caller. Read on each call (as RPC is), 15 s read timeout; a failure throws, which both callers already treat as "not a power user" |

- No RPC fallback (D-25). The two callers' fail-closed handling is the failure behaviour.
- Signed out: `users/me` is `401`; the facade does not call it without a token and answers an empty map, as both callers
  then do today (the RPC is refused locally).

_As built (step 3, 2026-12-10; plan §5.1.1 G8, G9), behind the desktop switch `vcell.desktop.identityV2` (installer gate
`VCELL_IDENTITY_V2_ENABLED`: on for `alpha` and `test`, off for `rel`; off is the fallback, B1 over RPC and the
legacy token at connect):_ `IdentityV2` in vcell-apiclient. Connecting reads `users/me` (15 s) for the user name and
key; a login that is not linked cannot connect (as the legacy-token request failed before). The legacy token is no
longer requested at connect: `VCellApiClient` requests it at the first RPC or v0 `/events` read of the connection and
keeps it for that connection (a reconnect or another user's sign-in drops it). Concurrent RPCs make one request
(its own lock, not the client's, so the sign-in methods on the Swing thread never wait for it; 30 s read timeout);
after a failure, requests fail at once for 60 s instead of asking again (a cancelled request, an interrupt, is not a
failure). With the events switch (`vcell.desktop.eventsV2`, EV-1) off, the v0 `/events` poll needs the token at once,
so it is requested at connect and its failure fails the connect, exactly as before (otherwise the session would show
connected, fail three polls and reconnect every few seconds). With the events switch on, a `bearerToken` failure fails
only the RPCs and v0 reads that need it, and the connection stays up (its heartbeat is the v2 poll). A session never
asks for it only if the events switch and every other group's switch are on too. `getSpecialUsers` answers as the table says. The sign-in poll's v1 `mappedUser` (row 1)
is **not** switched here: it is a v1 call, which the RPC-free goal allows, and it runs inside the pending sign-in's
own client; it moves with Phase 6b area 2. A separate switch from the events switch (`vcell.desktop.eventsV2`): the
two fail differently (a `users/me` failure stops every sign-in; an events failure only the event poll), so each needs
its own prod kill switch.

### 6.1 Other clients

- **webapp-ng**: `vcell-identity` and `login-success` read `users/me` (`linked`, `userName`); `AuthorizationService`
  derives `isCurator` from `publication-editor` and `isAdmin` from `admin` in `users/me`, cached for the page session
  and refreshed at login; `isOwner` is deleted (never used). Account linking stays on v1 (§8). ID-3.
- **VCell-AI**: its profile page reads `linked`, `userName`, `linkedAt` from v2 instead of v1 `mappedUser`, in its own
  repository, when it moves to v2 (D-18's note: "after vcell-ai moves to v2").
- **pyvcell**: nothing to change; it may add `users/me` (for example to print who is signed in) when it next
  regenerates.

---

## 7. Tests

- **Access matrix** (style §3.1, the `/users/me` row): anonymous `401`; unlinked `200 linked:false`; linked user with
  no claims, each single claim, all four; admin; a login linked to two users `403`; an unknown claim value in the table
  shows nothing. Each checked once against a deliberately broken implementation.
- **Roles from the database only**: a token carrying Auth0 `admin`/`curator` for a user with no rows answers
  `roles: []`; a row added or removed shows after the 60 s cache (the cache invalidated in the test).
- **Mapper round trip** (`MyAccountMapperTest`, Fast), old database values (`special0`, `special1`, `publication`)
  included.
- **Equivalence with RPC B1** for the caller: for every claim combination, the facade's map and the RPC's map agree on
  `get(claim).containsKey(caller)`.
- **Desktop**: the facade against a stub server (`users/me` success, `401`, `403`, timeout) for sign-in, the connection
  user and `getSpecialUsers`; `AsynchMessageManager`: a failing v2 poll counts toward reconnect, a failing v0 poll does
  not (step 6); negative controls recorded in the PR.
- Spec through Spectral and oasdiff; the three clients regenerated; `mvn compile test-compile -pl vcell-rest -am`.

---

## 8. The other v1 `/users/*` endpoints

| v1 | Callers | Here |
|---|---|---|
| `mappedUser` | desktop, webapp-ng, VCell-AI | replaced by `users/me`; v1 kept until telemetry (Phase 7) |
| `me` | none | **drop** (ID-9): no v2 equivalent beyond `users/me` |
| `mapUser`, `newUser` (`mapNewUser`), `unmapUser`, `requestRecoveryEmail`, `processMagicLink` | webapp-ng, VCell-AI; `processMagicLink` is opened from an email in a browser | **stay on v1** for now (ID-9); their v2 design is Phase 6b area 2's second half |
| `bearerToken`, `guestBearerToken`, `forgotLegacyPassword` | | drop, already decided (manifest) |

Why the account-linking group is not thin-ported now: none of it is desktop or RPC work (no v0 or RPC retirement
waits on it), and a thin port would copy shapes the v2 style rules out: `mapUser` answers a bare boolean (VCell-AI's
note: a wrong password and an already-linked login are indistinguishable), it takes a legacy password in a JSON body,
and `processMagicLink` performs the link on a `GET` and answers plain text.

**`processMagicLink`'s constraint** (manifest): `requestRecoveryEmail` writes the URL
`<this host>/api/v1/users/processMagicLink?magic=<jwt>` (UR:136-143) into an email, and the token is valid 24 h
(`JWTUtils.MAGIC_LINK_DURATION_SECONDS`, :57). So retiring the v1 route takes, in order: a new link target (a v2 route
or a webapp-ng page that calls one), then the v1 route kept at least 24 h after the last email that named it. Until
area 2's second half is designed, v1 keeps it.

---

## 9. Release and telemetry

- `users/me` and the identity facade are small and low risk; aimed at the Jan 5, 2027 master-line release without
  holding it (as NS-6). If they miss the release-candidate cut (about Dec 29), the desktop keeps RPC B1 and v1
  `mappedUser`, which stay wire-compatible (`rpc-wire-compatibility.md`), and they follow
  in a patch.
  _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has
  no switch; v2 on every site._
- The RPC telemetry (Phase 0, #2254) counts B1 by client version; the per-request log line (style §7.1) counts v1
  `mappedUser` and `me` by client, for their retirement (Phase 7).

---

## 10. Build steps

Each one PR.

1. **Server.** `MyAccount`, `VCellRole` (vcell-api-dto), `MyAccountMapper` (vcell-api-mapping),
   `AccessPolicy.rolesOf`, `MyAccountResource` (`GET /api/v2/users/me`) in `org.vcell.restq.v2.users`; `users.me` in
   capabilities; §7's server tests; v1 `getMe` removed (ID-9); spec and the three clients regenerated. **Built in
   #2508.**
2. **RPC B1 narrowed** (ID-3, decided): `RpcRestlet` answers B1 with the caller's own entries only (same type,
   wire-compatible), so released desktops behave the same. **Built in #2508** in the RPC handler
   (`RestDatabaseService.getSpecialUsers`, which `RpcRestlet` calls), filtering by user key; `DatabaseServerImpl` and
   sched are unchanged.
3. **Desktop identity facade** (§6): sign-in, connection user (ID-6), `getSpecialUsers`. _Built behind `vcell.desktop.identityV2` (§6, as built); the sign-in poll stays on v1._
4. **webapp-ng** (§6.1): `users/me` for the identity pages and the role gates.
5. **Auth0 roles unread** (ID-3): the augmentor stops copying `vcellapi.cam.uchc.edu/roles` into the identity (it keeps
   `user` until §10.7 item 2 is built); `RequestLogLine` labels `admin` from `AccessPolicy.isAdmin` or drops the label.
   (v1 `getMe` is removed in step 1, ID-9.) After this, nothing in VCell reads the Auth0 roles claim.
6. **Events heartbeat on v2** (§5.3 point 1, EV-1). _Before the RC (2026-12-10)._
7. VCell-AI, in its repository, when it moves to v2.
8. **v0 poll removed** (§5.3 point 2, EV-2): after the time-series and Export groups' desktop switches. _Amended 2026-12-10:_ before the RC, polling v0
   only while either of those switches is off (§0, EV-1). Step 3 (the identity facade, ID-6 and B1) is also needed for
   the RPC-free goal and had no owner on 2026-12-10 (plan §5.1.1, G8 and G9).

~~The RPC B1 handler and v0 `/events` stay on the server, wire-compatible, until telemetry retires them (D-24, Phases
7-8).~~
_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._ The B1 handler and v0 `/events` were removed in #2639.

---

## 11. Questions (as asked 2026-12-07; decided 2026-12-09, see §0)

| # | Question | Options | Recommendation |
|---|---|---|---|
| ID-1 | Do the caller's own roles come with `users/me`? | (a) yes, a `roles` list on `users/me`; (b) a separate `GET /api/v2/users/me/roles`; (c) no roles: clients learn from `403`s | **(a)**: what style §10.7 item 3 and D-21 already say; one read serves the desktop's two checks, webapp-ng's two gates and VCell-AI. (c) leaves webapp-ng on the Auth0 claim, which disagrees with the database |
| ID-2 | Does any caller need the full special-users list? | (a) no v2 list (B1 not ported, D-21); (b) an admin-only `GET /api/v2/admin/special-users` without the detail column; (c) a list for every signed-in user (B1's shape) | **(a)**: no caller of the full map exists (§1.2, §1.4: both desktop sites ask only about the caller; vcell-admin and the server read the table in-process). A list would publish user names and the free-text detail column for no reader. (b) is additive if an admin tool ever needs it |
| ID-3 | The claim sources: RPC B1's answer, and the Auth0 roles | (a) narrow B1's RPC answer to the caller's own entries now, and once webapp-ng reads `users/me`, stop copying the Auth0 roles claim into the identity (steps 2, 5); (b) leave both until RPC and v1 retire | **(a)**: B1's two callers read only the caller's entry, so the narrowed answer changes nothing for any released desktop (8.1 included) and is wire-compatible; after step 5 the database is the only role source anywhere in VCell, as D-19 decided, and no future `@RolesAllowed("admin")` can trust a token claim by accident. The Auth0 Action that adds the claim can then be removed by whoever owns the tenant |
| ID-4 | A login with no linked account | (a) `200 {linked: false}`; (b) `403 account-not-linked`, as the `/users/me/...` sub-resources | **(a)**: the same semantics as `mappedUser`, which all three callers branch on (the desktop's sign-in poll, webapp-ng, VCell-AI's "an unlinked caller is not an error"); "not linked yet" is the answer to the question, not a refusal. Anonymous stays `401` |
| ID-5 | Which identity fields | (a) `linked`, `userId` (user key), `userName`, `roles`, `linkedAt`; drop the identity row `id` and `subject`; (b) carry all of `mappedUser`'s fields renamed | **(a)**: `id` and `subject` have no reader (§1.4); the user key is what the desktop lacks (ID-6) |
| ID-6 | The desktop's own user key | (a) from `users/me` when the identity facade ships; (b) from the legacy token until Phase 8 | **(a)**: decouples the desktop's identity from the RPC token, so retiring `getLegacyApiToken` (D-18) needs no further desktop change; the token is then only RPC's credential |
| ID-7 | The desktop's power-user checks vs sched's admin exemption (§1.2) | (a) keep exactly (power users skip the desktop's limits; thin, no redesign); (b) align the desktop with sched (admins skip the scan-count check, power users do not) | **(a)** here, and a separate issue for (b): changing which limits apply to whom is behaviour, and sched's dispatch rules are under the sched review gate |
| ID-8 | Where roles are read on the server | (a) `AccessPolicy.rolesOf` beside `isAdmin` (same query, 60 s cache), display only; (b) build style §10.7 item 2's augmentor now and read roles from the identity | **(a)**: no new authorization path and nothing in `isAdmin` changes; the augmentor is a separate decision that `users/me` does not need |
| ID-9 | The other v1 `/users/*` endpoints | (a) v1 `me` dropped (no caller; its token echo removed from v1 now); account linking and `processMagicLink` stay on v1 until Phase 6b area 2's second half is designed, the magic link moving its emailed URL first; (b) thin-port the linking endpoints now | **(a)**: no v0/RPC retirement waits on linking, its callers are web UIs, and a thin port would copy shapes v2 does not allow (a bare boolean, a password in a body, a state-changing `GET`) |
| EV-1 | The signed-in desktop's heartbeat | (a) the v2 events poll, now; v0 failures only logged; (b) v0 until the v0 poll ends | **(a)**: the session's run control, status and events are on vcell-rest; a failing api pod should not disconnect it. Accepted gap: if the api pod dies between a D16 background or D17 request and its result, that result does not arrive (the request itself, also on the api pod, fails visibly) |
| EV-2 | When the v0 poll ends | (a) when D16 background and D17 have moved to v2 (their own `data-job` and `export-job` events); (b) now, with new writers in the data service for data-job and legacy export events into `vc_eventlog`; (c) poll v0 only while a data job or legacy export is outstanding | **(a)**: thin, and P5-18 and the 2026-12-01 export decision already chose not to write the legacy paths. (b) is new work on a path that is being retired; (c) adds state for little gain once EV-1 is done |
| EV-3 | Broadcasts | (a) the desktop keeps showing v0 broadcasts (de-duplicated, as built) until the v0 poll ends; operators send a notice for every desktop both ways (`send-broadcast.sh` for 8.1, `PUT /api/v2/admin/announcement` for master-line, signed out included); (b) master-line desktops ignore v0 broadcasts now | **(a)**: no change to built code; `RELEASING.md`'s notice row gains the second command. (b) would hide a notice sent only the old way |
| EV-4 | The export-completion gap (#2390) | (a) stays with the Export group's v2 export-status read (plan §4); (b) designed here | **(a)**: it is an export read, and it closes the gap for N5 exports too |
