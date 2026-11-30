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
| `docs/sched-run-request-proposal.md` | proposal | open PR #2288 | Phase 5 step 2: request table, sched processor, v1 cut-over, shared-database rule §3.5 |
| `docs/sched-stop-robustness-proposal.md` | proposal | open PR #2290 | round-2 sched findings: stop regression from A, dispatch race, B1 limits, cross-site kill; D/E/F/G |
| `docs/sched-event-log-proposal.md` | proposal | open PR #2300 | Phase 5 step 3: `vc_eventlog`, sched writes `simulation-job` events with the job status (outbox), cleanup; §4.3 gate |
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
| Decision sheet: https://claude.ai/artifact/FVzVpR2N1PHsfUndR3YY8D | decisions | external | decisions taken autonomously and awaiting the lead architect's ruling; #2279's defaults |

## Decisions not yet in a merged document

A decision lives here only until a merged document records it. Then it moves there, and its row here is
deleted. Reviewers treat these rows as binding.

| Date | Decision | Will be recorded in |
|---|---|---|
| 2026-11-30 | `/api/v1` may change during the migration; the transition is fast and dev-only (replaces P5-21) | #2291 (style guide §6.2, plan header); #2288 (run-control design P5-21, §4.2, §4.3) |
| 2026-11-30 | Dev and prod share one database: additive-only schema changes, only prod-readable values, cascading and indexed foreign keys, every DDL needs the lead architect's OK | #2291 (`database-design-patterns.md`, "Shared database"); #2288 (proposal §3.5) |
| 2026-11-30 | pyvcell may change along the way, but its releases don't track intermediate steps; pyvcell `main` defaults to the dev site until its next release | #2288 (run-control design §4.2) |
| 2026-11-30 | Only the latest run should be active, but stray Slurm processes from older runs can exist and the state machine must ignore their messages; retries have been off for 10+ years | #2288 (proposal §3.2, Q4) |
| 2026-11-30 | #2288 Q1, Q2, Q5: yes | #2288 (proposal §6) |
| 2026-11-30 | Independent review rounds are part of the plan; reviewers report, the author reacts in batches, with guards against explaining findings away | #2289 (plan §5.2) |
| 2026-11-30 | D-16: one `GET /api/v2/capabilities` endpoint, built before the first desktop step that needs it (default taken in review round 2; the lead architect may overturn it) | #2291 (plan §3.0, D-16); #2279 (DM-12) |
| 2026-11-30 | The ZombieKiller is the mechanism for killing a stopped job's still-running solver (the lead architect's suggestion; #2290 change E) | #2290, once approved |
