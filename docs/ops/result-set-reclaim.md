# `vcell-su result-set-reclaim`: safe reclaim of orphaned result files

**Status (2026-12-05): never run against real storage or a real database, in any mode, report included.**
Every run needs the lead architect's explicit approval. It has run only in unit and Fast tests, over temporary
directories and a fake key source.

This tool replaces two deleters that must not be used:

- **`result-set-crawler --remove`** now refuses (exit 2). Its scan-only mode still works.
- **`DBBackupAndClean delsimsdisk2`** now refuses before it connects to anything.

Both parse names greedily, so they delete live old-style data. See
[result-file-naming-catalog.md](result-file-naming-catalog.md) §4.1 and
[result-set-crawler-safety-audit.md](result-set-crawler-safety-audit.md).

Code: `vcell-admin/src/main/java/org/vcell/admin/cli/sim/reclaim/`. Tests:
`vcell-admin/src/test/java/org/vcell/admin/cli/sim/reclaim/`.

## 1. The rule: generate, don't parse

The tool works on one user directory at a time, on primary and secondary **separately**. It lists the directory
with `lstat`, so links are never followed. Then it takes a snapshot of **live keys**:

- every `vc_simulation.id`, under **any** owner (audit F3);
- every non-null `vc_simulation.parentSimRef`;
- every `vc_externaldata.id`;
- the user's own rows. These are already in the global set; they are also used for the empty-user gate.

Each entry gets one class. The first rule that matches decides it:

| # | Test | Class | Acted on? |
|---|---|---|---|
| 1 | symbolic link (`lstat`) | `symlink` | never |
| 2 | no `SimID_<digits>` at the start | `unclassified` | never |
| 3 | the digit run after `SimID_` is a live key | `claimed` | never |
| 4 | a live dataset's `.log` lists it, or lists it without `.Z` | `claimed` | never |
| 5 | old style (`SimID_<digits>` then neither `_` nor a digit), and a live key is a proper prefix of the digit run | `ambiguous` | never |
| 6 | matches no catalog pattern, or has the wrong shape (a file where `.fenics/` or `_FOLDER/` is expected, or the reverse) | `unclassified` | never |
| 7 | modified within the age guard. For a directory unit, this is the newest mtime anywhere inside it | `recent` | never |
| 8 | everything else | `orphan_candidate` | **only this class** |

There are also two classes for top-level entries of a root:

- **`unknown_user_dir`**: a directory whose name is not a known userid. It is never scanned.
- **A user directory that is itself a link** is reported as `symlink` and never scanned.

### Why rule 3 is "generate", not "parse"

In every name VCell generates for key K, K is followed by a non-digit:

- `_` in new style;
- `.`, a letter, or `_<job>.simtask.xml` in old style.

The greedy digit run is therefore exactly K, and testing it against the live set is the same as testing every
live key's generated prefix (`SimID_K_` and `SimID_K` plus a non-digit).

The only names whose digit run is *not* their key are old-style indexed names, for example `SimID_123450003.sim`
(key 12345, t = 3) and `SimID_1234500.zip` (key 12345, zip 00). Two rules protect them:

- **Rule 4** (the log) claims them.
- **Rule 5** (the ambiguity guard) keeps them when no log does.

### Rule 4 uses the reader's own parser

- **One parser.** `SimulationData.readLog`'s parsing was moved, unchanged, into
  `SimulationData.parseLogFileContent`. Both the reader and this tool call it.
- **Same file and format as the reader.** `SimulationData.readLogListedFileNames` builds the same
  `SimDataFileLocator` the reader builds. It decides the zip format exactly as the reader does: the unindexed zip
  first, then zip 0.
- **Which logs are read:**
  - `SimID_K.log`, through a `VCSimulationDataIdentifierOldStyle`;
  - `SimID_K_j_.log`, through a `VCSimulationDataIdentifier`.
- **Only live, regular logs.** A log is read only if its key is live and it is a regular file.
- **Symlinked logs are not read.** Links are never followed. A live key's new-style files are claimed by rule 3
  anyway, and its old-style indexed files fall to rule 5.
- **Unreadable logs.** A log that cannot be parsed is reported on the console. Its old-style indexed files fall to
  rule 5.

### Directory units

