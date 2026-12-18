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
        String cursor,
        @Schema(description = "For too-many-requests (429) only: which of the caller's anonymous limits was reached: "
                + "'rate' (the short-term rate), 'hourly' (the hourly allowance) or 'concurrency' (too many requests "
                + "in progress at once). Wait Retry-After seconds and retry, or sign in.", example = "rate")
        String reason,
        @Schema(description = "For too-large (413) from a time-series or region-statistics query only, when it would "
                + "read more saved times than one request may: the most saved times one request may read, counted "
                + "after the window's 'every'. Split the window into requests of at most this many saved times.",
                example = "512")
        Integer maxTimes) {

    /** A problem without the {@code cursor}, {@code reason} and {@code maxTimes} extension members. */
    public Problem(String type, String title, int status, String detail, String instance, String requestId,
                   List<FieldError> errors) {
        this(type, title, status, detail, instance, requestId, errors, null, null, null);
    }

    /** A problem with the {@code cursor} extension member (cursor-expired) and without {@code reason}. */
    public Problem(String type, String title, int status, String detail, String instance, String requestId,
                   List<FieldError> errors, String cursor) {
        this(type, title, status, detail, instance, requestId, errors, cursor, null, null);
    }

    /** A problem with the {@code cursor} and {@code reason} extension members and without {@code maxTimes}. */
    public Problem(String type, String title, int status, String detail, String instance, String requestId,
                   List<FieldError> errors, String cursor, String reason) {
        this(type, title, status, detail, instance, requestId, errors, cursor, reason, null);
    }

    /** The {@code reason} of a {@code too-many-requests} problem: the per-address token bucket of short-term use. */
    public static final String REASON_RATE = "rate";
    /** The {@code reason} of a {@code too-many-requests} problem: the per-address hourly token bucket. */
    public static final String REASON_HOURLY = "hourly";
    /** The {@code reason} of a {@code too-many-requests} problem: too many of the address's requests in progress. */
    public static final String REASON_CONCURRENCY = "concurrency";

    /** The media type of a problem body. */
    public static final String MEDIA_TYPE = "application/problem+json";
}
