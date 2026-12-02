package org.vcell.client.viz;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import cbit.vcell.resource.PropertyLoader;

/**
 * The local viewer server requires a per-session token: every data route refuses a request without it or with
 * a wrong one (401) and answers the right one; every request must name the server by a loopback {@code Host}
 * (else 403); cross-origin reads are allowed only for the viewer page's origins, with a preflight for the
 * {@code Authorization} header.
 */
@Tag("Fast")
@ResourceLock("fieldViewerServer")
public class FieldViewerServerAccessTest {

	private static final String SIM = FieldViewerServerFvTest.SIM_2D;

	/** every data route, with a query its handler answers 200 on the 2D fixture (particles: the hybrid run) */
	private static final List<String[]> ROUTES = List.of(
			new String[] { "/health", "" },
			new String[] { "/info", "?sim=" + SIM + "&job=0" },
			new String[] { "/grid", "?sim=" + SIM + "&job=0&domain=Cyt" },
			new String[] { "/field", "?sim=" + SIM + "&job=0&domain=Cyt&var=Dex" },
			new String[] { "/timeseries", "?sim=" + SIM + "&job=0&domain=Cyt&var=Dex&cell=7" },
			new String[] { "/stats", "?sim=" + SIM + "&job=0&var=Dex" },
			new String[] { "/kymograph", "?sim=" + SIM + "&job=0&domain=Cyt&var=Dex&path=-10,-9%3B9,8" },
			new String[] { "/particles", "?sim=" + FieldViewerServerFvTest.SIM_HYBRID + "&job=0&time=0" });

	private static final String DEVELOPER_VIEWER = "http://localhost:4400";

	private Path root;
	private Path webapp;
	private int port;

	@BeforeEach
	public void setup() throws Exception {
		root = Files.createTempDirectory("FieldViewerServerAccessTest_");
		// a viewer page to serve, so the page route is tested too
		webapp = Files.createDirectories(root.resolve("webviewer"));
		Files.writeString(webapp.resolve("index.html"), "<!doctype html><title>viewer</title>");
		PropertyLoader.setProperty(PropertyLoader.fieldViewerStaticDir, webapp.toString());
		port = FieldViewerServerFvTest.registerFvFixtures(root);
		Assertions.assertTrue(port > 0);
	}

	@AfterEach
	public void teardown() throws Exception {
		FieldViewerServer.stop();
		PropertyLoader.setProperty(PropertyLoader.fieldViewerStaticDir, "");
		PropertyLoader.setProperty(PropertyLoader.fieldViewerUrl, "");
		try (Stream<Path> walk = Files.walk(root)) {
			walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
		}
	}

	private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private URI uri(String path, String query) {
		return URI.create("http://127.0.0.1:" + port + path + query);
	}

	@Test
	public void everyDataRouteRefusesARequestWithoutTheToken() throws Exception {
		for (String[] route : ROUTES) {
			HttpResponse<String> r = send(HttpRequest.newBuilder(uri(route[0], route[1])));
			Assertions.assertEquals(401, r.statusCode(), route[0] + ": " + r.body());
			Assertions.assertEquals(Optional.of("Bearer"), r.headers().firstValue("WWW-Authenticate"), route[0]);
		}
	}

	@Test
	public void everyDataRouteRefusesAWrongToken() throws Exception {
		String token = FieldViewerServer.sessionToken();
		// same length, last character changed; then other malformed credentials
		char last = token.charAt(token.length() - 1);
		String wrong = token.substring(0, token.length() - 1) + (last == 'A' ? 'B' : 'A');
		for (String[] route : ROUTES) {
			for (String authorization : new String[] { "Bearer " + wrong, "Bearer " + token + "x",
					"Bearer " + token.substring(1), "Bearer ", "Basic " + token, token }) {
				HttpResponse<String> r = send(HttpRequest.newBuilder(uri(route[0], route[1]))
						.header("Authorization", authorization));
				Assertions.assertEquals(401, r.statusCode(), route[0] + " with '" + authorization + "': " + r.body());
			}
		}
	}

	@Test
	public void everyDataRouteAnswersTheRightToken() throws Exception {
		for (String[] route : ROUTES) {
			HttpResponse<String> r = send(ViewerRequests.newBuilder(uri(route[0], route[1])));
			Assertions.assertEquals(200, r.statusCode(), route[0] + ": " + r.body());
		}
		// the scheme is case-insensitive
		String token = FieldViewerServer.sessionToken();
		Assertions.assertEquals(200, send(HttpRequest.newBuilder(uri("/health", ""))
				.header("Authorization", "bearer " + token)).statusCode());
	}

