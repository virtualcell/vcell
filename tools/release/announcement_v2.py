#!/usr/bin/env python3
"""Set, show or clear a site's /api/v2 announcement (the v2 half of send-broadcast.sh).

    announcement_v2.py --base-url URL set "<text>"   PUT    /api/v2/admin/announcement   (admin token)
    announcement_v2.py --base-url URL clear          DELETE /api/v2/admin/announcement   (admin token)
    announcement_v2.py --base-url URL show           GET    /api/v2/announcement         (anonymous)
    announcement_v2.py --base-url URL check "<text>" validate the text as the server would; no request

The token is an Auth0 access token for a login linked to a VCell administrator (listed in the database's `admins`;
a role in the token is not consulted). It is read from --token-file, else from the environment variable
VCELL_API_TOKEN, and is never printed: --dry-run prints the request with the token replaced by <redacted>.
`show` sends no token (anyone may read the announcement, and an expired token would turn it into a 401).

Standard library only, so it runs wherever send-broadcast.sh runs. Exit codes: 0 success, 1 the server refused or
could not be reached, 2 bad arguments or a message the server would refuse.
"""
import argparse
import json
import os
import stat
import sys
import urllib.error
import urllib.request

PUBLIC_PATH = "/api/v2/announcement"
ADMIN_PATH = "/api/v2/admin/announcement"
TOKEN_ENV = "VCELL_API_TOKEN"
# AnnouncementMapper.MAX_MESSAGE_CHARS (vcell-api-mapping); the server checks it too.
MAX_MESSAGE_CHARS = 1000
# AnnouncementMapper.MAX_STORED_BYTES / EventLogPayloads.MAX_BYTES: the message and its event's payload are stored as
# ASCII on the Windows-1252 database (docs/database-design-patterns.md, "Character set"), each character outside ASCII
# as a six-byte escape, and each must be at most this long.
MAX_STORED_BYTES = 4000
CLIENT_HEADERS = {"VCell-Client": "vcell-send-broadcast", "VCell-Client-Version": "1"}
TIMEOUT_SECONDS = 30


def message_errors(message):
    """The reasons the server would refuse this message (AnnouncementMapper.validate), empty if none.

    Python's len() counts code points, Java's String.length() UTF-16 units; count UTF-16 units to match."""
    if message is None or message.strip() == "":
        return ["the message is blank"]
    for ch in message:
        code = ord(ch)
        if (code < 0x20 or 0x7f <= code <= 0x9f) and ch not in "\t\n\r":
            return ["the message contains control character U+%04X (only tab and line breaks are allowed)" % code]
        if 0xd800 <= code <= 0xdfff:   # a lone surrogate, e.g. from bytes that are not UTF-8
            return ["the message is not valid UTF-8 text (unpaired surrogate U+%04X)" % code]
    units = len(message.encode("utf-16-le")) // 2
    if units > MAX_MESSAGE_CHARS:
        return ["the message is %d characters; at most %d are allowed" % (units, MAX_MESSAGE_CHARS)]
    stored = max(stored_length(message), len(json.dumps({"message": message}, ensure_ascii=True, separators=(",", ":"))))
    if stored > MAX_STORED_BYTES:
        return ["the message is %d bytes as stored; at most %d are allowed (each character outside ASCII takes 6, "
                "an emoji 12)" % (stored, MAX_STORED_BYTES)]
    return []


