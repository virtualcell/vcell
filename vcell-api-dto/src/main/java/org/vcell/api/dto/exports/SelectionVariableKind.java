package org.vcell.api.dto.exports;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The kind of variable a selection samples, which decides whether it reads elements or regions: the selection's
 * {@code VariableType} on the RPC wire. {@link #UNKNOWN} is client side only; the server refuses it.
 */
@Schema(description = "The kind of variable the selection samples: volume elements, volume regions, post-processing "
        + "image pixels, membrane elements or membrane regions. A client must accept values it does not know.",
        enumeration = {"volume", "volume-region", "post-processing", "membrane", "membrane-region"})
public enum SelectionVariableKind {
    VOLUME("volume"),
    VOLUME_REGION("volume-region"),
    POST_PROCESSING("post-processing"),
    MEMBRANE("membrane"),
    MEMBRANE_REGION("membrane-region"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    SelectionVariableKind(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The kind with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static SelectionVariableKind fromValue(String value) {
        for (SelectionVariableKind k : values()) {
            if (k != UNKNOWN && k.value.equals(value)) {
                return k;
            }
        }
        return UNKNOWN;
    }
}
