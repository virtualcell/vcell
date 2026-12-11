package org.vcell.api.dto.dictionary;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The role of a species in a saved reaction. {@link #UNKNOWN} is what a client reads for a value added after it was
 * built (docs/api-style-guide.md §2.2 rule 1); the server never sends it.
 */
@Schema(description = "The role of a species in a reaction: 'flux' is the species a flux carries across a membrane. "
        + "A client must accept values it does not know.",
        enumeration = {"reactant", "product", "catalyst", "flux"})
public enum ReactionParticipantRole {

    REACTANT("reactant"),
    PRODUCT("product"),
    CATALYST("catalyst"),
    FLUX("flux"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    ReactionParticipantRole(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The role with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static ReactionParticipantRole fromValue(String value) {
        for (ReactionParticipantRole r : values()) {
            if (r != UNKNOWN && r.value.equals(value)) {
                return r;
            }
        }
        return UNKNOWN;
    }
}
