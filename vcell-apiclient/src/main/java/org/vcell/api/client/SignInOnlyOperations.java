package org.vcell.api.client;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restclient.ApiClient;

import cbit.vcell.client.server.SignInRequired;
import cbit.vcell.client.server.SignInRequiredException;

/**
 * For the REST client of a session that is not signed in (docs/api-v2-anonymous-access-design.md §4.2, §4.3): a
 * request the server answers {@code 401} (a read this site does not serve anonymously, such as data reads with
 * {@code vcell.api.data.anonymous} off), or {@code 302} (a site still on the OIDC {@code hybrid} type, which redirects
 * an anonymous request to a login-only endpoint), marks its operation sign-in-only for the rest of the session. A later
 * request to it is refused here, before it is sent ({@link SignInRequiredException}), so it is never retried.
 *
 * <p>An operation is its method and path, with the path's identifiers (numeric segments) generalized: the same read
 * for another simulation is refused too. The set belongs to the client, which a sign-in replaces, so it lasts one
 * session.
 */
public final class SignInOnlyOperations {

	private static final Logger lg = LogManager.getLogger(SignInOnlyOperations.class);
	private static final Pattern IDENTIFIER = Pattern.compile("/\\d+(?=/|$)");

	private final Set<String> signInOnly = ConcurrentHashMap.newKeySet();

	private SignInOnlyOperations() {
	}

	/** Watches {@code client}, which carries no credentials; answers the set it keeps (tests). */
	public static SignInOnlyOperations watch(ApiClient client) {
		SignInOnlyOperations operations = new SignInOnlyOperations();
		Consumer<HttpRequest.Builder> requests = client.getRequestInterceptor();
		client.setRequestInterceptor(builder -> {
			if (requests != null) {
				requests.accept(builder);
			}
			HttpRequest request = builder.copy().build();
			String operation = operationOf(request.method(), request.uri());
			if (operations.signInOnly.contains(operation)) {
				lg.info("not signed in: " + operation + " needs a sign-in (answered 401 earlier in this session); not sent");
				throw new SignInRequiredException(refusal(request.uri()));
			}
		});
		Consumer<HttpResponse<InputStream>> responses = client.getResponseInterceptor();
		client.setResponseInterceptor(response -> {
			if (response != null && response.request() != null
					&& (response.statusCode() == 401 || response.statusCode() == 302)) {
				String operation = operationOf(response.request().method(), response.request().uri());
				if (operations.signInOnly.add(operation)) {
					lg.info("not signed in: " + operation + " answered " + response.statusCode()
							+ "; it is sign-in-only for the rest of this session");
				}
			}
			if (responses != null) {
				responses.accept(response);
			}
		});
		return operations;
	}

	/** Whether this operation was found sign-in-only in this session. */
	public boolean isSignInOnly(String method, URI uri) {
		return signInOnly.contains(operationOf(method, uri));
	}

	/** {@code GET /api/v2/data/simulations/{id}/jobs/{id}/info}, for any identifiers. */
	static String operationOf(String method, URI uri) {
		String path = uri == null || uri.getPath() == null ? "" : uri.getPath();
		return method + " " + IDENTIFIER.matcher(path).replaceAll("/{id}");
	}

	/** Results for the data area; anything else, the feature. */
	static String refusal(URI uri) {
		String path = uri == null || uri.getPath() == null ? "" : uri.getPath();
		return path.contains("/api/v2/data/") ? SignInRequired.VIEW_RESULTS : SignInRequired.USE_FEATURE;
	}
}
