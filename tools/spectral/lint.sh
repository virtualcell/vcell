#!/usr/bin/env bash
# Lints tools/openapi.yaml with the VCell Spectral ruleset and fails only on findings that are not
# in the recorded legacy baseline (docs/api-style-guide.md §4.2, §4.3).
#
#   tools/spectral/lint.sh                    # check (what CI runs)
#   tools/spectral/lint.sh --update-baseline  # rewrite baseline.txt from the current spec
#
# The baseline holds legacy /api/v1 findings only. Never add /api/v2 findings to it: new code has
# no baseline. Optional argument (after the flag, if any): a spec other than tools/openapi.yaml.
set -euo pipefail

SPECTRAL_VERSION="6.13.1"
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "${here}/../.." && pwd)"

mode="check"
if [ "${1:-}" = "--update-baseline" ]; then mode="update"; shift; fi
spec="${1:-${root}/tools/openapi.yaml}"

report="$(mktemp "${TMPDIR:-/tmp}/spectral-report.XXXXXX")"
trap 'rm -f "${report}"' EXIT

# Spectral exits 1 when it has findings; whether they count is decided below against the
# baseline, so only a missing report is treated as Spectral itself failing.
npx --yes "@stoplight/spectral-cli@${SPECTRAL_VERSION}" lint "${spec}" \
    --ruleset "${here}/vcell-api.spectral.yaml" \
    --format json --output "${report}" --quiet || true
if [ ! -s "${report}" ]; then
  echo "Spectral produced no report; see its output above." >&2
  exit 2
fi

if [ "${mode}" = "update" ]; then
  node "${here}/baseline-compare.mjs" "${report}" "${here}/baseline.txt" --update
else
  node "${here}/baseline-compare.mjs" "${report}" "${here}/baseline.txt"
fi
