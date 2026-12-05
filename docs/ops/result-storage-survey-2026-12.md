# Survey of result storage names (2026-12-05)

**Purpose.** Storage evidence for the open questions in
[`result-file-naming-catalog.md`](result-file-naming-catalog.md) §8 and for the symlink and old-style risks (R2, R3)
in [`result-set-crawler-safety-audit.md`](result-set-crawler-safety-audit.md). This document holds aggregate counts
only. The raw listings contain user names and were kept off git, on the operator's machine.

**Status: partial.** Primary was surveyed for 6,875 of its 8,934 user directories. Secondary was stopped at its root
listing under the slowness rule. The archive was listed at its root only. §1.3 explains what was skipped and why.
Every count below is therefore a **lower bound** for the whole store, but each answer that matters for the
claimed-set rule is already decided by the data collected (§3).

## 1. Method

### 1.1 What was run
- **Where:** the dev `data` pod (`kubectl -n dev exec deploy/data`). Dev and prod share this storage.
- **Commands:** only `find -P <dir> -mindepth 1 -maxdepth 1 -printf '%y\t%s\t%T@\t%f\t%l\n'`, plus `date`.
  - `-P` never follows a link. `%l` is the link text from `readlink`, which is not followed.
  - No recursion, no `du`, no `stat` of link targets, and no file contents were read.
  - Nothing was written in the pod. The loop script was passed on the `sh -c` command line, and the output was
    streamed back to the operator's machine.
- **Pacing:**
  - One directory at a time, with nothing in parallel.
  - 0.2 s sleep between directories, plus 3 s after every 50.
  - `timeout 30` on every directory listing. The loop aborts after 3 consecutive timeouts; that never happened.

### 1.2 Mounts in the pod

| Root | Pod mount | NFS export | Directories at root |
|---|---|---|---|
| primary | `/simdata` | `cfs09:/vcell/users` | 8,934 directories; 176 files; 630 symlinks |
| secondary | `/simdata_secondary` | `cfs07:/ifs/vcell/users` | **≥ 5,629** directories, ≥ 410 files (listing cut off, §1.3) |
| archive | `/share/apps/vcell12/users` | `cfs12:/vcell/users` | 7,867 directories; 558 files; 0 symlinks |

The pod also mounts `cfs09:/vcell/n5` and `cfs09:/vcell/export`; they were not surveyed.

### 1.3 Timing and what was stopped or skipped
- **Root listings:**
  - primary: 20.9 s
  - archive: 18.8 s
  - secondary: **hit the 60 s cap after 6,038 entries**, about 5× slower per entry than primary.
- **Secondary was stopped there,** under the "listing over about 30 s" rule. No secondary user directory was listed.
  cfs07's per-entry rate needs a decision (or IT's view) before it is surveyed.
- **Primary user directories:**
  - The run took 1 h 40 min wall time (4,140 s of it inside `find`) for 6,875 directories and 2.25 M entries.
  - 121 directories took over 10 s.
  - **72 directories hit the 30 s cap.** They are the largest; together about 0.91 M of their entries were seen
    before the cut-off (about 11–17 k each). Their counts are partial.
  - The remaining **2,059 directories**, the tail of the alphabetical order, were **not listed**. The operator's
    network connection to the cluster API dropped (`can't assign requested address`, then `i/o timeout` for 30 min),
    so the run ended there. This was a client-side network problem, not storage slowness: the last directories had
    listed at normal speed.
- **Archive user directories were not listed,** for the same reason. Without them, dangling links could not be judged
  against an archive listing (§2.3).

## 2. Results

### 2.1 Roots and directories (Q1)

**User directories that are themselves symlinks: none on primary.**
- All 8,934 directory entries at the primary root are real directories.
- The 630 root-level symlinks are files, all pointing into the archive root:

| Primary root symlink | Count |
|---|---|
| `SimID_*` vis files (`.vtu`, `.visMesh`, `.chomboindex`) | 493 |
| other `SimID_*` (`.log`, `.functions`, `.cvodeInput`, `.simtask.xml`) | 52 |
| old cleanup-tool reports (`clean_*` / `delsimsdisk*_info.txt`) | 72 |
| other (`testdata_*.txt` and similar) | 13 |

