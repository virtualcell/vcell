package cbit.vcell.clientdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import cbit.vcell.server.AccessChangeRefusedException;
import cbit.vcell.server.ChangedButNotRefreshedException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.SessionManager;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.client.server.AsyncMessageManagerInterface;

/**
 * The permissions dialog's two paths through {@link ClientDocumentManager} (docs/api-v2-database-families-design.md
 * §4.1, P4-22): with {@code documents.access}, one replace of the whole setting and nothing over RPC, even when the
 * server refuses it; without it, today's loop of RPC calls, one user at a time, unchanged.
 */
@Tag("Fast")
public class ReplaceAccessTest {

    static final User OWNER = new User("jdoe", new KeyValue("101"));
    static final User ASMITH = new User("asmith", new KeyValue("102"));
    static final User BWONG = new User("bwong", new KeyValue("103"));
    static final KeyValue KEY = new KeyValue("201");
    static final String TAG = "\"t1\"";

    static BioModelInfo info(GroupAccess access) {
        return new BioModelInfo(new Version(KEY, "Calcium wave", OWNER, access, null, null,
                Date.from(Instant.parse("2026-11-01T12:00:00Z")), VersionFlag.Current, null), (String) null, null);
    }

    /** A stored group with these members, its hash as the database computes it. */
    static GroupAccessSome group(User[] members, boolean[] hidden) {
        KeyValue[] refs = new KeyValue[members.length];
        for (int i = 0; i < members.length; i++) {
            refs[i] = members[i].getID();
        }
        return new GroupAccessSome(new java.math.BigDecimal(9), GroupAccess.calculateHash(refs, hidden), members, hidden);
    }

    /** A {@link UserMetaDbServer} that records each call by name; answers come from {@link #answers}. */
    static final class FakeServer {
        final List<String> calls = new ArrayList<>();
        final Map<String, Object> answers = new HashMap<>();
        boolean v2;

        UserMetaDbServer proxy() {
            InvocationHandler handler = (proxy, method, args) -> {
                String name = method.getName();
                if (name.equals("replacesDocumentAccess")) {
                    return v2;
                }
                calls.add(name + (args != null && args.length > 2 ? " " + args[2] : ""));
                Object answer = answers.get(name);
                if (answer instanceof Exception e) {
                    throw e;
                }
                if (answer instanceof Map<?, ?> byUser && args != null && args.length > 2) {
                    Object perUser = byUser.get(args[2]);
                    if (perUser instanceof Exception e) {
                        throw e;
                    }
                    return perUser;
                }
                return answer;
            };
            return (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                    new Class<?>[]{UserMetaDbServer.class}, handler);
        }
    }

    final FakeServer server = new FakeServer();

    ClientDocumentManager documentManager() {
        UserMetaDbServer db = server.proxy();
        return new ClientDocumentManager(new SessionManager() {
            @Override
            public VCDataManager getVCDataManager() {
                return null;
            }

            @Override
            public User getUser() {
                return OWNER;
            }

            @Override
            public UserMetaDbServer getUserMetaDbServer() {
                return db;
            }

            @Override
            public SimulationController getSimulationController() {
                return null;
            }

            @Override
            public AsyncMessageManagerInterface getAsynchMessageManager() {
                return null;
            }
        }, 0L);
    }

    // ------------------------------------------------------------------ with documents.access

    @Test
    public void withTheAccessGroupTheSettingIsReadFromTheServerWithItsTag() throws Exception {
        server.v2 = true;
        DocumentAccessSetting read = new DocumentAccessSetting(DocumentAccessSetting.Visibility.SHARED, List.of("asmith"), TAG);
        server.answers.put("getDocumentAccess", read);
        assertSame(read, documentManager().getAccess(info(new GroupAccessNone())));
        assertEquals(List.of("getDocumentAccess"), server.calls);
    }

    @Test
    public void withTheAccessGroupTheChangeIsOneReplaceAndItsAnswerIsCached() throws Exception {
        server.v2 = true;
        BioModelInfo after = info(group(new User[]{ASMITH, BWONG}, new boolean[]{false, false}));
        server.answers.put("replaceDocumentAccess", after);
        DocumentAccessSetting requested = DocumentAccessSetting.shared(List.of("asmith", "bwong"));
        ClientDocumentManager documentManager = documentManager();
        assertSame(after, documentManager.replaceAccess(info(new GroupAccessNone()), PRIVATE_READ, requested));
        assertEquals(List.of("replaceDocumentAccess " + requested.withETag(TAG)), server.calls, "with the read's tag");
        assertSame(after, documentManager.getBioModelInfo(KEY), "the summary the replace answered is the cached one");
        assertEquals(1, server.calls.size(), "read from the cache, not the server");
    }