- **What counts as a unit.** `SimID_K_j_.fenics/` and `SimID_K_j__FOLDER/` are each one unit:
  - measured with a walk that never follows links;
  - moved whole;
  - deleted (by purge) with a walk that deletes a link inside as a link.
- **Never descended into.** The tool never classifies or descends into a unit's contents.
- **Links.** A unit that is a link is a `symlink`.

## 2. Modes

```
vcell-su result-set-reclaim [report|quarantine|restore|purge] [options]
```

| Mode | Needs | Writes to storage | Needs the database |
|---|---|---|---|
| `report` (default) | `--expect-db-url`, `--expect-db-user` | nothing | yes |
| `quarantine` | `--list <reviewed report>`, `--user`, `--confirm`, the `--expect-db-*` pair | renames into `<root>/.vcell-reclaim-quarantine/<run>/<user>/` | yes |
| `restore` | `--manifest`, `--user` | renames back | no |
| `purge` | `--manifest`, `--older-than <days>`, `--user`, `--confirm` | deletes quarantined entries | no |

### `report`

Report mode writes two files to `-o` (default `.`), which must be **outside** every root:

- `reclaim-report-<run>.tsv`, one row per entry, with these columns:
  `root user name class reason key style type bytes mtime_ms mtime_utc entries`.
- `reclaim-summary-<run>.tsv`, with counts and bytes per root, user and class, and a grand total. The same totals are
  printed.

Report mode also behaves as follows:

- **The live-key snapshot.** It takes one global snapshot before scanning; quarantine takes a fresh one.
- **Per-user gates do not stop it.** A user who fails a per-user gate is **flagged**, not skipped: the report and
  the summary are complete, the gate is printed as `GATE:`, and the exit code is 3. Report mode writes nothing to
  storage, and its report is the evidence needed to allow that user.
- **Without `--user`, it scans every known user** on both roots.

### `quarantine`

Quarantine acts on a **reviewed** copy of a report. The reviewer deletes every row that must not be acted on. Only
rows whose class is `orphan_candidate` are considered; all other rows are ignored.

**Before acting on anything**, quarantine:

- checks `--confirm` and `--user`, and the global gates;
- validates the whole list: every row's user must be in `--user`, and every root must be a configured root;
- refuses any name containing `/`.

**For each user directory, then:**

1. List it again with `lstat`.
2. Take a **fresh** live-key snapshot, after the listing, so a key created during the listing is not missed
   (catalog W3).
3. Classify again, logs included.
4. Apply the per-user gates; a failure **aborts**.
5. For each list row, act only if all of these hold:
   - the entry still classifies as `orphan_candidate`;
   - its type, bytes and mtime equal the reviewed row;
   - a targeted database query says its key is still not live;
   - a last `lstat` just before the rename agrees.

   Otherwise the row is `SKIPPED` with the reason, and the exit code becomes 1.
6. Rename the entry to `<root>/.vcell-reclaim-quarantine/<run>/<user>/<name>`:
   - with `ATOMIC_MOVE`, which **fails rather than copies** across filesystems;
   - never over an existing target.

After each successful rename, quarantine writes one row to `reclaim-manifest-<run>.tsv` in `-o`, flushes it, and
prints `quarantined …`. A failed rename is printed as `FAILED …` and is not written to the manifest.

### `restore`

For each manifest row of the `--user` users, restore moves the entry back with `ATOMIC_MOVE`. It refuses when:

- the original path is occupied;
- the quarantined entry has become a link.

Quarantine followed by restore leaves the user directory identical (tested).

### `purge`

For each manifest row of the `--user` users, purge first checks two things:

- **The waiting period.** It skips the row unless the entry was quarantined more than `--older-than` days ago (at
  least 1).
- **That the entry is still there.** It skips the row if the entry is no longer in quarantine, for example because
  it was restored.

It also verifies the manifest row:

- **Where it points.** The row's path must be exactly where quarantine puts it, inside
  `<root>/.vcell-reclaim-quarantine/`. Otherwise the whole run aborts.
- **That nothing changed.** The entry's type and bytes must still match the manifest.

Then it deletes the entry. It prints `deleted …` **after** the delete succeeds; a failure is printed as `FAILED …`.
Purge never deletes anything the manifest does not list.

## 3. Safety gates

Every gate aborts with exit 2, unless the gate's own override is given.

