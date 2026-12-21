# API v2 Phase 3: time series and line scans, thin v2 (design)

Status: **decided 2026-12-09** (lead architect's rulings on TS-1 to TS-9, recorded in §0 below; §10 keeps the
questions as asked). Proposed 2026-12-07. Where §0 and the body disagree, §0 rules (TS-5's progress and TS-7's
statistics change the body's text).
**Amended 2026-12-12** (lead architect, §0.2): the six operations built here are **transitional** (style guide §0).
They are replaced by the time-series plan's P-1 to P-5 design, not extended; every "additive" below now means "in that
replacement".

It designs the plan's **Time series and derived data** group ([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md)
§4, Phase 3) for two RPC methods ([`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md) §3): **D16
`getTimeSeriesValues`**, in both its foreground and its "background" (`DataJobEvent`) form, and **D4 `getLineScan`**.
The rest of that group is not here: D18 `doDataOperation` (post-processing, derived data) and D10/D11 (FEniCSx,
decided by VD-2).

It is a **thin v2** port (lead architect, 2026-12-06): one endpoint per RPC method or family, the same semantics, the
same server code (`DataSetControllerImpl`) called in-process in the `rest-data` deployment, Java serialization
replaced by explicit DTOs (JSON, Arrow), v2 conventions (`AccessPolicy`, problem+json, D-20, caps with `413`, gzip),
the desktop switched behind `DataSetController` by the facade, **no redesign of the resource model and no new
features**. There is no RPC fallback (D-25).

**The tension this design resolves.** [`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md) (the "time-series
plan", TSP below) is an earlier, richer redesign of the same RPC: §3 (two endpoints, time statistics dropped, the
movie maker off time series, no background flag) decided 2026-11-27, and P-1 to P-5 (points by coordinates first,
regions by name, kymographs as lines, a statistics contract, functions) decided 2026-11-28. Its DTO sketches (§5) stay
PROPOSED. This design is a **strict subset** of P-1 to P-5 wherever it can be: it builds the variants of their unions
that the desktop's `TimeSeriesJobSpec` callers need (mesh-qualified indices, element ranges) and defers the others
(coordinates, server-generated lines, named regions), which belong to the P-1 to P-5 replacement (§0.2), not to these
operations. §8 lists, per decision, what is honoured,
what is deferred, and the two places where RPC's arithmetic and P-4's text disagree (TS-7).

It reuses, and does not restate, the decided designs: dataset metadata
([`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md), DM-n: resolution, `canReadResults`,
`no-results`, anonymous reads), field values and the mesh ([`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md),
FM-n: Arrow IPC, the JSON cap, `413`, byte reservations, the storage workers, the `query` POST with the desktop's
functions, the facade), non-spatial results ([`api-v2-nonspatial-results-design.md`](api-v2-nonspatial-results-design.md),
NS-n) and the 3D viewer's data ([`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md), VD-n), and the
D-20 limits ([`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md)).

Line numbers are from `master` at `d1a005bd80`. DSI = `vcell-core/.../cbit/vcell/simdata/DataSetControllerImpl.java`,
LDSCM = `vcell-apiclient/.../org/vcell/api/messaging/LocalDataSetControllerMessaging.java`, PDV =
`vcell-client/.../cbit/vcell/client/data/PDEDataViewer.java`, FVS = `vcell-client/.../org/vcell/client/viz/FieldViewerServer.java`,
TSJS = `vcell-core/.../org/vcell/util/document/TimeSeriesJobSpec.java`, `{job}` =
`/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}`, `{fd}` = `/api/v2/data/field-data/{fieldDataId}`.

---

## 0. Rulings (lead architect, 2026-12-09)

- **TS-1: (a).** Two endpoints, `POST {job}/time-series/query` (values) and `POST {job}/region-statistics/query`
  (statistics); the facade picks by `calcSpaceStats`. The same pair under field data `{fd}`.
- **TS-2: (a).** Time statistics (`calcTimeStats`) are not served; the facade refuses them locally with a clear error.
- **TS-3: (a).** RPC's request structure: one `{variable, points}` or `{variable, region}` entry per variable, all in one
  request. TSP §5's sketch is superseded.
- **TS-4: (b).** A dedicated `POST {job}/line-scan/query` (D4). The client converts the drawn curve to sample indices on
  the v2 mesh; the server runs the rest of `getLineScan`, extracted into one method shared by RPC and v2.
- **TS-5: (b).** Synchronous requests within per-request caps. The facade splits long jobs into time windows, reports
  progress locally as `DataJobEvent`s and cancels by not sending the next window. No server job resource, no data-job
  events. **Amends** TSP §3 ("a larger one is a job (D-12)": a larger one is `413`, and the desktop windows by time) and
  **P5-18** (run-control §2.3's `data-job` event type is not built in Phase 3; the `Event` union stays open for it).
- **TS-6: (a)**, the caps as proposed: body 1 MB, 64 series, 65,536 points; result 2²⁴ values; work 2²⁷ values read, a
  quarter for signed-out callers; RPC's 20 MB rule stays; D-20 charges one token per 8 MB read; the facade refuses a
  whole job above about RPC's 120 s of work; every cap is checked before reading and answers `413`. Build step 1
  measures real distributions; the caps change only if they show real jobs above them.
- **TS-7: (b), P-4 as written, not RPC's arithmetic.** For element-range regions v2 applies P-4's domain rule (only
  elements in the variable's own domain count) and its non-finite rule (a non-finite input makes the statistic
  non-finite, so `min`/`max` propagate NaN). v2 and RPC therefore **differ** for element-range regions where RPC counts
  out-of-domain indices or skips NaN in `min`/`max`. The equivalence tests assert equality where the two agree and the
  documented P-4 result where they do not; the cases are listed in §4.2 as built. The desktop's statistics change once
  it is switched (a release-notes item). **RPC's arithmetic is not changed.** This reverses §4.2's "kept from RPC on
  purpose" for regions and §3.3's "the values are exactly RPC's".
- **TS-8: (a).** The surface movie reads one frame at a time through the existing v2 field values (`getSimDataBlock`
  through the facade).
- **TS-9: server and desktop before 2027-01-05** (a variant of (b): the desktop switch aims at the master-line
  release candidate, behind its own data-v2 group flag). _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and
  its wire gate were removed; the desktop has no switch; v2 on every site._

### 0.1 Rulings on the build (lead architect, 2026-12-09, review round 10 of #2511)

- **(a) NOT ACCEPTED: finite-volume only.** *Done in the follow-up to #2511: §4.2a items 5-7.* Chombo **and** moving-boundary results are served before the 2026-12-29
  release candidate (the §7.2 fixtures include `chombo/104116603` and `mb/1737498523`). #2511 ships finite volume;
  its `400 unsupported-format` for Chombo and moving boundary is **temporary**, removed by a follow-up server PR
  (values, region statistics and line scans; Chombo per FM-8, from the stored block; equivalence with RPC on those
  fixtures). The desktop switch covers all three formats, and merges only after the server side, Chombo and moving
  boundary included, has been on dev in a release.
- **(b) ACCEPTED: several regions in one request** use each region's own weights, element count and region size
  (§4.2a item 3). An RPC defect corrected: v2 does not reproduce RPC's first-region weights or its
  `ArrayIndexOutOfBoundsException`.
- **(c) ACCEPTED: functions of time are evaluated at the selected time** (§4.2a item 4), matching field values. The one
  case where time-series values differ from RPC; when the desktop switch ships, CHANGELOG [Unreleased] gets "time plots
  of functions of time are now evaluated at the plotted time".
- **(d) KEPT: `count` and `missingCount`** in region statistics (§3.3, §8 updated).

### 0.2 Ruling of 2026-12-12 (lead architect): transitional

`queryTimeSeries`, `queryRegionStatistics`, `queryLineScan` and their three `queryFieldData…` versions are
**transitional** (style guide §0): marked `x-vcell-transitional`, on the Spectral allowlist. They keep RPC's request
structure (TS-3) for the RPC-free cutover. The variants this design deferred (coordinates, server-generated lines,
named regions, `GET` forms, `unit`, per-time region sizes) are **not** added to them. They belong to the replacement,
the time-series plan's P-1 to P-5 design ([`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md)), built after the
cutover; these six operations are then deprecated and removed (style guide §0, §6.1).

---

## 1. Today's behaviour

### 1.1 The two calls

Both are `DataServerImpl` methods (`DataServerImpl.java:144`, `:358`) served over JMS RPC by the `data` deployment
through the api pod, each a plain pass-through in LDSCM (229-240, 441-452, **not** in `SimulationDataV2Facade`) and
`VCDataManager` (227, 487), reached through `PDEDataManager` (107, 201), which appends the viewer's `OutputContext`.

| # | Request | Reply | Server code |
|---|---|---|---|
| D16 | `OutputContext`, id, `TimeSeriesJobSpec`: variable names; per variable an `int[]` of indices **or** a `BitSet` ROI; per variable optional crossing-membrane indices; `startTime`, `step`, `endTime`; `calcSpaceStats`, `calcTimeStats`; a `VCDataJobID` (owner, id, `isBackgroundTask`) | one of `TSJobResultsNoStats` (`values[var][1 + index][time]`, row 0 the times), `TSJobResultsSpaceStats` (per var and time: min, max, mean, weighted mean, sum, weighted sum; per var: total space), `TSJobResultsTimeStats` | DSI:3410 → `getTimeSeriesValues_private` (3151) |
| D4 | `OutputContext`, id, variable, `double time`, a `SpatialSelection` (a curve with its `CurveSelectionInfo` and variable type; its mesh is `transient`) | `PlotData` (distances along the curve, values) | DSI:2259 |

**D16 inside** (DSI:3151-3407):

- **Time window.** `startTime` must equal a saved time exactly ("Couldn't find startTime", 3205); every `step`-th saved
  time follows while `≤ endTime`; `step == 0` means the start time alone. Post-processing variables use the
  post-processing times (3155-3160).
- **ROI.** A `BitSet` becomes the ascending list of its set bits (`initIndices`, TSJS); after that only `int[]` exist.
- **Two paths.** The "special" path (`getSpecialTimeSeriesValues`, 2955) reads **one whole block per variable and
  time** (`getSimDataBlock`) and picks the indices; it is taken when an index list exceeds 20 % of the mesh's elements
  of that kind (2971) or 10,000 indices (2972), or a function has a gradient or field data, or (functions) arguments ×
  indices exceed 10,000. Otherwise the indexed path reads only the indices per time (`VCData.getSimDataTimeSeries`),
  functions through `MultiFunctionIndexes` (point-wise evaluation, 183-285).
- **Its own cap, on the indexed path only:** `MAX_MEM_USAGE` 20,000,000 bytes, computed as Σ indices (or 6 with space
  statistics) × times × 16 (3239-3254); over it is "Job too large … Choose fewer datapoints or times". The special path
  has **no cap**.
