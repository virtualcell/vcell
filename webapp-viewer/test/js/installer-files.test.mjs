/**
 * scripts/check-installer-files.mjs: the installer's image ships every file the viewer page loads. Against the real
 * Dockerfile, and against edited copies of it, so the check is shown to fail when a module is left out.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

import { DOCKERFILE, check } from '../../scripts/check-installer-files.mjs';

const dockerfile = readFileSync(DOCKERFILE, 'utf8');

test('the image ships every file the page loads', () => {
  const { problems, loaded } = check(dockerfile);
  assert.deepEqual(problems, []);
  for (const f of ['index.html', 'viewer.js', 'data.js', 'vendor/vtk.umd.js']) assert.ok(loaded.includes(f), f);
});

test('a module left out of the copy list fails the check, naming it', () => {
  const without = dockerfile.replace(' ./webapp-viewer/data.js', '');
  assert.notEqual(without, dockerfile, 'the Dockerfile copies data.js by name');
  const { problems } = check(without);
  assert.equal(problems.length, 1, problems.join('\n'));
  assert.match(problems[0], /viewer\.js loads data\.js, which the image does not copy/);
});

test('a vendored script left out fails the check', () => {
  const without = dockerfile.replace(/^COPY \.\/webapp-viewer\/vendor .*$/m, '');
  assert.notEqual(without, dockerfile);
  assert.ok(check(without).problems.some((p) => /loads vendor\/vtk\.umd\.js/.test(p)));
});

test('shipping the tests or the Node files fails the check', () => {
  const more = `${dockerfile}\nCOPY ./webapp-viewer/test ./webapp-viewer/package.json /vcellclient/webviewer/\n`;
  const { problems } = check(more);
  assert.ok(problems.some((p) => /ships package\.json/.test(p)), problems.join('\n'));
  assert.ok(problems.some((p) => /ships test\//.test(p)), problems.join('\n'));
});

test('an import of a module that is not there fails, and a glob in the copy list is understood', () => {
  const dir = mkdtempSync(join(tmpdir(), 'installer-files-'));
  try {
    mkdirSync(join(dir, 'vendor'));
    writeFileSync(join(dir, 'vendor', 'lib.js'), '');
    writeFileSync(join(dir, 'index.html'), '<script src="vendor/lib.js"></script><script type="module" src="a.js"></script>');
    writeFileSync(join(dir, 'a.js'), "import { b } from './b.js';\nexport { c } from \"./c.js\";\nconst d = () => import('./d.js');\n");
    writeFileSync(join(dir, 'b.js'), 'export const b = 1;');
    writeFileSync(join(dir, 'c.js'), 'export const c = 1;');
    const image = 'COPY ./webapp-viewer/index.html ./webapp-viewer/*.js /vcellclient/webviewer/\n'
      + 'COPY ./webapp-viewer/vendor /vcellclient/webviewer/vendor\n';
    assert.deepEqual(check(image, dir).problems, [
      'a.js loads d.js, which the image does not copy into /vcellclient/webviewer',
    ]);
    writeFileSync(join(dir, 'd.js'), '');
    assert.deepEqual(check(image, dir).problems, []);
    // listed by name but not in the source tree: the import is broken whatever the image does
    const named = 'COPY ./webapp-viewer/index.html ./webapp-viewer/a.js ./webapp-viewer/b.js ./webapp-viewer/c.js \\\n'
      + '    ./webapp-viewer/d.js ./webapp-viewer/e.js /vcellclient/webviewer/\n'
      + 'COPY ./webapp-viewer/vendor /vcellclient/webviewer/vendor\n';
    writeFileSync(join(dir, 'b.js'), "import './e.js';");
    assert.deepEqual(check(named, dir).problems, ['b.js loads e.js, which does not exist in webapp-viewer/']);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

/** A throwaway webapp-viewer: `files` maps paths to contents; returns its directory. */
function webapp(files) {
  const dir = mkdtempSync(join(tmpdir(), 'installer-files-'));
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(join(dir, path, '..'), { recursive: true });
    writeFileSync(join(dir, path), text);
  }
  return dir;
}

const everything = 'COPY ./webapp-viewer/index.html ./webapp-viewer/*.js ./webapp-viewer/*.css /vcellclient/webviewer/\n';

