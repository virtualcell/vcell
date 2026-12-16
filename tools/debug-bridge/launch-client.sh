#!/usr/bin/env bash
#
# Fast-iteration launcher for the VCell desktop client with the Swing debug
# bridge enabled — runs straight from the modules' target/classes so a
# `mvn compile -pl vcell-client -am` (or a single javac) is enough to test a
# change, no packaging step. Complements ./vcell.sh, which runs packaged jars.
#
# Classpath = each module's target/classes PREPENDED to vcell-client's
# dependency classpath, so freshly compiled classes shadow the jars from the
# last full build. Native libs / bundled JRE come from a local install4j
# install (default ~/Applications/VCell_Alpha).
#
# Usage:
#   tools/debug-bridge/launch-client.sh [options] [-- extra VCellClientMain args]
#
# Options (each also as "--opt VALUE"):
#   --port=N              debug bridge port (default 9123). Refuses a port a bridge already answers on.
#   --home=DIR|temp       the client's home (-Duser.home): its ~/.vcell, saved sign-in and log live there.
#                         "temp" makes a fresh directory. Use it to keep away from your own saved sign-in.
#   --client-name=NAME    -Dvcell.client.name, the VCell-Client header the server logs this client as
#                         (default vcell-desktop-source). A source build reports the server's version, so the
#                         name is what keeps it apart from the released desktop (vcell-desktop) in telemetry.
#                         Only vcell-desktop gets the minimum-version check (426 client-too-old); pass
#                         --client-name=vcell-desktop to test that check.
#   --switches=PRESET     the client feature switches (vcell.desktop.*, vcell.fieldViewer.enabled,
#                         vcell.fenics.enabled) as an installer sets them: all, none, or a site's values -
#                         rel|prod, alpha|dev, test|stage. Derived from the installer build itself
#                         (VCell.install4j, generate_installers.sh, serverconfig-uch.sh), not a hand list.
#   -Dkey=value           any other client JVM property; repeatable, and applied last, so it overrides
#                         a preset. Use this, not JAVA_TOOL_OPTIONS (which also reaches this script's mvn).
#   --refresh-cp          regenerate the cached dependency classpath
#   --foreground          run in the foreground instead of detaching
#
# Pre-redirect output goes to /tmp/vcell-debug-launch-<port>.out, one file per client.
#
# Environment:
#   VCELL_UI_BACKGROUND=true   macOS: run as an accessory app so the client never
#                              activates itself and never pulls you to its Space.
#                              Does not hide the window, and makes /iconify unreliable.
#
# Environment overrides:
#   VCELL_INSTALL_DIR       local install4j install (default ~/Applications/VCell_Alpha)
#   VCELL_API_HOST          server host[:port]      (default vcell-dev.cam.uchc.edu:443)
#   VCELL_SOFTWARE_VERSION  version string          (default: the SERVER's own version,
#                           read from https://<host>/api/v2/version, else /api/v0/swversion,
#                           else Alpha_Version_8.3.7_build_07)
#                           Match the SERVER's version. A mismatch is not cosmetic: a
#                           desktop newer than the server, or below the site's minimum
#                           client version (VCELL_CLIENT_MINIMUM_VERSION), does not
#                           connect at all (plan D-16, decision C); an older release
#                           gets the version notice.
#
# The client's stdout/stderr are redirected by the client itself to
# ~/.vcell/logs/vcellrun_<site>.log — read them there (or via the bridge's
# /log endpoint), not from this launcher's output.

set -eo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"
INSTALL_DIR="${VCELL_INSTALL_DIR:-$HOME/Applications/VCell_Alpha}"
API_HOST="${VCELL_API_HOST:-vcell-dev.cam.uchc.edu:443}"
# The server's own version, so the client is neither refused as too old nor refuses an older server: GET
# /api/v2/version (master-line servers), else /api/v0/swversion (older ones). The fallback is only for an unreachable
# server; keep it at a current master-line version.
server_version() {
  local v
  v="$(curl -fsS --max-time 10 "https://$API_HOST/api/v2/version" 2>/dev/null \
        | python3 -c 'import json,sys; print(json.load(sys.stdin).get("serverVersion") or "")' 2>/dev/null)" || v=""
  if [ -z "$v" ]; then
    v="$(curl -fsS --max-time 10 "https://$API_HOST/api/v0/swversion" 2>/dev/null)" || v=""
  fi
  case "$v" in
    *_Version_*_build_*) echo "$v" ;;
    *) echo "Alpha_Version_8.3.7_build_07" ;;
  esac
}
VERSION="${VCELL_SOFTWARE_VERSION:-$(server_version)}"

