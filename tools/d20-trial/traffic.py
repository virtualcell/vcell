#!/usr/bin/env python3
"""Scripted anonymous traffic for the D-20 observe trial (docs/api-v2-anonymous-limits-design.md, §6.1 row 3).

Two scenarios, both anonymous (no token), from this one machine's address:

  classroom  N anonymous desktops opening one public result each, started together, the way the desktop's
             SimulationDataV2Facade does: info; the mesh and its two element tables at once; one volume field at
             the last time; then a short time scrub of K field reads at about 2 reads/s. At most 3 data requests in
             flight per desktop, as the facade. Beside it, for the whole scenario (--duration-minutes), each desktop's
             heartbeat: a signed-out desktop's AsynchMessageManager polls GET /api/v2/announcement, at once on
             connecting and then 60 s after each poll ends (SIGNED_OUT_POLL_SECONDS, #2447); 404 is "no announcement".
  crawl      one crawler walking public simulations from a list: info, then one field, per simulation, bounded by
             --max-requests and --rate, with concurrency 4.

Every request sends VCell-Client: d20-trial and VCell-Client-Version: <scenario>, so the trial's request lines can be
told apart in the logs (user_agent.name / user_agent.version). Python 3 standard library only.

See README.md beside this file. Dev only unless --i-know is passed.
"""
import argparse
import concurrent.futures
import datetime
import gzip
import json
import os
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

DEV = "https://vcell-dev.cam.uchc.edu"
ARROW = "application/vnd.apache.arrow.stream"
HARD_CAP = 10000  # requests per run, whatever the options say (the default classroom plans about 6,450)
MEMBRANE_COLUMNS = ["inside", "outside", "region", "n0", "n1", "n2", "n3", "area",
                    "normalX", "normalY", "normalZ", "centroidX", "centroidY", "centroidZ"]
DEFAULT_SIMS = "8434816,98139290,60128726,28136558"
HERE = os.path.dirname(os.path.abspath(__file__))


class Budget:
    """The run's hard cap on requests, shared by every thread."""

    def __init__(self, cap):
        self.cap = cap
        self.used = 0
        self.lock = threading.Lock()

    def take(self):
        with self.lock:
            if self.used >= self.cap:
                return False
            self.used += 1
            return True


class Pacer:
    """Spaces request starts at least 1/rate seconds apart (rate <= 0: no pacing)."""

    def __init__(self, rate):
        self.interval = 1.0 / rate if rate and rate > 0 else 0.0
        self.next = time.monotonic()
        self.lock = threading.Lock()

    def wait(self):
        if not self.interval:
            return
        with self.lock:
            now = time.monotonic()
            start = max(now, self.next)
            self.next = start + self.interval
        delay = start - time.monotonic()
        if delay > 0:
            time.sleep(delay)


class Recorder:
    def __init__(self):
        self.records = []
        self.opens = []
        self.lock = threading.Lock()

    def add(self, rec):
        with self.lock:
            self.records.append(rec)

    def add_open(self, rec):
        """One desktop's open of a result: from its first request to its first field (or the request that failed)."""
        with self.lock:
            self.opens.append(rec)


