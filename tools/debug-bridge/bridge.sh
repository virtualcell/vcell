#!/usr/bin/env bash
#
# CLI for the Swing debug bridge (vcell-client/src/main/java/org/vcell/client/debug).
# Thin curl wrapper with URL-encoding, jq pretty-printing when available, and
# meaningful exit codes for `wait` / `assert` so scenarios can be plain shell.
#
# Usage: bridge.sh [-p PORT] <command> [args]   (or BRIDGE_PORT=N bridge.sh ...)
#
# Observe:
#   health | session | idle
#   windows [--compact]
#   tree [depth] [--window W] [--compact] [--showing|--all]
#                               --compact: one line per showing node that is a control or has a
#                               name or text (--all adds hidden ones). Use it with --window.
#   menus [window]
#   find    [--type T] [--name N] [--text T] [--contains S] [--matches REGEX]
#           [--window W] [--limit N] [--compact] [--showing]
#   A window W (also --within) is an id (c20), an index, front, newest, or a title (exact,
#   else a fragment; several matching windows are all searched).
#   props   <selector>          listeners <selector>
#   findrow <selector> <text> [--exact]   row number by displayed text (searches the WHOLE
#                                         model, unlike tree's 25-row/100-row dump cap)
#   findrow <selector> --apptype SPRINGSALAD   find an application by its type, not its
#                                         name or position - both of which vary per model
#   readcell <selector> <row> <col>       one cell's DISPLAYED text, with no row cap -
#                                         row -1 is the last row, which is where a
#                                         simulation's steady state lives
#   findcol <selector> <header>           column number by header text; these editor tables
#                                         carry one model value per column, so a script that
#                                         names a column by index breaks on a reorder
#   shot [window]               log [lines]      (shot takes ?scale/name/dir via replay)
#   dialogs [--compact]         open dialogs: id, title, message text and buttons
#   sysprop [key [value]] [--clear]   read or set a feature switch in the RUNNING client (old
#                                 value reported); only vcell.desktop.*, vcell.fieldViewer.enabled,
#                                 vcell.fenics.enabled. No key: the allowed ones that are set
#   focusorder [window]         the window's TAB ORDER, audited in one call: controls Tab
#                                 never reaches, steps out of reading order, stops on hidden
#                                 or nameless components. Run it on every screen you test.
# Act (each reply lists newWindows, closedWindows and exceptions; every act also takes
#      --wait newWindow|windowClosed [--timeout MS] and --settle MS):
#   click <selector>            rclick <selector> [x y]
#   clickat <selector> <x> <y>  click at a point of a component, in its own pixels
#   moveto <selector> <x> <y>   move the mouse there (hover effects), the real cursor left alone
#   settext <selector> <text> [--enter]
#   key <selector|focus> <KEY>  send a key inside the client (never a real keystroke):
#                                 ENTER, ESCAPE, SPACE, DOWN, "shift TAB", "ctrl F" ...
#   combo   <selector> <item>     choose a drop-down item by its LABEL, not its index
#   slider  <selector> <value>  move a slider - an integer, or min/max, or -1 for the
#                                 end, the same convention readcell uses for last row
#   list    <selector> <a,b,c>   select list items by LABEL (comma-separated = multi-select);
#                                 an item drawn in parts (name over details) matches on one part;
#                                 on a list of check boxes it TICKS them
#   check   <selector> <a,b,c> [--uncheck]   tick (or untick) items of a check-box list
#   choosefile <selector> <path>  answer a file dialog through the chooser's own model
#   trows <selector> <lo-hi>    select a range of table rows - what ctrl+A means,
#                                 said as a range (open-ended as <lo->)
#   popupitem "A>B>C"          click an item in an OPEN pop-up menu by path - walks
#                                 the menu MODEL, so submenus need not be showing
#   pixelrange <selector> <lo> <hi>  threshold by pixel INTENSITY on the geometry
#                                 editor's histogram - what a drag across it means
#                                 (its visible text field is the hidden 'go to folder' one)
#   setcell <selector> <row> <col> <value>   commit a value through the table's own model
#                                         (what the cell editor calls on Enter)
#   answer <dialog> <button>    press a button in ONE dialog: dialog = id (c23) or its title;
#                                 two open dialogs with an OK each are told apart
#   errordialog [message]       open VCell's error dialog that offers to send an error report (a test
#                                 exception); NOTHING is sent unless its Yes is then pressed (answer)
# An act that opens a modal dialog and waits in it (a vetoed edit's error) returns at once
# with "pending":true and the dialog in "blockedBy"; answer it, and the act finishes.
#   tab <selector> <index>      row <selector> <row>     rrow <selector> <row>
#   expand <selector> <row> [true|false]                 drow <selector> <row>
#   trow <selector> <row> [col]   dtrow <selector> <row> [col]   rtrow <selector> <row> [col]
#   menu "<Menu>Item[>Sub]" [window]   window: as W above
#   highlight <selector> [ms]
#   glide <selector> [ms]       move the real cursor there (for a watched replay)
#   rbclick <selector> [glideMs] [row]  native press/release; unlike click it IS recordable
#   iconify <selector> [true|false]   minimize/restore a window; reports what the OS did
#   wbounds <selector> x y w h       move/resize a window
# Record / replay:
#   record start [file] [--no-bridge-actions] | stop [file] | status
#            (flushed to disk each step; bridge-driven actions are recorded too unless
#             --no-bridge-actions, so do scripted SETUP before starting the recording)
#   replay <script.json> [--driver semantic|robot] [--speed N] [--max-delay MS]
#                        [--from N] [--to N] [--shots DIR] [--shot-scale F]
# Synchronize / assert (exit 0 on success, 1 on failure). Act, then wait - never sleep:
#   wait   [find opts] [--state showing|enabled|gone] [--timeout MS] [--interval MS]
#          [--new-window [--since N]]   a window shown after N (an act's reply gives "since")
#          [--session signedIn|signedOut|connected|offline]
#   assert [find opts] [--gone]
#
# A <selector> is one of:
#   name=SearchButton[N]  by Component name (best); showing match wins, [N] disambiguates
#   c42                   stable component id from /tree
#   0/3/2                 positional node path (brittle)