PORT=9123
REFRESH_CP=false
FOREGROUND=false
CLIENT_HOME=""
CLIENT_NAME="vcell-desktop-source"
SWITCHES=""
props=()
passthrough=()
need_value() { [ $# -ge 2 ] && [ -n "$2" ] || { echo "ERROR: $1 needs a value" >&2; exit 2; }; }
while [ $# -gt 0 ]; do
  case "$1" in
    --port=*)        PORT="${1#*=}" ;;
    --port)          need_value "$@"; PORT="$2"; shift ;;
    --home=*)        CLIENT_HOME="${1#*=}" ;;
    --home)          need_value "$@"; CLIENT_HOME="$2"; shift ;;
    --client-name=*) CLIENT_NAME="${1#*=}" ;;
    --client-name)   need_value "$@"; CLIENT_NAME="$2"; shift ;;
    --switches=*)    SWITCHES="${1#*=}" ;;
    --switches)      need_value "$@"; SWITCHES="$2"; shift ;;
    -D?*=*)          props+=("$1") ;;
    -D*)             echo "ERROR: $1: write JVM properties as -Dkey=value" >&2; exit 2 ;;
    --refresh-cp)    REFRESH_CP=true ;;
    --foreground)    FOREGROUND=true ;;
    --)              shift; passthrough+=("$@"); break ;;
    *)               passthrough+=("$1") ;;
  esac
  shift
done
case "$PORT" in
  ''|*[!0-9]*) echo "ERROR: --port must be a number, not '$PORT'" >&2; exit 2 ;;
esac
if curl -fsS -m 1 "http://127.0.0.1:$PORT/health" >/dev/null 2>&1; then
  echo "ERROR: a debug bridge already answers on :$PORT - pick another --port" >&2
  exit 1
fi

# JAVA_TOOL_OPTIONS reaches EVERY JVM started from this shell, this script's mvn included: a
# -Duser.home there moves ~/.m2 and the classpath step fails (DependencyResolutionException). So mvn
# never sees it; the client still does, but say so - --home and -D are the way to configure the client.
if [ -n "${JAVA_TOOL_OPTIONS:-}" ]; then
  echo "note: JAVA_TOOL_OPTIONS is set; kept from mvn, still passed to the client. Prefer --home / -Dkey=value." >&2
fi

# --- JRE: prefer the bundled install4j JRE (matches shipped runtime) --------
JAVA_BIN="$INSTALL_DIR/.install4j/jre.bundle/Contents/Home/bin/java"
if [ ! -x "$JAVA_BIN" ]; then
  JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
  echo "note: no bundled JRE under $INSTALL_DIR, using $JAVA_BIN" >&2
fi

# --- classpath: module classes first, then the dependency jars --------------
# Always first. Every other module of this repo that vcell-client depends on is found in the
# dependency classpath below and swapped for its target/classes, so a module added later (as
# vcell-api-dto and vcell-api-mapping were) can never come from a stale ~/.m2 jar again.
MODULES=(vcell-client vcell-server vcell-api)

# Under Git Bash / MSYS the java on PATH is a WINDOWS binary: it wants ';' between
# classpath entries and native C:\... paths, not the ':' and /c/... this shell uses.
# cygpath does that translation; everywhere else the POSIX form is already right.
CPSEP=":"
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) CPSEP=";" ;;
esac
winpath() {
  if [ "$CPSEP" = ";" ] && command -v cygpath >/dev/null 2>&1; then
    cygpath -w "$1"
  else
    printf '%s' "$1"
  fi
}

CP=""
for m in "${MODULES[@]}"; do
  [ -d "$REPO/$m/target/classes" ] && CP+="$(winpath "$REPO/$m/target/classes")$CPSEP"
done

if [ ! -d "$REPO/vcell-client/target/classes" ]; then
  echo "ERROR: $REPO/vcell-client/target/classes missing." >&2
  echo "Compile first, e.g.:  mvn compile -pl vcell-client -am -DskipTests" >&2
  exit 1
fi

DEP_CP_FILE="$REPO/vcell-client/target/debug-bridge-deps-cp.txt"
if $REFRESH_CP || [ ! -s "$DEP_CP_FILE" ]; then
  echo "resolving vcell-client dependency classpath (cached at $DEP_CP_FILE)..." >&2
  (cd "$REPO" && env -u JAVA_TOOL_OPTIONS -u JDK_JAVA_OPTIONS mvn -q dependency:build-classpath -pl vcell-client \
      -Dmdep.outputFile="$(winpath "$DEP_CP_FILE")")
