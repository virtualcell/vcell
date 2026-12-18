package org.vcell.restq.v2.problems;

import java.util.List;

import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;

/**
 * Thrown by {@code /api/v2} code to answer with a problem of a catalogued type
 * (docs/api-style-guide.md §9). {@link ProblemExceptionMapper} turns it into the response.
 * {@code detail} must be safe to show to a user: never SQL, paths, stack traces or class names (§9.1).
 */
public class ProblemException extends RuntimeException {

    private final ProblemType type;
    private final String detail;
    private final List<FieldError> errors;
    private final String cursor;
    private final Integer maxTimes;

    public ProblemException(ProblemType type, String detail) {
        this(type, detail, null, null);
    }

    public ProblemException(ProblemType type, String detail, List<FieldError> errors) {
        this(type, detail, errors, null);
    }

    public ProblemException(ProblemType type, String detail, List<FieldError> errors, Throwable cause) {
        this(type, detail, errors, cause, null);
    }

    private ProblemException(ProblemType type, String detail, List<FieldError> errors, Throwable cause, String cursor) {
        this(type, detail, errors, cause, cursor, null);
    }

    private ProblemException(ProblemType type, String detail, List<FieldError> errors, Throwable cause, String cursor,
                             Integer maxTimes) {
        super(type.slug() + (detail == null ? "" : ": " + detail), cause);
        this.type = type;
        this.detail = detail;
        this.errors = errors == null ? List.of() : List.copyOf(errors);
        this.cursor = cursor;
        this.maxTimes = maxTimes;
    }

    /**
     * {@code 413 too-large} for a time-series or region-statistics query that would read more saved times than one
     * request may, with that most as the problem's {@code maxTimes} extension member
     * (docs/api-v2-time-series-design.md §5.2).
     */
    public static ProblemException tooManyTimes(String detail, int maxTimes) {
        return new ProblemException(ProblemType.TOO_LARGE, detail, null, null, null, maxTimes);
    }

    /**
     * {@code 410 cursor-expired} with the head cursor the client continues from, sent as the problem's {@code cursor}
     * extension member (docs/api-v2-run-control-design.md §3.3, style §9.2).
     */
    public static ProblemException cursorExpired(String detail, String headCursor) {
        return new ProblemException(ProblemType.CURSOR_EXPIRED, detail, null, null, headCursor);
    }

    public ProblemType type() {
        return type;
    }

    public String detail() {
        return detail;
    }

    public List<FieldError> errors() {
        return errors;
    }

    /** The {@code cursor} extension member, for {@code cursor-expired}; otherwise null. */
    public String cursor() {
        return cursor;
    }

    /** The {@code maxTimes} extension member, for {@link #tooManyTimes}; otherwise null. */
    public Integer maxTimes() {
        return maxTimes;
    }
}
