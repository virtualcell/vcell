# Catalog: how VCell names, finds and parses simulation-result files on disk

**Purpose.** This is evidence for deciding how a cleanup tool may classify files under `/simdata/<user>/` (primary)
and `/simdata_secondary/<user>/` (secondary, the archive) for deletion. Classifying a file wrongly deletes a user's
data. Every statement therefore cites `file:line`.

**Method and status (2026-12-05).**
- vcell: read at `origin/master` `11b90ad4d9`.
- vcell-solvers: read at `origin/master` `d0aa31d9`.
- Nothing was run, and no storage or database was touched.

**Citation legend.**
- **(V)**: read in code at the cited lines.
- **(I)**: inferred, with the reason given. Anything with neither mark is a direct reading of the cited code.
- Some solver-side citations were collected by a read-only sub-agent. The central ones (the FV log format, the zip
  rule, the `.sim` temp location) were re-read for this document. Treat the rest as V-but-not-double-checked.

**Path shorthands.**

| Shorthand | Path |
|---|---|
| `SD` | `vcell-core/src/main/java/cbit/vcell/simdata/SimulationData.java` |
| `DSCI` | `vcell-core/src/main/java/cbit/vcell/simdata/DataSetControllerImpl.java` |
| `SDC` | `vcell-core/src/main/java/cbit/vcell/simdata/SimDataConstants.java` |
| `RSC` | `vcell-admin/src/main/java/org/vcell/admin/cli/sim/ResultSetCrawler.java` |
| `DBC` | `vcell-server/src/main/java/cbit/vcell/modeldb/DBBackupAndClean.java` |
| `solvers:` | the vcell-solvers repository |

Example key throughout: **12345**. "Job" is the parameter-scan job index.

---

## 0. Summary

### Two naming styles, both generated from the key
- **New style:** `SimID_<key>_<job>_<suffix>`.
- **Old style:** `SimID_<key><suffix>`, which has no job segment.
- Reading code does not parse names. It **generates** both candidate `.log` names from the key, and the `.log` that
  exists decides the style (`SD:80-113`).

### The `.log` is the index of time-indexed data
- It lists the per-time data file names and the zips that hold them.
- It does **not** list the mesh, metrics, subdomains, functions, post-processing HDF5, Chombo per-feature HDF5,
  simtask, `.tid`, or any NFSim / ODE / Langevin / FEniCSx side files. Those are found only by their generated names.

### The old-style ambiguity
Old-style names concatenate the key with a zero-padded index and no separator:
- time index, at least 4 digits: `SimID_123450003.sim`
- zip index, at least 2 digits: `SimID_1234500.zip`

So a greedy "digits after `SimID_`" parse gets the key wrong. Both existing cleanup tools parse this way:
- `RSC:194-197` splits on `_|.`
- `DBC:1144,1224` uses a greedy `(\d+)`

For an old-style dataset they assign its `.sim`/indexed-zip files to a non-existent key and would **delete live data**.
Old-style `.zip` names are also intrinsically ambiguous: `SimID_12345.zip` is either the unindexed zip of key 12345
or zip 45 of key 123.

### Recommendation
Classify files by the **claimed set**: generated names, log-listed names, and key-prefix claims of live keys (§7).
Do not parse names to a key and look the key up. The claimed set resolves every ambiguity found here, but it still
needs explicit rules for:
- symlinks
- in-flight runs
- shadowed primary/secondary copies
- a few files that carry no key or sit outside user directories

---

## 1. Name builders

### 1.1 Java builders

| Builder | Exact output | Cite |
|---|---|---|
| `Simulation.createSimulationID(key)` | `"SimID_" + key`. `KeyValue.toString` is the `BigDecimal` value, unpadded | `vcell-core/.../solver/Simulation.java:328-330` |
| `SimulationJob.createSimulationJobID(id, job)` | `id + "_" + job + "_"`. Job is unpadded | `vcell-core/.../solver/SimulationJob.java:38-40` |
| `SD.createSimIDWithJobIndex(key, job, old)` | Old: `SimID_<key>`, and throws if `job != 0`. New: `SimID_<key>_<job>_` | `SD:1846-1855` |
| `createCanonicalSimFilePathName(key, t, job, old)` | base + time index padded to **minimum** 4 digits (5+ when t ≥ 10000) + `.sim` | `SD:1754-1761` |
| `createCanonicalSimZipFileName(key, zip, job, old, hdf5)` | base + (zip == null ? "" : zip padded to minimum 2 digits) + (hdf5 ? `.hdf5` : "") + `.zip` | `SD:1773-1777` |
| `createCanonicalSimLogFileName` | base + `.log` | `SD:1779-1782` |
| `createCanonicalMeshFileName` / `MeshMetrics` | base + `.mesh` / `.meshmetrics` | `SD:1803-1811` |
| `createCanonicalFunctionsFileName` | base + `.functions` | `SD:1825-1829` |
| `createCanonicalSubdomainFileName` | base + `.subdomains` | `SD:1831-1835` |
| `createCanonicalMovingBoundaryOutputFileName` | base + `.h5` | `SD:1813-1817` |
| `createCanonicalComsolOutputFileName` | base + `.comsoldat` | `SD:1819-1823` |
| `createCanonicalSmoldynOutputFileName(key, job, t)` | **always new style**: `SimID_<key>_<job>_` + `String.format("_%03d", t)` + `.smoldynOutput`. Requires t > 0 | `SD:1784-1792` |
| `createCanonicalNFSimOutputFileName` | **always new style**: base + `.species` | `SD:1798-1801` |
| `createCanonicalPostProcessFileName(vcdID)` | `vcdID.getID() + ".hdf5"` | `SD:1794-1796` |
| `createCanonicalSimTaskXMLFilePathName(key, job, old)` | base + `"_" + jobIndex + ".simtask.xml"` (see the mismatch in §3.4) | `SD:1763-1765` |
| `createCanonicalResampleFileName(provider, ffa)` | `createSimIDWithJobIndex(simKey, job, !provider.isParameterScanType())` + `getDefaultFieldDataFileNameForSimulation` | `SD:1837-1844` |
| `getDefaultFieldDataFileNameForSimulation(ffa)` | `ffa.getUniqueID() + ".fdat"` | `SD:2110-2112` |
| `FieldFunctionArguments.getUniqueID` | `TokenMangler.fixTokenStrict(fieldName_varName_time_varType)`. Uses the field-data **name**, not its key. Its first character is a letter or `_` (V, `vcell-core/.../TokenMangler.java:39-41,130-134`, per sub-agent) | `vcell-core/.../field/FieldFunctionArguments.java:94-96` |
| `getID()` of a data identifier | `VCSimulationDataIdentifier`: new-style job ID (`vcell-core/.../solver/VCSimulationDataIdentifier.java:71-73`). `VCSimulationDataIdentifierOldStyle`: `SimID_<key>` (`.../VCSimulationDataIdentifierOldStyle.java:87-89`). `ExternalDataIdentifier`: `SimID_<key>_0_` (`vcell-core/.../document/ExternalDataIdentifier.java:57-59`). `MergedDataInfo`: `<ownerName>_<id1>_<id2>…` (`vcell-core/.../simdata/MergedDataInfo.java:32-36`) | |
| Chombo reader | data `getID() + "%06d" + ".feature_<sub>.vol<i>.hdf5"`, else `getID() + "%06d" + "_<sub>_vol<i>.hdf5"`. Mesh `getID() + ".mesh.hdf5"`. Simtask `getID() + "_0.simtask.xml"` | `SD:1931-1945, 1961, 1966` |
| Langevin reader | strips the extension from the first log-listed file name, then appends a `LangevinFileType` suffix and extension. Fallbacks: `<base>_FOLDER/viewer_files/<base>_VIEW_Run0.txt` and `<base>_FOLDER/data/Run0/SiteIDs.csv` | `SD:757-842` |
| Multi-trial stats | `<odeDataFile name> + "_hdf5"`, next to the data file, e.g. `SimID_12345_0_.ida_hdf5` | `SD:749` |
| Legacy compressed data | when a log-listed `.sim` is missing, the reader looks for `<name>.Z` and **runs `uncompress` in place** | `vcell-core/.../simdata/DataSet.java:283-292`; also `org/vcell/vis/io/DataSet.java:179-181` |

