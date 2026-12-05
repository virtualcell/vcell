package org.vcell.admin.cli.sim.reclaim;

/**
 * The class of one directory entry. Only {@link #ORPHAN_CANDIDATE} is ever acted on; every other class is kept.
 */
public enum EntryClass {
    /** Claimed by a live key: its prefix, its old-style generated name, or a live dataset's {@code .log}. Kept. */
    CLAIMED,
    /** Old-style digit run that no live log lists, but with a live key as a proper numeric prefix (catalog W1). Kept. */
    AMBIGUOUS,
    /** Not claimed, and a catalog pattern of the right shape, but modified within the age guard. Kept. */
    RECENT,
    /** Not claimed, a catalog pattern, old enough: the only class quarantine may act on. */
    ORPHAN_CANDIDATE,
    /** Matches no catalog pattern, has no key, or is the wrong shape (a file where a directory is expected). Kept. */
    UNCLASSIFIED,
    /** A symbolic link (never followed, never acted on in this version). Kept. */
    SYMLINK,
    /** A top-level directory whose name is not a known userid; never scanned. Kept. */
    UNKNOWN_USER_DIR;

    public String label() {
        return name().toLowerCase();
    }

    public static EntryClass fromLabel(String label) {
        return valueOf(label.toUpperCase());
    }
}
