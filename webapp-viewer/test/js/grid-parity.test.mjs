/**
 * grid.js against today's /grid, fixture by fixture (docs/api-v2-hosted-viewer-design.md §7 item 3, HV-4).
 *
 * The goldens are written by vcell-client's `GridGoldenWriter` (test sources) into the directory named by
 * VCELL_GRID_GOLDEN_DIR: per finite-volume fixture, the mesh tables and the `/grid` the field viewer server answers
 * for each domain. Every grid is built here from the tables and compared element by element: the same points (the
 * same doubles, in the same order), the same cells, the same cell type, and the same element under each cell.
 *
 * `pytest webapp-viewer/test/test_grid_parity.py` runs the writer and then this file. Run alone without the
 * variable, it is skipped, and says so.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

import { buildFiniteVolumeGrid } from '../../grid.js';

const dir = process.env.VCELL_GRID_GOLDEN_DIR;
const files = dir ? readdirSync(dir).filter((f) => f.endsWith('.json')).sort() : [];

test('the goldens are there', { skip: dir ? false : 'VCELL_GRID_GOLDEN_DIR is not set' }, () => {
  assert.ok(files.length >= 4, `expected the four finite-volume fixtures in ${dir}, found ${files}`);
});

/** The first difference between two flat arrays, as a message; null when they are equal (Object.is per element). */
function firstDifference(what, actual, expected) {
  if (actual.length !== expected.length) return `${what}: ${actual.length} values, Java has ${expected.length}`;
  for (let i = 0; i < expected.length; i++) {
    if (!Object.is(actual[i], expected[i])) return `${what}[${i}]: ${actual[i]}, Java has ${expected[i]}`;
  }
  return null;
}

for (const file of files) {
  const golden = JSON.parse(readFileSync(join(dir, file), 'utf8'));
  for (const [domain, java] of Object.entries(golden.grids)) {
    test(`${golden.role} · ${domain}: grid.js builds today's /grid exactly`, () => {
      const js = buildFiniteVolumeGrid(golden.mesh, golden.volumeElements, golden.membraneElements, domain);
      assert.equal(js.dimension, java.dimension, 'dimension');
      assert.equal(Boolean(js.membrane), Boolean(java.membrane), 'membrane');
      assert.equal(js.cellType, java.cellType, 'cellType');
      assert.equal(js.numPoints, java.numPoints, 'numPoints');
      assert.equal(js.domain, java.domain, 'domain');
      assert.deepEqual(js.sinc, java.sinc, 'sinc');
      assert.equal(firstDifference('points', js.points, java.points), null);
      assert.equal(js.cells.length, java.cells.length, 'cell count');
      for (let c = 0; c < java.cells.length; c++) {
        const d = firstDifference(`cells[${c}]`, js.cells[c], java.cells[c]);
        if (d) assert.fail(d);
      }
      assert.equal(firstDifference('elementIndices', Array.from(js.elementIndices), golden.elementIndices[domain]), null);
    });
  }
}
