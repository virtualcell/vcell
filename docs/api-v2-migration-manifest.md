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
| `docs/api-v0-to-v1-migration-plan.md` | plan | authoritative | phases 0–8, decision table §3.0, release plan §5.1, independent reviews §5.2 |
| `docs/api-style-guide.md` | rules | authoritative | how every `/api/v2` endpoint is built: resources, DTOs, errors, auth, testing, tooling |
| `docs/api-v0-rpc-inventory.md` | rules | authoritative | every v0 RPC method and where it goes; the work list |
| `docs/api-v1-plan-timeseries.md` | design | authoritative | time series and region statistics (P-1..P-5 decided); the style guide's worked example |
| `docs/api-v2-run-control-design.md` | design | authoritative | Phase 5: run control, status and jobs, events; §4.3 sched review gate |
| `docs/sched-status-guard-proposal.md` | decisions | authoritative | sched job-status fixes A, B1, C (approved 2026-11-29, merged) |
| `docs/database-design-patterns.md` | rules | authoritative | how tables, drivers, keys and DDL are done; updated with any DB change |
| `docs/SECURITY-FIXES.md` | rules | open PR #2239 | how a security fix lands without disclosing it; cited by the plan and inventory |
| `docs/RELEASING.md` | rules | authoritative | release mechanics behind plan §5.1 |
| `docs/api-v2-dataset-metadata-design.md` | design | authoritative | Phase 3 dataset metadata and area switch; decided 2026-12-01 (DM-1 to DM-23, Q-1 to Q-3; Q-2 by the hosted viewer design's HV-6) |
| `docs/api-v2-field-values-mesh-design.md` | design | authoritative | Phase 3 field values and mesh (D5, D13, D15; D21-D23 deferred): Arrow IPC for bulk arrays (D-6), mesh DTO (D-7); decided 2026-12-01 (FM-1 to FM-17) |
| `docs/api-v2-database-families-design.md` | design | authoritative | Phase 4 database families: sharing, curation, references, document geometries; decided 2026-12-01 (P4 defaults, Q-1 to Q-5; dictionary and testing framework deferred, data retained; v1 publish tightened) |
| `docs/api-v2-hosted-viewer-design.md` | design | authoritative | plan §7 hosted 3D field viewer: option C, one protocol on vcell-rest and the desktop's loopback server; decided 2026-12-01 (HV-1 to HV-17) |
| `docs/api-v2-anonymous-access-design.md` | proposal | open PR #2387 | retire the desktop's guest account and guest token; a desktop not signed in sends no token and uses only anonymous endpoints (D-18, #2220); AA-1 to AA-13 open |
| `docs/sched-run-request-proposal.md` | decisions | authoritative | Phase 5 step 2: request table, sched processor, v1 cut-over, shared-database rule §3.5 |
| `docs/sched-stop-robustness-proposal.md` | decisions | authoritative | round-2 sched findings: stop regression from A, dispatch race, B1 limits, cross-site kill; D/E/F/G (decided and merged: #2294, #2295, #2296) |
| `docs/sched-event-log-proposal.md` | decisions | authoritative | Phase 5 step 3: `vc_eventlog`, sched writing events; Q1–Q8 decided 2026-12-01 |
| `docs/api-v2-migration-manifest.md` | plan | authoritative | this file (added by #2289) |
| `tools/openapi.yaml` | contract | authoritative | the generated OpenAPI spec; its diff is reviewed as the contract |
| `tools/spectral/vcell-api.spectral.yaml` | contract | authoritative | Spectral rules for the style guide; `baseline.txt` records legacy violations |
| `tools/openapi-clients.sh` | contract | authoritative | regenerates the spec and the Java, Python and TypeScript clients |
| `tools/validate-openapi-spec.sh` | contract | authoritative | validates the generated spec |
| `tools/python-fix.sh` | contract | authoritative | post-generation fixes to the Python client (style guide §2.5) |
| `tools/api-spikes/` | evidence | authoritative | Java client on shared DTOs, Python/TS client handling, Arrow round trip |
| `docs/MESSAGING.md` | context | authoritative | brokers and RPC transport; Artemis is the destination |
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
| Decision sheet: https://claude.ai/artifact/FVzVpR2N1PHsfUndR3YY8D | decisions | external | decisions taken autonomously and awaiting the lead architect's ruling; #2279's defaults |

## Decisions not yet in a merged document

A decision lives here only until a merged document records it. Then it moves there, and its row here is
deleted. Reviewers treat these rows as binding.

| Date | Decision | Will be recorded in |
|---|---|---|
| 2026-12-01 | Known, accepted gaps are tracked by reference to issue #2321 | issue #2321, then the design each one belongs to |
| 2026-12-01 | `VCELL_API_CURSOR_KEY` (the `/api/v2` paging-cursor key, #2357) is set per site from a sealed secret. Dev is done (vcell-fluxcd #72). Stage's key is committed but not applied, because stage's Flux kustomization has been failing since 2026-09-27. Prod gets its own key when #2357 reaches a prod release | database-families §2.8 (the cursor) or `RELEASING.md`, when #2357 reaches prod |
| 2026-12-01 | Correctness rule: a sharing group is reused only when its members match exactly. Master applies it to the legacy sharing calls too (#2356); the change is on master only, so prod's 8.1 code keeps its existing group reuse on the shared database until prod moves to the master line. A recorded exception to plan §5.1 rule 6 (prod fixes land on the prod-line branch as well) | database-families §2.6 step 4, when prod moves to the master line |
| 2026-12-01 | The local viewer server's session token (#2375) is on master only, not backported to the 8.1 line; an exception to plan §5.1 rule 6 | when prod moves to the master line |
| 2026-12-02 | Decided for dev: vcell-rest runs OIDC `service` there (vcell-fluxcd #74, `kustomize/config/dev/rest.env:29`), so an anonymous request to an authenticated `/api/v2` endpoint gets `401`, as the designs assume. Stage, prod, island and remote still run `hybrid` and answer `302`; prod switches with its first `/api/v2` release, with the lead architect's OK (`RELEASING.md`) | style guide §9 / DM-22 / hosted-viewer §5 / anonymous-access AA-9 |
| 2026-12-02 | Open: whether dataset-metadata steps 7–9 (desktop, field-data info, pyvcell) are deferred until field values has a desktop step; awaiting the lead architect | dataset-metadata §8 |
| 2026-12-02 | Lead architect: **the desktop has no RPC fallback** (plan D-25). No per-call fallback (transport errors, `5xx`, `401`; every session, signed in or not); no `GET /api/v2/capabilities` check per feature group, v2 for every feature with a v2 endpoint; RPC only for features with no v2 endpoint yet, as their only path. Rests on desktop/server lockstep (`RELEASING.md`). pyvcell keeps its own capability check; the endpoint stays on the server. The desktop code that removes the fallbacks and checks is a separate PR | plan §3.0 D-25, §3.6, §5.1 rule 3, §6, §9, Phases 2 and 6; run-control §4.1; database-families §4.1; dataset-metadata §5.1; field values and mesh §6.1; style guide §6.3; RPC inventory; `RELEASING.md` (all in the PR that adds this row) |
| 2026-12-02 | The open anonymous-access proposal (PR #2387): its **AA-13** (no RPC fallback for sessions not signed in) is superseded by plan D-25, which removes the fallback for every desktop session; its **AA-8** (`anonymousReads` in `GET /api/v2/capabilities`) is no longer needed by the desktop, which does not read capabilities. PR #2387 is not edited here | `docs/api-v2-anonymous-access-design.md`, when PR #2387 is revised |
