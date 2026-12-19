#!/usr/bin/env python3
"""Summarize a desktop soak run, and flag timing regressions against a baseline run.

    compare.py <results.jsonl> [--baseline <results.jsonl>] [--ratio 1.5] [--slack-ms 250] [--json]

Timings are grouped by (scenario, name, source, signed in or not), and each group's median is used, so a run with
several repetitions compares like with like. "wall" timings are measured by the scenario around a user action;
"log" timings are the client's own per-call times from its "data v2" lines.

A timing is flagged:
  BUDGET      its median is over the budget its scenario gives it (wall timings only)
  REGRESSION  its median is over the baseline's median x ratio + slack (default 1.5 x + 250 ms): the slack keeps
              a 40 ms call that became 70 ms from crying wolf, the ratio catches a real change in scale
  NEW / GONE  only in this run / only in the baseline: a step that changed, or a call no longer made

Exit status: 1 if a scenario failed or anything was flagged BUDGET or REGRESSION, else 0.
"""
import argparse
import json
import statistics
import sys
from collections import defaultdict


def load(path):
    with open(path) as f:
        return [json.loads(line) for line in f if line.strip()]


def timings(records):
    groups = defaultdict(list)
    budgets = {}
    for r in records:
        if r.get("type") not in ("timing", "client-timing"):
            continue
        key = (r.get("scenario"), r.get("name"), r.get("source"), bool(r.get("signedIn")))
        groups[key].append(int(r["ms"]))
        if r.get("budgetMs"):
            budgets[key] = int(r["budgetMs"])
    return {k: (statistics.median(v), len(v), budgets.get(k)) for k, v in groups.items()}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("results")
    ap.add_argument("--baseline")
    ap.add_argument("--ratio", type=float, default=1.5)
    ap.add_argument("--slack-ms", type=float, default=250)
    ap.add_argument("--json", action="store_true", help="print the findings as JSON lines")
    a = ap.parse_args()

    records = load(a.results)
    run = next((r for r in records if r.get("type") == "run"), {})
    scen = [r for r in records if r.get("type") == "scenario"]
    print("run %s: %s against %s, signed in: %s" % (run.get("run"), run.get("release"), run.get("apiHost"),
                                                   run.get("signedIn")))
    for r in scen:
        extra = r.get("reason") or ""
        if r.get("status") == "fail":
            extra = "at step '%s': %s" % (r.get("step"), extra)
        print("  %-22s %-5s %s" % (r.get("scenario"), r.get("status", "?").upper(), extra[:160]))
    failed = any(r.get("status") == "fail" for r in scen)
    for r in records:
        if r.get("type") == "check" and r.get("soft") and not r.get("ok"):
            print("  note %s / %s: %s" % (r.get("scenario"), r.get("name"), str(r.get("detail"))[:200]))
    exceptions = [r for r in records if r.get("type") == "exception"]
    if exceptions:
        print("  %d exception(s) recorded during actions (not failures; see results.jsonl)" % len(exceptions))

    cur = timings(records)
    base = timings(load(a.baseline)) if a.baseline else {}
    findings = []
    for key in sorted(set(cur) | set(base), key=lambda k: tuple(str(x) for x in k)):
        scenario, name, source, signed = key
        c = cur.get(key)
        b = base.get(key)
        flag = ""
        if c and c[2] and source == "wall" and c[0] > c[2]:
            flag = "BUDGET"
        if c and b and c[0] > b[0] * a.ratio + a.slack_ms:
            flag = (flag + " REGRESSION").strip()
        if a.baseline and c and not b:
            flag = (flag + " NEW").strip()
        if c is None:
            flag = "GONE"
        findings.append({"scenario": scenario, "name": name, "source": source, "signedIn": signed,
                         "medianMs": c[0] if c else None, "n": c[1] if c else 0,
                         "budgetMs": c[2] if c else None, "baselineMs": b[0] if b else None, "flag": flag})

    if a.json:
        for f in findings:
            print(json.dumps(f))
    elif findings:
        print("\n  %-18s %-34s %-5s %9s %4s %9s %11s  %s" % ("scenario", "timing", "src", "median", "n", "budget",
                                                          "baseline", "flag"))
        for f in findings:
            print("  %-18s %-34s %-5s %9s %4s %9s %11s  %s" % (
                (f["scenario"] or "")[:18], (f["name"] or "")[:34], f["source"],
                "-" if f["medianMs"] is None else "%d ms" % f["medianMs"], f["n"],
                "-" if not f["budgetMs"] else "%d ms" % f["budgetMs"],
                "-" if f["baselineMs"] is None else "%d ms" % f["baselineMs"], f["flag"]))
    bad = [f for f in findings if "BUDGET" in f["flag"] or "REGRESSION" in f["flag"]]
    if bad:
        print("\n  %d timing(s) over budget or regressed" % len(bad))
    return 1 if (failed or bad) else 0


if __name__ == "__main__":
    sys.exit(main())
