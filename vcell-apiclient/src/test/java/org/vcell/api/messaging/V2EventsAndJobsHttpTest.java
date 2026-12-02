package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;

/**
 * The v2 event feed and the jobs dialog's query over the generated client ({@link SimulationRunsClient#of}) against a
 * stub HTTP server: the requests on the wire (paths and query strings) and that the JSON the server writes reaches the
 * mapping, the polymorphic events and the {@code 410} problem's {@code cursor} included. Behaviour is tested in
 * {@link V2EventFeedTest} and {@link SimulationControllerV2FacadeTest}.
 */
@Tag("Fast")
public class V2EventsAndJobsHttpTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final String CAPABILITIES = "{\"serverVersion\":\"v\",\"areas\":[\"core\"],\"featureGroups\":[\"simulations.runs\"]}";
    private static final String NOT_FOUND = "{\"type\":\"/api/problems/not-found\",\"title\":\"Not found\",\"status\":404}";

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final Map<String, Deque<Object[]>> answers = new HashMap<>();

    private void answer(String methodAndPath, int status, String body) {
        answers.computeIfAbsent(methodAndPath, k -> new ArrayDeque<>()).add(new Object[]{status, body});
    }

    private SimulationRunsClient client() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String key = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            requests.add(key + (query == null ? "" : "?" + query));
            exchange.getRequestBody().readAllBytes();
            Deque<Object[]> queued = answers.get(key);
            Object[] answer = queued == null || queued.isEmpty() ? new Object[]{404, NOT_FOUND}
                    : queued.size() > 1 ? queued.removeFirst() : queued.peekFirst();
            int status = (Integer) answer[0];
            byte[] bytes = ((String) answer[1]).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", status < 400 ? "application/json" : "application/problem+json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            exchange.close();
        });
        server.start();
        VCellApiClient apiClient = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        return SimulationRunsClient.of(apiClient);
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static final String JOB_EVENT = "{\"type\":\"simulation-job\",\"eventId\":\"101\",\"occurredAt\":\"2026-12-01T15:00:00Z\","
            + "\"job\":{\"simulationId\":\"1001\",\"runId\":\"2\",\"jobIndex\":0,\"taskId\":\"32\",\"state\":\"running\","
            + "\"message\":\"running\",\"progress\":0.5,\"submittedAt\":\"2026-12-01T14:59:00Z\",\"startedAt\":\"2026-12-01T14:59:30Z\","
            + "\"updatedAt\":\"2026-12-01T15:00:00Z\",\"hasData\":true,\"site\":\"REL\"}}";
    private static final String ANNOUNCEMENT_EVENT = "{\"type\":\"announcement\",\"eventId\":\"102\",\"occurredAt\":\"2026-12-01T15:00:01Z\","
            + "\"message\":\"maintenance at noon\"}";
    private static final String FUTURE_EVENT = "{\"type\":\"data-job\",\"eventId\":\"103\",\"occurredAt\":\"2026-12-01T15:00:02Z\",\"anything\":1}";

    @Test
    public void theFeedStartsAtTheHeadFollowsTheCursorAndResyncsOnAnExpiredOne() throws Exception {
        answer("GET /api/v2/users/me/events", 200, "{\"items\":[],\"nextCursor\":\"head\",\"hasMore\":false}");
        answer("GET /api/v2/users/me/events", 200, "{\"items\":[" + JOB_EVENT + "," + FUTURE_EVENT + "],\"nextCursor\":\"c2\",\"hasMore\":true}");
        answer("GET /api/v2/users/me/events", 200, "{\"items\":[" + ANNOUNCEMENT_EVENT + "],\"nextCursor\":\"c3\",\"hasMore\":false}");
        answer("GET /api/v2/users/me/events", 410, "{\"type\":\"/api/problems/cursor-expired\",\"title\":\"Gone\",\"status\":410,"
                + "\"cursor\":\"h9\"}");
        answer("GET /api/v2/users/me/events", 200, "{\"items\":[],\"nextCursor\":\"h10\",\"hasMore\":false}");
        SimulationRunsClient v2 = client();
        V2EventFeed feed = new V2EventFeed();
        List<Object> received = new ArrayList<>();
        V2EventFeed.Listener listener = new V2EventFeed.Listener() {
            @Override
            public void eventReceived(MessageEvent event) {
                received.add(event);
            }

            @Override
            public void resync() {
                received.add("resync");
            }
        };

        feed.poll(v2, OWNER, listener);   // head
        feed.poll(v2, OWNER, listener);   // two pages
        feed.poll(v2, OWNER, listener);   // 410, then from the problem's cursor

        assertEquals(List.of(
                "GET /api/v2/users/me/events?limit=500",
                "GET /api/v2/announcement",
                "GET /api/v2/users/me/events?after=head&limit=500",
                "GET /api/v2/users/me/events?after=c2&limit=500",
                "GET /api/v2/users/me/events?after=c3&limit=500",
                "GET /api/v2/announcement",
                "GET /api/v2/users/me/events?after=h9&limit=500"), requests);
        assertEquals(3, received.size(), "the job event, the announcement and the resync; the unknown type is dropped");
        SimulationJobStatusEvent job = (SimulationJobStatusEvent) received.get(0);
        assertEquals(new KeyValue("1001"), job.getVCSimulationIdentifier().getSimulationKey());
        assertTrue(job.getJobStatus().getSchedulerStatus().isRunning());
        assertEquals(32, job.getJobStatus().getTaskID());
        assertEquals(0.5, job.getProgress());
        assertEquals("maintenance at noon", ((VCellMessageEvent) received.get(1)).getMessageData().getData());
        assertEquals("resync", received.get(2));
        assertEquals("h10", feed.cursor());
    }

    /**
     * Round 8, fix 1: a server that answers {@code 410} to every cursor (replicas with different cursor keys) resyncs
     * the desktop at most once per interval, not on every poll; between resyncs the feed keeps continuing from the
     * problem's head cursor.
     */
    @Test
    public void aServerThatAnswers410EveryTimeResyncsAtMostOncePerInterval() throws Exception {
        answer("GET /api/v2/users/me/events", 200, "{\"items\":[],\"nextCursor\":\"head\",\"hasMore\":false}");
        answer("GET /api/v2/users/me/events", 410, "{\"type\":\"/api/problems/cursor-expired\",\"title\":\"Gone\",\"status\":410,"
                + "\"cursor\":\"h9\"}");   // the last answer repeats: every later request is answered 410
        SimulationRunsClient v2 = client();
        long[] nanos = {0};
        V2EventFeed feed = new V2EventFeed(Duration.ofSeconds(60), () -> nanos[0]);
        List<String> resyncs = new ArrayList<>();
        V2EventFeed.Listener listener = new V2EventFeed.Listener() {
            @Override
            public void eventReceived(MessageEvent event) {
            }

            @Override
            public void resync() {
                resyncs.add("at " + Duration.ofNanos(nanos[0]).toSeconds() + " s");
            }
        };

        feed.poll(v2, OWNER, listener);   // head
        for (int second = 0; second <= 130; second += 5) {   // a poll every 5 s
            nanos[0] = Duration.ofSeconds(second).toNanos();
            assertThrows(ApiException.class, () -> feed.poll(v2, OWNER, listener),
                    "the second 410 in one poll fails the poll, as before");
            assertEquals("h9", feed.cursor());
        }

        assertEquals(List.of("at 0 s", "at 60 s", "at 120 s"), resyncs, "one per minute, not one per poll");
        long eventRequests = requests.stream().filter(r -> r.startsWith("GET /api/v2/users/me/events")).count();
        assertEquals(1 + 27 * 2, eventRequests, "each poll asks at most twice: its cursor, then the head cursor");
    }

    @Test
    public void theJobsDialogsQueryOnTheWire() throws Exception {
        answer("GET /api/v2/capabilities", 200, CAPABILITIES);
        answer("GET /api/v2/users/me/simulation-jobs", 200, "{\"items\":[{\"simulationId\":\"1001\",\"simulationName\":\"sim1\","
                + "\"runId\":\"2\",\"jobIndex\":0,\"taskId\":\"32\",\"state\":\"running\",\"message\":\"running\","
                + "\"solver\":\"Combined Stiff Solver (IDA/CVODE)\",\"submittedAt\":\"2026-12-01T14:59:00Z\",\"hasData\":false,"
                + "\"site\":\"REL\",\"document\":{\"bioModelId\":\"5\",\"bioModelName\":\"model\",\"applicationName\":\"app\"}}],"
                + "\"nextCursor\":\"k2\"}");
        answer("GET /api/v2/users/me/simulation-jobs", 200, "{\"items\":[]}");
        SimulationControllerV2Facade facade = new SimulationControllerV2Facade(new SimulationControllerV2FacadeTest.FakeRpc(),
                client(), () -> OWNER, () -> null, 0);
        SimpleJobStatusQuerySpec spec = SimulationControllerV2FacadeTest.dialogQuery(200);
        spec.submitLowMS = null;
        spec.submitHighMS = null;

        SimpleJobStatus[] rows = facade.getSimpleJobStatus(spec);

        assertEquals(1, rows.length);
        assertEquals("sim1", rows[0].simulationMetadata.simname);
        assertEquals("Combined Stiff Solver (IDA/CVODE)",
                rows[0].simulationMetadata.solverTaskDesc.getSolverDescription().getDisplayLabel());
        assertEquals(List.of(
                "GET /api/v2/capabilities",
                "GET /api/v2/users/me/simulation-jobs?limit=200&state=WAITING&state=QUEUED&state=DISPATCHED&state=RUNNING",
                "GET /api/v2/users/me/simulation-jobs?cursor=k2&limit=199&state=WAITING&state=QUEUED&state=DISPATCHED&state=RUNNING"),
                requests, "the server reads state values in any case (SimulationJobQueryMapper.stateOf)");
    }
}
