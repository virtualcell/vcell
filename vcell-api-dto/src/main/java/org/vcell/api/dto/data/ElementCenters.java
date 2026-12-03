package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * How a volume element's index maps to a position (docs/api-v2-field-values-mesh-design.md §2.2, FM-6).
 * {@link #UNKNOWN} is what a client reads for a value added after it was built (docs/api-style-guide.md §2.2
 * rule 1); the server never sends it.
 */
@Schema(description = "Where a volume element lies. 'nodes': element i of an axis is at origin + i * extent / "
        + "(N - 1), the first element on the origin and the last on origin + extent (VCell's finite volume "
        + "solvers); 'cell-centers': element i is at origin + (i + 0.5) * extent / N (the moving boundary "
        + "solver). On an axis with one element, the element is at origin + extent / 2. A client must accept values "
        + "it does not know.",
        enumeration = {"nodes", "cell-centers"})
public enum ElementCenters {

    NODES("nodes"),
    CELL_CENTERS("cell-centers"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    ElementCenters(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The convention with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static ElementCenters fromValue(String value) {
        for (ElementCenters c : values()) {
            if (c != UNKNOWN && c.value.equals(value)) {
                return c;
            }
        }
        return UNKNOWN;
    }
}
