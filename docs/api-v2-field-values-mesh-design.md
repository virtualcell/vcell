# API v2 Phase 3: field values and the mesh (design)

Status: **decided 2026-12-01** (lead architect: the §8.1 defaults FM-1 to FM-17, as recommended). Built so far:
§9 steps 1 (characterization, #2374; the dev counts not yet run), 2 (Arrow plumbing, #2379) and 3 (DTOs and mappers, #2380), which also decides the JSON shape of the element tables (§2.2), step 4 (the
data store, #2386: field reads, reservations, the field cache, versions), step 5 (the mesh endpoints #4-#6 and
`info`'s spatial fields, `data.mesh`, #2407), step 6 (the field values endpoint #7, `data.field-values`, and the
spec's `Float64` schemas, #2415), step 7 (the client functions endpoint #8 and its limits, #2422), step 8 (the particles endpoint #9, `data.particles`, #2421) and step 9 (the
desktop facade, with dataset metadata step 7, #2428; **not to ship before §7.4's measurement meets the budget**). It designs the second and third groups of plan
Phase 3 ([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §4, §5): **Field values** (RPC D15, D13,
D22) and **Mesh / grid** (D5, D21, and D23, which DM-5 moved here). They are designed together because neither is
usable alone: a field is an array whose meaning is the mesh it is indexed by. It takes the binary wire format that
D-6 leaves to "the first numeric endpoint" (plan §3.0) and settles the mesh representation D-7 asks for.

> **Amended 2026-12-06:** FM-9 (VTU stays on RPC), FM-8 (Chombo mesh stays on RPC) and the wording of FM-9 are superseded for the desktop by the 3D viewer data design ([`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md), decided 2026-12-06): VTU, the Chombo mesh file and the post-processing edge move to thin v2 endpoints behind the desktop facade. The RPC methods stay in the wire-compatibility gate (VD-6).

It reuses the decided structure of [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) ("the
first design" below; its decisions are cited as DM-n): the `data` area and its runtime switch, the data store
(`SimulationDataStore`, bounded workers, 503 + `Retry-After`), `AccessPolicy.canReadResults` with the same-owner child
rule (DM-3), `404 no-results` from `hasData` (DM-7), anonymous reads (DM-22), `ETag` with
`Cache-Control: private, no-cache` (DM-13), and capabilities feature groups named `data.<feature>`. It follows
[`api-style-guide.md`](api-style-guide.md) §2.3-2.5 (missing values, binary data) and the time-series plan's
decisions P-1 and P-2 ([`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md) §4), which already require
`DatasetInfo` to list a dataset's meshes. §8 lists every decision with a recommended default.

Line numbers are from `master` at `3aaf9d6aef`. Paths in tables drop the common prefix
`vcell-core/src/main/java/cbit/vcell/` where the class is in `cbit.vcell` (DSI = `simdata/DataSetControllerImpl.java`,
SD = `simdata/SimulationData.java`, DSImpl = `simdata/DataServerImpl.java`, FVS =
`vcell-client/src/main/java/org/vcell/client/viz/FieldViewerServer.java`, LDSCM =
`vcell-apiclient/src/main/java/org/vcell/api/messaging/LocalDataSetControllerMessaging.java`). The sizes and times in
§1.4 were measured on the repository's fixtures with a throw-away harness that calls `DataServerImpl` as the data
service does (§7.1 makes it a committed test).

---

## 1. Today's behaviour

### 1.1 The six calls

All are `DataServerImpl` methods, served by the `data` deployment over JMS RPC through the api pod (inventory §2.1),
delegated to DSI and the per-dataset SD.

| # | Method (DSImpl line) → DSI | Returns | What the server reads per call | Guest allowlist |
|---|---|---|---|---|
| D5 | `getMesh(id)` (162) → DSI:2323 | `CartesianMesh` (or `CartesianMeshChombo`, `CartesianMeshMovingBoundary`) | nothing after the first call: SD keeps the mesh and re-reads `.mesh` only when its modification time changes (SD:1612-1622). Finite volume parses the text `.mesh` + `.meshmetrics` + `.subdomains` (SD:1646, `solvers/CartesianMesh.java:2000-2042`); Chombo the HDF5 `.mesh.hdf5`; MovingBoundary the `.h5` (SD:1628-1639) | yes (`vcell-api/.../rpc/RpcRestlet.java:54`) |
| D15 | `getSimDataBlock(oc, id, var, time)` (336) → DSI:2715-2779 | `SimDataBlock {PDEDataInfo, double[], VariableType}` | the time is looked up by **exact** `double` equality (SD:899-909); the `.sim` header, then the variable's block: the zip is opened, the entry skipped to the block's offset and `size` big-endian doubles read (SD:987-1048, `simdata/DataSet.java:85-111`). Stored variables are cached in the shared `Cachetable` (DSI:2729-2745); **functions are evaluated on every call** from their arguments' blocks (DSI:2747-2751, 881-960). Every call also calls `getMesh` (DSI:2753) | yes (`RpcRestlet.java:58`) |
| D13 | `getParticleDataBlock(id, time)` (259) → DSI:2658-2692 | `ParticleDataBlock`: per species a list of `Coordinate` | the text file `SimID_<key>_<job>__<NNN>.smoldynOutput` of that time, loose or in the zip (SD:832-847, `simdata/ParticleDataBlock.java:113-160`) | no |
| D21 | `getEmptyVtuMeshFiles(id, timeIndex)` (524) → DSI:3911-3971 | `VtuFileContainer`: whole `.vtu` files as bytes, one per domain (`vcell-core/.../org/vcell/vis/io/VtuFileContainer.java:9-21`) | builds the VTU on first use and **writes it into simulation storage**, then reads it back (Chombo `org/vcell/vis/mapping/chombo/ChomboVtkFileWriter.java:318-367`, MovingBoundary `org/vcell/vis/mapping/movingboundary/MovingBoundaryVtkFileWriter.java:142-176`). Finite volume's smoothed VTU is written by **Python VTK** (`org/vcell/vis/vtk/VtkServicePython.java:21-51`); Chombo and MovingBoundary in Java (`org/vcell/vis/vtk/VtkService.java:42,79,126`). Time index 0 only, except MovingBoundary | no |
| D22 | `getVtuMeshData(oc, id, VtuVarInfo, time)` (502) → DSI:3974-4063 | `double[]` in VTU cell order | D15, reordered through an index file written beside the VTU | no |
| D23 | `getVtuVarInfos(oc, id)` (547) → DSI:4065-4143 | `VtuVarInfo[]` | the mesh (finite volume) or the t=0 Chombo dataset (first design §1.1) | no |

- **The wire is Java serialization.** `SimDataBlock` deflates itself (`simdata/SimDataBlock.java:124-138`) and so does
  `CartesianMesh` (`solvers/CartesianMesh.java:1837-1847`: version, size, origin, extent, region info, membrane and
  contour elements, subdomain info); RPC deflates the reply again (inventory §2.2 step 8). Replies over 100 KB travel
  through a file on shared storage (`vcell-server/.../message/jms/MessageProducerSessionJms.java:413`), and the api pod
  holds each reply twice (inventory §2.3).
- **One `Cachetable` budget for datasets and blocks.** Blocks are weighed at their real size (`8 × length`,
  `SimDataBlock.java:75-77`), datasets at 2,000 B whatever their mesh (first design §1.1). A block at least as large
  as the whole budget is refused (`simdata/Cachetable.java:206-207`), so on the v2 pods' 500,000-byte budget (first
  design §3.5) any field over 62,500 values is never cached, and smaller ones evict whole datasets.
- **Contour elements** (`CartesianMesh` contour section, `VariableType.CONTOUR`) and **post-processing variables**
  (read from the data-processing HDF5 on their own per-variable mesh, SD:630-661, 995-1003) also pass through D15.

### 1.2 Who calls what

| Caller | Calls | When |
|---|---|---|
| **Desktop PDE viewer** (`ClientPDEDataContext` → `PDEDataManager` → `VCDataManager` → LDSCM) | D5 once per data context (`simdata/ClientPDEDataContext.java:114`, `PDEDataManager.java:122`); D15 on each variable change, time-slider release, job change and function edit (`PDEDataContext.java:318-352`, `PDEDataManager.java:181`); D13 lazily for particle display (`PDEDataManager.java:136`) | **no client cache**: the context keeps only the current block and mesh. Opening a dataset fetches the **same block twice** (`PDEDataContext.java:434-435` then `ClientPDEDataContext.java:127`). A job change, a function edit and the multi-variable time plot each build a new context and fetch the mesh again |
| **Desktop field viewer** (`FieldViewerServer`, loopback) | D5 once per dataset, cached (FVS:2250-2253); D15 per `/field` (FVS:1258); D13 twice per `/info` (first and last time, uncached, FVS:604, 648) and once per `/particles` (FVS:625); D23 once (FVS:190-193), D21 per new (domain, time index) (FVS:839-849), D22 per VTU field and per time in `/timeseries`, `/stats`, `/kymograph` (FVS:988, 1068, 1178, 1679) | always an empty `OutputContext` (FVS:2306-2307), so the user's own functions are not visible there. `/field` answers only the cells of one domain, values re-ordered to the grid, non-finite as `null` (FVS:1236-1283, 2360-2363) |
| **Field-data viewer** (`FieldDataWindowManager`) | D5, D15 through a `ClientPDEDataContext` on an `ExternalDataIdentifier`, with an empty `OutputContext` (`FieldDataWindowManager.java:114,147`) | |
| **ROI painting from field data** | D15 with a `null` `OutputContext`, bypassing `VCDataManager` (`ROIMultiPaintManager.java:2632`) | |
| **`VtkManager`** | D21-D23 | **dead**: nothing calls `ClientRequestManager.getVtkManager` |
| Exporters (N5, ASCII, raster, image) | D5, D15, D13 in-process (`N5Exporter.java:83,151`, `ASCIIExporter.java:295,490,1356`, `RasterExporter.java:291,324`, …) | not over RPC |
| FRAP, solver input writers, tests | D15 in-process (`FiniteVolumeFileWriter.java:406,1671`, `FRAPStudy.java:626`, …) | not over RPC |
| pyvcell, webapp-ng | none | pyvcell reads spatial results only through an N5 export |

- **Where `OutputContext` comes from.** The desktop viewer sends the owner's output functions of the open document
  (`ClientSimManager.java:986-987`, `SimulationWorkspace.java:464,894`), replaced on every function edit; these are
  evaluated on the server by D15. Everything else sends an empty or `null` one.
- **The facade adds nothing.** LDSCM's methods are RPC pass-throughs (getMesh :186-197, getParticleDataBlock :308,
  getSimDataBlock :348, VTU :457/:472/:488); `VCDataManager` is one `synchronized` instance per client, so all viewer
  data calls queue behind one lock, and its retry on `RemoteProxyException` never fires on the remote path, because
  the facade has already wrapped the error (`VCDataManager.java:117-212`, LDSCM:186-197).
- **Timing.** The field viewer times only `/kymograph` (`StageTimer`, `vcell-client/.../viz/StageTimer.java:14-61`;
  warns above 5 s). `/field` and `/grid` record no timings, so the plan's "stage timing the field viewer logs" does not
  yet exist for this group (§7.4 adds it).

### 1.3 Data shapes by solver family

| Family | Mesh on disk → in memory | Field array | Status |
|---|---|---|---|
| **Finite volume** (Cartesian) | text `.mesh` (size, extent, origin, volume-region → subvolume map with volumes, membrane-region → volume-region map with areas, compressed per-voxel region map, membrane elements with inside/outside volume index, 4 neighbours and region), `.meshmetrics` (per membrane element area, normal, centroid), `.subdomains` (names) → `CartesianMesh` | volume: one value per voxel, `index = x + sizeX·(y + sizeY·z)` (`solvers/CartesianMesh.java:1151-1153`); membrane: per membrane element; region variables: per region (`:883-894`) | live; the main case |
| **Chombo** (embedded boundary) | `.mesh.hdf5` → `CartesianMeshChombo` (levels, refine ratios, membrane elements, structures, vertices, surface triangles; `solvers/CartesianMeshChombo.java:225-336, 583-603`) | D15: the flattened view-level array, `1.23456789e300` → NaN (DSI:2753-2759); AMR boxes only in separate files | **retired solver**: stored results only, no deployed binary ([`chombo-solver-notes.md`](chombo-solver-notes.md) §1) |
| **MovingBoundary** | `.h5` `Mesh` group → `CartesianMeshMovingBoundary` (dimension, size, origin, extent only; `solvers/CartesianMeshMovingBoundary.java:44-107`); the front is per saved time | full raster per time; nearest time within `max(1e-9, 1e-4·|t|)` (`MovingBoundarySimDataReader.java:135-216`) | live (2D); its VTU geometry changes every saved time |
| **Smoldyn particles** (inside finite-volume runs) | — | per species `x y z` per molecule, one text file per saved time | live |
| **SpringSaLaD (Langevin)** | — | its own trajectory file (D8) | Bulk results group |
| **FEniCSx bundles** | zarr v2 group: one VTU per domain per segment, `(T, N)` float64 fields, ALE coordinates (`vcell-core/.../org/vcell/solver/fenics/FenicsBundle.java:25-42, 308-337`) | read through D9-D12 | first design Q-2, decided by the hosted viewer design (HV-6) |
| **Non-spatial** (ODE, IDA, NFSim, …) | none | D6 whole table | Bulk results group |
| **COMSOL** | VTU files already on disk | | dead: its feature set is commented out (`solver/SolverDescription.java:264-269`) |
| **Field data** (`ExternalDataIdentifier`) | same files and paths as finite volume (SD:91-94; written by `fieldDataAdd`, DSI:1418-1493) | same | live |

Two conventions a wire format must state:

- **Coordinates.** `CartesianMesh.getCoordinate` puts element *i* at `origin + i·extent/(N-1)` (nodes;
  `solvers/CartesianMesh.java:820-838`), while the VTU path uses boxes of `extent/N` (`org/vcell/vis/vcell/CartesianMesh.java:41-42`)
  and Chombo and MovingBoundary use cell centres `(i+0.5)·extent/N`.
- **Outside a variable's domain**, finite volume stores **0.0** for state variables, and functions are evaluated
  there anyway. Measured on `fv/1771409053`: `C_cyt` (domain `subdomain1`) is 0.0 everywhere in subvolume 0; the
  function `RanC_cyt_init_uM` has values 1.0-1.2 there. Chombo stores its sentinel, which becomes NaN.

### 1.4 Measurements (2026-12-01, repository fixtures)

Server side, one fresh `DataSetControllerImpl` per field with the data service's cache settings; "RPC" is the reply
as RPC serializes it (`CompressionUtils.toCompressedSerialized`); raw is little-endian float64; gzip is level 6.

| Fixture | Mesh (volume / membrane elements) | D5 RPC reply | One volume field: raw / gzip / JSON / JSON gzip / RPC | D15 server time, cold / warm |
|---|---|---|---|---|
| `fv/597714292` 2D 15×15 | 225 / 52 | 2,141 B | 1,800 / 639 / 2,712 / 681 / 1,525 B | 10 / 0.7 ms |
| `fv/1771409053` 2D 101×101 | 10,201 / 236 | 5,918 B | 81,608 / 18,955 / 86,402 / 23,468 / 20,229 B | 3-10 / 0.5 ms (functions 12-18 / 5 ms) |
| `fv/956955326` 3D 21³ | 9,261 / 1,158 | 26,721 B | membrane field (1,158): 9,264 / 6,322 / 20,764 / 7,860 / 7,333 B | 3 / 0.4 ms |
| `fv/1000` 3D 9×9×5 + particles | 405 / 0 | 822 B | 3,240 / 3,083 / 8,412 / 3,787 / 4,028 B; D13 (165 molecules): RPC 4,781 B, xyz float64 3,960 B | 0.9 / 0.1 ms |
| `chombo/104116603` 3D 8³ | 512 / 224 | 19,325 B | 4,096 / 2,120 / 7,357 / 2,606 / 3,010 B (232 of 512 values NaN) | 4 / 0.3 ms; D21 (2 domains): 226,806 B of VTU, RPC 40,387 B, 57 ms |
| `mb/1737498523` 2D 12×12 | 144 / — | 374 B | 1,152 / 588 / 1,591 / 645 / 1,471 B | 4 / 0.2 ms; D21: 7,178 B of VTU, RPC 2,342 B |

The proposed mesh tables (§2.3), int32 and float64 little-endian, gzip:

| Fixture | D5 RPC | volume region column | membrane inside / outside / region | membrane area + normal |
|---|---|---|---|---|
| `fv/1771409053` | 5,918 B | 40,804 raw / **302** gzip | 2,832 / **898** | 7,552 / **1,215** |
| `fv/956955326` | 26,721 B | 37,044 / **402** | 13,896 / **3,977** | 37,056 / **4,962** |

