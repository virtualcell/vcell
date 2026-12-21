# Desktop soak

A scripted soak of the VCell desktop against a VCell site. Each scenario drives a real desktop through the
[debug bridge](../debug-bridge/README.md) and checks its outcome with **queries**, never screenshots: the UI read as
JSON from the bridge, the server's state read from its REST API, timings read from the client's own log. It needs
no AI to run. When a step fails, times out or meets a dialog nobody expected, the scenario stops and leaves a
**handoff**: the step, the UI as the bridge sees it, and the client log since that step, so an AI or a person can
pick up from there in the same desktop.

The aim is to run it on every dev release, cheaply and the same way each time, and to compare releases'
timings, keeping AI for the failures.

## Running it

```bash
# 1. Build this checkout (docs/BUILDING.md), or a release's tag to soak that release.
mvn compile -pl vcell-client -am -DskipTests

# 2. Start a desktop for the soak (dev by default; --host=HOST[:PORT] for another site).
tools/desktop-soak/launch.sh --port=9178

# 3a. Signed out: the scenarios that read public models run unattended.
tools/desktop-soak/soak.sh --port 9178

# 3b. Signed in: the soak waits for a person to sign in, then runs every scenario.
tools/desktop-soak/soak.sh --port 9178 --sign-in

# One or more scenarios by name; --list shows them all.
tools/desktop-soak/soak.sh --port 9178 spatial-viewer time-series
tools/desktop-soak/soak.sh --list
```

`launch.sh` is `tools/debug-bridge/launch-client.sh` with the soak's settings: its own client home (so it starts
signed out and never touches your saved sign-in), the per-read timing lines on
(`-Dvcell.desktop.dataV2.timing=true`), the client name `vcell-desktop-soak` in the server's request log, and, on
macOS, background mode, so the client does not pull you to its Space. It refuses production unless
`SOAK_ALLOW_PROD=1`, which needs the lead architect's OK.

A run writes `tools/desktop-soak/runs/<run id>/` (ignored by git):

