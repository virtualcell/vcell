# API v2: thin v2 for the 3D viewer's data (VTU, FEniCSx) (design)

_Amended 2026-12-12 (lead architect):_ the operations built here are transitional ([style guide §0](api-style-guide.md)): `getVtuVariables`, `getVtuMeshes`, `getVtuFieldValues`, the four FEniCSx bundle operations and
`getChomboMeshFile`.

Status: **proposed 2026-12-06, decided 2026-12-06** (lead architect: VD-1 to VD-5 as recommended, VD-6 decided against the recommendation: all seven VTU and bundle RPC methods and Chombo `getMesh` stay in the RPC wire-compatibility gate's live scope; §12). ~~Design only; nothing here is built.~~ _Built (updated 2026-12-16):_ the endpoints (#2484; `400 unsupported-format` for VTU of Chombo results in VCell's format, #2491), the desktop switch `vcell.desktop.dataV2.viewerData` (#2504; installer gate #2509: on for dev and stage, prod decided Dec 22–26), and the Chombo mesh read over v2 whatever that switch says (#2520).

It moves the desktop 3D field viewer's remaining RPC data paths to `/api/v2` as **thin v2**, as defined on
2026-12-06:

- one endpoint per remaining RPC server method, or per small family;
- the same semantics, calling the same server code in-process in `rest-data` (`VCELL_API_AREAS=data`);
- Java serialization replaced by explicit DTOs: JSON for small structures, Arrow for large numeric arrays, plain
  byte streams for files;
- v2 conventions: `AccessPolicy`, problem+json, the D-20 anonymous limits, size caps, gzip, `ETag` where natural,
  telemetry;
- the desktop switched behind its existing interfaces through a facade;
- no new resource model, no new features.

There is no RPC fallback ([D-25](api-v0-to-v1-migration-plan.md)). ~~Until the switch ships, these RPC paths stay
wire-compatible under `rpc-wire-compatibility.md`.~~
_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._

**Earlier decisions this supersedes for the desktop** (§11 lists each; amendment notes dated 2026-12-06 in each document point here): FM-8 and FM-9 in
[`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md) (FM below); HV-6, HV-7 and steps R4 and
R5 in [`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) (HV); DM-5 and Q-2 in
[`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) (DM). Those decisions deferred these paths
to a semantic redesign (an `unstructured` mesh kind, bundle-aware `info`, meshes built in memory). This design keeps
that redesign for the hosted viewer, and gives the desktop thin endpoints now, so the desktop can be RPC-free.

Abbreviations: DSI = `vcell-core/src/main/java/cbit/vcell/simdata/DataSetControllerImpl.java`, DSImpl = `…/simdata/DataServerImpl.java`,
LDSCM = `vcell-apiclient/src/main/java/org/vcell/api/messaging/LocalDataSetControllerMessaging.java`, Facade =
`…/messaging/SimulationDataV2Facade.java`, FVS = `vcell-client/src/main/java/org/vcell/client/viz/FieldViewerServer.java`,
DSBS = `vcell-core/src/main/java/org/vcell/solver/fenics/DataServerBundleStore.java`, FB = `…/solver/fenics/FenicsBundle.java`,
`{job}` = `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}`, `{fd}` = `/api/v2/data/field-data/{fieldDataId}`.
Inventory ids (D5, D9 …) are from [`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md). Line numbers are from
`master` at `a642696ab7`.

---

## 1. Scope

| In | RPC (inventory id) | Desktop caller |
|---|---|---|
| VTU (Chombo, MovingBoundary) | `getVtuVarInfos` (D23), `getEmptyVtuMeshFiles` (D21), `getVtuMeshData` (D22) | FVS only: :219, :937, :1076, :1156, :1266, :1781. `VtkManager` is dead (FM §1.2) |
| FEniCSx bundles | `getFenicsBundleFile` (D9), `getFenicsBundleFiles` (D12), `getFenicsBundleSamples` (D11), `getFenicsBundleLocatedSamples` (D10) | DSBS:53-80, created only by `ClientSimManager.java:1181` for cluster runs |
| Facade edge paths | `getMesh` for Chombo (D5, FM-8); `getSimDataBlock` (D15) and `getParticleDataBlock` (D13) when the Facade sends them to RPC | Facade:488-529, :686-734, :899-910 |

**Not in scope** (other groups own them; listed so the RPC-free goal stays visible):

