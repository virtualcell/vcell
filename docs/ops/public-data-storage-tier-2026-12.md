# Where the publicly reachable simulation results are stored (December 2026)

A proposal for the lead architect, based on a read-only measurement taken on 2026-12-05. The question: should
publicly reachable results stay on primary storage? That would mean the IT admins' move script skips them, and the
ones it has already moved come back.

## What was measured, and how

**Publicly reachable** means what an anonymous caller can read through the v2 data endpoints:
`AccessPolicy.canReadResults(null, S)` (`vcell-server/src/main/java/org/vcell/access/AccessPolicy.java`, the
`REACH_ANONYMOUS` query; design `docs/api-v2-dataset-metadata-design.md` §2.8, DM-3). In plain terms, S is public
when a public (`privacy = 0`) BioModel or MathModel version links S, or links a child of S that has the same owner
(`parentSimRef = S`).

**The public list came from the anonymous API, with no password and no SQL.** On `https://vcell-dev.cam.uchc.edu`,
the server's own `AccessPolicy` decides what is public, so nothing had to be copied into SQL:

1. `GET /api/v1/vcInfoContainer` (anonymous) lists every public version: 1,264 BioModel versions and 195 MathModel
   versions, from 326 and 45 owners. For an anonymous caller it applies the same rule as `AccessPolicy`
   (`privacy = 0`), and it covers all versions, not only published ones.
2. `GET /api/v2/{biomodels|mathmodels}/{id}/simulation-run-statuses` (anonymous) was called for each of the 1,459
   documents, and all 1,459 answered 200. Each reply gives:
   - every simulation the document links (AccessPolicy branches 1 and 3);
   - the key its results are read from (`dataSimulationId`). For a never-started child with the same owner, that key
     is the parent's, so this also covers that part of branches 2 and 4;
   - the jobs of the latest run.

   One **dataset** is one (`dataSimulationId`, job index) pair. The result was 11,892 public simulations, of which
   7,343 data keys have a run, giving **118,689 datasets**.
3. The remainder of the parent branch is parents of children that did run. Their results are still readable, but no
   document names them. To estimate this gap, I took a random sample of 250 of the 1,264 public BioModels and read
   their VCML (`<ParentSimRef>`). That gave 222 parent keys, of which 213 were already in the list. For the other 9,
   `GET /api/v2/simulations/{key}/run-status` (anonymous) answered 200, which happens only when
   `canReadResults(null, key)` is true. All 9 are single-job simulations (owners schaff and mayya, run 2004–2015), and
   they are included above.
   - Extrapolated to all BioModels, this gap is about 45 simulations, about 0.6%.
   - For MathModels I could not run this step: `GET /api/v1/mathModel/{id}` returns 500 to anonymous callers
     ("Improper parameters for getVersionables"), which is a separate bug.

**Storage.** I ran `probe.pl` (perl, read-only) in dev's `rest-data` pod, which mounts `/simdata` (cfs09, primary)
and `/simdata_secondary` (cfs07, secondary) read-only.

- For each dataset it ran `lstat`, `stat` and `readlink` only on the dataset's own file names, as `SimulationData`
  builds them: `SimID_<key>_<job>_` plus the log, functions, ida/ode, mesh, meshmetrics, subdomains, hdf5 and h5
  extensions, the zip chain `NN.zip`, smoldyn output, and the unzipped `.sim` files the log names. For job 0 it also
  checked the old-style `SimID_<key>_` names.
- It listed no directories and wrote nothing.
- The log file decides the location, in `SimDataFileLocator`'s order.
- Batches were 300 datasets per exec, with a pause between them.
- Every job was probed for simulations with up to 5 jobs. For larger parameter scans, 5 evenly spaced jobs were
  probed and weighted (sample.py). That makes 20,261 datasets probed directly.

**The archive.** Primary's symlinks point to `/share/apps/vcell12/users/...`, the archive (cfs12). `rest-data` does
not mount it, so their targets were stat'ed from the `data` pod, the one dev pod that mounts it. That pod's mounts are
read-write, but `statpaths.pl` only runs `lstat`, `stat` and `readlink`. 79,909 paths were checked, in batches of
2,000.

The tools are in `tools/public-data-storage-tier/`, with the full run in `run.sh`. The raw per-dataset output stays
outside git.

## Results

| class | simulations | datasets (jobs, est.) | probed | bytes (est.) | bytes measured | owners | data dates (log mtime) |
|---|---:|---:|---:|---:|---:|---:|---|
| (a) primary: real files on primary | 2,677 | 61,064 | 6,532 | **23.7 TB** | 12.1 TB | 84 | 2020-07-07 .. 2026-11-18 (median 2023-11) |
| (b) symlinked: primary entry is a link | 4,169 | 55,384 | 12,863 | **4.0 TB** | 3.1 TB | 249 | 2006-02-01 .. 2020-06-22 (median 2016-07) |
| (c) secondary-only: no primary entry | 2 | 2 | 2 | ~0 | ~0 | 1 | 2021-06-17 |
| (d) missing: no files found | 506 | 2,239 | 864 | 0 | 0 | 48 | – |
| **total** | **7,343** | **118,689** | 20,261 | **27.6 TB** | 15.2 TB | 310 | |

The "est." columns extrapolate the sampled scan jobs. "Bytes measured" counts the probed datasets only. A simulation
can fall in two classes when its jobs differ; that happens for 11 simulations.

### The four tiers