| File | What |
|---|---|
| `results.jsonl` | one JSON object per line: the `run`, each scenario's `step`s, `check`s, `timing`s (wall), `client-timing`s (the client's own per-read times), `status` (a run's states), `exception`s an action caused, and its `scenario` result (`pass`, `fail`, `skip`) |
| `<scenario>.out` | the scenario's own output |
| `handoff/<scenario>/` | for a failed scenario: what the next person or AI needs (below) |
| `exports/` | the files the exports scenario saved |

`soak.sh` exits 1 when a scenario failed or a timing broke its budget, so it can gate a release script.

## Sign-in

Scenarios that need an account (`needs: signed-in`) run only after a **person** signs in, in the desktop that
`launch.sh` opened: `soak.sh --sign-in` prints a prompt and waits up to 10 minutes for the client's session to
say signed in. The person uses the welcome window's **Sign in** (or Account > Sign in...), and finishes in the
browser as usual.

The soak never handles credentials: it never types, stores, reads or replays a password or a token. It only reads
whether the client is signed in, and who as (`bridge.sh session`). Its REST checks are anonymous reads of public
data; what is private is checked through the desktop's UI instead.

| Scenario | Needs | What it checks |
|---|---|---|
| `open-model` | any | the welcome window's search finds a public BioModel and opens it; the window shows the owner and applications the server's summary gives |
| `spatial-viewer` | any | a public spatial result opens: mesh and field read over `/api/v2`, then another variable and the last time |
| `non-spatial-plot` | any | a public ODE result opens; its table holds every time the server lists |
| `non-spatial-results` | any | the other non-spatial shapes, from the public Actin-SpringSaLaD-with-batch: a SpringSaLaD batch (all 7 batch tables, the Langevin Clusters tab against the server's table, the trajectory), a single run (no batch tables) and an NFSim run (its output species) |
| `time-series` | any | a time plot at a point (one variable, then two), one value per time |
| `post-processing` | any | the "Post Processing Stats Data" tab lists the server's statistics, one value per post-processing time |
| `refused-export` | signed out | an export started signed out shows a dialog within 20 s, not silence |
| `refused-dictionary` | signed out | a reaction search started signed out shows a dialog within 20 s |
| `identity` | signed in | the welcome greeting and the status bar name the user from `users/me`; Account > View Simulation Jobs opens |
| `dictionary` | signed in | the reaction search finds reactions for "ATP" and shows one's details |
| `exports` | signed in | CSV and animated GIF exports of a public result, through to the downloaded file, which is checked |
| `run-control` | signed in | a small simulation runs on the site, completes, and its results open |
| `events` | signed in | after Run, the status changes arrive by themselves (the event feed), each one timed |
| `error-report` | any, **opt-in** | the error dialog's Yes sends a report; see below |

`run-control` and `events` run the "Compartmental" simulation (a 30 s ODE, seconds of compute) of the soak's own
model in the signed-in account: `desktop_soak_run_control`, a copy of the public Tutorial_FRAPbinding that the first
run saves (`SOAK_RUN_MODEL` names another).

**The error report is opt-in and off by default.** It sends a real report, which the site mails to VCell support.
It runs only with `soak.sh --error-report` **and** `SOAK_ERROR_REPORT_HOST` naming the site the desktop points at,
and it refuses every real VCell site (`*.uchc.edu`, `vcell.org`) whatever is set: use it against a local or test
site. Its dialog is opened through the bridge's `errorReportDialog` endpoint, with a test exception.

## The fixtures

Public models on the shared database, so a signed-out soak needs no setup: Ca_Release_Fink_etal_1999&2000
(148580126:0, the 8.3.16 soak's spatial and time-series run), Tutorial_FRAPbinding (233649114:0, ODE),
Tutorial_FRAP (233648463:0, post-processing), FRAP2 (84241070:0, the 8.3.16 soak's export run). Each scenario
names its own in its header, and checks the server still has it before it starts.

## Budgets and comparing releases

A timing's budget is in the scenario (`timer_stop <name> <budget ms>`), taken from the 8.3.16 dev measurements
where there is one (docs/api-v2-exports-postprocessing-design.md §7.4, the time-series design §7.3). Missing a
budget is recorded, not a failure of the scenario: `compare.py` flags it.

```bash
tools/desktop-soak/compare.py runs/<new>/results.jsonl --baseline runs/<old>/results.jsonl
tools/desktop-soak/soak.sh --port 9178 --baseline tools/desktop-soak/baselines/<file>.jsonl
```

`compare.py` takes each timing's median per (scenario, timing, source, signed in or not) and flags `BUDGET` (over
its budget), `REGRESSION` (over the baseline's median × 1.5 + 250 ms; `--ratio`, `--slack-ms`), `NEW` and `GONE`.
It exits 1 on a failed scenario, a `BUDGET` or a `REGRESSION`. It also lists the run's **notes**: findings a
scenario records without failing (`note`), such as the sequence of states a run went through. `baselines/` keeps runs worth comparing
against, named by release, site and sign-in.

Two kinds of timing:

- **wall**: measured by the scenario around one user action, from the click to the outcome it checks (a window
  shown and its data read, a file on disk).
- **log**: the client's own `data v2 <call> ...: N request(s), B bytes, M ms` lines, one per server read, logged by
  the desktop at WARN with `-Dvcell.desktop.dataV2.timing=true`. Each step marks the client log (it sets the
  harmless property `vcell.desktop.soak.mark`, which the bridge logs), so a step's reads are the lines after its
  mark. Cached reads are logged too (`304, cached field`), so a log median mixes cold and warm reads: compare
  like with like (the same scenario order).

## When a scenario fails: the handoff

The scenario stops at the failing step; the desktop is left as it was, and `runs/<run>/handoff/<scenario>/` holds:

| File | What |
|---|---|
| `HANDOFF.md` | the step it stopped at, why, the last bridge action, the client and site, and how to pick up |
| `ui-dialogs.json` | every open dialog: title, message, buttons (read this first: an unexpected dialog is the usual stop) |
| `ui-tree.txt` | every showing window's controls, one per line (`bridge.sh tree --window <id> --compact`) |
| `ui-windows.txt`, `session.json` | the windows; the connection, user, version and switches |
| `client-log-this-step.txt`, `client-log.txt` | the client log since the step began; its last 400 lines |
| `results-so-far.jsonl` | the scenario's steps, checks and timings before it stopped |
| `front-window.png` | the front window, for a person (an occlusion-free render) |

A scenario that hangs is stopped after `--timeout` seconds (900 by default) and gets the same handoff, written by
`soak.sh` from the last step the scenario recorded.

To pick up, an AI (or a person) reads `HANDOFF.md`, drives the same desktop with `tools/debug-bridge/bridge.sh`
(the `swing-debug` skill) from that step, or fixes the cause and re-runs the one scenario.

## Adding a scenario

A scenario is a bash script in `scenarios/`. Copy a small one (`open-model.sh`, `post-processing.sh`):

```bash
#!/usr/bin/env bash
# needs: any                 # any | signed-in | signed-out
# what: one line on what the user does and what must hold
# fixture: the public model, application and simulation (with its id)
. "$(dirname "$0")/../lib/soak-lib.sh"

step "server: the fixture exists"                      # each user-visible action is a step
info=$(api_get "/api/v2/data/simulations/$SIM_ID/jobs/0/info")

step "open the results"
close_documents                                         # start from the welcome window
open_db_model "$MODEL" TUTORIAL                         # -> DOC_WIN
open_simulations "$DOC_WIN" "$APP"                      # -> SIM_TABLE
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SIM"
open_results "$DOC_WIN" "$SIM" 8000                     # -> RESULTS_WIN, and a wall timing with its budget
client_timings                                          # the step's "data v2" reads
check_eq ui.rows "$($Q table "$RESULTS_WIN" PlotDataTable | $Q get rowCount)" 255

step "close"
close_documents
scenario_done
```

The rules (`lib/soak-lib.sh` has the helpers):

- **Act through `act`** (`act click <sel>`, `act tab ...`, any `bridge.sh` verb). It fails the scenario when the
  bridge refuses, when the verb says it did nothing, or when a modal dialog nobody expected is open afterwards. A
  step that expects a dialog sets `SOAK_EXPECT_DIALOG` (a regex on its title) and answers it with `expect_dialog`
  and `act answer`.
- **Check with queries**: `check_eq`, `check_match`, `check_ge`, `check <name> true|false <detail>`; `note` for a
  finding that should not stop the run. `$Q` (`lib/q.py`) reads windows, components, tables, tree rows, dialogs
  and the log as JSON; `api_get` reads the site's REST API anonymously.
- **Never sleep for an outcome; wait for it**, with a timeout: `wait_window`, `wait_gone`, `wait_enabled`,
  `wait_until <ms> <what> <command>`, `client_log_has <regex>`.
- **Time what a user waits for**: `timer_start <name>` before the action, `timer_stop <name> <budget ms>` once the
  outcome is checked, then `client_timings` for the reads behind it.
- **Helpers that find a window set a variable** (`DOC_WIN`, `RESULTS_WIN`, `WIN`, `DIALOG_ID`) instead of printing
  it: a failure inside `$(...)` would only end the subshell.
- Address controls by `name=` or by the `c<id>` a query returned, scoped to their window; VCell reuses names
  across windows. A pixel is a last resort, and then the scenario checks what the click hit (`time-series.sh`).
- Leave the desktop as you found it (`close_documents`), and never save into an account except the soak's own
  model.

For a long UI path, the [recorder](../debug-bridge/README.md#recording-and-replaying) can capture the navigation,
but its known gaps apply: actions done through `doClick()` are not recorded, and a modal dialog records nothing, so
the steps around dialogs are written by hand. The [tutorial scripts](../debug-bridge/scenarios/tutorials/) are the
larger examples of driving VCell this way.

## What it does not cover

- **A merged dataset, or an export of data that is not a simulation's results.** The facades refuse both, but no
  desktop action reaches either (`SimulationDataV2Facade`'s class comment lists why); their unit tests cover them.
- **Anything judged by eye**: whether a plot, an image or a 3D view looks right, layout, or wording beyond the
  checks above. A screenshot is kept in each handoff for a person.
- **The 3D viewer** (`View in 3D`, FEniCSx): it opens in a browser, outside the desktop the bridge reads.
