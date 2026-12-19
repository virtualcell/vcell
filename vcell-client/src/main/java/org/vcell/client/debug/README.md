# Swing Debug Bridge

A dev-only introspection + control surface for the running VCell desktop client —
the Swing analog of a browser's DOM inspector + Playwright. It lets a developer
(or an automated coding agent) **see the live UI as text and pixels** and
**drive it**, without attaching a debugger.

- `SwingInspector` — EDT-safe primitives: serialize every showing window to JSON,
  find/click a component by path, screenshot a window to PNG.
- `SwingDebugBridge` — a loopback-only HTTP server exposing those primitives.

## Why

Java Swing has no built-in text serialization of the widget tree the way the web
has the DOM. This bridge manufactures one: every node carries a stable `path`
selector (e.g. `0/3/2` = window 0 → child 3 → child 2) that you hand back to
`/click` or `findByPath(...)`. That closes the observe→act→observe loop that web
tooling gets for free.

## Safety

- **Off by default.** Nothing starts unless `-Dvcell.debugBridge=true` (or env
  `VCELL_DEBUG_BRIDGE=true`). A normal production launch is completely unaffected.
- **Loopback only.** Binds to `127.0.0.1`, never reachable off the machine.
- **No browsers.** A request carrying `Origin`, any `Sec-Fetch-Site` (even `none`: a link opened from
  chat or mail is `none`), or a `Host` other than `127.0.0.1:<port>` / `localhost:<port>` (DNS
  rebinding) gets a 403, logged at WARN at most every 10 s. So a page in a current browser can't
  drive the client. Not covered: a requester that sends neither header (a browser older than Fetch
  Metadata, or an HTML renderer embedded in another app) with the right `Host`. A forwarded port
  (`ssh -L 9999:127.0.0.1:9123`) is refused too, because its `Host` names the other port.
  curl, `bridge.sh`, `replay.py` and the tutorial helpers send none of these headers, so they pass.
- **Never fatal.** Startup/handler failures are logged, never propagated.
- **Never stuck.** A request never waits on the event thread for good. An action that opens a
  modal dialog and waits in it returns `"pending":true` with the dialog. A request the event
  thread doesn't run within 30 s gets a 503 naming where the thread is busy.
- **`/sysprop` is allowlisted.** It reads and sets only the client feature switches
  (`vcell.desktop.*`, `vcell.fieldViewer.enabled`, `vcell.fenics.enabled`), never the API host,
  paths or the bridge's own settings. Each change is logged at WARN.

## Enable

Easiest, from a source build:

```bash
./vcell.sh --debug-bridge            # bridge on :9123
./vcell.sh --debug-bridge=9200       # bridge on a custom port
```

Or add JVM args to any launch (IDE run config, or install4j vmoptions):

```
-Dvcell.debugBridge=true
-Dvcell.debugBridge.port=9123          # optional, default 9123
-Dvcell.debugBridge.dir=/tmp/vcell-debug   # optional screenshot dir
-Dvcell.debugBridge.stubBrowser=true   # optional: a sign-in opens no browser, only logs the
                                       # login page's address (a sign-in abandoned in the browser)
```

On startup you'll see a `WARN` log line: `Swing debug bridge listening on http://127.0.0.1:9123`.

## Endpoints

Every endpoint's `path=` parameter accepts **three interchangeable selector forms**:

| Form | Example | Notes |
|---|---|---|
| **name** | `name=DatabaseSearchButton` | Most robust — survives layout changes entirely. Where several components share a name (VCell reuses panels, e.g. one search panel per database tab), a **showing** match wins over a hidden one; disambiguate with an index, `name=DatabaseSearchButton[1]`, using the `/find` ordering. |
| **id** | `c42` | Stable registry id emitted as `id` on every node in `/tree` and `/windows`; valid across dumps. The registry is non-invasive — it never touches `Component.getName()`. |
| **node path** | `0/3/2` | Positional (window 0 → child 3 → child 2). Brittle; prefer the forms above. |

A selector that doesn't resolve reports `did not resolve` (or `false`) rather than erroring — a malformed selector never throws.

