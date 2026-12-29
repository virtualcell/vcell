#!/usr/bin/env bash
#
# Selecting a FEniCSx simulation must not freeze the client.
#
# The simulation list looks for the docker CLI to decide whether Quick Run is offered. That lookup can
# take tens of seconds (no docker, and a PATH with slow network folders), so it must not run on the Swing
# event thread. This selects a FEniCSx simulation and measures how long the event thread was busy.
#
# It is a real test only where the lookup is slow. CI makes it so on Windows: see "docker lookup" in
# .github/workflows/client-e2e.yml. Elsewhere it checks that the flow works.
#
# PREREQ  a running client that opened a model with one FEniCSx simulation:
#           scenarios/fenics-select-responsive.sh --write-model FILE
#           tools/debug-bridge/launch-client.sh FILE
#
# USAGE   scenarios/fenics-select-responsive.sh [port]
#         EXPECT_DOCKER=yes|no    also check what Quick Run ends up as
#         MAX_BUSY_MS=2000        longest the event thread may be busy

set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"

if [ "${1:-}" = --write-model ]; then
  sed 's/Solver="Sundials Stiff PDE Solver (Variable Time Step)"/Solver="FEniCSx"/' \
    "$REPO/vcell-core/src/test/resources/simdata/MembraneFrap3D/Membrane_Frap.vcml" > "$2"
  grep -q 'Solver="FEniCSx"' "$2"
  exit
fi

BRIDGE="$HERE/../bridge.sh"
export BRIDGE_PORT="${1:-${BRIDGE_PORT:-9123}}"
MAX_BUSY_MS="${MAX_BUSY_MS:-2000}"
EXPECT_DOCKER="${EXPECT_DOCKER:-}"
PY=""
for candidate in python3 python py; do
  if "$candidate" -c "import json" >/dev/null 2>&1; then PY="$candidate"; break; fi
done
[ -n "$PY" ] || { echo "ERROR: needs Python" >&2; exit 2; }

json() { "$PY" -c "import json,sys; print(json.load(sys.stdin)[sys.argv[1]])" "$1" | tr -d '\r'; }
now_ms() { "$PY" -c "import time; print(int(time.time()*1000))" | tr -d '\r'; }
step() { echo; echo "== $* =="; }

step "the model is open"
"$BRIDGE" wait --name bioModelEditorTree --timeout 120000 >/dev/null
# a client with no saved sign-in asks once, in a modal dialog over the model
if "$BRIDGE" wait --type JButton --text "Continue without signing in" --timeout "${SIGN_IN_WAIT_MS:-20000}" >/dev/null 2>&1; then
  "$BRIDGE" answer "Sign in to VCell" "Continue without signing in" >/dev/null
fi
row=-1
for _ in $(seq 1 60); do
  row="$("$BRIDGE" findrow name=bioModelEditorTree "3d image" | json row)"
  [ "$row" -lt 0 ] || break
  sleep 1
done
[ "$row" -ge 0 ] || { echo "FAIL  no application "3d image""; exit 1; }
"$BRIDGE" row name=bioModelEditorTree "$row" >/dev/null
"$BRIDGE" idle >/dev/null
start="$(now_ms)"
"$BRIDGE" tab name=ApplicationTabbedPane Simulations >/dev/null
"$BRIDGE" idle >/dev/null
echo "Simulations tab shown after $(( $(now_ms) - start )) ms"
"$BRIDGE" wait --name SimulationsTable --timeout 60000 >/dev/null
"$BRIDGE" idle >/dev/null

step "select the FEniCSx simulation"
start="$(now_ms)"
"$BRIDGE" trow name=SimulationsTable 0
"$BRIDGE" idle
busy=$(( $(now_ms) - start ))
echo "event thread free again after ${busy} ms (limit ${MAX_BUSY_MS})"

step "what Quick Run says while looking, then at the end"
tip=""
for _ in $(seq 1 180); do
  tip="$("$BRIDGE" props name=QuickRunButton | "$PY" -c "import json,sys; d=json.load(sys.stdin); print(d.get('tooltip') or d.get('toolTipText') or d)" | tr -d '\r')"
  case "$tip" in *"Looking for Docker"*) sleep 1 ;; *) break ;; esac
done
echo "after $(( $(now_ms) - start )) ms: $tip"

ok=true
[ "$busy" -le "$MAX_BUSY_MS" ] || { echo "FAIL  the client froze for ${busy} ms"; ok=false; }
case "$EXPECT_DOCKER" in
  no)  case "$tip" in *"needs Docker Desktop"*) ;; *) echo "FAIL  expected the 'needs Docker Desktop' tooltip"; ok=false ;; esac ;;
  yes) case "$tip" in *"Native Quick Run"*) ;; *) echo "FAIL  expected Quick Run to be offered"; ok=false ;; esac ;;
esac
$ok && echo "PASS"
