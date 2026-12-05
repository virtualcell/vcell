# Proposal: sched carries out v2 start and stop requests (API v2 Phase 5, build step 2)

**Status: decided and built.** Q1–Q5 are answered (§6). Built and merged: 2a #2298, 2b #2303 (`RunRequestProcessor`;
see "As built in 2b" in §3.2) and 2c #2302 (see "As built in 2c" in §3.8). The lead architect approved the
`vc_simrunrequest` DDL, and it was applied on 2026-11-30. On dev from 8.3.6.01. The round-3 changes to
`RunRequestProcessor` in #2309 (per-job completeness of a found run, the 2-minute grace for a found partial run, and
re-reading the request before the engine call) went in before the lead architect's per-change OK; he confirmed them
on 2026-11-30 (review round 4). On dev from 8.3.6.02. This is the §4.3 review gate of
[`api-v2-run-control-design.md`](api-v2-run-control-design.md) for build step 2 (§7). Per that gate, the
proposal states which sched code changes, which behaviour changes, and which stays. §6 lists the questions.

Line numbers are from `master` at `4682c6f1b2`, after A, B1 and C of
[`sched-status-guard-proposal.md`](sched-status-guard-proposal.md) were merged.

## 1. What step 2 has to do, and what it no longer has to do

Decided 2026-11-28 (design §6.2, O-1 and O-2): vcell-rest never writes `vc_simulationjob`. It records a
start or stop request in a table, and sched carries the request out.

**Revised 2026-11-30 (lead architect): v1 may change as the migration goes.** The transition is meant to be
fast and stays on the dev site, so compatibility matters less. This replaces P5-21 ("v1 unchanged"). v1
start and stop therefore go through the same request table (§3.8), and vcell-rest's copy of sched's state
machine is deleted. After step 2, **sched is the only writer of job rows on every path**.

Step 2 delivers the table, the sched side and the v1 cut-over. v1 is the request path's first user, and v2
endpoints join it in build step 5.

Since the design was written, two things in its §7 row 2 have changed. This proposal corrects them in the
design document:

- **The deletion is back.** With v1 on the request path, vcell-rest's `SimulationStateMachine` and
  `SimulationDispatcherEngine` copies (773 lines) go.