class Client:
    def __init__(self, base, scenario, timeout, budget, recorder, t0):
        self.base = base.rstrip("/")
        self.scenario = scenario
        self.timeout = timeout
        self.budget = budget
        self.recorder = recorder
        self.t0 = t0

    def get(self, kind, path, accept, who):
        """One GET. Returns (status, decoded body bytes or None). Never raises."""
        if not self.budget.take():
            return None, None
        url = self.base + path
        req = urllib.request.Request(url, method="GET", headers={
            "Accept": accept,
            "Accept-Encoding": "gzip",
            "VCell-Client": "d20-trial",
            "VCell-Client-Version": self.scenario,
            "User-Agent": "vcell-d20-trial/1 (" + self.scenario + "; scripted observe trial)",
        })
        start = time.monotonic()
        rec = {"kind": kind, "path": path, "who": who, "t": round(start - self.t0, 3)}
        body = None
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                raw = resp.read()
                rec["status"] = resp.status
                enc = resp.headers.get("Content-Encoding", "")
                body = gzip.decompress(raw) if enc == "gzip" else raw
                rec["wire_bytes"] = len(raw)
                rec["bytes"] = len(body)
        except urllib.error.HTTPError as e:
            raw = e.read() or b""
            rec["status"] = e.code
            rec["wire_bytes"] = len(raw)
            rec["bytes"] = len(raw)
            if e.headers.get("Retry-After"):
                rec["retry_after"] = e.headers.get("Retry-After")
            if e.code in (429, 503):
                try:
                    txt = gzip.decompress(raw) if e.headers.get("Content-Encoding") == "gzip" else raw
                    rec["problem"] = txt.decode("utf-8", "replace")[:300]
                except Exception:
                    pass
        except Exception as e:  # timeouts, resets
            rec["status"] = "ERR:" + type(e).__name__
            rec["error"] = str(e)[:200]
        rec["latency"] = round(time.monotonic() - start, 4)
        self.recorder.add(rec)
        return rec["status"], body


def sim_path(sim, rest=""):
    return "/api/v2/data/simulations/" + urllib.parse.quote(str(sim)) + "/jobs/0" + rest


def field_path(sim, variable, time_index):
    q = urllib.parse.urlencode({"variable": variable, "timeIndex": time_index})
    return sim_path(sim, "/field-values?" + q)


def pick_variable(info):
    """The first non-function volume variable, as the trial asks; else the first non-function membrane one."""
    variables = info.get("variables") or []
    for kind in ("volume", "membrane"):
        for v in variables:
            if v.get("kind") == kind and not v.get("function"):
                return v.get("name")
    return None


def parse_json(status, body):
    if status != 200 or body is None:
        return None
    try:
        return json.loads(body)
    except ValueError:
        return None


# ---------------------------------------------------------------- classroom

def heartbeat(client, who, every, stop):
    """AsynchMessageManager signed out: poll now, then `every` s after each poll ends, until the session closes."""
    while not stop.is_set():
        if client.get("announcement", "/api/v2/announcement", "application/json", who)[0] is None:
            return  # the run's request cap is spent
        stop.wait(every)


def desktop(client, index, sim, scrub, scrub_rate, barrier, tables_pool, heartbeat_seconds, stop, beats):
    who = "desktop-%02d" % index
    barrier.wait()
    if heartbeat_seconds > 0:
        beat = threading.Thread(target=heartbeat, args=(client, who, heartbeat_seconds, stop), daemon=True)
        beat.start()
        beats.append(beat)
    opened = time.monotonic()
    statuses = []

    def open_done():
        client.recorder.add_open({"who": who, "t": round(opened - client.t0, 3),
                                  "seconds": round(time.monotonic() - opened, 4), "statuses": statuses})

    status, body = client.get("info", sim_path(sim, "/info"), "application/json", who)
    statuses.append(status)
    info = parse_json(status, body)
    if info is None:
        open_done()
        return
    meshes = info.get("meshes") or [{"meshId": "0"}]
    mesh_id = urllib.parse.quote(str(meshes[0].get("meshId", "0")))
    # The facade: the mesh on the caller's thread, both element tables beside it (3 in flight at most).
    cols = urllib.parse.quote(",".join(MEMBRANE_COLUMNS))
    vol = tables_pool.submit(client.get, "volume-elements",
                             sim_path(sim, "/meshes/%s/volume-elements" % mesh_id), ARROW, who)
    mem = tables_pool.submit(client.get, "membrane-elements",
                             sim_path(sim, "/meshes/%s/membrane-elements?columns=%s" % (mesh_id, cols)), ARROW, who)
    statuses.append(client.get("mesh", sim_path(sim, "/meshes/%s" % mesh_id), "application/json", who)[0])
    statuses.append(vol.result()[0])
    statuses.append(mem.result()[0])
    variable = pick_variable(info)
    times = len(info.get("times") or [])
    if variable is None or times == 0:
        open_done()
        return
    statuses.append(client.get("field-last", field_path(sim, variable, times - 1), ARROW, who)[0])
    open_done()
    interval = 1.0 / scrub_rate if scrub_rate > 0 else 0.0
    for k in range(scrub):
        started = time.monotonic()
        client.get("field-scrub", field_path(sim, variable, k % times), ARROW, who)
        rest = interval - (time.monotonic() - started)
        if rest > 0:
            time.sleep(rest)


