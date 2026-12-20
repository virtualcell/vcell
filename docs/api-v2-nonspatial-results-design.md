# API v2 Phase 3: non-spatial results, thin v2 (design)

_Amended 2026-12-12 (lead architect):_ the operations built here are transitional ([style guide §0](api-style-guide.md)): `getNonSpatialTable`, `getLangevinTrajectory`, `getLangevinSiteIds` and `getNfsimSpecies`.

Status: **proposed 2026-12-06, decided 2026-12-06** (lead architect, NS-1 to NS-6 all accepted as recommended; §9). **Server side (build steps 2-4) built in #2483**; dev soak (step 5) done 2026-12-07 (§7.3); **the desktop switch (step 6) built in #2521**, behind `vcell.desktop.dataV2.nonSpatial`, default off in code (§6, §8 step 6); step 1's dev counts are not yet recorded. It designs the non-spatial part of the plan's
**Bulk results** group ([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §4, Phase 3): RPC D6
`getODEData`, D7 `getLangevinBatchResultSet`, D8 `getLangevinTrajectory` and D25 `getNFSimMolecularConfigurations`
([`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md) §3). The rest of that group is not here: D9 and D12 (FEniCSx
bundle files) were decided by HV-6 ([`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md): no raw bundle
file access), and the export-status read belongs with Export.

It is a **thin v2** port (lead architect, 2026-12-06): one endpoint per RPC method or small family, the same semantics,
the same server code called in-process in the `rest-data` deployment (`VCELL_API_AREAS=data`), Java serialization
replaced by explicit DTOs (JSON for small structures, Arrow for large numeric tables, plain byte streams for files), v2
conventions (`AccessPolicy`, problem+json, D-20, size caps, gzip, ETags, telemetry), the desktop switched behind its
existing interfaces by the facade, and **no redesign of the resource model and no new features**. There is no RPC
fallback (D-25).

It reuses, and does not restate, the decided designs: the dataset-metadata design
([`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md), DM-n: the `data` area, resolution,
`canReadResults`, `no-results`, `ETag` with `Cache-Control: private, no-cache`, anonymous reads) and the field-values
design ([`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md), FM-n: Arrow IPC, the JSON cap,
`413 too-large`, byte reservations, the `vcell.rowCount` check, the desktop facade). Anonymous limits are D-20's
([`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md)). §9 records the decisions.

Line numbers are from `master` at `a642696ab7`. DSI = `vcell-core/.../cbit/vcell/simdata/DataSetControllerImpl.java`,
SD = `.../simdata/SimulationData.java`, ODM = `.../simdata/ODEDataManager.java`, LDSCM =
`vcell-apiclient/.../org/vcell/api/messaging/LocalDataSetControllerMessaging.java`.

---

## 1. Today's behaviour

### 1.1 The four calls

All are `DataServerImpl` methods (DSImpl:180, 190, 200, 569), served over JMS RPC by the `data` deployment through the
api pod, each a pass-through in LDSCM (273-287, 289-300, 303-314, 608-620) and `VCDataManager` (273, 287, 301, 375).

| # | Returns | What the server reads per call | Cached on the server |
|---|---|---|---|
| D6 | `ODESimData` (a `RowColumnResultSet`): data columns with every row, **function columns as expressions only**, and `hdf5FileBytes` | the whole data file: `.ode` binary, `.ida` text, NetCDF, or NFSim `.gdat` (SD:697-720), plus `.functions`, whose functions become `FunctionColumnDescription`s, **substituted and flattened** to expressions of data columns only (`RowColumnResultSet.java:134-151`, `flatten` at :140). If `<data file>_hdf5` exists (multi-trial statistics), its bytes are attached whole (SD:736-742) | yes, in the shared `Cachetable` (DSI:2450-2462), **whatever the area's block-caching flag** |
| D7 | `LangevinBatchResultSet`: up to 7 `ODESimData` (Avg, Min, Max, Std from `_Avg.ida` …; cluster counts, mean, overall from CSV) | each file present, read whole, IDA tables trimmed to 10,000 rows (DSI:2479-2537, `keepAtMost` at :2493); the IDA tables get the `.functions` columns, the CSV ones none (`ODESimData.java:412-463`). `null` for non-IDA results, an empty set (all 7 null) for IDA results without batch files | no: up to 7 files re-read on every call |
| D8 | `SpringSaladTrajectory`: header, frames (per frame: every site's id, radius, color, x, y, z, and links), site identities | the solver's Run-0 viewer file, parsed on the server (`SpringSaladTrajectory.parse`), plus `SiteIDs.csv` when present (DSI:2701-2733). `null` when there is no viewer file | no |
| D25 | `NFSimMolecularConfigurations`: an ordered `Map<String, Integer>` (pattern → count); `simId` and `timePoint` keep their constant defaults `"0"` and `0.0` (`NFSimMolecularConfigurations.java:37-39`) | `SimID_<key>_<job>_.species`, the end-of-run species list (DSI:4247-4268, `getTimePointMap` :62-91). `null` when absent | no |

### 1.2 Who calls what

- **One entry point.** `ODEDataManager.connect` (ODM:195-221) runs on every non-spatial open, for ODE, stochastic,
  NFSim and SpringSaLaD alike (`ClientSimManager.java:625-628`, `ClientRequestManager.java:2918`): **D7 first**
  (ODM:196); if the batch has both average and cluster data it is a SpringSaLaD batch run and its average becomes the
  result set (ODM:198-202); otherwise **D6 then D25** (ODM:206-207); then **D8 for every run** (ODM:215, a failure only
  logged). So an ODE open costs four RPCs, three of which answer nothing. The code's own profile: D6 + D25 about 328 ms,
  D7 on a batch about 1,016 ms (ODM:191-194).
- **Parameter scans**: the job chooser and the multi-scan plot build a new `ODEDataManager` per job
  (`SimResultsViewer.java:457`, `ODETimePlotMultipleScansPanel.java:200-204`), so four RPCs per job, D8 included even
  when only one variable is plotted.
- **Consumers**: `SimResultsViewer.createODEDataViewer` (`SimResultsViewer.java:79-97`), the plot and table panes through
  `ODEDataInterfaceImpl`, the Langevin cluster and molecule panels (`ClusterSpecificationPanel.java:472`,
  `MoleculeSpecificationPanel.java:421`, `LangevinClustersResultsPanel.java:515`, …), the "3D Trajectory" tab
  (`ODEDataViewer.java:612-618`, `SpringSaladViewerPanel`) and the NFSim species table
  (`OutputSpeciesResultsPanel.java:292-303`).
- **Not over RPC**: exporters (`ASCIIExporter.java:1044`, `SimulationDescription.java:54`), solver input writers and
  local runs (`LocalDataSetControllerProvider`) call `DataServerImpl` in-process. Merged (comparison) datasets read
  D6 through `MergedData` and stay on RPC (DM-16).
- **Signed out**: the desktop's RPC sender refuses every call locally (`RemoteProxyVCellConnectionFactory.java:64-80`),
  so D7, the first call, fails and **no non-spatial result opens without sign-in** (AA-4). On 8.1, D6 and D25 are in
  the guest allowlist (`vcell-api/.../rpc/RpcRestlet.java:64-65`) but D7 and D3, which the same open also calls, are
  not, so whether an 8.1 guest can open one was never checked in a running client (anonymous-access design §3). Either
  way this design gives signed-out desktops these results (`RELEASING.md` item 13: parity with 8.1 guests).

### 1.3 Functions and `OutputContext`

- **Stored functions** travel as expressions and are **evaluated on the client**, lazily, per column
  (`RowColumnResultSet.extractColumn`, :261-293; a divide-by-zero or domain error gives `NaN`). No function value is on
  the wire.
- **User functions** (`OutputContext`) never reach the server for non-spatial results: D6 takes no `OutputContext`, and
  `ODEDataManager.setOutputContext` adds and removes them as function columns of the client's own copy (ODM:45-73,
  `addOutputFunction` :222-246). The dataset-metadata facade already relies on this (DM §5.1: "RPC reads no
  `OutputContext` for ODE, NFSim or Langevin results").
- This is the reverse of spatial results, where RPC D15 evaluates both stored and user functions on the server, which
  is why FM-10 added `POST …/field-values/query`.

### 1.4 Trials and jobs

- A **job** is a scan point (`{jobIndex}`); each job has its own files. Trials are inside a job and never addressable.
- **Multi-trial stochastic** results are the histogram form: the first column is `TrialNo` (`SimDataConstants.java:73`)
  instead of `t`, one row per trial, and no function columns (`ODESimData.java:515`). The desktop detects it by that
  column name (`ODESolverResultSet.isMultiTrialData`, :43-56) and draws histograms.
- **`hdf5FileBytes`** (the multi-trial statistics file: mean, min, max, std per time) is carried whole on every D6, but
  its only reader, `ODEDataInterfaceImpl.extractColumn(name, SummaryStatisticType)` (:104-111), is called only from
  commented-out code (`ODESolverPlotSpecificationPanel.java:1031-1033`). The wire-compatibility gate does not cover it
  either (`rpc-wire-compatibility.md`, "Not covered"; that policy ended with RPC's removal, D-26). NS-4 decided it: `hdf5FileBytes` is dropped.

### 1.5 Sizes

Measured on the repository fixtures; the rest are bounds read from code. **Real distributions are build step 1's dev
counts** (§8), recorded here before step 3, as FM step 1 did.

| Result | Fixture (rows × data columns) | Typical (estimate) | Worst case (from code) |
|---|---|---|---|
| ODE / IDA table (D6) | scan `284673710`: 90 × 13; Langevin `303404574` base: 101 × 38; NFSim `274642453`: 21 × 10 | ≤ 1,000 rows (`DefaultOutputTimeSpec.DEFAULT_KEEP_AT_MOST`, :22) × 10-500 columns: 10⁴-5·10⁵ values, 80 KB-4 MB raw | rows are unbounded with uniform or explicit output times, columns grow with network-generated species: 10⁷+ values is possible (the inventory's "up to tens of MB") |
| Langevin batch (D7) | 4 tables of 101 × 38, 3 CSV tables of 101 × 3-4 | 4 × (≤ 10,000 × 10-100) | 4 × 10,000 × columns, plus the CSVs; a few × 10⁶ values |
| Trajectory (D8) | `SpringSaladTrajectory-frames` sample: 1,700 B serialized | hundreds to low thousands of sites × about 100 frames ([`salad-3d-renderer-design.md`](salad-3d-renderer-design.md) §5): 10⁵ site records, a few MB of text | frames × sites unbounded (long runs, small `dt_image`, many particles): 10⁸ records, GBs |
| NFSim species (D25) | 3 entries, 239 B | 10-10³ patterns | polymerizing systems: 10⁵-10⁶ distinct patterns, each up to hundreds of characters |
| RPC replies (rpc-wire samples) | `ODESimData-functions` 3,875 B, `LangevinBatchResultSet-batch` 3,782 B | | none today: RPC has no cap (replies over 100 KB go through a file on shared storage, inventory §2.3) |

---

## 2. Endpoints

All under `{job}` = `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}`, beside `info`, `field-values` and
`particles`. DTOs in `org.vcell.api.dto.data`, mappers in `org.vcell.api.mapping.data`. Tag **Simulation data**.
Feature group `data.nonspatial` (for pyvcell and other clients; the desktop reads none, D-25).

| RPC method | Endpoint | operationId | Representations |
|---|---|---|---|
| D6 `getODEData` | `GET {job}/tables/values` | `getNonSpatialTable` | Arrow; JSON under the cap |
| D7 `getLangevinBatchResultSet` | `GET {job}/tables/{table}`, `table` ∈ `mean`, `min`, `max`, `std-dev`, `cluster-counts`, `cluster-mean`, `cluster-overall` (one request per table present, NS-2) | `getNonSpatialTable` | Arrow; JSON under the cap |
| D8 `getLangevinTrajectory` | `GET {job}/langevin-trajectory` (the viewer file) and `GET {job}/langevin-trajectory/site-ids` (`SiteIDs.csv`), NS-3 | `getLangevinTrajectory`, `getLangevinSiteIds` | `text/plain; charset=utf-8`, `text/csv; charset=utf-8` |
| D25 `getNFSimMolecularConfigurations` | `GET {job}/nfsim-species` | `getNfsimSpecies` | JSON |
| (existence of each, today learnt by calling) | `GET {job}/info`, additive `outputs` fields (§3.4) | `getDatasetInfo` | JSON |

- **One table endpoint for D6 and D7** ("small family"): every one of them is a `RowColumnResultSet` read from one file
  by the same reader; `values` is D6's table, the others D7's parts. Only results whose `info.format` is `nonspatial`
  have tables.
- **The two trajectory resources are files**, served as stored, not reparsed (NS-3): thin v2's "plain byte streams for
  files". The desktop parses them with the code the server uses today.
- **No `POST` query form**: there are no server-evaluated functions to send (§4).
- **Not here**: merged datasets (DM-16, RPC), D19 (no desktop caller), exports.

---

## 3. DTOs and media types

**DTO names are the API's, not the domain's.** Commit `51eb1bba23` renamed `RowColumnResultSet`'s fields
(`fieldValues` → `values`, …); under Java serialization that silently dropped the data on older desktops
(`rpc-wire-compatibility.md`, whose policy ended with RPC's removal, D-26). The records below are named for the API, the mappers in
vcell-api-mapping are the only code that knows `ODESimData`, and a domain refactor cannot change the wire (oasdiff on
the spec, the round-trip tests of §7).

### 3.1 The table (D6, D7)

**Arrow** (`application/vnd.apache.arrow.stream`, FM-1):

- **One field per data column**, in the file's order (the first is `t`, or `TrialNo` for a multi-trial result, kept as
  a data column as RPC does), `float64`, **non-nullable**: a stored table is rectangular, so nothing is missing
  (style §2.3 rule 1); NaN and ±Infinity are native IEEE values (rule 2). Field metadata: `vcell.displayName`,
  `vcell.parameterName` (sensitivity columns only).
- **Function columns are not Arrow fields** (they have no values on the wire, NS-1). They are listed in the schema
  metadata.
- **Schema metadata**: `vcell.table`, `vcell.tableVersion` (also the `ETag`), `vcell.modified` (the data file's
  modification time, for `ODEDataInfo`), `vcell.rowCount` and `vcell.batchRows` (every reader checks the row count,
  FM §2.3), and `vcell.columns`: the JSON array of §3.2's column catalogue without values, in
  `getColumnDescriptions()` order (data columns, then function columns), so the stream is self-describing.
- **Batches** of at most 1 M values (rows × data columns), as FM §2.3. No Arrow compression; HTTP gzip.

**JSON** (`application/json`), column-major as the mesh element tables (FM §2.2), the same content:

```java
record NonSpatialTable(NonSpatialTableId table, String tableVersion, long modified, int rowCount,
                       List<NonSpatialColumn> columns)
record NonSpatialColumn(String name, String displayName,
                        NonSpatialColumnKind kind,   // data | function
                        String parameterName,        // sensitivity data columns, else null
                        String expression,           // function columns: VCell infix, as RPC carries it (flattened)
                        @Float64 List<Double> values) // data columns: rowCount numbers, "NaN"/"Infinity" strings; functions: null
enum NonSpatialTableId { VALUES, MEAN, MIN, MAX, STD_DEV, CLUSTER_COUNTS, CLUSTER_MEAN, CLUSTER_OVERALL, UNKNOWN }
enum NonSpatialColumnKind { DATA, FUNCTION, UNKNOWN }
```

- `values` uses the spec's `Float64` (not `Float64OrNull`): no value is missing.
- Above **100,000 values** (FM-2) the JSON form is `413 too-large` naming the Arrow media type.
- **No units.** The results files store none (DM §2.2: "No units"); a `unit` column property is an additive change once
  a source exists (the model), not part of a thin port. (The brief asked for one; it has nothing to report today.)
- **No `formatId`.** `ODESimData.formatID` has no reader on the desktop; the mapper sets the value RPC would have, from
  `info`, so the equivalence test compares it.

### 3.2 Trajectory (D8)

- `GET {job}/langevin-trajectory`: the viewer file's bytes, `text/plain; charset=utf-8`, gzip.
- `GET {job}/langevin-trajectory/site-ids`: `SiteIDs.csv`, `text/csv; charset=utf-8`
  (`LangevinTrajectoryResource.SITE_IDS_TYPE`); `text/csv` is in `quarkus.http.compress-media-types`
  (`application.properties:56`).
- The desktop builds the same object: `SpringSaladTrajectory.parse` then `withSiteIdentities(parseSiteIdentities(…))`,
  including today's rule that an unreadable site-ids file costs only the names (DSI:2722-2729).
- The format is documented ([`salad-3d-renderer-design.md`](salad-3d-renderer-design.md) §5), so other clients can read
  it; the verbose ASCII compresses well under gzip (radius and color repeat every frame).

### 3.3 NFSim species (D25)

```java
record NfsimSpecies(String speciesVersion, List<NfsimSpeciesCount> species)  // file order, as the LinkedHashMap
record NfsimSpeciesCount(String pattern, int count)
```

`simId` and `timePoint` are dropped: they are constants never set (§1.1); the mapper sets RPC's defaults. A repeated
pattern collapses to its last count, as `getTimePointMap` does today (same server code). JSON only; its size is
capped (§5).

### 3.4 `info.outputs` (additive)

`DatasetOutputs` gains `tables` (the `NonSpatialTableId`s present: `values` whenever `format` is `nonspatial`, the
batch tables whose files exist), `langevinTrajectory` and `langevinSiteIds` (booleans). `resultsVersion`'s
representation becomes `dataset-info/4`, and its fingerprint covers the batch files. `nfsimMolecularConfigurations`
(DM-6) is unchanged. The facade decides from these which reads to make (§6), so an ODE open no longer makes three
calls that answer nothing.

---

## 4. Functions and `OutputContext`

**Rule (the same as the field-values design's): v2 evaluates functions where RPC evaluates them.** For spatial
results that is the server (FM-10, `POST …/field-values/query`); for non-spatial results it is the client (§1.3). So:

- tables carry **stored functions as expressions** (`kind: function`, `expression`), exactly the flattened infix RPC
  carries, and no values (NS-1);
- the desktop mapper rebuilds `FunctionColumnDescription`s through `addFunctionColumn`, and `extractColumn` evaluates
  them as today, `NaN` on domain errors included;
- **`OutputContext` stays on the client**: `ODEDataManager.setOutputContext` is unchanged, no user function is sent,
  and there is no `POST` form. The dataset-metadata facade already appends no `OutputContext` functions for non-spatial
  results (DM §5.1), so D1/D3 and D6 agree.

---

## 5. Access, limits, D-20, errors, ETags

### 5.1 Access

Exactly the dataset-metadata matrix (DM §2.5) and resolution (DM §2.7) for every endpoint here:
`AccessPolicy.canReadResults` on the path's simulation, the same-owner parent (DM-3), admin (DM-14), unlinked login as
anonymous (DM-15), `404 no-results` from `hasData` before any storage read (DM-7). **Public results are readable
signed out** under `vcell.api.data.anonymous` (DM-22; prod `true` from the master-line cutover, D20-13), which gives a
signed-out desktop the non-spatial results 8.1 guests have (AA-4 closed, `RELEASING.md` item 13). Field data has no
non-spatial form, so there is no `{fd}` variant.

### 5.2 Size caps and streaming

| Setting | Default | Effect |
|---|---|---|
| `vcell.api.data.field-max-values` (FM §4.3, reused) | 2²⁴ values | a table with more values (rows × data columns; the row count is known only once read, so the reservation is taken at the table's upper bound as FM §4.3 does for fields of unknown size, then resized) is `413 too-large`, pointing to the ASCII export. NS-5 |
| `vcell.api.data.json-max-values` | 100,000 | the table's JSON cap (FM-2) |
| `vcell.api.data.file-max-bytes` (new) | 256 MB | the trajectory and NFSim species files: `413` from the file's length, before it is read. NS-5 |
| `vcell.api.data.inflight-bytes` (FM §4.3, reused) | as `rest-data` | a table read reserves its parsed form (the row arrays, about 1.2 × 8 × values) plus one Arrow batch buffer; a file stream reserves its copy buffer only |
| `vcell.api.data.table-cache-bytes` (new, NS-7) | 64 MB | parsed tables kept for re-reads, **inside** `inflight-bytes` (retained from it, not added to it); 0 keeps none |

- **Streaming**: tables are written in batches from the parsed rows; files are streamed from storage
  (`StreamingOutput`), never loaded whole, so their memory does not grow with their size.
- **Caching** (_as amended 2026-12-09 by NS-7; built in the table-cache PR_). **The shared `Cachetable` must not hold
  v2 table reads**: D6's reader caches there whatever the block flag (DSI:2450-2462), and on `rest-data`'s
  500,000-byte budget that evicts datasets or skips the cache (the FM-13 finding). Step 3 reads through a v2 path that
  bypasses it. Instead, `rest-data` keeps **its own per-pod cache of parsed tables** (`TableCache`, in
  `NonSpatialReader`), because the dev soak (§7.3, miss 1) found re-reads of large `.ida` results 21× RPC's p50:
  - **Key**: the table's `ETag` basis (§5.5) without the representation: data simulation, job, latest task id, table,
    and the `stat`s (length, modification time) of the table's file, `.functions` and the data file. One entry answers
    both forms. A changed file or a re-run is a new key, so a changed dataset is never answered from the cache; old keys
    age out. The limit is the `ETag`'s own: a file rewritten in place with the same length and modification time is the
    same key (and the same `ETag`), which the tests show as a negative control.
  - **Bound**: `table-cache-bytes` (64 MB), least recently used evicted first; a table over a quarter of it is not
    kept. An entry weighs what the read's reservation counts for the parsed table (8 bytes a value, 32 a row, 256 KB
    for columns and expressions). The soak's 173 MB and 612 MB results parse to 605×24 and 647×85 tables, about 0.4 MB
    and 0.7 MB.
  - **D-20 accounting**: the cache's bytes are **retained from `inflight-bytes`**, the budget reads reserve from, so
    reads and cache together never pass it and the pod's memory budget does not grow. Retained bytes have no share and
    no deadline. The cache gives way to reads: a reservation that cannot grow asks the cache to evict (least recently
    used first, again until the cache holds nothing it could give up) before a read is refused; a table the budget
    cannot take now is simply not kept. So signed-in reads keep their `inflight-bytes` minus the anonymous share
    (D20-6), and anonymous reads cannot use the cache to hold memory outside their share for long.
  - **What a read is charged**: a parse reserves the table's upper bound while it parses (at most a quarter of the
    budget, as before). A table answered from the cache, or by waiting on a concurrent read's parse, reserves **only what
    its response holds**: the table's rows and its serialization (the JSON form's boxed values, or the Arrow form's
    record batch), never the parse's bound. The rows are counted again although the entry counts them too, because an
    entry evicted while a response is written stays live until the response ends (as `FieldReader` counts its cache
    hits). The D-20 size debit (D20-5) follows the reservation, so a cached re-read of a large file costs an anonymous
    caller 1 token, not 1 + bound / 8 MB.
  - **Single flight**: concurrent reads of one key wait for the one parse. A waiter whose loader was refused for its own
    reasons (a `503` of its reservation or share) parses once itself; a parse error reaches every waiter and is not
    cached. A waiter holds its storage worker while it waits, as a field-cache waiter does.
  - **Sharing**: a cached `RowColumnResultSet` is shared by concurrent responses and never changed (the mappers only
    read it); its one lazily built field, the column array, is built before the table is published.
  - **Langevin batch tables** (D7) share the cache: they are read through the same `readTable` and keyed by table id.
    Trajectory files and the NFSim species list are not cached (streamed, or cheap to parse).
  - **RPC is unaffected**: the data service and the shared `Cachetable` are not touched. Gauge
    `vcell_api_data_table_cache_bytes`.
- The read and the worker timeout are FM §4.2's (16 workers, 30 s); write deadlines FM §4.3's.

### 5.3 D-20 weights

No new mechanism (D20-5): **1 token per request** up front, and **1 more per 8 MB reserved** afterwards. A table read
reports its reservation as a field read does; a file stream reports its length. Opens on v2, from §6: ODE 2 requests
(`info`, `values`), NFSim 3, a SpringSaLaD single run 3-4, a SpringSaLaD batch about 10 (`info`, 7 tables, 2 files), all
inside the 120-token burst. Anonymous reads take the anonymous share (4 workers, 96 MB, D20-6): a table over about
10⁷ values, or a file over the share, is `413` with "sign in to read results this large", the same accepted gap as
fields (D20-6).

### 5.4 Errors (problem+json, style §9)

- `validation-failed` 400: `jobIndex` and ids as DM §2.4; a table id not in the enum (`invalid-value`); **results whose
  `format` is not `nonspatial`** on `tables/*` (code `not-nonspatial`, as `field-values` answers `not-spatial`); an
  absent fixed output on `langevin-trajectory` or `nfsim-species` (code `no-output`, following FM's `no-particles`).
- `not-found` 404: no such simulation, not readable, `jobIndex` out of range; a **batch table the dataset does not
  have** (as a `meshId` it does not list); `site-ids` when the run wrote none. `no-results` 404 as DM-7.
- `too-large` 413 (§5.2); `not-authenticated` 401 where anonymous reads are off; `too-many-requests` 429 (D-20);
  `service-unavailable` 503 + `Retry-After` (storage or budget, DM-9); `406` for an unacceptable `Accept`.
- `internal-error` 500: a file `info` lists that cannot be read or parsed, never a partial table. **Behaviour change,
  deliberate:** RPC's IDA reader logs and returns `null` on a parse error (`ODESimData.java:500-503`), which surfaces as
  "failure reading ODE data"; v2 answers `500` with the dataset logged.

### 5.5 ETags

`Cache-Control: private, no-cache`, `Vary: Accept, Accept-Encoding`, `304` from `stat`s only (DM-13, FM §5.2):

- a table's `tableVersion` hashes the data simulation, job, latest task id, table id, representation, and the length
  and modification time of its file and of `.functions`;
- `langevin-trajectory` and `site-ids`: their file's length and modification time;
- `nfsim-species`: the `.species` file's.

---

## 6. The desktop facade switch

In `SimulationDataV2Facade` (vcell-apiclient), which LDSCM already calls for D1-D3, D5, D13-D15 and D24 (#2428): D6,
D7, D8 and D25 for a `VCSimulationDataIdentifier` (exact class) go to v2, with no RPC fallback and no capability check
(D-25), the same error mapping (a `404` final, `not-found` an `ObjectNotFoundException`, `no-results` a
`DataAccessException`, a `401` not retried), and the cached `DatasetInfo` (1 s, then revalidated). Merged and local
identifiers are untouched.

| Method | Facade |
|---|---|
| D7 | if `info.outputs.tables` lists no batch table, answer **`null` without a request**; else GET each listed table (in parallel, inside the facade) and build the `LangevinBatchResultSet` with `ODEDataInfo(owner, id, modified)` |
| D6 | `tables/values` (Arrow) → `ODESimData`: data columns as `ODESolverResultSetColumnDescription(name, parameterName, displayName)`, the rows, then function columns through `addFunctionColumn`; `hdf5FileBytes` dropped (NS-4), left `null` |
| D25 | `null` without a request unless `info.outputs.nfsimMolecularConfigurations`; else `nfsim-species` → the ordered map |
| D8 | `null` without a request unless `info.outputs.langevinTrajectory`; else both files → the parsed trajectory |

- **Behaviour preserved at the `ODEDataManager` level, not object by object**: RPC D7 answers `null` or an all-empty set
  depending on the file format, and `ODEDataManager` treats both alike (ODM:197-198); the facade answers `null`.
- **Gains, without changing the interfaces**: an ODE open makes 2 requests instead of 4 RPCs; a scan job change no
  longer reads the trajectory of a run that has none.
- **Arrow** as FM §6.1 (`--add-opens`, `ArrowStream.read` checks `vcell.rowCount`).
- **The switch, as built (#2521):** the JVM system property `vcell.desktop.dataV2.nonSpatial` (the design named
  none; it follows the 3D viewer data group's `vcell.desktop.dataV2.viewerData`), read on every call, **default off**
  (RPC); `vcell.desktop.dataV2=false` turns it off too. All four methods switch together: D7 is the first call of every
  non-spatial open, so a signed-out desktop opens nothing unless D7 is on v2 as well (for a result without batch tables
  the facade answers it from `info`, without a table request). Per site it is an installer vmoption, as the 3D viewer
  data group's (#2509): on for dev (`alpha`) and stage (`test`) installers, off for prod (`rel`) until the lead
  architect decides Dec 22–26, before the RC (#2522; plan D-25 point 8, corrected 2026-12-16).
- **Gate and release (NS-6, decided)**: the switch ships only after §7.3's measurement meets the budget, after a dev soak (§8). The Jan 5, 2027 release is aimed at but not held: if the desktop switch meets its dev budget before the release-candidate cut (about Dec 29) it ships in that release; otherwise Jan 5 ships with "Sign in to view results" (AA-4) for non-spatial results, and a patch follows.

---

## 7. Tests and measurement

### 7.1 Every endpoint (style §3.1)

The access matrix on each endpoint (owner, group, public, other, admin, anonymous with the switch on and off, unlinked
login); every problem type of §5.4; `304` and `ETag` change when a file changes; JSON and Arrow carry the same table;
the JSON cap and both hard limits; a short Arrow stream is refused by the reader; responses validated against
`tools/openapi.yaml`; spec through Spectral and oasdiff.

### 7.2 Equivalence with RPC (style §3.2.6)

For every fixture, `DataServerImpl` is called as the data service does and the v2 endpoint through the facade's
mapper, and the results compared:

- **fixtures**: ODE `.ode` (`langevin/euler/303690651`), IDA scan jobs 0-2, NFSim `274642453` (`.gdat` + `.species`),
  Langevin batch `303404574`, the rpc-wire cases (`ODESimData-functions`: functions on functions and a user function;
  `ODESimData-domain-errors`: functions that evaluate to `NaN`; `SpringSaladTrajectory-frames`), and new ones from step
  1: a multi-trial (`TrialNo`) result, a sensitivity result (`parameterName`), a trajectory with `SiteIDs.csv`;
- **tables**: column names, display and parameter names, kinds and order equal; every function's `infix()` equal; for
  every column, `extractColumn(i)` **bit-equal** (`doubleToRawLongBits`, so `NaN` and `-0.0` count); row count; the
  same `OutputContext` added on both sides gives equal columns (it is client-side on both);
- **batch**: each of the seven tables as above, and `LangevinSolverResultSet` built from both equal after
  `postProcess`;
- **trajectory**: header, every frame's sites and links, site identities equal; **NFSim**: the maps equal in order;
- **`ODEDataManager` level**: for each fixture family, a manager built over the facade and one over RPC expose equal
  result sets, batch, trajectory and NFSim configurations.

### 7.3 Dev measurement (plan Phase 3, style §3.2.7)

As FM §7.4: a gated live test (`VCELL_LIVE_DATA_TEST`) from a workstation against dev, on public non-spatial results
chosen from step 1's counts (small and largest ODE tables, a multi-trial result, an NFSim run with a large `.species`, a
SpringSaLaD batch with a long trajectory), 20 repetitions cold and warm, both ways: bytes on the wire (RPC: the
`/api/v0/rpc` body; v2: with and without gzip), wall time to a usable `ODESimData` / batch / trajectory / map
(deserialization and parsing included), and server time from the request log lines; equivalence asserted on the live
data. For a batch, the RPC call against the facade's parallel GETs. Then the desktop path through the debug bridge
(`tools/debug-bridge/`): open each result with the facade on and off. **Budget** (FM §7.4's): v2 p50 and p95 ≤ RPC,
gzip bytes ≤ 1.1 × RPC, per size class; a miss is brought to the lead architect with the numbers. _Amended 2026-12-09
(lead architect), NS-8:_ a time excess **under about 50 ms absolute** at p50 or p95 does not count as a miss: it is
inside the noise of a shared site. A larger excess, or any ratio-scale miss, still does. **Telemetry**: the
per-request log line (style §7.1) records table, rows, data columns and bytes; the RPC telemetry (Phase 0, #2254)
counts the four methods by client version, for their retirement (Phase 7).

**Dev soak (2026-12-07, dev 8.3.7.17, before the desktop switch).** Run from a workstation over the VPN, one request at a time, at most about 2 a second. **Identities:** no signed-in token could be had without a person present, so RPC was called as the shared guest account (the legacy token of `POST /api/v1/users/guestBearerToken`, as "Login as Guest" desktops do), and v2 was read anonymously. That limits RPC to its guest allowlist (`RpcRestlet.vcellguestAllowed`): D6 and D25 are on it, **D7 and D8 are not**. **Datasets:** public only, chosen from the 2026-12-05 read-only storage probe of public results (`tools/public-data-storage-tier`): ODE/IDA by `.ode`/`.ida` size (median 38 KB, 90th percentile 2.4 MB, of 10,167), NFSim by `.species` size. **Method:** `LiveThinV2SoakMeasurementTest` (vcell-apiclient; modelled on `LiveDesktopDataMeasurementTest`). Each rep is one RPC read and one v2 read, timed to a usable Java object: RPC is the `POST /api/v0/rpc` round trip plus deserialization; v2 is the GET plus gunzip, `NonSpatialTableMapper.fromArrow` and `toODESimData` (or `NfsimSpeciesMapper.toMolecularConfigurations`), over one kept-alive `HttpClient` built as the desktop builds it. p50/p95 are over reads 2-20 (warm); "first" is read 1. Bytes are the median on the wire (RPC: the reply body; v2: the gzip body). Server time comes from Loki: v2's `RequestLogLine` `event.duration`, and the data service's `rpcServiceTime`.

| dataset (owner) | class | item | RPC first / p50 / p95 ms | v2 first / p50 / p95 ms | RPC bytes | v2 gzip bytes (×RPC) | server p50 RPC / v2 ms | budget |
|---|---|---|---|---|---|---|---|---|
| 17178819:7 (eungdamr) | S: 38 KB `.ida`, 51×30 +75 fn | D6 `tables/values` | 230 / 102 / 138 | 157 / 109 / 159 | 19,888 | 15,827 (0.80) | 0 / 10 | **miss** (p50 +7, p95 +22 ms) |
| 26462064:2 (Brown) | M: 2.4 MB `.ida`, 596×25 +49 fn | D6 | 672 / 241 / 272 | 168 / 219 / 307 | 115,045 | 111,536 (0.97) | 0 / 40 | **miss** (p95 +35 ms) |
| 94501097:0 (RonghuaY) | L: 32 MB `.ida`, 26,079×51 +244 fn | D6 | 8,438 / 6,658 / 7,864 | 1,908 / 2,316 / 2,758 | 8,188,829 | 7,734,837 (0.94) | 399 / 735 | pass |
| 259000293:0 (seriously) | L: 173 MB `.ida`, 605×24 +21 fn | D6 | 5,028 / 184 / 223 | 4,121 / 3,977 / 4,115 | 81,014 | 76,476 (0.94) | 0 / 3,842 | **miss** (p50 21×) |
| 82252327:0 (sihar) | XL: 612 MB `.ida`, 647×85 +311 fn; **5 reps** | D6 | 13,437 / 510 / 574 | 10,481 / 10,586 / 10,710 | 251,159 | 225,306 (0.90) | not pulled | **miss** (p50 21×) |
| 133573802:0 (kjp15105) | S: 19 KB `.species`, 88 species | D25 `nfsim-species` | 61 / 50 / 96 | 49 / 41 / 65 | 1,968 | 1,469 (0.75) | 1 / 4 | pass |
| 255279394:4 (ywan) | L: 2.6 MB `.species`, 729 species | D25 | 1,302 / 1,251 / 1,552 | 237 / 228 / 339 | 207,031 | 203,213 (0.98) | 8 / 18 | pass |

v2 identity (no gzip) bytes, for the record: 37,432; 135,400; 10,874,776; 126,656; 559,944; 20,964; 2,640,975.

**Equality on the live data: all equal.** D6 on all five datasets: the same columns (names, display and parameter names, kinds, order), every function's `infix()`, and every data value bit-equal (`doubleToRawLongBits`). D25 on both: equal maps, in the same order.

**Not measured:**

- **D7 (batch tables) and D8 (trajectory).** No public SpringSaLaD results exist. The public `vcInfoContainer` lists no SpringSaLaD application, and `info` on all 699 public IDA-only results written since 2024 lists only the `values` table. RPC also refuses both methods to the guest. The rpc-wire fixtures (`LangevinBatchResultSet-batch`, 3,782 B; `SpringSaladTrajectory-frames`) and the §7.2 equivalence tests are the only RPC evidence. **Re-measure with a signed-in token on a private SpringSaLaD run** before the D7/D8 part of step 6 ships.
- **The largest public ODE result** (95456199:0, 966 MB `.ida`, on secondary storage) answers v2 `503 service-unavailable` ("Simulation storage did not answer in time", `Retry-After: 30`) after 30 s. RPC was not tried on it: a read that size could take dev's data service down.

**Budget result: met for NFSim, and for ODE tables whose data service cache is cold; missed for repeated reads of ODE results.**

1. **Large ODE files read again (the 173 MB and 612 MB `.ida`): 21× slower at p50.** RPC's data service keeps the parsed `ODEDataBlock` in its `Cachetable`, so every read after the first takes 0 ms on the server; only the reply is serialized and sent. v2 bypasses the shared cache by design (§5.2) and parses the whole file on every read: 3.8 s for 173 MB, about 10 s for 612 MB. Both files are mostly rows the reader drops (it keeps the run's keep-at-most rows, read from the `.log`), so the parse dominates. **On the first read v2 is faster** (4.1 s vs 5.0 s; 10.5 s vs 13.4 s). Options for the lead architect: a small per-pod cache of parsed tables keyed by `tableVersion` (the `ETag` already exists, so a desktop re-open could also get a `304`); or accept, because the desktop reads a table once per open and the facade could keep it.
2. **Small and medium tables: v2 within 7-35 ms of RPC.** The same cause at small scale: v2's server takes 10-40 ms to read and encode, and RPC's takes 0 ms (cache hit). This is inside the noise of 20 reads on a shared dev site, the kind FM §7.4's acceptance item 2 allowed.

Bytes are within budget everywhere (0.75-0.98 × RPC).

**Rulings on the soak (lead architect, 2026-12-09).**

1. **Miss 1, the ODE re-read: fix it.** Build a per-pod cache of parsed tables in `rest-data`, keyed by the dataset
   version (the same basis as the endpoints' `tableVersion` / `ETag`, §5.5), so a changed dataset is never answered
   from it, and bounded by the existing D-20 memory reservation (NS-7). The shared `Cachetable` stays bypassed and RPC
   is unchanged. Re-measure the 173 MB and 612 MB results on dev once it is released.
2. **Miss 2, small and medium tables 7-35 ms over RPC: within budget.** The budget no longer counts an excess under
   about 50 ms absolute (NS-8, above).
3. **Anonymous capacity: leave it and watch.** Parallel signed-out desktop bursts on dev met about 70 deliberate
   `503`s (the anonymous capacity and data shares, D20-4 and D20-6, working as designed). No number changes now;
   revisit with real traffic after the Jan 5, 2027 release ([`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md) §4.1.3).

(The Chombo mesh ruling is in the 3D viewer data design, §9.1.)

**NS-7 re-measurement (2026-12-17 UTC, dev 8.3.15.01; the table cache #2505 shipped in 8.3.10.01).** The same
harness and identities as the soak above (`LiveThinV2SoakMeasurementTest`, guest RPC, anonymous v2), one dataset at a
time, 20 reps each (the 612 MB result had 5 on 2026-12-07; 20 this time, after the 173 MB run showed the cache
hitting). Server time from Loki: v2's `RequestLogLine` `event.duration`, the data service's `rpcServiceTime`.

| dataset (owner) | class | RPC first / p50 / p95 ms | v2 first / p50 / p95 ms | RPC bytes | v2 gzip bytes (×RPC) | server first RPC / v2 ms | server p50 RPC / v2 ms | budget |
|---|---|---|---|---|---|---|---|---|
| 259000293:0 (seriously) | L: 173 MB `.ida`, 605×24 +21 fn | 6,211 / 176 / 316 | 2,942 / 133 / 206 | 81,014 | 76,476 (0.94) | 5,160 / 2,695 | 0 / 7 | **pass** (p50 −43, p95 −110 ms) |
| 82252327:0 (sihar) | XL: 612 MB `.ida`, 647×85 +311 fn | 14,098 / 457 / 1,139 | 8,490 / 325 / 577 | 251,159 | 225,306 (0.90) | 13,317 / 6,681 | 0 / 8 | **pass** (p50 −132, p95 −562 ms) |

v2 identity (no gzip) bytes: 126,656 and 559,944, as on 2026-12-07. **Equality on the live data: EQUAL** on both
(columns, functions' `infix()`, every value bit-equal). No refusals; no pod restarted (rest, rest-data, data, api).

**Result: NS-7's miss is closed.** The re-read that was 21× slower than RPC at p50 is now faster than RPC at p50 and
p95 on both results: the cache answers a re-read in 7-8 ms of server time (RPC: 0 ms from its `Cachetable`; the
rest of each read is transfer and decoding, where v2's smaller gzip body wins). The first read stays faster on v2
(2.9 s vs 6.2 s; 8.5 s vs 14.1 s). With the 2026-12-07 rulings (miss 2 within budget under NS-8), every measured
non-spatial item (D6 in all five size classes, D25) is within budget. **Still not measured:** D7 and D8, which need a
signed-in session on a private SpringSaLaD run (the "To re-run" block below, with `VCELL_API_TOKEN` and a `langevin`
item), and the desktop path through the debug bridge.

**D8 through the desktop, signed in (measured 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01)).** The
private SpringSaLaD run "Copy of Simulation1" (model aaa-SpringSaLaD-transition-free-good, Application0, one trial),
opened 10 times on each path (alternating blocks of 5) with `vcell.desktop.dataV2.nonSpatial` off and on. Wall time
runs from the debug-bridge click to the results window shown.

| Path | wall p50 / p95 (n=10) | server per open (Loki) |
|---|---|---|
| RPC | 616 / 679 ms (min 413) | D7 `getLangevinBatchResultSet` 10 ms p50 (first, cold: 819 ms), `getODEData` 9.5, `getNFSimMolecularConfigurations` 7.5, D8 `getLangevinTrajectory` 11.5 ms |
| v2 | 420 / 454 ms | `info` 4 ms (`304`), `tables/{table}` 5 ms (16,408 B), `langevin-trajectory/site-ids` 4 ms, `langevin-trajectory` 4 ms (5,091 B) |

**D8: pass** (v2 faster at p50 and p95). **D7 was not exercised on v2.** `info` reports no batch for a single-trial
run, so v2 skips the batch read, while RPC calls D7 on every open. ~~D7 needs a multi-trial SpringSaLaD run: **pending**.~~

**D7 measured 2026-12-20 on dev 8.3.20.01: pass.**
- **Fixture:** the public BioModel Actin-SpringSaLaD-with-batch (333022409, owner schaff). It's a copy of M. Blinov's
  Actin-SpringSaLaD, with its SpringSaLaD application run as a batch. Simulation 333022406:0 lists all seven batch
  tables (`mean`, `min`, `max`, `std-dev`, `cluster-counts`, `cluster-mean`, `cluster-overall`) as well as `values`.
  The cluster tables came without any separate setting, because the actin filaments form clusters.
- **Method:** read signed out as the facade reads it: the info, then every batch table it lists, in parallel, as
  Arrow. 20 reads, one every 3 s. The script is `tools/desktop-soak/measure/langevin-batch.py`.
- **Budget:** RPC is gone (D-26), so it's absolute: about 1 s (lead architect, 2026-12-20, as for P2/P3).

| Read | first | warm p50 / p95 (n=19) |
|---|---|---|
| whole batch read (info + 7 tables) | 288 ms | 275 / 352 ms |
| each table (1.2-2.4 kB Arrow, gzip) | 138-146 ms | 139-143 / 150-227 ms |

None of the 160 requests was refused under the anonymous limits. A batch read costs 8 tokens, and one read every
3 s stays inside the burst bucket's refill.

**To re-run** (for example signed in, for D7/D8): the test is tagged `live-service` and skipped unless `VCELL_LIVE_SOAK_TEST=1` (or `-Dvcell.soak.live=true`) is set, so no CI group runs it. From the repository root, on JDK 17:

```bash
VCELL_LIVE_SOAK_TEST=1 VCELL_API_BASE_URL=https://vcell-dev.cam.uchc.edu VCELL_SOAK_REPS=20 \
VCELL_API_TOKEN='<Auth0 access token of a linked user>' \
VCELL_SOAK_ITEMS='ode:17178819:7:eungdamr:2267588:S,langevin:<simKey>:<job>:<owner>:<ownerKey>:S' \
mvn test -pl vcell-apiclient -am -Dtest=LiveThinV2SoakMeasurementTest -Dgroups=live-service -Dsurefire.failIfNoSpecifiedTests=false
```

Without `VCELL_API_TOKEN` it runs as this soak did: guest RPC, fetching the shared guest token at run time, and anonymous v2. With the token it calls every RPC counterpart, D7 and D8 included, as that user. Items are `kind:simulationKey:job:ownerName:ownerKey[:label]`, with kind `ode`, `nfsim`, `langevin`, `chombo` or `mb`. Nothing is stored. Server times are read from Loki afterwards, as above.

---

## 8. Build steps

Each is one PR; server first, desktop after a dev soak.

1. **Characterize.** Extend `DataServerAnswers` to D6, D7, D8, D25 with the new fixtures (§7.2); the payload harness;
   gated dev counts: rows × data columns of non-spatial tables, batch table sizes, trajectory and `.species` file
   sizes, how many results have `_hdf5` files. Recorded in §1.5 before step 3; they confirm or adjust NS-5's numbers (2²⁴ values per table, 256 MB per file).
2. **DTOs and mappers.** §3's records in vcell-api-dto; `NonSpatialTableMapper` (`ODESimData` ↔ table, Arrow and JSON),
   `NfsimSpeciesMapper`, the trajectory reader on the desktop side; `info.outputs` additions (§3.4); round-trip tests.
3. **Tables.** `GET {job}/tables/{table}` in `rest-data` over `DataSetControllerImpl`'s readers on the storage workers,
   bypassing the shared `Cachetable` (§5.2); reservations, limits, versions; §7.1-7.2 for tables; `data.nonspatial`;
   spec and the three clients regenerated, `mvn compile test-compile -pl vcell-rest -am`.
4. **Trajectory files and NFSim species.** The three remaining endpoints, `text/csv` compression, `file-max-bytes`;
   their tests.
   _Steps 2-4 built in #2483._ As built: `NonSpatialTableMapper`, `NfsimSpeciesMapper`, `LangevinTrajectoryMapper`
   (vcell-api-mapping); `NonSpatialReader` with `NonSpatialTablesResource`, `LangevinTrajectoryResource`,
   `NfsimSpeciesResource` (vcell-rest); `SimulationData.readODESimData` (D6's read without `_hdf5` and without the
   block cache) and `DataSetControllerImpl.readLangevinBatchTable` (D7's per-table read, which D7 now uses). **Defaults
   taken** (for the lead architect to confirm): every table's `modified` is the data file's time (RPC's `ODEDataInfo`
   for D6 and D7); `no-output` names the field `jobIndex`, `not-nonspatial` the field `table`; `langevinSiteIds` is
   reported independently, `site-ids` is `400 no-output` without a trajectory and `404` with one but no names; the
   client-side `formatID` is the compact one (no reader); a file endpoint returns `RestResponse<StreamingOutput>`
   (`ApiV2ArchitectureTest` allows it only for endpoints producing no JSON or Arrow); every read of a streamed file (open, each 64 KB chunk, close) runs on a storage worker with the request's share and, on secondary storage, a secondary permit (DM-9; #2483 review), only the writing on the request's thread; a table reserves 12 bytes a value at its bound before the
   parse, a species list 6 bytes a byte of its file.
5. **Dev deploy and soak**; §7.3's live measurement recorded here.
   _5a. Table cache (NS-7, decided 2026-12-09), built in the table-cache PR:_ `TableCache` and
   `ByteReservations`' retained bytes (§5.2, Caching); `NonSpatialTableCacheTest` (Fast) covers hits equal to a parse
   and to RPC on every fixture table in both forms, invalidation (file, `.functions`, task id), eviction by bytes,
   accounting (inside `inflight-bytes`, reads reclaim, a hit charged its response), single flight, and negative
   controls. Micro-measurement (a workstation, p50 to a usable Arrow body): a synthetic 18 MB IDA file keeping its last
   600 rows, parse 466 ms against 0.44 ms cached (about 1,000×); the largest committed fixture (the batch's 46 KB
   `std-dev` table) 1.6 ms against 0.56 ms. **Re-measure on dev** after the next dev release (§7.3's harness, the same
   public items): the 173 MB and 612 MB results' warm p50 should fall from about 4 s and 10.6 s to RPC's 0.2-0.5 s
   range.
6. **Desktop facade** (§6) and `ODEDataManager`-level equivalence; ships only within budget, and in the Jan 5, 2027 release only if it is ready before the release-candidate cut (about Dec 29), else in a patch (NS-6). Desktop help: a
   signed-out user can now open non-spatial public results.
   _Built in #2521 (2026-12-09)_: `SimulationDataV2Facade` sends D6, D7, D8 and D25 of a `VCSimulationDataIdentifier`
   to v2 behind `vcell.desktop.dataV2.nonSpatial` (default off; per-site installer gate #2522: dev and stage on,
   prod off until the release candidate). Tests: `SimulationDataV2FacadeNonSpatialTest` (fakes; the switch off sends
   all four to RPC; failures never go to RPC) and `DesktopNonSpatialFacadeEquivalenceTest` (@QuarkusTest: the facade
   over HTTP equals `DataServerImpl` on the ODE, IDA scan, NFSim and Langevin batch fixtures, signed in and signed out,
   per method and at the `ODEDataManager` level). **Still open before prod turns it on:** §7.3's signed-in D7/D8
   measurement on a private SpringSaLaD run (no public one exists), and NS-7's re-measurement of the large ODE re-reads.
   The desktop help already says signing in is needed only "where the VCell server requires it"; the 8.3 known issue
   stays until prod's gate is on.
7. **pyvcell** (its repository), if wanted: `get_nonspatial_table` with pyarrow.

The RPC handlers stay, wire-compatible, until telemetry shows no use (D-24, Phase 7).

---

## 9. Decisions (NS-1 to NS-6 decided 2026-12-06; NS-7, NS-8 2026-12-09)

| # | Question | Options | Recommendation (accepted) |
|---|---|---|---|
| NS-1 | Function columns on the wire | (a) expressions only, the client evaluates, as RPC; (b) expressions plus server-evaluated values as Arrow columns; (c) values only | **(a)**: same semantics and code path, bit-identical results, and the bytes stay within the 1.1 × RPC budget (RPC sends no values; function-heavy models could double the payload under (b)). (b) is additive later if pyvcell or a web client needs values without an evaluator |
| NS-2 | Shape of D7 | (a) one table endpoint, the facade GETs each table present (in parallel); (b) one aggregate batch response (multipart, or JSON under the cap) | **(a)**: one response type per endpoint (style §1.3), each table cacheable and capped on its own, the same reader and DTO as D6. Cost: up to 7 requests per batch open instead of 1 RPC, measured in §7.3 against the budget |
| NS-3 | Trajectory representation | (a) the viewer file and `SiteIDs.csv` as byte streams, parsed on the client; (b) a JSON DTO of `SpringSaladTrajectory`; (c) Arrow tables (sites, links) | **(a)**: thin v2's "files as byte streams", streamed without loading, the same parser as today, gzip removes the ASCII verbosity. (b) is several times the bytes with no gain; (c) is a new format, belongs to a hosted SpringSaLaD viewer if one is designed |
| NS-4 | `hdf5FileBytes` (multi-trial statistics) | (a) drop: the desktop's `ODESimData` has it `null`; (b) carry as a file endpoint `GET {job}/multi-trial-statistics` (`application/x-hdf5`) | **(a)**: its only reader is reached from commented-out code (§1.4), and RPC ships the whole file on every D6. Step 1 counts how many results have one; if a live use turns up, (b) is additive |
| NS-5 | Hard caps where RPC has none | (a) caps: tables at `field-max-values` (2²⁴ values), files at 256 MB, `413` pointing to the export; (b) no cap (parity) | **(a)**, with the numbers confirmed from step 1's counts before step 3: an uncapped read can exhaust `rest-data`'s memory, which D-20 and stage B exist to prevent. Signed-in users above a cap use the ASCII export; the anonymous gap above the 96 MB share is D20-6's, already accepted for fields |
| NS-6 | Release | (a) target the master-line release (server and desktop), without gating it; (b) the next release after it | **(a)**: it closes the one remaining gap against 8.1 guests (item 13) and removes the desktop's last RPC on every non-spatial open. If step 6 has not met the budget by the release cut, the release ships with AA-4's "Sign in to view results" for non-spatial results and this follows as a patch |
| NS-7 | Repeated reads of large ODE tables (dev soak miss 1, §7.3) | (a) a per-pod cache of parsed tables in `rest-data`, keyed by the table's version, inside the D-20 memory reservation; (b) accept: the desktop reads a table once per open | **(a)** (decided 2026-12-09): v2 was 21× RPC's p50 on re-reads of 173 MB and 612 MB `.ida` files; the shared `Cachetable` stays bypassed (§5.2) |
| NS-8 | Small absolute misses | (a) count every excess over RPC; (b) an excess under about 50 ms absolute at p50/p95 does not count | **(b)** (decided 2026-12-09): 7-35 ms on 100-300 ms reads is inside a shared site's noise; the 3D viewer data design takes the same wording |

_Decided 2026-12-06 (lead architect): NS-1: function columns go out as expressions only, and the client evaluates them, as RPC does (option a)._

_Decided 2026-12-06 (lead architect): NS-2: one table endpoint `.../tables/{name}`; the facade fetches the tables present in parallel (option a)._

_Decided 2026-12-06 (lead architect): NS-3: the trajectory viewer file and `SiteIDs.csv` are streamed as stored files, and the desktop parses them with today's parser (option a)._

_Decided 2026-12-06 (lead architect): NS-4: `hdf5FileBytes` is dropped (option a)._

_Decided 2026-12-06 (lead architect): NS-5: caps of 2^24 values per table and 256 MB per file, answering 413 with an export pointer. The numbers are confirmed or adjusted by the step 1 dev counts._

_Decided 2026-12-06 (lead architect): NS-6: aim for the Jan 5, 2027 release without holding it. If the desktop switch meets its dev budget before the release-candidate cut (about Dec 29), it ships; otherwise Jan 5 ships with "sign in to view" for non-spatial results, and a patch follows._

_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._

_Decided 2026-12-09 (lead architect): NS-7: build a per-pod cache of parsed tables in rest-data, keyed by the dataset version (the endpoints' version / ETag basis), bounded by the existing D-20 memory reservation. RPC and the shared `Cachetable` are unchanged._

_Decided 2026-12-09 (lead architect): NS-8: small and medium ODE tables 7-35 ms over RPC at p50/p95 are within budget; the budget wording in this design and the 3D viewer data design is amended so that misses under about 50 ms absolute do not count._

_Decided 2026-12-09 (lead architect): anonymous capacity (about 70 deliberate `503`s during parallel signed-out desktop bursts on dev) is left as it is and watched; revisit with real traffic after Jan 5, 2027 (anonymous-limits design §4.1.3)._

Defaults taken without a decision (overturnable): the `tables/{table}` URL and table ids, `not-nonspatial` / `no-output`
codes, no units, the facade answering `null` without a request from `info.outputs`, and the `500` for unparsable files.
