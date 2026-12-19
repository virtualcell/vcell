#!/usr/bin/env bash
# needs: signed-out
# what: a dictionary (reaction) search started signed out ends in a message, never silence or a hang: a dialog
#       within 20 s (hard check); whether it names the search and offers a sign-in is recorded as a note.
# fixture: none saved: a new, unsaved BioModel, closed without saving.
. "$(dirname "$0")/../lib/soak-lib.sh"

step "open the reaction search from a new BioModel's diagram"
close_documents
open_reaction_search

step "search signed out: the refusal is shown"
SOAK_EXPECT_DIALOG='.*'
act settext "$("$B" find --type JTextField --window "$SEARCH_WIN" --showing | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(d[0]["id"] if d else "")')" ATP
timer_start dictionary-refusal-shown
act click "$("$B" find --type JButton --text Search --window "$SEARCH_WIN" | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(d[0]["id"] if d else "")')"
wait_refusal dictionary search
timer_stop dictionary-refusal-shown 5000
SOAK_EXPECT_DIALOG=""
act click "$($Q component "$SEARCH_WIN" JButtonClose | $Q get id)"

step "close (the new BioModel is not saved)"
close_documents
scenario_done
