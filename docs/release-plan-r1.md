# R1 release plan (8.1.10.01): proposed

Status: **PROPOSED, drafted 2026-12-01.** Nothing here has been done. Every step that touches stage, prod or
vcell-fluxcd waits for the lead architect's approval, and prod needs his explicit permission, asked for first
(plan §5.1 rule 1). Decisions marked **PROPOSED** are open. The questions that need an answer are in §7.

Context: [`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5.1 (rings, R1/R2/R3, rules),
[`RELEASING.md`](RELEASING.md) (versioning, release-cut steps), the repo `deploy` skill
(`.claude/skills/deploy/SKILL.md`) and `tools/release/`.

## 1. What R1 is

R1 is the next prod release on the 8.1 line. It carries:

- **#2248**, the data-service fix for unresponsive archive storage (a `SimulationData` cache miss no longer
  stats the secondary directory when the data is on primary). Prod has no fix for the freezes of 2026-11-25/26
  until R1 ships.
- **#2256 and #2268**, the v0 RPC telemetry (one ECS-named log line per call) and desktop client identification
  (`VCell-Client`, `VCell-Client-Version` on every request).
- The RPC fixes already live from 8.1.9.02 (#2251 / #2257) and 8.1.9.03 (#2269), unchanged.

R1 starts the Phase 7 telemetry clock (plan §5.1, "When the telemetry starts counting"). It is made for #2248,
so it satisfies rule 5 (no release made only to collect telemetry).

**Version: 8.1.10.01.** It is a PATCH bump from prod's 8.1.9.03 (`RELEASING.md`: "Cutting a release means a
PATCH release"). BUILD resets to `01`. It is not a MINOR: R1 is not a public release event.

## 2. Source: `vc8.1-prod` as it stands, with no cherry-picks

Checked 2026-12-01 against `origin/vc8.1-prod` = **`c9a8b71cae`** (2026-11-28):

- Prod runs **8.1.9.03** on every vcell image (`kubectl -n prod get deploy -o wide`). The webapp image is
  `vcell-webapp-prod:8.1.9.03`.
- The tags 8.1.8.07, 8.1.9.01, 8.1.9.02 and 8.1.9.03 (`fdc8915185`) are all ancestors of `vc8.1-prod`, and none
  is on master. `vc8.1-prod..8.1.9.03` is empty, so the branch holds everything prod runs (rule 6 holds).
- `8.1.9.03..vc8.1-prod` holds exactly the R1 content: five commits from three PRs, plus the merge commits of
  #2257 and #2269, whose content already shipped in the 8.1.9.02 and 8.1.9.03 tags.

| PR | Commits | What |
|---|---|---|
| #2248 | `d57ad63045` | Data service: don't touch secondary storage when the data is on primary |
| #2256 | `5d04dd34e1`, `890f3d5ccc` | v0 RPC: one structured log line per call; desktop client identifies itself |
| #2268 | `d459e10623`, `ac5c5692b3` | Client identification moved to vcell-core; ECS field names, aborted responses, MDC restore |

The delta is 11 files (+542/−18): `RpcCallTelemetry`, `RpcRestlet`, `VCellApiClient`, `ClientRequestManager`,
`ClientIdentification`, `ErrorUtils`, `DataSetControllerImpl`, `SimulationData` and three tests. It has no
`pom.xml` change, no new dependency and no SQL.

**Dependencies on master-only code: none found.** #2256 and #2268 were built as backports onto `vc8.1-prod`
(base branch `vc8.1-prod`). Their `build`, `CI-Test-group-Fast` and `CI-Test-group-Quarkus` checks passed
there, as did those of #2248 and #2269. `ClientIdentification` is new on the branch (#2268 moves it into
vcell-core there). The 8.1 line has no `/api/v2` code at all (`git grep /api/v2 origin/vc8.1-prod -- '*.java'`
is empty).

**PROPOSED: tag `c9a8b71cae` (or the branch head after the CHANGELOG commit in §5 step 2).** Nothing to
cherry-pick or merge.

**Gap: regression hasn't run on this head.** The last `regression.yml` run on `vc8.1-prod` was 2026-11-25,
before #2248, #2256, #2257, #2268 and #2269 merged. It has to run first (§5 step 1).

## 3. Conflicts and risks

**Shared Oracle schema: R1 needs no DDL.** The delta touches no database code. Since 8.1.9.03 the shared
schema gained only additive master-side objects (`vc_simrunrequest`, `vc_eventlog`, `vc_announcement` and the
AccessPolicy and job-query indexes, per the DDL log in `database-design-patterns.md`), and 8.1.9.03 already
runs against them. The 8.1 sched neither reads nor writes them.

**Client compatibility: R1 must be a full lockstep release (`server_only=false`).**
- `ClientServerManager` (vcell-apiclient) warns when the client's and server's MAJOR, MINOR or PATCH differ. A
  9 → 10 PATCH bump therefore shows every installed 8.1.9.x client a "software version mismatch" dialog. Sessions
  open during the deploy get "The VCell server was updated while you were working". The client keeps working.
  This is the expected, intended push to reinstall.
- The Rel installers on `vcell.org/webstart/Rel` are still **8.1.9.01**: 8.1.9.02 and 8.1.9.03 were
  server-only (CD-sites runs 46035529534 and 46170305484 skipped every installer job). Only the R1 installers
  send `VCell-Client-Version`. Older installs log `client.version=none`, which is the long-tail measure (plan
  §5.1).
- Old clients against the R1 server: the delta changes no class that RPC serializes, so 8.1.9.x clients keep
  working apart from the warning. The new headers are ignored by any server that predates them.

**clientgen and installer build.**
- `tools/release/release-and-deploy.sh` tags master's head only (`MASTER_SHA`), so R1 is cut by hand with
  `gh release create --target <vc8.1-prod sha>`, as 8.1.9.01–.03 were. CI-full on an 8.1 tag has built
  everything, clientgen included, for 8.1.8.05 through 8.1.9.03.
- clientgen is release-critical: no prod deploy until CI-full, including `tag-and-push`, is green for
  8.1.10.01. Never cancel CI-full before `tag-and-push`.
- The 32-bit `*_latest_32bit` link trap doesn't apply. `vc8.1-prod` has the Corretto/64-bit installer backport
  (#2246), so `link-installers.sh` from this tag keeps the 64-bit redirects.
- Webapp: the 8.1 line publishes per-site images (`vcell-webapp-stage`, `vcell-webapp-prod`; the 8.1.9.x tags
  exist) and no single `vcell-webapp` image. vcell-fluxcd `deploy.yaml` falls back to `vcell-webapp-<overlay>`
  when the single image is missing, so both stage and prod resolve correctly.

**`/api/v2` preconditions don't apply.** R1 serves no `/api/v2` endpoints. The `RELEASING.md` list "Before the
first prod release that serves `/api/v2`" (prod ingress route, prod cursor key and so on) is for R2, and prod's
ingress and secrets are unchanged by R1.

**Other risks.**
- Telemetry log volume: one INFO line per v0 call on `api`. Dev has run it since 8.3.5.02, and prod's volume is
  higher. Watch Loki ingestion after the deploy.
- The data-service change runs in prod for the first time. The unit test has a hung-mount negative control,
  and the master twin (#2247) has run on dev since 8.3.5.01.

## 4. Rehearsal on stage

Rule 2: a prod-line release can't run on dev (dev runs master), so it is rehearsed as a full release on stage.
**Stage must first be repaired (Appendix A).** The repair is a resume, not a reseal, so it is cheap.

**PROPOSED sequence:**
1. Repair stage idle (Appendix A, steps A1–A4): vcell-fluxcd sets the stage replicas to 0 in git, then
   `flux resume`. Stage then reconciles to `main` with no pods running.
2. Cut 8.1.10.01 (§5 steps 1–4).
3. Dispatch CD-sites to stage: `gh workflow run site_deploy.yml --ref master -f vcell_version=8.1.10
   -f vcell_build=01 -f vcell_site=test -f server_only=false`. This builds the Test installers into
   `webstart/Test` and commits "Changed image tag of stage to 8.1.10.01" to vcell-fluxcd.
4. A vcell-fluxcd PR sets the stage replicas back to 1. Flux brings stage up directly on 8.1.10.01.
5. Check, on stage:
   - all 13 deployments Running on 8.1.10.01, 0 restarts after 30 min; `flux get kustomization vcell-stage`
     Ready at the new revision; the `vcell-sif-prepull` Job Complete;
   - install the Test client from `vcell.org/webstart/Test` (Windows and Mac), log in, open a saved model,
     run a short ODE and a short PDE simulation, view results (this exercises `data` on the #2248 path);
   - `api` logs carry the RPC telemetry line with `client.version=8.1.10.01`. An 8.1.9.x client gives
     `client.version=none`, and also shows the mismatch dialog as expected;
   - the webapp loads; `/api/v1/publications` answers 200.
6. Scale stage back to 0 (a vcell-fluxcd PR) once the lead architect has seen the results.

Stage-specific notes:
- Stage writes to **prod's database** (shared schema, `VCELL_SERVER_ID=TEST`). Its sched dispatches only TEST
  jobs, and its config keys match prod's exactly (compared 2026-12-01; only the site values differ). It is a
  faithful rehearsal, and it touches real rows.
- Stage carries two things prod lacks, the `/api/v2/` ingress route (fluxcd #71) and `VCELL_API_CURSOR_KEY`
  (#72). The 8.1 server ignores both, so they don't make the rehearsal less faithful.
- The SIF prepull on stage writes the 8.1.10.01 opt and batch SIFs into `/share/apps/vcell3/singularityImages`,
  which prod also uses. That is harmless: it pre-stages prod's images.

**If stage can't be repaired** (the resume fails on something other than what Appendix A expects):
- *Alternative 1 (PROPOSED fallback):* apply the stage overlay by hand while the kustomization stays suspended:
  `kustomize build overlays/stage | kubectl apply --server-side`. Risk: it rehearses the release but not the
  Flux path prod uses. Changes outside git could be pruned or overwritten later, and stage drifts further.
- *Alternative 2:* skip the rehearsal. That needs the lead architect to waive rule 2, as happened de facto for
  8.1.9.02/.03. Risk: the first lockstep 8.1 installer build since 8.1.9.01, the telemetry backport and the
  data-service change all meet production first. Not recommended. Unlike those two, R1 is not an urgent
  security fix.

## 5. Release steps (8.1.10.01)

Steps 1–5 change no site except stage. Step 6 is the permission gate. Nothing in this section has been done.

1. **Regression on the prod line:** `gh workflow run regression.yml --ref vc8.1-prod`. It must pass on
   `c9a8b71cae`, or on the step 2 head if step 2 adds a commit.
2. **Release-cut docs (`RELEASING.md` steps 1–2).** Add a `## [8.1.10.01]` section to master's `CHANGELOG.md`,
   where the 8.1.8.x prod-line sections live, with Highlights (archive-storage freeze fix; the desktop now
   identifies itself), Fixed (#2248), Added (#2256, #2268), and Notes for API consumers ("No `/api/v1/` schema
   changes in this build."; new request headers `VCell-Client`, `VCell-Client-Version`). See §7 Q3 for the
   copy on `vc8.1-prod`.
3. **Tag and release** (lead architect's go for the tag):
   `gh release create 8.1.10.01 --repo virtualcell/vcell --target <vc8.1-prod sha> --title "8.1.10.01 (R1:
   archive-storage fix, v0 telemetry)" --notes-file <section.md>`.
4. **Watch CI-full to the end,** including clientgen and `tag-and-push`. Recover failures with
   `gh run rerun <id> --failed`. Never cancel.
5. **Stage rehearsal** (§4, steps 3–6).
6. **Ask the lead architect for prod permission** (rule 1). Include the rehearsal evidence, the deploy window
   and the user-facing note about the mismatch dialog.
7. **Prod:** `gh workflow run site_deploy.yml --ref master -f vcell_version=8.1.10 -f vcell_build=01
   -f vcell_site=rel -f server_only=false`.
8. **Verify** (§6), then `tools/release/verify-deploy.sh 8.1.10.01 rel`.
9. **Record:** plan §5.1, "R1 shipped <date>; the Phase 7 clock starts <date>"; the GitHub release body =
   the CHANGELOG section.

## 6. Prod verification and rollback

**Verification (within the first hour, then the next day):**
- vcell-fluxcd shows "Changed image tag of prod to 8.1.10.01". `flux get kustomization vcell-prod` is Ready at
  that revision. Every prod deployment runs 8.1.10.01 (webapp `vcell-webapp-prod:8.1.10.01`) with 0 restarts.
- Installers: `vcell.org/webstart/Rel` serves 8_1_10_01 for win64, linux64 and mac. `updates.xml` lists
  8.1.10.01, its checksums match the files, the 32-bit redirects are intact, and the Mac checksum matches the
  stapled dmg.
- Function: log in with the new Rel client, open a model, run a short simulation, plot results. The webapp
  loads and `/api/v1/publications` answers 200. The vcellNagios health simulation passes.
- Telemetry: the `api` logs (Loki, tenant uchc) carry the RPC call line. Both `client.version=8.1.10.01` and
  `client.version=none` appear.
- `data`: no "Server is temporarily not responding (server Data …)" in `api` logs for 24 h.

**Rollback (PROPOSED triggers: crash loop, login failure, data reads failing, installers not published):**
- *Server only, fastest:* `site_deploy.yml … -f vcell_version=8.1.9 -f vcell_build=03 -f vcell_site=rel
  -f server_only=true`. The fluxcd prod tag returns to 8.1.9.03 and Flux rolls back. Rel installers stay at
  8.1.10.01. Those clients show the mismatch dialog against 8.1.9.03 but work (no serialized-class change).
- *Full:* the same with `server_only=false`. This rebuilds and republishes the 8.1.9.03 installers. The tag
  postdates #2246, so the 32-bit links stay correct.
- No database rollback: R1 has no DDL.
- Any rollback is itself a prod deploy and needs the lead architect's permission, unless he grants a standing
  rollback permission with the step 6 go (Q5).

## 7. Open questions for the lead architect

1. **Stage's resting state.** PROPOSED: idle by declaration (replicas 0 in the stage overlay), scaled up only
   for a rehearsal. The alternative, a plain resume, starts all 13 stage pods on 8.3.5.01 against prod's
   database.
2. **The stage suspension of 2026-09-27T01:53Z.** It was made with the `flux` CLI during the Oracle-password
   reseal, and the deployments were scaled to 0 two seconds later. Was anything else intended, such as keeping
   stage off the database until something was checked? If not, Appendix A's resume stands.
3. **Where the prod-line CHANGELOG lives.** Master's `CHANGELOG.md` has 8.1.8.x sections but none for
   8.1.9.01–.03 (pending, #2207), and `vc8.1-prod`'s stops at 8.1.6.02, so the tag tree isn't
   self-describing (`RELEASING.md` step 4). PROPOSED: write R1 (and backfill 8.1.9.x) on master, and also
   commit the R1 section to `vc8.1-prod` before tagging.
4. **The release narrative.** R1 is on the 8.1 line, but `RELEASING.md` points new user-facing items at the
   in-progress `release-notes/major/8.2.md`. PROPOSED: a short entry in `8.1.md` (prod's line), not `8.2.md`.
5. **The deploy window and user notice** for the mismatch dialog every 8.1.9.x user will see. Is rollback
   pre-authorised as part of the prod go?
6. **Rule 2 exception** for 8.1.9.02/.03 (still undecided, plan §5.1). Does it set a precedent for R1, or is R1
   rehearsed regardless (this plan assumes it is)?
7. **Monitoring.** Stage sat suspended and failed for two months unnoticed. Should a Flux alert on a
   suspended or not-Ready kustomization be added (a vcell-fluxcd change, for later)?

---

## Appendix A. Stage Flux repair

Investigated read-only on 2026-12-01 (`kubectl`, controller logs, `flux diff` server-side dry run, vcell-fluxcd
`origin/main` at `c03cb0e`). Nothing was changed. No secret values appear here.

### Root cause

**The `vcell-stage` Kustomization is suspended, so its status has been frozen since 2026-09-27. The failed
SealedSecret health check it shows is stale.**

Evidence:
- `spec.suspend: true` on the cluster object. Its managed fields show the field set by the `flux` CLI (manager
  `flux`, Update) at **2026-09-27T01:53:17Z**, i.e. `flux suspend kustomization vcell-stage`. The git
  definition (`clusters/vxrails/vcell-stage-kustomization.yaml`) has no `suspend`, and it is identical to
  dev's apart from the names. A suspended Kustomization is never reconciled, so neither git changes nor the
  `interval` nor `retryInterval` run.
- The failure was a single reconcile already in flight. `lastAttemptedRevision` is **`cf512a5`** ("Reseal …
  with the corrected Oracle password", 21:34 EDT), whose health check began about 01:49Z and timed out after
  15 min at 02:04:44Z. That was eleven minutes *after* the suspend. `lastAppliedRevision` is `b9c7274`, but
  **cf512a5 is what is actually applied**: Flux applies before it health-checks, and the in-cluster stage
  `rest-secrets` ciphertexts match cf512a5's file entry for entry (compared by hash), not b9c7274's.
- The SealedSecrets are healthy now. All five stage SealedSecrets show `Synced=True` and
  `observedGeneration == generation` (7). The sealed-secrets controller logged `Unsealed` for every stage secret
  when it restarted on 2026-10-22. `kstatus` would report them Current today.
- Why they were InProgress at 02:04Z (inferred, not provable now that the events have expired): the
  controller hadn't caught up on the reseal within the 15-minute window. This was during the RKE2
  certificate-expiry outage (etcd peer certs on cp-01/cp-02 expired 2026-09-26; k8s-wn-02 NotReady from
  2026-09-26 until the recovery on 2026-09-28). Every SealedSecret in dev, prod and stage shows its last status
  update at **2026-09-28T16:25Z**, the recovery. Dev and prod weren't suspended, so they retried and went
  Ready. Stage never retried.

**Sealing is correct, so no reseal is needed.** The stage files on `main` are sealed for namespace `stage`
under the default strict scope, the same shape as dev's. The controller decrypts them with its current key (the
2026-10-22 `Unsealed` events). The only stage secret change since then, `VCELL_API_CURSOR_KEY` (#72), was
sealed the same way, and the dry run accepts it.

**The health check doesn't wait on anything that can't become Ready while stage is scaled to 0.** `kstatus`
treats a Deployment with 0 desired replicas as Current. But the 0 isn't in git. The stage deployments were
scaled to 0 by hand (applied at 01:53:19Z, two seconds after the suspend; `spec.replicas` now has no field
manager), while the overlay declares `count: 1` for all 13. **A resume puts them back to 1**, and the health
check then waits up to 15 min for 13 pods and the `vcell-sif-prepull` Job.

### What a resume would apply (from `flux diff`, against stage as it is now)

| Change | Source commit(s) since `b9c7274` |
|---|---|
| Already applied: resealed `api-secrets`, `jwt-secret`, `rest-secrets`, `vcell-ssh-secret` (corrected Oracle password) | `cf512a5` |
| sched and submit `VCELL_SSH_CMD_CMDTIMEOUT` 10000 → 120000 | `29ca456` |
| `vcell-sif-prepull` Job rewritten (pulls every `VCELL_HTC_*_APPTAINER_IMAGE` the site sets; OPT and BATCH required) and created anew | `ce6f943` (base) |
| Images 8.0.25.01 → **8.3.5.01** (vcell-service, vcell-rest, vcell-exporter, vcell-s3proxy); webapp `vcell-webapp-stage:8.0.25.01` → `vcell-webapp:8.3.5.01`; `softwareVersion` `Test_Version_8.3.5_build_01`; opt and batch SIFs 8.3.5.01 | `b41cfea` (8.3.3.03), `fd31b7e` (8.1.9.01), `6833815` (8.3.5.01); only the last matters |
| Ingress: `/api/v2/` → `rest` | `ab5878a` (#71) |
| `rest-secrets` gains `VCELL_API_CURSOR_KEY` | `d77433d` (#72) |
| **All 13 deployments 0 → 1 replicas** (drift correction, not a commit) | overlay `replicas:` (unchanged since 2025-10) |
| Six env ConfigMaps (api, data, db, rest, sched, submit) regenerated under new hashes, old ones pruned | follows from the config changes above |

No other `main` commit since `b9c7274` touches `kustomize/overlays/stage`, `kustomize/config/stage`,
`kustomize/base` or the stage Kustomization. The remaining commits change dev or prod only.

### Fix (PROPOSED, for approval; nothing done)

- **A1.** vcell-fluxcd PR: set every stage `replicas` count to 0 in `kustomize/overlays/stage/kustomization.yaml`
  (Q1), so the idle state lives in git and a resume starts no pods.
- **A2.** After merge, preview it again: `flux diff kustomization vcell-stage --path <checkout>/kustomize/overlays/stage`.
  Expect the table above without the replica row.
- **A3.** `flux resume kustomization vcell-stage`, which reconciles at once. Then `flux get kustomization
  vcell-stage` should be Ready at the merged `main` revision within about 15 min. The one thing that can still
  hold it is the `vcell-sif-prepull` Job, which must finish (it pulls the 8.3.5.01 SIFs; on failure, see `kubectl -n stage
  logs job/vcell-sif-prepull`).
- **A4.** Check `kubectl -n stage get sealedsecret,secret,ingress,deploy`. The SealedSecrets are Synced,
  `rest-secrets` has 6 keys, the ingress has `/api/v2/`, and the deployments are at 0/0.

If the lead architect prefers a plain resume instead of A1, stage comes up on 8.3.5.01 with all 13 pods
writing to prod's database as server `TEST`. That works, but it isn't needed for R1, and §4 step 3 would
replace it with 8.1.10.01 anyway.
