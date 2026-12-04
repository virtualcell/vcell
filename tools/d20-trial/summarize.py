#!/usr/bin/env python3
"""Gather the D-20 observe trial's evidence from dev's cluster (design §5.1-5.3, §6.1 row 3).

  snapshot  scrape the limiter metrics of every rest and rest-data pod into a JSON file (take one BEFORE a run)
  watch     poll the limiter's gauges during a run and keep each one's peak (run it in the background)
  report    after a run: metric deltas against the snapshot, the anonymous-limit (would-be refusal) lines and the
            d20-trial request lines from the pods' logs, the gauges' peaks

Metrics are read with `kubectl exec <pod> -- curl -s http://localhost:80/q/metrics` (curl is on the vcell-rest
image; Quarkus serves the metrics on the application port, 80). The series carry SmallRye's `application_` prefix.
Logs are read with `kubectl logs <pod> --since=<window>`, pod by pod, so a pod that restarted during the run has lost
its earlier lines (use Loki then, README). Python 3 standard library only; needs kubectl and the dev kubeconfig.
"""
import argparse
import datetime
import json
import os
import re
import subprocess
import sys
import time

KUBECONFIG = os.path.expanduser("~/.kube/kubeconfig_vxrails.yaml")
DEPLOYMENTS = ("rest", "rest-data")
METRIC_RE = re.compile(r'^application_(vcell_api_(?:data_)?anonymous_[a-z_]+?)(\{[^}]*\})?\s+([-+0-9.eE]+|NaN)\s*$')
GAUGES = ("vcell_api_anonymous_inflight", "vcell_api_anonymous_tracked_clients",
          "vcell_api_data_anonymous_workers_busy", "vcell_api_data_anonymous_inflight_bytes",
          # the queues (amended 2026-12-04): requests waiting for the pod's capacity, reads waiting for the worker share
          "vcell_api_anonymous_waiting", "vcell_api_data_anonymous_waiting",
          "vcell_api_data_anonymous_secondary_waiting")
HEAVY_ROUTES = {"GET /api/v1/bioModel/{bioModelID}", "GET /api/v1/bioModel/{bioModelID}/vcml_download",
                "GET /api/v1/vcInfoContainer"}


def kubectl(args, ns, timeout=60):
    env = dict(os.environ)
    env.setdefault("KUBECONFIG", KUBECONFIG)
    r = subprocess.run(["kubectl", "-n", ns] + args, capture_output=True, text=True, timeout=timeout, env=env)
    if r.returncode != 0:
        raise RuntimeError("kubectl %s: %s" % (" ".join(args), r.stderr.strip()[:300]))
    return r.stdout


def pods(ns):
    """[(deployment, pod)] for the running pods of rest and rest-data."""
    out = []
    for dep in DEPLOYMENTS:
        data = json.loads(kubectl(["get", "pods", "-l", "app=" + dep, "-o", "json"], ns))
        for p in data["items"]:
            if p["status"].get("phase") == "Running":
                out.append((dep, p["metadata"]["name"]))
    return out


def scrape(ns, pod):
    text = kubectl(["exec", pod, "--", "curl", "-s", "--max-time", "10", "http://localhost:80/q/metrics"], ns)
    series = {}
    for line in text.splitlines():
        m = METRIC_RE.match(line)
        if m:
            series[m.group(1) + (m.group(2) or "")] = float(m.group(3))
    return series


def now_utc():
    return datetime.datetime.now(datetime.timezone.utc)


def take_snapshot(ns):
    snap = {"time": now_utc().isoformat(timespec="seconds"), "pods": {}}
    for dep, pod in pods(ns):
        try:
            snap["pods"][pod] = {"deployment": dep, "metrics": scrape(ns, pod)}
        except Exception as e:
            snap["pods"][pod] = {"deployment": dep, "error": str(e)}
    return snap


