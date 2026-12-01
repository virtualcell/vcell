package org.vcell.restq.v2.simulations;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.equalToIgnoringCase;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.xml.XMLSource;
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
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of the v2 run status reads (docs/api-v2-run-control-design.md §2.1 #2, #4, #5, #6; style §3.1): the
 * access matrix (§2.4 rows 2, 4, 5, 6), P5-1a (a run is job 0's run, also when a scan's task counters have diverged),
 * pending stops and starts, a document with several simulations, and the error cases with their problem types. Every
 * response is validated against the committed spec, tools/openapi.yaml.
 *
 * <p>Users: bob's login is linked to {@code vcellNagios} (not an admin), alice's to {@code Administrator} (in the
 * database's {@code admins}). The other owner, {@code randomUser}, has no login.
 */
@QuarkusTest
public class SimulationRunStatusResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = SimulationRunsResourceTest.RESPONSES_MATCH_THE_SPEC;

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";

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
    private SimulationJobRows rows;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, SITE);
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
        rows = new SimulationJobRows(agroalConnectionFactory);
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ callers and fixtures

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    /** Whose document, and how it is shared: bob's (vcellNagios) own private one, or randomUser's. */
    enum Sharing { OWN_PRIVATE, OTHER_PRIVATE, OTHER_SHARED_WITH_BOB, OTHER_PUBLIC }

    enum Endpoint { RUN, RUN_STATUS, BIOMODEL_STATUSES, MATHMODEL_STATUSES }

    /** A saved document version and the simulations it links, in key order. */
    record Doc(KeyValue docKey, List<KeyValue> simKeys, User owner) {
        KeyValue simKey() {
            return simKeys.get(0);
        }
    }

    private RequestSpecification as(Caller caller) throws Exception {
        return switch (caller) {
            case ANONYMOUS -> given().filter(RESPONSES_MATCH_THE_SPEC);
            case UNLINKED_LOGIN -> given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case BOB -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
            case ALICE -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private Doc bioModel(User owner, int simulations, String name) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        if (name != null) {
            model.setName(name);
        }
        for (int i = 1; i < simulations; i++) {
            model.getSimulationContext(0).copySimulation(model.getSimulations()[0]);
        }
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        return new Doc(saved.getVersion().getVersionKey(), sorted(sims), owner);
    }

    private Doc mathModel(User owner) throws Exception {
        MathModel saved = XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(owner,
                new BigString(XmlHelper.mathModelToXML(TestEndpointUtils.getTestMathModel())), null).toString()));
        KeyValue[] sims = Arrays.stream(saved.getSimulations()).map(s -> s.getVersion().getVersionKey()).toArray(KeyValue[]::new);
        return new Doc(saved.getVersion().getVersionKey(), sorted(sims), owner);
    }

    private static List<KeyValue> sorted(KeyValue[] keys) {
        return Arrays.stream(keys).sorted((a, b) -> Long.compare(Long.parseLong(a.toString()), Long.parseLong(b.toString()))).toList();
    }

    /** A document shared as the row says, with one completed run (job 0, task 16, on compute host nodeA). */
    private Doc document(Endpoint endpoint, Sharing sharing) throws Exception {
        boolean math = endpoint == Endpoint.MATHMODEL_STATUSES;
        User owner = sharing == Sharing.OWN_PRIVATE ? NAGIOS : OTHER_OWNER;
        Doc doc = math ? mathModel(owner) : bioModel(owner, 1, null);
        VersionableType type = math ? VersionableType.MathModelMetaData : VersionableType.BioModelMetaData;
        switch (sharing) {
            case OTHER_SHARED_WITH_BOB -> databaseServer().groupAddUser(owner, type, doc.docKey(), NAGIOS.getName(), false);
            case OTHER_PUBLIC -> databaseServer().groupSetPublic(owner, type, doc.docKey());
            default -> { }
        }
        rows.insert(owner, doc.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return doc;
    }

    static String run(KeyValue simKey, Object runId) {
        return "/api/v2/simulations/" + simKey + "/runs/" + runId;
    }

    static String runStatus(KeyValue simKey) {
        return "/api/v2/simulations/" + simKey + "/run-status";
    }

    static String bioModelStatuses(Object bioModelId) {
        return "/api/v2/biomodels/" + bioModelId + "/simulation-run-statuses";
    }

    static String mathModelStatuses(Object mathModelId) {
        return "/api/v2/mathmodels/" + mathModelId + "/simulation-run-statuses";
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    /** Where the first job of the response is, for each endpoint. */
    private static String firstJob(Endpoint endpoint) {
        return switch (endpoint) {
            case RUN -> "jobs[0]";
            case RUN_STATUS -> "latestRun.jobs[0]";
            case BIOMODEL_STATUSES, MATHMODEL_STATUSES -> "statuses[0].latestRun.jobs[0]";
        };
    }

    private Response get(Endpoint endpoint, Caller caller, Doc doc) throws Exception {
        return switch (endpoint) {
            case RUN -> as(caller).get(run(doc.simKey(), 1));
            case RUN_STATUS -> as(caller).get(runStatus(doc.simKey()));
            case BIOMODEL_STATUSES -> as(caller).get(bioModelStatuses(doc.docKey()));
            case MATHMODEL_STATUSES -> as(caller).get(mathModelStatuses(doc.docKey()));
        };
    }

    // ------------------------------------------------------------------ the access matrix (design §2.4 rows 2, 4, 5, 6)

    /**
     * Rows 2 (get run), 4 (run status), 5 and 6 (a document's statuses). Status follows results (style §10.4): the
     * owner, a group member of a linking document, anyone (anonymous included) for a public one, and an admin read it;
     * anyone else gets 404, as for an id that does not exist. A login with no linked account is anonymous. Compute
     * host and batch job id are shown to the owner and admins only.
     */
    static Stream<Arguments> accessMatrix() {
        return Stream.of(Endpoint.values()).flatMap(e -> Stream.of(
                Arguments.of(e, "anonymous, public", Caller.ANONYMOUS, Sharing.OTHER_PUBLIC, 200, false),
                Arguments.of(e, "anonymous, private", Caller.ANONYMOUS, Sharing.OTHER_PRIVATE, 404, false),
                Arguments.of(e, "unlinked login, public", Caller.UNLINKED_LOGIN, Sharing.OTHER_PUBLIC, 200, false),
                Arguments.of(e, "unlinked login, private", Caller.UNLINKED_LOGIN, Sharing.OTHER_PRIVATE, 404, false),
                Arguments.of(e, "owner", Caller.BOB, Sharing.OWN_PRIVATE, 200, true),
                Arguments.of(e, "group member", Caller.BOB, Sharing.OTHER_SHARED_WITH_BOB, 200, false),
                Arguments.of(e, "other user, public", Caller.BOB, Sharing.OTHER_PUBLIC, 200, false),
                Arguments.of(e, "other user, private", Caller.BOB, Sharing.OTHER_PRIVATE, 404, false),
                Arguments.of(e, "admin, not owner", Caller.ALICE, Sharing.OTHER_PRIVATE, 200, true)));
    }

    @ParameterizedTest(name = "{0} as {1} -> {4}")
    @MethodSource("accessMatrix")
    public void accessMatrix(Endpoint endpoint, String row, Caller caller, Sharing sharing, int status, boolean internalDetails) throws Exception {
        Doc doc = document(endpoint, sharing);
        Response response = get(endpoint, caller, doc);
        response.then().statusCode(status);
        if (status == 404) {
            assertProblem(response, 404, ProblemType.NOT_FOUND);
            return;
        }
        String job = firstJob(endpoint);
        response.then().contentType("application/json")
                .body(job + ".state", equalTo("completed"))
                .body(job + ".runId", equalTo("1"))
                .body(job + ".computeHost", internalDetails ? equalToIgnoringCase("nodeA") : nullValue());
    }

    /** A 404 for an id the caller cannot see is the same answer as for one that does not exist (nothing revealed). */
    @Test
    public void anUnknownIdIsTheSame404AsAnInvisibleOne() throws Exception {
        KeyValue unknown = new KeyValue("999999999");
        assertProblem(as(Caller.BOB).get(runStatus(unknown)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ANONYMOUS).get(run(unknown, 0)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ALICE).get(bioModelStatuses(unknown)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ALICE).get(mathModelStatuses(unknown)), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ run status and runs

    @Test
    public void aSimulationThatNeverRanIsNeverRanWithNoRun() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        as(Caller.BOB).get(runStatus(doc.simKey())).then().statusCode(200)
                .body("simulationId", equalTo(doc.simKey().toString()))
                .body("state", equalTo("never-ran")).body("hasData", equalTo(false))
                .body("latestRun", nullValue()).body("detail", nullValue());
        assertProblem(as(Caller.BOB).get(run(doc.simKey(), 0)), 404, ProblemType.NOT_FOUND);
    }

    @Test
    public void theStatusIsTheLatestRunsAndAnOlderRunStaysReadable() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        rows.insert(NAGIOS, doc.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        rows.insert(NAGIOS, doc.simKey(), 0, 32, SimulationJobRows.DAY2, SchedulerStatus.RUNNING, SITE, "nodeB", false);
        as(Caller.BOB).get(runStatus(doc.simKey())).then().statusCode(200)
                .body("state", equalTo("running")).body("hasData", equalTo(false))
                .body("latestRun.runId", equalTo("2")).body("latestRun.ownerId", equalTo(NAGIOS.getID().toString()))
                .body("latestRun.ownerName", equalTo(NAGIOS.getName())).body("latestRun.jobCount", equalTo(1))
                .body("latestRun.stopRequested", equalTo(false));
        as(Caller.BOB).get(run(doc.simKey(), 1)).then().statusCode(200)
                .body("runId", equalTo("1")).body("state", equalTo("completed")).body("hasData", equalTo(true))
                .body("jobs[0].taskId", equalTo("16")).body("jobs[0].computeHost", equalToIgnoringCase("nodeA")); // stored in lower case
        assertProblem(as(Caller.BOB).get(run(doc.simKey(), 3)), 404, ProblemType.NOT_FOUND);
    }

    /**
     * P5-1a: the scheduler numbers each job's tasks separately, so after a partial start a scan's jobs sit at different
     * run numbers. Run 1: jobs 0 and 1 (task 16 each). Run 2: job 0 only (task 32; job 1's insert never happened).
     * Run 3: job 0 task 48, and job 1 task 32, whose own counter says run 2. Every read reports run 3 for both jobs
     * of the latest run, with each job's own task id; run 2 has job 0 alone.
     */
    @Test
    public void aScanWhoseTaskCountersDivergedReportsJobZerosRunEverywhere() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        KeyValue sim = doc.simKey();
        rows.insert(NAGIOS, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        rows.insert(NAGIOS, sim, 1, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        rows.insert(NAGIOS, sim, 0, 32, SimulationJobRows.DAY2, SchedulerStatus.FAILED, SITE, "nodeA", false);
        rows.insert(NAGIOS, sim, 0, 48, SimulationJobRows.DAY3, SchedulerStatus.RUNNING, SITE, "nodeB", false);
        rows.insert(NAGIOS, sim, 1, 32, SimulationJobRows.DAY3, SchedulerStatus.QUEUED, SITE, null, false);

        for (Response r : List.of(as(Caller.BOB).get(runStatus(sim)), as(Caller.BOB).get(bioModelStatuses(doc.docKey())))) {
            String latest = r.jsonPath().get("statuses") != null ? "statuses[0].latestRun" : "latestRun";
            r.then().statusCode(200)
                    .body(latest + ".runId", equalTo("3")).body(latest + ".jobCount", equalTo(2))
                    .body(latest + ".jobs.runId", equalTo(List.of("3", "3")))
                    .body(latest + ".jobs.taskId", equalTo(List.of("48", "32")))
                    .body(latest + ".jobs.state", equalTo(List.of("running", "queued")));
        }
        as(Caller.BOB).get(run(sim, 3)).then().statusCode(200)
                .body("runId", equalTo("3")).body("jobs.runId", equalTo(List.of("3", "3")))
                .body("jobs.taskId", equalTo(List.of("48", "32")));
        as(Caller.BOB).get(run(sim, 2)).then().statusCode(200)
                .body("runId", equalTo("2")).body("jobCount", equalTo(1)).body("state", equalTo("failed"))
                .body("jobs.taskId", equalTo(List.of("32")));
        as(Caller.BOB).get(run(sim, 1)).then().statusCode(200)
                .body("jobs.runId", equalTo(List.of("1", "1"))).body("jobs.taskId", equalTo(List.of("16", "16")));
    }

    /**
     * Equivalence with RPC (design §5.3): for a scan with mixed job states, #4 and #5 give the aggregate state, details
     * and hasData that RPC's getSimulationStatus (sched's SimulationDatabaseDirect) gives, after mapping.
     */
    @Test
    public void theStatusEqualsRpcsForAScanWithMixedJobStates() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        KeyValue sim = doc.simKey();
        rows.insert(NAGIOS, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        rows.insert(NAGIOS, sim, 1, 16, SimulationJobRows.DAY1, SchedulerStatus.RUNNING, SITE, "nodeB", false);
        rows.insert(NAGIOS, sim, 2, 16, SimulationJobRows.DAY1, SchedulerStatus.QUEUED, SITE, null, false);
        cbit.vcell.server.SimulationStatus rpc = sched.schedDb.getSimulationStatus(sim);
        String state = org.vcell.api.mapping.simulations.SimulationStatusMapper.stateOf(rpc).value();
        assertEquals("running", state, "fixture: an end state with active jobs is running");

        Response single = as(Caller.BOB).get(runStatus(sim));
        single.then().statusCode(200);
        assertEquals(state, single.path("state"));
        assertEquals(rpc.getDetails(), single.path("detail"));
        assertEquals(rpc.getHasData(), (Boolean) single.path("hasData"));
        Response batch = as(Caller.BOB).get(bioModelStatuses(doc.docKey()));
        batch.then().statusCode(200);
        assertEquals(state, batch.path("statuses[0].state"));
        assertEquals(rpc.getDetails(), batch.path("statuses[0].detail"));
        assertEquals(rpc.getHasData(), (Boolean) batch.path("statuses[0].hasData"));
    }

    // ------------------------------------------------------------------ pending requests

    /** A start recorded by the owner (through the shared writer) and accepted by sched: the run is active (waiting). */
    private int startedRun(KeyValue simKey) throws Exception {
        SimRunRequest request = simulationRestService.recordStartRequest(simulationRestService.readSimulationRep(simKey), NAGIOS, user -> false);
        sched.processRunRequests();
        SimRunRequest accepted = adminDb.getSimRunRequest(request.id(), true);
        assertEquals(SimRunRequest.State.ACCEPTED, accepted.state(), "fixture: sched accepted the start");
        return accepted.runID();
    }

    private void writeStatus(KeyValue simKey, SchedulerStatus status) throws Exception {
        SimulationJobStatus old = sched.schedDb.getLatestSimulationJobStatus(simKey, 0);
        sched.schedDb.updateSimulationJobStatus(new SimulationJobStatus(old.getServerID(), old.getVCSimulationIdentifier(), 0, old.getSubmitDate(),
                status, old.getTaskID(), SimulationMessage.workerProgress(1.0), old.getSimulationQueueEntryStatus(), old.getSimulationExecutionStatus()));
    }

    @Test
    public void aPendingStopShowsAsStopRequestedUntilSchedCarriesItOut() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        KeyValue sim = doc.simKey();
        int run = startedRun(sim);
        as(Caller.BOB).post(SimulationRunsResourceTest.stop(sim, run)).then().statusCode(202);

        as(Caller.BOB).get(runStatus(sim)).then().statusCode(200)
                .body("state", equalTo("waiting")).body("latestRun.runId", equalTo(Integer.toString(run)))
                .body("latestRun.stopRequested", equalTo(true));
        as(Caller.ANONYMOUS).get(runStatus(sim)).then().statusCode(404);   // private: still hidden
        as(Caller.BOB).get(run(sim, run)).then().statusCode(200).body("stopRequested", equalTo(true));
        as(Caller.BOB).get(bioModelStatuses(doc.docKey())).then().statusCode(200)
                .body("statuses[0].latestRun.stopRequested", equalTo(true));

        sched.processRunRequests();
        as(Caller.BOB).get(runStatus(sim)).then().statusCode(200)
                .body("state", equalTo("stopped")).body("latestRun.stopRequested", equalTo(false));
    }

    /** A pending stop recorded on another site is still a pending stop of the run (read on every site, as v1's status). */
    @Test
    public void aPendingStopOfAnotherSiteAlsoShows() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        int run = startedRun(doc.simKey());
        adminDb.insertSimRunRequest(doc.simKey(), VCellServerID.getServerID("OTHER"), SimRunRequest.Kind.STOP, NAGIOS.getID(), run);
        as(Caller.BOB).get(runStatus(doc.simKey())).then().statusCode(200).body("latestRun.stopRequested", equalTo(true));
    }

    /**
     * A pending start has no run yet, so the status stays the latest run's (here the previous run's 'completed', with
     * its run id) and never invents a state; a client waits for the run id its request reports (design §4.2). Once
     * sched accepts the start, the status is the new run's.
     */
    @Test
    public void aPendingStartLeavesThePreviousRunsStatusUntilSchedAcceptsIt() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        KeyValue sim = doc.simKey();
        int previous = startedRun(sim);
        writeStatus(sim, SchedulerStatus.RUNNING);
        writeStatus(sim, SchedulerStatus.COMPLETED);
        String requestId = as(Caller.BOB).post(SimulationRunsResourceTest.runs(sim)).then().statusCode(202).extract().path("requestId");

        as(Caller.BOB).get(runStatus(sim)).then().statusCode(200)
                .body("state", equalTo("completed")).body("latestRun.runId", equalTo(Integer.toString(previous)))
                .body("latestRun.stopRequested", equalTo(false));

        sched.processRunRequests();
        String newRun = as(Caller.BOB).get(SimulationRunsResourceTest.request(sim, requestId)).then().statusCode(200)
                .body("state", equalTo("accepted")).extract().path("runId");
        assertTrue(Integer.parseInt(newRun) > previous);
        as(Caller.BOB).get(runStatus(sim)).then().statusCode(200)
                .body("state", equalTo("waiting")).body("latestRun.runId", equalTo(newRun));
    }

    @Test
    public void aPendingStartOfASimulationThatNeverRanIsStillNeverRan() throws Exception {
        Doc doc = bioModel(NAGIOS, 1, null);
        as(Caller.BOB).post(SimulationRunsResourceTest.runs(doc.simKey())).then().statusCode(202);
        as(Caller.BOB).get(runStatus(doc.simKey())).then().statusCode(200)
                .body("state", equalTo("never-ran")).body("latestRun", nullValue());
    }

    // ------------------------------------------------------------------ document views

    /** #5: one entry per simulation the version links, in key order, including those that never ran; nothing else. */
    @Test
    public void aBioModelsStatusesListEverySimulationItLinksIncludingThoseThatNeverRan() throws Exception {
        Doc doc = bioModel(NAGIOS, 3, null);
        assertEquals(3, doc.simKeys().size(), "fixture: three simulations");
        Doc other = bioModel(NAGIOS, 1, "AnotherTestBioModel");
        KeyValue ran = doc.simKeys().get(1);
        rows.insert(NAGIOS, ran, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        rows.insert(NAGIOS, other.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.FAILED, SITE, "nodeA", false);

        as(Caller.BOB).get(bioModelStatuses(doc.docKey())).then().statusCode(200)
                .body("statuses", hasSize(3))
                .body("statuses.simulationId", equalTo(doc.simKeys().stream().map(KeyValue::toString).toList()))
                .body("statuses.state", equalTo(List.of("never-ran", "completed", "never-ran")))
                .body("statuses[0].latestRun", nullValue())
                .body("statuses[1].hasData", equalTo(true))
                .body("statuses[1].latestRun.runId", equalTo("1"))
                .body("statuses[2].latestRun", nullValue());
    }

    /** #5 on a public model, anonymously, while one of its simulations runs: the owner-only fields stay hidden. */
    @Test
    public void anAnonymousReaderOfAPublicBioModelSeesItsStatusesWithoutHostDetails() throws Exception {
        Doc doc = bioModel(OTHER_OWNER, 2, null);
        databaseServer().groupSetPublic(OTHER_OWNER, VersionableType.BioModelMetaData, doc.docKey());
        rows.insert(OTHER_OWNER, doc.simKeys().get(0), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.RUNNING, SITE, "nodeA", false);
        as(Caller.ANONYMOUS).get(bioModelStatuses(doc.docKey())).then().statusCode(200)
                .body("statuses.state", equalTo(List.of("running", "never-ran")))
                .body("statuses[0].latestRun.ownerName", equalTo(OTHER_OWNER.getName()))
                .body("statuses[0].latestRun.jobs[0].computeHost", nullValue());
    }

    /**
     * Review of #2326, finding 3: a document deleted after its "readable" decision was cached (60 s) is 404, not 200 with
     * an empty list.
     */
    @Test
    public void aDocumentDeletedAfterItsReadableDecisionWasCachedIs404() throws Exception {
        Doc bio = bioModel(NAGIOS, 1, null);
        Doc math = mathModel(NAGIOS);
        as(Caller.BOB).get(bioModelStatuses(bio.docKey())).then().statusCode(200);   // caches the decision
        as(Caller.BOB).get(mathModelStatuses(math.docKey())).then().statusCode(200);
        try (java.sql.Connection con = agroalConnectionFactory.getConnection(new Object())) {
            con.prepareStatement("DELETE FROM vc_biomodel WHERE id = " + bio.docKey()).executeUpdate();
            con.prepareStatement("DELETE FROM vc_mathmodel WHERE id = " + math.docKey()).executeUpdate();
            con.commit();
        }
        assertProblem(as(Caller.BOB).get(bioModelStatuses(bio.docKey())), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.BOB).get(mathModelStatuses(math.docKey())), 404, ProblemType.NOT_FOUND);
    }

    /**
     * Review of #2326, finding 2: one simulation whose stored rows cannot be read (here a job row with an unknown state)
     * is left out of its document's view; the other simulations' statuses are still answered.
     */
    @Test
    public void oneSimulationsUnreadableRowsDoNotFailTheDocumentsView() throws Exception {
        Doc doc = bioModel(NAGIOS, 2, null);
        KeyValue bad = doc.simKeys().get(0);
        KeyValue good = doc.simKeys().get(1);
        rows.insert(NAGIOS, bad, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        rows.insert(NAGIOS, good, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        rows.corrupt(bad, 0, 16, "schedulerStatus = 99");
        as(Caller.BOB).get(bioModelStatuses(doc.docKey())).then().statusCode(200)
                .body("statuses", hasSize(1))
                .body("statuses[0].simulationId", equalTo(good.toString()))
                .body("statuses[0].state", equalTo("completed"));
    }

    /** #6 for a MathModel with no run yet: one never-ran entry. */
    @Test
    public void aMathModelsStatusesListItsSimulation() throws Exception {
        Doc doc = mathModel(NAGIOS);
        as(Caller.BOB).get(mathModelStatuses(doc.docKey())).then().statusCode(200)
                .body("statuses", hasSize(doc.simKeys().size()))
                .body("statuses[0].simulationId", equalTo(doc.simKey().toString()))
                .body("statuses[0].state", equalTo("never-ran"));
    }

    /** A BioModel id is not a MathModel id: each view reads only its own kind of document. */
    @Test
    public void eachDocumentViewReadsOnlyItsOwnKind() throws Exception {
        Doc bio = bioModel(NAGIOS, 1, null);
        Doc math = mathModel(NAGIOS);
        assertProblem(as(Caller.BOB).get(mathModelStatuses(bio.docKey())), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.BOB).get(bioModelStatuses(math.docKey())), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ validation (§3.1.3): status, type, code

    static Stream<Arguments> malformedIds() {
        return Stream.of(
                Arguments.of("/api/v2/simulations/abc/run-status", "simulationId"),
                Arguments.of("/api/v2/simulations/0/run-status", "simulationId"),
                Arguments.of("/api/v2/simulations/abc/runs/1", "simulationId"),
                Arguments.of("/api/v2/simulations/123/runs/-1", "runId"),
                Arguments.of("/api/v2/simulations/123/runs/x", "runId"),
                Arguments.of("/api/v2/biomodels/abc/simulation-run-statuses", "bioModelId"),
                Arguments.of("/api/v2/mathmodels/1.5/simulation-run-statuses", "mathModelId"));
    }

    /** Malformed ids are 400 invalid-id, for anonymous callers too (validation comes before access). */
    @ParameterizedTest(name = "{0} -> 400 {1}")
    @MethodSource("malformedIds")
    public void malformedIdsAreValidationFailures(String path, String field) throws Exception {
        Response response = as(Caller.ANONYMOUS).get(path);
        assertProblem(response, 400, ProblemType.VALIDATION_FAILED);
        response.then().body("errors[0].field", equalTo(field)).body("errors[0].code", equalTo(FieldError.INVALID_ID));
    }
}
