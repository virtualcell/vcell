# Migrating `/api/v0` (RPC and legacy resources) to `/api/v1`: plan

> **Decided 2026-11-27: the target is `/api/v2`,** not `/api/v1` (style guide §6). Wherever this document
> says "v1" for new endpoints, read "v2". _Revised 2026-11-30:_ `/api/v1` gets no new endpoints, but may
> change during the dev-only transition where that makes the move simpler (style §6.2).
> All of this initiative's documents are listed in [`api-v2-migration-manifest.md`](api-v2-migration-manifest.md). The style guide is
> [`api-style-guide.md`](api-style-guide.md).

Status: **in progress**, updated 2026-12-16. Decisions are recorded where they are made: their status in §3.0,
the rules in the style guide, the release plan in §5.1. Anything marked **PROPOSED** is still open.
Inventory and evidence:
[`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md) (section numbers below like "inv §3.1" refer
to it). The time-series plan, cited below as "time-series plan", is
[`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md).

**Ground rule from the lead architect:** new `/api/v2` endpoints are designed and agreed with him
before any is built. So this plan:

- leaves conventions to the style guide, which records each as it is decided. Endpoint shapes here are
  candidates, marked **PROPOSED — needs agreement**;
- collects every design decision the migration depends on in §3, as open questions with options;
- puts the design-agreement step (Phase 1) before any endpoint work.

---

## 1. Goals and non-goals

**Goals**

1. Every capability the desktop reaches through `/api/v0/rpc` (44 live methods, inv §3.4) is
   available from `/api/v1`, in a form usable by the desktop, webapp-ng, pyvcell and a hosted 3D
   field viewer, not only the desktop.
2. No Java serialization crosses the public network. Domain objects are translated at the API
   boundary into dedicated, documented DTOs (the VCInfoContainer lesson, inv §6).
3. The desktop stops using `/api/v0` (`/rpc`, `/events`, `/swversion`) in a released client.
4. `/api/v0` can be switched off on evidence (telemetry), with its public URLs either redirected
   or retired deliberately.
5. The `api` pod (Restlet) and its in-pod services (`HealthService`, `RestEventService`,
   `AdminService`) are rehomed or retired, removing one service image and one OOM-prone pod.

**Non-goals**

- Reproducing the RPC shape over HTTP (a generic "invoke method X" endpoint). That would keep the
  coupling this migration exists to remove.
- Redesigning the backend services (data, db, sched) beyond what the API needs. Where the plan needs
  a backend change (e.g. a new way for vcell-rest to reach the data service), it is called out as a
  decision, not assumed.
- Porting the testing framework (B5, B16, B17) or B15: delayed indefinitely or discarded (D-21, amended
  2026-12-01); their data is retained. _Amended 2026-12-10 (lead architect):_ its desktop UI is removed for the
  Jan 5, 2027 release; its tables and server handlers stay (D-21, §5.1.1).
- Moving ActiveMQ Classic machinery forward. Per `docs/MESSAGING.md`, Artemis is the destination.

---

## 2. Where things stand (short)

- v1 already covers model/geometry/image CRUD, the model lists, field data, N5 export, parameter
  estimation, publications, users. The desktop moved those off RPC in 2025–2026.
- Now on `/api/v2` (2026-12-02), with no RPC fallback and no capability check (D-25; #2390): preferences (B11,
  B23; the pilot, #2275; a guest's preferences are local), simulation dispatch and status (Phase 5, desktop 8a/8b,
  with v2 events and the announcement), document sharing, curation, references and document geometries (Phase 4,
  desktop step 7), and dataset metadata (Phase 3, `data.dataset-info`; no desktop switch yet).
