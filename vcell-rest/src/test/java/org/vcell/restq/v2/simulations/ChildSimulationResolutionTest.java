package org.vcell.restq.v2.simulations;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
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
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.Simulations.SimulationStatusPersistentRecord.Status;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.apiclient.SchedStandIn;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.errors.exceptions.ConflictWebException;
import org.vcell.restq.activemq.ExportRequestListenerMQ;
import org.vcell.restq.handlers.ExportResource;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.Exports.ExportService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;
import org.vcell.util.document.VersionableType;

/**
 * Child simulations ({@code vc_simulation.parentSimRef}) resolved on the server (docs/api-v2-run-control-design.md §2.9).
 * A start is always recorded on the simulation's own key (running a child makes it independent, as on the desktop). A
 * child that was never started (no job row, no request on its own key) shows, stops and exports its same-owner parent's
 * runs, through v1 and v2; once started it uses its own key. Responses carry the key that holds the results
 * ({@code dataSimulationId}). A cross-owner parent and a missing parent row are not followed. Access is decided on the
 * simulation named, never on the parent.
 *
 * <p>Fixtures are saved documents whose simulation rows are then given a {@code parentSimRef} directly (the save path sets
 * it only for a math-equivalent re-save of a simulation with data, which these tests need not rebuild). Every response is
 * validated against the committed spec, tools/openapi.yaml.
 *
 * <p>Users: bob's login is linked to {@code vcellNagios} (not an admin); {@code randomUser} has no login.
 */
@QuarkusTest
public class ChildSimulationResolutionTest {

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

    @Inject
    ExportService exportService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private AdminDBTopLevel adminDb;
    private SchedStandIn sched;
    private SimulationJobRows rows;
    private int families;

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

    // ------------------------------------------------------------------ fixtures

    /** A saved document version and the simulation it links. */
    record Doc(KeyValue docKey, KeyValue simKey, User owner, BioModel model) {
    }

    /** A parent and a child linked by separate documents; {@code child.simKey}'s parentSimRef is {@code parent.simKey}. */
    record Family(Doc parent, Doc child) {
        KeyValue p() {
            return parent.simKey();
        }

        KeyValue c() {
            return child.simKey();
        }
    }

    private RequestSpecification asBob() throws Exception {
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        return given().filter(SimulationRunsResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
    }

    private RequestSpecification asAnonymous() {
        return given().filter(SimulationRunsResourceTest.RESPONSES_MATCH_THE_SPEC);
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private Doc bioModel(User owner, String name) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName(name);
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        assertEquals(1, sims.length, "fixture: one simulation");
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner, saved);
    }

