package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import cbit.vcell.client.desktop.ACLState;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.server.AccessChangeRefusedException;
import cbit.vcell.server.AccessChangeRefusedException.Reason;
import cbit.vcell.server.ChangedButNotRefreshedException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.DocumentAccessSetting.Visibility;

/**
 * The permissions dialog when it is accepted ({@link AccessPermissionsChange}, which
 * {@code DatabaseWindowManager.accessPermissions} runs; docs/api-v2-database-families-design.md §4.1): what is sent,
 * what is asked, and when the dialog opens again.
 */
@Tag("Fast")
public class AccessPermissionsChangeTest {

    static final String TAG = "\"t1\"";
    static final BioModelInfo MODEL = new BioModelInfo(new Version(new KeyValue("201"), "Calcium wave",
            new User("jdoe", new KeyValue("101")), new GroupAccessNone(), null, null, new Date(0), VersionFlag.Current, null),
            (String) null, null);

    final List<String> sent = new ArrayList<>();
    final List<String> ui = new ArrayList<>();
    final List<String> messages = new ArrayList<>();
    boolean oneChange = true;
    boolean confirmAnswer = true;
    Exception failure = null;

    DocumentManager documentManager() {
        return (DocumentManager) Proxy.newProxyInstance(DocumentManager.class.getClassLoader(), new Class<?>[]{DocumentManager.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "replacesAccessInOneChange" -> oneChange;
                    case "replaceAccess" -> {
                        DocumentAccessSetting requested = (DocumentAccessSetting) args[2];
                        sent.add(requested.visibility() + " " + requested.memberNames());
                        if (failure != null) {
                            throw failure;
                        }
                        yield MODEL;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    final AccessPermissionsChange.Ui fakeUi = new AccessPermissionsChange.Ui() {
        @Override
        public void showError(String message) {
            ui.add("error");
            messages.add(message);
        }

        @Override
        public void showInfo(String message) {
            ui.add("info");
        }

        @Override
        public boolean confirm(String message) {
            ui.add("confirm");
            messages.add(message);
            return confirmAnswer;
        }

        @Override
        public void reopen() {
            ui.add("reopen");
        }
    };

    static DocumentAccessSetting read(Visibility visibility, String... members) {
        return new DocumentAccessSetting(visibility, List.of(members), TAG);
    }

    void accept(DocumentAccessSetting read, ACLState chosen) throws DataAccessException {
        AccessPermissionsChange.apply(documentManager(), MODEL, read, ACLState.fromSetting(read), chosen, fakeUi);
    }

    // ------------------------------------------------------------------ what is sent over v2

    @Test
    public void nothingChangedSendsNothing() throws Exception {
        DocumentAccessSetting shared = read(Visibility.SHARED, "asmith", "bwong");
        accept(shared, ACLState.fromSetting(read(Visibility.SHARED, "bwong", "asmith")));
        // shared only with members hidden from the owner: the dialog shows an empty list; replacing it would drop them
        accept(read(Visibility.SHARED), ACLState.fromSetting(read(Visibility.SHARED)));
        assertEquals(List.of(), sent);
        assertEquals(List.of(), ui);
    }

    @Test
    public void emptyingASharedListAsksBeforeMakingItPrivate() throws Exception {
        DocumentAccessSetting shared = read(Visibility.SHARED, "asmith");
        confirmAnswer = false;
        accept(shared, ACLState.fromSetting(shared).removeUserFromACL("asmith"));
        assertEquals(List.of(), sent, "declined: nothing sent");
        confirmAnswer = true;
        accept(shared, ACLState.fromSetting(shared).removeUserFromACL("asmith"));
        assertEquals(List.of("PRIVATE []"), sent);
        assertEquals(List.of("confirm", "confirm"), ui);
    }

    @Test
    public void aSharedVersionShowingNoUsersAsksBeforeBecomingPrivate() throws Exception {
        accept(read(Visibility.SHARED), ACLState.PRIVATE_TYPE);
        assertEquals(List.of("confirm"), ui);
        assertEquals(List.of("PRIVATE []"), sent);
    }

    @Test
    public void specificUsersWithNobodyOnAPublicVersionSendsNothing() throws Exception {
        DocumentAccessSetting pub = read(Visibility.PUBLIC);
        ACLState emptyList = ACLState.fromSetting(new DocumentAccessSetting(Visibility.SHARED, List.of(), null));
        accept(pub, emptyList);
        assertEquals(List.of(), sent);
        assertEquals(List.of(), ui);
    }

    @Test
    public void aChangeIsSentWithoutAsking() throws Exception {
        accept(read(Visibility.PRIVATE), ACLState.fromSetting(read(Visibility.PRIVATE)).addUserToACL("asmith"));
        accept(read(Visibility.SHARED, "asmith"), ACLState.PUBLIC_TYPE);
        assertEquals(List.of("SHARED [asmith]", "PUBLIC []"), sent);
        assertEquals(List.of(), ui);
    }

    // ------------------------------------------------------------------ outcomes

    @Test
    public void theDialogReopensWhenTheUserCanMakeTheChangeAgain() throws Exception {
        for (Reason reason : new Reason[]{Reason.CHANGED_ELSEWHERE, Reason.INVALID}) {
            ui.clear();
            failure = new AccessChangeRefusedException(reason, "refused", null);
            accept(read(Visibility.PRIVATE), ACLState.PUBLIC_TYPE);
            assertEquals(List.of("error", "reopen"), ui, reason.toString());
        }
    }

    @Test
    public void theDialogDoesNotReopenWhenRetryingNowCannotHelp() throws Exception {
        for (Exception e : new Exception[]{new AccessChangeRefusedException(Reason.BUSY, "busy", null),
                new AccessChangeRefusedException(Reason.PUBLISHED, "published", null),
                new DataAccessException("timed out; the change may or may not have been made")}) {
            ui.clear();
            failure = e;
            accept(read(Visibility.PRIVATE), ACLState.PUBLIC_TYPE);
            assertEquals(List.of("error"), ui, e.getMessage());
        }
    }

    /**
     * Round 8, fix 4: the confirmation does not promise more than the server does: other vcell-rest pods can serve the
     * old access decision for up to a minute.
     */
    @Test
    public void theConfirmationSaysOthersLoseAccessWithinAMinute() throws Exception {
        DocumentAccessSetting shared = read(Visibility.SHARED, "asmith");
        accept(shared, ACLState.PRIVATE_TYPE);
        assertEquals(List.of(AccessPermissionsChange.CONFIRM_PRIVATE), messages);
        assertTrue(messages.get(0).contains("lose access within a minute"), messages.get(0));
    }

    /**
     * Round 8, fix 6: a refusal for lack of permission ({@code PermissionException}, a {@code RuntimeException}: not the
     * owner, an expired sign-in) is shown as a message, over v2 and on older servers, not left to escape.
     */
    @Test
    public void aPermissionRefusalIsShownAsAMessage() throws Exception {
        for (boolean v2 : new boolean[]{true, false}) {
            oneChange = v2;
            ui.clear();
            messages.clear();
            failure = new PermissionException("Only the owner of BioModel 201 can change who may read it.");
            accept(read(Visibility.PRIVATE), ACLState.PUBLIC_TYPE);
            assertEquals(List.of("error"), ui, "v2 " + v2 + ": shown, the dialog not reopened");
            assertEquals("Who may read this version was not changed. Only the owner of BioModel 201 can change who may "
                    + "read it.", messages.get(0));
        }
        ui.clear();
        messages.clear();
        failure = new PermissionException(null);
        accept(read(Visibility.PRIVATE), ACLState.PUBLIC_TYPE);
        assertEquals("Who may read this version was not changed. You are not allowed to change it.", messages.get(0));
        assertFalse(messages.get(0).contains("Exception"));
    }

    @Test
    public void aChangeMadeButNotRefreshedIsReportedAsInformation() throws Exception {
        failure = new ChangedButNotRefreshedException("changed; reconnect to refresh", null);
        accept(read(Visibility.PRIVATE), ACLState.PUBLIC_TYPE);
        assertEquals(List.of("info"), ui);
    }

    // ------------------------------------------------------------------ older servers: as before

    @Test
    public void onOlderServersTheChosenSettingGoesToTheLoopAsBefore() throws Exception {
        oneChange = false;
        DocumentAccessSetting pub = read(Visibility.PUBLIC);
        accept(pub, ACLState.fromSetting(new DocumentAccessSetting(Visibility.SHARED, List.of(), null)));
        accept(read(Visibility.SHARED, "asmith"), ACLState.fromSetting(read(Visibility.SHARED, "asmith")));
        assertEquals(List.of("SHARED []", "SHARED [asmith]"), sent, "no question, no skipping: the loop decides, as before");
        assertEquals(List.of(), ui);

        failure = new AccessChangeRefusedException(Reason.INVALID, "Error adding user 'x'", null);
        accept(pub, ACLState.fromSetting(pub).addUserToACL("x"));
        assertEquals(List.of("error", "reopen"), ui);

        failure = new DataAccessException("setGroupPublic failed");
        assertThrows(DataAccessException.class, () -> accept(read(Visibility.PRIVATE), ACLState.PUBLIC_TYPE),
                "reported by the task, as before");
    }
}