    @Test
    public void withTheAccessGroupARefusalIsNotRepeatedOverRpc() {
        server.v2 = true;
        server.answers.put("replaceDocumentAccess", new AccessChangeRefusedException(
                AccessChangeRefusedException.Reason.CHANGED_ELSEWHERE, "changed elsewhere", null));
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> documentManager()
                .replaceAccess(info(new GroupAccessNone()), PRIVATE_READ, DocumentAccessSetting.publicAccess()));
        assertEquals(AccessChangeRefusedException.Reason.CHANGED_ELSEWHERE, e.reason());
        assertEquals(1, server.calls.size(), server.calls.toString());
    }

    static final DocumentAccessSetting PRIVATE_READ = new DocumentAccessSetting(DocumentAccessSetting.Visibility.PRIVATE, List.of(), TAG);

    @Test
    public void aReadWithoutATagIsReadAgainAndTheChangeCarriesTheFreshTag() throws Exception {
        server.v2 = true;
        // the dialog was built from this session's summary (no tag): a reconnect switched to v2 while it was open
        DocumentAccessSetting fromSummary = DocumentAccessSetting.fromGroupAccess(new GroupAccessNone());
        server.answers.put("getDocumentAccess", new DocumentAccessSetting(DocumentAccessSetting.Visibility.PRIVATE, List.of(), "\"fresh\""));
        server.answers.put("replaceDocumentAccess", info(new GroupAccessNone()));
        documentManager().replaceAccess(info(new GroupAccessNone()), fromSummary, DocumentAccessSetting.publicAccess());
        assertEquals(List.of("getDocumentAccess", "replaceDocumentAccess " + DocumentAccessSetting.publicAccess().withETag("\"fresh\"")),
                server.calls);
    }

    @Test
    public void aReadWithoutATagThatNoLongerMatchesSendsNothing() {
        server.v2 = true;
        DocumentAccessSetting fromSummary = DocumentAccessSetting.fromGroupAccess(new GroupAccessNone());
        server.answers.put("getDocumentAccess", new DocumentAccessSetting(DocumentAccessSetting.Visibility.PUBLIC, List.of(), "\"fresh\""));
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> documentManager()
                .replaceAccess(info(new GroupAccessNone()), fromSummary, DocumentAccessSetting.shared(List.of("asmith"))));
        assertEquals(AccessChangeRefusedException.Reason.CHANGED_ELSEWHERE, e.reason());
        assertEquals(List.of("getDocumentAccess"), server.calls, "no replace without a tag");
    }

    /**
     * Round 8, fix 5: a summary with a member hidden from the owner and a v2 read of the same unchanged version (which
     * never lists hidden members, P4-3) are the same access, so the change is sent; and the hidden member, which the
     * dialog listed, is not sent as a normal member (v2 keeps hidden members itself).
     */
    @Test
    public void aSummaryWithHiddenMembersMatchesTheV2ReadOfTheSameAccess() throws Exception {
        server.v2 = true;
        GroupAccessSome some = group(new User[]{ASMITH, BWONG}, new boolean[]{false, true});   // bwong hidden
        DocumentAccessSetting fromSummary = DocumentAccessSetting.fromGroupAccess(some);
        assertEquals(List.of("asmith", "bwong"), fromSummary.memberNames(), "the dialog lists both, as always");
        assertEquals(List.of("bwong"), fromSummary.hiddenMemberNames());
        DocumentAccessSetting v2Read = new DocumentAccessSetting(DocumentAccessSetting.Visibility.SHARED, List.of("asmith"), "\"fresh\"");
        assertTrue(v2Read.sameAccess(fromSummary));
        assertTrue(fromSummary.sameAccess(v2Read));
        assertFalse(fromSummary.sameAccess(new DocumentAccessSetting(DocumentAccessSetting.Visibility.SHARED, List.of("asmith", "cdoe"), null)),
                "a visible change is still a change");

        server.answers.put("getDocumentAccess", v2Read);
        server.answers.put("replaceDocumentAccess", info(some));
        // the user added cdoe in a dialog built from the summary (asmith, bwong listed)
        documentManager().replaceAccess(info(some), fromSummary, DocumentAccessSetting.shared(List.of("asmith", "bwong", "cdoe")));
        assertEquals(List.of("getDocumentAccess", "replaceDocumentAccess "
                + DocumentAccessSetting.shared(List.of("asmith", "cdoe")).withETag("\"fresh\"")), server.calls,
                "sent with the fresh tag, without the hidden member");
    }

    /**
     * Round 8, fix 6: a refused curation reaches the user as the server's message, not prefixed with a Java class name;
     * a {@link DataAccessException} (a refusal the facade mapped) keeps its type.
     */
    @Test
    public void aRefusedCurationShowsTheMessageOnly() {
        BioModelInfo model = info(new GroupAccessNone());
        DataAccessException refusal = new DataAccessException("BioModel 201 is published: it cannot be archived.");
        server.answers.put("curate", refusal);
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> documentManager().curate(new CurateSpec(model, CurateSpec.ARCHIVE)));
        assertSame(refusal, e);

        server.answers.put("curate", new PermissionException("Only the owner can archive BioModel 201."));
        e = assertThrows(DataAccessException.class, () -> documentManager().curate(new CurateSpec(model, CurateSpec.ARCHIVE)));
        assertEquals("Only the owner can archive BioModel 201.", e.getMessage());
        assertFalse(e.getMessage().contains("Exception"), e.getMessage());
    }

    @Test
    public void aChangeMadeWhoseSummaryCouldNotBeReadDropsTheCachedOne() throws Exception {
        server.v2 = true;
        ClientDocumentManager documentManager = documentManager();
        BioModelInfo cached = info(new GroupAccessNone());
        server.answers.put("replaceDocumentAccess", cached);
        documentManager.replaceAccess(cached, PRIVATE_READ, DocumentAccessSetting.publicAccess());
        assertSame(cached, documentManager.getBioModelInfo(KEY), "cached by the first change");
        server.answers.put("replaceDocumentAccess", new ChangedButNotRefreshedException("changed, not refreshed", null));
        assertThrows(ChangedButNotRefreshedException.class,
                () -> documentManager.replaceAccess(cached, PRIVATE_READ, DocumentAccessSetting.privateAccess()));
        server.answers.put("getBioModelInfos", new BioModelInfo[]{cached});
        server.answers.put("getBioModelInfo", cached);
        int before = server.calls.size();
        documentManager.getBioModelInfo(KEY);
        assertTrue(server.calls.subList(before, server.calls.size()).stream().anyMatch(c -> c.startsWith("getBioModelInfo")),
                "read from the server again, not the cache: " + server.calls);
    }

    // ------------------------------------------------------------------ without it: today's loop

    @Test
    public void withoutTheAccessGroupSpecificUsersWithNobodyOnAPublicVersionChangesNothing() throws Exception {
        // the dialog's "specific users" with an empty list on a public version: the old loop had no one to add or
        // remove, so nothing was sent
        documentManager().replaceAccess(info(new org.vcell.util.document.GroupAccessAll()), null,
                new DocumentAccessSetting(DocumentAccessSetting.Visibility.SHARED, List.of(), null));
        assertEquals(List.of(), server.calls);
    }

    @Test
    public void withoutTheAccessGroupTheSettingIsTheSummarysWithoutATag() throws Exception {
        GroupAccessSome some = group(new User[]{ASMITH}, new boolean[]{false});
        DocumentAccessSetting read = documentManager().getAccess(info(some));
        assertEquals(List.of("asmith"), read.memberNames());
        assertNull(read.eTag());
        assertEquals(List.of(), server.calls, "nothing read from the server");
    }

    @Test
    public void withoutTheAccessGroupUsersAreAddedThenRemovedOneAtATime() throws Exception {
        GroupAccessSome before = group(new User[]{ASMITH, BWONG}, new boolean[]{false, false});
        server.answers.put("groupAddUser", info(before));
        server.answers.put("groupRemoveUser", info(before));
        documentManager().replaceAccess(info(before), null, DocumentAccessSetting.shared(List.of("asmith", "cdoe")));
        assertEquals(List.of("groupAddUser cdoe", "groupRemoveUser bwong"), server.calls);
    }

    @Test
    public void withoutTheAccessGroupPrivateAndPublicAreOneCallEach() throws Exception {
        server.answers.put("groupSetPrivate", info(new GroupAccessNone()));
        server.answers.put("groupSetPublic", info(new GroupAccessNone()));
        documentManager().replaceAccess(info(new GroupAccessNone()), null, DocumentAccessSetting.publicAccess());
        documentManager().replaceAccess(info(new GroupAccessNone()), null, DocumentAccessSetting.privateAccess());
        assertEquals(List.of("groupSetPublic", "groupSetPrivate"), server.calls);
    }

    @Test
    public void withoutTheAccessGroupARefusedUserIsReportedAndTheOthersAreStillChanged() {
        GroupAccessSome before = group(new User[]{BWONG}, new boolean[]{false});
        Map<String, Object> adds = new HashMap<>();
        adds.put("nobody", new DataAccessException("no such user"));
        adds.put("asmith", info(before));
        server.answers.put("groupAddUser", adds);
        server.answers.put("groupRemoveUser", info(before));
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> documentManager()
                .replaceAccess(info(before), null, DocumentAccessSetting.shared(List.of("nobody", "asmith"))));
        assertEquals(AccessChangeRefusedException.Reason.INVALID, e.reason());
        assertTrue(e.getMessage().contains("Error adding user 'nobody' : no such user"), e.getMessage());
        assertEquals(List.of("groupAddUser nobody", "groupAddUser asmith", "groupRemoveUser bwong"), server.calls,
                "the dialog's loop: the other changes are still made");
    }

    /**
     * Review of round 8: on a server without {@code documents.access}, a permission refusal part-way through the
     * one-user-at-a-time loop leaves the earlier calls made. That is not "not changed": it is reported as possibly
     * part-made ({@link AccessChangeRefusedException.Reason#PARTIAL}), and the cached summary is read again.
     */
    @Test
    public void withoutTheAccessGroupAPermissionRefusalAfterAChangeIsReportedAsPartial() throws Exception {
        GroupAccessSome before = group(new User[]{BWONG}, new boolean[]{false});
        BioModelInfo after = info(group(new User[]{BWONG, ASMITH}, new boolean[]{false, false}));
        Map<String, Object> adds = new HashMap<>();
        adds.put("asmith", after);
        adds.put("cdoe", new PermissionException("sign-in expired"));
        server.answers.put("groupAddUser", adds);
        server.answers.put("getBioModelInfos", new BioModelInfo[]{after});
        ClientDocumentManager documentManager = documentManager();
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> documentManager
                .replaceAccess(info(before), null, DocumentAccessSetting.shared(List.of("bwong", "asmith", "cdoe"))));
        assertEquals(AccessChangeRefusedException.Reason.PARTIAL, e.reason());
        assertTrue(e.getMessage().contains("Some changes may have been made"), e.getMessage());
        assertFalse(e.getMessage().contains("not changed"), e.getMessage());
        assertEquals(List.of("groupAddUser asmith", "groupAddUser cdoe", "getBioModelInfos"), server.calls,
                "the summary is read again after the partial change");
        assertSame(after, documentManager.getBioModelInfo(KEY), "the cached summary is the fresh one");
    }

    @Test
    public void withoutTheAccessGroupAPermissionRefusalBeforeAnyChangeIsNotChanged() {
        GroupAccessSome before = group(new User[]{BWONG}, new boolean[]{false});
        server.answers.put("groupAddUser", new PermissionException("not the owner"));
        assertThrows(PermissionException.class, () -> documentManager()
                .replaceAccess(info(before), null, DocumentAccessSetting.shared(List.of("bwong", "asmith"))));
        assertEquals(List.of("groupAddUser asmith"), server.calls, "nothing was made, nothing is read again");
    }

    /** Review of round 8: a curation whose outcome is unknown is not reported as "not changed". */
    @Test
    public void aCurationWithAnUnknownOutcomeDoesNotSayNotChanged() {
        server.answers.put("curate", new IllegalStateException());
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> documentManager().curate(new CurateSpec(info(new GroupAccessNone()), CurateSpec.ARCHIVE)));
        assertTrue(e.getMessage().contains("may or may not have been changed"), e.getMessage());
        assertFalse(e.getMessage().contains("was not changed"), e.getMessage());
    }

    @Test
    public void theSettingOfAStoredGroupListsNormalThenHiddenMembersAsTheDialogDid() {
        GroupAccessSome some = group(new User[]{ASMITH, BWONG}, new boolean[]{true, false});
        assertEquals(List.of("bwong", "asmith"), DocumentAccessSetting.fromGroupAccess(some).memberNames());
        assertEquals(DocumentAccessSetting.Visibility.PRIVATE, DocumentAccessSetting.shared(List.of()).visibility());
    }
}