- Also on `/api/v2` for the desktop since 2026-12-04: field values, the mesh and particles, with dataset metadata
  (#2428: field values step 9 and dataset-metadata step 7; D1, D2, D3, D5, D13, D14, D15, D24), and field data
  (#2439, step 10). The 3D viewer's data (VTU, FEniCSx bundles, Chombo meshes) has its v2 endpoints (#2484) and a
  desktop switch that merged off by default (#2504, `vcell.desktop.dataV2.viewerData`).
- ~~Still RPC-only: the other simulation-data reads (time series, exports, post-processing, non-spatial results and the
  rest of the 23; their designs are decided, §5 Phase 3), the species/reaction dictionary, the testing framework and
  the simulation document (B15), the last three deferred (Phase 4).~~ _Updated 2026-12-16:_ each of those groups now
  has a v2 desktop path behind its own switch, and RPC is the switch's off position (§5.1.1): non-spatial results
  (#2521), time series (#2528, #2553), post-processing (#2554), exports (#2574: tables and volumes; images and
  animations still go to RPC, N5 stays on v1), the species/reaction dictionary (#2556) and identity (#2560). With every
  switch on, the desktop still reaches RPC only for the cases §5.1.1 lists under G2, G5 and G7. The testing
  framework's desktop UI is removed (#2551), and B15 with it.
- Still v0-only and used by the desktop: `/events`, `/contactus` (error reports, `ErrorUtils`). `/swversion` left the
  desktop with `GET /api/v2/version` (D-16, decision C; #2402); it stays on the server for older clients. _Decided
  2026-12-10 (lead architect, contract-defaults sheet CD-118):_ error reports get a v2 destination,
  `POST /api/v2/support/error-reports` (public, feature group `support.error-reports`), the same report mailed to VCell
  support as `/contactus` mails it; the desktop moves to it behind a per-site installer gate once the endpoint has
  shipped on dev, and `/contactus` stays on the server for released desktops until Phase 8.
  _Updated 2026-12-16:_ both have v2 desktop paths behind switches. Events: the v2 poll is the heartbeat (EV-1,
  #2552), and v0 `/events` is read only while an RPC export or RPC background time series is outstanding. Error
  reports: `POST /api/v2/support/error-reports` (#2546), accepted with `202` since the sender fix (#2596).
- _Goal set 2026-12-10 (lead architect):_ the Jan 5, 2027 master-line desktop makes no `/api/v0` call, RPC included;
  RPC remains only as a group's fallback (§5.1.1, with the audit of every remaining call site).
- v0-only and used by the public / monitoring: model pages and downloads (SBML/OMEX/BNGL/diagram
  have no working v1 equivalent), `/simdata`, `/health`, `/admin/*`.
- vcell-rest cannot reach the RPC queues today (AMQP to Artemis only; RPC queues are on ActiveMQ
  Classic).

---

## 3. Design patterns & quality requirements to agree on

**These are open questions awaiting the lead architect's decisions.** Options are listed to make
the trade-offs visible, not to recommend; where an option is marked "(today)" it is what existing
v1 endpoints do (inv §5.1). The intent is that the agreed answers become a short API style guide
(Phase 1 deliverable) that every new endpoint is reviewed against.

### 3.0 Decision status (2026-12-09)

| D | Status | Where |
|---|---|---|
| D-1 | decided; existing v1 endpoints are not restyled, they get v2 equivalents | style §1.1, §1.4, §6.2 |
| D-2 | decided | §3.1 below |
| D-3 | partly: query shape decided; batch caps open with D-10 | style §1.2, §1.3 |
| D-4 | partly: time statistics client-side (TS §3); series, kymographs and region statistics server-side, grid and particle striding client-side (HV-1–HV-4, FM-7) | time-series plan §3; hosted viewer design; field values and mesh design |
| D-5 | decided | style §2.1 |
| D-6 | decided: bulk data is binary. The wire format is an API-layer choice and can be renegotiated; solver output formats do not change, except behind a server-side translation layer. Format decided 2026-12-01 with the first numeric endpoint: **Arrow IPC stream** (`application/vnd.apache.arrow.stream`, HTTP `gzip`) | style §2.3–2.5; field values and mesh design FM-1 |
| D-7 | decided 2026-12-01: a **VCell mesh record**, `Mesh` JSON (structure, regions) plus per-element tables in Arrow or JSON, keyed by `meshId`; body-fitted meshes add an `unstructured` kind (hosted viewer design HV-5) | field values and mesh design FM-3 |
| D-8 | decided for documents 2026-12-06 (lead architect): VCML is `application/xml`, also accepting `text/xml`, gzip both ways | documents design §4.2, Q-9 |
| D-9 | decided: saved functions by name; unsaved expressions only in the `POST` form | time-series plan §4 |
| D-10 | **decided 2026-12-10 (lead architect, contract defaults CD-104, CD-106):** v2's default request-body cap is the framework's 20 MB (`413 request-too-large`); endpoints may set smaller caps; JSON over a threshold gets `413 too-large`; every size or work cap answers `413`, and `400 too-many` is only for counts inside a request of valid size | style §2.4, §9.2 |
| D-11 | decided 2026-11-30: `limit` + opaque keyset `cursor`, answering `{items, nextCursor}`; the event log polls with `after` | style §1.2, §8.3; run-control design §2.6 |
| D-12 | partly: background work is a job resource. _2026-12-09:_ per feature for exports (a `vc_exportjob` record and the export-status read, exports design EX-3); time series are synchronous within per-request caps, with no job and no `data-job` events (time-series design TS-5). _Decided 2026-12-10 (lead architect, CD-105):_ jobs are per feature in v2, final; there is no generic job resource, so the exports job shape (`ExportJob`, exports design §4.2) is final | style §1.3; exports design §4.4; time-series design §0 |
| D-13 | decided 2026-11-28: cursor polling over a persisted event log | §3.3 below |
| D-14 | decided (RFC 9457) | style §9 |
| D-15 | decided (additive within a version; `/api/v2` is the break) | style §6 |
| D-16 | decided 2026-11-30; _confirmed 2026-12-10 (lead architect, CD-101): no longer overturnable; its 16 feature-group names are decided too (CD-102), and the anonymous-access design's AA-8 (`anonymousReads`) is dropped, not built:_ one `GET /api/v2/capabilities` endpoint, built before the first desktop step that needs it. **Built** 2026-11-30 (#2297); the desktop reads it once per session (run-control 8a/8b; Phase 4 step 7). _Superseded for the desktop 2026-12-02 (D-25):_ the desktop no longer checks it; it stays for pyvcell and the hosted viewer. _2026-12-03 (decision C):_ `GET /api/v2/version` for current clients, v0 `/swversion` kept permanently, forced update below a per-site minimum (`426 client-too-old`); **built** (#2402: the endpoint, the `426` filter, the desktop's check at connect and its refusal of an older server) | D-16 below |
| D-17 | decided | style §1.4, §5 |
| D-18 | partly decided 2026-12-02: anonymous access for public data; the guest account `vcellguest` and its guest token retired, through [`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md) (all defaults accepted, PR #2387); _decided 2026-12-05 (lead architect):_ the signed-in legacy token (`/users/bearerToken`) gets no v2 equivalent; it retires with v0 in Phase 8 (#1979), after vcell-ai moves to v2. D-18 is fully decided | style §10.3; anonymous-access design |
| D-19 | decided; roles come from VCell's database | style §10 |
| D-20 | **decided 2026-12-03 (lead architect):** [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md) D20-1 to D20-16: dedicated data pods (stage B), an ingress guard on the data route, a per-pod limiter for anonymous callers (no token, or no linked VCell account), anonymous shares of the data budgets; the dev trial gates the release (_that gate closed 2026-12-05, lead architect; D-20 design §4.1.3_); prod's `VCELL_API_DATA_ANONYMOUS=true` in the cutover change. _Before:_ a Phase 3 build step (limits and quotas for anonymous reads), ahead of the hosted viewer's anonymous-read step; a prerequisite for anonymous data reads on prod. _2026-12-03 (lead architect, `RELEASING.md` item 13):_ D-20 and field values steps 7–10 are prerequisites of the master-line release, for anonymous result viewing at parity with 8.1 guests. | style §8.3–8.4; Phase 3 below; anonymous limits design |
| D-21 | decided 2026-11-28; _amended 2026-12-10 (lead architect): the testing framework's desktop UI is removed, the dictionary gets a thin v2 port before the RC_ | §3.5 below; §5.1.1 |
| D-22 | decided 2026-11-28: API areas, one image configured at run time | §3.5 below |
| D-23 | decided | style §3 |
| D-24 | decided 2026-11-28 | §3.6 below |
| D-25 | decided 2026-12-02 (lead architect): **the desktop has no RPC fallback.** No per-call fallback (transport errors, `5xx`, `401`; every session, signed in or not), and no capability check per feature group: the desktop uses v2 for every feature that has a v2 endpoint. Supersedes the RPC-fallback part of D-24 and of §5.1 rule 3, §6 and §9. pyvcell keeps its own capability check; the capabilities endpoint (D-16) stays on the server. Point 2 clarified 2026-12-03 (per-group desktop switches); point 8 added 2026-12-10 (RPC only as a group's fallback; the RPC-free Jan 5 goal, §5.1.1) | D-25 below the table |
| D-26 | **decided 2026-12-18 (lead architect): the RC has no RPC, client or server.** Supersedes the per-group fallback and its switches (§5.1.1 fallback rule, D-25 point 8), and the Dec 22–26 prod-switch decision, which becomes moot. Nothing reachable only through RPC ships in the RC: there is no functional untested code beyond the RC. Sched's `simReq` consumer is deleted too (lead architect's explicit ruling, 2026-12-19, as sched requires) | §5.1.2 |
| D-27 | **decided 2026-12-21 (lead architect): vcell-api is removed before the RC, not in January.** The `vcell-api` module, its Restlet jars (#2261) and the service image's `api` role are deleted; no site runs an `api` deployment from the RC on. `/api/v0/` and `/swversion` are served by **`rest-v0`**, a second deployment of the vcell-rest image (the v0 port, #2658), kept apart from `rest` so v0 load (model conversions, diagrams, simulation details) can't take down the main API: **prod 3 replicas at 4000Mi**, the same as `api` had; `/health`'s canary runs there. The unreachable `Local*` server classes stay until January (they touch `SimulationControllerImpl`, next to sched). Prod's 8.1 vcell-api runs until the Jan 5 cutover | §5.1.2, Phase 8 |
| D-28 | **decided 2026-12-21 (lead architect): sched and submit's int broker traffic moves to Artemis, default on in the RC.** The `simJob` queue, and what sched publishes over the same connection (`clientStatus`, its stop messages on `serviceControl`), go to `artemismq` instead of ActiveMQ Classic `activemqint`. One setting, `vcell.jms.int.broker` (`VCELL_JMS_INT_BROKER`): `artemis` (default) or `activemq` to roll back without a rebuild (`InternalBroker`). Only which broker the int connection is built on changes: no change to sched's state machine, dispatch, stop handling or what it sends (removing `clientStatus` publishing stays January's). sched and submit roll out together; after the rollout `activemqint`'s `simJob` queue must be empty (a stranded job stays `DISPATCHED`). `activemqint` is deleted from vcell-fluxcd after a dev soak. `activemqsim` (worker events from the solvers) is unchanged. See `docs/MESSAGING.md` §2a | §5.1.2 |

**Contract-defaults rulings (2026-12-10, lead architect).** The ruling sheet
`api-v2-contract-defaults.md` ([PR #2537](https://github.com/virtualcell/vcell/pull/2537), open; not on master) listed 119 values picked by builders and
never ruled. Ruled on 2026-12-10, each as the sheet recommended unless noted:
- **Changed in code** (PR #2543): CD-8 (`VariableKind` sends `post-processing`), CD-106 (an `errors[].code`
  catalogue in `FieldError`; every size or work cap answers `413`: CD-12's work limit and the 3D viewer's JSON row cap
  `413 too-large`, CD-30's and the field-values query's body caps `413 request-too-large`, CD-42's unreachable `400`
  now `413 too-large`, reachable only if a site lowers `json-max-values`; the two `413` types kept apart, since they
  mean different things), CD-107 (`info.version` `2.0.0`, style §6.1's scheme; no
  placeholder terms), CD-108 (the ten tag names kept, declared in style §5.1's order), CD-109 (no numbers in the
  anonymous `429` text), CD-14 (2) (a Chombo function is missing, not NaN, outside its domain), and the spec text of
  CD-1, CD-7, CD-10, CD-68, CD-84 and CD-89.
- **Confirmed as built or designed:** CD-82 (run-control §6.1, P5-1 to P5-23), CD-85 (the server-sent `unknown` of the
  run enums, a style §2.2 exception), CD-75 to CD-77 (the events contract), CD-101 and CD-102 (capabilities and its 16
  groups; AA-8 dropped), CD-44 (a moving-boundary job has one `meshId` for all times, so no `409 mesh-changed`), CD-50
  (the per-list page sizes), CD-54 (style §9.2's ETag rule), CD-58 (the scope rules), CD-104 (D-10), CD-105 (D-12),
  CD-119 (prod's OIDC application type `service` at the cutover, vcell-fluxcd #75), and every other row the sheet
  recommended **keep** (72 rows).
- **Recorded in designs not yet built:** CD-48 (post-processing P3's caps answer `413 request-too-large`), CD-51 (a
  signed-out caller's document list defaults to `latest=true`), CD-52 (`ApplicationSummary.mathType` an enum with
  `unknown`), CD-56 (a save waits 10 s for the row lock, as sharing does).
- **Ruled, built elsewhere:** CD-19 (#2544) and CD-118 (#2545; the desktop switch in draft #2546; the email's sender
  `"vcellserver" <the site's support address>`, lead architect 2026-12-13: the bare `vcellserver` of 2026-12-11, v0's,
  is refused by the Vert.x mail client, so no v2 report was delivered until the fix). CD-116 (2026-12-11): the anonymous byte share stays 96 MiB and the
  parity gap is accepted (D-20 design §3.3 and D20-6, `RELEASING.md` item 13). CD-93 (4 active exports a user,
  the 256 KB body cap, the `429` `reason` `active-exports`) is recorded in the exports design and built in #2569
  (`vcell.api.data.export-active-max=4`, `vcell.api.data.export-body-max-bytes`, reason `active-exports`).
- **Ruled later the same day** (records only): CD-46 (hosted viewer §4.1–4.2's limits superseded by the time-series
  design), CD-62 (old-constant math never "unchanged", intentionally), CD-65 (strict `If-Match` kept; no ingress
  compresses, prod checked), CD-78 (settle 5 s, retention 23 h 59 min, export progress ≤ every 10 s; the per-job
  progress interval waits for the event-volume measurement).
- **Still open:** CD-32, CD-39 and CD-45 (prod's switches, decided Dec 22–26, before the RC (D-25 point 8); they said "at the release candidate" until 2026-12-16), CD-79 (after Jan 5), CD-98 (documents step 9),
  CD-100 (the retention sweep, per site), CD-72 (scheduled after Jan 5, #2531), CD-78's per-job progress interval,
  and CD-48's Arrow form for P1. (The `change` rows CD-43 and CD-112 were done in #2538, `16d7eb2e46`.)
- **Ruled after review (2026-12-10):** CD-14 (2)'s conflation accepted (every NaN of a Chombo function is missing,
  stated in `FieldValues.values`); the function complexity limit (10,000 operations, 250 levels) answers
  `413 too-large` as a work cap; B4's one-row-over-the-reply refusal answers `413 too-large`.

**D-25. The desktop has no RPC fallback.** _Decided 2026-12-02 by the lead architect._

1. **No per-call fallback.** The desktop never retries a failed v2 call over RPC: not on transport errors, not on
   `5xx`, not on `401`. This applies to every session, signed in or not.
2. **No capability check.** The desktop no longer reads `GET /api/v2/capabilities` per feature group to choose
   between v2 and RPC. It uses v2 for every feature that has a v2 endpoint. _Clarified 2026-12-03 (lead architect):_
   a feature's desktop switch is a step of its group (with that group's gates, e.g. field values §7.4); until that
   step ships, its RPC path is the feature's only path, not a fallback.
3. **RPC remains only for features with no v2 endpoint yet,** as their only path, until their v2 group ships. That is
   not a fallback.
4. **Why.** Desktop installers ship in lockstep with the server version ([`RELEASING.md`](RELEASING.md); the
   clientgen image builds each site's installers in the same CD run as its server, §5.1), so a desktop never meets a
   server without its v2 endpoints. The safety net is traded for simplicity and for retiring the guest token.
5. **pyvcell** releases independently of the server, so it keeps its own capability check. This decision concerns
   the desktop only.
6. **The capabilities endpoint stays on the server** (D-16), for other clients such as pyvcell and the hosted viewer.
7. _Added 2026-12-09 (lead architect):_ a group's desktop switch may merge default-off and be enabled per site by an
   installer gate; prod's setting is decided by the lead architect at each release candidate.
8. _Added 2026-12-10 (lead architect):_ the Jan 5, 2027 desktop makes no `/api/v0` call (§5.1.1). A group's RPC (or v0)
   path past Jan 5 is only its **fallback**: the off position of that group's desktop switch, kept while the group's v2
   path is not ready. For the Jan 5 release, prod's settings are decided Dec 22–26, before the RC. This is still not a
   per-call fallback (point 1): a switch chooses the path for the whole group, before any call.

It supersedes the RPC-fallback and capability-check rules written in the designs (preferences pilot, Phase 2;
run-control §4.1, steps 8a and 8b; database families §4.1; dataset metadata §5.1; field values and mesh §6.1) and in
§3.6 (D-24), §5.1 rule 3, §6 and §9 below. The desktop code built to those rules is changed in #2390. It also
supersedes AA-13 of the anonymous-access design (decided 2026-12-02), which asked for the same rule for sessions not
signed in only, and leaves the desktop no use for that proposal's AA-8 (`anonymousReads`); the manifest records both.

**Thin v2.** _Decided 2026-12-06 (lead architect)._ The remaining RPC groups move to `/api/v2` as **thin v2** ports:
one endpoint per RPC method (or small family of methods), with the same semantics; Java serialization replaced by
explicit DTOs; v2 conventions (`AccessPolicy`, problem+json, the D-20 limits, size caps, gzip); the desktop switched
behind its existing interfaces by a facade, behind flags; **no redesign** of the resource model and no new features.
The designs written to it are the 3D viewer data, non-spatial results, time series, exports and post-processing, and
identity and events designs (§4, Phase 3).
_2026-12-12 (lead architect):_ the `/api/v2` operations that are RPC-shaped ports are **transitional**: temporary, not
the final shape of the API, never copied or extended (style guide §0). Which ones are transitional is the Spectral allowlist
that §0 names; replacing them is post-cutover work (§5.1.1).

### 3.1 Resource modelling and URLs

**D-1. URL style.** Options: (a) resource nouns, HTTP methods carry the verb
(`POST /simulations/{id}/runs`, `DELETE …`); (b) nouns plus explicit action sub-resources where an
operation is not CRUD (`POST /simulations/{id}:start` or `/simulations/{id}/start`); (c) today's
mixed style (`/startSimulation`, `/fieldData/delete/{id}`). Sub-questions: plural vs singular;
casing (lowerCamel today, `Simulation` capitalized); whether to fix existing inconsistencies as part
of this work or leave existing endpoints alone.

**D-2. Identifiers.** _Decided 2026-11-27:_ simulation results are addressed by the **requested
simulation**, `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/…` (the data area, D-22); the server resolves where the data
is stored (`parentSimRef`, owner directory), and access follows the reachability rule (style guide
§10.4). Field data has the same sub-resources under `/api/v2/data/field-data/{fieldDataId}/…`. Merged
(comparison) datasets are not a URL resource: clients read each dataset; a server-side comparison, if
ever needed, is a `POST` query naming several datasets. Results carry an `ETag` from the version of the
results that answered (re-running a simulation replaces its results under the same id).
_Amended 2026-11-29 (Q-1 of the dataset-metadata design, answer A):_ a data URL may also name the
simulation that **holds** the results (the parent), not only the requested one. Its results are readable
when the caller can read a document version that links it or any simulation whose `parentSimRef` is it and
that has the same owner (refined 2026-11-30) (style guide §10.4; [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) DM-3).
_Original question:_ a simulation dataset is identified today by sim key + owner + job index
(`VCSimulationDataIdentifier`), and field data / merged data by other identifier types. Options:
(a) `/simulations/{simKey}/jobs/{jobIndex}/…` with owner always resolved server-side; (b) an opaque
dataset id; (c) separate resource families per identifier type (sim results, field data, merged).
Also: should path parameter names be uniform (`{id}` everywhere vs `{bioModelID}`)?

**D-3. Granularity.** Many RPCs are batch-shaped (status for N sims, N bundle files per call, samples
for N points). Options: (a) per-item endpoints only; (b) batch endpoints where a measured fan-out
cost exists (FEniCSx went from 201 calls to 8, inv §7); (c) both. If batch: request shape (repeated
query params vs POST body for reads), and caps.

**D-4. Where computation lives.** Some RPCs return raw data, others do server-side work (time-series
extraction, line scans, FEniCSx locate/sample, post-processing operations). Options per family: keep
server-side compute behind the API, or ship raw data and compute client-side. Applies strongly to
the field viewer (§7).

### 3.2 Representations

**D-5. DTO policy.** Options: (a) dedicated DTO records for every request/response, never a domain
class, with a DB-free round-trip test per DTO (the VCInfoContainer direction, inv §6); (b) allow
domain-shaped records where they already serialize cleanly (today: `SimulationStatusPersistentRecord`,
`ExportEvent`). Sub-questions: naming suffix (`*Rep`, `*Summary`, `*Record`, `*Dto`); where DTOs live
(nested in resources vs `handlers/dto`); where the DTO ↔ domain transformers live on the client
(`DtoModelTransforms`) and on the server.

**D-6. Numeric and binary payloads.** _Decided 2026-11-27: JSON for metadata and small results; bulk arrays in a binary format chosen in the pilot against the requirements in the style guide §2.4 (candidates: Zarr/N5, Arrow IPC, raw float64 + header); missing values separate from numbers; non-finite values as the strings `"NaN"`/`"Infinity"`/`"-Infinity"` in JSON (§2.3). Format decided 2026-12-01: Arrow IPC stream, `application/vnd.apache.arrow.stream`, no Arrow buffer compression, HTTP `gzip`; JSON by `Accept` up to 100,000 values, then `413` ([`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md) FM-1, FM-2)._ Simulation data is large arrays of doubles. Options:
(a) JSON arrays (simple, big, slow to parse); (b) `application/octet-stream` raw little-endian
float64 with metadata in headers or a sibling JSON call; (c) a container format with metadata
(zarr/N5 chunks — the export path and pyvcell already use N5/zarr; HDF5; Arrow IPC; CBOR/MessagePack);
(d) mixed: JSON metadata + binary blocks. Sub-questions: compression (HTTP `Content-Encoding` vs
format-internal), endianness, NaN/Infinity (JSON cannot carry them; the event stream already had an
Infinity bug, memory: #1837/#1838), `Range` requests.

**D-7. Mesh and geometry representation.** _Decided 2026-12-01: (a), a VCell mesh record: `Mesh` JSON (structure, regions) plus per-element tables (Arrow or JSON), keyed by `meshId`, which rebuilds `CartesianMesh` exactly for the desktop ([`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md) FM-3); body-fitted meshes (FEniCSx, MovingBoundary, Chombo) add an `unstructured` kind of points and cells tables ([`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) HV-5). VTU stays on RPC for now (FM-9, HV-7)._ _Amended 2026-12-06: "VTU stays on RPC" is superseded for the desktop by [`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md) (decided 2026-12-06); the RPC methods stay in the wire-compatibility gate._ `CartesianMesh`, VTU containers and FEniCSx meshes are
rich domain objects. Options: (a) a VCell-specific JSON/binary mesh DTO; (b) standard formats (VTU /
VTK XML, XDMF, zarr layout of the FEniCSx bundle as-is); (c) the field viewer's existing `/grid`
shape (points + cells) as the public format.

**D-8. Model documents.** VCML/SBML/OMEX/BNGL travel as XML strings or files. Agree content types
(`application/xml` vs `text/xml` vs `application/vcml+xml`), download vs inline
(`Content-Disposition`), and naming (`vcml_download` vs content negotiation on one URL).

**D-9. Functions and `OutputContext`.** Data requests carry the user's own functions
(`OutputContext` of `AnnotatedFunction`s) so the server can evaluate them. Options: (a) stateless —
send function expressions with each request (as an expression DTO); (b) store user functions
server-side per dataset and reference them by name; (c) only serve stored variables and solver-written
functions, evaluate user functions client-side (the field viewer already does this for FEniCSx).

### 3.3 Large results, async work and events

**D-10. Size limits and partial results.** _Decided 2026-12-10 (lead architect, contract defaults CD-104): 20 MB, the
framework's `quarkus.http.limits.max-body-size`, is v2's default body cap; with CD-106, every cap answers `413`
(style §9.2). Closed._ The FEniCSx calls cap replies (8 MB, 1 M values) and answer
a prefix, telling the caller to ask again. Options: (a) adopt that pattern generally (with a
continuation token or "rows answered" field); (b) server-side streaming (chunked responses); (c) hard
4xx above a limit plus pagination. Also the max request body (20 MB today).

**D-11. Pagination, filtering, sorting.** _Decided 2026-11-30 (style §1.2): collections page with `limit` and an opaque keyset `cursor` and answer `{items, nextCursor}`; the event log polls with `after` (D-13)._ No v1 endpoint paginates. Options: offset/limit, cursor,
or none for bounded collections. Needed for job lists (S4), dictionary searches (B9, B10, B18),
event history.

**D-12. Long-running operations.** _Decided 2026-12-10 (lead architect, CD-105): (b), per-feature jobs, final for v2._ Exports and background time series are asynchronous. Options:
(a) generic job resource (`POST` returns a job id; `GET` job status; result link) shared by export,
optimization, time-series and future work; (b) per-feature job endpoints (today: export and
optimization each have their own). Retention and cleanup of job records.

**D-13. Event delivery.** _Decided 2026-11-28: (a) polling with an opaque cursor over a persisted event log. Events are rows in a database table with sequence ids (not wall-clock times), one envelope with a `type` field, kept for a bounded time (about 24 h); a client polls `?after=<cursor>`. This keeps the desktop's polling model, is consistent across replicas and survives restarts. SSE may be added later on the same envelope._ The desktop polls `/api/v0/events` for sim-job status, export and data-job
events and broadcasts. Options: (a) polling with a cursor (`?after=<eventId>`, today uses wall-clock
timestamps from per-replica clocks); (b) Server-Sent Events (a hidden SSE endpoint already exists for
exports); (c) WebSocket; (d) no general stream — clients poll per-resource status. Sub-questions:
event schema (one envelope with a type field vs typed streams), persistence (in-memory per pod today,
lost on restart, appears unbounded) vs Artemis/DB-backed, multi-replica consistency, anonymous users
(none needed per #2220).

### 3.4 Errors, versioning, discovery

**D-14. Error model.** Options: (a) keep `VCellHTTPError {exceptionType, message}` (today); (b) RFC
9457 `application/problem+json` with stable machine-readable `type`/`code`; (c) (a) plus a code field.
Agree status-code mapping (today `DataAccessException` → 500, which makes "no results" look like a
server fault; #1967 changed that to 404 on v0), and whether exception class names belong on the wire.

**D-15. Compatibility rules within v1.** Additive-only changes? How to add response fields given
strict Python clients (in-repo and pyvcell reject unknown keys; the procedure today gates new fields
behind opt-in flags)? Options: (a) regenerate strict clients and require lockstep; (b) configure the
generators to ignore unknown fields; (c) opt-in flags per field (today). When, if ever, is `/api/v2`
warranted?

**D-16. Capability discovery.** RPC clients detect missing server methods by catching "No such method"
(FEniCSx fallback, inv §2.3). Options: (a) rely on 404 for unknown routes; (b) a `GET /api/v1/version`
or `/capabilities` endpoint (would also replace `/api/v0/swversion`); (c) server version header on
every response. _Decided 2026-11-30 (default taken in review round 2; the lead architect may overturn
it):_ **(b)**, `GET /api/v2/capabilities`, public, answering the server version and the API areas and
feature groups it serves. The desktop calls it once per session. It is built before the first desktop step
that needs it (run-control step 8, dataset-metadata step 7), so both use one mechanism. The run-control
design's interim events probe and #2279's `VCell-Api-Areas` header are replaced by it.
_Superseded for the desktop 2026-12-02 (D-25):_ the desktop no longer checks feature groups to choose between v2 and
RPC. The endpoint stays on the server for other clients (pyvcell, the hosted viewer).

_Built 2026-11-30 (#2297):_ `GET /api/v2/capabilities` (`operationId` `getCapabilities`, tag `Server`) answers
the `Capabilities` record (`vcell-api-dto`, `org.vcell.api.dto.meta`):
`{"serverVersion": "Rel_Version_8.3.5_build_02", "areas": ["core"], "featureGroups": ["users.preferences"]}`.
`serverVersion` is `vcell.softwareVersion`, the string `/api/v0/swversion` returns (`null` if not configured).
`areas` is the D-22 area switch's `vcell.api.areas` (dataset-metadata design step 2, built 2026-12-01; default
`core,data`). `featureGroups` names sets of v2 endpoints a client switches to together;
each later group (Phase 5 run control, dataset metadata) adds its identifier in the PR that completes it. Both
lists only grow, and clients ignore identifiers they do not know. Public (`@PermitAll`), `Cache-Control: no-cache`.

_Decided 2026-12-03 (lead architect, decision C): the version endpoint and forced update._ Recorded first in the
manifest on 2026-12-02 (#2396); moved here.

- **v0 `/swversion` is kept permanently,** so old clients can always identify the server.
- **`GET /api/v2/version`** is added for current clients. `serverVersion` may also stay in `/api/v2/capabilities`.
- **Forced update for master-line desktops.** `/api/v2/version` returns `serverVersion`, `minimumClientVersion`,
  `currentClientVersion` and a download URL.
  - A desktop below the minimum shows a blocking "must update" dialog; offline mode is still allowed.
  - The server answers `426` `client-too-old` (problem+json) to `vcell-desktop` requests whose `VCell-Client-Version`
    is below the minimum.
  - The minimum is a per-site setting that the release process raises.
- **A desktop refuses to connect to a server older than itself** (decision B), using the same endpoint.
- **8.1 desktops** are forced to update when prod moves to the master line: notice in advance, then the refusal
  switch `VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE` (#2396, #2397; [`RELEASING.md`](RELEASING.md), "Moving prod to the
  master line"). Since RPC was removed (§5.1.2 item 3) vcell-rest serves it at the same path, `POST /api/v0/rpc`
  (lead architect, 2026-12-19).
- **Minimum recommended version** _(added 2026-12-29, lead architect, for VCell 9)._ `/api/v2/version` also returns
  `minimumRecommendedClientVersion` (`VCELL_CLIENT_MINIMUM_RECOMMENDED_VERSION`; unset: none). Below it, and at or above the minimum, the
  desktop connects, but warns and offers the latest installer when it starts. At or above it, a newer version is only a
  quiet notification. Before, the installer's updater asked at every start about any newer build. The updater now runs
  only when the update is required or recommended, and the installers' `updates.xml` is read silently, so no update is
  announced before its installer is published. Every one of these notices has an "Update Now..." button: VCell
  closes as Exit does, asking to save, and then opens the updater.
- **Build item:** `/api/v2/version`, the desktop's forced-update and older-server checks, and the `426` filter. It is
  a Phase 6 item and a prerequisite of the master-line release (§5.1).

_Built (#2402):_
- **`GET /api/v2/version`** (`operationId` `getVersion`, tag `Server`; `VersionResource`) answers the `VersionInfo` record
  (`vcell-api-dto`, `org.vcell.api.dto.meta`):
  `{"serverVersion": "Rel_Version_8.3.7_build_07", "minimumClientVersion": "Rel_Version_8.3.7_build_01",
  "currentClientVersion": "Rel_Version_8.3.7_build_07", "downloadUrl": "https://vcell.org"}`. Public (`@PermitAll`),
  `Cache-Control: max-age=60`. `serverVersion` is the string `/swversion` and the capabilities return, and stays in
  `/api/v2/capabilities` too.
- **Per-site settings** (vcell-fluxcd `rest.env`; `ClientVersionSettings`): `VCELL_CLIENT_MINIMUM_VERSION` (unset: no
  minimum), `VCELL_CLIENT_CURRENT_VERSION` (unset: the server's own version) and `VCELL_CLIENT_DOWNLOAD_URL` (default
  `https://vcell.org`). A version is a VCell version string (`Rel_Version_8.3.7_build_01`) or four dotted numbers
  (`8.3.7.01`). A version setting that is not one is logged at `WARN` at startup and ignored, so a typo neither refuses
  every desktop nor stops vcell-rest.
- **Comparison** (`ClientVersions`, `vcell-api-mapping`, shared by both ends): parsed with `VCellSoftwareVersion`,
  compared by MAJOR.MINOR.PATCH.BUILD; the site prefix does not count. A version that cannot be read (`unknown`, a
  developer build, malformed) is never below anything.
- **The `426` filter** (`ClientVersionGate`, pre-matching): an `/api/v2` request with `VCell-Client: vcell-desktop`
  and a `VCell-Client-Version` below the minimum gets `426` `client-too-old` (problem+json; detail "This version of
  VCell is no longer supported. Please download the current version from <downloadUrl>."). `/api/v2/version` itself,
  other clients, requests without the headers and unreadable versions are never refused; `/api/v1` and `/api/v0` are not
  gated. Counted (`vcell_api_client_too_old`), the first refusal of each version logged at `INFO`. No `Upgrade` header
  is sent (RFC 9110 asks for one naming a protocol; there is none to name). An OpenAPI build filter documents the `426`
  on every other `/api/v2` operation (style guide §9.3).
- **The desktop** (`ClientServerManager`, at connect and at an automatic reconnect) reads `/api/v2/version` instead of
  `/swversion` (its client code is removed): below the minimum, no connection and a blocking "You must update VCell to
  continue" dialog whose button runs the installer's updater (a source build gets the download URL; offline work goes on); a server of an older release
  (MAJOR.MINOR.PATCH, decision B), or one that answers `404` for the endpoint (it predates it, so it is older), no
  connection and a blocking "the server hasn't been updated to this version yet"; at or above the minimum but of an
  older release than the current version (MAJOR.MINOR.PATCH only; BUILD is ignored, as in today's check), today's
  non-blocking notice (the welcome window's badge; _since #2600, 2026-12-15:_ an alert in the notice list of every
  window's footer); the endpoint failing otherwise (`5xx`, the
  network), it connects as before. A `426` to an `/api/v2` request mid-session (`ClientTooOldWatch`, built like
  `SignInWatch`) disconnects, serialized with `changeConnection` and for the connection it came on only, and shows the
  must-update dialog once per connection.

**D-17. Generated-client ergonomics.** operationIds become method names in three generated clients and
pyvcell's. Agree naming (verb + noun, unique, stable), tags (one per resource), and whether
operationIds may change for existing endpoints. Agree OpenAPI documentation requirements (summary,
description, examples, units for numeric fields).

### 3.5 Security and operations

**D-18. Authentication.** Options: (a) Auth0 JWTs on every v1 call (today) and retire the legacy
token mint (`/users/bearerToken`) with v0; (b) keep legacy tokens for a transition. Plus the guest
question (#2220): (a) anonymous access for public data, retire `vcellguest`; (b) keep the guest
account on v1.
_Guest question decided 2026-12-02 (lead architect, all defaults):_ (a). A desktop that is not signed in sends no
token and uses only endpoints that admit anonymous callers; the guest token endpoint is deprecated in Phase 7 and
retired in Phase 8; the `vcellguest` row and its data are kept. Design:
[`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md). The signed-in legacy token stays open.
_Decided 2026-12-05 (lead architect): the signed-in legacy token (`/users/bearerToken`) gets no v2 equivalent, which is option (a). It retires with v0 in Phase 8 (#1979), after vcell-ai moves to v2. D-18 is now fully decided._
_Scope decided 2026-12-03 (lead architect, decision E):_ "no RPC for guests" applies to the desktop only. The
master-line release carries anonymous-access steps 3–6, so no released master-line desktop uses the guest token or
RPC. The server keeps `guestBearerToken` and the read-only guest allowlist for 8.1 installs until Phase 8 (AA-5),
although 8.1 installs are refused at the cutover anyway (D-16, decision C).

**D-19. Authorization model for data and documents.** Agree, per resource family, who may read: owner,
group members (`GroupAccess`), public, anonymous. Simulation results especially need an explicit rule.
Also the role source: Auth0 `roles` claim
(`curator`, `owner`, `admin`) vs database `SPECIAL_CLAIM`s (`admins`, `powerUsers`,
`publicationEditors`, `vcellSupport`) — one source, or a defined mapping.

**D-20. Rate limiting, quotas, caching.** Public endpoints are crawled and have taken prod down
(inv §4, §7). Options: per-identity and anonymous rate limits in vcell-rest vs at the ingress; request
cost limits (mesh size, rows, points); `Cache-Control`/`ETag` for immutable results (a finished
simulation's data does not change; a running one does); robots policy for the new public URLs.
_Decided 2026-12-03 (lead architect):_ [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md).

**D-21. Scope cuts.** _Decided 2026-11-28: `getSpecialUsers` is not ported (roles on `/users/me` replace it); the dead stubs are deleted; the testing framework (B5, B16, B17) is left out of the migration, and is dropped if prod telemetry shows no calls for 30 days, otherwise it gets an admin-only endpoint later. Amended 2026-12-01 (Phase 4 design Q-3–Q-5): the testing framework is delayed indefinitely or discarded, with no telemetry test, and B15 goes with it; the species and reaction dictionary (B8–B10, B12, B13, B18) is deferred out of Phase 4; the RPC handlers of both stay until RPC retires, and their tables and rows are retained. Amended 2026-12-10 (lead architect), with the RPC-free Jan 5 goal (§5.1.1): the testing framework's desktop UI (B5 apart from `ModelGeometryOP`, B15, B16, B17) is removed from the desktop for the Jan 5 release, while its tables and server handlers stay; the species and reaction dictionary (B8–B10, B12, B13, B18) gets a thin v2 port before the release candidate (about Dec 29). _Built 2026-12-10 (#2551):_ the testing framework's window, panels, tasks and menu item and the client methods only it called are removed; the four RPC methods move to `RpcWireConfig.PROXY_METHODS_NOT_LIVE` (`docs/rpc-wire-compatibility.md`); the handlers, `RpcMethodAllowlist` entries, tables and rows are kept, no DDL. Built 2026-12-10: the server endpoints `/api/v2/dictionary/…` for B9, B12, B13 and B18 (database-families design §2.9); B8 and B10 have no caller and are not ported (Q-5). The desktop switch follows once the server is on dev._ Which RPC families are not worth a public API? Candidates to drop or keep
admin-only: testing framework (B5, B16, B17); `getSpecialUsers` (replaceable by roles on
`/users/me`); dead stubs (inv §2.4).

**D-22. Where the server code runs.** vcell-rest cannot reach the RPC queues today. Options:
(a) vcell-rest forwards to the existing data/db/sched services over messaging (requires a JMS or AMQP
RPC path from Quarkus; `docs/MESSAGING.md` §7 lists the RPC risks on Artemis); (b) vcell-rest calls
`DatabaseServerImpl` / `DataSetControllerImpl` in-process (it already does this for the database and
mounts `/simdata`; data reads would move data-pod memory and caching load into rest pods, limit 1 GB
today); (c) the data service becomes its own HTTP service behind the ingress, with vcell-rest only
authorizing (the capability-token idea in `docs/3d-renderer-design.md`, "geometry-server spike").
This decision drives Phase 3 effort more than any other.

_Decided 2026-11-28 (direction recorded 2026-11-27): **API areas, routed by path prefix.**_ The v2 data endpoints are served by a
data-serving deployable, and the API is divided into a small number of **areas**, each a path prefix
that the ingress routes with a plain prefix rule:

| Area | Prefix | Contents |
|---|---|---|
| core | `/api/v2/…` | documents, simulations (as documents and runs), users, publications, … |
| data | `/api/v2/data/…` | reads of simulation results and field data: `simulations/{simulationId}/jobs/{jobIndex}/info`, `…/time-series`, `…/region-statistics`, field values; exports (`/api/v2/data/exports`) |

Rules:
- **An area names a stable domain, not a deployment.** `data` means "reads of results and field data"
  and stays true wherever it is implemented; names like `dataserver` or `exporter` are not used.
- **Areas are few and decided explicitly**; each new prefix is a long-lived contract decision.
- **One version for the whole API** (`/api/v2/<area>/…`), not per area.
- **Areas link to each other:** the simulation resource (core) carries a link to its results (data), so
  clients do not assemble the second URL.
- **The `field-data` resource family is split by what is read** (recorded 2026-12-01). Field-data **info**, a read
  of the stored data, is the data area (`/api/v2/data/field-data/{fieldDataId}/info`, Phase 3 design #2);
  field-data **references**, a database query, are core (`/api/v2/field-data/{fieldDataId}/referencing-documents`,
  Phase 4 design #14).
- **All areas share one contract** (`tools/openapi.yaml`), the DTO and mapping modules, the
  `AccessPolicy` and auth. A CI check compares the ingress prefix rules with the spec so routing and
  contract cannot drift.

This is the API-group pattern (Kubernetes `/apis/<group>/<version>/…`; service-per-host APIs at Google
and AWS), and it avoids routing nested resource paths (`/simulations/{id}/jobs/{n}/…`) with ingress
regexes or forwarding them internally from `rest`.

_Existing example:_ the **export service** already works this way. Export moved from the JMS-backed
data path to a Quarkus service (vcell-fluxcd "Make Export Request go to Export Pod", 2026-02-04):
`vcell-exporter` is vcell-rest built with `vcell.exporter=true` (beans switched by `@IfBuildProperty`),
runs as the `export` deployment with the `/simdata`, `/simdata_secondary`, `/exportdir` and
`/n5DataDir` mounts and the same JWT validation, is routed by the ingress rule `/api/v1/export` ahead
of `/api/v1/` → `rest`, and its endpoints are in the single `tools/openapi.yaml`.

_Rationale: one process in development, area deployments in production (a "modular monolith")._ One
codebase and one process can serve every area, so a developer runs a single Quarkus instance with a
minimal setup. In production the **same build** runs as several deployments, one per area, each with
its own CPU, memory and replica count; the area prefixes let the ingress split traffic without
changing any URL. The split pays off because the areas behave differently: data reads are memory- and
I/O-heavy, need the NFS mounts and are exposed to storage stalls and scrapers, while core operations
are small database-bound requests, and sharing one process has let one take the other down (the api
pod's out-of-memory history, the November 2026 storage stalls). Separate codebases (microservices) were
not chosen: they add contracts, versions and deployments between parts the team mostly changes
together.

**How deployables are produced: one image, configured at run time.** No build-time switching (the
exporter's `@IfBuildProperty(vcell.exporter)` produces two images, cannot run as one development
instance, and its tests cover only one configuration). Deployments differ only in runtime
configuration:
- which areas a pod serves (for example `vcell.api.areas=core`, `=data`; all of them in development); a
  pod refuses areas it does not serve (`404`), so a misrouted request fails loudly;
- resource settings: memory, cache sizes, thread pools, size limits;
- which background work runs (message consumers, schedulers, listeners), switched by runtime settings;
- which volumes are mounted: core pods do not mount `/simdata`.

**Conditions** (the direction holds only while these do):
1. **Areas stay independent in code and state.** No area relies on another area's in-memory state
   (caches, singletons); shared state lives in the database, the broker or storage. Otherwise
   development (one process) behaves differently from production (split). A startup test per
   production configuration (`core` only, `data` only) checks that each starts with only its own beans
   and consumers and refuses other areas; the normal test suite runs all areas together.
2. **Authorization does not route through another area.** The `AccessPolicy` is a shared library that
   queries the database directly, so the data area never calls core synchronously to decide access; a
   core problem must not stall data reads.
3. **Each split is justified by measurement.** Pods may start identical (every area enabled); a split
   follows evidence from telemetry (the v0 RPC log line, #2254, and the per-request log line in
   vcell-rest, style guide §7.1). The first split, data from core, is already justified by this
   month's incidents.

The exporter can later move to the same model (one image, the `data` area enabled in its deployment,
the build property removed).

_Decided 2026-12-01:_ the legacy JMS export path (`ExportRequestListenerMQ`) is treated as unused by `/api/v2`. Step 7
writes no events for it (run-control design §3.8). This is to be confirmed from telemetry before v0 retires.

### 3.6 Quality requirements

**D-23. Tests required per endpoint.** Today's procedure (inv §6) requires an HTTP-level
`@QuarkusTest` and a generated-client test. Candidates to add: DB-free DTO round-trip test;
anonymous/guest and cross-user permission cases; a live-service test against real data (gated, as
`LiveVCInfoContainerRoundTripTest`); payload-size and latency budgets for data endpoints; webapp-ng
`ng build` and pyvcell regeneration as part of "downstream compile".

**D-24. Definition of done for a port.** _Decided 2026-11-28._ A port is done when:
- the spec passes Spectral and oasdiff (style §4);
- the Java, Python and TypeScript clients are regenerated, and webapp-ng builds; pyvcell is regenerated
  when it uses the endpoint (it generates from its own trimmed spec);
- the D-23 tests are in place (style §3);
- the desktop facade is switched to the new endpoint, with **no RPC fallback** (D-25, 2026-12-02; this replaced
  "keeping the RPC call as a fallback"). The RPC client stub stays only while some feature still has no v2 endpoint,
  and goes in Phase 6;
- the server handler is kept until telemetry shows no use (Phase 7);
- the CHANGELOG has an entry, and the user help is updated if behaviour changed.

### 3.7 Observed v1 conventions (input, not prescription)

Summarized in inv §5.1: lowerCamel resource paths with exceptions; verbs in paths; string DB keys
with varied parameter names; no pagination; JSON records, VCML as XML strings; `VCellHTTPError`;
Auth0 with `@RolesAllowed("user")` on writes and anonymous public reads; submit-and-poll jobs;
CORS open; no service-level rate limits; strict Python clients.

---

## 4. Candidate v1 resource groups (PROPOSED — needs agreement)

Grouping only; names are placeholders chosen to be easy to rename. Each group lists the RPC methods it
would replace and the design questions it depends on.

| Group (placeholder) | Replaces | Depends on | Notes |
|---|---|---|---|
| **Simulation run control** | S1 start, S2 stop | D-1, D-2, D-14 | Designed in [`api-v2-run-control-design.md`](api-v2-run-control-design.md): v2 start and stop are requests in `vc_simrunrequest` that sched carries out; v1 start and stop move onto the same path and vcell-rest's duplicate state machine goes (#2288) |
| **Simulation status and jobs** | S3 status (single + batch), S4 job query; v0 `/simstatus`, `/simtask`, `/admin/jobs` | D-3, D-11, D-19 | Status by sim id alone (pyvcell need); batch form for the desktop's model-open poll |
| **Events** | `/api/v0/events`; result delivery for D16 background and D17 | D-13, D-12 | Prerequisite for moving the desktop off v0 entirely. _2026-12-09:_ D16 needs no result delivery (time-series design TS-5: synchronous windows, no job, no `data-job` events); the signed-in desktop's v0 poll ends when exports move ([`api-v2-identity-events-design.md`](api-v2-identity-events-design.md) EV-1 to EV-4) |
| **Dataset metadata** | D1, D2, D3, D14, D19, D23, D24, D25 (metadata parts) | D-2, D-9 | Small, read-only; good pilot candidate |
| **Field values** | D15, D22, D13 | D-6, D-10, D-20 | Hot path; binary format decision |
| **Mesh / grid** | D5, D21; FEniCSx mesh files | D-7 | Shared with the field viewer |
| **Time series and derived data** | D16, D4, D18, D11, D10 | D-4, D-9, D-12 | Server-side compute. D16 and D4: [`api-v2-time-series-design.md`](api-v2-time-series-design.md) (decided 2026-12-09): synchronous within per-request caps, no job (TS-5). D18: [`api-v2-exports-postprocessing-design.md`](api-v2-exports-postprocessing-design.md) (PP-1 to PP-7). D10, D11 (FEniCSx): 3D viewer data design, VD-2 |
| **Bulk results** | D6, D7, D8, D25, D9, D12 | D-6, D-10 | Whole-result downloads; may overlap with export. Non-spatial results (D6, D7, D8, D25): [`api-v2-nonspatial-results-design.md`](api-v2-nonspatial-results-design.md) (decided 2026-12-06); D9, D12 decided by HV-6. Includes a v2 export-status read (closes #2390's export-completion gap: a dropped v2 export event means no download prompt) |
| **Export** | D17 (every format; N5 included since EX-8) | D-12 | Designed in [`api-v2-exports-postprocessing-design.md`](api-v2-exports-postprocessing-design.md) (decided 2026-12-09): one endpoint per format, `POST /api/v2/data/exports/{format}` (EX-1), a job record and the export-status read X2 (EX-3), which closes #2390's export-completion gap (a dropped v2 export event means no download prompt; identity-events design EV-4). ~~Not built~~ _Built 2026-12-11 to 12-12:_ the job table (#2550, #2562), X1–X3 (#2569, behind `vcell.api.data.exports.enabled`, on for dev only), the export pod's runner (#2570, #2573, #2587), and the desktop switch (#2574: tables and volumes over v2; images and animations on RPC until display masks are built; N5 on v1). Not built: display masks, N5 under random keys, the retention sweeper |
| **Document sharing** | B19–B22 | D-19, D-5 | Applies to biomodel, mathmodel, geometry, image alike |
| **Curation** | B2 | D-19 | Relation to `publications/{id}/publish` |
| **Preferences** | B11, B23 | D-18 (anonymous → local only, per #2220) | Small, low-risk; good pilot candidate |
| **Simulation document** | B15 | D-8 | VCML of one simulation; **deferred 2026-12-01 (Phase 4 design §2.9, Q-3–Q-5)** |
| **References** | B6 | D-2 | "What uses this", before delete |
| **Species and reaction dictionary** | B8, B9, B10, B12, B13, B18 | D-11, D-5 | Search endpoints; **deferred 2026-12-01 (Phase 4 design §2.9, Q-3–Q-5)**. _Ported thin v2 (D-21, amended 2026-12-10):_ `/api/v2/dictionary/…` for B9, B12, B13 and B18 (#2555; transitional, style guide §0), the desktop behind `vcell.desktop.dictionaryV2` (#2556); B8 and B10 have no caller and are not ported |
| **Identity and roles** | B1; `/api/v0/swversion` | D-16, D-19 | Designed in [`api-v2-identity-events-design.md`](api-v2-identity-events-design.md) (decided 2026-12-09, ID-1 to ID-9): `GET /api/v2/users/me` with the caller's own roles; B1 not ported; ID-3 narrows it now to the caller's own entries (build step 2). `/swversion` is replaced for current desktops by `GET /api/v2/version` (#2402); the capabilities endpoint `GET /api/v2/capabilities` (D-16) is built (#2297) |
| **Testing framework** | B5, B16, B17 | D-21 | Drop, admin-only, or keep on a non-public path; **deferred 2026-12-01 (Phase 4 design §2.9, Q-3–Q-5)** (the geometry lookup inside B5 is ported, Phase 4 #15/#16); **desktop UI removed 2026-12-10** (D-21) |
| **Public model pages and downloads** | v0 `/biomodel…`, `/publication…`, `/modelbrick` | D-8, D-20 | Finish the 501 stubs; decide on redirects for ~850 external links per URL pattern |
| **Health** | v0 `/health` | — | Rehome `HealthService` (into vcell-rest or a small service); keep the monitor URL stable or move monitors |
| **Field viewer data** | the field viewer's routes (§7) | D-4, D-6, D-7, D-20 | No separate group (HV-2): served by Dataset metadata, Field values, Mesh and Time series |

---

## 5. Phases

Ordering principle (phase order decided 2026-11-28): after the pilot, Phases 3, 4 and 5 run in parallel, run control (Phase 5) first; agree the design before building; measure before switching off; move read-only
and low-risk first; keep the old server path until telemetry says it is unused.

### Phase 0 — Preparation (no new endpoints)

1. **Telemetry on v0.** Log one structured line per RPC with destination, method, caller identity
   class (user / guest / anonymous), outcome, duration and reply size; log the same for each non-RPC
   v0 route. Add a client-version header to the desktop's v0 and v1 requests (none is sent today) and
   log it. Without this, no switch-off date is defensible. _RPC calls: merged on master (#2254) and
   `vc8.1-prod` (#2256), so on prod ~~from R1~~ (_Superseded 2026-12-09 (lead architect):_ from the Jan 5, 2027 master-line release). vcell-rest requests (#2255) and the non-RPC v0 routes (#2313, below): on
   master only, so on prod only from the move to the master line. Live on dev from 8.3.5.02, log lines verified
   2026-11-28. Field names follow ECS (style guide §7.1). The non-RPC v0 routes
   (`/events`, `/swversion`, `/biomodel…`, `/publication…`, `/simdata…`, `/health`, `/admin/*` and the
   rest) log one `http request` line each, with the route template, the same fields as vcell-rest and
   the v0 user/guest roles (`/events` polls are counted into one line per client version per 5-minute
   window, style guide §7.1); the RPC route keeps its `rpc call` line only: built in PR #2313, live on dev
   from 8.3.7.01. The desktop, webapp-ng (#2274), pyvcell (pyvcell #70) and
   python-restclient (PR #2313; `VCell-Client: python-restclient`, version = the package version)
   identify themselves. **Not done:** vcell-ai (another repository) does not yet._
2. **Harden v0 while it lives.** _Done in 8.1.9.02 and 8.3.5.01:_ RPC dispatch accepts only the
   methods listed per service queue (`RpcMethodAllowlist`, covering live methods and the
   retired-but-supported ones in inv §3.2). Further hardening follows `SECURITY-FIXES.md`, not this
   plan's PRs.
3. **Small v0 fixes** found in the inventory (inv §8): reconcile the guest allowlists, drop dead
   client stubs, fix the dead webapp-ng `/mathmodel` link, bound the event deque. Each independent.
   _Updated 2026-12-03 (lead architect):_ the guest allowlists are partly done (#2388 decided the guest-allowlist
   difference; the client side goes with anonymous-access step 4). The dead client stubs move to Phase 6. #2399 bounds
   the v0 `/events` in-memory deque (20,000 events, 24 h; the broadcast kept apart). ~~The webapp-ng `/api/v0/mathmodel`
   link is left as it is: nothing serves a math model to a plain, unauthenticated link (no v0 route; anonymous v1 model
   reads return 500, recorded on #2321).~~ _Superseded 2026-12-09 (lead architect):_ fixed in #2478 and #2495. _Note 2026-12-21:_ those made the anonymous v1 read work; the webapp link itself still pointed at the
   missing v0 route (404 on vcell-api and on vcell-rest's port) until it was pointed at `/api/v1/mathModel/{id}` (VCML).
4. **Correct #2220's table** (v1 SBML/OMEX/BNGL/diagram downloads are 501 stubs). _Closed 2026-12-03: overtaken by
   the anonymous-access design (#2387); a pointer is on issue #2220._

### Phase 1 — Design agreement (gate)

1. Walk through §3 with the lead architect; record each decision.
2. Produce a short **API style guide** (`docs/api-style-guide.md` or similar) from the decisions,
   with one worked example endpoint written against it.
3. Agree the candidate grouping in §4, the scope cuts (D-21), and D-22 (where server code runs).
4. Agree the phase order below (or change it).
5. Before the first `/api/v2` commit (style §4.2: new code has no baseline): run Spectral
   (`tools/spectral/vcell-api.spectral.yaml`), oasdiff and the ArchUnit/Enforcer DTO checks in the Fast
   lane; create `vcell-api-dto` and `vcell-api-mapping`; add an `/api/v2/` ingress route in vcell-fluxcd
   (today every overlay routes only `/api/v1/export`, `/api/v1/` and `/api/v0/`).

_Status 2026-11-28: items 1, 3 and 4 decided for what gates the pilot and the parallel phases (D-13, D-21, D-22, D-24, the pilot group, the phase order; the rest of §3 is decided when its phase starts). Item 2 is mostly done (the style guide, with the time-series plan as its worked example). Item 5 is done for dev: the `/api/v2/` ingress route is vcell-fluxcd #71. On stage #71 is merged but not applied,
because stage's Flux sync has been failing since 2026-09-27 (§5.1). Prod gets the route
with its first release that serves `/api/v2` endpoints (the master-line release; R1 is on the 8.1 line)._

No endpoint work starts before this phase closes.

### Phase 2 — Pilot (one small, read-only group)

**Preferences (B11, B23)**, decided 2026-11-28: the smallest group, with no D-22 dependency, that still exercises the whole path. Build it end to end to the D-24 definition of done: endpoint, DTOs, round-trip test, three regenerated clients plus pyvcell, desktop facade switch with the RPC fallback kept, server handler kept (the fallback is superseded by D-25, 2026-12-02). Dataset metadata becomes the first item of Phase 3.
Review the result against the style guide and amend the guide.

_Status 2026-11-28: built in PR #2275: `GET`/`PUT /api/v2/users/me/preferences`
with DTOs in `vcell-api-dto`, mappers and round-trip tests in `vcell-api-mapping`, RFC 9457 problems for every
`/api/v2` error (v1 unchanged), the deferred ArchUnit rules, the Java client on the shared records (style §2.2),
Python and TypeScript clients regenerated, and `LocalUserMetaDbServerMessaging` switched with the RPC call kept as
fallback; the server handler and the RPC stub stay. Not done in the pilot: pyvcell regeneration (separate repo).
The `/api/v2/` ingress route is on dev and stage (vcell-fluxcd #71); prod gets it with the release that ships v2.
Guide amendments written into the style guide (§1.3, 2.1, 2.3, 3.1, 3.3, 5.1, 9.3, 9.4, 10.7)._

_Defaults taken in review (2026-11-28): the body is `{preferences: [{key, value}]}` for both `GET` and `PUT`;
validation is stricter than RPC (duplicate keys and empty strings refused, more than 500 entries is `413`); a
database failure is `500 internal-error` (no `503` until a failure can be told to be transient); v1's catch-all
hands `/api/v2` requests to the v2 mapping; the desktop tries v2 first, stays on RPC for the session after
404/405/501, falls back per call on other failures, and reports 400/413 instead of falling back._
_Superseded 2026-12-02 (D-25): the desktop uses v2 for preferences with no fallback to RPC, per call or per session;
every failure is reported. The code that removes the pilot's fallback is #2390. There, a read that fails on the way or
with a `5xx` is asked again once over v2, after a short pause (a reconnect meeting a restarting server), never over
RPC. A session that is not signed in keeps its preferences local, in the VCell home directory, with no server call of
any kind (#2387 AA-10, accepted by the lead architect 2026-12-02): the guest's RPC preference calls are no longer made._

A pilot without numeric data (Preferences, say) is fine: the binary wire format (D-6) is an API-layer
choice, made with the first numeric endpoint at the start of Phase 3 if the pilot has none, and it never
changes solver output formats (a server-side translation layer converts). A data-area pilot also needs
the area runtime switch (§3.5, D-22).

### AccessPolicy (results reachability), ahead of Phase 3

_Decided 2026-11-30 (lead architect, review round 3):_ `AccessPolicy.canReadResults`, the reachability check of style
§10.4 including the parent rule of dataset-metadata Q-1 (DM-3), is built as its own step. It doesn't wait on the
Phase 3 decision sheet. Phase 5's status reads (run-control design #2, #4–#6) and Phase 3's data reads both use it.
Any indexes it needs on shared tables go through rule 4 of `database-design-patterns.md`: rehearsed, then applied
with the lead architect's OK.

_Built 2026-11-30 (#2315):_ `org.vcell.access.AccessPolicy` (`canReadResults`, `canReadBioModel`, `canReadMathModel`,
`isAdmin`). _Indexes applied 2026-12-01_ (lead architect, on prod; database-design-patterns.md DDL log): prod already
had equivalents of the policy's three (`VC_BIOMODELSIM_SIMREF`, `VC_MATHMODELSIM_SIMREF`, `VC_SIMULATION_PRNTSIMREF`)
and of step 6's `sim_ownerref` (`VC_SIMULATION_OWNERREF`), so only `SIMJOB_SUBMIT_ID` was created; the Java
declarations now use prod's names. The hold taken 2026-11-30 (no dev release with an endpoint that calls
`AccessPolicy` for non-admins or the job queries until the indexes are applied) is **lifted**.

### Phase 3 — Simulation data reads

Depends on D-6, D-7, D-9, D-10, D-22. Order inside the phase: metadata → field values → mesh → time
series and derived data → bulk results. Measure payload size and latency against the RPC baseline
for the desktop's data viewer and the field viewer before switching the desktop. This phase also
delivers what the hosted field viewer needs (§7).

Design of the first group (dataset metadata, and the D-22 area runtime switch): [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) (proposed 2026-11-28, decided 2026-12-01).

Design of the second and third groups (field values and the mesh; D-6's format and D-7): [`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md) (proposed 2026-12-01, decided 2026-12-01).

Thin v2 for the 3D viewer's remaining data paths (VTU D21-D23, FEniCSx bundles D9-D12, the Chombo mesh FM-8, the facade's D15/D13 edges; revisits FM-9 and the hosted viewer's HV-6/HV-7 for the desktop): [`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md) (decided 2026-12-06).

Design of the non-spatial part of Bulk results (D6, D7, D8, D25; thin v2, closing AA-4 for non-spatial results): [`api-v2-nonspatial-results-design.md`](api-v2-nonspatial-results-design.md) (decided 2026-12-06).

Design of time series and line scans (D16, D4; thin v2): [`api-v2-time-series-design.md`](api-v2-time-series-design.md) (decided 2026-12-09, TS-1 to TS-9).

Design of exports and post-processing (D17, D18; thin v2): [`api-v2-exports-postprocessing-design.md`](api-v2-exports-postprocessing-design.md) (decided 2026-12-09, EX-1 to EX-11, PP-1 to PP-7).

_Status 2026-12-01:_ steps 1 (#2343), 2 (#2344), 3 (#2315), 4 (#2342), 5 (#2345) and 6 (#2352: the dataset-info
endpoint) built; step 6's dev counts (design §6.4) were recorded 2026-12-01.
Field values and mesh: steps 1 (#2374; dev counts not yet run), 2 (#2379), 3 (#2380), 4 (#2386) built; step 5
(#2407: the mesh endpoints and `info`'s spatial fields, `data.mesh`) built; step 6 (#2415: the field values
endpoint, `data.field-values`, and the spec's `Float64`/`Float64OrNull` schemas, style §2.3) built; step 7 (#2422:
`POST …/field-values/query` with the client's own functions, D-9's `POST` form, and its limits; equivalent to RPC with
the same `OutputContext` on every fixture family) built, its defaults (design §2.2, §2.6, §4.3) for the lead
architect to confirm; step 8 (#2421: the particles endpoint, `data.particles`, replacing D13 for Smoldyn results) built; step 10's
server side (#2434: field data as a dataset under `/api/v2/data/field-data/{fieldDataId}`, with dataset-metadata
step 8's `info`; feature group `data.field-data`) built, its defaults (design §9 row 10) for the lead architect to
confirm; its desktop part merged in #2439 (2026-12-04), on #2428's facade.

_Decided 2026-12-03 (lead architect):_

- **Dataset-metadata steps 7–9** (decision H): step 7 (the desktop) is built together with field-values step 9 (the
  desktop), in the same release; step 8 (field-data info) is built with field-values step 10 (field data); step 9
  (pyvcell) is built now. Dataset-metadata §8 records it.
- **A D-20 step** (decision F): limits and quotas for anonymous reads, built in this phase ahead of the hosted
  viewer's anonymous-read step (R3 in [`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) §8). It is a
  prerequisite for turning anonymous data reads on in prod (`VCELL_API_DATA_ANONYMOUS`, DM-22). Its design (the
  numbers, where limits are enforced) is still to be agreed with the lead architect (§3.5 D-20; style §8.3–8.4).
  _Decided 2026-12-03 (lead architect):_ [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md)
  (D20-1 to D20-16), including stage B (dedicated `rest-data` pods for `/api/v2/data/`) for the master-line release.

### Phase 4 — Database families

Sharing, curation, references, and the geometry lookup of a model (decided 2026-12-01: the dictionary and the
testing framework, with the simulation document B15, are deferred). Mostly CRUD over `DatabaseServerImpl`, which
vcell-rest already embeds.

Design: [`api-v2-database-families-design.md`](api-v2-database-families-design.md) (proposed 2026-11-30, decided 2026-12-01, PR #2314).

_Status 2026-12-02:_ steps 1 (#2347), 2 (#2348), 2b (#2350), 3 (#2366, `documents.access`), 4a (#2351), 4b (#2353),
5 (#2357) and 7 (#2377, the desktop) built. Legacy sharing reuses an existing group only when its members match
exactly (#2356, master only). 4a and 4b are on dev from 8.3.7.03; step 3 is on dev in 8.3.7.05. The dictionary and
the testing framework are deferred.
_Status 2026-12-16:_ no longer deferred (D-21, amended 2026-12-10). The dictionary is ported thin v2: the server
(#2555, in 8.3.12.01; bound parameters since #2592) and the desktop behind `vcell.desktop.dictionaryV2` (#2556, on for
dev and stage; in 8.3.13.01). The testing framework's desktop UI is removed (#2551); its tables and server
handlers stay.

### Phase 5 — Dispatch and events

Run control (#2184), status and jobs, events (D-13), and result delivery for async data calls and
exports. Could move earlier: start/stop already exist on v1, and pyvcell already depends on them.
Events must land before the desktop can drop v0 entirely.

Design: [`api-v2-run-control-design.md`](api-v2-run-control-design.md) (proposed 2026-11-28). _Decided 2026-11-28: starts and stops go through a request table (`vc_simrunrequest`) that sched reads on each dispatch pass; sched is the only writer of job rows; v2 start answers `202` with a request to poll._

_Status 2026-12-01:_ steps 1, 2 (2a–2c; `vc_simrunrequest` DDL applied), 4, 5a (#2316: start, stop, run request), 5b (#2326: run, run status and the document status views, on `AccessPolicy`) and 6 (#2317: job queries) built; child simulations (`parentSimRef`) resolved on the server for v1 and v2 stop, status and result reads, a start always on the simulation's own key (design §2.9, `dataSimulationId` on the responses; #2328; pyvcell #74 saves the simulation to run as independent), plus sched fixes A–G, the round-3 request-path fixes (#2309) and D-16's capabilities endpoint; 1, 2 and 4 on dev from 8.3.6.01. The AccessPolicy and job-query indexes are applied (2026-12-01; database-design-patterns DDL log), so the hold on dev releases is lifted: everything merged since 8.3.6.02 (5a, 5b, 6, #2319, #2328, #2330) can go to dev. Step 3 decided (#2300): 3a built (#2334, the `vc_eventlog` store), 3b built (#2339: sched writes `simulation-job` events with each job-row write, inside `SimulationDatabaseDirect`; state machine and engine unchanged), 3c built (#2338: vcell-rest `EventLogCleanup`, this site's rows older than 24 h every 15 min); 3b and 3c reach dev together. 8.3.7.01 is on dev; 8.3.7.02 (on dev) carries the time-zone fix, 3b and 3c. Step 8a built (#2341): the desktop's v2 `SimulationController` facade (run control, status, document-scoped preload, polling in place of events), gated on the `simulations.runs` feature group with a developer override (`-Dvcell.api.v2.runControl`), so inactive until step 7 lists the group; 8b built: the desktop reads v2 events (head start, `hasMore`, `410` resync of its cached statuses; merged with v0 `/events`, which keeps running as heartbeat, for data-job and legacy export events, and as a second source of job events and broadcasts) and the jobs dialog reads #7, behind the same check (design §4.1 "As built in step 8b"). Step 9 built (#2336: vcell-admin `showjobs`), step 10 built (pyvcell #76, on pyvcell `main`, not released); step 7 built (#2340): `GET /api/v2/users/me/events`, the announcement (`GET /api/v2/announcement`, `PUT`/`DELETE /api/v2/admin/announcement`), the export pod's event writer, and `simulations.runs` in `/api/v2/capabilities`, which activates 8a (design §3.8); `vc_eventlog` and `vc_announcement` are both applied (2026-12-01; database-design-patterns DDL log), so step 7 may reach dev; prod waits for the master-line release (§5.1) and the lead architect's permission. 8.3.7.03 (dev) carries step 7 and lists `simulations.runs`, so 8a is active on dev. 8.3.7.04 (dev) carries #2352, #2356, #2357 and #2358. 8b (#2365) is on dev in 8.3.7.05; the dev smoke test passed 18/18 on 2026-12-02.

### Phase 6 — Desktop cut-over and release

Switch any remaining facades, `GET /api/v2/version` for current clients; v0 `/swversion` stays for old clients
(D-16, decision C), stop requesting legacy
tokens, ship a client release, and keep the v0 server path. The desktop's v0 calls still made are `/events`
and `/contactus` (error reports from `ErrorUtils`; §2; its v2 destination is `POST /api/v2/support/error-reports`,
CD-118, which the desktop uses ~~behind the `_client_errorreports_v2_enabled` installer gate~~ (_superseded 2026-12-18, D-26 §5.1.2: the gate is removed and every desktop uses it_); `/swversion` was replaced by `/api/v2/version` (#2402). The desktop's guest login gives way to a session that is
not signed in ([`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md) §4, §7 steps 3–6; the hold
until review round 9 ended with that round, 2026-12-03). Coordinate with the clientgen/installer
release (desktop installers must match server version).

_Items added 2026-12-03 (lead architect)._ The first two are prerequisites of the master-line release (§5.1):

- **The version endpoint and forced update** (D-16, decision C): `GET /api/v2/version`, the desktop's forced-update
  check, the desktop's refusal to connect to a server older than itself (decision B), and the server's `426
  client-too-old` filter. _Built (#2402); the desktop no longer calls `/swversion`._
- **Anonymous-access steps 3–6** (decision E): the master-line release carries them, so no released master-line
  desktop uses the guest token or RPC.
- **Drop the dead v0 client stubs** (moved here from Phase 0 item 3, decision I). _Done, except `RpcDbServerProxy.getSimulationStatus(KeyValue)`, which `HybridSolverTester` and vcell-admin's
  `TestMissingSimData` still call (inventory §2.4)._ _Updated 2026-12-16:_ B6, B8 and B10 were deleted from the
  desktop's document manager in #2582. Three are left (§5.1.1 G16): B14, the `getSimulationStatus(KeyValue)` stub above,
  and D19 and D20, which are methods of the `DataSetController` interface that server classes implement too.
  _2026-12-19 (D-26, #2639):_ every RPC proxy, handler and allowlist entry is removed. HybridSolverTester's remote
  mode and TestMissingSimData use an RMI bootstrap that nothing serves.

_Decided 2026-12-02 (D-25):_ there is no RPC fallback to remove here; the desktop has none. What remains for
Phase 6 is the desktop's RPC paths for features whose v2 group ships last, which are their only path until then. _Amended 2026-12-10 (lead architect):_ the Jan 5 desktop makes no `/api/v0` call; a group's RPC path past Jan 5 is only
its fallback (D-25 point 8). §5.1.1 lists every remaining call site, its owner and its switch.
Lockstep with the server version is what makes the switch without a fallback safe ([`RELEASING.md`](RELEASING.md)).
~~Until those RPC paths are gone, server releases keep them wire-compatible with desktops from the master-line release on (`rpc-wire-compatibility.md`, approved 2026-12-06).~~
_Superseded 2026-12-18 (D-26, §5.1.2): RPC was removed from client and server for the RC without a telemetry threshold; 8.1 desktops are refused; vcell-api's public paths go in January._ The wire-compatibility policy ended with RPC's removal.
The 3D viewer's paths (VTU, FEniCSx bundles, Chombo meshes) move as thin v2 endpoints: [`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md) (decided 2026-12-06).

_Status 2026-12-09 (3D viewer data design step 11):_ the endpoints are built (#2484) and the desktop switch merged off
by default (#2504, `vcell.desktop.dataV2.viewerData`). ~~The RPC wire scope is unchanged (VD-6): D5 (Chombo `getMesh`),
D9–D12 and D21–D23 stay in the gate's live scope after the switch.~~
_Superseded 2026-12-18 by D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no switch; v2 on every site._

### Phase 6b — v1 parity

_Decided 2026-12-05 (lead architect): Phase 6b is accepted, with the scope and the area order below as proposed. All three proposed v1 drops are approved (`forgotLegacyPassword`, `helloworld`, `getLegacyApiToken`); see the manifest's coverage table._

_Added 2026-12-04 at the lead architect's request._ Phases 2–6 replace **v0/RPC**: §4's groups are built
around RPC methods. Nothing in them schedules the areas that exist only in **`/api/v1`**, although style §6.2
says v2 replaces v1 completely ("each v1 endpoint gets a v2 equivalent when its area is worked on; v1 is retired by
telemetry"). The coverage table in the manifest
([`api-v2-migration-manifest.md`](api-v2-migration-manifest.md), "v1 → v2 coverage") measured the gap on
2026-12-04 (master `68fa504b04`): of 60 v1 operations, 2 replaced, 3 partial, 51 not yet, 4 drop (1 decided, 3
PROPOSED). This phase closes it.

**Scope:** every v1 operation the table lists as `not yet` or `partial`, by area. Each area gets its own design
(agreed before any endpoint is built, per the ground rule above), following the style guide, `AccessPolicy` and
the shared-database rule. Order, by callers and risk (accepted 2026-12-05):

| # | Area (v1 operations) | Main callers | Notes |
|---|---|---|---|
| 1 | Documents: BioModel/MathModel save, load, delete, summaries, VCML; geometry and image CRUD; `vcInfoContainer` | desktop, webapp-ng, pyvcell | design: [`api-v2-documents-design.md`](api-v2-documents-design.md) (decided 2026-12-06). The largest and most used; style §10.4 already plans geometry/image access; save is the riskiest write path (shared database, `vc_image` rows #2212) |
| 2 | Users and accounts: `/users/me`, identity mapping (`mapUser`, `mapNewUser`, `unmapUser`), recovery email, magic link | desktop, webapp-ng | style §10.7 plans `GET /api/v2/users/me`; the magic link's emailed URL must move before its v1 route can retire; settles D-18's legacy-token question |
| 3 | Field data writes: upload, analyze, create from simulation, copy, delete, list | desktop | reads are already v2 (FM step 10); writes touch storage and the database |
| 4 | Exports: N5 export, export status by id | desktop, pyvcell | already §4's Export / Bulk results groups (Phase 3); listed here so the v1 routes have an owner |
| 5 | Parameter estimation (`optimization`, 4) | desktop | runs through vcell-rest, messaging and the solver image; design with the messaging plan ([`MESSAGING.md`](MESSAGING.md)) |
| 6 | Publications (6) and `publishBioModels` | webapp-ng, curators | Phase 4 (curation) said "its v2 successor later" |
| 7 | Admin usage, solver input (`getFVSolverInput…`) | admin tools; none found | solver input is a drop candidate if telemetry shows no caller |

**Exit (gate for retiring v1):** every row of the coverage table is `replaced` or `drop` (each `drop` decided),
the v1-calling clients (desktop, webapp-ng, pyvcell, python-restclient, vcell-ai) are moved, and telemetry by client
and version (style §6.3) shows no v1 calls from supported clients for an agreed period. Phases 7–8 then apply to
v1 as they do to v0.

**Not a prerequisite of the master-line prod release** (§5.1): that release needs v0/RPC replaced for the desktop
(Phases 3–6), not v1 replaced; v1 keeps running beside v2 (style §6.2).

### Phase 7 — Deprecation

Announce; add deprecation signals (e.g. `Deprecation`/`Sunset` headers on v0, a client warning for old versions);
watch telemetry by method and client version. ~~Agree thresholds (e.g. no RPC calls from supported versions for N
weeks) before removing anything.~~ _Superseded 2026-12-18 (D-26, §5.1.2): RPC was removed from client and server for
the RC without a telemetry threshold; 8.1 desktops are refused; vcell-api's public paths go in January._ _(2026-12-04,
with Phase 6b; decided 2026-12-05 (lead architect) along with it:)_ the same applies to `/api/v1` once Phase 6b's exit
is met: `Deprecation`/`Sunset` on v1 operations that have a v2 replacement, and removal only on telemetry.

### Phase 8 — Retirement of v0

~~Remove server handlers for unused methods;~~ rehome `HealthService` and admin reports; put redirects (or deliberate
410s) on public v0 URLs per pattern; delete `vcell-api`, the `api` deployment and its ingress route (vcell-fluxcd);
remove ~~`RpcRestlet`'s deserialization path, the `RpcMethodAllowlist` entries of deleted handlers,~~ the vendored
Restlet 2.4.3 artifacts in `lib/maven-repo/org/restlet` (#2261) and the v0 legacy-token machinery (#1979). _Superseded
2026-12-18 (D-26, §5.1.2): RPC was removed from client and server for the RC without a telemetry threshold; 8.1
desktops are refused; vcell-api's public paths go in January._ The server handlers, `RpcRestlet` and
`RpcMethodAllowlist` were removed in #2639 (2026-12-19). What is left for January is vcell-api, its deployment and
ingress route, Restlet and the legacy-token endpoint (`POST /api/v1/users/bearerToken`). _2026-12-21 (D-27):_ vcell-api,
Restlet and the `api` deployment go before the RC instead (v0 on `rest-v0`); the legacy-token endpoint stays for January.

The public-pages track (model pages and downloads, publications, health) can run in parallel from
Phase 2 on, since it has no desktop dependency.

### 5.1 Release plan: rings and cadence

_Agreed with the lead architect, 2026-11-28. The proposed R2 and R3 at the end were replaced by one master-line
release on 2026-12-03 (decision A)._

The phases above say what is built and in which order. This section says how the work reaches
users. Two constraints shape it:

- **The desktop client and the server ship in lockstep.** RPC and Java object serialization tie a
  downloaded client to its server's version, and each site's installers are built in the same CD
  run as its server. Every release a user sees is therefore a client-plus-server release.
- **Production deploys disrupt end users, so they are rare.** Frequent deploys become possible only
  once the desktop no longer needs v0 (Phase 6) and the REST API keeps old clients working
  (§6). Until then, the release cadence is part of the plan, not an afterthought.

**Rings.**

| Ring | Site (`vcell_site`) | Who uses it | Role | How it is released |
|---|---|---|---|---|
| dev | `alpha`, vcell-dev | a small group of stakeholders and developers with Alpha installers | every phase is proven here first; telemetry from current workflows, by client version | full lockstep releases (server plus Alpha installers, `server_only=false`), batched per milestone; Alpha users install the new client |
| stage | `test`, vcell-stage | normally idle | rehearsals of prod releases and deploy mechanics | anything, any time, within the shared-database rules ([`database-design-patterns.md`](database-design-patterns.md)): stage writes to prod's database |
| prod | `rel`, vcell | all users | stable service | rare, scheduled lockstep releases with a named scope (R1, the master-line release, …) |

**Rules.**

1. **Nothing reaches prod without the explicit permission of the lead architect (Jim Schaff),
   asked for first.** This covers every prod release and every server-only prod deploy. Permission
   for one release doesn't carry over to the next, and no person or automation deploys to prod on
   its own initiative.
2. Nothing reaches prod without first running on dev in a full release. A release built from the
   prod-line branch cannot run on dev, which runs master; it is rehearsed as a full release on stage
   instead. (8.1.9.02 went to prod server-only before these rules were written.)
   _Decided 2026-12-05 (lead architect): an accepted exception. An urgent security fix may skip stage, as 8.1.9.02 and 8.1.9.03 did, but it must run on dev first and needs the lead architect's explicit OK each time._
3. A client that calls a new endpoint ships in the same prod release as the server that provides
   it. _Amended 2026-12-02 (D-25):_ facades have no RPC fallback, so lockstep is the only guarantee: a
   desktop is never deployed against a server older than its own version ([`RELEASING.md`](RELEASING.md)).
   (This rule said before: "Facades keep their RPC fallback for at least one prod release (§6) as a
   safety net, not as permission to ship a client ahead of its server.")
   _Decided 2026-12-03 (lead architect, decision B): order and rollback._ A release's installers are published only
   after its server rollout on that site is verified; a server is never rolled back past a release whose desktop is
   already published (roll forward instead); a site's v2 configuration is part of the release
   ([`RELEASING.md`](RELEASING.md), "Order and rollback"). A desktop also refuses to connect to a server older than
   itself, by `GET /api/v2/version` (D-16, decision C; built, #2402).
4. Server-only deploys are for fixes that change no client-visible contract (8.1.9.02 was one). They
   don't replace a lockstep release.
5. No prod release is made just to collect telemetry. Telemetry ships with releases made for other
   reasons.
6. Prod fixes land on the prod-line branch (`vc8.1-prod` today) as well as master. A release built
   from a side branch is merged into the prod-line branch straight away, so the next prod release
   can't drop it (8.1.9.02 was built from `security/rpc-dispatch-8.1` and merged later in #2257).
   _Exception decided 2026-12-02 (lead architect): no production backports._ The authorization hardening and
   correctness fixes #2356, #2375, #2382 and #2388 stay on master only and are not backported to the prod-line
   branch; they reach prod when prod moves to the master line. Until then prod's 8.1 code keeps its existing
   behaviour, including its sharing-group reuse on the shared database (#2356).
   _2026-12-11 (lead architect):_ no 8.1 patches for #2567 or for a second security-relevant fix in error reports;
   the Jan 5 cutover closes both on prod.

~~**Stage is not syncing (recorded 2026-12-01).** Stage's Flux sync has been failing since 2026-09-27. vcell-fluxcd
#71 (the `/api/v2/` ingress route) and #72 (the paging-cursor key `VCELL_API_CURSOR_KEY`) are merged but **not
applied** on stage. R1 cannot be rehearsed on stage (rule 2) until the sync is repaired.~~ _Superseded 2026-12-09 (lead architect):_ stage was
repaired 2026-12-09 (vcell-fluxcd #86).

**Before the first prod release from the master line**, the prod configuration, checks and build items listed in
[`RELEASING.md`](RELEASING.md) ("Before the first prod release from the master line") are done. That release is the
first to serve `/api/v2` on prod.

**When the telemetry starts counting (Phase 0).**

- **Dev:** from the first full dev release after #2254 and #2255 (8.3.5.02). Alpha clients send
  `VCell-Client-Version`, so v0 use is broken down by client version from the start. That is enough to
  check the log fields, rank v0 methods by real use (input to the Phase 2 pilot choice) and see what
  the current desktop still calls.
- **Prod:** ~~from R1. The server logs every v0 call from then on, but only clients installed from R1
  onward identify themselves. Older installs log `client.version=none`, which is itself the measure of
  the long tail. The Phase 7 thresholds ("no calls from supported versions for N weeks") are counted
  from R1, so a later R1 means a later earliest v0 switch-off.~~ _Superseded 2026-12-09 (lead architect):_ counted from the Jan 5, 2027
  master-line release.

**Prod releases so far (recorded 2026-11-30, review round 2).** 8.1.9.02 (2026-11-27) and 8.1.9.03
(2026-11-28) were security releases built from side branches (`security/rpc-dispatch-8.1`,
`security/query-hardening-8.1`), each starting from the previous prod tag. **Neither is R1.** They carry
neither the data-service fix #2248 nor the v0 telemetry #2256/#2268, so prod still has no v0 telemetry, and
the Phase 7 clock hasn't started. Both went to prod without a full release on stage first (rule 2). Whether
that is an accepted exception for urgent security fixes is the lead architect's decision.
_Decided 2026-12-05 (lead architect): accepted, on the terms in rule 2._

**Prod releases.**

- **R1 ~~(parked by the lead architect, 2026-12-02; the next prod release is undecided)~~.** _Superseded 2026-12-09 (lead architect):_ the next prod
  release is the master-line release, 2027-01-05. It carries what is already on the prod line: the data-service fix
  for unresponsive archive storage (#2248) and the v0 telemetry and client identification (#2256), and it
  keeps the 8.1.9.02 RPC fix, which is already live (#2257 merged it into the branch). Moving prod to the
  master line instead is a larger release: it also ships every 8.2.x–8.3.x change and needs its own
  release narrative. The lead architect decides when. A recurrence of the archive-storage freezes is a reason to bring it forward.
- **Master-line release (the next prod release after R1, if any).** _Decided 2026-12-03 by the lead architect
  (decision A); it replaces the proposed R2 and R3._ Carries every desktop v2 switch on master (Phases 2, 4, 5 and
  any built Phase 3 group); every item of [`RELEASING.md`](RELEASING.md) "Before the first prod release from the
  master line" applies. Those items include four build items that must be done first: the version endpoint and
  forced update (D-16, decision C), anonymous-access steps 3–6 (decision E), vcell-rest availability on prod
  (§9, decision D), and D-20 with field values steps 7–10 (`RELEASING.md` item 13, 2026-12-03), so that desktops that
  are not signed in keep viewing public results as 8.1 guests do. 8.1 desktops are refused at this cutover (decision C; `RELEASING.md`, "Moving prod to the
  master line"). Phase 7 deprecation signals start after it, and the cadence can loosen.

**Jan 5 scope (recorded 2026-12-09).** The master-line release is set for 2027-01-05 ([`RELEASING.md`](RELEASING.md)),
with a release-candidate (RC) cut about Dec 29. What it holds for, what it aims at, and what comes after it:

| Group | Item | Owner / state |
|---|---|---|
| (a) prerequisites held for the release | `RELEASING.md` item 4, the event-volume measurement | the main session. **Default interval run, count pending** (measured 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01)): 100-job scan 332752295, 06:40:34Z-07:04:16Z, about 434 progress and data updates in sched in ~23 min; the `vc_eventlog` count needs Jim's read-only query (run-control §5.4). The 5 s run still needs the sched setting change |
| | Oracle session headroom (prod's vcell-rest about 84–85 sessions, plus dev's about 53) | Jim / DBA |
| | Stage rehearsal, about Dec 30 | the main session, with Jim's OK. _2026-12-19 (lead architect):_ stage stays on the new SLURM cluster (slurm26, vcell-fluxcd #97) even while its jobs fail there for a cluster-side reason; it is not reverted. The Dec 30 rehearsal therefore does not check simulation runs; run control is checked on dev, which submits as prod does. |
| | The 3D viewer data B4 located-samples p95 fix (§9.1 of the 3D viewer data design) | fix built (#2515, in 8.3.10.01); ~~re-measurement **pending**: the viewer open does not call B4; to be done by a scripted browser test or 5 manual probes (lead architect, 2026-12-18).~~ **Re-measured 2026-12-19 on dev 8.3.20.01: met**, p50 63 / p95 99 ms against RPC's 56 / 92 ms (server 26 / 51 ms; 3D viewer data design §9.1; #2649). _Since D-26 there is no switch to gate. Decided 2026-12-19 (lead architect, round 13): the measurement does not hold the RC; it is run on dev before the RC (about Dec 29) as a check, and a miss is a performance issue, not a release blocker._ |
| | The signed-in FEniCSx re-measurement after the next dev release | **B1 pass, B4 pending** (measured 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01), desktop, 10 opens per path): v2 852/882 ms against RPC 1,574/1,677 ms (p50/max), on substitute run 326350486 (326268289 not found in the desktop's lists); Chombo and MovingBoundary on v2 only, 0.58-0.66 s p50 per open (3D viewer data design §9.1); **measured 2026-12-18 on 8.3.16.01, on 326268289 itself** (the simulation "bigger" in `movingboundary_cleavage_furrow`): B1 v2 682/730 ms against RPC 1,515/1,695 ms (p50/max, 10 opens per path). B4 still pending |
| | The NS-7 re-measurement of the 173 MB and 612 MB `.ida` reads, after #2505 is released | **done, pass: measured 2026-12-17 on 8.3.15.01.** v2 p50/p95 133/206 ms vs RPC 176/316 ms (173 MB) and 325/577 vs 457/1,139 ms (612 MB); gzip 0.94 and 0.90 × RPC; bit-equal (non-spatial design §7.3) |
| | The RC cut, about Dec 29 | the main session, with Jim's OK for prod |
| | ~~Prod's `viewerData` setting, decided at the RC (D-25 point 7). _2026-12-10:_ decided Dec 22–26 with every other group's switch (§5.1.1)~~ _Moot since D-26 (2026-12-18): no switch; v2 on every site._ | Jim |
| | ~~The time-series desktop switch's default. _2026-12-10:_ decided Dec 22–26 (§5.1.1)~~ _Moot since D-26 (2026-12-18): no switch; v2 on every site._ | Jim |
| | _Added 2026-12-17:_ the dev measurements the other switches' designs require (measured 2026-12-17 on 8.3.15.01 where anonymous reads allowed; signed in 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01)) | **Time series (TS §6.4): not met**, v2 alone measured signed out (RPC D16/D4 refuse the guest); found: a whole-window time plot of a large result is over the work cap even signed in (the facade splits it), a cold window can hit the 30 s storage timeout, and signed-out splits meet the anonymous rate limit (time-series design §7.3). _Fixed in #2617 (2026-12-17), not yet re-measured:_ all three came from the read and its measure, not the caps: the reader opened every zip of the run (and read every entry's local header) for any window, its skips read every byte they passed, and the work was counted as whole fields where six points read a few pages; after the fix the C1 plot of 22402940 is estimated at 12.3 million values (was 796 million), 12 requests of at most 512 saved-time files (was ~24), ~2 D-20 tokens each (was ~33); 260475134, 2 requests (was 301). Re-measure after the next dev release (time-series design §7.3's list). _Signed-in RPC side (2026-12-18, desktop, before #2617 reached dev):_ 148580126 plots in 0.65-0.81 s (n=3); on 22402940 and 260475134 the RPC plot **times out** at 30 s (n=1 each); found: a 0-variable time-series request from the Time Plot window (client bug, both paths). ~~**Exports: miss** on all 7 formats, v2 1.5-3.3 × RPC (budget 1.2 ×; a fixed ~5 s of queue and event-feed latency), n=3; files equal except CSV header lines (exports design §7.4).~~ _Decided 2026-12-18 (lead architect):_ the export budget is absolute, **v2 ≤ RPC + 5 s** (was ≤ 1.2 × RPC), and the desktop polls the event feed every 1 s while an export is outstanding (`vcell.desktop.events.exportPollMillis`, 30 min ceiling; with the events switch on). **Exports, re-judged against RPC + 5 s (medians, n=3): pass on 3 of 7** (UCD +4.5 s, VTK image +3.4 s, PLY +3.0 s), **miss on 4** (CSV +8.8 s, HDF5 +6.1 s, NRRD +6.0 s, VTU +5.8 s); measured with the 3 s poll, so **the 1 s poll needs a dev re-measure** (it saves about 1 s on average, up to 2 s: at 1 s VTU would pass, HDF5 and NRRD only near the 2 s maximum, CSV not at all); files equal except CSV header lines (exports design §7.4). _Cause found 2026-12-18 from the soak's logs (exports design §7.4, "Where the v2 time goes"):_ not the queue (X1 to the exporter's start under 50 ms) but the event feed's 5 s settle window plus the poll's phase (5-8 s from the completion recorded to the desktop seeing it, every format), which the 1 s poll does not remove, and for CSV also an export pod reading without a cache (a 26-time run 1-4 s longer than RPC's). _Fixed (#2623), not yet re-measured:_ the facade reads X2 as the export runs, on the poll's tick (once a tick while the export is young), and the export pod keeps its datasets read (`vcell.export.cache-datasets`, 20); expected v2 ≈ RPC + 0-1 s at the 1 s poll, every format within the budget. **Post-processing P1: pass**, n=5; **P2/P3: pass** (2026-12-20, dev 8.3.20.01, public Tutorial_FRAP_with_microscopy, against an absolute ~1 s budget since RPC is gone: p50 138-334 ms on every item, p95 under 1 s except one 1.5 s read of a 3D time series; exports design §7.4). **Non-spatial D8: pass** (v2 420/454 vs RPC 616/679 ms, n=10); **D7: pass** (2026-12-20, dev 8.3.20.01, public Actin-SpringSaLaD-with-batch, all 7 batch tables: whole batch read p50 275 / p95 352 ms against an absolute ~1 s budget; non-spatial design). Non-spatial D6/D25: within budget. For post-processing P2/P3 and non-spatial D7: _Since D-26 there is no switch to gate. Decided 2026-12-19 (lead architect, round 13): the measurement does not hold the RC; it is run on dev before the RC (about Dec 29) as a check, and a miss is a performance issue, not a release blocker._ |
| | _Added 2026-12-18:_ re-measurement on 8.3.16.01 (#2611, #2612, #2617, #2620-#2623) | **Exports: pass, all 11 formats** against v2 ≤ RPC + 5 s (medians, n=3): the 7 data formats and, over v2 for the first time, GIF, animated GIF, JPEG and QuickTime. v2 is at or below RPC on 8; CSV is +4.76 s, passing by 0.24 s. Files are identical, the CSV header included; images and animations decode to identical frames, so the server masks match the desktop's (exports design §7.4). **Time series: pass**, 12 / 2 / 1 requests per two-variable plot on 22402940 / 260475134 / 148580126, with no `413`/`429`/`503`. Cold 22402940 takes ~3 min (16-19 s per 512-file window, no timeout); warm takes 1-3 s, against RPC's 18-28 s (RPC n=1, warm storage; time-series design §7.3). **FEniCSx B1 on 326268289: pass** (row above). **Retention sweep:** one run on dev, 0 expired, nothing removed. Found: a client export-history error on UCD/VTK/VTU/PLY completions, logged only |
| | Q-12 reach (#2510): merges now and ships with the RC (Jim, 2026-12-09) | done: #2510 merged 2026-12-10 (in 8.3.11.01) |
| | The Chombo mesh read over v2 whatever the `viewerData` switch, keeping signed-out Chombo viewing (Jim, 2026-12-09) | built: #2520 (`SimulationDataV2Facade.chomboMesh`, in 8.3.10.01) |
| (b) aimed at Jan 5, not held | the non-spatial desktop switch (NS-6), starting now; the time-series desktop switch (TS-9), after #2511; the post-processing switch (PP-7) | built (2026-12-16): NS-6 (#2521, gate #2522), TS-9 (#2528, #2553), PP-7 (#2554, in 8.3.13.01); prod's settings Dec 22–26 |
| | _Added 2026-12-10 (lead architect; §5.1.1):_ the exports desktop switch (EX-11 reversed); the species/reaction dictionary's thin v2 port (D-21 amended); the desktop's events on the v2 feed (EV-1, and the v0 poll's end, EV-2); error reports on v2 (CD-118); and the other rows of §5.1.1's gap table | exports, dictionary, EV-1, CD-118 builders; §5.1.1 names each row's owner |
| (c) after Jan 5 | documents steps 3 and later; pyvcell's v2 reads; N5 under random keys; vcell-fiji follow-ups; Phase 6b beyond Q-12. _2026-12-10:_ exports and EV-1 moved to (b); the rest of the identity desktop (ID-6, B1) is a row of §5.1.1 | |
| (d) removed for Jan 5 | _2026-12-10 (lead architect):_ the testing framework's desktop UI (B5 apart from `ModelGeometryOP`, B15–B17); its tables and server handlers stay (D-21) | the dictionary builder |


### 5.1.1 RPC-free Jan 5

_Decided 2026-12-10 (lead architect)._

**The goal.** The Jan 5, 2027 master-line desktop makes **no RPC call** (`/api/v0/rpc`) and **no other `/api/v0`
call**. It uses only `/api/v1` and `/api/v2`.

- ~~RPC past Jan 5 is only a per-group **fallback**, for a group whose v2 path is not ready (D-25 point 8).~~
  _Superseded 2026-12-18 (D-26, §5.1.2): there is no fallback; the RC has no RPC, client or server._
- Every existing desktop, 8.1 and older, stops working on Jan 5 (decision C; `RELEASING.md`, "Moving prod to the
  master line").
- **The desktop released on Jan 5 is prod's minimum client version** (`VCELL_CLIENT_MINIMUM_VERSION` set to that
  release's exact version, `RELEASING.md`). _Decided 2026-12-16 (lead architect), replacing "no minimum at the Jan 5
  deployment"._ So every desktop that connects to prod after the cutover has the Jan 5 math language and the Jan 5
  contracts. It is set in its own vcell-fluxcd change, after the installers are published and verified downloadable.
- The release candidate (RC) is cut about Dec 29.

**Rulings that go with it** (same day):

- **EX-11 reversed:** the exports desktop switch is aimed at Jan 5, not after it (exports design EX-11).
- **Species/reaction dictionary** (B8–B10, B12, B13, B18): a thin v2 port before the RC (D-21).
- **Testing framework** (B5 apart from `ModelGeometryOP`, B15–B17): its desktop UI is removed; the tables and the
  server handlers stay (D-21).
- **v0 `/events`:** the desktop moves to the v2 events feed (identity and events design EV-1) before the RC.
- **v0 `/contactus`:** error reports move to the v2 error-report endpoint (contract defaults CD-118; #2545, desktop
  #2546).

**After the cutover** (_2026-12-12, lead architect_): the transitional RPC-shaped `/api/v2` operations (style guide
§0) are replaced by properly decomposed resources designed to the style guide. That work is **post-cutover**: it is not a
prerequisite of the RC or of Jan 5, and until it is done those operations are neither copied nor extended.

**The fallback rule.** _Superseded 2026-12-18 (D-26, §5.1.2): RPC and its wire gate were removed; the desktop
has no switch; v2 on every site. Rules 1–6 are kept below as history._

1. ~~Each group has one desktop switch. Its **on** position is v2; its **off** position is the group's RPC (or v0)
   path, unchanged. A group still on RPC at the RC has no switch, and RPC is its only path (D-25 point 3).~~
2. ~~Each switch reaches the installers through a per-site gate (`docker/build/installers/README.md`): on for dev
   (`alpha`) and stage (`test`); for prod (`rel`) the lead architect decides **Dec 22–26**, before the RC, from the
   dev soak. _Exception (Jim, 2026-12-11):_ the exports switch (G7) is on for dev only; stage turns it on together
   with its export endpoints and the `exportdir-v2` mount, when the prod default is decided (Dec 22–26).~~
   _2026-12-18:_ the v2 retention sweep is on for dev (lead architect; vcell-fluxcd #93). Stage's v2 export
   endpoints and export-v2 mount are on (vcell-fluxcd #99, for the D-26 RC); prod's come with #75.
3. ~~A switch chooses the group's path before any call. A failed v2 call is reported, never repeated over RPC (D-25
   point 1).~~
4. ~~While a group can be switched off on some site, or in a user's `vmoptions`, its RPC methods stay in the wire
   gate's live scope (`rpc-wire-compatibility.md`, deleted: its policy ended with RPC's removal, D-26). They leave
   it as EX-10 and PP-5 describe: once `VCELL_CLIENT_MINIMUM_VERSION` passes a release whose desktop no longer has
   that RPC code.~~
5. ~~The v0 `/events` poll belongs to the fallback of two groups: exports (completion of an RPC export reaches the
   desktop only through v0) and time series (an RPC "background" time series delivers its result only through v0).
   A signed-in session polls v0 only while one of those two switches is off (EV-2, amended).
   _As built (EV-1, `vcell.desktop.eventsV2`):_ v0 is read only while such an RPC is outstanding (an RPC export until
   its completion, a background time series while in flight), not for as long as a switch is off; see the identity
   and events design §5.3. A background time series's result comes in the RPC reply; v0 carries only its progress.~~
6. ~~**The check:** on dev, the RC build with every switch on is driven through the gap table's features, and the v0
   telemetry (#2254, by `VCell-Client-Version`, counting only `VCell-Client: vcell-desktop`) must show no `/api/v0`
   request from that build. A client built from source and started by `tools/debug-bridge/launch-client.sh` reports
   the server's version but names itself `vcell-desktop-source` (or its `--client-name`), so it is not counted. As a negative
   control, one switch is turned off and its group's RPC methods must then show up.~~
   _Superseded 2026-12-18 (D-26, §5.1.2): there are no switches; the RPC-free check is `RELEASING.md` item 16, with
   the scripted desktop soak (`tools/desktop-soak/`) and the 8.1 refusal as its negative control._

**The audit** (2026-12-10, from the code on master `6064e9e710`: vcell-client, vcell-apiclient and the vcell-core
client paths they load). Every place the desktop can still reach `/api/v0`:

- `VCellApiClient.sendRpcMessage` (`/rpc`), reached through `RemoteProxyRpcSender`;
- `VCellApiClient.getEvents` (`/events`), reached through `AsynchMessageManager`;
- `ErrorUtils` (`/contactus`), both report layouts.

Nothing else in these modules builds a `/api/v0` URL. The RPC methods behind `/rpc` come from three facades:

- `LocalDataSetControllerMessaging` and `SimulationDataV2Facade` (data);
- `LocalUserMetaDbServerMessaging` and `DocumentFamiliesV2Facade` (database);
- `SimulationControllerV2Facade` (dispatch).

A session that is not signed in sends no token: `NotSignedInRpcSender` refuses RPC and v0 `/events` locally, and
there is **no guest bearer token path** in the desktop.

"Switch" names the desktop property and its per-site default: on for `alpha` and `test`, off for `rel`, unless noted.

_Table refreshed 2026-12-11 against master `7d73223dd8`._ Release 8.3.11.01 was cut from `d8b2d43349`; release
8.3.12.01 was cut from `99af77baea` and is live on dev and stage. "Release D" is the next dev release, about Dec 16–17.
_Refreshed 2026-12-16 against master `ad7fda0414`:_ the four desktop PRs aimed at release D (#2554, #2556, #2546,
#2574) shipped earlier, in 8.3.13.01. Dev and stage run 8.3.14.01; 8.3.15.01's CHANGELOG is on master and its release
is in progress. The 2026-12-16 notes in the rows below give what changed.

| # | Call (inventory id) | Desktop feature | v2 / v1 path; desktop use today | To remove from the desktop | Owner |
|---|---|---|---|---|---|
| G1 | D1–D3, D5, D13–D15, D24 | data viewers, field viewer, field data viewer | v2, used: `vcell.desktop.dataV2` (default on, every site; #2428, #2439) | done; the facade's edge cases are G2 | — |
| G2 | D15, D5, D13 edge cases routed to RPC with every switch on: (a) D15 of a post-processing variable or a post-processing function; (b) a finite-volume mesh the server answers `unsupported-mesh`, and variables of kind point, contour or non-spatial; (c) field data: D15 of an `OutputContext` function not stored with it, and D13; (d) any results format other than finite volume, Chombo and moving boundary (COMSOL, dead) | the main data viewer (a); rare datasets (b–d) | (a) the server serves post-processing image variables through `field-values` since VD-5 (#2484); the facade does not use it on master. (b–d) no v2 path. _2026-12-11:_ stored **point** variables are served by `field-values` and `time-series/query` (FM-20; #2572, in 8.3.12.01) | (a) read them over `field-values`, as VD-5 intended; (b–d) refuse locally with a message, as the time-series design does for contours. _2026-12-11:_ (a) and point variables (D15 over `field-values`) are built in #2554, release D (~Dec 16–17). _2026-12-16:_ #2554 merged 2026-12-13, in 8.3.13.01. **Ruled** (lead architect, 2026-12-11): `nonspatial` and `undetermined` variables are refused locally with VCell's own message, no RPC path (FM-21; built in #2554). **Built** to the 3D viewer data design §10 (#2608): field data with an `OutputContext` function over v2 (E2); D13 of field data, and D5/D15/D13 of COMSOL and non-spatial results answered without RPC (refused, or RPC's own `null` for a non-spatial D5). _Decided 2026-12-16 (lead architect): refused locally; supersedes CD-20_ (which had kept unsupported meshes and contour variables on RPC): with `vcell.desktop.dataV2` on, the facade refuses every remaining edge with a message saying what is not available for this kind of data and why, and makes no RPC call: a mesh the server answers `unsupported-mesh`, a mesh of a kind other than cartesian or moving boundary, the mesh of Chombo field data; D15 of contour and contour-region variables, point functions, kinds this client does not know, post-processing functions of another kind, and post-processing or point variables of field data; D5, D15 and D13 of a results format this client does not know (3D viewer data design §10). With the switch off they are RPC's, as before. `MergedDataInfo` and `VCSimulationDataIdentifierOldStyle` never reach the facade from the desktop (Virtual FRAP's merged data is read locally; evidence in the facade's class comment) | post-processing builder (PP-7): (a), point and non-spatial built in #2554; §10's edges in #2608; the rest refused in #2611 (2026-12-16) |
| G3 | D9–D12, D21–D23 | 3D viewer (FEniCSx, Chombo and moving-boundary VTU) | v2: `vcell.desktop.dataV2.viewerData` (#2504, #2509) | ~~prod default; then delete the RPC branch~~ | done; ~~prod default by Jim~~ _Moot since D-26 (2026-12-18): no switch; v2 on every site._ |
| G4 | D6–D8, D25 | non-spatial results (ODE, stochastic, NFSim, SpringSaLaD) | v2: `vcell.desktop.dataV2.nonSpatial` (#2521, #2522) | ~~prod default~~ | done; ~~prod default by Jim~~ _Moot since D-26 (2026-12-18): no switch; v2 on every site._ |
| G5 | D16, D4 | time plots, region statistics, kymographs, line scans; field viewer `/timeseries`, `/stats`, `/kymograph` | v2 server built (#2511, #2525; in 8.3.11.01). Desktop merged: #2528 and #2553 (both in 8.3.12.01), switch `vcell.desktop.dataV2.timeSeries` (gate `VCELL_TIMESERIES_V2_ENABLED`). #2553 moved two of #2528's RPC cases to v2: requests over one query's caps (split into several queries) and statistics of region variables (computed in the facade from v2 values, with RPC's arithmetic) | _Decided 2026-12-16 (lead architect): refused locally._ With its switch on, D16 and D4 send nothing to RPC: other formats (COMSOL, non-spatial, and formats this client does not know), contour selections (D4), and line scans (D4) of a `nonspatial` or `undetermined` variable (which reached no RPC either, but failed with a `RuntimeException` or the server's `400`) are refused with a message, no RPC call. Crossings on a volume-region variable (D16 kymographs, D4 line scans across a membrane) are **served from v2 in the facade** (option A, 2026-12-16): the crossings are not sent and the region values come back unadjusted, because RPC's adjustment there is an index-confusion artefact that fires only on coincidental lines, where RPC adjusts by mistake or throws (time-series design §6.3a). **Ruling pending** on the NaN rule for region statistics only (#2553 keeps RPC's arithmetic for region variables, which differs from TS-7's rule for ordinary variables) | #2528, #2553 (merged); #2611 (2026-12-16); the NaN ruling |
| G6 | D18 | post-processing tab, "Data Processing Output" statistics plot, VirtualFRAP import | v2 server merged, all in 8.3.12.01: #2532 (reader fixes, PP-5 wire samples), #2536 (P1–P3), #2557 (P1 statistics a page at a time), #2558 (reader: VirtualFRAP's all-times import works again), #2566. Desktop facade: #2554 (release D), switch `vcell.desktop.dataV2.postProcessing`. _2026-12-16:_ merged 2026-12-13, in 8.3.13.01 | the desktop facade (exports design §6, build step 11 for post-processing) behind its own switch. _2026-12-11:_ merge #2554, aimed at release D (~Dec 16–17) | post-processing builder (PP-7) |
| G7 | D17 (every format but N5) | exports (`ClientExportController`) | design decided. _2026-12-11:_ server built, all in 8.3.12.01: job table #2550 (DDL applied to the shared database 2026-12-11; `request` and `problem` stored as ASCII, #2562), DTOs #2561, X1–X3 #2569 (behind `vcell.api.data.exports.enabled`, default off), the export pod #2570, its own Artemis address `export.request.v2` #2573. On dev only: `export-v2`, a sibling of `export` on the primary volume (vcell-fluxcd #87), mounted at `/exportdir-v2`, read-write on the export pod and read-only on rest-data and the endpoints switched on (vcell-fluxcd #88). Not built: display masks (§4.2), N5 under random keys (step 9). _2026-12-17:_ the retention sweeper (§4.5) is built, off by default (it only reports what it would remove); it runs on no site without the lead architect's OK, per site (EX-9 ruling of 2026-12-11). Desktop #2574: switch `vcell.desktop.dataV2.exports` (gate `VCELL_DATAV2_EXPORTS_ENABLED`: on for dev only; stage with its endpoints, at the prod decision Dec 22–26, fallback rule 2) sends tables (CSV, HDF5) and volumes (NRRD, UCD, VTK, PLY) to v2; images and animations stay on RPC until the export pod computes display masks (exports design §4.2), N5 on v1 until step 9. _2026-12-12:_ end-to-end on dev passed (one export per routed format through X1 and X3, files under `/exportdir-v2` byte-identical to the downloads, no `makeRemoteFile`; a GIF still on RPC). _2026-12-16:_ #2574 is in 8.3.13.01. ~~**Ruling pending:** with the switch on, GIF, JPEG, animated GIF and QuickTime exports still go to RPC `makeRemoteFile` (exports design §6, "As built") until the export pod computes display masks, which is not built~~ _2026-12-16 (PR #2612):_ display masks built (the export pod computes each image and animation variable's mask as the desktop does, exports design §4.2 "As built"), and the facade sends GIF, JPEG, animated GIF and QuickTime to X1 too. With the switch on, no export of a simulation's results goes to RPC (N5 on v1, which the goal allows), so G7 no longer needs v0 `/events` or the legacy token | the export facade (exports design §6) behind its own switch. N5 is on v1 `exportN5` today, which the goal allows. _2026-12-11:_ merge #2574, aimed at release D (~Dec 16–17) (merged 2026-12-12); for prod, the `export-v2` directory, the export pod's sizing (step 8) and the endpoints switch, each with its own permission | exports builder |
| G8 | B1 `getSpecialUsers` | power-user checks: the scan-count limit (`SimulationWorkspace`), solver options (`SolverTaskDescriptionAdvancedPanel`) | `GET /api/v2/users/me` built (#2508); desktop identity facade (identity design step 3) not built | step 3 (§6 of that design: the facade answers the caller's own claims from `users/me`) | EV-1 builder. **As built** (#2560, in 8.3.12.01): switch `vcell.desktop.identityV2` (gate `VCELL_IDENTITY_V2_ENABLED`, on for dev and stage, off for prod until the RC decides); with it on, `getSpecialUsers` answers from `users/me`, no RPC |
| G9 | the legacy token: `getLegacyApiToken` (v1) at every signed-in connect (`RemoteProxyVCellConnectionFactory`) | the RPC and v0 `/events` credential; also the connection's user key | a v1 call, so the goal allows it; `users/me` gives the user key (ID-6) | ID-6 with G8; then request the token only when a group on its fallback needs it | with G8. **As built** (#2560, same switch as G8): the user from `users/me`; the token is requested at the first RPC or v0 `/events` read, so with every other switch on (events included) it is never requested |
| G10 | B9, B12, B13 (`getUserReactionStepInfos`), B18; B8 and B10 only through `ClientDocumentManager` methods with no caller | species and reaction search (`DatabaseSearchPanel`, `SpeciesQueryPanel`), the reaction wizard (`DBReactionWizardPanel`) | v2 server built (2026-12-10; `/api/v2/dictionary/…`, database-families design §2.9; #2555, in 8.3.12.01; the RPC methods check the same read access since #2567). Desktop: ~~draft~~ #2556 (merged 2026-12-12, in 8.3.13.01), switch `vcell.desktop.dictionaryV2` (gate `VCELL_DICTIONARY_V2_ENABLED`; on for dev and stage) | thin v2 port (D-21, amended) behind its switch; delete the dead B8 and B10 paths (G16; deleted 2026-12-11). _2026-12-11:_ merge #2556, aimed at release D (~Dec 16–17) | dictionary builder |
| G11 | B5 (every `TestSuiteOP` but `ModelGeometryOP`), B15, B16, B17 | testing framework window (`ClientMDIManager`, `TestingFrameworkWindowManager`) | none, by decision | remove the UI (D-21, amended). This also removes the desktop's only remote merged datasets (`MergedDataInfo`; DM-16), which go to RPC | **built 2026-12-10 (#2551, in 8.3.12.01)**: the UI removed; server handlers and tables kept |
| G12 | S4 `getSimpleJobStatus` | the jobs dialog (`ViewJobsPanel`) | v2 #7 `listMySimulationJobs`, used for every query the dialog builds (it names the caller and sets only job states and an optional submit range). The RPC branch is reached only with no caller, i.e. not signed in, where it is refused locally | replace the RPC branch with a refusal; move S4 to `PROXY_METHODS_NOT_LIVE` | **built 2026-12-10 (#2551, in 8.3.12.01)**, with the testing-framework removal |
| G13 | v0 `/events` | the signed-in session's heartbeat; completion of RPC exports; results of RPC "background" time series; broadcasts from `tools/release/send-broadcast.sh` | v2 `listMyEvents` and the announcement are already polled (run-control 8b). _2026-12-11:_ EV-1 built (#2552, in 8.3.12.01), switch `vcell.desktop.eventsV2` (gate `VCELL_EVENTS_V2_ENABLED`): the v2 poll is the heartbeat, and v0 is read only while an RPC export or an RPC background time series is outstanding. _2026-12-18 (lead architect):_ the switch is on for every site, prod included (`serverconfig-uch.sh` REL), so the Jan 5 desktop does not poll v0 `/events` | EV-1 (v2 poll as the heartbeat; built, #2552), then EV-2 (stop the v0 poll), gated on the export and time-series switches (fallback rule 5). From then on, operators reach master-line desktops with the v2 announcement only. _2026-12-11:_ the operator tool sends it, `send-broadcast.sh --to v2` (or `--to both` while 8.1 desktops remain; `tools/release/README.md`, "Notices to desktops"), with an administrator's access token from the site's Swagger UI (#2571, in 8.3.12.01): this closes the broadcast gap. What is left of v0 `/events` is fallback rule 5's: it ends when no export (G7) or time series (G5) goes to RPC. _2026-12-17:_ with their switches on, neither does (#2612, #2611), so with every switch on v0 `/events` is never read. The pyvcell command-line tool with durable sign-in (pyvcell #81) comes after the RC; until then operators use `send-broadcast.sh --to v2|both` (#2571) | EV-1 builder (EV-1 built) |
| G14 | v0 `/contactus` | error reports (`ErrorUtils`), signed in or not | v2 `POST /api/v2/support/error-reports` (#2545, in 8.3.12.01; mailed from `"vcellserver" <VCELL_SMTP_EMAILADDRESS>`, 2026-12-13, after the bare name of #2576 was found to stop every delivery); desktop #2546 (merged): `vcell.desktop.errorReportsV2` | desktop merged (#2546); the sender fix (#2596) then a test report on dev with the lead architect's OK. _2026-12-16:_ #2546 is in 8.3.13.01 and #2596 in 8.3.14.01; a test report on dev was answered `202` on 2026-12-15; its delivery awaits the lead architect's inbox check | CD-118 builder |
| G15 | S1–S3, B2, B6, B11, B19–B23, `ModelGeometryOP`; `/swversion` | run control, status, sharing, curation, references, preferences, geometry lookup; version check | v2, used, no RPC path (D-25; #2390, #2402) | — | done |
| G16 | dead client stubs: B6 and B8/B10 in `ClientDocumentManager`, D19 and D20 in `LocalDataSetControllerMessaging`, B14 in `HybridSolverTester` (a vcell-core tool not reachable from the desktop UI) | none | — | delete with Phase 6's dead-stub cleanup. _2026-12-11:_ **B6, B8 and B10 deleted** (`DocumentManager` and `ClientDocumentManager` only; the proxies, `LocalUserMetaDbServerMessaging`, the server handlers and the wire gate unchanged). **Left:** D19 and D20 are methods of the `DataSetController` interface, which vcell-core's `LocalDataSetController` (used by vcell-server's `LocalVCellConnection`) and four other classes implement, and two vcell-apiclient tests (`IdentityV2HttpTest`, `NoTokenSessionHttpTest`) call D19 as their RPC; so they are not client-only. B14: `HybridSolverTester` reaches `getSimulationStatus` through an RMI `VCellBootstrap` lookup that nothing in the repository serves, not through `/api/v0`, and vcell-admin's `TestMissingSimData` still calls the same proxy method; whether to delete the tool's remote mode is undecided. B14 closed: _2026-12-19 (D-26, #2639):_ every RPC proxy, handler and allowlist entry is removed. HybridSolverTester's remote mode and TestMissingSimData use an RMI bootstrap that nothing serves. | main session, after the RC |

Paths checked and found free of `/api/v0`: sign-in (Auth0 and v1 identity mapping), startup (`GET /api/v2/version`,
v2 preferences), documents (v1), field data (v1 writes, v2 reads), parameter estimation (v1 `optimization`),
publications (v1), the BioModels database browser (an external service), and the field viewer's loopback server.

**Where the goal is at risk for Dec 29** (for the lead architect's Dec 22–26 decisions):

- **G7, exports**, is the largest. Its prod prerequisites each need their own permission: the DDL on the shared
  database (applied 2026-12-11, #2562); `export-v2`, a sibling of `export` on the primary volume (vcell-fluxcd #87),
  mounted at `/exportdir-v2`, read-write on the export pod and read-only on rest-data (dev only so far); and the
  export pod's sizing. Its fallback also keeps v0 `/events` alive (fallback rule 5). EX-11's original reasoning still holds: Jan 5 desktops can export over RPC
  and v1 as today, and there is no parity gap with 8.1 guests.
  _2026-12-11:_ the server steps through the export pod are built (8.3.12.01) and switched on for dev only (vcell-fluxcd
  #88). Still to come: the desktop facade (draft #2574), and on prod the `export-v2` directory, the export pod's
  sizing and the endpoints switch. N5 under random keys, display masks and the retention sweeper are not built.
  _2026-12-16:_ the desktop facade is merged (#2574, in 8.3.13.01). ~~**Ruling pending:** GIF, JPEG, animated GIF and
  QuickTime exports still go to RPC `makeRemoteFile` with the switch on, until display masks are built.~~
  _2026-12-16 (PR #2612):_ display masks are built and images and animations go to v2: with the exports switch on,
  no export goes to RPC, so G7's half of fallback rule 5 (v0 `/events` for an RPC export's completion) and its use of
  the legacy token are gone. ~~**Not gone overall:** with every switch on, G5's and G2's remaining RPC cases still send
  RPC, which requests the legacy token at its first call (G9 as built), and a G5 background time series on RPC still
  reads v0 `/events` while in flight (`V0EventsOnDemand`). v0 `/events` and the legacy token end with those rulings,
  not with G7.~~ _2026-12-17 (PR #2611):_ G2's and G5's last RPC cases are refused or served from v2, so with every
  switch on no data group sends RPC, and with it the data's need for v0 `/events` and the legacy token ends too.
  Checked in the code: the data facade calls RPC only with its switch off or for an identifier that is not a
  simulation's results or keyed field data, which no desktop code sends it (the facade's class comment);
  `V0EventsOnDemand` reads v0 only while an RPC it was handed is in flight (`beforeRpc`: a background D16
  `getTimeSeriesValues` or a D17 `makeRemoteFile`); and with the identity switch on the legacy token is requested
  only by an RPC `POST` or a v0 `/events` read (`VCellApiClient.legacyToken()`, `requestLegacyTokenWhenNeeded`).
  Still on prod's list: the `export-v2` directory, the export pod's sizing and the endpoints switch.
- **G5** and **G2** are RPC-free only once their edge cases are served or refused. Today, a switch turned on still
  sends those requests to RPC.
  _2026-12-11:_ served since: over-cap time series and region-variable statistics (#2553), point variables (server
  #2572; desktop in draft #2554). Refused by ruling: `nonspatial` and `undetermined` variables (#2554). **Ruling
  pending:** unsupported meshes, contour variables and contour selections, point functions, field data with an
  `OutputContext` function, D13 of field data, COMSOL, line scans of non-spatial variables, crossings on region and
  volume-region variables, and the NaN rule for region statistics.
  _2026-12-16:_ #2554 is merged (8.3.13.01). Every ruling above is still pending. ~~And so is G7's: GIF, JPEG,
  animated GIF and QuickTime exports, which go to RPC with the exports switch on.~~ G7's is no longer needed (display
  masks built, PR #2612).
  _Decided 2026-12-16 (lead architect): refused locally; supersedes CD-20._ Every G2 and G5 edge above is refused by
  the facade with a message, no RPC call (field data with an `OutputContext` function and D13 of field data were
  already done in #2608), except G5's crossings on a volume-region variable, which are served from v2 in the facade
  (option A; time-series design §6.3a): with every switch on, G2 and G5 are RPC-free (#2611). Only the NaN rule for
  region statistics is still pending (it is not an RPC path).
- **G8 and G9** were built by the EV-1 builder behind their own switch, `vcell.desktop.identityV2`: a separate switch from events, because a `users/me` failure blocks sign-in and so needs its own prod kill switch. G12 is built (#2551).
  _2026-12-11:_ G8 and G9 (#2560), G11 and G12 (#2551) and EV-1 (G13, #2552) are in 8.3.12.01; the G13 broadcast gap
  is closed (#2571).
- ~~**Open for release D (~Dec 16–17)**, each now that its server side is on dev in 8.3.12.01: #2554 (post-processing,
  point routing, the `nonspatial`/`undetermined` refusal), #2556 (dictionary), #2546 (error reports), #2574 (exports),
  and #2578 (FEniCSx 0.3.0: moving boundaries on image geometries; the server image is pinned to 0.3.0 on dev and stage
  by vcell-fluxcd #89, not yet on prod).~~
  _2026-12-16:_ #2554, #2556, #2546 and #2574 shipped in 8.3.13.01, with #2578. FEniCSx is now at vcell-fenics 0.4.1
  (#2602, with `normalZ()` in #2603; in the 8.3.15.01 CHANGELOG): the server image is pinned to 0.4.1 on dev and stage
  by vcell-fluxcd #91 and on prod's cutover branch, vcell-fluxcd #75 (a draft that merges at the cutover). Error
  reports were fixed by #2596 (8.3.14.01): a test report on dev was answered `202` on 2026-12-15, and its delivery
  awaits the lead architect's inbox check. ~~**Still open:** the G2 and G5 rulings (G7's was resolved by building
  display masks, PR #2612, 2026-12-16);~~ the G2 and G5 rulings are decided and built (#2611, 2026-12-17: refused
  locally, crossings on a volume-region variable served from v2), and G7's was resolved by building display masks
  (#2612): with every switch on, the data groups send no RPC. **Still open:** the dev measurements (§5.1, group (a)).

### 5.1.2 RPC-free RC (D-26)

_Decided 2026-12-18 (lead architect)._ The release candidate (about Dec 29) holds the whole removal, so the build
rehearsed on stage (about Dec 30) is the build that deploys on Jan 5. Prod keeps its 8.1 images, RPC included, until
the cutover; master does not need RPC for it.

**In the RC:**

1. **Desktop: `/api/v1` and `/api/v2` only.** The RPC and v0 client code goes: the facades' RPC branches,
   `RemoteProxyRpcSender` and the RPC proxies the desktop loads, `AsynchMessageManager`'s v0 `/events` poll,
   `ErrorUtils`' `/contactus`, and the legacy-token fetch at connect (G9). The desktop switches of §5.1.1 go with
   their off positions, and so do the installer gates in `serverconfig-uch.sh`.
2. **vcell-api keeps only public reads, served in-process.**
   - `/health`: its canary starts its simulation through a run request in the database, as v2 run control does,
     not over `simReq`.
   - `/simstatus`, `/simtask`: read from the database only.
   - `/simdata/{id}` and `/simdata/{id}/jobindex/{n}`: read in-process with `DataSetControllerImpl`, as rest-data
     reads (lead architect, 2026-12-19).
   - v0 `startSimulation` / `stopSimulation`: `410 Gone`.
   - Model pages, downloads and publications already read the database in-process; unchanged.
3. **Server RPC removed:** `RpcRestlet`, `EventsRestlet`, `ContactUsRestlet` and the RPC proxies in vcell-api; the
   data and db services (`SimDataServer`, `DatabaseServer`) and their `dataReq`/`dbReq` queues; sched's `simReq`
   consumer; `RpcMethodAllowlist`, the wire-compatibility gate and `rpc-wire-compatibility.md`;
   the legacy-token machinery (#1979), with its v1 endpoint and the regenerated clients.
   _Built 2026-12-19 (#2639). Amended the same day (lead architect): the 8.1 refusal stays, served by vcell-rest at
   `POST /api/v0/rpc` (vcell-api's `/rpc` is gone), and `POST /api/v1/users/bearerToken` stays unchanged until
   vcell-api is deleted in January, so a signed-in 8.1 login still reaches the refusal; VCell-AI keeps working.
   Review points:_
   - _The db service is **kept, cleanup-only**: prod's `db.env` sets `VCELL_DB_CLEANUP_ENABLED=true`, and
     `DatabaseServer` is what runs that cleanup, so dropping prod's db deployment (item 4) would silently stop it.
     dev and stage (cleanup off) can drop it. ~~Moving the cleanup elsewhere is a separate decision.~~ _Decided
     2026-12-20 (lead architect): the cleanup moves into vcell-rest as a scheduled job, opt-in with the same setting
     and off by default, so running the APIs from an IDE needs no separate process (minimal without Kubernetes);
     then prod drops `db` too (#2655)._
   - _The **guest** legacy token (`/users/guestBearerToken`, `GuestTokenService`) is **kept**: D-18 and AA-5 retire it
     in Phase 8; it now serves only 8.1 desktops' guest v0 reads until vcell-api goes in January._
   - _sched: only the `simReq` consumer and its handler wiring went; `SimulationServiceImpl` stays (the dispatcher
     tests drive it); no other sched change._
4. **vcell-fluxcd:** every site drops the data deployment, in the same change as the image bump or before it; dev
   and stage drop db too. Prod keeps db, cleanup-only (`VCELL_DB_CLEANUP_ENABLED=true`, item 3). `/api/v0/rpc` goes
   to rest on every site (the refusal, item 3). Island and remote drop `data` and `db` when they next move to the
   master line (they are pinned to 7.6.0.7).

**After the RC (January):** vcell-api's remaining public paths are ported to vcell-rest, redirected, or answered
`410` (model pages: port as-is or move to new webapp pages, decided then); then vcell-api, its deployment and ingress
route, Restlet and its vendored jars (#2261) are deleted. _2026-12-21 (D-27): done before the RC instead. The paths
were ported as-is (#2658); vcell-api, Restlet and the `api` role are deleted, and `/api/v0/` goes to `rest-v0` on
every site. Left for January: the unreachable `Local*` classes and the legacy-token endpoint._ vcell-ai's v0 calls (`/api/v0/biomodel`,
`/api/v0/publication`) and its use of `bearerToken` move to v2 first (§10 item 11, D-18). _2026-12-20 (lead architect): do this soon,
against dev (#2656). It needs documents build steps 3–5 and a design for the reads the documents design does not
cover (a simulation's details, SBML and BNGL per application, the diagram image, publications)._

**Order:** the vcell-api public paths come off RPC first (item 2), then the desktop (item 1); the server removal
(item 3) merges once nothing sends RPC. A dev release and soak, then a `refactor-review` round, come before the RC.

### 5.2 Independent reviews

_Agreed with the lead architect, 2026-11-30: a formal part of the plan for the rest of the migration._

Most of this migration is built by an agent working with a lot of autonomy (decided 2026-11-28). Tests and
CI check what the author thought to check. So at fixed points, two fresh reviewers read the work again
without the author's reasoning:

- a **correctness reviewer**, looking for real bugs;
- a **plan-conformance reviewer**, comparing the work and the documents against this plan, the style
  guide, the designs and the recorded decisions, and reporting drift.

The procedure is the lead architect's Claude Code skill `refactor-review` (`~/.claude/skills/`), with the
agents `correctness-reviewer` and `plan-conformance-reviewer` (`~/.claude/agents/`). The parts that hold
for anyone reviewing this migration, agent or human:

1. **Independent and read-only.** Reviewers read a clean checkout. They get the code, the decisions, and
   the documents listed in the manifest [`api-v2-migration-manifest.md`](api-v2-migration-manifest.md),
   but not the author's conclusions. They report only to the author.
   - The manifest is the one list of documents that matter for this initiative. A PR that adds a
     governing document adds it there.
   - A decision not yet in a merged document is listed there until it is.
2. **Every finding is verified against the code before anything changes.** A finding is recorded as
   confirmed, refuted (with the reason), or needing the lead architect.
3. **Reviewers report; the author reacts, in batches.** Reviewers never open PRs or issues. The author
   collects their findings, verifies them, and acts on them:
   - fixes belonging to an open PR go into that PR;
   - stale documents go into one "round N corrections" docs PR;
   - code findings in a risky area go into one proposal for that area, for the lead architect;
   - other confirmed bugs go into one fix PR per area, each with a negative-control test;
   - deviations, drift and obsolete plan items go to the lead architect as questions, never as silent
     edits;
   - deferred items go into one tracking issue.

   The aim is at most three new PRs per round.
4. **The author must not explain findings away.** A refuted finding needs evidence (a code path or a test),
   and every refutation is reported to the lead architect. A disputed finding goes back to its reviewer;
   if the dispute stands, it becomes a decision for the lead architect. The next round's conformance
   reviewer re-checks the previous round's refutations. A regression in the author's own recent work is
   never deferred without the lead architect seeing it.
5. **Reviews come on top of the lead architect's gates, never instead of them.** Those gates stay: prod
   releases (§5.1 rule 1), DDL on the shared database, and any change to sched.

**Risky areas for this migration.** A PR touching any of these gets a **correctness review** before it
merges: one fresh correctness reviewer reads the PR, the author verifies and handles its findings, and the
PR records the review in its body or comments. This is not a full round (two reviewers, conformance
included); rounds run on the triggers below.

- sched's state machine, dispatch pass and job-row writes (`vcell-server/.../server/dispatcher/`,
  `SimulationJobDbDriver`). Findings here go to the lead architect as hypotheses, never as direct fixes
  (run-control design §4.3 review gate);
- any DDL or change of meaning on the shared database (`docs/sched-run-request-proposal.md` §3.5);
- authorization: `AccessPolicy`, `Callers`, the v0 RPC allowlist. Security findings follow
  `docs/SECURITY-FIXES.md` and stay out of public text;
- in-place edits of saved document rows, which leave the cached VCML stale (`docs/database-design-patterns.md`,
  "Cached VCML (vc_biomodelxml, vc_mathmodelxml)", decided 2026-11-30).

**When a round runs:**

- at every phase gate (§5);
- before any release that takes migration work to prod (R1, the master-line release, …);
- after about ten migration PRs since the last round.

_2026-12-19 (lead architect):_ releases are validated by scripted, query-checked desktop soaks
(`tools/desktop-soak/`), run the same way on each dev release; AI is used only when a script fails.

**Log.**

| Round | Date | Trigger | Scope (merged since / PRs) | Outcome |
|---|---|---|---|---|
| 1 | 2026-11-28 | request (plan review) | the work up to the plan review | plan corrections #2265; follow-ups issue #2266; security findings handled privately |
| 2 | 2026-11-30 | request; catch-up (18 PRs incl. sched fixes) | since 2026-11-28 15:16Z (#2263–#2287; pyvcell #70, #72; vcell-fluxcd #71), plus proposals #2279 and #2288 | 5 correctness findings confirmed (2 bugs in sched: a stop regression from A, a dispatch race), 1 possible (preference byte length), 1 harmless; 13 conformance findings confirmed. Sched proposal #2290; docs corrections #2291; preference fix #2292; pyvcell release guard pyvcell #73; fixes folded into #2279 and #2288; this manifest; `api-contract` made a required check; deferred items in issue #2293. 0 refuted. Not covered: pyvcell #72 and vcell-fluxcd #71 by the correctness reviewer (its `gh` was blocked) |
| 3 | 2026-11-30 | catch-up; phase 5 milestone (8.3.6.01 on dev) | #2289–#2305, proposals #2279, #2300 | docs corrections #2308; request-path fixes #2309; decisions #2312 (AccessPolicy as its own step, P5-1a); deferred items in #2307; 0 refuted |
| 4 | 2026-11-30 | catch-up (#2308–#2318) and pre-merge review of #2319 | #2308, #2309, #2311–#2313, #2315–#2318; open #2319; proposals #2279, #2300, #2314 | 1 correctness bug in the DDL runbook (a merge interleaved two scripts; the job-query undo would have dropped the AccessPolicy indexes), repaired in #2320 before any index was applied; 2 code findings (per-job `runId` ignored P5-1a; stop 500 on a mid-request delete) fixed in #2324; #2319 reviewed, no defects, merged; 13 conformance findings, docs corrected in #2322, proposals #2279, #2300 and #2314 updated; the lead architect confirmed #2309's sched changes after the fact and kept the same-owner rule (#2323); deferred items in #2321; 0 refuted |
| 5 | 2026-12-01 | catch-up (#2319–#2328) | #2319, #2320, #2322–#2328, pyvcell #74; proposals #2279, #2300, #2314 | correctness: 0 bugs; the risks fixed in #2330 (a start refused while the run its status shows is active) and recorded. The pyvcell finding refuted: pyvcell sends no `<Version>` the server reads, so every `save_and_start` saves a new model (the lead architect keeps that for now; pyvcell #75 closed). Conformance: 12 findings, docs corrected in #2329, proposals #2279 and #2300 updated. Decisions: dataset-metadata Q-3, keep the access rule (lead architect, 2026-12-01); AccessPolicy and job-query indexes applied 2026-12-01 (only `SIMJOB_SUBMIT_ID` created; Java declarations renamed to prod's names). 1 refuted |
| 6 | 2026-12-01 | request; catch-up (#2329–#2344) | #2329–#2344, focus on the dataset and database APIs | docs corrections #2349; follow-up fixes in the step PRs; decisions of 2026-12-01 (anonymous dataset reads, the cursor key, the curation workflow, the sharing fix on master only). 0 refuted |
| 7 | 2026-12-01 | catch-up | #2340, #2341, #2345, #2347–#2360 (except #2346 and #2306), and #2352 | Done. Docs corrections #2362, decisions #2363, fixes #2367 and #2370; 1 refuted (event-insert cancel), re-checked in round 8 and still refuted. Evidence for the refutation: #2358's analysis of ojdbc's `CancelLock` and pgjdbc's `killTimerTask`, and 300-write race tests on both databases |
| 8 | 2026-12-02 | catch-up | #2365–#2378, plus #2377 | **Done.** Conformance: on plan. Correctness: 0 confirmed bugs, 3 risks. Docs corrections #2381, fixes #2384. 1 refuted: the Swagger UI audience claim (the reviewer's vcell-fluxcd checkout was stale; `origin/main` sets it for dev, and dev serves it) |
| 9 | 2026-12-02 | full reassessment after D-25 | #2374 and #2379–#2392 | **Done** (2026-12-03). Fix PR #2394; docs #2393 and decisions #2398; JSON compression #2395. Correctness: 0 confirmed bugs, 4 risks fixed, 2 deferred and documented (sched's event-log-off limitation; v0 writes answer `503` on a database blip). Refuted: "#2388 merged without review", partly (the review was done but not logged). Round 7's refuted finding re-checked, still refuted. Decisions A–J of 2026-12-03 recorded: the master-line release (A), order and rollback (B), the version endpoint and forced update (C), vcell-rest availability (D), the scope of "no RPC for guests" (E), a D-20 step (F), D-25 point 2 (G), dataset-metadata steps 7–9 (H), Phase 0 items 3–4 (I), neutral CHANGELOG wording for #2388 (J). Next round: the master-line release, or about 10 PRs |
| 10 | 2026-12-09 | request; full reassessment after the 2026-12-07 to 12-09 decisions | 134 merges since 2026-12-03, plus open #2505 and #2508–#2511 | **Closed without a final entry; superseded by round 11.** Follow-ups merged: corrections #2516; the `RunningStateInfo` risk in #2518; Q-12 #2510; the Chombo mesh #2520. Recorded on 2026-12-09: Correctness: 0 bugs in merged work; 1 bug fixed before merge in #2511 (region-statistics memory); 1 risk being fixed (`RunningStateInfo`'s UID and the RPC wire scope); 1 refuted (the anonymous limiter failing open is the D-20 design's §3.2). Conformance: 21 findings; docs corrections in this round's corrections PR. Decisions 2026-12-09 (lead architect): the obsolete plan items are struck and dated, not deleted (R1, telemetry from R1, stage not syncing, §6's warning-only version check, §8's forward old-client test, §9's guest events note, Phase 0 item 3); Q-12 reach (#2510) merges now and ships with the RC; the Chombo mesh is read over v2 whatever the `viewerData` switch, keeping signed-out Chombo viewing (being built); the other conformance decisions pending. Next round: against the RC commit, before Dec 29 |
| 11 | 2026-12-11 | catch-up; before the RC | merged #2505 and #2508–#2579, plus open #2554, #2556, #2546, #2574, #2537 and the FEniCSx 0.3.0 branch (`fenics/image-moving-boundaries`, #2578) | Conformance: 17 findings; docs corrections in #2580 and #2583. Correctness: 0 bugs; 3 risks, each with a fix PR: the exports runner's queue and stale entries (#2587), post-processing's statistics info and read cost (#2586), and database text escaping for Windows-1252 (#2585, with its own recorded correctness review); 5 nits. Refuted: 0. Decision 2026-12-11 (lead architect): the exports desktop switch stays off for stage until the prod default is decided. Deferred items: #2584. |
| 12 | 2026-12-16 | catch-up; before the RC | merged #2546–#2604 since round 11 | Docs corrections in #2607; small fixes in #2606 (a transitional removal needs a deprecation first; the debug bridge's client version; notice timeouts) and #2608 (field data output functions over v2, §10's clean refusals). Deferred items: #2605 (the exports runner's completion and stale sweep, a COMPLETED export without a file, #2579's CRLF conversions). The #2592 correctness review found no bugs. _Row filled in on 2026-12-19; it had been left "in progress"._ |
| 13 | 2026-12-19 | before the RC; after D-26 (RPC removal) | merged #2606–#2643 since round 12; vcell-fluxcd #92–#101 and the cutover branch #75 | Correctness: 0 bugs; prod's D-26 changes were missing from #75 at the reviewed commit and landed the same day (`981c87d`); risks and nits: vcell-api required a setting it no longer reads (#2645), stage's refusal placeholder in the wrong file (vcell-fluxcd #102), island and remote still carry `data`/`db`, 8.1 `/events` polls after the cutover, a reaction-rule severity question (#2609); the post-merge reviews of #2634 and #2639 are recorded in those PRs. Conformance: 16 findings, the documents lagging D-26; corrections in #2647 (cutover merge order, the RPC-free check, stage on slurm26, the scripted soak, struck pre-D-26 passages). Refuted: 1 in part (the refusal is logged, `LegacyClientRefusal.logRefusal`; the check's rewrite stands). Decisions of the lead architect (2026-12-19): the pending B4, D7 and P2/P3 measurements do not hold the RC (run on dev before it, as checks); #2642's change to the transitional `listModelReactions` (leave out a reaction it cannot represent, not answer 500) is approved. Deferred items: #2646. |

Pre-merge correctness reviews of risky-area PRs are not rounds and are not logged here; each is listed in
its PR's body or comments. #2294, #2295, #2296, #2298, #2302, #2303, #2309, #2315, #2316, #2317, #2319, #2326, #2328, #2330, #2334, #2338, #2339, #2340, #2345, #2350, #2351, #2352, #2353, #2356, #2357, #2358, #2365, #2366, #2367, #2375 and #2377 had one. #2382, #2384, #2386, #2388 and #2390 had one in the main session (#2390 had five passes). Since round 9 (checked
in round 10, 2026-12-09): #2428, #2436, #2484, #2504 and #2505 (open) had one. Reviewed in round 11 (2026-12-11, by
its correctness reviewer): #2510 and #2563. Since then (checked in round 13, 2026-12-19): #2613, #2617 and #2623
had one.

---

## 6. Compatibility strategy for old desktop clients

- ~~**Server keeps answering v0 until telemetry says otherwise.**~~ Old installers keep calling v0 forever; ~~the
  version check only warns (inv §7)~~ (_Superseded 2026-12-09 (lead architect):_ desktops below the per-site minimum
  are refused, decision C, #2402). Prod runs 8.1, dev runs master; clients in the field go back further (pre-7.7.0.26
  clients still save models over RPC). _Superseded 2026-12-18 (D-26, §5.1.2): RPC was removed from client and server
  for the RC without a telemetry threshold; 8.1 desktops are refused; vcell-api's public paths go in January._
- ~~**Two-phase retirement per method** (as in the VCInfoContainer port): remove the client stub when the desktop
  switches; keep and deprecate the server handler; delete it when telemetry by client version shows no use.~~
  _Superseded 2026-12-18 (D-26, §5.1.2): RPC was removed from client and server for the RC without a telemetry
  threshold; 8.1 desktops are refused; vcell-api's public paths go in January._
- **Feature detection for new clients against old servers**: a new desktop may meet an older server
  (prod lags master). Either keep the RPC fallback in the facade for one release cycle, or gate on the
  server version/capabilities (D-16). FEniCSx's "No such method" fallback is the existing example.
  _Decided 2026-12-02 (D-25): neither, for the desktop._ Its installers ship in lockstep with the server, so it
  never meets an older server, and it has no fallback and no capability check. pyvcell, which releases
  independently, keeps its capability check.
- **Supported-version policy.** Decide the oldest client version the server must keep serving, and
  whether a too-old client is refused with a clear message (today it is warned). Needs agreement;
  ties to Phase 7 thresholds. _Partly decided 2026-12-03 (decision C, D-16):_ master-line desktops below a per-site
  minimum are forced to update (`426 client-too-old`, a blocking dialog), and 8.1 desktops are refused when prod
  moves to the master line. The v0 removal thresholds stay open.
- **Prod-line backports.** Endpoints added on master do not exist on prod (8.1) until a prod roll; a
  master desktop that switches to them breaks against prod. Ship the client switch only after the
  server side reaches prod, or keep the fallback. _Decided 2026-12-02 (D-25): the client switch ships in the
  same lockstep release as its server side; there is no fallback._
- **Public URLs.** v0 HTML and download URLs are cited from ModelBricks, vcell.org and papers. Keep
  them working (redirects to v1 or to webapp pages) on a per-pattern basis rather than breaking them.

---

## 7. The hosted 3D field viewer

_Decided 2026-12-01: option C, one viewer, one protocol — see [`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md)_
(HV-1 to HV-17, the recommended defaults). "One viewer, one protocol, two servers": the viewer speaks only `/api/v2/data/...`, served by
vcell-rest remotely and by the desktop's loopback `FieldViewerServer` locally, with the grid built in the browser and a
CI golden check that the two servers agree. It answers §7.2 and §7.3 below and the dataset-metadata design's Q-2.

Target: a version of the vtk.wasm viewer (`webapp-viewer/`) that runs in a browser against
`/api/v2/data`, with no desktop running, for simulations the viewer is authorized to read (public ones at
least). The desktop's loopback server would keep working for local runs; ideally both would speak
the same route semantics so `viewer.js` changes only its base URL and auth.

### 7.1 What it needs

From the inventory (inv §9): `/info`, `/grid`, `/field`, `/timeseries`, `/stats`, `/kymograph`,
`/particles`, for three data families (finite-volume, Chombo/MovingBoundary VTU, FEniCSx). Each maps
onto the data RPCs D1, D2, D5, D9–D16, D21–D23. Several pieces exist only in the desktop today
(inv §9.2): grid construction from `CartesianMesh`, point location, membrane curves, line sampling,
body-fitted kymographs, FEniCSx function evaluation (needs the MathDescription), heavy-job
serialization.

### 7.2 Candidate shapes

| Option | Description | For | Against |
|---|---|---|---|
| A. Same routes, server-hosted | Port `FieldViewerServer`'s handlers into vcell-rest under a viewer resource, reading through the same `VCDataManager`/`BundleStore` seams (server-side: `DataSetControllerImpl`, local `BundleStore`) | Viewer changes little; one implementation of grid building and sampling | Moves CPU-heavy work (kymograph, locate, grid build) into rest pods; JSON arrays as today |
| B. General data API, viewer computes | Expose only the generic data groups (§4: metadata, field values, mesh, time series); the browser builds grids and samples | One API for all clients; server stays thin | Grid building / locate / function evaluation must be reimplemented in JS or wasm |
| C. Hybrid | Generic data API plus a few compute endpoints where data volume makes client-side compute impractical (kymograph, locate on moving meshes, time series at points — FEniCSx already moved these server-side for that reason) | Matches where the FEniCSx work landed | Two kinds of endpoint to keep consistent |
| D. Geometry server | Server extracts and smooths surfaces (the spike in `tools/geometry-server/`, `docs/3d-renderer-design.md` Mode B); a light WebGL client | 6.8 KB client vs 12 MB wasm | No interactive slicing/volume work; pyvcell `get_data()` performance blocks it today |

### 7.3 Open questions specific to the viewer

- **Auth and public access.** Anonymous access to public simulations' data (D-18, #2220)? The current
  guest allowlist has none of the FEniCSx calls, VTU calls, time series or particle blocks, so the
  guest experience today is narrower than what a public web viewer would offer. Authorization of
  data reads must be explicit (D-19); `docs/3d-renderer-design.md` notes authorization lives in Java
  and the DB ("do not reimplement `GroupAccess` in Python"), which argues against a separate data
  service validating tokens itself unless vcell-rest issues it a scoped capability.
- **Payload size and streaming.** Field arrays and meshes as JSON vs binary (D-6, D-7). FEniCSx
  bundles are already zarr-like chunked arrays; serving chunks as-is (with HTTP caching) is an option.
  VTU containers for Chombo/MovingBoundary are large and per-timestep for MovingBoundary.
- **Server- vs client-side compute** (D-4): locate, kymograph, function evaluation, statistics.
  FEniCSx function evaluation needs the MathDescription; server-side that means loading the
  simulation document per request (cost, caching).
- **Caching.** Finished simulations are immutable, so grids and field blocks are cacheable
  (`ETag`/`Cache-Control`, CDN, server-side caches); running simulations are not. The desktop caches
  grids per sim+domain; a server needs bounded caches (the data pod already has a `Cachetable`).
- **Rate limiting and cost control** (D-20). A public viewer endpoint that builds grids or kymographs
  is far costlier per request than `/api/v0/simdata/{id}/jobindex/{n}`, which a scraper has already
  hammered. Needs per-request cost limits (mesh size, rows, points), concurrency limits for heavy
  jobs (the desktop serializes them), and anonymous quotas.
- **Hosting the page.** Same origin as the API (served by webapp or rest) vs separate; the 12 MB wasm
  bundle on the web deploy path; browser support (JSPI, WebGL 2 — inv §9 / `webapp-viewer/README.md`).
- **Two pipelines must agree.** If both desktop and web viewers exist, the golden-file check between
  them should run in CI (`docs/3d-renderer-design.md`, "If both modes exist").

---

## 8. Testing strategy

- **Per endpoint** (style guide §3): HTTP-level `@QuarkusTest` (authenticated, anonymous, other-user
  denied), generated-client test, DB-free DTO round-trip test both directions.
- **Equivalence against RPC.** For each ported data method, a test that reads the same dataset
  through the RPC path and the v1 path and compares values (exact for raw data, tolerance where
  formats differ). Reuse the field viewer's test fixtures (`vcell-client/src/test/.../viz`,
  `FieldViewerRunServer`) and the FEniCSx bundle tests (`FenicsBundleDataServerTest`,
  `FenicsBundleSamplingTest`).
- **Live-service tests** gated on an environment variable against dev (pattern:
  `LiveVCInfoContainerRoundTripTest`), because fixtures miss real-data shapes (inv §6).
- **Downstream builds**: Java (`mvn compile test-compile -pl vcell-rest -am`, plus `vcell-apiclient`,
  `vcell-client`), `webapp-ng` `ng build`, pyvcell client regeneration and its `make check`.
- **Old-client compatibility**: run a released prod-line client (8.1) against a master server and
  the reverse, for the methods being switched, before each release that switches a facade. _The reverse (a new
  client against an old server) is obsolete under D-25 (2026-12-02): desktops ship in lockstep with their server and
  never meet an older one. ~~The forward half (8.1 desktops against master) remains.~~_ _Superseded 2026-12-09 (lead architect):_ 8.1 desktops are refused at the cutover; only the refusal path needs testing.
- **Performance budgets** for data endpoints (payload bytes, latency) measured against the RPC
  baseline, using the stage timing the field viewer already logs.
- **Telemetry checks** before any removal: the Phase 0 logs, by method and client version.

---

## 9. Risks

| Risk | Mitigation |
|---|---|
| Building endpoints before conventions are agreed, then reworking them | Phase 1 gate; pilot in Phase 2 |
| Data endpoints slower or larger than RPC, regressing the desktop viewer | Binary format decision (D-6), measured budgets; the desktop switches only within budget (no RPC fallback, D-25; this mitigation said "keep RPC fallback until parity" before 2026-12-02) |
| vcell-rest cannot reach backend services the way it needs (D-22) | Decide in Phase 1; prototype the chosen path in the pilot if Phase 3 depends on it |
| Moving data compute into rest pods causes OOMs (rest limit 1 GB) | Size and limit per request; consider D-22 (c) |
| Public data endpoints attract the same crawling that broke v0 | D-20 before any public data endpoint ships; D-20's Phase 3 step (decided 2026-12-03) before anonymous data reads are turned on in prod; D-20 and field values steps 7–10 are prerequisites of the master-line release (`RELEASING.md` item 13, 2026-12-03); design decided in [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md), with dedicated data pods (stage B) |
| The desktop has no fallback (D-25), so a vcell-rest outage is a desktop outage | at least 2 replicas and `RollingUpdate` for rest on prod before the master-line release; the cursor-key check ([`RELEASING.md`](RELEASING.md) step 4). _Decided 2026-12-03 (lead architect, decision D)_ |
| Authorization mistakes when opening data to anonymous users | D-19 explicit model; cross-user and anonymous tests on every endpoint |
| Wire-format changes force full client releases (as 8.0.2.04 did) | Compatibility rules (D-15); additive changes; version gating |
| Old clients broken by premature removal | Telemetry by client version; supported-version policy; two-phase retirement |
| Two state machines diverge further while start/stop is dual-pathed | Resolved 2026-11-30 (#2302): sched is the only writer of job rows |
| Events: losing or duplicating status events during the switch | Run both paths during transition; cursor-based delivery (D-13). _No longer holds for signed-in desktop sessions since #2390 (D-25): they apply only v2 job events and drop v0's; v0 `/events` stays for heartbeat, data-job and legacy export events and broadcasts, ~~and guests still read v0 `/events` alone~~_. _Superseded 2026-12-09 (lead architect):_ signed-out sessions poll only the announcement (`AsynchMessageManager`, l.58-63) |
| ActiveMQ Classic work creeping in | Follow `docs/MESSAGING.md`: no new Classic machinery |
| `/api/v0` runs on Restlet 2.4.3, which has no maintained upstream or Maven repository (vendored, #2261) | No new work in vcell-api beyond fixes; retire on the Phase 7–8 schedule |
| Disclosure of v0 weaknesses through migration PRs | Security fixes follow `SECURITY-FIXES.md`; plan PRs state neutral requirements only |

---

## 10. Decisions needed from the lead architect

1. All of §3 (D-1 to D-24); status in §3.0. Of the four that gate the most work, D-6 and D-19 are
   decided, and **D-13** and **D-22** were decided on 2026-11-28 (with D-21 and D-24). D-6's format and D-7
   were decided on 2026-12-01 (Arrow IPC; a VCell mesh record).
2. Whether to restyle existing v1 endpoints to the new guide or leave them (D-1). _Decided: no; they get
   v2 equivalents (style §6.2)._
3. The candidate grouping in §4, and the pilot group for Phase 2. _Pilot decided 2026-11-28: Preferences. Phase 6b (v1 parity) and its area order decided 2026-12-05._
4. Scope cuts (D-21): testing framework, `getSpecialUsers`, dead stubs. _Decided 2026-11-28 (§3.5)._
5. Phase order, in particular whether dispatch/events (Phase 5) goes before data (Phase 3). _Decided 2026-11-28: Phases 3–5 in parallel after the pilot, run control first._
6. The oldest client version the server must keep serving, and the telemetry threshold for removing
   a v0 method. _Partly decided 2026-12-03 (decision C, D-16): a per-site minimum client version with forced update;
   8.1 desktops refused at the move to the master line. The removal threshold is open._
7. What happens to public v0 URLs (redirect, keep, 410) per pattern.
8. The hosted field viewer: whether it is in scope for this migration, and which of options A–D
   (§7.2) to explore. _Decided 2026-12-01: in scope, option C (§7; hosted viewer design HV-1)._
9. Anonymous access vs the guest account (#2220), since it decides how public endpoints are
   authorized. _Decided for v2: anonymous access (style §10.3). The signed-in legacy token retires with v0 (D-18, decided 2026-12-05)._
10. Where `HealthService` and the admin reports live after the `api` pod is gone.
11. **vcell-ai is a v0 and v1 client** (found 2026-11-27, `../vcell-ai` `backend/app/services/`):
    it calls `/api/v0/biomodel`, `/api/v0/biomodel/{id}/…` (8 call sites) and `/api/v0/publication`,
    and `/api/v1/users/*` and `/api/v1/publications`, forwarding the user's Auth0 token. The inventory's
    caller list missed it; v0 retirement must include it.
12. **The direct-connect developer client** (`vcell-admin/.../standalone/VCellClientDevMain.java`):
    it runs the desktop wired straight to the backend (database and remote files), bypassing the API,
    for debugging. **Decided 2026-11-27: retired**, on the schedule in the style guide §11 (developer
    path is `VCellClientMain` against the dev site or a local stack now; no in-process twins for v2
    endpoints; deleted when the desktop stops using RPC). **Deleted early, 2026-11-28**: the launcher
    and its Guice module are gone; `LocalVCellConnection*` remains until the RPC goes.
    _2026-12-19 (round 13):_ RPC is gone; `LocalVCellConnection`, its factory and service, and the other `Local*`
    server classes are now unreachable (bound in `VCellServerModule`, used by nothing). They are deleted with
    vcell-api in January, not before the RC, because removing them touches `SimulationControllerImpl` next to sched.
    _2026-12-21 (D-27):_ vcell-api itself goes before the RC; these classes still wait for January.