**Extensions** (`SDC:37-99`):

| Group | Extensions |
|---|---|
| Core | `.functions` `.mesh` `.meshmetrics` `.log` `.sim` `.ode` `.ida` `.nc` `.zip` `.fdat` `.subdomains` `.vcg` `.simtask.xml` |
| Solver input | `.idaInput` `.cvodeInput` `.stochInput` `.nfsimInput` `.langevinInput` `.smoldynInput` `.javaInput` |
| Solver output | `.species` (NFSim species) `.gdat` (NFSim) `.smoldynOutput` `.h5` (MovingBoundary) `.comsoldat` `.hdf5` (data processing / post-processing) `.fenics` (FEniCSx bundle) `.stochbi` |
| Messaging / config | `.langevinMessagingConfig` `.fenicsMessagingConfig` `.hrvs` `.movingboundaryindex` |
| Dead constants | `.dataProcOutput`, and `.particle` (commented out at `SDC:54`) |

### 1.2 Who writes what

**Base name.** Every server-side solver writes into the primary user directory under base `J` = `SimID_<key>_<job>_`:
- `AbstractSolver.getBaseName()` is `saveDir/J` (`vcell-core/.../solvers/AbstractSolver.java:226-227`).
- `HtcSimulationWorker` passes `finalDataDirectory` as the save directory (`vcell-server/.../batch/sim/HtcSimulationWorker.java:299-305`).
- The exception is parallel runs, which write to a run directory and are copied in afterwards by `CopySimFiles`
  (`HtcSimulationWorker.java:371-374`; selection `startsWith(J)` at `vcell-server/.../batch/sim/CopySimFiles.java:118-123`, which copies and does not delete).

**Current writers never produce old-style names.**
- Every writer calls `createSimulationJobID`, or uses `VCSimulationDataIdentifier`, whose `isParameterScanType()` is
  `true` (`VCSimulationDataIdentifier.java:126-128`).
- Old style survives only in **data already on disk** and in the reader's fallback (§2).

| Name pattern (key 12345, job 3) | Writer | Notes |
|---|---|---|
| `SimID_12345_3_.log` | FV solver `solvers:VCell/src/SimTool.cpp:584-586`; Smoldyn bridge `solvers:bridgeVCellSmoldyn/VCellSmoldynOutput.cpp:347-362`; MB `solvers:MBSolver/.../Hdf5OutputWriter.cpp:53-65`; Java ODE `vcell-core/.../solvers/AbstractJavaSolver.java:146-149`; Gibson, Hybrid, IDA, NFSim, Langevin Java wrappers (sub-agent cites `GibsonSolver.java:345-350`, `NFSimSolver.java:100-151`, `LangevinSolver.java:100-137`) | the index (§3) |
| `SimID_12345_3_0000.sim` … `_1234.sim` | FV `SimTool.cpp:566-571`; Smoldyn bridge `VCellSmoldynOutput.cpp:322-339` | **Counter of saves**, not iteration (`SimTool.cpp:643-644`). Written to `$TMPDIR` (FV) or `/tmp` (Smoldyn), zipped, then `remove()`d (`SimTool.cpp:566-604`). Lands loose in the user directory only when zipping is off (`-nz`) or the temp directory is missing |
| `SimID_12345_3_00.zip` … `_10.zip` | FV `SimTool.cpp:595`; Smoldyn `VCellSmoldynOutput.cpp:341` | `setw(2)`, so it is a minimum width. A new zip starts after the current one exceeds `1E9` bytes (`SimTool.cpp:49,624-627`), with no count limit. At index ≥ 100 the name is `_100.zip` and the solver's own `getZipCount` misreads it (`SimTool.cpp:660-670`) |
| `SimID_12345_3_.zip` (unindexed, "format 1") | no current writer | only legacy (I). The reader probes it first (`SD:1269-1276`); the FV `clearLog` deletes it (`SimTool.cpp:693-707`, sub-agent) |
| `SimID_12345_3_.mesh`, `.meshmetrics` | FV `SimTool.cpp:866-884` (sub-agent) | not in the log |
| `SimID_12345_3_.subdomains`, `.functions`, `.fvinput`, `.vcg`, `.rv`, `_<subvol>.dmf` | Java `FVSolverStandalone.java:168-170,247-306`, `FiniteVolumeFileWriter.java:64-65,1559,2004` (sub-agent) | a serial-scan task writes `.functions` for **every** job index (`FVSolverStandalone.java:247-280`, sub-agent) |
| `SimID_12345_3_.hdf5` (post-processing) | FV `SimTool.cpp:820-826`; Chombo; Smoldyn `VCellSmoldynOutput.cpp:301` | restart temp `SimID_12345_3_.hdf5tmp` (`solvers:VCell/src/PostProcessingHdf5Writer.cpp:48-60,109`, sub-agent) |
| `SimID_12345_3_.tid` | FV `SimTool.cpp:480-516`; Chombo | task-ID lock file, never deleted (sub-agent) |
| `SimID_12345_3_<fieldUID>.fdat` | `FiniteVolumeFileWriter.java:1665-1667` (V), `:414-416` (V); `DSCI:3693-3698`; `SmoldynFileWriter.java:531` | example `SimID_22489731_0_FRAP_binding_ALPHA_rfB_0_1.fdat` (`FiniteVolumeFileWriter.java:1621`). Named by the **simulation** key and the field-data **name** |
| `SimID_12345_3__<taskID>.simtask.xml` | `vcell-server/.../HtcSimulationWorker.java:309-321` (V); `vcell-core/.../solver/server/SolverFactory.java:110` (V); `FenicsSolver.java:209` (V) | double underscore, **task ID** |
| `SimID_12345_3__001.smoldynOutput` | written by the native Smoldyn from `output_files` in the Java-written `.smoldynInput` (`SmoldynFileWriter.java:467-477`; `solvers:smoldyn-2.38/source/lib/SimCommand.c:33-46`) | `%03d` is a minimum width |
| `SimID_12345_3_.smoldynInput` | `SmoldynSolver.java:151` (sub-agent) | |
| `SimID_12345_3_.nfsimInput`, `.gdat`, `.species` | `NFSimSolver.java:100-151,221` (sub-agent) | NFSim writes no log of its own (`solvers:NFsim_v1.11/src/NFsim.cpp:486-572`) |
| `SimID_12345_3_.ida`, `.idaInput`, `.cvodeInput`, `.stochInput`, `.nc`, `.ode`, `.javaInput` | Java solver wrappers (sub-agent cites) | Sundials writes `argv[2]` (`solvers:IDAWin/SundialsSolverStandalone.cpp:173`) |
| `SimID_12345_3_.ida_hdf5` | Gibson multi-trial, `<outputfile>_hdf5` (`solvers:Stochastic/.../MultiTrialStats.cpp:94-98`) | read at `SD:749` |
| `SimID_12345_3_.h5` | MovingBoundary `ReportClient.cpp:318,364` | log line lists `prefix + ".h5"` |
| `SimID_12345_3_mb.xml` | `MovingBoundarySolver.java:57,80` (sub-agent) | no separator before `mb` |
| `MovingBoundary SimID_12345.txt` | `MovingBoundaryFileWriter.java:649` (sub-agent) | space in the name, no job, relative path (the working directory is I) |
| MB debug `*.m` (`mdebug.m`, `rle.m`, …) | `solvers:MBSolver/...` (sub-agent list) | fixed names in the working directory, no key |
| `SimID_12345_3_.mesh.hdf5`, `…_000003_<feature>_vol0.hdf5` (current), `…_000003.feature_<feature>.vol0.hdf5` (before vcell-solvers commit `95f120fbe`) | Chombo `solvers:VCellChombo/src/ChomboScheduler.cpp:58,1607,2772` | Chombo index = **iteration**, `%06d`. Not in the log |
| `SimID_12345_3_0003.sim.hdf5` inside `SimID_12345_3_00.hdf5.zip` | Chombo `solvers:VCellChombo/src/SimTool.cpp:297,311-326` | Chombo is not in the Docker solver build (`solvers:Dockerfile:12-24`); production provenance is I |
| `SimID_12345_3_.langevinInput`, `.langevinMessagingConfig`, `.functions`, `.log` | `LangevinSolver.java:100-186` (sub-agent) | |
| `SimID_12345_3__FOLDER/` (directory tree), `SimID_12345_0__Avg.ida` / `_Std` / `_Min` / `_Max`, `SimID_12345_0__<n>.ida`, `…__<n>.json`, `SimID_12345_0__clusters_*.csv`, `SimID_12345_0__VIEW_Run0.txt`, `SimID_12345_0__SiteIDs_Run0.csv`, `SimID_12345_0_<i>.log`, `SimID_12345_0_P.log` | external LangevinNoVis solver (not in either repo); VCell names at `LangevinBatchResultSet.java:21-36`; batch templates in `vcell-server/src/main/resources/slurm/templates/langevinFixture.slurm.sub:116,243` (sub-agent) | batch Langevin **hard-codes job 0** |
| `SimID_12345_3_.fenics/` (directory: zarr v2 plus VTU, with a relative-path `.zattrs` manifest) | `FenicsSolver.java:216-239`; reader refuses escaping paths (`FenicsBundle.java:97-165`) (sub-agent) | directory |
| `SimID_12345_3_.fenicsMessagingConfig` | `FenicsSolver.java:168-173` | |
| `SimID_12345_3_.mesh`, `.comsoldat`, `.java`, `.mph`, `.log`; VTU `SimID_12345_3_.vtu`, `.comsolindex`, `.visMesh`, `SimID_12345_3__u_0.vtu` | COMSOL `ComsolSolver.java:49-60,128`; `ComsolMeshReader.java:102-110` (sub-agent) | |
| `SimID_12345_3_<domain>.vtu`, `.fvindex`, `.visMesh`, `.chomboindex` | VTK generators `CartesianMeshVtkFileWriter.java:106-114`, `ChomboVtkFileWriter.java:310-316` (sub-agent) | beside the mesh; can be on primary or secondary |
| `SimID_12345_3_<dom>_%06d.vtu` | `MovingBoundaryVtkFileWriter.java:122-129` with directory = **simdata root**, not a user directory (`DSCI:4026-4031`, V) | outside every user directory |
| `<owner>_SimID_12345_3__SimID_67890_0_.functions` | `MergedData.getFunctionsFile()` creates it empty when reading merged data (`vcell-core/.../simdata/MergedData.java:445-455`, V) | does not start with `SimID_`. Regenerable |
| Field data (key F): `SimID_F_0_.log`, `.mesh`, `.functions`, `.subdomains`, `SimID_F_0_NN.zip` | add: `DSCI:1434-1558`; copy-from-sim: `DSCI:1225-1374` (V) | always new style, job 0 |
| Slurm `V_<site>_<key>_<job>_<task>.slurm.sub` / `.slurm.log` | `HtcProxy.java:127-131` | in `/htclogs`, **not** simdata |
| Exports, N5, vcell-cli, desktop quick runs | `ExportServiceImpl.java:199-296`; `N5Exporter.java:217-233`; `SolverHandler.java:360`; `ResourceUtil.java:367-393` (sub-agent) | never under `/simdata/<user>` |

