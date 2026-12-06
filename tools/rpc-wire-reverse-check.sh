#!/usr/bin/env bash
#
# RPC wire compatibility, strong tier: the REVERSE check (docs/rpc-wire-compatibility.md).
#
# Can a desktop from the baseline release read what the current server writes? This script
#   1. has the CURRENT code serialize every golden-sample case (RpcWireSamplesTest#writeCurrentSamples);
#   2. builds the BASELINE release's vcell-util/vcell-math/vcell-core/vcell-api-types jars from its tag
#      (or takes them from RPC_WIRE_BASELINE_JARS, e.g. a CI cache);
#   3. compiles the JDK-only reader (RpcWireDescriber + RpcWireReverseCheck) against those jars and runs it in a
#      JVM whose classpath holds nothing else, over the current bytes, comparing what the baseline reads with the
#      committed description of what the baseline read from its own bytes.
#
# Usage: tools/rpc-wire-reverse-check.sh [baseline-ref]
#   baseline-ref  defaults to the one line of vcell-server/src/test/resources/rpc-wire/baseline-ref
# Environment:
#   RPC_WIRE_WORK           working directory (default: a fresh temporary directory)
#   RPC_WIRE_BASELINE_JARS  a directory of baseline jars to use instead of building them; when it is set but
#                           empty or missing, the built jars are copied there (so CI can cache them)
#   RPC_WIRE_CURRENT_SAMPLES  a directory of samples already written by the current code (skips step 1)
#   MVN                     the Maven command (default: mvn)
set -euo pipefail

ROOT=$(git rev-parse --show-toplevel)
SAMPLES="$ROOT/vcell-server/src/test/resources/rpc-wire/samples"
READER_SRC="$ROOT/vcell-server/src/test/java/cbit/vcell/message/rpcwire"
MVN=${MVN:-mvn}
REF=${1:-$(grep -v '^[[:space:]]*#' "$ROOT/vcell-server/src/test/resources/rpc-wire/baseline-ref" | grep -v '^[[:space:]]*$' | head -1)}
WORK=${RPC_WIRE_WORK:-$(mktemp -d "${TMPDIR:-/tmp}/rpc-wire-reverse.XXXXXX")}
mkdir -p "$WORK"
echo "RPC wire reverse check: baseline ref '$REF', working directory $WORK"

# ---- 1. the current code writes the samples
CURRENT=${RPC_WIRE_CURRENT_SAMPLES:-$WORK/current}
if [ -z "${RPC_WIRE_CURRENT_SAMPLES:-}" ]; then
  echo "== writing the samples with the current code"
  (cd "$ROOT" && $MVN --batch-mode -q test -pl vcell-server -am -Dgroups=Fast -Dtest='RpcWireSamplesTest#writeCurrentSamples' \
      -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.dependency.analyze.skip=true -Drpc.wire.samples.out="$CURRENT")
fi
ls "$CURRENT"/*.ser > /dev/null

# ---- 2. the baseline jars
JARS=${RPC_WIRE_BASELINE_JARS:-$WORK/baseline-jars}
if [ -n "$(ls "$JARS"/*.jar 2>/dev/null)" ]; then
  echo "== using the baseline jars in $JARS"
else
  echo "== building the baseline jars from '$REF'"
  SRC="$WORK/baseline-src"
  # a branch or tag is taken from origin (a local branch may be stale); a commit id may be local only
  if git -C "$ROOT" fetch -q --depth=1 origin "$REF" 2> /dev/null; then
    SHA=$(git -C "$ROOT" rev-parse FETCH_HEAD)
  else
    SHA=$(git -C "$ROOT" rev-parse --verify "$REF^{commit}")
  fi
  echo "   baseline commit $SHA"
  git -C "$ROOT" worktree add -q --detach "$SRC" "$SHA"
  trap 'git -C "$ROOT" worktree remove --force "$SRC" 2>/dev/null || true' EXIT
  # package, never install: the baseline's jars must not replace the current ones in ~/.m2
  (cd "$SRC" && $MVN --batch-mode -q package dependency:copy-dependencies -pl vcell-api-types -am \
      -Dmaven.test.skip=true -Dmaven.dependency.analyze.skip=true)
  mkdir -p "$JARS"
  cp "$SRC"/vcell-api-types/target/maven-jars/*.jar "$JARS"/
  cp "$SRC"/vcell-api-types/target/vcell-api-types-*.jar "$JARS"/
  # the reactor siblings: copy-dependencies may have copied them already, but take the packaged jars to be sure
  for m in vcell-util vcell-math vcell-core; do
    cp "$SRC/$m"/target/"$m"-*.jar "$JARS"/
  done
  rm -f "$JARS"/*-tests.jar "$JARS"/*-sources.jar
  echo "$SHA" > "$JARS/BASELINE_COMMIT"
fi

# ---- 3. the JDK-only reader, on the baseline classpath only
READER="$WORK/reader"
mkdir -p "$READER"
javac -nowarn -d "$READER" -cp "$JARS/*" "$READER_SRC/RpcWireDescriber.java" "$READER_SRC/RpcWireReverseCheck.java"
echo "== reading the current samples with the baseline classes"
java -cp "$READER:$JARS/*" cbit.vcell.message.rpcwire.RpcWireReverseCheck "$CURRENT" "$SAMPLES"
