package org.vcell.restq.v2.problems;

import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jboss.resteasy.reactive.server.core.CurrentRequestManager;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.restq.telemetry.RequestLogFilter;
import org.vcell.restq.v2.ApiV2;

/**
 * Builds the RFC 9457 responses of {@code /api/v2} (docs/api-style-guide.md §9): the problem body from
 * {@code vcell-api-mapping}, {@code Content-Type: application/problem+json}, the request path as
 * {@code instance} and the request id (§7.2). Logs per §9.5: 4xx at DEBUG (the request log line already
 * records the outcome), 5xx at ERROR with the stack trace and request id.
 */
@ApplicationScoped
public class ProblemResponses {

    private static final Logger lg = LogManager.getLogger(ProblemResponses.class);

    @Inject
    RoutingContext routingContext;

    /** True when the current request is an {@code /api/v2} request. */
    public boolean isV2Request() {
        try {
            return ApiV2.isV2Path(routingContext.normalizedPath());
        } catch (RuntimeException e) {
            return false;   // no active request
        }
    }

    /** The response for a problem of a catalogued type. */
    public Response of(ProblemType type, String detail, List<FieldError> errors, Throwable cause) {
        return of(type, detail, errors, cause, null);
    }

    /** The response for a problem of a catalogued type, with the {@code cursor} extension member if not null. */
    private Response of(ProblemType type, String detail, List<FieldError> errors, Throwable cause, String cursor) {
        String requestId = requestId(routingContext);
        log(type.status(), type.slug(), requestId, cause);
        return build(ProblemMapper.problem(type, detail, path(), requestId, errors, cursor));
    }

    /**
     * A {@code 429 too-many-requests} with its {@code reason} member and {@code Retry-After}, for the anonymous limiter
     * (docs/api-v2-anonymous-limits-design.md §3.5). Not logged here: the limiter logs its refusals per window (§5.2).
     */
    public Response tooManyRequests(String detail, String reason, int retryAfterSeconds) {
        return withRetryAfter(build(ProblemMapper.tooManyRequests(detail, reason, path(), requestId(routingContext))),
                retryAfterSeconds);
    }

    /**
     * A {@code 503 service-unavailable} with {@code Retry-After} for a capacity that is full by design (the pod's share
     * for anonymous callers, docs/api-v2-anonymous-limits-design.md §3.5, D20-7): not a fault, so not logged at
     * {@code ERROR} as other {@code 5xx} are; the limiter logs it per window (§5.2).
     */
    public Response capacityFull(String detail, int retryAfterSeconds) {
        return withRetryAfter(build(ProblemMapper.problem(ProblemType.SERVICE_UNAVAILABLE, detail, path(),
                requestId(routingContext), null)), retryAfterSeconds);
    }

    /**
     * The response for an exception no endpoint handled. A framework exception keeps its status (an
     * unreadable body is 400, a wrong media type 415); a domain exception gets its problem type from
     * vcell-api-mapping. No exception message is put on the wire (§9.1); it goes to the log.
     */
    public Response ofThrowable(Throwable e) {
        if (e instanceof ServiceUnavailableException su) {
            return withRetryAfter(of(su.type(), su.detail(), su.errors(), su.getCause()), su.retryAfterSeconds());
        }
        if (e instanceof SignInRequiredException si) {
            return Response.fromResponse(of(si.type(), si.detail(), si.errors(), si.getCause()))
                    .header("WWW-Authenticate", SignInRequiredException.CHALLENGE).build();
        }
        if (e instanceof ProblemException pe && pe.maxTimes() != null) {
            String requestId = requestId(routingContext);
            log(pe.type().status(), pe.type().slug(), requestId, pe.getCause());
            return build(ProblemMapper.tooManyTimes(pe.detail(), pe.maxTimes(), path(), requestId));
        }
        if (e instanceof ProblemException pe) {
            return of(pe.type(), pe.detail(), pe.errors(), pe.getCause(), pe.cursor());
        }
        if (e instanceof WebApplicationException wae && wae.getResponse() != null && wae.getResponse().getStatus() >= 400) {
            Response.StatusType status = wae.getResponse().getStatusInfo();
            Problem problem = forStatus(status.getStatusCode(), status.getReasonPhrase(), e);
            return build(problem);
        }
        if (e instanceof JsonProcessingException) {
            return of(ProblemType.BAD_REQUEST, "The request body is not valid JSON for this operation.", null, e);
        }
        return of(ProblemMapper.typeOf(e), null, null, e);
    }

