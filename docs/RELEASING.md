# Releasing VCell

This document defines the release-notes and versioning conventions for VCell.
It is the source of truth for how a VCell release is described, versioned,
and communicated to its three audiences.

## Audiences and artifacts

VCell has three release-notes audiences. Each is served by a distinct artifact,
but all artifacts derive from one canonical source in this repository.

| Artifact | Audience | Granularity | Location | Source of truth? |
|---|---|---|---|---|
| `CHANGELOG.md` | Developers, API integrators | One section per **tagged build** | repo root | Yes — canonical engineer-track log |
| `release-notes/major/<version>.md` | End users / scientists | One file per **public release** (e.g. `7.7.md`, `8.0.md`) | this repo | Yes — canonical user-facing narrative |
| GitHub release body | Developers (existing channel) | Per tag | github.com | No — copy-pasted from `CHANGELOG.md` at release-cut |
| vcell.org accordion (`/run-vcell-software`) | End users | One entry per public release | external website | No — transcribed from `release-notes/major/<version>.md` when prod rolls |

If the website ever drifts from the repo, the repo wins and the website is
corrected. Never edit the website without also updating the repo doc.

## Versioning

VCell uses a 4-part version: `MAJOR.MINOR.PATCH.BUILD`.

| Part | Meaning | Triggered by |
|---|---|---|
| `MAJOR` | A very large new capability. Rare. | Release-engineering decision. |
| `MINOR` | A public release event — a version announced to users. | Release-engineering decision. |
| `PATCH` | **Every ordinary release.** The default. | Release-engineering decision. |
| `BUILD` | CI auto-incrementing build counter | Automatic. Each push that produces a release artifact increments this. |

**Cutting "a release" means a PATCH release.** That is the normal case and the
one to assume unless told otherwise: 8.1.0.01 → 8.1.1.01 → 8.1.2.01. A release
is not held back from PATCH because it contains a new feature, and does not earn
a MINOR by containing one. Almost every release VCell ships is a PATCH.

MINOR marks a **public release event**: a version given a name, announced to
users, and written up as its own narrative under `release-notes/major/` and its
own vcell.org accordion entry. It is a decision about announcing, not about the
size of the diff.

MAJOR is for a very large new capability and is rare.

The first three parts are intentional human decisions; the fourth is
mechanical. `7.7.0.77` and `7.7.0.78` are the 77th and 78th builds of the
`7.7.0` line. `8.0.0.01` is the first build of the `8.0.0` line.

**What counts as a public release event:**
- A new modeling modality with its own identity (e.g. SpringSaLaD GA)
- A major UI or workflow overhaul worth highlighting on vcell.org

**A user-facing breaking change** — a file-format incompatibility, a silent
change in simulation results, the removal of a feature users depend on — is
called out prominently in the release's `Highlights.` paragraph. It does not by
itself force a MAJOR or MINOR bump.

API breaking changes are tracked under `CHANGELOG.md` `### Changed` and
`### Removed` rather than forcing a MAJOR bump, since API consumers track
the OpenAPI spec separately. However, a release that includes a removed
or renamed `/api/v1/` endpoint should be called out prominently in
`Highlights.` so integrators notice.

## `CHANGELOG.md` format

