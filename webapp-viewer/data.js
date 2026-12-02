/**
 * The field viewer's data layer (docs/api-v2-hosted-viewer-design.md §5): every request the viewer makes goes
 * through here, and the rest of the page asks for typed results and never builds a URL.
 *
 * - **Where:** an API origin (`api`, default the page's own; also an `http:` loopback origin), plus the dataset
 *   (`sim`, `job`).
 * - **Who:** a credential provider. Locally the loopback server's per-start token (HV-8); remotely a bearer
 *   token from the hosted page's sign-in (HV-11, a later step: {@link bearerToken} is its hook), or none.
 * - **Formats:** Arrow IPC streams for arrays, JSON for everything else (HV-13, FM-1). The Arrow reader is the
 *   vendored `apache-arrow` package, loaded only when an Arrow response first arrives.
 * - **Caching:** `ETag` / `If-None-Match` revalidation with a small LRU of decoded results, so a `304` costs no
 *   decode (v2 resources carry `Cache-Control: private, no-cache`, DM-13).
 * - **Errors:** RFC 9457 problems mapped to a {@link DataProblem} the viewer branches on by `type`; `503` and
 *   `429` are retried once after `Retry-After`.
 *
 * Two route sets speak through the same transport. `legacy` is the desktop's loopback server as it is today
 * (`/info`, `/grid`, `/field`, …): its `{"error": …}` bodies are mapped onto the same problem types, so the viewer
 * already branches as it will on v2. `v2` is the `/api/v2/data/…` resources the viewer moves to in step V2, once
 * the local server serves them (step L2). The legacy set goes when the old routes do (HV-9).
 *
 * No DOM access except {@link loadArrow}'s script tag, so the module runs under Node for its unit tests.
 */

export const ARROW_STREAM = 'application/vnd.apache.arrow.stream';
export const PROBLEM_JSON = 'application/problem+json';
/** Arrays: Arrow first, JSON as the fallback the server may answer under its cap (FM-2). */
export const ACCEPT_ARRAYS = `${ARROW_STREAM}, application/json;q=0.5`;
export const ACCEPT_JSON = 'application/json';

/** The catalogue's relative type URIs (api-style-guide §9.1): `/api/problems/<slug>`. */
const PROBLEM_PREFIX = '/api/problems/';

/**
 * The problem type for a status when the body names none (a legacy `{"error": …}`, `about:blank`, or no body):
 * the catalogue's type for that status where there is one (style §9.3), else `unknown`.
 */
const TYPE_BY_STATUS = {
  400: 'bad-request',
  401: 'not-authenticated',
  403: 'forbidden',
  404: 'not-found',
  410: 'cursor-expired',
  412: 'precondition-failed',
  413: 'too-large',
  429: 'too-many-requests',
  500: 'internal-error',
  503: 'service-unavailable',
};

/** Problem types worth one retry after `Retry-After`: capacity, not a fault (style §9.2, design §4.2). */
const RETRYABLE = new Set(['service-unavailable', 'too-many-requests']);

/** The longest `Retry-After` the viewer waits on its own; past it the error is shown instead. */
const MAX_RETRY_WAIT_MS = 30_000;

/**
 * A failed request, as the viewer branches on it: `type` is the problem slug (`not-found`, `no-results`,
 * `not-authenticated`, `service-unavailable`, `too-many-requests`, `too-large`, `validation-failed`,
 * `mesh-changed`, …, or `unknown`), `status` the HTTP status, `retryAfterMs` the server's `Retry-After`, and
 * `suggestedEvery` the stride a `too-large` series suggests. `errors` carries a validation failure's fields.
 */
export class DataProblem extends Error {
  constructor({ type, typeUri = null, status, title = '', detail = '', retryAfterMs = null, errors = [],
    suggestedEvery = null, extensions = {}, url = '' }, message) {
    super(message);
    this.name = 'DataProblem';
    this.type = type;
    this.typeUri = typeUri;
    this.status = status;
    this.title = title;
    this.detail = detail;
    this.retryAfterMs = retryAfterMs;
    this.errors = errors;
    this.suggestedEvery = suggestedEvery;
    this.extensions = extensions;
    this.url = url;
  }
}

