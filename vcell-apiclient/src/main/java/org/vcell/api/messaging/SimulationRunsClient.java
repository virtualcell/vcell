package org.vcell.api.messaging;

import java.time.Duration;

import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.restclient.ApiException;

/**
 * The {@code /api/v2} calls the desktop's run-control facade makes (docs/api-v2-run-control-design.md §2.1 #1-#6,
 * #12, and D-16's capabilities), as one seam: production uses the generated client ({@link #of}); tests use a fake.
 * Every method throws the generated client's {@link ApiException}: code 0 for a transport failure or a timeout,
 * otherwise the HTTP status with the RFC 9457 problem as the response body.
 */
public interface SimulationRunsClient {

    /**
     * Read timeout of the reads (capabilities, run status, run requests, document views): the poll runs on one thread,
     * and the capability check holds the facade's decision lock, so neither may wait on a hung server for long.
     */
    Duration READ_TIMEOUT = Duration.ofSeconds(15);

    /** Read timeout of start and stop, which vcell-rest records in the database before it answers. */
    Duration ACTION_TIMEOUT = Duration.ofSeconds(30);

    /** {@code GET /api/v2/capabilities}. */
    Capabilities getCapabilities() throws ApiException;

    /** #1 {@code POST /api/v2/simulations/{simulationId}/runs}. */
    SimulationRunRequest startSimulationRun(String simulationId) throws ApiException;

    /** #12 {@code GET /api/v2/simulations/{simulationId}/run-requests/{requestId}}. */
    SimulationRunRequest getSimulationRunRequest(String simulationId, String requestId) throws ApiException;

    /** #3 {@code POST /api/v2/simulations/{simulationId}/runs/{runId}/stop}. */
    SimulationRun stopSimulationRun(String simulationId, String runId) throws ApiException;

    /** #4 {@code GET /api/v2/simulations/{simulationId}/run-status}. */
    SimulationRunStatus getSimulationRunStatus(String simulationId) throws ApiException;

    /** #5 {@code GET /api/v2/biomodels/{bioModelId}/simulation-run-statuses}. */
    SimulationRunStatuses listBioModelSimulationRunStatuses(String bioModelId) throws ApiException;

    /** #6 {@code GET /api/v2/mathmodels/{mathModelId}/simulation-run-statuses}. */
    SimulationRunStatuses listMathModelSimulationRunStatuses(String mathModelId) throws ApiException;

    /**
     * The generated client of this connection, with {@link #READ_TIMEOUT} on the reads and {@link #ACTION_TIMEOUT} on
     * start and stop. The timeouts apply to these calls only ({@link VCellApiClient#getSimulationsApi(Duration)}).
     */
    static SimulationRunsClient of(VCellApiClient apiClient) {
        return new SimulationRunsClient() {
            @Override
            public Capabilities getCapabilities() throws ApiException {
                return apiClient.getServerApi(READ_TIMEOUT).getCapabilities();
            }

            @Override
            public SimulationRunRequest startSimulationRun(String simulationId) throws ApiException {
                return apiClient.getSimulationsApi(ACTION_TIMEOUT).startSimulationRun(simulationId);
            }

            @Override
            public SimulationRunRequest getSimulationRunRequest(String simulationId, String requestId) throws ApiException {
                return apiClient.getSimulationsApi(READ_TIMEOUT).getSimulationRunRequest(simulationId, requestId);
            }

            @Override
            public SimulationRun stopSimulationRun(String simulationId, String runId) throws ApiException {
                return apiClient.getSimulationsApi(ACTION_TIMEOUT).stopSimulationRun(simulationId, runId);
            }

            @Override
            public SimulationRunStatus getSimulationRunStatus(String simulationId) throws ApiException {
                return apiClient.getSimulationsApi(READ_TIMEOUT).getSimulationRunStatus(simulationId);
            }

            @Override
            public SimulationRunStatuses listBioModelSimulationRunStatuses(String bioModelId) throws ApiException {
                return apiClient.getSimulationsApi(READ_TIMEOUT).listBioModelSimulationRunStatuses(bioModelId);
            }

            @Override
            public SimulationRunStatuses listMathModelSimulationRunStatuses(String mathModelId) throws ApiException {
                return apiClient.getSimulationsApi(READ_TIMEOUT).listMathModelSimulationRunStatuses(mathModelId);
            }
        };
    }
}
