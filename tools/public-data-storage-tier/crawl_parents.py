"""The same-owner-parent branch of AccessPolicy's reach (branches 2 and 4) for parents the run-status view does not
name: a child simulation that was started has its own data key, so its parent's results, which an anonymous caller
may still read, appear nowhere in the documents' run statuses.

1. For public documents (from vcInfoContainer), read the document's VCML anonymously and collect every
   <ParentSimRef KeyValue=...> of its simulations.
2. For each parent key that is not already a known data key, ask the server itself: GET
   /api/v2/simulations/{key}/run-status anonymously answers 200 exactly when AccessPolicy.canReadResults(null, key)
   (404 otherwise), and gives the parent's data key and its latest run's jobs.

argv: vcinfo.json known_sims.tsv parents.ndjson [max_docs] [kind=biomodels|mathmodels|all]
Paced to stay under the anonymous limiter: a BioModel VCML download is a heavy route (10 tokens).
"""
import json, re, sys, time, urllib.request, urllib.error, os, random
BASE = "https://vcell-dev.cam.uchc.edu"
vcinfo, known_path, out = sys.argv[1], sys.argv[2], sys.argv[3]
max_docs = int(sys.argv[4]) if len(sys.argv) > 4 else 10**9
which = sys.argv[5] if len(sys.argv) > 5 else "all"
d = json.load(open(vcinfo))
docs = []
if which in ("all", "mathmodels"):
    docs += [("mathmodels", f"{BASE}/api/v1/mathModel/{x['version']['versionKey']}", x["version"]["versionKey"]) for x in d["mathModelSummaries"]]
if which in ("all", "biomodels"):
    docs += [("biomodels", f"{BASE}/api/v1/bioModel/{x['version']['versionKey']}/vcml_download", x["version"]["versionKey"]) for x in d["bioModelSummaries"]]
random.seed(1); random.shuffle(docs)
known = {l.split("\t")[0] for l in open(known_path)}
state = {"docs": {}, "parents": {}}
if os.path.exists(out):
    for line in open(out):
        r = json.loads(line)
        state["docs" if r["t"] == "doc" else "parents"][r["key"]] = r
f = open(out, "a")
def get(url, accept):
    for attempt in range(8):
        try:
            req = urllib.request.Request(url, headers={"Accept": accept, "User-Agent": "vcell-ops-storage-survey"})
            with urllib.request.urlopen(req, timeout=120) as r:
                return r.status, r.read()
        except urllib.error.HTTPError as e:
            if e.code in (429, 502, 503, 504):
                wait = int(e.headers.get("Retry-After") or 5) + 1
                print("retry", e.code, url, wait, file=sys.stderr, flush=True); time.sleep(wait * (attempt + 1)); continue
            return e.code, b""
    return -1, b""
PARENT = re.compile(rb'<ParentSimRef\s+KeyValue="(\d+)"')
n = 0
for kind, url, key in docs:
    if n >= max_docs: break
    n += 1
    if key in state["docs"]: continue
    st, body = get(url, "*/*")
    parents = sorted({m.decode() for m in PARENT.findall(body)})
    r = {"t": "doc", "kind": kind, "key": key, "http": st, "bytes": len(body), "parents": parents}
    state["docs"][key] = r; f.write(json.dumps(r) + "\n"); f.flush()
    time.sleep(3.5 if kind == "biomodels" else 0.5)
    for p in parents:
        if p in known or p in state["parents"]: continue
        st2, body2 = get(f"{BASE}/api/v2/simulations/{p}/run-status", "application/json")
        r2 = {"t": "parent", "key": p, "doc": key, "http": st2, "body": json.loads(body2) if st2 == 200 else None}
        state["parents"][p] = r2; f.write(json.dumps(r2) + "\n"); f.flush()
        time.sleep(0.5)
print("done", n, file=sys.stderr)
