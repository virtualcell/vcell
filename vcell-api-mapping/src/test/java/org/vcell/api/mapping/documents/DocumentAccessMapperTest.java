package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.AccessVisibility;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.documents.SharedUser;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessAll;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * DB-free round trips of {@link DocumentAccessMapper} (style §2.1 rule 4; docs/api-v2-database-families-design.md
 * §5.1): {@code GroupAccess} to the wire and back with the same group rows (members, hidden flags, hash), the wire
 * to {@code GroupAccess} and back, hidden members kept off the wire and kept by a replace, members shown only to
 * the owner and administrators, and refused settings.
 */
@Tag("Fast")
public class DocumentAccessMapperTest {

    private static final User BOB = new User("bob", new KeyValue("102"));
    private static final User CAROL = new User("Carol", new KeyValue("103"));
    private static final User ALICE = new User("alice", new KeyValue("101"));
    private static final User HIDDEN = new User("vcellsupport", new KeyValue("900"));
    private static final BigDecimal GROUP = new BigDecimal("5551234");

    private static GroupAccessSome group(User[] members, boolean[] hidden) {
        KeyValue[] keys = Arrays.stream(members).map(User::getID).toArray(KeyValue[]::new);
        return new GroupAccessSome(GROUP, GroupAccess.calculateHash(keys, hidden), members, hidden);
    }

    // ------------------------------------------------------------------ domain -> wire -> domain

    @Test
    public void privateAndPublicRoundTrip() {
        DocumentAccess none = DocumentAccessMapper.toDto(new GroupAccessNone(), true);
        assertEquals(new DocumentAccess(AccessVisibility.PRIVATE, List.of()), none);
        assertInstanceOf(GroupAccessNone.class, DocumentAccessMapper.toGroupAccess(none, null));

        DocumentAccess all = DocumentAccessMapper.toDto(new GroupAccessAll(), true);
        assertEquals(new DocumentAccess(AccessVisibility.PUBLIC, List.of()), all);
        assertInstanceOf(GroupAccessAll.class, DocumentAccessMapper.toGroupAccess(all, null));
    }

    @Test
    public void aGroupRoundTripsToTheSameRows() {
        GroupAccessSome stored = group(new User[]{CAROL, BOB, ALICE}, new boolean[]{false, false, false});
        DocumentAccess wire = DocumentAccessMapper.toDto(stored, true);
        assertEquals(AccessVisibility.SHARED, wire.visibility());
        // by user name, ignoring case
        assertEquals(List.of(new SharedUser("101", "alice"), new SharedUser("102", "bob"), new SharedUser("103", "Carol")),
                wire.sharedWith());

        GroupAccessSome back = (GroupAccessSome) DocumentAccessMapper.toGroupAccess(wire, GROUP);
        assertEquals(stored.getGroupid(), back.getGroupid());
        assertEquals(stored.getHash(), back.getHash(), "same member set, same hash: the same vc_group rows");
        assertEquals(sortedNames(stored.getNormalGroupMembers()), sortedNames(back.getNormalGroupMembers()));
        assertNull(back.getHiddenGroupMembers());
    }

    @Test
    public void hiddenMembersStayOffTheWireAndSurviveAReplace() {
        GroupAccessSome stored = group(new User[]{BOB, HIDDEN}, new boolean[]{false, true});
        DocumentAccess wire = DocumentAccessMapper.toDto(stored, true);
        assertEquals(List.of(new SharedUser("102", "bob")), wire.sharedWith(), "P4-3: no hidden member on the wire");

        // the owner adds Carol; the server keeps the hidden member it read
        DocumentAccess edited = new DocumentAccess(AccessVisibility.SHARED,
                List.of(new SharedUser("102", "bob"), new SharedUser("103", "Carol")));
        GroupAccessSome replaced = (GroupAccessSome) DocumentAccessMapper.toGroupAccess(edited, GROUP,
                DocumentAccessMapper.hiddenMembersOf(stored));
        assertArrayEquals(new User[]{HIDDEN}, replaced.getHiddenGroupMembers());
        assertEquals(List.of("Carol", "bob"), sortedNames(replaced.getNormalGroupMembers()));
        GroupAccessSome expected = group(new User[]{CAROL, BOB, HIDDEN}, new boolean[]{false, false, true});
        assertEquals(expected.getHash(), replaced.getHash());

        // unchanged members: the stored group's hash again
        GroupAccessSome same = (GroupAccessSome) DocumentAccessMapper.toGroupAccess(wire, GROUP,
                DocumentAccessMapper.hiddenMembersOf(stored));
        assertEquals(stored.getHash(), same.getHash());
    }

