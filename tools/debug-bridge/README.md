# Debug-bridge tooling

Committed fixtures around the [Swing debug bridge](../../vcell-client/src/main/java/org/vcell/client/debug/README.md)
so getting a live, drivable client takes one command instead of a rediscovered recipe.

| Script | Purpose |
|---|---|
| `launch-client.sh` | Launch the client **from `target/classes`** (no packaging) with the bridge on, using the bundled install4j JRE and a cached dependency classpath. Backgrounds itself and waits for `/health`. |
| `bridge.sh` | CLI over the bridge's HTTP endpoints: `tree`, `find`, `menu`, `wait`, `assert`, `shot`, `log`, … URL-encodes arguments, pretty-prints via `jq` when available; `wait`/`assert` exit non-zero on failure so scenarios are plain shell. |
| `replay.py` | Replay a recorded script (`bridge.sh replay`). Issues each step through the endpoint that already implements that verb, retries a step until it takes, and waits for a window a step opened rather than sleeping. `--from`/`--to` play a slice; `--speed`/`--max-delay` re-time it. |
| `scenarios/` | Reusable end-to-end scripts built on `bridge.sh` — `smoke.sh` checks bridge, main frame, menus, EDT and screenshots using only semantic selectors; `detach-window.sh` and its recorded twin `detach-window-recorded.sh` drive the modeless-child-window round trip. |
| `doc-scaffold.py` | Turn a recording plus its captures into a VCell help-page skeleton (a Markdown page for `UserDocumentation/pages`). Writes the mechanical parts — ordered steps, image references — and leaves the prose to a person. |
| `scenarios/recordings/` | Captured UI scripts. JSON, hand-editable, replayed by `replay.py`. |
| `scenarios/tutorials/` | The vcell.org tutorial PDFs, as storylines and as scripts that rebuild them. See its [README](scenarios/tutorials/README.md). |
| [`../desktop-soak/`](../desktop-soak/README.md) | The scripted soak of a release: scenarios that check the desktop against a site with queries (UI as JSON, REST, log timings), record timings per release, and leave a handoff where one fails. |

## Quick start

```bash
mvn compile -pl vcell-client -am -DskipTests   # after code changes
tools/debug-bridge/launch-client.sh            # client up, bridge on :9123
tools/debug-bridge/bridge.sh windows --compact
tools/debug-bridge/bridge.sh tree --window newest --compact
tools/debug-bridge/bridge.sh menu "File>New BioModel" --wait newWindow --timeout 60000
tools/debug-bridge/scenarios/smoke.sh          # end-to-end sanity
```

`launch-client.sh` defaults to the dev server (`vcell-dev.cam.uchc.edu:443`) and a
local install at `~/Applications/VCell_Alpha` for the JRE/native libs; override with
`VCELL_API_HOST` / `VCELL_INSTALL_DIR`. The client's real log is
`<home>/.vcell/logs/vcellrun_<site>.log` — or just `bridge.sh log 100`.

### Launcher options

```bash
tools/debug-bridge/launch-client.sh --port=9131 --home=temp --client-name=vcell-desktop-mytask \
    --switches=dev -Dvcell.debugBridge.stubBrowser=true
```

| Option | What it does |
|---|---|
| `--port=N` | the bridge port (default 9123). Refused if a bridge already answers there, so a second client can't take over a running one's port |
| `--home=DIR` / `--home=temp` | the client's `user.home`: its `.vcell`, saved sign-in and log. `temp` makes a fresh one. Keeps an agent's client off your own saved sign-in |
| `--client-name=NAME` | `-Dvcell.client.name`, the `VCell-Client` header the server logs the client as. Default `vcell-desktop-source`: the client reports the server's version, so this name is what keeps a source build apart from the released desktop (`vcell-desktop`) in telemetry. Only `vcell-desktop` gets the minimum-version check (`426 client-too-old`); pass `--client-name=vcell-desktop` to test it |
| `--switches=all\|none\|<site>` | the client feature switches (`vcell.desktop.*`, `vcell.fieldViewer.enabled`, `vcell.fenics.enabled`) as an installer sets them. `<site>` is `rel`/`prod`, `alpha`/`dev` or `test`/`stage`. Read from the installer build (`VCell.install4j` → `generate_installers.sh` → `serverconfig-uch.sh <site>`), so a new gate needs no change here |
| `-Dkey=value` | any other client JVM property; repeatable; applied last, so it overrides a preset |

Each client's pre-redirect output goes to `/tmp/vcell-debug-launch-<port>.out`. Don't configure the
client through `JAVA_TOOL_OPTIONS`: it reaches every JVM in the shell. The launcher keeps it from its
own `mvn` step (a `-Duser.home` there used to move `~/.m2` and fail the launch), but use the options
above instead.

The classpath puts every module of this repo that `vcell-client` depends on first, as its
`target/classes`, by swapping each `~/.m2` jar of one of them in the dependency classpath. A module
that isn't compiled in this checkout is named in a warning, since its jar may be stale.