**Step 1 (#2374): the tables with every column, and at 10⁵.** The table above has the membrane columns the viewer
needs (`inside`, `outside`, `region`) and area + normal. §2.2's `membrane-elements` also has the four neighbours and
the centroid. With **all** columns (int32 ×7: inside, outside, region, n0-n3; float64 ×7: area, normal, centroid),
gzip, measured by `FieldPayloadHarness`:

| Fixture | Elements (volume / membrane) | D5 RPC | volume region | membrane int32 ×7 | membrane float64 ×7 | all tables | ÷ RPC |
|---|---|---|---|---|---|---|---|
| `fv/956955326` | 9,261 / 1,158 | 26,721 B | 402 B | 11,687 B | 9,805 B | **21,894 B** | 0.82 |
| `fv3d_1003` (step 1's 71×71×25, two membranes) | 126,025 / 7,817 | 269,729 B | 3,743 B | 83,560 B | 167,443 B | **254,746 B** | **0.94** |

So **with every column the element tables are about the size of the RPC mesh** (0.94× at 10⁵ elements), not a third
of it: the "9 KB vs 27 KB" below counted area and normals only. The difference is the neighbours and centroids, which
a viewer does not use. FM-3's representation is unchanged; its size argument holds only for the columns a caller asks
for (see the note on FM-3, §8.1).

- **Fixtures are small** (largest 10,201 elements), so the sizes below scale them. One field is `8n` bytes raw; gzip
  took smooth volume fields to **18-25 %** of raw and noisy or membrane fields to **68-95 %**; byte-shuffling before
  gzip saved another 20 % on smooth fields only. JSON text was 1.0-2.3× raw here (short values such as `0.0`) and
  2.6× for full-precision values (style guide §2.4: 10⁶ doubles, 20.9 MB vs 8.0 MB; parsing 170 ms vs 9 ms in Python).
  The RPC reply is close to gzip of raw, because it is deflate.

| Values per field | Example | Raw float64 = Arrow IPC (+ < 1 KB) | gzip (18-95 %) | JSON | RPC today |
|---|---|---|---|---|---|
| 10⁴ | 101×101 (measured) | 82 KB | 19 KB | 86 KB | 20 KB |
| 5×10⁴ | 51×51×19, the field viewer's real test run (`docs/3d-renderer-design.md`) | 395 KB | 70-375 KB | 0.4-1 MB | ≈ gzip, via a storage blob |
| 5×10⁵ | 101×101×51 | 4 MB | 0.7-3.8 MB | 4-10 MB | ≈ gzip, held twice in the api pod |
| 10⁷ | 316×316×100 | 80 MB | 14-76 MB | 80-210 MB | ≈ gzip, through shared storage and the api pod's 1000 Mi |

- **Server work is small next to transport.** A stored field costs 0.1-1 ms warm and a few ms cold at fixture size
  (step 1, 126,025 values: 7 ms cold, 0.4 ms warm stored; 84 ms / 22 ms for a function);
  reading is linear in the field (`DataSet.getData` reads doubles one by one through a `DataInputStream`,
  `DataSet.java:102-111`), so a 10⁷ field is a sequential 80 MB read. The mesh is free once the dataset is cached.
  **"Cold" here and in step 1's dev measurement is a fresh controller over a local copy, read through the page
  cache**, not NFS or Isilon: storage latency is not measured until step 9's end-to-end test (§7.4).
- **What is not measured here:** fields of real size, latency through the api pod and JMS, VTU for finite volume
  (needs Python VTK), and the distribution of mesh sizes in storage. §7.1 step 1 and §7.4 measure them.
- The equivalence harness must record **failures** too: the MovingBoundary fixture's functions `Size_c0`, `Size_m0`,
  `sobj_…_normalX` fail on D15 today ("'vcRegionVolume' is either not found …").

### 1.5 Findings on the way (not fixed by this design)

- **A read path that writes.** D21 writes `.vtu` and index files into the owner's data directory on first use
  (observed in the harness), and MovingBoundary's D21 writes them into the **primary root**, not the user directory,
  while its D22 uses the user directory (DSI:3955-3966 vs 4019-4040; observed: `primary/SimID_…_000000.vtu` beside
  `primary/<user>/SimID_…_000002.vtu`). The VTU paths also resolve the directory on primary storage only
  (DSI:4045-4048), so they cannot find datasets on secondary storage (read from code). _Step 1's recordings (#2374)
  correct the last part: finite volume and Chombo answer D21/D22 for a dataset on secondary storage as on primary;
  finite volume writes its files beside the data (secondary), Chombo into the primary user directory. A finite-volume
  D21 whose Python step fails leaves a partial `.visMesh` behind._
- **D23 offers post-processing image variables on mesh domains** (step 1, `fv3d_1003`: `projectionZ`, a 71×71 image
  of 5,041 values, listed under the volume domain `ec` and the membrane `Nucleus_cytosol_membrane`). D22 for it **on
  the volume domain answers 110,800 values without an error** (one per VTU cell of `ec`), which cannot be the image's
  values: a **silently wrong** answer. On the membrane it throws `Index 6053 out of bounds for length 5041`.
- **What step 1 records for D22.** Per domain, the first non-mesh variable D23 lists (often a function or a
  post-processing variable) and the first stored variable (no function expression) when that is another one; each is
  labelled `function` or `stored`. **Gap:** a domain with no stored variable of its own (`EC` and `subdomain0` in the
  finite-volume fixtures, where every state variable lives in the other compartment) has only a function recorded, and
  in `fv3d_1003` the stored variable recorded for `ec` is the post-processing `projectionZ`, not a state variable.
- **`getSimDataBlock` dereferences before its null check** on Chombo meshes (DSI:2754-2759 before :2761).
- **`SimulationData.getVariableTypeFromLength` tests CONTOUR first**, and `getDataLength(CONTOUR)` throws
  (`SimulationData.java:2040-2056`, `solvers/CartesianMesh.java:889-890`); it is only a fallback.

---

## 2. Proposed v2 resources

All paths are in the **data** area, under `{job}` = `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}` (D-2,
D-22), and the same sub-resources under `{fd}` = `/api/v2/data/field-data/{fieldDataId}` for field data. DTOs in
`org.vcell.api.dto.data`, mappers in `org.vcell.api.mapping.data`. Tag: **Simulation data**.

### 2.1 Endpoints

| # | Method and path | operationId | Representations | Replaces |
|---|---|---|---|---|
| 3 | `GET {job}/info` (existing; additive fields, §2.2) | `getDatasetInfo` | JSON | — (adds `dimension`, `origin`, `extent`, `lengthUnit`, `meshes`) |
| 4 | `GET {job}/meshes/{meshId}` | `getMesh` | JSON | D5 (structure) |
| 5 | `GET {job}/meshes/{meshId}/volume-elements` | `getMeshVolumeElements` | Arrow; JSON under the cap | D5 (region map) |
| 6 | `GET {job}/meshes/{meshId}/membrane-elements` | `getMeshMembraneElements` | Arrow; JSON under the cap | D5 (membrane elements and metrics) |
| 7 | `GET {job}/field-values?variable=&timeIndex=[&subdomain=]` | `getFieldValues` | Arrow; JSON under the cap | D15 for stored variables and stored functions |
| 8 | `POST {job}/field-values/query` with a `FieldValuesQuery` | `queryFieldValues` | Arrow; JSON under the cap | D15 with the desktop's own functions (D-9) |
| 9 | `GET {job}/particles?timeIndex=[&species=]` | `getParticles` | Arrow; JSON under the cap | D13 |
| 4-9 | the same under `{fd}` (no #8, #9) | `getFieldData…` | | D5, D15 on an `ExternalDataIdentifier` |

Notes:

- **The mesh is a resource of the dataset, named by `meshId`** (P-2: `DatasetInfo` lists the meshes, each with the
  time range it covers; every numbered reference names its mesh). A finite-volume dataset has one mesh, `meshId` `0`.
  `meshId` is opaque to clients.
- **Structure and elements are separate resources** because they differ in size by orders of magnitude and in who
  needs them: the time-series pickers and `info` consumers need the regions (a few hundred bytes); a viewer needs the
  per-element tables (§1.4). Each has one response type (style §1.3).
- **`field-values` is one variable at one time** (D15's shape), named like `time-series` and `region-statistics`
  (time-series plan §3). No multi-variable batch: no caller reads several fields at once (§1.2), and each field is
  already the large unit.
- **Time is a `timeIndex`** into `info.times`, never a `double` (FM-4). The desktop maps its `double` to the index from
  the `info` it holds, by the same exact equality the server applies today (SD:899-909); the field viewer's
  nearest-time snapping (FVS:2286-2300) stays on the client.
- **Not in this group:** D21-D23 (VTU; FM-9, the desktop and field viewer keep RPC), line scans (D4) and time series
  (D16, D20) (next group), post-processing variables (D18, derived data), FEniCSx bundles (first design Q-2), whole
  results (D6-D8, Bulk results). `field-values` answers `400` for a post-processing or contour variable (§2.6).

### 2.2 Records

```java
// org.vcell.api.dto.data. Additive to DatasetInfo (style §6.1); null for non-spatial results.
//   Integer dimension; List<Double> origin; List<Double> extent; String lengthUnit ("um"); List<MeshSummary> meshes
record MeshSummary(String meshId, MeshKind kind, int fromTimeIndex, int toTimeIndex)   // inclusive range of info.times

// #4
record Mesh(String meshId, MeshKind kind, int dimension,
            List<Integer> size,            // elements per axis, [x, y, z]
            List<Double> origin, List<Double> extent,
            ElementCenters elementCenters, // how an element index maps to a position (FM-6)
            int volumeElementCount, int membraneElementCount,
            List<VolumeRegion> volumeRegions, List<MembraneRegion> membraneRegions,
            String meshVersion)            // also the ETag
record VolumeRegion(int index, String subdomain, double volume)
record MembraneRegion(int index, String membrane, int insideVolumeRegion, int outsideVolumeRegion, double area)
enum MeshKind { CARTESIAN, MOVING_BOUNDARY, CHOMBO, UNKNOWN }
enum ElementCenters { NODES, UNKNOWN }     // NODES: origin + i·extent/(N-1) per axis; the middle of the axis when N = 1

// #7, #8 (JSON form; the Arrow form carries the same data, §3)
record FieldValues(String variable, VariableKind kind, String domain, int timeIndex, double time,
                   String meshId, String subdomain,  // null when the whole mesh
                   String valuesVersion,              // also the ETag
                   List<Double> values)               // Float64 (style §2.3): null where missing, "NaN"/"Infinity" strings
record FieldValuesQuery(String variable, int timeIndex, String subdomain,
                        List<FunctionDefinition> functions)  // the desktop's own; time-series plan §5's record

// #9
record Particles(int timeIndex, double time, List<ParticleSpecies> species)
record ParticleSpecies(String name, int count, List<List<Double>> positions)  // [[x,y,z], …] (Float64)
```

- _As built in step 7 (#2422; defaults taken, for the lead architect to confirm):_ `FunctionDefinition` gains two
  optional fields, `domain` (the compartment or membrane, as the mesh names it) and `kind` (a field `VariableKind`),
  which the desktop's `AnnotatedFunction` carries (dataset-metadata design §2.6: "their domain and type are already
  set by the client"). The time-series plan's sketch had only `name` and `expression`, but evaluation follows the
  declared type (DSI sizes the result by it, `evaluateFunction`) and FM-5 masks by the domain, so without them the same
  `OutputContext` could not give RPC's values; a client that leaves `kind` out gets the kind the desktop's own rule
  (`SimulationSymbolTable.getFunctionVariableType`) gives without a domain (volume when nothing in the expression
  tells). `FieldValuesQuery.timeIndex` is an `Integer`, so a body without it is `400 required`, not time 0. Both
  records were not in the spec before this step, so neither change breaks a client.
- _Corrected in #2429:_ `FieldValues.kind` (and the Arrow form's `vcell.kind`) is the kind **of the values**, the
  kind of the block storage produced, as RPC D15 labels its `SimDataBlock`: for a function, the kind its evaluation
  produced. That is the declared kind except where the mesh has no elements of it: `DataSetControllerImpl.evaluateFunction`
  then evaluates the function over its arguments' kind, or over every volume element when it has none (Chombo's
  `KFlux_nm_cyt = 1.0`, declared `volume-region`, is 512 volume values: Chombo meshes have no region table; a membrane
  function on a mesh without membranes is volume values). `info` (and its `DatasetVariable.kind`) keeps the
  **declared** kind, as D1 (`getDataIdentifiers`, from the `.functions` file) lists it: it is metadata read without
  evaluating anything, and the evaluated kind depends on the mesh and the arguments; a client sizing or placing values
  takes the kind from the field values response, as the desktop's `toSimDataBlock` does.
- Names were checked against `tools/openapi.yaml` and the first group's records: none clashes (`Extent`, `Origin`,
  `Domain` are v1 schema names and are not used).
- **Element tables** (#5, #6) have one row per element, in element-index order, so a row number is the element index
  that field arrays and the time-series `index` points (P-1) use:
  - `volume-elements`: `region` (int32: the volume region; its subdomain is in `Mesh.volumeRegions`).
  - `membrane-elements`: `inside`, `outside` (int32 volume element indexes), `region` (int32), `neighbors` (four int32
    columns `n0`-`n3`, −1 for none), `area`, `normalX`, `normalY`, `normalZ`, `centroidX`, `centroidY`, `centroidZ`
    (float64, from `.meshmetrics`). `?columns=` selects columns; the desktop needs all of them to
    rebuild a `CartesianMesh`, a viewer needs `inside`, `outside`, `region`. _Built in step 5 (FM-3's note): there
    is **no default**; `columns` is required (comma-separated, any order, repeatable; answered in table order), and
    a request naming none is `400` code `required`. This said "(default all)"._
- **JSON element tables are column-major** (decided in step 3, #2380): one array per column, one entry per element
  in element index order, beside three scalars, `{"meshId": "0", "meshVersion": "…", "count": 236, "inside": [...],
  "outside": [...], "region": [...]}` (records `MeshVolumeElements`, `MeshMembraneElements`; a column not asked for
  is absent). Why: it is the Arrow record batch's own layout, so the two representations differ only in encoding; a
  column is one typed array for NumPy, pandas or a JS `TypedArray` without a transpose; `?columns=` drops whole
  arrays; and it is smaller than an array of row objects, which repeat every key per element. The design gave no
  reason against it. Membrane metrics the results did not store (`MembraneElement.AREA_UNDEFINED`, results without a
  `.meshmetrics`) are `null` in the metric columns, not the sentinel (style §2.3 rule 1).
  - **The viewer** (`webapp-viewer/data.js`, `toElementTable`, #2378) assumed this shape and needs no change: it reads
    `decoded.columns ?? decoded` and keeps the array-valued keys, so `meshId`, `meshVersion` and `count` are skipped.
    One caveat for later: it types a JSON column as `Int32Array` when every value is an integer, and `JSON.parse`
    reads `1.0` as `1`, so a **float** column whose values all happen to be integral (`area`, a normal component)
    would be typed as integers. The viewer asks only for `inside`, `outside` and `region` today; before it reads a
    metric column in JSON it should type columns by name (`MeshMapper.MEMBRANE_COLUMNS`: the first seven are int32,
    the rest float64).
- **Additions found necessary in step 3** (additive to the records above; the desktop could not otherwise rebuild the
  mesh `getMesh` answers, which `PDEDataViewer`, `PDEDataContextPanel`, `DataInfoProvider` and `MembraneDataInfo`
  read):
  - `VolumeRegion.subdomainHandle`: the compartment's handle (`getSubVolumeFromVolumeIndex`,
    `getVolumeRegionMapSubvolume`); the subdomain *name* is null for results without a `.subdomains` file.
  - `Mesh.subdomains`, a list of `MeshSubdomain(name, handle, insideSubdomain, outsideSubdomain)`: the `.subdomains`
    entries, compartments with their handle and membranes with their two compartments
    (`getMembraneSubdomainNamefromMemIndex`); null when the results have none.
  - `ElementCenters.CELL_CENTERS` (`origin + (i + 0.5)·extent/N`), sent for **moving boundary** meshes:
    `CartesianMeshMovingBoundary.getCoordinate` uses cell centres (§1.3), so `nodes` would misplace its elements.
    Finite volume meshes are `nodes`, as FM-6 says.
- **The mesh is rebuilt through `cbit.vcell.solvers.CartesianMeshFactory`** (vcell-core), which takes a finite volume
  mesh apart (regions, per-element regions, subdomain info) and builds one back, and whose `describe` writes
  everything a rebuild holds. Equivalence compares `describe`, because `CartesianMesh.compareEqual` ignores the extent
  and the region maps (step 3's tests show both gaps).
- **`kind`** is the first design's `VariableKind` (volume, membrane, volume-region, membrane-region, …).
- **No units on values**, as in the first design (results files store none). `lengthUnit` is VCell's fixed µm.

### 2.3 Wire formats (D-6, D-7)

**Bulk arrays are Apache Arrow IPC streams** (`application/vnd.apache.arrow.stream`), FM-1:

- A field is a single `float64` column `value` with Arrow's **validity bitmap** for missing values (style §2.3 rule 1),
  native NaN and ±Infinity, little-endian, in **one or more record batches** of at most 1 M values each (§4.3; corrected
  2026-12-01, step 2: this said "one record batch"). Readers read until the stream ends. Schema metadata (`vcell.*`
  keys) carries what the JSON form carries outside `values`: variable, kind, domain, timeIndex, time, meshId,
  subdomain, valuesVersion. So the stream is self-describing (style §2.4 rule 2).
- **Every stream declares its row count** (`vcell.rowCount` in the schema metadata; for a field, its number of values;
  `vcell.batchRows` gives the batch size), and **every reader checks it** (added 2026-12-01, step 2's review). Arrow's
  readers, Java's and pyarrow's, take a clean end of input at a message boundary for the end of the stream, so a hop
  (nginx, HTTP/2) that closes the client's response cleanly after an upstream abort would deliver a short result that
  reads as complete; the missing end-of-stream marker alone protects nothing. Java consumers (the desktop facade, the
  local viewer server's tests) read through `ArrowStream.read` in vcell-api-mapping, which throws
  `ShortArrowStreamException`; pyvcell and the hosted viewer sum the batches' rows and compare. The server also refuses
  to end a stream whose producer wrote a different count.
- Element tables are one record batch with the columns of §2.2; particles one batch with `species` (dictionary-encoded
  string), `x`, `y`, `z` (float64). _As built in step 5: index columns are non-nullable int32, metric columns
  nullable float64, and the schema metadata carries `vcell.meshId`, `vcell.meshVersion`, `vcell.rowCount` and
  `vcell.batchRows`. A table is written in batches of at most 1 M rows, as a field is, so it is one batch for any
  mesh up to 10⁶ elements and a 10⁷-element volume table does not need one 40 MB off-heap vector; readers read until
  the stream ends (`MeshMapper.volumeElementsFromArrow`/`membraneElementsFromArrow`, through `ArrowStream.read`)._
  _As built in step 8 (#2421): particles are one row per particle in the JSON form's order (species sorted by name,
  each species' positions in the results file's order); `species` is a non-nullable int32 column dictionary-encoded
  into the sorted species names (one dictionary, written before the first batch), `x`, `y`, `z` non-nullable float64;
  the schema metadata carries `vcell.timeIndex`, `vcell.time`, `vcell.species` (when one was asked for),
  `vcell.rowCount` and `vcell.batchRows`; batches of at most 1 M rows, as tables (this said "one batch"). Java reads
  it through `ArrowStream.readWithDictionaries` (`ParticlesMapper.fromArrow`), which checks the row count as
  `ArrowStream.read` does._
- **No Arrow buffer compression.** Compression is HTTP's: `Content-Encoding: gzip` when the client sends
  `Accept-Encoding: gzip` (vcell-rest already sets `quarkus.http.enable-compression=true`,
  `vcell-rest/src/main/resources/application.properties:44`; the Arrow media type is added to
  `quarkus.http.compress-media-types`). Every Arrow reader can then read every response without codec support, and a
  client on a fast network can skip it. Gzip measured 18-25 % of raw on smooth fields (§1.4); a shuffle filter would
  save another 20 % on those only, not worth a VCell-specific encoding.
  _Corrected after §7.4's first run (2026-12-03), with no change to the wire format:_ (1) Vert.x deflates each chunk
  of a response separately, ending it with a sync flush, and RESTEasy Reactive's default output buffer made a chunk of
  every 8 KB, which capped gzip at about 250:1 on a repetitive field (dev sim 260475134 `Bleach`, 10⁷ values: 323 KB,
  where gzip -6 of the whole body is 123 KB). `quarkus.resteasy-reactive.output-buffer-size` is 1 MiB, so it is
  124 KB, at the same level (6) and less CPU. Multi-chunk bodies exposed a Quarkus 3.5.2 race that can hang an HTTP/2
  response until the idle timeout (fixed upstream in 3.7.2); `org.vcell.restq.http.ResponseDrainWakeup` works around
  it until the upgrade (2026-12-04). (2) The field writer left a missing value's slot holding the previous
  batch's value there (Arrow leaves a null slot undefined, and one buffer serves every batch); no reader sees it, but
  gzip carries it: sim 256398845 `Dark` (90 % missing) gzipped to 7.56 MB, 4.05 MB with the slots 0.0 (RPC: 4.16 MB).
  Missing slots are now 0.0.
- **Why Arrow, against the style guide's candidates** (§2.4 item 5):

| Requirement (style §2.4) | Arrow IPC | Zarr / N5 chunks | Raw float64 + JSON header |
|---|---|---|---|
| IEEE-754 with native NaN/±Inf | yes | yes | yes |
| missing separate from numbers | validity bitmap | a second mask array by convention (`fill_value` is a sentinel) | a VCell bitmask convention |
| self-describing (type, shape, order, byte order, request) | schema + metadata | `.zarray`/`attributes.json`, but one HTTP request per chunk plus one for metadata | VCell's own header |
| maintained readers in Java, Python, JS; NumPy zero-copy | arrow-vector, pyarrow, apache-arrow (JS) | zarr-python, n5-zarr; JS readers less used | custom code in each |
| streams large results | record batches | chunks | one block |
| spiked | **passed** in Java and Python (style §2.5) | used by exports (`N5Exporter`) | — |

  Zarr remains the right format for **whole-result downloads** (the Bulk results group and the existing N5 export),
  where a client wants random access to chunks of a 4-D array; one field at one time is a single array and gains
  nothing from chunking.
- **JSON is the other representation of the same resource**, chosen by `Accept` (style §2.4 rule 3), for small
  results and browsers' convenience. _Corrected in #2407's review: the choice is **exactly RESTEasy Reactive's
  negotiation** over `@Produces({application/json, Arrow})` (that order, an architecture rule), because the framework
  picks the response's writers by its own negotiation and a different choice sent a body that was not what its
  `Content-Type` said. So the highest client quality wins; at equal quality a named type beats a wildcard and between
  named types JSON comes first (`arrow, json` is JSON; a client preferring Arrow sends
  `arrow, application/json;q=0.5`, as the hosted viewer does); no `Accept` is JSON; `406` for nothing acceptable, for
  `application/*` (which the framework negotiates as octet-stream), and where the header gives the framework's choice
  `q=0`._ Above **100,000 values** (FM-2) the JSON form answers `413 too-large` naming the
  Arrow media type; Arrow has no cap below the hard limit (§4.3).
- **The mesh (D-7) is option (a), a VCell mesh DTO, in the shape of option (c)'s raw grid**: structure as JSON, the
  per-element tables as Arrow or JSON. It is the "raw representation" the field viewer's settled design asks for
  (regular grid + region labels; [`salad-3d-renderer-design.md`](salad-3d-renderer-design.md) §8.10, §8.13), from which
  the client builds its grid and smooths with vtk.wasm. **Not VTU** (option b): for finite volume the VTU is a derived,
  smoothed product built by Python into storage (§1.5), and the field viewer's finite-volume path does not use it
  (it builds its grid from D5, FVS:2240-2274). **Not the field viewer's `/grid`** (option c as is): explicit points and
  cells per domain are 5.7× the field they carry (`docs/3d-renderer-design.md`, "1.23 MB of geometry against 262 KB
  of field"), while the region labels they are built from gzip to 300-400 B per ~10⁴ voxels on the fixtures (§1.4).

### 2.4 Partial reads

- **A variable at a time index** is the unit (#7).
- **One subdomain** (`subdomain=<name>`): only the elements of that subdomain (a volume subdomain's voxels, or a
  membrane's elements), in ascending element index, with no missing values for being outside the domain. This is what
  the field viewer's `/field` serves today (one domain's cells, FVS:1236-1283), and what a hosted viewer needs per
  domain. The element list is the mesh's (§2.2), so the client knows which element each value belongs to.
- **Not offered:** element ranges and HTTP `Range` on the Arrow stream. No caller reads part of a domain; the
  time-series group's `ElementRanges` (P-2) covers drawn regions of interest.

### 2.5 From each RPC call to v2

| RPC | v2 | On the desktop (`vcell-api-mapping`, both ends) |
|---|---|---|
| D5 `getMesh` (finite volume, field data) | #4 + #5 + #6 (all columns) | a `CartesianMesh` rebuilt by a new factory in vcell-core (its fields are protected); equivalence by `CartesianMesh.compareEqual` (it is `Matchable`) |
| D5 `getMesh` (MovingBoundary) | #4 | `CartesianMeshMovingBoundary` holds only dimension, size, origin, extent (`CartesianMeshMovingBoundary.java:100-107`) |
| D5 `getMesh` (Chombo) | — | RPC kept (FM-8) |
| D15 `getSimDataBlock`, a stored variable or a stored function | #7 | `SimDataBlock(PDEDataInfo(owner, id, var, time, modified), double[], VariableType)`; missing values filled per FM-5; `modified` from the stream metadata |
| D15 with the desktop's own function | #8, the `OutputContext` functions in the body | as above |
| D15, post-processing or contour variable | — | RPC kept (§2.6) |
| D13 `getParticleDataBlock` | #9 | `ParticleDataBlock` from species → positions (a new constructor; today it is built from files only, `ParticleDataBlock.java:47`) |
| D21, D22, D23 | — | RPC kept (FM-9) |

### 2.6 Status codes and problem types

New catalogue entry (additive, style §9.3), the one the time-series plan already named (§5):

| Slug | Status | When |
|---|---|---|
| `too-large` | 413 | the JSON form would exceed its cap (the problem names the Arrow media type), or any form would exceed the hard limit (§4.3; the problem points to an export) |

Existing types:

- `validation-failed` 400: `timeIndex` not in `info.times` (code `out-of-range`), unknown `variable` or `subdomain`
  (`unknown-name`), `subdomain` of another kind than the variable's domain (`wrong-domain`), a contour variable or a
  point function (`unsupported-variable`; post-processing variables are served since VD-5, stored point variables since
  FM-20, and a `subdomain` with either is `invalid-value`), a non-spatial dataset (`not-spatial`), a function body
  in #8 that fails to parse or bind (`expression-rejected` as a code here; the time-series group decides whether it is
  a type), more than 50 functions (`too-many`). A body over 64 KB is `413 request-too-large` and the work limit `413
  too-large` (_2026-12-10, CD-106_).
- `not-authenticated` 401, `not-found` 404, `no-results` 404 and `service-unavailable` 503 + `Retry-After`: exactly as
  the first design (§2.4), including the anonymous switch (§4.1).
- `not-found` 404 also for a `meshId` the dataset does not have.
- _Added in step 5 (defaults taken, for the lead architect to confirm):_ `validation-failed` 400 code
  **`unsupported-mesh`** (field `meshId`) for a mesh `info` lists but this API does not serve: a Chombo mesh on all
  three endpoints (FM-8), a moving boundary mesh's element tables (its structure is all, §3), and a finite volume mesh
  with contour elements or without regions; following `unsupported-variable`'s pattern ("until its group"). For
  `membrane-elements`, `columns` naming none is code `required` and a name that is not a column `unknown-name`. A
  non-spatial dataset has no mesh, so any `meshId` is `404 not-found`, as is a spatial one with no saved time yet
  (`info.meshes` is empty). The JSON cap counts **values, rows × columns** (a 3-column membrane table fits where the
  14-column one does not); `field-max-values` counts rows.
- _Added in step 6; decided 2026-12-03 (lead architect, defaults accepted, FM-19):_ for `field-values`, a missing or empty
  `variable` or `timeIndex` is code `required`, a `timeIndex` that is not a whole number and an empty `subdomain` are
  `invalid-value`, all before the dataset is resolved; a negative `timeIndex` is `out-of-range`. A stored function
  whose evaluation fails is `500 internal-error`. _#2415 review:_ `variable`, `timeIndex` or `subdomain` sent more
  than once (even with the same value) is `invalid-value`, before resolution; the mesh endpoints' `columns` is a list
  and reads every occurrence, these are single values.
- _Added in step 7 (#2422; defaults taken, for the lead architect to confirm):_ for `field-values/query`, the body is
  checked before the dataset is resolved, then against the dataset and its mesh before any block is read. Codes:
  `variable` or `timeIndex` missing, or a function without a name or expression, `required`; an empty `subdomain`
  or `domain`, a name that is not an identifier (`[A-Za-z_][A-Za-z0-9_]*`) or is reserved (`t`, `x`, `y`, `z`, the
  math functions, `vcRegion…`, `normalX`/`normalY`, names ending `_INSIDE`/`_OUTSIDE`), and a `kind` without field
  values, `invalid-value`; a name given twice or that the results already have, `duplicate`; an expression that does
  not parse (also one nested so deep the parser would overflow its stack), that calls a function other than the
  built-in math functions and `vcRegionVolume`, `vcRegionArea`, `normalX`, `normalY`, `vcGrad`, that uses a name
  neither the results' (field variables, stored functions, their `_INSIDE`/`_OUTSIDE`) nor the query's, or that uses
  functions in a cycle, `expression-rejected`; a function storage cannot evaluate (a region size the results do not
  store, the moving boundary fixture's §1.4 failures) `expression-rejected` on `variable`, a `400`, where a stored
  function's failure is `500` (FM-19): the expression is the client's. Over 50 functions is `too-many`; an expression that with
  its functions substituted has over 10,000 operations or 250 levels is `413 too-large` with code `too-many` on
  `functions[i].expression` (_a work cap, lead architect 2026-12-10, CD-106; it was `400`_); a body over 64 KB (by
  `Content-Length`, before the body is read) is `413 request-too-large`, and an evaluation over the work limit (§4.3)
  `413 too-large` (_2026-12-10, lead architect, CD-106; both were `too-many`_). _The checks and limits of #8 are kept
  (lead architect, 2026-12-10, CD-11; the complexity limit answers `413`, above), with their deviations from RPC: RPC evaluated a function whose kind has no
  elements on the mesh, which #8 refuses (`400 invalid-value`), and RPC had no `411`._ A domain is checked against the mesh only where the mesh names its subdomains (finite volume), as
  FM-5 masks only there; `unknown-name`/`wrong-domain` on `functions[i].domain`. Malformed JSON is the framework's
  `400 bad-request`, another body type `415`, a body without `Content-Length` (chunked) `411` before it is read
  (#2422 review: it could otherwise be read up to the server's 20 MB before being refused), and a caller without a token
  where anonymous reads are off `401` before the body is read. `_INSIDE`/`_OUTSIDE` only of a stored volume or
  volume-region variable (RPC's `simplifyFunction` cannot substitute them of a function), `expression-rejected`.
  **Field data functions (`vcField`, `field`) written in the request are refused** (`expression-rejected`, on the
  function that writes them), in any function of the body, also one used only through another of the body's functions:
  they would name the owner's field data, which DM-17 lets only the owner and admins read. _Decision A (lead architect,
  2026-12-03; built in this change):_ a **function stored with the results that reads field data may be used** by a
  query's function (`h = fieldFn * 2`, directly or through another body function): its `vcField` enters only through
  the stored function's expansion, and is read as `GET …/field-values` (#7) reads that stored function (the results'
  owner's field data, `FieldDataLookup`, #2427), reserved and counted in the work limit (§4.3). Until then such a
  query was `400`, though RPC evaluates it. _Decided with it (2026-12-03):_ a reader of **shared or public** results
  may get values derived from the owner's field data through the owner's stored functions, on #7 and #8 as on RPC;
  accepted under the **reachability rule**: only field data the owner's own stored functions reference is reachable,
  never field data the caller names, so it is not a DM-17 violation. All functions of a
  body are checked, also when the variable asked for is not one of them (RPC ignores a bad function it does not
  evaluate).
- _Added in step 8 (#2421; defaults taken, for the lead architect to confirm):_ for `particles`, the query is
  validated as `field-values`' is, before resolution: a missing or empty `timeIndex` is `required`, one that is not a
  whole number `invalid-value`, an empty `species` `invalid-value`, either sent twice `invalid-value`. **Results
  without particles answer as `field-values` answers non-spatial results** (`400 validation-failed`): code
  `not-spatial` for non-spatial results, and a new code **`no-particles`** for spatial results whose `info.outputs`
  has `particles: false` (field `timeIndex` for both, the parameter naming what is asked for); a time index outside
  `info.times` is `out-of-range`. A `species` with no particle at that time is **not** an error: `200` with no species
  (a species absent at one time may be present at another, and the server cannot tell an unknown name from an absent
  one without reading every time). A particle file missing for a time `info` lists is `500 internal-error`, as a
  stored block that cannot be read.
- `If-None-Match: *` takes the read path (it matches only a representation that exists), so it meets every check a
  read meets: on `field-values` and the element tables, `*` with `Accept: application/json` for a result over the
  JSON cap is `413 too-large`, not `304`, because the JSON representation does not exist for it. Kept as is (#2415
  review): it is the mesh endpoints' behaviour and what "only a representation that exists" means.
- `406` (`about:blank`) for an `Accept` the resource cannot produce.
- `internal-error` 500: a stored block that fails to read is logged with the dataset and returned as 500, never as a
  partial array.

---

## 3. Every solver family

| Family | In this group | Deferred, and why |
|---|---|---|
| **Finite volume** | mesh #4-#6, field values #7/#8 (volume, membrane, region variables, stored and client functions), particles #9 | contour variables and contour elements (no live solver writes them that we know of; counted on dev in step 1); post-processing variables (derived-data group) |
| **Field data** | mesh #4-#6, field values #7 under `{fd}` | — |
| **MovingBoundary** | `Mesh` with `kind` `moving-boundary` (grid only; `meshes` in `info` lists one mesh covering every time), field values #7 (the full raster) | the moving front's geometry (D21-D23, one VTU per saved time): FM-9 |
| **Chombo** | field values #7 (the view-level array; the sentinel is **missing**, `null`, not NaN, style §2.3 rule 3) | its mesh (D5) and VTU (D21-D23): a retired solver whose mesh structure has no other consumer than the field viewer's VTU path (FM-8) |
| **Smoldyn particles** | #9 (finite volume results with Smoldyn output files, `info.outputs.particles`; built in step 8) | — |
| **SpringSaLaD, non-spatial** | — | Bulk results (D6-D8) |
| **FEniCSx bundles** | — | (also the molecule positions that hybrid PDE/particle bundles record, #2160: not served by #9, step 8) first design Q-2, decided 2026-12-01 with plan §7's option C: `info` describes bundles and v2 gives no raw bundle file access ([`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) HV-6). A bundle already stores Arrow-compatible `(T, N)` float64 rows, so a later `field-values` for bundles is a re-framing, not a conversion |
| **COMSOL** | — | dead (§1.3) |

---

## 4. Access, errors, limits, back-pressure

### 4.1 Access

Exactly the first design's matrix (§2.5) for every endpoint here: owner, group member through a linking document,
anyone through a public version (including a public version linking a same-owner child, DM-3), admin (DM-14);
unlinked login reads as anonymous (DM-15); field data owner and admin only (DM-17). The same resolution steps
(first design §2.7: validate, simulation row, `canReadResults`, job index, data simulation, latest job row with
`hasData`) run **before** any storage read, and a dataset without `hasData` is `404 no-results` without touching
storage (DM-7).

- **Anonymous reads** follow DM-22: `vcell.api.data.anonymous` (on by default; dev and stage on) covers these
  endpoints too, and **production keeps it off until D-20's rate limits exist** (vcell-fluxcd's prod config sets
  `VCELL_API_DATA_ANONYMOUS=false` before any prod release carries a data endpoint). Field values are the endpoint
  crawlers would cost most on (§4.3), which is why D-20 must weight them (style §8.3: cost-weighted limits).
- **Guests.** A desktop guest calls v2 without a token, as in the first design (§5.1 item 5). This widens today's
  guest access from D5 and D15 to D13 as well; D13 is a read of the same public results.

### 4.2 The read path

```
validate → simulation row → canReadResults → job index → data simulation, job row (hasData)    [database, as group 1]
→ If-None-Match? compute the version from stat()s only → 304
→ take a data worker (and a secondary permit if needed) and a byte reservation (§4.3) → read → write the stream
```

The version (§5.2) is computed from `stat`s on the worker pool, so a revalidation costs the database steps and a few
`stat`s, never a block read.

### 4.3 Limits and back-pressure

The first design's worker pool and timeout bound **threads**; fields add **memory**. A 10⁷ field is an 80 MB `double[]`
on the heap (DSI reads the whole block, `DataSet.java:102-111`), and 16 workers reading such fields at once would hold
1.3 GB, more than rest's 1000 Mi.

| Setting | Default | Effect |
|---|---|---|
| `vcell.api.data.field-max-values` | 16,777,216 (128 MB of float64) | a field, element table or particle set larger than this is `413 too-large` before it is read (the block size is in the `.sim` header, `DataBlock`; the mesh size in the mesh); the problem points to an export. _A particle set's size is in no header: it is counted while the text file is read, which stops at the limit (step 8)_ |
| `vcell.api.data.json-max-values` | 100,000 | the JSON form's cap (FM-2) |
| `vcell.api.data.arrow-max-bytes` | 268,435,456 (256 MB) | limit of all off-heap Arrow memory (step 2). Arrow's buffers (`arrow-memory-unsafe`) are outside the heap **and** outside `MaxDirectMemorySize`, so this is their only bound; a response that cannot allocate before sending anything is `503` + `Retry-After: 10`, after that it is aborted. Stage B sizes it with the pod |
| `vcell.api.data.inflight-bytes` | 256 MB in stage A (rest has 1000 Mi), sized to the pod in stage B | a read reserves, before it reads anything and without waiting, every array it and its response will hold: `8 × values` for the field and its masks; **for a function of k arguments, k + 1 arrays while it is evaluated**, each argument at its own size (a membrane function of `X_INSIDE`/`X_OUTSIDE` or of a volume variable holds volume-sized blocks, and each distinct `vcField(…)` call, which `getSymbols` does not list, one mesh-sized array of resampled field data), dropped after the read; a subdomain's copy and element list; the JSON form's boxed values or the Arrow batch (below). None free is `503` + `Retry-After` at once, like a full worker pool (DM-9); more than the whole budget is `413`. `field-max-values` applies to the largest array the evaluation holds. A field whose size the mesh does not give before the read (Chombo and moving boundary non-volume kinds, and, since #2429, a function of a kind the mesh has no elements of, which evaluation sizes by its arguments' kind or the volume instead: sized by the declared kind it reserved nothing for a volume-sized array) is reserved at its **upper bound** before the read: `field-max-values` values (and at most `json-max-values` boxed values for the JSON form), but **at most a quarter of the budget** (review of #2394: the whole upper bound, about 155 MB of 256 MB, let two such reads refuse each other and steady volume traffic starve them), so it is `503` before the read only when not even that is free; the reservation is resized to the size read once its size checks pass, `503` if the budget cannot take it then and `413` only if the field is larger than the whole budget. Their meshes cannot give a cheap exact bound without reading what must not be changed (row 3 (a)). _Corrected 2026-12-02 (step 4's review): this said "twice for functions"; round 9: a field of unknown size reserved about 0 bytes and was read whole before any check_ |
| `vcell.api.data.field-cache-bytes` | 64 MB | §5.1 |
| `vcell.api.data.workers`, `.secondary-workers`, `.timeout` | as the first design (16, 4, 30 s) | the timeout covers the read, not the client's download |
| #8 body | 64 KB, 50 functions | a body over 64 KB `413 request-too-large` (_2026-12-10, CD-106; was `400 too-many`_); more than 50 functions `400 too-many` (a count inside a request of valid size) |
| `vcell.api.data.function-max-work` (step 7) | 500,000,000 | the work of evaluating a client function: its operations, with every function it uses substituted (each expression at most 10,000 operations and 250 levels deep), times the field's values (the volume grid's size where the mesh does not give it), plus (#2422 review) one unit a value of each argument block read, the stored functions' and the function's operations once per lookup storage makes (one for the function, one per argument), and a membrane-region function's scan, regions × membrane elements per `_INSIDE`/`_OUTSIDE` argument; over it is `413 too-large` (_2026-12-10, lead architect, CD-12 with CD-106: every work cap answers `413`, as the time-series work limit; it was `400 too-many`_), checked before any block is read. Measured at about 3.5 ns an operation a value in VCell's evaluator, so at most about 2 s of one worker: a read the request gives up on cannot be stopped (DM-9), so this limit, not the worker timeout, bounds the worker's time. Its memory is the read's reservation, as a stored function's (k + 1 arrays). _Default taken in step 7; the design named P-5's "cost" limit but no number_ |

- **Streaming.** The response is written from the `double[]` in record-batch chunks of 1 M values, so the server holds
  the array once, not an encoded copy; the reservation is released when the stream ends or the client disconnects.
  **Step 4's `inflight-bytes` reservation must count the off-heap batch buffer too**, not only the heap array: one
  batch of 1 M float64 values with its validity bitmap is about 8.1 MB off-heap (Arrow rounds allocations up to a power
  of two, so reserve 16 MB per stream), held for the whole stream; `arrow-max-bytes` above is the backstop, not the
  budget.
  RPC holds three copies (§1.1).
- **A slow client** holds its reservation while it downloads. vcell-rest sets no `quarkus.http.idle-timeout`
  (`application.properties` has none), so Quarkus's default of 30 minutes applies; step 4 adds a per-response write
  deadline, `vcell.api.data.write-timeout` (5 min), after which the stream is closed and the reservation released.
  A response whose writing has not **started** within `vcell.api.data.unwritten-timeout` (60 s) of the read (an Arrow
  body that is never written) is released then; a stream, or a JSON body, is built once. vcell-rest refuses to start
  unless `unwritten-timeout` is at least `vcell.api.data.timeout` plus 10 s (a read may take the whole worker timeout
  before its response can start) and at most `write-timeout` (`FieldReadSettingsCheck`).
- **A read the request gave up on** (the worker timeout, §4.2) cannot be interrupted (a hard NFS mount, DM-9): it goes
  on until storage answers, its reservation is released when the request gives up, so the memory it then allocates is
  **not counted** until it finishes. What it read **is** cached, within the field cache's own budget, so the client's
  retry is answered from the cache instead of waiting on the slow storage again. _(Step 4's first review had it not
  cached; the second review reversed that.)_
- **No server-side reduction** (striding particles, subsampling fields): the field viewer's `/particles?max=` striding
  (FVS:1917) stays in the client (D-4: cheap reductions on the client), FM-7.

---

## 5. Caching

### 5.1 Server

| Cache | Key | Bound | Note |
|---|---|---|---|
| `SimulationData` (the existing `Cachetable`) | dataset | `vcell.api.data.cacheBytes` | unchanged; holds the mesh |
| **field blocks** (new) | (data simulation, job, variable, timeIndex, block version) | `vcell.api.data.field-cache-bytes`, weighed at `8 × values`; 20-minute expiry; single-flight loads | stored variables **and** functions (a function costs 5× a stored read warm, §1.4). Fields over a quarter of the budget are not cached |
| mesh element tables | (data simulation, job, mesh version) | counted in the field-block budget | built from the cached `CartesianMesh`; a viewer reads them once per dataset. _Not built in step 5: each response builds its tables in one pass over the mesh the `Cachetable` already holds (no storage read), so a cache would keep a second copy of what the mesh holds; the response's arrays are counted in `inflight-bytes` instead_ |

- **DSI's own block caching is switched off for the v2 controller** (it shares the `Cachetable` with datasets, §1.1):
  a constructor flag sets `dataCachingEnabled = false` (DSI:151, 2734). The data service is unchanged.
- The `DatasetInfo` cache, simulation-row and access caches are the first design's (§4.1).

### 5.2 HTTP

- **`valuesVersion`** (the field's `ETag`) hashes: data simulation key, job index, latest task id, variable,
  timeIndex, subdomain, representation (Arrow or JSON, and a representation version constant), and the storage
  fingerprint of **that time's** files: the `.sim` (or zip) length and modification time, which is what DSI already
  uses as the block's time stamp (SD:372-376), plus `.functions` for functions and #8's body hash for client
  functions. A live run that saves a new time does **not** change an earlier field's version, so a viewer scrubbing
  through earlier times revalidates with `304`.
- **`meshVersion`** hashes the `.mesh`, `.meshmetrics` and `.subdomains` fingerprints (MovingBoundary: the `.h5`),
  the columns, and the representation.
- **`Cache-Control: private, no-cache`** on every response (DM-13): revalidation re-runs the access check. `Vary:
  Accept, Accept-Encoding`. `304` carries the `ETag` and no body.
- **#8 is a `POST`** and is not cacheable by HTTP; the server's field cache still serves repeats (key includes the
  body hash). _As built in step 7:_ the response has `Cache-Control: private, no-cache` and `Vary` like #7, the
  `valuesVersion` in the body (or the Arrow metadata), and **no `ETag`**; conditional headers are ignored. The hash is
  of the query's functions (names, parsed expressions, domains, kinds), so the same functions in another body's layout
  share an entry; a query for a stored variable or function is #7's read and cache entry, whatever functions it defines.

### 5.3 Desktop

The facade keeps a small LRU of fields with their `ETag`s (32 MB) and revalidates. It removes the duplicate block read
when a dataset opens (§1.2): the second read is a cache hit after one `304`. Meshes are kept per (dataset, `meshVersion`),
so a job change or a function edit no longer re-reads the mesh.

---

## 6. Migration

### 6.1 Desktop (D-24)

> **Amended 2026-12-02 (plan D-25, the lead architect): the desktop has no RPC fallback.** It never retries a failed
> v2 call over RPC (not on transport errors, `5xx` or `401`, in any session, signed in or not), and it does not read
> `GET /api/v2/capabilities` to choose between v2 and RPC: it uses v2 for every call that has a v2 endpoint. What
> has none (Chombo meshes, post-processing and contour variables, merged datasets, the VTU calls) stays on RPC as its
> only path. Desktop installers ship in lockstep with the server version. The capability and fallback text below is
> superseded; step 9 (§9) is not built, so it is built to D-25. pyvcell and the hosted viewer may still read the
> feature groups.

- **Capability:** once per session from `GET /api/v2/capabilities` (DM-12), feature groups `data.mesh`,
  `data.field-values`, `data.particles`, each switched independently. _Superseded for the desktop 2026-12-02 (D-25):
  no capability check; the groups stay listed for other clients._
- **Facade:** LDSCM's `getMesh`, `getSimDataBlock`, `getParticleDataBlock` for `VCSimulationDataIdentifier` and
  `ExternalDataIdentifier` call v2 and map back (§2.5), with the group 1 rules: 404 final, per-call fallback to RPC on
  transport errors, `5xx` and `503`, `400` reported. _Amended 2026-12-02 (D-25): no per-call fallback; those failures
  are reported._ Chombo meshes, post-processing and contour variables, merged
  datasets (DM-16) and all VTU calls stay on RPC; the facade decides from the cached `DatasetInfo` (`format`, variable
  `kind`, `functionOrigin`).
- **Functions.** If the requested variable is one of the `OutputContext`'s functions and not stored with the results
  (the `info` variables), #8 with the `OutputContext`'s functions in the body; otherwise #7. Duplicate-name checks as
  in the first design §2.6.
- **Arrow on the desktop.** The facade reads Arrow with `arrow-vector`, which needs
  `--add-opens=java.base/java.nio=ALL-UNNAMED` (style §2.5 rule 5): added to the install4j vmoptions and the dev
  launch scripts in step 2. _Decided 2026-12-02 (lead architect): a desktop JVM without the flag is misconfigured._
  Arrow reads then fail with one clear message saying how to fix it (add the flag); there is no JSON or RPC fallback.
  (This said before: "Without it the facade falls back to JSON under the cap and RPC above it, and logs once"; the
  RPC part was superseded by D-25, and what the desktop did above the cap without Arrow was left open.) The facade
  asks `ArrowStream.available()` (vcell-api-mapping), which answers false instead of throwing, because Arrow's
  allocator is created on first use, not when the class loads. It reads every stream through `ArrowStream.read`, which
  checks `vcell.rowCount` (§2.3).
- **Gate:** the facade switch ships only after §7.4's measurements meet the budget.
- _As built in step 9 (#2428, with dataset metadata step 7; defaults taken, for the lead architect to confirm):_
  - **Where.** vcell-apiclient `SimulationDataV2Facade`, which `LocalDataSetControllerMessaging` now calls for D1, D2,
    D3, D5, D13, D14, D15 and D24 (the method bodies' RPC calls are its `Legacy` side); `SimulationDataClient`, the
    seam of the v2 calls, written over the generated client's HTTP client, base URI and interceptors (so the session's
    sign-in, 401/426 watches and `SignInOnlyOperations` apply), not over the generated `SimulationDataApi`, which reads
    JSON only. #5-#9 are asked for with `Accept: application/vnd.apache.arrow.stream` alone and
    `Accept-Encoding: gzip`, gunzipped by the client (the JDK client does not), and decoded while they arrive; #1 and
    #4 are JSON. Read timeouts (until the response's headers): 30 s for #1/#4, 60 s for the bulk reads (over the
    worker timeout, so a stalled storage is the server's `503`).
  - **Connections** (_added after §7.4's first run, 2026-12-03_). The session's client builds its `HttpClient` once
    (`SharedHttpClientApiClient`, vcell-restclient; the default client and the signed-in `AuthApiClient`), so calls
    reuse their connections. The generated `ApiClient.getHttpClient()` builds a new one per call, and every v2 call
    asked for one: each read paid a TCP and TLS handshake, measured from a workstation to dev at 92-99 ms for a small
    field against 34-35 ms on a reused connection (curl: 26-31 ms). That was the fixed 50-60 ms per read of the first
    run (three times over for a mesh); HTTP/1.1 against HTTP/2, the Arrow decode (1-2 ms once Arrow's allocator
    exists; about 200 ms for the JVM's first stream) and the body watchdog were not material.
  - **A mesh's three requests** (_same date_): without a cached mesh, #5 and #6 are asked for alongside #4 (their mesh
    id is `info`'s summary's); with one, after #4's revalidation (a `304` needs neither), the two together. A
    structure failure abandons the table reads; tables of another `meshVersion` are refused as before.
  - **What goes over v2.** Only a `VCSimulationDataIdentifier` (exact class): field data, merged datasets and
    `VCSimulationDataIdentifierOldStyle` stay on RPC. D5: results whose `format` has a mesh here (finite volume,
    moving boundary) over #4 (+ #5, #6 with all columns for a `cartesian` mesh); Chombo (FM-8), COMSOL and
    non-spatial results, and a mesh kind other than `cartesian`/`moving-boundary`, on RPC. D15: formats with fields
    (`FIELD_FORMATS`); a variable `info` lists, of a kind in `FIELD_KINDS` and not a post-processing function
    (`functionOrigin`), over #7; any other kind (post-processing, contour, non-spatial, point, undetermined) on RPC
    (_post-processing (G2 (a)) and a stored point variable (FM-20) over #7 with #2554_);
    an `OutputContext` function not stored with the results over #8. D13: formats with a mesh, over #9.
    **Default taken: a finite volume mesh the server answers `400 unsupported-mesh` for** (contour elements, no
    regions, §2.6) **goes to RPC**: `info.meshes` does not tell it apart from a served one, so the facade decides from
    the server's answer for that one code. This is the only place the facade chooses RPC after a v2 answer; every
    other `400` is reported. _Decided 2026-12-10 (lead architect, contract defaults CD-20): kept, with the facade's
    caches and timeouts, as a **named exception to D-25** (no RPC fallback) until Chombo and contour meshes are on
    v2._ _Superseded 2026-12-16 (lead architect): refused locally, no RPC call._ The facade refuses that mesh
    (`UNSUPPORTED_MESH_REFUSED`), contour variables and the other D15 kinds without field values here
    (`refusedVariable`), other mesh kinds, Chombo field data's mesh and unknown formats, each with a message saying
    what is not available for this kind of data and why; with `vcell.desktop.dataV2` off they are RPC's, as before.
    D-25 has no named exception left (3D viewer data design §10).
  - **#8's body** (row 9): the requested function and the `OutputContext` functions it uses, transitively (a name in
    its expression that names another `OutputContext` function), in the `OutputContext`'s order, each with its
    domain and kind (`queryOf`). _Corrected in #2428's review:_ a clashing `OutputContext` is read as RPC reads it
    for D15 (`SimulationData.getFunction` logs the clash and keeps the functions added before it): a stored variable
    or function of the clashing name is read as stored (#7), an `OutputContext` function after the clash is refused
    (RPC cannot find it either), and #8 sends only functions added before the clash; of two functions of one name, the
    first. D1 still refuses the clash, as RPC's D1 does. The first version refused D15 too.
  - **Time.** The desktop's `double` is matched by `Double.equals` against the cached `info.times` (the equality of
    `SimulationData`'s `HashMap<Double, Integer>`). A time not there revalidates `info` once (a live run may have
    saved it since), then fails with RPC's message (`data at time=… not found`; particles:
    `particle data doesn't exist for time = …`). An answer whose `time` is not the one asked for (the simulation was
    re-run, so the index names another time) revalidates `info` and reads once more, then fails.
  - **Values.** Missing values are filled with `fillFor(format)` (0.0; NaN for Chombo). The block is read straight
    from Arrow (`FieldValuesMapper.blockFromArrow`, new: no boxed value per element). The block's time stamp
    (`PDEDataInfo`) is 0: the desktop never reads it (only the data service's caches do), and the wire carries none.
  - **Caches (§5.3).** `DatasetInfo`: the last one of each of 64 datasets with its `ETag`. **Default: the metadata
    calls (D1, D2, D3, D14, D24) use it for 1 s, then revalidate** (`If-None-Match`), so a viewer opening a dataset
    makes one request and each later `getDataSetTimes` of a live run one revalidation; the bulk reads use the cached
    one without revalidating and read it again only on a miss (time, variable, mesh) or a mismatched answer; of two
    concurrent reads, the answer to the later request is kept. Meshes (_weighed since #2428's review, which found 8
    meshes held whatever their size_): at most 8 datasets within 32 MB, each weighed at 4 bytes a volume element and
    112 a membrane element plus 4 KB (estimated from `MeshRegionInfo`'s and `MembraneElement`'s fields, not measured),
    a mesh over the budget (a 10⁷-voxel one) not kept, with #4's `ETag`; each `getMesh` revalidates #4 and a `304` answers the
    same `CartesianMesh` instance (the desktop already shared one per data context; the rebuilt mesh holds no
    compressed bytes, so `inflate` never replaces its fields). Fields: #7 only, 32 MB weighed at `8 × values`, least
    recently used first, a field over 8 MB not kept, keyed (dataset, variable, time index) with its `ETag`; the
    caller gets a copy on a `200` and on a `304`, since viewers may change the array. **#8 is not cached**: its answer
    has no `ETag`, so a copy could not be revalidated and would outlive a re-run; the server's field cache keys it by
    the functions' hash, so a repeat costs a transfer but no storage read or evaluation. Particles are not cached.
  - **Failures (D-25).** No RPC fallback, no retry, no capability check. `404 not-found` is an
    `ObjectNotFoundException`; `404 no-results` and every other failure (`400`, `401`, `403`, `5xx`, `503`, no answer,
    a short or malformed body, a body that stalls) a `DataAccessException` with the problem's text. _Added in #2428's
    review:_ `HttpRequest.timeout` covers only the wait for the headers, so a body that receives no byte for 30 s
    (`BODY_STALL_TIMEOUT`) is closed by a watchdog and the read fails; a body whose gzip header cannot be read is
    closed. A `401` is not retried after a token
    refresh (nothing in the facade or the client retries). A session that is not signed in reads public results
    anonymously; where the site has anonymous reads off, the first `401` is reported and `SignInOnlyOperations` then
    refuses the operation locally ("Sign in to view these results.").
  - **Arrow missing.** Every bulk read (#5-#9) first asks `ArrowStream.available()`; false fails with one message
    (`SimulationDataV2Facade.ARROW_MISSING`, naming `--add-opens=java.base/java.nio=ALL-UNNAMED`) before any request;
    the metadata reads need no Arrow and still work.
  - **Measurement switch.** JVM system property `vcell.desktop.dataV2` (default `true`), read on each call: `false`
    sends all eight methods to RPC as before this step, for §7.4 item 2's A/B run only. It is not a fallback: nothing
    sets it on a failure. `vcell.desktop.dataV2.timing=true` logs one line per v2 call at warn level (requests, bytes
    on the wire, milliseconds; debug level otherwise), beside the field viewer's `StageTimer` lines. _(Info level
    until 2026-12-18: the desktop's root logger is WARN, so the lines never appeared; the signed-in soak found it.)_
  - **Field data** (_built in step 10's desktop part, #2439; §9 row 10_). An `ExternalDataIdentifier` (exact class) is a
    dataset of kind `FIELD_DATA` in the facade's key (so it never shares a cache entry with a simulation of the same
    number), read under `{fd}` with the same mappers, caches and failure rules: D1, D2, D3, D14, D24 from `{fd}/info`, D5
    from `{fd}/meshes/0` and its tables, D15 of a stored variable or stored (copied) function from `{fd}/field-values`.
    With no #8 and no #9 under `{fd}`, D15 of an `OutputContext` function not stored with the field data (the field data
    viewer's output functions) and D13 stay on RPC, their only path.

### 6.2 Field viewer, hosted viewer, pyvcell

- **Desktop field viewer:** unchanged; it reads through `VCDataManager`, so it gets v2 through the facade. Its VTU
  (Chombo, MovingBoundary) and FEniCSx paths stay on RPC.
- **Hosted viewer (plan §7, option C decided 2026-12-01).** For finite volume, #3-#7 and #9 are what it needs: the
  browser builds the grid from #4/#5/#6 with `grid.js`, a port of `CartesianMeshMapping` (HV-4, not vtk.wasm's
  threshold), fields per domain with `subdomain=`, particles per time.
- **pyvcell:** `get_mesh(sim, job)` (NumPy arrays from the element tables) and `get_field(sim, variable, time_index,
  job)` (a NumPy array via pyarrow, missing as a masked array). pyarrow becomes a pyvcell dependency; JSON is the
  fallback below the cap.
- **webapp-ng:** the generated TypeScript client covers the JSON forms; Arrow via the `apache-arrow` package when a
  viewer needs it.

---

## 7. Tests and measurements

### 7.1 Characterize today (step 1)

Extend #2343's `DataServerAnswers` (`vcell-core/src/test/java/cbit/vcell/simdata/DataServerAnswers.java`) with D5, D13,
D15, D21-D23 answers, recorded as text (lengths, element counts, region tables, a SHA-256 of each array's
little-endian bytes, the first and last values, NaN counts, and failures as class + message):

- **Fixtures:** the six of §1.4, plus a field-data dataset, a parameter scan's spatial jobs, a 3D finite-volume run
  with several membranes and **more than 10⁵ elements** (generated by running FiniteVolume on a test model; the
  repository's largest has 10,201), a run with a post-processing variable, and a dataset on secondary storage.
- **Payload and server-time baseline:** the §1.4 harness as a committed, non-Fast test that prints its table.
- **Dev counts** (gated, read-only, as the first design's §6.4): from the `.mesh` headers of the same 23-directory
  sample, the distribution of volume and membrane element counts (to set FM-2 and §4.3 on evidence), and counts of
  Chombo, MovingBoundary, contour-variable and post-processing datasets. _Built in #2374 as
  `DevFieldDataMeasurementTest`: the distributions count **one mesh per simulation key** (a scan's jobs share it);
  Smoldyn runs, which also write a `.mesh` but no `.meshmetrics`, are their own family and excluded; each `.mesh` is
  read only up to its `MembraneElements` count, so contour elements are counted only on request
  (`VCELL_DEVDB_CONTOURS=1`, a whole-file read); the sample directories are required. Its payload tables time a local
  copy (page cache), not storage._

### 7.2 Every endpoint (style §3.1)

- Generated-client test of #3-#9 (Java client for JSON; Arrow read with arrow-vector).
- **Access matrix** per endpoint with the first design's fixtures and rows (§6.1 there), each row checked once against
  a deliberately broken implementation.
- **Errors:** every `400` code of §2.6, `404` (`not-found`, `no-results`, unknown `meshId`), `406`, `413` (JSON over
  its cap; any form over `field-max-values`, checked **without reading the block**, with a storage stand-in that fails
  if the data file is opened), `503` (blocked storage; full workers; no byte reservation free), `401` with anonymous
  off.
- **Responses validated** against `tools/openapi.yaml` (the RestAssured filter), including `304` and the binary media
  type's declaration.
- **Mapper round trips** (DB-free): `CartesianMesh` → DTO → `CartesianMesh` with `compareEqual`, for every fixture;
  `SimDataBlock` ↔ Arrow ↔ JSON with NaN, ±Infinity, missing, empty arrays and region variables; `ParticleDataBlock`.

### 7.3 Equivalence with RPC (style §3.2.6)

For each fixture and job, for every variable at the first, a middle and the last time, `DataServerImpl` answers as the
data service does and v2 answers through HTTP, mapped back by the desktop's mapper:

- D15 stored variables: **bit-identical** inside the variable's domain; outside it, FM-5's fill (0.0) must equal what
  RPC returns for state variables; functions are compared inside their domain only.
- D15 functions, stored and client (#8 with the same `OutputContext`): bit-identical inside the domain; the same
  failures where RPC fails (the MovingBoundary functions of §1.4).
- Chombo: positions where RPC has NaN from the sentinel are missing in v2; every other value bit-identical.
- D5: `compareEqual` on the rebuilt mesh; MovingBoundary's four fields equal.
- D13: the same species and positions in the same order.
- `subdomain=` answers equal the full answer filtered by the mesh's region map.

**Negative controls**, each run once to prove the test can fail: a broken writer that emits big-endian bytes; one that
orders volume values y-fastest; one that drops the validity bitmap (missing becomes NaN); one that serves the
latest time for every `timeIndex`; and a storage change between two reads (rewrite one `.sim`), after which
`valuesVersion` must change and the old `ETag` must not answer `304`.

### 7.4 Payload and latency against the RPC baseline (plan Phase 3, style §3.2.7)

**Before the desktop facade switches** (step 9), on dev:

1. **A gated live test** (pattern `LiveVCInfoContainerRoundTripTest`; env `VCELL_LIVE_DATA_TEST`), run from a
   workstation against dev: for a sample of public simulations with spatial results (the largest meshes from step 1's
   counts, plus typical ones), read one volume field, one membrane field and the mesh **both ways**, 20 repetitions
   each, cold (first read) and warm, recording per read: bytes on the wire (RPC: the response body length of
   `POST /api/v0/rpc`; v2: `Content-Length` or bytes read, with and without `Accept-Encoding: gzip`), wall time to a
   usable `double[]` / `CartesianMesh` (including deserialization), and server time (the RPC data service's log line;
   v2's per-request log line, style §7.1). It also asserts equivalence on the live data. Results go in this document's
   §1.4, as group 1's dev counts did.
2. **The desktop path**, with the field viewer's `StageTimer` added to `/field` and `/grid` (stages: times, mesh,
   field, encode), run through the debug bridge (`tools/debug-bridge/`) on the same datasets with the facade on and
   off.

**Budget:** v2 p50 and p95 wall time ≤ RPC's, and v2 gzip bytes ≤ 1.1 × RPC bytes, per dataset size class. A miss
blocks step 9 and is brought to the lead architect with the numbers.
_Amended 2026-12-09 (lead architect, non-spatial design NS-8):_ a time excess under about 50 ms absolute at p50 or
p95 does not count as a miss. The designs that measure against this budget (non-spatial results, 3D viewer data, time
series, exports and post-processing) inherit it.

**First run and its misses (2026-12-03, dev 8.3.7.09, 8 public simulations, 20 reads each way).** All reads were
equivalent to RPC. Misses: (1) a fixed ~60 ms per v2 read, because the desktop's REST client built a new `HttpClient`
(new TCP + TLS connection) for every request, and a mesh's three requests ran one after another: fixed in step 9
(one client per session, the element tables requested alongside the structure); (2) bytes: vcell-rest gzipped each
8 KB output chunk separately and the Arrow writer left the previous batch's values in missing slots: fixed in #2432
(1 MiB output buffer; missing slots 0.0). Re-measured after those fixes: see below.

**Accepted miss (lead architect, 2026-12-03): very large, nearly constant fields.** The one class still outside the
budget is a field that is huge, mostly outside its domain and nearly constant inside it, e.g. `Bleach` of dev
simulation 260475134 (254×254×156 ≈ 10⁷ voxels, ~80 % outside its compartment): v2 sends 124 KB (gzip of the
Arrow stream, whose validity bitmap alone is ~33 KB) where RPC sends 4.2 KB (the block deflated, then the RPC reply
deflated again, which suits such data unusually well), and is ~57 ms slower at p50 (785 vs 728 ms), the cost of
gzipping an 82 MB body at level 6 (~240 ms CPU). Accepted as a documented performance miss: v2 keeps the
straightforward wire format (plain Arrow IPC, HTTP gzip, readable by every client without a codec), which meets the
budget or beats RPC everywhere else. A possible later improvement, not a prerequisite: `Content-Encoding: zstd` for
clients that ask for it (measured 42 KB and ~14 ms CPU on `Bleach`; needs a native zstd library in the desktop and
likely the Quarkus 3.27 upgrade). Arrow buffer compression was not chosen (it changes the wire format of §2.3).

**Third run (2026-12-04T04:05Z, dev 8.3.7.10, which carries #2432; the desktop side at #2428's one-client-per-session
and concurrent mesh reads; 8 public simulations, 20 reads each way, `LiveDesktopDataMeasurementTest`).** All reads
equivalent to RPC (mesh `describe`, fields bit-identical, D1, D2, D3, D14). Warm p50 / p95 over reads 2-20; bytes are
the median on the wire (RPC: the reply body; v2: gzip). Largest `times` 3001 (22402940), largest `variables` 59
(148580126).

| dataset | item | RPC p50 / p95 ms | v2 p50 / p95 ms | RPC bytes | v2 gzip bytes (×RPC) |
|---|---|---|---|---|---|
| 260475134:0 | mesh | 1974 / 2482 | 1116 / 2309 | 2,797,657 | 2,225,992 (0.80) |
| 260475134:0 | volume Bleach | 690 / 826 | 720 / 900 | 4,215 | 144,751 (34.34) |
| 260475134:0 | membrane Sink | 42 / 61 | 46 / 80 | 2,396 | 2,821 (1.18) |
| 256398845:0 | mesh | 1999 / 2476 | 1183 / 3307 | 3,721,984 | 2,969,090 (0.80) |
| 256398845:0 | volume Dark | 2919 / 3356 | 1846 / 3350 | 4,158,969 | 4,033,128 (0.97) |
| 256398845:0 | membrane Binder_PM | 38 / 54 | 38 / 64 | 1,089 | 1,627 (1.49) |
| 28136558:0 | mesh | 450 / 519 | 325 / 568 | 613,835 | 467,961 (0.76) |
| 28136558:0 | volume pSc | 501 / 585 | 318 / 650 | 770,751 | 779,468 (1.01) |
| 28136558:0 | membrane pSm_plasma_membrane | 129 / 196 | 108 / 155 | 135,027 | 133,522 (0.99) |
| 60128726:0 | mesh | 409 / 491 | 305 / 637 | 584,274 | 467,474 (0.80) |
| 60128726:0 | volume Ran_cyt | 254 / 344 | 171 / 244 | 297,315 | 301,507 (1.01) |
| 22402940:0 | mesh | 228 / 249 | 141 / 186 | 315,119 | 214,562 (0.68) |
| 22402940:0 | volume ATP | 214 / 356 | 180 / 214 | 272,078 | 258,168 (0.95) |
| 98139290:0 | mesh | 59 / 85 | 45 / 51 | 28,346 | 17,610 (0.62) |
| 98139290:0 | volume fX | 231 / 392 | 177 / 243 | 339,943 | 327,032 (0.96) |
| 98139290:0 | membrane s | 40 / 62 | 34 / 80 | 11,804 | 11,203 (0.95) |
| 8434816:0 | mesh | 40 / 61 | 39 / 76 | 10,423 | 8,904 (0.85) |
| 8434816:0 | volume GDP | 39 / 61 | 34 / 43 | 1,724 | 1,321 (0.77) |
| 8434816:0 | membrane IntA_ChM | 40 / 47 | 30 / 137 | 1,394 | 874 (0.63) |
| 148580126:0 | mesh | 39 / 74 | 36 / 43 | 5,940 | 5,570 (0.94) |
| 148580126:0 | volume Buffer_cytosol | 37 / 70 | 32 / 47 | 2,489 | 2,025 (0.81) |

**Accepted (lead architect, 2026-12-04): §7.4 is met at the median, with three documented exceptions.**
1. The near-constant huge field (`Bleach`), accepted 2026-12-03 above: 145 KB against 4.2 KB, p50 720 against 690 ms.
2. p95 tails where p50 is clearly better, mostly meshes (256398845, 28136558, 60128726 and 8434816 meshes; `pSc`,
   `s`, `IntA_ChM`): within the noise of 20 reads on a shared dev site. The D-20 dev trial re-checks them under real
   traffic.
3. Sub-3 KB membrane fields carry a fixed ~0.5 KB Arrow schema header (`Sink` 1.18×, `Binder_PM` 1.49× RPC's bytes;
   `Sink` p50 46 against 42 ms).

Step 9's facade therefore switches as built (§9 row 9).

---

## 8. Decisions

### 8.1 Decisions (recommended defaults, decided by the lead architect 2026-12-01)

| # | Decision | Default | Why | Status |
|---|---|---|---|---|
| FM-1 | Binary format (D-6) | **Arrow IPC stream**, `application/vnd.apache.arrow.stream`, no Arrow buffer compression, HTTP `gzip` | the only candidate meeting every style §2.4 requirement without VCell conventions; spiked in Java and Python (style §2.5); gzip measured 18-25 % on smooth fields | decided (default) |
| FM-2 | JSON form | same resources by `Accept`; cap **100,000 values**, then `413 too-large` naming Arrow | ≈ 2 MB of JSON; covers every 2D field and the field viewer's small runs; revisit with step 1's distribution | decided (default) |
| FM-3 | Mesh representation (D-7) | VCell DTO: `Mesh` JSON (structure, regions) + per-element tables (Arrow/JSON); `meshId` per P-2 | the raw grid + region labels the settled viewer design consumes; smaller than the RPC mesh on the fixtures once gzipped (9 KB vs 27 KB for the 3D one, §1.4) and far smaller than explicit points and cells; rebuilds `CartesianMesh` exactly for the desktop. _Note from step 1 (#2374): "9 KB vs 27 KB" counted area and normals only; with every `membrane-elements` column the gzipped tables are 0.82× the RPC mesh at 10⁴ and **0.94× at 10⁵ elements** (§1.4). Step 5 must not rely on the size argument for the full tables: **recommended, `?columns=` defaults to what the caller asks for** (a viewer asks for `inside,outside,region`; the desktop facade asks for all to rebuild `CartesianMesh`), rather than all columns by default._ _Built so in step 5: `columns` has no default and is required (`400 required` when it names none)._ _Extended by the hosted viewer design's HV-5 (decided with this one): an additive `unstructured` `MeshKind` for body-fitted meshes_ | decided (default) |
| FM-4 | Time addressing | `timeIndex` only | integers make cacheable URLs; doubles round-trip only by luck; the server already matches times exactly | decided (default) |
| FM-5 | Values outside a variable's domain | **missing** (`null` / validity bit) in v2, per style §2.3 rule 1; the desktop mapper fills **0.0**, which is what finite volume stores for state variables | style §2.3 names "outside the variable's domain" as missing; 0.0 keeps the desktop bit-identical for state variables; functions differ only outside their domain, where the desktop viewer does not use them (to confirm in step 9) | decided (default) |
| FM-6 | Element positions | `elementCenters: nodes`, `origin + i·extent/(N-1)`, as `CartesianMesh.getCoordinate` and the solver | one stated convention; the VTU's `extent/N` boxes are a display choice of that path | decided (default) |
| FM-7 | Server-side reduction | none (no particle striding, no subsampling) | D-4: the client reduces cheaply; the server's cost is the read, not the bytes | decided (default) |
| FM-8 | Chombo | field values in; mesh and VTU stay on RPC | retired solver (stored results only); its mesh structure serves only the VTU viewer path | decided (default); superseded for the desktop 2026-12-06 (api-v2-3d-viewer-data-design.md). |
| FM-9 | VTU (D21-D23) | **not ported in this group; RPC kept** for the field viewer's Chombo and MovingBoundary paths. Revisit with the hosted viewer's option (plan §7.2) and the MovingBoundary front as a time-segmented mesh (P-2). _Extended by the hosted viewer design's HV-7 (decided with this one): the VTU families are served remotely later, built in memory, never through D21's file writes_ | the VTU read path writes into storage (incompatible with read-only data pods, DM-18 stage B) and needs Python for finite volume; its only live caller is the desktop field viewer (`VtkManager` is dead); this changes DM-5's "D23 moves with the Mesh group" to "D23 is decided here: deferred" | decided (default); superseded for the desktop 2026-12-06 (api-v2-3d-viewer-data-design.md). |
| FM-10 | Client functions (D-9) | `POST …/field-values/query` with the functions; 50 functions, 64 KB | the desktop's `OutputContext` functions are common (every viewer open, §1.2); D-9 allows unsaved expressions only in `POST` | decided (default) |
| FM-11 | Partial reads | whole field or one `subdomain`; no element ranges, no HTTP `Range` | the two shapes callers use (§1.2) | decided (default) |
| FM-12 | Memory back-pressure | byte reservations (`inflight-bytes`), `field-max-values` 2²⁴, `503` when none free | a field's memory, not a thread, is the scarce resource at 10⁷ values | decided (default) |
| FM-13 | Field cache | a separate weighed cache (64 MB), functions included; DSI's block caching off in v2 | the shared `Cachetable` cannot hold fields over 62,500 values on v2's budget and evicts datasets for smaller ones (§1.1) | decided (default) |
| FM-14 | Field `ETag` | per time's data file, not the dataset's `resultsVersion` | a live run changes `.log` at every save; earlier fields do not change | decided (default) |
| FM-15 | Anonymous and guests | as DM-22 (on by default; prod off until D-20); guests gain D13 | the same results, the same rule; D-20 must weight field reads by cost | decided (default) |
| FM-16 | Arrow dependency | `arrow-vector` + `arrow-memory-unsafe` (not `-netty`, which couples to Quarkus's Netty) in vcell-rest and vcell-apiclient; `--add-opens java.base/java.nio` in the rest image and the desktop launcher. _Amended 2026-12-01 (review round 8): Arrow is declared by **vcell-api-mapping**, which holds the Arrow encoder both servers share (hosted viewer design §6.1), and so reaches vcell-rest and vcell-apiclient through it; vcell-rest keeps only a thin JAX-RS `MessageBodyWriter` adapter_ | Arrow Java needs it (style §2.5 rule 5). _Amended 2026-12-02 (lead architect): without it the desktop is misconfigured; Arrow reads fail with one clear message saying how to fix it, with no JSON or RPC fallback (§6.1). This said before: "the facade falls back without it"_ | decided (default) |
| FM-17 | Feature groups | `data.mesh`, `data.field-values`, `data.particles` (area `data`) | the desktop switches each independently (DM-12). _This rationale is superseded for the desktop by plan D-25 (2026-12-02): the desktop reads no feature groups; the groups stay for pyvcell and the hosted viewer_ | decided (default) |
| FM-18 | NFSim results' `format` | **`nonspatial`**, as ODE results: no spatial fields, mesh endpoints `404` (no mesh), field reads `400 not-spatial`; `outputs.nfsimMolecularConfigurations` unchanged | they have no mesh; step 5 (#2407) found them reading as `finite-volume` with no spatial fields, a format whose mesh and fields they do not have. Recorded in the dataset-metadata design §2.2 (`format` values); `resultsVersion` representation `dataset-info/3` (`dataset-info/4` since the non-spatial results design §3.4) | decided 2026-12-03 (lead architect) |
| FM-19 | Step 6 defaults (#2415) | **Accepted as built**, 2026-12-03: (a) the request-validation codes and the `500 internal-error` for a stored function that fails to evaluate (§2.6); (b) a second reusable schema, `Float64OrNull` (`anyOf` of a nullable number and the `NaN`/`Infinity`/`-Infinity` strings), for values that may be missing, because OpenAPI 3.0.3 applies `nullable` only beside a `type` in the same schema, so the guide's `allOf` form does not admit `null` (style guide §2.5); (c) vcell-api-dto may contain annotation types (`DtoArchitectureTest`), for the `@Float64` marker; (d) the membrane metrics' change to `Float64OrNull` is a deliberate breaking change (`api-breaking-change`, the endpoint had shipped only to dev) | lead architect |
| FM-20 | Point variables (G2, 2026-12-11) | **Served.** A stored `point` variable (a moving boundary point object's position: `DiffEquMathMapping` makes `PointVariable`s for a point object with point kinematics, the solver writes each as a one-value `Point` dataset per time, `MovingBoundarySimDataReader` lists it as `Point_VariableType`) is answered by #7 and #8 as RPC D15 answers it: one value, `kind: point`, `vcell.rowCount` 1, nothing masked, `meshId` the time's mesh, a reservation of one value, the `ETag` from the time's `stat`s as any stored variable's. The time-series query accepts it with `indices: [0]` (its array is one value; any other index `out-of-range`), read a whole block at a time as every moving boundary series is (RPC's indexed read fails for it, as for every moving boundary variable, time-series design §4.2a item 7). Not served: a function of kind `point` (no solver writes one; RPC sizes it by its arguments), a client function of kind `point` (#8's `FunctionDefinition.kind` stays a field kind), region statistics and line scans of a point variable (`unsupported-variable`). **Contract defaults taken by the coordinator, overturnable by the lead architect:** (1) the `FieldValues` and `IndexPoints.indices` descriptions name the point's single value (the only spec change besides the kind being accepted); (2) `subdomain=` with a point variable is `400 invalid-value` (field `subdomain`), as for a post-processing variable (VD-5). Fixture `mb_point_1005` (vcell-core test resources): `mb_1737498523`'s input with a moving point added, run by MovingBoundary_x64 1.0.5. Tests: `FieldValuesResourceTest.pointVariablesAreTheirOneValueAsRpcAnswersThem`, `TimeSeriesResourceTest.aPointVariablesTimeSeriesIsItsOneValueAtEachTime`, `FieldRequestsTest`. The desktop routes `point` to #7 in #2554 | coordinator (default) |
| FM-21 | Nonspatial and undetermined variables in a spatial result (G2 item 1) | **Refused by the desktop, no RPC path** (Jim, 2026-12-11). The facade refuses D15 (`getSimDataBlock`, with `vcell.desktop.dataV2`) and D16 (`getTimeSeriesValues`, with the time-series switch `vcell.desktop.dataV2.timeSeries` too; with it off D16 is RPC's, as for every variable) of a stored `nonspatial` or `undetermined` variable before any request but the description (D15 re-reads it once, so a re-run that wrote the variable with a served kind is read, not refused): "Values of '<name>', a nonspatial variable, are not available in a spatial result." (worded like the server's `400 not-spatial`). Why: nothing on master writes a nonspatial variable into a spatial result (`SimulationSymbolTable.getFunctionVariableType` and `OutputFunctionContext.computeFunctionTypeWRTExpression` give it only at dimension 0), so only an old `.functions` file lists one; RPC did not refuse it but evaluated it as a volume function (D15) or failed its time series with an NPE. `undetermined` is refused defensively: RPC's `getDataIdentifiers` fails for the whole dataset before listing one. Results of the `nonspatial` format and `OutputContext` functions are unaffected. Built in #2554 (`SimulationDataV2Facade.REFUSED_KINDS`; tests `nonspatialAndUndeterminedVariablesAreRefusedWithoutARequest`, `timeSeriesOfNonspatialOrUndeterminedVariablesAreRefused`, with controls) | Jim |

### 8.2 Open questions (no defensible default)

None new. First design Q-2 (FEniCSx bundles) and FM-9's VTU revisit were decided 2026-12-01 with plan §7's option C,
in [`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) (HV-6, HV-7; HV-5 extends FM-3).

---

## 9. Build order

Each step is one PR. Sizes are rough, hand-written lines excluding generated clients.

| # | PR | Contents | Size |
|---|---|---|---|
| 1 | Characterize | **Built in #2374.** §7.1: `DataServerAnswers` extended to D5, D13, D15, D21-D23 with new fixtures (`FieldAnswers`); the payload harness as a test; the gated dev counts (mesh sizes, families) with the harness on real datasets (`DevFieldDataMeasurementTest`); `StageTimer` on `/field` and `/grid` (moved here from step 9). The counts are recorded here before step 6 | ~500 |
| 2 | Arrow plumbing | **Built in #2379.** Arrow dependencies (FM-16), a JAX-RS writer for `application/vnd.apache.arrow.stream` with streaming batches, compression media types, `too-large` in the catalogue and `ProblemMapper`, the spec's binary-response declaration (and a Spectral rule that every Arrow response also offers JSON), `--add-opens` in the image; a spike endpoint in tests only. _PR #2379: the encoder is in vcell-api-mapping (FM-16 amended), the writer a thin adapter in vcell-rest; `--add-opens` also in the desktop launchers_ | ~400 |
| 3 | DTOs and mappers | **Built in #2380.** §2.2 records in `org.vcell.api.dto.data`, with the additions §2.2 lists (`MeshSubdomain`, `VolumeRegion.subdomainHandle`, `ElementCenters.CELL_CENTERS`) and the element tables as column-major records (`MeshVolumeElements`, `MeshMembraneElements`; §2.2 records the decision and the viewer's match); `DatasetInfo` additions (spec regenerated: only `DatasetInfo`, `MeshSummary`, `MeshKind` are reachable before the endpoints); in `org.vcell.api.mapping.data`: `MeshMapper` (`CartesianMesh` ↔ `Mesh` + tables through vcell-core's `CartesianMeshFactory`; moving boundary as structure only; Chombo refused, FM-8), `FieldValuesMapper` (`SimDataBlock` ↔ `FieldValues`; FM-5's `outsideDomain` mask per kind, FM-8's `chomboSentinel` mask, `elementsOf`/`select` for §2.4, the desktop fill `fillFor`: 0.0, NaN for Chombo; `queryOf` an `OutputContext`), `ParticlesMapper` (species sorted by name; `ParticleDataBlock` gains a constructor from positions), `DatasetInfoMapper.withMesh`. Tests read every fixture family through `DataServerImpl` with RPC's serialization: the rebuilt mesh `describe`s the same as RPC's (finite volume 2D, 3D, membranes, particles run); every stored variable comes back bit-identical at its first, middle and last time, and FM-5's premise held on all five finite volume fixtures (state variables are exactly 0.0 outside their domain); functions match inside their domain; Chombo's sentinel is `null` on the wire and NaN on the desktop; a negative control per rule. Review fixes: the synthetic mesh of `SyntheticMeshTest` (handles that are not region ids, a compartment of two regions, two membranes) with its controls; `toCartesianMesh` refuses tables of another `meshId`/`meshVersion`; `CartesianMeshFactory` never inflates a mesh that has its fields (test: a mesh holding its compressed bytes, mapped from 8 threads, keeps the same field objects). **For step 4:** (a) **map from the cached mesh without mutating it.** RPC's `writeObject` leaves the cached mesh's compressed bytes beside its fields, and `CartesianMesh.inflate` then replaces the fields whenever it runs again: the factory and mappers never call it on a mesh that has its fields and read the membrane and contour elements from the fields, but `CartesianMesh.getMembraneElements` and `getContourElements` inflate again whenever their field is null (contour elements always are), so other code that calls them on the shared mesh races RPC; take a private copy (the serialized bytes, inflated once) if anything else must; (b) **never read a Chombo block through `DataSetControllerImpl.getSimDataBlock` or any shared block**: it writes NaN over the sentinel in the block's own array, which is the block `cacheTable0` keeps, so after one RPC read the cached block holds no sentinel and FM-8's mask finds nothing (`FieldValuesMapperTest.aChomboBlockReadThroughRpcHasLostItsSentinel`). Read the stored block (`VCData.getSimDataBlock`, which reads the file each time) or copy before converting; (c) Chombo *functions* were not covered (their blocks are evaluated, not read); (d) the desktop's `toSimDataBlock` takes the block's time stamp as a parameter, since the JSON form carries none (§2.5 says "from the stream metadata") | ~700 |
| 4 | Data store | field reads on the workers, byte reservations and limits (§4.3), the field cache and DSI flag (§5.1), versions (§5.2), Chombo sentinel → missing, FM-5 domain masking. Two constraints from step 3 (row 3, (a) and (b)): map from the cached mesh **without mutating it** (no `inflate` on a mesh that has its fields; a private copy if other code must call `getMembraneElements`/`getContourElements` on it), and read Chombo blocks **from storage, not through `getSimDataBlock` or any shared block**, or copy before converting. **Built in #2386.** In vcell-rest `org.vcell.restq.v2.data`: `FieldReader` (the read path of §4.2 on one storage worker: `DatasetInfo` → validation → the shared mesh, read only through `CartesianMeshFactory` and the mappers → size limits **before any block is read** → the version from `stat`s → the reservation → cache or storage → masking), `ByteReservations` (`inflight-bytes`, non-blocking, `503` + `Retry-After: 10`; a reservation larger than the whole budget is `413 too-large`, since a retry could never succeed; `write-timeout` expiry every 5 s releases it, runs the endpoint's connection-closing hook and stops the stream before its next batch), `FieldRead` (the masked values, `toDto`, `toArrow` whose stream releases the reservation however it ends); `SimulationDataStore.fieldValues`/`fieldValuesVersion`, settings `field-max-values`, `inflight-bytes`, `field-cache-bytes`, `write-timeout`, gauges `vcell_api_data_inflight_bytes`, `vcell_api_data_field_cache_bytes`. `DatasetStorage` gains `mesh`, `timeFingerprint`, `readField`; `SimulationStorage` reads a stored block through `VCData.getSimDataBlock` (from storage, sentinel intact), a function through DSI. In vcell-api-mapping: `FieldValuesMapper.validate`/`validateSubdomain` (the §2.6 codes; vcell-rest may not build `FieldError`), `toArrow` (the `vcell.*` metadata keys), `ArrowStream.guardedBy` (a `WriteGuard` told before each batch and once at the end). In vcell-core: `DataSetControllerImpl(…, blockCaching)` (and a time series now restores the flag instead of turning caching on), `SimulationData.getPDEDataFilesOf(time)`. **The reservation** counts the whole field's array and masks; while a function is evaluated, one more block per argument, each at its own size (k + 1 arrays for k arguments; volume blocks for a membrane function of `X_INSIDE`/`X_OUTSIDE`), found as `simplifyFunction` and `evaluateFunction` find them (functions substituted, region-size and normal functions replaced; a symbol the dataset does not list is bounded by the largest block), dropped after the read, with `field-max-values` on the largest; a subdomain's copy and element list; the JSON form's boxed values (24 B a value) or the Arrow batch's off-heap buffer: validity + values, each padded to 8, rounded up to a power of two as Arrow's allocator does (measured in the test: 10,201 values allocate 128 KB, not 81 KB); cache hits reserve the array too, since an evicted entry stays live while it is written. **The cache** keys by a block version (data simulation, job, task id, variable, time index and time, `stat`s of that time's `.sim` and zip, and of `.functions` for a function), so a live run saving later times keeps earlier fields cached and their `ETag`s; `valuesVersion` adds subdomain and representation. **Endpoints must** close a JSON `FieldRead` when the response completes and register a connection-closing hook with `onWriteDeadline` (step 6). Defaulted here: (1) a volume field's size is the grid's on every mesh, but Chombo and moving boundary meshes give no size for other kinds before the read, so their limits are checked after it (reserved at the upper bound before it, since round 9: §4.3), and they are cached without single flight; (2) a Chombo *function* is evaluated through DSI, whose arguments come back with NaN for the sentinel, so its values there are NaN, not missing (row 3 (c)) (_overturned 2026-12-10, lead architect, contract defaults CD-14 (2): outside its domain a Chombo function is **missing** (null, a cleared Arrow validity bit), as on finite volume. `FieldReader` marks every NaN of a Chombo function missing, since Chombo results cannot tell an outside-the-domain NaN from one the expression makes (0/0) without reading the arguments again; the desktop fills missing Chombo values with NaN, so it still reads what RPC gives. Test: `FieldValuesResourceTest.aChomboFunctionIsMissingOutsideItsDomainNotNaN`. (1), (3) and (4) kept. The conflation (a NaN the expression produces inside the domain is also missing) was accepted by the lead architect the same day and is stated in `FieldValues.values`'s schema text._); (3) the zip formats put several saved times in one zip, so saving a later time into the **same** zip changes the earlier times' versions (one revalidation miss, values unchanged); (4) COMSOL and unknown formats are `unsupported-variable`. **Found on the way:** `SimulationData.getFunction`/`getFunctions` rebuilt the shared function lists without the lock the rest of the class takes; concurrent reads of one dataset lost functions (`no stored function for the function identifier J_flux0`, reproduced by the concurrency tests), now `synchronized` (it affects the data service too). **Review fixes (pre-merge correctness review of #2386):** (i) **concurrent function evaluation returned wrong values silently**, in the data service too: `evaluateFunction` numbered its arguments with `setIndex` on the dataset's *shared* `DataSetIdentifier`s and `ASTIdNode.evaluateVector` read the numbers back, so `fA = RanC_cyt - RanC_nuc` and `fB = 2*RanC_nuc` evaluated together swapped slots (reviewer: 15 % wrong, 7 % index out of bounds). Fixed by binding every expression that is numbered and evaluated (`simplifyFunction`'s result, `evaluateFunction`'s copy, a time series' inside/outside expressions) to `PrivateDataSetIdentifiers`, per-binding copies, rather than by a per-dataset lock, because the time-series path numbers once and evaluates for as long as the series runs, so a lock would be held for minutes; (ii) `simplifyFunction`, `getEntry` (which also adds `_INSIDE`/`_OUTSIDE` identifiers) and `getEntries` take the `SimulationData` lock too (`dependencies for function … fC not found`); `ConcurrentFunctionEvaluationTest` (16 threads, `fA`, `fB`, `fC = fA + 1` beside `getFunctions`) has zero wrong values and errors, and failed with each fix reverted (411 wrong values; lost functions in 3 runs of 3); (iii) function reservations per argument, above, checked against the arrays the data service's own evaluation reads for every fixture function; (iv) `FieldValuesMapper.outsideDomain`/`elementsOf` no longer build a `String` and an `int` per element (measured: under half a byte per element); (v) a read finishing after its request gave up has its memory uncounted until it finishes (§4.3); an Arrow body not started within `unwritten-timeout` (60 s) is released; a second `writeTo` is refused; what the endpoint must do is in row 6. **Second review:** (vi) **a function looked up in one output context and simplified after another context rebuilt the dataset's function list took the other's definitions** (pre-existing, in the data service too: every lookup rebuilds the list for its own context, `getDataIdentifiers(null, …)` for none); `DataSetControllerImpl.getSimplifiedFunction` now looks up and simplifies under **one** acquisition of the dataset's monitor (only the dataset's own methods run under it, so no lock is taken in a new order), at all three sites (`getSimDataBlock`, the time series, membrane-adjacent values); `MergedData`'s lookups and entries are synchronized too; (vii) `ConcurrentFunctionEvaluationTest` adds two contexts defining `fA` differently beside `getDataIdentifiers(null)`, the time-series path and inside/outside membrane functions; **the negative controls are committed** (`ConcurrentFunctionEvaluationControlsTest`, `@Isolated`): test-only switches (`FunctionEvaluationTestModes`) put back the shared bindings and the separate lookup, and the same reads must then go wrong (the membrane test does not catch the shared bindings within 16,000 reads: its 236-element evaluations leave too short a window); (viii) `vcField` calls reserved (§4.3); (ix) the expiry sweep decides under the reservation's lock, so a response that has just started is never expired by the unwritten timeout; the JSON form is refused like the Arrow form once released or used; `FieldReadSettingsCheck`; (x) a read finishing after its request gave up **is** cached again (§4.3) | ~600 |
| 5 | Mesh | #4-#6 and `info`'s additions; access, error, 304, equivalence tests; `data.mesh`. **Built in #2407** (one PR: the endpoints are useless apart, and the client regeneration is one). vcell-rest `org.vcell.restq.v2.data`: `MeshResource` (`getMesh`, `getMeshVolumeElements`, `getMeshMembraneElements`; access, anonymous switch and resolution exactly as `info`), `MeshReader` (on one storage worker: `info` → the mesh listed and served → `meshVersion` from `stat`s **before** the shared mesh is read → limits → reservation → the tables' primitive arrays), `MeshTableRead` (holds the reservation; JSON built once, Arrow written once, released at the response's end through a `RoutingContext` end handler, the connection reset at the write deadline), `ReservationGuard` (the Arrow write guard, now shared with `FieldRead`); `DatasetStorage.meshFingerprint` (`stat`s of `.mesh`, `.mesh.hdf5`, `.meshmetrics`, `.subdomains`; a moving boundary run's `.h5`); `info` gains its spatial fields for finite volume, Chombo and moving boundary results (`SimulationDataStore.readInfo`; `resultsVersion` representation `dataset-info/2`); `data.mesh` in `/api/v2/capabilities`. vcell-api-mapping: `MeshMapper.MembraneTable` (only the columns asked for, as primitive arrays), `volumeElementsToArrow`/`membraneElementsToArrow` and the readers `…FromArrow`, `validateColumns`, `validateServed`; `ArrowStream.int32Field`; `DatasetInfoMapper.MESH_FORMATS`. **Defaults taken** (recorded in §2.2, §2.3, §2.6, §5.1): `columns` is required (FM-3's note: no default set); `400 unsupported-mesh` for Chombo meshes, moving boundary tables and unrepresentable finite volume meshes; the JSON cap counts rows × columns; tables in batches of 1 M rows; the structure's `ETag` is `meshVersion` (data simulation, job, task, mesh id, mesh files' `stat`s), a table's adds the table, its columns in table order and the representation, while the tables' body `meshVersion` stays the mesh's (so `toCartesianMesh` can refuse a mix); `Vary: Accept, Accept-Encoding` on all three; no element-table cache (§5.1). Tests: `MeshTablesArrowTest` (mapping: the mesh rebuilt from Arrow tables is RPC's on every finite volume fixture, JSON and Arrow are the same records, batches, nulls, truncation, validation), `MeshReaderTest` (rest, Fast: every family against `DataServerImpl`, `info`'s spatial fields, versions, limits, reservations, the cached mesh unchanged), `MeshResourceTest` (HTTP: the access matrix on all three endpoints, every error, 304 per endpoint and representation, Arrow and gzip, reservations released, and the desktop's rebuild over HTTP equal to RPC's mesh for every finite volume fixture), `DatasetInfoAnonymousOffTest` (the mesh endpoints are 401 with the switch off). **Found on the way:** (a) an endpoint declaring `RestResponse<DTO>` (ApiV2ArchitectureTest rule 2) with two `@Produces` wrote an Arrow entity's `toString`: RESTEasy Reactive 3.5.2's `VariableProducesHandler` looks up writers by the `RestResponse`'s class before unwrapping it, so `ArrowStreamBodyWriter` is now registered for `Object` (still writing only `ArrowStream`s); step 6's `field-values` needs the same, and has it now; (b) NFSim results read as `finite-volume` (`SimulationData` does not report them as ODE data; pre-existing) and have no mesh, so `info` gives them no spatial fields. _Decided 2026-12-03 (lead architect): NFSim results are `nonspatial` (FM-18)._ **Pre-merge review fixes:** (i) `Accept` negotiation is the framework's (§2.3); (ii) a table's reservation release is registered **before** the storage read, and a response already ended when the read returns is released at once (an end handler added after a client left never runs; measured: 259,308 bytes held until the write deadline); (iii) `If-None-Match: *` matches only a representation that exists (it takes the read path), and an explicit `ETag` revalidates only after the served checks (`info` lists the mesh, its kind is served), so neither answers `304` for a non-spatial dataset, Chombo, moving boundary tables or no saved time; (iv) a mesh that cannot be read in `info`'s spatial step leaves `info` without spatial fields and a warning, not a `500`. Risk 4 ("`info` now parses the whole mesh") checked and refuted as new: `info`'s metadata read (`getDataIdentifiers` → `refreshMeshFile`) already parsed the mesh into the cached dataset before step 5, and a corrupt `.mesh` already fails that read (pre-existing, also the data service's D1); the uncounted memory of cached meshes is DM-19's | ~600 |
| 6 | Field values | #7 with `subdomain`; tests of §7.2-7.3; `data.field-values`. **From step 4's review:** the endpoint must **close the `FieldRead` when the response completes, for both representations** (an Arrow stream releases it when written, but a response that fails or is abandoned before its writer runs does not; a JSON response always needs it), for example from the response's end handler, and must **always register `onWriteDeadline`** with an action that closes the connection, or the write deadline only stops the stream. **From step 5's review (#2407):** register the release **before** the storage read and release at once if the response has already ended when the read returns (as `MeshResource.table` does); declare `@Produces({application/json, Arrow})` in that order and use `BulkRepresentations.negotiate`; take `If-None-Match: *` through the read path. **Built in #2415** (one PR: the endpoint, its contract fix and the client regeneration are useless apart). vcell-rest `org.vcell.restq.v2.data.FieldValuesResource` (`GET …/jobs/{jobIndex}/field-values?variable=&timeIndex=[&subdomain=]`, `getFieldValues`): `@Produces({application/json, Arrow})` and `BulkRepresentations.negotiate` (`406` before anything else); the anonymous switch, the ids and the query validated before resolution; resolution exactly as `info` and the mesh; an explicit `If-None-Match` revalidated through `fieldValuesVersion` (the served checks: format, variable and its kind, time index, against the cached `info`; then `stat`s), `*` through the read path; the release registered on the response's end **before** `store.fieldValues`, and a response already ended when the read returns released at once; `onWriteDeadline` always registered (resets the response); both representations closed by the end handler (the Arrow stream also releases when written); `ETag` = `valuesVersion`, `Cache-Control: private, no-cache`, `Vary: Accept, Accept-Encoding`. `data.field-values` in `/api/v2/capabilities` (`Capabilities.FEATURE_DATA_FIELD_VALUES`). vcell-api-mapping: `FieldValuesMapper.validateQuery`/`timeIndexOf` (the query's syntax) and `fromArrow` (the Arrow form read back through `ArrowStream.read`, as the desktop will in step 9). **Defaults taken:** a missing or empty `variable` or `timeIndex` is `400` code `required`; a `timeIndex` that is not a whole number, and an empty `subdomain`, are `invalid-value` (all before resolution, so they never touch storage); a negative whole number is `out-of-range` like one past the last time; a function whose evaluation fails (the moving boundary fixture's region-size functions, which fail on RPC too, §1.4) is `500 internal-error`, as §2.6 says for a block that cannot be read; the `subdomain` is not checked before a `304` (it is part of the `ETag`, so a version for an unknown subdomain was never issued), as step 4 built `valuesVersion`. **Found on the way, fixed here: the spec did not describe the JSON form's values.** Step 3 declared `FieldValues.values` (and the membrane table's seven metric columns) `type: number`, while the server sends `null` for a missing value and strings for NaN and ±Infinity (style §2.3), so every response with a value outside the variable's domain failed the tests' validation against tools/openapi.yaml; the style guide's reusable `Float64` schema (§2.3 rule 2) had never been built. Now: `@org.vcell.api.dto.Float64(nullable = …)` marks such a component, vcell-rest's `Float64SchemaFilter` points the marked properties at the schemas `Float64` or **`Float64OrNull`** and adds those referred to (today only `Float64OrNull`; Spectral refuses an unused component); `Float64OrNull` is needed because OpenAPI 3.0.3 lets `nullable` add `null` only beside a `type` in the same schema object, so the pilot's `{allOf: [$ref Float64], nullable: true}` admits no `null` (the strict validator rejected it). Clients (style §2.5 rules 3-4): Java maps both onto `Double`; Python onto `float`, with `tools/float64-nullable-fix.py` making each `Float64OrNull` declaration `Optional[float]` (it fails if one is missing); TypeScript onto hand-written `model/float64.ts` (with `toNumber`) and `model/float64-or-null.ts` (which re-exports the first), skipped by the generator. `DtoArchitectureTest` now lets vcell-api-dto hold annotation types (the marker), besides records, enums and sealed interfaces. Tests: `FieldValuesArrowTest` (mapping, Fast: every kind of value, batches, a short stream refused, a non-field stream refused; every stored variable of every finite volume fixture through Arrow and the desktop's `toSimDataBlock` bit-identical to RPC's block; negative controls: big-endian values, y-fastest order and NaN instead of the validity bitmap all fail the comparison; the query's validation), `FieldValuesResourceTest` (HTTP: the access matrix in both representations; every field variable and stored function of all six fixture families at the first, a middle and the last time, JSON and Arrow equal and mapped back by the desktop equal to `DataServerImpl.getSimDataBlock` (stored variables at every element, Chombo's NaN where RPC has it, functions inside their domain), and non-`200` exactly where RPC fails; a field that changes over time on every fixture, and a negative control that the last time served for the first fails; `subdomain=` equal to the whole field at the mesh's elements; every `400` code, `404 no-results` without storage, `406`, `401`, `413` (JSON cap; `field-max-values` with a storage that fails if the block is read), `503` (stalled storage; no reservation free); `304` per representation and subdomain without reading a block, the other representation and another time not matching, `*` only for a field that exists, an earlier `ETag` not revalidating once the time is no longer served, the `ETag` changing when the data files change, revalidation re-running the access check; the `Accept` matrix; a client leaving during the read releases its reservation, JSON and Arrow), `DatasetInfoAnonymousOffTest` (the endpoint is `401` with the switch off, before validation or storage). **Found by #2428's type comparison, fixed in #2429: #7 and #8 labelled a function with its declared kind, not the kind evaluation produced.** Chombo's `KFlux_nm_cyt = 1.0` and `KFlux_nm_nuc` (declared `volume-region`) are evaluated by `DataSetControllerImpl.evaluateFunction` over every volume element, since a Chombo mesh has no region table (`getNumVolumeRegions() == 0`, so evaluation takes its arguments' kind, volume for a constant), and RPC labels the block `Volume`; #7 answered `kind: volume-region` beside the same 512 values, so the desktop's `toSimDataBlock` built a `Volume_Region` block (#8 likewise for a client's constant volume-region function on the Chombo and moving boundary fixtures, whose meshes have no region table either). The equivalence tests compared values only. The same happens on a finite volume mesh for a function of a kind it has no elements of (a membrane function on a mesh without membranes), where #7 failed (`500`, the length check) and **under-reserved**: sized by the declared kind (0 values), the reservation held nothing for the volume-sized array evaluation produced. Now `DatasetStorage.readField` returns the block's kind with its values (`StoredField`), and `FieldReader` serves that kind: the length check, FM-5's masking (`outsideDomain` by that kind; a declared domain of the other sort masks nothing, as on RPC), a subdomain's elements (re-validated against that kind), the cache entry, `kind` and `vcell.kind`; a function of a kind the mesh has no elements of is reserved as a field of unknown size (the upper bound, at most a quarter of the budget, then resized); #8 still refuses a client function of such a kind (row 7's default). `info` keeps the declared kind, as D1 does (§2.2). `VALUES_REPRESENTATION_VERSION` is now `field-values/2`, so every `valuesVersion` (`ETag`) changes once: the kind is not part of the block version, and a client holding a wrongly labelled Chombo function must not revalidate it. Tests: `FieldValuesResourceTest` and `FieldValuesQueryResourceTest` (every fixture: `kind` and the desktop block's type equal RPC's block type; Chombo: the six cases served as volume; a constant client function `c_region`, served as volume on Chombo and moving boundary; both failed before), `FieldReaderTest` (a constant membrane function on the particles fixture, which has no membranes: served as volume with RPC's values, cached with its kind, refused `503` before the read when the budget cannot take its upper bound; failed with a `500` before) | ~600 |
| 7 | Client functions | #8 and its limits; equivalence with the same `OutputContext`. **Built in #2422.** vcell-rest: `FieldValuesResource.queryFieldValues` (`POST …/jobs/{jobIndex}/field-values/query`, `queryFieldValues`; the GET's negotiation, anonymous switch, path validation and resolution, so the same read access; the reservation's release registered before the read and the write deadline, shared with the GET through `held`/`answer`; no `ETag`), `FieldValuesQueryBodyLimit` (a pre-matching filter refusing a `Content-Length` over 64 KB before the body is read; the endpoint refuses a chunked one by `bytesRead`), `FieldReader.query` (the GET's read path with the query's functions added to the dataset's view: checked against the dataset, their domains against the mesh, the work limit before any block is read, then evaluated by `DatasetStorage.readField(…, clientFunctions)`, which `SimulationStorage` runs through `DataSetControllerImpl.getSimDataBlock` with the `OutputContext`, as RPC does; an expression error there is `ClientFunctionException` → `400`; cached under a block version that adds the functions' hash), `vcell.api.data.function-max-work`. vcell-api-mapping: `ClientFunctions` (`validateQuery`, `resolve` (names, symbols, cycles, kinds, the substituted size counted without building it, the dataset's view with the functions, their bind order), `validateDomains`, the errors); `FieldValuesMapper.queryOf` now sends each function's domain and kind. vcell-api-dto: `FunctionDefinition.domain`/`kind`, `FieldValuesQuery.timeIndex` an `Integer` (§2.2). **Defaults taken** (§2.2, §2.6, §4.3, §5.2): the two `FunctionDefinition` fields; the codes and checks of §2.6, including field data functions refused (_narrowed by decision A, 2026-12-03:_ refused only when written in the request; a stored function's `vcField` reached through its expansion is evaluated, below); the size limits (10,000 operations, 250 levels, after substitution) and `function-max-work` (500,000,000); all functions checked even when not asked for; a function whose kind has no elements on the mesh (membrane regions of a mesh without membranes) is `400 invalid-value` on `functions[i].kind`, where RPC answers values of the kind its arguments give (found on the particles fixture, whose `vcRegionArea` is a membrane-region variable of a mesh without membranes); functions handed to storage after those they use (RPC binds them in the body's order and fails a forward reference); no `ETag`. Tests: `ClientFunctionsTest` (mapping, Fast: every code with its field, each limit and just under it, a doubling chain of 40 functions (2^40 operations) counted in milliseconds and refused, nesting by substitution, a 20,000-deep parse refused rather than overflowing, the desktop's kind rule, bind order, the version), `FieldValuesQueryResourceTest` (HTTP: the access matrix for the POST; **on all six fixture families, every function of an `OutputContext` built from the dataset (per stored variable on its domain and kind, one of another client function, one of a stored function, a membrane function of `_INSIDE`/`_OUTSIDE`) at the first, a middle and the last time, sent by `queryOf`, JSON and Arrow equal and mapped back by `toSimDataBlock` equal to `DataServerImpl.getSimDataBlock` with the same context inside the domain**, and `400 expression-rejected` where RPC fails (the moving boundary region size); negative controls: another context's values differ from RPC's, the cache never serves one expression's values for another's, a repeat is a cache hit; a stored variable through the POST is the GET's values and cache entry; a client function's `subdomain`; every refusal with its code before storage or before any block is read; the 64 KB limit with and without `Content-Length`; the work limit at and just over it; `406`, `415`, `404 no-results`, `503`), `DatasetInfoAnonymousOffTest` (the POST is `401` with the switch off, before its body is validated). **Found on the way:** (a) `DataSetControllerImpl`'s field data lookup is a Guice static injection (`extDataIDService`) that vcell-rest never sets, so a *stored* function using `vcField` fails with a `500` on v2 (#7 and #8); pre-existing since step 4. **Fixed in #2427:** vcell-rest's `FieldDataLookup` makes that static injection at startup (every pod, whatever its areas), reading the results' owner's field data through vcell-rest's database (`DatabaseServerImpl.getFieldDataIDs`); `DataSetControllerImpl` now asks for the owner's identifiers only (`ExternalDataIdentifierService.getExternalDataIdentifiers`, where it reloaded every user's on each read) and fails with a `DataAccessException` when no lookup is installed; the lookup is by the results' owner, never the caller, as on RPC. `FunctionEvaluationProbe` now counts the field data arrays, and `StoredFieldDataFunctionTest` checks #7 and #8 against RPC, the reservation against the probe (resampling and not), and the negative control (lookup unset → `500`). Found while fixing it: **no server main requests the static injection either** (`VCellServerModule` binds the implementation but never calls `requestStaticInjection`, since the 2023 SciJava → Guice change), so RPC's data service fails the same functions; _decided 2026-12-03:_ the one-line fix in `VCellServerModule` goes on master only, no prod backport (its own PR); left for a decision: two gaps of the reservation and cache: resampling a field data set larger than the mesh (when the resampled file is missing) holds its block unreserved, and the field cache's version does not cover the field data; _fixed 2026-12-10 (CD-19, lead architect: fix both before the release candidate; #2544): `DatasetStorage.fieldDataInputs` looks each `vcField` call's set up as evaluation does (by name among the results' owner's field data, `DataSetControllerImpl.getFieldDataIdentifierSpecs`, now public) and answers the set's key and the `stat`s of its files at the call's time, which join the block version (so the cache key and the `ETag`; not the resampled file's own `stat`s, which the first read writes), and the size of each set whose resampled file is missing, which the read reserves beside its arrays (`FieldReader`, `TimeSeriesReader`'s plan and its line scan). A set whose files cannot be read is versioned by its key alone; a name with no set gives `unresolved` (evaluation then fails as RPC does); any other lookup failure fails the read. **What the version does not cover:** the resampled file is named by the simulation and the call, not the set, and evaluation keeps an existing one (`HESM_KEEP_AND_CONTINUE`), so a set replaced under the same name while its resampled file exists gets a new `ETag` with the old values, as RPC serves them (review of #2544). Not covered: on Chombo results, region statistics read a function once (`chomboNoValue`) before the plan reserves its resampling (rare: Chombo and field data). Tests (`StoredFieldDataFunctionTest`): a 256 × 256 set read by a function of a 15 × 15 mesh, GET, the query POST, a time series and a line scan each within their reservation by the probe while resampling; a set replaced under the same name (deleted, another saved with its name) with its resampled files gone is read anew, with a new `ETag`; negative controls: each path's reservation and the cached values and `ETag` before the fix fail them_; (b) `SimulationData.refreshDataProcessingOutputInfo` re-reads the post-processing HDF5 whenever the output context differs from the previous call's, so alternating contexts (v2's empty one, each query's, each desktop's on RPC) re-read it for datasets with post-processing; pre-existing on RPC, not counted in the reservation. **Pre-merge review fixes (#2422):** (i) **concurrent nested functions:** RPC's `simplifyFunction` substitutes one level, and evaluation then looked the nested functions up by name in the dataset's function list, which every lookup rebuilds for its own output context, and bound them outside the lookup's lock: a concurrent GET or query could make a nested function fail (a spurious `400`) or bind another request's same-named function (wrong values, cached). Now `ClientFunctions` **expands the requested function fully** (the query's functions and the results' own, substituted all the way down) into one expression of stored variables, and storage is handed that function alone, so nothing is looked up by name while it is evaluated and no evaluation recurses; `DataSetControllerImpl.evaluateFunction` also binds under the dataset's lock (one state of its identifier list), and the cache key hashes the expansion. Test: 600 requests on 8 threads, two bodies defining `h`, `k`, `g` differently, beside GETs that rebuild the list, every answer the body's own values; negative control (a test switch handing storage the nested functions, the code before the fix): wrong or failed answers under the same load. The equivalence test gained a three-level chain, bit-identical to RPC; a deeper level's `x, y, z` and region sizes now take the requested function's kind (RPC's nested levels took their own), which matters only for a function of another kind using such a function; (ii) **memory:** with no recursion the reservation (result + one block per distinct stored variable, `X`, `X_INSIDE` and `X_OUTSIDE` each a block) is the evaluation's peak; `FunctionEvaluationProbe` (vcell-core, test only) measures the value arrays an evaluation holds, and the test asserts the reservation covers them for an interleaved chain of 22 functions; negative control: the nested evaluation of the same chain holds more than that reservation. (Measured: a chain whose levels use only the level before holds about three arrays nested too, since each frame has released its arrays before the next reads; the review's growth needs a level holding one function argument while evaluating another.) `_INSIDE`/`_OUTSIDE` of a function are refused (RPC fails them), so no stored function is re-evaluated through them; (iii) **the work limit** now also counts the argument blocks read, the stored functions re-read and re-bound once per lookup (the function's and each argument's), and a membrane-region function's scan (regions × membrane elements × `_INSIDE`/`_OUTSIDE` arguments); test: the limit at the new estimate and one below, and operations × values alone (the first estimate) now refused; (iv) **the shared identifier list:** `SimulationData.getEntry` no longer adds `X_INSIDE`/`X_OUTSIDE` to it (it did on every binding, RPC's too, so the list grew with every such name bound; _re-review correction:_ D1, `DataSetControllerImpl.getDataIdentifiers`, already filtered them out, so `info` never listed them, and the tests check the list itself), nor `MergedData.getEntry`; by-name lookups that may receive such a name (`getSimDataBlock`'s, `getSimDataTimeSeries0`'s, `MergedData`'s) resolve it from the listed `X` instead (#2422 re-review: the desktop's Chombo time plot of a membrane function of a volume variable names it `X_INSIDE`, `findFunctionIndexes`, and threw a `NullPointerException` once the list stopped keeping it; `ChomboMembraneFunctionTimeSeriesTest`, failing on the earlier head, `MergedDataBesideMembraneTest`, failing with the earlier `MergedData`), and `DatasetInfoMapper` leaves such entries out anyway; tests: no such name in D1 or `info` after every fixture's equivalence run, and an injected one is not listed by `info` while a name with the suffix and no base is; (v) **the body** (the filter also matches the forms the router serves: `…/query/` is served (`200`), `…/query;x=1` is not (`404`), tested; it bypassed the filter before): `411` without `Content-Length` and `401` for a caller without a token where anonymous reads are off, both before the body is read (raw-socket tests that time out if the pre-read check is removed); (vi) step 9's facade sends only the requested function and its dependencies (row 9). **Decision A (lead architect, 2026-12-03):** a query's function may use a stored function that reads field data; `vcField`/`field` written in any function of the body stays refused (§2.6). `ClientFunctions.resolve` no longer refuses a field data call in a function's expansion (a call there can only come from a stored function, since the body's are refused when parsed); checked on the query path: the expansion's `vcField` is resolved by `DataSetControllerImpl.evaluateFunction`'s `fieldFunctionSubstitution`, the same code #7's stored path runs, with the results' owner's field data; **the reservation** counts each distinct call as one volume-sized array (`FieldReader.argumentSizes` reads the expanded expression, as step 4's (viii) does for a stored function), **the work limit** counts each as one argument read (`evaluationWork`'s arguments), **the cache key** hashes the expansion, which carries the call's text, so a body defining a name differently never shares an entry; the field cache's version did not cover the field data's own files (the gap above, as for #7; fixed by CD-19). Tests (`StoredFieldDataFunctionTest`): `h = fieldFn * 2`, `k = h + RanC_cyt` and `(fieldFn + h) / 3` at every saved time, JSON and Arrow, equal to `DataServerImpl.getSimDataBlock` with the same `OutputContext`, and `h` equal to its known values; another body's `h` not served from the first's cache entry; `vcField`/`field` written directly, through another body function and beside the stored function still `400 expression-rejected` on the writing function, with negative controls (the stored function in place of the call is `200`; RPC evaluates the written call); the reservation covers the field data arrays by `FunctionEvaluationProbe` (resampling and not, `h` and `k`); the work limit at exactly its work and one below, and refused at the work less the field data reads; `ClientFunctionsTest` the same rule in mapping | ~300 |
| 8 | Particles | #9; `data.particles`. **Built in #2421** (one PR: the endpoint and the client regeneration are useless apart). vcell-rest `org.vcell.restq.v2.data.ParticlesResource` (`GET …/jobs/{jobIndex}/particles?timeIndex=[&species=]`, `getParticles`), exactly `FieldValuesResource`'s pattern: `@Produces({application/json, Arrow})` and `BulkRepresentations.negotiate`; the anonymous switch, the ids and the query (every occurrence: a repeated parameter is refused) validated before resolution; resolution as `info`; an explicit `If-None-Match` revalidated after the served checks from `stat`s, `*` through the read path; the release registered on the response's end before the read, a response already ended when the read returns released at once; `onWriteDeadline` always registered; `ETag`, `Cache-Control: private, no-cache`, `Vary: Accept, Accept-Encoding`. `ParticleReader` (on one storage worker: `info` → `ParticlesMapper.validate` → the version from the particle file's `stat`s before it is read → the reservation → the file read one line at a time), `ParticleRead` (the reservation, JSON built once, Arrow written once); `SimulationDataStore.particles`/`particlesVersion`; `DatasetStorage.particleFile`/`readParticles`, `SimulationStorage` finding the file as RPC does (`SimulationData.getParticleDataFileOf`, new) and reading it without the `Cachetable` (RPC's `getParticleDataBlock` puts its blocks there); `data.particles` in `/api/v2/capabilities`. vcell-core: `ParticleDataBlock.readParticles`, the block's own line parser streamed (one parser for RPC and v2, so the same refusals), to a `ParticleSink`. vcell-api-mapping: `ParticlesMapper.ParticleTable` (primitive arrays, species sorted, positions regrouped stably) and its `Collector`, `toDto`/`toArrow`/`fromArrow`, `validateQuery`/`validate`; `ArrowStream` gains string dictionaries (`StringDictionary`, `dictionaryField`, `readWithDictionaries`, `dictionaryValues`) and `float64NonNullField`, and now closes its writer (which keeps a copy of every dictionary it wrote) before its allocator, discarding the end-of-stream marker closing writes when the stream failed. The spec: `ParticleSpecies.positions` is `@Float64` (a list of lists of the `Float64` schema; `Float64SchemaFilter` follows nested lists), the first use of the plain `Float64` schema. **Defaults taken** (§2.3, §2.6): results without particles are `400` like `field-values`' non-spatial answer, codes `not-spatial` and new `no-particles`; an absent `species` is an empty `200`; the JSON cap counts 3 values a particle, applied with `field-max-values` to the particles kept (one species when asked); **both limits are checked while the file is read**, stopping at the limit, since a text file gives no count before it is read (§4.3's "before it is read" holds for fields and tables, not here); **the read never holds more than it has reserved** (#2421 review: a first version reserved at most a quarter of the budget once and checked only `field-max-values` while reading, so a 10 M particle set was read whole, holding about 840 MB, before its `413`): the reservation starts small (at most the file's bound, its length over 8 bytes, the shortest line) and grows by doubling before each particle that needs more, at 84 bytes a particle (the collector's peak while its arrays grow or the table is built) plus the species names; a set over `field-max-values`, the JSON cap or what the whole budget can hold while reading is `413` at its first particle over that limit, a budget that cannot grow is `503`, and a read whose request gave up (the worker timeout) stops within 1,024 lines once its reservation is closed; the reservation is resized to the table and its response after the read; no particle cache (each response reads the file; §5.1 lists none); the `ETag` hashes the data simulation, job, task, time index and time, the particle file's `stat`s, the species and the representation; the Particles record has no version field (the `ETag` carries it). **Scope:** Smoldyn particle files only (§3); the molecule positions of hybrid PDE/particle FEniCSx bundles (#2160) stay with the bundles (first design Q-2, HV-6); SpringSaLaD is Bulk results. Tests: `ParticlesArrowTest` (mapping, Fast: every saved time of the particle fixture and of a copy with three interleaved species, read line by line, equal to RPC's block in JSON and Arrow at several batch sizes and mapped back by `toParticleDataBlock`; one species is the whole answer's; empty sets; malformed files refused as RPC refuses them; negative controls: swapped coordinates, mislabelled species, the wrong time, a short stream, a stream that is not particles; the query's and the dataset's validation), `ArrowStreamTest` (a dictionary stream leaves no Arrow memory, complete or failed, and a failed one has no end-of-stream marker; before the writer was closed, every dictionary stream failed with "Memory was leaked"), `ParticleReaderTest` (Fast: the memory accounting over a synthetic storage: every particle kept is covered by the reservation; a 10 M set over an 8 MB budget is `413` at the budget's limit, under 100,000 lines read; the JSON cap likewise; a read whose request timed out stops within 2 s; negative control: the first version's accounting reads such a set to `field-max-values`, holding over 200,000 particles beyond its reservation), `ParticlesResourceTest` (HTTP: the access matrix in both representations; every saved time of both fixtures over HTTP, JSON and Arrow, mapped back by the desktop equal to `DataServerImpl.getParticleDataBlock`, one species too, and a negative control that the last time served for the first fails; every `400` code with nothing read, `404 no-results` without storage, `406`, `401`, `413` (JSON cap; `field-max-values`), `503` (stalled storage; no reservation free); `304` per representation and species without reading the file, the other representation and another time not matching, `*` only for particles that exist, an earlier `ETag` not revalidating once the time is no longer served, the `ETag` changing when that time's file changes and not when another's does, revalidation re-running the access check; the `Accept` matrix; a client leaving during the read releases its reservation, JSON and Arrow), `DatasetInfoAnonymousOffTest` (`401` with the switch off, before validation or storage), the capabilities tests | ~300 |
| 9 | Desktop | _From step 7's review (#2422): #8 checks every function of its body, so the facade sends **only the requested function and the functions it uses** (its dependencies in the `OutputContext`), not the whole `OutputContext`: one `vcField` or reserved-name output function the user has elsewhere in the document would otherwise make every query `400`. (A `vcField` written in an output function stays refused after decision A, 2026-12-03; one reached through a stored function is evaluated, row 7.)_ Facade for D5, D13, D15 (§6.1), the desktop LRU (the launcher's `--add-opens` landed in step 2); the live measurement of §7.4 recorded here; switch only within budget. **Built in #2428** (one PR with dataset-metadata step 7, decision H: one facade for the eight methods). **Built, measured, accepted:** §7.4's third run (2026-12-04, dev 8.3.7.10) is recorded in §7.4 and accepted by the lead architect the same day, met at the median with three documented exceptions (the near-constant huge field, p95 tails within noise, the Arrow header on sub-3 KB membrane fields). The first run's misses were fixed in #2428 (one `HttpClient` per session, a mesh's element tables read alongside its structure) and #2432 (gzip in 1 MiB chunks, zeroed missing slots). After D-20 step 1 (#2436) a `429` from the data endpoints, once `RetryAfterHttpClient`'s one retry is used, is `ProblemMapper.SERVER_BUSY` (`aTooManyRequestsIsTheServerIsBusyWithNoRpc`, `a429IsAskedAgainOnceAfterRetryAfterOnTheSharedClient`). vcell-apiclient: `SimulationDataV2Facade` and `SimulationDataClient` (§6.1 _as built_: routing, caches, failures, the measurement switch `vcell.desktop.dataV2`), `LocalDataSetControllerMessaging` delegating D1, D2, D3, D5, D13, D14, D15, D24, surefire's `--add-opens`. vcell-api-mapping: `FieldValuesMapper.blockFromArrow`. **Defaults taken** (§6.1): `400 unsupported-mesh` sends that mesh to RPC; metadata revalidated after 1 s, bulk reads on the cached `info`; caches of 64 descriptions, meshes weighed within 32 MB (≤ 8), 32 MB of fields (≤ 8 MB each), #8 and particles not cached; a body stalled 30 s abandoned; block time stamp 0; timeouts 30 s / 60 s; only the exact `VCSimulationDataIdentifier` class over v2. **Stage timing (§7.4 item 2):** step 1's `StageTimer` on `/field` (stages source, domain, times, variable, mesh, field, encode) and `/grid` (source, domain, mesh, encode) verified; the facade adds its own per-call line (`vcell.desktop.dataV2.timing`). Tests: `SimulationDataV2FacadeTest` (fakes, 33: each method over v2 with its request, one request for a viewer's metadata, `ETag` revalidation of `info`, mesh and fields, the field LRU's budget and a field over a quarter not kept, the `OutputContext` functions appended with `SimulationData`'s refusals, only a function's dependencies in #8's body and no #8 cache, exact time matching and its revalidation, an answer of another time, Chombo's NaN fill, what stays on RPC, `unsupported-mesh` to RPC and another `400` reported (control), 404 final, every other failure reported once with no RPC, Arrow missing, the switch), `SimulationDataClientHttpTest` (stub server, 11: a body that stalls mid-way abandoned, a non-gzip body closed, paths, `Accept`, gzip with the wire size, `If-None-Match` and `304` (also one that names `Content-Encoding: gzip`), the #8 body, problems, a short stream and a body of another type refused), `FieldValuesBlockFromArrowTest` (4), vcell-rest `DesktopDataFacadeEquivalenceTest` (all six fixture families over HTTP through the facade equal to `DataServerImpl`: D1/D3 with the desktop's functions, D2, D14, D24, the mesh, every stored field and function at three times, every desktop function through #8 with one function sent for one that uses no other, particles at every time; each block's variable type, name and time as RPC's; a stored variable read through a clashing `OutputContext` as RPC reads it; a second field read is a `304`; RPC only for the Chombo mesh and post-processing; control: some field changes over time), `NoTokenSessionHttpTest` (a session not signed in reads results metadata over v2 with no token; D19 still refused locally), and the gated `LiveDesktopDataMeasurementTest` (§7.4 item 1, DM §6.4; one command in its comment; prints the table).  **Stored `vcField` functions** (after #2427 wired the server's field data lookup): `StoredFieldDataFunctionTest.theDesktopFacadeReadsItAsRpcDoes` reads #2427's fixture (FV_2D_101 with a stored function of two `vcField` calls) through the facade: D1 and D3 list it, D15 at every saved time is RPC's block over #7 (values in its domain, type, name, time), with no RPC call; a desktop function using it goes over #8 and equals RPC's block at every saved time (decision A, 2026-12-03, #2431; it was #8's `400 expression-rejected` before), while one writing `vcField` itself is still #8's `400 expression-rejected`, reported as a `DataAccessException` without RPC. **Found by the type comparison (#2428's review):** a stored function whose expression uses no field (Chombo's `KFlux_nm_cyt = 1.0`, declared `volume-region`) is evaluated by `DataSetControllerImpl.evaluateFunction` over every volume element and labelled `Volume` by RPC, while #7 labelled it with the declared kind; _fixed on the server by #2429_ (field values report the kind the evaluation produced; `valuesVersion` representation `field-values/2`), and the equivalence test now requires the same variable type as RPC for every block. | ~600 |
| 10 | Field data | #4-#7 under `{fd}`; `FieldDataWindowManager` through the facade. **Server side built in #2434** (with dataset-metadata step 8, #2; the desktop part builds on #2428 (merged), plan in the PR). vcell-rest `org.vcell.restq.v2.data.FieldDataDatasetResource` under `/api/v2/data/field-data/{fieldDataId}`: `GET …/info` (`getFieldDataInfo`), `…/meshes/{meshId}` (`getFieldDataMesh`), `…/meshes/{meshId}/volume-elements` (`getFieldDataMeshVolumeElements`), `…/meshes/{meshId}/membrane-elements` (`getFieldDataMeshMembraneElements`), `…/field-values?variable=&timeIndex=[&subdomain=]` (`getFieldDataFieldValues`). **The readers are reused, not copied:** `ResolvedDataset` now also describes a field data set (`ofFieldData`: its `ExternalDataIdentifier`, job 0, task 0, final), `DatasetStorage` takes the storage identifier as a `SimResampleInfoProvider` (a `VCSimulationDataIdentifier` or an `ExternalDataIdentifier`, both of which `DataSetControllerImpl` and `SimulationData.SimDataFileLocator` already read), and the endpoint bodies of `DatasetInfoResource`, `MeshResource` and `FieldValuesResource` became static helpers (`answer`, `structure`, `table`, `values`) that both the simulation and the field data resources call, so the limits, reservations, release-before-read, write deadline, `ETag`s, `304`, `If-None-Match: *`, `Accept` negotiation and error codes are the same code. Resolution (`SimulationDataStore.resolveFieldData`): `AccessPolicy.canReadFieldData` (owner and admins, DM-17; anonymous `false` without a query), then the `vc_externaldata` row (`FieldDataDbDriver.fieldData` in vcell-server, through `FieldDataLookup`: one primary-key lookup joined to `vc_userinfo`, no DDL), both before storage. `data.field-data` in `/api/v2/capabilities` (`Capabilities.FEATURE_DATA_FIELD_DATA`). **Defaults taken** (for the lead architect to confirm): (1) **one new feature group, `data.field-data`, for all five endpoints**, not the existing `data.mesh`/`data.field-values` and not dataset-metadata step 8's `data.field-data-info`: a published group is never given a new meaning (a client seeing `data.mesh` on a step-5 server would otherwise call field data paths that 404 there), and the field data viewer needs `info`, the mesh and the values together, so one switch; (2) _first built as_ **`info` lists no functions**, as DM §2.2 said, also for field data copied from a simulation's results. _Decided 2026-12-04 (lead architect, option (a); DM §2.2 amended):_ **field data lists and serves the functions stored with it**: `fieldDataCopySim` copies the source's `.functions`, so a copy lists the copied functions in `info`, as RPC D1/D3 do on the `ExternalDataIdentifier`, and `GET {fd}/field-values` evaluates them as any stored function (the same `FieldReader` path, reservations and `500` for one that fails), `vcField` included (#2427's lookup, by the field data's owner); image field data (`fieldDataAdd`, whose `.functions` holds only comments) lists none. Still no #8 under `{fd}`. The unused `DatasetInfoMapper.toFieldDataDto`, which refused functions, was removed; (3) **a refused caller is `404 not-found`** with the same body as for a key that is no field data (a missing row, a simulation's key, an id of another table), never `403`; **anonymous callers with the data area's switch on get `404`** (the access matrix), **with it off `401`** before validation (the data area's one switch, DM-22, as on every data endpoint); (4) **a row whose files storage does not have is `404 no-results`** ("Field data N has no data files."; field data has no job rows, so there is no `no-results` before storage); (5) `info`: `simulationId` = `dataSimulationId` = the field data id, `jobIndex` 0, `resultsFinal` true, `format` from storage (field data files are finite volume; tested `finite-volume` on both writers); its `resultsVersion` uses the representation `field-data/dataset-info/3` (`field-data/dataset-info/4` since the non-spatial results design §3.4) and the field data's storage key, so it never equals a simulation's; (6) **versions and cache keys** name the data by `ResolvedDataset.storageKey()`: the data simulation's key for simulations (their `ETag`s are unchanged by this PR) and `field-data/<key>` for field data, so a field data set and a simulation never share a field cache entry, `meshVersion` or `valuesVersion` even if their keys coincided (they cannot: one key sequence; the control test reads the same files both ways); (7) operation ids are the simulation ones prefixed `getFieldData…` (`getFieldDataFieldValues`, not `getFieldDataValues`), tag **Simulation data** as §2 says for the data area (the core endpoint `/api/v2/field-data/{fieldDataId}/referencing-documents` uses the **Field data** tag); (8) no #8 (`POST …/field-values/query`) and no #9 under `{fd}`, as §2.1 says. Tests: `FieldDataDatasetResourceTest` (HTTP, real field data: rows by `DatabaseServerImpl.saveFieldDataEDI`, files by `DataSetControllerImpl.fieldDataAdd` from an image with a NaN and an infinity, and by `fieldDataCopySim` from the FV_3D_MEMBRANE and FV_2D_101 fixtures, so as "save as field data" writes them; the access matrix on all five endpoints (anonymous, unlinked login, owner, other user, admin, no such row, the key of the caller's own simulation) with storage untouched on every refusal; `info` equal to RPC `getDataSetTimes` and `getDataIdentifiers` with `getFunctions`' functions; the mesh rebuilt from #4-#6, JSON and Arrow, `describe`-equal and `compareEqual` to RPC `getMesh` on all three; every variable at the first, a middle and the last time, JSON and Arrow, mapped back by `toSimDataBlock`, bit-identical to RPC `getSimDataBlock` on the `ExternalDataIdentifier` with RPC's block type as `kind`; the image's values as written; every copied function of the FV_2D_101 copy at the first, a middle and the last time, JSON and Arrow, equal to RPC `getSimDataBlock` on the `ExternalDataIdentifier` inside its domain with RPC's block type, and non-`200` where RPC fails; a copied function reading the copy's own data through `vcField`, at every time, equal to RPC and to its known values; negative controls (another function's values, the wrong time); image field data lists no function, on v2 or RPC; `subdomain=` the whole field at its elements; negative controls (the last time for the first, another channel, another field data set all differ); every `400` code with its field, nothing read before resolution and no block before the checks; `404` for a mesh the field data has not; `no-results`; `406`; `413` (JSON cap; `field-max-values` with block reads refused); `503` with `Retry-After`; `401` for an invalid token; `304` per endpoint and representation without a block read, the other representation not matching, `*`; `ETag`s changing with `.log`, `.mesh` and the zip; revalidation re-running the access check; field data and simulation versions differing for the same files), `DatasetInfoAnonymousOffTest` (the five endpoints `401` with the switch off, before validation or storage), the capabilities tests; _#2434 review:_ `FieldDataDbDriverSqlTest` (Oracle_IT, Oracle and PostgreSQL, with the PostgreSQL plan), and `FieldDataLookup` keeps the query's error when releasing the connection also fails (the release error suppressed beside it; `FieldDataLookupTest`). _Merged with D-20 step 1 (#2436):_ the five endpoints admit anonymous callers (optional sign-in), so the limiter's OpenAPI filter documents `429` and the anonymous `503` on them, as on the simulation data endpoints; the limiter charges an anonymous request before it reaches the endpoint, whose answer is then `404`. _Merged with D-20 step 2 (#2435):_ a field data set is resolved with the caller's data share (`ResolvedDataset.ofFieldData(row, share)`), so its worker calls and reservations take `dataset.share()` through the same reader paths as a simulation's; since only signed-in callers resolve field data, that share is always the signed-in one today, and the five endpoints' `413` descriptions do not carry the anonymous-share sentence the simulation endpoints gained (an anonymous caller is answered `404` before any read). **Found on the way:** `fieldDataCopySim` copies `.mesh`, `.functions`, `.subdomains`, `.log` and the zips but not `.meshmetrics`, so a copy's membrane metrics are absent on RPC and on v2 alike (`null` in the metric columns; read from the code, the equivalence test agrees). **Desktop part built in #2439** (on #2428's facade, no new endpoint). vcell-apiclient: `SimulationDataClient` gains `getFieldDataInfo`, `getFieldDataMesh`, `getFieldDataMeshVolumeElements`, `getFieldDataMeshMembraneElements`, `getFieldDataFieldValues` (the simulation calls' representations, headers, timeouts and body watchdog: `info` and the structure JSON, the rest Arrow, gzip, `If-None-Match` on `info`, the structure and the field); `SimulationDataV2Facade`'s dataset key carries a kind (`SIMULATION`, `FIELD_DATA`) and maps an `ExternalDataIdentifier` (exact class, with a key) to `(FIELD_DATA, key, 0)`; every method dispatches its requests by kind and otherwise runs the simulation path unchanged (same mappers, same caches, same failure mapping). **Moved to v2** for field data: D1, D2, D3, D14, D24 from `{fd}/info` (the viewer's `OutputContext` functions appended to D1/D3 as for spatial results, which is what RPC does for field data); D5 from `{fd}/meshes/0` with both element tables (all columns) read alongside the structure, `400 unsupported-mesh` to RPC as for simulations; D15 of a variable or stored (copied) function `info` lists, over `{fd}/field-values`. **Stays on RPC, its only path:** D15 of an `OutputContext` function **not stored with the field data** (the field data viewer's output functions, `FieldDataWindowManager.OutputFunctionViewer`; including a name defined after a clash in the `OutputContext`, which RPC then refuses itself) since there is no #8 under `{fd}`; D13 (`getParticleDataBlock`; no #9 under `{fd}`, and `info` says there are no particles); merged datasets and old-style identifiers as before, and a subclass of `ExternalDataIdentifier` (exact class only). D-25 as for simulations: no fallback, no capability check, `404 not-found` final (`ObjectNotFoundException`), `429` `ProblemMapper.SERVER_BUSY`, everything else a `DataAccessException` naming "field data N"; **a session not signed in** gets `404 not-found` (`ObjectNotFoundException`) for field data, where RPC said "sign in" (the server answers anonymous callers `404` on `{fd}`, DM-17); unreachable in practice, since both callers first list field data through v1 (`getAllFieldDataIDs`), which needs a sign-in; `clientFunction` refuses a field data key with an `IllegalStateException` (unreachable: `getSimDataBlock` sends field data's output functions to RPC first; `anOutputFunctionOfFieldDataNeverReachesTheQueryPath` fails without that branch); Arrow missing fails every bulk read with `ARROW_MISSING` before any request; `vcell.desktop.dataV2=false` sends field data to RPC too. **Callers:** `FieldDataWindowManager` reads through `PDEDataManager` → `VCDataManager` → the connection's `LocalDataSetControllerMessaging`, so it reaches the facade unchanged; ROI painting's "field data as the underlay image" (`ROIMultiPaintManager`, D15 of variable 0 at time 0 with a `null` `OutputContext`) bypasses `VCDataManager` but calls the same `LocalDataSetControllerMessaging` (`ClientServerManager.getDataSetController()`), so it is `{fd}/info` + `{fd}/field-values` with no code change there; its picker's `getAllFieldDataIDs`/`getFieldDataShape` (v1 REST) are kept as they are (lead architect, 2026-12-04: reuse the existing endpoints, no new one). **Defaults taken** (for the lead architect to confirm): (1) the kind is part of the cache key, so a simulation and a field data set of the same number never share an `info`, mesh or field entry (tested with a negative control that drops the kind from the key); (2) D13 of field data goes to RPC without reading `info` (RPC answers its own "no particle data"); (3) an `OutputContext` name that is also a stored variable or function of the field data is read as stored over v2, as RPC reads it; (4) D24 of field data is `info.times`, which is what RPC's `getVtuTimes` answers for non-COMSOL data; (5) the field data's `info` is cached and revalidated as a simulation's (1 s), though field data does not change after it is written. **Tests:** `SimulationDataV2FacadeTest` (Fast, 44, 10 new: metadata in one `{fd}/info` and its revalidation, `OutputContext` functions appended and a clash refused, mesh over three `{fd}` requests and a `304`, stored variable and copied function over the GET with the field cache, output functions and particles on RPC, a time not listed, no shared cache entry with a simulation of the same number, every failure kind, Arrow missing, the switch; `otherIdentifiersStayOnRpc` now covers merged, old-style and an `ExternalDataIdentifier` subclass over all eight methods); `SimulationDataClientHttpTest` (Fast, 12, 1 new: the five `{fd}` paths and headers); `DesktopFieldDataFacadeEquivalenceTest` (new, @QuarkusTest, 5) against `DataServerImpl` on `FieldDataFixtures` (extracted from `FieldDataDatasetResourceTest`, which now uses it): image, FV_3D_MEMBRANE copy, FV_2D_101 copy: D1/D3 with and without the viewer's output functions, D2, D14, D24, the mesh (`describe`, `compareEqual`, then a `304`), every variable and copied function at first/middle/last time bit-identical (functions inside their domain), the field cache's `304`, the output functions equal to RPC with only them reaching RPC, D13 on RPC; ROI painting's read (RPC's block over v2, no RPC call); negative controls (some field changes over time, another variable differs, another user's and a missing field data set a final `404` with no RPC, two field data sets differ). A mutation serving time index 0 for every field data read fails it (caught by the facade's time check) | ~300 |
| 11 | pyvcell (its repository) | `get_mesh`, `get_field`, pyarrow | ~250 |

- Steps 2-4 ship no endpoint. Steps 5-8 can ship to dev as they land; prod waits for D-20 only for anonymous access
  (DM-22), and for step 9's measurements for the desktop switch (plan §5.1).
- vcell-fluxcd: nothing for stage A on dev and stage, beyond checking rest's 1000 Mi against §4.3's budgets; stage B's
  `rest-data` sizes `inflight-bytes` and `field-cache-bytes` to its memory.
- **Retiring** D5, D13, D15 follows plan Phases 7-8 on telemetry; D21-D23 retire only after FM-9 is revisited.
