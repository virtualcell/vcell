# Proposal: stops that hold, solvers that stop, kills that stay on their site (sched)

**Status: built and merged 2026-11-30: D+G #2294, F #2295, E #2296; on dev from 8.3.6.01.** Decided
2026-11-30: the lead architect answered Q1 yes, Q2 yes, Q3 no, Q4 yes (deliberate), and D, E, F and G were
approved as written (§7). Each landed as its own PR (§5) after a correctness review (plan §5.2). These are findings of the round-2
independent review (plan §5.2), each confirmed against the code at `4682c6f1b2`. Per the sched review gate
(run-control design §4.3), this proposal states which code changes, which behaviour changes, and which
stays. §6 lists the questions.

**`SimulationStateMachine` does not change in the recommended options (D, E, F, G).** Option E2, an
alternative to E, would change it, and is shown only for comparison. E was reworked on 2026-11-30 after the
lead architect pointed out that the ZombieKiller already kills rogue jobs.

## 1. The findings, confirmed

### 1.1 A stop fails when one of its jobs finishes during the stop (regression from A, #2283)

`SimulationDispatcherEngine.onStopRequest` (`:124-143`) does three things:

1. reads the simulation's active jobs once;
2. calls `SimulationStateMachine.onStopRequest(user, simJobStatus, …)` for each job;
3. on `UpdateSynchronizationException`, retries that call **with the same `simJobStatus`**.

Before A, a status update never threw that exception, so the retry never ran. Now, suppose a job reaches
`COMPLETED` or `FAILED` between the read and its `STOPPED` write:

- the guarded update changes 0 rows and throws;
- the retry tests the same stale, still-active status, sends a **second** `StopSimulation`, and is refused
  again;
- the exception escapes the loop, so **the remaining jobs are not stopped**.

`UpdateSynchronizationException` is a `DataAccessException`. `SimulationServiceImpl.stopSimulation` catches
only `VCMessagingException | SQLException` (`SimulationDispatcher.java:119-123`), so it also skips
`htcProxy.killJobs` (`:132`), and the desktop shows an error. vcell-rest's copy of the engine
(`restq/Simulations/SimulationDispatcherEngine.java:116-122`) has the same retry, so a v1 stop returns a 500
after a partial stop.

This is most likely with a parameter scan that is stopped while some of its jobs are finishing.

### 1.2 A stop that lands during dispatch leaves a solver running that nothing stops

`SimulationStateMachine.onDispatch` sends the `SimulationTaskMessage` **before** it writes `DISPATCHED`
(`:531-534`). Now suppose a stop writes `STOPPED` after the dispatch pass has read the job as `WAITING`.
The window includes loading the simulation's XML. Either an RPC stop on sched's own RPC thread or a v1 stop
can do this.

