# D-20 observe trial: scripted traffic and the evidence summarizer

Tools for step 3 of [the D-20 design](../../docs/api-v2-anonymous-limits-design.md) (§6.1 row 3): drive known
anonymous traffic at **dev**, whose limiter runs in `observe` mode (it counts and logs what it would refuse, and refuses
nothing), then gather what the limiter saw. The limits are in §3.2 and §4.1; the metrics, log lines and queries in
§5.1–5.3.

- `traffic.py`: the two scenarios, `classroom` and `crawl`. Python 3, standard library only.
- `summarize.py`: `snapshot` (metrics before), `watch` (the gauges' peaks during), `report` (after). Standard library
  plus `kubectl` with the dev kubeconfig (`~/.kube/kubeconfig_vxrails.yaml`, or `$KUBECONFIG`).
- `public-sims-dev.txt`: 98 public spatial (finite volume) simulations on dev, one key per line: `crawl`'s default list.

**Dev and prod share one Oracle schema.** Every request here resolves its simulation against that database, so the load
is deliberately modest: a hard cap of 10,000 requests per run, the crawl paced at 10 requests/s with 4 in flight, and
dev only unless `--i-know` is passed. Do not raise these without a reason.

## The scenarios

Every request is anonymous (no token) and sends `VCell-Client: d20-trial`, `VCell-Client-Version: <scenario>`,
`Accept-Encoding: gzip` and a `User-Agent` of `vcell-d20-trial/1 (...)`. The request lines then carry
`user_agent.name=d20-trial` and `user_agent.version=<scenario>`. The refusal lines carry only `user_agent.original`.
Everything comes from this machine's one address. Each run prints a summary: requests by status, latency p50/p95/max
and bytes (decoded and on the wire) per request kind, any `429`/`503`, and for `classroom` the **opens**: per desktop,
the time from its first request to its first field (p50/p95/max), and how many opens met a `429`/`503`. A `429` in
`observe` means the mode has changed; a `503` can still come from the data area's anonymous shares, which hold in
every mode (and, since 2026-12-04, make a read wait before they refuse it).

### `classroom`: a class of signed-out desktops behind one NAT

N desktops (default 30) start together. Each opens one public result as the desktop's `SimulationDataV2Facade` does,
with at most 3 data requests in flight:

1. `GET …/info`;
2. the mesh: `GET …/meshes/0`, with `volume-elements` and `membrane-elements?columns=<all 14>` beside it (Arrow);
3. one field of the first non-function `volume` variable at the last time (Arrow);
4. a time scrub: K reads (default 10) at time indexes 0, 1, …, at about 2 reads/s.

The desktops are spread over `--sims` (default `8434816,98139290,60128726,28136558`, public on dev).

Beside that, each desktop runs the **heartbeat** of a signed-out session for the whole scenario. `AsynchMessageManager`
polls `GET /api/v2/announcement` as soon as it connects, then 60 s after each poll ends (`SIGNED_OUT_POLL_SECONDS`, 3 s before #2447); a `404` is
"no announcement" and is normal. The desktops stay open, polling, for `--duration-minutes` (default 10).
`--heartbeat-seconds 0` turns the heartbeat off. The summary reports the heartbeat apart from the result reads.

**What it should exercise.** One address (§3.2: keyed by `X-Real-IP`). Since #2447 (2026-12-04): the signed-out
heartbeat is 60 s, `GET /api/v2/announcement` costs 0 tokens, and the per-address concurrency cap is 64 (raised from 16 on 2026-12-05 after this tool's scenario A refused 15 of 20 opens at 16; per-pod caps
10 on `rest`, 5 on `rest-data`). **Dev runs one replica of each, so its burst is 120, half of prod's 240 on 2 pods**;
size the scenarios to dev accordingly.

- **A. Open together (must pass: the opens may wait, but none is refused).** The design's modelled class (§4.1: about
  40 desktops opening one result together on 2 pods, ~5 requests each). On dev's single pods use
  `--desktops 20 --scrub 0`: about 100 data tokens against a burst of 120, plus the heartbeat (0 tokens).
  _Amended 2026-12-04 (lead architect; design §4.1.2), after the first run of A on 8.3.7.12 got 18 immediate `503`s
  from the anonymous worker share (4 of 16) and 14 would-be `capacity` refusals (`rest-data`'s cap of 5)._ With the
  brief queueing built, a request that finds the pod's anonymous capacity or the worker share full **waits** (up to
  10 s each, at most 50 waiting per pod) instead of being refused. So for A:
  - **no `429` or `503`** in the run's summary (`REFUSED (429/503)` absent, `refused (any 429/503) 0` on the opens
    line), and, in `enforce`, no `limited_total{reason="capacity"}` growth; in `observe` that series grows when the simulated wait
    ends without a slot, which is a lower bound of what `enforce` would refuse (design §4.1.2), so confirm in `enforce`;
  - **the wait is measured, not refused**: the run's `result opens` line gives the p50/p95/max time from a desktop's
    first request to its first field, and `info`'s p95 latency includes any wait (the first run: `info` p50 0.8 s,
    p95 3.2 s cold, with no waits). The report gives the server's side: `waits_total{outcome="admitted"}` and the mean
    wait (`capacity waits served`), and the peaks of `vcell_api_anonymous_waiting` and
    `vcell_api_data_anonymous_waiting` (`watch`), which must be back at 0 after the run. **Record the opens' p95** in
    the design (§4) with the result.
