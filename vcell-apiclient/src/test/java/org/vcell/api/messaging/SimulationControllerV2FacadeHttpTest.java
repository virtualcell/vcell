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
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.server.DocumentSimulationStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The facade over the generated client ({@link SimulationRunsClient#of}) against a stub HTTP server: the paths it
 * calls (never {@code GET /api/v2/capabilities}), that a problem body reaches the facade's mapping, and that a v2
 * failure on the wire (no answer, a 5xx, a 401) is reported with zero RPC calls. The behaviour itself is tested in
 * {@link SimulationControllerV2FacadeTest}.
 */
@Tag("Fast")
public class SimulationControllerV2FacadeHttpTest {

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final SimulationControllerV2FacadeTest.FakeRpc rpc = new SimulationControllerV2FacadeTest.FakeRpc();

    /** Answers each "METHOD path" with {status, body}; anything else is 404. */
    private SimulationControllerV2Facade facade(Map<String, Object[]> answers) throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String key = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
            requests.add(key);
            exchange.getRequestBody().readAllBytes();
            Object[] answer = answers.getOrDefault(key, new Object[]{404,
                    "{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404}"});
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
        return new SimulationControllerV2Facade(rpc, SimulationRunsClient.of(apiClient), () -> OWNER, 0);
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final VCSimulationIdentifier SIM = new VCSimulationIdentifier(new KeyValue("1001"), OWNER);

    @Test
    public void startsOverV2WithoutAskingForCapabilities() throws Exception {
        SimulationControllerV2Facade f = facade(Map.of(
                "POST /api/v2/simulations/1001/runs", new Object[]{202,
                        "{\"requestId\":\"41\",\"simulationId\":\"1001\",\"dataSimulationId\":\"1001\",\"kind\":\"start\",\"state\":\"pending\"}"}));
        SimulationStatus status = f.startSimulation(SIM, 1);
        assertTrue(status.isStartRequested());
        assertEquals(List.of("POST /api/v2/simulations/1001/runs"), requests);
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aProblemBodyReachesTheMapping() throws Exception {
        SimulationControllerV2Facade f = facade(Map.of(
                "POST /api/v2/simulations/1001/runs", new Object[]{409,
                        "{\"type\":\"/api/problems/simulation-running\",\"title\":\"t\",\"status\":409,\"detail\":\"run 2 is active\"}"}));
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.startSimulation(SIM, 1));
        assertTrue(e.getMessage().contains("is running already (run 2 is active)"), e.getMessage());
    }

    @Test
    public void readsTheDocumentView() throws Exception {
        SimulationControllerV2Facade f = facade(Map.of(
                "GET /api/v2/mathmodels/6/simulation-run-statuses", new Object[]{200,
                        "{\"statuses\":[{\"simulationId\":\"1001\",\"dataSimulationId\":\"1001\",\"state\":\"never-ran\",\"hasData\":false}]}"}));
        List<DocumentSimulationStatus> statuses = f.getMathModelSimulationStatuses(new KeyValue("6"));
        assertEquals(List.of(new DocumentSimulationStatus(new KeyValue("1001"), new KeyValue("1001"), null)), statuses);
    }

    @Test
    public void aHungServerTimesOutInsteadOfHoldingThePoll() throws Exception {
        // a server that never answers the status read: the read gives up after its timeout (shortened here)
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(3_000);
            } catch (InterruptedException ignored) {
                // stopped with the server
            }
            exchange.close();
        });
        server.start();
        VCellApiClient apiClient = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        long start = System.currentTimeMillis();
        org.vcell.restclient.ApiException e = assertThrows(org.vcell.restclient.ApiException.class,
                () -> apiClient.getSimulationsApi(java.time.Duration.ofMillis(300)).getSimulationRunStatus("1001"));
        assertTrue(System.currentTimeMillis() - start < 5000, "timed out, did not wait for the server");
        assertEquals(0, e.getCode());
        assertTrue(e.getCause() instanceof java.net.http.HttpTimeoutException, String.valueOf(e.getCause()));
        assertEquals(java.time.Duration.ofSeconds(15), SimulationRunsClient.READ_TIMEOUT);
    }

    /** Every desktop call that has a v2 endpoint, made once against a server that answers each with {@code answer}. */
    private void everyCall(SimulationControllerV2Facade f) throws Exception {
        assertThrows(DataAccessException.class, () -> f.getSimulationStatus(new KeyValue("1001")));
        // the preload's batch goes on past a failed key, which comes back "status unavailable"
        assertTrue(f.getSimulationStatus(new KeyValue[]{new KeyValue("1001")})[0].isStatusUnavailable());
        assertThrows(DataAccessException.class, () -> f.getBioModelSimulationStatuses(new KeyValue("5")));
        assertThrows(DataAccessException.class, () -> f.getMathModelSimulationStatuses(new KeyValue("6")));
        assertThrows(DataAccessException.class, () -> f.getSimpleJobStatus(SimulationControllerV2FacadeTest.dialogQuery(200)));
        assertThrows(DataAccessException.class, () -> f.startSimulation(SIM, 1));
        assertThrows(DataAccessException.class, () -> f.stopSimulation(SIM));
    }

    @Test
    public void aServerErrorOrARefusedTokenIsReportedWithZeroRpcCallsAndNoCapabilitiesRequest() throws Exception {
        for (Object[] answer : List.of(
                new Object[]{500, "{\"type\":\"/api/problems/internal-error\",\"title\":\"t\",\"status\":500}"},
                new Object[]{502, "<html>bad gateway</html>"},
                new Object[]{401, "{\"type\":\"/api/problems/not-authenticated\",\"title\":\"t\",\"status\":401}"})) {
            stop();
            requests.clear();
            Map<String, Object[]> everything = new java.util.HashMap<>();
            for (String path : List.of("GET /api/v2/simulations/1001/run-status", "GET /api/v2/biomodels/5/simulation-run-statuses",
                    "GET /api/v2/mathmodels/6/simulation-run-statuses", "GET /api/v2/users/me/simulation-jobs",
                    "POST /api/v2/simulations/1001/runs", "GET /api/v2/capabilities")) {
                everything.put(path, answer);
            }
            everyCall(facade(everything));
            assertEquals(7, requests.size(), "each call once, none repeated: " + requests);
            assertTrue(requests.stream().noneMatch(r -> r.contains("capabilities")), "no capabilities request: " + requests);
        }
        assertEquals(0, rpc.calls.size(), "zero RPC calls: " + rpc.calls);
    }

    @Test
    public void noAnswerIsReportedWithZeroRpcCalls() throws Exception {
        // a server that is gone: the port is closed, so every call fails on the way (ApiException code 0)
        facade(Map.of());
        int port = server.getAddress().getPort();
        stop();
        server = null;
        VCellApiClient apiClient = new VCellApiClient("localhost", port, "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        everyCall(new SimulationControllerV2Facade(rpc, SimulationRunsClient.of(apiClient), () -> OWNER, 0));
        assertEquals(0, rpc.calls.size(), "zero RPC calls: " + rpc.calls);
    }
}
