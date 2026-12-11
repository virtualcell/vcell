package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Whether an image of a particle (hybrid) run draws the particles. {@link #UNKNOWN} is what a client reads for a value added after it was built (style §2.2 rule 1); the server
 * never sends it, and refuses it in a request.
 */
@Schema(description = "Whether an image of a particle (hybrid) run draws the particles. A client must accept values it does not know.",
        enumeration = {"none", "selected"})
public enum ExportParticleMode {

    NONE("none"),
    SELECTED("selected"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    ExportParticleMode(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The constant with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static ExportParticleMode fromValue(String value) {
        for (ExportParticleMode v : values()) {
            if (v != UNKNOWN && v.value.equals(value)) {
                return v;
            }
        }
        return UNKNOWN;
    }
}
