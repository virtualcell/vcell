package org.vcell.api.dto.documents;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The kind of a top-level document that uses another object (docs/api-v2-database-families-design.md §2.3).
 * {@link #UNKNOWN} is what a client reads for a value added after it was built (docs/api-style-guide.md §2.2 rule
 * 1); the server never sends it.
 */
@Schema(description = "The kind of document: a BioModel or a MathModel. A client must accept values it does not "
        + "know.",
        enumeration = {"biomodel", "mathmodel"})
public enum DocumentKind {

    BIOMODEL("biomodel"),
    MATHMODEL("mathmodel"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    DocumentKind(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The kind with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static DocumentKind fromValue(String value) {
        for (DocumentKind k : values()) {
            if (k != UNKNOWN && k.value.equals(value)) {
                return k;
            }
        }
        return UNKNOWN;
    }
}
