package org.vcell.restq.v2.simulations;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

import cbit.vcell.biomodel.BioModel;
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
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * Child simulations ({@code vc_simulation.parentSimRef}) resolved on the server (docs/api-v2-run-control-design.md §2.9):
 * when a simulation's parent has the same owner, v2 start, stop and every v2 status read act on the parent's key, as do
 * v1's start, stop and status; responses carry the key that holds the results ({@code dataSimulationId}). A cross-owner
 * parent and a missing parent row are not followed. Access is decided on the simulation named, never on the parent.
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
    record Doc(KeyValue docKey, KeyValue simKey, User owner) {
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
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
    }

    private Doc mathModel(User owner, String name) throws Exception {
        MathModel model = TestEndpointUtils.getTestMathModel();
        model.setName(name);
        MathModel saved = XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(owner,
                new BigString(XmlHelper.mathModelToXML(model)), null).toString()));
        KeyValue[] sims = Arrays.stream(saved.getSimulations()).map(s -> s.getVersion().getVersionKey()).toArray(KeyValue[]::new);
        assertEquals(1, sims.length, "fixture: one simulation");
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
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

    // ------------------------------------------------------------------ v2, same owner

    /**
     * v2 start (#1) of a child records the request on the parent's key, where sched runs it; #12 reads it through the
     * child (and the parent); #4, #2 and #5 through the child show the parent's run; v2 stop (#3) through the child
     * records the stop on the parent's key.
     */
    @Test
    public void v2StartStopAndReadsOfAChildActOnItsSameOwnerParent() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        String c = f.c().toString(), p = f.p().toString();

        Response started = asBob().post(SimulationRunsResourceTest.runs(f.c()));
        started.then().statusCode(202)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p))
                .body("state", equalTo("pending"))
                .header("Location", endsWith("/api/v2/simulations/" + c + "/run-requests/" + started.path("requestId")));
        String requestId = started.path("requestId");
        assertEquals(1, pending(f.p()).size(), "the start is recorded on the parent's key");
        assertTrue(pending(f.c()).isEmpty(), "and not on the child's");

        sched.processRunRequests();
        String run = asBob().get(SimulationRunsResourceTest.request(f.c(), requestId)).then().statusCode(200)
                .body("state", equalTo("accepted")).body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p))
                .extract().path("runId");
        assertEquals("2", run, "the parent's second run (its first is the fixture's)");
        asBob().get(SimulationRunsResourceTest.request(f.p(), requestId)).then().statusCode(200)
                .body("simulationId", equalTo(p)).body("dataSimulationId", equalTo(p));

        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p))
                .body("state", equalTo("waiting")).body("latestRun.runId", equalTo(run))
                .body("latestRun.simulationId", equalTo(c)).body("latestRun.dataSimulationId", equalTo(p))
                .body("latestRun.jobs[0].simulationId", equalTo(p));
        asBob().get(SimulationRunStatusResourceTest.run(f.c(), 1)).then().statusCode(200)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p)).body("state", equalTo("completed"));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].simulationId", equalTo(c)).body("statuses[0].dataSimulationId", equalTo(p))
                .body("statuses[0].state", equalTo("waiting"));

        asBob().post(SimulationRunsResourceTest.stop(f.c(), Integer.parseInt(run))).then().statusCode(202)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(p)).body("stopRequested", equalTo(true));
        List<SimRunRequest> stops = pending(f.p());
        assertEquals(1, stops.size(), "the stop is recorded on the parent's key");
        assertEquals(SimRunRequest.Kind.STOP, stops.get(0).kind());
        assertEquals(Integer.parseInt(run), stops.get(0).runID());
        assertTrue(pending(f.c()).isEmpty());
        sched.processRunRequests();
        asBob().get(runStatus(f.c())).then().statusCode(200).body("state", equalTo("stopped"));
    }

    /** v2 stop (#3) through a child cancels the parent's pending start, which #12 then reads as cancelled. */
    @Test
    public void aV2StopThroughAChildCancelsTheParentsPendingStart() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        String requestId = asBob().post(SimulationRunsResourceTest.runs(f.c())).then().statusCode(202).extract().path("requestId");
        asBob().post(SimulationRunsResourceTest.stop(f.c(), 1)).then().statusCode(200)
                .body("dataSimulationId", equalTo(f.p().toString())).body("state", equalTo("completed"));
        asBob().get(SimulationRunsResourceTest.request(f.c(), requestId)).then().statusCode(200).body("state", equalTo("cancelled"));
        assertEquals(1, pending(f.p()).size(), "a stop of the ended latest run is still recorded, on the parent");
        assertEquals(SimRunRequest.Kind.STOP, pending(f.p()).get(0).kind());
    }

    /** #6: a MathModel's child simulation reads its same-owner parent's status. */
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
    }

    // ------------------------------------------------------------------ v1, same owner

    /** v1 start, status and stop of a child act on, and read, the parent's key; v1's response shapes are unchanged. */
    @Test
    public void v1StartStatusAndStopOfAChildActOnItsSameOwnerParent() throws Exception {
        Family f = family(NAGIOS, NAGIOS);
        String childBioModel = f.child().docKey().toString();
        assertEquals(Status.COMPLETED, simulationRestService.getBioModelSimulationStatus(f.c().toString(), childBioModel, NAGIOS).status(),
                "v1 status of the child is the parent's completed run");

        assertTrue(simulationRestService.startSimulation(f.c().toString(), NAGIOS).isEmpty());
        assertEquals(1, pending(f.p()).size(), "v1 start recorded on the parent's key");
        assertTrue(pending(f.c()).isEmpty());
        assertEquals(Status.START_REQUESTED, simulationRestService.getBioModelSimulationStatus(f.c().toString(), childBioModel, NAGIOS).status());
        sched.processRunRequests();
        assertEquals(Status.WAITING, simulationRestService.getBioModelSimulationStatus(f.c().toString(), childBioModel, NAGIOS).status());

        assertTrue(simulationRestService.stopSimulation(f.c().toString(), NAGIOS).isEmpty());
        List<SimRunRequest> stops = pending(f.p());
        assertEquals(1, stops.size(), "v1 stop recorded on the parent's key");
        assertEquals(SimRunRequest.Kind.STOP, stops.get(0).kind());
        assertEquals(2, stops.get(0).runID(), "the parent's latest run");
        assertTrue(pending(f.c()).isEmpty());
        assertEquals(Status.STOP_REQUESTED, simulationRestService.getBioModelSimulationStatus(f.c().toString(), childBioModel, NAGIOS).status());
        sched.processRunRequests();
        assertEquals(Status.STOPPED, simulationRestService.getBioModelSimulationStatus(f.c().toString(), childBioModel, NAGIOS).status());
    }

    // ------------------------------------------------------------------ not followed

    /** A parent with another owner is not followed: the child's own key, for v2 reads, v2 start and v1 start. */
    @Test
    public void aCrossOwnerParentIsNotFollowed() throws Exception {
        Family f = family(OTHER_OWNER, NAGIOS);
        String c = f.c().toString();
        asBob().get(runStatus(f.c())).then().statusCode(200)
                .body("simulationId", equalTo(c)).body("dataSimulationId", equalTo(c)).body("state", equalTo("never-ran"));
        asBob().get(SimulationRunStatusResourceTest.bioModelStatuses(f.child().docKey())).then().statusCode(200)
                .body("statuses[0].dataSimulationId", equalTo(c)).body("statuses[0].state", equalTo("never-ran"));
        asBob().post(SimulationRunsResourceTest.runs(f.c())).then().statusCode(202).body("dataSimulationId", equalTo(c));
        assertEquals(1, pending(f.c()).size(), "recorded on the child's own key");
        assertTrue(pending(f.p()).isEmpty(), "never on the other owner's parent");
        sched.processRunRequests();
        assertEquals(Status.WAITING, simulationRestService.getBioModelSimulationStatus(c, f.child().docKey().toString(), NAGIOS).status());
    }

    /** v1 start of a child whose parent has another owner records on the child's key. */
    @Test
    public void aV1StartOfAChildOfACrossOwnerParentRecordsOnTheChild() throws Exception {
        Family f = family(OTHER_OWNER, NAGIOS);
        simulationRestService.startSimulation(f.c().toString(), NAGIOS);
        assertEquals(1, pending(f.c()).size());
        assertTrue(pending(f.p()).isEmpty());
    }

    /** A parentSimRef whose row does not exist falls back to the child's own key. */
    @Test
    public void aMissingParentRowFallsBackToTheChild() throws Exception {
        Doc child = bioModel(NAGIOS, "Orphan");
        setMissingParent(child.simKey(), 987654321L);
        String c = child.simKey().toString();
        asBob().get(runStatus(child.simKey())).then().statusCode(200)
                .body("dataSimulationId", equalTo(c)).body("state", equalTo("never-ran"));
        asBob().post(SimulationRunsResourceTest.runs(child.simKey())).then().statusCode(202).body("dataSimulationId", equalTo(c));
        assertEquals(1, pending(child.simKey()).size());
    }

    // ------------------------------------------------------------------ access is decided on the simulation named

    /**
     * A reader who may read only through the child's document (another owner's child, in a BioModel shared with bob;
     * the parent's BioModel is private) sees the parent's runs through the child, and may not start it (403).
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
     * public) but not the child (private) gets 404 on every child endpoint, as for a simulation that does not exist.
     */
    @Test
    public void aReaderOfOnlyTheParentCannotReachTheChild() throws Exception {
        Family f = family(OTHER_OWNER, OTHER_OWNER);
        databaseServer().groupSetPublic(OTHER_OWNER, VersionableType.BioModelMetaData, f.parent().docKey());
        asBob().get(runStatus(f.p())).then().statusCode(200);   // the parent itself is readable
        asAnonymous().get(runStatus(f.p())).then().statusCode(200);
        SimRunRequest request = simulationRestService.recordStartRequest(simulationRestService.readSimulationRep(f.p()), OTHER_OWNER, u -> false);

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
        SimRunRequest request = simulationRestService.recordStartRequest(simulationRestService.readSimulationRep(f.p()), OTHER_OWNER, u -> false);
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
     * Equivalence with the desktop's rule, {@code SimulationInfo.getAuthoritativeVCSimulationIdentifier()}, on the same
     * fixtures: equal for a simulation with no parent, a same-owner child, and a chain (one hop on both sides). The two
     * decided differences: the server does not follow a cross-owner parent or a parent row that does not exist, where
     * the desktop takes parentSimRef as it is.
     */
    @Test
    public void theDataSimulationIsTheDesktopsAuthoritativeSimulationExceptWhereDecided() throws Exception {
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

    /** The desktop's rule on the simulation as the database stores it (its owner reads it). */
    private KeyValue desktop(KeyValue sim) throws Exception {
        return databaseServer().getSimulationInfo(NAGIOS, sim).getAuthoritativeVCSimulationIdentifier().getSimulationKey();
    }

    /** The server's, as #4 reports it. */
    private KeyValue server(KeyValue sim) throws Exception {
        return new KeyValue(asBob().get(runStatus(sim)).then().statusCode(200).extract().<String>path("dataSimulationId"));
    }
}