	@Test
	public void thePageLoadsWithoutTheToken() throws Exception {
		HttpResponse<String> r = send(HttpRequest.newBuilder(uri("/", "?sim=" + SIM + "&job=0")));
		Assertions.assertEquals(200, r.statusCode(), r.body());
		Assertions.assertTrue(r.body().contains("<title>viewer</title>"), r.body());
	}

	/**
	 * The page is ES modules: a browser refuses a module script served with a non-JavaScript MIME type, so every
	 * module the page imports must come back as {@code text/javascript}. And it loads them without the token, so a
	 * module whose name starts with a data route's ({@code grid.js}, {@code /grid}) must still be the page's file.
	 */
	@Test
	public void thePageModulesAreServedAsJavaScriptWithoutTheToken() throws Exception {
		for (String module : new String[] { "viewer.js", "data.js", "grid.js", "field-values.js", "info.mjs" }) {
			Files.writeString(webapp.resolve(module), "export const x = 1;");
		}
		Files.createDirectories(webapp.resolve("vendor"));
		Files.writeString(webapp.resolve("vendor").resolve("lib.js"), "var z = 1;");
		for (String path : new String[] { "/viewer.js", "/data.js", "/grid.js", "/field-values.js", "/info.mjs",
				"/vendor/lib.js" }) {
			HttpResponse<String> r = send(HttpRequest.newBuilder(uri(path, "")));
			Assertions.assertEquals(200, r.statusCode(), path + ": " + r.body());
			Assertions.assertEquals(Optional.of("text/javascript"), r.headers().firstValue("Content-Type"), path);
		}
		Assertions.assertEquals(Optional.of("text/html; charset=utf-8"),
				send(HttpRequest.newBuilder(uri("/", ""))).headers().firstValue("Content-Type"));
		// a module the page imports but the install lacks is a 404, not index.html with a 200
		for (String path : new String[] { "/missing.js", "/grid2.js" }) {
			HttpResponse<String> missing = send(HttpRequest.newBuilder(uri(path, "")));
			Assertions.assertEquals(404, missing.statusCode(), path + ": " + missing.body());
		}
		// the data routes themselves still require the token
		Assertions.assertEquals(401, send(HttpRequest.newBuilder(uri("/grid", "?sim=" + SIM + "&job=0&domain=Cyt")))
				.statusCode());
	}

	@Test
	public void theTokenIsNewAtEveryStart() throws Exception {
		String first = FieldViewerServer.sessionToken();
		Assertions.assertNotNull(first);
		Assertions.assertTrue(first.length() >= 43, "at least 256 bits, base64url: " + first.length());
		FieldViewerServer.stop();
		Assertions.assertNull(FieldViewerServer.sessionToken());
		Assertions.assertEquals("", FieldViewerServer.tokenFragment());
		port = FieldViewerServerFvTest.registerFvFixtures(root);
		String second = FieldViewerServer.sessionToken();
		Assertions.assertNotEquals(first, second);
		Assertions.assertEquals("#token=" + second, FieldViewerServer.tokenFragment());
		// the old token no longer works
		Assertions.assertEquals(401, send(HttpRequest.newBuilder(uri("/health", ""))
				.header("Authorization", "Bearer " + first)).statusCode());
	}

	@Test
	public void theViewerUrlCarriesTheTokenInItsFragmentOnly() throws Exception {
		String url = FieldViewerServer.viewerUrl(port, SIM, 0);
		URI u = URI.create(url);
		Assertions.assertEquals("token=" + FieldViewerServer.sessionToken(), u.getFragment(), url);
		Assertions.assertFalse(u.getQuery().contains(FieldViewerServer.sessionToken()), url);
	}

	/** {@code HttpClient} will not send a {@code Host} of our choosing, so these go over a plain socket. */
	private int rawStatus(String method, String path, String host, String... headers) throws Exception {
		try (Socket socket = new Socket("127.0.0.1", port)) {
			StringBuilder request = new StringBuilder(method + " " + path + " HTTP/1.1\r\n");
			if (host != null) {
				request.append("Host: ").append(host).append("\r\n");
			}
			for (String header : headers) {
				request.append(header).append("\r\n");
			}
			request.append("Connection: close\r\n\r\n");
			OutputStream out = socket.getOutputStream();
			out.write(request.toString().getBytes(StandardCharsets.US_ASCII));
			out.flush();
			socket.setSoTimeout(10_000);
			// the status line only: no need to wait for the server to close the connection
			String statusLine = new BufferedReader(new InputStreamReader(socket.getInputStream(),
					StandardCharsets.ISO_8859_1)).readLine();
			return Integer.parseInt(statusLine.split(" ")[1]);
		}
	}

