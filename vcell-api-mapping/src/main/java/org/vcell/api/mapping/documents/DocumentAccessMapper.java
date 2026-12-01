package org.vcell.api.mapping.documents;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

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
 * Maps a document version's access between the wire ({@link DocumentAccess}) and the domain's {@link GroupAccess}
 * (docs/api-v2-database-families-design.md §2.3, §2.6).
 *
 * <ul>
 *   <li>Domain to wire: {@code privacy} 1 is {@code private}, 0 is {@code public}, a group is {@code shared} with
 *       its <b>normal</b> members. Hidden members never reach the wire (P4-3); group ids and hashes neither.
 *       Members are listed only to the owner and administrators (P4-4): the caller decides, with
 *       {@code withMembers}.</li>
 *   <li>Wire to domain: the {@link GroupAccess} a replace stores, given the group the server found or created for
 *       the member set (§2.6 step 4) and the hidden members it keeps (P4-3). The hash is computed with
 *       {@link GroupAccess#calculateHash}, the function RPC's group methods use, so the rows are the same.</li>
 * </ul>
 */
public final class DocumentAccessMapper {

    /** Members in a stable order: by user name, then id. */
    private static final Comparator<SharedUser> BY_NAME = Comparator
            .comparing(SharedUser::userName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(SharedUser::userName, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(SharedUser::userId, Comparator.nullsLast(Comparator.naturalOrder()));

    private DocumentAccessMapper() {
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire.
     *
     * @param withMembers true for the owner and administrators: {@code sharedWith} lists the normal members of a
     *                    group (an empty list for {@code private} and {@code public}); false for anyone else:
     *                    {@code sharedWith} is null
     */
    public static DocumentAccess toDto(GroupAccess access, boolean withMembers) {
        AccessVisibility visibility = visibilityOf(access);
        if (!withMembers) {
            return new DocumentAccess(visibility, null);
        }
        if (visibility != AccessVisibility.SHARED) {
            return new DocumentAccess(visibility, List.of());
        }
        User[] normal = ((GroupAccessSome) access).getNormalGroupMembers();
        List<SharedUser> members = new ArrayList<>();
        if (normal != null) {
            for (User u : normal) {
                members.add(toDto(u));
            }
        }
        members.sort(BY_NAME);
        return new DocumentAccess(visibility, List.copyOf(members));
    }

    /** The visibility of a stored access: {@code privacy} 1, 0, or a group. */
    public static AccessVisibility visibilityOf(GroupAccess access) {
        if (access instanceof GroupAccessNone) {
            return AccessVisibility.PRIVATE;
        }
        if (access instanceof GroupAccessAll) {
            return AccessVisibility.PUBLIC;
        }
        if (access instanceof GroupAccessSome) {
            return AccessVisibility.SHARED;
        }
        throw new IllegalArgumentException("unexpected access " + (access == null ? null : access.getClass().getName()));
    }

    /** Domain to wire: one member, by id and name. */
    public static SharedUser toDto(User user) {
        return new SharedUser(user.getID() == null ? null : user.getID().toString(), user.getName());
    }

    // ------------------------------------------------------------------ wire to domain

    /** Wire to domain, with no hidden members. See {@link #toGroupAccess(DocumentAccess, BigDecimal, User[])}. */
    public static GroupAccess toGroupAccess(DocumentAccess access, BigDecimal groupId) {
        return toGroupAccess(access, groupId, new User[0]);
    }

    /**
     * Wire to domain: the access a replace stores.
     *
     * <p>{@code private} and {@code public} must list no members; their hidden members go too, as RPC's
     * {@code groupSetPrivate}/{@code groupSetPublic} drop the group. {@code shared} lists its members by id and name
     * (the server resolves names to ids first, §2.6 step 2); the stored group is those members plus
     * {@code hiddenMembers}, unchanged. A {@code shared} setting with no member at all, hidden ones included, is
     * {@code private} (§2.6 step 3).
     *
     * @param groupId       the group whose member set this is (§2.6 step 4); used only for {@code shared}
     * @param hiddenMembers the version's existing hidden members, which a replace keeps (P4-3)
     * @throws IllegalArgumentException for an unknown or missing visibility, members with {@code private} or
     *                                  {@code public}, a member without an id, or a {@code shared} group without a
     *                                  group id
     */
    public static GroupAccess toGroupAccess(DocumentAccess access, BigDecimal groupId, User[] hiddenMembers) {
        AccessVisibility visibility = access == null ? null : access.visibility();
        List<SharedUser> sharedWith = access == null || access.sharedWith() == null ? List.of() : access.sharedWith();
        if (visibility == AccessVisibility.PRIVATE || visibility == AccessVisibility.PUBLIC) {
            if (!sharedWith.isEmpty()) {
                throw new IllegalArgumentException("members are only allowed with 'shared'");
            }
            return visibility == AccessVisibility.PRIVATE ? new GroupAccessNone() : new GroupAccessAll();
        }
        if (visibility != AccessVisibility.SHARED) {
            throw new IllegalArgumentException("unknown visibility " + (visibility == null ? null : visibility.value()));
        }
        User[] hidden = hiddenMembers == null ? new User[0] : hiddenMembers;
        int n = sharedWith.size() + hidden.length;
        if (n == 0) {
            return new GroupAccessNone();
        }
        if (groupId == null) {
            throw new IllegalArgumentException("a shared access needs its group id");
        }
        User[] members = new User[n];
        boolean[] isHidden = new boolean[n];
        KeyValue[] keys = new KeyValue[n];
        int i = 0;
        for (SharedUser su : sharedWith) {
            members[i] = toUser(su);
            keys[i] = members[i].getID();
            i++;
        }
        for (User h : hidden) {
            members[i] = h;
            isHidden[i] = true;
            keys[i] = h.getID();
            i++;
        }
        return new GroupAccessSome(groupId, GroupAccess.calculateHash(keys, isHidden), members, isHidden);
    }

    /** Wire to domain: one member, which must carry its id. */
    public static User toUser(SharedUser user) {
        if (user == null || user.userId() == null || user.userName() == null) {
            throw new IllegalArgumentException("a member needs its user id and name: " + user);
        }
        return new User(user.userName(), new KeyValue(user.userId()));
    }

    /** The user names of a setting's members, in its order; empty when it lists none. */
    public static List<String> memberNames(DocumentAccess access) {
        if (access == null || access.sharedWith() == null) {
            return List.of();
        }
        return access.sharedWith().stream().map(SharedUser::userName).toList();
    }

    /** The hidden members of a stored access, which a replace keeps (P4-3); empty unless it is a group. */
    public static User[] hiddenMembersOf(GroupAccess access) {
        if (access instanceof GroupAccessSome some && some.getHiddenGroupMembers() != null) {
            return Arrays.copyOf(some.getHiddenGroupMembers(), some.getHiddenGroupMembers().length);
        }
        return new User[0];
    }
}
