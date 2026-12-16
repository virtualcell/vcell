package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.GZIPOutputStream;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;

import cbit.vcell.simdata.SimDataBlock;

/**
 * {@link SimulationDataClient}'s HTTP plumbing against a stub server: the paths and queries, {@code Accept} (Arrow for
 * #5-#9), {@code Accept-Encoding: gzip} and a gzip body decoded with its wire size counted, {@code If-None-Match} sent
 * and a {@code 304} as an answer without a body, the #8 body as JSON with its length, a problem body reaching the
 * facade's mapping, and refusals of a body of another type or a short Arrow stream. And the facade over it: a v2
 * failure on the wire is reported with zero RPC calls.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class SimulationDataClientHttpTest {

    private HttpServer server;
    /** "METHOD path?query | Accept | Accept-Encoding | If-None-Match | body" per request. */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    /** The client's port of each request's connection. */
    private final List<Integer> connections = new CopyOnWriteArrayList<>();

    /** An answer: status, content type, body, optional ETag, gzip. */
    record Stub(int status, String type, byte[] body, String eTag, boolean gzip) {
    }

    private SimulationDataClient client(Map<String, Stub> answers, boolean gzip) throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            String key = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + (query == null ? "" : "?" + query);
            byte[] body = exchange.getRequestBody().readAllBytes();
            connections.add(exchange.getRemoteAddress().getPort());
            requests.add(key + " | " + exchange.getRequestHeaders().getFirst("Accept") + " | "
                    + exchange.getRequestHeaders().getFirst("Accept-Encoding") + " | "
                    + exchange.getRequestHeaders().getFirst("If-None-Match") + " | "
                    + (body.length == 0 ? "" : new String(body, StandardCharsets.UTF_8) + " (" + exchange.getRequestHeaders().getFirst("Content-Type") + ")"));
            Stub stub = answers.getOrDefault(key, new Stub(404, "application/problem+json",
                    "{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404}".getBytes(StandardCharsets.UTF_8), null, false));
            exchange.getResponseHeaders().add("Content-Type", stub.type());
            if (stub.eTag() != null) {
                exchange.getResponseHeaders().add("ETag", stub.eTag());
            }
            byte[] out = stub.body();
            if (stub.gzip()) {
                ByteArrayOutputStream z = new ByteArrayOutputStream();
                try (GZIPOutputStream g = new GZIPOutputStream(z)) {
                    g.write(out);
                }
                out = z.toByteArray();
                exchange.getResponseHeaders().add("Content-Encoding", "gzip");
            }
            exchange.sendResponseHeaders(stub.status(), stub.status() == 304 ? -1 : out.length);
            if (stub.status() != 304) {
                try (OutputStream o = exchange.getResponseBody()) {
                    o.write(out);
                }
            }
            exchange.close();
        });
        server.start();
        VCellApiClient apiClient = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        return SimulationDataClient.over(apiClient::getApiClient, gzip);
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    static final String JOB = "/api/v2/data/simulations/123/jobs/2";
    static final String INFO_JSON = "{\"simulationId\":\"123\",\"jobIndex\":2,\"dataSimulationId\":\"123\",\"resultsVersion\":\"rv\","
            + "\"resultsFinal\":true,\"format\":\"finite-volume\",\"times\":[0.0,0.5],\"variables\":[{\"name\":\"C\","
            + "\"displayName\":\"C\",\"kind\":\"volume\",\"domain\":\"cyt\",\"function\":false,\"hidden\":false}],"
            + "\"outputs\":{\"particles\":false,\"nfsimMolecularConfigurations\":false},\"meshes\":[]}";

    static byte[] field(int timeIndex, double time, double[] values) throws Exception {
        return SimulationDataV2FacadeTest.bytes(FieldValuesMapper.toArrow("C", VariableKind.VOLUME, "cyt", timeIndex, time,
                "0", null, "vv", values, null, 2));
    }

    @Test
    public void infoIsReadAndRevalidated() throws Exception {
        SimulationDataClient c = client(Map.of("GET " + JOB + "/info",
                new Stub(200, "application/json", INFO_JSON.getBytes(StandardCharsets.UTF_8), "\"i1\"", true)), true);
        SimulationDataClient.Answer<DatasetInfo> a = c.getDatasetInfo("123", 2, null);
        assertEquals(List.of(0.0, 0.5), a.body().times());
        assertEquals("\"i1\"", a.eTag());
        assertTrue(a.wireBytes() > 0 && a.wireBytes() < INFO_JSON.length(), "the gzip body's size on the wire: " + a.wireBytes());
        assertEquals("GET " + JOB + "/info | application/json | gzip | null | ", requests.get(0));
        stop();
        requests.clear();
        c = client(Map.of("GET " + JOB + "/info", new Stub(304, "application/json", new byte[0], "\"i1\"", true)), true);
        // a 304 that names the representation's encoding has no body (and so no gzip header) to read
        SimulationDataClient.Answer<DatasetInfo> revalidated = c.getDatasetInfo("123", 2, "\"i1\"");
        assertTrue(revalidated.notModified());
        assertEquals("\"i1\"", revalidated.eTag());
        assertEquals("GET " + JOB + "/info | application/json | gzip | \"i1\" | ", requests.get(0));
    }

    @Test
    public void aFieldIsAskedForAsArrowAndReadThroughGzip() throws Exception {
        double[] values = new double[1000];
        Arrays.fill(values, 2.5);
        byte[] arrow = field(1, 0.5, values);
        for (boolean gzip : new boolean[]{true, false}) {
            SimulationDataClient c = client(Map.of("GET " + JOB + "/field-values?variable=C&timeIndex=1",
                    new Stub(200, ArrowStream.MEDIA_TYPE, arrow, "\"f1\"", gzip)), gzip);
            SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> a = c.getFieldValues("123", 2, "C", 1, "\"f0\"",
                    in -> FieldValuesMapper.blockFromArrow(in, SimulationDataV2FacadeTest.OWNER, "s", 0L, 0.0));
            assertArrayEquals(values, a.body().block().getData());
            assertEquals("\"f1\"", a.eTag());
            assertEquals("GET " + JOB + "/field-values?variable=C&timeIndex=1 | " + ArrowStream.MEDIA_TYPE + " | "
                    + (gzip ? "gzip" : "null") + " | \"f0\" | ", requests.get(0));
            if (gzip) {
                assertTrue(a.wireBytes() < arrow.length / 4, "a constant field gzips well: " + a.wireBytes());
            } else {
                assertEquals(arrow.length, a.wireBytes());
            }
            stop();
            requests.clear();
        }
    }

    @Test
    public void theQueryIsPostedAsJson() throws Exception {
        SimulationDataClient c = client(Map.of("POST " + JOB + "/field-values/query",
                new Stub(200, ArrowStream.MEDIA_TYPE, field(0, 0.0, new double[]{1}), null, true)), true);
        FieldValuesQuery q = new FieldValuesQuery("g", 0, null, List.of(new FunctionDefinition("g", "C + 1", "cyt", VariableKind.VOLUME)));
        SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> a = c.queryFieldValues("123", 2, q,
                in -> FieldValuesMapper.blockFromArrow(in, SimulationDataV2FacadeTest.OWNER, "s", 0L, 0.0));
        assertNull(a.eTag());
        String r = requests.get(0);
        assertTrue(r.startsWith("POST " + JOB + "/field-values/query | " + ArrowStream.MEDIA_TYPE + " | gzip | null | {"), r);
        assertTrue(r.contains("\"variable\":\"g\"") && r.contains("\"expression\":\"C + 1\"") && r.endsWith("(application/json)"), r);
    }

    /**
     * E2 (3D viewer data design §4): field data's #8 is {@code POST {fd}/field-values/query}
     * ({@code queryFieldDataFieldValues}), with the body, {@code Accept} and gzip of a job's #8, and its Arrow answer
     * read through the facade's decoder.
     */
    @Test
    public void theFieldDataQueryIsPostedAsJsonUnderFd() throws Exception {
        SimulationDataClient c = client(Map.of("POST " + FD + "/field-values/query",
                new Stub(200, ArrowStream.MEDIA_TYPE, field(1, 0.5, new double[]{7}), null, true)), true);
        FieldValuesQuery q = new FieldValuesQuery("g", 1, null, List.of(new FunctionDefinition("g", "C + 1", "cyt", VariableKind.VOLUME)));
        SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> a = c.queryFieldDataFieldValues("77", q,
                in -> FieldValuesMapper.blockFromArrow(in, SimulationDataV2FacadeTest.OWNER, "s", 0L, 0.0));
        assertArrayEquals(new double[]{7}, a.body().block().getData());
        assertNull(a.eTag());
        assertEquals(1, requests.size());
        String r = requests.get(0);
        assertTrue(r.startsWith("POST " + FD + "/field-values/query | " + ArrowStream.MEDIA_TYPE + " | gzip | null | {"), r);
        assertTrue(r.contains("\"variable\":\"g\"") && r.contains("\"timeIndex\":1") && r.contains("\"expression\":\"C + 1\"")
                && r.endsWith("(application/json)"), r);
    }

    @Test
    public void meshAndParticlePathsAreTheDesignsPaths() throws Exception {
        SimulationDataClient c = client(Map.of(), true);
        assertThrows(ApiException.class, () -> c.getMesh("123", 2, "0", null));
        assertThrows(ApiException.class, () -> c.getMeshVolumeElements("123", 2, "0", in -> null));
        assertThrows(ApiException.class, () -> c.getMeshMembraneElements("123", 2, "0", List.of("inside", "outside"), in -> null));
        assertThrows(ApiException.class, () -> c.getParticles("123", 2, 4, in -> null));
        assertEquals(List.of("GET " + JOB + "/meshes/0", "GET " + JOB + "/meshes/0/volume-elements",
                        "GET " + JOB + "/meshes/0/membrane-elements?columns=inside%2Coutside", "GET " + JOB + "/particles?timeIndex=4"),
                requests.stream().map(r -> r.substring(0, r.indexOf(" |"))).toList());
    }

    /** TS-1, TS-4: the three queries are POSTed as JSON to the design's paths, under a job and under field data. */
    @Test
    public void timeSeriesQueriesAreTheDesignsPaths() throws Exception {
        SimulationDataClient c = client(Map.of(), true);
        for (String what : List.of(SimulationDataClient.TIME_SERIES, SimulationDataClient.REGION_STATISTICS,
                SimulationDataClient.LINE_SCAN)) {
            assertThrows(ApiException.class, () -> c.query(false, "123", 2, what, java.util.Map.of("meshId", "0"),
                    ArrowStream.MEDIA_TYPE, in -> null));
            assertThrows(ApiException.class, () -> c.query(true, "77", 0, what, java.util.Map.of("meshId", "0"),
                    "application/json", in -> null));
        }
        assertEquals(List.of("POST " + JOB + "/time-series/query", "POST " + FD + "/time-series/query",
                        "POST " + JOB + "/region-statistics/query", "POST " + FD + "/region-statistics/query",
                        "POST " + JOB + "/line-scan/query", "POST " + FD + "/line-scan/query"),
                requests.stream().map(r -> r.substring(0, r.indexOf(" |"))).toList());
        String r = requests.get(0);
        assertTrue(r.startsWith("POST " + JOB + "/time-series/query | " + ArrowStream.MEDIA_TYPE + " | "), r);
        assertTrue(r.contains("\"meshId\":\"0\"") && r.endsWith("(application/json)"), r);
        assertTrue(requests.get(1).startsWith("POST " + FD + "/time-series/query | application/json | "), requests.get(1));
    }

    static final String FD = "/api/v2/data/field-data/77";

    /**
     * Field data (FM §9 row 10): the five calls under {@code {fd}}, each with the representation and headers of its
     * simulation counterpart ({@code info} and the mesh as JSON, the rest as Arrow; gzip; {@code If-None-Match} on the
     * three revalidated ones), and a field read back through the facade's decoder.
     */
    @Test
    public void fieldDataPathsAreTheDesignsPaths() throws Exception {
        String info = INFO_JSON.replace("\"123\"", "\"77\"").replace("\"jobIndex\":2", "\"jobIndex\":0");
        double[] values = {1.5, 2.5};
        SimulationDataClient c = client(Map.of(
                "GET " + FD + "/info", new Stub(200, "application/json", info.getBytes(StandardCharsets.UTF_8), "\"i\"", true),
                "GET " + FD + "/field-values?variable=chan%200&timeIndex=1",
                new Stub(200, ArrowStream.MEDIA_TYPE, field(1, 0.5, values), "\"f\"", true)), true);
        SimulationDataClient.Answer<DatasetInfo> a = c.getFieldDataInfo("77", "\"i0\"");
        assertEquals("77", a.body().simulationId());
        assertEquals("\"i\"", a.eTag());
        assertThrows(ApiException.class, () -> c.getFieldDataMesh("77", "0", "\"m\""));
        assertThrows(ApiException.class, () -> c.getFieldDataMeshVolumeElements("77", "0", in -> null));
        assertThrows(ApiException.class, () -> c.getFieldDataMeshMembraneElements("77", "0", List.of("inside", "outside"), in -> null));
        SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> f = c.getFieldDataFieldValues("77", "chan 0", 1, "\"f0\"",
                in -> FieldValuesMapper.blockFromArrow(in, SimulationDataV2FacadeTest.OWNER, "s", 0L, 0.0));
        assertArrayEquals(values, f.body().block().getData());
        String arrow = ArrowStream.MEDIA_TYPE;
        assertEquals(List.of(
                "GET " + FD + "/info | application/json | gzip | \"i0\" | ",
                "GET " + FD + "/meshes/0 | application/json | gzip | \"m\" | ",
                "GET " + FD + "/meshes/0/volume-elements | " + arrow + " | gzip | null | ",
                "GET " + FD + "/meshes/0/membrane-elements?columns=inside%2Coutside | " + arrow + " | gzip | null | ",
                "GET " + FD + "/field-values?variable=chan%200&timeIndex=1 | " + arrow + " | gzip | \"f0\" | "), requests);
    }

    @Test
    public void aProblemReachesTheCallerAndTheFacadeReportsItWithoutRpc() throws Exception {
        byte[] problem = "{\"type\":\"/api/problems/not-found\",\"title\":\"Not found\",\"status\":404,\"detail\":\"no such simulation\"}"
                .getBytes(StandardCharsets.UTF_8);
        SimulationDataClient c = client(Map.of("GET " + JOB + "/info", new Stub(404, "application/problem+json", problem, null, true)), true);
        ApiException e = assertThrows(ApiException.class, () -> c.getDatasetInfo("123", 2, null));
        assertEquals(404, e.getCode());
        assertTrue(e.getResponseBody().contains("no such simulation"), "the gzip problem body is decoded: " + e.getResponseBody());
        SimulationDataV2FacadeTest.FakeRpc rpc = new SimulationDataV2FacadeTest.FakeRpc();
        SimulationDataV2Facade f = new SimulationDataV2Facade(rpc, c, () -> true, () -> true, System::currentTimeMillis);
        DataAccessException failure = assertThrows(DataAccessException.class, () -> f.getDataSetTimes(SimulationDataV2FacadeTest.ID));
        assertTrue(failure instanceof ObjectNotFoundException);
        assertTrue(failure.getMessage().contains("no such simulation"), failure.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aServerErrorOnTheWireIsReportedWithoutRpc() throws Exception {
        SimulationDataClient c = client(Map.of(
                "GET " + JOB + "/info", new Stub(200, "application/json", INFO_JSON.getBytes(StandardCharsets.UTF_8), "\"i\"", false),
                "GET " + JOB + "/field-values?variable=C&timeIndex=0", new Stub(503, "application/problem+json",
                        "{\"type\":\"/api/problems/service-unavailable\",\"title\":\"busy\",\"status\":503}".getBytes(StandardCharsets.UTF_8),
                        null, false)), true);
        SimulationDataV2FacadeTest.FakeRpc rpc = new SimulationDataV2FacadeTest.FakeRpc();
        SimulationDataV2Facade f = new SimulationDataV2Facade(rpc, c, () -> true, () -> true, System::currentTimeMillis);
        assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, SimulationDataV2FacadeTest.ID, "C", 0.0));
        assertEquals(2, requests.size(), "info and one field read: " + requests);
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aBodyOfAnotherTypeOrAShortStreamIsRefused() throws Exception {
        double[] values = new double[64];
        byte[] whole = field(0, 0.0, values);
        // a prefix that ends at a batch boundary: Arrow reads it as a clean end, the row count does not
        byte[] shortStream = null;
        for (int cut = whole.length - 8; cut > whole.length / 2; cut -= 8) {
            byte[] prefix = Arrays.copyOf(whole, cut);
            try {
                FieldValuesMapper.fromArrow(new java.io.ByteArrayInputStream(prefix));
            } catch (org.vcell.api.mapping.arrow.ShortArrowStreamException e) {
                shortStream = prefix;
                break;
            } catch (java.io.IOException e) {
                // inside a message
            }
        }
        assertTrue(shortStream != null, "found a cut at a batch boundary");
        SimulationDataClient c = client(Map.of(
                "GET " + JOB + "/field-values?variable=C&timeIndex=0", new Stub(200, ArrowStream.MEDIA_TYPE, shortStream, null, true),
                "GET " + JOB + "/field-values?variable=C&timeIndex=1", new Stub(200, "application/json", "{}".getBytes(), null, false)), true);
        ApiException shortRead = assertThrows(ApiException.class, () -> c.getFieldValues("123", 2, "C", 0, null,
                in -> FieldValuesMapper.blockFromArrow(in, SimulationDataV2FacadeTest.OWNER, "s", 0L, 0.0)));
        assertEquals(0, shortRead.getCode());
        assertTrue(shortRead.getMessage().contains("ShortArrowStreamException"), shortRead.getMessage());
        ApiException json = assertThrows(ApiException.class, () -> c.getFieldValues("123", 2, "C", 1, null, in -> (SimDataBlock) null));
        assertEquals(0, json.getCode());
        assertTrue(json.getMessage().contains("application/json"), json.getMessage());
    }

    /** A body that stops arriving is abandoned after the stall timeout, as an unreadable response (code 0). */
    @Test
    public void aBodyThatStallsIsAbandoned() throws Exception {
        byte[] whole = field(0, 0.0, new double[100_000]);
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Content-Type", ArrowStream.MEDIA_TYPE);
            exchange.sendResponseHeaders(200, whole.length);
            OutputStream o = exchange.getResponseBody();
            o.write(whole, 0, 4096);
            o.flush();
            try {
                release.await(60, java.util.concurrent.TimeUnit.SECONDS);   // stalls mid-body
            } catch (InterruptedException ignored) {
                // the test ends
            }
            exchange.close();
        });
        server.start();
        VCellApiClient apiClient = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        SimulationDataClient c = SimulationDataClient.over(apiClient::getApiClient, false, java.time.Duration.ofMillis(500));
        try {
            long start = System.nanoTime();
            ApiException e = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(15),
                    () -> assertThrows(ApiException.class, () -> c.getFieldValues("123", 2, "C", 0, null,
                            in -> FieldValuesMapper.blockFromArrow(in, SimulationDataV2FacadeTest.OWNER, "s", 0L, 0.0))));
            assertEquals(0, e.getCode());
            assertTrue(e.getMessage().contains("stalled"), e.getMessage());
            assertTrue(System.nanoTime() - start < 10_000_000_000L, "abandoned soon after the stall timeout");
        } finally {
            release.countDown();
        }
    }

    /** A body that is not gzip though the response says so: refused, and the body is closed (its connection freed). */
    /**
     * FM §7.4: the session's client keeps its connection between calls. The generated {@code ApiClient} built a new
     * {@code HttpClient}, so a new connection (and, over HTTPS, a TLS handshake: about 60 ms to dev), for every call.
     */
    @Test
    public void callsShareOneConnection() throws Exception {
        double[] values = new double[1000];
        Arrays.fill(values, 1.5);
        Map<String, Stub> answers = Map.of(
                "GET " + JOB + "/info", new Stub(200, "application/json", INFO_JSON.getBytes(StandardCharsets.UTF_8), "\"i1\"", true),
                "GET " + JOB + "/field-values?variable=C&timeIndex=1", new Stub(200, ArrowStream.MEDIA_TYPE, field(1, 0.5, values), "\"f1\"", true));
        SimulationDataClient c = client(answers, true);
        for (int i = 0; i < 3; i++) {
            c.getDatasetInfo("123", 2, null);
            assertEquals(1000, c.getFieldValues("123", 2, "C", 1, null,
                    in -> FieldValuesMapper.blockFromArrow(in, SimulationDataV2FacadeTest.OWNER, "s", 0L, 0.0)).body().block().getData().length);
        }
        assertEquals(6, connections.size());
        assertEquals(1, new java.util.HashSet<>(connections).size(), "one connection for every call: " + connections);

        // negative control: a client whose ApiClient builds its HttpClient on each call (the generated default)
        connections.clear();
        org.vcell.restclient.ApiClient perCall = new org.vcell.restclient.ApiClient();
        perCall.updateBaseUri("http://localhost:" + server.getAddress().getPort());
        perCall.setObjectMapper(new org.vcell.restclient.CustomObjectMapper());
        SimulationDataClient fresh = SimulationDataClient.over(t -> perCall, true);
        for (int i = 0; i < 3; i++) {
            fresh.getDatasetInfo("123", 2, null);
        }
        assertEquals(3, new java.util.HashSet<>(connections).size(), "a connection per call: " + connections);
    }

    /**
     * D-20 (#2436) through the desktop's session client ({@code VCellApiClient}, {@code SharedHttpClientApiClient} over
     * {@code CustomApiClientCode}'s builder): a {@code 429} is asked again once after its {@code Retry-After}, on the
     * kept connection, and a second {@code 429} reaches the facade as the desktop's "server is busy".
     */
    @Test
    public void a429IsAskedAgainOnceAfterRetryAfterOnTheSharedClient() throws Exception {
        java.util.concurrent.atomic.AtomicInteger refusals = new java.util.concurrent.atomic.AtomicInteger();
        List<Long> at = new CopyOnWriteArrayList<>();
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            at.add(System.nanoTime());
            connections.add(exchange.getRemoteAddress().getPort());
            byte[] out;
            if (refusals.getAndDecrement() > 0) {
                out = ("{\"type\":\"/api/problems/too-many-requests\",\"title\":\"Too many requests\",\"status\":429,"
                        + "\"detail\":\"slow down\",\"reason\":\"rate\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/problem+json");
                exchange.getResponseHeaders().add("Retry-After", "1");
                exchange.sendResponseHeaders(429, out.length);
            } else {
                out = INFO_JSON.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, out.length);
            }
            try (OutputStream o = exchange.getResponseBody()) {
                o.write(out);
            }
            exchange.close();
        });
        server.start();
        VCellApiClient apiClient = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        SimulationDataClient c = SimulationDataClient.over(apiClient::getApiClient, true);

        refusals.set(1);
        assertEquals(List.of(0.0, 0.5), c.getDatasetInfo("123", 2, null).body().times());
        assertEquals(2, at.size(), "the 429, then once more");
        assertTrue(at.get(1) - at.get(0) >= 900_000_000L, "after its Retry-After: " + (at.get(1) - at.get(0)) / 1_000_000 + " ms");
        // Not asserted: that the retry reuses the 429's connection. Whether a pooled connection survives the
        // Retry-After wait is up to the JDK client and the server (it was a new connection on a CI runner,
        // 2026-12-04); reuse across ordinary calls is callsShareOneConnection's job.

        // still refused after the one retry: the facade's "server is busy", not RPC
        at.clear();
        refusals.set(2);
        SimulationDataV2FacadeTest.FakeRpc rpc = new SimulationDataV2FacadeTest.FakeRpc();
        SimulationDataV2Facade f = new SimulationDataV2Facade(rpc, c, () -> true, () -> true, System::currentTimeMillis);
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getDataSetTimes(SimulationDataV2FacadeTest.ID));
        assertEquals(org.vcell.api.mapping.problem.ProblemMapper.SERVER_BUSY, e.getMessage());
        assertEquals(2, at.size(), "asked once more, not again");
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aBodyThatIsNotGzipIsClosed() throws Exception {
        boolean[] closed = {false};
        java.io.InputStream body = new java.io.ByteArrayInputStream("not gzip at all".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() {
                closed[0] = true;
            }
        };
        assertThrows(java.io.IOException.class, () -> SimulationDataClient.Http.gunzipping(true, body));
        assertTrue(closed[0], "the body is closed when its gzip header cannot be read");
    }
}