- `getTimeSeriesValues` (D16). FVS still uses it for finite-volume probes and kymographs (FVS:326). It belongs to
  the time-series group ([`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md)).
- Line scans (D4), `doDataOperation` (D18), ODE, Langevin and NFSim results (D6-D8, D25), and export.
- Merged datasets (`MergedDataInfo`, DM-16) and `VCSimulationDataIdentifierOldStyle`. The Facade keeps them on RPC
  for every method (Facade:279-292). Owner: a comparison-dataset design (DM-16). See §10.

## 2. Today's code paths

**Desktop.** FVS reads everything through the window's `VCDataManager`, which goes to `DataSetController` (LDSCM
remotely, `LocalDataSetControllerProvider` for local runs). LDSCM's VTU and bundle methods are plain RPC
pass-throughs (LDSCM:317-370, :539-590). Only D1-D3, D5, D13-D15 and D24 go through the Facade (LDSCM:166-595).

- **VTU family detection** comes from the mesh class `getMesh` returns: `CartesianMeshMovingBoundary` gives a mesh
  per time, `CartesianMeshChombo` one static mesh (FVS:205-214). So a Chombo run needs the D5 **Chombo** mesh before
  any VTU call. It also needs it to turn the Chombo VTU's doubled-index coordinates into microns
  (`chomboToPhysical`, FVS:960-973).
- **D23** is called once per dataset with an empty `OutputContext` (FVS:216-223). **D21** is called per (dataset,
  time index), and the VTU bytes are parsed in Java (`VtuGridParser`, FVS:929-951). **D22** is called once per
  field, and once per saved time in `/timeseries`, `/stats` and `/kymograph` (FVS:1076, :1156, :1266, :1781). It
  always gets an empty `OutputContext` and a `VtuVarInfo` taken from D23's answer.
- **FEniCSx.** DSBS implements `BundleStore` (`BundleStore.java`) over D9-D12. It is wrapped in
  `BundleStore.cached` (512 MB LRU of immutable files; `.zattrs` and absent files are always re-read). It batches
  file reads in calls of 64 paths (DSBS:27, :98-131). Samples and located samples are sent in calls of at most 1,000
  rows, and each call answers a **prefix** of its rows; DSBS loops for the rest (DSBS:141-270). If a samples or
  located call fails, DSBS falls back to reading whole rows through file reads (DSBS:155-166, :225-234). That fallback stays
  inside the same API, so D-25 allows it.

**Server.** DSImpl checks read access, then picks the family (`isComsol` / `isChombo` / `isMovingBoundary` / else
finite volume) and delegates to DSI (DSImpl:502-565 for VTU, :210-251 for bundles).

- **VTU writes into storage.** D21 writes the `.vtu` and an index file into the destination directory when they are
  missing, then reads them back. D22 reads that index file, and writes the mesh first if the index is missing. For
  Chombo see `ChomboVtkFileWriter.java:139-141, 318-343`; for MovingBoundary `MovingBoundaryVtkFileWriter.java:134-166`.
  DSI passes either the owner's primary user directory or the primary root (DSI:3996-4035, :4066-4116, :4118-4121;
  the mismatch is FM §1.5). Chombo and MovingBoundary VTU are written **in Java**
  (`org/vcell/vis/vtk/VtkService.java:42, 79, 126`). Only finite volume and COMSOL need Python VTK. Chombo cluster
  runs had their VTU pre-generated into storage after the run (`VtkMeshGenerator` from `HtcSimulationWorker.java:376`
  when `isVtkUser()`, which means a Chombo spec, `SolverTaskDescription.java:1601`). MovingBoundary VTU is written on
  first view.
- **D23** computes from the mesh or the t=0 dataset. **D22** reads a block (`getSimDataBlock` for MovingBoundary and
  finite volume) or the Chombo dataset, then reorders it through the index file (DSI:4066-4134).
- **Bundles.** `getFenicsBundleFile` looks in the primary root, then the secondary root, for `SimID_<key>_<job>_.fenics`.
  The path is confined to the bundle (no `..`, no symlink escapes). An absent file returns `null`, which is normal
  while the solver runs. A present file is read whole with `readAllBytes` and has **no size cap** (DSI:2664-2700).
  D12 accepts at most 256 paths and stops once the reply holds 8 MB, so it answers a prefix (DSI:2548-2585). D11 is
  `FB.gather`: at most 2²⁰ values per reply, 16 arrays, 65,536 indices and 1,000 rows, answered as a prefix
  (FB:509-530, DSI:2595-2620). D10 is `FB.locate`: at most 4,096 points and 2²⁴ units of work, about 0.9 s in 2D and
  1.8 s in 3D, also a prefix (FB:623-640, DSI:2631-2642). Every budget is already a DSI overload parameter.

**Wire classes** (Java serialization today): `VtuFileContainer` is a list of (domain, time, `byte[]`)
(`org/vcell/vis/io/VtuFileContainer.java`). `VtuVarInfo` holds name, display name, domain, `VariableDomain`,
expression, cell or point, and a mesh-variable flag. `FenicsSamples` holds rows, `values[a][r][i]` and
`written[a][r]`. `FenicsLocatedSamples` holds ten ragged arrays (`FenicsLocatedSamples.java`). `CartesianMeshChombo`
has its own compressed form with 12 fields: vertices, segments or a surface-triangle map, slice views and metrics
(`solvers/CartesianMeshChombo.java:583-636`). vcell-rest's v2 controller is a `DataSetControllerImpl` with
block caching off (`vcell-rest/…/v2/data/SimulationStorage.java:85-86`).

## 3. Payload sizes

Measured on repository fixtures, except where marked as an estimate.

| Item | Fixture (measured) | Worst case (estimated from code) |
|---|---|---|
| D21 Chombo | `chombo/104116603` 3D 8³: 226,806 B of VTU for 2 domains; RPC 40,387 B; 57 ms server (FM §1.4) | roughly 100 B per AMR cell; 10⁶ cells is about 100 MB. Retired solver, stored results only |
| D21 MovingBoundary, per time | `mb/1737498523` 2D 12×12: 7,178 B; RPC 2,342 B | 200×200 2D is about 6 MB per time before gzip (VTU XML compresses to roughly 20 %) |
| D22 | 8 B per VTU cell: 4 KB (Chombo 8³), 1.2 KB (MovingBoundary) | 8 MB at 10⁶ cells |
| D23 | under 2 KB | under 50 KB |
| D9 bundle files | six fixtures (`vcell-client/src/test/resources/org/vcell/client/viz/*.fenics`): 19-100 files, 53-236 KB total; meshes 31-58 KB per domain; chunks 41-50 B median, 3.3 KB for `moving_translate`'s ALE coordinates | 3D P1 with 2×10⁵ vertices: mesh VTU about 270 B per vertex, so about 54 MB; one field row 1.6 MB raw; one ALE coordinates row 4.8 MB. A per-file cap is new (§6) |
| D12 | at most 8 MB per reply, 256 paths | the same |
| D11, D10 | at most 2²⁰ values (8 MB) per reply | the same |
| D5 Chombo mesh | RPC 19,325 B for 8³ (FM §1.4) | proportional to membrane elements and surface triangles |

Fixture data is small. Step 1 (§9) records the real sizes on dev: Chombo, MovingBoundary and FEniCSx datasets,
public and private, with their largest meshes.

## 4. Endpoints

All are in the data area (`rest-data`) with tag **Simulation data**, DTOs in `org.vcell.api.dto.data` and mappers
in `org.vcell.api.mapping.data`. Each family gets a capabilities feature group (`data.vtu`, `data.fenics-bundle`)
for pyvcell and the hosted viewer. The desktop does not check feature groups (D-25).

| # | RPC | Method and path | operationId | Request | Response |
|---|---|---|---|---|---|
| V1 | D23 `getVtuVarInfos(oc, id)` | `GET {job}/vtu/variables` | `getVtuVariables` | none | JSON `VtuVariables` |
| V2 | D21 `getEmptyVtuMeshFiles(id, timeIndex)` | `GET {job}/vtu/meshes?timeIndex=` | `getVtuMeshes` | `timeIndex` | Arrow `VtuMeshes` table |
| V3 | D22 `getVtuMeshData(oc, id, var, time)` | `GET {job}/vtu/field-values?variable=&domain=&timeIndex=` | `getVtuFieldValues` | variable, domain, `timeIndex` | Arrow float64 field (JSON under the cap) |
| B1 | D9 `getFenicsBundleFile(id, path)` | `GET {job}/fenics-bundle/file?path=` | `getFenicsBundleFile` | `path` | the file's bytes |
| B2 | D12 `getFenicsBundleFiles(id, paths)` | `POST {job}/fenics-bundle/files/query` | `queryFenicsBundleFiles` | JSON `FenicsBundleFilesQuery` | Arrow `FenicsBundleFiles` table |
| B3 | D11 `getFenicsBundleSamples(…)` | `POST {job}/fenics-bundle/samples/query` | `queryFenicsBundleSamples` | JSON `FenicsSamplesQuery` | Arrow `FenicsSamples` (JSON under the cap) |
| B4 | D10 `getFenicsBundleLocatedSamples(…)` | `POST {job}/fenics-bundle/located-samples/query` | `queryFenicsBundleLocatedSamples` | JSON `FenicsLocatedSamplesQuery` | JSON `FenicsLocatedSamples` |
| M1 | D5 `getMesh` for Chombo (FM-8) | `GET {job}/meshes/{meshId}/chombo-file` (per VD-4) | `getChomboMeshFile` | none | `application/x-hdf5`, the `.mesh.hdf5` bytes |
| E1 | D15, post-processing variables | `GET {job}/field-values` (#7), with its `400 unsupported-variable` lifted for kind `post-processing` (per VD-5) | existing | existing | existing |
| E2 | D15, field data `OutputContext` functions | `POST {fd}/field-values/query` | `queryFieldDataFieldValues` | #8's `FieldValuesQuery` | #8's response |

Notes:

- **Time is a `timeIndex`** into `info.times` (FM-4). The Facade maps the desktop's `double` with `Double.equals`, as
  it already does (Facade §6.1 "Time"). RPC D22 matches times by exact `==` on `getDataSetTimes` (DSI:4069-4078),
  so the two are equivalent. A Chombo `timeIndex` other than 0 is `400 out-of-range`; today it is RPC's
  `RuntimeException` (DSI:3998-4000).
- **V1 and V3 take no `OutputContext`.** The only live caller sends an empty one (FVS:219, :1076). The server looks
  up the `VtuVarInfo` itself, by `(variable, domain)`, in its own D23 answer, and never accepts an expression from
  the client. RPC trusted the client's `VtuVarInfo.functionExpression`, and Chombo evaluates it
  (`ChomboVtkFileWriter.evaluateFunction`). The Facade refuses a non-empty `OutputContext` with a
  `DataAccessException` before sending any request. No caller sends one.
- **Functions on VTU meshes** (added 2026-12-09). Chombo evaluates a volume function per VTU cell
  (`ChomboVtkFileWriter.evaluateFunction`) as the cartesian path does on a Chombo mesh: a variable stored in the cell's
  domain is its value, `x`/`y`/`z` the cell centre on its level (`origin + (i + ½)·extent/N`), `t` the time, a variable
  stored only in another domain NaN; functions of functions are substituted first (`DataSetControllerImpl`). Until
  then every name was looked up as a variable of the cell's domain, so every function of `x` or of another domain's
  variable was a `500` (dev, a two-domain run, 8.3.9.01). What the writers do not evaluate throws
  `VtuFunctionNotEvaluatedException`, which V3 answers `400 validation-failed`, code `unsupported-variable`, with the
  reason in the detail: a function calling `vcRegionVolume`, `vcRegionArea` or a field, a name that is no variable of
  the results, and a Chombo membrane function (RPC answered all zeros). RPC keeps the message. A moving boundary lists
  its functions without an expression and evaluates them on its mesh (`getSimDataBlock`); its membrane variables have
  no VTU values, now answered `null` (`400`) without evaluating them, where `normalX()` functions failed (`500`).
  Chombo's D23 still lists only functions without a domain (a domain-scoped function's domain, `subdomain1`, never
  equals the VTU domain name, `subdomain1.vol0`); not changed here.
- **Finite volume and COMSOL VTU are refused** with `400 validation-failed`, code `unsupported-format`. Finite volume
  VTU needs Python, and no live caller reads it: FVS builds finite-volume grids from #4-#6. COMSOL is dead
  (FM §1.3).
- **Chombo results saved only in VCell's format have no VTU meshes** (added 2026-12-07). The VTU paths read Chombo's
  own per-time HDF5 files, which a run writes only when its solver options select the 'Chombo' data format (or it
  runs in parallel); otherwise RPC's `SimulationData.getChomboFiles` throws a `RuntimeException`, which v2 answered as
  `500` (86 of 93 public Chombo results on dev, 8.3.7.17). `info.outputs.vtu` says whether a dataset has VTU meshes
  (read from the run's `.simtask.xml`, the same test `getChomboFiles` applies), and every VTU endpoint refuses a
  dataset without them with `400 unsupported-format` before any VTU read. Their field values and Chombo mesh file (M1) are
  still served. RPC is unchanged.
- **POST is justified by style §1.2 condition 1.** B2 takes up to 256 paths, B3 up to 65,536 indices, B4 up to
  4,096 points. All three are safe and side-effect free, and each spec description says so.
- **Bundle paths are a query parameter** (`?path=cyto/u/3.0`), not a path segment. That keeps `/`, `.zattrs` and
  dot segments out of ingress normalization. The server applies `BundleStore.checkRelativePath` and DSI's
  containment checks unchanged.

## 5. DTOs and media types

| DTO | Form | Fields (and how it maps back to the RPC class) |
|---|---|---|
| `VtuVariables` | JSON `{variables: [VtuVariable]}` | `VtuVariable {name, displayName, domain, domainKind (volume, membrane, contour, nonspatial, point, post-processing, undetermined), location (cell, point), expression (nullable), meshVariable}`. One-to-one with `VtuVarInfo`; `undetermined` is sent for `VARIABLEDOMAIN_UNKNOWN`; enum values a client does not know map to `UNKNOWN`, which the server never sends (style §6.1; `VtuDomainKind`) |
| `VtuMeshes` | Arrow IPC (`application/vnd.apache.arrow.stream`): one row per domain, `domain` utf8, `time` float64, `content` binary | metadata `vcell.timeIndex`, `vcell.meshVersion`, `vcell.rowCount`. Maps back to `VtuFileContainer` in row order. The VTU bytes are unchanged |
| V3 field | Arrow: a single float64 column `value`, as #7 (FM §2.3: row count, batches of at most 1 M) | metadata `vcell.variable`, `vcell.domain`, `vcell.timeIndex`, `vcell.time`, `vcell.valuesVersion`. A Chombo sentinel is **missing**, as in #7 (style §2.3 rule 3); the Facade fills it back with what RPC returned (`fillFor`), proven by the equality test (§8) |
| B1 file | raw bytes. `.vtu` is served as `application/xml`; `.zattrs`, `.zarray`, `.zgroup` as `application/json`; anything else as `application/octet-stream` | the media type only drives gzip (§6). Chunks are already zlib, so they are sent as they are. Absent file: `404` (RPC: `null`) |
| `FenicsBundleFilesQuery` / `FenicsBundleFiles` | JSON `{paths: [string]}` (1-256) / Arrow, one row per **answered** path, in request order: `path` utf8, `content` binary, nullable (null means absent) | `byte[][]`, a prefix of at most 8 MB, as DSI:2565-2585 |
| `FenicsSamplesQuery` / `FenicsSamples` | JSON `{arrays, indices, rows}` / Arrow, one row per (array, answered row): `array` int32 (index into `arrays`), `row` int32, `written` bool, `values` fixed-size list of float64 (length = `indices`) | `FenicsSamples(rows, values[a][r][i], written[a][r])`. JSON form: `{rows, values, written}`, with `Float64` strings for non-finite values |
| `FenicsLocatedSamplesQuery` / `FenicsLocatedSamples` | JSON `{meshPath, coordsPath, arrays, points (flat x,y,z), snap, rows}` / JSON with the ten fields under the RPC class's names; `snapped[r]` nullable; values as `Float64` | one-to-one |
| Chombo mesh (M1) | raw `.mesh.hdf5` bytes (VD-4) | the desktop reads it with the server's own reader, `CartesianMeshChombo.readMeshFile` (jhdf is already in vcell-core) |

- **Prefix replies keep their meaning.** B2, B3 and B4 answer the longest prefix within a budget, and the client
  asks again, as DSBS already does. The **JSON** form of B3 and B4 uses a budget of `json-max-values` (100,000; FM-2)
  values. The Arrow form of B3 uses RPC's 2²⁰. So the JSON form never needs a `413`; it takes more round trips.
  B4 is JSON only. Its replies hold located vertices, not whole rows, so they are small. If step 9's measurement
  misses the byte budget, an Arrow form is added later (additive).
- **Every Arrow reader checks `vcell.rowCount`** through `ArrowStream.read` (FM §2.3). `binary` and fixed-size-list
  columns are standard Arrow (Java `VarBinaryVector` / `FixedSizeListVector`, pyarrow, apache-arrow JS).

## 6. Access, limits, streaming

**Access.** The resolution is the same as for #3-#9 (DM §2.7, FM §4.1): validate, simulation row,
`AccessPolicy.canReadResults` (owner, group member through a linking document, a public version including a
same-owner child per DM-3, admin per DM-14), job index, data simulation, the latest job row with `hasData`, else
`404 no-results` (DM-7). All of it happens before any storage read. An unlinked login reads as anonymous (DM-15).
Anonymous callers read public results when `vcell.api.data.anonymous` is on (DM-22). These endpoints are for
simulation results only, so none exists under `{fd}` except E2.

- **This widens anonymous access.** The 8.1 guest allowlist has none of D9-D12 or D21-D23 (inventory §2.3;
  `RpcRestlet`). Under v2, anonymous callers can view public Chombo, MovingBoundary and FEniCSx results. This follows
  DM-22 and FM §4.1's precedent for D13.
- `AccessPolicy` replaces `DataServerImpl.checkReadAccess` (style §10.2), as it did for #3-#9.

**Storage writes (VD-1).** `rest-data` mounts storage **read-only** (DM-18 stage B). V2 and V3 call the same DSI
methods. DSI gets one new setting, `vtuOutputRoot`, which the six VTU call sites use in place of the primary user
directory or primary root (DSI:3996-4035, :4066-4116). This is the same kind of seam as the constructor flag that
turns block caching off (FM-13). In `rest-data` it points to a pod-local scratch directory
(`vcell.api.data.vtu-scratch-dir`, an `emptyDir` with a `sizeLimit`). Files go in a subdirectory keyed by
`(owner, simulation, job, resultsVersion)`, so a re-run never meets a stale mesh. Generation is single-flight per
(dataset, time index) and writes to a temporary directory that is renamed into place, so two requests never race.
A sweeper keeps the directory under `vcell.api.data.vtu-scratch-bytes` (default 2 GiB), least recently used first.
The legacy `data` service is unchanged.

**Limits** (existing settings unless marked new):

| Endpoint | Before the read | Reservation and caps |
|---|---|---|
| V1 | none | small; no reservation |
| V2 | **new** `vtu-max-bytes` (128 MB; the same 2²⁴×8 as `field-max-values`): over it is `413 too-large`, checked when the VTU is written, before it is sent | the container's bytes are reserved in `inflight-bytes` |
| V3 | `field-max-values` on the VTU cell count | `8 × values`, as #7 |
| B1 | **new** `bundle-file-max-bytes` (128 MB), checked against `stat` before the read | the file's size is reserved, **streamed** from disk. Step 3 extracts DSI's path resolution (DSI:2664-2700) into `resolveFenicsBundleFile`, with the same rules, so the file need not be held as a `byte[]` |
| B2 | at most 256 paths (`400 too-many`), as RPC | 8 MB reply budget; reserved |
| B3 | FB's limits: 16 arrays, 65,536 indices, 1,000 rows (`400 too-many`) | `8 × (values decoded)`; reply budget as in §5 |
| B4 | 4,096 points, 16 arrays, `FB.MAX_LOCATE_WORK` | as B3. The work budget bounds a worker to about 1.8 s |
| M1 | `stat` against `bundle-file-max-bytes` | streamed |

- Everything runs on the data storage workers (DM-9): a 30 s timeout, `503` + `Retry-After` when busy. A read the
  request gave up on is not interrupted. For V2 the write into scratch finishes anyway, so the client's retry hits
  the cache.
- **Anonymous** reads take the D-20 shares (`anonymous-workers` 4, `anonymous-inflight-bytes` 96 MB). A read larger
  than its share is `413 too-large` with "sign in to read results this large" (D20-6). A 54 MB 3D FEniCSx mesh fits.
- Write deadlines (`write-timeout` 5 min, `unwritten-timeout`) apply to every streamed body, as FM §4.3.
- **gzip:** `application/xml` is already in `quarkus.http.compress-media-types`
  (`vcell-rest/src/main/resources/application.properties:54`). `text/xml` is listed; `application/xml` must be
  added. Arrow and JSON are listed already. `application/octet-stream` and `application/x-hdf5` are left out
  (zlib chunks and HDF5).

**D-20 weights.** Use the existing rule with no new route weights: 1 token per request, plus 1 token per 8 MB
reserved (D20-5). For B3 and B4 the reservation counts the values **decoded** (rows × row length × arrays), not
only the values sent, so heavy samples cost more. A FEniCSx open costs about 5-10 requests (manifest, meshes,
first rows). A MovingBoundary scrub costs 2 requests per time (mesh and field).

**B4's mesh cache** (added 2026-12-09 after the FEniCSx dev soak). The soak (3D moving run 326268289:0, 23,205
tetrahedra, 64 points × 2 rows, 20 reps) found B4 at p50 96 / p95 185 ms against RPC D10's 56 / 92 ms, the one
FEniCSx read slower on v2. Both run the same `FenicsBundle.locate`; measured in the pods with the same JVM and files,
it takes 26-29 ms in each, 11 ms of it the DOM parse of the segment's 1.4 MB VTU mesh, which also makes about 10 MB
of the request's 18 MB of garbage. rest-data's JVM runs ParallelGC with `MaxHeapFreeRatio=20` (the image's
`run-java` defaults), so its heap stays near its live set (50 MB committed on dev) and that garbage is collected
during the request, full collections included (43 of them, 39 ms on average, in its first 21 hours); the data
service's JVM has none of those flags and an 8 GB limit. So B4 keeps parsed meshes for re-reads
(`vcell.api.data.mesh-cache-bytes`, 64 MB, `FenicsBundleReader`), keyed by the mesh file's version (path and `stat`,
read before and after the parse), least recently used evicted, its bytes retained from `inflight-bytes` and given
back to reads like the non-spatial table cache's (one reclaimer per cache). A missing or unreadable mesh is not
cached and fails as before; the answer is the grid RPC parses from the same bytes. RPC is unchanged. What remains
per request is the per-row work (positions decoded, a cell locator built on each row's moved mesh).

## 7. Errors and caching

**Problems** (catalogue unchanged except one new `validation-failed` code):

| Case | Answer |
|---|---|
| missing or empty `timeIndex`, `variable`, `domain`, `path`; a repeated parameter | `400 validation-failed`, `required` / `invalid-value` (FM §2.6 rules) |
| `timeIndex` not in `info.times`; Chombo `timeIndex` > 0 | `400`, `out-of-range` |
| `(variable, domain)` not in V1's answer | `400`, `unknown-name` |
| VTU on finite volume, COMSOL, non-spatial or FEniCSx results, or on Chombo results saved only in VCell's format (`info.outputs.vtu` false); bundle endpoints on results without a bundle directory | `400`, **`unsupported-format`** (new code) |
| a bundle path that fails `checkRelativePath`, escapes the bundle, or is not a regular file | `400`, `invalid-value` (RPC: `DataAccessException`) |
| over FB's or B2's count limits; a non-finite number in `points` (style §2.3 rule 5) | `400`, `too-many` / `invalid-value` |
| an absent bundle file (a chunk not yet written) | `404 not-found`, logged at debug; the client reads it as `null` |
| no job row or no `hasData` | `404 no-results` |
| over a size cap | `413 too-large`; a query body over 1 MB `413 request-too-large` (field `body`, code `too-many`), and one row of B3's JSON form or of B4's located samples over `json-max-values` `413 too-large` (_2026-12-10, lead architect, CD-30 with CD-106; they were `400 too-many` and `400 invalid-value`_) |
| busy; anonymous limits | `503` + `Retry-After`; `429 too-many-requests` |
| a VTU generation or HDF5 read that throws | `500 internal-error`, logged with the dataset; never a partial body |

**Caching.** `Cache-Control: private, no-cache` and `Vary: Accept, Accept-Encoding` on every response (DM-13), so
revalidation re-checks access.

- `ETag` on the `GET`s: V1 from `resultsVersion`; V2 from `meshVersion` (the fingerprint of the Chombo
  `.mesh.hdf5` or the MovingBoundary `.h5`, plus `timeIndex` and a generator constant); V3 as #7's `valuesVersion`
  (FM §5.2); B1 and M1 from (path, size, mtime). For B1 that makes each written chunk effectively immutable, while
  `.zattrs` changes as a run writes.
- `POST` responses carry no `ETag` (as #8). The desktop's `BundleStore.cached` already keeps immutable files and
  sampled rows client-side, and stays.
- The Facade keeps V2 meshes per (dataset, time index, `meshVersion`) inside the existing 32 MB mesh budget, and V3
  fields in its 32 MB field LRU (FM §5.3). VTU grids parsed by FVS keep their own cache (FVS:927).

**Telemetry.** One structured log line per request (style §7.1): route, caller class, status, bytes, ms, and for V2
whether the mesh was generated or taken from scratch. Metrics are labelled by route. On the desktop,
`vcell.desktop.dataV2.timing` covers the new calls. FVS's `StageTimer` gains stages on the VTU and bundle routes
for §9's measurement.

## 8. The desktop switch and tests

**Facade.** LDSCM's seven methods (VTU 539-590, bundles 317-370) and its `getMesh` for Chombo go to the Facade, like
the eight methods already there. `VCDataManager`, `DataServerBundleStore`, `BundleStore.cached`, FVS and
`ClientSimManager` stay unchanged. The mappers rebuild the RPC classes (`VtuVarInfo[]`, `VtuFileContainer`,
`double[]`, `byte[]`, `byte[][]`, `FenicsSamples`, `FenicsLocatedSamples`, `CartesianMeshChombo`). The D-25 rules
apply: no RPC fallback, no capability check. Failures become `DataAccessException` with the problem's text; `404`
on B1 becomes `null`. DSBS's "No such method" handling never triggers on v2 and is left as is.
`vcell.desktop.dataV2=false` sends these calls to RPC for the A/B measurement only, as today.
`LocalDataSetControllerProvider` (local runs) is untouched.

_Amended 2026-12-09 (step 10, built at the lead architect's request before step 9's signed-in re-run): the switch
ships behind its own group switch, `vcell.desktop.dataV2.viewerData`, **default false** (RPC), read on each call, so it
can be turned on per site or per user without the other groups (guardrail 3). `vcell.desktop.dataV2=false` still turns
it off too. Built as written above, with three details: B3 is read as Arrow (RPC's 2²⁰ budget; JSON's is 100,000); a
B1 `404 not-found` is confirmed with a one-path B2 (a null row is an absent file, RPC's `null`; a `404` is the
simulation), since `info` has no FEniCSx format to confirm readability with; and `400 unsupported-format` or
`404 no-results` on B1 and B2 is RPC's `null` (no bundle yet). Not built in this step: the facade's VTU mesh and field
caches (FVS keeps its own grid cache; RPC had none), E1 and E2, and FVS `StageTimer` stages._

_Amended 2026-12-09 (lead architect): Chombo's D5 (M1) is taken out of the group switch._ The facade reads a Chombo
mesh over M1 whenever `vcell.desktop.dataV2` is on, whatever `vcell.desktop.dataV2.viewerData` says (field data stays
on RPC; M1 serves simulations only). The mesh is also what the 2D viewer needs to open Chombo results, so a desktop
that is not signed in can open public Chombo results there even with the group switch off in prod's installers, as
8.1's guests could over RPC. The group switch governs D9-D12 and D21-D23 only.

**Tests** (style §3):

1. **Every endpoint** (`@QuarkusTest`, fixtures). Access matrix: owner, shared, public signed out, private signed
   out (`404`), unlinked login, admin, anonymous switch off (`401`). `no-results`. Every problem code in §7. `304` on
   `If-None-Match`. JSON and Arrow negotiation. Row-count check against a truncated stream. Size caps with small test
   settings. The area gate: a core-only pod answers `404`.
2. **Equality with RPC on fixtures.** For each family, call the endpoint and map the answer back, then call
   DSImpl's RPC method in-process on the same fixture, and require equality:
   - V2: byte-identical VTU per domain, Chombo (`chombo/104116603`) and every MovingBoundary time index
     (`mb/1737498523`);
   - V3: bit-identical `double[]` for every variable D23 lists, including NaN positions. Functions that fail on RPC
     must fail on v2 (the MovingBoundary functions of FM §1.4);
   - V1: equal `VtuVarInfo`s;
   - B1-B4: equal bytes and deep-equal `FenicsSamples` / `FenicsLocatedSamples`, on all six bundle fixtures,
     including prefix replies at reduced budgets and a running bundle (missing chunks);
   - M1: `CartesianMeshChombo.compareEqual` against the RPC mesh.

   The recorded answers of FM step 1 (`DataServerAnswers` / `FieldAnswers`, which already cover D21-D23) are
   extended to D9-D12.
3. **Read-only storage.** The fixture roots are made unwritable. V2 and V3 must succeed, write only into the scratch
   directory, and leave storage byte-identical. Negative control: with `vtuOutputRoot` unset, the same request must
   fail.
4. **Desktop.** Facade unit tests with a stubbed client: mapping, `404 → null`, refusal of a non-empty
   `OutputContext`, failure text. FVS route tests through `FieldViewerFixtureServer` with the Facade on: the VTU
   and bundle answers must equal the RPC-backed ones.
5. **Contract.** Spectral, oasdiff (additive), the three regenerated clients, and
   `mvn compile test-compile -pl vcell-rest -am`.

## 9. Build steps

Server first. Each step is one PR unless noted.

1. **Characterize.** Extend the recorded RPC answers to D9-D12 on the six bundles. Gated, read-only dev counts:
   Chombo, MovingBoundary and FEniCSx datasets (public and private), largest VTU, mesh and bundle file sizes,
   whether Chombo VTU already exists in storage, and how many results have post-processing or contour variables
   (for VD-4 and VD-5).
2. **DSI seam.** `vtuOutputRoot` and `resolveFenicsBundleFile`. Equality of VTU generated into scratch against
   storage. The read-only test (§8 item 3).
3. **DTOs and mappers** (vcell-api-dto, vcell-api-mapping) for §5, with round-trip unit tests.
4. **VTU endpoints** V1-V3, `data.vtu`, the scratch sweeper. Tests §8 items 1-3.
5. **Bundle endpoints** B1-B4, `data.fenics-bundle`. Tests §8 items 1-2.
6. **Edge paths** M1, E1, E2 as decided (VD-4, VD-5): M1 refuses cleanly if step 1 finds no readable Chombo results; E1 lifts the post-processing refusal and serves the variables as stored if step 1 finds any, otherwise refuses cleanly.
7. **Clients and contract.** Regenerate the three clients and compile downstream. Update the manifest's "v2
   operations that replace v0 or RPC" table and the inventory rows.
8. **Dev deployment.** vcell-fluxcd: the scratch `emptyDir` and the two new settings on `rest-data` (dev overlay).
   Release to dev.
9. **Measure on dev before the switch** (FM §7.4 method). A gated live test from a workstation: for a sample of
   public Chombo, MovingBoundary and FEniCSx simulations (the largest from step 1, plus typical ones), read each
   call both ways, 20 times, cold and warm. Record bytes on the wire, wall time to the usable Java object, and
   server time; assert equality on live data. Then run the desktop path through the debug bridge with
   `vcell.desktop.dataV2` on and off. **Budget:** v2 p50 and p95 ≤ RPC's, and v2 bytes ≤ 1.1 × RPC's, per size
   class. A miss blocks step 10 and goes to the lead architect with the numbers. _Amended 2026-12-09 (lead
   architect), as the non-spatial design's NS-8:_ a time excess under about 50 ms absolute at p50 or p95 does not
   count as a miss. _Exception (2026-12-09, lead architect):_ M1's bytes (§9.1, miss 1) are accepted.
10. **Desktop switch.** The Facade for the seven methods plus M1, E1, E2. Tests §8 item 4. Ships only after step 9
    meets the budget. _Amended 2026-12-09 (lead architect):_ M1 is outside the group switch (§8); it goes over v2
    whenever `vcell.desktop.dataV2` is on.
11. **Wire scope unchanged (VD-6).** `docs/rpc-wire-compatibility.md` and `RpcWireConfig` are **not** edited: D5 (Chombo `getMesh`), D9-D12 and D21-D23 stay in the gate's live scope after the desktop switch. Update plan Phase 6 status. The dated amendment notes on FM-8, FM-9, HV-6, HV-7, DM-5 and the plan's D-7 note (as superseded for the desktop) are already recorded with this design.
    _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has
    no switch; v2 on every site._

### 9.1 Step 9 dev soak (2026-12-07, dev 8.3.7.17)

Run the same way, the same day, as the non-spatial soak ([`api-v2-nonspatial-results-design.md`](api-v2-nonspatial-results-design.md) §7.3): from a workstation, one request at a time at about 2 a second, 20 reps, public data only. RPC was called as the shared guest account and v2 anonymously. **The guest allowlist covers only D5 here** (`getMesh`); RPC refuses D9-D12 and D21-D23 to the guest. So the VTU endpoints were measured on v2 alone. Their RPC baselines are the repository-fixture numbers of §3 and FM §1.4.

**Datasets.** They come from the 2026-12-05 read-only probe of public storage. Chombo: 93 public results have a `.mesh.hdf5`, but **only 7 answer `vtu/variables`**. The other 86 were run with VCell, not Chombo, output; see miss 3. Typical: 113755016:0 (1.4 MB data). Largest: 103522094:0 (14.5 MB). MovingBoundary: 4 public results. Typical: 165035137:0 (17 MB `.h5`, 4 times). Largest: 241783082:0 (148 MB `.h5`, 51 times). **FEniCSx: none public** (no public result written after 2026-11-18, and no bundle among them), so **B1-B4 were not measured**. rest-data runs one replica on dev, so cold and warm refer to one scratch directory. Cold scratch for meshes is the first read of distinct time indices: 1-20 on the large MovingBoundary result, all 3 on the typical one, and time 0 once for Chombo. Warm is time 0 after two priming reads. Field values: cold at time indices not yet read (MovingBoundary 21-40; Chombo 0-10, whose index file the mesh read already wrote), warm at the last time.

| dataset | item | path | first / p50 / p95 ms | bytes (median) | server p50 / p95 ms | budget |
|---|---|---|---|---|---|---|
| 113755016:0 Chombo S | D5 Chombo mesh | RPC `getMesh` | 245 / 71 / 130 | 9,500 | 0 / 43 | |
| | M1 `chombo-file` | v2 (not gzipped) | 109 / 88 / 116 | 28,360 (**2.99×**) | 4 / 5 | **miss** (p50 +17 ms; bytes) |
| 103522094:0 Chombo L | D5 Chombo mesh | RPC `getMesh` | 181 / 86 / 154 | 31,855 | 0 / 75 | |
| | M1 `chombo-file` | v2 (not gzipped) | 125 / 117 / 168 | 84,672 (**2.66×**) | 4 / 7 | **miss** (p50 +31, p95 +15 ms; bytes) |
| 113755016:0 | V1 `vtu/variables` (24) | v2 gzip | 55 / 41 / 75 | 507 | 3 / 5 | no live RPC |
| | V2 `vtu/meshes` cold / warm (3 domains, 402 KB VTU) | v2 gzip | 298 (n=1) / 115 / 220 | 64,103 | 8 / 79 | no live RPC |
| | V3 `vtu/field-values` cold / warm (3,101 values) | v2 gzip | 91 / 114 (cold p50/p95); 86 / 134 warm | 22,789 | 15 / 28 | no live RPC |
| 103522094:0 | V1 (24) | v2 gzip | 40 / 43 / 99 | 506 | 3 / 4 | no live RPC |
| | V2 cold / warm (3 domains, 1.6 MB VTU) | v2 gzip | 818 (n=1) / 156 / 259 | 249,843 | 9 / 70 | no live RPC |
| | V3 cold / warm (10,450 values) | v2 gzip | 115 / 190 cold; 94 / 151 warm | 78,158 | 15 / 78 | no live RPC |
| 165035137:0 MB S | V1 (7) | v2 gzip | 48 / 43 / 68 | 250 | 3 / 4 | no live RPC |
| | V2 cold (3 times) / warm (209 KB VTU) | v2 gzip | 304, 221, 130 cold; 78 / 110 warm | 37,810 | 5 / 109 | no live RPC |
| | V3 warm (3,260 values) | v2 gzip | 149 / 1,122 / 2,151 (see note) | 24,091 | 24 / 86 | no live RPC |
| 241783082:0 MB L | V1 (8) | v2 gzip | 34 / 38 / 60 | 263 | 3 / 3 | no live RPC |
| | V2 cold (20 times) / warm (853 KB VTU) | v2 gzip | 1,393 / 1,564 cold; 102 / 162 warm | 145,082 | 189 / 259 | no live RPC |
| | V3 cold (20 times) / warm (9,514 values) | v2 gzip | 1,453 / 1,642 cold; 1,259 / 2,261 warm (see note) | 64,775 | 302 / 411 | no live RPC |

**Note on the MovingBoundary field timings.** In the main run, warm `field-values` on both MovingBoundary results, and most cold reads on the large one, settled on a plateau about 1.0 s (sometimes 2.0 s) above their first reads. The server's own `event.duration` for those requests stayed at 24-300 ms, and no request was refused (no `429`/`503`). Two reruns minutes later (5 reps each), and `curl` over one connection, gave 85-300 ms for the same reads: large warm field 140-300 ms, cold meshes 130-230 ms. So the extra second was spent outside the request handler. It has not been pinned down; candidates are anonymous queueing in front of the handler, or the client's HTTP/2 connection. Read the MovingBoundary p50/p95 above as an upper bound, and re-check with a signed-in run.

**Bytes against the fixture baseline (an estimate, not live RPC).** RPC's `getEmptyVtuMeshFiles` reply is the VTU XML, Java-serialized and deflated: 17.8 % of the VTU for the Chombo 8³ fixture and 32.6 % for the MovingBoundary 12×12 fixture (§3). v2's gzip on live data is 15.9 % and 15.2 % of the VTU (Chombo S, L) and 18.1 % and 17.0 % (MovingBoundary S, L). That puts V2 at about 0.5-0.9 × RPC's bytes, inside the 1.1 budget. V3 and V1 are a few KB or less, as §3 estimated.

**Equality on the live data.** M1 against D5 on both Chombo results: the `CartesianMeshChombo` built from v2's file, which the client reads through a temporary file with `CartesianMeshChombo.readMeshFile` as the server does, is **byte-identical in Java serialization** to RPC's. The VTU endpoints were not compared against live RPC, because RPC refuses them to the guest. Their equality rests on the fixture equivalence tests (§8 item 2).

**Budget misses:**

1. **M1 bytes: 2.7-3.0 × RPC.** `application/x-hdf5` is deliberately left out of `quarkus.http.compress-media-types`, so the mesh file goes out raw. RPC sends the parsed mesh, deflated. Gzip would not be enough: measured here, the two files gzip to 12,370 B and 44,576 B, which is 1.30 × and 1.40 × RPC. The HDF5 file carries more than the parsed mesh. Options: add `application/x-hdf5` to the gzip list (the gzip numbers above), and accept the rest as a documented miss; or reconsider VD-4 (a mesh DTO instead of the file). M1 is small in absolute terms (28-85 KB, read once per dataset open).
2. **M1 time: p50 17-31 ms over RPC.** The client parses HDF5 through a temporary file. The server takes 4 ms; RPC answers from its cache (0 ms). Inside the noise of a shared site, but consistently over.
3. **Not timing, but found here: `vtu/variables` answers `500 internal-error` on 86 of the 93 public Chombo results.** These are results run with VCell rather than Chombo output: `DataAccessException: Export of Chombo simulations to VTK requires chombo data, select 'Chombo' data format …` from `SimulationStorage.vtuVariables`. RPC fails the same way, so the semantics match, but v2 should answer a 4xx problem (`400 validation-failed`, `unsupported-format` or a new code), not a 500. Worth a server fix before the desktop switch.
4. **VTU time budget not evaluable**: there is no live RPC baseline without a signed-in token. **Re-run step 9 with a signed-in token** (RPC D21-D23 and D9-D12, on a private FEniCSx bundle and on these four VTU datasets), as the gate requires before step 10.

**Rulings on the soak (lead architect, 2026-12-09).**

1. **Miss 1, M1 bytes at 2.7-3.0 × RPC: accepted, a recorded exception to the 1.1 × bytes budget.** The Chombo
   `.mesh.hdf5` goes out as stored (VD-4); it is 28-85 KB and read once per dataset open, for a retired solver. Gzip
   (1.3-1.4 ×) and a mesh DTO were not taken. This exception covers M1 only; every other item keeps the 1.1 × budget.
2. **Miss 2, M1 time 17-31 ms over RPC at p50 (p95 +15 ms): within budget**, under the amended wording of step 9
   (an excess under about 50 ms absolute does not count; non-spatial NS-8).
3. **The non-spatial ODE re-read miss is fixed by a per-pod table cache** (non-spatial NS-7); it does not touch these
   endpoints, whose meshes already have their scratch (VD-1).
4. **Anonymous capacity: leave it and watch.** About 70 deliberate `503`s during parallel signed-out desktop bursts
   on dev; revisit with real traffic after the Jan 5, 2027 release ([`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md) §4.1.3).

Miss 3 is fixed by #2491 (`400 unsupported-format`, with `info.outputs.vtu`; §12.1). Miss 4 stands: the signed-in re-run still gates step 10.

**FEniCSx, signed in (measured 2026-12-09 on dev).** Sim 326268289 job 0, 20 reps each way, signed in, so RPC D9-D12
were called as the owner. Every item was **EQUAL** (v2's answer equal to RPC's):

| Read | RPC p50 / p95 | v2 p50 / p95 |
|---|---|---|
| B1 `.zattrs` | 24.2 / 1156.7 ms | 19.9 / 23.0 ms |
| B1 `mesh/Cyt.vtu` (1.4 MB) | 357 / 416 ms | 74 / 92 ms |
| B2 / D12, 25 files, 24.8 MB | 24.0 / 31.2 s | 3.48 / 3.98 s |
| B3 samples | 20.8 / 229 ms | 15.7 / 29.1 ms, bytes 417 vs 234 |
| B4 located samples, 64 points × 2 rows | 56 / 92 ms | **96 / 185 ms, a miss; a fix is in progress** |

B4 is the one miss (over RPC by more than NS-8's about 50 ms at p95). The re-measurement after the next dev release is
listed in plan §5.1, "Jan 5 scope".

_Status 2026-12-17 (dev 8.3.15.01): not re-measured yet._ The B4 fix (#2515, a per-pod cache of parsed segment
meshes) shipped in 8.3.10.01. Sim 326268289 is private and no public FEniCSx bundle exists, so the re-run needs its
owner's token: `VCELL_API_TOKEN=<Auth0 access token of the owner>` with the "To re-run" command below and no
`VCELL_SOAK_ITEMS` (the harness adds `fenics:326268289:0`), 20 reps. The same signed-in session can close miss 4
(V1-V3 against RPC D23, and D21/D22 only if `VCELL_SOAK_RPC_VTU=1` is approved, since they write VTU into the
results' storage) and re-check the MovingBoundary timing plateau. Until then step 9's budget is **not shown met** for
B4 and the VTU endpoints.

**B4 re-measured, signed in (2026-12-19, dev 8.3.20.01): met.** The same read as the 2026-12-09 soak (sim 326268289
job 0, domain Cyt, 23,205 cells, 64 points × 2 rows, 1 array, 20 reads one at a time at about 2 a second), v2 only
(`LiveFenicsLocatedSamplesMeasurementTest`, #2649; run by the owner with their token). One request per read, none refused.

| Read | p50 / p95 |
|---|---|
| RPC D10, 2026-12-09 (baseline) | 56 / 92 ms |
| v2 B4, 2026-12-09 (before the mesh cache, #2515) | 96 / 185 ms |
| **v2 B4, 2026-12-19** (first read 455 ms) | **63 / 99 ms**: 7 ms over RPC at p95, within NS-8's about 50 ms |
| server `event.duration`, the same 20 requests | 26 / 51 ms (first 282 ms: the mesh parse before the cache) |

The mesh cache closed the miss: the server's own time fell to about a fifth of the 2026-12-09 read, and what is left
is the network and the client's JSON decode. Step 9's budget is **met for B4**; the VTU endpoints' miss 4 (no live
RPC baseline) is moot since D-26 removed RPC.

**Desktop opens, signed in (measured 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01)).** A soak client from
master, signed in, opened each result in the browser viewer through the debug bridge ("View in 3D", or the results
button for FEniCSx). It used the lead architect's sample sizes: **10 opens per dataset per path, not 20**, and
**Chombo and MovingBoundary on v2 only** (no RPC D21/D22 VTU writes into shared storage). Time is the bridge click to
the last data request the open made, from Loki (v2: `RequestLogLine` end; RPC: the data pod's receive time plus
`rpcServiceTime`). The browser's own render is not included. No `429`/`503`, no errors, no pod restart.

| Dataset | Path | Opens | click to last data, p50 / max | requests per open (server sum p50) | first open |
|---|---|---|---|---|---|
| 241783082:0 MB L | v2 | 10 | 656 / 738 ms | 4: `info` and `mesh` `304`, V1, V3 79 KB (~118 ms) | V2 `vtu/meshes` 1,404 ms server, 854 KB, once per session (the client caches it) |
| 113755016:0 Chombo S | v2 | 10 | 583 / 1,026 ms | 4: `info` and `chombo-file` `304`, V1, V3 (~37 ms) | 1,026 ms with V2 |
| 103522094:0 Chombo L | v2 | 10 | 585 / 1,379 ms | 4, same (~41 ms) | 1,379 ms with V2 (1.7 MB) |
| 326350486:0 FEniCSx (substitute, below) | RPC D9 | 10 | 1,574 / 1,677 ms | 6 B1 reads (8 ms) | |
| | v2 B1 | 10 | **852 / 882 ms** | 6 B1 reads (19 ms) | |

- **MovingBoundary plateau: not seen signed in.** The large result's warm opens took 0.6-0.7 s end to end, with the
  server at 70-154 ms. The 1-2 s plateau of the anonymous run did not recur.
- **FEniCSx B1: pass** (v2 about 0.55 × RPC at p50 and max). One open reads `.zattrs` three times,
  `mesh/Nucleus.vtu` (2.4 MB), a `.zarray` and one chunk. **Substitute dataset:** sim 326268289 could not be found
  in the desktop's model lists in the time available. The key appears in dev's logs only as a `VCImage` key, so the
  design's sim key should be checked. The run used the FEniCSx run "Copy of Simulation4" (326350486) in
  "Tutorial_MultiApp_FEniCsx_test" (owner les, shared with the signed-in user). The 2026-12-09 baseline was on
  326268289, so these numbers sit beside it and do not replace it.
- **B4 (located samples, the 2026-12-09 miss): pending.** Opening the viewer does not call B2-B4; B4 runs only on a
  probe or a time plot in the page. Per the lead architect (2026-12-18) it is to be done by a scripted browser test or
  5 manual probes.
- **VTU against RPC (miss 4): still not evaluable**, by the decision above (no RPC VTU writes). 165035137 (MB S) was
  not found in the desktop's public lists, so it was not run.
- The viewer opened in the default browser (Chrome), not Safari. Each tab was closed by URL
  (`http://127.0.0.1:<viewer port>/`), only the soak's own.

**FEniCSx on the baseline sim, measured 2026-12-18 on 8.3.16.01.** Sim 326268289 is the simulation "bigger" in the
lead architect's BioModel `movingboundary_cleavage_furrow`, app "Furrow 3D", whose math is "Copy of Furrow_generated".
(In dev's save log the model's simulations are listed as `VCImage(...)`, which is why the key looked like an image
before.) It was opened from the desktop's results button 10 times per path, in alternating blocks of 5, with
`vcell.desktop.dataV2.viewerData` off (RPC D9) and on (v2 B1).

| Path | opens | click to last data of the open, p50 / max | reads per open (server sum p50) |
|---|---|---|---|
| RPC D9 | 10 | 1,515 / 1,695 ms | 8 (7 ms) |
| v2 B1 | 10 | **682 / 730 ms** | 8 (22 ms) |

The 8 reads are `.zattrs` ×3, `mesh/Cyt.vtu` (1.4 MB), `Cyt/_coords` `.zarray` and chunk, `Cyt/Dex` `.zarray` and
chunk. The open page re-reads `.zattrs` about every 11 s, which is excluded here. **B1 passes** (v2 about 0.45 × RPC),
consistent with 2026-12-09's 74/92 ms against 357/416 ms for the mesh read. **B4 stays pending:** opening the viewer
does not call it (scripted browser test or 5 manual probes).

**To re-run** with the same harness, `LiveThinV2SoakMeasurementTest` (vcell-apiclient; how to run it, and its gate, are in the non-spatial design §7.3): items `chombo:113755016:0:DCResasco:14570623:S`, `chombo:103522094:0:DCResasco:14570623:L`, `mb:165035137:0:ZixiangLuo:160437509:S`, `mb:241783082:0:tutorial:2088465:L`. With `VCELL_API_TOKEN` it also calls RPC D23 and compares it with V1. **RPC D21 and D22 write VTU files into the results' storage directory** (§2), so the harness calls them, and compares them with V2 and V3, only when `VCELL_SOAK_RPC_VTU=1` is also set. Decide on that before running it against shared storage. The harness does not yet cover B1-B4 (FEniCSx); add them when a readable bundle is chosen.

## 10. The facade's other RPC edges

| Edge (Facade line) | Disposition |
|---|---|
| D5 Chombo mesh (:496-498) | **here**, M1 (VD-4). _Amended 2026-12-09 (lead architect):_ not behind the group switch; v2 whenever `vcell.desktop.dataV2` is on (§8) |
| D5 finite volume mesh answered `400 unsupported-mesh` (contour elements, no regions; :528-529) | **refused cleanly** unless step 1 finds any: the Facade raises RPC's message without a call. No live solver writes contour elements (FM §3). _Superseded 2026-12-10 by CD-20 (field-values design §6.1):_ stays on RPC until Chombo and contour meshes are on v2. _Decided 2026-12-16 (lead architect): refused locally; supersedes CD-20._ `UNSUPPORTED_MESH_REFUSED`, no RPC call |
| D15 post-processing variables and stored post-processing functions (:731-734) | **here**, E1 (VD-5). DSI's `getSimDataBlock` answers them today, on their own per-variable mesh |
| D15 contour variables | refused cleanly (as above). _Superseded 2026-12-10 by CD-20 (field-values design §6.1):_ stays on RPC until Chombo and contour meshes are on v2. _Decided 2026-12-16 (lead architect): refused locally; supersedes CD-20._ contour and contour-region variables, `refusedVariable`, no RPC call |
| D15 of the other kinds without field values here: point functions, kinds this client does not know (`unknown`), a post-processing function of another kind, post-processing or point variables of field data | _Decided 2026-12-16 (lead architect): refused locally._ `refusedVariable`, after the description is read once more (as G2's `nonspatial` refusal); no RPC call. Point functions were "ruling pending" in plan §5.1.1 G2 |
| D5 of a mesh kind other than `cartesian` or `moving-boundary` (`chombo` for non-Chombo results, `unknown`) | _Decided 2026-12-16 (lead architect): refused locally._ `refusedMeshKind`, no RPC call |
| D5 of field data made from Chombo results (M1 serves simulations only) | _Decided 2026-12-16 (lead architect): refused locally._ `CHOMBO_FIELD_DATA_MESH_REFUSED`, no RPC call |
| D5, D15, D13, D16, D4 of a results format this client does not know (`unknown`: a value a newer server sends) | _Decided 2026-12-16 (lead architect): refused locally._ `refusedUnknownFormat`, no RPC call. D16 and D4 of COMSOL and non-spatial results likewise (`refusedSeriesFormat`; time-series design §6.3a) |
| D16 and D4 crossings on a volume-region variable (a kymograph or line scan across a membrane); D4 contour selections | _Decided 2026-12-16 (lead architect)._ Crossings on a volume-region variable are served from v2 in the facade (option A): not sent, the region values unadjusted. Contour selections are refused locally (`CONTOUR_SELECTION_REFUSED`). No RPC call (time-series design §6.3a) |
| D15 `OutputContext` function of field data (:701-704) | **here**, E2: #8 under `{fd}`, the same code. _Built, #2608:_ `POST {fd}/field-values/query`; values inside the function's domain as RPC's (FM-5, as for a job's #8), on real field data |
| D5, D15, D13 on COMSOL or non-spatial results (:496, :694, :909) | refused cleanly with RPC's own message. COMSOL is dead; non-spatial results have no mesh or field (RPC fails too). _Built, #2608, with corrections:_ RPC's D5 of non-spatial results does not fail, it answers `null`, which the Facade now answers without the call; RPC's D15 and D13 of non-spatial results fail with a `NullPointerException`'s text (checked on every non-spatial fixture), and COMSOL's failures depend on the files, so D15 and COMSOL's D5 use the server's words, and D13 RPC's wording for missing particles, "particle data doesn't exist for time = t", which is not RPC's answer here |
| D13 on field data (:903-904) | refused cleanly: field data has no particles (RPC answers "particle data doesn't exist"). _Built, #2608:_ RPC's exact message, compared on real field data |
| Field data asked for the 3D viewer's data (D9-D12, D21-D23) or non-spatial results (D6-D8, D25) with the group on (no endpoints under `{fd}`; no desktop caller asks) | _Decided 2026-12-16 (lead architect): refused locally._ `FIELD_DATA_VIEWER_DATA_REFUSED`, `FIELD_DATA_NON_SPATIAL_REFUSED`; no RPC call (found by this change's review) |
| Every method on `MergedDataInfo` or `…OldStyle` (:279-292) | **not here.** Still RPC after this design. Merged datasets need the comparison design (DM-16). OldStyle identifiers need a check of whether `{job}` resolves their file naming. _Checked 2026-12-16:_ neither reaches the Facade from the desktop. The desktop builds a `MergedDataInfo` only in Virtual FRAP, read through `LocalWorkspace`'s local `DataSetControllerImpl` (and exported by a local `ExportServiceImpl`); `ClientRequestManager.getMergedDatasetViewerController` has no caller. Only `SimulationData` (inside the data service) and the admin reclaim tools build an `…OldStyle`. Both stay on RPC should one arrive; the evidence is in the Facade's class comment |

"Refused cleanly" means the desktop shows the same message RPC would have, without any RPC call. Each refusal is
covered by a Facade test. The 2026-12-16 refusals say instead what is not available for this kind of data and why
(RPC either read the data or failed without a message for a person); `SimulationDataV2FacadeRareEdgesTest` covers
each, its switch off (RPC, as before), and a sweep with every switch on that never reaches RPC.

## 11. Risks and conflicts with earlier decisions

| Earlier decision | Conflict | Resolution (decided 2026-12-06) |
|---|---|---|
| FM-9, HV-7 ("VTU served remotely later, built in memory, never through D21's file writes"; R5) | V2 calls D21's writer | Its reason, read-only storage, holds: writes go to pod scratch, never storage (VD-1). HV-7's in-memory semantic mesh stays the hosted viewer's R5 |
| FM-8 (Chombo mesh stays on RPC) | M1 serves it | VD-4 |
| HV-6, Q-2 ("no raw bundle file access in v2"; R4) | B1 and B2 are raw file access | VD-2. The hosted viewer keeps R4's semantic routes. B1-B4 are documented as desktop transport whose layout follows the bundle writer (vcell-fenics ADR 010) and is not a stable contract |
| DM-5 (D23 deferred to the mesh group) | V1 ports it as is | superseded for the desktop |
| D-7 note "VTU stays on RPC for now" | ported | superseded for the desktop |
| Style §2.3 rule 3 | V3 passes VTU values through | the Chombo sentinel becomes missing, as in #7; the Facade restores RPC's value |

Other risks:

- **Additive-only (style §6.1).** Once B1-B4 ship, removing them needs expand, migrate, contract. Another client may
  adopt the bundle layout as a contract. Mitigated by VD-2's labelling and by telemetry by client.
- **Wire compatibility after the switch (VD-6, decided).** Desktops of the master-line baseline keep calling the old RPC. Prod's
  baseline installers ship with the field viewer and FEniCSx **on** (`RELEASING.md`; team decision 2026-12-07,
  superseding the 2026-12-05 decision to ship them off), so Jan 5 desktops call D9-D12 and D21-D23 in normal use. D5 (Chombo) is called by the Swing viewer whatever
  the flag. Jan 5 desktops must keep working, so all seven methods and Chombo `getMesh` **stay in the gate's live scope**; the gate configuration is unchanged.
  _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has
  no switch; v2 on every site._
- **Scratch cost.** Every `rest-data` pod regenerates a Chombo or MovingBoundary mesh on its first request (57 ms for
  8³; seconds for large meshes). This is bounded by the worker timeout and the cache. The Chombo VTU already in
  storage is not reused (thinnest choice). Reusing it is a later optimization.
- **D-20 and per-time loops.** FVS's `/stats` and `/timeseries` on a VTU run make one V3 request per saved time and
  variable: 6 variables × 101 times is 606 requests. An anonymous caller exceeds the 120-token burst and is slowed to
  3 per second. The finite-volume `/stats` path already behaves like this on #7 today. Accepted. It goes away when
  the time-series group serves these server-side.
- **Live FEniCSx runs.** Resolution requires `hasData`. A running FEniCSx job must set it before the first rows are
  viewable remotely (`SimulationStatus.getHasData` already gates the desktop the same way, DM §6.4). Verify on dev.
- **B4 bytes.** JSON for located samples could miss the 1.1 × bytes budget on fine 3D moving meshes. If it does, add
  an Arrow form (additive) before step 10.

## 12. Decisions (VD-1 to VD-6 decided 2026-12-06; amendments 2026-12-09)

**VD-1. Where V2 writes the VTU it generates, with storage mounted read-only.**
(a) Pod-local scratch through a DSI `vtuOutputRoot` setting (§6). (b) Build the VTU in memory: refactor
`VtkService` and the two writers to streams; more change, not thin. (c) Mount a writable subtree of storage on
`rest-data`; contradicts DM-18. (d) Serve only VTU already in storage; breaks MovingBoundary, which is written on
first view.
_Recommendation: (a)._
_Decided 2026-12-06 (lead architect): VD-1: generated VTU goes to pod-local scratch (an `emptyDir`), keyed per dataset version (option a)._

**VD-2. Raw FEniCSx bundle file access in v2 (reverses HV-6's "no raw bundle file access" for the desktop).**
(a) B1-B4 as proposed, labelled desktop transport (operation descriptions; a `Simulation data (desktop transport)`
tag), layout not a contract; the hosted viewer keeps R4. (b) Build R4's semantic routes now (bundle-aware `info`,
the `unstructured` mesh kind, server-side functions) and port `FenicsBundleViews` to them. That is a redesign of
weeks, not thin. (c) Keep FEniCSx on RPC, so the desktop is not RPC-free.
_Recommendation: (a)._
_Decided 2026-12-06 (lead architect): VD-2: raw FEniCSx bundle file access is allowed, labelled desktop transport and not a stable public contract (option a). The hosted viewer keeps its semantic redesign (R4/R5) for later._

**VD-3. How a response carries several files** (V2's per-domain VTU, B2's batch).
(a) An Arrow table of (name, bytes): one request, self-describing, row-count checked, readers in all three
languages. (b) `multipart/mixed`: the generated Java client cannot parse it. (c) A JSON list plus one `GET` per
file: more requests, and anonymous callers pay a D-20 token for each.
_Recommendation: (a)._
_Decided 2026-12-06 (lead architect): VD-3: multi-file responses are an Arrow table of name + bytes (option a)._

**VD-4. Chombo meshes (FM-8): the Swing viewer and FVS both need `CartesianMeshChombo`.**
(a) M1: stream the `.mesh.hdf5`; the desktop parses it with the server's own `CartesianMeshChombo.readMeshFile`,
so equality holds by construction. The format is frozen, because the solver is retired. (b) A JSON DTO of the 12
fields RPC carries: vertices, segments or surface-triangle map, slice views, metrics. Several nested record types
for a retired solver. (c) Refuse cleanly: stored Chombo results are no longer viewable on the desktop, in either the
Swing viewer or the 3D viewer.
_Recommendation: (a), unless step 1 finds no Chombo results anyone can read. Then (c)._
_Decided 2026-12-06 (lead architect): VD-4: stream the Chombo `.mesh.hdf5`, and the desktop parses it with the server's own reader (option a). Refuse cleanly (option c) if the step 1 dev counts find no readable Chombo results._

**VD-5. Post-processing variables (E1): here, or in the derived-data group.**
(a) Lift #7's `unsupported-variable` for kind `post-processing` and return DSI's block as is (thin; the desktop
already knows the variable's mesh). (b) Leave them to the derived-data group (D18), with RPC as their only path
until then, so the desktop is not RPC-free.
_Recommendation: (a), if step 1 finds post-processing variables on dev. Otherwise refuse cleanly._
_Decided 2026-12-06 (lead architect): VD-5: lift the post-processing refusal and serve post-processing variables as stored (option a), if the step 1 dev counts find any; otherwise refuse cleanly._

**VD-6. RPC wire scope after the switch.**
(a) At the switch, drop D9-D12 and D21-D23 from `RpcWireConfig`'s live scope (baseline desktops call them only with
a flag turned on by hand), and keep D5 until `VCELL_CLIENT_MINIMUM_VERSION` passes the baseline. (b) Keep all of them
in scope until the minimum version passes the baseline.
_Recommendation was (a); not taken._

_Decided 2026-12-06 (lead architect): VD-6, **not the recommendation**: option (b), and stronger. KEEP all seven VTU and bundle RPC methods (D9-D12, D21-D23) and Chombo `getMesh` (D5) in the RPC wire-compatibility gate's live scope (`docs/rpc-wire-compatibility.md`, `RpcWireConfig`) after the desktop switch. Jan 5 desktops must keep working. The gate configuration is unchanged._

_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._

### 12.1 Amendments (2026-12-09)

_Amended 2026-12-09 (lead architect): the four as-built deviations of #2484 are **accepted**:_
(a) JSON is offered alongside Arrow on `vtu/field-values` and `samples/query`, as the Spectral rule requires;
(b) the file-streaming endpoints return a plain `Response`, because the typed `RestResponse<byte[]>` broke streamed
bodies and error bodies (`ApiV2ArchitectureTest` is amended to allow it);
(c) `VtuDomainKind.undetermined` carries RPC's unknown domain kind;
(d) located samples answer `[]` where RPC answered `null`, and the desktop facade maps `[]` back to `null`.

_Amended 2026-12-09 (lead architect): the `info.outputs.vtu` field added in #2491 is **kept**._ It is `true` for
moving-boundary results and for Chombo results saved in Chombo's format, and `false` for Chombo results saved in
VCell's format, which the VTU endpoints answer with `400 unsupported-format`.
