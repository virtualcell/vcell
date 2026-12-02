"""
The data layer (`data.js`): its Node tests against a stub server and the grid builder's small-mesh tests, run once;
and, in each browser engine, the vendored Arrow reader loaded by the page as it will be for v2 responses.
"""
import shutil
import subprocess

import pytest

from conftest import WEBAPP


def test_js_unit_tests():
    """data.js against a stub server (credentials, problem types, Retry-After, 304s, Arrow and JSON) and grid.js on
    hand-made meshes. Not a browser test: it runs once, whatever `--engine` says."""
    node = shutil.which('node')
    if not node:
        pytest.fail('Node (22 or later) is needed for the JS tests of webapp-viewer')
    run = subprocess.run([node, '--test', 'test/js/data.test.mjs', 'test/js/grid.test.mjs'], cwd=WEBAPP,
                         capture_output=True, text=True)
    assert run.returncode == 0, run.stdout[-4000:] + run.stderr[-2000:]


def test_the_arrow_reader_loads_on_first_use_and_decodes_a_field(open_viewer):
    v = open_viewer('fv2d')
    # today's routes answer JSON only, so a rendered viewer has not loaded the reader
    assert v.page.evaluate('typeof globalThis.Arrow') == 'undefined'
    decoded = v.page.evaluate("""async () => {
        const data = await import(new URL('data.js', location.href).href);
        const Arrow = await data.loadArrow();
        const vector = Arrow.vectorFromArray([1.5, null, NaN, Infinity, -0], new Arrow.Float64());
        const schema = new Arrow.Schema([new Arrow.Field('value', new Arrow.Float64(), true)],
            new Map([['vcell.variable', 'Dex'], ['vcell.timeIndex', '2']]));
        const batch = new Arrow.RecordBatch(schema, Arrow.makeData({
            type: new Arrow.Struct(schema.fields), length: vector.length, nullCount: 0, children: [vector.data[0]] }));
        const bytes = Arrow.tableToIPC(new Arrow.Table(schema, [batch]), 'stream');
        const f = data.toFieldValues(data.decodeArrowStream(Arrow, bytes));
        return { variable: f.variable, timeIndex: f.timeIndex, values: Array.from(f.values, (x) => Object.is(x, -0) ? '-0' : String(x)),
                 missing: Array.from(f.missing) };
    }""")
    assert decoded == {'variable': 'Dex', 'timeIndex': 2, 'values': ['1.5', 'NaN', 'NaN', 'Infinity', '-0'],
                       'missing': [0, 1, 0, 0, 0]}
