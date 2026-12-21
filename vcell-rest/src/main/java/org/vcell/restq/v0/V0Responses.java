package org.vcell.restq.v0;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** What the ported {@code /api/v0} routes share (#2658): their JSON answer, and the HTML variants not yet served. */
final class V0Responses {

	static final String JSON = MediaType.APPLICATION_JSON + "; charset=UTF-8";

	private V0Responses() {
	}

	/** {@code 200} with {@code value} as vcell-api wrote it ({@link V0Json}). */
	static Response json(Object value) {
		return Response.ok(V0Json.toJson(value), JSON).build();
	}

	/** Step 1 of #2658 serves JSON only; a client that prefers the HTML page is told so. */
	static void refuseHtml(String accept) {
		if (V0Negotiation.prefersHtml(accept)) {
			// TODO #2658 step 2: the FreeMarker pages (biomodels.ftl, biomodel.ftl, simulation.ftl, ...)
			throw new V0Error(406, "the HTML page of this resource is not served yet (#2658 step 2); ask for application/json");
		}
	}
}
