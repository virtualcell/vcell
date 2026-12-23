package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.ReferenceQuerySpec;
import org.vcell.util.document.VersionableType;

import cbit.vcell.server.AccessChangeRefusedException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.ReferencingDocuments;

/**
 * The facade over the generated client ({@link DocumentsClient#of}) against a stub HTTP server: the paths it calls,
 * that the {@code ETag} header is read and sent back as {@code If-Match}, that the reference cursor goes back as the
 * {@code cursor} query parameter, that a problem body reaches the facade's mapping, and that a v2 failure on the wire
 * (a 5xx, a 401) is reported with zero RPC calls and no {@code GET /api/v2/capabilities}. The behaviour itself is
 * tested in {@link DocumentFamiliesV2FacadeTest}.
 */
@Tag("Fast")
public class DocumentFamiliesV2FacadeHttpTest {

    private HttpServer server;
    /** "METHOD path?query [If-Match]" per request. */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    /** "METHOD path body" per version-name request: with no name the body must be {}, not nothing. */
    private final List<String> nameRequests = new CopyOnWriteArrayList<>();
    private final DocumentFamiliesV2FacadeTest.FakeSummaries summaries = new DocumentFamiliesV2FacadeTest.FakeSummaries();

    private static final String TAG = "\"0123456789abcdef0123456789abcdef\"";