fi
# Swap each jar of a module of this repo (.../org/vcell/<module>/<version>/<module>-<version>.jar)
# for that module's target/classes; keep everything else as it is.
IFS="$CPSEP" read -r -a dep_entries <<< "$(cat "$DEP_CP_FILE")"
module_cp="" jar_cp="" stale=()
for entry in "${dep_entries[@]}"; do
  [ -n "$entry" ] || continue
  norm="${entry//\\//}"
  if [[ "$norm" =~ /org/vcell/([^/]+)/[^/]+/([^/]+)\.jar$ ]] && [[ "${BASH_REMATCH[2]}" == "${BASH_REMATCH[1]}"-* ]] \
      && [ -f "$REPO/${BASH_REMATCH[1]}/pom.xml" ]; then
    mod="${BASH_REMATCH[1]}"
    if [ -d "$REPO/$mod/target/classes" ]; then
      case "$CPSEP$CP$module_cp" in *"$CPSEP$(winpath "$REPO/$mod/target/classes")$CPSEP"*) ;; *)
        module_cp+="$(winpath "$REPO/$mod/target/classes")$CPSEP" ;;
      esac
      continue
    fi
    stale+=("$mod")
  fi
  jar_cp+="$entry$CPSEP"
done
if [ ${#stale[@]} -gt 0 ]; then
  echo "WARNING: not compiled here, so taken from ~/.m2 (maybe stale): ${stale[*]}" >&2
  echo "         compile with: mvn compile -pl vcell-client -am -DskipTests" >&2
fi
CP+="$module_cp${jar_cp%"$CPSEP"}"

# --- feature switch presets, derived from the installer build ----------------
# install4j vmoptions:  -D<property>=${compiler:<var>Enabled}       (VCell.install4j)
# installer build:      -e compiler_<var>Enabled="$<SITE CONFIG KEY>" (generate_installers.sh)
# site config:          <SITE CONFIG KEY>=true|false                 (serverconfig-uch.sh <site>)
switch_props() { # switch_props all|none|<site> -> -Dprop=value lines
  local preset="$1" site="" i4j="$REPO/docker/build/installers/VCell.install4j"
  local gen="$REPO/docker/swarm/generate_installers.sh" cfgsh="$REPO/docker/swarm/serverconfig-uch.sh"
  case "$preset" in
    all|none) ;;
    rel|prod) site=rel ;;
    alpha|dev) site=alpha ;;
    test|stage) site=test ;;
    *) echo "ERROR: --switches must be all, none, rel|prod, alpha|dev or test|stage, not '$preset'" >&2; return 2 ;;
  esac
  local gates cfg=""
  gates="$(grep -o -- '-D[A-Za-z0-9.]*=\${compiler:[A-Za-z0-9]*Enabled}' "$i4j" | sort -u \
           | sed -E 's/^-D([^=]*)=\$\{compiler:([^}]*)\}$/\1 \2/')"
  [ -n "$gates" ] || { echo "ERROR: no feature gates found in $i4j" >&2; return 1; }
  if [ -n "$site" ]; then
    cfg="$(mktemp)"
    if ! bash "$cfgsh" "$site" ns tag 0 0 "$cfg" >/dev/null 2>&1; then
      echo "ERROR: $cfgsh $site failed" >&2; rm -f "$cfg"; return 1
    fi
  fi
  local prop var key val
  while read -r prop var; do
    case "$preset" in
      all)  val=true ;;
      none) val=false ;;
      *)
        key="$(grep -o -- "compiler_${var}=\"\\\$[A-Z0-9_]*\"" "$gen" | head -1 | sed -E 's/.*\$([A-Z0-9_]+)"$/\1/')"
        val="$(grep -E "^${key}=" "$cfg" | head -1 | cut -d= -f2-)"
        if [ -z "$key" ] || [ -z "$val" ]; then
          echo "ERROR: cannot derive $prop for site $site (compiler var $var, config key '${key}')" >&2
          rm -f "$cfg"; return 1
        fi ;;
    esac
    echo "-D$prop=$val"
  done <<< "$gates"
  [ -z "$cfg" ] || rm -f "$cfg"
}

# --- JVM options mirrored from the install4j launcher ------------------------
vmopts=(
  --add-exports java.desktop/sun.awt.image=ALL-UNNAMED
  --add-exports java.desktop/sun.font=ALL-UNNAMED   # font fallback for a chosen font family (VCellFonts)
  --add-opens java.base/java.nio=ALL-UNNAMED        # Apache Arrow, /api/v2 bulk arrays (FM-16)
  "-Dvcell.installDir=$(winpath "$INSTALL_DIR")"
  -Dvcell.autoflushlog=true
  "-Dvcell.softwareVersion=$VERSION"
  "-Dvcell.serverHost=$API_HOST"
  -Dvcell.serverPrefix.v0=/api/v0
  -Dvcell.serverPrefix.v1=/api/v1
  -Dvcell.onlineResourcesURL=http://vcell.org
  -Dvcell.bioformatsJarFileName=vcell-bioformats-0.0.9-jar-with-dependencies.jar
  -Dvcell.bioformatsJarDownloadURL=http://vcell.org/webstart/vcell-bioformats-0.0.9-jar-with-dependencies.jar
  -Dvcell.debugBridge=true
  "-Dvcell.debugBridge.port=$PORT"
)