The picture has three stores, not the two the move script's description suggests.

- **Every (b) symlink points to the archive (cfs12, `/share/apps/vcell12/users`), not to secondary (cfs07).** All
  55,384 link targets exist there.
- **Secondary also holds an identical copy of every (b) dataset.** All 233,932 linked files are also present on cfs07
  at the same size, 4.0 TB on each store.
- **Some (a) datasets are duplicated too.** About 5,150 of them also have an identical copy on cfs07.
- **(c) is almost empty.** Only 2 datasets are public and on secondary alone, from 1 owner, whose primary user
  directory exists.

The cut-off date is sharp. Every (b) dataset is from before 2020-06-22, and every (a) dataset is from 2020-07-07 or
later. That fits a date-only move of everything older than about mid-2020. The peak is 41,000 jobs from 2016: large
scans by a few owners (marynka, jnosbis, les, Brown).

**What this means for v2.** In `rest-data`, `/share/apps/vcell12` is not mounted, so a primary symlink is dangling.
`File.exists()` therefore returns false and `SimulationStorage.onPrimary` returns **false**, not true. The read then
falls through to secondary and is served from the cfs07 copy.

- A (b) dataset is read by v2 from cfs07.
- The legacy `data` service mounts the archive, so it follows the link and reads the same dataset from cfs12.
- Both reads are off primary.

(The brief's statement that a symlinked dataset is "classified as primary" is true only in pods that mount the
archive.)

### Owners and size

- **Owners.** 310 owners have public results. 249 of them have some public data off primary (b + c).
- **Most bytes off primary (b + c):** marynka 2.29 TB (1,438 jobs), falkenbe 0.32 TB, TomBaden 0.25 TB, jnosbis
  0.17 TB (3,127 jobs), les 0.17 TB, Brown 0.16 TB, jdittman 0.12 TB, sihar 0.10 TB.
- **Largest on primary.** The biggest datasets are luli's 9 × 190 GB single-job runs (2022) and mblinov's 110 GB
  (2026). The biggest simulations are Juliajessica's parameter scans (25–100 jobs, up to about 1.8 TB each, about
  11 TB together). These are extrapolated from 5 sampled jobs each.

## Caveats

- **The public list is complete for AccessPolicy branches 1 and 3,** that is, documents that link the simulation
  directly: every public version, and every simulation they link. It is also complete for the never-started-child
  part of branches 2 and 4.
- **The one gap is parents of children that ran.** From the 20% sample, this is about 45 more single-job simulations,
  about 0.6% of simulations, and it is negligible in bytes. MathModels could not be sampled because of the v1 500.
  An exact count needs the database (a `vcell_dev` query in the style of `ProdEventVolumeTest`). I did not build
  that, because the gap is this small.
- **The anonymous limiter did not refuse anything.** It was in enforce mode during the crawl (fluxcd #80). Every
  enumeration request ended in 200:
  - vcInfoContainer;
  - 1,459 / 1,459 run-status lists;
  - 250 / 250 VCML downloads;
  - 9 / 9 parent checks.

  Not one 429 or 503 was received. The crawlers retry 429/502/503/504 after `Retry-After`, so a refusal could never
  have been counted as "not public". One earlier pass of 250 VCML downloads failed with 500 on the `Accept` header.
  That was not the limiter, and the pass was discarded and run again.
- **Jobs are the latest run's jobs.** A dataset with no `.log` was counted as missing.
  - The class of 2,239 datasets in (d) is estimated from 864 probed ones. 653 of those 864 never had `hasData` set;
    they are never-finished or failed runs, not lost data. 211 claimed data, but no log exists on primary,
    secondary or archive.
  - In (d), the owners with the most probed datasets are schaff (326) and Brown (143).
- **Bytes are a lower bound.** Only the files `SimulationData` reads were counted (see above). Solver input files
  and other extras were not.
- **Dates are log-file mtimes.** A copy can reset them. Many (a) logs are dated 2022-04-02/03, which looks like a
  bulk copy.
- **The data could change by the time it is used.** Public status changes whenever a document is published or made
  private.

## Proposal for the move script

For the lead architect to decide.

1. **Never move a publicly reachable dataset.** Before moving a user's `SimID_<key>_*` files, the script should check
   that the key is not public: anonymous `GET /api/v2/simulations/{key}/run-status` answers 404. That is the
   authoritative check, because `AccessPolicy` itself decides it. For a bulk run, a nightly list built as in steps 1–2
   above works: all 1,459 public documents took about 1.5 hours anonymously at a paced rate, and would take less with a token.
2. **Move back what was already moved.** This is the 4,169 simulations / 55,384 datasets / about 4.0 TB in (b),
   across 249 owners.
   - The data already exists twice, on cfs12 (the link target) and cfs07 (identical copy). Moving it back means
     replacing each primary symlink with a copy from either one.
   - Primary has about 937 TB free (#1966), so 4 TB is about 0.4% of that.
   - The list is `classes.tsv`, class `b-symlinked`, from `run.sh`. Its unsampled scan jobs share their sampled
     jobs' class.
3. **Leave (c) and (d) alone.** (c) is 2 datasets, so there is nothing worth restoring. (d) has nothing to restore.
4. **Separately: secondary holds about 4 TB of copies of linked public data, plus copies of about 5,000 primary
   datasets.** Whether cfs07 is meant to be a mirror, a staging area or the real secondary tier should be settled
   with IT before deciding which copy the move-back uses and which ones are deleted.