def classroom_plan(args):
    """(simulations, data requests per desktop, heartbeat polls per desktop at most, requests in all at most)."""
    sims = [s.strip() for s in args.sims.split(",") if s.strip()]
    per = 5 + args.scrub
    beats = int(args.duration_minutes * 60 / args.heartbeat_seconds) + 1 if args.heartbeat_seconds > 0 else 0
    return sims, per, beats, args.desktops * (per + beats)


def run_classroom(args, client):
    sims, per, beats_each, total = classroom_plan(args)
    barrier = threading.Barrier(args.desktops)
    stop = threading.Event()
    beats = []
    try:
        with concurrent.futures.ThreadPoolExecutor(max_workers=2 * args.desktops) as tables_pool, \
                concurrent.futures.ThreadPoolExecutor(max_workers=args.desktops) as desktops:
            futures = [desktops.submit(desktop, client, i, sims[i % len(sims)], args.scrub, args.scrub_rate, barrier,
                                       tables_pool, args.heartbeat_seconds, stop, beats)
                       for i in range(args.desktops)]
            for f in futures:
                f.result()
        # The desktops stay open, polling, until the scenario's duration has passed (and the reads are done).
        rest = args.duration_minutes * 60 - (time.monotonic() - client.t0)
        if beats and rest > 0:
            print("result reads done at %.1f s; heartbeats continue to %.0f s" % (time.monotonic() - client.t0,
                                                                                 args.duration_minutes * 60), flush=True)
            stop.wait(rest)
    finally:
        stop.set()
        for b in beats:
            b.join(timeout=client.timeout + 5)


# ---------------------------------------------------------------- crawl

def load_sims_file(path):
    sims = []
    with open(path) as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#"):
                sims.append(line)
    return sims


def crawl_plan(args):
    sims = load_sims_file(args.sims_file)
    visits = (args.max_requests + 1) // 2  # 2 requests per simulation
    order = [sims[i % len(sims)] for i in range(visits)]
    return sims, visits, order


def crawl_one(client, pacer, sim, visit, pass_no, stop):
    if stop.is_set():
        return
    who = "crawl"
    pacer.wait()
    status, body = client.get("info", sim_path(sim, "/info"), "application/json", who)
    if status is None:
        stop.set()
        return
    info = parse_json(status, body)
    if info is None:
        return
    variable = pick_variable(info)
    times = len(info.get("times") or [])
    if variable is None or times == 0:
        return
    # A repeat visit (the list is shorter than the run) reads an earlier time, so repeats are not identical reads.
    t = max(0, times - 1 - pass_no)
    pacer.wait()
    if client.get("field", field_path(sim, variable, t), ARROW, who)[0] is None:
        stop.set()


