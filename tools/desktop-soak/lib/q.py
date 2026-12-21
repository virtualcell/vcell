#!/usr/bin/env python3
"""Queries for the desktop soak: read the live desktop (through the debug bridge) and its log as data.

Every subcommand prints plain text or JSON on stdout and exits 0, or prints why on stderr and exits 1, so the shell
helpers in soak-lib.sh can use them as checks. Nothing here acts on the UI; acting goes through bridge.sh.

    q.py windows                         every showing window, one JSON object per line (id, class, title, modal)
    q.py window-id <title-prefix>        the newest showing window whose title starts with the prefix
    q.py tree-rows <window> <tree-name>  the rows of a JTree in a window, one JSON object per line
    q.py table <window> <name>           a JTable in a window, as the bridge's table block (JSON)
    q.py component <window> <name>       one component in a window (JSON), the first showing match
    q.py modal-dialogs [allow-regex]     the open modal dialogs whose title does not match the regex (JSON list)
    q.py log-since <marker> [max-lines]  the client log after the LAST line containing the marker
    q.py timings                         stdin: log lines; stdout: one JSON object per "data v2" timing line
    q.py get <dotted.key>                stdin: JSON; stdout: that value (JSON for objects, text otherwise)

The bridge port comes from BRIDGE_PORT (default 9123), as bridge.sh reads it.
"""
import json
import os
import re
import sys
import urllib.parse
import urllib.request

PORT = os.environ.get("BRIDGE_PORT", "9123")
BASE = "http://127.0.0.1:%s" % PORT


def fetch(endpoint, **params):
    url = "%s/%s" % (BASE, endpoint)
    if params:
        url += "?" + urllib.parse.urlencode({k: v for k, v in params.items() if v is not None})
    try:
        with urllib.request.urlopen(url, timeout=60) as r:
            return r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", "replace")
        raise SystemExit("bridge %s answered %s: %s" % (endpoint, e.code, body[:500]))
    except OSError as e:
        raise SystemExit("bridge on :%s not reachable (%s)" % (PORT, e))


def fetch_json(endpoint, **params):
    return json.loads(fetch(endpoint, **params))


def windows():
    """The showing top-level windows, oldest first: id, class (simple name), name, title."""
    out = []
    for w in fetch_json("windows"):
        out.append({"id": w.get("id"), "class": str(w.get("class") or "").rsplit(".", 1)[-1].rsplit("$", 1)[-1],
                    "name": w.get("name"), "title": w.get("text")})
    return out


def find(window, name):
    """Components named `name` in `window`, showing ones first (the bridge's own tie-break)."""
    d = fetch_json("find", name=name, window=window)
    matches = d if isinstance(d, list) else d.get("matches", [])
    return sorted(matches, key=lambda m: 0 if m.get("showing", True) else 1)


def die(msg):
    sys.stderr.write(msg.rstrip() + "\n")
    sys.exit(1)


def cmd_windows(_):
    for w in windows():
        print(json.dumps(w))


def cmd_window_id(args):
    prefix = args[0]
    found = [w for w in windows() if str(w.get("title") or "").startswith(prefix)]
    if not found:
        die("no showing window titled '%s...'" % prefix)
    print(found[-1]["id"])


def cmd_tree_rows(args):
    window, name = args
    m = find(window, name)
    if not m or not m[0].get("tree"):
        die("no tree named %s in window %s" % (name, window))
    for row in m[0]["tree"]["rows"]:
        print(json.dumps(row))


def cmd_table(args):
    window, name = args
    m = find(window, name)
    if not m or not m[0].get("table"):
        die("no table named %s in window %s" % (name, window))
    out = dict(m[0]["table"])
    out["id"] = m[0].get("id")
    print(json.dumps(out))


def cmd_component(args):
    window, name = args
    m = find(window, name)
    if not m:
        die("no component named %s in window %s" % (name, window))
    print(json.dumps(m[0]))


def cmd_modal_dialogs(args):
    allow = re.compile(args[0]) if args and args[0] else None
    out = []
    for d in fetch_json("dialogs").get("dialogs", []):
        if not d.get("modal"):
            continue
        if allow and allow.search(str(d.get("title") or "")):
            continue
        out.append({"id": d.get("id"), "title": d.get("title"), "message": d.get("message"),
                    "buttons": [b.get("text") for b in d.get("buttons", [])]})
    print(json.dumps(out))


def cmd_log_since(args):
    marker = args[0]
    lines = int(args[1]) if len(args) > 1 else 3000
    text = fetch("log", lines=str(lines))
    all_lines = text.splitlines()
    last = -1
    for i, line in enumerate(all_lines):
        if marker in line:
            last = i
    if last < 0:
        die("marker %r not in the last %d log lines" % (marker, lines))
    sys.stdout.write("\n".join(all_lines[last + 1:]) + ("\n" if last + 1 < len(all_lines) else ""))


# 08:27:17.048 WARN  o.v.a.m.SimulationDataV2Facade [thread] data v2 getMesh simulation 148580126 job 0: 3 request(s), 5570 bytes, 186 ms (...)
# 08:27:17.048 WARN  o.v.a.m.PostProcessingV2Facade [thread] data v2 <what>: 12 ms
TIMING = re.compile(r"^(?P<at>\d\d:\d\d:\d\d\.\d{3}) +\w+ +\S+ +\[[^\]]*\] data v2 (?P<what>.+?): "
                    r"(?:(?P<requests>\d+) request\(s\), (?P<bytes>\d+) bytes, )?(?P<ms>\d+) ms(?: \((?P<detail>.*)\))?$")


def cmd_timings(_):
    for line in sys.stdin:
        m = TIMING.match(line.rstrip("\n"))
        if not m:
            continue
        what = m.group("what")
        call = what.split(" ")[0]
        rec = {"at": m.group("at"), "call": call, "what": what, "ms": int(m.group("ms"))}
        if m.group("requests") is not None:
            rec["requests"] = int(m.group("requests"))
            rec["bytes"] = int(m.group("bytes"))
        if m.group("detail"):
            rec["detail"] = m.group("detail")
        print(json.dumps(rec))


def cmd_get(args):
    d = json.load(sys.stdin)
    for part in args[0].split("."):
        if isinstance(d, list):
            d = d[int(part)]
        elif isinstance(d, dict):
            d = d.get(part)
        else:
            d = None
        if d is None:
            break
    if isinstance(d, (dict, list)):
        print(json.dumps(d))
    elif d is None:
        print("")
    else:
        print(d if not isinstance(d, bool) else str(d).lower())


COMMANDS = {
    "windows": cmd_windows, "window-id": cmd_window_id, "tree-rows": cmd_tree_rows, "table": cmd_table,
    "component": cmd_component, "modal-dialogs": cmd_modal_dialogs, "log-since": cmd_log_since,
    "timings": cmd_timings, "get": cmd_get,
}

if __name__ == "__main__":
    if len(sys.argv) < 2 or sys.argv[1] not in COMMANDS:
        die(__doc__)
    COMMANDS[sys.argv[1]](sys.argv[2:])
