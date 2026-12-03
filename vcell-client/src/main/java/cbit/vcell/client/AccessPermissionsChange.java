package cbit.vcell.client;

import java.util.HashSet;

import org.vcell.util.DataAccessException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.VersionInfo;

import cbit.vcell.client.desktop.ACLState;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.server.AccessChangeRefusedException;
import cbit.vcell.server.ChangedButNotRefreshedException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.DocumentAccessSetting.Visibility;

/**
 * What the permissions dialog does when it is accepted (docs/api-v2-database-families-design.md §4.1): the
 * decision and the messages, apart from the Swing dialog ({@link DatabaseWindowManager#accessPermissions}) so they can
 * be tested.
 *
 * <p><b>Servers without {@code documents.access}:</b> exactly as before: the chosen setting goes to the RPC loop
 * ({@link DocumentManager#replaceAccess}); users it refused are listed and the dialog opens again.
 *
 * <p><b>Over /api/v2</b> the whole setting is replaced in one change, so the dialog guards what that change could lose:
 * <ul>
 *   <li>nothing changed in the dialog: nothing is sent (a version shared only with members hidden from its owner
 *       shows an empty list, and replacing it would drop them);</li>
 *   <li>a shared version would become private (the list emptied, or Private chosen): the user confirms first;</li>
 *   <li>"specific users" with nobody listed on a private or public version: nothing is sent, as the RPC loop did;</li>
 *   <li>refusals: changed elsewhere and invalid names reopen the dialog on a fresh read; published and busy only say
 *       so; a change that was made but whose summary could not be read again is reported as made; an unknown outcome
 *       (a timeout, a server error) is reported and the dialog does not reopen.</li>
 * </ul>
 *
 * <p>A refusal for lack of permission ({@link PermissionException}, a {@code RuntimeException}: not the owner, or the
 * sign-in expired) is shown as a message on any server, never left to escape as an unexpected error (round 8).
 */
public final class AccessPermissionsChange {

    /** The dialog's side: messages, the confirmation, and opening the dialog again. */
    public interface Ui {
        void showError(String message);

        void showInfo(String message);

        boolean confirm(String message);

        void reopen();
    }

    static final String CONFIRM_PRIVATE = "No user is left in the list, so this version will become private: only you "
            + "will be able to open it. The users it was shared with, including any the list does not show, lose access "
            + "within a minute.\n\n"
            + "Make it private?";

    private AccessPermissionsChange() {
    }

    /**
     * @param read    the setting the dialog was built from
     * @param initial the dialog's state as built from {@code read} (before any change by the user)
     * @param chosen  the dialog's state when accepted
     */
    public static void apply(DocumentManager documentManager, VersionInfo versionInfo, DocumentAccessSetting read,
                             ACLState initial, ACLState chosen, Ui ui) throws DataAccessException {
        DocumentAccessSetting requested = chosen.toSetting(null);
        boolean oneChange = documentManager.replacesAccessInOneChange();
        if (oneChange) {
            if (sameState(initial, chosen)) {
                return;
            }
            boolean emptied = requested.visibility() == Visibility.SHARED && requested.memberNames().isEmpty();
            boolean sharedBefore = read != null && read.visibility() == Visibility.SHARED;
            if (emptied && !sharedBefore) {
                return;   // "specific users" with nobody, on a private or public version: no change, as before
            }
            if (emptied || (sharedBefore && requested.visibility() == Visibility.PRIVATE)) {
                if (!ui.confirm(CONFIRM_PRIVATE)) {
                    return;
                }
                requested = DocumentAccessSetting.privateAccess();
            }
        }
        try {
            documentManager.replaceAccess(versionInfo, read, requested);
        } catch (ChangedButNotRefreshedException e) {
            ui.showInfo(e.getMessage());
        } catch (AccessChangeRefusedException e) {
            ui.showError(e.getMessage());
            if (e.reason() == AccessChangeRefusedException.Reason.CHANGED_ELSEWHERE
                    || e.reason() == AccessChangeRefusedException.Reason.INVALID) {
                ui.reopen();
            }
        } catch (PermissionException e) {
            ui.showError(notAllowed(e));   // nothing was changed
        } catch (DataAccessException e) {
            if (!oneChange) {
                throw e;   // as before on older servers: the task reports it
            }
            ui.showError(e.getMessage());   // e.g. a timeout: the change may or may not have been made
        }
    }

    /** The message for a refusal for lack of permission: the server's reason when it gave one. */
    static String notAllowed(PermissionException e) {
        String reason = e.getMessage();
        return "Who may read this version was not changed. "
                + (reason == null || reason.isBlank() ? "You are not allowed to change it." : reason);
    }

    /** The same choice in the dialog: the same type and the same users, in any order. */
    static boolean sameState(ACLState a, ACLState b) {
        return a.getAclType() == b.getAclType()
                && new HashSet<>(a.getAccessList()).equals(new HashSet<>(b.getAccessList()));
    }
}
