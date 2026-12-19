#!/usr/bin/env python3
"""Tests of send-broadcast.sh and announcement_v2.py against a stub server and a fake kubectl; no real site.

    python3 -m unittest tools/release/test_send_broadcast.py      (from the repository root; needs bash)
"""
import json
import os
import stat
import subprocess
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "send-broadcast.sh")
TOKEN = "eyJhbGciOiJSUzI1NiJ9.test-admin-token.sig"

FAKE_KUBECTL = """#!/usr/bin/env bash
# records each call (args, then stdin for exec) in $KUBECTL_LOG
{ printf 'ARGS'; printf ' %q' "$@"; printf '\\n'; } >> "$KUBECTL_LOG"
case " $* " in
  *" get pods "*) echo pod/api-1; echo pod/activemqint-abc-1 ;;
  *" exec "*) cat > /dev/null; echo CONNECTED; echo RECEIPT; echo RECEIPT ;;
esac
"""


class StubServer(ThreadingHTTPServer):
    """Answers like vcell-rest's announcement endpoints; admin only for TOKEN."""

    def __init__(self):
        super().__init__(("127.0.0.1", 0), StubHandler)
        self.requests = []
        self.announcement = None


class StubHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _record(self):
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else b""
        self.server.requests.append({"method": self.command, "path": self.path,
                                     "headers": self.headers, "body": body})
        return body

    def _send(self, status, obj=None, media="application/json"):
        raw = b"" if obj is None else json.dumps(obj).encode()
        self.send_response(status)
        if obj is not None:
            self.send_header("Content-Type", media)
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _problem(self, status, kind):
        self._send(status, {"type": kind, "title": kind, "status": status, "detail": "stub " + kind},
                   "application/problem+json")

    def _admin(self):
        auth = self.headers.get("Authorization")
        if auth is None:
            self._problem(401, "not-authenticated")
            return False
        if auth != "Bearer " + TOKEN:
            self._problem(403, "forbidden")
            return False
        return True

    def do_GET(self):
        self._record()
        if self.path != "/api/v2/announcement":
            return self._problem(404, "not-found")
        if self.server.announcement is None:
            return self._problem(404, "not-found")
        self._send(200, {"message": self.server.announcement, "updatedAt": "2026-12-11T15:00:00Z"})

    def do_PUT(self):
        body = self._record()
        if self.path != "/api/v2/admin/announcement":
            return self._problem(404, "not-found")
        if self._admin():
            self.server.announcement = json.loads(body)["message"]
            self._send(200, {"message": self.server.announcement, "updatedAt": "2026-12-11T15:00:00Z"})

    def do_DELETE(self):
        self._record()
        if self.path != "/api/v2/admin/announcement":
            return self._problem(404, "not-found")
        if self._admin():
            self.server.announcement = None
            self._send(204)


