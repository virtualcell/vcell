#!/usr/bin/env bash
# needs: any
# what: every non-spatial result shape but plain ODE, from one public model, read over /api/v2 and checked against the
#       server: a SpringSaLaD batch (D7: the 7 batch tables, the Langevin Clusters tab, the trajectory), a SpringSaLaD
#       single run (no batch read beyond the info, the trajectory), and an NFSim run (its output species).
# fixture: Actin-SpringSaLaD-with-batch (owner schaff, public; BioModel 333024479, a copy of M. Blinov's
#          Actin-SpringSaLaD). Application1 (SpringSaLaD): "10 molecules batch" = 333022406:0 (20 runs, all 7 batch
#          tables), "10 molecules" = 333024475:0 (one run). Application0 (rule-based): "Simulation0" = 333022397:0
#          (NFSim, 3 output species). Re-saving the model can give its simulations new keys: update them here.
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="Actin-SpringSaLaD-with-batch"
BATCH_SIM="10 molecules batch"; BATCH_ID=333022406
SINGLE_SIM="10 molecules";      SINGLE_ID=333024475
NFSIM_SIM="Simulation0";        NFSIM_ID=333022397

# tabs <window>: the titles of the window's showing tabbed pane, comma-separated
tabs() {
  "$B" find --window "$1" --showing --type JTabbedPane | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(",".join((d[0].get("tabs") or {}).get("titles", [])) if d else "")'
}
# tabs_id <window>: the id of the window's showing tabbed pane
tabs_id() { "$B" find --window "$1" --showing --type JTabbedPane | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(d[0]["id"] if d else "")'; }
# showing_table <window>: the first showing table's rowCount, columnCount and first row, as JSON
showing_table() { "$B" find --window "$1" --showing --type JTable | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
t = d[0]["table"] if d and d[0].get("table") else {}
print(json.dumps({"rowCount": t.get("rowCount", 0), "columnCount": t.get("columnCount", 0), "id": d[0]["id"] if d else "",
                  "first": (t.get("cells") or [[]])[0]}))'; }
# v2_line <read> <simulation id>: the client's last timing line for that read of that simulation, since this step
v2_line() { $Q log-since "$SOAK_MARK" | grep "data v2 $1 simulation $2 job 0: " | tail -1; }
# server_rows <simulation id> <table>: the rows of one of the server's non-spatial tables
server_rows() { api_get "/api/v2/data/simulations/$1/jobs/0/tables/$2" | python3 -c '
import json, sys; c = json.load(sys.stdin)["columns"]; print(len(c[0]["values"]))'; }

step "server: the fixture's results"
batch_tables=$(api_get "/api/v2/data/simulations/$BATCH_ID/jobs/0/info" | python3 -c '
import json, sys; print(",".join(t for t in json.load(sys.stdin)["outputs"]["tables"] if t != "values"))')
check_eq server.batch-tables "$batch_tables" "mean,min,max,std-dev,cluster-counts,cluster-mean,cluster-overall"
cluster_rows=$(server_rows "$BATCH_ID" cluster-counts)
first_singletons=$(api_get "/api/v2/data/simulations/$BATCH_ID/jobs/0/tables/cluster-counts" | python3 -c '
import json, sys
c = {x["name"]: x["values"] for x in json.load(sys.stdin)["columns"]}; print("%g" % c["1"][0])')
single_tables=$(api_get "/api/v2/data/simulations/$SINGLE_ID/jobs/0/info" | python3 -c '
import json, sys; print(",".join(json.load(sys.stdin)["outputs"]["tables"]))')
check_eq server.single-run-has-no-batch "$single_tables" "values"
nspecies=$(api_get "/api/v2/data/simulations/$NFSIM_ID/jobs/0/nfsim-species" | python3 -c '
import json, sys; print(len(json.load(sys.stdin)["species"]))')
check_ge server.nfsim-species "$nspecies" 1

step "open the model from the database"
close_documents
timer_start open-model
open_db_model "$MODEL" UNCURATED PUBLISHED CURATED
timer_stop open-model 30000

step "the batch: its tables, its clusters and its trajectory"
open_simulations "$DOC_WIN" Application1
select_simulation "$DOC_WIN" "$SIM_TABLE" "$BATCH_SIM"
open_results "$DOC_WIN" "$BATCH_SIM" 10000
wait_until 30000 "the batch read" client_log_has "data v2 getLangevinBatchResultSet simulation $BATCH_ID job 0: "
wait_until 30000 "the trajectory read" client_log_has "data v2 getLangevinTrajectory simulation $BATCH_ID job 0: "
client_timings
check_match ui.batch-read-every-table "$(v2_line getLangevinBatchResultSet "$BATCH_ID")" "\\(7 batch tables\\)"
check_match ui.batch-trajectory-read "$(v2_line getLangevinTrajectory "$BATCH_ID")" "\\([1-9][0-9]* frames\\)"
check_eq ui.batch-tabs "$(tabs "$RESULTS_WIN")" "View Data,Langevin Clusters,3D Trajectory"
label=$("$B" find --window "$RESULTS_WIN" --showing --type JLabel | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(next((m.get("text", "") for m in d if m.get("name") == "BottomLabel"), ""))')
check_match ui.batch-says-its-runs "$label" "\\[[0-9]+ jobs\\]"
act tab "$(tabs_id "$RESULTS_WIN")" "Langevin Clusters"
act idle
act click "$($Q component "$RESULTS_WIN" DataButton | $Q get id)"
act idle
clusters=$(showing_table "$RESULTS_WIN")
check_eq ui.cluster-counts-one-row-per-time "$(printf '%s' "$clusters" | $Q get rowCount)" "$cluster_rows"
check_eq ui.cluster-counts-first-value "$(printf '%s' "$clusters" | python3 -c 'import json,sys; print(json.load(sys.stdin)["first"][1])')" "$first_singletons"

step "a single run: no batch, its values and its trajectory"
open_simulations "$DOC_WIN" Application1
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SINGLE_SIM"
open_results "$DOC_WIN" "$SINGLE_SIM" 10000
wait_until 30000 "the trajectory read" client_log_has "data v2 getLangevinTrajectory simulation $SINGLE_ID job 0: "
client_timings
check_match ui.single-no-batch-tables "$(v2_line getLangevinBatchResultSet "$SINGLE_ID")" "\\(no batch tables\\)"
check_match ui.single-values-read "$(v2_line getODEData "$SINGLE_ID")" "\\($(server_rows "$SINGLE_ID" values) rows, "
check_eq ui.single-tabs "$(tabs "$RESULTS_WIN")" "View Data,3D Trajectory"

step "an NFSim run: its output species"
open_simulations "$DOC_WIN" Application0
select_simulation "$DOC_WIN" "$SIM_TABLE" "$NFSIM_SIM"
open_results "$DOC_WIN" "$NFSIM_SIM" 10000
wait_until 30000 "the species read" client_log_has "data v2 getNFSimMolecularConfigurations simulation $NFSIM_ID job 0: "
client_timings
check_match ui.nfsim-species-read "$(v2_line getNFSimMolecularConfigurations "$NFSIM_ID")" "\\($nspecies species\\)"
check_match ui.nfsim-values-read "$(v2_line getODEData "$NFSIM_ID")" "\\($(server_rows "$NFSIM_ID" values) rows, "
check_eq ui.nfsim-tabs "$(tabs "$RESULTS_WIN")" "View Data,Output Species"

step "close"
close_documents
scenario_done
