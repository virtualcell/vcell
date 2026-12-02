/**
 * grid.js on small hand-made meshes, and its copy of Java's point key. The fixture-by-fixture comparison with
 * today's /grid is grid-parity.test.mjs.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';

import { FV_SINC, VTK_LINE, VTK_QUAD, VTK_VOXEL, buildFiniteVolumeGrid, javaFixed8 } from '../../grid.js';

test('javaFixed8 is String.format("%.8f") as Java 17 prints it', () => {
  // pairs printed by Java 17 (Locale.ROOT); half-up on the shortest decimal, so 0.123456775 rounds up
  const java = [
    [0, '0.00000000'], [-0, '-0.00000000'], [1, '1.00000000'], [-1, '-1.00000000'], [0.5, '0.50000000'],
    [1e-9, '0.00000000'], [5e-9, '0.00000001'], [4.9e-9, '0.00000000'], [-5e-9, '-0.00000001'],
    [-1e-12, '-0.00000000'], [0.123456785, '0.12345679'], [0.123456775, '0.12345678'], [2.675e-8, '0.00000003'],
    [1.000000005, '1.00000001'], [99.999999995, '100.00000000'], [-99.999999995, '-100.00000000'],
    [2 / 3, '0.66666667'], [-11 + (7 * 22) / 15, '-0.73333333'], [123456789.12345679, '123456789.12345679'],
    [1000000000000000.2, '1000000000000000.20000000'], [0.1 + 0.2, '0.30000000'], [0.999999995, '1.00000000'],
  ];
  for (const [v, s] of java) assert.equal(javaFixed8(v), s, String(v));
});

// a 3 × 2 2D mesh: region 1 ("cyt") at elements 1, 2 and 4; region 0 ("ec") elsewhere
//   y=1: [3 ec] [4 cyt] [5 ec]
//   y=0: [0 ec] [1 cyt] [2 cyt]
const mesh2d = {
  dimension: 2, size: [3, 2, 1], origin: [-1, 0, 0.5], extent: [3, 1, 1],
  volumeRegions: [{ index: 0, subdomain: 'ec' }, { index: 1, subdomain: 'cyt' }],
  membraneRegions: [{ index: 0, membrane: 'pm', insideVolumeRegion: 1, outsideVolumeRegion: 0 }],
};
const volume2d = { region: [0, 1, 1, 0, 1, 0] };
// cyt → ec membrane elements: 1|0 (x-), 2|5 (y+), 4|3 (x-), 4|5 (x+), 1... (a reversed one that must be skipped)
const membrane2d = { inside: [1, 2, 4, 4, 0], outside: [0, 5, 3, 5, 1], region: [0, 0, 0, 0, 0] };

test('a 2D volume domain: quads at z = 0 in element order, shared corners once', () => {
  const g = buildFiniteVolumeGrid(mesh2d, volume2d, membrane2d, 'cyt');
  assert.equal(g.cellType, VTK_QUAD);
  assert.equal(g.dimension, 2);
  assert.equal(g.membrane, undefined);
  assert.deepEqual(g.sinc, FV_SINC);
  assert.deepEqual(Array.from(g.elementIndices), [1, 2, 4]);
  // element 1: x 0..1, y 0..0.5 → (0,0) (0,0.5) (1,0.5) (1,0)
  assert.deepEqual(g.points.slice(0, 12), [0, 0, 0, 0, 0.5, 0, 1, 0.5, 0, 1, 0, 0]);
  assert.deepEqual(g.cells[0], [0, 1, 2, 3]);
  assert.deepEqual(g.cells[1], [3, 2, 4, 5], 'element 2 shares its left edge with element 1');
  assert.equal(g.numPoints, 8);
});

test('a 2D membrane: segments at the origin\'s z, inside-to-outside only, in element order', () => {
  const g = buildFiniteVolumeGrid(mesh2d, volume2d, membrane2d, 'pm');
  assert.equal(g.cellType, VTK_LINE);
  assert.equal(g.membrane, true);
  assert.equal(g.sinc, undefined);
  assert.deepEqual(Array.from(g.elementIndices), [0, 1, 2, 3], 'the reversed element 4 is not in the domain');
  // element 0: inside 1 → outside 0 is x-: (x_lo, y_lo) → (x_lo, y_hi) of element 1
  assert.deepEqual(g.points.slice(0, 6), [0, 0, 0.5, 0, 0.5, 0.5]);
  assert.deepEqual(g.cells[0], [0, 1]);
});

test('a 3D volume: voxels with VTK_VOXEL corner order', () => {
  const mesh = {
    dimension: 3, size: [2, 1, 1], origin: [0, 0, 0], extent: [2, 1, 1],
    volumeRegions: [{ index: 0, subdomain: 'a' }], membraneRegions: [],
  };
  const g = buildFiniteVolumeGrid(mesh, { region: [0, 0] }, { inside: [], outside: [] }, 'a');
  assert.equal(g.cellType, VTK_VOXEL);
  assert.equal(g.numPoints, 12);
  assert.deepEqual(g.cells[0], [0, 1, 2, 3, 4, 5, 6, 7]);
  assert.deepEqual(g.cells[1], [1, 8, 3, 9, 5, 10, 7, 11]);
  assert.deepEqual(g.points.slice(3 * 7, 3 * 8), [1, 1, 1]);
});

test('a 3D membrane: one quad per face, on the inside voxel\'s face toward the outside', () => {
  const mesh = {
    dimension: 3, size: [1, 1, 2], origin: [0, 0, 0], extent: [1, 1, 2],
    volumeRegions: [{ index: 0, subdomain: 'in' }, { index: 1, subdomain: 'out' }],
    membraneRegions: [{ index: 0, membrane: 'm', insideVolumeRegion: 0, outsideVolumeRegion: 1 }],
  };
  const g = buildFiniteVolumeGrid(mesh, { region: [0, 1] }, { inside: [0], outside: [1] }, 'm');
  assert.equal(g.cellType, VTK_QUAD);
  // z+ face of voxel 0 at z = 1: (0,0) (1,0) (1,1) (0,1)
  assert.deepEqual(g.points, [0, 0, 1, 1, 0, 1, 1, 1, 1, 0, 1, 1]);
  assert.deepEqual(g.cells, [[0, 1, 2, 3]]);
});

test('lattice coordinates are Java\'s doubles: origin + i*extent/size', () => {
  const mesh = { ...mesh2d, size: [15, 1, 1], origin: [-11, 0, 0], extent: [22, 1, 1] };
  const g = buildFiniteVolumeGrid(mesh, { region: new Array(15).fill(1) }, { inside: [], outside: [] }, 'cyt');
  const xs = [...new Set(g.points.filter((_, i) => i % 3 === 0))];
  for (let i = 0; i <= 15; i++) assert.ok(Object.is(xs[i], -11 + (i * 22) / 15), `x[${i}]`);
});

test('unknown domains and unreconciled elements are refused, as in Java', () => {
  assert.throws(() => buildFiniteVolumeGrid(mesh2d, volume2d, membrane2d, 'nowhere'), /no domain 'nowhere'/);
  // a 1 × 3 column: cyt, ec, ec; an element from 0 to 2 skips a voxel (Java tests x before y, so the same column)
  const column = { ...mesh2d, size: [1, 3, 1] };
  assert.throws(() => buildFiniteVolumeGrid(column, { region: [1, 0, 0] }, { inside: [0], outside: [2] }, 'pm'),
    /not reconciled/);
});
