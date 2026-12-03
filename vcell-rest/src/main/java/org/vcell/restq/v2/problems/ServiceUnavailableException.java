package org.vcell.restq.v2.problems;

import org.vcell.api.dto.problem.ProblemType;

/**
 * A {@code 503 service-unavailable} problem that tells the client when to try again: {@link ProblemResponses} adds
 * {@code Retry-After} (seconds) to the response. Only for failures known to be transient (docs/api-style-guide.md §9;
 * docs/api-v2-dataset-metadata-design.md §2.4, DM-9: simulation storage that did not answer in time, or every storage
 * worker busy).
 */
public class ServiceUnavailableException extends ProblemException {

    private final int retryAfterSeconds;

    public ServiceUnavailableException(String detail, int retryAfterSeconds, Throwable cause) {
        super(ProblemType.SERVICE_UNAVAILABLE, detail, null, cause);
        if (retryAfterSeconds < 1) {
            throw new IllegalArgumentException("Retry-After is at least one second: " + retryAfterSeconds);
        }
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** The {@code Retry-After} value, in seconds. */
    public int retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
