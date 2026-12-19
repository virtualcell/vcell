#!/usr/bin/env bash
# needs: any
# what: find a public BioModel through the welcome window's search and open it from the database; the document
#       window shows the model the server describes (its owner and its applications).
# fixture: Ca_Release_Fink_etal_1999&2000 (148700996, curated, public, owner CMC, 3 applications).
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="Ca_Release_Fink_etal_1999&2000"
MODEL_ID=148700996

step "server: the model's summary"
summary=$(api_get "/api/v1/bioModel/$MODEL_ID/summary")
owner=$(printf '%s' "$summary" | $Q get version.owner.userName)
apps=$(printf '%s' "$summary" | python3 -c 'import json,sys; print("|".join(sorted(json.load(sys.stdin)["summary"]["simulationContextNames"])))')
check_eq server.model-name "$(printf '%s' "$summary" | $Q get version.name)" "$MODEL"

step "search for it and open it"
close_documents
timer_start open-model
open_db_model "$MODEL" CURATED PUBLISHED UNCURATED
timer_stop open-model 30000
client_timings

step "the window shows the server's model"
check_match ui.owner "$($Q component "$DOC_WIN" StatusBarOwner | $Q get text)" "^Owned by $owner"
shown=$($Q tree-rows "$DOC_WIN" bioModelEditorTree | python3 -c '
import json, sys
print("|".join(sorted(json.loads(l)["text"] for l in sys.stdin if json.loads(l).get("userType") == "SimulationContext")))')
check_eq ui.applications "$shown" "$apps"
check_match ui.title "$(newest_window "BIOMODEL: $MODEL (")" '^c[0-9]+$'

step "close"
close_documents
scenario_done
