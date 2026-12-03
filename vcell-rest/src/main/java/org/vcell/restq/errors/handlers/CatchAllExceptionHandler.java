package org.vcell.restq.errors.handlers;

import jakarta.inject.Inject;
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
        return GenericAPIExceptionHandler.genericExceptionHandler(e, 500, logger);
    }
}
