package org.vcell.api.dto.users;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Who the signed-in caller is to VCell: {@code GET /api/v2/users/me} (docs/api-v2-identity-events-design.md §3, ID-1,
 * ID-4, ID-5). A login with no linked VCell account is an answer, not an error: {@code linked} is false and the other
 * fields are absent, except {@code roles}, which is empty.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The signed-in user's VCell account and roles. For a login with no linked VCell account, "
        + "'linked' is false, 'roles' is empty and the other fields are absent.")
public record MyAccount(
        @Schema(required = true, description = "Whether this login is linked to a VCell account.")
        boolean linked,
        @Schema(description = "The VCell user's id. Absent when not linked.", example = "1234567")
        String userId,
        @Schema(description = "The VCell user name. Absent when not linked.", example = "jdoe")
        String userName,
        @Schema(required = true, description = "The VCell roles this user holds, from VCell's database (never from "
                + "a claim in the sign-in token), sorted; empty when none or not linked.")
        List<VCellRole> roles,
        @Schema(description = "When this login was linked to the VCell account. Absent when not linked.")
        OffsetDateTime linkedAt) {

    /** The answer for a login with no linked VCell account. */
    public static MyAccount notLinked() {
        return new MyAccount(false, null, null, List.of(), null);
    }
}