Follows [Keep a Changelog](https://keepachangelog.com/). One section per
tagged build, newest first. Each section opens with a `**Highlights.**`
paragraph and is followed by flat Keep-a-Changelog categories.

### Section template

```markdown
## [8.0.0.02] - 2026-05-19

**Highlights.** One-to-three sentence prose summary of the release.
This paragraph is the user-facing story and is the source copy for the
vcell.org accordion entry. Lead with the most impactful change.

### Added
- New feature description. (#2617)

### Changed
- Behavior change description. (#2617)

### Deprecated
- Soon-to-be-removed feature description. (#2617)

### Removed
- Removed feature or endpoint description. (#2617)

### Fixed
- Bugfix description. (#2617)

### Security
- Security-relevant change description. (#2617)

### Notes for API consumers
- Schema/endpoint changes in `/api/v1/` or `/api/v2/`, legacy RPC methods refused or retired,
  breaking client-generation
  diffs, or deprecation timelines for integrators. Use "No
  `/api/v1/` schema changes in this build." when there are none, so
  silence is unambiguous.
```

Rules:
- Omit any category that has no entries for the build.
- Bullets are imperative or descriptive, not first-person.
- Reference PRs with `(#1693)` style, not full URLs.
- No per-bullet audience tags (`[user]`, `[api]`, etc.). API consumers
  scan `Changed` and `Removed` for breaking changes; the `Highlights.`
  paragraph carries the end-user narrative.

### Unreleased section

The top of `CHANGELOG.md` keeps an `## [Unreleased]` section as a
scratchpad. The release manager may pre-populate it between cuts but is
not required to — the formal write-up happens at release-cut time.

## Major-release documents

Each public release gets a file at `release-notes/major/<version>.md`.
By default, one file per `MAJOR.MINOR` line, not per build.

- `release-notes/major/8.0.md` — VCell 8.0
- `release-notes/major/8.1.md` — VCell 8.1
- `release-notes/major/8.2.md` — VCell 8.2 (never released to production; absorbed by 9.0)
- `release-notes/major/9.0.md` — VCell 9 (in progress)

### The narrative name and the build version may differ

The name a release is given for users is a separate decision from the
version its builds carry, and the two are allowed to diverge. Build
numbers are never restated once published; the narrative decides which
builds it covers.

This has already happened once. **VCell 8.0** is the 8.0.0 builds only
— 8.0.0.01 through 8.0.0.03, the SpringSaLaD GA that ran in production
from 2026-05-21 to 2026-08-14. Everything released after 8.0.0.03 is
**VCell 8.1**, even though those builds are numbered 8.0.2.01 through
8.0.28.01. The numbering was realigned at **8.1.0.01**, so the two agree
again from that build onward; the divergence covers 8.0.2.01–8.0.28.01
only.

So, at release-cut time, add the user-facing items to the narrative
file for the release **currently being accumulated**: the newest file in
`release-notes/major/` whose `**Released:**` line says it is in progress
(`9.0.md` as of 2026-12-28, which the dev-line 8.3.x builds also feed).
That is not necessarily the file whose name matches the build's
`MAJOR.MINOR`. `CHANGELOG.md` is unaffected: it is organised strictly
by build version and always records the real number.

When a long-running `MAJOR.MINOR` line accumulates multiple distinct
production rollouts that each warrant their own public release event,
split the file into named epoch files and keep a short index file at
the canonical `<MAJOR.MINOR>.md` path:

- `release-notes/major/7.7.md` — index pointing at three epochs:
  - `release-notes/major/7.7-initial-release.md`
  - `release-notes/major/7.7-feature-update.md`
  - `release-notes/major/7.7-stability-update.md`

The epoch boundary is "another prod-roll after a significant gap or
content batch." Each epoch file is its own vcell.org accordion
entry; the index file is repo-only navigation.

These are curated narratives written for end users. They are the source
of truth for the vcell.org `/run-vcell-software` accordion. When prod
rolls to a new publicly-released version, the matching file is transcribed to
the website.

### File template

```markdown
# VCell <version>

**Released:** <date prod rolled, or "in progress" until then>

<One-paragraph headline. Why does this release matter to a VCell user?
What can they do now that they could not before? Lead with the feature
that justified the MAJOR or MINOR bump.>

## What's new

### <Major feature 1>

<Two to four paragraphs. What it is, who it's for, how to access it.
Include screenshots if available. Link to UserDocumentation pages and
tutorials.>

### <Major feature 2>

<...>

## Improvements

<Bulleted list of smaller user-visible improvements rolled up across
the public release.>

## Bug fixes

<Bulleted list of notable user-visible bug fixes.>

## API and integration changes

<Notes for users of vcell-rest, vcell-cli, the Python/Java/TypeScript
clients, or BioModels integrations. Breaking changes called out
explicitly with migration guidance.>

## Known issues

<Open issues users should be aware of in this release.>

## Acknowledgements

<Optional: contributors, funding citations, PI credits for major features.>
```

The file may be drafted while the public release is still in
development (e.g., partially complete on a `stage`-deployed build). It
is not transcribed to the website until prod rolls.

## Release-cut procedure

For a fix to a vulnerability, follow [`SECURITY-FIXES.md`](SECURITY-FIXES.md) as well as this procedure: it
changes what the PR, the CHANGELOG and the release notes may say.

Which sites a release goes to, in what order, and who may approve a prod release: see the release
plan in [`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5.1 (rings dev, stage and
prod; prod only with the lead architect's explicit permission; prod-line fixes on `vc8.1-prod` and
master).

**Desktops must not be deployed against a server older than their own version.** Each site's desktop installers
are built (clientgen) in the same CD run as its server, and the two ship in lockstep. Since 2026-12-02 this is
load-bearing: the desktop has no RPC fallback and no capability check for `/api/v2` (plan D-25), so a desktop
installed against an older server would call v2 endpoints that server does not have, and fail.

**Order and rollback** (decided 2026-12-03 by the lead architect, decision B). A release's installers are published
only after its server rollout on that site is verified (the dev smoke test). A server is never rolled back past a
release whose desktop is already published; roll forward instead. A site's v2 configuration (ingress route, OIDC
`service` type, `vcell.api.areas`, `VCELL_API_DATA_ANONYMOUS`, the cursor key) is part of the release. A desktop also refuses to connect to a server
older than itself (a lower MAJOR.MINOR.PATCH), using `GET /api/v2/version` (plan D-16, decision C; built #2402): it
shows "The VCell server hasn't been updated to this version yet" and works offline. A server without that endpoint
(older than the endpoint) is refused the same way. So publishing installers before their server is rolled out locks
the new desktops out of that site until it is.

**How the order is enforced.** CD-sites (`.github/workflows/site_deploy.yml`) runs twice per release:

1. The normal run (`server_only=false`) builds and notarizes the installers, keeps them as the run's `installers`
   artifact for 7 days, and rolls the server out (the vcell-fluxcd dispatch). It publishes nothing. It still waits
   for the installers to build before rolling the server, so a server never goes out without its desktop ready.
2. After `tools/release/verify-deploy.sh` passes (pods on the new tag and Ready, and the site's
   `GET /api/v2/version` `serverVersion` names the release, or `/api/v0/swversion` on a server older than that
   endpoint), a run with `publish_installers_only=true` and `installers_run_id=<run 1>` publishes run 1's
   installers to `webstart/<Site>`. That run refuses unless run 1 rolled out this same version to this same site, and
   unless the site itself reports the version within 15 minutes (`tools/release/check-site-version.sh`).

`tools/release/release-and-deploy.sh` does both runs with the verify between them; `tools/release/publish-installers.sh`
does the second one alone. **Running CD-sites by hand (from the Actions tab or `gh workflow run`) does only the first run.**
It ends green with the server rolled out and the installers **not** published, and the site's updater keeps offering
the previous release. So a hand-run release is always two steps:

```bash
tools/release/verify-deploy.sh <version> <site>                      # until it reports VERIFIED
tools/release/publish-installers.sh <version> <site> <cd-run-id>     # <cd-run-id>: the hand-run CD-sites run
```

Publish within 7 days, while that run's `installers` artifact exists. The CD-sites run's summary carries an
"Installers not published" warning with the exact command, and `verify-deploy.sh` says (check 7, informational)
whether `webstart/<Site>/updates.xml` already offers the version. `server_only=true` rolls the server and builds no installers, as before. Procedure:
[`.claude/skills/deploy/SKILL.md`](../.claude/skills/deploy/SKILL.md); scripts: [`tools/release/`](../tools/release/README.md).

**The minimum client version** (plan D-16, decision C). Each site's vcell-rest has four settings, in vcell-fluxcd
`kustomize/config/<site>/rest.env`, one line each, no quotes:

```
VCELL_CLIENT_MINIMUM_VERSION=Rel_Version_8.3.7_build_01
VCELL_CLIENT_MINIMUM_RECOMMENDED_VERSION=
VCELL_CLIENT_CURRENT_VERSION=
VCELL_CLIENT_DOWNLOAD_URL=https://vcell.org
```

- `VCELL_CLIENT_MINIMUM_VERSION`: the oldest desktop the site accepts, as a VCell version (`Rel_Version_8.3.7_build_01`)
  or four dotted numbers (`8.3.7.01`), compared by MAJOR.MINOR.PATCH.BUILD. Unset: no minimum. A desktop below it does
  not connect ("You must update VCell to continue", with a button that installs the update), and a running one is disconnected at its
  next `/api/v2` request, which gets `426 client-too-old`. Offline work goes on.
- `VCELL_CLIENT_MINIMUM_RECOMMENDED_VERSION`: the oldest desktop whose user is not asked to update, written and compared like the
  minimum. A desktop below it still connects, but when it starts it offers the latest installer, and its window shows a
  warning. Unset: nobody is asked. One above the current version is reported as the current version. Only desktops that
  know this setting follow it; older ones offer every newer installer at each start.
- `VCELL_CLIENT_CURRENT_VERSION`: leave unset, so it is the server's own version (lockstep). Desktops at or above the
  minimum whose release (MAJOR.MINOR.PATCH; BUILD is ignored) is older than it get a quiet "Newer version
  available" notification, once the installer is published; a newer BUILD of the same release gives no notice.
- `VCELL_CLIENT_DOWNLOAD_URL`: unset means `https://vcell.org`.
- A value that is not a VCell version is logged at `WARN` by vcell-rest at startup and ignored (no minimum or recommendation). Check
  `GET /api/v2/version` after the rollout: it shows the values in force.

**Raising the minimum recommended version** is a per-release choice too: raise it to a release that fixes something every user
should have (wrong results, lost work, security), and leave it for ordinary feature releases. Like the minimum, raise it
only after that release's installers are published.

**Raising the minimum** is a per-release decision, made with the release: raise it to the first build of the release
when the release needs every desktop on it (a change of a v2 contract the older desktops use, or a serialization pin),
and leave it otherwise, so desktops of the previous release keep working with the notice. **Raise it in a separate
vcell-fluxcd change, after that release's installers are published and verified downloadable** (lead architect,
2026-12-03). Never raise it in the same change as the server rollout: under decision B's order the rollout comes before
the installers are published, so a minimum raised with it refuses the old desktops while their replacement cannot be
downloaded yet, and for as long as the rollout stays unverified. The order is therefore: server rollout → verify →
publish installers → check the installer links on `webstart/<Site>` download → raise the minimum. Only `vcell-desktop`
clients are refused; pyvcell and other clients are not affected.

When a new build is tagged (`MAJOR.MINOR.PATCH.BUILD`), the release
manager performs the following steps. All steps happen in the `vcell`
repo unless otherwise noted.

1. **Update `CHANGELOG.md`.** Add a `## [<version>] - <date>` section.
   Move relevant items out of `[Unreleased]` if any are there. Write
   the `**Highlights.**` paragraph last, once the categorized bullets
   are known.

2. **Update the major-release doc.** If this build is on a new MAJOR
   or MINOR line, create `release-notes/major/<MAJOR.MINOR>.md` from
   the template. Otherwise, fold notable items into the existing file's
   `Improvements`, `Bug fixes`, or `API and integration changes`
   sections.

3. **Edit the GitHub release body.** GitHub auto-generates a "PR title
   by author" body when a release is created. Replace it with the
   matching `CHANGELOG.md` section (paste markdown verbatim). For
   historical releases before this convention, leave auto-generated
   bodies as-is.

4. **Before a prod release from the master line: check prod's cursor key.** Prod's `rest-secrets`
   (vcell-fluxcd `kustomize/overlays/prod/rest-secrets.yaml`) must contain a sealed
   `VCELL_API_CURSOR_KEY`, or **vcell-rest won't start**: since the round 8 fixes (#2384) the vcell-rest
   build refuses to start without it outside the `dev` and `test` profiles (`CursorKeyCheck`). Prod's rest
   deployment is `Recreate` with one replica, so a missing key is an outage, not a degraded rollout. The
   exporter image (the same module built with `-Dvcell.exporter=true`, reading the same `rest-secrets`) is
   exempt and starts without it. Releases from the `vc8.1-prod` line do not carry this check. The same
   holds for any other site on the `prod` profile (stage; the `remote-instances` overlays have no key yet).

5. **Commit and tag** in the usual way. The CHANGELOG.md and
   release-notes updates should land in the same commit that bumps the
   version, so the tag points to a self-describing tree.

6. **vcell.org transcription** — see below.

## Site notes: stage

_Updated 2026-12-16:_ stage now gets each release by CD-sites, as dev does. On 2026-12-16 it answered
`Test_Version_8.3.14_build_01` (`curl -s https://vcell-stage.cam.uchc.edu/api/v2/version`), and `webstart/Test`
offered 8.3.14.01; 8.3.15.01 follows with today's release. **The Dec 30 rehearsal does not exercise v2 exports**
unless stage's export endpoints and `exportdir-v2` mount are turned on first (lead architect, 2026-12-11: they stay
off for stage until the prod default is decided). _Update 2026-12-18 (D-26):_ the installers' exports gate
(`_client_datav2_exports_enabled`) is gone and every desktop exports over `/api/v2`. ~~so a stage desktop built after
D-26 cannot export until those are on.~~ _2026-12-18:_ stage's v2 export endpoints and `export-v2` mount are on
(vcell-fluxcd #99), so a stage desktop exports over `/api/v2` as dev's does.

_2026-12-19 (lead architect):_ stage stays on the new SLURM cluster (slurm26, vcell-fluxcd #97) even while its jobs
fail there for a cluster-side reason; it is not reverted. The Dec 30 rehearsal therefore does not check simulation
runs; run control is checked on dev, which submits as prod does.

The 2026-12-09 notes follow.

**As of 2026-12-09 stage runs 8.3.9.01 in prod's post-cutover shape, and Flux is resumed.** vcell-fluxcd #86
(`d228a83`) gave stage what draft #75 gives prod: the `rest-data` deployment, the `vcell-api-v2-data-ingress` and
`vcell-api-v0-ingress` Ingresses, 2 `rest` replicas with the readiness probe, the master-line `rest.env`, and the
per-family solver images in `submit.env`, with images at 8.3.9.01 (`Test_Version_8.3.9_build_01`). The
`vcell-stage` Flux kustomization was resumed after it merged and reconciles to Ready (check with
`flux get kustomization vcell-stage -n flux-system`), so `main` reaches stage again. Stage is the site for the
cutover rehearsal (~2026-12-30); it shares the database with dev and prod, and keeps its own host, server ID
(`TEST`), NodePorts and sealed secrets. Its Flux kustomization had been suspended, and its deployments scaled to 0
by hand, from 2026-09-27 until this repair.

Two things to know when releasing to stage:

- **`verify-deploy.sh <ver> test` fails check 1 when the tag reached stage by a PR** (as 8.3.9.01 did, in #86)
  rather than by CD-sites. Check 1 looks for CD-sites' "Changed image tag of ... to <ver>" commit in vcell-fluxcd;
  a PR has none. Checks 2-6 (pods on the tag and Ready, the site answers and reports the version) are what matter
  then, and they pass. The same happens on prod if the cutover PR carries the image bump.
- **A tag that arrived by PR has no CD-sites run, so no installers to publish.** `webstart/Test` still offers
  8.3.5.01 on 2026-12-09. To publish stage's 8.3.9.01 desktop, run CD-sites for `test` with 8.3.9.01 (its server
  rollout should be a no-op: the same tag), then `tools/release/publish-installers.sh 8.3.9.01 test <that run's id>`
  (see "How the order is enforced" above).

## Before the first prod release from the master line

Prod does not serve `/api/v2` yet. The master-line release (the next prod release after R1, if any; plan
[`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5.1, decision A of 2026-12-03) is the first that
does. It carries every desktop v2 switch on master (Phases 2, 4, 5 and any built Phase 3 group), and needs these done
first, each with the lead architect's permission for prod (§5.1 rule 1):

1. **The `/api/v2/` ingress route** in prod's vcell-fluxcd overlay (dev and stage have it from vcell-fluxcd
   #71).
2. **A sealed `VCELL_API_CURSOR_KEY` for prod**, prod's own key: the key that seals the `/api/v2` paging
   cursors (#2357; dev's is vcell-fluxcd #72). **The key is now mandatory** for the vcell-rest build (not
   the exporter): it must be in prod's `rest-secrets` before *any* prod release from the master line, whether
   or not that release serves `/api/v2`. See step 4 of the release-cut procedure above. Sites on the `dev`
   profile (island) use the fixed development key.
   _Recorded 2026-12-09:_ prod's key is sealed in vcell-fluxcd #75 (prod's own fresh key, strict scope for
   `prod/rest-secrets`), which merges at the cutover.
3. **`VCELL_API_DATA_ANONYMOUS=true` in the cutover change itself** (D-20 decided 2026-12-03, D20-13 in
   [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md)): the same vcell-fluxcd change as the rollout
   (#75, updated) sets it, with the anonymous limiter in `enforce` (the code default of `VCELL_API_ANONYMOUS_LIMITS`), so
   desktops that are not signed in can view public spatial results from day one (non-spatial ones: parity is not met unless the non-spatial desktop switch (NS-6) meets its dev budget before the RC cut (~Dec 29); otherwise a patch follows; see item 13). It said before: "`false` until
   D-20's rate limits exist" (DM-22). Turning it off again alone is always safe (D-20 design §6.2).
4. **The event-volume measurement:** the event log's rows per minute
   ([`api-v2-run-control-design.md`](api-v2-run-control-design.md) §5.4), recorded in run-control §3. It sets the
   per-job progress interval (30 s today), left open by the lead architect until then (contract defaults CD-78).
5. **The check of sched's 2 s event-insert timeout on the real Oracle path:** whether the route from sched to
   prod's database carries out-of-band breaks
   ([`sched-event-log-proposal.md`](sched-event-log-proposal.md) §3.7). Dev's reading (2026-12-06) is in §3.7,
   "Read from dev's sched on the real Oracle path" (lines 411–442): no timeouts or lost inserts on dev's route, with
   the caveat that prod's nodes reach the database from a different network zone.
6. **`VCELL_SWAGGER_UI_AUDIENCE` in prod's `rest.env`**, with the release that carries #2368 (Swagger UI
   sign-in). It was deliberately left out of vcell-fluxcd #73.
7. **The Auth0 callback URLs for Swagger UI**, per [`swagger-ui-sign-in.md`](swagger-ui-sign-in.md)
   (issue #2369). _Done: #2369 closed 2026-12-04._
8. **`QUARKUS_OIDC_APPLICATION_TYPE=service` in prod's `rest.env`** (prod runs `hybrid`), so an anonymous request to
   an authenticated `/api/v2` endpoint gets `401`, not a `302` redirect. Dev switched in vcell-fluxcd #74
   (2026-12-02); see [`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md) AA-9. _Approved for
   prod 2026-12-10 (lead architect, contract defaults CD-119): the setting is in vcell-fluxcd #75 (422b870, approval noted in 9f171a0), so it
   goes live when #75 merges at the cutover. After Flux applies it, check that a signed-out
   `curl -si https://vcell.cam.uchc.edu/api/v2/users/me` answers `401` with a problem body, not a `302`._
9. **vcell-rest availability on prod:** at least 2 replicas and the `RollingUpdate` strategy for rest (prod runs one
   replica with `Recreate`), with the cursor-key check of step 4 above. The desktop has no fallback (plan D-25), so a
   vcell-rest outage is a desktop outage (plan §9; decision D, 2026-12-03). The readiness probe uses
   **`/q/health/group/database`**: the database check alone, answering within 2 s. Not `/q/health/ready`, which also
   checks primary storage, so an NFS stall would take every rest pod, and the core API, out of service (DM-23 in
   [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) §3.4); not `/q/health/live`, which does
   not notice a dead database. Needs a vcell-rest image with the `database` group; an older image answers `404`
   there and would never be ready.
10. **The version endpoint and forced update** (plan D-16, decision C, 2026-12-03): `GET /api/v2/version`, the
    desktop's forced-update check and its refusal of an older server, and the server's `426 client-too-old` filter
    are built (#2402). What remains is prod's settings: `VCELL_CLIENT_MINIMUM_VERSION` in prod's `rest.env` (the
    Jan 5 release's own version; lead architect, 2026-12-16), per "The minimum client version" above: left unset in the change
    that rolls the server out, and set in a separate change once the release's installers are published
    and verified downloadable.
11. **Built: anonymous-access steps 3–6** ([`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md)
    §7; decision E, 2026-12-03), so no released master-line desktop uses the guest token or RPC.
12. **The 8.1 cutover** below ("Moving prod to the master line").
13. **Built: field values steps 7–10 and D-20** (lead architect, 2026-12-03). The desktop's data viewers read over
    `/api/v2` (field values step 9, with dataset-metadata step 7; field data in step 10), and the D-20 limits exist, so
    prod can set `VCELL_API_DATA_ANONYMOUS=true` and desktops that are not signed in can view public spatial results.
    _Decided 2026-12-09 (lead architect):_ that includes Chombo results in the desktop's 2D viewer. The Chombo mesh
    (D5, M1 `chombo-file`) goes over `/api/v2` whatever the 3D viewer data gate (`vcell.desktop.dataV2.viewerData`)
    says; only `vcell.desktop.dataV2=false` sends it to RPC. 8.1 guests had D5, so this holds with the gate off in
    prod's installers. The 3D viewer's own reads (VTU, FEniCSx bundles) still follow the gate.
    _Decided 2026-12-06 (lead architect): signed-out parity with 8.1 guests is **not met** for non-spatial results._
    _Updated 2026-12-09 (non-spatial design NS-6):_ parity is not met unless the non-spatial desktop switch (NS-6) meets its dev budget before the RC cut (~Dec 29); otherwise a patch follows.
    Signed-out desktops view public spatial results (v2) but are asked to sign in to view non-spatial (ODE, stochastic,
    NFSim, SpringSaLaD) results, which have no REST endpoint yet. That stays until the non-spatial results group ships
    on v2 in a follow-on release (AA-4 in [`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md)).
    _Update 2026-12-09:_ **the desktop switch exists** (NS-6, #2521): `-Dvcell.desktop.dataV2.nonSpatial=true` sends
    the non-spatial reads (D6, D7, D8, D25) over `/api/v2`, so a signed-out desktop opens and plots public non-spatial
    results (checked on dev in the real app). **Default off** in code; per site an installer gate,
    `_client_datav2_nonspatial_enabled` in `docker/swarm/serverconfig-uch.sh` (#2522, built on #2509's pattern):
    **on for dev (`alpha`) and stage (`test`), off for prod (`rel`)** until the lead architect decides Dec 22–26,
    before the RC (NS-6; D-25 point 8; it said "at the Dec 29 release candidate" until 2026-12-16). Before turning prod on: the signed-in D7/D8 measurement on a private SpringSaLaD run and
    the re-measurement of the large ODE re-reads after NS-7 (design §7.3); then flip the `REL` line and, if parity is
    claimed, drop the VCell 9 known issue.
    _Update 2026-12-18 (D-26):_ the desktop's `/api/v2` switches (`vcell.desktop.dataV2` and its groups, events,
    identity, error reports, dictionary) and their installer gates are removed; the desktop speaks only `/api/v1` and
    `/api/v2`, so non-spatial and 3D viewer reads go over v2 on every site, prod included.
    D-20 is decided in [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md) (2026-12-03). Two of its decisions belong
    to this release:
    - **The dev trial is done; its gate is closed** (D20-12, closed by the lead architect 2026-12-05; the master-line release no longer waits on the trial; results in the D-20 design §4.1.3). Per-address anonymous concurrency is now 64 (was 16). The trial, as run: with field values step 9 deployed on
      dev, scripted anonymous traffic (`tools/d20-trial/`: a 30-desktop classroom from one address must not be refused,
      a crawl must be) runs in `observe` and then in `enforce`, and prod's real anonymous traffic is checked in Loki; the
      numbers are recorded in the D-20 design (§4). The gate is those results, not elapsed time (it was "a few days").
      Prod starts in `enforce`.
    - **Stage B is part of the release's configuration** (D20-16): `/api/v2/data/` is routed by ingress path to a
      separate `rest-data` deployment (`VCELL_API_AREAS=data`), on its own Ingress with D-20's per-address limits; the
      `rest` deployment serves the core area only (`VCELL_API_AREAS=core`), so load on the data endpoints cannot take
      down the main ones. The dev vcell-fluxcd PR and the update of #75 are in progress.
    - _Decided 2026-12-06 (lead architect), G1:_ the nginx per-address guard on the `/api/v2/data/` ingress (D20-10) **is
      added**, with revised numbers, dev first. `limit-connections` must be at least 64 (the 30-desktop classroom held
      about 60 requests in flight). _Accepted 2026-12-09 (lead architect), from the dev trial (D-20 design §4.1.4):_
      40 rps, burst ×5 (200), 96 connections. A class's `429`s from the app's token bucket on dev's single `rest-data`
      pod are acceptable for this release ("leave it, watch"; prod runs 2 replicas).
    - _Decided 2026-12-11 (lead architect, CD-116):_ the anonymous share of in-flight bytes **stays 96 MiB** of 256 MiB
      (D20-6), and the gap against 8.1 guests is **accepted**: **functions with field arguments on public 3D results
      above roughly 3.5–5M elements need sign-in.** Every stored variable, and every function without field arguments,
      of the 98 public spatial results measured on dev reads signed out (a stored field of 10.06M elements reserves
      99.8 MB); only such functions on the two largest need sign-in (D-20 design §3.3, measured 2026-12-10).
14. _Obsolete since 2026-12-19: the RPC wire-compatibility gate was removed with RPC (plan §5.1.2 item 3)._
    **Move the RPC wire-compatibility baseline to the release tag**, once the release is tagged
    (`rpc-wire-compatibility.md`, "Moving the baseline at a release"): set
    `vcell-server/src/test/resources/rpc-wire/baseline-ref` to the tag, rewrite the golden samples from a checkout of
    the tag with `-Drpc.wire.rebaseline=true`, and commit both to master. Until then the reverse check compares against
    master, not against the desktops prod users will run. No prod access needed.
15. _Overtaken 2026-12-19: the sweep went with the data service (plan §5.1.2 item 3), unused on every site, and
    nothing writes RPC exports any more. The files already there stay until someone decides how to clear them._
    **Decide and announce export retention; enable a dry run on one site first.** Files in the legacy export directory
    (`VCELL_EXPORT_BASEDIR_INTERNAL`, `/exportdir`: what RPC exports write, `<id>.zip`, `<id>.hdf5`, ...) have never
    been removed. The data service (`SimDataServer`, the `data` deployment) has a daily retention sweep for them, **off
    by default** (`LegacyExportRetention` in vcell-server):
    - `VCELL_EXPORT_LEGACY_RETENTION_ENABLED`: only `true` turns it on (default off);
    - `VCELL_EXPORT_LEGACY_RETENTION_DAYS`: age by file modification time, whole days, at least 1 (default 30);
    - `VCELL_EXPORT_LEGACY_RETENTION_DRYRUN`: only `false` lets it delete (default: dry run, which logs counts and
      bytes and touches nothing).

    It removes only regular files directly in that directory named `<id>.<ext>` or `<id>_<n>.<ext>` (digits; `ext`
    one of zip, hdf5, mov, gif, jpeg); never directories, symbolic links, N5 containers or any other name. It runs
    once a day at 03:00 (the pod's time zone) and logs each run's totals ("legacy export retention run").
    **Dev, stage and prod mount the same export directory** (`nfs-primary-pvc`, PV `cfs09-vcell-<site>-pv` =
    `cfs09.cam.uchc.edu:/vcell`, subPath `export`, in every site's overlay), so **at most one site may enable it**; it
    then cleans for all three. Steps, each the lead architect's decision: announce the retention period to users; enable
    the dry run on one site (dev) and read its log line; only then set `DRYRUN=false` on that same site. Never run it
    against the real directory by hand.
16. **The RPC-free check** (plan [`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5.1.2, D-26),
    owned by the coordinator (the main session). _Rewritten 2026-12-19 (round 13): the desktop switches it used to
    turn on and off are gone (D-26, 2026-12-18), and so is the plan's §5.1.1 fallback rule 6 it mirrored._ On dev, the
    RC build is driven by `tools/desktop-soak` ([README](../tools/desktop-soak/README.md)), signed in and signed out.
    The ingress log and vcell-rest's request log lines (`RequestLogLine`, on `rest` and `rest-v0`) must then
    show no `/api/v0` request from the RC's desktop version (its user agent and `VCell-Client-Version` header), apart
    from the public reads `rest-v0` serves (vcell-api is gone, D-27). **Negative control:** with `VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE`
    set, an 8.1 desktop's login produces vcell-rest's "refused legacy desktop login" log line
    (`LegacyClientRefusal.logRefusal`).

**Decided for the first master-line release (lead architect, 2026-12-03):**

- **Window:** early to mid January; the date is fixed once item 13 is in sight, and the 8.1 notice (email, broadcast,
  alert page) starts three weeks before it. _Decided 2026-12-06 (lead architect):_ **the date is Tuesday 2027-01-05,
  early morning (about 7:00 ET)**, and the notice plan is replaced (see "Notice plan" below; no 3-week lead).
- _Decided 2026-12-28 (lead architect):_ **the release is VCell 9, numbered 9.0.0.01**, with the narrative
  `release-notes/major/9.0.md`, which absorbs 8.2 and 8.3. This replaces the decision of 2026-12-06 (a PATCH cut named
  "VCell 8.3"). It is a MAJOR because of what is new together: the FEniCSx solver with moving boundaries in 3D, the
  browser field viewer, and a desktop that uses only the documented API.
- **Version names don't hold up this release** (lead architect, 2026-12-28): #2717 and #2718 ship when they are ready, in
  9.0.0.01 or later. #2717 treats an unnamed version saved by any server from 8.4 on as a Backup, so if 9.0.0.01 ships
  without it, **before it merges that first version (`VersionKind`, and the texts of #2716) must move to the release that
  includes it.** Otherwise everything saved in VCell 9 until then would show as Backup instead of Official.
- **Items 4–5 need no prod access:** dev and prod share one Oracle database, and dev's sched already writes the event
  log to it. Item 4 is one read-only count of prod's job status changes per minute in `vc_simulationjob` (prod's
  server ID), run as `vcell_dev`; item 5 is read from dev sched's slow or lost event-insert log lines, with the caveat
  that prod's nodes reach the database from a different network zone.
- **The refusal window is accepted:** the 8.1 refusal goes on with the rollout and the installers are published after
  it is verified, so 8.1 users are refused for those minutes; the cutover is done at a quiet time, and the alert page
  says when the new version will be available.
- **`VCELL_CLIENT_MINIMUM_VERSION` is set to the Jan 5 release's own version** (lead architect, 2026-12-16; this
  replaces "stays unset"). The 8.1 desktops are handled by the refusal switch; the minimum makes sure that no
  master-line desktop older than the Jan 5 one ever connects to prod (dev and stage installers, test builds), so prod
  starts from one known desktop. It is set in step 4 of the cutover, never in the rollout change.
- **Stage B (lead architect, 2026-12-03):** `/api/v2/data/` goes to a separate `rest-data` deployment so data load cannot take down the main API (D20-16; dev in vcell-fluxcd #76, prod in #75). Before the cutover, confirm prod's Oracle session limit has room: vcell-rest's ceiling rises from 60 to 80 connections (2×20 `rest`, 2×10 `rest-data`, 20 `export`). _Decided 2026-12-06 (lead architect):_ the "80" is
  wrong: vcell-rest now holds one extra readiness session per pod (#2443), so prod's vcell-rest pods need **84–85**. Dev shares the database
  (about 53 more), and stage adds its own pools. The session check (Jim, DBA) is still open.
- **vcell-fluxcd #75's content is approved**; it merges only at the cutover, with the image bump. It also carries
  vcell-fluxcd #52 (`/api/v0/` on its own Ingress, with the crawler refusal), folded in on 2026-12-03.
- **Prod's solvers after the cutover mirror dev's per-family set** (2026-12-09). Prod's FEniCSx pin is
  `vcell-fenics_singularity:0.4.1` on #75's branch (_updated 2026-12-16;_ it was 0.3.0, `2a7fe05`, 2026-12-11), as on
  dev and stage (vcell-fluxcd #91, merged 2026-12-16), with vcell #2602 (vcell-fenics 0.4.1, in 8.3.15.01).
- **Prod installers ship with the browser 3D field viewer and FEniCSx turned on** (team decision 2026-12-07,
  relayed by the lead architect; supersedes the 2026-12-05 decision to ship them off): both go live on prod at the
  Jan 5, 2027 cutover, not behind feature flags. The gates stay as a kill switch. They are baked into each installer's
  vmoptions (`-Dvcell.fieldViewer.enabled`, `-Dvcell.fenics.enabled`) when it is built, from
  `VCELL_FIELDVIEWER_ENABLED` / `VCELL_FENICS_ENABLED` in the site config, which `docker/swarm/serverconfig-uch.sh`
  writes: `true` for every site, set explicitly in its `REL` case. So turning either off for prod is not a server
  setting: set the `REL` line in `serverconfig-uch.sh` to `false` (merge it, cut a release), then run CD-sites for
  `rel` with that release to build the installers and publish them to `webstart/Rel` (the usual two runs: build, then
  `publish_installers_only`). Only installers built after the change carry it; that an in-place update rewrites an
  existing install's `vmoptions` file is install4j's behaviour and has not been checked here. A user can turn one off
  for themselves by editing their installed `vmoptions` file. Because both are on, the cutover's stage rehearsal and
  prod verification include a FEniCSx run and opening its results, and a finite-volume run, in the 3D field viewer.
  See [`docker/build/installers/README.md`](../docker/build/installers/README.md).
- **The 3D viewer's data over `/api/v2` (`-Dvcell.desktop.dataV2.viewerData`) is on in dev and stage installers and
  OFF in prod's** (lead architect, 2026-12-09). It has its own per-site gate, `_client_datav2_viewerdata_enabled` in
  `docker/swarm/serverconfig-uch.sh` (`true` above the `case`, `false` in `REL`; site config key
  `VCELL_DATAV2_VIEWERDATA_ENABLED`), carried into the installers like the two above, and changed for prod the same
  way. **Decision Dec 22–26, before the RC** (D-25 point 8; it said "at the Dec 29 release candidate" until 2026-12-16): turn it on for prod only if the dev soak is clean (no v2 errors
  on the desktop's 3D viewer reads, the FEniCSx soak's v2 times within RPC's, and signed-out 3D viewing of public
  Chombo and moving-boundary results working); the lead architect gets a report first. Turning it on is one line,
  `_client_datav2_viewerdata_enabled=true` in the `REL` case, merged before the candidate is cut. With it on, the
  VCell 9 release notes' known issue about signed-out 3D viewing should be reworded to say it is fixed.
  _Update 2026-12-18 (D-26):_ this gate and the other `/api/v2` desktop gates are removed; the 3D viewer's data goes
  over `/api/v2` in every installer. Only the field viewer and FEniCSx gates remain.

## Moving prod to the master line: retiring 8.1 desktops

When prod moves from the 8.1 line to the master line, installed 8.1 desktops must update at once (decision C,
2026-12-02, recorded in plan D-16 of [`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md)). An 8.1 login against a master-line
server must end in one short message, not a wall of exception text. The mechanism is a site setting of vcell-rest,
which answers `POST /api/v0/rpc` since RPC was removed (plan §5.1.2 item 3; it was vcell-api's until then):

- **`VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE`** (property `vcell.legacy.client.refusal.message`). When set and not
  blank, vcell-rest answers the v0 RPC `getPreferences` with that message, which every 8.1 login calls right after
  connecting, byte for byte as vcell-api did (500, a serialized exception). Every other call to `/api/v0/rpc`, and
  every call while the setting is unset, gets `404` (there is no RPC behind it). Current master-line desktops do not call this one; master-line builds before 8.3.5.02 still do and are refused like 8.1 (dev and stage installs only), while builds from 8.3.5.02 send `VCell-Client-Version` and are exempt. A desktop that sends
  `VCell-Client-Version` 8.3 or later is never refused. Unset or blank means off. The text is cut to 500 characters
  and control characters other than line breaks are dropped. Code: `org.vcell.restq.legacy.LegacyClientRefusal` and
  `LegacyRpcRefusalResource`. The call is not authenticated (the 8.1 legacy token is not checked) and its body is
  never read.
- **Where:** vcell-fluxcd `kustomize/config/<site>/rest.env` (the `rest-config` ConfigMap of the `rest` deployment),
  one line, no quotes. The site's Ingress must send `/api/v0/rpc` to `rest`, ahead of the `/api/v0/` route (to
  `rest-v0` since D-27; to `api` on prod's 8.1 line):

  ```
  VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE=This version of VCell is no longer supported. Please download the current version from https://vcell.org.
  ```

- **What an 8.1 user sees:** first the existing version-mismatch warning (from `/api/v0/swversion`, which stays for
  them; master-line desktops read `GET /api/v2/version` instead),
  then an error dialog reading "Server connection failed:" followed by the message, with no stack trace. The
  desktop stays disconnected. The link in that dialog can't be clicked, so keep the URL short enough to type.
- **Each refusal** writes one INFO line from `org.vcell.restq.legacy.LegacyClientRefusal` in the rest pod's log
  ("refused legacy desktop login", the `username` header the desktop sent, marked "not checked", its client
  version, and a running count). There is no separate telemetry line any more (vcell-api's had
  `error.type=LegacyClientRefused`).

**Notice plan** (adopted by the lead architect, 2026-12-03, **replaced 2026-12-06**: VCell users routinely update when
the server changes, so this is treated as a minor release. One short announcement email, and no reminder email and no
3-week lead; the alert page, broadcast, updater offer and refusal switch are as in the table. Adopted after the dev rehearsal of 2026-12-02/03 with an 8.1.9.03
desktop against the master line; evidence kept in the rehearsal worktree `.claude/worktrees/rehearsal-81`, which is
kept for further rehearsals with 8.1 or older desktops):

| When | Channel | Reaches | How it shows on 8.1 |
|---|---|---|---|
| 1–2 weeks before (decided 2026-12-06): one email, no reminder, sent by the lead architect | Email | users active in the last 6 months (logged in or ran simulations) | — |
| Notice period | Broadcast (`tools/release/send-broadcast.sh --to legacy <ns> "<text>"`, `clear` to remove; prod only before the cutover: the script refuses it on dev and stage, where no desktop reads it) | signed-in desktops | a modal info dialog, at once and at every fresh login while set (not on Reconnect); no title on macOS; the URL cannot be clicked. Guests miss it (their `/events` polling fails against master) |
| Notice period | Announcement (`tools/release/send-broadcast.sh <ns> "<text>"`, `--to v2` being the default, i.e. `PUT /api/v2/admin/announcement` as an admin, `clear` to remove; EV-3. The admin token and usage: `tools/release/README.md`, "Notices to desktops") | master-line desktops (8.3.x and VCell 9), signed in or not. **The only notice a master-line desktop sees** (from D-26 it reads no v0 broadcasts) | not shown (8.1 reads v0 only); send both when both lines must hear it: `send-broadcast.sh --to both <ns> "<text>"` (prod adds `--confirm-prod`) |
| Notice period | Alert page `https://vcell.org/webstart/VCell_alert/VCell_Alert.html` | every desktop on every site, guests included | its `<title>` blinks as a red "Administrator Notification" line on the bottom row for about 45 s; clicking it opens the page, which carries the full explanation and the download links. A 404 hides it, so publishing the page reaches prod too: it is an announcement step |
| Cutover | Updater offer: the new installers published to `webstart/Rel` | everyone who starts the desktop | the standard "New version available" wizard at startup, before login; the user can decline |
| Cutover | `VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE` | every 8.1 login, guests included | the version-mismatch warning, then "Server connection failed:" and the message |

**The refusal must be switched on in the same step as the cutover, never after it.** An 8.1 desktop that gets past
login against a master-line server cannot open a model that has simulations: `SimulationStatus` was pinned (`0705624b52`)
to the master line's serialization ID, not 8.1's (`6709479586984159029`), and about 35 other serialized classes
changed without a pin. The pin is left as it is (lead architect, 2026-12-03): changing it would break the master-line
desktops built since, and the refusal keeps 8.1 from reaching those calls.

Steps, each for prod with the lead architect's permission (plan §5.1 rule 1):

1. **Advance notice.** The one announcement email (1–2 weeks before; VCell 9 on Jan 5, the update is required this
   time, from now on many server updates will not require a desktop update, the guest account is gone), the broadcast, and the alert
   page, as in the table above. Clear the broadcast and take the alert page down after the cutover. Prod runs 8.1
   until the cutover, so it has no v2 announcement yet: the prod notice goes the legacy way
   (`send-broadcast.sh --to legacy --confirm-prod prod "<text>"`); notices after the cutover use `--to v2`, the
   default (the master line has no `/api/v0/events`, so the legacy path reaches nobody). Dev and stage, which
   already run the master line, take `--to v2` only.
2. **At the cutover**, with the master-line release: set `VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE` in prod's
   `rest.env` in the same change, with the recommended text above, and route `/api/v0/rpc` to `rest` in prod's
   Ingress (vcell-rest answers it since RPC was removed; vcell-api no longer has the route). Leave `VCELL_CLIENT_MINIMUM_VERSION` out of this
   change. Merging vcell-fluxcd #75 has two traps, the `/api/v0/` Ingress and the merge order: follow
   "Merging vcell-fluxcd #75 at the cutover" below.
3. **Publish the master-line installers** to `webstart/Rel` after the rollout is verified (decision B; "How the order
   is enforced" above), and check that the installer links download.
4. **Then set `VCELL_CLIENT_MINIMUM_VERSION`** in prod's `rest.env` to the Jan 5 release's exact version
   (`Rel_Version_X.Y.Z_build_BB`), in its own vcell-fluxcd change, once the installer links download (see "Raising the
   minimum" above). Check `GET /api/v2/version` on prod afterwards: `minimumClientVersion` shows it.
5. **Afterwards**, count the refusals in the logs to see how many 8.1 installs are still trying to log in: the
   "refused legacy desktop login" lines in the **rest** pods' logs (the `loki-query` skill), no longer api's. Each line
   carries a running count per pod, and the user name the desktop sent (not checked).

### Merging vcell-fluxcd #75 at the cutover

Both traps were found in the stage repair of 2026-12-09 (vcell-fluxcd #86), which gave stage the same shape. Do these
in this order, with the lead architect's permission for prod.

0. **#75 merges before or with the prod image bump** (D-26). #75 deletes prod's `data` Deployment and Service and
   sets `ACTIVEMQ_STATIC_QUEUES=simJob` (done on its branch, commit `981c87d`). If CD-sites' "Changed image tag of
   prod" commit lands on `main` first and Flux applies it before #75, prod's `data` pod (still in `base/`) runs the
   new image, which exits 64 for `data`, and `verify-deploy.sh` fails. sched, api and the desktops move together;
   prod's sched never moves alone (8.3.19.01 CHANGELOG). The same holds for `api` (D-27): the RC's image exits 64
   for `api`, so #75 also deletes prod's `api` Deployment and adds `rest-v0` (3 replicas, 4000Mi), which serves
   `/api/v0/` and `/swversion` and runs the `/health` canary.
1. **The merge order and `submit.env`.** If CD-sites' commit "Changed image tag of prod to <ver>" (vcell-fluxcd's
   `deploy.yaml`, dispatched by the `rel` CD-sites run) lands on vcell-fluxcd `main` before #75 merges,
   `kustomize/config/prod/submit.env` conflicts: that commit rewrites the `VCELL_HTC_VCELLOPT_APPTAINER_IMAGE` and
   `VCELL_HTC_VCELLBATCH_APPTAINER_IMAGE` lines, and #75 rewrote the block around them. (`kustomization.yaml` and
   `shared.env` merge cleanly; reproduced on 2026-12-09 against #75's head `a003049`.) Resolve it by **keeping #75's
   solver block** (the per-family images; no `VCELLSOLVERS` line, no fvsolver `0.9.7`) **and taking main's batch
   and opt tags** (the release). On #75's branch:

   ```bash
   git fetch origin && git checkout prod/master-line-config && git merge origin/main   # conflict in submit.env
   F=kustomize/config/prod/submit.env; T=<ver>                                          # the release, e.g. 8.3.10.01
   git checkout --ours $F                                                               # #75's side
   sed -i '' -E "s#^(VCELL_HTC_VCELL(OPT|BATCH)_APPTAINER_IMAGE=oras://ghcr.io/virtualcell/vcell-(opt|batch)_singularity:).*#\1$T#" $F
   grep -n 'APPTAINER_IMAGE' $F    # opt and batch on <ver>; fenics, fvsolver, ode, stochastic, nfsim, mbsolver, hy3s, chombo
   git add $F && git commit --no-edit && git push
   ```

   (`sed -i ''` is macOS; on Linux, `sed -i`.) If #75 merges first, the CD-sites commit applies on top of it without
   a conflict and rewrites the two tags itself.
2. **Take `/api/v0/` off the live `vcell-ingress` before Flux applies #75.** #75 moves `/api/v0/` from
   `vcell-ingress` to its own Ingress, `vcell-api-v0-ingress`. Flux dry-runs every object against the live cluster
   before applying any, and ingress-nginx's admission webhook refuses a second Ingress for a host and path another
   Ingress already has (`/api/v0/` in `prod/vcell-ingress`), so **Flux rejects the whole apply** and nothing of #75
   reaches prod. Remove the path from the live object first, with Flux suspended (otherwise Flux, still on the old
   `main`, puts it back at its next reconcile, every 30 minutes):

   ```bash
   K="kubectl --kubeconfig $HOME/.kube/kubeconfig_vxrails.yaml -n prod"
   flux suspend kustomization vcell-prod -n flux-system
   $K get ingress vcell-ingress -o jsonpath='{range .spec.rules[0].http.paths[*]}{.path}{"\n"}{end}' | cat -n
   # /api/v0/ was 4th on 2026-12-09, i.e. index 3 (the listing counts from 1, the patch from 0).
   # The "test" op makes the patch refuse if that index is not /api/v0/; fix the index and rerun.
   $K patch ingress vcell-ingress --type=json -p='[{"op":"test","path":"/spec/rules/0/http/paths/3/path","value":"/api/v0/"},{"op":"remove","path":"/spec/rules/0/http/paths/3"}]'
   ```

   Checked with `--dry-run=server` against prod on 2026-12-09 (index 3 passes; index 2 is refused). From here until
   Flux applies #75, `/api/v0/` requests fall through to `/` (the webapp), so do it at the cutover, just before step 3.
3. **Merge #75** (`gh pr merge 75 --merge`, not squash), then `flux resume kustomization vcell-prod -n flux-system`
   and `flux reconcile kustomization vcell-prod -n flux-system --with-source`. Confirm it is Ready and that
   `$K get ingress` lists `vcell-ingress`, `vcell-api-v0-ingress` and `vcell-api-v2-data-ingress`, with `/api/v0/`
   only in `vcell-api-v0-ingress`, whose backend is `rest-v0` (D-27). `$K get deploy` lists `rest-v0` with 3 ready
   replicas and no `api`. Smoke check: `curl -s https://vcell.cam.uchc.edu/api/v0/swversion` names the release, and
   `curl -s -o /dev/null -w '%{http_code}' 'https://vcell.cam.uchc.edu/api/v0/biomodel?maxRows=1'` is `200`.

If Flux already failed on the Ingress (step 2 skipped), nothing of #75 was applied: run step 2's patch, then
`flux reconcile kustomization vcell-prod -n flux-system --with-source` at once.

## vcell.org transcription

The vcell.org accordion is updated **only when prod is rolled** to a
new publicly-released version (a new `MAJOR.MINOR` line). Patch and build
increments within an already-deployed line do not produce new accordion
entries — they are visible only via `CHANGELOG.md` and GitHub releases.

When prod is rolled to a new publicly-released version, the release manager:

1. Confirms `release-notes/major/<MAJOR.MINOR>.md` is final and reflects
   the build that just went to prod.
2. Sets the `**Released:**` field at the top of the file to the prod-roll
   date.
3. Transcribes the file into a new accordion entry on
   `https://vcell.org/run-vcell-software`, preserving the section
   structure.
4. Verifies the rendered entry on the live site.

If the repo doc and the website ever disagree, the repo doc is correct
and the website is updated to match.

## Out of scope

The following are intentionally not part of this convention:

- **PR-time release-notes capture.** Contributors do not add entries
  to `CHANGELOG.md` in their PRs. All release-notes content is
  authored at release-cut time by the release manager from the PR
  list between tags.
- **Towncrier / changesets-style fragment files.** Not used.
- **Per-component versioning.** VCell ships as one monorepo with one
  version. Sub-packages with their own changelogs (e.g.
  `vcell-cli-utils/CHANGELOG.md`) are owned by their respective
  packages and not consolidated here.
- **Backfilling historical GitHub release bodies.** Releases predating
  this convention keep their auto-generated bodies. The convention
  applies forward from the first build cut after this document lands.