    /** Answers each "METHOD path[?query]" with {status, body[, etag]}; anything else is 404. */
    private DocumentFamiliesV2Facade facade(Map<String, Object[]> answers) throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            String key = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + (query == null ? "" : "?" + query);
            String ifMatch = exchange.getRequestHeaders().getFirst("If-Match");
            requests.add(key + (ifMatch == null ? "" : " If-Match=" + ifMatch));
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (key.endsWith("/version-name")) {
                nameRequests.add(key + " " + body);
            }
            Object[] answer = answers.getOrDefault(key, new Object[]{404,
                    "{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404}"});
            int status = (Integer) answer[0];
            byte[] bytes = ((String) answer[1]).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", status < 400 ? "application/json" : "application/problem+json");
            if (answer.length > 2) {
                exchange.getResponseHeaders().add("ETag", (String) answer[2]);
            }
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            exchange.close();
        });
        server.start();
        VCellApiClient apiClient = new VCellApiClient("localhost", server.getAddress().getPort(), true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        return new DocumentFamiliesV2Facade(summaries, DocumentsClient.of(apiClient));
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void theETagOfTheReadGoesBackAsIfMatch() throws Exception {
        DocumentFamiliesV2Facade f = facade(Map.of(
                "GET /api/v2/biomodels/201/access", new Object[]{200,
                        "{\"visibility\":\"shared\",\"sharedWith\":[{\"userId\":\"17\",\"userName\":\"asmith\"}]}", TAG},
                "PUT /api/v2/biomodels/201/access", new Object[]{200, "{\"visibility\":\"public\",\"sharedWith\":[]}", "\"t2\""}));
        DocumentAccessSetting read = f.getDocumentAccess(VersionableType.BioModelMetaData, new KeyValue("201"));
        assertEquals(TAG, read.eTag());
        assertEquals(List.of("asmith"), read.memberNames());
        f.replaceDocumentAccess(VersionableType.BioModelMetaData, new KeyValue("201"), DocumentAccessSetting.publicAccess().withETag(read.eTag()));
        assertEquals(List.of("GET /api/v2/biomodels/201/access",
                "PUT /api/v2/biomodels/201/access If-Match=" + TAG), requests);
        assertEquals(List.of("readSummary 201"), summaries.calls);
    }

    @Test
    public void aPreconditionFailedBodyReachesTheMapping() throws Exception {
        DocumentFamiliesV2Facade f = facade(Map.of(
                "PUT /api/v2/images/88/access", new Object[]{412,
                        "{\"type\":\"/api/problems/precondition-failed\",\"title\":\"t\",\"status\":412}"}));
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> f.replaceDocumentAccess(
                VersionableType.VCImage, new KeyValue("88"), DocumentAccessSetting.privateAccess().withETag(TAG)));
        assertEquals(AccessChangeRefusedException.Reason.CHANGED_ELSEWHERE, e.reason());
        assertTrue(requests.contains("PUT /api/v2/images/88/access If-Match=" + TAG), requests.toString());
    }

    @Test
    public void referencePagesAreReadWithTheirCursor() throws Exception {
        DocumentFamiliesV2Facade f = facade(Map.of(
                "GET /api/v2/geometries/500/referencing-documents?limit=500", new Object[]{200,
                        "{\"items\":[{\"kind\":\"mathmodel\",\"documentId\":\"300\",\"name\":\"Diffusion\",\"ownerName\":\"jdoe\","
                                + "\"savedAt\":\"2026-04-01T04:30:00-04:00\"}],\"nextCursor\":\"abc\",\"unreadableCount\":1}"},
                "GET /api/v2/geometries/500/referencing-documents?cursor=abc&limit=500", new Object[]{200,
                        "{\"items\":[{\"kind\":\"biomodel\",\"documentId\":\"210\",\"name\":\"Calcium wave\",\"ownerName\":\"jdoe\","
                                + "\"savedAt\":\"2026-03-01T07:00:00-05:00\",\"applicationName\":\"3D spatial\"}],\"unreadableCount\":2}"}));
        ReferencingDocuments refs = f.listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, new KeyValue("500")));
        assertEquals(List.of("300", "210"), refs.rows().stream().map(r -> r.documentKey().toString()).toList());
        assertEquals(3, refs.unreadableCount());
        assertEquals(java.time.Instant.parse("2026-04-01T08:30:00Z"), refs.rows().get(0).savedAt().toInstant());
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void curationAndGeometriesUseTheirPaths() throws Exception {
        DocumentFamiliesV2Facade f = facade(Map.of(
                "PUT /api/v2/mathmodels/301/curation-status", new Object[]{200, "{\"state\":\"archived\"}"},
                "GET /api/v2/mathmodels/301/geometries", new Object[]{200,
                        "{\"geometries\":[{\"geometryId\":\"513\",\"geometryName\":\"g\",\"dimension\":3}]}"}));
        f.curate(new org.vcell.util.document.CurateSpec(DocumentFamiliesV2FacadeTest.mathModelInfo(new KeyValue("301")),
                org.vcell.util.document.CurateSpec.ARCHIVE));
        cbit.vcell.numericstest.ModelGeometryOPResults r = (cbit.vcell.numericstest.ModelGeometryOPResults) f.doTestSuiteOP(
                new cbit.vcell.numericstest.ModelGeometryOP(DocumentFamiliesV2FacadeTest.mathModelInfo(new KeyValue("301"))));
        assertEquals(new KeyValue("513"), r.getGeometryKey());
        assertEquals(List.of("PUT /api/v2/mathmodels/301/curation-status",
                "GET /api/v2/mathmodels/301/geometries"), requests);
    }

    @Test
    public void aVersionNameUsesItsPath() throws Exception {
        DocumentFamiliesV2Facade facade = this.facade(Map.of(
                "PUT /api/v2/biomodels/201/version-name", new Object[]{200, "{\"name\":\"Figure 3\"}"},
                "PUT /api/v2/mathmodels/301/version-name", new Object[]{200, "{}"}));
        facade.nameVersion(VersionableType.BioModelMetaData, new KeyValue("201"), "Figure 3");
        facade.nameVersion(VersionableType.MathModelMetaData, new KeyValue("301"), null);
        assertEquals(List.of("PUT /api/v2/biomodels/201/version-name {\"name\":\"Figure 3\"}",
                "PUT /api/v2/mathmodels/301/version-name {}"), this.nameRequests);
        assertEquals(List.of("readSummary 201", "readSummary 301"), this.summaries.calls);
    }

    @Test
    public void aServerErrorOrARefusedTokenIsReportedWithZeroRpcCallsAndNoCapabilitiesRequest() throws Exception {
        for (Object[] answer : List.of(
                new Object[]{500, "{\"type\":\"/api/problems/internal-error\",\"title\":\"t\",\"status\":500}"},
                new Object[]{502, "<html>bad gateway</html>"},
                new Object[]{401, "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401}"})) {
            stop();
            requests.clear();
            DocumentFamiliesV2Facade f = facade(Map.of(
                    "GET /api/v2/capabilities", answer,
                    "GET /api/v2/geometries/500/referencing-documents?limit=500", answer,
                    "GET /api/v2/mathmodels/301/geometries", answer,
                    "GET /api/v2/biomodels/201/access", answer,
                    "PUT /api/v2/mathmodels/301/curation-status", answer));
            assertThrows(Exception.class, () -> f.listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, new KeyValue("500"))));
            assertThrows(Exception.class, () -> f.doTestSuiteOP(
                    new cbit.vcell.numericstest.ModelGeometryOP(DocumentFamiliesV2FacadeTest.mathModelInfo(new KeyValue("301")))));
            assertThrows(Exception.class, () -> f.groupAddUser(VersionableType.BioModelMetaData, new KeyValue("201"), "asmith", false));
            assertThrows(Exception.class, () -> f.curate(new org.vcell.util.document.CurateSpec(
                    DocumentFamiliesV2FacadeTest.mathModelInfo(new KeyValue("301")), org.vcell.util.document.CurateSpec.ARCHIVE)));
            assertEquals(4, requests.size(), "each call once, none repeated: " + requests);
            assertTrue(requests.stream().noneMatch(r -> r.contains("capabilities")), "no capabilities request: " + requests);
        }
        assertEquals(0, summaries.calls.size(), "zero RPC calls: " + summaries.calls);
    }
}