**Files whose writer exists only as dead code:**
- `.dataProcOutput`: `DataProcessorVFrap` is not compiled (sub-agent: absent from `solvers:VCell/CMakeLists.txt`).
- `.particle`: writer commented out, `solvers:VCell/src/SimulationExpression.cpp:649-680`.
- `.stochbi`: commented out, `GibsonSolver.java:280`.
- `.hrvs`: constant only.

### 1.3 Worked examples, key 12345

| Kind | New style, job 0 | New style, job 3 | Old style (job 0 only) |
|---|---|---|---|
| log | `SimID_12345_0_.log` | `SimID_12345_3_.log` | `SimID_12345.log` |
| mesh | `SimID_12345_0_.mesh` | `SimID_12345_3_.mesh` | `SimID_12345.mesh` |
| meshmetrics / subdomains / functions | `SimID_12345_0_.meshmetrics` … | `SimID_12345_3_.functions` … | `SimID_12345.functions` |
| `.sim`, t = 0 | `SimID_12345_0_0000.sim` | `SimID_12345_3_0000.sim` | `SimID_123450000.sim` |
| `.sim`, t = 3 | `SimID_12345_0_0003.sim` | `SimID_12345_3_0003.sim` | `SimID_123450003.sim` |
| `.sim`, t = 1234 | `SimID_12345_0_1234.sim` | `SimID_12345_3_1234.sim` | `SimID_123451234.sim` |
| `.sim`, t = 12345 | `SimID_12345_0_12345.sim` | `SimID_12345_3_12345.sim` | `SimID_1234512345.sim` |
| legacy compressed | `SimID_12345_0_0003.sim.Z` | `SimID_12345_3_0003.sim.Z` | `SimID_123450003.sim.Z` |
| zip, unindexed | `SimID_12345_0_.zip` | `SimID_12345_3_.zip` | `SimID_12345.zip` |
| zip 0 / 1 / 10 | `SimID_12345_0_00.zip` / `_01.zip` / `_10.zip` | `SimID_12345_3_00.zip` / `_01` / `_10` | `SimID_1234500.zip` / `SimID_1234501.zip` / `SimID_1234510.zip` |
| zip 100 | `SimID_12345_0_100.zip` | `SimID_12345_3_100.zip` | `SimID_12345100.zip` |
| Chombo zip 0 | `SimID_12345_0_00.hdf5.zip` | `SimID_12345_3_00.hdf5.zip` | `SimID_1234500.hdf5.zip` (generated by `SD:1773-1777`; existence I) |
| post-processing | `SimID_12345_0_.hdf5` | `SimID_12345_3_.hdf5` | `SimID_12345.hdf5` |
| Smoldyn t = 1 / 3 / 1234 | `SimID_12345_0__001` / `__003` / `__1234.smoldynOutput` | `SimID_12345_3__001.smoldynOutput` … | none (always new style, `SD:1785`) |
| NFSim species | `SimID_12345_0_.species` | `SimID_12345_3_.species` | none (always new style, `SD:1798-1801`) |
| simtask, as written | `SimID_12345_0__<task>.simtask.xml` | `SimID_12345_3__<task>.simtask.xml` | none |
| simtask, as read (`SD:1763`) | `SimID_12345_0__0.simtask.xml` | `SimID_12345_3__3.simtask.xml` | `SimID_12345_0.simtask.xml` |
| resampled field data | `SimID_12345_0_myField_C_0_Volume.fdat` | `SimID_12345_3_myField_…fdat` | `SimID_12345myField_C_0_Volume.fdat` (generated by `SD:1837-1844` only for an old-style provider) |

---

## 2. Old style and new style

### 2.1 What they are and when
- **Old style** names a whole simulation as one dataset, `SimID_<key>`. It predates parameter-scan jobs.
- **New style** adds `_<job>_`.
- **Dating (I):**
  - `VCSimulationDataIdentifier` (which carries a job index) carries "Creation date: (8/24/2004 …)" (`VCSimulationDataIdentifier.java:25`).
  - `createSimulationJobID` carries "Creation date: (10/14/2005 …)" (`SimulationJob.java:35`).
  - A test dated 6/22/2004 uses the old-style ID `SimID_8483780` (`vcell-core/src/test/java/cbit/vcell/simdata/SimulationDataTest.java:52-62`).
  - The git history begins at the 2017 import (`173670385c`), so it cannot date the switch.
  - **Inferred:** old-style datasets were written up to about late 2005, by simulations whose keys were then about
    7–8 digits (the order of 8.5 × 10⁶ in mid-2004).
- **Old-style class:** `VCSimulationDataIdentifierOldStyle` is `@Historical`: "Temporary, to help SimulationData to deal
  with multiple simulation job datasets" (`VCSimulationDataIdentifierOldStyle.java:18-22`).

### 2.2 How readers decide the style

The single decision point is `SimulationData.SimDataFileLocator`'s constructor (`SD:74-113`).

**Candidate log names it builds** (`SD:82-97`):
- From a `VCSimulationDataIdentifier` (key K, job j): new `SimID_K_j_.log`, old `SimID_K.log`.
- From a `VCSimulationDataIdentifierOldStyle`: new `SimID_K_0_.log`, old `SimID_K.log`.
- From an `ExternalDataIdentifier` (field data): new `SimID_F_0_.log`, old `SimID_F.log`.
- Any other type throws (`SD:95-97`).