def stored_length(message):
    """The length of AsciiStoredText.encodeText(message): a backslash doubled, each UTF-16 unit above U+007F six."""
    return sum(2 if ch == "\\" else 6 * (len(ch.encode("utf-16-le")) // 2) if ord(ch) > 0x7f else 1 for ch in message)


def read_token(token_file):
    """The admin token from token_file or $VCELL_API_TOKEN, stripped; exits 2 if there is none."""
    if token_file:
        try:
            mode = os.stat(token_file).st_mode
            if mode & (stat.S_IRWXG | stat.S_IRWXO):
                print("warning: %s is readable by other users; chmod 600 it" % token_file, file=sys.stderr)
            with open(token_file, encoding="utf-8") as f:
                token = f.read().strip()
        except OSError as e:
            sys.exit("cannot read the token file: %s" % e.strerror)
        source = "the token file"
    else:
        token = os.environ.get(TOKEN_ENV, "").strip()
        source = "$" + TOKEN_ENV
    if not token:
        sys.exit("no admin token: set %s or pass --token-file (see tools/release/README.md, "
                 "\"Getting an admin token\")" % TOKEN_ENV)
    if token.lower().startswith("bearer "):
        token = token[len("bearer "):].strip()
    if any(c.isspace() for c in token):
        sys.exit("the token in %s contains whitespace; it should be the bare access token" % source)
    return token


def build_request(base_url, action, message=None, token=None):
    """(method, url, headers, body bytes or None) for one action."""
    base = base_url.rstrip("/")
    headers = dict(CLIENT_HEADERS)
    headers["Accept"] = "application/json, application/problem+json"
    body = None
    if action == "show":
        return "GET", base + PUBLIC_PATH, headers, None
    headers["Authorization"] = "Bearer " + token
    if action == "set":
        headers["Content-Type"] = "application/json"
        body = json.dumps({"message": message}, ensure_ascii=False).encode("utf-8")
        return "PUT", base + ADMIN_PATH, headers, body
    if action == "clear":
        return "DELETE", base + ADMIN_PATH, headers, None
    raise ValueError(action)


def describe(method, url, headers, body):
    """The request as text, with the token redacted."""
    lines = ["%s %s" % (method, url)]
    for name, value in headers.items():
        if name.lower() == "authorization":
            value = "Bearer <redacted>"
        lines.append("%s: %s" % (name, value))
    if body is not None:
        lines.append("")
        lines.append(body.decode("utf-8"))
    return "\n".join(lines)


def report_problem(status, raw):
    """Print a refused request's Problem (or raw body) to stderr, with a hint for the common causes."""
    text = raw.decode("utf-8", "replace")
    try:
        p = json.loads(text)
        print("HTTP %d %s: %s" % (status, p.get("type", ""), p.get("title", "")), file=sys.stderr)
        if p.get("detail"):
            print("  " + p["detail"], file=sys.stderr)
        for e in p.get("errors") or []:
            print("  %s: %s (%s)" % (e.get("field"), e.get("message"), e.get("code")), file=sys.stderr)
        if p.get("requestId"):
            print("  requestId %s" % p["requestId"], file=sys.stderr)
    except (ValueError, AttributeError):
        print("HTTP %d: %s" % (status, text[:500]), file=sys.stderr)
    hints = {
        401: "the token was refused: expired, for another site (its audience must be this site's URL), or opaque",
        403: "the login is not linked to a VCell account, or that account is not in the database's admins",
        404: "this server has no /api/v2 announcement (prod gets it with the master-line release)",
    }
    if status in hints:
        print("  hint: " + hints[status], file=sys.stderr)


def send(method, url, headers, body):
    """Send the request; returns (status, body bytes). Exits 1 if the server cannot be reached."""
    request = urllib.request.Request(url, data=body, method=method, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except (urllib.error.URLError, OSError) as e:
        sys.exit("cannot reach %s: %s" % (url, getattr(e, "reason", e)))


def main(argv=None):
    parser = argparse.ArgumentParser(description="Set, show or clear a site's /api/v2 announcement.")
    parser.add_argument("--base-url", required=True, help="the site, e.g. https://vcell-dev.cam.uchc.edu")
    parser.add_argument("--token-file", help="file holding the admin access token (else $%s)" % TOKEN_ENV)
    parser.add_argument("--dry-run", action="store_true", help="print the request (token redacted); send nothing")
    parser.add_argument("action", choices=["set", "show", "clear", "check"])
    parser.add_argument("message", nargs="?")
    args = parser.parse_args(argv)

    if args.action in ("set", "check"):
        if args.message is None:
            parser.error("%s needs the message text" % args.action)
        errors = message_errors(args.message)
        if errors:
            print("the server would refuse this announcement: " + "; ".join(errors), file=sys.stderr)
            return 2
        if args.action == "check":
            return 0
    elif args.message is not None:
        parser.error("%s takes no message" % args.action)

    token = None if args.action == "show" else read_token(args.token_file)
    method, url, headers, body = build_request(args.base_url, args.action, args.message, token)
    if args.dry_run:
        print("[dry run] v2 request:")
        print(describe(method, url, headers, body))
        return 0

    status, raw = send(method, url, headers, body)
    if args.action == "show" and status == 404:
        print("v2 announcement at %s: none" % args.base_url)
        return 0
    if status >= 400:
        report_problem(status, raw)
        return 1
    if args.action == "clear":
        print("v2 announcement at %s: cleared (HTTP %d)" % (args.base_url, status))
        return 0
    stored = json.loads(raw.decode("utf-8"))
    verb = "now" if args.action == "set" else "current"
    print("v2 announcement at %s, %s (updatedAt %s):" % (args.base_url, verb, stored.get("updatedAt")))
    print(stored.get("message"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
