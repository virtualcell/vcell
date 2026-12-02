#!/usr/bin/env node
/**
 * Does the installer ship every file the viewer page loads?
 *
 * The desktop installer's image (docker/build/Dockerfile-clientgen-dev) copies the page into
 * /vcellclient/webviewer, and the client's loopback server serves that directory. The page has no bundler, so
 * every module it imports is a separate request: a module the image leaves out is a 404 and the page does not
 * load. This walks the page from index.html and checks each file it reaches against what the Dockerfile's COPY
 * instructions (shell or JSON form) put in /vcellclient/webviewer. It refuses tests and Node files there, and
 * reports files the image ships that nothing loads yet as information, not as a problem (grid.js until V2).
 *
 *   node webapp-viewer/scripts/check-installer-files.mjs [path/to/Dockerfile]
 *
 * What it follows:
 * - HTML (index.html, and any page it reaches): <script src>, <link href>, inline <script> bodies (as JS) and
 *   inline <style> blocks (as CSS). HTML comments are ignored.
 * - JS (.js, .mjs): static `import … from '…'`, `export … from '…'` and `import '…'`; `import('…')`;
 *   `new URL('…', import.meta.url)`; `new Worker('…')` and `new SharedWorker('…')`; and any string literal naming
 *   'vendor/…' or 'assets/…'. Comments are ignored. A template literal whose only substitutions are names of
 *   `const NAME = '…'` in the same module is resolved; any other computed argument to import(), to
 *   new URL(…, import.meta.url) or to new Worker() is reported as a problem, since the check cannot see what it
 *   loads.
 * - CSS (.css, inline <style>): `@import '…'`, `@import url(…)` and every `url(…)`.
 *
 * Its limits, each of which would let a missing file through:
 * - Paths built at run time any other way (fetch() of a computed string, string concatenation, a value from
 *   the server or the address) are not seen; neither are bare specifiers (an import map) or `<img src>`, srcset
 *   and similar HTML attributes. The page uses none of these for its own files today.
 * - vendor/ files are not walked: they are third-party bundles whose own loads are their business (vtk.umd.js
 *   fetches nothing of its own beyond the bundle the page names).
 * - The JS scan is lexical, not a parser: a regular-expression literal it mistakes for division could hide or
 *   invent a reference. A reference it invents fails loudly; one it hides would not.
 * - COPY is read for sources under webapp-viewer/ with destinations under /vcellclient/webviewer: ADD, a
 *   COPY --from another stage, ARG/ENV substitution and .dockerignore are not modelled.
 *
 * Exits 1 and names each problem when there is one. assets/ is downloaded before the image is built
 * (scripts/fetch-vtk-wasm.mjs) and gitignored, so a copied directory missing from the checkout ships whatever
 * is under it.
 */
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, posix, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
export const WEBAPP = resolve(HERE, '..');
export const REPO = resolve(WEBAPP, '..');
export const DOCKERFILE = join(REPO, 'docker', 'build', 'Dockerfile-clientgen-dev');
const INSTALL_DIR = '/vcellclient/webviewer';
const SOURCE_PREFIX = /^(\.\/)?webapp-viewer\//;

// ---------------------------------------------------------------------------
// the Dockerfile
// ---------------------------------------------------------------------------

/** The Dockerfile's instructions, continuation lines joined, comment lines dropped (also inside a continuation). */
function instructions(text) {
  const out = [];
  let current = '';
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (line.startsWith('#') || (!current && line === '')) continue;
    if (line.endsWith('\\')) {
      current += line.slice(0, -1) + ' ';
    } else {
      out.push((current + line).trim());
      current = '';
    }
  }
  if (current) out.push(current.trim());
  return out;
}

