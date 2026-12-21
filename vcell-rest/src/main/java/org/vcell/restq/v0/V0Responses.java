package org.vcell.restq.v0;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** The JSON answer the ported {@code /api/v0} routes share (#2658); their pages are {@link V0Pages}. */
final class V0Responses {

	static final String JSON = MediaType.APPLICATION_JSON + "; charset=UTF-8";

	private V0Responses() {
	}

	/** {@code 200} with {@code value} as vcell-api wrote it ({@link V0Json}). */
	static Response json(Object value) {
		return Response.ok(V0Json.toJson(value), JSON).build();
	}
}
