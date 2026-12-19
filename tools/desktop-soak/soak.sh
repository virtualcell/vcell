#!/usr/bin/env bash
#
# Run the desktop soak's scenarios against a desktop that is already running with the debug bridge on
# (tools/desktop-soak/launch.sh starts one). Each scenario is a script in scenarios/; each runs on its own, stops
# at its first failure, and leaves a handoff for an AI or a person to pick up from that step.
#
# Usage:
#   tools/desktop-soak/soak.sh [options] [scenario ...]     (no scenario: all of them)
#
# Options:
#   --port N            the bridge port (default: BRIDGE_PORT, else 9123)
#   --out DIR           where the run goes (default tools/desktop-soak/runs/<run id>)
#   --sign-in           before the scenarios, wait (up to 10 min) for a PERSON to sign in in the desktop window.
#                       The soak never sees a password or a token: it only watches the client's session.
#   --error-report      also run the opt-in error-report scenario, which SENDS an error report to the site.
#                       Refused unless SOAK_ERROR_REPORT_HOST names the site the desktop points at (and never one
#                       of the real VCell sites).
#   --baseline FILE     after the run, compare its timings with an earlier run's results.jsonl (compare.py)
#   --timeout SECONDS   a scenario's limit (default 900); past it the scenario is stopped, with a handoff
#   --list              list the scenarios, what they need and what they do, and exit
#
# Exit status: 0 when every scenario that ran passed, 1 when one failed, 2 on a usage error.

set -uo pipefail

SOAK_HOME="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SOAK_HOME/../.." && pwd)"
B="$REPO_ROOT/tools/debug-bridge/bridge.sh"
Q="python3 $SOAK_HOME/lib/q.py"

PORT="${BRIDGE_PORT:-9123}"
OUT=""
SIGN_IN=false
ERROR_REPORT=false
BASELINE=""
TIMEOUT=900
LIST=false
wanted=()
while [ $# -gt 0 ]; do
  case "$1" in
    --port)          PORT="$2"; shift ;;
    --port=*)        PORT="${1#*=}" ;;
    --out)           OUT="$2"; shift ;;
    --out=*)         OUT="${1#*=}" ;;
    --sign-in)       SIGN_IN=true ;;
    --error-report)  ERROR_REPORT=true ;;
    --baseline)      BASELINE="$2"; shift ;;
    --baseline=*)    BASELINE="${1#*=}" ;;
    --timeout)       TIMEOUT="$2"; shift ;;
    --timeout=*)     TIMEOUT="${1#*=}" ;;
    --list)          LIST=true ;;
    -h|--help)       sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*)              echo "unknown option $1" >&2; exit 2 ;;
    *)               wanted+=("$1") ;;
  esac
  shift
done
export BRIDGE_PORT="$PORT"

# A scenario says what it needs in its header: "# needs: any|signed-in|signed-out", "# optin: <flag>".
meta() { sed -n "s/^# $2: *//p" "$1" | head -1; }

