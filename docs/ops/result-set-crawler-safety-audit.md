# Safety audit: `vcell-admin result-set-crawler` (before `--remove` on production storage)

**Date:** 2026-12-05. **Code read:** `origin/master` at `11b90ad4d9`. **Method:** read-only review of the code and docs.
Nothing was run against the database or storage.

**Follow-up:** the fixes are implemented in a new tool, `vcell-su result-set-reclaim`
([result-set-reclaim.md](result-set-reclaim.md)), and `result-set-crawler --remove` now refuses.

**Verdict: do not run `--remove` as the code stands.** The rule itself ("keep `SimID_<key>_*` only if `<key>` is
one of the owner's `vc_simulation` or `vc_externaldata` rows") holds up for the data model as it is today. Parents are
same-owner rows that FKs keep alive, and solver output always goes to the simulation owner's directory under the
simulation's own key. The **tool around the rule** is not safe for a reclaim at the scale DM-7 measured (605,681 of
631,117 datasets in 23 directories):

- no global sanity check on the database answer;
- a mis-parse that deletes live legacy data;
- symlink handling that can delete on the archive;
- deletes are not checked, and the log says "deleted" whatever happens;
- no age guard, no sizes, no quarantine, no tests.

The fixes are in §3 and the procedure in §4.

Source under review:
- `vcell-admin/src/main/java/org/vcell/admin/cli/sim/ResultSetCrawler.java` (cited as `RSC:<line>`)
- `vcell-admin/src/main/java/org/vcell/admin/cli/sim/ResultSetCrawlerCommand.java` (cited as `RSCC:<line>`)

## 1. What the crawler does (exact behaviour)

1. **Users.** `getUserInfos` (`RSC:70`) runs `SELECT * FROM vc_userinfo` (`UserDbDriver.java:417-450`).
   - `-u <user>` keeps exactly one user (`RSC:73-77`).
   - `--start-username` keeps users whose name sorts at or after the given one, ignoring case (`RSC:78-81`).
   - With neither option, every user is kept.
   - `UserDbDriver` returns `null` for zero rows, so `RSC:72` would throw a NullPointerException. That is safe: the run aborts.
2. **Directories** (`RSC:114-154`).
   - The tool lists `primaryDataRoot` and `secondaryDataRoot`, then keeps a directory whose name **exactly** (case-sensitively) equals a userid (`RSC:138`).
   - Directories with no matching user are skipped.
   - The test `secondaryDataRootDir.length() > 0` (`RSC:124`) is meaningless for a directory: `File.length()` of a directory is unspecified. If it returns 0, **secondary is silently skipped**. That is safe, but the scan is incomplete.
3. **Keep-set per user.** It is built once per user, before the directory is listed (`RSC:99-100`, `176-182`).
   - `getSimulationInfos(user, false)`: `vc_simulation WHERE ownerRef = <user>` (`DbDriver.java:1940-1942`, `SimulationTable.getInfoSQL`).
     - It returns all versions and archived/published rows, children included.
     - It goes to the database directly: no cache, no `ROWNUM`, no `setMaxRows`.
     - SQL errors throw after one retry on a bad connection (`DBTopLevel.java:1147-1155`, `DatabaseServerImpl.java:992-1000`).
   - `getExternalDataIdentifiers(user, true)`: `vc_externaldata WHERE ownerRef = <user>` (`AdminDBTopLevel.java:78-97`, `FieldDataDBOperationDriver.java:172-183`). Errors throw.
   - Only `getVersionKey()` is added. `parentSimRef` is not (`RSC:180-182`).
4. **Selection** (`RSC:189-229`). This is a single non-recursive `listFiles` of the user directory (`RSC:234`). For each entry:
   - The name is split on `_` or `.`. If `parts[0]=="SimID"`, `parts[1]` is parsed as `new KeyValue(parts[1])`, which is a `BigDecimal` (`KeyValue.java:27-28`).
   - If the key is not in the keep-set, the entry is selected.
   - A name that fails to parse is skipped. The exception is logged at TRACE only (`RSC:221-223`).
   - Names that do not start with `SimID` are never touched.
5. **Action.**
   - Default is **scan only**. `--remove` is required to delete (`RSCC:31-32,53`).
   - With `--remove`, the tool writes `deleted file(...)` to the report and **then** calls `file.delete()`, ignoring its return value (`RSC:212-218`).
   - A `*.fenics` entry with `isDirectory()` is first emptied recursively with `FileUtils.deleteDirectoryContents` (`RSC:214-217`).
