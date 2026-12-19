---
name: swing-debug
description: Drive and inspect the running VCell desktop client (Swing) through the debug bridge — launch it from a source build, read the live UI as JSON, click/type/select, and verify a fix against the real app. Use when investigating or fixing a vcell-client UI bug, reproducing a user-reported desktop problem, or when a change needs checking in the running client rather than only in tests.
---

# Debugging the VCell desktop client

The client ships a dev-only HTTP control surface — the Swing analogue of a DOM
inspector plus Playwright. It is **off unless `-Dvcell.debugBridge=true`** and
binds to loopback only.

Reference, kept next to the code (do not duplicate it here):

- `tools/debug-bridge/README.md` — the launcher, the `bridge.sh` CLI, scenarios.
- `vcell-client/src/main/java/org/vcell/client/debug/README.md` — every endpoint,
  the selector forms, node fields.

This skill is the **workflow and the judgment calls** — the things that are not
obvious from the endpoint list and that have burned real time.

## The loop

```bash
mvn compile -pl vcell-client -am -DskipTests     # after any code change
tools/debug-bridge/launch-client.sh --port=9131 --home=temp --client-name=vcell-desktop-<task> --switches=dev
export BRIDGE_PORT=9131                          # bridge.sh and the tutorial helpers read it
B=tools/debug-bridge/bridge.sh
$B windows --compact                             # what is open, one line each
$B tree --window newest --compact                # one window, one line per control
$B menu "File>Open>Local..." newest --wait newWindow --timeout 30000
```

`launch-client.sh` runs from `target/classes`, so a compile is enough — no packaging step. It
defaults to vcell-dev; override with `VCELL_API_HOST`. Launch with your **own port** (other agents'
clients may hold 9123, 9131, ...: the launcher refuses a port in use), `--home=temp` (stays off
Jim's saved sign-in), and `--switches=all|none|<site>` plus `-Dkey=value` for feature switches.
The client reports the server's version but names itself `vcell-desktop-source` (or your
`--client-name`) in `VCell-Client`, never the release's `vcell-desktop`, so telemetry that counts
desktop requests (the RPC-free check, plan §5.1.1 rule 6) leaves it out; keep any `--client-name`
other than exactly `vcell-desktop` unless you are testing the minimum-version check.
**Never `JAVA_TOOL_OPTIONS`**: it reaches every JVM in the shell. `-Dvcell.debugBridge.stubBrowser=true`
makes a sign-in open no browser.

## Act, then wait — never `sleep`

Every acting command (`click`, `menu`, `settext`, `tab`, `row`, `trow`, `list`, `check`, `combo`,
`key`, `setcell`, `choosefile`, ...) replies with `newWindows`, `closedWindows` and `exceptions`
(uncaught, logged or printed — including the ones VCell only prints to its log), so you learn what
it did without `windows` or a log grep. Then wait for the state you need:

| After | Wait with |
|---|---|
| an act that opens a window | `--wait newWindow --timeout MS` on the act itself |
| a progress dialog | `wait --window WORKING --state gone --timeout 120000` |
| a window by title | `wait --window "Results for" --timeout 60000` |
| a button becoming usable | `wait --name X --window W --state enabled` |
| text, exactly | `wait --matches '^Signed in as '` (`--contains "Signed in"` also matches "Not signed in") |
| a person signing in | `wait --session signedIn --timeout 600000`; `session` reads it from the client, not the UI |
| `tab`, `row`, `combo`, `settext` | `idle` |

**Dialogs.** `dialogs --compact` reads every open dialog as a person does: id, title, message and
buttons. `answer <dialog> <button>` presses a button in ONE dialog, by its id or unique title,
so two dialogs that each have an OK are never confused. Don't use `click text=OK` for this.
An act that opens a modal dialog and waits inside it (a vetoed `setcell` shows its error from
inside the table model) returns at once with `"pending":true`, plus the dialog in
`blockedBy` with its message. Read it, `answer` it, and the act finishes. The bridge never
hangs on a dialog any more; if the event thread is truly stuck, a request returns 503 within
30 s naming where it is stuck.

**Switch negative controls without a relaunch.** `sysprop vcell.fieldViewer.enabled false`
flips a feature switch in the running client and reports the old value. A relaunch would lose
Jim's sign-in. Only `vcell.desktop.*` (now just tuning: `vcell.desktop.dataV2.timing`,
`vcell.desktop.events.exportPollMillis`), `vcell.fieldViewer.enabled` and `vcell.fenics.enabled`
are allowed. It only bites where the client reads the property per use; one read once at
connect needs a reconnect. Put it back afterwards. The desktop's old `/api/v2` on/off switches
are gone (plan D-26): there is no RPC position to flip to.

