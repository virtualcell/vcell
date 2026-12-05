package org.vcell.restq.apiclient;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.MappingException;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.server.SimulationMessagePersistent;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.*;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.SimulationResourceApi;
import org.vcell.restclient.model.Status;
import org.vcell.restq.Simulations.SimulationStatusPersistentRecord;
import org.vcell.restq.Simulations.StatusMessage;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;

import java.beans.PropertyVetoException;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@QuarkusTest
public class SimulationApiTest {

    @ConfigProperty(name = "quarkus.oidc.auth-server-url")
    String authServerUrl;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    @Inject
    SimulationRestService simulationRestService;

    private static String previousServerID;
    private static String previousMongoHost;
    private static String previousMongoPort;
    private static String previousMongoDB;

    KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private ApiClient aliceAPIClient;
    private ApiClient bobAPIClient;
    private BioModelRep bioModelRep = null;

    @BeforeAll
    public static void setupConfig(){
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");

        previousMongoDB = PropertyLoader.getProperty(PropertyLoader.mongodbDatabase, null);
        PropertyLoader.setProperty(PropertyLoader.mongodbDatabase, "test");

        previousMongoHost = PropertyLoader.getProperty(PropertyLoader.mongodbHostInternal, null);
        PropertyLoader.setProperty(PropertyLoader.mongodbHostInternal, "localhost");

        previousMongoPort = PropertyLoader.getProperty(PropertyLoader.mongodbPortInternal, null);
        PropertyLoader.setProperty(PropertyLoader.mongodbPortInternal, "9080");
        // load up all properties required for simulation control
    }

    @AfterAll
    public static void tearDownConfig(){
        // remove all properties required for simulation control
        if (previousServerID != null) {PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);}
        if (previousMongoHost != null) {PropertyLoader.setProperty(PropertyLoader.mongodbHostInternal, previousMongoHost);}
        if (previousMongoDB != null) {PropertyLoader.setProperty(PropertyLoader.mongodbDatabase, previousMongoDB);}
        if (previousMongoPort != null) {PropertyLoader.setProperty(PropertyLoader.mongodbPortInternal, previousMongoPort);}
    }

    @BeforeEach
    public void createClients() throws ApiException, XmlParseException, DataAccessException, PropertyVetoException, IOException, SQLException, MappingException {
        aliceAPIClient = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.alice);
        bobAPIClient = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToAdmin(aliceAPIClient);


        String testBioModel = XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel());
        BioModel bioModel = bioModelRestService.save(TestEndpointUtils.administratorUser, testBioModel, null, null);
        bioModelRep = bioModelRestService.getBioModelRep(bioModel.getVersion().getVersionKey(), TestEndpointUtils.administratorUser);
    }

    @AfterEach
    public void removeOIDCMappings() throws SQLException, DataAccessException {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }



    @Test
    public void testDBLayerStartStopAndStatus() throws Exception {
        KeyValue simKey = bioModelRep.getSimKeyList()[0];
        String bmKey = bioModelRep.getBmKey().toString();
        SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);

        SimulationStatusPersistentRecord statusPersistent = simulationRestService.getBioModelSimulationStatus(simKey.toString(), bmKey, TestEndpointUtils.administratorUser);
        Assertions.assertEquals(SimulationStatusPersistentRecord.Status.NEVER_RAN, statusPersistent.status(), "never ran: not an empty body");

        // v1 start records a request (docs/sched-run-request-proposal.md §3.8); sched starts the job
        ArrayList<StatusMessage> statusMessages = simulationRestService.startSimulation(simKey.toString(), TestEndpointUtils.administratorUser);
        Assertions.assertTrue(statusMessages.isEmpty());
        statusPersistent = simulationRestService.getBioModelSimulationStatus(simKey.toString(), bmKey, TestEndpointUtils.administratorUser);
        Assertions.assertEquals(SimulationStatusPersistentRecord.Status.START_REQUESTED, statusPersistent.status());
        Assertions.assertEquals(1, sched.processRunRequests());
        statusPersistent = simulationRestService.getBioModelSimulationStatus(simKey.toString(), bmKey, TestEndpointUtils.administratorUser);
        Assertions.assertEquals(SimulationStatusPersistentRecord.Status.WAITING, statusPersistent.status());

        Assertions.assertTrue(simulationRestService.stopSimulation(simKey.toString(), TestEndpointUtils.administratorUser).isEmpty());
        statusPersistent = simulationRestService.getBioModelSimulationStatus(simKey.toString(), bmKey, TestEndpointUtils.administratorUser);
        Assertions.assertEquals(SimulationStatusPersistentRecord.Status.STOP_REQUESTED, statusPersistent.status());
        Assertions.assertEquals(1, sched.processRunRequests());
        statusPersistent = simulationRestService.getBioModelSimulationStatus(simKey.toString(), bmKey, TestEndpointUtils.administratorUser);
        Assertions.assertEquals(SimulationStatusPersistentRecord.Status.STOPPED.statusDescription, statusPersistent.status().statusDescription);
        Assertions.assertEquals(List.of(), sched.killJobsCalls, "the stop succeeded: no broad kill (#2442)");
        Assertions.assertEquals(List.of(List.of(sched.jobNameOfLatestTask(simKey, 0))), sched.killJobsNamedCalls,
                "one precise kill of the stopped task");
    }

    /**
     * Start and stop through the generated client. Since step 2c both return an empty list, and the status shows
     * the pending request until sched (the real processor, via {@link SchedStandIn}) carries it out.
     */
    @Test
    public void testStartAndStop() throws Exception {
        KeyValue simKey = bioModelRep.getSimKeyList()[0];
        String bmKey = bioModelRep.getBmKey().toString();
        SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);

        SimulationResourceApi simulationResourceApi = new SimulationResourceApi(aliceAPIClient);
        TestEndpointUtils.mapApiClientToAdmin(aliceAPIClient);

        List<org.vcell.restclient.model.StatusMessage> startStatus = simulationResourceApi.startSimulation(simKey.toString());
        Assertions.assertEquals(0, startStatus.size());
        Assertions.assertEquals(Status.START_REQUESTED, simulationResourceApi.getSimulationStatus(simKey.toString(), bmKey, null).getStatus());

        sched.processRunRequests();
        org.vcell.restclient.model.SimulationStatusPersistentRecord getStatus = simulationResourceApi.getSimulationStatus(simKey.toString(), bmKey, null);
        Assertions.assertNotNull(getStatus);
        Assertions.assertEquals(Status.WAITING, getStatus.getStatus());
        Assertions.assertEquals(SimulationMessagePersistent.MESSAGE_JOB_WAITING.getDisplayMessage(), getStatus.getDetails());

        List<org.vcell.restclient.model.StatusMessage> stopStatus = simulationResourceApi.stopSimulation(simKey.toString());
        Assertions.assertEquals(0, stopStatus.size());
        Assertions.assertEquals(Status.STOP_REQUESTED, simulationResourceApi.getSimulationStatus(simKey.toString(), bmKey, null).getStatus());

        sched.processRunRequests();
        Assertions.assertEquals(Status.STOPPED, simulationResourceApi.getSimulationStatus(simKey.toString(), bmKey, null).getStatus());
    }
}
