"""Classify each publicly reachable dataset by storage tier and summarize (markdown on stdout).

argv: datasets.tsv probe.tsv targets.tsv out_dir
  datasets.tsv  owner, dataKey, job, hasData, state, submittedAt, endedAt   (datasets.py: every dataset)
  probe.tsv     probe.pl output from rest-data (/simdata, /simdata_secondary) for the probed datasets (sample.py)
  targets.tsv   statpaths.pl output from the data pod: the primary symlinks' targets, and the archive paths of the
                logs of datasets found on neither primary nor secondary
A probed job of a parameter scan stands for jobs/probed jobs of its simulation (weight); counts and bytes so
include an estimate for the unprobed jobs of large scans. Per-dataset classes go to out_dir/classes.tsv (scratch).
"""
import sys, os, collections, datetime
ds_path, probe_path, targets_path, out = sys.argv[1:5]
ARCHIVE = "/share/apps/vcell12/users"

jobs_of = collections.Counter(); owner_of = {}
for line in open(ds_path):
    owner, key, job = line.rstrip("\n").split("\t")[:3]
    jobs_of[key] += 1; owner_of[key] = owner

files = collections.defaultdict(dict)   # (key, job) -> name -> row  (deduplicated: a resumed probe repeats lines)
probed = {}                              # (key, job) -> (owner, found)
userdirs = {}
for line in open(probe_path):
    p = line.rstrip("\n").split("\t")
    if p[0] == "F":
        _, u, k, j, name, pt, ps, pm, pl, st, ss, sm, sl = p
        files[(k, int(j))][name] = dict(name=name, pt=pt, ps=int(ps), pm=int(pm), pl=pl, st=st, ss=int(ss), sm=int(sm))
    elif p[0] == "DS":
        probed[(p[2], int(p[3]))] = (p[1], int(p[4]))
        userdirs[p[1]] = (p[5], p[6])
probed_jobs = collections.Counter(k for k, j in probed)

targets = {}
if os.path.exists(targets_path):
    for line in open(targets_path):
        p = line.rstrip("\n").split("\t")
        targets[p[0]] = dict(t=p[1], s=int(p[2]), m=int(p[3]))

def tsize(path):
    t = targets.get(path); return t["s"] if t and t["t"] == "F" else 0

CLASSES = ("a-primary", "b-symlinked", "c-secondary-only", "d-missing")
cls = {c: dict(sims=set(), ds=0.0, probed=0, bytes=0.0, owners=set(), dates=[], extra=collections.Counter()) for c in CLASSES}
per = []
cmp_ = collections.Counter()
for (key, job), (owner, found) in sorted(probed.items()):
    w = jobs_of[key] / probed_jobs[key]
    rows = files.get((key, job), {})
    logs = [f"SimID_{key}_{job}_.log"] + ([f"SimID_{key}_.log"] if job == 0 else [])
    lr = next((rows[n] for n in logs if n in rows and rows[n]["pt"] != "-"), None) \
        or next((rows[n] for n in logs if n in rows), None)
    extra = []
    if lr and lr["pt"] == "F":
        c = "a-primary"
        nbytes = sum(r["ps"] for r in rows.values() if r["pt"] == "F") + sum(tsize(r["pl"]) for r in rows.values() if r["pt"] == "L")
        if any(r["pt"] == "L" for r in rows.values()): extra.append("some files symlinked")
        extra.append("identical copy on secondary" if lr["st"] == "F" and lr["ss"] == lr["ps"] else "no copy on secondary")
        date = lr["pm"]
    elif lr and lr["pt"] == "L":
        c = "b-symlinked"
        t = targets.get(lr["pl"])
        extra.append("target under archive /share/apps/vcell12" if lr["pl"].startswith(ARCHIVE + "/") else "target elsewhere")
        extra.append("target exists" if t and t["t"] == "F" else "target missing/unchecked")
        extra.append("copy on secondary (what rest-data reads)" if lr["st"] == "F" else "no copy on secondary (rest-data cannot read it)")
        nbytes = sum(tsize(r["pl"]) if r["pt"] == "L" else (r["ps"] if r["pt"] == "F" else 0) for r in rows.values())
        date = t["m"] if t and t["t"] == "F" else lr["sm"]
        sb = sum(r["ss"] for r in rows.values() if r["st"] == "F")
        cmp_["secondary_bytes"] += sb * w; cmp_["archive_bytes"] += nbytes * w
        cmp_["files"] += sum(1 for r in rows.values() if r["pt"] == "L") * w
        cmp_["files_same_size"] += sum(1 for r in rows.values() if r["pt"] == "L" and r["st"] == "F" and tsize(r["pl"]) == r["ss"]) * w
    elif lr and lr["st"] == "F":
        c = "c-secondary-only"
        nbytes = sum(r["ss"] for r in rows.values() if r["pt"] == "-" and r["st"] == "F")
        date = lr["sm"]
        extra.append("no primary user directory" if userdirs.get(owner, ("?",))[0] == "-" else "primary user directory exists")
    else:
        c = "d-missing"; nbytes = 0; date = 0
        arch = [targets.get(f"{ARCHIVE}/{owner}/{n}") for n in logs]
        extra.append("log found in archive (no primary link)" if any(a and a["t"] == "F" for a in arch) else "not in archive either")
    k = cls[c]
    k["sims"].add(key); k["ds"] += w; k["probed"] += 1; k["bytes"] += nbytes * w; k["owners"].add(owner)
    if date: k["dates"].append(date)
    for e in extra: k["extra"][e] += w
    per.append((c, owner, key, job, nbytes, date, w, ";".join(extra)))