// ---------------------------------------------------------------------------
// where: the API origin and the dataset
// ---------------------------------------------------------------------------

const LOOPBACK_HOSTS = new Set(['127.0.0.1', 'localhost', '[::1]']);

export const isLoopbackOrigin = (origin) => {
  try {
    const u = new URL(origin);
    return u.protocol === 'http:' && LOOPBACK_HOSTS.has(u.hostname);
  } catch {
    return false;
  }
};

/**
 * The origin data requests go to: the page's own unless the page was given one, and then only the page's own
 * origin or an `http:` loopback one, so a crafted link cannot turn the page into a fetcher for an arbitrary host
 * (or send a token there).
 */
export function resolveApiOrigin(requested, pageOrigin) {
  if (requested == null || requested === '') return pageOrigin;
  let parsed;
  try {
    parsed = new URL(requested);
  } catch {
    throw new Error(`'api' is not a valid URL: ${requested}`);
  }
  if (parsed.origin === pageOrigin || isLoopbackOrigin(parsed.origin)) return parsed.origin;
  throw new Error(`'api' must be this page's own origin or an http URL on the loopback interface, got ${parsed.origin}`);
}

/**
 * What the page's address names: `?sim=<key>&job=<n>`, optionally `var`, `domain`, `time` for the first view,
 * `title` for the run's name (HV-15), and `api` (or its older name `base`) for the data origin. Null with no `sim`.
 */
export function datasetFromSearch(search, pageOrigin) {
  const p = new URLSearchParams(search);
  const sim = p.get('sim');
  if (!sim) return null;
  return {
    api: resolveApiOrigin(p.get('api') ?? p.get('base'), pageOrigin),
    sim,
    job: p.get('job') ?? '0',
    variable: p.get('var'),
    domain: p.get('domain'),
    time: p.get('time'),
    title: p.get('title'),
  };
}

// ---------------------------------------------------------------------------
// who: credential providers
// ---------------------------------------------------------------------------

/** No credential: an anonymous read (DM-22). */
export const anonymous = Object.freeze({ kind: 'anonymous', authorization: async () => null });

/** The loopback server's per-start token (HV-8), from the page's fragment. Null when the page was given none. */
export function loopbackToken(token) {
  return Object.freeze({
    kind: 'loopback',
    authorization: async () => (token ? `Bearer ${token}` : null),
  });
}

/**
 * A bearer token from a sign-in, for the hosted viewer (HV-11). `getAccessToken` answers the current token or
 * null (anonymous); `signIn`, when given, is what the page offers on `not-authenticated` or an anonymous
 * `not-found`. The Auth0 wiring itself is step R3.
 */
export function bearerToken(getAccessToken, { signIn = null } = {}) {
  return Object.freeze({
    kind: 'bearer',
    signIn,
    authorization: async () => {
      const t = await getAccessToken();
      return t ? `Bearer ${t}` : null;
    },
  });
}

/**
 * The credential the page uses for `apiOrigin`. `issued` is the loopback server's token together with the API origin
 * it was issued for, `{ origin, token }` (null when the page has none), and the token goes only to that origin: an
 * address naming another loopback port gets no token. Any loopback origin still gets the loopback provider, so a
 * refusal says how to get the token; elsewhere anonymous until sign-in exists.
 */
export function credentialFor(apiOrigin, issued) {
  if (issued?.token && issued.origin === apiOrigin) return loopbackToken(issued.token);
  return isLoopbackOrigin(apiOrigin) ? loopbackToken(null) : anonymous;
}

// ---------------------------------------------------------------------------
// formats: Arrow
// ---------------------------------------------------------------------------

/** The vendored reader, beside this module (README, "Vendored code"). */
export const ARROW_SCRIPT = 'vendor/apache-arrow-21.2.0.esnext.min.js';

let arrowLoading = null;

/**
 * The `apache-arrow` namespace: the vendored UMD bundle, added as a script the first time an Arrow response
 * arrives (≈ 48 KB gzipped; nothing loads it while the viewer reads only JSON).
 */
