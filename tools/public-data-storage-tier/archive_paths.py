"""Paths to stat in the data pod: every primary symlink target, and the archive path of the log(s) of each dataset
found on neither primary nor secondary. argv: datasets.tsv probe.tsv; stdout: one absolute path per line."""
import sys
ARCHIVE = "/share/apps/vcell12/users"
ds_path, probe_path = sys.argv[1:3]
found = set(); out = set()
for line in open(probe_path):
    p = line.rstrip("\n").split("\t")
    if p[0] == "F":
        if p[5] == "L" and p[8]: out.add(p[8])
    elif p[0] == "DS" and int(p[4]) > 0:
        found.add((p[2], p[3]))
for line in open(ds_path):
    owner, key, job = line.split("\t")[:3]
    if (key, job) not in found:
        out.add(f"{ARCHIVE}/{owner}/SimID_{key}_{job}_.log")
        if job == "0": out.add(f"{ARCHIVE}/{owner}/SimID_{key}_.log")
for p in sorted(out): print(p)
