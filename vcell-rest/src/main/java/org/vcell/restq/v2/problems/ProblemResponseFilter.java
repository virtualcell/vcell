package org.vcell.restq.v2.problems;

import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.server.ServerResponseFilter;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;

/**
 * Makes every {@code /api/v2} error a problem (docs/api-style-guide.md §9), including the ones the
 * framework answers itself: a refused login (401 from {@code @Authenticated}), an unreadable request
 * body (400), a wrong method (405) or media type (415). Such a response's body, if any, is replaced by
 * the problem for its status; its headers (for example {@code WWW-Authenticate}) are kept. v1 responses
 * are not touched.
 */
public class ProblemResponseFilter {

    private static final MediaType PROBLEM = MediaType.valueOf(Problem.MEDIA_TYPE);

    @Inject
    ProblemResponses problemResponses;

    @ServerResponseFilter
    public void toProblem(ContainerRequestContext request, ContainerResponseContext response) {
        if (response.getStatus() < 400 || response.getEntity() instanceof Problem
                || !ApiV2.isV2Path(request.getUriInfo().getPath())) {
            return;
        }
        Problem problem = problemResponses.forStatus(response.getStatus(), response.getStatusInfo().getReasonPhrase());
        response.setEntity(problem, null, PROBLEM);
    }
}