Already there, and underused: `choosefile <chooser> <path>` answers Open **and** Save dialogs (an
export ends in one); `tab <pane> "Title"` rather than an index; `click text=OK` resolves in the
active window first; `find` returns `id`, `enabled` and `selected`, so don't re-dump the tree to
read one button. A list drawn as check boxes (the export variable list) is ticked by `list` or
`check <sel> a,b [--uncheck]`, never by `clickat` pixels.

## Keyboard: audit the tab order on every screen you touch

**Every GUI check includes `bridge.sh focusorder <window>`, in every state of the screen you
tested** (logged in/out, each tab, panels open and closed): one call gives the tab order and
an audit — `unreachable`, `out-of-order`, `hidden`, `unnamed` — and `summary` says
`"N stops, 0 issues"` when it's clean. Report the stops and any issues with the rest of the
check, and fix what it finds in the change you're making; a screen that only works with a
mouse is not finished. See `tools/debug-bridge/README.md` for what each issue means and its
usual fix.

Judgment calls that have already cost time:

- **Swing orders Tab by position.** A column centered lower than its neighbor comes
  *after* it, however the layout reads. Top-align columns (`FIRST_LINE_START`) before
  reaching for a custom focus traversal policy.
- **A text field or drop-down needs a label linked to it** (`label.setLabelFor(field)`);
  its developer `setName` is never read out. The audit flags it as `unnamed`.
- **`key` is real input to the client.** Enter presses the window's default button: never
  send it where that button logs in, saves, or sends something — it opened a browser login
  once. Escape, arrows, Space on a checkbox and Tab are the usual safe probes.
- **Tab only moves real focus while the window has it**, which a background client doesn't;
  `focusorder` gives the order regardless, so prefer it to stepping with `key TAB`.

## Selectors: prefer `name=`, and scope

`name=SearchButton` survives layout changes; `c42` (registry id) is stable within
a session; `0/3/2` is positional and brittle. Where several components share a
name — VCell reuses panels, e.g. one search panel per database tab — a **showing**
match wins over a hidden one, so `name=JTree1` follows the selected tab. Add an
index (`name=Foo[2]`) to pick a specific one.

Two windows can both be showing with the same names, and even the same title. Don't write a
tree-walker or take "the last showing match": `find ... --window <id|title|newest> --compact`, then
act on the returned `c<id>`. The bridge rejects unknown parameters with a 400 naming them.
It refuses browser-originated requests with a 403 (`Origin`, any `Sec-Fetch-Site`, a foreign `Host`);
call it with curl or the scripts here, and always via `127.0.0.1` or `localhost`.

For scripted runs, `source tools/debug-bridge/scenarios/tutorials/_common.sh`: `must` (fail when a
verb reports `false`), `row`/`col` (by displayed text), `navselect`, `dialog_button`, `answer`,
`quick_run`. They honour `BRIDGE_PORT`.

If a widget has no name, adding `setName(...)` at its construction site is a
legitimate, inert change that makes it addressable here and in future tests.

## Verifying a fix — the part that matters

**1. Run a pre-fix control.** A fix that "works" proves nothing unless the bug
demonstrably happened before. Compile the original sources into a separate
directory and put it first on the classpath:

```bash
git show origin/master:path/To/File.java > /tmp/orig/File.java
javac --release 17 -cp "<module classes>:<deps>" -d /tmp/orig-classes /tmp/orig/File.java
java -cp "/tmp/orig-classes:<module classes>:<deps>" YourHarness   # expect the failure
java -cp "<module classes>:<deps>" YourHarness                     # expect it fixed
```

**2. Z-order needs a REAL screen capture.** `/screenshot` renders via
`Component.printAll` and is deliberately occlusion-free — it shows a window's own
content even when buried, so it **cannot** tell you what is in front. Use
`screencapture -x out.png` (macOS) and look at the image. Getting this wrong
inverts the conclusion.

**3. A focused harness often beats driving the GUI.** For code reachable only
through awkward UI state, construct it directly. A `java.lang.reflect.Proxy`
implementing `LargeShapeCanvas` whose `getGraphics()` returns null reproduced a
paint-time NPE exactly, in milliseconds, with no client running.