- **Statistics.** Weights are element volumes (volume and volume-region variables) or membrane-element areas
  (`calcSpatialStatsInfo`, 415-468); one undefined area makes **all** weighted results of the request `null`. Space
  statistics are computed per time by `VCData.calcSpaceStats` (`VCData.java:195-214`) or, with function variables, by
  `calculateStatisticsFromWhole` (472-596), with the same arithmetic: `min`/`max` by `<`/`>` (so **NaN is skipped by
  min and max**, while sum and means become NaN), `mean = sum / n`, `wmean = wsum / totalSpace`. Whether any variable of
  the request is a function decides which of the two runs, for the **whole request** (3241-3244).
- **Membrane crossings** (`adjustMembraneAdjacentVolumeValues`, 3520): a volume value at a sample whose voxel touches
  a membrane is replaced by the inside or outside membrane-side value (`X_INSIDE`/`X_OUTSIDE`, or the function's
  expression with its arguments so substituted). On the indexed path only for **variable 0** (3386-3398); on the
  special path for every variable.
- **Time statistics** throw on the special path ("not yet implemented", 3025) and are computed otherwise only when
  space statistics are also asked for with function variables (the result's `mean` there divides by indices + 1, 528).
- **Events.** With `isBackgroundTask` the server fires `DataJobEvent`s (START, PROGRESS rate-limited, COMPLETE,
  FAILURE; 2040-2059). They carry **no results** (the results argument is never used, 2045-2058).
- **Caching.** It turns the controller's block caching off for its duration and restores it (3415, 3432); the v2
  controller has it off anyway (FM-13).

**D4 inside** (DSI:2259-2394): sets the server's mesh on the selection, reads the block at `time` (`getSimDataBlock`,
functions evaluated over the whole field), samples it through the selection (`getIndexSamples`): a **volume**
selection (volume or volume-region variable) takes the sampled indices and adjusts membrane crossings with the block
at hand; a **membrane** selection takes the membrane indices; a **contour** selection reads contour elements. For a
Chombo mesh NaN becomes 0 (2324-2332). Distances are the selection's world-coordinate lengths. `null` when there are no
saved times or no data.

### 1.2 How the "background" variant reaches the client today

**It is not asynchronous.** The desktop's sender (`vcell-core/.../RpcDataServerProxy.java:108-122`) always waits
for the reply, which carries the results. "Background" only makes the server emit `DataJobEvent`s, which travel
`SimDataServer.dataJobMessage` (`vcell-server/.../SimDataServer.java:128`) → the client JMS topic →
`ClientTopicMessageCollector` (vcell-api) → the in-memory queue behind **`/api/v0/events`** → the desktop's 3-second
poll (`RemoteProxyVCellConnectionFactory.java:153`, `AsynchMessageManager.java:274, 333-352`) → `DataJobListener`s.
The one listener that uses them, `PDEDataViewer.TimeSeriesDataJobListener` (PDV:205-240), moves the progress dialog
on `DATA_PROGRESS`; it ignores `DATA_COMPLETE` and `DATA_FAILURE` (their result lines are commented out). It is
registered **before** the blocking call (PDV:278-284, fixing a lost-progress bug).

The fire-and-forget branch (`returnRequired=false`) exists only in vcell-api's internal proxy
(`vcell-api/.../rpc/RpcDataServerProxy.java:82-92`), which nothing calls for D16. **The inventory's "background variant
returns nothing and delivers a `DataJobEvent`" is wrong; TSP §1 already corrected it.** `GET /api/v2/users/me/events`
carries no data-job events: the run-control design left the `data-job` type "with Phase 3" (P5-18, run-control §2.3,
row `DataJob`), and v0 `/events` is today their only carrier (run-control §4.1 as built in 8b).

The RPC timeout is 120 s (`vcellClientTimeoutMS`, `AbstractRpcServerProxy.java:67`); the data service keeps working
after the client gives up.

### 1.3 Callers

Every RPC caller sets `isBackgroundTask = true`; none sets `calcTimeStats = true`.

| # | Caller (line of the `TimeSeriesJobSpec`) | Variables × points | Crossings | Statistics | Times | Result read |
|---|---|---|---|---|---|---|
| C1 | PDV `showTimePlot` (2671); `PdeTimePlotMultipleVariablesPanel` (191) | 1..n variables, **one index list per variable** (volume points for volume variables, membrane points for membrane ones), user-picked points | no | none | all, step 1 | `TSJobResultsNoStats` |
| C2 | FVS `/timeseries`: one cell (1437), point probes (1499), snapped points (1571) | 1 variable, 1..n indices | no | none | all, step 1 | values |
| C3 | `KymographPanel` (2027); FVS `/kymograph` through `kymographSeries` (322) | 1 variable, samples along a line or membrane curve (`FvLineSampler`) | yes (volume) | none | from a resample start, resample step | values |
| C4 | PDV ROI statistics (1206) | 1 variable, a `BitSet` (drawn ROI, regions, or a selection) | no | space | user range, step 1 | `TSJobResultsSpaceStats` |
| C5 | FVS `/stats` (2091) | n variables, **each its domain's every cell** (special path) | no | space | all, step 1 | weighted (else unweighted) means |
| C7 | PDV surface viewer `plotTimeSeriesData` (3064), from `DataValueSurfaceViewer.java:1112` | the **same variable repeated** once per selected surface, each with its membrane indices | no | space (`bTimeStats` is always `false`) | all or one | `TSJobResultsSpaceStats` |
| C8 | PDV `makeSurfaceMovie` (3122) | 1 variable, **every element** 0..n-1 (special path) | no | none | chosen range and skip | values, rendered per frame |
| L1 | PDV `showSpatialPlot` (2581), **the only D4 caller** | one call per drawn selection (volume curve or membrane curve) | volume curves | — | one | `PlotData` |

(C-numbers follow TSP §2. TSP's C6, FRAP and virtual microscopy, and C9, the ASCII exporter, call `DataSetControllerImpl`
**in-process**, not over RPC; so do the post-processing viewer, which routes time series through D18 instead
(`PDEDataViewerPostProcess.java:73-80`), local runs (`LocalDataSetControllerProvider`) and vmicro's display
operations. The inventory's D4 caller `ImageContainerPanelTool` is a local image line scan (`ImageContainer.getLineScan`),
not D4.)

**Signed out**, the desktop's RPC sender refuses both calls locally (and neither is in the 8.1 guest allowlist,
inventory §2.3), so no time plot, kymograph, statistics or spatial plot works without sign-in today.

### 1.4 Sizes

Fixture data is small; real distributions come from build step 1 (§9), recorded here before step 3, as FM and NS did.
"Values" are float64 numbers in the result.

