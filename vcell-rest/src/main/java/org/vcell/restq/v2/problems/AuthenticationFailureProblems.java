package org.vcell.restq.v2.problems;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.security.AuthenticationCompletionException;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.AuthenticationRedirectException;
import io.vertx.core.http.HttpHeaders;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.restq.v2.ApiV2;

/**
 * A token that fails authentication (expired, malformed, wrong issuer) is refused by Quarkus's proactive
 * authentication before the request reaches JAX-RS, with a bare 401 and no body. For {@code /api/v2} this
 * Vert.x failure handler answers the same 401 as a {@code not-authenticated} problem
 * (docs/api-style-guide.md §9); v1 routes keep Quarkus's default. Pattern from the Quarkus guide
 * "Proactive authentication", customizing the authentication exception response.
 */
@ApplicationScoped
public class AuthenticationFailureProblems {

    @Inject
    ObjectMapper objectMapper;

    void register(@Observes Router router) {
        router.route(ApiV2.PATH + "/*").order(-1).failureHandler(this::handle);
    }

    void handle(RoutingContext rc) {
        Throwable failure = rc.failure();
        if (rc.response().headWritten() || failure instanceof AuthenticationRedirectException
                || !(failure instanceof AuthenticationFailedException || failure instanceof AuthenticationCompletionException)) {
            rc.next();
            return;
        }
        String requestId = ProblemResponses.requestId(rc);
        ProblemResponses.log(401, ProblemType.NOT_AUTHENTICATED.slug(), requestId, null);
        Problem problem = ProblemMapper.problem(ProblemType.NOT_AUTHENTICATED,
                "The access token is missing, invalid or expired. Sign in again.", rc.normalizedPath(), requestId, null);
        String body;
        try {
            body = objectMapper.writeValueAsString(problem);
        } catch (JsonProcessingException e) {
            rc.next();
            return;
        }
        rc.response().setStatusCode(401)
                .putHeader(HttpHeaders.CONTENT_TYPE, Problem.MEDIA_TYPE)
                .putHeader("WWW-Authenticate", "Bearer")
                .end(body);
    }
}