class SendBroadcastTest(unittest.TestCase):

    def setUp(self):
        self.server = StubServer()
        self.url = "http://127.0.0.1:%d" % self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.tmp = tempfile.TemporaryDirectory()
        bindir = os.path.join(self.tmp.name, "bin")
        os.mkdir(bindir)
        kubectl = os.path.join(bindir, "kubectl")
        with open(kubectl, "w") as f:
            f.write(FAKE_KUBECTL)
        os.chmod(kubectl, 0o755)
        self.kubectl_log = os.path.join(self.tmp.name, "kubectl.log")
        self.env = {k: v for k, v in os.environ.items() if k != "VCELL_API_TOKEN"}
        self.env.update(PATH=bindir + os.pathsep + os.environ["PATH"], KUBECTL_LOG=self.kubectl_log,
                        KUBECONFIG=os.path.join(self.tmp.name, "kubeconfig"))

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.tmp.cleanup()

    def run_script(self, *args, token=None):
        env = dict(self.env)
        if token is not None:
            env["VCELL_API_TOKEN"] = token
        return subprocess.run(["bash", SCRIPT, *args], env=env, capture_output=True, text=True, timeout=60)

    def kubectl_calls(self):
        if not os.path.exists(self.kubectl_log):
            return []
        with open(self.kubectl_log) as f:
            return f.read().splitlines()

    def token_file(self, mode=0o600):
        path = os.path.join(self.tmp.name, "token")
        with open(path, "w") as f:
            f.write(TOKEN + "\n")
        os.chmod(path, mode)
        return path

    # --- the v2 path -------------------------------------------------------------------------------------------

    def test_v2_set_sends_put_with_bearer_token_and_json_message(self):
        text = 'VCell 8.3 arrives Jan 5 - "update" \\ now\nhttps://vcell.org'
        r = self.run_script("--to", "v2", "--base-url", self.url, "dev", text, token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        [req] = self.server.requests
        self.assertEqual(req["method"], "PUT")
        self.assertEqual(req["path"], "/api/v2/admin/announcement")
        self.assertEqual(req["headers"]["Authorization"], "Bearer " + TOKEN)
        self.assertEqual(req["headers"]["Content-Type"], "application/json")
        self.assertEqual(req["headers"]["VCell-Client"], "vcell-send-broadcast")
        self.assertEqual(json.loads(req["body"]), {"message": text})
        self.assertIn("updatedAt 2026-12-11T15:00:00Z", r.stdout)
        self.assertEqual(self.kubectl_calls(), [], "v2 alone must not touch the legacy path")
        self.assertNotIn(TOKEN, r.stdout + r.stderr)

    def test_v2_token_from_file_and_bearer_prefix_tolerated(self):
        path = os.path.join(self.tmp.name, "tok")
        with open(path, "w") as f:
            f.write("Bearer " + TOKEN)
        os.chmod(path, 0o600)
        r = self.run_script("--to", "v2", "--base-url", self.url, "--token-file", path, "stage", "hello")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(self.server.requests[0]["headers"]["Authorization"], "Bearer " + TOKEN)
        self.assertNotIn("readable by other users", r.stderr)

    def test_v2_token_file_readable_by_others_warns(self):
        r = self.run_script("--to", "v2", "--base-url", self.url, "--token-file", self.token_file(0o644), "dev", "x")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("readable by other users", r.stderr)

    def test_v2_clear_sends_delete(self):
        self.server.announcement = "old"
        r = self.run_script("--to", "v2", "--base-url", self.url, "dev", "clear", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        [req] = self.server.requests
        self.assertEqual((req["method"], req["path"], req["body"]), ("DELETE", "/api/v2/admin/announcement", b""))
        self.assertIsNone(self.server.announcement)
        self.assertIn("cleared", r.stdout)

    def test_v2_show_is_anonymous(self):
        self.server.announcement = "the notice"
        r = self.run_script("--to", "v2", "--base-url", self.url, "dev", "show", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        [req] = self.server.requests
        self.assertEqual((req["method"], req["path"]), ("GET", "/api/v2/announcement"))
        self.assertNotIn("Authorization", req["headers"])
        self.assertIn("the notice", r.stdout)

    def test_v2_show_none(self):
        r = self.run_script("--to", "v2", "--base-url", self.url, "dev", "show")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("none", r.stdout)

    def test_show_needs_v2(self):
        r = self.run_script("--to", "legacy", "dev", "show")
        self.assertEqual(r.returncode, 2)
        self.assertEqual(self.server.requests, [])

    def test_v2_without_token_refuses_before_any_request(self):
        r = self.run_script("--to", "both", "--confirm-prod", "--base-url", self.url, "prod", "hello")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("VCELL_API_TOKEN", r.stderr)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(self.kubectl_calls(), [])

    def test_v2_refused_token_reports_problem_and_skips_legacy(self):
        r = self.run_script("--to", "both", "--confirm-prod", "--base-url", self.url, "prod", "hello", token="not-an-admin")
        self.assertEqual(r.returncode, 1)
        self.assertIn("HTTP 403 forbidden", r.stderr)
        self.assertIn("hint:", r.stderr)
        self.assertNotIn("not-an-admin", r.stdout + r.stderr)
        self.assertEqual(self.kubectl_calls(), [], "a refused v2 request must not leave the legacy broadcast sent")

    def test_invalid_messages_refused_locally(self):
        # "→" * 700 is within 1,000 characters but 4,200 bytes as stored (ASCII-escaped on the Windows-1252 database)
        for text in ["   ", "x" * 1001, "bell\x07", "\U0001F600" * 501, "\u2192" * 700]:
            with self.subTest(text=text[:10]):
                r = self.run_script("--to", "both", "--confirm-prod", "--base-url", self.url, "prod", text, token=TOKEN)
                self.assertEqual(r.returncode, 2, r.stderr)
                self.assertIn("would refuse", r.stderr)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(self.kubectl_calls(), [])

    def test_longest_message_accepted(self):
        # 1,000 ASCII characters; 332 emoji are 3,984 bytes as stored, 3,998 in the event's payload
        for text in ["x" * 1000, "\U0001F600" * 332]:
            with self.subTest(text=text[:10]):
                r = self.run_script("--to", "v2", "--base-url", self.url, "dev", text, token=TOKEN)
                self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(len(self.server.requests), 2)
        r = self.run_script("--to", "v2", "--base-url", self.url, "dev", "\U0001F600" * 333, token=TOKEN)
        self.assertEqual(r.returncode, 2, "4,010 bytes in the payload: " + r.stderr)

    def test_site_url_used_without_base_url(self):
        for site, url in [("dev", "https://vcell-dev.cam.uchc.edu"), ("stage", "https://vcell-stage.cam.uchc.edu"),
                          ("prod", "https://vcell.cam.uchc.edu")]:
            with self.subTest(site=site):
                r = self.run_script("--to", "v2", "--dry-run", site, "hello", token=TOKEN)
                self.assertEqual(r.returncode, 0, r.stderr)
                self.assertIn("PUT %s/api/v2/admin/announcement" % url, r.stdout)

    # --- both paths ---------------------------------------------------------------------------------------------

    def test_both_sends_v2_then_legacy(self):
        r = self.run_script("--to", "both", "--confirm-prod", "--base-url", self.url, "prod", "hello all", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("WARNING", r.stderr, "prod's legacy leg warns that it stops reaching anyone at the cutover")
        self.assertEqual([q["method"] for q in self.server.requests], ["PUT"])
        calls = self.kubectl_calls()
        self.assertEqual(calls[0], "ARGS -n prod get pods -o name")
        self.assertTrue(calls[1].startswith("ARGS -n prod exec -i activemqint-abc-1 -- python - "), calls[1])
        self.assertIn("hello\\ all", calls[1])
        self.assertLess(r.stdout.index("v2 announcement"), r.stdout.index("legacy broadcast"))

    def test_both_clear(self):
        r = self.run_script("--to", "both", "--confirm-prod", "--base-url", self.url, "prod", "clear", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual([q["method"] for q in self.server.requests], ["DELETE"])
        self.assertIn(" clear", self.kubectl_calls()[1])

    def test_default_is_v2(self):
        r = self.run_script("--base-url", self.url, "dev", "hello", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual([q["method"] for q in self.server.requests], ["PUT"])
        self.assertEqual(self.kubectl_calls(), [], "the default must not touch the legacy path")

    def test_legacy_is_refused_on_master_line_sites(self):
        for to in ["legacy", "both"]:
            for site in ["dev", "stage"]:
                for extra in [(), ("--dry-run",)]:
                    with self.subTest(to=to, site=site, extra=extra):
                        r = self.run_script("--to", to, *extra, "--base-url", self.url, site, "hello", token=TOKEN)
                        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
                        self.assertIn("master line", r.stderr)
        self.assertEqual(self.server.requests, [], "refused before the v2 leg too")
        self.assertEqual(self.kubectl_calls(), [])

    def test_legacy_alone_on_prod_warns_and_sends(self):
        r = self.run_script("--to", "legacy", "--confirm-prod", "prod", "hello", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("WARNING", r.stderr)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(len(self.kubectl_calls()), 2)

    # --- dry run, prod guard, arguments -------------------------------------------------------------------------

    def test_dry_run_redacts_token_and_sends_nothing(self):
        r = self.run_script("--to", "both", "--dry-run", "--base-url", self.url, "prod", "hello", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("Authorization: Bearer <redacted>", r.stdout)
        self.assertIn('{"message": "hello"}', r.stdout)
        self.assertIn("[dry run] legacy broadcast", r.stdout)
        self.assertNotIn(TOKEN, r.stdout + r.stderr)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(self.kubectl_calls(), [])

    def test_prod_needs_confirm(self):
        r = self.run_script("--to", "both", "--base-url", self.url, "prod", "hello", token=TOKEN)
        self.assertEqual(r.returncode, 2)
        self.assertIn("--confirm-prod", r.stderr)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(self.kubectl_calls(), [])
        r = self.run_script("--to", "both", "--confirm-prod", "--base-url", self.url, "prod", "hello", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertTrue(self.kubectl_calls()[0].startswith("ARGS -n prod "))

    def test_a_site_url_must_be_the_named_sites_and_prod_url_needs_confirm(self):
        # Every case here must be refused before any request. HTTPS goes to a closed local port, so even a broken guard
        # never reaches a real site; with it, nothing is attempted at all.
        self.env.update(https_proxy="http://127.0.0.1:9", HTTPS_PROXY="http://127.0.0.1:9", no_proxy="", NO_PROXY="")
        prod_urls = ["https://vcell.cam.uchc.edu", "https://VCELL.cam.uchc.edu.", "https://vcell.cam.uchc.edu:443/x",
                     "https://user@vcell.cam.uchc.edu", "https://vcellapi.cam.uchc.edu"]
        for to in ["v2", "both"]:
            for site in ["dev", "stage"]:
                for url in prod_urls + ["https://vcell-%s.cam.uchc.edu" % ("stage" if site == "dev" else "dev")]:
                    with self.subTest(to=to, site=site, url=url):
                        r = self.run_script("--to", to, "--base-url", url, site, "hello", token=TOKEN)
                        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
                        self.assertIn("refusing", r.stderr)
                        r = self.run_script("--to", to, "--confirm-prod", "--base-url", url, site, "hello", token=TOKEN)
                        self.assertEqual(r.returncode, 2, "--confirm-prod does not make a mismatch right: " + r.stderr)
            for url in prod_urls:
                with self.subTest(to=to, site="prod", url=url):
                    r = self.run_script("--to", to, "--base-url", url, "prod", "hello", token=TOKEN)
                    self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
                    self.assertIn("--confirm-prod", r.stderr)
        # a host that is not plain is refused for every site: urllib would decode %2E (and IDNA-normalise a
        # full-width letter) into prod's host
        for url in ["https://vcell%2Ecam.uchc.edu", "https://\uff56cell.cam.uchc.edu", "https://vcell\u3002cam.uchc.edu",
                    "https://vcell.cam.uchc.edu%2e", "https://", "https://[::1%25x]"]:
            for site in ["dev", "prod"]:
                with self.subTest(url=url, site=site):
                    r = self.run_script("--to", "v2", "--confirm-prod", "--base-url", url, site, "hello", token=TOKEN)
                    self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
                    self.assertIn("must be plain", r.stderr)
        # also for clear, and for the read-only show
        for text in ["clear", "show"]:
            r = self.run_script("--to", "v2", "--base-url", "https://vcell.cam.uchc.edu", "dev", text, token=TOKEN)
            self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(self.kubectl_calls(), [])
        # a site's own URL, and any other host (a local server, a stub), are unaffected
        r = self.run_script("--to", "v2", "--dry-run", "--base-url", "https://vcell-dev.cam.uchc.edu/", "dev", "hi", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        r = self.run_script("--to", "v2", "--base-url", self.url, "stage", "hi", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)
        r = self.run_script("--to", "v2", "--dry-run", "--base-url", "http://[::1]:9000", "dev", "hi", token=TOKEN)
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_bad_arguments(self):
        for args in [("--to", "jms", "dev", "x"), ("qa", "x"), ("dev",), ("--bogus", "dev", "x"), ()]:
            with self.subTest(args=args):
                r = self.run_script(*args, token=TOKEN)
                self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(self.kubectl_calls(), [])


if __name__ == "__main__":
    unittest.main()
