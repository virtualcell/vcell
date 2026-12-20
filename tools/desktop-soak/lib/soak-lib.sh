# Helpers for desktop soak scenarios. Source it from a scenario; soak.sh sets the environment.
#
# The rules every scenario follows:
#   - each user-visible action is a `step`, so a failure can say where it stopped;
#   - every action goes through `act` (a bridge verb that must take, and must not raise an unexpected dialog);
#   - every outcome is a query (`check_*`): UI state as JSON from the bridge, server state from REST, timings from
#     the client log. No screenshots, no pixels read;
#   - every wait has a timeout, and a timeout is a failure with a handoff, never a hang.
#
# Environment (set by soak.sh; defaults let a scenario run on its own against a client on BRIDGE_PORT):
#   BRIDGE_PORT      the debug bridge's port
#   SOAK_OUT         the run's directory (results.jsonl, handoff/)
#   SOAK_RUN         the run's id
#   SOAK_SCENARIO    this scenario's name
#   SOAK_RELEASE     the client's softwareVersion, SOAK_SITE / SOAK_API_HOST where it points, SOAK_SIGNED_IN

set -uo pipefail

SOAK_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_ROOT="$(cd "$SOAK_HOME/../.." && pwd)"
B="$REPO_ROOT/tools/debug-bridge/bridge.sh"
Q="python3 $SOAK_HOME/lib/q.py"
export BRIDGE_PORT="${BRIDGE_PORT:-9123}"
SOAK_SCENARIO="${SOAK_SCENARIO:-$(basename "${0%.sh}")}"
SOAK_RUN="${SOAK_RUN:-adhoc-$(date +%Y%m%dT%H%M%S)}"
SOAK_OUT="${SOAK_OUT:-$SOAK_HOME/runs/$SOAK_RUN}"
SOAK_RESULTS="$SOAK_OUT/results.jsonl"
mkdir -p "$SOAK_OUT/state"
SOAK_STEP="(start)"
SOAK_STEP_N=0
SOAK_STEP_CMD=""
SOAK_STEP_START=0
SOAK_MARK=""
# Modal dialog titles that are never a surprise: VCell's progress dialogs.
SOAK_ALLOWED_DIALOGS='^(WORKING\.\.\.|Please wait.*|.*[Pp]rogress.*)$'
# A step that expects a dialog sets this (a regex on its title) for the acts that should raise it.
SOAK_EXPECT_DIALOG=""

now_ms() { perl -MTime::HiRes=time -e 'printf "%d\n", time()*1000'; }
iso_now() { date -u +%Y-%m-%dT%H:%M:%SZ; }

# The identity of this run, read once from the client.
if [ -z "${SOAK_RELEASE:-}" ]; then
  _session="$("$B" session 2>/dev/null || true)"
  SOAK_RELEASE="$(printf '%s' "$_session" | $Q get softwareVersion 2>/dev/null || true)"
  SOAK_SITE="$(printf '%s' "$_session" | $Q get site 2>/dev/null || true)"
  SOAK_API_HOST="$(printf '%s' "$_session" | $Q get apiHost 2>/dev/null || true)"
  SOAK_SIGNED_IN="$(printf '%s' "$_session" | $Q get signedIn 2>/dev/null || true)"
fi

# ---------------------------------------------------------------------------------------------------------------
# Results: one JSON object per line in results.jsonl, every one carrying the run, release, scenario and sign-in.

emit() { # emit <type> <json object fields, without braces>
  local base
  base=$(python3 -c 'import json,sys; print(json.dumps({"type":sys.argv[1],"run":sys.argv[2],"release":sys.argv[3],"site":sys.argv[4],"apiHost":sys.argv[5],"signedIn":sys.argv[6]=="true","scenario":sys.argv[7],"at":sys.argv[8]})[:-1])' \
    "$1" "$SOAK_RUN" "${SOAK_RELEASE:-}" "${SOAK_SITE:-}" "${SOAK_API_HOST:-}" "${SOAK_SIGNED_IN:-false}" "$SOAK_SCENARIO" "$(iso_now)")
  printf '%s, %s}\n' "$base" "$2" >> "$SOAK_RESULTS"
}

jq_str() { python3 -c 'import json,sys; print(json.dumps(sys.argv[1]))' "$1"; }

log() { printf '[%s] %s\n' "$SOAK_SCENARIO" "$*" >&2; }

# ---------------------------------------------------------------------------------------------------------------
# Steps, and the handoff when one fails.

