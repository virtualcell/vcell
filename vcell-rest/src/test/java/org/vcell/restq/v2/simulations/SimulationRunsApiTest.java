package org.vcell.restq.v2.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.RunRequestKind;
import org.vcell.api.dto.simulations.RunRequestState;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.dto.simulations.SimulationState;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.SimulationsApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.apiclient.SchedStandIn;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.document.KeyValue;

/**
 * Run control through the generated Java client (docs/api-style-guide.md §3.1.1), which works directly on the
 * vcell-api-dto records (§2.2): start, read the request until sched accepts it, stop the run it created.
 */
@QuarkusTest
public class SimulationRunsApiTest {

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
    }

    @AfterAll
    public static void restoreConfig() {
        if (previousServerID != null) PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
        VCMongoMessage.enabled = previousMongoEnabled;
    }

    @BeforeEach
    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    private SimulationsApi bob() throws ApiException {
        ApiClient bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(bob);
        return new SimulationsApi(bob);
    }

    private KeyValue savedSimulation() throws Exception {
        BioModel saved = bioModelRestService.save(TestEndpointUtils.vcellNagiosUser,
                XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), null, null);
        return bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), TestEndpointUtils.vcellNagiosUser).getSimKeyList()[0];
    }

    @Test
    public void startReadTheRequestThenStopTheRunItCreated() throws Exception {
        SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);
        SimulationsApi api = bob();
        String simulationId = savedSimulation().toString();

        ApiResponse<SimulationRunRequest> started = api.startSimulationRunWithHttpInfo(simulationId);
        assertEquals(202, started.getStatusCode());
        SimulationRunRequest request = started.getData();
        assertEquals(RunRequestKind.START, request.kind());
        assertEquals(RunRequestState.PENDING, request.state());
        assertNotNull(request.requestedAt());
        assertTrue(started.getHeaders().get("location").get(0).endsWith("/run-requests/" + request.requestId()));

        sched.processRunRequests();
        SimulationRunRequest accepted = api.getSimulationRunRequest(simulationId, request.requestId());
        assertEquals(RunRequestState.ACCEPTED, accepted.state());
        assertNotNull(accepted.runId());
        assertNull(accepted.problem());
        assertNotNull(accepted.processedAt());

        ApiResponse<SimulationRun> stopped = api.stopSimulationRunWithHttpInfo(simulationId, accepted.runId());
        assertEquals(202, stopped.getStatusCode());
        assertEquals(accepted.runId(), stopped.getData().runId());
        assertEquals(SimulationState.WAITING, stopped.getData().state());
        assertTrue(stopped.getData().stopRequested());

        sched.processRunRequests();
        ApiResponse<SimulationRun> again = api.stopSimulationRunWithHttpInfo(simulationId, accepted.runId());
        assertEquals(200, again.getStatusCode(), "the run has ended");
        assertEquals(SimulationState.STOPPED, again.getData().state());
    }

    /**
     * Step 5b: the status reads through the generated client (#2, #4, #5, #6): never ran, then the run sched started,
     * read by the owner, and the public document's statuses read without signing in.
     */
    @Test
    public void readARunsStatusTheRunAndTheDocumentsStatusesThroughTheClient() throws Exception {
        SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);
        SimulationsApi api = bob();
        BioModel saved = bioModelRestService.save(TestEndpointUtils.vcellNagiosUser,
                XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), null, null);
        String bioModelId = saved.getVersion().getVersionKey().toString();
        String simulationId = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(),
                TestEndpointUtils.vcellNagiosUser).getSimKeyList()[0].toString();

        SimulationRunStatus neverRan = api.getSimulationRunStatus(simulationId);
        assertEquals(SimulationState.NEVER_RAN, neverRan.state());
        assertNull(neverRan.latestRun());

        String requestId = api.startSimulationRun(simulationId).requestId();
        sched.processRunRequests();
        String runId = api.getSimulationRunRequest(simulationId, requestId).runId();

        SimulationRunStatus status = api.getSimulationRunStatus(simulationId);
        assertEquals(SimulationState.WAITING, status.state());
        assertEquals(runId, status.latestRun().runId());
        assertEquals(TestEndpointUtils.vcellNagiosUser.getName(), status.latestRun().ownerName());
        SimulationRun run = api.getSimulationRun(simulationId, runId);
        assertEquals(status.latestRun(), run);

        SimulationRunStatuses statuses = api.listBioModelSimulationRunStatuses(bioModelId);
        assertEquals(List.of(status), statuses.statuses());

        new cbit.vcell.modeldb.DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory())
                .groupSetPublic(TestEndpointUtils.vcellNagiosUser, org.vcell.util.document.VersionableType.BioModelMetaData,
                        saved.getVersion().getVersionKey());
        SimulationsApi anonymous = new SimulationsApi(TestEndpointUtils.createUnAuthenticatedAPIClient(testPort));
        SimulationRunStatuses seenAnonymously = anonymous.listBioModelSimulationRunStatuses(bioModelId);
        assertEquals(SimulationState.WAITING, seenAnonymously.statuses().get(0).state());
        assertEquals(runId, seenAnonymously.statuses().get(0).latestRun().runId());
    }

    /** A refusal arrives as ApiException whose body parses into the Problem record (§9). */
    @Test
    public void aSecondStartIsAProblemTheClientCanRead() throws Exception {
        SimulationsApi api = bob();
        String simulationId = savedSimulation().toString();
        api.startSimulationRun(simulationId);
        ApiException e = assertThrows(ApiException.class, () -> api.startSimulationRun(simulationId));
        assertEquals(409, e.getCode());
        Problem problem = new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
        assertEquals(ProblemType.SIMULATION_RUNNING, ProblemType.fromType(problem.type()));
    }
}
