package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.types.events.EventWrapper;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.restclient.ApiClient;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The events switch at the wire (docs/api-v2-identity-events-design.md §5.3, EV-1), against a recording HTTP stub: a
 * signed-in session with the switch on sends <b>no {@code /api/v0/events} request</b> while no RPC waits for v0
 * events; an RPC export makes it read v0 (its backlog once, then its events) until the export completes, and then stop.
 * The control, with the switch off, reads v0 on every poll.
 */
@Tag("Fast")
public class V0EventsOnDemandHttpTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final VCSimulationDataIdentifier SIM = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1001"), OWNER), 0);

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    /** What /api/v0/events answers next (then nothing). */
    private volatile String nextEvents = "[]";
    private String previousIsHttp;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requests.add(exchange.getRequestMethod() + " " + path);
            exchange.getRequestBody().readAllBytes();
            int status = 200;
            String contentType = "application/json";
            byte[] body;
            if (path.equals("/api/v1/users/bearerToken")) {
                body = ("{\"token\":\"legacy-token\",\"creationDateSeconds\":1,\"expireDateSeconds\":2,"
                        + "\"userId\":\"owner\",\"userKey\":\"17\"}").getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/api/v0/events")) {
                body = nextEvents.getBytes(StandardCharsets.UTF_8);
                nextEvents = "[]";
            } else if (path.equals("/api/v0/rpc")) {
                contentType = "application/octet-stream";
                body = DTOModelTransformerV0.toCompressedSerialized("accepted");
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

    private RemoteProxyVCellConnectionFactory lastFactory;

    private VCellConnection signedIn(boolean eventsV2) throws Exception {
        int port = server.getAddress().getPort();
        RemoteProxyVCellConnectionFactory factory = new RemoteProxyVCellConnectionFactory("localhost", port, "/api/v0", "localhost", port);
        factory.setV0DemandForTests(new V0EventsOnDemand(() -> eventsV2, System::nanoTime));
        factory.getAuth0ConnectionUtils().auth0SignIn(true);
        Field field = VCellApiClient.class.getDeclaredField("apiClient");
        field.setAccessible(true);
        ApiClient client = (ApiClient) field.get(factory.getVCellApiClient());
        var interceptor = client.getRequestInterceptor();
        client.setRequestInterceptor(builder -> {
            interceptor.accept(builder);
            builder.header("Authorization", "Bearer auth0-token");
        });
        lastFactory = factory;
        return factory.createVCellConnection(new UserLoginInfo("owner"));
    }

    private long v0EventRequests() {
        return requests.stream().filter(r -> r.equals("GET /api/v0/events")).count();
    }

    private static String exportEvents(ExportProgressType type) {
        ExportEvent event = new ExportEvent(V0EventsOnDemandHttpTest.class, 7L, OWNER, SIM.getID(), SIM.getDataKey(), type, "CSV",
                type == ExportProgressType.EXPORT_COMPLETE ? "https://host/export/7.zip" : null, null);
        String json = new Gson().toJson(DTOModelTransformerV0.exportEventToJsonRep(event));
        EventWrapper wrapper = new EventWrapper(1, System.currentTimeMillis() + 60_000, "owner", EventWrapper.EventType.ExportEvent, json);
        return new Gson().toJson(new EventWrapper[] {wrapper});
    }

    @Test
    public void switchOnNoV0RequestUntilAnRpcExportThenUntilItCompletes() throws Exception {
        VCellConnection connection = signedIn(true);
        for (int i = 0; i < 3; i++) {
            assertEquals(0, connection.getMessageEvents().length);
        }
        assertEquals(0, v0EventRequests(), "no RPC waits: no /api/v0/events request at all; " + requests);

        connection.getDataSetController().makeRemoteFile(new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]),
                new ExportSpecs(SIM, ExportFormat.CSV, null, null, null, null, "sim", "app"));
        List<String> v0 = requests.stream().filter(r -> r.contains("/api/v0/")).toList();
        assertEquals(List.of("GET /api/v0/events", "POST /api/v0/rpc"), v0, "the backlog skipped, then the export sent");

        assertEquals(0, connection.getMessageEvents().length);
        nextEvents = exportEvents(ExportProgressType.EXPORT_COMPLETE);
        MessageEvent[] events = connection.getMessageEvents();
        assertEquals(1, events.length);
        assertEquals(ExportProgressType.EXPORT_COMPLETE, ((ExportEvent) events[0]).getEventType());
        long before = v0EventRequests();
        for (int i = 0; i < 3; i++) {
            connection.getMessageEvents();
        }
        assertEquals(before, v0EventRequests(), "completed: no more /api/v0/events requests");
    }

    @Test
    public void aSignOutForgetsTheEarlierUsersExport() throws Exception {
        VCellConnection connection = signedIn(true);
        connection.getDataSetController().makeRemoteFile(new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]),
                new ExportSpecs(SIM, ExportFormat.CSV, null, null, null, null, "sim", "app"));
        connection.getMessageEvents();
        long before = v0EventRequests();
        assertTrue(before >= 2, "waiting for the export: v0 read");
        // a sign-out: a connection with no user (the RPC sender, and its demand, are the factory's, shared)
        lastFactory.createVCellConnection(new UserLoginInfo(null));
        connection.getMessageEvents();
        connection.getMessageEvents();
        assertEquals(before, v0EventRequests(), "nothing waited for after the sign-out: no v0 request");
    }

    @Test
    public void switchOffV0IsReadOnEveryPoll() throws Exception {
        // the control: the fallback reads v0 every poll, whatever RPC is outstanding
        VCellConnection connection = signedIn(false);
        for (int i = 0; i < 3; i++) {
            connection.getMessageEvents();
        }
        assertEquals(3, v0EventRequests());
        assertTrue(requests.contains("POST /api/v1/users/bearerToken"));
    }
}
