#!/usr/bin/env bash
#
# Start a desktop for a soak: tools/debug-bridge/launch-client.sh with the soak's settings.
#
#   tools/desktop-soak/launch.sh [--port=N] [--host=HOST[:PORT]] [launch-client.sh options...]
#
# What it adds to launch-client.sh:
#   - its own client home (--home=temp), so the soak never touches your saved sign-in, and starts signed out;
#   - -Dvcell.desktop.dataV2.timing=true, so the client logs one "data v2" line per server read (the soak's log
#     timings);
#   - a client name, vcell-desktop-soak, which the server's request log shows instead of the release's;
#   - background mode on macOS (VCELL_UI_BACKGROUND=true), so the client never pulls you to its Space. Pass
#     --foreground-ui to keep it an ordinary app (you need its menu bar to sign in on some setups).
#
# It does NOT stub the browser: a signed-in soak needs a person to sign in through the real browser.
#
# Then:  tools/desktop-soak/soak.sh --port=N             (signed out: the public scenarios run unattended)
#        tools/desktop-soak/soak.sh --port=N --sign-in   (waits for you to sign in, then runs everything)
#
# The desktop is built from this checkout (mvn compile -pl vcell-client -am -DskipTests, after the build in
# docs/BUILDING.md); to soak a release, check out its tag first. VCELL_API_HOST picks the site (default dev).

set -eo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"

PORT=9123
UI_BACKGROUND=true
args=()
for a in "$@"; do
  case "$a" in
    --port=*)        PORT="${a#*=}" ;;
    --host=*)        export VCELL_API_HOST="${a#*=}" ;;
    --foreground-ui) UI_BACKGROUND=false ;;
    *)               args+=("$a") ;;
  esac
done

case "${VCELL_API_HOST:-vcell-dev.cam.uchc.edu}" in
  vcell.cam.uchc.edu*|vcellapi.cam.uchc.edu*)
    if [ "${SOAK_ALLOW_PROD:-}" != 1 ]; then
      echo "refusing to soak production (${VCELL_API_HOST}) without SOAK_ALLOW_PROD=1 and the lead architect's OK" >&2
      exit 2
    fi ;;
esac

VCELL_UI_BACKGROUND=$UI_BACKGROUND exec "$REPO/tools/debug-bridge/launch-client.sh" \
  --port="$PORT" --home=temp --client-name=vcell-desktop-soak \
  -Dvcell.desktop.dataV2.timing=true ${args[@]+"${args[@]}"}
