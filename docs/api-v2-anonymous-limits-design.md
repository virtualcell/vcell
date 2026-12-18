# API v2: limits for anonymous callers (D-20 design)

**Status: decided 2026-12-03 (lead architect); D20-12 amended 2026-12-04 (the trial is scripted traffic plus a prod-log check, not a few days on dev, §6.2) and its gate **closed (lead architect, 2026-12-05)**, results in §4.1.3; D20-4's per-address concurrency **amended to 64 (lead architect, 2026-12-05)** after the trial's classroom burst (§4.1.3); D20-4 and D20-5 amended 2026-12-04 (16 requests in progress per address, not 4; `GET /api/v2/announcement` costs 0 tokens; the classroom finding of §4.1.1); D20-6 and D20-7 amended 2026-12-04 (a
full anonymous capacity or worker share (and, since the trial on 8.3.7.13, the secondary-storage share) makes a request wait briefly instead of refusing it, and the desktop retries a
`503` with `Retry-After`; the trial's burst finding of §4.1.2); every limit, the `Retry-After`s and route weights included, a runtime setting
tunable per site in vcell-fluxcd (§4.5, amended 2026-12-04).** D20-1 to D20-16 are decided (§8): D20-2, D20-12, D20-13 and D20-14 as
ruled after the plan-conformance review of #2419, D20-16 (stage B, dedicated data pods) added by the lead architect,
and the rest as their recommended defaults. ~~**Step 1, the anonymous limiter, is built** (§6.1.1); steps 2 and 3
are not.~~ _Updated 2026-12-16:_ **steps 1 and 2 are built**, the anonymous limiter (#2436, §6.1.1) and the data-area
shares (#2435, §6.1.2). Step 3's dev part is done: stage B on dev (vcell-fluxcd #76), the ingress guard on dev
(vcell-fluxcd #82, §4.1.4) and the trial (§4.1.3); prod's configuration is in vcell-fluxcd #75, which merges at the
cutover. It is the Phase 3 build step that decision
F of 2026-12-03 asks for ("limits and quotas for anonymous reads"; plan
[`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §3.0 D-20 and Phase 3). It is a prerequisite for
turning anonymous data reads on in prod (`VCELL_API_DATA_ANONYMOUS`, DM-22 in
[`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md)).

**Goal (lead architect, 2026-12-03).** Anonymous result viewing on the master-line prod release, so that people who
are not signed in keep what 8.1 guests can do today, from the day of the cutover. D-20 must therefore be buildable in
about 1–2 weeks, and must be in place, and tried on dev, before the release is cut. Heavy load on the data endpoints
must not take down the main endpoints (D20-16).

**Related records.** Style guide [`api-style-guide.md`](api-style-guide.md) §7 (observability), §8.3 (rate, quota and
cost limits), §8.4 (`ETag`), §8.5 (watching for patterns), §9.2 (`429`, `503`), §10.3 (anonymous callers get the
strictest tier). DM-9, DM-13, DM-19, DM-22, DM-23 (dataset metadata). FM-2, FM-12, FM-15 and the budgets of §4.3 of
[`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md). AA-3, §4.3 and §6.4 of
[`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md). §4.2 and HV-17 (`too-many-requests`) of
[`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md). Items 3, 9 and **13** of "Before the first prod release
from the master line" in [`RELEASING.md`](RELEASING.md), and its block "Decided for the first master-line release"
(#2418, `a4cb81d8ce`). Item 13 (lead architect, 2026-12-03) makes **D-20 and field values steps 7–10 prerequisites of
the master-line release**, so that prod can set `VCELL_API_DATA_ANONYMOUS=true` and desktops that are not signed in keep
viewing public results as 8.1 guests do. The block fixes the release window (early to mid January) and records #75's
content as approved, with vcell-fluxcd #52 (`/api/v0/` on its own Ingress, with the crawler refusal) folded in. Plan §9
(crawling risk).

Code references are against `master` at `84f1d6c1b7`. vcell-fluxcd references are against `main` at `1b5a3bf` and
PR #75 (prod's master-line configuration, content approved, not merged) at `d803f37`. Where a statement was read and
not run, the text says so. §9 lists what could not be verified.

---

## 1. Summary

- **Dedicated data pods (stage B, D20-16).** `/api/v2/data/` is routed by ingress path to a separate `rest-data`
  deployment (`vcell.api.areas=data`); the main `rest` deployment serves the core area only. Data load, anonymous or
  not, can then never take down the main endpoints.
- **Three layers on top, from cheap to precise.** (1) A coarse per-address flood guard in ingress-nginx, on the data
  route's own Ingress. (2) In vcell-rest, a per-pod limiter for **anonymous callers** (no token, or a login with no
  linked VCell account): cost-weighted token buckets per client address, plus a per-address and a per-pod concurrency
  cap. (3) Inside the data area, **anonymous sub-budgets** of the existing per-pod budgets (storage workers, in-flight
  bytes). Anonymous traffic, however many addresses it comes from, can then never take the data capacity that
  signed-in users need.
- **No shared limiter state.** Each pod keeps its own state in memory. The numbers are per pod and are chosen so that
  the total over 2 pods is the intended limit (§3.2). No database table, no Redis, no DDL.
- **The client address is `X-Real-IP`.** ingress-nginx sets it to the TCP peer and overwrites any value the client
  sends. The ingress logs show the real public addresses of crawlers. One check on the live cluster remains (§3.1).
- **Over a caller's share:** `429 too-many-requests` (the catalogue type HV-17 decided) with `Retry-After`, which is
  usually 1–3 s. The desktop already waits for it and retries once (#2404). **Over the pod's anonymous capacity:**
  `503 service-unavailable` with `Retry-After`, as a full worker pool answers today (DM-9). _Amended 2026-12-04 (lead
  architect), §4.1.2:_ a request within its address's share that finds the pod's anonymous capacity, or the anonymous
  worker share, full **waits** up to 10 s for a slot (at most 50 waiting per pod) and gets that `503` only after; the
  desktop retries such a `503` up to twice.
- **Response caching is unchanged.** `ETag` and `Cache-Control: private, no-cache` (DM-13) already make revalidation
  cheap. No shared HTTP cache in front of results.
- **Build plan: 3 steps, about 1.5 weeks.** Step 1 is the limiter and the `429` type. Step 2 is the data-area
  sub-budgets and cost weights. Step 3 is stage B's configuration and a trial on dev in `observe` mode with
  field-values step 9 deployed. ~~The release is cut only after that trial~~ _the trial's gate closed 2026-12-05, §4.1.3_ (D20-12). **The cutover change itself
  sets `VCELL_API_DATA_ANONYMOUS=true`** on prod, with the limiter in `enforce` (D20-13).

---

## 2. What to protect, and against what

### 2.1 What to protect

| Resource | How anonymous traffic uses it | What bounds it today | Gap |
|---|---|---|---|
| **Memory of rest pods** (1000 Mi limit; prod 2 replicas from #75 item 9) | field and mesh-table arrays, Arrow buffers, JSON boxing, the `Cachetable` and the field cache | `inflight-bytes` 256 MB, `arrow-max-bytes` 256 MB, `field-max-values` 2²⁴, `json-max-values` 100,000, `field-cache-bytes` 64 MB, `cacheBytes` (FM §4.3, DM-19). All per pod, shared by every caller | anonymous callers can hold the whole budget, and signed-in reads then get `503` |
| **CPU of rest pods** | function evaluation, Arrow and JSON encoding, gzip, VCML parsing on v1 anonymous routes | the worker pool (16) for storage reads only | v1 routes and request floods are unbounded |
| **NFS reads** (primary and secondary storage) | every dataset, mesh and field read | `workers` 16, `secondary-workers` 4, `timeout` 30 s (DM-9) | anonymous callers can hold all 16 workers |
| **Database** (shared Oracle; each pod's pool has up to 20 connections, Agroal's default) | resolution of every data request (simulation row, `canReadResults`, job row; dataset metadata §2.7), v1 summaries, `vcInfoContainer`. A `404` for an unknown id still costs a query | `AccessPolicy`'s 60 s decision cache (`AccessPolicy.java:94-99`); nothing else | many anonymous requests at once can hold most of a pod's pool |
| **Fairness for signed-in users** | — | nothing | the gaps above all end here: today an anonymous flood degrades signed-in users first |

The ingress node itself is also at risk. On 2026-11-08 a crawler drove prod's `api` pods into an out-of-memory loop.
nginx's error logging then grew the controller to 29 GiB, and the one DMZ node, `k8s-in-01`, went NotReady for 18.5 h.
The 2 GiB memory limit on the controller (vcell-fluxcd `kustomize/rke2/rke2-ingress-nginx-helmchartconfig.yaml`) now
bounds that. **The lesson for D-20: no layer may answer a flood with a flood of log lines.** Every refusal log here is
windowed (§5.2).

### 2.2 Threat model

| Threat | Looks like | Which layer stops it |
|---|---|---|
| **Honest crawler** (identifies itself, reads `robots.txt`) | Googlebot, Bingbot | `robots.txt` already disallows `/api/` (`webapp-ng/src/robots.txt`). It never comes |
| **Dishonest crawler, one or few addresses** | PetalBot with a browser user agent from 114.119.x.x; `ElevenlabsCrawl`; `node-fetch` (2026-10-30, 2026-11-08) | the per-address buckets (layer 2) and the ingress guard (layer 1). A user-agent refusal stops the ones that name themselves (layer 1, as #75 does for `/api/v0/`) |
| **Dishonest crawler, many addresses** (one request per address) | the distributed crawl that led to prod's global export limit (`vcell_export`, keyed by `$host`) | per-address limits do not help. The **per-pod anonymous caps** (layer 2's concurrency cap, layer 3's sub-budgets) bound the total, so signed-in users keep their share. Anonymous users share what is left |
| **One heavy anonymous user** (a script reading every time of every variable) | a steady stream from one address, often large fields | the buckets and their cost weights; the per-address concurrency cap; the anonymous byte budget. `field-max-values` and the JSON cap, as today |
| **Many anonymous users** (a class, a workshop, a link that went viral) | many addresses, or **many desktops behind one NAT** | per-pod caps bound the total. A classroom behind one address shares one bucket (AA §6.4). The burst is sized so that a class can open a model, but a class that scrubs time together is throttled to the sustained rate (§4.1). Signing in, which is free, removes the anonymous limits |
| **Data load of any kind** (anonymous or signed in) starving the main API | heavy field reads holding a pod's memory, threads or storage workers while desktops poll events and save models | **stage B** (D20-16, §3.6): the data area runs in its own `rest-data` pods, so the core endpoints never share its budgets |
| **A client bug that loops** (signed in or not) | the same request many times a second from one address | anonymous: the buckets. Signed in: only the ingress guard (layer 1). Per-identity limits for signed-in callers are not part of D-20 (D20-14) |

Out of scope: denial of service at the network level (the university's firewall handles that) and `/api/v0` (the
legacy `api` pod; #75 moves it to its own Ingress with a crawler refusal, and it retires in Phase 8).

---

## 3. Options and trade-offs

### 3.1 Layer 1: ingress-level limits by client address

**Does the real client address reach nginx?** Very likely yes:

- **Live evidence (2026-11-09):** the ingress-nginx logs in Loki (namespace `kube-system`) recorded public crawler
  addresses during the outage investigation (Huawei's 114.119.x.x, 111.225.214.188). The default log format starts
  with `$remote_addr`, so nginx sees the real peer. There is no SNAT in front of `k8s-in-01`.
- **Configuration (read):** the HelmChartConfig sets neither `use-forwarded-headers` nor `use-proxy-protocol`, so
  `$remote_addr` is the TCP peer, not a header a client can forge.
- **Not yet checked:** a request from a known address, with its log line looked up. PR #75's comment on the v0
  Ingress ("Settle that before adding limits") asks for this check. It is step 3's first item (§6).

**Does it reach Quarkus?** Not as the peer address. vcell-rest sees the controller pod as its peer, and
`application.properties` sets no `quarkus.http.proxy.*`. But ingress-nginx's template (`nginx.tmpl` at
`controller-v1.12.6`, read; the cluster runs `v1.12.6-hardened1`) sets, for every proxied request:

```
proxy_set_header X-Real-IP       $remote_addr;
proxy_set_header X-Forwarded-For $remote_addr;   # when use-forwarded-headers is off
```

Both headers **replace** whatever the client sent. So vcell-rest can key on `X-Real-IP` (D20-3). The `rest` Service is
a ClusterIP Service with no other way in from outside (vcell-fluxcd `base/rest.yaml`). Only pods inside the cluster
could send a forged value, and they are VCell's own. Quarkus's forwarded-header support
(`quarkus.http.proxy.proxy-address-forwarding`) is not needed. Turning it on would change the peer address for all
code, and with some settings it trusts the *first* `X-Forwarded-For` entry. The limiter reads `X-Real-IP` itself
instead.

**What ingress-nginx offers.** The `nginx.ingress.kubernetes.io/limit-rps`, `limit-rpm`, `limit-connections`,
`limit-burst-multiplier` and `limit-whitelist` annotations. They are keyed on `$binary_remote_addr` and apply to
**every path of the Ingress object** that carries them. Their status code is the controller-wide
`limit-req-status-code`, `503` by default. A `configuration-snippet` can set `limit_req_status 429;`, as prod's
`vcell-ingress` already does for exports.

| | For | Against |
|---|---|---|
| **Ingress guard** | refuses a flood before it reaches Java (no thread, no TLS work in the pod, no log line in vcell-rest). One controller carries all external traffic, so its limit is global | cannot tell anonymous callers from signed-in ones (a snippet `map` on `$http_authorization` could, but only in the cluster-wide `http-snippet`, which is applied by hand and can take every site down at once). Refusals are HTML, not problem details, and carry no `Retry-After` (the desktop then waits its default 1 s). Not cost-aware. Annotations apply to a whole Ingress object |
| **No ingress guard** | nothing to configure in the cluster | a looping signed-in client or a raw flood reaches the pod |

**Decided (D20-10, with D20-16):** a **separate Ingress object, `vcell-api-v2-data-ingress`, for `/api/v2/data/`
only**, routing to the `rest-data` Service (stage B, §3.6), with generous limits for every caller and the same crawler
user-agent refusal as #75's v0 Ingress. nginx merges Ingresses for one host, and the longer prefix wins over
`vcell-ingress`'s `/api/v2/`, which keeps routing the core area to `rest`. The core API (event polling, run status, the
webapp at `/`) is untouched. It is part of stage B's configuration (§3.6). Numbers in §4.3. _Amended 2026-12-06 (lead architect), G1: the guard is added, with `limit-connections` at least 64 (the 30-desktop classroom held about 60 requests in flight), dev first; other values as decided unless the dev trial says otherwise. Accepted 2026-12-09 (lead architect): 40 rps, burst ×5 (200), 96 connections, from the trial in §4.1.4._

### 3.2 Layer 2: an app-level token bucket per address, per pod

A JAX-RS `@ServerRequestFilter` in vcell-rest for `/api/v1/**` and `/api/v2/**`, on both deployments (each limits the
routes it serves). It runs after proactive authentication, so it can see whether a valid token was sent. It applies
to **anonymous callers**: requests without a token, and requests whose token has no linked VCell account (D20-2,
below). It holds, per client address:

- **two token buckets** (D20-4): a *burst* bucket (capacity 120, refilled at 3 tokens/s) and an *hourly* bucket
  (capacity 3,000, refilled continuously at 3,000 per hour). Together they allow interactive bursts and about 20
  minutes at 3 requests/s, then cap sustained use at about 0.83 tokens/s per pod. A request takes its tokens from
  both buckets, or from neither;
- **a concurrency count** (at most 64 anonymous requests in progress per address per pod; _amended 2026-12-04 from
  4 to 16, and 2026-12-05 to 64_, §4.1.1, §4.1.3). On `rest-data` the pod's cap of 5 is lower, so there one address is in effect bounded by the pod's cap;

and per pod:

- **an anonymous concurrency cap** (at most 10 anonymous requests in progress on `rest`, **5 on `rest-data`**, decided 2026-12-03 with stage B), half of the pod's database pool, so
  anonymous resolution can never hold most of the pool.

The counts are released from the response's end handler. This is the release pattern that `MeshResource` and
`FieldValuesResource` already use (field values design §9, steps 5 and 6), with the same lesson: register the release
before any work, and release at once if the response has already ended.

**Per pod, with 2 replicas.** ingress-nginx spreads requests over the endpoints per request (round robin by default),
so a client's requests split about evenly between the pods. The effective limit is then about 2× the per-pod
numbers: a burst of about 240 and about 6,000 tokens an hour. When a pod restarts, its buckets start full again; this
costs little. When the data area is split into its own deployment (stage B, DM-18), the per-pod numbers are worked
out again for `rest-data`'s replica count (§3.6); the core deployment keeps its own buckets for the core and v1
routes it serves.

| Where to keep the state | For | Against |
|---|---|---|
| **In memory, per pod** (decided, D20-1) | no dependency, no DDL, no network round trip on each request; correct to within the replica factor | the limits are approximate (×replicas); a restart forgets them |
| Shared Oracle table | exact across pods | a write on the shared prod database for every anonymous request. That is the load we want to shed, and DDL needs the lead architect's OK. Rejected |
| Redis or Infinispan | exact | a new stateful service to run on every site. Out of proportion for 2 replicas. Rejected |
| ingress-nginx only | global by construction | cannot tell the caller class or the cost (§3.1) |

**The map of addresses** is a bounded Guava cache (Guava is already on rest's classpath through `AccessPolicy`). It
holds at most `tracked-clients` entries (50,000, about 7 MB), which expire 1 hour after last use. An evicted address
starts again with full buckets. An attacker with more than 50,000 addresses gains nothing from this, because the
per-pod caps still hold. An IPv6 address is keyed by its /64 prefix, since one host commonly holds a whole /64
(D20-3).

**Cost weights** (D20-5). The style guide asks for expensive endpoints to be weighted (§8.3). The filter cannot know
a field's size before resolution, so cost is charged in two parts:

- **Up front, by route:** 1 token for every request, including `304`, `404` and every `4xx`, because each one costs
  database queries. 10 tokens for the few anonymous v1 routes that parse a whole document or compute:
  `GET /api/v1/bioModel/{id}`, `…/vcml_download`, `GET /api/v1/vcInfoContainer`, `POST /api/v1/solver/*`; and
  `POST /api/v2/support/error-reports` (CD-118, #2545), because each report is an email to VCell support.
  `GET /api/v2/version` is exempt, like the `426` gate exempts it, so a refused client can always read why.
  **`GET /api/v2/announcement` costs 0 tokens** (_amended 2026-12-04_, §4.1.1): it is the heartbeat of every desktop
  that is not signed in, so a classroom behind one address must not spend its budget on it. Unlike `/version` it is not
  exempt: it is still admitted through the limiter, so it holds a per-address and a per-pod concurrency slot while it
  runs (and can be refused for concurrency or the pod's capacity), and it is counted in
  `vcell_api_anonymous_requests_total` and logged like any anonymous request. It is never refused for `rate` or
  `hourly`. `HEAD` costs what `GET` costs, here as on the heavy routes.
- **Afterwards, by size:** when a data read has sized its byte reservation (field values, mesh tables), it debits
  1 more token for every 8 MB reserved (8 MB is 10⁶ float64 values, the hosted viewer's weight unit, §4.2). The
  debit happens **after** the request is admitted, and the bucket may go negative. So a request is never refused
  half-way, and a client that has just read a 10⁷-value field waits about 3 s before its next request. Small fields
  (under 10⁶ values, which is every 2D field and most 3D ones in the fixtures) cost 1 token.

**Who counts as anonymous** (D20-2, decided 2026-12-03). A request with no token, **and a request whose token has no
linked VCell account**, which the data endpoints already read as anonymous (DM-15). Only callers linked to a VCell user
are exempt. Both go through the limiter and use the anonymous data shares (layer 3); a login without a linked account
is keyed by its client address like any other anonymous caller.

How the filter tells them apart: for a request with a valid token, it asks the identity mapping whether the token's
(issuer, subject) is linked to a VCell user (`Callers`' lookup, `UserRestService.getUserIdentities`). The answer is
kept in a bounded cache keyed by (issuer, subject) for 60 s, at most 10,000 entries, the same lifetime and kind of
cache as `AccessPolicy`'s decisions. So a token costs **one cached account lookup**, an indexed query on a miss, which
is what `AccessPolicy` already pays for its own caching. A lookup that fails is not cached and the request is treated
as signed in, so a database blip never turns a user into an anonymous caller; the endpoint's own resolution then
answers as it does today.

### 3.3 Layer 3: anonymous sub-budgets inside the data area

The data area's budgets bound the pod. They do not divide it. Step 2 gives anonymous reads (every read whose resolved
caller is `null`: no token, or an unlinked login) a **smaller share of each budget**, taken **in addition to** the
pod-wide permit:

| Budget | Pod-wide (FM §4.3, DM-9) | Anonymous share (D20-6) | Signed-in users always keep |
|---|---|---|---|
| storage workers | 16 | **4** (`anonymous-workers`) | 12 |
| in-flight bytes | 256 MB | **96 MB** (`anonymous-inflight-bytes`) | 160 MB |
| secondary-storage workers | 4 | taken within the 4 above | — |
| JSON values per response | 100,000 (FM-2) | unchanged | — |
| field size | 2²⁴ values (`field-max-values`) | unchanged; an anonymous read larger than its byte share is `413 too-large` with "sign in to read fields this large" | — |
| saved times per time-series or region-statistics request | 512 (`time-series.max-times`; _decided 2026-12-18 (lead architect): 512 saved-time files per request_; time-series design §5.2) | unchanged; above it `413 too-large` with `maxTimes` | — |

- **What 96 MB admits, and the gap against 8.1 guests.** FM §4.3's reservation counts `8 × values` for the field
  **and** its masks, a 16 MB Arrow batch buffer per stream, and, while a function of k arguments is evaluated, k + 1
  arrays. So:
  - a **stored field** of 10⁷ values reserves 80 MB plus its masks plus 16 MB: **right at 96 MB**, and over it with a
    subdomain or a mask. Stored fields above roughly 10⁷ values need sign-in;
  - a **function of one argument** holds two arrays while it is evaluated, so it is refused anonymously above roughly
    **4 × 10⁶ values**; a function of k arguments above roughly 8 × 10⁷ / (8 (k + 1)) values;
  - `field-max-values` (1.7 × 10⁷) still applies to everyone.

  8.1 guests can read all of these over RPC today, so this is a real gap against parity (RELEASING item 13), not a
  rounding one. **The share should be sized from field values step 1's dev counts** (the distribution of mesh sizes on
  real datasets, not yet run, FM §9) before prod's switch is turned on: if many public 3D results have functions
  above 4 × 10⁶ values, the anonymous share is raised (and the pod-wide budget with it, in stage B), or the gap is
  accepted explicitly (D20-6).
  _Measured 2026-12-10 (CD-116), on dev, signed out, against the 98 public spatial results of the trial's list
  (`tools/d20-trial/public-sims-dev.txt`; volume meshes p50 130k elements, p90 601k, max 10.06M; seven over 1M, two
  over 2.6M):_ a stored field of the 10.06M-element result is `200` (81.8 MB of Arrow, 99.8 MB reserved, 0.85 % under
  the share), as are its functions without field arguments; a one-argument function of a 5.9M-element result is `413`
  (112.6 MB), and two-argument functions of the two largest are `413` (159.8 MB and 260.8 MB, the latter over the
  whole pod budget). The share admits a stored field or argument-free function up to about 10.2M elements, a
  one-argument function up to 5.2M, a two-argument one up to 3.5M. Three concurrent 10M reads: one `200`, two `503`s
  (`Retry-After: 5`). Dev's anonymous field-values responses (all scripted, Dec 2–10): p50 1.0 MB, p90 8.6 MB, max
  81.8 MB; prod's 8.1 guest made no data request in the 30 days kept. Full parity needs a share of at least 261 MB,
  more than the pod budget (about 512 MiB in flight, a 3.5–4 Gi pod); 128 MiB would admit the one-argument case only.
  _Decided 2026-12-11 (lead architect, CD-116):_ **keep 96 MiB and accept the gap: functions with field arguments on
  public 3D results above roughly 3.5–5M elements need sign-in** (`RELEASING.md` item 13).
- **Mechanism:** the same non-blocking `tryAcquire` that `DataStorageWorkers` and `ByteReservations` already use. An
  anonymous read takes the anonymous permit first and then the pod-wide permit, and returns both. When none is free:
  `503` + `Retry-After` at once, as for a full pool. The shares are capacity, not a caller's share, so they answer
  `503`, not `429` (the hosted viewer's rule, §4.2). _Amended 2026-12-04 (lead architect), §4.1.2:_ the **worker
  share** no longer refuses at once: an anonymous read that finds it full waits for one of its permits, first come
  first served, up to `anonymous-queue-wait` (10 s), if fewer than `anonymous-queue-max` (50) wait already, and answers
  the `503` only when the wait passes, the queue is full or its client has gone. The pod-wide pool and the **byte
  share** still answer at once (§4.2 says why the byte share does not wait).
- **`Retry-After` of these `503`s: 5 s** for both the anonymous worker share and the anonymous byte share, kept at or
  below 10 s. (The pod-wide pool's `503` keeps DM-9's 30 s and the byte budget's keeps 10 s; they are unchanged.)
  ~~The desktop does **not** retry a `503` automatically: `RetryAfterHttpClient` retries only `429`.~~ _Amended
  2026-12-04 (lead architect), §4.1.2:_ the desktop retries a `503` that carries a `Retry-After` of at most 10 s, up
  to 3 attempts in all, each wait varied by ±20%, at most 20 s of waits in all (`RetryAfterHttpClient`); a `503`
  without `Retry-After`, or with a longer one (the pod-wide pool's 30 s), is not retried. A `503` that outlasts the
  retries reaches the facade, which reports it as "The server is busy; try again shortly"
  (`ProblemMapper.SERVER_BUSY`), as for a `429`; any other `503` keeps the problem's detail. The
  hosted viewer waits `Retry-After` and retries once (HV §5).
- **The compute pool** that the hosted viewer's R2 adds (`compute-workers` 4) gets the same treatment when it is built:
  `anonymous-compute-workers` 1. This is recorded here so that R2 does not need a new decision.
- **Fairness proof by test:** with the anonymous share saturated, a signed-in read succeeds. The control: with the
  share set to the whole budget, the same signed-in read gets `503` (§6, step 2).

### 3.4 Response caching

| Option | For | Against |
|---|---|---|
| **Keep DM-13** (`ETag`, `Cache-Control: private, no-cache`; `304` from `stat`s, never a block read) (decided, D20-9) | already built. A revalidation costs the resolution queries and a few `stat`s. The desktop's LRU and the browser's cache serve repeats | each revalidation still costs 1 token and the queries |
| `Cache-Control: public, max-age` for anonymous responses to finished public results, plus nginx `proxy_cache` | repeated reads never reach Java | a dataset made private stays readable from the cache until it expires. Responses would need `Vary: Authorization`. The cache would live on the DMZ node whose memory and disk failed on 2026-11-08. Live runs change. Rejected for D-20 |
| A short server-side cache of the anonymous `vcInfoContainer` (the public listing is the same for every anonymous caller) | removes the heaviest anonymous database query; a classroom of desktops starting together | not a data read. 8.1 guests make the same query over RPC with no cache, so it is not a regression. **A follow-up, not part of D-20** |

Finished results are immutable, so `ETag`s stay valid. The server-side caches (`Cachetable`, the `DatasetInfo` cache,
the 64 MB field cache) already serve the reads that clients repeat.

### 3.5 The `429` problem and how clients react

- **Problem type `too-many-requests`** (`429`), added to `ProblemType` and `ProblemMapper`. HV-17 decided this name;
  D-20 keeps it. The `detail` names the reason without the numbers ("Too many requests from your address without
  sign-in. Wait and retry, or sign in."). The extension member `reason` is one of `rate`, `hourly`, `concurrency`.
- **`Retry-After`** is the seconds until enough tokens have refilled, rounded up, at least 1. For the burst bucket it is
  normally 1–3 s. For a per-address concurrency refusal it is 1. A `503` for the pod's anonymous capacity carries
  `Retry-After: 2`.
- **The spec:** an OpenAPI build filter, like `ClientTooOldResponsesFilter`, documents `429 too-many-requests` **and
  `503 service-unavailable`** (the pod's anonymous capacity) on every operation that admits anonymous callers, each
  with its `Retry-After` header. The clients are regenerated.
- **How clients react:**

| Client | `429` | Read from |
|---|---|---|
| VCell desktop (all generated-client calls, `CustomApiClientCode` → `RetryAfterHttpClient`, #2404) | waits `Retry-After` and retries **once**, if the wait is at most 10 s (`MAX_WAIT`), the request can be replayed, and the call is not on the Swing event thread. Otherwise, and after a second `429`: "The server is busy; try again shortly" (`ExceptionHandler`, `ProblemMapper`). _Amended 2026-12-04 (lead architect), §4.1.2:_ a **`503` with `Retry-After`** (at most 10 s) is retried under the same rules, up to **3 attempts** in all, each wait ±20%, at most 20 s of waits; then "server busy" (`SimulationDataV2Facade.failure`, `ExceptionHandler`). A `503` without `Retry-After` is not retried | code |
| Hosted viewer | waits `Retry-After`, retries once, then says so (HV design §5, "Errors") | design, not built |
| webapp-ng (anonymous v1 browsing) | no retry; shows an error. The burst (120) is far above a page load | read, not tested |
| pyvcell | not verified (§9) | — |
| Ingress refusals (layer 1) | plain `429` without `Retry-After`. The desktop waits its default 1 s and retries once | code |

  **Because the desktop waits at most 10 s, `Retry-After` must stay at or below 10 s in normal operation.** It may
  exceed that only after a large debit or an exhausted hourly bucket. The desktop then reports "busy" at once, which
  is the intended answer to a sustained crawl.
- **`RateLimit-Policy` / `RateLimit` headers** (style §8.3): **not sent in D-20** (D20-8). The IETF draft is still
  changing, and no VCell client reads them. The numbers are published in the API description instead (the operation
  text and `info.description`). This deviates from style §8.3 and needs the lead architect's OK. The headers can be
  added later as an additive change.

### 3.6 Stage B: dedicated data pods (D20-16)

_Decided 2026-12-03 (lead architect): heavy load on the data endpoints must not take down the main endpoints._

- **Two deployments of the same `vcell-rest` image** (DM-18's stage B, brought forward): `rest` with
  `vcell.api.areas=core` serves `/api/v1/` and the core `/api/v2/` routes; **`rest-data`** with
  `vcell.api.areas=data` (`VCELL_API_AREAS=data`) serves `/api/v2/data/`. The area gate (dataset metadata §3.2)
  answers a misrouted request `404`, so a wrong route fails loudly.
- **The ingress routes by path:** `/api/v2/data/` → `rest-data` on its own Ingress (`vcell-api-v2-data-ingress`), which
  carries D-20's per-address limits (layer 1, §4.3); `/api/v2/` stays on `vcell-ingress` → `rest`.
- **`rest-data`** mounts the simulation storage, runs no AMQP consumer (`subscriber-opt-status` off, DM §3.5), and
  sizes the data budgets (`inflight-bytes`, `arrow-max-bytes`, `field-cache-bytes`, `cacheBytes`, workers) and the
  anonymous shares to its own memory. Its readiness probe may use `/q/health/ready` (storage included, DM-23); `rest`
  keeps `/q/health/group/database`. `rest` no longer needs the storage mounts for v2 (v1's exporter paths are not
  changed here).
- **D-20's layers then sit where the load is:** the ingress guard and the data shares on `rest-data`; the app limiter
  on both deployments, for the routes each serves.
- **Configuration work, in progress:** a dev vcell-fluxcd PR (the `rest-data` deployment, its Service and the data
  route), and the update of vcell-fluxcd #75 for prod. Their numbers (replicas, memory) are recorded here when they
  merge.

---

## 4. Defaults

Each setting below is a property in `application.properties` with the code default given. It is set per site in
vcell-fluxcd's `config/<site>/rest.env` by its UPPER_SNAKE name.

### 4.1 Layer 2: the anonymous limiter (step 1)

| Property | Environment variable | Default (per pod) | Why |
|---|---|---|---|
| `vcell.api.anonymous.limits` | `VCELL_API_ANONYMOUS_LIMITS` | `enforce` (`enforce`, `observe`, `off`) | `observe` counts and logs would-be refusals and refuses nothing, for tuning on dev. The code default is `enforce`, so if the setting is forgotten, the limits are on |
| `vcell.api.anonymous.burst` | `VCELL_API_ANONYMOUS_BURST` | 120 tokens | a desktop opening a result takes about 5 requests (`info`, mesh, two tables, a field); a class of about 40 can open one together on 2 pods (240 tokens); webapp page loads take a handful |
| `vcell.api.anonymous.rate` | `VCELL_API_ANONYMOUS_RATE` | 3 tokens/s | one person scrubbing time at a few fields a second; about 6/s over 2 pods |
| `vcell.api.anonymous.hourly` | `VCELL_API_ANONYMOUS_HOURLY` | 3,000 tokens/h | caps a sustained crawl at about 6,000 requests an hour per address over 2 pods (144,000 a day, against #1967's 907 simulations in 30 days); a class of 30 reading 100 fields each fits |
| `vcell.api.anonymous.concurrent-per-client` | `VCELL_API_ANONYMOUS_CONCURRENT_PER_CLIENT` | 64 (_amended 2026-12-04 from 4 to 16, and 2026-12-05 (lead architect) to 64: the trial's 20 desktops opening together held about 60 in flight from one address and 15 of 20 opens were refused at 16_, §4.1.1, §4.1.3) | one desktop opening a mesh has 3 requests in flight plus its heartbeat, so 4 was reached by a **single** desktop; a classroom behind one NAT address shares the cap. The per-pod caps (10 on `rest`, 5 on `rest-data`) stay, so on `rest-data` one address is in effect bounded by the pod's 5 |
| `vcell.api.anonymous.concurrent` | `VCELL_API_ANONYMOUS_CONCURRENT` | 10 | half of a pod's database pool (20) |
| `vcell.api.anonymous.capacity-wait` | `VCELL_API_ANONYMOUS_CAPACITY_WAIT` | 10 s (0 to 20 s; 0 refuses at once) (_amended 2026-12-04 (lead architect)_, §4.1.2) | the longest a request within its address's share waits for the pod's anonymous capacity before its `503`; a classroom's opens take about 1 s each, so a slot frees well within it |
| `vcell.api.anonymous.capacity-queue-max` | `VCELL_API_ANONYMOUS_CAPACITY_QUEUE_MAX` | 50 (_amended 2026-12-04 (lead architect)_, §4.1.2) | the most requests waiting for it at once, per pod; beyond it `503` at once. A waiting request holds its address's concurrency slot, so one address can hold at most 16 places |
| `vcell.api.anonymous.tracked-clients` | `VCELL_API_ANONYMOUS_TRACKED_CLIENTS` | 50,000 | bounded memory (about 7 MB) |
| `vcell.api.anonymous.bytes-per-token` | `VCELL_API_ANONYMOUS_BYTES_PER_TOKEN` | 8,388,608 (8 MB) | 10⁶ float64 values; the hosted viewer's unit |
| `vcell.api.client-address-header` | `VCELL_API_CLIENT_ADDRESS_HEADER` | `X-Real-IP` | §3.1. Without the header the peer address is used (tests, local runs) |

Route weights (10 for the heavy routes, four v1 routes and, since #2545, `POST /api/v2/support/error-reports`; 0 for `GET`/`HEAD /api/v2/announcement`, amended 2026-12-04;
`/api/v2/version` exempt) ~~are a small table in code, not settings~~ _are settings since 2026-12-04 (lead architect: every limit tunable per site), with these values as defaults; `/api/v2/version`'s exemption stays in code (§4.5)_.

#### 4.1.1 The classroom amendment (2026-12-04)

_Amended 2026-12-04 (lead architect), from the D-20 trial analysis (D20-12): a classroom of signed-out desktops behind one NAT address would be refused within minutes, before anyone opens a result._ Two findings:

- **The heartbeat.** A signed-out desktop polled `GET /api/v2/announcement` every 3 s (`AsynchMessageManager`): 1,200
  requests an hour per desktop, so 30 desktops made 36,000 an hour, against 3,000 an hour and 3 a second per address.
  The classroom was refused on its heartbeats alone.
- **Concurrency.** The per-address cap of 4 was reached by **one** desktop: a mesh opens 3 requests at once, plus the
  heartbeat. A dev test with 2 desktops already produced `limited_total{reason="concurrency"}` in `observe`.

Three changes, decided together:

1. **The desktop's signed-out heartbeat goes from 3 s to 60 s** (`AsynchMessageManager.SIGNED_OUT_POLL_SECONDS`). A
   signed-in session's event poll stays at 3 s; after a failed heartbeat the next is 3 s away (three failures in a row
   reconnect, as before), and the first poll after polling (re)starts, a sign-in included, is 3 s away. 30 desktops
   now make 1,800 heartbeats an hour.
2. **`GET /api/v2/announcement` is charged 0 tokens** (D20-5, `RouteWeights.FREE_ROUTES`), so even a classroom of older
   desktops at 3 s spends none of its budget on heartbeats. It still counts toward the concurrency caps and is still
   counted and logged (§3.2).
3. **The per-address concurrency cap goes from 4 to 16** (D20-4). The per-pod caps are unchanged (10 on `rest`; 5 on
   `rest-data`, set in vcell-fluxcd), so on `rest-data` a single address is in effect bounded by the pod's cap of 5,
   and a crawler still cannot hold more than the pod's anonymous share.

**One anonymous tier, deliberately.** Style §8.1 asks for a stricter tier for anonymous callers that send no
client-version header. D-20 has one tier for all anonymous callers (D20-4): `VCell-Client` and `VCell-Client-Version`
cost a crawler one line to forge, so a stricter tier for their absence would stop only crawlers that would also be
stopped by the user-agent refusal, and would add a second set of numbers to tune. The headers are logged
(`user_agent.name`, `user_agent.version`), so the dev trial can show whether a second tier is worth having.

#### 4.1.2 The burst amendment (2026-12-04)

_Amended 2026-12-04 (lead architect), from the D-20 trial's scenario A (§6.2 item 3; dev on 8.3.7.12, `rest-data`
at 1 replica, the limiter in `observe`): a class opening a result together would mostly have been refused, though
each open is fast._ The findings:

- 20 signed-out desktops from one address opened a result together. **18 of the 20 `GET …/info` got an immediate,
  real `503`** from the anonymous worker share (4 of 16 storage workers, §3.3), which is enforced in every limiter
  mode and refused at once (`Retry-After: 5`, "busy reading data for visitors who are not signed in").
- The limiter counted **14 would-be refusals for `capacity`**: `rest-data`'s per-pod anonymous cap of 5 (10 by
  default).
- The desktop did not retry a `503` (`RetryAfterHttpClient` retried only `429`, once), and the data facade showed it
  as an error at once. So almost every student would have seen one.
- Each open is fast: `info` p50 0.8 s, p95 3.2 s cold. **A burst, not sustained load**: a slot frees within about a
  second.

Decided: **(a) brief, bounded server-side queueing** and **(b) a desktop retry of a `503` with `Retry-After`**.

1. **The pod's anonymous capacity (layer 2, `AnonymousLimiter`).** A request within its address's share (per-address
   concurrency and both buckets pass) that finds the pod's capacity full **waits for a slot**, first come first served,
   up to `capacity-wait` (10 s), if fewer than `capacity-queue-max` (50) wait already. A slot that frees is handed
   straight to the first waiter, so a newcomer never overtakes one. The `503` (`Retry-After: 2`, unchanged) is
   answered only when the queue is full (at once) or the wait passes. While it waits a request holds its address's
   concurrency slot and its tokens, so one address holds at most 64 places in the queue; a wait that ends without a
   slot (timeout, or the client left) gives both back, as any refusal takes nothing. Tokens are rate limits, so `429`
   (rate, hourly, per-address concurrency) stays immediate.
   - **Modes.** `enforce`: wait, then `503` on timeout or a full queue. `observe`: **nothing waits** and nothing is
     refused, but the would-be wait is simulated beside the served request (it takes a place in the queue, and once
     granted holds the slot for as long as its request still runs). A would-be `capacity` refusal is counted and logged
     when the simulated queue was full or no slot freed for it within the wait. _Corrected after the pre-merge review
     of #2450 (item 5):_ this is **a lower bound** of `enforce`'s refusals under sustained load, not an exact count. A
     would-be waiter is served at once, so it finishes earlier than it would have after a wait, and its simulated
     grant holds a slot only for what is left of its request (often nothing). The simulated pod is therefore less busy
     than `enforce`'s, and `enforce` refuses at least as many. For a short burst like the classroom's the two are
     close. `off`: unchanged.
   - **No thread is held while waiting.** The filter returns a `Uni` that completes when the slot is handed over or
     the wait ends, so the request is suspended, not parked on a thread: neither the event loop (where the filters of
     a non-blocking route, the export status stream, run, #2436) nor a worker thread. RESTEasy Reactive resumes it
     where it would have run. The timeout is a single timer thread's task.
   - **No database connection is held while waiting**: the filter runs before the resource method, and every query
     (the endpoint's resolution, its access check) runs only after the slot is granted. The linked-account lookup of
     an uncached login runs before the wait, and returns its connection at once (§3.2).
   - **Fairness.** Linked VCell users are never charged, so never queued (D20-14). A client that disconnects while it
     waits gives up its place at once (the response's end handler) and never takes the slot.
2. **The anonymous worker share (layer 3, `DataStorageWorkers`).** An anonymous read that finds the share full
   **waits for one of its permits**, first come first served, up to `anonymous-queue-wait` (10 s), if fewer than
   `anonymous-queue-max` (50) wait already; the share's `503` (`Retry-After: 5`, unchanged) only when the queue is full,
   the wait passes, or the client has gone (checked every 100 ms). The pod-wide pool is unchanged: none free is still
   `503` at once, so signed-in reads never queue behind anonymous ones.
   - **Order.** The endpoint resolves the dataset first (`SimulationDataStore.resolve`: the simulation row, the access
     check `AccessPolicy.canReadResults`, the job rows), on the request's thread; every query there takes a connection
     and returns it (no request-wide transaction). Only then does the read ask for a worker: the anonymous permit
     first (the wait), then the pod-wide one. So **a waiting read holds no database connection and no storage
     worker**. It does hold its request thread (a Quarkus worker thread of the blocking data routes), bounded by the
     queue (50 per pod) and the wait (10 s). It never waits on the event loop, nor on a storage worker (a read already
     on a worker would hold it): there the share answers at once, as before.
   - ~~The anonymous secondary-storage permits (§6.1.2) are taken on a storage worker, so they still answer at once.~~
     _Amended 2026-12-04 (the trial on 8.3.7.13): that left the trial's path unqueued._ Its simulations are on
     secondary storage (`/simdata_secondary`, as most older results are), whose anonymous permits (3 of 4) still refused
     at once: 18 of 20 opens got the share's `503` in about 0.5 s, `vcell_api_data_anonymous_waiting` stayed at 0, and
     `workers_busy` peaked at 3. **The anonymous secondary share now waits the same way**: a `QueuedPermits`, first come
     first served, within `anonymous-queue-wait` and `anonymous-queue-max`, `503` only on a full queue, a timeout or a
     client gone. Whether a dataset is on primary storage can only be learned on a worker (it is a `stat` of primary
     storage, which may stall, DM-9), so the read finds it there; if no anonymous secondary permit is free (or others
     wait for one), it gives its worker back **before touching secondary storage**, and the request's thread waits for
     the permit, holding no worker, then sends the read again with the permit held (`NeedsSecondaryPermit`).
     _Implementation choice taken 2026-12-04, within the approved queueing decision (pre-merge review of #2454, item
     2): **never hold one share while waiting for another.**_ Before it waits for the secondary permit, the request also
     gives back its worker-share permit; once the secondary permit is granted it takes a worker-share permit again
     (first come first served, waiting if need be). Otherwise, with secondary storage stalled (its 3 anonymous permits
     held by blocked reads), secondary-bound requests would hold the 4th worker-share permit for up to 10 s each, and
     anonymous reads of **primary** storage would queue behind them and mostly be refused, where before they got that
     permit at once. No deadlock: a request waits for a worker-share permit only while it holds none (it may hold a
     secondary permit), and a request holding a worker-share permit never waits for a secondary one (it gives the
     worker-share permit back first) and waits for nothing between its reads, so no wait-for cycle can form. A client
     gone by then is refused before it waits or takes anything, and `NeedsSecondaryPermit` never leaves the call. A free
     permit is taken on the worker at once, without the round trip. The request's lease keeps the secondary permit for
     its later reads, and gives it back with its worker-share permit. Signed-in reads never wait, and keep at least one
     secondary permit (the cap stays `min(anonymous-workers, secondary-workers − 1)`). With the wait at 0, the share
     refuses at once, as before.
   - **One wait budget per request.** A request may queue more than once for data: for a worker-share permit, then
     (its dataset on secondary storage) for a secondary one, then, having given its worker-share permit back while it
     waited, for a worker-share permit again. All its waits draw on one budget of `anonymous-queue-wait` from its first
     wait (`AnonymousLease.remainingWait`), so it waits for data at most that long in all, and the combined startup
     check (`capacity-wait` + `anonymous-queue-wait` ≤ 20 s) still bounds its total wait. ~~It waits for the secondary
     permit holding its worker-share permit, so at most `anonymous-workers − anonymous secondary permits` requests wait
     at the secondary share at once.~~ _Superseded the same day (pre-merge review of #2454, item 2): it gives the
     worker-share permit back first, so secondary-bound requests neither limit how many wait at the secondary share
     nor block reads of primary storage._
   - **At most one wait per share per request** (pre-merge review of #2450, item 1; per share since the secondary
     share waits too, below). A request may read storage several times
     (a conditional `info` reads the results version, then the metadata; a field read the version, the metadata, then
     the field). Each read taking its own permit could wait for the share once per read, and queue again behind
     requests that arrived after it: two 10 s waits plus the limiter's, against the desktop's 30 s. So a request holds
     its permit in an `AnonymousLease`: its first read takes it (waiting at most once), its later reads reuse it, and
     it goes back when the request's work is done (a response filter, before the body is written; the response's
     end at the latest) and no read of it is still on a worker. The share then bounds the anonymous **requests**
     reading storage at once to `anonymous-workers`.
   - **Startup checks** (same review, items 1 and 4): `capacity-wait` + `anonymous-queue-wait` at most 20 s together
     (`AnonymousDataSharesCheck`), so the two waits leave the read at least 10 s of the desktop's 30 s; and
     `unwritten-timeout` at least `anonymous-queue-wait` + `timeout` + 10 s (`FieldReadSettingsCheck`), because a field
     read's memory reservation is opened before it waits for the share (it stays there, so its deadline covers the
     whole request).
3. **The anonymous byte share is not queued.** It does not refuse bursts the way the worker share did: a reservation
   is sized on the storage worker, after the read has started, so a wait there would hold the worker, which (2) rules
   out; and anonymous reservations live only while their responses are in flight, so their number is bounded by the
   limiter's capacity in `enforce` (5 on `rest-data`). Five fields of up to 10⁶ values (8 MB plus a batch buffer sized to the field,
   about 16 MB each) fit the 96 MB share. A field big enough to fill it is a sustained-load case, not a burst, and its
   `503` (`Retry-After: 5`) is retried by the desktop (4).
4. **The desktop** (`RetryAfterHttpClient`, every generated-client call and the data facade's reads): a `503` that
   carries a `Retry-After` of at most 10 s is retried under the `429` rules (only a request that can be replayed; never
   on the Swing event thread), up to **3 attempts in all**, each wait varied by ±20% (so a class told the same
   `Retry-After` does not come back at once), at most **20 s of waits** in all. A `503` without `Retry-After` (a fault,
   a proxy's) is not retried; nor is the pod-wide pool's (30 s). After the retries, the facade and the v1 mapping report
   "The server is busy; try again shortly" (`ProblemMapper.SERVER_BUSY`), as for a `429`. **A `429` keeps its one
   retry**: the code is shared, but a `429` is the caller's own share and its `Retry-After` is the refill time, so a
   second retry would mostly meet a second `429`.
5. **Metrics.** Gauges `vcell_api_anonymous_waiting` (the pod's queue; in `observe`, the simulated waits) and
   `vcell_api_data_anonymous_waiting` (the worker share's queue); counters `vcell_api_anonymous_waits_total{mode,
   outcome=admitted|refused|abandoned}` and `vcell_api_anonymous_wait_milliseconds_total{mode}` (the waits that were
   served; their mean is the second over the first). A timed-out or full-queue wait is still counted in
   `vcell_api_anonymous_limited_total{reason="capacity"}` and logged per window (§5.2); a wait whose client left is not.
6. **Worst case for a desktop.** A request may wait once at the limiter (10 s), then once at the worker share
   (10 s; item 2: at most once per request), then read (`timeout` 30 s at most, rarely more than a few seconds). The
   desktop's metadata calls give up after 30 s (`SimulationDataClient.METADATA_TIMEOUT`), so the two waits are
   checked at startup to be at most 20 s together.
7. **Arrival order** (_decided 2026-12-04 (lead architect): waiting requests are served first in, first out_). Both
   queues (the pod's capacity and the worker share) are one `QueuedPermits`: a FIFO of waiting tickets, with each freed
   permit handed straight to the first waiter, and a newcomer granted a permit only when nobody waits. This is the
   "FIFO of pending waiters completed in arrival order" form of a fair semaphore, and it has no barging fast path: a
   request that may not wait (the event loop, a storage worker, `wait` 0) is refused while others wait, never served
   ahead of them. A `java.util.concurrent.Semaphore(n, true)` was not used: the limiter must not block a thread at
   all, and a storage read must check every 100 ms whether its client has gone, which a fair semaphore's timed
   `tryAcquire` can do only by leaving and re-joining the queue at its tail. The pod-wide worker pool, the secondary
   permits and the byte budget stay unfair and non-waiting, as before: none of them queues. Tested by
   `AnonymousDataSharesTest` (6 readers queued in a known order are served in that order, which a timed
   `Semaphore.tryAcquire` would also pass; the test that shows arrival order is the newcomer's: one never takes a
   permit freed while someone waits, over 1,000 rounds) and `AnonymousLimiterTest` (first come, first served), with
   the negative control that a `Semaphore`, unfair **and** fair, lets a newcomer's plain `tryAcquire()` take a released
   permit ahead of a queued waiter.

#### 4.1.3 Trial results (D20-12, 2026-12-04/05)

_Recorded 2026-12-05. The D20-12 gate is **closed (lead architect, 2026-12-05)**._ The trial ran on dev (one `rest` and one `rest-data` replica), anonymous, from one address, with `tools/d20-trial`. The data were public pre-2020 results on secondary storage.

| Run | Version / setting | Scenario | Result |
|---|---|---|---|
| A (8.3.7.12, observe) | before queueing | 20 desktops open together | 18/20 opens got an immediate 503 from the anonymous data share |
| A (8.3.7.13, observe) | queueing for the primary share only | same | 18/20 again: secondary-storage anonymous permits were not queued (fixed in #2454) |
| A3 (8.3.7.15, observe) | all queues | same | 18/20 ok; opens p50 10.2 s, p95 13.2 s; 2 hit the 10 s wait; up to 41 waited for secondary permits; 44 would-be per-address `concurrency` refusals |
| B1 (8.3.7.15, observe) | | 30 desktops scrubbing (10 fields each) | 0 refused; opens p50 38 s, p95 156 s, 8 client timeouts; 10 would-be `rate` refusals |
| C1 (8.3.7.15, observe) | | crawl, 1500 req at <=10/s | 802 would-be `rate` refusals, first at +89 s |
| A4 (8.3.7.15, enforce) | per-address cap 16 | 20 desktops open together | **15/20 opens refused, 27x `429 concurrency`** (~60 requests in flight from one address) |
| C2 (8.3.7.15, enforce) | | crawl | 519x `429 rate` (Retry-After 1 s), first at +87 s; gauges back to 0, no leaked slots |
| A5 (8.3.7.15, enforce) | per-address cap 64 (vcell-fluxcd #81) | 20 desktops open together | **17/20 ok, 0x 429**; 3 got 503 after the 10 s wait at the per-pod cap (5 on rest-data); opens p50 12.0 s, p95 14.9 s; 78 capacity waits, mean 2.9 s, up to 33 waiting; gauges back to 0 |

**Conclusions.**

- **The token numbers (burst 120, 3/s, 3,000/h) are right.** A scrubbing class barely touches the rate, and a crawler is refused hard.
- **Per-address concurrency must allow a NAT classroom, so it is now 64** (D20-4, _amended 2026-12-05 (lead architect)_: 20 desktops opening together held about 60 requests in flight from one address, and a cap of 16 refused 15 of the 20 opens, A4; at 64 none was refused, A5). Crawlers stay bounded by the tokens and the per-pod cap.
- **The remaining limit is secondary-storage throughput** for public pre-2020 data (3 anonymous of the 4 secondary permits per pod). It is mitigated on prod by 2 `rest-data` pods and by the desktop's `503` retry with `Retry-After` (the trial tool does not retry). The fix is moving public data back to primary: #2457's measurement is 55,384 public datasets, about 4 TB, symlinked off primary; the proposal is pending with IT.

**Caveats.**

- The trial tool does not model the desktop's `429`/`503` retry.
- Dev and prod share storage, so the trial's load hit prod's storage; keep such tests modest.
- The `observe` mode's capacity refusals are a lower bound.

**Watch item (lead architect, 2026-12-09).** In the thin-v2 dev soak (#2490), parallel signed-out desktop bursts met
about 70 deliberate `503`s from the anonymous capacity and data shares (D20-4, D20-6, D20-7). Ruling: **leave the numbers as they are
and watch**; revisit with real traffic after the Jan 5, 2027 release (`vcell_api_anonymous_limited_total`, §5.1, and
the LogQL of §5.3 on prod), before changing D20-4 or D20-6.

#### 4.1.4 nginx guard trial (2026-12-06)

_Recorded 2026-12-06._ Layer 1 (§3.1, §4.3) was added to dev's `vcell-api-v2-data-ingress` by vcell-fluxcd #82
(merged; Flux applied it, and the controller's rendered `nginx.conf` carries `limit_req … burst=200 nodelay`,
`limit_conn … 96` and `limit_req_status`/`limit_conn_status 429` on the data location). The same annotations were
pushed to the prod cutover draft, vcell-fluxcd #75. The trial then re-ran `tools/d20-trial` on dev (8.3.7.16, one
`rest` and one `rest-data` replica, limiter in `enforce`) from one VPN address.

**The numbers, revised from D20-10 (20 rps, burst ×5, 32 connections):**

| Annotation | Value | Why |
|---|---|---|
| `limit-connections` | `96` | nginx counts each in-flight request (each HTTP/2 stream) per address. A class of 30 desktops holds up to 90 in flight (3 each); B1 peaked at 84 and A7 below at 87. Above the 90 a class can reach, so nginx never refuses before the app's per-address cap (64 per pod, 128 over prod's 2 pods) |
| `limit-rps` / `limit-burst-multiplier` | `40` / `5` (burst 200) | a class opening one result together sends about 5 requests per desktop at once. Replaying the trials' arrival times through nginx's leaky bucket: A7's 30 desktops reached an excess of 94, so 20 ×5 (burst 100) would have refused 7 requests; 40 ×5 has twice that margin. A fast-server model (every answer in 0.1 to 1 s) gives the same picture: 20 ×5 refuses 9 to 45 requests of a 30-desktop open and 59 to 95 of a 40-desktop open; 40 ×5 refuses none up to 40 desktops. 40/s sustained is about 7× the app's anonymous rate over 2 pods (6/s): layer 1 is for floods and loops, the token bucket (§4.1) for crawlers |
| `configuration-snippet` | `limit_req_status 429; limit_conn_status 429;`, `X-Robots-Tag: noindex, nofollow`, the v0 Ingress's crawler user-agent list → `403` | per location; the controller-wide `limit-req-status-code` stays at its default `503`, so no cluster-wide change |

**The client address reaches nginx.** A request tagged with a unique user agent was logged by the controller on
`k8s-in-01` (Loki, `namespace="kube-system"`) with the client's own VPN address (`10.90.3.69`) and upstream
`[dev-rest-data-80]`; `rest-data` logged the same `client.ip`. There is no SNAT, so per-address keys are per client
(§3.1's open check, closed). The controller is the rke2 ingress-nginx DaemonSet (`v1.12.6-hardened1`); its
ConfigMap allows snippet annotations (`annotations-risk-level: Critical`). Its limit zones are per controller pod,
and all external traffic enters through `k8s-in-01`, so they act as one global limit.

**Results.** Refusals were attributed from the controller's access log: a response with an upstream address came from
`rest-data`; one without (`-`, with a `limiting requests` error line) was nginx's.

| Run | Scenario | Result | nginx refusals |
|---|---|---|---|
| A6 | 20 desktops open together (`--desktops 20 --scrub 0`) | **100/100 ok, no 429/503**; opens p50 3.3 s, p95 3.9 s; 74 capacity waits, mean 0.6 s, up to 44 waiting; 60 in flight; leaky-bucket excess 36 of 200 | 0 |
| A7 | 30 desktops open together | 119 ok, **31 × `429 rate` from the app** (problem details, `Retry-After: 1`): 150+ tokens against dev's single-pod burst of 120 (prod: 240 over 2 pods); opens p50 2.0 s, p95 3.4 s; 87 in flight; excess 94 of 200 | 0 |
| C3 | crawl, 750 simulations at ≤10/s | **bounded by the app**: 390 ok, 597 × `429 rate`, 1 × `503` (anonymous data share), first refusal at +26 s; gauges back to 0 | 0 (10/s is under layer 1 by design) |
| flood probe | 600 requests to a 404 path under `/api/v2/data/`, concurrency 50, 188/s | 308 reached the app; **292 × `429` from nginx** (HTML, no `Retry-After`), logged `limiting requests, excess: 200.x` | 292 |

**Conclusions.** Pass: the classroom is never refused by nginx, the crawl is bounded (by the app's token bucket, as
designed), and the guard refuses a flood with `429` at the configured burst. `limit-connections` was not reached by any
run (peak 87 of 96). A7's app refusals are dev's single replica, as A4/A5 noted (§4.1.3): on prod's 2 pods a
30-desktop open is within the burst. nginx's refusals carry no `Retry-After`, so the desktop waits its default 1 s
before its single `429` retry.

_Accepted 2026-12-09 (lead architect):_ the revised numbers (40 rps, burst ×5 = 200, 96 connections) replace D20-10's
(§4.3, D20-10). A classroom's `429`s from the app's own token bucket on dev's single `rest-data` pod (31 of 100 in A7)
are **acceptable for the 2027-01-05 release: leave it, watch**. Prod runs 2 `rest-data` replicas, on which a
30-desktop open is within the burst; the anonymous refusal lines (§5.2) show whether real classes hit it.

### 4.2 Layer 3: data-area shares (step 2)

| Property | Environment variable | Default (per pod) |
|---|---|---|
| `vcell.api.data.anonymous-workers` | `VCELL_API_DATA_ANONYMOUS_WORKERS` | 4 (of `workers` 16) |
| `vcell.api.data.anonymous-inflight-bytes` | `VCELL_API_DATA_ANONYMOUS_INFLIGHT_BYTES` | 100,663,296 (96 MB, of `inflight-bytes` 256 MB) |
| `vcell.api.data.anonymous-queue-wait` | `VCELL_API_DATA_ANONYMOUS_QUEUE_WAIT` | 10 s (0 to 20 s; 0 refuses at once) (_amended 2026-12-04 (lead architect)_, §4.1.2) |
| `vcell.api.data.anonymous-queue-max` | `VCELL_API_DATA_ANONYMOUS_QUEUE_MAX` | 50 (_amended 2026-12-04 (lead architect)_, §4.1.2) |

Startup check (as `FieldReadSettingsCheck` does): each share is at least 1 and at most its pod-wide budget. At least
one worker and 64 MB must be left to signed-in reads, or vcell-rest refuses to start. The queue's wait is 0 to 20 s and
its size at least 0 (`AnonymousDataSharesCheck`, amended 2026-12-04). _Amended 2026-12-04 (lead architect), from the
trial's burst (§4.1.2):_ an anonymous read that finds the **worker** share full waits for a permit (up to
`anonymous-queue-wait`, at most `anonymous-queue-max` waiting) instead of being refused at once. The **byte** share does
not wait: it is sized on a storage worker, so a wait would hold the worker, and in `enforce` the limiter's capacity
already bounds how many anonymous reservations exist at once (§4.1.2 item 3).

### 4.3 Layer 1: the ingress guard (step 3, vcell-fluxcd)

`vcell-api-v2-data-ingress`, path `/api/v2/data/` → `rest-data` (stage B, §3.6). All callers, per address, on the one controller that
carries external traffic:

| Annotation | Value | Effect |
|---|---|---|
| `nginx.ingress.kubernetes.io/limit-rps` | `"40"` | 40 requests/s per address, about 7× the app's anonymous rate over 2 pods; aimed at floods and loops, not at people |
| `nginx.ingress.kubernetes.io/limit-burst-multiplier` | `"5"` | bursts of 200 |
| `nginx.ingress.kubernetes.io/limit-connections` | `"96"` | in-flight requests per address (each HTTP/2 stream counts); above the 90 a 30-desktop class can hold |
| `configuration-snippet` | `limit_req_status 429; limit_conn_status 429;` plus #75's user-agent refusal (`403`) and `X-Robots-Tag: noindex, nofollow` | the controller's default would be `503` |

_Amended 2026-12-09 (lead architect): the numbers above are the dev trial's (§4.1.4), accepted; they replace the
starting values 20 rps, burst ×5 (100) and 32 connections._ A signed-in class behind one NAT, scrubbing together, could
reach 20 requests/s; the trial's 30-desktop open reached an excess of 94 of the 200 burst. They are not lowered without
data.

### 4.4 Prod's switch

**Decided (D20-13):** `VCELL_API_DATA_ANONYMOUS=true` is set **in the master-line cutover change itself** (vcell-fluxcd
#75, updated), with `VCELL_API_ANONYMOUS_LIMITS=enforce` (the code default). RELEASING items 3 and 13 record it.

### 4.5 Every setting, per site (amended 2026-12-04)

_Amended 2026-12-04 (lead architect): every D-20 limit is tunable per site through vcell-fluxcd, never fixed at build
time, so it changes with a config roll and no new software version._ Each is a MicroProfile Config property read when
vcell-rest starts (an `@ConfigProperty` of an application-scoped bean, never a build-time Quarkus property), so the
environment variable in `config/<site>/rest.env` (the `rest` deployment) or `rest-data.env` (`rest-data`) overrides the
default in `application.properties`, and rolling the deployment applies it. Out-of-range values stop vcell-rest from
starting (`AnonymousLimitSettings`, `AnonymousDataSharesCheck`). Each pod logs the values it runs on two startup lines,
`anonymous limits: …` and `anonymous data shares: …`. The `Retry-After` values and the route weights were constants in
code until this amendment; they are settings now, with the same defaults.

| Setting | Environment variable | Default | Meaning | Matters on |
|---|---|---|---|---|
| `vcell.api.anonymous.limits` | `VCELL_API_ANONYMOUS_LIMITS` | `enforce` | `enforce`, `observe` (count and log, refuse nothing, wait for nothing) or `off` | both |
| `vcell.api.anonymous.burst` | `VCELL_API_ANONYMOUS_BURST` | 120 tokens | the burst bucket's size, per address | both |
| `vcell.api.anonymous.rate` | `VCELL_API_ANONYMOUS_RATE` | 3 tokens/s | the burst bucket's refill | both |
| `vcell.api.anonymous.hourly` | `VCELL_API_ANONYMOUS_HOURLY` | 3,000 tokens/h | the hourly bucket, per address | both |
| `vcell.api.anonymous.concurrent-per-client` | `VCELL_API_ANONYMOUS_CONCURRENT_PER_CLIENT` | 64 | anonymous requests in progress (or waiting) per address | both |
| `vcell.api.anonymous.concurrent` | `VCELL_API_ANONYMOUS_CONCURRENT` | 10 | anonymous requests in progress per pod; **5 on `rest-data`** (set in fluxcd) | both |
| `vcell.api.anonymous.capacity-wait` | `VCELL_API_ANONYMOUS_CAPACITY_WAIT` | 10 s (0–20 s; 0 refuses at once) | how long a request waits for the pod's capacity (§4.1.2) | both, mostly `rest-data` |
| `vcell.api.anonymous.capacity-queue-max` | `VCELL_API_ANONYMOUS_CAPACITY_QUEUE_MAX` | 50 | requests waiting for it at once, per pod | both |
| `vcell.api.anonymous.capacity-retry-after` | `VCELL_API_ANONYMOUS_CAPACITY_RETRY_AFTER` | 2 s (1–10) | `Retry-After` of the capacity `503` | both |
| `vcell.api.anonymous.concurrency-retry-after` | `VCELL_API_ANONYMOUS_CONCURRENCY_RETRY_AFTER` | 1 s (1–10) | `Retry-After` of a per-address concurrency `429` | both |
| `vcell.api.anonymous.tracked-clients` | `VCELL_API_ANONYMOUS_TRACKED_CLIENTS` | 50,000 | addresses remembered (about 7 MB) | both |
| `vcell.api.anonymous.bytes-per-token` | `VCELL_API_ANONYMOUS_BYTES_PER_TOKEN` | 8,388,608 (8 MB) | the size debit: 1 token per this many bytes reserved | `rest-data` |
| `vcell.api.anonymous.heavy-weight` | `VCELL_API_ANONYMOUS_HEAVY_WEIGHT` | 10 | tokens for each heavy route | `rest` |
| `vcell.api.anonymous.heavy-routes` | `VCELL_API_ANONYMOUS_HEAVY_ROUTES` | `GET /api/v1/bioModel/{bioModelID}`, `GET /api/v1/bioModel/{bioModelID}/vcml_download`, `GET /api/v1/vcInfoContainer`, `POST /api/v1/solver/*`, `POST /api/v2/support/error-reports` | comma-separated `METHOD route-template`; a trailing `*` matches by prefix | `rest` |
| `vcell.api.anonymous.free-routes` | `VCELL_API_ANONYMOUS_FREE_ROUTES` | `GET /api/v2/announcement` | routes charged 0 tokens (still admitted and counted); `none` for none | `rest` |
| `vcell.api.client-address-header` | `VCELL_API_CLIENT_ADDRESS_HEADER` | `X-Real-IP` | the header with the client's address; blank: the peer | both |
| `vcell.api.data.anonymous-workers` | `VCELL_API_DATA_ANONYMOUS_WORKERS` | 4 (of `workers` 16) | the anonymous share of storage workers | `rest-data` |
| `vcell.api.data.anonymous-secondary-workers` | `VCELL_API_DATA_ANONYMOUS_SECONDARY_WORKERS` | 0 = `min(anonymous-workers, secondary-workers − 1)` (3) | secondary-storage permits anonymous reads hold together; must leave signed-in reads one | `rest-data` |
| `vcell.api.data.anonymous-inflight-bytes` | `VCELL_API_DATA_ANONYMOUS_INFLIGHT_BYTES` | 100,663,296 (96 MB) | the anonymous share of `inflight-bytes` | `rest-data` |
| `vcell.api.data.anonymous-queue-wait` | `VCELL_API_DATA_ANONYMOUS_QUEUE_WAIT` | 10 s (0–20 s; 0 refuses at once; with `capacity-wait` at most 20 s together) | how long an anonymous request waits for the worker share, at most once (§4.1.2) | `rest-data` |
| `vcell.api.data.anonymous-queue-max` | `VCELL_API_DATA_ANONYMOUS_QUEUE_MAX` | 50 | anonymous reads waiting for it at once, per pod | `rest-data` |
| `vcell.api.data.anonymous-retry-after` | `VCELL_API_DATA_ANONYMOUS_RETRY_AFTER` | 5 s (1–10) | `Retry-After` of the anonymous shares' `503` (workers and bytes) | `rest-data` |

"Both" means `rest` and `rest-data`: each runs its own limiter for the routes it serves. The pod-wide data budgets
(`vcell.api.data.workers`, `.secondary-workers`, `.inflight-bytes`, `.timeout`) are the data area's own settings
(dataset-metadata design §3.5), also runtime. Not settings, deliberately: the exemption of `/api/v2/version` (so a
refused client can always read why) and the pod-wide pool's `Retry-After` (30 s, DM-9, unchanged by D-20).

**Tested:** `AnonymousLimitQueueTest` runs a profile that overrides the capacity, its wait, queue and `Retry-After`
and the data share's queue and `Retry-After`; the pod reads them and the behaviour follows (a 4 s wait, a queue of 2,
`Retry-After: 3`). Its control, `AnonymousLimitSettingsDefaultsTest`, finds the defaults above without overrides, and
checks that each environment variable in this table sets its property (and that a misspelt one sets nothing).

**The desktop's side is not tunable from vcell-fluxcd:** the retry lives in the installed desktop
(`RetryAfterHttpClient`). Its numbers are Java system properties with these defaults, adjustable per install (`-D…` in
the launcher's vmoptions): `vcell.api.retry.503-attempts` (3), `vcell.api.retry.max-total-wait-seconds` (20),
`vcell.api.retry.jitter` (0.2), `vcell.api.retry.max-wait-seconds` (10, also for `429`). The signed-out heartbeat
interval (60 s, `AsynchMessageManager`, §4.1.1) is likewise desktop-side.

---

## 5. Observability

### 5.1 Metrics

All are SmallRye metrics (`MetricRegistry`, as `ClientVersionGate` uses), with labels bounded by design (style §7.3:
never an address or an id).

| Metric | Kind | Labels |
|---|---|---|
| `vcell_api_anonymous_requests_total` | counter | `area` (`core`, `data`, `v1`) |
| `vcell_api_anonymous_tokens_total` | counter (tokens charged, up front and by size) | `area` |
| `vcell_api_anonymous_limited_total` | counter | `reason` (`rate`, `hourly`, `concurrency`, `capacity`), `mode` (`enforce`, `observe`) |
| `vcell_api_anonymous_inflight` | gauge | — |
| `vcell_api_anonymous_tracked_clients` | gauge | — |
| `vcell_api_data_anonymous_workers_busy` | gauge (step 2) | — |
| `vcell_api_data_anonymous_inflight_bytes` | gauge (step 2) | — |
| `vcell_api_anonymous_waiting` | gauge (_amended 2026-12-04_, §4.1.2): requests waiting for the pod's capacity (in `observe`, simulated) | — |
| `vcell_api_anonymous_waits_total` | counter (_amended 2026-12-04_) | `mode`, `outcome` (`admitted`, `refused`, `abandoned`) |
| `vcell_api_anonymous_wait_milliseconds_total` | counter (_amended 2026-12-04_): ms waited by the waits that were admitted | `mode` |
| `vcell_api_data_anonymous_waiting` | gauge (_amended 2026-12-04_): reads waiting for the anonymous worker share | — |

Suggested alerts: `limited_total{reason="capacity"}` above 0 for 10 min (the anonymous share is saturated, which
may be a distributed crawl); anonymous workers busy at their share for 10 min.

### 5.2 Logs

- **The per-request line** (style §7.1, `RequestLogLine`) gains **`client.ip`** (ECS) and **`url.path`** (the raw
  path, capped at 200 characters), **for anonymous requests only** (D20-11). **`url.path` deviates from style §7.1**,
  which logs the route template, never the raw path; the deviation is limited to anonymous lines and needs the lead
  architect's OK (§10). The address lets the limits be tuned.
  The path gives the "distinct simulations per address per hour" signal of style §8.5, which the route template
  alone cannot. Signed-in lines stay as they are: they are identified by `user.id`. Addresses are personal data. They
  are already in the ingress logs in Loki under the same retention, so this adds no new kind of data.
- **Refusals are not on the per-request line.** The limiter and `RequestLogFilter` are both post-matching
  `@ServerRequestFilter`s, and `RequestLogFilter` registers its end handler as soon as it runs, so without care a `429`
  flood would still write one request line per refusal. Two rules prevent it: (1) the limiter's filter runs **before**
  `RequestLogFilter` (`@ServerRequestFilter(priority = Priorities.AUTHENTICATION + 100)`; `RequestLogFilter` keeps the
  default `Priorities.USER`), so a refusal aborts the chain before `RequestLogFilter` runs; and (2) the limiter marks a
  refused request in its `RoutingContext` (`vcell.limits.refused`), and `RequestLogFilter`'s end handler writes no line
  for a marked request, whatever the order. (2) keeps the rule if the order is ever changed.
- **Refusals are logged by the limiter itself.** It writes **one line per (address, reason) per 5-minute window**
  (`event.action: anonymous-limit`, `event.count`, `event.start`, `event.end`, `client.ip`, `user_agent.original`,
  `mode`), as the `/api/v0/events` line is windowed (`logWindowSeconds`). At most 1,000 windows are open at once;
  past that, refusals are only counted. No flood of log lines, whatever the request flood (§2.1).
- **At startup,** one line with the mode and the numbers, as the anonymous switch is logged today.

### 5.3 Queries to tune with (LogQL, against the `rest` namespace)

- Anonymous requests and tokens per address per hour: the top 20.
- Distinct `url.path` simulation ids per address per hour. More than 200 is a crawl (style §8.5).
- Would-be refusals in `observe` mode, by reason. These say whether the burst, the rate or the hourly bucket is the
  binding one.
- Anonymous desktop traffic (`user_agent.name: vcell-desktop`) against everything else, by version (AA §6.4).

---

## 6. Build plan

### 6.1 Steps

| # | PR | Contents | Tests | Size |
|---|---|---|---|---|
| 1 | Anonymous limiter (**built**, §6.1.1) | `org.vcell.restq.limits`: `ClientAddress` (`X-Real-IP` or the peer; IPv6 by /64), `TokenBuckets` (two buckets, an injectable clock), `AnonymousLimiter` (the bounded map, the concurrency counts, the modes), the `@ServerRequestFilter` for `/api/v1/**` and `/api/v2/**` (no token, or a token with no linked VCell account → charge or refuse; release on the response's end), the linked-account cache of §3.2 (60 s, 10,000 entries), the route weights; `too-many-requests` in `ProblemType`, `ProblemMapper` and the desktop's mapping; the OpenAPI filter that documents `429` on anonymous-capable operations; the settings of §4.1; the metrics; the windowed refusal log; `client.ip` and `url.path` on anonymous request lines; spec and clients regenerated | unit tests of the bucket arithmetic on a fake clock (refill, the two-bucket "both or neither", negative balance, `Retry-After` rounding); `@QuarkusTest`: an anonymous caller over the burst gets `429` with the problem body and `Retry-After`, and a signed-in caller at the same rate does not (control); two `X-Real-IP` values are limited separately; a token with no linked VCell account is limited like no token, a linked user's is not (control), a second request with the same token makes no identity-mapping query (cache), and a failing lookup treats the caller as signed in; per-address and pod-wide concurrency (`429` and `503`); `/api/v2/version` never refused; `observe` counts and never refuses; `off` charges nothing; **a refusal flood of 1,000 requests writes one line in total, counting every log line the pod writes** (request lines included; negative control: with the `RequestLogFilter` skip removed, 1,000 request lines appear); the `429` and `503` bodies and headers validated against `tools/openapi.yaml`; in a vcell-rest `@QuarkusTest`, **the generated Java client** (`RetryAfterHttpClient` inside it) against the real filter succeeds after the wait (negative control: with `Retry-After` above 10 s it does not retry). vcell-api-mapping: a round-trip test of the `too-many-requests` problem type (server mapping → body → `ProblemMapper` → the desktop's exception) | ~600 |
| 2 | Data-area shares and cost | `anonymous-workers` in `DataStorageWorkers`, `anonymous-inflight-bytes` in `ByteReservations` (taken from the resolved caller, so unlinked logins count); the size debit (§3.2) from the reservation to the request's bucket; `413` for an anonymous read over its byte share; the startup check; gauges. **Built (#2435): §6.1.2**, its size debit on step 1's `AnonymousLimits` | the fairness test: anonymous share saturated, a signed-in field read succeeds; **control:** share = whole budget, the same read gets `503`; an anonymous read over 96 MB is `413` with the sign-in detail, signed-in is not, **added as a row of the data endpoints' access matrices** (`DatasetInfoResourceTest`, `MeshResourceTest`, `FieldValuesResourceTest`); the anonymous share's `503` carries `Retry-After: 5`; the debit makes the next request wait; an unlinked login takes the anonymous share; all existing data tests unchanged | ~350 |
| 3 | Stage B configuration and the dev trial | **First, the client-address check (§3.1)** (_passed 2026-12-04 on 8.3.7.11 over the VPN: `rest-data` logged this workstation's VPN address as `client.ip`, and a forged `X-Real-IP`/`X-Forwarded-For: 192.0.2.1` was ignored; the public-internet path through the DMZ ingress is still to check_): a request from a known address to dev, its ingress log line and the `X-Real-IP` that vcell-rest logs; then the same request with a forged `X-Real-IP: 192.0.2.1` and `X-Forwarded-For`, which must **not** appear (the negative control). vcell-fluxcd: stage B on dev (`rest-data`, its Service, `vcell-api-v2-data-ingress` → `rest-data`, §3.6 and §4.3; in progress); dev's `rest.env` `VCELL_API_ANONYMOUS_LIMITS=observe`. **Trial (D20-12, amended 2026-12-04):** ~~a few days in `observe` on dev~~ the three steps of §6.2 item 3, **with field-values step 9 deployed**: a scripted classroom (30 anonymous desktops' request patterns from one address) and a scripted crawl from one address, first in `observe` and then in `enforce`, plus a Loki check of prod's real anonymous traffic; the numbers measured and **recorded here** (§4, revised if needed); then dev switched to `enforce` to confirm. ~~The release is cut only after this~~ _gate closed (lead architect, 2026-12-05), §4.1.3_ | the queries of §5.3; the trial's results recorded in this document | docs + fluxcd |

Steps 1 and 2 are independent and can be built in parallel. Step 3 needs both on dev. The whole plan is about
1.5 weeks.

#### 6.1.1 Step 1 as built

_Built 2026-12-03 on branch `api-v2/d20-step1-anonymous-limiter` (PR #2436). Defaults taken where the design was
silent are listed below, for the lead architect to confirm or overrule._

**Code** (vcell-rest, `org.vcell.restq.limits`):

- `AnonymousLimitFilter`: the post-matching `@ServerRequestFilter(priority = Priorities.AUTHENTICATION + 100)` for
  `/api/v1/**` and `/api/v2/**` (area `v1`, `core` or `data`); `/api/v2/version` exempt (any method, with or without a
  final slash, as the `426` gate exempts it). An admitted request's slots are released once **both** its processing has
  finished (RESTEasy Reactive's completion callback: the method has returned or thrown and its response, streamed or
  not, has been produced) **and** its response has ended or its connection closed (Vert.x's end handler), whichever is
  later. So a client that drops its connection, or an ingress that times out a hung request, does not get the slots back
  while the server still works (pre-merge review, item 2). Both are registered before any work, and both always fire.
  On a non-blocking route (`Multi`/`Uni`, today only v1's export status stream), where filters run on the event loop, a
  second filter (priority `AUTHENTICATION + 50`) resolves an uncached login on a worker thread first and keeps the answer
  in the request, so the identity-mapping query never runs on the event loop (review, item 5).
- `CallerKinds` / `CallerKind` (`ANONYMOUS`, `UNLINKED_LOGIN`, `LINKED_USER`; `isAnonymous()`): the D20-2
  classification with the (issuer, subject) cache of 60 s and 10,000 entries. `CallerKinds.current()` resolves the
  current request once and keeps the answer in its `RoutingContext`. **This is the API step 2 uses** for the data
  shares. A failed lookup is `LINKED_USER` and not cached (§3.2). **Defaults:** a login linked to several VCell users is
  `LINKED_USER` (its endpoint refuses it, `Callers`); a token with no issuer or subject is `UNLINKED_LOGIN`, with no
  query (as `Callers` reads it).
- `ClientAddress` (`X-Real-IP`, else the peer; IPv6 keyed by /64; an IPv4-mapped address by its IPv4 address).
  **Default:** a header value that is not an IP literal falls back to the peer, and is never looked up as a host name.
- `TokenBuckets` (an injectable clock), `AnonymousLimiter` (the Guava map of addresses, the concurrency counts; the
  address's concurrency and buckets are checked **before** the pod's cap, so an address over its share is always told
  `429` and never counts against the pod, review item 4),
  `AnonymousLimits` (wiring, metrics, the windowed refusal log, and `debitReservedBytes(long)`: **the size debit step 2
  calls** once a read has sized its reservation), `RouteWeights` (the four heavy v1 routes at 10, as written; _2026-12-16:_ five since #2545 added the error reports, CD-118; `HEAD` costs what `GET` costs, since JAX-RS runs the
  `GET` method for it, review item 1),
  `AnonymousLimitSettings` (the settings of §4.1, checked at startup, one startup line), `LimitMode`, `RefusalLog`.
- `too-many-requests` (429) in `ProblemType`; `Problem` gains the extension member `reason`;
  `ProblemMapper.tooManyRequests`, `forStatus(429)` and `toDomainException` ("The server is busy; try again
  shortly."). The desktop's v1 mapping (`ExceptionHandler`) already mapped `429`; a test now pins it with a problem body.
- `AnonymousLimitResponsesFilter` (an OpenAPI build filter): `429` and `503`, each with `Retry-After`, on every
  `/api/v1` and `/api/v2` operation with no security requirement or an optional one (48 operations). An operation that
  already documents a `503` keeps its text, extended. The spec and the three clients are regenerated.
- `RequestLogFilter` / `RequestLogLine`: `client.ip` and `url.path` on anonymous lines. No line for a request the
  limiter marked refused (`vcell.limits.refused`), read when the response ends, so the rule holds whatever the order.

**Defaults and deviations to confirm:**

1. **The numbers are published in each `429`'s response text only, not in `info.description`** (D20-8 names both).
   The generators copy `info.description` into the header of every generated file (about 480 Java files alone), so a
   change there churns all three clients. A deviation; reversible.
2. **Which operations document `429` and `503`:** those with no security requirement, or an optional one. A login with
   no linked account is limited as anonymous (D20-2) on **every** route, secured ones included (for example
   `/api/v1/users/mapUser`), where its `429` is then not documented. Documenting it on every operation is the
   alternative.
3. **`observe` keeps `enforce`'s state exactly:** a would-be refusal takes no tokens and no concurrency slot, so the
   counts are what `enforce` would see. **`off` does nothing at all**, so anonymous request lines then carry no
   `client.ip` or `url.path`.
4. **The per-pod concurrency default is 10** (§4.1). `rest-data`'s 5 (D20-4) is set by its deployment
   (`VCELL_API_ANONYMOUS_CONCURRENT=5`) in step 3's vcell-fluxcd change; the code does not derive it from
   `vcell.api.areas`.
5. **The refusal log line** carries `event.reason` (the window's key) and `url.path` (the window's first path) besides
   the fields of §5.2; `client.ip` is the window's first address (an IPv6 window stands for its /64). A window is
   written when it closes: by a sweep every 60 s, by the next refusal of its key, or at shutdown.
6. **The `503` of the pod's anonymous capacity carries no `reason` member** (§3.5 lists `reason` for `429` only). It
   is not logged at `ERROR` as other `5xx` are: it is capacity by design, logged per window.
7. **v1 paths get the same `application/problem+json` bodies for `429` and `503`** (v1 had no `429`). Documenting
   problem responses on v1 operations also makes the generated clients send `Accept: application/json,
   application/problem+json` on them. _Kept 2026-12-10 (lead architect, contract defaults CD-113); v1 is retiring.
   The v1 operations' `429` and `503` in `tools/openapi.yaml` document the problem bodies; every other v1 error keeps
   `VCellHTTPError`._
8. **Tests run in `observe`** (`%test.vcell.api.anonymous.limits=observe`): every test request is classified and
   counted, none refused. The limiter's own tests set `enforce` (and `observe`, `off`) with small numbers (burst 10 at
   0.01/s, hourly 15, 2 per address, 4 per pod).
9. **The flood test counts lines at `INFO` and above** (prod's level). Its negative control exercises rule 2 of §5.2:
   refusals marked after the request log filter ran (a test-only endpoint, as if the filters' order had changed) write
   1,000 request lines once the skip is removed. With rule 1 in place a real refusal never reaches that filter, so
   removing the skip alone would show nothing.

10. **Requests that match no route are not charged** (a `404` for an unknown path, a `405`). The filter runs after
    routing, so they never reach it. §3.2 charges "every `4xx`"; these cost no database work (routing answers them), so
    the deviation is harmless. Requests that match a route and then answer `4xx` (`404` for an unknown id, `304`,
    `401` from the endpoint) are charged, as §3.2 says.
11. **The flood test counts the limiter's, the request log's and the problem responses' categories** at `INFO` and
    above, not every category: an unrelated `INFO` line (a scheduler, the broker) written during the flood would
    otherwise fail it.

**Pre-merge review (2026-12-03), items 1 to 7:** each code item was first shown by a test that failed on the code as
first pushed (`HEAD` charged 1 token; an aborted request's slots released at once; the lookup on the event loop for the
export status stream; an address over its share refused `503` while the pod was full), then fixed. The tests no longer
depend on timing: the test rate is 0.01 tokens/s, so a spent burst stays spent, and the generated-client test waits on a
concurrency refusal (`Retry-After: 1`) whose slots come back during the wait. Test addresses are unique
(100.64.0.0/10). A streamed (Arrow) response whose client leaves mid-stream keeps its slot until the stream has ended
(a guard for the completion callback; it passes on the first code too, whose end handler did not fire there).

**Tests** (row 1's list and the review's): `TokenBucketsTest` (8), `AnonymousLimiterTest` (7), `LimiterPartsTest` (8: the address, the
weights with `HEAD`, the areas, the mode, the settings, the windowed log and its 1,000-window cap);
`AnonymousLimitFilterTest` (15,
`@QuarkusTest`, `enforce`): over the burst `429` with the problem and `Retry-After`, validated against the spec, and its
control, a linked user at the same rate; two addresses; an unlinked login like no token; the lookup cache; a failing
lookup as signed in, and its control; per-address concurrency `429` and pod capacity `503` (validated against the spec),
with a linked user served; `/api/v2/version` never refused; the generated Java client succeeding after the wait, and its
negative control (`Retry-After` over 10 s: sent once, not retried); `HEAD` on a heavy route; an aborted request and
an aborted stream keep their slots until the work ends; the lookup off the event loop. `AnonymousLimitObserveTest` (2),
`AnonymousLimitOffTest` (1). `AnonymousRefusalLogTest` (3): the 1,000-request flood writes one line in total, its
negative control, and `client.ip` and `url.path` on anonymous lines only. vcell-api-mapping
`TooManyRequestsRoundTripTest` (4), `ProblemTypeTest` (+1), vcell-apiclient `ExceptionHandlerTest` (+2 cases).

**Amended 2026-12-04 (lead architect): the wait for the pod's capacity** (§4.1.2; branch `api-v2/d20-brief-queueing`).
The trial's burst (§4.1.2) replaced the capacity's immediate `503` with a short queue:

- `QueuedPermits` (new): permits with a bounded first-come-first-served queue, nothing blocking; a released permit
  goes straight to the first waiter, a cancelled ticket never held one. The pod's capacity in `AnonymousLimiter` is
  one (it replaces the `AtomicInteger`), and so is the data area's anonymous worker share (§6.1.2).
- `AnonymousLimiter.admit(key, tokens, mayWait)`: an `Admission` is admitted, **waiting** (holding the address's slot
  and the tokens, `whenGranted()`), or refused; `abandon()` ends a wait and gives both back (`TokenBuckets.credit`);
  `release()` of a wait not granted yet gives the slots back as soon as it is granted (the `observe` simulation).
- `AnonymousLimits.admit` lets a request wait when `capacity-wait` is above 0 and the mode is not `off`, times the
  wait on one daemon timer thread (`vcell-anonymous-wait-timer`), and counts a `capacity` refusal only when the wait
  ends without a slot. `AnonymousLimitFilter.limit` now returns `Uni<Response>`: in `enforce` a waiting request is
  suspended until its `whenGranted()` completes (the `503` is built beforehand, on the request's thread); in `observe`
  it is served at once. The response's end handler abandons a wait whose client left.
- Settings `capacity-wait` (10 s, 0 to 20 s) and `capacity-queue-max` (50), checked at startup and on the startup line.
- **Every number a setting** (§4.5, lead architect 2026-12-04): besides the two above, `capacity-retry-after` (2) and
  `concurrency-retry-after` (1), until then constants of `AnonymousLimiter`, and the route weights (`heavy-weight`
  10, `heavy-routes`, `free-routes`), until then a table in `RouteWeights`; in the data area
  `vcell.api.data.anonymous-retry-after` (5, until then `DataShare.ANONYMOUS_RETRY_AFTER_SECONDS`) and
  `anonymous-secondary-workers` (0, the computed default). All on the startup lines; `AnonymousLimitSettingsDefaultsTest`
  (2) and `AnonymousLimitQueueTest.theOverriddenSettingsAreTheOnesThePodRuns` test them, `LimiterPartsTest` and
  `AnonymousDataSharesTest` their ranges and effect.
- Metrics: `vcell_api_anonymous_waiting` (gauge), `vcell_api_anonymous_waits_total{mode,outcome}`,
  `vcell_api_anonymous_wait_milliseconds_total{mode}`.
- **Defaults taken in the build**: the `Retry-After` of the capacity's `503` stays 2 s after a wait (the queue may
  have freed by then; the desktop's retries are spread by ±20%). A waiting request takes its tokens when it joins the
  queue (so they bound it as they bound an admitted one) and gets them back if it never gets a slot. `observe`
  simulates the wait, rather than counting "would have waited" and "would have refused" apart; its capacity refusals
  are a lower bound of `enforce`'s under sustained load (§4.1.2 item 1, corrected after the review of #2450);
  `waits_total{mode="observe"}` counts the would-be waits besides.
- **Tests:** `AnonymousLimiterTest` (+8, Fast: a wait gets the freed slot, handed over; the control without waiting;
  a full queue takes nothing; an abandoned wait never takes the slot and gives back its tokens and address slot; a
  grant that wins the race with a timeout; first come first served; the `observe` release before the grant;
  `QueuedPermits`' order and its control, a queue of 0). `LimiterPartsTest` (the settings' defaults and ranges).
  `AnonymousLimitQueueTest` (6, `@QuarkusTest`, `enforce`, wait 4 s, queue 2, **one event loop**): a request that
  finds the pod full waits and is served when a slot frees (its control: the same request with the wait at 0 is
  `503` at once, `AnonymousLimitFilterTest` in profile `Enforce`, now with `capacity-wait=0`); a full queue is `503`
  at once and takes no tokens; a wait that times out is `503` with `Retry-After: 2`, counted once, its token given
  back, no slot taken; a client that leaves while it waits leaks no slot and the gauge returns to 0; the generated
  Java client retries the `503` and succeeds; **the export status stream (a non-blocking route) waiting with the
  capacity full leaves the only event loop free** (`GET /api/v2/version` answers in well under 1 s while it waits;
  negative control: the loop blocked on purpose for 1.5 s holds the same probe up; checked once more by making the
  filter block on the outcome, which failed the test at 4 s). `AnonymousLimitObserveQueueTest` (2, `observe`): a
  would-be wait that a slot ends in time is served and never counted as a refusal; one with no slot in time is counted
  once, when its wait ends (control: `AnonymousLimitObserveTest`, wait 0, counts at once).

#### 6.1.2 Step 2 as built

_Built 2026-12-03 in parallel with step 1 (#2435, branch `api-v2/d20-step2-data-shares`); rewired onto step 1's API
(#2436) on 2026-12-04._

- **Settings** (§4.2, `application.properties`): `vcell.api.data.anonymous-workers=4` and
  `vcell.api.data.anonymous-inflight-bytes=100663296`, as decided. `AnonymousDataSharesCheck` refuses to start unless
  each share is at least 1 and leaves signed-in reads at least 1 worker and 64 MB (so a share equal to its whole budget
  is refused, the stricter of §4.2's two sentences).
- **Who takes the shares:** every read of a `ResolvedDataset` carries a `DataShare`, chosen in
  `SimulationDataStore.resolve` from the caller the endpoint resolved (`Callers.optionalLinkedUser`: null for no token
  and for an unlinked login, D20-2). It is asked of one small interface, `DataShareCallers`, answered by
  `LimiterDataShareCallers` on step 1's API: anonymous when the endpoint resolved no linked user (§3.3, "every read whose
  resolved caller is null"). Step 1's `CallerKinds` is not asked: it caches a login's link for 60 s, and taking it
  (alone or with the resolved caller) held linked users to the anonymous shares for that minute. The first rewiring did
  that, and 5 tests of `DatasetInfoResourceTest` caught it (a linked user's read refused `503` by the full anonymous
  share).
- **Workers:** `DataStorageWorkers.call(DataShare, …)` takes an anonymous permit first, then the pod-wide one, and returns
  both; the share full is `503`, `Retry-After: 5`, with the detail of §3.3 ("busy reading data for visitors who are not
  signed in … or sign in"). The pod-wide `503` keeps `30`. The share-less `call(what, read)` is a signed-in read, so a
  caller that does not pass a share (field data, owner and admin only) is unchanged.
- **Secondary storage** (default taken in the build, pre-merge review of #2435): §4.2 has anonymous secondary reads
  "taken within the 4 above", which let 4 anonymous reads stalled on a slow secondary server hold all 4 secondary
  permits and refuse every signed-in secondary read `503` for minutes. Anonymous reads therefore also take one of
  **`min(anonymous-workers, secondary-workers - 1)`** anonymous secondary permits (3 of 4 by default; none free is the
  share's `503`, `Retry-After: 5`), so signed-in reads always keep at least one, and `AnonymousDataSharesCheck` refuses to
  start unless `secondary-workers` is at least 2. No new setting.
- **Bytes:** `ByteReservations.open(what, DataShare)`; an anonymous reservation takes its bytes from the share and the
  budget. Over the share is `413 too-large` with "Sign in to read fields this large, or export the results"; over the
  whole budget stays the pod-wide `413` for everyone. The share full is `503`, `Retry-After: 5`; the budget full keeps
  `10`. This covers field values, element tables **and particles** (all share one reservation budget). A particle read
  grows its reservation (by doubling, as the file is read) within the budget it is taken from, the share for an
  anonymous read, and never past what that budget holds beside the species names; a set over the share is `413` with
  "Sign in to read sets this large" (pre-merge review of #2435: it grew toward the pod's limit, so a set that fit the
  share could be refused).
- **Size debit** (§3.2): charged **once per reservation, at the most bytes it held**, when its response starts writing,
  or when it is released if it never does. A read refused before it held anything is not charged. The charge is
  step 1's `AnonymousLimits.sizeDebitOfCurrentRequest()`, **captured on the request's thread** in `resolve`: it holds
  the charged client address, not the request, so a storage worker or an I/O thread charges it later without the
  request's context, and it never throws. It takes `bytes / bytes-per-token` tokens from the address's buckets, even
  below zero; a request the limiter did not charge (mode `off`, a linked user) is not debited.
- **Gauges:** `vcell_api_data_anonymous_workers_busy`, `vcell_api_data_anonymous_inflight_bytes`.
- **Tests** (row 2's list): `AnonymousDataSharesTest` (21, Fast; with the secondary fairness test and its control, and
  an anonymous particle set that fits a smaller share and was refused before the fix): both shares' `503`s and `413`, with **controls**
  (share = whole budget leaves a signed-in read `503`), permits and bytes given back on refusal, the debit's measure and
  once-only, the seam, the startup check. `@QuarkusTest`: the fairness test for workers and for bytes, each with its
  control (`FieldValuesResourceTest`); a row of the access matrices for the shares (`DatasetInfoResourceTest`: the
  worker share; `MeshResourceTest` and `FieldValuesResourceTest`: the byte share, `413` with "Sign in" for anonymous and
  unlinked logins, `200` for linked users); `Retry-After: 5`; an anonymous read's and an unlinked login's addresses lose
  1 token plus 1 per `bytes-per-token` reserved, measured on the bucket, and a linked user's reads leave a tracked address's balance unchanged (control: the address first spends a token anonymously, so a debit would show);
  **the debit makes the next request wait**: an address left 2 tokens gets `429` with `Retry-After` after a field read
  whose size is debited, and is admitted after the same read with `bytes-per-token` at its 8 MB default, which debits
  nothing (control). The fixtures' fields reserve about 0.2 MB (a batch buffer is sized to the field, not 16 MB), so
  these two tests charge a token per 16 KB (`AnonymousLimits.setBytesPerTokenForTesting`), and the second switches the
  test profile's `observe` to `enforce` for its duration (`AnonymousLimitSettings.setModeForTesting`). All existing data
  tests pass unchanged.

**Choices made in the build, for the lead architect to confirm:**

1. **The debit's measure is a reservation's peak**, which counts a function's k + 1 arrays while it is evaluated and,
   for a field of unknown size (Chombo, moving boundary), the upper-bound reservation held during the read. §3.2 says
   "when a data read has sized its byte reservation"; the peak is the conservative reading (it charges what the read
   held, never less).
2. **An anonymous read of a field of unknown size reserves at most a quarter of the anonymous share** (24 MB), not a
   quarter of the pod budget (64 MB): FM §4.3's "a quarter of the budget", applied to the budget the read is taken from.
3. **`DatasetInfoResourceTest`'s row is the worker share's `503`, not a `413`:** the info endpoint reserves no bytes, so
   "an anonymous read over 96 MB" cannot happen there.
4. **Who is anonymous for the shares is the endpoint's resolved caller, not `CallerKinds`** (above). The limiter and the
   shares can then differ for at most 60 s after a login is linked or unlinked: a request the limiter charged as
   anonymous may read as a linked user (no share, no debit), or the reverse (the share, but no debit). The shares follow
   the access decision.
5. **The spec:** step 1's OpenAPI filter already adds "this server's capacity for anonymous callers is full" to the data
   endpoints' `503`, which covers the shares' `503`. Step 2 adds to each data endpoint's `413` that reserves memory
   (field values, both element tables, particles) "also when a caller who is not signed in asks for more than this
   server reads for such callers at once: sign in". The clients were regenerated.
6. **A test seam clamps the byte share to the budget** (`min(anonymous-inflight-bytes, inflight-bytes)`) when a test
   builds a smaller budget; in a deployment the startup check refuses such settings, so the clamp never applies.

**Amended 2026-12-04 (lead architect): the wait for the worker share** (§4.1.2, §4.2; branch
`api-v2/d20-brief-queueing`).

- `DataStorageWorkers.call(DataShare, …)` takes the anonymous permit from a `QueuedPermits` (§6.1.1) before the
  pod-wide one: none free, it waits on the request's thread for up to `anonymous-queue-wait`, if fewer than
  `anonymous-queue-max` wait, checking every 100 ms whether its client has gone (`DataShare.clientGone()`, answered by
  `LimiterDataShareCallers` from the response captured in `resolve`). It never waits on the event loop or on a storage
  worker (a thread-local marks the pool's threads). The pod-wide permit is still `tryAcquire` at once. Settings
  `vcell.api.data.anonymous-queue-wait` (10 s) and `anonymous-queue-max` (50), checked by `AnonymousDataSharesCheck`
  (0 to 20 s; at least 0). The share-less constructors keep a wait of 0 (refused at once), as before.
- Gauge `vcell_api_data_anonymous_waiting`.
- **Tests:** `AnonymousDataSharesTest` (+9, Fast; the two on arrival order, §4.1.2 item 7): with the share's 4 permits held, a fifth read waits and is served
  when one frees, holding no storage worker meanwhile, and its control (wait 0: `503` at once, `Retry-After: 5`); a
  full queue is `503` at once and a wait that times out is the share's `503` with `Retry-After: 5`, never having taken
  a permit; a read whose client left gives up its place without a permit and the share serves again; a signed-in read
  is served at once while an anonymous one waits; a read already on a storage worker never waits; the queue's
  settings. `DatasetInfoResourceTest` (+3, `@QuarkusTest`, through `GET …/info`): the fifth anonymous read waits and
  is served when a worker frees, while a signed-in read is served at once; the control with the wait at 0 (`503`,
  `Retry-After: 5`, at once); a waiting client that disconnects leaks no permit and the queue returns to 0.

**Pre-merge review of #2450 (2026-12-04), items 1 to 5:** each code item was first shown by a test that failed on the
code as first pushed, then fixed.

1. A conditional data request waited for the worker share once per storage read (the version, then the metadata),
   queuing again behind later requests: `DatasetInfoResourceTest.aConditionalAnonymousReadWaitsForTheWorkerShareOnlyOnce`
   counted 3 waits for 2 requests. Fixed by `AnonymousLease` (one permit per request, reused by its later reads, given
   back by `AnonymousLeaseFilter` or the response's end once no read of it is on a worker; §4.1.2 item 2), and the
   startup check of `capacity-wait` + `anonymous-queue-wait` at most 20 s.
2. `whenGranted()` handed out the ticket's own future; Mutiny's cancellation of it left the ticket waiting, a later
   release granted it into a completed future, and the pod slot leaked (`AnonymousLimiterTest`: 1 slot left in use).
   `QueuedPermits.Ticket.outcome()` now hands out a copy; the grant is decided by the ticket's state.
3. A share wait that ended treated "could not cancel" as "granted", so a ticket cancelled already would have released
   a permit it never held. `Ticket.leaveOrHold()` decides by the state (`AnonymousLimiterTest`).
4. `FieldReadSettingsCheck` now requires `unwritten-timeout` ≥ `anonymous-queue-wait` + `timeout` + 10 s: the
   reservation is opened before the wait, and stays there.
5. `observe`'s capacity refusals are a lower bound of `enforce`'s under sustained load, not an exact count (§4.1.2
   item 1); the text and comments said otherwise.

**Amended 2026-12-04: the secondary share waits too** (§4.1.2 item 2; branch `api-v2/d20-secondary-queue`). The trial on
8.3.7.13 still got 18 immediate `503`s of 20 opens, because its datasets are on secondary storage and
`DataStorageWorkers.onSecondary` still refused at once (`tryAcquire`, on the worker).

- The anonymous secondary permits are a `QueuedPermits` (same size, `min(anonymous-workers, secondary-workers − 1)`
  by default or `anonymous-secondary-workers`; queue `anonymous-queue-max`). On the worker, `onSecondary` takes one at
  once if it is free and nobody waits (adopted by the request's `AnonymousLease`), else throws `NeedsSecondaryPermit`
  before touching secondary storage; `call(DataShare, …)` catches it on the request's thread, waits for the permit
  there (the worker has been given back), adopts it into the lease and sends the read again. With the wait at 0, or a
  read that is not anonymous, nothing changes.
- Every anonymous read now has a lease: a read not tied to a request gets one for its call, so the rules are the same.
  Both waits of a request draw on one budget (`AnonymousLease.remainingWait`).
- Gauge `vcell_api_data_anonymous_secondary_waiting`; `tools/d20-trial/summarize.py` watches it.
- **Pre-merge review of #2454 (2026-12-04), each shown first by a failing test:**
  1. The retry ignored a lease that had ended while the first read was on a worker (its worker-share permit already
     given back): the retried read ran holding no worker-share permit and its read count went to −1, and a narrower
     race could let `NeedsSecondaryPermit` escape as a `500`. The retry (`retryOnSecondary`) now checks the client and
     the lease, takes a worker-share permit if the lease holds none, and turns a second `NeedsSecondaryPermit` into the
     share's `503`; a call that took permits after its request ended gives them back if it fails before its read
     (`AnonymousLease.releaseIfEndedAndIdle`).
  2. Head-of-line blocking: the request gives its worker-share permit back before it waits for a secondary one (§4.1.2
     item 2). The test: secondary storage stalled, a secondary-bound request waiting, an anonymous primary read is
     served at once (it timed out at 1 s before the fix).
  3. Tests: a request's waits at both shares stay within its one budget, wired through the waits themselves; the request
     lease's paths (several reads, `end()` while a read is on a worker, `end()` while it waits, a client gone while its
     read is on a worker).
- **Tests:** `AnonymousDataSharesTest` (+5, Fast, and +5 after the review of #2454 above): with the 3 anonymous secondary permits held, a fourth anonymous
  secondary read waits and is served when one frees, holding no secondary permit meanwhile, while a signed-in
  secondary read is served at once (this test failed on the code before the fix: the read was refused at once); its
  control with the wait at 0 (`503`, `Retry-After: 5`, at once); four waiting secondary readers served in arrival
  order; a client that leaves while it waits leaks no permit of either share; one wait budget for both waits.
  `DatasetInfoResourceTest` (+2, `@QuarkusTest`, through `GET …/info`, with a storage stand-in that puts every
  dataset on secondary storage, as `SimulationDataStoreTest` does, since the test fixtures have no secondary root):
  the fourth anonymous read waits and is served, a signed-in read is served at once meanwhile, a waiting client that
  disconnects leaks nothing and every permit comes back; its control with the wait at 0.

### 6.2 Order relative to the master-line release, and prod's switch

_Decided 2026-12-03 (lead architect: D20-12, D20-13, D20-16)._

1. **Steps 1 and 2 merge before the master-line release is cut,** so that its image carries the limits.
2. **Stage B runs on dev** (`rest-data` and its route; in progress), with field-values step 9 deployed.
3. **The trial gates the release** (D20-12, _amended 2026-12-04_; **gate closed (lead architect, 2026-12-05)**, results in §4.1.3, the master-line release no longer waits on it): ~~a few days in `observe` on dev~~ three steps,
   which take hours, not days, and whose results, not elapsed time, are the gate. Dev has almost no organic anonymous
   traffic, so days of watching it would add little; the real patterns are prod's (in Loki).
   1. **Scripted traffic on dev in `observe`** (`tools/d20-trial/`): a classroom (30 anonymous desktops from one
      address, each opening a result and scrubbing time, with the desktop's 60 s signed-out heartbeat, §4.1.1) must
      produce **no** would-be refusals, and a crawl (one address
      walking many public simulations) **must**.
   2. **Dev switched to `enforce`** (one vcell-fluxcd line) and both re-run: the classroom still not refused; the crawl
      refused with `429` and a sensible `Retry-After`; the desktop shows "server busy"; the anonymous in-flight gauge
      returns to 0 (no leaked slots). _Amended 2026-12-04 (lead architect), §4.1.2:_ the classroom's opens **may wait**
      (for the pod's capacity and the worker share) but must not be refused; the run reports the opens' p95 time and
      the mean server-side wait, and both waiting gauges return to 0.
   3. **Prod's real anonymous traffic checked in Loki** (ingress access log, which carries the real client address):
      requests per address per hour and per minute over the retained window, against burst, rate, hourly and
      concurrency, to confirm the numbers neither refuse real users nor let a crawler through.
   The numbers are recorded in §4 (revised if needed). The gate closed 2026-12-05 and the release no longer waits on the trial. Risk accepted with the amendment:
   a real usage pattern the scripts and the logs did not show could trip the limits after cutover; prod can return to
   `observe` or loosen a number with one `rest.env` line (rolls `rest`, no outage), the desktop treats `429` as
   "server busy" and retries once, and `vcell_api_anonymous_limited_total` shows it at once (§5.1).
4. **The cutover change** (vcell-fluxcd #75, updated) carries the image bump, stage B's `rest-data` deployment and data
   route with D-20's ingress limits, and **`VCELL_API_DATA_ANONYMOUS=true`** (D20-13). The limiter starts in
   **`enforce`** on prod. Desktops that are not signed in therefore keep the result viewing 8.1 guests have, from the
   first day (RELEASING item 13). It needs the lead architect's explicit OK, like every prod release (plan §5.1 rule 1).
5. **Rollback of the switch alone:** setting `VCELL_API_DATA_ANONYMOUS=false` is a `rest.env` change. It rolls the
   deployments that read `rest-config` (`rest` and `rest-data` with `RollingUpdate`, no outage; `export` with
   `Recreate`, 1 replica, a short export outage). It removes no client contract, because desktops already handle `401`
   as "Sign in to view results" (AA §4.3). So turning the switch off is always safe, at the cost of that export
   restart.

**Parity also needs the desktop's reads.** Until the desktop reads dataset info and field values over v2
(dataset-metadata step 7 together with field-values step 9, decision H), a session that is not signed in has no result
viewing on any site (AA §6.2). _Decided 2026-12-03 (lead architect, RELEASING item 13):_ D-20 and field values steps
7–10 are prerequisites of the master-line release.

---

## 7. What D-20 does not do

- **Per-identity limits for signed-in callers** (style §8.3) and automation tokens (§8.1–8.2). These come later, with
  telemetry from signed-in use (D20-14).
- **`/api/v0`.** #75 refuses crawler user agents there, and v0 retires in Phase 8 (D20-15).
- **The anonymous `vcInfoContainer` cache** (§3.4): a follow-up.
- **A usage policy and a documented bulk route** (style §8.6). The exports and Zenodo archives exist; writing the
  policy is separate.

---

## 8. Decisions (decided by the lead architect 2026-12-03)

| # | Decision | Decided | Why | Status |
|---|---|---|---|---|
| D20-1 | Where limits are enforced, and where state lives | **Three layers** (§3): ingress guard on `/api/v2/data/`; app limiter for anonymous callers; anonymous data-area shares. **State in memory, per pod**; no shared store, no DDL | the in-app layers know the caller class and the cost; the ingress layer stops floods before Java; per-pod state is exact to within the replica factor, and the shared database is the load we are shedding | decided as default |
| D20-2 | Who the limiter treats as anonymous | **Requests with no token, and requests whose token has no linked VCell account.** Only linked VCell users are exempt. Both kinds go through the limiter and use the anonymous data shares. One cached account lookup per token (60 s, bounded; §3.2), as `AccessPolicy` already pays | the data endpoints already read an unlinked login as anonymous (DM-15); limits follow the same rule | decided 2026-12-03 (lead architect) |
| D20-3 | The client's address | **`X-Real-IP`**, set by ingress-nginx and overwriting what the client sends; trusted without a proxy list because the rest Services are reachable only through the ingress; IPv6 keyed by /64. Quarkus's forwarded-header support stays off | read from the ingress-nginx template and the Service; confirmed by step 3's check and negative control before prod | decided as default |
| D20-4 | Numbers, per pod | burst **120** tokens, rate **3**/s, hourly **3,000**; **64** concurrent per address (_amended 2026-12-05 (lead architect) from 16, after the trial (§4.1.3): 20 desktops opening together held about 60 requests in flight and a cap of 16 refused 15 of the 20 opens; amended 2026-12-04 (lead architect) from 4: one desktop opening a mesh reached 4, and a classroom shares one NAT address; on `rest-data` the pod's 5 is then the effective bound per address; §4.1.1_); **10** anonymous concurrent per `rest` pod and **5** per `rest-data` pod (half its 10-connection pool; lead architect 2026-12-03, stage B, rather than enlarging the pool), _with a queue in front (amended 2026-12-04 (lead architect): a request within its address's share waits up to **10 s** for the pod's capacity, at most **50** waiting per pod, instead of a `503` at once; the trial's 20 desktops opening together met 14 would-be capacity refusals; §4.1.2)_; 50,000 tracked addresses. **One tier** for all anonymous callers, with or without the client-version header: a deliberate simplification of style §8.1 (§4.1). Revised from the dev trial (D20-12) | §4.1; about 2× over 2 pods; the headers are trivially forged | decided as default |
| D20-5 | Cost weights | **1** token per request (`304`/`404` included); **10** for four heavy anonymous v1 routes (_2026-12-16:_ and, since #2545, `POST /api/v2/support/error-reports`, each report an email; five heavy routes, §4.5); **+1 per 8 MB** reserved, debited after admission; `/api/v2/version` exempt; **0** for `GET`/`HEAD /api/v2/announcement` (_amended 2026-12-04 (lead architect): the signed-out desktop's heartbeat, 1,200 an hour per desktop at 3 s, refused a classroom behind one address; still admitted, so it holds concurrency slots and is counted and logged; §4.1.1_) | style §8.3; a request is never refused half-way; a big field slows the next request instead | decided as default |
| D20-6 | Anonymous shares of the data area | **4 of 16** workers; **96 MB of 256 MB** in-flight bytes, **re-sized from field values step 1's dev counts and stage B's pod size** before the cutover; _Decided 2026-12-11 (lead architect, CD-116), from the dev measurement of §3.3:_ **96 MiB is kept**; functions with field arguments on public 3D results above roughly 3.5–5M elements need sign-in; JSON cap and `field-max-values` unchanged; an anonymous read over its share is `413` with "sign in"; the shares' `503`s carry `Retry-After: 5`. _Amended 2026-12-04 (lead architect): a read that finds the **worker** share full waits up to **10 s** for a permit, at most **50** waiting per pod, holding no database connection and no storage worker; the **byte** share still answers at once (it is sized on a worker). The trial's 20 desktops opening together got 18 immediate `503`s from the worker share; §4.1.2_ | signed-in reads always keep 12 workers and 160 MB. The gap against 8.1 guests (§3.3): stored fields above roughly 10⁷ values and one-argument functions above roughly 4 × 10⁶ values need sign-in | decided as default |
| D20-7 | Status codes | over the caller's share: **`429 too-many-requests`** (HV-17's type) with `Retry-After` (seconds to refill, at least 1, normally at most 3) and `reason`; the pod's anonymous capacity full: **`503 service-unavailable`**, `Retry-After: 2`; the data shares full: `503`, `Retry-After: 5`; ingress refusals `429` (configured); the spec documents both `429` and `503` on every anonymous-capable operation | the hosted viewer's rule (§4.2): the caller's share → `429`, capacity → `503`; ~~the desktop's `RetryAfterHttpClient` retries only `429`, waiting up to 10 s; a `503` is shown at once~~ _amended 2026-12-04 (lead architect): the desktop retries a `429` once and a `503` **with** `Retry-After` (at most 10 s) up to 3 attempts in all, ±20% jitter, at most 20 s of waits, then "server busy"; a `503` without `Retry-After` is shown at once. The `503`s of capacity come only after the server's own short wait (§4.1.2)_ | decided as default; amended 2026-12-04 |
| D20-8 | `RateLimit-Policy` / `RateLimit` headers | **Not sent in D-20**; the numbers are published in the API description | the draft is still changing and no client reads the headers; can be added later as an additive change. Deviates from style §8.3 | decided as default |
| D20-9 | Response caching | **Unchanged (DM-13):** `ETag`, `private, no-cache`, cheap `304`s. No shared or proxy cache for results | a cache in front of results breaks immediate privacy changes and puts memory on the DMZ node | decided as default |
| D20-10 | The ingress guard | **`vcell-api-v2-data-ingress`** (`/api/v2/data/` → `rest-data`): `limit-rps` 20, burst ×5, `limit-connections` 32, `429`, #75's crawler user-agent refusal and `X-Robots-Tag`; part of stage B's configuration (D20-16): dev first, prod in the cutover change | annotations apply per Ingress object, so the core API, the desktop's polling and the webapp stay unlimited; generous enough for a signed-in class | decided as default. _Amended: connections raised to ≥64 (2026-12-06), dev first. Amended 2026-12-09 (lead architect): **`limit-rps` 40, burst ×5 (200), `limit-connections` 96**, from the dev trial (§4.1.4, §4.3)._ |
| D20-11 | Logging addresses | **`client.ip` and `url.path` on anonymous request lines only**; refusals windowed per (address, reason) per 5 min, at most 1,000 open windows, and never on the per-request line (§5.2). **`url.path` is a raw path: a deviation from style §7.1** (route templates only) | needed to tune limits and to see crawls (style §8.5); the same data is already in the ingress logs; no log flood | decided as default |
| D20-12 | Mode switch and the dev trial (**gate closed (lead architect, 2026-12-05)**; results in §4.1.3) | **`VCELL_API_ANONYMOUS_LIMITS`: `enforce`, `observe` or `off`**, code default `enforce`. **The dev trial gates the release:** ~~a few days in `observe` on dev~~ _amended 2026-12-04 (lead architect): scripted classroom and crawl in `observe`, then the same in `enforce`, plus a Loki check of prod's real anonymous traffic (§6.2 item 3)_, with field-values step 9 deployed, the numbers measured and recorded (§4); the release is cut only after that. **Prod starts in `enforce`** | the numbers are measured on the real desktop pattern before prod; prod never runs without limits | decided 2026-12-03 (lead architect) |
| D20-13 | When prod's switch turns on | **`VCELL_API_DATA_ANONYMOUS=true` in the master-line cutover change itself**, so desktops that are not signed in keep the result viewing 8.1 guests have from day one (RELEASING item 13). Steps 1–2 on master before the release is cut | parity at the cutover; the switch can still be turned off alone (§6.2 item 5) | decided 2026-12-03 (lead architect). _Amended 2026-12-06 (lead architect): parity holds for public spatial results only; non-spatial results ask a signed-out desktop to sign in until they ship on v2 (RELEASING item 13, AA-4)._ |
| D20-14 | Signed-in callers | **No per-identity limits for linked VCell users in D-20**; the ingress guard covers looping clients on the data route. Logins with no linked VCell account are limited as anonymous (D20-2) | anonymous access is what is opened; signed-in limits need signed-in telemetry first | decided 2026-12-03 (lead architect) |
| D20-15 | `/api/v0` | **Out of scope**: #75's crawler refusal; retirement in Phase 8 | no new v0 work (plan §3.7, §9) | decided as default |
| D20-16 | Dedicated data pods (stage B) | **`/api/v2/data/` routed by ingress path to a separate `rest-data` deployment** (`vcell.api.areas=data`); `rest` serves core only; D-20's per-address ingress limits on the data route (§3.6). Configuration in progress: a dev vcell-fluxcd PR and the update of #75 | heavy load on the data endpoints must not take down the main endpoints | decided 2026-12-03 (lead architect) |

### 8.1 Open questions

None. The numbers in D20-4, D20-6 and D20-10 are starting points, confirmed or revised by the dev trial (D20-12) and
recorded here before the release is cut.

---

## 9. Not verified

- **The real client address at nginx on the live cluster.** The evidence is strong: Loki ingress logs from
  2026-11-09 show public crawler addresses, and the HelmChartConfig sets neither `use-forwarded-headers` nor proxy
  protocol. But no request from a known address has been checked. Step 3 does this first.
- **That the cluster's controller overwrites a forged `X-Real-IP` and `X-Forwarded-For`.** Read from the upstream
  template at `controller-v1.12.6`; the cluster runs `v1.12.6-hardened1` (rke2's build). Step 3's negative control
  confirms it.
- **IPv6.** Whether the DMZ accepts IPv6 at all is not known. The /64 keying costs nothing if it does not.
- **The anonymous desktop's request pattern for results** (requests per opened result, fields per second while
  scrubbing). The desktop does not read results over v2 yet (field-values step 9 is not built), so the burst and
  rate are derived, not measured. Step 3's dev trial measures them with step 9 deployed (D20-12), before the release is cut; until then, scripted tests use the
  hosted viewer's pattern and a scripted one.
- **pyvcell's handling of `429`.** Not read. Its generated client may or may not honour `Retry-After`.
- **webapp-ng's anonymous burst on a page load.** Expected to be far below 120 tokens. Not measured.
- **How many datasets have fields above about 10⁷ values** (the D20-6 gap). Field-values step 1's dev counts
  have not been run yet (FM §9).
- **ingress-nginx's per-Ingress limit annotations under rke2** have not been tried. Prod's existing export limit uses
  the `http-snippet` zones instead. Step 3 tries them on dev first.

---

## 10. Documents to change

| Document | Change |
|---|---|
| [`api-style-guide.md`](api-style-guide.md) §8.3 | `RateLimit-Policy` / `RateLimit` headers are not sent for now (D20-8); limits are published in the API description |
| style guide §9.3 | `too-many-requests` (429) added to the catalogue list, with its `reason` extension member |
| style guide §7.1 | `client.ip` on anonymous request lines, and `url.path` (a raw path) on anonymous lines only, **recorded as a deviation** from "route template, never the raw path" (D20-11); limiter refusals are not on the per-request line |
| style guide §8.1 | one anonymous tier, with or without the client-version header (D20-4) |
| [`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) §4.2 | `anonymous-compute-workers` 1 of `compute-workers` 4 (§3.3); its cost weight `ceil(blocks read × values per block / 10⁶)` reconciled with D20-5 (1 token up front, +1 per 8 MB reserved, debited after admission) |
| [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) §3.5 | the settings table gains `vcell.api.data.anonymous-workers` and `vcell.api.data.anonymous-inflight-bytes`; the `vcell.api.data.anonymous` row points to D20-13 for prod |
| [`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md) AA-3, §6.2, §6.4 | the narrower experience ends when prod's switch turns on (RELEASING item 13; D20-13); §6.4's "keyed by client address (assumed; D-20 is open)" becomes D20-3 |
| [`RELEASING.md`](RELEASING.md) items 3, 9 and 13 | **done in #2419:** the cutover sets `VCELL_API_DATA_ANONYMOUS=true` in the same change as the rollout (D20-13); the dev trial gates cutting the release (D20-12); stage B (`rest-data` and its route) is part of the release's configuration (D20-16) |
| `RELEASING.md` "Order and rollback" | turning the switch off is a `rest.env` change: it rolls `rest` and `rest-data` and restarts `export` (short export outage) |
| plan [`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §3.0 D-20 | **done in #2419:** decided, pointing here |
| dataset metadata §3.5 (stage B) | stage B is decided for the master-line release (D20-16), not deferred |
