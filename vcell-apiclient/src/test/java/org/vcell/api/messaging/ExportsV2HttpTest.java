package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.restclient.ApiClient;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.UserLoginInfo;

import cbit.image.DisplayPreferences;
import cbit.rmi.event.ExportEvent;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.FormatSpecificSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.MovieSpecs;
import cbit.vcell.export.server.TimeSpecs;
import cbit.vcell.export.server.VariableSpecs;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.simdata.OutputContext;

/**
 * Exports over v2 through a signed-in connection, as the desktop makes them (exports design §6), the events switch on
 * (EV-1): with the exports switch on an export is X1, with no RPC and no {@code /api/v0} request at all; off, it is
 * RPC D17 (and v0 is read for its events). The download streams X3 through the session's client.
 */
@Tag("Fast")
public class ExportsV2HttpTest {

    private static final byte[] FILE = "PK\u0003\u0004 an exported file".getBytes(StandardCharsets.ISO_8859_1);

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final Map<String, String> headers = new ConcurrentHashMap<>();
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    private String previousIsHttp;

    @TempDir
    Path tmp;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String request = exchange.getRequestMethod() + " " + path;
            requests.add(request);
            exchange.getRequestHeaders().forEach((name, values) -> headers.put(request + " " + name.toLowerCase(), values.get(0)));
            bodies.put(request, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            int status = 200;
            String contentType = "application/json";
            byte[] body;
            if (path.equals("/api/v1/users/bearerToken")) {
                body = ("{\"token\":\"legacy-token\",\"creationDateSeconds\":1,\"expireDateSeconds\":2,"
                        + "\"userId\":\"owner\",\"userKey\":\"17\"}").getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v0/events")) {
                body = "[]".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v0/rpc")) {
                contentType = "application/octet-stream";
                body = DTOModelTransformerV0.toCompressedSerialized("accepted");
            } else if (path.matches("/api/v2/data/exports/(ucd|gif|jpeg|animated-gif|quicktime)")) {
                status = 202;
                body = ("{\"exportJobId\":\"42\",\"simulationId\":\"1001\",\"jobIndex\":0,\"format\":\""
                        + path.substring(path.lastIndexOf('/') + 1) + "\","
                        + "\"state\":\"assembling\",\"createdAt\":\"2026-12-11T10:00:00Z\",\"updatedAt\":\"2026-12-11T10:00:00Z\"}")
                        .getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v2/data/exports/42")) {
                body = ("{\"exportJobId\":\"42\",\"simulationId\":\"1001\",\"jobIndex\":0,\"dataId\":\"SimID_1001_0_\",\"format\":\"ucd\","
                        + "\"state\":\"completed\",\"createdAt\":\"2026-12-11T10:00:00Z\",\"updatedAt\":\"2026-12-11T10:01:00Z\","
                        + "\"file\":{\"fileName\":\"SimID_1001_0_.zip\",\"bytes\":" + FILE.length + ",\"mediaType\":\"application/zip\","
                        + "\"location\":\"/api/v2/data/exports/42/file/SimID_1001_0_.zip\"}}").getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v2/data/exports/42/file/SimID_1001_0_.zip")) {
                contentType = "application/zip";
                body = FILE;
            } else {
                status = 404;
                contentType = "application/problem+json";
                body = "{\"type\":\"/api/problems/not-found\",\"title\":\"Not found\",\"status\":404}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
            exchange.close();
        });
        server.start();
        previousIsHttp = System.getProperty(PropertyLoader.isHTTP);
        System.setProperty(PropertyLoader.isHTTP, "true");
    }

    @AfterEach
    public void stop() {
        server.stop(0);
        if (previousIsHttp == null) {
            System.clearProperty(PropertyLoader.isHTTP);
        } else {
            System.setProperty(PropertyLoader.isHTTP, previousIsHttp);
        }
    }

    private VCellConnection signedIn() throws Exception {
        int port = server.getAddress().getPort();
        RemoteProxyVCellConnectionFactory factory = new RemoteProxyVCellConnectionFactory("localhost", port, "/api/v0", "localhost", port);
        factory.setV0DemandForTests(new V0EventsOnDemand(() -> true, System::nanoTime));   // the events switch on
        factory.getAuth0ConnectionUtils().auth0SignIn(true);
        Field field = VCellApiClient.class.getDeclaredField("apiClient");
        field.setAccessible(true);
        ApiClient client = (ApiClient) field.get(factory.getVCellApiClient());
        var interceptor = client.getRequestInterceptor();
        client.setRequestInterceptor(builder -> {
            interceptor.accept(builder);
            builder.header("Authorization", "Bearer auth0-token");
        });
        return factory.createVCellConnection(new UserLoginInfo("owner"));
    }

    private static ExportsV2Facade exports(VCellConnection connection, boolean on) throws Exception {
        ExportsV2Facade exports = ((LocalDataSetControllerMessaging) connection.getDataSetController()).exportsV2();
        exports.enabledForTests(() -> on);
        return exports;
    }

    private List<String> v0() {
        return requests.stream().filter(r -> r.contains("/api/v0/")).toList();
    }

    @Test
    public void switchOnAnExportIsX1WithNoRpcAndNoV0Request() throws Exception {
        VCellConnection connection = signedIn();
        exports(connection, true);
        ExportEvent started = connection.getDataSetController().makeRemoteFile(new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]),
                ExportsV2FacadeTest.ucd(ExportsV2FacadeTest.SIM, "Ca"));
        assertEquals(42L, started.getJobID());
        assertEquals(ExportProgressType.EXPORT_START, started.getEventType());
        for (int i = 0; i < 3; i++) {
            connection.getMessageEvents();
        }
        assertTrue(requests.contains("POST /api/v2/data/exports/ucd"), requests.toString());
        assertEquals(List.of(), v0(), "no RPC, and no /api/v0/events read for it: " + requests);
        assertFalse(headers.getOrDefault("POST /api/v2/data/exports/ucd idempotency-key", "").isBlank());
        assertEquals("Bearer auth0-token", headers.get("POST /api/v2/data/exports/ucd authorization"));
    }

    /** An image or animation export as the desktop builds it, with its display masks (RPC's {@code domainValid}). */
    static ExportSpecs image(ExportFormat format) {
        java.util.BitSet mask = new java.util.BitSet();
        mask.set(0, 3);
        DisplayPreferences[] displays = {new DisplayPreferences(
                new DisplayPreferences("BlueRed", new org.vcell.util.Range(0, 1), null, false, false), mask)};
        FormatSpecificSpecs specs = switch (format) {
            case GIF -> new ImageSpecs(displays, format, ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT,
                    ExportEnums.MirroringMethod.NO_MIRRORING, 0.0, 0, 1, 1, 1, 0, 1.0f, false, 0);
            case FORMAT_JPEG -> new ImageSpecs(displays, format, ExportEnums.CompressionFormats.COMPRESSED_JPEG_DEFAULT,
                    ExportEnums.MirroringMethod.NO_MIRRORING, 0.0, 0, 1, 1, 1, 0, 0.8f, false, 0);
            case ANIMATED_GIF -> new ImageSpecs(displays, format, ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT,
                    ExportEnums.MirroringMethod.NO_MIRRORING, 1000.0, 0, 1, 1, 1, 0, 1.0f, false, 0);
            case QUICKTIME -> new MovieSpecs(1000.0, false, displays, ExportFormat.FORMAT_JPEG,
                    ExportEnums.MirroringMethod.NO_MIRRORING, 1, 1, 1, 0, FormatSpecificSpecs.CODEC_JPEG, 0.8f, false, 0);
            default -> throw new IllegalArgumentException(format.toString());
        };
        return new ExportSpecs(ExportsV2FacadeTest.SIM, format,
                new VariableSpecs(new String[] {"Ca"}, ExportEnums.VariableMode.VARIABLE_MULTI),
                new TimeSpecs(0, 1, new double[] {0.0, 1.0}, ExportEnums.TimeMode.TIME_RANGE),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE), specs, "sim one", "app one",
                ExportsV2FacadeTest.LABELS);
    }

    /**
     * Images and animations go to X1 with the switch on, with no RPC and no {@code /api/v0} request; the request carries
     * no display mask (the export pod computes it, design §4.2).
     */
    @ParameterizedTest
    @EnumSource(value = ExportFormat.class, names = {"GIF", "FORMAT_JPEG", "ANIMATED_GIF", "QUICKTIME"})
    public void switchOnAnImageOrAnimationIsX1WithNoRpc(ExportFormat format) throws Exception {
        VCellConnection connection = signedIn();
        exports(connection, true);
        String path = org.vcell.api.mapping.exports.ExportFormats.path(format);
        ExportEvent started = connection.getDataSetController().makeRemoteFile(
                new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]), image(format));
        assertEquals(42L, started.getJobID());
        for (int i = 0; i < 3; i++) {
            connection.getMessageEvents();
        }
        assertTrue(requests.contains("POST /api/v2/data/exports/" + path), requests.toString());
        assertEquals(List.of(), v0(), "no RPC, and no /api/v0/events read for it: " + requests);
        String body = bodies.get("POST /api/v2/data/exports/" + path);
        assertTrue(body.contains("\"displays\""), body);
        assertFalse(body.toLowerCase().contains("domain"), "no mask on the wire: " + body);
    }

    /** The negative control: the switch off, an image export is RPC D17. */
    @ParameterizedTest
    @EnumSource(value = ExportFormat.class, names = {"GIF", "FORMAT_JPEG", "ANIMATED_GIF", "QUICKTIME"})
    public void switchOffAnImageOrAnimationIsRpc(ExportFormat format) throws Exception {
        VCellConnection connection = signedIn();
        exports(connection, false);
        connection.getDataSetController().makeRemoteFile(new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]), image(format));
        assertTrue(v0().contains("POST /api/v0/rpc"), requests.toString());
        assertTrue(requests.stream().noneMatch(r -> r.startsWith("POST /api/v2/data/exports/")), requests.toString());
    }

    /** The negative control: the switch off, the same export is RPC D17, and v0 is read for its events. */
    @Test
    public void switchOffTheExportIsRpc() throws Exception {
        VCellConnection connection = signedIn();
        exports(connection, false);
        connection.getDataSetController().makeRemoteFile(new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]),
                ExportsV2FacadeTest.ucd(ExportsV2FacadeTest.SIM, "Ca"));
        assertTrue(v0().contains("POST /api/v0/rpc"), requests.toString());
        assertFalse(requests.contains("POST /api/v2/data/exports/ucd"));
    }

    @Test
    public void theDownloadStreamsThroughTheSessionToItsOwnOriginOnly() throws Exception {
        VCellConnection connection = signedIn();
        ExportsV2Facade exports = exports(connection, true);
        int port = server.getAddress().getPort();
        String location = "http://localhost:" + port + "/api/v2/data/exports/42/file/SimID_1001_0_.zip";
        assertTrue(exports.downloads(location));
        Path target = tmp.resolve("download");
        assertEquals(FILE.length, exports.download(location, target, () -> false));
        assertArrayEquals(FILE, Files.readAllBytes(target));
        assertEquals("Bearer auth0-token", headers.get("GET /api/v2/data/exports/42/file/SimID_1001_0_.zip authorization"));

        int before = requests.size();
        for (String elsewhere : List.of(
                "http://127.0.0.1:" + port + "/api/v2/data/exports/42/file/SimID_1001_0_.zip",   // another host name
                "http://localhost:" + (port + 1) + "/api/v2/data/exports/42/file/SimID_1001_0_.zip",
                "https://localhost:" + port + "/api/v2/data/exports/42/file/SimID_1001_0_.zip",
                "http://localhost:" + port + "/export/SimID_1001_0_.zip",                          // an RPC export's
                "http://localhost:" + port + "/api/v2/data/exports/42/file/SimID_1001_0_.zip?x=1")) {
            assertFalse(exports.downloads(elsewhere), elsewhere);
            assertThrows(DataAccessException.class, () -> exports.download(elsewhere, tmp.resolve("no"), () -> false), elsewhere);
        }
        assertEquals(before, requests.size(), "the session's credentials go nowhere else");
        assertFalse(Files.exists(tmp.resolve("no")));
    }

    /** A completion found by X2 (the feed silent): X2's location is a path; the download must still work. */
    @Test
    public void aCompletionReadFromX2IsDownloadable() throws Exception {
        VCellConnection connection = signedIn();
        ExportsV2Facade exports = exports(connection, true);
        connection.getDataSetController().makeRemoteFile(new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]),
                ExportsV2FacadeTest.ucd(ExportsV2FacadeTest.SIM, "Ca"));
        List<cbit.rmi.event.MessageEvent> found = exports.polled(List.of(), true, ExportsV2FacadeTest.OWNER);
        assertEquals(1, found.size(), requests.toString());
        ExportEvent done = (ExportEvent) found.get(0);
        assertEquals(ExportProgressType.EXPORT_COMPLETE, done.getEventType());
        assertTrue(exports.downloads(done.getLocation()), done.getLocation());
        Path target = tmp.resolve("from-x2");
        exports.download(done.getLocation(), target, () -> false);
        assertArrayEquals(FILE, Files.readAllBytes(target));
    }

    @Test
    public void aCancelledDownloadLeavesNoFile() throws Exception {
        VCellConnection connection = signedIn();
        ExportsV2Facade exports = exports(connection, true);
        String location = "http://localhost:" + server.getAddress().getPort() + "/api/v2/data/exports/42/file/SimID_1001_0_.zip";
        Path target = tmp.resolve("cancelled");
        DataAccessException e = assertThrows(DataAccessException.class, () -> exports.download(location, target, () -> true));
        assertEquals("Download cancelled", e.getMessage());
        assertFalse(Files.exists(target));
    }
}
