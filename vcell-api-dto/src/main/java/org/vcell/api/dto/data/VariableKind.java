package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Where a dataset variable's values live (docs/api-v2-dataset-metadata-design.md §2.2): VCell's variable types.
 * {@link #UNDETERMINED} is a value the server sends, for a function whose type could not be determined (the
 * domain's {@code VariableType.UNKNOWN}). {@link #UNKNOWN} is what a client reads for a value added after it was
 * built (docs/api-style-guide.md §2.2 rule 1); the server never sends it.
 */
@Schema(description = "Where the variable's values live: on volume elements, membrane elements or contour "
        + "elements; one value per volume, membrane or contour region; one value per time ('nonspatial'); at a "
        + "point; from post-processing; or 'undetermined' for a function whose type could not be determined. A "
        + "client must accept values it does not know.",
        enumeration = {"volume", "membrane", "contour", "volume-region", "membrane-region", "contour-region",
                "nonspatial", "point", "post-processing", "undetermined"})
public enum VariableKind {

    VOLUME("volume"),
    MEMBRANE("membrane"),
    CONTOUR("contour"),
    VOLUME_REGION("volume-region"),
    MEMBRANE_REGION("membrane-region"),
    CONTOUR_REGION("contour-region"),
    NONSPATIAL("nonspatial"),
    POINT("point"),
    POST_PROCESSING("post-processing"),
    /** Sent by the server: a function whose type could not be determined. */
    UNDETERMINED("undetermined"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    VariableKind(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The kind with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static VariableKind fromValue(String value) {
        for (VariableKind k : values()) {
            if (k != UNKNOWN && k.value.equals(value)) {
                return k;
            }
        }
        return UNKNOWN;
    }
}