/** A COPY instruction's sources and destination, shell form or JSON form; null for anything else. */
export function copyArguments(instruction) {
  const m = /^COPY\s+(.*)$/is.exec(instruction);
  if (!m) return null;
  let rest = m[1].trim();
  const flags = [];
  while (rest.startsWith('--')) {
    const [flag] = rest.split(/\s+/, 1);
    flags.push(flag);
    rest = rest.slice(flag.length).trim();
  }
  if (flags.some((f) => f.startsWith('--from'))) return null; // another stage's files, not the checkout's
  let words;
  if (rest.startsWith('[')) {
    try {
      words = JSON.parse(rest);
    } catch {
      throw new Error(`a JSON-form COPY that is not valid JSON: ${instruction}`);
    }
    if (!Array.isArray(words) || words.some((w) => typeof w !== 'string')) {
      throw new Error(`a JSON-form COPY that is not an array of strings: ${instruction}`);
    }
  } else {
    words = rest.split(/\s+/);
  }
  if (words.length < 2) return null;
  return { srcs: words.slice(0, -1), dest: words[words.length - 1] };
}

const globToRegExp = (glob) => new RegExp(`^${glob.replace(/[.+^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '[^/]*').replace(/\?/g, '[^/]')}$`);

function walk(dir, rel = '') {
  const files = [];
  for (const name of readdirSync(join(dir, rel)).sort()) {
    const r = rel ? `${rel}/${name}` : name;
    if (statSync(join(dir, r)).isDirectory()) files.push(...walk(dir, r));
    else files.push(r);
  }
  return files;
}

/**
 * What the Dockerfile puts under /vcellclient/webviewer: `files` maps each installed path (relative to it) to its
 * source path (relative to webapp-viewer); `dirs` lists installed directories whose source is missing from this
 * checkout (assets/), which then ship whatever is under them.
 */
export function shippedFiles(dockerfileText, webapp = WEBAPP) {
  const files = new Map();
  const dirs = [];
  for (const ins of instructions(dockerfileText)) {
    const copy = copyArguments(ins);
    if (!copy) continue;
    const { dest } = copy;
    if (dest !== INSTALL_DIR && !dest.startsWith(`${INSTALL_DIR}/`)) continue;
    const destRel = dest.slice(INSTALL_DIR.length).replace(/^\/+/, '').replace(/\/+$/, '');
    const srcs = copy.srcs.filter((s) => SOURCE_PREFIX.test(s)).map((s) => s.replace(SOURCE_PREFIX, ''));
    const intoDir = dest.endsWith('/') || copy.srcs.length > 1 || srcs.some((s) => /[*?]/.test(s));
    const at = (name) => posix.join(destRel, name);
    for (const src of srcs) {
      const matches = /[*?]/.test(src)
        ? (existsSync(join(webapp, posix.dirname(src)))
          ? readdirSync(join(webapp, posix.dirname(src))).filter((n) => globToRegExp(posix.basename(src)).test(n))
            .map((n) => posix.join(posix.dirname(src), n))
          : [])
        : [src.replace(/\/+$/, '')];
      for (const m of matches) {
        const abs = join(webapp, m);
        if (!existsSync(abs) && /\.[a-z0-9]+$/i.test(m)) {
          // a file named but not in the checkout: recorded, so a page that loads it is reported as broken
          files.set(intoDir ? at(posix.basename(m)) : destRel, m);
        } else if (!existsSync(abs)) {
          // a directory downloaded before the image is built (assets/): it ships whatever is under it
          dirs.push(intoDir ? at(posix.basename(m)) : destRel);
        } else if (statSync(abs).isDirectory()) {
          // COPY of a directory copies its contents into the destination
          for (const f of walk(abs)) files.set(posix.join(destRel, f), posix.join(m, f));
        } else {
          files.set(intoDir ? at(posix.basename(m)) : destRel, m);
        }
      }
    }
  }
  return { files, dirs };
}

// ---------------------------------------------------------------------------
// what a file loads
// ---------------------------------------------------------------------------

/**
 * JS with its comments blanked out (strings, template literals and regular-expression literals kept), so a
 * reference written in a comment is not taken for one. Lexical: see the header for its limit.
 */
