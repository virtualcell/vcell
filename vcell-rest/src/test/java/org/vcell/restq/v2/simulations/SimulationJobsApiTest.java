package org.vcell.restq.v2.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.dto.simulations.SimulationJobSummary;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.AdminApi;
import org.vcell.restclient.api.SimulationsApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * The job queries through the generated Java client (docs/api-style-guide.md §3.1.1), which returns the
 * vcell-api-dto records themselves ({@link SimulationJobPage}, {@link SimulationJobSummary}): paging with the cursor,
 * the enum and date-time filters as the client writes them, and problems arriving as {@link ApiException}.
 */
@QuarkusTest
public class SimulationJobsApiTest {

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    SimulationJobRows rows;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void createJobs() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        SimulationJobRows.clear(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory).create();
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        SimulationJobRows.clear(agroalConnectionFactory);
    }

    private ApiClient alice() throws ApiException {
        ApiClient client = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice);
        TestEndpointUtils.mapApiClientToNagios(client);
        return client;
    }

    private ApiClient bobTheAdministrator() throws ApiException {
        ApiClient client = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToAdmin(client);
        return client;
    }

    @Test
    public void aUserPagesThroughTheirJobsWithTheCursor() throws ApiException {
        SimulationsApi api = new SimulationsApi(alice());
        List<SimulationJobSummary> all = new ArrayList<>();
        String cursor = null;
        do {
            SimulationJobPage page = api.listMySimulationJobs(cursor, null, 2, null, null, null, null);
            all.addAll(page.items());
            cursor = page.nextCursor();
        } while (cursor != null);
        assertEquals(5, all.size());
        assertEquals(List.of("48/2", "48/1", "48/0", "32/0", "16/0"),
                all.stream().map(j -> j.taskId() + "/" + j.jobIndex()).toList());
        SimulationJobSummary newest = all.get(0);
        assertEquals(rows.nagiosSim.toString(), newest.simulationId());
        assertEquals(JobState.WAITING, newest.state());
        assertEquals("3", newest.runId());
        assertEquals(rows.nagiosBioModelName, newest.document().bioModelName());
        assertNotNull(newest.submittedAt());
        assertNull(newest.ownerName());
    }

    @Test
    public void enumAndDateFiltersWorkAsTheClientWritesThem() throws ApiException {
        SimulationsApi api = new SimulationsApi(alice());
        // the client writes JobState as its constant name (RUNNING), and a date-time in ISO form with its offset
        SimulationJobPage running = api.listMySimulationJobs(null, null, null, null,
                List.of(JobState.RUNNING, JobState.QUEUED), null, null);
        assertEquals(List.of(JobState.QUEUED, JobState.RUNNING), running.items().stream().map(SimulationJobSummary::state).toList());
        OffsetDateTime day2 = OffsetDateTime.parse(SimulationJobRows.rfc3339(SimulationJobRows.DAY2));
        SimulationJobPage onDay2 = api.listMySimulationJobs(null, true, null, null, null, day2, day2);
        assertEquals(List.of("32/0"), onDay2.items().stream().map(j -> j.taskId() + "/" + j.jobIndex()).toList());
    }

    @Test
    public void anAdministratorListsEveryUsersJobs() throws ApiException {
        AdminApi api = new AdminApi(bobTheAdministrator());
        SimulationJobPage page = api.listSimulationJobs(null, null, null, null, null, null, null, null, null, null, null);
        assertEquals(7, page.items().size());
        assertNull(page.nextCursor());
        SimulationJobPage randomUsers = api.listSimulationJobs(null, null, null, null, null, null, null, null, null, null,
                TestEndpointUtils.randomUser.getID().toString());
        assertEquals(1, randomUsers.items().size());
        assertEquals("randomUser", randomUsers.items().get(0).ownerName());
        assertEquals(rows.randomMathModelName, randomUsers.items().get(0).document().mathModelName());
    }

    @Test
    public void aNonAdministratorGetsAForbiddenProblem() throws Exception {
        AdminApi api = new AdminApi(alice());
        ApiException e = assertThrows(ApiException.class,
                () -> api.listSimulationJobs(null, null, null, null, null, null, null, null, null, null, null));
        assertEquals(403, e.getCode());
        Problem problem = new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
        assertEquals(ProblemType.FORBIDDEN, ProblemType.fromType(problem.type()));
    }

    @Test
    public void anAnonymousCallerGetsANotAuthenticatedProblem() throws Exception {
        SimulationsApi anonymous = new SimulationsApi(TestEndpointUtils.createUnAuthenticatedAPIClient(testPort));
        ApiException e = assertThrows(ApiException.class, () -> anonymous.listMySimulationJobs(null, null, null, null, null, null, null));
        assertEquals(401, e.getCode());
        Problem problem = new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
        assertEquals(ProblemType.NOT_AUTHENTICATED, ProblemType.fromType(problem.type()));
    }

    @Test
    public void aBadLimitGetsAValidationProblemNamingIt() throws Exception {
        SimulationsApi api = new SimulationsApi(alice());
        ApiException e = assertThrows(ApiException.class, () -> api.listMySimulationJobs(null, null, 0, null, null, null, null));
        assertEquals(400, e.getCode());
        Problem problem = new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
        assertEquals(ProblemType.VALIDATION_FAILED, ProblemType.fromType(problem.type()));
        assertEquals("limit", problem.errors().get(0).field());
    }
}
