package org.vcell.client.viz;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

/**
 * Who may talk to the local viewer server: the local viewer server requires a per-session token.
 * <p>
 * Each server start draws a fresh random token. The desktop hands it to the page it opens in the URL
 * <b>fragment</b> ({@code #token=…}), which a browser never sends to a server or puts in a {@code Referer};
 * the page sends it back as {@code Authorization: Bearer <token>} on every data request. A data request
 * without the right token is answered 401.
 * <p>
 * Every request, the page's own files included, must also name this server by a loopback {@code Host}
 * ({@code 127.0.0.1}, {@code localhost} or {@code [::1]}, with this server's port); any other is answered
 * 403.
 * <p>
 * Cross-origin reads are allowed only for the viewer page's own origins: this server's (where it serves the
 * page itself) and the developer viewer's, only when {@code vcell.fieldViewer.url} is explicitly set (the
 * desktop then opens the page there when it serves none). A preflight from one of those, for the {@code Authorization} header, is answered
 * without a token, as browsers send none on a preflight; any other origin gets no
 * {@code Access-Control-Allow-Origin} at all.
 */
final class LoopbackAccess {

	/** 256 bits, as the hosted-viewer design (HV-8) asks */
	private static final int TOKEN_BYTES = 32;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final String token;
	private final byte[] tokenBytes;
	private final Set<String> hosts;
	private final Set<String> origins;

	private LoopbackAccess(String token, int port, String developerViewerUrl) {
		this.token = token;
		this.tokenBytes = token.getBytes(StandardCharsets.US_ASCII);
		this.hosts = new LinkedHashSet<>();
		this.origins = new LinkedHashSet<>();
		for (String host : new String[] { "127.0.0.1", "localhost", "[::1]" }) {
			hosts.add(host + ":" + port);
			if (port == 80) {
				// a browser leaves the default port out of both Host and Origin
				hosts.add(host);
				origins.add("http://" + host);
			} else {
				origins.add("http://" + host + ":" + port);
			}
		}
		String developerOrigin = originOf(developerViewerUrl);
		if (developerOrigin != null) {
			origins.add(developerOrigin);
		}
	}

	/**
	 * A new token for a server listening on {@code port}, also allowing the developer viewer's origin when
	 * {@code developerViewerUrl} is set (null: only the server's own origins).
	 */
	static LoopbackAccess create(int port, String developerViewerUrl) {
		byte[] bytes = new byte[TOKEN_BYTES];
		RANDOM.nextBytes(bytes);
		return new LoopbackAccess(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes), port,
				developerViewerUrl);
	}

	/** The token for this server start. Never log it. */
	String token() {
		return token;
	}

	/** The origins whose pages may read the data routes. */
	Set<String> allowedOrigins() {
		return origins;
	}

	/** A data route: loopback {@code Host}, CORS for the viewer's origins, and the token. */
	HttpHandler data(HttpHandler handler) {
		return ex -> {
			if (!loopbackHost(ex)) {
				refuse(ex, 403, "text/plain; charset=utf-8", "forbidden: not a loopback host");
				return;
			}
			boolean allowedOrigin = allowCrossOrigin(ex);
			if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
				preflight(ex, allowedOrigin);
				return;
			}
			if (!hasToken(ex)) {
				ex.getResponseHeaders().set("WWW-Authenticate", "Bearer");
				refuse(ex, 401, "application/json",
						"{\"error\":\"the local viewer server requires the token it gave the viewer page\"}");
				return;
			}
			handler.handle(ex);
		};
	}

	/** The viewer page's own files: loopback {@code Host} only; the page needs no token to load. */
	HttpHandler page(HttpHandler handler) {
		return ex -> {
			if (!loopbackHost(ex)) {
				refuse(ex, 403, "text/plain; charset=utf-8", "forbidden: not a loopback host");
				return;
			}
			handler.handle(ex);
		};
	}

	boolean loopbackHost(HttpExchange ex) {
		String host = ex.getRequestHeaders().getFirst("Host");
		return host != null && hosts.contains(host.trim().toLowerCase(Locale.ROOT));
	}

	/** Constant-time comparison of the {@code Authorization: Bearer} credential with this start's token. */
	boolean hasToken(HttpExchange ex) {
		String authorization = ex.getRequestHeaders().getFirst("Authorization");
		if (authorization == null) {
			return false;
		}
		String value = authorization.trim();
		if (value.length() < 7 || !value.regionMatches(true, 0, "Bearer ", 0, 7)) {
			return false;
		}
		byte[] presented = value.substring(7).trim().getBytes(StandardCharsets.US_ASCII);
		return MessageDigest.isEqual(presented, tokenBytes);
	}

	/** Adds {@code Access-Control-Allow-Origin} for an allowed {@code Origin}; true when it did. */
	private boolean allowCrossOrigin(HttpExchange ex) {
		Headers response = ex.getResponseHeaders();
		response.add("Vary", "Origin");
		String origin = ex.getRequestHeaders().getFirst("Origin");
		if (origin == null || !origins.contains(origin)) {
			return false;
		}
		response.set("Access-Control-Allow-Origin", origin);
		return true;
	}

	private static void preflight(HttpExchange ex, boolean allowedOrigin) throws IOException {
		Headers response = ex.getResponseHeaders();
		String requestedMethod = ex.getRequestHeaders().getFirst("Access-Control-Request-Method");
		if (requestedMethod == null) {
			// a plain OPTIONS, not a CORS preflight
			response.set("Allow", "GET, OPTIONS");
			ex.sendResponseHeaders(204, -1);
			ex.close();
			return;
		}
		if (!allowedOrigin) {
			refuse(ex, 403, "text/plain; charset=utf-8", "forbidden: origin not allowed");
			return;
		}
		response.set("Access-Control-Allow-Methods", "GET, OPTIONS");
		response.set("Access-Control-Allow-Headers", "Authorization");
		response.set("Access-Control-Max-Age", "600");
		ex.sendResponseHeaders(204, -1);
		ex.close();
	}

	private static void refuse(HttpExchange ex, int status, String contentType, String message) throws IOException {
		byte[] body = message.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", contentType);
		ex.sendResponseHeaders(status, body.length);
		try (OutputStream os = ex.getResponseBody()) {
			os.write(body);
		}
	}

	/** {@code scheme://host[:port]} of a URL as a browser serializes it, or null if it has none. */
	static String originOf(String url) {
		if (url == null || url.isEmpty()) {
			return null;
		}
		try {
			URI uri = URI.create(url);
			String scheme = uri.getScheme();
			String host = uri.getHost();
			if (scheme == null || host == null) {
				return null;
			}
			scheme = scheme.toLowerCase(Locale.ROOT);
			int port = uri.getPort();
			boolean defaultPort = port == -1 || ("http".equals(scheme) && port == 80)
					|| ("https".equals(scheme) && port == 443);
			return scheme + "://" + host.toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}
}
