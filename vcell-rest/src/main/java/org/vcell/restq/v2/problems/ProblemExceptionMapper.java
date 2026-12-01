package org.vcell.restq.v2.problems;

import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

/**
 * The {@code /api/v2} exception mapper (docs/api-style-guide.md §9.4). {@link ProblemException} is a v2
 * type, so this never sees a v1 error. Other exceptions thrown from v2 endpoints reach v1's catch-all,
 * which hands v2 requests back to {@link ProblemResponses#ofThrowable}; errors the framework answers
 * itself are rewritten by {@link ProblemResponseFilter}.
 */
public class ProblemExceptionMapper {

    @Inject
    ProblemResponses problemResponses;

    @ServerExceptionMapper
    public Response toResponse(ProblemException e) {
        return problemResponses.ofThrowable(e);
    }
}