def cmd_snapshot(args):
    snap = take_snapshot(args.namespace)
    with open(args.out, "w") as f:
        json.dump(snap, f, indent=1)
    for pod, p in snap["pods"].items():
        n = len(p.get("metrics", {}))
        print("%-10s %-32s %s" % (p["deployment"], pod, ("%d series" % n) if "metrics" in p else p["error"]))
    print("snapshot written to %s at %s" % (args.out, snap["time"]))


def cmd_watch(args):
    """One `kubectl exec` per pod runs a loop inside the pod (curl every --interval s), so the sampling is not slowed by
    a kubectl round trip per sample; this process keeps each gauge's peak and rewrites --out as it goes."""
    import threading
    peaks = {}
    lock = threading.Lock()
    loop = ('end=$(( $(date +%%s) + %d )); while [ "$(date +%%s)" -lt "$end" ]; do echo "@@ $(date -u +%%FT%%TZ)"; '
            'curl -s --max-time 5 http://localhost:80/q/metrics | grep -E "^application_vcell_api_(data_)?anonymous_"; '
            'sleep %s; done') % (int(args.duration), args.interval)

    def follow(dep, pod):
        env = dict(os.environ)
        env.setdefault("KUBECONFIG", KUBECONFIG)
        proc = subprocess.Popen(["kubectl", "-n", args.namespace, "exec", pod, "--", "sh", "-c", loop],
                                stdout=subprocess.PIPE, text=True, env=env)
        t = None
        for line in proc.stdout:
            if line.startswith("@@ "):
                t = line[3:].strip()
                continue
            m = METRIC_RE.match(line.strip())
            if not m or m.group(1) not in GAUGES:
                continue
            value = float(m.group(3))
            key = "%s %s" % (pod, m.group(1))
            with lock:
                if key not in peaks or value > peaks[key]["value"]:
                    peaks[key] = {"deployment": dep, "pod": pod, "gauge": m.group(1), "value": value, "at": t}
                    with open(args.out, "w") as f:
                        json.dump({"interval": args.interval, "peaks": peaks}, f, indent=1)
        proc.wait()

    threads = [threading.Thread(target=follow, args=dp) for dp in pods(args.namespace)]
    for th in threads:
        th.start()
    print("watching %d pods every %s s for %d s" % (len(threads), args.interval, args.duration), flush=True)
    for th in threads:
        th.join()
    with open(args.out, "w") as f:
        json.dump({"interval": args.interval, "peaks": peaks}, f, indent=1)
    print("peaks written to %s" % args.out)


def parse_time(s):
    """ISO 8601 with any number of fraction digits (the logs write 2 or 3), for Python before 3.11 too."""
    s = s.replace("Z", "+00:00")
    m = re.match(r"^(.*T\d\d:\d\d:\d\d)(?:\.(\d+))?(.*)$", s)
    if m:
        s = m.group(1) + ("." + (m.group(2) + "000000")[:6] if m.group(2) else "") + m.group(3)
    return datetime.datetime.fromisoformat(s)


def read_logs(ns, since):
    """Yield (deployment, pod, parsed JSON line) for every JSON log line of every rest and rest-data pod."""
    for dep, pod in pods(ns):
        text = kubectl(["logs", pod, "--since=" + since], ns, timeout=300)
        for line in text.splitlines():
            if not line.startswith("{"):
                continue
            try:
                yield dep, pod, json.loads(line)
            except ValueError:
                continue


def fmt_table(rows, header):
    widths = [max(len(str(r[i])) for r in rows + [header]) for i in range(len(header))]
    out = ["  " + "  ".join(str(h).ljust(w) for h, w in zip(header, widths))]
    for r in rows:
        out.append("  " + "  ".join(str(c).ljust(w) for c, w in zip(r, widths)))
    return "\n".join(out)


