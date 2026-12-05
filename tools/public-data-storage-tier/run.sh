#!/usr/bin/env bash
# Measure which storage tier the results of every publicly reachable simulation are on. Read-only throughout.
# Report: docs/ops/public-data-storage-tier-2026-12.md. Raw per-dataset output goes to <out_dir>, never into git.
#
#   tools/public-data-storage-tier/run.sh <out_dir> [parent_sample_biomodels=250]
#
# Every step resumes from what <out_dir> already holds, so an interrupted run can be started again.
#
# No password. The public list comes from the anonymous API of https://vcell-dev.cam.uchc.edu, so the server's own
# AccessPolicy decides what an anonymous caller may read; storage is probed from dev's pods, which mount prod's storage.
#   1. GET /api/v1/vcInfoContainer, anonymous: every public (privacy 0) BioModel and MathModel version.
#   2. GET /api/v2/{biomodels|mathmodels}/{id}/simulation-run-statuses, anonymous: each document's simulations, the
#      key each reads its results from (dataSimulationId: a never-started same-owner child reads its parent's), and the
#      latest run's jobs. One dataset = (dataSimulationId, jobIndex).
#   3. The rest of AccessPolicy's same-owner parent branch (parents of children that did run): <ParentSimRef> from a
#      sample of public BioModels' VCML, then GET /api/v2/simulations/{parent}/run-status, anonymous, which answers
#      200 exactly when AccessPolicy.canReadResults(null, parent). (GET /api/v1/mathModel/{id} fails anonymously, 500.)
#   4. probe.pl in rest-data (primary and secondary mounted read-only): lstat/stat/readlink of each dataset's own file
#      names only, no directory listing; every job of a simulation with up to 5 jobs, 5 evenly spaced jobs of a larger
#      scan (sample.py; summarize.py weights them). Paced batches.
#   5. statpaths.pl in data, the one dev pod that mounts the archive (/share/apps/vcell12/users) that primary's
#      symlinks point to: stat of every link target and of the archive path of each missing dataset's log.
#   6. summarize.py: classes, bytes, owners, dates (markdown).
# Anonymous limits: heavy v1 routes (vcInfoContainer, bioModel VCML) cost 10 tokens of 3,000/h; the crawlers pace
# themselves and retry 429/502/503/504 after Retry-After, so a refusal is never recorded as "not public".
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
OUT="$1"; SAMPLE="${2:-250}"
mkdir -p "$OUT"
export KUBECONFIG="${KUBECONFIG:-$HOME/.kube/kubeconfig_vxrails.yaml}"

[ -s "$OUT/vcinfo.json" ] || curl -sf -A vcell-ops-storage-survey -o "$OUT/vcinfo.json" https://vcell-dev.cam.uchc.edu/api/v1/vcInfoContainer
python3 -I "$here/crawl_statuses.py" "$OUT/vcinfo.json" "$OUT/statuses.ndjson"
python3 -I "$here/datasets.py" "$OUT/statuses.ndjson" "" "$OUT"
python3 -I "$here/crawl_parents.py" "$OUT/vcinfo.json" "$OUT/sims.tsv" "$OUT/parents.ndjson" "$SAMPLE" biomodels
python3 -I "$here/datasets.py" "$OUT/statuses.ndjson" "$OUT/parents.ndjson" "$OUT"
python3 -I "$here/sample.py" "$OUT/datasets.tsv" > "$OUT/probe_list.tsv"
bash "$here/run_probe.sh" "$OUT/probe_list.tsv" "$OUT/probe.tsv" 300 3
python3 -I "$here/archive_paths.py" "$OUT/probe_list.tsv" "$OUT/probe.tsv" > "$OUT/target_paths.txt"
bash "$here/run_targets.sh" "$OUT/target_paths.txt" "$OUT/targets.tsv" 2000 5
python3 -I "$here/summarize.py" "$OUT/datasets.tsv" "$OUT/probe.tsv" "$OUT/targets.tsv" "$OUT" | tee "$OUT/summary.md"
