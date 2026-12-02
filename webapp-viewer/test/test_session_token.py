"""The local viewer server requires a per-session token: the page reads it from the URL fragment and sends it."""


def test_the_page_sends_the_token_from_its_fragment(open_viewer):
    v = open_viewer('fv2d')  # rendered: /info, /grid and /field were answered
    sent = []
    v.page.on('request', lambda r: sent.append((r.url, r.headers.get('authorization'))))
    v.click()
    v.wait_probes(1)
    series = [auth for url, auth in sent if '/timeseries?' in url]
    assert series, 'a probe asks for its time series'
    assert all(auth and auth.startswith('Bearer ') for auth in series), series


def test_without_the_token_the_page_says_how_to_open_it(browser, fixture_server):
    dataset = fixture_server['datasets']['fv2d']
    page = browser.new_page()
    try:
        page.goto(f"http://127.0.0.1:{fixture_server['port']}/?sim={dataset['sim']}&job={dataset['job']}")
        page.wait_for_function("document.getElementById('status').classList.contains('err')", timeout=120000)
        assert 'requires the token' in page.inner_text('#status')
    finally:
        page.close()
