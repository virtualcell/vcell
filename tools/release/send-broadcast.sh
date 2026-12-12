#!/usr/bin/env bash
# Send ONE notice to every running desktop on a site, or clear it, over the legacy broadcast, the /api/v2
# announcement, or both.
#
#   tools/release/send-broadcast.sh [options] <site> "<text>"    # site: dev | stage | prod
#   tools/release/send-broadcast.sh [options] <site> clear       # remove the current notice
#   tools/release/send-broadcast.sh --to v2 <site> show          # print the current v2 announcement
#
#   --to legacy|v2|both  which path (default legacy, as before). During the transition use both: 8.1 desktops and
#                        master-line desktops with the events switch off read only the legacy broadcast; master-line
#                        desktops with vcell.desktop.eventsV2 on (dev and stage now; the Jan 5, 2027 desktop) read only
#                        the v2 announcement.
#   --token-file FILE    v2 only: file holding a VCell administrator's access token (else $VCELL_API_TOKEN).
#                        tools/release/README.md, "Getting an admin token", says how to get one.
#   --base-url URL       v2 only: send to URL instead of the site's own (a local server, a test stub). A URL on a
#                        site's host must be the named site's, and one on prod's host is prod (--confirm-prod)
#   --dry-run            print what would be sent (token redacted); send nothing, contact nothing
#   --confirm-prod       required to send to prod, which needs the lead architect's permission (docs/RELEASING.md)
#
# With --to both, the v2 request goes first and the legacy broadcast only if it succeeded, so a refused token or
# message never leaves the two paths saying different things. "show" reads only v2: the legacy broadcast has no read
# path.
#
# Legacy path: a JMS TextMessage with JMSType BroadcastMessage on topic clientStatus of the activemqint broker ->
# vcell-api's ClientTopicMessageCollector -> RestEventService (keeps ONE broadcast per api pod until "clear" or a pod
# restart) -> v0 /api/v0/events -> the desktop. 8.1 and master-line desktops show it as a modal info dialog, at once
# and again at every fresh login while it is set (not on Reconnect). Guests whose /events polling fails never see it.
# The URL in it cannot be clicked. Rehearsed on dev 2026-12-03 with an 8.1.9.03 desktop. The broker's bundled
# "activemq producer" cannot set the JMS type, so a STOMP frame is sent from inside the broker pod (ActiveMQ maps the
# STOMP "type" header to JMSType; no content-length header -> a TextMessage). Needs kubectl and the cluster kubeconfig.
#
# v2 path: PUT / DELETE /api/v2/admin/announcement on vcell-rest, as a VCell administrator (tools/release/
# announcement_v2.py). At most 1000 characters, no control characters but tab and line breaks; every user gets an
# 'announcement' event, signed in or not. Not on prod until the master-line release.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
usage() { sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//' >&2; exit 2; }

TO=legacy; TOKEN_FILE=""; BASE_URL=""; DRY_RUN=0; CONFIRM_PROD=0
while [ $# -gt 0 ]; do
  case "$1" in
    --to) TO=${2:-}; shift 2 || usage ;;
    --to=*) TO=${1#--to=}; shift ;;
    --token-file) TOKEN_FILE=${2:-}; shift 2 || usage ;;
    --token-file=*) TOKEN_FILE=${1#--token-file=}; shift ;;
    --base-url) BASE_URL=${2:-}; shift 2 || usage ;;
    --base-url=*) BASE_URL=${1#--base-url=}; shift ;;
    --dry-run) DRY_RUN=1; shift ;;
    --confirm-prod) CONFIRM_PROD=1; shift ;;
    -h|--help) usage ;;
    --) shift; break ;;
    -*) echo "unknown option $1" >&2; usage ;;
    *) break ;;
  esac
done
[ $# -eq 2 ] || usage
SITE=$1; TEXT=$2

case "$TO" in legacy|v2|both) ;; *) echo "--to must be legacy, v2 or both, not '$TO'" >&2; exit 2 ;; esac
case "$SITE" in
  dev) SITE_URL=https://vcell-dev.cam.uchc.edu ;;
  stage) SITE_URL=https://vcell-stage.cam.uchc.edu ;;
  prod) SITE_URL=https://vcell.cam.uchc.edu ;;
  *) echo "site must be dev, stage or prod, not '$SITE'" >&2; exit 2 ;;
esac
[ -n "$BASE_URL" ] || BASE_URL=$SITE_URL

