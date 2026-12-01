package org.vcell.api.dto.problem;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * RFC 9457 Problem Details, the body of every {@code /api/v2} error
 * ({@code Content-Type: application/problem+json}; docs/api-style-guide.md §9.1).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "RFC 9457 problem details: the body of every /api/v2 error, sent as "
        + "application/problem+json. Clients branch on 'type'. Problem types (under /api/problems/): "
        + ProblemType.CATALOGUE_DESCRIPTION)
public record Problem(
        @Schema(required = true, description = "The machine-readable problem type: a relative URI "
                + "/api/problems/<slug>, stable once published, or 'about:blank' for a plain HTTP status.",
                example = "/api/problems/not-authenticated")
        String type,
        @Schema(required = true, description = "Fixed human-readable label of the problem type.",
                example = "Authentication required")
        String title,
        @Schema(required = true, description = "The HTTP status code, repeated.", example = "401")
        int status,
        @Schema(description = "Explanation for this occurrence, safe to show to a user.")
        String detail,
        @Schema(description = "The request path.", example = "/api/v2/users/me/preferences")
        String instance,
        @Schema(description = "The request id (also in the X-Request-Id header), to quote in a support request.")
        String requestId,
        @Schema(description = "For a failed validation: one entry per invalid field.")
        List<FieldError> errors,
        @Schema(description = "For cursor-expired (410) only: a cursor at the head of the event log. Re-read the "
                + "resources you follow, then poll again with this cursor as 'after'.")
        String cursor) {

    /** A problem without the {@code cursor} extension member (every type but {@code cursor-expired}). */
    public Problem(String type, String title, int status, String detail, String instance, String requestId,
                   List<FieldError> errors) {
        this(type, title, status, detail, instance, requestId, errors, null);
    }

    /** The media type of a problem body. */
    public static final String MEDIA_TYPE = "application/problem+json";
}
