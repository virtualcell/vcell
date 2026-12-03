package cbit.vcell.server;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessAll;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.User;

/**
 * The whole access setting of one saved document version, as the desktop's permissions dialog reads and replaces it
 * (docs/api-v2-database-families-design.md §2.6, §4.1): who may read the version besides its owner.
 *
 * <p>Read over {@code /api/v2} ({@code GET …/access}), it carries the {@code ETag} of that read, which a replace
 * sends back as {@code If-Match}, so a change made elsewhere meanwhile is refused (412) instead of overwritten. Built
 * from the summary the desktop already holds (a connection that does not replace access, not the desktop's remote
 * connection), it has no tag.
 *
 * <p><b>Hidden members</b> (members hidden from the owner, P4-3) are never on the v2 wire: a v2 read lists the normal
 * members only. The desktop's summary ({@link #fromGroupAccess}) lists them too, after the normal ones, as the dialog
 * always has, and names them in {@code hiddenMemberNames}; {@link #sameAccess} compares only the visible members, so a
 * summary and a v2 read of the same unchanged version are the same access (review round 8, fix 5).
 *
 * @param visibility        private (the owner only), public (everyone) or shared (the owner and {@code memberNames})
 * @param memberNames       the users it is shared with, by user name; empty unless {@code SHARED}
 * @param eTag              the {@code ETag} of the read this setting came from, or null when it did not come from a
 *                          v2 read
 * @param hiddenMemberNames those of {@code memberNames} hidden from the owner; empty except in a setting made from the
 *                          summary ({@link #fromGroupAccess})
 */
public record DocumentAccessSetting(Visibility visibility, List<String> memberNames, String eTag, List<String> hiddenMemberNames) {

    /** Who besides the owner may read the version. */
    public enum Visibility { PRIVATE, PUBLIC, SHARED }

    public DocumentAccessSetting {
        Objects.requireNonNull(visibility, "visibility");
        memberNames = memberNames == null ? List.of() : List.copyOf(memberNames);
        hiddenMemberNames = hiddenMemberNames == null ? List.of() : List.copyOf(hiddenMemberNames);
    }

    /** A setting without hidden members: a v2 read, or a request. */
    public DocumentAccessSetting(Visibility visibility, List<String> memberNames, String eTag) {
        this(visibility, memberNames, eTag, List.of());
    }

    /** The members the owner sees: {@code memberNames} without the hidden ones. */
    public List<String> visibleMemberNames() {
        if (hiddenMemberNames.isEmpty()) {
            return memberNames;
        }
        return memberNames.stream().filter(name -> !hiddenMemberNames.contains(name)).toList();
    }

    /**
     * True when both stand for the same access: the same visibility and the same visible member names, in any order.
     * Hidden members are not compared: a v2 read never lists them (P4-3), and a v2 replace keeps them. The tag is not
     * compared either (two reads of an unchanged version may come with different tags, or one without).
     */
    public boolean sameAccess(DocumentAccessSetting other) {
        return other != null && visibility == other.visibility
                && new HashSet<>(visibleMemberNames()).equals(new HashSet<>(other.visibleMemberNames()));
    }

    /** The same setting with another tag (the tag of the read a replace is based on). */
    public DocumentAccessSetting withETag(String tag) {
        return new DocumentAccessSetting(visibility, memberNames, tag, hiddenMemberNames);
    }

    /**
     * The same setting without the members {@code names}: for a request made in a dialog that listed hidden members
     * (built from the summary) and sent over v2, which keeps hidden members itself and must not be sent them as normal
     * ones.
     */
    public DocumentAccessSetting withoutMembers(Collection<String> names) {
        if (names == null || names.isEmpty()) {
            return this;
        }
        List<String> kept = memberNames.stream().filter(name -> !names.contains(name)).toList();
        List<String> hiddenKept = hiddenMemberNames.stream().filter(name -> !names.contains(name)).toList();
        return new DocumentAccessSetting(visibility, kept, eTag, hiddenKept);
    }

    /** A request: private, no members. */
    public static DocumentAccessSetting privateAccess() {
        return new DocumentAccessSetting(Visibility.PRIVATE, List.of(), null);
    }

    /** A request: public, no members. */
    public static DocumentAccessSetting publicAccess() {
        return new DocumentAccessSetting(Visibility.PUBLIC, List.of(), null);
    }

    /** A request: shared with these users, by name; with none it is private, as the dialog has always treated it. */
    public static DocumentAccessSetting shared(List<String> memberNames) {
        if (memberNames == null || memberNames.isEmpty()) {
            return privateAccess();
        }
        return new DocumentAccessSetting(Visibility.SHARED, memberNames, null);
    }

    /**
     * The setting a stored {@link GroupAccess} stands for, without a tag (the desktop's summary, on servers without
     * {@code documents.access}). Its members are the group's normal members followed by its hidden ones, as the
     * permissions dialog has always listed them ({@code ACLState.fromGroupAccess}); the hidden ones are also named in
     * {@link #hiddenMemberNames}.
     */
    public static DocumentAccessSetting fromGroupAccess(GroupAccess groupAccess) {
        if (groupAccess instanceof GroupAccessNone || groupAccess == null) {
            return privateAccess();
        }
        if (groupAccess instanceof GroupAccessAll) {
            return publicAccess();
        }
        if (groupAccess instanceof GroupAccessSome some) {
            List<String> names = new ArrayList<>();
            addNames(names, some.getNormalGroupMembers());
            List<String> hidden = new ArrayList<>();
            addNames(hidden, some.getHiddenGroupMembers());
            names.addAll(hidden);
            return new DocumentAccessSetting(Visibility.SHARED, names, null, hidden);
        }
        throw new IllegalArgumentException("GroupAccess type not recognized: " + groupAccess.getClass().getName());
    }

    private static void addNames(List<String> names, User[] users) {
        if (users != null) {
            for (User user : users) {
                names.add(user.getName());
            }
        }
    }
}