set -eo pipefail

PORT="${BRIDGE_PORT:-9123}"
if [ "${1:-}" = "-p" ]; then
  PORT="$2"
  shift 2
fi
BASE="http://127.0.0.1:$PORT"
FAIL_FLAG=--fail-with-body
curl --help all 2>/dev/null | grep -q -- --fail-with-body || FAIL_FLAG=-f

pretty() {
  if command -v jq >/dev/null 2>&1; then jq .; else cat; echo; fi
}

get() { # get <endpoint> [--data-urlencode k=v ...]
  local ep="$1"
  shift
  # --fail-with-body: a 400 says WHICH parameter was wrong; plain -f would swallow that (curl < 7.76 lacks it)
  curl $FAIL_FLAG -sS -G "$BASE/$ep" "$@" ${ACT_ARGS[@]+"${ACT_ARGS[@]}"}
}

# Build curl query args from shared find/wait selector options; leftover
# options are placed in EXTRA_OPTS for the caller.
FIND_ARGS=()
EXTRA_OPTS=()
parse_find_opts() {
  FIND_ARGS=()
  EXTRA_OPTS=()
  while [ $# -gt 0 ]; do
    case "$1" in
      --type)     FIND_ARGS+=(--data-urlencode "type=$2"); shift 2 ;;
      --name)     FIND_ARGS+=(--data-urlencode "name=$2"); shift 2 ;;
      --text)     FIND_ARGS+=(--data-urlencode "text=$2"); shift 2 ;;
      --contains) FIND_ARGS+=(--data-urlencode "textContains=$2"); shift 2 ;;
      --limit)    FIND_ARGS+=(--data-urlencode "limit=$2"); shift 2 ;;
      --matches)  FIND_ARGS+=(--data-urlencode "textMatches=$2"); shift 2 ;;
      --window|--within) FIND_ARGS+=(--data-urlencode "window=$2"); shift 2 ;;
      *)          EXTRA_OPTS+=("$1"); shift ;;
    esac
  done
}

cmd="${1:-help}"
shift || true