    @Test
    public void aGroupOfHiddenMembersOnlyIsSharedWithNobodyTheOwnerCanSee() {
        GroupAccessSome stored = group(new User[]{HIDDEN}, new boolean[]{true});
        assertEquals(new DocumentAccess(AccessVisibility.SHARED, List.of()), DocumentAccessMapper.toDto(stored, true));
    }

    @Test
    public void onlyTheOwnerAndAdministratorsSeeMembers() {
        GroupAccessSome stored = group(new User[]{BOB}, new boolean[]{false});
        assertEquals(new DocumentAccess(AccessVisibility.SHARED, null), DocumentAccessMapper.toDto(stored, false));
        assertEquals(new DocumentAccess(AccessVisibility.PRIVATE, null), DocumentAccessMapper.toDto(new GroupAccessNone(), false));
        assertEquals(new DocumentAccess(AccessVisibility.PUBLIC, null), DocumentAccessMapper.toDto(new GroupAccessAll(), false));
    }

    // ------------------------------------------------------------------ wire -> domain -> wire

    @Test
    public void theWireSurvivesTheDomain() {
        for (DocumentAccess wire : List.of(
                new DocumentAccess(AccessVisibility.PRIVATE, List.of()),
                new DocumentAccess(AccessVisibility.PUBLIC, List.of()),
                new DocumentAccess(AccessVisibility.SHARED, List.of(new SharedUser("101", "alice"))),
                new DocumentAccess(AccessVisibility.SHARED,
                        List.of(new SharedUser("101", "alice"), new SharedUser("102", "bob"), new SharedUser("900", "vcellsupport"))))) {
            assertEquals(wire, DocumentAccessMapper.toDto(DocumentAccessMapper.toGroupAccess(wire, GROUP), true));
        }
    }

    @Test
    public void sharedWithNobodyAtAllIsPrivate() {
        // design §2.6 step 3 (the service refuses 'members-required' before it gets here)
        assertInstanceOf(GroupAccessNone.class, DocumentAccessMapper.toGroupAccess(
                new DocumentAccess(AccessVisibility.SHARED, List.of()), GROUP, new User[0]));
    }

    @Test
    public void inconsistentSettingsAreRefused() {
        SharedUser bob = new SharedUser("102", "bob");
        assertThrows(IllegalArgumentException.class, () -> DocumentAccessMapper.toGroupAccess(
                new DocumentAccess(AccessVisibility.PRIVATE, List.of(bob)), GROUP));
        assertThrows(IllegalArgumentException.class, () -> DocumentAccessMapper.toGroupAccess(
                new DocumentAccess(AccessVisibility.PUBLIC, List.of(bob)), GROUP));
        assertThrows(IllegalArgumentException.class, () -> DocumentAccessMapper.toGroupAccess(
                new DocumentAccess(AccessVisibility.UNKNOWN, List.of()), GROUP));
        assertThrows(IllegalArgumentException.class, () -> DocumentAccessMapper.toGroupAccess(
                new DocumentAccess(null, List.of()), GROUP));
        // the server resolves names to ids before it maps
        assertThrows(IllegalArgumentException.class, () -> DocumentAccessMapper.toGroupAccess(
                new DocumentAccess(AccessVisibility.SHARED, List.of(new SharedUser(null, "bob"))), GROUP));
        assertThrows(IllegalArgumentException.class, () -> DocumentAccessMapper.toGroupAccess(
                new DocumentAccess(AccessVisibility.SHARED, List.of(bob)), null));
    }

    @Test
    public void memberNamesAreInTheSettingsOrder() {
        assertEquals(List.of("bob", "alice"), DocumentAccessMapper.memberNames(new DocumentAccess(AccessVisibility.SHARED,
                List.of(new SharedUser(null, "bob"), new SharedUser(null, "alice")))));
        assertEquals(List.of(), DocumentAccessMapper.memberNames(new DocumentAccess(AccessVisibility.SHARED, null)));
    }

    private static List<String> sortedNames(User[] users) {
        return Arrays.stream(users).map(User::getName).sorted().toList();
    }
}
