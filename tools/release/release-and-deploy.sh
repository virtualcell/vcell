#!/bin/bash
#
# Tag a release, wait for its images, deploy a site's server, verify it, then publish the
# site's desktop installers.
#
#   tools/release/release-and-deploy.sh <version> <site> <notes-file> [--skip-regression]
#
#   version      four-part, e.g. 8.0.12.01
#   site         alpha | test | rel   (-> dev | stage | prod; see the deploy skill)
#   notes-file   markdown for the release body, normally the CHANGELOG section for <version>
#
# Assumes the release-cut docs are already on master (docs/RELEASING.md step 1), so the tag
# points at a tree that describes itself.
#
# Gates, in order. Each one exits non-zero rather than continuing on an unverified state:
#
#   1. regression on the exact commit being tagged. After an admin merge nothing runs it for
#      us, so it is dispatched and pinned by SHA.
#   2. CI-full's `tag-and-push`. That job needs ALL docker builds and is what creates the
#      friendly `version.build` image tags the deploy pulls. Deploying without it fails with
#      "manifest unknown", so a CI-full that is merely "completed" is not enough -- the job
#      itself must be success. NEVER cancel CI-full before it.
#   3. site_deploy itself (server_only=false): builds and notarizes the installers, then rolls
#      the server (vcell-fluxcd). It does NOT publish the installers.
#   4. verify-deploy.sh: the pods are on <version>, Ready, and the site itself reports
#      <version> (GET /api/v2/version, or /api/v0/swversion on an older server).
#   5. publish-installers.sh: a second site_deploy run (publish_installers_only=true) publishes
#      gate 3's installers to webstart/<Site>, after checking the site reports <version> again.
#
# Gates 4 and 5 are decision B of 2026-12-03 (docs/RELEASING.md, "Order and rollback"): a
# release's installers are published only after its server rollout is verified, because a new
# desktop refuses a server older than itself. If gate 4 fails, the installers stay unpublished
# (gate 3's run keeps them 7 days); fix the rollout, then run the publish-installers.sh line this
# script prints. Gate 4 reads the cluster, so it needs the VPN and the kubeconfig.
#
# Publishing a release also triggers cd.yml ("CD"), which builds only the biosimulators
# image. Its failure does NOT block the site deploy, and it builds --no-cache, so an apt 404
# there is transient mirror lag: rerun it, do not "fix" the Dockerfile.
#
# Deploy-workflow success is not the same as deployed. site_deploy POSTs to vcell-fluxcd,
# which commits "Changed image tag of <overlay> to <version>"; Flux then reconciles. That is
# why gate 4 exists.
#
set -u

REPO="${REPO:-virtualcell/vcell}"
VERSION="${1:-}"
SITE="${2:-}"
NOTES="${3:-}"
SKIP_REGRESSION="${4:-}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [ -z "$VERSION" ] || [ -z "$SITE" ] || [ -z "$NOTES" ]; then
	echo "usage: $0 <version> <site> <notes-file> [--skip-regression]" >&2
	exit 2
fi
[ -f "$NOTES" ] || { echo "notes file not found: $NOTES" >&2; exit 2; }

case "$VERSION" in
	*.*.*.*) : ;;
	*) echo "version must be four parts (MAJOR.MINOR.PATCH.BUILD), got: $VERSION" >&2; exit 2 ;;
esac
case "$SITE" in
	alpha|test|rel) : ;;
	*) echo "site must be alpha, test or rel; got: $SITE" >&2; exit 2 ;;
esac

# site_deploy takes the version split in two
VC_VERSION="${VERSION%.*}"
VC_BUILD="${VERSION##*.}"

MASTER_SHA=$(gh api "repos/$REPO/commits/master" -q .sha)
echo "releasing $VERSION from master ${MASTER_SHA:0:10} to site=$SITE"

# ---- gate 1: regression on the exact commit being tagged
if [ "$SKIP_REGRESSION" = "--skip-regression" ]; then
	echo "WARNING: skipping regression at caller's request"
else
	REPO="$REPO" "$HERE/watch-regression.sh" "$MASTER_SHA" --dispatch \
		|| { echo "regression not green -- NOT tagging" >&2; exit 1; }
fi

# ---- tag + release
if gh release view "$VERSION" --repo "$REPO" >/dev/null 2>&1; then
	echo "release $VERSION already exists -- not recreating it"
else
	# Tag the commit regression actually passed on, not whatever master is now. A merge
	# landing between gate 1 and here would otherwise be released untested.
	gh release create "$VERSION" --repo "$REPO" --target "$MASTER_SHA" \
		--title "$VERSION" --notes-file "$NOTES" \
		|| { echo "release create failed" >&2; exit 1; }
	echo "created release $VERSION"