**Probe order; the first hit wins** (`SD:98-113`):
1. primary / new name → directory = primary, style **new**
2. primary / old name → primary, style **old** (`convertVCDataIDToOldStyle`)
3. secondary / new → secondary, new
4. secondary / old → secondary, old
5. none of them → `FileNotFoundException`

**After the decision:**
- `isOldStyle()` is just `instanceof VCSimulationDataIdentifierOldStyle` (`SD:222-224`).
- Every later name is generated with that flag and resolved in **the one directory where the log was found**
  (`getFile` → `new File(userDirectory, name)`, `SD:216-221`).
- The first three bytes of the log (`IDA`, `ODE`, `NFS`, `MBS…`, `COM…`) classify it as non-spatial, MovingBoundary
  or COMSOL (`SD:117-136`).

**Consequences** (V by reading; none executed):
- **A dataset cannot be split across primary and secondary.** If the log is on primary, every other file is looked
  for only on primary.
- **If both styles exist in one directory, new wins** (step 1 before 2).
- **A new-style log on secondary loses to an old-style log on primary** (step 2 before 3). Shadowed copies are never
  read.
- **Job > 0 with only an old-style log throws.**
  - A `VCSimulationDataIdentifier` with j = 3, an existing `SimID_K.log` and no `SimID_K_3_.log` is converted to old
    style, but the locator keeps `jobIndex = 3` (`SD:84`).
  - `getLogFile()` then calls `createSimIDWithJobIndex(K, 3, true)`, which throws `IllegalArgumentException`
    (`SD:167-169`, `SD:1847-1849`).
- **Old-style field data throws.** `convertVCDataIDToOldStyle` rejects `ExternalDataIdentifier`
  (`SD:145-152`). So old-style field data is unreadable; field data is effectively always new style (I).
- **Exceptions to the flag:**
  - Smoldyn output, NFSim output and the Chombo file set always use new-style names (`SD:170-172, 185-189, 1931-1966`).
  - So does the post-processing file, via `getID()` of the possibly converted identifier (`SD:210-212`). That one
    follows style correctly: `SimID_K.hdf5` for old style.
  - `getSmoldynOutputFile` casts to `VCSimulationDataIdentifier` and so throws `ClassCastException` for old style
    (`SD:170-172`).

**Other places style is computed or passed:**
- **`DSCI:1240`, `fieldDataCopySim`:** takes style from the locator's result, then rewrites the source ID inside the
  copied log text and zip entry names with `replaceAll(SimID_K or SimID_K_j_, SimID_F_0_)` (`DSCI:1281-1295, 1339-1351`).
  The copy is always new style.
- **`DSCI:1926-1927`:** dispatch on the `VCSimulationDataIdentifierOldStyle` type for resampling.
- **`createCanonicalResampleFileName`:** old style iff `!isParameterScanType()`. That is false only for
  `VCSimulationDataIdentifierOldStyle` (`VCSimulationDataIdentifierOldStyle.java:37-39`). `ExternalDataIdentifier`
  returns `true` (`ExternalDataIdentifier.java:136-138`).
- **`vcell-rest/src/main/java/org/vcell/restq/v2/data/SimulationStorage.java:96-97`:** an existence check of the same
  two log names. The locator is reused at `:311-320`; with no primary user directory, secondary is passed as the first
  directory.
- **`vcell-server/.../field/db/FieldDataDBOperationDriver.java:308-363`:** a **database** heuristic in which a
  simulation with no `vc_simulationjob` row is treated as old style. The method has no callers (grep). It is dead, and
  it would be wrong for never-run new-style simulations.
- **`vcell-server/.../tools/IonItems.java:561-595`, `vcell-admin/src/test/.../TestMissingSimData.java:883-897`:** probe
  both log names. Admin and test only.
- **`vcell-client/.../PDEDataViewer.java:2893-2894`:** display title only.
- **`vcell-server/src/test/.../DevFieldDataMeasurementTest.java:262`:** counts `SimID_\d+\.log` as old style.

### 2.3 Can a dataset have both styles?
- Nothing prevents both log files existing for one key in one directory.
- No current writer produces old style. A key run before about 2005 and run again later (I) would leave both.
- The reader then uses new style, and the old-style files are **unreachable but present**. Whether any such pairs exist
  is a storage question (§8).

### 2.4 Collisions and ambiguity

**New style is unambiguous.**
- The key is always terminated by `_`, the job by `_`.
- Every trailing index (time, zip, Smoldyn, task, Chombo iteration) comes after the second `_`.
- Parse new-style names with `^SimID_(\d+)_(\d+)_` and nothing else.

**Old style: a key terminated by a non-digit is unambiguous.**
- `SimID_K.log|.mesh|.meshmetrics|.functions|.subdomains|.hdf5|.h5|.comsoldat` have no index, so the digits are exactly K.
- `SimID_K<uid>.fdat` is also unambiguous, because `uid` starts with a letter or `_`.

**Old style: a key followed by digits is ambiguous.**

| Name | Possible readings |
|---|---|
| `SimID_<D>.sim` | key = a prefix P of D, with the remaining ≥ 4 digits as time. `SimID_123450003.sim` = (12345, t 3), or (1234, t 50003), or (123, t 450003), … |
| `SimID_<D>.zip` | either the unindexed zip of key D, or zip index (remaining ≥ 2 digits) of a prefix key. `SimID_1234500.zip` = unindexed zip of key **1234500**, or zip 00 of key **12345**, or zip 500 of key 1234, … |
| `SimID_<D>.sim.Z`, `SimID_<D>.hdf5.zip` | same as `.sim` and `.zip` |

**Does the ambiguity bite?**
- **Parse-and-look-up tools: yes, by misattribution, without any numeric collision.**
  - A greedy parse yields D, not the true key.
  - With old keys of about 7 digits, `.sim` names give D ≥ 10¹⁰. The largest key seen in code comments is
    `301441123` (`SD:763`), and the sequence is a plain `CREATE SEQUENCE newSeq` with default start and increment
    (`vcell-server/.../db/oracle/OracleKeyFactory.java:33`; `vcell-rest/src/main/resources/scripts/init.sql:86`).
  - So D is almost certainly **not any live key** (I: current maximum not observable from code). The file is then
    classified as an orphan and deleted, **even though its real owner K is live**.
- **Numeric collision is possible for zips.**
  - A 7-digit old key plus a 2-digit zip index is a 9-digit number, in the same range as today's keys. Example:
    `8483780` + `00` → `848378000`.
  - The sequence is global across all tables, so D may be a key of an unrelated object, or in future of another user's
    simulation.
  - In `DBBackupAndClean delsimsdisk2` the keep-set is global, so such a collision makes the misparsed file **kept by
    coincidence**: a benign direction, but random.
  - In `ResultSetCrawler` the keep-set is the user's own keys, so a collision would also need the same owner (I: negligible).
- **Two old-style datasets in one directory can be genuinely ambiguous.**
  - For `SimID_1234500.zip` to be ambiguous, keys 12345 and 1234500 would both need to be old-style datasets of the
    same user.
  - Both are below 8.5 × 10⁶, so both could have been old-style keys (I). It is only resolvable by reading the logs:
    a format-2 log of 12345 lists `SimID_1234500.zip` as its zip; a format-1 dataset 1234500 has `SimID_1234500.log`
    and no zip column.
- **New keys vs old names:** can a new-style file be read as an old-style one, or vice versa? No: every new-style name
  has `_` right after the key, and old-style names never do.

---

## 3. Index and reference structure ("follow the readers")

### 3.1 The `.log` file, per solver family

**How the reader parses it** (`SD:1480-1660`):
- It reads the whole file and branches on the prefix:
  - `ODEData` / `IDAData` / `NetCDFData`: line 3 is the data file name (`SD:1533-1552`).
  - `NFSimData`: token 3 is a file name, reduced to `new File(name).getName()` (`SD:1553-1569`).
  - `MBSData` (`SD:1570-1592`).
  - `COMSOL` (`SD:1593-1601`).
  - Anything else is PDE (`SD:1602-1652`).
- **Every listed name is reduced to its last path component** (`new File(x).getName()`, `SD:1566,1586,1638,1643`;
  `FilenameUtils.getName` at `SD:956,1009`).
