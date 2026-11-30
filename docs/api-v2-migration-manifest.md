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
| `docs/api-v2-dataset-metadata-design.md` | proposal | open PR #2279 | Phase 3 dataset metadata design; waits on the decision sheet |
| `docs/sched-run-request-proposal.md` | decisions | authoritative | Phase 5 step 2: request table, sched processor, v1 cut-over, shared-database rule §3.5 |
| `docs/sched-stop-robustness-proposal.md` | decisions | authoritative | round-2 sched findings: stop regression from A, dispatch race, B1 limits, cross-site kill; D/E/F/G (decided and merged: #2294, #2295, #2296) |
| `docs/sched-event-log-proposal.md` | proposal | open PR #2300 | Phase 5 step 3: `vc_eventlog`, sched writing events; Q1–Q8 for the lead architect |
| `docs/api-v2-migration-manifest.md` | plan | authoritative | this file (added by #2289) |
| `tools/openapi.yaml` | contract | authoritative | the generated OpenAPI spec; its diff is reviewed as the contract |
| `tools/spectral/vcell-api.spectral.yaml` | contract | authoritative | Spectral rules for the style guide; `baseline.txt` records legacy violations |
| `tools/openapi-clients.sh` | contract | authoritative | regenerates the spec and the Java, Python and TypeScript clients |
| `tools/validate-openapi-spec.sh` | contract | authoritative | validates the generated spec |
| `tools/python-fix.sh` | contract | authoritative | post-generation fixes to the Python client (style guide §2.5) |
| `tools/api-spikes/` | evidence | authoritative | Java client on shared DTOs, Python/TS client handling, Arrow round trip |
| `docs/MESSAGING.md` | context | authoritative | brokers and RPC transport; Artemis is the destination |
| `tools/debug-bridge/` | context | authoritative | drives the running desktop client; used to verify desktop facades against dev |
| `tools/geometry-server/` | context | authoritative | geometry-server spike, option D of plan §7 |
| `docs/sim-monitor-warning-2026-06-01.md` | context | authoritative | incident note cited by the RPC inventory |
| `docs/3d-renderer-design.md` | context | authoritative | the hosted field viewer (plan §7) and its authorization notes |
| Issue #2293: https://github.com/virtualcell/vcell/issues/2293 | context | external | review round 2 follow-ups (plan §5.2 item 3) |
| Issue #2307: https://github.com/virtualcell/vcell/issues/2307 | context | external | review round 3 tracking issue (plan §5.2 log) |
| Decision sheet: https://claude.ai/artifact/FVzVpR2N1PHsfUndR3YY8D | decisions | external | decisions taken autonomously and awaiting the lead architect's ruling; #2279's defaults |

## Decisions not yet in a merged document

A decision lives here only until a merged document records it. Then it moves there, and its row here is
deleted. Reviewers treat these rows as binding.

| Date | Decision | Will be recorded in |
|---|---|---|
| 2026-11-29 | Dataset-metadata Q-1, answer A: a data URL may name the simulation that holds the results (its `parentSimRef` target); results are readable when the caller can read a document version that links it or any of its children | #2279 (plan D-2, style §10.4, DM-3) |
| 2026-11-30 | D-16 (in the plan since #2291): #2279's desktop capability check uses `GET /api/v2/capabilities` (#2297) instead of its `VCell-Api-Areas` header | #2279 (DM-12) |
| 2026-11-30 | v1 status checks that the simulation belongs to the given BioModel version; a mismatched pair is answered like an unknown simulation (404). The lead architect's decision | `sched-run-request-proposal.md` §3.8 "As built in 2c" (this PR) |
| 2026-11-30 | Cached VCML (`vc_biomodelxml`, `vc_mathmodelxml`) is not authoritative for permissions or curation; access and curation status come only from the relational rows, and v2 never decides or reports access from cached VCML. The lead architect's decision | `database-design-patterns.md` "Cached VCML" (this PR) |
| 2026-11-30 | Saved document versions are immutable; an exceptional in-place edit needs the lead architect's agreement and clears or rewrites the matching XML cache row in the same transaction. The lead architect's decision | `database-design-patterns.md` "Cached VCML"; plan §5.2 risky areas (this PR) |