export function stripJsComments(text) {
  let out = '';
  let i = 0;
  const n = text.length;
  const templates = []; // brace depth at each open ${ … } inside a template literal
  let depth = 0;
  let prev = ''; // the last significant character of code, to tell a regex from a division
  const regexCanFollow = (p, before) => p === '' || '(,=:[!&|?{};+-*%<>~^'.includes(p)
    || /\b(?:return|typeof|case|do|else|in|of|void|yield|await|delete|throw|new)$/.test(before);
  const quoted = (q) => {
    const start = i;
    i++;
    while (i < n && text[i] !== q) {
      if (text[i] === '\\') i++;
      else if (text[i] === '\n') break;
      i++;
    }
    i++;
    out += text.slice(start, i);
  };
  const template = () => {
    // from just after ` or after the } closing a substitution, to the closing ` or the next ${
    const start = i;
    while (i < n) {
      if (text[i] === '\\') { i += 2; continue; }
      if (text[i] === '`') { i++; out += text.slice(start, i); prev = '`'; return; }
      if (text[i] === '$' && text[i + 1] === '{') {
        i += 2;
        out += text.slice(start, i);
        templates.push(depth);
        depth++;
        prev = '{';
        return;
      }
      i++;
    }
    out += text.slice(start, i);
  };
  while (i < n) {
    const c = text[i];
    const d = text[i + 1];
    if (c === '/' && d === '/') {
      while (i < n && text[i] !== '\n') { out += ' '; i++; }
    } else if (c === '/' && d === '*') {
      const end = text.indexOf('*/', i + 2);
      const stop = end < 0 ? n : end + 2;
      out += text.slice(i, stop).replace(/[^\n]/g, ' ');
      i = stop;
    } else if (c === '"' || c === "'") {
      quoted(c);
      prev = c;
    } else if (c === '`') {
      out += c;
      i++;
      template();
    } else if (c === '/' && regexCanFollow(prev, out.slice(-8))) {
      const start = i;
      i++;
      let inClass = false;
      while (i < n && text[i] !== '\n') {
        if (text[i] === '\\') { i += 2; continue; }
        if (text[i] === '[') inClass = true;
        else if (text[i] === ']') inClass = false;
        else if (text[i] === '/' && !inClass) break;
        i++;
      }
      i++;
      while (i < n && /[a-z]/i.test(text[i])) i++;
      out += text.slice(start, i);
      prev = '/x'; // a regex literal is an operand: a / after it is a division
    } else if (c === '{') {
      depth++;
      out += c;
      i++;
      prev = c;
    } else if (c === '}') {
      depth--;
      out += c;
      i++;
      if (templates.length && templates[templates.length - 1] === depth) {
        templates.pop();
        template();
      } else {
        prev = c;
      }
    } else {
      out += c;
      i++;
      if (!/\s/.test(c)) prev = /[\w$)\]]/.test(c) ? 'a' : c;
    }
  }
  return out;
}

const STRING = String.raw`(?:'(?:[^'\\\n]|\\.)*'|"(?:[^"\\\n]|\\.)*"|` + '`(?:[^`\\\\]|\\\\.)*`)';

/**
 * The top-level arguments of a call whose "(" ends just before `from`, each trimmed. Lexical: strings and nested
 * brackets are skipped over (comments are already gone).
 */
function callArguments(js, from) {
  const args = [];
  let depth = 0;
  let start = from;
  for (let i = from; i < js.length; i++) {
    const c = js[i];
    if (c === '"' || c === "'" || c === '`') {
      for (i++; i < js.length && js[i] !== c; i++) if (js[i] === '\\') i++;
    } else if ('([{'.includes(c)) {
      depth++;
    } else if (')]}'.includes(c)) {
      if (depth === 0) {
        if (js.slice(start, i).trim() || args.length) args.push(js.slice(start, i).trim());
        return args;
      }
      depth--;
    } else if (c === ',' && depth === 0) {
      args.push(js.slice(start, i).trim());
      start = i + 1;
    }
  }
  return args;
}

