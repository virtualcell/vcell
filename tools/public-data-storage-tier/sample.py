"""The datasets to probe: every job of a simulation with at most MAX jobs, and for a parameter scan with more, an
evenly spaced sample of SAMPLE jobs (first and last included); summarize.py weights a sampled job by
jobs / sampled. argv: datasets.tsv [MAX=5] [SAMPLE=5]; stdout: datasets.tsv rows to probe."""
import sys, collections
path = sys.argv[1]; MAX = int(sys.argv[2]) if len(sys.argv) > 2 else 5; SAMPLE = int(sys.argv[3]) if len(sys.argv) > 3 else 5
rows = collections.defaultdict(list)
for line in open(path):
    p = line.rstrip("\n").split("\t"); rows[p[1]].append((int(p[2]), line))
for key, jobs in rows.items():
    jobs.sort()
    if len(jobs) <= MAX:
        pick = range(len(jobs))
    else:
        pick = sorted({round(i * (len(jobs) - 1) / (SAMPLE - 1)) for i in range(SAMPLE)})
    for i in pick: sys.stdout.write(jobs[i][1])
