# API v2: thin v2 for the 3D viewer's data (VTU, FEniCSx) (design)

Status: **proposed 2026-12-06, decided 2026-12-06** (lead architect: VD-1 to VD-5 as recommended, VD-6 decided against the recommendation: all seven VTU and bundle RPC methods and Chombo `getMesh` stay in the RPC wire-compatibility gate's live scope; §12). Design only; nothing here is built.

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

There is no RPC fallback ([D-25](api-v0-to-v1-migration-plan.md)). Until the switch ships, these RPC paths stay
wire-compatible under [`rpc-wire-compatibility.md`](rpc-wire-compatibility.md).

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
| `VtuVariables` | JSON `{variables: [VtuVariable]}` | `VtuVariable {name, displayName, domain, domainKind (volume, membrane, contour, nonspatial, post-processing, unknown), location (cell, point), expression (nullable), meshVariable}`. One-to-one with `VtuVarInfo`; unknown enum values map to `UNKNOWN` (style §6.1) |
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
| over a size cap | `413 too-large` |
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
   class. A miss blocks step 10 and goes to the lead architect with the numbers.
10. **Desktop switch.** The Facade for the seven methods plus M1, E1, E2. Tests §8 item 4. Ships only after step 9
    meets the budget.
11. **Wire scope unchanged (VD-6).** `docs/rpc-wire-compatibility.md` and `RpcWireConfig` are **not** edited: D5 (Chombo `getMesh`), D9-D12 and D21-D23 stay in the gate's live scope after the desktop switch. Update plan Phase 6 status. The dated amendment notes on FM-8, FM-9, HV-6, HV-7, DM-5 and the plan's D-7 note (as superseded for the desktop) are already recorded with this design.

## 10. The facade's other RPC edges

| Edge (Facade line) | Disposition |
|---|---|
| D5 Chombo mesh (:496-498) | **here**, M1 (VD-4) |
| D5 finite volume mesh answered `400 unsupported-mesh` (contour elements, no regions; :528-529) | **refused cleanly** unless step 1 finds any: the Facade raises RPC's message without a call. No live solver writes contour elements (FM §3) |
| D15 post-processing variables and stored post-processing functions (:731-734) | **here**, E1 (VD-5). DSI's `getSimDataBlock` answers them today, on their own per-variable mesh |
| D15 contour variables | refused cleanly (as above) |
| D15 `OutputContext` function of field data (:701-704) | **here**, E2: #8 under `{fd}`, the same code |
| D5, D15, D13 on COMSOL or non-spatial results (:496, :694, :909) | refused cleanly with RPC's own message. COMSOL is dead; non-spatial results have no mesh or field (RPC fails too) |
| D13 on field data (:903-904) | refused cleanly: field data has no particles (RPC answers "particle data doesn't exist") |
| Every method on `MergedDataInfo` or `…OldStyle` (:279-292) | **not here.** Still RPC after this design. Merged datasets need the comparison design (DM-16). OldStyle identifiers need a check of whether `{job}` resolves their file naming |

"Refused cleanly" means the desktop shows the same message RPC would have, without any RPC call. Each refusal is
covered by a Facade test.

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
  baseline installers ship with the field viewer and FEniCSx **off** (`RELEASING.md`, 2026-12-05), so they call
  D9-D12 and D21-D23 only if a user turns the flag on by hand. D5 (Chombo) is called by the Swing viewer whatever
  the flag. Jan 5 desktops that have the viewer enabled by hand must keep working, so all seven methods and Chombo `getMesh` **stay in the gate's live scope**; the gate configuration is unchanged.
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

## 12. Decisions (all decided 2026-12-06)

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

_Decided 2026-12-06 (lead architect): VD-6, **not the recommendation**: option (b), and stronger. KEEP all seven VTU and bundle RPC methods (D9-D12, D21-D23) and Chombo `getMesh` (D5) in the RPC wire-compatibility gate's live scope (`docs/rpc-wire-compatibility.md`, `RpcWireConfig`) after the desktop switch. Jan 5 desktops that have the viewer enabled by hand must keep working. The gate configuration is unchanged._