## Act, then wait

A fixed `sleep` after an action is too long on a fast path and too short on a slow one. Every
acting command reports the windows it opened or closed and the exceptions it caused, and can wait:

```bash
bridge.sh click name=NativeResultsButton --wait newWindow --timeout 120000  # -> "WORKING..." opened
bridge.sh wait --window WORKING --state gone --timeout 120000              # the progress dialog went
bridge.sh wait --window "Results for" --timeout 60000                      # the window it opened
bridge.sh wait --session signedIn --timeout 600000                         # a person signs in
bridge.sh idle                                                              # after tab, row, combo
```

`wait --matches REGEX` matches text exactly where `--contains` can't: `--matches '^Signed in as '`
is false on "Not signed in".

An action that opens a modal dialog and waits inside it returns at once, with `"pending":true`
and the dialog in `blockedBy`. Answer it by dialog, not by label:

```bash
bridge.sh setcell name=SpeciesTable 0 0 "1 bad name"    # -> pending, blockedBy c12 "Error" + message
bridge.sh dialogs --compact                             # every open dialog: id, title, message, buttons
bridge.sh answer c12 OK                                 # that dialog's OK, even if another has one too
bridge.sh sysprop vcell.fieldViewer.enabled false       # flip a switch in place (negative control)
```

## Addressing things

**Scope first.** `--window W` on `tree`, `find` and `wait` (and a window argument on `menu`,
`menus`) limits them to one window: an id (`c20`), an index, `front`, `newest`, or a title (exact,
else a fragment). With `--compact`, a dialog reads in a few hundred bytes:

```bash
bridge.sh tree --window "Export Settings" --compact
bridge.sh find --type JButton --text OK --window c2245 --compact
```

A selector is one of `name=Foo`, `text=Foo`, `type=JSortTable`, a `c<id>`, or a node path
like `0/0/1/0`. Each accepts an optional `[n]` suffix to pick among duplicates, and an
unqualified selector resolves against the **active window** first — which is what makes
`text=OK` mean the button in the dialog in front of you rather than one behind it.

Prefer them in that order. `name=` survives a relayout; `text=` survives a relayout but
not a relabelling, and is the only handle a pop-up menu item has, since VCell builds those
on the fly without naming them; `type=` is for the components a dialog builds generically
(the geometry chooser is a bare `JSortTable` in a `JOptionPane`); a node path breaks the
next time that panel is rearranged. A recording marks which tier each step needed, so the
naming debt is readable off a fresh capture.

Rows, columns and tabs follow the same rule — say what a thing **reads**, not where it
sat:

| Instead of | Say |
|---|---|
| `trow <table> 3` | `findrow <table> "Dex"` then act on that row |
| column index `5` | `findcol <table> "Initial Condition"` |
| `tab <pane> 3` | `tab <pane> "Simulations"` |

The application tab strip is the concrete reason for the last one: a spatial application
shows four tabs and a non-spatial one five, so index 3 is a different tab in each.

## Keyboard checks: run `focusorder` on every screen

```bash
tools/debug-bridge/bridge.sh focusorder WelcomeWindow     # tab order + audit, one call
tools/debug-bridge/bridge.sh key name=WelcomeSearch ESCAPE   # a key, inside the client
```

`focusorder` lists every stop Tab makes in the window, in order, and audits it in the same
answer — `summary` reads `"12 stops, 0 issues"` when all is well. The issues it reports:

