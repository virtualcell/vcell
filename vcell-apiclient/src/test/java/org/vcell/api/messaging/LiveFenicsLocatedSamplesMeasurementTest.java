package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.mapping.data.FenicsBundleMapper;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.solver.fenics.BundleStore;
import org.vcell.solver.fenics.FenicsBundle;
import org.vcell.solver.fenics.FenicsLocatedSamples;

/**
 * The B4 re-measurement (3D viewer data design §9.1; plan §5.1 "Jan 5 scope"): {@code POST …/fenics-bundle/
 * located-samples/query} on a 3D moving-mesh FEniCSx run, as the 2026-12-09 soak read it: 64 points at the first moving
 * segment's row-0 vertices, every row of that segment (the client asks again for any rows a reply leaves out), 20
 * reads one at a time at about 2 a second. Its baseline: RPC D10 p50 56 / p95 92 ms, v2 then p50 96 / p95 185 ms; the
 * budget is within about 50 ms of RPC (non-spatial NS-8), so v2 p95 of about 142 ms or less. RPC is gone (D-26), so the
 * recorded RPC numbers are the baseline.
 * <p>
 * The default dataset is private, so this runs only with its owner's token, which the owner puts in a file only they
 * can read and names in {@code VCELL_API_TOKEN_FILE}. The token is read from that file and never printed. Run it
 * yourself; it is skipped otherwise:
 * <pre>
 *   VCELL_API_TOKEN_FILE=~/.vcell-b4-token mvn -q test -pl vcell-apiclient \
 *     -Dtest=LiveFenicsLocatedSamplesMeasurementTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * Optional: {@code VCELL_API_BASE_URL} (default dev), {@code VCELL_SOAK_FENICS_SIM} (default 326268289, job 0),
 * {@code VCELL_SOAK_REPS} (default 20).
 */
@Tag("live-service")
public class LiveFenicsLocatedSamplesMeasurementTest {

	static String env(String n, String d) {
		String v = System.getenv(n);
		return v == null || v.isBlank() ? d : v.trim();
	}

	static final long GAP_NANOS = 500_000_000L; // one request start per 500 ms
	static long nextStart = 0;

	static void pace() throws InterruptedException {
		long now = System.nanoTime();
		long start = Math.max(now, nextStart);
		nextStart = start + GAP_NANOS;
		long wait = start - now;
		if (wait > 0) Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
	}

	record Reply(int status, byte[] body, String retryAfter) {
	}

	static final class V2 {
		final HttpClient http = org.vcell.restclient.CustomApiClientCode.createHttpClientBuilder(false)
				.connectTimeout(Duration.ofSeconds(20)).build();
		final String base;
		final String bearer;

		V2(String base, String bearer) {
			this.base = base;
			this.bearer = bearer;
		}

		Reply send(HttpRequest.Builder b) throws Exception {
			b.timeout(Duration.ofSeconds(150)).header("Accept-Encoding", "gzip").header("Authorization", "Bearer " + bearer)
					.header("User-Agent", "vcell-b4-measurement");
			HttpResponse<byte[]> r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
			byte[] body = r.body();
			if (r.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")) {
				try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
					body = in.readAllBytes();
				}
			}
			return new Reply(r.statusCode(), body, r.headers().firstValue("Retry-After").orElse(null));
		}

