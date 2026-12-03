/**
 * The vendored `apache-arrow` UMD bundle, loaded under Node as the browser loads it (a classic script defining
 * `Arrow`), so the tests exercise the very file the page ships, not an npm install.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

import { ARROW_SCRIPT } from '../../data.js';

export function loadVendoredArrow() {
  const src = readFileSync(fileURLToPath(new URL(`../../${ARROW_SCRIPT}`, import.meta.url)), 'utf8');
  const module = { exports: {} };
  // the UMD wrapper takes the CommonJS branch when `module` and `exports` exist
  new Function('module', 'exports', 'define', src)(module, module.exports, undefined);
  return module.exports;
}

/**
 * An Arrow IPC stream of one field as #2371 §2.3 specifies it: one float64 column `value` with a validity bitmap,
 * and the `vcell.*` schema metadata.
 */
export function fieldStream(Arrow, values, metadata) {
  const vector = Arrow.vectorFromArray(values, new Arrow.Float64());
  const schema = new Arrow.Schema([new Arrow.Field('value', new Arrow.Float64(), true)],
    new Map(Object.entries(metadata).map(([k, v]) => [`vcell.${k}`, String(v)])));
  const batch = new Arrow.RecordBatch(schema, Arrow.makeData({
    type: new Arrow.Struct(schema.fields), length: vector.length, nullCount: 0, children: [vector.data[0]],
  }));
  return Arrow.tableToIPC(new Arrow.Table(schema, [batch]), 'stream');
}

/** An element table stream: int32 columns, in element order. */
export function int32TableStream(Arrow, columns) {
  const table = Arrow.tableFromArrays(Object.fromEntries(Object.entries(columns).map(([k, v]) => [k, Int32Array.from(v)])));
  return Arrow.tableToIPC(table, 'stream');
}
