#!/usr/bin/env bash
# needs: any
# what: a time plot at a point of a public spatial result (/api/v2 time-series query), then two variables at once.
# fixture: as spatial-viewer: 148580126:0 "Low Res Mesh size" (21 times), the 8.3.16 soak's small time-series run.
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="Ca_Release_Fink_etal_1999&2000"
APP="2DGeom uniform ER"
SIM="Low Res Mesh size"
SIM_ID=148580126
# A point inside the cytosol, in the image pane's own pixels at the viewer's opening zoom. The click is checked
# below by what the viewer says it hit, so a layout change shows up as a clear failure, not a wrong plot.
POINT_X=22
POINT_Y=20

step "server: the fixture's times"
ntimes=$(api_get "/api/v2/data/simulations/$SIM_ID/jobs/0/info" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["times"]))')
check_ge server.times "$ntimes" 2

step "open the results viewer"
close_documents
open_db_model "$MODEL" CURATED PUBLISHED UNCURATED
open_simulations "$DOC_WIN" "$APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SIM"
open_results "$DOC_WIN" "$SIM" 8000

step "pick a variable and a point in the cytosol"
act list "$($Q component "$RESULTS_WIN" JList1 | $Q get id)" Ca_cytosol
act click "$($Q component "$RESULTS_WIN" PointJButton | $Q get id)"
act clickat "$($Q component "$RESULTS_WIN" ImagePaneView | $Q get id)" "$POINT_X" "$POINT_Y"
act idle
info=$("$B" find --name InfoJlabel --window "$RESULTS_WIN" --showing | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(next((m.get("text") or "" for m in d if m.get("showing", True)), ""))')
check_match ui.point-in-cytosol "$info" 'Cytosol'

step "plot the point over time"
plot=$("$B" find --type JButton --text Plot --window "$RESULTS_WIN" | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(d[0]["id"] if d and d[0].get("enabled") else "")')
[ -n "$plot" ] || fail "the Plot button is missing or disabled after picking a point"
timer_start time-plot
button_menu "$plot" "Time"
wait_progress_done 120000
wait_window "Time Plot" 60000
TP=$WIN
wait_until 60000 "the time-series read" client_log_has "data v2 getTimeSeriesValues simulation $SIM_ID job 0: "
timer_stop time-plot 5000
client_timings
check_match ui.legend "$("$B" tree --window "$TP" --compact | grep -o 'Ca_cytosol at P\[0\]' | head -1)" 'Ca_cytosol at P\[0\]'

step "read the plotted values"
act click "$($Q component "$TP" DataButton | $Q get id)"
act idle
rows=$($Q table "$TP" PlotDataTable | $Q get rowCount)
check_eq ui.values-one-per-time "$rows" "$ntimes"

step "plot two variables"
ylist=$("$B" find --type JList --window "$TP" | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(max(d, key=lambda m: (m.get("list") or {}).get("size", 0))["id"] if d else "")')
[ -n "$ylist" ] || fail "no Y Axis list in the time plot"
timer_start time-plot-two
act list "$ylist" "Ca_cytosol,IP3_cytosol"
wait_until 60000 "a second time-series read" client_log_has "data v2 getTimeSeriesValues simulation $SIM_ID job 0: "
act idle
timer_stop time-plot-two 5000
client_timings
cols=$($Q table "$TP" PlotDataTable | python3 -c 'import json,sys; print(",".join(c for c in json.load(sys.stdin)["columns"] if c != "t"))')
check_eq ui.two-variables-plotted "$cols" "Ca_cytosol at P[0],IP3_cytosol at P[0]"

step "close"
close_documents
scenario_done
