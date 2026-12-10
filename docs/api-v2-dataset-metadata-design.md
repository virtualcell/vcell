# API v2 Phase 3: dataset metadata and the area switch (design)

Status: **decided 2026-12-01** (lead architect: the §7.1 defaults DM-1 to DM-23; Q-1 and Q-3 decided; Q-2 decided
2026-12-01 by the hosted viewer design's HV-6). Built so far (§8): steps 1
(characterization, #2343), 2 (the area switch, #2344), 3 (#2315), 4 (DTOs and mappers, #2342), 5 (data store, #2345) and 6 (the dataset-info endpoint, #2352; its §6.4 counts were recorded); step 7 (the desktop, with field-values step 9) is in #2428; the rest is not. It designs the first group of plan Phase 3
([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5), **Dataset metadata** (RPC D1, D2,
D3, D14, D19, D23, D24, and the metadata part of D25), and the **area runtime switch** that D-22 decided
("API areas, one image configured at run time"), which every Phase 3 group depends on. It follows
[`api-style-guide.md`](api-style-guide.md), the Preferences pilot (PR #2275: `org.vcell.restq.v2`,
`vcell-api-dto`, `vcell-api-mapping`, the fallback in `LocalUserMetaDbServerMessaging`) and the structure of
the Phase 5 design ([`api-v2-run-control-design.md`](api-v2-run-control-design.md)).

> **Amended 2026-12-06:** DM-5 (D23 VTU variable lists: RPC kept) and Q-2's desktop transport (raw bundle file access) are superseded for the desktop by [`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md) (decided 2026-12-06).

§7 lists every decision with a recommended default, and the two questions that have no defensible default.

Line numbers are from `master` at `053efe04c5`, pyvcell's `main` at `f3e5e3a` and vcell-fluxcd's `main` at
`9a70013` (plus vcell-fluxcd #71, merged 2026-11-28). Where a behaviour was read from code and not run, the
text says so. The measurements in §1.4 were run against the repository's test fixtures.

**Data identity, as used throughout.** A dataset is one **(simulation, job index)**. The job index is the
parameter-scan index (`0 … scanCount-1`). Trials of a stochastic run are inside a job and are never
identifiable (Phase 5 design §1.2).

---

## 1. Today's behaviour

### 1.1 The eight calls

All eight are methods of `DataServerImpl` (`vcell-core/.../simdata/DataServerImpl.java`), served by the `data`
deployment (`SimDataServer`) over JMS RPC through the api pod, and delegated to `DataSetControllerImpl`
(DSI below, `vcell-core/.../simdata/DataSetControllerImpl.java`) and the per-dataset `SimulationData`
(SD, `.../simdata/SimulationData.java`).

| # | Method (DataServerImpl line) | Returns | What the server reads | Guest allowlist |
|---|---|---|---|---|
| D1 | `getDataIdentifiers(OutputContext, id)` (90) → DSI:2040-2064 | `DataIdentifier[]`: variables **and** functions | `.log`, `.mesh`/`.meshmetrics`, the zip of the first `.sim` (names only, first call), and the `.functions` file **on every call** (SD:1211-1371, 1280-1281); `_INSIDE`/`_OUTSIDE` names dropped; functions of unknown type resolved against field data (DSI:2050-2056, 2166-2180) | yes |
| D2 | `getDataSetTimes(id)` (105) → DSI:2070-2087 | `double[]` | PDE: times parsed from `.log` (SD:1580-1594). Non-spatial (ODE/IDA/NFSim): **re-reads the whole data file on every call** and takes column `t` (SD:418-451) | yes |
| D3 | `getFunctions(OutputContext, id)` (124) → DSI:2147-2154 | `AnnotatedFunction[]` (name, expression, domain, type, category, error) | this job's `.functions`, plus "old user-defined" functions from job 0's file (SD:523-539, 1392-1426) | **no** |
| D14 | `getParticleDataExists(id)` (320) → DSI:2699-2706 | `boolean` | whether the particle file of the first saved time exists (SD:849-863, 1598-1606) | yes |
| D19 | `getDataSetMetadata(id)` (387) → DSI:3716-3752 | `DataSetMetadata {vcDataIdentifier, varNames[]}` | the non-spatial data block, else the post-processing `.hdf5` | no |
| D23 | `getVtuVarInfos(OutputContext, id)` (547-561) → DSI:4065-4174, one overload per format | `VtuVarInfo[]` (name, displayName, domainName, variableDomain, `bMeshVariable`, CellData/PointData, functionExpression) | **the mesh** (finite volume: `CartesianMeshVtkFileWriter.java:60-97`) or **the t=0 Chombo dataset** (`ChomboVtkFileWriter.java:211-`); MovingBoundary and COMSOL derive it from D1 | no |
| D24 | `getVtuTimes(id)` (484-492) | `double[]` | COMSOL: its `.log` (`ComsolVtkFileWriter.java:32-34`); every other format: D2 | no |
| D25 | `getNFSimMolecularConfigurations(id)` (569) → DSI:4176-4198 | `{simId, timePoint, Map<String,Integer>}` | `SimID_<key>_<job>_.species`; `null` when absent | yes |

- **`OutputContext` carries the caller's own functions.** It wraps `AnnotatedFunction[]`
  (`simdata/OutputContext.java:17-39`). SD appends them after the file's functions, validates them (no
  duplicate names, no self-reference, `bindExpression`; SD:292-312) and returns them from D1 and D3 as if
  stored. D3 swallows binding errors and logs them (SD:524-528); D1 propagates them (SD:1281).
- **Caching.** Every call goes through `getVCData` (DSI:3390-3425), which keeps one `SimulationData` per
  identifier in a `Cachetable`. The data service builds it with a 20-minute expiry and a size limit from the
  required property `vcell.simdataCacheSize` (`SimDataServer.java:57-63`; prod `VCELL_SIMDATACACHESIZE=10000000`,
  vcell-fluxcd `kustomize/config/prod/data.env:1`). **Each `SimulationData` is counted as 2,000 bytes, "a
  guess"** (SD:230, 1207), whatever mesh and arrays it holds, so the 10 MB limit is really a limit of 5,000
  datasets. `.log` is re-read only when its length or modification time changes (SD:1433-1438).
- **D19 has no desktop caller.** Its only user is the public v0 `GET /api/v0/simdata/{id}`
  (`vcell-api/.../server/RestDatabaseService.java:259-301`), which reads job 0 only. The desktop facade keeps
  a pass-through (`LocalDataSetControllerMessaging.java:427`) that nothing calls.

### 1.2 How a dataset is identified today

- The client sends a `VCSimulationDataIdentifier` = (`VCSimulationIdentifier(simKey, owner)`, `jobIndex`)
  (`solver/VCSimulationDataIdentifier.java:35-46`); `getID()` is `SimID_<key>_<job>_` (`:71-73`).
- **The client, not the server, substitutes the parent simulation.** A simulation whose math did not change
  when its document was re-saved has a `parentSimRef` and reuses its parent's results.
  `SimulationInfo.getAuthoritativeVCSimulationIdentifier()` returns the parent's key paired with **the
  requested simulation's owner** (`solver/SimulationInfo.java:70-76`), and `SimulationJob.getVCDataIdentifier()`
  uses it (`solver/SimulationJob.java:84`). 53 call sites in vcell-client and vcell-core use the authoritative
  identifier. `parentSimRef` always points at the oldest equivalent ancestor, one hop
  (`vcell-server/.../modeldb/SimulationDbDriver.java:258-289`, "prior link is transitive").
- **Directories.** The data directory is `<root>/<owner name>` (DSI:3350-3352). `SimDataFileLocator` tries primary new-style, primary old-style (`SimID_<key>`, job 0 only),
  then the same on secondary (SD:74-140). Properties: `vcell.primarySimdatadir.internal`,
  `vcell.secondarySimdatadir.internal` (`PropertyLoader.java:79-80`).
- vcell-rest's export path resolves the data simulation on the server since #2328
  (`ExportService.createExportJobFromRequest`, through `DataSimulationDbDriver`; run-control design §2.9).

### 1.3 Who calls what

| Caller | Calls | When |
|---|---|---|
| **Desktop, spatial results** (`ClientPDEDataContext`) | D14, D2, D1 at open (`vcell-core/.../simdata/ClientPDEDataContext.java:113-116`); **D2 again on every new-data event** while a run is live (`:136`); D1 + D2 on a scan-index change (`:160-161`) and on refresh (`:182`, `:191`) | through `PDEDataManager` (`.../simdata/PDEDataManager.java:64,76,90,147,281`) |
| **Desktop, non-spatial results** (`ODEDataManager`) | D1, D2, D3 (`.../simdata/ODEDataManager.java:99,110,123`), D25 (`:207`, shown by `OutputSpeciesResultsPanel.java:294`) | at open |
| **Desktop, VTU viewer** (`VtkManager`) | D23, D24 (`.../simdata/VtkManager.java:21,33`) | Chombo, MovingBoundary, COMSOL |
| **Desktop field viewer** (`FieldViewerServer`) | D2 at `/info` and **on every route that takes a time** (`vcell-client/.../viz/FieldViewerServer.java:564,757,2286`); D1 once per dataset, with an empty `OutputContext`, not kept while empty (`:2259-2268`); D14 (`:650`); D23 for VTU (`:193`) | |
| **Exporters, server side** | D1, D2 in-process (`N5Exporter.java:77,207`, `ASCIIExporter.java:523,671`, `RasterExporter.java:295`, …) | not over RPC |
| **v0 `/simdata/{id}`** (public) | D19, job 0 | crawled (#1967) |
| **pyvcell** | **none**: it has no way to read a remote dataset's metadata, so `export_n5` **guesses** the output times from the simulation's settings and refuses runs that keep every N steps (`pyvcell/vcml/vcml_remote.py:296-305`), guesses the variables from the species mappings (`:307-312`), and always asks for job 0 (`:322`) | |
| **webapp-ng** | none (no reference to simulation data outside the generated client) | |

- The desktop facade is `LocalDataSetControllerMessaging` (`vcell-apiclient/.../messaging/LocalDataSetControllerMessaging.java`):
  every method here is an RPC pass-through (`:107,125,146,327,427,488,504,518`); its field-data methods already
  call v1 (`:58-99`). It holds the `VCellApiClient` (`:52-55`).
- `VCDataManager` adds no cache; it retries once on a transport failure (`.../simdata/VCDataManager.java:117-212`).
- `getFunctions` (D3) is not in the guest allowlist, so a guest today cannot see the functions of a public
  run's results.

### 1.4 Measurements (2026-11-28, repository fixtures)

A small harness called `DataSetControllerImpl` directly on the fixtures, with an empty `OutputContext` and the
data service's cache settings, and serialized the replies the way RPC does
(`CompressionUtils.toCompressedSerialized`). "JSON" is the §2.2 `DatasetInfo` for the same dataset.

| Fixture (format) | times | variables (of which functions) | 3 calls warm, server | RPC: 4 replies, deflated | JSON `info`, plain / gzip |
|---|---|---|---|---|---|
| `fv/597714292` (finite volume) | 5 | 13 (8) | 1.6 ms | 2,305 B | 2,458 B / 539 B |
| `fv/956955326` (finite volume, 3D membrane) | 6 | 15 (9) | 2.4 ms | 2,296 B | 3,122 B / 567 B |
| `fv/1000` (finite volume + particles) | 5 | 9 (4) | 1.1 ms | 1,858 B | 1,628 B / 433 B |
| `chombo/104116603` | 3 | 19 (12) | 2.5 ms | 2,289 B | 3,538 B / 574 B |
| `mb/1737498523` (moving boundary) | 3 | 13 (12) | 2.4 ms | 2,064 B | 2,950 B / 505 B |
| `langevin/batch/303404574` (non-spatial) | 101 | 37 (0) | 1.2 ms | 1,647 B | 8,033 B / 1,226 B |

- **Metadata is small and cheap once cached.** One gzipped `info` response is a quarter to a half of the four
  deflated RPC replies it replaces, and the server work is about 2 ms warm. What costs today is the transport:
  four round trips, each through the api pod, a JMS session, a temporary queue and the data service.
- **Times dominate the JSON** for long runs (the 101-time non-spatial fixture is 8 KB; most digits are times
  such as `0.30000000000000004`). Output is capped at 1,000 saved times by default
  (`DefaultOutputTimeSpec.DEFAULT_KEEP_AT_MOST`, `solver/DefaultOutputTimeSpec.java:22`), about 20 KB of JSON,
  5-8 KB gzipped; users can raise the cap. The largest real counts are to be measured on dev (§6.4).
- The first call on a fresh JVM took 40-110 ms (class loading and the first `.log` parse); not representative
  of a warm server.
- No fixture has NFSim `.species` output, and the parameter-scan fixture (`SimID_284673710_{0,1,2}_.ida`) has
  no `.log`, so neither could be measured. §8 step 1 adds both.

### 1.5 What vcell-rest and the deployment have today

- **vcell-rest already reads simulation storage in-process**, twice, both with **no cache** (`null`
  `Cachetable`): the exporter's `ExportRequestListenerMQ.init` (`vcell-rest/.../activemq/ExportRequestListenerMQ.java:77-82`)
  and `FieldDataService` (`vcell-rest/.../services/FieldDataService.java:49-56`), which also **writes** field
  data under `/simdata`.
- **The rest deployment already mounts `/simdata` and `/simdata_secondary`** (vcell-fluxcd
  `kustomize/base/rest.yaml:59,62`), with `VCELL_PRIMARYSIMDATADIR_INTERNAL` / `VCELL_SECONDARYSIMDATADIR_INTERNAL`
  set (`kustomize/config/prod/rest.env:83-84`). Memory limit 1000 Mi (`rest.yaml:34`). The `data` deployment has
  8000 Mi (`data.yaml:39`) and also mounts the archive share at `/share/apps/vcell12/users` (`data.yaml:70-72`),
  which no data reader uses since the Amplistor fallback was removed (`d37d30a892`; the property
  `vcell.simdatadir.archive.internal` is declared, `PropertyLoader.java:83`, and read by no data code).
- **Build-time switching today.** `vcell.exporter` (`application.properties:219`) selects beans with
  `@IfBuildProperty` in three classes (`ExportRequestListenerMQ.java:40,60`, `ExportStatusListener.java:22`,
  `ServerExportEventController.java:30,59`), and CI builds two images from the same module
  (`.github/workflows/CI-full.yml:125,131`).
- **vcell-rest has no health checks**: no `quarkus-smallrye-health` dependency (`vcell-rest/pom.xml`), and no
  probes on the rest or export deployments (`rest.yaml`, `export.yaml`). It has no fault-tolerance library
  either.
- **`AccessPolicy` exists** (style §10.2; #2315, `vcell-server/src/main/java/org/vcell/access/AccessPolicy.java`).
  This design uses `AccessPolicy.canReadResults` (§2.8). Its indexes on `vc_biomodelsim(simRef)`,
  `vc_mathmodelsim(simRef)` and `vc_simulation(parentSimRef)` were checked 2026-12-01: prod already had equivalents,
  nothing created (`database-design-patterns.md` DDL log, "AccessPolicy indexes"; #2332).
- **Ingress** routes `/api/v1/export` → `export`, `/api/v1/` → `rest`, `/api/v0/` → `api`
  (`kustomize/overlays/{dev,stage,prod}/vcell-ingress.yaml`), and `/api/v2/` → `rest` on dev and stage
  (vcell-fluxcd #71).

---

## 2. Proposed v2 resources

All paths are in the **data** area (`/api/v2/data/…`, D-22). DTOs go in a new sub-package
`org.vcell.api.dto.data`, mappers in `org.vcell.api.mapping.data`. Tag: **Simulation data** (style §5.1).

### 2.1 Endpoints

| # | Method and path | operationId | Success | Replaces |
|---|---|---|---|---|
| 1 | `GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info` | `getDatasetInfo` | `200` `DatasetInfo`, `ETag`; `304` on `If-None-Match` | D1, D2, D3, D14, D24; D19 and the existence part of D25 |
| 2 | `GET /api/v2/data/field-data/{fieldDataId}/info` | `getFieldDataInfo` | `200` `DatasetInfo` | D1, D2 on an `ExternalDataIdentifier` (`FieldDataWindowManager`) |

Notes:

- **One resource for a dataset's metadata (DM-1).** D1, D2, D3, D14 and D24 describe the same dataset, are read
  together when a viewer opens it (§1.3), and cost about 2 ms together on a warm server (§1.4). This is the
  dataset's own representation, not an aggregate view of several resources (style §1.3), so it needs no
  per-part endpoints beside it.
- **`{simulationId}` may be the requested simulation or the one that holds its data** (DM-3, open question
  Q-1): the desktop only has the second (§1.2).
- **Not added, on purpose:**
  - **No `OutputContext` parameter.** `info` lists the functions stored with the results; the desktop adds its
    own unsaved output functions on its side (§2.6, D-9).
  - **D23 (VTU variable lists)** is computed from the mesh (finite volume) or the t=0 Chombo dataset, and its
    extra fields (`bMeshVariable`, CellData/PointData) are properties of the VTU mesh representation. It moves
    with the **Mesh / grid** group, where D-7 decides that representation (DM-5). The desktop keeps RPC for D23
    until then.
  - **D25's content** (molecular configurations) is result data, in the **Bulk results** group; `info` says
    whether it exists (DM-6).
  - **Spatial extent** (`dimension`, `origin`, `extent`, which the time-series plan's `DatasetInfo` sketch has)
    needs the mesh; it is added to `DatasetInfo` by the Mesh group, additively (style §6.1).
  - **A dataset listing** (`GET …/simulations/{id}/jobs`): job indexes come from the simulation's scan count
    (core) and from run status (Phase 5 #2/#4).
  - **A separate `times` resource:** a live run's times change with every saved step, and `info` revalidates
    with `If-None-Match` (§4), so polling `info` costs one stat when nothing changed.
  - **Merged (comparison) datasets** are not a URL resource (D-2). The desktop keeps RPC for `MergedDataInfo`
    (DM-16).
  - **FEniCSx bundles** carry their own manifest (D9/D12). Where their metadata lives depended on the field
    viewer option (plan §7.2), question Q-2, decided 2026-12-01: `info` describes them (hosted viewer design HV-6).
- **The simulation resource (core) links to its results** (D-22, "areas link to each other") when the core
  simulation resource is designed; nothing in core needs to change for this group.

### 2.2 Records (names checked against `tools/openapi.yaml`; none is a v1 schema name)

The v1 spec already has `DataIdentifier`, `Domain`, `VariableType`, `VariableDomain`, `FunctionCategory`,
`Extent`, `Origin` and `AnnotatedFunctionDTO`, so none of those names is used.

```java
// org.vcell.api.dto.data
record DatasetInfo(
        String simulationId,          // as in the request
        int jobIndex,
        String dataSimulationId,      // the simulation whose stored results answer (§2.7 step 5): its same-owner parent if never started, else itself
        String resultsVersion,        // opaque; also the ETag (§4.2)
        boolean resultsFinal,         // the job has ended; the results change only if the simulation is re-run
        ResultsFormat format,
        List<Double> times,           // saved times, ascending; always finite
        List<DatasetVariable> variables,
        DatasetOutputs outputs)

record DatasetVariable(
        String name, String displayName,
        VariableKind kind,
        String domain,                // subdomain or membrane name; null for non-spatial
        boolean function,
        boolean hidden,               // internal names (zzz_IF_…), hidden by today's viewers
        String expression,            // functions only, VCell infix
        FunctionOrigin functionOrigin,// functions only
        String error)                 // functions only: the stored error text, else null

record DatasetOutputs(boolean particles, boolean nfsimMolecularConfigurations)

enum ResultsFormat { FINITE_VOLUME, CHOMBO, MOVING_BOUNDARY, COMSOL, NONSPATIAL, UNKNOWN }
enum VariableKind { VOLUME, MEMBRANE, CONTOUR, VOLUME_REGION, MEMBRANE_REGION, CONTOUR_REGION,
                    NONSPATIAL, POINT, POSTPROCESSING, UNDETERMINED, UNKNOWN }
enum FunctionOrigin { PREDEFINED, LEGACY_USER_DEFINED, OUTPUT_FUNCTION, POST_PROCESSING, UNKNOWN }
```

- Wire values of the enums are lowercase kebab-case (`volume-region`), like Phase 5's.
- **`UNKNOWN` is the tolerance constant** (style §2.2 rule 1) and never sent. The domain's own
  `VariableType.UNKNOWN`, which the server does send (functions whose type could not be determined), is
  `UNDETERMINED`.
- **No units.** Results files do not store units; `VariableType` carries only defaults per kind
  (`math/VariableType.java:66-75`). Units can be added later from the model.
- **`format` values.** `finite-volume` (VCell's finite volume solvers, and field data), `chombo`, `moving-boundary`,
  `comsol`, and `nonspatial` for every result with no mesh: ODE, IDA, non-spatial stochastic, Langevin batch, and
  **NFSim (rule-based)**. _Decided 2026-12-03 (lead architect): NFSim results are `nonspatial`. `SimulationData` does not report them as ODE data (its `NFSimData` log sets
  `isRulesData`, not `isODEData`), so until then they read as `finite-volume` with no spatial fields (field-values
  design step 5, #2407). The server now also recognises an `NFSimData` `.log` (`SimulationStorage.read`); an NFSim
  dataset's `outputs.nfsimMolecularConfigurations` is unchanged, its mesh endpoints answer `404` as for ODE results,
  and its field reads `400 not-spatial`. The `resultsVersion` representation became `dataset-info/3`, so a cached
  `finite-volume` answer is not revalidated._ (It is `dataset-info/4` since the non-spatial results design §3.4:
  `ResolvedDataset.REPRESENTATION_VERSION`.)
- **Field data** (#2) answers the same record with `format` `FINITE_VOLUME`, `resultsFinal` true, `simulationId`
  and `jobIndex` naming the field data (`fieldDataId`, 0). A dedicated record is not worth a second schema.
  _Decided 2026-12-04 (lead architect, option (a) on #2434; this said "and no functions"):_ field data lists the
  **functions stored with it**, as a simulation's results do and as RPC D1/D3 list them on an `ExternalDataIdentifier`:
  field data copied from a simulation's results (`fieldDataCopySim`, which copies the `.functions` file) lists the
  copied functions, and `GET …/field-data/{fieldDataId}/field-values` evaluates them as any stored function, `vcField`
  included; field data made from an image (`fieldDataAdd`, whose `.functions` holds no function) lists none. There is
  still no `POST …/field-values/query` under field data.
- Measured size: 1.6-8 KB plain, 0.4-1.2 KB gzipped on the fixtures (§1.4).

### 2.3 From each RPC call to the v2 resource

| RPC | v2 | Mapping on the desktop (same `vcell-api-mapping` class on both ends, style §2.1) |
|---|---|---|
| D1 `getDataIdentifiers(oc, id)` | `info.variables` | `DataIdentifier(name, displayName, VariableType, Domain, function)` per entry, in server order; then the `OutputContext` functions appended as SD:1353-1369 does (§2.6) |
| D2 `getDataSetTimes(id)` | `info.times` | `double[]` |
| D3 `getFunctions(oc, id)` | `info.variables` where `function` | `AnnotatedFunction(name, Expression, domain, error, VariableType, FunctionCategory)`; then the `OutputContext` functions |
| D14 `getParticleDataExists(id)` | `info.outputs.particles` | `boolean` |
| D19 `getDataSetMetadata(id)` | `info.variables` names | no desktop caller; not switched. The v0 handler keeps calling RPC until Phase 8 |
| D23 `getVtuVarInfos` | — | Mesh group (DM-5) |
| D24 `getVtuTimes(id)` | `info.times` | the server fills `times` from the VTU source for COMSOL and from D2 otherwise, exactly the DataServerImpl:484-492 rule |
| D25 `getNFSimMolecularConfigurations` | existence: `info.outputs.nfsimMolecularConfigurations` | content: Bulk results group |

### 2.4 Status codes and problem types

New catalogue entry (`org.vcell.api.dto.problem.ProblemType`; additive, style §9.3):

| Slug | Status | When |
|---|---|---|
| `no-results` | 404 | the simulation and job index exist and the caller can read them, but there are no results for that job: it never ran, or wrote nothing yet (§2.7 step 5). Distinct from `not-found` so a client can tell "no such simulation" from "not run yet". Also (2026-12-10) a run that is not done whose HDF5 results file cannot be parsed yet (a moving boundary or Chombo solver still writing it over NFS: no HDF5 signature yet, or metadata mid-write), on every data read (`ResultsInProgress`); a run that has ended keeps the `500` |

Existing types used:

- `validation-failed` 400: `jobIndex` negative or not an integer, `simulationId` / `fieldDataId` not a key
  (code `invalid-id`).
- `not-authenticated` 401: an **invalid or expired** token, refused before routing
  (`AuthenticationFailureProblems`), even though the endpoint admits anonymous callers; and, when anonymous reads
  are switched off (`vcell.api.data.anonymous=false`), an anonymous caller or a login with no linked VCell account,
  with `WWW-Authenticate: Bearer` (§2.5).
- `not-found` 404: no such simulation or field data, not readable by the caller (style §10.3: not visible is
  404), or `jobIndex` ≥ the simulation's scan count.
- `service-unavailable` 503 with `Retry-After`: simulation storage did not answer in time, or the data area's
  storage workers are all busy (§3.3). **The first v2 use of 503:** the pilot's rule was "no 503 until a failure
  can be told to be transient", and a storage stall is transient by construction (DM-9).
- `internal-error` 500.

Not used: `403` (a dataset is read-only; nothing is visible-but-forbidden), `413` (§1.4: no dataset is near any
limit; DM-21).

### 2.5 Access matrix

Resolution of the caller: an optional user. A login with no linked VCell account reads as anonymous (DM-15);
the endpoint never answers `account-not-linked`. "Reach" is style §10.4: the caller can read at least one
document version (BioModel or MathModel) that links the simulation.

| Endpoint | Anonymous | Unlinked login | Owner | Group member (via a linking document shared with them) | Other user, a public version links the simulation | Other user, a public version links a simulation that **inherits** these results (path names the parent, DM-3) | Other user, not reachable | Owner, simulation linked by no document | Admin (not owner) |
|---|---|---|---|---|---|---|---|---|---|
| 1 dataset info | 200 if public, else 404 | as anonymous | **200** | 200 | 200 | 200 (DM-3) | 404 | 200 | 200 (DM-14) |
| 2 field-data info | 404 | 404 | **200** | 404 | 404 | — | 404 | — | 200 |

- **Access is decided on the path's simulation; the data may come from its parent** (style §10.4).
- **Field data is owner-only.** Style §10.3 says "owner, and those it is shared with", but field data has no
  sharing in storage (`vc_externaldata` has an owner and no privacy column,
  `vcell-server/.../modeldb/ExternalDataTable.java:35-37`). Field data a public model uses is read by its
  simulations' solvers, not by readers of the model. The style guide's row is corrected (DM-17).
- **Anonymous reads of public datasets are allowed** (DM-22, decided by the lead architect 2026-12-01). The runtime
  setting `vcell.api.data.anonymous` is **on by default**; a private dataset stays `404` for anonymous callers whatever
  its value. A deployment may turn it off (`VCELL_API_DATA_ANONYMOUS=false`): anonymous callers **and logins with no
  linked VCell account** (anonymous here, DM-15) then get `401 not-authenticated` with `WWW-Authenticate: Bearer`,
  before the path is validated or storage is touched. For the unlinked login that `401` is not a token problem: signing
  in again gives the same answer, so **clients must not loop on a token refresh** after it (step 8b's desktop facade,
  pyvcell). The pod logs the switch's value once at startup. **Production keeps it off until D-20's rate limits
  exist** (lead architect, 2026-12-01; plan §9: "D-20 before any public data endpoint ships"); dev and stage use the
  default (on). So **vcell-fluxcd's prod configuration must set `VCELL_API_DATA_ANONYMOUS=false` before any prod release
  carries this endpoint**; step 6 changes no vcell-fluxcd setting.

### 2.6 Functions (D-9)

- **`info` lists the functions stored with the results**: the `.functions` file the solver wrote at run time
  (predefined and output functions), plus legacy user-defined functions from job 0's file (SD:1392-1426). This
  is the only per-dataset truth: a simulation linked from several document versions has no single "saved
  output functions" in the database, but it has one `.functions` file per job.
- **No expressions on `GET`** (D-9: unsaved expressions only in a `POST` form, which a metadata read does not
  need).
- **The desktop adds its own functions.** Its `OutputContext` holds the output functions of the document it has
  open, some defined after the run. The facade appends them to the mapped `DataIdentifier[]` and
  `AnnotatedFunction[]` with the same duplicate-name check SD:292-312 applies (a name clash is an error, as
  today). Their domain and type are already set by the client. The equivalence test (§6.2) runs the same
  `OutputContext` both ways.

### 2.7 From the URL to the files

Each step answers before the next, so the cheap checks protect storage (the #1967 lesson: of 907 simulations
crawlers asked v0 `/simdata` for in 30 days, 904 had no data, `RestDatabaseService.java:271-281`).

1. **Validate** the path parameters (400).
2. **Load the simulation row** (key, owner, scan count). Missing → 404. Cached (§4.1).
3. **Authorize** with `AccessPolicy.canReadResults(caller, simulationKey)` (§2.8). Not readable → 404.
4. **Check the job index** against the scan count → 404.
5. **Resolve the data simulation** with `DataSimulationDbDriver` (run-control design §2.9: the same-owner parent of
   a never-started child, else the simulation itself; not cached, because the answer changes when the child is
   started). The named simulation's owner names the directory. Read the **latest job row** of (data simulation, job index) from `vc_simulationjob`: no row, or `hasData` not set →
   `404 no-results`, **without touching storage** (DM-7).
6. **Read the metadata** from storage, through the data area's bounded worker pool with a timeout (§3.3), using
   `DataSetControllerImpl` with a `Cachetable` (§4.1).
7. **Build `DatasetInfo`** and its `resultsVersion` (§4.2); answer `304` when it equals `If-None-Match`.

- **Whose directory.** The named simulation's owner. Because a cross-owner parent is not followed (step 5), it is
  also the data simulation's owner. Today the client pairs the parent's key with the requested simulation's owner
  (§1.2), which for a cross-owner child reads an empty directory. (Read from code.)

### 2.8 `AccessPolicy.canReadResults`

Style §10.2's shared policy, merged in #2315 (`vcell-server/src/main/java/org/vcell/access/AccessPolicy.java`); this
design uses `canReadResults` as merged. vcell-server is a library both areas use (D-22 condition 2: the data area
never calls core to decide access). v2 data-area reads and exports apply style §10.4 reachability through
`AccessPolicy.canReadResults`. In outline, one query for BioModels and MathModels:

```sql
SELECT 1 FROM vc_biomodelsim l JOIN vc_biomodel d ON d.id = l.biomodelRef
 WHERE l.simRef IN (:simKey, <children>) AND (d.ownerRef = :caller OR d.privacy = 0
       OR d.privacy IN (SELECT groupid FROM vc_group WHERE userRef = :caller))
UNION ALL
SELECT 1 FROM vc_mathmodelsim l JOIN vc_mathmodel d ON d.id = l.mathmodelRef
 WHERE … the same …
FETCH FIRST 1 ROWS ONLY
```

- `privacy = 0` is `GroupAccess.GROUPACCESS_ALL`; other values name a group (`docs/database-design-patterns.md`,
  "Privacy (GroupAccess)"). Anonymous callers match only `privacy = 0`.
- `<children>` is DM-3: the simulations whose `parentSimRef` is `:simKey` **and whose owner is the parent's
  owner**. Results are stored under the owner, so a child with another owner has no usable data under the parent
  and does not count toward it (decided by the lead architect 2026-11-30, review round 4; `AccessPolicy` already
  joins the parent row to check it). Without DM-3, `l.simRef = :simKey`.
- **A simulation linked by no document**: owner and admins only (style §10.4).
- **Indexes.** `vc_biomodelsim(simRef)`, `vc_mathmodelsim(simRef)` and `vc_simulation(parentSimRef)`, per
  `docs/database-design-patterns.md`'s shared-database DDL log ("AccessPolicy indexes"): checked 2026-12-01: prod
  already had equivalents, nothing created (DDL log; #2332).
- Decisions are cached per (caller, simulation) for 60 s (§4.1), so revoking a share takes effect within a
  minute.

---

## 3. How the request reaches the data: the area switch (D-22)

### 3.1 In-process reads, in pods that serve the data area

D-22 decided areas served by one image. For the data area there were two ways to reach results:

| Option | For | Against |
|---|---|---|
| **A. Read storage in-process** (`DataSetControllerImpl` in the pod, like the exporter and `FieldDataService` already do, §1.5) | no new channel; one hop; the cache is in the pod that answers; testable with fixtures in `@QuarkusTest` | the pod needs the storage mounts and memory for the cache |
| B. Forward to the `data` service over messaging | reuses the data service's cache | vcell-rest has no JMS client (inv §2.3); the RPC queues are on ActiveMQ Classic, where no new work goes (`docs/MESSAGING.md`); the round trip and serialization this migration removes would stay |

**A (DM-10).** The legacy `data` deployment keeps serving RPC for released clients until telemetry retires it
(plan Phases 7-8); the two read the same files.

### 3.2 The switch

**One setting**, `vcell.api.areas` (environment `VCELL_API_AREAS`), a comma-separated set of `core`, `data`.
Default `core,data` in `application.properties`, so development and the test suite run everything in one
process.

| Mechanism | What it does |
|---|---|
| **Area gate** (one `@PreMatching` JAX-RS filter in `org.vcell.restq.v2`) | maps `/api/v2/data/…` to `data` and every other `/api/v2/…` path to `core`. A request for an area the pod does not serve gets `404` with `type: about:blank` (the same answer Phase 5's P5-10 specifies for a path no resource matches, built with step 6, §8), a `WARN` log line with the area, and a counter, so a misrouted request fails loudly and is visible. `/api/v1` and `/api/v0` paths are not gated |
| **`VCell-Api-Areas` response header** | the gate adds the areas the pod serves (`core,data`) to **every** `/api/v2` response, problems included, so operations can see which pod answered. It is for operations only: clients decide by `GET /api/v2/capabilities` (D-16, #2297; §5.1), whose `areas` `CapabilitiesService` reports from the same `vcell.api.areas` |
| **Data-area beans** | `@ApplicationScoped`, so Quarkus creates them on first use: a core-only pod never builds the `DataSetControllerImpl`, its `Cachetable` or the worker pool. At startup, when `data` is enabled, required settings (the simulation-storage roots) are checked and a missing one fails startup with a clear message (startup check not built; deferred to stage B, §8 step 5) |
| **Background work** | each consumer and scheduler checks its own runtime setting. Data-only pods turn off rest's AMQP consumer `subscriber-opt-status` (`mp.messaging.incoming.subscriber-opt-status.enabled=false`; the `enabled` attribute of SmallRye Reactive Messaging, verified on Quarkus 3.5.2 in §8 step 2) and the core cleanups (`vcell.eventlog.cleanup.every=off`, `vcell.simrunrequest.cleanup.every=off`; both are safe with several replicas, so this only keeps core writes out of data pods). The data area's own jobs (the field write deadline, the saturation check) follow the area: they are skipped on pods that do not serve `data` (`DataAreaNotServed`, stage B), so the scheduler does not build the data store there |
| **Build-time switch** | not used. The exporter's `@IfBuildProperty(vcell.exporter)` stays until the exporter moves to this model (plan §3.5, after this group) |

**Startup tests per production configuration** (D-22 condition 1): `@QuarkusTest` profiles `CoreAreaOnly` and
`DataAreaOnly` each check that the pod starts, serves its own area, answers the other area's paths with the
gate's 404 and header, and (for core) has not created any data-area bean. The normal suite runs both areas
together.

### 3.3 Storage stalls

Simulation storage is NFS, mounted hard. On 2026-11-25/26 one secondary-storage node stopped answering seven
times for 7-25 minutes, and every data-service thread blocked on a `stat` until it recovered (`c74bd5d23f`). A
thread blocked on a hard mount cannot be interrupted. So:

- **Storage is touched only on a dedicated, bounded worker pool** (`vcell.api.data.workers`, default 16), never
  on an event-loop or the shared worker pool, so a stall cannot freeze unrelated requests in the pod.
- **Each read waits at most `vcell.api.data.timeout`** (default 30 s), then answers `503 service-unavailable`
  with `Retry-After: 30`. The worker stays blocked until storage answers; the request does not.
- **When every worker is busy**, a new read answers `503` at once instead of queueing behind the stall.
- `c74bd5d23f` already keeps primary-storage reads off secondary storage, so a secondary stall only affects
  datasets that live there.

### 3.4 Health

`quarkus-smallrye-health` is added to vcell-rest (style §7.4).

| Check | Kind | Area | What it tests |
|---|---|---|---|
| database | readiness, and the `database` group | all | the Agroal data source the application uses (`DatabaseReadinessCheck`; Quarkus' built-in check is off, §8 step 2): validate a connection of the check's own, opened outside the request pool and reopened when not valid, on its own thread, answering within `vcell.health.database-timeout-seconds` (2 s). It never waits on the request pool, so an exhausted pool is UP. A probe still stuck from the last run counts as DOWN without starting another thread |
| simulation storage | readiness | `data` only | a `stat` of the primary root, on its own thread, answering within `vcell.api.data.health-timeout` (2 s). A probe still stuck from the last run counts as DOWN without starting another thread |
| process | liveness | all | the default; **no storage or database check in liveness**, because restarting a pod does not unstick NFS |

When primary storage stalls, data pods go unready and the ingress answers `503` for the data area; core pods
are unaffected. Secondary storage is not probed (its stalls affect only old datasets).

**The Kubernetes readiness probe uses `/q/health/group/database`, not `/q/health/ready`** (approved by the lead
architect). The `database` health group holds the database check alone: not storage, not the broker. While one
rest deployment serves both areas (stage A), `/q/health/ready` includes the storage check, so probing it would take
the core area out of service with storage; `/q/health/live` would not notice a dead database. `/q/health/ready` is
unchanged and still reports both checks. After the split (stage B) a data-only deployment may probe
`/q/health/ready`.

### 3.5 Deployment (vcell-fluxcd implications; this PR changes nothing there)

| Setting | Default | Core pods | Data pods |
|---|---|---|---|
| `vcell.api.areas` (`VCELL_API_AREAS`) | `core,data` | `core` | `data` |
| `vcell.primarySimdatadir.internal` (`VCELL_PRIMARYSIMDATADIR_INTERNAL`) | required when `data` is served | — | `/simdata` |
| `vcell.secondarySimdatadir.internal` (`VCELL_SECONDARYSIMDATADIR_INTERNAL`) | the primary | — | `/simdata_secondary` |
| `vcell.api.data.cacheBytes` (`VCELL_API_DATA_CACHEBYTES`; not `vcell.simdataCacheSize`, §8 step 5) | 500,000 (250 datasets at the `Cachetable`'s 2,000 B each) | — | sized to the pod's memory (DM-19) |
| `vcell.api.data.info-cache-bytes` (the `DatasetInfo` cache, §4.1) | 16,000,000 | — | tuned on dev |
| `vcell.api.data.workers` / `.secondary-workers` / `.timeout` / `.health-timeout` | 16 / 4 / 30 s / 2 s | — | tuned on dev |
| `vcell.api.data.saturation-warn` (`WARN` when every worker has been busy this long) | 60 s | — | tuned on dev |
| `vcell.api.data.anonymous-workers` / `.anonymous-inflight-bytes` (anonymous shares, [D-20](api-v2-anonymous-limits-design.md) §3.3, §4.2, D20-6) | 4 / 96 MB | — | re-sized from field values step 1's dev counts and `rest-data`'s pod size |
| `vcell.api.data.anonymous-queue-wait` / `.anonymous-queue-max` (an anonymous read waits for the worker share instead of a `503` at once; D-20 §4.1.2, §4.2, amended 2026-12-04) | 10 s / 50 | — | the defaults |
| `vcell.api.data.anonymous` (`VCELL_API_DATA_ANONYMOUS`) | `true` (dev, stage) | — | prod: `false` until D-20's rate limits exist, set in vcell-fluxcd's prod config before any prod release carries the endpoint (DM-22) |
| `mp.messaging.incoming.subscriber-opt-status.enabled` | `true` | `true` | `false` |
| `vcell.eventlog.cleanup.every`, `vcell.simrunrequest.cleanup.every` | `15m`, `1h` | as default | `off` |
| `vcell.api.site-areas` (`VCELL_API_SITE_AREAS`; what `GET /api/v2/capabilities` reports; #2423, chosen by the lead architect 2026-12-03 for stage B) | the pod's `vcell.api.areas` | `core,data` | `core,data` (or unset) |

**Two stages** (DM-18):

1. **Stage A: one deployment, both areas.** `rest` runs with the default `core,data`. It already mounts both
   storage roots and has the storage settings (§1.5); the ingress already sends `/api/v2/` to it. So the first
   data endpoint needs **no vcell-fluxcd change** on dev and stage, beyond the memory limit (1000 Mi today) being
   checked against the cache size. Prod needs the `/api/v2/` route with the release that ships v2 (plan Phase 2
   status).
2. **Stage B: split.** A second deployment of the **same `vcell-rest` image** (for example `rest-data`) with
   `VCELL_API_AREAS=data`, the two storage mounts **read-only**, the database secret (the access policy and job
   rows are read from the database), its own memory and replica count, the readiness probe of §3.4, and an
   ingress rule `/api/v2/data/` → `rest-data` (ingress-nginx prefers the longer prefix over `/api/v2/`).
   `rest` gets `VCELL_API_AREAS=core`. The plan already judges this first split justified (D-22 condition 3);
   its timing follows the per-route telemetry (style §7.1) from stage A.

- **"Core pods do not mount `/simdata`"** (D-22) is reached only when v1's field-data endpoints leave core:
  `FieldDataService` writes under `/simdata` from the core pod today (§1.5). Either an ingress rule sends
  `/api/v1/fieldData` to the data pods (as `/api/v1/export` goes to `export`), or core keeps the mounts until
  v2 field data is ported. Until then the core pods keep them, read-write.
- **The CI check of D-22** (ingress prefixes against the spec's areas) compares the overlays'
  `/api/v2/…` rules with the set of first path segments after `/api/v2/` in `tools/openapi.yaml`; it runs in
  vcell-fluxcd's CI against the spec of the image tag each overlay deploys.
- The data deployment's unused archive mount (§1.5) is not copied to `rest-data`.

---

## 4. Caching

### 4.1 Server

| Cache | Key | Bound | Invalidation |
|---|---|---|---|
| `SimulationData` (the existing `Cachetable`) | data identifier | `vcell.api.data.cacheBytes` (§3.5), 20-minute expiry, as the data service | `.log` change re-read (SD:1433-1438) |
| `DatasetInfo` | named simulation and `resultsVersion` | 16 MB by weight (`vcell.api.data.info-cache-bytes`; §8 step 5) | the key changes when the results do |
| simulation row (key → owner, scan count) | simulation key | 10,000 entries, 10 minutes | rows are immutable except deletion; a deleted simulation answers 404 within 10 minutes |
| access decision | (caller, simulation) | 10,000 entries, 60 s | time only |

- The data simulation (§2.7 step 5) is not cached: it changes when a never-started child is started.
- The `DatasetInfo` cache keeps non-spatial datasets from re-parsing their whole data file on every read
  (§1.1, D2).
- **Each `SimulationData` holds its mesh**, while the `Cachetable` counts it as 2,000 bytes (§1.1). A data pod
  with 1-2 GiB cannot hold 5,000 membrane-rich meshes. The data pods start with a smaller budget (DM-19) and a
  measured heap; a weigher that counts real sizes is left to the Field values group, where the cached arrays
  get large.

### 4.2 HTTP

- **`resultsVersion`** is a hash of: data simulation key, job index, the latest job row's task id, the
  length and modification time of `.log` and `.functions`, and a representation version constant (so a server
  upgrade that changes the JSON changes it too). It is the response's strong `ETag`.
- **`Cache-Control: private, no-cache`** on every response (DM-13): any cache may keep the response but must
  revalidate, and revalidation runs the access check, so an unshared or unpublished model stops being served
  within `AccessPolicy`'s 60 s decision cache (per caller and simulation), not instantly. A matching `If-None-Match` answers `304` after the database steps and one `stat`, without reading
  `.functions`.
- `resultsFinal` tells clients that a result will not change unless re-run; it is not used to extend caching
  while access can change.

### 4.3 Clients

The desktop facade keeps the last `DatasetInfo` per dataset with its `ETag` and revalidates. The four RPC calls
a viewer makes at open become one request, and each later `getDataSetTimes` during a live run is one
revalidation (§5.1).

---

## 5. Migration

### 5.1 Desktop (D-24)

**The facade.** `LocalDataSetControllerMessaging` (vcell-apiclient) already holds the `VCellApiClient`. Its
D1, D2, D3, D14 and D24 methods call `getDatasetInfo` for `VCSimulationDataIdentifier`s, map the result with
`vcell-api-mapping` (§2.3), and keep the RPC proxy as fallback (removed in Phase 6; _superseded 2026-12-02, plan
D-25: no fallback_). D19, D23 and D25 stay on
RPC. `MergedDataInfo` identifiers stay on RPC (DM-16); `ExternalDataIdentifier`s move to #2 when it ships. The
`VCSimulationDataIdentifier` carries the authoritative key (§1.2), which DM-3 accepts.

> **Superseded in part, 2026-12-02 (plan D-25, the lead architect): the desktop has no RPC fallback.** It never
> retries a failed v2 call over RPC (not on transport errors, `5xx` or `401`, in any session, signed in or not), and
> it no longer reads `GET /api/v2/capabilities` to choose between v2 and RPC: it uses v2 for every method that has a
> v2 endpoint. RPC stays only for what has none (D19, D23, D25, merged datasets), as its only path. Desktop
> installers ship in lockstep with the server version. Items 1, 3 and 5 and "Compatibility" below are superseded
> where they choose or fall back to RPC; items 2 and 4 stand. Step 7 (§8) is not built, so it is built to D-25.
> pyvcell keeps its capability check (§5.2).

_As built in step 7 (#2428, with field-values step 9; the facade and its defaults are recorded there, §6.1):_
`SimulationDataV2Facade` answers D1, D2, D3, D14 and D24 of a `VCSimulationDataIdentifier` from #1 with no RPC
fallback and no capability check. For spatial results only (finite volume, Chombo, moving boundary: RPC reads no
`OutputContext` for ODE, NFSim or Langevin results, as #2343's recordings show; corrected in #2428's review), the
`OutputContext` functions are appended to D1 and D3 with
`SimulationData.readFunctions`' refusals in its order: a name of a stored function or of an earlier one ("already
defined"), of a variable ("identifier exists with same name"), or an expression using its own name; D1 then fails
with that message, D3 answers the functions added before it (RPC's D3 logs the refusal). Not repeated: binding the
expressions (`bindExpression`), which RPC's D1 also checks; the server checks them when a field of the function is
read (#8). **Default taken:** the last `DatasetInfo` of each dataset (64) is kept with its `ETag` and answers these
calls for 1 s; after that each call revalidates it, so a viewer opening a dataset makes one request and each
`getDataSetTimes` of a live run one revalidation (§4.3). A `404` is final (`not-found` an `ObjectNotFoundException`,
`no-results` a `DataAccessException`); every other failure is a `DataAccessException`; a `401` is not retried. D19, D23
and D25 and merged datasets stay on RPC. A session not signed in reads public
datasets' info anonymously.

_As built in step 8's desktop part (#2439, with field-values step 10; FM §6.1 and §9 row 10):_ D1, D2, D3, D14 and D24
of an `ExternalDataIdentifier` (exact class) come from #2 `GET /api/v2/data/field-data/{id}/info`, with the same rules:
no RPC fallback and no capability check (D-25), the `OutputContext` functions appended to D1 and D3 as for spatial
results (RPC appends them to field data too), the description cached and revalidated as a simulation's (1 s, its own
cache entry: the dataset key carries the kind). A copy of a simulation's results lists the functions copied with it
(decided 2026-12-04, option (a)), so D1 and D3 match RPC's; image field data lists none. Access is the server's (DM-17:
owner and admins); anyone else's field data is a final `404` (`ObjectNotFoundException`), never repeated over RPC.
**Defaults taken:** D14 is `info.outputs.particles` (false for field data) and D24 is `info.times`, both what RPC
answers for field data.

**How the desktop decides v2 or RPC.** The pilot's rule cannot be reused: an unknown v2 route answers `404
not-found` on the pilot's servers (`ProblemMapper.forStatus`, `vcell-api-mapping/.../ProblemMapper.java:37-52`),
the same problem as "no such dataset", and there is no id-free endpoint to probe.

1. _Superseded 2026-12-02 (D-25): no capability check; the desktop uses v2._ **Once per session, the capabilities endpoint decides** (DM-12). D-16 was decided on 2026-11-30 (plan
   §3.0): one `GET /api/v2/capabilities`, built before the first desktop step that needs it. The desktop
   reads it once per session. If it lists the `data` area and the feature group `data.dataset-info` (added
   by §8 step 6), the session uses v2 for these methods. Any other answer (an older server, an ingress without the route, a pilot-era
   server) switches the session to RPC. The `VCell-Api-Areas` response header (§3.2) stays for
   operations, but the desktop no longer decides by it.
2. **A 404 from the data area is final.** `not-found` and `no-results` map to the `DataAccessException` the
   viewers already handle for missing data (`no-results` since 2026-12-10 as its subclass
   `ResultsNotAvailableYetException`, with the server's detail alone, which the desktop shows as a notice). The facade never repeats a read over RPC that the v2 access policy
   refused, so both paths give one answer for the same caller.
3. _Superseded 2026-12-02 (D-25): no per-call fallback; these failures are reported._ **Other failures fall back per call** (reads are safe and repeatable; the pilot's rule): transport errors,
   `5xx`, `503`. `400` is reported, never retried over RPC.
4. **`ETag` revalidation** as §4.3; `getDataSetTimes` on a live run sends `If-None-Match`.
5. _Amended 2026-12-02 (D-25): the guest's `401` is reported, never retried over RPC._ **Guests.** A desktop guest calls v2 without a token (the pilot: "a guest without a token gets 401" for an
   authenticated endpoint, `LocalUserMetaDbServerMessaging.java:1002-1004`), so it reads public datasets
   anonymously, and now also sees their functions (D3 is not in today's guest allowlist). Where
   `vcell.api.data.anonymous` is turned off (§2.5; production until D-20) it gets `401` and falls back per call, as the pilot's guest
   does. A signed-in login with no linked VCell account gets the same `401`; the facade must not retry it after a
   token refresh.

**Compatibility.** A new desktop against an older server finds no `GET /api/v2/capabilities`, or one that
lacks the `data` area or `data.dataset-info`, and uses RPC as today. (_Superseded 2026-12-02, D-25: a desktop is never
deployed against a server older than its own version; lockstep, `RELEASING.md`._) An old desktop
against a new server keeps using RPC, which keeps working (plan §6). The RPC handlers stay until telemetry by
client version shows no calls (D-24, Phase 7).

### 5.2 pyvcell

pyvcell is generated from its own trimmed spec (`scripts/openapi.yaml`). In its repository:

1. Add `getDatasetInfo` to the spec and regenerate (the Python client's `Float64` handling is irrelevant here:
   `times` are always finite numbers).
2. A `get_dataset_info(simulation, job_index=0)` returning times and variables.
3. `export_n5` uses it: the real saved times replace the guess, so runs that keep every N steps can be
   exported (`vcml_remote.py:296-305`); the variable list comes from the dataset, not the species mappings
   (`:307-312`); and the job index becomes a parameter, so parameter scans can be exported (`:322`).
4. Fallback: against a server whose `GET /api/v2/capabilities` is missing or lacks the `data` area and
   `data.dataset-info` (§5.1), today's behaviour.

### 5.3 Other consumers

- **Field viewer** (desktop, loopback): unchanged; it reads through `VCDataManager`, so it gets v2 through the
  facade. A hosted viewer (plan §7) would call #1 directly.
- **v0 `/simdata/{id}`**: unchanged until Phase 8 (it is crawled; redirecting it is the public-URL decision of
  plan §10 item 7).
- **webapp-ng**: no use today; the regenerated TypeScript client includes #1 for later.

---

## 6. Test plan (style §3)

### 6.1 Every endpoint (§3.1)

- **Generated-client test** of #1 and #2.
- **Access-matrix test** per endpoint, parameterized by §2.5's rows, with fixtures in the test database: an
  owner's private BioModel and MathModel; one shared with a group member; a public version and a later private
  version linking the same simulation; a public version linking a child whose `parentSimRef` is a simulation
  linked only from a private version (DM-3), and the same with a child of another owner (does not count); a simulation linked by no document; users with and without the
  `admins` special claim; an unlinked login; `vcell.api.data.anonymous=false` as a separate profile. Results files
  come from the fixtures in `vcell-rest/src/test/resources/simdata/` (one already exists, used by the export
  tests). Each row is checked once against a deliberately broken implementation (the pilot's practice).
- **Error cases.** 400 (`invalid-id`, negative `jobIndex`); 404 `not-found` (unknown simulation, unreachable,
  `jobIndex` ≥ scan count) and `no-results` (no job row; `hasData` unset, and in that case storage is never
  read, asserted with a file locator that fails the test if touched); 503 (a storage stand-in that blocks:
  timeout, then the pool full); 401 for an expired token on this anonymous-capable endpoint. Status and problem
  type only, never messages.
- **Response validation** against `tools/openapi.yaml` with the RestAssured filter (§3.1.4), including the 304.
- **Mapper round trips** (DB-free, `vcell-api-mapping`): `DatasetInfo` → `DataIdentifier[]` / `AnnotatedFunction[]`
  / `double[]` / `boolean` → back, every `VariableKind` (including `UNDETERMINED`), every `FunctionOrigin`, a
  hidden name, an unknown enum value arriving at an old client.

### 6.2 Equivalence with RPC (§3.2.6)

For each fixture (finite volume, finite volume with particles, Chombo, MovingBoundary, non-spatial, a parameter
scan's jobs 0-2, NFSim, Langevin batch), `DataServerImpl` is called as the data service does and the result is
compared with `info` mapped back by the desktop's mapper:

- D2 and D24: times **bit-for-bit equal**;
- D1: the same identifiers, in the same order (name, display name, type, domain, function flag);
- D3: the same functions (name, infix expression, domain, type, category, error);
- D14: equal;
- the same `OutputContext` (two extra functions, one clashing with a stored name) both ways: same result, same
  failure;
- D19 on the non-spatial fixture: `varNames` equal to `info`'s non-function names. As built (round 7,
  `DatasetInfoEquivalenceTest.d19VarNamesAreInfosNonFunctionNames`, on the ODE scan's jobs 0-2, NFSim and the
  Langevin batch): equal, in order, after the data block's time column `t`, which `info` gives as `times`.

### 6.3 Area switch and storage

- **Startup per configuration** (§3.2): `CoreAreaOnly`, `DataAreaOnly`, both.
- **Gate:** a data path on a core-only pod is `404 about:blank` with `VCell-Api-Areas: core` and one `WARN`
  line; a core path on a data-only pod likewise.
- **Health:** storage readiness DOWN within the timeout when the stand-in blocks, and only one probe thread
  stuck; liveness stays UP.
- **Resolution** (§2.7 step 5): a never-started child of a same-owner parent serves its parent's results, and
  `dataSimulationId` names the parent.
- **A started child** serves its own results; `dataSimulationId` is the child.
- **A cross-owner parent** is not followed: the child is its own data simulation.

### 6.4 Budgets, live data and downstream

- **Payload and latency** (§3.2.7), against the RPC baseline on dev: the four RPC calls at viewer open versus one
  `info`, measured from the desktop with the stage timing the field viewer logs. §1.4 is the fixture baseline.
- **Live, gated test** against dev (pattern: `LiveVCInfoContainerRoundTripTest`): for a sample of public
  simulations with data, `info` equals RPC; records the largest `times` and `variables` counts seen (DM-21).
- **Dev-database counts** (§8 step 1): (1) simulations whose parent belongs to another user, and how many of those
  never started on their own key: no `vc_simulationjob` row **and no `vc_simrunrequest` row**, matching run-control
  §2.9 rule 3 (built in #2343 checking `vc_simulationjob` only; the `vc_simrunrequest` column added with step 6);
  (2) simulations with results files but no `vc_simulationjob` row (DM-7). **The counts must be run and recorded
  here before step 6 exposes the endpoint.**
  - **Count 1, recorded 2026-12-01** (run by the lead architect as `vcell_dev` against the shared Oracle schema, from
    master `07c1a0f69f` with the `vc_simrunrequest` column of step 6's `DevDatabaseCountsTest`): simulations with a
    parent row **46,733**; parent owned by another user **0**; of those, never run on their own key **0**; of those,
    also no `vc_simrunrequest` row **0**. **There are no cross-owner parents at all**, so the cross-owner rule (§2.7
    step 5, §2.8, DM-3) has no live cases today; it guards future data only.
  - **Count 2, recorded 2026-12-01** (run by the lead architect as `vcell_dev`, master `07c1a0f69f` with step 6's count
    2b breakdown; the storage side is a read-only file-name listing of the **23 most recently active user directories**
    of dev's `/simdata`, taken from the `data` pod and mirrored as empty files; `VCELL_DEVDB_SIMDATA` points at the
    mirror, or at `/simdata` on a host that mounts it). Datasets with results files **631,117**; no `vc_simulation` row
    **605,681** (96%); no `vc_simulationjob` row **1**; latest job row without `hasData` **334**.
    - **Count 2b** (the 334, by the latest job row): by state failed **260**, stopped **53**, running **20**, dispatched
      **1**, none completed; last updated between 2004 and 2026, and the 21 running/dispatched rows date from 2024, so
      they are stale rows, not live runs. (Per user directory: totals only here; the test prints them on its console.)
    - **Reading.** The orphans are informational (below). Of the indexed datasets, 1 has no job row and 334 have a latest
      row without `hasData`, none of them a completed run. **The desktop already gates results on the same flag**:
      `SimulationStatus.getHasData()` ORs the jobs' `hasData`, and `SimulationListPanel` / `ClientSimManager` enable
      viewing results only when it is true. So DM-7's `no-results` for them is what desktop users see today, not a
      regression. **The DM-7 gate is satisfied.**
    - **Sample accepted.** Count 2's storage side sampled the 23 most recently active user directories, not all of
      `/simdata`; the lead architect accepted the sample as sufficient for the DM-7 gate (2026-12-01).
    - **Known data-quality item, out of scope for step 6:** the 21 job rows still `running` / `dispatched` since 2024.
    Its three categories do not weigh the same (lead architect, 2026-12-01):
    - **"no vc_simulation row": orphaned data, reported for information only, not a gate.** Results files whose
      simulation the database no longer indexes are to be **removed, not made accessible**: `404` is the correct
      answer, and the cleanup belongs to `vcell-admin result-set-crawler` (`org.vcell.admin.cli.sim.ResultSetCrawler`,
      which keeps a `SimID_<key>_*` file only when `<key>` is one of the directory owner's `vc_simulation` rows or field
      data, and reports the rest, or deletes it with `--remove`), not to the endpoint.
    - **"no vc_simulationjob row"** and **"latest job row without hasData"**: a simulation the database indexes whose
      results DM-7 would hide behind `no-results`. **These two gate step 6.**
- Java, Python and TypeScript clients regenerated; `mvn compile test-compile -pl vcell-rest -am`; webapp-ng
  builds; pyvcell `make check`.
- Facade tests mirroring `LocalUserMetaDbServerMessagingPreferencesTest`: v2 path, capability from
  `GET /api/v2/capabilities` (missing endpoint, missing area, missing feature group → RPC), 404 final,
  per-call fallback on 5xx, `If-None-Match`. (_The capability and fallback cases are superseded 2026-12-02 by plan
  D-25._)
- An old-client check (plan §8): a released 8.1 desktop opens results against the new server (RPC).

---

## 7. Decisions

### 7.1 Decisions (recommended defaults, approved by the lead architect 2026-12-01)

| # | Decision | Default | Why |
|---|---|---|---|
| DM-1 | Resource shape | one `info` resource per dataset for D1, D2, D3, D14, D24 (and D19, D25 existence) | one dataset's metadata, read together, ~2 ms warm (§1.4); four round trips become one |
| DM-2 | URL | `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info`; field data `/api/v2/data/field-data/{fieldDataId}/info` | D-2 and D-22 name these |
| DM-3 | Path simulation | the requested simulation **or** the one holding its data; reach is judged over it and the simulations that inherit its results and have the same owner (decided 2026-11-30, review round 4). Dev count 1 (2026-12-01, §6.4): 0 of 46,733 parented simulations have a parent of another owner, so the same-owner condition has no live cases today | the desktop only has the second (53 call sites, §1.2); same bytes either way. **Changes style §10.4's wording: open question Q-1** |
| DM-4 | Functions | stored functions only; no `OutputContext` on `GET`; the desktop appends its own | D-9; one `.functions` file per job is the only per-dataset truth (§2.6) |
| DM-5 | D23 VTU variable lists | moved to the Mesh group (D-7); RPC kept | computed from the mesh; its extra fields belong to the VTU representation; superseded for the desktop 2026-12-06 (api-v2-3d-viewer-data-design.md). |
| DM-6 | D25 | existence in `info`; content in Bulk results | content is result data |
| DM-7 | Before storage | job row with `hasData`, else `404 no-results` | #1967: 904 of 907 crawled simulations had no data. Datasets with files but no row are counted first, and the counts recorded before step 6 exposes the endpoint (§6.4). 2026-12-01: both counts recorded (§6.4). Count 1: no cross-owner parents. Count 2 (23 most recently active user directories): of 631,117 datasets with files, 605,681 are orphaned (no `vc_simulation` row: correctly `404`, removed by `vcell-admin result-set-crawler`, informational); of the indexed ones, 1 has no job row and 334 a latest row without `hasData` (failed 260, stopped 53, stale running/dispatched from 2024 21; none completed), which the desktop already hides (it gates results on `hasData` too). The 23-directory sample was accepted as sufficient by the lead architect (2026-12-01). **Gate satisfied**; the 21 stale rows are a known data-quality item outside step 6 |
| DM-8 | "Not run yet" | new problem type `no-results` (404) | lets clients tell it from `not-found` |
| DM-9 | Storage stall | bounded worker pool + timeout → `503` + `Retry-After` | a hard-mounted NFS stall cannot be interrupted (`c74bd5d23f`); it is transient by construction |
| DM-10 | How data is reached | in-process `DataSetControllerImpl` in pods serving the data area | already done by the exporter and `FieldDataService`; no JMS from vcell-rest |
| DM-11 | Gate | `@PreMatching` filter; refused area → `404 about:blank` + `WARN` + counter; `VCell-Api-Areas` on every v2 response | D-22's loud failure; the header serves operations (clients use `/api/v2/capabilities`, DM-12) |
| DM-12 | Desktop capability | D-16's `GET /api/v2/capabilities`, once per session (D-16 decided 2026-11-30); the `VCell-Api-Areas` header stays for operations only. _Superseded for the desktop 2026-12-02 by plan D-25: no capability check; pyvcell keeps it_ | one mechanism for every desktop facade; a v2 `404` is ambiguous on pilot servers |
| DM-13 | HTTP caching | strong `ETag` from `resultsVersion`; `Cache-Control: private, no-cache`; `304` | revalidation re-checks access; a live run's times change per step |
| DM-14 | Admin | reads any dataset | support work; matches Phase 5 (#2, #4) |
| DM-15 | Unlinked login | reads as anonymous | it is a read of possibly public data; no account is needed to read public data |
| DM-16 | Merged datasets | facade keeps RPC for `MergedDataInfo` | D-2: not a resource; a comparison design comes later |
| DM-17 | Field-data access | owner and admin; style §10.3's "and those it is shared with" corrected | field data has no sharing in storage |
| DM-18 | Deployment | stage A: `rest` serves both areas (no vcell-fluxcd change on dev/stage); stage B: same image as `rest-data` | rest already mounts storage; D-22's first split is already justified, its timing follows telemetry |
| DM-19 | Cache size in data pods | an entry budget sized to the pod's heap (start with 500 entries on a 2 GiB pod, then measure) | the `Cachetable` counts every dataset as 2,000 B whatever its mesh |
| DM-20 | Core pods and `/simdata` | keep the mounts until v1 field data leaves core | `FieldDataService` writes there from core today |
| DM-21 | Size limits | none on `info`; `times` stay JSON numbers | finite, metadata, default 1,000 times ≈ 20 KB; revisit if dev shows over 100,000 |
| DM-22 | Anonymous reads | `vcell.api.data.anonymous` on by default: anonymous callers read public datasets; private ones stay 404. A deployment may turn it off (`401` with `WWW-Authenticate: Bearer` for anonymous and unlinked callers). **Dev and stage: the default (on). Production: off until D-20's rate limits exist**, so vcell-fluxcd's prod config sets `VCELL_API_DATA_ANONYMOUS=false` before any prod release carries the endpoint. _Decided by the lead architect 2026-12-01 (the step 6 review's fail-closed default reverted; prod off until D-20)_ | anonymous reads of public data are the point of public models; plan §9 asks for D-20 before a public data endpoint ships on prod |
| DM-23 | Health | readiness: database (all), primary storage (data, bounded); liveness: process only. The readiness probe of a deployment serving core uses `/q/health/group/database`, the database check alone (§3.4) | a restart does not fix NFS; core must not go unready with storage |

### 7.2 Open questions (no defensible default)

_Q-1 decided 2026-11-29 (A); Q-3 decided 2026-12-01; Q-2 decided 2026-12-01 (below)._

**Q-1. May the path name the simulation that holds the data (DM-3)?** Style §10.4 says access is decided on the
requested simulation. The desktop does not have it at the facade: every data call carries the authoritative
(parent) key, built at 53 call sites. If a public model's simulations inherit results from a simulation linked
only by earlier private versions, which is the usual history of a model worked on privately and then published,
a v2 read by the parent's key is refused for every reader but the owner.

| Option | For | Against |
|---|---|---|
| **A. Accept the parent's key; reach over it and its children** (DM-3) | no desktop change; the same bytes are served as through the child, which the rule already allows | the rule's wording changes; one query covers a parent's children (an indexed `parentSimRef` lookup) |
| B. Carry the requested key to the facade | the rule stays as written | a field added to `VCSimulationDataIdentifier` (a serialized RPC type) or a new path through 53 call sites |

**Decided 2026-11-29 (lead architect): A.** A data URL may name the parent simulation that holds the results.
It is readable when the caller can read a document version that links it **or links any simulation whose
`parentSimRef` is it** (its children). Style §10.4 is amended to say so. _Refined 2026-11-30 (lead architect,
review round 4):_ a child counts only when it has the same owner as the parent, because results are stored under
the owner (§2.8).

**Q-2. Where FEniCSx results' metadata lives.** A FEniCSx bundle has its own manifest, read today through D9/D12
by the field viewer, and what `DataSetControllerImpl` answers for D1/D2 on a bundle is not known (§8 step 1
records it). Whether `info` should describe bundles, or bundles get their own resources, depends on the hosted
field viewer's option (plan §7.2, A-D), which is not chosen.

_Decided 2026-12-01 (lead architect), with plan §7's option C: `info` describes bundles (one mesh per segment,
`location: point`); v2 gives no raw access to bundle files ([`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md)
HV-6)._

**Q-3. A started child and its parent's results.** The access rule (§2.8, DM-3) counts a same-owner child toward
its parent's results whether or not the child has run. Run-control design §2.9 makes a child that has run serve its
own data. After a child runs, the two differ: a document that links only the child still grants reach to the
parent's results, which the child no longer serves.

_Decided 2026-12-01 (lead architect): keep the access rule as it is._ A same-owner child counts toward its
parent's results whether or not it has run. It reveals nothing new: the reader could already reach the parent's
results through the child before it ran, and the data rule (§2.9) only decides which results the child serves.

---

## 8. Build order

Each step is one PR, reviewable alone. Sizes are rough, hand-written lines excluding generated clients.

| # | PR | Contents | Size |
|---|---|---|---|
| 1 | Characterize today | **Built in #2343.** An equivalence harness recording `DataServerImpl` answers for the fixtures (§6.2), new fixtures (NFSim `.species`, a scan with `.log`s, a FEniCSx bundle's D1/D2 answer); the two dev-database counts of §6.4 as a gated test | ~300 |
| 2 | Area switch | `vcell.api.areas`, the gate and `VCell-Api-Areas` header (operations only); `CapabilitiesService` reports the areas from `vcell.api.areas` (replacing its fixed `servedAreas()`); `quarkus-smallrye-health` with the database check, startup tests per configuration, the `enabled` setting for the AMQP consumer verified; no endpoint. **Built 2026-12-01** (#2344): `ApiAreas`, `ApiAreaGate` (counter `vcell_api_area_refused`, tag `area`), `ApiAreaHeader` (a Vert.x filter ahead of authentication, so the header is also on the 401 refused before JAX-RS), `DatabaseReadinessCheck` (the data source the application uses; Quarkus's data-source and messaging health checks are off, see below); tests `ApiAreasTest`, `ApiAreaSwitchTest`, `CoreAreaOnlyTest`, `DataAreaOnlyTest`. Default `core,data`: no vcell-fluxcd change | ~400 |
| 3 | Access policy (results) | **Done in #2315**: this design uses `AccessPolicy.canReadResults` as merged. Its indexes were checked on 2026-12-01: prod already had equivalents (`VC_BIOMODELSIM_SIMREF`, `VC_MATHMODELSIM_SIMREF`, `VC_SIMULATION_PRNTSIMREF`), so nothing was created (`docs/database-design-patterns.md` DDL log; #2332) | done |
| 4 | DTOs and mappers | **Built in #2342**: `org.vcell.api.dto.data`, `no-results` in the catalogue (and `ProblemMapper`: a plain `DataAccessException`, §5.1), `org.vcell.api.mapping.data` (`DatasetInfoMapper`, `DatasetVariableMapper`) with round trips; style guide amendments (§10.3 field data, DM-17; §10.4 for Q-1 (A) with the same-owner condition of §2.8, which #2279 already carried, plus Q-3). No endpoint, so the spec changes only in the `Problem` description. Shape defaults taken: below | ~500 |
| 5 | Data store | the data-area bean (`DataSetControllerImpl` + `Cachetable`), worker pool, timeout → 503, storage readiness, resolution (§2.7 steps 2-5), the `DatasetInfo` cache. **Built (#2345)**: `org.vcell.restq.v2.data` (`SimulationDataStore`, `SimulationStorage`, `DataStorageWorkers`, `StorageReadiness`, `ResolvedDataset`) and `ServiceUnavailableException` (`Retry-After` on the problem response). No endpoint. Defaults taken, and what was left as is: below | ~600 |
| 6 | Dataset info endpoint | #1 with access-matrix, error, 304 and equivalence tests; regenerated spec and clients; add the feature group `data.dataset-info` (area `data`) to `/api/v2/capabilities`; the `/api/v2` no-route answer (Phase 5 P5-10: `about:blank` 404 for a path no resource matches, `not-found` kept for missing objects), not built before this step. **Built (#2352)**: `DatasetInfoResource`, P5-10 in `ProblemResponses`; defaults taken: below | ~700 |
| 7 | Desktop | facade switch for D1, D2, D3, D14, D24; capability via D-16's `GET /api/v2/capabilities` (#2297: the `data` area and `data.dataset-info`) (_superseded 2026-12-02, plan D-25: no capability check, no RPC fallback_); 404 final; ETag revalidation; facade tests; the dev-gated live test of §6.4 (`info` equals RPC; the largest `times` and `variables` counts, DM-21), deferred to this step from step 6. **Built in #2428 with field-values step 9** (§5.1 _as built_; one facade, `SimulationDataV2Facade`, for the eight methods). Tests: `SimulationDataV2FacadeTest` (the metadata cases: one request for a viewer's five calls, `If-None-Match` after 1 s, the `OutputContext` appended with each refusal, 404 final, no RPC on any failure), vcell-rest `DesktopDataFacadeEquivalenceTest` (D1 and D3 with and without the desktop's functions, D2, D14, D24 equal to `DataServerImpl` on all six fixture families over HTTP). The live test of §6.4 is `LiveDesktopDataMeasurementTest` (vcell-apiclient, gated by `VCELL_LIVE_DATA_TEST`; it also measures field values §7.4): not run yet (dev does not serve field values steps 6-8), so no counts are recorded | ~500 |
| 8 | Field-data info | #2 and its tests; `FieldDataWindowManager` through the facade; add the feature group `data.field-data-info` (area `data`) to `/api/v2/capabilities`. **#2 built with field-values step 10 (#2434)**: `GET /api/v2/data/field-data/{fieldDataId}/info` (`getFieldDataInfo`, `FieldDataDatasetResource`), with the field data mesh and field values (field-values design §9 row 10, which lists the defaults). As built: access is `AccessPolicy.canReadFieldData` (owner and admins; everyone else, anonymous included, `404 not-found`, never `403`; with `vcell.api.data.anonymous` off, anonymous `401` as on every data endpoint); `simulationId` and `dataSimulationId` are the field data id, `jobIndex` 0, `resultsFinal` true; the functions stored with the field data listed (decided 2026-12-04, option (a): field data copied from a simulation lists the copied functions, as RPC does; image field data has none; §2.2); `ETag` = `resultsVersion` (step 4's open point: computed as a simulation's, from `stat`s of `.log` and `.functions`, with the representation `field-data/dataset-info/3`, `field-data/dataset-info/4` since the non-spatial results design §3.4), `304`. **The feature group is `data.field-data`**, covering #2 and the field data mesh and values, not `data.field-data-info` (field-values design §9 row 10, default 1). `FieldDataWindowManager` through the facade is the next PR, on #2428's facade (D-25) | ~300 |
| 9 | pyvcell (its repository) | spec, `get_dataset_info`, `export_n5` with real times, variables and job index | ~200 |

- **When steps 7–9 are built** (decided 2026-12-03 by the lead architect, decision H). **Step 7** (the desktop) is
  built together with field-values step 9 (the desktop's mesh and field-value facade,
  [`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md) §9) and ships in the same release.
  **Step 8** (field-data info) is built with field-values step 10 (field data). **Step 9** (pyvcell) is built now.
  Under plan D-25 (point 2, clarified 2026-12-03), until step 7 ships the desktop reads dataset info over RPC as its
  only path, not as a fallback.

- **Step 2 as built (2026-12-01).** The gate answers a refused area before routing; a path of a served area that
  matches no endpoint got the framework's no-route `404` (then `not-found`; P5-10's `about:blank` for it came with
  step 6), so the `WARN` line and the counter, not the body, tell a misrouted request apart. The channel
  attribute `mp.messaging.incoming.subscriber-opt-status.enabled=false` works on vcell-rest's Quarkus 3.5.2
  (SmallRye Reactive Messaging 4.10.2): the pod starts with the `@Incoming` method present and the channel absent
  (`DataAreaOnlyTest`). Two built-in health checks are turned off: Quarkus's data-source check, which checks both
  configured data sources while only one exists per profile, and Reactive Messaging's, which would put the AMQP
  broker into liveness against DM-23. The storage readiness check of §3.4 and the data-area startup check of the
  storage roots come with the data-area beans in step 5. **Open point for stage B:** `GET /api/v2/capabilities`
  is a core path, so after the split it is answered by a core pod, whose `areas` is `core` alone, although
  `rest-data` serves `data`. Before stage B, either the capabilities answer lists the areas the *deployment*
  serves (a setting naming every area routed to some pod), or clients learn the data area another way; stage A
  is unaffected. _Resolved for stage B (2026-12-03, branch `rest/area-scheduled-jobs`): the setting,
  `vcell.api.site-areas` (`VCELL_API_SITE_AREAS`), set to `core,data` on a split site. Capabilities reports it and
  its feature groups; unset it is the pod's own areas; it must include them, or startup fails. The same change
  skips the data area's scheduled jobs on core pods (`DataAreaNotServed`), which had built the data store there._
- **Step 2 follow-ups (2026-12-04, recovered from branch `api-v2/p3-area-switch-followups`).** *Readiness no longer
  borrows from the request pool.* `DatabaseReadiness` took a pooled connection, so with every connection held by
  requests (load, or an Oracle or storage stall) the check waited out its 2 s bound and answered DOWN, on
  `/q/health/group/database` as on `/q/health/ready`: under load every replica would have gone unready at once, and a
  slowdown would have become an outage of `/api/v0`, `/api/v1` and `/api/v2`. The check now keeps one connection of
  its own, opened outside the pool with the pool's driver, URL and credentials
  (`AgroalConnectionFactory.openUnpooledConnection()`), validates it with `isValid` and reopens it when it is not
  valid, still on its own thread within `vcell.health.database-timeout-seconds`, and still DOWN at once without a
  second attempt while one is stuck. An exhausted pool is UP (the database answers); a database that refuses or does
  not answer is DOWN within 2 s, so DM-23 holds. A bounded borrow from the pool (counting exhaustion as UP) was not
  chosen: it still queues for a pooled connection and cannot tell exhaustion from a stalled database. One connection
  per pod costs one database session per replica. Nothing outside the pool bounds that connection, so it carries
  its own driver timeouts, `vcell.health.database-connect-timeout-seconds` (10 s): Oracle `oracle.net.CONNECT_TIMEOUT`
  and `oracle.jdbc.ReadTimeout`, PostgreSQL `connectTimeout`, `loginTimeout` and `socketTimeout`, then
  `setNetworkTimeout`. Without them a database that accepts TCP and stalls in logon held the probe for as long as
  TCP kept the socket, and the pod stayed unready long after the database recovered. A connection found bad is
  discarded with `abort`, not `close`, which could wait on a logoff. **The trade-off, intended:** the check stays UP
  while this pod's request pool is exhausted or leaking, or holds stale connections after an Oracle failover, so a
  load spike no longer takes every pod out of service; pool exhaustion now shows only in the Agroal metrics
  (`quarkus.datasource.metrics.enabled=true`), and an alert on acquisition timeouts or active connections should
  cover it (not built). Tests: `DatabaseReadinessPoolExhaustedTest` (before the change the group answered `503`
  there), `DatabaseReadinessTest` (refused, stalled, invalid and throwing connections; a stalled PostgreSQL or
  Oracle logon that recovers is UP again within the driver timeouts; a connection opened while closing is
  discarded).
  *The gate sees paths as the router does; no change was needed.* `UriInfo.getPath()` is the router's own path,
  decoded: Vert.x removes dot segments, collapses doubled slashes and decodes unreserved characters, and RESTEasy
  Reactive drops matrix parameters before the pre-matching filters. So `/api/v2//data`, `/api/v2;x/data`,
  `/api/v2/x/../data` and `/api/v2/%64ata` are refused on a core pod (`AreaGatePathNormalizationTest`), and
  `/api/v2/data/../capabilities` and its kin on a data pod (`AreaGateDataPodPathNormalizationTest`); on a pod serving
  both, each spelling reaches its resource (`AreaGatePathNormalizationControlTest`). Classifying the raw request URI
  instead lets `/api/v2/%64ata/...` through, and those tests fail. An encoded slash (`%2F`) is refused by the gate,
  but the router would never match it anyway. *The header* missed `/api/v2` responses whose path carried matrix
  parameters, because Vert.x keeps them; it now drops them first.
- **Step 4's shape defaults** (where §2.2 left a field open; review in step 6, when the spec shows them):
  - **A function's `kind` is D1's type.** D1 resolves a function stored with an unknown type through field
    data (DSI:2050-2056); D3 does not. One `kind` cannot carry both, so the desktop's D3 mapped back gets D1's
    resolved type for such a function. §6.2's D3 equivalence must allow for it (only field functions of
    unknown type differ).
  - **A function of D1 missing from D3** is refused (`IllegalArgumentException`); a D3 function missing from
    D1 (only an `_INSIDE`/`_OUTSIDE` name, which D1 drops) is not listed.
  - **`displayName`** is always sent; a null display name is the name.
  - **`expression`** is VCell infix (`Expression.infix()`), so the desktop re-parses it; `null` when the
    stored function has none.
  - **No saved times** (D2 answering null) is `times: []`, mapped back as an empty array, not null.
  - **Non-finite times** are refused by the mapper (§2.2: always finite).
  - **`format`** comes from `DatasetInfoMapper.formatOf(nonSpatial, chombo, movingBoundary, comsol)`:
    COMSOL, then Chombo, then moving boundary, then non-spatial, else finite volume. The server (step 5) reads
    the four flags from storage; no mapper reads storage. _Since 2026-12-03 the server's non-spatial flag also
    covers NFSim results (§2.2, `format` values)._
  - **Field data:** `simulationId` and `dataSimulationId` are the field data id; `resultsVersion` is passed
    in, like a simulation's (step 8 decides how it is computed; #2 sends no `ETag` in §2.1).
  - **Old clients:** an unknown `kind` maps back to `VariableType.UNKNOWN` (as `undetermined` does); an
    unknown or absent `functionOrigin` maps back to `PREDEFINED` (read-only on the desktop); an unknown
    `format` is ignored (no RPC answer carries one).
  - **No mesh fields:** §2.1 leaves spatial extent to the Mesh group, so no mesh mapper is in this step.
- **Step 5's defaults** (review with step 6, which calls the store; revised after the pre-merge review of #2345):
  - **Settings** (§3.5): `vcell.api.data.workers` 16, `vcell.api.data.secondary-workers` 4,
    `vcell.api.data.timeout` 30 s, `vcell.api.data.health-timeout` 2 s, `vcell.api.data.saturation-warn` 60 s,
    `Retry-After: 30` (a constant), `vcell.api.data.cacheBytes` 500,000, `vcell.api.data.info-cache-bytes`
    16,000,000.
  - **`vcell.api.data.cacheBytes`, not `vcell.simdataCacheSize`.** The `Cachetable` budget has a v2-only key: api,
    data, sched and submit set `VCELL_SIMDATACACHESIZE=10000000` in vcell-fluxcd, and if that ever moved into
    `shared.env` this pod would silently take it (5,000 datasets with their meshes in a 1000 Mi pod). 500,000 is 250
    datasets at the `Cachetable`'s 2,000 B each: DM-19's 500 entries on 2 GiB, scaled to rest's 1000 Mi for stage A.
    No vcell-fluxcd change.
  - **The pool.** A read takes one of `workers` permits without waiting (`Semaphore.tryAcquire`), then goes to a fixed
    pool of as many threads; the permit returns when the read ends. So a read is refused (`503` at once) only when
    `workers` reads are really in progress, never in the moment a worker is between tasks (the `SynchronousQueue`
    design of the first version could refuse then), and stalled reads beyond the pool's size cost no thread. A
    timed-out worker is **not interrupted** (an interrupt cannot unblock a hard mount and would close the NIO
    channels a cached `SimulationData` shares); it stays busy until storage answers. One worker and one timeout cover
    a whole `info` read (version, cache lookup, and on a miss the read).
  - **Secondary storage.** A read whose `.log` is not on primary storage (a `stat` of primary only) takes one of
    `secondary-workers` permits before it touches secondary storage, also without waiting; none free is `503` at
    once. A stalled secondary server therefore holds at most 4 of the 16 workers, and datasets on primary storage are
    still served (the 2026-11-25/26 stalls were on secondary storage).
  - **Saturation** is not readiness (DM-23: readiness DOWN only for primary storage). Gauges
    `vcell_api_data_workers_busy`, `vcell_api_data_workers_secondary_busy` and
    `vcell_api_data_workers_saturated_seconds` (registered when the pool is built, so only pods that serve data
    reads have them), and a `WARN` when every worker has been busy for `saturation-warn`, repeated at most every
    5 minutes (checked every 15 s).
  - **`resultsVersion`** hashes the data simulation, job index, latest task id, whether that job row has ended (so
    `resultsFinal` turning true changes the `ETag` even when no file changed), a representation version, and the
    storage fingerprint: length and modification time of `.log` and `.functions`, and **for non-spatial results also
    of the data file the `.log` names**, because ODE/IDA write `.log` and `.functions` once at the start
    (`SundialsSolver`) and only the data file grows during a live run. The data file is the one `SimulationData`
    reads: `IDAData`, `ODEData` and `NetCDFData` logs name it on their third line (`SimID_<key>_<job>_.ida`,
    `.ode`, `.nc`; **Langevin batch** writes an `IDAData` log naming `<base>.ida`, whose times `info` reports;
    its `_Avg`/`_Min`/`_Max`/`_Std` files are not read by `info`); an `NFSimData` log names its `.gdat` as the third
    word. Reading it costs a read of at most 4 KB of `.log`. Spatial results list their saved times in `.log`, which
    grows with them. Files are found by `SimulationData.SimDataFileLocator` (primary, then secondary; old-style
    names for job 0), exactly as the read finds them. 16 hex digits of SHA-256.
  - **The `DatasetInfo` cache** is keyed by the named simulation and the `resultsVersion` (a child and its parent
    share the version, the same results, but not the entry: `simulationId` is in the body); loads are single-flight
    (Guava `Cache.get(key, loader)`: concurrent misses of one key wait for one storage read); bounded by weight, an
    estimate of 1 KB per entry plus 24 B per saved time and 256 B per variable, 16 MB in all (about 600 entries of
    1,000 times, or several thousand short ones), beside the `Cachetable`'s 250 datasets in rest's 1000 Mi.
  - **Users whose results are only on secondary storage** (no primary user directory) are found there, as the RPC
    path finds them, **without creating directories**: `DataSetControllerImpl` would create the primary user
    directory, so such datasets are read through a second controller rooted at secondary storage, sharing the
    `Cachetable`.
  - **A job row with `hasData` but no results files** (removed, or never where they are looked for) is `404
    no-results`, logged at `WARN`.
  - **The simulation-row cache** keeps found rows only: a missing one is asked again.
  - **The data simulation and the latest job row** are read on every request (step 5 is not cached); the latest job
    row is the highest task id of (data simulation, job index), read with `AdminDBTopLevel.getSimulationJobStatusArray`.
  - **Validation of the path** (step 1) is step 6's: `resolve` takes a key and a non-negative job index.
  - **Readiness** is `StorageReadinessCheck` (`simulation-storage`, beside step 2's `database`): on pods serving the
    data area, `SimulationDataStore.storageReadiness()`, DOWN with the reason when the primary root is unreachable,
    stalled or not configured (`vcell.primarySimdatadir.internal`); on core-only pods UP with `served: false`, without
    touching storage. The test profile sets the root to `${java.io.tmpdir}`. **Not built:** the startup check of the
    storage roots (§3.2): a pod serving data without the setting starts, is unready, and its first data read fails
    with a clear message. Every rest deployment sets the roots today (§1.5); the startup check can come with stage B.
  - **Not fixed, on purpose:**
    - **The fingerprint and the read are not atomic.** A run can save a time between the `stat`s and the read, so one
      response can carry times newer than its `resultsVersion` says. Harmless: the next request computes a new
      version and reads again; nothing older than the files is ever served.
    - **Missing and unreadable answer at different speeds.** A simulation that does not exist and one the caller may
      not read both answer `404 not-found` with identical bodies, but the second also runs the access query, so it is
      slower. Existence is not revealed by the body; the timing difference is a database round trip and is accepted
      (as in Phase 5's reads).
- **Step 6's defaults** (#2352; the §6.4 dev counts it waited for were recorded 2026-12-01):
  - **The anonymous switch is on by default** (lead architect, 2026-12-01; the review's fail-closed default was
    reverted): `vcell.api.data.anonymous` is `true` in the resource and in `application.properties`, so the test suite
    runs with it on (`DatasetInfoAnonymousOffTest` turns it off). The value is logged once at startup ("anonymous
    dataset reads: enabled|disabled"). Switched off, an anonymous caller **and an unlinked login** (anonymous here,
    DM-15) get `401 not-authenticated` with `WWW-Authenticate: Bearer`, checked before the path is validated and before
    `If-None-Match` (a malformed id is 401, not 400; `If-None-Match: *` is 401, not 304); a linked user is unaffected.
    Production keeps it off until D-20 (DM-22): vcell-fluxcd's prod config must set `VCELL_API_DATA_ANONYMOUS=false`
    before any prod release carries the endpoint; this PR changes no vcell-fluxcd setting.
  - **Path validation:** `simulationId` a database key (`SimulationIds`), `jobIndex` `0` or up to 9 digits with no
    leading zero; anything else `400 validation-failed`, code `invalid-id`, field named.
  - **`If-None-Match`** is compared weakly (RFC 9110 §13.1.2), as a list, over every `If-None-Match` line of the
    request, and `*` matches any dataset that resolves and has results files. A conditional request costs `resultsVersion` (database steps and `stat`s); when it does not
    match, `datasetInfo` computes the version again (a second set of `stat`s, no second read).
  - **`ETag` and `Cache-Control: private, no-cache`** are on `200` and `304`; problem responses carry neither.
  - **`/api/v2/capabilities`' `featureGroups` is now sorted**, as the record documents (it was a `Map.of` order).
  - **P5-10:** a `404` for a request that matched no resource method (RESTEasy Reactive's no-route answer, no target
    on the request context) is `about:blank`, in `ProblemResponses`; a `404` an endpoint throws stays a catalogue type.
    v1 is untouched (an unknown `/api/v1` path answers `500` through v1's catch-all, as before).
  - **The generated Java client** throws `ApiException` with code `304` for a revalidated read (it treats any non-2xx
    as an error); step 7's facade handles that code.
  - **Equivalence (§6.2)** is `DatasetInfoEquivalenceTest` against #2343's recordings: every fixture through the store
    and a JSON round trip, the finite volume one also over HTTP; D3 compared as a set; the FEniCSx bundle left out
    (Q-2). The D1/D3 function-kind allowance (step 4) is in the comparison, but **no recorded fixture has a function
    stored with an unknown type**, so it is exercised only by a synthetic check.
  - **The spec's tag list** puts `Simulation data` after `Admin` (tags appear in scan order; nothing orders them as
    style §5.1 proposes). Left for a separate change.
- **Step 2 can ship before any data endpoint; step 3 is done** (#2315). Phase 5 step 5's endpoints #2 and #4–#6
  use the same `AccessPolicy.canReadResults` ([`api-v2-run-control-design.md`](api-v2-run-control-design.md)
  §7 row 5).
- **Steps 5-7 reach a server release (the prod release) together**, and step 7 ships to prod only with that server release (plan
  §5.1, rule 3). That prod release is the master-line release (plan §5.1, decision A of 2026-12-03), if step 7 is built
  by then (below); production runs with `vcell.api.data.anonymous=false` until D-20's rate limits exist, set in
  vcell-fluxcd's prod config before that release (DM-22).
- **vcell-fluxcd** changes nothing for stage A on dev and stage (§3.5); prod's `/api/v2/` route and the stage B
  split are separate vcell-fluxcd PRs, each with the lead architect's permission for prod.
- **Retiring the RPC handlers** of D1-D3, D14, D19, D24 follows plan Phases 7-8, on telemetry.