export function loadArrow() {
  if (globalThis.Arrow?.tableFromIPC) return Promise.resolve(globalThis.Arrow);
  if (!arrowLoading) {
    arrowLoading = new Promise((resolve, reject) => {
      if (typeof document === 'undefined') {
        reject(new Error('no Arrow reader: pass one to createDataClient({ arrow })'));
        return;
      }
      const script = document.createElement('script');
      script.src = new URL(`./${ARROW_SCRIPT}`, import.meta.url).href;
      script.onload = () => (globalThis.Arrow?.tableFromIPC ? resolve(globalThis.Arrow)
        : reject(new Error(`${ARROW_SCRIPT} loaded but defined no Arrow reader`)));
      script.onerror = () => reject(new Error(`could not load the Arrow reader (${ARROW_SCRIPT})`));
      document.head.append(script);
    }).catch((e) => {
      arrowLoading = null; // let a later response try again
      throw e;
    });
  }
  return arrowLoading;
}

/** `vcell.timeIndex` → `timeIndex`: the schema's `vcell.*` metadata (FM-1) as plain strings. */
function vcellMetadata(map) {
  const out = {};
  for (const [k, v] of map ?? []) {
    if (k.startsWith('vcell.')) out[k.slice('vcell.'.length)] = v;
  }
  return out;
}

/**
 * One Arrow IPC stream as columns: `{ metadata, numRows, columns: { name: { values, missing } } }`. `values` is a
 * typed array for numeric columns (Float64Array, Int32Array, …) and a plain array otherwise; `missing` is a
 * Uint8Array marking null rows, or null when the column has none. A null float is NaN in `values`, so a typed
 * array can be used directly, but only `missing` says it was missing rather than NaN (style §2.3).
 */
export function decodeArrowStream(Arrow, bytes) {
  const table = Arrow.tableFromIPC(bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes));
  const columns = {};
  for (const field of table.schema.fields) {
    const vector = table.getChild(field.name);
    const n = vector.length;
    // a dictionary column (particles' `species`) would answer its keys from toArray(): read it by value
    let values = Arrow.DataType.isDictionary(field.type) ? null : vector.toArray();
    const numeric = ArrayBuffer.isView(values) && !(values instanceof BigInt64Array || values instanceof BigUint64Array);
    if (!numeric) values = Array.from({ length: n }, (_, i) => vector.get(i));
    let missing = null;
    if (vector.nullCount > 0) {
      missing = new Uint8Array(n);
      if (numeric) values = values.slice(); // a copy: never write into Arrow's buffers
      for (let i = 0; i < n; i++) {
        if (!vector.isValid(i)) {
          missing[i] = 1;
          if (values instanceof Float64Array || values instanceof Float32Array) values[i] = NaN;
          else if (!numeric) values[i] = null;
        }
      }
    }
    columns[field.name] = { values, missing };
  }
  return { metadata: vcellMetadata(table.schema.metadata), numRows: table.numRows, columns };
}

// ---------------------------------------------------------------------------
// typed results of the v2 shapes
// ---------------------------------------------------------------------------

/** A JSON Float64 (style §2.3): a number, null (missing), or the strings "NaN", "Infinity", "-Infinity". */
function jsonFloat(v) {
  if (v === null) return null;
  if (typeof v === 'number') return v;
  if (v === 'NaN') return NaN;
  if (v === 'Infinity') return Infinity;
  if (v === '-Infinity') return -Infinity;
  throw new Error(`not a Float64 value: ${JSON.stringify(v)}`);
}

const intOrNull = (s) => (s == null || s === '' ? null : Number.parseInt(s, 10));
const floatOrNull = (s) => (s == null || s === '' ? null : Number(s));

/**
 * `field-values` (#2371 #7) in either representation, as one shape: the `FieldValues` members, `values` as a
 * Float64Array (NaN where missing) and `missing` (Uint8Array, or null when nothing is missing).
 */