/** A JS string literal's value: quotes, or a template literal whose substitutions are the module's string consts. */
function literalValue(literal, consts) {
  const body = literal.slice(1, -1);
  if (literal[0] !== '`') return body;
  let unresolved = false;
  const value = body.replace(/\$\{\s*([A-Za-z_$][\w$]*)\s*\}|\$\{[^}]*\}/g, (all, name) => {
    if (name && consts.has(name)) return consts.get(name);
    unresolved = true;
    return all;
  });
  return unresolved ? null : value;
}

/**
 * What a file loads, by kind ('html', 'js', 'css'): `refs`, each `{ spec, base }` with base 'module' (resolved
 * against the file) or 'document' (against the page), and `unresolved`, the loads it cannot read a path from.
 */
export function references(text, kind) {
  const refs = [];
  const unresolved = [];
  const add = (spec, base) => {
    if (!spec || spec.startsWith('#') || /^[a-z][a-z0-9+.-]*:/i.test(spec) || spec.startsWith('//')) return;
    refs.push({ spec, base });
  };
  const merge = (r) => { refs.push(...r.refs); unresolved.push(...r.unresolved); };
  if (kind === 'html') {
    const html = text.replace(/<!--[\s\S]*?-->/g, '');
    for (const m of html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script\s*>/gi)) {
      const src = /\bsrc\s*=\s*["']([^"']+)["']/i.exec(m[1]);
      if (src) add(src[1], 'module');
      else merge(references(m[2], 'js'));
    }
    for (const m of html.matchAll(/<link\b[^>]*\bhref\s*=\s*["']([^"']+)["']/gi)) add(m[1], 'module');
    for (const m of html.matchAll(/<style\b[^>]*>([\s\S]*?)<\/style\s*>/gi)) merge(references(m[1], 'css'));
    return { refs, unresolved };
  }
  if (kind === 'css') {
    const css = text.replace(/\/\*[\s\S]*?\*\//g, '');
    for (const m of css.matchAll(/@import\s+(["'])([^"']+)\1/gi)) add(m[2], 'module');
    for (const m of css.matchAll(/\burl\(\s*(?:(["'])(.*?)\1|([^)"'\s]+))\s*\)/gi)) add(m[2] ?? m[3], 'module');
    return { refs, unresolved };
  }
  const js = stripJsComments(text);
  const consts = new Map();
  for (const m of js.matchAll(/\bconst\s+([A-Za-z_$][\w$]*)\s*=\s*(['"])((?:(?!\2)[^\\\n])*)\2/g)) consts.set(m[1], m[3]);
  const relative = (s) => s.startsWith('./') || s.startsWith('../') || s.startsWith('/');
  // static imports and re-exports
  for (const m of js.matchAll(/(?:^|[;\s}])(?:import|export)\s*(?:[\w*{}\s,$]+?\s*from\s*)?(['"])([^'"\n]+)\1/g)) {
    if (relative(m[2])) add(m[2], 'module');
  }
  // dynamic import(), new URL(…, import.meta.url), new Worker(…)
  const calls = [
    { re: /\bimport\s*\(/g, what: 'import()', base: 'module' },
    { re: /\bnew\s+URL\s*\(/g, what: 'new URL(…, import.meta.url)', base: 'module', meta: true },
    { re: /\bnew\s+(?:Shared)?Worker\s*\(/g, what: 'new Worker()', base: 'document' },
  ];
  const literal = new RegExp(`^${STRING}$`);
  for (const { re, what, base, meta } of calls) {
    for (const m of js.matchAll(re)) {
      const args = callArguments(js, m.index + m[0].length);
      // new URL(x) or new URL(x, someBase) names no file of the page; one resolved against the module does
      if (meta && args[1] !== 'import.meta.url') continue;
      const first = args[0] ?? '';
      const value = literal.test(first) ? literalValue(first, consts) : null;
      if (value != null) {
        if (!meta && base === 'module' && !relative(value)) continue; // a bare specifier: see the limits
        add(value, base);
        continue;
      }
      const line = js.slice(0, m.index).split('\n').length;
      unresolved.push(`${what} at line ${line} has a computed argument (${first.slice(0, 60) || 'none'})`);
    }
  }
  // paths the page names for its own fetches: 'vendor/…' and 'assets/…', relative to the page
  for (const m of js.matchAll(new RegExp(STRING, 'g'))) {
    const value = literalValue(m[0], consts);
    const path = value && /^(?:\.\/)?((?:vendor|assets)\/[^\s'"`$]+)$/.exec(value);
    if (path) add(path[1], 'document');
  }
  return { refs, unresolved };
}

// ---------------------------------------------------------------------------
// the check
// ---------------------------------------------------------------------------

const kindOf = (path) => (path.endsWith('.html') ? 'html' : /\.m?js$/.test(path) ? 'js' : path.endsWith('.css') ? 'css' : null);

/**
 * Every problem with the image's copy of the page, as messages; empty when the page has everything it loads.
 * `loaded` is every file the page loads; `unloaded` the page files (HTML, JS, CSS outside vendor/ and assets/) the
 * image ships that nothing loads, which is information, not a problem.
 */
export function check(dockerfileText, webapp = WEBAPP) {
  const { files, dirs } = shippedFiles(dockerfileText, webapp);
  const problems = [];
  for (const [installed, source] of files) {
    if (/^(test|scripts|node_modules)\//.test(source) || /^package(-lock)?\.json$/.test(source)) {
      problems.push(`the image ships ${source}, which is not part of the page (${INSTALL_DIR}/${installed})`);
    }
  }
  const shipped = (p) => files.has(p) || dirs.some((d) => p === d || p.startsWith(`${d}/`));
  const seen = new Set();
  const queue = [['index.html', null]];
  while (queue.length) {
    const [path, from] = queue.shift();
    if (seen.has(path)) continue;
    seen.add(path);
    if (!shipped(path)) {
      problems.push(`${from ?? 'the page'} loads ${path}, which the image does not copy into ${INSTALL_DIR}`);
      continue;
    }
    const source = files.get(path);
    if (!source) continue; // under a downloaded directory: shipped as a whole
    const abs = join(webapp, source);
    if (!existsSync(abs)) {
      problems.push(`${from ?? 'the page'} loads ${path}, which does not exist in webapp-viewer/`);
      continue;
    }
    const kind = kindOf(path);
    // vendored libraries are loaded, not walked (see the limits in the header)
    if (!kind || path.startsWith('vendor/')) continue;
    const { refs, unresolved } = references(readFileSync(abs, 'utf8'), kind);
    for (const u of unresolved) {
      problems.push(`${path}: ${u}. The check cannot tell what it loads: name the file in a string literal`
        + " (or a template of the module's string consts)");
    }
    for (const { spec, base } of refs) {
      const clean = spec.split(/[?#]/)[0];
      const from_ = base === 'document' ? 'index.html' : path;
      const target = clean.startsWith('/')
        ? posix.normalize(clean.slice(1))
        : posix.normalize(posix.join(posix.dirname(from_), clean));
      if (target.startsWith('..')) {
        problems.push(`${path} loads ${spec}, which is outside the page's directory`);
        continue;
      }
      queue.push([target, path]);
    }
  }
  const unloaded = [...files.keys()]
    .filter((p) => kindOf(p) && !p.startsWith('vendor/') && !p.startsWith('assets/') && !seen.has(p)).sort();
  return { problems, loaded: [...seen].sort(), unloaded };
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const dockerfile = process.argv[2] ? resolve(process.argv[2]) : DOCKERFILE;
  const { problems, loaded, unloaded } = check(readFileSync(dockerfile, 'utf8'));
  if (problems.length) {
    for (const p of problems) console.error(`installer viewer files: ${p}`);
    console.error(`(${dockerfile}: every file the page loads must be copied into ${INSTALL_DIR})`);
    process.exit(1);
  }
  console.log(`installer viewer files: the image ships the page's modules and every file the page loads `
    + `(${loaded.length}): ${loaded.join(', ')}`);
  if (unloaded.length) {
    console.log(`installer viewer files: info: shipped, not loaded by the page yet: ${unloaded.join(', ')}`);
  }
}
