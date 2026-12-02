package org.vcell.restq.v2.arrow;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import org.apache.arrow.memory.BufferAllocator;
import org.apache.arrow.memory.RootAllocator;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.VectorSchemaRoot;
import org.apache.arrow.vector.ipc.ArrowStreamReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;

/**
 * The Arrow plumbing over HTTP (docs/api-v2-field-values-mesh-design.md §9 step 2), through the test-only
 * {@link ArrowSpikeResource}: a multi-batch stream read back by Arrow Java's reader; batches reaching the client while
 * the server is still producing (streamed, not buffered); gzip by {@code Accept-Encoding}; the JSON form's
 * {@code 413 too-large}; a failure mid-stream surfacing as a transport error; and the OpenAPI declaration of a
 * two-representation response.
 *
 * <p>Raw {@link HttpClient}, not RestAssured, for the streams: RestAssured reads a whole body before returning it, and
 * {@code HttpClient} neither asks for nor undoes compression unless told to.
 */
@QuarkusTest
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

    private HttpRequest.Builder request(String query, String accept) {
        return HttpRequest.newBuilder(URI.create(spike + "?" + query)).timeout(TIMEOUT).header("Accept", accept);
    }

    /** Reads every batch of a stream; each batch's values. */
    private static List<double[]> readAll(InputStream in) throws IOException {
        List<double[]> batches = new ArrayList<>();
        try (BufferAllocator allocator = new RootAllocator(); ArrowStreamReader reader = new ArrowStreamReader(in, allocator)) {
            while (reader.loadNextBatch()) {
                batches.add(values(reader.getVectorSchemaRoot()));
            }
        }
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
        try (InputStream body = response.body();
             BufferAllocator allocator = new RootAllocator();
             ArrowStreamReader reader = new ArrowStreamReader(body, allocator)) {
            assertEquals(Map.of("vcell.spike", "true"), reader.getVectorSchemaRoot().getSchema().getCustomMetadata());
            List<double[]> batches = new ArrayList<>();
            while (reader.loadNextBatch()) {
                batches.add(values(reader.getVectorSchemaRoot()));
            }
            assertCounting(batches, 1000, 1000, 500);
        }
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
        CompletableFuture<HttpResponse<InputStream>> sent = http.sendAsync(req.build(), HttpResponse.BodyHandlers.ofInputStream());
        try {
            HttpResponse<InputStream> response = sent.get(10, TimeUnit.SECONDS);
            assertEquals(gzip ? "gzip" : null, response.headers().firstValue("Content-Encoding").orElse(null));
            InputStream body = gzip ? new GZIPInputStream(response.body()) : response.body();
            try (body; BufferAllocator allocator = new RootAllocator(); ArrowStreamReader reader = new ArrowStreamReader(body, allocator)) {
                CompletableFuture<double[]> first = CompletableFuture.supplyAsync(() -> {
                    try {
                        return reader.loadNextBatch() ? values(reader.getVectorSchemaRoot()) : null;
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
                double[] batch0 = first.get(10, TimeUnit.SECONDS);
                assertEquals(1000, batch0.length);
                assertEquals(1, ArrowSpikeResource.held.getCount(), "read while the producer was still held");
                ArrowSpikeResource.release();
                List<double[]> rest = new ArrayList<>();
                while (reader.loadNextBatch()) {
                    rest.add(values(reader.getVectorSchemaRoot()));
                }
                assertEquals(2, rest.size());
            }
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
    public void gzipOnlyWhenAsked() throws Exception {
        // a smooth field compresses well; ask for it with and without Accept-Encoding
        HttpResponse<byte[]> plain = http.send(request("values=200000", ARROW).build(), HttpResponse.BodyHandlers.ofByteArray());
        HttpResponse<byte[]> zipped = http.send(request("values=200000", ARROW).header("Accept-Encoding", "gzip").build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertNull(plain.headers().firstValue("Content-Encoding").orElse(null), "no gzip unless asked");
        assertEquals("gzip", zipped.headers().firstValue("Content-Encoding").orElse(null));
        assertTrue(zipped.body().length < plain.body().length,
                "gzipped " + zipped.body().length + " bytes vs " + plain.body().length);
        assertCounting(readAll(new GZIPInputStream(new java.io.ByteArrayInputStream(zipped.body()))), 200000);
        assertCounting(readAll(new java.io.ByteArrayInputStream(plain.body())), 200000);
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
    public void wildcardAcceptGetsJsonAndAnUnofferedTypeIs406() {
        given().accept("*/*").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(200).contentType("application/json").body("values.size()", equalTo(3));
        // what the generated Java client sends (all of the operation's types, JSON first): JSON; Arrow named first: Arrow
        given().accept("application/json, " + ARROW + ", application/problem+json").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(200).contentType("application/json");
        given().accept(ARROW + ", application/json").queryParam("values", 3).get(spike.getPath())
                .then().statusCode(200).contentType(ARROW);
        given().accept("text/csv").get(spike.getPath())
                .then().statusCode(406).contentType(Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.ABOUT_BLANK));
    }

    @Test
    public void aFailureMidStreamIsATransportErrorNotAShortStream() throws Exception {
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
