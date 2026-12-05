"""From the crawled run statuses, the publicly reachable datasets: (owner, dataSimulationId, jobIndex).

stdin-free: argv[1] statuses.ndjson, argv[2] optional parent-status ndjson; writes datasets.tsv and sims.tsv to argv[3].
A dataset is a data simulation key (dataSimulationId, the key v2 reads results from) and a job index of its latest run.
"""
import json, sys, os
statuses, parents, outdir = sys.argv[1], sys.argv[2], sys.argv[3]
ds = {}      # (dataKey, job) -> dict
sims = {}    # dataKey -> dict
docs_bad = []
def take(st, via):
    data = st["dataSimulationId"]
    s = sims.setdefault(data, {"owner": None, "via": set(), "named": set(), "state": st.get("state"), "hasData": st.get("hasData")})
    s["via"].add(via); s["named"].add(st["simulationId"])
    run = st.get("latestRun")
    if run:
        s["owner"] = run.get("ownerName")
        for j in run.get("jobs", []):
            d = ds.setdefault((data, j["jobIndex"]), {"hasData": False, "state": j.get("state"), "submittedAt": j.get("submittedAt"), "endedAt": j.get("endedAt")})
            d["hasData"] = d["hasData"] or bool(j.get("hasData"))
for line in open(statuses):
    r = json.loads(line)
    if r["http"] != 200:
        docs_bad.append((r["kind"], r["docId"], r["http"])); continue
    for st in r["body"]["statuses"]:
        take(st, r["kind"])
if parents and os.path.exists(parents):
    for line in open(parents):
        r = json.loads(line)
        if r.get("t") == "parent" and r["http"] == 200:
            take(r["body"], "parent")
with open(os.path.join(outdir, "datasets.tsv"), "w") as f:
    for (k, j), d in sorted(ds.items()):
        f.write(f"{sims[k]['owner']}\t{k}\t{j}\t{int(d['hasData'])}\t{d['state']}\t{d['submittedAt']}\t{d['endedAt']}\n")
with open(os.path.join(outdir, "sims.tsv"), "w") as f:
    for k, s in sorted(sims.items()):
        f.write(f"{k}\t{s['owner']}\t{s['state']}\t{int(bool(s['hasData']))}\t{','.join(sorted(s['via']))}\t{','.join(sorted(s['named']))}\n")
print("sims", len(sims), "with runs", sum(1 for s in sims.values() if s["owner"]), "datasets", len(ds),
      "hasData", sum(1 for d in ds.values() if d["hasData"]), "docs not 200", docs_bad[:20], len(docs_bad), file=sys.stderr)
