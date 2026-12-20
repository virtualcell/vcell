"""P2/P3 dev measurement (exports and post-processing design 7.4): the post-processing image (P2) and pixel time series
(P3) of the public Tutorial_FRAP_with_microscopy fixtures, read signed out over /api/v2 as the desktop reads them
(Arrow), one request a second, 20 reads each; the first read is reported apart (cold).

    python3 -I tools/desktop-soak/measure/post-processing.py

Signed out it is an anonymous caller (D-20): the 3D time-series reads are charged by size and empty the address's
token bucket, so some requests are refused 429 "rate". Each refusal is waited out (Retry-After) and retried, listed
at the end, and its wait is not part of any timing. Needs dev to be reachable (the VPN).
"""
import json, time, urllib.request, gzip, sys, random
B = "https://vcell-dev.cam.uchc.edu/api/v2/data/simulations"
SIMS = {"2D psf": 333000655, "3D psf": 333000658, "3D projection": 333000661}
REPS = int(__import__("os").environ.get("VCELL_SOAK_REPS", "20"))
nxt = [0.0]
REFUSED = []
INFO = []
import urllib.error
def pace():
    now = time.monotonic(); start = max(now, nxt[0]); nxt[0] = start + 1.0
    if start > now: time.sleep(start - now)
def req(url, accept, body=None):
    pace()
    h = {"Accept": accept, "Accept-Encoding": "gzip", "User-Agent": "vcell-pp-measurement"}
    data = None
    if body is not None:
        data = json.dumps(body).encode(); h["Content-Type"] = "application/json"
    for attempt in range(5):
        t0 = time.perf_counter()
        try:
            r = urllib.request.urlopen(urllib.request.Request(url, data=data, headers=h), timeout=120)
            break
        except urllib.error.HTTPError as e:
            if e.code not in (429, 503) or attempt == 4: raise
            REFUSED.append((time.strftime("%H:%M:%S"), e.code, url.split("/api/v2/data/simulations/")[1][:60], e.headers.get("Retry-After"), e.read()[:400].decode(errors="replace")))
            time.sleep(min(int(e.headers.get("Retry-After") or 2), 30)); pace()
    raw = r.read()
    dec = gzip.decompress(raw) if r.headers.get("Content-Encoding") == "gzip" else raw
    if accept == "application/json": json.loads(dec); INFO.append(dec)
    return (time.perf_counter() - t0) * 1000, len(raw), r.status
def pct(v, p):
    s = sorted(v); import math
    return s[int(math.floor(p*(len(s)-1))) if p < .5 else int(math.ceil(p*(len(s)-1)))]
out = []
for label, sid in SIMS.items():
    job = f"{B}/{sid}/jobs/0/post-processing"
    INFO.clear(); req(job, "application/json"); info = json.loads(INFO[0])
    img = info["images"][0]; n = img["sizeX"]*img["sizeY"]*img["sizeZ"]; nt = len(info["times"])
    # P2: one image per read, walking the times as a slider would (time i % nt), Arrow as the desktop reads it
    p2 = [req(f"{job}/images/{img['name']}?timeIndex={i % nt}", "application/vnd.apache.arrow.stream") for i in range(REPS)]
    # P3: 6 pixels (centre and around it) over every time
    c = n // 2
    idx = sorted({c, c+1, c-1, c+img["sizeX"], c-img["sizeX"], 0})
    body = {"variables": [img["name"]], "indices": [idx], "fromTimeIndex": 0, "toTimeIndex": nt-1}
    p3 = [req(f"{job}/time-series/query", "application/vnd.apache.arrow.stream", body) for _ in range(REPS)]
    for item, s in (("P2 image (" + f"{n:,} values" + ")", p2), ("P3 time series (6 pixels x %d times)" % nt, p3)):
        ms = [x[0] for x in s]; warm = ms[1:]
        out.append(f"| {label} {sid}:0 | {item} | {ms[0]:.0f} | {pct(warm,.5):.0f} | {pct(warm,.95):.0f} | {max(warm):.0f} | {s[1][1]:,} |")
print("| Fixture | Read | first ms | warm p50 | warm p95 | warm max | wire bytes |")
print("|---|---|---|---|---|---|---|")
print("\n".join(out))
print("refused:", len(REFUSED))
for r in REFUSED: print(" ", r)