export function toFieldValues(decoded) {
  if (decoded && decoded.columns) { // Arrow
    const m = decoded.metadata;
    const col = decoded.columns.value;
    if (!col) throw new Error("an Arrow field has no 'value' column");
    const values = col.values instanceof Float64Array ? col.values : Float64Array.from(col.values, (v) => v ?? NaN);
    return {
      variable: m.variable ?? null, kind: m.kind ?? null, domain: m.domain ?? null,
      timeIndex: intOrNull(m.timeIndex), time: floatOrNull(m.time), meshId: m.meshId ?? null,
      subdomain: m.subdomain || null, valuesVersion: m.valuesVersion ?? null,
      values, missing: col.missing, missingCount: countMissing(col.missing),
    };
  }
  const raw = decoded.values ?? [];
  const values = new Float64Array(raw.length);
  let missing = null;
  for (let i = 0; i < raw.length; i++) {
    const v = jsonFloat(raw[i]);
    if (v === null) {
      missing ??= new Uint8Array(raw.length);
      missing[i] = 1;
      values[i] = NaN;
    } else {
      values[i] = v;
    }
  }
  return {
    variable: decoded.variable ?? null, kind: decoded.kind ?? null, domain: decoded.domain ?? null,
    timeIndex: decoded.timeIndex ?? null, time: decoded.time ?? null, meshId: decoded.meshId ?? null,
    subdomain: decoded.subdomain ?? null, valuesVersion: decoded.valuesVersion ?? null,
    values, missing, missingCount: countMissing(missing),
  };
}

function countMissing(missing) {
  if (!missing) return 0;
  let n = 0;
  for (let i = 0; i < missing.length; i++) n += missing[i];
  return n;
}

/**
 * An element table (#2371 #5, #6) in either representation, as `{ column: typed array }` in element-index order.
 * The JSON form is column-major, `{ "<column>": [ … ] }` (its exact envelope is #2371 step 3's to settle).
 */
export function toElementTable(decoded) {
  const out = {};
  if (decoded && decoded.columns && decoded.numRows !== undefined) { // Arrow
    for (const [name, col] of Object.entries(decoded.columns)) out[name] = col.values;
    return out;
  }
  const cols = decoded.columns ?? decoded;
  for (const [name, values] of Object.entries(cols)) {
    if (!Array.isArray(values)) continue;
    out[name] = values.every((v) => Number.isInteger(v)) ? Int32Array.from(values) : Float64Array.from(values, jsonFloat);
  }
  return out;
}

// ---------------------------------------------------------------------------
// the transport
// ---------------------------------------------------------------------------

/** `Retry-After`: delta-seconds or an HTTP date, in ms from now; null when absent or unreadable. */
export function parseRetryAfter(value, now = Date.now()) {
  if (value == null || value === '') return null;
  const s = String(value).trim();
  if (/^\d+$/.test(s)) return 1000 * Number(s);
  const at = Date.parse(s);
  return Number.isNaN(at) ? null : Math.max(0, at - now);
}

/** A wait that an abort ends early (with the abort's error). */
function sleep(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason ?? abortError());
      return;
    }
    const t = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(t);
      reject(signal.reason ?? abortError());
    };
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

function abortError() {
  const e = new Error('aborted');
  e.name = 'AbortError';
  return e;
}

const mediaType = (r) => (r.headers.get('content-type') ?? '').split(';')[0].trim().toLowerCase();

/**
 * A failed response as a {@link DataProblem}: an RFC 9457 body (v2), a legacy `{"error": …}` body (the loopback
 * server today: `busy` on its 503, `suggestedTstep` on its "too many values" 400), or no body at all.
 */
export async function problemFrom(response, { what = '', credentialKind = 'anonymous' } = {}) {
  const status = response.status;
  let body = null;
  const type = mediaType(response);
  if (type === PROBLEM_JSON || type === 'application/json') {
    try { body = await response.json(); } catch { body = null; }
  }
  const retryAfterMs = parseRetryAfter(response.headers.get('retry-after'));
  let slug;
  let typeUri = null;
  let title = response.statusText || '';
  let detail = '';
  let errors = [];
  let suggestedEvery = null;
  let extensions = {};
  if (type === PROBLEM_JSON && body && typeof body === 'object') {
    typeUri = body.type ?? 'about:blank';
    const known = typeof typeUri === 'string' && typeUri.startsWith(PROBLEM_PREFIX);
    slug = known ? typeUri.slice(PROBLEM_PREFIX.length) : (TYPE_BY_STATUS[status] ?? 'unknown');
    if (typeUri === 'about:blank') slug = 'unknown'; // a framework 4xx with no catalogue type (style §9.3)
    title = body.title ?? title;
    detail = body.detail ?? '';
    errors = Array.isArray(body.errors) ? body.errors : [];
    suggestedEvery = Number.isInteger(body.suggestedEvery) ? body.suggestedEvery : null;
    const { type: _t, title: _ti, status: _s, detail: _d, errors: _e, ...rest } = body;
    extensions = rest;
  } else {
    // the legacy loopback server: {"error": "...", "busy": true} / {"error": ..., "suggestedTstep": n}
    detail = body?.error ?? '';
    if (status === 400 && Number.isInteger(body?.suggestedTstep)) {
      slug = 'too-large';
      suggestedEvery = body.suggestedTstep;
    } else {
      slug = TYPE_BY_STATUS[status] ?? 'unknown';
    }
    if (body && typeof body === 'object') extensions = { ...body };
  }
  const problem = { type: slug, typeUri, status, title, detail, retryAfterMs, errors, suggestedEvery, extensions,
    url: response.url };
  return new DataProblem(problem, problemMessage(problem, what, credentialKind));
}

