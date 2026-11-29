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

    public ProblemException(ProblemType type, String detail) {
        this(type, detail, null, null);
    }

    public ProblemException(ProblemType type, String detail, List<FieldError> errors) {
        this(type, detail, errors, null);
    }

    public ProblemException(ProblemType type, String detail, List<FieldError> errors, Throwable cause) {
        super(type.slug() + (detail == null ? "" : ": " + detail), cause);
        this.type = type;
        this.detail = detail;
        this.errors = errors == null ? List.of() : List.copyOf(errors);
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
}