fi

# ---- gate 2: CI-full, and specifically tag-and-push
sleep 30
RUN=""
for _ in $(seq 1 20); do
	RUN=$(gh run list --repo "$REPO" --workflow="Build and Publish VCell Docker Images" --limit 10 \
		--json databaseId,headBranch -q "[.[] | select(.headBranch==\"$VERSION\")][0].databaseId")
	[ -n "$RUN" ] && break
	sleep 15
done
[ -n "$RUN" ] || { echo "could not find the CI-full run for $VERSION" >&2; exit 1; }
echo "CI-full run=$RUN"

STATUS=""
for _ in $(seq 1 200); do
	STATUS=$(gh run view "$RUN" --repo "$REPO" --json status,conclusion \
		-q '"\(.status)/\(.conclusion // "-")"')
	case "$STATUS" in completed/*) break ;; esac
	sleep 45
done
echo "CI-full: $STATUS"

TAG_AND_PUSH=$(gh run view "$RUN" --repo "$REPO" --json jobs \
	-q '.jobs[] | select(.name|test("tag-and-push";"i")) | .conclusion')
echo "tag-and-push=${TAG_AND_PUSH:-ABSENT}"
if [ "$TAG_AND_PUSH" != "success" ]; then
	gh run view "$RUN" --repo "$REPO" --json jobs \
		-q '.jobs[] | select(.conclusion!="success" and .conclusion!="skipped" and .conclusion!=null) | "  FAILED: \(.name)"'
	echo "NOT deploying: without tag-and-push the $VERSION image tags may not exist." >&2
	echo "Recover with: gh run rerun $RUN --failed" >&2
	exit 1
fi

# ---- gate 3: build the installers and roll the server (installers are NOT published yet)
# Run ids only grow, so the run this dispatch creates is the first one above the newest now.
# Matching "the latest run" would follow someone else's dispatch, and gate 5 publishes the
# installers of exactly this run.
BEFORE=$(gh run list --repo "$REPO" --workflow=site_deploy.yml --limit 1 --json databaseId -q '.[0].databaseId // 0')
gh workflow run site_deploy.yml --repo "$REPO" --ref master \
	-f vcell_version="$VC_VERSION" -f vcell_build="$VC_BUILD" \
	-f vcell_site="$SITE" -f server_only=false \
	|| { echo "could not dispatch site_deploy" >&2; exit 1; }
DEPLOY=""
for _ in $(seq 1 20); do
	sleep 15
	DEPLOY=$(gh run list --repo "$REPO" --workflow=site_deploy.yml --event workflow_dispatch --limit 10 \
		--json databaseId -q "[.[] | select(.databaseId > $BEFORE)] | sort_by(.databaseId) | .[0].databaseId // empty")
	[ -n "$DEPLOY" ] && break
done
[ -n "$DEPLOY" ] || { echo "could not find the site_deploy run" >&2; exit 1; }
echo "site_deploy run=$DEPLOY"

STATUS=""
for _ in $(seq 1 200); do
	STATUS=$(gh run view "$DEPLOY" --repo "$REPO" --json status,conclusion \
		-q '"\(.status)/\(.conclusion // "-")"')
	case "$STATUS" in completed/*) break ;; esac
	sleep 45
done
echo "site_deploy: $STATUS"
gh run view "$DEPLOY" --repo "$REPO" --json jobs \
	-q '.jobs[] | select(.conclusion!="success" and .conclusion!="skipped" and .conclusion!=null) | "  FAILED: \(.name)"'

[ "$STATUS" = "completed/success" ] || { echo "site_deploy failed -- nothing published" >&2; exit 1; }
echo "installers built and server rollout dispatched; installers NOT published yet"

# ---- gate 4: the rollout really landed, and the site reports this version
if ! "$HERE/verify-deploy.sh" "$VERSION" "$SITE"; then
	echo "rollout NOT verified -- installers NOT published." >&2
	echo "Once verify-deploy.sh passes, publish them (within 7 days) with:" >&2
	echo "  tools/release/publish-installers.sh $VERSION $SITE $DEPLOY" >&2
	exit 1
fi

# ---- gate 5: publish the installers gate 3 built
if ! REPO="$REPO" "$HERE/publish-installers.sh" "$VERSION" "$SITE" "$DEPLOY"; then
	echo "retry with: tools/release/publish-installers.sh $VERSION $SITE $DEPLOY" >&2
	exit 1
fi
echo "released $VERSION to $SITE: server verified, installers published"
