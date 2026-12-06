package org.vcell.restq.errors.handlers;

import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.v2.problems.ProblemResponses;

@Provider
public class CatchAllExceptionHandler implements ExceptionMapper<Throwable> {
    private final static Logger logger = LogManager.getLogger(CatchAllExceptionHandler.class);

    @Inject
    ProblemResponses problemResponses;

    @Override
    public Response toResponse(Throwable e) {
        // /api/v2 answers with RFC 9457 problems (docs/api-style-guide.md §9); v1 is unchanged
        if (problemResponses.isV2Request()) {
            return problemResponses.ofThrowable(e);
        }
        // the framework's own HTTP errors (406 NotAcceptable, 405, 415, 404 for no route, ...) carry their status
        if (e instanceof WebApplicationException wae && wae.getResponse() != null) {
            int status = wae.getResponse().getStatus();
            if (status >= 400 && status < 500) {
                logger.info("{} {}", status, e.toString());
                return GenericAPIExceptionHandler.errorResponse(e, status, logger);
            }
        }
        return GenericAPIExceptionHandler.genericExceptionHandler(e, 500, logger);
    }
}