# step <name>: start a user-visible step. Marks the client log, so the step's own log lines and timings can be
# read back, and records where the scenario is, so a failure (or soak.sh's timeout) can say so.
step() {
  SOAK_STEP="$1"
  SOAK_STEP_N=$((SOAK_STEP_N + 1))
  SOAK_STEP_START=$(now_ms)
  SOAK_MARK="soak:$SOAK_RUN:$SOAK_SCENARIO:$SOAK_STEP_N"
  printf '%s\t%s\n' "$SOAK_STEP_N" "$SOAK_STEP" > "$SOAK_OUT/state/$SOAK_SCENARIO.step"
  # A harmless property under vcell.desktop.*: the bridge logs each change at WARN, which puts a marker in the
  # client log that works on any client with the bridge (no endpoint of its own needed).
  "$B" sysprop vcell.desktop.soak.mark "$SOAK_MARK" >/dev/null 2>&1 || true
  emit step "\"n\": $SOAK_STEP_N, \"name\": $(jq_str "$1")"
  log "step $SOAK_STEP_N: $1"
}

# fail <reason>: stop this scenario, and leave what an AI or a person needs to pick up from this step.
fail() {
  local reason="$1" dir
  dir="$SOAK_OUT/handoff/$SOAK_SCENARIO"
  mkdir -p "$dir"
  write_handoff "$dir" "$reason" "failed"
  emit scenario "\"status\": \"fail\", \"step\": $(jq_str "$SOAK_STEP"), \"stepNumber\": $SOAK_STEP_N, \"reason\": $(jq_str "$reason"), \"handoff\": $(jq_str "$dir")"
  log "FAIL at step $SOAK_STEP_N ($SOAK_STEP): $reason"
  log "handoff: $dir/HANDOFF.md"
  exit 1
}