| Caller | Request (estimate) | Result values | Server work (values read) | Source |
|---|---|---|---|---|
| C1 | ≤ 20 points × ≤ 10 variables | ≤ 200 × 3,001 = 6·10⁵; typically 10²-10⁴ | the same, indexed path | largest `times` on dev: 3,001 (FM §7.4, sim 22402940) |
| C2 | 1-200 indices | ≤ 6·10⁵ | the same | FVS |
| C3 | ≤ ~1,000 samples + crossings (a 254×254×156 diagonal is ~400 voxels) | ≤ 1.25·10⁶ (RPC's own 20 MB rule); FVS's test run 101×101×36, 101 times: ~1.5·10⁴, about 1 s read locally (FVS:303-306) | twice the result with crossings | FVS; dev mesh 260475134 |
| C4 | a ROI up to the whole mesh, 10⁷ elements: as a `BitSet` 1.25 MB; as ranges (§3.2) one per run of a row, ~10³-10⁵ | 6 × times ≤ 1.8·10⁴ | special path above 20 %: elements × times, up to 10⁷ × 3,001 | FM's largest dev mesh ~10⁷ voxels |
| C5 | n domains' cell lists (n ≤ 59 variables) | 6 × n × times ≤ 1.06·10⁶ | elements × n × times | largest `variables` on dev: 59 (sim 148580126) |
| C7 | k membrane index lists (10³-10⁵ each) | 6 × k × times | special path likely | |
| C8 | all n elements | n × frames, up to 10⁵ × 3,001 = 3·10⁸ (the desktop warns above 50 MB) | n × frames | |
| L1 | ≤ ~1,000 samples | ≤ 1,000 | one block (whole field) | |
| RPC samples | `VCellApiRpcBody-getTimeSeriesValues` 6,680 B; `TSJobResultsNoStats-points` 602 B; `TSJobResultsSpaceStats-roi` 999 B | | | `rpc-wire/samples` |

**Measured (build step 1, prod Loki, 28 days to 2026-12-08; dev had 6 calls).** 185 `getTimeSeriesValues` jobs; the
largest held 1,324,400 bytes (82,775 values); 0 refusals by RPC's 20 MB rule ("Job too large"). Data service time:
median 153 ms, p99 5.4 s, max 9.9 s. `getLineScan`: every call ≤ 14 ms. The caps of §5.2 stand unchanged: the largest
real job is under 1 % of the result cap and the slowest well under RPC's 120 s.

So **results are small to moderate** (all but C8 under 1.3·10⁶ values, most under 10⁵), while **server work can be
enormous** (the special path reads one whole field per variable and time, with no cap and RPC's 120 s timeout as the
only limit, after which the data service keeps reading). The caps of §5 are sized on work, not on result size.

---

## 2. Endpoints

All in the data area (`rest-data`), tag **Simulation data**, DTOs in `org.vcell.api.dto.data`, mappers in
`org.vcell.api.mapping.data`, feature group `data.time-series` (for pyvcell; the desktop checks none, D-25).

| RPC | Method and path | operationId | Request | Response |
|---|---|---|---|---|
| D16, no statistics | `POST {job}/time-series/query` | `queryTimeSeries` | JSON `TimeSeriesQuery` | Arrow `TimeSeries`; JSON under the cap |
| D16, space statistics | `POST {job}/region-statistics/query` | `queryRegionStatistics` | JSON `RegionStatisticsQuery` | Arrow `RegionStatistics`; JSON under the cap |
| D4 | `POST {job}/line-scan/query` | `queryLineScan` | JSON `LineScanQuery` | JSON `LineScan` |
| the same on field data | `POST {fd}/time-series/query`, `…/region-statistics/query`, `…/line-scan/query` | `queryFieldData…` | | |

- **Two endpoints for D16** (TS-1): the decomposition TSP §3 decided and style §1.3 requires (the style guide names
  `getTimeSeriesValues` as its example of a response that changes shape with the request). The facade picks by
  `calcSpaceStats`.
- **Time statistics are not served** (TS-2): no caller asks for them; TSP §3 dropped them.
- **Only the `POST` query forms** (style §1.2 condition 1: index lists and element ranges run to thousands; the body
  also carries the desktop's functions, P-5.2). The `GET` forms TSP §3 sketched for cacheable reads by coordinate are
  deferred with the coordinate variant (§8), to the replacement (§0.2). Each operation's description says it is safe.
- **No background flag, no job resource, no events** (TS-5): every request answers synchronously within the per-request
  caps; the facade splits a long desktop job into time windows and reports progress itself (§6.2).
- **Field data** gets the same three under `{fd}` (owner and admin only, DM-17): the field data viewer is a
  `PDEDataViewer`, so it makes the same calls. Same code, no extra decision.
- **Not here:** merged (comparison) datasets and `…OldStyle` identifiers stay on RPC (DM-16, VD §10); post-processing
  variables follow VD-5 (refused cleanly with `unsupported-variable` unless VD-5's step 1 finds any; if served, the
  window indexes the post-processing times DSI uses, 3155-3160); contour variables and contour selections are refused
  cleanly (no live solver writes them, FM §3). _2026-12-16 (lead architect): the desktop refuses contour selections
  and crossings on region variables locally too, with no RPC call (§6.3a)._

---

## 3. DTOs and media types

### 3.1 Common parts

```java
// time window over info.times (FM-4: time is an index, never a double)
record TimeWindow(Integer fromTimeIndex,   // required
                  Integer toTimeIndex,     // required, ≥ fromTimeIndex; inclusive bound (RPC's endTime)
                  Integer every)           // ≥ 1, default 1; the times from, from+every, … ≤ to (RPC's step)

// P-1 PointSpec, the "indices" variant only (thin v2). Discriminator "kind"; "coordinate" and "line": in the replacement (§0.2).
sealed interface PointSpec permits IndexPoints { String kind(); }
record IndexPoints(String kind,            // "indices"
                   List<Integer> indices,  // positions in the variable's field-values array (#7): volume or membrane
                                           // elements, or volume / membrane regions for region variables; order kept
                   List<Integer> crossingMembraneIndices) // null, or one per index: the membrane element crossed, -1 none
        implements PointSpec {}

// P-2 RegionSpec, the "elements" variant only. "subdomain" and "meshRegion": in the replacement (§0.2).
sealed interface RegionSpec permits ElementRanges { String kind(); }
record ElementRanges(String kind,          // "elements"
                     List<List<Integer>> ranges)  // [[start, end], …] inclusive, IN THE CALLER'S ORDER (a run-length
        implements RegionSpec {}                  // encoding of its index sequence: sums are order-dependent, §4.2)

// FM #8's FunctionDefinition as built in #2422 (name, expression, domain, kind): the desktop's OutputContext functions
```

- **`meshId`** is on every query (P-2: every numbered reference names its mesh). A finite volume dataset has one mesh,
  `0`; a `meshId` that `info.meshes` does not list is `404 not-found`, one whose time range does not cover the window
  `409 mesh-changed` (P-2; unreachable on a fixed mesh). _Decided 2026-12-10 (lead architect, contract defaults CD-44):
  not built and not needed._ Checked that day: a moving-boundary job also has one mesh for every saved time. Its `.h5`
  holds one `/mesh` group (dimension, origin, extent, size), read by `CartesianMeshMovingBoundary.readMeshFile`, and
  `DatasetInfoMapper.withMesh` gives every spatial dataset one `meshId` `0` covering all its times; the front moves
  across a fixed grid. A format with a mesh per time would add the `409` with its own meshes.
- **The element kind is the variable's**, as in RPC: there is no `element` field to disagree with it. An index is
  checked against the size of the variable's array (`400 out-of-range`); RPC failed later with an index exception.
- **Crossings** are an attribute of the point (P-1); allowed only for a volume or volume-region variable, and only in a
  query with **one** series (RPC applies them to variable 0 alone on its indexed path, 3386, and to every variable on
  the special path; no caller sends crossings with more than one variable, so v2 refuses the ambiguous case with `400
  invalid-value` instead of copying it).

### 3.2 Time series (D16 without statistics)

```java
record TimeSeriesQuery(String meshId, TimeWindow window,
                       List<TimeSeriesRequest> series,        // 1..64, answered in order
                       List<FunctionDefinition> functions)    // the OutputContext functions the series use (FM §6.1 queryOf)
record TimeSeriesRequest(String variable, PointSpec points)

record TimeSeries(String meshId, List<Integer> timeIndexes, @Float64 List<Double> times,
                  List<TimeSeriesValues> series)
record TimeSeriesValues(String variable, VariableKind kind,
                        @Float64 List<List<Double>> values)   // [point][time], RPC's values[var][1 + index][time]
```

- **One series per RPC variable, each with its own points** (TS-3): RPC's request has a list per variable, and the
  callers use it (C1 sends volume points for volume variables and membrane points for membrane ones). TSP §5's sketch
  (one point list shared by all variables) cannot express C1 or C5 and, split per variable, would change which DSI path
  runs (§1.1, "for the whole request").
- **Arrow** (`application/vnd.apache.arrow.stream`): one non-nullable `float64` column `value`, in `[series][point][time]`
  order (RPC's own nesting), batches of at most 1 M values; schema metadata `vcell.meshId`, `vcell.timeIndexes` and
  `vcell.times` (JSON arrays; Java's `Double.toString` round-trips exactly), `vcell.series` (JSON array of
  `{variable, kind, pointCount}`), `vcell.rowCount`, `vcell.batchRows` (every reader checks the row count, FM §2.3).
  No values are missing (RPC returns what storage holds, NaN included), so no validity bitmap.
- **JSON** above 100,000 values (FM-2) is `413 too-large` naming the Arrow type.

### 3.3 Region statistics (D16 with space statistics)

```java
record RegionStatisticsQuery(String meshId, TimeWindow window,
                             List<RegionStatisticsRequest> regions,   // 1..64, answered in order
                             List<FunctionDefinition> functions)
record RegionStatisticsRequest(String variable, RegionSpec region)

record RegionStatistics(String meshId, List<Integer> timeIndexes, @Float64 List<Double> times,
                        List<RegionStatisticsValues> regions)
record RegionStatisticsValues(String variable, VariableKind kind,
        @Float64OrNull Double regionSize,                        // RPC totalSpace[var]; null when weights are invalid
        @Float64 List<Double> min, @Float64 List<Double> max,    // per time
        @Float64 List<Double> mean,                              // unweighted
        @Float64OrNull List<Double> weightedMean,                // null when weights are invalid (request-wide, as RPC)
        @Float64 List<Double> sum,
        @Float64OrNull List<Double> integral)                    // RPC's weighted sum (P-4's name); null as weightedMean
```

- Names are P-4's (`weightedMean`, `integral`, `regionSize`); the values are exactly RPC's (§4.2, TS-7). P-4's `count` and
  `missingCount` are here as built (§4.2a, kept by §0.1 (d)); `unit` is not (in the replacement, §0.2). `regionSize` is per region, not per
  time as P-4 has it: RPC computes one per variable on the fixed mesh (a per-time `regionSizes` belongs to the replacement, §0.2).
- **Arrow**: one row per (region, time): `region` int32 (index into the request), `min`, `max`, `mean`, `sum`
  (float64), `weightedMean`, `integral` (nullable float64); metadata as §3.2 plus `vcell.regions` (`{variable, kind,
  regionSize}`). **JSON** under the same 100,000-value cap (6 × regions × times; C5's worst, 1.06·10⁶, is Arrow).

### 3.4 Line scan (D4)

```java
record LineScanQuery(String meshId, Integer timeIndex, String variable,
                     SelectionKind selection,                    // VOLUME | MEMBRANE (CONTOUR refused, §2)
                     IndexPoints samples,                        // the selection's sampled indices and crossings
                     List<FunctionDefinition> functions)
record LineScan(String variable, VariableKind kind, int timeIndex, @Float64 double time,
                @Float64 List<Double> values)                    // one per sample
```

- **The client resolves the selection into samples** (TS-4): `SpatialSelection.getIndexSamples` is client code already;
  the server today only re-runs it on its own copy of the mesh (DSI:2273-2274). The desktop runs it on its mesh, which
  since #2428 is the v2 mesh rebuilt to `describe`-equality (FM §2.2), and builds `PlotData` from its own
  world-coordinate lengths and the server's values. The server keeps everything after the sampling: the block read with
  functions evaluated over the whole field, the per-kind value pick, the crossing adjustment **with the block**, and
  Chombo's NaN → 0, extracted from `getLineScan` into one method both call (step 2), so RPC and v2 run the same code.
- **JSON only**: at most 65,536 samples, as points (TS-6, `413 request-too-large`), checked before reading. _2026-12-10
  (lead architect, CD-42):_ the separate `400 too-many` above `json-max-values` (100,000) was dropped from the spec: the
  65,536 cap answers first at the default. The check stays, as `413 too-large` (CD-106), for a site that lowers
  `json-max-values` below 65,536.

---

## 4. Semantics, functions, equivalence

### 4.1 From each RPC request to v2 and back

The server mapper (`TimeSeriesMapper`, vcell-api-mapping) rebuilds a `TimeSeriesJobSpec` and calls
`DataSetControllerImpl.getTimeSeriesValues` unchanged, with `VCDataJobID.createVCDataJobID(owner, false)` (no events):

| RPC field | v2 | Back on the desktop (facade mapper) |
|---|---|---|
| `variableNames[i]`, `indices[i]` | `series[i].variable`, `points.indices` | `TSJobResults.indices` = the spec's indices after `initIndices`, computed on a **copy** (RPC never mutated the caller's spec) |
| `roi[i]` (`BitSet`) | `regions[i].region.ranges`: its set bits, ascending, as runs | ditto |
| `crossingMembraneIndices[i]` | `points.crossingMembraneIndices` | — |
| `startTime`, `endTime`, `step` | `fromTimeIndex`, `toTimeIndex`, `every`: the facade maps `startTime` by `Double.equals` against the cached `info.times` (revalidated once on a miss, then RPC's "Couldn't find startTime …" message); `toTimeIndex` is the last saved time `≤ endTime`; `step` 0 is `to = from` | the server rebuilds `startTime = times[from]`, `endTime = times[to]`, `step = every`, so DSI's `TimeInfo` and `wantsTheseTimes` are RPC's (equal when every selected time is aligned to `from`, which the mapping guarantees) |
| `calcSpaceStats` | which endpoint | which `TSJobResults` subclass is built |
| `calcTimeStats` | not served (TS-2) | the facade throws `DataAccessException("time statistics are not served")` before any request |
| `vcDataJobID` | none | progress is the facade's (§6.2) |
| `OutputContext` | `functions` (FM §6.1's `queryOf`: the functions the request's variables use, transitively, with domain and kind; the same clash rules as D15) | |
| result `times`, `values` | `times`, `values` | `TSJobResultsNoStats(names, indices, times, values[v][0] = times, values[v][1 + p] = values[p])`; `TSJobResultsSpaceStats(…, weightedMean or null, …, totalSpace or null)`; an answer whose `times` differ from the cached ones revalidates `info` and reads once more, then fails (FM §6.1 "Time") |

**No saved times**: RPC answers `null` (DSI:3173); the facade answers `null` from an empty `info.times` without a
request. D4: `null` likewise (no times; no data, which is `404 no-results`, mapped to RPC's `null`).

### 4.2 Bit-equal statistics and regions

Equality holds **by construction** where the same DSI code runs on the same inputs, and the tests of §7.2 prove it:

- the index **order** is the caller's (ranges are a run-length encoding of the given sequence, not a set), because
  sums, means and weighted sums are order-dependent in floating point;
- **all series or regions of one RPC call stay one request** (TS-3): the function-variable switch between
  `calcSpaceStats` and `calculateStatisticsFromWhole`, the indexed/special path choice and the request-wide `null`
  weights all span the request;
- the time window maps to the identical `TimeInfo` (§4.1);
- the desktop's `OutputContext` functions reach DSI as the same `AnnotatedFunction`s (FM #8's mapping, already proven
  equal to RPC D15);
- the server's controller is configured as the data service's for this path: `bAllowOptimizedTimeDataRetrieval` true
  (DSI:78), block caching off (it is turned off by the call anyway);
- the facade's time-window slicing (§6.2) is exact: every statistic and value of a time depends only on that time
  (the spatial weights are time-independent), and slices are aligned on `every`.

**Kept from RPC on purpose, documented in the spec:** `min`/`max` skip NaN while sums and means propagate it; an index
outside the variable's compartment contributes its stored value (no FM-5 masking); weighted results are `null` for the
whole request when one membrane area is undefined; an empty region gives `min = +∞`, `max = −∞`, `mean = NaN`. TS-7
asks whether P-4's text is amended to match.

**Not equal, deliberately:** errors. RPC's exceptions become problem+json (§5.3); a request RPC would answer is never
refused by v2 except by the caps of §5 (which bound only work RPC could not finish in its 120 s) and the two cleaned-up
ambiguities (crossings with several series; out-of-range indices).

### 4.2a As built: where v2 differs from RPC (TS-7)

TS-7 ruled P-4 as written, so the "kept from RPC" paragraph above is superseded for **region statistics**; values and
line scans are RPC's bit for bit. `TimeSeriesEquivalenceTest` (vcell-api-mapping) and `TimeSeriesResourceTest`
(vcell-rest) assert equality where the two agree and the documented result where they differ:

1. **Domain rule.** Only a region's elements inside its variable's domain count (`FieldValuesMapper.outsideDomain`);
   `count` and `missingCount` say how many did and did not (kept, §0.1 (d)). RPC averages in the stored values outside the domain. A
   region with no element in the domain is `400 wrong-domain` (RPC: statistics of out-of-domain values).
2. **NaN.** A NaN value makes `min` and `max` NaN, as it already made the sums and means (RPC skips NaN in min/max).
3. **Several regions in one request** (accepted, §0.1 (b)). Each region uses its own variable's weights, element count and region size.
   RPC uses the first variable's for every region (RPC-W1/W2), and throws `ArrayIndexOutOfBoundsException` when the
   regions differ in length; v2 answers each region as if it were alone.
4. **Functions read point by point, from a time other than the first or with a step** (accepted, §0.1 (c); a
   release-note item when the desktop switch ships). RPC evaluates the i-th selected
   time of a function with the i-th *saved* time's `t` (`MultiFunctionIndexes.evaluateTimeFunction`), so a function of
   `t` read from the second saved time is wrong (fv_956955326's laser: 10.29 at t = 0.1 where the field is 0). v2
   (`TimeSeriesRule.V2`) evaluates it at the selected time itself: equal to the field values (D15) at that time, and a
   job split into windows (TS-5) equals the same job whole. From the first saved time with a step of 1 the two agree.
   This applies to time series too, the only case where v2 values differ from RPC's.

Equal to RPC: min/max/mean/sum/weighted mean/integral of a region inside the domain, one region per request; all values
of stored variables; line scans, with and without membrane crossings.

**Chombo and moving boundary** (design §0.1 (a), approved 2026-12-09):

5. **Chombo, values (FM-8).** The solver's sentinel (1.23456789e300, an element with no value) is NaN, as v2 field
   values and RPC's own D15 (`getSimDataBlock`) make it. RPC's D16 indexed read (`SimulationData.getSimDataTimeSeries0`)
   returns the raw sentinel, so **RPC is inconsistent with its own D15**; v2 is consistent with both D15 and FM-8.
   Equal to RPC everywhere else (`chomboValuesAreTheFieldsWithTheSentinelNaN`). **Functions** of Chombo results are
   read a whole block at a time (`getSimDataBlock`, D15), whose arguments' sentinel is NaN: RPC's indexed read
   evaluates them from the raw sentinel and returns a plausible wrong number there (`2*(S-S) = 0`, `S-Inf =
   -Infinity`); v2 returns D15's NaN (`chomboFunctionsAreTheirFieldValues`, found by the follow-up's review).
6. **Chombo, region statistics (FM-8).** Sentinel elements are missing: left out and counted in `missingCount`, like
   elements outside the domain (`TimeSeriesMapper.missingElements`); for a function, the elements where its field
   values (D15) are NaN. The server reads each stored variable's sentinel
   elements once, from the stored block (never the cached block, which holds NaN there), at the window's first time;
   the embedded boundary does not move and VCell's Chombo mesh is one for all times (no regridding of the element
   set), and the test checks the sentinel set is the same at every saved time. Each variable's mask is read once per
   request and counted once in the work cap; one array is held at a time. RPC sums
   the sentinel in as a number (indexed path) or skips it as NaN in min/max (whole-block path). v2's statistics equal
   RPC's of the region's held elements (`chomboStatisticsLeaveOutTheSentinel`).
7. **Moving boundary: RPC's D16 fails for small regions.** Below a fifth of the mesh (and 10,000 indices) RPC reads
   indexed, and `SimulationData.getSimDataTimeSeries0` (SimulationData.java:1229) has `SimDataReader`
   (SimDataReader.java:264) open the results by a bare file name: `Error reading SimData: SimID_…_0_.h5 (No such file
   or directory)`. RPC is **not** fixed (its arithmetic is unchanged). v2 (`TimeSeriesRule.V2`) reads moving-boundary
   results a whole block at a time (`isSpecialTimeSeriesPath(…, V2)`), as their field values are: equal to the field
   values at every point and time, and to RPC's answer wherever RPC answers (large regions, line scans; D4 reads a
   whole block and works). Production (Loki, namespace prod, container data, 30 days to 2026-12-09): no occurrence
   of the failure's signature.
   _Point variables (FM-20, 2026-12-11):_ a stored `point` variable (a moving boundary point object's position) is
   served by `time-series/query` with `indices: [0]`, its array being one value (`arraySize`); any other index is
   `out-of-range`. Read the same whole-block way, its values equal RPC's D15 blocks at every time, while RPC's own D16
   fails for it as above. Region statistics and line scans of a point variable stay `unsupported-variable`.

Line scans on Chombo are RPC's bit for bit. The desktop's sampler (`SpatialSelectionVolume.resampleMeshBoundaries`,
:445, "Couldn't adjust for corners") throws on a corner-to-corner diagonal of a 3D Chombo mesh; it runs on the client
for RPC and v2 alike, so this is not a v2 difference.

### 4.3 Functions (P-5)

Exactly FM's rule, "v2 evaluates functions where RPC evaluates them", which for D16 and D4 is the server:

- **Stored functions** (the simulation's output functions) are requested by name like variables (P-5.1).
- **The desktop's `OutputContext` functions** travel in the body as `FunctionDefinition`s (P-5.2), validated before
  the dataset is read with FM §2.6's codes and limits (50 functions, 64 KB of functions, 10,000 operations and 250
  levels per expression, `expression-rejected`); field data written in the request (`vcField`) is refused, a stored
  function that reads field data is allowed (FM Decision A, 2026-12-03).
- **Work.** `function-max-work` (FM §4.3) is counted per request as operations × points × times on the indexed path
  (`MultiFunctionIndexes`), and as operations × elements × times on the special path; it is part of §5's work cap.
- FVS sends an empty `OutputContext` (C2, C3, C5), so its requests carry no functions.

---

## 5. Access, limits, errors

### 5.1 Access

The dataset-metadata matrix (DM §2.5) and resolution (DM §2.7) for every endpoint: `AccessPolicy.canReadResults`,
same-owner parent (DM-3), admin (DM-14), unlinked login as anonymous (DM-15), `404 no-results` before any storage read
(DM-7); field data owner and admin (DM-17). **Public results become readable signed out** under
`vcell.api.data.anonymous` (DM-22): this widens access (8.1 guests had neither call), as VD §6 did for the VTU and
bundle reads. All validation of the body (structure, counts, function syntax) runs before resolution; checks against
the dataset (names, sizes, mesh, window) before any block is read.

### 5.2 Caps and memory (D-10; TS-6)

| Setting | Default (step 1 confirms) | Applies to | Effect |
|---|---|---|---|
| `vcell.api.data.timeseries-body-max-bytes` (new) | 1 MB, by `Content-Length` before reading (`411` without it, as #8) | all three | as built: `413 request-too-large` (TS-6: every cap answers 413). 1 MB holds ~10⁵ indices or ranges, enough for every caller of §1.3 once ROIs travel as ranges |
| series / regions per request | 64 | D16 | as built: `413 request-too-large` (TS-6) |
| points per series | 65,536 (FB's index limit) | time series | as built: `413 request-too-large` (TS-6) |
| `vcell.api.data.field-max-values` (FM, reused) | 2²⁴ | result values (points × times, summed) | `413 too-large`, pointing to the ASCII export; checked from the request before reading |
| `vcell.api.data.timeseries-max-work` (new) | 2²⁷ values read (1 GB of float64; ~10 s on dev storage at FM §7.4's rates, to be measured) | work: Σ over series of times × (points on the indexed path, elements of the kind on the special path) × (1 + function arguments). _As built from 2026-12-17 (§7.3):_ the indexed path is measured in the 8 KB pages it reads (1,024 values: the file's headers, a page per ~60 stored variables, and a page per point not in the previous page; a function's arguments at most two pages per point; crossings two passes more), never more than the whole-field measure; the special path, and field data (whose zips are compressed, so a point read inflates the file before it), are whole fields | `413 too-large` with "ask for fewer times or a smaller region": **checked before reading**, using DSI's own path predicate (made callable, step 2) |
| `vcell.api.data.time-series.max-times` (new, 2026-12-18) | 512 saved times. _Decided 2026-12-18 (lead architect): 512 saved-time files per request_ | time series and region statistics, simulation results and field data (a line scan reads one time; post-processing reads one HDF5 file, so it has no per-time files and no such cap) | counted after the window's `every` (every 10th of 3,001 times is 301 and passes), for every caller; above it `413 too-large` with the extension member `maxTimes` (the cap), **checked before reading**. Each saved time is a file the indexed path opens; a file not read before took 25-35 ms on dev (§7.3), so 512 stay inside the 30 s storage timeout cold. Over this and another cap, this one answers, so a client learns how to split |
| RPC's `MAX_MEM_USAGE` (20 MB rule) | unchanged, same code | indexed path | `413 too-large` with RPC's text |
| `vcell.api.data.json-max-values` (FM-2) | 100,000 | JSON forms | `413` naming Arrow; line scan `400 too-many` |
| `vcell.api.data.inflight-bytes` (FM §4.3) | as `rest-data` | reservation | 16 × result values (RPC's own estimate: result array and the per-time buffer) × (1 + function arguments), plus one block (8 × elements × (1 + arguments)) on the special path and for D4, plus one Arrow batch; `503` when none free |

- **Workers and timeout.** The reads run on the data storage workers (DM-9: 16 workers, 30 s, secondary permits) with
  the request's share. The work cap keeps one request well inside the 30 s timeout, so no setting changes; a read the
  request gave up on is not interrupted, which is exactly why the cap is checked before reading.
- **Anonymous callers** take the D-20 shares (4 workers, 96 MB) and a quarter of `timeseries-max-work`; above it `413`
  with "sign in to read results this large" (D20-6's pattern).
- **D-20 weights:** 1 token per request (D20-5), and 1 more per 8 MB **read** (not only reserved): a time series'
  cost is its reads, which its reservation does not reflect. TS-6 asks for this measure.
- **No server cache and no `ETag`**: `POST` responses are not HTTP-cacheable (FM §5.2 for #8); each carries
  `Cache-Control: private, no-cache` and `Vary`. FVS keeps its own per-dataset kymograph cache (FVS:300-333).

### 5.3 Errors (problem+json, style §9)

- `validation-failed` 400: `required`, `invalid-value` (an unknown `kind`, a range with `start > end`, crossings with
  several series or a wrong length, `every < 1`), `out-of-range` (time index outside `info.times`, `to < from`, an
  index outside the variable's array), `unknown-name` (variable), `wrong-domain` (crossings on a membrane variable; a
  `VOLUME` selection with a membrane variable or the reverse), `not-spatial`, `unsupported-variable` (post-processing
  per VD-5, contour), `too-many`, `expression-rejected`, `duplicate` (FM §2.6 for functions).
- `not-found` 404 (no such simulation or not readable, job index, `meshId`); `no-results` 404 (DM-7); `mesh-changed`
  409 (P-2); `too-large` 413 (§5.2; for the saved-time cap with the extension member `maxTimes`, the most saved
  times one request may read, so a client can size its windows; the problem's only time-series member, a documented
  addition to these transitional operations approved by the lead architect 2026-12-18); `not-authenticated` 401 where anonymous reads are off; `too-many-requests` 429;
  `service-unavailable` 503 + `Retry-After`; `406`; `411` / `415` as #8.
- `internal-error` 500: a stored block or function that fails to read or evaluate (FM-19's rule: a stored function's
  failure is the server's), logged with the dataset; never a partial body.

---

## 6. The desktop switch

### 6.1 Facade

LDSCM's `getTimeSeriesValues` and `getLineScan` go to `SimulationDataV2Facade` for a `VCSimulationDataIdentifier` and
an `ExternalDataIdentifier` (exact classes), like the eight methods already there (#2428): no RPC fallback, no
capability check (D-25), the same failure mapping (`404 not-found` an `ObjectNotFoundException`, every other failure
a `DataAccessException` with the problem's text, `401` not retried), the cached `DatasetInfo` and mesh, Arrow through
`ArrowStream.read`. Merged and OldStyle identifiers stay on RPC (DM-16). `VCDataManager`, `PDEDataManager`, PDV,
`KymographPanel`, `PdeTimePlotMultipleVariablesPanel` and FVS are unchanged except C8 (TS-8).

- **D16**: `calcTimeStats` → refused locally (TS-2); `calcSpaceStats` → `region-statistics/query`, else
  `time-series/query`; Arrow both; mapped back per §4.1.
- **D4**: the facade sets the dataset's mesh on the selection (as the server did), takes `getIndexSamples(0, 1)` for a
  volume selection or `getIndexSamples()` for a membrane one, sends the indices and crossings, and returns
  `new PlotData(worldCoordinateLengths, values)`; a contour selection fails with RPC's message for an unsupported
  selection, before any request. _As built (#2528) it went to RPC; since 2026-12-16 it is refused before any request
  with the facade's own message (§6.3a)._
- `vcell.desktop.dataV2=false` sends both to RPC, for the measurement only (as today for the others).

### 6.2 Long jobs and progress (TS-5)

The facade **splits a job into time windows** (aligned on `every`) so that each request stays under
`timeseries-max-work` and the per-request caps, sends them one after another, and concatenates the answers (exact,
§4.2). After each window it delivers a `DataJobEvent(DATA_PROGRESS, percent of windows done)` for the job's
`VCDataJobID` **locally**, through the session's `AsynchMessageManager`, so `TimeSeriesDataJobListener` moves the
dialog as it does today, with no server events. Cancelling the dialog stops the loop between windows (today the data
service keeps working after the RPC gives up).

- Window size from the facade's estimate of work (it has the mesh, the indices and the function arguments from `info`),
  targeting about one second of server time per window: one window for nearly every C1-C3 request, several for large
  C4/C5/C7 statistics.
- **A whole job above about what RPC could finish in its 120 s** (initially 2³⁰ values read, from step 1's measured
  read rate) is refused before the first request with RPC's own text ("Job too large … Choose fewer datapoints or
  times"), so the desktop never loops for an hour where RPC would have timed out.
- Jobs RPC refused under its 20 MB rule (indexed path) may now succeed, since each window is checked alone; within the
  caps that is a gain, not a risk.

### 6.3 The surface movie (C8, TS-8)

`makeSurfaceMovie` (PDV:3086-3200) reads each frame with `getSimDataBlock` (D15, on v2 since #2428) instead of one
whole-mesh time series. This is TSP §3's decision ("whole-field reads over time are not a time series"), and it is
equal by construction: with every element requested, DSI always takes the special path (all indices > 20 %), which
is a `getSimDataBlock` per time followed by `data[i]` for i = 0..n-1. Memory drops from n × frames held at once to one
frame.

### 6.3a As built (desktop PR, 2026-12-09)

- **Switch:** `vcell.desktop.dataV2.timeSeries` (JVM property, read on each call, **default `false`**). The
  installers set it per site (`VCELL_TIMESERIES_V2_ENABLED` in `docker/swarm/serverconfig-uch.sh` → compiler
  variable `timeSeriesV2Enabled` → `-Dvcell.desktop.dataV2.timeSeries` in the four launcher vmoptions): **on for
  dev (`ALPHA`) and stage (`TEST`)** (stage from 2026-12-10), off for prod, and off in every fallback (a config file without the key, the
  clientgen Dockerfile, `build_installers.sh`). Off sends D16 and D4 to RPC exactly as before; `vcell.desktop.dataV2=false`
  still sends everything to RPC.
  _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has
  no switch; v2 on every site._
- **Formats:** finite volume, Chombo and moving boundary over v2 (§0.1 (a)); other formats (VTU families) stay on RPC.
- ~~**Stays on RPC (fallback; each case awaits the lead architect's choice between a v2 path and a local refusal,
  migration plan §5.1.1 G5):** results of other formats (COMSOL; non-spatial and unknown never reach D16 or D4 from
  the desktop); contour selections (no desktop code builds a `SpatialSelectionContour`); a line scan or a time series
  (a kymograph) with membrane crossings on a volume-region variable (v2 refuses those crossings).~~
  _Decided 2026-12-16 (lead architect): refused locally, no RPC call._ With the switch on, each is a
  `DataAccessException` saying what is not available for this kind of data and why: other formats (COMSOL,
  non-spatial, unknown; `refusedSeriesFormat`); a contour selection (`CONTOUR_SELECTION_REFUSED`); and a line scan of a
  `nonspatial` or `undetermined` variable (`refusedKind`, as D15 and D16 refuse it). The kymograph shows the message
  in its panel, a line scan in the task's error dialog. With the switch off they are RPC's, as before.
- **Crossings on a volume-region variable: served from v2 in the facade** (_decided 2026-12-16, lead architect,
  option A_; #2611). A kymograph (D16) or line scan (D4) of a volume-region variable along a line across a membrane
  is the region values at the sampled region indexes, unadjusted: the facade does not send the crossings (v2 refuses
  them) and makes no RPC call. No feature is lost, because RPC's crossing adjustment on region variables is an
  **index-confusion artefact**, not a feature:
  - A `SpatialSelectionVolume` of a volume-region variable samples **region** indexes (`getConvertedIndexFromCI` →
    `getVolumeRegionIndex`). `resampleMeshBoundaries` then records a crossing only where a membrane's `IN_VOL` and
    `OUT_VOL` **volume** element indexes equal the neighbouring sampled region indexes, so a crossing is recorded only
    when a membrane among those at the crossing borders volume elements whose numbers happen to equal the two region
    numbers on either side.
  - On such a line `DataSetControllerImpl.adjustMembraneAdjacentVolumeValues` compares the membrane's near volume
    index with the sampled region index; when they match it replaces the sample with `R_INSIDE`/`R_OUTSIDE`
    extrapolated through volume indexes, otherwise it throws "couldn't match 'near' indexes". On the fixtures it
    throws (a line scan's "Error getLineScan adjustingMembraneValues", a kymograph's `getTimeSeriesValues` error).
  - A first measurement, on random lines between two compartments (its own line generator, not the test's below),
    counting the lines that RPC sees as crossing:

    | Fixture | Volume elements, regions, membrane elements | Volume variable: crossings | Volume-region variable: lines with a crossing |
    |---|---|---|---|
    | MembraneFrap3D 956955326 | 9261, 2, 1158 | 252 over 157 lines | 2 of 157 |
    | temp 1771409053 | 10201, 2, 236 | 372 over 186 lines | 1 of 186 |
    | ezequiel23 597714292 | 225, 2, 52 | 414 over 214 lines | 0 of 214 |

  - `DesktopDataFacadeEquivalenceTest.regionVariablesAcrossAMembraneAreTheRegionValuesAsRpcAnswersWithoutACoincidence`
    checks `vcRegionVolume` on lines across a membrane on these three fixtures: where RPC records no crossing (58, 41
    and 27 lines), the facade's kymograph and line scan equal RPC's bit for bit; on the coincidental lines (1 on
    ezequiel23, 1 on MembraneFrap3D, none on temp, with this test's seed, so the rate depends on the lines drawn) RPC
    throws, and the facade answers RPC's kymograph without the crossings; the test asserts both. This difference is
    intended: the facade answers the region values where RPC adjusted them by mistake or failed.
  - Crossings on a post-processing variable are dropped too (RPC never adjusts post-processing), and so are crossings
    that are all -1 on any kind but a volume variable (v2 refuses crossings there whatever their values). Crossings on
    a variable of another kind (membrane, membrane region) are still refused (`refusedCrossings`); no desktop
    selection makes them, because membrane selections carry no crossings.
- **Served over v2 since G5 (2026-12-10, `queriesOf`):**
  - _Over one query's caps:_ a request with more than 64 series, a series of more than 65,536 points, or more
    index bytes than half the 1 MB body cap is split into several queries per window (a series into pieces of
    consecutive points, joined in point order; a series with crossings alone in its query, as v2 takes crossings
    with one series only). Each piece reads its variable's whole array on the server, so the job's work counts every
    piece.
  - _Statistics of a volume-region or membrane-region variable:_ v2's region statistics refuse them; the facade
    reads the variable's values as a time series and computes RPC's statistics itself (`spaceStatistics`):
    `VCData.calcSpaceStats`'s arithmetic (min and max skip a NaN, every requested index counts with no domain rule),
    weighed as `calcSpatialStatsInfo` weighs them (the volume of the volume element, or the area of the membrane
    element, of the same index; an undefined area drops the weighted statistics). Equal to RPC bit for bit on the
    three finite-volume fixtures (`DesktopDataFacadeEquivalenceTest.regionVariableStatisticsAreWhatRpcAnswers`, with
    a control: the regions' own sizes as weights give another answer). On the Chombo and moving-boundary fixtures,
    which have no regions, RPC fails ("Index 0 out of bounds", or `vcRegionVolume` not found) and v2 answers the
    statistics of no element (mean NaN) without a request.
    _Awaiting the lead architect:_ RPC's arithmetic kept for region-variable statistics (its NaN and domain rules
    differ from TS-7 (b)).
  - _No points:_ a series or a region-variable statistic of no index is answered here (RPC's empty answer); v2
    requires at least one index.
- **Windows (TS-5):** about 2²⁵ values read per window, at most 2²² result values and, from 2026-12-17, at most 512
  saved-time files (a series reads each saved time's file once, a series with crossings three times; §7.3: a file not
  read before took 25-35 ms on dev, so 512 stay inside the 30 s storage timeout cold); a whole job above 2³⁰ values
  read is refused before any request ("Job too large … Choose fewer datapoints or times", in values read, not RPC's
  bytes). "Values read" is the server's measure (`TimeSeriesReader`, §5.2): pages around the points where the facade
  can tell the server reads by its indexed path (finite-volume simulation results, not field data; each series at most 20 % of its kind's elements and
  10,000 points; a function without `vc…` calls, at most 10,000 points × its symbols: the server's limits, applied
  more strictly), otherwise each series' whole array and each function argument's per time. If the first window still
  answers `413` (the server's path decided otherwise), the job is sent again in windows sized by whole fields. The
  512 files a window also keep it within the server's saved-time cap (§5.2, 512 by default), which the facade's
  windows therefore never meet; if a site lowers the cap and a window answers `413` with `maxTimes`, the job
  is sent again in windows of at most that many saved times (not to RPC, not by whole fields).
  _Before 2026-12-17_ every series counted its whole array per time even for a few points ("RPC's indexed read also
  inflates each file up to its last index", which was true of the read and is fixed, §7.3), so a few-point plot of
  a large mesh was split into many windows. `DATA_PROGRESS` events go to `ClientServerManager`'s
  `AsynchMessageManager` for background jobs only; cancelling (the task's thread interrupted) stops between windows
  with `UserCancelException`.
- **Tests:** `SimulationDataV2FacadeTest` (fakes: the switch off, TS-2 refused before any request but the
  description, other formats on RPC, windows with local progress and equal to one window, cancel between windows,
  job too large before any query with its control, only the needed functions sent, a line scan's samples,
  contours and region-variable statistics on RPC); `SimulationDataClientHttpTest` (the three query paths, `Accept`,
  JSON body); vcell-rest `DesktopDataFacadeEquivalenceTest.theDesktopsTimePlotsAndLineScansAreWhatRpcAnswers`
  (the real facade over HTTP against `DataServerImpl` on all six fixture families: time series bit-equal to RPC
  with Chombo's sentinel NaN, equal to the field values; moving boundary where RPC's indexed read fails, the negative
  control; in-domain statistics and an axis-aligned line scan equal to RPC's; nothing of these over RPC).

### 6.4 Gate

As NS-6 / FM §7.4: the switch ships only after §7.3's dev measurement meets the budget (v2 p50 and p95 ≤ RPC, gzip
bytes ≤ 1.1 × RPC, per size class) and a dev soak. Release timing is TS-9.

_2026-12-17:_ the soak's three findings (§7.3) are fixed in #2617 (the read path, the measure, the windows); the gate
still needs the re-measurement after the next dev release (§7.3's list) and the signed-in comparison with RPC. The
read-path fix is in code RPC shares, so it makes RPC's time series cheaper too: the comparison is with that RPC.

---

## 7. Tests and measurement

### 7.1 Every endpoint (style §3.1)

The access matrix on each endpoint and on `{fd}` (owner, group, public, other, admin, anonymous on and off, unlinked
login); every problem code of §5.3, including caps checked **without reading** (a storage stand-in that fails if a
data file is opened, as FM §7.2); JSON and Arrow carry the same data; the row-count check against a truncated stream;
responses validated against `tools/openapi.yaml`; Spectral and oasdiff (additive).

### 7.2 Equivalence with RPC (style §3.2.6)

For each fixture and request pattern, `DataServerImpl` is called as the data service calls it (with the RPC's
`TimeSeriesJobSpec` or `SpatialSelection`) and the v2 endpoint is called through the facade's mapper; the results must
be **bit-equal** (`doubleToRawLongBits`, so NaN, ±∞ and −0.0 count), and an RPC failure must be a v2 failure:

- **fixtures**: `fv/597714292` 2D, `fv/1771409053` 2D 101×101, `fv/956955326` 3D 21³ with membranes (crossings),
  `fv3d_1003` (126,025 elements, two membranes), `fv/1000`, `chombo/104116603` (NaN sentinel), `mb/1737498523`, a
  field data set, and new ones from step 1: a mesh without `.meshmetrics` (null weights), a run with a gradient
  function (special path through a function);
- **patterns**: C1 (several variables, volume and membrane lists in one request), C2, C3 with crossings (volume
  variable and a function, so `X_INSIDE`/`X_OUTSIDE` and the function's substituted expression), C4 as a `BitSet` (a
  small ROI on the indexed path and one above 20 % on the special path), C5 (several variables over whole domains, in
  `FieldViewerServer`'s non-ascending cell order), C7 (one variable repeated with several membrane lists), steps > 1,
  `step` 0, a window not starting at time 0, each with and without an `OutputContext` function, and one stored and one
  `OutputContext` function in the same request (the request-wide function switch);
- **D4**: on each finite volume fixture, a line, a polyline, a spline and a sampled curve as volume selections
  (crossing membranes in 3D), a membrane curve, volume and volume-region variables, a function; the `PlotData` equal
  (distances from the client's sampling, values from the server), which also proves the client mesh samples like the
  server's;
- **slicing**: each pattern in one window and in several, equal;
- **refusals equal**: time statistics, the special path's errors, RPC's 20 MB rule at the same request.

The recorded answers of FM step 1 (`DataServerAnswers`) are extended to D4 and D16.

### 7.3 Dev measurement (plan Phase 3, style §3.2.7)

FM §7.4's method: a gated live test (`VCELL_LIVE_DATA_TEST`) from a workstation against dev, on public results chosen
from step 1's sizes (largest mesh, most times, most variables), each caller pattern both ways, 20 repetitions cold and
warm: bytes on the wire, wall time to a usable `TimeSeriesJobResults` / `PlotData`, server time; equivalence on live
data. Then the desktop through the debug bridge (`tools/debug-bridge/`): a time plot, a kymograph, ROI statistics, a
spatial plot, with `vcell.desktop.dataV2` on and off; FVS `/timeseries`, `/kymograph`, `/stats` through
`FieldViewerFixtureServer`. Budget as §6.4; a miss goes to the lead architect with the numbers. Telemetry: the
per-request log line records route, series, points, times, path (indexed or special), values read, windows per job
(facade), bytes, ms.

**Partial dev measurement (2026-12-17 UTC, dev 8.3.15.01): v2 alone, signed out. The budget is not evaluated.**
RPC D16 and D4 are not on the guest allowlist (`RpcRestlet.vcellguestAllowed`), and `LiveThinV2SoakMeasurementTest`
has no time-series kind, so only v2 was read, anonymously, with `curl` (one request at a time, 1 s apart, `Accept:
application/json`, gzip). Fixtures: §1.4's three, all public: 22402940:0 (3,001 times, 35 variables), 148580126:0 (21
times, 59 variables), 260475134:0 (301 times). Pattern C1: two volume variables at three indices (0, 10, 50), the
whole time window.

| dataset | request | answers | wall first / p50 / p95 ms | gzip / identity bytes | server ms (p50) |
|---|---|---|---|---|---|
| 148580126:0 | C1, 21 times | 20 × `200` | 233 / 197 / 1,381 | 225 / 843 | 22 (first 77) |
| 22402940:0 | C1, 3,001 times | 20 × `413 too-large` | 281 / 157 / 347 | 428 | 4 |
| 260475134:0 | C1, 301 times | 20 × `413 too-large` | 143 / 170 / 485 | 430 | 4 |
| 22402940:0 | C1, times 0-99 (one window) | `503`, then `200` × 7, then `429` × 13 | `503` at 30,362; first `200` 15,874; the other `200`s 342-492 | 2,032 / 7,636 | 30,005 (`503`), 15,672 (first `200`), then 206-223 |

**Found on the way** (for the lead architect; none blocks the run, each changes what a signed-out time plot costs):

1. **A whole-window C1 time plot is over the work cap on both larger fixtures, even for 6 points.** The `413`'s detail
   estimates 796,171,302 values read for 22402940 (about 132,650 per variable and time, so the work is counted as a
   whole field per time, the special path's cost, not 6 points × 3,001 times) and 6,058,826,592 for 260475134,
   against the signed-out cap of 33,554,432 (a quarter of `timeseries-max-work`). Both are also over the signed-in
   2²⁷. So the facade's split (#2553) runs: about 24 windows of ~126 times for a signed-out plot of 22402940 (6
   signed in), and, on 260475134's mesh, about one saved time per window signed out. Whether 6 indices really take
   the special path on these results, or the estimate is conservative, was not checked; it decides whether a
   desktop time plot of a large result is one request or hundreds.
2. **A cold window outlasted the 30 s storage timeout.** The first read of times 0-99 answered `503
   service-unavailable` ("Simulation storage did not answer in time") at 30.0 s; the same request 1 s later took
   15.7 s (the abandoned read had warmed storage), then 206-223 ms. A desktop that splits a plot into windows meets
   this on the first window of a cold result.
3. **Signed-out callers meet the anonymous rate limit inside one plot.** From the 8th request of the windowed run
   (1 s apart; each read about 2.7·10⁷ values by the estimate above, about 210 MB, so some 26 D-20 tokens per request by the "1 per 8 MB read" rule),
   13 of 14 requests were `429 too-many-requests`. A signed-out desktop splitting a large plot into 24 windows would
   be throttled the same way. The limiter worked as designed (D20-4, D20-6); the measurement stopped there.

**Causes, from the code and 13 more anonymous requests on dev (2026-12-18 UTC, 8.3.15.01; fixed in #2617):**

1. _The estimate (finding 1) was not the read._ `TimeSeriesReader.plan` charged every series its whole array per
   saved time whatever path the controller took, but six points take the **indexed** path (far under 20 % of the
   elements and 10,000), which reads only the requested elements. The read did, however, cost more than points:
   commons-compress's stream over a stored zip entry has no `skip`, so `SimDataReader`'s skips to a block and to an
   element **read every byte before it** (and `DataSet.getData`, the special path, read the file up to its block).
   Measured cold, three points × three saved times of 260475134 (a 10-million-element mesh): `Bleach`, the file's
   first block, 0.23 s; `G_actin`, behind 80 MB of `Bleach` per file, 2.1 s; warm 0.27 s. So the cost of a point
   read grew with its variable's place in the file, not with the mesh or the points. RPC runs the same code, so it
   paid the same.
2. _The cold `503` (finding 2) was the walk, not the window._ For each series of each request the reader visited
   **every saved time of the run**, not just the window: it opened every zip of the results on the way, and opening
   a zip (commons-compress's default) reads the local header of every entry in it, one random read per saved time.
   On 22402940 that is 2 × 3,001 random reads before the window's own data, which outlasted the 30 s storage worker
   timeout (`DataStorageWorkers`, DM-9; not the queue wait, and not D-20) on cold storage; the abandoned read warmed
   it, hence 15.7 s and then 0.2 s. Measured: the first request on 260475134 (301 saved times), three points × three
   times, took 7.2 s; a new cold window right after, 0.23 s. A window of one saved time on 22402940 cost ~0.1 s more
   than on a 21-time dataset, warm, every time.
3. _The `429`s (finding 3) followed from finding 1._ The D-20 debit is 1 token and 1 per 8 MB **read**
   (`countRead`), taken from the same estimate: each ~126-time window was charged as ~270 MB (~33 tokens) against a
   burst of 120 and 3 a second. Windows are separate requests and each is charged; nothing is wrong with the
   limiter.

**Fix (no change to the API, the caps or D-20):** in `vcell-core`, shared with RPC: a stored entry's skip seeks
(`SimDataZip`), zips open without reading every local header, and the reader stops at the window's last saved time
and opens no zip for a time not asked for (nor copies a Chombo file out for one); the values are unchanged (bit for
bit, `SimDataReadCostTest`, against the saved files read without the zip). In `vcell-rest`: the controller's path is
decided first and the indexed path is measured in the pages it reads (§5.2's row), which is also what D-20 debits. In
the facade: windows sized by the same measure, and by at most 512 saved-time files each (cold storage, above).

| C1 (2 variables × 3 points, whole window) | estimate before → after (values read) | requests per plot before → after | tokens per window before → after |
|---|---|---|---|
| 22402940:0, 3,001 times | 796,171,302 → 12,292,096 (under the signed-out 33,554,432) | ~24 → 12 (512 files each) | ~33 → ~2 |
| 260475134:0, 301 times | 6,058,826,592 → 1,232,896 | 301 → 2 | ~20 → ~1 |
| 148580126:0, 21 times | (served) → 86,016 | 1 → 1 | 1 → 1 |

**Not re-measured** (the fix needs a release): after the next dev release, on the same three datasets signed out,
cold then warm, one plot each through the facade's windows: requests per plot (expected 12, 2, 1), server time per
window cold (expected well under 30 s: 512 files at the 25-35 ms per cold file measured here) and warm, no `429`, and
the `413` count (expected none). Cold storage still costs ~30 ms per saved-time file read: a cold plot of 3,001 times
of two variables is about 6,000 files, a few minutes however it is windowed (RPC's 120 s timeout would not hold it
either).

**Still to measure** (needs a signed-in session, see the plan §5.1 (a)): RPC D16/D4 against v2 per §7.3, which needs
a harness kind for D16 and D4 (to add to `LiveThinV2SoakMeasurementTest`: the facade's mapper on one side, RPC
`getTimeSeriesValues` / `getLineScan` as the signed-in user on the other), on the same three fixtures plus a membrane
fixture with crossings; then the desktop through the debug bridge. Until then the §6.4 gate is **not met** for the
time-series switch.

**Signed-in desktop, RPC side (measured 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01)).** A soak client
built from master, signed in, driven through the debug bridge with `vcell.desktop.dataV2.timeSeries` off; wall time is
bridge click to plot shown, server time from Loki. The v2 side waits for #2617's release to dev (merged after this run): **pending**, as the re-measure list above.

| Result | Plot | Reps | RPC wall | Server |
|---|---|---|---|---|
| 148580126:0 (64×20, 21 times) | Ca_cytosol at 3 points (indices 734, 941, 325), all times | 3 | 814 / 689 / 651 ms | `getTimeSeriesValues` 186 ms |
| | then add Buffer_cytosol (2 variables × 3 points) | 3 | 591 / 588 / 609 ms | 16 + 117 ms |
| 22402940:0 (3D, 3,001 times) | Ca at 3 points (indices 520, 1300, 2080), all times | **1** (not retried) | **timed out** at 30.0 s (`RuntimeException: Read timed out`) | the api's `/api/v0/rpc` ran 120,011 ms (its RPC timeout) |
| 260475134:0 (3D, 301 times) | G_actin at 3 points, slice z=78, all times | **1** (not retried) | **timed out** at 30.5 s | the api's `/api/v0/rpc` ran 120,011 ms |

So on RPC the desktop cannot plot 6 points over all times of either large result. The client gives up after about
30 s, and the data pod keeps reading until the api's 120 s RPC timeout. The 30 s read timeout is set somewhere in the
client's v0 HTTP stack, not in `VCellApiClient.sendRpcMessage`'s request config. On RPC, a large time plot is a
failure, not a slow pass, so v2's facade split (#2553) has no working baseline to beat there. This run was on
8.3.15.01, before #2617: RPC ran the same `vcell-core` reader, so these timeouts are causes 1 and 2 above (the walk over
every saved time and the skips that read every byte). #2617's fix is in that shared code, so a re-run after its release
should show RPC faster too.

**Found: the desktop sends a time-series request with no variables** (a client bug, on both paths). In the Time Plot
window, changing the Y-axis variable selection (`PdeTimePlotMultipleVariablesPanel`) passes through an empty
selection with `getValueIsAdjusting()==false`. `showTimePlot` then builds a `TimeSeriesJobSpec` with 0 variables:
there is no guard. On RPC, dev's data pod logged `ArrayIndexOutOfBoundsException: Index 0 out of bounds for length 0`
in `DataSetControllerImpl.getTimeSeriesValues_private` (3 times, 06:26:17-39Z, one per selection change). The client
then hit `NullPointerException: Cannot read the array length because "plotDatas" is null` at
`Plot2D.initialize(Plot2D.java:423)`, from `PdeTimePlotMultipleVariablesPanel$2.run(:225)`, which
`ClientTaskDispatcher` shows as an error dialog. A user reaches it by deselecting every variable. The panel sits above
the facade, so the v2 path sends the same empty request. Fix: return early on an empty selection.

**Re-measured 2026-12-18 on 8.3.16.01 (with #2617), through the desktop, signed in.** The plot is the same as above:
3 points, all times, first one variable, then the Y-axis list set to two (wall time for each step). Requests come from
the client's `vcell.desktop.dataV2.timing` lines (now WARN, #2620) and rest-data's request log.

| Result | Path | Plot 1 variable | then 2 variables | `time-series/query` requests (1 var → 2 vars) | refusals |
|---|---|---|---|---|---|
| 148580126:0 (21 times) | v2 cold / warm / warm | 0.55 / 0.43 / 0.44 s | 0.33 / 0.34 / 0.33 s | 1 → 1 | none |
| | RPC (n=1) | 0.66 s | 0.47 s | | |
| 22402940:0 (3,001 times) | v2 cold | **109.8 s** (6 windows, each 16-19 s on the server) | 78.2 s (Buffer cold 75.9 s, then 2 vars 1.4 s) | 6 → **12** | none |
| | v2 warm | 1.0 s | 2.7 s | 6 → 12 | none |
| | RPC, warm storage (n=1) | 17.7 s | 27.9 s (server 12.5 + 14.1 s) | | |
| 260475134:0 (301 times, 10⁷ elements) | v2 cold | 18.6 s | 11.2 s | 1 → **2** | none |
| | v2 warm | 4.0 s (server ~0.7 s) | 1.7 s | 1 → 2 | none |
| | RPC, warm storage (n=1) | 6.1 s | 3.4 s | | |

- **Requests per plot are as predicted:** 12, 2 and 1 for the two-variable plot. There were no `413`, `429` or `503`
  responses: all 65 `time-series/query` calls answered `200`.
- **Cold storage still costs minutes on the large run, but no window failed.** A window of 512 saved-time files took
  16-19 s cold, under the 30 s storage timeout. A cold two-variable plot of 22402940 is therefore about 3 minutes
  (§7.3's "a few minutes"). Warm, it takes 1-3 s.
- **RPC now finishes on both large results**, because it shares #2617's reader. Both RPC tries came right after v2 had
  warmed storage, so each is a warm-storage figure. On 22402940, RPC's 17.7 s and 27.9 s steps are 6-18× v2 warm, and
  are close to the client's 30 s read timeout. A cold RPC plot would still time out.
- **Budget (§6.4: v2 ≤ RPC):** met on all three results where both were measured warm, with n=1 for RPC.
- **The empty-request bug was not seen.** Changing the Y-axis list sent one single-variable and one two-variable query,
  with no empty request.

---

## 8. Reconciliation with the time-series plan (P-1 to P-5, §3)

| Earlier decision | This design | Status |
|---|---|---|
| **P-1** points: coordinates first, indices as alternative; crossing an attribute of the point; per-point status; echo of resolution; `GET` with `point=x,y` | builds the **index** variant only (`indices`, a batched form of P-1's `index` point, mesh-qualified by the query's `meshId`); crossings are a per-point attribute as P-1 says | **honoured** for indices; **deferred**: `coordinate`, `snap`, per-point status and the resolved-point echo, the `GET` form. No desktop caller has coordinates; all are additive union variants and fields (style §6.1) |
| **P-1** detail: "a mesh element (volume or membrane)" | an index is a position in the variable's own array, so a **region** number for region variables (as RPC and FM's #7 arrays) | **compatible clarification**, not a conflict |
| **P-2** regions: `subdomain`, `meshRegion`, `elements(meshId, kind, ranges)`; numbered references name their mesh; `409 mesh-changed` | builds `elements` (ranges, order-preserving); `meshId` on every query; `409` | **honoured** for `elements`; **deferred**: `subdomain`, `meshRegion`, per-time region size. The element kind is the variable's (no separate field, so mixing kinds cannot happen) |
| **P-3** kymographs are time series along a line, no separate endpoint | kymographs (C3) are index points along the line on `time-series/query` | **honoured**; the `line` variant (server-generated samples) **deferred**. D4 gets its own endpoint (TS-4): a line scan is one time over a drawn curve, which P-3 does not address; reusing `time-series/query` would not be bit-equal for functions (§10, TS-4) |
| **P-4** statistics contract | `min`, `max`, `mean`, `weightedMean`, `sum`, `integral` (= RPC's weighted sum), `regionSize` (= RPC's total space), volume or area weights, `meshId` | **honoured** for names and definitions; **built**: `count`, `missingCount` (§0.1 (d)); **deferred**: `unit`, per-time `regionSize`. **Conflicts** (TS-7): P-4 says a non-finite input makes the statistic non-finite (RPC's min/max skip NaN) and that a region applies only to its variable's domain (RPC uses every index given) |
| **P-5** functions: saved by name; unsaved only in `POST`, limited; client-side where cheap | both, with FM's as-built `FunctionDefinition` and limits | **honoured** |
| **TSP §3** two endpoints; time statistics dropped; C8 not a time series; no background flag, "a larger one is a job (D-12)" | two endpoints (TS-1), time statistics refused (TS-2), C8 per frame (TS-8), no flag | **honoured**, except the job: a larger request is `413` and the desktop splits by time window (D-10's option (c), TS-5). **Amends** "a larger one is a job" |
| **TSP §5** DTO sketches (PROPOSED) | per-variable series and regions (TS-3), batched indices, column-major results | **refines** an undecided sketch |
| **P5-18** / run-control §2.3: a `data-job` event type "with Phase 3" | no data-job events (TS-5) | **amends** (the `Event` union stays open; a job resource could add it later) |
| **Inventory D16/D4 rows** | background variant corrected (§1.2); D4's `ImageContainerPanelTool` caller is local | **corrects** (step 7) |

---

## 9. Build steps

Each is one PR; server first, desktop after a dev soak.

1. **Characterize.** Extend `DataServerAnswers` to D4 and D16 with §7.2's fixtures and patterns (record RPC failures
   too). Gated dev counts: saved times, variables and mesh sizes of public spatial results (FM's harness); from Loki,
   the distribution of the data service's own per-job line `DataSetControllerImpl.getTimeSeriesValues: job memory=`
   and RPC durations for D16/D4 (the RPC telemetry of #2254 counts calls by client version); the storage read rate
   that sizes `timeseries-max-work` and the facade's whole-job limit. Recorded in §1.4 before step 4.
2. **DSI seams** (vcell-core, no wire change): extract `getLineScan`'s post-sampling half into one method both call;
   make the indexed/special path predicate and RPC's 20 MB estimate callable without reading, for the caps; a
   negative control that a request over the cap opens no data file.
3. **DTOs and mappers** (vcell-api-dto, vcell-api-mapping): §3's records, `TimeSeriesMapper` (to and from
   `TimeSeriesJobSpec` / `TSJobResults*`, ranges, windows), `LineScanMapper`, Arrow writers and readers; round-trip
   tests, including `BitSet` → ranges → indices order.
4. **Endpoints** in `rest-data` and under `{fd}`: resolution, validation, caps before reading, reservations, the
   storage workers, `data.time-series`; §7.1 and §7.2 at the endpoint; spec and the three clients regenerated,
   `mvn compile test-compile -pl vcell-rest -am`.
5. **Dev deploy and soak**; §7.3's measurement recorded here.
6. **Desktop**: the facade for D16 and D4 (§6.1), window slicing and local progress (§6.2), the movie maker (§6.3);
   facade unit tests (mapping, refusals, slicing equality, progress events, cancel between windows), PDV- and
   FVS-level equivalence through `FieldViewerFixtureServer`; the debug-bridge check. Ships only within budget (§6.4).
   Desktop help: time plots, kymographs, statistics and spatial plots of public results work signed out.
7. **Documents**: inventory D4/D16 rows (callers, background variant, destination); TSP amendment notes (P-4 per TS-7,
   §3's job bullet per TS-5, §5's sketch per TS-3); run-control P5-18 note (TS-5); manifest coverage. The wire gate is
   unchanged (below).
8. **pyvcell** (its repository), if wanted: `get_time_series`, `get_region_statistics` with pyarrow, slicing on `413`.

~~**The RPC wire gate** (`rpc-wire-compatibility.md`): `getTimeSeriesValues` and
`getLineScan` **stay in `RpcWireConfig.LIVE_METHODS`**, with their closure (`TimeSeriesJobSpec`, `TSJobResults*`,
`VCDataJobID`, `BitSet`, `SpatialSelection*`, `CurveSelectionInfo` and the `Curve` hierarchy, `PlotData`) and the five
time-series golden samples, until `VCELL_CLIENT_MINIMUM_VERSION` passes the master-line baseline: every baseline
desktop calls both whenever it shows spatial results (not behind a flag), which is a stronger case than VD-6's. This
design changes no wire class (step 2's DSI refactor is method bodies only); the gate configuration is unchanged. The
RPC handlers stay until telemetry shows no use (D-24, Phase 7).~~
_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._

---

## 10. Questions (as asked 2026-12-07; decided 2026-12-09, see §0)

**TS-1. Endpoint shape for D16.**
(a) Two endpoints, `time-series/query` (values) and `region-statistics/query` (space statistics); the facade picks by
`calcSpaceStats`. (b) One `time-series/query` whose response is values or statistics by a flag (RPC's shape). (c) (a)
plus the `GET` forms of TSP §3 now.
_Recommendation: (a)._ It is TSP §3's decided decomposition and style §1.3's rule (which names `getTimeSeriesValues`
as its bad example); (b) cannot be typed by the generated clients; (c) needs the coordinate variant to be useful (an
index `GET` is a long URL), so it waits for it.

**TS-2. Time statistics (`calcTimeStats`).**
(a) Not served: the facade refuses them locally. (b) Served as RPC (a third endpoint).
_Recommendation: (a)._ No caller sets the flag (the one that could, the surface viewer, passes `false`), RPC's own
implementation is partial (throws on the special path; divides by n + 1 in one branch), and TSP §3 moved them to the
client.

**TS-3. Request shape: one point list per variable (RPC's) or one shared list (TSP §5's sketch).**
(a) A list of `{variable, points}` series and `{variable, region}` regions in one request, answered in order. (b)
TSP §5's `variables × points`, the facade making one request per distinct list.
_Recommendation: (a)._ C1, C5 and C7 send different lists per variable, and DSI decides its statistics path and the
weighted results' nullness over the whole request, so (b) is not bit-equal. The sketch was PROPOSED; (a) amends it.

**TS-4. Line scans (D4).**
(a) No new endpoint: the facade asks `time-series/query` for the selection's samples at one time. (b) `line-scan/query`
with the samples resolved on the client; the server runs the rest of `getLineScan` (block read, value pick, crossing
adjustment with the block, Chombo's NaN → 0), extracted so RPC and v2 share it. (c) An endpoint that takes the drawn
curve (a DTO of `CurveSelectionInfo` and the `Curve` hierarchy, as v1's export leaked into the spec) and samples on the
server.
_Recommendation: (b)._ (a) reads functions point-wise (`MultiFunctionIndexes`) where D4 evaluates them over the whole
field, and adjusts crossings without the block, so equality with RPC is not guaranteed for functions; (c) puts a
domain class hierarchy on the wire for a computation the client already does (the server only re-runs
`getIndexSamples`, and the desktop's time plots already send client-sampled indices). (b) is bit-equal by
construction, given the client and server meshes sample alike, which §7.2 tests.

**TS-5. The background variant: synchronous or asynchronous, and progress.**
(a) One synchronous request per RPC call, no progress, and a longer timeout for this route (RPC's 120 s). (b)
Synchronous requests within per-request caps; the facade splits a long job into time windows and reports progress
locally as `DataJobEvent`s; no server events, no job resource. (c) The server writes `data-job` progress events to
`vc_eventlog` (P5-18's plan), read through `GET /api/v2/users/me/events`. (d) A job resource (D-12): `202`, poll,
fetch the result.
_Recommendation: (b)._ RPC is already synchronous (§1.2) and its events carry no results; results are small (§1.4)
while work is large, so the issue is long work, not large answers. (b) keeps every request inside DM-9's 30 s and the
caps, gives the dialog real progress and a cancel that stops work, needs no new server mechanism and is exact (§4.2).
(a) holds a storage worker up to 120 s and gives no progress; (c) adds database writes from `rest-data` per job and
progress that a 3-second poll shows late, for signed-in users only; (d) needs job storage and result retention across
stateless pods for answers that fit in one response. **Amends** TSP §3 ("a larger one is a job") and P5-18 (no
`data-job` event type in Phase 3).

**TS-6. Caps (D-10).**
(a) §5.2: body 1 MB, 64 series, 65,536 points, results ≤ `field-max-values` (2²⁴), work ≤ `timeseries-max-work` (2²⁷
values read; a quarter for anonymous callers), all checked before reading, `413` with an export or "fewer times"
pointer; RPC's 20 MB rule kept; D-20 charging 1 token per 8 MB read; the facade's whole-job limit at about RPC's
120 s of work. Numbers confirmed or adjusted by step 1. (b) Parity: RPC's 20 MB rule only, no work cap.
_Recommendation: (a)._ RPC's special path has no cap and keeps the data service reading after its client gave up;
on `rest-data`, an uncapped whole-domain series over thousands of times would hold a worker for minutes and cannot be
interrupted (DM-9). The cost is a refusal only for jobs RPC could not finish either. The D-20 measure (bytes read
rather than reserved) is new for this route and needs the ruling.

**TS-7. Statistics where RPC's arithmetic and P-4's text disagree.**
(a) Keep RPC's arithmetic for `elements` regions (min/max skip NaN; every given index counts, no domain masking), and
amend P-4's text: its NaN sentence becomes RPC's rule, and its domain sentence applies to the named regions
(`subdomain`, `meshRegion`), which select only the variable's elements by construction. (b) Apply P-4 as written now:
NaN-propagating min/max and domain masking for `elements` too. (c) RPC's arithmetic now, P-4 later as a new
representation (a versioned statistics field).
_Recommendation: (a)._ Bit-equality with RPC is the thin-v2 contract; (b) changes the numbers the desktop shows for
Chombo (NaN sentinel) and for ROIs drawn across compartments; (c) leaves two meanings of `min` to explain. P-4's intent
(statistics over a variable's own domain) is kept for named regions, where it is natural.

**TS-8. The surface movie (C8).**
(a) The movie maker reads one frame at a time through `getSimDataBlock` (D15, already on v2), as TSP §3 decided. (b)
It keeps one whole-mesh time series, sent through `time-series/query` within the caps.
_Recommendation: (a)._ Bit-equal by construction (DSI's special path is that same per-time read), no special case in
the API, one frame in memory instead of all; (b) needs results above 2²⁴ values for long movies and holds them whole.
A one-method desktop change.

**TS-9. Release.**
(a) Server endpoints when built; the desktop switch in a patch after the master-line release (2027-01-05), after its
dev soak and measurement. (b) Aim the desktop switch at the master-line release, as NS-6 did, without holding it.
_Recommendation: (a)._ Unlike NS-6 there is no 8.1-guest parity at stake (8.1 guests had neither call, §1.3), the
baseline desktops keep both RPCs under the wire gate in any case (§9), and the facade, slicing and movie change are
more than the time left before the release-candidate cut (about 2026-12-29).

Defaults taken without a question (overturnable): the paths and operationIds; `{fd}` variants; batched `indices` points
instead of one object per point; crossings refused with several series; out-of-range indices as `400`; post-processing
and contour as VD-5 and FM; `411` without `Content-Length`; no `ETag` on the `POST`s; JSON only for line scans.