- 75 of these links resolve to archive entries that are **directories named like `.txt` report files**. They are
  artifacts of the copy, not user directories. Secondary has 52 such `.txt`-named directories too.
- The links' mtimes are 2023-05-12.

**Directory names.** No user list is available anonymously (the user endpoints in `tools/openapi.yaml` all need
authentication), so names were not checked against current userids. Name shapes:

| Root | All-digit names | Names with a space, `@` or non-ASCII | `*.txt`-named directories |
|---|---|---|---|
| primary | 72 | 142 | 0 |
| archive | 68 | 37 | 75 |
| secondary (partial) | 51 | 24 | 52 |

- 1,171 primary directories have no archive counterpart.
- 104 archive directories have no primary counterpart.

### 2.2 Name patterns on primary (Q2)

Counts are of directory entries (`f` = regular file, `l` = symlink, `d` = directory) in the 6,875 listed directories.

| Pattern | f | l | d | Bytes (regular files) |
|---|---|---|---|---|
| new style `SimID_<k>_<j>_…` | 819,177 | 1,360,033 | 382 | 49.03 TB |
| **old-style `.log`** `SimID_<k>.log` | **0** | **12,517** | 0 | — |
| old style, key + non-digit suffix (not `.log`) | 0 | 49,111 | 0 | — |
| old style, bare `SimID_<k>` (no suffix) | 0 | 1,807 | 0 | — |
| **old-style digit runs** `SimID_<D>.(sim\|sim.Z\|zip\|hdf5.zip)` | **0** | **0** | 0 | — |
| other `SimID_*` (`SimID_<k>_out.txt`, `_err.txt`) | 21 | 0 | 0 | ~1 kB |
| non-`SimID` names | 6,274 | 766 | 25 | 1.87 GB |

**Selected new-style classes:**

| Class | f | l | d | Bytes |
|---|---|---|---|---|
| indexed zip `_NN.zip` (index < 100) | 73,923 | 110,444 | | 47.64 TB |
| indexed zip, index ≥ 100 | 888 | 11,962 | | 0.90 TB |
| loose per-time `_NNNN.sim` | 1,269 | 21 | | 69 GB |
| post-processing `.hdf5` | 33,215 | 28,734 | | 96 GB |
| `.ida` | 68,472 | 117,163 | | 198 GB |
| `.log` | 105,629 | 187,446 | | 0.8 GB |
| `.simtask.xml` | 115,924 | 140,757 | | 2.6 GB |
| `.fenics/` directories | | | 9 | |
| `_FOLDER/` directories (Langevin) | | | 373 | |
| `.Z` compressed | **0** | **0** | | |
| unindexed `SimID_<k>_<j>_.zip` (format 1) | **0** | **0** | | |

**Old-style suffixes seen**, all as symlinks:
- `.ode` 6,107
- `.cpp` 6,727, `.h` 6,334, `.exe` 4,962, `.obj` 4,974, `.o` 1,826, `.bat` 10. These are compiled per-simulation
  solvers from the old era; the bare `SimID_<k>` entries are likely their executables.
- `.functions` 6,676, `.mesh` 6,455, `.meshmetrics` 894, `.vcg` 1,150
- `.ida` 1,456, `.idaInput` 1,072, `.export` 467, `.log.bak` 1

**Non-`SimID` names:**
- regular files: `.json` 4,155, `.txt` 1,751, `.xml` 329, zip temps `zi*` 8 (1.17 GB)
- symlinks: MovingBoundary debug `*.m` 138, `zi*` 73, old source and object files
- 25 non-`SimID` subdirectories, and 3 `.nfs*` silly-rename links

**Answers:**
- **Old-style datasets do exist on primary: 12,517 old-style `.log` names in 816 user directories.**
- **Every one is a symlink into the archive. No old-style regular file exists on primary.**
- **No old-style `.sim`, `.sim.Z`, indexed `.zip` or `.hdf5.zip` name exists at all**, as file or as link. The
  ambiguous population of catalog §2.4 is **empty** in the surveyed directories. Old-style datasets are present as
  logs, meshes, functions, ODE/IDA results and compiled solver artifacts, but their PDE time-series files are not on
  primary.
