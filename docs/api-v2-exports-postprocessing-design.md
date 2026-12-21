# API v2: thin v2 for exports (D17) and post-processing data (D18) (design)

_Amended 2026-12-12 (lead architect):_ the operations built here are transitional ([style guide §0](api-style-guide.md)) for post-processing: `getPostProcessingInfo`, `getPostProcessingImage` and
`queryPostProcessingTimeSeries`. The export operations are final, not transitional (EX-1, CD-105; style guide §0).

Status: **proposed 2026-12-07, decided 2026-12-09** (lead architect; every question in §10, EX-1 to EX-11 and PP-1
to PP-7, is decided; EX-11 reversed 2026-12-10, §10): EX-1 **against the recommendation** (one endpoint per format; request bodies grouped in five
families, amended 2026-12-09; display masks computed by the server, 2026-12-09), EX-8 **against the
recommendation** (new N5 under random keys at `/n5Data`, no token), the rest as recommended. ~~Nothing here is built.~~
_Built (updated 2026-12-16; §8 gives each step):_ post-processing P1–P3 (#2536; the reader #2532, #2558; statistics a
page at a time #2557, #2566; read cost #2586, #2594) and its desktop facade behind `vcell.desktop.dataV2.postProcessing`
(#2554). Exports: the job table (#2550, #2562), DTOs and mappers (#2561), X1–X3 behind `vcell.api.data.exports.enabled`
(#2569, on for dev only), the export pod's runner (#2570, #2573, #2587), and the desktop facade for tables and volumes
behind `vcell.desktop.dataV2.exports` (#2574). Display masks (§4.2) and images and animations on the facade
(2026-12-16, PR #2612). The retention sweeper (§4.5, off by default: it only reports). Not built: N5 under random keys
(N5 stays on v1).

It moves the last two data RPC families the desktop calls, apart from the time-series group, to `/api/v2` as
**thin v2** (lead architect, 2026-12-06):

- one endpoint per remaining RPC method, or per small family, with the same semantics;
- Java serialization replaced by explicit DTOs: JSON for small structures, Arrow for large numeric arrays, plain
  byte streams for files;
- v2 conventions: `AccessPolicy` reads, problem+json, the D-20 limits, size caps, gzip, `ETag`s, telemetry;
- the desktop switched behind its existing interfaces through a facade;
- no new resource model and no new features.

The two families:

- **D17 `makeRemoteFile`**: server-side exports (CSV, HDF5, GIF, animated GIF, JPEG, QuickTime, NRRD, UCD, VTK, PLY
  and N5), every `ExportSpecs` variant. It includes the **export-status read** that plan §4 ("Export", "Bulk
  results") and the manifest list as missing, and the download of the produced file.
- **D18 `doDataOperation`**: the read-only post-processing operations (`DataOperation` subclasses) over a run's
  post-processing HDF5 file: the ROI statistics, and the images that FRAP-style data processing writes.

There is no RPC fallback (D-25). ~~Until the desktop switch ships, both RPC methods stay wire-compatible under
`rpc-wire-compatibility.md`.~~
_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._

It reuses, and does not restate, the decided designs: dataset metadata (DM-n,
[`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md)), field values and mesh (FM-n,
[`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md)), non-spatial results (NS-n,
[`api-v2-nonspatial-results-design.md`](api-v2-nonspatial-results-design.md)), the 3D viewer's data (VD-n,
[`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md)), run control and events
([`api-v2-run-control-design.md`](api-v2-run-control-design.md) §3, the `export-job` event) and D-20
([`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md)).

Abbreviations: DSI = `vcell-core/src/main/java/cbit/vcell/simdata/DataSetControllerImpl.java`, DSImpl =
`…/simdata/DataServerImpl.java`, ESI = `vcell-core/src/main/java/cbit/vcell/export/server/ExportServiceImpl.java`,
LDSCM = `vcell-apiclient/src/main/java/org/vcell/api/messaging/LocalDataSetControllerMessaging.java`, CRM =
`vcell-client/src/main/java/cbit/vcell/client/ClientRequestManager.java`, ERL =
`vcell-rest/src/main/java/org/vcell/restq/activemq/ExportRequestListenerMQ.java`, SEEC =
`vcell-rest/…/services/Exports/ServerExportEventController.java`, PPV =
`vcell-client/src/main/java/cbit/vcell/client/data/PDEDataViewerPostProcess.java`, Reader =
`vcell-core/…/simdata/Hdf5DataProcessingReaderPure.java`, `{job}` = `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}`.
Inventory ids are from [`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md). Line numbers are from `master` at
`d1a005bd80`.

---

## 1. Scope

| In | RPC (inventory id) | Desktop entry points |
|---|---|---|
| Exports, every format | `makeRemoteFile` (D17), plus v1 `POST /api/v1/export/N5` and `GET /api/v1/export/status` | `PDEExportDataPanel.startExport` (:1967-2119) → `DocumentWindowManager.startExport` → `CRM.startExport` (:4577) → `ClientJobManager.startExport` (:348) → `ClientExportController.startExport` (:72-81) → LDSCM `makeRemoteFile` (:462-484). `TestingFrameworkWindowManager.startExport` (:2796) joins the same path |
| Export download | none (a URL in the completion event) | `CRM.exportMessage` (:2883) → `CRM.downloadExportedData` (:2491-2640) |
| Post-processing data | `doDataOperation` (D18) | PPV :54-56, :73-79, :84-88, :263-266, :388-390; `DataProcessingResultsPanel.java:120-122`; VirtualFRAP's import (`LoadFRAPData_PostProcessingDataPanel.java:102-103`, `LoadFRAPData_PostProcessingDataDescriptor.java:73-76`) |

**Not in scope.**

- Local exports and local post-processing: `PDEExportDataPanel` for local runs (:2120-2135), VirtualFRAP's own exports
  (`VirtualFrapWindowManager.java:149-180`), `FieldDataWindowManager`, vmicro and vcell-cli call `DataServerImpl` or
  `ExportServiceImpl` in-process (`LocalDataSetControllerProvider`), not over RPC. Unchanged.
- In-process server uses of `doDataOperation`: `RasterExporter.java:301` (inside an export), DSI:3817 (D19's
  metadata), `SimulationData.java:1051-1058` (D15's post-processing block, the path VD-5 already serves),
  `SpatialSBMLSimResults.java:92`. Unchanged.
- Time series (D16) and line scans (D4): the time-series group.
- Exports of merged (comparison) datasets: they stay on RPC with every other merged-dataset read (DM-16). The facade
  sends only the exact `VCSimulationDataIdentifier` class to v2, as for the other facades.

## 2. Exports today (D17)

### 2.1 Two paths

The desktop sends N5 to v1 and everything else to RPC (LDSCM:465-483).

| | Every format except N5 | N5 |
|---|---|---|
| **Request** | RPC `makeRemoteFile(OutputContext, User, ExportSpecs)`, Java-serialized, sent with `returnRequired=false` and the `DATAEXPORT` message property (`RpcDataServerProxy.java:125-127`, vcell-core) | v1 `POST /api/v1/export/N5` with `N5ExportRequest` JSON (`DtoModelTransforms.n5ExportRequestFromExportSpecs`) |
| **Route** | api pod `/api/v0/rpc` → JMS `DataRequestQueue` on ActiveMQ Classic (`activemqint`) | ingress `/api/v1/export` → the `export` deployment (vcell-rest built with `vcell.exporter=true`) |
| **Who runs it** | the `data` deployment (`SimDataServer`, `servertype=CombinedData` on every site, 3 export threads by default; selector on `DATAEXPORT`, `SimDataServer.java:79-111`) | the `export` pod. `ExportResource.createN5Export` (:108-122) builds an `ExportJob`; ERL publishes it as JSON to the AMQP address `export-request` on Artemis (:85-95) and the **same pod** consumes it (:97-108) and runs it with a 15-minute timeout (:113-124) |
| **Entry** | `DSImpl.makeRemoteFile` (:375-385) → ESI | `ExportService.createExportJobFromRequest` (:55-) builds the job and resolves the data simulation (run-control §2.9) |
| **Code** | ESI (:71-190): one exporter per format (`ASCIIExporter`, `IMGExporter`, `RasterExporter`, `N5Exporter`) | the same ESI |
| **Output** | one file in the export directory, named by the export job id: `<id>.zip` (CSV, NRRD, UCD, VTK, PLY, multi-file images), `<id>.hdf5`, or `<id>.<ext>` for a single image or movie (ESI:127, :199, :250, :296) | a dataset named `<id>` inside a per-user, per-simulation N5 container under `/n5DataDir` (`N5Exporter.java:217-228`) |
| **Completion** | `ExportEvent` (Java-serialized `ObjectMessage`) on JMS `ClientStatusTopic` (`SimDataServer.exportMessage`, :140-150) → api pod → v0 `/events` → desktop | SEEC `fireExportEvent`: AMQP `client-status` (→ the in-memory queue behind v1 `/export/status`) **and** the v2 event log (`ExportEventLogWriter`, run-control §3.8) → `listMyEvents` → desktop |
| **Event `location`** | `VCELL_EXPORT_BASEURL` + file name: a URL on the site's web server, outside the API | `VCELL_S3_EXPORT_BASEURL` + container path + `?dataSetName=<id>` (ESI:336-350), read by S3 clients through the `/n5Data` route (s3proxy, read-only) |

The export job id is a `long` minted per request (`JobRequest.java`); it is also the output's name.

### 2.2 What the request carries

`ExportSpecs` (11 classes in the RPC closure; six golden samples in the strong tier, `ExportSpecs-ascii`, `-image`,
`-movie`, `-n5`, `-ply`, `-raster`):

| Part | Content | Note for a DTO |
|---|---|---|
| `VCDataIdentifier` | owner, simulation key, job index | becomes `simulationId` + `jobIndex`; the server resolves the data simulation (§2.9 of run control) |
| `ExportFormat` | 12 constants: `CSV`, `HDF5`, `QUICKTIME`, `GIF`, `ANIMATED_GIF`, `FORMAT_JPEG`, `NRRD`, `UCD`, `VTK_UNSTRUCT`, `VTK_IMAGE`, `PLY`, `N5` | the path segment of X1, one endpoint each (EX-1); no body carries it |
| `VariableSpecs` | names, mode (`one`, `multi`, `all`) | names only: no exporter reads the mode (the desktop always sends `multi`) |
| `TimeSpecs` | begin and end index, a mode, **and the client's copy of all times** | v2 takes the indices only; the server fills the array from `info.times`. The array is **read**, not just echoed: NRRD, UCD, VTK and PLY pick the time of each data block from it (`RasterExporter.java:324`, `:883`, `:1004`, `:1134`, `:553`), NRRD prints it in its header (:172), particle CSV reads particles at it (`ASCIIExporter.java:292`), QuickTime prints its range (`IMGExporter.java:729`). No exporter reads the mode |
| `GeometrySpecs` | mode (`selections`, `slice`, `full`), axis, slice; **`SpatialSelection[]` stored as Java-serialized `byte[][]`** (`GeometrySpecs.java:34-50`) | a sealed choice, only where the format's exporter reads geometry (§4.2); selections need their own DTO |
| `FormatSpecificSpecs` | one of `ASCIISpecs` (CSV and HDF5), `ImageSpecs` (GIF, JPEG **and animated GIF**), `MovieSpecs` (QuickTime only), `RasterSpecs` (NRRD), `PLYSpecs`, `N5Specs`; UCD and VTK read none | five request families carrying only the fields their exporters read (§4.2) |
| `ASCIISpecs.simNameSimDataIDs` | **several simulations** in one CSV (the panel's "Choose Sims to export together", `PDEExportDataPanel.java:740-760`), each with its scan constants; `exportMultipleParamScans` selects **several scan jobs** (`ASCIIExporter.java:655-680`) | the tables family's `simulations` list; every simulation and job named is read, so each is access-checked (§4.6) |
| `DisplayPreferences` (inside `ImageSpecs`, `MovieSpecs`, `PLYSpecs`) | colour mode, scale range, special colours, auto and all-times flags, and **`domainValid`**, a `BitSet` of the mesh indices where the variable is defined, built by the desktop per variable (`PDEExportDataPanel.java:1989-2024`, from `DataInfoProvider.isDefined`) | `ExportDisplay`, **without** `domainValid`: the image renderer reads it (`PDEOffscreenRenderer.java:285`), and the export pod computes it from the mesh and the variable's domain (§4.2, decided 2026-12-09) |
| `OutputContext` | the user's functions, evaluated on the server by the exporters | sent as #8's `FunctionDefinition`s, validated by `ClientFunctions` as #8 does (FM-10) |
| `HumanReadableExportData`, simulation and context names | labels: model, application, simulation, scan values; copied into the completion event and the desktop's local export history (`CRM.java:2740-2770`). **Two exceptions**: `N5Exporter` reads its `subVolume` map into the N5 metadata (`N5Exporter.java:139-141`), and CSV/HDF5 print the context name and each simulation's name and scan values into the file header (`ASCIIExporter.java:691`) | labels stay optional display data; the sub-volume map moves into the N5 request, and the header text into the tables request (§4.2). `ExportSpecs`'s simulation name is never read |

### 2.3 Download and storage today

- **Desktop**: on `EXPORT_COMPLETE`, `CRM.exportMessage` (:2883-2892) calls `downloadExportedData` unless the format
  is N5. It fetches `location` with Apache `HttpClient` into a `ByteArrayOutputStream` (whole body in memory, capped
  by Java at 2 GB), picks the file type from the URL suffix (`.mov`, `.gif`, `.jpeg`, `.hdf5`, else zip,
  :2608-2632), asks for a file name and writes it. N5 completions are only recorded in the history: pyvcell and vcell-fiji
  (§2.6), not the desktop, read N5.
- **Storage**: the export directory is an NFS share (`/exportdir` on `api`, `data` and `export`, from the same
  `vcell/export` volume on every site). No cleanup of it was found in this repository or in vcell-fluxcd.
- **Desktop de-duplication**: one download prompt per export job id, whichever feed brings the completion
  (`V2EventSession`, the last 1,000 ids; `CRM.getExportsRecord`).

### 2.4 Events, and the status gap

- Since #2390 a signed-in desktop reads v2 events for jobs and v0 `/events` for data-job events and **RPC exports**
  (run-control §4.1). v2 `export-job` events come only from the export pod; the RPC path in the data pod writes
  none (decided 2026-12-01, plan §3.5).
- **Known gap** (run-control §4.1, plan §4): an `export-job` event the writer drops means no download prompt, and
  after a `410` resync "exports are not re-read". There is no v2 read of an export job. The v1 read
  (`/export/status`, :79-84) is an in-memory list per export pod, lost on restart, which the desktop no longer reads.
- `ExportJobEvent` has no labels (`HumanReadableExportData`), so a v2-delivered completion records a thinner history
  entry (run-control step 4, "Open for step 7").
- `EventMapper.toDomain` parses `exportJobId` with `Long.parseLong` (:125): the desktop's `ExportEvent.jobID` is a
  `long`. Any v2 id must stay numeric, or this mapper changes (EX-4).

### 2.5 Sizes (measured 2026-12-07)

Read-only listing of the shared export directory from the dev `export` pod (top level only, `find -maxdepth 1`):
**16,740 files, 851 GB**; about **1,100 new exports a year** in 2025 and 2026 (1,109 and 1,120 files).

| Output | Files | p50 | p90 | p99 | Largest |
|---|---|---|---|---|---|
| `.zip` (CSV, NRRD, UCD, VTK, PLY, image sets) | 13,051 | 0.94 MB | 63 MB | 398 MB | 2.4 GB |
| `.hdf5` | 1,321 | 157 MB | 847 MB | 2.2 GB | 5.0 GB |
| `.MOV` | 1,027 | 2.5 MB | 21 MB | 632 MB | 907 MB |
| `.GIF` | 520 | 0.5 MB | 6.1 MB | 48 MB | 95 MB |
| `.JPEG` | 817 | 11 KB | 137 KB | 0.95 MB | 2.2 MB |
| all, 2025-2026 | 2,229 | 3.1 MB | 562 MB | 1.65 GB | 4.9 GB |

- **Requests are small**: the six serialized `ExportSpecs` samples are 2.7-6.6 KB (`-ascii`, with two spatial
  selections, is the largest). A JSON DTO is of the same order; long drawn curves add a few KB. An RPC image or
  animation request also carries a `domainValid` mask per variable, one bit per mesh element (125 KB for a
  10⁶-element mesh); a v2 request carries none, because the server computes it (§4.2). Step 1 measures real request
  sizes.
- **Downloads are large**: an HDF5 export over 2 GB cannot be downloaded by today's desktop at all (the in-memory
  buffer), and 1 % of them are.
- N5 containers were not measured (a per-user tree on the same volume); step 1 does it, read-only.

### 2.6 Clients of export output

| Client | Creates exports | Reads the output |
|---|---|---|
| Desktop (`vcell-client`, `vcell-apiclient`) | RPC `makeRemoteFile` (every format but N5), v1 `POST /export/N5` | downloads non-N5 files from the event's `location` (§2.3); never reads N5. It records every completion, N5 included, in `~/.vcell/exportMetaData.json` (`CRM.updateExportMetaData`, :2721-2790) |
| pyvcell | v1 `POST /export/N5`, polls v1 `/export/status` (`vcml_remote.py:118-160`) | N5 through `/n5Data` with TensorStore |
| **vcell-fiji** (`virtualcell/vcell-fiji`, module `view-simulation-results`, the Fiji/ImageJ plugin) | none: it calls no `/api/v0`, `/api/v1` or `/api/v2` operation | N5 through `/n5Data` (below) |
| webapp-ng | none found | none found |

vcell-fiji, read at `main` `3155970` (release 2.0.1, the version its Fiji update site serves). It is not being
archived and must stay compatible.

- **How a user gets an export into it**: (1) the desktop's local history file `~/.vcell/exportMetaData.json` on the
  same machine (the plugin reads its `N5` entries and refreshes when the file changes); (2) a URL pasted into "Open
  N5 URL"; (3) an example list fetched from `https://vcell.org/export/n5examples.json` (9 entries, on the prod and dev
  hosts). It never lists exports from the server.
- **Reader**: `n5` 3.5.0, `n5-imglib2` 7.0.0 and `n5-aws-s3` 4.3.0 over the AWS SDK for Java v1 (`AmazonS3`), not an
  HTTP reader. The endpoint is the URL's scheme and host only, the bucket is the **first path segment**, path-style
  access, region `site2-low`, anonymous credentials (`SimResultsLoader.createS3ClientAndReader`). The dataset is the
  `dataSetName` query parameter, which is then dropped. So a URL it can open has the form
  `https://<host>/<bucket>/<key>.n5?dataSetName=<id>`, served by an S3-compatible server at the host root.
- **Metadata**: the export labels come from the local history file (or the example list); units, channels and masks
  from the dataset's N5 `attributes.json`.
- **Hosts**: no data host is hard-coded; the host is whatever the URL names. The example list's URL is fixed.
- **Authentication**: none. The credential fields in the "Open N5 URL" dialog are never passed to the S3 client, and
  the reader cannot send an `Authorization` header without a code change.
- **Distribution**: the Fiji update site `VCell-Simulations-Result-Viewer` (`sites.imagej.net`), uploaded by a
  manual GitHub workflow; Java 8, parent `pom-scijava` 36.0.0. A clean build on 2026-12-09 failed resolving a
  transitive runtime dependency (`org.apache-extras.beanshell:bsh:2.1.0`, whose jar is no longer published), so a
  new release needs a dependency fix first.

## 3. Post-processing today (D18)

### 3.1 The three operations

All read one file, the run's post-processing HDF5 (`SimID_<key>_<job>_.hdf5`, group `/PostProcessing`), through
`Reader` from `DSI.doDataOperation` (:596-631). `DSImpl.doDataOperation` (:275-283) passes straight through.
Non-`SimulationData` datasets (merged, field data) answer `null` (DSI:603-604).

| Operation (request → result) | What it returns | Reader |
|---|---|---|
| `DataProcessingOutputInfoOP(id, includeStats, OutputContext)` → `DataProcessingOutputInfo` | the post-processing times; per **statistic** channel its name, unit and its values at every time; per **image** variable its name, `ISize` (x, y, z), origin and extent; plus a map from a post-processing **function** of the `OutputContext` to the image variable it uses | :20-89. **`includeStats` is ignored**: the statistics are always included. The `OutputContext` is used only for that name map (:68-87) |
| `DataProcessingOutputDataValuesOP(id, variable, TimePointHelper, DataIndexHelper, …)` → `DataProcessingOutputDataValues` | one image variable's values at the requested times, `double[time][pixel]` | :92-133. Times are matched **exactly** against the post-processing times (:95-107), else an error. **The `DataIndexHelper` (a slice, or chosen indices) is ignored**: whole images are returned |
| `DataProcessingOutputTimeSeriesOP(id, TimeSeriesJobSpec, OutputContext, allTimes)` → `DataProcessingOutputTimeSeriesValues` (a `TSJobResultsNoStats`) | image variables at chosen pixel indices over a time window and step, as `values[var][1 + index][time]` | :136-193. The spec's statistics flags, ROI `BitSet`s and crossing indices are ignored |

The file layout (fixture `fields/fv3d_1003/SimID_1003_0_.hdf5`): `/PostProcessing/Times`, `/PostProcessing/VariableStatistics/time000000…`
(one vector of all channels per time) and one group per image variable with one 2-D dataset per time.

### 3.2 Callers

| Caller | Operation | For |
|---|---|---|
| PPV `createPostProcessPDEDataContext` (:54-56) and `PostProcessDataPDEDataContext.refresh…` (:263-266), with the viewer's `OutputContext`; the "Post Processing" tab's check (:388-390), without | Info | the post-processing tab of the PDE data viewer (`PDEDataViewer.java:1673`, and its copy at :2755) |
| PPV's own `DataSetController` (:73-79) | TimeSeries | its time plot at chosen pixels; `getDataSetTimes` answers the **post-processing times** (:134-136) |
| PPV's own `DataSetController.getSimDataBlock` (:84-88) | DataValues, one time, all indices | its image display |
| `DataProcessingResultsPanel.getDataProcessingOutputInfo` (:120-122) | Info with statistics | the "Data Processing Output" statistics plot (`PDEDataViewer.java:1671`) |
| VirtualFRAP import from a simulation (`LoadFRAPData_PostProcessingDataPanel.java:102-103`, `…Descriptor.java:73-76`) | Info, then DataValues at **all times**, one slice | loads a post-processing image series as FRAP data |

### 3.3 What VD-5 already moved, and what is left

VD-5 serves **post-processing image variables through `field-values`** (`FieldReader.readPostProcessing`, :416-460,
built in #2484): that is D15 for a post-processing variable, which `SimulationData` answers with a
`DataValuesOP` at the **closest** post-processing time to a dataset time (`SimulationData.java:1030-1058`), indexed by
the dataset's `info.times`. It is the main data viewer's path.

Left for D18 is everything that goes through `doDataOperation` itself:

- the **catalogue** (Info): statistics with their values, image sizes, origins, extents, units, the post-processing
  times. `info` lists post-processing variables by name and kind only;
- **image values by post-processing time** (DataValues), used by the post-processing tab and VirtualFRAP. They index
  the post-processing times exactly, not the dataset times;
- **time series at pixels** (TimeSeries), used by the post-processing tab's plot.

### 3.4 Found on the way

- **TimeSeries window bug** (Reader :171-188): values are stored at `[…][timeIndex]`, the index into **all**
  post-processing times, in an array sized to the **window**. A window that does not start at the first time, or a
  `step` other than 1, writes to the wrong column or throws `ArrayIndexOutOfBoundsException`. Fixed in the shared
  reader in step 1, so RPC and v2 agree, with a test that fails on today's code.
- `includeStats` and the `DataIndexHelper` are ignored (above). v2 keeps those semantics and does not offer the
  parameters (§5.2), so the wire never claims something the reader does not do.
- There is **no strong-tier sample** for `DataOperation` or `DataOperationResults` in the wire gate (only the core
  tier covers them). PP-5.

### 3.5 Sizes

| Result | Fixture (measured) | Typical (estimate) | Worst case (from code) |
|---|---|---|---|
| Info | `fv3d_1003`: 3 times, 20 statistic channels, 2 images of 71×71; `SimID_946368938`: 5 times, 16 channels; `MembraneFrap3D`: 6 times, 8 channels, no image | 10-50 channels × 10²-10³ times: ≤ 50,000 values, under 1 MB of JSON | channels × times grows with output times; capped (§5.3) |
| DataValues, one time | 71×71 = 5,041 values, 40 KB | a FRAP image of 256² to 512²: 0.5-2 MB | `x·y·z` of the post-processing grid, bounded by the simulation mesh |
| DataValues, all times (VirtualFRAP) | 3-5 × 40 KB | 100-500 times × 0.5-2 MB: 50 MB-1 GB **in one RPC reply today** | unbounded |
| TimeSeries | — | a few pixels × 10³ times: tens of KB | variables × indices × times |
| post-processing `.hdf5` file | 10-262 KB (four fixtures) | | |

Step 1 records the real distributions on dev (how many results have a post-processing file, its channel count,
image sizes and times), and how often the post-processing times differ from `info.times`.

## 4. Export endpoints (D17)

### 4.1 Endpoints

In the data area (`rest-data`), tag **Exports**, DTOs in `org.vcell.api.dto.exports`, mappers in
`org.vcell.api.mapping.exports`. Feature group `data.exports`.

| # | Replaces | Method and path | operationId | Request | Response |
|---|---|---|---|---|---|
| X1 | D17 `makeRemoteFile`; v1 `exportN5` | `POST /api/v2/data/exports/{format}`, one endpoint per format (below) | `create<Format>Export` (`createCsvExport`, …, `createN5Export`) | JSON request of the format's family (below); optional `Idempotency-Key` header | `202` `ExportJob`, `Location: /api/v2/data/exports/{exportJobId}` |
| X2 | v1 `exportStatus` (the missing export-status read) | `GET /api/v2/data/exports/{exportJobId}` | `getExport` | none | `200` `ExportJob` |
| X3 | the event's web-server URL | `GET /api/v2/data/exports/{exportJobId}/file/{fileName}` | `getExportFile` | optional `Range` (one range) | the file's bytes, its media type, `Content-Disposition: attachment` |
| X4 | N5 reads through the API: **not built** (EX-8 keeps it a later option, with a vcell-fiji release) | `GET /api/v2/data/exports/{exportJobId}/n5/{key}` | `getExportN5Object` | none | the stored N5 object (`attributes.json` or a chunk) |

- **One endpoint per format** (EX-1, decided 2026-12-09 against the first proposal of a single `oneOf` endpoint).
  X1 is twelve operations, one per `ExportFormat` constant. Their request bodies fall into **five families**
  (decided 2026-12-09, §10 EX-1): each family's request carries only what its exporter reads, and nothing from the
  RPC `ExportSpecs` that no exporter reads (dropped fields below).

  | Path (`POST /api/v2/data/exports/…`) | operationId | Request body (family) | Exporter, and the `FormatSpecificSpecs` the server builds | What the request carries beyond the shared fields |
  |---|---|---|---|---|
  | `csv` | `createCsvExport` | `TableExportRequest` (tables) | `ASCIIExporter`, `ASCIISpecs` | `simulations` (each with its job indexes and header text), data type, geometry `selections` \| `slice` \| `full`, switch rows/columns, **layout**, context name |
  | `hdf5` | `createHdf5Export` | `TableExportRequest` (tables) | `ASCIIExporter`, `ASCIISpecs` with `isHDF5` | as `csv`, without layout (always `var-time-val`) |
  | `gif` | `createGifExport` | `ImageExportRequest` (images) | `IMGExporter`, `ImageSpecs` | one job, geometry `slice` \| `full`, rendering (displays, mirroring, scales, outline, mesh mode, overlay, particle mode) |
  | `jpeg` | `createJpegExport` | `ImageExportRequest` (images) | `IMGExporter`, `ImageSpecs` | as `gif`, plus **quality** |
  | `animated-gif` | `createAnimatedGifExport` | `AnimationExportRequest` (animations) | `IMGExporter`, `ImageSpecs` | as `gif`, plus duration and **looping** |
  | `quicktime` | `createQuicktimeExport` | `AnimationExportRequest` (animations) | `IMGExporter`, `MovieSpecs` | as `gif`, plus duration, **quality** and **QTVR** |
  | `nrrd` | `createNrrdExport` | `VolumeExportRequest` (volumes and meshes) | `RasterExporter.makeRasterData`, `RasterSpecs` | one job, **geometry** `slice` \| `full`, **layout**, **separate header** |
  | `ucd` | `createUcdExport` | `VolumeExportRequest` (volumes and meshes) | `RasterExporter.makeUCDData`, none | one job; nothing else |
  | `vtk-image` | `createVtkImageExport` | `VolumeExportRequest` (volumes and meshes) | `RasterExporter.makeVTKImageData`, none | one job; nothing else |
  | `vtk-unstructured` | `createVtkUnstructuredExport` | `VolumeExportRequest` (volumes and meshes) | `RasterExporter.makeVTKUnstructuredData`, none | one job; nothing else |
  | `ply` | `createPlyExport` | `VolumeExportRequest` (volumes and meshes) | `RasterExporter.makePLYWithTexData`, `PLYSpecs` | one job, **displays** |
  | `n5` | `createN5Export` | `N5ExportRequest` (N5) | `N5Exporter`, `N5Specs` | one job, compression, dataset name, sub-volume map; no geometry |

  **Shared fields** (every family): the variables, the time-index range into `info.times`, the user's functions, and
  optional labels. A field in **bold** belongs to that format alone within its family: it is required or allowed
  only on that path and refused on the family's other paths (`400 invalid-options`, §4.8).

  The path names the format, so no body carries a format discriminator. All twelve share the response
  (`ExportJob`), the job lifecycle, X2 and X3. The literal format segments and `GET …/exports/{exportJobId}` do not
  collide: they differ in method, and an id is a decimal string. A new format is a new endpoint, in a family or a new
  one.
- **Thin v2 still**: the export pod maps each family request back to the same `ExportSpecs` the RPC path builds and
  runs `ExportServiceImpl` unchanged (§4.3). A dropped field is set by the mapper to a fixed value no exporter reads.
- **X3 ends in the file name**, which must equal the job's (`404` otherwise): the desktop's type detection reads the
  URL suffix (§2.3) and is kept unchanged; browsers save under the right name.
- **No list** of a user's exports (`GET /api/v2/data/exports`) in this thin port: the desktop needs only X2 by id.
  A list is additive later (pyvcell's history, webapp).
- `listMyEvents` keeps delivering `export-job` events; X2 is the read that closes the gap (§2.4).

### 4.2 DTOs

```java
// org.vcell.api.dto.exports
// EX-1: one endpoint per format; request bodies in five families (§4.1). The path names the format.
// Every family repeats the shared fields: variables, beginTimeIndex/endTimeIndex (indices into
// info.times), functions (the OutputContext, as #8, FM-10) and labels (optional, display only).

// 1. Tables: csv, hdf5 -> ASCIISpecs (ASCIIExporter)
record TableExportRequest(
        List<TableSimulation> simulations,      // replaces the RPC's simulation + ASCIISpecs.simNameSimDataIDs;
                                                // the first entry's first job is the export's own run
        List<String> variables, int beginTimeIndex, int endTimeIndex,
        List<FunctionDefinition> functions,
        TableDataType dataType,                 // variables | particles
        ExportGeometry geometry,                // selections | slice | full; variables only, absent for particles
        boolean switchRowsColumns,
        CsvLayout layout,                       // csv only: var-time-val | time-sim-var
        String contextName,                     // optional header text ("Model: '…'")
        ExportLabels labels)
record TableSimulation(String simulationId, List<Integer> jobIndexes,
        String name,                            // optional header text
        List<String> scanConstantNames,         // optional header text: the scan constants and,
        List<List<String>> scanConstantValues)  //   per jobIndexes entry, their values

// 2. Images: gif, jpeg -> ImageSpecs (IMGExporter)
record ImageExportRequest(String simulationId, int jobIndex,
        List<String> variables, int beginTimeIndex, int endTimeIndex,
        List<FunctionDefinition> functions,
        ExportGeometry geometry,                // slice | full
        ExportRendering rendering,
        Float quality,                          // jpeg only, 0-1
        ExportLabels labels)

// 3. Animations: animated-gif -> ImageSpecs, quicktime -> MovieSpecs (IMGExporter)
record AnimationExportRequest(String simulationId, int jobIndex,
        List<String> variables, int beginTimeIndex, int endTimeIndex,
        List<FunctionDefinition> functions,
        ExportGeometry geometry,                // slice | full
        ExportRendering rendering,
        double durationMillis,                  // the whole animation, spread over the times
        Integer looping,                        // animated-gif only: GIF iteration count, 0 = forever
        Float quality, Boolean qtvr,            // quicktime only
        ExportLabels labels)
record ExportRendering(List<ExportDisplay> displays,       // one per variable
        ExportMirroring mirroring, int outlineThickness, int imageScale, int membraneScale,
        ExportMeshMode meshMode, boolean overlay, ExportParticleMode particleMode)   // the fields ImageSpecs
                                                // and MovieSpecs share, read for every image and animation

// 4. Volumes and meshes: nrrd -> RasterSpecs, ply -> PLYSpecs, ucd and vtk-* -> none (RasterExporter)
record VolumeExportRequest(String simulationId, int jobIndex,
        List<String> variables, int beginTimeIndex, int endTimeIndex,
        List<FunctionDefinition> functions,
        ExportGeometry geometry,                // nrrd only: slice | full
        NrrdLayout layout, Boolean separateHeader,   // nrrd only: single | by-time | by-variable
        List<ExportDisplay> displays,           // ply only, one per variable
        ExportLabels labels)

// 5. N5 -> N5Specs (N5Exporter)
record N5ExportRequest(String simulationId, int jobIndex,
        List<String> variables, int beginTimeIndex, int endTimeIndex,
        List<FunctionDefinition> functions,
        N5Compression compression, String datasetName,
        Map<Integer, String> subVolumes,        // sub-volume handle -> name, written into the N5 metadata
        ExportLabels labels)

sealed interface ExportGeometry permits ExportSelections, ExportSlice, ExportFull   // discriminator "kind"
record ExportSelections(List<ExportSelection> selections)
record ExportSlice(int axis, int sliceIndex)
record ExportFull(Integer axis)                 // tables, images, animations: the axis the volume is sliced
                                                // along (required); nrrd: absent (it writes the whole volume)
sealed interface ExportSelection permits VolumePointSelection, VolumeCurveSelection,
        MembranePointSelection, MembraneCurveSelection             // discriminator "kind"
record ExportDisplay(String colorMode, Double scaleMin, Double scaleMax, List<Integer> specialColors,
        boolean auto, boolean allTimes)         // no domain mask: the export pod computes it (§4.2)
record ExportLabels(String bioModelName, String applicationName, String simulationName, String applicationType,
        List<String> scanParameterValues, boolean nonSpatial)     // HumanReadableExportData, display only

record ExportJob(String exportJobId, String simulationId, int jobIndex, String dataId, String format,
        ExportJobState state, Double progress, String problem,          // problem: the failure text, else null
        OffsetDateTime createdAt, OffsetDateTime updatedAt, OffsetDateTime expiresAt,
        ExportFile file,                                                 // completed, non-N5
        ExportN5Location n5,                                             // completed N5
        ExportLabels labels)
record ExportFile(String fileName, long bytes, String mediaType, String location)   // location: X3's URL
record ExportN5Location(String containerUrl, String datasetName)
```

- `ExportJobState` is the event's enum (`started`, `assembling`, `progress`, `completed`, `failed`, `unknown`). A job
  is `assembling` from its creation until the export pod starts it, as v1 does today (SEEC
  `addServerExportListener`), so no constant is added.
- **Every enum gets `UNKNOWN`** (style §2.2), kebab-case on the wire.
- **Selections.** `SpatialSelection` travels as Java serialization today, inside a JSON-free `byte[][]`. Its DTO
  names only what the exporters read: a volume point (mesh index), a volume curve (the sampled curve's control
  points in microns), a membrane point (membrane index), a membrane curve (membrane indices and the sampled curve).
  The mapper rebuilds `SpatialSelection{Volume,Membrane}` against the dataset's mesh on the server. Contour
  selections are refused (`400 unsupported-selection`; no live solver writes contours, FM §3). Step 1 checks which
  curve classes the desktop sends.
- **Tables' simulations.** `simulations` replaces the request's own simulation and `ASCIISpecs.simNameSimDataIDs`.
  The mapper rebuilds them: the first entry's first job becomes the `ExportSpecs` identifier (the exporter reads it
  for the mesh, the times and the event's `dataId`); each entry becomes a `SimNameSimDataID` whose
  `ExportParamScanInfo` (null for a simulation with one job) lists every job of the simulation, with the
  client's scan values in the rows of the listed jobs; `exportMultipleParamScans` is the shared job list of a scan,
  null otherwise. `ASCIIExporter` applies one job list to every simulation (:655-680), so with more than one
  simulation every entry must list the same jobs (`400 invalid-options` otherwise). Data type `particles` reads only
  the first simulation's first job (`ASCIIExporter.java:280-300`), so it takes exactly one simulation and one job.
  The RPC's third data type, `ODE_VARIABLE_DATA`, is not offered: its exporter path is deprecated and the desktop
  never sends it (only `PDEExportDataPanel` builds table exports, always with a PDE type).
- **Header text is not a label.** A table's `contextName`, and each simulation's `name` and scan constants, are
  printed into the CSV or HDF5 header (`ASCIIExporter.java:691`). They are optional text, never interpreted; when
  absent the header prints an empty string.
- **Display masks: computed by the server** (lead architect, 2026-12-09). RPC's `DisplayPreferences.domainValid` is
  built by the desktop, and the image renderer reads it for the not-in-domain colour and the automatic scale range
  (`PDEOffscreenRenderer.java:66-111`, :285-305). A v2 request carries no mask: the export pod computes one per
  variable while it maps the request to `ExportSpecs` (it already reads the mesh there, §4.3) and puts it in that
  variable's `DisplayPreferences`, so `IMGExporter` runs unchanged.
  - **The desktop today.** `PDEExportDataPanel.startExport` (:1985-2028), for images, animations and PLY: for each
    variable it takes the `DataIdentifier` of that name from the viewer's `PDEDataContext` (:1992-1997; the stored
    variables and the user's functions, as the server lists them with the `OutputContext`), sizes the mask
    `mesh.getDataLength(type)` (:2006-2008), and sets bit `j` where `DataInfoProvider.isDefined(identifier, j)`
    (:2010-2014; `vcell-core/…/simdata/DataInfoProvider.java:31-57`) holds:
    1. no domain, or type `POSTPROCESSING`: set (:34-36);
    2. a Chombo mesh: set where the viewer's current values are not NaN (:38-41), see the Chombo bullet below;
    3. `VOLUME`, `VOLUME_REGION`: set where the geometry sub-volume of element `j`'s handle
       (`mesh.getSubVolumeFromVolumeIndex(j)`, named by `SimulationWorkspaceModelInfo.getVolumeNameGeometry`,
       `vcell-client/…/client/data/SimulationWorkspaceModelInfo.java:194-209`, from the open document's geometry)
       has no name or the domain's name (:42-46);
    4. `MEMBRANE`, `MEMBRANE_REGION`: set where `mesh.getMembraneSubdomainNamefromMemIndex(j)` is the domain's name
       (:47-51);
    5. a lookup that throws: clear (:53-56, logged).

    Apart from rule 2, nothing the user chose in the viewer enters: not the ROI, the slice, the scale, the colour
    mode or the other display choices. Without a `DataInfoProvider` (no model info) the mask is null.
  - **The server's rule**, per variable, from the dataset's mesh and the variable's `DataIdentifier` as the dataset
    lists it with the request's functions (`DataServerImpl.getDataIdentifiers(outputContext, …)`, :90, the list the
    desktop's own comes from over RPC; a dataset function's domain from its `.functions` entry, a request function's
    from `FunctionDefinition.domain`, as the desktop's `AnnotatedFunction` carries it): the mask has
    `mesh.getDataLength(type)` bits; all set for no domain or `POSTPROCESSING`; otherwise bit `j` is set unless
    **`FieldValuesMapper.outsideDomain(mesh, kind, domain)`** sets it (`vcell-api-mapping`, FM-5: what v2 field
    values already mask by, `FieldReader.java:491`). That reads the compartment name of each region from the results'
    `.subdomains`, where the desktop reads the document geometry's sub-volume name by handle; math generation names
    each compartment after its sub-volume (`DiffEquMathMapping.java:2247`), so the two agree for the simulation's own
    geometry. The membrane rule is the desktop's (the same `.subdomains` names). Region types never reach the mask's
    reader: the renderer draws only `VOLUME`, `POSTPROCESSING` and `MEMBRANE` (`PDEOffscreenRenderer.java:157-217`
    throws for the rest). A PLY display gets none: its exporter does not read it (`RasterExporter.java:547` is
    commented out).
  - **Where `outsideDomain` cannot tell**, it reports nothing outside, which is not always the desktop's answer:
    - finite volume results without a `.subdomains` file (older runs; FM §2.2: their subdomain names are null): the
      desktop still names volume elements from the document's geometry, so the server takes the same handle →
      sub-volume name map from the
      simulation's stored geometry, read by rest-data (which holds the database) and carried in the queued message,
      for such results only. A membrane variable with a domain makes the desktop's lookup throw on every element, so
      its mask is empty; the renderer reads an empty mask as "everywhere" for a volume (`isEmpty()`, :111) but as
      "nowhere" for membrane segments (:71, all drawn in the not-in-domain colour). The server reproduces the empty
      mask.
    - moving boundary: the same lookups; whether the desktop's viewer offers image exports of moving boundary results
      is checked in step 1, and the rule settled with the lead architect if it does.
    - Chombo: its own rule (next bullet).
  - **Chombo: each variable masked by its own undefined values, at each exported time** (lead architect,
    2026-12-09). On a Chombo mesh the desktop's `isDefined` sets bit `j` where `pdeDataContext.getDataValues()[j]`
    is not NaN (`DataInfoProvider.java:38`). Those are the values of the variable **displayed in the viewer, at the
    time displayed** (`PDEDataContext.java:136`, set at :379), not of the variable being exported, so RPC's mask
    depends on what was on screen when the user pressed Export. The panel offers the image formats for every solver
    (`PDEExportDataPanel.java:1692-1715`). That dependence is an RPC defect, and v2 does not reproduce it. On a
    Chombo mesh the server's mask for each exported variable, at each exported time, has bit `j` set unless that
    variable's own value at `j` at that time is undefined: NaN, or FM-8's sentinel (`FieldValuesMapper.chomboSentinel`;
    RPC's data read has already turned the sentinel into NaN by the time the renderer sees it). The domain rules above
    do not apply (`outsideDomain` cannot tell on Chombo). A mask per time is not something `DisplayPreferences` can
    carry (one per variable), so the renderer builds it: `PDEOffscreenRenderer.setVarAndTimeAndDisplay` (:282-288)
    already reads the variable's values at the frame's time, and on the v2 path, for a Chombo dataset, it computes the
    mask from them before the scale range and the image. The switch is set only by the v2 mapper (a flag beside the
    display preferences), so the RPC path's output is unchanged.
  - **Known, accepted deviation from RPC.** A v2 Chombo image or animation differs from RPC's only when the variable
    or the time on screen at Export was not the one exported (with them equal, both masks are the variable's own NaN
    set; for an animation, RPC's mask is the on-screen time's for every frame, v2's is each frame's own). The
    difference goes into the release notes when the exports desktop switch (step 11) ships. _Decided 2026-12-18 (lead
    architect): keep v2's behaviour; release notes 8.3, "A change in results"._ §7.2 compares v2 with RPC
    for Chombo only with the exported variable and time on screen.
  - _As built (2026-12-16, PR #2612):_ `ExportDisplayMasks` (vcell-api-mapping), called by `ExportV2Runner.prepare`
    for the images and animations families, after the request is mapped; `IMGExporter` unchanged. Where the build
    differs from the text above, or the text turned out not to hold:
    - **The stored geometry is read by the export pod**, not by rest-data and carried in the queued message: since
      step 5 the message carries only the job's id, site and format, and the export pod already reads the database
      (the row, the owner, the access re-check). It reads the sub-volume names by handle of the named simulation's
      math description's geometry (`vc_simulation` → `vc_math` → `vc_subvolume`), and only when the mesh cannot name
      the elements' compartments itself (no `.subdomains`, or a mesh other than a representable finite volume one).
      A failed read fails the export ("The geometry's sub-volume names could not be read"); it never exports without
      the mask.
    - **Moving boundary** takes the same element-by-element rule as results without `.subdomains`, which is the
      desktop's rule applied to the same mesh. Whether the desktop offers image exports of moving boundary results
      was not checked; the lead architect may rule otherwise.
    - **A domain the mesh does not name** (only possible without the request validation's check, which applies with
      `.subdomains`): `outsideDomain` throws; the server gives the desktop's answer, an empty mask (no name matches).
    - **Region kinds** (volume region, membrane region) follow `outsideDomain` with `.subdomains`, and the desktop's
      literal rule without (which reads a region index as a volume index); the renderer draws neither, so no image
      depends on them.
    - **The Chombo flag** is a transient field of `DisplayPreferences` (`maskEachFrameByOwnValues`), set only by the
      mapper: not serialized, so the RPC wire is unchanged (`RpcWireCompatibilityTest` passes) and an RPC export never
      has it. `PDEOffscreenRenderer.setVarAndTimeAndDisplay` builds the frame's mask from the values it has just read
      (neither NaN nor `BASEFAB_REAL_SETVAL`, which is `chomboSentinel`'s value).
    - **"With them equal, both masks are the variable's own NaN set" does not hold in general** (found in review,
      2026-12-16). The panel calls the two-argument `isDefined(identifier, j)`, not the one-argument Chombo rule:
      (i) a variable without a domain (or post-processing) is set everywhere before the Chombo check (rule 1 comes
      before rule 2); (ii) an element whose on-screen value is NaN falls through to rule 3, and
      `CartesianMeshChombo.getSubVolumeFromVolumeIndex` always answers 0, so where the geometry's handle 0 has no name
      or is the variable's domain, **every** element is set, NaN ones included; (iii) the sentinel is never checked
      there. In those cases RPC draws NaN elements in the NaN colour and v2 in the not-in-domain colour, even with the
      same variable and time on screen. v2 keeps the decided rule (each variable's own undefined values); the
      difference belongs in the release note with the accepted deviation above, or the lead architect rules
      otherwise. `ExportChomboMaskTest` compares the per-frame mask with a fixed mask of the variable's own defined
      set, not with a mask built through `DataInfoProvider`.
    - **No fixture has the undefined elements §7.2 asks for.** The Chombo fixture (`104116603`) has NaN only outside
      each variable's compartment: the same set for every variable of a compartment, at every time. The renderer test
      punches further NaNs into the values it reads, different per variable and per time, to tell a per-frame mask
      from a fixed one.
- **Dropped: set by the desktop, read by no exporter of the formats named.** None is on the wire; the mapper
  fills each with the value shown:

  | RPC field | Set by | Read by | Mapper value |
  |---|---|---|---|
  | `TimeSpecs.modeID` | panel, always `TIME_RANGE` | none | `TIME_RANGE` |
  | `VariableSpecs.modeID` | panel, always `VARIABLE_MULTI` | only `ASCIIExporter.exportODEData` (:250), after its output is built, so without effect | `VARIABLE_MULTI` |
  | `ExportSpecs.simulationName` | panel | none (`getSimulationName()` has no caller) | `labels.simulationName`, or `""` |
  | `ExportSpecs.contextName` | panel | CSV and HDF5 only (§2.2) | the tables' `contextName`; `""` for the other families |
  | `GeometrySpecs` for UCD, VTK, PLY, N5 | panel (`full`) | none of those exporters | `full`, axis z, slice 0 |
  | `GeometrySpecs.axis` for NRRD `full` | panel | none (`createSingleFullNrrdInfo` uses the whole mesh) | z |
  | `ImageSpecs.format` (media type) | `MediaSettingsPanel:784` | none (the exporter reads `ExportSpecs.format`) | the path's format |
  | `ImageSpecs.compression` | `MediaSettingsPanel` | none | GIF: `COMPRESSED_GIF_DEFAULT`; JPEG: `COMPRESSED_JPEG_DEFAULT` |
  | `ImageSpecs.duration`, `loopingMode` for `gif` and `jpeg` | `MediaSettingsPanel` | animated GIF and QuickTime only | 0, 0 |
  | `ImageSpecs.compressionQuality` for `gif`, `animated-gif` | `MediaSettingsPanel` | JPEG and QuickTime only | 1.0 |
  | `MovieSpecs.encodingFormat` | `MediaSettingsPanel:768` (GIF or JPEG choice) | none: QuickTime frames are always JPEG (`IMGExporter.java:721`) | `FORMAT_JPEG` |
  | `MovieSpecs.compressionType` | `MediaSettingsPanel`, always `CODEC_JPEG` | none | `CODEC_JPEG` |
  | `PLYSpecs.bIncludeTextures` | panel, always `true` | none (only `equals`/`toString`) | `true` |
  | `DisplayPreferences.domainValid` for PLY | panel | none (commented out) | null (images and animations: the server's mask, above) |
  | `RasterSpecs` for UCD and VTK | none (whatever the last dialog left; null on a first export) | none | null |
  | `N5Specs.dataType` | `N5SettingsPanel:269`, always `PDE_VARIABLE_DATA` | none | `PDE_VARIABLE_DATA` |
  | `N5Specs.subVolumeMapping` | panel | never `N5Exporter`; v1's listener copies it into the labels' map, which the exporter reads (`ExportRequestListenerMQ.java:145-148`) | `subVolumes` (both maps) |
  | `HumanReadableExportData.serverSavedFileName` | panel (N5 dataset name, else `""`) | none on the server (copied into the event) | `datasetName` for N5, else `""` |
  | `ASCIISpecs.format` | `ASCIISettingsPanel:249`, always `CSV` | none (the exporter reads `isHDF5`) | `CSV` |

  Two that look droppable are not. The client's time array (`TimeSpecs.allTimes`) is not on the wire, but it is
  read (§2.2), so the mapper fills it from the server's `info.times`, which the desktop's copy came from.
  `looping` for animated GIF is always 0 from the panel, but the exporter writes it as the GIF iteration count
  (`IMGExporter.java:703`), so it stays.
- **Mapper equality** is tested on the six rpc-wire `ExportSpecs` samples: `ExportSpecs` → the family request →
  `ExportSpecs` reads the same through `RpcWireDescriber`, after the sample's dropped fields are set to the mapper
  values above and its time array to the fixture's `info.times`. How each sample maps:

  | Sample | Path | Family request |
  |---|---|---|
  | `ExportSpecs-ascii` (CSV, two volume selections, a scan simulation, jobs 0 and 1) | `csv` | `TableExportRequest`: one `simulations` entry with `jobIndexes` [0, 1], name and the `k1` scan values; `selections` geometry; `var-time-val`; data type `variables`; context name |
  | `ExportSpecs-image` (GIF, slice) | `gif` | `ImageExportRequest`: `slice` (z, 0), rendering; its duration, looping, quality and compression are dropped |
  | `ExportSpecs-movie` (QuickTime, slice, overlay, mirrored) | `quicktime` | `AnimationExportRequest`: `slice`, rendering, `durationMillis` 10, `quality` 0.8, `qtvr` false; its encoding format and compression type are dropped |
  | `ExportSpecs-raster` (NRRD by variable, full) | `nrrd` | `VolumeExportRequest`: `full` without axis, `layout` `by-variable`, `separateHeader` true |
  | `ExportSpecs-ply` | `ply` | `VolumeExportRequest`: `displays`; its geometry and texture flag are dropped |
  | `ExportSpecs-n5` | `n5` | `N5ExportRequest`: compression, dataset name, `subVolumes` (from the sample's labels), labels; its geometry and data type are dropped |

  HDF5, JPEG, animated GIF, UCD and the two VTK formats have no rpc-wire sample; step 3 round-trips an
  `ExportSpecs` built for each of them in the same way.

### 4.3 How a request reaches the export service, and how completion reaches the desktop (EX-2)

```
desktop ──POST X1──▶ rest-data: validate, AccessPolicy (§4.6), insert vc_exportjob row (state assembling)
                       │ publish {exportJobId, owner, data simulation, format, request} to AMQP export-request (Artemis)
                       ▼
                     export pod: consume → register the job's owner with SEEC → map to ExportSpecs (with the mesh)
                       → ExportServiceImpl.makeRemoteFile(…, exportJobId) → output in the v2 export directory
                       → SEEC.fireExportEvent: AMQP client-status (v1) + ExportEventLogWriter (v2 event log)
                       → vc_exportjob row updated (state, progress, file, problem)
desktop ◀─listMyEvents── export-job events      desktop ◀─GET X2── row      desktop ◀─GET X3── file (rest-data)
```

- **Decided 2026-12-09 (EX-2):** rest-data validates the request and checks read access on **every** simulation and
  job it names (§4.6), records the job, then publishes to Artemis `export-request`; the export pod runs **all**
  formats.
- **rest-data accepts; the export pod executes.** rest-data has the database, `AccessPolicy` and the dataset
  resolution already (DM §3), and its storage is read-only (DM-18), so it does not write exports. The export pod
  keeps running ESI, with the storage it already mounts, and stays the only writer of export events.
- **The queue is today's**: Artemis `export-request` over AMQP, which the v1 N5 path already uses. rest-data gets a
  publisher for it (a runtime-enabled channel, as `rest` has for optimization); the export pod's consumer handles both
  v1 messages and v2 messages (a `version` field on the message). The JMS/ActiveMQ Classic path in the data pod gets
  no v2 traffic (MESSAGING.md: no investment in Classic).
  _Changed 2026-12-11:_ v2 requests travel on an Artemis address of their own, `export.request.v2` (anycast, broker
  defaults), consumed by the export pod's `subscriber-export-request-v2`. Measured: the v1 address's settings in
  vcell-fluxcd's broker.xml drop any request no consumer takes within 100 ms, and share out the requests sent while
  the export pod is down among two queues nobody reads (MESSAGING.md §5). The v1 consumer still runs a v2 message.
- **The consumer registers the job's owner** with SEEC (today only the producer does, `addExportJobToQueue`, in the
  same pod). Without it `fireExportEvent` throws "Did not find entry", so this is a required change, tested.
- **Row updates** go with the event writer: the same hand-off thread that writes `vc_eventlog` also updates the job
  row, so the export never blocks on the database (run-control §3.8's rule).
- **Timeout**: ERL's fixed 15 minutes (:124) becomes a setting, `vcell.export.timeout` (default 4 h): today's RPC
  path has none, and the measured HDF5 sizes (§2.5) take longer than 15 minutes to write. A job that times out is
  `failed` with a problem text.
- **Completion on the desktop**: `listMyEvents` (already wired, `V2EventSession`) → `AsynchMessageManager` →
  `CRM.exportMessage` → download through X3 (§6). For the known gap, the facade reads X2 for each export it started
  that has had no event for 30 s, and for all of them after a `410` resync (§6). _2026-12-18 (§7.4, "Where the v2
  time goes"):_ the facade reads X2 for each export it started as it runs, on the event poll's tick (every tick while it is
  young; then a tenth of its age apart, at least every 30 s; never between ticks), because the feed holds every event back by its 5 s
  settle window and X2's row does not; the feed still delivers, and the first final state of either is delivered.

### 4.4 Job record, ids, idempotency (EX-3, EX-4, EX-5)

- **`vc_exportjob`** (new table, EX-3 decided 2026-12-09; additive DDL under the shared-schema rule, **approved** by
  the lead architect 2026-12-09, rehearsed on dev before prod, `database-design-patterns.md` updated in the same
  change): `id` (number(19), PK), `site`, `owner_ref`,
  `simulation_ref` (as named), `data_simulation_ref`, `job_index`, `format`, `state`, `progress`, `file_name`,
  `file_bytes`, `problem`, `request` (CLOB, the request body's JSON), `request_hash`, `idempotency_key`,
  `created_at`, `updated_at`, `expires_at`; unique (`owner_ref`, `idempotency_key`). `site` keeps dev's rows out of
  prod's reads, as `vc_eventlog` does.
- **Ids** (EX-4, decided 2026-12-09): 63-bit positive values from `SecureRandom`, retried on a key collision, sent as decimal strings
  (style §2.1). They stay numeric, so `ExportEvent.jobID`, the desktop's mapper and its de-duplication are unchanged,
  and the file names in the v2 directory never collide. Clients treat them as opaque.
- **Idempotency** (EX-5, decided 2026-12-09: now, 24 h; style §8.4, the store P5-8 waited for): a `POST` with an `Idempotency-Key` that the same
  caller used in the last 24 h answers the **same job** (`200`, not a second `202`) when the body hashes the same,
  and `422 idempotency-key-reused` when it does not. The facade sends one key per user action and reuses it on its
  one retry after a transport failure. Today's RPC call is fire-and-forget and never retried, so this adds no
  behaviour the user sees.
- **Status read** (X2): the row, mapped. `ETag` from (`id`, `updated_at`, `state`); `Cache-Control: private,
  no-cache` (DM-13), so each revalidation re-checks access.

### 4.5 Download and storage (EX-6, EX-9)

- **Decided 2026-12-09 (EX-6):** downloads only through the API (X3), from the v2 directory, creator only, with
  `Range`.
- **v2 outputs go to their own directory**, `vcell.export.v2-dir` (`export-v2`, a sibling of `export` on the primary volume
  (vcell-fluxcd #87), mounted at `/exportdir-v2`, read-write on the export pod and **read-only** on `rest-data`), laid out `<exportJobId>/<fileName>`, and are
  **served only through the API** (X3). The legacy export directory and its web-server URL are untouched; the RPC
  path keeps writing there for baseline desktops.
- **X3** streams the file from disk on a storage worker (DM-9) with `Content-Length`, a single `Range`, `ETag`
  (id, size, mtime) and `Cache-Control: private, no-cache`. No gzip: zip, HDF5, GIF, JPEG and QuickTime are already
  compressed. Media types: `application/zip`, `application/x-hdf5`, `video/quicktime`, `image/gif`, `image/jpeg`.
  A file over the D-20 share is not a problem: X3 is signed-in only and streams without holding the file.
- **Retention** (EX-9, decided 2026-12-09): v2 files are removed `vcell.export.retention` (default 30 days) after completion by a sweeper
  in the export pod (the directory's only writer); the row keeps `expires_at` for 90 days. After removal X3 answers
  `410 export-expired`.
  _As built (`ExportV2RetentionSweeper`, 2026-12-17):_ the v2 directory is one volume shared by every site, so the
  sweep is driven by **this site's rows only**, never by the directory. Every `vcell.export.retention-sweep-every` (6 h;
  `off` disables it), one run at a time, it reads this site's (`vcell.server.id`) `completed` rows whose `expireDate`
  has passed and whose `fileName` is still set (`ExportJobDbDriver.getExpired`), at most
  `vcell.export.retention-sweep.max-removals` (500) a run, oldest expiry first. N5 rows are not read: their container
  is not in this directory, and §4.7 gives them no retention. For each row it removes exactly `<v2-dir>/<id>/` and what
  is in it (links removed as links, never followed), then clears the row's `fileName` and keeps `expireDate`
  (`markFileRemoved`, guarded on the state and the name), which is the state X3 answers `410` for; a directory already
  gone is recorded the same way. Guards: the path must be a direct child of the v2 directory named by the row's
  positive id, a directory and not a link, with the v2 directory as its resolved parent; the sweep does not run when
  the v2 directory is unset or missing, or overlaps the legacy export directory or the N5 directory. It never lists the
  directory, never judges by file date, and never touches a directory without such a row (another site's, or one
  whose row was deleted: those stay, an operations matter). A removal that fails, or a directory whose presence storage cannot report (an NFS error; only
  `NoSuchFileException` counts as gone), leaves the row, so the next run tries again; an empty v2 directory (most
  likely an unmounted volume) stops the run. Known limits (review, 2026-12-17): a row refused on every run (a link, a
  delete that keeps failing) stays at the head of the queue and takes a slot of every run's cap; and while a site stays
  report-only, a row deleted before the sweep removes its directory (a cascade, or the 90-day row cleanup once it is
  scheduled) leaves that directory on the volume for good, so turn the sweep on before the row cleanup. **Off by default** (`vcell.export.retention-sweep.enabled=false`): it then only reports, logging at INFO the
  count, ids and bytes it would remove, and changes nothing; the lead architect turns it on per site (EX-9's 2026-12-11
  ruling). `ExportV2RunnerTest` (`theRetentionSweep*`): on, off, the cap, links, overlaps and N5; negative controls in
  the PR.

### 4.6 Access (EX-7)

- **Create** (X1): signed in only, `401` otherwise (8.1 guests could not export either: `makeRemoteFile` is not on
  the guest allowlist, `RpcGuestAllowlistTest.java:45`). The server checks `AccessPolicy.canReadResults` on the
  named simulation, or **on every simulation in `simulations`** of a CSV or HDF5 export, resolves each to its data
  simulation (run-control §2.9), and checks every job index (`jobIndex`, or each entry's `jobIndexes`) against the
  job count. Any failure answers `404 not-found` naming the field, before anything is queued (an unreadable
  simulation is indistinguishable from a missing one, DM §2.5). This is the access lock-down the lead architect asked
  for: the v2 export reads only what the caller may read.
- **Status and download** (X2, X3; EX-7 decided 2026-12-09): the creator only (style §10.3, "Exports, jobs: their creator"); anyone else,
  admin included, gets `404`. Download also re-checks `canReadResults` on the job's simulations (EX-7), so results
  that stop being readable (unshared, made private) stop being downloadable.
- The legacy RPC path and v1 `POST /export/N5` keep their behaviour until they retire (EX-10, decided 2026-12-09: live and in the wire gate until
  `VCELL_CLIENT_MINIMUM_VERSION` passes the baseline; step 12).
  _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has
  no switch; v2 on every site._ The legacy RPC path is gone; v1 `POST /export/N5` is unchanged.

### 4.7 N5 (EX-8)

N5 differs from every other format in output; its request is its own family (§4.2), with no geometry:

- the output is a **dataset** (`<exportJobId>`) inside a per-user, per-simulation **container**
  (`n5Data/<user>/<hash>.n5`, `N5Exporter.java:222-228`), not a file; several exports of a simulation share the
  container;
- it is read **in place** by S3 clients (pyvcell's TensorStore, vcell-fiji's `n5-aws-s3` reader, §2.6) through
  `/n5Data`, never downloaded by the desktop (`CRM.java:2497-2499`);
- v1 creates it at `POST /api/v1/export/N5` and pyvcell polls v1 `/export/status`.

So N5 is X1's `n5` endpoint, its job reports `n5` instead of `file`, and X3 answers `404` for it.

**Direction (EX-8, decided 2026-12-09).**

- pyvcell's N5 round trip (export, poll, then read the container) was a workaround: pyvcell could never call the v0
  RPC data methods. pyvcell will read remote spatial results **directly from the v2 data endpoints** (dataset info,
  mesh, field values, time series), and its `export_n5` stays only as an explicit export (build step 13).
- N5 remains for vcell-fiji and for deliberate exports. vcell-fiji is a client to keep compatible.

**How N5 is read (EX-8, decided 2026-12-09): option (c).**

- New N5 exports (X1's `n5` endpoint) are written into a container under a **128-bit random key**, one container
  per export job, and are served by s3proxy at `/n5Data/<random>.n5?dataSetName=<exportJobId>`. That is the form the
  released vcell-fiji opens (§2.6), so it keeps working without a release. The job's `ExportN5Location` carries the
  URL. The key comes from `SecureRandom`, hex-encoded.
- **Later option, not built:** N5 reads through the API with a token (X4), paired with a vcell-fiji release that adds
  a reader with a token and a sign-in (its build needs repair first, step 15).
- **The old per-user container paths close** on a date **to be set when the new N5 ships**: after the new N5 has
  landed and the `n5examples.json` examples are re-exported in the new form (step 14), with about a one-month window.
  After that the ingress admits only the new form under `/n5Data`.

The options weighed: (a) the `/n5Data` S3-compatible endpoint, as today; (b) X4, through the API, under the same
access rule as every other export output; (c) an unguessable URL per container, no token. Input from the vcell-fiji
audit (§2.6):

| | vcell-fiji 2.0.1 as released |
|---|---|
| Jan 5, 2027 release (prod 8.1 → 8.3) | unchanged: the prod `/n5Data` route to s3proxy is the same in the prod configuration draft, and 8.3 desktops still create N5 through v1 with the same `location` form, which they record in the history file the plugin reads |
| (b) reads through X4 with a token | the released plugin cannot read them: it sends no `Authorization` header, and it takes only the scheme and host from a URL and the first path segment as the S3 bucket, so `/api/v2/data/exports/…` is not an address it can use. It needs a plugin release: an HTTP or custom key-value reader, a token, a sign-in in Fiji |
| (c) unguessable URLs | the released plugin reads them **unchanged** if they keep its form, `https://<host>/<bucket>/<key>.n5?dataSetName=<id>` on an S3-compatible server at the host root (for example under the existing `/n5Data` route). An unguessable path under `/api/v2/…` would not work without a release |
| the old `/n5Data` path closes | every entry the plugin can open today (the desktop's history file and the example list) is an `/n5Data` URL; those stop opening, unless the replacement keeps their form or the plugin is released |

### 4.8 Limits, D-20, errors, caching

| Setting | Default | Effect |
|---|---|---|
| `vcell.api.data.export-body-max-bytes` (new) | 256 KB | X1 bodies over it: `413` before the body is read (the `FieldValuesQueryBodyLimit` pattern, #8). No body carries a mesh-sized array (the server computes the display masks, §4.2): the largest measured request is 6.6 KB (§2.5), and #8 caps a whole query body, functions included, at 64 KB (`ClientFunctions.MAX_BODY_BYTES`); step 1 checks the longest drawn curves against it |
| `vcell.api.data.export-active-max` (new) | 4 per user | a fifth active (`assembling`, `started`, `progress`) export: `429 too-many-requests` with `Retry-After: 30` and the extension member `reason` `active-exports` (beside D-20's `rate`, `hourly`, `concurrency`). _Decided 2026-12-10 (lead architect, contract defaults CD-93): 4 per user and the 256 KB body cap kept; the `reason` added._ |
| `vcell.export.timeout` (new, export pod) | 4 h | §4.3 |
| `vcell.export.retention` (new, export pod) | 30 days | §4.5 |
| function limits | #8's (`ClientFunctions`: 10,000 operations, 250 levels) | the `OutputContext` is validated as #8 validates it; the per-read work limit does not apply (an export is a job bounded by its timeout) |

- **`400 validation-failed`, code `invalid-options`** (naming the field) when the body does not fit its path, checked
  before anything is queued:

  | Case | Paths |
  |---|---|
  | a geometry kind the path does not take: `selections` | `gif`, `jpeg`, `animated-gif`, `quicktime`, `nrrd` |
  | geometry present | `ucd`, `vtk-image`, `vtk-unstructured`, `ply`; `csv` and `hdf5` with data type `particles` |
  | geometry absent | `csv` and `hdf5` with data type `variables`; `gif`, `jpeg`, `animated-gif`, `quicktime`, `nrrd` |
  | `full` without `axis` / `full` with `axis` | tables, images, animations / `nrrd` |
  | a format-only field (bold in §4.1) on another path of its family, or missing on its own path | `layout` on `hdf5`; `quality` on `gif`; `looping` on `quicktime`; `quality`, `qtvr` on `animated-gif`; `layout`, `separateHeader`, `geometry` off `nrrd`; `displays` off `ply` |
  | layout `time-sim-var` without `selections` geometry or with more than one job (the exporter refuses both, `ASCIIExporter.java:494-496`) | `csv` |
  | more than one simulation whose `jobIndexes` differ; data type `particles` with more than one simulation or job | `csv`, `hdf5` |
  | `displays` count different from `variables` | images, animations, `ply` |

  No family has a `format`, `allTimes` or `variableMode` field; a body that sends one is treated as any v2 body
  with a property outside its schema.
- **D-20**: no anonymous caller reaches X1-X4. Signed-in requests take 1 token each (D20-5); X3's bytes are not
  reserved in `inflight-bytes` (streamed with a 64 KB buffer).
- **Errors** (problem+json, style §9): `400 validation-failed` (codes `required`, `invalid-value`, `out-of-range` for
  a time or job index, `unknown-name` for a variable, `unsupported-selection`, #8's function codes, and
  `invalid-options` above); `401`; `404 not-found` and `404 no-results` (DM-7) on X1; `404` for another
  user's job on X2-X4; `409 not-complete` on X3 before completion; `410 export-expired`; `413`; `422
  idempotency-key-reused`; `429`; `503` + `Retry-After` when the broker refuses the message (the row is then marked
  `failed` with "could not be queued"; a retry with the same key answers that failed job, so the client retries with
  a new key).

## 5. Post-processing endpoints (D18)

### 5.1 Endpoints (PP-1)

Under `{job}`, beside `info` and `field-values`; tag **Simulation data**; feature group `data.post-processing`.

| # | Replaces | Method and path | operationId | Response |
|---|---|---|---|---|
| P1 | `DataProcessingOutputInfoOP` | `GET {job}/post-processing` | `getPostProcessingInfo` | JSON `PostProcessingInfo` |
| P2 | `DataProcessingOutputDataValuesOP` | `GET {job}/post-processing/images/{variable}?timeIndex=` | `getPostProcessingImage` | Arrow float64 `value` (JSON under the cap), as #7 |
| P3 | `DataProcessingOutputTimeSeriesOP` | `POST {job}/post-processing/time-series/query` | `queryPostProcessingTimeSeries` | Arrow table (JSON under the cap) |

- **`timeIndex` indexes P1's `times`**, the post-processing times, not `info.times`. That is the RPC's semantics
  (exact match against the post-processing times, Reader :95-107; PPV's times are the post-processing times, :134-136),
  so P2 is bit-equal to DataValues by construction, whether or not the two time lists agree. VD-5's `field-values`
  path keeps the dataset-time view for the main viewer.
- **P3 is a `POST`** (style §1.2 condition 1): up to 16 variables × 65,536 indices (`FB`'s limits, VD) do not fit a
  URL. Safe and side-effect free, as its description says.
- `info.outputs` gains `postProcessing` (boolean, additive), so the facade answers without a request where RPC would
  have failed for a missing file, with RPC's message.

### 5.2 DTOs

```java
record PostProcessingInfo(String postProcessingVersion, @Float64 List<Double> times,
        List<PostProcessingStatistic> statistics, List<PostProcessingImage> images)
record PostProcessingStatistic(String name, String unit, @Float64 List<Double> values)   // one value per time
record PostProcessingImage(String name, int sizeX, int sizeY, int sizeZ,
        double originX, double originY, double originZ, double extentX, double extentY, double extentZ)
record PostProcessingTimeSeriesQuery(List<String> variables, List<List<Integer>> indices,  // per variable
        int fromTimeIndex, int toTimeIndex, int step)
```

- **No `OutputContext` on the wire** (PP-2). The server evaluates nothing here: the `OutputContext` only builds the
  name map from a post-processing function to the image it uses (Reader :68-87). That loop moves into a static
  method of `DataProcessingOutputInfo`, which the facade calls on P1's answer with the desktop's own
  `OutputContext`. The same rule as NS-1 and §4 of the non-spatial design: evaluate where RPC evaluates.
- **No `includeStats`, no index or slice parameter on P2**: the reader ignores them (§3.1). P2 answers the whole
  image, as RPC does; VirtualFRAP's slice is applied by `createSourceDataInfos` on the client, as today.
- **P2's Arrow** is #7's single `value` column, with metadata `vcell.variable`, `vcell.timeIndex`, `vcell.time`,
  `vcell.valuesVersion`, `vcell.rowCount`; no missing values (the images are rectangular).
- **P3's Arrow**: one row per post-processing time in the window; a `time` column, then one float64 column per
  (variable, index) named `<variable>[<index>]`; metadata `vcell.columns` (the JSON list of variables and indices),
  `vcell.rowCount`. The mapper rebuilds `TSJobResultsNoStats(varNames, indices, times, values[var][1+i][t])`.
- The facade builds `DataProcessingOutputInfo`, `DataProcessingOutputDataValues` (with the request's own
  `TimePointHelper` and `DataIndexHelper` echoed, as RPC does) and `DataProcessingOutputTimeSeriesValues` exactly.

### 5.3 Access, limits, errors, caching

- **Access** is DM's matrix and resolution for every endpoint (`canReadResults`, DM-3, DM-14, DM-15, `404
  no-results` from `hasData`, DM-7). **Public results are readable signed out** under `vcell.api.data.anonymous`
  (PP-6): `doDataOperation` is on the 8.1 guest allowlist (`RpcRestlet.java:63`), so this keeps parity with 8.1
  guests (`RELEASING.md` item 13).
- **Limits**: P1 at most `json-max-values` (100,000) statistic values, else `413 too-large` (no Arrow form; step 1
  checks no real file comes near it); P2 at `field-max-values` (2²⁴) and the JSON cap, reserved as a field of
  unknown size then resized, as `readPostProcessing` does; P3 at most 16 variables and 65,536 indices in all, and a
  64 KB body, each `413 request-too-large` (_2026-12-10, lead architect, CD-48 with CD-106: every size cap answers
  `413`, as TS-6's 65,536 points; it was `400 too-many`; P1's missing Arrow form is still open_), `field-max-values`
  on rows × columns. Each read opens the HDF5 file on a storage
  worker (DM-9) with D-20's anonymous shares.
- **Errors**: `400 validation-failed` (`out-of-range` time index or window, `unknown-name` for a variable that is not
  an image, `too-many`; `no-output` when the run has no post-processing file, following NS's code); `404`,
  `no-results`; `413`; `429`; `503`; `500 internal-error` for a file that cannot be read (logged with the dataset,
  never a partial answer). RPC's `null` for merged or field-data identifiers is answered by the facade without a
  request (those identifiers never reach v2).
- **ETags** (`Cache-Control: private, no-cache`, `Vary: Accept, Accept-Encoding`, DM-13): from the post-processing
  file's length and modification time (`postProcessingFingerprint`, already used by VD-5), plus the variable and time
  index for P2. P3 (a `POST`) has none.
- **The shared `Cachetable` is not used** (as NS §5.2): each read opens the HDF5 file; repeats are `304`s.
- **Only P1 reads the statistics' values** (PP-8), and only under its caps, checked from the catalogue first (PP-9). The statistics are one HDF5 dataset per post-processing time, so
  reading them costs as many dataset reads as there are times: minutes and most of a 2 GiB pod's heap on a run of
  ~16k saved times (dev, 2026-12-11). P2 and P3 check the query against the catalogue read without them
  (`DataProcessingOutputInfoOP(id, false, null)`, which the v2 storage answers without the values), and the image
  and time-series reads skip them. The dataset's own `info` (and RPC D1 `getDataIdentifiers`), which lists the
  post-processing images, reads the catalogue only too.

## 6. The desktop facade switch

**Exports.** LDSCM `makeRemoteFile` goes to an export facade in vcell-apiclient for an exact
`VCSimulationDataIdentifier`, every format (N5 included, replacing the v1 call at :465-473):

- map `ExportSpecs` + `OutputContext` to the format's family request (§4.2), leaving out the dropped fields and
  sending only the functions the export uses and their dependencies (as step 9 of the field-values design sends for
  #8); `POST` X1 with a fresh `Idempotency-Key`, and return `ExportEvent(EXPORT_START, jobId)` as the N5 branch does
  today; `ClientExportController` fires it locally;
- remember the started job ids for the session; read X2 for a job with no event in 30 s, and for all of them after
  a `410` resync, turning a `completed` or `failed` row into the `ExportEvent` the event would have given
  (de-duplicated by `V2EventSession` as today);
- **download**: `CRM.downloadExportedData` fetches a `location` on the API's origin through the session's
  authenticated client, **streaming to a temporary file** instead of a `ByteArrayOutputStream`, then moves it to the
  chosen name. Other locations (baseline RPC exports, if any arrive) keep today's fetch. This removes the 2 GB limit
  (§2.5) without changing the interfaces;
- the local history (`updateExportMetaData`) reads its labels from X2's `labels` when the event lacks them;
- `401` → "Sign in to export"; `404`, `400` → `DataAccessException` with the problem's text; no RPC fallback (D-25).

*As built (step 11, exports half, 2026-12-11; #2574, merged 2026-12-12).* Behind `vcell.desktop.dataV2.exports` (and the master
`vcell.desktop.dataV2`); installer gate `VCELL_DATAV2_EXPORTS_ENABLED`, on for dev (ALPHA) only; stage (TEST) and REL off until the prod default is decided (Jim, 2026-12-11). The facade
is `ExportsV2Facade` (vcell-apiclient). Differences from the text above:
- **Only the formats v2 exports as RPC does go to X1:** CSV, HDF5, GIF, JPEG, animated GIF, QuickTime, NRRD, UCD,
  VTK (both) and PLY (`ExportsV2Facade.FORMATS`). ~~Images and animations stay on RPC until the export pod computes
  their display masks~~ _2026-12-16 (PR #2612):_ the export pod computes them (§4.2, "As built"), so images and
  animations go to X1 too; their requests carry no mask. PLY reads its display preferences for colours only, not the
  mask. **N5 stays on its v1 call** until step 9; merged datasets stay on RPC (DM-16; the desktop no longer opens any
  remotely since the testing framework's UI was removed, plan §5.1.1 G11). A request the mapper cannot express is an
  error ("This export is not available: …"), not an RPC. So with the switch on, no export of a simulation's results
  goes to RPC, and none needs v0 `/events` or the legacy token.
- An X1 that gets no answer (a transport failure) is sent once more **with the same key**; a refusal is not.
- _2026-12-18 (signed-in soak):_ **an export carries every `OutputContext` function**, not only those its variables
  use, when the server accepts them all (`SimulationDataV2Facade.exportFunctions`: `ClientFunctions`' validation and
  resolution against the dataset's cached info, and a size well within the body limit). RPC's export receives the
  whole `OutputContext`, and a CSV's header lists the dataset's variables with it: FRAP2's (simulation 84241070) v2 CSV
  lacked the function `APCtot` in header lines 5-6, which RPC's listed; the exported values were the same (a function
  the export used was always sent). The export carries only what it uses (the text above) instead when one function
  would be refused, when a function uses one defined after it (RPC's `SimulationData` binds in order and fails on it,
  the server would accept it), or when the whole list would take the request over the server's body limit; only then
  can the header differ from RPC's. The functions are checked against the dataset the server checks them against, the
  request's first simulation and job (for a table export of other simulations or scans, not the one viewed).
- The labels for the local history come from the `ExportSpecs` the session started with (kept per job id), not from
  X2's `labels`: an export the session did not start is not followed, so X2's copy is never the only one.
- _2026-12-18 (§7.4, "Where the v2 time goes"):_ **X2 is read as the export runs, not after 30 s of silence.** The
  feed returns an event only once it is 5 s old (its settle window, run-control §3.8, CD-78), so on the soak every v2
  completion reached the desktop 5-8 s after the export pod recorded it. The job's row moves on the same writer thread
  just before the event is written and X2 is not held back, so the facade reads X2 for each export it follows when
  `ExportsV2Facade.readInterval` has passed since its last read: a tenth of the export's age, at least 900 ms and at
  most 30 s. X2 is read only inside the event poll (`polled`), never on a timer of its own: at the 1 s poll while an
  export is outstanding (#2621, above) a young export adds one X2 read to each tick, not a second per-second request
  stream; 900 ms, just under the tick, so a tick that comes a little early still reads and the feed's immediate
  `hasMore` re-poll does not. Its completion is seen at the first tick after it is recorded; a final X2 state also
  ends the fast poll. A 4 h export costs a read every 30 s. Events from the feed no longer put the read off. Whichever brings the final state
  first is delivered (`V2EventSession` de-duplicates). The 10-reads-a-poll cap still holds, oldest first: past ten
  young exports at once, the newer ones wait for their read (the feed still delivers them).
- At most 10 X2 reads a poll; a `404` forgets the job; `V2EventSession` now de-duplicates a final `EXPORT_FAILURE`
  as well as `EXPORT_COMPLETE`.
- The download accepts only a location on the API's own scheme, host and port, under `/api/v2/data/exports/…/file/`,
  with no query; anything else keeps today's fetch and never receives the session's token.
- X2's `file.location` is a path on the API; the facade makes it absolute on the API's origin before the download.
- Events the facade builds name the format as the export pod's final events do (`ExportServiceImpl`'s `fileFormat`:
  CSV for CSV and HDF5, MOV, GIF, JPEG, NRRD; none for the volume formats), so either path lands on the same row of
  the local history. Nothing is delivered for a job after its final event.
- A reconnect's new facade takes over the exports the old one followed; X2 is not read in a poll whose feed read
  failed (the server is likely unreachable, and the poll holds the event manager's lock).
- With the switch on, an export sends no RPC, so EV-1's `V0EventsOnDemand` never registers a wait: no `/api/v0`
  request is made for it (`ExportsV2HttpTest`).
- _2026-12-17:_ a v2 export's file is kept 30 days after completion and then removed by the export pod's retention
  sweep (§4.5, "As built"; off by default, report-only until the lead architect turns it on per site). A download of
  a local-history entry after that answers `410 export-expired` (export again), where an RPC export's legacy URL
  keeps working until the legacy directory's own retention.

**Post-processing.** LDSCM `doDataOperation` goes to `SimulationDataV2Facade` for an exact
`VCSimulationDataIdentifier`: Info → P1 (plus the client-side function map), DataValues → P2 per requested time (in
parallel inside the facade for VirtualFRAP's all-times read; each time's index found in P1's `times` with
`Double.equals`, as the RPC's `==`), TimeSeries → P3. The cached `DatasetInfo` decides `null`/error without a
request. `PDEDataViewerPostProcess`, `DataProcessingResultsPanel` and VirtualFRAP are unchanged.

## 7. Tests

### 7.1 Every endpoint (style §3.1)

`@QuarkusTest` with fixtures: the access matrix (owner, group, public, other, admin, anonymous with the switch on and
off, unlinked login) on P1-P3; on X1 the same matrix **for every simulation of a multi-simulation CSV export** (one
unreadable simulation among readable ones refuses the whole request); X2-X4 creator-only (another user and admin get
`404`); every problem code of §4.8 and §5.3, including each `invalid-options` row of §4.8 on each path it names
(every geometry kind a path refuses, every format-only field on its family's other paths); `304`s; Arrow and JSON equal; the caps and the body limits; idempotency
(same key and body → same job; same key, other body → `422`; another user's same key → independent); a broker
refusal → `503` and a `failed` row; `410` after the sweeper; `Range`; the file-name check on X3; spec through
Spectral and oasdiff (additive).

### 7.2 Equivalence with RPC

- **Exports**, per format, on the fixtures of the existing exporter tests (`ExportServerTest`, the vcell-rest
  `simdata/` fixtures, `fv3d_1003`, a scan, a non-spatial result): run `DataServerImpl.makeRemoteFile` with the
  `ExportSpecs`, and the v2 path (X1 → queue → consumer → file) with the mapped request, and compare the outputs:
  zip **entries** by name and content (zip timestamps differ), CSV text, HDF5 datasets by `jhdf` (values bit-equal,
  attributes equal), NRRD, UCD, VTK and PLY bytes, GIF/JPEG/QuickTime decoded frames (pixel-equal), N5 datasets by
  chunk. The image and animation cases run on a geometry with two sub-volumes and a membrane, with the RPC side
  given the desktop's mask and the v2 side none, so the not-in-domain colour the server's mask produces is compared.
  Plus the request mapper on the six rpc-wire `ExportSpecs` samples, each through its family as §4.2's table maps
  it, and the events: same sequence of states, the same `dataId` and labels.
- **Display masks** (§4.2), on a finite-volume fixture with two compartments and a membrane, and on one without a
  `.subdomains` file: the server's mask equals the desktop's bit for bit. The desktop's is computed as
  `PDEExportDataPanel.startExport` does (`DataInfoProvider.isDefined` over `getDataLength`, with a
  `SimulationModelInfo` naming the fixture geometry's sub-volumes). Cases: a volume variable with a domain, a
  membrane variable with a domain, a dataset function and a request function with a domain, a variable without one.
  Then GIF and animated GIF on the v2 path (server mask) equal RPC's output (desktop mask), decoded frames
  pixel-equal, for a volume and a membrane variable. **Negative control**: the same comparisons with a request
  function whose `domain` names the other compartment must show different masks and different frames (the
  not-in-domain colour moves), so a mask that is ignored, or computed from the wrong domain, fails the test.
- **Chombo masks** (§4.2), on a Chombo fixture whose variables have undefined elements (NaN after RPC's read) that
  differ between variables and between times: for each exported variable at each exported time, the server's mask
  equals the set of that variable's own defined elements at that time (neither NaN nor the sentinel), and an
  animated GIF's frames use each frame's own mask. Equality with RPC is asserted only with the exported variable
  and time "on screen" (the RPC request built with the desktop's mask from that variable and time). **Negative
  control**: the mask computed from another variable, or from another time of the same variable, must differ from
  the exported variable's own mask and produce different frames, so a renderer that kept RPC's fixed mask, or read
  the wrong variable, fails the test.
- **Post-processing**, on `fv3d_1003`, `SimID_946368938`, `MembraneFrap3D` (statistics only) and `scan_1002` jobs 0-1:
  P1 against Info (every field; statistic values bit-equal by `doubleToRawLongBits`; the function map equal for an
  `OutputContext` with a post-processing function); P2 against DataValues at every time; P3 against TimeSeries for the
  full window and, after step 1's fix, a shifted window and `step` 2; an absent file and a merged identifier behave as
  RPC does at the facade.
- **Desktop**: facade unit tests with a stubbed client, the download streamed to disk (a 3 GB body through a stub
  server, under a small heap), and the export flow and post-processing tab through the debug bridge
  (`tools/debug-bridge/`) against dev, both ways.

### 7.3 Wire gate (EX-10, PP-5)

_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._ The cases below went with
the gate.

- `makeRemoteFile` and `doDataOperation` **stay in `RpcWireConfig.LIVE_METHODS`** after the switch: Jan 5 desktops
  call them (VD-6's reasoning). `docs/rpc-wire-compatibility.md`'s policy is not edited (its list of strong-tier cases grows by PP-5's).
- **New strong-tier cases** (PP-5), added before the baseline is cut, written on a commit whose wire code is the
  baseline's: `DataOperation-info`, `-values`, `-time-series` (requests) and `DataProcessingOutputInfo-fv3d`,
  `DataProcessingOutputDataValues-fv3d`, `DataProcessingOutputTimeSeriesValues-fv3d` (results), and an
  `ExportEvent-complete` case with `HumanReadableExportData`. Step 1's reader fix changes no wire class.
  _Built 2026-12-10 (PR "post-processing reader and wire samples"):_ the six post-processing cases, named by their own
  nested class as the manifest check requires (`DataProcessingOutputInfoOP-info`, `DataProcessingOutputDataValuesOP-values`,
  `DataProcessingOutputTimeSeriesOP-time-series`, and the three results above), written on `fdd3490af7` before the
  reader fix. `ExportEvent-complete` is left to the exports' step 1 (exports are after Jan 5).
- The v2 DTOs are governed by the OpenAPI contract, not the gate; the mappers are the only code that knows
  `ExportSpecs` and `DataOperationResults` (NS §3's rule), so a domain refactor cannot change the wire.

### 7.4 Dev measurement

As FM §7.4: a gated live test from a workstation against dev. Post-processing: P1-P3 against RPC on public results
from step 1's counts, 20 repetitions cold and warm, bytes and wall time to the usable object; **budget** v2 p50 and
p95 ≤ RPC, gzip bytes ≤ 1.1 × RPC. Exports: one export per format both ways, the outputs compared as §7.2, and the
time to a downloaded file (request to file on disk); budget: ~~v2 end-to-end ≤ 1.2 × RPC~~ **v2 end-to-end ≤ RPC + 5 s**
(the queue hop and the streamed download replace the RPC reply and the web-server fetch), judged on the medians. A miss
goes to the lead architect with the numbers.

_Decided 2026-12-18 (lead architect):_ the export budget becomes absolute, **v2 ≤ RPC + 5 s**, replacing ≤ 1.2 × RPC.
The 2026-12-18 soak (below) showed the difference is mostly a near-fixed 4-6 s (the queue hop to the export pod plus
the desktop's event-feed poll; CSV's ~9 s is the exception), not a proportion of the work, so a ratio fails the small, fast exports for a cost that
does not grow with them. With it, **while at least one export is outstanding the desktop polls the event feed every
1 s**, and at its normal 3 s once none are (`AsynchMessageManager`, `ExportsV2Facade.wantsFastPoll`): one poller,
however many exports; an export counts from its start until its final event, and for at most 30 minutes (the export's
own timeout, `vcell.export.timeout`, is 4 h and the desktop does not know it); a failed poll retries at 3 s, and an
export's start does not bring that retry forward. The fast pace applies only with the events switch on
(`vcell.desktop.eventsV2`, EV-1; on for alpha and test): off, every poll reads v0 `/events` as the fallback heartbeat,
and that poll stays at 3 s. The fast
interval is the system property `vcell.desktop.events.exportPollMillis` (default 1000; at least 250). Rate limits: a
signed-in, linked caller is not limited by the app limiter (D20-14), and `/api/v2/users/me/events` is on
`vcell-ingress`, which has no per-address limit on that path (D-20's ingress guard is on `/api/v2/data/` only, 40 rps);
1 request a second, plus the existing X2 reads after 30 s of silence, is well inside both. Exports that go over RPC
(the exports switch off, merged datasets, DM-16) and are followed through v0 `/events` get no fast pace of their own:
that path is matched by dataset in `V0EventsOnDemand`, out of the poll's reach, and is retiring (EV-2). With the events
switch on, v0 is read on a poll only while such an RPC waits, so v0 `/events` is read every second only while one
overlaps an outstanding v2 export, at most for the ceiling; v0's ingress has no per-address limit on `/events` (the
only v0 zone is prod's SBML/OMEX export limit).

**Status 2026-12-17 (dev 8.3.15.01): not measured yet, neither part.** So neither the post-processing switch (PP-7)
nor the exports switch (G7) has met this gate.

- **Exports.** X1 and RPC `makeRemoteFile` are signed-in only (§4.6), so the run needs a signed-in session. Steps:
  as a linked user on dev, for one small public result (a finite-volume run of ~10⁴-10⁵ elements and ≤ 100 times),
  one export per routed format (CSV, HDF5, NRRD, UCD, VTK, PLY) through the desktop with
  `vcell.desktop.dataV2.exports` off, then on (debug bridge, `tools/debug-bridge/`), timing request to file on disk;
  compare the two files as §7.2 does; 6 formats × 2 paths × 3 reps = 36 exports, one at a time. Each creates a file
  under `/exportdir` (RPC) or `/exportdir-v2` (v2) through the normal API only.
- **Post-processing (P1-P3 against RPC D18).** Both sides are readable signed out (`doDataOperation` is on the guest
  allowlist, PP-6), but **no fixture is named**: step 1's post-processing counts were deferred to step 10, and finding
  a public result with a post-processing file would be a storage scan, which this soak does not do. It also needs a
  harness kind (P1-P3 against `doDataOperation`'s three operations) in `LiveThinV2SoakMeasurementTest`. Steps: the
  builder names 2-3 public results with a post-processing file (a small one and one with many times, e.g. a
  VirtualFRAP run), then 20 reps each way.

**Measured 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01)**, signed in, through the desktop and the debug
bridge.

~~**Exports: miss on every format** (v2 1.5-3.3 × RPC; budget 1.2 ×).~~ **Exports, re-judged 2026-12-18 against the new
budget (v2 ≤ RPC + 5 s, medians): pass on UCD, VTK image and PLY; miss on CSV, HDF5, NRRD and VTU** (the last column
of the table). These runs used the 3 s event poll; **the 1 s poll while an export is outstanding needs a dev
re-measure** before the gate is judged met. It should save about 1 s on average (up to 2 s), which would bring HDF5,
NRRD and VTU to the margin but not CSV, whose gap (~9 s) is larger than the fixed overhead. _2026-12-18 (#2623, "Where
the v2 time goes" below):_ the fixed overhead is mostly the feed's 5 s settle window, which a faster poll cannot
remove; with X2 read on each tick and the export pod's dataset cache, every format is expected within the budget. The fixture is the public FRAP2 (owner
Education), sim APC_FRAP 84241070:0, with 40,053 elements, 26 times, variable APC_Cell, current slice, full time
range. There were 3 reps per format and path (`vcell.desktop.dataV2.exports` off, then on), one at a time. Each was
timed from the click on Start to a file on disk, in seconds.

| Format | RPC | v2 | v2 / RPC (medians) | Files | v2 − RPC (medians): ≤ 5 s? |
|---|---|---|---|---|---|
| CSV | 17.98 / 17.41 / 17.33 | 25.87 / 26.42 / 26.25 | 1.51 | data identical; header lines 5-6 differ (below) | +8.84 s: miss |
| HDF5 | 4.52 / 2.33 / 2.70 | 8.12 / 8.94 / 8.80 | 3.26 | byte-identical | +6.10 s: miss |
| NRRD | 4.04 / 2.68 / 2.70 | 8.37 / 8.72 / 8.75 | 3.23 | contents identical (zip timestamps differ) | +6.02 s: miss |
| UCD | 7.25 / 7.59 / 5.71 | 11.60 / 11.80 / 11.79 | 1.63 | contents identical | +4.54 s: pass |
| VTK image | 0.99 / 3.16 / 2.17 | 5.55 / 5.86 / 5.55 | 2.56 | contents identical | +3.38 s: pass |
| VTU | 6.55 / 5.73 / 5.84 | 10.88 / 11.60 / 11.78 | 1.99 | contents identical | +5.76 s: miss |
| PLY | 1.03 / 2.82 / 2.75 | 8.40 / 5.71 / 5.70 | 2.08 | contents identical | +2.96 s: pass |

The gap is a near-constant 4-6 s on v2, so the ratio is worst on the small, fast formats. The cause is the path,
not the work: the request queues to the export pod, and the desktop learns of completion from the v2 event feed, which
it polls every ~3 s. One HDF5 run, for example, went X1 at 06:16:00.58Z, two event polls at :05.07 and :08.11, then
X3 at :08.44 (225 ms). So the feed's poll interval and the queue hop set the floor, not the download. The miss goes to
the lead architect: accept a fixed few-second overhead as the export's nature (exports are not interactive), or
shorten the completion signal (poll faster while an export is outstanding). _Decided 2026-12-18 (lead architect):_
both, in part: the budget becomes RPC + 5 s, and the desktop polls every 1 s while an export is outstanding (the
budget paragraph above).

**CSV header difference.** In all 26 CSV files, lines 5-6 differ. RPC's header lists 10 variables, including the
function `APCtot`; v2's lists 9. The data are identical; only the header's variable list differs. Whether v2 should
list the function too is for the builder to settle against §7.2.

**Found on the way (desktop, both paths):** switching the export format from CSV to HDF5 in the same results window
leaves the variable list broken. `CheckBoxScrollList$CheckBoxRenderer` throws a `NullPointerException` (line 86,
`checkBox` null) on every repaint, and the list can no longer be used. A fresh results window works.

**Where the v2 time goes (2026-12-18, from the soak's logs; fixes in the PR that added this paragraph).** The export
pod logs nothing for a CSV run, so each stage is bounded from rest-data's and rest's request logs (Loki, namespace
`dev`, user agent `vcell-desktop-soak2`) and the data pod's JMS log (`VCMongoDbDriver`: `makeRemoteFile` received,
each `ExportEvent` sent, the reply). A feed event is returned only once it is 5 s old, so the completion was written
between the last poll without it minus 5 s and the first poll with it minus 5 s.

| Stage (CSV, 3 reps, times after X1 returned) | v2 | RPC (4 runs) |
|---|---|---|
| X1 (validate, access, row, publish) | 14-87 ms | n/a (the RPC request) |
| Queue hop, claim, resolving the request again (read access, `SimulationDataStore.resolve`, `ClientFunctions.resolve`, info, no mesh or masks for a slice table) | under 50 ms (HDF5 rep 2: X1 returned 06:16:00.579, the exporter wrote at :00.606) | n/a |
| Exporter run, to the completion recorded | 17.3-19.8 s | 15.7-16.5 s (`makeRemoteFile` received → reply) |
| Completion recorded → seen by the desktop | 5-8 s (settle 5 s + the 3 s poll's phase) | 0 (the RPC reply carries it) |
| Download | 26-106 ms (X3, 2.5 MB) | the web server fetch |

The other formats' runs matched RPC's within the bounds (UCD 3.2-6.1 s vs 4.6-4.8 s; VTU 3.6-5.5 vs 3.9-4.1; PLY
0.8-1.2 vs 0.8-1.2; VTK image under 1 s vs 0.6-1.0; NRRD and HDF5 under 2.5 s vs 0.15-0.3), so their whole gap was
the 5-8 s between the completion and the desktop seeing it. CSV's run was also 1-4 s longer.

- **Root cause 1, every format: the completion waited for the feed's settle window.** The desktop learned of
  completion only from the event feed, which holds every event back 5 s (`vcell.eventlog.settle`, CD-78) and was
  polled every ~3 s. The faster poll (#2621) removes at most the poll's phase, not the 5 s. **Fix:** the facade reads
  X2, the job's row, as the export runs (§6 "As built"); the row moves with the event, on the same writer thread just
  before it, and is not held back.
- **Root cause 2, CSV (and any export of many times): the export pod read without a cache.** `ExportV2Runner` built its
  `DataSetControllerImpl` with no `Cachetable`, where the data service's has one (20 minutes, `vcell.simdataCacheSize`
  10,000,000). With none, each block read builds the dataset again (`SimulationData`: its log, its variables) and
  reads its mesh again, for each time of each variable. Measured on the `fv3d_1003` fixture (3 times): 65-71 ms a
  block read without a cache, 0.3 ms with one; a CSV export 326 ms without, 48 ms with a new cache, 9 ms with a warm
  one. FRAP2's CSV reads 26 blocks, and its HDF5 export took 0.7 s to stream the same 26 blocks where RPC's whole
  HDF5 export took 0.15-0.24 s. **Fix:** the export pod's reader keeps its datasets (with their variables
  and mesh) in a `Cachetable`, 20 minutes after their last use as the data service's, at most
  `vcell.export.cache-datasets` (20) of them. Blocks are not cached: the `Cachetable` counts a dataset at 2,000 bytes
  whatever its mesh holds, so its budget is an entry count (as the data area's, DM-19), and a block over a tenth of the
  budget is refused with a WARN and a stack trace each time (the correctness review of this fix). The saving is in
  the dataset and the mesh: on the fixture, a new cache that reads each block once already took the export from 326
  to 48 ms.
- **Not the cause:** the queue hop, the claim and the resolution together are under 50 ms. Nothing in the export
  waits on the database: events go to one writer thread (`ExportEventLogWriter`), progress is written at most every
  10 s per job and dropped before the row is touched, and the `client-status` send is asynchronous. The export does
  not read the dataset twice; masks are computed for images and animations only, and the mesh is read in `prepare`
  for those and for tables of selections only. The pods' memory limits differ (export 4000 Mi, data 8000 Mi;
  neither sets a CPU limit); that was not examined further, as the cache accounts for the CSV difference.
- **Expected after both fixes:** each format's run as RPC's, and the completion seen at the first tick after it is
  recorded: v2 ≈ RPC + 0-1 s with the 1 s poll while an export is outstanding (#2621, merged), RPC + 0-3 s if the
  events switch is off and the poll stays at 3 s; every format within the budget (RPC + 5 s), CSV included. **Not yet measured on dev**: re-run the soak's 21 v2 exports after the release.
- **The settle window stays** (lead architect's, CD-78). Shortening it would also bring the feed's own completion
  sooner, but it guards every event type against late commits, and the X2 read makes it unnecessary for exports.

**Post-processing: pass, at a reduced sample** (P1 only, n=5 per path, not 20). The fixture is the public
Tutorial_FRAP sim 233648463:0 (2,601 elements, 61 times, 4 statistics variables). Each rep opened the "Post
Processing Stats Data" tab in a fresh results window, with `vcell.desktop.dataV2.postProcessing` off, then on. The
panel reads only on the first visit, so re-visits in one window do not re-read.

| Path | wall to plot shown, p50 / max (n=5) | server |
|---|---|---|
| RPC D18 `doDataOperation` | 370 / 461 ms | 12-14 ms (first: 138 ms) |
| v2 P1 `post-processing` | 363 / 377 ms | 12-17 ms, 5,663 B |

~~P2/P3 (the spatial post-processing image) were not exercised: this result has no spatial post-processing variables.
They need a VirtualFRAP-style result: **pending**.~~

**P2/P3 measured 2026-12-20 on dev 8.3.20.01: pass.**
- **Fixture:** the public BioModel Tutorial_FRAP_with_microscopy (333001561, owner schaff, built for this). Three
  of its applications have a post-processing image `fluor` with 61 times: FRAP 2D psf (333000655:0, a 2D Gaussian
  convolution, 51×51), FRAP 3D psf (333000658:0, a 3D Gaussian convolution, 51×51×51) and FRAP 3D projection
  (333000661:0, a Z projection, 51×51). Its FRAP and FRAP 3D applications (333001558, 333000652) have statistics only.
- **Method:** read signed out, as the desktop reads it (Arrow), at one request a second, 20 reads of each item.
  - P2 walks the times as a slider would.
  - P3 reads 6 pixels over all 61 times.
  - The script is `tools/desktop-soak/measure/post-processing.py`.
- **No RPC baseline:** D-26 removed RPC, so the budget is absolute: **about 1 s per read** (lead architect,
  2026-12-20), replacing "v2 ≤ RPC".

| Fixture | Read | first | warm p50 / p95 (n=19) | wire bytes |
|---|---|---|---|---|
| 2D psf | P2 image, 2,601 values | 134 ms | 152 / 177 ms | 8,590 |
| 2D psf | P3, 6 pixels × 61 times | 206 ms | 203 / 405 ms | 2,409 |
| 3D psf | P2 image, 132,651 values | 238 ms | 334 / 539 ms | 436,888 |
| 3D psf | P3, 6 pixels × 61 times | 261 ms | 234 / **1,518 ms** | 2,391 |
| 3D projection | P2 image, 2,601 values | 134 ms | 138 / 175 ms | 7,646 |
| 3D projection | P3, 6 pixels × 61 times | 192 ms | 195 / 222 ms | 2,439 |

Every item is within the budget at p50. At p95 all but one are within it: the 3D P3's p95 of 1.5 s is that
series' single slowest read, since with n=19 the p95 is the maximum.

**Signed out, the 3D reads meet the anonymous limits (D-20), as designed.** A P3 read of the 3D image reserves all 61
of its times. The size debit (§3.2, 1 token per 8 MB reserved, the bucket allowed to go negative) took the address's
burst bucket below zero over the 20 reads. Dev has one `rest-data` replica, so one bucket per address. 20 requests
were then refused `429` with `"reason":"rate"` until the bucket refilled. The script waits out each refusal and retries,
and no wait is part of a timing. A desktop reading interactively (one image per slider move, a time plot now and then)
stays far below this; signed-in users are not charged.

**Re-measured 2026-12-18 on 8.3.16.01** (Alpha_Version_8.3.16_build_01: #2620, #2621 1 s export poll, #2623 X2 read
during the run and the export pod's dataset cache, #2612 display masks). It used the same fixture (FRAP2 84241070:0,
APC_Cell, current slice, all 26 times) and the same procedure: desktop through the debug bridge, signed in, all
`vcell.desktop.dataV2.*` groups and `vcell.desktop.eventsV2` on, `vcell.desktop.dataV2.exports` off (RPC) then on (v2),
3 reps each, one at a time. Time runs from the last settings dialog's OK to the file on disk, in seconds.

| Format | RPC | v2 | medians RPC → v2 | budget v2 ≤ RPC + 5 s |
|---|---|---|---|---|
| CSV | 18.42 / 17.76 / 17.78 | 22.87 / 22.55 / 20.22 | 17.78 → 22.55 (+4.76) | **pass** (by 0.24 s) |
| HDF5 | 1.89 / 2.61 / 2.63 | 1.98 / 1.95 / 1.95 | 2.61 → 1.95 (−0.66) | pass |
| NRRD | 1.95 / 2.55 / 2.58 | 2.04 / 1.97 / 2.03 | 2.55 → 2.03 (−0.52) | pass |
| UCD | 5.41 / 5.68 / 5.83 | 6.08 / 5.08 / 6.17 | 5.68 → 6.08 (+0.40) | pass |
| VTK image | 1.60 / 2.77 / 2.82 | 1.54 / 1.54 / 1.57 | 2.77 → 1.54 (−1.23) | pass |
| VTU | 4.46 / 5.73 / 5.23 | 5.06 / 3.70 / 3.82 | 5.23 → 3.82 (−1.40) | pass |
| PLY | 1.81 / 2.83 / 2.60 | 1.50 / 1.66 / 1.59 | 2.60 → 1.59 (−1.01) | pass |
| GIF (26 frames) | 2.99 / 1.70 / 2.06 | 2.39 / 1.73 / 1.75 | 2.06 → 1.75 (−0.32) | pass |
| Animated GIF | 4.18 / 2.05 / 2.01 | 2.40 / 1.71 / 1.74 | 2.05 → 1.74 (−0.32) | pass |
| JPEG (26 frames) | 4.16 / 2.09 / 1.77 | 2.69 / 2.84 / 2.92 | 2.09 → 2.84 (+0.74) | pass |
| QuickTime | 3.82 / 2.05 / 1.78 | 2.48 / 1.74 / 1.76 | 2.05 → 1.76 (−0.29) | pass |

**All 11 formats pass.** v2 is now at or below RPC on 8 of them. The fixed 4-6 s overhead of the 8.3.15.01 run is
gone. CSV is still the slowest: its v2 median is 4.8 s over RPC, which passes the budget by 0.24 s.

**Equality.**
- **Data formats:** every file of rep 1 is identical between the paths: CSV (26), NRRD, UCD (26), VTK image (26), VTU
  (26) and PLY (28) inside their zips, and HDF5 byte for byte.
- **CSV header (#2620):** the header lines that differed on 8.3.15.01 are now identical.
- **Images and animations, over v2 for the first time:**
  - GIF and JPEG: all 26 frame files are byte-identical.
  - Animated GIF: the file is byte-identical, with 26 frames of 472×336.
  - QuickTime: 26 MJPEG frames of 472×336 on both paths; the decoded frames' `framemd5` is identical. The files differ
    in 6 bytes, the movie header's creation and modification times.
- **Display masks:** decoded frames are pixel-identical (RGBA, GIF frame 10 and every animated-GIF frame). So the export
  pod's masks (#2612) produce the same images as the desktop's on this result.

**Found (client, both paths, logged only):** every UCD, VTK image, VTU and PLY export logs `ClientRequestManager`
"Failed Update Export Metadata: `RuntimeException: exportFormat is null`" when it completes (24 times in this run, 6
per format). The completion `ExportEvent` for those formats carries no format, so the desktop's local export history
(`updateExportMetaData`) is not written for them. The user sees no error, and the file is saved.

**Retention sweep (§4.5), read-only from the export pod's log since the 8.3.16.01 rollout:** one run, at 15:00:11Z
(5 minutes after the pod started; then every 6 h). It logged "removing, site ALPHA, /exportdir-v2: 0 expired export(s)
(cap 500), ids [], 0 bytes; removed 0, already gone 0, left 0", and no warning or error. Nothing has reached the 30-day
retention yet. The 8.3.15.01 pod logged no sweep line: the sweeper is not in that release.

## 8. Build steps

Each is one PR unless noted. Server first; the desktop after a dev soak.

1. **Characterize and fix the reader.** Gated, read-only dev counts: exports per format per month from the RPC
   telemetry (#2254) and v1 logs; N5 container sizes; post-processing files (how many results, channels, image
   sizes, times, and where post-processing times differ from `info.times`); the `SpatialSelection` curve classes the
   desktop sends. Fix the TimeSeries window bug (§3.4) with a failing-first test. Add PP-5's strong-tier cases.
   Recorded in §2.5 and §3.5.
   _Post-processing part built 2026-12-10:_ the window fix (4 of 5 windows in `Hdf5DataProcessingReaderPureTest`
   threw `ArrayIndexOutOfBoundsException` before it; RPC answered a `DataAccessException`, now it answers values; the
   whole window is unchanged), two more reader fixes found in review (variables with different numbers of indices were
   all sized by the first one's: an exception or trailing rows of zeros; a step below 1 looped forever, now the start
   time only, as `DataSetControllerImpl` answers), PP-5's six cases (§7.3), and PP-2's static `DataProcessingOutputInfo.withFunctionMap`
   (§5.2). The dev counts of post-processing files are taken with step 10's measurement, after the server is on dev;
   the exports' counts with the exports.
2. **Job table.** `vc_exportjob` DDL (approved 2026-12-09, EX-3; rehearsed on dev first, prod only with the lead
   architect's permission for the release; `database-design-patterns.md` DDL log),
   `ExportJobDbDriver`, the `site` filter, cleanup of rows after 90 days (core pods, as `EventLogCleanup`).
   _Store built 2026-12-10; DDL applied 2026-12-11; `request` and `problem` stored as ASCII (prod is WE8MSWIN1252):_ `ExportJobTable`, `ExportJobDbDriver`, `ExportJobDBTopLevel`,
   `ExportJobSqlTest` (both databases); the apply and undo scripts, rehearsed, in `database-design-patterns.md`'s DDL
   log. Column names follow the schema's convention (`serverID`, `ownerRef`, `simRef`, `dataSimRef`, `createDate`, …).
   **The idempotency key is never NULL** (`"none <id>"` for a request without one): Oracle treats `(owner, NULL)` twice
   as a duplicate under a composite unique index. The active limit ignores jobs unchanged for the export timeout plus an
   hour (5 h by default; rest-data reads `vcell.export.timeout` as the pod does, 2026-12-12), so a job lost with its
   pod frees its slot.
3. **DTOs and mappers** (vcell-api-dto, vcell-api-mapping): §4.2 and §5.2: the five family requests
   (`TableExportRequest`, `ImageExportRequest`, `AnimationExportRequest`, `VolumeExportRequest`,
   `N5ExportRequest`) ↔ `ExportSpecs` (selections against a mesh, the tables' simulations rebuilt as
   `SimNameSimDataID`s, the dropped fields set to their fixed values, each display's mask computed from the mesh,
   and for Chombo the renderer's per-frame mask on the v2 path, §4.2), the `invalid-options` checks of §4.8,
   `ExportJob`, the post-processing records; round-trip tests on the six rpc-wire samples (§4.2's table) and on a
   built `ExportSpecs` for each format without a sample.
4. **Export pod.** The v2 consumer on `export-request` (message `version`), owner registration with SEEC, the v2
   directory, the row updates on the writer thread, `vcell.export.timeout`, the retention sweeper. Tests with the
   embedded broker (`ExportRequestTest`'s setup).
   _Built 2026-12-11 (consumer):_ `ExportV2Runner` (exporter build only), `ExportJobRowUpdater`, SEEC
   `registerV2Job`, `ExportServiceImpl.makeRemoteFile(..., exportBaseDir, exportBaseURL)`, `ExportJobDBTopLevel.claim`;
   `ExportV2RunnerTest`. Choices: the pod **claims** the row (`assembling` → `started`, a conditional update) before
   anything else and runs only on success, so a redelivery, or a message delivered after rest-data's publish timed
   out and failed the row, is never run (review of #2569); the row, the re-resolution as the creator (access, results,
   functions) and the export run on the managed executor, never the messaging thread; a refusal before the run fails
   the row with its problem text; the failure text after the run is the exporter's message, as RPC shows it; the
   completed file's location is X3's URL on `vcell.s3.export.baseURL`. From the review of #2570: exports run on the
   pod's own pool (`vcell.export.concurrency`, default 2), their timeout counted from their start, the thread
   interrupted past it; the file's size is measured on the export's thread, not the event writer's; a failed
   `client-status` send no longer stops the event-log and row update; a run that fails fails its row directly too;
   final row updates are retried; rest-data fails a job whose publish did not confirm only while it is unclaimed
   (`failIfUnclaimed`; claimed, the answer is `202`); a sweep (`vcell.export.stale-sweep.enabled`, default on, every
   `vcell.export.stale-sweep-every`, 10 min) fails this site's jobs unchanged for the timeout plus an hour. A timed-out
   export's late file stays in its job's directory under a failed row (X3 refuses it). _2026-12-17:_ the retention
   sweeper removes only completed rows' files (§4.5), so such a late file is not removed by it; open, for the lead
   architect. _2026-12-12 (round 11 review):_ a job waiting in the pool's queue is not running, so when
   a slot takes it the pod records its start with a guarded update (the sweep counts from the start, not the claim)
   and does not run a job made final meanwhile; while it waits, the sweep re-stamps it, so a busy but healthy pod
   never fails its own queue. A completion ends the job before its event is fired, so a completion and the timeout
   never both count; one after the job ended (a timeout) is dropped, with no size left in the row updater and no
   event. rest-data's active limit reads `vcell.export.timeout` too: set it on rest-data and the export pod alike. ~~**Not yet:** display masks (§4.2: images and
   animations run without one),~~ _display masks built 2026-12-16 (PR #2612, §4.2 "As built")_. **Not yet:** N5 under random keys (§4.7: a v2 N5 job fails).
   _Built 2026-12-17 (retention):_ `ExportV2RetentionSweeper` (§4.5, "As built"): this site's expired rows only, off by
   default (report-only), at most 500 removals a run, every 6 h.
5. **X1-X3 in rest-data.** The twelve per-format X1 endpoints (EX-1), each taking its family's request, the
   publisher channel, `AccessPolicy` on every simulation, idempotency, limits, X2, X3 (streaming, `Range`),
   `data.exports`. §7.1 and §7.2 for exports.
   _Built 2026-12-11 (rest-data side):_ `ExportsResource` (twelve X1 operations, X2, X3), `ExportJobsService`,
   `ExportBodyLimit` (switch, sign-in, `411` and `413` before the body is read), `ExportRequestPublisher` on its own
   channel `publisher-export-request-v2` to `export.request.queue` (the address the export pod's subscriber consumes on
   deployed sites; _changed 2026-12-11:_ to `export.request.v2`, §4.3), `vcell.api.data.exports.enabled` (default off). The message carries only `version`, the job id,
   the site and the format: the export pod reads the request from the row. The v1 consumer acks and logs a v2 message
   until step 4's consumer handles it (a v1 parse would run it with null fields). Choices made while building: access
   is decided by resolving each simulation with its first job, and every other job index is checked against the job
   count (§4.6), with at most 10,000 (simulation, job) pairs per table export (`413`); the time range and variable
   names are checked against the first simulation's `info` only; a replay compares the format as well as the request
   hash; X3 answers `409 not-complete` for a failed job too; the expiry is honoured from `expireDate` even before the
   sweeper removes the file, and a file missing from the directory is `410`; X3 reads in 64 KB chunks on the storage
   workers (DM-9), retrying a refused chunk for up to 90 s before cutting the response short. Tests:
   `ExportsResourceTest` (68: the access matrix, a multi-simulation table export with one unreadable simulation,
   every `invalid-options` row on each path, the other codes, caps, idempotency, a broker refusal, `304`s, `Range`,
   `409`/`410`, N5, the access re-check at download, one message through the test broker) and `ExportsSwitchedOffTest`.
6. **P1-P3.** `info.outputs.postProcessing`, `data.post-processing`, §7.1 and §7.2 for post-processing.
   _Built 2026-12-10:_ `PostProcessingResource` and `PostProcessingReader` (every read is
   `DataSetControllerImpl.doDataOperation` on a storage worker), `vcell.api.data.post-processing` (default on; off,
   the three endpoints answer `404` and the capability is not listed). Equal to RPC bit for bit on fv3d_1003,
   MembraneFrap3D, scan_1002 jobs 0 and 1, and a Chombo run with statistics only, P3 including a shifted window with
   step 2; moving-boundary results answer `400 no-output`. Two additions to §5.3, for the lead architect: P3 also has
   `timeseries-max-work` (values read, counted as whole images per time, a quarter for anonymous callers, `413
   too-large`), D-20's convention for the time series, because the reader reads each variable's whole image at each
   time; and a body over 64 KB (field `body`, code `too-many`) is reached long before the 65,536-index limit (each
   index takes at least two bytes of JSON; about 20,000 small indices fit). _Conformed 2026-12-10 to CD-48 with
   CD-106:_ the body, 16 variables and 65,536 indices each answer `413 request-too-large` (they were `400 too-many`).
   _Added 2026-12-11 (coordinator default, for Jim to confirm):_ P1 takes an optional `statisticsFromTimeIndex`. The
   statistics' values start at that time and carry as many whole times as fit within `json-max-values`; at or past the
   last time, the statistics' names and units without values. So the facade reads the times and images without the
   statistics, and an info operation pages through statistics RPC answers but one response cannot carry (§5.3's
   P1 cap made every post-processing operation of such a run fail over v2). One optional parameter on the existing
   operation, no DTO change: the smaller contract change than a statistics endpoint or a variable-subset filter (a
   subset would still exceed the cap for one channel over many times). Absent, P1 answers as before.
7. **Clients and contract.** `tools/openapi-clients.sh --update-spec`, the three clients, `mvn compile test-compile
   -pl vcell-rest -am`; manifest: v1 `exportN5` → `replaced` by `createN5Export`, `exportStatus` → `replaced` by
   `getExport` (with `listMyEvents`); the "v2 operations that replace v0 or RPC" rows for D17 and D18.
8. **vcell-fluxcd (dev overlay).** `export-v2`, a sibling of `export` on the primary volume (vcell-fluxcd #87),
   mounted at `/exportdir-v2`, read-write on the export pod and read-only on rest-data;
   rest-data's AMQP publisher settings; the export pod's resources sized from step 1 (today 1 GiB against the data
   pod's 8 GiB, which runs these exports now); release to dev. Prod only with the lead architect's permission.
9. **N5 under random keys** (EX-8): the export pod writes each v2 N5 export into its own container under a 128-bit
   random key in the directory s3proxy serves, and `ExportN5Location` carries `/n5Data/<random>.n5?dataSetName=…`.
   Tested by opening one with vcell-fiji 2.0.1's reader (`n5-aws-s3` 4.3.0, path-style) against dev's
   s3proxy. X4 is not built.
10. **Measure on dev** (§7.4) after a soak.
11. **Desktop facade** (§6), within budget. Desktop help (`UserDocumentation/`): exports download through VCell;
    post-processing results viewable signed out. Release notes: the Chombo image-mask deviation from RPC (§4.2).
    _Post-processing built 2026-12-10 (PP-7; #2554, merged 2026-12-13):_ `PostProcessingV2Facade` (vcell-apiclient) answers RPC D18's three
    operations from P1-P3 as the classes RPC answers, behind `-Dvcell.desktop.dataV2.postProcessing` (default off;
    installers: `_client_datav2_postprocessing_enabled`, on for dev and stage, off for prod until Dec 22-26; _superseded
    2026-12-18 by plan D-26 (§5.1.2): the switch and its gate are removed; v2 on every site_). Only an
    exact `VCSimulationDataIdentifier` goes to v2. Data values find each time by `==` and read P2 per time (four in
    parallel); a time series is the reader's selection as one P3 window (an empty one without a request); a
    background job's `DataJobEvent` goes to the session's `AsynchMessageManager`. Results without the file answer
    `null` (info) or RPC's "has no post-processing output". Equal to RPC's Java-serialized answers byte for byte on the
    five server fixtures, signed in and out (`DesktopPostProcessingFacadeEquivalenceTest`). RPC's own failure for
    LoadFRAPData's all-times request (the reader asks an all-times `TimePointHelper` for its points) is reproduced, not
    fixed: VirtualFRAP's import of a VCell simulation's post-processing fails the same way over RPC today. The data
    viewer's D15 of a post-processing image variable is `field-values` (VD-5) whatever this switch says (plan §5.1.1
    G2 (a)).

    _Exports half as built (#2574, 2026-12-11):_ behind `vcell.desktop.dataV2.exports`; tables and volumes only,
    images and animations on RPC until the display masks are built (§6 as built). _2026-12-16 (PR #2612):_ display
    masks built; images and animations go to X1 as well. Tests: the server's mask equals the desktop's bit for bit
    (`ExportDisplayMasksEquivalenceTest`, with and without `.subdomains`), GIF and animated GIF frames over v2 equal
    RPC's (`ExportImagesV2Test`), the Chombo per-frame mask (`ExportChomboMaskTest`), and each image format goes to
    X1 with no RPC (`ExportsV2HttpTest`). _Decision (coordinator,
    2026-12-11; the lead architect may overturn it):_ the help page's export text (sign-in needed, downloads written
    straight to disk) is deferred until REL turns the exports gate on, because prod installers ship with it off.
12. **Retirement** (later, by telemetry, D-24): v1 `exportN5` and `exportStatus`, the in-memory export status queue
    and the SSE stream, `vcell.exporter` as a build property (plan §3.5: one image, runtime configuration), and the
    RPC export path once `VCELL_CLIENT_MINIMUM_VERSION` passes the baseline. Closing the old per-user N5 paths is
    EX-8's own step (16), not this one.
13. **pyvcell follow-up** (its repository, after the v2 data endpoints it needs are on prod): remote spatial results
    via v2 data endpoints (dataset info, mesh, field values, time series); retire the N5 round trip. `export_n5`
    stays only as an explicit export, moving to `createN5Export` and X2 when v1 `exportN5` retires.
14. **Re-export the `n5examples.json` examples under the new N5 form** (after step 9 is on prod), and publish the new
    list at `https://vcell.org/export/n5examples.json`.
15. **vcell-fiji build fix** (low priority, its repository): the missing `org.apache-extras.beanshell:bsh:2.1.0` jar
    (a `pom-scijava` bump or a dependency override), so that a later plugin release is possible.
16. **Close the old per-user N5 paths** (EX-8): on a date set when the new N5 ships, after step 14 and about a
    one-month window; the ingress then admits only the new form under `/n5Data` (vcell-fluxcd, with the lead
    architect's permission for prod).

## 9. Risks

- **A hung export holds its slot.** The timeout fails the job and interrupts its thread, but an exporter blocked in
  storage I/O (an NFS mount that stops answering, as on 2026-11-25) does not see the interrupt, so its pool thread
  stays busy. With the default of two slots, two such exports stop every v2 export on that pod until it restarts;
  queued jobs are then failed by the stale sweep. Not fixed (no cheap fix: a thread blocked in the kernel cannot be
  reclaimed, and more threads only pile up behind the same mount). Detect it from `running` stuck at the slot count
  with no progress events, and restart the pod.
- **Load moves pods.** Non-N5 exports run in the data pod today (8 GiB, three export threads); they move to the
  export pod (1 GiB, one replica, `Recreate`). Step 8 sizes it from step 1's measurements, and `export-active-max`
  bounds a user; until then a large HDF5 export can take the pod down for everyone's exports. Mitigation: the export
  pod's AMQP consumer concurrency is a setting (start at 2), and the data pod keeps serving baseline desktops.
- **Two directories for a while.** The legacy directory keeps growing (no cleanup found, §2.3) while baseline
  desktops export over RPC; v2's has a retention rule. Cleaning the legacy one is an operations decision outside this
  design. _Update 2026-12-09:_ the data service now has a retention sweep for the legacy directory, off by default and
  enabled per site (`RELEASING.md`, export retention); the legacy ids also come from `SecureRandom` now (EX-4's rule).
- **A new directory (`export-v2`, a sibling of `export` on the primary volume, vcell-fluxcd #87) and a new table** both need prod changes (vcell-fluxcd, DDL); each needs the lead architect's
  permission, and both precede the desktop switch.
- **Event ordering.** The row is inserted before the message is published, and the export pod updates it after
  each event. A message consumed before rest-data's insert commits cannot happen (publish after commit); an event
  write that fails leaves the row behind the events, so X2 can lag `listMyEvents` by one state, never lead it.
- **Selections.** `SpatialSelectionMembrane` holds membrane indices and a sampled curve built against the mesh; the
  mapper must rebuild it bit-for-bit. The six samples and step 1's inventory bound the risk; an unmappable selection
  is `400 unsupported-selection`, never a different export.
- **pyvcell** uses v1 `exportN5` and `/export/status` (`vcml_remote.py:118-160`); both keep working until step 12.
  Step 13 moves its remote results off N5 (EX-8 direction).
- **vcell-fiji** reads N5 only through `/n5Data` with an S3 reader and no credentials (§2.6). EX-8's decision keeps that
  form; a token path through the API (the later option) would need a plugin release, and its build
  currently fails on a missing transitive dependency, so that release starts with a build fix.
- **Open PR #2197 touches the same classes** (noted 2026-12-09, review round 10). It changes `FormatSpecificSpecs`,
  `GeometrySpecs`, the exporters (`ASCIIExporter`, `IMGExporter`, `RasterExporter`) and `PDEExportDataPanel`.
  `FormatSpecificSpecs` and `GeometrySpecs` are in `ExportSpecs`'s RPC wire closure (§2.2, §7.3), and the exporters
  and the panel are what §2.2 reads to decide what each request family carries. ~~Its merge must be sequenced against
  the RPC wire gate (`rpc-wire-compatibility.md`).~~
  _Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has
  no switch; v2 on every site._

## 10. Questions (all decided 2026-12-09)

**EX-1. Endpoint shape for exports.**
(a) One `POST /api/v2/data/exports` whose `format` options are a discriminated `oneOf`, N5 included (§4.1-4.2).
(b) One endpoint per format family (`/exports/csv`, `/exports/n5`, …), like v1's `/export/N5`.
(c) One endpoint taking a JSON image of the domain `ExportSpecs`, as v1's request does with `VariableSpecs`,
`TimeSpecs` and `SpatialSelection`.
_Recommendation: (a)._ Style §1.3 names export formats as its example of one resource with variants; one response
type, one lifecycle; (c) puts domain classes on the wire, which NS §3 and the wire policy exist to prevent.

_Decided 2026-12-09 (lead architect): EX-1, **not the recommendation**: option (b), and per format rather than per family: one endpoint per format, `POST /api/v2/data/exports/{format}` (twelve, §4.1). This changes the proposal: §4.1's endpoint list and §4.2's request types are adjusted; X2-X4 are unchanged._

_2026-12-09: request bodies grouped by family (lead architect: break apart the RPC request where easy). The twelve paths and operationIds stay; the request bodies no longer each carry the whole RPC `ExportSpecs` (one shared `ExportData` with every format's geometry and selections, and per-format options records such as an `ImageExportOptions` mixing still-image and animation fields). They fall into five families, each carrying only what its exporter reads (§4.1, §4.2): tables (`csv`, `hdf5`: a `simulations` list replacing the single simulation and `ASCIISpecs`' extra ones; geometry selections, slice or full), images (`gif`, `jpeg`), animations (`animated-gif` on `ImageSpecs`, `quicktime` on `MovieSpecs`), volumes and meshes (`nrrd`, `ucd`, `vtk-image`, `vtk-unstructured`, `ply`: geometry for NRRD only) and N5 (no geometry). No client time array; selections as DTOs; labels optional display data; fields no exporter reads dropped (§4.2's table); the format only from the path. Still thin v2: the export pod maps each family request back to the same `ExportSpecs`. A body that does not fit its path is `400 invalid-options` (§4.8)._

_2026-12-09: server computes the domain mask (lead architect). `ExportDisplay` loses `domainValid`; the export pod computes each image and animation variable's mask from the dataset's mesh and the variable's domain (a function's own domain), by the desktop's `DataInfoProvider.isDefined` rule, through FM-5's `FieldValuesMapper.outsideDomain` (§4.2). The X1 body cap returns to 256 KB (§4.8), and the risk on mesh-sized request bodies is gone. On Chombo results the desktop's mask follows the variable and time displayed in the viewer, not the exported ones (§4.2)._

_2026-12-09: Chombo masks (lead architect). On Chombo the server masks each exported variable by its own undefined values (NaN, FM-8's `chomboSentinel`) at each exported time; the renderer builds that mask per frame on the v2 path (§4.2). RPC's dependence on the variable and time on screen is treated as an RPC defect. v2 differs from RPC only when a different variable or time was on screen; that known, accepted deviation goes into the release notes when the exports desktop switch ships (§4.2, §7.2)._

**EX-2. Where the export runs and how the request reaches it.**
(a) rest-data validates, checks access and records the job, then publishes to Artemis `export-request`; the export pod
runs it (§4.3). (b) rest-data runs exports in-process. (c) Keep the data pod's JMS path, called from rest-data.
(d) Route `/api/v2/data/exports` to the export pod, which does everything, as v1 does.
_Recommendation: (a)._ (b) needs writable storage and memory rest-data does not have (DM-18); (c) invests in
ActiveMQ Classic (MESSAGING.md); (d) puts multi-GB downloads and access checks on a one-replica worker and adds an
ingress rule inside the data prefix.

_Decided 2026-12-09 (lead architect): EX-2: option (a). rest-data validates and checks read access on every simulation and job named, records the job, then publishes to Artemis `export-request`; the export pod runs all formats._

**EX-3. Job record and the export-status read (D-12).**
(a) A `vc_exportjob` table (§4.4); X2 reads it. (b) Derive X2 from `vc_eventlog` (no DDL; 24 h retention, no
request, no idempotency key). (c) Keep state in the export pod's memory, as v1.
_Recommendation: (a)._ Per feature, as thin v2 asks; D-12's generic-versus-per-feature question stays open and this
table can become the generic store's first kind. (b) loses the job after a day and cannot hold a download's access
rule or an idempotency key; (c) is today's gap.

_Decided 2026-12-09 (lead architect): EX-3: option (a), a new table `vc_exportjob`. The additive DDL is **approved**, rehearsed on dev first._

**EX-4. Export job ids.**
(a) Keep today's ids (`JobRequest`). (b) 63-bit positive `SecureRandom` values as decimal strings, retried on
collision (§4.4). (c) UUID strings; the desktop's `long` job id becomes a hash of them.
_Recommendation: (b)._ Collision-free across pods and sites, fits `ExportEvent.jobID` and the event log's string
field, no desktop change; (c) changes the mapper and de-duplication for no gain.

_Decided 2026-12-09 (lead architect): EX-4: option (b), 63-bit `SecureRandom` ids sent as decimal strings._

**EX-5. `Idempotency-Key` on X1.**
(a) Implement now, stored on the job row for 24 h (§4.4). (b) Defer; clients do not retry.
_Recommendation: (a)._ Style §8.4 requires it for `POST`s that create work; P5-8 deferred it to the first job store,
which EX-3 (a) builds. A retried export can be minutes of server work and a GB of disk.

_Decided 2026-12-09 (lead architect): EX-5: option (a), `Idempotency-Key` now, kept 24 h._

**EX-6. Download and storage.**
(a) X3 through the API (creator only, streamed, `Range`), v2 outputs in their own directory served only through the
API (§4.5). (b) Keep today's distribution: the event's `location` on the web server. (c) (a) plus signed, time-limited
links that need no bearer token (for browsers and scripts).
_Recommendation: (a)._ One access rule for every export output, the style guide's; (c) is additive later if a client
needs it.

_Decided 2026-12-09 (lead architect): EX-6: option (a). Downloads only through the API, from their own v2 directory, creator only, with `Range` support._

**EX-7. Access re-check after creation.**
(a) Creator only at X2 and X3. (b) Creator, and `canReadResults` on the job's simulations again at X3 (§4.6).
_Recommendation: (b)._ A database query per download; results that stop being readable stop being downloadable.

_Decided 2026-12-09 (lead architect): EX-7: option (b), creator only, plus read access re-checked at download._

**EX-8. Where N5 output is read from.**
(a) The `/n5Data` S3-compatible endpoint, as today. (b) X4, through the API under the export rule, v2 containers per
export job in the v2 directory (§4.7), with pyvcell moving to TensorStore's `http` store and a bearer token.
_Recommendation: (b), built in step 9 with pyvcell._ Every export output then has one access rule, the API's
`AccessPolicy`; `/n5Data` is outside it. Existing containers stay readable at `/n5Data` until the lead architect sets a
date.

_Decided 2026-12-09 (lead architect): EX-8, **not the recommendation**. Direction: pyvcell's N5 round trip was a workaround for having no access to the v0 RPC data methods; pyvcell will read remote spatial results directly from the v2 data endpoints (dataset info, mesh, field values, time series), and `export_n5` stays only as an explicit export (step 13). N5 remains for vcell-fiji and deliberate exports; vcell-fiji is a client to keep compatible. Reads: option (c). New N5 exports are written under 128-bit random keys and served by s3proxy at `/n5Data/<random>.n5?dataSetName=…`, so the released vcell-fiji keeps working (§4.7, step 9). A token path through the API (X4) stays a later option, paired with a plugin release (its build needs repair first, step 15). The old per-user paths close on a date to be set when the new N5 ships, after the new N5 lands and the examples are re-exported (step 14), with about a one-month window; then the ingress admits only the new form (step 16)._

**EX-9. Retention.**
(a) Keep files indefinitely, as today. (b) v2 files 30 days after completion, rows 90 days, `410` after (§4.5).
(c) Another period.
_Recommendation: (b)._ The desktop downloads at completion; 30 days covers a user away for weeks; the legacy
directory shows what no rule costs (851 GB).

_Decided 2026-12-09 (lead architect): EX-9: option (b). v2 export files are kept 30 days and job rows 90 days; after that downloads answer `410`._

_2026-12-11 (lead architect):_ the retention sweeper (v2 and legacy) never runs on any site without the lead
architect's explicit OK; the v2 export endpoints are enabled on dev only (vcell-fluxcd #88) until ruled otherwise.

_2026-12-18:_ the v2 retention sweep is on for dev (lead architect; vcell-fluxcd #93). Stage's v2 export endpoints and
export-v2 mount are on (vcell-fluxcd #99, for the D-26 RC); prod's come with #75.

**EX-10. RPC wire scope for `makeRemoteFile` after the switch.**
(a) Keep it in `LIVE_METHODS` until `VCELL_CLIENT_MINIMUM_VERSION` passes the baseline. (b) Drop it at the switch.
_Recommendation: (a)._ Jan 5 desktops export only through it (VD-6's reasoning).

_Decided 2026-12-09 (lead architect): EX-10: option (a). The RPC export method stays live, and stays in the wire gate, until `VCELL_CLIENT_MINIMUM_VERSION` passes the baseline._

_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._

**EX-11. Release.**
(a) Server steps to dev as they are ready; the desktop switch in a patch after the Jan 5, 2027 release. (b) Aim the
desktop switch at Jan 5 (NS-6's form: aimed, not held).
_Recommendation: (a)._ It needs a table, a share and export-pod sizing in prod, each with its own permission;
signed-in Jan 5 desktops export over RPC and v1 as today, and 8.1 guests could not export, so there is no parity gap
to close by Jan 5.

_Decided 2026-12-09 (lead architect): EX-11: option (a). The exports server goes to dev as it is ready; the desktop switch comes after Jan 5._

_Decided 2026-12-10 (lead architect): EX-11 reversed, now option (b)._ The exports desktop switch is aimed at the Jan 5, 2027
release, in NS-6's form (aimed, not held), as part of the goal that the Jan 5 desktop makes no `/api/v0` call (plan
§5.1.1). The switch's off position is RPC D17 with its v0 completion events; prod's setting is decided Dec 22–26.
EX-10 is unchanged: `makeRemoteFile` stays live and in the wire gate while any Jan 5 desktop can switch exports off.

_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._ There is no prod setting
to decide Dec 22–26.

**PP-1. Endpoint shape for post-processing.**
(a) Three endpoints under `{job}/post-processing`, one per operation, indexed by the post-processing times (§5.1).
(b) P1 only; values from VD-5's `field-values`, time series composed by the facade from per-time reads. (c) Wait for
the time-series group and serve them there.
_Recommendation: (a)._ Exact RPC semantics by construction (the post-processing times, not the closest dataset time);
(b) reads whole images per time for a plot of a few pixels (500 times × 2 MB for a FRAP series) and breaks when the two
time lists differ; (c) leaves D18 on RPC with no date.

_Decided 2026-12-09 (lead architect): PP-1: option (a), as proposed._

**PP-2. The `OutputContext` in Info.**
(a) Not sent; the facade builds the function-to-image map from P1 with a shared static method (§5.2). (b) Sent, making
P1 a `POST` query.
_Recommendation: (a)._ The server evaluates nothing here; P1 stays a cacheable `GET`; NS-1's rule.

_Decided 2026-12-09 (lead architect): PP-2: option (a), as proposed._

**PP-3. Image values per request.**
(a) One time per P2 request; VirtualFRAP's all-times read becomes parallel requests in the facade. (b) Several times
per request.
_Recommendation: (a)._ #7's shape and caps; each answer cacheable; no 1 GB single reply.

_Decided 2026-12-09 (lead architect): PP-3: option (a), as proposed._

**PP-4. Time series at pixels.**
(a) P3, a server-side query, with the reader's window bug fixed in step 1 for both paths. (b) The facade composes them
from P2. (c) Keep RPC's bug for equivalence.
_Recommendation: (a)._ Kilobytes instead of whole images; (c) keeps wrong answers on both paths.

_Decided 2026-12-09 (lead architect): PP-4: option (a), as proposed._

**PP-5. Wire gate for `doDataOperation`.**
(a) Keep it in `LIVE_METHODS` after the switch, and add strong-tier samples for its request and result classes now,
before the baseline is cut (§7.3). (b) Keep it live without samples. (c) Drop it at the switch.
_Recommendation: (a)._ Jan 5 desktops call it; today only the core tier would catch a change in what its bytes mean.

_Decided 2026-12-09 (lead architect): PP-5: option (a). The RPC post-processing method stays live, and stays in the wire gate, until `VCELL_CLIENT_MINIMUM_VERSION` passes the baseline._

_Superseded 2026-12-18 by plan D-26 (§5.1.2): RPC and its wire gate were removed; the desktop has no
switch; v2 on every site._

**PP-6. Signed-out reads of public post-processing data.**
(a) Readable under `vcell.api.data.anonymous`, with D-20's shares (§5.3). (b) Sign-in required.
_Recommendation: (a)._ `doDataOperation` is on the 8.1 guest allowlist; `RELEASING.md` item 13 asks for parity.

_Decided 2026-12-09 (lead architect): PP-6: option (a). Public post-processing results are readable signed out, under the anonymous limits (D-20)._

**PP-7. Release of the post-processing switch.**
(a) Aim at the Jan 5, 2027 release without holding it (NS-6's form): if P1-P3 and the facade meet the budget before
the release-candidate cut (about Dec 29) they ship, else a patch. (b) After Jan 5, with the exports.
_Recommendation: (a)._ It is small (three read endpoints, no DDL, no new mount), and without it a signed-out Jan 5
desktop cannot open post-processing data that an 8.1 guest could.

_Decided 2026-12-09 (lead architect): PP-7: option (a). Aim at the Jan 5, 2027 release without holding it._

**PP-8. What reads the post-processing statistics' values.**
Found on dev, 2026-12-11: a signed-out `info` of a run with ~16k saved times took minutes and most of the heap,
because `SimulationData`'s variable list read the whole post-processing info (`Hdf5PostProcessor.PostProcessing.read`
reads every `VariableStatistics/timeNNNNNN` dataset; `Hdf5DataProcessingReaderPure` has always ignored
`DataProcessingOutputInfoOP`'s `bIncludeStatValuesInInfo`). Now `PostProcessing.read(boolean statistics)` reads them
only when asked: `SimulationData` (D1's identifiers, its times and image sizes), the image and time-series reads
(RPC and v2), and v2's P2 and P3 catalogue read none; P1 reads them, as RPC's info answers them. **RPC's answers do
not change**: `doDataOperation(DataProcessingOutputInfoOP)` still carries the values whatever the flag (some callers
asking without them read them: `HybridSolverTester`); only the v2 storage answers the flag-false operation without
them (`DataSetControllerImpl.getDataProcessingOutputInfo(op, false)`). One edge moves from an error to an answer: a
file whose statistics' datasets are missing or damaged (truncated, still being written) used to fail D1, the image
and the time series with the info; now only the info (and P1) fails, the rest read what they need.
_Built 2026-12-12 (coordinator's request before #2554 merges)._

**PP-9. P1's caps before its read.**
P1 checks its `413`s (the whole catalogue over `json-max-values`; a page that cannot carry one time, or statistics
over one unknown-size read) from the catalogue, statistics × times, before it reads a statistic's values, and again
from what it read (the file may have changed). The answers are the same; an over-limit request no longer costs the
read (one dataset per post-processing time). The catalogue is read once more for a request under the caps: the
times, the attributes and the images' metadata, no values.
_Coordinator's default, 2026-12-12; the lead architect may overturn it._

**Defaults proposed without a question** (overturnable): the paths and operationIds; X3's file name in the path; no
list endpoint; `assembling` as the initial state; the limits of §4.8 and §5.3; 4 h timeout; contour selections
refused; the facade's 30 s status read (_2026-12-18:_ an X2 read as the export runs, §6 "As built"); streaming downloads to a temporary file; `no-output` and `invalid-options`
codes; P3's column naming; every export format kept (step 1's counts may show some unused; dropping one is a
separate decision).