# The site a URL's host belongs to (prod also by its legacy API name), or nothing for any other host (a local server,
# a test stub). The host: after the scheme and any user info, before the port, path, query or fragment; lowercase,
# without a trailing dot. A host that is not plain (letters, digits, dots, hyphens, or a bracketed IP literal) is
# refused: Python's urllib, which sends the request, percent-decodes and IDNA-normalises it (vcell%2Ecam.uchc.edu is
# prod), so it could name a site this check does not recognise.
site_of_url() {
  local host=${1#*://}
  host=${host%%[/?#]*}
  host=${host##*@}
  case "$host" in
    \[*) host=${host%%]*}]; case "$host" in \[*[!0123456789ABCDEFabcdef:.]*\]) echo invalid; return ;; esac; return ;;
  esac
  host=${host%%:*}
  # listed, not ranges: a range such as A-Z depends on the locale and can match other letters
  case "$host" in ''|*[!ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789.-]*) echo invalid; return ;; esac
  host=$(printf '%s' "$host" | tr '[:upper:]' '[:lower:]')
  host=${host%.}
  case "$host" in
    vcell.cam.uchc.edu|vcellapi.cam.uchc.edu) echo prod ;;
    vcell-stage.cam.uchc.edu) echo stage ;;
    vcell-dev.cam.uchc.edu) echo dev ;;
  esac
}
URL_SITE=$(site_of_url "$BASE_URL")
if [ "$URL_SITE" = invalid ]; then
  echo "refusing: --base-url $BASE_URL: its host must be plain (letters, digits, dots, hyphens) or a bracketed IP" >&2
  exit 2
fi
if [ -n "$URL_SITE" ] && [ "$URL_SITE" != "$SITE" ]; then
  echo "refusing: --base-url $BASE_URL is $URL_SITE's, not $SITE's (name the site the URL belongs to)" >&2
  exit 2
fi
case "$TEXT" in clear) ACTION=clear ;; show) ACTION=show ;; *) ACTION=set ;; esac

if [ "$ACTION" = show ]; then
  [ "$TO" = v2 ] || { echo "show reads only the v2 announcement (the legacy broadcast has no read path): use --to v2" >&2; exit 2; }
  SHOW_ARGS=(--base-url "$BASE_URL")
  [ $DRY_RUN = 0 ] || SHOW_ARGS+=(--dry-run)
  exec python3 "$HERE/announcement_v2.py" "${SHOW_ARGS[@]}" show
fi

# prod by name, or by URL (the check above makes these the same; kept separate so neither alone can let prod through)
if { [ "$SITE" = prod ] || [ "$URL_SITE" = prod ]; } && [ $CONFIRM_PROD = 0 ] && [ $DRY_RUN = 0 ]; then
  echo "refusing to send to prod without --confirm-prod: prod needs the lead architect's permission (docs/RELEASING.md)" >&2
  exit 2
fi

V2_ARGS=(--base-url "$BASE_URL")
[ -z "$TOKEN_FILE" ] || V2_ARGS+=(--token-file "$TOKEN_FILE")
[ $DRY_RUN = 0 ] || V2_ARGS+=(--dry-run)

# v2 first: it is the one that can refuse (token, admin list, message rules), and then nothing has been sent.
if [ "$TO" != legacy ]; then
  if [ "$ACTION" = clear ]; then
    python3 "$HERE/announcement_v2.py" "${V2_ARGS[@]}" clear
  else
    python3 "$HERE/announcement_v2.py" "${V2_ARGS[@]}" set "$TEXT"
  fi
fi
[ "$TO" != v2 ] || exit 0

# Legacy: the broadcast text "clear" is what removes it (RestEventService).
NS=$SITE
export KUBECONFIG=${KUBECONFIG:-$HOME/.kube/kubeconfig_vxrails.yaml}
if [ $DRY_RUN = 1 ]; then
  echo "[dry run] legacy broadcast: STOMP SEND /topic/clientStatus type:BroadcastMessage from the activemqint pod in" \
       "namespace $NS (KUBECONFIG=$KUBECONFIG), body:"
  printf '%s\n' "$TEXT"
  exit 0
fi
POD=$(kubectl -n "$NS" get pods -o name | grep '^pod/activemqint-' | head -1 || true)
[ -n "$POD" ] || { echo "no activemqint pod in namespace $NS" >&2; exit 1; }
echo "legacy broadcast to $NS ($POD): $TEXT"
kubectl -n "$NS" exec -i "${POD#pod/}" -- python - "$TEXT" <<'PY'
import socket, sys
text = sys.argv[1]
s = socket.create_connection(("127.0.0.1", 61613), 10)
def frame(cmd, headers, body=""):
    return cmd + "\n" + "".join("%s:%s\n" % kv for kv in headers) + "\n" + body + "\x00"
def recv():
    buf = ""
    while "\x00" not in buf:
        chunk = s.recv(4096)
        if not chunk: break
        buf += chunk
    return buf
s.sendall(frame("CONNECT", [("accept-version", "1.0,1.1,1.2"), ("host", "localhost")]))
print(recv().split("\n")[0])
s.sendall(frame("SEND", [("destination", "/topic/clientStatus"), ("type", "BroadcastMessage"), ("receipt", "r1")], text))
print(recv().split("\n")[0])
s.sendall(frame("DISCONNECT", [("receipt", "r2")]))
print(recv().split("\n")[0])
s.close()
PY
