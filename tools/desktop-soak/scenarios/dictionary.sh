#!/usr/bin/env bash
# needs: signed-in
# what: the reaction search (the dictionary, /api/v2/dictionary) finds reactions for a common term, and shows a
#       found reaction's details.
# fixture: none saved: a new, unsaved BioModel, closed without saving at the end.
. "$(dirname "$0")/../lib/soak-lib.sh"

TERM_SEARCHED="${SOAK_DICTIONARY_TERM:-ATP}"

[ "${SOAK_FORCE:-}" = 1 ] || require_signed_in

step "open the reaction search from a new BioModel's diagram"
close_documents
open_reaction_search

step "search for '$TERM_SEARCHED'"
field=$("$B" find --type JTextField --window "$SEARCH_WIN" --showing | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(d[0]["id"] if d else "")')
search=$("$B" find --type JButton --text Search --window "$SEARCH_WIN" | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(d[0]["id"] if d else "")')
{ [ -n "$field" ] && [ -n "$search" ]; } || fail "no search field or Search button in the reaction search"
act settext "$field" "$TERM_SEARCHED"
timer_start dictionary-search
act click "$search"
wait_progress_done 120000
wait_until 60000 "reactions listed" sh -c "$Q component '$SEARCH_WIN' ReactionsJList | python3 -c 'import json,sys; sys.exit(0 if json.load(sys.stdin)[\"list\"][\"size\"] > 0 else 1)'"
timer_stop dictionary-search 10000
found=$($Q component "$SEARCH_WIN" ReactionsJList | $Q get list.size)
check_ge ui.reactions-found "$found" 1

step "show the first reaction's details"
timer_start dictionary-details
act list "$($Q component "$SEARCH_WIN" ReactionsJList | $Q get id)" 0-0
wait_progress_done 60000
wait_until 30000 "the reaction's details" sh -c "$Q component '$SEARCH_WIN' ParameterNamesJList | python3 -c 'import json,sys; sys.exit(0 if json.load(sys.stdin)[\"list\"][\"size\"] > 0 else 1)'"
timer_stop dictionary-details 10000
check_ge ui.reaction-details "$($Q component "$SEARCH_WIN" ParameterNamesJList | $Q get list.size)" 1

step "close (the new BioModel is not saved)"
act click "$($Q component "$SEARCH_WIN" JButtonClose | $Q get id)"
close_documents
scenario_done