| kind | what it means | usual fix |
|---|---|---|
| `unreachable` | a showing, enabled control neither Tab nor Swing's own keys reach (listed below: a button group's arrow keys, a tool bar's, F8 for a split pane's arrows) | `setFocusable(true)`, or it's inside a container that isn't |
| `out-of-order` | Tab jumps back up, or leftwards on the same line, judged by the two blocks the step moves between (the children of the stops' nearest common container, which is how Swing sorts): from the foot of one column to the head of the next is fine | Swing orders by **position**: line columns up (`GridBagConstraints.FIRST_LINE_START`), or give the container a focus traversal policy |
| `hidden` | Tab stops on something not showing | hide the component rather than covering it |
| `unnamed` | nothing for a screen reader to read | `setText`, `getAccessibleContext().setAccessibleName(...)`, or a `JLabel` with `setLabelFor(field)` |

Some controls are reached by keys other than Tab, and `unreachable` counts them as reached, each
only where the live component binds those keys:

- **Radio buttons and toggle buttons in a `ButtonGroup`**: Swing (Java 11 and later) stops Tab only
  on the group's selected button; the arrow keys move within a radio group.
- **Tools in a `JToolBar`**: the tool bar binds the arrow keys to move between its tools.
- **A split pane's one-touch arrows**: from inside the split pane, F8 gives its divider the focus,
  then Home and End move it to either end and the arrow keys move it a few pixels. Unlike the
  one-touch arrows, Home and End don't remember where the divider was: after Home, the arrows
  have nowhere to restore to, so bring the side back with F8 and End or the arrow keys.

These keys move real focus, so they can't be tried on a client in the background with `key`; the
audit checks that the bindings are there instead.

It works out the order from the window's `FocusTraversalPolicy`, so it needs no OS focus and
works on a client behind other windows. Run it in **every state** a screen has (logged in and
out, each tab, a panel open and closed): each state has its own order.

`key` dispatches events inside the client, never real keystrokes, so it can't type into
whatever else is in front. It runs key bindings exactly as a real key would — so **Enter
presses the window's default button**: don't send it where that button starts something real
(a browser login, a save, a purchase).

## Editing values

```bash
bridge.sh setcell <table> <row> <col> <value>   # through the table's own model
bridge.sh combo   <selector> "IDA (Variable Order, Variable Time Step, ODE/DAE)"
bridge.sh settext <selector> <text> [--enter]
```

`setcell` goes through `setValueAt`, which is what the cell editor itself calls on Enter —
so validation and side effects are the real ones, including creating a row from an
"(add new here)" placeholder. It is the only way to drive these cells, because the editor
is a transient component created on edit and destroyed on commit, with no name to hold.

`settext --enter` also delivers a `focusLost` to the field. Much of VCell's older GUI
commits on focus loss rather than on Enter (`TimeBoundsPanel`, the mesh and output
panels), and `setText` moves no focus — so without it a value is displayed and then
silently discarded, and the dialog reopens showing the old number.

## Recording and replaying

```bash
tools/debug-bridge/bridge.sh record start                  # or: record start <file>
# ... drive the UI by hand: click, type, pick menu items ...
tools/debug-bridge/bridge.sh record stop scenarios/recordings/my-flow.json

tools/debug-bridge/bridge.sh replay scenarios/recordings/my-flow.json --dry-run
tools/debug-bridge/bridge.sh replay scenarios/recordings/my-flow.json
DRIVER=robot ...                       # or --driver robot: the cursor visibly moves
```

**Both routes are recorded.** Real mouse and keyboard input reaches the AWT event queue and
is captured by the listener. The bridge's own model-based endpoints (`click` on a button,
`menu`, `settext`, `tab`, `row`, `trow`, `expand`) post no event at all, so they report the
step themselves — a session scripted entirely with `bridge.sh` records correctly. Robot-driven
helpers (`rbclick`, `drow`, `dtrow`, …) do not report themselves, because the listener already
sees their real events.

Two consequences worth knowing: **scripted setup performed while recording ends up in the
script** — start with `--no-bridge-actions`, or do setup before `record start`. And if a
recording still comes out empty, `bridge.sh record status` reports `rawEvents`, which
separates "saw nothing" (a modal dialog blocking input will do that) from "captured nothing".

**The file is written as you go.** `record start` creates it immediately and rewrites it
after every step, so a client that crashes — or that you kill — costs at most the step in
progress, not the take. `record start <file>` chooses where that happens; `record stop
<file>` names the final destination and moves the auto-named working file there. Every
reply, `status` included, tells you the current path.

**One recording, two replay drivers.** `semantic` (the default) is fast and moves no
cursor — right for CI. `robot` glides the pointer to each target and clicks for real —
the only mode worth filming, since a click with no pointer near it reads as broken. The
recording is identical; only playback differs.

Replay handles the timing traps a fixed `sleep` cannot: it **retries a step until it
takes** (a menu item sits disabled for a moment after a modal dialog is dismissed) and
**waits for a window a step opened** before moving on.

The recording holds the navigation; assertions stay in the scenario. `detach-window-recorded.sh`
shows the split — it replays one step at a time with `--from`/`--to` so it can check state
*between* clicks, which a single end-to-end playback could not.

## Capturing a feature for the help system

```bash
bridge.sh record start scenarios/recordings/my-feature.json
# ... drive the feature by hand ...
bridge.sh record stop

bridge.sh replay scenarios/recordings/my-feature.json --shots /tmp/shots --shot-scale 0.5
doc-scaffold.py scenarios/recordings/my-feature.json --shots /tmp/shots \
                --target MyFeature --title "My Feature" --out MyFeature.md
```

Then a person saves the page under `vcell-client/UserDocumentation/pages/<Section>/`, copies
the captures worth keeping into `vcell-client/UserDocumentation/images/` under names that mean
something, updates the image links, writes the prose, and adds a line to `toc.md`. See
`vcell-client/UserDocumentation/README.md`.

Three things this pipeline learned the hard way:

- **`--shot-delay` matters.** `/idle` drains the EDT, but VCell fills many panels from
  background tasks, so an idle EDT does not mean the pixels are final. Captured too early,
  two different steps produce byte-identical images and the page documents the wrong screen.
- **Scale the captures.** Help images should stay under 500,000 bytes (`HelpBookTest`
  reports larger ones; they all ship in the client jar). At `--shot-scale 0.5` a full window
  lands around 30KB; at full size it will not.
