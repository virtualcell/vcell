package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The kind of domain a VTU variable lives on (docs/api-v2-3d-viewer-data-design.md §5): VCell's
 * {@code VariableType.VariableDomain}, one to one. {@link #UNDETERMINED} is a value the server sends (the domain's
 * {@code VARIABLEDOMAIN_UNKNOWN}); {@link #UNKNOWN} is what a client reads for a value added after it was built (style
 * guide §2.2 rule 1, §6.1); the server never sends it.
 */
@Schema(description = "The kind of domain a VTU variable lives on: volume, membrane, contour, nonspatial, point, "
        + "post-processing, or 'undetermined'. A client must accept values it does not know.",
        enumeration = {"volume", "membrane", "contour", "nonspatial", "point", "post-processing", "undetermined"})
public enum VtuDomainKind {

    VOLUME("volume"),
    MEMBRANE("membrane"),
    CONTOUR("contour"),
    NONSPATIAL("nonspatial"),
    POINT("point"),
    POST_PROCESSING("post-processing"),
    /** Sent by the server: the domain's {@code VARIABLEDOMAIN_UNKNOWN}. */
    UNDETERMINED("undetermined"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    VtuDomainKind(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The kind with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static VtuDomainKind fromValue(String value) {
        for (VtuDomainKind k : values()) {
            if (k != UNKNOWN && k.value.equals(value)) {
                return k;
            }
        }
        return UNKNOWN;
    }
}
