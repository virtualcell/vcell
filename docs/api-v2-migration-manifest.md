# API v2 migration: document manifest

The list of every document that governs or records the `/api/v0` → `/api/v2` REST migration. It is the
single answer to "which documents matter for this initiative":

- **reviewers** are given this file, not a hand-written list (plan §5.2);
- **authors** add a document here in the same PR that creates it, and update its status when that changes;
- **`check_manifest.py`** (in the `refactor-review` skill) reports listed files that are missing, and
  documents that the listed ones refer to but this manifest doesn't list.

Roles:
- `plan`: the plan itself.
- `rules`: binding rules every change must follow.
- `design`: an agreed design for one phase or area.
- `proposal`: under review, not yet binding.
- `decisions`: where decisions are recorded.
- `contract`: machine-checked API contract and its lint rules.
- `evidence`: spikes and measurements that decisions rest on.
- `context`: background that shapes decisions, but is owned by other work. The checker doesn't follow
  its references.

Status:
- `authoritative`: on master and in force.
- `open PR #n`: not on master yet. Reviewers read it from the PR.
- `external`: outside this repository.

## Documents

| Path | Role | Status | What it is for |
|---|---|---|---|
| `docs/api-v0-to-v1-migration-plan.md` | plan | authoritative | phases 0–8, decision table §3.0, release plan §5.1 (the master-line release), independent reviews §5.2; round 9 decisions A–J (2026-12-03); **the RPC-free Jan 5 goal (2026-12-10, §5.1.1): the Jan 5, 2027 desktop makes no `/api/v0` call, RPC only as a per-group fallback (D-25 point 8), with the audit of every remaining call site and its owner**; the gap table refreshed 2026-12-11 (releases 8.3.11.01 and 8.3.12.01, the open desktop drafts for release D, the G2 rulings) |
| `docs/api-style-guide.md` | rules | authoritative | how every `/api/v2` endpoint is built: resources, DTOs, errors, auth, testing, tooling; §0 (2026-12-12): the transitional RPC-shaped operations, not to be copied or extended |
| `docs/api-v0-rpc-inventory.md` | rules | authoritative | every v0 RPC method and where it goes; the work list |
| `docs/api-v1-plan-timeseries.md` | design | authoritative | time series and region statistics (P-1..P-5 decided); the style guide's worked example; amended 2026-12-09 by the time-series design's TS-3 (request structure), TS-5 (no job, `413` over the caps) and TS-7 (statistics) |
| `docs/api-v2-run-control-design.md` | design | authoritative | Phase 5: run control, status and jobs, events; §4.3 sched review gate |
| `docs/sched-status-guard-proposal.md` | decisions | authoritative | sched job-status fixes A, B1, C (approved 2026-11-29, merged) |
| `docs/database-design-patterns.md` | rules | authoritative | how tables, drivers, keys and DDL are done; updated with any DB change |
| `docs/SECURITY-FIXES.md` | rules | authoritative | how a security fix lands: master only, neutral public wording, specifics in private notes, independent review before merge; cited by the plan and inventory |
| `docs/RELEASING.md` | rules | authoritative | release mechanics behind plan §5.1; decisions for the first master-line release (2026-12-03: window, item 13, #75 approved with #52 folded in; 2026-12-06: the cutover decisions (the 2027-01-05 date, a PATCH version named VCell 8.3, the notice plan, prod's vcell-rest at 84–85 Oracle sessions); 2026-12-07: prod installers with the browser 3D field viewer and FEniCSx on; 2026-12-09: the D-20 ingress guard's numbers, 40 rps, burst ×5, 96 connections) |
| `docs/api-v2-dataset-metadata-design.md` | design | authoritative | Phase 3 dataset metadata and area switch; decided 2026-12-01 (DM-1 to DM-23, Q-1 to Q-3; Q-2 by the hosted viewer design's HV-6); step 7 (desktop) built in #2428 (§5.1, §8 row 7), merged and accepted 2026-12-04 |
| `docs/api-v2-field-values-mesh-design.md` | design | authoritative | Phase 3 field values and mesh (D5, D13, D15; D21-D23 deferred): Arrow IPC for bulk arrays (D-6), mesh DTO (D-7); decided 2026-12-01 (FM-1 to FM-17); step 9 (the desktop facade, its defaults in §6.1 and §9 row 9) built in #2428, merged and accepted 2026-12-04 after §7.4's third run; step 10's desktop part #2439; §7.4's budget carries NS-8's ~50 ms allowance (2026-12-09) |
| `docs/api-v2-database-families-design.md` | design | authoritative | Phase 4 database families: sharing, curation, references, document geometries; decided 2026-12-01 (P4 defaults, Q-1 to Q-5; dictionary and testing framework deferred, data retained; v1 publish tightened); amended 2026-12-10 (D-21): the dictionary ported thin v2 (§2.9, server #2555, desktop draft #2556), the testing framework's desktop UI dropped (#2551), tables and server handlers kept |
| `docs/api-v2-hosted-viewer-design.md` | design | authoritative | plan §7 hosted 3D field viewer: option C, one protocol on vcell-rest and the desktop's loopback server; decided 2026-12-01 (HV-1 to HV-17) |
| `docs/api-v2-anonymous-access-design.md` | design | authoritative | retire the desktop's guest account and guest token; a desktop not signed in sends no token and uses only anonymous endpoints (D-18, #2220); decided 2026-12-02, all defaults (PR #2387): AA-1 to AA-12, AA-2 revised (not sticky), AA-9 prod pending, AA-13 superseded by D-25; the hold until review round 9 ended 2026-12-03; steps 3–6 are prerequisites of the master-line release (decision E, §5.3); AA-3 superseded for the master-line release 2026-12-03 (`RELEASING.md` item 13: anonymous result viewing at parity with 8.1 guests) |
| `docs/api-v2-anonymous-limits-design.md` | design | authoritative | D-20: limits for anonymous callers; decided 2026-12-03 (lead architect, PR #2419), D20-1 to D20-16: dedicated `rest-data` pods for `/api/v2/data/` (stage B), an ingress guard on that route, a per-pod limiter for anonymous callers (no token, or no linked VCell account), anonymous shares of the data budgets, `429 too-many-requests`; the dev trial gated the master-line release, and that gate closed 2026-12-05 (lead architect, §4.1.3); prod's `VCELL_API_DATA_ANONYMOUS=true` in the cutover change |
| `docs/api-v2-3d-viewer-data-design.md` | design | authoritative | Phase 3 and Phase 6: thin v2 for the 3D viewer's remaining RPC data paths (VTU D21-D23, FEniCSx bundles D9-D12, the facade's Chombo mesh and D15/D13 edges); decided 2026-12-06 (lead architect, PR #2481), VD-1 to VD-5 as recommended, VD-6 keeps all seven VTU/bundle RPC methods and Chombo `getMesh` in the wire gate (gate config unchanged); revisits FM-8, FM-9, HV-6, HV-7 for the desktop. Server built (#2484); the desktop switch merged off by default (#2504, `vcell.desktop.dataV2.viewerData`); the 2026-12-09 rulings on the step 9 soak (§9.1: M1 bytes accepted, NS-8's allowance) and the amendments of §12.1; the signed-in FEniCSx soak of 2026-12-09 (§9.1) |
| `docs/api-v2-documents-design.md` | design | authoritative | Phase 6b area 1, documents: BioModel/MathModel/geometry/image list, summary, VCML, save (new document, new version), delete; replaces 22 v1 operations incl. `vcInfoContainer`; proposed 2026-12-05, decided 2026-12-06 (Q-1 to Q-13); step 1 in progress, step 2 (`AccessPolicy`: owner check, list predicates, Q-12 support read) built (§12.4); Q-12 extended to reach 2026-12-09 (§12.4 ambiguity 1) |
| `docs/api-v2-nonspatial-results-design.md` | design | authoritative | Phase 3 Bulk results, non-spatial part, thin v2: D6 `getODEData`, D7 `getLangevinBatchResultSet`, D8 `getLangevinTrajectory`, D25 `getNFSimMolecularConfigurations` → `/api/v2/data/…/tables/{table}`, `langevin-trajectory`, `nfsim-species`; closes AA-4 for non-spatial results; decided 2026-12-06 (lead architect, PR #2480), NS-1 to NS-6 accepted as recommended; NS-7 (a per-pod cache of parsed tables, open #2505) and NS-8 (an excess under ~50 ms is not a miss) decided 2026-12-09; steps 2–4 built (#2483) |
| `docs/api-v2-identity-events-design.md` | design | authoritative | thin v2 for identity and the desktop's last v0 events: `GET /api/v2/users/me` (replaces v1 `getMappedUser` and `getMe`; the caller's own roles from `vc_specialusers`), RPC B1 `getSpecialUsers` not ported (D-21; desktop facade answers the caller only), webapp-ng off the Auth0 roles claim, the signed-in desktop's heartbeat on v2 events and the end of its v0 `/events` poll (after D16 background and D17), the other v1 `/users/*` endpoints (account linking and `processMagicLink` stay on v1); proposed 2026-12-07, decided 2026-12-09 (lead architect, PR #2487): ID-1 to ID-9 and EV-1 to EV-4 as recommended; ID-3 narrows RPC B1 to the caller's own entries now (wire-compatible); ID-9 drops v1 `getMe`; EV-2: after TS-5 the v0 poll ends when exports move; EV-1 amended 2026-12-10: the v2 events feed before the RC, v0 polled only while the export or time-series switch is off |
| `docs/api-v2-exports-postprocessing-design.md` | design | authoritative | thin v2 for D17 `makeRemoteFile` (every export format incl. N5: `POST /api/v2/data/exports/{format}`, the export-status read `GET …/exports/{id}`, the download through the API, `vc_exportjob`, access checked on every simulation an export reads) and D18 `doDataOperation` (`{job}/post-processing` info, images, time series); proposed 2026-12-07, all decided 2026-12-09 (EX-1: one endpoint per format, `POST …/exports/{format}`; EX-8: pyvcell reads remote spatial results from v2 data endpoints, new N5 under random keys served at `/n5Data` so vcell-fiji keeps working, old per-user N5 paths close on a date set when the new N5 ships; the rest as recommended); EX-11 reversed 2026-12-10: the exports desktop switch is aimed at Jan 5 |
| `docs/api-v2-time-series-design.md` | design | authoritative | Phase 3 time series and derived data, thin v2: D16 `getTimeSeriesValues` (foreground and "background") and D4 `getLineScan` → `/api/v2/data/…/time-series/query`, `region-statistics/query`, `line-scan/query`; a strict subset of the time-series plan's P-1..P-5 (indices and element ranges now, coordinates and named regions deferred); proposed 2026-12-07, decided 2026-12-09 (lead architect, PR #2488): TS-1..TS-6 and TS-8 as recommended, **TS-7 (b): P-4 as written for element-range statistics** (domain rule, NaN-propagating min/max; v2 differs from RPC there), TS-9 server and desktop before 2027-01-05; TS-5 amends TSP §3's job bullet and P5-18's `data-job` events |
| `docs/sched-run-request-proposal.md` | decisions | authoritative | Phase 5 step 2: request table, sched processor, v1 cut-over, shared-database rule §3.5 |
| `docs/sched-stop-robustness-proposal.md` | decisions | authoritative | round-2 sched findings: stop regression from A, dispatch race, B1 limits, cross-site kill; D/E/F/G (decided and merged: #2294, #2295, #2296) |
| `docs/sched-event-log-proposal.md` | decisions | authoritative | Phase 5 step 3: `vc_eventlog`, sched writing events; Q1–Q8 decided 2026-12-01 |
| `docs/api-v2-migration-manifest.md` | plan | authoritative | this file (added by #2289) |
| `tools/openapi.yaml` | contract | authoritative | the generated OpenAPI spec; its diff is reviewed as the contract |
| `tools/spectral/vcell-api.spectral.yaml` | contract | authoritative | Spectral rules for the style guide; `baseline.txt` records legacy violations |
| `tools/openapi-clients.sh` | contract | authoritative | regenerates the spec and the Java, Python and TypeScript clients |
| `tools/validate-openapi-spec.sh` | contract | authoritative | validates the generated spec |
| `tools/java-config.yaml` | contract | authoritative | OpenAPI Generator configuration of the Java client (`vcell-restclient`); sets its own package version, not the spec's `info.version` (style guide §6.1) |
| `tools/python-config.yaml` | contract | authoritative | OpenAPI Generator configuration of the Python client (`python-restclient`); sets its own package version, not the spec's `info.version` (style guide §6.1) |
| `tools/python-fix.sh` | contract | authoritative | post-generation fixes to the Python client (style guide §2.5) |
| `tools/float64-nullable-fix.py` | contract | authoritative | post-generation fix to the Python client: each `Float64OrNull` field becomes `Optional[float]` (style guide §2.5; field values step 6) |
| `tools/release/` | rules | authoritative | the release scripts behind `RELEASING.md`: cut and deploy, verify the rollout, publish the installers, check the site's version |
| `tools/api-spikes/` | evidence | authoritative | Java client on shared DTOs, Python/TS client handling, Arrow round trip |
| `tools/d20-trial/` | evidence | authoritative | the D-20 nginx guard and anonymous-limit trial harness and its summarizer (anonymous-limits design §4.1.4) |
| `tools/devdb/documents-measurements.sql` | evidence | authoritative | read-only measurements for the documents design (§12) |
| `tools/devdb/run-documents-measurements.sh` | evidence | authoritative | runs the documents measurements read-only |
| `tools/public-data-storage-tier` | evidence | authoritative | the public-data storage tier probe cited by the non-spatial results design |
| `tools/rpc-wire-reverse-check.sh` | contract | authoritative | the reverse check of the RPC wire gate (`docs/rpc-wire-compatibility.md`) |
| `docs/rpc-wire-compatibility.md` | rules | authoritative | what a server release may change in the classes the remaining RPC carries without forcing a desktop update, and how `RpcWireCompatibilityTest` gates it (approved 2026-12-06; interim until Phase 6 moves those paths to v2); since 2026-12-10 it matters only for groups on their fallback, and protects desktops from the Jan 5 baseline on, not 8.1 |
| `docs/MESSAGING.md` | context | authoritative | brokers and RPC transport; Artemis is the destination |
| `release-notes/major/8.3.md` | context | authoritative | the user-facing narrative of VCell 8.3, the master-line release of 2027-01-05 (#2479); `RELEASING.md` names it |
| `docker/build/installers/README.md` | rules | authoritative | how each site's installers are built and their per-site gates (`vcell.fieldViewer.enabled`, `vcell.fenics.enabled`) set; cited by `RELEASING.md` |
| `docs/geometry-memory.md` | context | authoritative | geometry and image memory plan (the 62 MP OOM, `vc_image` duplicates and their cleanup); cited by the documents design for save memory and #2212 |
| `docs/chombo-solver-notes.md` | context | authoritative | Chombo's file formats and retired status; cited by the field values and mesh design (FM-8) |
| `tools/debug-bridge/` | context | authoritative | drives the running desktop client; used to verify desktop facades against dev |
| `tools/geometry-server/` | context | authoritative | geometry-server spike, option D of plan §7 |
| `docs/sim-monitor-warning-2026-06-01.md` | context | authoritative | incident note cited by the RPC inventory |
| `docs/3d-renderer-design.md` | context | authoritative | the hosted field viewer (plan §7) and its authorization notes |
| `docs/salad-3d-renderer-design.md` | context | authoritative | settled renderer decision (§8.13: vtk.wasm everywhere, raw data, client-side geometry); cited by the hosted viewer proposal |
| `docs/swagger-ui-sign-in.md` | context | authoritative | how Swagger UI signs in with Auth0 (PKCE, SPA client, audience); the hosted viewer's sign-in follows it |
| Issue #2293: https://github.com/virtualcell/vcell/issues/2293 | context | external | review round 2 follow-ups (plan §5.2 item 3) |
| Issue #2307: https://github.com/virtualcell/vcell/issues/2307 | context | external | review round 3 tracking issue (plan §5.2 log) |
| Issue #2321: https://github.com/virtualcell/vcell/issues/2321 | context | external | review round 4 tracking issue (plan §5.2 log) |
| Issue #2442: https://github.com/virtualcell/vcell/issues/2442 | decisions | external | the lead architect's sched rulings of 2026-12-05 (precise kill on stop, continue after a re-read failure, retry of the job-status insert), built in #2468 |
| Decision sheet: https://claude.ai/artifact/FVzVpR2N1PHsfUndR3YY8D | decisions | external | decisions taken autonomously and awaiting the lead architect's ruling; #2279's defaults |

## Decisions not yet in a merged document

A decision lives here only until a merged document records it. Then it moves there, and its row here is
deleted. Reviewers treat these rows as binding.

| Date | Decision | Will be recorded in |
|---|---|---|
| 2026-12-09 | The time-series desktop switch's default for the Jan 5 release is decided by the lead architect before the release candidate; the 8.3 notes' statistics item depends on it | time-series design (when the desktop switch merges) |
| 2026-12-09 | Prod solvers after the cutover mirror dev's per-family set, FEniCSx at vcell-fenics 0.3.0 (vcell-fluxcd #89 for dev and stage, 2026-12-11, after 0.2.0 in #85; prod `vcell-fenics_singularity:0.3.0` on #75's branch, `2a7fe05`; vcell #2578, open) | `docs/RELEASING.md` cutover section (recorded in the round 11 corrections PR) |
| 2026-12-10 | RPC-free Jan 5 (plan §5.1.1): each group's desktop switch name, its per-site gate and prod's setting (decided Dec 22–26) are recorded by the group's desktop PR | the group designs, `docker/build/installers/README.md`, and plan §5.1.1's gap table |
| 2026-12-10 | Coordinator defaults, overturnable: Dictionary tag after Field data; `info.version` held at 2.0.0 until the cutover | style guide §5.1, §6.1 |
| 2026-12-11 | Region-variable statistics keep RPC's arithmetic (its NaN and domain rules differ from TS-7 (b)); awaiting the lead architect | time-series design §6.3a, plan §5.1.1 G5 |
| 2026-12-01 | Known, accepted gaps are tracked by reference to issue #2321 | issue #2321, then the design each one belongs to |
| 2026-12-12 | Transitional RPC-shaped `/api/v2` operations: the decision is recorded in style guide §0. **Pending, awaiting the lead architect:** whether these are transitional: `queryTimeSeries`, `queryRegionStatistics`, `queryLineScan` and their three `queryFieldData…` twins (the design calls them thin v2 and TS-3 keeps RPC's request structure, but it is also a strict subset of P-1..P-5 whose other variants "stay additive"); the twelve `create…Export` (thin v2, and EX-1's per-format shape is against style §1.3's own example, but EX-1 was chosen against the recommendation and the 2026-12-09 amendment broke the RPC request apart); `getExportFile` (thin v2; CD-105 makes only the `ExportJob` shape final); `getMyAccount` (the identity design calls itself thin v2, but it replaces v1 `getMappedUser`, not an RPC method, and B1 was not ported) | style guide §0, the Spectral allowlist, and this file's "Transitional" column |

## v1 → v2 coverage

`/api/v2` replaces `/api/v1` completely (style guide §6.2: v1 gets no new endpoints; each v1 endpoint gets a v2
equivalent when its area is worked on; v1 is retired by telemetry). This table is the checklist for that
retirement: one row per `/api/v1` operation, and whether a v2 operation now does its job. Update a row in the
same PR that builds, or decides to drop, its replacement.

_Taken 2026-12-04 from `master` at `68fa504b04`, against `tools/openapi.yaml` (60 `/api/v1` operations, 45
`/api/v2` operations)._ _Re-counted 2026-12-09 on `master` at `5f61248ca3`: 60 `/api/v1` operations (the rows below are
unchanged) and 58 `/api/v2` operations._ _Re-counted 2026-12-11 on `master` at `ab0f78f30d`: 59 `/api/v1` operations in
the spec (`getMe`, removed in #2508, keeps its row below) and 90 `/api/v2` operations._

**Summary: 60 v1 operations. 2 `replaced`, 3 `partial`, 51 `not yet`, 4 `drop`, all 4 decided.**

Status:
- `replaced`: a v2 operation does the same job for its callers. Marked only where both operations were read, in the
  spec or the resource code.
- `partial`: v2 covers part of it; the cell says what is missing.
- `not yet`: no v2 operation. "none found" under "Where planned" means no plan or design document names it; that is a
  gap in the plan, not a decision. _(2026-12-04:)_ those gaps now belong to **Phase 6b — v1 parity** of the migration
  plan ([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md), accepted 2026-12-05), which groups them by area
  and makes this table its exit gate.
- `drop`: no v2 planned. A decision is cited where there is one; **PROPOSED** means no decision exists and the
  lead architect has not ruled.

How callers were found: by grepping for the generated client's method names and the paths. A caller listed as
"desktop" is code in `vcell-apiclient` or `vcell-client` on this commit. Searched with "none found" as the result:
`vcell-client/src/main`, `vcell-apiclient/src/main`, `vcell-core/src/main`, `vcell-cli/src/main`,
`vcell-admin/src/main`, `vcell-server/src/main`, `vcell-api/src/main`, `webapp-ng/src` (outside the generated
`core/modules/openapi`), `python-restclient` (generated, with no in-repo consumer), `docker/`, `tools/` scripts and
`.github`. pyvcell was read at `origin/main` (`316f9a1`, 2026-12-01, after #76) with `git grep`; its local checkout is
on an older branch. vcell-ai was read at its local `main` (`28a07df`, 2026-10-20), not fetched. vcell-fiji (the Fiji/ImageJ plugin) was
read at `main` (`3155970`) on 2026-12-09: it calls no v0, v1 or v2 operation and reads N5 exports through `/n5Data`. Not searched: other
sibling repositories, external scripts, and the admin-report and support-triage tooling. Test code is not counted as a
caller. A "none found" is not proof that nobody calls an operation: v1 is public, so only
telemetry (§6.3 of the style guide) says that.

### Coverage by v1 area

#### Simulation run control

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/Simulation/{simID}/startSimulation` `startSimulation` | `startSimulationRun` `POST /api/v2/simulations/{simulationId}/runs` | replaced | — | desktop: none (v2, `SimulationRunsClient`); pyvcell: v1 fallback when the server lacks `simulations.runs` (`vcml_remote.py`); webapp-ng, vcell-ai: none found |
| `POST /api/v1/Simulation/{simID}/stopSimulation` `stopSimulation` | `stopSimulationRun` `POST /api/v2/simulations/{simulationId}/runs/{runId}/stop` | partial: v2 needs a run id, so it cannot cancel a pending start of a never-ran simulation; v1 stop still can (run-control design §2.7) | — | desktop: none (v2); pyvcell: v1 fallback (`vcml_remote.py`); webapp-ng, vcell-ai: none found |
| `GET /api/v1/Simulation/{simID}/simulationStatus` `getSimulationStatus` | `getSimulationRunStatus` `GET /api/v2/simulations/{simulationId}/run-status` (and `listBioModelSimulationRunStatuses`, `listMathModelSimulationRunStatuses`) | replaced | — | desktop: none (v2); pyvcell: v1 fallback (`vcml_remote.py`); webapp-ng, vcell-ai: none found |

#### Admin

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `GET /api/v1/admin/usage` `getUsage` | — | not yet | none found (plan §10 item 10, where admin reports live, is open; v2 `listSimulationJobs` is a job list, not this PDF usage report) | webapp-ng admin page (`admin.component.ts`); others: none found |

#### BioModel

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/bioModel` `saveBioModel` | — | not yet | none found (the Phase 4 design keeps the desktop on v1 saves and summaries, §1.7 and P4-23) | desktop; pyvcell (`session.py`, `vcml_remote.py`); webapp-ng, vcell-ai: none found |
| `GET /api/v1/bioModel/summaries` `getBioModelSummaries` | — | not yet | none found (Phase 4 design §1.7) | desktop; pyvcell (`utils.py`, a plain `requests` call); webapp-ng, vcell-ai: none found |
| `GET /api/v1/bioModel/{bioModelID}` `getBioModel` | — | not yet | none found | webapp-ng (`publication-edit.component.ts`); desktop, pyvcell, vcell-ai: none found |
| `DELETE /api/v1/bioModel/{bioModelID}` `deleteBioModel` | — | not yet | none found | desktop; others: none found |
| `GET /api/v1/bioModel/{bioModelID}/summary` `getBioModelSummary` | — | not yet | none found (the desktop re-reads it after a v2 sharing or curation change, Phase 4 P4-23) | desktop; others: none found |
| `GET /api/v1/bioModel/{bioModelID}/vcml_download` `getBioModelVCML` | — | not yet | none found (plan D-8, content types and naming, is open) | desktop; pyvcell (`utils.py`); webapp-ng: none found; vcell-ai: none found (it uses `/api/v0/biomodel/{id}/biomodel.vcml`) |

#### Export

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/export/N5` `exportN5` | — | not yet | plan §4 groups "Export" and "Bulk results", Phase 3 (D-12; `/api/v2/data/exports` in the D-22 area table); design: `api-v2-exports-postprocessing-design.md` X1, `createN5Export` (decided 2026-12-09, #2489; endpoint built 2026-12-11 behind `vcell.api.data.exports.enabled`, default off; replaced once the export pod runs v2 exports and the switch is on) | desktop (`LocalDataSetControllerMessaging`); pyvcell (`vcml_remote.py`); webapp-ng, vcell-ai, vcell-fiji: none found (vcell-fiji reads the N5 output through `/n5Data`, outside v1; design §2.6) |
| `GET /api/v1/export/status` `exportStatus` | `listMyEvents` `GET /api/v2/users/me/events` (`export-job` events) | partial: events announce progress and completion, but v2 has no read of an export job by id; plan §4 says a dropped event means no download prompt (#2390) and lists a v2 export-status read, which is not built | plan §4 groups "Export" and "Bulk results" (the export-status read); design: `api-v2-exports-postprocessing-design.md` X2 `getExport` (decided 2026-12-09, #2489; built 2026-12-11 behind the same switch) | desktop: none (no longer reads it); pyvcell (`vcml_remote.py`); webapp-ng, vcell-ai: none found |

#### Field data

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `GET /api/v1/fieldData/IDs` `getAllIDs` | — | not yet | none found (v2 has the info, values and mesh reads of one field data set and `referencing-documents`; no list) | desktop; others: none found |
| `POST /api/v1/fieldData/advancedCreate` `advancedCreate` | — | not yet | none found | desktop (`LocalDataSetControllerMessaging`); others: none found |
| `POST /api/v1/fieldData/analyzeFile` `analyzeFile` | — | not yet | none found | none found |
| `POST /api/v1/fieldData/copyModelsFieldData` `copyModelsFieldData` | — | not yet | none found | desktop; others: none found |
| `POST /api/v1/fieldData/createFromFile` `createFromFile` | — | not yet | none found | none found |
| `POST /api/v1/fieldData/createFromSimulation` `createFromSimulation` | — | not yet | none found | desktop; others: none found |
| `DELETE /api/v1/fieldData/delete/{fieldDataID}` `delete` | — | not yet | none found | desktop; others: none found |
| `POST /api/v1/fieldData/save` `save` | — | not yet | none found | desktop; others: none found |
| `GET /api/v1/fieldData/shape/{fieldDataID}` `getShapeFromID` | `getFieldDataInfo` `GET /api/v2/data/field-data/{fieldDataId}/info`, plus `getFieldDataMesh` for the grid size | partial (unverified field for field): `info` gives times, variables, origin and extent; the grid size is in the mesh, a second call; `DatasetVariable` and v1 `DataIdentifier` name some fields differently (`kind`, `variableType`) | Phase 3, field values step 10 (#2434 built the server side); the desktop part is the next PR | desktop (`getFieldDataShape`, still v1); others: none found |

#### Geometry

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/geometry` `saveGeometry` | — | not yet | no phase named; style §10.4 says the v2 geometry and image equivalents follow its access table | desktop; others: none found |
| `GET /api/v1/geometry/summaries` `getGeometrySummaries` | — | not yet | as saveGeometry (`listBioModelGeometries` lists a model's geometries, a different job) | desktop; others: none found |
| `GET /api/v1/geometry/summary/{id}` `getGeometrySummary` | — | not yet | as saveGeometry | desktop; others: none found |
| `GET /api/v1/geometry/{id}` `getGeometryVCML` | — | not yet | as saveGeometry | desktop; others: none found |
| `DELETE /api/v1/geometry/{id}` `deleteGeometry` | — | not yet | as saveGeometry | desktop; others: none found |

#### Image

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/image` `saveImageVCML` | — | not yet | as Geometry (style §10.4) | desktop; others: none found |
| `GET /api/v1/image/summaries` `getImageSummaries` | — | not yet | as Geometry (style §10.4) | desktop; others: none found |
| `GET /api/v1/image/summary/{id}` `getImageSummary` | — | not yet | as Geometry (style §10.4) | desktop; others: none found |
| `GET /api/v1/image/{id}` `getImageVCML` | — | not yet | as Geometry (style §10.4) | desktop; others: none found |
| `DELETE /api/v1/image/{id}` `deleteImageVCML` | — | not yet | as Geometry (style §10.4) | desktop; others: none found |

#### MathModel

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/mathModel` `saveMathModel` | — | not yet | none found | desktop; others: none found |
| `GET /api/v1/mathModel/summaries` `getSummaries` | — | not yet | none found | desktop; others: none found |
| `GET /api/v1/mathModel/summary/{id}` `getSummary` | — | not yet | none found | desktop; webapp-ng (`publication-edit.component.ts`); pyvcell, vcell-ai: none found |
| `GET /api/v1/mathModel/{id}` `getVCML` | — | not yet | none found | desktop; others: none found |
| `DELETE /api/v1/mathModel/{id}` `deleteMathModel` | — | not yet | none found | desktop; others: none found |

#### Document lists

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `GET /api/v1/vcInfoContainer` `getVCInfoContainer` | — | not yet | none found (style §1.3 allows a named bulk view for a measured need; the anonymous-access design §3 relies on this list for public models) | desktop; others: none found |

#### Optimization (parameter estimation)

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `GET /api/v1/optimization` `listOptimizationJobs` | — | not yet | none found (plan §3.3 mentions per-feature job endpoints only) | none found |
| `POST /api/v1/optimization` `submitOptimization` | — | not yet | none found | desktop (`CopasiOptimizationSolverRemote`); others: none found |
| `GET /api/v1/optimization/{optId}` `getOptimizationStatus` | — | not yet | none found | desktop (`CopasiOptimizationSolverRemote`); others: none found |
| `POST /api/v1/optimization/{optId}/stop` `stopOptimization` | — | not yet | none found | desktop (`CopasiOptimizationSolverRemote`); others: none found |

#### Publications

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `GET /api/v1/publications` `getPublications` | — | not yet | none found | webapp-ng; vcell-ai (`publications_service.py`); desktop, pyvcell: none found |
| `PUT /api/v1/publications` `updatePublication` | — | not yet | none found | webapp-ng; others: none found |
| `POST /api/v1/publications` `createPublication` | — | not yet | none found | webapp-ng; others: none found |
| `GET /api/v1/publications/{id}` `getPublicationById` | — | not yet | none found | webapp-ng; others: none found |
| `DELETE /api/v1/publications/{id}` `deletePublication` | — | not yet | none found | webapp-ng; others: none found |
| `PUT /api/v1/publications/{id}/publish` `publishBioModels` | — | not yet | Phase 4 design §2.7 and Q-2 say "its v2 successor later"; no phase named (v2 curation deliberately cannot publish) | webapp-ng (`publication-edit.component.ts`); others: none found |

#### Solver input

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/solver/getFVSolverInput` `getFVSolverInputFromSBML` | — | not yet | none found; no caller found, so a candidate to drop once telemetry agrees (**PROPOSED**, not decided) | none found |
| `POST /api/v1/solver/getFVSolverInputFromVCML` `getFVSolverInputFromVCML` | — | not yet | as getFVSolverInputFromSBML | none found |

#### Users, identity and tokens

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `POST /api/v1/users/bearerToken` `getLegacyApiToken` | — | drop (decided 2026-12-05, lead architect: no v2 equivalent; plan D-18 is fully decided). It retires with v0 in Phase 8 (#1979), after vcell-ai moves to v2; the desktop needs it only while it uses RPC | — | desktop (`VCellApiClient.getLegacyToken`, used by `RemoteProxyVCellConnectionFactory`); vcell-ai (`vcelldb_service.py`); webapp-ng, pyvcell: none found |
| `POST /api/v1/users/forgotLegacyPassword` `forgotLegacyPassword` | — | drop (decided 2026-12-05, lead architect). The code already refuses every call (comment in `UsersResource`: retired because it emailed a new password in clear text); no decision document found | — | none found |
| `POST /api/v1/users/guestBearerToken` `getGuestLegacyApiToken` | — | drop (decided 2026-12-02: plan D-18 guest question; anonymous-access design AA-5, deprecated in Phase 7, retired in Phase 8) | — | desktop: none in master source (anonymous-access steps 3-6); released 8.1 desktops still call it (anonymous-access design §6.1); others: none found |
| `POST /api/v1/users/mapUser` `mapUser` | — | not yet | none found (account linking is in no plan or design) | webapp-ng (`vcell-identity.component.ts`); vcell-ai (`vcell_identity_service.py`); desktop, pyvcell: none found |
| `GET /api/v1/users/mappedUser` `getMappedUser` | `getMyAccount` `GET /api/v2/users/me` (#2508) | replaced: `linked`, `userName`, `userId` (the user key; v1's `id` was the identity row's), `linkedAt` (v1 `insertDate`); v1's `subject` dropped (ID-5). v1 stays until telemetry (Phase 7); the desktop, webapp-ng and vcell-ai switch in their own steps | `api-v2-identity-events-design.md` §2-§6 (decided 2026-12-09), build steps 3, 4, 7 | desktop (`VCellApiClient`); webapp-ng (`vcell-identity`, `login-success`); vcell-ai; pyvcell: none found |
| `GET /api/v1/users/me` `getMe` | — | drop: **removed** in #2508 (decided 2026-12-09, `api-v2-identity-events-design.md` ID-9: no caller); `getMyAccount` `GET /api/v2/users/me` answers the caller's account and VCell roles | — | none found (the anonymous-access design lists it as a route open to anonymous callers) |
| `POST /api/v1/users/newUser` `mapNewUser` | — | not yet | none found | webapp-ng; vcell-ai; desktop, pyvcell: none found |
| `GET /api/v1/users/processMagicLink` `processMagicLink` | — | not yet | stays on v1 until Phase 6b area 2's second half (`api-v2-identity-events-design.md` §8, ID-9, decided 2026-12-09); the emailed link points at this path (`UsersResource`), so retiring it needs a new link first | no client code; the emailed link opens it in a browser |
| `POST /api/v1/users/requestRecoveryEmail` `requestRecoveryEmail` | — | not yet | none found | webapp-ng; vcell-ai; desktop, pyvcell: none found |
| `PUT /api/v1/users/unmapUser/{userName}` `unmapUser` | — | not yet | none found | webapp-ng; vcell-ai; desktop, pyvcell: none found |

#### Smoke test

| v1 operation | v2 equivalent | Status | Where planned (`not yet`) | Known callers |
|---|---|---|---|---|
| `GET /api/v1/helloworld` `getHelloWorld` | — | drop (decided 2026-12-05, lead architect). Returns a hello-world message and no model data; `GET /api/v2/version` or `/api/v2/capabilities` can serve as a reachability check | — | none found (vcell-rest tests only) |

### v2 operations that replace v0 or RPC calls, not v1

v2 is not only a rewrite of v1. These v2 operations replace calls that the desktop made over `/api/v0` (RPC method
ids from `api-v0-rpc-inventory.md`), or that had no v1 equivalent at all. **Transitional** (style guide §0, lead
architect 2026-12-12): **yes** marks temporary RPC ports (`x-vcell-transitional`), which will be replaced by properly
decomposed resources after the cutover and must not be copied or extended; "pending" rows await the lead architect's
classification (pending decisions above). The Spectral allowlist (`vcell-transitional-allowlist`) is the
authoritative list:

| v2 operation(s) | Replaces (v0 / RPC) | Transitional (style §0) |
|---|---|---|
| `startSimulationRun`, `stopSimulationRun` | RPC S1, S2 (and v0 REST start and stop) | no |
| `getSimulationRunStatus`, `listBioModelSimulationRunStatuses`, `listMathModelSimulationRunStatuses` | RPC S3, single and batch | no |
| `listMySimulationJobs`, `listSimulationJobs` | RPC S4; v0 `/simtask`, `/simstatus`, `/admin/jobs` | no |
| `listMyEvents` | v0 `/events` (job, export and data-job events) | no |
| `getAnnouncement`, `replaceAnnouncement`, `deleteAnnouncement` | the broadcast part of v0 `/events` | no |
| `getMyPreferences`, `replaceMyPreferences` | RPC B11, B23 | no |
| `replaceBioModelCurationStatus`, `replaceMathModelCurationStatus` | RPC B2 (archive only; publishing stays with v1 publications) | no |
| `get…Access`, `replace…Access` (BioModel, MathModel, Geometry, Image) | RPC B19-B22 (sharing) | no |
| `listGeometryReferencingDocuments`, `listFieldDataReferencingDocuments` | RPC B6 | no |
| `listBioModelGeometries`, `listMathModelGeometries` | RPC `ModelGeometryOP` (the geometry lookup inside B5) | no |
| `getDatasetInfo`, `getFieldDataInfo` | RPC D1, D2, D3, D14, D19, D23, D24, and the metadata part of D25 | no |
| `getMesh`, `getMeshVolumeElements`, `getMeshMembraneElements`, and the `getFieldDataMesh…` three | RPC D5 (finite volume and moving boundary meshes) | no |
| `getChomboMeshFile` | RPC D5 for Chombo meshes (3D viewer data design VD-4) | **yes** |
| `getVtuVariables`, `getVtuMeshes`, `getVtuFieldValues` | RPC D23, D21, D22 (Chombo and moving boundary VTU; 3D viewer data design) | **yes** |
| `getFenicsBundleFile`, `queryFenicsBundleFiles`, `queryFenicsBundleSamples`, `queryFenicsBundleLocatedSamples` | RPC D9, D12, D11, D10 (desktop transport, VD-2) | **yes** |
| `getFieldValues`, `queryFieldValues`, `getFieldDataFieldValues`, `queryFieldDataFieldValues` | RPC D15 (`query…` with the client's own functions; post-processing variables since VD-5; stored point variables since FM-20, which `queryTimeSeries` serves too, index 0) | no |
| `queryTimeSeries`, `queryRegionStatistics`, `queryLineScan`, and the `queryFieldData…` three (`/time-series/query`, `/region-statistics/query`, `/line-scan/query`) | RPC D16 `getTimeSeriesValues`, D4 `getLineScan` (time-series design; #2511, #2525) | pending: not yet classified |
| `getParticles` | RPC D13 (Smoldyn results) | no |
| `getNonSpatialTable`, `getLangevinTrajectory`, `getLangevinSiteIds`, `getNfsimSpecies` | RPC D6, D7, D8, D25 (non-spatial results; #2483) | **yes** |
| `getPostProcessingInfo`, `getPostProcessingImage`, `queryPostProcessingTimeSeries` | RPC D18 `doDataOperation` (post-processing info, data values, time series; #2536, statistics paged since #2557) | **yes** |
| `createCsvExport` … `createN5Export` (twelve, one per format), `getExport`, `getExportFile` | RPC D17 `makeRemoteFile` (every format), v1 `exportN5` and `exportStatus` (exports design X1-X3; built behind `vcell.api.data.exports.enabled`, default off; the export pod runs them from build step 4) | pending: `create…Export` (twelve) and `getExportFile` not yet classified; `getExport` no (CD-105: the job shape is final) |
| `listDictionaryCompounds`, `listDictionaryEnzymes`, `listDictionaryProteins`, `listSpeciesNameMatches` (`/api/v2/dictionary/…`) | RPC B9 `getDatabaseSpecies` (#2555) | **yes** |
| `listModelReactions`, `listReactionSources`, `getModelReactionModelVcml` (`/api/v2/dictionary/reactions…`, `…/reaction-sources`) | RPC B18, B13, B12 (#2555) | **yes** |
| `createErrorReport` (`POST /api/v2/support/error-reports`) | v0 `/contactus` (#2545; CD-118) | no |
| `getVersion` | v0 `/swversion` (which stays on the server for older clients) | no |

Without a predecessor in either API: `getCapabilities`, `getSimulationRun`, `getSimulationRunRequest`, and the read
sides of access and curation status (`get…Access`, `get…CurationStatus`).
