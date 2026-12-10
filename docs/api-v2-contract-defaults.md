# API v2 contract defaults: ruling sheet

**Status: proposed, for the lead architect to confirm.** Nothing here is binding until the lead architect
rules on it. Rows are not decisions; they are defaults someone has to own.

**Why this sheet exists.** VCell 8.3 takes `/api/v2` to prod on 2027-01-05. After that the contract is in
practice frozen for clients that release on their own schedule: pyvcell, webapp-ng, scripts, the hosted
3D viewer and the desktops installed in the field. Many values in that contract were picked by the agent
that built them, recorded as "default taken" or similar, and never ruled. This sheet lists them, so each
can be confirmed or overturned before the release candidate (about 2026-12-29).

**How it was built.** Taken from `origin/master` at `1ca4661da0` (2026-12-10, after #2535). It covers
every design document the [manifest](api-v2-migration-manifest.md) lists for API v2, the
[style guide](api-style-guide.md), the [plan](api-v0-to-v1-migration-plan.md) (decision table §3.0
included) and `tools/openapi.yaml`. Each was searched for "default taken", "my default", "left for a
decision", "proposed", "open", "pending", "for now", "chosen" and similar wording. Then the code was
checked for the values the text names. Line numbers are from that commit.

**What is left out.** Anything recorded as ruled by the lead architect: a numbered decision in a design
that the design or the plan marks "decided <date> (lead architect)", "as recommended" or "all defaults
accepted". Examples are FM-1 to FM-19, NS-1 to NS-8, TS-1 to TS-9, EX-1 to EX-11, DM-1 to DM-23, AA-1 to
AA-12, D20-1 to D20-16, ID-1 to ID-9 and documents Q-1 to Q-13. A row is included when:
- the ruling covered the question but not the concrete value the builder later picked; or
- a design itself says "default taken" or "for the lead architect to confirm", in a build section written
  after its decision date; or
- the evidence is mixed. Those rows say **status unclear** and give the evidence.

**Status values used below.**
- `default`: picked by the builder and not ruled.
- `open`: the document says it is still open.
- `unclear`: evidence is mixed; see the row.

**Recommendation values.**
- `keep`: confirm as is.
- `change`: change before Jan 5, while it is cheap.
- `decide`: needs a ruling; no strong recommendation, or the choice depends on a measurement.

**Not built yet.** Exports (D17), post-processing (D18) and documents steps 3–7 (list, summary, VCML,
save, delete) are not built. Their rows freeze only when they ship, not on Jan 5, unless they ship in
8.3.

**Path shorthand** used in the "Implemented" column:
- `AP` = `vcell-rest/src/main/resources/application.properties`
- `v2/` = `vcell-rest/src/main/java/org/vcell/restq/v2/`
- `DTO/` = `vcell-api-dto/src/main/java/org/vcell/api/dto/`
- `MAP/` = `vcell-api-mapping/src/main/java/org/vcell/api/mapping/`
- `SDS` = `v2/data/SimulationDataStore.java`

**Document shorthand** used in the "Recorded" column:

| Shorthand | Document |
|---|---|
| FVM | [`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md) |
| DM | [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) |
| 3DV | [`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md) |
| HV | [`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) |
| NS | [`api-v2-nonspatial-results-design.md`](api-v2-nonspatial-results-design.md) |
| TS | [`api-v2-time-series-design.md`](api-v2-time-series-design.md) |
| TSP | [`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md) |
| EXP | [`api-v2-exports-postprocessing-design.md`](api-v2-exports-postprocessing-design.md) |
| DOC | [`api-v2-documents-design.md`](api-v2-documents-design.md) |
| P4 | [`api-v2-database-families-design.md`](api-v2-database-families-design.md) |
| IDE | [`api-v2-identity-events-design.md`](api-v2-identity-events-design.md) |
| RC | [`api-v2-run-control-design.md`](api-v2-run-control-design.md) |
| AA | [`api-v2-anonymous-access-design.md`](api-v2-anonymous-access-design.md) |
| AL | [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md) |
| Plan | [`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) |
| Style | [`api-style-guide.md`](api-style-guide.md) |

## Highest stakes

These are the ten items that are hardest to change after Jan 5. Each would break generated clients or
client logic that ships independently of the server.

1. **CD-82: run control was never ruled, apart from two questions.** The run-control design's §6.1 (P5-1
   to P5-23) is a table of *recommended defaults*, "in force unless the lead architect overturns them". It
   sets the run URL, stop as `POST …/stop` answering `202` or `200`, who may start and stop, and anonymous
   status reads. pyvcell's step 10 is built on it. The 2026-11-28 ruling covered only the request table
   and the `202` start. One bulk confirmation would close it.
2. **CD-8 and CD-85: two enum spellings.**
   - `VariableKind` sends `postprocessing`; `FunctionOrigin` and `VtuDomainKind` send `post-processing`.
   - The run-request enums have the server send `unknown`, which style §2.2 forbids.
   - Enum values are permanent once published.
3. **CD-106: error codes have no catalogue.** Clients branch on `errors[].code`, but the codes are string
   literals scattered across resources: 13 in the spec and about 22 more in use. Three different answers
   exist for a body or request that is too big (CD-12, CD-30, CD-42).
4. **CD-108 and CD-107: tag names and `info.version`.** Tag names become class names in every generated
   client (`UsersAccountsApi`). `info.version` is `1.0.1`, shared with v1, and goes into generated package
   metadata.
5. **CD-101 and CD-102: the capabilities endpoint and its feature-group names.** D-16 itself is recorded
   as "default taken … overturnable". Six of the 16 served group names were chosen after the 2026-12-01
   naming rule. The style guide names one of them differently (`data.field-data-info` against the
   `data.field-data` actually served). Group names are "never renamed or reused".
6. **CD-75 to CD-77: the events contract.**
   - The event type names (`simulation-job`, `export-job`, `announcement`).
   - The page shape (`items`, `nextCursor`, `hasMore`) and `limit` 500 (max 1000).
   - `410 cursor-expired`, which adds a `cursor` member to the shared `Problem` schema.
   - All of these come from P5 defaults.
7. **CD-1: `404 no-results` now also means "results still being written".** Added 2026-12-10 (#2535),
   after the design was decided. Clients treat `no-results` as "not run yet".
8. **CD-7: format negotiation.** With no `Accept`, or with JSON and Arrow at equal quality, the server
   answers JSON. Flipping that later silently changes the body type for every data client.
9. **CD-10: what `FieldValues.kind` means.** It is the kind of the values produced, not the kind the
   variable declares, so it can differ from `info`. Clients place values by it.
10. **CD-119: prod's sign-in type (AA-9, "prod pending").** On prod today, a signed-out call to a v2
    endpoint that needs sign-in gets a `302` redirect, not a `401`. Generated clients don't follow the
    redirect. The fix (OIDC application type `service`) needs the lead architect's OK, at the cutover.

**Fix regardless of the rulings.** These are drift between the documents, the spec and the code. They
need no ruling, and they should be fixed before the release candidate. _All done 2026-12-10 in #2538 (merge `16d7eb2e46`): description text, comments and design text only; no contract change._
- **Done** in #2538 (merge `16d7eb2e46`): The `429` description in `tools/openapi.yaml` says an anonymous caller may make "4 at once", 71 times.
  The real value has been 64 since 2026-12-05 (CD-112).
- **Done** in #2538 (merge `16d7eb2e46`): The time-series operations still say "Finite-volume results only" in the spec. Chombo and moving
  boundary results are served (CD-43).
- **Done** in #2538 (merge `16d7eb2e46`): The comment in `AP` above `vcell.api.data.anonymous` (lines 398–400) says prod sets it `false`. The
  cutover sets it `true` (D20-13, `RELEASING.md`).
- **Done** in #2538 (merge `16d7eb2e46`): DM and FVM give `resultsVersion`'s representation as `dataset-info/3`. The code is `dataset-info/4`
  (`v2/data/ResolvedDataset.java:37`).
- **Done** in #2538 (merge `16d7eb2e46`): Style §6.3's list of feature groups is stale (CD-102).
- **Done** in #2538 (merge `16d7eb2e46`): P4 §2.8 says an unset `VCELL_API_CURSOR_KEY` logs an error and uses a random key. Since round 8 the
  server refuses to start outside dev and test (`v2/CursorCodec.java:33-39`).
- **Done** in #2538 (merge `16d7eb2e46`): P4 §2.4 says "`503` is not used". Sharing now answers `503` on a lock timeout (CD-64).
- **Done** in #2538 (merge `16d7eb2e46`): DOC §4.2 says `application/xml` is not compressed. It is (`AP:56`).
- **Done** in #2538 (merge `16d7eb2e46`): NS §3.2 gives `site-ids` as `text/csv`. The code sends `text/csv; charset=utf-8`.
- **Done** in #2538 (merge `16d7eb2e46`): 3DV line 185 lists `VtuDomainKind` without `point` and `undetermined` (CD-31).
- **Done** in #2538 (merge `16d7eb2e46`): TSP's header still says "PROPOSED — needs agreement". It is superseded by TS-3.

---

## Data: dataset info and shared data settings

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-1 | `404 no-results` also answers a running job whose HDF5 results file can't be parsed yet (a solver still writing it), on every data read; no `Retry-After`; an ended run keeps `500` | default (added 2026-12-10 by #2535, after DM was decided) | DM §2.4 problem table (line 275) | `v2/data/ResultsInProgress.java:59`; guarded in every reader (`FieldReader`, `MeshReader`, `VtuReader`, `ParticleReader`, `NonSpatialReader`, `TimeSeriesReader`, `FenicsBundleReader`) | pyvcell and the hosted viewer read `no-results` as "nothing to show". Moving to `503` later changes a status that clients branch on. The desktop maps it to "results not available yet". | **keep**. It fits DM-8's meaning ("wrote nothing yet"). Add one sentence to the spec saying `no-results` can turn into results while a run is active. |
| CD-2 | Four `Retry-After` values: storage stall `30`, memory budget `10`, anonymous data share `5`, anonymous capacity `2` | default | DM §3.3 (line 431), step 5 (line 904); FVM §4.3 | `SDS:96`, `SDS:107`; `AP:298`, `AP:481` | Clients that honour the header are unaffected. A client that hard-codes one value would be wrong. | **keep**. Each is a setting or constant, and the header carries the value. |
| CD-3 | `resultsVersion` (the strong `ETag`) is 16 hex digits of SHA-256 over simulation, job, task, ended flag, representation and the stats of `.log`, `.functions` and the data file | default (DM-13 ruled "ETag from `resultsVersion`", not its recipe) | DM §8 step 5 (line 927) | `v2/data/ResolvedDataset.java:37,158-161` | Opaque to clients. A change costs one revalidation each. | **keep**. Fix the `/3` to `/4` in the docs. |
| CD-4 | Step 4 shape defaults: `displayName` always sent; no saved times is `times: []`; non-finite times refused; an unknown `kind` maps to `UNKNOWN`, an unknown `functionOrigin` to `predefined` | unclear ("review in step 6"; no record of that review) | DM §8 (line 879) | `MAP/data/DatasetInfoMapper.java`, `DatasetVariableMapper` | pyvcell and webapp read `displayName` and `times`. | **keep** |
| CD-5 | Step 6 defaults: `jobIndex` is `0` or up to 9 digits with no leading zero, else `400 invalid-id`; `If-None-Match` compared weakly as a list; no `ETag` on problem responses; `featureGroups` sorted | default | DM §8 step 6 (line 976) | `MAP/simulations/SimulationIds.java:27`; `v2/data/DatasetInfoResource.java:208-218`; `v2/meta/CapabilitiesService.java:75` | Scripts that build URLs or send conditional requests. | **keep** |
| CD-6 | Server data settings: 16 workers, 4 secondary-storage workers, 30 s timeout; `cacheBytes` 500,000; `info-cache-bytes` 16 MB; access decisions cached 60 s, so unsharing takes up to 60 s to apply | default (DM-19 ruled "500 entries on 2 GiB, then measure"; the rest are build values) | DM §3.5, §4.1 (lines 463-465, 507-508) | `AP:384-395`; `SDS:96-152`; `vcell-server/src/main/java/org/vcell/access/AccessPolicy.java:132` | Only the 60 s lag is visible: a user who unshares sees reads succeed for up to a minute. | **keep**. Re-size for the `rest-data` pods. |
| CD-7 | Format negotiation is RESTEasy's: no `Accept` gives JSON; at equal quality JSON wins over Arrow; `406` for `application/*` | default (correction from the #2407 review) | FVM §2.3 (lines 391-392) | `@Produces` order on the data resources | A client sending `Accept: application/vnd.apache.arrow.stream, application/json` gets JSON. Flipping it later silently changes body types for pyvcell and scripts. | **keep**. JSON-first is the safe reading. Say in each data operation's description that Arrow clients should ask for Arrow alone. |
| CD-8 | `VariableKind` sends `postprocessing`; `FunctionOrigin` and `VtuDomainKind` send `post-processing` | default (by-product of the kebab-case derivation; nobody compared the enums) | DM §2 (line 232) | `DTO/data/VariableKind.java:17-18`; `tools/openapi.yaml:16122` | Renaming after Jan 5 breaks pyvcell, the hosted viewer and webapp. Older desktops would read `UNKNOWN`. | **change** to `post-processing` before the release candidate. |

## Data: field values

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-9 | `FunctionDefinition` gains optional `domain` and `kind`; a missing `kind` means volume; `FieldValuesQuery.timeIndex` is required (`400 required`) | default ("for the lead architect to confirm") | FVM §2.2 (line 265) | `DTO/data/FunctionDefinition.java:19` | pyvcell and scripts that send their own functions. | **keep**. RPC needs both fields to give the same values. |
| CD-10 | `FieldValues.kind` (and Arrow `vcell.kind`) is the kind of the values evaluation produced, not the declared kind; `info` keeps the declared kind | default (correction in #2429) | FVM §2.2 (line 274) | FieldReader, FieldValuesMapper (#2429) | pyvcell and the hosted viewer size and place values by it. A later change misplaces values silently. | **decide**. Two kinds for one variable is a real semantic. If kept, say so in the `FieldValues` schema text. |
| CD-11 | `field-values/query` checks: identifier rule `[A-Za-z_][A-Za-z0-9_]*`, reserved names, `duplicate`, `expression-rejected`; at most 10,000 operations and 250 nesting levels; `411` without `Content-Length`; a function whose kind has no elements on the mesh is `400 invalid-value` (RPC returned values) | default (FM-10 ruled only 50 functions and 64 KB) | FVM §2.6 (line 461) | `MAP/data/ClientFunctions.java:68-77`; `v2/data/FieldValuesQueryBodyLimit.java` | Tightening later breaks pyvcell and desktop functions. The `411` breaks clients that stream bodies in chunks. | **keep** the limits. Confirm the deviation from RPC. |
| CD-12 | `vcell.api.data.function-max-work` = 500,000,000 (operations × values); over it is `400 too-many` | default ("the design named P-5's cost limit but no number") | FVM §4.3 (line 573) | `AP:452`; `SDS:197` | Large functions on big meshes. The status differs from the time-series work cap, which answers `413` (TS-6). | **change** the status to `413`, so every server-side cap answers the same way (see CD-106). Keep the number. |
| CD-13 | Particles: a run with no particles is `400 no-particles`; an absent `species` is `200` and empty; no particle cache | default ("for the lead architect to confirm") | FVM §2.6 (line 494) | `MAP/data/ParticlesMapper.java:64`; `v2/data/ParticleReader.java` | The hosted viewer and pyvcell branch on `no-particles`. | **keep** |
| CD-14 | Step 4 defaults: (1) Chombo and moving-boundary non-volume kinds size-checked after the read; (2) a Chombo function outside the domain gives `NaN`, not missing; (3) a later time saved into the same zip changes earlier times' ETags; (4) COMSOL and unknown formats are `unsupported-variable` | default | FVM §9 row 4 (line 948) | FieldReader (#2386) | (2) is visible: pyvcell and the hosted viewer see `NaN` where FV results give `null`. | **decide** on (2). It contradicts style §2.3 rule 3, which FM applies to Chombo stored values. Keep (1), (3) and (4). |
| CD-15 | Write deadline `write-timeout` 5 min per response; `unwritten-timeout` 60 s | default | FVM §4.3 (lines 583-584) | `AP:420-421`; `SDS:262,266` | A slow client reading a 128 MB field over a slow link is cut off. | **keep** for now. It is a setting, and 5 min covers 128 MB at under 0.5 MB/s. |
| CD-16 | `POST …/field-values/query` answers carry no `ETag` and `Cache-Control: private, no-cache`; conditional headers ignored | default (step 7) | FVM §5.2 (line 627) | FieldValuesResource | Adding an `ETag` later is additive. | **keep** |
| CD-17 | Off-heap Arrow limit 256 MB; in-flight bytes 256 MB; a memory `503` carries `Retry-After: 10`; unknown-size reads reserve at most ¼ of the budget | default (FM-12 ruled the mechanism, not the numbers) | FVM §4.3 (lines 568-569) | `AP:405`, `AP:418`; `SDS:107,171` | Decides `413` against `503` for large reads. | **keep**. Re-size for `rest-data`. |
| CD-18 | Field data: one feature group `data.field-data` for all five `{fd}` endpoints; a caller refused is `404`, never `403`; a row with no files is `404 no-results`; operationIds `getFieldData…` | default ("for the lead architect to confirm"; only item 2, functions, ruled 2026-12-04) | FVM §9 row 10 (line 954) | `DTO/meta/Capabilities.java:118`; `v2/data/FieldDataDatasetResource.java` | pyvcell capability checks; method names in all three generated clients. | **keep**. Fix style §6.3 and DM §8 row 8, which still say `data.field-data-info`. |
| CD-19 | Two known gaps: resampling a field-data set larger than the mesh holds its block unreserved; the field cache's version does not cover changes to the field data | open ("left for a decision") | FVM §9 row 7 (line 951) | not fixed | Correctness, not shape: a stale cached value after field data changes. | **decide**. Not a contract item, but it should be fixed or accepted before prod. |
| CD-20 | Desktop facade: a `400 unsupported-mesh` answer sends that mesh to RPC, the only post-answer RPC route; facade caches and timeouts (64 `info` entries for 1 s; meshes 8 within 32 MB; fields 32 MB; 30 s and 60 s timeouts) | default | FVM §6.1 (lines 699, 718-719) | `vcell-apiclient/src/main/java/org/vcell/api/messaging/SimulationDataV2Facade.java` | Desktop only, so it ships in lockstep. The mesh route is an exception to D-25 ("no fallback"). | **keep**. Confirm the D-25 exception by name until Chombo and contour meshes are on v2. |

## Data: mesh

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-21 | `membrane-elements?columns=` has no default; naming none is `400 required` | unclear (FM-3's note "recommended"; built in step 5; no ruling recorded) | FVM §2.2 (line 291) | `MAP/data/MeshMapper.java` (`validateColumns`) | Adding a default later is additive. | **keep**. The strict form is the one that can still grow. |
| CD-22 | JSON element tables are column-major: `{meshId, meshVersion, count, <column>: […]}` | unclear ("decided in step 3, #2380": by the builder) | FVM §2.2 (line 294) | `DTO/data/MeshVolumeElements`, `MeshMembraneElements` | The hosted viewer (`webapp-viewer/data.js`), pyvcell and the TypeScript client. | **keep**. It matches the Arrow layout. |
| CD-23 | Added in step 3: `VolumeRegion.subdomainHandle`, `Mesh.subdomains`, and the `ElementCenters` value `cell-centers` for moving-boundary meshes | default (FM-6 ruled `nodes` only) | FVM §2.2 (line 317) | `DTO/data/ElementCenters.java:21` | The hosted viewer and pyvcell place elements by it. | **keep** |
| CD-24 | New validation code `unsupported-mesh` (field `meshId`): Chombo meshes, moving-boundary element tables, FV meshes with contour elements or no regions | default ("for the lead architect to confirm") | FVM §2.6 (line 447) | `MAP/data/MeshMapper.java:523` | Desktop routes on it (CD-20); pyvcell and webapp branch on it. | **keep** |
| CD-25 | The JSON cap counts rows × columns for element tables; Arrow tables in batches of 1 M rows; the structure's `ETag` is `meshVersion`, a table's adds columns and representation; `Vary: Accept, Accept-Encoding`; no element-table cache | default | FVM §2.6 (line 453), §9 row 5 (line 949) | `v2/data/MeshReader.java:60,63` | Whether a JSON table request gets `413`. ETag changes cost only a revalidation. | **keep** |

## Data: 3D viewer (VTU, FEniCSx bundles, Chombo mesh)

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-26 | `vtu-max-bytes` 128 MB, `bundle-file-max-bytes` 128 MB (also caps the Chombo mesh file), `vtu-scratch-bytes` 2 GiB; over a cap is `413` | default (limits table, no VD decision) | 3DV §6 (lines 223-233) | `AP:446-448`; `SDS:250-258` | A FEniCSx or Chombo file over 128 MB can't be read. Today's largest 3D mesh is about 54 MB. Raising a cap later is safe. | **keep** |
| CD-27 | Parsed-mesh cache for located samples, `mesh-cache-bytes` 64 MB, taken from the in-flight budget | default (added 2026-12-09) | 3DV §6 (line 263) | `AP:436`; `SDS:190`; `v2/data/FenicsBundleReader.java:90` | None on the wire. | **keep** |
| CD-28 | A VTU function the writers can't evaluate is `400 unsupported-variable`; moving-boundary membrane variables are `400` (RPC gave `500` or zeros) | default (added 2026-12-09) | 3DV §4 (lines 152-162) | VtuReader, VtuResource | The desktop field viewer; the hosted viewer later. | **keep** |
| CD-29 | Bundle files served raw with media types by suffix (`.vtu` as `application/xml`, `.z*` as `application/json`, others octet-stream); bundle queries JSON only, `json-max-values` 100,000; code `unsupported-format` | default (VD-2 calls these "not a stable contract") | 3DV §5 (line 188) | `MAP/data/VtuMapper.java:70`; `MAP/data/FenicsBundleMapper.java:62-63` | Desktop only by design, but the operations are public in the spec. | **keep**. Say "unstable, desktop transport" in each operation's description, so pyvcell doesn't adopt them. |
| CD-30 | Bundle query bodies capped at 1 MiB, answered `400 too-many`; time-series bodies over their cap get `413 request-too-large` | default (in code only, in no document) | none | `v2/data/FenicsBundleResource.java:81` | Two problem types for "body too big". | **change** to `413 request-too-large` (see CD-106). |
| CD-31 | `VtuDomainKind` is `volume, membrane, contour, nonspatial, point, post-processing, undetermined`; the design listed `unknown` and no `point` or `undetermined` | default (builder's addition) | 3DV (line 185) | `DTO/data/VtuDomainKind.java:15` | The hosted viewer and the desktop. | **keep** the code. Fix the design text. _Text fixed: #2538, `16d7eb2e46`._ |
| CD-32 | Still open for the desktop switch: the located-samples (B4) latency miss; an Arrow form for B3 and B4 "added later" if bytes miss the budget; the signed-in VTU re-run | open | 3DV §9.1 (line 450) | mesh cache built (CD-27); re-measure pending | Decides whether prod desktops use v2 for the 3D viewer on Jan 5. | **decide** at the release candidate, as the manifest's pending row already says. |

## Data: non-spatial results

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-33 | URL `GET {job}/tables/{table}` with table ids `values`, `mean`, `min`, `max`, `std-dev`, `cluster-counts`, `cluster-mean`, `cluster-overall` | default ("taken without a decision (overturnable)") | NS §9 (line 526) | `v2/data/NonSpatialTablesResource.java:68,97`; `DTO/data/NonSpatialTableId.java:16-28` | Path segments and enum strings in pyvcell, generated clients and the desktop facade. | **keep**. Kebab-case, per the style guide. |
| CD-34 | Codes `not-nonspatial` (400, field `table`) and `no-output` (400, field `jobIndex`); `site-ids` is `400 no-output` with no trajectory and `404` with a trajectory but no names | default | NS §8 step 4 (lines 463-464), §9 (line 526) | `v2/data/NonSpatialTablesResource.java:140`; `v2/data/LangevinTrajectoryResource.java:115,152,181`; `v2/data/NfsimSpeciesResource.java:99` | Clients that branch on the code. | **keep**. The post-processing design reuses `no-output`. |
| CD-35 | Table cap 2^24 values and file cap 256 MB, each `413` | unclear (NS-5 says the numbers "are confirmed or adjusted by the step 1 dev counts"; those counts are not recorded) | NS header (line 3), NS-5 (line 516) | `AP:417`, `AP:426`; `SDS:156,163` | Lowering later breaks callers; raising is safe. | **keep** the numbers, or ask for the counts first. Raising later is the safe direction. |
| CD-36 | An unparsable stored file is `500` (RPC returned `null`); tables carry no `unit`; every table's `modified` is the data file's time | default | NS §8 step 4 (line 462), §9 (lines 526-527) | built in #2483 | Adding `unit` later is additive. | **keep** |
| CD-37 | Parsed-table cache 64 MB per pod; a table over ¼ of it is not kept; reservations of 12 B a value and 6 B a species-file byte | default (NS-7 ruled that a cache exists) | NS §5.2 (lines 241, 255), §8 step 4 (lines 466-467) | `AP:431`; `SDS:183`; `v2/data/TableCache.java:195`; `v2/data/NonSpatialReader.java:88,103,195` | None on the wire. | **keep** |
| CD-38 | `info.outputs` gains `tables`, `langevinTrajectory`, `langevinSiteIds`; representation `dataset-info/4` | unclear (design body, no numbered decision) | NS §3.4 (lines 199-201) | `v2/data/ResolvedDataset.java:37` | Read by the desktop facade, pyvcell and the hosted viewer. | **keep** |
| CD-39 | Desktop switch `vcell.desktop.dataV2.nonSpatial`: off by default, on in dev and stage installers, off for prod until decided | open ("until the lead architect decides at the release candidate") | NS §6 (lines 336-342) | `vcell-apiclient/src/main/java/org/vcell/api/messaging/LocalDataSetControllerMessaging.java:205` | Whether prod desktops read non-spatial results over v2 on Jan 5. | **decide** at the release candidate. |

## Data: time series and line scans

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-40 | Paths and operationIds `time-series/query`, `region-statistics/query`, `line-scan/query` and their `{fd}` forms; points as batched `indices`; crossings with several series are `400 invalid-value`; post-processing and contour variables are `400 unsupported-variable` | default ("taken without a question (overturnable)"; TS-1 and TS-4 cover the endpoints, not the names) | TS §10 (lines 756-758) | `v2/data/TimeSeriesResource.java:152,210,269` | pyvcell (its step 8) and generated clients. | **keep** |
| CD-41 | `411` without `Content-Length`; no `ETag` on the `POST`s; line scans JSON only | default | TS §10 (lines 756-758) | `v2/data/FieldValuesQueryBodyLimit.java:124,130`; `v2/data/TimeSeriesResource.java:166,224,283,315-318` | An Arrow line scan later is additive. | **keep** |
| CD-42 | A line scan above `json-max-values` (100,000) samples is `400 too-many`, but the 65,536-points cap is checked first and answers `413`, so the `400` can't be reached | default (conflicts with TS-6: "every cap … answers `413`") | TS §3.4 (line 349) | `v2/data/TimeSeriesReader.java:306-309`; `v2/data/TimeSeriesResource.java:344-349` | A client branching on `400` against `413`. | **change**: drop the unreachable `400` from the code and the spec. |
| CD-43 | The spec still says "Finite-volume results only" for these operations | unclear (stale text; TS §0.1 (a) ruled Chombo and moving boundary in) | TS §0.1 (line 75) | `v2/data/TimeSeriesResource.java:78`; `tools/openapi.yaml:4745,5419,7382` | Generated docs give the wrong scope. | **change** the text and regenerate (fix list). _Done: #2538, `16d7eb2e46`._ |
| CD-44 | `409 mesh-changed` (TSP P-2) is not built; the design calls it unreachable "on a fixed mesh", but moving-boundary results are now served | unclear | TS §3.1 (lines 271-273) | not built | A `409` added later is a new status for pyvcell. | **decide**: confirm moving-boundary results keep one `meshId` per job, or add the `409` to the spec now. |
| CD-45 | Desktop windows: refuse a whole job above about 2^30 values read; size windows to about 1 s of server time; the switch's flag name not set yet | default (number) and open (flag) | TS §6.2 (lines 549-551), TS-9 (lines 70-71) | not built | Desktop only. | **decide** the flag and its prod default with CD-39. |
| CD-46 | The hosted viewer design's §4.1–4.2 limits: `PathPoints` 2–64 vertices and 2–2,000 samples, `series-max-values` 500,000 with `suggestedEvery`, ≤ 8 variables per statistics request, a compute pool of 4 with a 60 s timeout and a 32 MB cache | unclear (HV-1 to HV-17 decided, but these numbers sit in the body; none is built, and the time-series design built different caps) | HV §4.2 (line 123) | not built | The hosted viewer's kymograph retry expects `suggestedEvery`. | **decide**: mark them superseded by the time-series design, or keep them as the viewer's later scope. |
| CD-47 | TSP's proposed problem types `dimension-mismatch` and `mixed-element-kinds` (400), for coordinate points and named regions | open (TSP §5 sketches "PROPOSED"; deferred by TS) | TSP §5 (line 206) | not built | None now; additive later. | **keep** deferred. Mark the TSP sketches superseded. |

## Data: post-processing (not built)

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-48 | P1 `GET {job}/post-processing` is JSON only, capped at 100,000 statistic values, else `413`, with no Arrow form; P3 at most 16 variables and 65,536 indices (`400 too-many`) and a 64 KB body | default ("the limits of §4.8 and §5.3") | EXP §5.3 (lines 741-744), §10 (line 1085) | not built | The desktop post-processing tab, VirtualFRAP and pyvcell once shipped. A JSON-only read with a cap is a dead end above it. | **decide**: add the Arrow form, or confirm no catalogue nears the cap. Use `413` for P3's count cap too (CD-106). |
| CD-49 | Paths `post-processing`, `post-processing/images/{variable}?timeIndex=`, `post-processing/time-series/query`; P3 Arrow columns named `<variable>[<index>]`; `no-output` when there is no post-processing file | default ("proposed without a question") | EXP §10 (lines 1085-1088) | not built | Generated clients and pyvcell after release. | **keep** |

## Documents

Rows CD-50 to CD-62 are from the documents design, whose list, summary, VCML, save and delete steps are
**not built**. Rows CD-63 to CD-69 are Phase 4 (sharing, curation, references, geometries), which is built.

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-50 | Lists newest first by `(savedAt, id)`; all-versions list `limit` 500 (max 2000), version history 100 (max 1000) | default (§9 "Defaults taken (overturnable)", DOC-3) | DOC §3.3 (lines 170-171), §9 (line 602) | not built | The desktop's sign-in listing, pyvcell, vcell-ai. | **decide**. These are 5× Phase 4's 100/500 and run-control's 100/500. One house default would be simpler. |
| CD-51 | `scope` repeated, values `mine`, `shared-with-me`, `public`, default all three; anonymous asking for the first two is `400 scope-requires-sign-in`; `latest` default `false`; `nameContains` at least 3 characters, case-insensitive | default (DOC-7) | DOC §3.3 (line 170), §9 (line 606) | not built; `vcell-server/src/main/java/org/vcell/access/AccessPolicy.java:177` | Enum strings and defaults in every generated client. `latest=false` sets the anonymous page size. | **decide**. Consider `latest=true` as the default for the public listing. |
| CD-52 | Summary records `DocumentVersion` (id, name, ownerName, ownerId, branchId, savedAt, description, visibility, curation, softwareVersion), `BioModelVersionSummary`, `ApplicationSummary` (`mathType` a free string), `SimulationSummary`, `GeometryVersionSummary`, `ImageVersionSummary`, `PublicationLink`; page `{items, nextCursor}` | default (DOC-2; Q-1 ruled only `branchId`) | DOC §4.1 (line 190), §9 (line 601) | not built | Field names in all generated clients; webapp's publication page; pyvcell. | **change** `mathType` to an enum with `unknown` (style §2.2). Keep the rest. |
| CD-53 | Image preview is its own resource, `GET /images/{id}/preview`, `image/gif` as stored | default (DOC-5) | DOC §9 (line 604) | not built | Desktop image browser. | **keep** |
| CD-54 | Summary and VCML reads use a **weak** `ETag` over (key, privacy, versionFlag); Phase 4's access `ETag` is **strong** | default (DOC-6); conflicts with built Phase 4 | DOC §4.1 (lines 215-217), §9 (line 605); P4 (line 1155) | not built | The desktop's `If-None-Match` cache. | **decide** one rule for v2. Either works; mixing them invites `If-Match` bugs. |
| CD-55 | Feature groups `documents.library` (lists, summary, VCML, preview) and `documents.saves` | default (DOC-8) | DOC §9 (line 607) | not built | pyvcell capability checks. | **keep** |
| CD-56 | A save that waits more than 5 s for the base's row lock is `503`, `Retry-After: 2`; sharing waits 10 s | default (DOC-9) | DOC §9 (line 608) | not built; sharing: `AP:330` | Retry behaviour in pyvcell and the desktop. | **change** to 10 s, matching sharing, unless there is a reason not written down. |
| CD-57 | At most 4 concurrent saves per pod, else `503 service-unavailable` with `Retry-After` | default (DOC-10, "tuned after step 7's measurement") | DOC §4.6 (line 327), §9 (line 609) | not built | pyvcell batch saves. Server-side setting. | **keep** |
| CD-58 | An admin's list is an ordinary user's list (no "all users" scope); a `vcellSupport` caller's `shared-with-me` includes versions shared with support; `shared-with-me` excludes the caller's own; `public` includes the caller's own public versions | open (§12.4 "Choices where the design was not explicit (open to the lead architect)") | DOC §12.4 (lines 904-921) | `vcell-server/src/main/java/org/vcell/access/AccessPolicy.java:177-192` (no endpoint yet) | What list results contain for every desktop user. | **decide** choice 3 (overlap of scopes). Keep the admin and support choices. |
| CD-59 | Save bodies over 20 MB, after decompression, are `413 request-too-large`; gzip accepted on create and new-version | default (Q-9 ruled gzip, not the cap); the inflated-size check is not built | DOC §4.6 (line 321) | `AP:67` (framework 20 MB only) | Large models from pyvcell and the desktop. The largest public BioModel is 7.18 MB. | **keep**. Build the inflated check with the endpoint. |
| CD-60 | New problem types `document-archived` (409) and `document-in-use` (409, `detail` points to `…/referencing-documents`); validation codes `invalid-vcml`, `base-mismatch`, `name-required`; a save racing the cleanup sweep is `409 version-conflict` if its base is gone, else `503` | default | DOC §5.4 (lines 441-449) | not built | Desktop delete dialogs and pyvcell branch on them. | **keep**. Drop `document-in-use`'s branched-version case, which DOC §12.1 shows can't happen for documents. |
| CD-61 | Create takes the name as a query parameter (`POST /api/v2/biomodels?name=…`); create and new-version return the saved VCML in the body | unclear (Q-2 and Q-4 rule the split and the `200`; not these two) | DOC §3.2 (line 143) | not built | pyvcell and the desktop. Echoing VCML doubles traffic on large saves. | **keep**. The desktop needs the saved VCML (RPC returned it). Revisit only if save traffic is measured high. |
| CD-62 | A BioModel whose math carries old physical-constant values is never "unchanged", so Q-4's `200` never happens for it; each save makes a new version | open ("a decision for the lead architect, not changed here") | DOC §12.1 (line 816) | today's behaviour, `ServerDocumentManager` | pyvcell's save-then-run makes a version per call. | **decide** |
| CD-63 | A refused v1 publish (versions not archived and public) is `409`, not `500` | default ("default taken 2026-12-01, the lead architect may overturn it") | P4 §2.7 (line 472) | `vcell-rest/src/main/java/org/vcell/restq/handlers/PublicationResource.java:159-161` | webapp-ng's publication editor. | **keep** |
| CD-64 | Sharing (step 3): a replace without `If-Match` that loses a race is retried 3 times, then `412`; the lock wait is 10 s, then `503`, `Retry-After: 2`; the access `ETag` is strong, the first 16 bytes of SHA-256 in hex; a weak `If-Match` never matches; a no-op replace writes nothing; checks in the order 400/413, 404, 403, 409, 412, names | default ("the lead architect may overturn any of them") | P4 §7.2 (line 1107) | `v2/documents/DocumentAccessService.java:80,101,112,365,380`; `AP:330` | The desktop sharing dialog; generated clients see a `503` the original §2.4 ruled out. | **keep**. Fix P4 §2.4. _§2.4 fixed: #2538, `16d7eb2e46`._ |
| CD-65 | `If-Match` compared strictly; if an ingress ever compresses responses (turning strong tags weak), accepting `W/"x"` for `"x"` is suggested | open (conditional proposal) | P4 §7.2 (line 1163) | `v2/documents/DocumentAccessService.java:380` | Every desktop sharing edit would fail with `412` behind a compressing ingress. | **decide** after checking prod's ingress config, not only dev's. |
| CD-66 | Shape defaults: members sorted case-insensitively by user name; `sharedWith` is `[]` for owner or admin on a private or public version, `null` means "not shown to you"; `savedAt` in UTC; document geometries list spatial geometries only; references ordered by application key | default ("Step 2's shape defaults") | P4 §7 (line 1006) | `MAP/documents/DocumentAccessMapper.java:43,65,74`; `MAP/documents/DocumentGeometriesMapper.java:24`; `MAP/documents/ReferencingDocumentMapper.java:134` | webapp and pyvcell may test `null` against `[]`. | **keep**. P4 §2.8 says `savedAt` is in the server's zone; make it say UTC. |
| CD-67 | Enum strings `AccessVisibility` (`private`, `public`, `shared`), `CurationState` (`current`, `archived`, `published`), `DocumentKind` (`biomodel`, `mathmodel`) | unclear (in the design body at decision time; no numbered decision) | P4 §2.3 (line 294) | `DTO/documents/AccessVisibility.java:13-20`; `CurationState.java:18-26`; `DocumentKind.java:14-20` | Frozen in all generated clients; reused by the documents summaries. | **keep**. `biomodel` matches the path segment `biomodels`. |
| CD-68 | References: one request examines at most 4 × max(limit, 100) rows, so a page can be short or empty and still carry `nextCursor`; `hasUnlinkedReferences` and `unreadableCount` shown to owner and admins only | default ("default taken in step 5"; the short-page property itself accepted 2026-12-01) | P4 §2.8 (lines 558-572) | `v2/documents/ReferencingDocumentsService.java:71-72,119`; `MAP/documents/ReferencingDocumentQueryMapper.java:27,29` | A client that stops at a short page loses rows. | **keep**. Say it in the spec's `limit` text (as for CD-84). |
| CD-69 | Phase 4 feature groups `documents.access`, `documents.curation`, `documents.references`, `documents.geometries` | unclear (in the design body; no numbered decision) | P4 §4.1 (line 648) | `DTO/meta/Capabilities.java:63-82` | pyvcell capability checks. | **keep** |

## Identity and events

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-70 | `VCellRole` values `admin`, `power-user`, `publication-editor`, `support` | default (ID-1 and ID-5 ruled the fields, not the values) | IDE §3 (line 167) | `DTO/users/VCellRole.java:15-23` | webapp-ng's curator and admin gates, desktop power-user checks, vcell-ai. | **keep**. Confirm `support` (the database claim is `vcellSupport`). |
| CD-71 | Roles cached 60 s per caller; `/users/me` sends `Cache-Control: no-cache` (the design said `no-store`; the build corrected it) | default | IDE §4 (line 201) | `vcell-server/src/main/java/org/vcell/access/AccessPolicy.java:132`; `v2/users/MyAccountResource.java:60` | A revoked role shows for up to 60 s. | **keep** |
| CD-72 | An unknown claim value in `vc_specialusers` makes every v2 call by that user fail with `500` (also RPC B1 and sched's read) | open (described as a separate change that touches sched) | IDE §4 (line 197) | parsers in `UserDbDriver`, `DbDriver.getSpecialUsers`; `MAP/users/MyAccountMapper.java:68` | One bad row locks a user out of every client. | **decide**. It touches sched, so it needs a ruling under the scheduler rule. |
| CD-73 | A login linked to several VCell users gets `403 forbidden` (v1 answered `409`) | unclear (inherited from #2321; no ID ruling) | IDE §4 (line 189) | `v2/users/MyAccountResource.java:71` | The desktop sign-in poll stops on `403`; webapp-ng. | **keep** |
| CD-74 | Feature group `users.me` | default | IDE §2 (line 153) | `DTO/meta/Capabilities.java:50` | pyvcell. | **keep** |
| CD-75 | `GET /api/v2/users/me/events` takes `limit` default 500, max 1000 | default (D-13 ruled the cursor design, not the numbers) | RC §3.3 (line 841) | `MAP/events/EventPollMapper.java:17,19`; `v2/events/MyEventsResource.java:97-100` | Desktop feed and pyvcell. | **keep** |
| CD-76 | Event types `simulation-job`, `export-job`, `announcement` in an envelope `{type, eventId, occurredAt}`; page `{items, nextCursor, hasMore}`; `data-job` dropped (TS-5) | unclear (D-13 rules "one envelope with a type"; the names are P5-18, a §6.1 default) | RC §2.2 (lines 257-265), §6.1 P5-18 | `DTO/events/SimulationJobEvent.java:23`; `ExportJobEvent.java:37`; `AnnouncementEvent.java:23` | Every events consumer. A renamed type breaks them. | **keep**. Confirm explicitly. |
| CD-77 | An expired cursor is `410 cursor-expired`, with a head cursor in a `Problem` extension member `cursor`; a well-formed cursor that can't be opened (other key, forged, pre-upgrade) is also `410`; job and reference listings keep `400 invalid-cursor` | unclear (P5-9 and P5-15 are §6.1 defaults; the split is a "review default after round 7"; style §1.2 "rule stated in round 7") | RC §3.3 (lines 858-883); Style §1.2 (lines 92-96) | `DTO/problem/ProblemType.java:45`; `v2/problems/ProblemException.java:44-45`; `v2/events/EventsService.java:127` | The desktop's resync path; the shared `Problem` schema in all clients. | **keep**. Confirm, since it adds a member to `Problem`. |
| CD-78 | Timing: 5 s settle window; readable retention 23 h 59 min against a 24 h cleanup; one progress event per job per 30 s; export progress at most every 10 s | open for the 30 s ("a starting value to tune on dev"); default for the rest; 24 h ruled (D-13) | RC §3.2 (line 830), §3.8 (lines 970-975) | `AP:368-378`; `vcell-server/src/main/java/cbit/vcell/message/server/dispatcher/JobEventWriter.java:84`; `vcell-rest/src/main/java/org/vcell/restq/services/Exports/ExportEventLogWriter.java:54` | Settings; a client offline about a day gets `410`. | **decide** the prod progress interval from the dev measurement. Keep the rest. |
| CD-79 | `vc_eventlog.insertDate` stored as New York wall-clock time; event delivery can stall up to an hour once a year when daylight saving ends | open ("a later decision for the lead architect") | RC §3.8 (lines 1035-1037) | as described | Clients see only a delay. | **decide**, after Jan 5 is fine. |
| CD-80 | `ExportJobEvent` does not carry the export's human-readable data (names, slices) | open | RC §3.8 (line 996) | not built | Additive later. | **keep** |
| CD-81 | Announcement text at most 1,000 characters; no announcement is `404`; events tagged "Users & accounts", the announcement "Server" | default (§3.8 "defaults taken; the lead architect may overturn any") | RC §3.8 (lines 1001, 1009-1011) | `MAP/events/AnnouncementMapper.java:25`; `v2/events/AnnouncementResource.java:55` | Tags become generated class names (CD-108). Clients must treat `404` as "none". | **keep** the `404` (a singleton that does not exist). Confirm the tags with CD-108. |

## Run control and jobs

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-82 | **All of §6.1, P5-1 to P5-23**, is "in force unless the lead architect overturns". It includes: run resource `/simulations/{id}/runs/{runId}` (P5-1); stop `POST …/runs/{runId}/stop` answering `202`, or `200` if the run already ended (P5-3, P5-4); start by the owner only, stop by owner or admin (P5-6); status readable by anyone who can reach the results, anonymous included, with host and batch id for owner and admin only (P5-7) | unclear: the header says "decided 2026-11-28", but only O-1 and O-2 (the request table, the `202` start) were ruled that day; P5-1a (2026-11-30) and P5-21 (revised) are ruled; P5-22 superseded by D-25. The 2026-11-28 decision sheet notes the merge "accepted the other 23 defaults … without your review". | RC header (lines 16-18), §6.1 (line 1516); Plan Phase 5 ("proposed 2026-11-28") | `v2/simulations/SimulationRunsResource.java`; `SimulationRunsService.java:102` | The main URLs and statuses pyvcell step 10 (pyvcell #76) and the desktop are built on. | **keep**, but rule it in one line ("§6.1 confirmed") so it stops being a default. |
| CD-83 | Job lists: `limit` default 100, max 500; keyset opaque `cursor`; `{items, nextCursor}`; newest first (P5-11) | unclear (a §6.1 default; also proposed as the general D-11 rule) | RC §2.6 (line 390) | `vcell-core/src/main/java/cbit/vcell/server/SimulationJobQuery.java:51-52`; `v2/simulations/MySimulationJobsResource.java:96` | Scripts relying on page size; desktop jobs dialog; vcell-admin `showjobs`. | **keep**. It sets the pattern for every v2 collection (compare CD-50). |
| CD-84 | Rows the server can't read are skipped, so a page can be short or empty with a non-null `nextCursor`; a last row with an out-of-range date ends paging with `nextCursor` null; `state` is case-insensitive and `unknown` refused | default ("review default after round 7") | RC §2.6 (lines 424-443) | `MAP/simulations/SimulationJobQueryMapper.java:53,99-101,145` | A client that stops at an empty page loses rows. | **keep**. State it in the spec's `limit` and `cursor` text. |
| CD-85 | Enum values `SimulationState` (`never-ran`, `waiting`, …, `failed`), `JobState`, `RunRequestState` (`pending`, `accepted`, `rejected`, `cancelled`), `RunRequestKind` (`start`, `stop`); the server sends `unknown` for a stored kind or state it doesn't know | unclear (design records; `cancelled` and the server-sent `unknown` picked in the build); contradicts style §2.2 "the server never sends `UNKNOWN`" | RC §2.2 (line 300), §2.7 (lines 512-514); Style §2.2 (line 237) | `DTO/simulations/SimulationState.java:20`; `RunRequestState.java:26,28`; `RunRequestKind.java:20`; `JobState.java:13` | pyvcell's terminal-state checks; generated enums in all clients. | **decide**. Either list it as an exception in style §2.2, or map an unknown stored value to a `500` and drop `unknown` from the two schemas. I lean to the exception: it fails soft. |
| CD-86 | DTO shape: `SimulationJob` has `phase` and `estimatedDurationSeconds`; `dataSimulationId` always present; null members omitted except `nextCursor`, sent as `null`; `computeHost` and `batchJobId` for owner and admin only | unclear (server-side child resolution ruled; field shape and omission rule are the builder's) | RC §2.7 (line 508), §2.9 (line 696) | `DTO/simulations/`; `tools/openapi.yaml` | Making a field required or optional later breaks generated models. | **keep** |
| CD-87 | Status reads: `stopRequested` true for a pending stop on any site; no `startRequested`; document-scoped lists in ascending key order, unreadable ones left out; a caller who may not read gets `404`, never `403` | default ("defaults taken; the lead architect may overturn any") | RC §2.8 (lines 532-578) | `v2/simulations/SimulationRunStatusService.java:53-58` | pyvcell must follow the run request (#12), not the status (#4), right after a start. Adding `startRequested` is additive. | **keep** |
| CD-88 | Starting a never-started child simulation is `409 simulation-running` while its parent's run is active or has a pending start | default ("default taken; the lead architect may overturn") | RC §2.9 (lines 616, 646) | `vcell-rest/src/main/java/org/vcell/restq/services/SimulationRestService.java:211-215` | pyvcell and the desktop get a `409`. | **keep** |
| CD-89 | Decided run requests are deleted after 24 h; after that `GET …/run-requests/{id}` is `404` | unclear (the proposal says "about 24 h"; the exact value is the build's) | `docs/sched-run-request-proposal.md` §3 (line 107) | `AP:363-364`; `vcell-rest/src/main/java/org/vcell/restq/services/SimRunRequestCleanup.java:22` | Scripts polling a request id a day later. | **keep**. Say it in the operation's text. |
| CD-90 | No run history (`GET …/runs`) and no `Idempotency-Key` on start (P5-8) | unclear (§6.1 default) | RC §2.1 (line 223) | not built | Additive later. | **keep** |

## Exports (not built)

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-91 | Twelve format path segments `csv`, `hdf5`, `gif`, `jpeg`, `animated-gif`, `quicktime`, `nrrd`, `ucd`, `vtk-image`, `vtk-unstructured`, `ply`, `n5`; operationIds `create<Format>Export`; file name in the download path; no list endpoint | default ("proposed without a question"; EX-1 rules one endpoint per format, not the names) | EXP §10 (lines 1085-1086) | not built | The desktop (after Jan 5, EX-11) and pyvcell `export_n5`. | **keep** |
| CD-92 | `ExportJob` fields `exportJobId` (decimal string), `dataId`, `format`, `state`, `progress`, `problem`, `createdAt`, `updatedAt`, `expiresAt`, `file`, `n5`, `labels`; `state` reuses the event enum; a new job starts `assembling` | default (line 1087) | EXP §4.2 (lines 390-392) | not built; enum exists, `tools/openapi.yaml:13018` | pyvcell polling; desktop status read. | **keep** |
| CD-93 | At most 4 active exports per user (`export-active-max`), else `429` with `Retry-After: 30`; request body cap 256 KB | default for the 4 (the 256 KB appears in a lead-architect note) | EXP §4.8 (lines 656-657, 948) | not built | pyvcell scripts that start several exports. This `429` has no `reason` from D20-7's set. | **decide** the 4. Keep 256 KB. Give this `429` its own `reason` value (for example `active-exports`). |
| CD-94 | Export timeout `vcell.export.timeout` 4 h (today a fixed 15 min); export consumer concurrency starts at 2 | default (line 1087) | EXP §4.3 (line 551), §9 (line 910) | not built; today `vcell-rest/src/main/java/org/vcell/restq/activemq/ExportRequestListenerMQ.java:124` | Large HDF5 exports. No wire impact. | **keep** |
| CD-95 | Codes and statuses `invalid-options`, `unsupported-selection`, `409 not-complete`, `410 export-expired`, `422 idempotency-key-reused`, `503` when the broker refuses | default (EX-5 and EX-9 rule the behaviour; line 1088 the names) | EXP §4.8 (lines 680-686) | not built | Clients that branch on them. | **keep** |
| CD-96 | Download media types `application/zip`, `application/x-hdf5`, `video/quicktime`, `image/gif`, `image/jpeg`; no gzip; a single `Range`; `ETag` from id, size and mtime | default (EX-6 rules streaming with `Range`) | EXP §4.5 (lines 586-588) | not built | Browser and desktop type detection. | **keep** |
| CD-97 | The desktop reads the export status for any export with no event for 30 s; downloads streamed to a temporary file | default | EXP §4.3 (lines 555-556) | not built | Desktop only. | **keep** |
| CD-98 | The date the old per-user N5 paths close | open ("to be set when the new N5 ships") | EXP §4.7 (lines 637-639) | not built (step 16) | vcell-fiji history and `n5examples.json` URLs; pyvcell users with old N5 URLs. | **decide** when step 9 ships. |
| CD-99 | Every export format kept (step 1's counts may show some unused) | default (line 1088) | EXP §10 (lines 1088-1089) | not built | Dropping a format after Jan 5 removes an endpoint. | **keep** |
| CD-100 | A retention sweep for the legacy export directory: 30 days, daily at 03:00, off by default, enabled per site | unclear (no numbered decision; EX-9 covers only the v2 directory) | EXP §9 (lines 913-914) | `vcell-server/src/main/java/cbit/vcell/message/server/data/LegacyExportRetention.java:54-55`; `vcell-core/src/main/java/cbit/vcell/resource/PropertyLoader.java:258-265` | When enabled, legacy export links older than 30 days stop working for 8.1 desktops, scripts and shared links. | **decide** per site. Prod needs the lead architect's OK. |

## Cross-cutting

### Discovery, versioning, errors and the spec

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-101 | One public `GET /api/v2/capabilities` answering `{serverVersion, areas, featureGroups}`, `Cache-Control: no-cache` | default ("default taken in review round 2; the lead architect may overturn it"; D-25 removed the desktop's use) | Plan §3.0 D-16 (line 104), §3.4 (lines 255, 270) | `v2/meta/CapabilitiesResource.java:48`; `CapabilitiesService.java:31-50`; `DTO/meta/Capabilities.java:39-151` | pyvcell and the hosted viewer gate on it. | **keep**, and record it as decided so it stops being "overturnable". |
| CD-102 | 16 served feature groups. Six came after the 2026-12-01 naming rule: `users.me`, `data.field-data`, `data.nonspatial`, `data.vtu`, `data.fenics-bundle`, `data.time-series`. Style §6.3 lists `data.field-data-info` instead of the served `data.field-data`. AA-8's `anonymousReads` is ruled but not built (D-25 left the desktop no use for it). | default (names); open (AA-8) | Style §6.3 (line 607); Plan (line 628) | `DTO/meta/Capabilities.java:50,118` | Names are "never renamed or reused" (`CapabilitiesService.java:19`). pyvcell and the hosted viewer check them. | **keep** the six names; fix style §6.3 (_done: #2538, `16d7eb2e46`_). **decide** whether AA-8 is still wanted (the hosted viewer is its only remaining user), or record it dropped. |
| CD-103 | `GET /api/v2/version`: fields `serverVersion`, `minimumClientVersion` (null = none), `currentClientVersion`, `downloadUrl` (defaults to `https://vcell.org`); `Cache-Control: max-age=60`; a version the server can't parse (`unknown`, a dev build) is never refused; no `Upgrade` header on `426` | default (decision C ruled the endpoint, the `426` and the per-site minimum, not these details) | Plan §3.4 (lines 277-310) | `v2/meta/VersionResource.java:47`; `ClientVersionGate.java:105`; `MAP/meta/ClientVersions.java:99`; `AP:263` | Every desktop from Jan 5 on depends on these names. | **keep**. Failing open is safer than locking out dev builds. |
| CD-104 | Request bodies: framework limit 20 MB (`413 request-too-large`); some endpoints set smaller caps | open (D-10) | Plan §3.0 (line 98), §3.3 (line 220) | `AP:67` | Lowering later breaks large uploads; raising is safe. | **decide**: record 20 MB as v2's default and close D-10. |
| CD-105 | No generic job resource; jobs are per feature (exports `vc_exportjob`; time series synchronous) | open (D-12, "whether a generic job resource is wanted is still open") | Plan §3.0 (line 100) | not built | Moving exports onto a generic resource later would break pyvcell and webapp. | **decide**: "per feature in v2", so the exports shape is final. |
| CD-106 | `errors[].code` (the stable validation code clients branch on) has no catalogue: 13 codes in the spec and about 22 more in use (`wrong-domain`, `too-many`, `scope-requires-sign-in`, `not-spatial`, `invalid-options`, …). "Too big" answers vary: `413 request-too-large`, `413 too-large`, `400 too-many` (CD-12, CD-30, CD-42, CD-48). | default | `tools/openapi.yaml:13486` ("more codes may be added"); Style §3.1 (line 371) | string literals across `v2/` | A renamed code breaks any pyvcell or webapp branch on it. | **change**: catalogue the codes as constants, as `ProblemType` does, and list them in the spec. Use `413` for every size or work cap, and keep `400 too-many` for counts in a valid-size request. |
| CD-107 | `info.version` is `1.0.1`, shared by v1 and v2; `termsOfService` is the placeholder "Your terms of service here" | unclear (untouched since v1; style §5.4 says the `info` block "is real", §6.1 says `info.version` versions the contract) | Style §5.4 (line 535), §6.1 (line 555) | `AP:145,147`; `tools/openapi.yaml:6,14` | Carried in every generated client's package metadata. | **change**: pick a scheme (for example `2.0.0` at the cutover, minor for each addition). Replace the placeholder or remove it. |
| CD-108 | Ten v2 tags. Their names become class names in every generated client (`UsersAccountsApi`). Declared order puts "Simulation data" after "Admin"; style §5.1's proposed order differs. | open (Style §5.1 "Proposed order"; DM §8 step 6 "Left for a separate change") | Style §5.1 (lines 494-495) | `tools/openapi.yaml:17-37`; `v2/ApiV2.java:14-41` | Renaming a tag breaks pyvcell and webapp code. Order is cosmetic. | **decide** the names now (rename is free before Jan 5). Fix the order. |

### Anonymous access and limits

| ID | The default | Status | Recorded | Implemented | External impact | Recommendation |
|---|---|---|---|---|---|---|
| CD-109 | The anonymous limit numbers are published only in each `429`'s description, not in `info.description` as D20-8 says; the text is hard-coded | default ("Defaults and deviations to confirm") | AL §6.1.1 item 1 (line 814) | `vcell-rest/src/main/java/org/vcell/restq/openapi/AnonymousLimitResponsesFilter.java:39-40` | The text is copied into generated docs; every change to the numbers churns all three clients. | **change**: generic text ("see the server's published limits") or text generated from configuration. Fix the stale "4 at once" now (CD-112). |
| CD-110 | `429` and `503` with `Retry-After` are documented only on the 48 operations that allow no or optional sign-in; a login with no linked account is limited everywhere | default | AL §6.1.1 item 2 (line 817) | `AnonymousLimitResponsesFilter.java:75-77` | Unlinked logins meet an undocumented `429` on secured routes (for example `mapUser`). | **keep**. Documenting it later is additive. |
| CD-111 | The capacity `503` carries no `reason`; only `429` has `reason` (`rate`, `hourly`, `concurrency`) | default | AL §6.1.1 item 6 (line 830) | `DTO/problem/Problem.java:37-40` | Clients must handle `reason` missing on `503`. | **keep** |
| CD-112 | The spec's `429` text says "4 at once" per address; the real value is 64 (`AP:285`) since 2026-12-05 | unclear (stale text, 71 copies) | — | `AnonymousLimitResponsesFilter.java:40`; `tools/openapi.yaml:325` and 70 more | Misleads script writers. | **change** (fix list). _Done: #2538, `16d7eb2e46`._ |
| CD-113 | v1 paths now return `application/problem+json` for `429` and `503`; other v1 errors keep `VCellHTTPError` | default | AL §6.1.1 item 7 (line 832) | `vcell-rest/src/main/java/org/vcell/restq/limits/AnonymousLimitFilter.java:51` | pyvcell's v1 fallback and webapp-ng's anonymous browsing see two error shapes on v1. | **keep**, and say so in the v1 docs. v1 is retiring. |
| CD-114 | Caller classes: a login linked to several VCell users counts as linked and is never limited; a token with no issuer or subject counts as an unlinked login | default | AL §6.1.1 (line 791) | `vcell-rest/src/main/java/org/vcell/restq/limits/CallerKinds.java:97,101` | Server-side only. | **keep** |
| CD-115 | Anonymous byte reservations: charged at peak bytes; an unknown-size field reserves at most ¼ of the anonymous share (24 MB); anonymous reads hold at most 3 of the 4 secondary-storage permits | default ("Choices made in the build, for the lead architect to confirm") | AL §6.1.2 (lines 939, 975-982) | `v2/data/ByteReservations.java:86-87,424`; `v2/data/DataStorageWorkers.java:185` | Signed-out desktop and hosted-viewer users get "sign in" `413`s on large fields sooner. Settings, no client break. | **keep** |
| CD-116 | Anonymous share of in-flight bytes 96 MB of 256 MB; D20-6 said to re-size it "from field values step 1's dev counts and stage B's pod size before the cutover", and those counts are not recorded | open (the ruling depends on a measurement not yet made) | AL §8 D20-6 (line 1132) | `AP:465-467` | Whether signed-out users reach 8.1-guest parity on large 3D results (`RELEASING.md` item 13). | **decide**: run the counts before the release candidate, or record the parity gap as accepted. |
| CD-117 | Requests that match no route (`404` for an unknown path, `405`) are not charged tokens; §3.2 said every `4xx` costs one | default | AL §6.1.1 item 10 (line 843) | `AnonymousLimitFilter` (post-matching) | None. | **keep** |
| CD-118 | Signed-out desktop error reports go to v0 `POST /api/v0/contactus` with no user name; there is no v1 or v2 destination | open ("unchanged for now … needs a non-v0 destination before Phase 8") | AA §3 (line 190) | desktop calls v0 | Desktops from Jan 5 hard-code a v0 route; their reports stop when v0 retires. | **decide** the v2 destination before Phase 8. |
| CD-119 | Prod switches `QUARKUS_OIDC_APPLICATION_TYPE` to `service`, so a signed-out call to a sign-in-only v2 endpoint is `401`, not a `302` redirect | open (AA-9: "Decided for dev; prod pending … with the lead architect's OK") | AA §8 AA-9 (line 524) | configuration in vcell-fluxcd | If prod stays `hybrid`, pyvcell, webapp and hosted-viewer clients get `302`s that generated clients don't follow. | **decide**: give the OK as part of the cutover change. |

## Row counts

| Area | Rows |
|---|---|
| Data: dataset info and shared settings | 8 (CD-1 to CD-8) |
| Data: field values | 12 (CD-9 to CD-20) |
| Data: mesh | 5 (CD-21 to CD-25) |
| Data: 3D viewer | 7 (CD-26 to CD-32) |
| Data: non-spatial | 7 (CD-33 to CD-39) |
| Data: time series | 8 (CD-40 to CD-47) |
| Data: post-processing | 2 (CD-48, CD-49) |
| Documents | 20 (CD-50 to CD-69) |
| Identity and events | 12 (CD-70 to CD-81) |
| Run control and jobs | 9 (CD-82 to CD-90) |
| Exports | 10 (CD-91 to CD-100) |
| Cross-cutting | 19 (CD-101 to CD-119) |
| **Total** | **119** |