		/** Paced; a 429/503 is waited out and retried (counted), anything else but 200 fails. */
		byte[] call(HttpRequest.Builder b, String what, int[] refusals) throws Exception {
			for (int attempt = 0; ; attempt++) {
				pace();
				Reply r = send(b);
				if ((r.status() == 429 || r.status() == 503) && attempt < 4) {
					refusals[0]++;
					Thread.sleep(Math.min(r.retryAfter() == null ? 2 : Long.parseLong(r.retryAfter().trim()), 30) * 1000L);
					continue;
				}
				if (r.status() != 200) {
					throw new IllegalStateException(what + " answered " + r.status() + ": "
							+ new String(r.body(), 0, Math.min(400, r.body().length), StandardCharsets.UTF_8));
				}
				return r.body();
			}
		}
	}

	static long pct(List<Long> sorted, double p) {
		return sorted.get((int) (p < 0.5 ? Math.floor(p * (sorted.size() - 1)) : Math.ceil(p * (sorted.size() - 1))));
	}

	@Test
	public void locatedSamples() throws Exception {
		String tokenFile = System.getenv("VCELL_API_TOKEN_FILE");
		Assumptions.assumeTrue(tokenFile != null && !tokenFile.isBlank(),
				"VCELL_API_TOKEN_FILE not set: the B4 measurement needs the dataset owner's token (see the class comment)");
		String bearer = Files.readString(Path.of(tokenFile.replaceFirst("^~", System.getProperty("user.home")))).trim();
		String base = env("VCELL_API_BASE_URL", "https://vcell-dev.cam.uchc.edu");
		String sim = env("VCELL_SOAK_FENICS_SIM", "326268289");
		int reps = Integer.parseInt(env("VCELL_SOAK_REPS", "20"));
		String jobPath = "/api/v2/data/simulations/" + sim + "/jobs/0";
		V2 v2 = new V2(base, bearer);
		int[] refusals = {0};

		FenicsBundle bundle = FenicsBundle.open(new BundleStore() {
			@Override
			public byte[] read(String relativePath) throws java.io.IOException {
				try {
					pace();
					Reply r = v2.send(HttpRequest.newBuilder(URI.create(base + jobPath + "/fenics-bundle/file?path="
							+ URLEncoder.encode(relativePath, StandardCharsets.UTF_8))).header("Accept", "*/*").GET());
					if (r.status() == 404) return null;
					if (r.status() != 200) throw new java.io.IOException(relativePath + ": " + r.status());
					return r.body();
				} catch (java.io.IOException e) {
					throw e;
				} catch (Exception e) {
					throw new java.io.IOException(e);
				}
			}

			@Override
			public String describe() {
				return "v2 " + jobPath;
			}
		});

		// as the 2026-12-09 soak: the largest domain, the first moving segment, 64 points at its row-0 vertices
		List<String> domains = new ArrayList<>();
		for (FenicsBundle.Variable v : bundle.getVariables()) {
			if (!domains.contains(v.domain())) domains.add(v.domain());
		}
		String d0 = domains.get(0);
		for (String d : domains) {
			if (bundle.domain(d).numPoints() > bundle.domain(d0).numPoints()) d0 = d;
		}
		FenicsBundle.Segment moving = bundle.getSegments().stream().filter(sg -> "ale".equals(sg.motion())).findFirst()
				.orElseThrow(() -> new IllegalStateException(sim + " has no moving segment"));
		int firstRow = 0;
		for (FenicsBundle.Segment sg : bundle.getSegments()) {
			if (sg == moving) break;
			firstRow += sg.count();
		}
		double[] coords = bundle.coords(d0, firstRow);
		int np = Math.min(64, coords.length / 3);
		List<Double> points = Arrays.stream(Arrays.copyOf(coords, 3 * np)).boxed().toList();
		String meshPath = moving.prefix() + bundle.domain(d0).mesh();
		String coordsPath = moving.prefix() + d0 + "/_coords";
		List<String> arrays = new ArrayList<>();
		for (FenicsBundle.Variable v : bundle.getVariables()) {
			if (v.domain().equals(d0) && arrays.size() < 16) arrays.add(moving.prefix() + v.path());
		}
		int rows = Math.min(moving.count(), 1000);
		System.out.println("B4 on " + base + ", simulation " + sim + " job 0: domain " + d0 + " ("
				+ bundle.domain(d0).numCells() + " cells), " + np + " points x " + rows + " rows, " + arrays.size() + " arrays, "
				+ reps + " reads");

		List<Long> nanos = new ArrayList<>();
		int requestsPerRead = 0;
		for (int i = 0; i < reps; i++) {
			pace();
			nextStart = System.nanoTime(); // the read's own requests follow at once, as the desktop's do
			long t0 = System.nanoTime();
			int next = 0, requests = 0;
			while (next < rows) {
				List<Integer> ask = java.util.stream.IntStream.range(next, rows).boxed().toList();
				byte[] body = v2.call(HttpRequest.newBuilder(URI.create(base + jobPath + "/fenics-bundle/located-samples/query"))
						.header("Accept", "application/json").header("Content-Type", "application/json")
						.POST(HttpRequest.BodyPublishers.ofByteArray(WireJson.MAPPER.writeValueAsBytes(
								new FenicsLocatedSamplesQuery(meshPath, coordsPath, arrays, points, true, ask)))),
						"located-samples", refusals);
				FenicsLocatedSamples got = FenicsBundleMapper.locatedFromDto(
						WireJson.MAPPER.readValue(body, org.vcell.api.dto.data.FenicsLocatedSamples.class));
				if (got.rows.length == 0) throw new IllegalStateException("v2 answered no rows");
				next += got.rows.length;
				requests++;
				nextStart = System.nanoTime();
			}
			nanos.add(System.nanoTime() - t0);
			requestsPerRead = requests;
		}
		List<Long> warm = new ArrayList<>(nanos.subList(1, nanos.size()));
		warm.sort(null);
		StringBuilder all = new StringBuilder();
		for (long n : nanos) all.append(String.format(Locale.ROOT, " %.0f", n / 1e6));
		System.out.println(String.format(Locale.ROOT,
				"B4 located-samples: first %.0f ms, warm p50 %.0f ms, p95 %.0f ms (%d request(s) per read, %d refused)"
						+ "%n  baseline 2026-12-09: RPC D10 p50 56 / p95 92 ms; v2 p50 96 / p95 185 ms; budget v2 p95 <= ~142 ms"
						+ "%n  every read (ms):%s",
				nanos.get(0) / 1e6, pct(warm, 0.5) / 1e6, pct(warm, 0.95) / 1e6, requestsPerRead, refusals[0], all));
		assertEquals(reps, nanos.size());
	}
}
