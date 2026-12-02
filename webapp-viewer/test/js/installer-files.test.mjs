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
