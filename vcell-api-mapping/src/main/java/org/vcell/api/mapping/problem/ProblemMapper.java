package org.vcell.api.mapping.problem;

import java.util.List;

import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;

/**
 * Builds RFC 9457 {@link Problem} bodies and maps between problem types and the domain exceptions the
 * desktop already handles (docs/api-style-guide.md §9.4): the server turns a domain exception into a
 * problem type, the desktop turns a problem back into a domain exception.
 */
public final class ProblemMapper {

    private ProblemMapper() {
    }

    /** A problem of a catalogued type. {@code detail} must be safe to show to a user (§9.1). */
    public static Problem problem(ProblemType type, String detail, String instance, String requestId,
                                  List<FieldError> errors) {
        return problem(type, detail, instance, requestId, errors, null);
    }

    /**
     * A problem of a catalogued type with the {@code cursor} extension member: the head cursor that
     * {@code cursor-expired} carries (docs/api-v2-run-control-design.md §3.3); null for every other type.
     */
    public static Problem problem(ProblemType type, String detail, String instance, String requestId,
                                  List<FieldError> errors, String cursor) {
        return problem(type, detail, instance, requestId, errors, cursor, null);
    }

    /**
     * A {@code too-many-requests} problem (docs/api-v2-anonymous-limits-design.md §3.5) with its {@code reason}
     * extension member: {@link Problem#REASON_RATE}, {@link Problem#REASON_HOURLY} or {@link Problem#REASON_CONCURRENCY}.
     */
    public static Problem tooManyRequests(String detail, String reason, String instance, String requestId) {
        return problem(ProblemType.TOO_MANY_REQUESTS, detail, instance, requestId, null, null, reason);
    }

    /**
     * A {@code too-large} problem of a time-series or region-statistics query that would read more saved times than one
     * request may (docs/api-v2-time-series-design.md §5.2), with its {@code maxTimes} extension member: that most.
     */
    public static Problem tooManyTimes(String detail, int maxTimes, String instance, String requestId) {
        return problem(ProblemType.TOO_LARGE, detail, instance, requestId, null, null, null, maxTimes);
    }

    private static Problem problem(ProblemType type, String detail, String instance, String requestId,
                                   List<FieldError> errors, String cursor, String reason) {
        return problem(type, detail, instance, requestId, errors, cursor, reason, null);
    }

    private static Problem problem(ProblemType type, String detail, String instance, String requestId,
                                   List<FieldError> errors, String cursor, String reason, Integer maxTimes) {
        if (type == ProblemType.UNKNOWN) {
            throw new IllegalArgumentException("the server never sends " + ProblemType.UNKNOWN);
        }
        return new Problem(type.type(), type.title(), type.status(), detail, instance, requestId,
                errors == null || errors.isEmpty() ? null : List.copyOf(errors), cursor, reason, maxTimes);
    }

    /**
     * A problem for an error status the framework produced (no route, wrong method, unreadable body, an
     * unexpected exception): the catalogued type for that status where there is exactly one, otherwise
     * RFC 9457's {@code about:blank} with the status's reason phrase as title.
     */
    public static Problem forStatus(int status, String reasonPhrase, String instance, String requestId) {
        ProblemType type = switch (status) {
            case 400 -> ProblemType.BAD_REQUEST;
            case 401 -> ProblemType.NOT_AUTHENTICATED;
            case 403 -> ProblemType.FORBIDDEN;
            case 404 -> ProblemType.NOT_FOUND;
            case 412 -> ProblemType.PRECONDITION_FAILED;
            case 413 -> ProblemType.REQUEST_TOO_LARGE;
            case 429 -> ProblemType.TOO_MANY_REQUESTS;
            case 503 -> ProblemType.SERVICE_UNAVAILABLE;
            default -> status >= 500 ? ProblemType.INTERNAL_ERROR : null;
        };
        if (type != null) {
            return problem(type, null, instance, requestId, null);
        }
        return aboutBlank(status, reasonPhrase, instance, requestId);
    }

    /**
     * RFC 9457's {@code about:blank} problem for a plain HTTP status, with the status's reason phrase as title:
     * the answer for a path no endpoint here serves (a route that does not exist, or an API area this server
     * does not serve; run-control design P5-10, dataset-metadata design DM-11), as distinct from
     * {@code not-found} for a missing object.
     */
    public static Problem aboutBlank(int status, String reasonPhrase, String instance, String requestId) {
        return new Problem(ProblemType.ABOUT_BLANK, reasonPhrase == null ? "HTTP " + status : reasonPhrase,
                status, null, instance, requestId, null);
    }

