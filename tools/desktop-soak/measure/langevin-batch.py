"""D7 dev measurement (non-spatial results design, D7): a Langevin batch's tables, read signed out as the desktop's
facade reads them: the info, then every batch table it lists, in parallel (Arrow). Public fixture
Actin-SpringSaLaD-with-batch. One read every 3 s, so the anonymous budget (D-20) refills between reads; a refusal is
waited out (Retry-After), retried and listed, and its wait is not part of a timing.

    python3 -I tools/desktop-soak/measure/langevin-batch.py
"""
import json, time, urllib.request, urllib.error, gzip, os, math
from concurrent.futures import ThreadPoolExecutor
B = "https://vcell-dev.cam.uchc.edu/api/v2/data/simulations"
SIM = os.environ.get("VCELL_SOAK_BATCH_SIM", "333022406")
REPS = int(os.environ.get("VCELL_SOAK_REPS", "20"))
GAP = 3.0
REFUSED = []
def get(url, accept):
    h = {"Accept": accept, "Accept-Encoding": "gzip", "User-Agent": "vcell-d7-measurement"}
    for attempt in range(5):
        t0 = time.perf_counter()
        try:
            r = urllib.request.urlopen(urllib.request.Request(url, headers=h), timeout=120)
            raw = r.read()
            dec = gzip.decompress(raw) if r.headers.get("Content-Encoding") == "gzip" else raw
            return (time.perf_counter() - t0) * 1000, len(raw), dec
        except urllib.error.HTTPError as e:
            if e.code not in (429, 503) or attempt == 4: raise
            REFUSED.append((time.strftime("%H:%M:%S"), e.code, url.rsplit("/", 1)[-1], json.loads(e.read() or b"{}").get("reason")))
            time.sleep(min(int(e.headers.get("Retry-After") or 2), 30))
def pct(v, p):
    s = sorted(v); return s[int(math.floor(p*(len(s)-1))) if p < .5 else int(math.ceil(p*(len(s)-1)))]
job = f"{B}/{SIM}/jobs/0"
pool = ThreadPoolExecutor(8)
reads, per_table, bytes_ = [], {}, {}
for i in range(REPS):
    start = time.monotonic()
    t0 = time.perf_counter()
    _, _, body = get(f"{job}/info", "application/json")
    tables = [t for t in json.loads(body)["outputs"]["tables"] if t != "values"]
    res = list(pool.map(lambda t: (t, get(f"{job}/tables/{t}", "application/vnd.apache.arrow.stream")), tables))
    reads.append((time.perf_counter() - t0) * 1000)
    for t, (ms, n, _) in res:
        per_table.setdefault(t, []).append(ms); bytes_[t] = n
    time.sleep(max(0, GAP - (time.monotonic() - start)))
warm = reads[1:]
print(f"D7 batch read of {SIM}:0, signed out: info + {len(per_table)} tables in parallel, {REPS} reads")
print(f"| whole read | first {reads[0]:.0f} ms | warm p50 {pct(warm,.5):.0f} / p95 {pct(warm,.95):.0f} / max {max(warm):.0f} ms |")
for t, v in per_table.items():
    w = v[1:]; print(f"| {t} | first {v[0]:.0f} ms | warm p50 {pct(w,.5):.0f} / p95 {pct(w,.95):.0f} ms | {bytes_[t]:,} B |")
print("refused:", len(REFUSED), REFUSED[:5])
