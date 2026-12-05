import json, sys, time, urllib.request, urllib.error, os
BASE = "https://vcell-dev.cam.uchc.edu"
vcinfo, out = sys.argv[1], sys.argv[2]
d = json.load(open(vcinfo))
docs = [("biomodels", x["version"]["versionKey"], x["version"]["owner"]["userName"]) for x in d["bioModelSummaries"]] + \
       [("mathmodels", x["version"]["versionKey"], x["version"]["owner"]["userName"]) for x in d["mathModelSummaries"]]
done = set()
if os.path.exists(out):
    for line in open(out):
        r = json.loads(line); done.add((r["kind"], r["docId"]))
f = open(out, "a")
def get(url):
    for attempt in range(6):
        try:
            req = urllib.request.Request(url, headers={"Accept": "application/json", "User-Agent": "vcell-ops-storage-survey"})
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.status, json.load(r)
        except urllib.error.HTTPError as e:
            if e.code in (429, 502, 503, 504):
                wait = int(e.headers.get("Retry-After") or 5) + 1
                print("retry", e.code, url, wait, file=sys.stderr, flush=True); time.sleep(wait * (attempt + 1)); continue
            return e.code, None
    return -1, None
for kind, key, owner in docs:
    if (kind, key) in done: continue
    st, body = get(f"{BASE}/api/v2/{kind}/{key}/simulation-run-statuses")
    f.write(json.dumps({"kind": kind, "docId": key, "docOwner": owner, "http": st, "body": body}) + "\n"); f.flush()
    time.sleep(0.4)
print("done", file=sys.stderr)