/** What the viewer shows for a problem (design §5, Errors). */
export function problemMessage(p, what = '', credentialKind = 'anonymous') {
  const prefix = what ? `${what} failed: ` : '';
  switch (p.type) {
    case 'not-authenticated':
      return prefix + (credentialKind === 'loopback'
        ? 'the local viewer server requires the token VCell gives this page; open it again with "View in 3D"'
        : 'sign in to view this simulation');
    case 'not-found':
      return prefix + (p.detail || (credentialKind === 'anonymous'
        ? 'not found, or not shared with you: sign in to see your own and shared simulations'
        : 'not found, or not shared with you'));
    case 'no-results':
      return `${prefix}this simulation has no results yet`;
    case 'service-unavailable':
    case 'too-many-requests':
      return `${prefix}the server is busy; try again in a moment${p.detail ? ` (${p.detail})` : ''}`;
    case 'validation-failed':
      if (p.errors?.length) {
        return prefix + p.errors.map((e) => [e.field, e.message ?? e.code].filter(Boolean).join(': ')).join('; ');
      }
      break;
    default:
      break;
  }
  return `${prefix}${p.status} ${p.detail || p.title}`.trimEnd();
}

/**
 * The bounded cache of revalidatable answers: per URL and `Accept`, the `ETag` and the decoded value, so a `304`
 * costs neither the bytes nor the decode. Least recently used first out, by entry count and by size.
 */
class EtagCache {
  constructor(maxEntries, maxBytes) {
    this.maxEntries = maxEntries;
    this.maxBytes = maxBytes;
    this.bytes = 0;
    this.map = new Map();
  }

  get(key) {
    const e = this.map.get(key);
    if (!e) return null;
    this.map.delete(key);
    this.map.set(key, e);
    return e;
  }

  set(key, etag, value, size) {
    this.delete(key);
    if (size > this.maxBytes) return;
    this.map.set(key, { etag, value, size });
    this.bytes += size;
    while (this.map.size > this.maxEntries || this.bytes > this.maxBytes) {
      this.delete(this.map.keys().next().value);
    }
  }

  delete(key) {
    const e = this.map.get(key);
    if (e) {
      this.bytes -= e.size;
      this.map.delete(key);
    }
  }
}

/**
 * The transport: one request, with the credential, the `Accept` the caller asks for, the cached `ETag` when it
 * revalidates, one retry after `Retry-After` on `503`/`429`, and the body decoded by its media type.
 *
 * @param {object} options
 * @param {string} options.api the API origin
 * @param {{kind: string, authorization: () => Promise<string|null>}} [options.credential]
 * @param {typeof fetch} [options.fetch]
 * @param {() => Promise<object>} [options.arrow] the `apache-arrow` namespace (default {@link loadArrow})
 * @param {number} [options.cacheEntries] / [options.cacheBytes] the revalidation cache's bounds
 */
