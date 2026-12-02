/**
 * data.js against a stub server (docs/api-v2-hosted-viewer-design.md §7 item 4): the API origin guard, both
 * credential providers, every problem type the viewer branches on, Retry-After, the stride retry, 304s, and the
 * Arrow and JSON forms of the same field. The server is a real loopback HTTP server, so headers travel as they do
 * in the browser.
 */
import { after, before, beforeEach, describe, test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';

import {
  ACCEPT_ARRAYS, ARROW_STREAM, DataProblem, anonymous, bearerToken, createDataClient, credentialFor,
  datasetFromSearch, loopbackToken, parseRetryAfter, resolveApiOrigin,
} from '../../data.js';
import { fieldStream, int32TableStream, loadVendoredArrow } from './arrow-umd.mjs';

const Arrow = loadVendoredArrow();
const arrow = async () => Arrow;

let server;
let api;
let handler = () => {};
const requests = [];

before(async () => {
  server = createServer((req, res) => {
    requests.push({ method: req.method, url: req.url, headers: req.headers });
    handler(req, res);
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  api = `http://127.0.0.1:${server.address().port}`;
});

after(() => new Promise((resolve) => server.close(resolve)));

beforeEach(() => {
  requests.length = 0;
  handler = (req, res) => json(res, 500, { error: 'no handler' });
});

function json(res, status, body, headers = {}) {
  res.writeHead(status, { 'Content-Type': 'application/json', ...headers });
  res.end(JSON.stringify(body));
}

function problem(res, status, slug, extra = {}, headers = {}) {
  res.writeHead(status, { 'Content-Type': 'application/problem+json', ...headers });
  res.end(JSON.stringify({ type: slug === 'about:blank' ? slug : `/api/problems/${slug}`, title: slug, status, ...extra }));
}

/** No real waiting: record each pause the client takes. */
function recordingSleep() {
  const waits = [];
  const sleep = async (ms, signal) => {
    waits.push(ms);
    if (signal?.aborted) throw signal.reason;
  };
  return { waits, sleep };
}

const v2 = (extra = {}) => createDataClient({ api, sim: '42', job: 0, protocol: 'v2', arrow, ...extra });
const legacy = (extra = {}) => createDataClient({ api, sim: '42', job: 1, arrow, ...extra });

async function rejects(promise) {
  try {
    await promise;
  } catch (e) {
    return e;
  }
  assert.fail('expected the request to fail');
}

describe('where: the API origin', () => {
  const page = 'https://vcell.example.org';

  test("the page's own origin by default, or when named", () => {
    assert.equal(resolveApiOrigin(null, page), page);
    assert.equal(resolveApiOrigin(`${page}/some/path`, page), page);
  });

  test('an http loopback origin', () => {
    assert.equal(resolveApiOrigin('http://127.0.0.1:9124/x', page), 'http://127.0.0.1:9124');
    assert.equal(resolveApiOrigin('http://localhost:4400', page), 'http://localhost:4400');
    assert.equal(resolveApiOrigin('http://[::1]:9124', page), 'http://[::1]:9124');
  });

  test('anything else is refused, so a crafted link cannot aim the page (and its token) elsewhere', () => {
    assert.throws(() => resolveApiOrigin('https://evil.example.com', page), /own origin or an http URL on the loopback/);
    assert.throws(() => resolveApiOrigin('https://127.0.0.1:9124', page), /loopback/);
    assert.throws(() => resolveApiOrigin('http://10.0.0.1', page), /loopback/);
    assert.throws(() => resolveApiOrigin('not a url', page), /not a valid URL/);
  });

  test('the address names the dataset; `base` is the older name of `api`', () => {
    const d = datasetFromSearch('?sim=7&job=2&var=C&domain=cyt&time=1.5&title=My%20run&base=http://127.0.0.1:9', page);
    assert.deepEqual(d, { api: 'http://127.0.0.1:9', sim: '7', job: '2', variable: 'C', domain: 'cyt', time: '1.5', title: 'My run' });
    assert.equal(datasetFromSearch('?sim=7', page).job, '0');
    assert.equal(datasetFromSearch('?job=1', page), null);
  });
});

describe('who: credentials', () => {
  test('the loopback token is sent as a bearer token', async () => {
    handler = (req, res) => json(res, 200, { ok: true });
    await legacy({ credential: loopbackToken('t0k') }).info();
    assert.equal(requests[0].headers.authorization, 'Bearer t0k');
  });

  test('anonymous sends no credential', async () => {
    handler = (req, res) => json(res, 200, { ok: true });
    await legacy({ credential: anonymous }).info();
    assert.equal(requests[0].headers.authorization, undefined);
  });

  test('a bearer provider is asked on every request (a sign-in can refresh it)', async () => {
    handler = (req, res) => json(res, 200, { ok: true });
    let n = 0;
    const client = legacy({ credential: bearerToken(async () => `a${++n}`) });
    await client.info();
    await client.info();
    assert.deepEqual(requests.map((r) => r.headers.authorization), ['Bearer a1', 'Bearer a2']);
  });

  test('a loopback origin always gets the loopback provider; elsewhere, without a token, anonymous', () => {
    assert.equal(credentialFor('http://127.0.0.1:9124', null).kind, 'loopback');
    assert.equal(credentialFor('https://vcell.example.org', null).kind, 'anonymous');
  });

  test('the token goes only to the API origin it was issued for', async () => {
    handler = (req, res) => json(res, 200, { ok: true });
    const issued = { origin: api, token: 't0k' };
    await legacy({ credential: credentialFor(api, issued) }).info();
    assert.equal(requests[0].headers.authorization, 'Bearer t0k');
    // another loopback port, or the same port by another name: the loopback provider, without the token
    for (const other of ['http://127.0.0.1:9124', api.replace('127.0.0.1', 'localhost')]) {
      const c = credentialFor(other, issued);
      assert.equal(c.kind, 'loopback', other);
      assert.equal(await c.authorization(), null, other);
    }
    assert.equal(credentialFor('https://vcell.example.org', { origin: 'https://vcell.example.org', token: '' }).kind,
      'anonymous');
    assert.equal(credentialFor('https://vcell.example.org', issued).kind, 'anonymous');
    assert.equal(await credentialFor(api, { origin: api, token: null }).authorization(), null);
  });

  test('not-authenticated says what to do for each credential', async () => {
    handler = (req, res) => problem(res, 401, 'not-authenticated');
    const local = await rejects(legacy({ credential: loopbackToken(null) }).info());
    assert.equal(local.type, 'not-authenticated');
    assert.match(local.message, /requires the token VCell gives this page/);
    const remote = await rejects(v2({ credential: bearerToken(async () => null) }).info());
    assert.match(remote.message, /sign in/);
  });
});

describe('errors: problem types', () => {
  for (const [status, slug] of [[404, 'not-found'], [404, 'no-results'], [410, 'cursor-expired'],
    [412, 'precondition-failed'], [409, 'mesh-changed'], [413, 'too-large']]) {
    test(`${status} ${slug} is a DataProblem of that type, not retried`, async () => {
      handler = (req, res) => problem(res, status, slug, { detail: 'the detail' });
      const e = await rejects(v2().info());
      assert.ok(e instanceof DataProblem);
      assert.equal(e.type, slug);
      assert.equal(e.status, status);
      assert.equal(requests.length, 1);
    });
  }

  test('without a catalogue type, the status decides (410, 412, about:blank → unknown)', async () => {
    handler = (req, res) => { res.writeHead(410); res.end(); };
    assert.equal((await rejects(v2().info())).type, 'cursor-expired');
    handler = (req, res) => { res.writeHead(412); res.end(); };
    assert.equal((await rejects(v2().info())).type, 'precondition-failed');
    handler = (req, res) => problem(res, 406, 'about:blank');
    assert.equal((await rejects(v2().info())).type, 'unknown');
  });

  test('not-found: "not found or not shared with you", with sign-in offered when anonymous', async () => {
    handler = (req, res) => problem(res, 404, 'not-found');
    assert.match((await rejects(v2({ credential: anonymous }).info())).message, /not shared with you: sign in/);
    assert.match((await rejects(v2({ credential: bearerToken(async () => 't') }).info())).message,
      /not found, or not shared with you$/);
  });

  test('no-results says so', async () => {
    handler = (req, res) => problem(res, 404, 'no-results');
    assert.match((await rejects(v2().info())).message, /no results yet/);
  });

  test('validation-failed shows its errors[]', async () => {
    handler = (req, res) => problem(res, 400, 'validation-failed',
      { errors: [{ field: 'timeIndex', code: 'out-of-range', message: 'no time 99' }] });
    const e = await rejects(v2().fieldValues({ variable: 'C', timeIndex: 99 }));
    assert.equal(e.type, 'validation-failed');
    assert.deepEqual(e.errors, [{ field: 'timeIndex', code: 'out-of-range', message: 'no time 99' }]);
    assert.match(e.message, /timeIndex: no time 99/);
  });

  test('503 with Retry-After is retried once, after the server\'s pause', async () => {
    let n = 0;
    handler = (req, res) => (n++ === 0
      ? problem(res, 503, 'service-unavailable', {}, { 'Retry-After': '2' })
      : json(res, 200, { times: [0] }));
    const { waits, sleep } = recordingSleep();
    const r = await v2({ sleep }).info();
    assert.deepEqual(r.value, { times: [0] });
    assert.deepEqual(waits, [2000]);
    assert.equal(requests.length, 2);
  });

  test('503 twice: the second is reported, with its Retry-After', async () => {
    handler = (req, res) => problem(res, 503, 'service-unavailable', {}, { 'Retry-After': '3' });
    const { waits, sleep } = recordingSleep();
    const e = await rejects(v2({ sleep }).info());
    assert.equal(e.type, 'service-unavailable');
    assert.equal(e.retryAfterMs, 3000);
    assert.match(e.message, /busy/);
    assert.deepEqual(waits, [3000]);
    assert.equal(requests.length, 2);
  });

  test('429 too-many-requests is retried like 503', async () => {
    let n = 0;
    handler = (req, res) => (n++ === 0
      ? problem(res, 429, 'too-many-requests', {}, { 'Retry-After': '1' })
      : json(res, 200, {}));
    const { waits, sleep } = recordingSleep();
    await v2({ sleep }).info();
    assert.deepEqual(waits, [1000]);
  });

  test('a Retry-After longer than the viewer waits on its own is reported at once', async () => {
    handler = (req, res) => problem(res, 503, 'service-unavailable', {}, { 'Retry-After': '120' });
    const { waits, sleep } = recordingSleep();
    const e = await rejects(v2({ sleep }).info());
    assert.equal(e.retryAfterMs, 120000);
    assert.deepEqual(waits, []);
  });

  test('Retry-After as an HTTP date', () => {
    const now = Date.parse('2026-12-01T12:00:00Z');
    assert.equal(parseRetryAfter('Tue, 01 Dec 2026 12:00:05 GMT', now), 5000);
    assert.equal(parseRetryAfter('7', now), 7000);
    assert.equal(parseRetryAfter('soon', now), null);
    assert.equal(parseRetryAfter(null, now), null);
  });

  test('an abort ends the wait before a retry', async () => {
    handler = (req, res) => problem(res, 503, 'service-unavailable', {}, { 'Retry-After': '5' });
    const controller = new AbortController();
    const pending = v2().info({ signal: controller.signal });
    setTimeout(() => controller.abort(), 50);
    const e = await rejects(pending);
    assert.equal(e.name, 'AbortError');
    assert.equal(requests.length, 1);
  });
});

describe("compatibility: today's loopback routes", () => {
  test('the routes and their parameters are today\'s', async () => {
    handler = (req, res) => json(res, 200, {});
    const c = legacy();
    await c.info();
    await c.grid({ domain: 'cyt', time: 0.5 });
    await c.field({ domain: 'cyt', variable: 'C', time: 0.5 });
    await c.particles({ time: 1 });
    await c.timeSeries({ domain: 'cyt', variable: 'C', points: [[1, 2, 3], [4, 5, 6]], snap: 'nearest' });
    await c.stats({ variables: ['A', 'B'] });
    assert.deepEqual(requests.map((r) => r.url), [
      '/info?sim=42&job=1',
      '/grid?sim=42&job=1&domain=cyt&time=0.5',
      '/field?sim=42&job=1&domain=cyt&var=C&time=0.5',
      '/particles?sim=42&job=1&time=1',
      '/timeseries?sim=42&job=1&domain=cyt&var=C&points=1%2C2%2C3%3B4%2C5%2C6&snap=nearest',
      '/stats?sim=42&job=1&var=A%2CB',
    ]);
    // today's server answers no 304s, so nothing conditional is sent
    assert.ok(requests.every((r) => r.headers['if-none-match'] === undefined));
  });

  test('its {"error", "busy"} 503 is service-unavailable, retried once after the caller\'s pause', async () => {
    let n = 0;
    handler = (req, res) => (n++ === 0 ? json(res, 503, { error: 'busy', busy: true }) : json(res, 200, { series: [] }));
    const { waits, sleep } = recordingSleep();
    const r = await legacy({ sleep }).timeSeries({ domain: 'd', variable: 'v', points: [[0, 0, 0]] });
    assert.deepEqual(r, { series: [] });
    assert.deepEqual(waits, [2000]);
  });

  test('its "too many values" 400 is too-large with suggestedEvery: the kymograph takes the stride once', async () => {
    handler = (req, res) => (new URL(req.url, api).searchParams.get('tstep') === '3'
      ? json(res, 200, { times: [0, 3] })
      : json(res, 400, { error: 'too many values; use tstep=3', suggestedTstep: 3 }));
    const r = await legacy().kymograph({ domain: 'd', variable: 'v', vertices: [[0, 0], [1, 1]] });
    assert.deepEqual(r, { data: { times: [0, 3] }, tstep: 3, strided: true });
    assert.equal(requests.length, 2);
    assert.equal(new URL(requests[0].url, api).searchParams.get('path'), '0,0;1,1');
  });

  test('a second too-large after the stride is reported', async () => {
    handler = (req, res) => json(res, 400, { error: 'too many values', suggestedTstep: 7 });
    const e = await rejects(legacy().kymograph({ domain: 'd', variable: 'v', vertices: [[0, 0], [1, 1]] }));
    assert.equal(e.type, 'too-large');
    assert.equal(e.suggestedEvery, 7);
    assert.equal(requests.length, 2);
  });

  test('its 404 keeps the server\'s explanation', async () => {
    handler = (req, res) => json(res, 404, { error: 'simulation 42 (job 1) is not open in the client' });
    const e = await rejects(legacy().info());
    assert.equal(e.type, 'not-found');
    assert.equal(e.message, '/info failed: simulation 42 (job 1) is not open in the client');
  });
});

describe('caching: ETag and If-None-Match', () => {
  test('a 304 answers the cached value, without a body', async () => {
    handler = (req, res) => {
      if (req.headers['if-none-match'] === '"v1"') {
        res.writeHead(304, { ETag: '"v1"' });
        res.end();
      } else {
        json(res, 200, { times: [0, 1] }, { ETag: '"v1"', 'Cache-Control': 'private, no-cache' });
      }
    };
    const c = v2();
    const first = await c.info();
    const second = await c.info();
    assert.equal(first.notModified, false);
    assert.equal(second.notModified, true);
    assert.deepEqual(second.value, { times: [0, 1] });
    assert.equal(requests[1].headers['if-none-match'], '"v1"');
  });

  test('a changed resource replaces the cached one', async () => {
    let version = 1;
    handler = (req, res) => {
      const etag = `"v${version}"`;
      if (req.headers['if-none-match'] === etag) { res.writeHead(304, { ETag: etag }); res.end(); return; }
      json(res, 200, { times: Array.from({ length: version }, (_, i) => i) }, { ETag: etag });
    };
    const c = v2();
    await c.info();
    version = 2;
    const r = await c.info();
    assert.equal(r.notModified, false);
    assert.deepEqual(r.value.times, [0, 1]);
  });

  test('the cache is per representation (Accept) and per URL', async () => {
    handler = (req, res) => json(res, 200, { values: [1] }, { ETag: `"${req.url}"` });
    const c = v2();
    await c.fieldValues({ variable: 'A', timeIndex: 0 });
    await c.fieldValues({ variable: 'B', timeIndex: 0 });
    assert.ok(requests.every((r) => r.headers['if-none-match'] === undefined));
  });
});

describe('formats: Arrow and JSON', () => {
  const values = [1.5, null, NaN, Infinity, -Infinity, -0, 2e-300];
  const meta = { variable: 'C', kind: 'volume', domain: 'cyt', timeIndex: 3, time: 0.25, meshId: '0',
    subdomain: 'cyt', valuesVersion: 'abc' };

  test('arrays ask for Arrow first, JSON as the fallback', async () => {
    handler = (req, res) => json(res, 200, { values: [] });
    await v2().fieldValues({ variable: 'C', timeIndex: 0, subdomain: 'cyt' });
    assert.equal(requests[0].headers.accept, ACCEPT_ARRAYS);
    assert.equal(requests[0].url, '/api/v2/data/simulations/42/jobs/0/field-values?variable=C&timeIndex=0&subdomain=cyt');
  });

  test('the Arrow and the JSON form of the same field decode to the same values', async () => {
    const stream = fieldStream(Arrow, values, meta);
    handler = (req, res) => {
      res.writeHead(200, { 'Content-Type': ARROW_STREAM });
      res.end(Buffer.from(stream));
    };
    const fromArrow = await v2().fieldValues({ variable: 'C', timeIndex: 3 });
    handler = (req, res) => {
      // as a Java writer emits it: -0.0 survives in JSON text (JSON.stringify would drop the sign)
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ ...meta, values: [1.5, null, 'NaN', 'Infinity', '-Infinity', 0, 2e-300] })
        .replace(',0,2e-300]', ',-0.0,2e-300]'));
    };
    const fromJson = await v2().fieldValues({ variable: 'C', timeIndex: 3 });
    assert.deepEqual(fromArrow, fromJson);
    assert.equal(fromArrow.missingCount, 1);
    assert.equal(fromArrow.missing[1], 1);
    assert.ok(Number.isNaN(fromArrow.values[2]) && !fromArrow.missing[2], 'NaN is a value, not missing');
    assert.ok(Object.is(fromArrow.values[5], -0));
    assert.equal(fromArrow.timeIndex, 3);
    assert.equal(fromArrow.time, 0.25);
  });

  test('element tables, Arrow and JSON, as typed columns in element order', async () => {
    const cols = { inside: [3, 4, 5], outside: [9, 10, 11], region: [0, 0, 1] };
    handler = (req, res) => {
      res.writeHead(200, { 'Content-Type': ARROW_STREAM });
      res.end(Buffer.from(int32TableStream(Arrow, cols)));
    };
    const fromArrow = await v2().membraneElements('0');
    assert.equal(requests[0].url, '/api/v2/data/simulations/42/jobs/0/meshes/0/membrane-elements?columns=inside%2Coutside%2Cregion');
    handler = (req, res) => json(res, 200, cols);
    const fromJson = await v2().membraneElements('0');
    assert.deepEqual(fromArrow, fromJson);
    assert.ok(fromArrow.inside instanceof Int32Array);
  });
});