1. The `DISPATCHED` write is refused, and the dispatch pass logs it and moves on (`SimulationDispatcher.java:371-373`).
2. The task is already on the queue. The submit service runs `sbatch` and sends worker events.
3. Those events read `STOPPED` and are dropped by `isWorkerEventOkay` (`SimulationStateMachine.java:137`).
   No update is attempted, so B1 (#2285), which acts only on a refused update, never fires.
4. The ZombieKiller would kill a job that is done in the database after 10 minutes without worker events.
   But `onWorkerEvent` resets that clock **before** the `isWorkerEventOkay` check (`:339`), so a solver
   that keeps reporting is never killed.

So the solver runs to completion and writes results for a job the user stopped.

### 1.3 B1 makes one attempt, on the worker-event thread

B1 (`stopSolverOfJobStoppedElsewhere`, `SimulationDispatcher.java:786-820`) runs on the first refused
event. After that, sched's cache holds `STOPPED`, and later events are dropped by `isWorkerEventOkay`
without reaching it. If its one attempt fails, nothing retries. It can fail because the `squeue` over ssh
timed out (slurmctld has slow bursts; the ssh timeout is 120 s), or because the job is not in `squeue` yet.

It also runs `htcProxy.getRunningJobs()` **on the worker-event consumer thread**, which stalls every other
worker event while it waits.

### 1.4 A stop on one site can kill the other site's solver

`SlurmProxy.killJobs(substring)` (`:161-182`) kills every running job whose name **contains**
`_<simKey>_`, from `squeue` for the HTC user and partition. Job names are
`V_<SITE>_<simKey>_<job>_<task>` (`HtcProxy.createHtcSimJobName`). Dev and prod use the same HTC user and
partition (`VCELL_HTC_USER=vcell`, `VCELL_SLURM_PARTITION=vcell` in both sites' config).

So an RPC stop of simulation S on dev kills prod's Slurm job for S, if prod is also running S. The
simulation table is shared, so the same simulation can run on both sites. Prod's row stays `RUNNING`
until prod's TerminalStateReporter sees the job cancelled in `sacct` and records it as `STOPPED`, "cancelled
on the cluster". Prod's user didn't stop it.

`killJobs` has one caller, RPC stop. `isMySimulationJob` (`HtcProxy.java:141`), which checks the site
prefix, already exists and is used by B1 and the ZombieKiller, but not here.

This predates the API work.

### 1.5 Every refusal is logged as an error with a stack trace

`SimulationJobDbDriver.executeUpdate` (`:84-90`) logs at `ERROR`, with a generated stack trace, whenever an
update changes anything other than one row. Since A, 0 rows is an expected outcome of the guarded
job-status update, so every refusal logs an `ERROR` with a stack trace before the intended `WARN`.

## 2. Proposed changes

### D. A stop skips a job that is already done (engine; recommended)

In `SimulationDispatcherEngine.onStopRequest`, sched's and vcell-rest's copies alike: on
`UpdateSynchronizationException`, **re-read the job's latest status** and act on it.

- If it is done, skip the job: it finished, so there is nothing to stop.
- If it is still active (a stale cache), retry once with the fresh status.
- The loop always continues to the next job.

In `SimulationServiceImpl.stopSimulation`, call `killJobs` in a `finally` block, so the batch jobs are
killed even if the status part fails.

*What changes:* a stop that races a finishing job stops every other job, and the call succeeds. *What
stays:* the state machine's `onStopRequest`, the messages, and the order of work.

### E. The ZombieKiller kills a STOPPED job's solver at its next pass (recommended)

The ZombieKiller (`SimulationDispatcher.java:515-560`) already does the right thing for a stopped job's
solver, except for one condition. It runs every minute, on its own scheduled thread, and only kills this
site's jobs (`isMySimulationJob`). For a running Slurm job whose latest database row is done, it kills when:

- the row has no execution status, or
- the job's state machine hasn't seen activity for 10 minutes (`INTERVAL_HTCJOBKILL_DONE_TIMEOUT_MS`).

A new `WAITING` row always has an execution status (`saveSimulationStartRequest`, `:448-456`), so a
stopped job always takes the second branch. `onWorkerEvent` updates that activity time before it decides to
ignore an event (`:341`), and solvers report every 5 s, so the second branch never fires while the solver
runs.

**Change:** in the "done" branch, a **`STOPPED`** row kills at once, without the 10-minute grace. `COMPLETED`
and `FAILED` rows keep the grace, exactly as now. About three lines; the ZombieKiller's other rules don't
change.

**B1 hands its kill to the ZombieKiller.** `stopSolverOfJobStoppedElsewhere` keeps sending `StopSimulation`
at once, which needs no Slurm call. It drops its own `getRunningJobs()` and kill loop, because the
ZombieKiller now kills that job within a minute. That removes the ssh call from the worker-event thread.

What this covers:
- **1.2, the dispatch race:** the job is `STOPPED` and its solver runs, so it is killed at the next pass,
  at most about a minute after it appears in `squeue`.
- **1.3:** the ZombieKiller retries every minute for as long as the job runs, and no Slurm call runs on the
  event thread.
- **Any stop whose own kill failed** (D's `finally` makes that rarer).
- **Stray processes from older runs:** already killed by the "newer task found" rule, unchanged.

*What changes:* a solver of a `STOPPED` job is killed at the next ZombieKiller pass instead of never, or
only after it falls silent. *What stays:* the state machine, `isWorkerEventOkay`, the grace for `COMPLETED`
and `FAILED`, and the ZombieKiller's schedule and other rules.

Of the alternatives below, E-event acts sooner (seconds, not up to a minute) but adds a per-event check, a
rate limit and an executor. E2 closes the race at its source but changes the state machine. Neither is
needed if E holds.

#### E-event (not recommended now): stop a reporting solver of a STOPPED task from the event path

After every worker event, check the database's latest status. When it is `STOPPED` with the event's task id,
send `StopSimulation` and kill that exact batch job, rate-limited to once per task per 60 s, on a
single-thread executor. This is my first version of E, before the lead architect pointed at the ZombieKiller.

#### E2 (not recommended now): write DISPATCHED before sending the task

E2 swaps the two lines in `SimulationStateMachine.onDispatch`, so a refused write means no task is sent.
That closes 1.2 at its source. But it changes the state machine, and it adds a new failure: the write
succeeds and the send fails, leaving a job `DISPATCHED` with no task. Today the opposite failure is
handled.

### F. `killJobs` kills only this site's jobs (recommended)

In `SlurmProxy.killJobs`, add `HtcProxy.isMySimulationJob(jobInfo) &&` to the name test.

*What changes:* a stop on one site no longer kills the other site's Slurm job for the same simulation.
That kill was never consistent anyway: it doesn't change the other site's database row, because sched's
stop only touches this site's active jobs. *What stays:* everything else about the kill. RPC stop is the
only caller.

### G. The guarded update doesn't log a refusal as an error (driver; recommended)

`SimulationJobDbDriver.updateSimulationJobStatus` calls the update with a flag that makes 0 rows a
`DEBUG` line instead of an `ERROR` plus stack trace. Every other caller of `executeUpdate` is unchanged.
The engine's `WARN` stays the one line per refusal.

## 3. What does not change

- `SimulationStateMachine`: no line changes (unless E2 is chosen).
- `isWorkerEventOkay`, and its handling of older tasks' events.
- The dispatch pass, the TerminalStateReporter and the queue flusher.
- The ZombieKiller, apart from E's one condition: its schedule, its other rules, its site filter, and the
  grace for `COMPLETED` and `FAILED`.
- RPC start, and v1 start.

## 4. Tests

Each test is written first, against `master`, and fails there. Each change makes its test pass, and
reverting the change makes it fail again (negative control).

| Change | Test | Where |
|---|---|---|
| D | a 3-job scan, with job 1 set to `COMPLETED` after the stop reads the active jobs: jobs 0 and 2 end `STOPPED`, job 1 stays `COMPLETED`, exactly one `StopSimulation` per stopped job, `killJobs` called once, no exception | `SimulationDispatcherTest` (sched); `V1StopVersusSchedCacheTest` (v1, real database) |
| E | the dispatch race: the pass reads `WAITING`, a stop writes `STOPPED`, then `onDispatch`. With that task's job in the mocked `squeue` and worker events still arriving every few seconds, the next ZombieKiller pass kills it | `V1StopVersusSchedCacheTest`, with the real `SimulationDatabaseDirect` and its cache, not a mock. This also answers the round-2 finding that the B1 test uses a mock |
| E | a `COMPLETED` job whose solver keeps reporting is **not** killed before the 10-minute grace (unchanged); a `STOPPED` one is killed at the next pass | `SimulationDispatcherTest` (ZombieKiller run directly; `INITIAL_ZOMBIE_DELAY` set) |
| E | B1 on a refused event sends `StopSimulation` and makes no `getRunningJobs` call | `SimulationDispatcherExternalStopTest` |
| F | `killJobs("_123_")` with running jobs `V_REL_123_0_0` and `V_ALPHA_123_0_0`, run as site `ALPHA`: only the `ALPHA` job is killed | a `SlurmProxy` unit test with a mocked command service |
| G | a refused guarded update logs no `ERROR` | `SimulationJobDoneIsFinalSqlTest` (log capture) |

All existing `SimulationStateMachineTest`, `SimulationDispatcherTest` and `SimulationDispatcherExternalStopTest`
cases stay unchanged and must pass.

## 5. Size and order

| PR | Contents | Size |
|---|---|---|
| D + G (#2294) | engine skip-and-continue (both copies), `killJobs` in `finally`, driver log flag, tests | ~40 lines plus ~200 test |
| E (#2296) | ZombieKiller kills a `STOPPED` job's solver at its next pass; B1 leaves the kill to it; grace comment, tests | +198 −18 lines including tests |
| F (#2295) | site filter in `killJobs`, test | ~3 lines plus ~60 test |

The three PRs were independent. Each is a risky-area PR, so each got a correctness review before it
merged (plan §5.2).

**#2288 interaction:** #2288's STOP path calls `killJobs`, so it gets F for free. Its §3.2 relies on D
and E instead of repeating them.

## 6. Questions

**Q1. E as the ZombieKiller change (a `STOPPED` job's solver is killed at the next pass, without the
10-minute grace), rather than E-event or E2?** Recommended: **yes**. It is the smallest change: about three
lines in a task that already runs every minute, on its own thread, for this site only. The cost is that a
solver of a stopped job runs up to about a minute longer than with E-event.

**Q2. B1 keeps its immediate `StopSimulation` but leaves the kill to the ZombieKiller?** Recommended:
**yes**. That removes the ssh call from the worker-event thread.

**Q3. F: is there any reason a stop should kill another site's jobs?** Recommended: **no**, filter by
site.

**Q4. The 10-minute grace for `COMPLETED` and `FAILED`.** E keeps it. Is it deliberate, for example to let
a solver finish writing its results after it reports completion? If so, I'll add a comment in the code
saying why it is there.

## 7. Decisions (2026-11-30)

1. Q1: **E as the ZombieKiller change.** Not E-event, not E2.
2. Q2: **yes.** B1 keeps its immediate `StopSimulation` and leaves the kill to the ZombieKiller.
3. Q3: **no** reason to kill another site's jobs. F filters `killJobs` by site.
4. Q4: **the 10-minute grace for `COMPLETED` and `FAILED` is deliberate.** E keeps it, and its PR adds a
   comment in the ZombieKiller saying so. A solver may still be finishing its work after it reports a
   terminal state.