def run_crawl(args, client):
    sims, visits, order = crawl_plan(args)
    pacer = Pacer(args.rate)
    stop = threading.Event()
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.concurrency) as pool:
        futures = [pool.submit(crawl_one, client, pacer, sim, i, i // len(sims), stop) for i, sim in enumerate(order)]
        for f in futures:
            f.result()


# ---------------------------------------------------------------- summary

def pct(values, p):
    if not values:
        return float("nan")
    s = sorted(values)
    k = max(0, min(len(s) - 1, int(round(p / 100.0 * (len(s) - 1)))))
    return s[k]


def status_counts(records):
    by_status = {}
    for r in records:
        by_status[str(r["status"])] = by_status.get(str(r["status"]), 0) + 1
    return ", ".join("%s=%d" % kv for kv in sorted(by_status.items())) or "none"


def summarize_opens(opens):
    """The classroom's opens: how long each desktop waited to see its result (the server may hold a request while
    its anonymous capacity or data share is full, amended 2026-12-04), and whether any open was refused."""
    if not opens:
        return
    secs = [o["seconds"] for o in opens]
    refused = [o for o in opens if any(st in (429, 503) for st in o["statuses"])]
    failed = [o for o in opens if any(st != 200 for st in o["statuses"])]
    print("result opens (info to first field, per desktop): n=%d  p50 %.3f s  p95 %.3f s  max %.3f s; "
          "refused (any 429/503) %d; any non-200 %d" % (len(opens), pct(secs, 50), pct(secs, 95), max(secs),
                                                        len(refused), len(failed)))


def summarize(records, started_utc, elapsed, scenario, opens=None):
    kinds = {}
    for r in records:
        kinds.setdefault(r["kind"], []).append(r)
    beats = kinds.get("announcement", [])
    data = [r for r in records if r["kind"] != "announcement"]
    print()
    print("=== d20-trial %s: %d requests in %.1f s (started %s)" % (scenario, len(records), elapsed, started_utc))
    print("status codes, all: " + status_counts(records))
    if beats:
        print("status codes, result reads: %s" % status_counts(data))
        span = max(r["t"] for r in beats) - min(r["t"] for r in beats)
        print("heartbeat (GET /api/v2/announcement; 404 = no announcement): %d polls, %s; %.2f polls/s from this "
              "address over %.0f s" % (len(beats), status_counts(beats), len(beats) / span if span > 0 else 0, span))
    print("%-18s %6s %9s %9s %9s %12s %12s" % ("kind", "n", "p50 s", "p95 s", "max s", "bytes", "wire bytes"))
    for kind, rs in sorted(kinds.items()):
        lat = [r["latency"] for r in rs]
        print("%-18s %6d %9.3f %9.3f %9.3f %12d %12d" % (
            kind, len(rs), pct(lat, 50), pct(lat, 95), max(lat),
            sum(r.get("bytes", 0) for r in rs), sum(r.get("wire_bytes", 0) for r in rs)))
    summarize_opens(opens)
    total_b = sum(r.get("bytes", 0) for r in records)
    total_w = sum(r.get("wire_bytes", 0) for r in records)
    print("bytes: %d decoded, %d on the wire" % (total_b, total_w))
    limited = [r for r in records if r["status"] in (429, 503)]
    if limited:
        print("REFUSED (429/503): %d (none expected in observe; in enforce none expected for scenario A's opens, "
              "which may wait instead)" % len(limited))
        for r in limited[:10]:
            print("  t=%.2fs %s %s %s Retry-After=%s %s" % (r["t"], r["status"], r["kind"], r["path"],
                                                           r.get("retry_after"), r.get("problem", "")[:160]))
    else:
        print("no 429 or 503 responses")
    others = [r for r in records if r["status"] not in (200, 429, 503)
              and not (r["kind"] == "announcement" and r["status"] == 404)]
    for r in others[:10]:
        print("  non-200: t=%.2fs %s %s %s %s" % (r["t"], r["status"], r["kind"], r["path"], r.get("error", "")))


def main():
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--base-url", default=DEV, help="default: dev (%(default)s)")
    common.add_argument("--i-know", action="store_true", help="allow a base URL other than dev")
    common.add_argument("--dry-run", action="store_true", help="print the plan and send nothing")
    common.add_argument("--timeout", type=float, default=120.0, help="per-request timeout, s")
    common.add_argument("--out", help="write the run (start time, every request) as JSON here, for summarize.py")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="scenario", required=True)
    c = sub.add_parser("classroom", parents=[common],
                       help="N anonymous desktops opening one public result each, together")
    c.add_argument("--desktops", type=int, default=30)
    c.add_argument("--scrub", type=int, default=10, help="field reads in each desktop's time scrub")
    c.add_argument("--scrub-rate", type=float, default=2.0, help="scrub reads per second per desktop")
    c.add_argument("--sims", default=DEFAULT_SIMS, help="comma-separated simulation keys, spread over the desktops")
    c.add_argument("--heartbeat-seconds", type=float, default=60.0,
                   help="each desktop's announcement poll interval (a signed-out AsynchMessageManager's 60 s since #2447); 0 disables it")
    c.add_argument("--duration-minutes", type=float, default=10.0,
                   help="how long the desktops stay open, polling, from the start")
    k = sub.add_parser("crawl", parents=[common], help="one address walking many public simulations: info, then one field")
    k.add_argument("--sims-file", default=os.path.join(HERE, "public-sims-dev.txt"))
    k.add_argument("--max-requests", type=int, default=1500)
    k.add_argument("--rate", type=float, default=10.0, help="request starts per second")
    k.add_argument("--concurrency", type=int, default=4)
    args = ap.parse_args()

    if args.base_url.rstrip("/") != DEV and not args.i_know:
        sys.exit("refusing %s: this tool targets dev (%s) only; pass --i-know to override" % (args.base_url, DEV))

    if args.scenario == "classroom":
        if args.desktops < 1 or args.scrub < 0 or args.heartbeat_seconds < 0 or args.duration_minutes < 0:
            sys.exit("--desktops must be >= 1; --scrub, --heartbeat-seconds and --duration-minutes >= 0")
        sims, per, beats, total = classroom_plan(args)
        plan = ["classroom: %d desktops, started together, over simulations %s" % (args.desktops, ", ".join(sims)),
                "  each: info; mesh + volume-elements + membrane-elements (all %d columns) at once; one volume field at "
                "the last time; %d scrub reads at %.1f/s" % (len(MEMBRANE_COLUMNS), args.scrub, args.scrub_rate),
                "  %d result reads per desktop; at most 3 in flight per desktop (%d in all), plus the heartbeat"
                % (per, 3 * args.desktops),
                ("  heartbeat: GET /api/v2/announcement every %g s per desktop for %g min: at most %d polls each, "
                 "about %.1f/s from this address" % (args.heartbeat_seconds, args.duration_minutes, beats,
                                                     args.desktops / args.heartbeat_seconds))
                if beats else "  heartbeat: off",
                "  at most %d requests in all" % total]
    else:
        if args.max_requests < 1 or args.concurrency < 1:
            sys.exit("--max-requests and --concurrency must be >= 1")
        sims, visits, order = crawl_plan(args)
        total = args.max_requests
        repeats = visits > len(sims)
        plan = ["crawl: up to %d requests (%d simulations visited: info, then one field) at <= %.1f starts/s, "
                "concurrency %d" % (total, visits, args.rate, args.concurrency),
                "  simulations from %s: %d keys%s" % (args.sims_file, len(sims),
                                                     ("; the list is shorter than the run, so keys REPEAT (%.1f passes;"
                                                      " a repeat reads an earlier time)" % (visits / len(sims)))
                                                     if repeats else "")]
    plan.append("  base URL %s; anonymous; VCell-Client: d20-trial, VCell-Client-Version: %s; hard cap %d requests"
                % (args.base_url, args.scenario, HARD_CAP))
    print("\n".join(plan))
    if total > HARD_CAP:
        sys.exit("the plan's %d requests exceed the hard cap of %d; refusing" % (total, HARD_CAP))
    if args.dry_run:
        print("dry run: nothing sent")
        return

    started_utc = datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds")
    print("start: %s" % started_utc, flush=True)
    t0 = time.monotonic()
    budget = Budget(min(total, HARD_CAP))
    recorder = Recorder()
    client = Client(args.base_url, args.scenario, args.timeout, budget, recorder, t0)
    if args.scenario == "classroom":
        run_classroom(args, client)
    else:
        run_crawl(args, client)
    elapsed = time.monotonic() - t0
    records = sorted(recorder.records, key=lambda r: r["t"])
    opens = sorted(recorder.opens, key=lambda o: o["t"])
    summarize(records, started_utc, elapsed, args.scenario, opens)
    if args.out:
        with open(args.out, "w") as f:
            json.dump({"scenario": args.scenario, "start": started_utc, "elapsed": elapsed,
                       "base_url": args.base_url, "args": vars(args), "requests": records,
                       "opens": opens}, f, indent=1)
        print("run written to %s" % args.out)
    print("next: python3 %s report --since <window> --run %s"
          % (os.path.join(HERE, "summarize.py"), args.out or "<run.json>"))


if __name__ == "__main__":
    main()
