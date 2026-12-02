"""
The local viewer server requires a per-session token: the page reads it once from the URL fragment, keeps it in the
tab's sessionStorage under the API origin it was issued for, takes it out of the address bar, and sends it as
`Authorization: Bearer` on every data request to that origin, and to no other.
"""
import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest


def token_key(port):
    """Where the page keeps the token issued for the API origin http://127.0.0.1:<port>."""
    return f'vcell.fieldViewer.token@http://127.0.0.1:{port}'


def status(page):
    return page.inner_text('#status')


def test_the_page_sends_the_token_from_its_fragment(open_viewer):
    v = open_viewer('fv2d')  # rendered: /info, /grid and /field were answered
    sent = []
    v.page.on('request', lambda r: sent.append((r.url, r.headers.get('authorization'))))
    v.click()
    v.wait_probes(1)
    series = [auth for url, auth in sent if '/timeseries?' in url]
    assert series, 'a probe asks for its time series'
    assert all(auth and auth.startswith('Bearer ') for auth in series), series


def test_the_token_leaves_the_address_bar_and_a_reload_still_works(open_viewer, fixture_server):
    v = open_viewer('fv2d')
    token = fixture_server['token']
    assert 'token' not in v.page.url and token not in v.page.url, v.page.url
    assert v.page.evaluate('location.hash') == ''
    assert v.page.evaluate(f"sessionStorage.getItem({token_key(fixture_server['port'])!r})") == token
    v.page.reload()
    v.page.wait_for_function(
        "document.getElementById('status').textContent.includes('rendered')"
        " || document.getElementById('status').classList.contains('err')", timeout=120000)
    assert 'rendered' in status(v.page), status(v.page)
    assert token not in v.page.url


def test_without_the_token_the_page_says_how_to_open_it(browser, fixture_server):
    dataset = fixture_server['datasets']['fv2d']
    page = browser.new_page()
    try:
        page.goto(f"http://127.0.0.1:{fixture_server['port']}/?sim={dataset['sim']}&job={dataset['job']}")
        page.wait_for_function("document.getElementById('status').classList.contains('err')", timeout=120000)
        assert 'requires the token' in status(page)
    finally:
        page.close()


def test_the_unsupported_browser_notice_shows_the_address_without_the_token(browser, fixture_server):
    dataset = fixture_server['datasets']['fv2d']
    token = fixture_server['token']
    page = browser.new_page()
    try:
        # as a browser without JSPI
        page.add_init_script('WebAssembly.Suspending = undefined;')
        address = f"http://127.0.0.1:{fixture_server['port']}/?sim={dataset['sim']}&job={dataset['job']}"
        page.goto(f'{address}#token={token}')
        page.wait_for_function("document.getElementById('status').classList.contains('err')", timeout=120000)
        notice = page.inner_text('.notice')
        assert "can't run the field viewer" in notice, notice
        assert address in notice, notice
        assert token not in notice and token not in status(page)
        assert token not in page.url
    finally:
        page.close()


@pytest.fixture
def other_server():
    """Another loopback server, on its own port, that records every request and refuses it as the viewer server would
    without the token. It allows any origin and the Authorization header, so the browser would deliver a token to it:
    the page must not send one."""
    seen = []

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def _cors(self):
            self.send_header('Access-Control-Allow-Origin', self.headers.get('Origin') or '*')
            self.send_header('Access-Control-Allow-Headers', 'Authorization, If-None-Match')
            self.send_header('Access-Control-Allow-Methods', 'GET, OPTIONS')

        def do_OPTIONS(self):
            seen.append(('OPTIONS', self.path, self.headers.get('Authorization')))
            self.send_response(204)
            self._cors()
            self.end_headers()

        def do_GET(self):
            seen.append(('GET', self.path, self.headers.get('Authorization')))
            body = json.dumps({'error': 'the local viewer server requires the token it gave the viewer page'}).encode()
            self.send_response(401)
            self._cors()
            self.send_header('WWW-Authenticate', 'Bearer')
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    yield {'port': server.server_address[1], 'seen': seen}
    server.shutdown()
    server.server_close()


def wait_settled(page):
    page.wait_for_function(
        "document.getElementById('status').textContent.includes('rendered')"
        " || document.getElementById('status').classList.contains('err')", timeout=120000)


def test_a_same_tab_address_naming_another_loopback_port_gets_no_token(open_viewer, fixture_server, other_server):
    v = open_viewer('fv2d')  # the token arrived for the viewer server's origin, and was used there
    page, token, dataset = v.page, fixture_server['token'], fixture_server['datasets']['fv2d']
    sent = []
    page.on('request', lambda r: sent.append((r.url, r.headers.get('authorization'))))
    # the same tab, sent to an address whose data origin is another loopback port (no fragment: nothing new given)
    other = f"http://127.0.0.1:{other_server['port']}"
    page.goto(f"http://127.0.0.1:{fixture_server['port']}/?sim={dataset['sim']}&job={dataset['job']}&api={other}")
    wait_settled(page)
    gets = [s for s in other_server['seen'] if s[0] == 'GET']
    assert gets, f"the page asked the other port for the dataset: {other_server['seen']}"
    assert all(auth is None for _, _, auth in other_server['seen']), other_server['seen']
    to_other = [auth for url, auth in sent if url.startswith(other)]
    assert to_other and all(auth is None for auth in to_other), sent
    assert all(token not in (auth or '') for _, auth in sent)
    assert 'requires the token' in status(page), status(page)
    # the token stays with its own origin: back to the viewer server's address, without a fragment, it renders
    page.goto(f"http://127.0.0.1:{fixture_server['port']}/?sim={dataset['sim']}&job={dataset['job']}")
    wait_settled(page)
    assert 'rendered' in status(page), status(page)


def test_a_token_given_for_another_origin_is_not_sent_to_this_one(browser, fixture_server, other_server):
    dataset = fixture_server['datasets']['fv2d']
    other = f"http://127.0.0.1:{other_server['port']}"
    page = browser.new_page()
    try:
        sent = []
        page.on('request', lambda r: sent.append((r.url, r.headers.get('authorization'))))
        # a token handed over with an address whose data origin is the other port belongs to that port
        page.goto(f"http://127.0.0.1:{fixture_server['port']}/?sim={dataset['sim']}&job={dataset['job']}&api={other}"
                  '#token=given-for-the-other-port')
        wait_settled(page)
        gets = [auth for method, path, auth in other_server['seen'] if method == 'GET' and path.startswith('/info?')]
        assert gets == ['Bearer given-for-the-other-port'] * len(gets) and gets, other_server['seen']
        assert page.evaluate(f"sessionStorage.getItem({token_key(other_server['port'])!r})") \
            == 'given-for-the-other-port'
        assert page.evaluate(f"sessionStorage.getItem({token_key(fixture_server['port'])!r})") is None
        # then this server's own address in the same tab: no token for it, so none is sent
        sent.clear()
        page.goto(f"http://127.0.0.1:{fixture_server['port']}/?sim={dataset['sim']}&job={dataset['job']}")
        wait_settled(page)
        assert 'requires the token' in status(page), status(page)
        data = [auth for url, auth in sent if '/info?' in url]
        assert data and all(auth is None for auth in data), sent
    finally:
        page.close()
