package org.vcell.restq.v2.data;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.restq.v2.problems.ProblemResponses;

/**
 * The body limit of {@code POST …/field-values/query} (docs/api-v2-field-values-mesh-design.md §4.3: 64 KB; build
 * step 7), before the body is read: a {@code Content-Length} over {@value ClientFunctions#MAX_BODY_BYTES} bytes is
 * {@code 400 validation-failed} (code {@code too-many}, design §2.6) without the body being read or parsed. A body sent
 * without a length (chunked) is read up to the server's own limit ({@code quarkus.http.limits.max-body-size}) and
 * refused by the endpoint after it is read, by the bytes it took ({@link FieldValuesResource#queryFieldValues}).
 */
public class FieldValuesQueryBodyLimit {

    /** The path of the query endpoint, after {@code /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}}. */
    static final String SUFFIX = "/field-values/query";

    @Inject
    ProblemResponses problemResponses;

    @ServerRequestFilter(preMatching = true)
    public Response limit(ContainerRequestContext request) {
        if (!HttpMethod.POST.equals(request.getMethod())) {
            return null;
        }
        String path = request.getUriInfo().getPath();
        if (path == null || !path.endsWith(SUFFIX) || !path.contains("/data/simulations/")) {
            return null;
        }
        String length = request.getHeaderString(HttpHeaders.CONTENT_LENGTH);
        long bytes;
        try {
            bytes = length == null ? -1 : Long.parseLong(length.trim());
        } catch (NumberFormatException e) {
            return null;   // the HTTP layer refuses a malformed length itself
        }
        if (bytes <= ClientFunctions.MAX_BODY_BYTES) {
            return null;
        }
        return problemResponses.of(ProblemType.VALIDATION_FAILED, "The query body is over its limit of "
                + ClientFunctions.MAX_BODY_BYTES + " bytes.", List.of(ClientFunctions.bodyTooLarge(bytes)), null);
    }
}
