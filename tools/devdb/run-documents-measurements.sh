#!/usr/bin/env bash
# docs/api-v2-documents-design.md build step 1: the read-only measurements of tools/devdb/documents-measurements.sql
# on the shared Oracle database (DocumentsMeasurementsTest#measureOnTheSharedDatabase), as vcell_dev.
#
#   tools/devdb/run-documents-measurements.sh
#
# The password is read from the terminal (not echoed), handed to the one test JVM through the environment, and never
# printed or written to a file. One login attempt: a single test, no reruns (failed logins lock an Oracle account).
# Every statement is checked to be a single SELECT before connecting; the connection and transaction are read-only.
# Optional: VCELL_DEVDB_URL (default: the shared Oracle), VCELL_DEVDB_SCHEMA (default VCELL), MVN_OFFLINE=1 for mvn -o.
# The output names no user (owners by numeric key only); it is saved to vcell-server/target/documents-measurements.txt.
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

OUT="$REPO/vcell-server/target/documents-measurements.txt"
mkdir -p "$(dirname "$OUT")"

read -r -s -p "vcell_dev password: " VCELL_DEVDB_PASSWORD
echo
if [[ -z "$VCELL_DEVDB_PASSWORD" ]]; then
  echo "no password given: nothing run" >&2
  exit 1
fi
export VCELL_DEVDB_PASSWORD
export VCELL_DEVDB_DOCUMENTS=1
export VCELL_DEVDB_URL="${VCELL_DEVDB_URL:-jdbc:oracle:thin:@//vcell-oracle.cam.uchc.edu:1521/ORCLPDB1}"
export VCELL_DEVDB_USER=vcell_dev
unset VCELL_DEVDB_COUNTS VCELL_DEVDB_EVENT_VOLUME   # never run the other dev-database measurements by accident

MVN_FLAGS="--batch-mode"
if [[ "${MVN_OFFLINE:-}" == 1 ]]; then MVN_FLAGS="$MVN_FLAGS -o"; fi

echo "measuring documents (builds vcell-server with -am first; the queries may take a few minutes)..."
set +e
# shellcheck disable=SC2086
mvn $MVN_FLAGS test -pl vcell-server -am \
    -Dtest='DocumentsMeasurementsTest#measureOnTheSharedDatabase' -Dsurefire.failIfNoSpecifiedTests=false \
    -Dsurefire.rerunFailingTestsCount=0 2>&1 \
  | grep -v -i -E 'password["]?[[:space:]]*[=:][[:space:]]*[^[:space:];]' \
  | grep -E '^\[documents\]|Tests run:.*DocumentsMeasurementsTest|BUILD (SUCCESS|FAILURE)|ORA-[0-9]+|SQLException|AssertionFailed|IllegalArgument|COMPILATION ERROR' \
  | tee "$OUT"
STATUS=${PIPESTATUS[0]}
set -e
unset VCELL_DEVDB_PASSWORD

if grep -q -E 'ORA-01017|ORA-28000' "$OUT"; then
  echo "login refused (ORA-01017 wrong password, ORA-28000 locked): not retrying" >&2
fi
if ! grep -q '^\[documents\] == publication-links' "$OUT"; then
  echo "not every measurement printed (mvn exit $STATUS); see vcell-server/target/surefire-reports/" >&2
fi
echo "saved to $OUT"
exit "$STATUS"
