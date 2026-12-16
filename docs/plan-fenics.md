# Plan — FEniCSx as a VCell solver (VCell Java side)

**Status:** planning (2026-09-22). This is a living plan: tick PRs off as they merge. The
solver itself lives in [virtualcell/vcell-fenics](https://github.com/virtualcell/vcell-fenics); its
side of the contract is done, and its tracker is
[`docs/integration/vcell-solver-integration.md`](https://github.com/virtualcell/vcell-fenics/blob/main/docs/integration/vcell-solver-integration.md).

## Context

vcell-fenics already runs as a VCell solver on its own side (PRs #147–#157). It takes the
SimulationTask XML and writes a VTU + zarr results bundle. It speaks VCell's status protocol:
`[[[progress/data]]]` on stdout, or REST WorkerEvents through a Langevin-style messaging config. It
accepts `-tid N`, and its image and SIF are on GHCR. Nothing in this repo knows it exists yet.

The contract is fixed by vcell-fenics
[ADR 010 (results bundle)](https://github.com/virtualcell/vcell-fenics/blob/main/docs/decisions/010-results-bundle-vtu-zarr.md)
and [ADR 011 (solver contract)](https://github.com/virtualcell/vcell-fenics/blob/main/docs/decisions/011-vcell-solver-contract.md);
ADR 011 §6 lists the Java follow-up this plan sequences. It runs as a series of small PRs
against `virtualcell/vcell`, plus one against `vcell-fluxcd`.

Decisions taken:
- **Desktop first:** a Docker quick-run plus the local field viewer, all verifiable on a developer
  machine. HPC comes second.
- **Gated** behind a property until viewing works end to end.
- **MPI later.** The first HPC pass is single-rank.

## Conventions

- Each PR below is its own branch off `master`, and each merges with a merge commit.
- Build and test per [`BUILDING.md`](BUILDING.md) (Java 17). Run per-module tests with
  `mvn test -pl <module> -Dtest=…`.
- Mirror progress in the vcell-fenics tracker.
- Line numbers below are approximate, taken from `master` at `925d63a83e`.

## PR V0 — this plan ✅ (#2084)
- `docs/plan-fenics.md`.

## PR V1 — registration (gated, no user-visible change) ✅ (#2085)
Templates: `MovingBoundarySolver` for shape, and `LangevinSolver` for the messaging config and
`--vc-*` argv (both on `master`).

**Solver definition**
- `vcell-core/.../solver/SolverDescription.java`: add `FEniCSx`.
  - Database and short name `FEniCSx`.
  - Features `{Feature_Spatial, Feature_Deterministic}`.
  - `SupportedTimeSpec.DEFAULT_EXPLICIT_UNIFORM`.
  - KiSAO `"KISAO"` placeholder; long description `SolverLongDesc.FENICSX`.
  - Add an `isFenicsSolver()` helper.
  - No native `SolverExecutable`.
- `SolverExecutable.java`: add no entry. `canQuickRun` needs a branch for FEniCSx instead (`getExes`
  would throw `UnsupportedOperationException` on null).

**Solver class**
- New `vcell-core/.../solvers/FenicsSolver.java extends SimpleCompiledSolver`.
- `initialize()` writes `SimID_*_.fenicsMessagingConfig` when messaging is on. Put it in the same
  properties format as `LangevinSolver.writeLangevinMessagingConfig`, which is what `status.py`
  parses. Add the extension constant to `SimDataConstants`.
- `getMathExecutableCommand()` returns `vcell-fenics --simtask <simtask.xml> --out <userDir>` plus
  either `--vc-send-status-config=<cfg>` or `--vc-print-status`.
  - The simtask file already exists: `SolverFactory.createSolver` writes it.
  - The server appends `-tid N` itself, and the CLI accepts it.
- `getApplicationMessage()` parses `data:`/`progress:`, copied from Langevin.
- A launcher hook (e.g. a settable `commandPrefix`) lets V2 wrap the argv in `docker run …`. HPC
  doesn't need it: SlurmProxy adds its own container prefix.

**Factory and gate**
- `SolverFactory.java`: add a `FACTORY.put(FEniCSx, …)` entry.
- **Gate:** add a `vcell.fenics.enabled` property (default false) to `PropertyLoader`. Filter FEniCSx
  out of the solver combo box (`SolverTaskDescriptionAdvancedPanel` ~l.343, next to the deprecated
  filter) and out of `canQuickRun`/`canServerRun` while it is off.

**Tests**
- Extend `SolverDescriptionRegression` (db-name/label round-trips; check `diffSupportingMath` for the
  new spatial member).
- A `FenicsSolverTest` for the argv in both messaging modes and for the config file contents.

## PR V2 — desktop Docker quick-run ✅ (#2086)

**Found while building V2 (vcell-fenics side), both resolved 2026-09-22:**
- The image and SIF packages were **private** on GHCR, because the vcell-fenics repo is private.
  Both packages are now public, and anonymous pulls work.
- The image was **linux/amd64 only**. `ARM64_RUNNER=ubuntu-24.04-arm` is now set on vcell-fenics, so
  the image is multi-arch (amd64 + arm64) and Apple-silicon desktops run it natively. V2's
  `linux/amd64` fallback remains for any image that lacks a native build.

**Container runner**
- New small `ContainerRunner` utility in vcell-core/`org.vcell.util.exe`.
- It finds `docker` through `ResourceUtil.getExecutable` (VCellConfiguration → PATH), then checks the
  daemon with `docker info`.
- Image comes from the property `vcell.fenics.image`, default a pinned `ghcr.io/virtualcell/vcell-fenics:<sha>`.
- It builds `docker run --rm -v <simdir>:<simdir> [--user uid:gid on unix] <image> vcell-fenics …`.
  The entrypoint already takes this form.

**Quick-run wiring**
- `ClientSimManager.createQuickRunSolver` (~l.1091): for FEniCSx, skip `prepareSolverExecutable` and
  install the docker prefix on `FenicsSolver`.
- `SimulationListPanel.canQuickRun` (~l.1058): allow FEniCSx when the gate is on and Docker is present.
  Otherwise show an explanatory message.
- **First pull:** `docker image inspect`, and if the image is missing, run `docker pull` in an
  `AsynchClientTask` with a progress dialog before starting the solver.

**Results and cleanup**
- Results: until V3, finishing a FEniCSx quick run reports the bundle path instead of calling
  `showSimulationResults0`. That call would fail in `SimulationData`, which looks for the `.log`.
- Cleanup: `ResourceUtil.getLocalSimDir` (~l.321) must delete `SimID_*.fenics/` directories
  recursively. `File.delete()` fails silently on a non-empty directory.

## PR V3 — viewing FEniCSx bundles in the field viewer (local)
Split in two:
- **V3a** ✅ (#2087): the `VtuGridParser` fixes, plus `org.vcell.solver.fenics.FenicsBundle`, the
  bundle reader. It lives in vcell-core so the data server can reuse it in V5. Both are tested
  against real bundles.
- **V3b** ✅ (#2088): a bundle data source in `FieldViewerServer` (`FenicsBundleViews`), point data in
  the endpoints and in `webapp-viewer`, and the entry point: a finished FEniCSx quick run opens the
  browser viewer. The dimension fix belongs in the bundle's `/grid` (from gdim), not in
  `handleGridVtu`, whose producers never send a 3D surface.

**`VtuGridParser` fixes** (`vcell-client/.../viz/`)
- Add `VTK_LINE` (length measure, picking).
- Compute triangle/polygon area and pick in 3D, instead of the shoelace formula that drops z.
- Reject a VTU with a `compressor` attribute instead of misreading it.
- In `handleGridVtu`, report `dimension` from the domain's gdim so a 3D membrane isn't reported as 2D.

**Bundle reader**
- New `FenicsBundle` in `vcell-client/.../viz/` (or vcell-core, if the data server needs it in V5).
- Reads the manifest from `.zattrs` and rejects a newer `schema`.
- Row counts come from `times`, never from array shapes.
- Chunks: a hand-rolled zarr v2 read (`.zarray` JSON, `"<row>.0"` chunk files, `Inflater`,
  little-endian f8, NaN fill). No zarr library exists in the poms, and ADR 010 planned for this.
- Handles only the one-segment case now, but parses `segments`/`prefix` so a segmented bundle can
  follow.

**`FieldViewerServer`**
- Extract a small data-source interface from the `DataSource` record and its branches.
- Add a `BundleSource`: fixed profile → STATIC-like, segmented → TIME_VARYING keyed by segment.
- Endpoints:
  - `/info` lists point variables.
  - `/field` returns `"location":"point"`.
  - `/timeseries` interpolates within the located cell.
  - `/stats` reads the precomputed `stats/` array and adds a `total` field.

**`webapp-viewer/viewer.js`**
- Branch on `field.location === "point"`: `getPointData().setScalars` and
  `setScalarModeToUsePointData`.
- Point-aware readout and stats.
- Render line cells for 2D membranes.
- Check the vtk.wasm calls with `probe.html`.

**Entry point**
- For FEniCSx sims, "results" registers a `BundleSource` for the local simdir and opens the browser
  viewer directly, bypassing `PDEDataViewer`.
- The FEniCSx gate implies `vcell.fieldViewer.enabled` for this path.

**Fixture**
- A small bundle generated by `vcell-fenics --simtask tests/fixtures/simtask/…` and committed under
  `vcell-client/src/test/resources/`.
- Unit tests for the reader, the parser fixes and the endpoint JSON.

## PR V4 — HPC, single rank (vcell + vcell-fluxcd) — ✅ vcell #2089; vcell-fluxcd #56 (dev) awaits a dev deploy
As built:
- The FEniCSx image properties are **optional** in `SlurmProxy`: a site without them refuses the
  solver. So they are not added to `HtcSimulationWorker`'s required list.
- The server-side bundle cleanup is in `DBBackupAndClean.deleteFileAndLink` and `ResultSetCrawler`.
  (The legacy Amplistor object store it also used to clean has since been removed.)
- The vcell-fenics image is now **multi-arch** (linux/amd64 + linux/arm64, native arm64 runner),
  so Apple-silicon desktops run it natively. The SIF stays amd64.

**vcell**
- `PropertyLoader`: add `htc_vcellfenics_apptainer_image` / `htc_vcellfenics_solver_list`, declared
  so the `VCELL_HTC_VCELLFENICS_*` env names are recognised.
- `HtcSimulationWorker` required-property list (~l.463–526).
- `SlurmProxy.generateScript` (~l.941–955): add a fourth `else if` branch and update its error message.
- Test: a `SlurmProxyTest` case plus a golden fixture under `slurm_fixtures/fenicsx/` (simtask and the
  expected `.slurm.sub`).
- Docs: `docs/apptainer-image-build.md`, with vcell-fenics as an independently-tagged image.
- Server cleanup: `DBBackupAndClean.deleteFileAndLink` and `ResultSetCrawler` must delete `.fenics/`
  directories recursively.

**vcell-fluxcd** (separate PR)
- Add `VCELL_HTC_VCELLFENICS_APPTAINER_IMAGE` and `_SOLVER_LIST=FEniCSx` to `submit.env` for **every**
  site (dev, stage, prod, island, remote). The prepull job treats an empty value as fatal.
- Add the variable to `SIF_VARS` in `kustomize/base/vcell-sif-prepull-job.yaml`.
- Check the SIF size against the 4Gi `emptyDir`/ephemeral limits and raise them if needed.

**Verify on dev:** deploy, run a FEniCSx sim from a client pointed at dev, and watch STARTING → PROGRESS
→ COMPLETED. The CLI sends 1003 itself, and the bundle lands in the user dir.

## Later (each its own PR, sequenced after V4)
- **V5, remote viewing ✅ (#2090):** built as the RPC `DataSetController.getFenicsBundleFile(vcdID, path)`,
  a default method implemented on the local and messaging paths. Reads go through a `BundleStore`
  (a directory, or the data server via `DataServerBundleStore`, cached). A server-run FEniCSx sim's
  results open in the field viewer. Access follows the data server's existing read policy; the
  bundle lookup confines paths to the bundle. Originally planned as: a `DataSetController` RPC (or vcell-rest route) that serves bundle files by
  relative path, plus a remote `BundleSource` so server-run results open in the field viewer.
- **Geometry check ✅ (#2091),** found by trying a desktop Quick Run. FEniCSx refuses non-analytic
  and non-2D/3D geometries as ERROR issues (`FenicsSolver.unsupportedReasons` →
  `Simulation.gatherIssues`), so the run stops before a container starts. A failure shows only the
  solver's `error:` line.
- **Run phases in the status:** a FEniCSx run sat at "0%" while it meshed and JIT-compiled. vcell-fenics
  (ADR 011 §4) now names its phase — `loading model`, `meshing`, `compiling`, `solving`, `writing
  results` — as `[[[progress:<phase>:NN.N%]]]` locally and as `WORKEREVENT_PROGRESS|<phase>` in a
  PROGRESS event's status message remotely; older VCells parse both as plain progress.
  `FenicsSolver.getProgressMessage` turns the marker into a progress `SimulationMessage` with the phase;
  the quick-run dialog and the simulation list's progress bar show it ("meshing", "solving 37%")
  through `SimulationMessage.getProgressPhase` / `SimulationStatus.getRunningPhaseDisplay`; and
  `SimulationJobStatus.isSupercededBy` lets a new phase at unchanged progress through.
- **V6, UI and options:**
  - `FenicsSolverOptions` wired through `SolverTaskDescription` / `XMLTags` / `Xmlproducer` /
    `XmlReader` / VCML. Copy the VCML shape from `SundialsPdeSolverOptions`, not MB, whose `getVCML`
    never writes `EndBlock`. Keep it small: `taskDesc` is `varchar2(4000)`.
  - A self-hiding options panel in `SolverTaskDescriptionAdvancedPanel`.
  - FEM mesh size in `MeshTabPanel`.
  - Estimates in `checkSimulationParameters`.
- **V7, MPI:** emit `--ntasks` in `slurmScriptInit`, wrap with `srun --mpi=pmi2` / in-container
  `mpiexec` from `ncpus`, and add fixture tests.
- **Flip the gate on** ✅ (2026-09-26, after V3 and V4 ran end to end on dev): `vcell.fenics.enabled` and
  `vcell.fieldViewer.enabled` default to true in `PropertyLoader`. The installer's `vmoptions.txt`
  carries both as `true` so a user can find and turn them off, and vcell-fluxcd sets
  `VCELL_FENICS_ENABLED` / `VCELL_FIELDVIEWER_ENABLED` for the services. Release-notes entry: the
  CHANGELOG's `[Unreleased]` section.
- **pyvcell:** a `FenicsResult` beside `Result`/`MovingBoundaryResult` (port
  `vcell_fenics/results/reader.py`, adding segment handling), and upstream the SimulationTask reader.

## Moving boundaries (M1–M5)

**Why.** VCell's moving-boundary applications list only the native MovingBoundary solver, although
the FEniCSx ALE backend solves these problems and is cross-validated against mbsolver. The solver
path refuses them today, so they aren't silently solved on the initial shape. M1–M4 are vcell-fenics
PRs, tracked in its
[integration tracker](https://github.com/virtualcell/vcell-fenics/blob/main/docs/integration/vcell-solver-integration.md#moving-boundaries-m1m5).
M5 is here.

**Scope of the first pass** (decided 2026-09-22):
- 2D, with species in the **moving interior volume** only (e.g. a cell carrying its cytoplasm, with
  an empty exterior).
- **Remeshing included:** a new bundle segment per remesh.
- **Species-dependent front velocities allowed** (explicit one-step lag), cross-validated against
  mbsolver.
- Membrane species on a moving front come in a later pass.

**Second pass** (vcell-fenics 0.2.0, ADRs 013 and 014): 2D and 3D; diffusing species on the moving
membrane, which dilute with it (the math states `MembraneSubDomain` `Dilution`, vcell#2211), and in
any compartment, each at rest while the mesh follows the membrane. `FenicsSolver` still refuses
non-diffusing species, image geometries, more than one moving membrane, and membrane species whose
math does not state `Dilution`.

**vcell-fenics**
- **M1 — bridge.** Read `MembraneSubDomain/<Velocity>` from the SimulationTask. pyvcell drops it; it
  is e.g. `sobj_cell1_ec0_velX` → `sproc_0.velocityX` → `sin(t)`. Attach it as prescribed motion on
  the interior compartment (v = v_b), and replace the blanket refusal with specific ones. Also fixes
  an identifier-regex bug in function inlining.
- **M2 — results bundle.** Per-row node coordinates (`_coords`) and a new segment per remesh, as ADR
  010 already reserves: writer, recorder (per-row domain measure), reader, and PVD export.
- **M3 — runner.** A moving path using backward Euler with remeshing (`backend/ale.py`), advancing
  `sim.t` (the ALE drivers didn't, so `sin(t)` froze at t = 0).
- **M4 — cross-validation against mbsolver:** translation, a remeshing expansion, and a
  species-dependent velocity. It publishes a new image.

**vcell**
- **M5 — offer and view:**
  - `Feature_Moving` on `SolverDescription.FEniCSx`, so it's listed for moving-boundary
    applications.
  - `FenicsSolver.unsupportedReasons` mirrors M1's refusals: 2D, interior-only species.
  - `FenicsBundle.coords(domain, row)` reads `_coords`.
  - `FenicsBundleViews` serves each row's geometry for an ALE segment (`geometryId …@t<row>`, which
    the viewer's body-fitted path already re-fetches), locates time-series points in each row's
    mesh, and uses the measure per row.
  - Bump the default image and the vcell-fluxcd pin to the M4 image.
- **Verification:** a moving-boundary application lists FEniCSx; a desktop Quick Run → the browser
  viewer shows the moving mesh while scrubbing time.
- **Status (2026-09-23):** M1–M4 merged in vcell-fenics (#160–#163). VCell's semantics turned out to be
  lab-frame ("swept") species, not carried: the front moves and a species without its own velocity stays
  put in the lab, so M3 transports it relative to the ALE mesh (the mesh velocity is bookkeeping and
  cancels out). M5 is in review: the tests use two real moving bundles (a translation, and a remesh
  across two segments), and the default image is `sha-bfdf853`.

## Image geometries (I1–I6)

VCell image-based geometries (segmented 2D/3D label images, 16 % of the corpus) are realized by vcell-fenics
as smoothed, body-fitted meshes with any topology — nested regions, regions cut by the image edge, and
junctions where three subvolumes meet (vcell-fenics ADR 012; PRs #168–#173). On VCell's tutorial image a
nucleocytoplasmic-exchange model agrees with fvsolver to 1.7 % in the nuclear filling curve and 0.8 % in the
cytosolic field (vcell-fenics `cross_validation/README.md`).

- **I6 (here):** `FenicsSolver.unsupportedReasons` accepts image subvolumes. It still refuses CSG, and
  image geometries in moving-boundary applications. The default image is `sha-cf08ec2`: the first that realizes
  images is `sha-a651c4b`, and `sha-cf08ec2` fixes a segfault it had meshing 3D images on Linux.
  *(2026-12-11: superseded. The default image is now the release `vcell-fenics:0.3.0`, which also runs moving
  boundaries on image geometries (vcell-fenics ADR 025), so image geometries in moving-boundary applications are
  no longer refused, except a 3D image with species outside the moving compartment or on its membrane, which
  vcell-fenics 0.4.1 runs too: see V-3D.)*

## 3D moving boundaries (V-3D)

The cleavage furrow in 3D: a sphere pinched by an axisymmetric contractile ring, solved by vcell-fenics's 3D
moving-boundary path (PRs #176–#178: 3D ALE, 3D remeshing, verification against the exact waist motion).

- **Math:** `MembraneSubDomain` carries `velocityZ` (VCML, the XML `<Velocity><Z>`, math comparison), and
  `DiffEquMathMapping` generates it on 3D geometries (it had refused anything but 2D).
- **Solvers:** FEniCSx accepts 3D moving boundaries on analytic geometries. The native Moving Boundary solver
  writes a 2D (x/y) input only, so it is refused for 3D with an ERROR issue (`MovingBoundary_Dimension_NotSupported`).
- **GUI:** the kinematics parameter table shows the Z components on 3D geometries.
- **Tests:** `FenicsSolverTest` reads the task the client generated for the "Furrow 3D" application, checks
  the `<Z>` survives an XML round trip, and checks that the Moving Boundary solver is refused.
- The default image is `sha-7790431`: after `sha-8360060` it adds **models with any number of compartments
  and membranes** (a nucleus in a cytosol in extracellular space, touching cells), membrane species
  beside a compartment with no species, subvolumes that touch the domain box, and per-compartment box-face
  boundary conditions (vcell-fenics #203, #204, #206, #207). Before it, `sha-8360060` added region sizes (`vcRegionVolume` /
  `vcRegionArea`), non-diffusing species (buffers, gating variables), a live simulation time, VCell's
  per-face reservoir BCs, and a clear refusal of FastSystem models (vcell-fenics #201, #202). Before it: the 3D remesh fallback of `sha-479d653` (vcell-fenics
  #180) and, in `sha-ca4604f`, models with several species per compartment and membrane species
  coupled to both compartments (vcell-fenics #184, #183: the Ran tutorial and receptor–ligand binding),
  it adds **region variables**. These are VCell's well-mixed species and the membrane potential, one
  value per region, solved on both coupled solvers (vcell-fenics #197, #198, #200). An exact
  interface-flux Jacobian comes with it. Still refused: membrane species with bulk species on one side
  only; region variables in single-compartment and moving-boundary models, and on several
  disconnected regions.
- **vcell-fenics 0.4.0** (2026-12-15; vcell #2597, merged; superseded by 0.4.1 below):
  the default image `vcell-fenics:0.4.0`. On a 3D analytic geometry the moving partition (species outside the
  front or on its membrane) remeshes its tetrahedra (vcell-fenics ADR 028 increment 1) and stops when the membrane's
  own triangles, which it does not renew yet, degrade (`MembraneDegraded`, which the user sees as a `RunError` saying
  the surface mesh has degraded); on 0.3.0 the same run stopped at the first tangle. Measured on the 3D furrow with a
  species outside it (h = 0.65): 0.3.0 tangles at t = 1.2, 0.4.0 remeshes three times and stops at t = 2.7. A front that reads the normal carries membrane species with a fitted 3D normal
  (ADR 029). Neither was refused by VCell before, so no VCell refusal is lifted and none depends on the solver
  version a site runs. Still refused: a 3D image with species outside the front or on its membrane
  (`FenicsSolver.threeDImageRefusal`, until ADR 028 increment 2), and, new here, a moving membrane that carries all
  of the model's equations and moves by `normalX()`/`normalY()` (`FenicsSolver.loneNormalLawRefusal`; 0.4.0 refuses
  it by name, 0.3.0 failed on it with a `CompileError`). VCell math had no `normalZ()` (the parser lacked it and
  `DiffEquMathMapping` wrote `normalZ_not_implemented()`), so a 3D front read at most the normal's X and Y.
- **`normalZ()`** (vcell#2598): a reserved math function as `normalX()`/`normalY()` are
  (`MathFunctionDefinitions`, `ReservedMathSymbolEntries`); BioModel math writes it for a 3D surface whose kinematics
  use the normal, and vcell-fenics 0.4.0 reads it in the front's velocity as `geom.normal[2]` (its importer's
  `normal([XYZ])()` pattern), so a 3D normal-law front reads all three components. Only 3D models with normal
  kinematics change: their math could not be generated before (`normalZ_not_implemented()` failed to bind). Measured
  on 0.4.0 (`FenicsDockerRunTest.testA3DSphereGrowingAlongItsNormalInDocker`): the 3D sphere of radius sqrt(30)
  with velocity 0.5·normal, 897 front points at t = 2, every one at r0 + c t to 5e-8 %; with `normalZ()` replaced by
  0 the points off the equator lag (spread 16 %), so the test sees the Z component. Which solver evaluates the normal is decided in one place,
  `SolverUtilities.membraneNormalRefusal`, checked before a run (`Simulation.gatherIssues`, and
  `FenicsSolver.refusals` for FEniCSx) and when any solver is started (`SolverFactory.createSolver`): FEniCSx reads
  the normal in the moving membrane's velocity only, `normalZ()` in 3D only; Moving Boundary reads `normalX()` and
  `normalY()` (2D); no other solver has a normal (the finite-volume solver binds no such symbol). A function that no
  equation or velocity reaches is not checked: no solver evaluates it.
- **vcell-fenics 0.4.1** (2026-12-16; Jim approved adopting it in the next release): the default image
  `vcell-fenics:0.4.1`. The 3D partition remesh renews the moving membrane's own triangles too, with a conservative
  surface transfer (ADR 028 increment 2, vcell-fenics #302, #305), so vcell-fenics drops
  `runner._refuse_a_3d_image_partition` and VCell lifts `FenicsSolver.threeDImageRefusal` outright: not by the
  server's solver version (#2578), since the dev, stage and prod pins move with the release. One part of it stays,
  narrowed: a 3D image whose moving membrane carries all of the model's equations
  (`FenicsSolver.loneMembraneOnA3DImageRefusal`). That model takes vcell-fenics' single-domain path, a surface mesh
  alone, which cannot remesh in 3D (`ale.py` raises `NotImplementedError`) and never renews an image membrane; its
  runner does not refuse it, and the same membrane on a 3D analytic geometry is offered, as it always was, and stops
  at its first remesh. A membrane the mesh cannot follow stops by name: `MembraneRemeshTooCoarse` (area or a uniform
  species' density changed past 1 %, with a suggested h; the furrow at ordinary h ends this way by design),
  `MembraneRemeshContact`, `MembraneRemeshTooPoor`, `MembraneRemeshLoop`. The moving cell (force balance, ADR 030)
  guards its step and stops with `StepGuardExhausted` (the user sees "cannot take a stable step" and the next step
  to try). Measured, 0.4.0 → 0.4.1: non-moving and 2D runs agree to 1e-14; the 3D furrow with a species outside
  (h = 0.65) stops at t = 2.7 on both (0.4.1 by `MembraneRemeshTooCoarse`, suggesting h ≤ 0.35); the 3D furrow
  control remeshes 15 times (13 on 0.4.0), its Dex total equal to 1e-13 and its max within 1.7 %; E4-ZV at the
  default Δt = 0.25, which tangled at t = 0.625 on 0.4.0, completes (`dt_effective` 0.083, 72 strides, one
  rejected). The 3D image furrow with a species outside, refused at start by 0.4.0, runs on 0.4.1 to t = 2.0 and
  stops by `MembraneRemeshTooCoarse` ("try h ≤ 0.14"); the image furrow with species inside only completes on both.

## Verification
- **Per PR:**
  - `mvn test` on the touched modules with the new unit tests.
  - For V2/V3, a desktop end-to-end run:
    1. Build the client and set `vcell.fenics.enabled=true` and `vcell.fieldViewer.enabled=true`.
    2. Open an analytic-geometry spatial model and choose FEniCSx.
    3. Quick-run: the image pulls, the progress bar advances, and the bundle appears under
       `~/.vcell/simdata/temp`.
    4. Open the results: the field viewer shows point data, and the stats match
       `python -m vcell_fenics.results` on the same bundle.
- **Tracker:** update `docs/integration/vcell-solver-integration.md` after each merge.
- **V4:** the golden-script test, then the dev-site run described above.
