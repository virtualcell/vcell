package org.vcell.restq.v2.problems;

import org.vcell.api.dto.problem.ProblemType;

/**
 * A {@code 401 not-authenticated} problem an endpoint raises itself, for a caller it admits only when signed in: {@link
 * ProblemResponses} adds {@code WWW-Authenticate: Bearer} (RFC 9110 §11.6.1), as {@link AuthenticationFailureProblems}
 * does for a token refused before routing. For example a public data read while {@code vcell.api.data.anonymous} is
 * off (docs/api-v2-dataset-metadata-design.md §2.5, DM-22).
 */
public class SignInRequiredException extends ProblemException {

    /** The challenge sent with the 401. */
    public static final String CHALLENGE = "Bearer";

    public SignInRequiredException(String detail) {
        super(ProblemType.NOT_AUTHENTICATED, detail, null);
    }
}
