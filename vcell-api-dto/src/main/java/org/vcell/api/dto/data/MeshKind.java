package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * What kind of mesh a dataset's values are indexed by (docs/api-v2-field-values-mesh-design.md §2.2).
 * {@link #UNKNOWN} is what a client reads for a value added after it was built (docs/api-style-guide.md §2.2
 * rule 1); the server never sends it.
 */
@Schema(description = "The kind of mesh: 'cartesian' (a regular grid of volume elements with membrane elements "
        + "between them: VCell's finite volume solvers and field data), 'moving-boundary' (a regular grid whose "
        + "front moves; only the grid is described), or 'chombo' (the Chombo embedded boundary solver's grid). A "
        + "client must accept values it does not know.",
        enumeration = {"cartesian", "moving-boundary", "chombo"})
public enum MeshKind {

    CARTESIAN("cartesian"),
    MOVING_BOUNDARY("moving-boundary"),
    CHOMBO("chombo"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    MeshKind(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The kind with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static MeshKind fromValue(String value) {
        for (MeshKind k : values()) {
            if (k != UNKNOWN && k.value.equals(value)) {
                return k;
            }
        }
        return UNKNOWN;
    }
}