- Key range of old-style logs: 2,007,188 to 19,729,249 (6,740 are 7-digit, 5,777 are 8-digit).
- Link mtimes are 2022-05; one is 2019.
- **Both styles for one key in one directory:** 155 keys.
- **Old-style log keys that are prefixes of one another** (catalog §8 Q3): **0**.
- **Secondary: not answered** (§1.3).

### 2.3 Symlinks (Q3)
- **Primary user directories hold 1,424,255 symlinks; every one is per file.**
  - None is named like a directory bundle (`.fenics`, `_FOLDER`).
  - No user directory is a symlink (§2.1).
- **Targets:**
  - 1,424,155 point to `/share/apps/vcell12/users/<same user>/<same name>`, the archive (cfs12).
  - **100 point to `/share/apps/vcell7/users/…`** (mtime 2019-01). That path is not mounted in the `data` pod, so
    these 100 are dangling there. Whether `vcell7` still exists anywhere is a question for IT. They are 30 `.log`,
    30 `.ode` and other small inputs.
  - **None** point to secondary or to another user's directory. None are relative.
- **When:** link mtimes are 2022-05 for 1,424,147 of them, 2023-05 for 8, and 2019-01 for 100.
- **Layout per directory:**

| Directory contents | Directories |
|---|---|
| links only | 4,900 |
| regular files only | 1,563 |
| mixed (real files and links) | 133 |
| empty | 279 |

  - **Most user directories on primary are pure link farms into the archive.**
  - In the 133 mixed directories, new runs write real files beside old links.
- **Dangling links into the archive: not determined.** Archive user directories were not listed (§1.3), and
  per-target `stat` was not used on 1.4 M links, to spare the archive.
  - The next step is a paced one-level listing of the roughly 5,033 archive directories that have links, compared
    by name.

### 2.4 Keys (Q4)

**New-style keys:**
- 144,604 distinct keys. Range 2,005,966 to 331,517,409 for real data. The test keys 453,581,351, 777,777,777,
  888,888,888 and 999,999,999 also appear.
- Percentiles: p1 17.5 M, p10 30.9 M, p50 125 M, p90 273 M, p99 323 M.
- By digit count: 7-digit 436, 8-digit 59,158, 9-digit 85,010.

**Old-style log keys:** 2.0 M to 19.7 M. That overlaps the low end of new-style keys (the switch was gradual; §2.3 of
the catalog dates it to about 2005).

**Collision range:**
- An old key with a 2-digit zip index gives a 9–10 digit number between 2.0 × 10⁸ and 1.97 × 10⁹. That overlaps the
  live range of 2.0 × 10⁸ to 3.3 × 10⁸.
- An old key with a 4-digit time index gives 2 × 10¹⁰ or more, above any key.
- **No file of either form exists**, so no actual collision was found: 0 digit-run names, 0 equal to a seen key.

**Other observations:**
- **Zip index ≥ 100** (catalog §8 Q8): 12,850 names (888 real files, 0.90 TB). The solver's `getZipCount` misreads
  these.
- **Simtask files per job** (catalog §8 Q9):

| Simtask files for one job | Jobs |
|---|---|
| 1 | 230,966 |
| 2 | 8,303 |
| 3 | 1,478 |
| 4–21 | 789 |

  About 4.4% of jobs have more than one, so the taskID ≠ jobIndex reader mismatch is real but uncommon.

### 2.5 Files outside user directories (Q5)

| Root | `SimID_*` vis files (`.vtu` / `.visMesh` / `.chomboindex`) | other `SimID_*` | cleanup reports | other |
|---|---|---|---|---|
| primary, files | 163 (120 MB, all 2026) | 0 | 7 (71 MB) | 6 |
| primary, links | 493 | 52 | 72 | 13 |
| archive, files | 493 (282 MB) | 52 | 8 (85 MB) | 5 |
| secondary (partial), files | 357 (259 MB) | 38 | 10 (115 MB) | 5 |

