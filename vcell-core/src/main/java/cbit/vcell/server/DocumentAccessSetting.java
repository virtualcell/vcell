package cbit.vcell.server;

import java.util.ArrayList;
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
 * from the summary the desktop already holds (servers without the {@code documents.access} feature group), it has no
 * tag.
 *
 * @param visibility  private (the owner only), public (everyone) or shared (the owner and {@code memberNames})
 * @param memberNames the users it is shared with, by user name; empty unless {@code SHARED}
 * @param eTag        the {@code ETag} of the read this setting came from, or null when it did not come from a v2 read
 */
public record DocumentAccessSetting(Visibility visibility, List<String> memberNames, String eTag) {

    /** Who besides the owner may read the version. */
    public enum Visibility { PRIVATE, PUBLIC, SHARED }

    public DocumentAccessSetting {
        Objects.requireNonNull(visibility, "visibility");
        memberNames = memberNames == null ? List.of() : List.copyOf(memberNames);
    }

    /**
     * True when both stand for the same access: the same visibility and the same member names, in any order. The tag
     * is not compared (two reads of an unchanged version may come with different tags, or one without).
     */
    public boolean sameAccess(DocumentAccessSetting other) {
        return other != null && visibility == other.visibility
                && new java.util.HashSet<>(memberNames).equals(new java.util.HashSet<>(other.memberNames));
    }

    /** The same setting with another tag (the tag of the read a replace is based on). */
    public DocumentAccessSetting withETag(String tag) {
        return new DocumentAccessSetting(visibility, memberNames, tag);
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
     * permissions dialog has always listed them ({@code ACLState.fromGroupAccess}).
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
            addNames(names, some.getHiddenGroupMembers());
            return new DocumentAccessSetting(Visibility.SHARED, names, null);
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