	/** Refused before any handler: some JDK releases' {@code HttpServer} answers an unusual request path 400 itself. */
	private static final int JDK_REFUSED = 400;

	/**
	 * Spellings of a data route's path: each is either that route, so it requires the token, or not a route at all,
	 * so it falls through to the page's files, where there is no such file (404). Which spellings the JDK's own
	 * {@code HttpServer} refuses first with 400 depends on the JDK release (Temurin 17.0.21 refuses {@code //grid};
	 * GraalVM 17.0.9 passes it on), so 400 is accepted wherever a handler's answer is expected: it is not data either.
	 * The invariant is strict: without the token, no spelling answers 2xx. {@code %67} is {@code g}: the server routes
	 * on the decoded path, so it is {@code /grid} itself.
	 */
	@Test
	public void aDataRouteSpelledAnotherWayNeedsTheTokenOrIsNotFound() throws Exception {
		String host = "127.0.0.1:" + port;
		String auth = "Authorization: Bearer " + FieldViewerServer.sessionToken();
		String query = "?sim=" + SIM + "&job=0&domain=Cyt";
		// the route itself, decoded: the token decides
		assertStatusIn(rawStatus("GET", "/%67rid" + query, host), "/%67rid without the token", 401, JDK_REFUSED);
		assertStatusIn(rawStatus("GET", "/%67rid" + query, host, auth), "/%67rid with it", 200, JDK_REFUSED);
		// not a route: the page's files, with or without the token
		for (String path : new String[] { "/grid/", "//grid", "/grid;x", "/%67rid/", "/info/", "//info" }) {
			assertStatusIn(rawStatus("GET", path + query, host), path + " without the token", 404, JDK_REFUSED);
			assertStatusIn(rawStatus("GET", path + query, host, auth), path + " with it", 404, JDK_REFUSED);
		}
		// the control: the route itself, which no JDK refuses
		Assertions.assertEquals(401, rawStatus("GET", "/grid" + query, host));
		Assertions.assertEquals(200, rawStatus("GET", "/grid" + query, host, auth));
	}

	/** A path no file name can hold (a NUL) is a 404, or the JDK's own 400, never a dropped connection or data. */
	@Test
	public void aPathWithANulIsNotFound() throws Exception {
		String host = "127.0.0.1:" + port;
		for (String path : new String[] { "/x%00", "/x%00.js", "/vendor/%00", "/grid%00" }) {
			assertStatusIn(rawStatus("GET", path, host), path, 404, JDK_REFUSED);
		}
		assertStatusIn(send(HttpRequest.newBuilder(uri("/x%00", ""))).statusCode(), "/x%00 (HttpClient)", 404, JDK_REFUSED);
	}

	private static void assertStatusIn(int status, String what, int... allowed) {
		Assertions.assertTrue(java.util.Arrays.stream(allowed).anyMatch(a -> a == status),
				what + ": " + status + ", expected one of " + java.util.Arrays.toString(allowed));
	}

	@Test
	public void aRequestNamingAnotherHostIsRefused() throws Exception {
		String auth = "Authorization: Bearer " + FieldViewerServer.sessionToken();
		String info = "/info?sim=" + SIM + "&job=0";
		for (String host : new String[] { "127.0.0.1:" + port, "localhost:" + port, "LOCALHOST:" + port,
				"[::1]:" + port }) {
			Assertions.assertEquals(200, rawStatus("GET", info, host, auth), host);
		}
		for (String host : new String[] { "example.com", "example.com:" + port, "127.0.0.1", "127.0.0.1:" + (port + 1),
				"localhost.:" + port, "127.0.0.1.:" + port, "localhost:" + port + ".",
				"localhost.example.com:" + port, "192.168.1.10:" + port, "0.0.0.0:" + port }) {
			Assertions.assertEquals(403, rawStatus("GET", info, host, auth), "data route, Host " + host);
			Assertions.assertEquals(403, rawStatus("GET", "/", host), "page, Host " + host);
			Assertions.assertEquals(403, rawStatus("OPTIONS", info, host, "Origin: " + DEVELOPER_VIEWER,
					"Access-Control-Request-Method: GET", "Access-Control-Request-Headers: authorization"),
					"preflight, Host " + host);
		}
	}

