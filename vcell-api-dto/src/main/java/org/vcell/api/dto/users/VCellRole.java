package org.vcell.api.dto.users;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A VCell role the signed-in user holds (docs/api-v2-identity-events-design.md §3): the claims of VCell's database,
 * never a claim in the sign-in token (docs/api-style-guide.md §10.7). {@link #UNKNOWN} is what a client reads for a
 * value added after it was built (style §2.2 rule 1); the server never sends it.
 */
@Schema(description = "A VCell role of the signed-in user, from VCell's database: 'admin' (VCell administrator), "
        + "'power-user' (exempt from the desktop's run-size checks), 'publication-editor' (edits publications), "
        + "'support' (VCell support staff). A client must accept values it does not know.",
        enumeration = {"admin", "power-user", "publication-editor", "support"})
public enum VCellRole {

    ADMIN("admin"),
    POWER_USER("power-user"),
    PUBLICATION_EDITOR("publication-editor"),
    SUPPORT("support"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    VCellRole(String value) {
        this.value = value;
    }

    /** The wire value. */
    @JsonValue
    public String value() {
        return value;
    }

    /** The role with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static VCellRole fromValue(String value) {
        for (VCellRole r : values()) {
            if (r != UNKNOWN && r.value.equals(value)) {
                return r;
            }
        }
        return UNKNOWN;
    }
}