- It is then resolved against **the directory where the `.log` was found** (`SD:216-221`). Absolute paths written by a
  solver are therefore ignored except for their base name. A log cannot make the reader open a file in another directory.

| Family | Log content (writer) | Names listed | Path form as written |
|---|---|---|---|
| FV PDE, zipped (format 2) | `"%4d %s %s %.15lg\n"`: iteration, `S%04d.sim`, `S%02d.zip`, time (`solvers:VCell/src/SimTool.cpp:614-622`, V) | per-time `.sim` (zip entry) and its zip | bare (`baseSimName` has no path, `SimTool.cpp:228-250`) |
| FV PDE, `-nz` (unzipped) | `"%4d %s %.15lg\n"` (`SimTool.cpp:628-635`, V) | loose `.sim` beside the log | bare |
| FV "format 1" | 3-token lines plus one unindexed `SimID_…zip` | the zip is not listed; the reader probes it (`SD:1269-1276, 985-992`) | (legacy, I) |
| Smoldyn (spatial stochastic) | same 4-token format (`VCellSmoldynOutput.cpp:347-362`) | `.sim`, zip. **Not** the `.smoldynOutput` files, which are generated from the key (`SD:905-916`) | bare |
| Chombo | 4 tokens: iteration, `S%04d.sim.hdf5`, `S%02d.hdf5.zip`, time (`solvers:VCellChombo/src/SimTool.cpp:317-319`) | zip entries; the per-feature vol HDF5 files are generated from the logged **iteration** (`SD:1641, 1979-2002`) | bare |
| MovingBoundary | `MBSData`, then `iter <prefix>.h5 time` per line (`solvers:MBSolver/.../Hdf5OutputWriter.cpp:272-280`) | the `.h5` | prefix from XML (absolute or bare, I); stripped on read |
| COMSOL | `COMSOL…`; the reader invents `log path` with `.log` → `.comsoldat` (`SD:1593-1599`). Note `replaceAll(".log", …)` is a regex: `.` matches any character | the `.comsoldat` | n/a |
| ODE / IDA / stochastic | ID line, format line, data file name, optional `KeepMost N` (`SD:1533-1552`) | the `.ode` / `.ida` / `.nc` | Java-written (I: bare or absolute; stripped either way) |
| NFSim | `NFSimData …` with a file name token | `.gdat` | may be absolute (sub-agent); stripped |
| Langevin | ODE-style; first data name e.g. `SimID_301441123_0_.ida` (`SD:763`) | the `.ida`; every other Langevin file is generated from it (`SD:757-842`) | |

**What the `.log` never lists** (verified against the writers in §1.2):
- `.mesh`, `.meshmetrics`, `.subdomains`, `.functions`
- post-processing `.hdf5`, `.mesh.hdf5`, Chombo per-feature `*_vol<i>.hdf5`
- `.tid`, `.simtask.xml`, solver input files, `.fdat`
- `.smoldynOutput`, `.species`, `_hdf5`
- Langevin side files and `_FOLDER/`, `.fenics/`, VTK outputs

**Can a log list a file that doesn't follow the pattern, or one under another key?**
- **Solvers:** every name FV, Smoldyn and Chombo write is `baseSimName` + index (`SimTool.cpp:614-622`). The base comes
  from the input file, which Java writes as `J` (`FiniteVolumeFileWriter.java:1306`). MB writes whatever prefix the
  XML gives, and Java gives `J` (I).
- **Exceptions:**
  - **`fieldDataCopySim` writes a log under key F** whose content was text-rewritten from the source key
    (`DSCI:1281-1295`). The rewrite is a regex `replaceAll` of `SimID_K` (old) or `SimID_K_j_` (new), so names that
    did not contain that exact substring would keep the **source key**. With current writers every name does (I).
  - **A renamed or moved file is not handled by any code.** The log keeps the old name and the reader then fails
    (`SD:1008-1016` returns null).
  - A log edited by hand or by an admin script could list anything. Because only the base name is used, the listed
    file must be in the same directory.
- **Conclusion:** log-listed names are bare, same-directory, and (with current writers) under the log's own base.

### 3.2 Zip archives
- **Inside the zip:** only the per-time `.sim` files (and `.sim.particle`, which is never written).
  - The FV solver adds each `.sim` and then `remove()`s it (`SimTool.cpp:597-604`, V).
  - Entry names are bare: `zip -j` or a libzip basename (`solvers:VCellZipUtils/src/ZipUtils.cpp:85-99,124-128`).
  - Chombo puts `.sim.hdf5` entries in `.hdf5.zip`.
- **Beside the zip:** everything else.
- **How the reader finds an entry:** `ZipFile.getEntry(file.getName())`, by bare name (`vcell-core/.../simdata/DataSet.java:279`, `:92`).
- **How many zips a dataset has:** a new zip starts after the current one passes 1 GB, so there can be any number:
  `_00`, `_01`, … `_99`, `_100`.
- **How zips are discovered:**
  - The **log is the only list** of the indexed zips (`SD:1636-1639`).
  - The reader also probes `getZipFile(…, null)` and `getZipFile(…, 0)` to choose the format (`SD:1269-1276`).
  - `fieldDataCopySim` and field-data delete loop over `getZipFile(false, i)` for i = 0, 1, … until one is missing
    (`DSCI:1305-1312`; field-data delete `DSCI:1611-1639`, sub-agent). That loop stops at the first gap.
- **`SD:205` makes no difference:** `getZipFile`'s branch between `getLocalFilePath` and `getFile` resolves to the same
  directory either way (`SD:216-221`). Indexed old-style zips are therefore read like any other.
- **Orphan zips:** zips beyond the last one named in the log (for example from a crashed run whose next log line was
  never written) are not referenced by anything.
  - The solver's `clearLog` on the next fresh start deletes only zips it can find through the old log, plus
    `B.zip` and `B00.zip` (`SimTool.cpp:693-752`, sub-agent).
  - It deletes them **by bare name relative to the working directory** (sub-agent, `SimTool.cpp:748-752`).

### 3.3 Other file-to-file references

| Referring file | What it references | Same key? | Writer / reader |
|---|---|---|---|
| `.log` | data files and zips (§3.1) | same base | solver / `SD:1480-1660` |
| `.functions` | **no file names**. `vcField('<name>','var',t,'type')` names field data by **name**, resolved per owner through the database (`DSCI:1934-2006, 2146-2178`; `FieldDataDBOperationDriver.java:270-306`, sub-agent) | other dataset, by name to key, via the database | Java writers / `FunctionFileGenerator` |
| `.fdat` (resampled field data) | content resampled from field data F; the **name** carries the sim key and the field **name**, not F | name under the sim key; content derived from F | `FiniteVolumeFileWriter.java:1665-1667` / solver input |
| `.fvinput` | absolute paths to same-key `.vcg`, `.rv`, `.dmf`, `.fdat` and the base; ROI data-generator blocks embed the field-data **key** (`ROIDataGenerator.java:84-110`, sub-agent) | same key, plus field data key in ROI blocks | Java / FV solver |
| `.smoldynInput` | bare `.smoldynOutput` stem, same-key `.mesh` and `.fdat`, ROI key in script text (`SmoldynFileWriter.java:168,467-549`, sub-agent) | same key, plus field data key | Java / Smoldyn |
| `.simtask.xml` | embeds `FieldDataIdentifierSpec`: key, owner and name of every field data used (`XmlHelper.java:885-892`, sub-agent) | other datasets by key | Java / Chombo and COMSOL readers (`SD:1966`, `SD:2044`) |
| `.mesh`, `.meshmetrics`, `.subdomains`, post-processing `.hdf5` | none found | n/a | |
| `.fenics/.zattrs` | relative paths inside the bundle only (`FenicsBundle.java:97-165`, sub-agent) | inside the bundle | vcell-fenics / reader |
| Langevin `.ida` | the reader derives sibling and `_FOLDER` names from it (`SD:757-842`) | same base | |
| MergedData | `MergedDataInfo.getID()` concatenates owner and component IDs; it reads each component through its own `SimulationData` and creates an empty `<id>.functions` (`MergedData.java:445-455`) | several keys | reader only |
| Field data liveness | recorded **only in the database**: `vc_externaldata` row; usage in `vc_mathdescextdata` (`MathDescExternalDataLinkTable.java:23-33`, sub-agent). ROI and DataProcessing uses are not in `vc_mathdescextdata` (sub-agent, I) | | |
| Child-to-parent results | a never-run child simulation reads results under its same-owner parent's key; recorded only in `vc_simulation.parentSimRef` (`vcell-server/.../modeldb/DataSimulationDbDriver.java:12-41`) | other key | |
| Export service | writes to the export directory, never to user directories (sub-agent, `ExportServiceImpl.java:199-296`) | n/a | |