    /**
     * The {@code about:blank} response for a plain HTTP status: a path no endpoint here serves, such as a path of
     * an API area this server does not serve ({@link org.vcell.restq.v2.ApiAreaGate}).
     */
    public Response aboutBlank(int status, String reasonPhrase) {
        String requestId = requestId(routingContext);
        log(status, "status " + status, requestId, null);
        return build(ProblemMapper.aboutBlank(status, reasonPhrase, path(), requestId));
    }

    /** The problem body for an error status the framework produced (no route, unreadable body, refused login). */
    public Problem forStatus(int status, String reasonPhrase) {
        return forStatus(status, reasonPhrase, null);
    }

    /**
     * The problem for a framework status. A {@code 404} for a request that matched no endpoint is {@code about:blank}
     * (run-control design P5-10): "no such endpoint here", which a client must be able to tell from the catalogue's
     * {@code not-found}, "no such object", which endpoints answer themselves.
     */
    private Problem forStatus(int status, String reasonPhrase, Throwable cause) {
        String requestId = requestId(routingContext);
        log(status, "status " + status, requestId, cause);
        if (status == 404 && noEndpointMatched()) {
            return ProblemMapper.aboutBlank(status, reasonPhrase, path(), requestId);
        }
        return ProblemMapper.forStatus(status, reasonPhrase, path(), requestId);
    }

    /**
     * True when the current request matched no JAX-RS resource method: routing found no class or method for its path,
     * so RESTEasy Reactive answered {@code 404} itself. False outside a request.
     */
    static boolean noEndpointMatched() {
        ResteasyReactiveRequestContext request = CurrentRequestManager.get();
        return request != null && request.getTarget() == null;
    }

    static Response build(Problem problem) {
        return Response.status(problem.status()).type(Problem.MEDIA_TYPE).entity(problem).build();
    }

    /** The response with {@code Retry-After: <seconds>} (RFC 9110 §10.2.3), for a transient {@code 503}. */
    static Response withRetryAfter(Response response, int retryAfterSeconds) {
        return Response.fromResponse(response).header("Retry-After", Integer.toString(retryAfterSeconds)).build();
    }

    private String path() {
        try {
            return routingContext.normalizedPath();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The request id of this request: the one the request log filter already returned, otherwise the
     * caller's {@code X-Request-Id} if it is a sane token, otherwise a new one; returned to the caller in
     * either of the last two cases. (Requests refused before routing never pass the log filter.)
     */
    static String requestId(RoutingContext rc) {
        try {
            HttpServerResponse response = rc.response();
            String id = response.headers().get(RequestLogFilter.REQUEST_ID_HEADER);
            if (id == null) {
                id = RequestLogFilter.requestId(rc.request().getHeader(RequestLogFilter.REQUEST_ID_HEADER));
                if (!response.headWritten()) {
                    response.putHeader(RequestLogFilter.REQUEST_ID_HEADER, id);
                }
            }
            return id;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static void log(int status, String what, String requestId, Throwable cause) {
        if (status >= 500) {
            lg.error("api v2 problem " + what + " (request id " + requestId + ")", cause);
        } else if (lg.isDebugEnabled()) {
            lg.debug("api v2 problem " + what + " (request id " + requestId + ")", cause);
        }
    }
}
