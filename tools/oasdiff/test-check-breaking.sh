#!/usr/bin/env bash
# Fixture test for check-breaking.sh and drop-removed-transitional.mjs (docs/api-style-guide.md §0, §6.1):
# removing a transitional operation passes only when the base already marks it deprecated: true.
# Runs in CI's api-contract job; locally: tools/oasdiff/test-check-breaking.sh
set -uo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
fx="${here}/test"
failures=0

# expect <pass|fail> <description> <base> <revision>
expect() {
  local want="$1" what="$2" got
  if "${here}/check-breaking.sh" "${fx}/$3" "${fx}/$4" > "${TMPDIR:-/tmp}/oasdiff-test.out" 2>&1; then
    got=pass
  else
    got=fail
  fi
  if [ "${got}" = "${want}" ]; then
    echo "ok   - ${what} (${got})"
  else
    echo "FAIL - ${what}: expected ${want}, got ${got}"
    sed 's/^/       /' "${TMPDIR:-/tmp}/oasdiff-test.out"
    failures=$((failures + 1))
  fi
}

expect pass "no change"                                   base-transitional.yaml            base-transitional.yaml
expect fail "transitional removed without deprecation"    base-transitional.yaml            revision-removed.yaml
expect pass "transitional removed after deprecation"      base-transitional-deprecated.yaml revision-removed.yaml
expect fail "non-transitional operation removed"          base-transitional.yaml            revision-plain-removed.yaml

if [ "${failures}" -ne 0 ]; then
  echo "${failures} case(s) failed"
  exit 1
fi
echo "all cases passed"
