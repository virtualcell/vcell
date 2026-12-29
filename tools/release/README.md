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
| `send-broadcast.sh [--to v2\|legacy\|both] <site> "<text>"\|clear\|show` | send one notice to every running desktop on a site, or clear it, over the legacy broadcast, the `/api/v2` announcement, or both (prod needs the lead architect's permission and `--confirm-prod`); see "Notices to desktops" below |

The ones that call GitHub take `REPO` from the environment (default `virtualcell/vcell`), and
`verify-deploy.sh` takes `LOKI_KUBECONFIG` (default `~/.kube/kubeconfig_vxrails.yaml`).

## Notices to desktops (`send-broadcast.sh`)

Two paths reach desktops. The legacy one needs an 8.1 vcell-api, so it reaches desktops only on prod before the Jan 5
cutover; the script refuses it for dev and stage (master line) and warns on prod. `--to v2` is the default.

| path | sent by | read by |
|---|---|---|
| legacy broadcast (JMS → 8.1 vcell-api → v0 `/api/v0/events`) | `--to legacy`: `kubectl exec` into the site's `activemqint` pod | 8.1 desktops on prod before the cutover; signed in only. Master-line vcell-api has no `/events` (RPC removed), so on dev and stage it reaches nobody and is refused |
| v2 announcement (`PUT`/`DELETE /api/v2/admin/announcement`) | `--to v2` (the default): an HTTPS request as a VCell administrator | master-line desktops (8.3.x and VCell 9), signed in or not; **the only notice a master-line desktop built since D-26 sees** (it no longer reads v0 `/events`; the Jan 5, 2027 desktop) |

```bash
export VCELL_API_TOKEN="$(cat ~/.vcell/admin-token-dev)"   # or pass --token-file ~/.vcell/admin-token-dev

# check first: prints the request (token redacted), sends nothing
tools/release/send-broadcast.sh --dry-run dev "VCell 9 arrives Jan 5; update when asked. vcell.org"

# dev and stage: the v2 announcement (the default)
tools/release/send-broadcast.sh dev "VCell 9 arrives Jan 5; update when asked. vcell.org"
tools/release/send-broadcast.sh dev show      # what the v2 announcement is now (no token needed)
tools/release/send-broadcast.sh dev clear     # remove it

# prod: only with the lead architect's permission. Before the Jan 5 cutover prod has no v2 endpoint (legacy only,
# which warns); after it, v2 only (the legacy path then reaches nobody)
tools/release/send-broadcast.sh --to legacy --confirm-prod prod "<text>"
tools/release/send-broadcast.sh --confirm-prod --token-file ~/.vcell/admin-token-prod prod "<text>"
```

- `<site>` is `dev`, `stage` or `prod`: the Kubernetes namespace for the legacy path and
  `https://vcell-dev.cam.uchc.edu`, `https://vcell-stage.cam.uchc.edu` or `https://vcell.cam.uchc.edu` for v2
  (`--base-url` overrides the URL, for a local server).
- The v2 message is at most 1,000 characters with no control characters but tab and line breaks; the script checks
  that before sending anything, so `--to both` never sends the legacy half of a notice v2 would refuse. A desktop
  that reads both paths shows the same text once (it de-duplicates by text within 2 minutes).
- `show` reads only v2; the legacy broadcast has no read path.
- **Prod has no v2 announcement until the master-line release** (the script reports the 404 as such): on prod the
  notice before the Jan 5 cutover goes `--to legacy` (with a warning). After the cutover use `--to v2` (the default):
  prod's vcell-api no longer has `/events`, so the legacy path reaches nobody. Dev and stage already run the master
  line: `--to v2` only; the script refuses `--to legacy` and `--to both` there.
- Exit codes: 0 sent, 1 the server refused or was unreachable (the Problem's type, title and detail are printed,
  with a hint for 401/403/404), 2 bad arguments, a message v2 would refuse, prod without `--confirm-prod`, or the legacy path on dev or stage.
- Tests: `python3 -m unittest tools/release/test_send_broadcast.py` (a stub server and a fake `kubectl`; run in CI's
  `build` job).

### Getting an admin token

The v2 endpoint takes an Auth0 **access token** whose audience is the site's URL, for a login linked to a VCell
account listed in the database's `admins` (a role in the token is not consulted). A client-credentials token does not
work: it is linked to no VCell account (`403 account-not-linked`). The way to get one today is the site's Swagger UI,
which signs in with the webapp's Auth0 client and asks for the site as audience (`docs/swagger-ui-sign-in.md`):

1. Open `https://vcell-dev.cam.uchc.edu/q/swagger-ui/` (or the stage/prod host) and press **Authorize**; sign in
   with the Auth0 login linked to your VCell administrator account.
2. Open `GET /api/v2/users/me`, **Try it out**, **Execute**. The response should say `"linked": true` and list
   `admin` in `roles`; if not, the endpoint will refuse you too.
3. The **Curl** box shows `-H 'Authorization: Bearer eyJ...'`. Copy the token (the part after `Bearer `) into a file
   only you can read, without echoing it into your shell history:
   `( umask 077; mkdir -p ~/.vcell; pbpaste > ~/.vcell/admin-token-dev )` (macOS, after copying), then `--token-file` it or
   `export VCELL_API_TOKEN="$(cat ~/.vcell/admin-token-dev)"`.
4. The token expires; when the script reports `401`, get a new one. A token is per site: dev's is refused by stage
   and prod. Delete the file when the notice period is over.

Prod's Swagger UI asks for the prod audience only once prod runs the master-line configuration
(`VCELL_SWAGGER_UI_AUDIENCE` in vcell-fluxcd `kustomize/config/prod/rest.env`, on the `prod/master-line-config`
branch); the v2 announcement reaches prod with that same release. The script never prints, logs or stores the token;
`--dry-run` shows it as `<redacted>`, and it is passed to the request through the environment, not the command line.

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
