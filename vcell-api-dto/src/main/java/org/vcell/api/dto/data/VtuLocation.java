package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Where a VTU variable's values sit in its VTU mesh (docs/api-v2-3d-viewer-data-design.md §5): on cells or on points
 * ({@code VtuVarInfo.DataType}). {@link #UNKNOWN} is client side only (style guide §2.2 rule 1).
 */
@Schema(description = "Where a VTU variable's values sit in its VTU mesh: one per cell, or one per point. A client must "
        + "accept values it does not know.", enumeration = {"cell", "point"})
public enum VtuLocation {

    CELL("cell"),
    POINT("point"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    VtuLocation(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The location with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static VtuLocation fromValue(String value) {
        for (VtuLocation l : values()) {
            if (l != UNKNOWN && l.value.equals(value)) {
                return l;
            }
        }
        return UNKNOWN;
    }
}