**Parameters are checked.** A parameter an endpoint does not take, a repeated one, or a value it
cannot use (`row=c20`, `compact=maybe`) is answered with HTTP **400** naming it and, for a near miss,
the one meant: `unknown parameter 'windw' for /tree; did you mean 'window'?`. Nothing is silently
ignored any more.

**Scope: `window=` (or `within=`).** `/tree`, `/find`, `/waitFor`, `/menu`, `/menus` and
`/screenshot` take a scope that limits them to one window, or one component:

| Scope | Means |
|---|---|
| `c42` | that component (a window or anything inside one) |
| `0` | that index in `/windows` (what `/menu` and `/screenshot` always took) |
| `front` | the active window (the newest, for a background client that has none) |
| `newest` | the window shown most recently |
| anything else | a title: windows titled exactly that (ignoring case), else every window whose title contains it. Several matches are all searched; `/menu` and `/screenshot` take the newest |

A scope that matches nothing is a 400 that lists the showing windows. Several VCell windows share
component names (`NativeResultsButton`, `JTabbedPane1`) and even titles, so scope instead of picking
"the last showing match".

**Compact output: `compact=1`.** `/tree`, `/find` and `/windows` answer in `text/plain`, one line per
node, indented under its listed ancestors:

```
c44 ModelessChild name=dialog0 "Results for Simulation FRAP"
      c110 JButton name=JButtonExport "Start Export ..." disabled
      c126 JList list n=2 sel=[] checked=[] items=[Dex|Dex_init_uM]
      c121 JRadioButton "Volume Data" [x]
```

It lists windows, controls (buttons, text fields, lists, tables, trees, tabs, drop-downs, sliders),
and anything with a name or text; anonymous layout panels are left out, their contents kept. Hidden
components are left out unless `showing=0`. Measured on a results window: the full `/tree` was
173,746 bytes, `/tree?window=c44&compact=1` 2,604.

**Every acting endpoint reports what it caused.** `click`, `menu`, `setText`, `selectTab`, the row
verbs, `selectList`, `checkList`, `selectCombo`, `setCell`, `key`, `chooseFile` and the rest add to
their reply:

```json
{"clicked":true, "since":8,
 "newWindows":[{"id":"c43","class":"LWTitledOptionPaneDialog","title":"Error","modal":true}],
 "closedWindows":[],
 "exceptions":[{"thread":"AWT-EventQueue-0","edt":true,"source":"printed",
                "exception":"java.beans.PropertyVetoException: ...","at":"cbit.vcell.model.SpeciesContext.vetoableChange(SpeciesContext.java:402)"}]}
```

- They let the action settle first: the event queue drained, then `settleMs` in all (default 250, `0`
  for none).
- `wait=newWindow` (or `windowClosed`) with `timeoutMs` (default 30000) blocks until one has opened
  (or closed), and reports `waitSatisfied`. An action that did not happen (`"clicked":false`, an
  `error`) does not wait.
- `exceptions` are those seen since the action began, from three sources: `uncaught` (escaped any
  thread, the event thread included), `log` (logged at ERROR with the throwable) and `printed` (a
  stack trace printed to standard out or error, which is where most of VCell's caught exceptions
  go). `at` is the first frame in VCell's own code.
- `since` is the window counter before the action: `/waitFor?newWindow=1&since=N` then waits for a
  window the action opens later, with no race.

> Naming widgets is what makes the `name=` form work: see the tip below on `setName`.

