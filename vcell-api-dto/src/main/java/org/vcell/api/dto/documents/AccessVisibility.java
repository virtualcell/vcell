package org.vcell.api.dto.documents;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Who may read a document version (docs/api-v2-database-families-design.md §2.3). {@link #UNKNOWN} is what a client
 * reads for a value added after it was built (docs/api-style-guide.md §2.2 rule 1); the server never sends it.
 */
@Schema(description = "Who may read the document version: only its owner ('private'), everyone ('public'), or its "
        + "owner and the users it is shared with ('shared'). A client must accept values it does not know.",
        enumeration = {"private", "public", "shared"})
public enum AccessVisibility {

    PRIVATE("private"),
    PUBLIC("public"),
    SHARED("shared"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    AccessVisibility(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The visibility with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static AccessVisibility fromValue(String value) {
        for (AccessVisibility v : values()) {
            if (v != UNKNOWN && v.value.equals(value)) {
                return v;
            }
        }
        return UNKNOWN;
    }
}
