package org.vcell.api.client;

import cbit.vcell.clientdb.ServerRejectedSaveException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restclient.CustomObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.model.VCellHTTPError;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;

public class ExceptionHandler {
    private static final Logger logger = LogManager.getLogger(ExceptionHandler.class);

    public static Exception getProperException(ApiException e){
        int httpCode = e.getCode();
        String message = e.getResponseBody() == null ? e.getMessage() : e.getResponseBody();
        String originalExceptionClassName = e.getClass().getSimpleName();

        // Wrapped in JSON dictionary, must be custom error object
        if (e.getResponseBody() != null && e.getResponseBody().startsWith("{") && e.getResponseBody().endsWith("}")){
            try {
                VCellHTTPError error = new CustomObjectMapper().readValue(e.getResponseBody(), VCellHTTPError.class);
                message = error.getMessage() != null || error.getExceptionType() != null ? error.getMessage()
                        : messageOfOtherJson(e.getResponseBody());
                originalExceptionClassName = error.getExceptionType();
                if (originalExceptionClassName == null){
                    originalExceptionClassName = "Unknown Exception";
                }
            } catch (JsonProcessingException ex) {
                throw new RuntimeException(ex);
            }
        }
        switch (httpCode){
            case 500:
                if (originalExceptionClassName.equals(DataAccessException.class.getSimpleName())){
                    return new DataAccessException(message, e);
                } else if (originalExceptionClassName.equals(ServerRejectedSaveException.class.getSimpleName())){
                    return new ServerRejectedSaveException(message);
                } else return new RuntimeException(message, e);
            case 401, 403:
                return new PermissionException(message);
            case 404:
                return new ObjectNotFoundException(message, e);
            case 429: // still too many requests after the client's one retry (RetryAfterHttpClient)
                return new DataAccessException(org.vcell.api.mapping.problem.ProblemMapper.SERVER_BUSY, e);
            case 503:
                // still busy after the client's retries of a transient 503 (one with Retry-After, RetryAfterHttpClient)
                if (org.vcell.restclient.RetryAfterHttpClient.isRetriedServiceUnavailable(httpCode, e.getResponseHeaders())) {
                    return new DataAccessException(org.vcell.api.mapping.problem.ProblemMapper.SERVER_BUSY, e);
                }
                return new RuntimeException(message, e);
            default:
                return new RuntimeException(message, e);
        }
    }

    /**
     * The message of a JSON error body that is not v1's {@code VCellHTTPError} (unknown fields are ignored when it is
     * read, so any JSON object reads as one, with neither field set): a v2 problem's detail, else its title; else the
     * body itself, so the user never sees "null".
     */
    static String messageOfOtherJson(String body) {
        try {
            org.vcell.api.dto.problem.Problem problem = new CustomObjectMapper().readValue(body, org.vcell.api.dto.problem.Problem.class);
            if (problem.detail() != null) {
                return problem.detail();
            }
            if (problem.title() != null) {
                return problem.title();
            }
        } catch (JsonProcessingException | RuntimeException ex) {
            // not a problem either: the body as it is
        }
        return body;
    }

    /**
     * Throws data access or runtime exception from ApiException
     */
    public static void onlyDataAccessOrPermissionException(ApiException e) throws DataAccessException, ObjectNotFoundException, PermissionException {
        Exception exception = getProperException(e);
        logger.error(exception);
        if (exception instanceof ObjectNotFoundException onf) {
            throw onf;
        } if (exception instanceof DataAccessException de){
            throw de;
        } else if (exception instanceof PermissionException pe){
            throw pe;
        } else if (exception instanceof RuntimeException re) {
            throw re;
        } else {
            throw new RuntimeException("Expected data access or runtime exception, but instead got: " + exception.getClass().getSimpleName(), e);
        }
    }

}
