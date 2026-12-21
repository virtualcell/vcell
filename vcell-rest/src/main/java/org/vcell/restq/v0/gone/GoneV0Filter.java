package org.vcell.restq.v0.gone;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * Answers the {@code /api/v0} routes that were not ported from vcell-api ({@link GoneV0Routes}) with
 * {@code 410 Gone} and a one-line {@code text/plain; charset=UTF-8} message, as vcell-api's own 410s
 * ({@code startSimulation} and {@code stopSimulation}) did. It is a pre-matching filter, so it covers every HTTP
 * method, and every path below a directory-like route, without a resource class. Nothing appears in the OpenAPI spec.
 */
public class GoneV0Filter {

	static final MediaType TEXT_PLAIN_UTF8 = MediaType.TEXT_PLAIN_TYPE.withCharset("UTF-8");

	@ServerRequestFilter(preMatching = true)
	public Response gone(ContainerRequestContext request) {
		String message = GoneV0Routes.messageFor(request.getUriInfo().getPath());
		if (message == null) {
			return null;
		}
		return Response.status(Response.Status.GONE).type(TEXT_PLAIN_UTF8).entity(message).build();
	}
}
