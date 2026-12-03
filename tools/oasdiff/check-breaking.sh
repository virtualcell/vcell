#!/usr/bin/env bash
# Fails when <revision-spec> makes a breaking change to <base-spec> (docs/api-style-guide.md §6.1,
# D-15). Uses a pinned oasdiff release, downloaded and checksum-verified on first use.
#
#   tools/oasdiff/check-breaking.sh <base-spec> [<revision-spec>]   # revision defaults to tools/openapi.yaml
#
# e.g. against master:  git show origin/master:tools/openapi.yaml > /tmp/base.yaml
#                       tools/oasdiff/check-breaking.sh /tmp/base.yaml
#
# severity-levels.txt adjusts oasdiff's defaults to the guide (the file format allows no comments):
#   response-optional-property-removed ERR   - §6.1: removing a response field is a break. oasdiff
#       calls it info, and SmallRye marks almost no record field `required`, so without this a
#       removed field would pass.
#   response-property-enum-value-added WARN  - §6.1: new enum values are allowed (clients must
#       tolerate unknown ones). oasdiff calls it error.
set -euo pipefail

OASDIFF_VERSION="1.35.0"
# sha256 from the release's checksums.txt
SHA256_linux_amd64="a8023002fcb2eaa7f5758148a9303cb63d33b939886df312268bc0fc7b939140"
SHA256_darwin_all="964ad2c0331768c4515fc49779827094bc89a65b1d309dac28886d1c3faf305c"

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "${here}/../.." && pwd)"

if [ $# -lt 1 ]; then
  echo "usage: $0 <base-spec> [<revision-spec>]" >&2
  exit 2
fi
base_spec="$1"
revision_spec="${2:-${root}/tools/openapi.yaml}"

case "$(uname -s)-$(uname -m)" in
  Linux-x86_64)  platform="linux_amd64"; sha256="${SHA256_linux_amd64}" ;;
  Darwin-*)      platform="darwin_all";  sha256="${SHA256_darwin_all}" ;;
  *) echo "no pinned oasdiff build for $(uname -s)-$(uname -m)" >&2; exit 2 ;;
esac

cache="${OASDIFF_CACHE:-${HOME}/.cache/vcell-oasdiff}/${OASDIFF_VERSION}-${platform}"
oasdiff="${cache}/oasdiff"
if [ ! -x "${oasdiff}" ]; then
  mkdir -p "${cache}"
  archive="${cache}/oasdiff.tar.gz"
  curl -fsSL -o "${archive}" \
    "https://github.com/oasdiff/oasdiff/releases/download/v${OASDIFF_VERSION}/oasdiff_${OASDIFF_VERSION}_${platform}.tar.gz"
  actual="$( (command -v sha256sum >/dev/null && sha256sum "${archive}" || shasum -a 256 "${archive}") | cut -d' ' -f1)"
  if [ "${actual}" != "${sha256}" ]; then
    echo "oasdiff archive checksum mismatch: expected ${sha256}, got ${actual}" >&2
    rm -f "${archive}"
    exit 2
  fi
  tar -xzf "${archive}" -C "${cache}" oasdiff
  rm -f "${archive}"
fi

"${oasdiff}" breaking "${base_spec}" "${revision_spec}" \
  --fail-on ERR \
  --severity-levels "${here}/severity-levels.txt"