| Gate | Default | Override |
|---|---|---|
| Database identity: the tool prints the JDBC URL and user, and aborts unless they equal `--expect-db-url` / `--expect-db-user` | always on | none: the pair *is* the confirmation |
| `vc_simulation` row count below a floor (as `delsimsdisk2`) | 500,000 (`--min-simulation-rows`) | `--force-low-key-count` |
| `vc_externaldata` row count is zero | on | `--force-low-key-count` |
| User owns no rows | on | `--allow-empty-user <u>` (repeatable) |
| More than this fraction of a user's `SimID_` entries in one root are orphan candidates | 0.5 (`--max-orphan-fraction`) | `--allow-high-orphan-fraction <u>` (repeatable) |
| Age guard: never act on anything modified within N days | 30 (`--min-age-days`) | set a smaller N |
| `--user` required for quarantine, restore and purge | on | none |
| `--confirm` required for quarantine and purge | on | none |

Pacing: `--pace-ms` (default 2000) between user directories.

Exit codes:

| Code | Meaning |
|---|---|
| 0 | success |
| 1 | an error, or an entry skipped because it changed |
| 2 | a gate aborted the run |
| 3 | report only: complete, but a user failed a per-user gate |

## 4. Procedure

Each step needs the lead architect's approval. The procedure follows audit §4.

1. **Pre-flight with IT.** Settle these before any run:
   - which pod or host runs the tool, and what it mounts;
   - that Isilon snapshots cover `/simdata` and `/simdata_secondary`, for longer than the quarantine wait;
   - whether any user **directories** are links.
2. **Report, per user, paced.** Start with a few small users, then the DM-7 directories. Review:
   - the summary;
   - every `ambiguous`, `unclassified` and `symlink` row;
   - a sample of `orphan_candidate` keys, checked against `vc_simdelfromdisk` and the v2 `run-status`.
3. **Review.** Copy the report and keep only the approved `orphan_candidate` rows. Per-user allowances
   (`--allow-high-orphan-fraction`) are decided here.
4. **Quarantine, one low-risk user first**, in a quiet window, then verify:
   - the user's live simulations still open in the desktop client;
   - v2 `info` still works for them.
5. **Wait** 30–60 days. Watch support email; restore on any complaint.
6. **Purge** from the manifest. Keep the manifests and reports off storage, and out of git: they contain user names.

## 5. Where this differs from the catalog's §7 rule, and why

| Difference | Why |
|---|---|
| Live keys are global (every owner, every `parentSimRef`, all field data), not the owner's rows only | Audit F3: a key that exists anywhere is never an orphan anywhere. This only adds claims. |
| The ambiguity guard applies to **every** old-style-shaped name with an unlisted digit run, for any prefix length, not only `.sim` / `.zip` with ≥ 4 / ≥ 2 index digits | It is a superset, and the extra cases only produce `ambiguous` (kept). |
| Old-style names outside the catalog's families (`log`, `mesh`, `meshmetrics`, `functions`, `subdomains`, `hdf5`, `h5`, `comsoldat`, `zip`, `hdf5.zip`, `sim`, `sim.Z`, `<uid>.fdat`) are `unclassified` | No evidence that a writer produced them. |
| A digit run with a leading zero is `unclassified` | `KeyValue.toString()` never writes one, so no writer generates such a name. |
| Symlinked logs are not read | Never follow links. Rules 3 and 5 still keep the dataset. |
| Logs are read only when the directory has an unclaimed `SimID_` entry | Gives the same result: rule 4 can change only unclaimed entries. |
| Report mode flags per-user gates instead of aborting | It writes nothing to storage, and the report is what the allowance is decided from. Quarantine aborts. |
| Report mode takes one key snapshot before listing; quarantine takes one after listing each directory | Report mode is advisory. Quarantine is where W3 matters, and it also re-checks each key individually. |

**Not implemented** (audit items, optional or later):

- **F14:** the `vc_simdelfromdisk` cross-check, which is optional.
- **Per-file pacing.** There is no `--max-files-per-sec`; only users are paced.
- **A `--tier` flag.** To scan one tier, point `--primary-root` and `--secondary-root` at the same directory.
- **Links are never acted on** in this version. The archive links of the 2020 storage move need a separate decision,
  made with IT.
