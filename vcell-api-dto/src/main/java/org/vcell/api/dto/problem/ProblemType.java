package org.vcell.api.dto.problem;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * The catalogue of {@code /api/v2} problem types (docs/api-style-guide.md §9.3). A type's slug, and so
 * its {@link #type()} URI, is stable forever once published: adding a type is an additive change,
 * renaming or removing one is a breaking change.
 *
 * <p>{@link #UNKNOWN} is what a client gets from {@link #fromType(String)} for a type it does not know
 * (one added after the client was built); the server never sends it.
 */
public enum ProblemType {

    BAD_REQUEST("bad-request", "Malformed request", 400),
    VALIDATION_FAILED("validation-failed", "The request failed validation", 400),
    NOT_AUTHENTICATED("not-authenticated", "Authentication required", 401),
    ACCOUNT_NOT_LINKED("account-not-linked", "No VCell account is linked to this login", 403),
    FORBIDDEN("forbidden", "Not allowed", 403),
    NOT_FOUND("not-found", "Not found", 404),
    REQUEST_TOO_LARGE("request-too-large", "The request is over the size limit", 413),
    INTERNAL_ERROR("internal-error", "Unexpected server error", 500),
    SERVICE_UNAVAILABLE("service-unavailable", "A service the server depends on is unavailable", 503),
    /** Client side only: a type this client does not know. Never sent by the server. */
    UNKNOWN("unknown", "Unknown problem", 0);

    /** Prefix of every catalogued problem type URI. */
    public static final String TYPE_PREFIX = "/api/problems/";

    /** RFC 9457: the type of a problem that only repeats an HTTP status (405, 406, 415, ...). */
    public static final String ABOUT_BLANK = "about:blank";

    /**
     * The catalogue as text, for the Problem schema description in the OpenAPI spec (an annotation
     * needs a constant). {@code ProblemTypeTest} checks it against the constants.
     */
    public static final String CATALOGUE_DESCRIPTION =
            "bad-request (400), validation-failed (400), not-authenticated (401), account-not-linked (403), "
                    + "forbidden (403), not-found (404), request-too-large (413), internal-error (500), "
                    + "service-unavailable (503).";

    private final String slug;
    private final String title;
    private final int status;

    ProblemType(String slug, String title, int status) {
        this.slug = slug;
        this.title = title;
        this.status = status;
    }

    public String slug() {
        return slug;
    }

    /** The {@code type} member of the problem body: {@code /api/problems/<slug>}. */
    public String type() {
        return TYPE_PREFIX + slug;
    }

    public String title() {
        return title;
    }

    public int status() {
        return status;
    }

    /** The catalogued type with this {@code type} URI, or {@link #UNKNOWN}. */
    public static ProblemType fromType(String type) {
        if (type != null) {
            for (ProblemType t : values()) {
                if (t != UNKNOWN && t.type().equals(type)) {
                    return t;
                }
            }
        }
        return UNKNOWN;
    }

    /** The catalogue described from the constants, to check {@link #CATALOGUE_DESCRIPTION}. */
    static String describeCatalogue() {
        return Arrays.stream(values()).filter(t -> t != UNKNOWN)
                .map(t -> t.slug + " (" + t.status + ")")
                .collect(Collectors.joining(", ")) + ".";
    }
}
