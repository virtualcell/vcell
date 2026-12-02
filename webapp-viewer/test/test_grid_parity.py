"""
The browser's grid builder (`grid.js`) against today's `/grid`, fixture by fixture (the hosted viewer design's HV-4,
§7 item 3): vcell-client's `GridGoldenWriter` writes each finite-volume fixture's mesh tables and the grid the field
viewer server answers for each domain; `test/js/grid-parity.test.mjs` builds every grid in Node from the tables and
compares it element by element. Not a browser test: it runs once, whatever `--engine` says.
"""
import os
import re
import shutil
import subprocess

import pytest

from conftest import WEBAPP

FIXTURES = ('fv2d', 'fv3d', 'fvMembrane3d', 'fvHybrid')


def node():
    path = shutil.which('node')
    if not path:
        pytest.fail('Node (22 or later) is needed for the JS tests of webapp-viewer')
    return path


def test_grid_js_builds_todays_grid_exactly(java_classpath, tmp_path):
    golden = tmp_path / 'grid-golden'
    subprocess.run(['java', '-cp', java_classpath, 'org.vcell.client.viz.GridGoldenWriter', str(golden)],
                   check=True, capture_output=True, text=True)
    assert sorted(p.stem for p in golden.glob('*.json')) == sorted(FIXTURES)
    run = subprocess.run([node(), '--test', 'test/js/grid-parity.test.mjs'], cwd=WEBAPP, capture_output=True, text=True,
                         env={**os.environ, 'VCELL_GRID_GOLDEN_DIR': str(golden)})
    assert run.returncode == 0, run.stdout[-4000:] + run.stderr[-2000:]
    # every fixture's every domain ran, and none was skipped
    passed = int(re.search(r'^ℹ pass (\d+)$', run.stdout, re.M).group(1))
    skipped = int(re.search(r'^ℹ skipped (\d+)$', run.stdout, re.M).group(1))
    assert skipped == 0 and passed >= 1 + 3 + 3 + 3 + 1, run.stdout[-4000:]