**The field-data key is a foreign key into storage.** A live simulation that uses field data F needs F's files
(`SimID_F_0_.*`) only when it resamples again, or when it evaluates a `vcField` function that has no cached `.fdat` (I).
Because `vc_externaldata` rows are kept independently of use, "F's row exists" is the safe liveness test.

### 3.4 Naming mismatches between writers and readers (latent bugs, V by reading)
- **simtask.xml.**
  - Writers use `J_<taskID>.simtask.xml` (`HtcSimulationWorker.java:309`, `SolverFactory.java:110`).
  - `createCanonicalSimTaskXMLFilePathName` uses `J_<jobIndex>` (`SD:1763-1765`), read by COMSOL (`SD:2044`).
  - Chombo reads `J_0.simtask.xml` (`SD:1966`).
  - They match only when taskID equals jobIndex, or is 0. A rerun increments the taskID (I), so the readers would miss
    it. Several simtask files can exist per job, one per task.
- **Chombo feature files.** The reader tries `.feature_<f>.vol<i>.hdf5` first, then `_<f>_vol<i>.hdf5` (`SD:1933-1945`).
  The solver writes only the second form since vcell-solvers commit `95f120fbe` (sub-agent).
- **MovingBoundary VTU** files go to the simdata root (`DSCI:4026-4031`), outside any user directory.

---

## 4. Every parser of result names

| # | Code | Lists | Accepts and extracts | Action |
|---|---|---|---|---|
| 1 | **ResultSetCrawler** (`RSC:161-244`); reached via `AdminCLI` → `ResultSetCrawlerCommand` | each user's directory on primary **and** secondary (`RSC:114-153`), non-recursive (`listFiles` with a filter, `RSC:234`); directories included | `split("\\_\|\\.")`; `parts[0] == "SimID"`; key = `new KeyValue(parts[1])` (`BigDecimal`), else skip (`RSC:194-199, 221-223`) | if the key is not in the user's own simulations (all versions, owner only: `getSimulationInfos(user,false)`, `DatabaseServerImpl.java:418-420` → `DbDriver.java:1940-1941`) or field data → delete (unless scan-only) (`RSC:200-219`) |
| 2 | **DBBackupAndClean `delsimsdisk2`** (`DBC:1132-1288`, dispatched at `DBC:98`) | `exportDir/*` user directories (non-recursive), **files only** (`isFile()`, `DBC:1221`) | regex `SimID_(\d+)(\D(\d+)_+(\d+)*)*` with `find()` (unanchored); key = group 1, greedy (`DBC:1144, 1222-1224`) | keep if the key is in **any** `vc_simulation.id` or `vc_externaldata.id` (global, `DBC:1168-1181`); else `deleteFileAndLink` |
| 3 | DBBackupAndClean `delsimsdisk` (method 1, `DBC:1299-1470`) | | `SimID_([0-9]+)[^0-9]*` | **dead**: not dispatched by `main` (`DBC:94-113`; the only reference to `OP_DELSIMSDISK` is `DBC:1311`) |
| 4 | Slurm Langevin batch script (`vcell-server/.../htc/slurm/SlurmProxy.java:694-701`, V) | shell globs in `<primary>/<owner>/` | `SimID_${SIM_KEY}_0_*.log`, `…_0__*.ida`, `…_0__*.json`, and exact `_0_.functions`, `.langevinInput`, `.langevinMessagingConfig`. The key comes from the database | `rm -f` at batch start. Anchored by the trailing `_`; job hard-coded to 0 |
| 5 | `CopySimFiles` (`CopySimFiles.java:110-125`) | run directory, depth 1 | `startsWith("SimID_K_j_")` | copy; correct anchoring |
| 6 | `FRAPStudy.getSimulationFileNames` / `deleteSimulationFiles` (`vcell-core/.../microscopy/FRAPStudy.java:171-190`, V); copy in `vcell-vmicro/.../RunRefSimulationFastOp.java:159-163,232-243` | the desktop vFRAP workspace `SimulationData/` | `startsWith("SimID_" + key)`, **no separator** | delete. Key 1234 also deletes `SimID_12345_…` and `SimID_1234599.log`. Desktop only, not `/simdata` |
| 7 | `SimDataConnection.downloadSimData` (`vcell-client/.../SimDataConnection.java:62-97`) | SFTP `ls` of the primary, else the secondary user directory | prefix `SimID_K.` (old) or `SimID_K_j_` (new) | download only; misses old-style `.sim` and indexed zips |
| 8 | `FrapDataUtils` / `VCellSimReader` (`FrapDataUtils.java:78-86`, `VCellSimReader.java:34-42`) | a user-picked log | `substring(6, indexOf('_', 6))` | old-style `SimID_12345.log` throws `StringIndexOutOfBounds`; job forced to 0 |
| 9 | `DevDatabaseCountsTest.datasetOf` (`vcell-server/src/test/.../DevDatabaseCountsTest.java:74-90`) | gated test, read-only | full-match `SimID_(\d+)_(\d+)_\.(log\|fenics)` or `SimID_(\d+)\.log` | report |
| 10 | `DevFieldDataMeasurementTest` (`:109-125, 212-262`) | gated test | as #9, then exact suffixes on `SimID_k_j_` | report and copy to temp |
| 11 | `FunctionFileCrawler` (`FunctionFileCrawler.java:195,244`) | primary root, `*.functions` | no key parsed | rewrites function names; no callers besides its own `main` |
| 12 | `HybridSolverTester.deleteSimFiles`, `NFSimFileWriter.main`, `StochtestFileUtils`, `ResourceUtil.getLocalSimDir` | local or developer directories | various (sub-agent) | not `/simdata` |

**No Python, shell or SQL lists `/simdata` or parses result names** (sub-agent grep). Python and shell only build names
forward, for example `pythonData/vcelldata/main.py:18-22`, or bind-mount the directories
(`docker/build/service/entrypoint.sh`). The archive root (`vcell.simdatadir.archive.*`, `PropertyLoader.java:83-84`)
is only bind-mounted (`SlurmProxy.java:759-763, 941-974`). No code moves data from primary to secondary or to the
archive, so that movement happens outside these repositories (I).

### 4.1 Worked examples for the two deleters

Key 12345 is live; 1234 is also live.

| File | RSC parses as | RSC correct? | `delsimsdisk2` group 1 | Correct? |
|---|---|---|---|---|
| `SimID_12345_3_.log` (any new-style file) | 12345 | yes | 12345 | yes |
| `SimID_12345_3__001.smoldynOutput`, `…__7.simtask.xml`, `…_myF_….fdat` | 12345 | yes | 12345 | yes |
| `SimID_12345.log`, `.mesh`, `.functions`, `.hdf5` (old) | 12345 | yes | 12345 | yes |
| `SimID_123450003.sim` (old, t 3) | **123450003** | **no: deleted** | **123450003** | **no: deleted** unless 123450003 is any key in the database |
| `SimID_123450003.sim.Z` | 123450003 | no: deleted | 123450003 | no |
| `SimID_1234500.zip` (old, zip 0 of 12345) | **1234500** | **no: deleted** | 1234500 | **no** unless collision |
| `SimID_12345.zip` (old) | 12345 | right if format 1; **wrong** if it is zip 45 of key 123 | 12345 | same |
| `SimID_1234500.hdf5.zip` | 1234500 | no | 1234500 | no |
| `SimID_12345myField_C_0_Volume.fdat` (old resample) | `12345myField` → `NumberFormatException` → skipped | never deleted, even if orphan | 12345 | yes |
| `<owner>_SimID_12345_3__SimID_67890_0_.functions` (merged) | `parts[0]` = owner → skipped | never deleted (regenerable) | **12345** (unanchored `find`) | first key only |
| `MovingBoundary SimID_12345.txt` | `MovingBoundary SimID` → skipped | never deleted | 12345 | yes |
| `SimID_12345_3__FOLDER/` (directory) | 12345 | key right; `File.delete()` fails on a non-empty directory and the failure is ignored (`RSC:218`), so it **leaks** | skipped (`isFile`) | leaks |
| `SimID_12345_3_.fenics/` | 12345 | recursive delete (`RSC:214-217`) | skipped (`isFile`) | leaks |
| symlink `SimID_K_…` to a file | key from the link's name; `File.delete()` removes the link (I: JDK semantics) | | `deleteFileAndLink` deletes **link and target** (`DBC:1515-1522`) | target may be on another volume |
| symlink `SimID_K_j_.fenics` to a directory | `isDirectory()` follows the link, so `FileUtils.deleteDirectoryContents` empties **the target** (`RSC:214-216`; `vcell-util/.../FileUtils.java:87-108`) | **dangerous** | skipped | |
| any file of a never-run child whose data is under parent key P | P is a row the user owns (the foreign key `parentSimRef REFERENCES vc_simulation(id)` keeps it, `init.sql:40`) | kept | kept | yes |
| files of a user whose directory name is not a current userid | not scanned (`RSC:138-141`) | n/a | scanned; keys checked globally | |
| a key whose simulation row was saved after the database snapshot | | deleted (race) | deleted (race) | **no** |

