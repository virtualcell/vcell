package org.vcell.api.dto.documents;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The curation state of a BioModel or MathModel version (docs/api-v2-database-families-design.md §2.3, §2.7). The
 * owner moves a version from {@link #CURRENT} to {@link #ARCHIVED} only; {@link #PUBLISHED} is set by a curator
 * through the publication workflow (Q-2), so it appears in responses and is never accepted in a request.
 * {@link #UNKNOWN} is what a client reads for a value added after it was built (docs/api-style-guide.md §2.2 rule
 * 1); the server never sends it.
 */
@Schema(description = "The curation state of a document version: 'current' (editable history), 'archived' (frozen "
        + "by its owner, cannot be deleted) or 'published' (archived and published by a curator through the "
        + "publication workflow). The owner can only archive; 'published' is never accepted in a request. A client "
        + "must accept values it does not know.",
        enumeration = {"current", "archived", "published"})
public enum CurationState {

    CURRENT("current"),
    ARCHIVED("archived"),
    /** Responses only: set by a curator through the publication workflow, never through a request here. */
    PUBLISHED("published"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    CurationState(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The state with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static CurationState fromValue(String value) {
        for (CurationState s : values()) {
            if (s != UNKNOWN && s.value.equals(value)) {
                return s;
            }
        }
        return UNKNOWN;
    }
}