- **B. Class scrubbing (measured, not pass/fail).** `--desktops 30 --scrub 10`: 30 people scrubbing time together from
  one address. The design left this open (§4.1: "a class behind one NAT, scrubbing together, could reach 20
  requests/s"); the trial's would-be refusals by reason say whether the 3 tokens/s rate is too tight for it.
- The heartbeat alone (30 desktops, one poll per 60 s, 0 tokens) must produce no rate or hourly refusals in either.
- **Size debit**: small, because these 2D and 3D fields are under 10⁶ values (1 token each).

### `crawl`: one address walking public results

For each key of `--sims-file` (default `public-sims-dev.txt`): `info`, then one field (the first non-function volume
variable, else membrane, at the last time). It is bounded by `--max-requests` (default 1500) and paced to `--rate`
request starts per second (default 10), with `--concurrency` 4. **The list has 98 keys, so a full run of 1,500
requests (750 simulations) visits each key about 7.7 times.** A repeat visit reads one time earlier, so repeats are not
identical reads. The distinct-simulations-per-hour signal (§5.3) will read about 98, not 750.

**What it should exercise:** the burst (120) within the first ~15 s, then the rate (3 tokens/s against up to 10/s),
then the hourly bucket (3,000/h) if it runs long enough (**must be refused**: `rate` refusals within the first
minute). Its concurrency of 4 is under the per-address cap of 64, so `concurrency` refusals should not appear. Some of the larger 3D fields are over 8 MB and add a size debit (it shows as
`tokens_total` growing faster than `requests_total`).

## Commands

From the repo root. Use a scratch directory for the files (`$D` below).

```bash
D=/tmp/d20 && mkdir -p $D
T=tools/d20-trial

# check the plan first
python3 $T/traffic.py classroom --dry-run
python3 $T/traffic.py crawl --dry-run

# 1. before
python3 $T/summarize.py snapshot --out $D/before-classroom.json
# 2. the gauges' peaks, in the background, a bit longer than the run
python3 $T/summarize.py watch --out $D/watch-classroom.json --duration 720 &
# 3. the run (scenario B shown; scenario A: --desktops 20 --scrub 0): heartbeat 60 s, open 10 min
python3 $T/traffic.py classroom --out $D/classroom.json
# 4. at least 6 minutes after the run ends (refusal windows close 5 min after they open), then
python3 $T/summarize.py report --since 30m --before $D/before-classroom.json \
    --run $D/classroom.json --watch $D/watch-classroom.json

# the crawl, the same way
python3 $T/summarize.py snapshot --out $D/before-crawl.json
python3 $T/summarize.py watch --out $D/watch-crawl.json --duration 600 &
python3 $T/traffic.py crawl --out $D/crawl.json            # 1,500 requests at <= 10/s: ~3-5 min
python3 $T/summarize.py report --since 30m --before $D/before-crawl.json --run $D/crawl.json --watch $D/watch-crawl.json
```

Run the scenarios one after the other, not together, and leave several minutes between them: both come from the same
address, and the buckets of one would carry into the other. An idle address refills its burst in 40 s and its hourly
bucket in an hour; a `rest`/`rest-data` restart starts every bucket full again. The tiny versions used to test the
tools are `classroom --desktops 2 --scrub 2 --heartbeat-seconds 3 --duration-minutes 1` (a fast heartbeat just to exercise it) and `crawl --max-requests 10`.

## Reading the report

`summarize.py report` prints four sections.

- **metrics**: every `application_vcell_api_anonymous_*` and `application_vcell_api_data_anonymous_*` series of each
  `rest` and `rest-data` pod, with its delta against `--before` (counters) or its value now (gauges). Scraped with
  `kubectl exec <pod> -- curl http://localhost:80/q/metrics` (curl is on the image; Quarkus serves metrics on port
  80). The SmallRye prefix `application_` is dropped in the output. Read:
  - `requests_total` per area: the anonymous requests admitted. A would-be refusal in `observe` takes no tokens and is
    **not** counted here (design §6.1.1, default 3), so `requests_total` + `limited_total` ≈ the requests sent;
  - `tokens_total − requests_total`: the size debit (on routes of weight 1);
  - `limited_total{reason,mode="observe"}`: would-be refusals by reason (`rate`, `hourly`, `concurrency`,
    `capacity`). A series exists only after its first refusal, so "no series yet" means zero.
- **request lines**: the `RequestLogLine` lines from `kubectl logs --since`, from the run's start if `--run` is given.
  The d20-trial lines by version, deployment and status, and by route. Then **requests and tokens per address** over
  every anonymous line (`client.ip` is only on anonymous lines). Tokens here are the up-front charge: 1 per request, 10
  per heavy v1 route. The size debit is not in the logs; use the `tokens_total` delta for it.
- **would-be refusals**: the `anonymous-limit` lines (`event.reason`, `mode`, `event.count`, `client.ip`,
  `event.start`/`end`, the window's first `url.path`), summed by reason. With `--run` or `--start`, the first refusal's
  time relative to the run's start. **A window is written only when it closes**: 5 minutes after its first refusal,
  found by the 60 s sweep (or by the next refusal of its key after that, or at shutdown). So a report run sooner than
  about 6 minutes after the last refusal is missing lines. The `limited_total` delta is current at once, so use it for
  the counts and the lines for when and from whom.
- **gauges**: the peaks `watch` saw (`inflight`, `tracked_clients`, `workers_busy`, `inflight_bytes`, and since
  2026-12-04 the queues `vcell_api_anonymous_waiting` and `vcell_api_data_anonymous_waiting`) and when. The metrics
  section also prints, per pod, `capacity waits served` and their mean wait (from `waits_total` and
  `wait_milliseconds_total`).
  `watch` runs one `kubectl exec` per pod, which loops in the pod and reads the metrics every `--interval` s (default
  0.5). A peak shorter than that can be missed.

`kubectl logs` covers only the current pods' containers. If a pod restarted during the run, its earlier lines are in
Loki only (below).

## LogQL queries (design §5.3) for Loki

For the `loki-query` skill or `logcli` (tenant `uchc`, namespace `dev`; on prod use `namespace="prod"`). The request and
refusal fields are nested under `mdc`, so they are extracted with `json` expressions. Each was run against dev on
2026-12-04 with `logcli instant-query` and returned the tiny tests' traffic (the heavy-route query parses and returned
nothing, as no heavy route was used). Use
`instant-query` for a total over the window and `query` with `--step` for a series.

```logql
# Anonymous requests per address per hour: the top 20
topk(20, sum by (ip) (count_over_time({namespace="dev", container=~"rest|rest-data"} |= "RequestLogLine"
  | json ip="mdc[\"client.ip\"]" | ip!="" [1h])))

# Heavy v1 requests per address per hour (each costs 10 tokens; every other anonymous request costs 1, so tokens
# up front = the count above + 9 x this)
topk(20, sum by (ip) (count_over_time({namespace="dev", container="rest"} |= "RequestLogLine"
  | json ip="mdc[\"client.ip\"]", route="mdc[\"http.route\"]", method="mdc[\"http.request.method\"]"
  | ip!="" | method="GET" | route=~"/api/v1/bioModel/\\{bioModelID\\}(/vcml_download)?|/api/v1/vcInfoContainer" [1h])))

# Distinct simulations per address per hour (above 200 is a crawl, style §8.5)
count by (ip) (sum by (ip, sim) (count_over_time({namespace="dev", container=~"rest|rest-data"} |= "RequestLogLine"
  | json ip="mdc[\"client.ip\"]" | ip!="" | regexp "/simulations/(?P<sim>[0-9]+)/" [1h])))

# Would-be refusals in observe mode, by reason (which bucket binds), summing each window's count
sum by (reason, mode) (sum_over_time({namespace="dev", container=~"rest|rest-data"} |= "anonymous-limit"
  | json reason="mdc[\"event.reason\"]", mode="mdc[\"mode\"]", n="mdc[\"event.count\"]" | unwrap n [1h]))

# The same per address
sum by (ip, reason) (sum_over_time({namespace="dev", container=~"rest|rest-data"} |= "anonymous-limit"
  | json ip="mdc[\"client.ip\"]", reason="mdc[\"event.reason\"]", n="mdc[\"event.count\"]" | unwrap n [1h]))

# Anonymous desktop traffic against everything else, by version (AA §6.4); d20-trial is this tool
sum by (ua, ver) (count_over_time({namespace="dev", container=~"rest|rest-data"} |= "RequestLogLine"
  | json ip="mdc[\"client.ip\"]", ua="mdc[\"user_agent.name\"]", ver="mdc[\"user_agent.version\"]" | ip!="" [1h]))
```

## What dev does not reproduce

- **One replica each** of `rest` and `rest-data` (prod plans 2): every per-pod number is the whole limit here, so
  refusals come at about half the load they would on 2 pods.
- **No ingress guard (layer 1) on dev yet.** `vcell-api-v2-data-ingress` carries no `limit-rps`/`limit-connections`
  annotations (§4.3), so nothing in front of the app refuses the crawl's 10/s.
- **Two desktops already exceed the per-address concurrency.** One desktop opening a mesh has 3 requests in flight
  (the mesh and its two tables), so two opening together from one address have 6, against 4. The tiny test
  (`classroom --desktops 2`) logged 1 and then 2 `concurrency` would-be refusals on `rest-data`. In the real desktop the
  heartbeat runs beside those 3, so one desktop alone can reach 4.
- **The heartbeat lands on `rest`** (`/api/v2/announcement`, area `core`), the result reads on `rest-data`: each
  deployment has its own buckets, so the heartbeat and the result reads do not draw on the same budget.
- **The trial's address is not a real client's.** Dev logs this machine as `client.ip=10.90.14.204` (an internal
  address of the campus network). That is fine for a trial from one address, but it is not the §3.1 client-address
  check, which is a separate step.
