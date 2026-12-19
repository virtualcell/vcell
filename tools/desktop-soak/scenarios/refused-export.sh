#!/usr/bin/env bash
# needs: signed-out
# what: an export started signed out ends in a message, never silence or a hang: a dialog within 20 s (hard
#       check); whether it names the export and offers a sign-in is recorded as a note. (The merged-dataset and
#       non-simulation-export refusals have no desktop path that reaches them; the facades' unit tests cover them:
#       SimulationDataV2FacadeTest, ExportsV2FacadeTest.)
# fixture: FRAP2 (public), as the exports scenario. Run it in a fresh client: the first refused export of a
#          session is the one that matters (later ones are refused before any request).
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="FRAP2"
APP="Two components"
SIM="APC_FRAP"

step "open the results viewer's export tab"
close_documents
open_db_model "$MODEL" PUBLISHED CURATED UNCURATED
open_simulations "$DOC_WIN" "$APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SIM"
open_results "$DOC_WIN" "$SIM" 10000
act tab "$($Q component "$RESULTS_WIN" JTabbedPane1 | $Q get id)" "Export Data"

step "start a CSV export signed out: the refusal is shown"
act combo "$($Q component "$RESULTS_WIN" JComboBox1 | $Q get id)" "Comma delimited ASCII files (*.csv)"
act check "$($Q component "$RESULTS_WIN" ObservablesCheckboxSelectionListPane | $Q get id)" APC_Cell
act click "$($Q component "$RESULTS_WIN" JRadioButtonSlice | $Q get id)"
SOAK_EXPECT_DIALOG='.*'
act click "$($Q component "$RESULTS_WIN" JButtonExport | $Q get id)" --wait newWindow --timeout 20000
expect_dialog 'Ascii Settings' 20000
timer_start export-refusal-shown
act answer "$DIALOG_ID" OK
wait_refusal export export
timer_stop export-refusal-shown 5000
SOAK_EXPECT_DIALOG=""

step "close"
close_documents
scenario_done
