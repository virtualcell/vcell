package org.vcell.restq.v0;

/**
 * An error answer of a ported {@code /api/v0} route (#2658), as vcell-api's Restlet {@code ResourceException} was: a
 * status and a description. {@link V0ErrorMapper} writes it the way vcell-api's {@code VCellStatusService} did.
 */
public class V0Error extends RuntimeException {

	private final int status;

	public V0Error(int status, String description) {
		super(description);
		this.status = status;
	}

	public V0Error(int status, String description, Throwable cause) {
		super(description, cause);
		this.status = status;
	}

	public int status() {
		return status;
	}

	public static V0Error badRequest(String description) {
		return new V0Error(400, description);
	}

	public static V0Error unauthorized(String description) {
		return new V0Error(401, description);
	}

	public static V0Error notFound(String description) {
		return new V0Error(404, description);
	}

	public static V0Error internal(String description, Throwable cause) {
		return new V0Error(500, description, cause);
	}
}