export function createTransport({ api, credential = anonymous, fetch: fetchImpl = globalThis.fetch.bind(globalThis),
  arrow = loadArrow, cacheEntries = 64, cacheBytes = 64 * 1024 * 1024, sleep: wait = sleep } = {}) {
  const cache = new EtagCache(cacheEntries, cacheBytes);

  async function decode(response) {
    const type = mediaType(response);
    if (type === ARROW_STREAM) {
      const bytes = new Uint8Array(await response.arrayBuffer());
      return { value: decodeArrowStream(await arrow(), bytes), size: bytes.byteLength, format: 'arrow' };
    }
    if (type === 'application/json' || type.endsWith('+json')) {
      const text = await response.text();
      return { value: JSON.parse(text), size: 2 * text.length, format: 'json' };
    }
    const text = await response.text();
    return { value: text, size: 2 * text.length, format: 'text' };
  }

  /**
   * @returns {Promise<{value: any, format: string, etag: string|null, notModified: boolean, status: number}>}
   */
  async function request(path, { query = {}, method = 'GET', body = undefined, accept = ACCEPT_JSON, signal,
    what = path, conditional = false, retries = 1, busyDelayMs = 1000 } = {}) {
    const qs = new URLSearchParams(Object.entries(query).filter(([, v]) => v !== undefined && v !== null)
      .map(([k, v]) => [k, String(v)])).toString();
    const url = `${api}${path}${qs ? `?${qs}` : ''}`;
    const cacheKey = `${accept} ${url}`;
    for (let attempt = 0; ; attempt++) {
      const headers = { Accept: accept };
      const authorization = await credential.authorization();
      if (authorization) headers.Authorization = authorization;
      const cached = conditional && method === 'GET' ? cache.get(cacheKey) : null;
      if (cached) headers['If-None-Match'] = cached.etag;
      if (body !== undefined) headers['Content-Type'] = 'application/json';
      const response = await fetchImpl(url, {
        method, headers, signal, body: body === undefined ? undefined : JSON.stringify(body),
      });
      if (response.status === 304 && cached) {
        return { value: cached.value, format: 'cached', etag: cached.etag, notModified: true, status: 304 };
      }
      if (response.ok) {
        const { value, size, format } = await decode(response);
        const etag = response.headers.get('etag');
        if (conditional && method === 'GET' && etag) cache.set(cacheKey, etag, value, size);
        return { value, format, etag, notModified: false, status: response.status };
      }
      const problem = await problemFrom(response, { what, credentialKind: credential.kind });
      if (RETRYABLE.has(problem.type) && attempt < retries) {
        const waitMs = problem.retryAfterMs ?? busyDelayMs;
        if (waitMs <= MAX_RETRY_WAIT_MS) {
          await wait(waitMs, signal);
          continue;
        }
      }
      throw problem;
    }
  }

  return { request, api, credential, forget: (key) => cache.delete(key) };
}

// ---------------------------------------------------------------------------
// the two route sets
// ---------------------------------------------------------------------------

/**
 * The desktop's loopback routes as they are today (FVS: `/info`, `/grid`, `/field`, `/timeseries`,
 * `/kymograph`, `/stats`, `/particles`). Answers are today's shapes; errors are problems.
 */
function legacyRoutes(transport, { sim, job }) {
  const get = async (path, query, opts = {}) =>
    (await transport.request(path, { query: { sim, job, ...query }, what: path, ...opts })).value;
  return {
    protocol: 'legacy',
    /** The run: times, domains, variables, solver, particle species, name and live status. */
    info: (opts) => get('/info', {}, opts),
    /** One domain's grid, explicit points and cells (a body-fitted run's at `time`). */
    grid: ({ domain, time }, opts) => get('/grid', { domain, time }, opts),
    /** One variable at the saved time nearest `time`, on one domain's cells, with its range. */
    field: ({ domain, variable, time }, opts) => get('/field', { domain, var: variable, time }, opts),
    /** Molecule positions at the saved time nearest `time`. */
    particles: ({ time }, opts) => get('/particles', { time }, opts),
    /**
     * Series over every saved time at lab-frame points (`points`: [[x, y, z], …]); `snap` onto a membrane.
     * A busy server (`503`) is asked again once, after a pause.
     */
    timeSeries: ({ domain, variable, points, snap }, { signal } = {}) => get('/timeseries', {
      domain, var: variable, points: points.map((p) => p.map(String).join(',')).join(';'), snap,
    }, { signal, busyDelayMs: 2000 }),
    /**
     * Values along a polyline × the saved times: `{ data, tstep, strided }`. Over the server's limit it answers
     * `too-large` with the stride that fits, which is taken once; a busy server is asked again once.
     */
    kymograph: async ({ domain, variable, vertices, plane, raw = false }, { tstep = 1, signal } = {}) => {
      let every = tstep;
      for (let strided = false; ;) {
        try {
          const data = await get('/kymograph', {
            domain, var: variable, path: vertices.map((v) => v.map(String).join(',')).join(';'),
            tstep: every > 1 ? every : undefined, raw: raw ? '1' : undefined, plane,
          }, { signal, busyDelayMs: 600 });
          return { data, tstep: every, strided };
        } catch (e) {
          if (e instanceof DataProblem && e.type === 'too-large' && e.suggestedEvery && !strided) {
            every = e.suggestedEvery;
            strided = true;
            continue;
          }
          throw e;
        }
      }
    },
    /** Min, max and mean over time of each of `variables`. */
    stats: ({ variables }, opts) => get('/stats', { var: variables.join(',') }, opts),
  };
}