function problemsOf(files, image = everything) {
  const dir = webapp(files);
  try {
    return check(image, dir).problems;
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

test('grid.js ships as one of the page modules and is reported as not loaded yet, which is no problem', () => {
  const { problems, unloaded } = check(dockerfile);
  assert.deepEqual(problems, []);
  assert.deepEqual(unloaded, ['grid.js']);
});

test('CSS: a linked stylesheet, its @import and its url() are followed', () => {
  const files = {
    'index.html': '<link rel="stylesheet" href="style.css"><style>.a { background: url(#hatch) }</style>',
    'style.css': "@import 'more.css';\n/* url(ghost.png) */ .b { background: url(\"img/b.png\") }",
  };
  assert.deepEqual(problemsOf(files), [
    'style.css loads more.css, which the image does not copy into /vcellclient/webviewer',
    'style.css loads img/b.png, which the image does not copy into /vcellclient/webviewer',
  ]);
  const more = { ...files, 'more.css': '.c { background: url(data:image/png;base64,AAAA) }', 'img/b.png': '' };
  assert.deepEqual(problemsOf(more, `${everything}COPY ./webapp-viewer/img /vcellclient/webviewer/img\n`), []);
});

test('an inline module script is read; HTML comments are not', () => {
  const files = {
    'index.html': '<!-- <script src="ghost.js"></script> -->\n'
      + "<script type=\"module\">\n  import { a } from './a.js';\n  import('./lazy.js');\n</script>",
    'a.js': '',
  };
  assert.deepEqual(problemsOf(files), ['index.html loads lazy.js, which the image does not copy into /vcellclient/webviewer']);
});

test('new URL(…, import.meta.url) and new Worker() are followed; new URL without import.meta.url is not a load', () => {
  const files = {
    'index.html': '<script type="module" src="a.js"></script>',
    'a.js': "const w = new URL('./wasm/w.wasm', import.meta.url);\nnew Worker('./worker.js', { type: 'module' });\n"
      + "new SharedWorker(\"shared.js\");\nconst api = new URL(location.href);\nconst other = new URL('/x', api);\n",
  };
  assert.deepEqual(problemsOf(files), [
    'a.js loads wasm/w.wasm, which the image does not copy into /vcellclient/webviewer',
    'a.js loads worker.js, which the image does not copy into /vcellclient/webviewer',
    'a.js loads shared.js, which the image does not copy into /vcellclient/webviewer',
  ]);
});

test('a dynamic import the check cannot resolve fails, naming it; a template of string consts resolves', () => {
  const files = {
    'index.html': '<script type="module" src="a.js"></script>',
    'a.js': "const NAME = 'b.js';\nconst b = () => import(`./${NAME}`);\n// import(notReal) in a comment is not a load\n"
      + "const c = (n) => import('./' + n);\nconst d = (n) => import(`./${n}.js`);\nconst e = new URL(`./${n}`, import.meta.url);\n",
    'b.js': '',
  };
  const problems = problemsOf(files);
  assert.equal(problems.length, 3, problems.join('\n'));
  assert.match(problems[0], /^a\.js: import\(\) at line 4 has a computed argument \('\.\/' \+ n\)/);
  assert.match(problems[1], /^a\.js: import\(\) at line 5 has a computed argument/);
  assert.match(problems[2], /^a\.js: new URL\(…, import\.meta\.url\) at line 6 has a computed argument/);
  assert.match(problems[0], /cannot tell what it loads/);
});

test('JSON-form COPY is read', () => {
  const files = { 'index.html': '<script type="module" src="a.js"></script>', 'a.js': "import './b.js';", 'b.js': '' };
  const json = 'COPY ["./webapp-viewer/index.html", "./webapp-viewer/a.js", "/vcellclient/webviewer/"]\n';
  assert.deepEqual(problemsOf(files, json), ['a.js loads b.js, which the image does not copy into /vcellclient/webviewer']);
  const withB = 'COPY --chown=1000 ["./webapp-viewer/index.html", "./webapp-viewer/a.js", \\\n'
    + '    "./webapp-viewer/b.js", "/vcellclient/webviewer/"]\n';
  assert.deepEqual(problemsOf(files, withB), []);
});
