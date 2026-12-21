#!/usr/bin/env bash
# needs: signed-in
# what: the desktop names the signed-in user (from /api/v2/users/me) where a person looks for it: the welcome
#       window's greeting, a document window's status bar; and the user's simulation jobs list opens.
# fixture: none.
. "$(dirname "$0")/../lib/soak-lib.sh"

[ "${SOAK_FORCE:-}" = 1 ] || require_signed_in

step "the client's own session"
user=$("$B" session | $Q get user)
check_match session.user "$user" '.'

step "the welcome window greets the user"
close_documents
welcome_window
check_eq ui.welcome-greeting "$($Q component "$WELCOME_WIN" WelcomeGreeting | $Q get text)" "Welcome, $user"

step "a document window's status bar names the user"
act click "$($Q component "$WELCOME_WIN" WelcomeBIOMODEL | $Q get id)" --wait newWindow --timeout 60000
wait_progress_done 60000
wait_window "BIOMODEL: BioModel" 60000
check_match ui.status-bar-user "$($Q component "$WIN" JProgressBarConnection | $Q get tooltip)" "User: $user\$"
# signed in, the status bar's Sign in button is hidden (DocumentWindow.getSignInButton); it keeps its signed-out text
check_eq ui.sign-in-button-hidden "$($Q component "$WIN" StatusBarSignIn | $Q get showing)" "false"

step "my simulation jobs open"
timer_start simulation-jobs
SOAK_EXPECT_DIALOG='.*'
act menu "Account>View Simulation Jobs" "$WIN" --wait newWindow --timeout 60000
SOAK_EXPECT_DIALOG=""
wait_progress_done 60000
no_unexpected_dialog
jobs_win=$(printf '%s' "$ACT_OUT" | python3 -c '
import json, sys
d = json.load(sys.stdin)
w = [x for x in d.get("newWindows", []) if "WORKING" not in str(x.get("title"))]
print(w[-1]["id"] if w else "")')
[ -n "$jobs_win" ] || fail "Account > View Simulation Jobs opened no window"
timer_stop simulation-jobs 10000
tables=$("$B" find --type JTable --window "$jobs_win" | python3 -c '
import json, sys
d = json.load(sys.stdin); d = d if isinstance(d, list) else d.get("matches", [])
print(len(d))')
check_ge ui.jobs-table "$tables" 1
"$B" answer "$jobs_win" Close >/dev/null 2>&1 || "$B" answer "$jobs_win" OK >/dev/null 2>&1 || true

step "close"
close_documents
scenario_done
