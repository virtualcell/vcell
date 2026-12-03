#!/usr/bin/env bash
# RELEASING.md item 4: estimate the vc_eventlog rows per minute prod's sched would write, from prod's job rows in the
# shared vc_simulationjob table (ProdEventVolumeTest#measureOnTheSharedDatabase). Read-only, as vcell_dev.
#
#   tools/devdb/run-prod-event-volume.sh                                                  # prod (REL), last 30 days
#   VCELL_DEVDB_SERVER_ID=ALPHA VCELL_DEVDB_DAYS=7 tools/devdb/run-prod-event-volume.sh   # dev, last week
#
# The password is read from the terminal (not echoed), handed to the one test JVM through the environment, and never
# printed or written to a file. One login attempt: a single test, no reruns (failed logins lock an Oracle account).
# Optional: VCELL_DEVDB_URL (default: the shared Oracle), VCELL_DEVDB_SCHEMA (default VCELL), MVN_OFFLINE=1 for mvn -o.
set -euo pipefail

REPO=$(cd "$(dirname "$0")/../.." && pwd)
cd "$REPO"

if [[ -x /usr/libexec/java_home ]]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 17)
fi
export JAVA_HOME
if ! "${JAVA_HOME:?set JAVA_HOME to a JDK 17}/bin/java" -version 2>&1 | grep -q 'version "17'; then
  echo "JAVA_HOME ($JAVA_HOME) is not a JDK 17" >&2
  exit 1
fi

OUT="$REPO/vcell-server/target/prod-event-volume.txt"
mkdir -p "$(dirname "$OUT")"

read -r -s -p "vcell_dev password: " VCELL_DEVDB_PASSWORD
echo
if [[ -z "$VCELL_DEVDB_PASSWORD" ]]; then
  echo "no password given: nothing run" >&2
  exit 1
fi
export VCELL_DEVDB_PASSWORD
export VCELL_DEVDB_EVENT_VOLUME=1
export VCELL_DEVDB_URL="${VCELL_DEVDB_URL:-jdbc:oracle:thin:@//vcell-oracle.cam.uchc.edu:1521/ORCLPDB1}"
export VCELL_DEVDB_USER=vcell_dev
export VCELL_DEVDB_SERVER_ID="${VCELL_DEVDB_SERVER_ID:-REL}"
export VCELL_DEVDB_DAYS="${VCELL_DEVDB_DAYS:-30}"
unset VCELL_DEVDB_COUNTS   # never run the other dev-database counts by accident

MVN_FLAGS="--batch-mode"
if [[ "${MVN_OFFLINE:-}" == 1 ]]; then MVN_FLAGS="$MVN_FLAGS -o"; fi

echo "measuring serverID $VCELL_DEVDB_SERVER_ID over $VCELL_DEVDB_DAYS days (builds vcell-server with -am first)..."
set +e
# shellcheck disable=SC2086
mvn $MVN_FLAGS test -pl vcell-server -am \
    -Dtest='ProdEventVolumeTest#measureOnTheSharedDatabase' -Dsurefire.failIfNoSpecifiedTests=false \
    -Dsurefire.rerunFailingTestsCount=0 2>&1 \
  | grep -v -i -E 'password["]?[[:space:]]*[=:][[:space:]]*[^[:space:];]' \
  | grep -E '^\[event-volume\]|Tests run:.*ProdEventVolumeTest|BUILD (SUCCESS|FAILURE)|ORA-[0-9]+|SQLException|AssertionFailed|IllegalArgument|COMPILATION ERROR' \
  | tee "$OUT"
STATUS=${PIPESTATUS[0]}
set -e
unset VCELL_DEVDB_PASSWORD

if grep -q -E 'ORA-01017|ORA-28000' "$OUT"; then
  echo "login refused (ORA-01017 wrong password, ORA-28000 locked): not retrying" >&2
fi
if ! grep -q '^\[event-volume\] ESTIMATE' "$OUT"; then
  echo "no estimate printed (mvn exit $STATUS); see vcell-server/target/surefire-reports/" >&2
fi
echo "saved to $OUT"
exit "$STATUS"