- **"§5.2 tests pass" is already true.** A (#2283) and C (#2287) fixed the v1-stop overwrite.
  `V1StopVersusSchedCacheTest` (renamed by #2283) is now a regression test. Step 2 changes what it exercises
  (§5).

The design also named a new shared class, `SimulationRunControl.startRun`, holding the start rules. I
propose **not** writing a second implementation of those rules. The request processor in §3 calls sched's
existing engine methods. "One state machine" then means sched's own.

## 2. What sched does today

**Start, RPC** (`SimulationDispatcher.SimulationServiceImpl.startSimulation`, `:141`):

1. `SimulationDispatcherEngine.onStartRequest(vcSimID, user, numJobs, …)` (`:71`) runs these checks:
   - looks up the simulation with `getSimulationInfo(user, simKey)` (`:81`);
   - applies the per-scan limit to non-admins (`:101`);
   - for each job index, calls `SimulationStateMachine.onStartRequest` (`:401`), which refuses a
     non-owner (`:405`) and inserts a new task row via `saveSimulationStartRequest`. That throws
     `RuntimeException` "running already" when the job's latest task is not done (`:431`).
2. It wakes the dispatch thread.
3. It returns the aggregate `SimulationStatus`.

A missing simulation, the per-scan limit and a wrong user are **not** exceptions. Each produces a `FAILED`
status message with job index `-1`, sent to the client topic and returned, but never stored.

**Stop, RPC** (`SimulationServiceImpl.stopSimulation`, `:114`):

1. `onStopRequest` (`:124`) stops each **active** job of the simulation on this site. The state machine
   refuses a non-owner (`:549`), sends `StopSimulation` on the service-control topic, writes `STOPPED`, and
   sends a client message.
2. `htcProxy.killJobs("_" + simKey + "_")` (`:132`).

**The dispatch pass** (`DispatchThread`, `:286`): read all active jobs (`:306`), schedule, and dispatch the
runnable ones. Then wait up to 5 s on `dispatcherNotifyObject` (`:395`), or sleep 1 s if anything was
dispatched.

**Threads that already use the engine:** RPC handler threads (start, stop), the dispatch thread (dispatch,
system abort) and the worker-event consumer. The engine keeps its per-job state machines in a plain
`HashMap` (`SimulationDispatcherEngine.java:31`). Per-job transitions are `synchronized`, but the map is
not. I have not tried to show a failure from this and am not proposing to change it. I mention it only
because §3.2 puts the new work on a thread that already uses the engine, so it adds no new kind of access.

## 3. Proposed change

### 3.1 The table `vc_simrunrequest`

This is an operational table, built by following
[`database-design-patterns.md`](database-design-patterns.md) "Summary: Creating a New Operational Table".
The class is `cbit.vcell.messaging.db.SimRunRequestTable`, next to `SimulationJobTable`.

| Field | Type | Meaning |
|---|---|---|
| `id` | key (`newSeq`) | request id; processing order |
| `simRef` | `NOT NULL` → `vc_simulation` `ON DELETE CASCADE` | the simulation |
| `serverID` | `varchar2(20) NOT NULL` | the site whose sched carries it out, as in `vc_simulationjob` |
| `kind` | `varchar2(10) NOT NULL` | `START` or `STOP` |
| `ownerRef` | `NOT NULL` → `vc_userinfo` `ON DELETE CASCADE` | the simulation's owner, read from the database by the writer |
| `requesterRef` | `NOT NULL` → `vc_userinfo` `ON DELETE CASCADE` | who asked (the owner, or an admin for a stop) |
| `baseTaskID` | `integer` | for `START`: job 0's latest task id when the request was recorded, or `-1` if none (§3.4) |
| `runID` | `integer` | for `STOP`: the run to stop. For an accepted `START`: the run it created |
| `state` | `varchar2(10) NOT NULL` | `PENDING`, `ACCEPTED` or `REJECTED` |
| `problem` | `varchar2(64)` | for `REJECTED`: the problem slug (`simulation-running`, `too-many-jobs`, `not-found`) |
| `detail` | `varchar2(1024)` | human-readable reason, for the problem's `detail` |
| `createDate` | `date NOT NULL` | database clock |
| `processDate` | `date` | when sched decided it |

- **Indexes:** `(serverID, state, id)` for sched's poll, plus `simRef`, `ownerRef` and `requesterRef`.
  Every foreign key is indexed, so a cascading delete in a parent table never scans or locks this table
  (Oracle locks the child table for an unindexed foreign key).
- **DDL:** generated PostgreSQL in `init.sql` (`AdminCli db-create-script`). Oracle DDL is written by hand
  in the PR description and the database document. It is applied to the **shared** database, with the lead
  architect's OK, before the code reaches dev (§3.5 rule 4).
- **Every foreign key cascades** (`simRef`, `ownerRef`, `requesterRef`): a deleted simulation or user drops its
  requests, so the table never blocks a delete made by prod (§3.5 rule 3). Requests are operational and
  short-lived, so there is no history to keep.
- **Cleanup:** `ACCEPTED` and `REJECTED` rows whose `processDate` is older than about 24 h are deleted by a small `@Scheduled`
  job in vcell-rest, in 2c (the v1 writer). **`PENDING` rows are never deleted.** A start waiting for sched
  must survive a long sched outage, or its client would see the previous run's status again (§3.8). Build
  step 3 later folds the cleanup into the event log's (design §3.4).

### 3.2 Sched processes requests at the start of each dispatch pass

There is one new class, `cbit.vcell.message.server.dispatcher.RunRequestProcessor`. The dispatch thread
calls it as the **first** step of each pass, before it reads the active jobs, so a start that it accepts is
dispatched in the same pass. It works like this:

1. It reads up to 50 `PENDING` rows for this site (`VCellServerID.getSystemServerID()`), in id order.
2. It handles them one at a time. An exception in one request is logged and leaves that row `PENDING` for
   the next pass, as a dispatch failure does today. It never ends the pass.
3. It records each outcome with a conditional update, `… WHERE id = ? AND state = 'PENDING'`.

The dispatch pass itself (scheduling, dispatch, waiting) does not change. The wait stays 5 s, so a
request waits at most about 5 s. vcell-rest cannot wake sched's thread, and I am not proposing a channel for
that (it was option B of O-1).

**START** (owner `O`, simulation `S`):

1. Look up `S`'s `SimulationRep`. If it is missing, record `REJECTED not-found`. This needs one new read
   method on `SimulationDatabase`, `getSimulationRep(KeyValue)`, which delegates to
   `DatabaseServerImpl.getSimulationRep` as vcell-rest does.
2. Check whether the request was already carried out (§3.4). If it was, record `ACCEPTED` with that run.
3. If any job of `S`'s latest run is active, **on any site**, record `REJECTED simulation-running`. A
   simulation's task ids are shared across sites (the simulation table is shared), and the engine's own
   "running already" check reads the latest task without regard to site. So a run active on prod also
   blocks a start on dev, as it does today.
4. If `O` is not an admin and `S`'s scan count is above `maxJobsPerScan`, record `REJECTED too-many-jobs`.
   Admin comes from the database's special users, as in the engine.
5. Otherwise call the **existing**
   `simDispatcherEngine.onStartRequest(new VCSimulationIdentifier(S, O), O, scanCount, …)`, unchanged and
   with the same sessions the RPC path uses. Then record `ACCEPTED` with `runID = newTaskID >> 4`, read
   back from job 0.
6. If the engine still refuses (an RPC start of the same simulation won a race, so it throws "running
   already"), record `REJECTED simulation-running`.

Steps 1, 3 and 4 repeat checks the engine also makes. They are here so the processor can give a reason the
API can map (a problem slug), where the engine would only produce an unstored `FAILED` status message.
The engine's own checks still run and still decide.

**STOP** (owner `O`, simulation `S`, run `R`):

1. If `R` is **older than `S`'s latest run**, record `ACCEPTED` and do nothing. Stopping it must not touch
   the newer run. `onStopRequest` stops every active job of `S`, and `killJobs` matches every batch job
   of `S` by name, so either would hit the newer run.
   If `R` is the latest run but **its jobs belong to another site** (their `serverID` is not this
   site's), record `REJECTED wrong-site`. Sched's stop only touches this site's job rows, and a kill must
   never reach another site's solver (#2290, change F). `wrong-site` is a problem type (409), in the catalogue
   since step 4 (#2299).
2. Otherwise (`R` is the latest run), do exactly what RPC stop does, **whether or not the database shows
   an active job**: `simDispatcherEngine.onStopRequest(new VCSimulationIdentifier(S, O), O, …)` and then
   `htcProxy.killJobs("_" + S + "_")`.
   - RPC stop always calls `killJobs`, even when no job is active (`SimulationDispatcher.java:132`).
     That also removes stray Slurm processes of `S` left from earlier runs. The lead architect confirmed
     on 2026-11-30 that miscommunication can leave such processes running, so the request path keeps
     doing this.
   - When the run has already ended, `onStopRequest` finds no active job and changes nothing, so the
     stop is a no-op in the database (design §2.5).
   - To keep the two paths from drifting, I would move those two calls out of
     `SimulationServiceImpl.stopSimulation` into one private method that both call. That is a move, not a
     change, and RPC behaves as before.
3. Record `ACCEPTED`.

**Old runs' processes.** Only the latest run should be active, but stray Slurm processes from earlier runs
can still send worker events. Sched already ignores them: `isWorkerEventOkay` drops any event whose task id
is older than the job's latest task (`SimulationStateMachine.java`, `getTaskID() > workerEventTaskID`).
B1's external-stop kill isn't triggered either, because the event is dropped before any update is
attempted. The request path relies on this check and leaves it unchanged. Starts read only the database's
latest task, never what is running on the cluster.

**Why the dispatch thread and not a new thread:** the dispatch thread already calls the engine and already
reads the database every 5 s. Starts it accepts are
scheduled in the same pass, without waiting for a wake-up. Their `WAITING` rows go through the same
`BatchScheduler.schedule` as every other job (slots, quotas, priorities), so they are dispatched in that pass
only if runnable (Q4, decided). A separate thread would be a fourth concurrent user of the engine's map (§2).

**As built in 2b.** Points the steps above leave open, decided while building or in the reviews of 2b and 2c and
review round 3:

- *Each job's tasks are numbered from that job's own history* (round 3). The engine gives each job of a start the
  task `(its own latest task & mask) + 16` (`SimulationStateMachine.saveSimulationStartRequest`), so the jobs of a
  scan need not share a run number. After a partial start (job 0 inserted, the rest failed and stopped), job 0 is
  one run ahead of the others, and every later start makes job 0 R+2 and the others R+1. The same holds for any scan
  already out of step in the shared database. So "run" here always means job 0's run: `baseTaskID` is job 0's task,
  the run recorded with an accepted START is job 0's, and only job 0 is compared with `baseTaskID`.
- *A run newer than the request (steps 2 and 3).* Every start inserts job 0's task first. So a start made since the
  request shows as job 0's latest run being newer than the `baseTaskID` run: on this site the request is carried out
  with that run (`ACCEPTED`), on another site it is `REJECTED simulation-running`. When step 3 finds an active job,
  the processor reads job 0 again before rejecting: a second sched that checked job 0 before the first sched inserted
  anything, and reads job 1 after, then finds the new run on job 0 and accepts it (review of 2b, reworked in round 3).
- *The row is read again right before the engine is called* (round 3). The poll may be seconds old. If the request is
  no longer `PENDING` (a v1 stop cancelled it, or another sched decided it), it is skipped and no run is created.
- *START step 6.* When the engine throws ("running already", or its insert hits `sim_job_task_unique`) before
  inserting anything, the processor decides the request again with steps 2 and 3 from what is stored now. A newer
  run of this site, made by an RPC start or by a second sched (the rolling-restart case below), makes it
  `ACCEPTED` with that run, as §3.4 says for a run made "in between". Otherwise the error is logged and the row stays
  `PENDING`. The processor counts its own inserts by handing the engine a counting wrapper of the same
  `SimulationDatabase` (the engine is unchanged), so it knows whether a run in the table is its own.
- *Only a complete run is accepted* (review of 2b; per job since round 3). Every job of the scan must have a task of
  this start. How a job is matched to the start:
  - *The processor's own engine call made the run:* job j belongs to it when the call inserted a task for job j. The
    counting wrapper keeps the inserted rows.
  - *The run was found in the table* (another sched, an RPC start, or this sched before a crash): job j belongs to it
    when its latest task is on this site and was submitted in the same second as job 0's new task or later. The
    engine inserts job 0 first and the other jobs after it, in one loop of one sched, so their submit dates (that
    sched's clock) are not earlier than job 0's. Every task of an earlier start was submitted before this start
    began. Both dates are compared in whole seconds: Oracle's `DATE` keeps seconds, while sched's cached statuses
    keep milliseconds, so a cached job 0 at 12:00:00.900 and a re-read job j at 12:00:00 must compare equal. The rule
    goes wrong in three cases:
    - that sched's clock stepped back during the loop;
    - an earlier start's task of job j was submitted in the same second as this start's job 0;
    - a DST fall-back: the `DATE` columns hold local wall-clock time, so a partial or very long insert loop during
      the repeated hour can compare wrongly.

    The rule is tested by Fast unit tests, written when PostgreSQL stored the submit date at midnight (`TO_DATE`);
    `vc_simulationjob` keeps the time of day since #2409 (the other five tables still lose it, #2310).

  A partial run is stopped (as for a cancel: `onStopRequest` and the site-filtered `killJobs`) and the request is
  `REJECTED internal-error`, with a detail saying how many jobs were created. If the processor's own engine call made
  the partial run (it failed midway), that happens at once. If another process made it, it may still be inserting it
  (a second sched), so the request stays `PENDING` until the run has been seen partial for two minutes. A run left
  partial by a crash is then treated as abandoned. The next start of the same scan is accepted normally: its jobs get
  new tasks at their own runs.
- *v1 status after a rejected START* (round 3, vcell-rest). When the newest request of the simulation is a START that
  sched rejected for any reason but `cancelled` or `simulation-running`, and no run newer than its `baseTaskID`
  exists, the v1 status is `FAILED`, with the rejection (`problem` and `detail`) in the details. A
  `simulation-running` rejection means another run is going. It may have started between v1's check and the request,
  so the request's base already is that run. The status is then the stored one, that run's, so pyvcell follows it
  instead of failing. It is not the previous run's status, which
  pyvcell would take as the outcome. A later request or a newer run supersedes it. A simulation that never ran is
  `NEVER_RAN`, not an empty body. This lasts while the rejected row exists (the cleanup deletes decided rows after
  about 24 h).
- *The engine refuses without throwing.* `onStartRequest` returns an unstored `FAILED` status and inserts nothing
  when the simulation can't be read or the scan is over the limit. Job 0's latest run is then the previous one. So
  before recording `ACCEPTED`, the processor checks that this start inserted rows. If it didn't, it logs the refusal
  and records `REJECTED`:
  `not-found` if the simulation is gone, `simulation-running` if a run appeared meanwhile, `too-many-jobs` if the
  scan is over the limit, otherwise `internal-error` with the engine's status in `detail` (review of 2c).
- *Requests that can never be carried out* (review of 2b) are `REJECTED internal-error` with a detail, instead of
  staying `PENDING`, failing every pass and holding one of the 50 places: a START without `baseTaskID`, a STOP
  with a null or negative `runID`, a STOP of a simulation that never ran, and a request of a kind this sched does not
  know. `SimRunRequestTable` maps an unknown stored kind or state to `UNKNOWN` instead of failing, so one row from a
  newer writer cannot stop a site's poll. A request that fails for a transient reason stays `PENDING`; its failure
  is logged with a stack trace at most once per hour per request.
- *STOP of a run newer than the latest* (no such run, a writer error) is `REJECTED not-found`, with no message and
  no kill.
- *A start cancelled while sched carries it out* (found by the 2c builder). A v1 stop can mark the PENDING start
  `REJECTED cancelled` after the engine inserted the new run and before sched records `ACCEPTED`. The STOP that
  vcell-rest records then targets the run that was latest before, or doesn't exist (a simulation that never ran),
  so nothing would stop the new run. When recording an accepted start returns `false`, the processor re-reads the
  request. If it is `REJECTED cancelled`, the processor stops the run because the request was cancelled, exactly as a
  STOP of the latest run does (engine `onStopRequest` and the site-filtered `killJobs`), and logs it. This applies
  on every path that accepts a run, including the re-decision paths. Any other `false` is logged and not acted on.

The shared stop method (`SimulationDispatcher.stopSimulationAndKillJobs`) takes a flag: RPC stop still reads and
returns the status between the engine's stop and the kill, exactly as before; a STOP request skips that read.

**Known costs and limits of 2b** (review of 2b):

- *A STOP runs `killJobs` on the dispatch thread*: `squeue` and `scancel` over ssh, as RPC stop does on its RPC
  thread. This is the cost Q2 accepted by putting the processor on the dispatch thread. It is bounded by the 50
  requests per pass; a slow slurmctld (ssh timeout 120 s) delays that pass's dispatching.
- *A STOP of an ended latest run R can race an RPC start.* If an RPC start creates run R+1 between the processor's
  read of the latest run and its `onStopRequest`, the stop reaches R+1's `WAITING` rows, because `onStopRequest`
  stops every active job of the simulation. RPC stop and RPC start have the same race today; the request path adds
  no new kind of it.
- *If stopping a cancelled start fails,* nothing retries it: the request is already decided. The failure is logged
  at `ERROR`, and the run may still be dispatched.
- *A transient read error swallowed by the engine becomes a permanent rejection.* When the engine's
  `getSimulationInfo` fails, it returns a `FAILED` status instead of throwing, so the processor cannot tell a
  transient error from a permanent one and records `REJECTED internal-error`. The client may start again.

**Relation to #2290** (sched stop robustness, proposed the same day). That proposal's change D makes a
stop survive a job that finishes during it, E stops any solver that reports for a task the database shows
`STOPPED`, and F limits `killJobs` to this site. The STOP path here calls the same engine method and the same
`killJobs`, so it gets all three; it doesn't repeat them.

**Constraints found while building 2a (#2298) and step 4 (#2299).** 2b must respect these.

- **"Not decided" after a retried completion.** `completeSimRunRequest` re-reads the row when its conditional
  update changes nothing, and reports success when the row already holds the requested decision. The processor
  treats `false` as "decided differently or missing": log it, and don't act on the request again. **One
  exception:** when recording an accepted START returns `false` and the request now reads `REJECTED cancelled`
  (a v1 stop cancelled it while sched carried it out), sched stops the run it just created, because the request
  was cancelled. It doesn't rely on a STOP row: vcell-rest's STOP targets the run that was latest before, and when
  the simulation never ran it records no STOP at all (found in the 2c review).
- **Two scheds on one site during a rolling restart.** The conditional update guarantees one decision per
  row, not one execution. Two scheds could both run the engine for the same PENDING START before either
  records it. The engine's own "running already" check and `sim_job_task_unique` refuse the second insert,
  and §3.4 makes the loser end `ACCEPTED` with the same run, so at most one run is created. A test with two
  processors on one database covers it.
- **`cancelled` on the wire.** The table stores a cancelled start as `REJECTED` with problem `cancelled`
  (§3.8). The step 4 DTO exposes it as its own state, `cancelled`, because nothing went wrong. The step 5
  mapper translates between the two.
- **Poll errors.** `getPendingSimRunRequests` logs only at DEBUG and doesn't retry. The processor does the
  once-per-hour logging (§3.5).

### 3.3 The owner as the acting user

Sched's state machine refuses a start or stop by anyone but the owner (`:405`, `:549`). The processor always
passes the **owner** as the acting user, and records who actually asked in `requesterRef`.

- For starts the two are always the same: the design allows only the owner to start (P5-6).
- For stops, the design lets an admin stop any run (P5-6). vcell-rest authorizes that (design §2.4) and
  records the admin as requester. Sched then runs the stop as the owner.

The state machine's owner check stays as it is and still guards the RPC path. **This is question Q1.**

### 3.4 A request is carried out at most once

The request row and the new task rows are written in separate transactions. The rows are written by the
engine, which I am not changing. So sched could stop between inserting the task rows and marking the
request `ACCEPTED`. If it then reprocessed the request after a restart, the run would most likely still be
active and the request would be wrongly `REJECTED simulation-running`. If the run had already ended, a second
run would start.

`baseTaskID` prevents both outcomes. The writer stores job 0's latest task id when it records the request.
In START step 2, the processor compares the **run** of job 0's latest task now (`taskID >> 4`) with the run of
`baseTaskID`. It compares runs, not raw task ids. Retries were turned off more than ten years ago, but the
task id's low four bits are still reserved for a retry counter (`SimulationStatus` task-id layout), so
comparing runs stays correct if retries return:

- if the run is higher, a run has started since the request. That run is either the one this request made before
  a crash, or one that an RPC start from the same owner made in between. Either way the owner asked for a
  run and has one, so the request is `ACCEPTED` with that run's id.
- if it is the same, nothing has started yet, and the request is processed.
- if the newer run's jobs are on **another site**, the request is `REJECTED simulation-running`, not
  accepted: that run is not one this site's sched made or controls.

**Two requests for the same start.** If two `START` requests for `S` are both `PENDING` (the writer's
"a start is already pending" check raced), the first creates the run. The second then finds a newer run
from this site, and ends `ACCEPTED` with **the same run**. That is deliberate. Both clients asked for a
start, and both get the one run, so at most one run is created. The design's §2.5 and §5.3 say the same
(updated with this proposal).

This needs no clock comparison (sched's `submitDate` is the JVM clock, `createDate` the database's) and no
change to `vc_simulationjob`.

STOP needs no such guard: stopping a stopped run is a no-op.

### 3.5 The shared database is the compatibility boundary

**Dev, stage and prod share one database.** Services in all three namespaces connect as `vcell_service` to the
same `VCELL` schema on the production Oracle (vcell-fluxcd `kustomize/config/{dev,stage,prod}/shared.env`).
There is no dev or stage schema. So prod never sees dev's or stage's APIs, but it reads everything they write. **The compatibility line is the shared tables, not the API.** Dev's REST surface,
v1 included, may change during the transition. The database follows this rule:

1. **Schema changes to shared tables are additive only.** New tables, or new nullable columns that prod's
   release ignores. No renames, no dropped or retyped columns, no new `NOT NULL` or `CHECK` constraints on
   existing tables.
2. **Dev writes only values prod's release can read.** No new `schedulerStatus` codes, no new `statusMsg`
   formats, no new meanings for existing columns. Rows dev writes into shared tables are written by the
   same code paths prod runs. (§3.8 helps here: it moves dev's v1 job-row writes from vcell-rest's 2024
   copy of the state machine, which has drifted from sched's code, onto sched's own code.)
3. **New tables must not obstruct prod's writes.** Their foreign keys into existing tables either cascade
   or don't exist, so a delete prod makes is never refused because of a dev row.
4. **Every DDL statement is a change to prod's database.** It needs the lead architect's explicit OK
   before it runs. It runs as the `vcell` schema owner (the service accounts have no `ALTER`), it is
   recorded in `docs/database-design-patterns.md`, and it is applied before any image that depends on it.

**How step 2 meets the rule:**

- `vc_simrunrequest` is a new table (rule 1). Prod's 8.1 code never reads or writes it.
- Its foreign keys all cascade (rule 3, §3.1). Prod's cleanup sweep deleting a simulation, or an admin
  deleting a user, removes that simulation's or user's requests and is never blocked by them.
- The job rows that requests produce are written by sched's engine, the same code that writes them today
  (rule 2). `serverID` keeps dev's rows and prod's apart, as it does now.
- **A dev insert can lose a race with prod's cleanup sweep**, the same pattern as the ORA-02291 save
  incident. The simulation is deleted between vcell-rest's lookup and the insert, so the insert fails on
  the foreign key. vcell-rest maps that failure to `404 not-found`, not to a `500`.
- **Prod's schema check is unaffected.** `CompareDatabaseSchema` walks the software's own table list
  (`SQLCreateAllTables.getVCellTables()`) and reports tables missing from the database, not extra ones.
  So prod's `db-compare-schema` will not flag `vc_simrunrequest`.
- **The DDL (rule 4)** is in the 2a PR description, written for Oracle. It runs once, with your OK, before
  dev gets 2b and 2c. There is no runtime switch: v1 depends on the processor (§3.8), so a switch that is
  off by default would only break v1 starts.

As a guard, if the table cannot be read, the processor logs at most once per hour and the pass continues.
Dispatch never depends on the request table.

### 3.6 What does not change

- `SimulationStateMachine`: no line changes.
- `SimulationDispatcherEngine`: no line changes.
- The dispatch pass's scheduling, dispatch, wait and sleep; the `ZombieKiller`; the
  `TerminalStateReporter`; the queue flusher; worker-event handling, including B1.
- RPC start and stop. The stop body moves into a shared private method, with no change in behaviour.
- v0 REST start and stop, which forward to sched over RPC.
- The client-topic messages. A start or stop through a request sends the same `StatusMessage`s as one
  through RPC, so desktops listening on v0 `/events` see v2-started runs.

### 3.7 What changes in behaviour

- Sched reads `vc_simrunrequest` once per pass. That is one indexed query every 5 s or less per site.
- A request recorded by any process for this site is carried out within about 5 s. That is the new path
  O-1/O-2 decided on.
- v1 start and stop become asynchronous (§3.8).

### 3.8 v1 start and stop through the request table

**`POST /api/v1/Simulation/{simID}/startSimulation`:**

1. Check the owner, as today (`SimulationRestService.getAndCheckSimRep`).
2. Answer at once with `409 simulation-running` when a run is active or a start is already pending.
   Today this is a `500`.
3. Answer at once with `409 too-many-jobs` when the owner is not an admin and the simulation's scan
   count is above `maxJobsPerScan`. Today v1 returns `200` with a `FAILED` status message.
4. Otherwise record a `START` request and return.

The response keeps its schema, `StatusMessage[]`, but is an **empty list**. pyvcell, the only caller,
ignores it.

**`…/stopSimulation`:**

1. Check the owner.
2. If a `START` request is still `PENDING`, cancel it: mark it `REJECTED cancelled`, with a conditional
   update on `state = 'PENDING'`. If sched picked it up first, the update changes nothing, and step 3
   stops the run it created.
3. Record a `STOP` request for the simulation's latest run, **whether or not it is active**. Sched then
   does what RPC stop does (§3.2), including the site-filtered kill that clears stray processes. If the
   simulation has never run, do nothing.
4. Return an empty list.

**`…/simulationStatus`:** while the simulation has a `PENDING` request, it answers `START_REQUESTED` or
`STOP_REQUESTED` instead of the stored aggregate. Both values already exist in the v1 enum
(`SimulationStatusPersistentRecord`) and in pyvcell's generated `Status`, and neither is in pyvcell's
terminal set.

This matters. Simulations keep their key across saved versions, so when pyvcell saves an unchanged
simulation and starts it again, the stored status is the **previous** run's `COMPLETED`. pyvcell polls
immediately after the start (`vcml_remote.wait_for_simulation`). Without the pending state, it could take
the old `COMPLETED` as its own and return before sched has even accepted the request. A `REJECTED` request
is no longer pending, so the status falls back to the stored aggregate. That is the running run for
`simulation-running`, and the previous run's status for `cancelled`. `too-many-jobs` never gets that far:
it is answered at request time (step 3).

**Deleted:**

- vcell-rest's `Simulations/SimulationStateMachine.java` (623 lines) and `SimulationDispatcherEngine.java`
  (150);
- their wiring in `SimulationRestService`;
- vcell-rest's `SimulationDatabaseDirect`, if nothing else uses it.

The v1 DTO records (`StatusMessage`, `SimulationJobStatusRecord`, …) stay, because the v1 schema still names
them.

**What v1 callers see:**

- start returns before the jobs exist, and the jobs appear within about 5 s;
- stop returns before the solver is stopped. Unlike today, it now also kills the batch job, as RPC stop
  does;
- a second start while running is `409`, not `500`;
- **if sched is down, a v1 start waits in the table** and runs when sched returns. pyvcell sees
  `START_REQUESTED` until then. With no timeout set, that is an indefinite wait, which is what it does today
  for a job that never leaves `WAITING`.

This is the trade-off the design rejected on 2026-11-28, made acceptable by keeping it on dev.

**As built in 2c.** What #2302 did beyond the text above:

- *The simulation belongs to the BioModel version (status).* `…/simulationStatus` checks, as input validation,
  that the simulation is one of the given BioModel version's simulations. A mismatched pair is answered like an
  unknown simulation, `404`. The lead architect's decision, 2026-11-30.
- *"A start is pending" and the pending status read requests from every site.* Start step 2's pending check and
  the `START_REQUESTED`/`STOP_REQUESTED` status read the simulation's `PENDING` rows without a `serverID`
  filter, so a start pending on another site also answers `409 simulation-running`. Default taken by the
  author; _confirmed by the lead architect, 2026-12-05._
- *Stop answers `404` for a missing simulation*, as start does, rather than an empty list. Default taken by
  the author; _confirmed by the lead architect, 2026-12-05._
- *vcell-rest defaults `maxJobsPerScan=100`* (`vcell.server.maxJobsPerScan` in `application.properties`),
  which matches sched on every site. It is to move to vcell-fluxcd `shared.env`, so the two can't drift.
  Default taken by the author; _confirmed by the lead architect, 2026-12-05._

## 4. The writer side in step 2

To make the table testable without an endpoint, step 2 adds:

- `AdminDBTopLevel.insertSimRunRequest(...)` (reads `baseTaskID` in the same transaction);
- `getPendingSimRunRequests(serverID, limit)`;
- `completeSimRunRequest(id, state, runID, problem, detail)` (the conditional update);
- `getSimRunRequest(id)`;
- the `SimRunRequestDbDriver` methods behind them.

vcell-rest's v1 start and stop call the insert in 2c, and v2 calls the insert and the get in step 5. Sched
calls the other two.

## 5. Tests

**`SimRunRequestTable` and the driver, on PostgreSQL:**

- insert, then read pending rows by site and order;
- the conditional update changes one row once and zero rows the second time;
- `ON DELETE CASCADE` from `vc_simulation` and from `vc_userinfo`: deleting a simulation or a user that has
  requests succeeds and removes them (§3.5 rule 3).

The same tests run in the `Oracle_IT` group.

**`RunRequestProcessorTest`** (sched's test setup: `SimulationDispatcherTest`'s mocked HTC proxy and message
session, and the PostgreSQL database), one case each:

- a START creates `scanCount` task rows in one pass and ends `ACCEPTED` with the run id, and the same pass
  schedules the new jobs: dispatched when the scheduler finds them runnable, left `WAITING` when the user's
  quota or the slots are full (a test for each case);
- a START while a run is active ends `REJECTED simulation-running`, with no new rows;
- a START over the limit ends `REJECTED too-many-jobs` for a non-admin and `ACCEPTED` for an admin owner;
- a START for a deleted simulation leaves no request (cascade); for a simulation missing at processing
  time it ends `REJECTED not-found`;
- **a crash after the engine but before the update:** reprocessing ends `ACCEPTED` with the same run and
  creates no second run (§3.4);
- a STOP of the active latest run sends one `StopSimulation`, calls `killJobs("_<simKey>_")` once,
  writes `STOPPED`, and ends `ACCEPTED`;
- a STOP of the latest run after it ended sends no message and writes nothing, but still calls
  `killJobs` once (stray processes), as RPC stop does;
- a STOP of an older run while a newer run is active leaves the newer run untouched: no message, no
  kill, no write, `ACCEPTED`;
- after a request-started run, a worker event carrying an older run's task id (a stray Slurm process)
  changes nothing. This characterizes `isWorkerEventOkay`, which stays unchanged;
- a STOP recorded by an admin for another user's run stops it (§3.3);
- another site's request is left `PENDING`;
- a STOP of a latest run whose jobs are on another site ends `REJECTED wrong-site`, with no message and
  no kill; a START while another site's run is active ends `REJECTED simulation-running`;
- two `PENDING` STARTs for one simulation create one run, and both end `ACCEPTED` with it;
- cleanup deletes old `ACCEPTED` and `REJECTED` rows and never a `PENDING` one;
- one failing request does not stop the next one or the pass;
- with the table missing, the pass still dispatches and the error is logged once.

**v1 (2c), in vcell-rest against PostgreSQL with a sched dispatcher in the test:**

- start → `START_REQUESTED` until sched's pass, then the run's own status; a rerun of a `COMPLETED`
  simulation never shows the old `COMPLETED` in between;
- a second start while running → `409`;
- a start over the per-scan limit → `409 too-many-jobs`, and no request row;
- a stop while a start is pending → the start ends `REJECTED cancelled` and never runs; the status
  returns to the previous run's;
- a stop with no active run still leads to one site-filtered `killJobs` call;
- a start whose simulation is deleted between the lookup and the insert (the foreign-key race in §3.5)
  → `404`, not `500`;
- stop → `STOP_REQUESTED`, then `STOPPED`, with one `killJobs` call;
- `V1StopVersusSchedCacheTest` and `SimulationApiTest` adapted to the asynchronous start
  and stop (they poll for the outcome).

**Unchanged:** all existing `SimulationStateMachineTest` and `SimulationDispatcherTest` cases, unmodified.

**RPC stop after the refactor:** the existing stop test, plus one asserting the same calls in the same order
as before.

**Negative control:** each processor test fails with the processor call removed from the pass, and the §3.4
test fails without the `baseTaskID` check.

## 6. Questions

**Q1. An admin stop runs as the owner (§3.3).** **Decided 2026-11-30: yes.** Recommended default: **yes**. vcell-rest checks that the
caller is an admin, the request records the admin as requester, and sched passes the owner to
`onStopRequest`. The alternative is to give the state machine's stop an admin exception. I'd rather not
touch it, since admins today stop jobs through the broker CLI and not through the state machine.

**Q2. Processing on the dispatch thread, first in each pass, at most 50 requests per pass (§3.2).** **Decided 2026-11-30: yes.**
Recommended default: **yes**. The alternative, a separate thread, is a new concurrent user of the engine.

**Q3. (Answered 2026-11-30.)** There is no runtime switch. The table's Oracle DDL is a change to the shared
prod database: it runs with the lead architect's OK, before the image, because v1 now depends on the
processor (§3.5).

**Q5. The v1 status shows `START_REQUESTED` / `STOP_REQUESTED` while a request is pending (§3.8).** **Decided 2026-11-30: yes.**
Recommended default: **yes**. Without it, pyvcell can mistake the previous run's `COMPLETED` for the new
run's.

**Q4. Anything sched does that this would get wrong?**

- *Can only the latest run have live processes?* **Answered 2026-11-30: no.** Only the latest run should be
  active, but miscommunication can leave stray Slurm processes from earlier runs, and the state machine
  must be robust to their messages. It already is (`isWorkerEventOkay`). The STOP rule (§3.2) now stops
  by run and always calls `killJobs` for the latest run, as RPC does.
- *Should a start be dispatched in the same pass that accepted it?* **Answered 2026-11-30: only if it is runnable**,
  by the same rules as any other waiting job: job slots, per-user quotas, priorities and the other waiting
  jobs. The processor runs before the pass reads the active jobs, so an accepted start's `WAITING` rows go
  through `BatchScheduler.schedule` with everything else. They are dispatched in that pass only if the scheduler
  picks them. No path skips the scheduler.

## 7. Size and order

| PR | Contents | Size |
|---|---|---|
| 2a | `SimRunRequestTable`, driver, `AdminDBTopLevel` methods, `init.sql`, Oracle DDL, `database-design-patterns.md` entry, store tests | ~350 lines plus ~200 test |
| 2b | `RunRequestProcessor`, the one-line call in the pass, `SimulationDatabase.getSimulationRep`, the stop refactor, processor tests | ~250 lines plus ~400 test |
| 2c | v1 start/stop record requests, v1 status shows pending requests, vcell-rest's state-machine copy deleted, v1 tests adapted (§3.8) | ~150 added, ~800 deleted, ~200 test |

The PRs are stacked in this order. All three reach dev together, after the table's DDL has been applied
to the shared database with the lead architect's OK (§3.5 rule 4), and before any v2 endpoint exists.