	@Test
	public void aPreflightFromTheViewerOriginIsAnsweredWithoutTheToken() throws Exception {
		for (String origin : new String[] { "http://127.0.0.1:" + port, "http://localhost:" + port, "http://[::1]:" + port }) {
			HttpResponse<String> r = send(HttpRequest.newBuilder(uri("/kymograph", "?sim=" + SIM + "&job=0"))
					.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
					.header("Origin", origin)
					.header("Access-Control-Request-Method", "GET")
					.header("Access-Control-Request-Headers", "authorization"));
			Assertions.assertEquals(204, r.statusCode(), origin);
			Assertions.assertEquals(Optional.of(origin), r.headers().firstValue("Access-Control-Allow-Origin"), origin);
			Assertions.assertTrue(r.headers().firstValue("Access-Control-Allow-Headers").orElse("")
					.toLowerCase().contains("authorization"), origin);
			Assertions.assertTrue(r.headers().firstValue("Access-Control-Allow-Methods").orElse("").contains("GET"),
					origin);
		}
	}

	@Test
	public void theViewerOriginMayReadTheAnswers() throws Exception {
		String own = "http://localhost:" + port;
		HttpResponse<String> ok = send(ViewerRequests.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
				.header("Origin", own));
		Assertions.assertEquals(200, ok.statusCode());
		Assertions.assertEquals(Optional.of(own), ok.headers().firstValue("Access-Control-Allow-Origin"));
		// a refusal too, so the page can tell the user why
		HttpResponse<String> refused = send(HttpRequest.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
				.header("Origin", own));
		Assertions.assertEquals(401, refused.statusCode());
		Assertions.assertEquals(Optional.of(own),
				refused.headers().firstValue("Access-Control-Allow-Origin"));
	}

