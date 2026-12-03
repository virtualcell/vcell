#!/bin/bash
#
# Publish a release's desktop installers to webstart/<Site>, after its server rollout.
#
#   tools/release/publish-installers.sh <version> <site> <cd-run-id> [--dry-run]
#
#   version     four-part, e.g. 8.3.8.01
#   site        alpha | test | rel
#   cd-run-id   the CD-sites (site_deploy.yml) run that built the installers and rolled the server
#   --dry-run   the publish run does every check but copies nothing to webstart
#
# Run it only after tools/release/verify-deploy.sh <version> <site> has passed: a release's
# installers are published only once its server rollout is verified (docs/RELEASING.md, "Order
# and rollback", decision B of 2026-12-03), because a new desktop refuses an older server.
# release-and-deploy.sh calls it for you; run it by hand when verify-deploy.sh failed at first
# and passes now.
#
# It dispatches CD-sites with publish_installers_only=true. That run checks <cd-run-id> rolled
# this version out to this site, waits for the site to report the version itself, and only then
# copies the installers. <cd-run-id>'s installers artifact is kept 7 days; after that, rebuild
# with a new CD-sites run.
#
# Do not publish a site's installers while a newer release is rolling out there: the publish run
# would see the newer server and refuse, which is the point.
#
set -u

REPO="${REPO:-virtualcell/vcell}"
VERSION="${1:-}"
SITE="${2:-}"
CD_RUN="${3:-}"
DRY_RUN=false
[ "${4:-}" = "--dry-run" ] && DRY_RUN=true

if [ -z "$VERSION" ] || [ -z "$SITE" ] || ! [[ "$CD_RUN" =~ ^[0-9]+$ ]]; then
	echo "usage: $0 <version> <site> <cd-run-id> [--dry-run]" >&2
	exit 2
fi
case "$VERSION" in
	*.*.*.*) : ;;
	*) echo "version must be four parts (MAJOR.MINOR.PATCH.BUILD), got: $VERSION" >&2; exit 2 ;;
esac
case "$SITE" in
	alpha|test|rel) : ;;
	*) echo "site must be alpha, test or rel; got: $SITE" >&2; exit 2 ;;
esac

VC_VERSION="${VERSION%.*}"
VC_BUILD="${VERSION##*.}"

# Run ids only grow, so the run this dispatch creates is the first one above the newest now.
# (Matching "the latest run" would follow someone else's dispatch.)
BEFORE=$(gh run list --repo "$REPO" --workflow=site_deploy.yml --limit 1 --json databaseId -q '.[0].databaseId // 0')
gh workflow run site_deploy.yml --repo "$REPO" --ref master \
	-f vcell_version="$VC_VERSION" -f vcell_build="$VC_BUILD" -f vcell_site="$SITE" \
	-f server_only=false -f publish_installers_only=true -f installers_run_id="$CD_RUN" \
	-f publish_dry_run="$DRY_RUN" \
	|| { echo "could not dispatch the publish run" >&2; exit 1; }

RUN=""
for _ in $(seq 1 20); do
	sleep 15
	RUN=$(gh run list --repo "$REPO" --workflow=site_deploy.yml --event workflow_dispatch --limit 10 \
		--json databaseId -q "[.[] | select(.databaseId > $BEFORE)] | sort_by(.databaseId) | .[0].databaseId // empty")
	[ -n "$RUN" ] && break
done
[ -n "$RUN" ] || { echo "could not find the publish run" >&2; exit 1; }
echo "publish run=$RUN (installers from run $CD_RUN, dry run: $DRY_RUN)"

STATUS=""
for _ in $(seq 1 80); do
	STATUS=$(gh run view "$RUN" --repo "$REPO" --json status,conclusion \
		-q '"\(.status)/\(.conclusion // "-")"')
	case "$STATUS" in completed/*) break ;; esac
	sleep 30
done
echo "publish run: $STATUS"
gh run view "$RUN" --repo "$REPO" --json jobs \
	-q '.jobs[] | select(.conclusion!="success" and .conclusion!="skipped" and .conclusion!=null) | "  FAILED: \(.name)"'

case "$STATUS" in
	completed/success)
		if [ "$DRY_RUN" = "true" ]; then
			echo "dry run passed: run $CD_RUN's installers WOULD be published to $SITE (nothing copied)"
		else
			echo "published $VERSION installers to $SITE"
		fi
		;;
	*) echo "installers NOT published" >&2; exit 1 ;;
esac
