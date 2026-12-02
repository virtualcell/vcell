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

	@Test
	public void aRequestNamingAnotherHostIsRefused() throws Exception {
		String auth = "Authorization: Bearer " + FieldViewerServer.sessionToken();
		String info = "/info?sim=" + SIM + "&job=0";
		for (String host : new String[] { "127.0.0.1:" + port, "localhost:" + port, "LOCALHOST:" + port,
				"[::1]:" + port }) {
			Assertions.assertEquals(200, rawStatus("GET", info, host, auth), host);
		}
		for (String host : new String[] { "example.com", "example.com:" + port, "127.0.0.1", "127.0.0.1:" + (port + 1),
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
		for (String origin : new String[] { DEVELOPER_VIEWER, "http://127.0.0.1:" + port, "http://localhost:" + port }) {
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
		HttpResponse<String> ok = send(ViewerRequests.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
				.header("Origin", DEVELOPER_VIEWER));
		Assertions.assertEquals(200, ok.statusCode());
		Assertions.assertEquals(Optional.of(DEVELOPER_VIEWER), ok.headers().firstValue("Access-Control-Allow-Origin"));
		// a refusal too, so the page can tell the user why
		HttpResponse<String> refused = send(HttpRequest.newBuilder(uri("/info", "?sim=" + SIM + "&job=0"))
				.header("Origin", DEVELOPER_VIEWER));
		Assertions.assertEquals(401, refused.statusCode());
		Assertions.assertEquals(Optional.of(DEVELOPER_VIEWER),
				refused.headers().firstValue("Access-Control-Allow-Origin"));
	}

	@Test
	public void anyOtherOriginGetsNoAllowOrigin() throws Exception {
		for (String origin : new String[] { "https://example.com", "http://localhost:4401", "http://127.0.0.1:4400",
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