	@Test
	public void anyOtherOriginGetsNoAllowOrigin() throws Exception {
		for (String origin : new String[] { "https://example.com", DEVELOPER_VIEWER, "http://localhost:4401", "http://127.0.0.1:4400",
				"null", "http://localhost:" + (port + 1) }) {
			HttpResponse<String> preflight = send(HttpRequest.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
					.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
					.header("Origin", origin)
					.header("Access-Control-Request-Method", "GET")
					.header("Access-Control-Request-Headers", "authorization"));
			Assertions.assertEquals(403, preflight.statusCode(), origin);
			Assertions.assertTrue(preflight.headers().firstValue("Access-Control-Allow-Origin").isEmpty(), origin);
			HttpResponse<String> get = send(ViewerRequests.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
					.header("Origin", origin));
			Assertions.assertTrue(get.headers().firstValue("Access-Control-Allow-Origin").isEmpty(), origin);
		}
		// and no request gets a wildcard
		HttpResponse<String> plain = send(ViewerRequests.newBuilder(uri("/info", "?sim=" + SIM + "&job=0")));
		Assertions.assertTrue(plain.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
	}

	/** Restarts the server so it reads the viewer properties afresh (the allowed origins are fixed per start). */
	private void restart() throws Exception {
		FieldViewerServer.stop();
		port = FieldViewerServerFvTest.registerFvFixtures(root);
		Assertions.assertTrue(port > 0);
	}

	private HttpResponse<String> preflight(String origin) throws Exception {
		return send(HttpRequest.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
				.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
				.header("Origin", origin)
				.header("Access-Control-Request-Method", "GET")
				.header("Access-Control-Request-Headers", "authorization"));
	}

	@Test
	public void theDeveloperViewerOriginIsAllowedOnlyWhenConfigured() throws Exception {
		// not configured: no default developer origin
		HttpResponse<String> unset = preflight(DEVELOPER_VIEWER);
		Assertions.assertEquals(403, unset.statusCode());
		Assertions.assertTrue(unset.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
		Assertions.assertFalse(FieldViewerServer.hasDeveloperViewer());

		PropertyLoader.setProperty(PropertyLoader.fieldViewerUrl, DEVELOPER_VIEWER + "/");
		restart();
		Assertions.assertTrue(FieldViewerServer.hasDeveloperViewer());
		HttpResponse<String> set = preflight(DEVELOPER_VIEWER);
		Assertions.assertEquals(204, set.statusCode());
		Assertions.assertEquals(Optional.of(DEVELOPER_VIEWER), set.headers().firstValue("Access-Control-Allow-Origin"));
		HttpResponse<String> read = send(ViewerRequests.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
				.header("Origin", DEVELOPER_VIEWER));
		Assertions.assertEquals(Optional.of(DEVELOPER_VIEWER), read.headers().firstValue("Access-Control-Allow-Origin"));
	}

	@Test
	public void withNoPageAndNoDeveloperViewerThereIsNoUrlToOpen() throws Exception {
		PropertyLoader.setProperty(PropertyLoader.fieldViewerStaticDir, "");
		Assertions.assertFalse(FieldViewerServer.isServingViewerPage());
		Assertions.assertFalse(FieldViewerServer.hasDeveloperViewer());
		IllegalStateException e = Assertions.assertThrows(IllegalStateException.class,
				() -> FieldViewerServer.viewerUrl(port, SIM, 0));
		Assertions.assertEquals(FieldViewerServer.VIEWER_PAGE_MISSING, e.getMessage());
		Assertions.assertTrue(e.getMessage().contains("missing from this VCell installation"));
	}

	@Test
	public void aConfiguredViewerUrlKeepsItsQueryAndFragment() throws Exception {
		PropertyLoader.setProperty(PropertyLoader.fieldViewerStaticDir, "");
		PropertyLoader.setProperty(PropertyLoader.fieldViewerUrl, "http://localhost:4400/v/?a=1#panel=x");
		String token = FieldViewerServer.sessionToken();
		String url = FieldViewerServer.viewerUrl(port, SIM, 0);
		Assertions.assertEquals("http://localhost:4400/v/?a=1&base=http%3A%2F%2F127.0.0.1%3A" + port + "&sim=" + SIM
				+ "&job=0#panel=x&token=" + token, url);
		URI u = URI.create(url);
		Assertions.assertEquals("panel=x&token=" + token, u.getFragment());
		Assertions.assertTrue(u.getQuery().contains("sim=" + SIM), url);
		Assertions.assertFalse(u.getQuery().contains(token), url);
		// a bare trailing '#', and none at all
		PropertyLoader.setProperty(PropertyLoader.fieldViewerUrl, "http://localhost:4400/#");
		Assertions.assertTrue(FieldViewerServer.viewerUrl(port, "sim=1").endsWith("/?sim=1#token=" + token));
		PropertyLoader.setProperty(PropertyLoader.fieldViewerUrl, "http://localhost:4400/");
		Assertions.assertEquals("http://localhost:4400/?sim=1#token=" + token, FieldViewerServer.viewerUrl(port, "sim=1"));
	}

	@Test
	public void onPort80TheOriginsHaveNoPort() {
		Set<String> origins = LoopbackAccess.create(80, null).allowedOrigins();
		Assertions.assertEquals(Set.of("http://127.0.0.1", "http://localhost", "http://[::1]"), origins);
		Assertions.assertEquals(Set.of("http://127.0.0.1:9124", "http://localhost:9124", "http://[::1]:9124",
				"http://localhost:4400"), LoopbackAccess.create(9124, "http://localhost:4400/").allowedOrigins());
	}

	@Test
	public void pagesAndNotFoundsCarryNoAllowOrigin() throws Exception {
		String own = "http://127.0.0.1:" + port;
		HttpResponse<String> page = send(HttpRequest.newBuilder(uri("/", "")).header("Origin", own));
		Assertions.assertEquals(200, page.statusCode());
		Assertions.assertTrue(page.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
		HttpResponse<String> missingFile = send(HttpRequest.newBuilder(uri("/no-such-file.js", "")).header("Origin", own));
		Assertions.assertEquals(404, missingFile.statusCode());
		Assertions.assertTrue(missingFile.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
		for (String origin : new String[] { null, "https://example.com" }) {
			HttpRequest.Builder b = ViewerRequests.newBuilder(uri("/info", "?sim=404404&job=0"));
			if (origin != null) {
				b.header("Origin", origin);
			}
			HttpResponse<String> missingRun = send(b);
			Assertions.assertEquals(404, missingRun.statusCode(), missingRun.body());
			Assertions.assertTrue(missingRun.headers().firstValue("Access-Control-Allow-Origin").isEmpty(), origin);
		}
	}

	@Test
	public void originsAreSerializedAsBrowsersSendThem() {
		Assertions.assertEquals("http://localhost:4400", LoopbackAccess.originOf("http://localhost:4400/"));
		Assertions.assertEquals("http://localhost:4400", LoopbackAccess.originOf("HTTP://LocalHost:4400/viewer/?x=1"));
		Assertions.assertEquals("https://vcell.example.org", LoopbackAccess.originOf("https://vcell.example.org:443/v/"));
		Assertions.assertEquals("http://localhost", LoopbackAccess.originOf("http://localhost:80/"));
		Assertions.assertNull(LoopbackAccess.originOf("not a url"));
		Assertions.assertNull(LoopbackAccess.originOf(""));
		Assertions.assertNull(LoopbackAccess.originOf(null));
	}
}