- **This confirms the catalog's finding:** MovingBoundary and Chombo VTK output lands in the simdata root, outside any
  user directory.
- On primary, the 2026 files are real. The older ones are links to copies at the archive root.

### 2.6 Rough size (Q6), from `%s` with no `du`
- **Primary, 6,875 listed directories:** 49.03 TB in regular files. Indexed zips are 48.5 TB of that, `.ida` 0.2 TB,
  `.hdf5` 0.1 TB, and everything else under 0.2 TB.
- **Symlinks reclaim nothing on primary:** 1.42 M links total 86 MB of link text.
- **Not measured:** the 2,059 unlisted directories, the uncounted tail of the 72 truncated ones, and secondary and
  the archive.

## 3. What this means

### 3.1 For the catalog's open questions (§8)

| Q | Answer |
|---|---|
| 1 | **Yes on primary:** 12,517 old-style datasets (by log), all symlinked into the archive. Log formats were not read (names only). **Secondary is open.** |
| 2 | **No** old-style `.sim` / `.sim.Z` / indexed `.zip` / `.hdf5.zip` names exist on primary. The population both deleters would misparse is empty there. Whether their targets exist on the archive is open. |
| 3 | 0 prefix pairs among old-style log keys. |
| 4 | Both styles for one key: 155 in one directory. Same key on primary and secondary: open. |
| 5 | Links are **per file**, 1.42 M, almost all from 2022-05, into `cfs12` under the same user and name; 100 point to an unmounted `vcell7`. No user-directory links. |
| 6 | `.fenics/`: 9. `_FOLDER/`: 373. |
| 7 | Non-`SimID` names are mostly `.json`, `.txt`, `.xml`, MovingBoundary `*.m` debug files and `zi*` zip temps. |
| 8 | 12,850 zips with index ≥ 100. Zips not listed in their own log: not checked (needs log contents). |
| 9 | 4.4% of jobs have more than one simtask file. |
| 10 | 163 real `SimID_*` vis files at the primary root, plus 493 links. |
| 11 | Code-free bound: real keys reach 331.5 M. A `MAX(id)` query is still the authoritative figure. |

### 3.2 For the claimed-set rule (§7) and the crawler audit
- **R2 / W1 (old-style misparse) is moot on primary for now.** There is nothing for a greedy parse to misattribute,
  because no digit-run names exist. But the 49 k old-style non-digit names and 12.5 k old-style logs are links to
  archive data owned by live keys, so a cleanup must still keep or skip them. The claimed-set step 3 claims them.
  The F4 strict grammar classifies them "unclassified", which is safe.
- **R3 / W4 (symlinks) is the dominant case, not a corner.**
  - 63% of primary entries (1.42 M of 2.25 M) are links.
  - 4,900 user directories contain nothing else.
  - Any tool that deletes per entry must treat a link as "delete the link only, reclaims 0 bytes on primary". It
    must never resolve the link: `delsimsdisk2`'s `deleteFileAndLink` would delete the archive copy.
  - Primary reclaim comes only from the 0.82 M regular files.
- **A symlinked user directory (audit R3) does not occur on primary.** The pre-flight check is answered for primary.
  The 75 root-level links to `.txt`-named archive directories are not under any userid and are skipped by name
  matching.
- **The 100 `vcell7` links** are dangling in this pod. A tool using `File.exists()` would see them as missing data.
  They need an explicit rule (report, don't count as orphan or as data).
- **Directory bundles:** 9 `.fenics/` and 373 `_FOLDER/` are real directories, never links, which bounds the W5
  handling needed today.
- **Still needed before any reclaim decision:**
  1. the remaining 2,059 primary directories;
  2. the 72 truncated large directories, with a longer per-directory cap, which needs a ruling on the 30 s rule;
  3. secondary, after a view on cfs07's speed;
  4. a paced listing of the linked archive directories, for dangling counts and for whether old-style PDE data
     survives there.
