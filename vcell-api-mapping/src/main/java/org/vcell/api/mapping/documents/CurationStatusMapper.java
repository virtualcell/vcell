package org.vcell.api.mapping.documents;

import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.util.document.VersionFlag;

/**
 * Maps a document version's curation state between the wire ({@link CurationStatus}) and the domain's
 * {@link VersionFlag} (docs/api-v2-database-families-design.md §2.3, §2.7). The mapping is one to one; which
 * transitions a request may ask for (only {@code current} to {@code archived}, Q-2) is the service's rule, not the
 * mapper's.
 */
public final class CurationStatusMapper {

    private CurationStatusMapper() {
    }

    /** Domain to wire. */
    public static CurationStatus toDto(VersionFlag flag) {
        return new CurationStatus(stateOf(flag));
    }

    /** Domain to wire: the state of a version flag. */
    public static CurationState stateOf(VersionFlag flag) {
        if (flag == null) {
            throw new IllegalArgumentException("a saved version always has a version flag");
        }
        if (flag.isCurrent()) {
            return CurationState.CURRENT;
        }
        if (flag.isArchived()) {
            return CurationState.ARCHIVED;
        }
        if (flag.isPublished()) {
            return CurationState.PUBLISHED;
        }
        throw new IllegalArgumentException("unexpected version flag " + flag.getIntValue());
    }

    /** Wire to domain. */
    public static VersionFlag toVersionFlag(CurationStatus status) {
        return toVersionFlag(status == null ? null : status.state());
    }

    /**
     * Wire to domain: the version flag of a state.
     *
     * @throws IllegalArgumentException for a missing state, or one this client does not know ({@code UNKNOWN}):
     *                                  no version flag means it, and guessing one could show a frozen version as
     *                                  editable or the reverse
     */
    public static VersionFlag toVersionFlag(CurationState state) {
        if (state == null) {
            throw new IllegalArgumentException("no curation state");
        }
        return switch (state) {
            case CURRENT -> VersionFlag.Current;
            case ARCHIVED -> VersionFlag.Archived;
            case PUBLISHED -> VersionFlag.Published;
            case UNKNOWN -> throw new IllegalArgumentException("a curation state this client does not know");
        };
    }
}
