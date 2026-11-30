#!/bin/bash

# This script is used to fix the generated Python REST client code

# Order of operations matters here, so we need to ensure that the imports are correctly handled.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
pushd "${SCRIPT_DIR}" || { echo "Failed to change directory to ${SCRIPT_DIR}"; exit 1; }
INIT_FILE="../python-restclient/vcell_client/models/__init__.py"

sed -i '' '/^from vcell_client.models.analytic_curve import AnalyticCurve$/d' $INIT_FILE && \
echo 'from vcell_client.models.analytic_curve import AnalyticCurve' >> $INIT_FILE

sed -i '' '/^from vcell_client.models.composite_curve import CompositeCurve$/d' $INIT_FILE && \
echo 'from vcell_client.models.composite_curve import CompositeCurve' >> $INIT_FILE

sed -i '' '/^from vcell_client.models.control_point_curve import ControlPointCurve$/d' $INIT_FILE && \
echo 'from vcell_client.models.control_point_curve import ControlPointCurve' >> $INIT_FILE

# Client identification (docs/api-style-guide.md 6.3): every generated ApiClient sends VCell-Client and
# VCell-Client-Version. The headers come from the hand-written vcell_client/client_identification.py
# (listed in .openapi-generator-ignore); this hooks it into the regenerated ApiClient.__init__.
API_CLIENT_FILE="../python-restclient/vcell_client/api_client.py"
python3 - "$API_CLIENT_FILE" <<'PYEOF' || { echo "Failed to add client identification to ${API_CLIENT_FILE}"; exit 1; }
import sys
path = sys.argv[1]
with open(path) as f:
    src = f.read()
hook = (
    "        self.client_side_validation = configuration.client_side_validation\n"
    "        # VCell client identification (added by tools/python-fix.sh)\n"
    "        from vcell_client.client_identification import identify\n"
    "        identify(self)\n"
)
anchor = "        self.client_side_validation = configuration.client_side_validation\n"
if "identify(self)" not in src:
    if src.count(anchor) != 1:
        sys.exit("ApiClient.__init__ anchor not found exactly once")
    src = src.replace(anchor, hook)
    with open(path, "w") as f:
        f.write(src)
PYEOF

popd