    private Doc mathModel(User owner, String name) throws Exception {
        MathModel model = TestEndpointUtils.getTestMathModel();
        model.setName(name);
        MathModel saved = XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(owner,
                new BigString(XmlHelper.mathModelToXML(model)), null).toString()));
        KeyValue[] sims = Arrays.stream(saved.getSimulations()).map(s -> s.getVersion().getVersionKey()).toArray(KeyValue[]::new);
        assertEquals(1, sims.length, "fixture: one simulation");
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner, null);
    }

    /** Points {@code child}'s parentSimRef at {@code parent}, as a math-equivalent re-save does. */
    private void setParent(KeyValue child, KeyValue parent) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement("UPDATE vc_simulation SET parentSimRef = ? WHERE id = ?")) {
            ps.setLong(1, Long.parseLong(parent.toString()));
            ps.setLong(2, Long.parseLong(child.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        }
    }

    /**
     * Points {@code child}'s parentSimRef at a key no simulation has. The foreign key forbids it, so it is written with
     * PostgreSQL's foreign-key triggers off for this session (old data the constraint never checked would look the same).
     */
    private void setMissingParent(KeyValue child, long missing) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object())) {
            try (Statement stmt = con.createStatement()) {
                stmt.execute("SET session_replication_role = replica");
                stmt.executeUpdate("UPDATE vc_simulation SET parentSimRef = " + missing + " WHERE id = " + child);
                stmt.execute("SET session_replication_role = DEFAULT");
            }
            con.commit();
        }
    }

    /** A parent and a child, each in its own BioModel, the owners as given; the parent has one completed run. */
    private Family family(User parentOwner, User childOwner) throws Exception {
        int n = ++families;   // document names are unique per owner
        Doc parent = bioModel(parentOwner, "ParentModel" + n);
        Doc child = bioModel(childOwner, "ChildModel" + n);
        setParent(child.simKey(), parent.simKey());
        rows.insert(parentOwner, parent.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return new Family(parent, child);
    }

    private static String runStatus(KeyValue simKey) {
        return SimulationRunStatusResourceTest.runStatus(simKey);
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE).body("type", equalTo(type.type()));
    }

    private List<SimRunRequest> pending(KeyValue simKey) throws Exception {
        return adminDb.getPendingSimRunRequestsOfSimulation(simKey, true);
    }

    // ------------------------------------------------------------------ start: always the simulation's own key

    /**
     * A v2 start of a child records the START on the child's own key, never on its parent's, whose job rows and requests
     * are untouched; right after it, status shows the child's own pending run (#4 never-ran with dataSimulationId the
     * child; v1 START_REQUESTED), not the parent's completed run. #12 reads the request through the child.
     */
    @Test
    public void aV2StartOfAChildIsRecordedOnTheChildAndLeavesTheParentUntouched() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        String c = f.c().toString();
        int parentRows = simulationRestService.readAllJobTasks(f.p()).length;

        Response started = asBob().post(SimulationRunsResourceTest.runs(f.c()));
        started.then().statusCode(202)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(c)).body("state", equalTo("pending"))
                .header("Location", endsWith("/api/v2/simulations/" + c + "/run-requests/" + started.path("requestId")));
        String requestId = started.path("requestId");
        assertEquals(1, pending(f.c()).size(), "the start is recorded on the child's own key");
        assertParentUntouched(f, parentRows);

        // right after the start: the child's own (pending) run, not the parent's completed one
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("dataSimulationId", equalTo(c)).body("state", equalTo("never-ran"));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].dataSimulationId", equalTo(c)).body("statuses[0].state", equalTo("never-ran"));
        assertEquals(Status.START_REQUESTED, v1Status(f));
        asBob().get(SimulationRunsResourceTest.request(f.c(), requestId)).then().statusCode(200)
                .body("state", equalTo("pending")).body("dataSimulationId", equalTo(c));

        sched.processRunRequests();
        assertParentUntouched(f, parentRows);
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("dataSimulationId", equalTo(c)).body("state", equalTo("waiting")).body("latestRun.runId", equalTo("0"))
                .body("latestRun.jobs[0].simulationId", equalTo(c));
    }

    /** A v1 start of a child records on the child's own key and leaves the parent untouched; v1 status follows the child. */
    @Test
    public void aV1StartOfAChildIsRecordedOnTheChildAndLeavesTheParentUntouched() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        int parentRows = simulationRestService.readAllJobTasks(f.p()).length;
        assertEquals(Status.COMPLETED, v1Status(f), "before the start: the parent's completed run");
        assertTrue(simulationRestService.startSimulation(f.c().toString(), NAGIOS).isEmpty());
        assertEquals(1, pending(f.c()).size(), "v1 start recorded on the child's own key");
        assertParentUntouched(f, parentRows);
        assertEquals(Status.START_REQUESTED, v1Status(f), "right after the start: the child's own pending run");
        sched.processRunRequests();
        assertParentUntouched(f, parentRows);
        assertEquals(Status.WAITING, v1Status(f));
    }

    private void assertParentUntouched(Family f, int parentRows) throws Exception {
        assertTrue(pending(f.p()).isEmpty(), "no request on the parent's key");
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(f.p(), true), "the parent has no request at all");
        assertEquals(parentRows, simulationRestService.readAllJobTasks(f.p()).length, "the parent's job rows are unchanged");
        assertEquals(SchedulerStatus.COMPLETED, sched.schedDb.getLatestSimulationJobStatus(f.p(), 0).getSchedulerStatus());
    }

    private Status v1Status(Family f) throws Exception {
        return simulationRestService.getBioModelSimulationStatus(f.c().toString(), f.child().docKey().toString(), NAGIOS).status();
    }

    // ------------------------------------------------------------------ a child never started follows its parent

    /**
     * Before any start, a same-owner child shows its parent's runs: #4, #2, #5, v1 status and v1 export name the parent's
     * key; a v2 stop and a v1 stop of it act on the parent's run.
     */
    @Test
    public void aNeverStartedChildFollowsItsParentForReadsExportAndStop() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        String c = f.c().toString(), p = f.p().toString();
        // the parent runs (started through its own key); the child was never started
        rows.insert(NAGIOS, f.p(), 0, 32, SimulationJobRows.DAY2, SchedulerStatus.RUNNING, SITE, "nodeB", false);

        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p))
                .body("state", equalTo("running")).body("latestRun.runId", equalTo("2"))
                .body("latestRun.simulationId", equalTo(c)).body("latestRun.dataSimulationId", equalTo(p))
                .body("latestRun.jobs[0].simulationId", equalTo(p));
        asBob().get(SimulationRunStatusResourceTest.run(f.c(), 1)).then().statusCode(200)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p)).body("state", equalTo("completed"));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].simulationId", equalTo(c)).body("statuses[0].dataSimulationId", equalTo(p))
                .body("statuses[0].state", equalTo("running"));
        assertEquals(Status.RUNNING, v1Status(f));
        assertEquals(f.p(), exportedKey(f.c()), "the export reads the parent's results");

        asBob().post(SimulationRunsResourceTest.stop(f.c(), 2)).then().statusCode(202)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p)).body("stopRequested", equalTo(true));
        List<SimRunRequest> stops = pending(f.p());
        assertEquals(1, stops.size(), "the stop is recorded on the parent's key, where the run is");
        assertEquals(2, stops.get(0).runID());
        assertTrue(pending(f.c()).isEmpty());
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(f.c(), true), "a stop does not start the child");
        asBob().get(runStatus(f.c())).then().statusCode(200).body("dataSimulationId", equalTo(p));
    }

    /** v1 stop of a never-started child records the stop of the parent's latest run on the parent's key. */
    @Test
    public void aV1StopOfANeverStartedChildStopsTheParentsRun() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        assertTrue(simulationRestService.stopSimulation(f.c().toString(), NAGIOS).isEmpty());
        List<SimRunRequest> stops = pending(f.p());
        assertEquals(1, stops.size());
        assertEquals(SimRunRequest.Kind.STOP, stops.get(0).kind());
        assertEquals(1, stops.get(0).runID());
        assertEquals(Status.STOP_REQUESTED, v1Status(f));
    }

    /** #6: a MathModel's never-started child reads its same-owner parent's status. */
    @Test
    public void aMathModelsChildReadsItsParentsStatus() throws Exception {
        Doc parent = mathModel(NAGIOS, "ParentMath");
        Doc child = mathModel(NAGIOS, "ChildMath");
        setParent(child.simKey(), parent.simKey());
        rows.insert(NAGIOS, parent.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        asBob().get(SimulationRunStatusResourceTest.mathModelStatuses(child.docKey())).then().statusCode(200)
                .body("statuses[0].simulationId", equalTo(child.simKey().toString()))
                .body("statuses[0].dataSimulationId", equalTo(parent.simKey().toString()))
                .body("statuses[0].state", equalTo("completed")).body("statuses[0].hasData", equalTo(true));
    }

    /** #12: a request recorded on the parent's key (a stop through the never-started child) is read through the child too. */
    @Test
    public void aRequestOnTheParentIsReadThroughTheNeverStartedChild() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        SimRunRequest stop = adminDb.insertSimRunRequest(f.p(), VCellServerID.getSystemServerID(), SimRunRequest.Kind.STOP, NAGIOS.getID(), 1);
        asBob().get(SimulationRunsResourceTest.request(f.c(), stop.id())).then().statusCode(200)
                .body("simulationId", equalTo(f.c().toString())).body("dataSimulationId", equalTo(f.p().toString()));
        asBob().get(SimulationRunsResourceTest.request(f.p(), stop.id())).then().statusCode(200)
                .body("simulationId", equalTo(f.p().toString())).body("dataSimulationId", equalTo(f.p().toString()));
    }

    /** A simulation with no parent holds its own runs: dataSimulationId is its own id. */
    @Test
    public void aSimulationWithNoParentIsItsOwnDataSimulation() throws Exception {
        Doc doc = bioModel(NAGIOS, "Plain");
        String s = doc.simKey().toString();
        asBob().get(runStatus(doc.simKey())).then().statusCode(200)
                .body("simulationId", equalTo(s)).body("dataSimulationId", equalTo(s)).body("state", equalTo("never-ran"));
        asBob().post(SimulationRunsResourceTest.runs(doc.simKey())).then().statusCode(202)
                .body("simulationId", equalTo(s)).body("dataSimulationId", equalTo(s));
        assertEquals(1, pending(doc.simKey()).size());
        assertEquals(doc.simKey(), exportedKey(doc.simKey()));
    }

    // ------------------------------------------------------------------ once started, a child uses its own key

    /**
     * After a start, a child is independent: status, export and stop use its own key, for good, even though its parent
     * has runs too. Its own completed run is what #4, #5, v1 status and the export read.
     */
    @Test
    public void afterAStartAChildUsesItsOwnKeyForStatusExportAndStop() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        String c = f.c().toString();
        assertTrue(simulationRestService.startSimulation(c, NAGIOS).isEmpty());
        sched.processRunRequests();
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("dataSimulationId", equalTo(c)).body("state", equalTo("waiting")).body("latestRun.runId", equalTo("0"));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].dataSimulationId", equalTo(c)).body("statuses[0].state", equalTo("waiting"));
        assertEquals(f.c(), exportedKey(f.c()), "the export reads the child's own results");

        asBob().post(SimulationRunsResourceTest.stop(f.c(), 0)).then().statusCode(202).body("dataSimulationId", equalTo(c));
        assertEquals(SimRunRequest.Kind.STOP, pending(f.c()).get(0).kind());
        assertTrue(pending(f.p()).isEmpty(), "the stop reaches the child's run, not the parent's");
        assertEquals(Status.STOP_REQUESTED, v1Status(f));
        sched.processRunRequests();
        assertEquals(Status.STOPPED, v1Status(f));
        asBob().get(runStatus(f.c())).then().statusCode(200).body("dataSimulationId", equalTo(c)).body("state", equalTo("stopped"));
    }

    /**
     * A child whose own key already holds job rows (a v1 start before the server resolved children, possibly still
     * running) uses its own key: its run is what status shows and what a stop reaches.
     */
    @Test
    public void aChildWithJobRowsOfItsOwnUsesItsOwnKey() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        rows.insert(NAGIOS, f.c(), 0, 16, SimulationJobRows.DAY2, SchedulerStatus.RUNNING, SITE, "nodeB", false);
        String c = f.c().toString();
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("dataSimulationId", equalTo(c)).body("state", equalTo("running"))
                .body("latestRun.jobs[0].computeHost", equalTo("nodeb"));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].dataSimulationId", equalTo(c));
        assertEquals(Status.RUNNING, v1Status(f));
        assertEquals(f.c(), exportedKey(f.c()));
        assertProblem(asBob().post(SimulationRunsResourceTest.runs(f.c())), 409, ProblemType.SIMULATION_RUNNING);
        asBob().post(SimulationRunsResourceTest.stop(f.c(), 1)).then().statusCode(202).body("dataSimulationId", equalTo(c));
        assertEquals(SimRunRequest.Kind.STOP, pending(f.c()).get(0).kind());
        assertTrue(pending(f.p()).isEmpty());
    }

    /**
     * A child with a START pending on its own key stays on its key: a second start is refused, and a v1 stop cancels that
     * START. The cancelled request still marks it as started, so it keeps its own key (never-ran), not the parent's.
     */
    @Test
    public void aChildWithAPendingStartOfItsOwnStaysOnItsKeyAndAStopCancelsIt() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        SimRunRequest old = adminDb.insertSimRunRequest(f.c(), VCellServerID.getSystemServerID(), SimRunRequest.Kind.START, NAGIOS.getID(), null);
        String c = f.c().toString();
        asBob().get(runStatus(f.c())).then().statusCode(200).body("dataSimulationId", equalTo(c)).body("state", equalTo("never-ran"));
        asBob().get(SimulationRunsResourceTest.request(f.c(), old.id())).then().statusCode(200)
                .body("state", equalTo("pending")).body("dataSimulationId", equalTo(c));
        assertProblem(asBob().post(SimulationRunsResourceTest.runs(f.c())), 409, ProblemType.SIMULATION_RUNNING);
        assertEquals(Status.START_REQUESTED, v1Status(f));

        simulationRestService.stopSimulation(c, NAGIOS);
        asBob().get(SimulationRunsResourceTest.request(f.c(), old.id())).then().statusCode(200).body("state", equalTo("cancelled"));
        assertTrue(pending(f.c()).isEmpty() && pending(f.p()).isEmpty(), "nothing else recorded");
        asBob().get(runStatus(f.c())).then().statusCode(200).body("dataSimulationId", equalTo(c)).body("state", equalTo("never-ran"));
    }

    // ------------------------------------------------------------------ a start is judged by what the status shows

    /**
     * A never-started child whose status shows its parent's active run cannot be started: v1 and v2 answer
     * simulation-running, as for the parent itself, and nothing is recorded on either key (design §2.9, a default).
     */
    @Test
    public void aStartOfANeverStartedChildIsRefusedWhileTheRunItsStatusShowsIsActive() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        rows.insert(NAGIOS, f.p(), 0, 32, SimulationJobRows.DAY2, SchedulerStatus.RUNNING, SITE, "nodeB", false);
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("dataSimulationId", equalTo(f.p().toString())).body("state", equalTo("running"));

        assertProblem(asBob().post(SimulationRunsResourceTest.runs(f.c())), 409, ProblemType.SIMULATION_RUNNING);
        assertThrows(ConflictWebException.class, () -> simulationRestService.startSimulation(f.c().toString(), NAGIOS));
        assertNothingRecorded(f);
        assertEquals(Status.RUNNING, v1Status(f), "the child still shows the parent's run");
    }

    /** A START pending on the parent refuses a start of the never-started child; nothing is recorded. */
    @Test
    public void aStartOfANeverStartedChildIsRefusedWhileAStartIsPendingOnItsParent() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        SimRunRequest onParent = adminDb.insertSimRunRequest(f.p(), VCellServerID.getSystemServerID(), SimRunRequest.Kind.START, NAGIOS.getID(), null);
        assertProblem(asBob().post(SimulationRunsResourceTest.runs(f.c())), 409, ProblemType.SIMULATION_RUNNING);
        assertThrows(ConflictWebException.class, () -> simulationRestService.startSimulation(f.c().toString(), NAGIOS));
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(f.c(), true), "nothing on the child's key");
        assertEquals(List.of(onParent.id()), pending(f.p()).stream().map(SimRunRequest::id).toList(), "the parent's start is untouched");
    }

    /**
     * A STOP pending on the parent does not refuse a start of the never-started child (as on its own key): a v1 stop of
     * the child, recorded on the parent for its ended run, then a v1 start of it is accepted on the child's own key, and
     * the parent's STOP is untouched. v2 likewise, on a second family.
     */
    @Test
    public void aStartOfANeverStartedChildIsAcceptedWhileAStopIsPendingOnItsParent() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        assertTrue(simulationRestService.stopSimulation(f.c().toString(), NAGIOS).isEmpty());
        List<SimRunRequest> stops = pending(f.p());
        assertEquals(1, stops.size(), "fixture: the stop is on the parent's key");
        assertTrue(simulationRestService.startSimulation(f.c().toString(), NAGIOS).isEmpty());
        assertEquals(SimRunRequest.Kind.START, pending(f.c()).get(0).kind(), "recorded on the child's own key");
        assertEquals(1, pending(f.c()).size());
        assertEquals(stops.stream().map(SimRunRequest::id).toList(), pending(f.p()).stream().map(SimRunRequest::id).toList(),
                "the parent's stop is untouched");

        Family g = family(NAGIOS, NAGIOS);
        SimRunRequest stop = adminDb.insertSimRunRequest(g.p(), VCellServerID.getSystemServerID(), SimRunRequest.Kind.STOP, NAGIOS.getID(), 1);
        asBob().post(SimulationRunsResourceTest.runs(g.c())).then().statusCode(202).body("dataSimulationId", equalTo(g.c().toString()));
        assertEquals(1, pending(g.c()).size());
        assertEquals(List.of(stop.id()), pending(g.p()).stream().map(SimRunRequest::id).toList());
    }

    /**
     * A cross-owner parent is not the child's data simulation, so its active run does not refuse the child's start, which
     * is recorded on the child.
     */
    @Test
    public void aCrossOwnerParentsActiveRunDoesNotRefuseTheChildsStart() throws Exception {
        Family f = family(OTHER_OWNER, NAGIOS);
        rows.insert(OTHER_OWNER, f.p(), 0, 32, SimulationJobRows.DAY2, SchedulerStatus.RUNNING, SITE, "nodeB", false);
        int parentRows = simulationRestService.readAllJobTasks(f.p()).length;
        asBob().post(SimulationRunsResourceTest.runs(f.c())).then().statusCode(202)
                .body("simulationId", equalTo(f.c().toString())).body("dataSimulationId", equalTo(f.c().toString()));
        assertEquals(1, pending(f.c()).size(), "recorded on the child's own key");
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(f.p(), true), "nothing on the parent's key");
        assertEquals(parentRows, simulationRestService.readAllJobTasks(f.p()).length);
    }

    /**
     * Once the parent's run has ended, a start of the never-started child is accepted on the child's own key and the
     * parent is untouched; the child is then judged by its own key (its own pending START refuses a second start).
     */
    @Test
    public void aStartOfANeverStartedChildIsAcceptedOnceTheParentsRunEnded() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        rows.insert(NAGIOS, f.p(), 0, 32, SimulationJobRows.DAY2, SchedulerStatus.STOPPED, SITE, "nodeB", false);
        int parentRows = simulationRestService.readAllJobTasks(f.p()).length;

        asBob().post(SimulationRunsResourceTest.runs(f.c())).then().statusCode(202)
                .body("simulationId", equalTo(f.c().toString())).body("dataSimulationId", equalTo(f.c().toString()));
        assertEquals(1, pending(f.c()).size(), "recorded on the child's own key");
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(f.p(), true), "nothing on the parent's key");
        assertEquals(parentRows, simulationRestService.readAllJobTasks(f.p()).length);
        assertEquals(SchedulerStatus.STOPPED, sched.schedDb.getLatestSimulationJobStatus(f.p(), 0).getSchedulerStatus());
        assertThrows(ConflictWebException.class, () -> simulationRestService.startSimulation(f.c().toString(), NAGIOS),
                "the child's own pending start");

        // v1, on a second family
        Family g = family(NAGIOS, NAGIOS);
        assertTrue(simulationRestService.startSimulation(g.c().toString(), NAGIOS).isEmpty());
        assertEquals(1, pending(g.c()).size());
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(g.p(), true));
    }

    /**
     * A child that already has runs of its own is its own data simulation, so its start is judged by its own key only:
     * its parent's active run and pending START do not refuse it.
     */
    @Test
    public void aStartOfAChildWithRunsOfItsOwnIsJudgedByItsOwnKeyOnly() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        rows.insert(NAGIOS, f.c(), 0, 16, SimulationJobRows.DAY2, SchedulerStatus.COMPLETED, SITE, "nodeB", true);
        rows.insert(NAGIOS, f.p(), 0, 32, SimulationJobRows.DAY3, SchedulerStatus.RUNNING, SITE, "nodeA", false);
        SimRunRequest onParent = adminDb.insertSimRunRequest(f.p(), VCellServerID.getSystemServerID(), SimRunRequest.Kind.START, NAGIOS.getID(), null);

        asBob().post(SimulationRunsResourceTest.runs(f.c())).then().statusCode(202)
                .body("dataSimulationId", equalTo(f.c().toString()));
        assertEquals(1, pending(f.c()).size());
        assertEquals(List.of(onParent.id()), pending(f.p()).stream().map(SimRunRequest::id).toList());
    }

    private void assertNothingRecorded(Family f) throws Exception {
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(f.c(), true), "no request on the child's key");
        assertEquals(null, adminDb.getNewestSimRunRequestOfSimulation(f.p(), true), "no request on the parent's key");
        assertEquals(0, simulationRestService.readAllJobTasks(f.c()).length, "no job row on the child's key");
    }

    // ------------------------------------------------------------------ v1 export

    /** The key a v1 export request of {@code simKey} reads its results from (pyvcell's export_n5 after start and status). */
    private KeyValue exportedKey(KeyValue simKey) throws Exception {
        ExportRequestListenerMQ.ExportJob job = exportService.createExportJobFromRequest(NAGIOS,
                new ExportResource.StandardExportInfo(null, "", "sim", simKey.toString(), 0, null, null, null), null, ExportFormat.N5);
        assertEquals(NAGIOS.getID(), job.simulationIdentifier().getOwner().getID(), "the owner is the named simulation's");
        return job.simulationIdentifier().getSimulationKey();
    }

    /**
     * pyvcell's flow: v1 status, then an export, of a never-started child reads the parent's results; after a v1 start
     * and its run, the child's own. A cross-owner parent is never followed.
     */
    @Test
    public void aV1ExportOfAChildReadsWhereItsStatusReads() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        assertEquals(Status.COMPLETED, v1Status(f));
        assertEquals(f.p(), exportedKey(f.c()), "never started: the parent's results");
        simulationRestService.startSimulation(f.c().toString(), NAGIOS);
        sched.processRunRequests();
        assertEquals(f.c(), exportedKey(f.c()), "started: its own results");
        Family cross = family(OTHER_OWNER, NAGIOS);
        assertEquals(cross.c(), exportedKey(cross.c()), "a cross-owner parent is not followed");
    }

    // ------------------------------------------------------------------ not followed

    /** A parent with another owner is not followed: the child's own key for reads, start and export. */
    @Test
    public void aCrossOwnerParentIsNotFollowed() throws Exception {
        Family f = family(OTHER_OWNER, NAGIOS);
        String c = f.c().toString();
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(c)).body("state", equalTo("never-ran"));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].dataSimulationId", equalTo(c)).body("statuses[0].state", equalTo("never-ran"));
        assertEquals(Status.NEVER_RAN, v1Status(f));
        asBob().post(SimulationRunsResourceTest.runs(f.c())).then().statusCode(202).body("dataSimulationId", equalTo(c));
        assertEquals(1, pending(f.c()).size());
        assertTrue(pending(f.p()).isEmpty(), "never on the other owner's parent");
    }

    /** A parentSimRef whose row does not exist falls back to the child's own key. */
    @Test
    public void aMissingParentRowFallsBackToTheChild() throws Exception {
        Doc child = bioModel(NAGIOS, "Orphan");
        setMissingParent(child.simKey(), 987654321L);
        String c = child.simKey().toString();
        asBob().get(runStatus(child.simKey())).then().statusCode(200)
                .body("dataSimulationId", equalTo(c)).body("state", equalTo("never-ran"));
        assertEquals(child.simKey(), exportedKey(child.simKey()));
    }

    // ------------------------------------------------------------------ access is decided on the simulation named

    /**
     * A reader who may read only through the child's document (another owner's never-started child, in a BioModel shared
     * with bob; the parent's BioModel is private) sees the parent's runs through the child, and may not start or stop it.
     */
    @Test
    public void aReaderOfOnlyTheChildsDocumentSeesTheParentsStatus() throws Exception {
        Family f = family(OTHER_OWNER, OTHER_OWNER);
        databaseServer().groupAddUser(OTHER_OWNER, VersionableType.BioModelMetaData, f.child().docKey(), NAGIOS.getName(), false);
        String p = f.p().toString();
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("dataSimulationId", equalTo(p)).body("state", equalTo("completed")).body("hasData", equalTo(true))
                .body("latestRun.jobs[0].computeHost", org.hamcrest.Matchers.nullValue());
        asBob().get(SimulationRunStatusResourceTest.run(f.c(), 1)).then().statusCode(200).body("dataSimulationId", equalTo(p));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].dataSimulationId", equalTo(p)).body("statuses[0].state", equalTo("completed"));
        assertProblem(asBob().post(SimulationRunsResourceTest.runs(f.c())), 403, ProblemType.FORBIDDEN);
        assertProblem(asBob().post(SimulationRunsResourceTest.stop(f.c(), 1)), 403, ProblemType.FORBIDDEN);
    }

    /**
     * Access is decided on the simulation named, never on the parent: a caller who can read the parent (its BioModel is
     * public) but not the child (private) gets 404 on every endpoint of the child, as for a simulation that does not exist.
     */
    @Test
    public void aReaderOfOnlyTheParentCannotReachTheChild() throws Exception {
        Family f = family(OTHER_OWNER, OTHER_OWNER);
        databaseServer().groupSetPublic(OTHER_OWNER, VersionableType.BioModelMetaData, f.parent().docKey());
        asBob().get(runStatus(f.p())).then().statusCode(200);   // the parent itself is readable
        asAnonymous().get(runStatus(f.p())).then().statusCode(200);
        SimRunRequest request = adminDb.insertSimRunRequest(f.p(), VCellServerID.getSystemServerID(), SimRunRequest.Kind.STOP, OTHER_OWNER.getID(), 1);

        assertProblem(asBob().get(runStatus(f.c())), 404, ProblemType.NOT_FOUND);
        assertProblem(asAnonymous().get(runStatus(f.c())), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().get(SimulationRunStatusResourceTest.run(f.c(), 1)), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().post(SimulationRunsResourceTest.runs(f.c())), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().post(SimulationRunsResourceTest.stop(f.c(), 1)), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().get(SimulationRunsResourceTest.request(f.c(), request.id())), 404, ProblemType.NOT_FOUND);
    }

    /** A user who can read neither still gets 404 on every endpoint of the child. */
    @Test
    public void anUnrelatedUserStillGets404() throws Exception {
        Family f = family(OTHER_OWNER, OTHER_OWNER);
        SimRunRequest request = adminDb.insertSimRunRequest(f.p(), VCellServerID.getSystemServerID(), SimRunRequest.Kind.STOP, OTHER_OWNER.getID(), 1);
        assertProblem(asBob().get(runStatus(f.c())), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().get(SimulationRunStatusResourceTest.run(f.c(), 1)), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().post(SimulationRunsResourceTest.runs(f.c())), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().post(SimulationRunsResourceTest.stop(f.c(), 1)), 404, ProblemType.NOT_FOUND);
        assertProblem(asBob().get(SimulationRunsResourceTest.request(f.c(), request.id())), 404, ProblemType.NOT_FOUND);
        assertProblem(asAnonymous().get(runStatus(f.c())), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ the desktop's rule

    /**
     * The desktop's status path: {@code SimulationInfo.getAuthoritativeVCSimulationIdentifier()} on the same fixtures.
     * Equal for a simulation with no parent, a never-started same-owner child, and a chain (one hop on both sides). The
     * decided differences: the server does not follow a cross-owner parent or a parent row that does not exist, where
     * the desktop takes parentSimRef as it is.
     */
    @Test
    public void theDataSimulationIsTheDesktopsStatusKeyExceptWhereDecided() throws Exception {
        Doc plain = bioModel(NAGIOS, "Plain");
        Family same = family(NAGIOS, NAGIOS);
        Doc grandchild = bioModel(NAGIOS, "Grandchild");
        setParent(grandchild.simKey(), same.c());
        Family cross = family(OTHER_OWNER, NAGIOS);
        Doc orphan = bioModel(NAGIOS, "Orphan");
        setMissingParent(orphan.simKey(), 987654321L);

        for (KeyValue sim : List.of(plain.simKey(), same.c(), grandchild.simKey())) {
            assertEquals(desktop(sim), server(sim), "simulation " + sim);
        }
        assertEquals(same.p(), server(same.c()));
        assertEquals(same.c(), server(grandchild.simKey()), "one hop, as the desktop");

        assertEquals(cross.p(), desktop(cross.c()), "the desktop follows a cross-owner parent");
        assertEquals(cross.c(), server(cross.c()), "the server does not (decided 2026-11-30)");
        assertEquals(new KeyValue("987654321"), desktop(orphan.simKey()), "the desktop follows a missing parent");
        assertEquals(orphan.simKey(), server(orphan.simKey()), "the server falls back to the simulation itself");
        assertNotEquals(desktop(cross.c()), server(cross.c()));
    }

    /**
     * The desktop's run path: before running a child it clears the simulation's version and saves it as an independent
     * edition ({@code ClientRequestManager}: {@code clearVersion}, then the save with {@code independentSims}), so the run
     * is under a new key with no parent, never the parent's. The server cannot make a new edition, so it runs the child
     * under the child's own key; neither touches the parent, and afterwards the desktop's status key and the server's
     * agree for what each ran.
     */
    @Test
    public void aRunIsNeverUnderTheParentsKeyOnTheDesktopOrTheServer() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        int parentRows = simulationRestService.readAllJobTasks(f.p()).length;

        // the desktop: an independent edition of the child, as RunSims saves it before running
        BioModel model = f.child().model();
        cbit.vcell.solver.Simulation simulation = model.getSimulations()[0];
        simulation.clearVersion();
        BioModel resaved = bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(model), null, new String[]{simulation.getName()});
        KeyValue edition = resaved.getSimulations()[0].getVersion().getVersionKey();
        assertNotEquals(f.c(), edition);
        assertEquals(null, resaved.getSimulations()[0].getSimulationVersion().getParentSimulationReference(), "an independent edition");
        assertEquals(edition, desktop(edition), "the desktop runs and reads it under its own key");
        asBob().post(SimulationRunsResourceTest.runs(edition)).then().statusCode(202);   // what RunSims then starts
        assertEquals(1, pending(edition).size());
        assertEquals(edition, server(edition), "the server reads it there too");

        // the server: the child itself, under its own key
        asBob().post(SimulationRunsResourceTest.runs(f.c())).then().statusCode(202);
        assertEquals(1, pending(f.c()).size());
        assertEquals(f.c(), server(f.c()), "once started, the child's own key");
        assertParentUntouched(f, parentRows);
    }

    /** The desktop's rule on the simulation as the database stores it (its owner reads it). */
    private KeyValue desktop(KeyValue sim) throws Exception {
        return databaseServer().getSimulationInfo(NAGIOS, sim).getAuthoritativeVCSimulationIdentifier().getSimulationKey();
    }

    /** The server's, as #4 reports it. */
    private KeyValue server(KeyValue sim) throws Exception {
        return new KeyValue(asBob().get(runStatus(sim)).then().statusCode(200).extract().<String>path("dataSimulationId"));
    }
}
