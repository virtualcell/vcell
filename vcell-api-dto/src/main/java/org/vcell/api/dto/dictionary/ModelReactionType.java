package org.vcell.api.dto.dictionary;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The kind of a reaction saved in a model ({@code ReactionDescription.ReactionType}). {@link #UNKNOWN} is what a
 * client reads for a value added after it was built (docs/api-style-guide.md §2.2 rule 1); the server never sends it.
 */
@Schema(description = "The kind of reaction: a simple reaction or a flux across a membrane, reversible or not. A "
        + "client must accept values it does not know.",
        enumeration = {"simple-reversible", "simple-irreversible", "flux-reversible", "flux-irreversible"})
public enum ModelReactionType {

    SIMPLE_REVERSIBLE("simple-reversible"),
    SIMPLE_IRREVERSIBLE("simple-irreversible"),
    FLUX_REVERSIBLE("flux-reversible"),
    FLUX_IRREVERSIBLE("flux-irreversible"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    ModelReactionType(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The type with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static ModelReactionType fromValue(String value) {
        for (ModelReactionType t : values()) {
            if (t != UNKNOWN && t.value.equals(value)) {
                return t;
            }
        }
        return UNKNOWN;
    }
}