# Options every acting command takes, wherever they appear: they become the endpoint's
# wait / timeoutMs / settleMs parameters.
ACT_ARGS=()
case "$cmd" in
  click|rclick|clickat|moveto|settext|key|combo|slider|list|check|choosefile|trows|popupitem|\
  pixelrange|setcell|tab|row|expand|drow|trow|dtrow|rtrow|rrow|menu|rbclick|iconify|wbounds|errordialog)
    rest=()
    while [ $# -gt 0 ]; do
      case "$1" in
        --wait)    ACT_ARGS+=(--data-urlencode "wait=$2"); shift 2 ;;
        --timeout) ACT_ARGS+=(--data-urlencode "timeoutMs=$2"); shift 2 ;;
        --settle)  ACT_ARGS+=(--data-urlencode "settleMs=$2"); shift 2 ;;
        *)         rest+=("$1"); shift ;;
      esac
    done
    set -- ${rest[@]+"${rest[@]}"}
    ;;
esac

case "$cmd" in
  health)    get health; echo ;;
  session)   get session | pretty ;;
  dialogs)
    if [ "${1:-}" = "--compact" ]; then get dialogs --data-urlencode "compact=1"; else get dialogs | pretty; fi ;;
  answer)    get answer --data-urlencode "dialog=$1" --data-urlencode "button=$2" | pretty ;;
  errordialog) get errorReportDialog ${1:+--data-urlencode "message=$1"} | pretty ;;
  sysprop)
    if [ $# -eq 0 ]; then get sysprop | pretty
    elif [ "${2:-}" = "--clear" ]; then get sysprop --data-urlencode "key=$1" --data-urlencode "clear=true" | pretty
    elif [ $# -ge 2 ]; then get sysprop --data-urlencode "key=$1" --data-urlencode "value=$2" | pretty
    else get sysprop --data-urlencode "key=$1" | pretty; fi ;;
  windows)
    if [ "${1:-}" = "--compact" ]; then get windows --data-urlencode "compact=1"; else get windows | pretty; fi ;;
  tree)
    TREE_ARGS=() compact=false
    while [ $# -gt 0 ]; do
      case "$1" in
        --window|--within) TREE_ARGS+=(--data-urlencode "window=$2"); shift 2 ;;
        --compact) compact=true; TREE_ARGS+=(--data-urlencode "compact=1"); shift ;;
        --showing) TREE_ARGS+=(--data-urlencode "showing=1"); shift ;;
        --all)     TREE_ARGS+=(--data-urlencode "showing=0"); shift ;;
        *)         TREE_ARGS+=(--data-urlencode "depth=$1"); shift ;;
      esac
    done
    if $compact; then get tree ${TREE_ARGS[@]+"${TREE_ARGS[@]}"}; else get tree ${TREE_ARGS[@]+"${TREE_ARGS[@]}"} | pretty; fi
    ;;
  menus)     get menus ${1:+--data-urlencode "window=$1"} | pretty ;;
  idle)      get idle | pretty ;;
  log)       get log --data-urlencode "lines=${1:-200}" ;;
  shot)      get screenshot ${1:+--data-urlencode "window=$1"} | pretty ;;

  find)
    parse_find_opts "$@"
    compact=false
    for opt in ${EXTRA_OPTS[@]+"${EXTRA_OPTS[@]}"}; do
      case "$opt" in
        --compact) compact=true; FIND_ARGS+=(--data-urlencode "compact=1") ;;
        --showing) FIND_ARGS+=(--data-urlencode "showing=1") ;;
        *) echo "find: unknown option $opt" >&2; exit 2 ;;
      esac
    done
    if $compact; then get find "${FIND_ARGS[@]}"; else get find "${FIND_ARGS[@]}" | pretty; fi
    ;;

  wait)
    parse_find_opts "$@"
    state=showing timeout=10000 interval=250
    set -- ${EXTRA_OPTS[@]+"${EXTRA_OPTS[@]}"}
    while [ $# -gt 0 ]; do
      case "$1" in
        --state)      state="$2"; shift 2 ;;
        --timeout)    timeout="$2"; shift 2 ;;
        --interval)   interval="$2"; shift 2 ;;
        --new-window) FIND_ARGS+=(--data-urlencode "newWindow=1"); shift ;;
        --since)      FIND_ARGS+=(--data-urlencode "since=$2"); shift 2 ;;
        --session)    FIND_ARGS+=(--data-urlencode "session=$2"); shift 2 ;;
        *) echo "wait: unknown option $1" >&2; exit 2 ;;
      esac
    done
    out="$(get waitFor ${FIND_ARGS[@]+"${FIND_ARGS[@]}"} \
      --data-urlencode "state=$state" \
      --data-urlencode "timeoutMs=$timeout" \
      --data-urlencode "intervalMs=$interval")" || { echo "$out" >&2; exit 2; }
    echo "$out" | pretty
    echo "$out" | grep -q '"satisfied":true'
    ;;

  assert)
    parse_find_opts "$@"
    gone=false
    for opt in ${EXTRA_OPTS[@]+"${EXTRA_OPTS[@]}"}; do
      [ "$opt" = "--gone" ] && gone=true
    done
    out="$(get find "${FIND_ARGS[@]}")" || { echo "$out" >&2; exit 2; }
    if [ "$out" = "[]" ]; then present=false; else present=true; fi
    if [ "$present" != "$gone" ]; then
      echo "$out" | pretty
      exit 0
    fi
    if [ "$gone" = true ]; then expected="no matches"; else expected="at least one match"; fi
    echo "ASSERT FAILED: expected $expected, got: $out" >&2
    exit 1
    ;;

  click)     get click --data-urlencode "path=$1" | pretty ;;
  rclick)    get rightClick --data-urlencode "path=$1" ${2:+--data-urlencode "x=$2"} ${3:+--data-urlencode "y=$3"} | pretty ;;
  clickat)   get clickAt --data-urlencode "path=$1" --data-urlencode "x=$2" --data-urlencode "y=$3" | pretty ;;
  moveto)    get moveTo --data-urlencode "path=$1" --data-urlencode "x=$2" --data-urlencode "y=$3" | pretty ;;
  settext)
    sel="$1" text="$2"
    enter=false
    [ "${3:-}" = "--enter" ] && enter=true
    get setText --data-urlencode "path=$sel" --data-urlencode "text=$text" \
      --data-urlencode "enter=$enter" | pretty
    ;;
  tab)
    # a numeric arg is an index, anything else is the tab's title (preferred: durable)
    if [ "${2:-}" -eq "${2:-}" ] 2>/dev/null; then k=index; else k=title; fi
    get selectTab --data-urlencode "path=$1" --data-urlencode "$k=$2" | pretty ;;
  focusorder) get focusOrder ${1:+--data-urlencode "window=$1"} | pretty ;;
  key)       get key --data-urlencode "path=$1" --data-urlencode "key=$2" | pretty ;;
  row)       get selectTreeRow --data-urlencode "path=$1" --data-urlencode "row=$2" | pretty ;;
  expand)    get expandTreeRow --data-urlencode "path=$1" --data-urlencode "row=$2" \
               --data-urlencode "expand=${3:-true}" | pretty ;;
  drow)      get doubleClickTreeRow --data-urlencode "path=$1" --data-urlencode "row=$2" | pretty ;;
  trow)      get selectTableRow --data-urlencode "path=$1" --data-urlencode "row=$2" \
               ${3:+--data-urlencode "column=$3"} | pretty ;;
  dtrow)     get doubleClickTableRow --data-urlencode "path=$1" --data-urlencode "row=$2" \
               ${3:+--data-urlencode "column=$3"} | pretty ;;
  rtrow)     get rightClickTableRow --data-urlencode "path=$1" --data-urlencode "row=$2" \
               ${3:+--data-urlencode "column=$3"} | pretty ;;
  rrow)      get rightClickTreeRow --data-urlencode "path=$1" --data-urlencode "row=$2" | pretty ;;
  menu)      get menu --data-urlencode "path=$1" ${2:+--data-urlencode "window=$2"} | pretty ;;
  findrow)
    SEL="$1"; TXT="${2:-}"
    case "${2:-}" in
      --apptype) get findRow --data-urlencode "path=$1" --data-urlencode "appType=$3" | pretty ;;
      *)
        # findrow <selector> <text> [--exact] [--in <column header>]
        key=contains; incol=""
        shift 2
        while [ $# -gt 0 ]; do
          case "$1" in
            --exact) key=text ;;
            --in)    shift; incol="$1" ;;
          esac
          shift
        done
        get findRow --data-urlencode "path=$SEL" --data-urlencode "$key=$TXT" \
            ${incol:+--data-urlencode "inColumn=$incol"} | pretty ;;
    esac
    ;;
  findcol)   get findColumn --data-urlencode "path=$1" --data-urlencode "header=$2" | pretty ;;
  readcell)  # readcell <selector> <row> <column-header|index>   (row -1 = last row)
    if [ "${3:-}" -eq "${3:-}" ] 2>/dev/null; then k=column; else k=columnName; fi
    get readCell --data-urlencode "path=$1" --data-urlencode "row=$2" \
        --data-urlencode "$k=$3" | pretty ;;
  combo)     get selectCombo --data-urlencode "path=$1" --data-urlencode "item=$2" | pretty ;;
  slider)    get setSlider --data-urlencode "path=$1" --data-urlencode "value=$2" | pretty ;;
  list)      get selectList --data-urlencode "path=$1" --data-urlencode "items=$2" | pretty ;;
  check)     checked=true; [ "${3:-}" = "--uncheck" ] && checked=false
             get checkList --data-urlencode "path=$1" --data-urlencode "items=$2" \
               --data-urlencode "checked=$checked" | pretty ;;
  choosefile) get chooseFile --data-urlencode "path=$1" --data-urlencode "file=$2" | pretty ;;
  pixelrange) get selectPixelRange --data-urlencode "path=$1" --data-urlencode "low=$2" \
                  --data-urlencode "high=$3" | pretty ;;
  popupitem) get popupItem --data-urlencode "item=$1" | pretty ;;
  trows)     get selectTableRange --data-urlencode "path=$1" --data-urlencode "range=$2" | pretty ;;
  setcell)   get setCell --data-urlencode "path=$1" --data-urlencode "row=$2" \
               --data-urlencode "column=$3" --data-urlencode "value=$4" | pretty ;;
  props)     get props --data-urlencode "path=$1" | pretty ;;
  listeners) get listeners --data-urlencode "path=$1" | pretty ;;
  highlight) get highlight --data-urlencode "path=$1" --data-urlencode "ms=${2:-2000}" | pretty ;;
  glide)     get glide --data-urlencode "path=$1" --data-urlencode "ms=${2:-600}" | pretty ;;
  rbclick)   get robotClick --data-urlencode "path=$1" --data-urlencode "glideMs=${2:-0}" \
               ${3:+--data-urlencode "row=$3"} | pretty ;;

  record)
    action="${1:-status}"
    case "$action" in
      status) get record --data-urlencode "action=status" | pretty ;;
      start)
        # record start [file] [--no-bridge-actions]
        cb=true
        for a in "$@"; do [ "$a" = "--no-bridge-actions" ] && cb=false; done
        f="$2"; [ "$f" = "--no-bridge-actions" ] && f=""
        get record --data-urlencode "action=start" --data-urlencode "captureBridgeActions=$cb" \
          ${f:+--data-urlencode "file=$f"} | pretty ;;
      stop)  get record --data-urlencode "action=stop" ${2:+--data-urlencode "file=$2"} | pretty ;;
      *) echo "record: expected start, stop or status" >&2; exit 2 ;;
    esac
    ;;

  replay)
    script="$1"
    shift || true
    PY=""
    for candidate in python3 python py; do
      if command -v "$candidate" >/dev/null 2>&1; then PY="$candidate"; break; fi
    done
    [ -n "$PY" ] || { echo "replay: need python3 on PATH" >&2; exit 2; }
    "$PY" "$(dirname "$0")/replay.py" "$script" --port "$PORT" "$@"
    ;;
  iconify)   get iconify --data-urlencode "path=$1" --data-urlencode "iconified=${2:-true}" | pretty ;;
  wbounds)   get windowBounds --data-urlencode "path=$1" --data-urlencode "x=$2" --data-urlencode "y=$3" --data-urlencode "w=$4" --data-urlencode "h=$5" | pretty ;;

  help|*)
    sed -n '2,/^set -eo pipefail/p' "$0" | grep '^#' | sed 's/^# \{0,1\}//'
    [ "$cmd" = help ] || exit 2
    ;;
esac