# write_handoff <dir> <reason> <how>: the context a pick-up needs, written as files. Also used by soak.sh on a
# scenario timeout, with the step read from the state file.
write_handoff() {
  local dir="$1" reason="$2" how="$3"
  "$B" session > "$dir/session.json" 2>&1 || true
  "$B" windows --compact > "$dir/ui-windows.txt" 2>&1 || true
  "$B" dialogs > "$dir/ui-dialogs.json" 2>&1 || true
  : > "$dir/ui-tree.txt"
  local w
  for w in $($Q windows 2>/dev/null | python3 -c 'import json,sys; [print(json.loads(l)["id"]) for l in sys.stdin]'); do
    "$B" tree --window "$w" --compact >> "$dir/ui-tree.txt" 2>&1 || true
    echo >> "$dir/ui-tree.txt"
  done
  "$B" log 400 > "$dir/client-log.txt" 2>&1 || true
  if [ -n "$SOAK_MARK" ]; then
    $Q log-since "$SOAK_MARK" 3000 > "$dir/client-log-this-step.txt" 2>/dev/null || true
  fi
  grep "\"scenario\": \"$SOAK_SCENARIO\"\|\"scenario\":\"$SOAK_SCENARIO\"" "$SOAK_RESULTS" > "$dir/results-so-far.jsonl" 2>/dev/null || true
  # one image for a person; the dump above is what to read
  local shot
  shot=$("$B" shot 2>/dev/null | $Q get path 2>/dev/null || true)
  [ -n "$shot" ] && [ -f "$shot" ] && cp "$shot" "$dir/front-window.png"
  local script="$SOAK_HOME/scenarios/$SOAK_SCENARIO.sh"
  cat > "$dir/HANDOFF.md" <<EOF
# Desktop soak handoff: $SOAK_SCENARIO $how

- **Run:** $SOAK_RUN, $(iso_now)
- **Client:** ${SOAK_RELEASE:-?} against ${SOAK_API_HOST:-?} (site ${SOAK_SITE:-?}), signed in: ${SOAK_SIGNED_IN:-?};
  debug bridge on 127.0.0.1:$BRIDGE_PORT (\`export BRIDGE_PORT=$BRIDGE_PORT\`)
- **Stopped at step $SOAK_STEP_N:** $SOAK_STEP
- **Why:** $reason
${SOAK_STEP_CMD:+- **Last bridge action:** \`bridge.sh $SOAK_STEP_CMD\`}

The desktop has been left as it was: pick up from this step in the same client. The scenario script is
\`$script\`; the step is the \`step "$SOAK_STEP"\` line there, and everything after it is what remained.

## Files here

| File | What |
|---|---|
| \`ui-windows.txt\` | the showing windows (\`bridge.sh windows --compact\`) |
| \`ui-dialogs.json\` | every open dialog, its message and buttons (\`bridge.sh dialogs\`) |
| \`ui-tree.txt\` | every showing window's controls, one per line (\`bridge.sh tree --window <id> --compact\`) |
| \`session.json\` | the client's connection, user, version and switches (\`bridge.sh session\`) |
| \`client-log-this-step.txt\` | the client log since this step began |
| \`client-log.txt\` | the last 400 lines of the client log |
| \`results-so-far.jsonl\` | this scenario's steps, checks and timings before it stopped |
| \`front-window.png\` | the front window, for a person (an occlusion-free render, not a screen capture) |

## Picking up

1. Read \`ui-dialogs.json\` first: an unexpected dialog is the most common stop, and its message usually says why.
2. Read \`client-log-this-step.txt\` for exceptions and \`data v2\` lines (one per server read, with its time).
3. Drive the same client with \`tools/debug-bridge/bridge.sh\` (see the \`swing-debug\` skill) from this step on, or
   fix the cause and re-run only this scenario: \`tools/desktop-soak/soak.sh --port $BRIDGE_PORT $SOAK_SCENARIO\`.
EOF
}

# ---------------------------------------------------------------------------------------------------------------
# Acting.

# act <bridge verb and args...>: one bridge action that must take. Fails the scenario if the bridge refuses, if the
# verb reports it did nothing, or if a modal dialog nobody expected is open afterwards. The reply is in ACT_OUT.
# Exceptions the action caused are recorded (not failed on: VCell logs some routinely).
ACT_OUT=""
act() {
  SOAK_STEP_CMD="$*"
  local rc
  ACT_OUT=$("$B" "$@" 2>&1); rc=$?
  if [ $rc -ne 0 ]; then
    fail "bridge action failed (exit $rc): bridge.sh $* -> $(printf '%s' "$ACT_OUT" | head -c 600)"
  fi
  local verdict
  verdict=$(printf '%s' "$ACT_OUT" | python3 -c '
import json, sys
try:
    d = json.loads(sys.stdin.read())
except ValueError:
    sys.exit(0)
if not isinstance(d, dict):
    sys.exit(0)
if d.get("error"):
    print("error: %s" % d["error"]); sys.exit(0)
for k in ("clicked", "selected", "set", "doubleClicked", "rightClicked", "expanded", "chosen", "sent", "ok", "answered"):
    if d.get(k) is False:
        print("%s=false" % k); sys.exit(0)
')
  if [ -n "$verdict" ]; then
    fail "bridge action did not take ($verdict): bridge.sh $*"
  fi
  record_exceptions "$ACT_OUT" "$*"
  if [ "$(printf '%s' "$ACT_OUT" | $Q get pending 2>/dev/null)" = "true" ] && [ -z "$SOAK_EXPECT_DIALOG" ]; then
    fail "the action is waiting in a dialog nobody expected: $(printf '%s' "$ACT_OUT" | $Q get blockedBy)"
  fi
  no_unexpected_dialog
}

record_exceptions() { # record_exceptions <act reply> <what>
  printf '%s' "$1" | python3 -c '
import json, sys
try:
    d = json.loads(sys.stdin.read())
except ValueError:
    sys.exit(0)
for e in (d.get("exceptions") or []) if isinstance(d, dict) else []:
    print(json.dumps({"exception": e.get("exception"), "frame": e.get("at"), "source": e.get("source"), "thread": e.get("thread")})[1:-1])
' | while IFS= read -r fields; do
    emit exception "\"step\": $(jq_str "$SOAK_STEP"), \"action\": $(jq_str "$2"), $fields"
  done
}

# no_unexpected_dialog: fail if a modal dialog is open that is neither a progress dialog nor one this step expects.
no_unexpected_dialog() {
  local allow="$SOAK_ALLOWED_DIALOGS" found
  [ -n "$SOAK_EXPECT_DIALOG" ] && allow="($SOAK_ALLOWED_DIALOGS)|($SOAK_EXPECT_DIALOG)"
  found=$($Q modal-dialogs "$allow" 2>/dev/null || echo '[]')
  if [ "$found" != "[]" ]; then
    fail "unexpected dialog: $found"
  fi
}

# expect_dialog <title-regex> <timeout-ms>: wait for a modal dialog whose title matches; sets DIALOG_ID.
#
# The helpers that find a window set a variable rather than print it: a failure inside $(...) would only end the
# subshell, and the scenario would carry on with an empty id.
expect_dialog() {
  local re="$1" timeout="${2:-30000}" deadline id
  deadline=$(( $(now_ms) + timeout ))
  while [ "$(now_ms)" -lt "$deadline" ]; do
    id=$("$B" dialogs 2>/dev/null | python3 -c '
import json, re, sys
rx = re.compile(sys.argv[1])
for d in json.load(sys.stdin).get("dialogs", []):
    if d.get("modal") and rx.search(str(d.get("title") or "")):
        print(d["id"]); break
' "$re")
    [ -n "$id" ] && { DIALOG_ID="$id"; return 0; }
    sleep 0.25
  done
  fail "no dialog titled like /$re/ within ${timeout} ms"
}

# button_menu <button> <item path>: click a button that opens a pop-up menu, and pick an item from it. The pop-up
# is transient, so the pair is retried (as the tutorial scripts' helper of the same name does).
button_menu() {
  local attempt out
  for attempt in 1 2 3 4 5; do
    "$B" click "$1" >/dev/null 2>&1
    sleep 1
    out=$("$B" popupitem "$2" 2>&1)
    if printf '%s' "$out" | grep -q '"clicked": *true'; then
      SOAK_STEP_CMD="popupitem $2"
      record_exceptions "$out" "popupitem $2"
      no_unexpected_dialog
      return 0
    fi
    sleep 1
  done
  fail "menu item '$2' never took, clicking $1"
}

# ---------------------------------------------------------------------------------------------------------------
# Waiting: every wait has a timeout, and missing it is a failure.

wait_window() { # wait_window <title fragment> <timeout-ms> -> WIN, the newest such window's id
  local frag="$1" timeout="${2:-60000}" out
  out=$("$B" wait --window "$frag" --timeout "$timeout" 2>&1)
  if [ "$(printf '%s' "$out" | $Q get satisfied 2>/dev/null)" != "true" ]; then
    fail "no window titled like '$frag' within ${timeout} ms"
  fi
  WIN=$(newest_window "$frag")
  [ -n "$WIN" ] || fail "window '$frag' was shown and is gone again"
}

newest_window() { # newest_window <title fragment> -> id of the newest showing window whose title contains it
  $Q windows | python3 -c '
import json, sys
frag = sys.argv[1]
ids = [json.loads(l)["id"] for l in sys.stdin if frag in str(json.loads(l).get("title") or "")]
print(ids[-1] if ids else "")
' "$1"
}

wait_gone() { # wait_gone <window title fragment> <timeout-ms>
  local out
  out=$("$B" wait --window "$1" --state gone --timeout "${2:-120000}" 2>&1)
  if [ "$(printf '%s' "$out" | $Q get satisfied 2>/dev/null)" != "true" ]; then
    fail "window '$1' still open after ${2:-120000} ms"
  fi
}

wait_progress_done() { wait_gone "WORKING" "${1:-120000}"; no_unexpected_dialog; }

wait_enabled() { # wait_enabled <name> <window> <timeout-ms>
  local out
  out=$("$B" wait --name "$1" --window "$2" --state enabled --timeout "${3:-30000}" 2>&1)
  if [ "$(printf '%s' "$out" | $Q get satisfied 2>/dev/null)" != "true" ]; then
    fail "'$1' in window $2 not enabled within ${3:-30000} ms"
  fi
}

# wait_until <timeout-ms> <description> <command...>: poll a query (every 250 ms) until it succeeds.
wait_until() {
  local timeout="$1" what="$2"; shift 2
  local deadline=$(( $(now_ms) + timeout ))
  while [ "$(now_ms)" -lt "$deadline" ]; do
    if "$@" >/dev/null 2>&1; then return 0; fi
    no_unexpected_dialog
    sleep 0.25
  done
  fail "timed out after ${timeout} ms waiting for: $what"
}

# ---------------------------------------------------------------------------------------------------------------
# Checks: a named outcome, read as data, recorded pass or fail. A failed check stops the scenario.

check() { # check <name> <ok:true|false> <detail>
  emit check "\"name\": $(jq_str "$1"), \"ok\": $2, \"detail\": $(jq_str "$3")"
  if [ "$2" != "true" ]; then
    fail "check '$1' failed: $3"
  fi
  log "check ok: $1 ($3)"
}

# note <name> <ok:true|false> <detail>: a finding worth reading that does not stop the scenario (wording, a known
# issue being watched). compare.py lists the ones that are not ok.
note() {
  emit check "\"name\": $(jq_str "$1"), \"ok\": $2, \"soft\": true, \"detail\": $(jq_str "$3")"
  log "note $1: $2 ($3)"
}

check_eq() { # check_eq <name> <actual> <expected>
  if [ "$2" = "$3" ]; then check "$1" true "$2"; else check "$1" false "got '$2', expected '$3'"; fi
}

check_match() { # check_match <name> <actual> <regex>
  if printf '%s' "$2" | grep -Eq -- "$3"; then check "$1" true "$2"; else check "$1" false "got '$2', expected /$3/"; fi
}

check_ge() { # check_ge <name> <actual number> <minimum>
  if [ -n "$2" ] && python3 -c 'import sys; sys.exit(0 if float(sys.argv[1]) >= float(sys.argv[2]) else 1)' "$2" "$3" 2>/dev/null; then
    check "$1" true "$2 >= $3"
  else
    check "$1" false "got '$2', expected at least $3"
  fi
}

# ---------------------------------------------------------------------------------------------------------------
# Timings: wall time measured here, and the client's own per-read times from its log.

_timer_var() { printf '_T0_%s' "$(printf '%s' "$1" | tr -c 'A-Za-z0-9_' '_')"; }
timer_start() { printf -v "$(_timer_var "$1")" '%s' "$(now_ms)"; }

# timer_stop <name> <budget-ms>: record the wall time since timer_start, and whether it met its budget. A budget
# miss is recorded (and flagged by compare.py), not failed on: a slow day is not a broken feature.
timer_stop() {
  local name="$1" budget="${2:-0}" t0 ms ok
  eval "t0=\${$(_timer_var "$name"):-$SOAK_STEP_START}"
  ms=$(( $(now_ms) - t0 ))
  ok=true
  [ "$budget" -gt 0 ] && [ "$ms" -gt "$budget" ] && ok=false
  emit timing "\"name\": $(jq_str "$name"), \"source\": \"wall\", \"ms\": $ms, \"budgetMs\": $budget, \"withinBudget\": $ok, \"step\": $(jq_str "$SOAK_STEP")"
  log "timing $name: ${ms} ms (budget ${budget} ms)"
  LAST_MS=$ms
}

# client_timings [prefix]: record every "data v2" line the client logged since this step began (one per server
# read: the call, requests, bytes, ms). The client logs them at WARN with -Dvcell.desktop.dataV2.timing=true,
# which launch.sh sets; without it there are none, and this records nothing.
client_timings() {
  local prefix="${1:-}"
  $Q log-since "$SOAK_MARK" 3000 2>/dev/null | $Q timings | while IFS= read -r rec; do
    emit client-timing "\"step\": $(jq_str "$SOAK_STEP"), \"name\": $(jq_str "$prefix$(printf '%s' "$rec" | $Q get call)"), \"source\": \"log\", $(printf '%s' "$rec" | python3 -c 'import json,sys; print(json.dumps(json.load(sys.stdin))[1:-1])')"
  done
}

# client_log_has <regex>: did the client log a line matching the regex since this step began?
client_log_has() { $Q log-since "$SOAK_MARK" 3000 2>/dev/null | grep -Eq -- "$1"; }

# ---------------------------------------------------------------------------------------------------------------
# Server state through REST: anonymous reads only. The soak never handles a token, so a check against a private
# document reads the desktop's UI instead.

api_get() { # api_get <path> -> body on stdout; fails the scenario on a non-2xx
  local host="${SOAK_API_HOST:-vcell-dev.cam.uchc.edu}" out code
  out=$(curl -sS --max-time 60 -w '\n%{http_code}' "https://$host$1" 2>&1)
  code=$(printf '%s' "$out" | tail -1)
  case "$code" in 2*) printf '%s' "$out" | sed '$d' ;; *) fail "GET $1 answered $code: $(printf '%s' "$out" | head -c 300)" ;; esac
}

# ---------------------------------------------------------------------------------------------------------------
# Common UI flows.

require_signed_in() {
  [ "$("$B" session | $Q get signedIn)" = "true" ] || fail "this scenario needs a person signed in (soak.sh --sign-in)"
}

# welcome_window: WELCOME_WIN, the welcome window, brought back from a document window if it is hidden.
welcome_window() {
  WELCOME_WIN=$(newest_window "Welcome to Virtual Cell")
  if [ -z "$WELCOME_WIN" ]; then
    local doc
    doc=$(newest_window "BIOMODEL:")
    [ -z "$doc" ] && doc=$(newest_window "MATHMODEL:")
    [ -z "$doc" ] && fail "neither the welcome window nor a document window is showing"
    act menu "File>Welcome Window" "$doc"
    wait_window "Welcome to Virtual Cell" 20000
    WELCOME_WIN=$WIN
  fi
}

# open_db_model <name> [list ...]: open a BioModel from the database by its exact name, through the welcome
# window's search and lists, as a person does; sets DOC_WIN, the document window. The lists are searched in order:
# TUTORIAL, then the database tabs (PUBLISHED, CURATED, UNCURATED), then, signed in, Personal > Private.
# show_model_list <list>: bring one of the welcome window's model lists to the front, by its ModelList name
# (DatabaseModelsPanel.ModelList): TUTORIAL; PUBLISHED, CURATED, UNCURATED under "VCell Database"; and, signed in,
# PRIVATE, SHARED_BY_ME, SHARED_WITH_ME, PUBLIC under "Personal". Returns 1 when the window has no such tab.
show_model_list() {
  local list="$1" outer inner title
  case "$list" in
    TUTORIAL) act tab name=WelcomeModelTabs Tutorials; return 0 ;;
    PRIVATE) outer=Personal; inner=PersonalModelsTabs; title="Private" ;;
    SHARED_BY_ME) outer=Personal; inner=PersonalModelsTabs; title="Shared With Others" ;;
    SHARED_WITH_ME) outer=Personal; inner=PersonalModelsTabs; title="Shared With Me" ;;
    PUBLIC) outer=Personal; inner=PersonalModelsTabs; title="Public" ;;
    *) outer="VCell Database"; inner=DatabaseModelsTabs; title="$list" ;;
  esac
  # the outer tab exists only when the window shows it (Personal: signed in only)
  $Q component "$WELCOME_WIN" WelcomeModelTabs 2>/dev/null | python3 -c '
import json, sys
titles = (json.load(sys.stdin).get("tabs") or {}).get("titles", [])
sys.exit(0 if any(str(t).strip("*") == sys.argv[1] for t in titles) else 1)' "$outer" || return 1
  act tab name=WelcomeModelTabs "$outer"
  # a list's tab title may carry a count ("Published (12)"); match on the name
  title=$($Q component "$WELCOME_WIN" "$inner" 2>/dev/null | python3 -c '
import json, sys
want = sys.argv[1].upper().replace(" ", "")
for t in (json.load(sys.stdin).get("tabs") or {}).get("titles", []):
    if str(t).strip("*").upper().replace(" ", "").startswith(want):
        print(str(t).strip("*")); break
' "$title")
  [ -z "$title" ] && return 1
  act tab "name=$inner" "$title"
}

# list_offers <list> <name> [timeout ms]: wait for the search to narrow a model list to <name> (selected).
list_offers() {
  local deadline=$(( $(now_ms) + ${3:-15000} ))
  while [ "$(now_ms)" -lt "$deadline" ]; do
    if "$B" list "name=${1}ModelsList" "$2" 2>/dev/null | grep -q '"selected": *true'; then return 0; fi
    sleep 0.5
  done
  return 1
}

open_db_model() {
  local name="$1"; shift
  local lists=("$@")
  [ ${#lists[@]} -eq 0 ] && lists=(TUTORIAL PUBLISHED CURATED UNCURATED PRIVATE)
  DOC_WIN=$(newest_window "BIOMODEL: $name (")
  [ -n "$DOC_WIN" ] && return 0
  welcome_window
  local ww=$WELCOME_WIN
  act settext name=WelcomeSearch "$name"
  act idle
  local list found=""
  for list in "${lists[@]}"; do
    show_model_list "$list" || continue
    act idle
    # the search narrows the lists in the background: wait for this one to offer the model
    if list_offers "$list" "$name"; then found=$list; break; fi
  done
  [ -z "$found" ] && fail "no model named '$name' in the welcome window's lists (${lists[*]})"
  act key "name=${found}ModelsList" ENTER
  wait_progress_done 180000
  wait_window "BIOMODEL: $name (" 120000
  DOC_WIN=$WIN
}

# tree_id <window>: the model navigation tree of a document window.
tree_id() { $Q component "$1" bioModelEditorTree | $Q get id; }

# open_simulations <window> <application>: select the application's Simulations node; sets SIM_TABLE.
open_simulations() {
  local w="$1" app="$2" tree rows approw simrow
  tree=$(tree_id "$w")
  [ -z "$tree" ] && fail "no model navigation tree in window $w"
  approw=$($Q tree-rows "$w" bioModelEditorTree | python3 -c '
import json, sys
for l in sys.stdin:
    r = json.loads(l)
    if r.get("text") == sys.argv[1] and r.get("userType") == "SimulationContext":
        print(r["row"]); break
' "$app")
  [ -z "$approw" ] && fail "no application '$app' in the model"
  act expand "$tree" "$approw"
  act idle
  simrow=$($Q tree-rows "$w" bioModelEditorTree | python3 -c '
import json, sys
app = int(sys.argv[1]); depth = None
for l in sys.stdin:
    r = json.loads(l)
    if r["row"] == app: depth = r["depth"]; continue
    if depth is not None and r["row"] > app:
        if r["depth"] <= depth: break
        if r["depth"] == depth + 1 and r.get("text") == "Simulations":
            print(r["row"]); break
' "$approw")
  [ -z "$simrow" ] && fail "no Simulations node under application '$app'"
  act row "$tree" "$simrow"
  act idle
  wait_until 15000 "the simulations table in $w" $Q table "$w" SimulationsTable
  SIM_TABLE=$($Q table "$w" SimulationsTable | $Q get id)
}

# select_simulation <window> <table id> <simulation name>
select_simulation() {
  local w="$1" table="$2" sim="$3" r
  r=$("$B" findrow "$table" "$sim" --exact | $Q get row)
  { [ -z "$r" ] || [ "$r" -lt 0 ]; } && fail "no simulation '$sim' in the table"
  act trow "$table" "$r"
  act idle
  SIM_ROW=$r
}

# open_results <window> <simulation name> <budget-ms>: open a simulation's results viewer from its table, timed
# from the click to the viewer shown with its first data read; sets RESULTS_WIN.
open_results() {
  local w="$1" sim="$2" budget="${3:-10000}" button
  button=$($Q component "$w" NativeResultsButton | $Q get id)
  wait_enabled NativeResultsButton "$w" 30000
  timer_start open-results
  act click "$button" --wait newWindow --timeout 60000
  wait_progress_done 180000
  wait_window "Results for Simulation $sim" 60000
  RESULTS_WIN=$WIN
  timer_stop open-results "$budget"
}

# open_reaction_search: a new BioModel, and its reaction search (the dictionary) from the right-click menu of its
# one compartment, which fills the middle of the diagram; sets SEARCH_WIN. The right-click is at the diagram's
# centre, the one pixel gesture here: a new BioModel always draws its compartment there.
open_reaction_search() {
  welcome_window
  act click "$($Q component "$WELCOME_WIN" WelcomeBIOMODEL | $Q get id)" --wait newWindow --timeout 60000
  wait_progress_done 60000
  wait_window "BIOMODEL: BioModel" 60000
  NEW_DOC_WIN=$WIN
  local pane w h attempt out
  pane=$($Q component "$NEW_DOC_WIN" GraphPane)
  w=$(printf '%s' "$pane" | $Q get bounds.w); h=$(printf '%s' "$pane" | $Q get bounds.h)
  for attempt in 1 2 3 4 5; do
    "$B" rclick "$(printf '%s' "$pane" | $Q get id)" $((w / 2)) $((h / 2)) >/dev/null 2>&1
    sleep 1
    out=$("$B" popupitem "Search Reactions..." --wait newWindow --timeout 20000 2>&1)
    printf '%s' "$out" | grep -q '"clicked": *true' && break
    sleep 1
  done
  printf '%s' "$out" | grep -q '"clicked": *true' || fail "the diagram's menu never offered 'Search Reactions...'"
  wait_window "Create Reaction within" 20000
  SEARCH_WIN=$WIN
}

# answer_prompts <allowed buttons, |-separated> <seconds>: for a while, answer each modal prompt that offers one of
# the allowed buttons (in the order given), and fail on one that offers none. For flows that may or may not ask
# ("saved before running", "discard old results") where either is fine. Never list a button that saves a new
# edition or a copy.
answer_prompts() {
  local allowed="$1" secs="${2:-5}" deadline pick
  deadline=$(( $(now_ms) + secs * 1000 ))
  while [ "$(now_ms)" -lt "$deadline" ]; do
    pick=$($Q modal-dialogs "$SOAK_ALLOWED_DIALOGS" | python3 -c '
import json, sys
allowed = sys.argv[1].split("|")
for d in json.load(sys.stdin):
    for a in allowed:
        if a in d["buttons"]:
            print(d["id"] + "\t" + a); raise SystemExit
    print("NONE\t" + json.dumps(d)); raise SystemExit' "$allowed")
    case "$pick" in
      "") sleep 0.25 ;;
      NONE*) fail "a prompt offered none of [$allowed]: ${pick#*$'\t'}" ;;
      *) log "answering '${pick#*$'\t'}' in dialog ${pick%%$'\t'*}"
         SOAK_EXPECT_DIALOG='.*' act answer "${pick%%$'\t'*}" "${pick#*$'\t'}" ;;
    esac
  done
}

# wait_refusal <name> <feature>: the refusal dialog the step's action raised, as JSON in REFUSAL: a hard check that
# one appears within 20 s (silence is the failure), and notes on whether it names the feature and offers a sign-in.
wait_refusal() {
  local name="$1" feature="$2" deadline
  deadline=$(( $(now_ms) + 20000 )); REFUSAL=""
  while [ "$(now_ms)" -lt "$deadline" ]; do
    REFUSAL=$($Q modal-dialogs "$SOAK_ALLOWED_DIALOGS" | python3 -c '
import json, sys
d = json.load(sys.stdin)
print(json.dumps(d[0]) if d else "")')
    [ -n "$REFUSAL" ] && break
    sleep 0.25
  done
  if [ -z "$REFUSAL" ]; then
    local logged
    logged=$($Q log-since "$SOAK_MARK" | grep -E "ERROR|Exception" | tail -3 | tr '\n' ' ')
    check "ui.$name.refusal-shown" false "no dialog within 20 s; the client logged: ${logged:-nothing}"
  fi
  local msg buttons
  msg=$(printf '%s' "$REFUSAL" | $Q get message); buttons=$(printf '%s' "$REFUSAL" | $Q get buttons)
  check "ui.$name.refusal-shown" true "$msg"
  # both refusals offer the Sign in button and say what needs it (8.3.19.01's soak found the dictionary's did neither)
  if printf '%s' "$buttons" | grep -q '"Sign in"'; then check "ui.$name.offers-sign-in" true "$buttons"
  else check "ui.$name.offers-sign-in" false "no Sign in button: $buttons"; fi
  if printf '%s' "$msg" | grep -qi "$feature"; then check "ui.$name.names-the-feature" true "$msg"
  else check "ui.$name.names-the-feature" false "the message does not say it is the $feature that needs a sign-in: $msg"; fi
  act answer "$(printf '%s' "$REFUSAL" | $Q get id)" OK
}

# Run control. The soak's own model, in the signed-in person's account: a copy of the public Tutorial_FRAPbinding,
# saved once as SOAK_RUN_MODEL and reused by every later run. Its "Compartmental" simulation is a 30 s ODE run of a
# few seconds' compute.
SOAK_RUN_MODEL="${SOAK_RUN_MODEL:-desktop_soak_run_control}"
SOAK_RUN_APP="Compartmental"
SOAK_RUN_SIM="Simulation0"

# ensure_run_model: open the soak's model from the account's own models, saving it there first if this account
# has none yet; sets DOC_WIN.
ensure_run_model() {
  welcome_window
  act settext name=WelcomeSearch "$SOAK_RUN_MODEL"
  show_model_list PRIVATE || fail "no Personal > Private tab in the welcome window (signed in?)"
  if list_offers PRIVATE "$SOAK_RUN_MODEL"; then
    open_db_model "$SOAK_RUN_MODEL" PRIVATE
    return 0
  fi
  log "no '$SOAK_RUN_MODEL' in this account yet: saving a copy of Tutorial_FRAPbinding"
  open_db_model Tutorial_FRAPbinding TUTORIAL
  SOAK_EXPECT_DIALOG='.*'
  act menu "File>Save As..." "$DOC_WIN"
  expect_dialog '.*' 20000
  local field
  field=$("$B" find --type JTextField --window "$DIALOG_ID" | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(d[0]["id"] if d else "")')
  [ -n "$field" ] || fail "the Save As dialog has no name field"
  act settext "$field" "$SOAK_RUN_MODEL"
  act answer "$DIALOG_ID" Save # "Save BioModel As": Save, Cancel
  answer_prompts "OK|Continue|Yes" 5
  SOAK_EXPECT_DIALOG=""
  wait_progress_done 120000
  wait_window "BIOMODEL: $SOAK_RUN_MODEL (" 60000
  DOC_WIN=$WIN
}

# sim_status <window>: the simulation's "Running Status" cell, as the table shows it.
sim_status() { "$B" readcell "$SIM_TABLE" "$SIM_ROW" "Running Status" | $Q get value; }

# run_and_watch <window> <timeout-ms>: press Run on the selected simulation and read its status until it says
# completed, recording every status shown and when (ms after Run): RUN_STATES ("ms state" lines).
run_and_watch() {
  local w="$1" timeout="${2:-300000}" t0 last="" now st
  wait_enabled RunButton "$w" 30000
  t0=$(now_ms)
  SOAK_EXPECT_DIALOG='.*'
  act click "$($Q component "$w" RunButton | $Q get id)"
  answer_prompts "OK|Continue|Yes|Run|Save and Discard results" 3
  SOAK_EXPECT_DIALOG=""
  RUN_STATES=""
  while :; do
    now=$(( $(now_ms) - t0 ))
    st=$(sim_status)
    if [ "$st" != "$last" ]; then
      RUN_STATES="$RUN_STATES$now $st"$'\n'
      emit status "\"step\": $(jq_str "$SOAK_STEP"), \"ms\": $now, \"state\": $(jq_str "$st")"
      log "status after ${now} ms: $st"
      last=$st
    fi
    case "$st" in
      completed*) break ;;
      failed*|stopped*|aborted*) fail "the run ended '$st' after ${now} ms" ;;
    esac
    [ "$now" -gt "$timeout" ] && fail "the run was still '$st' after ${timeout} ms"
    no_unexpected_dialog
    sleep 0.25
  done
  RUN_MS=$now
}

# close_documents: close every document window (unchanged documents close without asking), leaving the welcome
# window. Scenarios call it first and last, so each starts from the same place.
close_documents() {
  local w
  for w in $($Q windows | python3 -c '
import json, sys
for l in sys.stdin:
    d = json.loads(l)
    if d.get("class") in ("DocumentWindow",):
        print(d["id"])'); do
    SOAK_EXPECT_DIALOG='.*' act menu "File>Close" "$w"
    # an edited document asks whether to save: never save from a soak
    local d
    d=$($Q modal-dialogs "$SOAK_ALLOWED_DIALOGS" | python3 -c '
import json, sys
for d in json.load(sys.stdin):
    for b in d["buttons"]:
        if b in ("No", "Don'"'"'t Save", "Discard", "Close without saving"):
            print(d["id"] + "\t" + b); raise SystemExit')
    if [ -n "$d" ]; then "$B" answer "${d%%$'\t'*}" "${d#*$'\t'}" >/dev/null; fi
  done
  no_unexpected_dialog
}

scenario_done() {
  local ms=$(( $(now_ms) - SOAK_SCENARIO_START ))
  emit scenario "\"status\": \"pass\", \"ms\": $ms"
  log "PASS (${ms} ms)"
}

SOAK_SCENARIO_START=$(now_ms)
