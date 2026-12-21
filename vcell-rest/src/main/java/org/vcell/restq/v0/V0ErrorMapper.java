package org.vcell.restq.v0;

import io.vertx.core.http.HttpServerRequest;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;

/**
 * Writes a {@link V0Error} the way vcell-api's {@code VCellStatusService} wrote every error (#2658): {@code text/plain}
 * with {@code status = (<description>), request = (<METHOD> <url> HTTP/1.1), response = (HTTP/1.1 - <reason> (<code>) -
 * <description>)}. Clients of v0 read the status code; the text is for people, and is kept the same so a page or a log
 * that shows it does not change.
 */
@Provider
public class V0ErrorMapper implements ExceptionMapper<V0Error> {

	private static final Logger lg = LogManager.getLogger(V0ErrorMapper.class);

	/** Restlet's reason phrases for the statuses the v0 routes answer. */
	private static final Map<Integer, String> REASONS = Map.of(
			400, "Bad Request",
			401, "Unauthorized",
			404, "Not Found",
			406, "Not Acceptable",
			410, "Gone",
			500, "Internal Server Error",
			501, "Not Implemented");

	@Context
	HttpServerRequest request;

	@Override
	public Response toResponse(V0Error error) {
		String body = body(error.status(), error.getMessage(), request == null ? "GET" : request.method().name(),
				request == null ? "" : request.absoluteURI());
		if (error.status() >= 500) {
			lg.error(body, error.getCause() != null ? error.getCause() : error);
		} else if (lg.isDebugEnabled()) {
			lg.debug(body);
		}
		return Response.status(error.status()).type(MediaType.TEXT_PLAIN_TYPE.withCharset("UTF-8")).entity(body).build();
	}

	static String body(int status, String description, String method, String url) {
		String reason = REASONS.getOrDefault(status, "Error");
		return "status = (" + description + "), request = (" + method + " " + url + " HTTP/1.1), response = (HTTP/1.1 - "
				+ reason + " (" + status + ") - " + description + ")";
	}
}
