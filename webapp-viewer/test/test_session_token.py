"""
The local viewer server requires a per-session token: the page reads it once from the URL fragment, keeps it in the
tab's sessionStorage, takes it out of the address bar, and sends it as `Authorization: Bearer` on every data request.
"""

TOKEN_KEY = 'vcell.fieldViewer.token'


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
    assert v.page.evaluate(f'sessionStorage.getItem({TOKEN_KEY!r})') == token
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
