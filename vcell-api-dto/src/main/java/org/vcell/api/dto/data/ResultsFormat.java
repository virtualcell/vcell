package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * How a dataset's results are stored, which decides how a viewer reads them
 * (docs/api-v2-dataset-metadata-design.md §2.2). {@link #UNKNOWN} is what a client reads for a value added after
 * it was built (docs/api-style-guide.md §2.2 rule 1); the server never sends it.
 */
@Schema(description = "How the dataset's results are stored: 'finite-volume' (VCell's finite volume solvers, "
        + "and field data), 'chombo' (the Chombo embedded boundary solver), 'moving-boundary', 'comsol', or "
        + "'nonspatial' (ODE, stochastic, rule-based and Langevin batch results). A client must accept values it "
        + "does not know.",
        enumeration = {"finite-volume", "chombo", "moving-boundary", "comsol", "nonspatial"})
public enum ResultsFormat {

    FINITE_VOLUME("finite-volume"),
    CHOMBO("chombo"),
    MOVING_BOUNDARY("moving-boundary"),
    COMSOL("comsol"),
    NONSPATIAL("nonspatial"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    ResultsFormat(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The format with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static ResultsFormat fromValue(String value) {
        for (ResultsFormat f : values()) {
            if (f != UNKNOWN && f.value.equals(value)) {
                return f;
            }
        }
        return UNKNOWN;
    }
}
