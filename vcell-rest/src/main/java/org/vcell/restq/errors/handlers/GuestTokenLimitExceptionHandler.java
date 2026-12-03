package org.vcell.restq.errors.handlers;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.services.GuestTokenService;

/**
 * The guest token limit's own response (429 with Retry-After), not the catch-all 500. No API description of its own:
 * it is a per-process backstop that ordinary use never reaches.
 */
@Provider
public class GuestTokenLimitExceptionHandler implements ExceptionMapper<GuestTokenService.TooManyGuestTokenRequestsException> {
    private static final Logger logger = LogManager.getLogger(GuestTokenLimitExceptionHandler.class);

    @Override
    public Response toResponse(GuestTokenService.TooManyGuestTokenRequestsException e) {
        logger.warn("guest token request refused: {}", e.getMessage());
        return e.getResponse();
    }
}
