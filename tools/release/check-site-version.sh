#!/bin/bash
#
# Check that a site's server reports a given release.
#
#   tools/release/check-site-version.sh <version> <site> [--wait SECONDS]
#
#   version   four-part, e.g. 8.3.7.07
#   site      alpha | test | rel   (-> vcell-dev | vcell-stage | vcell)
#   --wait    keep asking every 20 s for up to SECONDS before giving up (default: ask once)
#
# Asks GET /api/v2/version for its serverVersion. A server older than that endpoint answers 404
# (or, behind an ingress without the /api/v2 route, the webapp's HTML), so when the answer is
# not JSON with a serverVersion it falls back to GET /api/v0/swversion. Both report the
# site's configured version string, e.g. Alpha_Version_8.3.7_build_07, and it must name
# exactly <version> (MAJOR.MINOR.PATCH and BUILD; the site prefix is not compared).
#
# Exits 0 only on a match. Anything else -- a different version, an unreachable site, an
# answer it cannot read, or the wait running out -- exits 1. It is the gate before desktop
# installers are published (docs/RELEASING.md, "Order and rollback"): a desktop refuses a
# server older than itself, so its installers must not go out first. Used by
# verify-deploy.sh and by CD-sites' publish job.
#
set -u

VERSION="${1:-}"
SITE="${2:-}"
WAIT=0
if [ "${3:-}" = "--wait" ]; then WAIT="${4:-}"; fi

if [ -z "$VERSION" ] || [ -z "$SITE" ] || ! [[ "$WAIT" =~ ^[0-9]+$ ]]; then
	echo "usage: $0 <version> <site> [--wait SECONDS]" >&2
	exit 2
fi
if ! [[ "$VERSION" =~ ^([0-9]+\.[0-9]+\.[0-9]+)\.([0-9]+)$ ]]; then
	echo "version must be four numeric parts (MAJOR.MINOR.PATCH.BUILD), got: $VERSION" >&2
	exit 2
fi
WANT_RELEASE="${BASH_REMATCH[1]}"
WANT_BUILD=$((10#${BASH_REMATCH[2]}))

case "$SITE" in
	alpha) BASE=https://vcell-dev.cam.uchc.edu ;;
	test)  BASE=https://vcell-stage.cam.uchc.edu ;;
	rel)   BASE=https://vcell.cam.uchc.edu ;;
	*) echo "site must be alpha, test or rel; got: $SITE" >&2; exit 2 ;;
esac

# Prints the reported version string and where it came from, or nothing.
reported_version() {
	local out code body v
	out=$(curl -s --max-time 20 -H 'Cache-Control: no-cache' -w '\n%{http_code}' "$BASE/api/v2/version" 2>/dev/null)
	code="${out##*$'\n'}"
	body="${out%$'\n'*}"
	if [ "$code" = "200" ]; then
		v=$(printf '%s' "$body" | python3 -c '
import sys, json
try: v = json.load(sys.stdin).get("serverVersion")
except Exception: v = None
print(v if isinstance(v, str) else "")' 2>/dev/null)
		if [ -n "$v" ]; then echo "$v (from /api/v2/version)"; return; fi
	fi
	local v2code="$code"
	out=$(curl -s --max-time 20 -H 'Cache-Control: no-cache' -w '\n%{http_code}' "$BASE/api/v0/swversion" 2>/dev/null)
	code="${out##*$'\n'}"
	body="${out%$'\n'*}"
	if [ "$code" = "200" ] && [[ "$body" =~ ^[A-Za-z]+_Version_[0-9.]+_build_[0-9]+$ ]]; then
		echo "$body (from /api/v0/swversion; /api/v2/version answered HTTP $v2code without a serverVersion)"
	fi
}

DEADLINE=$(( $(date +%s) + WAIT ))
while :; do
	GOT=$(reported_version)
	if [[ "$GOT" =~ _Version_([0-9]+\.[0-9]+\.[0-9]+)_build_([0-9]+) ]] \
			&& [ "${BASH_REMATCH[1]}" = "$WANT_RELEASE" ] \
			&& [ "$((10#${BASH_REMATCH[2]}))" = "$WANT_BUILD" ]; then
		echo "   $BASE reports $GOT"
		exit 0
	fi
	if [ "$(date +%s)" -ge "$DEADLINE" ]; then
		echo "   $BASE does not report $VERSION; it reports: ${GOT:-nothing readable}" >&2
		exit 1
	fi
	echo "   waiting for $BASE to report $VERSION (now: ${GOT:-nothing readable})"
	sleep 20
done
