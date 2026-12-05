#!/usr/bin/env bash
# Probe datasets on dev's rest-data pod (primary and secondary mounted read-only), in paced batches.
# usage: run_probe.sh <datasets.tsv> <probe.tsv (appended)> [batch=300] [pause_s=5]
# Datasets already in probe.tsv (a DS line) are skipped, so a rerun resumes.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
ds="$1"; out="$2"; batch="${3:-300}"; pause="${4:-5}"
export KUBECONFIG="${KUBECONFIG:-$HOME/.kube/kubeconfig_vxrails.yaml}"
pod=(kubectl -n dev exec -i deploy/rest-data --)
"${pod[@]}" sh -c 'cat > /tmp/probe.pl' < "$here/probe.pl"
touch "$out"
todo="$(mktemp)"
awk -F'\t' -v done_file="$out" 'FILENAME==done_file { if ($1=="DS") seen[$3" "$4]=1; next } !(($2" "$3) in seen) { print $1, $2, $3 }' "$out" "$ds" > "$todo"
[ -s "$todo" ] || { echo "nothing to probe" >&2; rm -f "$todo"; exit 0; }
echo "datasets to probe: $(wc -l < "$todo")" >&2
split -l "$batch" "$todo" "$todo.part."
for part in "$todo".part.*; do
  "${pod[@]}" perl /tmp/probe.pl /simdata /simdata_secondary < "$part" >> "$out"
  echo "probed $(grep -c '^DS' "$out") datasets" >&2
  sleep "$pause"
done
rm -f "$todo" "$todo".part.*
