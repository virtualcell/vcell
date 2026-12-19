#!/usr/bin/env bash
# needs: any
# what: open a public spatial result from the database; the viewer reads the mesh and a field over /api/v2, then
#       another variable and another time.
# fixture: Ca_Release_Fink_etal_1999&2000 (curated, public), app "2DGeom uniform ER", sim "Low Res Mesh size"
#          = 148580126:0 (2D, 1,280 volume elements, 21 times, 59 variables); the 8.3.16 soak's fixture.
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="Ca_Release_Fink_etal_1999&2000"
APP="2DGeom uniform ER"
SIM="Low Res Mesh size"
SIM_ID=148580126

step "server: the fixture's results exist"
info=$(api_get "/api/v2/data/simulations/$SIM_ID/jobs/0/info")
check_eq server.results-final "$(printf '%s' "$info" | $Q get resultsFinal)" true
last_time=$(printf '%s' "$info" | python3 -c 'import json,sys; print(int(json.load(sys.stdin)["times"][-1]))')

step "open the model from the database"
close_documents
timer_start open-model
open_db_model "$MODEL" CURATED PUBLISHED UNCURATED
timer_stop open-model 30000

step "select the simulation"
open_simulations "$DOC_WIN" "$APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SIM"
check_eq ui.results-column "$("$B" readcell "$SIM_TABLE" "$SIM_ROW" Results | $Q get value)" yes

step "open the results viewer (mesh and first field)"
open_results "$DOC_WIN" "$SIM" 8000
wait_until 30000 "the mesh read" client_log_has "data v2 getMesh simulation $SIM_ID job 0: "
wait_until 30000 "the first field read" client_log_has "data v2 getSimDataBlock .* simulation $SIM_ID job 0: "
client_timings
check_eq ui.time-slider-end "$($Q component "$RESULTS_WIN" JLabelMax | $Q get text)" "$last_time"
check_ge ui.variables-listed "$($Q component "$RESULTS_WIN" JList1 | $Q get list.size)" 10

step "show another variable"
timer_start field-variable
act list "$($Q component "$RESULTS_WIN" JList1 | $Q get id)" Ca_cytosol
wait_until 30000 "the Ca_cytosol field read" client_log_has "data v2 getSimDataBlock Ca_cytosol t=0.0 simulation $SIM_ID job 0: "
timer_stop field-variable 3000
client_timings
check_match ui.range-max-is-a-number "$($Q component "$RESULTS_WIN" MaxRangeJLabel | $Q get text)" '^-?[0-9.]+([eE][-+]?[0-9]+)?$'

step "move to the last time"
timer_start field-time
act slider "$($Q component "$RESULTS_WIN" JSliderTime | $Q get id)" max
wait_until 30000 "the Ca_cytosol field at the last time" client_log_has "data v2 getSimDataBlock Ca_cytosol t=$last_time(\\.0)? simulation $SIM_ID job 0: "
timer_stop field-time 3000
client_timings
check_match ui.time-shown "$($Q component "$RESULTS_WIN" JTextField1 | $Q get text)" "^$last_time(\\.0+)?$"

step "close"
close_documents
scenario_done