---

## 5. Directories and links
- **User directory:** `<root>/<userid>` (`DSCI:3424-3426`).
  - **Primary** is created on demand (`DSCI:3432-3449`).
  - **Secondary** is consulted only after a primary miss and is never checked for existence (`DSCI:3451-3462`; `SD:78-79, 105-110`).
  - The roots are `vcell.primarySimdatadir.internal` and `vcell.secondarySimdatadir.internal` (`PropertyLoader.java:79-82`).
- **Inside batch containers:** primary is bound at `/simdata`, secondary at `/simdata_secondary`, and the archive at
  `vcell.simdatadir.archive.internal` (`SlurmProxy.java:759-774, 969-976`).
- **REST v2:** uses a primary-first controller, and a secondary-only controller when the user has no primary directory
  (`SimulationStorage.java:82-86, 300-320`).
- **Resolution:** the directory is fixed once by the `.log` probe (§2.2), and every other file must be in that same
  directory. No reader follows a primary-to-secondary pointer file.
- **Symlinks:**
  - Readers use plain `File` APIs, which follow links transparently (I).
  - `DBC.deleteFileAndLink` resolves with `readlink -m` and deletes **both** link and target (`DBC:1487-1525`). Its
    comment refers to links in user directories (`DBC:1300`, `/share/apps/vcell3/users/...pbs.sub`), which is evidence
    that links existed on old storage (I).
- **Subdirectories that belong to a dataset:** `SimID_K_j_.fenics/` (FEniCSx) and `SimID_K_j__FOLDER/` (Langevin,
  including `viewer_files/` and `data/Run<n>/`).
- **Things that belong to a dataset but do not start with `SimID_<K>`:**
  - `<owner>_…SimID_….functions` (merged data, regenerable)
  - `MovingBoundary SimID_K.txt` (location I)
  - MB debug `*.m` files and `frag.txt` (no key)
  - files **inside** `.fenics/` and `_FOLDER/`
  - temporary `.sim` files in `$TMPDIR` or `/tmp` of the compute node (not storage)
  - libzip temp `<zip>.XXXXXX` (non-messaging builds only)
  - MovingBoundary VTU files in the simdata **root**

---

## 6. Truth table

In the table, RSC = ResultSetCrawler and D2 = `delsimsdisk2`. "Claimed" = claimed-set rule (§7).

| Pattern | Owning key, job | Current / legacy | Writer | Reader | RSC key | RSC ok? | D2 key | Claimed set |
|---|---|---|---|---|---|---|---|---|
| `SimID_K_j_.log` | K, j | current | solvers, Java wrappers | `SD:80-113,1480` | K | yes | K | generated name |
| `SimID_K_j_.{mesh,meshmetrics,subdomains,functions,hdf5,h5,comsoldat,mesh.hdf5,tid,hdf5tmp,species,gdat,ida,ode,nc,fvinput,vcg,rv,…Input,…MessagingConfig}` | K, j | current | §1.2 | `SD:160-226` (some never read) | K | yes | K | `SimID_K_` prefix claim |
| `SimID_K_j_NNNN.sim` (loose) | K, j | `-nz` or legacy | FV | via log | K | yes | K | log-listed and prefix |
| `SimID_K_j_NN.zip`, `…NN.hdf5.zip` | K, j | current | FV, Smoldyn, Chombo | via log | K | yes | K | log-listed and prefix |
| `SimID_K_j_.zip` (format 1) | K, j | legacy (I) | none now | `SD:1269` | K | yes | K | generated |
| `SimID_K_j_NNNN.sim.Z` | K, j | legacy | none now | `DataSet.java:283` | K | yes | K | log name + `.Z` |
| `SimID_K_j__NNN.smoldynOutput` | K, j | current | Smoldyn | `SD:905-916` | K | yes | K | prefix |
| `SimID_K_j__<task>.simtask.xml` | K, j | current | `HtcSimulationWorker.java:309` | `SD:1966, 2044` (mismatched) | K | yes | K | prefix |
| `SimID_K_j_<uid>.fdat` | K, j (content from field data F) | current | `FiniteVolumeFileWriter.java:1665` | solver | K | yes | K | prefix |
| `SimID_K_j_<dom>…vtu/.fvindex/.visMesh/.chomboindex/.movingboundaryindex` | K, j | current | VTK writers | vis | K | yes | K | prefix |
| `SimID_K_j_NNNNNN_<f>_vol<i>.hdf5`, `…NNNNNN.feature_<f>.vol<i>.hdf5` | K, j | current / older | Chombo | `SD:1931-1945` | K | yes | K | prefix |
| `SimID_K_0__{Avg,Std,Min,Max}.ida`, `…__<n>.ida`, `…__<n>.json`, `…_<i>.log`, `…_P.log`, `…__clusters_*.csv`, `…__VIEW_Run0.txt`, `…__SiteIDs_Run0.csv` | K, 0 | current | LangevinNoVis, Slurm template | `SD:757-842` | K | yes | K | prefix |
| `SimID_K_j__FOLDER/` | K, j | current | LangevinNoVis | `SD:788-842` | K | key yes; delete fails (leak) | skipped | prefix (directory: delete recursively, never through a link) |
| `SimID_K_j_.fenics/` | K, j | current | vcell-fenics | `FenicsBundle` | K | yes (recursive; follows a link) | skipped | prefix (same) |
| `SimID_K_j_mb.xml` | K, j | current | `MovingBoundarySolver.java:57` | solver | K | yes | K | prefix |
| `SimID_K.{log,mesh,meshmetrics,functions,subdomains,hdf5}` | K, 0 | **legacy** (to about 2005, I) | none now | `SD:80-113` old branch | K | yes | K | old-style generated |
| `SimID_K<NNNN>.sim` | K, 0 | legacy | old solvers (I) | via log | **K‖NNNN** | **no** | **K‖NNNN** | **log-listed only**; ambiguous without the log |
| `SimID_K<NN>.zip` | K, 0 | legacy | old solvers (I) | via log | **K‖NN** | **no** | **K‖NN** | log-listed only |
| `SimID_K.zip` | K (format 1), or a prefix key (format 2) | legacy | old (I) | `SD:1269` | K | only if format 1 | K | generated for K; a prefix key's log claims it otherwise |
| `SimID_K<uid>.fdat` | K, 0 | legacy (I) | resample for old style (`SD:1837`) | solver | unparseable → kept | n/a | K | `SimID_K` + non-digit claim |
| `SimID_F_0_.{log,mesh,functions,subdomains}`, `SimID_F_0_NN.zip` | field data F | current | `DSCI:1225-1558` | `SD` via `ExternalDataIdentifier` | F | yes, if F in the user's field data | F | prefix, if F's `vc_externaldata` row exists |
| `<owner>_SimID_…functions` | merged view (several keys) | current | `MergedData.java:445` | same | skipped | n/a | first key | **unclaimed**: regenerable, separate rule |
| `MovingBoundary SimID_K.txt` | K | current (I) | `MovingBoundaryFileWriter.java:649` | none | skipped | n/a | K | unclaimed by prefix: needs a rule |
| MB debug `*.m`, `frag.txt`, Chombo `pout.N` | none | current | solvers | none | skipped | n/a | no match | unclassified |
| anything else not starting with `SimID_` | ? | ? | ? | ? | skipped | n/a | no match, kept | unclassified |