**4. Read the real log.** The client redirects stdout/stderr to
`~/.vcell/logs/vcellrun_<site>.log`; the launcher's own output only has
pre-redirect lines. `bridge.sh log 200` serves the tail.

## Known limits

- **Lightweight popup menus** (e.g. an "Add Subdomain" `JPopupMenu`) vanish on
  focus change and usually cannot be captured. Verify that logic through the
  owning panel's API instead of the popup.
- **Menus are the exception**: `/menus` and `menu "File>New>BioModel"` read and
  fire menu items from the models, opening no popup at all.
- `JTree` rows report the text the **renderer** draws, so VCell's database trees
  read as "Lee 2026 Systems-level…" rather than `PublicationInfo@415f5f4f`.
- **Not everything in a menu bar is a menu.** VCell puts icon-only controls straight into
  it — the detach toggle is a `JMenuItem` whose entire label is a tooltip — so `/menu`,
  which matches items by visible text, cannot address them. Click those by `name=`.

## Recording a flow instead of writing one

`bridge.sh record start` … drive the UI … `bridge.sh record stop <file.json>` captures what
you did as an editable script, replayed with `bridge.sh replay <file.json>`. Good for
tutorials and demos, and for turning a manual repro into a scenario.

Three things decide whether it works, and all three have bitten:

- **Both routes are recorded**: real input via the AWT listener, and the bridge's own
  model-based endpoints (which post no event) by reporting themselves. Robot helpers do not
  double-report. The flip side is that **scripted setup done while recording lands in the
  script** — do it before `record start`, or pass `--no-bridge-actions`.
- **A modal dialog blocks input to everything behind it**, so clicks aimed at the main
  window produce no events at all. The version-mismatch warning on a source build appears a
  moment *after* the menus do — `wait` for it, don't look once. `record status` distinguishes
  the two failures: `rawEvents: 0` means nothing was seen, not that nothing was captured.
- **Replay is patient where a scenario has to be.** It retries a step until it takes, so the
  menu item that sits disabled for a moment after a modal dialog closes needs no retry loop
  of your own.

Keep assertions in the scenario, not the recording — replay `--from N --to N` a step at a
time so state is checked *between* clicks. `scenarios/detach-window-recorded.sh` is the
worked example, and passes the same 15 checks as the hand-written original.

For a filmed replay use `--driver robot`: the cursor glides to each target and clicks for
real. The default `semantic` driver moves no cursor, which is right for CI and wrong for a
video. Same recording either way.

## Reusable recipes

**Open a corrupt document** (import/error paths): drop a bad file into
`exampleModels/`, then `menu "File>Open>Local..."`, read the chooser's `JTable`
from `/tree`, `trow <table> <row>` then `dtrow <table> <row>`. **Delete the file
afterwards — `exampleModels/` is tracked by git.**

**Exercise install4j code paths from a source build**: pass
`-Dinstall4j.launcherId=999`. Outside an installation
`ApplicationLauncher.launchApplication` throws `FileNotFoundException` on
`i4jparams.conf` in ~150ms, so failure branches are easy to reach.

**Open a database model from the welcome window** (simplest): search, pick it by name,
press Enter — the same code a double-click runs:

```bash
bridge.sh tab name=WelcomeModelTabs "VCell Database"
bridge.sh tab name=DatabaseModelsTabs Tutorial            # or Community / Personal
bridge.sh settext name=WelcomeSearch Tutorial_FRAP        # narrows every list
bridge.sh list name=TUTORIALModelsList Tutorial_FRAP      # PUBLISHED/CURATED/UNCURATED/MINE/TUTORIAL
bridge.sh key name=TUTORIALModelsList ENTER
```

Model windows no longer have a database browser of their own (the old bottom-left pane);
open database documents from the welcome window, as above (`File > Welcome Window` brings
it back). Where a database tree does appear (e.g. a document chooser), it opens documents
from the raw `MouseEvent` (`MOUSE_PRESSED` + `clickCount==2`), so use `drow`, a real
synthetic double-click.

## Housekeeping

Stop your own client when finished (`kill <pid>` from the launcher's output — never a `pkill`
pattern that could match someone else's client), and remove
any file you planted in a tracked directory. `tools/debug-bridge/scenarios/smoke.sh`
is a quick end-to-end sanity check after changing the bridge itself.
