# API v2: the hosted 3D field viewer (design)

Status: **decided 2026-12-01** (lead architect: the §9.1 defaults HV-1 to HV-17, as recommended, which decides plan §7
([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md)): option C). Built so far (§8): L1 (#2375) and V1 (#2378); the rest is not. It designs
the viewer's data layer. §9 lists every decision.

> **Amended 2026-12-06:** HV-7 (wording: VTU "built in memory, never via D21's file writes") and HV-6 / dataset-metadata Q-2 ("no raw bundle file access in v2") are superseded for the desktop transport by [`api-v2-3d-viewer-data-design.md`](api-v2-3d-viewer-data-design.md) (decided 2026-12-06): VTU is generated into pod scratch, and raw bundle file access is allowed as labelled desktop transport. The hosted viewer keeps its semantic redesign (R4, R5) for later.

**The recommendation: one viewer, one protocol, two servers.**

- **One protocol.** The viewer (`webapp-viewer/`) speaks only `/api/v2/data/...`: the general data groups (dataset
  `info`, [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md), decided; mesh, field values and
  particles, [`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md), PR #2371, decided) and the
  time-series group's two compute resources (`time-series`, `region-statistics`,
  [`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md), P-1 to P-5 decided), with one additive point variant for
  kymographs (§4). This is plan §7.2 **option C**, with the compute under the same data-area shapes.
- **Remote server:** vcell-rest, for simulations the caller can read, anonymous reads of public data per DM-22.
- **Local server:** the desktop's loopback `FieldViewerServer` serves the **same routes** over the datasets the desktop
  registers, with the code it uses today. Local runs keep working with no server at all.
- **What differs:** the base URL and the credential. Nothing else in the viewer knows which server it talks to.
- **The grid is built in the browser**, for both servers, from #2371's mesh tables.
- **CI proves the two servers agree** on shared golden files (§7).

Abbreviations: FVS = `vcell-client/src/main/java/org/vcell/client/viz/FieldViewerServer.java`, FBV =
`vcell-core/src/main/java/org/vcell/vis/sampling/FenicsBundleViews.java` (moved by L1), VJS = `webapp-viewer/viewer.js`, TS = the time-series plan, FM-n / DM-n = decisions of
#2371 / the dataset-metadata design. Line numbers are from `master` at `23220f936d`.

---

## 1. Today

- **The viewer** is `index.html` + `viewer.js` (3,708 lines), no build step, plus a ~12 MB vtk.wasm bundle
  (`webapp-viewer/README.md`). It reads `?sim=&job=` and an optional `base`, which must be an `http:` loopback origin
  (VJS:200-224); every call is `${base}${path}?sim=&job=&…` with no credential (VJS:226-233).
- **The server** is a JDK `HttpServer` bound to the loopback address (FVS:435-441), port 9124 or any free one
  (FVS:399-408), four threads (FVS:424-429). Eight routes (FVS:410-421), plain `GET`, JSON, errors as
  `{"error":…}` with 400/404/500 and 503 `busy` (FVS:2318-2341). It also serves the page itself, so page and data share
  an origin (FVS:443-468). It has no credential mechanism of its own.
- **What it serves.** Datasets the desktop registers: finite-volume / Chombo / MovingBoundary runs through the window's
  `VCDataManager`, local or remote alike (FVS:2152-2190; `PDEDataViewer.java:1758`), and FEniCSx bundles through a
  `BundleStore` (local directory or `DataServerBundleStore` over RPC; `ClientSimManager.java:1152, 1207`). A family is
  detected per dataset: bundle first, then the mesh type selects the VTU seam (FVS:174-187).
- **Heavy work** (kymographs, multi-point series on VTU runs) runs one at a time with one waiter for 30 s, else 503
  (FVS:233-276); kymographs over 500,000 samples × times answer 400 with `suggestedTstep` (FVS:323-328), which the
  viewer retries once (VJS:2376-2405).
- **Everything the viewer computes on is server-side Java in vcell-client**, but its dependencies are all in
  vcell-core: `FvLineSampler`, `FvMembraneCurve`, `BodyFittedKymograph`, `PointSeries`, `MembraneArc`, `FenicsBundleViews`
  import only `cbit.vcell.*`, `org.vcell.solver.fenics.*`, `org.vcell.util.*` and `org.vcell.vis.*` classes that live
  in vcell-core (checked by import, 2026-12-01). L1 (#2375) moved them to `org.vcell.vis.sampling` in vcell-core.

## 2. Route by route

| Today (handler) | What it does | v2 equivalent | Where the work happens, and why |
|---|---|---|---|
| `/health` (FVS:410) | `ok` | none for the viewer; ops use `/q/health` | — |
| `/info` (FVS:552; VTU :755; FEniCSx FBV:653) | times, domains, variables, solver, particle species, run name | `GET {job}/info` (DM-1) + #2371's additive `dimension`, `origin`, `extent`, `meshes`; domains from `Mesh.volumeRegions` / `membraneRegions`; run name from a `title` URL parameter the launcher passes (HV-15) | server: metadata. `info` is revalidated with `If-None-Match` to follow a live run (VJS:3423-3440 polls `/info` today) |
| `/grid` (FVS:672; VTU :888; FBV:712) | explicit points + cells of one domain, built per sim+domain from `CartesianMesh` (FVS:2240-2283) | `GET {job}/meshes/{meshId}` + `…/volume-elements` + `…/membrane-elements?columns=inside,outside,region` (#2371 #4-#6); body-fitted families: the `unstructured` mesh kind (HV-5) | **browser** (HV-4). The tables are ≈9 KB gzipped for the 3D fixture against 27 KB of RPC mesh (#2371 §1.4, FM-3); explicit points and cells are 5.7× the field they carry (`docs/3d-renderer-design.md`). Grid building is a one-off per domain, cheap in JS |
| `/field` (FVS:1236; VTU :972; FBV:751) | one variable, one time, one domain's cells, `range` | `GET {job}/field-values?variable=&timeIndex=&subdomain=` (#2371 #7), Arrow | server reads, **browser** computes `range` and the nearest-time snap (FM-4). Saved functions evaluated server-side by name (TS P-5.1), FEniCSx included (HV-6) |
| `/timeseries?points=` (FVS:1297, :1368, :1428; VTU :1034; FBV:805) | locate points, series over all times, snap onto a membrane | `GET {job}/time-series?variable=&point=…` (TS §3, P-1); `snap` on the coordinate point | **server**: one value per point per time but every saved time's block is read. Shipping every block to the browser costs times × field size (a 101-time 51×51×19 run: ≈ 40 MB) to plot a few curves. Locating on a moving mesh needs that time's mesh (TS P-1) |
| `/timeseries?cell=` (FVS:1321-1360) | series at one grid cell | `point` of kind `index` (TS P-1) | server, as above. The viewer no longer uses it (VJS:1654-1690 sends `points`) |
| `/kymograph` (FVS:1562; FV :1692, membrane :1762, VTU :1648; FBV:855) | values along a polyline × times, desktop sampling, cached (FVS:282-321) | `POST {job}/time-series/query` with a `path` point (§4.1, HV-2) | **server**: samples × times values from every saved block, the same cost argument; FV sampling reproduces the desktop's `SpatialSelectionVolume` with membrane crossings (`FvLineSampler.java:1-30`) |
| `/stats` (FVS:1933; VTU :1133; FBV:976) | min/max/mean over time per variable | `GET {job}/region-statistics?variable=&subdomain=` (TS §3, P-4) | **server**: reads every time's block for each variable; the viewer asks for at most 6 variables (VJS:3242) |
| `/particles` (FVS:1917; FBV:916) | positions at one time, strided to `max` | `GET {job}/particles?timeIndex=` (#2371 #9), Arrow | server reads, **browser** strides (FM-7) |
| `/` (FVS:421) | the page and wasm | the hosted page (§6); locally unchanged | — |

There is no standalone **locate** endpoint (HV-2): every viewer use of a located point is a series at that point, and
TS P-1's response already echoes what each point resolved to (element, position, per-point status). A 3D click is
picked in the browser by VTK.

## 3. Coverage by data family

| Family | Remote (vcell-rest) | Local (FVS) | Notes |
|---|---|---|---|
| **Finite volume** (incl. field data) | #2371 steps 5-8 + the time-series group | from the local-server step (§8 L2) | the main case; everything the viewer does |
| **Smoldyn particles** (hybrid FV runs) | #2371 #9 | L2 | FVS reads the first and last time to list species (FVS:643-662); v2: species come from `info` (D14 existence) and #9's `species` column |
| **FEniCSx bundles** (DM Q-2) | a later step (§8 R4), after the mesh kind HV-5 | L2 | `info` describes bundles (HV-6): `meshes` = one per segment, `kind: unstructured`, `location: point` on variables; ALE coordinates per time as `…/meshes/{meshId}/points?timeIndex=`. Functions need the MathDescription (`FenicsFunctions.java:37-43`); the server loads it from the database per simulation, cached (HV-6). No raw bundle file access in v2: the zarr layout is a writer format, not the contract |
| **MovingBoundary** (2D, live) | deferred (FM-9) to step R5 | L2 | one `unstructured` mesh per saved time (TS P-2 already allows a mesh per segment). Built **in memory** from the mesh objects, never by D21, which writes VTU files into storage (#2371 §1.5) |
| **Chombo** (retired, stored results) | deferred to R5, may never ship | L2 | same as MovingBoundary; FM-8 keeps its mesh on RPC. Ships remotely only if dev counts show public Chombo results worth it |
| **SpringSaLaD** | out of scope | out of scope | not drawn by this viewer; its trajectory viewer is Swing (`SpringSaladViewerRenderTest`) and its data is D8 (Bulk results) |
| **Non-spatial** | — | — | `info` has no `dimension`; the viewer says so |

**Until a family exists remotely**, the hosted viewer answers it from `info` (`format`/`kind`) with "not yet viewable
on the web; open it in VCell", before any mesh request. The local server implements every family from the switch on,
so the desktop never regresses. The `unstructured` kind is defined once (HV-5) and the local server is its first
implementation.

## 4. The compute resources

> **§4.1–§4.2's limits are superseded (lead architect, 2026-12-10, contract defaults CD-46)** by the
> [time-series design](api-v2-time-series-design.md), which built the compute resources with its own caps (TS-6: a
> 1 MB body, 64 series or regions, 65,536 points or samples, 2²⁴ result values, 2²⁷ values read, all `413`). The
> numbers below (`PathPoints` 2–64 vertices and 2–2,000 samples, `series-max-values` 500,000 with `suggestedEvery`,
> 8 variables per statistics request, a pool of 4 with a 60 s timeout, a 32 MB cache) are not built and do not apply.
> Checked the same day: the viewer's kymograph retry on `suggestedEvery` (`webapp-viewer/data.js`, `legacyRoutes`)
> runs only against the desktop's loopback `FieldViewerServer`, which still sends the stride (`suggestedTstep`);
> `v2Routes` has no kymograph or time-series route yet. When step V2 moves the kymograph to v2's line scan or time
> series, it must work within TS-6's caps, since v2 sends no `suggestedEvery`.

They are the time-series group's (TS §3), already decided in shape. This proposal adds only what the viewer needs and
the cost and concurrency rules.

### 4.1 Additions

```java
// org.vcell.api.dto.data, additive to TS §5's PointSpec union (style §6.1)
record PathPoints(String kind /* "path" */,
                  List<List<Double>> vertices,  // 2..64 dimension-length tuples, lab frame
                  PathSampling sampling,        // ELEMENTS | EVEN
                  Integer samples,              // EVEN only, 2..2,000
                  String plane)                 // 3D membrane variables: "x" | "y" | "z", the cut plane (FVS:1762)
        implements PointSpec {}
enum PathSampling { ELEMENTS, EVEN, UNKNOWN }
// ELEMENTS: one sample per element the path crosses, two at a membrane crossing (_INSIDE/_OUTSIDE), the desktop's
//           rule (FvLineSampler); a membrane variable: the membrane curve nearest the path (FvMembraneCurve)
// EVEN:     evenly spaced samples, located per time (body-fitted and moving meshes; BodyFittedKymograph)
// The response is TS's TimeSeries with one ResolvedPoint per sample, plus (additive) per-sample `arcLength`.

// TimeSeries, additive: Integer suggestedEvery — set only on a 413 too-large problem as an extension member
```

- **Why not P-3's `line` (start, end, samples).** The viewer draws polylines of up to 64 vertices (VJS:2072) and finite
  volume samples by crossed element, not evenly, to match the desktop kymograph bit for bit. `line` stays as decided;
  `path` is a second variant of the same union, not a new endpoint (style §1.3).
- **`raw=1` is dropped** (HV-3). Values outside the variable's domain are missing (style §2.3 rule 1, FM-5), with a
  per-sample `NOT_IN_VARIABLE_DOMAIN` status. The viewer's "desktop CSV" (VJS:3160-3175) is a cross-check against the
  desktop's own kymograph; that check moves into the golden tests (§7).
- **`tstep`** becomes TS's `TimeWindow.every`.

### 4.2 Limits (D-20, D-10)

| Setting | Default | Source of the number |
|---|---|---|
| `vcell.api.data.series-max-values` | points × times × variables ≤ **500,000**; over it `413 too-large` with `suggestedEvery` | FVS:323-328, the viewer's retry already exists (VJS:2390-2396) |
| points per request | ≤ **64** coordinate/index points; one `path` | `PointSeries.MAX_POINTS` (`PointSeries.java:19`), VJS:2072 |
| `region-statistics` variables | ≤ **8** per request | the viewer asks for 6 (VJS:3242) |
| `vcell.api.data.compute-workers` | **4**, a pool separate from the 16 read workers (DM-9) | a series reads every saved time; it must not starve field reads |
| per caller | **1 running + 1 waiting** (up to 30 s), per identity, anonymous per client address | FVS:233-276, which exists because the viewer sends a probe series and a kymograph together |
| `vcell.api.data.compute-timeout` | **60 s**, then `503` + `Retry-After` | the read timeout's rule (DM-9); a kymograph is ~1 s for 101 times of 101×101×36 locally (FVS:288-296) |
| cost weight (D-20) | `ceil(blocks read × values per block / 10⁶)` tokens; anonymous strictest tier | style §8.3: a kymograph must cost more than a status read |

- **Over capacity** (pool full, or waiting past 30 s): `503 service-unavailable` + `Retry-After`. **Over the caller's
  share** (a second waiter, or the D-20 bucket): `429` + `Retry-After`. `429` needs a catalogue type: proposed
  `too-many-requests` (additive; D-20 may rename it before it ships).
- **Caching.** The `GET` forms carry an `ETag` from the dataset's `resultsVersion` (DM-13). The `POST` form is not
  HTTP-cacheable; the server keeps the last results per dataset keyed by body hash + `resultsVersion` (bounded,
  `vcell.api.data.compute-cache-bytes`, 32 MB), as FVS keeps 4 kymographs per dataset (FVS:282, 299-321) because the
  viewer re-asks on a variable switched back or a line redrawn.
- **Problems** are TS §5's (`dimension-mismatch`, `mesh-changed` 409, `expression-rejected`, `too-large`) plus the
  above. A point that does not resolve is a per-point status, never a failed request (style §9.5).

## 5. The viewer's data layer

One ES module, `webapp-viewer/data.js` (no build step; `index.html` already loads `viewer.js` as a module, `index.html:237`), owns every request. The rest
of VJS asks it for typed results and never builds a URL.

| Concern | Design |
|---|---|
| **Base URL** | `api` parameter = an origin, default the page's own. Allowed: the page's own origin, or an `http:` loopback origin (keeps VJS:200-224's guard against crafted links). The dataset is `sim` + `job` as today |
| **Credential** | a provider function: local, the launch token (§6.1) as `Authorization: Bearer`; remote, Auth0 (§6.2) or none (anonymous). One code path, the provider differs |
| **Formats** | `Accept: application/vnd.apache.arrow.stream, application/json;q=0.5` for field values, element tables, particles and large series (FM-1); JSON for `info`, mesh structure, statistics. Arrow read with the `apache-arrow` JS package, vendored and pinned like `vendor/vtk.umd.js`. If FM-1 is not adopted, JSON only, under #2371's 100,000-value cap (FM-2) |
| **Caching** | the browser's HTTP cache does the `ETag` revalidation (`private, no-cache`, DM-13); the module keeps a small LRU of decoded arrays keyed by `valuesVersion` / `meshVersion` so a scrub back is free; meshes per (`meshId`, `meshVersion`) |
| **Errors** | branch on problem `type`: `not-found` → "not found or not shared with you" (and offer sign-in when anonymous); `no-results` → "no results yet"; `not-authenticated` → sign in; `service-unavailable` / `too-many-requests` → wait `Retry-After`, retry once, then say so; `too-large` with `suggestedEvery` → retry once with the stride (today's behaviour, VJS:2390-2396); `mesh-changed` → re-read `info`; `validation-failed` → show `errors[]`. Unknown types fall back on status (style §9.3) |
| **Not used** | `412` (the viewer never writes, so never sends `If-Match`); `410` (it polls `info`, not the event log) |
| **Aborts** | every request takes an `AbortSignal`, as probes and kymographs already do (VJS:1654-1690, 2376-2405) |
| **Live runs** | poll `info` with `If-None-Match` while `GET /api/v2/simulations/{id}/run-status` (run-control design #4) says running (HV-14) |

**The grid builder** (`webapp-viewer/grid.js`) ports `CartesianMeshMapping.fromMeshData` (449 lines,
`vcell-core/.../vis/mapping/vcell/CartesianMeshMapping.java:19`) to JS: whole-voxel cells of one subdomain from the
`volume-elements` region column, membrane quads (3D) or segments (2D) from `membrane-elements` `inside`/`outside`,
cells in ascending element index so `field-values?subdomain=` aligns cell for cell (#2371 §2.4). Its output feeds the
existing `buildGrid` (VJS:518) unchanged, so smoothing stays bit-identical to the pyvcell reference
(`webapp-viewer/README.md`, "What it does").

## 6. The two servers

### 6.1 Local: `FieldViewerServer`

- **Routes.** It adds `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/…` for the resources of §2 and
  `GET /api/v2/simulations/{simulationId}/run-status`, keyed by its registered datasets (`simulationId` = today's
  `sim` key). A dataset it has not registered is `404 not-found`. It answers only what the viewer uses; any other v2
  path is `404 about:blank` (style §9.3).
- **Identical bytes.** Handlers map domain objects with the **same mappers** vcell-rest uses (`vcell-api-mapping`,
  already on the client's classpath through `vcell-apiclient`, `vcell-apiclient/pom.xml:120`) and write with the same
  JSON settings and Arrow writer, moved into `vcell-api-mapping` so neither server owns them. The **readers differ**:
  `VCDataManager` / `BundleStore` locally (FVS today), `DataSetControllerImpl` remotely (DM-10). The sampling classes
  (`FvLineSampler`, `FvMembraneCurve`, `BodyFittedKymograph`, `PointSeries`, `MembraneArc`, and the bundle logic of
  `FenicsBundleViews`) are in vcell-core (`org.vcell.vis.sampling`, moved by L1, #2375), so both servers run them.
- **Loopback credential (HV-8).** A random 256-bit token per server start. `viewerUrl` (FVS:474-480) puts it in the URL
  **fragment** (`#token=…`), which the browser never sends to a server or in `Referer`; the viewer sends it as
  `Authorization: Bearer`. v2 routes refuse a missing or wrong token with `401 not-authenticated`. As built in L1 (#2375),
  today's routes answer a non-loopback `Host` with `403`, the page's own files included. _Decided 2026-12-02 (lead
  architect): the local server answers `403` for a non-loopback `Host` on **all** routes, the v2 routes of step L2
  included._ (This said before: "the v2 routes' code for it is pending the lead architect's decision (default `403`)".) v2 routes send no CORS headers except for the configured developer viewer origin
  (`PropertyLoader.fieldViewerUrl`, FVS:476). The static page needs no token. The page keeps the token per API origin
  and sends it only to the origin it was issued for. When the browser is launched through `xdg-open` or a similar
  helper, the URL, fragment included, can briefly appear in the process list, where other local users of a shared
  machine can see it; the token lasts for the server's run, and the server's refusal of other `Host`s and origins
  still applies.
- **Concurrency.** `heavy` (FVS:233-276) stays, now answering `503` + `Retry-After` problems. Local limits are the
  desktop's own (no D-20 tier).
- **Old routes (HV-9).** Kept, unchanged, until the viewer switches; removed in the release after. The page and the
  server ship together in the installer (`docker/build/Dockerfile-clientgen-dev`, every page module, checked in CI by
  `webapp-viewer/scripts/check-installer-files.mjs`), so the overlap only serves a
  developer pointing an older page at a newer client.
- **The desktop keeps the loopback for remote runs too** (HV-12): it already holds the user's session and reads through
  its facade, which itself moves to v2 (#2371 §6.1). The hosted viewer is for the web.

### 6.2 Remote: vcell-rest

- Serves the §2 resources in the data area (DM-10, DM-18). Access is `AccessPolicy.canReadResults` before any storage
  read (#2371 §4.1); anonymous reads per DM-22, **off on prod until D-20** exists, so the hosted viewer is
  sign-in-only on prod until then.
- **Sign-in (HV-11).** The page uses `@auth0/auth0-spa-js` (vendored, pinned), authorization code + PKCE with the
  webapp's public SPA client and the site origin as audience, exactly as Swagger UI does
  ([`swagger-ui-sign-in.md`](swagger-ui-sign-in.md)); in-memory token cache. Callback `<site>/viewer/` is added to the
  client's Allowed Callback URLs, the one manual Auth0 step. Anonymous by default, "Sign in" when a read answers
  `not-found` anonymously.

### 6.3 Hosting the page (HV-10)

- **Same origin as the API**, path `/viewer/`, served by the **webapp's nginx image** (`webapp-ng/Dockerfile-webapp:29-31`,
  `nginx-custom.conf`): one `location /viewer/` block, the `webapp-viewer/` files copied in at build. Same origin means
  no CORS and the webapp's `/api/*` token rules (`webapp-ng/src/app/app.module.ts:73-85`) apply unchanged. The ingress
  sends non-API paths to the webapp (vcell-fluxcd; to confirm per site when R3 is built).
- **The wasm bundle** (~12 MB `.tar.gz`, fetched by `scripts/fetch-vtk-wasm.mjs`) is served under a versioned path with
  `Cache-Control: public, max-age=31536000, immutable`, so a visitor downloads it once per bundle release. It stays off
  the Angular build: it is copied, not compiled (the README's reason for leaving `webapp-ng`).
- **Browser support** is unchanged: JSPI and WebGL 2 (Safari 26, Chrome/Edge 137+, Firefox 153+; README table);
  `missingBrowserSupport` (VJS:3618) already explains itself. A non-JSPI build is not planned.
- **Entry points:** webapp-ng adds "View in 3D" on a simulation with spatial results, linking
  `/viewer/?sim=<simulationId>&job=<n>&title=<name>`.

## 7. Tests

1. **Golden agreement (CI, HV-16).** One set of golden answers, recorded as text (lengths, element counts, region
   tables, SHA-256 of each array's little-endian bytes, NaN and missing counts, problem types), for the viewer's
   requests over the field viewer's fixtures (`webapp-viewer/test/README.md` lists them: `fv2d`, `fv3d`,
   `fvMembrane3d`, `fvHybrid`, the FEniCSx and VTU runs). Two tests compare against it: a vcell-client test against
   FVS (`FieldViewerFixtureServer`), and a vcell-rest `@QuarkusTest` against the same datasets in its test storage.
   Families a server does not serve yet are listed as expected `unsupported` per server, so the gap is explicit and
   closing it changes a file. **Negative controls**, run once: a mapper that orders volume values y-fastest, and a
   writer that drops the validity bitmap; both must fail. This is plan §7.3's "two pipelines must agree" in CI.
2. **Desktop parity.** The kymograph goldens the browser tests use (`vcell-client/src/test/resources/.../viz/kymo/`)
   checked against `path` + `ELEMENTS` answers in Java, replacing the browser's raw-CSV cross-check (HV-3).
3. **Grid builder.** For every fixture, `grid.js`'s points and cells equal `CartesianMeshMapping`'s exactly (a Node
   test fed the mesh tables and the Java output as JSON).
4. **Data layer.** Node unit tests against a stub server: every problem type of §5, `Retry-After`, `suggestedEvery`,
   `304`, Arrow and JSON decode of the same field, both credential providers, the `api` origin guard.
5. **Browser tests** (`webapp-viewer/test/`, Playwright, three engines) run unchanged against the local server's v2
   routes. They are not in CI today (`.github/workflows/` has only the bundle fetch, `CI-full.yml:221-224`); add them as
   a non-required job.
6. **Dev-gated live test** (`VCELL_LIVE_VIEWER_TEST`, the `LiveVCInfoContainerRoundTripTest` pattern): a public
   simulation on dev opened anonymously at `https://vcell-dev.cam.uchc.edu/viewer/`: render, probe, kymograph, stats;
   timings recorded beside #2371's §7.4 budget.

## 8. Build plan

Each step is one PR. "Needs" names what must be merged first; L = local, R = remote, V = viewer.

| # | Step | Needs |
|---|---|---|
| V1 | Data layer (`data.js`) over **today's** routes; `grid.js` port with its golden test, fed today's `/grid` as the reference. **Built in #2378** | nothing |
| L1 | Move the sampling classes to vcell-core; loopback token (HV-8) on today's routes. **Built in #2375** | nothing |
| L2 | FVS serves the v2 routes, every family, through `vcell-api-mapping`; `unstructured` mesh kind DTOs (HV-5) and `PathPoints` (§4.1) | #2371 steps 2-3 (Arrow writer, DTOs, mappers); TS DTOs |
| V2 | Viewer switches to v2 (local); golden files recorded from L2; browser tests on v2 | L2, V1 |
| L3 | Remove the old routes | one release after V2 |
| R1 | vcell-rest: mesh, field values, particles | #2371 steps 5-8 |
| R2 | vcell-rest: `time-series`, `region-statistics` with `path`, limits of §4.2 | the time-series group (R1's data store) |
| R3 | Hosting (§6.3), sign-in (§6.2), webapp-ng link; golden test on vcell-rest (§7.1); live test on dev | R1, R2, V2 |
| R4 | FEniCSx remotely: bundles in `info`, `unstructured` meshes, server-side functions (HV-6) | R3 |
| R5 | MovingBoundary (and Chombo, if counted worth it) remotely, built in memory | R4; FM-9 revisited |

V1 and L1 can start now; L2 starts when #2371's step 3 lands; nothing in #2371 waits on this design. Prod exposure
follows the release plan (plan §5.1) and DM-22: anonymous hosted viewing on prod waits for D-20. _Decided 2026-12-03
(lead architect, decision F):_ D-20 is a build step of plan Phase 3 (limits and quotas for anonymous reads), built
ahead of R3's anonymous reads; it is a prerequisite for turning anonymous data reads on in prod.

## 9. Decisions

### 9.1 Decisions (recommended defaults, decided by the lead architect 2026-12-01)

| # | Decision | Default | Why | Status |
|---|---|---|---|---|
| HV-1 | Plan §7.2 option | **C**: general data groups + the time-series group's compute, one protocol on two servers. **A rejected**: a viewer-only resource family duplicates the data groups, keeps JSON points-and-cells, and puts grid building in rest pods; its one strength (one implementation of sampling) is kept by moving that code to vcell-core. **B rejected as pure**: series and kymographs in the browser need every saved block shipped (§2), and FEniCSx functions need the MathDescription. **D rejected for now, spike kept** (`tools/geometry-server/`): no slicing or volume work, Python VTK on the read path, 2-4 s per field (`docs/3d-renderer-design.md`); revisit only for a light preview product (thumbnails of published models) | §2's volume and CPU arguments; the settled renderer decision (`salad-3d-renderer-design.md` §8.13) | decided (default) |
| HV-2 | Compute endpoints | TS's `time-series` and `region-statistics`, plus an additive `path` point variant; **no** viewer-only endpoints, **no** standalone locate | TS P-3 already folds kymographs into time series; P-1's echo is the locate result | decided (default) |
| HV-3 | Values outside the domain in series | missing, with per-point status; `raw` dropped | style §2.3, FM-5; the raw view only served a desktop cross-check, now a Java test | decided (default) |
| HV-4 | Grid construction | in the browser: a JS port of `CartesianMeshMapping`, golden-tested exactly; not `vtkThreshold` on labels | exact parity with today's grids and the smoothing golden; threshold cells differ at domain edges and would need a new golden | decided (default) |
| HV-5 | Body-fitted meshes | an additive `unstructured` `MeshKind` (#2371 FM-3): `points` (float64 x,y,z) and `cells` (VTK connectivity, offsets, types) tables; `location` (`cell`/`point`) on field values; ALE coordinates per time | one representation for FEniCSx, MovingBoundary, Chombo; it is what the viewer already draws | decided (default) |
| HV-6 | FEniCSx (DM Q-2) | `info` describes bundles (meshes per segment, `location: point`); no raw bundle file access in v2; saved functions evaluated server-side from the stored MathDescription, cached per simulation | one `info` for every dataset; the bundle layout stays a writer detail; TS P-5.1 | decided (default); superseded for the desktop 2026-12-06 (api-v2-3d-viewer-data-design.md). |
| HV-7 | VTU families remotely | deferred to R5, built in memory, never via D21's file writes; the hosted viewer says "open in VCell" until then | FM-8, FM-9; read-only data pods (DM-18 stage B) | decided (default); superseded for the desktop 2026-12-06 (api-v2-3d-viewer-data-design.md). |
| HV-8 | Local credential | per-start random token in the URL fragment, `Bearer` header, loopback `Host` check (`403` for a non-loopback `Host` on all routes, v2 included; decided 2026-12-02), no wildcard CORS on v2 routes | the v2 routes carry the user's data; a credential costs one header | decided (default) |
| HV-9 | Old local routes | kept until V2, removed one release later | page and server ship together | decided (default) |
| HV-10 | Hosting | webapp nginx, `/viewer/`, same origin; wasm immutable-cached | no CORS; no Angular build cost | decided (default) |
| HV-11 | Remote sign-in | auth0-spa-js PKCE with the webapp's SPA client; anonymous by default | the Swagger UI precedent; one Auth0 callback added | decided (default) |
| HV-12 | Desktop and remote runs | the desktop keeps opening its loopback viewer for remote runs | no browser sign-in from the desktop; the facade already reaches v2 | decided (default) |
| HV-13 | Wire format | Arrow for arrays (FM-1), JSON otherwise; `apache-arrow` JS vendored | the same bytes as every other v2 client | decided (default) |
| HV-14 | Live runs | poll `info` with `If-None-Match` while run-control's `run-status` says running; the local server serves that one path | no viewer-specific status; replaces FEniCSx `status` in `/info` (FBV:663) | decided (default) |
| HV-15 | Run title | a `title` URL parameter from the launcher, shown as text; else the simulation id | names are core data the data area does not carry | decided (default) |
| HV-16 | Agreement check | one golden set, two tests (vcell-client, vcell-rest), explicit `unsupported` entries | the two servers run in different CI jobs; goldens make drift a diff | decided (default) |
| HV-17 | `429` type | new catalogue entry `too-many-requests` (429) | style §8.3 requires 429; the catalogue has none | decided (default) |

### 9.2 Open questions

None without a default. HV-1 is the plan §7 decision (option C); HV-6 answers the dataset-metadata design's Q-2; HV-5
and HV-7 extend #2371's FM-3 and FM-9 and were decided together with them, 2026-12-01.