---

## 7. Recommended classification rule

### 7.1 The claimed-set rule

Implemented by `vcell-su result-set-reclaim`; see [result-set-reclaim.md](result-set-reclaim.md) §5 for where it
differs from the rule below.

For each user directory, on primary and on secondary **separately**:

1. **Live keys** = keys of `vc_simulation` rows owned by the user (any version), plus keys of `vc_externaldata` rows
   owned by the user. Parents are included automatically, since they are rows. Snapshot the database **after** listing
   the directory, not before (see W3 below).
2. **Claims by prefix:** for each live key K, claim every entry whose name starts with `SimID_K_`. This covers all new
   style, every job, every solver and both directories.
3. **Claims by old-style generation:** for each live K, claim every entry named `SimID_K` followed by `.`, or by a
   non-digit other than `_`. This covers the unindexed old-style names and old `.fdat`.
4. **Claims by index:** for each live K that has `SimID_K.log`, and also for each `SimID_K_j_.log`:
   - parse the log with `SimulationData`'s grammar (§3.1);
   - claim every listed name, plus `<name>.Z`;
   - for format 1, claim `SimID_K.zip` / `SimID_K_j_.zip`.
   This is the **only** step that can claim `SimID_K<digits>.sim/.zip`.
5. **Cross-dataset claims:** none are needed for files. Field data is kept alive by its own database row (step 1), and
   `.fdat` names carry the consuming simulation's key. If the policy ever becomes "field data unused by any live
   simulation is deletable", the uses must come from `vc_mathdescextdata` **and** from the field-data keys embedded in
   `.simtask.xml`, `.fvinput` and `.smoldynInput` (ROI and DataProcessing uses, §3.3).
6. **Everything unclaimed** is an orphan **candidate**, still subject to the symlink, age and unclassified rules below.
   An entry that starts with `SimID_<digits>` followed by a digit run that is **not** log-listed by any live key, while
   some live key is a proper prefix of it, must be reported as **ambiguous**, not deleted (see W1).

### 7.2 Is it complete and safe? Remaining cases it gets wrong or must special-case
- **W1. Old-style data whose log is missing or unreadable.**
  - Step 4 cannot claim `SimID_K<NNNN>.sim` / `SimID_K<NN>.zip`, so they would look like orphans even though K is live.
  - The ambiguity guard in step 6 (a live key is a proper prefix of the digit run) catches them. It also catches
    harmless coincidences, which only produces false "keep / ambiguous" results.
- **W2. Log-listed zip gaps.**
  - Zips that exist but were never logged (a crash between zipping and logging, `SimTool.cpp:597-627`) are still
    claimed by the prefix claim (new style).
  - For old style they are not claimed, and the ambiguity guard is the protection.
- **W3. In-flight runs and newly saved simulations.** Files can appear for a key that is not yet in the snapshot.
  Mitigations: snapshot the database after the directory listing, and require a minimum file age (both directions are
  covered in project history: the cleanup-vs-save race).
- **W4. Symlinks.**
  - Never follow them. Classify the link name only and delete only the link, or skip links entirely.
  - Both existing tools get this wrong: `RSC` empties a linked `.fenics` target, and D2 deletes link targets.
- **W5. Directories.** `_FOLDER/` and `.fenics/` must be handled as units: recursive delete, no link following, and
  the depth checked. Both existing tools leak `_FOLDER/`.
- **W6. Shadowed copies.** The same key may exist on primary and on secondary, or in both styles. The claimed set keeps
  both. Deciding to remove the unreachable copy (§2.2: old style shadowed by new, secondary shadowed by primary) is a
  separate policy decision, not orphan cleanup.
- **W7. Files with no key or outside the user directory.** These are never claimed and must be **unclassified, not
  deleted**:
  - `<owner>_…functions` (merged; regenerable)
  - `MovingBoundary SimID_K.txt`
  - MB debug `.m` files
  - libzip temp files (claimed by prefix, but they may be live during a run; age rule)
  - MovingBoundary VTU in the simdata root
- **W8. Cross-owner storage.** Results live under the simulation **owner's** directory, and a cross-owner parent is not
  followed (`DataSimulationDbDriver.java:21-27`). Per-user claiming is therefore correct. Directories whose name is not
  a current userid (renamed or deleted accounts) are not covered by step 1 and must be handled explicitly (`RSC` skips
  them, `RSC:138-141`).
- **W9. A key can be "live" in the database while its data is unreachable.** For example, `SimID_K.log` with job 3
  throws (§2.2). That is not a deletion problem: the claimed set keeps it.
- **W10. Field data.** A `vc_externaldata` row keeps F's files. A deleted row leaves F's files unclaimed while
  `.fdat` files derived from F (claimed by the simulation key) remain. That is correct; nothing reads F's files
  through the `.fdat`.

### 7.3 Compared with parse-and-look-up
- Every new-style row in §6 gives the same answer under both rules.
- They differ on:
  - **old-style `.sim` / indexed `.zip` / `.sim.Z`:** parse-and-look-up deletes live data; the claimed set keeps it.
  - **`SimID_K.zip` in format 2:** parse-and-look-up attributes it to the wrong key; the claimed set uses the log.
  - **directories and symlinks:** the rules in W4 and W5 are needed in either case.
  - **merged and space-containing names:** both leave them alone; W7 makes that explicit.

---

## 8. Open questions that need storage evidence

**How to collect it:** one **read-only, paced** listing per root. Use `find <root>/<user> -maxdepth 1 -printf '%y %s %T@ %f\n'`
(no `-L`, so no link following), user by user with sleeps, written to a file. Never run `find /` in a pod. Then answer
these offline:

1. **Do old-style datasets still exist, and where?**
   - Count `^SimID_[0-9]+\.log$` per root.
   - For each one, read that log (a single small read) and record its format:
     - 3 or 4 tokens per line;
     - whether it lists `SimID_K<NN>.zip`;
     - whether `SimID_K.zip` exists.
2. **Do any old-style `.sim` / indexed `.zip` / `.sim.Z` exist?** Match `^SimID_[0-9]+\.(sim|sim\.Z|zip|hdf5\.zip)$` and
   check each against a log that lists it. This is the exact population both existing tools would delete wrongly.
3. **Genuine old-style ambiguity:** any directory where two old-style log keys are prefixes of one another (for example
   both `SimID_12345.log` and `SimID_1234500.log`).
4. **Both styles for one key** (`SimID_K.log` and `SimID_K_j_.log` together), and **the same key on primary and
   secondary.**
5. **Symlinks:** count `%y == l` entries per root, and where they point (`readlink`, without deleting). This confirms
   whether old storage used links (`DBC:1300`).
6. **Directories:** count `.fenics/` and `_FOLDER/` per root, with their sizes (`du` on a sample only).
7. **Unclaimed non-`SimID_` names** per root: what they are (merged `.functions`, `MovingBoundary …txt`, `.m` debug
   files, `zi*` zip temp files, anything else).
8. **Zip index range:** any `_[0-9]{3,}\.zip` (≥ 100 zips, which the solver's `getZipCount` misparses), and any zip not
   listed in its own log.
9. **Simtask files per job**, to measure how often the taskID differs from the jobIndex (the reader mismatch in §3.4).
10. **MovingBoundary VTU in the simdata root:** count `SimID_*vtu` directly under the root.
11. **The current maximum key** (`SELECT MAX(id)`, or `newSeq` `last_number`, read-only and with permission). It bounds
    the numeric-collision analysis in §2.4. Code shows only `301441123` (`SD:763`).

**Not settled from code:**
- Which solver binaries wrote the old-style datasets, and whether they used format 1 zips, format 2 zips, or loose
  `.sim` (Q1, Q2).
- Where production Chombo and Hy3S binaries come from, since they are not in the Docker build.
- Where `MovingBoundary SimID_K.txt` lands (the solver working directory).
- What, outside these repositories, moves data to secondary or to the archive, and whether it leaves links behind.
