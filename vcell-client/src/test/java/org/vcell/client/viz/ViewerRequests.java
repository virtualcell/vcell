package org.vcell.client.viz;

import java.net.URI;
import java.net.http.HttpRequest;

/** Requests to the running {@link FieldViewerServer} as the viewer page makes them: with this start's token. */
final class ViewerRequests {

	private ViewerRequests() {
	}

	/** {@link HttpRequest#newBuilder(URI)} carrying {@code Authorization: Bearer <this start's token>}. */
	static HttpRequest.Builder newBuilder(URI uri) {
		String token = FieldViewerServer.sessionToken();
		if (token == null) {
			throw new IllegalStateException("the field viewer server is not running");
		}
		return HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + token);
	}
}