6. **Output.**
   - One report file per user directory, `ResultSetCrawler_<user>_<ms>.txt`, in `-o` (`RSC:166`). A buffered `PrintWriter` is closed in `finally`, so the tail is lost if the JVM is killed.
   - Log4j output is TRACE only.
   - The report has no file sizes, no totals and no per-type breakdown.
   - The command always returns exit code 0, even after a `RuntimeException` (`RSCC:55-58`).
7. **Errors.** An exception while loading one user's keep-set is caught and logged, and that user is skipped (`RSC:104-106`). This is the right direction.
8. **Tests.** None. No test references `ResultSetCrawler`.

## 2. Risks

Severity: **High** = can destroy needed data or make it unreachable. **Medium** = can do so in a plausible corner case, or makes an incident unrecoverable or undiagnosable. **Low** = cosmetic or theoretical.

| # | Risk | Status | Severity |
|---|---|---|---|
| R1 | No global sanity check: a wrong or partial database deletes everything | **Unsafe** | High |
| R2 | Old-style legacy names are mis-parsed, so live data is deleted | **Unsafe** | High |
| R3 | Symlinks: a symlinked user directory or `.fenics` bundle is deleted on the archive; per-file links are cut | **Unsafe / unknown** | High |
| R4 | No dry-run sizes, no quarantine, unchecked deletes, false "deleted" log, exit code always 0 | **Unsafe** | High (operational) |
| R5 | Timing: rows created after the per-user snapshot | **Unsafe (narrow window)** | Medium |
| R6 | Directory name ↔ userid mapping (rename, reuse, case) | **Unknown** | Medium |
| R7 | Legacy `fieldDataAdd` with a caller-supplied owner | **Unsafe (legacy path)** | Medium |
| R8 | Langevin `SimID_K_0__FOLDER/` directory | **Unsafe (silent no-op, false log)** | Low |
| R9 | Child-simulation `.fdat` with the parent's key; child runs named `null_j_` | **Unknown, theoretical** | Low |
| R10 | Database restore or point-in-time recovery after deletion | **Unsafe (irreversible)** | Medium |
| P1 | Parent/child: parent row deleted while a child points to it | **Safe** | — |
| P2 | Field data (`vc_externaldata`, `fieldDataCopySim`) | **Safe** (except R7) | — |
| P3 | Files written before their row | **Safe** for server runs | — |
| P4 | Data stored under a different owner's directory | **Safe** (no such writer today) | — |
| P5 | Concurrency with `DBBackupAndClean` and the cascades | **Safe** (with R5's caveat) | — |
| P6 | Database error in one user's query | **Safe** (that user is skipped) | — |
| P7 | Non-`SimID` files, exports, merged data | **Safe** (never touched) | — |

### R1: no global sanity check on the database answer (the most dangerous failure)

A **thrown** error is safe (P6). The danger is a database that **answers successfully but wrongly**. Some cases:
- the CLI configured against the wrong schema or instance, for example a PostgreSQL test database or a partially restored copy that has the users but not their simulations;
- a future refactor of `getSimulationInfos` that filters rows (by `versionFlag`, by privacy, or through a cache);
- a user whose rows were transiently missing.

In each case `getSimulationInfos` returns an empty or short array without error. Every `SimID_` file of that user is then selected and, with `--remove`, deleted (`RSC:99-103,200`). Nothing compares the answer against an expectation. A user with zero rows but a full directory looks exactly like this failure.

By contrast, `DBBackupAndClean delsimsdisk2` refuses to run with fewer than 500,000 simulation keys (`DBBackupAndClean.java:1174-1176`). The crawler has no equivalent check.

Dev and prod share one Oracle schema **and** one storage system. A run from either site's configuration deletes the same files. A misconfigured dev CLI is therefore a production deletion.

### R2: old-style legacy names are mis-parsed, and live data is deleted

Old-style data (`VCSimulationDataIdentifierOldStyle`) is named `SimID_K` with **no** `_job_` suffix (`SimulationData.java:1846-1855`). Suffixes then run straight onto the key:
- the zip probe `SimID_K00.zip` (`createCanonicalSimZipFileName`, `SimulationData.java:1773-1776`, probed at `:1270`);
- per-time `SimID_K0003.sim` (`:1754-1760`);
- old-style `.fdat` (`:1840-1842`).

`split("_|.")` gives `parts[1] = "K00"` or `"K0003"`. `BigDecimal` parses that as a valid but **different** number, which is never in the keep-set, so the **file is selected even though its simulation row exists**. Letter suffixes throw and are kept. New-style names always have `_` after K and are parsed correctly. Old-style data is ancient (pre-job-index) and most likely sits behind the pre-2020 symlinks (R3), so deleting it would cut the link to archived, still-referenced data.

### R3: symlinks and storage tiers

What is known:
- #2457 (`docs/ops/public-data-storage-tier-2026-12.md`, open PR) found **per-dataset file symlinks** on primary pointing to the archive (cfs12). There are 55,384 public datasets alone, all from before 2020-06-22.
- In pods without the archive mount the links are **dangling**.

How the crawler treats them:
- **A per-file symlink, `--remove`.** `File.delete()` removes the **link**, not the target (`RSC:218`).
  - The archive copy survives, but nothing points to it any more, and primary storage gains almost nothing.
  - For orphaned keys this is harmless but useless.
  - Combined with R2 or R5, it cuts referenced data off from the server.
  - Unlike `DBBackupAndClean.deleteFileAndLink` (`DBBackupAndClean.java:1479-1530`, which deletes link **and** target), the crawler never frees the archive.
- **A dangling link.** It is selected by name like any file and its link is removed. No crash.
- **A `.fenics` entry that is a symlink to a directory.** `file.isDirectory()` follows links, so `FileUtils.deleteDirectoryContents` (`vcell-util/.../FileUtils.java:87-107`, which also follows links through `isDirectory()`) **empties the target directory on the archive**, then deletes the link.
  - `DBBackupAndClean.isFenicsBundle` explicitly excludes symlinks (`DBBackupAndClean.java:1534-1538`); the crawler does not.
  - Low likelihood: FEniCSx is post-2020, and the move was pre-2020.
- **A user directory that is itself a symlink.** `getDirectoriesToScan` uses `isDirectory()`, which follows links (`RSC:143`), so the crawler would list and delete **files on the archive** under that directory.
  - **Unknown:** whether the IT script linked any whole user directories. That must be checked before running.
- **Secondary-only data.** `/simdata_secondary/<user>/` is scanned with the same rule and the same user's keep-set. That is correct, subject to the `RSC:124` bug above.

### R4: operations that make the tool unsafe at this scale

- **No sizes or per-type totals in the scan.** The dry run cannot tell you what you will reclaim, or whether a huge selection is suspicious.
- **No quarantine.** `--remove` is an irreversible `delete()`.
- **Unchecked deletes.** The report says `deleted file(...)` before deleting, and the result is ignored (`RSC:212-218`). A failed delete (a non-empty directory as in R8, a permission error, a stale NFS handle) is logged as a success.
- **Per-file parse errors at TRACE only** (`RSC:221-223`).
- **Exit code always 0** (`RSCC:55-58`). A script cannot tell that the run failed.
- **`--remove` with no `-u`** sweeps every user in one go.
- **A buffered report.** A killed JVM loses the record of the last deletions.

### R5: timing window

The keep-set is a snapshot taken before the directory listing (`RSC:99-103`). Listing and deleting a directory with tens of thousands of entries on Isilon can take minutes. During that time:
- a simulation **saved and started** gets a new key that is not in the snapshot;
- a **field data** entry created from an image or from a simulation (`DataSetControllerImpl.java:1256-1352,1434-1552`; the row is inserted before the files, `FieldDataService.java:247-277`) does too.

Their first files (`.log`, `.functions`, `.simtask.xml`, `.mesh`) can be selected and deleted. Server runs never write before their row (P3), but this window is about a row **newer than the snapshot**. The crawler has **no age guard**. The `DBBackupAndClean` sweep has one (1 hour, `DBBackupAndClean.java:758-789`, the #1993 fix).

### R6: directory name ↔ userid mapping

A directory is matched to a user by exact name (`RSC:138`). The code cannot rule out two cases:
- a userid that was renamed (the directory keeps the old name and is skipped, which is safe);
- a userid that was **reused**, or whose old directory name collides with a new user's name. The old user's whole directory is then judged against the new user's (small) keep-set, which is R1 for one directory.

Case-only differences make a directory unmatched, which is safe. **Unknown:** whether VCell ever renames or reuses userids. No rename path was found in the code reviewed, but this was not searched exhaustively.

### R7: field data written into a directory that is not the row owner's

`fieldDataAdd` writes to `fieldData.owner`'s directory (`DataSetControllerImpl.java:1434`). The legacy RPC path (`DataServerImpl.java:285-310`) takes that owner from the caller. If it differs from the `vc_externaldata` row's owner, the files `SimID_E_0_*` sit in a directory whose keep-set lacks E, and they are deleted. The REST path sets both to the same user (`FieldDataService.java:214-218,236`). **Unknown:** whether any such files exist.

### R8: Langevin `SimID_K_0__FOLDER/`

This is a directory (`SimulationData.java:804,834`). Only `.fenics` directories are emptied first. For an orphaned `__FOLDER`, `file.delete()` on a non-empty directory fails silently while the report says "deleted". Nothing is lost, but the log is false and no space is reclaimed.

### R9: child simulations (theoretical)

- `FVSolverStandalone.java:82` and `FiniteVolumeFileWriter.java:1666` name resampled `.fdat` files with `getVCDataIdentifier()`, which is the **parent's** key for a child (`SimulationJob.java:83-85`). If a cross-owner parent ever existed, that file would sit in the child owner's directory under a key the owner does not have, and would be deleted.
- A child run on the server would get `getSimulationID() == null` (`Simulation.java:111-115`), so its files would be named `null_j_` and ignored.
- Both are moot today: the desktop clears a child's version before running it (`ClientRequestManager.java:4235-4242`), and DM-7 count 1 found **0** cross-owner parents (`docs/api-v2-dataset-metadata-design.md` §6.4).

### R10: restore after deletion

VCell has no undelete. But if the shared schema were ever restored to an earlier point (Oracle flashback, a backup restore), rows deleted by the sweep would come back while their files were gone. That produces more #2460-style "`hasData` but no files" rows. Only a quarantine period (§3) makes this reversible.

### P1: parent/child (safe)

- `parentSimRef bigint REFERENCES vc_simulation(id)` has **no ON DELETE** clause (`VersionTable.java:66-67,80-82`; `SimulationTable.java:50,70`; `vcell-rest/src/main/resources/scripts/init.sql:40`). A parent row cannot be deleted while a child references it.
- `DbDriver.deleteVersionableInit` also refuses with a `DependencyException` (`DbDriver.java:853-855`, `2615-2633`).
- The sweep subtracts every non-null `parentSimRef` from its candidates (`DBBackupAndClean.java:726-733`).
- The data simulation is resolved only to a **same-owner** parent (`DataSimulationDbDriver.java:21-74`; run-control design §2.9 rule 3). Its files carry the parent's key in the parent owner's directory, and the parent row is owned by that user, so the key **is** in the keep-set.
- The crawler does not need to keep keys "referenced only as `parentSimRef`": such a key is always a live row of the same owner.
- **Caveats:**
  - Prod's actual Oracle constraint was not inspected (`db-compare-schema` does not compare FKs or indexes, `docs/database-design-patterns.md:1037-1040`).
  - `SimulationDbDriver.deleteSimulationSQL` has dead "delete parent" code (`SimulationDbDriver.java:71-77`), which is harmless.
  - Fix F3 below adds a belt-and-braces check.

### P2: field data (safe, except R7)

- `vc_externaldata` keys are kept (`RSC:177-179`). Simulation and field-data keys come from one sequence (`newSeq`, `init.sql:86`), so they cannot collide.
- `fieldDataCopySim` renames the copied files from K to E and writes them into the requester's directory with an E row owned by the requester (`DataSetControllerImpl.java:1256-1352`; `FieldDataDBOperationDriver.java:35-39`).
- Resampled `.fdat` files next to a simulation carry the **simulation's** key K, not E (`FiniteVolumeFileWriter.java:414`, `SmoldynFileWriter.java:531`, `DataSetControllerImpl.java:3693-3698`), so they live and die with the simulation.

### P3: files before rows (safe for server runs)

- The desktop saves, then runs (`ClientRequestManager.java:4263-4275`).
- Job and run-request rows have FKs to `vc_simulation`.
- Solver output goes to the owner's directory, named by the simulation's own key (`SimulationTask.java:158-159`, `HtcSimulationWorker.java:195-206`, `SlurmProxy.java:655-666`).
- Temporary or quick runs, vcell-cli and `SolverResource` use temp keys and local or temp directories, not `/simdata/<user>` (`TempSimulation.java:36-48`, `ClientSimManager.java:814-816`, `SolverResource.java:58-77`).
- A running simulation's row exists, so its files are kept. A document saved after its simulations ran produces either an unchanged key or a same-owner child (P1).
- The search for writers without rows was targeted, not exhaustive.

### P4: ownership (safe today)

Every server writer found puts data in the **simulation owner's** directory, keyed by that owner's row. Who presses "start", or who the document is shared with, does not change this. Exports go to `exportBaseDir` / `n5DataDir` (`ExportServiceImpl.java:109-127`, `N5Exporter.java:218`), not to user directories. Shared or copied documents get new rows owned by the copier. The only exception found is R7.

### P5: other cleanups (safe)

- The 15-minute sweep (`DatabaseServer.java:62-80` → `DBBackupAndClean.cleanupDatabase`) deletes **rows only**. It skips rows that are less than 1 hour old and rows that are parents (`DBBackupAndClean.java:711-833`).
- Deleted rows are recorded in `vc_simdelfromdisk` (`:824-826`). `ON DELETE CASCADE` removes their `vc_simulationjob`, `vc_simstat` and `vc_simrunrequest` rows (`SimulationJobTable.java:52`, `init.sql:41,55`).
- Files whose rows the sweep removed are exactly what the crawler targets.
- In the mid-save state of #1992/#1993 (ORA-02291), the child rows are already committed when the link rows are not yet, so the simulation rows exist and their files are kept.
- `delsimsdisk` and `delsimsdisk2` can run concurrently with the crawler without harm (both only delete keys with no row), but they should not, so that each run's report stays meaningful.

## 3. Fixes required before `--remove` may be used

Each fix is a code change to `ResultSetCrawler` / `ResultSetCrawlerCommand`, in a separate PR with tests. **None is made in this PR.**

**F1. Global sanity gates. Abort the whole run, deleting nothing, if any of these fails:**
- `count(*) from vc_simulation` is below a floor, as `delsimsdisk2` does with its 500,000 floor (`DBBackupAndClean.java:1174`). Also check that `count(vc_externaldata)` is above zero.
- The schema or instance identity is not the expected one. Print it and require it to be confirmed on the command line, e.g. `--expect-db <service>/<schema>`.
- `getUserInfos` returns null or empty.

**F2. Per-user gates. Skip the user and report it if:**
- the user's keep-set is empty while the directory holds `SimID_` files (never delete an entire directory implicitly);
- the selected fraction exceeds a threshold (e.g. 50% of datasets, or more than N GB) **unless** that user was explicitly approved after a dry run.

  The fraction alone is not enough, given DM-7's 96%; hence approval per user.

**F3. Keep-set belt and braces.**
- Add every `parentSimRef` of the user's rows, and every key in `vc_simulation` under **any** owner. A key that exists anywhere is never deleted from any directory; it is reported as "row exists under another owner" instead.
- Add every `vc_externaldata` key under any owner.

**F4. Strict filename grammar.**
- Accept only `^SimID_(\d+)_(\d+)_` (new-style). Report every other `SimID` name (old-style `SimID_K…`, `null_…`) as **unclassified**, never as a deletion candidate. This fixes R2.
- Log parse failures at INFO in the report.

**F5. Age guard.** Never select a file or directory whose mtime is newer than N days (for example 30). Also re-read the user's keep-set immediately before acting on that user's candidates. This fixes R5.

**F6. Symlink safety. Use `Files.isSymbolicLink`, NOFOLLOW, everywhere.**
- Refuse to scan a user directory that is a symlink.
- Never recurse through a link.
- Report symlinked candidates separately with their targets and whether each target exists. They reclaim nothing on primary.
- Treat archive cleanup as a separate decision, made with IT.

  This fixes R3.

**F7. Dry-run report with sizes.**
- One line per dataset: user, key, file count, bytes (`lstat` for links), newest mtime, type (regular / directory / symlink / dangling), and tier (primary / secondary).
- Totals per user and per file type.
- Machine-readable (CSV or NDJSON).

  This is the default and is **mandatory** before any action on a user.

**F8. Quarantine instead of delete.**
- `--quarantine <dir>` renames candidates (`Files.move`, ATOMIC_MOVE) into a holding directory **on the same filesystem**, e.g. `/simdata/.quarantine/<run-id>/<user>/`, and writes a manifest.
- A separate `--restore <run-id>` reverses it.
- A separate `--purge <run-id>` deletes only after a waiting period, and only what the manifest lists.
- Retire plain `--remove`, or make it require `--purge`.

**F9. Act only from a reviewed manifest.**
- Quarantine takes the dry-run manifest as input and re-verifies each entry (key still has no row, file unchanged since the scan: size and mtime).
- It acts on nothing that is not in the manifest.

**F10. Mandatory scope.**
- `--quarantine` and `--purge` require `-u <user>`, or an explicit list of users. No all-users mode.
- Add `--tier primary|secondary`.
- Add pacing (`--max-files-per-sec`) to protect Isilon and NFS.

**F11. Honest logging and exit status.**
- Log after the operation, with its result.
- Use `Files.delete` / `Files.move` so failures throw and are reported.
- Flush the report per entry.
- Log at INFO with a run id.
- Return a non-zero exit code on any error or skipped user.

**F12. Directories.**
- Handle every directory candidate (`.fenics`, Langevin `__FOLDER`) with an explicit, NOFOLLOW tree walk.
- Report directory sizes.

**F13. Tests.** A `@Tag("Fast")` unit test over a temp directory that covers:
- new- and old-style names, field data and `.fdat`;
- `.fenics` and `__FOLDER` directories;
- per-file symlinks, a symlinked directory and dangling links;
- an empty keep-set (must abort);
- a parse failure;
- files newer than the age guard;
- quarantine and restore round-trips.

**F14 (optional). Cross-check against `vc_simdelfromdisk`.** A candidate whose key is in `vc_simdelfromdisk` was deleted by the sweep, so its row demonstrably existed and was removed. A key that appears **nowhere** (no row, never in `vc_simdelfromdisk`) is anomalous. Report the two classes separately and quarantine the first class first.

## 4. Proposed procedure

1. **Audit** (this document). The lead architect reviews and rules on F1–F14.
2. **Fixes.** Implement F1–F13 in vcell-admin with tests, through the normal review.
3. **Pre-flight checks** (read-only, with IT):
   - Are any user directories (not files) symlinks?
   - Which pod or host will run the CLI, and does it mount primary, secondary and the archive? Dangling-link handling depends on this.
   - Confirm **Isilon snapshots** cover `/simdata` and `/simdata_secondary`, with a retention longer than the quarantine wait, as a backstop independent of the tool.
   - Confirm free space and the quota impact of renames on the same filesystem.
4. **Dry run, per user, paced.**
   - Start with the 23 DM-7 directories and a few small users.
   - Review the reports: totals and sizes, per-type mix, unclassified names, symlinked candidates, any user above the fraction threshold.
   - Spot-check a sample of candidate keys against `vc_simdelfromdisk` and the v2 `run-status` (expect 404) before going on.
   - Record the expected reclaim.
5. **Quarantine, per user.**
   - Begin with one low-risk user, from the reviewed manifest, during a quiet window (no simulations of that user running).
   - Verify that the user's live simulations still open in the desktop and through v2 `info`.
   - Widen gradually.
6. **Wait.** For example 30–60 days, longer than any plausible "where did my results go" report and inside the snapshot retention. Watch support email and the v2 `404 no-results` rate. Restore on any complaint.
7. **Purge** quarantined runs whose wait has expired, from the manifest only, with the report kept in `docs/ops/` (totals only; owner names stay out of git).

## 5. What could not be determined from the code

- **Prod's actual Oracle constraints.** In particular, whether the `parentSimRef` FK exists on prod as the DDL says.
- **The symlink layout.** Whether the IT move linked whole user directories anywhere, or only files.
- **Which pod or host would run vcell-admin**, and what it mounts.
- **Whether any old-style (`SimID_K` without a job index) datasets** or `null_j_` files exist on storage. A read-only name listing can answer this.
- **Whether userids have ever been renamed or reused** (R6).
- **Whether the legacy `fieldDataAdd` path ever wrote under a mismatched owner** (R7).
- **Whether the crawler (or `delsimsdisk`) was run with `--remove` in the past.** It could account for some of the #2460 "`hasData` but no files" rows. Only historical run reports or IT logs can tell.
- **Isilon snapshot coverage and retention.** Confirm with IT.
