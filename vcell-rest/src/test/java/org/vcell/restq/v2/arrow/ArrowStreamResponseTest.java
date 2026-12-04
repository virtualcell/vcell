package org.vcell.restq.v2.arrow;

import org.junit.jupiter.api.parallel.ResourceLock;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.VectorSchemaRoot;
import org.apache.arrow.vector.types.pojo.Schema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;

/**
 * The Arrow plumbing over HTTP (docs/api-v2-field-values-mesh-design.md §9 step 2), through the test-only
 * {@link ArrowSpikeResource}, read with the checking reader every v2 Arrow consumer uses ({@link ArrowStream#read}): a
 * multi-batch stream; batches reaching the client while the server is still producing (streamed, not buffered); gzip
 * by {@code Accept-Encoding}; the JSON form's {@code 413 too-large}; {@code Accept} negotiation with {@code q=0}; a
 * {@code 503} when Arrow memory is exhausted before anything is sent; a failure mid-stream surfacing as an error; and
 * the OpenAPI declaration of a two-representation response.
 *
 * <p>Raw {@link HttpClient}, not RestAssured, for the streams: RestAssured reads a whole body before returning it, and
 * {@code HttpClient} neither asks for nor undoes compression unless told to.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class ArrowStreamResponseTest {

    private static final String ARROW = ArrowStream.MEDIA_TYPE;
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @TestHTTPResource("/api/v2/data/arrow-spike")
    URL spike;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    @AfterEach
    public void noArrowMemoryOutlivesAResponse() throws InterruptedException {
        ArrowSpikeResource.release();
        // the server finishes the stream on its worker after the client's last read
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (ArrowStream.allocatedBytes() != 0 && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, ArrowStream.allocatedBytes(), "an Arrow response left buffers allocated");
    }

    /**
     * For every {@code Accept} of {@link BulkRepresentationsTest#HEADERS} (#2407 review): the body is what its
     * {@code Content-Type} says, in the form {@link BulkRepresentations#choose} picked, or the answer is 406.
     */
    @Test
    public void everyAcceptGetsTheBodyItsContentTypeSays() throws Exception {
        for (String accept : BulkRepresentationsTest.HEADERS) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(spike + "?values=5")).timeout(TIMEOUT);
            if (!accept.isEmpty()) {
                b.header("Accept", accept);
            }
            HttpResponse<byte[]> r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            BulkRepresentations.Form form = BulkRepresentations.choose(accept);
            String type = r.headers().firstValue("Content-Type").orElse("");
            if (form == null) {
                assertEquals(406, r.statusCode(), "Accept: " + accept);
                continue;
            }
            assertEquals(200, r.statusCode(), "Accept: " + accept);
            if (form == BulkRepresentations.Form.ARROW) {
                assertTrue(type.startsWith(ArrowStream.MEDIA_TYPE), accept + ": " + type);
                long[] rows = {0};
                ArrowStream.read(new ByteArrayInputStream(r.body()), batch -> rows[0] += batch.getRowCount());
                assertEquals(5, rows[0], "Accept: " + accept);
            } else {
                assertTrue(type.startsWith("application/json"), accept + ": " + type);
                assertEquals(5, JsonPath.from(new String(r.body())).getList("values").size(), "Accept: " + accept);
            }
        }
    }

    private HttpRequest.Builder request(String query, String accept) {
        return HttpRequest.newBuilder(URI.create(spike + "?" + query)).timeout(TIMEOUT).header("Accept", accept);
    }

    /** Reads a whole stream with the checking reader; each batch's values. */
    private static List<double[]> readAll(InputStream in) throws IOException {
        List<double[]> batches = new ArrayList<>();
        ArrowStream.read(in, root -> batches.add(values(root)));
        return batches;
    }

    private static double[] values(VectorSchemaRoot root) {
        Float8Vector v = (Float8Vector) root.getVector("value");
        double[] out = new double[root.getRowCount()];
        for (int i = 0; i < out.length; i++) {
            out[i] = v.get(i);
        }
        return out;
    }

    private static void assertCounting(List<double[]> batches, int... sizes) {
        assertEquals(sizes.length, batches.size(), "batch count");
        int next = 0;
        for (int b = 0; b < sizes.length; b++) {
            assertEquals(sizes[b], batches.get(b).length, "batch " + b + " size");
            for (double v : batches.get(b)) {
                assertEquals(next++, v, 0.0);
            }
        }
    }

    @Test
    public void aMultiBatchStreamReadsBack() throws Exception {
        HttpResponse<InputStream> response = http.send(request("values=2500&batch=1000", ARROW).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, response.statusCode());
        assertEquals(ARROW, response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Content-Length").isEmpty(), "streamed (chunked), not sized up front");
        List<double[]> batches = new ArrayList<>();
        try (InputStream body = response.body()) {
            Schema schema = ArrowStream.read(body, root -> batches.add(values(root)));
            assertEquals(Map.of("vcell.spike", "true", ArrowStream.ROW_COUNT_KEY, "2500"), schema.getCustomMetadata());
        }
        assertCounting(batches, 1000, 1000, 500);
    }

    /**
     * The first batch reaches the client while the server's producer is still blocked after writing it. A writer that
     * buffered the whole response would send nothing until the producer finished, and this would time out.
     */
    private void assertStreams(boolean gzip) throws Exception {
        ArrowSpikeResource.resetHold();
        HttpRequest.Builder req = request("values=3000&batch=1000&hold=true", ARROW);
        if (gzip) {
            req.header("Accept-Encoding", "gzip");
        }
        try {
            HttpResponse<InputStream> response = http.sendAsync(req.build(), HttpResponse.BodyHandlers.ofInputStream())
                    .get(10, TimeUnit.SECONDS);
            assertEquals(gzip ? "gzip" : null, response.headers().firstValue("Content-Encoding").orElse(null));
            InputStream body = gzip ? new GZIPInputStream(response.body()) : response.body();
            long[] heldAtFirstBatch = {-1};
            List<Integer> sizes = new ArrayList<>();
            CompletableFuture<Void> read = CompletableFuture.runAsync(() -> {
                try (body) {
                    ArrowStream.read(body, root -> {
                        if (sizes.isEmpty()) {
                            heldAtFirstBatch[0] = ArrowSpikeResource.held.getCount();
                            ArrowSpikeResource.release();
                        }
                        sizes.add(root.getRowCount());
                    });
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            read.get(20, TimeUnit.SECONDS);
            assertEquals(1, heldAtFirstBatch[0], "the first batch was read while the producer was still held");
            assertEquals(List.of(1000, 1000, 1000), sizes);
        } finally {
            ArrowSpikeResource.release();
        }
    }

    @Test
    public void batchesReachTheClientWhileTheServerIsStillProducing() throws Exception {
        assertStreams(false);
    }

    @Test
    public void gzipStreamsBatchByBatchToo() throws Exception {
        assertStreams(true);
    }

    @Test
    public void jsonIsGzippedWhenAsked() throws Exception {
        // lead architect, 2026-12-02: JSON responses are compressed (quarkus.http.compress-media-types)
        HttpResponse<byte[]> plain = http.send(request("values=50000", "application/json").build(), HttpResponse.BodyHandlers.ofByteArray());
        HttpResponse<byte[]> zipped = http.send(request("values=50000", "application/json").header("Accept-Encoding", "gzip").build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, zipped.statusCode());
        assertNull(plain.headers().firstValue("Content-Encoding").orElse(null), "no gzip unless asked");
        assertEquals("gzip", zipped.headers().firstValue("Content-Encoding").orElse(null), "JSON is gzipped");
        assertArrayEquals(plain.body(), new GZIPInputStream(new ByteArrayInputStream(zipped.body())).readAllBytes(),
                "the same JSON either way");

        HttpResponse<byte[]> problem = http.send(request("values=100001", "application/json").header("Accept-Encoding", "gzip").build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(413, problem.statusCode());
        assertTrue(problem.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"));
        // Quarkus 3.5.2 sends an error response from an exception mapper uncompressed (Content-Encoding: identity)
        // although application/problem+json is listed; problem bodies are small, so this is accepted. Re-check at the
        // Quarkus upgrade.
        assertNotEquals("gzip", problem.headers().firstValue("Content-Encoding").orElse(null), "as of Quarkus 3.5.2");
    }

    @Test
    public void gzipOnlyWhenAsked() throws Exception {
        HttpResponse<byte[]> plain = http.send(request("values=200000", ARROW).build(), HttpResponse.BodyHandlers.ofByteArray());
        HttpResponse<byte[]> zipped = http.send(request("values=200000", ARROW).header("Accept-Encoding", "gzip").build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertNull(plain.headers().firstValue("Content-Encoding").orElse(null), "no gzip unless asked");
        assertEquals("gzip", zipped.headers().firstValue("Content-Encoding").orElse(null));
        assertTrue(zipped.body().length < plain.body().length,
                "gzipped " + zipped.body().length + " bytes vs " + plain.body().length);
        assertCounting(readAll(new GZIPInputStream(new ByteArrayInputStream(zipped.body()))), 200000);
        assertCounting(readAll(new ByteArrayInputStream(plain.body())), 200000);
    }

    /**
     * FM §7.4: gzip compresses a large stream in large chunks. Vert.x deflates each chunk RESTEasy Reactive hands it,
     * ending it with a sync flush; at the default 8191-byte output buffer a repetitive stream compressed about 250:1
     * whatever the level (a 10^7-value field: 323 KB, gzip -6 of the whole: 123 KB), at
     * {@code quarkus.resteasy-reactive.output-buffer-size} 1 MiB about 680:1.
     */
    @Test
    public void aRepetitiveStreamGzipsInLargeChunks() throws Exception {
        int values = 4_000_000;
        long start = System.nanoTime();
        HttpResponse<byte[]> zipped = http.send(request("values=" + values + "&constant=true", ARROW)
                .header("Accept-Encoding", "gzip").build(), HttpResponse.BodyHandlers.ofByteArray());
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertEquals(200, zipped.statusCode());
        assertEquals("gzip", zipped.headers().firstValue("Content-Encoding").orElse(null));
        byte[] arrow = new GZIPInputStream(new ByteArrayInputStream(zipped.body())).readAllBytes();
        double ratio = (double) arrow.length / zipped.body().length;
        System.out.printf(java.util.Locale.ROOT, "repetitive stream: %,d B as %,d B gzipped (%.0f:1) in %d ms%n",
                arrow.length, zipped.body().length, ratio, millis);
        assertTrue(ratio > 500, "gzipped " + arrow.length + " bytes to " + zipped.body().length + " (" + Math.round(ratio)
                + ":1): compressed in small chunks?");
        assertEquals(values, readAll(new ByteArrayInputStream(arrow)).stream().mapToInt(b -> b.length).sum());
    }

    @Test
    public void theJsonFormOverItsCapIsTooLargeNamingArrow() {
        given().accept("application/json").queryParam("values", 100_001).get(spike.getPath())
                .then().statusCode(413).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.TOO_LARGE.type()))
                .body("status", equalTo(413))
                .body("detail", containsString(ARROW));
        // at the cap, JSON; over it, Arrow still answers
        given().accept("application/json").queryParam("values", 100_000).get(spike.getPath())
                .then().statusCode(200).contentType("application/json").body("values.size()", equalTo(100_000));
        given().accept(ARROW).queryParam("values", 100_001).get(spike.getPath())
                .then().statusCode(200).contentType(ARROW);
    }

    @Test
    public void acceptNegotiation() {
        given().accept("*/*").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(200).contentType("application/json").body("values.size()", equalTo(3));
        // what the generated Java client sends (all of the operation's types, JSON first): JSON; a tie is the server's
        // order, as RESTEasy Reactive negotiates it (#2407 review): JSON; Arrow preferred by quality: Arrow
        given().accept("application/json, " + ARROW + ", application/problem+json").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(200).contentType("application/json");
        given().accept(ARROW + ", application/json").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(200).contentType("application/json");
        given().accept(ARROW + ", application/json;q=0.5").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(200).contentType(ARROW);
        // the framework would answer the refused JSON here: 406
        given().accept("*/*, application/json;q=0").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(406).contentType(Problem.MEDIA_TYPE);
        given().accept("text/csv").get(spike.getPath())
                .then().statusCode(406).contentType(Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.ABOUT_BLANK));
        given().accept("application/json;q=0, " + ARROW + ";q=0, */*").get(spike.getPath())
                .then().statusCode(406).contentType(Problem.MEDIA_TYPE);
    }

    @Test
    public void exhaustedArrowMemoryBeforeAnythingIsSentIs503WithRetryAfter() {
        long limit = ArrowStream.maxBytes();
        ArrowStream.setMaxBytes(64 * 1024);
        try {
            // one 100,000-value batch needs 800 KB off-heap
            given().accept(ARROW).queryParam("values", 100_000).queryParam("batch", 100_000).get(spike.getPath())
                    .then().statusCode(503).contentType(Problem.MEDIA_TYPE)
                    .header("Retry-After", String.valueOf(ArrowStreamBodyWriter.RETRY_AFTER_SECONDS))
                    .body("type", equalTo(ProblemType.SERVICE_UNAVAILABLE.type()));
            // control: the same values in 1,000-value batches fit under the same limit
            given().accept(ARROW).queryParam("values", 100_000).queryParam("batch", 1_000).get(spike.getPath())
                    .then().statusCode(200).contentType(ARROW);
        } finally {
            ArrowStream.setMaxBytes(limit);
        }
    }

    @Test
    public void aFailureMidStreamIsAnErrorNotAShortResult() throws Exception {
        HttpResponse<InputStream> response = http.send(request("values=3000&batch=1000&failAfter=1", ARROW).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, response.statusCode(), "the status was sent with the first batch");
        assertThrows(IOException.class, () -> readAll(response.body()),
                "a stream cut short must not read as a complete, shorter result");
    }

    @Test
    public void theSpecDeclaresBothRepresentations() throws IOException {
        String json = given().queryParam("format", "json").get("/q/openapi").then().statusCode(200).extract().asString();
        // kept for checking the declaration with Spectral and the client generators by hand (PR notes)
        Files.writeString(Path.of("target", "arrow-spike-openapi.json"), json);
        JsonPath spec = new JsonPath(json);
        String op = "paths.'/api/v2/data/arrow-spike'.get.responses";
        assertEquals("string", spec.getString(op + ".'200'.content.'" + ARROW + "'.schema.type"));
        assertEquals("binary", spec.getString(op + ".'200'.content.'" + ARROW + "'.schema.format"));
        assertTrue(spec.get(op + ".'200'.content.'application/json'") != null, "the JSON form is declared too");
        assertTrue(spec.get(op + ".'413'.content.'" + Problem.MEDIA_TYPE + "'") != null, "413 is a problem");
    }
}
