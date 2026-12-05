package org.vcell.restq.v2.simulations;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.xml.XmlHelper;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.apiclient.SchedStandIn;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of v2 run control (docs/api-v2-run-control-design.md §2.1 #1, #3, #12; style §3.1): the access
 * matrix (§2.4 rows 1, 3, 12), the error cases with their problem types, and the full path through the real
 * {@code RunRequestProcessor} of sched ({@link SchedStandIn}). Every response is validated against the committed
 * spec, tools/openapi.yaml.
 *
 * <p>Users: bob's login is linked to {@code vcellNagios} (not an admin), alice's to {@code Administrator} (in the
 * database's {@code admins}). The other owner, {@code randomUser}, has no login.
 */
@QuarkusTest
public class SimulationRunsResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    @Inject
    SimulationRestService simulationRestService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private AdminDBTopLevel adminDb;
    private SchedStandIn sched;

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

    /** Also before: a mapping or model left by another test class would change what these see. */
    @BeforeEach
    public void setup() throws Exception {
        cleanup();
        adminDb = new AdminDBTopLevel(agroalConnectionFactory);
        sched = new SchedStandIn(agroalConnectionFactory);
    }

    @AfterEach
    public void cleanup() throws Exception {
        simulationRestService.setRaceHookForTesting(null);
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ callers and fixtures

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, OWNER, GROUP_MEMBER, OTHER_USER_PUBLIC, OTHER_USER_PRIVATE, ADMIN }

    private RequestSpecification bob() throws Exception {
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        return given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
    }

    private RequestSpecification alice() throws Exception {
        TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
        return given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
    }

    private RequestSpecification as(Caller caller) throws Exception {
        return switch (caller) {
            case ANONYMOUS -> given().filter(RESPONSES_MATCH_THE_SPEC);
            case UNLINKED_LOGIN -> given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case OWNER, GROUP_MEMBER, OTHER_USER_PUBLIC, OTHER_USER_PRIVATE -> bob();
            case ADMIN -> alice();
        };
    }

    /** The simulation the caller acts on: bob's own for OWNER and ADMIN; randomUser's, shared as the row says, for the others. */
    private KeyValue simulationFor(Caller caller) throws Exception {
        return switch (caller) {
            case ANONYMOUS, UNLINKED_LOGIN, OWNER, ADMIN -> save(NAGIOS).getSimKeyList()[0];
            case GROUP_MEMBER -> {
                BioModelRep rep = save(OTHER_OWNER);
                databaseServer().groupAddUser(OTHER_OWNER, VersionableType.BioModelMetaData, rep.getBmKey(), NAGIOS.getName(), false);
                yield rep.getSimKeyList()[0];
            }
            case OTHER_USER_PUBLIC -> {
                BioModelRep rep = save(OTHER_OWNER);
                databaseServer().groupSetPublic(OTHER_OWNER, VersionableType.BioModelMetaData, rep.getBmKey());
                yield rep.getSimKeyList()[0];
            }
            case OTHER_USER_PRIVATE -> save(OTHER_OWNER).getSimKeyList()[0];
        };
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private BioModelRep save(User owner) throws Exception {
        return save(owner, null);
    }

    private BioModelRep save(User owner, String newName) throws Exception {
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), newName, null);
        return bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner);
    }

    /** A start recorded by the owner (through the shared writer) and accepted by sched: the run is active (waiting). */
    private SimRunRequest startedRun(KeyValue simKey, User owner) throws Exception {
        SimRunRequest request = simulationRestService.recordStartRequest(simulationRestService.readSimulationRep(simKey), owner, user -> false);
        sched.processRunRequests();
        SimRunRequest accepted = adminDb.getSimRunRequest(request.id(), true);
        assertEquals(SimRunRequest.State.ACCEPTED, accepted.state(), "fixture: sched accepted the start");
        return accepted;
    }

    private void writeStatus(KeyValue simKey, SchedulerStatus status) throws Exception {
        SimulationJobStatus old = sched.schedDb.getLatestSimulationJobStatus(simKey, 0);
        sched.schedDb.updateSimulationJobStatus(new SimulationJobStatus(old.getServerID(), old.getVCSimulationIdentifier(), 0, old.getSubmitDate(),
                status, old.getTaskID(), SimulationMessage.workerProgress(1.0), old.getSimulationQueueEntryStatus(), old.getSimulationExecutionStatus()));
    }

    /** A run started and completed through sched; returns its run id. */
    private int completedRun(KeyValue simKey, User owner) throws Exception {
        SimRunRequest accepted = startedRun(simKey, owner);
        writeStatus(simKey, SchedulerStatus.RUNNING);
        writeStatus(simKey, SchedulerStatus.COMPLETED);
        return accepted.runID();
    }

    private int jobZerosRun(KeyValue simKey) throws Exception {
        return sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID() >> 4;
    }

    static String runs(KeyValue simKey) {
        return "/api/v2/simulations/" + simKey + "/runs";
    }

    static String stop(KeyValue simKey, int run) {
        return runs(simKey) + "/" + run + "/stop";
    }

    static String request(KeyValue simKey, Object requestId) {
        return "/api/v2/simulations/" + simKey + "/run-requests/" + requestId;
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    // ------------------------------------------------------------------ the access matrix (design §2.4 rows 1, 3, 12)

    /**
     * Rows 1 (start), 3 (stop) and 12 (read a request). Group members of a document linking the simulation and
     * other users of a public one can read its results (AccessPolicy.canReadResults, style §10.4), so they get 403
     * forbidden; a user who cannot see it gets 404, as for a simulation that does not exist. An admin may read any
     * request (§2.7).
     */
    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of("start", Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of("start", Caller.UNLINKED_LOGIN, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of("start", Caller.OWNER, 202, null),
                Arguments.of("start", Caller.GROUP_MEMBER, 403, ProblemType.FORBIDDEN),
                Arguments.of("start", Caller.OTHER_USER_PUBLIC, 403, ProblemType.FORBIDDEN),
                Arguments.of("start", Caller.OTHER_USER_PRIVATE, 404, ProblemType.NOT_FOUND),
                Arguments.of("start", Caller.ADMIN, 403, ProblemType.FORBIDDEN),
                Arguments.of("stop", Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of("stop", Caller.UNLINKED_LOGIN, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of("stop", Caller.OWNER, 202, null),
                Arguments.of("stop", Caller.GROUP_MEMBER, 403, ProblemType.FORBIDDEN),
                Arguments.of("stop", Caller.OTHER_USER_PUBLIC, 403, ProblemType.FORBIDDEN),
                Arguments.of("stop", Caller.OTHER_USER_PRIVATE, 404, ProblemType.NOT_FOUND),
                Arguments.of("stop", Caller.ADMIN, 202, null),
                Arguments.of("request", Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of("request", Caller.UNLINKED_LOGIN, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of("request", Caller.OWNER, 200, null),
                Arguments.of("request", Caller.GROUP_MEMBER, 403, ProblemType.FORBIDDEN),
                Arguments.of("request", Caller.OTHER_USER_PUBLIC, 403, ProblemType.FORBIDDEN),
                Arguments.of("request", Caller.OTHER_USER_PRIVATE, 404, ProblemType.NOT_FOUND),
                Arguments.of("request", Caller.ADMIN, 200, null));
    }

    @ParameterizedTest(name = "{0} as {1} -> {2}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String endpoint, Caller caller, int status, ProblemType problem) throws Exception {
        KeyValue simKey = simulationFor(caller);
        User owner = simulationRestService.readSimulationRep(simKey).getOwner();
        Response response = switch (endpoint) {
            case "start" -> as(caller).post(runs(simKey));
            case "stop" -> {
                int run = startedRun(simKey, owner).runID();
                yield as(caller).post(stop(simKey, run));
            }
            default -> {
                SimRunRequest started = startedRun(simKey, owner);
                yield as(caller).get(request(simKey, started.id()));
            }
        };
        response.then().statusCode(status);
        if (problem != null) {
            assertProblem(response, status, problem);
        }
        if (status >= 400 && !endpoint.equals("request")) {
            assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty(), "a refused call records nothing");
        }
    }

    // ------------------------------------------------------------------ start, the full path through sched

    @Test
    public void aStartIsAPendingRequestWithItsLocationThenAcceptedWithJobZerosRun() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        Response started = bob().post(runs(simKey));
        started.then().statusCode(202).contentType("application/json")
                .body("simulationId", equalTo(simKey.toString())).body("kind", equalTo("start"))
                .body("state", equalTo("pending")).body("runId", nullValue()).body("problem", nullValue())
                .body("processedAt", nullValue());
        String requestId = started.path("requestId");
        String location = started.getHeader("Location");
        assertNotNull(location);
        assertTrue(location.endsWith(request(simKey, requestId)), location);

        SimRunRequest stored = adminDb.getSimRunRequest(new KeyValue(requestId), true);
        assertEquals(NAGIOS.getID(), stored.requesterKey(), "the requester is the caller");
        assertEquals(NAGIOS.getID(), stored.ownerKey(), "the owner, from the database");
        assertNull(sched.schedDb.getLatestSimulationJobStatus(simKey, 0), "vcell-rest writes no job row");

        bob().get(request(simKey, requestId)).then().statusCode(200).body("state", equalTo("pending"));
        sched.processRunRequests();
        bob().get(request(simKey, requestId)).then().statusCode(200)
                .body("state", equalTo("accepted"))
                .body("runId", equalTo(Integer.toString(jobZerosRun(simKey))))
                .body("problem", nullValue());
    }

    @Test
    public void aSecondStartWhileOneIsPendingIsSimulationRunningAndRecordsNothing() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        bob().post(runs(simKey)).then().statusCode(202);
        assertProblem(bob().post(runs(simKey)), 409, ProblemType.SIMULATION_RUNNING);
        assertEquals(1, adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).size());
    }

    @Test
    public void aStartWhileARunIsActiveIsSimulationRunning() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        startedRun(simKey, NAGIOS);
        assertProblem(bob().post(runs(simKey)), 409, ProblemType.SIMULATION_RUNNING);
        assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty());
    }

    @Test
    public void aStartOverThePerScanLimitIsTooManyJobsForANonAdminButNotForAnAdminOwner() throws Exception {
        KeyValue nagiosSim = save(NAGIOS).getSimKeyList()[0];
        KeyValue adminSim = save(TestEndpointUtils.administratorUser).getSimKeyList()[0];
        String previous = PropertyLoader.getProperty(PropertyLoader.maxJobsPerScan, null);
        PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, "0"); // the test model has one job
        try {
            assertProblem(bob().post(runs(nagiosSim)), 409, ProblemType.TOO_MANY_JOBS);
            assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(nagiosSim, true).isEmpty(), "no request row");
            alice().post(runs(adminSim)).then().statusCode(202);
        } finally {
            PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, previous != null ? previous : "100");
        }
    }

    /** A start sched rejects after it was recorded is read back as rejected, with its problem. */
    @Test
    public void aStartTheSchedulerRejectsReadsRejectedWithItsProblem() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        String requestId = bob().post(runs(simKey)).then().statusCode(202).extract().path("requestId");
        String previous = PropertyLoader.getProperty(PropertyLoader.maxJobsPerScan, null);
        PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, "0"); // lowered after the request was recorded
        try {
            sched.processRunRequests();
        } finally {
            PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, previous != null ? previous : "100");
        }
        bob().get(request(simKey, requestId)).then().statusCode(200).body("state", equalTo("rejected"))
                .body("runId", nullValue())
                .body("problem.type", equalTo(ProblemType.TOO_MANY_JOBS.type()))
                .body("problem.status", equalTo(409));
    }

    @Test
    public void aStartOfAnUnknownSimulationIs404() throws Exception {
        assertProblem(bob().post(runs(new KeyValue("999999999"))), 404, ProblemType.NOT_FOUND);
    }

    /** The simulation is deleted between the lookup and the insert (prod's cleanup sweep, proposal §3.5): 404, not 500. */
    @Test
    public void aStartWhoseSimulationIsDeletedAfterTheLookupIs404() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        RequestSpecification bob = bob();
        simulationRestService.setRaceHookForTesting(point -> {
            if (point == SimulationRestService.RacePoint.START_BEFORE_INSERT) {
                try {
                    TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
        assertProblem(bob.post(runs(simKey)), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ stop

    @Test
    public void aStopOfAnActiveRunIs202ThenSchedStopsItWithOneKill() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = startedRun(simKey, NAGIOS).runID();

        bob().post(stop(simKey, run)).then().statusCode(202)
                .body("runId", equalTo(Integer.toString(run))).body("state", equalTo("waiting"))
                .body("stopRequested", equalTo(true)).body("ownerName", equalTo(NAGIOS.getName()))
                .body("jobCount", equalTo(1)).body("jobs[0].jobIndex", equalTo(0));
        List<SimRunRequest> pending = adminDb.getPendingSimRunRequestsOfSimulation(simKey, true);
        assertEquals(1, pending.size());
        assertEquals(SimRunRequest.Kind.STOP, pending.get(0).kind());
        assertEquals(run, pending.get(0).runID());

        bob().post(stop(simKey, run)).then().statusCode(202);
        assertEquals(1, adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).size(), "a repeated stop while one is pending records no second");

        sched.processRunRequests();
        assertEquals(SchedulerStatus.STOPPED, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus());
        assertEquals(List.of(), sched.killJobsCalls, "the stop succeeded: no broad kill (#2442)");
        assertEquals(List.of(List.of(sched.jobNameOfLatestTask(simKey, 0))), sched.killJobsNamedCalls,
                "one precise kill of the stopped task");

        bob().post(stop(simKey, run)).then().statusCode(200).body("state", equalTo("stopped"));
    }

    /** An admin may stop another user's run; the request records the admin, and sched stops it as the owner. */
    @Test
    public void anAdminStopsAnotherUsersRun() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = startedRun(simKey, NAGIOS).runID();
        alice().post(stop(simKey, run)).then().statusCode(202);
        SimRunRequest stopRequest = adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).get(0);
        assertEquals(TestEndpointUtils.administratorUser.getID(), stopRequest.requesterKey());
        assertEquals(NAGIOS.getID(), stopRequest.ownerKey());
        sched.processRunRequests();
        assertEquals(SchedulerStatus.STOPPED, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus());
    }

    /** A stop of an ended latest run is 200; a stop is still recorded so sched clears stray processes, as v1 and RPC do. */
    @Test
    public void aStopOfAnEndedRunIs200AndStillClearsStrayProcesses() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = completedRun(simKey, NAGIOS);
        bob().post(stop(simKey, run)).then().statusCode(200).body("state", equalTo("completed"));
        sched.processRunRequests();
        assertEquals(SchedulerStatus.COMPLETED, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus(), "untouched");
        assertEquals(List.of("_" + simKey + "_"), sched.killJobsCalls, "one site-filtered kill");
    }

    /** An older run has ended; stopping it records nothing and must not touch the newer run. */
    @Test
    public void aStopOfAnOlderRunIs200AndLeavesTheNewerRunAlone() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int older = completedRun(simKey, NAGIOS);
        int newer = startedRun(simKey, NAGIOS).runID();
        assertTrue(newer > older);

        bob().post(stop(simKey, older)).then().statusCode(200)
                .body("runId", equalTo(Integer.toString(older))).body("state", equalTo("completed"))
                .body("stopRequested", equalTo(false));
        assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty(), "nothing recorded");
        assertEquals(SchedulerStatus.WAITING, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus());
    }

    @Test
    public void aStopWhileAStartIsPendingCancelsTheStartAndItNeverRuns() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = completedRun(simKey, NAGIOS);
        int completedTask = sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID();
        String requestId = bob().post(runs(simKey)).then().statusCode(202).extract().path("requestId");

        bob().post(stop(simKey, run)).then().statusCode(200);
        bob().get(request(simKey, requestId)).then().statusCode(200)
                .body("state", equalTo("cancelled")).body("problem", nullValue()).body("runId", nullValue());

        sched.processRunRequests();
        assertEquals(completedTask, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID(), "the start never ran");
    }

    @Test
    public void aStopOfARunThatDoesNotExistIs404() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        assertProblem(bob().post(stop(simKey, 0)), 404, ProblemType.NOT_FOUND);   // never ran
        int run = startedRun(simKey, NAGIOS).runID();
        assertProblem(bob().post(stop(simKey, run + 1)), 404, ProblemType.NOT_FOUND);
        assertProblem(bob().post(stop(new KeyValue("999999999"), 0)), 404, ProblemType.NOT_FOUND);
        assertEquals(0, adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).size());
    }

    /** Sched's stop only touches this site's rows, and a kill must never reach another site's solver (#2290, F). */
    @Test
    public void aStopOfAnotherSitesRunIsWrongSiteAndRecordsNothing() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = startedRun(simKey, NAGIOS).runID();
        try (Connection con = agroalConnectionFactory.getConnection(new Object())) {
            con.prepareStatement("UPDATE vc_simulationjob SET serverID = 'OTHER' WHERE simRef = " + simKey).executeUpdate();
            con.commit();
        }
        assertProblem(bob().post(stop(simKey, run)), 409, ProblemType.WRONG_SITE);
        assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty());
    }


    /**
     * Review of #2316, finding 1: sched accepts a pending start just before the stop tries to cancel it. The cancel
     * loses, and the start has made a newer run; the stop must stop that run (as v1 does), not record a stop of the
     * named, ended run, which sched would treat as an older-run no-op while the new run proceeds. Fails if the runs
     * are read before the cancel.
     */
    @Test
    public void aStartAcceptedJustBeforeTheStopCouldCancelItIsStoppedInstead() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int named = completedRun(simKey, NAGIOS);
        String requestId = bob().post(runs(simKey)).then().statusCode(202).extract().path("requestId");
        RequestSpecification bob = bob();
        simulationRestService.setRaceHookForTesting(point -> {
            if (point == SimulationRestService.RacePoint.STOP_BEFORE_CANCEL) {
                assertEquals(1, sched.processRunRequests(), "sched accepts the start before the cancel");
            }
        });

        bob.post(stop(simKey, named)).then().statusCode(200).body("runId", equalTo(Integer.toString(named)));
        simulationRestService.setRaceHookForTesting(null);
        SimRunRequest start = adminDb.getSimRunRequest(new KeyValue(requestId), true);
        assertEquals(SimRunRequest.State.ACCEPTED, start.state(), "the cancel lost");
        int newer = start.runID();
        assertTrue(newer > named);
        List<SimRunRequest> pending = adminDb.getPendingSimRunRequestsOfSimulation(simKey, true);
        assertEquals(1, pending.size(), pending.toString());
        assertEquals(SimRunRequest.Kind.STOP, pending.get(0).kind());
        assertEquals(newer, pending.get(0).runID(), "the stop targets the run the start made");

        sched.processRunRequests();
        assertEquals(newer, jobZerosRun(simKey));
        assertEquals(SchedulerStatus.STOPPED, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus());
    }

    /**
     * #2321 (review round 4): as above, but another caller's stop of the new run is recorded, and decided by sched,
     * between sched's accept and the stop's re-read, so the accepted start is no longer the simulation's newest request.
     * The stop must still see that the new run was made by a start it could not cancel, and record a stop of it; it
     * answered 200 for the named run and recorded nothing when it looked only at the newest request.
     */
    @Test
    public void aStartAcceptedJustBeforeTheCancelIsStoppedEvenAfterAnotherStopWasRecorded() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int named = completedRun(simKey, NAGIOS);
        String requestId = bob().post(runs(simKey)).then().statusCode(202).extract().path("requestId");
        RequestSpecification bob = bob();
        simulationRestService.setRaceHookForTesting(point -> {
            if (point == SimulationRestService.RacePoint.STOP_BEFORE_CANCEL) {
                try {
                    assertEquals(1, sched.processRunRequests(), "sched accepts the start before the cancel");
                    int newer = adminDb.getSimRunRequest(new KeyValue(requestId), true).runID();
                    simulationRestService.recordStopRequest(simKey, TestEndpointUtils.administratorUser, newer);
                    assertEquals(1, sched.processRunRequests(), "sched decides the other caller's stop");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });

        bob.post(stop(simKey, named)).then().statusCode(200).body("runId", equalTo(Integer.toString(named)));
        simulationRestService.setRaceHookForTesting(null);
        SimRunRequest start = adminDb.getSimRunRequest(new KeyValue(requestId), true);
        assertEquals(SimRunRequest.State.ACCEPTED, start.state(), "the cancel lost");
        int newer = start.runID();
        assertTrue(newer > named);
        List<SimRunRequest> pending = adminDb.getPendingSimRunRequestsOfSimulation(simKey, true);
        assertEquals(1, pending.size(), "this stop recorded a stop of the new run: " + pending);
        assertEquals(SimRunRequest.Kind.STOP, pending.get(0).kind());
        assertEquals(newer, pending.get(0).runID(), "the stop targets the run the start made");
        assertEquals(NAGIOS.getID(), pending.get(0).requesterKey());
    }

    /**
     * Review of #2316, finding 2: a pending stop recorded for another site (which that site's sched rejects as
     * wrong-site) must not suppress this site's stop.
     */
    @Test
    public void aPendingStopOfAnotherSiteDoesNotSuppressThisSitesStop() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = startedRun(simKey, NAGIOS).runID();
        adminDb.insertSimRunRequest(simKey, VCellServerID.getServerID("OTHER"), SimRunRequest.Kind.STOP, NAGIOS.getID(), run);

        bob().post(stop(simKey, run)).then().statusCode(202);
        List<SimRunRequest> pending = adminDb.getPendingSimRunRequestsOfSimulation(simKey, true);
        assertEquals(1, pending.stream().filter(r -> r.serverID().equals(VCellServerID.getSystemServerID())).count(), pending.toString());
        sched.processRunRequests();
        assertEquals(SchedulerStatus.STOPPED, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus());
    }

    /**
     * Review of #2316, finding 3: when the latest run belongs to another site, a stop still cancels this site's
     * pending start, then answers wrong-site and records no stop.
     */
    @Test
    public void aStopOfAnotherSitesRunStillCancelsAPendingStart() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = completedRun(simKey, NAGIOS);
        String requestId = bob().post(runs(simKey)).then().statusCode(202).extract().path("requestId");
        try (Connection con = agroalConnectionFactory.getConnection(new Object())) {
            con.prepareStatement("UPDATE vc_simulationjob SET serverID = 'OTHER' WHERE simRef = " + simKey).executeUpdate();
            con.commit();
        }
        assertProblem(bob().post(stop(simKey, run)), 409, ProblemType.WRONG_SITE);
        bob().get(request(simKey, requestId)).then().statusCode(200).body("state", equalTo("cancelled"));
        assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty(), "no stop recorded");
    }

    /**
     * Review round 4, finding 2: the simulation is deleted after the first read and before the re-read that follows
     * the cancel (its job rows cascade with it). The re-read finds no run: 404, not a 500 from unboxing a null run.
     */
    @Test
    public void aStopWhoseSimulationIsDeletedMidRequestIs404() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int run = startedRun(simKey, NAGIOS).runID();
        RequestSpecification bob = bob();
        simulationRestService.setRaceHookForTesting(point -> {
            if (point == SimulationRestService.RacePoint.STOP_BEFORE_CANCEL) {
                try {
                    TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
        assertProblem(bob.post(stop(simKey, run)), 404, ProblemType.NOT_FOUND);
    }

    /**
     * Review round 4, finding 2: only the named run's rows disappear mid-request (an older run is left), so the re-read
     * finds the run's members empty: 404, not a 500 from taking the first of no members.
     */
    @Test
    public void aStopWhoseRunsRowsAreRemovedMidRequestIs404() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        int older = completedRun(simKey, NAGIOS);
        int run = startedRun(simKey, NAGIOS).runID();
        assertTrue(run > older);
        RequestSpecification bob = bob();
        simulationRestService.setRaceHookForTesting(point -> {
            if (point == SimulationRestService.RacePoint.STOP_BEFORE_CANCEL) {
                try (Connection con = agroalConnectionFactory.getConnection(new Object())) {
                    con.prepareStatement("DELETE FROM vc_simulationjob WHERE simRef = " + simKey
                            + " AND taskID >= " + (run << 4)).executeUpdate();
                    con.commit();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
        assertProblem(bob.post(stop(simKey, run)), 404, ProblemType.NOT_FOUND);
        assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty(), "no stop recorded");
    }

    // ------------------------------------------------------------------ run requests

    @Test
    public void aRequestOfAnotherSimulationOrAnUnknownRequestIs404() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        KeyValue otherSim = save(NAGIOS, "AnotherTestBioModel").getSimKeyList()[0];
        String requestId = bob().post(runs(simKey)).then().statusCode(202).extract().path("requestId");
        assertProblem(bob().get(request(otherSim, requestId)), 404, ProblemType.NOT_FOUND);
        assertProblem(bob().get(request(simKey, "999999999")), 404, ProblemType.NOT_FOUND);
    }

    /**
     * Review of #2316, finding 6: a stored request of a kind or state this server does not know (a newer writer's)
     * is answered with 'unknown' values, not a 500 (style §2.2 rule 1).
     */
    @Test
    public void aStoredRequestOfAKindOrStateThisServerDoesNotKnowReadsUnknown() throws Exception {
        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        String requestId = bob().post(runs(simKey)).then().statusCode(202).extract().path("requestId");
        try (Connection con = agroalConnectionFactory.getConnection(new Object())) {
            con.prepareStatement("UPDATE vc_simrunrequest SET kind = 'RESTART', state = 'LATER' WHERE id = " + requestId).executeUpdate();
            con.commit();
        }
        bob().get(request(simKey, requestId)).then().statusCode(200)
                .body("kind", equalTo("unknown")).body("state", equalTo("unknown")).body("problem", nullValue());
    }

    // ------------------------------------------------------------------ validation (§3.1.3): status, type, code

    @Test
    public void malformedIdsAreValidationFailures() throws Exception {
        RequestSpecification bob = bob();
        Response badSim = bob.post("/api/v2/simulations/abc/runs");
        assertProblem(badSim, 400, ProblemType.VALIDATION_FAILED);
        badSim.then().body("errors[0].field", equalTo("simulationId")).body("errors[0].code", equalTo(FieldError.INVALID_ID));

        KeyValue simKey = save(NAGIOS).getSimKeyList()[0];
        Response badRun = bob().post(runs(simKey) + "/-1/stop");
        assertProblem(badRun, 400, ProblemType.VALIDATION_FAILED);
        badRun.then().body("errors[0].field", equalTo("runId"));

        Response badRequest = bob().get(request(simKey, "x1"));
        assertProblem(badRequest, 400, ProblemType.VALIDATION_FAILED);
        badRequest.then().body("errors[0].field", equalTo("requestId"));
    }
}