| Endpoint | Returns |
|---|---|
| `GET /health` | `ok` |
| `GET /windows[?compact=1]` | JSON: showing top-level windows only (depth 0) |
| `GET /tree[?window=&depth=N&compact=1&showing=]` | JSON: the component tree of every showing window, or of what `window` names. `depth` (or `maxDepth`) counts from there. `compact=1`: one line per node, showing ones only unless `showing=0`; JSON keeps hidden nodes unless `showing=1` |
| `GET /session` | JSON, from the client's own state (not its UI text): `started`, `status` (`CONNECTED`, `INITIALIZING`, `DISCONNECTED`, `NOT_CONNECTED`), `connected`, `signedIn`, `user`, `apiHost`, `apiPort`, `site`, `softwareVersion`, `clientName`, and `switches` (every `vcell.desktop.*` property, `vcell.fieldViewer.enabled`, `vcell.fenics.enabled`) |
| `GET /screenshot[?window=]` | JSON `{"path": "...png"}`; `window` is any scope; omit it for the active window. Rendered off-screen via `printAll`, so overlapping applications never bleed into the capture |
| `GET /click?path=0/3/2` | JSON `{"clicked": true\|false}` |
| `GET /setText?path=&text=&enter=` | JSON `{"set": true\|false}` |
| `GET /selectTab?path=&index=` | JSON `{"selected": true\|false}` |
| `GET /selectTreeRow?path=&row=N` | select row N of the JTree; JSON `{"selected": bool}` |
| *(JTree rows in `/tree`)* | Each row also reports `userType` — the class of the domain object behind it — and `applicationType` where it has one, so a caller can tell an NFSim application from a SpringSaLaD one without guessing from an icon or from which tabs appear. Read from `SimulationContext` directly, so a rename breaks the build rather than silently emptying the field. Row text is what the tree **displays**, obtained from its `TreeCellRenderer` — VCell's database trees hold domain objects whose `toString()` is useless (`PublicationInfo@415f5f4f`), so this reports "Lee 2026 Systems-level consequences…" as a user sees it. `<html>` markup is stripped; falls back to `convertValueToText` then `toString` |
| `GET /selectTableRow?path=&row=N[&column=M]` | select row N of a `JTable` and scroll it into view; JSON `{"selected": bool}`. Row/column are **view** indices, matching the `table` block in `/tree` and the user's current sort order |
| `GET /doubleClickTableRow?path=&row=N[&column=M]` | synthetic double-click on a table row; JSON `{"doubleClicked": bool}`. Table-backed UIs commonly act on the raw `MouseEvent` click count — this is how you pick a file in the file chooser |
| `GET /rightClickTableRow?path=&row=N[&column=M]` | select row N then right-click it (opens its context menu); JSON `{"rightClicked": bool}` |
| `GET /expandTreeRow?path=&row=N[&expand=false]` | expand (or collapse) row N — row indices only cover *expanded* rows, so this is how a driver walks down a tree; JSON `{"expanded": bool}` |
| `GET /doubleClickTreeRow?path=&row=N` | synthetic double-click on row N; JSON `{"doubleClicked": bool}`. Needed because VCell's database trees open a document straight from the `MouseEvent` (`MOUSE_PRESSED` + `getClickCount()==2`), which no higher-level API reproduces |
| `GET /rightClickTreeRow?path=&row=N` | right-click row N (opens its context menu); JSON `{"rightClicked": bool}` |
| `GET /rightClick?path=[&x=&y=]` | right-click a component's center, or a point of it (its own pixels); JSON `{"rightClicked": bool}` |
| `GET /clickAt?path=&x=&y=` | left-click a point of a component, in its own pixels (a graph pane's shape, say); JSON `{"clicked": bool}` |
| `GET /moveTo?path=&x=&y=` | a MOUSE_MOVED event at a point of a component, for hover effects; the real cursor stays put; JSON `{"moved": bool}` |
| `GET /find?type=&name=&text=&textContains=&textMatches=&window=&limit=&compact=&showing=` | JSON: components matching ALL given criteria (at least one required). `type` is a simple class name matched against the class **or any superclass** (`JButton`, `AbstractButton`); `text` is exact, `textContains` case-insensitive, `textMatches` a Java regular expression found anywhere in the text (anchor it with `^`/`$`). A window's text is its title. Returns full nodes (path + id + state), no children; `showing=1` drops hidden ones |
| `GET /waitFor?{find params}&state=&timeoutMs=&intervalMs=` | Poll until `state` holds: `showing` (default), `enabled`, or `gone`. JSON `{"satisfied": bool, "elapsedMs": N, "matches": [...]}`. What it waits for: a component (the find parameters, within `window` if given); a window (`window=` alone: `window="Export Settings"`, or `window=c43&state=gone`); a window shown since `since` (`newWindow=1`, optionally with find parameters applied to it and its contents); or the session (`session=signedIn\|signedOut\|connected\|offline`, alone). `textMatches=^Signed in as ` tells signed in from "Not signed in", which `textContains=Signed in` cannot. `timeoutMs` is capped at 600000 (a person signing in takes minutes) |
| `GET /idle` | Wait for the EDT to drain (two no-op round-trips); JSON `{"idle": true, "waitedMs": N}`. Call between act and observe |
| `GET /menus[?window=]` | JSON: complete menu-bar structure of every window (or the one `window` names: nested items, separators, accelerators), read from the menu models — **no popups are opened**, so this works even for menus you'd otherwise have to click through |
| `GET /menu?path=Account>Login[&window=]` | Activate a menu item by visible text (case-insensitive, `>`-separated). Fires the leaf item's `doClick()` directly — replaces the old open-popup-then-click-by-index dance. Each menu on the path has its `MenuListener`s fired first, as opening it would, so menus built on opening show what a user would see. `window` is any scope (`c20`, a title, `newest`, an index); without it the first window with that menu wins, which can be a hidden welcome window's File menu rather than the document window's |
| `GET /listeners?path=0/3/2` | JSON: registered `ActionListener` classes, action command, mouse-listener count — "is this control actually wired up?" |
| `GET /props?path=` | JSON: extended properties of one component — full class chain, focus state, colors/font, accessible role/name/description, button/text-component detail, listener counts. The "inspect element" panel to `/tree`'s DOM |
| `GET /highlight?path=[&ms=2000]` | Flash a translucent red overlay over the component so a human watching the screen sees what a selector resolves to. Glass-pane based; restores the original glass pane (and visibility) afterwards |
| `GET /findRow?path=&appType=SPRINGSALAD` | Find an application row by its **type**, read from the model (`getApplicationType()`). The only reliable way to locate one: a biomodel carries zero or more applications of any type in any order, their names are whatever the author chose ("Application2", "Copy of Application0"), and on screen only the row's icon tells them apart |
| `GET /findRow?path=&text=\|contains=` | Row number by what a row **displays**, searching the whole tree/table model. JSON `{"row": N, "text": "..."}`. Two reasons it exists: `/tree` caps its dump at 25 table rows / 100 tree rows (it says `truncated`), so anything below that is otherwise unreachable — a chooser in a 137-entry directory, a database tree of a thousand models; and a row *index* is not durable, since it shifts as soon as anything above it changes. A trailing path segment counts as a match, so a file chooser can be driven by file name |
| `GET /glide?path=[&ms=2000]` | Move the **real cursor** to the component, easing in and out. JSON `{"glided": bool}`. For a replay someone is filming: `/click` fires buttons through `doClick()` and never moves the pointer, which is right for a test and wrong for a video |
| `GET /robotClick?path=[&glideMs=0][&row=N]` | (`row` aims at one tree row, table row, or **tab** — `/selectTreeRow` and `/selectTab` act through the model, post no input event, and are therefore invisible to the recorder; tree navigation is how most of VCell is reached) |
| `GET /robotClick?path=[&glideMs=0]` | Click by real native press/release instead of `doClick()`. JSON `{"clicked": bool}`. Needed in two places: a filmed replay wants the cursor where the click lands, and **the recorder can only see input that reaches the AWT event queue**, so this is the only way to drive a button while recording. Unlike `/click` it blocks until the press is delivered |
| `GET /record?action=start\|stop\|status[&file=]` | The UI recorder. `start` begins capturing real input and **fixes the output file**, which exists from that moment and is rewritten after every step; `stop` finalizes it; `status` reports `{"recording", "steps", "rawEvents", "path"}` — `rawEvents` separates "captured nothing" from "saw nothing", the first thing worth knowing when a recording comes out empty. All three replies carry `path` |
| `GET /focusOrder[?window=]` | JSON: the window's **tab order** (named by `getName()`, else a title it contains, else the focused window), worked out from its `FocusTraversalPolicy` — exactly where Tab goes, without needing the OS to have given the window focus — plus an **audit** in the same answer: `unreachable` (an enabled, showing control Tab never reaches; a radio button whose `ButtonGroup` Tab reaches counts as reached, since the arrow keys move within a group), `out-of-order` (a step wholly above the last stop, or left of it on the same line, comparing the two blocks it moves between, the children of the stops' nearest common container, as Swing sorts them), `hidden` (a stop that isn't showing), `unnamed` (nothing for a screen reader to read: no text, accessible name, `setLabelFor` label or tooltip). `{stops:[{index,id,class,name,label,x,y,w,h}], issues:[...], summary}` |
| `GET /key?path=&key=` | Send a key, named as `KeyStroke.getKeyStroke` names it (`ENTER`, `ESCAPE`, `SPACE`, `DOWN`, `shift TAB`, `ctrl F`), to a component (`path=focus` or none: the focus owner) as pressed / typed / released **events dispatched inside the client** — never a real keystroke, which would go to whatever application is in front. Key bindings all run (a default button's Enter, Escape, list arrows, Space on a button). Tab moves real focus only while the window has it; use `/focusOrder` for where it goes. JSON `{sent, to, focusOwner, windowFocused}` |
| `GET /selectList?path=&items=` | select list items by displayed label (comma-separated); `lo-hi` selects a position range. On a list drawn as **check boxes** it ticks the items instead, since selecting a row ticks nothing there. `path` may name the list or a component it is inside |
| `GET /checkList?path=&items=&checked=true\|false` | tick (default) or untick items of a list drawn as check boxes (VCell's `CheckBoxScrollList`: the export dialog's variable list), by a press and release in each row whose box is not already as asked — those lists toggle on the mouse press. JSON `{"ok", "changed", "unchanged", "missing", "checked": [indices]}`. The `list` block in `/tree` reports `checked` for such lists |
| `GET /dialogs[?compact]` | the open dialogs (popups excluded), oldest first: `{"dialogs":[{"id","title","class","modal","active","owner","message","buttons":[{"id","text","enabled","default"}]}]}`. `message` is a `JOptionPane`'s message, else the dialog's labels and read-only text, capped at 2000 characters. `compact` gives one block per dialog |
| `GET /answer?dialog=<id\|title>&button=<label>` | press a button in ONE dialog: the dialog is an id or a title (exact, else a fragment, which must match only one open dialog), and the button its label (exact, else ignoring case). Anything ambiguous, missing or disabled is a 400 naming what is there. Fire-and-forget like `/click`; it is an action, so the reply lists `closedWindows` |
| `GET /sysprop[?key=K[&value=V\|&clear=true]]` | read, set or clear one allowed JVM system property. Setting replies `{"key","old","value","changed"}`. With no key it lists the allowed properties that are set. A key outside the allowlist is a 400 |
| `GET /errorReportDialog[?message=]` | opens VCell's error dialog that offers to send an error report (`DialogUtils.showErrorReportDialog`), owned by the newest showing window, with a test exception carrying `message`; JSON `{"ok": true}`, and as an acting endpoint its reply lists the dialog in `newWindows`. **Nothing is sent** unless the dialog's Yes is pressed (`/answer`). For the desktop soak's opt-in error-report scenario (`tools/desktop-soak`), since the desktop otherwise reaches this dialog only through a failure that cannot be caused on purpose |
| `GET /log[?lines=N]` | text/plain tail (default 200 lines) of the client's real log — VCell redirects System.out/err to `<vcellHome>/logs/vcellrun_<site>.log`, so exceptions never appear on the launcher's stdout |

Buttons/checkboxes are clicked via `doClick()` posted with `invokeLater` (no
cursor movement, and the request returns immediately even if the action opens a
modal dialog); other components get a synthetic `Robot` click at their center.

## Recording

`UiRecorder` is the inverse of the endpoints above: they act on a component you name, it
watches real input and writes out the steps in that same vocabulary, so a recording replays
through endpoints that already exist.

- **Semantic, never coordinates.** Each step names its target with `bestSelector()` —
  `name=` first because it survives layout changes, then a node path, and a registry id
  only as a last resort (ids are stable *within* a session, so a recording that leans on
  one replays today and resolves to nothing tomorrow).
- **Menus are special-cased**, and then special-cased again. A menu pick is recorded as
  `menu "Help>VCell Properties ..."`, because the popup it happened in will not exist at
  replay time. But a menu item with **no text** cannot be addressed that way at all — VCell
  puts icon-only controls straight into the menu bar, and the detach toggle is a
  `JMenuItem` whose entire label is a tooltip — so those fall back to a click on their name.
- **The bridge's own endpoints report themselves.** The AWT listener only sees input that
  reaches the event queue, and the model-based endpoints post none — `doClick()` calls its
  listeners directly, `setSelectedIndex` changes a model — so a session driven by
  `bridge.sh click` used to record *nothing*. Those endpoints now record the step directly,
  which is strictly better information than the listener has: an endpoint knows the verb,
  the target and the argument exactly, where the listener must infer them from a coordinate.
  Robot-driven helpers deliberately do **not** report themselves, since the listener already
  sees their real events — otherwise every such step would be recorded twice.
  Only a `doClick()` from *application* code remains invisible, which is correct: that is
  the program acting, not the user.
- **Scripted setup while recording is captured too.** Start with
  `captureBridgeActions=false` (`bridge.sh record start <file> --no-bridge-actions`) if
  bridge calls are only setting the stage for a hand-performed recording.
- **Passwords are never captured.** A `JPasswordField` is skipped outright.
- **A row or tab is recorded by its text as well as its index** (`rowText`, `tabTitle`).
  An index documents nothing — "select row 10" is not a help page, and it is not durable
  either: a biomodel holds zero or more applications of any type in any order, so the
  index is only true for the tree as it stood when recorded. Replay looks the text up
  first and falls back to the index.
- **Each step says how durable its selector is** (`durability: "path"` / `"id"`, omitted
  for the durable `name=` form). That turns naming debt into a to-do list you can read off
  a fresh recording, instead of discovering it when a script breaks a year later. The fix
  is a `setName(...)` at the component's construction site.
- **Timing** is the real gap before each step, meant to be edited afterwards.
- **The script is flushed after every step**, so killing the client mid-session costs at
  most the step in progress rather than the whole take. Each write goes to a `.part` file
  and is renamed into place: a crash during a plain write would leave a half-written file,
  which is worse than none — the recording would look present and fail to parse.
  Serializing happens on the EDT where the step list is consistent, the file I/O on one
  background thread so a slow filesystem cannot stutter the UI being recorded.
- A step that opened a window records `opensWindow`, so replay waits for it instead of
  sleeping. Detection compares window **titles**, not identities: detaching a child window
  swaps an owned dialog for an un-owned frame, so a brand-new `Window` object appears
  carrying a title that never left the screen.

## Tooling

Committed fixtures live in [`tools/debug-bridge/`](../../../../../../../tools/debug-bridge/README.md):
`launch-client.sh` (run the client from `target/classes` with the bridge on),
`bridge.sh` (CLI with `wait`/`assert` exit codes for scripting), and
`scenarios/` (reusable end-to-end scripts, e.g. `smoke.sh`).

## Typical loop

```bash
curl -s localhost:9123/tree?maxDepth=8 | jq          # read the UI as text
curl -s localhost:9123/screenshot | jq -r .path       # -> PNG to open/inspect
curl -s "localhost:9123/click?path=0/0/1/0/0/0"       # act
curl -s localhost:9123/tree | jq                       # observe the result
```

## Node fields

`path`, `class`, `name` (from `Component.getName()`), `text`, `tooltip`,
`visible`, `showing`, `enabled`, `selected` (buttons only), `bounds{x,y,w,h}`,
`children[]`.

> Tip: components with a `name` (~28% of client files call `setName`) are the
> most reliable to target and to reason about. When adding UI, `setName(...)`
> on interactive widgets makes them addressable here and in future AssertJ-Swing
> tests.

## Smoke test

A standalone demo (no VCell server / login needed) lives in the scratchpad during
development; the pattern: set `vcell.debugBridge=true`, show a `JFrame` with named
widgets, call `SwingDebugBridge.startIfEnabled()`, then curl the endpoints.
