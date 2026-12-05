#!/usr/bin/env bash
# Stat the given absolute paths in dev's data pod (the one dev pod that mounts the archive, /share/apps/vcell12/users,
# where primary's symlinks point), in paced batches. Read-only: lstat/stat/readlink only.
# usage: run_targets.sh <paths.txt> <targets.tsv (appended)> [batch=2000] [pause_s=5]
# Paths already in targets.tsv are skipped, so a rerun resumes.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
paths="$1"; out="$2"; batch="${3:-2000}"; pause="${4:-5}"
export KUBECONFIG="${KUBECONFIG:-$HOME/.kube/kubeconfig_vxrails.yaml}"
pod=(kubectl -n dev exec -i deploy/data --)
"${pod[@]}" sh -c 'cat > /tmp/statpaths.pl' < "$here/statpaths.pl"
touch "$out"
todo="$(mktemp)"
awk -F'\t' -v done_file="$out" 'FILENAME==done_file { seen[$1]=1; next } !($1 in seen)' "$out" "$paths" > "$todo"
[ -s "$todo" ] || { echo "nothing to stat" >&2; rm -f "$todo"; exit 0; }
echo "paths to stat: $(wc -l < "$todo")" >&2
split -l "$batch" "$todo" "$todo.part."
for part in "$todo".part.*; do
  "${pod[@]}" perl /tmp/statpaths.pl < "$part" >> "$out"
  echo "stated $(wc -l < "$out") paths" >&2
  sleep "$pause"
done
rm -f "$todo" "$todo".part.*
