package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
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
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * The anonymous switch of the data area, turned off (docs/api-v2-dataset-metadata-design.md §2.5, DM-22):
 * {@code vcell.api.data.anonymous=false}, which a deployment may set (it is on by default). An anonymous caller, and a login
 * with no linked VCell account (which reads as anonymous, DM-15), get {@code 401 not-authenticated} even for a public
 * dataset; a linked user reads it as with the switch on. The rows with the switch on are
 * {@code DatasetInfoResourceTest}'s access matrix.
 */
@QuarkusTest
@TestProfile(DatasetInfoAnonymousOffTest.AnonymousDataReadsOff.class)
public class DatasetInfoAnonymousOffTest {

    public static class AnonymousDataReadsOff implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("vcell.api.data.anonymous", "false");
        }
    }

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
    SimulationDataStore store;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private DatasetStorage previousStorage;
    private DatasetInfoResourceTest.FixedStorage storage;
    private KeyValue publicSim;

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
        cleanupData();
        store.clearCachesForTesting();
        storage = new DatasetInfoResourceTest.FixedStorage();
        previousStorage = store.setStorageForTesting(storage);
        // randomUser's public BioModel, with a completed job 0 that has data
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("AnonymousOffModel");
        BioModel saved = bioModelRestService.save(OTHER_OWNER, XmlHelper.bioModelToXML(model), null, null);
        KeyValue docKey = saved.getVersion().getVersionKey();
        new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory())
                .groupSetPublic(OTHER_OWNER, VersionableType.BioModelMetaData, docKey);
        publicSim = bioModelRestService.getBioModelRep(docKey, OTHER_OWNER).getSimKeyList()[0];
        new SimulationJobRows(agroalConnectionFactory).insert(OTHER_OWNER, publicSim, 0, 16, SimulationJobRows.DAY1,
                SchedulerStatus.COMPLETED, SITE, "nodeA", true);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.clearCachesForTesting();
        cleanupData();
    }

    private void cleanupData() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    private RequestSpecification spec() {
        return given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC);
    }

    @Test
    public void anAnonymousCallerIs401ForAPublicDataset() {
        Response response = spec().get(DatasetInfoResourceTest.info(publicSim, 0));
        DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
        response.then().header("WWW-Authenticate", equalTo("Bearer"));
        assertEquals(0, storage.touched.get(), "refused before storage");
    }

    @Test
    public void anAnonymousCallerIs401NotA400ForAMalformedId() {
        Response response = spec().get(DatasetInfoResourceTest.info("abc", "-1"));
        DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
        response.then().header("WWW-Authenticate", equalTo("Bearer"));
    }

    @Test
    public void anAnonymousCallerIs401NotA304ForIfNoneMatchStar() {
        Response response = spec().header("If-None-Match", "*").get(DatasetInfoResourceTest.info(publicSim, 0));
        DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
        assertEquals(0, storage.touched.get(), "refused before storage");
    }

    @Test
    public void anUnlinkedLoginReadsAsAnonymousAndIs401() {
        Response response = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                .get(DatasetInfoResourceTest.info(publicSim, 0));
        DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
        response.then().header("WWW-Authenticate", equalTo("Bearer"));
    }

    /** The mesh endpoints (field-values design step 5) follow the same switch, before validation or storage. */
    @Test
    public void theMeshEndpointsAre401ForAnAnonymousCaller() throws Exception {
        for (String path : List.of(MeshResourceTest.mesh(publicSim, 0, "0"), MeshResourceTest.volume(publicSim),
                MeshResourceTest.membrane(publicSim, "inside"), MeshResourceTest.membrane(publicSim, null),
                MeshResourceTest.mesh("abc", 0, "0"))) {
            Response response = spec().get(path);
            DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
            response.then().header("WWW-Authenticate", equalTo("Bearer"));
            Response unlinked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name())).get(path);
            DatasetInfoResourceTest.assertProblem(unlinked, 401, ProblemType.NOT_AUTHENTICATED);
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
        // a linked user gets past the switch (this dataset is not spatial: it has no mesh)
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        DatasetInfoResourceTest.assertProblem(spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                .get(MeshResourceTest.mesh(publicSim, 0, "0")), 404, ProblemType.NOT_FOUND);
    }

    /** The field values endpoint (field-values design step 6) follows the same switch, before validation or storage. */
    @Test
    public void theFieldValuesEndpointIs401ForAnAnonymousCaller() throws Exception {
        for (String path : List.of(FieldValuesResourceTest.fieldValues(publicSim, 0, "C_cyt", "0", null),
                FieldValuesResourceTest.fieldValues(publicSim, 0, null, null, null),
                FieldValuesResourceTest.fieldValues("abc", 0, "C_cyt", "0", null))) {
            Response response = spec().get(path);
            DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
            response.then().header("WWW-Authenticate", equalTo("Bearer"));
            Response unlinked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name())).get(path);
            DatasetInfoResourceTest.assertProblem(unlinked, 401, ProblemType.NOT_AUTHENTICATED);
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
        // a linked user gets past the switch (this dataset is not spatial)
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        Response linked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                .get(FieldValuesResourceTest.fieldValues(publicSim, 0, "C_cyt", "0", null));
        DatasetInfoResourceTest.assertProblem(linked, 400, ProblemType.VALIDATION_FAILED);
        linked.then().body("errors[0].code", equalTo(FieldValuesMapper.NOT_SPATIAL));
    }

    /** The particles endpoint (field-values design step 8) follows the same switch, before validation or storage. */
    @Test
    public void theParticlesEndpointIs401ForAnAnonymousCaller() throws Exception {
        for (String path : List.of(ParticlesResourceTest.particles(publicSim, 0, "0", null),
                ParticlesResourceTest.particles(publicSim, 0, null, null),
                ParticlesResourceTest.particles("abc", 0, "0", null))) {
            Response response = spec().get(path);
            DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
            response.then().header("WWW-Authenticate", equalTo("Bearer"));
            Response unlinked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name())).get(path);
            DatasetInfoResourceTest.assertProblem(unlinked, 401, ProblemType.NOT_AUTHENTICATED);
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
        // a linked user gets past the switch (this dataset is not spatial)
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        Response linked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                .get(ParticlesResourceTest.particles(publicSim, 0, "0", null));
        DatasetInfoResourceTest.assertProblem(linked, 400, ProblemType.VALIDATION_FAILED);
        linked.then().body("errors[0].code", equalTo(FieldValuesMapper.NOT_SPATIAL));
    }

    /**
     * The non-spatial endpoints (non-spatial results design §5.1) follow the same switch, before validation or storage.
     */
    @Test
    public void theNonSpatialEndpointsAre401ForAnAnonymousCaller() throws Exception {
        for (String path : List.of(NonSpatialResourceTest.table(publicSim, 0, "values"),
                NonSpatialResourceTest.table(publicSim, 0, "not-a-table"),
                NonSpatialResourceTest.table("abc", 0, "mean"),
                NonSpatialResourceTest.jobPath(publicSim, 0) + "/langevin-trajectory",
                NonSpatialResourceTest.jobPath(publicSim, 0) + "/langevin-trajectory/site-ids",
                NonSpatialResourceTest.jobPath(publicSim, 0) + "/nfsim-species")) {
            Response response = spec().get(path);
            DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
            response.then().header("WWW-Authenticate", equalTo("Bearer"));
            Response unlinked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name())).get(path);
            DatasetInfoResourceTest.assertProblem(unlinked, 401, ProblemType.NOT_AUTHENTICATED);
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
    }

    /**
     * The query endpoint (field-values design step 7) follows the same switch, before its body is validated or storage
     * read: a POST is held to the same read access as the GET.
     */
    @Test
    public void theFieldValuesQueryIs401ForAnAnonymousCaller() throws Exception {
        String path = FieldValuesQueryResourceTest.query(publicSim, 0);
        for (String body : List.of("{\"variable\":\"f\",\"timeIndex\":0,\"functions\":[{\"name\":\"f\",\"expression\":\"C_cyt*2\"}]}",
                "{\"variable\":\"\",\"functions\":[{\"name\":\"f\",\"expression\":\"C_cyt +\"}]}")) {
            Response response = spec().contentType("application/json").body(body).post(path);
            DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
            response.then().header("WWW-Authenticate", equalTo("Bearer"));
            Response unlinked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                    .contentType("application/json").body(body).post(path);
            DatasetInfoResourceTest.assertProblem(unlinked, 401, ProblemType.NOT_AUTHENTICATED);
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
        // a linked user gets past the switch (this dataset is not spatial)
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        Response linked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                .contentType("application/json")
                .body("{\"variable\":\"f\",\"timeIndex\":0,\"functions\":[{\"name\":\"f\",\"expression\":\"C_cyt*2\"}]}")
                .post(path);
        DatasetInfoResourceTest.assertProblem(linked, 400, ProblemType.VALIDATION_FAILED);
        linked.then().body("errors[0].code", equalTo(FieldValuesMapper.NOT_SPATIAL));
    }

    /**
     * Step 7's review: a caller without a token is refused before the query's body is read. Over a raw socket, the
     * headers alone with a length and no body: answered 401 at once; without the pre-read check the server would wait
     * for the body and the read would time out (the negative control this test is).
     */
    @Test
    public void theFieldValuesQueryIs401BeforeItsBodyIsRead() throws Exception {
        try (java.net.Socket socket = new java.net.Socket("localhost", testPort)) {
            socket.setSoTimeout(3_000);
            socket.getOutputStream().write(("POST " + FieldValuesQueryResourceTest.query(publicSim, 0) + " HTTP/1.1\r\n"
                    + "Host: localhost\r\nContent-Type: application/json\r\nContent-Length: 1000\r\n\r\n")
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            String status = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),
                    java.nio.charset.StandardCharsets.US_ASCII)).readLine();
            assertTrue(status != null && status.startsWith("HTTP/1.1 401"), String.valueOf(status));
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
    }

    /**
     * The field data endpoints (field-values design step 10) follow the same switch, before validation or the access
     * check: field data is never readable anonymously, and with the switch off the answer is the data area's 401, not
     * the 404 it is with the switch on (FieldDataDatasetResourceTest's access matrix).
     */
    @Test
    public void theFieldDataEndpointsAre401ForAnAnonymousCaller() throws Exception {
        List<String> paths = new java.util.ArrayList<>(FieldDataDatasetResourceTest.allEndpoints("301234568", "chan0"));
        paths.add(FieldDataDatasetResourceTest.info("abc"));
        paths.add(FieldDataDatasetResourceTest.values("301234568", null, null, null));
        for (String path : paths) {
            Response response = spec().get(path);
            DatasetInfoResourceTest.assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED);
            response.then().header("WWW-Authenticate", equalTo("Bearer"));
            Response unlinked = spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name())).get(path);
            DatasetInfoResourceTest.assertProblem(unlinked, 401, ProblemType.NOT_AUTHENTICATED);
        }
        assertEquals(0, storage.touched.get(), "refused before storage");
        // a linked user gets past the switch (to the access check: no such field data)
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        DatasetInfoResourceTest.assertProblem(spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                .get(FieldDataDatasetResourceTest.info("301234568")), 404, ProblemType.NOT_FOUND);
    }

    @Test
    public void aLinkedUserStillReadsAPublicDataset() throws Exception {
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        spec().auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()))
                .get(DatasetInfoResourceTest.info(publicSim, 0)).then().statusCode(200)
                .body("simulationId", equalTo(publicSim.toString()));
    }
}
