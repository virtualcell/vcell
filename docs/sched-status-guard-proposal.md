# Proposal: a finished job stays finished (sched job-status cache fix)

**Status: decided 2026-11-29 — Jim approved A, B1 and C as written.** Each lands as its own PR (§4).

**As built (recorded 2026-11-30, review round 2).** A, B1 and C merged as #2283, #2285 and #2287. B1 differs
from the text below in one way, and is safer for it. It kills **only the batch job of the task that
reported**: same site, simulation key, job index and task id (`stopSolverOfJobStoppedElsewhere`, about 50
lines). It doesn't kill every job whose name contains the simulation key. The round-2 review found a
regression in A and limits of B1, and both are taken up in
[`sched-stop-robustness-proposal.md`](sched-stop-robustness-proposal.md) (#2290). The "v1 unchanged" reasoning
below was superseded on 2026-11-30: v1 may change during the transition, and v1 stop moves onto the request
table ([`sched-run-request-proposal.md`](sched-run-request-proposal.md)).

## 1. The problem, reproduced

`V1StopVersusSchedCacheCharacterizationTest` (vcell-rest, PR #2281) runs the real v1 start and stop and the
real sched state machine against one PostgreSQL database:

| Step | Who | Database |
|---|---|---|
| v1 start | vcell-rest | `WAITING` |
| solver reports progress | sched | `RUNNING` (sched also caches `RUNNING`) |
| v1 stop | vcell-rest | `STOPPED` |
| solver reports progress again | sched | **`RUNNING`** |

With sched's cache off (the control case), the last step leaves `STOPPED`. Three things combine to cause it:

1. **Sched reads its cache first.** `SimulationDatabaseDirect.getLatestSimulationJobStatus` (`:153`) reads the
   job's rows from the database to find the latest task, then takes that task's status from the cache
   (`getSimulationJobStatus`, `:167`). So the fresh status it has just read is thrown away.
2. **Sched assumes it is the only writer** (`:366`, "assume cache is more recent"). Every other process that
   uses `SimulationDatabaseDirect` passes `bCache=false`. The exception is vcell-rest
   (`SimulationRestService.java:38`), which also writes job rows for v1 start and stop.
3. **The update has no condition on the current state.** `SimulationJobDbDriver.updateSimulationJobStatus`
   (`:973-990`) updates by `(simRef, jobIndex, taskID)` only, so a stale writer always wins.

The state machine's own rule is already right: `isWorkerEventOkay` refuses an event for a job whose status is
done. It just checks that rule against a stale copy.

The same race exists without the cache, in a narrower window. Sched's dispatch pass reads a `WAITING` job,
v1 stops it, and sched then writes `DISPATCHED` over the `STOPPED`.

**A second, separate gap.** A v1 stop never tells the solver to stop. RPC stop sends `StopSimulation` on the
service-control topic and calls `htcProxy.killJobs("_<simKey>_")` (`SimulationDispatcher.java:112-136`); v1
does neither. The ZombieKiller (`:512`) does not cover it either: it kills a batch job whose status is done
only after 10 minutes without worker events, and every worker event resets that clock, including the ones
sched ignores (`SimulationStateMachine.java:341`). So even with the status fixed, a v1-stopped job keeps
running on the cluster until it finishes.

## 2. Proposed change

### A. Enforce "done is final" in the database, and refresh the cache on conflict (recommended)

1. `SimulationJobDbDriver.updateSimulationJobStatus` adds
   `AND schedulerStatus NOT IN (4, 5, 6)` (COMPLETED, STOPPED, FAILED) and returns the row count.
   `AdminDBTopLevel.updateSimulationJobStatus` throws `UpdateSynchronizationException` when the count is 0.
   That exception already exists and is already declared on `SimulationDatabase.updateSimulationJobStatus`.
2. `SimulationDatabaseDirect.updateSimulationJobStatus` catches it, drops that job's cache entry, and rethrows.
   The next read goes to the database and sees the real status.
3. Nothing else changes. The engine already catches and logs exceptions from worker events and system aborts
   (`SimulationDispatcherEngine.java:147-167`). The event that hit the conflict is dropped. The next one finds
   `STOPPED`, and `isWorkerEventOkay` discards it as it does today. I'd log the conflict once at `WARN`
   rather than as a stack trace at `ERROR`.

**Why this shape.** It keeps the state machine, the cache and the dispatch pass as they are. It only turns
the state machine's existing invariant (a done job takes no further transitions) into a database condition,
so a stale writer can no longer break it. It covers every writer at once: sched's worker events, dispatch and
system aborts, and vcell-rest's v1 copy, because both use the same driver. The SQL is a plain `NOT IN` on an
integer column, the same on Oracle and PostgreSQL, and needs no schema change.

**What I checked to claim nothing legitimate is blocked.** No caller writes a job that is already done:

- worker events only after `isWorkerEventOkay` (not done);
- dispatch only from `WAITING`;
- stop only for active jobs (`getActiveJobs`);
- system aborts only for jobs from `getActiveJobs`, which reads the active list from the database;
- a restart inserts a new `taskID` row and never reopens an old one;
- the admin tools (`JobAdmin`, `SimDataVerifier`) and `LocalAdminDbServer` don't write done rows.

**Please confirm this from your side.** Is there any flow, a manual admin repair for example, that
legitimately rewrites a done row?

**What changes in behaviour.**

- The bug in §1: a v1 stop holds.
- vcell-rest: if sched completes a job just as v1 stops it, v1 today overwrites `COMPLETED` with `STOPPED`.
  With A, that stop fails and the job stays `COMPLETED`. This is a race of milliseconds, and it changes v1
  only in that race.

### B. Kill the batch job when sched finds an external stop (recommended, separate PR)

Otherwise a v1-stopped job keeps using the cluster until it finishes.

- **B1 (recommended):** when sched's worker-event handler gets the conflict from A and the database now shows
  `STOPPED`, it does what its own RPC stop does: sends `StopSimulation` and calls `htcProxy.killJobs` for
  that simulation key. The handler is the dispatcher's worker-event listener (`SimulationDispatcher.java:799`),
  which already holds `htcProxy`. That is about 15 lines. A `FAILED` or `COMPLETED` found this way is left
  alone.
- **B2 (not recommended):** reset the ZombieKiller clock only for accepted events, by moving
  `updateSolverProcessTimestamp()` below the `isWorkerEventOkay` check. That is smaller, but it would also
  kill a completed job whose solver is still sending events after `JOB_COMPLETED`. Resetting the clock on
  ignored events may be a deliberate 10-minute grace period, and I can't tell from the code, so I wouldn't
  change it without knowing why it is there.

### C. Turn off vcell-rest's cache (small, separate, optional)

vcell-rest is the only non-sched process with `bCache=true`. Its own cache has the mirror-image staleness: it
caches `WAITING` at a v1 start, and a restart of the same simulation on that pod within 30 minutes can be
refused with "running already". Setting the flag to `false` makes it read the database like vcell-api and
vcell-admin do.

This is a one-line change in vcell-rest, not in sched. It changes v1, so it is listed separately from your
"v1 unchanged" decision.

### Not proposed

- **Sending v1 stop through sched**, via the request table or RPC. This would remove the second writer. But
  it changes v1's synchronous response, and you decided v1 stays unchanged. v2 stops already go through sched
  (run-control design option A), so v2 doesn't need A for correctness. A is for v1 and for the dispatch race.
- **Removing sched's cache.** It also carries progress and state info that the database doesn't store
  (`SimStatusCacheEntry.stateInfo`), and it saves the second status query on every worker event. A leaves it in place.

## 3. Tests

- `V1StopVersusSchedCacheCharacterizationTest`: the cache-on case flips from `RUNNING` to `STOPPED`, so both
  cases end `STOPPED`, and the test is renamed from a characterization to a regression test.
- New, in the same class: a sched dispatch that loses the race to a v1 stop leaves `STOPPED`.
- New `SimulationJobDbDriver` test on PostgreSQL: the update changes 0 rows for each done status and 1 row
  for each active one. The same test goes into the `Oracle_IT` group.
- B1: in `SimulationDispatcherTest` (mock HTC proxy), a worker event after an external stop leads to one
  `killJobs("_<simKey>_")` call and a service-control message. A worker event after `COMPLETED` leads to
  neither.
- All existing `SimulationStateMachineTest` and `SimulationDispatcherTest` cases unchanged and passing.
- Negative control: every new test fails with A or B1 reverted.

## 4. Size and order

| PR | Contents | Size |
|---|---|---|
| A | driver condition, exception, cache drop, log level, tests | ~60 lines plus ~150 test |
| B1 | kill on external stop, test | ~15 lines plus ~80 test |
| C | vcell-rest flag, test of the restart case | 1 line plus ~50 test |

No DDL is needed, so `docs/database-design-patterns.md` gains only a note on the conditional update.

## 5. Decisions (2026-11-29)

1. A: yes.
2. B1 (not B2).
3. C: yes, now.
