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
 * for another simulation is refused too. The set belongs to the client, which a sign-in replaces, and is cleared on
 * every (re)connect ({@link #clear()}), so a refusal seen during an outage does not outlive it.
 *
 * <p>Only answers that mean "sign in" mark: a {@code 401}, or a {@code 302} whose {@code Location} is the OIDC
 * provider (any other redirect, an ingress maintenance page say, is not a sign-in). The connection's heartbeat
 * ({@code GET /api/v2/announcement}) and the version check ({@code GET /api/v2/version}) are never marked: marking
 * them would cycle the session through reconnects until VCell restarts.
 */
public final class SignInOnlyOperations {

	private static final Logger lg = LogManager.getLogger(SignInOnlyOperations.class);
	private static final Pattern IDENTIFIER = Pattern.compile("/\\d+(?=/|$)");

	/** Operations never marked: the heartbeat and the version check, which every session must keep asking. */
	static final Set<String> NEVER_MARKED = Set.of("GET /api/v2/announcement", "GET /api/v2/version");

	private final Set<String> signInOnly = ConcurrentHashMap.newKeySet();
	private final URI oidcProvider;

	private SignInOnlyOperations(URI oidcProvider) {
		this.oidcProvider = oidcProvider;
	}

	/** Forgets every mark: a (re)connect asks again. */
	public void clear() {
		signInOnly.clear();
	}

	/**
	 * Watches {@code client}, which carries no credentials; a 302 counts only if it redirects to {@code oidcProvider}
	 * (scheme, host and port). Answers the set it keeps.
	 */
	public static SignInOnlyOperations watch(ApiClient client, URI oidcProvider) {
		SignInOnlyOperations operations = new SignInOnlyOperations(oidcProvider);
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
			if (response != null && response.request() != null && operations.meansSignIn(response)) {
				String operation = operationOf(response.request().method(), response.request().uri());
				if (NEVER_MARKED.contains(operation)) {
					lg.warn("not signed in: " + operation + " answered " + response.statusCode() + "; not marked (heartbeat or version check)");
				} else if (operations.signInOnly.add(operation)) {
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

	/** A 401, or a 302 to the OIDC provider: the server asks for a sign-in. */
	boolean meansSignIn(HttpResponse<?> response) {
		if (response.statusCode() == 401) {
			return true;
		}
		if (response.statusCode() != 302 || oidcProvider == null) {
			return false;
		}
		String location = response.headers().firstValue("Location").orElse(null);
		if (location == null) {
			return false;
		}
		try {
			URI to = response.request().uri().resolve(location);
			return oidcProvider.getHost() != null && oidcProvider.getHost().equalsIgnoreCase(to.getHost())
					&& port(oidcProvider) == port(to) && oidcProvider.getScheme().equalsIgnoreCase(to.getScheme());
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	private static int port(URI uri) {
		return uri.getPort() >= 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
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

	/** Exports; other results of the data area; the dictionary; anything else, the feature. */
	static String refusal(URI uri) {
		String path = uri == null || uri.getPath() == null ? "" : uri.getPath();
		if (path.contains("/api/v2/data/exports")) {
			return SignInRequired.EXPORT;
		}
		if (path.contains("/api/v2/dictionary")) {
			return SignInRequired.SEARCH_DATABASE;
		}
		return path.contains("/api/v2/data/") ? SignInRequired.VIEW_RESULTS : SignInRequired.USE_FEATURE;
	}
}
