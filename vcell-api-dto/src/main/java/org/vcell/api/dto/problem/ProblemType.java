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
    /**
     * The simulation and job exist and the caller can read them, but the job has no results: it never ran, or
     * wrote nothing yet (docs/api-v2-dataset-metadata-design.md §2.4, DM-8). Distinct from {@link #NOT_FOUND}.
     */
    NO_RESULTS("no-results", "No results", 404),
    /** A start while the simulation's latest run is still active, or a start is already pending. */
    SIMULATION_RUNNING("simulation-running", "The simulation is already running", 409),
    /** The simulation's job count (its scan count) is over the per-scan limit for a non-administrator. */
    TOO_MANY_JOBS("too-many-jobs", "The simulation has more jobs than allowed", 409),
    /** A stop of a run whose jobs belong to another VCell site, which this site may not touch. */
    WRONG_SITE("wrong-site", "The run belongs to another VCell site", 409),
    /**
     * A change of access on a published document: published documents stay public
     * (docs/api-v2-database-families-design.md §2.4, P4-6).
     */
    DOCUMENT_PUBLISHED("document-published", "The document is published", 409),
    /**
     * A curation state change this resource does not make: a backward step, or {@code published} from any state,
     * which only a curator sets, through the publication workflow (docs/api-v2-database-families-design.md §2.4,
     * §2.7, Q-2). The {@code detail} names the allowed step.
     */
    CURATION_TRANSITION("curation-transition", "The curation state cannot change this way", 409),
    /**
     * A change to the name of a version whose name cannot change: an archived or published version, which is frozen,
     * or one saved before 2005, which has no place to keep a name (docs/api-v2-database-families-design.md §2.10). The
     * {@code detail} says which.
     */
    VERSION_NAME_LOCKED("version-name-locked", "The version's name cannot change", 409),
    /**
     * A read of a resource's output before it exists: an export job's file before the job completed, or of a job
     * that failed (docs/api-v2-exports-postprocessing-design.md §4.6, CD-95). Read the job's state, then retry.
     */
    NOT_COMPLETE("not-complete", "The output is not ready", 409),
    /** An event cursor older than the log's retention: re-read the resources and continue from a new cursor. */
    CURSOR_EXPIRED("cursor-expired", "The cursor has expired", 410),
    /**
     * An export's output past its retention: the file was removed, or the job row itself has aged out
     * (docs/api-v2-exports-postprocessing-design.md EX-9, CD-95). Export again.
     */
    EXPORT_EXPIRED("export-expired", "The export has expired", 410),
    /**
     * A write with an {@code If-Match} that no longer matches the resource's {@code ETag}: someone changed it since
     * the caller read it (style §9.2; docs/api-v2-database-families-design.md §2.6, P4-5, P4-26).
     */
    PRECONDITION_FAILED("precondition-failed", "The resource has changed since it was read", 412),
    REQUEST_TOO_LARGE("request-too-large", "The request is over the size limit", 413),
    /**
     * The <em>result</em> is over a size limit (distinct from {@link #REQUEST_TOO_LARGE}, a request body over the
     * limit): the JSON form of a bulk array over its cap, whose {@code detail} names the Arrow media type to ask for
     * instead, or any form over the hard limit, whose {@code detail} points to an export
     * (docs/api-v2-field-values-mesh-design.md §2.6, FM-2, FM-12; style guide §2.4 rule 4).
     */
    TOO_LARGE("too-large", "The result is over the size limit", 413),
    /**
     * An {@code Idempotency-Key} reused, within its window, with a different request body
     * (docs/api-v2-exports-postprocessing-design.md EX-5, CD-95). Use a new key for a new request.
     */
    IDEMPOTENCY_KEY_REUSED("idempotency-key-reused", "The idempotency key was used for a different request", 422),
    /**
     * A VCell desktop ({@code VCell-Client: vcell-desktop}) whose {@code VCell-Client-Version} is below this site's
     * minimum client version: it must be updated before it may use {@code /api/v2} (migration plan D-16, decision C).
     * The {@code detail} names where to download the current version. {@code GET /api/v2/version} is never refused.
     */
    CLIENT_TOO_OLD("client-too-old", "This version of VCell is no longer supported", 426),
    /**
     * An anonymous caller (no token, or a login with no linked VCell account) over its share of this server: its
     * per-address token buckets or its per-address concurrency (docs/api-v2-anonymous-limits-design.md §3.2, §3.5,
     * D20-7; the hosted viewer's HV-17). Sent with {@code Retry-After}; the extension member {@code reason} is
     * {@code rate}, {@code hourly} or {@code concurrency}. Signing in removes the anonymous limits.
     */
    TOO_MANY_REQUESTS("too-many-requests", "Too many requests", 429),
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
                    + "forbidden (403), not-found (404), no-results (404), simulation-running (409), too-many-jobs (409), "
                    + "wrong-site (409), document-published (409), curation-transition (409), version-name-locked (409), not-complete (409), "
                    + "cursor-expired (410), export-expired (410), precondition-failed (412), request-too-large (413), "
                    + "too-large (413), idempotency-key-reused (422), client-too-old (426), too-many-requests (429), "
                    + "internal-error (500), service-unavailable (503).";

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