def cmd_report(args):
    ns = args.namespace
    start = None
    if args.run:
        with open(args.run) as f:
            run = json.load(f)
        start = parse_time(run["start"])
        print("run: %s, %d requests, started %s" % (run["scenario"], len(run["requests"]), run["start"]))
    if args.start:
        start = parse_time(args.start)

    # ---- metrics
    after = take_snapshot(ns)
    before = None
    if args.before:
        with open(args.before) as f:
            before = json.load(f)
    print("\n== metrics (after at %s%s)" % (after["time"], (", deltas against " + before["time"]) if before else ""))
    for pod, p in sorted(after["pods"].items()):
        if "error" in p:
            print("%s %s: %s" % (p["deployment"], pod, p["error"]))
            continue
        prev = (before or {}).get("pods", {}).get(pod, {}).get("metrics")
        note = "" if not before else (" (not in the before snapshot: new pod, deltas are totals)" if prev is None else "")
        print("%s %s%s" % (p["deployment"], pod, note))
        rows = []
        for name, value in sorted(p["metrics"].items()):
            base = name.split("{")[0]
            if base in GAUGES:
                rows.append((name, "%g" % value, "gauge, now"))
            else:
                rows.append((name, "%g" % value, "%+g" % (value - (prev or {}).get(name, 0.0))))
        print(fmt_table(rows, ("series", "value", "delta")) if rows else "  (no limiter series)")
        limited = [r for r in rows if r[0].startswith("vcell_api_anonymous_limited_total")]
        if not limited:
            print("  vcell_api_anonymous_limited_total: no series yet (a counter appears at its first would-be refusal)")
        # the pod's capacity queue (amended 2026-12-04): the mean wait of the waits that were served, over the run
        for mode in ("enforce", "observe"):
            def delta(series):
                return p["metrics"].get(series, 0.0) - (prev or {}).get(series, 0.0)
            served = delta('vcell_api_anonymous_waits_total{mode="%s",outcome="admitted"}' % mode)
            millis = delta('vcell_api_anonymous_wait_milliseconds_total{mode="%s"}' % mode)
            if served > 0:
                print("  capacity waits served (%s): %d, mean wait %.0f ms" % (mode, served, millis / served))

    # ---- logs
    trial = {}          # (version) -> counts
    by_ip = {}          # client.ip -> {requests, tokens, trial}
    statuses = {}
    routes = {}
    refusals = []
    for dep, pod, line in read_logs(ns, args.since):
        mdc = line.get("mdc") or {}
        if mdc.get("event.action") == "anonymous-limit":
            end = mdc.get("event.end")
            if not (start and end and parse_time(end) < start):  # a window that closed before the run is not its
                refusals.append((dep, pod, line, mdc))
            continue
        if not line.get("log.logger", "").endswith("RequestLogLine"):
            continue
        if start and line.get("@timestamp") and parse_time(line["@timestamp"]) < start - datetime.timedelta(seconds=5):
            continue  # before the run (with --run or --start)
        ip = mdc.get("client.ip")
        if ip is None:
            continue  # client.ip is on anonymous request lines only (design §5.2)
        weight = 10 if ("%s %s" % (mdc.get("http.request.method"), mdc.get("http.route"))) in HEAVY_ROUTES else 1
        is_trial = mdc.get("user_agent.name") == "d20-trial"
        a = by_ip.setdefault(ip, {"requests": 0, "tokens": 0, "trial": 0})
        a["requests"] += 1
        a["tokens"] += weight
        a["trial"] += 1 if is_trial else 0
        if is_trial:
            v = mdc.get("user_agent.version", "?")
            trial[v] = trial.get(v, 0) + 1
            k = (dep, mdc.get("http.response.status_code"))
            statuses[k] = statuses.get(k, 0) + 1
            r = mdc.get("http.route", "?")
            routes[r] = routes.get(r, 0) + 1

    print("\n== request lines (RequestLogLine, --since %s%s)" % (args.since, ", from the run's start" if start else ""))
    n_trial = sum(trial.values())
    print("d20-trial lines: %d (%s)" % (n_trial, ", ".join("%s=%d" % kv for kv in sorted(trial.items())) or "none"))
    if args.run:
        print("  the run sent %d requests; a difference means lines outside --since, a restarted pod, or requests that"
              " matched no route" % len(run["requests"]))
    if statuses:
        print("  by deployment and status: " + ", ".join("%s %s=%d" % (d, s, n) for (d, s), n in sorted(statuses.items())))
        print(fmt_table([(r, n) for r, n in sorted(routes.items(), key=lambda kv: -kv[1])], ("route", "lines")))
    print("anonymous requests and tokens per address (all anonymous lines; tokens = 1 per request, 10 per heavy v1"
          " route; the size debit is not in the logs, see the tokens_total delta):")
    if by_ip:
        rows = [(ip, a["requests"], a["tokens"], a["trial"])
                for ip, a in sorted(by_ip.items(), key=lambda kv: -kv[1]["tokens"])][:20]
        print(fmt_table(rows, ("client.ip", "requests", "tokens (up front)", "of which d20-trial")))
    else:
        print("  none")

    print("\n== would-be refusals (anonymous-limit lines, --since %s)" % args.since)
    print("  a window is written when it closes: 5 min after its first refusal, by the 60 s sweep. Run the report"
          " at least 6 min after the run ends, or lines are missing.")
    if not refusals:
        print("  none")
    else:
        by_reason = {}
        rows = []
        first = None
        for dep, pod, line, mdc in refusals:
            reason = mdc.get("event.reason", "?")
            mode = mdc.get("mode", "?")
            count = int(mdc.get("event.count", "0"))
            s = mdc.get("event.start")
            by_reason[(reason, mode)] = by_reason.get((reason, mode), 0) + count
            rows.append((dep, reason, mode, count, mdc.get("client.ip", "?"), s, mdc.get("event.end"),
                         (mdc.get("url.path") or "")[:70]))
            if s and (first is None or parse_time(s) < parse_time(first[5])):
                first = rows[-1]
        print("  by reason: " + ", ".join("%s/%s=%d" % (r, m, n) for (r, m), n in sorted(by_reason.items())))
        print(fmt_table(sorted(rows, key=lambda r: r[5] or ""),
                        ("deployment", "reason", "mode", "count", "client.ip", "start", "end", "first path")))
        if first:
            rel = ""
            if start:
                d = (parse_time(first[5]) - start).total_seconds()
                rel = (" = %+.1f s after the run's start" % d) if d >= -5 else (
                    " = %.1f s BEFORE the run's start: a window opened by earlier traffic from the same address also "
                    "holds this run's refusals (leave 6 min between runs)" % -d)
            print("  first would-be refusal: %s (%s on %s)%s" % (first[5], first[1], first[0], rel))

    # ---- gauges
    print("\n== anonymous share gauges")
    if args.watch:
        with open(args.watch) as f:
            w = json.load(f)
        rows = [(p["deployment"], p["gauge"], "%g" % p["value"], p["at"])
                for p in sorted(w["peaks"].values(), key=lambda p: (p["deployment"], p["gauge"]))]
        print("  peaks seen by `watch` (every %s s; a shorter peak can be missed):" % w["interval"])
        print(fmt_table(rows, ("deployment", "gauge", "peak", "at")))
    else:
        print("  no --watch file: only the values now are known (above); run `watch` during the run to see peaks")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--namespace", "-n", default="dev")
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("snapshot", help="scrape the limiter metrics now (take one before a run)")
    s.add_argument("--out", required=True)
    w = sub.add_parser("watch", help="poll the gauges and keep their peaks")
    w.add_argument("--out", required=True)
    w.add_argument("--interval", type=float, default=0.5)
    w.add_argument("--duration", type=float, default=600.0, help="seconds to watch")
    r = sub.add_parser("report", help="deltas, refusal windows, request lines, peaks")
    r.add_argument("--since", default="30m", help="kubectl logs window, e.g. 20m, 2h")
    r.add_argument("--before", help="the snapshot taken before the run")
    r.add_argument("--run", help="traffic.py --out file (gives the run's start)")
    r.add_argument("--start", help="the run's start (ISO 8601), if no --run file")
    r.add_argument("--watch", help="the watch file, for the gauges' peaks")
    args = ap.parse_args()
    {"snapshot": cmd_snapshot, "watch": cmd_watch, "report": cmd_report}[args.cmd](args)


if __name__ == "__main__":
    main()
