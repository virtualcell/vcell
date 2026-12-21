#!/usr/bin/env bash
# needs: signed-in
# what: export a public spatial result as CSV and as an animated GIF over /api/v2, through to the file the desktop
#       downloads and saves; each file is checked (a zip of one CSV table per time; a GIF image).
# fixture: FRAP2 (owner Education, public), app "Two components", sim "APC_FRAP" = 84241070:0, variable APC_Cell,
#          current slice, all 26 times: the 8.3.16 soak's export fixture.
# budgets: from the 8.3.16 dev medians (CSV 22.6 s, animated GIF 1.7 s, from the settings' OK to the file on
#          disk), rounded up to leave a slow day room; compare.py flags a regression against a baseline run.
. "$(dirname "$0")/../lib/soak-lib.sh"

MODEL="FRAP2"
APP="Two components"
SIM="APC_FRAP"
SIM_ID=84241070
VARIABLE="APC_Cell"
EXPORT_DIR="$SOAK_OUT/exports"
mkdir -p "$EXPORT_DIR"

[ "${SOAK_FORCE:-}" = 1 ] || require_signed_in

step "server: the fixture's results"
ntimes=$(api_get "/api/v2/data/simulations/$SIM_ID/jobs/0/info" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["times"]))')
check_ge server.times "$ntimes" 2

step "open the results viewer's export tab"
close_documents
open_db_model "$MODEL" PUBLISHED CURATED UNCURATED
open_simulations "$DOC_WIN" "$APP"
select_simulation "$DOC_WIN" "$SIM_TABLE" "$SIM"
open_results "$DOC_WIN" "$SIM" 10000
act tab "$($Q component "$RESULTS_WIN" JTabbedPane1 | $Q get id)" "Export Data"

# export <label> <format combo item> <file name> <budget-ms>
export_one() {
  local label="$1" item="$2" file="$EXPORT_DIR/$3" budget="$4"
  rm -f "$file"

  step "export $label: settings"
  act combo "$($Q component "$RESULTS_WIN" JComboBox1 | $Q get id)" "$item"
  act check "$($Q component "$RESULTS_WIN" ObservablesCheckboxSelectionListPane | $Q get id)" "$VARIABLE"
  act click "$($Q component "$RESULTS_WIN" JRadioButtonSlice | $Q get id)"
  wait_enabled JButtonExport "$RESULTS_WIN" 10000
  SOAK_EXPECT_DIALOG='Settings|Export Information'
  act click "$($Q component "$RESULTS_WIN" JButtonExport | $Q get id)" --wait newWindow --timeout 20000
  # one or more settings dialogs ("Ascii Settings"; "Movie Settings", whose button is "Continue..."), and for a movie
  # a summary to confirm ("Export Information", OK)
  expect_dialog 'Settings' 20000
  local guard=0 button
  while [ -n "$DIALOG_ID" ] && [ $guard -lt 4 ]; do
    button=$("$B" dialogs | python3 -c '
import json, sys
for d in json.load(sys.stdin)["dialogs"]:
    if d["id"] == sys.argv[1]:
        names = [b["text"] for b in d["buttons"] if b.get("enabled", True)]
        print(next((n for n in ("OK", "Continue...", "Continue") if n in names), "")); break' "$DIALOG_ID")
    [ -n "$button" ] || fail "settings dialog $DIALOG_ID offers neither OK nor Continue"
    timer_start "export-$label"
    act answer "$DIALOG_ID" "$button"
    DIALOG_ID=""
    sleep 1
    DIALOG_ID=$("$B" dialogs | python3 -c '
import json, sys
# the newest first: the movie summary (Export Information) opens over the still-open Movie Settings
for d in reversed(json.load(sys.stdin)["dialogs"]):
    if d.get("modal") and any(t in str(d.get("title")) for t in ("Settings", "Export Information")):
        print(d["id"]); break')
    guard=$((guard + 1))
  done
  SOAK_EXPECT_DIALOG=""

  step "export $label: the server's file arrives and is saved"
  # The desktop follows the export over the event feed, downloads the file when it completes, then asks where to
  # save it: that file chooser is the sign the server's part is done.
  local wait_ms="${SOAK_EXPORT_WAIT_MS:-300000}" deadline chooser=""
  deadline=$(( $(now_ms) + wait_ms ))
  while [ "$(now_ms)" -lt "$deadline" ]; do
    chooser=$("$B" find --type JFileChooser 2>/dev/null | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(next((m["id"] for m in d if m.get("showing", True)), ""))' 2>/dev/null)
    [ -n "$chooser" ] && break
    SOAK_EXPECT_DIALOG='^(Save|Open|Export).*' no_unexpected_dialog
    sleep 0.25
  done
  [ -n "$chooser" ] || fail "no save dialog within $((wait_ms / 1000)) s of starting the $label export"
  SOAK_EXPECT_DIALOG='.*'
  act choosefile "$chooser" "$file"
  SOAK_EXPECT_DIALOG=""
  wait_until 60000 "$file on disk" test -s "$file"
  timer_stop "export-$label" "$budget"
  client_timings
  check_ge "file.$label.bytes" "$(wc -c < "$file" | tr -d ' ')" 100
}

export_one csv "Comma delimited ASCII files (*.csv)" "frap2-apc.zip" 30000
entries=$(python3 -c '
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
print(sum(1 for n in z.namelist() if n.lower().endswith(".csv")))' "$EXPORT_DIR/frap2-apc.zip" 2>&1)
check_eq file.csv.tables-one-per-time "$entries" "$ntimes"

export_one animated-gif "Animated GIF files (*.gif)" "frap2-apc.gif" 8000
check_eq file.animated-gif.magic "$(head -c 6 "$EXPORT_DIR/frap2-apc.gif")" "GIF89a"

step "the export monitor lists both"
rows=$($Q table "$RESULTS_WIN" ScrollPaneTable | $Q get rowCount)
check_ge ui.export-monitor-rows "$rows" 2

step "close"
close_documents
scenario_done
