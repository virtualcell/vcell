#!/usr/bin/env bash
# Writes the surefire includes file for one shard of vcell-rest's tests (ci.yml, quarkus-tests).
#
#   tools/quarkus-test-shard.sh <profiles|default> <index> <count> <includes-file>
#
#   profiles  the test classes with their own @TestProfile. Quarkus restarts the application (and its
#             Postgres, Keycloak and Artemis containers) for each profile, about 35 s, so they are
#             kept apart from the rest and spread over their own shards.
#   default   every other test class: the @QuarkusTest classes on the default profile, which share one
#             start, and the plain unit tests.
#
# Shard <index> of <count> (1-based) takes every <count>-th class of the sorted list, starting at the
# <index>-th, so the shards of a kind together hold all of its classes, each once. The classes are the
# ones surefire runs by default (Test*, *Test, *Tests, *TestCase), so no test is left out of every shard.
set -euo pipefail

kind=${1:?kind: profiles or default}
index=${2:?index, from 1}
count=${3:?count}
out=${4:?includes file}

cd "$(dirname "$0")/../vcell-rest/src/test/java"

all=$(find . -name '*.java' | sed 's|^\./||' \
        | grep -E '(^|/)(Test[^/]*|[^/]*Test|[^/]*Tests|[^/]*TestCase)\.java$' | LC_ALL=C sort)
profiled=$(grep -l '@TestProfile(' $all || true)

case "$kind" in
  profiles) classes=$profiled ;;
  default)  classes=$(LC_ALL=C comm -23 <(echo "$all") <(echo "$profiled" | LC_ALL=C sort)) ;;
  *) echo "unknown kind: $kind" >&2; exit 2 ;;
esac

echo "$classes" | awk -v i="$index" -v n="$count" 'NF && (NR - 1) % n == i - 1' > "$out"

if [ ! -s "$out" ]; then
  echo "shard $kind $index/$count has no test classes" >&2
  exit 1
fi
echo "shard $kind $index/$count: $(wc -l < "$out" | tr -d ' ') test classes"