/**
 * The v2 data resources (#2371 §2.1; time-series group TS §3) under
 * `/api/v2/data/simulations/{sim}/jobs/{job}`. Arrays are asked for as Arrow, with JSON as the fallback, and every
 * `GET` revalidates with `If-None-Match`. Step V2 moves the viewer onto these.
 */
function v2Routes(transport, { sim, job }) {
  const base = `/api/v2/data/simulations/${encodeURIComponent(sim)}/jobs/${encodeURIComponent(job)}`;
  const get = (path, query, opts = {}) =>
    transport.request(base + path, { query, what: path || '/info', conditional: true, ...opts });
  const arrays = (path, query, opts = {}) => get(path, query, { accept: ACCEPT_ARRAYS, ...opts });
  const mesh = (meshId) => `/meshes/${encodeURIComponent(meshId)}`;
  return {
    protocol: 'v2',
    /** `DatasetInfo` (DM-1 + #2371's additions); `{ value, notModified }`, so a live run's poll costs a 304. */
    info: (opts) => get('/info', undefined, opts),
    /** `Mesh`: structure and regions (#4). */
    mesh: async (meshId, opts) => (await get(mesh(meshId), undefined, opts)).value,
    /** `volume-elements` (#5): `{ region: Int32Array }`. */
    volumeElements: async (meshId, opts) => toElementTable((await arrays(`${mesh(meshId)}/volume-elements`, undefined, opts)).value),
    /** `membrane-elements` (#6), the `columns` asked for (the viewer needs `inside`, `outside`, `region`). */
    membraneElements: async (meshId, columns = ['inside', 'outside', 'region'], opts) =>
      toElementTable((await arrays(`${mesh(meshId)}/membrane-elements`, { columns: columns.join(',') }, opts)).value),
    /** `field-values` (#7): one variable at one time index, one subdomain's elements or the whole mesh. */
    fieldValues: async ({ variable, timeIndex, subdomain }, opts) =>
      toFieldValues((await arrays('/field-values', { variable, timeIndex, subdomain }, opts)).value),
    /** `particles` (#9) at one time index, as decoded columns (`species`, `x`, `y`, `z`) or the JSON form. */
    particles: async ({ timeIndex, species }, opts) => (await arrays('/particles', { timeIndex, species }, opts)).value,
    /** `region-statistics` (TS §3, P-4). */
    regionStatistics: async ({ variables, subdomain }, opts) =>
      (await get('/region-statistics', { variable: variables.join(','), subdomain }, opts)).value,
  };
}

/**
 * The viewer's data client for one dataset.
 *
 * @param {object} options as {@link createTransport}, plus
 * @param {string} options.sim the simulation key
 * @param {string|number} options.job the job index
 * @param {'legacy'|'v2'} [options.protocol] which routes: `legacy` (today's loopback server) until step V2
 */
export function createDataClient({ sim, job = '0', protocol = 'legacy', ...transportOptions }) {
  const transport = createTransport(transportOptions);
  const routes = protocol === 'v2' ? v2Routes(transport, { sim, job }) : legacyRoutes(transport, { sim, job });
  return { ...routes, transport, sim, job: String(job) };
}
