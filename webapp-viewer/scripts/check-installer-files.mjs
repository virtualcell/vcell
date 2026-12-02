#!/usr/bin/env node
/**
 * Does the installer ship every file the viewer page loads?
 *
 * The desktop installer's image (docker/build/Dockerfile-clientgen-dev) copies the page into
 * /vcellclient/webviewer, and the client's loopback server serves that directory. The page has no bundler, so
 * every module it imports is a separate request: a module the image leaves out is a 404 and the page does not
 * load. This walks the page from index.html (its <script src>, then every relative import, static or a literal
 * dynamic import(), and every 'vendor/…' or 'assets/…' path a module names) and checks each file against what
 * the Dockerfile's COPY instructions put in /vcellclient/webviewer. It also refuses tests and Node files there.
 *
 *   node webapp-viewer/scripts/check-installer-files.mjs [path/to/Dockerfile]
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

/** The Dockerfile's instructions, continuation lines joined, comments dropped. */
function instructions(text) {
  const out = [];
  let current = '';
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (!current && (line === '' || line.startsWith('#'))) continue;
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
    const [op, ...args] = ins.split(/\s+/);
    if (op.toUpperCase() !== 'COPY') continue;
    const words = args.filter((a) => !a.startsWith('--'));
    if (words.length < 2) continue;
    const dest = words[words.length - 1];
    if (dest !== INSTALL_DIR && !dest.startsWith(`${INSTALL_DIR}/`)) continue;
    const destRel = dest.slice(INSTALL_DIR.length).replace(/^\/+/, '');
    const srcs = words.slice(0, -1).filter((s) => SOURCE_PREFIX.test(s)).map((s) => s.replace(SOURCE_PREFIX, ''));
    const intoDir = dest.endsWith('/') || words.length > 2 || srcs.some((s) => /[*?]/.test(s));
    const at = (name) => posix.join(destRel, name);
    for (const src of srcs) {
      const matches = /[*?]/.test(src)
        ? (existsSync(join(webapp, posix.dirname(src)))
          ? readdirSync(join(webapp, posix.dirname(src))).filter((n) => globToRegExp(posix.basename(src)).test(n))
            .map((n) => posix.join(posix.dirname(src), n))
          : [])
        : [src];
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

/** The relative paths a module or page loads: <script src>, imports, literal import(), 'vendor/…' and 'assets/…'. */
export function references(text, isHtml) {
  const refs = new Set();
  const add = (spec) => {
    if (/^[a-z][a-z0-9+.-]*:/i.test(spec) || spec.startsWith('//')) return; // absolute URL: not ours to ship
    refs.add(spec);
  };
  if (isHtml) {
    for (const m of text.matchAll(/<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["']/gi)) add(m[1]);
    for (const m of text.matchAll(/<link\b[^>]*\bhref\s*=\s*["']([^"']+)["']/gi)) add(m[1]);
    return [...refs];
  }
  const relative = (s) => s.startsWith('./') || s.startsWith('../') || s.startsWith('/');
  for (const m of text.matchAll(/\b(?:import|export)\s*(?:[\w*{}\s,$]+?\s*from\s*)?["']([^"']+)["']/g)) {
    if (relative(m[1])) add(m[1]);
  }
  for (const m of text.matchAll(/\bimport\s*\(\s*["']([^"']+)["']\s*\)/g)) if (relative(m[1])) add(m[1]);
  for (const m of text.matchAll(/["'`](?:\.\/)?((?:vendor|assets)\/[^"'`$\s]+)["'`]/g)) add(m[1]);
  return [...refs];
}

/** Every problem with the image's copy of the page, as messages; empty when the page has everything it loads. */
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
    const isHtml = path.endsWith('.html');
    if (!isHtml && !/\.m?js$/.test(path)) continue;
    // vendored libraries are loaded, not walked: they are minified UMD/ESM bundles with no imports of their own
    if (path.startsWith('vendor/')) continue;
    for (const ref of references(readFileSync(abs, 'utf8'), isHtml)) {
      const target = ref.startsWith('/')
        ? posix.normalize(ref.slice(1))
        : posix.normalize(posix.join(posix.dirname(path), ref));
      if (target.startsWith('..')) {
        problems.push(`${path} loads ${ref}, which is outside the page's directory`);
        continue;
      }
      queue.push([target, path]);
    }
  }
  return { problems, loaded: [...seen].sort() };
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const dockerfile = process.argv[2] ? resolve(process.argv[2]) : DOCKERFILE;
  const { problems, loaded } = check(readFileSync(dockerfile, 'utf8'));
  if (problems.length) {
    for (const p of problems) console.error(`installer viewer files: ${p}`);
    console.error(`(${dockerfile}: every file the page loads must be copied into ${INSTALL_DIR})`);
    process.exit(1);
  }
  console.log(`installer viewer files: the image ships all ${loaded.length} files the page loads: ${loaded.join(', ')}`);
}
