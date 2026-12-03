package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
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
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.api.SimulationDataApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;

/**
 * {@code getDatasetInfo} through the generated Java client (docs/api-style-guide.md §3.1.1), which returns the
 * vcell-api-dto record itself (§2.2): the owner reads the metadata of a run's results, then revalidates with the
 * {@code ETag}.
 */
@QuarkusTest
public class DatasetInfoApiTest {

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
    public void setup() throws Exception {
        cleanupData();
        store.clearCachesForTesting();
        previousStorage = store.setStorageForTesting(new DatasetInfoResourceTest.FixedStorage());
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

    @Test
    public void theOwnerReadsAndRevalidatesTheDatasetInfo() throws Exception {
        ApiClient bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(bob);
        SimulationDataApi api = new SimulationDataApi(bob);
        BioModel saved = bioModelRestService.save(TestEndpointUtils.vcellNagiosUser,
                XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), null, null);
        KeyValue sim = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(),
                TestEndpointUtils.vcellNagiosUser).getSimKeyList()[0];
        new SimulationJobRows(agroalConnectionFactory).insert(TestEndpointUtils.vcellNagiosUser, sim, 0, 16,
                SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, "TEST2", "nodeA", true);

        ApiResponse<DatasetInfo> response = api.getDatasetInfoWithHttpInfo(sim.toString(), "0", null);
        assertEquals(200, response.getStatusCode());
        DatasetInfo info = response.getData();
        assertEquals(sim.toString(), info.simulationId());
        assertEquals(sim.toString(), info.dataSimulationId());
        assertEquals(ResultsFormat.NONSPATIAL, info.format());
        assertEquals(List.of(0.0, 1.0), info.times());
        assertTrue(info.resultsFinal());
        String etag = response.getHeaders().get("etag").get(0);
        assertEquals("\"" + info.resultsVersion() + "\"", etag);

        // the generated client treats a 304 (no body) as an error status; its code is what a caller branches on
        ApiException notModified = assertThrows(ApiException.class, () -> api.getDatasetInfo(sim.toString(), "0", etag));
        assertEquals(304, notModified.getCode());
    }
}