if [ -n "$SWITCHES" ]; then
  switch_lines="$(switch_props "$SWITCHES")" || exit 1
  while IFS= read -r line; do vmopts+=("$line"); done <<< "$switch_lines"
  echo "switches ($SWITCHES): $(echo "$switch_lines" | sed 's/^-D//' | tr '\n' ' ')" >&2
fi
vmopts+=("-Dvcell.client.name=$CLIENT_NAME")
if [ -n "$CLIENT_HOME" ]; then
  if [ "$CLIENT_HOME" = temp ]; then
    CLIENT_HOME="$(mktemp -d "${TMPDIR:-/tmp}/vcell-home-$PORT.XXXXXX")"
  fi
  mkdir -p "$CLIENT_HOME"
  CLIENT_HOME="$(cd "$CLIENT_HOME" && pwd)"
  vmopts+=("-Duser.home=$(winpath "$CLIENT_HOME")")
fi
# last, so an explicit -D overrides a preset or a default above (the JVM keeps the last of a repeated -D)
vmopts+=(${props[@]+"${props[@]}"})
LAUNCH_OUT="/tmp/vcell-debug-launch-$PORT.out"

# --- optional: stop the client stealing focus while a script drives it -------
# On macOS an ordinary app ACTIVATES itself on launch and whenever a modal dialog opens,
# and activating pulls the whole desktop to whichever Space that window is on. As an
# "accessory" app it has no Dock icon, no menu bar, and never becomes the active
# application, so it cannot drag you to its Space. Verified: with this set, the frontmost
# application stayed whatever it was through a full scripted tutorial run, dialogs and
# all, and every step still worked - the verbs here go through the model, not real input.
#
# What it does NOT do: it does not hide the window. The window still renders wherever it
# is. Worth knowing, because /iconify then LIES - Frame.setExtendedState reports ICONIFIED
# and the bridge repeats it, but with no Dock icon there is nowhere for the window to
# minimise to and it stays on screen. To get it out of sight, drag it to another Space
# once (it will stay there, since it never activates) or move it with `bridge.sh wbounds`.
#
# Off by default: it also removes the menu bar, so use it for scripted runs, not for
# driving the client by hand.
if [ "${VCELL_UI_BACKGROUND:-false}" = "true" ]; then
  vmopts+=( -Dapple.awt.UIElement=true )
  echo "background mode: accessory app (no Dock icon, will not steal your Space)" >&2
fi

echo "VCell client (target/classes): host=$API_HOST version=$VERSION client=$CLIENT_NAME bridge=:$PORT" >&2
echo "client log: ${CLIENT_HOME:-$HOME}/.vcell/logs/vcellrun_<site>.log (or: bridge.sh -p $PORT log)" >&2

if $FOREGROUND; then
  exec "$JAVA_BIN" "${vmopts[@]}" -cp "$CP" cbit.vcell.client.VCellClientMain \
    --api-host="$API_HOST" ${passthrough[@]+"${passthrough[@]}"}
fi

nohup "$JAVA_BIN" "${vmopts[@]}" -cp "$CP" cbit.vcell.client.VCellClientMain \
  --api-host="$API_HOST" ${passthrough[@]+"${passthrough[@]}"} \
  >"$LAUNCH_OUT" 2>&1 &
PID=$!
echo "launched pid=$PID (pre-redirect output: $LAUNCH_OUT)" >&2

# --- wait for the bridge to come up ------------------------------------------
for _ in $(seq 1 90); do
  if curl -fsS -m 1 "http://127.0.0.1:$PORT/health" >/dev/null 2>&1; then
    echo "bridge up: http://127.0.0.1:$PORT (try: tools/debug-bridge/bridge.sh -p $PORT windows --compact)" >&2
    exit 0
  fi
  if ! kill -0 "$PID" 2>/dev/null; then
    echo "ERROR: client exited during startup; see $LAUNCH_OUT" >&2
    exit 1
  fi
  sleep 1
done
echo "ERROR: bridge did not answer on :$PORT within 90s (client pid=$PID still running)" >&2
exit 1
