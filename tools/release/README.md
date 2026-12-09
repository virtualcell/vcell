# Release tooling

Scripts the release/deploy procedure depends on. The procedure itself is
`.claude/skills/deploy/SKILL.md`; conventions are `docs/RELEASING.md`.

These live in the repo rather than in a scratch directory for a specific reason: during the
8.0.12.01 cut, the equivalent scripts were sitting in `/private/tmp` and one of them was
removed by the OS between two steps of the same release. The chain stopped at its regression
gate and refused to tag — the right outcome, but the tooling a release depends on should not
be able to disappear underneath it.

| script | does |
|---|---|
| `merge-when-green.sh <branch>` | merge a PR once every required check is present and green, then verify regression on the merge commit |
| `watch-regression.sh <sha> [--dispatch]` | wait for `regression.yml` to pass on exactly that commit |
| `release-and-deploy.sh <version> <site> <notes>` | regression → tag → CI-full (`tag-and-push` gate) → `site_deploy` (build installers + roll server) → `verify-deploy.sh` → `publish-installers.sh` |
| `verify-deploy.sh <version> <site>` | fluxcd commit, image tags, pod readiness, node placement, site HTTP, the site reports `<version>`; then says (informational) whether `webstart/<Site>/updates.xml` offers it yet, and if not the `publish-installers.sh` command |
| `check-site-version.sh <version> <site> [--wait S]` | the site's `GET /api/v2/version` `serverVersion` (or `/api/v0/swversion` on an older server) is exactly `<version>` |
| `publish-installers.sh <version> <site> <cd-run-id> [--dry-run]` | publish the installers that CD-sites run built to `webstart/<Site>` (a `publish_installers_only` run); only after `verify-deploy.sh` passed |
| `send-broadcast.sh <namespace> "<text>"\|clear` | send one broadcast message to every running desktop on a site, or clear it (prod needs the lead architect's permission) |

The ones that call GitHub take `REPO` from the environment (default `virtualcell/vcell`), and
`verify-deploy.sh` takes `LOKI_KUBECONFIG` (default `~/.kube/kubeconfig_vxrails.yaml`).

## Typical cut

```bash
# 1. land the release-cut docs first, so the tag points at a self-describing tree
tools/release/merge-when-green.sh release/8.0.12.01

# 2. regression -> tag -> images -> build installers + roll server -> verify -> publish installers
#    (needs the VPN and the kubeconfig for the verify step)
tools/release/release-and-deploy.sh 8.0.12.01 alpha /tmp/changelog-section.md

# only if step 2 stopped at verify: fix the rollout, re-verify, then publish the installers
# from the CD-sites run it printed (kept 7 days)
tools/release/verify-deploy.sh 8.0.12.01 alpha
tools/release/publish-installers.sh 8.0.12.01 alpha <cd-run-id>
```

## Installers go out after the server

A release's desktop installers are published to `webstart/<Site>` only after that site's server
rollout is verified (`docs/RELEASING.md`, "Order and rollback", decision B of 2026-12-03). A new
desktop refuses a server older than itself, so installers published first would lock their users
out until the server caught up. CD-sites therefore runs twice per release:

1. `server_only=false` builds and notarizes the installers, keeps them as the run's `installers`
   artifact (7 days), and rolls the server. It publishes nothing.
2. `publish_installers_only=true installers_run_id=<run 1>` publishes them. It refuses unless
   run 1 rolled the server for this same version and site, and unless the site reports this
   version within 15 minutes. `publish_dry_run=true` does all of that and copies nothing.

`server_only=true` still rolls the server alone.

Raising a site's minimum client version (`VCELL_CLIENT_MINIMUM_VERSION`) is not part of these
scripts and comes last: a separate vcell-fluxcd change, made only after the installers are
published and verified downloadable, never in the same change as the server rollout
(`docs/RELEASING.md`, "Raising the minimum").

## Why the gates are strict

Every rule below is a real failure, not a hypothetical:

- **A missing check is not a passing check.** A rerunning check disappears from
  `statusCheckRollup` rather than reporting "pending", so "nothing failing and nothing
  pending" is vacuously true for an empty rollup. PR #1845 was merged that way with
  `CI-Test-group-Quarkus` never having run. Each expected check must be *present* and
  `SUCCESS`.
- **A timeout is not a pass.** Every wait loop exits non-zero if it runs out.
- **`tag-and-push` is the deploy's real precondition.** It needs all docker builds and
  creates the friendly `version.build` image tags; without it the deploy fails "manifest
  unknown". Never cancel CI-full before it finishes.
- **Runs are matched by head SHA, never by position.** `regression.yml` uses
  `cancel-in-progress`, so a later merge cancels an earlier run and a `cancelled` conclusion
  means superseded rather than broken. Matching "the latest run" follows someone else's merge.
- **An admin merge bypasses the queue**, so regression does not run on its own — it has to be
  dispatched.
- **A green deploy workflow only means Flux was told.** Verify the end state.
- **Pods on the new image are not the site answering with it.** The desktop reads the version
  from `/api/v2/version` before it connects, so the publish gate asks the site, not the cluster.

## Not covered

Smoke-testing whatever the release actually changed. That needs a client and a human;
`verify-deploy.sh` only establishes that the right images are running and the site answers.
