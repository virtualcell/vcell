#!/usr/bin/env bash
# needs: signed-in
# what: run a small simulation on the site (/api/v2 run control), see it complete, and open its results.
# fixture: the soak's own model in the signed-in account, a copy of Tutorial_FRAPbinding saved as
#          desktop_soak_run_control the first time (SOAK_RUN_MODEL), app "Compartmental", sim "Simulation0":
#          a 30 s ODE run of a few seconds' compute. One run per soak.
. "$(dirname "$0")/../lib/soak-lib.sh"

[ "${SOAK_FORCE:-}" = 1 ] || require_signed_in

step "open the soak's model from my models"
close_documents
ensure_run_model
open_simulations "$DOC_WIN" "$SOAK_RUN_APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SOAK_RUN_SIM"

step "run it and see it complete"
timer_start run-to-completed
run_and_watch "$DOC_WIN" 600000
timer_stop run-to-completed 120000
wait_until 30000 "the Results column to say yes" sh -c "[ \"\$('$B' readcell '$SIM_TABLE' '$SIM_ROW' Results | $Q get value)\" = yes ]"
check ui.results-column true yes

step "open its results"
# whether the table kept the selection through the run is recorded, not required (lost once on dev, 8.3.19.01, in the
# run that had just saved the model with Save As; kept in the next)
sel=$($Q table "$DOC_WIN" SimulationsTable | $Q get selectedRow)
note ui.selection-kept-through-run "$([ "$sel" = "$SIM_ROW" ] && echo true || echo false)" "selected row after the run: ${sel:-none}"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SOAK_RUN_SIM"
open_results "$DOC_WIN" "$SOAK_RUN_SIM" 10000
wait_until 30000 "the ODE data read" client_log_has "data v2 getODEData simulation [0-9]+ job 0: "
client_timings
check_ge ui.result-rows "$($Q table "$RESULTS_WIN" PlotDataTable | $Q get rowCount)" 2

step "close"
close_documents
scenario_done