    /**
     * The problem type for a domain exception raised while serving a request. Anything not recognised is
     * a server fault ({@link ProblemType#INTERNAL_ERROR}); its message is not put on the wire.
     */
    public static ProblemType typeOf(Throwable e) {
        if (e instanceof ObjectNotFoundException) {
            return ProblemType.NOT_FOUND;
        }
        if (e instanceof PermissionException) {
            return ProblemType.FORBIDDEN;
        }
        return ProblemType.INTERNAL_ERROR;
    }

    /**
     * The domain exception the desktop throws for a problem it received: not found is an
     * {@link ObjectNotFoundException}; refusals are a {@link PermissionException}; a refused request is
     * an {@link IllegalArgumentException}; everything else (no results yet, a result over the size limit, refused run
     * requests, an expired cursor, a published document, a refused curation step, a stale {@code If-Match}, server
     * faults, unknown types)
     * is a {@link DataAccessException}, whose message carries the problem's detail, as RPC's exception text reaches
     * users today (docs/api-v2-run-control-design.md §4.1; docs/api-v2-database-families-design.md §4.1). A job with
     * no results is the plain {@link DataAccessException} the viewers already show for missing data
     * (docs/api-v2-dataset-metadata-design.md §5.1), not an {@link ObjectNotFoundException}. A result over the size
     * limit ({@code too-large}) is a {@link DataAccessException} too: the request was valid, but the result cannot be
     * served in that form, and the detail says what to ask for instead (docs/api-v2-field-values-mesh-design.md §2.6).
     * A desktop too old for this site ({@code client-too-old}) is a {@link DataAccessException} for the call that got
     * it; the desktop also notices the {@code 426} itself and asks the user to update (migration plan D-16).
     * Too many requests ({@code too-many-requests}, or any {@code 429}) is a {@link DataAccessException} saying
     * {@link #SERVER_BUSY}: the client has already waited {@code Retry-After} and retried once
     * (RetryAfterHttpClient), so the user is told the server is busy (docs/api-v2-anonymous-limits-design.md §3.5).
     */
    public static Exception toDomainException(Problem problem) {
        ProblemType type = problem == null ? ProblemType.UNKNOWN : ProblemType.fromType(problem.type());
        if (type == ProblemType.TOO_MANY_REQUESTS || (problem != null && problem.status() == 429)) {
            // still too many requests after the one retry the client makes (RetryAfterHttpClient)
            return new DataAccessException(SERVER_BUSY);
        }
        String message = message(problem);
        return switch (type) {
            case NOT_FOUND -> new ObjectNotFoundException(message);
            case NOT_AUTHENTICATED, ACCOUNT_NOT_LINKED, FORBIDDEN -> new PermissionException(message);
            case BAD_REQUEST, VALIDATION_FAILED, REQUEST_TOO_LARGE, IDEMPOTENCY_KEY_REUSED -> new IllegalArgumentException(message);
            case NO_RESULTS, TOO_LARGE, SIMULATION_RUNNING, TOO_MANY_JOBS, WRONG_SITE, DOCUMENT_PUBLISHED,
                 CURATION_TRANSITION, VERSION_NAME_LOCKED, NOT_COMPLETE, CURSOR_EXPIRED, EXPORT_EXPIRED, PRECONDITION_FAILED, CLIENT_TOO_OLD, TOO_MANY_REQUESTS, INTERNAL_ERROR,
                 SERVICE_UNAVAILABLE, UNKNOWN ->
                    new DataAccessException(message);
        };
    }

    /**
     * What a {@code 429 Too Many Requests} is reported as, once the client's one retry after {@code Retry-After} was
     * answered {@code 429} too (docs/api-v2-anonymous-access-design.md §4.3; plan D-20).
     */
    public static final String SERVER_BUSY = "The server is busy; try again shortly.";

    private static String message(Problem problem) {
        if (problem == null) {
            return "server error (no problem details)";
        }
        StringBuilder sb = new StringBuilder(problem.title() == null ? "HTTP " + problem.status() : problem.title());
        if (problem.detail() != null) {
            sb.append(": ").append(problem.detail());
        }
        if (problem.errors() != null) {
            for (FieldError fe : problem.errors()) {
                sb.append("; ").append(fe.field()).append(" ").append(fe.code());
            }
        }
        if (problem.requestId() != null) {
            sb.append(" (request id ").append(problem.requestId()).append(")");
        }
        return sb.toString();
    }
}
