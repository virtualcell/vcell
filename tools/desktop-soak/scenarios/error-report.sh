#!/usr/bin/env bash
# needs: any
# optin: error-report
# what: VCell's error dialog sends an error report (/api/v2/support/error-reports) when the user says Yes, and
#       the desktop says nothing more (it warns only when a report was not sent). This SENDS A REPORT to the site,
#       which mails it to VCell support, so it is opt-in (soak.sh --error-report) and runs only against the site
#       named in SOAK_ERROR_REPORT_HOST, never a real VCell site.
# fixture: none: the dialog is opened through the debug bridge (/errorReportDialog) with a test exception.
. "$(dirname "$0")/../lib/soak-lib.sh"

step "the site may receive a test report"
[ "${SOAK_ERROR_REPORT:-false}" = true ] || fail "opt-in: run with soak.sh --error-report"
case "${SOAK_API_HOST:-}" in
  ""|*.uchc.edu|*.uchc.edu:*|*vcell.org*|*vcell.cam*)
    fail "refusing to send an error report to '${SOAK_API_HOST:-?}': a real VCell site" ;;
esac
[ "${SOAK_ERROR_REPORT_HOST:-}" = "$SOAK_API_HOST" ] \
  || fail "SOAK_ERROR_REPORT_HOST ('${SOAK_ERROR_REPORT_HOST:-}') must name the site the desktop points at ('$SOAK_API_HOST')"
check site.allowed true "$SOAK_API_HOST"

step "open VCell's reportable error dialog"
SOAK_EXPECT_DIALOG='^Error$'
out=$("$B" errordialog "desktop soak $SOAK_RUN: a test error report, not a real problem" 2>&1)
printf '%s' "$out" | grep -q '"ok": *true' \
  || fail "this client's bridge cannot open the dialog (no /errorReportDialog: a build before it?): $(printf '%s' "$out" | head -c 300)"
expect_dialog '^Error$' 20000
buttons=$("$B" dialogs | python3 -c '
import json, sys
for d in json.load(sys.stdin)["dialogs"]:
    if d["id"] == sys.argv[1]: print("|".join(b["text"] for b in d["buttons"]))' "$DIALOG_ID")
check_match ui.offers-to-send "$buttons" '(^|\|)Yes(\||$)'

step "send it"
timer_start error-report-sent
act answer "$DIALOG_ID" Yes
# Sent: the dialog closes and nothing follows (the client logs success only at info, below its WARN root). Not
# sent: a "Warning" says so (DialogUtils.REPORT_NOT_SENT), and the client logs "failed to send error message".
deadline=$(( $(now_ms) + 30000 )); warning=""
while [ "$(now_ms)" -lt "$deadline" ]; do
  warning=$($Q modal-dialogs "$SOAK_ALLOWED_DIALOGS" | python3 -c '
import json, sys
d = [x for x in json.load(sys.stdin) if "could not be sent" in str(x.get("message"))]
print(json.dumps(d[0]) if d else "")')
  [ -n "$warning" ] && break
  client_log_has "failed to send error (report|message)" && break
  sleep 0.5
done
timer_stop error-report-sent 10000
if [ -n "$warning" ]; then
  "$B" answer "$(printf '%s' "$warning" | $Q get id)" OK >/dev/null 2>&1
  check ui.report-sent false "the desktop says: $(printf '%s' "$warning" | $Q get message)"
fi
client_log_has "failed to send error (report|message)" && check ui.report-sent false "the client logged that the report failed: $($Q log-since "$SOAK_MARK" | grep -E "failed to send error" | tail -1)"
check ui.report-sent true "no not-sent warning within 30 s"
SOAK_EXPECT_DIALOG=""
scenario_done