all=()
for f in "$SOAK_HOME"/scenarios/*.sh; do all+=("$(basename "${f%.sh}")"); done

if $LIST; then
  for s in "${all[@]}"; do
    f="$SOAK_HOME/scenarios/$s.sh"
    printf '%-22s needs %-10s %s%s\n' "$s" "$(meta "$f" needs)" "$(meta "$f" what)" \
      "$( [ -n "$(meta "$f" optin)" ] && printf ' [opt-in: --%s]' "$(meta "$f" optin)")"
  done
  exit 0
fi

[ ${#wanted[@]} -eq 0 ] && wanted=("${all[@]}")
for s in "${wanted[@]}"; do
  [ -f "$SOAK_HOME/scenarios/$s.sh" ] || { echo "no scenario '$s' (try --list)" >&2; exit 2; }
done

if ! curl -fsS -m 2 "http://127.0.0.1:$PORT/health" >/dev/null 2>&1; then
  echo "no desktop with the debug bridge on :$PORT; start one with tools/desktop-soak/launch.sh --port=$PORT" >&2
  exit 2
fi

RUN="$(date +%Y%m%dT%H%M%S)-$PORT"
OUT="${OUT:-$SOAK_HOME/runs/$RUN}"
mkdir -p "$OUT/state"
RESULTS="$OUT/results.jsonl"
: > "$RESULTS"

session="$("$B" session)"
sget() { printf '%s' "$session" | $Q get "$1"; }

if $SIGN_IN && [ "$(sget signedIn)" != "true" ]; then
  cat >&2 <<EOF

  ==> Sign in now, in the VCell window that launch.sh opened (the welcome window's "Sign in" button,
      or Account > Sign in...). The browser opens; finish the sign-in there. The soak waits up to
      10 minutes and never sees your credentials: it only reads whether the client is signed in.

EOF
  out=$("$B" wait --session signedIn --timeout 600000 2>&1)
  if [ "$(printf '%s' "$out" | $Q get satisfied)" != "true" ]; then
    echo "no sign-in within 10 minutes; running the scenarios that need none" >&2
  fi
  session="$("$B" session)"
fi

export SOAK_RUN="$RUN" SOAK_OUT="$OUT"
export SOAK_RELEASE="$(sget softwareVersion)" SOAK_SITE="$(sget site)" SOAK_API_HOST="$(sget apiHost)"
export SOAK_SIGNED_IN="$(sget signedIn)" SOAK_ERROR_REPORT="$ERROR_REPORT"
python3 -c 'import json,sys; print(json.dumps({"type":"run","run":sys.argv[1],"release":sys.argv[2],"site":sys.argv[3],"apiHost":sys.argv[4],"signedIn":sys.argv[5]=="true","clientName":sys.argv[6],"started":sys.argv[7],"scenarios":sys.argv[8:]}))' \
  "$RUN" "$SOAK_RELEASE" "$SOAK_SITE" "$SOAK_API_HOST" "$SOAK_SIGNED_IN" "$(sget clientName)" \
  "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "${wanted[@]}" >> "$RESULTS"

echo "soak run $RUN: $SOAK_RELEASE against $SOAK_API_HOST, signed in: $SOAK_SIGNED_IN -> $OUT" >&2

scenario_status() { # the status a scenario recorded, or nothing
  python3 -c '
import json, sys
st = ""
for l in open(sys.argv[1]):
    d = json.loads(l)
    if d.get("type") == "scenario" and d.get("scenario") == sys.argv[2]:
        st = d.get("status")
print(st)' "$RESULTS" "$1"
}

skip() { # skip <scenario> <reason>
  python3 -c 'import json,sys; print(json.dumps({"type":"scenario","run":sys.argv[1],"release":sys.argv[2],"scenario":sys.argv[3],"status":"skip","reason":sys.argv[4]}))' \
    "$RUN" "$SOAK_RELEASE" "$1" "$2" >> "$RESULTS"
  printf '%-22s SKIP  %s\n' "$1" "$2" >&2
}

failed=0
for s in "${wanted[@]}"; do
  f="$SOAK_HOME/scenarios/$s.sh"
  needs="$(meta "$f" needs)"; optin="$(meta "$f" optin)"
  if [ "$needs" = signed-in ] && [ "$SOAK_SIGNED_IN" != true ] && [ "${SOAK_FORCE:-}" != 1 ]; then skip "$s" "needs a person signed in (--sign-in)"; continue; fi
  if [ "$needs" = signed-out ] && [ "$SOAK_SIGNED_IN" = true ]; then skip "$s" "runs signed out only"; continue; fi
  if [ "$optin" = error-report ] && ! $ERROR_REPORT; then skip "$s" "opt-in (--error-report)"; continue; fi
  if ! curl -fsS -m 2 "http://127.0.0.1:$PORT/health" >/dev/null 2>&1; then skip "$s" "the desktop is gone"; failed=1; continue; fi

  printf '%-22s ...\n' "$s" >&2
  SOAK_SCENARIO="$s" bash "$f" > "$OUT/$s.out" 2>&1 &
  pid=$!
  ( trap 'kill "$sp" 2>/dev/null; exit 0' TERM; sleep "$TIMEOUT" & sp=$!; wait "$sp"; kill -TERM "$pid" 2>/dev/null ) &
  watchdog=$!
  wait "$pid"; rc=$?
  kill "$watchdog" 2>/dev/null; wait "$watchdog" 2>/dev/null
  status=$(scenario_status "$s")
  if [ -z "$status" ]; then
    # stopped from outside (the watchdog) or died without saying why: write the handoff here, from its last step
    step_line="$(cat "$OUT/state/$s.step" 2>/dev/null || printf '0\t(start)')"
    reason="stopped after ${TIMEOUT}s, or exited ($rc) without a result; its output: $OUT/$s.out"
    ( export SOAK_SCENARIO="$s"; . "$SOAK_HOME/lib/soak-lib.sh"
      SOAK_STEP_N="${step_line%%$'\t'*}"; SOAK_STEP="${step_line#*$'\t'}"
      SOAK_MARK="soak:$SOAK_RUN:$s:$SOAK_STEP_N"
      dir="$SOAK_OUT/handoff/$s"; mkdir -p "$dir"
      write_handoff "$dir" "$reason" "stopped"
      emit scenario "\"status\": \"fail\", \"step\": $(jq_str "$SOAK_STEP"), \"stepNumber\": $SOAK_STEP_N, \"reason\": $(jq_str "$reason"), \"handoff\": $(jq_str "$dir")" )
    status=fail
  fi
  if [ "$status" = pass ]; then
    printf '%-22s PASS\n' "$s" >&2
  else
    failed=1
    printf '%-22s FAIL  see %s\n' "$s" "$OUT/handoff/$s/HANDOFF.md" >&2
  fi
done

python3 "$SOAK_HOME/compare.py" "$RESULTS" ${BASELINE:+--baseline "$BASELINE"} >&2 || failed=1
echo "results: $RESULTS" >&2
exit $failed
