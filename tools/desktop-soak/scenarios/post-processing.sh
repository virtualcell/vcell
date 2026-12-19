#!/usr/bin/env bash
# needs: any
# what: the results viewer's "Post Processing Stats Data" tab reads a public result's post-processing over /api/v2
#       (P1); the statistics listed and the values per time match the server's.
# fixture: Tutorial_FRAP (tutorial, public), app "FRAP", sim "FRAP" = 233648463:0 (61 post-processing times,
#          4 statistics); the 8.3.15/8.3.16 soak's P1 fixture.
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="Tutorial_FRAP"
APP="FRAP"
SIM="FRAP"
SIM_ID=233648463

step "server: the fixture's post-processing"
pp=$(api_get "/api/v2/data/simulations/$SIM_ID/jobs/0/post-processing")
ntimes=$(printf '%s' "$pp" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["times"]))')
nstats=$(printf '%s' "$pp" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["statistics"]))')
check_ge server.statistics "$nstats" 1

step "open the results viewer"
close_documents
open_db_model "$MODEL" TUTORIAL
open_simulations "$DOC_WIN" "$APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SIM"
open_results "$DOC_WIN" "$SIM" 10000

step "open the post-processing statistics"
timer_start post-processing-stats
act tab "$($Q component "$RESULTS_WIN" JTabbedPane1 | $Q get id)" "Post Processing Stats Data"
wait_until 30000 "the post-processing read" client_log_has "data v2 DataProcessingOutputInfoOP simulation $SIM_ID job 0: "
act idle
timer_stop post-processing-stats 4000
client_timings
listed=$("$B" find --type JList --window "$RESULTS_WIN" --showing | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(max([(m.get("list") or {}).get("size", 0) for m in d if m.get("showing", True)] or [0]))')
check_eq ui.statistics-listed "$listed" "$nstats"

step "read the values"
act click "$($Q component "$RESULTS_WIN" DataButton | $Q get id)"
act idle
check_eq ui.values-one-per-time "$($Q table "$RESULTS_WIN" PlotDataTable | $Q get rowCount)" "$ntimes"

step "close"
close_documents
scenario_done
