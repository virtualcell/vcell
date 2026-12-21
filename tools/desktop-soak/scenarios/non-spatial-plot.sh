#!/usr/bin/env bash
# needs: any
# what: open a public non-spatial (ODE) result; the plot and its table come from /api/v2 and match the server's
#       own description of the result (rows = times, columns = variables + time).
# fixture: Tutorial_FRAPbinding (tutorial, public), app "Compartmental", sim "Simulation0" = 233649114:0
#          (255 times, 10 variables).
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="Tutorial_FRAPbinding"
APP="Compartmental"
SIM="Simulation0"
SIM_ID=233649114

step "server: the fixture's results"
info=$(api_get "/api/v2/data/simulations/$SIM_ID/jobs/0/info")
check_eq server.format "$(printf '%s' "$info" | $Q get format)" nonspatial
ntimes=$(printf '%s' "$info" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["times"]))')
nvars=$(printf '%s' "$info" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["variables"]))')

step "open the model from the database"
close_documents
timer_start open-model
open_db_model "$MODEL" TUTORIAL
timer_stop open-model 30000

step "open the results"
open_simulations "$DOC_WIN" "$APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SIM"
open_results "$DOC_WIN" "$SIM" 6000
wait_until 30000 "the ODE data read" client_log_has "data v2 getODEData simulation $SIM_ID job 0: "
client_timings
ode_line=$($Q log-since "$SOAK_MARK" | grep "data v2 getODEData simulation $SIM_ID job 0: " | tail -1)
check_match ui.client-read-all-rows "$ode_line" "\\($ntimes rows, "

step "the table holds the whole result"
table=$($Q table "$RESULTS_WIN" PlotDataTable)
check_eq ui.rows-one-per-time "$(printf '%s' "$table" | $Q get rowCount)" "$ntimes"
check_ge ui.columns-time-and-a-variable "$(printf '%s' "$table" | $Q get columnCount)" 2
last=$("$B" readcell "$(printf '%s' "$table" | $Q get id)" -1 0 | $Q get value)
check_match ui.last-time-is-the-end "$last" "^$(printf '%s' "$info" | python3 -c 'import json,sys; t=json.load(sys.stdin)["times"][-1]; print(("%g" % t).split(".")[0])')"

step "close"
close_documents
scenario_done