with open(os.path.join(out, "classes.tsv"), "w") as f:
    for r in per: f.write("\t".join(map(str, r)) + "\n")

def gb(b): return f"{b / 1e9:,.1f} GB" if b >= 1e8 else f"{b / 1e6:,.1f} MB"
def d(t): return datetime.datetime.fromtimestamp(t, datetime.timezone.utc).strftime("%Y-%m-%d")
print(f"Datasets {sum(jobs_of.values()):,} of {len(jobs_of):,} simulations; probed {len(probed):,}.\n")
print("| class | simulations | datasets (jobs, est.) | datasets probed | bytes (est.) | owners | data dates (log mtime) |")
print("|---|---:|---:|---:|---:|---:|---|")
T = dict(s=set(), ds=0, p=0, b=0, o=set())
for c in CLASSES:
    k = cls[c]; dates = sorted(k["dates"])
    rng = f"{d(dates[0])} .. {d(dates[-1])}, median {d(dates[len(dates)//2])}" if dates else "-"
    print(f"| {c} | {len(k['sims']):,} | {k['ds']:,.0f} | {k['probed']:,} | {gb(k['bytes'])} | {len(k['owners'])} | {rng} |")
    T["s"] |= k["sims"]; T["ds"] += k["ds"]; T["p"] += k["probed"]; T["b"] += k["bytes"]; T["o"] |= k["owners"]
print(f"| total | {len(T['s']):,} | {T['ds']:,.0f} | {T['p']:,} | {gb(T['b'])} | {len(T['o'])} | |\n")
print(f"b-symlinked: archive (link target) bytes {gb(cmp_['archive_bytes'])}, secondary-copy bytes {gb(cmp_['secondary_bytes'])}; "
      f"linked files {cmp_['files']:,.0f}, of which same size on secondary {cmp_['files_same_size']:,.0f}\n")
mixed = collections.defaultdict(set)
for c, owner, key, *_ in per: mixed[key].add(c)
print(f"Simulations whose probed jobs fall in more than one class: {sum(1 for v in mixed.values() if len(v) > 1)}\n")
for c in CLASSES:
    print(f"- {c}: " + "; ".join(f"{e} {n:,.0f}" for e, n in cls[c]["extra"].most_common()))
print("\nLargest datasets (bytes of one job):\n\n| class | owner | simulation | job | bytes | date |\n|---|---|---|---:|---:|---|")
for c, owner, key, job, nbytes, date, w, extra in sorted(per, key=lambda r: -r[4])[:12]:
    print(f"| {c} | {owner} | {key} | {job} | {gb(nbytes)} | {d(date) if date else '-'} |")
print("\nLargest simulations (all jobs, est.):\n\n| owner | simulation | jobs | class(es) | bytes |\n|---|---|---:|---|---:|")
sb = collections.Counter(); sc = collections.defaultdict(set)
for c, owner, key, job, nbytes, date, w, extra in per: sb[key] += nbytes * w; sc[key].add(c)
for key, b in sb.most_common(12): print(f"| {owner_of[key]} | {key} | {jobs_of[key]} | {','.join(sorted(sc[key]))} | {gb(b)} |")
print("\nOwners with the most bytes off primary (b + c):\n\n| owner | datasets (est.) | bytes (est.) |\n|---|---:|---:|")
ob = collections.Counter(); od = collections.Counter()
for c, owner, key, job, nbytes, date, w, extra in per:
    if c in ("b-symlinked", "c-secondary-only"): ob[owner] += nbytes * w; od[owner] += w
for o, b in ob.most_common(10): print(f"| {o} | {od[o]:,.0f} | {gb(b)} |")
print(f"\nOwners off primary: {len(ob)}")
yr = collections.defaultdict(collections.Counter)
for c, owner, key, job, nbytes, date, w, extra in per:
    yr[d(date)[:4] if date else "none"][c] += w
print("\nDatasets (est.) by year of data:\n\n| year | " + " | ".join(CLASSES) + " |\n|---|" + "---:|" * len(CLASSES))
for y in sorted(yr): print(f"| {y} | " + " | ".join(f"{yr[y][c]:,.0f}" for c in CLASSES) + " |")
