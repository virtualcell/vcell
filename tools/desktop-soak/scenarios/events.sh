#!/usr/bin/env bash
# needs: signed-in
# what: a run's status changes reach the desktop by themselves (the /api/v2 event feed): after Run, the
#       simulation's status moves on to completed with no action taken, and each change is timed.
# fixture: the soak's own model, as run-control (one more short run).
. "$(dirname "$0")/../lib/soak-lib.sh"

[ "${SOAK_FORCE:-}" = 1 ] || require_signed_in

step "open the soak's model from my models"
close_documents
ensure_run_model
open_simulations "$DOC_WIN" "$SOAK_RUN_APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SOAK_RUN_SIM"

step "run it, and watch the status arrive"
run_and_watch "$DOC_WIN" 600000
states=$(printf '%s' "$RUN_STATES" | grep -c .)
first_ms=$(printf '%s' "$RUN_STATES" | sed -n 2p | cut -d' ' -f1)
# the first change after Run, and the completion, as timings (compare.py follows them across releases)
if [ -n "$first_ms" ]; then
  emit timing "\"name\": \"event-first-status-change\", \"source\": \"wall\", \"ms\": $first_ms, \"budgetMs\": 15000, \"withinBudget\": $([ "$first_ms" -le 15000 ] && echo true || echo false), \"step\": $(jq_str "$SOAK_STEP")"
fi
emit timing "\"name\": \"event-completed\", \"source\": \"wall\", \"ms\": $RUN_MS, \"budgetMs\": 120000, \"withinBudget\": $([ "$RUN_MS" -le 120000 ] && echo true || echo false), \"step\": $(jq_str "$SOAK_STEP")"
check_ge ui.status-changes-seen "$states" 2
check_match ui.final-status "$(sim_status)" '^completed'
note ui.status-sequence true "$(printf '%s' "$RUN_STATES" | tr '\n' ';')"

step "close"
close_documents
scenario_done
