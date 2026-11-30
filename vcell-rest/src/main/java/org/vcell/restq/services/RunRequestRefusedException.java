package org.vcell.restq.services;

/**
 * A start or stop that the writer refuses before recording a request (docs/sched-run-request-proposal.md §3.8): a
 * run is active or a start is already pending ({@code simulation-running}), or a non-admin's scan is over the
 * per-scan limit ({@code too-many-jobs}). v1 answers it as a 409 with the slug in its message; v2 as the problem
 * type of that slug.
 */
public class RunRequestRefusedException extends Exception {

    private final String problem;
    private final String detail;

    public RunRequestRefusedException(String problem, String detail) {
        super(problem + ": " + detail);
        this.problem = problem;
        this.detail = detail;
    }

    /** The problem slug, as stored in {@code vc_simrunrequest.problem} by sched for the same refusal. */
    public String problem() {
        return problem;
    }

    /** Why, safe to show to a user. */
    public String detail() {
        return detail;
    }
}
